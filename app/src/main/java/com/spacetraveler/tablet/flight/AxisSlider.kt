package com.spacetraveler.tablet.flight

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.spacetraveler.design.TabletColors
import com.spacetraveler.flight.PadShaping
import com.spacetraveler.design.detectPanelDrag
import com.spacetraveler.tablet.pointerProbe
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * 一维滑块（横向翻滚 / 纵向推力）。
 *
 * ## 两种模式，差别只有"松手要不要回中"
 *
 * | 模式 | 用途 | 松手后 |
 * | --- | --- | --- |
 * | [SliderAxis.HORIZONTAL] + `springReturn = true` | 翻滚 | 回中 → 翻滚停止 |
 * | [SliderAxis.VERTICAL] + `springReturn = false` | 推力杆 | **停在原位** → 速度保持 |
 *
 * 这两条正是需求里"横向的会回弹的居中滑块"与"不会回弹的纵向滑块"，
 * 所以做成同一个控件的两个参数，而不是两个控件——几何、手势、命中区完全一样，
 * 拆两份只会让"改一处忘另一处"。
 *
 * ## 手柄位置就是输入值（绝对定位）
 *
 * 越过起拖门槛后，指针位置直接换算成滑块位置，拖动跟手，最终值 = 手柄位置。
 * 门槛见 [com.spacetraveler.design.detectPanelDrag]：平台的 `touchSlop` 在这个面板上是
 * 64 px（51.2 mm），会把推力杆前 18%、翻滚条前 25% 的行程整个吃掉。
 *
 * @param axis 方向：横向或纵向
 * @param springReturn 松手是否回中
 * @param restPosition 不回中模式下的**行程零点**（`0..1`，纵向 0 在底、横向 0 在左）。
 * 只在没有 [externalValue] 时作为初值；它**不是**"每次进页面都该回到的位置"。
 * @param enabled 是否可操作
 * @param onValueChange 位置变化回调（`0..1`）
 * @param onRelease 回中型松手 / 离开页面时**让出**这一轴（不是写 0）
 * @param modifier 尺寸与位置
 * @param externalValue 会话侧的权威杆位（`0..1`）；`null` = 只用内部值。
 * 用于"别处改了杆位"时把滑块拉回去（例如全停把推力杆复位到行程零点），
 * 以及"切页回来时停在真实杆位上"——不回中的滑块否则会一直停在旧位置，
 * 界面显示与实际输入不一致。
 */
@Composable
fun AxisSlider(
    axis: SliderAxis,
    springReturn: Boolean,
    restPosition: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onRelease: () -> Unit = {},
    modifier: Modifier = Modifier,
    externalValue: Float? = null,
) {
    // 当前滑块位置（0..1）。用普通 state 而不是 Animatable：
    // Animatable 的 `snapTo` 是挂起函数，指针回调里读到的是**上一帧**的值，
    // 而面板只有约 12 Hz —— 一帧内多个 move 会全部按同一个旧基准计算，手柄明显落后。
    //
    // 初值取**权威杆位**（`externalValue` 非空时听它）：本 Composable 的 remember 会随
    // 切页销毁，回到驾驶台时若还从 `restPosition` 起，滑块与真实杆位就对不上。
    // 这也正是"切页掉速"的另一半成因（BUG-0069）。
    var position by remember { mutableFloatStateOf(externalValue ?: restPosition) }
    val scope = rememberCoroutineScope()
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    var dragging by remember { mutableStateOf(false) }

    /** 松手回中的动画句柄；新的拖动要能中断它。 */
    var returnJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // 指针探针标签：两根滑块的故障要能分开读（横向翻滚条在 scrollable 列里，纵向推力杆不在）
    val probeLabel =
        when (axis) {
            SliderAxis.HORIZONTAL -> "滑动:横向"
            SliderAxis.VERTICAL -> "滑动:纵向"
        }

    // 会话值 → 滑块：只在**没有正在拖**且偏差明显时跟随。
    // 拖拽中不跟随是必须的：会话语义每 100 ms 才刷新一次 HUD，跟随会让手柄被旧值拽回去。
    LaunchedEffect(externalValue, dragging) {
        val target = externalValue ?: return@LaunchedEffect
        if (!dragging && abs(position - target) > EXTERNAL_VALUE_EPSILON) {
            returnJob?.cancel()
            position = target
        }
    }

    // 进入页面时上报**当前杆位**（不是 `restPosition`）
    //
    // 为什么不能用 `restPosition`：它只是"行程零点"，不是"我现在要多少速度"。
    // 旧的 `DisposableEffect(Unit) { onValueChange(restPosition) }` 每次进入页面都会
    // 把杆强行拉回零点 —— 去别的页签看一眼再回来，速度就掉了一半（BUG-0069）。
    // 首次上报的意义是"让会话知道界面停在哪"，所以报的必须是界面**实际**位置：
    // 回中型进入页面就是中位；不回中型是会话的权威杆位（`externalValue`）或初值。
    DisposableEffect(Unit) {
        onValueChange(if (springReturn) centerOf(axis) else position)
        onDispose {
            // 离开页面：回中型的**让出**这一轴（写 0 会压住更低优先级来源的意图），
            // 不回中的**保持**（速度不该因为切页而消失）
            if (springReturn) onRelease() else onValueChange(position)
        }
    }

    /** 盘面像素坐标 → `0..1` 位置。 */
    fun positionOf(point: Offset): Float =
        when (axis) {
            // 横向 0 在左；纵向 0 在**下**（往上推 = 更大的值，符合"推油门"的直觉）
            SliderAxis.HORIZONTAL ->
                ControlGeometry.horizontalPositionFromPixels(point.x, sizePx.width.toFloat())
            SliderAxis.VERTICAL ->
                ControlGeometry.verticalPositionFromPixels(point.y, sizePx.height.toFloat())
        }

    /** 位置 → 盘面像素坐标（画手柄用）。 */
    fun pixelOf(value: Float): Offset =
        when (axis) {
            SliderAxis.HORIZONTAL ->
                Offset(ControlGeometry.horizontalPixelOf(value, sizePx.width.toFloat()), sizePx.height / 2f)
            SliderAxis.VERTICAL ->
                Offset(sizePx.width / 2f, ControlGeometry.verticalPixelOf(value, sizePx.height.toFloat()))
        }

    fun applyValue(value: Float) {
        position = value
        onValueChange(value)
    }

    fun release() {
        dragging = false
        if (!springReturn) {
            // 不回中：把当前值再报一次，确保上层拿到的是松手时的最终值
            onValueChange(position)
            return
        }
        val target = centerOf(axis)
        val spec =
            tween<Float>(
                durationMillis = (PadShaping.SPRING_RETURN_SECONDS * 1000f).toInt(),
                easing = LinearOutSlowInEasing,
            )
        returnJob?.cancel()
        returnJob = scope.launch {
            // 起点现取：上一段回中可能被中途打断，手柄并不在中心
            val start = position
            animate(start, target, animationSpec = spec) { value, _ ->
                position = value
                onValueChange(value)
            }
            position = target
            onValueChange(target)
            // 回中动画结束才让出：动画期间仍是本控件在控这一轴（读数会跟着缓动），
            // 让出之后落到下一个来源（都没有就是 0）。写 0 会压住自动 / 调试的意图。
            onRelease()
        }
    }

    Box(
        modifier =
            modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                .background(TabletColors.surface)
                .border(
                    width = 1.dp,
                    color = if (dragging) TabletColors.accent else TabletColors.cardStroke,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                )
                .onSizeChanged { sizePx = it }
                // 指针探针（只读）：与真正的拖拽处理器并列，不消费事件
                .pointerProbe(probeLabel)
                .pointerInput(enabled, springReturn) {
                    if (!enabled) return@pointerInput
                    // 自写手势：门槛是 PANEL_DRAG_THRESHOLD_PX，且用**绝对坐标**
                    detectPanelDrag(
                        onStart = { point ->
                            returnJob?.cancel()
                            dragging = true
                            applyValue(positionOf(point))
                        },
                        onMove = { point -> applyValue(positionOf(point)) },
                        onEnd = { release() },
                        onCancel = { release() },
                    )
                },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackColor = TabletColors.surfaceElevated
            val thumbRadius = when (axis) {
                SliderAxis.HORIZONTAL -> size.height / 2f
                SliderAxis.VERTICAL -> size.width / 2f
            }.coerceAtMost(14.dp.toPx())

            // 轨道：横滑块画一条中线，竖滑块画一条中线
            val stroke = 6.dp.toPx()
            when (axis) {
                SliderAxis.HORIZONTAL ->
                    drawRect(
                        color = trackColor,
                        topLeft = Offset(thumbRadius, size.height / 2f - stroke / 2f),
                        size = Size(size.width - thumbRadius * 2f, stroke),
                    )
                SliderAxis.VERTICAL ->
                    drawRect(
                        color = trackColor,
                        topLeft = Offset(size.width / 2f - stroke / 2f, thumbRadius),
                        size = Size(stroke, size.height - thumbRadius * 2f),
                    )
            }

            // 回中型的"中心刻度"：让玩家看得出松手会回到哪
            if (springReturn) {
                when (axis) {
                    SliderAxis.HORIZONTAL ->
                        drawCircle(
                            color = TabletColors.textTertiary.copy(alpha = 0.5f),
                            radius = 2.dp.toPx(),
                            center = Offset(size.width / 2f, size.height / 2f),
                        )
                    SliderAxis.VERTICAL ->
                        drawCircle(
                            color = TabletColors.textTertiary.copy(alpha = 0.5f),
                            radius = 2.dp.toPx(),
                            center = Offset(size.width / 2f, size.height / 2f),
                        )
                }
            }

            // 手柄
            val thumbCenter = pixelOf(position)
            drawCircle(
                color = if (enabled) TabletColors.accent else TabletColors.textTertiary,
                radius = thumbRadius,
                center = thumbCenter,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.5f),
                radius = thumbRadius,
                center = thumbCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f),
            )
        }
    }
}

/** 滑块方向。 */
enum class SliderAxis {
    /** 横向：0 在左，1 在右。 */
    HORIZONTAL,

    /** 纵向：0 在**下**，1 在上（推油门向上）。 */
    VERTICAL,
    ;

    /** 该方向"居中"对应的位置值。 */
    fun center(): Float = 0.5f
}

/** 某个方向的居中位置（0.5）。抽出来只是为了让 [AxisSlider] 里少写一个魔法数。 */
private fun centerOf(axis: SliderAxis): Float = axis.center()

/**
 * [AxisSlider.externalValue] 与内部值视为"同一位置"的容差。
 *
 * 0.005 ≈ 1% 行程，肉眼看不出来。比它小就不 snap：HUD 每 100 ms 刷新一次，
 * 每次都跟一个几乎相同的值会打断松手回中的动画。
 */
private const val EXTERNAL_VALUE_EPSILON = 0.005f
