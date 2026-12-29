package dev.pusula.bench

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BenchDeviceTest {
    @Test fun fullCpu() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val progress = mutableListOf<Float>()
        val result = runBlocking(Dispatchers.Default) {
            Benchmark(cpuCount()).run({ context.temperature() }) { p, _ -> progress.add(p) }
        }
        assertEquals(61, progress.size)
        assertEquals(1f, progress.last(), 0f)
        assertTrue(progress.zipWithNext().all { it.first < it.second })
        android.util.Log.i("PusulaTest", "Pinned CPU ${result.core}")
        assertTrue(result.singleScore > 0 && result.multiScore > 0)
        if (InstrumentationRegistry.getArguments().getString("saveRun") == "yes") {
            History.save(context, result)
            assertEquals(result, History.read(context).first())
        }
        android.util.Log.i("PusulaTest", "CPU v2 ${result.singleScore} / ${result.multiScore} $result")
    }
}
