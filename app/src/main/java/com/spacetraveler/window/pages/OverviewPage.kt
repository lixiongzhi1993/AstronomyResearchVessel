package com.spacetraveler.window.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletGroup
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletSettingsRow
import com.spacetraveler.design.TabletStatusBadge
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.editing.attachmentLabel
import com.spacetraveler.window.editing.formatCentimeters
import com.spacetraveler.window.editing.label
import com.spacetraveler.window.editing.shapeSummary
import com.spacetraveler.window.model.PortholeState

import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Composable
internal fun PortholeOverviewPage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onExitToHome: () -> Unit,
) {
    val primary = state.planeLeader
    val count = state.records.count { it.isVirtual && it.host == primary?.host }
    PortholeScaffold("舷窗工坊", "主屏", onExitToHome, "真实窗  ${state.realRecords.size}") {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF173C51), Color(0xFF152235))))
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = primary?.let { "编辑平面    /    主窗 #${it.id}    ·    $count 扇草稿" } ?: "自由创建    /    从第一扇窗开始",
                color = Color(0xFF91E9EA), fontSize = TabletMetrics.caption)
            CurrentObjectCard(state) { onNavigate(PortholePage.SHAPE) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabletButton(label = if (primary == null) "＋ 创建舷窗" else "＋ 添加一扇",
                    modifier = Modifier.weight(1f), onClick = state::startNewWindow)
                TabletButton(label = "编辑完成", style = TabletButtonStyle.PROMINENT,
                    enabled = primary != null || state.currentRecord?.host != null,
                    modifier = Modifier.weight(1f), onClick = state::finish)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(text = state.notice ?: "抓主窗外框移动整组，抓玻璃平移。重叠合并，分开独立。",
            color = TabletColors.textSecondary, fontSize = TabletMetrics.caption)
        Spacer(Modifier.height(8.dp))
        TabletButton(label = "＋ 标点多边形", modifier = Modifier.fillMaxWidth(),
            onClick = { onNavigate(PortholePage.POINTS) })
        Spacer(Modifier.height(8.dp))
        UndoRedoRow(state.canUndo, state.canRedo, state::undo, state::redo)
        listOf(PortholePage.SHAPE to PortholePage.FRAME, PortholePage.LIST to PortholePage.COPY).forEach { pair ->
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (page in listOf(pair.first, pair.second)) {
                    TabletButton(label = page.title, modifier = Modifier.weight(1f), onClick = { onNavigate(page) })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(text = "窗心距墙 1 m 内显示蓝格。靠近至 20 cm 内、夹角小于 20°，变绿后松手。",
            color = TabletColors.textTertiary, fontSize = TabletMetrics.caption)
    }
}

@Composable
private fun CurrentObjectCard(state: PortholeEditorState, onClick: () -> Unit) {
    val record = state.currentRecord
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(92.dp)
                .clip(shape)
                .background(if (pressed) TabletColors.surfacePressed else TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .clickable(interactionSource = interaction, onClick = onClick)
                .padding(TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PortholeSilhouettePreview(
            outline = state.previewOutline,
            bandWidthM = state.currentStyle.thickness.bandWidthM,
            frameColor = state.currentStyle.color.uiColor(),
            modifier = Modifier.size(66.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = record?.let { "#${it.id}" } ?: "新窗预览",
                    fontSize = TabletMetrics.titlePage,
                    fontWeight = FontWeight(600),
                    color = TabletColors.textPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                TabletStatusBadge(
                    text = record?.state?.label() ?: "待创建",
                    color = record?.state?.uiColor() ?: TabletColors.textTertiary,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    record?.shapeSummary()
                        ?: "预览：${pendingShapeLabel(state.polygonSideCount)} · ${formatCentimeters(state.displayedSizeM)}",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = record?.let { state.wallLabelOf(it) } ?: "点这里改形状，或直接新建一扇",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        Text(text = "›", fontSize = TabletMetrics.navChevron, color = TabletColors.textTertiary)
    }
}
