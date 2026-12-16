package com.spacetraveler.cockpit

import com.spacetraveler.math.Vec3

/** 只在显示期间采样眼位，小于约 1° 的抖动沿用上次的朝向。 */
internal class TargetLabelFacing {
    private var nextCheck: Long? = null
    private var normal: Vec3? = null

    fun hide() {
        nextCheck = null
        normal = null
    }

    fun sample(now: Long, localDirection: () -> Vec3): Vec3? {
        if (nextCheck?.let { now < it } == true) return null
        nextCheck = now + 200_000_000L
        val direction = localDirection()
        if (direction.lengthSquared() < 1e-8f) return null
        val unit = direction.normalized()
        if (normal?.let { Vec3.dot(unit, it) > 0.99985f } == true) return null
        normal = unit
        return unit
    }
}
