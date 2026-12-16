package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 圆面外结构（日珥 / 针状体）生成器的回归锁。
 *
 * 只断言**形状与边界**，不断言某个纹素的具体亮度 —— 亮度是观感参数，会随真机调：
 *
 * - 只在有对流 / 磁活动的星上出现（致密残骸、黑洞必须没有）；
 * - 圆面内部严格为 0（不能压住光球）；
 * - 结构必须真的越过 1.0 R，但有上限（不能变成一圈戒指）；
 * - 同种子可复现、不同种子不同。
 */
class StarLimbStructuresTest {

    private val seed = 424242L

    /** 太阳档外观：默认米粒 + 默认黑子覆盖率。 */
    private val activeAppearance =
        StarAppearance(
            baseColor = LinearRgb(1f, 0.87f, 0.66f),
            seed = seed,
        )

    /** 致密残骸外观：无对流、无黑子（中子星 / 白矮星那一档）。 */
    private val quietAppearance =
        StarAppearance(
            baseColor = LinearRgb(0.8f, 0.85f, 1f),
            seed = seed,
            granulationAmplitude = 0f,
            spotCoverage = 0f,
        )

    @Test
    fun `致密残骸没有圆面外结构`() {
        assertFalse(StarLimbStructures.hasStructures(quietAppearance))
        assertEquals(0, StarLimbStructures.arcCount(quietAppearance))
        // 无结构时整张贴图必须是全黑（加法层上等价于"不发光"）
        val pixels = StarLimbStructures.renderArgb(128, quietAppearance)
        assertTrue("无结构星仍画出了 ${pixels.count { it != OPAQUE_BLACK }} 个非黑纹素", pixels.all { it == OPAQUE_BLACK })
    }

    @Test
    fun `星面亮斑散射只进入开启光晕的恒星图层`() {
        val size = 192
        val activity = StarLimbStructures.renderArgb(size, activeAppearance, includeActiveGlow = true)
        val quiet = StarLimbStructures.renderArgb(size, quietAppearance, includeActiveGlow = true)
        assertTrue(quiet.all { it == OPAQUE_BLACK })
        val levels = (size / 3 until 2 * size / 3).flatMap { y ->
            (size / 3 until 2 * size / 3).map { x -> activity[y * size + x] and 255 }
        }
        assertTrue("亮区需要局部增强", levels.max() > 55)
        assertTrue("暗部需要保留原有细节", levels.min() < 8)
        assertTrue("不能铺成均匀蒙层", levels.distinct().size > 20)
    }

    @Test
    fun `太阳档有结构且条数在 2 到 6 之间`() {
        assertTrue(StarLimbStructures.hasStructures(activeAppearance))
        val arcs = StarLimbStructures.arcCount(activeAppearance)
        assertTrue("日珥条数 $arcs 越界", arcs in 2..6)
    }

    @Test
    fun `圆面内部严格为 0`() {
        val size = 256
        val pixels = StarLimbStructures.renderArgb(size, activeAppearance)
        val half = (size - 1) * 0.5f
        val pxPerRadius = StarCorona.DISC_EDGE_RATIO * half
        // 留 1 纹素余量：贴图是离散采样的，正好压在阈值上的点不算"压在光球上"
        val clearRadiusPx = 0.995f * pxPerRadius - 1f
        for (row in 0 until size) {
            for (column in 0 until size) {
                val dx = column - half
                val dy = row - half
                if (dx * dx + dy * dy >= clearRadiusPx * clearRadiusPx) continue
                assertEquals(
                    "圆面内 ($column,$row) 不该有日珥",
                    OPAQUE_BLACK,
                    pixels[row * size + column],
                )
            }
        }
    }

    @Test
    fun `结构越过轮廓但有高度上限`() {
        val size = 512
        val pixels = StarLimbStructures.renderArgb(size, activeAppearance)
        val half = (size - 1) * 0.5f
        val pxPerRadius = StarCorona.DISC_EDGE_RATIO * half
        var maxRadiusRatio = 0.0
        for (row in 0 until size) {
            for (column in 0 until size) {
                val intensity = (pixels[row * size + column] shr 8) and 0xFF
                if (intensity <= 5) continue
                val dx = column - half
                val dy = row - half
                val ratio = (sqrt(dx * dx + dy * dy) / pxPerRadius).toDouble()
                if (ratio > maxRadiusRatio) maxRadiusRatio = ratio
            }
        }
        assertTrue("最高结构只有 ${"%.3f".format(maxRadiusRatio)} R，没有越过轮廓", maxRadiusRatio > 1.005)
        // 弧顶上限 0.13 R ×（0.75 + 0.5 × 活动度）≈ 0.163 R，再加针状体的厚度余量
        assertTrue("最高结构 ${"%.3f".format(maxRadiusRatio)} R 过高，读成一圈环", maxRadiusRatio < 1.25)
    }

    @Test
    fun `结构是局部的弧与毛边 —— 不是一圈均匀的环`() {
        val size = 512
        val pixels = StarLimbStructures.renderArgb(size, activeAppearance)
        val half = (size - 1) * 0.5f
        val pxPerRadius = StarCorona.DISC_EDGE_RATIO * half
        // 沿圆周 180 个角度扇区，统计"1.02 R 之外是否有明显结构"
        val sectorCount = 180
        val litSectors = BooleanArray(sectorCount)
        for (row in 0 until size) {
            for (column in 0 until size) {
                val intensity = (pixels[row * size + column] shr 8) and 0xFF
                if (intensity <= 20) continue
                val dx = column - half
                val dy = row - half
                val radius = sqrt(dx * dx + dy * dy)
                if (radius <= 1.02 * pxPerRadius) continue
                val angle = Math.atan2(dy.toDouble(), dx.toDouble())
                val sector = ((angle + Math.PI) / (2 * Math.PI) * sectorCount).toInt()
                    .coerceIn(0, sectorCount - 1)
                litSectors[sector] = true
            }
        }
        val lit = litSectors.count { it }
        assertTrue("1.02 R 之外完全没有结构", lit > 0)
        assertTrue(
            "180 个扇区里 $lit 个有结构，已经接近一整圈环",
            lit < sectorCount * 0.6,
        )
    }

    @Test
    fun `同一种子给出同一套结构`() {
        val first = StarLimbStructures.renderArgb(96, activeAppearance)
        val second = StarLimbStructures.renderArgb(96, activeAppearance)
        assertArrayEqualsInts(first, second)

        val otherSeed = activeAppearance.copy(seed = seed + 1)
        val third = StarLimbStructures.renderArgb(96, otherSeed)
        assertFalse("换种子后贴图完全没变", first.contentEquals(third))
    }

    @Test
    fun `非法边长抛异常而不是静默返回空图`() {
        val thrown =
            runCatching { StarLimbStructures.renderArgb(0, activeAppearance) }.exceptionOrNull()
        assertTrue("边长 0 没有抛 IllegalArgumentException", thrown is IllegalArgumentException)
    }

    private fun assertArrayEqualsInts(expected: IntArray, actual: IntArray) {
        assertEquals("长度不同", expected.size, actual.size)
        for (index in expected.indices) {
            if (expected[index] != actual[index]) {
                assertEquals("第 $index 个纹素不同", expected[index], actual[index])
            }
        }
    }

    private companion object {
        /** 与 `StarLimbStructures` 内部约定一致的透明黑（alpha 255 + RGB 0）。 */
        const val OPAQUE_BLACK = 0xFF000000.toInt()
    }
}
