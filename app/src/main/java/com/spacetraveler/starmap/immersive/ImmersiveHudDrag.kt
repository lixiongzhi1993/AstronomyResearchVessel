package com.spacetraveler.starmap.immersive

import com.spacetraveler.flight.PadDeflection
import com.spacetraveler.flight.PadShaping
import com.spacetraveler.math.Vec3

/** 只在按下时选控件。眼手协同锁住注视落点，之后只看捏合手的位移，视线可以移去看星图。 */
class ImmersiveHudDrag {
    private data class Capture(
        val pose: ImmersiveHudPose,
        val hit: ImmersiveHudHit,
        val action: ImmersiveHudAction,
        val handStartM: Vec3?,
    )

    private var capture: Capture? = null
    val active get() = capture != null
    val byHand get() = capture?.handStartM != null
    var knob = PadDeflection.CENTER
        private set
    var zoom: Float? = null
        private set
    private var returning = PadDeflection.CENTER
    private var elapsed = 0f

    fun begin(pose: ImmersiveHudPose, hit: ImmersiveHudHit, handM: Vec3? = null): Boolean {
        if (active) return false
        val action = (hit.target as? ImmersiveHudLayout.Target.Button)?.action
        if (action != ImmersiveHudAction.PAN_PAD && action != ImmersiveHudAction.ZOOM_SLIDER) return false
        capture = Capture(pose, hit, action, handM)
        return true
    }

    fun release() {
        if (!active) return
        capture = null
        zoom = null
        returning = knob
        elapsed = 0f
    }

    /** 返回这一帧的米制增量。回中只更新手柄，绝不向星图写反向位移。 */
    fun step(
        seconds: Float,
        pose: ImmersiveHudPose?,
        handM: Vec3?,
        heldRay: ImmersivePickRay?,
    ): Vec3 {
        val dt = if (seconds.isFinite()) seconds.coerceAtLeast(0f) else 0f
        val start = capture
        if (start != null && pose != null && pose.face == start.pose.face && pose.normal == start.pose.normal) {
            val delta = if (start.handStartM != null) {
                handM?.minus(start.handStartM)
            } else {
                heldRay?.let { ImmersiveHudPointer.planePoint(pose, it) }?.minus(start.hit.pointM)
            }
            if (delta != null && delta.lengthSquared().isFinite()) {
                val u = start.hit.u + Vec3.dot(delta, pose.right) / ImmersiveHud.PANEL_WIDTH_M
                val v = start.hit.v + Vec3.dot(delta, pose.up) / ImmersiveHud.PANEL_HEIGHT_M
                if (start.action == ImmersiveHudAction.ZOOM_SLIDER) {
                    zoom = ImmersiveHudLayout.zoomThumbAt(v)
                } else {
                    val rect = ImmersiveHudLayout.panPadRect()
                    val raw = PadDeflection(
                        ((u - rect.centerU) * 2 / rect.width).toFloat(),
                        ((v - rect.centerV) * 2 / rect.height).toFloat(),
                    )
                    val scale = raw.radius.coerceAtLeast(1f)
                    knob = PadDeflection(raw.x / scale, raw.y / scale)
                    val speed = PadShaping.shape(knob)
                    // 卡顿后不追补整段时间，单帧最多 3 cm。
                    return (pose.right * speed.x + pose.up * speed.y) * (MAX_SPEED_MPS * dt.coerceAtMost(0.1f))
                }
            } else release()
        } else release()
        if (knob != PadDeflection.CENTER) {
            elapsed += dt
            val remaining = (1f - elapsed / PadShaping.SPRING_RETURN_SECONDS).coerceAtLeast(0f)
            val factor = remaining * remaining
            knob = if (factor == 0f) PadDeflection.CENTER else PadDeflection(returning.x * factor, returning.y * factor)
        }
        return Vec3.ZERO
    }

    companion object {
        const val MAX_SPEED_MPS = 0.30f
    }
}
