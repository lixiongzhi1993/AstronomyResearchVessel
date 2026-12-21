package com.spacetraveler.warp

import kotlin.math.pow

/**
 * 跃迁 10 秒退出窗口期内的**目标信标**时间线（纯数据）。
 *
 * ## 为什么不是真天体
 *
 * 窗口语义是「剩余跃迁能量可启动短距传送」：飞船仍在高速跃迁，目标不可读清。
 * 真中心天体在窗口期保持隐藏；这里只给出一个从白像素放大到光斑的占位。
 *
 * ## 进度约定
 *
 * [progress] = 0 → 窗口刚开（亚像素白点）；1 → 窗口将尽（光斑）。
 * 半角与亮度都由进度派生，渲染层只读这两个数。
 *
 * @param progress 0..1；越界会被夹住
 */
data class WarpExitBeacon(
    val progress: Double,
) {

    init {
        require(progress.isFinite()) { "信标进度必须有限：$progress" }
    }

    /** 夹紧后的进度（0..1）。 */
    val clampedProgress: Double
        get() = progress.coerceIn(0.0, 1.0)

    /**
     * 信标半角（度）。
     *
     * 起点 [PIXEL_HALF_ANGLE_DEG] ≈ 一个像素量级；终点 [BLOB_HALF_ANGLE_DEG] 仍远小于
     * 到站 14°，读作「光斑」而不是「已到站的太阳」。
     */
    val halfAngleDegrees: Double
        get() {
            val t = eased(clampedProgress)
            return PIXEL_HALF_ANGLE_DEG + (BLOB_HALF_ANGLE_DEG - PIXEL_HALF_ANGLE_DEG) * t
        }

    /**
     * 顶点亮度倍率（0..1）。
     *
     * 起点略压暗，避免亚像素点在加法混合里爆成一团；终点满亮。
     */
    val brightness: Double
        get() {
            val t = eased(clampedProgress)
            return MIN_BRIGHTNESS + (1.0 - MIN_BRIGHTNESS) * t
        }

    companion object {

        /**
         * 由窗口剩余秒数构造信标。
         *
         * @param secondsLeft 窗口剩余（秒）；`null` / 非有限 → 进度 0
         * @param windowSeconds 窗口总长（秒），默认与 [WarpTransit.COUNTDOWN_SECONDS] 一致
         */
        fun fromWindowSecondsLeft(
            secondsLeft: Double?,
            windowSeconds: Double = WarpTransit.COUNTDOWN_SECONDS,
        ): WarpExitBeacon {
            if (secondsLeft == null || !secondsLeft.isFinite() || windowSeconds <= 0.0) {
                return WarpExitBeacon(0.0)
            }
            val elapsed = (windowSeconds - secondsLeft).coerceIn(0.0, windowSeconds)
            return WarpExitBeacon(elapsed / windowSeconds)
        }

        /** 起点半角（度）：约 1 px @ 23 px/°（见 sky-backdrop §3.4）。 */
        const val PIXEL_HALF_ANGLE_DEG = 0.022

        /** 终点半角（度）：可读光斑，仍远小于到站 14°。 */
        const val BLOB_HALF_ANGLE_DEG = 0.35

        /** 起点亮度下限：避免加法层把亚像素点洗成一片白。 */
        const val MIN_BRIGHTNESS = 0.35

        /** 缓入：前半段几乎不动，后半段拉开 —— 像「目标在靠近导航圈」。 */
        private fun eased(progress: Double): Double = progress.pow(1.6)
    }
}
