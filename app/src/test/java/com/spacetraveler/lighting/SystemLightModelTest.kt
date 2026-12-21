package com.spacetraveler.lighting

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SystemLightModel] 的判据测试。
 *
 * 这些用例锁住的是**亮度曲线的形状**（哪里饱和、哪里到底、单调性），不是某个具体数值：
 * 产品值允许在真机标定后调整，但"越靠近恒星越亮、越远越暗、上下有界"这三条不许被改坏。
 */
class SystemLightModelTest {

    @Test
    fun `窗框只有迎光面产生淡色溢光`() {
        val normal = -Vec3.FORWARD
        val full = SystemLightModel.MAX_INTENSITY
        assertEquals(0.12f, SystemLightModel.windowSpill(normal, Vec3.FORWARD, full), 1e-6f)
        assertEquals(0f, SystemLightModel.windowSpill(normal, normal, full), 0f)
        assertEquals(0f, SystemLightModel.windowSpill(normal, Vec3.RIGHT, full), 0f)
        assertEquals(0f, SystemLightModel.windowSpill(normal, null, full), 0f)
        assertEquals(0f, SystemLightModel.windowSpill(normal, Vec3.FORWARD, 0f), 0f)
        assertEquals(0.06f, SystemLightModel.windowSpill(normal, Vec3.FORWARD, full / 4f), 1e-6f)
    }

    @Test
    fun `degraded inputs turn the light off`() {
        assertEquals(0f, SystemLightModel.intensityOf(0.0, 1.0), 0f)
        assertEquals(0f, SystemLightModel.intensityOf(-1.0, 1.0), 0f)
        assertEquals(0f, SystemLightModel.intensityOf(Double.NaN, 1.0), 0f)
        assertEquals(0f, SystemLightModel.intensityOf(1.0, 0.0), 0f)
        assertEquals(0f, SystemLightModel.intensityOf(1.0, Double.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun `one astronomical unit reads the reference intensity`() {
        // 拐点定在 1：x = 1 → 压缩比 0.5 → 强度 = MAX × 0.5，必须等于 1 AU 的基准值
        val intensity = SystemLightModel.intensityOf(luminositySolar = 1.0, distanceAu = 1.0)
        assertEquals(SystemLightModel.MAX_INTENSITY * 0.5f, intensity, 1e-2f)
        assertEquals(SystemLightModel.REFERENCE_INTENSITY_AT_ONE_AU, intensity, 1e-2f)
    }

    @Test
    fun `intensity rises monotonically as the ship approaches the star`() {
        val distances = listOf(2_000.0, 30.0, 3.0, 1.0, 0.3, 0.1, 0.02)
        val samples =
            distances.map { distanceAu ->
                SystemLightModel.intensityOf(luminositySolar = 1.0, distanceAu = distanceAu)
            }
        for (index in 1 until samples.size) {
            // 远处会被 [MIN_INTENSITY] 兜住（30 AU 与 2000 AU 读数一样），
            // 所以判据是"不下降"，而不是处处严格上升 —— 兜底本身就是设计要求。
            assertTrue(
                "第 $index 个采样（${distances[index - 1]} AU → ${distances[index]} AU）不该变暗：" +
                    "${samples[index - 1]} → ${samples[index]}",
                samples[index] >= samples[index - 1],
            )
        }
        // 光照可读区间之内必须严格单调，否则"靠近恒星变亮"这条观感就断了
        val readable = samples.dropWhile { it <= SystemLightModel.MIN_INTENSITY }
        for (index in 1 until readable.size) {
            assertTrue(
                "可读区间内应严格变亮：${readable[index - 1]} → ${readable[index]}",
                readable[index] > readable[index - 1],
            )
        }
    }

    @Test
    fun `intensity stays inside the readable band at both extremes`() {
        val near = SystemLightModel.intensityOf(luminositySolar = 1.0, distanceAu = 0.001)
        val far = SystemLightModel.intensityOf(luminositySolar = 1.0, distanceAu = 2_000.0)
        // 0.001 AU 的辐照度是 10⁶，压缩比距离 1 只差 1e-6，所以容差取 0.05 而不是 0
        assertEquals(SystemLightModel.MAX_INTENSITY, near, 0.05f)
        assertEquals(SystemLightModel.MIN_INTENSITY, far, 1e-4f)
    }

    @Test
    fun `brighter star means brighter cabin at the same distance`() {
        val sun = SystemLightModel.intensityOf(luminositySolar = 1.0, distanceAu = 2.0)
        val giant = SystemLightModel.intensityOf(luminositySolar = 100.0, distanceAu = 2.0)
        assertTrue("光度大 100 倍应更亮：$sun → $giant", giant > sun)
    }

    @Test
    fun `color is normalized so its peak channel is one`() {
        listOf(2_600.0, 5_800.0, 9_000.0, 25_000.0).forEach { temperatureK ->
            val (red, green, blue) = SystemLightModel.colorOf(temperatureK)
            val peak = maxOf(red, maxOf(green, blue))
            assertEquals("色温 $temperatureK K 的峰值通道应归一到 1", 1f, peak, 1e-4f)
            assertTrue("色温 $temperatureK K 各分量应非负", red >= 0f && green >= 0f && blue >= 0f)
        }
    }

    @Test
    fun `degraded temperature falls back to warm white`() {
        val (red, green, blue) = SystemLightModel.colorOf(0.0)
        assertEquals(1f, red, 0f)
        assertTrue("兜底色应偏暖（绿 < 1）", green < 1f)
        assertTrue("兜底色应偏暖（蓝 < 绿）", blue < green)
    }

    @Test
    fun `cool star reads bluer than a warm one`() {
        val warm = SystemLightModel.colorOf(3_000.0)
        val cool = SystemLightModel.colorOf(15_000.0)
        assertTrue("冷星的红分量应更低：warm=${warm.first} cool=${cool.first}", cool.first < warm.first)
        assertTrue("冷星的蓝分量应更高：warm=${warm.third} cool=${cool.third}", cool.third > warm.third)
    }
}
