package com.spacetraveler.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视频面板适配的回归锁（R5「浏览器窗体内平面视频被遮挡」的根因）。
 *
 * 现象：浏览器把播放页嵌进自己的框架，可用高度只剩 598 dp，而面板**按常量**建成 720 dp，
 * 多出来的 61 dp 伸进上方工具栏与控制条下面，被不透明 2D 层盖住 ⇒「一层被遮挡」。
 * 判据：面板必须完全落在可用区域内（宽 ≤ 区域宽、高 ≤ 区域高），且宽高比保持不变。
 */
class MediaPanelFitTest {

    private val sixteenNine = 16f / 9f

    @Test
    fun 区域刚好同比例时铺满且不留边() {
        val fit = fitPanelInArea(1280f, 720f, sixteenNine)
        assertEquals(1280f, fit.width, 1e-3f)
        assertEquals(720f, fit.height, 1e-3f)
    }

    @Test
    fun 区域比画面矮时按高度收并保持比例() {
        // 浏览器嵌入后的真实可用区（800 − 122 工具栏 − 80 控制条 = 598）。
        val fit = fitPanelInArea(1280f, 598f, sixteenNine)
        assertTrue("面板不得超出可用区高度", fit.height <= 598f + 1e-3f)
        assertTrue("面板不得超出可用区宽度", fit.width <= 1280f + 1e-3f)
        assertEquals("比例必须保持", sixteenNine, fit.width / fit.height, 1e-3f)
        assertEquals(598f, fit.height, 1e-3f)
    }

    @Test
    fun 区域比画面窄时按宽度收并保持比例() {
        val fit = fitPanelInArea(900f, 720f, sixteenNine)
        assertEquals(900f, fit.width, 1e-3f)
        assertEquals("比例必须保持", sixteenNine, fit.width / fit.height, 1e-3f)
        assertTrue("面板不得超出可用区高度", fit.height <= 720f + 1e-3f)
    }

    @Test
    fun 任意区域下都完全落在区域内() {
        val areas = listOf(1280f to 720f, 1280f to 598f, 640f to 800f, 300f to 200f)
        val aspects = listOf(16f / 9f, 4f / 3f, 2f, 0.5f, 2f)
        areas.forEach { (w, h) ->
            aspects.forEach { aspect ->
                val fit = fitPanelInArea(w, h, aspect)
                assertTrue("宽超出：$w×$h @ $aspect -> ${fit.width}", fit.width <= w + 1e-3f)
                assertTrue("高超出：$w×$h @ $aspect -> ${fit.height}", fit.height <= h + 1e-3f)
                assertEquals("比例漂了：$w×$h @ $aspect", aspect, fit.width / fit.height, 1e-3f)
            }
        }
    }

    @Test
    fun 退化输入返回零尺寸而不是一块极小面板() {
        assertEquals(0f, fitPanelInArea(0f, 720f, sixteenNine).width, 0f)
        assertEquals(0f, fitPanelInArea(1280f, 0f, sixteenNine).height, 0f)
        assertEquals(0f, fitPanelInArea(1280f, 720f, 0f).width, 0f)
        assertEquals(0f, fitPanelInArea(Float.NaN, 720f, sixteenNine).width, 0f)
        assertEquals(0f, fitPanelInArea(1280f, 720f, Float.POSITIVE_INFINITY).width, 0f)
    }
}
