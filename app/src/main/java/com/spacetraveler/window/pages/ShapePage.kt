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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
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
import com.spacetraveler.window.model.maxShapeRadiusM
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
    onPoints: () -> Unit,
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
            TabletButton(label = "标点", modifier = Modifier.weight(1f), onClick = onPoints)
        }

        Spacer(modifier = Modifier.height(10.dp))
        val maxRadiusM = maxShapeRadiusM(state.polygonSideCount)
        LabeledSlider(
            label = if (state.polygonSideCount == 4) "边长" else "尺寸",
            valueText = formatCentimeters(state.displayedSizeM),
            fraction = toFraction(state.shapeRadiusM, MIN_SHAPE_RADIUS_M, maxRadiusM),
            onValueChange = {
                state.shapeRadiusM = fromFraction(it, MIN_SHAPE_RADIUS_M, maxRadiusM)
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


@Composable
internal fun PointWindowPage(state: PortholeEditorState, onBack: () -> Unit) {
    var history by remember { mutableStateOf(listOf(emptyList<Point2>())) }
    var hint by remember { mutableStateOf<String?>(null) }
    val points = history.last()
    val hull = HullShape.fromPoints(points)
    val accent = TabletColors.accent
    PortholeScaffold("标点多边形", "舷窗", onBack, "${points.size} 个顶点") {
        TabletFooterNote(hint ?: "点击画板添加顶点，至少 3 个不共线的点。自动连接最外侧的点。")
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(248.dp).clip(RoundedCornerShape(14.dp))
            .background(TabletColors.surface).pointerInput(Unit) {
                detectTapGestures { tap ->
                    val point = Point2(tap.x / size.height, -tap.y / size.height)
                    val previous = history.last()
                    val next = previous + point
                    val outline = if (next.size < 3) next else HullShape.fromPoints(next)?.points
                    hint = when {
                        previous.any { it.distanceTo(point) < .035f } -> "距离已有顶点太近，请换个位置"
                        outline == null -> "顶点不能都在一条直线上"
                        point !in outline -> "轮廓内部或边上的点已忽略"
                        else -> {
                            history = history + listOf(outline)
                            null
                        }
                    }
                }
            }) {
            val step = size.height / 10
            for (i in 1..(size.width / step).toInt())
                drawLine(accent.copy(alpha = .14f), Offset(i * step, 0f), Offset(i * step, size.height))
            for (i in 1..9)
                drawLine(accent.copy(alpha = .14f), Offset(0f, i * step), Offset(size.width, i * step))
            val vertices = points.map { Offset(it.x * size.height, -it.y * size.height) }
            if (vertices.size >= 2) {
                val path = Path().apply {
                    moveTo(vertices.first().x, vertices.first().y)
                    vertices.drop(1).forEach { lineTo(it.x, it.y) }
                    if (hull != null) close()
                }
                if (hull != null) drawPath(path, accent.copy(alpha = .2f))
                drawPath(path, accent, style = Stroke(2.dp.toPx()))
            }
            vertices.forEach { drawCircle(accent, 5.dp.toPx(), it) }
        }
        Spacer(Modifier.height(8.dp))
        LabeledSlider(label = "尺寸", valueText = formatCentimeters(state.pointRadiusM),
            fraction = toFraction(state.pointRadiusM, MIN_SHAPE_RADIUS_M, MAX_SHAPE_RADIUS_M),
            onValueChange = { state.shapeRadiusM = fromFraction(it, MIN_SHAPE_RADIUS_M, MAX_SHAPE_RADIUS_M) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabletButton(label = "撤销", enabled = points.isNotEmpty(), modifier = Modifier.weight(1f),
                onClick = { history = history.dropLast(1); hint = null })
            TabletButton(label = "清空", enabled = points.isNotEmpty(), modifier = Modifier.weight(1f),
                onClick = { history = listOf(emptyList()); hint = null })
            TabletButton(label = "创建舷窗", style = TabletButtonStyle.PROMINENT,
                enabled = hull != null, modifier = Modifier.weight(1.6f),
                onClick = { if (hull != null) { state.startPointWindow(hull); onBack() } })
        }
    }
}
