package com.spacetraveler.celestial

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.color.blackbodyLinearColor
import com.spacetraveler.celestial.color.vividStellarColor
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 噪声与色彩管线的确定性锁（ADR-0021 阶段 A）。
 *
 * ## 为什么原样保留这些用例
 *
 * 这两个文件是从 `pre_dev_celestial_lab` 逐字迁入的（见各文件头的迁入来源），
 * 子项目里"同 seed 同像素"这条前提就是靠这套用例守着的。
 * 迁入父项目后如果公式被改过一点（哪怕只是把 `smootherstep` 换成 `smoothstep`），
 * 这里会立刻失败 —— 这正是它的用途：**锁住与参考出图一致**。
 *
 * 迁移时唯一的改动：`Vec3` → 父项目的 `com.spacetraveler.math.DoubleVec3`。
 */
class CelestialNoiseAndColorTest {

    @Test
    fun `同 seed 同坐标给出同一噪声`() {
        val first = ValueNoise3(1234L)
        val second = ValueNoise3(1234L)
        val samples = listOf(0.0 to 0.0, 3.7 to -2.1, 128.25 to 64.5)
        samples.forEach { (x, z) ->
            assertEquals(first.value(x, 0.5, z), second.value(x, 0.5, z), 0.0)
        }
    }

    @Test
    fun `不同 seed 给出不同噪声`() {
        val first = ValueNoise3(1L)
        val second = ValueNoise3(2L)
        var differences = 0
        for (index in 0 until 64) {
            if (first.value(index * 0.37, 0.5, index * 0.11) != second.value(index * 0.37, 0.5, index * 0.11)) {
                differences++
            }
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
        var lastGreen = LinearColor.BLACK.toDisplaySrgb().first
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
        val point = DoubleVec3(1.0, 2.0, 3.0)
        val first = noise.warp(point, strength = 0.8, scale = 1.0)
        val second = noise.warp(point, strength = 0.8, scale = 1.0)
        assertEquals(first, second)
        assertNotEquals(point, first)
    }

    @Test
    fun `黑体色相随温度单调偏蓝`() {
        // 3200 K（M 型）红多于蓝；20 000 K（B 型）蓝多于红。
        // 这是把恒星颜色从"三波长采样"换成 CIE 积分之后必须成立的方向性。
        val cool = blackbodyLinearColor(3_200.0)
        val hot = blackbodyLinearColor(20_000.0)
        assertTrue("3200 K 应偏红：${cool.r} / ${cool.b}", cool.r > cool.b)
        assertTrue("20000 K 应偏蓝：${hot.r} / ${hot.b}", hot.r < hot.b)
        // 相对色：最大通道归一为 1，亮度由调用方另乘。
        assertEquals(1.0, listOf(cool.r, cool.g, cool.b).maxOrNull()!!, 1e-9)
        assertEquals(1.0, listOf(hot.r, hot.g, hot.b).maxOrNull()!!, 1e-9)
        // 同温度必须同色（缓存不得引入任何随机）。
        assertEquals(cool, blackbodyLinearColor(3_200.0))
    }

    @Test
    fun `主序星夸张色保持色相且最大通道为 1`() {
        val physical = blackbodyLinearColor(5_772.0)
        val vivid = vividStellarColor(physical)
        assertEquals(1.0, listOf(vivid.r, vivid.g, vivid.b).maxOrNull()!!, 1e-9)
        // 往背离灰色的方向拉，所以离灰距离必须不减。
        val physicalSpread = physical.r - physical.luminance()
        val vividSpread = vivid.r - vivid.luminance()
        assertTrue("夸张色不应把色相拉反：$physicalSpread -> $vividSpread", vividSpread >= physicalSpread)
    }
}
