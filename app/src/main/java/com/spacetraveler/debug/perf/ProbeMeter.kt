package com.spacetraveler.debug.perf

import java.util.Arrays
import java.util.Locale

/**
 * **帧外任务与独立帧循环**的耗时统计（2026-12-10，真机逐模块性能采集）。
 *
 * ## 它补的是 [SectionMeter] 管不到的那一半
 *
 * `SectionMeter` 只统计**主舞台帧循环**里的 `perfTrace` 切片。但本项目的成本有三大块
 * 根本不在那条循环里：
 *
 * | 成本 | 跑在哪 | 主舞台切片能看到吗 |
 * | --- | --- | --- |
 * | 天体背景音乐生成（30 s 素材） | `star-music-render` 工作线程 | ❌ 一次 2–4 s |
 * | 背景音乐 PCM 拉取 | 平台音频线程（`onMoreData`） | ❌ 每 10–20 ms 一次 |
 * | 天体唱片机音轨装载 / 起播 | 音轨解包后的协程 / 平台音频 | ❌ 平台解码 |
 * | 3D 视频位置回灌 | 沉浸页 / 窗口页自己的 `withFrameNanos` | ❌ 另一条帧循环 |
 * | 地表世界的 terrain / sky / HUD | `SurfaceStage` 自己的 `withFrameNanos` | ❌ 另一条帧循环 |
 * | Gecko 网页排版 / 合成 | 平台浏览器子进程 | ❌ 不在本进程 |
 *
 * 把这些数硬塞进 `SectionMeter` 会让分母（主舞台帧数）失去意义：一次 3 s 的 BGM 生成
 * 平均到 300 帧上变成 10 ms/帧，看起来像"每帧都这么贵"。所以这里用**任务口径**：
 * 每次调用记一次（次数 / 合计 / 均值 / 最大 / 最近），另给独立帧循环记
 * **间隔 / 帧体**（帧率与"我们占了多少"）。
 *
 * ## 线程模型
 *
 * 写方 = 任意线程（音频线程、渲染线程、各 Stage 主线程）；读方 = 调试指令线程。
 * 所有写入口都先读一次 `@Volatile enabled`，再进 `synchronized`，所以关掉时只剩一次
 * 布尔判断。音频回调里**不做分配**（只传已算好的纳秒数），避免在实时线程上制造垃圾。
 *
 * ## 与 [FrameBudgetMeter] 的分工
 *
 * `FrameBudgetMeter` 只服务主舞台（`res` 指令的读数）；这里按 **循环名** 分开记
 * （`loop:surface` / `loop:media`），互不覆盖。主舞台仍以 `FrameBudgetMeter` 为准，
 * 不再重复记一份。
 *
 * ## 容量
 *
 * 任务只存累加值（每个任务 5 个字段），循环各存 240 个样本（约 1.9 KB × 2）。
 * 任务种类是人工登记的字符串常量，数量级在 10 条以内，不存在无界增长。
 */
object ProbeMeter {

    /**
     * 是否在记录。由 `perf on` / `perf off` 置位（与 [SectionMeter.enabled] 同一条开关）。
     *
     * 默认 false：产品路径不该有一条常驻的统计路径；关掉时 [measure] 只做一次布尔判断。
     */
    @Volatile
    var enabled: Boolean = false

    /** 一个命名任务的累计读数（毫秒）。 */
    private class TaskSeries {
        var count: Int = 0
        var totalMs: Double = 0.0
        var maxMs: Float = 0f
        var lastMs: Float = 0f
    }

    /** 一条独立帧循环的环形缓冲（间隔 / 帧体）。 */
    private class LoopSeries {
        val intervalsMs = FloatArray(LOOP_CAPACITY_FRAMES)
        val bodiesMs = FloatArray(LOOP_CAPACITY_FRAMES)
        var written: Int = 0
        var writeIndex: Int = 0
    }

    /** 按首次出现顺序登记：报告里的次序与代码执行顺序一致，便于对照。 */
    private val tasks = LinkedHashMap<String, TaskSeries>()
    private val loops = LinkedHashMap<String, LoopSeries>()

    /**
     * 测一段同步代码（含返回值）。
     *
     * 用在**不在主舞台帧循环**里的代码上：工作线程的整段生成、音轨装载、一次建网格。
     * 不要拿它包每帧都跑的小函数（那属于 `perfTrace` 切片）。
     *
     * @param name 任务名（小写点分，例如 `audio.bgmRender` / `video.attach`）
     * @param block 要测的代码
     * @return `block` 的返回值
     */
    inline fun <T> measure(name: String, block: () -> T): T {
        if (!enabled) return block()
        val startNanos = System.nanoTime()
        return try {
            block()
        } finally {
            record(name, System.nanoTime() - startNanos)
        }
    }

    /**
     * 记一次任务耗时（纳秒）。
     *
     * **可在任意线程调用**（音频回调用它）；关掉时第一行就返回，不做分配。
     *
     * @param name 任务名
     * @param nanos 本次耗时（纳秒）；负数视为无效并丢弃
     */
    @Synchronized
    fun record(name: String, nanos: Long) {
        if (!enabled || nanos < 0L) return
        val millis = nanos / 1_000_000f
        val series = tasks.getOrPut(name) { TaskSeries() }
        series.count++
        series.totalMs += millis.toDouble()
        if (millis > series.maxMs) series.maxMs = millis
        series.lastMs = millis
    }

    /**
     * 记一条独立帧循环的一帧。
     *
     * @param name 循环名（`loop:surface` / `loop:media`）
     * @param intervalNanos 与上一帧的间隔（纳秒）；首帧传 0（只参与帧体统计）
     * @param bodyNanos 本帧我们在回调里执行的纳秒数
     */
    @Synchronized
    fun recordLoop(name: String, intervalNanos: Long, bodyNanos: Long) {
        if (!enabled) return
        val series = loops.getOrPut(name) { LoopSeries() }
        val intervalMs = if (intervalNanos > 0L) intervalNanos / 1_000_000f else 0f
        series.intervalsMs[series.writeIndex] = intervalMs
        series.bodiesMs[series.writeIndex] = bodyNanos / 1_000_000f
        series.writeIndex = (series.writeIndex + 1) % LOOP_CAPACITY_FRAMES
        if (series.written < LOOP_CAPACITY_FRAMES) series.written++
    }

    /**
     * 取一份汇总；没有任何样本时返回 `null`（还在等对应功能跑起来）。
     *
     * 任务按总耗时降序排列 —— 报告第一行就是最贵的那件事。
     */
    @Synchronized
    fun snapshot(): Snapshot? {
        if (tasks.isEmpty() && loops.isEmpty()) return null
        val taskStats = tasks.map { (name, series) ->
            TaskStat(
                name = name,
                count = series.count,
                totalMs = series.totalMs.toFloat(),
                meanMs = if (series.count > 0) (series.totalMs / series.count).toFloat() else 0f,
                maxMs = series.maxMs,
                lastMs = series.lastMs,
            )
        }.sortedByDescending { it.totalMs }
        val loopStats = loops.map { (name, series) -> loopStatOf(name, series) }
        return Snapshot(tasks = taskStats, loops = loopStats)
    }

    /** 清空全部样本（`perf reset` / 换测试用例前）。 */
    @Synchronized
    fun reset() {
        tasks.clear()
        loops.clear()
    }

    /** 把一条环形缓冲折成读数（间隔跳过 0，帧体全收）。 */
    private fun loopStatOf(name: String, series: LoopSeries): LoopStat {
        var intervalCount = 0
        var intervalSum = 0f
        var bodySum = 0f
        val intervals = FloatArray(series.written)
        val bodies = FloatArray(series.written)
        for (index in 0 until series.written) {
            val interval = series.intervalsMs[index]
            val body = series.bodiesMs[index]
            bodies[index] = body
            bodySum += body
            if (interval > 0f) intervals[intervalCount++] = interval
        }
        val sortedIntervals = intervals.copyOf(intervalCount).also { Arrays.sort(it) }
        val sortedBodies = bodies.copyOf(series.written).also { Arrays.sort(it) }
        val averageIntervalMs = if (intervalCount > 0) intervals.copyOf(intervalCount).sum() / intervalCount else 0f
        val averageBodyMs = if (series.written > 0) bodySum / series.written else 0f
        return LoopStat(
            name = name,
            frames = series.written,
            averageIntervalMs = averageIntervalMs,
            p95IntervalMs = percentileOf(sortedIntervals, 0.95f),
            averageBodyMs = averageBodyMs,
            maxBodyMs = sortedBodies.lastOrNull() ?: 0f,
            framesPerSecond = if (averageIntervalMs > 0f) 1_000f / averageIntervalMs else 0f,
        )
    }

    /** 升序数组的百分位（最近秩法；与 [FrameBudgetMeter] / [SectionMeter] 同一口径）。 */
    private fun percentileOf(sortedAscending: FloatArray, fraction: Float): Float {
        if (sortedAscending.isEmpty()) return 0f
        val rank = Math.ceil((fraction * sortedAscending.size).toDouble()).toInt()
            .coerceIn(1, sortedAscending.size)
        return sortedAscending[rank - 1]
    }

    /**
     * 一个命名任务的读数（毫秒）。
     *
     * @param name 任务名
     * @param count 被调用次数
     * @param totalMs 累计耗时
     * @param meanMs 单次均值
     * @param maxMs 单次最大值（卡顿看这个）
     * @param lastMs 最近一次（"刚才那一下"）
     */
    data class TaskStat(
        val name: String,
        val count: Int,
        val totalMs: Float,
        val meanMs: Float,
        val maxMs: Float,
        val lastMs: Float,
    ) {
        /** 表格一行；`PerfReport` 排版用。 */
        fun describe(): String = String.format(
            Locale.US,
            "%-20s 次数=%5d 合计=%9.2fms 均=%8.2f 最大=%8.2f 最近=%8.2f",
            name,
            count,
            totalMs,
            meanMs,
            maxMs,
            lastMs,
        )
    }

    /**
     * 一条独立帧循环的读数。
     *
     * @param name 循环名（`loop:surface` / `loop:media`）
     * @param frames 环形缓冲里当前的样本数（上限 240）
     * @param averageIntervalMs 平均间隔
     * @param p95IntervalMs 间隔的 95 百分位（偶发卡顿）
     * @param averageBodyMs 平均帧体（我们在回调里执行的时间）
     * @param maxBodyMs 最长帧体
     * @param framesPerSecond 由平均间隔折算的帧率
     */
    data class LoopStat(
        val name: String,
        val frames: Int,
        val averageIntervalMs: Float,
        val p95IntervalMs: Float,
        val averageBodyMs: Float,
        val maxBodyMs: Float,
        val framesPerSecond: Float,
    ) {
        /** "引擎 / 渲染等待"的估计 = 间隔 − 帧体（含 present、合成与等音频）。 */
        val engineWaitMs: Float get() = (averageIntervalMs - averageBodyMs).coerceAtLeast(0f)

        /** 表格一行；`PerfReport` 排版用。 */
        fun describe(): String = String.format(
            Locale.US,
            "%-14s 帧=%4d 间隔均=%7.2fms p95=%7.2f 帧体均=%7.2f 最大=%7.2f 非我方=%7.2f → %5.1ffps",
            name,
            frames,
            averageIntervalMs,
            p95IntervalMs,
            averageBodyMs,
            maxBodyMs,
            engineWaitMs,
            framesPerSecond,
        )
    }

    /**
     * 一份汇总。
     *
     * @param tasks 命名任务（按总耗时降序）
     * @param loops 独立帧循环（按登记顺序）
     */
    data class Snapshot(
        val tasks: List<TaskStat>,
        val loops: List<LoopStat>,
    )
}

/** 独立帧循环的环形缓冲容量：240 帧在 90 Hz 下约 2.7 s，够看一次停顿时的情况。 */
private const val LOOP_CAPACITY_FRAMES = 240
