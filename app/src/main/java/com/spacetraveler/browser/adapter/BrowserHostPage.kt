package com.spacetraveler.browser.adapter

import android.util.Log
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.BrowserTileTarget
import org.json.JSONArray
import org.json.JSONObject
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.spacetraveler.browser.BrowserMode
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.media.adapter.MediaScreenPage

/**
 * 系统显示屏窗口的**内容根**：浏览器与播放器共用同一个窗口。
 *
 * ## 为什么要一个窗口装两种东西
 *
 * 用户的原话是「点击平板上的 app 后展开在玩家眼前的是此浏览器窗口」，而"把网页视频交给
 * 空间播放器"之后画面必须是同一块屏 —— 换一个窗口意味着玩家面前突然多出一块新屏，
 * 原来那块还停在网页上。所以这里是**一个窗口、两个形态**：
 *
 * | 快照 `mode` | 画什么 | 谁拥有状态 |
 * | --- | --- | --- |
 * | [BrowserMode.HOME] | 首页（原生 Compose） | `BrowserSessionState` |
 * | [BrowserMode.WEB] | 网页（引擎纹理 + 输入层） | 引擎 + `BrowserSessionState` |
 * | [BrowserMode.HUB] | 流媒体播放页 | `BrowserSessionState` |
 * | [BrowserMode.PLAYER] | `MediaScreenPage`（成熟的空间播放链路） | `MediaPlayerRig` |
 *
 * ## 引擎归这一层所有
 *
 * 切到播放器时网页引擎**不销毁**（只 `setActive(false)` 停掉动画与音频）。这样"返回浏览"
 * 能立刻回到原页面，不必重新加载；窗口关闭（`ON_DESTROY`）才 `dispose`。
 */
@Composable
fun BrowserHostPage() {
    val context = LocalContext.current
    // 会话状态归进程级所有者：进 180°/360° 沉浸会关 Stage（窗口组合被拆），
    // 状态挂在窗口里就会丢；用户要求"返回浏览不丢页面状态"。
    val state = BrowserWindowOwner.state

    // 平台状态 → Compose 状态（唯一写者仍是 `BrowserSessionState`）。
    var snapshot by remember { mutableStateOf(state.snapshot) }
    DisposableEffect(state) {
        val listener: (BrowserSnapshot) -> Unit = { snapshot = it }
        state.addListener(listener)
        onDispose { state.removeListener(listener) }
    }

    var network by remember { mutableStateOf(false) }
    val bookmarks = remember { context.getSharedPreferences("browser_bookmarks", 0) }
    LaunchedEffect(state) {
        if (state.snapshot.userTiles.isEmpty()) {
            val saved = runCatching { JSONArray(bookmarks.getString("sites", "[]")) }.getOrNull()
            if (saved != null) for (i in 0 until saved.length()) {
                val site = saved.optJSONObject(i) ?: continue
                val url = site.optString("url")
                state.addTile(BrowserTile(url, site.optString("name"), BrowserTileTarget.Web(url)))
            }
        }
    }
    fun saveSites() {
        val sites = JSONArray()
        state.snapshot.userTiles.forEach { tile ->
            val target = tile.target as? BrowserTileTarget.Web ?: return@forEach
            sites.put(JSONObject().put("url", target.url).put("name", tile.label))
        }
        bookmarks.edit().putString("sites", sites.toString()).apply()
    }

    // 引擎：进程级所有者持有，窗口重挂只重新绑定渲染目标，**不重建会话**。
    // 冷启 Gecko 要几秒，且重建会话会让网页从头加载（返回浏览时会丢滚动位置）。
    val engine = remember { BrowserWindowOwner.attach(context) }

    // 影院模式：收起导航 + 标签行，网页占满整块窗口。
    // 状态放在 `BrowserSessionState`（唯一写者）而不是窗口内 `remember`：
    // 进沉浸会关 Stage、窗口组合重建，局部状态会让"回来以后导航条自己冒出来"。
    val chromeHidden = snapshot.mode == BrowserMode.WEB && !snapshot.chromeVisible

    // 只有"在看网页"时引擎才活跃：在播放器 / 首页时后台页面不该继续跑动画与音频。
    LaunchedEffect(snapshot.mode) {
        engine?.setActive(snapshot.mode == BrowserMode.WEB)
    }

    // 调试后门由所有者登记（窗口被 Stage 拆掉时，`media browser` 仍能读到状态与引擎）。

    // 窗口组合被销毁（Stage 切换 / 关窗）：**不**立刻销毁会话 —— 沉浸播放结束回来时
    // 要原样复用；给一个保留期，超时才释放（见 `BrowserWindowOwner`）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, engine) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) {
                    BrowserWindowOwner.scheduleIdleDispose("窗口销毁")
                    Log.i(TAG, "BROWSER: 窗口关闭，网页会话进入保留期")
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(modifier = Modifier.fillMaxSize().background(BrowserTheme.paper)) {
        // 播放器形态**不画浏览器导航条**（2026-12-07）：
        // ① 播放页自带「返回浏览」，导航条是重复入口；
        // ② 导航条 122 dp 会从视频区里挤走高度，把面板挤到工具栏下面去
        //    （R5「平面视频被一层遮住」的直接原因，见
        //    `docs/handover/iterations/2026-12-07-1456-hud-hud/plan.md` §R5）；
        // ③ 观影时屏幕上不该有地址栏。关窗 / 最小化仍走系统标题栏。
        if (snapshot.mode != BrowserMode.PLAYER && !chromeHidden) {
            BrowserChrome(
                snapshot = snapshot,
                onAddressChange = { state.setAddressText(it) },
                onSearch = { text ->
                    val url = state.submitAddress(text)
                    if (url == null) state.setNotice("地址为空：请输入网址或搜索词")
                },
                onBack = { engine?.goBack() },
                onForward = { engine?.goForward() },
                onReload = { engine?.reload() },
                onHome = { state.goHome() },
                onTileClick = { tile ->
                    // 点固定位（流媒体播放）不经过引擎；其余标签只改状态，
                    // 由页面层的 `LaunchedEffect(currentUrl, loadGeneration)` 统一加载。
                    state.openTile(tile)
                },
                onAddTile = {
                    snapshot.currentUrl?.let { url ->
                        val name = snapshot.pageTitle.ifBlank { android.net.Uri.parse(url).host ?: url }
                        if (state.addTile(BrowserTile(url, name, BrowserTileTarget.Web(url)))) saveSites()
                    }
                },
                onToggleFullscreen = { state.setChromeVisible(false) },
            )
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (snapshot.mode) {
                BrowserMode.HOME ->
                    BrowserHomeContent(
                        snapshot = snapshot,
                        onSearch = { text ->
                            state.submitAddress(text)
                        },
                        onTileClick = { tile ->
                            state.openTile(tile)
                        },
                        onRemoveTile = { id -> state.removeTile(id); saveSites() },
                        onLibrary = { network = it; state.openHub() },
                    )
                BrowserMode.HUB ->
                    BrowserHubPage(
                        notice = snapshot.notice,
                        network = network,
                        selectNetwork = { network = it },
                        state = state,
                        onPlay = { url, projection, title ->
                            state.requestPlayback(url, projection, title)
                        },
                    )
                BrowserMode.WEB -> BrowserPageLayer(state = state, snapshot = snapshot, engine = engine)
                BrowserMode.PLAYER -> {
                    val playback = snapshot.playback
                    MediaScreenPage(
                        remoteUrl = playback?.url,
                        remoteTitle = playback?.title,
                        initialProjection = playback?.projection
                            ?: com.spacetraveler.media.MediaProjection.FLAT_MONO,
                        onBackToBrowser = { state.leavePlayer() },
                    )
                }
            }
            // 影院模式：右上角留一个"导航"小块（可见入口，不靠发现隐藏区域）
            if (chromeHidden && snapshot.mode != BrowserMode.PLAYER) {
                BrowserChromeSummonChip(onClick = { state.setChromeVisible(true) })
            }
        }
    }
}

private const val TAG = "SpaceTraveler"
