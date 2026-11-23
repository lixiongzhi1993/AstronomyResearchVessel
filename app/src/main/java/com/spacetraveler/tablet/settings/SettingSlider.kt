package com.spacetraveler.tablet.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.detectPanelDrag
import kotlin.math.round

/**
 * 面板上的**滑条**（连续量用，例如"目标可见范围"）。
 *
 * ## 为什么不用 `Slider` / `detectDragGestures`
 *
 * 面板像素的换算让平台 `touchSlop` 变成 **64 px = 51.2 mm**（见 [detectPanelDrag] 的说明），
 * 系统 `Slider` 与 `detectDragGestures` 都吃这个门槛：一根手指从头拖到尾，
 * 前 5 cm 完全不响应。所以这里一律用项目自己的 [detectPanelDrag]（门槛 4 px = 3.2 mm）。
 *
 * ## 按下即预览
 *
 * [onDragStateChange] 在**按下**时就会收到 `true`（不等越过门槛），抬起 / 取消时收到 `false`。
 * 这是需求"用户按住滑块以及拖拽时，准星周围要有同心圆显示可见区，松开后圈隐藏"的实现点：
 * 只点一下不拖，圈也要出来（否则玩家会以为滑块没响应）。
 *
 * ## 读数
 *
 * 数值由外部格式化显示在行的右侧；本组件只画轨道 + 已填充段 + 拖柄。
 *
 * @param value 当前值（会被钳制到 [valueRange]）
 * @param valueRange 取值范围
 * @param step 步长（> 0）；落点会吸附到 `min + n·step`
 * @param onValueChange 值变化（拖动过程中连续回调）
 * @param onDragStateChange 是否正在拖（按下即 `true`，抬起即 `false`）
 * @param modifier 外部布局
 */
@Composable
fun SettingSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit,
    onDragStateChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeStep = if (step > 0f) step else (valueRange.endInclusive - valueRange.start)
    val fraction = fractionOf(value, valueRange)
    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(TRACK_TOUCH_HEIGHT)
                .pointerInput(valueRange, safeStep) {
                    detectPanelDrag(
                        onDown = { onDragStateChange(true) },
                        onStart = { position ->
                            onValueChange(valueAt(position.x, size.width.toFloat(), valueRange, safeStep))
                        },
                        onMove = { position ->
                            onValueChange(valueAt(position.x, size.width.toFloat(), valueRange, safeStep))
                        },
                        onEnd = { onDragStateChange(false) },
                        onCancel = { onDragStateChange(false) },
                        onRelease = { onDragStateChange(false) },
                    )
                },
    ) {
        val trackHeight = TRACK_HEIGHT.toPx()
        val thumbRadius = THUMB_RADIUS.toPx()
        val centerY = size.height / 2f
        // 拖柄的圆心夹在两端内侧一个半径处，圆本身才不会画到画布外面
        val thumbX = (size.width * fraction).coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
        val trackTop = centerY - trackHeight / 2f

        drawRoundRect(
            color = TabletColors.cardStroke,
            topLeft = Offset(0f, trackTop),
            size = Size(size.width, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
        )
        drawRoundRect(
            color = TabletColors.accent,
            topLeft = Offset(0f, trackTop),
            size = Size(thumbX, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
        )
        val thumbCenter = Offset(thumbX, centerY)
        drawCircle(color = TabletColors.accent, radius = thumbRadius, center = thumbCenter)
        drawCircle(color = TabletColors.textPrimary, radius = thumbRadius * 0.45f, center = thumbCenter)
        // 一圈细描边：拖柄压在已填充段上时，纯色圆会与轨道糊在一起
        drawCircle(
            color = TabletColors.textPrimary,
            radius = thumbRadius,
            center = thumbCenter,
            style = Stroke(width = 1.5f),
        )
    }
}

/** 轨道线宽（28 dp 触摸高度里的一条 3 dp 细线）。 */
private val TRACK_HEIGHT = 3.dp

/**
 * 触摸区高度。
 *
 * 28 dp = **22.4 mm**（1 dp = 0.8 mm）：从手指的接触面（约 8–10 mm）折算，
 * 20 mm 以上就不会"点不中"。轨道只有 3 dp，真正的命中区是这一整条。
 */
private val TRACK_TOUCH_HEIGHT = 28.dp

/** 拖柄半径（5 dp = 4 mm）：比轨道粗，一眼看出"这里可以拖"。 */
private val THUMB_RADIUS = 5.dp

/**
 * 当前值在区间里的比例（0..1），非法值给 0。
 *
 * @param value 当前值
 * @param range 区间
 * @return 0..1
 */
private fun fractionOf(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    if (span <= 0f || !value.isFinite()) return 0f
    return ((value - range.start) / span).coerceIn(0f, 1f)
}

/**
 * 画布横坐标 → 吸附后的值。
 *
 * 画布宽度就等于轨道长度，所以映射是纯线性的；吸附与
 * `NavSphereSpec.snapTargetVisibleHalfAngle` 同一套网格（**从 0 起算**），
 * 否则拖到底那一档会与设置对象的吸附值差半档。
 *
 * @param xPx 画布内横坐标（面板像素）
 * @param widthPx 画布宽度（面板像素）
 * @param range 取值区间
 * @param step 步长
 * @return 吸附并钳制后的值
 */
private fun valueAt(
    xPx: Float,
    widthPx: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
): Float {
    if (widthPx <= 0f || !xPx.isFinite()) return range.start
    val span = range.endInclusive - range.start
    val fraction = (xPx / widthPx).coerceIn(0f, 1f)
    val raw = range.start + span * fraction
    val steps = round(raw / step)
    return (steps * step).coerceIn(range.start, range.endInclusive)
}
