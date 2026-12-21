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
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.browser.adapter.BrowserWindowOwner
import com.spacetraveler.hud.HudLaunchDefaults
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.RoomScanOutcome
import com.spacetraveler.room.RoomScanPhase
import com.spacetraveler.sound.adapter.LaunchMusic
import com.spacetraveler.tablet.PortholeEditorHost
import com.spacetraveler.tutorial.TutorialScene
import kotlinx.coroutines.CancellationException

/** 启动和进舱复用同一 SpatialView，不跨 Stage 搬追踪坐标。 */
internal class LaunchScene(
    initialTutorial: Boolean = true,
    private val saveTutorialChoice: (Boolean) -> Unit = {},
) {
    val timeline = LaunchTimeline()
    val music = LaunchMusic()
    var panelAmount by mutableFloatStateOf(0f)
    var progress by mutableFloatStateOf(0f)
    var ringAlpha by mutableFloatStateOf(1f)
    var ringAngle by mutableFloatStateOf(0f)
    var ringVisible by mutableStateOf(false)
    var linkError by mutableStateOf(false)
    var loading by mutableStateOf(false)
        private set
    var finished by mutableStateOf(false)
        private set
    var startTutorial by mutableStateOf(initialTutorial)
        private set
    var teaching by mutableStateOf(false)
        private set
    var tutorial: TutorialScene? = null
        private set
    private var sky: TextureResource? = null
    private var paused = false
    private var soundReady = false
    private var rig: LaunchRig? = null
    private var tutorialTablet: Entity? = null
    private var tutorialConsole: Entity? = null
    private var mount: (() -> Unit)? = null
    private var navigator: SpatialNavigator? = null
    private var openedCredits = false
    private var clickedMs = 0L
    private var blackMs = 0L

    suspend fun attach(
        context: Context, content: SpatialViewContent, panel: Entity?, tablet: Entity?, console: Entity?,
        editor: PortholeEditorHost, navigator: SpatialNavigator?, bind: () -> Unit,
    ) {
        this.navigator = navigator
        mount = bind
        editor.stageFrame = StageToContentFrame(content)
        music.start(context.assets)
        rig = LaunchRig.create(context, content, checkNotNull(panel))
        tutorialTablet = tablet
        tutorialConsole = console
        Log.i("SpaceTraveler", "LAUNCH: 开场就绪")
    }

    fun credits() {
        if (!timeline.canEnter) return
        linkError = runCatching {
            val nav = checkNotNull(navigator)
            BrowserWindowOwner.state.navigateTo("resource://android/assets/browser/credits.html", "资源引用鸣谢")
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

    fun toggleTutorial() {
        if (!timeline.canEnter) return
        startTutorial = !startTutorial
        saveTutorialChoice(startTutorial)
    }

    fun supplySky(texture: TextureResource) {
        if (!finished) sky = texture
    }

    fun pauseTutorial(editor: PortholeEditorHost) {
        paused = true
        if (teaching) {
            tutorial?.pause()
            editor.tutorialCabin.reset()
        }
    }

    fun resumeTutorial() {
        paused = false
    }

    suspend fun preload(context: Context, editor: PortholeEditorHost) {
        val content = checkNotNull(rig).content
        editor.prepareLaunch(content)
        if (editor.initialFlightSave == null) editor.flightSound?.opening?.prepare()
        if (startTutorial) {
            try {
                val lesson = TutorialScene(context, content, tutorialTablet, tutorialConsole,
                    editor.immersiveChartHost.tutorialPreview())
                tutorial = lesson
                lesson.prepare(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SpaceTraveler", "TUTORIAL: 预载失败，直接进舱", e)
                closeTutorial()
            }
        }
        soundReady = true
    }

    fun tick(editor: PortholeEditorHost, dt: Float) {
        if (finished) return music.updateVolume()
        val layer = rig ?: return
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - clickedMs
        if (loading && !timeline.black && elapsed > 15000 && editor.roomScanStatus.phase == RoomScanPhase.SCANNING) {
            // 感知服务故障不能永久卡在开场，保留 RoomMonitor 日后的真实墙面更新。
            editor.supplyRoom(RoomScanOutcome.noWall(RoomScan("none://timeout", emptyList())))
        }
        val completed = if (!loading) 0f else when {
            sky == null -> .18f
            !soundReady -> .48f
            editor.roomScanStatus.phase == RoomScanPhase.SCANNING -> .68f
            !editor.launchModelsReady && elapsed < 12000 -> .87f
            else -> 1f
        }
        val placed = blackMs != 0L && (editor.cabinPlaced || now - blackMs > 10000L)
        if (!teaching) timeline.step(dt, completed, placed)
        editor.stagingCabin = timeline.black && !placed && !teaching
        panelAmount = timeline.panel
        ringVisible = timeline.ring
        progress = timeline.progress
        ringAlpha = timeline.ringAlpha
        if (ringVisible) ringAngle = (timeline.age * 120f) % 360f
        val viewer = editor.baseViewerPose()
        // 在全黑与装配之间运行独立练习。延后创建飞行会话，避免正式设备抢手势或写存档。
        val lesson = tutorial
        if (timeline.black && lesson != null) {
            if (!teaching) {
                teaching = true
                music.fadeOut(now)
            }
            music.updateVolume()
            layer.render(viewer, timeline, dt, teaching = true)
            if (paused) return
            try {
                if (!lesson.tick(editor.tutorialCabin, viewer, checkNotNull(sky), dt)) return
            } catch (e: Exception) {
                Log.e("SpaceTraveler", "TUTORIAL: 演示中断，恢复进舱", e)
            }
            editor.tutorialCabin.reset()
            closeTutorial()
        }
        layer.render(viewer, timeline, dt)
        if (timeline.black && blackMs == 0L) {
            editor.stagingCabin = true
            blackMs = now
            Log.i("SpaceTraveler", "LAUNCH: 全黑，开始布置")
            mount?.invoke()
            mount = null
        }
        if (timeline.finished) {
            Log.i("SpaceTraveler", "LAUNCH: 揭幕完成 ready=${editor.cabinPlaced}")
            val crossfade = music.fadeOut(now)
            val opening = editor.flightSound?.opening
            if (editor.initialFlightSave == null && opening != null) {
                val earth = SolarSystemOpening.skyRotation(viewer.forward).rotate(SolarSystemOpening.earthStageDirection)
                opening.play(layer.content, opening.emitterPosition(viewer.eyeM, earth),
                    fadeInStart = if (crossfade) now else null)
            }
            finished = true
            releaseVisuals()
        }
    }

    fun release() {
        music.close()
        releaseVisuals()
    }

    private fun closeTutorial() {
        teaching = false
        tutorial?.close()
        tutorial = null
    }

    private fun releaseVisuals() {
        closeTutorial()
        sky = null
        tutorialTablet = null
        tutorialConsole = null
        rig?.close()
        rig = null
        navigator = null
        mount = null
    }
}
