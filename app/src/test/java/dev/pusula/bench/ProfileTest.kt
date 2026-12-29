package dev.pusula.bench

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProfileTest {
    @Test fun migration() {
        val old = History.decode("[[42,8,[1,8,27],[1,8,27],null,32.5]]").single()
        assertNull(old.core)
        val v2 = RunResult(99, 8, List(5) { 10.0 }, List(5) { 70.0 }, 29.0, 30.0, 6)
        assertEquals(1, v2.multiScore)
        assertEquals(7.0, v2.scaling, 0.0001)
        val both = listOf(v2, old)
        assertEquals(both, History.decode(History.encode(both)))
    }
    @Test fun retention() {
        for (seconds in listOf(30,60,180)) {
            val r = StressResult(42,seconds,List(seconds) { if (it < 5) 100.0 else 80.0 },null,null,2)
            assertEquals(80.0, r.retention, 0.01)
            assertEquals(r, History.decodeStress(History.encodeStress(listOf(r))).single())
        }
    }
    @Test fun counters() {
        val meter = Sampler(2)
        val first = meter.update(100,10,"cpu0 10 0 0 90 0 0 0 0",listOf(1234,null))
        assertNull(first.appPercent)
        val next = meter.update(1100,1510,"cpu0 90 0 0 100 10 0 0 0",listOf(1234,null))
        assertEquals(75.0,next.appPercent!!,0.001)
        assertEquals(listOf(80.0,null),next.usage)
        assertTrue(meter.update(2100,1600,"",emptyList()).usage.all { it == null })
    }
    @Test(expected = HeatLimit::class)
    fun hotStop() {
        runBlocking { Benchmark(2).stress(30,{null},{3}) { _, _ -> fail() } }
    }
}
