package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 压力判定器的**回归锁**。
 *
 * 这条逻辑决定「什么时候开始降级」，错一档的后果是**画面无故变糙**（降得太早）
 * 或**掉了帧却不降**（降得太晚）。两种都不会崩，所以只能靠断言锁住。
 *
 * 全部用例都喂**构造出来的帧间隔**，不依赖真实帧率：模拟器上跑不出稳定 16.7 ms，
 * 但压力量表本身与设备无关。
 */
class FramePressureTrackerTest {

    /** 60 Hz 的默认预算（毫秒），与 [DEFAULT_BUDGET_MS] 一致。 */
    private val budget = DEFAULT_BUDGET_MS

    /**
     * 喂同一档位的间隔足够多帧，返回稳态读数。
     *
     * 用 `frames` 帧而不是一帧：指数平滑要收敛（α=0.15 时约 20 帧），
     * 同时帧预算是自适应的（第一帧的间隔会成为 floor），必须让它先稳定下来。
     */
    private fun settle(
        tracker: FramePressureTracker,
        intervalMs: Float,
        frames: Int = 40,
        startSeconds: Double = 0.0,
    ): FramePressureReading {
        var reading = tracker.update(intervalMs, 0f, startSeconds)
        for (index in 1 until frames) {
            // 每帧 25 ms 的时钟步进：与"真的在掉帧"同一个量级，迟滞计时才有意义
            reading = tracker.update(intervalMs, 0f, startSeconds + index * 0.025)
        }
        return reading
    }

    @Test
    fun `贴着预算的帧间隔判为宽松`() {
        val tracker = FramePressureTracker()
        // 17.1 ms 是模拟器实测的"最快档"（58.5 fps），应当落在宽松档
        val reading = settle(tracker, 17.1f)
        assertEquals(FramePressureLevel.RELAXED, reading.level)
    }

    @Test
    fun `掉到四十帧判为吃紧`() {
        val tracker = FramePressureTracker()
        // 25.1 ms = 39.9 fps，是浏览器视频播放时的实测帧间隔
        val reading = settle(tracker, 25.1f)
        assertTrue(
            "25.1 ms 应判为 TIGHT（实测 39.9 fps），实际 ${reading.level}",
            reading.level == FramePressureLevel.TIGHT,
        )
    }

    @Test
    fun `半帧率判为临界`() {
        val tracker = FramePressureTracker()
        // 33.3 ms = 30 fps：这时任何降级都比继续掉帧好
        val reading = settle(tracker, 33.3f)
        assertEquals(FramePressureLevel.CRITICAL, reading.level)
    }

    @Test
    fun `升档不等停留时间`() {
        val tracker = FramePressureTracker()
        settle(tracker, 17.1f)
        // 指数平滑本身要十来帧才收敛（α=0.15），但**迟滞不能额外加时间**：
        // 12 帧 × 25 ms = 0.3 s，短于降档要求的 0.4 s —— 也就是"升档没有停留要求"
        var reading = tracker.update(33.3f, 0f, 2.0)
        var frames = 1
        while (reading.level != FramePressureLevel.CRITICAL && frames < 20) {
            frames++
            reading = tracker.update(33.3f, 0f, 2.0 + frames * 0.025)
        }
        assertEquals(FramePressureLevel.CRITICAL, reading.level)
        assertTrue(
            "升档不该额外等停留（应在 0.4 s 内到达临界，实际 $frames 帧）",
            frames <= 16,
        )
    }

    @Test
    fun `降档要等停留时间`() {
        val tracker = FramePressureTracker()
        settle(tracker, 33.3f)
        assertEquals(FramePressureLevel.CRITICAL, tracker.update(33.3f, 0f, 5.0).level)
        // 帧间隔恢复后，前 0.4 s 内不许降档（迟滞）：平滑需要时间，且我们要求持续
        var seconds = 5.0
        repeat(6) {
            seconds += 0.025
            tracker.update(17.1f, 0f, seconds)
        }
        assertEquals(
            "0.15 s 内不该降档（迟滞）",
            FramePressureLevel.CRITICAL,
            tracker.update(17.1f, 0f, seconds).level,
        )
        // 持续超过停留时间 + 平滑收敛之后，应当回到宽松
        seconds += 1.5
        val recovered = settle(tracker, 17.1f, frames = 40, startSeconds = seconds)
        assertEquals(FramePressureLevel.RELAXED, recovered.level)
    }

    @Test
    fun `帧预算跟着实测最小间隔走`() {
        val tracker = FramePressureTracker()
        // 一台 90 Hz 的设备：实测 11.1 ms。预算必须压到 11.1，否则 11.1/16.7=0.67
        // 会永远判成宽松，永远不降级
        val reading = settle(tracker, 11.1f)
        assertTrue("预算应压到 11.1 ms 附近，实际 ${reading.budgetMs}", reading.budgetMs < 12.0f)
    }

    @Test
    fun `预算不会超过默认值`() {
        val tracker = FramePressureTracker()
        // 一直跑 40 ms：最小间隔回升得很慢（0.25 ms/s），预算不该被拉到默认值以上
        val reading = settle(tracker, 40f, frames = 200)
        assertTrue("预算上限是 ${budget}ms，实际 ${reading.budgetMs}", reading.budgetMs <= budget + 0.001f)
        // 40 ms 的间隔一定是临界
        assertEquals(FramePressureLevel.CRITICAL, reading.level)
    }

    @Test
    fun `首帧不计入间隔统计`() {
        val tracker = FramePressureTracker()
        // 首帧 interval=0（没有上一帧）：不能当成"极快"，否则预算会被压到下限
        val first = tracker.update(0f, 5f, 0.0)
        assertEquals(0, first.sampleCount)
        assertEquals(FramePressureLevel.NORMAL, first.level)
        assertTrue("预算不该被 0 拉低到下限以下", first.budgetMs >= MIN_BUDGET_MS)
        assertEquals(5.0f, first.bodyEmaMs, 0.001f)
    }

    @Test
    fun `时钟不可用时不降档`() {
        val tracker = FramePressureTracker()
        settle(tracker, 33.3f)
        assertEquals(FramePressureLevel.CRITICAL, tracker.update(33.3f, 0f, Double.NaN).level)
        // NaN 时钟：没有停留判据，维持现状
        repeat(400) { tracker.update(17.1f, 0f, Double.NaN) }
        assertEquals(FramePressureLevel.CRITICAL, tracker.update(17.1f, 0f, Double.NaN).level)
    }

    @Test
    fun `reset 之后回到未采样状态`() {
        val tracker = FramePressureTracker()
        settle(tracker, 40f)
        tracker.reset()
        val reading = tracker.update(0f, 3f, 0.0)
        assertEquals(0, reading.sampleCount)
        assertEquals(FramePressureLevel.NORMAL, reading.level)
    }

    @Test
    fun `档位序比较按严重程度`() {
        assertTrue(FramePressureLevel.TIGHT.atLeast(FramePressureLevel.NORMAL))
        assertTrue(FramePressureLevel.CRITICAL.atLeast(FramePressureLevel.TIGHT))
        assertTrue(!FramePressureLevel.RELAXED.atLeast(FramePressureLevel.NORMAL))
        assertTrue(FramePressureLevel.NORMAL.atLeast(FramePressureLevel.NORMAL))
    }
}
