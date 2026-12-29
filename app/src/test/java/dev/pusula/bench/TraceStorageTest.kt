package dev.pusula.bench

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class TraceStorageTest {
    private val start = Readiness(55, 29.1, false, false, 0, 13.25)
    private val points = listOf(CpuPoint(0, listOf(1000, null), 0), CpuPoint(1200, listOf(925, 2000), 1))
    private val trace = RunTrace(start, points, 30000, 60000)
    private val run = RunResult(123, 2, List(5) { 300.0 }, List(5) { 510.0 }, 29.1, 30.0, 1, trace)

    @Test fun normalWithOldRows() {
        val legacy = History.decode("[[22,2,[1,2,3],[2,4,6],null,29.2],[23,2,[1,2,3,4,5],[2,4,6,8,10],30,32,1]]")
        assertEquals(2,legacy.size)
        assertTrue(legacy.all { it.trace == null })
        val rows = listOf(run) + legacy
        assertEquals(rows,History.decode(History.encode(rows)))
    }

    @Test fun stressKeepsMissingSensorsAndLongSeries() {
        val missing = Readiness(null,null,null,false,null,null)
        val samples = List(180) { CpuPoint(it * 1000L, List(8) { null }, null) }
        val result = StressResult(123,180,List(180) { 12.0 },null,null,null,
            RunTrace(missing,samples,null,180000))
        val old = History.decodeStress("[[42,30,${JSONArray(List(30) { 5 })},28,29,0]]").single()
        assertNull(old.trace)
        val rows = listOf(result,old)
        assertEquals(rows,History.decodeStress(History.encodeStress(rows)))
    }

    @Test fun invalidTraceDoesNotEraseScore() {
        val rows = JSONArray(History.encode(listOf(run)))
        val data = rows.getJSONArray(0).getJSONArray(7)
        data.put(2,70000)
        assertEquals(run.copy(trace=null),History.decode(rows.toString()).single())
        data.put(2,30000)
        data.getJSONArray(4).getJSONArray(1).put(0,0)
        assertEquals(run.copy(trace=null),History.decode(rows.toString()).single())
    }
}
