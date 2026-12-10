package com.spacetraveler.browser.adapter

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.spacetraveler.debug.perf.ProbeMeter
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.layout.DepthAlignment
import com.pico.spatial.ui.foundation.layout.alignDepth
import com.pico.spatial.ui.foundation.layout.depth
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.spacetraveler.browser.BrowserMode
import com.spacetraveler.browser.BrowserSessionState
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.BrowserTileTarget
import com.spacetraveler.media.MediaPanelSpec

/**
 * 浏览器窗口的**页面层**：一张 GeckoView 画出来的 3D 面 + 接手指的透明输入层。
 *
 * ## 三层结构（从后往前）
 *
 * ```
 * ┌────────────────────────────────────────────┐
 * │ SpatialView：BrowserQuadRig 的四边形        │  ← 网页纹理（贴在窗口背面）
 * ├────────────────────────────────────────────┤
 * │ 透明 Box + browserTouchInput                │  ← 接手指，换算成视口像素喂给引擎
 * ├────────────────────────────────────────────┤
 * │ 视频浮层按钮 / 提示条                       │  ← 只在检测到网页视频时出现
 * └────────────────────────────────────────────┘
 * ```
 *
 * ## 尺寸为什么三处同源
 *
 * | 用的地方 | 单位 | 来源 |
 * | --- | --- | --- |
 * | 四边形网格 | 米 | `onSizeChanged` 的 px → dp → `dpToLength` |
 * | 网页视口 | 像素 | `onSizeChanged` 的 px（上限 [MAX_TEXTURE_WIDTH_PX]） |
 * | 输入换算 | 比例 | 区域 px 与视口 px 相除（[browserTouchInput]） |
 *
 * 三处只要有一处按窗口 dp 硬算，缩放窗口后就会出现"页面只占面板一角"或"点击偏位"。
 *
 * @param state 浏览器会话状态（唯一写者）
 * @param snapshot 当前快照（决定要不要让引擎活跃）
 * @param engine 网页引擎；由窗口装配层持有（切到播放器再回来时不重建会话）
 */
@Composable
fun BrowserPageLayer(
    state: BrowserSessionState,
    snapshot: BrowserSnapshot,
    engine: GeckoBrowserEngine?,
) {
    val converter = LocalPhysicalLengthConverter.current
    val density = LocalDensity.current

    // 四边形只建一次：重建会让纹理重新分配、页面闪一下。
    val quadRig = remember { BrowserQuadRig(sessionTag = "main") }

    // 区域尺寸（px）：决定四边形米数与网页视口像素。
    var areaPx by remember { mutableStateOf(IntSize.Zero) }
    // 首帧还没量到尺寸（`IntSize.Zero`）时必须**什么都不建**：
    // 按 0 建出来的纹理是 1×1，随后立刻被改成 1440×762，等于让 Gecko 在页面加载过程中
    // 重建一次合成器（实测：窗口重挂时连续两条 `已绑定渲染目标 1x1` / `1440x762`）。
    // 模拟器的 GL 编码器在这种重建里崩过一次（`libGLESv2_enc.so glcpp_preprocess`，
    // 2026-12-07），所以宁可等一帧量到尺寸再开始。
    val hasArea = areaPx.width > 1 && areaPx.height > 1
    val areaAspect =
        if (hasArea) areaPx.width.toFloat() / areaPx.height.toFloat() else 16f / 9f
    // 视口像素：宽度按区域像素、上限 1440（再高对 1280dp 的窗口没有增益，只是多耗合成）。
    val viewportWidthPx = if (hasArea) areaPx.width.coerceIn(1, MAX_TEXTURE_WIDTH_PX) else 0
    val viewportHeightPx = if (hasArea) (viewportWidthPx / areaAspect).toInt().coerceAtLeast(1) else 0
    // 四边形米尺寸：由区域 dp 经平台换算器得到，与窗口尺寸同源。
    val widthMeter =
        with(density) {
            if (areaPx.width > 0) {
                // 区域像素 → dp → 米：dpToLength 收的是 Dp（平台按自己的 dp→米系数换算），
                // 传 Float 会编译不过，也说明换算口径没对齐。
                converter.dpToLength((areaPx.width / density.density).dp, LengthUnit.Meters)
            } else {
                converter.dpToLength(MediaPanelSpec.WINDOW_WIDTH_DP, LengthUnit.Meters)
            }
        }
    val heightMeter = (widthMeter / areaAspect).coerceAtLeast(0.05f)

    // 引擎不可用：不画黑块，给一行明确的原因（否则"窗口一片黑"无法归因）。
    if (engine == null) {
        state.onEngineProblem("网页引擎不可用（GeckoRuntime 初始化失败），请查看日志 BROWSER:")
        Box(modifier = Modifier.fillMaxSize().background(BrowserTheme.paper))
        return
    }
    // 区域尺寸变化 → 换网格 + 换视口（纹理像素变了要重新绑 Surface）。
    LaunchedEffect(hasArea, widthMeter, heightMeter, viewportWidthPx, viewportHeightPx) {
        if (!hasArea) return@LaunchedEffect
        val textureChanged =
            ProbeMeter.measure("browser.resize") {
                quadRig.setSize(
                    widthM = widthMeter,
                    heightM = heightMeter,
                    textureWidthPx = viewportWidthPx,
                    textureHeightPx = viewportHeightPx,
                )
            }
        if (textureChanged) {
            ProbeMeter.measure("browser.bindSurface") {
                quadRig.renderTexture()?.let { engine.bindSurface(it, viewportWidthPx, viewportHeightPx) }
            }
        } else {
            ProbeMeter.measure("browser.resizeViewport") {
                engine.resizeViewport(viewportWidthPx, viewportHeightPx)
            }
        }
    }

    // 首次进入 / 地址变化 → 加载。只在这里把"快照里的 URL"翻译成一次引擎调用：
    // 界面（地址栏 / 标签 / 快捷卡片）只改状态，不直接碰引擎 —— 否则同一次导航会被
    // 加载两遍（实测日志：`loadUri` 连续两条），第二次把第一次的进度打回 0%。
    // 窗口重挂（Stage 切换回来）时 effect 会再跑一次：地址与加载代都没变就跳过，
    // 页面保留滚动位置与页面内状态（用户要求"返回浏览不丢页面状态"）。
    //
    // `hasArea` 也算一个键：没量到尺寸之前加载，等于先让页面按 1×1 排版、再被拉成 1440 宽，
    // 中间那一轮重排与合成器重建既慢又容易触发模拟器的 GL 编码器崩溃（见上方注释）。
    LaunchedEffect(hasArea, snapshot.currentUrl, snapshot.loadGeneration) {
        if (!hasArea) return@LaunchedEffect
        val url = snapshot.currentUrl ?: return@LaunchedEffect
        ProbeMeter.measure("browser.load") { engine.loadIfNeeded(url, snapshot.loadGeneration) }
    }

    // 窗口隐藏 / 关闭：引擎要跟着停（后台页面继续跑动画会白烧电）。
    // 引擎归**装配层**所有，所以这里只释放本层自己的四边形，不 dispose 引擎 ——
    // 切到播放器再回来时同一个会话还在，页面不必重新加载。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, quadRig) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> engine.setActive(false)
                    Lifecycle.Event.ON_RESUME -> engine.setActive(true)
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // 组合被拆掉（切走 / 关闭）时四边形必须还资源：实体属于这块场景，场景一销毁就失效。
            // 先把引擎的渲染目标摘掉（会话留着），再关纹理 —— 反过来会让 Gecko 往一张
            // 已经 close 的 Surface 里画。
            engine.detachSurface()
            quadRig.release()
        }
    }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(BrowserTheme.paper)
                .onSizeChanged { areaPx = it },
    ) {
        // 网页纹理：钉到窗口背面，避免浮在窗口前面被窗口边界裁掉（与视频面板同一条坑）。
        SpatialView(
            Modifier.fillMaxSize().depth(0.dp).alignDepth(DepthAlignment.DepthBack),
            // 两个 lambda 都调 attach：`content` 每次重组都重跑、`initial` 只跑一次，
            // 先后顺序不保证 ⇒ attach 必须幂等（`BrowserQuadRig` 里已按实体判重）。
            { scene, _ -> attachQuad(quadRig, engine, scene, viewportWidthPx, viewportHeightPx) },
            {},
            { scene, _ -> attachQuad(quadRig, engine, scene, viewportWidthPx, viewportHeightPx) },
        )
        // 透明输入层：浏览器内容不在 Compose 命中树里，手指要在这里接住再转发。
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .browserTouchInput(
                        engine = engine,
                        viewportWidthProvider = { engine.viewportWidth() },
                        viewportHeightProvider = { engine.viewportHeight() },
                    ),
        )
        BrowserVideoOverlay(
            snapshot = snapshot,
            onPlay = { offer, projection -> state.requestPlayback(offer, projection) },
        )
        snapshot.notice?.let { notice -> BrowserNoticeBar(notice) }
    }
}

/**
 * 挂四边形（幂等），并在**第一次**挂上时把纹理交给引擎。
 *
 * 放在顶层函数里而不是 lambda 内联：两个 lambda 都要调它，内联会复制两份
 * "先 attach 再 bind"的顺序，两份迟早会漂成不一样。
 */
private fun attachQuad(
    quadRig: BrowserQuadRig,
    engine: GeckoBrowserEngine,
    scene: com.pico.spatial.core.container.SpatialViewContent,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
) {
    // 没量到尺寸：**不要**先按 1×1 建面再改（见调用处那条 GL 编码器崩溃的实测）。
    if (viewportWidthPx <= 1 || viewportHeightPx <= 1) return
    if (!quadRig.isAttached) {
        quadRig.attach(scene)
        Log.i(TAG, "BROWSER: 四边形已挂到场景")
    }
    quadRig.renderTexture()?.let { texture ->
        engine.bindSurface(texture, viewportWidthPx, viewportHeightPx)
    }
}

/**
 * 视口像素宽度上限。
 *
 * 窗口默认 1280 dp 宽、模拟器密度约 2.0 ⇒ 区域像素会到 2400 左右。按 2400 建纹理意味着
 * 网页合成要跑 2400×1400，而这块面在视野里只占约 26°（看不出一倍像素的差别）。
 * 1440 是"文字仍然清晰、合成成本可控"的折中；调大前先在模拟器量与帧率。
 */
private const val MAX_TEXTURE_WIDTH_PX = 1440

private const val TAG = "SpaceTraveler"

/**
 * 首页里的一张**快捷卡片**：图标位用两个字母的缩写，避免引入图标资源。
 *
 * @param tile 对应的标签
 * @param subtitle 卡片副标题（说明点开是什么）
 */
data class BrowserQuickCard(val tile: BrowserTile, val subtitle: String)

/**
 * 首页快捷卡片的默认集合：固定第一位「流媒体播放」+ 用户加的标签。
 *
 * 不预置外部站点：模拟器与离线环境连不上外网，预置一堆打不开的书签会让
 * "浏览器坏了"和"没网"混成同一个现象。
 *
 * @param snapshot 当前快照
 * @return 卡片列表（第 1 张永远是流媒体播放）
 */
fun quickCardsOf(snapshot: BrowserSnapshot): List<BrowserQuickCard> =
    snapshot.tiles.map { tile ->
        when (val target = tile.target) {
            BrowserTileTarget.Streaming ->
                BrowserQuickCard(tile, "本机视频 · SMB · WebDAV")
            is BrowserTileTarget.Web -> BrowserQuickCard(tile, target.url)
        }
    }

/** 卡片缩略标（取标签前两个字）：没有图标资源时用它当"图标"。 */
fun BrowserTile.monogram(): String = label.take(2)

/** 当前模式是不是"在看网页"（只用来决定要不要显示引擎层）。 */
fun BrowserSnapshot.showsWebSurface(): Boolean = mode == BrowserMode.WEB
