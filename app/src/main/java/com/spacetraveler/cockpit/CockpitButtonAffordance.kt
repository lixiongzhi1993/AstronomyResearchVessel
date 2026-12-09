package com.spacetraveler.cockpit

/**
 * 座舱按钮的**悬停 / 按下反馈**状态机（纯函数 + 时间可注入，JVM 可测）。
 *
 * ## 为什么单独一个类
 *
 * `interactive-affordance.mdc` 要求每个按钮四样东西齐全：命中范围、悬停反馈、
 * 按下反馈、单一事件。前两样在 [CockpitControlLayout] / [CockpitControlPanelPose]，
 * 后两样在这里 —— 贴图只读这里产出的 [State]，渲染侧不再自己记"刚才按了哪个"。
 *
 * ## 三个口径
 *
 * | 口径 | 行为 |
 * | --- | --- |
 * | 悬停 | 每帧由射线 / 平台落点写一次；离开即清空 |
 * | 按下 | 动作**当帧**执行；高亮保持 [PRESS_HOLD_SECONDS]，一帧太短看不见 |
 * | 单一事件 | 同一按钮在 [PRESS_MIN_INTERVAL_SECONDS] 内只算一次按下，按住不放不连发 |
 *
 * 时间由调用方以秒注入，内部不读墙钟。
 */
class CockpitButtonAffordance(
    private val pressHoldSeconds: Double = PRESS_HOLD_SECONDS,
    private val pressMinIntervalSeconds: Double = PRESS_MIN_INTERVAL_SECONDS,
) {

    /**
     * 本帧要画的状态。
     *
     * @param hovered 被指着的按钮；`null` = 没指着
     * @param pressed 还在按下高亮里的按钮；`null` = 没有
     */
    data class State(
        val hovered: CockpitControlLayout.Button?,
        val pressed: CockpitControlLayout.Button?,
    )

    /** 当前悬停的按钮；`null` = 没指着任何按钮。 */
    var hovered: CockpitControlLayout.Button? = null
        private set

    /** 按下高亮截止时刻（秒）；`null` = 没有高亮。 */
    private var pressedUntil: Double? = null

    /** 高亮的按钮。 */
    private var pressedButton: CockpitControlLayout.Button? = null

    /** 上一帧真正记下的按下时刻（同一按钮的连发抑制）。 */
    private var lastPressSeconds: Double = Double.NEGATIVE_INFINITY

    /** 上一帧真正记下的按钮。 */
    private var lastPressButton: CockpitControlLayout.Button? = null

    /**
     * 写悬停。
     *
     * @param button 本帧被指着的按钮；`null` = 离开
     */
    fun hover(button: CockpitControlLayout.Button?) {
        hovered = button
    }

    /**
     * 记一次按下。
     *
     * @param button 被按下的按钮
     * @param nowSeconds 单调时钟（秒）
     * @return `true` = 这是一次新的按下（调用方应执行动作）；`false` = 连发抑制
     */
    fun press(button: CockpitControlLayout.Button, nowSeconds: Double): Boolean {
        val repeated =
            lastPressButton == button &&
                nowSeconds.isFinite() &&
                nowSeconds - lastPressSeconds < pressMinIntervalSeconds
        if (repeated) return false
        lastPressButton = button
        lastPressSeconds = if (nowSeconds.isFinite()) nowSeconds else 0.0
        pressedButton = button
        pressedUntil = lastPressSeconds + pressHoldSeconds
        return true
    }

    /**
     * 推进一帧，返回本帧要画的状态。
     *
     * 高亮到期后自动熄灭；悬停独立保留（手还指着就继续亮）。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    fun advance(nowSeconds: Double): State {
        val until = pressedUntil
        if (until != null && (!nowSeconds.isFinite() || nowSeconds >= until)) {
            pressedUntil = null
            pressedButton = null
        }
        return State(hovered = hovered, pressed = pressedButton)
    }

    /** 清空全部反馈（换 Stage / 释放装配）。 */
    fun reset() {
        hovered = null
        pressedUntil = null
        pressedButton = null
        lastPressButton = null
        lastPressSeconds = Double.NEGATIVE_INFINITY
    }

    companion object {

        /** 按下高亮的保持时长（秒）：用户口径约 0.12 s，一帧太短、肉眼看不见。 */
        const val PRESS_HOLD_SECONDS: Double = 0.12

        /**
         * 同一按钮两次按下的最小间隔（秒）。
         *
         * 0.15 s：平台捏合是一次一个事件，这条只拦"调试通道连发"与手抖重复；
         * 再长会让快速连点（切模式切两下）被吞掉。
         */
        const val PRESS_MIN_INTERVAL_SECONDS: Double = 0.15
    }
}
