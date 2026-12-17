package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever.DOWNSHIFT_ZONE_END as MIN
import com.spacetraveler.drive.ThrottleLever.TRAVEL_ZONE_END as MAX
import com.spacetraveler.drive.ThrottleStroke

/** 正常行程与机械卡位之间的交接。 */
internal object ThrottleTravel {

    /** 只在正常行程内限速。到边界后才把越界意图交给机械闸，出档也先回边界。 */
    fun follow(current: Float, hand: Float, deltaSeconds: Float): Float {
        if (!hand.isFinite() || !deltaSeconds.isFinite() || deltaSeconds <= 0f) return current
        val target = hand.coerceIn(0f, 1f)
        if (current > MAX) return target.coerceAtLeast(MAX)
        if (current < MIN) return target.coerceAtMost(MIN)
        if (current == MAX && target > MAX || current == MIN && target < MIN) return target

        return ThrottleStroke.advance(current, target.coerceIn(MIN, MAX), deltaSeconds)
    }
}
