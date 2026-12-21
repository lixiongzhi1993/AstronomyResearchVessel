package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 雷达屏像素配方的回归锁。
 *
 * 验收口径直接对应用户需求：「绿色底 + 白色同心圆 + 十字坐标轴」，
 * 所以这里只测这四件事：底色是绿的、环上有白、环间是底色、十字轴穿过圆心。
 */
class StarMapRadarFaceTest {

    private val style = RadarFaceStyle(sizePx = 128, ringCount = 4)
    private val size = style.sizePx
    private val center = (size - 1) / 2

    private fun pixels(): IntArray = radarFaceArgb(style)

    private fun luminance(argb: Int): Int {
        val r = argb shr 16 and 0xFF
        val g = argb shr 8 and 0xFF
        val b = argb and 0xFF
        return (r + g + b) / 3
    }

    @Test
    fun `圆心与十字轴上必然是白线 不是底色`() {
        val px = pixels()
        assertTrue("圆心必须是十字轴交点", luminance(px[center * size + center]) > 180)
        // 十字轴：同一行 / 同一列远离圆环的位置也应是白线
        assertTrue("水平轴", luminance(px[center * size + (center - 40)]) > 180)
        assertTrue("竖直轴", luminance(px[(center - 40) * size + center]) > 180)
    }

    @Test
    fun `环上有白 环间是绿底`() {
        val px = pixels()
        val radiusPx = center * 0.98
        // 沿 45° 方向取样，避开十字轴（否则测到的是轴不是环）
        val step = kotlin.math.sqrt(0.5)
        fun sampleAt(fraction: Double): Int {
            val x = (center + radiusPx * fraction * step).toInt()
            val y = (center - radiusPx * fraction * step).toInt()
            return px[y * size + x]
        }
        for (index in 1..style.ringCount) {
            val onRing = sampleAt(index.toDouble() / style.ringCount)
            assertTrue("第 $index 道环应为白线，实测亮度 ${luminance(onRing)}", luminance(onRing) > 170)
        }
        // 两道环正中间：仍应是绿底（绿色通道最高）
        val between = sampleAt(0.5 / style.ringCount)
        assertTrue("环间应为底色", luminance(between) < 150)
        assertEquals("底色主色相应是绿", true, (between shr 8 and 0xFF) > (between shr 16 and 0xFF))
    }

    @Test
    fun `左右上下对称 且全部不透明`() {
        val px = pixels()
        for (offset in listOf(7, 19, 33, 51)) {
            val left = px[center * size + (center - offset)]
            val right = px[center * size + (center + offset)]
            assertEquals("水平镜像 x±$offset", left, right)
            val up = px[(center - offset) * size + center]
            val down = px[(center + offset) * size + center]
            assertEquals("竖直镜像 y±$offset", up, down)
        }
        assertTrue("必须全不透明", px.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun `圆盘外缘留出底色 不会被环线填满`() {
        val px = pixels()
        val corner = px[0]
        assertEquals("角落必须是底色", style.backgroundArgb, corner)
    }
}
