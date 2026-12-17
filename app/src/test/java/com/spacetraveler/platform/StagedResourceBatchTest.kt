package com.spacetraveler.platform

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedResourceBatchTest {
    private val tasks = ArrayDeque<Runnable>()
    private val worker = Executor { tasks.addLast(it) }
    private val closed = mutableListOf<Int>()

    @Test fun sixImagesArePublishedTogetherOnlyAfterSixAccepts() {
        val batch = StagedResourceBatch<Int>(6, worker, { closed.add(it) }) { it }
        val seen = mutableListOf<Int>()
        repeat(8) { assertNull(batch.poll { error("not ready") }) }
        repeat(6) { index ->
            assertEquals(1, tasks.size)
            tasks.removeFirst().run()
            val result = batch.poll { seen.add(it) }
            assertEquals((0..index).toList(), seen)
            if (index == 5) assertEquals(seen, result?.getOrThrow()) else assertNull(result)
        }
        batch.clear()
        assertTrue(closed.isEmpty())
        assertTrue(tasks.isEmpty())
        assertNull(batch.poll {})
    }

    @Test fun synchronousExecutorStillConsumesOnlyOnePerPoll() {
        val batch = StagedResourceBatch<Int>(2, Executor { it.run() }, { closed.add(it) }) { it }
        val seen = mutableListOf<Int>()
        assertNull(batch.poll { seen.add(it) })
        assertEquals(listOf(0), seen)
        assertEquals(listOf(0, 1), batch.poll { seen.add(it) }?.getOrThrow())
    }

    @Test fun cancellationReleasesStagedAndLateImagesOnce() {
        lateinit var batch: StagedResourceBatch<Int>
        batch = StagedResourceBatch(3, worker, { closed.add(it) }) {
            if (it == 1) batch.clear()
            it
        }
        batch.poll {}
        tasks.removeFirst().run()
        batch.poll {}
        tasks.removeFirst().run()
        batch.clear()
        assertEquals(listOf(0, 1), closed)
        assertNull(batch.poll {})
        assertTrue(tasks.isEmpty())
    }

    @Test fun creationFailureDiscardsPartialAnimation() {
        val batch = StagedResourceBatch<Int>(3, worker, { closed.add(it) }) {
            if (it == 1) error("failed")
            it
        }
        batch.poll {}
        tasks.removeFirst().run()
        batch.poll {}
        tasks.removeFirst().run()
        assertEquals("failed", batch.poll {}?.exceptionOrNull()?.message)
        assertEquals(listOf(0), closed)
        assertTrue(tasks.isEmpty())
    }

    @Test fun invalidHandleOnAcceptIsReleasedWithItsPredecessor() {
        val batch = StagedResourceBatch<Int>(3, worker, { closed.add(it) }) { it }
        batch.poll {}
        tasks.removeFirst().run()
        batch.poll {}
        tasks.removeFirst().run()
        assertEquals("invalid", batch.poll { error("invalid") }?.exceptionOrNull()?.message)
        batch.clear()
        assertEquals(listOf(0, 1), closed)
        assertTrue(tasks.isEmpty())
    }
}
