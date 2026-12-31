package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3

/**
 * 座舱操作件的**输入编排**（推杆卡位 + 速度按钮 + 摇杆模式 + 按钮反馈）。
 *
 * ## 它替组合根承担什么
 *
 * 组合根（`tablet/PortholeEditorHost`）有结构规模预算，每加一个 `var` 都要一次有理由的决定。
 * 这几样状态彼此相关、又都能在 JVM 里逐帧重放，所以收成一个类，
 * 组合根只多一个 `val`，不再多六个字段。
 *
 * ## 一帧的权威顺序
 *
 * ```
 * 手位 → 匀速追随 ┐
 * 按钮命令的杆位 ─┼→ 取一个"指令杆位" → ThrottleLeverGate（卡位 / 震动 / 自动回零）
 * 外部改动（平板）─┘                     ↓
 *                                    写回 FlightControl ← 本类输出 lever
 * ```
 *
 * 按钮**永远只是给出目标杆位**，卡位与自动回零仍由闸决定 —— 否则"点速度 0"会瞬移，
 * 越界档卡顿也形同不存在（用户 2026-12-09 第 1、2 条）。
 *
 * ## 摇杆模式的输出
 *
 * 模式只改变"两路物理输入接到哪几个飞行轴"（[CockpitStickMapping]）。
 * 没有手抓摇杆时返回 `null`，让组合根继续让平板 / 指令驱动，不抢输入。
 */
class CockpitControlDeck(
    private val gate: ThrottleLeverGate = ThrottleLeverGate(),
    private val speed: CockpitSpeedCommand = CockpitSpeedCommand(),
    private val shaker: CockpitThrottleShaker = CockpitThrottleShaker(),
    private val affordance: CockpitButtonAffordance = CockpitButtonAffordance(),
) {

    /** 当前摇杆模式（点一次模式按钮切一次：转向 → 滚转 → 横移 → 转向）。 */
    var stickMode: CockpitStickMode = CockpitStickMode.TURN
        private set

    /**
     * 切模式过渡的**旧**模式；`null` = 不在过渡。
     *
     * 只在这里保留一次，`step` 算出混合比例用完就过期（[CockpitStickMapping.MODE_BLEND_SECONDS]）。
     */
    private var modeBlendFrom: CockpitStickMode? = null

    /** 切模式那一刻的单调时钟（秒），用来算混合比例。 */
    private var modeBlendStartSeconds: Double = 0.0

    /** 松手只停杆，实际速度仍要追到杆位。平板、航线等接管时退出。 */
    private var cockpitThrottle = false

    /** 退到低速后的同一次下拉不能再次把回中的杆拉成倒车。 */
    private var returningFromDownshift = false

    /**
     * 一帧的输出。
     *
     * @param lever 本帧**实际**杆位 `0..1`（已过卡位闸；组合根写回 `FlightControl`）
     * @param shakeM 推杆模型的局部震动偏移（米；`0` = 不震）
     * @param channels 摇杆输入接到的飞行通道；`null` = 本帧没有手在推摇杆
     *（组合根据此把 `MANUAL` 源整个让出 —— "松手"只有这一个表达，不再另发旗标）
     * @param modeBlendFrom 切模式过渡里的旧模式；`null` = 不在过渡
     * @param modeBlendAmount 过渡比例 `0..1`（`1` = 已经是新模式）
     * @param visual 按钮面本帧要画的视觉状态
     *
     * 过渡比例**不放进** [CockpitControlVisual]：那张贴图以整个 `visual` 为 key，
     * 放进去会每帧重画 768×224（模拟器上一次约 0.8 s，见 KB C50）。
     */
    data class Step(
        val lever: Float,
        val shakeM: Vec3,
        val shaking: Boolean,
        val channels: CockpitStickChannels?,
        val modeBlendFrom: CockpitStickMode? = null,
        val modeBlendAmount: Float = 1f,
        val visual: CockpitControlVisual,
        /** 动力学追随的刻度，退档制动和回中时与机械杆位分开。null 表示外部控制。 */
        val speedLever: Float? = null,
        val manualThrottle: Boolean = false,
    )

    /**
     * 写悬停（射线 / 平台落点每帧一次；`null` = 离开按钮）。
     *
     * @param button 被指着的按钮
     */
    fun hover(button: Button?) = affordance.hover(button)

    /** 两种输入共用提示，独立于按钮高亮的防连击时间。 */
    internal val hints = CockpitControlHints()

    /** 收起座舱后也须逐帧推完已经接收的速度命令。 */
    internal val hasSpeedTarget: Boolean get() = speed.active != null

    /** 收起期间平板和航线都可能改变杆位。首次按键要从实杆起步，机械闸计时照常。 */
    internal fun syncIdleLever(external: Float) {
        if (!hasSpeedTarget && gate.phase == ThrottleLeverGate.Phase.FREE &&
            kotlin.math.abs(external - gate.position) > EXTERNAL_SYNC_EPSILON) gate.snapTo(external)
    }

    /** 开始航线时清除先前速度按钮的余程及卡位。后续手动操作仍有优先权。 */
    fun beginAutopilot(lever: Float) {
        speed.cancel()
        gate.snapTo(lever)
        cockpitThrottle = false
        returningFromDownshift = false
    }

    /**
     * 处理一次按钮按下。
     *
     * @param panel 按钮所在面板
     * @param button 按钮
     * @param tier 当前档位（决定速度按钮可不可用）
     * @param nowSeconds 单调时钟（秒）
     * @return 一行动作读数（供日志）；被置灰 / 连发抑制时返回 `null`
     */
    fun press(panel: Panel, button: Button, tier: ThrottleTier, nowSeconds: Double): String? {
        if (button !in CockpitControlLayout.buttonsOf(panel)) {
            // 面板与按钮必须对得上：否则一个"摇杆面板上的新按钮"会被旧的 `panel == STICK`
            // 判据一律当成模式键（2026-12-09 审查 R6）。
            return "座舱按钮：${panel} 面板上没有 $button（忽略）"
        }
        hints.speedAttempt(button, tier, nowSeconds)
        if (!CockpitControlLayout.enabled(button, tier)) {
            // 置灰按钮不执行、也不给按下高亮：它已经用低对比 + 细描边表达了"不可用"
            return "座舱按钮：${CockpitControlLayout.label(button, stickMode)} 在当前档位不可用（置灰）"
        }
        if (!affordance.press(button, nowSeconds)) return null
        if (button == Button.STICK_MODE) {
            // 记下旧模式 + 起点：这一帧之后 0.25 s 内按比例交叉渐变到新映射
            // （满杆切模式时飞行轴不再瞬跳，见审查 R5）。
            cycleMode(nowSeconds)
            return "座舱按钮：摇杆模式 → ${stickMode.labelZh}"
        }
        val speedButton =
            when (button) {
                Button.SPEED_MIN -> CockpitSpeedCommand.Button.MIN
                Button.SPEED_ZERO -> CockpitSpeedCommand.Button.ZERO
                Button.SPEED_MAX -> CockpitSpeedCommand.Button.MAX
                Button.STICK_MODE -> null
            } ?: return null
        val accepted = speed.activate(speedButton, tier)
        return if (accepted) {
            "座舱按钮：${CockpitControlLayout.label(button, stickMode)} → 推杆滑向目标位"
        } else {
            "座舱按钮：${CockpitControlLayout.label(button, stickMode)} 被拒绝（当前档位不可用）"
        }
    }

    /**
     * 调试：直接写摇杆模式（`cockpit mode <turn|roll|strafe>`）。
     *
     * 只写这一份状态，轴映射与模型偏折仍走 [step] 里的产品代码 ——
     * 模式按钮是倾斜实体面，模拟器的静态射线按不到（KB C37），
     * 没有这条入口就验不到"滚转 / 横移模式下实体杆怎么偏"。
     *
     * @param mode 目标模式
     * @return 一行读数
     */
    /** One hardware A edge and the cockpit mode button share the same transition. */
    fun cycleMode(nowSeconds: Double) {
        modeBlendFrom = stickMode
        modeBlendStartSeconds = nowSeconds
        stickMode = stickMode.next()
    }

    fun setStickMode(mode: CockpitStickMode): String {
        stickMode = mode
        return "座舱：摇杆模式 ← ${mode.labelZh}（调试，轴映射与模型偏折仍走产品代码）"
    }

    /**
     * 推进一帧。
     *
     * @param handLever 手在滑轨上投影的目标杆位 `0..1`；`null` = 没有手抓
     * @param handStickPitch 手推摇杆的前后输入 `-1..1`（+1 = 回拉）；`null` = 没有手推
     * @param handStickYaw 手推摇杆的左右输入 `-1..1`（+1 = 右推）
     * @param tier 当前档位
     * @param externalLever 组合根读到的 `FlightControl` 当前杆位（平板 / 航线改过它）
     * @param nowSeconds 单调时钟（秒）
     * @param deltaSeconds 帧间隔（秒）
     */
    fun step(
        handLever: Float?,
        handStickPitch: Float?,
        handStickYaw: Float?,
        tier: ThrottleTier,
        externalLever: Float,
        nowSeconds: Double,
        deltaSeconds: Float,
        autopilot: Boolean = false,
    ): Step {
        if (handLever == null || handLever >= ThrottleLever.ZERO_SPEED_POSITION) {
            returningFromDownshift = false
        } else if (tier == ThrottleTier.SUBLIGHT && ThrottleLever.isInDownshiftZone(gate.position)) {
            returningFromDownshift = true
        }
        val desired =
            when {
                handLever != null -> {
                    // 手抓推杆 = 手动接管：按钮命令立刻作废
                    speed.cancel()
                    if (returningFromDownshift) ThrottleLever.ZERO_SPEED_POSITION
                    else ThrottleTravel.follow(gate.position, handLever, deltaSeconds)
                }
                else -> speed.nextDesired(gate.position, tier, nowSeconds, deltaSeconds)
            }
        val followingPilot = autopilot && desired == null && handStickPitch == null
        if (followingPilot) {
            // 机械杆跟随飞控已提交的杆位，不再用手动卡位和速度刻度反写飞控。
            gate.snapTo(externalLever)
            cockpitThrottle = false
        }
        if (desired != null) cockpitThrottle = true
        // 外部改动（平板滑条 / 航线复位）在闸空闲时同步进来；闸正在卡位时以闸为准
        if (desired == null && gate.phase == ThrottleLeverGate.Phase.FREE) {
            if (kotlin.math.abs(externalLever - gate.position) > EXTERNAL_SYNC_EPSILON) {
                gate.snapTo(externalLever)
                cockpitThrottle = false
            }
        }
        val out = gate.step(desired, tier, deltaSeconds)
        hints.manualLever(handLever, out.position, out.phase, tier, nowSeconds)
        // 从中低速急拉时，单靠迟滞仍会在卡位等待期间倒车。只有手明确拉入 DN 才限制反推。
        val braking = tier == ThrottleTier.SUPERCRUISE && handLever != null &&
            ThrottleLever.isDownshiftRequested(tier, handLever)
        val speedLever = when {
            out.phase == ThrottleLeverGate.Phase.RETURN_TO_ZERO -> ThrottleLever.ZERO_SPEED_POSITION
            braking -> out.position.coerceAtLeast(ThrottleLever.ZERO_SPEED_POSITION)
            cockpitThrottle -> out.position
            else -> null
        }
        val shakeM = shaker.advance(out.shake, deltaSeconds)

        val driving = handStickPitch != null
        val blendAmount =
            if (modeBlendFrom == null) {
                1f
            } else {
                CockpitStickMapping.modeBlendAmount(nowSeconds - modeBlendStartSeconds)
            }
        val blending = modeBlendFrom != null && blendAmount < 1f
        val fromMode = modeBlendFrom
        if (!blending) modeBlendFrom = null
        val channels =
            if (driving) {
                val pitch = handStickPitch ?: 0f
                val lateral = handStickYaw ?: 0f
                hints.manualStick(stickMode, pitch, lateral, tier, nowSeconds)
                val target = CockpitStickMapping.channels(stickMode, pitch, lateral)
                if (fromMode == null) {
                    target
                } else {
                    // 切模式过渡：同一份手输入分别按新旧模式换算，再按比例混合
                    // （加权平均，不会超过满舵）。只混合 0.25 s，玩家看得见"从转向变成滚转"。
                    CockpitStickMapping.blend(
                        from = CockpitStickMapping.channels(fromMode, pitch, lateral),
                        to = target,
                        amount = blendAmount,
                    )
                }
            } else {
                null
            }

        val state = affordance.advance(nowSeconds)
        val enabled =
            buildSet {
                for (panel in Panel.entries) {
                    for (button in CockpitControlLayout.buttonsOf(panel)) {
                        if (CockpitControlLayout.enabled(button, tier)) add(button)
                    }
                }
            }
        return Step(
            lever = out.position,
            speedLever = speedLever,
            manualThrottle = desired != null,
            shakeM = shakeM,
            shaking = out.shake > 0f,
            channels = channels,
            modeBlendFrom = fromMode.takeIf { blending && !followingPilot },
            modeBlendAmount = if (blending) blendAmount else 1f,
            visual =
                CockpitControlVisual(
                    hovered = state.hovered,
                    pressed = state.pressed,
                    enabled = enabled,
                    mode = if (followingPilot) CockpitStickMode.TURN else stickMode,
                ),
        )
    }

    /** 复位（换 Stage / 释放装配）。 */
    fun reset() {
        cockpitThrottle = false
        returningFromDownshift = false
        gate.reset()
        speed.cancel()
        shaker.reset()
        affordance.reset()
        hints.clear()
        stickMode = CockpitStickMode.TURN
        modeBlendFrom = null
        modeBlendStartSeconds = 0.0
    }

    companion object {

        /**
         * 外部杆位与闸内杆位的同步阈值（杆位）。
         *
         * 1e-3 × 140 mm = 0.14 mm：小于这个差值是浮点噪声，反复 snapTo 会把卡位计时清掉。
         */
        const val EXTERNAL_SYNC_EPSILON: Float = 0.001f
    }
}
