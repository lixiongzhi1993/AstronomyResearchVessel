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
import com.spacetraveler.debug.command.DebugCommandInbox
import com.spacetraveler.debug.command.DebugCommandServer
import com.spacetraveler.debug.command.SCENE_LOG_DEFAULT_INTERVAL_SECONDS
import com.spacetraveler.debug.command.SCENE_LOG_MAX_INTERVAL_SECONDS
import com.spacetraveler.debug.command.SCENE_LOG_MIN_INTERVAL_SECONDS
import com.spacetraveler.debug.command.describe
import com.spacetraveler.debug.probe.scene.SceneObjectInventory
import com.spacetraveler.debug.probe.scene.SceneObjectProbe
import com.spacetraveler.debug.probe.scene.SceneObjectSnapshot
import com.spacetraveler.egress.EgressHandoverLatch
import com.spacetraveler.egress.SurfaceHandover
import com.spacetraveler.locomotion.Holoport
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.surface.adapter.SurfaceWorldRig
import com.spacetraveler.surface.cloud.CloudStatusText
import com.spacetraveler.tablet.HmdPoseSource
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M
import java.util.Locale
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.createStarMapTexture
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
    }

    DisposableEffect(scene) {
        onDispose { scene.release() }
    }

    SpatialView(
        Modifier.fillMaxSize(),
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
                val deltaSeconds =
                    if (previousFrameNanos == 0L) 0f
                    else (frameNanos - previousFrameNanos).toFloat() / 1_000_000_000f
                previousFrameNanos = frameNanos
                scene.frame(deltaSeconds)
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

    /** 调试指令队列：本 Stage 自己的（舱内那个随 Stage 销毁一起没了）。 */
    private val debugInbox = DebugCommandInbox()

    /** 调试通道（仅可调试包；地表 Stage 里它负责 `board`）。 */
    private var debugServer: DebugCommandServer? = null

    /** 回舱请求的处理者（组合根注入；返回 `false` = 已有切换在跑）。 */
    var onBoardRequested: ((String) -> Boolean)? = null

    private var content: SpatialViewContent? = null
    private var space: PortholeSpace? = null
    private var rig: SurfaceWorldRig? = null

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
     * 装配（幂等）。
     *
     * @param content 场景内容容器；与上次不是同一个实例时整段重建（平台可能换容器）
     */
    fun attach(content: SpatialViewContent) {
        if (built && this.content === content) return
        if (built) {
            Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: content 实例变了，重建地表世界")
            release()
        }
        this.content = content
        runCatching { build(content) }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 地表世界装配失败 -> ${it.message}") }
    }

    /** 每帧推进（主线程）。 */
    fun frame(deltaSeconds: Float) {
        drainDebugCommands()
        tickSceneObjectLog()
        val rig = rig ?: return
        val pose = hmd.current()
        val tick = rig.update(pose?.positionM, pose?.forward, FLOOR_Y_M, deltaSeconds.toDouble())
        // 星点 / 晕圈 / 深空三层可能要补挂（资源池紧张时首次会失败，见 `attachSkyLayers` 的注释）
        space?.pumpSkyLayers()
        if (!tickLogged && tick.residentChunks > 0) {
            tickLogged = true
            Log.i(
                TAG_SURFACE_STAGE,
                "SURFACE-STAGE: 首批地形在画 块=${tick.residentChunks}/${tick.wantedChunks} " +
                    "眼高=${"%.2f".format(tick.eyeAboveGroundM)}m 遮罩=${tick.curtain}",
            )
        }
    }

    /** 释放（幂等）：先 rig，再宇宙世界，最后自建贴图与调试通道。 */
    fun release() {
        runCatching { scope.cancel() }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 取消作用域失败 -> ${it.message}") }
        debugServer?.close()
        debugServer = null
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
        content = null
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
        val eye = hmd.current()?.positionM ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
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
        world.attach(handover)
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
     * 起本 Stage 的调试通道（仅可调试包）。
     *
     * 舱内那个 `DebugCommandServer` 随 `closeStage()` 一起关掉，但它的监听套接字
     * **晚于**本 Stage 的装配才真正释放（实测 2026-11-24：本 Stage 05:21:48.105 首次绑定
     * 报 `EADDRINUSE`，舱内那条 05:21:48.476 才打出"指令通道已关闭"）。
     * `SO_REUSEADDR` 不能让两个**同时在监听**的套接字共用端口，所以这里必须**重试**，
     * 否则出舱后所有宿主脚本都连不上（`board` 也就发不进来）。
     */
    private fun startDebugServer() {
        val debuggable =
            (appContext.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        scope.launch {
            repeat(DEBUG_SERVER_BIND_ATTEMPTS) { attempt ->
                val server = DebugCommandServer(debugInbox)
                if (server.start()) {
                    if (attempt > 0) {
                        Log.i(TAG_SURFACE_STAGE, "SURFACE-STAGE: 指令通道第 ${attempt + 1} 次绑定成功")
                    }
                    debugServer = server
                    return@launch
                }
                delay(DEBUG_SERVER_BIND_RETRY_MS)
            }
            Log.w(
                TAG_SURFACE_STAGE,
                "SURFACE-STAGE: 指令通道 ${DEBUG_SERVER_BIND_ATTEMPTS} 次都没绑上（" +
                    "${DEBUG_SERVER_BIND_RETRY_MS}ms 间隔）—— 出舱后宿主脚本将连不上",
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
                        DebugCommand.SurfaceWorldStatus -> surfaceWorldLine()
                        is DebugCommand.SetSurfaceWorldLayer -> setSurfaceLayerLine(command)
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
                                "avatar body：形象本体 -> ${if (command.visible) "显示（第三人称时可见）" else "隐藏"}"
                            }
                        }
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
                        else -> "地表 Stage 只处理 board / surface world / scene objects（收到「${command.describe()}」）"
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
        val eye = hmd.current()?.positionM ?: HmdPoseSource.DEFAULT_HEAD_POSE.positionM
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
        val eye = hmd.current()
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
     * `surface world <层> <on|off>` 的回执：改开关并说明"什么时候能看到效果"。
     *
     * 地形是流式回收的，关掉之后块要一帧一帧退；写清楚这点，
     * 免得取证的人在开关后的第一帧就截图、然后以为开关没生效。
     */
    private fun setSurfaceLayerLine(command: DebugCommand.SetSurfaceWorldLayer): String {
        val rig = rig ?: return "地表世界还没装配，开关未生效"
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
        val pose = hmd.current()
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

        /** 调试通道重绑次数与间隔：舱内套接字实测在出舱后约 0.4 s 才释放，8×200ms 有 4 倍余量。 */
        const val DEBUG_SERVER_BIND_ATTEMPTS = 8
        const val DEBUG_SERVER_BIND_RETRY_MS = 200L
    }
}

/**
 * 无交接单时的**探针场景**（V1）：只回答"`StageStyle.Full` 能不能画纯虚拟内容"。
 *
 * 出舱方案（`docs/design/egress.md` §4）要求地表是 `Full`（真实房间完全不可见），
 * 而本项目此前只跑过 `Mixed`。这里只放三块程序化纯色几何：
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
