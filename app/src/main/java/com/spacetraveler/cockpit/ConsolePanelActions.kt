package com.spacetraveler.cockpit

import androidx.compose.runtime.State

/**
 * 中间屏平台面板需要宿主提供的**两件事**（读什么、点了怎么办）。
 *
 * ## 为什么用接口而不是直接引用组合根
 *
 * 组合根在 `tablet/` 包里，而面板内容在 `cockpit/`。直接依赖会让 `cockpit ⇄ tablet`
 * 互相引用（`PortholeEditorHost` 已经依赖 cockpit 的装配根）。
 * 抽成这个接口之后，`cockpit` 只认识"一页内容 + 一次点击"，宿主实现它即可。
 *
 * ## 为什么是 `State` 而不是"传一页值"
 *
 * `AttachmentPanel` 的 content lambda **不会因为外层重组而重跑**
 * （KB 06 §7.3 实测：重新登记同一个 id 拿不到新值）。所以内容必须在 lambda 内部
 * **订阅**一个 state，才能跟着数据刷新。
 */
interface ConsolePanelActions {

    /** 面板这一帧要显示的内容；`null` = 还没组出来（会话未就绪），面板显示占位。 */
    val consolePanelPage: State<ConsoleScreenPage?>

    /**
     * 面板上的一次点击。
     *
     * 坐标是**面板 UV**（`u` 左→右、`v` 上→下，均 0..1），与 [ConsoleScreenLayout] 同一口径，
     * 所以"画在哪"与"点得中哪"共用同一份命中函数（`ConsoleScreenLayout.hitTest`）。
     *
     * @param u 横向 UV
     * @param v 纵向 UV
     */
    fun onConsolePanelTap(u: Float, v: Float)
}
