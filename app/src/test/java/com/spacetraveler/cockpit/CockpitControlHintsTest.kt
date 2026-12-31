package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.*
import org.junit.Test

class CockpitControlHintsTest {
    private val deck = CockpitControlDeck()
    private val hints = deck.hints
    private val jump = ThrottleTier.JUMP_STELLAR
    private val cruise = ThrottleTier.SUPERCRUISE

    @Test fun zeroInCruiseAndJumpUseSeparateExplanationsAndOnlyCruiseMoves() {
        deck.press(Panel.THROTTLE, Button.SPEED_ZERO, cruise, 1.0)
        assertTrue(deck.hasSpeedTarget)
        assertEquals("巡航无0速度", hints.throttle(1.0)?.label(false))
        assertEquals("No zero speed in cruise", hints.throttle(5.999)?.label(true))
        assertNull(hints.throttle(6.0))
        deck.reset()
        for (tier in ThrottleTier.entries.filter { it.isJump }) {
            deck.press(Panel.THROTTLE, Button.SPEED_ZERO, tier, 10.0)
            assertEquals(ControlHint.JUMP_ZERO, hints.throttle(10.0))
            assertFalse(deck.hasSpeedTarget)
            deck.press(Panel.THROTTLE, Button.SPEED_MIN, tier, 10.2)
            assertEquals(ControlHint.JUMP_MIN, hints.throttle(10.2))
            assertFalse(deck.hasSpeedTarget)
        }
    }

    @Test fun validCommandsAndAnUnmatchedPanelNeverWarn() {
        for (tier in ThrottleTier.entries) for (button in CockpitControlLayout.buttonsOf(Panel.THROTTLE)) {
            if (button != Button.SPEED_MAX && (tier.isJump || tier == cruise && button == Button.SPEED_ZERO)) continue
            deck.reset()
            deck.press(Panel.THROTTLE, button, tier, 0.0)
            assertNull(hints.throttle(.1))
            assertTrue(deck.hasSpeedTarget)
        }
        deck.press(Panel.STICK, Button.SPEED_ZERO, jump, .2)
        assertNull(hints.throttle(.3))
    }

    @Test fun throttleAndSteeringExpireIndependentlyEvenAtTheBoundary() {
        deck.press(Panel.THROTTLE, Button.SPEED_ZERO, jump, 4.0)
        deck.step(null, .7f, 0f, jump, .5f, 6.0, .02f)
        assertEquals("跃迁中无法转向", hints.stick(8.99)?.label(false))
        assertEquals(ControlHint.JUMP_ZERO, hints.throttle(8.99))
        assertNull(hints.throttle(9.0))
        assertEquals(ControlHint.JUMP_TURN, hints.stick(10.999))
        assertNull(hints.stick(11.0))
    }

    @Test fun continuingDeflectionRestartsTheClockButGripAtRestDoesNot() {
        repeat(501) {
            val now = it / 50.0
            deck.step(null, 0f, .4f, jump, .5f, now, .02f)
            assertEquals(ControlHint.JUMP_TURN, hints.stick(now))
        }
        deck.step(null, 0f, 0f, jump, .5f, 13.0, .02f)
        assertEquals(ControlHint.JUMP_TURN, hints.stick(14.999))
        assertNull(hints.stick(15.0))
        deck.step(null, null, null, jump, .5f, 16.0, .02f, autopilot = true)
        assertNull(hints.stick(16.0))
        assertNull(hints.throttle(16.0))
    }

    @Test fun zeroJitterItselfNeverCountsAsAnotherPress() {
        deck.press(Panel.THROTTLE, Button.SPEED_ZERO, cruise, 0.0)
        var speed = .5f
        repeat(400) {
            speed = deck.step(null, null, null, cruise, speed, it / 50.0, .02f).lever
        }
        assertTrue(deck.hasSpeedTarget)
        assertNull(hints.throttle(8.0))
    }

    @Test fun disabledPanelPressCanBeHeldButHoverAndPinchAloneCannotKeepItAlive() {
        val zero = Button.SPEED_ZERO
        hints.panelHold(null, zero, true, jump, 1.0)
        assertNull(hints.throttle(1.0))
        hints.panelHold(zero, zero, true, jump, 2.0)
        repeat(10) { hints.panelHold(null, zero, true, jump, 3.0 + it) }
        assertEquals(ControlHint.JUMP_ZERO, hints.throttle(12.0))
        hints.panelHold(null, null, true, jump, 13.0)
        hints.panelHold(null, zero, true, jump, 16.0)
        assertNull(hints.throttle(17.0))
        hints.panelHold(zero, zero, true, jump, 18.0)
        hints.panelHold(null, zero, false, jump, 20.0)
        assertNull(hints.throttle(23.0))
    }

    @Test fun inJumpLateralRollAndStrafeAreDistinctAndPitchAlwaysExplainsTurning() {
        for (tier in ThrottleTier.entries) for (mode in CockpitStickMode.entries) {
            deck.reset()
            deck.setStickMode(mode)
            deck.step(null, .0f, 1f, tier, .5f, 0.0, .01f)
            val reason = when (mode) {
                CockpitStickMode.STRAFE -> ControlHint.JUMP_STRAFE
                CockpitStickMode.ROLL -> ControlHint.JUMP_ROLL
                CockpitStickMode.TURN -> ControlHint.JUMP_TURN
            }
            assertEquals(reason.takeIf { tier.isJump }, hints.stick(.1))
            deck.step(null, -1f, .1f, tier, .5f, 1.0, .01f)
            val vertical = if (mode == CockpitStickMode.STRAFE) ControlHint.JUMP_STRAFE else ControlHint.JUMP_TURN
            assertEquals(vertical.takeIf { tier.isJump }, hints.stick(1.1))
        }
    }

    @Test fun actualHeldCenterAndBottomStopReportOnlyAfterTheCorrectGesture() {
        val free = ThrottleLeverGate.Phase.FREE
        hints.manualLever(.5f, .5f, free, cruise, 0.0)
        hints.manualLever(.48f, .48f, free, cruise, .10)
        hints.manualLever(null, .5f, free, cruise, 2.0)
        assertNull(hints.throttle(2.1))
        hints.manualLever(.5f, .5f, free, cruise, 3.0)
        hints.manualLever(.5f, .5f, free, cruise, 3.25)
        assertEquals(ControlHint.CRUISE_ZERO, hints.throttle(3.25))
        hints.manualLever(0f, .03f, ThrottleLeverGate.Phase.DOWNSHIFT_BLOCKED, ThrottleTier.SUBLIGHT, 4.0)
        assertEquals(ControlHint.LOWEST_TIER, hints.throttle(4.0))
    }

    @Test fun repeatDuringDebounceRefreshesAndResetClearsBothChannels() {
        deck.press(Panel.THROTTLE, Button.SPEED_ZERO, cruise, 1.0)
        assertNull(deck.press(Panel.THROTTLE, Button.SPEED_ZERO, cruise, 1.05))
        assertEquals(ControlHint.CRUISE_ZERO, hints.throttle(6.01))
        deck.step(null, 1f, 0f, jump, .5f, 6.01, .02f)
        deck.reset()
        assertNull(hints.throttle(6.02))
        assertNull(hints.stick(6.02))
        for (hint in ControlHint.entries) {
            assertTrue(hint.label(false).any { it.code > 127 })
            assertTrue(hint.label(true).all { it.code <= 127 })
        }
    }
}
