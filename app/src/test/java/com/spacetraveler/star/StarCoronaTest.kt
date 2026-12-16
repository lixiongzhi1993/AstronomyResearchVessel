package com.spacetraveler.star

import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日冕强度函数的回归锁。
 *
 * 只断言**形状与边界**（圆面内为 0、贴图边界严格归零、有角向条纹、径向指数衰减），
 * 不断言具体某个纹素的数值 —— 那些是观感参数，会随真机调。
 *
 * ## 2026-11-26 改了锁的对象
 *
 * 旧的 `baumbachKCorona`（1–10 R☉ 的幂律拟合）与 `prominenceIntensityAt`
 * （3 条抛物线日珥弧）都已删除：前者把整扇窗糊成灰雾，后者在 25° 圆面上读作
 * 三条白钩子（负责人判定为低质量日冕）。现在锁的是**指数冕流剖面**
 * [StarCorona.plumeProfile] 与角向条纹 [StarCorona.streamerShape]。
 */
class StarCoronaTest {

    private val seed = 9876L

    @Test
    fun `光球上方有连续散射光且外晕逐渐收尽`() {
        val edge = StarCorona.DISC_EDGE_RATIO
        for (i in 0..15) {
            fun sample(r: Float) = StarCorona.glowAt(edge * r, i * Math.PI / 8.0, seed)
            assertTrue(sample(0f) in 0.12f..0.55f)
            assertTrue(sample(0.75f) in 0.08f..0.50f)
            assertTrue(sample(1f) > sample(0.75f))
            assertEquals(sample(0.9999f), sample(1.0001f), 0.005f)
            assertTrue(sample(1.12f) > 0.1f)
            assertTrue(sample(1.12f) > sample(1.40f))
            assertTrue(sample(1.40f) > 0.005f)
            assertEquals(0f, sample(1f / edge), 1e-5f)
        }
    }

    @Test
    fun `占位与成品都有芯光且致密天体不叠加光球光晕`() {
        for (size in listOf(96, 512)) {
            val glow = StarCorona.renderArgb(size, seed, photosphereGlow = true)
            val compact = StarCorona.renderArgb(size, seed, photosphereGlow = false)
            val center = size / 2 * size + size / 2
            assertTrue(glow[center] and 255 in 80..205)
            assertEquals(0, compact[center] and 255)
            assertEquals(0, glow[0] and 255)
            assertEquals(0, glow[size / 2] and 255)
        }
    }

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
        assertEquals(0f, StarCorona.intensityAt(1f, 0.0, seed), 0f)
        assertTrue(StarCorona.intensityAt(0.9999f, 0.0, seed) < 0.02f)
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
    fun `冕流径向剖面 —— 轮廓处归一为 1，且指数衰减到贴图边界时几乎没有`() {
        // 光球轮廓处为 1（贴图亮度不随系数整体漂移）
        assertEquals(1.0, StarCorona.plumeProfile(1.0), 1e-6)
        // 单调下降
        var previous = StarCorona.plumeProfile(1.0)
        for (step in 1..20) {
            val radius = 1.0 + step * 0.05
            val current = StarCorona.plumeProfile(radius)
            assertTrue("r=$radius 处亮度 $current 没有低于上一档 $previous", current < previous)
            previous = current
        }
        // 数量级判据：1.5 R 处应在 10% 以内（幂律长尾会在这里还在 40% 以上，即"整窗灰雾"）
        assertTrue("1.5 R 处 ${StarCorona.plumeProfile(1.5)} 仍太亮", StarCorona.plumeProfile(1.5) < 0.10)
        // 2 R 处基本看不出来
        assertTrue("2 R 处 ${StarCorona.plumeProfile(2.0)} 仍太亮", StarCorona.plumeProfile(2.0) < 0.02)
    }

    @Test
    fun `冕流径向剖面对非法半径返回 0 而不是 NaN`() {
        assertEquals(0.0, StarCorona.plumeProfile(Double.NaN), 0.0)
        assertEquals(0.0, StarCorona.plumeProfile(Double.POSITIVE_INFINITY), 0.0)
        // 半径小于 1（圆面内部）按 1 处理：那块被光球挡住，但不得算出 NaN / 大于 1
        assertEquals(1.0, StarCorona.plumeProfile(0.5), 0.0)
    }

    @Test
    fun `非法边缘比例给出全零而不是崩溃`() {
        // 0 / 1 / 负数都意味着"圆面占满或超出贴图"，此时整张图应当全黑
        assertEquals(0f, StarCorona.intensityAt(0.5f, 0.3, seed, discEdgeRatio = 0f), 0f)
        assertEquals(0f, StarCorona.intensityAt(0.5f, 0.3, seed, discEdgeRatio = 1f), 0f)
        assertEquals(0f, StarCorona.intensityAt(0.5f, 0.3, seed, discEdgeRatio = -0.2f), 0f)
    }

    @Test
    fun `日冕板只铺到约 1点72 倍圆面半径`() {
        // 板半边 / 圆面半径 = 1 / 0.58 ≈ 1.72。旧值 0.45 是 2.22 倍，会把整窗糊住
        val ratio = 1.0 / StarCorona.DISC_EDGE_RATIO
        assertTrue("圆面只占板的 ${"%.2f".format(1f / ratio)}", StarCorona.DISC_EDGE_RATIO in 0.55f..0.62f)
        assertTrue("板放大倍数 $ratio 过大", ratio < 1.8)
    }
}
