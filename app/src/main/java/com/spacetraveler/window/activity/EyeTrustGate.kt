package com.spacetraveler.window.activity

/**
 * 判档闸门的三态。
 *
 * 为什么要三态而不是一个布尔：**"眼睛现在可信"与"我们可以开始判档"不是同一件事**。
 * 恢复可信的那一瞬间去判档，用的仍然是刚脱离兜底状态的第一帧头姿；而下降沿
 * （可信 → 不可信）必须立即生效 —— 那一帧的输入已经是兜底值，多判一帧就会关掉 Portal。
 */
enum class EyeTrustPhase {
    /** 已确认可信：本帧按夹角判档。 */
    TRUSTED,

    /** 眼位不可信：本帧不判档，全部窗按 A 档。 */
    DISTRUSTED,

    /**
     * 眼位已恢复可信，但还没数满防抖时长：本帧仍不判档。
     *
     * 这个状态存在的唯一理由就是滤掉"单帧可信"的毛刺 —— 恢复判档的代价是
     * 可能立刻关掉几扇窗的 Portal 并强制重烘 6 份星尘，比多画一帧贵得多。
     */
    RECOVERING,
}

/**
 * 判档前的**眼位可信闸门**（带不对称防抖）。
 *
 * ## 为什么需要防抖（BUG-0054 的后续）
 *
 * 没有防抖时，"不可信 → 可信"是**当帧**生效的：平台偶发单帧返回 `null`（或零值占位）
 * 就会让分级在一帧内停用再恢复；每次恢复都可能立刻落一批 C 档（关 Portal）
 * 并强制重烘 6 份星尘（`StarDustRig` 的 `bakeForced`）。那个成本比"多画一帧"高一个量级。
 *
 * ## 两个方向不对称，是有意的
 *
 * | 方向 | 延迟 | 原因 |
 * | --- | --- | --- |
 * | 可信 → 不可信 | **立即** | 输入已经是兜底值，多判一帧就会把窗误判成 C 档（真的关 Portal） |
 * | 不可信 → 可信 | **≥ [hysteresisSeconds]** | 恢复判档可能立刻关掉几扇窗、强制重烘，宁可多画几帧 |
 *
 * 这与 `WorldContentTierGate` 的同一条原则一致：**掉画面比掉效果更不可接受**。
 *
 * ## 初值是保守的（`DISTRUSTED`）
 *
 * 首次可信也要数满防抖时长才开始判档。代价是启动后 ~0.4 s 内全按 A 档多画；
 * 收益是"启动那一两帧的零值占位头姿"不会落下任何 C 档呈现。
 *
 * ## 纯逻辑、零分配
 *
 * 不持有 SDK 类型、不分配对象，可 JVM 单测；`update` 每帧调用没有副作用
 * （除了推进自己的计时），所以放在组合根 / 渲染层都安全。
 *
 * @param hysteresisSeconds 判档恢复所需的**连续可信**时长（秒）。
 *   默认 [DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS] = 0.4 s：比 72 Hz 的 2 帧（≈28 ms）
 *   大一个数量级，足以滤掉单帧毛刺；又比 1 s 小，玩家戴上头显后感觉不到"分级迟迟不生效"。
 *   与 `GazeConeMembership` 的 0.4 s 最短停留同量级，但不是同一个东西，**不要合并常量**。
 */
class EyeTrustGate(
    private val hysteresisSeconds: Double = DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS,
) {

    /** 当前状态；读数与日志直接用它，不要自己再推一遍。 */
    var phase: EyeTrustPhase = EyeTrustPhase.DISTRUSTED
        private set

    /** 进入 [EyeTrustPhase.RECOVERING] 之后已经累计的可信时长（秒）；其他状态为 0。 */
    var recoveryElapsedSeconds: Double = 0.0
        private set

    /** 最近一次接受的可信起点（单调时钟秒）；`null` = 还没开始数。 */
    private var trustedSinceSeconds: Double? = null

    /**
     * 推进一帧并给出本帧是否允许判档。
     *
     * @param eyeTrusted 本帧眼位 / 前向是否来自平台真实数据
     *   （见 `shouldEvaluateActivityTiers` 的说明）
     * @param nowSeconds 单调时钟（秒）；与判档用**同一个**时刻，否则恢复时机与档位对不上
     * @return `true` = 已确认可信、可以按夹角判档
     */
    fun update(eyeTrusted: Boolean, nowSeconds: Double): Boolean {
        // 不可信：立即生效，并丢掉已累计的时长（下次恢复要重新数满）
        if (!shouldEvaluateActivityTiers(eyeTrusted)) {
            trustedSinceSeconds = null
            recoveryElapsedSeconds = 0.0
            phase = EyeTrustPhase.DISTRUSTED
            return false
        }
        // 时钟异常（NaN / 无穷 / 回拨）：计时不可信，宁可继续保守。
        // 这里不清 `trustedSinceSeconds` 而是重置为当前时刻 —— 保留"正在恢复"的语义，
        // 但要求重新数满，避免一个回拨把恢复提前。
        val since = trustedSinceSeconds
        if (!nowSeconds.isFinite() || (since != null && nowSeconds < since)) {
            trustedSinceSeconds = if (nowSeconds.isFinite()) nowSeconds else null
            recoveryElapsedSeconds = 0.0
            phase = EyeTrustPhase.RECOVERING
            return false
        }
        if (since == null) {
            trustedSinceSeconds = nowSeconds
            recoveryElapsedSeconds = 0.0
            phase = EyeTrustPhase.RECOVERING
            return false
        }
        val elapsed = nowSeconds - since
        recoveryElapsedSeconds = elapsed
        if (elapsed >= hysteresisSeconds) {
            phase = EyeTrustPhase.TRUSTED
            return true
        }
        phase = EyeTrustPhase.RECOVERING
        return false
    }

    /**
     * 复位到保守初值。
     *
     * 场景重建 / 换机器 / 手动重新标定后要调：旧计时属于"上一份头姿来源"，
     * 继续用会让恢复提前落到新场景的第一帧上。
     */
    fun reset() {
        trustedSinceSeconds = null
        recoveryElapsedSeconds = 0.0
        phase = EyeTrustPhase.DISTRUSTED
    }
}

/**
 * 判档恢复所需的连续可信时长（秒）。
 *
 * 0.4 s 的取值依据见 [EyeTrustGate] 的类注释：比单帧毛刺（1–2 帧）大一个数量级，
 * 又小到玩家察觉不到"分级迟迟不生效"。
 */
const val DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS: Double = 0.4
