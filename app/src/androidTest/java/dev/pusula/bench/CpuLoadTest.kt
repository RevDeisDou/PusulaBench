package dev.pusula.bench

import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test

class CpuLoadTest {
    @Test fun sampleLoad() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun mark(step: Int) {
            val time = SystemClock.elapsedRealtime()
            val cpu = Process.getElapsedCpuTime()
            Log.i("PusulaLoad", "sample $step $time $cpu")
        }
        mark(-1)
        SystemClock.sleep(2500)
        val result = runBlocking(Dispatchers.Default) {
            Benchmark(cpuCount()).run({ context.temperature() }) { p, _ ->
                mark((p * 60).toInt())
            }
        }
        check(result.singleScore > 0 && result.multiScore > 0)
        Log.i("PusulaLoad", "threads=${result.threads} battery=${result.startTemp}->${result.endTemp}")
    }
}
