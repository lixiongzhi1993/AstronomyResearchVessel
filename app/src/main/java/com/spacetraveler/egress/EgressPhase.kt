package com.spacetraveler.egress

import com.spacetraveler.surface.TerrainStandability

/**
 * 出舱状态（**只有一个写者**：组合根里的出舱控制器）。
 *
 * ```
 * IN_CABIN ──REQUEST_EGRESS──▶ EGRESSING ──成功──▶ ON_SURFACE
 *     ▲                            │失败                 │
 *     └────────────────────────────┴─────────────────────┤
 *     ▲                                                  │
 *     └────────────── BOARDING ◀──REQUEST_RETURN──────────┘
 * ```
 *
 * - `EGRESSING` / `BOARDING` 是**过渡期**：输入全部忽略，第二次请求直接拒绝并回执；
 * - 失败没有独立状态（`core-experience.md` §0.2），但必须回到一个确定状态并给出原因。
 */
enum class EgressPhase {
    /** 在舱内（真实房间），已降落或未降落都可能是这个阶段。 */
    IN_CABIN,

    /** 正在切到地表：0.8 s 遮罩 + `closeStage()` + `openStage(Mixed)`（`Full` 会关掉舱外门透传）。 */
    EGRESSING,

    /** 在地表世界：飞船整机、光柱、形象都在这里；舱内房间**不可见**。 */
    ON_SURFACE,

    /** 正在切回舱内：0.8 s 遮罩 + `closeStage()` + `openStage(Mixed)`。 */
    BOARDING,
}

/** 出舱 / 回舱的动作。 */
enum class EgressAction {
    /** 请求出舱（前提：已降落、站在传送门里、落点可站立）。 */
    REQUEST_EGRESS,

    /** 请求回舱（前提：在地表、站在光柱落点 0.6 m 内）。 */
    REQUEST_RETURN,
}

/** 请求被拒绝的原因；每一种都要能映射成一句给玩家看的话（见 [EgressGate]）。 */
enum class EgressRefusal {
    /** 还没降落 / 飞行中 / 跃迁中：传送门灰环。 */
    NOT_DOCKED,

    /** 已降落但人不在传送门里。 */
    NOT_IN_PORTAL,

    /** 落点太陡 / 没地形：拒绝出舱（不是外移，外移只处理净空）。 */
    BLOCKED_TERRAIN,

    /** 当前不在 ON_SURFACE 却请求回舱。 */
    NOT_ON_SURFACE,

    /** 在地表但不在光柱落点 0.6 m 内。 */
    NOT_AT_RETURN_POINT,

    /** 正在 `EGRESSING` / `BOARDING`：过渡期不接受第二次请求。 */
    TRANSITION_IN_PROGRESS,

    /** 动作与当前阶段不匹配（防御分支，正常流程不应命中）。 */
    WRONG_PHASE,
}

/** 一次请求的判定结果。 */
sealed interface EgressDecision {
    /** 受理，并给出进入的下一个阶段。 */
    data class Accepted(val next: EgressPhase) : EgressDecision

    /** 拒绝；`reason` 用于回执与 UI 文案，`phase` 是**未改变**的当前阶段。 */
    data class Refused(val phase: EgressPhase, val reason: EgressRefusal) : EgressDecision
}

/**
 * 请求出舱 / 回舱时能读到的全部前置条件。
 *
 * 这个数据类**只读**：状态机不自己去问 SDK、不读全局状态。
 *
 * @param docked 是否已降落（`LandingHold` 锁存为真）
 * @param standingInPortal 是否站在**当前摆放位**的传送门里（`EgressPlacement.isStandingInPortal`）
 * @param terrainStandability 光柱落点的可站立性（`EgressPlacement.standability`）
 * @param atReturnPoint 是否在光柱落点 [EgressPlacement.RETURN_RADIUS_M] 内
 */
data class EgressConditions(
    val docked: Boolean,
    val standingInPortal: Boolean,
    val terrainStandability: TerrainStandability,
    val atReturnPoint: Boolean,
)

/**
 * 出舱状态机（纯函数）。
 *
 * `request` 只回答"受理 / 拒绝 + 下一阶段"，**不执行**任何副作用（不关 Stage、不建世界）。
 * 副作用由组合根在 `Accepted` 之后做，并把结果回传 [afterTransition]。
 */
object EgressStateMachine {

    /**
     * 处理一次出舱 / 回舱请求。
     *
     * 顺序有意义：先判"是否在过渡期"（单写者，不许并发），再判阶段与前提。
     * 反过来会让"切换中又发一次请求"走到 `WRONG_PHASE`，丢掉更准确的"请稍候"。
     */
    fun request(
        phase: EgressPhase,
        action: EgressAction,
        conditions: EgressConditions,
    ): EgressDecision {
        if (phase == EgressPhase.EGRESSING || phase == EgressPhase.BOARDING) {
            return EgressDecision.Refused(phase, EgressRefusal.TRANSITION_IN_PROGRESS)
        }
        return when (action) {
            EgressAction.REQUEST_EGRESS -> requestEgress(phase, conditions)
            EgressAction.REQUEST_RETURN -> requestReturn(phase, conditions)
        }
    }

    private fun requestEgress(phase: EgressPhase, conditions: EgressConditions): EgressDecision {
        if (phase != EgressPhase.IN_CABIN) {
            return EgressDecision.Refused(phase, EgressRefusal.WRONG_PHASE)
        }
        if (!conditions.docked) {
            return EgressDecision.Refused(phase, EgressRefusal.NOT_DOCKED)
        }
        if (!conditions.standingInPortal) {
            return EgressDecision.Refused(phase, EgressRefusal.NOT_IN_PORTAL)
        }
        if (conditions.terrainStandability != TerrainStandability.STANDABLE) {
            return EgressDecision.Refused(phase, EgressRefusal.BLOCKED_TERRAIN)
        }
        return EgressDecision.Accepted(EgressPhase.EGRESSING)
    }

    private fun requestReturn(phase: EgressPhase, conditions: EgressConditions): EgressDecision {
        if (phase != EgressPhase.ON_SURFACE) {
            return EgressDecision.Refused(phase, EgressRefusal.NOT_ON_SURFACE)
        }
        if (!conditions.atReturnPoint) {
            return EgressDecision.Refused(phase, EgressRefusal.NOT_AT_RETURN_POINT)
        }
        return EgressDecision.Accepted(EgressPhase.BOARDING)
    }

    /**
     * 过渡结束后的落点阶段。
     *
     * | 过渡 | 成功 | 失败 |
     * | --- | --- | --- |
     * | `EGRESSING` | `ON_SURFACE` | 回 `IN_CABIN`（遮罩外提示原因） |
     * | `BOARDING` | `IN_CABIN` | 留在 `ON_SURFACE`（不把玩家丢进半加载的舱内） |
     *
     * 其它阶段原样返回：这个函数是幂等的，重复调用不会把状态带歪。
     *
     * @param phase 过渡开始时所在的阶段
     * @param succeeded 切换是否成功
     */
    fun afterTransition(phase: EgressPhase, succeeded: Boolean): EgressPhase =
        when (phase) {
            EgressPhase.EGRESSING -> if (succeeded) EgressPhase.ON_SURFACE else EgressPhase.IN_CABIN
            EgressPhase.BOARDING -> if (succeeded) EgressPhase.IN_CABIN else EgressPhase.ON_SURFACE
            EgressPhase.IN_CABIN, EgressPhase.ON_SURFACE -> phase
        }
}
