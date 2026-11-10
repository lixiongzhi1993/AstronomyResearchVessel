package com.spacetraveler.predev.celestial

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 噪声与色彩管线的纯逻辑单测：不渲染整图，跑得快。 */
class NoiseAndColorTest {

    @Test
    fun `同 seed 同坐标给出同一噪声`() {
        val a = ValueNoise3(1234L)
        val b = ValueNoise3(1234L)
        val samples = listOf(0.0 to 0.0, 3.7 to -2.1, 128.25 to 64.5)
        samples.forEach { (x, z) ->
            assertEquals(a.value(x, 0.5, z), b.value(x, 0.5, z), 0.0)
        }
    }

    @Test
    fun `不同 seed 给出不同噪声`() {
        val a = ValueNoise3(1L)
        val b = ValueNoise3(2L)
        var differences = 0
        for (index in 0 until 64) {
            if (a.value(index * 0.37, 0.5, index * 0.11) != b.value(index * 0.37, 0.5, index * 0.11)) differences++
        }
        assertTrue("至少应有一半采样不同（实际 $differences/64）", differences > 32)
    }

    @Test
    fun `噪声值落在 0 到 1`() {
        val noise = ValueNoise3(7L)
        for (index in 0 until 512) {
            val value = noise.value(index * 0.173, index * 0.311, index * 0.07)
            assertTrue("越界：$value", value in 0.0..1.0)
        }
    }

    @Test
    fun `fbm 与 ridged 都归一化在 0 到 1 且稳定`() {
        val noise = ValueNoise3(42L)
        for (index in 0 until 128) {
            val x = index * 0.29
            val fbm = noise.fbm(x, 1.3, x * 0.5, octaves = 5)
            val ridged = noise.ridged(x, 2.7, x * 0.25, octaves = 5)
            assertTrue("fbm 越界：$fbm", fbm in 0.0..1.0)
            assertTrue("ridged 越界：$ridged", ridged in 0.0..1.0)
            assertEquals(fbm, noise.fbm(x, 1.3, x * 0.5, octaves = 5), 0.0)
        }
    }

    @Test
    fun `色调映射把线性值压进 0 到 255 且单调`() {
        val previous = LinearColor.BLACK.toDisplaySrgb().first
        var lastGreen = previous
        var previousInput = 0.0
        listOf(0.02, 0.1, 0.5, 1.0, 4.0, 100.0).forEach { input ->
            val (red, green, blue) = LinearColor(input, input, input).toDisplaySrgb()
            assertTrue(red in 0..255 && green in 0..255 && blue in 0..255)
            assertEquals(red, green)
            assertEquals(green, blue)
            assertTrue("亮度应随输入单调不减：$previousInput -> $input", green >= lastGreen)
            lastGreen = green
            previousInput = input
        }
        assertEquals(0, LinearColor.BLACK.toDisplaySrgb().first)
        assertEquals(255, LinearColor(10_000.0, 10_000.0, 10_000.0).toDisplaySrgb().first)
    }

    @Test
    fun `颜色混合端点与中间值`() {
        val black = LinearColor.BLACK
        val white = LinearColor.WHITE
        assertEquals(black, black.mix(white, 0.0))
        assertEquals(white, black.mix(white, 1.0))
        val middle = black.mix(white, 0.5)
        assertEquals(0.5, middle.r, 1e-12)
        assertEquals(0.5, middle.luminance(), 1e-12)
    }

    @Test
    fun `域扭曲改变了采样点但不改变确定性`() {
        val noise = ValueNoise3(9L)
        val point = com.spacetraveler.predev.celestial.math.Vec3(1.0, 2.0, 3.0)
        val first = noise.warp(point, strength = 0.8, scale = 1.0)
        val second = noise.warp(point, strength = 0.8, scale = 1.0)
        assertEquals(first, second)
        assertNotEquals(point, first)
    }
}
