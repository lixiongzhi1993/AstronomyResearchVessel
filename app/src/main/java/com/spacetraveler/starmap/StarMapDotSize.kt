package com.spacetraveler.starmap

/**
 * 行星系以上光点的屏幕尺寸。
 *
 * 两件事分开：
 * - **星图缩放**改变像素尺寸：缩小到 1 像素后就不再画；放大到这颗点自己的上限后就停，
 *   再放大只拉开间距。质量越小，上限越接近 1 像素，所以小星系要放大到一定程度才出现。
 * - **摄像机远近**不改变看起来的大小。网格里的米半径按「眼睛到该点的距离 / 参考距离」放大，
 *   参考距离处 1 像素 = [StarMapPointCloud.SANDBOX_METERS_PER_PIXEL]。
 *   行星系的天体不走这里，世界尺寸在缩放停下后保持不变，靠近时按透视变大。
 */
object StarMapDotSize {

    /** 还画得出来的最小半径（像素）。再小就不放进点云。 */
    const val FLOOR_PIXELS: Double = 1.0

    /**
     * 质量最高的光点放大后的半径上限（像素）。
     *
     * 2.5：比 1 像素看得清，又不会变成上一版那种厘米级圆斑。
     * 质量更低的点，上限在 1 和这个数之间。
     */
    const val CAP_PIXELS: Double = 2.5

    /**
     * 标定「1 像素 = 1 毫米」时，眼睛到光点的距离（米）。
     *
     * 沙盘在身前大约 1 m、眼高约 1.5 m，斜距约 1.2 m。
     * 比这更近时，世界半径按比例缩小，屏幕上的像素数才不变。
     */
    const val REFERENCE_EYE_DISTANCE_M: Float = 1.2f

    /**
     * 这一档缩放下的半径（像素）。0 表示小于 1 像素，不画。
     *
     * @param zoom [StarMapScale.mapZoom]，开局为 1，放大后变大
     * @param grade 质量 0–1。0 的上限就是 1 像素，1 的上限是 [CAP_PIXELS]
     */
    fun pixels(zoom: Double, grade: Double): Double {
        val clampedGrade = grade.coerceIn(0.0, 1.0)
        val cap = FLOOR_PIXELS + (CAP_PIXELS - FLOOR_PIXELS) * clampedGrade
        val raw = cap * zoom / CAP_PIXELS
        if (raw < FLOOR_PIXELS) return 0.0
        return raw.coerceAtMost(cap)
    }

    /**
     * 把参考距离上的半径，换成当前眼距下保持同样像素数的世界半径倍数。
     *
     * @param eyeDistanceM 眼睛到这颗光点的距离（米）
     */
    fun distanceScale(eyeDistanceM: Float): Float {
        val safe = eyeDistanceM.coerceAtLeast(0.05f)
        return (safe / REFERENCE_EYE_DISTANCE_M).coerceIn(0.2f, 8f)
    }
}
