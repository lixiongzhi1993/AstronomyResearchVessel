package com.spacetraveler.navsphere

import com.spacetraveler.warp.WarpPhase
import kotlin.math.ceil

/**
 * 准星下方提示的两种态（`nav-sphere.md` §14，2026-11-25 需求）。
 *
 * 两态**互斥**：同一帧最多出现一个；都不出现时整块隐藏（不是画成灰色）。
 */
enum class WarpHintKind {

    /** `跃迁准备`：有锁定、还没推进越界档、目标在准星圈外 —— 推到底会开始自动朝向。 */
    READY,

    /** `跃迁升级 x 秒`：跃迁流程正在充能，`x` = 充能剩余秒数（2026-11-25 拍板口径）。 */
    TIER_UP,
}

/**
 * 这一帧准星下方该显示哪一态（结构化，不含措辞）。
 *
 * @param kind 哪一态
 * @param secondsLeft 只有 [WarpHintKind.TIER_UP] 有值：充能剩余秒数（向上取整，`≥ 0`）
 */
data class WarpHintDecision(
    val kind: WarpHintKind,
    val secondsLeft: Int? = null,
)

/**
 * 准星下方**提示块的最终内容**：一行已经本地化好的字。
 *
 * 放在渲染态里而不是让适配层自己拼：适配层（`adapter/`）不认识界面语言，
 * 措辞由 `readout.ReadoutTexts` 给出，组合根只做一次映射。
 *
 * @param text 要画的这一行（如 `跃迁准备` / `跃迁升级 3 秒`）
 */
data class NavWarpHint(val text: String)

/**
 * 由一帧的飞行事实算出准星下方该不该出现提示、出现哪一态。
 *
 * ## 显示规则（逐条写死，避免"忘了隐藏"）
 *
 * | 情况 | 结果 | 为什么 |
 * | --- | --- | --- |
 * | 整层不画（`hud hide`） | 不显示 | 与准星 / 读数共用同一道可见性闸 |
 * | 停靠态 / 地表接近流程中 | 不显示 | 那一套有自己的读数（P18 `land.align`） |
 * | 没有锁定目标 | 不显示 | 没有目标就没有"准备跃迁"这回事 |
 * | 跃迁流程 `TRANSIT` / `ARRIVED` / `MISSED` | 不显示 | 负责人 2026-11-25：跃迁过程中不显示信息 |
 * | 跃迁流程 `ALIGNING` | 不显示 | 玩家已经推到底、船正在转；再提示"推到底"是自相矛盾 |
 * | 跃迁流程 `CHARGING` | `跃迁升级 x 秒` | `x` = 充能剩余（**2026-11-25 拍板：不是升档总量**） |
 * | `IDLE` + 目标在准星圈（≤ 5.2°）内 | 不显示 | 已经对准，不需要"我来帮你转" |
 * | `IDLE` + 跃迁档 | 不显示 | 已在跃迁档时流程独占，读数在平板 |
 * | `IDLE` + 巡航档 + 目标在圈外 | `跃迁准备` | 推到底即开始自动朝向 |
 *
 * ## 为什么 `x` 取充能剩余（口径已拍板）
 *
 * 负责人 2026-11-25 选定：`x` = `CHARGE_SECONDS − 已充能秒数`。
 * 它与"距下一档总量"不同：速度斜坡那一段不计入。这个选择同时决定了本提示的
 * 出现窗口就是 `CHARGING` 那 3 秒 —— 读数随时可算，不会出现"该显示但不知道填几秒"。
 *
 * @param hasLockedTarget 是否有锁定目标（准星读数与导航标记同源）
 * @param offAxisDegrees 目标与船头的夹角（度）；`null` = 这一帧算不出（不显示，不猜）
 * @param warpPhase 跃迁时间线相位
 * @param tierIsJump 当前档位是否已经是跃迁档
 * @param chargeSecondsLeft 充能剩余秒数（只在 `CHARGING` 时有值）
 * @param dockedOrSurfaceApproach 停靠态或地表接近流程中
 * @param overlayVisible 整层是否画（`hud hide` / 线条总开关）
 * @param ringDegrees 准星圈半角（度），默认 [NavSphereSpec.WARP_HINT_RING_DEGREES]
 * @return 该显示的态；`null` = 整块隐藏
 */
fun navWarpHintOf(
    hasLockedTarget: Boolean,
    offAxisDegrees: Double?,
    warpPhase: WarpPhase,
    tierIsJump: Boolean,
    chargeSecondsLeft: Double?,
    dockedOrSurfaceApproach: Boolean,
    overlayVisible: Boolean,
    ringDegrees: Double = NavSphereSpec.WARP_HINT_RING_DEGREES.toDouble(),
): WarpHintDecision? {
    if (!overlayVisible) return null
    if (!hasLockedTarget) return null
    if (dockedOrSurfaceApproach) return null
    return when (warpPhase) {
        WarpPhase.CHARGING -> {
            val remaining = chargeSecondsLeft?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            WarpHintDecision(kind = WarpHintKind.TIER_UP, secondsLeft = ceil(remaining).toInt())
        }
        // 已经推到底、船正在转：不再提示"推到底"
        WarpPhase.ALIGNING -> null
        // 跃迁过程中不显示信息（负责人 2026-11-25）
        WarpPhase.TRANSIT, WarpPhase.ARRIVED, WarpPhase.MISSED -> null
        WarpPhase.IDLE -> {
            if (tierIsJump) return null
            val offAxis = offAxisDegrees?.takeIf { it.isFinite() } ?: return null
            if (offAxis <= ringDegrees) return null
            WarpHintDecision(kind = WarpHintKind.READY)
        }
    }
}
