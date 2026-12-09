package com.spacetraveler.tablet

import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudPanelPoint
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.adapter.HudDeckSurface
import com.spacetraveler.interaction.SpatialSurface

/**
 * 舱内四屏 HUD 的**平台点击句柄**（BUG-0303，2026-12-08）。
 *
 * ## 为什么要多这一层，而不是组合根直接持 `HudDeckSurface`
 *
 * 组合根有结构规模预算（`HostBudgetRules`）：每多一条 import / 一个可变字段都要有理由。
 * 这里要做的事只有两件——"把本帧画出来的面板交给命中"与"取走待执行点击"——
 * 而 `HudDeckSurface` 在 `hud/adapter`，直接持有会给组合根多背一条 import。
 * 本类与组合根**同包**，所以组合根只多一个 `val` 字段。
 *
 * ## 线程
 *
 * [surface] 的 `contains` / `consume` 在 Compose 输入线程上跑；[takePendingTap] 在渲染线程。
 * 两者只交换一次不可变的点击，具体见 `HudDeckSurface`。
 *
 * @param panels 读取"本帧真画出来的面板"（组合根持有 `hudVisiblePanels`）
 */
class CabinHudTap(
    panels: () -> Map<HudPanelSlot, HudDeckVisiblePanel>,
) {

    /** 真正的面（命中几何 + 待执行点击）。 */
    private val deck = HudDeckSurface(panels)

    /** 交给 `SpatialInputHub.register` 的面（眼追 / 捏合从这里进来）。 */
    val surface: SpatialSurface
        get() = deck

    /** 平台可点面的 id（日志 / `hud status` 用）。 */
    val surfaceId: String
        get() = deck.surfaceId

    /**
     * 取走一次待执行的平台点击。
     *
     * @return 屏 + 屏内归一化落点 + 平台直接给的行下标；`null` = 这一帧没有被平台点过
     */
    fun takePendingTap(): HudDeckSurface.PendingTap? = deck.takePendingTap()

    /**
     * 看一眼有没有待执行点击（**不取走**）。
     *
     * 用途：本帧要打"完整眼手协同读数"时，得先知道这一帧有没有平台点击，
     * 否则会先打一条没有平台字段的读数、紧接着再打一条带平台字段的（同一帧两条）。
     */
    fun peekPendingTap(): HudDeckSurface.PendingTap? = deck.peekPendingTap()

    /** 一行诊断读数（`hud status` 用）。 */
    fun statusLine(): String = deck.statusLine()
}
