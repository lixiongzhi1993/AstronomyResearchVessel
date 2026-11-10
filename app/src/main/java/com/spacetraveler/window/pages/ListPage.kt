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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.editing.attachmentLabel
import com.spacetraveler.window.editing.label
import com.spacetraveler.window.editing.shapeSummary
import com.spacetraveler.window.model.PortholeRecord

/**
 * 全部舷窗页：点一行就选中它继续编辑（真实窗只能复制）。
 *
 * @param state 编辑器状态
 * @param onNavigate 选中后回概览
 * @param onBack 返回概览
 */
@Composable
internal fun PortholeListPage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onBack: () -> Unit,
) {
    PortholeScaffold(
        title = PortholePage.LIST.title,
        backLabel = "舷窗",
        onBack = onBack,
        trailing = "${state.records.size} 扇",
    ) {
        if (state.records.isEmpty()) {
            EmptyStateCard(
                title = "还没有舷窗",
                hint = "去「形状与尺寸」新建一扇",
            )
        } else {
            // 不再套一层 verticalScroll：外层 PortholeScaffold 的内容区已经可滚，
            // 嵌套两层滚动在 Compose 里会拿到无穷高度约束并直接抛异常。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.records.sortedBy { it.id }.forEach { record ->
                    RecordRow(
                        record = record,
                        isCurrent = record.id == state.editingId,
                        onClick = {
                            state.focusRecord(record.id)
                            onNavigate(PortholePage.OVERVIEW)
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        TabletFooterNote(
            text = state.notice ?: "点一扇虚拟窗可以继续编辑它；真实窗只能复制",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 一行舷窗记录：编号、形状摘要、状态、吸附情况。
 *
 * @param record 这一行的舷窗
 * @param isCurrent 是否是当前编辑中的那扇（高亮）
 * @param onClick 点这一行（选中并继续编辑）
 */
@Composable
private fun RecordRow(record: PortholeRecord, isCurrent: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(48.dp)
                .clip(shape)
                .background(if (isCurrent) TabletColors.surfaceElevated else TabletColors.surface)
                .border(
                    width = 1.dp,
                    color = if (isCurrent) TabletColors.accent else TabletColors.cardStroke,
                    shape = shape,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(record.state.uiColor()),
        )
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
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = record.state.label(),
            fontSize = TabletMetrics.caption,
            color = record.state.uiColor(),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = "›", fontSize = TabletMetrics.navChevron, color = TabletColors.textTertiary)
    }
}
