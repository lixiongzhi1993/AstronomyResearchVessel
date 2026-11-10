package com.spacetraveler.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星体动画写入节流的回归锁。
 *
 * 这条锁保护的是**性能契约**，不是观感：一旦有人把 [StarAnimationCadence.shouldWrite]
 * 改回"每帧都写"，`advanceFlight` 里的 ECS 写入就会从 60 次/秒/窗 涨回 450 次/秒/窗，
 * 而这种退化在画面上一丁点都看不出来（官方经验 `only-submit-materially-changed-ecs-values`
 * 说的正是"视觉一致会掩盖这项成本"）。所以只能用单测钉住。
 */
class StarAnimationCadenceTest {

    @Test
    fun `还没写过时第一帧就该写`() {
        assertTrue(StarAnimationCadence.shouldWrite(lastWrittenSeconds = null, elapsedSeconds = 0f))
        assertTrue(StarAnimationCadence.shouldWrite(lastWrittenSeconds = null, elapsedSeconds = 17.3f))
    }

    @Test
    fun `间隔不足时不写`() {
        // 90 fps 的一帧是 11.1 ms，而最小间隔是 83.3 ms
        assertFalse(StarAnimationCadence.shouldWrite(lastWrittenSeconds = 1.000f, elapsedSeconds = 1.011f))
        assertFalse(StarAnimationCadence.shouldWrite(lastWrittenSeconds = 1.000f, elapsedSeconds = 1.080f))
    }

    @Test
    fun `刚好到达最小间隔就写`() {
        val last = 2.000f
        assertTrue(
            StarAnimationCadence.shouldWrite(
                lastWrittenSeconds = last,
                elapsedSeconds = last + StarAnimationCadence.MIN_INTERVAL_SECONDS,
            ),
        )
    }

    @Test
    fun `时间倒退时强制写一次`() {
        // 新会话 / 时钟被重置：不写的话动画会冻在上个会话的姿态
        assertTrue(StarAnimationCadence.shouldWrite(lastWrittenSeconds = 30f, elapsedSeconds = 0.5f))
    }

    @Test
    fun `时间不是有限值时不写`() {
        // 首帧 dt 异常（NaN 传播）时宁可不动，也不要把 NaN 写进四元数
        assertFalse(StarAnimationCadence.shouldWrite(lastWrittenSeconds = 1f, elapsedSeconds = Float.NaN))
        assertFalse(
            StarAnimationCadence.shouldWrite(lastWrittenSeconds = 1f, elapsedSeconds = Float.POSITIVE_INFINITY),
        )
    }

    @Test
    fun `一秒 90 帧只写 12 次`() {
        val frameSeconds = 1f / 90f
        var lastWritten: Float? = null
        var writes = 0
        // 跑 1 秒，累计时间用"帧号 × dt"而不是累加，避免浮点误差累积影响计数
        for (frame in 0..90) {
            val elapsed = frame * frameSeconds
            if (StarAnimationCadence.shouldWrite(lastWritten, elapsed)) {
                lastWritten = elapsed
                writes++
            }
        }
        // 命中的帧是 0, 8, 16, …, 88：t=0 那次 + 之后每 11 帧一次
        // （11 × 11.1 ms = 122 ms 才跨过 83.3 ms 的门槛，所以不是每 8 帧）
        assertEquals(12, writes)
    }

    @Test
    fun `写入频率就是每秒 12 次`() {
        assertEquals(12f, StarAnimationCadence.WRITES_PER_SECOND, 1e-6f)
        assertEquals(1f / 12f, StarAnimationCadence.MIN_INTERVAL_SECONDS, 1e-6f)
    }
}
