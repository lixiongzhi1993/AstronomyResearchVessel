package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import kotlin.math.cos
import kotlin.math.PI

/** 门槛处仅震动，真正越过门槛才点亮相应横条。 */
object ThrottleFeedback {
    enum class Bar { FRONT, REAR }

    fun bar(lever: Float, tier: ThrottleTier): Bar? = when {
        ThrottleLever.isOverdrive(lever) -> Bar.FRONT
        ThrottleLever.isDownshiftRequested(tier, lever) -> Bar.REAR
        else -> null
    }

    fun brightness(elapsed: Double): Float =
        (0.55 + 0.45 * cos(2.0 * PI * elapsed / 1.6)).toFloat()

    /** 近场小音量，最后 40 cm 平滑衰减到静音。 */
    fun gain(distanceM: Float): Float {
        if (!distanceM.isFinite() || distanceM >= 1f) return 0f
        val t = ((1f - distanceM) / 0.4f).coerceIn(0f, 1f)
        return 0.065f * t * t * (3f - 2f * t)
    }
}
