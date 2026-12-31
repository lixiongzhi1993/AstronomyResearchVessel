package com.spacetraveler.tablet

import com.spacetraveler.cockpit.CockpitStickMode
import com.spacetraveler.cockpit.ControlHint
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.interaction.ControllerActions
import com.spacetraveler.interaction.PadReading
import org.junit.Assert.*
import org.junit.Test

/** 走双手快照、宿主、面板、机械闸、飞行会话整条收起驾驶台路径。 */
class CabinControllerShortcutsTest {
    private val controllers = CabinControllers()
    private val axes = CockpitStickAxes()
    private val session = FlightSession()
    private var now = 1.0
    private val input = ControllerActions { (now * 1e9).toLong() }
    private val hints = controllers.deck.hints

    private fun advance(
        count: Int = 1, left: PadReading = PadReading(), right: PadReading = PadReading(), desktop: Boolean = false,
    ) {
        repeat(count) {
            now += .02
            input.accept(left, right)
            val frame = input.take(true, true, false, desktop)
            controllers.prepare(frame, session, .02f, now)
            if (!desktop) controllers.stowed(session, axes, .02f, now)
        }
    }

    @Test fun allThreeTapsDriveTheFullTravelAndReportManualOwnershipWhileStowed() {
        session.setThrottleLever(.14f)
        val epoch = session.manualInputEpoch()
        advance(left = PadReading(yPressed = true))
        assertEquals(.158f, session.throttleLever(), .0001f)
        assertTrue(session.manualThrottleSince(epoch))
        advance(65)
        assertEquals(ThrottleLever.TRAVEL_ZONE_END, session.throttleLever(), .0001f)
        advance(left = PadReading(xPressed = true))
        advance(65)
        assertEquals(ThrottleLever.DOWNSHIFT_ZONE_END, session.throttleLever(), .0001f)
        advance(right = PadReading(bPressed = true))
        advance(65)
        assertEquals(.5f, session.throttleLever(), .0001f)
        assertFalse(controllers.deck.hasSpeedTarget)
        assertNull(hints.throttle(now))
    }

    @Test fun holdingMaxCannotRestartAfterManualInterruption() {
        val held = PadReading(yPressed = true)
        advance(8, held)
        val moving = session.throttleLever()
        advance(18, held.copy(y = -1f))
        val cancelled = session.throttleLever()
        assertTrue(cancelled < moving)
        assertFalse(controllers.deck.hasSpeedTarget)
        advance(100, held)
        assertEquals(cancelled, session.throttleLever(), .0001f)
        advance()
        advance(65, held)
        assertEquals(ThrottleLever.TRAVEL_ZONE_END, session.throttleLever(), .0001f)
    }

    @Test fun heldBAndXAxisHaveIndependentRefreshAndNoThrottleOwnershipInJump() {
        session.setTier(ThrottleTier.JUMP_STELLAR)
        session.setThrottleLever(.63f)
        val epoch = session.manualInputEpoch()
        val held = PadReading(bPressed = true, x = .8f)
        advance(360, right = held)
        assertEquals(ControlHint.JUMP_ZERO, hints.throttle(now))
        assertEquals(ControlHint.JUMP_TURN, hints.stick(now))
        assertFalse(session.manualThrottleSince(epoch))
        assertEquals(.63f, session.throttleLever(), .0001f)
        advance(260, right = held.copy(bPressed = false))
        assertNull(hints.throttle(now))
        assertEquals(ControlHint.JUMP_TURN, hints.stick(now))
        advance(260)
        assertNull(hints.stick(now))
    }

    @Test fun jumpMinAndModeButtonCanBeUsedTogetherAndTheStickDeadZoneIsRespected() {
        session.setTier(ThrottleTier.JUMP_GALACTIC)
        advance(left = PadReading(xPressed = true), right = PadReading(a = true, x = .1f))
        assertEquals(CockpitStickMode.ROLL, controllers.deck.stickMode)
        assertEquals(ControlHint.JUMP_MIN, hints.throttle(now))
        assertNull(hints.stick(now))
        advance(20, right = PadReading(x = .9f))
        assertEquals(ControlHint.JUMP_ROLL, hints.stick(now))
        advance(right = PadReading(a = true, y = -.9f))
        assertEquals(ControlHint.JUMP_STRAFE, hints.stick(now))
    }

    @Test fun cruiseZeroStopsRefreshingAfterReleaseDespiteOngoingMotorJitter() {
        session.setTier(ThrottleTier.SUPERCRUISE)
        session.setThrottleLever(.86f)
        advance(350, right = PadReading(bPressed = true))
        assertEquals(ControlHint.CRUISE_ZERO, hints.throttle(now))
        assertEquals(.5f, session.throttleLever(), .002f)
        advance(260)
        assertNull(hints.throttle(now))
        assertEquals(.5f, session.throttleLever(), .002f)
    }

    @Test fun windowsNeverMovesTheLeverOrRevivesKeysUntilRelease() {
        val key = PadReading(yPressed = true)
        advance(20, key, PadReading(bPressed = true), desktop = true)
        advance(40, key)
        assertEquals(.5f, session.throttleLever(), 0f)
        assertFalse(controllers.deck.hasSpeedTarget)
        advance()
        advance(65, key)
        assertEquals(ThrottleLever.TRAVEL_ZONE_END, session.throttleLever(), .0001f)
    }
}
