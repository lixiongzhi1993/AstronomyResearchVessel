package com.spacetraveler.galaxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「星系模型图集（底盘 + PSF 拼一张）」的回归锁。
 *
 * ## 为什么这条必须单测
 *
 * 拼图集的错误在设备上表现成"模型糊 / 星点是方块 / 底盘边缘有一条亮边"，
 * 但每一种都很难从日志或截图归因（模拟器截图里空间层还不一定进画面）。
 * 能在 JVM 里钉住的是**像素事实**与**UV 事实**：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 两块方块不重叠、都在图集内 | UV 指错区域 → 星点采到底盘像素（或反之） |
 * | 底盘像素逐位搬过来 | 少一行 / 多一行 → 底盘整体倾斜一个纹素 |
 * | UV 向内缩半个纹素 | 双线性取到隔壁方块 → 边缘出现别人的像素 |
 * | PSF 中心亮、角落近 0 | 衰减写反 → 星点变成硬边方块 |
 * | PSF alpha = 255 | 依赖 alpha 的材质下整层消失 |
 * | 非正方形底盘被拒绝 | 悄悄拉伸 → 星系看起来是扁的 |
 */
class GalaxyModelAtlasTest {

    /** 造一张可辨认的测试底盘：每个像素的值都等于它的线性下标。 */
    private fun samplePlate(size: Int): GalaxyPlate {
        val argb = IntArray(size * size) { index ->
            (0xFF shl 24) or ((index and 0xFF) shl 16) or ((index and 0xFF) shl 8) or (index and 0xFF)
        }
        return GalaxyPlate(widthPx = size, heightPx = size, argb = argb)
    }

    @Test
    fun `图集尺寸等于底盘加隔离带加 PSF`() {
        val plateSize = 16
        val atlas = GalaxyModelAtlas.compose(samplePlate(plateSize), psfSizePixels = 8)
        assertEquals(plateSize + GalaxyModelAtlas.GAP_PIXELS + 8, atlas.widthPx)
        assertEquals("高取两方块中较高的那个", plateSize, atlas.heightPx)
        assertEquals(atlas.widthPx * atlas.heightPx, atlas.argb.size)
    }

    @Test
    fun `底盘像素逐位搬到左侧`() {
        val plateSize = 16
        val plate = samplePlate(plateSize)
        val atlas = GalaxyModelAtlas.compose(plate, psfSizePixels = 8)
        for (row in 0 until plateSize) {
            for (column in 0 until plateSize) {
                assertEquals(
                    "第 ($column, $row) 个底盘像素没搬到图集原位",
                    plate.argb[row * plateSize + column],
                    atlas.argb[row * atlas.widthPx + column],
                )
            }
        }
    }

    @Test
    fun `隔离带是空的`() {
        val plateSize = 16
        val atlas = GalaxyModelAtlas.compose(samplePlate(plateSize), psfSizePixels = 8)
        for (row in 0 until atlas.heightPx) {
            for (gap in 0 until GalaxyModelAtlas.GAP_PIXELS) {
                val column = plateSize + gap
                assertEquals(
                    "隔离带 ($column, $row) 应为全 0：留它是为了不让双线性采到隔壁方块",
                    0,
                    atlas.argb[row * atlas.widthPx + column],
                )
            }
        }
    }

    @Test
    fun `两块的 UV 不重叠且都向内缩了半个纹素`() {
        val plateSize = 32
        val psfSize = 16
        val atlas = GalaxyModelAtlas.compose(samplePlate(plateSize), psfSizePixels = psfSize)
        val disk = atlas.diskUv
        val star = atlas.starUv

        assertTrue("底盘 UV 必须完全在星点 UV 左边：${disk.u1} vs ${star.u0}", disk.u1 < star.u0)
        assertTrue("UV 必须留在 0–1 内", disk.u0 > 0f && star.u1 < 1f)
        assertTrue("底盘 UV 上下都缩进了", disk.v0 > 0f && disk.v1 < 1f)
        assertTrue("星点 UV 上下都缩进了", star.v0 > 0f && star.v1 < 1f)
        // 半个纹素 = 0.5 / 宽，最左一个纹素的中心正好在 u = 0.5/宽
        assertEquals(0.5f / atlas.widthPx, disk.u0, 1e-6f)
        assertEquals(0.5f / atlas.heightPx, 1f - disk.v1, 1e-6f)
    }

    @Test
    fun `PSF 中心最亮、角落接近零`() {
        val size = GalaxyModelAtlas.PSF_SIZE_PIXELS
        val pixels = GalaxyModelAtlas.psfPixels(size)
        assertEquals(size * size, pixels.size)

        val center = pixels[(size / 2) * size + size / 2] and 0xFF
        val corner = pixels[0] and 0xFF
        // 采样点在纹素中心（不是几何中心），所以中心像素是 253 而不是 255 —— 满亮附近即可
        assertTrue("PSF 中心必须接近满亮（实际 $center）", center >= 248)
        assertTrue("PSF 角落必须基本为 0（实际 $corner）：否则星点是硬边方块", corner <= 2)

        // 灰阶：三通道相同（颜色由顶点色给，PSF 只给软边）
        for (pixel in pixels) {
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            assertEquals("PSF 必须是灰阶", red, green)
            assertEquals("PSF 必须是灰阶", red, blue)
            assertEquals("PSF 的 alpha 必须恒为 255", 0xFF, (pixel ushr 24) and 0xFF)
        }
    }

    @Test
    fun `PSF 随半径单调下降`() {
        val size = GalaxyModelAtlas.PSF_SIZE_PIXELS
        val pixels = GalaxyModelAtlas.psfPixels(size)
        val center = size / 2
        var previous = 256
        for (offset in 0 until center) {
            val level = pixels[center * size + (center + offset)] and 0xFF
            assertTrue("沿半径方向必须单调不增（offset=$offset 实际 $level > $previous）", level <= previous)
            previous = level
        }
        assertTrue("最外一列必须已经很暗（实际 $previous）", previous <= 40)
    }

    @Test
    fun `不同 PSF 边长给出不同的 UV 区`() {
        val small = GalaxyModelAtlas.compose(samplePlate(32), psfSizePixels = 8)
        val large = GalaxyModelAtlas.compose(samplePlate(32), psfSizePixels = 32)
        assertNotEquals("PSF 边长变了，星点方块在 UV 里的宽度必须跟着变", small.starUv.u1, large.starUv.u1)
        assertTrue("方块越大，占的 UV 区间越宽", large.starUv.u1 - large.starUv.u0 > small.starUv.u1 - small.starUv.u0)
    }

    @Test
    fun `非正方形底盘被拒绝`() {
        val plate = GalaxyPlate(widthPx = 16, heightPx = 8, argb = IntArray(16 * 8))
        val failure = runCatching { GalaxyModelAtlas.compose(plate, psfSizePixels = 8) }.exceptionOrNull()
        assertTrue("非正方形底盘会让星系被拉扁，必须拒绝：$failure", failure is IllegalArgumentException)
    }

    @Test
    fun `PSF 边长太小被拒绝`() {
        val failure = runCatching { GalaxyModelAtlas.psfPixels(4) }.exceptionOrNull()
        assertTrue("PSF 太小时看不出中心亮、边缘暗：$failure", failure is IllegalArgumentException)
    }
}
