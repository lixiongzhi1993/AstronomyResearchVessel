package com.spacetraveler.musicbox.playback

import com.spacetraveler.math.Vec3

/** 捏下时锁住玩家的水平右向。超出端点的行程丢弃，反拉立即生效。 */
internal class RecordScrub(
    val recordId: String,
    contactM: Vec3,
    forward: Vec3,
    initialProgress: Float,
) {
    private val right = Vec3.cross(forward, Vec3.UP).let {
        if (it.lengthSquared() < 1e-6f) Vec3.RIGHT else it.normalized()
    }
    private var previousM = contactM
    var progress = PlayheadMath.progressOf(initialProgress)
        private set

    fun drag(contactM: Vec3) {
        val travel = Vec3.dot(contactM - previousM, right)
        if (!travel.isFinite()) return
        progress = (progress + travel / FULL_TURN_M).coerceIn(0f, 1f)
        previousM = contactM
    }

    companion object {
        const val FULL_TURN_M = .25f
    }
}
