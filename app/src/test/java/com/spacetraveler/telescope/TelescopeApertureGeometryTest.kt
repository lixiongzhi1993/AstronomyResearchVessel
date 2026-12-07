package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeApertureGeometry]：球冠舷窗几何的纯函数锁（方案 §5.1 表 A′ / 表 B）。
 *
 * 判据是三条互相独立的事实：
 * 1. 表 B 的 `a / R / r / sag` 逐行复现；
 * 2. 恒等式 `R = hypot(d, r)`（需求原句"球面半径 = 转轴到窗缘距离"）；
 * 3. 窗缘 0.60 m 是硬上限，`θ_max` 按同一套公式反解。
 */
class TelescopeApertureGeometryTest {

    private val objectiveRadius = 0.095

    @Test
    fun `表 B 的四个值逐行复现`() {
        val rows =
            listOf(
                // d, a°, R, r, sag
                doubleArrayOf(0.581, 37.46, 0.732, 0.445, 0.151),
                doubleArrayOf(0.642, 36.80, 0.802, 0.480, 0.160),
                doubleArrayOf(0.730, 36.04, 0.903, 0.531, 0.173),
                doubleArrayOf(0.745, 35.93, 0.920, 0.540, 0.175),
                doubleArrayOf(0.900, 34.96, 1.098, 0.629, 0.198),
            )
        for (row in rows) {
            val aperture = TelescopeApertureGeometry.solve(row[0], objectiveRadius, thetaDegrees = 30.0)
            assertEquals("a @ d=${row[0]}", row[1], aperture.objectiveHalfAngleDegrees, 5e-2)
            assertEquals("R @ d=${row[0]}", row[2], aperture.capRadiusM, 1e-3)
            assertEquals("r @ d=${row[0]}", row[3], aperture.rimRadiusM, 1e-3)
            assertEquals("sag @ d=${row[0]}", row[4], aperture.sagittaM, 1e-3)
        }
    }

    @Test
    fun `球冠半径恒等于转轴到窗缘的距离`() {
        for (distance in listOf(0.581, 0.642, 0.730, 0.745, 0.800)) {
            val aperture = TelescopeApertureGeometry.solve(distance, objectiveRadius, thetaDegrees = 30.0)
            assertTrue("R 必须等于 hypot(d, r)", aperture.capRadiusError(distance, tolerance = 1e-9))
        }
    }

    @Test
    fun `望远镜专用窗口径：半径翻倍后仍在物理上限内`() {
        // 2026-12-02 用户口径：窗缘半径扩大约 1 倍。判据分两层：
        // ① 编辑器图元上限 0.60 m 没被改动（专用窗另用 1.10 m）；
        // ② 46° 设计点在默认眼高下解出的 r ≈ 0.838 m（直径 1.68 m）、sag ≈ 0.397 m。
        assertEquals(0.60, TelescopeApertureGeometry.MAX_RIM_RADIUS_M, 1e-9)
        assertEquals(1.10, TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M, 1e-9)

        val doubled =
            TelescopeApertureGeometry.solve(
                distanceM = 0.6854,
                objectiveRadiusM = 0.089,
                thetaDegrees = 46.0,
                maxRimRadiusM = TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M,
            )
        assertEquals("a", 50.7, doubled.objectiveHalfAngleDegrees, 0.1)
        assertEquals("r", 0.838, doubled.rimRadiusM, 1e-3)
        assertEquals("R", 1.082, doubled.capRadiusM, 1e-3)
        assertEquals("sag", 0.397, doubled.sagittaM, 1e-3)
        assertTrue("专用窗必须受理 0.838 m", doubled.accepted)
    }

    @Test
    fun `望远镜专用窗的最大指向角约为五十四度`() {
        val thetaMax =
            TelescopeApertureGeometry.thetaMaxDegrees(
                distanceM = 0.6854,
                objectiveRadiusM = 0.089,
                maxRimRadiusM = TelescopeApertureGeometry.TELESCOPE_RIM_RADIUS_LIMIT_M,
            )
        assertEquals("θ_max @ 1.10 m 上限", 54.2, thetaMax, 0.2)
        // 旧口径（0.60 m）在同一 d 下只有 35.6°，证明"扩大窗"确实换来了可旋转角。
        val oldMax = TelescopeApertureGeometry.thetaMaxDegrees(0.6854, 0.089)
        assertTrue("新上限必须比旧上限大 15° 以上", thetaMax - oldMax > 15.0)
    }

    @Test
    fun `窗缘超过零点六米时拒绝并给最大指向角`() {
        val aperture = TelescopeApertureGeometry.solve(0.900, objectiveRadius, thetaDegrees = 30.0)
        assertFalse(aperture.accepted)
        assertTrue(aperture.rimRadiusM > 0.60)
        assertEquals(28.65, aperture.thetaMaxDegrees, 0.05)
        assertTrue(aperture.reason.contains("超过上限"))
    }

    @Test
    fun `表 A prime 的两组半径复现`() {
        val narrow = TelescopeApertureGeometry.solve(0.800, objectiveRadius, thetaDegrees = 25.0)
        assertEquals(0.478, narrow.rimRadiusM, 1e-3)
        assertTrue(narrow.accepted)

        val wide = TelescopeApertureGeometry.solve(0.581, objectiveRadius, thetaDegrees = 30.0)
        assertEquals(0.445, wide.rimRadiusM, 1e-3)
        assertTrue(wide.accepted)
    }

    @Test
    fun `最大指向角与表 A prime 最后一列一致`() {
        assertEquals(39.4, TelescopeApertureGeometry.thetaMaxDegrees(0.581, objectiveRadius), 0.05)
        assertEquals(33.6, TelescopeApertureGeometry.thetaMaxDegrees(0.730, objectiveRadius), 0.05)
        assertEquals(31.4, TelescopeApertureGeometry.thetaMaxDegrees(0.800, objectiveRadius), 0.05)
    }

    @Test
    fun `刚好等于上限时受理`() {
        val thetaMax = TelescopeApertureGeometry.thetaMaxDegrees(0.730, objectiveRadius)
        val aperture = TelescopeApertureGeometry.solve(0.730, objectiveRadius, thetaDegrees = thetaMax)
        assertTrue(aperture.accepted)
        assertEquals(0.60, aperture.rimRadiusM, 1e-6)
    }

    @Test
    fun `非法参数直接拒绝`() {
        assertThrows(IllegalArgumentException::class.java) {
            TelescopeApertureGeometry.solve(0.0, objectiveRadius, thetaDegrees = 30.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TelescopeApertureGeometry.solve(0.730, 0.0, thetaDegrees = 30.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TelescopeApertureGeometry.solve(0.730, objectiveRadius, thetaDegrees = -1.0)
        }
    }
}
