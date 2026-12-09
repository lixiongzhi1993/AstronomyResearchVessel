package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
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
 * 手抓推杆的杆位 ─┐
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

    /** 上一帧是否在驱动摇杆（松手那帧要写回 0，否则输入停在最后的值上）。 */
    private var wasDrivingStick: Boolean = false

    /**
     * 一帧的输出。
     *
     * @param lever 本帧**实际**杆位 `0..1`（已过卡位闸；组合根写回 `FlightControl`）
     * @param shakeM 推杆模型的局部震动偏移（米；`0` = 不震）
     * @param channels 摇杆输入接到的飞行通道；`null` = 本帧没有手在推摇杆
     * @param stickZeroed 本帧刚松开摇杆：组合根必须把所有转向 / 平移轴写回 `0`
     * @param visual 按钮面本帧要画的视觉状态
     */
    data class Step(
        val lever: Float,
        val shakeM: Vec3,
        val channels: CockpitStickChannels?,
        val stickZeroed: Boolean,
        val visual: CockpitControlVisual,
    )

    /**
     * 写悬停（射线 / 平台落点每帧一次；`null` = 离开按钮）。
     *
     * @param button 被指着的按钮
     */
    fun hover(button: Button?) = affordance.hover(button)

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
        if (!CockpitControlLayout.enabled(button, tier)) {
            // 置灰按钮不执行、也不给按下高亮：它已经用低对比 + 细描边表达了"不可用"
            return "座舱按钮：${CockpitControlLayout.label(button, stickMode)} 在当前档位不可用（置灰）"
        }
        if (!affordance.press(button, nowSeconds)) return null
        if (panel == Panel.STICK || button == Button.STICK_MODE) {
            stickMode = stickMode.next()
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
     * 推进一帧。
     *
     * @param handLever 手抓推杆给出的杆位 `0..1`；`null` = 没有手抓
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
    ): Step {
        val desired =
            when {
                handLever != null -> {
                    // 手抓推杆 = 手动接管：按钮命令立刻作废
                    speed.cancel()
                    handLever.coerceIn(0f, 1f)
                }
                else -> speed.nextDesired(gate.position, tier, nowSeconds, deltaSeconds)
            }
        // 外部改动（平板滑条 / 航线复位）在闸空闲时同步进来；闸正在卡位时以闸为准
        if (desired == null && gate.phase == ThrottleLeverGate.Phase.FREE) {
            if (kotlin.math.abs(externalLever - gate.position) > EXTERNAL_SYNC_EPSILON) {
                gate.snapTo(externalLever)
            }
        }
        val out = gate.step(desired, tier, deltaSeconds)
        val shakeM = shaker.advance(out.shake, deltaSeconds)

        val driving = handStickPitch != null
        val channels =
            if (driving) {
                CockpitStickMapping.channels(stickMode, handStickPitch ?: 0f, handStickYaw ?: 0f)
            } else {
                null
            }
        val zeroed = wasDrivingStick && !driving
        wasDrivingStick = driving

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
            shakeM = shakeM,
            channels = channels,
            stickZeroed = zeroed,
            visual =
                CockpitControlVisual(
                    hovered = state.hovered,
                    pressed = state.pressed,
                    enabled = enabled,
                    mode = stickMode,
                ),
        )
    }

    /** 复位（换 Stage / 释放装配）。 */
    fun reset() {
        gate.reset()
        speed.cancel()
        shaker.reset()
        affordance.reset()
        stickMode = CockpitStickMode.TURN
        wasDrivingStick = false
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
