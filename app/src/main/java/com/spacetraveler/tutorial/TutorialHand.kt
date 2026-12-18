package com.spacetraveler.tutorial

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.adapter.setSubtreeModelVisible

/** 同一只蒙皮右手。动画只驱动手指，腕部由练习物的局部接触点反推。 */
internal class TutorialHand(private val model: Entity) : AutoCloseable {
    private val roots = model.findSkeletonRootEntity(true).toList()
    private val clips = roots.flatMap { it.getAnimationResources().toList() }
        .ifEmpty { model.getAnimationResources().toList() }.associateBy { it.getName() }
    private var controller: AnimationPlaybackController? = null
    private var showing: String? = null
    private val upright = FlightQuat.quatFromBasis(-Vec3.FORWARD, -Vec3.RIGHT, -Vec3.UP)

    init {
        Log.i("SpaceTraveler", "TUTORIAL: 手模 骨架根=${roots.size} 片段=${clips.keys}")
    }

    fun draw(cue: Cue, p: TutorialPractice, time: Float) {
        val next = when {
            p.held || p.progress > 0f || p.snapped || p.turnedAndReleased -> null
            cue == Cue.HUDOPEN -> "Sword"
            cue == Cue.FAR || (cue == Cue.MOVE && time % 9.6f >= 4.8f) -> "Pinch"
            cue.windowPractice || cue.anchorPractice -> "Fist"
            else -> null
        }
        if (showing != next) {
            close()
            showing = next
            model.setSubtreeModelVisible(next != null)
            if (next != null) {
                controller = runCatching {
                    (roots.firstOrNull() ?: model).playAnimation(clips.getValue(next))
                }.onFailure { Log.w("SpaceTraveler", "TUTORIAL: 手模动画失败 $next", it) }.getOrNull()
            }
        }
        if (next == null) return
        val pinch = next == "Pinch"
        val sword = next == "Sword"
        val yaw = if (sword) .3f else if (pinch) 1.16f else .84f
        val rotation = p.rotation * FlightQuat.fromAxisAngle(Vec3.UP, yaw) * upright
        val point = when {
            sword -> {
                val phase = time % 4.8f
                val down = ((phase - 1f) / .72f).coerceIn(0f, 1f) *
                    (1f - ((phase - 4.02f) / .76f).coerceIn(0f, 1f))
                p.at(.04f, .025f - .18f * down, .62f)
            }
            cue.anchorPractice -> p.anchor.positionM
            else -> p.window + p.right * TutorialPractice.HALF_WIDTH
        }
        val offset = if (pinch) Vec3(-.072f, .030f, -.097f) else Vec3(-.018f, 0f, -.068f)
        val scale = if (sword) 1f else .86f
        model.pose(point - rotation.rotate(offset * scale) - p.front * .02f,
            rotation, Vector3(scale, scale, scale))
    }

    override fun close() {
        controller?.let { runCatching { it.stop() } }
        controller = null
    }
}
