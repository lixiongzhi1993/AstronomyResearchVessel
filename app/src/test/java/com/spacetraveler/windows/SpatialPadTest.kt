package com.spacetraveler.windows

import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.interaction.PadReading
import org.junit.Assert.*
import org.junit.Test

class SpatialPadTest {
    @Test fun rejectsFlightAndLostTracking() {
        assertEquals(SpatialPad.NONE, SpatialPad.from(PadFrame(left = PadReading(xPressed = true))))
        assertEquals(SpatialPad.NONE, SpatialPad.from(PadFrame(flightEnabled = false)))
    }

    @Test fun sameButtonNumberingAsGameNativeAndAndroidVerticalAxis() {
        val frame = PadFrame(
            left = PadReading(x = -.7f, y = 1f, grip = true, xPressed = true, yPressed = true,
                stickPressed = true, triggerValue = .8f),
            right = PadReading(x = 2f, y = -.5f, a = true, trigger = true, grip = true, bPressed = true, stickPressed = true),
            flightEnabled = false,
        )
        val pad = SpatialPad.from(frame)
        assertTrue(pad.connected)
        assertEquals(0x33f, pad.buttons)
        assertArrayEquals(floatArrayOf(-.7f, -1f, 1f, .5f, .8f, 1f), pad.axes(), 0f)
    }

    @Test fun noiseAndMissingHandsAreNeutral() {
        val input = PadReading(Float.NaN, .1f, a = true, triggerValue = Float.NEGATIVE_INFINITY)
        val pad = SpatialPad.from(PadFrame(right = input, flightEnabled = false))
        assertArrayEquals(FloatArray(6), pad.axes(), 0f)
        assertEquals(1, pad.buttons)
    }

    @Test fun repeatedFramesAreBoundedWhileChangesAndDetachAreImmediate() {
        val stream = SpatialPadStream()
        val down = SpatialPad(true, buttons = 2)
        assertTrue(stream.offer(down, 1))
        assertFalse(stream.offer(down, 120))
        assertTrue(stream.offer(down, 121))
        assertTrue(stream.offer(SpatialPad(true), 122))
        assertTrue(stream.offer(SpatialPad.NONE, 123))
        assertFalse(stream.offer(SpatialPad.NONE, 456))
        stream.reset()
        assertTrue(stream.offer(SpatialPad.NONE, 457))
    }
}
