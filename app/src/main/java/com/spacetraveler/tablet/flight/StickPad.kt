package com.spacetraveler.tablet.flight

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.flight.PadDeflection
import com.spacetraveler.flight.PadShaping
import com.spacetraveler.design.detectPanelDrag
import com.spacetraveler.tablet.pointerProbe
import kotlinx.coroutines.launch

/**
 * 二维轮盘（"复位摇杆"）：方向决定转向 / 平移方向，**离中心的距离决定速度**。
 *
 * ## 交互模型：绝对定位 + 松手回中
 *
 * 越过起拖门槛后，手柄**直接跳到当前指针相对盘心的位置**（夹紧在盘内），
 * 拖动时跟着走，松手弹回中心。选绝对定位而不是"抓住手柄再拖"，理由是可验证性：
 * 从盘心划到边缘就能精确给出 0 → 1 的完整行程；相对累加式则依赖每次事件的增量，
 * 注入工具一抖动就会漂，低帧率面板上还会丢位移。
 *
 * 代价是按在盘边会立刻满舵。这在方向盘上是对的（打满就是打满），
 * 而且死区（[PadShaping.DEAD_ZONE_RADIUS]）保证了"轻轻碰一下"不会误触发。
 *
 * ## 起拖门槛由我们自己定（不是平台的 touchSlop）
 *
 * 见 [com.spacetraveler.design.detectPanelDrag]：平台的 `touchSlop` 在这个面板上是
 * **64 px = 51.2 mm**，比轮盘半径（58 px）还大，盘内起拖根本不可能触发。
 * 这里改用统一的 [com.spacetraveler.design.PANEL_DRAG_THRESHOLD_PX]（4 px = 3.2 mm）。
 *
 * @param title 标题（"转向" / "平移"）
 * @param axesLabel 两个轴的说明（"偏航 / 俯仰"），放在标题下方
 * @param enabled 是否可操作（房间没扫完时禁用）
 * @param onDeflection 整形后的位移变化回调（半径 0..1）
 * @param onRelease 松手 / 取消 / 离开页面：**让出**本盘负责的轴（不是写 0）
 * @param modifier 尺寸与位置
 */
@Composable
fun StickPad(
    title: String,
    axesLabel: String,
    enabled: Boolean,
    onDeflection: (PadDeflection) -> Unit,
    onRelease: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Text(text = axesLabel, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        Spacer(modifier = Modifier.height(6.dp))
        PadSurface(label = title, enabled = enabled, onDeflection = onDeflection, onRelease = onRelease)
    }
}

/**
 * 轮盘的盘面本体：圆形底盘 + 十字准线 + 死区圈 + 可动的手柄。
 *
 * 手柄位置由 [knob] 驱动（归一化坐标），回中动画在松手时把它拉回中心。
 *
 * @param label 日志标签（指针探针用；两个轮盘要能分辨是谁收不到事件）
 * @param enabled 是否可操作
 * @param onDeflection 整形后的位移变化回调
 * @param onRelease 松手 / 取消 / 离开页面时让出本盘负责的轴
 */
@Composable
private fun PadSurface(
    label: String,
    enabled: Boolean,
    onDeflection: (PadDeflection) -> Unit,
    onRelease: () -> Unit,
) {
    // 手柄的归一化位置（-1..1）。用普通 state 而不是 Animatable：
    // Animatable 的 `snapTo` 是挂起函数，在本帧的指针回调里读到的是**上一帧**的值，
    // 面板只有约 12 Hz，一帧内会堆多个 move，结果就是手柄明显落后于手指。
    var knobX by remember { mutableFloatStateOf(0f) }
    var knobY by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    /** 松手回中的动画句柄；新的拖动要能中断它。 */
    var returnJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // 盘面边长（像素）。指针位置必须在这个坐标系里算，不能直接拿 finger 像素。
    var padSize by remember { mutableStateOf(IntSize.Zero) }

    /** 把盘面像素坐标换算成归一化位移（夹紧在单位圆内）。 */
    fun deflectionOf(position: Offset): PadDeflection =
        ControlGeometry.padDeflectionFromPixels(
            pointX = position.x,
            pointY = position.y,
            widthPx = padSize.width.toFloat(),
            heightPx = padSize.height.toFloat(),
        )

    /** 把归一化位移推给上层，并同步手柄图形（同步写，不留一帧延迟）。 */
    fun emit(deflection: PadDeflection) {
        knobX = deflection.x
        knobY = deflection.y
        onDeflection(PadShaping.shape(deflection))
    }

    /** 松手：输入**让出**（不是写 0），手柄弹回中心。 */
    fun release() {
        // 让出而不是写 0：写 0 会压住自动驾驶 / 调试在同一轴上的意图（审查 R1/R2）。
        onRelease()
        val spec = tween<Float>(
            durationMillis = (PadShaping.SPRING_RETURN_SECONDS * 1000f).toInt(),
            easing = LinearOutSlowInEasing,
        )
        returnJob?.cancel()
        returnJob = scope.launch {
            // 起终值在这里现取：上一段回中可能被中途打断，手柄并不在 0
            val startX = knobX
            val startY = knobY
            kotlinx.coroutines.coroutineScope {
                launch { animate(startX, 0f, animationSpec = spec) { value, _ -> knobX = value } }
                launch { animate(startY, 0f, animationSpec = spec) { value, _ -> knobY = value } }
            }
        }
    }


    // 离开页面（切应用 / 关闭窗口）时兜底让出：输入不能留在"按下"状态
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onRelease() }
    }

    Box(
        modifier =
            Modifier.fillMaxWidth()
                .aspectRatio(1f)
                .onSizeChanged { padSize = it }
                // 指针探针（只读）：与下面真正的拖拽处理器并列，不消费事件
                .pointerProbe("轮盘:$label")
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    // 自写手势：起拖门槛由 [PANEL_DRAG_THRESHOLD_PX] 决定，不用平台 touchSlop
                    detectPanelDrag(
                        onStart = { position -> emit(deflectionOf(position)) },
                        onMove = { position -> emit(deflectionOf(position)) },
                        onEnd = { release() },
                        onCancel = { release() },
                    )
                },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = minOf(size.width, size.height) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val enabledAlpha = if (enabled) 1f else 0.35f

            // 底盘
            drawCircle(
                color = TabletColors.surface,
                radius = radius,
                center = center,
            )
            drawCircle(
                color = TabletColors.cardStroke,
                radius = radius - 1f,
                center = center,
                style = Stroke(width = 1.5f),
            )

            // 死区圈：告诉玩家"中心这一小圈不算输入"
            drawCircle(
                color = TabletColors.textTertiary.copy(alpha = 0.45f * enabledAlpha),
                radius = radius * PadShaping.DEAD_ZONE_RADIUS,
                center = center,
                style = Stroke(width = 1.5f),
            )

            // 十字准线
            val lineColor = TabletColors.hairline
            drawLine(
                color = lineColor,
                start = Offset(center.x - radius, center.y),
                end = Offset(center.x + radius, center.y),
                strokeWidth = 1f,
            )
            drawLine(
                color = lineColor,
                start = Offset(center.x, center.y - radius),
                end = Offset(center.x, center.y + radius),
                strokeWidth = 1f,
            )

            // 手柄
            val knobCenter =
                Offset(
                    center.x + knobX * radius,
                    center.y - knobY * radius,
                )
            drawCircle(
                color = TabletColors.accent.copy(alpha = 0.30f * enabledAlpha),
                radius = radius * 0.30f,
                center = knobCenter,
            )
            drawCircle(
                color = TabletColors.accent.copy(alpha = enabledAlpha),
                radius = radius * 0.18f,
                center = knobCenter,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.55f * enabledAlpha),
                radius = radius * 0.18f,
                center = knobCenter,
                style = Stroke(width = 1.5f),
            )
        }
    }
}
