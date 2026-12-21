package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 压力档的**恢复**回归锁：掉帧之后必须降得回来。
 *
 * ## 为什么单独一组
 *
 * 压力判定的失效形态不是"判错一帧"，而是**卡在高压档不下来**：一旦卡住，
 * `overBudget` 恒为真（天体七档分级永久封顶）、健康帧计数永远是 0（重活永远不开工）、
 * 抽帧倍数长期生效。这些都不会崩，只会让画面永远比该有的样子粗 ——
 * 没有断言就永远发现不了（2026-12-07 模拟器实测踩到：`比=1.04` 却报 `TIGHT`）。
 */
class FramePressureRecoveryTest {

    /**
     * 喂一段固定间隔的帧。
     *
     * @param tracker 压力判定器
     * @param intervalMs 帧间隔（毫秒）；`0` = 本帧间隔不可用（暂停 / 时钟没走）
     * @param frames 帧数
     * @param startSeconds 起始时刻（秒）
     * @param stepSeconds 每帧推进的时钟秒数；`0` 用 intervalMs 换算
     * @return 结束时刻（秒）
     */
    private fun feed(
        tracker: FramePressureTracker,
        intervalMs: Float,
        frames: Int,
        startSeconds: Double,
        stepSeconds: Double = 0.0,
    ): Double {
        var seconds = startSeconds
        val step = if (stepSeconds > 0.0) stepSeconds else (intervalMs / 1000.0).coerceAtLeast(0.016)
        repeat(frames) {
            tracker.update(intervalMs, 4f, seconds)
            seconds += step
        }
        return seconds
    }

    @Test
    fun `掉帧尖峰之后回到宽松档`() {
        val tracker = FramePressureTracker()
        var seconds = feed(tracker, 300f, 15, 0.0)
        assertEquals(FramePressureLevel.CRITICAL, tracker.update(300f, 4f, seconds).level)
        seconds = feed(tracker, 17.1f, 600, seconds)
        val reading = tracker.update(17.1f, 4f, seconds)
        assertEquals("尖峰过后必须降回宽松（否则天体永久封顶）", FramePressureLevel.RELAXED, reading.level)
    }

    @Test
    fun `反复的无效间隔不能阻止降档`() {
        // 无效间隔（暂停 / 时钟没走 / 首帧）在旧实现里会被当成"仍在压力里"，
        // 每出现一次就把 0.4 s 的降档计时清零 —— 只要它比 0.4 s 更频繁，档位永远降不下来。
        val tracker = FramePressureTracker()
        var seconds = feed(tracker, 300f, 15, 0.0)
        assertEquals(FramePressureLevel.CRITICAL, tracker.update(300f, 4f, seconds).level)
        repeat(200) {
            // 每三帧插一个"间隔不可用"，中间是正常的 17.1 ms
            tracker.update(0f, 4f, seconds)
            seconds += 0.017
            tracker.update(17.1f, 4f, seconds)
            seconds += 0.017
            tracker.update(17.1f, 4f, seconds)
            seconds += 0.017
        }
        val reading = tracker.update(17.1f, 4f, seconds)
        assertEquals(
            "无效间隔不能把降档计时清零（2026-12-07 实测 `比=1.04 却报 TIGHT`）",
            FramePressureLevel.RELAXED,
            reading.level,
        )
    }

    @Test
    fun `持平帧不清零待定降档`() {
        val tracker = FramePressureTracker()
        var seconds = feed(tracker, 60f, 12, 0.0)
        assertEquals(FramePressureLevel.CRITICAL, tracker.update(60f, 4f, seconds).level)
        // 先落回吃紧（60 ms 的 EMA 先降到 30 ms 区间），再在"持平于当前档"的帧里
        // 混入正常帧：待定降档不该因为一帧"刚好还在同一档"就重新计时。
        seconds = feed(tracker, 30f, 30, seconds)
        seconds = feed(tracker, 17.1f, 120, seconds)
        val reading = tracker.update(17.1f, 4f, seconds)
        assertTrue(
            "持平帧不该拖住降档（当前 ${reading.level}，比=${reading.ratio}）",
            reading.level == FramePressureLevel.RELAXED || reading.level == FramePressureLevel.NORMAL,
        )
    }

    @Test
    fun `18_6ms 属于正常档而不是宽松档`() {
        // 18.6 / 16.7 = 1.11，刚过宽松上限（1.10）：这是"贴着预算跑"，不该判宽松。
        val tracker = FramePressureTracker()
        val seconds = feed(tracker, 18.6f, 400, 0.0)
        val reading = tracker.update(18.6f, 8f, seconds)
        assertEquals(FramePressureLevel.NORMAL, reading.level)
        assertEquals(1.11f, reading.ratio, 0.02f)
    }
}
