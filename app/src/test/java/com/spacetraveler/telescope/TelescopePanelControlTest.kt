package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopePanelControl]：三块刻度的拖动换算锁。
 *
 * 用户口径（2026-12-02）：
 * - 左条上滑 = 抬头、下滑 = 低头；
 * - 下条右滑 = 向右转（方位角减小）；
 * - 右条上滑 = 放大、下滑 = 缩小，最小 1×；
 * - 满行程的角度 = `2θ_max / M`，并且**拖到一半停住再回原点**角度要回到起点（绝对映射）。
 */
class TelescopePanelControlTest {

    /** 指向锥半角（弧度）：46°，本项目球冠舷窗的实际值。 */
    private val thetaMax = Math.toRadians(46.0)

    @Test
    fun `左条上滑抬高俯仰`() {
        val steer = drag(zone = TelescopePanelZone.LEFT_PITCH, fromU = 0.07, fromV = 0.5, toU = 0.07, toV = 0.75)
        assertEquals(23.0, steer.pitchDeltaDegrees, 1e-9)
        assertEquals(0.0, steer.yawDeltaDegrees, 1e-9)
        assertEquals(Math.toRadians(23.0), steer.angles.pitchRadians, 1e-9)
        assertFalse(steer.clamped)
    }

    @Test
    fun `左条下滑降低俯仰`() {
        val steer = drag(zone = TelescopePanelZone.LEFT_PITCH, fromU = 0.07, fromV = 0.5, toU = 0.07, toV = 0.25)
        assertEquals(-23.0, steer.pitchDeltaDegrees, 1e-9)
        assertEquals(-Math.toRadians(23.0), steer.angles.pitchRadians, 1e-9)
    }

    @Test
    fun `下条右滑向右转即方位角减小`() {
        val steer = drag(zone = TelescopePanelZone.BOTTOM_YAW, fromU = 0.5, fromV = 0.09, toU = 0.75, toV = 0.09)
        assertEquals(0.0, steer.pitchDeltaDegrees, 1e-9)
        assertEquals(-23.0, steer.yawDeltaDegrees, 1e-9)
        assertEquals(-Math.toRadians(23.0), TelescopePointing.normalizeYaw(steer.angles.yawRadians), 1e-9)
    }

    @Test
    fun `下条左滑向左转即方位角增大`() {
        val steer = drag(zone = TelescopePanelZone.BOTTOM_YAW, fromU = 0.5, fromV = 0.09, toU = 0.25, toV = 0.09)
        assertEquals(23.0, steer.yawDeltaDegrees, 1e-9)
    }

    @Test
    fun `右条上滑按对数刻度放大`() {
        val steer = drag(zone = TelescopePanelZone.RIGHT_ZOOM, fromU = 0.93, fromV = 0.5, toU = 0.93, toV = 0.75)
        // 对数刻度是绝对映射：起点 f=0，向上 0.25 屏高 ⇒ f=0.25（M = 3000^0.25 ≈ 7.4×）
        assertEquals(0.25, steer.zoomFraction, 1e-12)
        assertEquals(0.0, steer.pitchDeltaDegrees, 1e-9)
        assertEquals(0.0, steer.yawDeltaDegrees, 1e-9)
    }

    @Test
    fun `右条缩到最小是一倍不再往下`() {
        val steer = drag(zone = TelescopePanelZone.RIGHT_ZOOM, fromU = 0.93, fromV = 0.5, toU = 0.93, toV = -5.0)
        assertEquals(0.0, steer.zoomFraction, 1e-12)
        assertEquals(1.0, TelescopeZoom.magnificationOf(steer.zoomFraction), 1e-12)
    }

    @Test
    fun `右条顶到最大是三千倍`() {
        val steer = drag(zone = TelescopePanelZone.RIGHT_ZOOM, fromU = 0.93, fromV = 0.5, toU = 0.93, toV = 5.0)
        assertEquals(1.0, steer.zoomFraction, 1e-12)
        assertEquals(3000.0, TelescopeZoom.magnificationOf(steer.zoomFraction), 1e-9)
    }

    @Test
    fun `放大三千倍时满行程的角度是原来的三千分之一`() {
        // 1× 满行程 = 92°（从 −46° 划到 +46°，正好扫完整个指向锥）
        val wide =
            drag(
                zone = TelescopePanelZone.LEFT_PITCH,
                fromU = 0.07,
                fromV = 0.0,
                toU = 0.07,
                toV = 1.0,
                zoomFraction = 0.0,
                startAngles = TelescopeMountAngles(0.0, -thetaMax),
            )
        val narrow =
            drag(
                zone = TelescopePanelZone.LEFT_PITCH,
                fromU = 0.07,
                fromV = 0.0,
                toU = 0.07,
                toV = 1.0,
                zoomFraction = 1.0,
            )
        assertEquals(2.0 * 46.0, wide.pitchDeltaDegrees, 1e-9)
        assertEquals(2.0 * 46.0 / 3000.0, narrow.pitchDeltaDegrees, 1e-9)
    }

    @Test
    fun `拖动是绝对映射而不是累加`() {
        val first = drag(zone = TelescopePanelZone.LEFT_PITCH, fromU = 0.07, fromV = 0.5, toU = 0.07, toV = 0.75)
        val second = drag(zone = TelescopePanelZone.LEFT_PITCH, fromU = 0.07, fromV = 0.5, toU = 0.07, toV = 0.75)
        assertEquals(first.angles.pitchRadians, second.angles.pitchRadians, 1e-12)
        // 回到起点 = 回到起始角度
        val back = drag(zone = TelescopePanelZone.LEFT_PITCH, fromU = 0.07, fromV = 0.5, toU = 0.07, toV = 0.5)
        assertEquals(0.0, back.pitchDeltaDegrees, 1e-12)
    }

    @Test
    fun `超出指向锥会被夹住并报告限位`() {
        // 从 +40° 起点再往上推 30°：窗缘只允许 46°，必须夹住
        val start = TelescopeMountAngles(Math.toRadians(0.0), Math.toRadians(40.0))
        val steer =
            drag(
                zone = TelescopePanelZone.LEFT_PITCH,
                fromU = 0.07,
                fromV = 0.5,
                toU = 0.07,
                toV = 1.0,
                startAngles = start,
            )
        assertTrue("超出指向锥必须报告限位", steer.clamped)
        assertTrue("夹紧后的俯仰不能超过窗缘", Math.toDegrees(steer.angles.pitchRadians) <= 46.0 + 1e-6)
    }

    @Test
    fun `预览区与面板外不能开始拖动`() {
        val hitMid = TelescopePanelHit(u = 0.5, v = 0.5, distanceM = 0.5)
        assertEquals(
            null,
            TelescopePanelControl.begin(TelescopePanelZone.PREVIEW, hitMid, TelescopeMountAngles(0.0, 0.0), 0.0, thetaMax),
        )
        val hitOutside = TelescopePanelHit(u = 1.5, v = 0.5, distanceM = 0.5)
        assertEquals(
            null,
            TelescopePanelControl.begin(TelescopePanelZone.OUTSIDE, hitOutside, TelescopeMountAngles(0.0, 0.0), 0.0, thetaMax),
        )
        assertNotNull(
            TelescopePanelControl.begin(
                TelescopePanelZone.LEFT_PITCH,
                TelescopePanelHit(u = 0.07, v = 0.5, distanceM = 0.5),
                TelescopeMountAngles(0.0, 0.0),
                0.0,
                thetaMax,
            ),
        )
    }

    private fun drag(
        zone: TelescopePanelZone,
        fromU: Double,
        fromV: Double,
        toU: Double,
        toV: Double,
        startAngles: TelescopeMountAngles = TelescopeMountAngles(0.0, 0.0),
        zoomFraction: Double = 0.0,
    ): TelescopePanelSteer {
        val start = TelescopePanelHit(u = fromU, v = fromV, distanceM = 0.5)
        val drag =
            TelescopePanelControl.begin(zone, start, startAngles, zoomFraction, thetaMax)
                ?: error("分区 $zone 应该可以拖动")
        return TelescopePanelControl.update(drag, toU, toV, zoomFraction)
    }
}
