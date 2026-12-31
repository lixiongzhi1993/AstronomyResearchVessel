package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.ThrottleStroke
import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.interaction.SpeedKey
import kotlin.math.abs

/** A spring-centred thumbstick moves the non-returning lever. Release keeps its last position. */
internal fun PadFrame.leverTarget(current: Float, dt: Float): Float? {
    val input = leftForward
    if (input == 0f || !dt.isFinite() || dt <= 0f || !current.isFinite()) return null
    val delta = dt.coerceAtMost(.10f) * abs(input)
    val high = ThrottleLever.TRAVEL_ZONE_END
    val low = ThrottleLever.DOWNSHIFT_ZONE_END
    // End zones must still pass through CockpitControlDeck and ThrottleLeverGate for dwell and downshift.
    if (current >= high && input > 0f) return 1f
    if (current <= low && input < 0f) return 0f
    if (current > high && input < 0f) return high
    if (current < low && input > 0f) return low
    return ThrottleStroke.advance(current, if (input > 0f) high else low, delta).coerceIn(low, high)
}

/** 手柄键直接复用实体面板对应的按钮。 */
internal fun SpeedKey.speedButton(): CockpitControlLayout.Button = when (this) {
    SpeedKey.Y -> CockpitControlLayout.Button.SPEED_MAX
    SpeedKey.X -> CockpitControlLayout.Button.SPEED_MIN
    SpeedKey.B -> CockpitControlLayout.Button.SPEED_ZERO
}

/** 左右手柄上的固定按键标签和当前摇杆模式。 */
internal data class ControllerLegends(
    val throttleUp: String,
    val throttleDown: String,
    val forward: String,
    val back: String,
    val left: String,
    val right: String,
    val mode: String,
    val speedMax: String,
    val speedMin: String,
    val speedZero: String,
)

/** Project the existing mode, including a mode change made by pressing the physical cockpit panel. */
internal fun controllerLegends(
    english: Boolean, mode: CockpitStickMode, tier: ThrottleTier, lever: Float,
): ControllerLegends {
    fun text(zh: String, en: String) = if (english) en else zh
    val forward = when {
        lever >= ThrottleLever.TRAVEL_ZONE_END -> text("无限加速档", "Overdrive")
        else -> text("加速", "Accelerate")
    }
    val back = when {
        ThrottleLever.isOverdrive(lever) -> text("退出无限加速档", "Leave overdrive")
        lever <= ThrottleLever.DOWNSHIFT_ZONE_END && tier != ThrottleTier.SUBLIGHT -> text("退档", "Downshift")
        lever <= ThrottleLever.DOWNSHIFT_ZONE_END -> text("最大倒车", "Full reverse")
        else -> text("减速", "Decelerate")
    }
    val strafe = mode == CockpitStickMode.STRAFE
    val (left, right) = when (mode) {
        CockpitStickMode.TURN -> text("左偏", "Yaw left") to text("右偏", "Yaw right")
        CockpitStickMode.ROLL -> text("左滚转", "Roll left") to text("右滚转", "Roll right")
        CockpitStickMode.STRAFE -> text("左平移", "Move left") to text("右平移", "Move right")
    }
    val name = when (mode) {
        CockpitStickMode.TURN -> "Turn"
        CockpitStickMode.ROLL -> "Roll"
        CockpitStickMode.STRAFE -> "Strafe"
    }
    return ControllerLegends(
        forward, back,
        if (strafe) text("上平移", "Move up") else text("俯", "Pitch down"),
        if (strafe) text("下平移", "Move down") else text("仰", "Pitch up"),
        left, right, text("模式：${mode.labelZh}", "Mode: $name"),
        text("Y · 速度:Max", "Y · Speed:Max"),
        text("X · 速度:Min", "X · Speed:Min"),
        text("B · 速度:0", "B · Speed:0"),
    )
}

/** Ship pitch is positive nose-up. Pushing forward pitches down, or translates up in strafe. */
internal fun controllerPitch(mode: CockpitStickMode, y: Float) = if (mode == CockpitStickMode.STRAFE) y else -y
