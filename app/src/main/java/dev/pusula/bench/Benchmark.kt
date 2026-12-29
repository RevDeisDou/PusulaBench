package dev.pusula.bench

import androidx.annotation.Keep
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
    external fun pin(cpu: Int): Int
    external fun run(kind: Int, seed: Int): Int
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
    val singleScore = points(singleRate)
    val multiScore = points(multiRate)
    val scaling = multiRate / singleRate
    val singleShare = singleRate / (singleRate + multiRate)

    // Convert only at the display boundary. Both profiles retain the original rates.
    private fun points(rate: Double) = (rate / 50.0).roundToInt().coerceAtLeast(1)

    private fun geometricMean(rates: List<Double>): Double {
        require(rates.size in listOf(3, 5) && rates.all { it.isFinite() && it > 0.0 })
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

    private class Workers(val size: Int, val ctx: kotlin.coroutines.CoroutineContext) {
        val pool = Executors.newFixedThreadPool(size)

        fun measure(kind: Int, millis: Long): Double {
            ctx.ensureActive()
            val ready = CountDownLatch(size)
            val go = CountDownLatch(1)
            val end = AtomicLong()
            val tasks = List(size) { worker ->
                pool.submit<Int> {
                    ready.countDown()
                    go.await()
                    val deadline = end.get()
                    var count = 0
                    while (ctx.isActive && !Thread.currentThread().isInterrupted && System.nanoTime() < deadline) {
                        Workloads.run(kind, worker * 1_000_003 + count)
                        if (System.nanoTime() <= deadline) count++
                    }
                    count
                }
            }
            check(ready.await(5, TimeUnit.SECONDS))
            end.set(System.nanoTime() + millis * 1_000_000L)
            go.countDown()
            val count = tasks.sumOf { it.get(5, TimeUnit.SECONDS) }
            ctx.ensureActive()
            return count * 1000.0 / millis
        }
    }

    suspend fun run(
        temperature: () -> Double?,
        onProgress: (Float, String) -> Unit
    ): RunResult {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        val names = listOf("Tamsayı", "Matris", "Görüntü", "Sıkıştırma", "Fizik")
        for (kind in names.indices) {
            val first = Workloads.run(kind, 42)
            check(first == Workloads.run(kind, 42) && first != Workloads.run(kind, 43))
        }
        val startTemp = temperature()
        var core: Int? = null
        var elapsed = 0L
        fun phase(size: Int, single: Boolean): List<Double> {
            val workers = Workers(size, ctx)
            try {
                if (single) {
                    val candidates = fastestCores()
                    core = workers.pool.submit<Int?> {
                        candidates.firstOrNull { Workloads.pin(it) == it }
                    }.get(5, TimeUnit.SECONDS)
                }
                val name = if (single) "Tek çekirdek" else "Çok çekirdek"
                return names.mapIndexed { kind, workload ->
                    fun sample(duration: Long, part: String): Double {
                        onProgress(elapsed / 60000f, "$name · $workload · $part")
                        elapsed += duration
                        return workers.measure(kind, duration)
                    }
                    sample(500, "Isınma")
                    List(5) { sample(1100, "${it+1}/5") }.sorted()[2]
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

    suspend fun stress(seconds: Int, temperature: () -> Double?, thermal: () -> Int?,
                       onProgress: (Float, String) -> Unit): StressResult {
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
                onProgress(i.toFloat()/seconds, "Stres · Matris · $i / $seconds sn")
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
    return scores.filter { it.second == top }.map { it.first }
}
