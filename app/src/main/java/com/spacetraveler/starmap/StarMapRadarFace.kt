package com.spacetraveler.starmap

/**
 * 桌面雷达屏的**像素配方**（纯 Kotlin，不碰 `android.graphics`，可在 JVM 上锁）。
 *
 * ## 为什么自己画像素，而不是让 Tripo 出图
 *
 * 桌面要求是「绿色雷达屏 + 白色同心圆 + 十字坐标轴」。Tripo 的贴图是 AI 画的：
 * 同心圆容易糊、圆心容易偏、环距不等 —— 这三条都没法用数值验收。程序化画则每一条
 * 都是这里的常量，改一个数就改一张图（也能被单测锁住）。
 *
 * ## 坐标系
 *
 * 生成的是**正方形 ARGB 位图**，`x/y` 为像素坐标、左上角为 0；雷达圆心在图像中心。
 * 贴到圆盘网格上时，圆盘的 UV 必须按「圆心 = (0.5, 0.5)」铺，否则环会偏心。
 *
 * @param sizePx 位图边长（像素）。512 足够：桌面上这块屏直径约 0.68 m，
 *   在 1 m 外约 700 px，512 的环线不会看出来锯齿
 * @param ringCount 同心圆道数（不含外框）
 * @param backgroundArgb 底色（深绿）
 * @param lineArgb 环线 / 十字轴颜色（近白）
 */
data class RadarFaceStyle(
    val sizePx: Int = 512,
    val ringCount: Int = 4,
    val backgroundArgb: Int = 0xFF0C2A18.toInt(),
    val lineArgb: Int = 0xFFE9FFF3.toInt(),
)

/**
 * 画一张雷达屏：深绿底 + [RadarFaceStyle.ringCount] 道白色同心圆 + 十字坐标轴。
 *
 * 逐像素算「到圆心的距离」与「到十字轴的距离」，按线宽做 1 px 抗锯齿；
 * 不做扫描线动画、不做渐变 —— 那些在 0.68 m 的桌面上看不出来，只会让验收变模糊。
 *
 * @return 长度 = `sizePx * sizePx` 的 ARGB 像素，按行优先（y 外层、x 内层）
 */
fun radarFaceArgb(style: RadarFaceStyle): IntArray {
    require(style.sizePx > 16) { "雷达屏位图边长太小：${style.sizePx}" }
    require(style.ringCount in 1..8) { "同心圆道数超出范围：${style.ringCount}" }
    val size = style.sizePx
    val pixels = IntArray(size * size)
    val center = (size - 1) / 2.0
    // 可用半径留 2% 边距，最外圈环之外还能看到一点底色（否则圆盘边缘像被裁掉）
    val radiusPx = center * 0.98
    // 线宽：屏幕上的环线约 3 mm（0.68 m 直径屏的 1/226），换算到 512 px 约 2.3 px
    val halfLinePx = maxOf(1.0, size * 0.0045)
    // 抗锯齿带宽：1 个像素
    val edgePx = 1.0
    for (y in 0 until size) {
        for (x in 0 until size) {
            val dx = x - center
            val dy = y - center
            val distance = kotlin.math.sqrt(dx * dx + dy * dy)
            // 十字轴：到两条轴线的距离取较小者（轴只在屏内，不超出圆盘）
            val axisDistance = minOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
            var cover = 0.0
            if (distance <= radiusPx + halfLinePx) {
                for (index in 1..style.ringCount) {
                    val ringRadius = radiusPx * index / style.ringCount
                    cover = maxOf(cover, coverage(kotlin.math.abs(distance - ringRadius), halfLinePx, edgePx))
                }
                cover = maxOf(cover, coverage(axisDistance, halfLinePx, edgePx))
            }
            pixels[y * size + x] = if (cover <= 0.0) {
                style.backgroundArgb
            } else {
                blend(style.backgroundArgb, style.lineArgb, cover.coerceIn(0.0, 1.0))
            }
        }
    }
    return pixels
}

/**
 * 一个距离上的覆盖率：`0` = 完全在带外，`1` = 完全在带内，中间按 [edgePx] 线性过渡。
 *
 * @param distance 到目标线的距离（像素）
 * @param halfWidthPx 带的一半宽度（像素）
 * @param edgePx 过渡带宽（像素）；0 = 硬边
 */
private fun coverage(distance: Double, halfWidthPx: Double, edgePx: Double): Double {
    if (edgePx <= 0.0) return if (distance <= halfWidthPx) 1.0 else 0.0
    return ((halfWidthPx + edgePx - distance) / edgePx).coerceIn(0.0, 1.0)
}

/**
 * 按覆盖率把线色叠在底色上（ARGB 逐通道线性插值，alpha 保持不透明）。
 *
 * @param base 底色 ARGB
 * @param line 线色 ARGB
 * @param cover 覆盖率 0..1
 */
private fun blend(base: Int, line: Int, cover: Double): Int {
    val inverse = 1.0 - cover
    val r = ((line shr 16 and 0xFF) * cover + (base shr 16 and 0xFF) * inverse).toInt()
    val g = ((line shr 8 and 0xFF) * cover + (base shr 8 and 0xFF) * inverse).toInt()
    val b = ((line and 0xFF) * cover + (base and 0xFF) * inverse).toInt()
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
