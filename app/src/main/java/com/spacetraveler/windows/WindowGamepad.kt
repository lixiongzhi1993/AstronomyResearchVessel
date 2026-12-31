package com.spacetraveler.windows

import com.spacetraveler.interaction.PadFrame

/** MENU is on the left handset. The Android event has no hand field, so require a current left pose too. */
internal class WindowGamepad {
    private var lastLeft: Long? = null
    private var first: Long? = null
    private var lastDown: Long? = null
    private var waitForNeutral = true
    private val stream = SpatialPadStream()

    var target: String? = null
        private set
    var enabled = false
        private set

    /** Moving to a different window never transfers held buttons or half a double click. */
    fun focus(next: String?, send: (String, SpatialPad) -> Unit) {
        if (target == next) return
        target?.takeIf { enabled }?.let { send(it, SpatialPad.NONE) }
        target = next
        enabled = false
        first = null
        lastLeft = null
        lastDown = null
        waitForNeutral = true
        stream.reset()
    }

    /** A paired receiver acknowledges the real mode. Do not change the label on an unconfirmed request. */
    fun mode(active: Boolean, send: (String, SpatialPad) -> Unit) {
        val owner = target ?: return
        if (enabled == active) return
        if (enabled) send(owner, SpatialPad.NONE)
        enabled = active
        waitForNeutral = true
        first = null
        stream.reset()
    }

    fun menu(down: Long, now: Long): Boolean {
        if (target == null || lastLeft?.let { now - it in 0L..250L } != true || now - down !in 0L..750L) {
            first = null
            return false
        }
        if (lastDown?.let { down <= it } == true) return false
        lastDown = down
        val previous = first
        if (previous == null || down - previous > 460L) {
            first = down
            return false
        }
        if (down - previous < 55L) return false
        first = null
        return true
    }

    fun sample(pads: PadFrame, now: Long, send: (String, SpatialPad) -> Unit) {
        val owner = target ?: return
        if (pads.left != null && !pads.flightEnabled) lastLeft = now else {
            first = null
            lastLeft = null
        }
        if (!enabled) return
        val next = SpatialPad.from(pads)
        if (!next.connected) waitForNeutral = true
        if (next.connected && waitForNeutral) {
            if (!next.neutral) return
            waitForNeutral = false
        }
        val grips = next.buttons and 0x30 == 0x30
        val pad = if (grips) next.copy(buttons = (next.buttons and 0x30.inv()) or 0x80) else next
        if (stream.offer(pad, now)) send(owner, pad)
    }

    /** T-TEST Perf 诊断仅查看目标和档位，不含程序名及输入值。 */
    fun status() = "owner=${target != null} game=$enabled left=${lastLeft != null}"
}

/** Only describe the next confirmed mode. The gesture is always a double press. */
internal fun menuLabel(gamepadMode: Boolean, english: Boolean): String = when {
    english && gamepadMode -> "Double press: VR mode"
    english -> "Double press: game mode"
    gamepadMode -> "双击切换:VR模式"
    else -> "双击切换:游戏模式"
}
