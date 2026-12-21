package com.spacetraveler.window.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.editing.attachmentLabel
import com.spacetraveler.window.editing.shapeSummary
import com.spacetraveler.window.model.PortholeRecord

/**
 * 复制真实窗页：选一扇真实窗，复制成可编辑的虚拟窗。
 *
 * @param state 编辑器状态
 * @param onNavigate 复制成功后回概览
 * @param onBack 返回概览
 */
@Composable
internal fun PortholeCopyPage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onBack: () -> Unit,
) {
    PortholeScaffold(
        title = PortholePage.COPY.title,
        backLabel = "舷窗",
        onBack = onBack,
        trailing = "${state.realRecords.size} 扇",
    ) {
        Text(
            text = "复制会把真实窗的轮廓转成可编辑的虚拟窗；非凸轮廓会简化成凸包。",
            fontSize = TabletMetrics.caption,
            color = TabletColors.textSecondary,
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (state.realRecords.isEmpty()) {
            EmptyStateCard(
                title = "还没有真实舷窗",
                hint = "先融合保存一次，才有可以复制的真窗",
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.realRecords.forEach { record ->
                    RealRecordRow(
                        record = record,
                        selected = state.selectedRealId == record.id,
                        onClick = { state.selectReal(record.id) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        TabletButton(
            label = "复制选中",
            style = TabletButtonStyle.PROMINENT,
            modifier = Modifier.fillMaxWidth(),
            enabled = state.selectedRealId != null,
            onClick = {
                state.copySelectedReal()
                onNavigate(PortholePage.OVERVIEW)
            },
        )
        Spacer(modifier = Modifier.height(6.dp))
        TabletFooterNote(
            text = state.notice ?: "复制品会与原窗错开 6 cm，方便看出复制成功",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 一行可复制的真实舷窗：左侧单选圆圈，选中时填强调色。
 *
 * @param record 这扇真实舷窗
 * @param selected 是否被选中
 * @param onClick 选中它
 */
@Composable
private fun RealRecordRow(record: PortholeRecord, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(46.dp)
                .clip(shape)
                .background(if (selected) TabletColors.surfaceElevated else TabletColors.surface)
                .border(
                    width = 1.dp,
                    color = if (selected) TabletColors.accent else TabletColors.cardStroke,
                    shape = shape,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.size(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) TabletColors.accent else Color.Transparent)
                    .border(
                        width = 1.5.dp,
                        color = if (selected) TabletColors.accent else TabletColors.textTertiary,
                        shape = RoundedCornerShape(8.dp),
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier =
                        Modifier.size(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(TabletColors.textPrimary),
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "#${record.id}",
            fontSize = TabletMetrics.rowTitle,
            fontWeight = FontWeight(600),
            color = TabletColors.textPrimary,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "${record.shapeSummary()} · ${record.attachmentLabel()}",
            fontSize = TabletMetrics.caption,
            color = TabletColors.textSecondary,
        )
    }
}
