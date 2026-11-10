package com.spacetraveler.warp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 跃迁退出信标：窗口进度 → 半角 / 亮度。 */
class WarpExitBeaconTest {

    @Test
    fun `窗口刚开是亚像素半角`() {
        val beacon = WarpExitBeacon.fromWindowSecondsLeft(10.0, 10.0)
        assertEquals(0.0, beacon.clampedProgress, 1e-9)
        assertEquals(WarpExitBeacon.PIXEL_HALF_ANGLE_DEG, beacon.halfAngleDegrees, 1e-6)
    }

    @Test
    fun `窗口将尽半角接近光斑上限`() {
        val beacon = WarpExitBeacon.fromWindowSecondsLeft(0.0, 10.0)
        assertEquals(1.0, beacon.clampedProgress, 1e-9)
        assertEquals(WarpExitBeacon.BLOB_HALF_ANGLE_DEG, beacon.halfAngleDegrees, 1e-6)
    }

    @Test
    fun `半角与亮度随进度单调不减`() {
        var prevAngle = -1.0
        var prevBright = -1.0
        for (i in 0..20) {
            val left = 10.0 - i * 0.5
            val b = WarpExitBeacon.fromWindowSecondsLeft(left, 10.0)
            assertTrue("半角应单调", b.halfAngleDegrees >= prevAngle - 1e-9)
            assertTrue("亮度应单调", b.brightness >= prevBright - 1e-9)
            prevAngle = b.halfAngleDegrees
            prevBright = b.brightness
        }
    }

    @Test
    fun `终点半角远小于到站十四度`() {
        val beacon = WarpExitBeacon(1.0)
        assertTrue(beacon.halfAngleDegrees < 1.0)
    }
}
