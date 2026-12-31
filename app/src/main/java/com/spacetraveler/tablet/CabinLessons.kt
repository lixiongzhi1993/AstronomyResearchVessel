package com.spacetraveler.tablet

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.companion.CompanionGuide
import com.spacetraveler.companion.adapter.CompanionSystem
import com.spacetraveler.flight.FlightSaveStore
import com.spacetraveler.gaze.GazeResult
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ImmersiveTier
import com.spacetraveler.tutorial.DiscoveryLesson
import com.spacetraveler.tutorial.TutorialCarrier
import com.spacetraveler.tutorial.TutorialHud
import com.spacetraveler.tutorial.TutorialPage
import com.spacetraveler.tutorial.TutorialRun
import com.spacetraveler.tutorial.TutorialSchedule
import com.spacetraveler.tutorial.answerTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 只在正式进舱后监听。每个座舱同一时刻只有一张讲解卡和一个播放任务。 */
internal class CabinLessons(
    private val editor: PortholeEditorHost,
    private val context: Context,
    private val store: FlightSaveStore,
    private val bird: CompanionSystem?,
    private val focus: () -> String?,
) : AutoCloseable {
    internal data class Card(val page: TutorialPage, val caption: String, val generation: Int)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val hud = TutorialHud()
    private var schedule: TutorialSchedule? = null
    private var carrier: TutorialCarrier? = null
    private var script: JSONObject? = null
    private var playback: Job? = null
    private var paused = false
    private var showingCabin = false
    private var lastRoute: TabletRoute? = null
    private var lastPlanetary = false
    private var generation = 0
    var card: Card? by mutableStateOf(null)
        private set

    fun bind(content: SpatialViewContent, panel: Entity?, checked: Boolean?) {
        if (panel == null) {
            Log.w(TAG, "TUTORIAL: 未获得座舱附件")
            return
        }
        if (carrier != null) return
        carrier = TutorialCarrier(content, panel)
        // 揭幕前就可能收到玩家操作。装配时接收，实际显示后才标记并播放。
        val repeat = checked ?: store.startWithTutorial()
        schedule = TutorialSchedule(repeat, store.seenTutorials(), TutorialRun.seen, store::rememberTutorial)
        editor.musicBoxSystem?.onFirstOpen = { schedule?.discover(DiscoveryLesson.PLAYER) }
        lastRoute = editor.shell.route
        Log.i(TAG, "TUTORIAL: 接收事件 repeat=$repeat seen=${store.seenTutorials()}")
        bird?.bindLessons(focus, ::ask, ::interrupt)
        scope.launch {
            script = withContext(Dispatchers.IO) {
                context.assets.open("tutorial/script.json").bufferedReader().use { JSONObject(it.readText()) }
            }
        }
    }

    private fun planetary() = editor.immersiveChartHost.visible &&
        editor.immersiveChartHost.session.state.container?.tier == ImmersiveTier.PLANETARY_SYSTEM

    fun tick(dt: Float) {
        val queue = schedule ?: return
        if (paused) return
        if (!showingCabin) {
            showingCabin = true
            lastPlanetary = planetary()
            Log.i(TAG, "TUTORIAL: 讲解卡就绪")
        }
        val route = editor.shell.route
        if (route != lastRoute && route == TabletRoute.PortholeApp) queue.discover(DiscoveryLesson.WINDOW)
        lastRoute = route
        val planets = planetary()
        if (planets && !lastPlanetary) queue.discover(DiscoveryLesson.PLANETS)
        lastPlanetary = planets
        val page = queue.current
        if (page == null || bird?.answering == true || script == null) {
            if (card != null) stop()
            return
        }
        carrier?.show(editor.baseViewerPose(), dt)
        if (page !== card?.page) {
            stop(hide = false)
            val caption = if (page.fromGuide) requireNotNull(page.answer) else script!!.getJSONObject(page.key).getString("text")
            card = Card(page, caption, ++generation)
        }
    }

    /** 等 Compose 真正挂出本句再标记首用和开口，排队、窗口暂停和挂载未完成都不记。 */
    fun presented(visible: Card) {
        if (visible !== card || playback != null || paused) return
        val queue = schedule ?: return
        val page = visible.page
        if (page !== queue.current) return
        queue.presented(page)
        Log.i(TAG, "TUTORIAL: 播放 ${page.id} key=${page.key} #${visible.generation}")
        playback = scope.launch {
            val sounded = try {
                bird?.speakLesson(page.key, page.fromGuide) == true
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                Log.w(TAG, "TUTORIAL: 播报超时 ${page.key}")
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "TUTORIAL: 使用字幕 ${page.key}", e)
                false
            }
            if (!sounded) delay(if (page.fromGuide) maxOf(3200L, visible.caption.length * 240L)
                else script!!.getLongFromClip(page.key))
            delay(if (page.index == page.clips.lastIndex) 1800L else 450L)
            if (card === visible && queue.current === page) queue.next()
        }
    }

    private fun JSONObject.getLongFromClip(key: String) = getJSONObject(key).getLong("ms")

    fun hiddenHud() {
        hud.observe(null, 0f)
        schedule?.discover(DiscoveryLesson.HUD)
    }

    fun lookedAt(slot: HudPanelSlot?, dt: Float) {
        if (!showingCabin || paused) return
        val topic = hud.observe(slot.takeIf { card == null }, dt) ?: return
        schedule?.discover(topic)
    }

    fun placement(item: HudInventoryItem, starting: Boolean) {
        val topic = when (item) {
            HudInventoryItem.STAR_MAP -> DiscoveryLesson.CHART_PLACEMENT
            HudInventoryItem.COCKPIT_GEAR -> DiscoveryLesson.GEAR_PLACEMENT
            else -> return
        }
        if (starting) schedule?.discover(topic) else schedule?.endPlacement(topic)
    }

    fun deployed(item: HudInventoryItem) {
        val topic = when (item) {
            HudInventoryItem.TABLET -> DiscoveryLesson.TABLET
            HudInventoryItem.STAR_MAP -> DiscoveryLesson.CHART
            HudInventoryItem.COCKPIT_GEAR -> DiscoveryLesson.COCKPIT
            else -> return
        }
        schedule?.discover(topic)
    }

    fun captures(gaze: GazeResult) = captures(gaze.originM, gaze.direction)
    fun captures(eye: Vec3, ray: Vec3) = card != null && carrier?.contains(eye, ray) == true

    private fun ask(answer: CompanionGuide.Answer): Boolean {
        val queue = schedule ?: return false
        val room = editor.tutorialCabin.room()
        val scanned = room != null && (room.walls.isNotEmpty() || room.horizontalSurfaces.isNotEmpty())
        queue.ask(answer.id, answerTitle(answer.id), answer.text, scanned)
        stop()
        return true
    }

    private fun interrupt() {
        if (schedule?.current?.requested == true) schedule?.skip()
        stop()
    }

    private fun stop(hide: Boolean = true) {
        playback?.cancel()
        playback = null
        card = null
        if (hide) carrier?.hide()
    }

    fun pause() { paused = true; stop() }
    fun resume() { paused = false }
    fun replay() { stop(hide = false) }
    fun next() { schedule?.next(); stop() }
    fun skip() { schedule?.skip(); stop() }

    // T-TEST 只转发与空间面板完全相同的三个动作，不构造课程、手势或命中。
    fun debug(action: String?): String {
        when (action) {
            "next" -> next()
            "skip" -> skip()
            "repeat" -> replay()
            "focus" -> return "tutorial focus=${focus()}"
            null, "status" -> Unit
            else -> return "bird tutorial status|focus|next|skip|repeat"
        }
        val page = schedule?.current
        return "tutorial current=${page?.id} key=${page?.key} visible=${card != null} sequence=$generation " +
            "run=${TutorialRun.seen} saved=${store.seenTutorials()} checked=${store.startWithTutorial()}"
    }

    override fun close() {
        stop()
        editor.musicBoxSystem?.onFirstOpen = null
        scope.cancel()
        carrier?.close()
        carrier = null
        schedule = null
    }

    private companion object { const val TAG = "SpaceTraveler" }
}
