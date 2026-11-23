package com.spacetraveler.tablet.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletGroup
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.starmap.StarMapNavRow
import com.spacetraveler.starmap.StarMapNavSectionState
import com.spacetraveler.tablet.ui.LocalReadoutTexts
import com.spacetraveler.tablet.ui.tabletString

/**
 * 平板「导航」页的星图搜索区（缺口 #20）。
 *
 * ## 为什么是面板内数字键盘，而不是系统的输入框
 *
 * Stage 里挂的是 3D 四边形上的 Compose 面板，Android 的软键盘（IME）不会为它弹出
 * （KB C13：输入事件到得了根、到不了内层控件那类平台限制的反面 —— 这里根本没有 IME 入口）。
 * 所以 PGC 只能靠屏幕上的 0–9 / 退格 / 清空输入，**不依赖外部键盘**。
 *
 * ## 三块为什么长一样
 *
 * 搜索结果、书签、最近访问都渲染成同一种行（[StarMapNavRow]）：
 * 同一个目标在三处必须显示同一个名字、同一个距离，否则玩家会以为收藏的和搜到的是两个东西。
 * `☆` 是唯一的附加动作：收藏 / 取消收藏；行本身点下去 = 定位并锁定。
 *
 * @param panel 组合根发布的只读快照（输入 / 命中 / 书签 / 历史 / 反馈）
 * @param onDigit 按下一个数字键（`"0"`–`"9"`）
 * @param onBackspace 退格
 * @param onClearQuery 清空查询
 * @param onLock 点一行：按 id 定位并锁定
 * @param onToggleBookmark 点 `☆` / `★`：收藏 / 取消收藏
 * @param onClearHistory 清空最近访问
 */
@Composable
fun StarMapNavSection(
    panel: StarMapNavSectionState,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearQuery: () -> Unit,
    onLock: (String) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    val bookmarkedIds = panel.bookmarks.mapTo(HashSet()) { it.id }

    SectionTitle(tabletString(R.string.starmap_section))
    Spacer(modifier = Modifier.height(4.dp))
    TabletGroup {
        Column(modifier = Modifier.fillMaxWidth().padding(TabletMetrics.cardPadding)) {
            Text(
                text = queryLine(panel),
                fontSize = TabletMetrics.rowTitle,
                color = if (panel.query.isEmpty()) TabletColors.textSecondary else TabletColors.textPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            DigitKeypad(onDigit = onDigit, onBackspace = onBackspace, onClear = onClearQuery, clearEnabled = panel.hasQuery)
            panel.notice?.let { notice ->
                Spacer(modifier = Modifier.height(6.dp))
                // 反馈用警告色：按钮点下去到底有没有生效，平板没有 toast 只能靠这一行
                Text(text = notice, fontSize = TabletMetrics.caption, color = TabletColors.warning)
            }
        }
        panel.hits.forEachIndexed { index, row ->
            if (index == 0) TabletHairline()
            StarMapRow(
                row = row,
                bookmarked = row.id in bookmarkedIds,
                onLock = onLock,
                onToggleBookmark = onToggleBookmark,
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    TabletFooterNote(tabletString(R.string.starmap_note))

    Spacer(modifier = Modifier.height(10.dp))
    SectionTitle(
        if (panel.bookmarks.isEmpty()) {
            tabletString(R.string.starmap_bookmarks)
        } else {
            tabletString(R.string.starmap_bookmarks_count, panel.bookmarks.size)
        },
    )
    Spacer(modifier = Modifier.height(4.dp))
    TabletGroup {
        if (panel.bookmarks.isEmpty()) {
            EmptyLine(tabletString(R.string.starmap_no_bookmarks))
        } else {
            panel.bookmarks.forEachIndexed { index, row ->
                if (index > 0) TabletHairline()
                StarMapRow(
                    row = row,
                    bookmarked = true,
                    onLock = onLock,
                    onToggleBookmark = onToggleBookmark,
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(
            if (panel.history.isEmpty()) {
                tabletString(R.string.starmap_history)
            } else {
                tabletString(R.string.starmap_history_count, panel.history.size)
            },
        )
        Spacer(modifier = Modifier.weight(1f))
        if (panel.history.isNotEmpty()) {
            TabletButton(
                label = tabletString(R.string.starmap_clear),
                style = TabletButtonStyle.SECONDARY,
                onClick = onClearHistory,
            )
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
    TabletGroup {
        if (panel.history.isEmpty()) {
            EmptyLine(tabletString(R.string.starmap_no_history))
        } else {
            panel.history.forEachIndexed { index, row ->
                if (index > 0) TabletHairline()
                StarMapRow(
                    row = row,
                    bookmarked = row.id in bookmarkedIds,
                    onLock = onLock,
                    onToggleBookmark = onToggleBookmark,
                )
            }
        }
    }
}

/**
 * 查询输入那一行的文案。
 *
 * 星表状态必须**分开说**："载入中"与"载入失败"对玩家意味着完全不同的下一步
 * （等 vs 重装），合成一句"不可用"会让人一直等。
 *
 * 2026-11-23（P3-C8b）：五句话全部走 `values/` + `values-en/` 资源，
 * 切到 English 后这一行不再残留中文。
 */
@Composable
private fun queryLine(panel: StarMapNavSectionState): String =
    when {
        panel.catalogUnavailable -> tabletString(R.string.starmap_status_unavailable)
        !panel.catalogReady -> tabletString(R.string.starmap_status_loading)
        panel.query.isEmpty() -> tabletString(R.string.starmap_status_hint)
        panel.hits.isEmpty() -> tabletString(R.string.starmap_status_no_hits, panel.query)
        else -> tabletString(R.string.starmap_status_hits, panel.query, panel.hits.size)
    }

/**
 * 0–9 数字键盘（3×3 + 底排「⌫ / 0 / 清空」）。
 *
 * 三列等宽：数字键的宽度一致，玩家盲按（戴着 VR 看不清键盘）时不会按到隔壁。
 */
@Composable
private fun DigitKeypad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    clearEnabled: Boolean,
) {
    KeypadRow(listOf("1", "2", "3"), onDigit)
    Spacer(modifier = Modifier.height(6.dp))
    KeypadRow(listOf("4", "5", "6"), onDigit)
    Spacer(modifier = Modifier.height(6.dp))
    KeypadRow(listOf("7", "8", "9"), onDigit)
    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabletButton(
            modifier = Modifier.weight(1f),
            label = "⌫",
            style = TabletButtonStyle.SECONDARY,
            onClick = onBackspace,
        )
        TabletButton(
            modifier = Modifier.weight(1f),
            label = "0",
            style = TabletButtonStyle.SECONDARY,
            onClick = { onDigit("0") },
        )
        TabletButton(
            modifier = Modifier.weight(1f),
            label = tabletString(R.string.starmap_clear),
            style = TabletButtonStyle.SECONDARY,
            enabled = clearEnabled,
            onClick = onClear,
        )
    }
}

/** 一行三个数字键。 */
@Composable
private fun KeypadRow(digits: List<String>, onDigit: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        digits.forEach { digit ->
            TabletButton(
                modifier = Modifier.weight(1f),
                label = digit,
                style = TabletButtonStyle.SECONDARY,
                onClick = { onDigit(digit) },
            )
        }
    }
}

/**
 * 一行星图目标：名字 / 层级 + 距离 · ETA + 收藏键。
 *
 * @param row 已格式化的行
 * @param bookmarked 是否已收藏（决定画 ★ 还是 ☆）
 * @param onLock 点行：按 id 定位并锁定
 * @param onToggleBookmark 点星标：收藏 / 取消收藏
 */
@Composable
private fun StarMapRow(
    row: StarMapNavRow,
    bookmarked: Boolean,
    onLock: (String) -> Unit,
    onToggleBookmark: (String) -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                // 已锁定的行不给点击：锁定状态机也会拒绝同一个目标，绿字就是唯一状态
                .let { base -> if (row.locked) base else base.clickable { onLock(row.id) } }
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.label,
                    fontSize = TabletMetrics.rowTitle,
                    fontWeight = FontWeight(if (row.locked) 600 else 400),
                    color = if (row.locked) TabletColors.success else TabletColors.textPrimary,
                )
                if (row.locked) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tabletString(R.string.starmap_locked),
                        fontSize = TabletMetrics.caption,
                        color = TabletColors.success,
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = row.detailText(LocalReadoutTexts.current),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        // 星标用文字按钮而不是图标：Pad 上没有图标资源，且"★/☆"在系统字体里就有
        TabletButton(
            label = if (bookmarked) "★" else "☆",
            style = TabletButtonStyle.SECONDARY,
            onClick = { onToggleBookmark(row.id) },
        )
    }
}

/** 空列表的一行说明（必须给出"下一步做什么"）。 */
@Composable
private fun EmptyLine(text: String) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
    }
}

/** 分区小标题（与 [NavigationAppScreen] 同一写法：比正文小一档、比说明亮一档）。 */
@Composable
private fun SectionTitle(text: String) {
    Text(text = text, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
}
