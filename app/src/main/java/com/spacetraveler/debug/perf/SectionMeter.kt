package com.spacetraveler.debug.perf

import java.util.Arrays
import java.util.Locale

/**
 * **逐组件**每帧耗时的常驻统计器（`perf on` / `perf report`）。
 *
 * ## 它和已有的两套读数分别是什么关系
 *
 * | 读数 | 采集 | 回答什么问题 |
 * | --- | --- | --- |
 * | `FRAME:` 日志 | 只在慢帧打一行，取本帧最贵的几段 | 刚才那一下卡在谁身上 |
 * | [FrameBudgetMeter] + `res` | 每帧记 **间隔 / 帧体** 两个数 | 现在多少帧、在等引擎还是我们慢 |
 * | **本对象** | 每帧记 **每个 `perfTrace` 切片**一个数 | 每个组件每帧到底吃掉多少 ms、占帧体多少 |
 *
 * 前两者都回答不了"背景天空球每帧要几毫秒"：慢帧日志只给"最贵的几段"，而正常帧
 * 一条都不打。这里把**每一帧的每一段**都累加进环形缓冲，随时取一份汇总。
 *
 * ## 口径（三个数不能混用，混用就会得出错误结论）
 *
 * - **均摊/帧**（`perFrameMs`）= 该切片的累计耗时 ÷ **样本总帧数**。
 *   它才是"这个组件每帧成本"。一个组件不是每帧都跑（例如星尘只在脏窗那一帧重烘），
 *   用它除"出现过的帧数"会把偶发的重活放大成"每帧都这么贵"。
 * - **出现时均值**（`meanWhenSeenMs`）= 累计耗时 ÷ **它出现过的帧数**。
 *   回答"它干活的那一帧有几毫秒"，用来判断单次峰值。
 * - **p95 / 最大**（`p95WhenSeenMs` / `maxMs`）：偶发卡顿只看最大，不看平均。
 *
 * ## 线程模型与开销
 *
 * 写方 = 帧循环线程（每帧末尾一次 [recordFrame]）；读方 = 调试指令线程（[snapshot]）。
 * 记录是"每段一次数组写入 + 两次加法"，60 段规模约 2–3 µs/帧，
 * 远小于一帧预算；关掉（[enabled] = false）时 [recordFrame] 第一行就返回。
 *
 * 容量 [CAPACITY_FRAMES] = 300 帧：60 Hz 下 5 秒，模拟器 1 Hz 省电档下 5 分钟，
 * 两种极端都够拍一段稳态。内存 ≈ 段数 × 300 × 4 B（66 段约 79 KB），只在第一次
 * 记录某段时才分配（`Series` 懒建）—— 没开的组件不占内存。
 */
object SectionMeter {

    /** 环形缓冲容量（帧）。见类注释里"为什么是 300"。 */
    const val CAPACITY_FRAMES = 300

    /**
     * 是否在记录。由 `perf on` / `perf off` 置位。
     *
     * 默认 **false**：产品构建里不该有一条每帧都会跑的统计路径（虽然它很便宜，
     * 但它会把"每一段有多贵"这件事只算在调试者头上，产品不需要）。
     */
    @Volatile
    var enabled: Boolean = false
        set(value) {
            field = value
            // 帧外任务与独立帧循环跟同一条开关走：`perf on` / `perf off` 一次管两边，
            // 否则会出现"切片开着、BGM 生成没记"的半开状态（采集时很难发现）。
            ProbeMeter.enabled = value
            PerfLiveReporter.resetSchedule()
        }

    private class Series {
        /** 最近若干次**出现**的耗时（毫秒）。 */
        val samples = FloatArray(CAPACITY_FRAMES)

        /** 已写入的样本数（上限 [CAPACITY_FRAMES]）。 */
        var written = 0

        /** 下一个写入位置。 */
        var writeIndex = 0

        /** 累计耗时（毫秒）：用于算均摊/帧与出现时均值。 */
        var sumMs = 0f

        /** 它出现过的帧数（不等于样本总帧数）。 */
        var framesSeen = 0
    }

    /** 按首次出现顺序登记，报告里的次序与代码执行顺序一致。 */
    private val seriesByName = LinkedHashMap<String, Series>()

    /** 已经记录过的**总帧数**（含该组件没跑的那些帧）。 */
    private var framesRecorded = 0

    /**
     * 记一帧：把 [com.spacetraveler.platform.FrameSectionRecorder] 里本帧的切片耗时
     * 追加进各自的环形缓冲。
     *
     * **必须每帧调用一次**（在帧末、`FrameSectionRecorder` 还没被下一帧 `reset()` 之前）。
     * 漏调不会报错，只会把分母（[framesRecorded]）算少，让"均摊/帧"偏大。
     */
    @Synchronized
    fun recordFrame() {
        if (!enabled) return
        framesRecorded++
        com.spacetraveler.platform.FrameSectionRecorder.forEachSection { name, nanos ->
            val series = seriesByName.getOrPut(name) { Series() }
            val millis = nanos / 1_000_000f
            series.samples[series.writeIndex] = millis
            series.writeIndex = (series.writeIndex + 1) % CAPACITY_FRAMES
            if (series.written < CAPACITY_FRAMES) series.written++
            series.sumMs += millis
            series.framesSeen++
        }
    }

    /**
     * 取一份汇总；没有样本时返回 `null`（还在等帧循环）。
     *
     * 条目按**均摊/帧**降序排列 —— 报告的第一行就是最贵的组件，不需要人再排序。
     */
    @Synchronized
    fun snapshot(): Snapshot? {
        if (framesRecorded == 0 || seriesByName.isEmpty()) return null
        val totalFrames = framesRecorded
        val stats = ArrayList<SectionStat>(seriesByName.size)
        for ((name, series) in seriesByName) {
            val sorted = series.samples.copyOf(series.written).also { Arrays.sort(it) }
            stats +=
                SectionStat(
                    name = name,
                    framesSeen = series.framesSeen,
                    framesTotal = totalFrames,
                    perFrameMs = series.sumMs / totalFrames,
                    meanWhenSeenMs = series.sumMs / series.framesSeen.coerceAtLeast(1),
                    p95WhenSeenMs = percentileOf(sorted, 0.95f),
                    maxMs = if (sorted.isEmpty()) 0f else sorted[sorted.size - 1],
                )
        }
        stats.sortByDescending { it.perFrameMs }
        return Snapshot(
            frames = totalFrames,
            sections = stats,
            totalPerFrameMs = stats.sumOf { it.perFrameMs.toDouble() }.toFloat(),
        )
    }

    /** 清空全部样本（`perf reset`：换一个机位 / 换一组模块开关后重新开始统计）。 */
    @Synchronized
    fun reset() {
        seriesByName.clear()
        framesRecorded = 0
        // 帧外任务（BGM 生成 / 地表 Stage / 视频页）也一起清：它们与切片服务于同一次用例，
        // 只清一半会让 `perf report` 的后半段还带着上一轮的累计值。
        ProbeMeter.reset()
        PerfLiveReporter.resetSchedule()
    }

    /** 升序数组的百分位（最近秩法；与 [FrameBudgetMeter] 同一口径，避免两处读数不可比）。 */
    private fun percentileOf(
        sortedAscending: FloatArray,
        fraction: Float,
    ): Float {
        if (sortedAscending.isEmpty()) return 0f
        val rank = Math.ceil((fraction * sortedAscending.size).toDouble()).toInt()
            .coerceIn(1, sortedAscending.size)
        return sortedAscending[rank - 1]
    }

    /**
     * 一个切片的统计读数。
     *
     * @param name `perfTrace` 的切片名（`ST/…`）
     * @param framesSeen 它出现过的帧数
     * @param framesTotal 样本总帧数（分母）
     * @param perFrameMs 累计 ÷ 总帧数：**这个组件每帧的成本**
     * @param meanWhenSeenMs 累计 ÷ 出现帧数：它干活那一帧的成本
     * @param p95WhenSeenMs 出现帧耗时的 95 百分位
     * @param maxMs 单次最大值
     */
    data class SectionStat(
        val name: String,
        val framesSeen: Int,
        val framesTotal: Int,
        val perFrameMs: Float,
        val meanWhenSeenMs: Float,
        val p95WhenSeenMs: Float,
        val maxMs: Float,
    ) {
        /** 该组件在样本期内**出现率**（0–1）：低于 1 说明它是偶发任务，不是每帧成本。 */
        val appearanceRatio: Float
            get() = if (framesTotal <= 0) 0f else framesSeen.toFloat() / framesTotal

        /** 表格一行：名字 + 三个口径的数；由 `PerfReport` 排版调用。 */
        fun describe(): String = String.format(
            Locale.US,
            "%-26s 均摊/帧=%7.3fms 出现=%4d/%4d帧 出现时=%7.3fms p95=%7.3f 最大=%7.3f",
            name.removePrefix("ST/"),
            perFrameMs,
            framesSeen,
            framesTotal,
            meanWhenSeenMs,
            p95WhenSeenMs,
            maxMs,
        )
    }

    /**
     * 一份汇总。
     *
     * @param frames 样本总帧数
     * @param sections 逐切片读数（按均摊/帧降序）
     * @param totalPerFrameMs 所有切片均摊/帧之和：它 ≤ 帧体，差额是帧循环自身的开销
     */
    data class Snapshot(
        val frames: Int,
        val sections: List<SectionStat>,
        val totalPerFrameMs: Float,
    )
}
