package com.spacetraveler.interaction

import kotlin.math.abs
import kotlin.math.sqrt

/** The PSP action stream can send a single hand or both in one callback. Coordinates use +Y forward. */
internal data class PadReading(
    val x: Float = 0f,
    val y: Float = 0f,
    val a: Boolean = false,
    val trigger: Boolean = false,
    val grip: Boolean = false,
    // 与摇杆的 x/y 分量分开记录。只有左手报 X/Y，右手报 B。
    val xPressed: Boolean = false,
    val yPressed: Boolean = false,
    val bPressed: Boolean = false,
    val stickPressed: Boolean = false,
    val triggerValue: Float = if (trigger) 1f else 0f,
) {
    val neutral get() = x * x + y * y <= PAD_DEAD_ZONE * PAD_DEAD_ZONE && !a && !trigger && !grip &&
        !xPressed && !yPressed && !bPressed && !stickPressed && triggerValue <= PAD_DEAD_ZONE

    fun sanitized() = copy(x = x.bounded(), y = y.bounded(), triggerValue = triggerValue.bounded().coerceAtLeast(0f))
    private fun Float.bounded() = if (isFinite()) coerceIn(-1f, 1f) else 0f
}

internal const val PAD_DEAD_ZONE = .15f

/** 速度快捷键。输入层保留按键身份，驾驶层决定推杆动作。 */
internal enum class SpeedKey { X, Y, B }

internal data class PadFrame(
    val left: PadReading? = null,
    val right: PadReading? = null,
    val cycles: Int = 0,
    val triggerDown: Boolean = false,
    val fromLeft: Boolean = false,
    val flightEnabled: Boolean = true,
    /** 两个渲染帧间即按即松的键也会在这里投递一次。 */
    val speedDown: SpeedKey? = null,
) {
    /** 按住时只用于续期提示，不反复启动滑杆。 */
    val heldSpeed: SpeedKey? get() = when {
        !flightEnabled -> null
        right?.bPressed == true -> SpeedKey.B
        left?.xPressed == true -> SpeedKey.X
        left?.yPressed == true -> SpeedKey.Y
        else -> null
    }

    val connected get() = left != null || right != null
    val aiming get() = if (fromLeft) left else right
    val leftForward: Float get() {
        val raw = left?.y ?: return 0f
        if (!flightEnabled || abs(raw) <= PAD_DEAD_ZONE) return 0f
        val magnitude = ((abs(raw) - PAD_DEAD_ZONE) / (1f - PAD_DEAD_ZONE)).coerceAtMost(1f)
        return if (raw > 0f) magnitude else -magnitude
    }
    /** Circular dead zone preserves direction, including a diagonal at the physical stop. */
    fun stick(): Pair<Float, Float>? {
        val action = right ?: return null
        if (!flightEnabled) return null
        val radius = sqrt(action.x * action.x + action.y * action.y)
        if (!radius.isFinite() || radius <= PAD_DEAD_ZONE) return null
        val scale = (radius.coerceAtMost(1f) - PAD_DEAD_ZONE) / (1f - PAD_DEAD_ZONE) / radius
        return action.x * scale to action.y * scale
    }
}

private const val PAD_ACTION_MAX_AGE_NS = 250_000_000L

/**
 * Input authority follows PSP tracking. A provider pose alone may be the emulator's static dummy.
 * A real controller action enables that hand. Reacquired hand joints or tracking loss release it.
 * Latch rising edges between frames so a brief press cannot be missed, or repeat while held.
 */
internal class ControllerActions(private val nowNanos: () -> Long = System::nanoTime) {
    private var leftAt = 0L
    private var rightAt = 0L
    private var left: PadReading? = null
    private var right: PadReading? = null
    private var presses = 0
    // 同一帧只有一个推杆目标，后按的覆盖前一个。同步快照按 B、X、Y 排序。
    private var speedDown: SpeedKey? = null
    // PICO Stage 同时把 Y/B 映射到 Android 返回。记录最近的按下与释放，以覆盖回调间的时差。
    private var mappedBackAt: Long? = null

    /** 只接收刚刚伴随 Y/B 到达的系统返回，普通返回由容器继续处理。 */
    @Synchronized
    fun mappedBackPending(): Boolean {
        val at = mappedBackAt ?: return false
        return !requireNeutral && nowNanos() - at in 0L..PAD_ACTION_MAX_AGE_NS
    }

    private var trigger = false
    private var preferLeft = false
    private var requireNeutral = false

    @Synchronized
    fun accept(leftAction: PadReading?, rightAction: PadReading?) {
        fun down(previous: PadReading?, action: PadReading, isLeft: Boolean) {
            if (action.trigger && previous?.trigger != true) {
                preferLeft = isLeft
                trigger = true
            } else if (action.grip && previous?.grip != true && !trigger &&
                left?.trigger != true && right?.trigger != true) {
                preferLeft = isLeft
            }
        }
        val now = nowNanos()
        if (leftAction != null) {
            leftAt = now
            val action = leftAction.sanitized()
            if (action.yPressed || left?.yPressed == true) mappedBackAt = now
            if (action.yPressed && left?.yPressed != true) speedDown = SpeedKey.Y
            if (action.xPressed && left?.xPressed != true) speedDown = SpeedKey.X
            down(left, action, true)
            left = action
        }
        if (rightAction != null) {
            rightAt = now
            val action = rightAction.sanitized()
            if (action.bPressed || right?.bPressed == true) mappedBackAt = now
            if (action.bPressed && right?.bPressed != true) speedDown = SpeedKey.B
            down(right, action, false)
            if (action.a && right?.a != true) presses = (presses + 1).coerceAtMost(3)
            right = action
        }
    }

    @Synchronized
    fun take(
        leftTracked: Boolean, rightTracked: Boolean, handsTracked: Boolean, inWindows: Boolean,
        holdProbe: Boolean = false,
    ): PadFrame {
        // A system window can own all pose samples from its very first frame. Latch before checking poses.
        if (inWindows) requireNeutral = true
        // PSP streams an action snapshot per frame. The last pose may remain cached after switching to eyes.
        // An active opposite controller must not keep the missing hand's throttle, trigger or grip alive.
        val now = if (holdProbe || (left == null && right == null)) 0L else nowNanos()
        if (handsTracked || !leftTracked || (!holdProbe && now - leftAt > PAD_ACTION_MAX_AGE_NS)) left = null
        if (handsTracked || !rightTracked || (!holdProbe && now - rightAt > PAD_ACTION_MAX_AGE_NS)) right = null
        if (left == null && right == null) {
            // PSP may suspend pose delivery while the system window has focus. Keep the axis interlock.
            preferLeft = false
            trigger = false
            presses = 0
            speedDown = null
            mappedBackAt = null
            return PadFrame()
        }
        // 在 Windows 下发出的按键即使恰好在返回首帧松开，也不送到飞船。
        if (requireNeutral) {
            presses = 0
            speedDown = null
            mappedBackAt = null
        }
        if (!inWindows && left?.neutral != false && right?.neutral != false) requireNeutral = false
        val allow = !inWindows && !requireNeutral
        if (!trigger && (left?.trigger == true) != (right?.trigger == true)) preferLeft = left?.trigger == true
        val useLeft = left != null && (right == null || preferLeft)
        val frame = PadFrame(
            left, right, if (allow && right != null) presses else 0,
            trigger && useLeft == preferLeft, useLeft, flightEnabled = allow,
            speedDown = speedDown?.takeIf { allow && (if (it == SpeedKey.B) right != null else left != null) },
        )
        trigger = false
        presses = 0
        speedDown = null
        return frame
    }

    @Synchronized
    fun reset() {
        left = null
        right = null
        preferLeft = false
        trigger = false
        presses = 0
        speedDown = null
        mappedBackAt = null
        requireNeutral = false
    }
}
