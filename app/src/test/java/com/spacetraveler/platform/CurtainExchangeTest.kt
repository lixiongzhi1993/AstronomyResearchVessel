package com.spacetraveler.platform

import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class CurtainExchangeTest {
    private val jobs = ArrayDeque<Runnable>()
    private val released = mutableListOf<Int>()
    private var now = 0L
    private val exchange = CurtainExchange<Int>(Executor { jobs.add(it) }, { released.add(it) }) { now }

    @Test fun warmupOnlySuppliesAHiddenBufferAndNeverPublishesItsPhase() {
        exchange.warm { 2 }
        exchange.warm { error("already scheduled") }
        assertTrue(exchange.warming)
        jobs.removeFirst().run()
        now += 500_000_000
        assertFalse(exchange.poll { error("warmup is invisible") })
        assertFalse(exchange.warming)
        assertEquals(0, exchange.dropped)
        exchange.warm { error("already prepared") }
        exchange.start { checkNotNull(it) }
        jobs.removeFirst().run()
        assertTrue(exchange.poll { assertEquals(2, it); 1 })
        exchange.close()
        assertEquals(listOf(1), released)
    }

    @Test fun rotatesOnlyFinishedPairsAndHoldsNoBacklog() {
        assertTrue(exchange.start { assertNull(it); 2 })
        assertFalse(exchange.start { error("queued") })
        assertFalse(exchange.poll { error("unfinished") })
        jobs.removeFirst().run()
        assertTrue(exchange.poll { assertEquals(2, it); 1 })
        assertTrue(exchange.start { checkNotNull(it) })
        jobs.removeFirst().run()
        assertTrue(exchange.poll { assertEquals(1, it); 2 })
        exchange.close()
        assertEquals(listOf(2), released)
    }

    @Test fun latenessNeverPublishesObsoleteColors() {
        repeat(2) {
            assertTrue(exchange.start { it ?: 2 })
            jobs.removeFirst().run()
            now += 101_000_000
            assertFalse(exchange.poll { error("late") })
        }
        assertFalse(exchange.disabled)
        assertTrue(exchange.takeRefresh())
        assertFalse(exchange.takeRefresh())
        assertTrue(exchange.start { checkNotNull(it) })
        jobs.removeFirst().run()
        assertTrue(exchange.poll { assertEquals(2, it); 1 })
        exchange.close()
        assertEquals(listOf(1), released)
    }

    @Test fun aFreshPairOrExitClearsTheLatenessCount() {
        fun late() {
            exchange.start { it ?: 2 }
            jobs.removeFirst().run()
            now += 101_000_000
            assertFalse(exchange.poll { error("stale") })
        }
        late()
        assertFalse(exchange.takeRefresh())
        exchange.start { checkNotNull(it) }
        jobs.removeFirst().run()
        assertTrue(exchange.poll { 1 })
        late()
        assertFalse(exchange.takeRefresh())
        exchange.cancel()
        late()
        assertFalse(exchange.takeRefresh())
        exchange.close()
        assertEquals(listOf(1), released)
    }

    @Test fun closingAndCancellingReturnOnlyDetachedMeshes() {
        exchange.start { 2 }
        jobs.removeFirst().run()
        exchange.poll { 1 }
        exchange.start { error("must skip") }
        exchange.close()
        jobs.removeFirst().run()
        exchange.start { 3 }
        jobs.removeFirst().run()
        exchange.cancel()
        assertFalse(exchange.poll { error("obsolete") })
        assertEquals(listOf(1, 3), released)
    }

    @Test fun failedSwapReturnsCandidateAndStopsRetrying() {
        exchange.start { 2 }
        jobs.removeFirst().run()
        assertTrue(runCatching { exchange.poll { error("broken") } }.isFailure)
        assertEquals(listOf(2), released)
        assertFalse(exchange.start { 3 })
    }
}
