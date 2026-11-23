package com.spacetraveler.window.pages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletFooterNote
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.window.editing.PortholeEditorState
import com.spacetraveler.window.editing.formatCentimeters
import com.spacetraveler.window.model.MAX_SHAPE_RADIUS_M
import com.spacetraveler.window.model.MIN_SHAPE_RADIUS_M
import com.spacetraveler.window.shape.MAX_SIDE_COUNT
import com.spacetraveler.window.shape.MIN_SIDE_COUNT
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 形状与尺寸页：图元类型网格 + 尺寸/旋转滑块 + 三个动作（新建 / 叠加 / 删除）。
 *
 * @param state 编辑器状态
 * @param onBack 返回概览
 */
@Composable
internal fun PortholeShapePage(
    state: PortholeEditorState,
    onBack: () -> Unit,
) {
    PortholeScaffold(
        title = PortholePage.SHAPE.title,
        backLabel = "舷窗",
        onBack = onBack,
        trailing = state.currentStateLabel,
    ) {
        PreviewPanel(state, heightDp = 112)
        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "图元",
            fontSize = TabletMetrics.caption,
            color = TabletColors.textTertiary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (sideCount in MIN_SIDE_COUNT..(MIN_SIDE_COUNT + 3)) {
                ShapeChoiceTile(
                    sideCount = sideCount,
                    selected = state.polygonSideCount == sideCount,
                    onClick = { state.polygonSideCount = sideCount },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (sideCount in (MIN_SIDE_COUNT + 4)..MAX_SIDE_COUNT) {
                ShapeChoiceTile(
                    sideCount = sideCount,
                    selected = state.polygonSideCount == sideCount,
                    onClick = { state.polygonSideCount = sideCount },
                    modifier = Modifier.weight(1f),
                )
            }
            ShapeChoiceTile(
                sideCount = 0,
                selected = state.polygonSideCount == 0,
                onClick = { state.polygonSideCount = 0 },
                modifier = Modifier.weight(1f),
            )
            // 第二排只有 3 个控件，补一个等宽空位让它们和第一排对齐
            Spacer(modifier = Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(10.dp))
        LabeledSlider(
            label = "尺寸",
            valueText = formatCentimeters(state.shapeRadiusM),
            fraction = toFraction(state.shapeRadiusM, MIN_SHAPE_RADIUS_M, MAX_SHAPE_RADIUS_M),
            onValueChange = {
                state.shapeRadiusM = fromFraction(it, MIN_SHAPE_RADIUS_M, MAX_SHAPE_RADIUS_M)
            },
        )
        if (state.polygonSideCount > 0) {
            LabeledSlider(
                label = "旋转",
                valueText = "${state.rotationDeg.roundToInt()}°",
                fraction = state.rotationDeg / MAX_ROTATION_DEG,
                onValueChange = { state.rotationDeg = it * MAX_ROTATION_DEG },
            )
        } else {
            // 圆没有旋转角。留一句说明而不是让滑块消失（消失会让人以为界面坏了）
            TabletFooterNote("圆没有旋转角：调尺寸即可")
            Spacer(modifier = Modifier.height(8.dp))
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabletButton(
                label = "新建一扇",
                style = TabletButtonStyle.PROMINENT,
                modifier = Modifier.weight(1f),
                onClick = { state.startNewWindow() },
            )
            TabletButton(
                label = "叠加一块",
                modifier = Modifier.weight(1f),
                onClick = { state.addShapeToCurrent() },
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        TabletButton(
            label = "删除最后一块",
            modifier = Modifier.fillMaxWidth(),
            onClick = { state.removeLastShape() },
        )
        Spacer(modifier = Modifier.height(6.dp))
        TabletFooterNote(
            text = state.notice ?: "「新建」会另起一扇；「叠加」是往当前这扇上加一块",
            color = if (state.notice != null) TabletColors.textSecondary else TabletColors.textTertiary,
        )
    }
}

/**
 * 一枚图元选择块：上面画该形状的轮廓，下面是名字。
 *
 * @param sideCount 3–8 正多边形；0 表示圆
 * @param selected 是否当前选中
 * @param onClick 选中这一档
 * @param modifier 由调用方给权重
 */
@Composable
private fun ShapeChoiceTile(
    sideCount: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Column(
        modifier =
            modifier
                .height(54.dp)
                .clip(shape)
                .background(if (selected) TabletColors.surfaceElevated else TabletColors.surface)
                .border(
                    width = 1.dp,
                    color = if (selected) TabletColors.accent else TabletColors.cardStroke,
                    shape = shape,
                )
                .clickable(onClick = onClick)
                .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(modifier = Modifier.size(22.dp)) { drawShapeGlyph(sideCount) }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = pendingShapeLabel(sideCount),
            fontSize = TabletMetrics.caption,
            color = if (selected) TabletColors.accent else TabletColors.textSecondary,
        )
    }
}

/** 画一个正多边形/圆的轮廓图标（与外接圆半径、朝向约定无关，只表达"几边形"）。 */
private fun DrawScope.drawShapeGlyph(sideCount: Int) {
    val radius = min(size.width, size.height) / 2f - 1.5f
    val center = Offset(size.width / 2f, size.height / 2f)
    val color = Color(0xCCFFFFFF)
    if (sideCount <= 0) {
        drawCircle(color = color, radius = radius, center = center, style = Stroke(width = 1.8f))
        return
    }
    val path = Path()
    val firstAngle = -PI.toFloat() / 2f - PI.toFloat() / sideCount
    for (index in 0 until sideCount) {
        val angle = firstAngle + 2f * PI.toFloat() * index / sideCount
        val x = center.x + radius * cos(angle)
        val y = center.y + radius * sin(angle)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path = path, color = color, style = Stroke(width = 1.8f))
}
