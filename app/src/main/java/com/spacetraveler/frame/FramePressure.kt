package com.spacetraveler.frame

import java.util.Locale

/**
 * 一帧的**压力档**：由「实测帧间隔 / 帧预算」的比值分出来。
 *
 * ## 为什么按帧间隔分档，而不是按帧体（我们的 CPU 时间）
 *
 * 2026-12-07 实测（`docs/perf/2026-12-07-frame-budget-and-ablation.md`）：
 * 主线程帧体只有 6.8–16 ms，帧间隔却有 17.1–25.4 ms —— 差的那 10–15 ms 在
 * 等 present / 合成 / Gecko Surface 交接，**不在我们的代码里**。
 *
 * 玩家感受到的卡顿就是帧间隔。所以压力必须按帧间隔判：按帧体判会得出
 * 「我们很快、不用降级」的结论，然后继续掉帧。帧体只用来做归因读数。
 *
 * ## 为什么四档而不是连续值
 *
 * 降级动作都是**离散**的（少跑一段 / 少传一次网格 / 换一层贴图），中间值没有对应动作。
 * 四档正好对应「不动 / 稍微收 / 明显收 / 只保底」四组动作，且每档都能在日志里
 * 用一个词说清。
 */
enum class FramePressureLevel {
    /** 宽松：帧间隔明显低于预算。可以提前做重活（建件 / 烘焙）。 */
    RELAXED,

    /** 正常：贴着预算跑。只做零感知的省法，不降观感。 */
    NORMAL,

    /** 吃紧：帧间隔超出预算三成以上。开始按节拍抽帧，不让重活开新工。 */
    TIGHT,

    /** 临界：已经掉到半帧率。只保底（关键状态与可见内容），其余全部让路。 */
    CRITICAL,
    ;

    /** 是否至少达到这一档（`level.atLeast(TIGHT)`）。 */
    fun atLeast(other: FramePressureLevel): Boolean = ordinal >= other.ordinal
}

/**
 * 压力判定的参数表。
 *
 * @property defaultBudgetMs 帧预算（毫秒）。60 Hz 的一帧 = 16.7 ms。
 *   真机若是 72 / 90 Hz，[FramePressureTracker] 会用「实测最小间隔」把它压低
 *   （见 [FramePressureTracker] 的 `floorMs`），不需要为每台设备手工配。
 * @property minBudgetMs 帧预算下限（毫秒）。8.3 = 120 Hz，比任何 PICO 设备都高，
 *   只用于防止「实测最小间隔」被一次异常短帧拉崩。
 * @property relaxedRatio 判为 [FramePressureLevel.RELAXED] 的比值上限（间隔 / 预算）。
 *   1.10 ⇒ 16.7 × 1.10 = 18.4 ms。
 * @property normalRatio 判为 [FramePressureLevel.NORMAL] 的比值上限。
 *   1.35 ⇒ 22.5 ms（48 fps）。
 * @property tightRatio 判为 [FramePressureLevel.TIGHT] 的比值上限。
 *   1.70 ⇒ 28.4 ms（35 fps）。超过就是 [FramePressureLevel.CRITICAL]。
 * @property intervalAlpha 帧间隔的指数平滑系数。0.15 ≈ 6–7 帧的等效窗口：
 *   模拟器帧率抖动大（17 / 25 / 33 ms 三档跳），不平滑会每帧换档。
 * @property bodyAlpha 帧体的平滑系数。取 0.10（比间隔更慢）：帧体只做归因读数，
 *   不需要跟着单帧抖动；若以后要用它做判定再调大。
 * @property floorGrowPerSecondMs 实测最小间隔的**缓慢回升速率**（毫秒 / 秒）。
 *   0.25 ⇒ 4 s 才回升 1 ms。回升快会让「一直掉帧」被当成「预算本来就低」，
 *   于是永远不降级 —— 这是本设计最容易出错的地方，宁可回升慢。
 * @property riseImmediately 升档（压力变大）是否立刻生效。`true`：掉帧必须马上降级。
 * @property fallDwellSeconds 降档（压力变小）前的持续时间（秒）。
 *   0.4 ⇒ 约 24 帧。降档要慢：降级动作本身有代价（重建 / 换层 / 跳帧），
 *   在阈值上反复切换比一直降级更难看。
 */
data class FramePressureConfig(
    val defaultBudgetMs: Float = DEFAULT_BUDGET_MS,
    val minBudgetMs: Float = MIN_BUDGET_MS,
    val relaxedRatio: Float = 1.10f,
    val normalRatio: Float = 1.35f,
    val tightRatio: Float = 1.70f,
    val intervalAlpha: Float = 0.15f,
    val bodyAlpha: Float = 0.10f,
    val floorGrowPerSecondMs: Float = 0.25f,
    val riseImmediately: Boolean = true,
    val fallDwellSeconds: Double = 0.4,
)

/**
 * 一次压力判定的结果（不可变读数，供调度器与调试指令共用）。
 *
 * @param level 本帧压力档
 * @param budgetMs 本帧采用的帧预算（毫秒）：已按实测最小间隔压低
 * @param intervalEmaMs 帧间隔的平滑值（毫秒）
 * @param bodyEmaMs 帧体的平滑值（毫秒）
 * @param ratio 帧间隔 / 帧预算
 * @param rawLevel 本帧**未经迟滞**判出的档位。与 [level] 不同 = 迟滞正在生效
 *   （升档立刻、降档要连续 0.4 s）；两者长期不同就是「卡在高压档」的信号
 * @param sampleCount 已累计的有效帧数（0 = 还没采到，[level] 只是初值）
 */
data class FramePressureReading(
    val level: FramePressureLevel,
    val budgetMs: Float,
    val intervalEmaMs: Float,
    val bodyEmaMs: Float,
    val ratio: Float,
    val sampleCount: Int,
    val rawLevel: FramePressureLevel = level,
) {
    /** 一行读数（`perf degrade` 与日志共用，避免两处格式漂移）。 */
    fun describe(): String =
        if (sampleCount == 0) {
            String.format(
                Locale.US,
                "压力=%s(未采样) 预算=%.1fms",
                level.name,
                budgetMs,
            )
        } else {
            String.format(
                Locale.US,
                "压力=%s 原始=%s 间隔=%.1fms 帧体=%.1fms 预算=%.1fms 比=%.2f 样本=%d",
                level.name,
                rawLevel.name,
                intervalEmaMs,
                bodyEmaMs,
                budgetMs,
                ratio,
                sampleCount,
            )
        }
}

/**
 * 逐帧压力判定器（**纯逻辑**，不含任何平台调用，可在 JVM 单测里把时序钉死）。
 *
 * ## 它不读 `FrameBudgetMeter`
 *
 * `FrameBudgetMeter.snapshot()` 每取一次要把 240 个样本排序（`O(n log n)`），
 * 每帧调一次等于自己给自己加一份开销。所以这里自己维护两行指数平滑，每帧 O(1)。
 * `FrameBudgetMeter` 仍然负责「p95 / 最大 / 帧率」这类只给调试指令看的读数。
 *
 * ## 帧预算为什么是自适应的
 *
 * 平台刷新率不通过 SDK 暴露（KB §6.2 无 FOV / 无刷新率 API）。60 Hz 取 16.7 ms，
 * 但模拟器实测最小间隔是 17.1 ms、真机可能是 11.1 ms（90 Hz）。硬编码 16.7 会让
 * 90 Hz 设备永远判成 RELAXED（11.1 / 16.7 = 0.67），于是永不降级。
 *
 * 做法：记住**观测到的最小间隔**（`floorMs`），预算 = min(默认, floor)。
 * - 向下立刻生效：真的跑到 11.1 ms 就是 11.1 ms 的预算；
 * - 向上极慢（0.25 ms/s）：防止「一直掉帧」被当成「预算低」而永不降级。
 */
class FramePressureTracker(
    private val config: FramePressureConfig = FramePressureConfig(),
) {

    /** 帧间隔的指数平滑（毫秒）；0 = 还没有样本。 */
    private var intervalEmaMs: Float = 0f

    /** 帧体的指数平滑（毫秒）。 */
    private var bodyEmaMs: Float = 0f

    /** 已累计的有效帧数。 */
    private var samples: Int = 0

    /** 观测到的最小帧间隔（毫秒），即「这台设备能跑多快」的估计。 */
    private var floorMs: Float = config.defaultBudgetMs.coerceAtLeast(config.minBudgetMs)

    /** 当前档位（初值 NORMAL：还不知道时按「正常」处理，不给任何降级）。 */
    private var level: FramePressureLevel = FramePressureLevel.NORMAL

    /** 「降档候选」从哪一刻开始持续；`NaN` = 没有候选（当前档位已经等于或低于原始档）。 */
    private var fallCandidateSinceSeconds: Double = Double.NaN

    /** 上一帧的时刻（秒），用于算 `floorMs` 的回升量；`NaN` = 首帧。 */
    private var lastSeconds: Double = Double.NaN

    /**
     * 喂一帧。
     *
     * @param intervalMs 与上一帧的时间差（毫秒）；首帧或不可用时传 0 / 非有限值，
     *   此时**不更新间隔统计**（只更新帧体与回升），避免把首帧的 0 当成「极快」。
     * @param bodyMs 本帧我们在帧回调里执行的耗时（毫秒）
     * @param nowSeconds 单调时钟（秒）。传 `NaN` 时不做迟滞计时（升档仍然立刻生效）
     * @return 本帧的压力读数
     */
    fun update(intervalMs: Float, bodyMs: Float, nowSeconds: Double): FramePressureReading {
        val dtSeconds =
            if (lastSeconds.isFinite() && nowSeconds.isFinite() && nowSeconds > lastSeconds) {
                (nowSeconds - lastSeconds).toFloat()
            } else {
                0f
            }
        if (nowSeconds.isFinite()) lastSeconds = nowSeconds

        if (bodyMs.isFinite() && bodyMs >= 0f) {
            bodyEmaMs =
                if (samples == 0) bodyMs else bodyEmaMs + (bodyMs - bodyEmaMs) * config.bodyAlpha
        }

        val validInterval = intervalMs.isFinite() && intervalMs > 0f
        if (validInterval) {
            intervalEmaMs =
                if (samples == 0) {
                    intervalMs
                } else {
                    intervalEmaMs + (intervalMs - intervalEmaMs) * config.intervalAlpha
                }
            // 向下立刻生效（这台设备真的这么快）；向上按 floorGrowPerSecondMs 慢慢回升
            floorMs =
                if (intervalMs < floorMs) {
                    intervalMs
                } else {
                    floorMs + config.floorGrowPerSecondMs * dtSeconds
                }.coerceIn(config.minBudgetMs, config.defaultBudgetMs)
            samples++
        }

        val budgetMs = floorMs.coerceIn(config.minBudgetMs, config.defaultBudgetMs)
        val ratio = if (budgetMs > 0f) intervalEmaMs / budgetMs else 0f
        // 间隔不可用（首帧 / 应用暂停后恢复 / 离群值）时**不参与分档，也不打断降档计时**：
        // 那几帧说明不了"我们算得慢"，把它当成"仍在压力里"会让降档永远等不到 0.4 s 的连续窗口
        // —— 2026-12-07 模拟器实测：`间隔=17.3ms 比=1.04` 却停在 TIGHT，`重活` 从此永远等不到。
        val raw =
            when {
                !validInterval -> level
                ratio <= config.relaxedRatio -> FramePressureLevel.RELAXED
                ratio <= config.normalRatio -> FramePressureLevel.NORMAL
                ratio <= config.tightRatio -> FramePressureLevel.TIGHT
                else -> FramePressureLevel.CRITICAL
            }
        if (validInterval) level = applyHysteresis(raw, nowSeconds)
        return FramePressureReading(
            level = level,
            budgetMs = budgetMs,
            intervalEmaMs = intervalEmaMs,
            bodyEmaMs = bodyEmaMs,
            ratio = ratio,
            sampleCount = samples,
            rawLevel = raw,
        )
    }

    /** 清空全部统计（切场景 / 重建 Stage 时调用；不清的话新场景会继承旧场景的压力）。 */
    fun reset() {
        intervalEmaMs = 0f
        bodyEmaMs = 0f
        samples = 0
        floorMs = config.defaultBudgetMs.coerceAtLeast(config.minBudgetMs)
        level = FramePressureLevel.NORMAL
        fallCandidateSinceSeconds = Double.NaN
        lastSeconds = Double.NaN
    }

    /**
     * 迟滞：升档立刻、降档要持续 [FramePressureConfig.fallDwellSeconds]。
     *
     * @param raw 本帧原始档位（无迟滞）
     * @param nowSeconds 单调时钟（秒）
     * @return 应用迟滞之后的档位
     */
    private fun applyHysteresis(raw: FramePressureLevel, nowSeconds: Double): FramePressureLevel {
        // 升档（严格变高）：立刻生效，并取消待定的降档
        if (raw.ordinal > level.ordinal) {
            fallCandidateSinceSeconds = Double.NaN
            return if (config.riseImmediately) raw else level
        }
        // 持平：档位不变，待定降档**不清零**（清了就等于"每帧都重新等 0.4 s"）
        if (raw.ordinal == level.ordinal) return level
        // 降档：先记下候选起点，持续够久才真的降
        if (!nowSeconds.isFinite()) return level
        val since = fallCandidateSinceSeconds
        if (!since.isFinite()) {
            fallCandidateSinceSeconds = nowSeconds
            return level
        }
        // 时钟回退：重新计时，不把负的持续时长当成「已经够久」
        if (!(nowSeconds >= since)) {
            fallCandidateSinceSeconds = nowSeconds
            return level
        }
        return if (nowSeconds - since >= config.fallDwellSeconds) {
            fallCandidateSinceSeconds = Double.NaN
            raw
        } else {
            level
        }
    }
}

/** 默认帧预算（毫秒）：60 Hz。 */
const val DEFAULT_BUDGET_MS: Float = 16.7f

/** 帧预算下限（毫秒）：8.3 = 120 Hz，只用于防异常短帧把预算拉崩。 */
const val MIN_BUDGET_MS: Float = 8.3f
