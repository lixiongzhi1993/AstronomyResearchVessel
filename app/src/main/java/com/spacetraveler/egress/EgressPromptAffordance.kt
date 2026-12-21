package com.spacetraveler.egress

/**
 * 弹窗按钮的**视觉反馈状态**（纯数据，零 Android）。
 *
 * 规则来源：用户 2026-12-07 需求第 2 条 ——「hud / 虚拟按钮必须增加交互属性」，
 * 已落成规则 `.cursor/rules/interactive-affordance.mdc`。这条规则要求每个虚拟按钮
 * 至少有三种可读状态：常态 / 悬停 / 按下。
 *
 * @param hovered 本帧被指着的按钮；`null` = 没指着任何按钮
 * @param pressed 本帧正在按下反馈里的按钮；`null` = 没有按下反馈
 */
data class EgressPromptVisual(
    val hovered: EgressPromptButton? = null,
    val pressed: EgressPromptButton? = null,
) {

    /** 是否与另一份状态相同（贴图只在变化时重画）。 */
    fun sameAs(other: EgressPromptVisual): Boolean =
        hovered == other.hovered && pressed == other.pressed
}

/**
 * 弹窗按钮的悬停 / 按下反馈（**纯逻辑、时间可注入**，JVM 可测）。
 *
 * ## 为什么按下反馈要"保持一小段"
 *
 * 点击是一帧内的事件，若按下高亮只亮一帧，人眼在 72–90 Hz 的头显上几乎看不见。
 * 这里把高亮保持 [pressedHoldSeconds]（默认 0.12 s），与"确认已收到"的观感一致；
 * 它**不延迟任何动作** —— 动作仍在点击那一帧执行，只有画出来的高亮多留一会儿。
 *
 * ## 为什么不在这里判命中
 *
 * 命中判据的唯一权威是 [EgressPrompt.buttonAt]（与贴图绘制同一组归一化常量）。
 * 本类只接收"本帧指着哪个按钮"，不重新算一遍几何 —— 两份真值必然有一份过期。
 *
 * @param pressedHoldSeconds 按下高亮的保持时长（秒）
 */
class EgressPromptAffordance(private val pressedHoldSeconds: Float = PRESSED_HOLD_SECONDS) {

    /** 本帧被指着的按钮。 */
    var hovered: EgressPromptButton? = null
        private set

    /** 本帧仍在按下反馈里的按钮。 */
    var pressed: EgressPromptButton? = null
        private set

    /** 按下反馈剩余时长（秒）。 */
    private var pressedRemainingSeconds: Float = 0f

    /** 本帧的视觉状态（贴图键用）。 */
    val visual: EgressPromptVisual
        get() = EgressPromptVisual(hovered = hovered, pressed = pressed)

    /**
     * 推进一帧。
     *
     * @param hovered 本帧指向命中的按钮；`null` = 指在弹窗空白 / 面板外
     * @param deltaSeconds 距上一帧的秒数（`<= 0` 按 0）
     */
    fun update(hovered: EgressPromptButton?, deltaSeconds: Float) {
        this.hovered = hovered
        pressedRemainingSeconds = (pressedRemainingSeconds - deltaSeconds.coerceAtLeast(0f)).coerceAtLeast(0f)
        if (pressedRemainingSeconds <= 0f) pressed = null
    }

    /**
     * 记录一次按下（点击那一帧调用）。
     *
     * @param button 被按下的按钮
     */
    fun press(button: EgressPromptButton) {
        pressed = button
        pressedRemainingSeconds = pressedHoldSeconds
    }

    /** 清空（弹窗隐藏 / 关闭时调）。 */
    fun reset() {
        hovered = null
        pressed = null
        pressedRemainingSeconds = 0f
    }

    companion object {

        /**
         * 按下高亮的保持时长（秒）。
         *
         * 0.12 s ≈ 8–11 帧（72–90 Hz）：足够看清，又不会让"按完还亮着"看起来像卡住。
         */
        const val PRESSED_HOLD_SECONDS: Float = 0.12f
    }
}
