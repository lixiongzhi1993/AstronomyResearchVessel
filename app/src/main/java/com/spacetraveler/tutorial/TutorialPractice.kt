package com.spacetraveler.tutorial

import com.spacetraveler.avatar.HandSide
import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.NavAnchorHandGrab
import com.spacetraveler.navsphere.ShipAnchorPose
import com.spacetraveler.window.model.FrameThickness
import kotlin.math.abs
import kotlin.math.max

internal data class PracticeHand(
    val side: HandSide, val grip: Vec3?, val wrist: FlightQuat?,
    val fist: Boolean, val pinch: Vec3?,
)

/** 头显水平朝向只在摆位时取一次。位置、视线和手已统一在 content 空间，单位为米。 */
internal class TutorialPractice(eye: Vec3, forward: Vec3) {
    val rotation = FlightQuat.facing(Vec3(forward.x, 0f, forward.z)
        .takeIf { it.lengthSquared() > .001f } ?: Vec3.FORWARD)
    val right = rotation.rotate(Vec3.RIGHT)
    val front = rotation.rotate(Vec3.FORWARD)
    val origin = eye
    fun at(x: Float, y: Float, depth: Float) = origin + right * x + Vec3.UP * y + front * depth
    val target = at(.075f, -.095f, .89f)
    private val start = at(-.045f, -.105f, .47f)
    var window = start
        private set
    var anchor = ShipAnchorPose(at(0f, -.125f, .45f), rotation)
        private set

    private val frameGrip = GrabHold()
    private val shipGrip = NavAnchorHandGrab()
    private var owner: HandSide? = null
    private var remote = false
    private var pivot: Vec3? = null
    private var turned = false
    var turnedAndReleased = false
        private set
    var green = false
        private set
    var snapped = false
        private set
    var aimed = false
        private set
    val held get() = pivot != null || shipGrip.grabbed
    val progress get() = max(frameGrip.state().progress, shipGrip.progress())

    /** 外框四边的最近点，玻璃中心不能拿起。 */
    private fun borderDistance(point: Vec3): Float {
        val d = point - window
        val x = abs(Vec3.dot(d, right)) - HALF_WIDTH
        val y = abs(d.y) - HALF_HEIGHT
        val z = Vec3.dot(d, front)
        val gap = if (x > 0 || y > 0) max(x, 0f) * max(x, 0f) + max(y, 0f) * max(y, 0f)
            else minOf(x * x, y * y)
        return kotlin.math.sqrt(gap + z * z)
    }

    private fun looksAtBorder(origin: Vec3, ray: Vec3): Boolean {
        val dot = Vec3.dot(front, ray)
        if (dot <= .001f) return false
        val t = Vec3.dot(front, window - origin) / dot
        return t > 0 && borderDistance(origin + ray * t) <= .034f
    }

    fun placeOnGrid() {
        green = true
        snapped = true
        window = target
    }

    fun moveWindow(hands: List<PracticeHand>, eye: Vec3, ray: Vec3, seconds: Double) {
        if (snapped) return
        aimed = looksAtBorder(eye, ray)
        val reach = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M + RIM / 2
        if (owner == null) {
            val near = hands.firstOrNull { it.fist && it.grip != null && borderDistance(it.grip) <= reach }
            remote = near == null && aimed
            owner = near?.side ?: if (remote) hands.firstOrNull { it.pinch != null }?.side else null
        }
        val hand = hands.firstOrNull { it.side == owner }
        val point = if (remote) hand?.pinch else hand?.takeIf { it.fist }?.grip
        // 远捏沿用实舱按下时锁定窗框的规则。近抓在蓄力中要一直贴着边框。
        val hit = point != null && (remote || borderDistance(point) <= reach)
        val state = frameGrip.update(if (hit) GrabCatalog.porthole.id else null, point != null, seconds)
        when (state.phase) {
            GrabHold.Phase.IDLE -> {
                if (green) placeOnGrid() else window = start
                pivot = null
                owner = null
            }
            GrabHold.Phase.GRABBED -> {
                if (point == null) return
                val delta = point - (pivot ?: point.also { pivot = it })
                window = start + delta
                // 教学网格没有距离、角度门槛。只排除静止时毫米级的追踪噪声。
                if (delta.length() >= .008f) green = true
            }
            GrabHold.Phase.CHARGING -> Unit
        }
    }

    fun turnAnchor(hands: List<PracticeHand>, seconds: Double) {
        if (turnedAndReleased) return
        if (owner == null) {
            owner = hands.firstOrNull { it.fist && it.grip != null &&
                it.grip.distanceTo(anchor.positionM) <= NavAnchorHandGrab.DEFAULT_GRAB_RADIUS_M }?.side
        }
        val hand = hands.firstOrNull { it.side == owner }
        val step = shipGrip.update(anchor, true, hand?.grip, hand?.wrist, hand?.fist == true, seconds)
        step.pose?.let {
            anchor = it
            // 转向约 3° 即可看到准星偏移。握拳时只平移不算转向。
            if (Vec3.dot(front, it.attitude.rotate(Vec3.FORWARD)) < .99863f) turned = true
        }
        if (!shipGrip.isBusy()) owner = null
        if (step.justReleased) turnedAndReleased = turned
    }

    companion object {
        const val HALF_WIDTH = .153f
        const val HALF_HEIGHT = .102f
        val RIM = FrameThickness.THIN.bandWidthM
    }
}
