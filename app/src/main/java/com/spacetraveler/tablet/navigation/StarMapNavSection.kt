package com.spacetraveler.tablet.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.spacetraveler.universe.WarpTarget

/** 系统输入法输入 PGC。点行锁定，追加到实际航线与保存星图标记相互独立。 */
@Composable
fun StarMapNavSection(
    panel: StarMapNavSectionState,
    onQueryChange: (String) -> Unit,
    onLock: (String) -> Unit,
    onToggleWaypoint: (String) -> Unit,
    onAppend: ((WarpTarget) -> Unit)?,
    onClearHistory: () -> Unit,
) {
    val order = panel.bookmarks.mapIndexed { index, row -> row.id to index + 1 }.toMap()

    SectionTitle(tabletString(R.string.starmap_section))
    Spacer(modifier = Modifier.height(4.dp))
    TabletGroup {
        Column(modifier = Modifier.fillMaxWidth().padding(TabletMetrics.cardPadding)) {
            androidx.compose.foundation.text.BasicTextField(
                value = panel.query,
                onValueChange = onQueryChange,
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                ),
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = TabletColors.textPrimary, fontSize = TabletMetrics.rowTitle,
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(TabletColors.textPrimary),
                modifier = Modifier.fillMaxWidth().height(48.dp)
                    .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp),
                decorationBox = { inner ->
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.CenterStart) {
                        if (panel.query.isEmpty()) {
                            Text(queryLine(panel), fontSize = TabletMetrics.rowTitle, color = TabletColors.textSecondary)
                        }
                        inner()
                    }
                },
            )
            if (panel.hasQuery) Text(queryLine(panel), fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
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
                waypointNumber = order[row.id],
                onLock = onLock,
                onToggleWaypoint = onToggleWaypoint,
                onAppend = onAppend,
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
                    waypointNumber = index + 1,
                    onLock = onLock,
                    onToggleWaypoint = onToggleWaypoint,
                    onAppend = onAppend,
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
                    waypointNumber = order[row.id],
                    onLock = onLock,
                    onToggleWaypoint = onToggleWaypoint,
                    onAppend = onAppend,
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

@Composable
private fun StarMapRow(
    row: StarMapNavRow,
    waypointNumber: Int?,
    onLock: (String) -> Unit,
    onToggleWaypoint: (String) -> Unit,
    onAppend: ((WarpTarget) -> Unit)?,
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
        TabletButton(
            label = tabletString(R.string.nav_append_stop),
            enabled = onAppend != null,
            style = TabletButtonStyle.SECONDARY,
            onClick = { onAppend?.invoke(row.target) },
        )
        Spacer(modifier = Modifier.width(8.dp))
        TabletButton(
            label = waypointNumber?.let { "× $it" } ?: tabletString(R.string.starmap_add_waypoint),
            style = TabletButtonStyle.SECONDARY,
            onClick = { onToggleWaypoint(row.id) },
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
