package com.spacetraveler.universe

import com.spacetraveler.universe.blackbodySrgb
import com.spacetraveler.universe.blackbodyXyz
import com.spacetraveler.universe.colorIndexToKelvin
import com.spacetraveler.universe.kelvinToRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 恒星颜色（普朗克 × CIE 1931）的单元测试。
 *
 * 断言的依据是 `docs/astronomy/star-catalog.md` 里"B−V → 色温 → 颜色"的物理链路，
 * 以及 CIE 标准光源的已知色度坐标（D65 白点 x=0.3127, y=0.3290）。
 * 这些性质与设备无关，改坏任何一环都能在 JVM 单测里发现。
 */
class StarColorTest {

    @Test
    fun `低温星是橙红色`() {
        val (red, green, blue) = blackbodySrgb(3000f)
        assertTrue("红通道应满值（实测 $red）", red > 0.99f)
        assertTrue("绿应明显低于红（$green）", green < red - 0.15f)
        assertTrue("蓝应明显低于绿（$blue）", blue < green - 0.15f)
    }

    @Test
    fun `太阳温度接近白色`() {
        val (red, green, blue) = blackbodySrgb(5778f)
        assertTrue("太阳不应发红（$red / $green / $blue）", red > 0.99f)
        assertTrue("绿通道应接近满值（$green）", green > 0.9f)
        assertTrue("蓝通道应接近满值（$blue）", blue > 0.85f)
        // 太阳实际略偏暖：蓝应略低于红
        assertTrue("太阳应略带暖调（$blue < $red）", blue < red)
    }

    @Test
    fun `高温星是蓝白色`() {
        val (red, green, blue) = blackbodySrgb(20000f)
        assertTrue("蓝通道应满值（$blue）", blue > 0.99f)
        assertTrue("绿应低于蓝（$green）", green < blue)
        assertTrue("红应明显低于绿（$red）", red < green)
    }

    @Test
    fun `色度随温度单调变化`() {
        // 温度越高越偏蓝：蓝/红比值必须单调递增，不能有折返
        var previousRatio = 0f
        for (kelvin in listOf(2500f, 3500f, 4500f, 5778f, 8000f, 12000f, 20000f, 30000f)) {
            val (red, _, blue) = blackbodySrgb(kelvin)
            val ratio = blue / red
            assertTrue("$kelvin K 的蓝/红比应高于更低温度（实测 $ratio vs $previousRatio）", ratio > previousRatio)
            previousRatio = ratio
        }
    }

    @Test
    fun `分量始终落在 0 到 1`() {
        for (kelvin in listOf(1200f, 1800f, 3000f, 5778f, 10000f, 40000f, 100000f)) {
            val (red, green, blue) = blackbodySrgb(kelvin)
            for ((name, value) in listOf("r" to red, "g" to green, "b" to blue)) {
                assertTrue("$kelvin K 的 $name=$value 越界", value in 0f..1f)
            }
            assertEquals("最亮通道应为 1（归一化约定）", 1f, maxOf(red, green, blue), 1e-4f)
        }
    }

    @Test
    fun `6500K 的色度接近 D65 白点`() {
        // CIE 1931 下 6500 K 黑体的色度坐标应落在 (0.3135, 0.3238) 附近，
        // D65 白点 (0.3127, 0.3290) 用的是同一个色温 —— 偏差只来自配色函数的拟合精度
        val xyz = blackbodyXyz(6500f)
        val sum = xyz[0] + xyz[1] + xyz[2]
        val chromaticityX = xyz[0] / sum
        val chromaticityY = xyz[1] / sum
        assertEquals(0.3135f, chromaticityX, 0.01f)
        assertEquals(0.3238f, chromaticityY, 0.01f)
    }

    @Test
    fun `B-V 与色温的链路在太阳处对齐`() {
        // 太阳 B−V ≈ 0.65 → Ballesteros 公式 ≈ 5778 K（误差 < 2%）
        val kelvin = colorIndexToKelvin(0.65f)
        assertTrue("太阳色温算出来应是 $kelvin K", kelvin in 5600f..5950f)
        val (red, green, blue) = kelvinToRgb(kelvin)
        assertTrue("太阳不应发蓝（$blue）", blue < red)
    }
}
