package dev.pusula.bench

import org.junit.Assert.*
import org.junit.Test

class ScoreScaleTest {
    @Test fun legacyAndCurrentRowsUseTheSameScale() {
        for (n in listOf(3,5)) {
            val r = RunResult(100,8,List(n) { 10000.0 },List(n) { 50000.0 },null,null)
            val other = r.copy(multi = List(n) { 60000.0 })
            assertEquals(200,r.singleScore)
            assertEquals(1000,r.multiScore)
            assertEquals(1200,other.multiScore)
            assertEquals(200,other.multiScore-r.multiScore)
            assertEquals(5.0,r.scaling,0.00001)
            assertEquals(listOf(r,other), History.decode(History.encode(listOf(r,other))))
        }
    }

    @Test fun roundingNeverChangesTheMeasuredRatio() {
        val result = RunResult(1,8,List(5){7788.0},List(5){47353.0},null,null)
        assertEquals(156,result.singleScore)
        assertEquals(947,result.multiScore)
        assertEquals(47353.0 / 7788.0,result.scaling,0.000001)
        assertEquals(7788.0 / (47353 + 7788),result.singleShare,0.000001)
    }

    @Test fun geometricMeanIsCalculatedBeforeConversion() {
        val result = RunResult(1,8,listOf(50.0,400.0,1350.0), List(3) { 1.0 }, null, null)
        assertEquals(6,result.singleScore)
        assertEquals(1,result.multiScore)
    }

    @Test fun v3SixWorkloadScaleAndRoundTrip() {
        val v3 = RunResult(100, 8, List(6) { 125.0 }, List(6) { 625.0 }, 28.0, 31.0, 6)
        assertEquals(250, v3.singleScore)
        assertEquals(1250, v3.multiScore)
        assertEquals(5.0, v3.scaling, 0.00001)
        assertEquals(listOf(v3), History.decode(History.encode(listOf(v3))))
    }
}
