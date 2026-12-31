package com.spacetraveler.tablet

import com.spacetraveler.cockpit.CockpitControlDeck
import com.spacetraveler.cockpit.CockpitControlLayout
import com.spacetraveler.cockpit.CockpitStickMode
import com.spacetraveler.cockpit.controllerPitch
import com.spacetraveler.cockpit.leverTarget
import com.spacetraveler.cockpit.speedButton
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.interaction.PadFrame

/** Visible and stowed controls share the same mode, throttle gate, button animation and source ownership. */
internal class CabinControllers {
    val deck = CockpitControlDeck()
    var lever: Float? = null
        private set
    var pitch: Float? = null
        private set
    var yaw: Float? = null
        private set
    private var stowedInput = false

    fun prepare(frame: PadFrame, session: FlightSession?, dt: Float, now: Double) {
        if (frame.flightEnabled && session != null) {
            val tier = session.tier()
            frame.speedDown?.let {
                deck.syncIdleLever(session.throttleLever())
                deck.press(CockpitControlLayout.Panel.THROTTLE, it.speedButton(), tier, now)
            }
            frame.heldSpeed?.let { deck.hints.speedAttempt(it.speedButton(), tier, now) }
        }
        repeat(frame.cycles) { deck.cycleMode(now) }
        if (frame.cycles > 0) session?.noteManualInput()
        lever = frame.leverTarget(session?.throttleLever() ?: .5f, dt)
        val stick = frame.stick()
        pitch = stick?.let { controllerPitch(deck.stickMode, it.second) }
        yaw = stick?.first
    }

    fun stowed(
        control: FlightSession?, axes: CockpitStickAxes, dt: Float, now: Double,
    ): CockpitStickMode {
        val active = lever != null || pitch != null || deck.hasSpeedTarget
        if (control == null || (!active && !stowedInput)) {
            axes.release(control)
            return deck.stickMode
        }
        val result = deck.step(lever, pitch, yaw, control.tier(), control.throttleLever(), now, dt)
        axes.write(control, result.channels)
        if (result.manualThrottle || stowedInput) {
            control.setCockpitThrottleLever(result.lever, result.speedLever)
            if (result.manualThrottle) control.noteManualThrottleInput()
        }
        stowedInput = active
        return deck.stickMode
    }
}
