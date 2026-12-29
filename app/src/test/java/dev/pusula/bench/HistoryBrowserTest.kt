package dev.pusula.bench

import org.junit.Assert.*
import org.junit.Test

class HistoryBrowserTest {
    private fun normal(time: Long, size: Int) =
        RunResult(time, 8, List(size) { 2500.0 }, List(size) { 50000.0 }, null, null)
    private fun normalV3(time: Long) =
        RunResult(time, 8, List(6) { 100.0 }, List(6) { 500.0 }, null, null)
    private val runs = listOf(normal(20, 3), normalV3(40), normal(10, 5))
    private val modern = listOf(normalV3(35))
    private val gpu = listOf(GpuResult(32, "Adreno 840", "Qualcomm", "OpenGL ES 3.2", listOf(20.0, 30.0, 40.0, 50.0), 28.0, 30.0, 0))
    private val stress = listOf(StressResult(30, 30, List(30) { 2000.0 }, null, null, null))
    private fun times(filter: HistoryFilter) = historyRows(runs, stress, filter, modern, gpu).map { it.time }

    @Test fun newestFirstAcrossModes() {
        assertEquals(listOf(40L, 35L, 32L, 30L, 20L, 10L), times(HistoryFilter.All))
        val latest = historyRows(runs, stress, HistoryFilter.All, modern, gpu).first() as HistoryEntry.Normal
        assertSame(runs[1], latest.run)
        assertEquals(1000, latest.run.multiScore)
    }
    @Test fun filterProfiles() {
        assertEquals(listOf(20L, 10L), times(HistoryFilter.CpuV1))
        assertEquals(listOf(40L), times(HistoryFilter.CpuV2))
        assertEquals(listOf(35L), times(HistoryFilter.Modern))
        assertEquals(listOf(32L), times(HistoryFilter.Gpu))
        assertEquals(listOf(30L), times(HistoryFilter.Stress))
        assertTrue(historyRows(runs, emptyList(), HistoryFilter.Stress).isEmpty())
    }
}
