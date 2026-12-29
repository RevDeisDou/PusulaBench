package dev.pusula.bench

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

internal fun Context.temperature(): Double? =
    registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        ?.takeIf { it in -500..1000 }?.div(10.0)

internal fun cpuCount() = Runtime.getRuntime().availableProcessors().coerceIn(1, 64)

class MainActivity : ComponentActivity() {
    private var job: Job? = null
    private var progress by mutableStateOf<Float?>(null)
    private var stage by mutableStateOf("")
    private var history by mutableStateOf(emptyList<RunResult>())
    private var modernHistory by mutableStateOf(emptyList<RunResult>())
    private var gpuHistory by mutableStateOf(emptyList<GpuResult>())
    private var stressHistory by mutableStateOf(emptyList<StressResult>())
    private var cpuFeatureSet by mutableStateOf(CpuFeatureSet(0, emptyList()))
    private var gpuInfo by mutableStateOf("")
    private var live by mutableStateOf<LiveSample?>(null)
    private var monitoring by mutableStateOf("Shizuku isteğe bağlı")
    private lateinit var monitor: Monitoring
    private var readiness by mutableStateOf<Readiness?>(null)
    private var preview: Job? = null

    private fun conditions(busy: Double?): Readiness {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return Readiness(
            if (scale > 0 && level in 0..scale) level * 100 / scale else null,
            battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?.takeIf { it in -500..1000 }?.div(10.0),
            battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.takeIf { it >= 0 }?.let { it != 0 },
            getSystemService(PowerManager::class.java)?.isPowerSaveMode == true, thermal(), busy
        )
    }

    override fun onStart() {
        super.onStart()
        preview = lifecycleScope.launch {
            snapshotFlow { progress == null }.collectLatest { idle ->
                if (!idle) return@collectLatest
                val meter = Sampler(cpuCount())
                while (isActive) {
                    val status = withContext(Dispatchers.IO) {
                        val usage = meter.update(SystemClock.elapsedRealtime(), 0, monitor.stats(), emptyList()).usage
                        conditions(usage.filterNotNull().takeIf { it.isNotEmpty() }?.average())
                    }
                    if (progress == null) readiness = status
                    delay(if (status.busy == null) 1500L else 3000L)
                }
            }
        }
    }

    override fun onDestroy() {
        monitor.close()
        super.onDestroy()
    }

    private fun thermal(): Int? = if (Build.VERSION.SDK_INT >= 29)
        getSystemService(android.os.PowerManager::class.java).currentThermalStatus else null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                listOf(
                    History.read(this@MainActivity),
                    History.modern(this@MainActivity),
                    History.stress(this@MainActivity),
                    History.gpu(this@MainActivity),
                )
            }
            @Suppress("UNCHECKED_CAST")
            history = saved[0] as List<RunResult>
            @Suppress("UNCHECKED_CAST")
            modernHistory = saved[1] as List<RunResult>
            @Suppress("UNCHECKED_CAST")
            stressHistory = saved[2] as List<StressResult>
            @Suppress("UNCHECKED_CAST")
            gpuHistory = saved[3] as List<GpuResult>
            cpuFeatureSet = withContext(Dispatchers.IO) { CpuFeatures.detect() }
            gpuInfo = withContext(Dispatchers.IO) { GpuBenchmark.probeInfo().renderer }
        }
        monitor = Monitoring(this) { monitoring = it }
        val soc = DeviceInfo.socName()
        val device = DeviceInfo.deviceName()
        val threads = cpuCount()
        setContent {
            BenchScreen(device, soc, threads, progress, stage, history,
                onStart = { start(threads, it) }, onCancel = { job?.cancel() },
                live = live, stressHistory = stressHistory, monitoring = monitoring,
                onMonitoring = { if (progress == null) monitor.connect() }, readiness = readiness,
                modernHistory = modernHistory, cpuFeatures = cpuFeatureSet.labels,
                gpuHistory = gpuHistory, gpuInfo = gpuInfo)
        }
    }

    private fun start(threads: Int, seconds: Int) {
        if (job?.isCompleted == false) return
        job = lifecycleScope.launch {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            progress = 0f
            stage = "Hazırlanıyor"
            var sampler: Job? = null
            try {
                val busy = readiness?.busy
                val initial = withContext(Dispatchers.IO) { conditions(busy) }
                if (initial.blocked) throw HeatLimit()
                val power = BatteryPower(applicationContext, initial.charging)
                val points = mutableListOf<CpuPoint>()
                val began = CompletableDeferred<Long>()
                var split: Long? = null
                var duration = 0L
                sampler = launch {
                    val base = began.await()
                    val meter = Sampler(threads)
                    var next = base + 500L
                    while (isActive) {
                        delay((next - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                        val (sample, point) = withContext(Dispatchers.IO) {
                            val reading = meter.sample(monitor.stats()).copy(power = power.sample())
                            val ms = SystemClock.elapsedRealtime() - base
                            reading to CpuPoint(ms, reading.mhz, thermal())
                        }
                        points.add(point)
                        live = sample
                        do { next += 1000L } while (next <= SystemClock.elapsedRealtime())
                    }
                }
                suspend fun finish(): RunTrace {
                    sampler.cancelAndJoin()
                    return RunTrace(initial, points.filter { it.ms <= duration }, split, duration)
                }
                val engine = Benchmark(threads)
                val owner = this
                var startTime = 0L
                val update: (Float, String) -> Unit = { p, label ->
                    val now = SystemClock.elapsedRealtime()
                    if (p == 0f) { startTime = now; began.complete(now) }
                    if ((seconds == 0 || seconds == -1) && p == 0.5f) split = now - startTime
                    if (p == 1f) duration = now - startTime
                    if (BuildConfig.DEBUG && (p == 0f || p == 0.5f || p == 1f)) {
                        android.util.Log.i("PusulaPhase", "$seconds $p ${android.os.SystemClock.elapsedRealtime()} ${android.os.Process.getElapsedCpuTime()}")
                    }
                    if ((thermal() ?: 0) >= 3) throw HeatLimit()
                    runOnUiThread { if (owner.isActive) { progress = p; stage = label } }
                }
                when {
                    seconds == 0 -> {
                        val result = withContext(Dispatchers.Default) { engine.run({ temperature() }, update) }
                        val trace = finish()
                        val traced = result.copy(trace = trace, power = withContext(Dispatchers.IO) { power.finish() })
                        history = withContext(NonCancellable + Dispatchers.IO) { History.save(this@MainActivity, traced) }
                    }
                    seconds == -1 -> {
                        val features = cpuFeatureSet.mask
                        val result = withContext(Dispatchers.Default) {
                            engine.runModern(features, { temperature() }, update)
                        }
                        val trace = finish()
                        val traced = result.copy(trace = trace, power = withContext(Dispatchers.IO) { power.finish() })
                        modernHistory = withContext(NonCancellable + Dispatchers.IO) {
                            History.saveModern(this@MainActivity, traced)
                        }
                    }
                    seconds == -2 -> {
                        val result = GpuBenchmark.run({ temperature() }, { thermal() }, update)
                        val trace = finish()
                        val traced = result.copy(trace = trace, power = withContext(Dispatchers.IO) { power.finish() })
                        gpuHistory = withContext(NonCancellable + Dispatchers.IO) {
                            History.saveGpu(this@MainActivity, traced)
                        }
                    }
                    else -> {
                        val result = withContext(Dispatchers.Default) {
                            engine.stress(seconds, { temperature() }, { thermal() }, update)
                        }
                        val trace = finish()
                        val traced = result.copy(trace = trace, power = withContext(Dispatchers.IO) { power.finish() })
                        stressHistory = withContext(NonCancellable + Dispatchers.IO) {
                            History.saveStress(this@MainActivity, traced)
                        }
                    }
                }
                stage = ""
            } catch (e: CancellationException) {
                stage = "Test iptal edildi. Sonuç kaydedilmedi."
                throw e
            } catch (e: HeatLimit) {
                stage = "Android yüksek sıcaklık bildirdi. Test durduruldu."
            } catch (e: LinkageError) {
                stage = "Ölçüm motoru yüklenemedi."
            } catch (e: Exception) {
                android.util.Log.e("Pusula", "Benchmark", e)
                stage = "Test tamamlanamadı. Tekrar dene."
            } finally {
                sampler?.cancel()
                readiness = null
                live = null
                progress = null
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onStop() {
        preview?.cancel()
        readiness = null
        job?.cancel()
        super.onStop()
    }
}
