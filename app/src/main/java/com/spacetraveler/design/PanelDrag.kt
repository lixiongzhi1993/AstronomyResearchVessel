package com.spacetraveler.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

/**
 * 面板内**自己实现的拖拽手势**：不依赖平台的 `touchSlop`。
 *
 * ## 为什么不能用 `detectDragGestures`
 *
 * `detectDragGestures` 用 `PointerInputScope.viewConfiguration.touchSlop` 做起拖门槛，
 * 而这个值来自设备级 `android.view.ViewConfiguration.getScaledTouchSlop()`（**设备像素**）：
 *
 * | 环节 | 实测 / 来源 |
 * | --- | --- |
 * | 设备密度 | 320 dpi → 2.0 |
 * | 基准 slop | **32 dp**（AOSP 是 8 dp，这台 PICO 是 4 倍；由 64 ÷ 2.0 反推） |
 * | 算出来的 slop | **64 px（设备像素）** |
 * | Compose 怎么用它 | **当面板 px 直接用**（`SuspendingPointerInputModifierNodeImpl` 从 `LayoutNode` 取，不做换算） |
 * | 面板 1 px 的物理长度 | 0.8 mm（760 px = 60.8 cm） |
 * | 结论 | 起拖门槛 = **51.2 mm ≈ 5.1 cm**，约是手机的 40 倍 |
 *
 * 后果（2026-11-01 实测）：116 px 的轮盘**半径只有 58 px < slop 64 px**，
 * 盘内任何位置起拖都不可能触发 —— 6 次轮盘拖拽全部 `越过slop=否`。
 *
 * `LocalViewConfiguration` 是**无效**的替代方案：全部 8 个 Compose jar（5919 个 class）
 * 里**没有任何类读取它**，手势只认 `LayoutNode`（owner 级）那一个。
 *
 * 所以门槛只能由我们自己给，单位是**面板像素**，不随设备变化。
 *
 * ## 语义
 *
 * - **按下即消费**：父子两侧都不会再把这次手势当成滚动（面板里的滑块 / 轮盘不该滚页面）；
 * - 位移没到 [thresholdPx] 就当**轻点**，不产生任何回调（`onEnd` 也不会调）；
 * - 越过门槛后：先回调一次 [onStart]，之后每个 move 用**绝对坐标**回调 [onMove]。
 *
 * 绝对坐标是关键：`change.position` 是权威值，而"上一帧值 + 本帧增量"在低帧率面板上
 * （实测约 12 Hz）会把一帧内的多个 move 全部折叠掉，表现就是"手柄跟不上手指"。
 *
 * @param thresholdPx 起拖门槛（面板像素）。默认 [PANEL_DRAG_THRESHOLD_PX]
 * @param onDown 按下即回调（**不等门槛**）。用于"按住就开始预览"这类即时反馈
 * @param onStart 首次越过门槛（此调用前已确认按下，光标尚未产生位移）
 * @param onMove 越门槛之后的每个移动事件，参数是**当前绝对坐标**（面板像素）
 * @param onEnd 抬起（仅在真正进入过拖动后调用）
 * @param onCancel 指针消失（仅在真正进入过拖动后调用）
 * @param onRelease 本次手势结束（抬起或指针消失，**含轻点**）。用于收掉 [onDown] 开的临时状态
 */
suspend fun PointerInputScope.detectPanelDrag(
    thresholdPx: Float = PANEL_DRAG_THRESHOLD_PX,
    onDown: () -> Unit = {},
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    onRelease: () -> Unit = {},
) {
    awaitEachGesture {
        // `requireUnconsumed = false`：已经有控件消费了这次按下也要接（否则嵌套时收不到）
        val down = awaitFirstDown(requireUnconsumed = false)
        // 立刻消费：声明"这次手势归我"，父级的滚动就不该再抢
        down.consume()
        onDown()

        /** 是否已经越过门槛（进入真正的拖动）。 */
        var dragging = false

        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                if (dragging) onCancel()
                // 轻点 / 取消都要收掉 `onDown` 开的临时状态，否则预览圆会一直留在画面上
                onRelease()
                return@awaitEachGesture
            }
            if (!change.pressed) {
                if (dragging) onEnd()
                onRelease()
                return@awaitEachGesture
            }
            if (!dragging) {
                val travelledPx = (change.position - down.position).getDistance()
                if (travelledPx < thresholdPx) {
                    change.consume()
                    continue
                }
                dragging = true
                onStart(down.position)
            }
            change.consume()
            onMove(change.position)
        }
    }
}

/**
 * 竖直滚动，**自己实现**：与 [detectPanelDrag] 一样绕开平台 `touchSlop`。
 *
 * 为什么不直接用 `Modifier.verticalScroll`：它走 `scrollable`，门槛同样是那 64 px，
 * 于是"上下滑一下"要手指走 5.1 cm 才开始滚（实测 15:12–15:13 那段日志里滚动的起拖也一样慢）。
 *
 * ## 与子控件的分工
 *
 * `awaitFirstDown(requireUnconsumed = true)`：**子控件已经消费的按下就不滚**
 * （轮盘 / 滑块在按下时就消费了）。Main pass 由内向外分发，所以子控件先看到按下。
 *
 * ## 与平台版的两点差异（有意为之）
 *
 * 1. **没有惯性甩动**：面板只有几十厘米、内容只有一两屏，甩动的收益小于复杂度；
 * 2. 门槛前的那 [PANEL_DRAG_THRESHOLD_PX]（≈3.2 mm）位移会丢失，不做补偿。
 *
 * @param state 滚动状态（调用方持有，跨重组稳定）
 */
fun Modifier.panelVerticalScroll(state: ScrollState): Modifier =
    this.pointerInput(state) {
        awaitEachGesture {
            // 子控件（轮盘 / 滑块）按下就消费，这里自动跳过它们
            val down = awaitFirstDown(requireUnconsumed = true)

            /** 是否已经开始滚动。 */
            var started = false

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (!change.pressed) return@awaitEachGesture
                val travelled = change.position - down.position
                if (!started) {
                    if (abs(travelled.y) < PANEL_DRAG_THRESHOLD_PX) continue
                    // 横向主导的手势不抢（面板里没有横滑手势，但宁可不动也不要误动）
                    if (abs(travelled.y) < abs(travelled.x)) return@awaitEachGesture
                    started = true
                }
                change.consume()
                // 用 dispatchRawDelta 而不是 suspend 的 scrollBy：这是非挂起路径，
                // 可以在 awaitPointerEventScope 里直接施加位移，不打断事件分发。
                state.dispatchRawDelta(-change.positionChange().y)
            }
        }
    }

/**
 * 面板内控件统一的起拖门槛（面板像素）。
 *
 * 4 px = **3.2 mm**（1 px = 0.8 mm）：约为手机上 8 dp（≈1.3 mm）的 2.5 倍。
 * 取 2.5 倍而不是照抄手机，是因为面板像素本身就是离散的（1 px 就 0.8 mm），
 * 门槛再小于 3 px 就只剩 2–3 个采样点，会变成"抖一下就算拖拽"。
 *
 * 实测依据：改之前是 64 px（51.2 mm）。4 px 让 116 px 的轮盘在盘内就能起拖。
 */
const val PANEL_DRAG_THRESHOLD_PX = 4f
