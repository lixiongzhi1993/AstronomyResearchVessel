package com.spacetraveler.egress

import com.spacetraveler.surface.TerrainStandability

/**
 * 传送门此刻能做什么（UI 只读这个，不自己算）。
 *
 * 与 `design/egress.md` §3.4 的表一一对应（表里的"圆盘表现"是旧圆形传送门的观感；
 * 现在舱内装置是**成对矩形门**，这些状态用于门禁提示与调试回执，见 [EgressGate]）：
 *
 * | 值 | 含义 |
 * | --- | --- |
 * | [NOT_DOCKED] | 未降落 / 飞行中 / 跃迁中：不能出舱 |
 * | [READY_TO_EGRESS] | 已降落、人不在门里：提示"站进来" |
 * | [ARMED] | 已降落、人在门里：可以触发 |
 * | [BLOCKED_TERRAIN] | 已降落、人在门里，但落点太陡 / 无地形：拒绝并解释 |
 * | [UNAVAILABLE] | 正在过渡或已在地表：不可用 |
 */
enum class EgressAvailability {
    /** 未降落 / 飞行中 / 跃迁中：不能出舱。 */
    NOT_DOCKED,

    /** 已降落、人不在门里：提示"站进来"。 */
    READY_TO_EGRESS,

    /** 已降落、人在门里：可以触发。 */
    ARMED,

    /** 已降落、人在门里，但落点太陡 / 无地形：拒绝并解释。 */
    BLOCKED_TERRAIN,

    /** 正在过渡或已在地表：圆盘不显示。 */
    UNAVAILABLE,
}

/**
 * 一次请求的回执。
 *
 * 拒绝**必须带原因**（`core-experience.md` §0.2：没有失败状态，但必须有失败提示）。
 */
sealed interface EgressRequestResult {
    /** 受理；`next` 是立刻进入的过渡阶段。 */
    data class Accepted(val action: EgressAction, val next: EgressPhase) : EgressRequestResult

    /** 拒绝；`message` 是可以直接给玩家看的一句话。 */
    data class Refused(
        val action: EgressAction,
        val reason: EgressRefusal,
        val message: String,
    ) : EgressRequestResult
}

/**
 * 出舱 / 回舱的**唯一入口**（`design/egress.md` §3.5）。
 *
 * 生产者（手柄按键、手势、平板按钮、自动驾驶）都调 [request]；
 * 现在一个输入端都还没做，调试口令 `egress` / `egress return` 调的是同一个接口 ——
 * 所以模拟器上的验证路径与将来的产品路径是同一条。
 *
 * ## 契约
 *
 * - [availability] **只回答可不可以**，不暴露"人在门里"这种内部量；
 * - [request] 同步返回受理 / 拒绝，**不阻塞**、不做 Stage 切换（副作用由实现方异步做）；
 * - 实现方必须先跑 [EgressStateMachine.request]，再执行副作用，最后用
 *   [EgressStateMachine.afterTransition] 落阶段；**不要在实现里另写一套迁移规则**。
 *
 * ## 不要做
 *
 * - 不要在 UI 里写"站进来就自动出舱"：那是交互设计，尚未定，接口只回答可不可以；
 * - 不要在过渡期受理第二次请求（状态机只有一个写者）。
 */
interface EgressGate {

    /** 当前能不能出舱 / 回舱；UI 只读这个，不自己算。 */
    fun availability(): EgressAvailability

    /**
     * 请求出舱 / 回舱。
     *
     * @param action 要做的动作
     * @return 受理（带下一阶段）或拒绝（带原因与文案）
     */
    fun request(action: EgressAction): EgressRequestResult
}

/**
 * 把拒绝原因翻成给玩家看的一句话。
 *
 * 单独抽出来的理由：调试回执、平板提示、将来的手柄震动提示都要同一句文案，
 * 各写一份一定会漂（"先降落才能出舱" vs "还没降落"）。
 */
object EgressMessages {

    /** 拒绝原因 → 玩家可读文案。 */
    fun text(reason: EgressRefusal): String =
        when (reason) {
            EgressRefusal.NOT_DOCKED -> "先降落才能出舱"
            EgressRefusal.NOT_IN_PORTAL -> "站进传送门再出舱"
            EgressRefusal.BLOCKED_TERRAIN -> "这里站不住：换个位置降落"
            EgressRefusal.NOT_ON_SURFACE -> "还没有出舱"
            EgressRefusal.NOT_AT_RETURN_POINT -> "回到光柱落点再回舱"
            EgressRefusal.TRANSITION_IN_PROGRESS -> "正在切换场景，请稍候"
            EgressRefusal.WRONG_PHASE -> "当前阶段不能这么做"
        }
}

/**
 * 由 [EgressConditions] 计算传送门可用性（纯函数，适配层与 UI 共用）。
 *
 * @param phase 当前出舱阶段
 * @param conditions 只读前置条件
 */
fun egressAvailabilityOf(phase: EgressPhase, conditions: EgressConditions): EgressAvailability {
    if (phase != EgressPhase.IN_CABIN) return EgressAvailability.UNAVAILABLE
    if (!conditions.docked) return EgressAvailability.NOT_DOCKED
    if (conditions.terrainStandability != TerrainStandability.STANDABLE) {
        return EgressAvailability.BLOCKED_TERRAIN
    }
    return if (conditions.standingInPortal) EgressAvailability.ARMED else EgressAvailability.READY_TO_EGRESS
}
