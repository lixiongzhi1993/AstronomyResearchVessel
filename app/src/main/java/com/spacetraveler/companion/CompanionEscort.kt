package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/** 每次短飞选一个房间坐标下的停留点。玩家转头时只在下一次选点时改变方向。 */
internal class CompanionEscort {
    private var point: Vec3? = null
    private var remaining = 0f
    private var hop = 0

    fun reset() {
        point = null
        remaining = 0f
    }

    fun next(dt: Float, eye: Vec3, forward: Vec3): Vec3 {
        remaining -= dt
        val current = point
        if (current != null && remaining > 0f && current.distanceTo(eye) in .38f..1.05f) return current
        val horizontal = Vec3(forward.x, 0f, forward.z)
        val front = if (horizontal.lengthSquared() < 1e-5f) Vec3.FORWARD else horizontal.normalized()
        val right = Vec3.cross(front, Vec3.UP)
        val phase = ++hop * 2.4f
        val side = if (sin(phase) < 0f) -1f else 1f
        remaining = 2.1f + .65f * sin(phase * .7f)
        val target = eye + front * (.50f + .12f * cos(phase)) +
            right * (side * (.35f + .15f * cos(phase * .65f))) +
            Vec3.UP * (.14f * sin(phase * 1.7f) - .04f)
        point = target
        return target
    }
}
