package com.spacetraveler.platform

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingResourceTest {
    private val tasks = ArrayDeque<Runnable>()
    private val closed = mutableListOf<String>()
    private val slot = PendingResource<Long, String>(Executor { tasks.addLast(it) }) { closed.add(it) }

    @Test fun repeatedPollDoesNotWaitOrDuplicateWork() {
        repeat(20) { slot.request(1) { "earth" } }
        assertEquals(1, tasks.size)
        assertFalse(slot.ready(1))
        assertNull(slot.take(1))
        tasks.removeFirst().run()
        assertTrue(slot.ready(1))
        assertNull(slot.take(2))
        assertEquals("earth", slot.take(1)?.getOrThrow())
        assertNull(slot.take(1))
        slot.clear()
        assertTrue(closed.isEmpty())
    }

    @Test fun replacingQueuedWorkSkipsObsoleteBuild() {
        var count = 0
        slot.request(1) { count++; "old" }
        slot.request(2) { "new" }
        tasks.forEach { it.run() }
        assertEquals(0, count)
        assertNull(slot.take(1))
        assertEquals("new", slot.take(2)?.getOrThrow())
    }

    @Test fun clearDuringBuildReleasesLateResultOnce() {
        slot.request(1) { slot.clear(); "late" }
        tasks.removeFirst().run()
        slot.clear()
        assertEquals(listOf("late"), closed)
        assertNull(slot.take(1))
    }

    @Test fun readyButAbandonedIsReleased() {
        slot.request(1) { "stale" }
        tasks.removeFirst().run()
        slot.request(2) { "new" }
        slot.clear()
        assertEquals(listOf("stale"), closed)
    }

    @Test fun failedBuildHasAConsumableTerminalState() {
        slot.request(1) { error("out of memory") }
        tasks.removeFirst().run()
        assertTrue(slot.ready(1))
        assertEquals("out of memory", slot.take(1)?.exceptionOrNull()?.message)
        assertFalse(slot.ready(1))
        assertTrue(closed.isEmpty())
    }
}
