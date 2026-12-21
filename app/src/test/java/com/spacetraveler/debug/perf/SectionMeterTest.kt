package com.spacetraveler.debug.perf

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [SectionMeter] 的三个口径必须分得清（2026-12-07，逐组件性能分析）。
 *
 * 这里要锁住的不是"能统计"，而是**分母**：
 * - 均摊/帧的分母是**总帧数**（含这个组件没跑的帧）；
 * - 出现时均值的分母是**它出现过的帧数**。
 *
 * 两者混淆过一次就会得出"星尘每帧 12 ms"这种结论（它其实只是每 40 帧重烘一次），
 * 而性能排期会被这种错误结论带偏。
 */
class SectionMeterTest {

    @Before
    fun setUp() {
        com.spacetraveler.platform.FrameSectionRecorder.reset()
        SectionMeter.enabled = true
        SectionMeter.reset()
    }

    @After
    fun tearDown() {
        SectionMeter.enabled = false
        SectionMeter.reset()
        com.spacetraveler.platform.FrameSectionRecorder.reset()
    }

    /** 造一帧：只登记给定的切片。 */
    private fun frame(vararg sections: Pair<String, Long>) {
        com.spacetraveler.platform.FrameSectionRecorder.reset()
        sections.forEach { (name, nanos) -> com.spacetraveler.platform.FrameSectionRecorder.add(name, nanos) }
        SectionMeter.recordFrame()
    }

    @Test
    fun `均摊以总帧数为分母，出现时均值以出现帧数为分母`() {
        frame("ST/a" to 2_000_000L) // 1 帧，2 ms
        frame("ST/b" to 1_000_000L) // 另一帧，只有 b
        val snapshot = SectionMeter.snapshot()
        assertNotNull(snapshot)
        val a = snapshot!!.sections.first { it.name == "ST/a" }
        assertEquals(2, snapshot.frames)
        assertEquals(1, a.framesSeen)
        assertEquals(1.0f, a.perFrameMs, 1e-4f) // 2 ms ÷ 2 帧
        assertEquals(2.0f, a.meanWhenSeenMs, 1e-4f) // 2 ms ÷ 1 帧
        assertEquals(0.5f, a.appearanceRatio, 1e-4f)
    }

    @Test
    fun `同一帧内同名切片累加`() {
        com.spacetraveler.platform.FrameSectionRecorder.reset()
        com.spacetraveler.platform.FrameSectionRecorder.add("ST/tiled", 1_000_000L)
        com.spacetraveler.platform.FrameSectionRecorder.add("ST/tiled", 3_000_000L)
        SectionMeter.recordFrame()
        val stat = SectionMeter.snapshot()!!.sections.single()
        assertEquals(4.0f, stat.perFrameMs, 1e-4f)
    }

    @Test
    fun `关掉之后不再记样本`() {
        frame("ST/a" to 1_000_000L)
        SectionMeter.enabled = false
        frame("ST/a" to 9_000_000L)
        val stat = SectionMeter.snapshot()!!.sections.single()
        assertEquals(1, SectionMeter.snapshot()!!.frames)
        assertEquals(1.0f, stat.perFrameMs, 1e-4f)
    }

    @Test
    fun `没有样本时快照为空`() {
        assertNull(SectionMeter.snapshot())
    }

    @Test
    fun `快照按均摊降序排列`() {
        frame("ST/cheap" to 100_000L, "ST/expensive" to 5_000_000L, "ST/mid" to 1_000_000L)
        val names = SectionMeter.snapshot()!!.sections.map { it.name }
        assertEquals(listOf("ST/expensive", "ST/mid", "ST/cheap"), names)
    }

    @Test
    fun `环形缓冲只用最近若干帧的样本算 p95 与最大`() {
        // 先塞一帧超大值，再用 CAPACITY_FRAMES 帧小值把它挤出窗口
        frame("ST/a" to 900_000_000L)
        repeat(SectionMeter.CAPACITY_FRAMES) { frame("ST/a" to 1_000_000L) }
        val stat = SectionMeter.snapshot()!!.sections.single()
        // 出现时均值仍是"累计 ÷ 出现帧数"，包含那一帧大值 ⇒ 只断言 p95 与最大被挤出
        assertTrue("最大应已被挤出：${stat.maxMs}", stat.maxMs <= 1.0f)
        assertTrue("p95 应已被挤出：${stat.p95WhenSeenMs}", stat.p95WhenSeenMs <= 1.0f)
    }
}
