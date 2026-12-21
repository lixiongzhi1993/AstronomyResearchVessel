package com.spacetraveler.debug.perf

import java.util.Arrays
import java.util.Locale

/**
 * 最近若干帧的**帧间隔 / 帧体耗时**统计（只记数，不画、不写 ECS）。
 *
 * ## 为什么需要它
 *
 * 已有的 `FRAME:` 日志只在**慢帧**时打一行（见 `content/UniverseStage.logSlowFrameIfNeeded`），
 * 正常运行时看不到任何帧数据；而「这个场景到底跑到多少帧、哪一帧卡了一下」正是
 * 资源排查要回答的第一个问题。这里把每帧的两个数记进固定长度的环形缓冲，
 * `res` 指令随时取一份汇总，不需要为了量帧率去改日志开关。
 *
 * ## 两个数分别是
 *
 * - **间隔**：`withFrameNanos` 相邻两次回调的时间差。它包含"等引擎 / 渲染"的时间，
 *   代表**平台交付给应用的帧率**。
 * - **帧体**：我们在回调里实际执行的纳秒数。它大 = 我们的逻辑占住了主线程；
 *   它小、间隔大 = 在等引擎或渲染（两者修法完全不同，依据见 `FRAME:` 注释）。
 *
 * ## 线程模型
 *
 * 只由帧循环线程 [record]，调试线程 [snapshot] / [reset]。用 `synchronized`
 * 保护两个 float 数组：一次写入是两次数组赋值，锁开销远小于一帧的预算。
 *
 * ## 为什么容量是 240
 *
 * 240 帧在 60 fps 下约 4 秒、在模拟器的 1 Hz 省电帧率下约 4 分钟（KB C31），
 * 两种极端场景都够用；数组只有 240 × 2 × 4 B ≈ 1.9 KB，常驻没有意义问题。
 */
object FrameBudgetMeter {

    /** 环形缓冲容量（帧）。 */
    private const val CAPACITY = 240

    /** 每帧的间隔（毫秒）；`0` 表示"首帧 / 不可用"，统计时跳过。 */
    private val intervalMillis = FloatArray(CAPACITY)

    /** 每帧的帧体耗时（毫秒）。 */
    private val bodyMillis = FloatArray(CAPACITY)

    // Longer window for rare stalls. Keep the scheduler's 240-frame window unchanged.
    private val tailIntervals = LongArray(4096)
    private var tailCount = 0
    private var tailIndex = 0

    /** 已经写过的有效样本数（上限 [CAPACITY]）。 */
    private var sampleCount = 0

    /** 下一个写入位置。 */
    private var writeIndex = 0

    /**
     * 记一帧。
     *
     * @param intervalNanos 与上一帧的间隔（纳秒）；首帧传 `0`
     * @param bodyNanos 本帧我们在回调里执行的纳秒数
     */
    @Synchronized
    fun record(intervalNanos: Long, bodyNanos: Long) {
        intervalMillis[writeIndex] = if (intervalNanos > 0L) intervalNanos / 1_000_000f else 0f
        if (intervalNanos > 0L) {
            tailIntervals[tailIndex] = intervalNanos
            tailIndex = (tailIndex + 1) % tailIntervals.size
            if (tailCount < tailIntervals.size) tailCount++
        }
        bodyMillis[writeIndex] = bodyNanos / 1_000_000f
        writeIndex = (writeIndex + 1) % CAPACITY
        if (sampleCount < CAPACITY) sampleCount++
    }

    /**
     * 取一份汇总。没有样本时返回 `null`（帧循环还没跑起来，读 0 会被误当真实帧率）。
     *
     * @return 汇总值；单位毫秒与 fps
     */
    @Synchronized
    fun snapshot(): FrameStats? {
        if (sampleCount == 0) return null
        val intervals = FloatArray(sampleCount)
        val bodies = FloatArray(sampleCount)
        var intervalCount = 0
        for (i in 0 until sampleCount) {
            bodies[i] = bodyMillis[i]
            val interval = intervalMillis[i]
            // 首帧（或异常帧）没有间隔，只参与帧体统计
            if (interval > 0f) intervals[intervalCount++] = interval
        }
        val sortedIntervals = intervals.copyOf(intervalCount).also { Arrays.sort(it) }
        val sortedBodies = bodies.copyOf(sampleCount).also { Arrays.sort(it) }
        val averageIntervalMs = if (intervalCount == 0) 0f else intervals.sum() / intervalCount
        return FrameStats(
            sampleCount = sampleCount,
            averageIntervalMs = averageIntervalMs,
            p95IntervalMs = percentileOf(sortedIntervals, 0.95f),
            maxIntervalMs = sortedIntervals.lastOrNull() ?: 0f,
            averageBodyMs = bodies.sum() / sampleCount,
            maxBodyMs = sortedBodies.lastOrNull() ?: 0f,
            framesPerSecond = if (averageIntervalMs > 0f) 1_000f / averageIntervalMs else 0f,
        )
    }

    /** 清空样本（`res reset` 用：重新开始统计，不让上一段的大值污染结论）。 */
    @Synchronized
    fun reset() {
        sampleCount = 0
        writeIndex = 0
        tailCount = 0
        tailIndex = 0
    }

    /** Diagnostic sampler thread only. Copy under lock and sort after releasing it. */
    internal fun tailReport(): String {
        val values = synchronized(this) { tailIntervals.copyOf(tailCount) }
        values.sort()
        fun low(divisor: Int) = lowFps(values, divisor)?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A"
        return "回调间隔 样本=${values.size} 1%Low=${low(100)} 0.1%Low=${low(1000)} " +
            "超50ms=${values.count { it > 50_000_000L }} 超100ms=${values.count { it > 100_000_000L }}"
    }

    /** 升序数组的百分位（最近秩法，足够回答"有没有超过阈值"）。 */
    private fun percentileOf(
        sortedAscending: FloatArray,
        fraction: Float,
    ): Float {
        if (sortedAscending.isEmpty()) return 0f
        val rank = Math.ceil((fraction * sortedAscending.size).toDouble()).toInt().coerceIn(1, sortedAscending.size)
        return sortedAscending[rank - 1]
    }

    /**
     * 帧统计读数。
     *
     * @param sampleCount 参与统计的帧数
     * @param averageIntervalMs 平均间隔（毫秒）
     * @param p95IntervalMs 间隔的 95 百分位（毫秒）：偶发卡顿看这个，不看平均值
     * @param maxIntervalMs 最长间隔（毫秒）
     * @param averageBodyMs 平均帧体（毫秒）
     * @param maxBodyMs 最长帧体（毫秒）
     * @param framesPerSecond 由平均间隔折算的帧率（帧/秒）
     */
    data class FrameStats(
        val sampleCount: Int,
        val averageIntervalMs: Float,
        val p95IntervalMs: Float,
        val maxIntervalMs: Float,
        val averageBodyMs: Float,
        val maxBodyMs: Float,
        val framesPerSecond: Float,
    ) {
        /** 一行可读读数（日志与 `res` 指令共用，避免两处格式漂移）。 */
        fun describe(): String =
            if (sampleCount == 0) {
                "帧统计=无样本"
            } else {
                String.format(
                    Locale.US,
                    "帧 样本=%d 间隔均=%.1fms p95=%.1f 最大=%.1f 帧体均=%.1fms 最大=%.1f → %.1ffps",
                    sampleCount,
                    averageIntervalMs,
                    p95IntervalMs,
                    maxIntervalMs,
                    averageBodyMs,
                    maxBodyMs,
                    framesPerSecond,
                )
            }
    }
}
