package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.PlacementSolver
import kotlin.math.atan2
import kotlin.math.hypot

/** HUD-4 驾驶组件和星图共用的跟手外框。位置与偏航在同一帧交给预览和确认。 */
class HudHandPlacement {
    data class Pose(val centerM: Vec3, val yawRadians: Float)

    var pose: Pose? = null
        private set
    private var side: HandSide? = null
    private var armed = false

    fun reset() {
        pose = null
        armed = false
        side = null
    }

    /** 返回是否在这一帧确认。只有默认手在有效预览中松开过，下一次捏合才有效。 */
    fun update(
        hands: List<HandFrame>,
        defaultHand: HandSide,
        leftPinch: Boolean,
        rightPinch: Boolean,
        eyeM: Vec3,
    ): Boolean {
        if (side != defaultHand) reset()
        side = defaultHand
        val hand = hands.firstOrNull { it.side == defaultHand }
        pose = hand?.let { preview(it, eyeM) }
        val pinch = if (defaultHand == HandSide.LEFT) leftPinch else rightPinch
        val confirm = pose != null && armed && pinch
        armed = pose != null && !pinch
        return confirm
    }

    private fun preview(hand: HandFrame, eyeM: Vec3): Pose? {
        val palm = hand.palmM ?: return null
        // 用腕部 -Z 的水平投影，指尖收拢不改变放置方向。腕部近乎竖直时保持上次偏航。
        val forward = hand.joints[HandJointKind.WRIST]?.rotation?.rotate(Vec3.FORWARD)
            ?: hand.joints[HandJointKind.MIDDLE_PROXIMAL]?.let { it.positionM - palm }?.normalized()
            ?: hand.joints[HandJointKind.PALM]?.rotation?.rotate(Vec3.FORWARD)
            ?: return null
        val horizontal = hypot(forward.x, forward.z)
        if (!horizontal.isFinite()) return null
        val yaw = if (horizontal >= 0.2f) atan2(-forward.x, -forward.z) else pose?.yawRadians ?: 0f
        val center = palm + Vec3(-kotlin.math.sin(yaw), 0f, -kotlin.math.cos(yaw)) * FOLLOW_DISTANCE_M
        // 手可以靠近身体。抛物线的 60 cm 下限会让近身布置突然失效。
        if (center.distanceTo(eyeM) !in 0f..PlacementSolver.MAX_REACH_M) return null
        return Pose(center, yaw)
    }

    private companion object {
        const val FOLLOW_DISTANCE_M = 0.20f
    }
}
