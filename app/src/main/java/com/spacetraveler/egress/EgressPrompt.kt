package com.spacetraveler.egress

/**
 * 视野中央 HUD 弹窗要问的那一件事。
 *
 * 舱内圆形出舱盖与地表的回舱光束用的是**同一种弹窗**，只是文案与触发半径不同；
 * 把它收成一个枚举，是为了让"弹窗状态机"与"圆形盖 / 光束"各自只有一个实现。
 */
enum class EgressPromptKind {
    /** 没有弹窗。 */
    NONE,

    /** 舱内：站进出舱盖，问"是否出舱登陆？"。 */
    EGRESS,

    /** 地表：走进飞船尾部光束，问"是否返回驾驶舱？"。 */
    BOARD,
}

/** 弹窗里唯一的按钮。取消不靠按钮，靠离开触发范围（用户 2026-12-11 要求）。 */
enum class EgressPromptButton {
    /** 确认出舱或回舱。 */
    CONFIRM,
}

/**
 * 本帧弹窗的状态（纯数据）。
 *
 * @param kind 问的是哪一件事；[EgressPromptKind.NONE] = 不显示
 * @param visible 本帧是否显示（带迟滞；走进边缘不会闪）
 * @param distanceM 玩家（头部水平投影）到触发中心的距离（米）
 */
data class EgressPromptDecision(
    val kind: EgressPromptKind,
    val visible: Boolean,
    val distanceM: Double,
)

/**
 * 视野中央确认弹窗的**纯状态机**（零 SDK、零 Android，JVM 可测）。
 *
 * ## 为什么要有迟滞
 *
 * "站在 0.45 m 以内"如果做成单阈值，玩家站在 0.449 / 0.451 之间时弹窗会逐帧闪；
 * 而弹窗一闪，旁边的手柄射线就会点到"刚刚还在、下一帧没了"的按钮。
 *
 * 进入 / 退出用两个半径：
 *
 * | 弹窗 | 显示 | 隐藏 |
 * | --- | --- | --- |
 * | 出舱 | ≤ 0.45 m | > 0.51 m |
 * | 回舱 | ≤ 0.55 m | > 0.60 m |
 *
 * 更新（2026-12-11）：传送出口换成 1 m 见方的 GLB 台子（水平最大半径 0.506 m），
 * 弹窗的退出半径改成**台子边缘** 0.51 m —— 用户要求"站在此传送出口范围内才有，
 * 出此范围即消失"。回舱光圈外沿 0.60 m，进入半径收 5 cm 做迟滞。
 *
 * 2026-12-11 同一轮起，弹窗**只剩一个「确认」按钮**：取消方式只有玩家离开
 * 传送出口 / 光柱范围，不再有「取消」按钮。
 *
 * ## 不做什么
 *
 * 不做计时（弹窗没有自动消失）、不做"看一眼就确认"（确认必须是一次显式点击），
 * 也不认识 Stage —— 只回答"这一帧该不该显示"。
 */
object EgressPrompt {

    /** 出舱弹窗的进入半径（米）：站在台子内圈（半径 0.45 m）就显示。 */
    const val EGRESS_ENTER_RADIUS_M: Double = 0.45

    /** 出舱弹窗的退出半径（米）= 台子水平最大半径 0.506 m，取 0.51 m。 */
    const val EGRESS_EXIT_RADIUS_M: Double = 0.51

    /** 回舱弹窗的进入半径（米）：比光圈外沿 0.60 m 收 5 cm 做迟滞。 */
    const val BOARD_ENTER_RADIUS_M: Double = 0.55

    /** 回舱弹窗的退出半径（米）= 地面光圈外沿 0.60 m。 */
    const val BOARD_EXIT_RADIUS_M: Double = 0.60

    /**
     * 算本帧弹窗该不该显示。
     *
     * @param kind 哪一件事；[EgressPromptKind.NONE] = 无论距离都不显示
     * @param distanceM 玩家到头心触发中心的水平距离（米）；`NaN` / 负值按"不在范围"处理
     * @param wasVisible 上一帧是否已经显示（决定用进入还是退出半径）
     * @return 带迟滞的结论
     */
    fun update(
        kind: EgressPromptKind,
        distanceM: Double,
        wasVisible: Boolean,
    ): EgressPromptDecision {
        val enterRadius: Double
        val exitRadius: Double
        when (kind) {
            EgressPromptKind.NONE -> return EgressPromptDecision(kind, visible = false, distanceM = distanceM)
            EgressPromptKind.EGRESS -> {
                enterRadius = EGRESS_ENTER_RADIUS_M
                exitRadius = EGRESS_EXIT_RADIUS_M
            }
            EgressPromptKind.BOARD -> {
                enterRadius = BOARD_ENTER_RADIUS_M
                exitRadius = BOARD_EXIT_RADIUS_M
            }
        }
        // NaN 一定不满足 `<=`，这里仍显式写出，避免以后有人把它改成 `!(x > y)` 的写法
        if (!distanceM.isFinite() || distanceM < 0.0) {
            return EgressPromptDecision(kind, visible = false, distanceM = distanceM)
        }
        val visible = if (wasVisible) distanceM <= exitRadius else distanceM <= enterRadius
        return EgressPromptDecision(kind, visible = visible, distanceM = distanceM)
    }

    /**
     * 弹窗面板上的归一化落点 → 按到了哪个按钮。
     *
     * 版面（与 [EgressPromptRasterizer] 的绘制同一条口径）：
     *
     * ```text
     * ┌──────────────────────────────┐
     * │ 标题 / 说明                    │  v < 0.60
     * │      ┌──────────────┐         │
     * │      │     确认      │         │  0.60 ≤ v ≤ 0.90
     * │      └──────────────┘         │
     * └──────────────────────────────┘
     * ```
     *
     * 2026-12-11 起只有一个居中按钮：取消方式改成"离开触发范围"，
     * 所以没有"想取消却点成确认"的缝了。
     *
     * @param u 面板归一化横坐标（从左到右 0..1）
     * @param v 面板归一化纵坐标（从上到下 0..1）
     * @return 命中的按钮；落在标题区 / 边距 / 面板外时 `null`（= 这一次点击不算数）
     */
    fun buttonAt(u: Float, v: Float): EgressPromptButton? {
        if (u !in BUTTON_LEFT_U..BUTTON_RIGHT_U) return null
        if (v < BUTTON_TOP_V || v > BUTTON_BOTTOM_V) return null
        return EgressPromptButton.CONFIRM
    }

    /** 按钮行的上沿（归一化 v）。 */
    const val BUTTON_TOP_V: Float = 0.60f

    /** 按钮行的下沿（归一化 v）。 */
    const val BUTTON_BOTTOM_V: Float = 0.90f

    /** 居中按钮的左沿（归一化 u）：48% 宽，两侧各留 26%。 */
    const val BUTTON_LEFT_U: Float = 0.26f

    /** 居中按钮的右沿（归一化 u）。 */
    const val BUTTON_RIGHT_U: Float = 0.74f

    /** 面板物理宽度（米）：0.56 m 在 0.90 m 处约 34° 宽，标题与单个「确认」按钮都放得下。 */
    const val PANEL_WIDTH_M: Float = 0.56f

    /** 面板物理高度（米）：按贴图 512×256 的比例。 */
    const val PANEL_HEIGHT_M: Float = 0.28f

    /** 面板中心到眼睛的距离（米）：比 HUD 四屏（1.15 m）近，明确"这是要你现在回答的"。 */
    const val PANEL_DISTANCE_M: Float = 0.90f

    /** 弹窗标题（产品文案）。 */
    fun titleOf(kind: EgressPromptKind): String =
        when (kind) {
            EgressPromptKind.NONE -> ""
            EgressPromptKind.EGRESS -> "是否出舱登陆？"
            EgressPromptKind.BOARD -> "是否返回驾驶舱？"
        }

    /** 弹窗副标题（说明按什么离开）。 */
    fun hintOf(kind: EgressPromptKind): String =
        when (kind) {
            EgressPromptKind.NONE -> ""
            EgressPromptKind.EGRESS -> "确认后进入天体世界；离开台子即取消"
            EgressPromptKind.BOARD -> "确认后返回飞船驾驶舱；离开光圈即取消"
        }
}
