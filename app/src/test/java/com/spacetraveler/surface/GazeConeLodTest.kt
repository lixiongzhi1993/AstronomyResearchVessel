package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** 注视锥 LOD（ADR-0012）的行为锁：锥判定 + 回滞 + 最短停留。 */
class GazeConeLodTest {

    private val forward = DoubleVec3(0.0, 0.0, -1.0)
    private val halfAngleRad = Math.toRadians(30.0)

    /** 绕 Y 轴把 [forward] 转过 [degrees]（正 = 向右），用来构造"天体在视野里偏多少"。 */
    private fun directionRotatedBy(degrees: Double): DoubleVec3 {
        val radians = Math.toRadians(degrees)
        return DoubleVec3(sin(radians), 0.0, -cos(radians))
    }

    @Test
    fun `正前方的天体在锥内`() {
        assertTrue(GazeConeLod.isInsideCone(forward, forward, halfAngleRad))
        assertEquals(0.0, GazeConeLod.angleRadOf(forward, forward), 1e-12)
    }

    @Test
    fun `半角内一点点在内_外一点点在外`() {
        val inside = directionRotatedBy(29.9)
        val outside = directionRotatedBy(30.1)
        assertTrue(GazeConeLod.isInsideCone(forward, inside, halfAngleRad))
        assertFalse(GazeConeLod.isInsideCone(forward, outside, halfAngleRad))
        assertTrue("夹角应等于旋转角", abs(GazeConeLod.angleRadOf(forward, inside) - Math.toRadians(29.9)) < 1e-9)
    }

    @Test
    fun `身后与侧后方的天体在锥外`() {
        val behind = directionRotatedBy(180.0)
        val side = directionRotatedBy(90.0)
        assertFalse(GazeConeLod.isInsideCone(forward, behind, halfAngleRad))
        assertFalse(GazeConeLod.isInsideCone(forward, side, halfAngleRad))
        assertEquals(Math.PI, GazeConeLod.angleRadOf(forward, behind), 1e-9)
    }

    @Test
    fun `退化方向不升格_安全降级为锥外`() {
        // 零向量 / 非单位向量：角度返回正无穷 ⇒ 任何锥都判外，绝不"随便挑一颗升格"
        assertFalse(GazeConeLod.isInsideCone(forward, DoubleVec3.ZERO, halfAngleRad))
        assertFalse(GazeConeLod.isInsideCone(DoubleVec3.ZERO, forward, halfAngleRad))
        assertEquals(
            Double.POSITIVE_INFINITY,
            GazeConeLod.angleRadOf(forward, DoubleVec3.ZERO),
            0.0,
        )
        assertFalse(GazeConeLod.isInsideCone(forward, forward, 0.0))
    }

    @Test
    fun `成员资格_进锥立刻生效`() {
        val membership = GazeConeMembership(halfAngleRad)
        assertTrue(membership.update(Math.toRadians(10.0), nowSeconds = 0.0))
        assertTrue(membership.isInside)
    }

    @Test
    fun `成员资格_回滞带内不抖动`() {
        val membership = GazeConeMembership(halfAngleRad)
        // 进入阈 28°、退出阈 32°：29° 在回滞带里，进出都不该翻转
        assertTrue(membership.update(Math.toRadians(20.0), 0.0))
        assertTrue("回滞带内保持锥内", membership.update(Math.toRadians(29.0), 1.0))
        // 从锥外扫到回滞带：也不该进锥
        val outsideFirst = GazeConeMembership(halfAngleRad)
        assertFalse(outsideFirst.update(Math.toRadians(29.0), 0.0))
    }

    @Test
    fun `成员资格_出锥要等满最短停留`() {
        val membership = GazeConeMembership(halfAngleRad)
        assertTrue(membership.update(Math.toRadians(5.0), 0.0))
        // 0.2 s 时已经超出退出阈值，但停留不够 0.4 s ⇒ 仍在锥内
        assertTrue("最短停留未满，不能出锥", membership.update(Math.toRadians(45.0), 0.2))
        // 0.4 s 时满足停留时长 ⇒ 出锥
        assertFalse(membership.update(Math.toRadians(45.0), 0.4))
        assertFalse(membership.isInside)
    }

    @Test
    fun `成员资格_扫视出去再回来不重新计时`() {
        val membership = GazeConeMembership(halfAngleRad)
        assertTrue(membership.update(Math.toRadians(5.0), 0.0))
        // 扫出去 0.5 s（满足停留）⇒ 出锥；立即扫回来 ⇒ 立刻进锥（进入无延迟）
        assertFalse(membership.update(Math.toRadians(60.0), 0.5))
        assertTrue(membership.update(Math.toRadians(5.0), 0.52))
    }

    @Test
    fun `成员资格_reset后可重新进入`() {
        val membership = GazeConeMembership(halfAngleRad)
        assertTrue(membership.update(Math.toRadians(5.0), 0.0))
        membership.reset()
        assertFalse(membership.isInside)
        assertTrue(membership.update(Math.toRadians(5.0), 100.0))
    }

    @Test
    fun `有效半角_锥加上天体自己的角径`() {
        val gaze = Math.toRadians(30.0)
        val body = Math.toRadians(30.0)
        assertEquals(Math.toRadians(60.0), GazeConeLod.effectiveHalfAngleRad(gaze, body), 1e-9)
        assertEquals("角径非法时退化为旧行为", gaze, GazeConeLod.effectiveHalfAngleRad(gaze, 0.0), 1e-9)
        assertEquals(gaze, GazeConeLod.effectiveHalfAngleRad(gaze, Double.NaN), 1e-9)
        assertEquals(gaze, GazeConeLod.effectiveHalfAngleRad(gaze, -1.0), 1e-9)
        assertEquals("角径再大也不超过半球", Math.PI, GazeConeLod.effectiveHalfAngleRad(gaze, Math.PI), 1e-9)
    }

    @Test
    fun `大角径天体偏出锥半角仍然在锥内_BUG-0147`() {
        // 30° 半角的天体、球心偏出窗轴 40°：旧判据（只比球心）判外，新判据判内
        val membership = GazeConeMembership(halfAngleRad)
        assertTrue(
            "占满窗口的天体不许被判成锥外并退回 impostor",
            membership.update(Math.toRadians(40.0), Math.toRadians(30.0), nowSeconds = 0.0),
        )
        // 同样偏 40°、但只有 12° 角径的天体：60° 上限内也不会误伤（这里应判外）
        val small = GazeConeMembership(halfAngleRad)
        assertFalse(small.update(Math.toRadians(40.0), Math.toRadians(12.0), nowSeconds = 0.0))
    }

    @Test
    fun `角径放大后仍然遵守回滞与最短停留`() {
        val body = Math.toRadians(30.0)
        val membership = GazeConeMembership(halfAngleRad)
        // 有效半角 60° ⇒ 进入阈 58°、退出阈 62°
        assertTrue(membership.update(Math.toRadians(0.0), body, 10.0))
        assertTrue("回滞带内保持", membership.update(Math.toRadians(59.0), body, 10.1))
        // 停留不足 0.4 s 时即使超出退出阈值也不出锥
        assertTrue(membership.update(Math.toRadians(80.0), body, 10.2))
        assertFalse(membership.update(Math.toRadians(80.0), body, 10.5))
    }
}
