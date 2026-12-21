package com.spacetraveler.telescope

import java.util.Locale

/**
 * 望远镜在**当前眼距**下的工作档：还该不该每帧取样、还该不该画细节。
 *
 * ## 为什么需要它（实测依据）
 *
 * `ST/telescopeView` 在 2026-12-07 的每次测量里都是 1.17–1.9 ms / 帧，
 * 稳居主线程第二大项（`docs/perf/2026-12-07-frame-budget-and-ablation.md` §2）。
 * 但代码里「取样」的条件只有两条：**瞄准变了** 或 **天球方向变了**
 * （`TelescopeAssemblyRig.update` ④）。它**不含「玩家看不看得见」**。
 *
 * 于是玩家站在舱门另一头时，像面透明度已经是 0（`TelescopeEyepieceView` 的淡出带），
 * 取样与上屏照样每帧在跑 —— 屏幕上一片漆黑，主线程却在为它做星表采样与网格替换。
 *
 * ## 三档与判据
 *
 * | 档 | 眼距 | 做什么 |
 * | --- | --- | --- |
 * | [ACTIVE] | ≤ [TelescopeEyepieceView.FREEZE_M]（1.20 m） | 全速：取样、上屏、支架屏缩略图 |
 * | [COVERED] | 1.20–2.20 m | **停取样、停缩略图**；画面停在最后一帧真实观测上，不换盖板 |
 * | [HIDDEN] | > 2.20 m | 像面已完全透明，一切不推进 |
 *
 * ## 为什么降级只停算、不改画面（BUG-0306，2026-12-08 真机）
 *
 * 2026-12-07 的实现曾在 [COVERED] 档额外做了两件"改画面"的事：
 * `TelescopeImageRig.setFrozenCover(true)` 把像面换成单色板、
 * `TelescopePanelRig.setPreviewFrozen(true)` 把支架屏星场层关掉（读数 `s0`）。
 * 真机上玩家在 **1.737 m** 的正常站位就看到「白底 + 刻度 + 准星」，
 * 直接读成故障并报了 bug —— 那套盖板**没有任何需求依据**，是本轮删掉的原因。
 *
 * 现在的口径与 `docs/changes/2026-12-08-visible-state-over-perceived-quality.md` 一致：
 * 降级只能省算力，不能改变"玩家看到的是什么东西"。玩家走远时像面按眼距自然淡出
 * （`TelescopeEyepieceView.opacityForDistance`），这就是"没在看"的唯一表达。
 *
 * ## 为什么有 0.3 s 迟滞
 *
 * 同一形态的教训见 BUG-0235：硬开关会在阈值上反复闪。0.3 s ≈ 18 帧，
 * 足够挡掉玩家在目镜前自然的前后晃动，又不会让「走开」这件事迟迟不生效。
 *
 * ## 距离未知时按 [ACTIVE]
 *
 * 模拟器 / 调试截图不一定拿得到 HMD 眼位。此时冻结会让「画面到底有没有画」
 * 无法取证；按全速跑是**取证优先**的降级，与 `TelescopeEyepieceView.opacityForDistance`
 * 的口径一致。真机上距离永远有值。
 */
enum class TelescopeVisibilityTier {
    /** 全速：玩家在可观察距离内。 */
    ACTIVE,

    /** 盖板档：像面停在最后一帧真实观测上（**不改画面**），只停取样 / 缩略图。 */
    COVERED,

    /** 完全隐藏：像面透明度已到 0，一切不推进。 */
    HIDDEN,
    ;

    /** 这一档是否允许取样 / 上屏。 */
    val allowsCapture: Boolean get() = this == ACTIVE
}

/**
 * 带迟滞的望远镜工作档判定器（**纯逻辑**，可在 JVM 单测里把眼距序列钉死）。
 *
 * @param freezeM 进入 [TelescopeVisibilityTier.COVERED] 的眼距（米）
 * @param hiddenM 进入 [TelescopeVisibilityTier.HIDDEN] 的眼距（米）
 * @param dwellSeconds 走远时（ACTIVE → COVERED / HIDDEN）必须持续的秒数
 */
class TelescopeVisibilityGate(
    private val freezeM: Double = TelescopeEyepieceView.FREEZE_M,
    private val hiddenM: Double = TelescopeEyepieceView.FADED_OUT_M,
    private val dwellSeconds: Double = DEFAULT_FREEZE_DWELL_SECONDS,
) {

    /** 当前档位；初值 [TelescopeVisibilityTier.ACTIVE]（还不知道时就该全速）。 */
    var tier: TelescopeVisibilityTier = TelescopeVisibilityTier.ACTIVE
        private set

    /** 「超过 freezeM」从哪一刻开始持续（秒）；`NaN` = 没在计时。 */
    private var beyondSinceSeconds: Double = Double.NaN

    /**
     * 推进一帧。
     *
     * 方向不对称是**有意**的：
     * - 走远（ACTIVE → COVERED/HIDDEN）：要持续 [dwellSeconds] 才生效，挡抖动；
     * - 走近（→ ACTIVE）：**立刻**生效，玩家凑过来就该看到实时画面，一帧都不能等。
     *
     * @param eyeDistanceM 眼睛到眼杯顶的距离（米）；`null` / 非有限 / 负数按「未知」处理
     * @param nowSeconds 单调时钟（秒）
     * @return 本帧档位
     */
    fun update(eyeDistanceM: Double?, nowSeconds: Double): TelescopeVisibilityTier {
        // 距离未知：按全速处理（取证优先），并清掉计时
        if (eyeDistanceM == null || !eyeDistanceM.isFinite() || eyeDistanceM < 0.0) {
            beyondSinceSeconds = Double.NaN
            tier = TelescopeVisibilityTier.ACTIVE
            return tier
        }
        // 已经在可观察距离内：立刻回到 ACTIVE
        if (eyeDistanceM <= freezeM) {
            beyondSinceSeconds = Double.NaN
            tier = TelescopeVisibilityTier.ACTIVE
            return tier
        }
        val wanted =
            if (eyeDistanceM > hiddenM) {
                TelescopeVisibilityTier.HIDDEN
            } else {
                TelescopeVisibilityTier.COVERED
            }
        // 已经冻结（COVERED / HIDDEN）：只有回到 freezeM 内才解除（上面已处理）。
        // 冻结档之间的切换不需要再等停留时间。
        if (tier != TelescopeVisibilityTier.ACTIVE) {
            tier = wanted
            return tier
        }
        if (!nowSeconds.isFinite()) {
            // 时钟不可用：没有可用的停留判据，维持现状（宁可多算，不要忽然断掉）
            return tier
        }
        val since = beyondSinceSeconds
        if (!since.isFinite()) {
            beyondSinceSeconds = nowSeconds
            return tier
        }
        // 时钟回退：重新计时
        if (!(nowSeconds >= since)) {
            beyondSinceSeconds = nowSeconds
            return tier
        }
        if (nowSeconds - since < dwellSeconds) return tier
        tier = wanted
        beyondSinceSeconds = Double.NaN
        return tier
    }

    /** 清空迟滞计时（重建装配 / 换场景）。 */
    fun reset() {
        tier = TelescopeVisibilityTier.ACTIVE
        beyondSinceSeconds = Double.NaN
    }

    /** 一行读数。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "望远镜档=%s 冻结起点=%.2fm 隐藏起点=%.2fm 停留=%.2fs",
            tier.name,
            freezeM,
            hiddenM,
            dwellSeconds,
        )
}

/** 走远时要持续多久才真的冻结（秒）。0.3 ≈ 18 帧，挡掉目镜前的自然晃动。 */
const val DEFAULT_FREEZE_DWELL_SECONDS: Double = 0.3
