package dev.pusula.bench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PowerStatsTest {
    @Test fun powerStatsValidatesBounds() {
        val valid = PowerStats(averageWatts = 2.5, peakWatts = 4.0)
        assertEquals(2.5, valid.averageWatts, 1e-9)
        assertEquals(4.0, valid.peakWatts, 1e-9)

        val equal = PowerStats(averageWatts = 0.0, peakWatts = 0.0)
        assertEquals(0.0, equal.averageWatts, 1e-9)
    }

    @Test(expected = IllegalArgumentException::class)
    fun powerStatsRejectsNegativeAverage() {
        PowerStats(averageWatts = -0.1, peakWatts = 1.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun powerStatsRejectsPeakBelowAverage() {
        PowerStats(averageWatts = 3.0, peakWatts = 2.9)
    }

    @Test(expected = IllegalArgumentException::class)
    fun powerStatsRejectsNaNAndInfinity() {
        PowerStats(averageWatts = Double.NaN, peakWatts = 1.0)
    }

    @Test fun computesAverageAndPeakForEqualIntervalSamples() {
        val meter = PowerMeter()
        assertNull(meter.snapshot())

        // 500 mA * 4.0 V = 2.0 W
        val s1 = meter.add(currentUa = -500_000, voltageMv = 4_000, plugged = false)
        assertNotNull(s1)
        assertEquals(2.0, s1!!.averageWatts, 1e-9)
        assertEquals(2.0, s1.peakWatts, 1e-9)

        // 1.5 A * 4.0 V = 6.0 W
        val s2 = meter.add(currentUa = -1_500_000, voltageMv = 4_000, plugged = false)
        assertNotNull(s2)
        assertEquals(4.0, s2!!.averageWatts, 1e-9)
        assertEquals(6.0, s2.peakWatts, 1e-9)

        // 1.0 A * 3.8 V = 3.8 W
        val s3 = meter.add(currentUa = -1_000_000, voltageMv = 3_800, plugged = false)
        assertNotNull(s3)
        assertEquals((2.0 + 6.0 + 3.8) / 3.0, s3!!.averageWatts, 1e-9)
        assertEquals(6.0, s3.peakWatts, 1e-9)
        assertEquals(s3, meter.snapshot())
    }

    @Test fun computesAverageAndPeakForMilliampDevices() {
        val meter = PowerMeter()

        // 1200 mA * 3.9 V = 4.68 W (OPPO/Realme mA reporting)
        val s1 = meter.add(currentUa = -1_200, voltageMv = 3_900, plugged = false)
        assertNotNull(s1)
        assertEquals(4.68, s1!!.averageWatts, 1e-9)
        assertEquals(4.68, s1.peakWatts, 1e-9)

        // 1800 mA * 4.0 V = 7.2 W
        val s2 = meter.add(currentUa = -1_800, voltageMv = 4_000, plugged = false)
        assertNotNull(s2)
        assertEquals((4.68 + 7.2) / 2.0, s2!!.averageWatts, 1e-9)
        assertEquals(7.2, s2.peakWatts, 1e-9)

        // Reversed positive sign: 1000 mA * 3.8 V = 3.8 W
        val s3 = meter.add(currentUa = 1_000, voltageMv = 3_800, plugged = false)
        assertNotNull(s3)
        assertEquals((4.68 + 7.2 + 3.8) / 3.0, s3!!.averageWatts, 1e-9)
        assertEquals(7.2, s3.peakWatts, 1e-9)
        assertEquals(s3, meter.snapshot())
    }

    @Test fun supportsReversedSignDevices() {
        val normalUa = PowerMeter()
        val reversedUa = PowerMeter()
        val nUa = normalUa.add(currentUa = -800_000, voltageMv = 3_900, plugged = false)
        val rUa = reversedUa.add(currentUa = 800_000, voltageMv = 3_900, plugged = false)
        assertEquals(nUa, rUa)
        assertEquals(3.12, rUa!!.averageWatts, 1e-9)
        assertEquals(3.12, rUa.peakWatts, 1e-9)

        val normalMa = PowerMeter()
        val reversedMa = PowerMeter()
        val nMa = normalMa.add(currentUa = -800, voltageMv = 3_900, plugged = false)
        val rMa = reversedMa.add(currentUa = 800, voltageMv = 3_900, plugged = false)
        assertEquals(nMa, rMa)
        assertEquals(3.12, rMa!!.averageWatts, 1e-9)
        assertEquals(3.12, rMa.peakWatts, 1e-9)
    }

    @Test fun supportsDualCell2sVoltages() {
        val maMeter = PowerMeter()
        val ma1 = maMeter.add(currentUa = -1_200, voltageMv = 7_800, plugged = false)
        assertEquals(9.36, ma1!!.averageWatts, 1e-9)
        val ma2 = maMeter.add(currentUa = -1_000, voltageMv = 9_500, plugged = false)
        assertEquals((9.36 + 9.5) / 2.0, ma2!!.averageWatts, 1e-9)
        assertEquals(9.5, ma2.peakWatts, 1e-9)

        val uaMeter = PowerMeter()
        val ua1 = uaMeter.add(currentUa = -1_200_000, voltageMv = 7_800, plugged = false)
        assertEquals(9.36, ua1!!.averageWatts, 1e-9)
        val ua2 = uaMeter.add(currentUa = -1_000_000, voltageMv = 9_500, plugged = false)
        assertEquals((9.36 + 9.5) / 2.0, ua2!!.averageWatts, 1e-9)
        assertEquals(9.5, ua2.peakWatts, 1e-9)
    }

    @Test fun locksUnitToMicroampsForSession() {
        val meter = PowerMeter()
        val baseline = meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = false)
        assertNotNull(baseline)

        // Samples in the mA range are ignored once the session is locked to uA.
        val milliampOutliers = listOf(-50, 50, -500, 1_200, -9_999, 9_999)
        for (outlier in milliampOutliers) {
            assertEquals(baseline, meter.add(currentUa = outlier, voltageMv = 4_000, plugged = false))
        }
        assertEquals(baseline, meter.snapshot())

        // Subsequent uA sample is still accepted.
        val next = meter.add(currentUa = -1_500_000, voltageMv = 4_000, plugged = false)
        assertEquals(5.0, next!!.averageWatts, 1e-9)
        assertEquals(6.0, next.peakWatts, 1e-9)
    }

    @Test fun locksUnitToMilliampsForSession() {
        val meter = PowerMeter()
        val baseline = meter.add(currentUa = -1_200, voltageMv = 4_000, plugged = false)
        assertNotNull(baseline)
        assertEquals(4.8, baseline!!.averageWatts, 1e-9)

        // Samples in the uA range are ignored once the session is locked to mA.
        val microampOutliers = listOf(-10_000, 10_000, -1_200_000, 2_000_000, 15_000_000)
        for (outlier in microampOutliers) {
            assertEquals(baseline, meter.add(currentUa = outlier, voltageMv = 4_000, plugged = false))
        }
        assertEquals(baseline, meter.snapshot())

        // Subsequent mA sample is still accepted.
        val next = meter.add(currentUa = -800, voltageMv = 4_000, plugged = false)
        assertEquals(4.0, next!!.averageWatts, 1e-9)
        assertEquals(4.8, next.peakWatts, 1e-9)
    }

    @Test fun skipsInvalidAndOutlierSamples() {
        val meter = PowerMeter()

        // Valid baseline: 1.0 A * 4.0 V = 4.0 W (locks session to uA)
        val baseline = meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = false)
        assertNotNull(baseline)

        val invalidSamples = listOf(
            Triple(null, 4_000, false),
            Triple(-1_000_000, null, false),
            Triple(-1_000_000, 4_000, null), // unknown plugged state
            Triple(0, 4_000, false),
            Triple(-49, 4_000, false), // below noise threshold
            Triple(49, 4_000, false), // below noise threshold
            Triple(Int.MIN_VALUE, 4_000, false),
            Triple(Int.MAX_VALUE, 4_000, false),
            Triple(-15_000_001, 4_000, false), // above max current bound
            Triple(15_000_001, 4_000, false), // above max current bound
            Triple(-1_000_000, 0, false),
            Triple(-1_000_000, -3_800, false),
            Triple(-1_000_000, 2_499, false), // below min voltage bound
            Triple(-1_000_000, 9_501, false), // above max 2S voltage bound
            Triple(-1_000_000, 3_800_000, false), // uV scale voltage
            Triple(-15_000_000, 9_500, false), // 142.5 W > 100 W
            Triple(-11_000_000, 9_500, false), // 104.5 W > 100 W
            Triple(12_500_001, 8_000, false), // 100.000008 W > 100 W
        )

        for ((current, voltage, plugged) in invalidSamples) {
            assertEquals(baseline, meter.add(current, voltage, plugged))
        }
        assertEquals(baseline, meter.snapshot())
    }

    @Test fun rejectsSpikeAbove100WattsBeforeLockingUnit() {
        val meter = PowerMeter()
        assertNull(meter.add(currentUa = -15_000_000, voltageMv = 9_500, plugged = false))
        assertNull(meter.snapshot())

        // The rejected uA spike must not lock the session unit.
        val validMa = meter.add(currentUa = -1_000, voltageMv = 7_800, plugged = false)
        assertNotNull(validMa)
        assertEquals(7.8, validMa!!.averageWatts, 1e-9)
        assertEquals(7.8, validMa.peakWatts, 1e-9)
    }

    @Test fun acceptsBoundaryValues() {
        val uaMeter = PowerMeter()
        val uaLow = uaMeter.add(currentUa = -10_000, voltageMv = 2_500, plugged = false)
        assertEquals(0.025, uaLow!!.averageWatts, 1e-9)

        val uaMid = uaMeter.add(currentUa = 15_000_000, voltageMv = 5_000, plugged = false)
        assertEquals((0.025 + 75.0) / 2.0, uaMid!!.averageWatts, 1e-9)
        assertEquals(75.0, uaMid.peakWatts, 1e-9)

        val uaMaxPower = uaMeter.add(currentUa = 12_500_000, voltageMv = 8_000, plugged = false)
        assertEquals((0.025 + 75.0 + 100.0) / 3.0, uaMaxPower!!.averageWatts, 1e-9)
        assertEquals(100.0, uaMaxPower.peakWatts, 1e-9)

        val maMeter = PowerMeter()
        val maLow = maMeter.add(currentUa = -50, voltageMv = 2_500, plugged = false)
        assertEquals(0.125, maLow!!.averageWatts, 1e-9)

        val maHigh = maMeter.add(currentUa = 9_999, voltageMv = 9_500, plugged = false)
        assertEquals((0.125 + 94.9905) / 2.0, maHigh!!.averageWatts, 1e-9)
        assertEquals(94.9905, maHigh.peakWatts, 1e-9)
    }

    @Test fun anyPluggedTrueReturnsNullForEntireSession() {
        val meter = PowerMeter()
        assertNotNull(meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = false))

        assertNull(meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = true))
        assertNull(meter.snapshot())

        // Subsequent unplugged valid samples still yield null.
        assertNull(meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = false))
        assertNull(meter.snapshot())
    }

    @Test fun unknownPluggedAloneProducesNull() {
        val meter = PowerMeter()
        assertNull(meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = null))
        assertNull(meter.snapshot())
    }
}
