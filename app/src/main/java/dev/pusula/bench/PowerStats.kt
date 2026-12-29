package dev.pusula.bench

import kotlin.math.abs

public data class PowerStats(
    val averageWatts: Double,
    val peakWatts: Double,
) {
    init {
        require(averageWatts.isFinite() && averageWatts >= 0.0) {
            "averageWatts must be finite and non-negative"
        }
        require(peakWatts.isFinite() && peakWatts >= averageWatts) {
            "peakWatts must be finite and >= averageWatts"
        }
    }
}

internal class PowerMeter {
    private var externalPowerSeen = false
    private var count = 0
    private var sumWatts = 0.0
    private var peakWatts = 0.0

    fun add(currentUa: Int?, voltageMv: Int?, plugged: Boolean?): PowerStats? {
        if (plugged == true) {
            externalPowerSeen = true
            return null
        }
        if (externalPowerSeen) return null
        if (plugged == null || currentUa == null || voltageMv == null) return snapshot()
        if (voltageMv !in MIN_VOLTAGE_MV..MAX_VOLTAGE_MV) return snapshot()

        val absCurrentUa = abs(currentUa.toLong())
        if (absCurrentUa !in MIN_CURRENT_UA..MAX_CURRENT_UA) return snapshot()

        val watts = (absCurrentUa.toDouble() * voltageMv.toDouble()) / 1_000_000_000.0
        if (!watts.isFinite() || watts <= 0.0) return snapshot()

        count++
        sumWatts += watts
        if (watts > peakWatts) peakWatts = watts
        return snapshot()
    }

    fun snapshot(): PowerStats? {
        if (externalPowerSeen || count == 0) return null
        val average = sumWatts / count
        return PowerStats(
            averageWatts = average,
            peakWatts = maxOf(peakWatts, average),
        )
    }

    private companion object {
        const val MIN_CURRENT_UA = 10_000L
        const val MAX_CURRENT_UA = 10_000_000L
        const val MIN_VOLTAGE_MV = 2_500
        const val MAX_VOLTAGE_MV = 5_000
    }
}
