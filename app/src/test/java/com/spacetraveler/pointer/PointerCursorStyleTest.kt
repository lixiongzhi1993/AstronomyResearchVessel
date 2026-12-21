package com.spacetraveler.pointer

import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一指向点（`PointerCursorStyle`）的纯函数锁。
 *
 * 为什么要有这一组：同一套"环 + 心点"曾经在四处各写一遍
 * （四屏 HUD / 星图 HUD / 望远镜屏 / 仪表台中间屏），颜色、半径比、角直径全都漂过，
 * 出现"望远镜屏是青色方点、星图是固定 1.2 cm"这种形态。这里把**唯一权威**的数值与换算
 * 锁成断言，谁再改常量都会先红一次。
 */
class PointerCursorStyleTest {

    /** 浮点比较容差（比值类常量只需约 1e-6 的精度，米制换算按 float 误差放宽）。 */
    private val tolerance = 1e-5f

    @Test
    fun `角直径按距离线性换算成四边形边长`() {
        // 手算：side = 2 * d * tan(0.35°)；1 m 处 ≈ 12.2 mm
        val expected1m = 2f * tan(Math.toRadians(0.35)).toFloat()
        assertEquals(expected1m, PointerCursorStyle.quadSideMeters(1f), 1e-6f)
        // 两倍距离 → 两倍边长（角直径恒定的定义）
        assertEquals(2f * expected1m, PointerCursorStyle.quadSideMeters(2f), 1e-5f)
        // 0.5 m 视距（仪表台/望远镜屏的典型眼距）≈ 6 mm
        assertEquals(0.0061f, PointerCursorStyle.quadSideMeters(0.5f), 5e-4f)
    }

    @Test
    fun `距离为零或负时边长归零而不是 NaN`() {
        // 眼位落在光标上时 toEye.length() 可能是 0，除零会得到 NaN 再传给 Transform
        assertEquals(0f, PointerCursorStyle.quadSideMeters(0f), 0f)
        assertEquals(0f, PointerCursorStyle.quadSideMeters(-1f), 0f)
        assertTrue(!PointerCursorStyle.quadSideMeters(0f).isNaN())
    }

    @Test
    fun `环与心点的比例由边长统一派生`() {
        val side = PointerCursorStyle.quadSideMeters(1f)
        assertEquals(side * 0.40f, PointerCursorStyle.ringRadiusM(side), tolerance)
        assertEquals(side * PointerCursorStyle.RING_STROKE_RATIO, PointerCursorStyle.ringStrokeM(side), tolerance)
        assertEquals(side * 0.16f, PointerCursorStyle.dotRadiusM(side), tolerance)
        // 心点必须落在环内，否则读成"环里套了个更大的点"
        assertTrue(PointerCursorStyle.dotRadiusM(side) < PointerCursorStyle.ringRadiusM(side))
        // 描边不能粗到把环填实（0.08 * 2 / 0.40 = 40% 的环宽被吃掉，环心仍是空的）
        assertTrue(PointerCursorStyle.ringStrokeM(side) * 2f < PointerCursorStyle.ringRadiusM(side))
    }

    @Test
    fun `环宽与环半径之比必须与支架屏看得见的那条环同宽`() {
        // 2026-12-04：0.045 时环宽只有 0.54 px 落在最终屏上，被采样平均成一圈暗噪声，
        // 看起来像"空心细环"；支架屏（网格型）那条环是 2.2 mm / 10.8 mm 半径 ≈ 0.20。
        // 这条断言把"两处看起来是同一条环"钉住：改细到看不见之前先红。
        val ratio = PointerCursorStyle.RING_STROKE_RATIO / PointerCursorStyle.RING_RADIUS_RATIO
        assertEquals(0.20f, ratio, 0.03f)
        // 64 px 贴图上环宽必须 ≥ 4 px（低于 4 px 时缩小到 10–14 px 的屏上只剩亚像素）
        assertTrue(PointerCursorStyle.TEXTURE_SIDE_PX * PointerCursorStyle.RING_STROKE_RATIO >= 4f)
    }

    @Test
    fun `贴图按中心对称绘制所需的比例都小于半边长`() {
        val halfSideRatio = 0.5f
        assertTrue(PointerCursorStyle.RING_RADIUS_RATIO + PointerCursorStyle.RING_STROKE_RATIO / 2f < halfSideRatio)
        assertTrue(PointerCursorStyle.DOT_RADIUS_RATIO < halfSideRatio)
        assertTrue(PointerCursorStyle.DOT_CORE_STOP_RATIO in 0f..1f)
        assertEquals(64, PointerCursorStyle.TEXTURE_SIDE_PX)
    }

    @Test
    fun `浮点颜色与打包 ARGB 是同一个颜色`() {
        val argb = PointerCursorStyle.COLOR_ARGB
        val red = ((argb shr 16) and 0xFF) / 255f
        val green = ((argb shr 8) and 0xFF) / 255f
        val blue = (argb and 0xFF) / 255f
        assertEquals(red, PointerCursorStyle.COLOR_R, 1f / 255f)
        assertEquals(green, PointerCursorStyle.COLOR_G, 1f / 255f)
        assertEquals(blue, PointerCursorStyle.COLOR_B, 1f / 255f)
        // 不透明：黑底加法混合下 alpha 必须满，否则屏上的点会暗一档
        assertEquals(0xFF, (argb ushr 24) and 0xFF)
    }
}
