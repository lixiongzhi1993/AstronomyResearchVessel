package com.spacetraveler.interaction

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

class ControllerActionsTest {
    private val input = ControllerActions()
    private fun frame(windows: Boolean = false) = input.take(true, true, false, windows)

    @Test fun speedButtonsKeepBriefEdgesAndLongHoldsSeparate() {
        for (key in SpeedKey.entries) {
            val left = PadReading(xPressed = key == SpeedKey.X, yPressed = key == SpeedKey.Y)
            val right = PadReading(bPressed = key == SpeedKey.B)
            input.accept(left, right)
            input.accept(PadReading(), PadReading())
            val tap = frame()
            assertEquals(key, tap.speedDown)
            assertNull(tap.heldSpeed)
            assertNull(frame().speedDown)
            input.accept(left, right)
            assertEquals(key, frame().speedDown)
            repeat(20) {
                input.accept(left, right)
                val held = frame()
                assertEquals(key, held.heldSpeed)
                assertNull(held.speedDown)
                assertFalse(held.triggerDown)
                assertEquals(0, held.cycles)
            }
            input.reset()
        }
    }

    @Test fun speedButtonsBelongToTheirOwnHandAndNeverOutliveTracking() {
        input.accept(PadReading(bPressed = true), PadReading(xPressed = true, yPressed = true))
        val wrongSide = frame()
        assertNull(wrongSide.heldSpeed)
        assertNull(wrongSide.speedDown)
        input.accept(PadReading(xPressed = true), PadReading())
        assertNull(input.take(false, true, false, false).speedDown)
        input.accept(PadReading(), PadReading(bPressed = true))
        assertNull(input.take(true, false, false, false).speedDown)
        input.accept(PadReading(yPressed = true), PadReading(bPressed = true))
        assertNull(input.take(true, true, true, false).speedDown)
        assertNull(frame().speedDown)
    }

    @Test fun simultaneousSpeedKeysUseASingleTargetAndDoNotBlockModeChange() {
        input.accept(PadReading(xPressed = true, yPressed = true), PadReading(a = true, bPressed = true))
        val both = frame()
        assertEquals(1, both.cycles)
        assertEquals(SpeedKey.B, both.speedDown)
        assertEquals(SpeedKey.B, both.heldSpeed)
        input.accept(PadReading(), PadReading())
        input.accept(null, PadReading(bPressed = true))
        input.accept(PadReading(yPressed = true), null)
        assertEquals(SpeedKey.Y, frame().speedDown)
    }

    @Test fun mappedBackIsLimitedToRecentYOrBInFlight() {
        var time = 10L
        val source = ControllerActions { time }
        source.accept(PadReading(xPressed = true), PadReading(a = true))
        assertFalse(source.mappedBackPending())
        source.accept(PadReading(yPressed = true), null)
        assertTrue(source.mappedBackPending())
        time += 250_000_001L
        assertFalse(source.mappedBackPending())
        source.take(true, true, false, false)
        source.accept(null, PadReading(bPressed = true))
        source.accept(null, PadReading())
        source.take(true, true, false, false)
        assertTrue(source.mappedBackPending())
        source.take(true, true, false, true)
        assertFalse(source.mappedBackPending())
        source.reset()
        assertFalse(source.mappedBackPending())
    }

    @Test fun allNewButtonsWaitForNeutralAcrossWindowsAndDiscardReleaseEdges() {
        for (key in SpeedKey.entries) {
            val left = PadReading(xPressed = key == SpeedKey.X, yPressed = key == SpeedKey.Y)
            val right = PadReading(bPressed = key == SpeedKey.B)
            input.accept(left, right)
            val desktop = frame(windows = true)
            assertNull(desktop.speedDown)
            assertNull(desktop.heldSpeed)
            input.accept(left, right)
            assertFalse(frame().flightEnabled)
            input.accept(PadReading(), PadReading())
            input.accept(left, right)
            input.accept(PadReading(), PadReading())
            val released = frame()
            assertTrue(released.flightEnabled)
            assertNull(released.speedDown)
            input.accept(left, right)
            assertEquals(key, frame().speedDown)
            input.reset()
        }
    }

    @Test fun staticPosesAloneDoNotStealGaze() {
        assertFalse(frame().connected)
        input.accept(PadReading(grip = true), null)
        val left = frame()
        assertTrue(left.connected)
        assertTrue(left.fromLeft)
        assertTrue(left.aiming!!.grip)
        assertNull(left.right)
        assertFalse(input.take(false, true, false, false).connected)
        assertFalse(frame().connected)
    }

    @Test fun repeatedCallbacksAreLevelsAndEdgesAreDeliveredOnceEvenForBriefPresses() {
        repeat(7) { input.accept(null, PadReading(a = true, trigger = true)) }
        val down = frame()
        assertEquals(1, down.cycles)
        assertTrue(down.triggerDown)
        assertFalse(frame().triggerDown)
        assertEquals(0, frame().cycles)
        repeat(3) { input.accept(null, PadReading(a = true, trigger = true)) }
        assertEquals(0, frame().cycles)
        input.accept(null, PadReading())
        input.accept(null, PadReading(a = true, trigger = true))
        input.accept(null, PadReading())
        val brief = frame()
        assertTrue(brief.triggerDown)
        assertEquals(1, brief.cycles)
        assertFalse(brief.aiming!!.trigger)
    }

    @Test fun handsAndTrackingLossReleaseAllChannelsAndDropOldEdges() {
        input.accept(PadReading(y = .9f), PadReading(y = 1f, a = true, grip = true, trigger = true))
        assertFalse(input.take(true, true, true, false).connected)
        assertEquals(0, frame().cycles)
        assertFalse(frame().triggerDown)
        input.accept(PadReading(y = .8f), PadReading(x = -1f, trigger = true))
        val onlyLeft = input.take(true, false, false, false)
        assertNull(onlyLeft.stick())
        assertTrue(onlyLeft.leftForward > 0f)
        assertFalse(onlyLeft.triggerDown)
        assertFalse(input.take(false, false, false, false).connected)
    }

    @Test fun partialUpdatesKeepTheOtherHandAndEitherTriggerCanAim() {
        input.accept(PadReading(y = .7f, trigger = true), PadReading(x = .7f))
        assertTrue(frame().fromLeft)
        input.accept(null, PadReading(x = .9f, trigger = true))
        val right = frame()
        assertFalse(right.fromLeft)
        assertTrue(right.triggerDown)
        assertTrue(right.leftForward > 0f)
        input.accept(PadReading(), null)
        input.accept(PadReading(trigger = true), null)
        assertTrue(frame().fromLeft)
    }

    @Test fun eitherHandCanGrabWithoutRedirectingTheOtherHandsTriggerDrag() {
        input.accept(PadReading(trigger = true), PadReading())
        assertTrue(frame().fromLeft)
        input.accept(null, PadReading(grip = true))
        val both = frame()
        assertTrue(both.fromLeft)
        assertTrue(both.right!!.grip)
        assertFalse(both.triggerDown)
        input.accept(null, PadReading(trigger = true))
        assertFalse(frame().fromLeft)
        input.accept(null, PadReading())
        val restored = frame()
        assertTrue(restored.fromLeft)
        assertFalse(restored.triggerDown)
    }

    @Test fun cachedPosesAfterEyeSwitchCannotKeepCommandsOrPressesAlive() {
        var time = 9_000_000_000L
        val source = ControllerActions { time }
        source.accept(PadReading(y = .8f), PadReading(x = 1f, a = true, trigger = true, grip = true))
        time += 250_000_001L
        val next = source.take(true, true, false, false)
        assertFalse(next.connected)
        assertEquals(0, next.cycles)
        assertEquals(0f, next.leftForward, 0f)
        assertNull(next.stick())
        assertFalse(next.triggerDown)
        source.accept(null, PadReading())
        assertTrue(source.take(true, true, false, false).connected)
    }

    @Test fun freshFramesFromOneSideDoNotProlongTheOtherHand() {
        var time = 100L
        val source = ControllerActions { time }
        source.accept(PadReading(y = 1f, trigger = true), PadReading())
        time += 200_000_000L
        source.accept(null, PadReading(x = .8f))
        time += 50_000_001L
        val rightOnly = source.take(true, true, false, false)
        assertNull(rightOnly.left)
        assertFalse(rightOnly.triggerDown)
        assertTrue(rightOnly.stick()!!.first > 0f)
        source.accept(PadReading(grip = true), null)
        time += 200_000_000L
        val leftOnly = source.take(true, true, false, false)
        assertTrue(leftOnly.left!!.grip)
        assertNull(leftOnly.right)
        assertNull(leftOnly.stick())
    }

    @Test fun repeatedNeutralSnapshotsRetainControllerAndDiagnosticsCanHoldAFrame() {
        var time = 100L
        val source = ControllerActions { time }
        repeat(24) {
            time += 140_000_000L
            source.accept(PadReading(), PadReading())
            assertTrue(source.take(true, true, false, false).connected)
        }
        time += 5_000_000_000L
        assertTrue(source.take(true, true, false, false, holdProbe = true).connected)
        assertFalse(source.take(true, true, false, false).connected)
    }

    @Test fun expiryDuringDesktopDoesNotRearmHeldControls() {
        var time = 100L
        val source = ControllerActions { time }
        source.accept(PadReading(y = 1f), null)
        time += 1_000_000_000L
        assertFalse(source.take(true, true, false, true).connected)
        source.accept(PadReading(y = 1f), null)
        assertFalse(source.take(true, true, false, false).flightEnabled)
        source.accept(PadReading(), null)
        assertTrue(source.take(true, true, false, false).flightEnabled)
    }

    @Test fun firstReadingAfterAnEntirelyUntrackedDesktopSessionMustReturnToNeutral() {
        assertFalse(input.take(false, false, false, true).connected)
        input.accept(PadReading(y = -1f), PadReading(x = .7f, a = true))
        val held = frame()
        assertEquals(0f, held.leftForward, 0f)
        assertNull(held.stick())
        assertEquals(0, held.cycles)
        input.accept(PadReading(), PadReading())
        assertTrue(frame().flightEnabled)
        input.accept(null, PadReading(a = true))
        assertEquals(1, frame().cycles)
    }

    @Test fun focusLossInWindowsDoesNotResumeFlightWithHeldSticks() {
        input.accept(PadReading(y = 1f), PadReading(a = true))
        frame(windows = true)
        assertFalse(input.take(false, false, false, true).connected)
        assertFalse(input.take(false, false, false, false).connected)
        input.accept(PadReading(y = 1f), PadReading(a = true))
        val reacquired = frame()
        assertFalse(reacquired.flightEnabled)
        assertEquals(0, reacquired.cycles)
        input.accept(PadReading(), PadReading())
        assertTrue(frame().flightEnabled)
    }

    @Test fun windowsAllowsPointerButSuppressesAxesAndAUntilCenter() {
        input.accept(PadReading(y = 1f), PadReading(x = .9f, a = true, trigger = true))
        val windows = frame(windows = true)
        assertEquals(0, windows.cycles)
        assertNull(windows.stick())
        assertEquals(0f, windows.leftForward, 0f)
        assertTrue(windows.triggerDown)
        assertFalse(frame().flightEnabled)
        input.accept(PadReading(), PadReading(x = .14f, y = .14f))
        assertFalse(frame().flightEnabled)
        input.accept(PadReading(), PadReading())
        assertTrue(frame().flightEnabled)
        input.accept(null, PadReading(a = true, x = .5f))
        assertEquals(1, frame().cycles)
        assertNotNull(frame().stick())
    }

    @Test fun deadZoneAndFiniteBoundsPreserveDiagonalDirection() {
        input.accept(PadReading(y = Float.NaN), PadReading(x = .09f, y = .11f))
        assertEquals(0f, frame().leftForward, 0f)
        assertNull(frame().stick())
        input.accept(PadReading(y = -3f), PadReading(x = 2f, y = -2f))
        val full = frame()
        assertEquals(-1f, full.leftForward, .0001f)
        assertEquals(1f / sqrt(2f), full.stick()!!.first, .0001f)
        assertEquals(-1f / sqrt(2f), full.stick()!!.second, .0001f)
    }

    @Test fun controllerPermissionsHaveNoUnknownOrHeadClickBypass() {
        assertTrue(InputSourceSwitch.CONTROLLERS.allows(ClickKind.RAY_PINCH))
        assertFalse(InputSourceSwitch.CONTROLLERS.allows(ClickKind.UNKNOWN))
        assertFalse(InputSourceSwitch.CONTROLLERS.allows(ClickKind.GAZE_PINCH))
        assertFalse(InputSourceSwitch.PRODUCT.allows(ClickKind.RAY_PINCH))
    }
}
