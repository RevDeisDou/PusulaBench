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

    @Test fun supportsReversedSignDevices() {
        val normal = PowerMeter()
        val reversed = PowerMeter()

        val n = normal.add(currentUa = -800_000, voltageMv = 3_900, plugged = false)
        val r = reversed.add(currentUa = 800_000, voltageMv = 3_900, plugged = false)

        assertEquals(n, r)
        assertEquals(3.12, r!!.averageWatts, 1e-9)
        assertEquals(3.12, r.peakWatts, 1e-9)
    }

    @Test fun skipsInvalidUnsupportedMaScaleAndOutlierSamples() {
        val meter = PowerMeter()

        // Valid baseline: 1.0 A * 4.0 V = 4.0 W
        val baseline = meter.add(currentUa = -1_000_000, voltageMv = 4_000, plugged = false)
        assertNotNull(baseline)

        val invalidSamples = listOf(
            Triple(null, 4_000, false),
            Triple(-1_000_000, null, false),
            Triple(-1_000_000, 4_000, null), // unknown plugged state
            Triple(0, 4_000, false),
            Triple(Int.MIN_VALUE, 4_000, false),
            Triple(Int.MAX_VALUE, 4_000, false),
            Triple(-500, 4_000, false), // mA scale misreport
            Triple(1_200, 4_000, false), // mA scale misreport
            Triple(-9_999, 4_000, false), // just below min current bound
            Triple(-10_000_001, 4_000, false), // above max current bound
            Triple(-1_000_000, 0, false),
            Triple(-1_000_000, -3_800, false),
            Triple(-1_000_000, 2_499, false), // below min voltage bound
            Triple(-1_000_000, 5_001, false), // above max voltage bound
            Triple(-1_000_000, 3_800_000, false), // uV scale voltage
        )

        for ((current, voltage, plugged) in invalidSamples) {
            assertEquals(baseline, meter.add(current, voltage, plugged))
        }
        assertEquals(baseline, meter.snapshot())
    }

    @Test fun acceptsBoundaryValues() {
        val meter = PowerMeter()
        val low = meter.add(currentUa = -10_000, voltageMv = 2_500, plugged = false)
        assertEquals(0.025, low!!.averageWatts, 1e-9)

        val high = meter.add(currentUa = 10_000_000, voltageMv = 5_000, plugged = false)
        assertEquals((0.025 + 50.0) / 2.0, high!!.averageWatts, 1e-9)
        assertEquals(50.0, high.peakWatts, 1e-9)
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
