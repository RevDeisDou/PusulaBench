package dev.pusula.bench

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BenchmarkTest {
    private val rates = listOf(1.0, 8.0, 27.0)
    @Test fun historyAndScore() {
        val result = RunResult(42, 4, rates, rates, null, 32.5)
        assertEquals(1, result.singleScore)
        val data = History.encode(listOf(result))
        assertEquals(listOf(result), History.decode("[null," + data.drop(1)))
        assertTrue(History.decode("broken").isEmpty())
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectInvalid() { RunResult(42, 4, rates, listOf(0.0, 1.0, 2.0), null, null) }

    @Test fun nativeAndCancel() = runBlocking {
        for (kind in 0..4) assertNotEquals(Workloads.run(kind, 42), Workloads.run(kind, 43))
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            Benchmark(2).run({ null }) { _, _ -> started.complete(Unit) }
            fail("Cancelled test returned a score")
        }
        started.await()
        delay(30)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
}
