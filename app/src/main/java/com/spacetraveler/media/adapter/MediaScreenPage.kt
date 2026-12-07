package com.spacetraveler.media.adapter

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.layout.DepthAlignment
import com.pico.spatial.ui.foundation.layout.alignDepth
import com.pico.spatial.ui.foundation.layout.depth
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.browser.adapter.BrowserDebugHandle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.debug.command.DebugCommand
import com.spacetraveler.debug.command.DebugCommandChannel
import com.spacetraveler.debug.command.DebugCommandInbox
import com.spacetraveler.debug.command.describe
import com.spacetraveler.media.MediaDebugPort
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.media.MediaPlaybackPhase
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionSnapshot
import com.spacetraveler.media.MediaSource
import com.spacetraveler.media.panelAspect
import com.spacetraveler.media.windowCarrier

/**
 * **系统显示屏**的内容：上半是 3D 视频面（`SpatialView`），下方一条播放控制条。
 *
 * ## 它在哪、谁打开它
 *
 * 这是 `WindowContainer(id = MediaPanelSpec.WINDOW_ID)` 的内容。窗口由**平板上的多媒体
 * App** 点开后展开到玩家面前（`SpatialNavigator.openWindowContainer(id, tag)`，
 * 见 `tablet/TabletShell`）；调试指令 `media open` 走同一条路径。
 *
 * ## 平面 / 沉浸：一个播放器，两个容器（2026-12-06 修正）
 *
 * | 投影 | 画面画在哪 | 窗口里显示什么 |
 * | --- | --- | --- |
 * | 平面 2D / 左右 / 上下 | 本窗口的矩形面板 | 视频面本身 |
 * | 180°（含 3D）/ 360° | **沉浸 Stage** 的球 / 半球内壁 | 同一片源的**平面预览** + 控制条 |
 *
 * 球不能塞进窗口：窗口是矩形视口，球会被裁成一块切片 —— 那正是用户反馈的
 * "播放前屏幕一直保持平直形态"。所以一选全景投影就
 * `MediaStageTransition.requestEnter(...)`（关舱内 Stage、开沉浸 Stage），
 * 切回平面投影再 `requestExit(...)`。进出都复用**同一个**播放器（`MediaPlaybackSession`），
 * 进度 / 音量 / 解码位置不会两边漂移。
 *
 * ## 生命周期（M5 / M6 的全部实现）
 *
 * | 平台事件 | 这里做什么 | 为什么 |
 * | --- | --- | --- |
 * | `ON_STOP`（最小化 = 隐藏） | `pause()`，**不释放**播放器；若在沉浸里则先退回舱内 | 隐藏后舱里不该还有声音；也不能把玩家一个人留在球里没有控制条 |
 * | `ON_RESUME`（再次打开） | 只对齐读数，**不自动播** | 打开就吵是明确要避免的 |
 * | `ON_DESTROY`（关闭） | 先退出沉浸，再释放播放器 + 网格 | M6：再次打开是 0:00；球面不能引用已释放的播放器 |
 *
 * ## 3D 视频面怎么对齐窗口
 *
 * 窗口宽高是 dp，网格尺寸要米。两边**必须同源换算**（官方 FAQ：不同源会裁切/拉伸），
 * 所以这里用 `LocalPhysicalLengthConverter.dpToLength(...)` 从窗口 dp 算出面板米数。
 *
 * ## 磨砂底板必须关掉
 *
 * `Main.kt` 里这个容器用 `enableMaterialBackground = false`，否则半透明底板会盖在
 * 视频面上（2026-12-06 模拟器实测：开着时窗口里只看到一层磨砂灰）。
 */
@Composable
fun MediaScreenPage(
    remoteUrl: String? = null,
    remoteTitle: String? = null,
    initialProjection: MediaProjection = MediaProjection.FLAT_MONO,
    onBackToBrowser: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val converter = LocalPhysicalLengthConverter.current
    // 导航句柄用于隐藏 / 关闭 / 进出沉浸；取不到时按钮降级为"只记日志"。
    val navigator = runCatching { LocalSpatialNavigator.current }.getOrNull()

    // 会话播放器由**本窗口**拥有：第一次打开时创建；关闭（ON_DESTROY）时释放。
    val playerRig = remember { MediaPlaybackSession.acquire(context) }
    val screenRig = remember { MediaScreenRig(playerRig.state) }

    // 平台状态 → Compose 状态（唯一写者仍是 MediaSessionState）。
    var snapshot by remember { mutableStateOf(playerRig.state.snapshot) }
    DisposableEffect(playerRig, screenRig) {
        val listener: (MediaSessionSnapshot) -> Unit = { snapshot = it }
        playerRig.state.addListener(listener)
        // 换源会换播放器实例（平台不允许二次 setDataSource）：本页的平面预览要跟着
        // 拆 / 装；沉浸 Stage 那边通过同一份 sink 列表自行重建。
        playerRig.addSink(screenRig)
        onDispose {
            playerRig.state.removeListener(listener)
            playerRig.removeSink(screenRig)
        }
    }

    // 面板物理尺寸：宽度按窗口宽，高度按**视频帧比例**（不是窗口比例，否则 SBS 片会糊成方的）。
    val panelWidthM = converter.dpToLength(MediaPanelSpec.WINDOW_WIDTH_DP, LengthUnit.Meters)
    val panelHeightM = panelWidthM / snapshot.projection.panelAspect(snapshot.frameAspect)

    // 首次进窗口：有外部片源就播它，否则选与投影配套的样例片源并自动播
    // （媒体 App 点开就该有画面）。
    LaunchedEffect(Unit) {
        if (playerRig.state.snapshot.phase == MediaPlaybackPhase.IDLE) {
            if (remoteUrl != null) {
                // 外部片源的画法由调用方指定的投影决定：先对齐投影，再开片源，
                // 顺序反了会先用样例投影建网格再重建一次（白掉两帧）。
                playerRig.setProjection(initialProjection)
                playerRig.openRemote(
                    url = remoteUrl,
                    projection = initialProjection,
                    title = remoteTitle ?: "网页视频",
                    autoPlay = true,
                )
            } else {
                val projection = playerRig.state.snapshot.projection
                playerRig.open(MediaSource.forProjection(projection), projection, autoPlay = true)
            }
        }
    }

    // 投影变化：换预览网格 + 换配套片源 + 进出沉浸 Stage。
    LaunchedEffect(snapshot.projection) {
        screenRig.setProjection(snapshot.projection.windowCarrier(), playerRig.player)
        // **外部片源不换片**：网页视频 / 本机视频只有那一条流，换投影只改画法。
        // 早先没这道闸，切到 180° 会把网页视频偷偷换成内置样例（看起来像"点了按钮放错片"）。
        if (!snapshot.isRemote) {
            val wanted = MediaSource.forProjection(snapshot.projection)
            if (playerRig.state.snapshot.source != wanted) {
                playerRig.open(wanted, snapshot.projection, autoPlay = true)
            }
        }
        val handle = navigator
        when {
            handle == null && snapshot.projection.isPanoramic ->
                playerRig.state.onError("没有容器导航句柄，无法进入沉浸 Stage")
            handle == null -> Unit
            snapshot.projection.isPanoramic -> {
                MediaStageTransition.requestEnter(handle, "projection") { opened ->
                    playerRig.state.setImmersive(opened)
                    if (!opened) {
                        playerRig.state.onError("沉浸 Stage 打不开：180° / 360° 只能以平面预览显示")
                    }
                }
            }
            else -> {
                MediaStageTransition.requestExit(handle, "projection") { settled ->
                    playerRig.state.setImmersive(false)
                    if (!settled) playerRig.state.onError("退出沉浸失败：舱内 Stage 没回来")
                }
            }
        }
    }

    // 面板尺寸变化（视频帧比例到达 / 窗口被缩放）：只重建平面网格。
    LaunchedEffect(panelWidthM, panelHeightM) {
        screenRig.setPanelSize(panelWidthM, panelHeightM, playerRig.player)
    }

    // 生命周期：隐藏 / 关闭的语义全在这里（见 KDoc 表）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, playerRig, screenRig) {
        val observer =
            LifecycleEventObserver { _, event ->
                Log.i(TAG, "MEDIA-SCREEN: 生命周期 $event")
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        // 隐藏：暂停但保留播放器（M5）。若正在沉浸，先把玩家送回舱内 ——
                        // 窗口一收起就没有控制条了，不能把人留在球里。
                        playerRig.pauseForHidden()
                        MediaStageTransition.exitIfImmersive(navigator, "hide")
                        playerRig.state.setImmersive(false)
                    }
                    Lifecycle.Event.ON_RESUME -> playerRig.onWindowResumed()
                    Lifecycle.Event.ON_DESTROY -> {
                        // 关闭：先退出沉浸（球面还在引用播放器），再释放（M6）。
                        MediaStageTransition.exitIfImmersive(navigator, "close")
                        playerRig.state.setImmersive(false)
                        screenRig.release()
                        MediaPlaybackSession.releaseOwner()
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // 兜底：平台把组合直接拆掉（没发 ON_DESTROY）时也要还资源；两处都幂等。
            MediaStageTransition.exitIfImmersive(navigator, "dispose")
            screenRig.release()
            MediaPlaybackSession.releaseOwner()
        }
    }

    // 每帧：推进进度 + 执行调试动作 + 写回读数（`media status` 直接读它）。
    val debugInbox = remember { DebugCommandInbox() }
    DisposableEffect(debugInbox) {
        onDispose { DebugCommandChannel.release(debugInbox) }
    }
    LaunchedEffect(playerRig, debugInbox) {
        while (true) {
            withFrameNanos { }
            playerRig.onFrameTick()
            MediaDebugPort.drain().forEach { action ->
                handleDebugAction(action, playerRig, navigator)
            }
            // 沉浸期间舱内宿主已经销毁，调试通道会**排队等本页接手**（`DebugCommandChannel`
            // 的所有权模型）。只在沉浸时 claim：否则窗口会在启动时跟舱内宿主抢通道，
            // 把整条调试链路抢走。
            if (playerRig.state.snapshot.immersive) {
                DebugCommandChannel.claim(debugInbox)
            } else {
                DebugCommandChannel.release(debugInbox)
            }
            debugInbox.drain().forEach { request ->
                request.complete(
                    handleMediaDebugCommand(request.command, playerRig, navigator),
                )
            }
            MediaDebugPort.publishReadout(playerRig.state.readout())
        }
    }

    // 沉浸播放时窗口退成"控制面板"：不画预览面、底色透明，让球面上的全景从窗口后面透出来
    // （2026-12-06：否则一块 1 m 见方的亮面板正好挡在 180° / 360° 画面的正中央）。
    val immersive = snapshot.immersive
    LaunchedEffect(immersive) {
        if (immersive) {
            // 只拆预览实体，播放器归会话所有（球面还在用它），这里不能 releaseOwner。
            screenRig.release()
            Log.i(TAG, "MEDIA-SCREEN: 沉浸中，窗口预览面已收起")
        }
    }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(if (immersive) androidx.compose.ui.graphics.Color.Transparent else TabletColors.appBackground),
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .weight(1f)
                    // 3D 内容必须被钉到窗口**背面**：`SpatialView` 自身带"窗口深度"，
                    // 内容原点默认落在视图容器中心（比背面靠前半个窗深）。不钉住的话
                    // 视频面板会浮在窗口前面（官方 FAQ《视频面板浮在窗口上方》）。
                    .alignDepth(DepthAlignment.DepthBack),
        ) {
            SpatialView(
                // `depth(0.dp)` 把视图自身的深度让位给 `alignDepth`，两者一起才真正贴到背面。
                Modifier.fillMaxSize().depth(0.dp),
                // 两个 lambda 都调 attach：`content` 每次重组都会重跑、`initial` 只跑一次，
                // 先后顺序不保证 ⇒ attach 必须幂等（`MediaScreenRig` 里已按实体名去重）。
                // 沉浸中**不**挂预览面：挂回去会让窗口重新变成一块挡在球面前面的亮面板。
                { scene, _ -> if (!immersive) screenRig.attach(scene, playerRig.player) },
                {},
                { scene, _ -> if (!immersive) screenRig.attach(scene, playerRig.player) },
            )
            // 左上角状态读数：截图取证时能直接读出阶段 / 进度 / 投影，不用再翻 logcat。
            MediaStatusReadout(
                snapshot = snapshot,
                onBackToBrowser =
                    onBackToBrowser?.let { back ->
                        {
                            // 先退出沉浸 Stage，再切回浏览形态。反序会让球面在收场过程中
                            // 引用一个已释放的播放器（窗口先切回网页 ⇒ 本页 onDispose 释放会话），
                            // 且用户会看到"网页出来了、视野还包在球里"。
                            val handle = navigator
                            if (handle != null && MediaStageTransition.immersiveOpen) {
                                MediaStageTransition.requestExit(handle, "back") { settled ->
                                    playerRig.state.setImmersive(false)
                                    back()
                                    if (!settled) {
                                        playerRig.state.onError("退出沉浸失败：舱内 Stage 没回来")
                                    }
                                }
                            } else {
                                back()
                            }
                        }
                    },
            )
            // 首帧之前与出错时，窗口中央给一行说明（否则一块黑，分不清"没画"还是"在准备"）。
            MediaCenterNotice(snapshot)
        }
        MediaControlBar(
            snapshot = snapshot,
            onTogglePlay = { playerRig.togglePlayPause() },
            onSeek = { fraction -> playerRig.seekToFraction(fraction) },
            onVolumeDelta = { delta -> playerRig.setVolumePercent(snapshot.volumePercent + delta) },
            onCycleProjection = { playerRig.setProjection(snapshot.projection.next()) },
            onToggleImmersive = {
                val handle = navigator
                if (handle != null) {
                    if (MediaStageTransition.immersiveOpen) {
                        MediaStageTransition.requestExit(handle, "button") { settled ->
                            playerRig.state.setImmersive(false)
                            if (!settled) playerRig.state.onError("退出沉浸失败：舱内 Stage 没回来")
                        }
                    } else if (snapshot.projection.isPanoramic) {
                        MediaStageTransition.requestEnter(handle, "button") { opened ->
                            playerRig.state.setImmersive(opened)
                            if (!opened) playerRig.state.onError("沉浸 Stage 打不开")
                        }
                    }
                }
            },
            onHide = {
                Log.i(TAG, "MEDIA-SCREEN: 请求隐藏（系统最小化）")
                navigator?.minimizeWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)
            },
            onClose = {
                Log.i(TAG, "MEDIA-SCREEN: 请求关闭（系统关闭）")
                navigator?.closeWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)
            },
        )
    }
}

/** 左上角状态读数：阶段 / 片源 / 投影 / 沉浸 / 进度 / 音量 / 帧尺寸。 */
@Composable
private fun MediaStatusReadout(
    snapshot: MediaSessionSnapshot,
    onBackToBrowser: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBackToBrowser != null) {
            // 「返回浏览」只在从浏览器接管过来时出现：否则"关掉窗口"才是回去的路，
            // 多一个按钮反而让两种入口的语义混淆。
            Box(
                modifier =
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(TabletColors.accent)
                        .clickable { onBackToBrowser() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(text = "← 返回浏览", color = TabletColors.textPrimary, fontSize = 14.sp)
            }
        }
        Box(
            modifier =
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(TabletColors.wallpaperTop.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text =
                    "多媒体 | ${snapshot.phase} | ${snapshot.projection.logName} | " +
                        "${if (snapshot.immersive) "沉浸中" else "窗口预览"} | " +
                        "${snapshot.sourceLabel} | 音量 ${snapshot.volumePercent}% | " +
                        "帧 ${snapshot.frameWidthPx}x${snapshot.frameHeightPx}",
                color = TabletColors.textSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

/** 窗口中央的等待 / 错误提示。 */
@Composable
private fun MediaCenterNotice(snapshot: MediaSessionSnapshot) {
    val notice =
        when {
            snapshot.phase == MediaPlaybackPhase.ERROR ->
                "播放失败：${snapshot.errorMessage ?: "未知原因"}（可换投影或关闭窗口重开）"
            snapshot.phase == MediaPlaybackPhase.PREPARING -> "正在准备片源…"
            snapshot.phase == MediaPlaybackPhase.IDLE -> "还没有片源"
            snapshot.projection.isPanoramic && !snapshot.immersive ->
                "沉浸画面在 Stage 里（本窗口只显示平面预览）"
            else -> null
        } ?: return
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier =
                Modifier.clip(RoundedCornerShape(12.dp))
                    .background(TabletColors.wallpaperTop.copy(alpha = 0.8f))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(
                text = notice,
                color = if (snapshot.phase == MediaPlaybackPhase.ERROR) {
                    TabletColors.danger
                } else {
                    TabletColors.textPrimary
                },
                fontSize = 18.sp,
                fontWeight = FontWeight(600),
            )
        }
    }
}

/**
 * 沉浸 Stage 打开期间，本窗口**代行**调试指令消费（舱内宿主已随 Stage 销毁）。
 *
 * 只认 `media` 一族；其他指令回一行说明，不去猜宿主的状态（那些东西这时根本不存在）。
 *
 * @return 回给调试通道的一行结果
 */
private fun handleMediaDebugCommand(
    command: DebugCommand,
    playerRig: MediaPlayerRig,
    navigator: SpatialNavigator?,
): String {
    if (command !is DebugCommand.MediaControl) {
        return "沉浸播放中：本窗口只处理 media 指令（收到 ${command.describe()}）"
    }
    val handle = navigator
    return when (command.action) {
        // 浏览器状态是**只读**的，沉浸期间也应该能读：验证脚本常在播放器里回读
        // "网页还在不在、探测到几条视频"。导航 / 接管这类会改窗口形态的动作不在此列
        // （它们要回到网页形态才有意义，交给退出沉浸后的宿主）。
        "browser" -> BrowserDebugHandle.command("state", null)
        "pixels" -> BrowserDebugHandle.command("pixels", null)
        // 沉浸中的「返回浏览」：先退沉浸（回复舱内 Stage），再切回浏览形态。
        "back" ->
            if (handle != null && MediaStageTransition.immersiveOpen) {
                MediaStageTransition.requestExit(handle, "back-debug") {
                        settled ->
                    playerRig.state.setImmersive(false)
                    BrowserDebugHandle.command("back", null)
                    if (!settled) playerRig.state.onError("退出沉浸失败：舱内 Stage 没回来")
                }
                "media back：已请求退出沉浸并返回浏览"
            } else {
                BrowserDebugHandle.command("back", null)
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
        "immersive" -> {
            if (handle == null) {
                "失败：没有导航句柄"
            } else if (command.argument == "off") {
                MediaStageTransition.requestExit(handle, "debug") { settled ->
                    playerRig.state.setImmersive(false)
                    if (!settled) playerRig.state.onError("退出沉浸失败：舱内 Stage 没回来")
                }
                "media immersive off：已请求退出"
            } else {
                MediaStageTransition.requestEnter(handle, "debug") { opened ->
                    playerRig.state.setImmersive(opened)
                    if (!opened) playerRig.state.onError("沉浸 Stage 打不开")
                }
                "media immersive on：已请求进入"
            }
        }
        "status" -> playerRig.state.readout()
        else -> "沉浸播放中：不支持的 media 动作 ${command.action}"
    }
}

/**
 * 执行一条调试动作（`media play|pause|seek|volume|projection|immersive`）。
 *
 * 开关 / 隐藏 / 关闭不在这里：那三个要 `SpatialNavigator`，由舱内宿主直接做。
 */
private fun handleDebugAction(
    action: MediaDebugPort.Action,
    playerRig: MediaPlayerRig,
    navigator: SpatialNavigator?,
) {
    Log.i(TAG, "MEDIA-SCREEN: 执行调试动作 ${action.verb} ${action.argument ?: ""}")
    when (action.verb) {
        "play" -> playerRig.play()
        "pause" -> playerRig.pause()
        "toggle" -> playerRig.togglePlayPause()
        "seek" -> action.argument?.toFloatOrNull()?.let { playerRig.seekToFraction(it) }
        "volume" -> action.argument?.toIntOrNull()?.let { playerRig.setVolumePercent(it) }
        "projection" -> parseProjection(action.argument)?.let { playerRig.setProjection(it) }
        "immersive" -> {
            val handle = navigator ?: return
            if (action.argument == "off") {
                MediaStageTransition.requestExit(handle, "port") { settled ->
                    playerRig.state.setImmersive(false)
                    if (!settled) playerRig.state.onError("退出沉浸失败：舱内 Stage 没回来")
                }
            } else {
                MediaStageTransition.requestEnter(handle, "port") { opened ->
                    playerRig.state.setImmersive(opened)
                    if (!opened) playerRig.state.onError("沉浸 Stage 打不开")
                }
            }
        }
        else -> Log.w(TAG, "MEDIA-SCREEN: 播放页不认识的动作 ${action.verb}")
    }
}

/**
 * 解析投影参数：接受序号 `0..5` 或领域名字（`平面 / 左右 / 上下 / 180 / 180 3D / 360`）。
 *
 * @return 解析不出时 `null`（调用方只记日志，不改当前投影）
 */
internal fun parseProjection(text: String?): MediaProjection? {
    if (text == null) return null
    // 数字文本既可能是序号也可能是角度（`180` / `360`）：序号越界时**继续往下按名字匹配**，
    // 不要在这里直接返回 null —— 那个坑在 2026-12-07 实测过一次（`media webplay 180` 报
    // "投影参数不认识"）。
    text.toIntOrNull()?.let { index ->
        MediaProjection.entries.getOrNull(index)?.let { return it }
    }
    val key = text.trim().lowercase(java.util.Locale.US)
    return MediaProjection.entries.firstOrNull { it.logName == key }
        ?: when (key) {
            "2d", "flat", "平面2d" -> MediaProjection.FLAT_MONO
            "sbs", "左右" -> MediaProjection.FLAT_SBS
            "tb", "上下" -> MediaProjection.FLAT_TB
            // 半球两种投影的常用简称。`180` = 左右并排（本项目拿来验的那支样片就是 SBS），
            // 单眼半球要显式写 `180mono`，免得"180"在两种含义之间摇摆。
            "180", "1803d", "180 3d", "180sbs", "p180sbs" -> MediaProjection.PANORAMA_180_SBS
            "180mono", "p180" -> MediaProjection.PANORAMA_180
            "360", "全景", "p360" -> MediaProjection.PANORAMA_360
            else -> null
        }
}

/** 日志标签（与全项目一致的 `SpaceTraveler`，配合 logcat `-s SpaceTraveler` 过滤）。 */
private const val TAG = "SpaceTraveler"
