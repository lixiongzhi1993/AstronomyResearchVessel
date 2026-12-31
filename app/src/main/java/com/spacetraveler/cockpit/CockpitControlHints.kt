package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import kotlin.math.abs

/** 只描述未生效的操作。跃迁的速度按钮和全停、手动退档是不同指令。 */
internal enum class ControlHint(private val zh: String, private val en: String) {
    CRUISE_ZERO("巡航无0速度", "No zero speed in cruise"),
    JUMP_ZERO("跃迁中速度0不可用", "Speed 0 unavailable in jump"),
    JUMP_MIN("跃迁中Min不可用", "Min unavailable in jump"),
    LOWEST_TIER("已是最低档", "Already in lowest gear"),
    JUMP_TURN("跃迁中无法转向", "Cannot turn during jump"),
    JUMP_ROLL("跃迁中无法滚转", "Cannot roll during jump"),
    JUMP_STRAFE("跃迁中无法平移", "Cannot strafe during jump");

    /** 查阅时选语言，切换语言不延长显示。 */
    fun label(english: Boolean): String = if (english) en else zh
}

/**
 * 同一动作在实体杆和手柄上共享时钟。只接受玩家输入，自动驾驶、动画回弹和速度 0
 * 的常驻抖动不能续期。时间为宿主单调秒数，不受飞行时间倍率或帧率影响。
 */
internal class CockpitControlHints {
    /** 两个通道分别计时，同一通道的最新原因覆盖前一个。 */
    private class Notice {
        private var last: ControlHint? = null
        private var since = Double.NaN

        fun refresh(message: ControlHint, now: Double) {
            if (!now.isFinite()) return
            last = message
            since = now
        }

        fun active(now: Double): ControlHint? =
            if (now >= since && now < since + VISIBLE_SECONDS) last else null

        fun clear() {
            last = null
            since = Double.NaN
        }
    }

    private val speed = Notice()
    private val steering = Notice()
    private var atCenterSince = Double.NaN
    private var pressedPanelButton: Button? = null

    /** 已命中的面板长按才续期。只看向按钮、捏着别处再移入或松手均不能触发。 */
    fun panelHold(tap: Button?, hover: Button?, pinching: Boolean, tier: ThrottleTier, now: Double) {
        if (tap != null) pressedPanelButton = tap
        if (!pinching || pressedPanelButton != hover) pressedPanelButton = null
        pressedPanelButton?.let { speedAttempt(it, tier, now) }
    }

    /** 点击、长按、面板置灰时的点击都从这里判断。 */
    fun speedAttempt(button: Button, tier: ThrottleTier, now: Double) {
        when {
            button == Button.SPEED_ZERO && tier == ThrottleTier.SUPERCRUISE ->
                speed.refresh(ControlHint.CRUISE_ZERO, now)
            button == Button.SPEED_ZERO && tier.isJump -> speed.refresh(ControlHint.JUMP_ZERO, now)
            button == Button.SPEED_MIN && tier.isJump -> speed.refresh(ControlHint.JUMP_MIN, now)
        }
    }

    /** 只看真实的操纵量。掠过中位、正常退档、自动滑杆和静置不产生提示。 */
    fun manualLever(
        target: Float?, position: Float, phase: ThrottleLeverGate.Phase, tier: ThrottleTier, now: Double,
    ) {
        if (target != null && phase == ThrottleLeverGate.Phase.DOWNSHIFT_BLOCKED) {
            speed.refresh(ControlHint.LOWEST_TIER, now)
        }
        if (tier != ThrottleTier.SUPERCRUISE || target == null ||
            abs(target - ThrottleLever.ZERO_SPEED_POSITION) > CENTER_EPSILON ||
            abs(position - ThrottleLever.ZERO_SPEED_POSITION) > CENTER_EPSILON) {
            atCenterSince = Double.NaN
            return
        }
        if (!atCenterSince.isFinite()) atCenterSince = now
        if (now - atCenterSince >= CENTER_DWELL_SECONDS) speed.refresh(ControlHint.CRUISE_ZERO, now)
    }

    /** 轴值已通过各自输入设备的死区。滚转模式的纵轴仍是俯仰。 */
    fun manualStick(mode: CockpitStickMode, pitch: Float, lateral: Float, tier: ThrottleTier, now: Double) {
        if (!tier.isJump || !pitch.isFinite() || !lateral.isFinite() || (pitch == 0f && lateral == 0f)) return
        val reason = when {
            mode == CockpitStickMode.STRAFE -> ControlHint.JUMP_STRAFE
            mode == CockpitStickMode.ROLL && abs(lateral) > abs(pitch) -> ControlHint.JUMP_ROLL
            else -> ControlHint.JUMP_TURN
        }
        steering.refresh(reason, now)
    }

    /** 实体杆和手柄在同一帧用同一时刻查询，查询本身不续期。 */
    fun throttle(now: Double): ControlHint? = speed.active(now)
    fun stick(now: Double): ControlHint? = steering.active(now)

    /** 进入 Windows、重置座舱时清除旧提示。 */
    fun clear() {
        speed.clear()
        steering.clear()
        pressedPanelButton = null
        atCenterSince = Double.NaN
    }

    private companion object {
        const val VISIBLE_SECONDS = 5.0
        // 居中约 ±1 mm，短暂停留过滤从前进到后退的正常滑动。
        const val CENTER_EPSILON = .007f
        const val CENTER_DWELL_SECONDS = .25
    }
}
