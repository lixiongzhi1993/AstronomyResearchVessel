package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeMountScale]：按眼高装配的纯函数锁（方案 §5.2）。
 *
 * 最贵的一条是"整机 / 窗心 / `d` / `ρ` 必须共用同一个 `s`" —— 只要有一处按别的
 * 眼高算，窗与光锥就会错位，而这种错位在单帧截图里看不出来。
 */
class TelescopeMountScaleTest {

    @Test
    fun `眼高缺失时用一点六米并打标记`() {
        val fromNull = TelescopeMountScale.forEyeHeight(null)
        val fromZero = TelescopeMountScale.forEyeHeight(0.0)
        assertEquals(1.600, fromNull.eyeHeightM, 1e-12)
        assertEquals(1.600, fromZero.eyeHeightM, 1e-12)
        assertTrue(fromNull.usedDefaultEyeHeight)
        assertTrue(fromZero.usedDefaultEyeHeight)
        assertEquals((1.600 - 0.100) / 1.602, fromNull.scale, 1e-12)
    }

    @Test
    fun `最矮与最高眼高都夹在缩放区间内`() {
        val short = TelescopeMountScale.forEyeHeight(1.36)
        val tall = TelescopeMountScale.forEyeHeight(1.73)
        assertEquals(TelescopeMountScale.MIN_SCALE, short.scale, 1e-12)
        assertTrue(tall.scale in TelescopeMountScale.MIN_SCALE..TelescopeMountScale.MAX_SCALE)
        assertFalse(short.usedDefaultEyeHeight)
        assertFalse(tall.usedDefaultEyeHeight)
    }

    @Test
    fun `四样几何量共用同一个缩放因子`() {
        for (eyeHeight in listOf(1.36, 1.45, 1.60, 1.70, 1.73)) {
            val mount = TelescopeMountScale.forEyeHeight(eyeHeight)
            assertEquals(1.602 * mount.scale, mount.eyecupTopM, 1e-12)
            assertEquals(1.455 * mount.scale, mount.axisHeightM, 1e-12)
            assertEquals(mount.axisHeightM, mount.windowCenterHeightM, 1e-12)
            assertEquals(0.700 * mount.scale + 0.030, mount.apertureDistanceM, 1e-12)
            assertEquals(0.095 * mount.scale, mount.apertureRadiusM, 1e-12)
        }
    }

    @Test
    fun `缩放随眼高单调不减`() {
        val heights = listOf(1.36, 1.40, 1.45, 1.50, 1.55, 1.60, 1.65, 1.70, 1.73)
        var previous = 0.0
        for (eyeHeight in heights) {
            val scale = TelescopeMountScale.forEyeHeight(eyeHeight).scale
            assertTrue("眼高 $eyeHeight 时缩放不该比上一档小", scale >= previous - 1e-12)
            previous = scale
        }
    }

    @Test
    fun `参考几何与方案表 C 对得上`() {
        // 身高 1.60 ⇒ 眼高 1.499（仿真器规则 0.937 × 身高）；方案表 C 记 r=0.467
        val mount = TelescopeMountScale.forEyeHeight(1.499)
        val aperture =
            TelescopeApertureGeometry.solve(mount.apertureDistanceM, mount.apertureRadiusM, thetaDegrees = 30.0)
        assertEquals(0.642, mount.apertureDistanceM, 2e-3)
        assertEquals(0.467, aperture.rimRadiusM, 2e-3)
    }
}
