package com.spacetraveler.browser.adapter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.BrowserTileTarget
import com.spacetraveler.design.TabletColors

/**
 * 浏览器**首页**：一行大字 + 搜索框 + 标签栏 + 快捷卡片网格。
 *
 * ## 布局照用户给的参考图
 *
 * ```
 *                    浏览器
 *        [ 搜索或输入网址                        ]
 *  ────────────────────────────────────────────
 *  流媒体播放 | 站点A | 站点B
 *  ┌────────┐ ┌────────┐ ┌────────┐
 *  │  流媒体  │ │  站点A  │ │  站点B  │
 *  └────────┘ └────────┘ └────────┘
 * ```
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
                .background(TabletColors.wallpaperTop)
                .padding(horizontal = 40.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = "多媒体浏览器",
            color = TabletColors.textPrimary,
            fontSize = 34.sp,
            fontWeight = FontWeight.SemiBold,
        )
        SearchField(
            value = draft,
            onValueChange = { draft = it },
            onSearch = { onSearch(it) },
            placeholder = { Text(text = "搜索或输入网址", color = TabletColors.textTertiary, fontSize = 17.sp) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            snapshot.tiles.forEach { tile ->
                val fixed = tile.target is BrowserTileTarget.Streaming
                Row(
                    modifier =
                        Modifier.height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (fixed) TabletColors.accent else TabletColors.surfaceElevated)
                            .clickable { onTileClick(tile) }
                            .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = tile.label,
                        color = TabletColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = if (fixed) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (!fixed) {
                        Text(
                            text = "×",
                            color = TabletColors.textSecondary,
                            fontSize = 15.sp,
                            modifier = Modifier.clickable { onRemoveTile(tile.id) },
                        )
                    }
                }
            }
        }

        Text(text = "快捷入口", color = TabletColors.textSecondary, fontSize = 15.sp)

        // 三列网格。用固定列宽的 `Row` 组合而不是 `LazyVerticalGrid`：卡片数量是个位数，
        // 而项目里没有现成的网格容器，自绘三列能少一处平台依赖。
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            cards.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { card ->
                        QuickCard(
                            title = card.tile.label,
                            subtitle = card.subtitle,
                            monogram = card.tile.monogram(),
                            accent = card.tile.target is BrowserTileTarget.Streaming,
                            onClick = { onTileClick(card.tile) },
                        )
                    }
                    // 不足三个时补空位，避免最后一行卡片被拉宽（保持固定卡宽）。
                    repeat(3 - row.size) { Spacer(modifier = Modifier.width(CARD_WIDTH_DP.dp)) }
                }
            }
        }
    }
}

/** 一张快捷卡片（固定宽度，三列排布）。 */
@Composable
private fun QuickCard(
    title: String,
    subtitle: String,
    monogram: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier.width(CARD_WIDTH_DP.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(TabletColors.surface)
                .clickable { onClick() }
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier.size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (accent) TabletColors.accent else TabletColors.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = monogram,
                color = TabletColors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(text = title, color = TabletColors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Text(
            text = subtitle,
            color = TabletColors.textTertiary,
            fontSize = 13.sp,
            // 网址可能很长：只留一行，避免把卡片撑高到与其他卡片不齐。
            maxLines = 1,
        )
    }
}

/** 卡片宽度：880 dp 的默认窗口宽减去内边距后刚好放三张。 */
private const val CARD_WIDTH_DP = 236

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
            color = TabletColors.hairline,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = size.height,
        )
    }
}
