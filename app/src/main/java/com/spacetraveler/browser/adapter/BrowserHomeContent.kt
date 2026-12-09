package com.spacetraveler.browser.adapter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.BrowserTileTarget

/**
 * 浏览器**首页**：大标题 + 搜索框 + 快捷卡片网格（2026-12-07 浅色重构）。
 *
 * ## 布局原则（参考图中的"干净单入口"）
 *
 * ```
 *  多媒体浏览器
 *  在一个窗口里看网页、放本机与网络磁盘的视频
 *  [ 搜索或输入网址                                        ]
 *  快捷入口
 *  ┌────────┐ ┌────────┐ ┌────────┐
 *  │  流媒体  │ │  站点A  │ │  站点B  │
 *  └────────┘ └────────┘ └────────┘
 * ```
 *
 * 1. **一个主操作**：搜索框是唯一"大控件"，首页不再重复画标签行 ——
 *    标签行属于窗口 chrome（导航层），首页再画一份会让"同一个东西出现在两个位置"，
 *    用户得先判断"点哪个才是切页"。这是 2026-12-07 删掉标签行的理由。
 * 2. **F 型动线**：标题 / 说明 / 搜索框左对齐，卡片从左往右读。
 * 3. **卡片只做导航**：不放开关、不放调试入口（那些属于平板与调试通道）。
 *
 * ## 首页为什么不是网页
 *
 * 它是浏览器的**壳**：要能"点标签 → 交给原生播放器"，而网页做不到这件事。
 * 做成网页还会让"引擎坏了"和"首页坏了"变成同一个现象。所以首页是原生 Compose，
 * 只有真正打开站点之后才是引擎画的那块面。
 *
 * @param snapshot 当前快照
 * @param onSearch 搜索框提交
 * @param onTileClick 点卡片
 * @param onRemoveTile 删一个用户卡片
 */
@Composable
fun BrowserHomeContent(
    snapshot: BrowserSnapshot,
    onSearch: (String) -> Unit,
    onTileClick: (BrowserTile) -> Unit,
    onRemoveTile: (String) -> Unit,
) {
    // 首页的搜索框与地址栏**共用同一份文本**：在地址栏敲了一半再回首页，内容还在。
    // 反过来也成立（首页输入直接显示在地址栏），用户不必记住"哪个框是哪个"。
    val cards = quickCardsOf(snapshot)
    var draft by remember(snapshot.addressText) { mutableStateOf(snapshot.addressText) }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(BrowserTheme.paper)
                .padding(
                    horizontal = BrowserTheme.contentPaddingH,
                    vertical = BrowserTheme.contentPaddingV,
                ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = "多媒体浏览器",
            color = BrowserTheme.ink,
            fontSize = BrowserTheme.titlePage,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "在一个窗口里看网页，或把本机与网络磁盘的视频交给空间播放器",
            color = BrowserTheme.inkSecondary,
            fontSize = BrowserTheme.body,
        )
        SearchField(
            value = draft,
            onValueChange = { draft = it },
            onSearch = { onSearch(it) },
            placeholder = {
                Text(
                    text = "搜索或输入网址",
                    color = BrowserTheme.inkTertiary,
                    fontSize = BrowserTheme.body,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )

        HairlineDivider()

        Text(
            text = "快捷入口",
            color = BrowserTheme.inkSecondary,
            fontSize = BrowserTheme.titleSection,
            fontWeight = FontWeight.Medium,
        )

        // 三列网格。用固定列宽的 `Row` 组合而不是 `LazyVerticalGrid`：卡片数量是个位数，
        // 而项目里没有现成的网格容器，自绘三列能少一处平台依赖。
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            cards.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { card ->
                        QuickCard(
                            title = card.tile.label,
                            subtitle = card.subtitle,
                            monogram = card.tile.monogram(),
                            fixed = card.tile.target is BrowserTileTarget.Streaming,
                            removable = card.tile.target !is BrowserTileTarget.Streaming,
                            onClick = { onTileClick(card.tile) },
                            onRemove = { onRemoveTile(card.tile.id) },
                        )
                    }
                    // 不足三个时补空位，避免最后一行卡片被拉宽（保持固定卡宽）。
                    repeat(3 - row.size) { Spacer(modifier = Modifier.width(CARD_WIDTH_DP.dp)) }
                }
            }
        }
    }
}

/**
 * 一张快捷卡片（固定宽度，三列排布）。
 *
 * @param fixed 固定位（流媒体播放）：缩略块用强调色，并标「固定」
 * @param removable 是否给删除入口（固定位不给）
 */
@Composable
private fun QuickCard(
    title: String,
    subtitle: String,
    monogram: String,
    fixed: Boolean,
    removable: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Column(
        modifier =
            Modifier.width(CARD_WIDTH_DP.dp)
                .clip(RoundedCornerShape(BrowserTheme.cardCorner))
                // 按下时整张卡下沉一档：空间屏没有指针悬停，按下是唯一可靠的反馈。
                .background(if (pressed) BrowserTheme.sunken else BrowserTheme.surface)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier =
                    Modifier.size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (fixed) BrowserTheme.accent else BrowserTheme.sunken),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = monogram,
                    color = if (fixed) BrowserTheme.onAccent else BrowserTheme.inkSecondary,
                    fontSize = BrowserTheme.body,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(modifier = Modifier.weight(1f))
            if (removable) {
                Text(
                    text = "×",
                    color = BrowserTheme.inkTertiary,
                    fontSize = BrowserTheme.body,
                    modifier = Modifier.clickable { onRemove() },
                )
            } else {
                Text(
                    text = "固定",
                    color = BrowserTheme.inkTertiary,
                    fontSize = BrowserTheme.caption,
                )
            }
        }
        Text(
            text = title,
            color = BrowserTheme.ink,
            fontSize = BrowserTheme.body,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = subtitle,
            color = BrowserTheme.inkTertiary,
            fontSize = BrowserTheme.caption,
            // 网址可能很长：只留一行，避免把卡片撑高到与其他卡片不齐。
            maxLines = 1,
        )
    }
}

/** 卡片宽度：1280 dp 的默认窗口宽减去两侧留白后刚好放三张。 */
private const val CARD_WIDTH_DP = 300

/**
 * 一条**分隔线**（首页 / 流媒体页共用）。
 *
 * 用 `Canvas` 画而不是 `HorizontalDivider`：项目里没有引入这个组件，
 * 而一条 1 px 的线不值得为它加依赖。
 */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            color = BrowserTheme.divider,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = size.height,
        )
    }
}
