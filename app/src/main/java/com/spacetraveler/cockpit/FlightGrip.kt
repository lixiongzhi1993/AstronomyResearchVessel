package com.spacetraveler.cockpit

import com.spacetraveler.interaction.GrabCatalog

/** 两手各占一杆。已抓住的手先续持，只有空手才能申请另一杆。 */
internal object FlightGrip {
    fun select(held: String?, hit: String?, otherHeld: String?, owner: String?, fist: Boolean): String? {
        if (!fist) return null
        if (held != null) return held
        if (hit != GrabCatalog.throttleLever.id && hit != GrabCatalog.joystickLever.id) return null
        if (hit == otherHeld) return null
        // 帧首快照必须对应另一只手仍在操作的杆，不能借用其他模块或底座的占用。
        return hit.takeIf { owner == null || owner == otherHeld }
    }
}
