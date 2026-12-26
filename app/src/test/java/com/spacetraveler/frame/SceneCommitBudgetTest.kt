package com.spacetraveler.frame

import com.spacetraveler.platform.PendingResource
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class SceneCommitBudgetTest {
    private var time = 0L
    private val budget = SceneCommitBudget { time }
    private val first = Any()
    private val second = Any()

    @Test fun slowCommitStopsFurtherWorkAndRotatesPriority() {
        budget.begin(false)
        assertTrue(budget.commit(first) { time += 3_000_000 })
        assertFalse(budget.commit(second) { fail() })
        budget.begin(true)
        assertFalse(budget.commit(first) { fail() })
        assertTrue(budget.commit(second) {})
        assertFalse(budget.commit(first) { fail() })
        budget.begin(true)
        assertTrue(budget.commit(first) {})
    }

    @Test fun unusedReservationExpiresAndCancellationUnblocksNext() {
        budget.begin(true)
        budget.commit(first) {}
        assertFalse(budget.commit(second) {})
        budget.begin(true)
        assertFalse(budget.commit(first) {})
        budget.begin(true)
        assertTrue(budget.commit(first) {})
        assertFalse(budget.commit(second) {})
        budget.begin(false)
        budget.cancel(second)
        assertTrue(budget.commit(first) {})
        assertTrue(budget.commit(second) {})
        assertFalse(budget.commit(Any()) {})
    }

    @Test fun failedCommitUsesTimeBudget() {
        budget.begin(false)
        assertTrue(runCatching { budget.commit(first) { time += 2_100_000; error("bind") } }.isFailure)
        assertFalse(budget.commit(second) {})
    }

    @Test fun invalidationBeforeWorkerStartsReturnsSpareExactlyOnce() {
        val tasks = ArrayDeque<Runnable>()
        val released = mutableListOf<Int>()
        val slot = PendingResource<Unit, Int>(Executor { tasks.add(it) }) { released.add(it) }
        slot.requestOwned(Unit, { released.add(3) }) { error("cancelled work") }
        slot.clear()
        slot.requestOwned(Unit, { released.add(4) }) { 4 }
        while (tasks.isNotEmpty()) tasks.removeFirst().run()
        assertEquals(listOf(3), released)
        assertEquals(4, slot.take(Unit)?.getOrThrow())
        slot.clear()
        assertEquals(listOf(3), released)
    }
}
