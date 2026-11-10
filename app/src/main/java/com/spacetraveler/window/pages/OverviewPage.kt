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

/**
 * 概览页：当前对象卡片 + 五个功能入口。
 *
 * 卡片本身就是"去改形状"的入口（点它进「形状与尺寸」）——
 * 玩家看到最想改的东西，点它就能改，不用先找菜单。
 *
 * @param state 编辑器状态
 * @param onNavigate 切页
 * @param onExitToHome 回主屏（这一页的返回是"退出应用"）
 */
@Composable
internal fun PortholeOverviewPage(
    state: PortholeEditorState,
    onNavigate: (PortholePage) -> Unit,
    onExitToHome: () -> Unit,
) {
    PortholeScaffold(
        title = PortholePage.OVERVIEW.title,
        backLabel = "主屏",
        onBack = onExitToHome,
        trailing = "共 ${state.records.size} 扇",
    ) {
        CurrentObjectCard(state) { onNavigate(PortholePage.SHAPE) }
        Spacer(modifier = Modifier.height(12.dp))

        val record = state.currentRecord
        val shapeValue =
            record?.shapeSummary()
                ?: "${pendingShapeLabel(state.polygonSideCount)} · ${formatCentimeters(state.shapeRadiusM)}"
        val frameValue =
            "${formatCentimeters(state.currentStyle.thickness.bandWidthM)} · ${state.currentStyle.color.label()}"
        val saveValue =
            when (record?.state) {
                PortholeState.EDITING -> "待图形确定"
                PortholeState.CONFIRMED -> "可融合保存"
                PortholeState.REAL -> "已完成"
                null -> "—"
            }

        TabletGroup {
            TabletSettingsRow(
                title = "形状与尺寸",
                value = shapeValue,
                onClick = { onNavigate(PortholePage.SHAPE) },
            )
            TabletHairline()
            TabletSettingsRow(
                title = "边框样式",
                value = frameValue,
                onClick = { onNavigate(PortholePage.FRAME) },
            )
            TabletHairline()
            TabletSettingsRow(
                title = "保存与融合",
                value = saveValue,
                onClick = { onNavigate(PortholePage.SAVE) },
            )
            TabletHairline()
            TabletSettingsRow(
                title = "全部舷窗",
                value = "${state.records.size} 扇",
                onClick = { onNavigate(PortholePage.LIST) },
            )
            TabletHairline()
            TabletSettingsRow(
                title = "复制真实窗",
                value = "${state.realRecords.size} 扇可复制",
                onClick = { onNavigate(PortholePage.COPY) },
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        TabletFooterNote(
            text = state.notice ?: "选形状 → 新建 / 叠加 → 图形确定 → 融合保存",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 当前编辑对象卡片：左轮廓预览、右状态摘要。
 *
 * @param state 编辑器状态
 * @param onClick 点卡片进「形状与尺寸」
 */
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
                    text = record?.let { "#${it.id}" } ?: "未选中",
                    fontSize = TabletMetrics.titlePage,
                    fontWeight = FontWeight(600),
                    color = TabletColors.textPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                TabletStatusBadge(
                    text = record?.state?.label() ?: "未选中",
                    color = record?.state?.uiColor() ?: TabletColors.textTertiary,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    record?.shapeSummary()
                        ?: "预览：${pendingShapeLabel(state.polygonSideCount)} · ${formatCentimeters(state.shapeRadiusM)}",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = record?.attachmentLabel() ?: "点这里改形状，或直接新建一扇",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        Text(text = "›", fontSize = TabletMetrics.navChevron, color = TabletColors.textTertiary)
    }
}
