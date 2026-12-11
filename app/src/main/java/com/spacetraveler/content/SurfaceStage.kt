package com.spacetraveler.content

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.debug.command.DebugCommand
import com.spacetraveler.debug.command.DebugCommandChannel
import com.spacetraveler.debug.command.DebugCommandInbox
import com.spacetraveler.debug.perf.PerfLiveReporter
import com.spacetraveler.debug.perf.ProbeMeter
import com.spacetraveler.debug.command.SCENE_LOG_DEFAULT_INTERVAL_SECONDS
import com.spacetraveler.debug.command.SCENE_LOG_MAX_INTERVAL_SECONDS
import com.spacetraveler.debug.command.SCENE_LOG_MIN_INTERVAL_SECONDS
import com.spacetraveler.debug.command.describe
import com.spacetraveler.debug.probe.scene.SceneObjectInventory
import com.spacetraveler.debug.probe.scene.SceneObjectProbe
import com.spacetraveler.debug.probe.scene.SceneObjectSnapshot
import com.spacetraveler.SURFACE_STAGE_ID
import com.spacetraveler.egress.EgressHandoverLatch
import com.spacetraveler.egress.EgressPrompt
import com.spacetraveler.egress.EgressPromptButton
import com.spacetraveler.egress.EgressPromptKind
import com.spacetraveler.egress.SurfaceHandover
import com.spacetraveler.egress.adapter.EgressPromptRig
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.HudSurfaceContext
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.adapter.ControllerRaySource
import com.spacetraveler.hud.adapter.HudDeckRig
import com.spacetraveler.interaction.SpatialClick
import com.spacetraveler.interaction.adapter.SpatialInputHub
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.interaction.adapter.spatialHoverInput
import com.spacetraveler.interaction.adapter.spatialTapInput
import com.spacetraveler.hud.hudSurfacePagesOf
import com.spacetraveler.locomotion.Holoport
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin
import com.spacetraveler.media.MediaDebugPort
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.media.adapter.MediaStageTransition
import com.spacetraveler.navigation.SurfaceGeo
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.surface.cloud.CloudStatusText
import com.spacetraveler.surface.ShipLamp
import com.spacetraveler.sound.AudioListeningStage
import com.spacetraveler.sound.ShipCueChannel
import com.spacetraveler.sound.ShipCueRoute
import com.spacetraveler.sound.SoundCue
import com.spacetraveler.sound.adapter.ShipSpatialCues
import com.spacetraveler.tablet.EyeRaySource
import com.spacetraveler.tablet.HeadPose
import com.spacetraveler.tablet.HmdPoseSource
import com.spacetraveler.tablet.toContentDirectionOrSelf
import com.spacetraveler.tablet.toContentPointer
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.adapter.createStarMapTexture
import com.spacetraveler.window.probe.WindowLayerDepthProbe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SURFACE_STAGE = "SpaceTraveler"

/**
 * 地表 Stage 的天球半径（米）。**实验值 1000**，用来验证"天空穹顶网格烘得太小、
 * 靠实体缩放推到 2.7 km 之后不出像素"这一假设（见本轮排查记录）。
 * 定稿后要么回到 [PORTHOLE_SKY_RADIUS_M]，要么把这条实验值写进 BUG 记录里的根因。
 */
private const val SURFACE_STAGE_SKY_RADIUS_M = 1_000f

/**
 * 状态行里"基准反弹份额"与"有效份额"**打印**成不同值时用的阈值（无单位，0–1 份额）。
 *
 * 0.005 = 状态行保留两位小数下的半个最小位：小于它两个数打印出来一样，
 * 再拼一句"（有效=0.40）"只会让那一行变长而不带信息。
 */
private const val BOUNCE_READOUT_EPSILON = 0.005f

/** 纳秒 / 秒。`scene objects log` 的间隔换算用（间隔是秒，时钟是纳秒）。 */
private const val NANOS_PER_SECOND = 1_000_000_000L

/**
 * 地表 Stage 的**产品路径**（`P4-D6d`）。
 *
 * ## 两条入口，一条产品一条取证
 *
 * | 入口 | 条件 | 打开的内容 |
 * | --- | --- | --- |
 * | `egress` 调试指令 / 未来舱门交互 | 交接槽里有 [SurfaceHandover] | 真地表世界（地形 + 天空 + 飞船 + 加载遮罩） |
 * | 启动参数 `--ez ... OPEN_SURFACE_STAGE true` | 交接槽为空 | 最小探针场景（三块纯色几何，验"Full 能不能画虚拟内容"） |
 *
 * 探针路径**保留**，因为它验的是平台能力（`StageStyle.Full` 的合成），与地表世界的内容无关；
 * 删掉它以后每次换 SDK 都要重新发明同样的三块板子。
 *
 * ## 一致性从哪来（`docs/design/surface-world.md` §2）
 *
 * - I1 地形：`SurfaceHandover.field` 是舱内**正在用的那个实例**，不是按种子重建；
 * - I2 天空：太阳方向 / 天球旋转 / 地平线色全部走与舱内同一套 `groundSkyLook` + `PortholeSpace` API；
 * - I3 视点：地形锚点钉在进场那一刻的脚下（[SurfaceWorldRig] 内部），人从世界上走过去。
 */
@Composable
fun SurfaceStage() {
    val context = LocalContext.current
    // 交接单只读一次：读走即清空，否则下次回舱再出舱会拿到上一颗天体的参数。
    // 槽空时退回"上次消费的那份"：同一进程里地表 Stage 被平台重建时，
    // 世界参数必须与上一帧一致（否则地形突变到探针几何）。
    val handover = remember { EgressHandoverLatch.consumeOrLast() }
    if (handover == null) {
        Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 交接槽为空 —— 走探针场景（平台能力验证）")
        SurfaceProbeStage()
        return
    }
    val navigator =
        runCatching { LocalSpatialNavigator.current }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 取不到容器导航句柄 -> ${it.message}") }
            .getOrNull()
    SurfaceWorldStage(handover = handover, context = context, navigator = navigator)
}

/**
 * 真地表世界的组合根：装配 → 每帧推进 → 收尾。
 *
 * @param handover 舱内交接单（高度场实例 / 天体 / 太阳 / 天球旋转）
 * @param context 读星表与（将来）画质设置用；内部只取 `applicationContext`
 * @param navigator 回舱要用的导航句柄；`null` = 回舱入口不可用（其余照常）
 */
@Composable
private fun SurfaceWorldStage(
    handover: SurfaceHandover,
    context: Context,
    navigator: SpatialNavigator?,
) {
    val scene = remember(handover) { SurfaceWorldScene(context, handover) }

    // 回舱：由场景在收到 `board` 指令时回调到这里。真正的 `closeStage() → openStage(Mixed)`
    // 交给进程级 `EgressStageTransition` —— 关掉本 Stage 会销毁这棵组合树。
    LaunchedEffect(scene, navigator) {
        scene.onBoardRequested = { reason ->
            if (navigator == null) {
                false
            } else {
                EgressStageTransition.requestCabin(navigator, reason = reason)
            }
        }
        // hud-4「多媒体浏览器」与 `media open` 共用这条出口：地表没有平板实体，
        // 视频要能播就必须能直接开系统多媒体显示屏窗口（同 id + tag = 复用 / 提到前台）。
        scene.onOpenMediaBrowser = {
            if (navigator == null) {
                "多媒体浏览器：没有导航句柄，打不开窗口"
            } else {
                // 记账：沉浸播放结束后要回到**地表**，而不是舱内（2026-12-07 需求第 4 条）
                MediaStageTransition.noteOriginStage(SURFACE_STAGE_ID)
                runCatching {
                    navigator.openWindowContainer(
                        MediaPanelSpec.WINDOW_ID,
                        MediaPanelSpec.WINDOW_TAG,
                    )
                }.fold(
                    onSuccess = { "多媒体浏览器：已请求打开（${MediaPanelSpec.WINDOW_ID}）" },
                    onFailure = { "多媒体浏览器：打开失败 -> ${it.message}" },
                )
            }
        }
    }

    DisposableEffect(scene) {
        onDispose { scene.release() }
    }

    SpatialView(
        Modifier.fillMaxSize()
            // 平台空间输入（标准链路，见 docs/design/interaction-standard.md）：
            // 悬停给高亮，点击给动作。两者必须是两个 `pointerInput` 块（KB 06 §4.2）。
            // 模拟器不给可用落点时这两条什么都不派发，手柄射线路径照常。
            .spatialHoverInput(
                context,
                { x, y, z -> scene.spacePointOf(x, y, z) },
            ) { point, _, _ -> scene.hoverAt(point) }
            .spatialTapInput(
                context,
                { x, y, z -> scene.spacePointOf(x, y, z) },
            ) { click -> scene.tapAt(click) },
        // 两个 lambda 都调 attach：`content` 每次重组都会重跑，`initial` 只跑一次；
        // 两者先后顺序不保证，attach 必须幂等（与 `UniverseStage` 同一条纪律）。
        { content, _ -> scene.attach(content) },
        {}, // 不登记面板附件：地表世界没有 Compose 面板
        { content, _ -> scene.attach(content) },
    )

    // 帧循环：地形流式 / 天空 / 遮罩都按真实时间推进（与舱内同一节奏）。
    LaunchedEffect(scene) {
        var previousFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val intervalNanos = if (previousFrameNanos == 0L) 0L else frameNanos - previousFrameNanos
                val deltaSeconds =
                    if (previousFrameNanos == 0L) 0f
                    else (frameNanos - previousFrameNanos).toFloat() / 1_000_000_000f
                previousFrameNanos = frameNanos
                val bodyStartNanos = System.nanoTime()
                scene.frame(deltaSeconds)
                // 地表 Stage 有自己的帧循环：主舞台的 FrameBudgetMeter 看不到它，
                // 所以单独记一条 `loop:surface`（帧率 + 我们占了多少），供 `PERF-LIVE` 自报。
                ProbeMeter.recordLoop("loop:surface", intervalNanos, System.nanoTime() - bodyStartNanos)
                PerfLiveReporter.tick(frameNanos)
            }
        }
    }
}

/**
 * 地表世界的实体与资源持有者（**只建一次**，`SpatialView` 的 content lambda 会重跑）。
 *
 * ## 生命周期
 *
 * [attach]（建宇宙世界 + 地形 rig + 异步装飞船）→ [frame] 每帧 → [release]（先 rig，
 * 再 space，最后贴图与调试通道）。任何一步失败都降级：少画一样，不把异常抛给 Stage。
 */
private class SurfaceWorldScene(
    context: Context,
    private val handover: SurfaceHandover,
) {

    /** 应用上下文：星表与贴图的来源；不持有 Activity。 */
    private val appContext: Context = context.applicationContext

    /** 进程内主线程作用域：跟场景走（`release` 取消），不碰 `GlobalScope`。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 头部追踪适配层：地表 Stage 没有 `PortholeEditorHost`，眼位只能自己取。 */
    private val hmd = HmdPoseSource()

    /**
     * 眼球注视射线：地表弹窗与 HUD 的"看着就指"用它，没数据时退回 [hmd] 的头朝向。
     *
     * 构造时传 Activity 上下文，只为一次性申请 `EYE_TRACKING`（见 `tablet/EyeRaySource`）；
     * 拿不到数据不影响任何画面状态，只是退回"头往哪看 = 指向哪"。
     */
    private val eyeRay = EyeRaySource(context)

    /** 调试指令队列：本 Stage 自己的；谁消费由 [DebugCommandChannel] 裁定。 */
    private val debugInbox = DebugCommandInbox()

    /** 本 Stage 是否已成为调试通道的活跃消费者。 */
    private var debugChannelActive: Boolean = false

    /** 已经 [release] 交还过身份（之后即使组合根还在调 [update] 也不许重新 claim）。 */
    private var debugChannelReleased: Boolean = false

    /** `claim` 连续失败次数；只用于限流打日志（前 3 次 + 每 300 次）。 */
    private var debugBindFailures: Int = 0

    /** 回舱请求的处理者（组合根注入；返回 `false` = 已有切换在跑）。 */
    var onBoardRequested: ((String) -> Boolean)? = null

    private var content: SpatialViewContent? = null
    private var space: PortholeSpace? = null
    private var rig: SurfaceWorldRig? = null

    /**
     * 追踪空间（Stage）→ 本 Stage 内容空间的换算器。
     *
     * 每个 `SpatialView` 的内容原点不同，换算锚点必须跟着 [content] 实例重建，
     * 不能借用舱内那一个（舱内实测 `|T| = 25.6 cm`，只对那一份容器成立）。
     */
    private var stageFrame: StageToContentFrame? = null

    /** 地表"是否返回驾驶舱？"弹窗（头随 HUD，与舱内出舱弹窗同一套状态机）。 */
    private var egressPromptRig: EgressPromptRig? = null

    /**
     * 地表四屏 HUD（随头跟随；摆位 / 开合 / 命中复用舱内那批纯函数）。
     *
     * 2026-12-07 之前这里**只有内容装配**（`hudSurfacePagesOf`）没有实体，
     * 所以出舱后 HUD 整层不见。现在由 [hudDeck] 挂在同一个 content 上。
     */
    private var hudDeck: HudDeckRig? = null

    /**
     * 平台空间点击的优先级路由器（本 Stage 自有；舱内那份在 `PortholeEditorHost`）。
     *
     * 写者只有 `spatialTapInput` 回调（Compose 输入线程），读者只有各面自己的帧推进；
     * 每个面自己管自己的状态，路由只负责"这一下归谁"（`SpatialSurface` 单一所有者）。
     */
    private val spatialInput = SpatialInputHub(logTag = TAG_SURFACE_STAGE)

    /**
     * 平台悬停（眼追 / 指尖 / 鼠标）落在哪个面上就喂给谁（**Compose 输入线程**）。
     *
     * @param pointM 平台给的 Stage 坐标落点（米）
     */
    fun hoverAt(pointM: Vec3) {
        spatialInput.hoverAt(pointM)
    }

    /**
     * 视图局部像素 → 场景空间（米）—— 平台落点换算的唯一入口。
     *
     * @param x 视图局部像素 x
     * @param y 视图局部像素 y（向下为正）
     * @param z 视图局部像素深度
     * @return 场景空间坐标（米）；容器未就绪 / 换算失败时 `null`（调用方不派发）
     */
    fun spacePointOf(x: Float, y: Float, z: Float): Vec3? = spatialInput.spacePointOf(x, y, z)

    /**
     * 平台点击（眼追捏合 / 指尖戳 / 鼠标）→ 优先级路由（**Compose 输入线程**）。
     *
     * 面只记录"被点到了谁"，真正的动作留给下一帧的 [frame] 执行 ——
     * 切 Stage / 拆场景不能发生在输入回调里。
     *
     * @param click 平台点击（含 3D 落点与输入种类）
     */
    fun tapAt(click: SpatialClick) {
        spatialInput.tapAt(click)
    }

    /**
     * 打开系统多媒体显示屏窗口的处理者（组合根注入；返回一行回执）。
     *
     * hud-4 的「多媒体浏览器」与调试指令 `media open` 共用这一条出口 ——
     * 地表没有平板实体，视频要能播就必须能直接开系统窗口。
     */
    var onOpenMediaBrowser: (() -> String)? = null

    /** 上一帧弹窗是否显示；喂给 `EgressPrompt.update` 的迟滞。 */
    private var boardPromptWasVisible: Boolean = false

    /** 玩家按过取消后压住弹窗，直到走出退出半径（0.75 m）。 */
    private var boardPromptCancelled: Boolean = false

    /**
     * 回舱弹窗是否"已武装"（走过一次出光束区）。
     *
     * 出舱落点就在接引光柱上，而回舱触发中心也是它（`boardingBeaconXZ`）——
     * 不武装的话，刚落到地表的第一帧就会问「是否返回驾驶舱？」，玩家还没站稳就撞上弹窗。
     * 用户原话是"**进入**飞船尾部光束区域"，所以必须先离开一次再走进来才算"进入"。
     *
     * 置真的条件：距离 > `BOARD_EXIT_RADIUS_M`（0.75 m）；只在切到地表时重置为 `false`。
     */
    private var boardPromptArmed: Boolean = false

    /** 弹窗贴图的单线程执行器（`TextureResource.create` 是 0.8 s 级开销，不能在主线程）。 */
    private val hudUploadExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "SurfaceEgressPromptTexture").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }

    /** 手柄射线与扳机点击；地表 Stage 没有 `PortholeEditorHost`，只能自己持一份。 */
    private val controllerRay = ControllerRaySource()

    /**
     * **地表起降声的空间音频**：声源在飞船中心（开发人员 2026-12-09 口径）。
     *
     * 人在舱内时那条音效由全局 `SoundPool` 播、人在此时地表时由这里播 —— 两者不可能同时活着：
     * 出舱 / 回舱都是 `closeStage()` + `openStage()`，前一个 Stage 的宿主连同播放器一起销毁。
     * 真正的"该谁播"在纯领域 `sound/ShipCueRoute` 里裁决，这里只执行它的结论。
     *
     * 单机阶段产品路径不会调它（玩家要起飞只能先回舱），联机事件源接进来时才用；
     * 目前唯一的入口是调试通道 `sound ship <cue>`。
     */
    private val shipSpatialCues = ShipSpatialCues(appContext)

    /**
     * 地表回舱弹窗的调试射线（`hud ray` 注入）。
     *
     * 模拟器不派发手柄位姿 / 扳机（KB C37），而回舱弹窗是**头随**的：注视永远落在面板中心、
     * 永远点不到左右按钮。没有这条注入，"弹窗 → 确认 → 切回舱内"在模拟器上一行都验不到。
     * `null` = 用真实手柄射线。
     */
    private var debugBoardRay: HudPointer? = null

    /** 手柄追踪是否已启动（`release` 只停一次）。 */
    private var controllerStarted: Boolean = false

    /**
     * `scene objects log` 是否开着（按类别打印**已实例化**物体的状态）。
     *
     * 地表 Stage 与舱内各自一份：两边是不同的容器与实体树，共用一份开关会让
     * "在舱内打开、出舱后还在打"变成隐式行为。
     */
    private var sceneObjectLogEnabled = false

    /** 周期日志的打印间隔（秒）；夹取范围见 `SCENE_LOG_MIN/MAX_INTERVAL_SECONDS`。 */
    private var sceneObjectLogIntervalSeconds = SCENE_LOG_DEFAULT_INTERVAL_SECONDS

    /** 上一次打印 `SCENE-LOG` 的时刻（`System.nanoTime`）；0 = 还没打过，下一帧立刻打一次。 */
    private var sceneObjectLogLastNanos = 0L

    /** 本类自建的银河带贴图（`PortholeSpace` 不持有所有权，`release` 里由本类关）。 */
    private var skyTexture: TextureResource? = null

    /** 是否已经为当前 content 建过一次（防重入：`attach` 会被重组反复调用）。 */
    private var built = false

    /**
     * 本帧头姿（**内容空间**）。
     *
     * 平台 `HMDTrackingProvider` 报 Stage 坐标；地表 Stage 的眼高判定、回舱弹窗距离、
     * HUD 摆位、地形跟随全部与 content 实体比较，所以在这里统一换算一次。
     * 锚点不可用时原样返回（等价于修复前行为，便于 A/B）。
     *
     * @return 头位与头向都换到内容空间；没有头姿时 `null`（调用方沿用旧值/兜底）
     */
    private fun contentHeadPose(): HeadPose? {
        val head = hmd.current() ?: return null
        val frame = stageFrame ?: return head
        return HeadPose(
            positionM = frame.toContent(head.positionM),
            forward = frame.toContentDirection(head.forward),
        )
    }

    /**
     * 装配（幂等）。
     *
     * @param content 场景内容容器；与上次不是同一个实例时整段重建（平台可能换容器）
     */
    fun attach(content: SpatialViewContent) {
        if (built && this.content === content) return
        // 平台落点换算的锚点：即使在"content 没变"的早退分支之前也要写，
        // 因为空输入的 Stage 首帧可能先调一次 attach 再重组。
        spatialInput.attachContent(content)
        if (built) {
            Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: content 实例变了，重建地表世界")
            release()
        }
        this.content = content
        // 换算锚点跟着容器实例走：地表 Stage 与舱内 Stage 的内容原点不是同一个
        stageFrame = StageToContentFrame(content)
        // 重建时 release() 已经把身份交还，这里清掉“已交还”标记，允许重新 claim
        debugChannelReleased = false
        debugChannelActive = false
        runCatching { build(content) }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 地表世界装配失败 -> ${it.message}") }
    }

    /** 每帧推进（主线程）。 */
    fun frame(deltaSeconds: Float) {
        // 顺序契约见 `frame.SurfaceFrameStage`：DEBUG_CLAIM → DEBUG_DRAIN → SCENE_LOG_TICK →
        // （rig.update 内的 EYE_ANCHOR … FRAME_READOUT）→ SKY_LAYER_PUMP。
        // 交接可能还没轮到本 Stage（舱内宿主尚未 release），每帧补一次 claim ——
        // 拿到身份后本方法内部直接早退，代价是一次布尔判断
        claimDebugChannel()
        drainDebugCommands()
        tickSceneObjectLog()
        val rig = rig ?: return
        val pose = contentHeadPose()
        val tick =
            ProbeMeter.measure("surface.rigUpdate") {
                rig.update(pose?.positionM, pose?.forward, FLOOR_Y_M, deltaSeconds.toDouble())
            }
        // 飞船起降声的空间音源：每帧跟着船体中心（船不动时是同一处，联机时可移动）
        ProbeMeter.measure("surface.shipCues") { shipSpatialCues.advance(rig.shipCenterStageM()) }
        // 星点 / 晕圈 / 深空三层可能要补挂（资源池紧张时首次会失败，见 `attachSkyLayers` 的注释）
        ProbeMeter.measure("surface.skyLayers") { space?.pumpSkyLayers() }
        // 扳机每帧只能被一个消费者认领：回舱弹窗优先（它盖在视野中央），
        // 弹窗没认领才轮到四屏 HUD —— 否则"点弹窗确认"会同时点中背后那块 hud-4。
        val triggerClicked = controllerRay.consumeTriggerClick()
        val promptConsumedClick =
            ProbeMeter.measure("surface.prompt") {
                advanceBoardPrompt(pose, triggerClicked, deltaSeconds)
            }
        ProbeMeter.measure("surface.hud") {
            advanceSurfaceHud(pose, deltaSeconds, triggerClicked && !promptConsumedClick)
        }
        if (!tickLogged && tick.residentChunks > 0) {
            tickLogged = true
            Log.i(
                TAG_SURFACE_STAGE,
                "SURFACE-STAGE: 首批地形在画 块=${tick.residentChunks}/${tick.wantedChunks} " +
                    "眼高=${"%.2f".format(tick.eyeAboveGroundM)}m 遮罩=${tick.curtain}",
            )
        }
    }

    /**
     * 每帧推进**地表回舱弹窗**（"是否返回驾驶舱？"）。
     *
     * ## 触发口径（用户原话）
     *
     * "回舱则是进入飞船尾部光束区域，hud 弹窗『是否返回驾驶舱？』点击确认则黑屏加载回房间驾驶舱"。
     *
     * - 触发中心 = 接引光柱落点（[SurfaceWorldRig.boardingBeaconXZ]），与画出来的光柱同一个坐标；
     * - 进入 0.60 m 显示、离开 0.75 m 消失（`EgressPrompt` 的 BOARD 档迟滞）；
     * - 确认走 [onBoardRequested]（组合根 → `EgressStageTransition.requestCabin`），
     *   本类不直接切 Stage；
     * - 取消压到走出退出半径为止。
     *
     * @param pose 本帧头姿；`null` = 平台还没给（弹窗保持隐藏，不拿兜底眼位误触发）
     * @param triggerClicked 本帧是否有一次扳机点击（已由调用方从输入源取出，**本方法只在需要时认领**）
     * @return 本次点击是否被弹窗消费（`true` = HUD 不许再拿它做点击）
     */
    private fun advanceBoardPrompt(pose: HeadPose?, triggerClicked: Boolean, deltaSeconds: Float): Boolean {
        val worldRig = rig
        val beacon = worldRig?.boardingBeaconXZ()
        val promptContent = content
        if (pose == null || beacon == null || promptContent == null) {
            egressPromptRig?.hide()
            boardPromptWasVisible = false
            return false
        }
        val eye = pose.positionM
        val distanceM = kotlin.math.hypot(eye.x.toDouble() - beacon.xM, eye.z.toDouble() - beacon.zM)
        if (!boardPromptArmed && distanceM > EgressPrompt.BOARD_EXIT_RADIUS_M) {
            boardPromptArmed = true
            Log.i(TAG_SURFACE_STAGE, "BOARD: 已走出光束区，回舱提示武装（再走进来才会问）")
        }
        if (boardPromptCancelled && distanceM > EgressPrompt.BOARD_EXIT_RADIUS_M) {
            boardPromptCancelled = false
        }
        val decision =
            EgressPrompt.update(
                kind = EgressPromptKind.BOARD,
                distanceM = distanceM,
                wasVisible = boardPromptWasVisible,
            )
        boardPromptWasVisible = decision.visible
        val shouldShow = decision.visible && boardPromptArmed && !boardPromptCancelled
        val prompt =
            egressPromptRig
                ?: EgressPromptRig.create(promptContent, EgressPromptKind.BOARD, hudUploadExecutor)?.also {
                    egressPromptRig = it
                    spatialInput.register(it) { point -> it.hoverAt(point) }
                    Log.i(TAG_SURFACE_STAGE, "BOARD: 回舱弹窗已建（贴图后台生成，已接平台空间输入）")
                }
        val viewer = HudViewerPose(eyeM = eye, forward = pose.forward)
        prompt?.tick(
            viewer = viewer,
            shouldShow = shouldShow,
            // 悬停高亮判与点击同一条射线（调试注入 → 手柄 → 注视兜底）
            pointer =
                debugBoardRay?.let { HudPointer(originM = eye, direction = it.direction) }
                    ?: stageFrame.toContentPointer(controllerRay.currentRay())
                    ?: stageFrame.toContentPointer(eyeRay.currentRay())
                    ?: HudPointer(originM = eye, direction = pose.forward),
            deltaSeconds = deltaSeconds,
        )
        if (!shouldShow || prompt == null) return false
        // 平台点击（眼追捏合 / 指尖戳 / 鼠标）排在最前：与手柄点击走**同一个出口**，
        // 只是不经过自建射线（平台已经给了 3D 落点）
        var clickedButton = prompt.takePlatformActivation()
        if (clickedButton != null) {
            Log.i(TAG_SURFACE_STAGE, "BOARD: 平台点击 落点=$clickedButton")
        } else if (triggerClicked) {
            // 调试射线只记方向：原点必须取**当前**眼位，否则玩家走动后射线会从旧位置射出
            val ray =
                debugBoardRay?.let { HudPointer(originM = eye, direction = it.direction) }
                    ?: stageFrame.toContentPointer(controllerRay.currentRay())
                    ?: stageFrame.toContentPointer(eyeRay.currentRay())
                    ?: HudPointer(originM = eye, direction = pose.forward)
            clickedButton = prompt.hitTest(ray)
            Log.i(
                TAG_SURFACE_STAGE,
                "BOARD: 弹窗点击 落点=${clickedButton ?: "面板外"}",
            )
        } else {
            return false
        }
        when (clickedButton) {
            EgressPromptButton.CONFIRM -> {
                val accepted = onBoardRequested?.invoke("回舱光束弹窗确认") ?: false
                Log.i(TAG_SURFACE_STAGE, "BOARD: 弹窗确认 → ${if (accepted) "已受理" else "未受理"}")
                if (accepted) {
                    prompt.hide()
                    boardPromptWasVisible = false
                }
            }
            EgressPromptButton.CANCEL -> {
                boardPromptCancelled = true
                prompt.hide()
                Log.i(TAG_SURFACE_STAGE, "BOARD: 弹窗取消 → 本次走进光束不再询问")
            }
            null -> Unit
        }
        // 只要弹窗在场，扳机这一下就归它：点"面板外"是明确的不确认，不该穿透到背后的 hud-4
        return true
    }

    /**
     * 每帧推进**地表四屏 HUD**（随头跟随、视线展开、手柄指向 / 点击）。
     *
     * 指向优先级：调试注入射线（`hud ray`）→ 真实手柄射线 → 注视。
     * 模拟器不派发手柄位姿（KB C37），所以没有前两者时用注视也能验"看着哪一屏展开哪一屏"。
     *
     * @param pose 本帧头姿；`null` = 平台还没给（按 [HmdPoseSource.DEFAULT_HEAD_POSE] 兜底，
     *   **不跳过这一帧**：跳过会让四屏一直停在"不可见"，表现为"天体世界没有 HUD"。
     *   头姿随后到达时摆位是阻尼跟随，不会硬跳）
     * @param deltaSeconds 距上一帧的秒数
     * @param triggerClicked 本帧扳机点击（**已被回舱弹窗消费的不要再传进来**）
     */
    private fun advanceSurfaceHud(pose: HeadPose?, deltaSeconds: Float, triggerClicked: Boolean) {
        val deck = hudDeck ?: return
        val head = pose ?: HmdPoseSource.DEFAULT_HEAD_POSE
        val eye = head.positionM
        val controllerPointer =
            debugBoardRay?.let {
                HudPointer(
                    originM = eye,
                    direction = stageFrame.toContentDirectionOrSelf(it.direction),
                )
            }
                ?: stageFrame.toContentPointer(controllerRay.currentRay())
        // 没有手柄时用**眼球**注视射线（只动眼不转头也要跟），再没有才退回头朝向
        val pointer =
            controllerPointer ?: stageFrame.toContentPointer(eyeRay.currentRay()) ?: HudPointer(originM = eye, direction = head.forward)
        val gripHeld =
            controllerPointer != null && controllerRay.gripSignalSeen() && controllerRay.gripHeld()
        deck.update(
            eyeM = eye,
            forward = head.forward,
            pointer = pointer,
            fromController = controllerPointer != null,
            gripHeld = gripHeld,
            triggerClicked = triggerClicked,
            deltaSeconds = deltaSeconds,
        )
    }

    /** 释放（幂等）：先 rig，再宇宙世界，最后自建贴图与调试通道身份。 */
    fun release() {
        runCatching { scope.cancel() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 取消作用域失败 -> ${it.message}") }
        // 只交还消费者身份，端口由 DebugCommandChannel 进程内持有（审查 R10）
        DebugCommandChannel.release(debugInbox)
        debugChannelActive = false
        debugChannelReleased = true
        // 平台空间输入注册表：面已随各自的 rig 释放，这里只清路由表
        spatialInput.clear()
        // 回舱弹窗：实体挂在 content 下，必须在地表 rig / 宇宙世界之前释放
        runCatching { egressPromptRig?.close() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "BOARD: 弹窗释放失败 -> ${it.message}") }
        egressPromptRig = null
        // 四屏 HUD 也在 content 下：在 rig / 宇宙世界之前释放（先关贴图，再拆容器）
        runCatching { hudDeck?.release() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "HUD: 四面板释放失败 -> ${it.message}") }
        hudDeck = null
        boardPromptWasVisible = false
        boardPromptCancelled = false
        boardPromptArmed = false
        if (controllerStarted) {
            controllerStarted = false
            runCatching { controllerRay.stop() }
                .onFailure { Log.w(TAG_SURFACE_STAGE, "BOARD: 停止手柄追踪失败 -> ${it.message}") }
        }
        hudUploadExecutor.shutdownNow()
        // 空间音效实体也挂在 content 下：必须在地表 rig / 宇宙世界之前释放
        runCatching { shipSpatialCues.close() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SOUND-SHIP: 空间音效释放失败 -> ${it.message}") }
        runCatching { rig?.release() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 地表 rig 释放失败 -> ${it.message}") }
        rig = null
        runCatching { space?.dispose() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 宇宙世界释放失败 -> ${it.message}") }
        space = null
        runCatching { skyTexture?.close() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 银河带贴图释放失败 -> ${it.message}") }
        skyTexture = null
        runCatching { hmd.stop() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 停止头显追踪失败 -> ${it.message}") }
        runCatching { eyeRay.stop() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 停止眼动追踪失败 -> ${it.message}") }
        content = null
        stageFrame = null
        built = false
        // 容器已死：周期日志必须一起停，否则下一帧会去遍历一个空容器（读数全是 0 看着像"场景空了"）
        sceneObjectLogEnabled = false
        sceneObjectLogLastNanos = 0L
        Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 地表世界已释放")
    }

    /**
     * 真正建世界：星表 → 天球贴图 → 宇宙世界 → 地形 rig → 异步飞船 → 调试通道。
     *
     * 顺序不能换：`TerrainSurfaceRig` 需要 `sharedUniverseWorldRoot()` 已存在；
     * 飞船是 `Entity.loadSuspend`（主线程协程），放在最后才不会拖住地形首帧。
     */
    private fun build(content: SpatialViewContent) {
        val catalog = StarCatalog.load(appContext)
        if (catalog == null) {
            Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 星表加载失败，天球只画程序化银河带")
        }
        val deepSky = DeepSkyCatalog.load(appContext)
        // 初版天球贴图走**程序化**（1024×512，约 0.7 MB）：解码 2K/4K 全景要 0.1–0.5 s
        // 且会多占 3–33 MB 池子，而地表世界里它大部分时间被大气穹顶与地形挡住。
        // 这一版先把"地形 + 天空 + 飞船"跑通；换真图只需在这里换成 `loadHomeGalaxyPanorama`。
        val texture = createStarMapTexture(catalog, SKY_TEXTURE_WIDTH_PX, SKY_TEXTURE_HEIGHT_PX)
        skyTexture = texture

        val portholeSpace =
            PortholeSpace(
                content = content,
                texture = texture,
                catalog = catalog,
                deepSky = deepSky,
                skyRadiusM = SURFACE_STAGE_SKY_RADIUS_M,
            )
        space = portholeSpace

        hmd.start()
        controllerStarted = controllerRay.start()
        // 眼追是一次性申请 + 每秒最多重试一次：没授权时它自己弹窗，不阻塞这一帧
        eyeRay.start()
        val eye = contentHeadPose()?.positionM ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
        val worldReady = portholeSpace.createSurfaceWorld(eye)
        Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 无 Portal 宇宙世界就绪=$worldReady 眼位=$eye")

        val world =
            SurfaceWorldRig(
                content = content,
                space = portholeSpace,
                skyRadiusM = SURFACE_STAGE_SKY_RADIUS_M,
                context = appContext,
            )
        rig = world
        // 飞船起降声的空间音源实体挂在同一个容器上（此刻容器已就绪）
        shipSpatialCues.bindContent(content)
        // 穿门回舱：跨过舱外门的净开口就回舱（R3 / R5）。rig 不认识"回舱"这个词，
        // 只把请求交给组合根 —— 组合根再走进程级 `EgressStageTransition`。
        world.onDoorTraversal = { reason -> onBoardRequested?.invoke(reason) ?: false }
        // 系统默认点击手势（捏合）走与手柄扳机同一条通道：回舱弹窗 / HUD 判定不分输入来源。
        world.onPinchTap = { controllerRay.injectClick() }
        world.attach(handover)
        // 四屏 HUD：与舱内同一套摆位 / 开合 / 命中，内容来自 `hudSurfacePagesOf`。
        // 建不出来（网格 / 实体失败）只是 HUD 不显示，不影响地形与走动。
        val deck = HudDeckRig(pagesSource = ::hudSurfacePages, onRowActivated = ::activateHudRow)
        hudDeck = deck
        if (!deck.attach(content, eye)) {
            Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 地表四面板 HUD 未建起来（只有内容没有实体）")
        }
        // 平台可点面（BUG-0303）：眼追捏合 / 指尖戳从这条链路进来，与手柄扳机同一语义
        spatialInput.register(deck.tapSurface)
        // 剑指竖直滑动（用户 2026-12-07 需求第 1 条）：下滑=显示 HUD、上滑=隐藏 HUD。
        // 不再有「开启 / 隐藏 HUD」按钮 —— 手势本身就是开关，少一个要瞄准的实体。
        world.onSwordSwipe = { event ->
            val eyeNow = contentHeadPose()?.positionM ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
            val reply =
                when (event) {
                    is com.spacetraveler.avatar.gesture.SwordSwipeEvent.Down ->
                        deck.setVisible(visible = true, eyeM = eyeNow)
                    is com.spacetraveler.avatar.gesture.SwordSwipeEvent.Up ->
                        deck.setVisible(visible = false, eyeM = eyeNow)
                }
            Log.i(TAG_SURFACE_STAGE, "HUD-SWIPE: ${event.describe()} → $reply")
        }
        scope.launch {
            // 两件要读文件的东西一起发出去：遮罩不必等两轮（形象失败只降级，不影响走动）
            launch {
                world.loadAvatar()
                Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 形象装配阶段结束")
            }
            world.loadShip()
            Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 飞船装配阶段结束（${world.lastTick}）")
        }
        startDebugServer()
        built = true
        Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 地表世界已装配（交接：${handover.describe()}）")
    }

    /**
     * 申请调试通道的**消费者身份**（仅可调试包）。
     *
     * 2026-12-05 起端口由 [DebugCommandChannel] 进程内唯一持有：出舱时舱内宿主先交还身份，
     * 本 Stage 在下一帧接手，**不再有** `EADDRINUSE`（原实现是 8 次 × 200 ms 重试等旧套接字释放，
     * 且重叠窗口里指令会落在即将销毁的舱内宿主上 —— 审查 R10）。
     *
     * claim 失败（Release 包里没网络权限、端口被其它进程占用）时退化为“每帧在一次帧推进里重试”，
     * 与舱内宿主同一套限流日志。
     */
    private fun startDebugServer() {
        // 诊断构建（perf）也要能开通道：判据见 `platform/DiagnosticsGate`。
        if (!com.spacetraveler.platform.DiagnosticsGate.isEnabled(appContext)) return
        claimDebugChannel()
    }

    /** 尝试成为活跃消费者；拿到身份后 [debugChannelActive] 置真，后续每帧直接早退。 */
    private fun claimDebugChannel() {
        if (debugChannelActive || debugChannelReleased) return
        if (DebugCommandChannel.claim(debugInbox)) {
            debugChannelActive = true
            debugBindFailures = 0
            Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 已接手调试指令通道（${DebugCommandChannel.describe()}）")
            return
        }
        debugBindFailures++
        if (debugBindFailures <= 3 || debugBindFailures % DEBUG_CHANNEL_LOG_EVERY == 0) {
            Log.w(
                TAG_SURFACE_STAGE,
                "SURFACE-STAGE: 尚未取得调试指令消费者身份（第 $debugBindFailures 次，" +
                    "${DebugCommandChannel.describe()}）—— 出舱后宿主脚本此刻发不进指令",
            )
        }
    }

    /** 执行本 Stage 能处理的调试指令（`board` / `surface world`；其余回一句"不支持"而不是静默丢弃）。 */
    private fun drainDebugCommands() {
        val requests = debugInbox.drain()
        if (requests.isEmpty()) return
        for (request in requests) {
            val line =
                try {
                    when (val command = request.command) {
                        DebugCommand.BoardShip -> {
                            val accepted = onBoardRequested?.invoke("调试指令") ?: false
                            if (accepted) {
                                "board：已受理，正在切回舱内 Stage"
                            } else {
                                "board：未受理（没有导航句柄或上一次切换还没结束）"
                            }
                        }
                        DebugCommand.DoorStatus -> rig?.doorStatusLine() ?: "地表世界还没装配"
                        is DebugCommand.DoorWalk -> rig?.startDoorWalk(command.distanceM) ?: "地表世界还没装配"
                        is DebugCommand.DoorMove -> rig?.setDoorMoving(command.moving) ?: "地表世界还没装配"
                        is DebugCommand.DoorPlace ->
                            rig?.placeExteriorDoorAt(command.distanceM, command.headingDegrees)
                                ?: "地表世界还没装配"
                        DebugCommand.DoorEditCabin ->
                            // R7 取证：舱外状态下舱内门不可编辑 —— 必须是**明确拒绝**，不是"没反应"
                            rig?.cabinDoorEditRefusal()
                                ?: "door edit cabin 被拒：舱内门不在本 Stage（地表世界还没装配时也没有舱内门）"
                        is DebugCommand.DoorFaceAway ->
                            "door face 被拒：舱内门的朝向只能由舱内 Stage 改（它不在本 Stage，R7）"
                        DebugCommand.SurfaceWorldStatus -> surfaceWorldLine()
                        is DebugCommand.SoundShip -> shipCueLine(command.cueKey)
                        DebugCommand.HudSurfacePreview -> hudSurfacePreviewLine()
                        is DebugCommand.SetSurfaceWorldLayer -> setSurfaceLayerLine(command)
                        DebugCommand.SurfaceVehicleStatus -> rig?.vehicleLine() ?: "地表世界还没装配"
                        is DebugCommand.SetSurfaceVehicle -> {
                            val world = rig
                            if (world == null) {
                                "surface vehicle：地表世界还没装配"
                            } else if (command.visible) {
                                world.summonVehicle()
                            } else {
                                world.dismissVehicle()
                            }
                        }
                        is DebugCommand.SetGroundShadow -> {
                            val world = rig
                            if (world == null) {
                                "地表世界还没装配，影子开关未生效"
                            } else {
                                val lines = ArrayList<String>(3)
                                command.visible?.let { lines.add(world.setShadowVisible(it)) }
                                command.strength?.let { lines.add(world.setShadowStrength(it)) }
                                command.probeTint?.let { lines.add(world.setShadowProbeTint(it)) }
                                if (lines.isEmpty()) {
                                    world.shadowLine()
                                } else {
                                    lines.joinToString("；")
                                }
                            }
                        }
                        is DebugCommand.SetSurfaceAmbientExponent ->
                            if (rig?.debugSetAmbientExponent(command.exponent) == true) {
                                "surface world：环境光指数 -> ${"%.2f".format(command.exponent)}（已重建贴图）"
                            } else {
                                "surface world：环境光指数没改成（地表世界或环境光还没建起来）"
                            }
                        is DebugCommand.SetSurfaceAmbientGroundBounce ->
                            if (rig?.debugSetAmbientGroundBounce(command.share) == true) {
                                "surface world：环境光地面反弹 -> ${"%.2f".format(command.share)}（已重建贴图）"
                            } else {
                                "surface world：环境光地面反弹没改成（地表世界或环境光还没建起来）"
                            }
                        is DebugCommand.AvatarAim -> avatarAimLine(command.distanceM)
                        is DebugCommand.AvatarStick ->
                            rig?.setSimulatedStick(command.magnitude, command.yawDegrees) ?: "地表世界还没装配"
                        is DebugCommand.AvatarTravel ->
                            rig?.debugTravel(command.distanceM, command.yawDegrees) ?: "地表世界还没装配"
                        DebugCommand.AvatarStickLive ->
                            rig?.useLiveStick() ?: "地表世界还没装配"
                        is DebugCommand.SetAvatarLampVisible ->
                            rig?.setAvatarLampEnabled(command.visible) ?: "地表世界还没装配"
                        is DebugCommand.SetAvatarLampIntensity ->
                            rig?.setAvatarLampIntensity(command.intensity) ?: "地表世界还没装配"
                        DebugCommand.AvatarJump -> rig?.requestJump() ?: "地表世界还没装配"
                        DebugCommand.AvatarJointProbe -> rig?.probeAvatarJoint() ?: "地表世界还没装配"
                        DebugCommand.AvatarJointProbeReport ->
                            rig?.probeAvatarJointReport() ?: "地表世界还没装配"
                        is DebugCommand.AvatarJointHold ->
                            rig?.holdAvatarJoint(command.boneName, command.yawDegrees) ?: "地表世界还没装配"
                        is DebugCommand.SetAvatarBodyVisible -> {
                            val world = rig
                            if (world == null) {
                                "地表世界还没装配"
                            } else {
                                world.debugAvatarVisible = command.visible
                                "avatar body：形象本体 -> ${if (command.visible) "显示（只在第一人称）" else "隐藏（整机不画）"}"
                            }
                        }
                        DebugCommand.AvatarHandStatus ->
                            rig?.avatarHandStatusLine() ?: "地表世界还没装配"
                        is DebugCommand.SetAvatarHandInject ->
                            rig?.debugInjectHands(command.enabled) ?: "地表世界还没装配"
                        DebugCommand.AvatarGestureStatus ->
                            rig?.avatarGestureStatusLine() ?: "地表世界还没装配"
                        is DebugCommand.SetAvatarGestureInject ->
                            rig?.debugInjectGesture(command.gesture) ?: "地表世界还没装配"
                        DebugCommand.ClearAvatarAim -> rig?.clearAimIndicator() ?: "地表世界还没装配"
                        DebugCommand.AvatarStatus -> avatarStatusLine()
                        DebugCommand.SceneObjectsStatus -> sceneObjectsLine()
                        is DebugCommand.SetSceneObjectLog ->
                            setSceneObjectLogLine(command.enabled, command.intervalSeconds)
                        is DebugCommand.SetCloudGpu -> {
                            DebugSwitches.cloudGpu = command.enabled
                            "云实现=${if (command.enabled) "GPU 片元体积步进" else "CPU 烘顶点色"}" +
                                "（下一帧生效；GPU 建件在第一次绘制时付一次）"
                        }
                        is DebugCommand.SetCloudGpuDebug -> {
                            DebugSwitches.cloudGpuDebugMode = command.mode
                            "云调试档=${"%.0f".format(command.mode)}（GPU 实现下生效）"
                        }
                        is DebugCommand.SetCloudCoverage -> {
                            DebugSwitches.cloudCoverageOverride = command.coverage
                            val base =
                                command.coverage?.let {
                                    "云量覆盖=${"%.2f".format(it)}（调试用，顶替行星云量）"
                                } ?: "云量覆盖已清除（回到行星云量）"
                            // 图层关着时云量没有任何视觉含义（有效云量恒为 0）：必须当场说清，
                            // 否则"改了云量画面不变"会被误读成着色器 / 标定出了问题（BUG-0226）。
                            if (rig?.debugCloudVisible == false) {
                                "$base；注意：云图层当前是 off（`surface world cloud on` 才会显示）"
                            } else {
                                base
                            }
                        }
                        is DebugCommand.SetCloudEvolutionFreeze -> {
                            DebugSwitches.cloudEvolutionFrozen = command.frozen
                            DebugSwitches.cloudEvolutionFrozenSec = command.seconds
                            when {
                                !command.frozen -> "云演化已恢复实时"
                                command.seconds != null -> "云演化冻结在 ${"%.1f".format(command.seconds)}s"
                                else -> "云演化冻结在当前时刻（A/B 取证用；`cloud freeze off` 恢复）"
                            }
                        }
                        DebugCommand.CloudStatus -> cloudStatusLine()
                        is DebugCommand.SetTerrainReliefDepth -> {
                            val scale = command.scale
                            if (scale != null) {
                                DebugSwitches.terrainReliefDepthScale = scale.coerceIn(0f, 2f)
                            }
                            val world = rig
                            when {
                                world == null -> String.format(
                                    Locale.US,
                                    "surface relief 倍率=%.2f（地表世界还没装配；新块上传时会带上它）",
                                    DebugSwitches.terrainReliefDepthScale,
                                )
                                scale == null -> String.format(
                                    Locale.US,
                                    "surface relief 倍率=%.2f（0=关，1=标准）",
                                    DebugSwitches.terrainReliefDepthScale,
                                )
                                else -> {
                                    val written = world.applyReliefDepthScale()
                                    String.format(
                                        Locale.US,
                                        "surface relief 倍率=%.2f 已写槽位=%d（下一帧生效）",
                                        DebugSwitches.terrainReliefDepthScale,
                                        written,
                                    )
                                }
                            }
                        }
                        is DebugCommand.SetTerrainDetailTextureMix -> {
                            val weight = command.weight
                            if (weight != null) {
                                DebugSwitches.terrainDetailTextureMix = weight.coerceIn(0f, 1f)
                            }
                            val world = rig
                            when {
                                world == null -> String.format(
                                    Locale.US,
                                    "surface texture 权重=%.2f（地表世界还没装配；新块上传时会带上它）",
                                    DebugSwitches.terrainDetailTextureMix,
                                )
                                weight == null -> String.format(
                                    Locale.US,
                                    "surface texture 权重=%.2f（0=关，1=产品值）",
                                    DebugSwitches.terrainDetailTextureMix,
                                )
                                else -> {
                                    val written = world.applyDetailTextureMix()
                                    String.format(
                                        Locale.US,
                                        "surface texture 权重=%.2f 已写槽位=%d（下一帧生效）",
                                        DebugSwitches.terrainDetailTextureMix,
                                        written,
                                    )
                                }
                            }
                        }
                        is DebugCommand.SetTerrainEdgeBand -> {
                            DebugSwitches.terrainEdgeBand = command.enabled
                            val world = rig
                            val released = world?.applyTerrainEdgeBand() ?: 0
                            String.format(
                                Locale.US,
                                "地形边界带=%s（重建 %d 块；洋红窄带 = 四叉树块边界）%s",
                                if (command.enabled) "on" else "off",
                                released,
                                if (world == null) "；地表世界还没装配（新块上传时会读当前开关）" else "",
                            )
                        }
                        is DebugCommand.SetTerrainSeamStitch -> {
                            DebugSwitches.terrainSeamStitch = command.enabled
                            val world = rig
                            val released = world?.applyTerrainSeamStitch() ?: 0
                            String.format(
                                Locale.US,
                                "地形接缝缝合=%s（重建 %d 块；off = 复现跨级落差）%s",
                                if (command.enabled) "on" else "off",
                                released,
                                if (world == null) "；地表世界还没装配（新块上传时会读当前开关）" else "",
                            )
                        }
                        is DebugCommand.SetTerrainDetailMacroStrength -> {
                            val strength = command.strength
                            if (strength != null) {
                                DebugSwitches.terrainMacroStrength = strength.coerceIn(0f, 1f)
                            }
                            val world = rig
                            when {
                                world == null -> String.format(
                                    Locale.US,
                                    "surface macro 强度=%.2f（地表世界还没装配；新块上传时会带上它）",
                                    DebugSwitches.terrainMacroStrength,
                                )
                                strength == null -> String.format(
                                    Locale.US,
                                    "surface macro 强度=%.2f（0=只剩细节层，0.55=产品值）",
                                    DebugSwitches.terrainMacroStrength,
                                )
                                else -> {
                                    val written = world.applyDetailMacroStrength()
                                    String.format(
                                        Locale.US,
                                        "surface macro 强度=%.2f 已写槽位=%d（下一帧生效）",
                                        DebugSwitches.terrainMacroStrength,
                                        written,
                                    )
                                }
                            }
                        }
                        is DebugCommand.SetShipLampGain -> {
                            val gain = command.gain
                            if (gain != null) DebugSwitches.shipLampGain = gain
                            val world = rig
                            when {
                                world == null -> String.format(
                                    Locale.US,
                                    "surface lamp 增益=%.2f（地表世界还没装配；新块上传时会带上它）",
                                    DebugSwitches.shipLampGain,
                                )
                                gain == null -> String.format(
                                    Locale.US,
                                    "surface lamp 增益=%.2f（0=关灯，%.2f=产品值）",
                                    DebugSwitches.shipLampGain,
                                    ShipLamp.DEFAULT_GAIN,
                                )
                                else -> {
                                    val written = world.applyShipLamp()
                                    String.format(
                                        Locale.US,
                                        "surface lamp 增益=%.2f 已写槽位=%d（下一帧生效）",
                                        DebugSwitches.shipLampGain,
                                        written,
                                    )
                                }
                            }
                        }
                        is DebugCommand.SetHudRay -> {
                            val azimuth = command.azimuthDegrees
                            if (azimuth == null) {
                                debugBoardRay = null
                                "hud ray off：回舱弹窗回到真实手柄射线"
                            } else {
                                val eye = contentHeadPose()?.positionM
                                    ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
                                val azimuthRad = Math.toRadians(azimuth.toDouble())
                                val elevationRad =
                                    Math.toRadians((command.elevationDegrees ?: 0f).toDouble())
                                val horizontal =
                                    (Vec3.FORWARD * cos(azimuthRad).toFloat() +
                                        Vec3.RIGHT * sin(azimuthRad).toFloat()).normalized()
                                val direction =
                                    (horizontal * cos(elevationRad).toFloat() +
                                        Vec3.UP * sin(elevationRad).toFloat()).normalized()
                                debugBoardRay = HudPointer(originM = eye, direction = direction)
                                "hud ray 方位=${"%.0f".format(azimuth)}° " +
                                    "仰角=${"%.0f".format(command.elevationDegrees ?: 0f)}°（回舱弹窗调试射线）"
                            }
                        }
                        DebugCommand.HudClick -> {
                            controllerRay.injectClick()
                            "hud click：已注入一次扳机点击（回舱弹窗 / 四面板下一帧按优先级认领）"
                        }
                        is DebugCommand.SetHudVisible -> {
                            val deck = hudDeck
                            if (deck == null) {
                                "hud ${if (command.visible) "show" else "hide"}：地表四面板还没装配"
                            } else {
                                val eye =
                                    contentHeadPose()?.positionM
                                        ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
                                deck.setVisible(command.visible, eye)
                            }
                        }
                        DebugCommand.HudToggle -> {
                            val deck = hudDeck
                            if (deck == null) {
                                "hud：地表四面板还没装配"
                            } else {
                                val eye =
                                    contentHeadPose()?.positionM
                                        ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
                                deck.setVisible(deck.hidden, eye)
                            }
                        }
                        is DebugCommand.SetHudElevation -> {
                            val deck = hudDeck
                            if (deck == null) {
                                "hud elevation：地表四面板还没装配"
                            } else {
                                val eye =
                                    contentHeadPose()?.positionM
                                        ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
                                deck.setElevationOffset(command.degrees, eye)
                            }
                        }
                        DebugCommand.HudStatus ->
                            hudDeck?.statusLine()
                                ?: "HUD 地表 · 面板实体=未装配（只有内容装配）"
                        is DebugCommand.MediaControl ->
                            surfaceMediaLine(command.action, command.argument)
                        // 空间落点探针：地表侧同样的口子（模拟器不给平台 3D 落点）。
                        is DebugCommand.SpatialProbe ->
                            spatialInput.debugProbe(
                                command.action,
                                command.xM,
                                command.yM,
                                command.zM,
                            )
                        else -> "地表 Stage 不支持「${command.describe()}」；位置读数用 `avatar status`，" +
                            "回舱用 `board`，图层用 `surface world`，舱外门用 `door status`，" +
                            "四屏 HUD 用 `hud status` / `hud surface`，视频用 `media open`"
                    }
                } catch (t: Throwable) {
                    Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 指令执行失败 -> ${t.message}")
                    "失败：${t.message}"
                }
            request.complete(line)
        }
    }

    /**
     * 当前场景的物体清单（`scene objects`）。
     *
     * 与舱内那条同一份实现（`SceneObjectProbe` / `SceneObjectInventory`），只是容器与眼位来源不同：
     * 地表 Stage 没有 `PortholeEditorHost`，眼位从自己的 [hmd] 取。
     *
     * @return 多行读数；容器还没就绪时是一行说明
     */
    private fun sceneObjectsLine(): String {
        val snapshot = sceneObjectSnapshot()
            ?: return "SCENE 物体 · 地表场景容器还没就绪（Stage 尚未 attach），读数不可用"
        return SceneObjectInventory.describe(snapshot)
    }

    /**
     * 开关周期日志（`scene objects log ...`），并回报当前状态。
     *
     * @param enabled `true` = 开；`false` = 关；`null` = 只读
     * @param intervalSeconds 新间隔（秒）；`null` = 不改
     */
    private fun setSceneObjectLogLine(enabled: Boolean?, intervalSeconds: Float?): String {
        if (intervalSeconds != null) {
            sceneObjectLogIntervalSeconds =
                intervalSeconds.coerceIn(SCENE_LOG_MIN_INTERVAL_SECONDS, SCENE_LOG_MAX_INTERVAL_SECONDS)
        }
        if (enabled != null) {
            val turningOn = enabled && !sceneObjectLogEnabled
            sceneObjectLogEnabled = enabled
            // 刚打开时立刻打一份：等一个周期才出现第一行会让人以为没生效
            if (turningOn || !enabled) sceneObjectLogLastNanos = 0L
        }
        val kinds = sceneObjectSnapshot()?.buckets?.size
        return "SCENE-LOG · 状态=${if (sceneObjectLogEnabled) "开" else "关"} " +
            "间隔=%.1fs · %s".format(
                java.util.Locale.US,
                sceneObjectLogIntervalSeconds,
                kinds?.let { "$it 类已实例化" } ?: "容器未就绪",
            )
    }

    /**
     * 每帧检查周期日志是否到期；到期就按类别打一行。
     *
     * 只在开着时才算快照：`scene objects` 要遍历整棵实体树，常态下一帧都不该碰它。
     */
    private fun tickSceneObjectLog() {
        if (!sceneObjectLogEnabled) return
        val now = System.nanoTime()
        val intervalNanos = (sceneObjectLogIntervalSeconds * NANOS_PER_SECOND).toLong()
        if (sceneObjectLogLastNanos != 0L && now - sceneObjectLogLastNanos < intervalNanos) return
        sceneObjectLogLastNanos = now
        val snapshot = sceneObjectSnapshot() ?: return
        Log.i(TAG_SURFACE_STAGE, SceneObjectInventory.logLine(snapshot))
    }

    /**
     * 读一份场景快照（容器未就绪时 `null`）。
     *
     * 眼位取头部追踪的当前值，拿不到时退回默认头位 —— 与 [frame] 里地形更新用的
     * 同一个兜底，读数与画面才不会各算一套。
     */
    private fun sceneObjectSnapshot(): SceneObjectSnapshot? {
        val eye = contentHeadPose()?.positionM ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
        return SceneObjectProbe.snapshot(content, eye)
    }

    /**
     * `cloud status` 的回执：云实现 / 调试档 / **图层开关 + 云量来源** / 眼高 / 云量。
     *
     * 为什么云量要在这里单独读：GPU 云的密度完全来自着色器里的程序化噪声，CPU 侧的
     * `CloudDomeShading` 不参与 —— 所以"云量喂进去了没有"只能靠这一行 + 截图，
     * 光看实体在不在分辨不出"云量 0.44 还是 0"。
     *
     * ## 为什么必须把「图层」与「覆盖」分开打（2026-11-29，BUG-0226）
     *
     * 云量读数是 `图层可见 && 有大气 ? (覆盖 ?? 行星云量) : 0`，**三个不同的原因都显示 0.00**：
     * ① 取证开关 `surface world cloud off` 关掉了整层；② `cloud coverage 0` 把覆盖度压成 0；
     * ③ 天体自身没有大气（云量为 0）。上一次 A/B 取证把 ① 留在关闭状态，用户看到"云全没了"，
     * 而 `cloud status` 只印 `云量=0.00`、不管 `cloud coverage off` 还是重写覆盖度都不会恢复 ——
     * 现场看上去像"着色器坏了"。所以把两个原始开关各自印一项，先能分辨，再谈判据。
     */
    private fun cloudStatusLine(): String {
        val tick = rig?.lastTick
        val eyeHeight = tick?.eyeAboveGroundM
        val layerText =
            when (rig?.debugCloudVisible) {
                null -> "未知"
                true -> "on"
                // 关着就等于零像素，必须把恢复指令写在读数里，否则下一个人照着"云量 0"去查着色器
                false -> "off（`surface world cloud on` 恢复）"
            }
        val coverageText =
            DebugSwitches.cloudCoverageOverride?.let { "覆盖=${"%.2f".format(it)}" } ?: "覆盖=行星"
        val switches = CloudStatusText.describe(rig?.debugCloudVisible, DebugSwitches.cloudCoverageOverride)
        return "CLOUD · 实现=${if (DebugSwitches.cloudGpu) "GPU" else "CPU"} " +
            "调试档=${"%.0f".format(DebugSwitches.cloudGpuDebugMode)} " +
            switches + " " +
            "眼高=${eyeHeight?.let { "%.1f".format(it) } ?: "不可用"}m " +
            (rig?.gpuCloudReadout() ?: "地表世界还没装配")
    }

    /**
     * `surface world` 的回执：把"现在到底画了几层、画到哪"一次说清。
     *
     * 取证时它和截图是一对：截图给像素，这行给"这一帧的状态"，
     * 否则"地形没画"和"地形画了但被云盖住"从截图上分不开。
     */
    private fun surfaceWorldLine(): String {
        val tick = rig?.lastTick
        val rig = rig
        if (tick == null || rig == null) {
            return "地表世界还没装配（rig=${rig != null} tick=${tick != null}）"
        }
        val eye = contentHeadPose()
        val eyeHeight = Math.round(tick.eyeAboveGroundM * 100.0) / 100.0
        val forward = eye?.forward
        // 反弹有两个数：基准（调试入口 / 产品常量）与本帧有效值（基准 × 直射份额）。
        // 只有夜面 / 暮光里两者才不同，所以只在那一刻把有效值也打出来。
        val bounceBase = rig.ambientGroundBounceBaseShare
        val bounceEffective = rig.ambientGroundBounceShare
        val bounceText =
            "%.2f".format(bounceBase) +
                if (kotlin.math.abs(bounceEffective - bounceBase) > BOUNCE_READOUT_EPSILON) {
                    "（有效=${"%.2f".format(bounceEffective)}）"
                } else {
                    ""
                }
        return "SURFACE-WORLD · 地形=${
            if (rig.debugTerrainVisible) "on" else "off"
        } 块=${tick.residentChunks}/${tick.wantedChunks} 穹顶=${
            if (rig.debugSkyDomeVisible) "on" else "off"
        } 云=${if (rig.debugCloudVisible) "on" else "off"} 空气=${
            if (rig.debugAirVisible) "on" else "off"
        } 飞船=${
            if (rig.debugShipVisible) "on" else "off"
        } 光=${if (rig.debugSunlightVisible) "on" else "off"} 环境光=${
            if (rig.debugAmbientVisible) "on" else "off"
        }${rig.ambientIntensityExponent?.let { "(${"%.2f".format(it)})" } ?: ""} 反弹=$bounceText 反照率=${
            rig.ambientGroundAlbedoColor?.let {
                "(${"%.2f".format(it.red)},${"%.2f".format(it.green)},${"%.2f".format(it.blue)})"
            } ?: "无"
        } 指示器=${
            if (rig.debugIndicatorVisible) "on" else "off"
        } 眼高=${eyeHeight}m 遮罩=${tick.curtain} 就绪=${tick.terrainReady}" +
            " · ${rig.shadowLine()}" +
            (forward?.let { " forward=(${"%.2f".format(it.x)}, ${"%.2f".format(it.y)}, ${"%.2f".format(it.z)})" } ?: "") +
            // 图层归属（BUG-0216）：`太阳盘=开` 说明 ECS 里可见、问题在几何 / 父层级；
            // `关` 说明被某个所有者同帧关掉了。只在地表 Stage 有 `space` 时追加。
            (space?.let { " · ${it.windowOwnershipProbe()}" } ?: "") +
            // 天穹实体读数（2026-11-28）：`天穹=开` 只说明应用写了可见性，
            // "零像素"还要看实体变换 / 缩放 / 顶点数，见 `PortholeSpace.skyDomeDebugLine`。
            (space?.let { " · ${it.skyDomeDebugLine()}" } ?: "") +
            // 帧时读数（P3 槽位门控的唯一判据）：截图给像素，这一项给"掉不掉帧"。
            " · ${rig.frameReadout()}"
    }

    /**
     * `sound ship [音效键]` 的回执。
     *
     * 两条硬规则：
     * 1. **通道由 `ShipCueRoute` 裁决**，不在这里再写一遍 `if (cue == LANDING)` ——
     *    否则"地表只播飞船本体声"这条口径会出现第二份，改一处漏一处。
     * 2. 被裁决为 [ShipCueChannel.SILENT] 的音效**明确拒绝并说明原因**，不是静默成功。
     *
     * @param cueKey 音效键（`SoundCue.key`）；`null` = 只读状态
     * @return 一行回执
     */
    private fun shipCueLine(cueKey: String?): String {
        if (cueKey == null) {
            val spatial = ShipCueRoute.spatialCuesIn(AudioListeningStage.SURFACE).joinToString(" / ") { it.key }
            return "${shipSpatialCues.statusLine()}｜地表走空间音频的音效=$spatial"
        }
        val cue = SoundCue.byKey(cueKey) ?: return "sound ship：不认识的音效「$cueKey」"
        val channel = ShipCueRoute.channelFor(cue, AudioListeningStage.SURFACE)
        if (channel != ShipCueChannel.SPATIAL_AT_SHIP) {
            return "sound ship：${cue.key} 在地表不走空间音频（$channel）—— " +
                "它描述的是\"我自己开船\"的操作反馈，地表 Stage 没有飞行操作"
        }
        val started = shipSpatialCues.play(cue)
        return if (started) {
            "sound ship：${cue.key} 已从飞船位置起播（循环=${cue.loop}）｜${shipSpatialCues.statusLine()}"
        } else {
            "sound ship：${cue.key} 没播起来（音源实体 / 素材载入失败，看日志 SOUND-SHIP）｜" +
                shipSpatialCues.statusLine()
        }
    }

    /**
     * 地表 HUD 的输入真值（四屏内容与 hud-4 动作共用这一份）。
     *
     * 全部取本场景的真值：交接单（层级链 / 天体名 / 天体类型）+ 脚下经纬度
     * （落点方向经 [SurfaceGeo] 换算，与舱内 hud-1 同一套公式）+ 步行速度 + 飞行器状态。
     * 不编造：交接单没带层级链时第 4 级用天体名兜底、其余写 `-`。
     */
    private fun hudSurfaceContext(): HudSurfaceContext {
        val anchor = handover.anchorDirection
        val latitude = SurfaceGeo.latitudeDegrees(anchor)
        // 极区经度无定义：与舱内同一口径，宁可写 `-` 也不显示一个随手算出来的 0°
        val longitude =
            if (SurfaceGeo.hasDefinedLongitude(anchor)) SurfaceGeo.longitudeDegrees(anchor) else null
        return HudSurfaceContext(
            bodyName = handover.bodyLabel,
            bodyKind = handover.bodyKind,
            planetKind = handover.planetKind,
            hierarchyChainText = handover.hierarchyChainText,
            latitudeDegrees = latitude,
            longitudeDegrees = longitude,
            // 行星飞行器只做召唤 / 收起，还不能驾驶：载具名恒"步行"，速度是步速
            vehicleLabel = null,
            speedMetersPerSecond = rig?.lastLocomotion?.avatarSpeedMps ?: 0.0,
            // 2026-12-07 起 hud-4 在地表不列飞行器（用户需求第 1 条），
            // 所以这里不再有"已放出"的集合；飞行器召唤仍走 `surface vehicle on|off` 调试通道
            deployedItems = emptySet(),
        )
    }

    /** 四屏内容（HUD 的 4 Hz 重画点调用；纯函数装配，见 `hud/HudSurfacePages.kt`）。 */
    private fun hudSurfacePages(): Map<HudPanelSlot, com.spacetraveler.hud.HudPanelContent> =
        hudSurfacePagesOf(hudSurfaceContext())

    /**
     * hud-4 某一行被点击（扳机）时执行的动作。
     *
     * @param item 物品
     * @return 一行回执（写进日志与 `hud status`）
     */
    private fun activateHudRow(item: HudInventoryItem): String =
        when (item) {
            // 地表没有平板实体：这一行直接开系统多媒体显示屏窗口（同一 id + tag 是复用）
            HudInventoryItem.MEDIA_BROWSER ->
                onOpenMediaBrowser?.invoke() ?: "多媒体浏览器：没有导航句柄，打不开窗口"
            // 2026-12-07 起飞行器不在 hud-4 里；召唤 / 收起只走 `surface vehicle on|off`
            else -> "${item.id}：天体表面没有这一项"
        }

    /**
     * `media ...` 在地表 Stage 的最小实现。
     *
     * 播放控制（play / pause / seek / volume / projection）**不在这里直连播放器**：
     * 播放页在另一个容器里，命令走 [MediaDebugPort] 投递（与舱内同一条链路）。
     * 地表额外能做的是"开窗口"—— 这一步只有本 Stage 的导航句柄知道怎么开。
     *
     * @param action 动作词（见 `DebugCommand.MediaControl`）
     * @param argument 该动作的参数
     * @return 一行回执
     */
    private fun surfaceMediaLine(action: String, argument: String?): String =
        when (action) {
            "open", "show" -> onOpenMediaBrowser?.invoke() ?: "media：没有导航句柄，打不开多媒体窗口"
            "status" -> MediaDebugPort.describe()
            "close", "hide" ->
                "media $action：地表 Stage 不主动关窗口（窗口有自己的关闭 / 系统返回）；" +
                    "hud-4 的「多媒体浏览器」再点一次是提到前台"
            "browser", "nav", "webplay", "back" ->
                "media $action：浏览器动作属于窗口里的 Compose 状态，地表 Stage 拿不到；" +
                    "窗口打开后用窗口内的控件操作"
            // 共面探针只读写 3D 面的 z 偏置，与哪个 Stage 无关。
            "probe" -> WindowLayerDepthProbe.command(argument)
            else -> {
                MediaDebugPort.post(action, argument)
                "media $action：已投递给播放页（窗口没打开时不会有反应）"
            }
        }

    /**
     * `hud surface` 回执：地表四屏**当前写的是什么**。
     *
     * 模拟器截图看不到 HUD 层（KB C58），所以这条回执是"地表 hud-1..4 写对了没有"的
     * 主要判据之一（另一条是 `hud status`：实体 / 贴图 / 开合 / 命中）。
     */
    private fun hudSurfacePreviewLine(): String {
        val pages = hudSurfacePages()
        val readout = HudPanelSlot.entries.mapNotNull { pages[it]?.readout() }.joinToString(" | ")
        val deck = hudDeck?.statusLine() ?: "HUD 地表 · 面板实体=未装配"
        return "HUD-SURFACE · $deck · $readout"
    }

    /**
     * `surface world <层> <on|off>` 的回执：改开关并说明"什么时候能看到效果"。
     *
     * 地形是流式回收的，关掉之后块要一帧一帧退；写清楚这点，
     * 免得取证的人在开关后的第一帧就截图、然后以为开关没生效。
     */
    private fun setSurfaceLayerLine(command: DebugCommand.SetSurfaceWorldLayer): String {
        // 无论地表世界装配没装配，都先记进「出舱预设」：这样下一次出舱会沿用这次的开关，
        // 也是 BUG-0344 逐层 A/B 唯一可行的写法（崩溃发生在地表 Stage 就绪之前，见该记录 §3.1）。
        DebugSwitches.setSurfaceLayerPreset(command.layer, command.visible)
        val rig = rig ?: return "地表世界还没装配，开关未生效（已记为出舱预设：${DebugSwitches.describeSurfaceLayerPreset()}）"
        val name =
            when (command.layer) {
                DebugCommand.SurfaceWorldLayer.TERRAIN -> {
                    rig.debugTerrainVisible = command.visible
                    "地形"
                }
                DebugCommand.SurfaceWorldLayer.SKY_DOME -> {
                    rig.debugSkyDomeVisible = command.visible
                    "天空穹顶"
                }
                DebugCommand.SurfaceWorldLayer.CLOUD -> {
                    rig.debugCloudVisible = command.visible
                    "云"
                }
                DebugCommand.SurfaceWorldLayer.SHIP -> {
                    rig.debugShipVisible = command.visible
                    "飞船"
                }
                DebugCommand.SurfaceWorldLayer.INDICATOR -> {
                    rig.debugIndicatorVisible = command.visible
                    if (!command.visible) rig.clearAimIndicator()
                    "落点指示器"
                }
                DebugCommand.SurfaceWorldLayer.SUNLIGHT -> {
                    rig.debugSunlightVisible = command.visible
                    "太阳平行光"
                }
                DebugCommand.SurfaceWorldLayer.AMBIENT -> {
                    rig.debugAmbientVisible = command.visible
                    "环境光"
                }
                DebugCommand.SurfaceWorldLayer.AIR -> {
                    rig.debugAirVisible = command.visible
                    "空气透视"
                }
            }
        val note =
            when {
                command.layer == DebugCommand.SurfaceWorldLayer.TERRAIN -> "（流式回收，约 1–2 帧后画面才变）"
                // 云是取证 A/B 里最常被单独关掉的一层，关掉之后**云量读数也会跟着变 0**，
                // 而且 `cloud coverage off` 不会把它恢复回来（BUG-0226）⇒ 回执里必须给出恢复指令。
                command.layer == DebugCommand.SurfaceWorldLayer.CLOUD && !command.visible ->
                    "（云量读数随之变 0；用 `surface world cloud on` 恢复，`cloud coverage off` 不会恢复）"
                command.layer == DebugCommand.SurfaceWorldLayer.CLOUD ->
                    "（云量读数=${DebugSwitches.cloudCoverageOverride?.let { "覆盖/${"%.2f".format(it)}" } ?: "行星"}）"
                else -> ""
            }
        return "surface world：$name -> ${if (command.visible) "显示" else "隐藏"}$note"
    }

    /** 是否已经打过"首批地形在画"的日志（避免逐帧刷屏）。 */
    private var tickLogged = false

    /**
     * `avatar aim <米>` 的回执：按头部正前方与当前脚下位置画一次落点指示器。
     *
     * 起点取"头显水平位置 + 该点地面高度"：地形锚点钉在进场那一刻的脚下，
     * 玩家之后身体走动不搬世界，所以弧必须从**当前脚下**开始，而不是从锚点开始。
     */
    private fun avatarAimLine(distanceM: Double): String {
        val rig = rig ?: return "地表世界还没装配，指示器未生效"
        val pose = contentHeadPose()
        val eye = pose?.positionM ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
        val forward = pose?.forward ?: HmdPoseSource.DEFAULT_HEAD_POSE.forward
        val yaw = Holoport.yawOf(forward.x, forward.z)
        val originXZ = HorizontalPoint(xM = eye.x.toDouble(), zM = eye.z.toDouble())
        return rig.aimIndicator(distanceM = distanceM, originXZ = originXZ, yawRadians = yaw)
    }

    /**
     * `avatar status` 的回执：这一轮地表移动做到"指示器 + 地面采样 + 摇杆走（推杆 → 走 → 对齐）"，
     * 把能读到的状态一次说清（形象本体尚未接入，见 `P4-D6f`）。
     */
    private fun avatarStatusLine(): String {
        val rig = rig ?: return "avatar：地表世界还没装配"
        return rig.avatarStatusLine()
    }

    private companion object {
        /**
         * Stage 地板平面（米）。Stage 坐标原点就是"打开容器那一刻的脚下"，
         * 所以地板恒为 0；地形锚点也钉在这个高度上（`docs/design/surface-world.md` §2.3）。
         */
        const val FLOOR_Y_M = 0.0

        /** 程序化天球贴图尺寸：1024×512（约 0.7 MB，模拟器池子紧张时的安全档）。 */
        const val SKY_TEXTURE_WIDTH_PX = 1024
        const val SKY_TEXTURE_HEIGHT_PX = 512

        /** 调试通道 claim 失败日志的限流（`<= 3` 与每 300 次各打一行，≈5 s 一条）。 */
        const val DEBUG_CHANNEL_LOG_EVERY = 300
    }
}

/**
 * 无交接单时的**探针场景**（V1）：只回答"`StageStyle.Full` 能不能画纯虚拟内容"。
 *
 * 探针固定用 `Full`（纯虚拟合成）；**产品出舱路径用的是 `Mixed`**
 * （`EgressStageTransition.SURFACE_STAGE_STYLE`）—— `Full` 会关掉舱外门的透传，
 * 那条路径上不能用。两者验的是不同问题，不要拿本探针的形态去推断出舱形态。
 *
 * 探针里只放三块程序化纯色几何：
 *
 * | 实体 | 颜色 | 用途 |
 * | --- | --- | --- |
 * | 地面大板 | 暗绿 | 占满下半视野：有它才说明"虚拟内容真的合成了" |
 * | 洋红方块 | 洋红 | 上半视野里最好认的像素判据（截图中计数） |
 * | 青色方块 | 青 | 侧向参照，确认不是"只有一张贴在前面的板" |
 *
 * 它不是产品画面：真地表世界见 [SurfaceWorldScene]。
 */
@Composable
private fun SurfaceProbeStage() {
    val scene = remember { SurfaceProbeScene() }
    // Stage 拆掉时把自建的网格 / 材质还回平台池子（它们不在应用堆里，GC 不回收）。
    DisposableEffect(scene) {
        onDispose { scene.release() }
    }
    // 两个 lambda 都调 attach：`content` 每次重组都会重跑，`initial` 只跑一次；
    // 两者先后顺序不保证，attach 必须幂等（与 `UniverseStage` 的 StageSceneHolder 同一条）。
    SpatialView(
        Modifier.fillMaxSize(),
        { content, _ -> scene.attach(content) },
        {}, // 不登记面板附件：本验证场景没有 Compose 面板
        { content, _ -> scene.attach(content) },
    )
}

/**
 * 地表验证场景的实体持有者。
 *
 * 只建一次、只挂一次：`SpatialView` 的 content lambda 会重跑，重复 `addEntity`
 * 会在同一位置叠实体（本项目已经踩过多次，见 `UniverseStage` 的探针注释）。
 */
private class SurfaceProbeScene {

    private val meshes = ArrayList<MeshResource>()
    private val materials = ArrayList<UnlitMaterial>()
    private var attachedTo: SpatialViewContent? = null

    /**
     * 把三块参考几何挂进场景（幂等）。
     *
     * 换 content 实例时重建实体：平台若给了新容器，旧实体留在旧容器里不会渲染。
     *
     * @param content 场景内容容器
     */
    fun attach(content: SpatialViewContent) {
        if (attachedTo === content) return
        attachedTo = content
        runCatching {
                addBox(
                    content = content,
                    name = "SurfaceProbeGround",
                    halfExtentsM = Vector3(30f, 0.1f, 30f),
                    centerM = Vector3(0f, -0.1f, 0f),
                    color = GROUND_COLOR,
                )
                addBox(
                    content = content,
                    name = "SurfaceProbeMagenta",
                    halfExtentsM = Vector3(1f, 1f, 1f),
                    centerM = Vector3(0f, 1f, -3f),
                    color = MAGENTA,
                )
                addBox(
                    content = content,
                    name = "SurfaceProbeCyan",
                    halfExtentsM = Vector3(1f, 1f, 1f),
                    centerM = Vector3(3f, 1f, -6f),
                    color = CYAN,
                )
                Log.i(
                    TAG_SURFACE_STAGE,
                    "SURFACE-STAGE: 最小地表场景已挂上（地面 60x60 m + 洋红 / 青 各 2 m 方块）",
                )
            }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 参考几何创建失败 -> ${it.message}") }
    }

    /**
     * 建一块盒体并挂到场景里。
     *
     * 用盒体而不是平面：平面有单面剔除与绕向问题，盒体从任何角度都画得出来，
     * 这条验证不应该被"正面剔除"这种细节干扰。
     */
    private fun addBox(
        content: SpatialViewContent,
        name: String,
        halfExtentsM: Vector3,
        centerM: Vector3,
        color: Color4,
    ) {
        val mesh = MeshResource.createBox(halfExtentsM, 0f).also { meshes.add(it) }
        val material =
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color)
                // 平台默认开色调映射会把纯色压暗（KB C56）：验证像素判据不能让它改色
                setApplyToneMapping(false)
            }.also { materials.add(it) }
        val entity = ModelEntity(mesh = mesh, material = material).apply {
            setName(name)
            components[TransformComponent::class.java]?.setPosition(centerM)
            components[ModelComponent::class.java]?.isVisible = true
        }
        content.addEntity(entity)
    }

    private companion object {
        /** 地面：暗绿，与真实房间的灰白墙面区分得开。 */
        val GROUND_COLOR: Color4 = Color4(0.10f, 0.35f, 0.12f, 1f)

        /** 洋红：截图像素计数的主力判据（房间画面里几乎不含这种纯色）。 */
        val MAGENTA: Color4 = Color4(1f, 0f, 1f, 1f)

        /** 青色：侧向参照。 */
        val CYAN: Color4 = Color4(0f, 0.9f, 1f, 1f)
    }

    /** 释放本场景自建的网格 / 材质（实体由平台随 Stage 关闭一起回收）。 */
    fun release() {
        attachedTo = null
        for (material in materials) {
            runCatching { material.close() }
                .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 材质释放失败 -> ${it.message}") }
        }
        materials.clear()
        for (mesh in meshes) {
            runCatching { mesh.close() }
                .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 网格释放失败 -> ${it.message}") }
        }
        meshes.clear()
    }
}
