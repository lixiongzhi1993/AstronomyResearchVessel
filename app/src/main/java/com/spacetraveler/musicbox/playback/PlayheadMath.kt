package com.spacetraveler.musicbox.playback

import kotlin.math.PI

/** 球心平移坐标，+X 为零经度，向 +Z 增加经度。绕 +Y 正向自转时经度减小。 */
object PlayheadMath {

    /** 一整圈（弧度）。 */
    const val TWO_PI: Float = (2.0 * PI).toFloat()

    /** 把角度归一化到 `[0, 2π)`。 */
    fun wrapLongitude(radians: Float): Float {
        val wrapped = radians % TWO_PI
        return if (wrapped < 0f) wrapped + TWO_PI else wrapped
    }

    /**
     * 播放进度（`0..1`）。
     *
     * @param audioFraction 平台音频进度；`null` / 非有限值 / 越界都按 0 处理
     */
    fun progressOf(audioFraction: Float?): Float {
        val value = audioFraction ?: return 0f
        if (!value.isFinite()) return 0f
        return value.coerceIn(0f, 1f)
    }

    // 网格沿递增经度铺设，从随自转移动的前沿回铺到固定铃底，恰好扫过已播区域。
    fun fillStartLongitudeRad(bellLongitudeRad: Float, progress: Float): Float =
        wrapLongitude(bellLongitudeRad - fillSweepRad(progress))

    /** 进度填色的扫角（弧度）= `2π · p`。 */
    fun fillSweepRad(progress: Float): Float = TWO_PI * progress.coerceIn(0f, 1f)
}
