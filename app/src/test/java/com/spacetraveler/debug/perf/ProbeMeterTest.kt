package com.spacetraveler.debug.perf

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [ProbeMeter] 的口径锁（2026-12-10，真机逐模块性能采集）。
 *
 * 要锁住三件事：
 * 1. **任务口径**是"每次调用一次样本"，均值 = 合计 ÷ 次数（不是 ÷ 帧数）；
 * 2. **循环口径**的首帧没有间隔，不能把 0 算进平均间隔；帧率由平均间隔换算；
 * 3. **关掉之后不再登记**，且 `reset` 清干净（换用例重采时不能带上一轮的数）。
 */
class ProbeMeterTest {

    @Before
    fun setUp() {
        ProbeMeter.enabled = true
        ProbeMeter.reset()
    }

    @After
    fun tearDown() {
        ProbeMeter.enabled = false
        ProbeMeter.reset()
    }

    @Test
    fun `没有样本时快照为空`() {
        assertNull(ProbeMeter.snapshot())
    }

    @Test
    fun `任务按调用次数与合计求均值`() {
        ProbeMeter.record("audio.bgmRender", 2_000_000_000L) // 2000 ms
        ProbeMeter.record("audio.bgmRender", 1_000_000_000L) // 1000 ms
        val stat = ProbeMeter.snapshot()!!.tasks.single()
        assertEquals(2, stat.count)
        assertEquals(3000f, stat.totalMs, 1e-3f)
        assertEquals(1500f, stat.meanMs, 1e-3f)
        assertEquals(2000f, stat.maxMs, 1e-3f)
        assertEquals(1000f, stat.lastMs, 1e-3f)
    }

    @Test
    fun `任务按总耗时降序排列`() {
        ProbeMeter.record("cheap", 1_000_000L)
        ProbeMeter.record("expensive", 10_000_000L)
        val names = ProbeMeter.snapshot()!!.tasks.map { it.name }
        assertEquals(listOf("expensive", "cheap"), names)
    }

    @Test
    fun `循环首帧的零间隔不参与平均间隔`() {
        ProbeMeter.recordLoop("loop:surface", intervalNanos = 0L, bodyNanos = 5_000_000L)
        ProbeMeter.recordLoop("loop:surface", intervalNanos = 10_000_000L, bodyNanos = 3_000_000L)
        val loop = ProbeMeter.snapshot()!!.loops.single()
        assertEquals(2, loop.frames)
        // 间隔只取第二帧的 10 ms；若把首帧 0 算进去会变成 5 ms。
        assertEquals(10f, loop.averageIntervalMs, 1e-3f)
        assertEquals(100f, loop.framesPerSecond, 1e-3f)
        // 帧体两帧都算： (5 + 3) / 2 = 4 ms
        assertEquals(4f, loop.averageBodyMs, 1e-3f)
        assertEquals(5f, loop.maxBodyMs, 1e-3f)
        assertEquals(6f, loop.engineWaitMs, 1e-3f)
    }

    @Test
    fun `关掉之后 measure 不登记`() {
        ProbeMeter.enabled = false
        val value = ProbeMeter.measure("never") { 42 }
        assertEquals(42, value)
        assertNull(ProbeMeter.snapshot())
    }

    @Test
    fun `reset 清空任务与循环`() {
        ProbeMeter.record("t", 1_000_000L)
        ProbeMeter.recordLoop("loop:media", 16_000_000L, 2_000_000L)
        assertTrue(ProbeMeter.snapshot() != null)
        ProbeMeter.reset()
        assertNull(ProbeMeter.snapshot())
    }
}
