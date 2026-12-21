package com.spacetraveler.tablet.flight

import com.spacetraveler.flight.PadDeflection

/**
 * 控件几何：**像素 → 归一化值**的换算。
 *
 * ## 为什么单独抽出来
 *
 * 这一段是"手指在哪 ⇒ 输入多少"的全部数学，也是最容易写错的一段（y 轴翻不翻、
 * 半径用宽还是高、夹不夹到圆内）。放在 Composable 里就只能靠眼睛验；
 * 抽成纯函数之后可以在 JVM 单测里固定输入复现。
 *
 * 这个文件**不 import 任何 Compose 类型**（不用 `Offset` / `Size`），
 * 只用基本类型，所以单测不需要 Android 或 Compose 运行环境。
 */
object ControlGeometry {

    /**
     * 轮盘：把指针像素坐标换算成归一化位移。
     *
     * @param pointX 指针 x（像素，控件左上角为 0）
     * @param pointY 指针 y（像素，**屏幕坐标：向下为正**）
     * @param widthPx 控件宽（像素）
     * @param heightPx 控件高（像素）
     * @return 归一化位移，`y` 已翻成**向上为正**，模长夹到 1 以内
     */
    fun padDeflectionFromPixels(
        pointX: Float,
        pointY: Float,
        widthPx: Float,
        heightPx: Float,
    ): PadDeflection {
        if (widthPx <= 0f || heightPx <= 0f) return PadDeflection.CENTER
        val centerX = widthPx / 2f
        val centerY = heightPx / 2f
        // 半径取短边的一半：盘面按正方形画，但测量值可能是非方形的（布局挤压）
        val radiusPx = minOf(centerX, centerY)
        if (radiusPx <= 0f) return PadDeflection.CENTER
        var nx = (pointX - centerX) / radiusPx
        // 屏幕 y 向下、输入 y 向上，所以取负
        var ny = -(pointY - centerY) / radiusPx
        val magnitude = kotlin.math.sqrt(nx * nx + ny * ny)
        if (magnitude > 1f) {
            nx /= magnitude
            ny /= magnitude
        }
        return PadDeflection(nx, ny)
    }

    /**
     * 纵向滑块：指针像素 → `0..1`，**0 在底部**（往上推 = 更大的值）。
     *
     * @param pointY 指针 y（像素，屏幕坐标）
     * @param heightPx 控件高（像素）
     */
    fun verticalPositionFromPixels(pointY: Float, heightPx: Float): Float {
        if (heightPx <= 0f) return 0f
        return (1f - pointY / heightPx).coerceIn(0f, 1f)
    }

    /**
     * 横向滑块：指针像素 → `0..1`，0 在左。
     *
     * @param pointX 指针 x（像素）
     * @param widthPx 控件宽（像素）
     */
    fun horizontalPositionFromPixels(pointX: Float, widthPx: Float): Float {
        if (widthPx <= 0f) return 0f
        return (pointX / widthPx).coerceIn(0f, 1f)
    }

    /**
     * 位置 → 手柄像素 y（纵向滑块）。
     *
     * @param position `0..1`
     * @param heightPx 控件高（像素）
     */
    fun verticalPixelOf(position: Float, heightPx: Float): Float = (1f - position) * heightPx

    /**
     * 位置 → 手柄像素 x（横向滑块）。
     *
     * @param position `0..1`
     * @param widthPx 控件宽（像素）
     */
    fun horizontalPixelOf(position: Float, widthPx: Float): Float = position * widthPx
}
