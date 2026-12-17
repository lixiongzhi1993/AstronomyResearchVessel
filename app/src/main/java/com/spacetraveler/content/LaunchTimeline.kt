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
    private var sincePreload = 0f
    private var sinceFull = 0f
    val darkness get() = smooth(age / 2f)
    val canEnter get() = age >= 4.05f && !loading
    val panel get() = smooth((age - 3.65f) / .40f) * (1f - smooth(sinceClick / .24f))
    val ring get() = loading && sinceClick >= .24f && !finished
    val light get() = 1f - smooth(sincePreload / .6f)
    val black get() = sincePreload >= .6f
    val ringAlpha get() = 1f - smooth((sinceFull - .13f) / .82f)
    val veil get() = (1f - light) * ringAlpha
    val finished get() = sinceFull >= .95f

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
        if (!ring) return
        // 前 75% 对应预载，黑幕后才能挂载舱内实体。等待布置时缓慢接近 96%，留出收尾。
        val limit = when {
            !black -> .75f * completed
            !placed -> progress + (.96f - progress) * (1f - exp(-dt / 3f))
            else -> 1f
        }
        progress = maxOf(progress, minOf(limit, progress + dt / 6f))
        if (progress >= .75f && !black) sincePreload += dt
        if (progress >= 1f) sinceFull += dt
    }
}
