package com.spacetraveler.browser.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserMode
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.BrowserTileTarget
import com.spacetraveler.browser.WebVideoOffer
import com.spacetraveler.media.MediaProjection

/**
 * 浏览器窗口顶部的**导航条 + 标签行**（2026-12-07 浅色重构）。
 *
 * ## 布局照用户给的参考图
 *
 * ```
 * [←][→][⟳][⌂]  [ 搜索框 / 地址栏                          ] [前往]
 * ══════════════════════════════════════════════════════════════   ← 加载进度（2 dp）
 * [● 流媒体播放] [站点A] [站点B] [＋]
 * ```
 *
 * ## 三层亮度递进（不靠描边 / 不靠投影）
 *
 * | 层 | 底色 | 为什么 |
 * | --- | --- | --- |
 * | 工具栏 | 白 `SURFACE` | 与纸底拉开一档，导航控件是"窗口的边框" |
 * | 标签行 | 纸底 `PAPER` | 标签是"窗口内的内容"，与内容区同一层 |
 * | 内容区 | 纸底 `PAPER` | 参考图里内容与标签本来就是一片 |
 *
 * 空间屏上的投影在真实房间光环境里会糊成一坨灰，所以这里**不用阴影**：
 * 参考图本身就是平面化的干净设计。
 *
 * ## 标签的选中语义（一处只有一个"当前"）
 *
 * - **选中**：强调色实底 + 白字。整个标签行最多一个。
 * - **固定位**（「流媒体播放」）：加一个 `●` 前缀并加粗 —— 它删不掉、永远第一，
 *   用"形态"区分而不是"颜色"区分，否则会和"选中"抢同一个视觉信号。
 * - **可删**：右侧 `×` 只作用于删除，点标签本身才是打开（两个动作不重叠）。
 *
 * @param snapshot 当前浏览器快照
 * @param onAddressChange 地址栏输入（只改文本）
 * @param onSearch 地址栏提交（回车 / 键盘搜索键 / 「前往」）
 * @param onBack 后退
 * @param onForward 前进
 * @param onReload 刷新当前页
 * @param onHome 回首页
 * @param onTileClick 点一个标签
 * @param onAddTile 点 `+`（加标签）
 * @param onRemoveTile 删一个用户标签
 * @param onToggleFullscreen 进入影院模式（收起整条导航与标签行，只留网页）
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
    onToggleFullscreen: () -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxWidth().background(BrowserTheme.surface)) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(BrowserTheme.toolbarHeight)
                    .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChromeIconButton(label = "←", enabled = snapshot.canGoBack, onClick = onBack)
            ChromeIconButton(label = "→", enabled = snapshot.canGoForward, onClick = onForward)
            ChromeIconButton(
                label = "⟳",
                enabled = snapshot.mode != BrowserMode.HOME,
                onClick = onReload,
            )
            ChromeIconButton(label = "⌂", enabled = true, onClick = onHome)

            // 地址栏：`SearchField` 的 `onSearch` 只在键盘搜索键上触发，所以另配一个"前往"
            // 按钮 —— 空间键盘上按下搜索键不一定好找，按钮是兜底且可截图核对。
            Box(modifier = Modifier.weight(1f)) {
                SearchField(
                    value = snapshot.addressText,
                    onValueChange = onAddressChange,
                    onSearch = onSearch,
                    placeholder = {
                        Text(
                            text = "搜索或输入网址",
                            color = BrowserTheme.inkTertiary,
                            fontSize = BrowserTheme.body,
                        )
                    },
                )
            }
            ChromeIconButton(
                label = "前往",
                enabled = snapshot.addressText.isNotBlank(),
                emphasis = true,
                onClick = { onSearch(snapshot.addressText) },
            )
            // 影院模式：收起导航与标签行，网页占满整块窗口（再点右上角小块回来）
            ChromeIconButton(label = "⛶", enabled = true, onClick = onToggleFullscreen)
        }

        // 加载进度：只占 2 dp，出现与消失不影响布局（避免"加载时整页跳一下"）。
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(BrowserTheme.progressHeight)
                    .background(BrowserTheme.divider),
        ) {
            if (snapshot.isLoading) {
                Box(
                    modifier =
                        Modifier.fillMaxWidth(snapshot.progress / 100f)
                            .height(BrowserTheme.progressHeight)
                            .background(BrowserTheme.accent),
                )
            }
        }

        // 标签行：横向排布，可横向滚动的场景当前只有"加"按钮，所以先不引入横向滚动容器
        // （项目里没有 `LazyRow` 的现成用法，标签数靠左侧固定位 + 少量常用站就够）。
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(BrowserTheme.tabStripHeight)
                    .background(BrowserTheme.paper)
                    .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            snapshot.tiles.forEach { tile ->
                val fixed = tile.target is BrowserTileTarget.Streaming
                // 选中 = "这一页正在看它"：流媒体固定位在 HUB 模式选中，
                // 网页标签在 WEB 模式且地址匹配时选中（其余情况都不是当前页）。
                val selected =
                    when {
                        fixed -> snapshot.mode == BrowserMode.HUB
                        snapshot.mode == BrowserMode.WEB ->
                            (tile.target as? BrowserTileTarget.Web)?.url == snapshot.currentUrl
                        else -> false
                    }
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
 * @param fixed 固定位（「流媒体播放」）：加 `●` 前缀并加粗，没有删除入口
 * @param selected 当前正在看的页（强调色实底 + 白字）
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
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background =
        when {
            selected -> if (pressed) BrowserTheme.ink else BrowserTheme.accent
            pressed -> BrowserTheme.divider
            else -> BrowserTheme.sunken
        }
    val textColor = if (selected) BrowserTheme.onAccent else BrowserTheme.ink
    Row(
        modifier =
            Modifier.height(BrowserTheme.controlHeight)
                .clip(RoundedCornerShape(BrowserTheme.chipCorner))
                .background(background)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .padding(start = 14.dp, end = if (onRemove == null) 14.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (fixed) "● $label" else label,
            color = textColor,
            fontSize = BrowserTheme.buttonLabel,
            fontWeight = if (fixed || selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (onRemove != null) {
            // 删除入口用一个小叉：点标签本身是"打开"，点叉才是"删掉"。
            // 命中区单独放大到 32 dp（字只有 12 sp，直接点字在空间屏上手抖会点空）。
            Box(
                modifier =
                    Modifier.height(BrowserTheme.controlHeight)
                        .width(32.dp)
                        .clickable { onRemove() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "×",
                    color = if (selected) BrowserTheme.onAccent else BrowserTheme.inkTertiary,
                    fontSize = BrowserTheme.caption,
                )
            }
        }
    }
}

/**
 * 一小格工具按钮（后退 / 前进 / 刷新 / 主页 / 前往 / 加）。
 *
 * ## 三态
 *
 * | 态 | 表现 | 依据 |
 * | --- | --- | --- |
 * | 禁用 | 三级文字，不可点 | 点了没反应是最难排查的形态 |
 * | 常态 | 下沉底 + 墨色字 | — |
 * | 按下 | 底色加深一档（`sunken` → `divider`） | 空间屏没有指针悬停，按下是唯一可靠的反馈 |
 *
 * 按下态用 `MutableInteractionSource` 而不是自维护定时器：点击的抬起时机归平台，
 * 自己计时在松开慢一点时会卡在按下态。
 *
 * @param emphasis 主操作（「前往」）：强调色实底 + 白字
 */
@Composable
private fun ChromeIconButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    emphasis: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background =
        when {
            !enabled -> Color.Transparent
            emphasis -> if (pressed) BrowserTheme.ink else BrowserTheme.accent
            pressed -> BrowserTheme.divider
            else -> BrowserTheme.sunken
        }
    Box(
        modifier =
            Modifier.height(BrowserTheme.controlHeight)
                .clip(RoundedCornerShape(BrowserTheme.controlCorner))
                .background(background)
                .clickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color =
                when {
                    !enabled -> BrowserTheme.inkTertiary.copy(alpha = 0.45f)
                    emphasis -> BrowserTheme.onAccent
                    else -> BrowserTheme.ink
                },
            fontSize = BrowserTheme.buttonLabel,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * 网页视频的**浮层按钮条**：检测到可接管的视频时贴在页面左下角。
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
 * 白底 + 分隔线（不用半透明黑）：网页底色是任意色，半透明卡片在某些站点上会读不出字。
 *
 * @param snapshot 当前快照（取 `takeableOffers` / `blockedOffer`）
 * @param onPlay 用户点了某个投影
 */
@Composable
fun BrowserVideoOverlay(
    snapshot: BrowserSnapshot,
    onPlay: (WebVideoOffer, MediaProjection) -> Unit,
) {
    val offers = snapshot.takeableOffers
    val blocked = snapshot.blockedOffer
    if (offers.isEmpty() && blocked == null) return

    // 贴到视频的左上角（扩展给了 rect 时），否则退到窗口左下角。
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
                Modifier.align(Alignment.BottomStart)
            }
        Column(
            modifier =
                anchor.padding(12.dp)
                    .clip(RoundedCornerShape(BrowserTheme.cardCorner))
                    .background(BrowserTheme.surface)
                    .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (offers.isNotEmpty()) "检测到网页视频：用什么方式看？" else "检测到的视频无法交给空间播放器",
                color = BrowserTheme.inkSecondary,
                fontSize = BrowserTheme.caption,
            )
            offers.take(1).forEach { offer ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "3D" to MediaProjection.FLAT_SBS,
                        "180° 3D" to MediaProjection.PANORAMA_180_SBS,
                        "全景" to MediaProjection.PANORAMA_360,
                    ).forEach { (label, projection) ->
                        OverlayButton(label = label) { onPlay(offer, projection) }
                    }
                }
                Text(
                    text = "源：${offer.displayName}",
                    color = BrowserTheme.inkTertiary,
                    fontSize = BrowserTheme.caption,
                )
            }
            if (offers.isEmpty() && blocked != null) {
                Text(
                    text = blocked.blockReason ?: "无法接管",
                    color = BrowserTheme.warning,
                    fontSize = BrowserTheme.caption,
                )
            }
        }
    }
}

/** 浮层里的一格按钮（强调色实底：这是浮层里唯一的动作）。 */
@Composable
private fun OverlayButton(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier =
            Modifier.height(BrowserTheme.controlHeight)
                .clip(RoundedCornerShape(BrowserTheme.controlCorner))
                .background(if (pressed) BrowserTheme.ink else BrowserTheme.accent)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = BrowserTheme.onAccent,
            fontSize = BrowserTheme.buttonLabel,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * 影院模式下的**唤回小块**：贴在窗口右上角，点它把导航条与标签行找回来。
 *
 * 调研口径：控制条收起时必须留一个可见入口，不能靠"发现隐藏区域"
 * （visionOS hover 设计 + 本项目 `interactive-affordance.mdc` §六）。
 */
@Composable
fun BrowserChromeSummonChip(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(10.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        Box(
            modifier =
                Modifier.height(BrowserTheme.controlHeight)
                    .clip(RoundedCornerShape(BrowserTheme.controlCorner))
                    .background(if (pressed) BrowserTheme.divider else BrowserTheme.surface)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                    )
                    .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "☰ 导航",
                color = BrowserTheme.ink,
                fontSize = BrowserTheme.buttonLabel,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** 一行提示（加载失败 / 引擎不可用 / 不能接管的原因），贴在页面左上角。 */
@Composable
fun BrowserNoticeBar(notice: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            modifier =
                Modifier.clip(RoundedCornerShape(BrowserTheme.controlCorner))
                    .background(BrowserTheme.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier.width(4.dp)
                        .height(16.dp)
                        .background(BrowserTheme.warning),
            )
            Text(
                text = notice,
                color = BrowserTheme.ink,
                fontSize = BrowserTheme.caption,
            )
        }
    }
}
