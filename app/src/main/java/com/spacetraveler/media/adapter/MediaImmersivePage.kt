package com.spacetraveler.media.adapter

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.spacetraveler.debug.command.DebugCommandChannel
import com.spacetraveler.debug.command.DebugCommandInbox
import com.spacetraveler.debug.command.describe
import com.spacetraveler.debug.perf.PerfLiveReporter
import com.spacetraveler.debug.perf.ProbeMeter
import com.spacetraveler.hud.adapter.ControllerRaySource
import com.spacetraveler.hud.toHudPointer
import com.spacetraveler.interaction.SpatialClickRouter
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.interaction.adapter.spacePointOf
import com.spacetraveler.interaction.adapter.spatialHoverInput
import com.spacetraveler.interaction.adapter.spatialTapInput
import com.spacetraveler.media.MediaDebugPort
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.media.MediaSessionSnapshot
import com.spacetraveler.gaze.adapter.EyeTrackingSource
import com.spacetraveler.tablet.HeadPose
import com.spacetraveler.tablet.HmdPoseSource
import com.spacetraveler.tablet.HmdPoseSource.Companion.DEFAULT_HEAD_POSE

/**
 * **沉浸播放 Stage** 的内容：球 / 半球内壁 + 一条可召唤的播放控制条。
 *
 * ## 与旧版的三点不同（2026-12-07）
 *
 * | 旧 | 新 |
 * | --- | --- |
 * | 控制条留在窗口里，沉浸时必须扭头回去点 | 控制条挂在 Stage 里、跟着头的水平朝向走 |
 * | 窗口最小化才算"隐藏"，但那样会暂停播放 | 进沉浸时窗口**最小化**，ON_STOP 里识别"沉浸中"不暂停 |
 * | 没有悬停 / 按下反馈 | 悬停提亮 + 琥珀描边、按下整块填充（`MediaImmersiveBarRig`） |
 *
 * ## 生命周期
 *
 * Stage 由 `MediaStageTransition.requestEnter` 打开、`requestExit` 关闭。播放器**不归它所有**：
 * 它从 [MediaPlaybackSession] 借用，窗口关闭时由窗口释放。这里的 `onDispose` 只释放
 * 自己建的球面网格与控制条贴图。
 *
 * ## 输入从哪来（一处已知的模块耦合）
 *
 * `HmdPoseSource` 住在 `tablet`、`ControllerRaySource` 住在 `hud/adapter`；Stage 的
 * `SpatialView` 帧回调不带头姿。这里沿用 `content/SurfaceStage` 的同一套取法。
 * 更好的做法是把这两个源提到公共 `input` 模块，本轮先记在变更报告的"未覆盖"里。
 */
@Composable
fun MediaImmersivePage() {
    val playerRig = MediaPlaybackSession.current()
    if (playerRig == null || playerRig.isReleased) {
        // 窗口已关闭（播放器已释放）：Stage 此刻只剩一帧寿命，画不出东西是正常的，
        // 由 MediaStageTransition 把它关掉。这里不能新建播放器，否则会出现两个解码器。
        Log.w(TAG, "MEDIA-IMMERSIVE: 会话播放器已不存在（窗口已关闭），本帧不渲染")
        return
    }
    val navigator =
        runCatching { LocalSpatialNavigator.current }
            .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: 取不到容器导航句柄 -> ${it.message}") }
            .getOrNull()

    var snapshot by remember { mutableStateOf(playerRig.state.snapshot) }
    val sphereRig = remember(playerRig) { MediaImmersiveRig(playerRig.state) }

    // 控制条的动作全部落到"播放器接口"上，不直接改播放状态（单一写者仍是 MediaPlayerRig）
    val barRig =
        remember(playerRig) {
            MediaImmersiveBarRig(
                onTogglePlay = { playerRig.togglePlayPause() },
                onSeekBySeconds = { seconds ->
                    val duration = playerRig.state.snapshot.durationMs
                    if (duration > 0L) {
                        val target = (playerRig.state.snapshot.positionMs + seconds * 1000L)
                            .coerceIn(0L, duration)
                        playerRig.seekToFraction(target.toFloat() / duration.toFloat())
                    }
                },
                onSeekFraction = { fraction -> playerRig.seekToFraction(fraction) },
                onCycleVolume = {
                    val current = playerRig.state.snapshot.volumePercent
                    val next = when {
                        current < 50 -> 50
                        current < 100 -> 100
                        else -> 0
                    }
                    playerRig.setVolumePercent(next)
                },
                onCycleProjection = {
                    val next = playerRig.state.snapshot.projection.next()
                    if (next.isPanoramic) {
                        playerRig.setProjection(next)
                    } else {
                        // 从控制条切回平面：必须同时退出沉浸、把窗口还回来，
                        // 否则玩家会留在一个"画平面却仍在球 Stage"的死状态里。
                        exitImmersive(navigator, playerRig.state, "bar-projection", next)
                    }
                },
                onExit = { exitImmersive(navigator, playerRig.state, "bar-exit", null) },
            )
        }

    // 头部 / 手柄输入源：模拟器不给手部位姿（KB C15），current() 为 null 时用默认眼位，
    // 这样截图仍能看到控制条；真机由平台回调填。
    val hmd = remember { HmdPoseSource() }
    val controllerRay = remember { ControllerRaySource() }
    // 手部数据源（捏合 = 系统默认点击）：与舱内同一个 [HandPoseSource] 出口。
    // 沉浸期间舱内宿主已经销毁、它的数据源已 stop，所以这里新建不会两边抢设备。
    val context = androidx.compose.ui.platform.LocalContext.current
    // 眼球注视射线：手柄不抬时"看着就指"（`EYE_TRACKING` 没授权时恒为 null，行为同以前）
    val eyeRay = remember(context) { EyeTrackingSource(context) }
    // 标准空间输入：平台眼手 / 捏合 / 指尖戳先归一化成 SpatialClick，再按优先级路由。
    // 控制条是本页唯一一块可点面，注册进去之后"平台点哪儿、归谁"只有一份实现。
    val clickRouter = remember { SpatialClickRouter() }
    DisposableEffect(barRig, clickRouter) {
        clickRouter.clear()
        clickRouter.register(barRig)
        onDispose { clickRouter.unregister(barRig.surfaceId) }
    }
    // 平台落点换算锚点：`SpatialView` 的 content 只在 attach lambda 里拿得到，
    // 而两个 Modifier 是在它之前构造的，所以用一个可变持有者中转。
    val sceneContent = remember { mutableStateOf<SpatialViewContent?>(null) }
    // 追踪空间（Stage）→ 本 Stage 内容空间的换算（BUG-0328 §11 / 审查 C2）：
    // 头姿 / 手柄射线 / 眼球射线都是 Stage 量，而控制条实体在内容空间，
    // 不换算就是"控制条偏玩家侧后方 26 cm、射线落点也偏"。
    val spaceFrame = remember { ImmersiveSpaceFrame() }
    val handSource =
        remember(context) {
            runCatching { com.spacetraveler.avatar.adapter.HandPoseSource(context) }
                .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: 手部数据源创建失败（降级为只认手柄）-> ${it.message}") }
                .getOrNull()
        }
    // 与舱内同一套去抖（进入 3 帧 / 退出 2 帧），避免手抖被当成连续点击。
    val handTracker = remember { com.spacetraveler.avatar.gesture.HandGestureTracker() }
    // 上一帧的稳定手形是否为捏合：**只取上升沿**，按住不放不许连续召唤 / 收起。
    var handPinchHeld by remember { mutableStateOf(false) }
    DisposableEffect(hmd, controllerRay, handSource, eyeRay) {
        runCatching { hmd.start() }
        runCatching { controllerRay.start() }
        runCatching { eyeRay.start() }
        val handStarted =
            handSource?.let {
                runCatching { it.start() }
                    .onFailure { error -> Log.w(TAG, "MEDIA-IMMERSIVE: 手部追踪启动失败 -> ${error.message}") }
                    .getOrDefault(false)
            } ?: false
        Log.i(TAG, "MEDIA-IMMERSIVE: 输入源就绪 手柄=是 手部=${if (handStarted) "是" else "降级(无捏合)"}")
        onDispose {
            runCatching { hmd.stop() }
            runCatching { controllerRay.stop() }
            runCatching { eyeRay.stop() }
            runCatching { handSource?.stop() }
        }
    }

    DisposableEffect(playerRig, sphereRig, barRig) {
        val listener: (MediaSessionSnapshot) -> Unit = { snapshot = it }
        playerRig.state.addListener(listener)
        playerRig.addSink(sphereRig)
        onDispose {
            playerRig.state.removeListener(listener)
            playerRig.removeSink(sphereRig)
            sphereRig.release()
            barRig.release()
        }
    }

    // 投影变化（180 ↔ 360）：只换网格，不换播放器。
    LaunchedEffect(snapshot.projection) {
        sphereRig.setProjection(snapshot.projection, playerRig.videoOutput)
    }

    // 进 Stage 先亮一次控制条：这是"这里能点出控制条"的唯一可见入口（调研：不能只靠隐藏区域）。
    LaunchedEffect(barRig) { barRig.showWelcome() }

    // 帧循环：推进播放进度、刷新控制条、服务调试通道。
    LaunchedEffect(playerRig, barRig, hmd, controllerRay) {
        var previousNanos = 0L
        // 每 2 s 打一行通道状态：沉浸期间"指令到底有没有被执行"只能靠它判（取证用）。
        var framesSinceChannelLog = 0
        // 上一帧眼位的换算量（米）：`0` = 这台设备上两个空间重合，或换算器还没建起来。
        // 这是"沉浸页的换算到底生效没有"的唯一同帧读数（模拟器没有别的手段验 C2）。
        var lastSpaceDeltaM = 0f
        // 进入沉浸时窗口被最小化，它的帧循环停了；调试通道的认领挪到这里，
        // 否则沉浸期间 `media status` 等指令会一直排队。
        val debugInbox = DebugCommandInbox()
        try {
            while (true) {
                androidx.compose.runtime.withFrameNanos { frameNanos ->
                    val intervalNanos = if (previousNanos == 0L) 0L else frameNanos - previousNanos
                    val bodyStartNanos = System.nanoTime()
                    val deltaSeconds =
                        if (previousNanos == 0L) 0f
                        else (frameNanos - previousNanos).toFloat() / 1_000_000_000f
                    previousNanos = frameNanos
                    playerRig.onFrameTick()

                    val head = hmd.current() ?: DEFAULT_HEAD_POSE
                    // 头姿与射线都是 Stage 量：换进内容空间再交给控制条（落点 / 悬停 / 朝向）。
                    // 换算器还没建起来（首帧）时原样使用，等价于修复前行为。
                    val frameNow = spaceFrame.frame
                    val headContent =
                        frameNow?.let {
                            HeadPose(
                                positionM = it.toContent(head.positionM),
                                forward = it.toContentDirection(head.forward),
                            )
                        } ?: head
                    lastSpaceDeltaM = (headContent.positionM - head.positionM).length()
                    // 指向：手柄 → 眼球注视（都没数据时与以前一样是 null，控制条不抢高亮）
                    eyeRay.start() // 授权后不必退出媒体页。
                    val rawPointer = controllerRay.currentRay() ?: eyeRay.currentGaze()?.toHudPointer()
                    val pointerOriginM =
                        rawPointer?.originM?.let { origin -> frameNow?.toContent(origin) ?: origin }
                    val pointerDirectionM =
                        rawPointer?.direction?.let { direction ->
                            frameNow?.toContentDirection(direction) ?: direction
                        }
                    // 手柄扳机与手部捏合是**同一种"点击"意图**，在消费侧合并成一次：
                    // 两者都不在本帧直接改控制条，而是走 `barRig.update(triggerClicked=…)`
                    // 那一个入口（样式、命中、空处收起只有一份实现）。
                    val pinchClicked =
                        handSource?.let { source ->
                            val frames =
                                runCatching { source.sample() }
                                    .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: 手部采样失败 -> ${it.message}") }
                                    .getOrDefault(emptyList())
                            val right =
                                frames.firstOrNull { it.side == com.spacetraveler.avatar.HandSide.RIGHT }
                                    ?: frames.firstOrNull()
                            val evidence = com.spacetraveler.avatar.gesture.HandGestureClassifier.classify(right)
                            val stable = handTracker.update(right)
                            val pinch = stable == com.spacetraveler.avatar.gesture.HandGesture.PINCH
                            val rising = pinch && !handPinchHeld
                            handPinchHeld = pinch
                            if (rising) Log.i(TAG, "MEDIA-IMMERSIVE: 捏合 → 一次点击（与扳机同一条消费链）")
                            rising
                        } ?: false
                    val triggerClicked = controllerRay.consumeTriggerClick() || pinchClicked
                    val outcome =
                        ProbeMeter.measure("video.barUpdate") {
                            barRig.update(
                                eyeM = headContent.positionM,
                                forward = headContent.forward,
                                pointerOriginM = pointerOriginM,
                                pointerDirectionM = pointerDirectionM,
                                triggerClicked = triggerClicked,
                                snapshot = playerRig.state.snapshot,
                                deltaSeconds = deltaSeconds,
                            )
                        }
                    if (outcome.reply != null) {
                        Log.i(TAG, "MEDIA-IMMERSIVE: ${outcome.reply}")
                    }
                    // 调试通道：只在沉浸时认领（窗口那边已经 release，不会两边抢）。
                    DebugCommandChannel.claim(debugInbox)
                    // **必须 drain 并回包**：窗口最小化后它的帧循环停了，HTTP 指令会投到
                    // 这里的队列；只 claim 不 drain 会让 `media status` / `media bar`
                    // 永远显示"已排队、下一帧执行"（2026-12-07 实测：pending 一直不清）。
                    val drainedRequests = debugInbox.drain()
                    if (drainedRequests.isNotEmpty()) {
                        Log.i(TAG, "MEDIA-IMMERSIVE: 执行 ${drainedRequests.size} 条调试指令")
                    }
                    drainedRequests.forEach { request ->
                        request.complete(
                            handleImmersiveDebugCommand(
                                request.command,
                                playerRig,
                                barRig,
                                navigator,
                                controllerRay,
                                handSource,
                                clickRouter,
                            ),
                        )
                    }
                    // 第二条通道：舱内宿主在窗口态投给播放页的动作（`MediaDebugPort`）。
                    // 沉浸时宿主已销毁，正常情况下不会有新动作，保留是为了兼容"进沉浸前刚投递"的那一拍。
                    MediaDebugPort.drain().forEach { action ->
                        applyBarDebugAction(action, playerRig, barRig, navigator)
                    }
                    MediaDebugPort.publishReadout(
                        barRig.statusLine(playerRig.state.snapshot) + " | " + playerRig.state.readout(),
                    )
                    // 视频页有自己的帧循环（与主舞台分开）：单独记一条 `loop:media`，
                    // 否则"看视频时掉帧"会被主舞台的帧体读数误判成平台渲染慢。
                    ProbeMeter.recordLoop("loop:media", intervalNanos, System.nanoTime() - bodyStartNanos)
                    PerfLiveReporter.tick(frameNanos)
                    framesSinceChannelLog++
                    if (framesSinceChannelLog >= CHANNEL_LOG_FRAME_INTERVAL) {
                        framesSinceChannelLog = 0
                        Log.i(
                            TAG,
                            "MEDIA-IMMERSIVE: 调试通道 ${DebugCommandChannel.describe()} " +
                                "眼位换算Δ=${String.format(java.util.Locale.US, "%.1f", lastSpaceDeltaM * 100f)}cm " +
                                "本页队列=${debugInbox.pendingCount}",
                        )
                    }
                }
            }
        } finally {
            DebugCommandChannel.release(debugInbox)
        }
    }

    SpatialView(
        Modifier.fillMaxSize()
            // 平台空间输入（标准链路）：悬停给高亮，点击给动作。
            // 两者必须分开两个 `pointerInput`：一个 Modifier 里只能放一个空间手势（KB 06 §4.2）。
            // 模拟器不给可用落点时这两条 Modifier 什么都不派发，控制条照常由手柄射线驱动。
            .spatialHoverInput(
                context,
                { x, y, z -> sceneContent.value?.spacePointOf(x, y, z) },
            ) { point, _, _ -> barRig.hoverAt(point) }
            .spatialTapInput(
                context,
                { x, y, z -> sceneContent.value?.spacePointOf(x, y, z) },
            ) { click ->
                val route = clickRouter.route(click)
                when {
                    route.ownerId != null -> Unit // 控制条已处理（含"条内空白 → 收起"）
                    // 被源开关挡掉的输入不算"点空白"：既不该召唤控制条，也不该记成玩家点歪
                    route.isRejected -> Log.i(
                        TAG,
                        "MEDIA-IMMERSIVE: 点击被源开关拒绝(${click.kind}) → 不动作",
                    )
                    // 收起态：平台点击落在任何地方都算召唤控制条（沉浸里没有别的东西可点）
                    else -> Log.i(TAG, "MEDIA-IMMERSIVE: 平台点击落到空白 → 召唤控制条（${barRig.setVisible(true)}）")
                }
            },
        // 与窗口页同一条约定：content / initial 两个 lambda 都调 attach，attach 必须幂等。
        { scene, _ ->
            sceneContent.value = scene
            spaceFrame.attach(scene)
            sphereRig.attach(scene, playerRig.videoOutput, snapshot.projection)
            barRig.attach(scene)
        },
        {},
        { scene, _ ->
            sceneContent.value = scene
            spaceFrame.attach(scene)
            sphereRig.attach(scene, playerRig.videoOutput, snapshot.projection)
            barRig.attach(scene)
        },
    )
}

/**
 * 沉浸期间执行一条 HTTP 调试指令，并同步回包。
 *
 * 与窗口页的 `handleMediaDebugCommand` 是两份实现：依赖不同（这里多一条控制条 `barRig`），
 * 但**动作语义必须一致**——不能出现"窗口态能 pause、沉浸态不能"。
 *
 * 为什么这层必须存在：进沉浸时窗口被最小化、窗口帧循环停了，`DebugCommandChannel`
 * 的所有权已经交到本页；只 claim 不 drain 会让指令永远排队（2026-12-07 实测）。
 *
 * @return 回给调试通道的一行结果（失败时以"失败："开头）
 */
private fun handleImmersiveDebugCommand(
    command: com.spacetraveler.debug.command.DebugCommand,
    playerRig: MediaPlayerRig,
    barRig: MediaImmersiveBarRig,
    navigator: com.pico.spatial.ui.platform.containers.SpatialNavigator?,
    controllerRay: com.spacetraveler.hud.adapter.ControllerRaySource,
    handSource: com.spacetraveler.avatar.adapter.HandPoseSource?,
    clickRouter: SpatialClickRouter,
): String {
    if (command !is com.spacetraveler.debug.command.DebugCommand.MediaControl) {
        return "沉浸播放中：本 Stage 只处理 media 指令（收到 ${command.describe()}）"
    }
    return when (command.action) {
        // 控制条读数 + 播放器读数：一条命令就能判断"条在不在、播到哪"
        "status" ->
            barRig.statusLine(playerRig.state.snapshot) + " | " + playerRig.state.readout()
        "bar" -> barRig.setVisible(command.argument != "off")
        // `tap <u>`：按**平台点击的同一条路**注入一次落点（`u` 是条内横向位置 0..1，
        // 纵向固定 0.5）。用途是模拟器里验"落点 → 面 → 按钮 → 动作"整条链路：
        // 模拟器不给 `position3D`（KB 06 §4.1），平台手势在这台机器上根本派发不出来。
        "tap" -> {
            val u = command.argument?.toFloatOrNull()?.takeIf { it in 0f..1f }
                ?: return "失败：media tap 需要一个 0..1 的横向位置（例：media tap 0.67）"
            val point = barRig.pointAtUv(u, 0.5f)
                ?: return "失败：控制条还没有摆位（先 media bar on，等一帧）"
            val route =
                clickRouter.route(
                    com.spacetraveler.interaction.SpatialClick(
                        pointM = point,
                        kind = com.spacetraveler.interaction.ClickKind.GAZE_PINCH,
                        source = com.spacetraveler.interaction.ClickSource.DEBUG,
                    ),
                )
            "media tap u=$u → 落点=${point.describe()}m 归=${route.ownerId ?: "空白"} " +
                "处理=${route.handled} | ${clickRouter.statusLine()}"
        }
        // `click`：模拟器不派发扳机（KB C37），这里写的是与真实回调同一对字段，
        // 消费侧仍是 `barRig.update(triggerClicked=…)` 那一刻 —— 验的是产品链路本身。
        "click" -> {
            controllerRay.injectClick()
            "media click：已注入一次扳机点击（下一帧消费）"
        }
        // `pinch`：模拟器没有真手（KB C15），注入一帧合成捏合，走**产品同一条**捏合链路
        // （采样 → 分类 → 去抖 → 上升沿 → 点击）。第二次 `media pinch` 松开，
        // 这样才能验到"按住不放只算一次点击"。
        "pinch" -> {
            val source = handSource ?: return "失败：手部数据源不可用，无法注入捏合"
            val holding = source.injectedGestureOrNull() == com.spacetraveler.avatar.gesture.HandGesture.PINCH
            val next = if (holding) null else com.spacetraveler.avatar.gesture.HandGesture.PINCH
            runCatching { source.injectGesture(next) }
                .onFailure { return "失败：注入失败 -> ${it.message}" }
            if (next == null) {
                "media pinch：已松开（回到真实手部 / 手柄）"
            } else {
                "media pinch：已注入捏合（下一帧起按去抖稳定，上升沿消费一次点击）"
            }
        }
        "play" -> {
            playerRig.play()
            "media play ok"
        }
        "pause" -> {
            playerRig.pause()
            "media pause ok"
        }
        "toggle" -> {
            playerRig.togglePlayPause()
            "media toggle ok"
        }
        "seek" ->
            command.argument?.toFloatOrNull()?.let {
                playerRig.seekToFraction(it)
                "media seek ok"
            } ?: "失败：seek 需要 0..1 的比例"
        "volume" ->
            command.argument?.toIntOrNull()?.let {
                playerRig.setVolumePercent(it)
                "media volume ok"
            } ?: "失败：volume 需要 0..100"
        "projection" ->
            parseProjection(command.argument)?.let {
                playerRig.setProjection(it)
                "media projection -> ${it.logName}"
            } ?: "失败：不认识的投影 ${command.argument}"
        "immersive" ->
            if (command.argument == "off") {
                exitImmersive(navigator, playerRig.state, "debug", null)
                "media immersive off：已请求退出"
            } else {
                "media immersive on：已经在沉浸中"
            }
        // `media back`：先让浏览器会话回浏览形态，再退沉浸并恢复窗口。
        // 顺序与窗口页一致（那边也是「先 back，再 exit」）。
        "back" -> {
            com.spacetraveler.browser.adapter.BrowserDebugHandle.command("back", null)
            exitImmersive(navigator, playerRig.state, "back-debug", null)
            "media back：已请求退出沉浸并返回浏览"
        }
        // 只读类：窗口不在也能读（验证脚本常要在沉浸里回读网页状态与像素探针）。
        "browser" -> com.spacetraveler.browser.adapter.BrowserDebugHandle.command("state", null)
        "pixels" -> com.spacetraveler.browser.adapter.BrowserDebugHandle.command("pixels", null)
        "probe" -> com.spacetraveler.window.probe.WindowLayerDepthProbe.command(command.argument)
        else ->
            "沉浸播放中：不支持 ${command.action}（先 media immersive off 退出沉浸再试）"
    }
}

/**
 * 沉浸期间执行一条调试动作。
 *
 * 为什么需要两份：窗口最小化后它的帧循环停了，`MediaScreenPage` 里的那份收不到动作；
 * 而验证"控制条会不会收起 / 能不能召唤"必须能在沉浸里注入。两份都只是**转发**到
 * `MediaPlayerRig` 的公开接口，唯一写者不变。
 */
private fun applyBarDebugAction(
    action: MediaDebugPort.Action,
    playerRig: MediaPlayerRig,
    barRig: MediaImmersiveBarRig,
    navigator: com.pico.spatial.ui.platform.containers.SpatialNavigator?,
) {
    Log.i(TAG, "MEDIA-IMMERSIVE: 调试动作 ${action.verb} ${action.argument ?: ""}")
    when (action.verb) {
        "play" -> playerRig.play()
        "pause" -> playerRig.pause()
        "toggle" -> playerRig.togglePlayPause()
        "seek" -> action.argument?.toFloatOrNull()?.let { playerRig.seekToFraction(it) }
        "volume" -> action.argument?.toIntOrNull()?.let { playerRig.setVolumePercent(it) }
        "projection" -> parseProjection(action.argument)?.let { playerRig.setProjection(it) }
        "bar" -> {
            val show = action.argument != "off"
            Log.i(TAG, "MEDIA-IMMERSIVE: ${barRig.setVisible(show)}")
        }
        "immersive" ->
            if (action.argument == "off") {
                exitImmersive(navigator, playerRig.state, "debug", null)
            }
        else -> Log.w(TAG, "MEDIA-IMMERSIVE: 不认识的动作 ${action.verb}")
    }
}

/**
 * 退出沉浸的统一出口：**先**回舱内 Stage，**再**把最小化的窗口还回来。
 *
 * 顺序反了会出现"网页/控制条先冒出来、视野还包在球里"的中间态。
 * 窗口是进沉浸时 `minimizeWindowContainer` 收起的，所以这里用同名 restore。
 *
 * @param navigator 容器导航句柄；`null` = 取不到（只能改播放状态，窗口保持收起）
 * @param state 会话状态（唯一写者仍是它）
 * @param reason 日志用原因
 * @param nextProjection 非 `null` = 退出后顺带换投影（从控制条切回平面时用）
 */
private fun exitImmersive(
    navigator: com.pico.spatial.ui.platform.containers.SpatialNavigator?,
    state: com.spacetraveler.media.MediaSessionState,
    reason: String,
    nextProjection: com.spacetraveler.media.MediaProjection?,
) {
    val handle = navigator
    if (handle == null) {
        Log.w(TAG, "MEDIA-IMMERSIVE: 没有导航句柄，无法退出沉浸（$reason）")
        nextProjection?.let { state.setProjection(it) }
        state.setImmersive(false)
        return
    }
    MediaStageTransition.requestExit(handle, reason) { settled ->
        nextProjection?.let { state.setProjection(it) }
        state.setImmersive(false)
        // 窗口在进沉浸时被收起：先恢复它，再让窗口页按快照重建预览面。
        // **必须带 tag**（2026-12-07 实测）：`minimizeWindowContainer(id, tag)` 收起的是
        // 「同 id + 该 tag」那个实例，只给 id 的 restore 认不回它 —— 返回 false，
        // 窗口继续最小化，窗口页的帧循环不再跑，连调试通道的指令都没人 drain。
        val restored =
            runCatching {
                    handle.restoreWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)
                }
                .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: 恢复窗口失败 -> ${it.message}") }
                .getOrDefault(false)
        // 部分模拟器在切换 Stage 时直接销毁最小化窗口。只有明确回网页时，
        // 在舱内/地表成功恢复后按原 tag 重开，仍复用 BrowserWindowOwner 的会话。
        if (!restored && settled &&
            com.spacetraveler.browser.adapter.BrowserWindowOwner.state.snapshot.mode ==
                com.spacetraveler.browser.BrowserMode.WEB
        ) {
            runCatching { handle.openWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG) }
                .onSuccess { Log.i(TAG, "MEDIA-IMMERSIVE: 已请求重新挂接网页窗口") }
                .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: 重挂网页窗口失败", it) }
        }
        Log.i(
            TAG,
            "MEDIA-IMMERSIVE: 已退出沉浸（$reason）舱内Stage回来=$settled 窗口恢复=$restored " +
                "投影=${nextProjection?.logName ?: "不变"}",
        )
    }
}

private const val TAG = "SpaceTraveler"

/**
 * 沉浸播放 Stage 的「Stage → 内容空间」换算持有者。
 *
 * 为什么要一个小类：`StageToContentFrame` 的换算锚点是一个挂在**某个 content 实例**下的
 * 空实体，容器一换就必须重建；而 Compose 的 `attach` lambda 每次重组都会重跑、
 * 沉浸页还可能在容器重建后继续存活。用 `===` 判实例，保证"每个容器一份、换容器才重建"。
 *
 * 不换算的代价（审查 2026-12-09 C2）：控制条按 Stage 眼位摆进内容空间，
 * 会整体偏玩家侧后方 26 cm（模拟器 / 真机实测 `|T| = 25.6 cm`），
 * 手柄射线落点同偏差 —— 表现为"明明指着按钮却不亮"。
 */
private class ImmersiveSpaceFrame {

    /** 已经建过换算锚点的那一份 content（`null` = 还没 attach 过）。 */
    private var attachedContent: SpatialViewContent? = null

    /** 当前的换算器；`null` = 还没拿到容器。 */
    var frame: StageToContentFrame? = null
        private set

    /**
     * 给这一份 content 准备换算器（幂等）。
     *
     * @param content 本次 `SpatialView` 的容器
     */
    fun attach(content: SpatialViewContent) {
        if (attachedContent === content) return
        attachedContent = content
        frame = StageToContentFrame(content)
    }
}

/** 每多少帧打一行调试通道状态（≈2 s @ 60 fps）；只用于取证，不影响行为。 */
private const val CHANNEL_LOG_FRAME_INTERVAL = 120
