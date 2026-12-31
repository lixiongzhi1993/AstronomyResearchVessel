package com.spacetraveler.windows

import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.interaction.PadReading
import org.junit.Assert.*
import org.junit.Test

/** T-TEST Deterministic controller events, no hardware or player state. */
class WindowGamepadTest {
    private val pad = WindowGamepad()
    private val events = mutableListOf<Pair<String, SpatialPad>>()
    private fun push(key: String, event: SpatialPad) { events.add(key to event) }
    private val idle = PadFrame(PadReading(), PadReading(), flightEnabled = false)
    private val button = idle.copy(right = PadReading(a = true))
    private fun frame(time: Long, input: PadFrame = idle) = pad.sample(input, time, ::push)
    private fun down(time: Long): Boolean {
        frame(time)
        return pad.menu(time, time)
    }

    @Test fun requiresVisibleTargetFreshLeftAndDoubleDown() {
        assertFalse(down(100))
        assertFalse(down(260))
        pad.focus("one", ::push)
        frame(300, idle.copy(left = null))
        assertFalse(pad.menu(300, 300))
        assertFalse(down(400))
        assertFalse(pad.menu(400, 401))
        assertFalse(down(440))
        assertTrue(down(590))
        assertFalse(pad.enabled)
        assertFalse(down(1000))
        assertFalse(pad.menu(1200, 1251))
        assertFalse(down(1300))
        assertFalse(down(1761))
        assertTrue(down(2221))
        frame(2300, idle.copy(flightEnabled = true))
        assertFalse(pad.menu(2300, 2300))
        assertFalse(down(2470))
    }

    @Test fun focusAndModeTransitionsCannotLeakButtonsOrMenuDown() {
        pad.focus("first", ::push)
        assertFalse(down(100))
        pad.focus("second", ::push)
        assertFalse(down(300))
        assertTrue(down(480))
        pad.mode(true, ::push)
        frame(490, button)
        assertTrue(events.isEmpty())
        frame(500)
        frame(501, button)
        pad.focus("third", ::push)
        assertFalse(pad.enabled)
        frame(502, button)
        assertEquals(listOf("second", "second", "second"), events.map { it.first })
        assertEquals(listOf(0, 1, 0), events.map { it.second.buttons })
        assertEquals("pad1 off", events.last().second.message())
        pad.focus(null, ::push)
        pad.mode(true, ::push)
        assertFalse(pad.enabled)
    }

    @Test fun trackingLossAndModeExitReleaseInputImmediately() {
        pad.focus("app", ::push)
        pad.mode(true, ::push)
        frame(100)
        frame(101, idle.copy(left = PadReading(grip = true), right = PadReading(grip = true)))
        assertEquals(0x80, events.last().second.buttons)
        frame(102, PadFrame())
        assertEquals(SpatialPad.NONE, events.last().second)
        frame(103, button)
        assertEquals(3, events.size)
        frame(104)
        frame(105, button)
        pad.mode(false, ::push)
        assertEquals(6, events.size)
        assertEquals(SpatialPad.NONE, events.last().second)
        assertTrue(events[4].second.message().startsWith("pad1 1 "))
    }

    @Test fun onlyTheNextModeIsAdvertised() {
        assertEquals("双击切换:游戏模式", menuLabel(false, false))
        assertEquals("双击切换:VR模式", menuLabel(true, false))
        assertEquals("Double press: game mode", menuLabel(false, true))
        assertEquals("Double press: VR mode", menuLabel(true, true))
    }
}
