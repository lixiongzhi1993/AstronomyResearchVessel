package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 轮盘整形（死区 + 径向曲线）的单测。
 *
 * 每条断言都对应一句能被玩家感知的话："推到底就是满速"、"斜着推不比正着推慢"、
 * "手抖不会让船自己转"。整形参数一改，这些断言会立刻指出哪条被破坏。
 */
class PadShapingTest {

    /** 相对比较的容差：整形里有一层自己的 pow，浮点误差在 1e-6 量级够用。 */
    private val tolerance = 1e-5f

    @Test
    fun `正中间输出为零`() {
        assertEquals(PadDeflection.CENTER, PadShaping.shape(PadDeflection.CENTER))
    }

    @Test
    fun `死区内一律归零`() {
        // 死区边界以内（含边界）都不产生输入：这是"松手后船不会自己转"的唯一保证
        val inside = PadDeflection(PadShaping.DEAD_ZONE_RADIUS * 0.99f, 0f)
        assertEquals(PadDeflection.CENTER, PadShaping.shape(inside))
        val atEdge = PadDeflection(PadShaping.DEAD_ZONE_RADIUS, 0f)
        assertEquals(PadDeflection.CENTER, PadShaping.shape(atEdge))
    }

    @Test
    fun `死区外的噪声被压到零`() {
        // 实测噪声上限约 0.08，必须在死区内
        assertTrue("实测抖动上限应落在死区里", 0.08f < PadShaping.DEAD_ZONE_RADIUS)
        val noise = PadDeflection(0.05f, -0.06f)
        assertEquals(PadDeflection.CENTER, PadShaping.shape(noise))
    }

    @Test
    fun `推到边缘恰好是满速`() {
        val shaped = PadShaping.shape(PadDeflection(1f, 0f))
        assertEquals(1f, shaped.radius, tolerance)
        assertEquals(0f, shaped.y, tolerance)
    }

    @Test
    fun `推过盘面之外仍按满速算`() {
        val shaped = PadShaping.shape(PadDeflection(3f, 4f))
        assertEquals("超出盘面不应继续加速", 1f, shaped.radius, tolerance)
    }

    @Test
    fun `方向完全不变`() {
        // 45° 斜推：整形后 x 与 y 必须仍然相等，否则斜着推会"拐弯"
        val shaped = PadShaping.shape(PadDeflection(0.7f, 0.7f))
        assertEquals(shaped.x, shaped.y, tolerance)
        assertTrue(shaped.x > 0f)
    }

    @Test
    fun `任意方向的满行程都给出相同的模长`() {
        // 这是"只有径向曲线"的意义：斜推到底不比正推慢
        val angles = listOf(0f, 30f, 45f, 60f, 90f, 135f, 200f, 300f)
        angles.forEach { degrees ->
            val radians = Math.toRadians(degrees.toDouble())
            val raw = PadDeflection(kotlin.math.cos(radians).toFloat(), kotlin.math.sin(radians).toFloat())
            val shaped = PadShaping.shape(raw)
            assertEquals("$degrees° 的满行程应与其他方向一致", 1f, shaped.radius, 1e-4f)
        }
    }

    @Test
    fun `曲线让中段更细腻`() {
        // 死区与边缘之间取正中：线性映射应给 0.5，指数 1.6 会给出更小的值
        val middle = (PadShaping.DEAD_ZONE_RADIUS + 1f) / 2f
        val shaped = PadShaping.shape(PadDeflection(middle, 0f))
        assertTrue("中段应低于线性值 0.5，实际 ${shaped.radius}", shaped.radius < 0.5f)
        assertTrue("但不能低到没反应", shaped.radius > 0.25f)
    }

    @Test
    fun `单调递增`() {
        var previous = -1f
        var radius = 0f
        while (radius <= 1f) {
            val shaped = PadShaping.shape(PadDeflection(radius, 0f))
            assertTrue("半径 $radius 处不单调", shaped.radius >= previous)
            previous = shaped.radius
            radius += 0.02f
        }
    }

    @Test
    fun `负方向与正方向对称`() {
        val right = PadShaping.shape(PadDeflection(0.6f, 0f))
        val left = PadShaping.shape(PadDeflection(-0.6f, 0f))
        assertEquals(right.radius, left.radius, tolerance)
        assertEquals(-right.x, left.x, tolerance)
    }

    @Test
    fun `行程比例夹在 0 到 1`() {
        assertEquals(0f, PadShaping.travelFraction(PadDeflection.CENTER), tolerance)
        assertEquals(1f, PadShaping.travelFraction(PadDeflection(1f, 0f)), tolerance)
        assertEquals("超过 1 也要夹住", 1f, PadShaping.travelFraction(PadDeflection(2f, 0f)), tolerance)
    }

    @Test
    fun `合位移由两个分量算出`() {
        val deflection = PadDeflection(0.3f, 0.4f)
        assertEquals(0.5f, deflection.radius, 1e-6f)
        assertEquals(0.5f, sqrt(0.3f * 0.3f + 0.4f * 0.4f), 1e-6f)
    }

    @Test
    fun `死区半径是 12 percent 且曲线指数是 1_6`() {
        // 这两个数写在文档 §5.2，是手感基准；改动必须同步改文档
        assertEquals(0.12f, PadShaping.DEAD_ZONE_RADIUS, 1e-6f)
        assertEquals(1.6f, PadShaping.RESPONSE_EXPONENT, 1e-6f)
        assertTrue("回中时间必须是正数", PadShaping.SPRING_RETURN_SECONDS > 0f)
        assertTrue(abs(PadShaping.SPRING_RETURN_SECONDS - 0.12f) < 1e-6f)
    }
}
