package com.spacetraveler.tutorial

import com.spacetraveler.cockpit.CockpitStickMotion
import com.spacetraveler.cockpit.CockpitThrottleMotion
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.sin

/**
 * 手模、握把、转轴、网格共用同一条时间线。移动根节点之前等满真实自锁时间。
 * 练习者一旦开始抓取，示范让位，练习姿态仍由实际手势驱动。
 */
internal class TutorialMotion(
    val cue: Cue,
    val p: TutorialPractice,
    val time: Float,
    private val demonstrated: Boolean,
) {
    private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private val busy = p.held || p.progress > 0f || p.snapped || p.turnedAndReleased
    // hand.glb 在 0.98 秒闭合。自锁示范延长闭合段，让模型在抓牢后再移动、松手前到位。
    val rate = when (cue) {
        Cue.NEAR, Cue.FAR, Cue.HOLD, Cue.TURN, Cue.RELOCATE, Cue.MOVECONSOLE -> .73f
        Cue.MOVE -> .48f
        Cue.INSTANT -> 1.45f
        Cue.INTERFACE, Cue.PINCH -> 1.36f
        else -> 1f
    }
    private val lock = GrabCatalog.SELF_LOCK_SECONDS.toFloat()
    val lockFraction = ((time - .98f / rate) / lock).coerceIn(0f, 1f)
    private val pickup = smooth((time - .98f / rate - lock) / 1.04f)
    private val left = time < 3.55f
    val leftHand = cue == Cue.INSTANT && left
    private val heldTime = time - if (left) .68f else 4.23f
    private val follow = if (cue == Cue.INSTANT) sin(3.14159f * (heldTime / 2f).coerceIn(0f, 1f)) else 0f
    val slide = CockpitThrottleMotion.slideOffsetM(.5f + if (left) .46f * follow else 0f)
    val stick = CockpitStickMotion.rotationForInputs(0f, if (left) 0f else .88f * follow)
    val throttleAt = p.at(-.2f, -.24f, .74f)
    val stickAt = p.at(.12f + if (cue == Cue.RELOCATE) .110f * pickup else 0f,
        -.25f + if (cue == Cue.RELOCATE) .07f * sin(pickup * 3.14159f) else 0f, .75f)
    val consoleAt = p.at(-.105f + .15f * pickup, -.23f + .06f * sin(pickup * 3.14159f), .79f)
    val anchorTurn = if (!busy && cue.anchorPractice)
        FlightQuat.fromAxisAngle(Vec3.UP, -.63f * pickup) else FlightQuat.IDENTITY
    val attitude = p.anchor.attitude * anchorTurn
    val wristTurn get() = if (cue == Cue.INSTANT && !left)
        FlightQuat(stick.x.toFloat(), stick.y.toFloat(), stick.z.toFloat(), stick.w.toFloat())
        else anchorTurn

    // 先完整示范贴墙，再把窗交给玩家。没人伸手时再演示一次，避免在等待掌形时卡住。
    val snapped = p.snapped || demonstrated && (cue == Cue.WALL || cue == Cue.RELEASE && time >= 1.4f)
    private val moving = !busy && cue == Cue.NEAR
    private val fraction = when {
        demonstrated && (cue == Cue.RELEASE || cue == Cue.WALL) -> 1f
        moving -> pickup * (1f - smooth(time - 5.5f))
        !busy && cue == Cue.MOVE -> smooth((time - 6.85f) / 1.35f)
        else -> 0f
    }
    val window = p.window + (p.target - p.window) * fraction
    val aligned = p.green || fraction > .89f
    val demoDone = time >= 9f && !busy

    val gesture: String? = when {
        busy || demonstrated || cue == Cue.INSTANT && time in 3.25f..3.55f -> null
        cue == Cue.PINCH || cue == Cue.FAR || cue == Cue.INTERFACE -> "Pinch"
        cue == Cue.GRIP || cue.windowPractice || cue.anchorPractice || cue.lesson == Lesson.COCKPIT -> "Fist"
        else -> null
    }
    val handAt: Vec3 get() = when {
        cue == Cue.GRIP || cue == Cue.PINCH -> p.at(.005f, -.07f, .53f)
        cue == Cue.FAR -> p.at(-.035f, -.095f, .43f)
        cue == Cue.INTERFACE -> p.at(.045f, -.147f, .47f)
        // v3 左握把顶缘与右杆握把靠玩家的一侧。手腕随 86 mm 高的枢轴转，避免手掌穿进杆身。
        leftHand -> throttleAt + p.rotation.rotate(Vec3(-.062f, .184f, slide + .055f))
        cue == Cue.INSTANT -> stickAt + p.rotation.rotate(Vec3.UP * .086f +
            wristTurn.rotate(Vec3(.012f, .15f, .032f)))
        cue == Cue.RELOCATE -> stickAt + p.rotation.rotate(Vec3(.082f, .044f, .068f))
        // console.glb 转向并缩放后，右前缘在 x=.214 m 处的深度约 .157 m，高 .035 至 .066 m。
        cue == Cue.MOVECONSOLE -> consoleAt + p.rotation.rotate(Vec3(.214f, .051f, .157f))
        cue.anchorPractice -> p.anchor.positionM
        else -> window + p.right * TutorialPractice.HALF_WIDTH
    }
}
