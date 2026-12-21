package com.spacetraveler.universe

import com.spacetraveler.warp.LegLoadStage

/**
 * 按**装载阶段**自适应的耗时估计器（纯 Kotlin，可 JVM 测）。
 *
 * ## 为什么必须实测自适应（负责人 2026-11-26 拍板）
 *
 * 排期的第一优先级是"预加载实际时间"，而它随机器、天体规模、bundle 冷热差一个量级
 * （模拟器上行星系生成 0.2–15 s，天图烘焙 0.5–9 s）。写死一个常量（旧实现是 30 s）
 * 只有两种结果：估计偏大 ⇒ 每次都在装载阶段白等；估计偏小 ⇒ 装载拖进到站门。
 * 所以估计值只能来自**本机实测**。
 *
 * ## 算法
 *
 * 每个阶段维护最近 [WINDOW] 次实测耗时：
 *
 * | 样本数 | 估计 |
 * | --- | --- |
 * | 0 | 先验（本机还没飞过） |
 * | 1 | `(先验 + 实测) ÷ 2`（单次抖动只拿走一半） |
 * | ≥ 2 | 窗口内实测的**均值**（实测主导） |
 *
 * 第一条航段用先验起步；飞完两次就完全由实测决定，单次异常卡顿也不会把排期带飞。
 * 样本超过窗口就丢最旧的 —— 换天体规模 / 系统负载变了能跟上，不被历史拖住。
 *
 * ## 线程
 *
 * 只在组合根（渲染线程）读写：`beginLoad` 与 `recordLoaded` 同一线程，
 * 所以不加锁。若将来后台线程要写，必须先改成 `@Volatile` + 快照读。
 *
 * @param priors 各阶段的先验耗时（秒）；缺省用 [DEFAULT_PRIOR_SECONDS]
 * @param window 滑动窗口长度（样本数）
 */
class LoadTimeEstimator(
    private val priors: Map<LegLoadStage, Double> = emptyMap(),
    private val window: Int = WINDOW,
) {
    init {
        require(window >= 1) { "窗口长度必须 ≥ 1，收到 $window" }
    }

    /** 每个阶段的实测样本（最旧的在前）。 */
    private val samples: MutableMap<LegLoadStage, ArrayDeque<Double>> = mutableMapOf()

    /** 打开中的装载计时（阶段 → 起始毫秒）；同一阶段重复 begin 会覆盖旧起点。 */
    private val openedAtMillis: MutableMap<LegLoadStage, Long> = mutableMapOf()

    /**
     * 本阶段当前的耗时估计（秒）。
     *
     * @param stage 装载阶段
     * @return 估计秒数；从无样本时返回先验值
     */
    fun estimateSecondsOf(stage: LegLoadStage): Double {
        val prior = priors[stage] ?: DEFAULT_PRIOR_SECONDS
        val history = samples[stage] ?: return clamp(prior)
        return when (history.size) {
            0 -> clamp(prior)
            // 只有一次实测：先验与它各占一半，避免单次抖动直接决定排期
            1 -> clamp((prior + history.first()) / 2.0)
            else -> clamp(history.sum() / history.size)
        }
    }

    /** 该阶段已经有多少次实测（探针 / 日志用）。 */
    fun sampleCountOf(stage: LegLoadStage): Int = samples[stage]?.size ?: 0

    /**
     * 记下"开始装载"的时刻。
     *
     * @param stage 装载阶段
     * @param nowMillis 当前毫秒（同一时钟来源即可，只要与 [recordLoaded] 一致）
     */
    fun beginLoad(stage: LegLoadStage, nowMillis: Long) {
        openedAtMillis[stage] = nowMillis
    }

    /**
     * 记下"装载完成"，并用实测耗时更新样本。
     *
     * 没有对应的 [beginLoad]（例如冷启时装载早已完成）时静默忽略 ——
     * 不能拿"0 ms"当样本，那会把估计值一路压到下限。
     *
     * @param stage 装载阶段
     * @param nowMillis 当前毫秒（与 [beginLoad] 同一来源）
     * @return 本次实测秒数；没有打开的计时返回 `null`
     */
    fun recordLoaded(stage: LegLoadStage, nowMillis: Long): Double? {
        val startedAt = openedAtMillis.remove(stage) ?: return null
        val elapsedSeconds = (nowMillis - startedAt).coerceAtLeast(0L) / 1_000.0
        val history = samples.getOrPut(stage) { ArrayDeque() }
        history.addLast(elapsedSeconds)
        while (history.size > window) history.removeFirst()
        return elapsedSeconds
    }

    /** 清空所有样本（换存档 / 换设备调试时用）。 */
    fun reset() {
        samples.clear()
        openedAtMillis.clear()
    }

    /** 一行读数（探针与日志用）。 */
    fun describe(): String =
        LegLoadStage.entries.joinToString(" ") { stage ->
            "${stage.titleZh}=${"%.1f".format(java.util.Locale.US, estimateSecondsOf(stage))}s" +
                "(${sampleCountOf(stage)})"
        }

    /** 估计值的合法范围：装载不可能瞬间完成，也不会值得等一分钟以上。 */
    private fun clamp(seconds: Double): Double =
        seconds.coerceIn(MIN_ESTIMATE_SECONDS, MAX_ESTIMATE_SECONDS)

    companion object {
        /** 滑动窗口长度：5 次足够收敛，又不会被很久以前的慢机器拖住。 */
        const val WINDOW: Int = 5

        /**
         * 没有给先验时的默认估计（秒）。
         *
         * 8 s 是当前实测的中位量级（行星系生成 0.2–15 s、天图 0.5–9 s 的中间值），
         * 并且与旧常量 `ARRIVAL_PRELOAD_LEAD_SECONDS = 30` 相比更贴近真实；
         * 第一次飞完就被实测替换。
         */
        const val DEFAULT_PRIOR_SECONDS: Double = 8.0

        /** 估计下限（秒）：低于它就不值得为装载单独排一段。 */
        const val MIN_ESTIMATE_SECONDS: Double = 0.2

        /** 估计上限（秒）：超过它就放行到站（与 `ArrivalPreloadTimeout` 的 15 s 上限同量级）。 */
        const val MAX_ESTIMATE_SECONDS: Double = 45.0
    }
}
