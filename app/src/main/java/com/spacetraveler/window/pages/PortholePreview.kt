package com.spacetraveler.window.pages

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.design.TabletColors
import kotlin.math.max
import kotlin.math.min

/**
 * 舷窗轮廓预览：一块「看得懂形状和边框」的小图。
 *
 * ## 画法（为什么不是按真实比例缩放的截图）
 *
 * 1. 先按轮廓的包围盒等比缩放到画布内（留出边框宽度的余量）；
 * 2. 用「描边宽度 = 2 × 边框宽」画一圈，再把内轮廓填成玻璃色 ——
 *    描边是沿路径居中画的，内半边会被玻璃盖掉，剩下的正好是**从轮廓向外**的那一圈，
 *    与 `FrameThickness`「从轮廓向外量」的定义一致；
 * 3. 玻璃用径向渐变填充，让它看起来是"里面是空的、有深度的"，而不是一块蓝饼。
 *
 * 轮廓少于 3 个点时画虚线圆占位（例如刚删光图元），不要留一块空白让人以为坏掉了。
 *
 * @param outline 轮廓（墙面平面坐标，米，逆时针）
 * @param bandWidthM 边框带宽（米，向外量）
 * @param frameColor 边框颜色
 * @param modifier 尺寸由调用方给；内部按 `size` 自适应
 */
@Composable
fun PortholeSilhouettePreview(
    outline: List<Point2>,
    bandWidthM: Float,
    frameColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (outline.size < 3) {
            drawEmptyPlaceholder()
            return@Canvas
        }

        val minX = outline.minOf { it.x }
        val maxX = outline.maxOf { it.x }
        val minY = outline.minOf { it.y }
        val maxY = outline.maxOf { it.y }
        val spanXM = max(maxX - minX, 1e-3f)
        val spanYM = max(maxY - minY, 1e-3f)

        // 轮廓本身 + 两侧各一圈边框，才是这块窗真正占的尺寸
        val paddingPx = 6.dp.toPx()
        val availableW = max(size.width - paddingPx * 2f, 1f)
        val availableH = max(size.height - paddingPx * 2f, 1f)
        val scale = min(availableW / (spanXM + bandWidthM * 2f), availableH / (spanYM + bandWidthM * 2f))

        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val midX = (minX + maxX) / 2f
        val midY = (minY + maxY) / 2f

        val path = Path()
        outline.forEachIndexed { index, point ->
            // 平面坐标 y 向上，画布 y 向下：这里翻转
            val x = centerX + (point.x - midX) * scale
            val y = centerY - (point.y - midY) * scale
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()

        // 边框：居中描边 2 倍宽，内半边随后被玻璃盖住
        drawPath(
            path = path,
            color = frameColor,
            style = Stroke(width = max(bandWidthM * scale * 2f, 1.5f)),
        )
        // 玻璃
        drawPath(
            path = path,
            brush =
                Brush.radialGradient(
                    colors = listOf(Color(0xFF17324F), TabletColors.spaceInside),
                    center = Offset(centerX, centerY),
                    radius = max(spanXM, spanYM) * scale * 0.75f,
                ),
        )
        // 玻璃外沿一圈极细高光，侧看有"玻璃嵌在框里"的层次
        drawPath(
            path = path,
            color = Color.White.copy(alpha = 0.18f),
            style = Stroke(width = 1f),
        )
    }
}

/** 没有可用轮廓时的占位：虚线圆 + 一句提示。 */
private fun DrawScope.drawEmptyPlaceholder() {
    val radius = min(size.width, size.height) * 0.28f
    val center = Offset(size.width / 2f, size.height / 2f)
    drawCircle(
        color = Color(0x59FFFFFF),
        radius = radius,
        center = center,
        style =
            Stroke(
                width = 1.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            ),
    )
    drawCircle(color = Color(0x33FFFFFF), radius = radius * 0.55f, center = center)
}
