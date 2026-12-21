package com.spacetraveler.drive

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.sqrt

/**
 * 实体推杆的纵向响应。用实际速度反算所在刻度，再沿刻度追杆。
 * 这样非线性速度曲线也能按规定时间走完，松手、换档或限速后不残留一份过期速度。
 */
data class ThrottleStroke(val tier: ThrottleTier, val band: SpeedBand, val target: Float) {
    fun speedAfter(currentKmPerSecond: Double, deltaSeconds: Float): Double {
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0f) return currentKmPerSecond
        val start = timeAtSpeed(currentKmPerSecond)
        val goal = seconds(target.coerceIn(MIN, MAX).toDouble())
        val next = move(start, goal, deltaSeconds * SPEED_RATIO)
        // 这里保留 Double。每帧把反算出的速度位置舍入为 Float 会累积误差，影响抵达时刻。
        if (tier.isJump) {
            val travel = (positionAtTime(next) - MIN) / (MAX.toDouble() - MIN)
            return ThrottleLever.forwardAt(tier, band, travel.coerceIn(0.0, 1.0))
        }
        return if (next < 0) ThrottleLever.reverseAt(tier, band, -next / REAR_SECONDS)
        else ThrottleLever.forwardAt(tier, band, next / FRONT_SECONDS)
    }

    /** 与 ThrottleLever 的三种曲线成对。反向换算只用于实际速度，机械卡位始终读实体杆。 */
    private fun timeAtSpeed(speed: Double): Double {
        if (speed >= band.max) return FRONT_SECONDS
        if (tier.isJump) {
            if (speed <= 0.0) return -REAR_SECONDS
            val travel = if (band.min <= 0) sqrt(speed / band.max)
            else ln1p(speed / band.max * (band.ratio - 1.0)) / ln(band.ratio)
            return seconds(MIN + (MAX.toDouble() - MIN) * travel)
        }
        if (speed == 0.0) return 0.0
        val reverse = speed < 0.0
        val limit = if (reverse) ThrottleLever.reverseLimit(tier, band) else band.max
        val magnitude = abs(speed).coerceAtMost(limit)
        val fraction = when {
            band.min > 0 && band.min < limit -> ln(magnitude / band.min) / ln(limit / band.min)
            reverse -> magnitude / limit
            else -> sqrt(magnitude / limit)
        }.coerceIn(0.0, 1.0)
        return if (reverse) -fraction * REAR_SECONDS else fraction * FRONT_SECONDS
    }

    companion object {
        private const val MIN = ThrottleLever.DOWNSHIFT_ZONE_END
        private const val CENTER = ThrottleLever.ZERO_SPEED_POSITION
        private const val MAX = ThrottleLever.TRAVEL_ZONE_END
        internal const val REAR_SECONDS = 2.0
        internal const val FRONT_SECONDS = 4.0
        private const val FULL_SECONDS = REAR_SECONDS + FRONT_SECONDS
        // 给跨过后退区的 2 秒留半秒余量。只按行程限速，不锁定当前档的绝对速度。
        private const val FULL_LAG_SECONDS = 2.5
        private const val SPEED_RATIO = FULL_SECONDS / (FULL_SECONDS + FULL_LAG_SECONDS)

        /** -1 = Min，0 = 机械中位，+1 = Max。 */
        fun position(fraction: Float): Float = positionAtFraction(fraction.toDouble()).toFloat()

        private fun positionAtFraction(fraction: Double): Double = when {
            fraction <= -1.0 -> MIN.toDouble()
            fraction >= 1.0 -> MAX.toDouble()
            fraction < 0 -> CENTER + fraction * (CENTER.toDouble() - MIN)
            else -> CENTER + fraction * (MAX.toDouble() - CENTER)
        }

        private fun positionAtTime(time: Double) =
            positionAtFraction(time / if (time < 0) REAR_SECONDS else FRONT_SECONDS)

        /** 用距中位的有符号行程时间表示位置，跨中位时不丢掉本帧剩下的时间。 */
        private fun seconds(lever: Double): Double = if (lever < CENTER) {
            (lever - CENTER) / (CENTER.toDouble() - MIN) * REAR_SECONDS
        } else {
            (lever - CENTER) / (MAX.toDouble() - CENTER) * FRONT_SECONDS
        }

        fun advance(current: Float, goal: Float, dt: Float): Float {
            if (!dt.isFinite() || dt <= 0f) return current
            return positionAtTime(move(seconds(current.toDouble()), seconds(goal.toDouble()), dt.toDouble())).toFloat()
        }

        private fun move(start: Double, goal: Double, dt: Double): Double {
            val distance = goal - start
            // 消除数百帧浮点累积误差，避免卡位晚一帧或中位误出反推。
            if (abs(distance) <= dt + 0.0001) return goal
            val next = start + if (distance > 0f) dt else -dt
            if (abs(next) < 0.0001) return 0.0
            return next
        }
    }
}
