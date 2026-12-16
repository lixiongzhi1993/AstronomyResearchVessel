package com.spacetraveler.content

import com.spacetraveler.math.Vec3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** 角度均为弧度。接近竖直视线时保留上一帧的水平轴，跨 ±π 走短弧。 */
internal class LaunchHeading {
    private var yaw: Float? = null

    fun follow(forward: Vec3, seconds: Float): Vec3 {
        val last = yaw
        if (forward.x * forward.x + forward.z * forward.z > .001f) {
            val target = atan2(forward.x, -forward.z)
            yaw = if (last == null) target else {
                val delta = atan2(sin(target - last), cos(target - last))
                last + delta * (1f - exp(-seconds / .34f))
            }
        }
        val angle = yaw ?: 0f
        return Vec3(sin(angle), 0f, -cos(angle))
    }
}

internal fun smooth(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 按真正完成的任务推进。只在任务之间做平滑，渲染首帧和慢帧不会跳过整个转场。 */
internal class LaunchTimeline {
    var age = 0f
        private set
    var loading = false
        private set
    var progress = 0f
        private set
    private var sinceClick = 0f
    private var sinceFull = 0f
    private var sincePlaced = 0f
    val darkness get() = smooth(age / 2f)
    val canEnter get() = age >= 4.05f && !loading
    val panel get() = smooth((age - 3.65f) / .40f) * (1f - smooth(sinceClick / .24f))
    val ring get() = loading && sinceClick >= .24f && !black
    val light get() = 1f - smooth((sinceFull - .17f) / .42f)
    val black get() = sinceFull >= .6f
    val veil get() = (1f - light) * (1f - smooth((sincePlaced - .13f) / .82f))
    val finished get() = sincePlaced >= .95f

    fun enter(): Boolean {
        if (!canEnter) return false
        loading = true
        return true
    }

    fun step(seconds: Float, completed: Float, placed: Boolean) {
        val dt = seconds.coerceIn(0f, .10f)
        age += dt
        if (!loading) return
        sinceClick += dt
        if (sinceClick >= .24f) progress = maxOf(progress, minOf(completed, progress + dt * .82f, 1f))
        if (progress >= 1f) sinceFull += dt
        if (black && placed) sincePlaced += dt
    }
}
