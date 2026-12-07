package com.spacetraveler.portal

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `door walk` 假设眼位轨迹的回归锁（P6 往返取证用）。
 *
 * 为什么值得锁：这条轨迹决定"跨越那一帧落在哪"，而两扇门的穿行判定都读它。
 * 步长 / 最少帧数 / 最小距离一旦被改，日志里的 `偏移 +x → −y` 就不再是同一形态，
 * 模拟器上出现"走 1.2 m 却没跨过去"时无法判断是轨迹短了还是判定坏了。
 */
class PortalDoorWalkTrajectoryTest {

    @Test
    fun `从正面 1点2米走到门平面，采样点数等于段数加一`() {
        val walk = PortalDoorWalkTrajectory.towardBack(fromOffsetM = 1.2, distanceM = 1.2)
        assertNotNull(walk)
        // 1.2 / 0.10 = 12 段；浮点除法会落在 11.999…→12 或 12.000…→13，两种都合法
        assertTrue("段数应落在 12..13（实际 ${walk!!.frameCount}）", walk.frameCount in 12..13)
        assertEquals(1.2, walk.offsetAtNext(), 1e-9)
    }

    @Test
    fun `最后一帧正好落在终点，不越过`() {
        val walk = PortalDoorWalkTrajectory.towardBack(fromOffsetM = 1.2, distanceM = 1.2)!!
        var last = Double.NaN
        var guard = 0
        while (walk.hasNext()) {
            last = walk.offsetAtNext()
            guard += 1
            assertTrue("轨迹不应无限推进（已 ${guard} 帧）", guard < 100)
        }
        assertEquals(0.0, last, 1e-9)
        assertEquals(walk.frameCount + 1, guard)
    }

    @Test
    fun `短距离也要走够最少帧数，避免消抖门槛压不住`() {
        val walk = PortalDoorWalkTrajectory.towardBack(fromOffsetM = 0.2, distanceM = 0.1)!!
        assertEquals(PortalDoorWalkTrajectory.MIN_FRAMES, walk.frameCount)
    }

    @Test
    fun `距离小于下限或非有限时返回 null，由调用方拒绝指令`() {
        assertNull(PortalDoorWalkTrajectory.towardBack(fromOffsetM = 1.0, distanceM = 0.01))
        assertNull(PortalDoorWalkTrajectory.towardBack(fromOffsetM = 1.0, distanceM = Double.NaN))
        assertNull(PortalDoorWalkTrajectory.towardBack(fromOffsetM = 1.0, distanceM = Double.POSITIVE_INFINITY))
    }

    @Test
    fun `负距离向正面推进（反方向也成立）`() {
        val walk = PortalDoorWalkTrajectory.towardBack(fromOffsetM = 0.0, distanceM = -1.2)!!
        val first = walk.offsetAtNext()
        assertEquals(0.0, first, 1e-9)
        var last = first
        while (walk.hasNext()) last = walk.offsetAtNext()
        assertEquals(1.2, last, 1e-9)
        assertTrue(abs(last - first) > PortalDoorWalkTrajectory.MIN_DISTANCE_M)
    }
}
