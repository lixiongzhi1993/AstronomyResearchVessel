package com.spacetraveler.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日冕 / 日珥强度函数的回归锁。
 *
 * 只断言**形状与边界**（圆面内为 0、边界严格归零、有角向条纹），
 * 不断言具体某个纹素的数值——那些是观感参数，会随真机调。
 */
class StarCoronaTest {

    private val seed = 9876L

    @Test
    fun `圆面内部完全没有日冕`() {
        // 圆面内任何半径、任何角度都必须是 0，否则会把光球轮廓画糊
        for (step in 0..10) {
            val radius = StarCorona.DISC_EDGE_RATIO * step / 10f
            assertEquals(0f, StarCorona.intensityAt(radius, angleRadians = 0.7, seed = seed), 0f)
        }
    }

    @Test
    fun `贴图边界处严格归零 —— 否则会看到方框`() {
        assertEquals(1f.let { StarCorona.intensityAt(it, 0.0, seed) }, 0f, 0f)
        assertEquals(StarCorona.intensityAt(0.9999f, 0.0, seed) < 0.02f, true)
    }

    @Test
    fun `强度始终在 0 到 1 之间`() {
        for (radiusStep in 0..100) {
            val radius = radiusStep / 100f
            for (angleStep in 0..23) {
                val angle = angleStep * Math.PI / 12.0
                val value = StarCorona.intensityAt(radius, angle, seed)
                assertTrue("r=$radius θ=$angle 处强度 $value 越界", value in 0f..1f)
            }
        }
    }

    @Test
    fun `紧贴圆面的亮环比远处的冕流亮`() {
        // 边缘外一点点（亮环中心）
        val rim = StarCorona.intensityAt(StarCorona.DISC_EDGE_RATIO + 0.005f, 1.0, seed)
        // 接近贴图边界（只剩很淡的裙）
        val far = StarCorona.intensityAt(0.97f, 1.0, seed)
        assertTrue("亮环 $rim 应该明显亮于外圈 $far", rim > far * 3f)
    }

    @Test
    fun `角向条纹随角度变化 —— 没有条纹就只是一圈光`() {
        val radius = StarCorona.DISC_EDGE_RATIO + 0.12f
        val samples = (0..35).map { step -> StarCorona.intensityAt(radius, step * Math.PI / 18.0, seed) }
        val spread = samples.max() - samples.min()
        assertTrue("角向起伏只有 $spread，读不出冕流", spread > 0.05f)
    }

    @Test
    fun `同一种子给出同一套冕流`() {
        val first = StarCorona.streamerShape(0.8, seed)
        val second = StarCorona.streamerShape(0.8, seed)
        assertEquals(first, second, 0f)
        assertTrue(
            "换种子后冕流相位没变",
            kotlin.math.abs(first - StarCorona.streamerShape(0.8, seed + 1)) > 1e-6f,
        )
    }

    @Test
    fun `日珥弧是一条拱起来的线，不是一团亮斑`() {
        val apex = StarCorona.PROMINENCE_APEX_DEFAULT
        // 弧顶附近（u=0.5, v≈apex）应该亮
        val onArc = StarCorona.prominenceIntensityAt(0.5f, apex, thickness = 0.05f, apexHeight = apex, tilt = 0f)
        // 弧顶正上方很远的地方应该暗（如果做成"一团"，这里也会亮）
        val aboveArc =
            StarCorona.prominenceIntensityAt(0.5f, 0.98f, thickness = 0.05f, apexHeight = apex, tilt = 0f)
        assertTrue("弧上 $onArc 不够亮", onArc > 0.5f)
        assertTrue("弧外 $aboveArc 不该亮", aboveArc < 0.05f)
    }

    @Test
    fun `日珥两端淡出`() {
        val apex = StarCorona.PROMINENCE_APEX_DEFAULT
        val atFoot = StarCorona.prominenceIntensityAt(0.001f, 0f, thickness = 0.05f, apexHeight = apex, tilt = 0f)
        val atMiddle = StarCorona.prominenceIntensityAt(0.5f, apex, thickness = 0.05f, apexHeight = apex, tilt = 0f)
        assertTrue("足点 $atFoot 没有淡出（应为满亮度的千分之一量级）", atFoot < atMiddle * 0.01f)
        // 真正越界才是硬零
        assertEquals(0f, StarCorona.prominenceIntensityAt(0f, 0f, 0.05f, apex, 0f), 0f)
    }
}
