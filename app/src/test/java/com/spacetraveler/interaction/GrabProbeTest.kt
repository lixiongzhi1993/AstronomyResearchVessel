package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GrabProbe] 的限频与格式锁（BUG-0305 的可观测性）。
 *
 * 这些用例存在的理由：`GrabProbe` 是"没命中也要留证据"的唯一实现，
 * 一旦它退化成"只在近处打"或"每次调用都打"，真机取证会重新变回靠猜。
 */
class GrabProbeTest {

    @Test
    fun `第一次调用立刻打`() {
        val probe = GrabProbe(tag = "TABLET-GRAB")
        val line = probe.take(nowSeconds = 10.0) { "握拳但未够到平板" }
        assertNotNull("第一次不该被限频挡掉", line)
        assertTrue("必须带标签前缀", line!!.startsWith("TABLET-GRAB: "))
    }

    @Test
    fun `间隔之内不再打`() {
        val probe = GrabProbe(tag = "X")
        assertNotNull(probe.take(1.0) { "a" })
        assertNull("0.9 s 后仍在限频窗口内", probe.take(1.9) { "b" })
        assertNotNull("满 1 s 后再打", probe.take(2.0) { "c" })
    }

    @Test
    fun `被限频挡掉的帧不构造文本`() {
        val probe = GrabProbe(tag = "X")
        probe.take(1.0) { "first" }
        var built = false
        probe.take(1.2) {
            built = true
            "second"
        }
        assertTrue("限频挡掉时不应该付拼字符串的代价", !built)
    }

    @Test
    fun `时钟不可用时不打`() {
        val probe = GrabProbe(tag = "X")
        assertNull(probe.take(Double.NaN) { "should not print" })
        assertNull(probe.take(Double.POSITIVE_INFINITY) { "should not print" })
    }

    @Test
    fun `reset 之后立刻能打`() {
        val probe = GrabProbe(tag = "X")
        probe.take(1.0) { "a" }
        assertNull(probe.take(1.1) { "b" })
        probe.reset()
        assertNotNull("松拳 / 换目标后重新开始观察，第一条不能被挡", probe.take(1.2) { "c" })
    }

    @Test
    fun `未够到读数带手位置与门槛`() {
        val line =
            GrabProbe.missLine(
                handM = Vec3(0.5f, 1.0f, -0.6f),
                targetLabel = "平板",
                gapM = 0.42f,
                reachM = 0.095f,
            )
        assertTrue("要写出目标", line.contains("平板"))
        assertTrue("要写出实测距离（厘米）", line.contains("42.0cm"))
        assertTrue("要写出判据上限", line.contains("9.5cm"))
        assertTrue("要写出手的三轴位置", line.contains("手=("))
    }

    @Test
    fun `拿不到手位置的读数说明缺什么`() {
        val line = GrabProbe.noHandLine(targetLabel = "平板", frameCount = 0)
        assertTrue("要能看出是关节缺数据", line.contains("手位置为空"))
        assertTrue("要写出目标", line.contains("平板"))
        assertTrue("要写出手数", line.contains("0 只"))
    }
}
