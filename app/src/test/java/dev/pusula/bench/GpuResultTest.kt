package dev.pusula.bench

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GpuResultTest {
    private val sample = GpuResult(
        time = 500L,
        renderer = "Adreno (TM) 840",
        vendor = "Qualcomm",
        glVersion = "OpenGL ES 3.2",
        rates = listOf(40.0, 20.0, 80.0, 10.0),
        startTemp = 28.0,
        endTemp = 31.2,
        thermal = 0,
        power = PowerStats(9.5, 14.2),
    )

    @Test fun computesGeometricMeanScore() {
        // geomean(40, 20, 80, 10) = (640_000)^(1/4) = 28.28427 -> * 50 = 1414
        assertEquals(1414, sample.score)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongWorkloadCount() {
        sample.copy(rates = listOf(10.0, 20.0, 30.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveRates() {
        sample.copy(rates = listOf(10.0, 0.0, 20.0, 30.0))
    }

    @Test fun historyRoundTripAndMalformedPowerResilience() {
        val encoded = History.encodeGpu(listOf(sample))
        assertEquals(listOf(sample), History.decodeGpu(encoded))

        val brokenPower = JSONArray(encoded)
        brokenPower.getJSONArray(0).put(9, JSONArray("[10,2]"))
        val decoded = History.decodeGpu(brokenPower.toString()).single()
        assertNull(decoded.power)
        assertEquals(sample.copy(power = null), decoded)
    }
}
