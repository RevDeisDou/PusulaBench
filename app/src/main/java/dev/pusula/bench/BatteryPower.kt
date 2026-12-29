package dev.pusula.bench

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

// One instance per benchmark. The normal and stress runners share the same
// sampling clock. A plugged-in battery cannot measure whole-device demand.
internal class BatteryPower(private val context: Context, initiallyPlugged: Boolean?) {
    private val battery: BatteryManager? = context.getSystemService(BatteryManager::class.java)
    private val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private val meter = PowerMeter()

    init {
        if (initiallyPlugged == true) meter.add(null, null, true)
    }

    private fun state(): Intent? = runCatching { context.registerReceiver(null, filter) }.getOrNull()

    private fun plugged(intent: Intent?): Boolean? {
        if (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING)
            return true
        return intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.takeIf { it >= 0 }?.let { it != 0 }
    }

    fun sample(): PowerStats? {
        val intent = state()
        val current = runCatching {
            battery?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        return meter.add(current, voltage, plugged(intent))
    }

    fun finish(): PowerStats? = if (plugged(state()) == true) null else meter.snapshot()
}
