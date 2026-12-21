package com.spacetraveler.tablet

import android.util.Log
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import com.spacetraveler.debug.DEBUG_TABLET_POINTER_LOG
import java.util.Locale

/**
 * 平板指针事件的**只读旁路探针**（排查"触摸拖拽经常没反应"用）。
 *
 * [DEBUG_TABLET_POINTER_LOG] 关闭时本函数原样返回 `this`，**零开销、零行为改变**。
 *
 * ## 为什么需要它
 *
 * 「拖了没反应」有三个互相独立、但现象完全相同的来源，只看 `FLIGHT-INPUT` 分不出来：
 *
 * | 来源 | 探针能给出的证据 |
 * | --- | --- |
 * | 平台没把事件送进 Compose（KB C13 / §3.1：需要一次 3D 命中才映射到面板纹理） | 「面板根」标签**连 `按下` 这一行都没有** |
 * | 事件到了，但没越过 `touchSlop`（起拖门槛） | 有 `按下`、有 move，但 `越过slop` 一行始终不出现 |
 * | 事件完整，是我们自己算错了轴值 | 有 `越过slop`，但 `FLIGHT-INPUT` 的轴值不动 / 落后 |
 *
 * 四层同时挂（面板根 → 滚动列 → 轮盘 / 滑块）就能直接定位事件停在哪一层。
 *
 * ## 三条硬约束（不满足就会改变被测行为，测出来的是假的）
 *
 * 1. **不消费任何事件**：只 `awaitPointerEvent` 读，绝不调用 `consume()`；
 *    `awaitFirstDown(requireUnconsumed = false)` 保证"已被上游消费的按下"照样能看到
 *    —— 否则探针会漏掉真正的拖拽（拖拽的按下正是被轮盘自己消费的）。
 * 2. **每个手势只打 2–3 行**（按下 / 首次越过 slop / 结束），不做逐帧日志：
 *    面板在手势期间本来就只有 1–15 fps（KB C31），逐帧日志会把 logcat 灌满并拖慢帧。
 * 3. **不参与命中判定**：不占尺寸、不改变命中区，纯观察。
 *
 * ## 读数怎么用
 *
 * `slop=…px（≈…mm）` 里的毫米数是**面板上的物理位移**，由 [PANEL_MILLIMETERS_PER_PIXEL] 换算。
 * 如果它明显大于"手机会感到的 1.3 mm"，起拖门槛就已经被面板的像素密度放大了
 * （见 `TabletDensity` 的注释：面板 1 px = 0.8 mm）。
 *
 * @param label 日志标签（"面板根" / "滚动列" / "轮盘:转向" / "滑块:纵向"），用来分辨是哪一层收到的
 */
fun Modifier.pointerProbe(label: String): Modifier =
    if (!DEBUG_TABLET_POINTER_LOG) {
        this
    } else {
        this.pointerInput(label) { logPointerGestures(label) }
    }

/**
 * 观察一次完整手势（按下 → 若干 move → 抬起 / 指针消失）并打 2–3 行日志。
 *
 * 只读：本函数内没有任何 `consume()` 调用。
 *
 * @param label 日志标签，原样打进每一行
 */
private suspend fun PointerInputScope.logPointerGestures(label: String) {
    awaitEachGesture {
        // 已经"被消费"的按下也要观察：拖拽的按下被控件自己消费，requireUnconsumed = true 会漏掉它
        val down = awaitFirstDown(requireUnconsumed = false)
        val slopPx = viewConfiguration.touchSlop
        val startNanos = System.nanoTime()
        Log.i(
            TAG_POINTER_PROBE,
            "PTR[$label] 按下 pos=${down.position.describeInPixels()}" +
                " 控件=${size.width}x${size.height}" +
                " slop=${oneDecimal(slopPx)}px(≈${oneDecimal(slopPx * PANEL_MILLIMETERS_PER_PIXEL)}mm)",
        )

        // move 事件计数与"有几条被消费"：被消费说明有控件认领了这次手势（轮盘 / 滚动列）
        var moveCount = 0
        var consumedMoveCount = 0
        /** 首次越过 slop 时的位移（px）；`-1` = 整个手势都没越过。 */
        var slopCrossedAtPx = -1f
        var endReason = "指针消失"

        while (true) {
            val event = awaitPointerEvent()
            val tracked = event.changes.firstOrNull { it.id == down.id }
            if (tracked == null) {
                endReason = "指针消失"
                break
            }
            if (!tracked.pressed) {
                endReason = "抬起"
                break
            }
            moveCount++
            if (tracked.isConsumed) consumedMoveCount++
            if (slopCrossedAtPx < 0f) {
                val distancePx = (tracked.position - down.position).getDistance()
                if (distancePx >= slopPx) {
                    slopCrossedAtPx = distancePx
                    Log.i(
                        TAG_POINTER_PROBE,
                        "PTR[$label] 越过slop 位移=${oneDecimal(distancePx)}px" +
                            "(≈${oneDecimal(distancePx * PANEL_MILLIMETERS_PER_PIXEL)}mm)" +
                            " 已消费=${tracked.isConsumed}",
                    )
                }
            }
        }

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000
        Log.i(
            TAG_POINTER_PROBE,
            "PTR[$label] 结束 $endReason 时长=${elapsedMs}ms" +
                " move=$moveCount 已消费=$consumedMoveCount/$moveCount" +
                " 越过slop=${if (slopCrossedAtPx < 0f) "否" else "${oneDecimal(slopCrossedAtPx)}px"}",
        )
    }
}

/** 日志坐标：`(x, y)`，单位是面板像素（原样，不做任何换算）。 */
private fun Offset.describeInPixels(): String =
    "(${oneDecimal(x)}, ${oneDecimal(y)})"

/** 保留一位小数（日志对齐用）。固定 `Locale.US`，避免小数点随系统语言变逗号。 */
private fun oneDecimal(value: Float): String = String.format(Locale.US, "%.1f", value)

/**
 * 面板上 1 像素对应的物理长度（毫米）。
 *
 * 依据：`SettingsTablet` 里面板声明 760 × 520 dp，实测物理尺寸 60.8 × 41.6 cm
 * （`LocalPhysicalLengthConverter`，1 dp = 0.8 mm），而 `TabletPanelDensity` 把 density
 * 覆盖成 1.0 —— 所以 **1 面板像素 = 1 dp = 0.8 mm**。
 * 面板尺寸改了这里必须一起改，否则日志里的毫米数是错的。
 */
private const val PANEL_MILLIMETERS_PER_PIXEL = 0.8f

/** 日志 tag：与项目其他日志同一个，`adb logcat -s SpaceTraveler` 就能一起看。 */
private const val TAG_POINTER_PROBE = "SpaceTraveler"
