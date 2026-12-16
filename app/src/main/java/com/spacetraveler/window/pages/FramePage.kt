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
import com.spacetraveler.window.model.FrameProfile
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.editing.formatCentimeters
import com.spacetraveler.window.editing.label
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness

/**
 * 边框样式页：粗细三档 × 颜色四选。
 *
 * 粗细与颜色是两个**独立**维度（3 × 4，不是 12 个组合），所以分成两排控件。
 *
 * @param state 编辑器状态
 * @param onBack 返回概览
 */
@Composable
internal fun PortholeFramePage(
    state: PortholeEditorState,
    onBack: () -> Unit,
) {
    PortholeScaffold(
        title = PortholePage.FRAME.title,
        backLabel = "舷窗",
        onBack = onBack,
        trailing = state.currentStateLabel,
    ) {
        PreviewPanel(state, heightDp = 112)
        Spacer(modifier = Modifier.height(12.dp))

        Text(text = "边框截面", fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        FrameProfile.entries.chunked(2).forEach { profiles ->
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                profiles.forEach { profile ->
                    val selected = state.currentStyle.profile == profile
                    TabletButton(label = profile.label, modifier = Modifier.weight(1f),
                        style = if (selected) TabletButtonStyle.PROMINENT else TabletButtonStyle.SECONDARY,
                        onClick = { state.setProfile(profile) })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(text = "粗细", fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FrameThickness.entries.forEach { thickness ->
                ThicknessTile(
                    thickness = thickness,
                    selected = state.currentStyle.thickness == thickness,
                    frameColor = state.currentStyle.color.uiColor(),
                    onClick = { state.setThickness(thickness) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(text = "材质与饰面", fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        Spacer(modifier = Modifier.height(6.dp))
        FrameColor.entries.chunked(5).forEach { finishes ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            finishes.forEach { color ->
                ColorSwatchTile(
                    color = color,
                    selected = state.currentStyle.color == color,
                    onClick = { state.setColor(color) },
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        }
        TabletFooterNote(
            text =
                state.notice
                    ?: "改的是当前这扇窗；没有选中窗时，改的是新建时用的默认样式",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 一档粗细的样例：一条粗细等于该档边框的横条。
 *
 * 长度固定、**只让高度变**，这样三档并排就能直接比出差别，
 * 不用去读 "4 / 7 / 11 cm"（数字在这里只是附注）。
 *
 * @param thickness 这一档的粗细
 * @param selected 是否当前选中
 * @param frameColor 当前边框颜色（样例条跟着变色）
 * @param onClick 选中这一档
 * @param modifier 由调用方给权重
 */
@Composable
private fun ThicknessTile(
    thickness: FrameThickness,
    selected: Boolean,
    frameColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val barHeight = (thickness.bandWidthM * 260f).dp
    Column(
        modifier =
            modifier
                .height(60.dp)
                .clip(shape)
                .background(if (selected) TabletColors.surfaceElevated else TabletColors.surface)
                .border(
                    width = 1.dp,
                    color = if (selected) TabletColors.accent else TabletColors.cardStroke,
                    shape = shape,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(barHeight)
                    .clip(RoundedCornerShape(3.dp))
                    .background(frameColor),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = formatCentimeters(thickness.bandWidthM),
            fontSize = TabletMetrics.caption,
            color = if (selected) TabletColors.accent else TabletColors.textSecondary,
        )
    }
}

/**
 * 一枚颜色色块：选中的那枚加一圈白环 + 勾。
 *
 * @param color 这一枚的颜色（模型枚举）
 * @param selected 是否当前选中
 * @param onClick 选中这一枚
 */
@Composable
private fun ColorSwatchTile(color: FrameColor, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier =
                Modifier.size(42.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(color.uiColor())
                    .border(
                        width = if (selected) 3.dp else 1.dp,
                        color = if (selected) TabletColors.textPrimary else TabletColors.cardStroke,
                        shape = RoundedCornerShape(21.dp),
                    )
                    .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Text(
                    text = "✓",
                    fontSize = TabletMetrics.titlePage,
                    fontWeight = FontWeight(700),
                    color = color.contrastTextColor(),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = color.label(),
            fontSize = TabletMetrics.caption,
            color = if (selected) TabletColors.textPrimary else TabletColors.textSecondary,
        )
    }
}
