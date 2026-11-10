package com.spacetraveler.predev.celestial

import com.spacetraveler.predev.celestial.planet.PlanetAppearance
import com.spacetraveler.predev.celestial.planet.PlanetPreset
import com.spacetraveler.predev.celestial.planet.PlanetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 渲染确定性锁：**同 seed 同像素**。
 *
 * 这条测试是预研的前提 —— 没有它，"这版比上版好看"的对比会变成在比两个不同的随机宇宙。
 * 图很小（96²），跑得快；不追求画面质量，只锁确定性。
 */
class PlanetDeterminismTest {

    private val size = 96

    @Test
    fun `同 seed 两次渲染像素指纹一致`() {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 7L)
        val first = PlanetRenderer.render(appearance, size, samplesPerAxis = 1)
        val second = PlanetRenderer.render(appearance, size, samplesPerAxis = 1)
        assertEquals(first.fingerprint(), second.fingerprint())
    }

    @Test
    fun `换 seed 会改变画面`() {
        val first = PlanetRenderer.render(PlanetAppearance.of(PlanetPreset.EARTHLIKE, 7L), size, 1)
        val second = PlanetRenderer.render(PlanetAppearance.of(PlanetPreset.EARTHLIKE, 8L), size, 1)
        assertNotEquals(
            "不同 seed 应该产生不同的行星，否则 seed 没接进噪声",
            first.fingerprint(),
            second.fingerprint(),
        )
    }

    @Test
    fun `四种预置都能渲染出有内容的画面`() {
        PlanetPreset.entries.forEach { preset ->
            val buffer = PlanetRenderer.render(PlanetAppearance.of(preset, 3L), size, samplesPerAxis = 1)
            val metrics = buffer.metrics()
            assertEquals(size * size, metrics.pixelCount)
            assertTrue("${preset.commandName} 平均亮度不应为 0（说明有东西被画出来）", metrics.meanLuminance > 0.002)
            assertTrue("${preset.commandName} 对比度不应为 0", metrics.contrastStdDev > 0.0005)
        }
    }

    @Test
    fun `气态行星的亮度带应比冰质天体更暖`() {
        // 用"红减蓝"的均值判断色温：气态预置偏暖，冰质预置偏冷。
        val gas = PlanetRenderer.render(PlanetAppearance.of(PlanetPreset.GAS_GIANT, 5L), size, 1)
        val ice = PlanetRenderer.render(PlanetAppearance.of(PlanetPreset.ICE, 5L), size, 1)
        assertTrue(warmth(gas) > warmth(ice))
    }

    @Test
    fun `抗锯齿不会改变画面结构`() {
        val appearance = PlanetAppearance.of(PlanetPreset.DESERT, 11L)
        val aliased = PlanetRenderer.render(appearance, size, samplesPerAxis = 1)
        val antialiased = PlanetRenderer.render(appearance, size, samplesPerAxis = 2)
        // 指纹必然不同（采样数变了），但平均亮度的量级应接近。
        val ratio = antialiased.metrics().meanLuminance / aliased.metrics().meanLuminance
        assertTrue("平均亮度比值异常：$ratio", ratio in 0.9..1.1)
    }

    /** 画面整体色温（线性空间里红减蓝的均值）。 */
    private fun warmth(buffer: com.spacetraveler.predev.celestial.render.ImageBuffer): Double {
        var sum = 0.0
        for (y in 0 until buffer.height) {
            for (x in 0 until buffer.width) {
                val color = buffer.get(x, y)
                sum += color.r - color.b
            }
        }
        return sum / (buffer.width * buffer.height)
    }
}
