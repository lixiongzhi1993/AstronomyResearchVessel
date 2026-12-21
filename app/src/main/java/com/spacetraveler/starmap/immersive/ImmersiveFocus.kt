package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/** 光圈投影的视锥。给双眼之间留出余量，遮掉会穿过预览的父层星点和轨道。 */
data class ImmersiveFocus(val eye: Vec3, val center: Vec3, val radius: Float) {
    private val distance = eye.distanceTo(center)
    private val forward = (center - eye).normalized()
    private val slope = (radius - EYE_MARGIN).coerceAtLeast(0f) / (distance - rimAdvance).coerceAtLeast(0.05f)

    /** 光圈移向球的切平面，避免近看时球面挡住光圈和菜单。 */
    val rimAdvance: Float
        get() = minOf(radius * 0.46f, radius * radius / distance.coerceAtLeast(0.01f))

    /** 正值为光圈之外的余量。眼睛在预览内时，父层整体退场。 */
    fun clearance(point: Vec3): Float {
        if (distance <= radius) return -radius
        val v = point - eye
        val along = Vec3.dot(v, forward)
        if (along <= 0f) return v.length()
        val lateral = sqrt((v.lengthSquared() - along * along).coerceAtLeast(0f))
        return lateral - EYE_MARGIN - slope * along
    }

    // 头部微动不重传固定几何。阈值小于双眼余量。
    fun changed(old: ImmersiveFocus?): Boolean =
        old == null || abs(radius - old.radius) > 0.008f ||
            center.distanceTo(old.center) > 0.008f || eye.distanceTo(old.eye) > 0.018f

    private companion object {
        const val EYE_MARGIN = 0.034f
    }
}
