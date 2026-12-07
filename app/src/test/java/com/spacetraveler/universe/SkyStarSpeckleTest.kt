package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SkyStarSpeckle`：程序化天图里的星点（纯函数）。
 *
 * 锁四件事：确定性、球面均匀（**没有星系权重表时的退化路径**，产品路径见
 * `SkyStarPlacementTest`）、亮度幂律、点绘是"加法且能跨接缝"。
 */
class SkyStarSpeckleTest {

    @Test
    fun `同种子同一片星野`() {
        val first = SkyStarSpeckle.specks(SkyNebula.seedOf("starfield"), count = 64)
        val second = SkyStarSpeckle.specks(SkyNebula.seedOf("starfield"), count = 64)
        assertEquals("数量一致", first.size, second.size)
        first.indices.forEach { index ->
            assertEquals("u 一致", first[index].u, second[index].u, 0f)
            assertEquals("v 一致", first[index].v, second[index].v, 0f)
            assertEquals("亮度一致", first[index].brightness, second[index].brightness, 0f)
        }
    }

    @Test
    fun `不同星系星野不同`() {
        val a = SkyStarSpeckle.specks(SkyNebula.seedOf("a"), count = 32)
        val b = SkyStarSpeckle.specks(SkyNebula.seedOf("b"), count = 32)
        val same = a.indices.count { index -> a[index].u == b[index].u && a[index].v == b[index].v }
        assertTrue("两个种子不能产生同一批位置（重叠 $same 颗）", same < a.size / 4)
    }

    @Test
    fun `没有星系权重表时位置球面均匀且落在图内`() {
        val specks = SkyStarSpeckle.specks(20261206L, count = 4096)
        var vSum = 0.0
        specks.forEach { speck ->
            assertTrue("u 必须在 0..1（实际=${speck.u}）", speck.u in 0f..1f)
            assertTrue("v 必须在 0..1（实际=${speck.v}）", speck.v in 0f..1f)
            vSum += speck.v
        }
        val mean = vSum / specks.size
        // 球面均匀时 v = acos(1−2ξ)/π 的均值是 0.5（南北半球对称）
        assertEquals("v 均值应接近 0.5", 0.5, mean, 0.02)
    }

    @Test
    fun `亮度幂律 亮星远少于暗星`() {
        val specks = SkyStarSpeckle.specks(777L, count = 8192)
        val bright = specks.count { it.brightness > 0.5f }
        val dim = specks.count { it.brightness < 0.1f }
        assertTrue("亮星必须少数（亮=$bright 暗=$dim）", bright < dim)
        assertTrue("亮度都在 0..1", specks.all { it.brightness in 0f..1f })
    }

    @Test
    fun `点绘是加法不擦背景`() {
        val side = 16
        val pixels = IntArray(side * side) { (0xFF shl 24) or 0x0020_2030 }
        val speck = SkyStarSpeckle.Speck(u = 0.5f, v = 0.5f, brightness = 1f, red = 1f, green = 1f, blue = 1f)
        SkyStarSpeckle.stamp(pixels, side, side, speck)
        val center = pixels[(side / 2) * side + side / 2]
        assertEquals("alpha 必须保持不透明", 0xFF, center ushr 24)
        val centerRed = (center shr 16) and 0xFF
        assertTrue("背景的 0x20 必须被加亮（实际=$centerRed）", centerRed > 0x20)
        val before = pixels[0]
        SkyStarSpeckle.stamp(pixels, side, side, speck)
        assertTrue("第二次点绘不能减少已有亮度", ((pixels[0] shr 16) and 0xFF) >= ((before shr 16) and 0xFF))
    }

    @Test
    fun `每颗星至少有一个不透明发光像素`() {
        val side = 24
        // 亚像素位置：从纹素中心到纹素角落，覆盖全部 0..0.5 的取整残差
        val offsets = listOf(0.0f, 0.1f, 0.25f, 0.4f, 0.5f, 0.75f, 0.9f)
        for (offsetX in offsets) {
            for (offsetY in offsets) {
                val pixels = IntArray(side * side) { (0xFF shl 24) }
                val speck =
                    SkyStarSpeckle.Speck(
                        u = (8f + offsetX) / side,
                        v = (8f + offsetY) / side,
                        brightness = 1f,
                        red = 1f,
                        green = 1f,
                        blue = 1f,
                    )
                SkyStarSpeckle.stamp(pixels, side, side, speck)
                val brightest = pixels.maxOf { it and 0xFF }
                assertEquals(
                    "亮度 1 的星在偏移($offsetX,$offsetY)处必须点到 255（实际=$brightest）",
                    255,
                    brightest,
                )
            }
        }
    }

    @Test
    fun `暗星是一个点而不是一团灰雾`() {
        val side = 24
        val pixels = IntArray(side * side) { (0xFF shl 24) }
        // 亮度 0.5 的星（中位偏亮）：核心纹素应拿到 128，相邻纹素不得超过余光上限
        val speck =
            SkyStarSpeckle.Speck(u = 8.2f / side, v = 8.2f / side, brightness = 0.5f, red = 1f, green = 1f, blue = 1f)
        SkyStarSpeckle.stamp(pixels, side, side, speck)
        val values = pixels.map { it and 0xFF }.sortedDescending()
        assertEquals("核心纹素必须拿到整份亮度的一半（0.5×255）", 127, values[0])
        assertTrue(
            "第二亮的纹素必须明显更暗（核心=${values[0]} 次亮=${values[1]}）",
            values[1] <= (SkyStarSpeckle.CORE_SIDE_SHARE * 255f).toInt(),
        )
    }

    @Test
    fun `接缝处的星点两侧都画`() {
        val width = 32
        val height = 16
        val pixels = IntArray(width * height) { (0xFF shl 24) }
        // u = 0.004 落在贴图左边缘，按等距柱面必须同时画到最右侧
        val speck = SkyStarSpeckle.Speck(u = 0.004f, v = 0.5f, brightness = 1f, red = 1f, green = 1f, blue = 1f)
        SkyStarSpeckle.stamp(pixels, width, height, speck)
        val leftEdge = (pixels[(height / 2) * width] shr 16) and 0xFF
        val rightEdge = (pixels[(height / 2) * width + width - 1] shr 16) and 0xFF
        assertTrue("左边缘应被点亮（实际=$leftEdge）", leftEdge > 0)
        assertTrue("右边缘应同时被点亮（实际=$rightEdge）", rightEdge > 0)
        assertNotEquals("不能只在一边", 0, leftEdge)
    }

    @Test
    fun `越界参数不抛异常`() {
        val pixels = IntArray(4)
        SkyStarSpeckle.stamp(pixels, 0, 0, SkyStarSpeckle.Speck(0.5f, 0.5f, 1f, 1f, 1f, 1f))
        SkyStarSpeckle.stamp(IntArray(4), 2, 2, SkyStarSpeckle.Speck(-1f, 2f, 1f, 1f, 1f, 1f))
        assertEquals("空星表", 0, SkyStarSpeckle.specks(1L, count = 0).size)
    }

    /**
     * `directionOf` 的坐标口径：几何星点层与贴图里的星必须落在**同一条视线**上。
     *
     * 锁三件事：`(u, v)` 与银道 `(l, b)` 的对应、经度在接缝处闭合、结果是单位向量。
     */
    @Test
    fun `星点方向按银道等距柱面换算`() {
        val white = SkyStarSpeckle.Speck(u = 0.5f, v = 0.5f, brightness = 1f, red = 1f, green = 1f, blue = 1f)
        // (u=0.5, v=0.5) = 银心（l = 0°, b = 0°）
        val center = SkyStarSpeckle.directionOf(white)
        val expectedCenter = galacticToEquatorialDirection(0f, 0f)
        assertEquals("银心 X", expectedCenter.x, center.x, 1e-5f)
        assertEquals("银心 Y", expectedCenter.y, center.y, 1e-5f)
        assertEquals("银心 Z", expectedCenter.z, center.z, 1e-5f)

        // v = 0 是**北银极**（b = +90°），不是赤道
        val northPole = SkyStarSpeckle.directionOf(white.copy(v = 0f))
        val expectedPole = galacticToEquatorialDirection(0f, 90f)
        assertEquals("北银极 Y", expectedPole.y, northPole.y, 1e-5f)

        // 经度在接缝处闭合：u = 0 与 u = 1 是同一条经线（l = ∓180°）
        val leftSeam = SkyStarSpeckle.directionOf(white.copy(u = 0f))
        val rightSeam = SkyStarSpeckle.directionOf(white.copy(u = 1f))
        assertEquals("接缝 X", leftSeam.x, rightSeam.x, 1e-4f)
        assertEquals("接缝 Y", leftSeam.y, rightSeam.y, 1e-4f)
        assertEquals("接缝 Z", leftSeam.z, rightSeam.z, 1e-4f)

        listOf(center, northPole, leftSeam).forEach { direction ->
            assertEquals("方向必须是单位向量", 1f, direction.length(), 1e-4f)
        }
    }
}
