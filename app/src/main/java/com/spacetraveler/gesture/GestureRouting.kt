package com.spacetraveler.gesture

import com.spacetraveler.math.Vec3

/**
 * 分配层的一个**可被手势选中的目标**（`docs/design/interaction-arbitration.md` §4.6）。
 *
 * ## 为什么用"包围球 + 余量"而不是精确壳
 *
 * 分配层只回答"该给谁"，不回答"给多准"。精确壳（`GrabShell`）的计算要逐面点积，
 * 一堆物体各算一次就是物体变多时的主要开销；包围球只做一次减法与一次平方比较，
 * 常数小一个量级。**精确判据仍在执行层**（各自模块的 `insideReach`），
 * 所以这里放宽一点不会改变"抓不抓得到"，只会改变"谁先被问到"。
 *
 * @param id 目标稳定 id（日志 / 锁存 / 调试指令都用它）
 * @param centerM 包围球球心（米，**内容空间**：与实体变换同一空间，调用方负责换算）
 * @param radiusM 包围球半径（米）：物体自身的外接尺寸
 * @param reachM 该目标自己的"够得到"余量（米）：球面到手判定点的最大距离。
 *   各目标本来就不一样（平板吸附带 0.095、其余 0.065、锚点 0.12），
 *   分配层**不统一**这个数（`§4.4` 的既有口径）。
 * @param accepts 该目标接受哪些手势；不在集合里的手势**不会**把它算成候选
 */
data class GestureTarget(
    val id: String,
    val centerM: Vec3,
    val radiusM: Float,
    val reachM: Float,
    val accepts: Set<GestureKind>,
) {
    /** 该目标是否接受 [kind] 这种手势。 */
    fun accepts(kind: GestureKind): Boolean = kind in accepts
}

/**
 * 分配结论的原因（日志与单测都靠它区分"为什么是它 / 为什么没有"）。
 */
enum class RouteReason {

    /** 没有手势（张掌 / 剑指 / 数据不足）：不分配，也不该消费任何东西。 */
    NO_GESTURE,

    /** 有手势但没有手的位置（追踪丢帧）：不分配。 */
    NO_HAND,

    /** 锁存连续性：上一次给它的目标仍然够得到、仍然接受这种手势 → 不比较、不改判。 */
    LATCH_CONTINUITY,

    /** 空手状态下的最近者。 */
    NEAREST,

    /** 所有候选都太远 / 都不接受这种手势。 */
    EMPTY,
}

/**
 * 一次分配的完整结论（纯数据，可直接打日志 / 进单测）。
 *
 * @param targetId 该把手势交给谁；`null` = 本帧不分配给任何目标
 * @param reason 为什么是它 / 为什么没有
 * @param gapM 赢家的包围球面间隙（米，≤0 = 落在球内）；没有赢家时为 `NaN`
 * @param evaluated 本帧做了精确计算的候选数（过广相位闸的那些）
 * @param skipped 本帧被**广相位**直接剔除的候选数（未开方、未算球面间隙）
 * @param rejectedByCapability 因"不接受这种手势"被剔除的候选数（取证：能力表是否真的在起作用）
 */
data class RouteDecision(
    val targetId: String?,
    val reason: RouteReason,
    val gapM: Float = Float.NaN,
    val evaluated: Int = 0,
    val skipped: Int = 0,
    val rejectedByCapability: Int = 0,
)

/**
 * 手势 → 目标的**唯一分配器**（纯函数、零分配、不做排序）。
 *
 * ## 决策顺序
 *
 * 1. **锁存连续性优先**：上一次已经给出去的那个目标，只要还够得到、还接受这种手势，
 *    就直接给回它（[RouteReason.LATCH_CONTINUITY]），**不比较、不重排**。
 *    这是需求"一旦抓握，在手势变化之前抓握目标不会改变"的执行点。
 * 2. **能力过滤**：不接受这种手势的目标连候选都不是（[GestureTarget.accepts]）。
 *    这一步让"掐捏点唱片"与"握拳抓乐器"互不抢目标。
 * 3. **广相位剔除**：先用平方距离与 `(球半径 + 余量)` 比较，远处的目标直接跳过，
 *    一次开方都不做 —— 这是"物体变多时响应率不下降"的成本闸。
 * 4. **单遍 argmax**：只剩少量候选时取球面间隙最小者；不排序、不分配中间 list。
 *
 * ## 不做什么
 *
 * - 不推进任何状态机（锁存由 [HandGestureLatch] 管）；
 * - 不改各模块的 `insideReach` 门槛（§4.4：各物体手感不同，统一会破坏既有验收项）；
 * - 不做"重要程度"优先级（玩家的判据是"离手最近"）。
 *
 * @see GestureKind
 * @see HandGestureLatch
 */
object GestureRouting {

    /**
     * 分配一次。
     *
     * @param kind 这只手本帧唯一的手势；`null` = 无手势
     * @param handM 判定点（米，内容空间）；`null` = 本帧没有手
     * @param targets 本帧全部目标（调用方可复用同一个 list，本函数只读、不保留引用）
     * @param latchedTargetId 上一次已经给出去的目标；`null` = 手上没有
     * @return 见 [RouteDecision]
     */
    fun route(
        kind: GestureKind?,
        handM: Vec3?,
        targets: List<GestureTarget>,
        latchedTargetId: String?,
    ): RouteDecision {
        if (kind == null) return RouteDecision(null, RouteReason.NO_GESTURE)
        if (handM == null) return RouteDecision(null, RouteReason.NO_HAND)

        // ① 锁存连续性：只查这一个目标，命中就返回（O(1)，抓握期间几乎零成本）
        if (latchedTargetId != null) {
            val latched = targets.firstOrNull { it.id == latchedTargetId }
            if (latched != null && latched.accepts(kind)) {
                val gap = gapM(handM, latched)
                if (gap <= latched.reachM) {
                    return RouteDecision(
                        targetId = latched.id,
                        reason = RouteReason.LATCH_CONTINUITY,
                        gapM = gap,
                        evaluated = 1,
                    )
                }
            }
        }

        // ② 能力过滤 + 广相位 + 单遍 argmax
        var best: GestureTarget? = null
        var bestGap = Float.MAX_VALUE
        var evaluated = 0
        var skipped = 0
        var rejectedByCapability = 0
        for (target in targets) {
            if (!target.accepts(kind)) {
                rejectedByCapability++
                continue
            }
            // 广相位：手到球心的平方距离 vs (球半径 + 余量)²，不开方
            val delta = target.centerM - handM
            val reachWithRadius = target.radiusM + target.reachM
            val distanceSquared = delta.lengthSquared()
            if (!distanceSquared.isFinite() || distanceSquared > reachWithRadius * reachWithRadius) {
                skipped++
                continue
            }
            evaluated++
            val gap = kotlin.math.sqrt(distanceSquared) - target.radiusM
            if (gap > target.reachM) continue
            // 同间隙按 id 字典序取小的，保证同一帧的结论与遍历顺序无关（纯函数可重放）
            if (gap < bestGap - TIE_EPSILON_M ||
                (gap <= bestGap + TIE_EPSILON_M && target.id < (best?.id ?: "\uFFFF"))
            ) {
                best = target
                bestGap = gap
            }
        }
        val winner = best
        return if (winner == null) {
            RouteDecision(
                targetId = null,
                reason = RouteReason.EMPTY,
                evaluated = evaluated,
                skipped = skipped,
                rejectedByCapability = rejectedByCapability,
            )
        } else {
            RouteDecision(
                targetId = winner.id,
                reason = RouteReason.NEAREST,
                gapM = bestGap,
                evaluated = evaluated,
                skipped = skipped,
                rejectedByCapability = rejectedByCapability,
            )
        }
    }

    /**
     * 判定点到目标包围球面的间隙（米，≤0 = 落在球内）。
     *
     * @param handM 判定点（米）
     * @param target 目标
     */
    fun gapM(handM: Vec3, target: GestureTarget): Float =
        handM.distanceTo(target.centerM) - target.radiusM

    /**
     * 平局判定余量（米）：0.1 mm。
     *
     * 两个目标间隙差小于它时视为"一样近"，按 id 字典序取小的 —— 只为了让同一帧的结论
     * 可复现（否则结论依赖调用方遍历顺序，单测无法逐帧重放）。
     */
    private const val TIE_EPSILON_M: Float = 0.0001f
}
