package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星光贴图与絮状雾片（沉浸星图需求 3b 的两个贴图）。
 *
 * 锁"形状"而不是"好不好看"：
 * 星芒必须**四向对称且比光晕伸得远**，雾片必须**有内部结构**且边缘透明。
 */
class StarMapSpriteTest {

    @Test
    fun `星光贴图中心最亮且四向对称`() {
        val side = StarMapStarGlareSprite.SIDE_PX
        val pixels = StarMapStarGlareSprite.argb(side)
        val center = (side - 1) / 2
        val centerAlpha = pixels[center * side + center] ushr 24
        assertTrue("中心必须接近满亮（实际=$centerAlpha）", centerAlpha > 240)

        // 四个轴向等距处必须同亮（四道芒是两对正交方向）
        val offset = side / 4
        val up = pixels[(center - offset) * side + center] ushr 24
        val down = pixels[(center + offset) * side + center] ushr 24
        val left = pixels[center * side + (center - offset)] ushr 24
        val right = pixels[center * side + (center + offset)] ushr 24
        assertEquals("上", up.toDouble(), down.toDouble(), 1.0)
        assertEquals("左", left.toDouble(), right.toDouble(), 1.0)
        assertEquals("上下与左右必须同量级", up.toDouble(), left.toDouble(), 2.0)
    }

    @Test
    fun `星光贴图的芒比光晕伸得远`() {
        val side = StarMapStarGlareSprite.SIDE_PX
        val pixels = StarMapStarGlareSprite.argb(side)
        // 门限 0.02：芒的末端应该还亮，光晕在这个半径已经归零
        val reach = StarMapStarGlareSprite.coverageRadiusFraction(pixels, side, threshold = 0.02f)
        assertTrue("芒必须跨到画面 60% 以外（实际=$reach）", reach > 0.6f)
        assertTrue("不能超出贴图（实际=$reach）", reach <= 1.0f)
    }

    @Test
    fun `星光贴图角落全透明`() {
        val side = StarMapStarGlareSprite.SIDE_PX
        val pixels = StarMapStarGlareSprite.argb(side)
        assertEquals(0, pixels[0] ushr 24)
        assertEquals(0, pixels[side - 1] ushr 24)
        assertEquals(0, pixels[(side - 1) * side] ushr 24)
        assertEquals(0, pixels[side * side - 1] ushr 24)
    }

    @Test
    fun `絮状雾片有内部结构`() {
        val side = StarMapFogSprite.SIDE_PX
        val pixels = StarMapFogSprite.argbNebula(side)
        val center = (side - 1) / 2
        assertTrue("中心必须有覆盖度（实际=${pixels[center * side + center] ushr 24}）", (pixels[center * side + center] ushr 24) > 100)
        assertEquals("四角必须完全透明", 0, pixels[0] ushr 24)

        // 结构 = 同一半径环上的 alpha 不再全等；均匀圆盘做不到这一点
        var minAlpha = 255
        var maxAlpha = 0
        for (y in 1 until side - 1) {
            for (x in 1 until side - 1) {
                val alpha = pixels[y * side + x] ushr 24
                if (alpha < minAlpha) minAlpha = alpha
                if (alpha > maxAlpha) maxAlpha = alpha
            }
        }
        assertTrue("内部必须有明暗差（$minAlpha..$maxAlpha）", maxAlpha - minAlpha > 30)
    }

    @Test
    fun `絮状雾片同种子一致`() {
        val first = StarMapFogSprite.argbNebula(StarMapFogSprite.SIDE_PX, seed = 42L)
        val second = StarMapFogSprite.argbNebula(StarMapFogSprite.SIDE_PX, seed = 42L)
        assertTrue("同种子必须逐像素一致", first.contentEquals(second))
        val other = StarMapFogSprite.argbNebula(StarMapFogSprite.SIDE_PX, seed = 43L)
        assertTrue("不同种子必须不同", !first.contentEquals(other))
    }

    @Test
    fun `圆盘回退版仍然中心亮`() {
        val side = StarMapFogSprite.SIDE_PX
        val pixels = StarMapFogSprite.argb(side)
        assertTrue("中心必须亮", (pixels[(side / 2) * side + side / 2] ushr 24) > 200)
        assertEquals("角落必须透明", 0, pixels[0] ushr 24)
    }
}
