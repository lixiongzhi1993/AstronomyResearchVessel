package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowerPlacementTest {
    private val placement = FlowerPlacement()
    private val first = Vec3(0f, .4f, -1.2f)
    private val second = Vec3(.45f, 1.1f, -.8f)

    @Test fun twoUsesBeforeLoadShareOneModelAtTheLastPosition() {
        val request = checkNotNull(placement.place(first))
        assertNull(placement.place(second))
        assertEquals(second, placement.target(request))
        assertTrue(placement.finish(request))
        assertNull(placement.pendingBaseM)
        assertFalse(placement.finish(request))
    }

    @Test fun clearingAnUnfinishedFlowerPreventsLateAttachment() {
        val request = checkNotNull(placement.place(first))
        placement.clear()
        assertNull(placement.target(request))
        assertFalse(placement.finish(request))
        assertNull(placement.pendingBaseM)
    }

    @Test fun rebindingAtTheSameCoordinatesTransfersOnlyTheTarget() {
        val original = checkNotNull(placement.place(first))
        val base = checkNotNull(placement.pendingBaseM)
        placement.clear()
        val next = checkNotNull(placement.place(base))
        assertNull(placement.target(original))
        assertFalse(placement.finish(original))
        assertEquals(first, placement.target(next))
        assertTrue(placement.finish(next))
    }

    @Test fun oldResultCannotResurrectAfterNewerOneCompletes() {
        val old = checkNotNull(placement.place(first))
        placement.clear()
        val current = checkNotNull(placement.place(second))
        assertTrue(placement.finish(current))
        assertNull(placement.target(old))
        assertFalse(placement.finish(old))
        assertNull(placement.pendingBaseM)
    }

    @Test fun failedRequestReleasesSlotForRetry() {
        val initial = checkNotNull(placement.place(first))
        assertTrue(placement.finish(initial))
        assertNotNull(placement.place(first))
    }

    @Test fun burstOfReplacementsCreatesOneLoadAndKeepsLatestAnchor() {
        val request = checkNotNull(placement.place(first))
        repeat(1000) { assertNull(placement.place(if (it % 2 == 0) first else second)) }
        assertEquals(second, placement.target(request))
        assertTrue(placement.finish(request))
        assertNotNull(placement.place(second))
    }
}
