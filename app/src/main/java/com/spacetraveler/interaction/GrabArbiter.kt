package com.spacetraveler.interaction

/**
 * 仲裁结果的原因。日志与影子探针都靠它区分"为什么是它"。
 */
enum class GrabDecisionReason {
    /** 一个够得到的候选都没有。 */
    EMPTY,

    /**
     * 连续性优先：上一帧/当前正在抓的那一件仍然够得到 → 不比较、不重排。
     *
     * 抄自 Unity XR Interaction Toolkit 的 `XRInteractionGroup`：组内"上一帧正在交互的成员
     * 如果本帧还能继续，即使更高优先级想插手也仍然选它"。没有这一条，手停在两件等距物体
     * 之间时顺序会逐帧翻转，`GrabHold` 的 3 s 蓄力每帧归零，玩家看到"按住毫无反应"。
     */
    CONTINUITY,

    /** 无持有者时，壳间隙最小者胜。 */
    DISTANCE,

    /**
     * 意图窗口胜：与最近者**几乎并列**（差距 ≤ [GrabArbiter.INTENT_TOLERANCE_M]），
     * 但最近几百毫秒累积下来玩家一直更靠近它。
     *
     * 这是"合拢瞬间的抖动"与"玩家真实意图"的区分：两者间隙差在 1 cm 内时，瞬时更近的
     * 那一件可能只是手部追踪噪声，累积量才代表"我刚才一直伸向它"。
     */
    INTENT_WINDOW,

    /** 差距小于迟滞余量 → 保持上一帧的赢家，避免边界抖动。 */
    HYSTERESIS_HOLD,
}

/**
 * 一次仲裁的完整结论（纯数据，可直接打日志 / 进单测）。
 *
 * @param partId 授予的部位 id；`null` = 本帧不该有人起抓
 * @param moduleId 授予者所属模块；与 [partId] 同时为 `null` 或同时非空
 * @param reason 为什么是它
 * @param bestGapM 够得到候选中最小壳间隙（米）；没有候选时 `NaN`
 * @param runnerUpGapM 第二小壳间隙（米）；不足两个候选时 `NaN`
 * @param ambiguous 前两名差距 < [GrabArbiter.AMBIGUITY_MARGIN_M]（意图累积只在模糊帧介入）
 * @param orderWinnerPartId 按**帧序/清单顺序**第一个够得到的部位——影子模式用它算"顺序赢家 vs
 *   距离赢家"的偏离率（`docs/design/interaction-arbitration.md` §7 D1）
 */
data class GrabDecision(
    val partId: String?,
    val moduleId: String?,
    val reason: GrabDecisionReason,
    val bestGapM: Float,
    val runnerUpGapM: Float,
    val ambiguous: Boolean,
    val orderWinnerPartId: String?,
)

/**
 * 抓握仲裁器：单一 token 的唯一裁决处（纯函数，无状态、零分配、不做排序）。
 *
 * ## 决策顺序
 *
 * 1. **连续性优先**：当前持有者仍够得到 → 直接给回它（`CONTINUITY`），**不理会任何新指令**。
 *    这是第一性的：抓握是持续动作，中途改判等于把手里的东西抽走；
 * 2. 无持有者时取壳间隙最小者（一次 O(n) argmax，不做排序）；
 * 3. **意图窗口**：与最近者几乎并列（≤ [INTENT_TOLERANCE_M]）时，采纳最近 0.3 s 的累积倾向
 *    （`INTENT_WINDOW`）—— 抹掉合拢瞬间的手部跟踪抖动；
 * 4. 与上一帧赢家比较：新赢家没有明显更近（差距 < [GRAB_ENTER_MARGIN_M]）→ 保持旧赢家
 *    （`HYSTERESIS_HOLD`）。
 *
 * > 一句话：**已经有东西在手上就绝不动它；空手时才比较，比较时先抹抖、再防边界翻脸。**
 *
 * ## 不做什么
 *
 * - 不推进任何状态机（`GrabHold` 仍由各模块持有；仲裁只给 token）；
 * - 不按"物品重要程度"给固定优先级（玩家判据是"离手最近"）；
 * - 不比较各模块"够得到"的门槛宽窄（门槛属于各模块自己的产品口径）。
 *
 * 依据：Unity XRI `XRInteractionGroup`（连续性优先 + 单一交互者）、Meta ISDK
 * `InteractorGroup` / `ICandidateComparer`（最优候选 + 选中即锁定）。
 */
object GrabArbiter {

    /**
     * 模糊判定余量（米）：前两名壳间隙差小于它时记为模糊帧。
     *
     * 1 cm ≈ 手球半径（0.055 m）的 18%：小于这个差值的两个候选，玩家自己也无法稳定区分；
     * 该值只用于统计与将来的意图累积，**不改变**本期的归属。
     */
    const val AMBIGUITY_MARGIN_M: Float = 0.010f

    /**
     * 迟滞余量（米）：无持有者时，新赢家必须比上一帧赢家近至少这么多才换手。
     *
     * 5 mm ≈ 物体侧余量（`GRAB_SHELL_SLACK_M` = 0.010 m）的一半：够挡住"手抖一下就换件"，
     * 又不至于"必须挪半只手掌"。
     */
    const val GRAB_ENTER_MARGIN_M: Float = 0.005f

    /**
     * 意图窗口的采纳容差（米）：8 mm。
     *
     * **意图只能赢"几乎并列"的情况**，这是把 IntenSelect 的"静态场景太粘手"关进笼子的那道闸：
     * 差距 ≤ 8 mm 时瞬时更近者可能只是手部追踪噪声（合拢瞬间 1–3 cm 抖动），此时用累积量
     * 更接近玩家真实意图；差距 > 8 mm 时最近的候选**明确**更近，任何历史倾向都不得翻越它。
     *
     * 8 mm 的取法：略小于手球半径（55 mm）的 15% = 8.25 mm —— 小于这个量，玩家自己
     * 也无法从视觉上判断"哪件更近"。
     */
    const val INTENT_TOLERANCE_M: Float = 0.008f

    /**
     * 仲裁一帧。
     *
     * @param offers 本帧全部候选（可含 `insideReach = false` 的取证项，会被忽略）
     * @param currentPartId 当前正被抓住/蓄力的部位（跨模块唯一）；`null` = 手上没有东西
     * @param previousPartId 上一帧的赢家（迟滞用）；可传 `null`
     * @param intentWinnerPartId 意图窗口（[GrabIntentWindow]）给的累积赢家；`null` = 没有倾向。
     *   只在"与最近者几乎并列"时被采纳（见 [INTENT_TOLERANCE_M]）
     * @return 见 [GrabDecision]；`partId` 为 `null` 时调用方应让所有模块都不许起抓
     */
    fun arbitrate(
        offers: List<GrabOffer>,
        currentPartId: String?,
        previousPartId: String? = null,
        intentWinnerPartId: String? = null,
    ): GrabDecision {
        // ① 连续性优先：持有者仍够得到 → 不比较、不重排、不理会新指令
        if (currentPartId != null) {
            val held = offers.firstOrNull { it.insideReach && it.partId == currentPartId }
            if (held != null) {
                return GrabDecision(
                    partId = held.partId,
                    moduleId = held.moduleId,
                    reason = GrabDecisionReason.CONTINUITY,
                    bestGapM = held.gapM,
                    runnerUpGapM = runnerUpGap(offers, held.partId),
                    ambiguous = false,
                    orderWinnerPartId = orderWinner(offers),
                )
            }
        }

        // ② 一次 argmax 取最近（不排序：n ≤ 40，排序只增加分配与常数）
        var best: GrabOffer? = null
        var runnerUpM = Float.NaN
        for (offer in offers) {
            if (!offer.insideReach || offer.gapM.isNaN()) continue
            val currentBest = best
            if (currentBest == null) {
                best = offer
            } else if (isCloser(offer, currentBest)) {
                runnerUpM = currentBest.gapM
                best = offer
            } else if (runnerUpM.isNaN() || offer.gapM < runnerUpM) {
                runnerUpM = offer.gapM
            }
        }
        val nearest = best
            ?: return GrabDecision(
                partId = null,
                moduleId = null,
                reason = GrabDecisionReason.EMPTY,
                bestGapM = Float.NaN,
                runnerUpGapM = Float.NaN,
                ambiguous = false,
                orderWinnerPartId = null,
            )

        // ③ 意图窗口：只在与最近者几乎并列时采纳（明确的更近者永远赢）
        var winner = nearest
        var winnerReason = GrabDecisionReason.DISTANCE
        if (intentWinnerPartId != null && intentWinnerPartId != nearest.partId) {
            val intended = offers.firstOrNull { it.insideReach && it.partId == intentWinnerPartId }
            if (intended != null && intended.gapM - nearest.gapM <= INTENT_TOLERANCE_M) {
                winner = intended
                winnerReason = GrabDecisionReason.INTENT_WINDOW
            }
        }

        // ④ 迟滞：新赢家没有明显更近 → 保持上一帧赢家
        if (previousPartId != null && previousPartId != winner.partId) {
            val previous = offers.firstOrNull { it.insideReach && it.partId == previousPartId }
            if (previous != null && winner.gapM > previous.gapM - GRAB_ENTER_MARGIN_M) {
                return GrabDecision(
                    partId = previous.partId,
                    moduleId = previous.moduleId,
                    reason = GrabDecisionReason.HYSTERESIS_HOLD,
                    bestGapM = previous.gapM,
                    runnerUpGapM = winner.gapM,
                    ambiguous = winner.gapM - previous.gapM < AMBIGUITY_MARGIN_M,
                    orderWinnerPartId = orderWinner(offers),
                )
            }
        }

        val intentAdopted = winner.partId != nearest.partId
        // 换成意图赢家时，"第二名"就是最近的候选；否则是原本算出的 runnerUp
        val chosenRunnerUpM = if (intentAdopted) nearest.gapM else runnerUpM
        val chosenAmbiguous =
            if (intentAdopted) {
                winner.gapM - nearest.gapM < AMBIGUITY_MARGIN_M
            } else {
                !runnerUpM.isNaN() && runnerUpM - winner.gapM < AMBIGUITY_MARGIN_M
            }

        return GrabDecision(
            partId = winner.partId,
            moduleId = winner.moduleId,
            reason = winnerReason,
            bestGapM = winner.gapM,
            runnerUpGapM = chosenRunnerUpM,
            ambiguous = chosenAmbiguous,
            orderWinnerPartId = orderWinner(offers),
        )
    }

    /**
     * 本次是否换手（供执行层写日志 / 断言）。
     *
     * @param decision 仲裁结论
     * @param currentPartId 当前持有者（`null` = 手上没有）
     * @return 从"没有"变成"有"、或持有者换人，都算换手
     */
    fun isHandOff(decision: GrabDecision, currentPartId: String?): Boolean =
        decision.partId != null && decision.partId != currentPartId

    /** 新候选是否严格更近；间隙相等（< 0.1 mm 视为相等）时按 [GrabCatalog] 清单顺序，保证确定性。 */
    private fun isCloser(candidate: GrabOffer, incumbent: GrabOffer): Boolean {
        val delta = candidate.gapM - incumbent.gapM
        if (delta < -0.0001f) return true
        if (delta > 0.0001f) return false
        return catalogIndex(candidate.partId) < catalogIndex(incumbent.partId)
    }

    /** 除 [excludedPartId] 外最小的壳间隙；不足两个候选时 `NaN`。 */
    private fun runnerUpGap(offers: List<GrabOffer>, excludedPartId: String): Float {
        var min = Float.NaN
        for (offer in offers) {
            if (!offer.insideReach || offer.partId == excludedPartId || offer.gapM.isNaN()) continue
            if (min.isNaN() || offer.gapM < min) min = offer.gapM
        }
        return min
    }

    /** 按清单顺序第一个够得到的部位（影子模式的"帧序赢家"）。 */
    private fun orderWinner(offers: List<GrabOffer>): String? {
        var bestIndex = Int.MAX_VALUE
        var bestId: String? = null
        for (offer in offers) {
            if (!offer.insideReach) continue
            val index = catalogIndex(offer.partId)
            if (index < bestIndex) {
                bestIndex = index
                bestId = offer.partId
            }
        }
        return bestId
    }

    /** 清单序号；未知 id 排到最后（未知 id 不该赢得同间隙平局）。 */
    private fun catalogIndex(partId: String): Int {
        val index = GrabCatalog.all.indexOfFirst { it.id == partId }
        return if (index < 0) Int.MAX_VALUE else index
    }
}
