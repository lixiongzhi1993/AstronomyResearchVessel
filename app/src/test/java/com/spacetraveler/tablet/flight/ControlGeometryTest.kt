package com.spacetraveler.tablet.flight

import com.spacetraveler.flight.PadDeflection
import com.spacetraveler.flight.PadShaping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 控件几何（像素 → 归一化值）的单测。
 *
 * 这些断言里最重要的是**方向性**：y 轴翻错会让"往上推变成往下俯冲"，
 * 而这类错误在界面截图上是看不出来的（手柄确实跟着手指走了）。
 */
class ControlGeometryTest {

    /** 一个 200×200 像素的方形轮盘：盘心 (100,100)，半径 100。 */
    private val size = 200f
    private val center = 100f

    @Test
    fun `盘心是零位移`() {
        val deflection = ControlGeometry.padDeflectionFromPixels(center, center, size, size)
        assertEquals(0f, deflection.x, 1e-6f)
        assertEquals(0f, deflection.y, 1e-6f)
    }

    @Test
    fun `屏幕右方是正 x`() {
        val deflection = ControlGeometry.padDeflectionFromPixels(150f, center, size, size)
        assertEquals(0.5f, deflection.x, 1e-6f)
        assertEquals(0f, deflection.y, 1e-6f)
    }

    @Test
    fun `屏幕上方是正 y（y 轴必须翻转）`() {
        // 屏幕坐标 y 向下：手指在盘心上方 50 px 是 y=50
        val deflection = ControlGeometry.padDeflectionFromPixels(center, 50f, size, size)
        assertEquals("往上推必须得到正的俯仰（抬头）", 0.5f, deflection.y, 1e-6f)
        assertEquals(0f, deflection.x, 1e-6f)
    }

    @Test
    fun `屏幕下方是负 y（低头）`() {
        val deflection = ControlGeometry.padDeflectionFromPixels(center, 150f, size, size)
        assertEquals(-0.5f, deflection.y, 1e-6f)
    }

    @Test
    fun `边缘是满位移`() {
        val right = ControlGeometry.padDeflectionFromPixels(200f, center, size, size)
        assertEquals(1f, right.x, 1e-6f)
        val top = ControlGeometry.padDeflectionFromPixels(center, 0f, size, size)
        assertEquals(1f, top.y, 1e-6f)
    }

    @Test
    fun `角上被夹到单位圆内`() {
        val corner = ControlGeometry.padDeflectionFromPixels(200f, 0f, size, size)
        assertEquals("推到角上不应超过满行程", 1f, corner.radius, 1e-5f)
        // 45° 方向：两个分量应相等
        assertEquals(corner.x, corner.y, 1e-5f)
    }

    @Test
    fun `控件之外仍夹到单位圆`() {
        val beyond = ControlGeometry.padDeflectionFromPixels(500f, 500f, size, size)
        assertEquals(1f, beyond.radius, 1e-5f)
    }

    @Test
    fun `非方形控件用短边当半径`() {
        // 400×200 的控件：半径取短边的一半 = 100，所以盘心在 (200,100)，
        // 圆周在 x=100 与 x=300，而不是控件左右边界（0 与 400）。
        val atCircleEdge = ControlGeometry.padDeflectionFromPixels(300f, 100f, 400f, 200f)
        assertEquals(1f, atCircleEdge.x, 1e-6f)
        val atControlEdge = ControlGeometry.padDeflectionFromPixels(400f, 100f, 400f, 200f)
        assertEquals("超过圆周也要夹到 1", 1f, atControlEdge.x, 1e-6f)
        val outsideCircle = ControlGeometry.padDeflectionFromPixels(350f, 100f, 400f, 200f)
        assertEquals(1f, outsideCircle.x, 1e-6f)
    }

    @Test
    fun `尺寸为零时返回零位移而不是除零`() {
        val deflection = ControlGeometry.padDeflectionFromPixels(10f, 10f, 0f, 0f)
        assertEquals(PadDeflection.CENTER, deflection)
    }

    @Test
    fun `纵向滑块底部是零顶部是一`() {
        // 屏幕下方 y 大：底部 = 0（不推），顶部 = 1（推满）
        assertEquals(0f, ControlGeometry.verticalPositionFromPixels(200f, 200f), 1e-6f)
        assertEquals(1f, ControlGeometry.verticalPositionFromPixels(0f, 200f), 1e-6f)
        assertEquals(0.5f, ControlGeometry.verticalPositionFromPixels(100f, 200f), 1e-6f)
    }

    @Test
    fun `横向滑块左边是零右边是一`() {
        assertEquals(0f, ControlGeometry.horizontalPositionFromPixels(0f, 200f), 1e-6f)
        assertEquals(1f, ControlGeometry.horizontalPositionFromPixels(200f, 200f), 1e-6f)
        assertEquals(0.5f, ControlGeometry.horizontalPositionFromPixels(100f, 200f), 1e-6f)
    }

    @Test
    fun `滑块换算与手柄位置互为逆运算`() {
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { value ->
            val pixelY = ControlGeometry.verticalPixelOf(value, 200f)
            assertEquals(
                "纵向往返应还原：$value",
                value,
                ControlGeometry.verticalPositionFromPixels(pixelY, 200f),
                1e-6f,
            )
            val pixelX = ControlGeometry.horizontalPixelOf(value, 200f)
            assertEquals(
                "横向往返应还原：$value",
                value,
                ControlGeometry.horizontalPositionFromPixels(pixelX, 200f),
                1e-6f,
            )
        }
    }

    @Test
    fun `滑块超出控件范围被夹紧`() {
        assertEquals(0f, ControlGeometry.verticalPositionFromPixels(999f, 200f), 1e-6f)
        assertEquals(1f, ControlGeometry.verticalPositionFromPixels(-50f, 200f), 1e-6f)
    }

    @Test
    fun `从像素到轴值的完整链路（轮盘推到右边缘）`() {
        // 端到端：像素 → 归一化 → 整形 → 偏航轴值
        val deflection = ControlGeometry.padDeflectionFromPixels(200f, center, size, size)
        val shaped = PadShaping.shape(deflection)
        assertEquals("推到边缘应得到满偏航", 1f, shaped.x, 1e-5f)
        assertTrue("不能有过冲", shaped.radius <= 1f + 1e-5f)
    }

    @Test
    fun `死区之内的像素不产生输入`() {
        // 盘心 + 10 px（归一化 0.1，小于死区 0.12）
        val deflection = ControlGeometry.padDeflectionFromPixels(center + 10f, center, size, size)
        assertEquals(PadDeflection.CENTER, PadShaping.shape(deflection))
    }
}
