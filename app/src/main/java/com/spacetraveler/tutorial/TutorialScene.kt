package com.spacetraveler.tutorial

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.companion.CompanionClip
import com.spacetraveler.companion.adapter.HummingbirdRig
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.adapter.ImmersiveStarMapHost
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sin

internal data class TutorialPanelState(
    val cue: Cue, val subtitle: String, val hint: String, val ready: Boolean, val percent: Int,
)

internal class TutorialScene(
    context: Context, content: SpatialViewContent, tablet: Entity?, console: Entity?, chart: ImmersiveStarMapHost,
) : AutoCloseable {
    private val voice = TutorialVoice(context, content)
    private val props = TutorialProps(content, tablet, console, chart)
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
    var panel by mutableStateOf<TutorialPanelState?>(null)
        private set

    suspend fun prepare(context: Context) {
        voice.prepare(context)
        bird = HummingbirdRig.load(props.content)
        props.prepare()
    }

    fun repeatVoice() = voice.stop()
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
        val action = cue.action(spoken)
        val hands = if (action == TutorialAction.WATCH) emptyList() else cabin.hands()
        val aim = if (action == TutorialAction.WINDOW || action == TutorialAction.INVENTORY)
            cabin.gaze(viewer).let { HudViewerPose(it.originM, it.direction) } else viewer
        elapsedWithoutHand = if (action != TutorialAction.WATCH && hands.isEmpty()) elapsedWithoutHand + dt else 0f
        val complete = interaction.dispatch(cue, spoken, pose, hands, aim, seconds, dt)
        val room = cabin.room()
        props.draw(cue, pose, room, sky, cabin.stars(), cueTime, viewer.eyeM)
        val ready = action == TutorialAction.WINDOW && pose.green ||
            action == TutorialAction.ANCHOR && pose.turnedAndReleased
        val percent = if (ready || pose.held) 100 else (pose.progress * 100).toInt()
        val message = when {
            action != TutorialAction.WATCH && !interaction.armed -> "请先松手，再开始练习"
            action == TutorialAction.INVENTORY && interaction.aimed -> "已对准 · 捏合取出"
            action == TutorialAction.INVENTORY -> "注视亮框捏合 · 稍后自动演示"
            cue.windowPractice && action == TutorialAction.WATCH -> "先看示范 · 稍后拿起"
            cue.anchorPractice && action == TutorialAction.WATCH -> "先看示范 · 稍后转向"
            else -> hint(cue, pose, percent)
        }
        panel = TutorialPanelState(cue, voice.text, message, ready, percent)
        lesson.advance(complete, pose, room != null && (room.walls.isNotEmpty() || room.horizontalSurfaces.isNotEmpty()))
        return lesson.finished
    }

    private fun moveBird(viewer: HudViewerPose, pose: TutorialPractice, item: Lesson, dt: Float): Vec3 {
        val focus = when (item) {
            Lesson.WELCOME -> 0f
            Lesson.FINISH -> -.19f
            Lesson.WINDOW -> -.385f
            else -> -.335f
        }
        val height = if (item == Lesson.FINISH || item == Lesson.WINDOW) .087f else -.012f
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
        (cue.windowPractice || cue.anchorPractice) && elapsedWithoutHand > 3f -> "伸手到视野内，或选下一项"
        cue.windowPractice && pose.aimed -> "已对准边框 · 捏合 3 秒"
        cue.windowPractice -> "握住边框或注视捏合 3 秒"
        cue.anchorPractice -> "靠近模型握拳 3 秒"
        cue == Cue.SCAN -> "环顾四周"
        cue == Cue.EMPTY -> "暂无扫描结果"
        cue == Cue.NEWWINDOW -> "舷窗 → 形状与尺寸 → 新建一扇"
        cue == Cue.SHOWANCHOR -> "平板 → 设置 → 锚点模型"
        cue == Cue.HUDOPEN -> "剑指下划显示 · 上划隐藏"
        cue == Cue.LOCATION -> "HUD 1  ·  注视图标展开"
        cue == Cue.CELESTIAL -> "HUD 2  ·  轨道示意"
        cue == Cue.FLIGHT -> "HUD 3  ·  速度与距离"
        cue == Cue.INVENTORY -> "HUD 4  ·  点按取出或收起"
        cue == Cue.GETTABLET -> "物品栏 → 平板电脑"
        cue == Cue.TABLET -> "主屏演示 · 舷窗和设置"
        cue == Cue.GETCHART -> "物品栏 → 星图"
        cue == Cue.PLACECHART -> "默认手松开 → 移动 → 再捏合"
        cue == Cue.GEAR -> "物品栏 → 驾驶组件"
        cue in Cue.THROTTLE..Cue.CONSOLE -> "驾驶组件 · 整组取放"
        else -> "蜂鸟讲解"
    }

    override fun close() {
        voice.close()
        bird?.dispose()
        props.close()
    }
}
