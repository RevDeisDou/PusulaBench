package dev.pusula.bench

import androidx.annotation.Keep
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

@Keep
internal object Workloads {
    init { System.loadLibrary("pusula_cpu") }
    external fun workspaceBytes(): Int
    external fun modernWorkspaceBytes(): Int
    external fun pin(cpu: Int): Int
    external fun probe(seed: Int, rounds: Int): Int
    external fun runBatch(kind: Int, seed: Int, iterations: Int, workspace: ByteBuffer): Int
    external fun runModernBatch(kind: Int, seed: Int, features: Int, iterations: Int, workspace: ByteBuffer): Int

    fun allocateWorkspace(): ByteBuffer = ByteBuffer.allocateDirect(workspaceBytes())
    fun allocateModernWorkspace(): ByteBuffer = ByteBuffer.allocateDirect(modernWorkspaceBytes())
    fun run(kind: Int, seed: Int, workspace: ByteBuffer): Int = runBatch(kind, seed, 1, workspace)
    fun runModern(kind: Int, seed: Int, features: Int, workspace: ByteBuffer): Int =
        runModernBatch(kind, seed, features, 1, workspace)
}

data class RunResult(
    val time: Long, val threads: Int,
    val single: List<Double>, val multi: List<Double>,
    val startTemp: Double?, val endTemp: Double?, val core: Int? = null,
    val trace: RunTrace? = null,
    val power: PowerStats? = null
) {
    init { require(single.size == multi.size) }
    private val singleRate = geometricMean(single)
    private val multiRate = geometricMean(multi)
    val singleScore = points(singleRate, single.size)
    val multiScore = points(multiRate, multi.size)
    val scaling = multiRate / singleRate
    val singleShare = singleRate / (singleRate + multiRate)

    // Preserve legacy V1/V2 scoring (rate / 50) while calibrating V3's larger work units cleanly.
    private fun points(rate: Double, workloads: Int): Int =
        if (workloads == 6) (rate * 2.0).roundToInt().coerceAtLeast(1)
        else (rate / 50.0).roundToInt().coerceAtLeast(1)

    private fun geometricMean(rates: List<Double>): Double {
        require(rates.size in listOf(3, 5, 6) && rates.all { it.isFinite() && it > 0.0 })
        return exp(rates.map { ln(it) }.average())
    }
}

data class StressResult(
    val time: Long, val seconds: Int, val rates: List<Double>,
    val startTemp: Double?, val endTemp: Double?, val thermal: Int?,
    val trace: RunTrace? = null,
    val power: PowerStats? = null
) {
    init {
        require(seconds in listOf(30, 60, 180) && rates.size == seconds)
        require(rates.all { it.isFinite() && it > 0 })
    }
    val retention = rates.takeLast(5).average() / rates.take(5).average() * 100
}

internal class Benchmark(private val threads: Int) {
    init { require(threads in 1..64) }

    private class Workers(
        val size: Int,
        val ctx: kotlin.coroutines.CoroutineContext,
        modern: Boolean = false,
    ) {
        val pool = Executors.newFixedThreadPool(size)
        val workspaces = List(size) {
            if (modern) Workloads.allocateModernWorkspace() else Workloads.allocateWorkspace()
        }

        fun measure(kind: Int, millis: Long, modern: Boolean = false, features: Int = 0): Double {
            ctx.ensureActive()
            val ready = CountDownLatch(size)
            val go = CountDownLatch(1)
            val end = AtomicLong()
            val tasks = List(size) { worker ->
                pool.submit<Double> {
                    val ws = workspaces[worker]
                    ready.countDown()
                    go.await()
                    val deadline = end.get()
                    val startNs = System.nanoTime()
                    var count = 0
                    while (ctx.isActive && !Thread.currentThread().isInterrupted) {
                        val seed = worker * 1_000_003 + count
                        if (modern) Workloads.runModernBatch(kind, seed, features, 1, ws)
                        else Workloads.runBatch(kind, seed, 1, ws)
                        count++
                        if (System.nanoTime() >= deadline) break
                    }
                    val elapsedNs = (System.nanoTime() - startNs).coerceAtLeast(1L)
                    if (count <= 0) 0.0 else count * 1_000_000_000.0 / elapsedNs
                }
            }
            check(ready.await(5, TimeUnit.SECONDS))
            end.set(System.nanoTime() + millis * 1_000_000L)
            go.countDown()
            val rate = tasks.sumOf { it.get(20, TimeUnit.SECONDS) }
            ctx.ensureActive()
            return rate.coerceAtLeast(1e-6)
        }
    }

    suspend fun run(
        temperature: () -> Double?,
        onProgress: (Float, String) -> Unit
    ): RunResult {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        val names = listOf("Tamsayı", "Matris", "Görüntü", "Sıkıştırma", "Fizik", "Kripto & Bellek")
        val checkWs = Workloads.allocateWorkspace()
        for (kind in names.indices) {
            val first = Workloads.run(kind, 42, checkWs)
            check(first != 0 && first == Workloads.run(kind, 42, checkWs) && first != Workloads.run(kind, 43, checkWs))
        }
        val startTemp = temperature()
        var core: Int? = null
        var elapsed = 0L
        fun phase(size: Int, single: Boolean): List<Double> {
            val workers = Workers(size, ctx)
            try {
                if (single) {
                    core = workers.pool.submit<Int?> {
                        selectAndPinFastestCore(threads)
                    }.get(10, TimeUnit.SECONDS)
                }
                val name = if (single) "Tek çekirdek" else "Çok çekirdek"
                return names.mapIndexed { kind, workload ->
                    fun sample(duration: Long, part: String): Double {
                        onProgress(elapsed / 60000f, "$name · $workload · $part")
                        elapsed += duration
                        return workers.measure(kind, duration)
                    }
                    sample(500, "Isınma")
                    List(5) { sample(900, "${it + 1}/5") }.sorted()[2]
                }
            } finally {
                workers.pool.shutdownNow()
            }
        }
        val single = phase(1, true)
        val multi = phase(threads, false)
        ctx.ensureActive()
        onProgress(1f, "Sonuçlar kaydediliyor")
        return RunResult(System.currentTimeMillis(), threads, single, multi, startTemp, temperature(), core)
    }

    /**
     * Geekbench-6-inspired Modern mode: short peak bursts separated by brief cooldown
     * pauses and runtime ARM64 hardware ISA acceleration (`AES`, `SHA2`, `CRC32`,
     * `DotProd`, `I8MM`) over 8 MiB modern workloads (~35 seconds total).
     */
    suspend fun runModern(
        features: Int,
        temperature: () -> Double?,
        onProgress: (Float, String) -> Unit,
    ): RunResult {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        val names = listOf("Yapay Zekâ", "Kriptografi", "Veri & Metin", "Işın İzleme", "Sıkıştırma", "Bellek & Graf")
        val checkWs = Workloads.allocateModernWorkspace()
        for (kind in names.indices) {
            val first = Workloads.runModern(kind, 42, features, checkWs)
            check(
                first != 0 &&
                    first == Workloads.runModern(kind, 42, features, checkWs) &&
                    first != Workloads.runModern(kind, 43, features, checkWs)
            )
        }
        val startTemp = temperature()
        var core: Int? = null
        // 6 workloads × (250 ramp + 3×450 burst + 5×600ms pauses) × 2 phases + 1500ms phase pause = ~26.7s compute + pauses (~30-35s wall).
        val totalBudgetMs = 2 * (6 * (250L + 3 * 450L) + 5 * 600L) + 1500L
        var elapsed = 0L

        suspend fun phase(size: Int, single: Boolean): List<Double> {
            val workers = Workers(size, ctx, modern = true)
            try {
                if (single) {
                    core = workers.pool.submit<Int?> {
                        selectAndPinFastestCore(threads)
                    }.get(10, TimeUnit.SECONDS)
                }
                val phaseName = if (single) "Tek çekirdek" else "Çok çekirdek"
                val phaseBase = if (single) 0f else 0.5f
                return names.mapIndexed { kind, workload ->
                    fun progressFor(ms: Long): Float {
                        val raw = (ms.toFloat() / totalBudgetMs.toFloat()).coerceIn(0f, 0.99f)
                        return if (single) raw.coerceAtMost(0.499f) else maxOf(phaseBase, raw)
                    }
                    fun sample(duration: Long, part: String): Double {
                        val p = if (!single && kind == 0 && part == "Isınma") 0.5f else progressFor(elapsed)
                        onProgress(p, "Modern · $phaseName · $workload · $part")
                        elapsed += duration
                        return workers.measure(kind, duration, modern = true, features = features)
                    }
                    sample(250, "Isınma")
                    val median = List(3) { sample(450, "${it + 1}/3") }.sorted()[1]
                    if (kind + 1 < names.size) {
                        onProgress(progressFor(elapsed), "Modern · Soğuma")
                        kotlinx.coroutines.delay(600L)
                        elapsed += 600L
                    }
                    median
                }
            } finally {
                workers.pool.shutdownNow()
            }
        }

        val single = phase(1, true)
        onProgress(0.495f, "Modern · Soğuma")
        kotlinx.coroutines.delay(1500L)
        elapsed += 1500L
        val multi = phase(threads, false)
        ctx.ensureActive()
        onProgress(1f, "Sonuçlar kaydediliyor")
        return RunResult(System.currentTimeMillis(), threads, single, multi, startTemp, temperature(), core)
    }

    suspend fun stress(
        seconds: Int,
        temperature: () -> Double?,
        thermal: () -> Int?,
        onProgress: (Float, String) -> Unit
    ): StressResult {
        require(seconds in listOf(30, 60, 180))
        val start = temperature()
        var peak: Int? = null
        fun checkHeat() {
            val status = thermal() ?: return
            peak = maxOf(peak ?: status, status)
            if (status >= 3) throw HeatLimit()
        }
        val workers = Workers(threads, currentCoroutineContext())
        try {
            val rates = List(seconds) { i ->
                checkHeat()
                onProgress(i.toFloat() / seconds, "Stres · Matris · $i / $seconds sn")
                workers.measure(1, 1000)
            }
            checkHeat()
            onProgress(1f, "Sonuçlar kaydediliyor")
            return StressResult(System.currentTimeMillis(), seconds, rates, start, temperature(), peak)
        } finally {
            workers.pool.shutdownNow()
        }
    }
}

internal class HeatLimit : Exception()

internal fun fastestCores(): List<Int> {
    val root = java.io.File("/sys/devices/system/cpu")
    val ids = root.list()?.mapNotNull { it.removePrefix("cpu").toIntOrNull() }
        ?.filter { it in 0..63 }?.sorted()?.takeIf { it.isNotEmpty() } ?: (0 until 64).toList()
    fun rank(file: String) = ids.mapNotNull { id ->
        runCatching { root.resolve("cpu$id/$file").readText().trim().toInt() }
            .getOrNull()?.takeIf { it > 0 }?.let { id to it }
    }
    val scores = rank("cpu_capacity").ifEmpty { rank("cpufreq/cpuinfo_max_freq") }
    val top = scores.maxOfOrNull { it.second } ?: return emptyList()
    val distinctValues = scores.map { it.second }.toSet().size
    // If all cores report the exact same sysfs value on a big.LITTLE phone, treat as inconclusive.
    if (scores.size > 1 && distinctValues == 1) return emptyList()
    return scores.filter { it.second == top }.map { it.first }
}

/**
 * Pins the current worker thread to the fastest available CPU core.
 * Uses sysfs capacity/max_freq when readable and informative; otherwise actively
 * benchmarks each core briefly (~2-5 ms per core) so SELinux-restricted ROMs still
 * target the true prime/big core instead of drifting onto an efficiency core.
 */
internal fun selectAndPinFastestCore(cpuCount: Int): Int? {
    val sysfsCandidates = fastestCores()
    if (sysfsCandidates.isNotEmpty()) {
        sysfsCandidates.firstOrNull { Workloads.pin(it) == it }?.let { return it }
    }

    val limit = cpuCount.coerceIn(1, 64)
    var bestCpu: Int? = null
    var bestNanos = Long.MAX_VALUE
    for (cpu in 0 until limit) {
        if (Workloads.pin(cpu) != cpu) continue
        // Short warmup to ramp the core before timing.
        Workloads.probe(cpu, 25_000)
        val t0 = System.nanoTime()
        Workloads.probe(cpu + 100, 150_000)
        val elapsed = System.nanoTime() - t0
        if (elapsed > 0 && elapsed < bestNanos) {
            bestNanos = elapsed
            bestCpu = cpu
        }
    }
    return bestCpu?.takeIf { Workloads.pin(it) == it }
}
