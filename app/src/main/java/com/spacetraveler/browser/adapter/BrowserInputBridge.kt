package com.spacetraveler.browser.adapter

import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * 把窗口里的**手指事件**转成网页引擎认的 `MotionEvent`。
 *
 * ## 为什么必须自己搬
 *
 * 网页是画在 3D 四边形上的纹理（见 `BrowserQuadRig`），它不在 Compose 的命中树里：
 * 平台不会把"你点了这块面"变成"网页收到一次点击"。所以要在四边形前面铺一层透明的
 * Compose 区域接住手指，再**换算成视口像素坐标**喂给 Gecko 的 `PanZoomController`。
 *
 * 换算是一步线性缩放（四边形铺满这块区域，见 [mapToViewport]）：
 *
 * ```
 * 视口像素 x = 本地 x / 区域宽 × 视口宽
 * 视口像素 y = 本地 y / 区域高 × 视口高
 * ```
 *
 * ## 交出去的是「手指」语义，不是「点击」语义
 *
 * 不自己判 tap / 长按 / 拖拽：那三件事网页自己有一套（链接按下态、长按选字、
 * 惯性滚动都由引擎的 `PanZoomController` 处理）。这里只如实转发 `DOWN → MOVE* → UP`，
 * 所以网页里的滚动、点链接、拖滚动条的行为与真浏览器一致。
 *
 * ## 已知边界
 *
 * - **只转发单指**：双指缩放没有实现（要在 Compose 侧重建 `ACTION_POINTER_DOWN`
 *   与指针 id 映射，而这块屏的常规操作是单指）。需要缩放时由页面自己的 CSS 视口解决。
 * - 每次手势结束强制补一个 `ACTION_CANCEL`：窗口被隐藏 / 组合被拆时手指不会正常抬起，
 *   不补的话网页会停在"按着"的状态，之后所有点击都变成拖拽。
 *
 * @param engine 网页引擎（取 `PanZoomController` 与视口尺寸）
 * @param viewportWidthProvider 当前视口宽（像素）—— 用 lambda 而不是值，
 *   窗口缩放后不用重建 `pointerInput`
 * @param viewportHeightProvider 当前视口高（像素）
 */
fun Modifier.browserTouchInput(
    engine: GeckoBrowserEngine,
    viewportWidthProvider: () -> Int,
    viewportHeightProvider: () -> Int,
): Modifier =
    this.pointerInput(engine) {
        // 这块 Compose 区域的像素尺寸（`pointerInput` 里就是当前节点的尺寸）。
        val areaWidthPx = size.width.toFloat().coerceAtLeast(1f)
        val areaHeightPx = size.height.toFloat().coerceAtLeast(1f)
        val controller = engine.panZoomController() ?: run {
            Log.w(TAG, "BROWSER: 拿不到 PanZoomController，触摸不转发")
            return@pointerInput
        }
        val downTimeHolder = LongArray(1)

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val downTime = SystemClock.uptimeMillis()
            downTimeHolder[0] = downTime
            down.consume()
            send(
                controller,
                MotionEvent.ACTION_DOWN,
                mapToViewport(down.position, areaWidthPx, areaHeightPx, viewportWidthProvider, viewportHeightProvider),
                downTime,
                downTime,
            )

            var lastX = down.position.x
            var lastY = down.position.y
            var fingersDown = true
            while (fingersDown) {
                val event =
                    awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null) {
                    // 指针被别处消费掉了（例如窗口开始拖动）：按取消处理，别让网页卡在按下态。
                    sendCancel(controller, downTime, lastX, lastY, areaWidthPx, areaHeightPx, viewportWidthProvider, viewportHeightProvider)
                    fingersDown = false
                    break
                }
                val position = change.position
                val now = SystemClock.uptimeMillis()
                val action =
                    if (change.pressed) {
                        MotionEvent.ACTION_MOVE
                    } else {
                        MotionEvent.ACTION_UP
                    }
                send(
                    controller,
                    action,
                    mapToViewport(position, areaWidthPx, areaHeightPx, viewportWidthProvider, viewportHeightProvider),
                    downTime,
                    now,
                )
                change.consume()
                lastX = position.x
                lastY = position.y
                if (!change.pressed) fingersDown = false
            }
        }
    }

/**
 * 本地坐标 → 视口像素坐标。
 *
 * 夹到 `[0, 视口-1]`：手指滑出四边形时坐标会是负数或超出视口，不夹住会让 Gecko
 * 收到越界点（在部分页面上表现为"点了一下页面外"而丢失点击）。
 */
private fun mapToViewport(
    local: Offset,
    areaWidthPx: Float,
    areaHeightPx: Float,
    viewportWidthProvider: () -> Int,
    viewportHeightProvider: () -> Int,
): Offset {
    val viewportWidth = viewportWidthProvider().toFloat().coerceAtLeast(1f)
    val viewportHeight = viewportHeightProvider().toFloat().coerceAtLeast(1f)
    val x = (local.x / areaWidthPx * viewportWidth).coerceIn(0f, viewportWidth - 1f)
    val y = (local.y / areaHeightPx * viewportHeight).coerceIn(0f, viewportHeight - 1f)
    return Offset(x, y)
}

/** 发一个单点事件；失败只记日志（引擎可能已关闭）。 */
private fun send(
    controller: org.mozilla.geckoview.PanZoomController,
    action: Int,
    position: Offset,
    downTime: Long,
    eventTime: Long,
) {
    val event =
        MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            position.x,
            position.y,
            // `ACTION_DOWN` 必须是主按钮：Gecko 用 metaState 判断是不是"触摸"而不是鼠标。
            0,
        )
    runCatching { controller.onTouchEvent(event) }
        .onFailure { Log.w(TAG, "BROWSER: 转发触摸失败 -> ${it.message}") }
    event.recycle()
}

/** 手势被中断：补一个 CANCEL，把网页从"按着"里放出来。 */
private fun sendCancel(
    controller: org.mozilla.geckoview.PanZoomController,
    downTime: Long,
    lastLocalX: Float,
    lastLocalY: Float,
    areaWidthPx: Float,
    areaHeightPx: Float,
    viewportWidthProvider: () -> Int,
    viewportHeightProvider: () -> Int,
) {
    send(
        controller,
        MotionEvent.ACTION_CANCEL,
        mapToViewport(
            Offset(lastLocalX, lastLocalY),
            areaWidthPx,
            areaHeightPx,
            viewportWidthProvider,
            viewportHeightProvider,
        ),
        downTime,
        SystemClock.uptimeMillis(),
    )
}

private const val TAG = "SpaceTraveler"
