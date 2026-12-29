package dev.pusula.bench

import android.os.Build
import android.os.PowerManager
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StressDeviceTest {
    @Test fun stress30() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val power = context.getSystemService(PowerManager::class.java)
        val progress = mutableListOf<Float>()
        val result = runBlocking(Dispatchers.Default) {
            Benchmark(cpuCount()).stress(30, { context.temperature() }, {
                if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else null
            }) { p, _ -> progress.add(p) }
        }
        assertEquals(31, progress.size)
        assertEquals(1f, progress.last(), 0f)
        assertEquals(30, result.rates.size)
        assertTrue(result.retention.isFinite())
        assertEquals(result, History.decodeStress(History.encodeStress(listOf(result))).single())
        android.util.Log.i("PusulaTest", "Retention=${result.retention} thermal=${result.thermal}")
    }
}
