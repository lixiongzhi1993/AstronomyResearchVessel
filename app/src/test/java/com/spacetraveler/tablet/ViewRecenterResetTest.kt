package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长按 Home 回正时的锚点摆位与"扫描后再吸附一次"待办标记的纯逻辑锁。
 */
class ViewRecenterResetTest {
    @Test
    fun anchorIsPlacedHalfMeterAlongHeadForwardFromEye() {
        val eye = Vec3(1f, 1.6f, -2f)
        val forward = recenterAnchorPosition(eye, Vec3.FORWARD)
        assertEquals(1f, forward.x, 0.0001f)
        assertEquals(1.6f, forward.y, 0.0001f)
        assertEquals(-2.5f, forward.z, 0.0001f)
        assertEquals(0.5f, (forward - eye).length(), 0.0001f)

        val pitched = recenterAnchorPosition(eye, Vec3(0f, 1f, -1f))
        assertEquals(0.5f, (pitched - eye).length(), 0.0001f)
        assertTrue(pitched.y > eye.y)
    }

    @Test
    fun zeroForwardFallsBackToStageForward() {
        val eye = Vec3(0f, 1.5f, 0f)
        val result = recenterAnchorPosition(eye, Vec3.ZERO)
        assertEquals(Vec3(0f, 1.5f, -0.5f), result)
    }

    @Test
    fun pendingWallSnapIsSetOnceAndConsumedOnce() {
        val state = ViewRecenterState()
        assertFalse(state.hasPendingWallSnap())
        state.markPendingWallSnap()
        state.markPendingWallSnap()
        assertTrue(state.hasPendingWallSnap())
        assertTrue(state.consumePendingWallSnap())
        assertFalse(state.hasPendingWallSnap())
        assertFalse(state.consumePendingWallSnap())
    }

    @Test
    fun egressHatchStaysStowedUntilClearedOnTakeoff() {
        val state = ViewRecenterState()
        assertFalse(state.isEgressHatchStowed())
        state.markEgressHatchStowed()
        assertTrue(state.isEgressHatchStowed())
        assertTrue(state.isEgressHatchStowed())
        state.clearEgressHatchStowed()
        assertFalse(state.isEgressHatchStowed())
    }
}
