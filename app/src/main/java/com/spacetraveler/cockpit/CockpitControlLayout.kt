package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleTier

/**
 * 座舱两件操作件后方 HUD 按钮的**几何与文案**（纯函数，绘制与命中共用）。
 *
 * ## 为什么这两组数只有一份
 *
 * 规则 `.cursor/rules/interactive-affordance.mdc` 第一条：绘制与命中必须来自同一组
 * 归一化常量，否则迟早"看得见点不中"。本类就是那一份：贴图光栅化按 [chipBounds] 画，
 * 射线 / 平台落点按 [buttonAt] 判。
 *
 * ## 摆位（相对底座根，米）
 *
 * 两个面板都**斜向上 45°**、朝玩家一侧（+Z）倾斜：玩家低头看时正面朝向眼睛。
 * 面板是底座根的**子实体**，跟着底座被自锁定搬到别处 / 转圈；命中侧每帧用底座
 * 当前位姿把同一组局部常量换算到 Stage（见 `CockpitControlPanelPose.of`）。
 *
 * ## 每块面板按**自己的**底座定净距（2026-12-09 第二轮）
 *
 * 用户要求「将 hud 贴近各自模型底座的位置，与模型之间距离 5cm 左右」。
 * 两块底座的前后深度不一样（推杆 0.268 m、摇杆 0.196 m），所以**不能共用一个
 * 局部 z**：共用要么推杆面板插进满行程握把里，要么摇杆面板离底座还有 10 cm。
 * 这里按「面板近边（倾斜后的上沿）离底座后沿 [PANEL_BASE_GAP_M]」反解中心 z：
 *
 * | 面板 | 底座后沿 | 面板中心 z | 近边净距 |
 * | --- | --- | --- | --- |
 * | 推杆 | +0.134 m | +0.212 m | 50 mm |
 * | 摇杆 | +0.098 m | +0.176 m | 50 mm |
 *
 * 推杆面板不能再近：满行程（拉到底）时握把后沿到 `z = +0.145`、冠顶到 `y = 0.200`，
 * 50 mm 净距下两者仍留 45 mm（再近就会插进握把，手也塞不进去）。
 *
 * ## 高度也贴近底座（2026-12-09 第三轮）
 *
 * 原来两块的局部 y 都是 `0.150`：侧面看面板悬在握把高度上，离底座像"浮着"
 * （用户截图反馈）。现在 `y = 0.075`，面板下沿落在甲板顶面（`0.047`），
 * 也就是"立在自己底座后侧"的那一小块牌子。
 */
object CockpitControlLayout {

    /** 两块面板（一块在推杆底座后、一块在摇杆底座后）。 */
    enum class Panel {
        /** 速度推杆后方：3 个速度按钮。 */
        THROTTLE,

        /** 飞行摇杆后方：1 个模式切换按钮。 */
        STICK,
    }

    /** 面板上的按钮。 */
    enum class Button {
        /** 速度 Min（后退方向最大速度）。 */
        SPEED_MIN,

        /** 速度 0（超巡为 0 附近抖动）。 */
        SPEED_ZERO,

        /** 速度 Max（本档最高速）。 */
        SPEED_MAX,

        /** 摇杆模式切换（转向 → 滚转 → 横移 → 转向）。 */
        STICK_MODE,
    }

    /** 两块面板**共用**的世界高度（米）：贴图同为 224 px，宽高比由各自贴图宽度决定。 */
    const val PANEL_HEIGHT_M: Float = 0.07875f

    /** 推杆面板世界宽度（米）：3 个按钮并排。 */
    const val THROTTLE_PANEL_WIDTH_M: Float = 0.270f

    /** 推杆面板世界高度（米）：与贴图 768×224 同比例（0.270 × 224/768）。 */
    const val THROTTLE_PANEL_HEIGHT_M: Float = PANEL_HEIGHT_M

    /** 摇杆面板世界宽度（米）：单个按钮。 */
    const val STICK_PANEL_WIDTH_M: Float = 0.135f

    /** 摇杆面板世界高度（米）：与推杆面板同高（贴图 384×224 同比例）。 */
    const val STICK_PANEL_HEIGHT_M: Float = PANEL_HEIGHT_M

    /** 贴图像素宽度：推杆面板（3 个按钮并排）。 */
    const val THROTTLE_TEXTURE_WIDTH_PX: Int = 768

    /** 贴图像素宽度：摇杆面板。 */
    const val STICK_TEXTURE_WIDTH_PX: Int = 384

    /** 贴图像素高度：两块面板共用（同为 224，世界高度才能相同）。 */
    const val TEXTURE_HEIGHT_PX: Int = 224

    /**
     * 面板中心离底座底面的高度（米）：两块面板同高，低头看过去是并排的一条。
     *
     * 2026-12-09 第三轮由 `0.150` 降到 **`0.075`**（用户："再放低一些，贴近底座"）。
     * 判据是**面板下沿（朝玩家那侧）与底座甲板顶面齐平**：
     * - 下沿 `y = 0.075 − 半高 × sin45 = 0.0472` ≈ 推杆甲板顶 `THROTTLE_DECK_TOP_Y_M = 0.046`、
     *   比摇杆顶板 `0.024` 高 2.3 cm；
     * - 上沿（靠底座那侧）`y = 0.1028`，正好在推杆滑架 / 摇杆壳体的高度带里，
     *   所以侧面看是"贴着自己底座立起来的一块小板"，不再悬在握把高度上。
     *
     * 再低就要压到桌面（下沿 0.047 已只剩 4.7 cm 余量），且抬头角度会变成"往脚下看"。
     */
    const val PANEL_CENTER_Y_M: Float = 0.075f

    /**
     * 推杆底座后沿（底座局部 +Z，米）。
     *
     * 资产 `tools/asset/build_flight_controls.py: THROTTLE_PLATE_Z_M = 0.268`（原点在底面中心）
     * ⇒ 后沿 `+0.134`。改底座深度必须同步改这里，否则净距会偏。
     */
    const val THROTTLE_BASE_BACK_Z_M: Float = 0.134f

    /**
     * 摇杆底座后沿（底座局部 +Z，米）。
     *
     * 资产 `STICK_PLATE_Z_M = 0.196` ⇒ 后沿 `+0.098`。摇杆底座比推杆浅 72 mm，
     * 共用同一个局部 z 会让这块面板离底座 10 cm（2026-12-09 用户反馈"太远"）。
     */
    const val STICK_BASE_BACK_Z_M: Float = 0.098f

    /**
     * 面板**近边**（倾斜后的上沿）到底座后沿的水平净距（米）。
     *
     * 用户 2026-12-09：「将 hud 贴近各自模型底座的位置，与模型之间距离 5cm 左右」。
     * 量的是面板矩形上离底座最近的那条边（45° 倾斜后就是上沿）到「底座后沿所在竖直面」
     * 的距离；不是一个斜距，所以人在侧面量出来的空隙就是 5 cm。
     */
    const val PANEL_BASE_GAP_M: Float = 0.050f

    /**
     * 某块面板的底座后沿（底座局部 +Z，米）。
     *
     * @param panel 面板
     */
    fun baseBackZ(panel: Panel): Float =
        when (panel) {
            Panel.THROTTLE -> THROTTLE_BASE_BACK_Z_M
            Panel.STICK -> STICK_BASE_BACK_Z_M
        }

    /**
     * 面板半高在 Z 方向上的投影（米）。
     *
     * 面板上方向是 `(0, sin45, −cos45)`，所以上沿比中心「往远端 + 抬高」各
     * `h/2 × cos45 = 27.8 mm`。近边净距按 Z 量，要减去这一段。
     */
    fun panelHalfHeightAlongZ(): Float = PANEL_HEIGHT_M * 0.5f * kotlin.math.cos(PANEL_TILT_RADIANS)

    /**
     * 某块面板中心在底座局部 +Z 的偏移（米）。
     *
     * 由「底座后沿 + 近边净距 + 半高投影」反解：两块底座深度不同 ⇒ 两个 z 也不同
     * （推杆 `0.134 + 0.05 + 0.028 = 0.212`、摇杆 `0.098 + 0.05 + 0.028 = 0.176`）。
     * 绘制（[com.spacetraveler.cockpit.adapter.panel.CockpitControlPanelRig]）与命中
     * （[CockpitControlPanelPose.of]）都调这里，不许各自写死。
     *
     * @param panel 面板
     */
    fun panelCenterZ(panel: Panel): Float = baseBackZ(panel) + PANEL_BASE_GAP_M + panelHalfHeightAlongZ()

    /** 面板倾斜角（弧度）：45°，面斜向上、朝玩家。 */
    val PANEL_TILT_RADIANS: Float = (Math.PI / 4.0).toFloat()

    /** 面板**正面朝向**（底座局部，指向玩家一侧 + 上）：`(0, cos45, sin45)`。 */
    val PANEL_TO_EYE_LOCAL: com.spacetraveler.math.Vec3 =
        com.spacetraveler.math.Vec3(0f, kotlin.math.cos(PANEL_TILT_RADIANS), kotlin.math.sin(PANEL_TILT_RADIANS))

    /** 面板**上方向**（底座局部，上 + 远端）：`(0, sin45, −cos45)`。 */
    val PANEL_UP_LOCAL: com.spacetraveler.math.Vec3 =
        com.spacetraveler.math.Vec3(0f, kotlin.math.sin(PANEL_TILT_RADIANS), -kotlin.math.cos(PANEL_TILT_RADIANS))

    /** 芯片外边距（归一化 u）。 */
    private const val PADDING_U = 0.02f

    /** 芯片之间的间隙（归一化 u）。 */
    private const val GAP_U = 0.02f

    /** 芯片上边（归一化 v）。 */
    private const val CHIP_TOP_V = 0.10f

    /** 芯片下边（归一化 v）。 */
    private const val CHIP_BOTTOM_V = 0.90f

    /** 一块芯片在面板 UV 里的矩形（`u0..u1` × `v0..v1`，均 0..1）。 */
    data class ChipBounds(val u0: Float, val u1: Float, val v0: Float, val v1: Float) {
        /** 中心 u（绘制文字用）。 */
        val centerU: Float get() = (u0 + u1) * 0.5f

        /** 中心 v。 */
        val centerV: Float get() = (v0 + v1) * 0.5f
    }

    /**
     * 某块面板上一枚按钮的芯片矩形（绘制与命中同一份）。
     *
     * @param panel 面板
     * @param button 按钮；不属于该面板时返回 `null`
     */
    fun chipBounds(panel: Panel, button: Button): ChipBounds? {
        if (panel == Panel.STICK) {
            if (button != Button.STICK_MODE) return null
            return ChipBounds(u0 = PADDING_U, u1 = 1f - PADDING_U, v0 = CHIP_TOP_V, v1 = CHIP_BOTTOM_V)
        }
        val index =
            when (button) {
                Button.SPEED_MIN -> 0
                Button.SPEED_ZERO -> 1
                Button.SPEED_MAX -> 2
                Button.STICK_MODE -> return null
            }
        val width = (1f - 2f * PADDING_U - 2f * GAP_U) / 3f
        val u0 = PADDING_U + index * (width + GAP_U)
        return ChipBounds(u0 = u0, u1 = u0 + width, v0 = CHIP_TOP_V, v1 = CHIP_BOTTOM_V)
    }

    /** 该面板上的按钮顺序（绘制顺序 = 命中顺序）。 */
    fun buttonsOf(panel: Panel): List<Button> =
        when (panel) {
            Panel.THROTTLE -> listOf(Button.SPEED_MIN, Button.SPEED_ZERO, Button.SPEED_MAX)
            Panel.STICK -> listOf(Button.STICK_MODE)
        }

    /**
     * 面板 UV → 按钮。
     *
     * @param panel 面板
     * @param u 横向归一化（左 0 → 右 1）
     * @param v 纵向归一化（上 0 → 下 1）
     * @return 落在某枚芯片上时返回它；落在缝隙 / 面板外返回 `null`
     */
    fun buttonAt(panel: Panel, u: Float, v: Float): Button? {
        if (!u.isFinite() || !v.isFinite()) return null
        if (v < CHIP_TOP_V || v > CHIP_BOTTOM_V) return null
        return buttonsOf(panel).firstOrNull { button ->
            val bounds = chipBounds(panel, button) ?: return@firstOrNull false
            u >= bounds.u0 && u <= bounds.u1
        }
    }

    /**
     * 按钮在当前档位是否可用（置灰态与动作一起由这里判，避免两处漂移）。
     *
     * @param button 按钮
     * @param tier 当前档位
     */
    fun enabled(button: Button, tier: ThrottleTier): Boolean =
        when (button) {
            Button.SPEED_MAX, Button.STICK_MODE -> true
            Button.SPEED_MIN, Button.SPEED_ZERO -> !tier.isJump
        }

    /**
     * 按钮上的文案。
     *
     * @param button 按钮
     * @param mode 摇杆当前模式（只影响 [Button.STICK_MODE] 的文案）
     */
    fun label(button: Button, mode: CockpitStickMode): String =
        when (button) {
            Button.SPEED_MIN -> "速度Min"
            Button.SPEED_ZERO -> "速度0"
            Button.SPEED_MAX -> "速度Max"
            Button.STICK_MODE -> mode.labelZh
        }
}
