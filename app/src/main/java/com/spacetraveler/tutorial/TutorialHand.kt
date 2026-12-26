package com.spacetraveler.tutorial

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.adapter.setSubtreeModelVisible

/** 复用一只骨骼手，左侧推杆在练习坐标内镜像。动画只驱动手指，腕部由练习物的局部接触点反推。 */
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

    private var lastCue: Cue? = null
    private var lastTime = 0f
    private var take = 0

    fun draw(motion: TutorialMotion) {
        val next = motion.gesture
        val cycle = when (motion.cue) {
            Cue.INSTANT -> if (motion.time >= 3.55f) 1 else 0
            Cue.PINCH, Cue.INTERFACE -> (motion.time * motion.rate / 4.8f).toInt()
            else -> 0
        }
        if (motion.cue != lastCue || motion.time < lastTime || take != cycle) {
            take = cycle
            close()
            showing = null
            model.setSubtreeModelVisible(false)
        }
        lastCue = motion.cue
        lastTime = motion.time
        if (showing != next) {
            close()
            showing = next
            model.setSubtreeModelVisible(next != null)
            if (next != null) {
                controller = runCatching {
                    (roots.firstOrNull() ?: model).playAnimation(clips.getValue(next)).also { it.setSpeed(motion.rate) }
                }.onFailure { Log.w("SpaceTraveler", "TUTORIAL: 手模动画失败 $next", it) }.getOrNull()
            }
        }
        if (next == null) return
        val pinch = next == "Pinch"
        val yaw = if (pinch) 1.16f else .84f
        val local = FlightQuat.fromAxisAngle(Vec3.UP, yaw) * upright
        // 镜像手模同时反射转轴和局部握点。飞行舱与玩家本身的朝向保持不变。
        val sign = if (motion.leftHand) -1f else 1f
        val facing = if (motion.leftHand) local.copy(y = -local.y, z = -local.z) else local
        val rotation = motion.p.rotation * motion.wristTurn * facing
        val offset = if (pinch) Vec3(-.072f, .030f, -.097f) else Vec3(-.018f * sign, 0f, -.068f)
        val scale = when (motion.cue.lesson) {
            Lesson.HANDS -> 1.15f
            Lesson.COCKPIT -> 1f
            else -> .86f
        }
        model.pose(motion.handAt - rotation.rotate(offset * scale) - motion.p.front * .02f,
            rotation, Vector3(sign * scale, scale, scale))
    }

    override fun close() {
        controller?.let { runCatching { it.stop() } }
        controller = null
    }
}
