package com.spacetraveler.tutorial

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.companion.CompanionClip
import com.spacetraveler.companion.adapter.HummingbirdRig
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.math.Vec3
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sin

internal data class TutorialPanelState(
    val cue: Cue, val subtitle: String, val hint: String, val ready: Boolean, val percent: Int,
)

internal class TutorialScene(
    context: Context, content: SpatialViewContent, tablet: Entity?, console: Entity?,
) : AutoCloseable {
    private val voice = TutorialVoice(context, content)
    private val props = TutorialProps(content, tablet, console)
    private val lesson = TutorialLesson()
    private val interaction = TutorialInteraction()
    private var bird: HummingbirdRig? = null
    private var birdAt: Vec3? = null
    private var practice: TutorialPractice? = null
    private var showing: Lesson? = null
    private var seconds = 0.0
    private var cueTime = 0f
    private var reposition = false
    private var elapsedWithoutHand = 0f
    var interfaceFrame by mutableIntStateOf(0)
        private set
    var panel by mutableStateOf<TutorialPanelState?>(null)
        private set

    suspend fun prepare(context: Context) {
        voice.prepare(context)
        bird = HummingbirdRig.load(props.content)
        props.prepare()
    }

    fun repeatVoice() {
        cueTime = 0f
        voice.stop()
    }
    fun next() = lesson.nextChapter()
    fun exit() = lesson.exit()
    fun recenter() { reposition = true }
    fun pause() {
        voice.stop()
        if (practice?.held == true || (practice?.progress ?: 0f) > 0f) reposition = true
    }

    fun tick(cabin: TutorialCabin, viewer: HudViewerPose, sky: TextureResource, delta: Float): Boolean {
        if (lesson.finished) return true
        val dt = delta.coerceIn(0f, .1f)
        seconds += dt
        if (reposition && practice?.snapped != true) lesson.resetGrip()
        val cue = lesson.cue
        if (showing != cue.lesson || reposition) {
            cabin.reset()
            interaction.reset()
            val old = practice
            practice = TutorialPractice(viewer.eyeM, viewer.forward)
            if (showing == cue.lesson && cue.lesson == Lesson.WINDOW &&
                (old?.snapped == true || cue > Cue.RELEASE)) practice?.placeOnGrid()
            showing = cue.lesson
            reposition = false
            elapsedWithoutHand = 0f
        }
        val pose = checkNotNull(practice)
        cueTime = if (cue == panel?.cue) cueTime + dt else 0f
        val head = moveBird(viewer, pose, cue.lesson, dt)
        val spoken = voice.update(cue, head, dt)
        val action = cue.action
        val hands = if (action == TutorialAction.WATCH) emptyList() else cabin.hands()
        val aim = if (action == TutorialAction.WINDOW)
            cabin.gaze(viewer).let { HudViewerPose(it.originM, it.direction) } else viewer
        elapsedWithoutHand = if (action != TutorialAction.WATCH && hands.isEmpty()) elapsedWithoutHand + dt else 0f
        if (!lesson.demonstrated) interaction.dispatch(cue, pose, hands, aim, seconds)
        val motion = TutorialMotion(cue, pose, cueTime, lesson.demonstrated)
        if (cue == Cue.INTERFACE) interfaceFrame = (cueTime * motion.rate * 20f).toInt()
        val room = cabin.room()
        props.draw(motion, room, sky, cabin.stars(), viewer.eyeM)
        val ready = action == TutorialAction.WINDOW && motion.aligned ||
            action == TutorialAction.ANCHOR && pose.turnedAndReleased
        val timing = cue == Cue.RELOCATE || cue == Cue.MOVECONSOLE || cue == Cue.NEAR || cue == Cue.FAR || cue == Cue.HOLD
        val percent = when {
            ready || pose.held -> 100
            timing -> (motion.lockFraction * 100).toInt()
            else -> (pose.progress * 100).toInt()
        }
        val message = when {
            lesson.demonstrated && cue == Cue.RELEASE -> "示范 · 松手后自动吸附"
            timing && percent in 1..99 -> "自锁中 · 保持 3 秒   $percent%"
            timing && percent == 100 -> "已锁定 · 现在可以移动"
            action != TutorialAction.WATCH && !interaction.armed -> "请先松手，再开始练习"
            cue.windowPractice && action == TutorialAction.WATCH -> "先看示范 · 稍后拿起"
            cue.anchorPractice && action == TutorialAction.WATCH -> "先看示范 · 稍后转向"
            else -> hint(cue, pose, percent)
        }
        panel = TutorialPanelState(cue, voice.text, message, ready, percent)
        lesson.advance(spoken, pose, motion.demoDone)
        return lesson.finished
    }

    private fun moveBird(viewer: HudViewerPose, pose: TutorialPractice, item: Lesson, dt: Float): Vec3 {
        val focus = when (item) {
            Lesson.HANDS -> if (lesson.cue == Cue.WELCOME) 0f else -.28f
            Lesson.INTERFACE -> -.19f
            Lesson.WINDOW -> -.385f
            else -> -.335f
        }
        val height = if (item == Lesson.INTERFACE || item == Lesson.WINDOW) .087f else -.012f
        val destination = pose.at(focus, height + .014f * sin(seconds.toFloat() * 2.7f), .78f)
        val last = birdAt ?: destination
        val at = last + (destination - last) * (1f - exp(-dt * 4.5f))
        birdAt = at
        val toward = viewer.eyeM - at
        bird?.apply {
            place(at, atan2(-toward.x, -toward.z))
            setVisible(true)
            play(if (at.distanceTo(destination) > .05f) CompanionClip.FLIGHT else CompanionClip.HOVER, 1f)
        }
        return bird?.headM() ?: at
    }

    private fun hint(cue: Cue, pose: TutorialPractice, percent: Int): String = when {
        pose.snapped && cue <= Cue.RELEASE -> "已吸附 · 星窗开启"
        pose.turnedAndReleased -> "朝向调整完成"
        pose.green && !pose.snapped -> "已对准 · 松手吸附"
        pose.held -> if (cue.anchorPractice) "转动手腕，再松手" else "轻轻移动舷窗"
        percent > 0 -> "保持手势   $percent%"
        (cue.windowPractice || cue.anchorPractice) && elapsedWithoutHand > 3f -> "可伸手练习 · 稍后自动示范"
        cue.windowPractice && pose.aimed -> "已对准边框 · 捏合 3 秒"
        cue.windowPractice -> "握住边框或注视捏合 3 秒"
        cue.anchorPractice -> "靠近模型握拳 3 秒"
        cue == Cue.GRIP -> "靠近物体 · 握拳抓取"
        cue == Cue.PINCH -> "拇指与食指相触再分开"
        cue == Cue.WALL -> "贴墙后 · 再握外框可取下"
        cue == Cue.INSTANT -> "握把 · 即时操纵"
        cue == Cue.RELOCATE -> "底座 · 握住 3 秒后搬动"
        cue == Cue.MOVECONSOLE -> "握台身 3 秒 · 挪动后松手"
        cue == Cue.INTRODUCE -> "飞船停稳后才可调整"
        cue == Cue.INTERFACE -> "看准 · 捏一下 · 松开"
        cue == Cue.FINISH -> "开场完成"
        else -> "蜂鸟讲解"
    }

    override fun close() {
        voice.close()
        bird?.dispose()
        props.close()
    }
}
