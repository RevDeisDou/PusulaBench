package dev.pusula.bench

import android.os.BatteryManager
import android.content.Intent
import android.content.IntentFilter
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class BatteryPowerDeviceTest {
    @Test fun sampleBattery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(BatteryManager::class.java)
        val source = BatteryPower(context, null)
        val connected = BatteryPower(context, true)
        repeat(3) {
            val state = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val ua = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val mv = state?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            val stats = source.sample()
            android.util.Log.i("PusulaPowerTest", "currentUa=$ua voltageMv=$mv measured=$stats")
            assertNull(connected.sample())
            if (stats != null) assertTrue(stats.averageWatts > 0 && stats.peakWatts >= stats.averageWatts)
            Thread.sleep(1000)
        }
        assertNull(connected.finish())
    }
}
