package dev.pusula.bench

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class PowerHistoryTest {
    private val power = PowerStats(4.251, 7.853)
    private val run = RunResult(100, 8, List(5){ 4000.0 }, List(5){ 14000.0 }, 26.0, 27.0, power = power)
    private val stress = StressResult(200, 30, List(30){ 1500.0 }, null, null, 0, power = power)

    @Test fun bothModesRetainPowerWithOldRows() {
        val oldRun = History.decode("[[1,8,[2,3,4],[5,6,7],null,null]]").single()
        val oldStress = History.decodeStress("[[2,30,${JSONArray(List(30){3})},null,null,0,null]]").single()
        assertNull(oldRun.power)
        assertNull(oldStress.power)
        val normal = listOf(run, oldRun)
        val heavy = listOf(stress, oldStress)
        assertEquals(normal, History.decode(History.encode(normal)))
        assertEquals(heavy, History.decodeStress(History.encodeStress(heavy)))
    }

    @Test fun badPowerDoesNotInvalidatePerformance() {
        val raw = JSONArray(History.encode(listOf(run)))
        raw.getJSONArray(0).put(8, JSONArray("[7,4]"))
        assertEquals(run.copy(power = null), History.decode(raw.toString()).single())
        val heavy = JSONArray(History.encodeStress(listOf(stress)))
        heavy.getJSONArray(0).put(7, JSONArray("[null,4]"))
        assertEquals(stress.copy(power = null), History.decodeStress(heavy.toString()).single())
    }
}
