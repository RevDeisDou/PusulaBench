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
    private enum class CurrentUnit {
        MILLIAMPS,
        MICROAMPS,
    }

    private var externalPowerSeen = false
    private var lockedUnit: CurrentUnit? = null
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

        val absCurrent = abs(currentUa.toLong())
        val unit = when (absCurrent) {
            in MIN_CURRENT_MA..MAX_CURRENT_MA -> CurrentUnit.MILLIAMPS
            in MIN_CURRENT_UA..MAX_CURRENT_UA -> CurrentUnit.MICROAMPS
            else -> return snapshot()
        }

        val currentLocked = lockedUnit
        if (currentLocked != null && currentLocked != unit) return snapshot()

        val divisor = if (unit == CurrentUnit.MILLIAMPS) 1_000_000.0 else 1_000_000_000.0
        val watts = (absCurrent.toDouble() * voltageMv.toDouble()) / divisor
        if (!watts.isFinite() || watts <= 0.0 || watts > MAX_WATTS) return snapshot()

        if (currentLocked == null) lockedUnit = unit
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
        const val MIN_CURRENT_MA = 50L
        const val MAX_CURRENT_MA = 9_999L
        const val MIN_CURRENT_UA = 10_000L
        const val MAX_CURRENT_UA = 15_000_000L
        const val MIN_VOLTAGE_MV = 2_500
        const val MAX_VOLTAGE_MV = 9_500
        const val MAX_WATTS = 100.0
    }
}
