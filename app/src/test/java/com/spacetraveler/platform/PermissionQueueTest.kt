package com.spacetraveler.platform

import org.junit.Assert.*
import org.junit.Test

class PermissionQueueTest {
    private val q = PermissionQueue()
    private val hand = PermissionQueue.Request("HAND_TRACKING", 1)
    private val eye = PermissionQueue.Request("EYE_TRACKING", 2)

    @Test fun simultaneousRequestsAreSerializedInBothOrders() {
        for ((first, second) in listOf(hand to eye, eye to hand)) {
            val queue = PermissionQueue()
            queue.enqueue(first, true)
            assertEquals(first, queue.take())
            queue.enqueue(first, true)
            queue.enqueue(second, true)
            assertNull(queue.take())
            queue.finish(999, false)
            assertNull(queue.take())
            queue.finish(first.code, false)
            assertEquals(second, queue.take())
            queue.finish(second.code, false)
            assertNull(queue.take())
        }
    }

    @Test fun synchronousCancellationDoesNotStarveTheOtherRequest() {
        q.enqueue(hand, true)
        q.enqueue(eye, true)
        assertEquals(hand, q.take())
        assertTrue(q.finish(hand.code, true))
        assertEquals(eye, q.take())
        q.finish(eye.code, false)
        assertEquals(hand.copy(retries = 1), q.take())
        assertTrue(q.finish(hand.code, true))
        assertEquals(hand.copy(retries = 2), q.take())
        assertFalse(q.finish(hand.code, true))
        assertNull(q.take())
    }

    @Test fun explicitDenialDoesNotPromptAgainWithoutUserAction() {
        q.enqueue(eye, true)
        q.take()
        q.finish(eye.code, false)
        q.enqueue(eye, true)
        assertNull(q.take())
        q.enqueue(eye, false)
        assertEquals(eye, q.take())
    }
}
