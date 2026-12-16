package com.spacetraveler.content

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.browser.adapter.BrowserWindowOwner
import com.spacetraveler.hud.HudLaunchDefaults
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.RoomScanOutcome
import com.spacetraveler.room.RoomScanPhase
import com.spacetraveler.tablet.PortholeEditorHost
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M

/** 启动和进舱复用同一 SpatialView，不跨 Stage 搬追踪坐标。 */
internal class LaunchScene {
    val timeline = LaunchTimeline()
    var panelAmount by mutableFloatStateOf(0f)
    var progress by mutableFloatStateOf(0f)
    var light by mutableFloatStateOf(1f)
    var ringVisible by mutableStateOf(false)
    var linkError by mutableStateOf(false)
    var loading by mutableStateOf(false)
        private set
    var finished by mutableStateOf(false)
        private set
    var assetsReady = false
    private var soundReady = false
    private var rig: LaunchRig? = null
    private var mount: (() -> Unit)? = null
    private var navigator: SpatialNavigator? = null
    private var openedCredits = false
    private var clickedMs = 0L
    private var blackMs = 0L

    fun attach(
        context: Context, content: SpatialViewContent, panel: Entity?,
        editor: PortholeEditorHost, navigator: SpatialNavigator?, bind: () -> Unit,
    ) {
        this.navigator = navigator
        mount = bind
        editor.stageFrame = StageToContentFrame(content)
        rig = LaunchRig(context, content, checkNotNull(panel))
        Log.i("SpaceTraveler", "LAUNCH: 开场就绪")
    }

    fun credits() {
        if (!timeline.canEnter) return
        linkError = runCatching {
            val nav = checkNotNull(navigator)
            BrowserWindowOwner.state.navigateTo("resource://android/assets/browser/credits.html", "鸣谢列表")
            nav.openWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)
            openedCredits = true
        }.onFailure { Log.w("SpaceTraveler", "LAUNCH: 鸣谢页打开失败", it) }.isFailure
    }

    fun enter() {
        if (!timeline.enter()) return
        if (openedCredits) runCatching {
            navigator?.closeWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)
        }
        HudLaunchDefaults.requestOnGameStart()
        clickedMs = SystemClock.elapsedRealtime()
        loading = true
        Log.i("SpaceTraveler", "LAUNCH: 进入游戏")
    }

    suspend fun preload(editor: PortholeEditorHost) {
        editor.prepareLaunch(checkNotNull(rig).content)
        if (editor.initialFlightSave == null) editor.flightSound?.opening?.prepare()
        soundReady = true
    }

    fun tick(editor: PortholeEditorHost, dt: Float) {
        val layer = rig ?: return
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - clickedMs
        if (loading && !timeline.black && elapsed > 15000 && editor.roomScanStatus.phase == RoomScanPhase.SCANNING) {
            // 感知服务故障不能永久卡在开场，保留 RoomMonitor 日后的真实墙面更新。
            editor.supplyRoom(RoomScanOutcome.noWall(RoomScan("none://timeout", emptyList())))
        }
        val completed = if (!loading) 0f else when {
            !assetsReady -> .18f
            !soundReady -> .48f
            editor.roomScanStatus.phase == RoomScanPhase.SCANNING -> .68f
            !editor.launchModelsReady && elapsed < 12000 -> .87f
            else -> 1f
        }
        val placed = blackMs != 0L && (editor.cabinPlaced || now - blackMs > 10000L)
        timeline.step(dt, completed, placed)
        panelAmount = timeline.panel
        ringVisible = timeline.ring
        progress = timeline.progress
        light = timeline.light
        val viewer = editor.baseViewerPose()
        layer.render(viewer, timeline, dt)
        if (timeline.black && blackMs == 0L) {
            blackMs = now
            Log.i("SpaceTraveler", "LAUNCH: 全黑，开始布置")
            if (editor.initialFlightSave == null) {
                val earth = SolarSystemOpening.skyRotation(viewer.forward).rotate(SolarSystemOpening.earthStageDirection)
                editor.flightSound?.opening?.play(layer.content, viewer.eyeM + earth * PORTHOLE_SKY_RADIUS_M)
            }
            mount?.invoke()
            mount = null
        }
        if (timeline.finished) {
            Log.i("SpaceTraveler", "LAUNCH: 揭幕完成 ready=${editor.cabinPlaced}")
            finished = true
            release()
        }
    }

    fun release() {
        rig?.close()
        rig = null
        navigator = null
        mount = null
    }
}
