package com.spacetraveler.browser.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.BrowserTileTarget
import com.spacetraveler.design.TabletColors

/**
 * 浏览器窗口顶部的**导航条 + 标签行**。
 *
 * ## 布局照用户给的参考图
 *
 * ```
 * [←][→][⟳][⌂]  [ 搜索框 / 地址栏                          ]
 * ─────────────────────────────────────────────────────────
 * [流媒体播放][站点A][站点B][+]
 * ```
 *
 * 地址栏用平台的 `SearchField`（PICO 设计系统里的那一个），不是自绘的输入框：
 * 它自带系统键盘的搜索键、焦点态与主题色，和"浏览器地址栏"的形态也一致。
 *
 * ## 「流媒体播放」为什么画成特殊样式
 *
 * 它**删不掉、换不掉、永远第一**（规则在 `BrowserHomeTiles`，界面只负责显示）。
 * 用强调色把它与其他标签区分开，用户一眼就知道这个位置是保留的。
 *
 * @param snapshot 当前浏览器快照
 * @param onAddressChange 地址栏输入（只改文本）
 * @param onSearch 地址栏提交（回车 / 键盘搜索键）
 * @param onBack 后退
 * @param onForward 前进
 * @param onReload 刷新当前页
 * @param onHome 回首页
 * @param onTileClick 点一个标签
 * @param onAddTile 点 `+`（加标签）
 * @param onRemoveTile 删一个用户标签
 */
@Composable
fun BrowserChrome(
    snapshot: BrowserSnapshot,
    onAddressChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onHome: () -> Unit,
    onTileClick: (BrowserTile) -> Unit,
    onAddTile: () -> Unit,
    onRemoveTile: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().background(TabletColors.surface)) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChromeIconButton(label = "←", enabled = snapshot.canGoBack, onClick = onBack)
            ChromeIconButton(label = "→", enabled = snapshot.canGoForward, onClick = onForward)
            ChromeIconButton(label = "⟳", enabled = snapshot.mode != com.spacetraveler.browser.BrowserMode.HOME, onClick = onReload)
            ChromeIconButton(label = "⌂", enabled = true, onClick = onHome)

            // 地址栏：`SearchField` 的 `onSearch` 只在键盘搜索键上触发，所以另配一个"前往"
            // 按钮 —— 空间键盘上按下搜索键不一定好找，按钮是兜底且可截图核对。
            Box(modifier = Modifier.weight(1f)) {
                SearchField(
                    value = snapshot.addressText,
                    onValueChange = onAddressChange,
                    onSearch = onSearch,
                    placeholder = { Text(text = "搜索或输入网址", color = TabletColors.textTertiary, fontSize = 16.sp) },
                )
            }
            ChromeIconButton(
                label = "前往",
                enabled = snapshot.addressText.isNotBlank(),
                emphasis = true,
                onClick = { onSearch(snapshot.addressText) },
            )
        }

        // 加载进度：只占 2 dp，出现与消失不影响布局（避免"加载时整页跳一下"）。
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(2.dp)
                    .background(TabletColors.surfacePressed),
        ) {
            if (snapshot.isLoading) {
                Box(
                    modifier =
                        Modifier.fillMaxWidth(snapshot.progress / 100f)
                            .height(2.dp)
                            .background(TabletColors.accent),
                )
            }
        }

        // 标签行：横向排布，可横向滚动的场景当前只有"加"按钮，所以先不引入横向滚动容器
        // （项目里没有 `LazyRow` 的现成用法，标签数靠左侧固定位 + 少量常用站就够）。
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            snapshot.tiles.forEach { tile ->
                val fixed = tile.target is BrowserTileTarget.Streaming
                val selected = fixed && snapshot.mode == com.spacetraveler.browser.BrowserMode.HUB
                BrowserTabChip(
                    label = tile.label,
                    fixed = fixed,
                    selected = selected,
                    onClick = { onTileClick(tile) },
                    onRemove = if (fixed) null else ({ onRemoveTile(tile.id) }),
                )
            }
            ChromeIconButton(label = "＋", enabled = true, onClick = onAddTile)
        }
    }
}

/**
 * 一个标签。
 *
 * @param fixed 固定位（「流媒体播放」）：强调色底、没有删除入口
 * @param onRemove 删除入口；`null` = 不给删（固定位）
 */
@Composable
private fun BrowserTabChip(
    label: String,
    fixed: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    val background =
        when {
            fixed -> TabletColors.accent
            selected -> TabletColors.surfacePressed
            else -> TabletColors.surfaceElevated
        }
    Row(
        modifier =
            Modifier.height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(background)
                .clickable { onClick() }
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            color = TabletColors.textPrimary,
            fontSize = 15.sp,
            fontWeight = if (fixed) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (onRemove != null) {
            // 删除入口用一个小叉：点标签本身是"打开"，点叉才是"删掉"。
            Text(
                text = "×",
                color = TabletColors.textSecondary,
                fontSize = 15.sp,
                modifier = Modifier.clickable { onRemove() },
            )
        }
    }
}

/** 一小格工具按钮（后退 / 前进 / 刷新 / 主页 / 前往 / 加）。 */
@Composable
private fun ChromeIconButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    emphasis: Boolean = false,
) {
    val background =
        when {
            !enabled -> TabletColors.surface
            emphasis -> TabletColors.accent
            else -> TabletColors.surfaceElevated
        }
    Box(
        modifier =
            Modifier.height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(background)
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * 网页视频的**浮层按钮条**：检测到可接管的视频时贴在页面右下角。
 *
 * ## 为什么放在窗口里而不是网页里
 *
 * 用户要的是"自动加载 3D / 180° / 全景按钮"。网页内部的浮层由内置扩展注入
 * （`assets/browser/extension/content.js`），但网页的浮层有天然缺陷：
 * 会被站点 CSS 覆盖、被 iframe 隔离、被全屏播放器顶掉。所以**同一组按钮**在窗口这一层
 * 也画一份，用引擎上报的视频列表驱动 —— 两条来源任一可用就能点。
 *
 * ## 按钮只给能接管的
 *
 * `WebVideoOffer.canTakeOver` 为 false（`blob:` / `data:` / 无地址）的视频不给按钮，
 * 而是显示一行**原因**：点了没反应是最难排查的形态（见 KB §8.2）。
 *
 * @param snapshot 当前快照（取 `takeableOffers` / `blockedOffer`）
 * @param onPlay 用户点了某个投影
 */
@Composable
fun BrowserVideoOverlay(
    snapshot: BrowserSnapshot,
    onPlay: (com.spacetraveler.browser.WebVideoOffer, com.spacetraveler.media.MediaProjection) -> Unit,
) {
    val offers = snapshot.takeableOffers
    val blocked = snapshot.blockedOffer
    if (offers.isEmpty() && blocked == null) return

    // 贴到视频的左上角（扩展给了 rect 时），否则退到窗口底部居中。
    // 用比例坐标是因为两侧像素口径不同（见 `WebVideoFrame` 的说明）。
    val frame = offers.firstOrNull()?.frame?.takeIf { it.isUsable }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val anchor: Modifier =
            if (frame != null) {
                Modifier.offset(
                    x = maxWidth * frame.left.coerceIn(0f, 1f),
                    y = maxHeight * frame.top.coerceIn(0f, 1f),
                )
            } else {
                Modifier.align(Alignment.BottomCenter)
            }
        Column(
            modifier =
                anchor.padding(8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TabletColors.wallpaperTop.copy(alpha = 0.92f))
                    .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (offers.isNotEmpty()) "检测到网页视频：用什么方式看？" else "检测到的视频无法交给空间播放器",
                color = TabletColors.textSecondary,
                fontSize = 14.sp,
            )
            offers.take(1).forEach { offer ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "3D" to com.spacetraveler.media.MediaProjection.FLAT_SBS,
                        "180° 3D" to com.spacetraveler.media.MediaProjection.PANORAMA_180_SBS,
                        "全景" to com.spacetraveler.media.MediaProjection.PANORAMA_360,
                    ).forEach { (label, projection) ->
                        OverlayButton(label = label) { onPlay(offer, projection) }
                    }
                }
                Text(
                    text = "源：${offer.displayName}",
                    color = TabletColors.textTertiary,
                    fontSize = 13.sp,
                )
            }
            if (offers.isEmpty() && blocked != null) {
                Text(
                    text = blocked.blockReason ?: "无法接管",
                    color = TabletColors.warning,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

/** 浮层里的一格按钮。 */
@Composable
private fun OverlayButton(label: String, onClick: () -> Unit) {
    Box(
        modifier =
            Modifier.height(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(TabletColors.accent)
                .clickable { onClick() }
                .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = TabletColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** 一行提示（加载失败 / 引擎不可用 / 不能接管的原因），贴在页面左上角。 */
@Composable
fun BrowserNoticeBar(notice: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            modifier =
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(TabletColors.wallpaperTop.copy(alpha = 0.9f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.width(4.dp).height(16.dp).background(TabletColors.warning))
            Text(text = notice, color = TabletColors.textPrimary, fontSize = 14.sp)
        }
    }
}
