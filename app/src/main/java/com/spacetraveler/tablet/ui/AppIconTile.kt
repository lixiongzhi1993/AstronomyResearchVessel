package com.spacetraveler.tablet.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics

/**
 * 应用图标的占位图案。
 *
 * 美术素材到位后**不需要改这里**：给 [AppIconTile] 传 `image` 就会画图片，
 * 只有 `image == null` 时才落到这些手绘图案上。
 */
sealed interface AppGlyph {

    /** 舷窗：金属圆环 + 框里的星点。 */
    data object Porthole : AppGlyph

    /** 驾驶台：舵轮（外环 + 辐条 + 轮毂）。 */
    data object Helm : AppGlyph

    /** 设置：齿轮。 */
    data object Gear : AppGlyph

    /** 导航：罗盘（外环刻度 + 指针）。 */
    data object Compass : AppGlyph

    /** 多媒体浏览器：地球轮廓（圆 + 赤道 + 经线），"打开的是网页"的通用符号。 */
    data object Media : AppGlyph

    /** 天体音乐盒：唱片（外圈 + 中心孔 + 一圈沟槽），"这是可播放的唱片"的通用符号。 */
    data object MusicBox : AppGlyph

    /** 商城：购物袋（提手 + 袋身），"买卖"的通用符号。 */
    data object Store : AppGlyph

    /** 帮助：圆圈内的问号。 */
    data object Help : AppGlyph

    data object GameNative : AppGlyph

    /** 通用安装项复用商城图案，不能靠文件名获得系统图标。 */
    data class Program(val preset: String?) : AppGlyph
}

/**
 * 桌面上的一个应用图标（圆角图标 + 下方名字）。
 *
 * ## 尺寸由调用方（网格）给
 *
 * 本组件只负责"固定图标 + 名字"这一块，宽度取 `fillMaxWidth`：
 * 主屏按 6 列平分宽度（见 [TabletMetrics.homeGridColumns]），
 * 图标自己固定在格子中间，不随格子变宽而放大 —— 放大会立刻变回"应用列表"的观感。
 *
 * ## 按下反馈
 *
 * 面板没有 material 的涟漪（拿不到 indication），所以按下时做两件事：
 * 底色压暗一档 + 整体缩到 0.92。缩放是桌面图标最像"被按下"的信号。
 *
 * @param title 图标下方的名字
 * @param glyph 占位图案
 * @param image 美术素材；`null` 时画 [glyph]
 * @param onClick 点图标执行（进入应用）
 * @param enabled `false` 时图标变暗且不响应（用于"开发中"的位）
 * @param badge 右上角的角标文字（例如舷窗数量），`null` 不画
 */
@Composable
fun AppIconTile(
    title: String,
    glyph: AppGlyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    image: Painter? = null,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(TabletMetrics.iconCorner)
    // 只有能点的图标才缩放：占位位跟着缩放会让人以为"点了有反应"
    val pressScale = if (pressed && enabled) 0.92f else 1f

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier.size(TabletMetrics.iconSize)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clip(shape)
                    .background(brushFor(glyph, pressed))
                    // 让无障碍 / 自动化工具认得出这一格是哪个应用：
                    // 图标本体是纯 Canvas 画出来的（没有文字），不加名字时整格在
                    // 无障碍树里只是一个无名按钮，`pico-cli interact` 也点不到它。
                    .semantics {
                        contentDescription = title
                        role = Role.Button
                    }
                    .clickable(
                        enabled = enabled,
                        interactionSource = interaction,
                        onClick = onClick,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (glyph is AppGlyph.Program) {
                com.spacetraveler.windows.ui.ProgramGlyph(glyph.preset)
            } else if (image != null) {
                Icon(
                    image,
                    title,
                    Modifier.fillMaxSize().padding(6.dp),
                    Color.Unspecified,
                )
            } else {
                Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                    when (glyph) {
                        AppGlyph.Porthole -> drawPortholeGlyph()
                        AppGlyph.Helm -> drawHelmGlyph()
                        AppGlyph.Gear -> drawGearGlyph()
                        AppGlyph.Compass -> drawCompassGlyph()
                        AppGlyph.Media -> drawMediaGlyph()
                        AppGlyph.MusicBox -> drawMusicBoxGlyph()
                        AppGlyph.Store -> drawStoreGlyph()
                        AppGlyph.Help -> drawHelpGlyph()
                        AppGlyph.GameNative -> drawGameNativeGlyph()
                        is AppGlyph.Program -> Unit
                    }
                }
            }
            if (badge != null) {
                Box(
                    modifier =
                        Modifier.align(Alignment.TopEnd)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(TabletColors.accent)
                            .padding(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = badge,
                        fontSize = TabletMetrics.badgeText,
                        fontWeight = FontWeight(600),
                        color = TabletColors.textPrimary,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(TabletMetrics.iconLabelGap))
        // 名字用 Box 居中：平台 Text 不一定支持 textAlign，居中交给容器最稳
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = title,
                fontSize = TabletMetrics.iconLabel,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary,
            )
        }
    }
}

/**
 * 图标底色。
 *
 * 按下时整体压暗一档：面板没有涟漪动画可用（缺 material 的 indication），
 * 换底色是这里唯一可靠的按下反馈。
 */
private fun brushFor(glyph: AppGlyph, pressed: Boolean): Brush {
    val tint =
        when (pressed) {
            true -> 0.82f
            false -> 1f
        }
    return when (glyph) {
        AppGlyph.Porthole ->
            Brush.linearGradient(
                listOf(
                    Color(0xFF2A5FA8).copy(alpha = tint),
                    Color(0xFF0C2145).copy(alpha = tint),
                ),
            )
        AppGlyph.Helm ->
            Brush.linearGradient(
                listOf(
                    Color(0xFF1E6E62).copy(alpha = tint),
                    Color(0xFF082A2A).copy(alpha = tint),
                ),
            )
        AppGlyph.Gear ->
            Brush.linearGradient(
                listOf(
                    Color(0xFF4A4F5C).copy(alpha = tint),
                    Color(0xFF171A22).copy(alpha = tint),
                ),
            )
        AppGlyph.Compass ->
            Brush.linearGradient(
                listOf(
                    Color(0xFF5B4BB8).copy(alpha = tint),
                    Color(0xFF171130).copy(alpha = tint),
                ),
            )
        AppGlyph.GameNative -> Brush.linearGradient(listOf(Color(0xFF3161C9), Color(0xFF17235B)))
        is AppGlyph.Program -> Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
        AppGlyph.Media ->
            Brush.linearGradient(
                listOf(
                    Color(0xFFB8442B).copy(alpha = tint),
                    Color(0xFF2A0E08).copy(alpha = tint),
                ),
            )
        AppGlyph.MusicBox ->
            Brush.linearGradient(
                listOf(
                    Color(0xFF8A6A1F).copy(alpha = tint),
                    Color(0xFF16100A).copy(alpha = tint),
                ),
            )
        AppGlyph.Help ->
            Brush.linearGradient(listOf(Color(0xFF188B9A).copy(alpha = tint), Color(0xFF103354).copy(alpha = tint)))
        AppGlyph.Store ->
            Brush.linearGradient(
                listOf(
                    Color(0xFF2E7D5B).copy(alpha = tint),
                    Color(0xFF08170F).copy(alpha = tint),
                ),
            )
    }
}

/**
 * 舷窗图标的占位图案：一圈金属环，框里是星空。
 *
 * 全部按 [DrawScope.size] 的比例画，换图标尺寸不用改数值。
 */
private fun DrawScope.drawPortholeGlyph() {
    val center = Offset(size.width / 2f, size.height / 2f)
    val glassRadius = size.minDimension * 0.34f
    val bandWidth = glassRadius * 0.36f

    // 玻璃里的星空：内深外亮的径向渐变，避免看起来像一块平涂的蓝圆
    drawCircle(
        brush =
            Brush.radialGradient(
                colors = listOf(Color(0xFF16406F), Color(0xFF050B16)),
                center = Offset(center.x - glassRadius * 0.2f, center.y - glassRadius * 0.25f),
                radius = glassRadius * 1.5f,
            ),
        radius = glassRadius,
        center = center,
    )

    // 星点：位置是手调的（占位图案，不追求天文正确）
    val starOffsets =
        listOf(
            Offset(-0.34f, -0.28f) to 0.062f,
            Offset(0.30f, -0.36f) to 0.040f,
            Offset(0.38f, 0.26f) to 0.052f,
            Offset(-0.16f, 0.34f) to 0.034f,
            Offset(0.10f, 0.06f) to 0.030f,
        )
    starOffsets.forEach { (normalized, radiusFactor) ->
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = glassRadius * radiusFactor,
            center = Offset(center.x + normalized.x * glassRadius, center.y + normalized.y * glassRadius),
        )
    }

    // 窗框：外层亮环 + 中间压一道深槽，做出"有厚度"的金属感
    drawCircle(
        color = Color(0xFFC3CFE0),
        radius = glassRadius + bandWidth / 2f,
        center = center,
        style = Stroke(width = bandWidth),
    )
    drawCircle(
        color = Color(0xFF5C6B82),
        radius = glassRadius + bandWidth / 2f,
        center = center,
        style = Stroke(width = bandWidth * 0.26f),
    )
    // 玻璃上的一抹高光，暗示这是一块玻璃而不是一个洞
    drawCircle(
        color = Color.White.copy(alpha = 0.30f),
        radius = glassRadius * 0.92f,
        center = center,
        style = Stroke(width = glassRadius * 0.10f),
    )
}

/** 驾驶台图标：舵轮（外环 + 8 根辐条 + 轮毂）。 */
private fun DrawScope.drawHelmGlyph() {
    val center = Offset(size.width / 2f, size.height / 2f)
    val wheelRadius = size.minDimension * 0.33f
    val rimWidth = size.minDimension * 0.075f
    val spokeColor = Color(0xFFBFE9E2)

    // 辐条先画（会被轮毂盖住中心），一根线从轮毂连到外环
    repeat(8) { index ->
        rotate(degrees = index * 45f, pivot = center) {
            drawLine(
                color = spokeColor.copy(alpha = 0.75f),
                start = center,
                end = Offset(center.x, center.y - wheelRadius),
                strokeWidth = rimWidth * 0.5f,
            )
        }
    }
    // 外环：主环 + 内圈暗线，做出金属厚度
    drawCircle(color = Color(0xFFD3F3EC), radius = wheelRadius, center = center, style = Stroke(width = rimWidth))
    drawCircle(
        color = Color(0xFF5E9E95),
        radius = wheelRadius - rimWidth * 0.75f,
        center = center,
        style = Stroke(width = rimWidth * 0.35f),
    )
    // 轮毂：一个实心圆 + 中心暗点，视线有落点
    drawCircle(color = Color(0xFFD3F3EC), radius = wheelRadius * 0.20f, center = center)
    drawCircle(color = Color(0xFF2A5C55), radius = wheelRadius * 0.08f, center = center)
}

/** 设置图标：齿轮（8 个齿 + 两道同心环）。 */
private fun DrawScope.drawGearGlyph() {
    val center = Offset(size.width / 2f, size.height / 2f)
    val bodyRadius = size.minDimension * 0.28f
    val toothLength = size.minDimension * 0.11f
    val toothWidth = size.minDimension * 0.10f
    val ringWidth = size.minDimension * 0.055f
    val gearColor = Color(0xFFD8DEE9)

    // 齿：绕中心每 45° 一个圆角矩形，向外伸出一截
    repeat(8) { index ->
        rotate(degrees = index * 45f, pivot = center) {
            drawRoundRect(
                color = gearColor,
                topLeft = Offset(center.x - toothWidth / 2f, center.y - bodyRadius - toothLength * 0.55f),
                size = Size(toothWidth, toothLength),
                cornerRadius = CornerRadius(toothWidth * 0.28f, toothWidth * 0.28f),
            )
        }
    }
    drawCircle(color = gearColor, radius = bodyRadius, center = center, style = Stroke(width = ringWidth))
    // 轴孔：空心圆，比外环细，读起来就是"齿轮中心"
    drawCircle(
        color = gearColor.copy(alpha = 0.8f),
        radius = bodyRadius * 0.34f,
        center = center,
        style = Stroke(width = ringWidth * 0.8f),
    )
}

/**
 * 导航图标：罗盘（外环刻度 + 一个指向右上的指针）。
 *
 * 为什么不是"星图"图案：星图在 42 dp 的图标上会糊成一团噪声，
 * 罗盘在同样尺寸下仍有明确的轮廓（环 + 指针），一眼能认出"这是定方向的应用"。
 */
private fun DrawScope.drawCompassGlyph() {
    val center = Offset(size.width / 2f, size.height / 2f)
    val ringRadius = size.minDimension * 0.32f
    val ringWidth = size.minDimension * 0.06f
    val tickColor = Color(0xFFCBC2FF)

    // 外环
    drawCircle(color = tickColor, radius = ringRadius, center = center, style = Stroke(width = ringWidth))
    // 四方向刻度：每 90° 一根短线，比细密刻度在图标尺寸上更可读
    repeat(4) { index ->
        rotate(degrees = index * 90f, pivot = center) {
            drawLine(
                color = tickColor.copy(alpha = 0.75f),
                start = Offset(center.x, center.y - ringRadius),
                end = Offset(center.x, center.y - ringRadius + ringWidth * 1.8f),
                strokeWidth = ringWidth * 0.8f,
            )
        }
    }
    // 指针：两个三角形拼成一个箭头（亮的一半 = 朝向，暗的一半 = 尾翼）
    val nose = Offset(center.x + ringRadius * 0.52f, center.y - ringRadius * 0.52f)
    val tail = Offset(center.x - ringRadius * 0.52f, center.y + ringRadius * 0.52f)
    val sideA = Offset(center.x - ringRadius * 0.26f, center.y - ringRadius * 0.26f)
    val sideB = Offset(center.x + ringRadius * 0.26f, center.y + ringRadius * 0.26f)
    drawPath(
        path = Path().apply {
            moveTo(nose.x, nose.y)
            lineTo(sideA.x, sideA.y)
            lineTo(tail.x, tail.y)
            close()
        },
        color = Color(0xFFE9E4FF),
    )
    drawPath(
        path = Path().apply {
            moveTo(nose.x, nose.y)
            lineTo(sideB.x, sideB.y)
            lineTo(tail.x, tail.y)
            close()
        },
        color = Color(0xFF8A7BE0),
    )
    // 中心轴孔：让指针"装在罗盘上"，而不是浮在环里
    drawCircle(color = Color(0xFF2A2350), radius = ringRadius * 0.12f, center = center)
}

/** 自绘手柄轮廓与按钮，不依赖外部 APK 图标。 */
private fun DrawScope.drawGameNativeGlyph() {
    val u = size.minDimension / 36f
    fun point(x: Float, y: Float) = Offset(x * u, y * u)
    val ink = Color(0xff192d63)
    drawPath(Path().apply {
        moveTo(5 * u, 12 * u)
        cubicTo(7 * u, 5 * u, 13 * u, 9 * u, 18 * u, 9 * u)
        cubicTo(23 * u, 9 * u, 29 * u, 5 * u, 31 * u, 12 * u)
        cubicTo(37 * u, 31 * u, 31 * u, 34 * u, 24 * u, 24 * u)
        lineTo(12 * u, 24 * u)
        cubicTo(5 * u, 34 * u, -u, 31 * u, 5 * u, 12 * u)
        close()
    }, Color.White)
    drawLine(ink, point(7f, 16f), point(15f, 16f), 2.5f * u)
    drawLine(ink, point(11f, 12f), point(11f, 20f), 2.5f * u)
    drawCircle(ink, 1.9f * u, point(23f, 18f))
    drawCircle(Color(0xff14897c), 1.9f * u, point(27f, 14f))
}

/**
 * 多媒体浏览器图标的图案：一颗**地球轮廓**（圆 + 赤道线 + 一条经线椭圆）。
 *
 * 为什么不用"屏幕 + 播放三角"：那是播放器的图形语汇，而这一格现在打开的是**浏览器**。
 * 地球是"万维网"最通用的符号，且在 56 dp 上只用三条线就能读出来 ——
 * 加地址栏、加标签页会在这个尺寸上糊成一块。
 *
 * 线宽取 `minDimension * 0.05`：再细在暗底上会断，再粗经线椭圆会填满圆内空间。
 */
private fun DrawScope.drawMediaGlyph() {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = size.minDimension * 0.30f
    val strokeWidth = size.minDimension * 0.05f
    val lineColor = Color(0xFFF3C8BC)

    // 外圈：地球的可见边缘
    drawCircle(
        color = lineColor,
        radius = radius,
        center = center,
        style = Stroke(width = strokeWidth),
    )
    // 赤道：横贯圆心的直线
    drawLine(
        color = lineColor,
        start = Offset(center.x - radius, center.y),
        end = Offset(center.x + radius, center.y),
        strokeWidth = strokeWidth,
    )
    // 经线：一个窄椭圆，宽是直径的 0.45 —— 再窄看不出"球"，再宽会遮住赤道
    val meridianWidth = radius * 0.9f
    drawOval(
        color = lineColor,
        topLeft = Offset(center.x - meridianWidth / 2f, center.y - radius),
        size = Size(meridianWidth, radius * 2f),
        style = Stroke(width = strokeWidth),
    )
}

/**
 * 音乐盒图标的占位图案：一张唱片（外圈 + 两道沟槽 + 中心孔）。
 *
 * 与 [drawMediaGlyph] 同一套比例约定：半径按 [DrawScope.size] 的短边折算，
 * 换图标尺寸不用改数值。
 */
private fun DrawScope.drawMusicBoxGlyph() {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = size.minDimension * 0.32f
    val strokeWidth = size.minDimension * 0.045f
    val lineColor = Color(0xFFE8D9A8)

    // 外圈：唱片边缘
    drawCircle(color = lineColor, radius = radius, center = center, style = Stroke(width = strokeWidth))
    // 两道沟槽：0.74 / 0.52 倍半径，太密会糊成一块
    drawCircle(
        color = lineColor,
        radius = radius * 0.74f,
        center = center,
        style = Stroke(width = strokeWidth * 0.6f),
    )
    drawCircle(
        color = lineColor,
        radius = radius * 0.52f,
        center = center,
        style = Stroke(width = strokeWidth * 0.6f),
    )
    // 中心孔：实心圆
    drawCircle(color = lineColor, radius = radius * 0.16f, center = center)
}

/**
 * 商城图标的占位图案：购物袋（袋身 + 提手）。
 *
 * 画法与其它图标一致：全部按 [DrawScope.size] 的比例，换尺寸不用改数值。
 */
private fun DrawScope.drawStoreGlyph() {
    val width = size.width
    val height = size.height
    val strokeWidth = size.minDimension * 0.05f
    val lineColor = Color(0xFFE6F2E9)

    // 袋身：上窄下宽的梯形，比矩形更像"袋子"
    val bag = Path().apply {
        moveTo(width * 0.26f, height * 0.38f)
        lineTo(width * 0.74f, height * 0.38f)
        lineTo(width * 0.68f, height * 0.80f)
        lineTo(width * 0.32f, height * 0.80f)
        close()
    }
    drawPath(bag, color = lineColor.copy(alpha = 0.22f))
    drawPath(bag, color = lineColor, style = Stroke(width = strokeWidth))

    // 提手：半圆环
    drawArc(
        color = lineColor,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(width * 0.36f, height * 0.20f),
        size = Size(width * 0.28f, height * 0.30f),
        style = Stroke(width = strokeWidth),
    )
}
/** 空心圆环和问号在主屏小尺寸下仍可分辨。 */
private fun DrawScope.drawHelpGlyph() {
    val side = size.minDimension
    val ink = Color(0xFFE3FFFA)
    drawCircle(ink, side * 0.44f, style = Stroke(side * 0.055f))
    val hook = Path().apply {
        moveTo(side * 0.35f, side * 0.39f)
        cubicTo(side * 0.35f, side * 0.18f, side * 0.65f, side * 0.18f, side * 0.65f, side * 0.39f)
        cubicTo(side * 0.65f, side * 0.51f, side * 0.5f, side * 0.48f, side * 0.5f, side * 0.62f)
    }
    drawPath(hook, ink, style = Stroke(side * 0.075f))
    drawCircle(ink, side * 0.046f, Offset(side * 0.5f, side * 0.75f))
}
