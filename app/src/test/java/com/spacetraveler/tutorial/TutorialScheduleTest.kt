package com.spacetraveler.tutorial

import com.spacetraveler.hud.HudPanelSlot
import org.junit.Assert.*
import org.junit.Test

class TutorialScheduleTest {
    private val saved = mutableSetOf<String>()
    private val seen = mutableSetOf<String>()
    private fun launch(checked: Boolean = false, run: MutableSet<String> = mutableSetOf()) =
        TutorialSchedule(checked, saved.toSet(), run) { saved.add(it) }
    private fun TutorialSchedule.show() = presented(requireNotNull(current))

    @Test fun uncheckedStillTeachesNewTopicsButNeverRepeatsSeenOnes() {
        val first = launch()
        for (topic in DiscoveryLesson.entries) {
            first.discover(topic)
            assertEquals(topic.id, first.current?.id)
            first.show()
            first.skip()
            first.discover(topic)
            assertNull(first.current)
        }
        assertEquals(DiscoveryLesson.entries.size, saved.size)
        val second = launch()
        DiscoveryLesson.entries.forEach(second::discover)
        assertNull(second.current)
    }

    @Test fun checkedRepeatsPerLaunchNotPerCabinOrPerActivation() {
        val topic = DiscoveryLesson.HUD
        val first = launch(true, seen)
        first.discover(topic)
        first.show()
        first.next()
        assertEquals("hudclose", first.current?.key)
        first.next()
        first.discover(topic)
        assertNull(first.current)
        assertNull(launch(true, seen).apply { discover(topic) }.current)
        assertNotNull(launch(true).apply { discover(topic) }.current)
        assertNull(launch().apply { discover(topic) }.current)
    }

    @Test fun waitListIsOrderedDeduplicatedAndNotPrematurelySaved() {
        val s = launch()
        repeat(3) {
            s.discover(DiscoveryLesson.PLAYER)
            s.discover(DiscoveryLesson.CHART)
        }
        assertTrue(saved.isEmpty())
        s.show()
        assertEquals(setOf("record.player"), saved)
        s.next()
        val page = s.current
        s.ask("chartuse", "星图", "选目标")
        s.show()
        s.ask("chartuse", "星图", "选目标")
        s.skip()
        assertSame(page, s.current)
        s.skip()
        assertEquals("chart", s.current?.key)
        assertEquals(setOf("record.player"), saved)
        s.show()
        s.skip()
        assertNull(s.current)
        assertEquals(setOf("record.player", "chart.use"), saved)
    }

    @Test fun restoreGestureIsImmediateAndResumesPreviousAutomaticLesson() {
        val s = launch()
        s.discover(DiscoveryLesson.PLAYER)
        s.show()
        s.next()
        s.discover(DiscoveryLesson.HUD)
        assertEquals("hudopen", s.current?.key)
        s.show()
        s.skip()
        assertEquals("orbit", s.current?.key)
    }

    @Test fun staleCallbacksAndCancelledPlacementDoNotConsumeFirstUse() {
        val s = launch()
        s.discover(DiscoveryLesson.CHART_PLACEMENT)
        val old = requireNotNull(s.current)
        s.endPlacement(DiscoveryLesson.CHART_PLACEMENT)
        s.presented(old)
        assertTrue(saved.isEmpty())
        s.discover(DiscoveryLesson.CHART_PLACEMENT)
        assertNotNull(s.current)
    }

    @Test fun longerAnswersChangeToTheTutorialClipsWithoutSpendingAKey() {
        val s = launch()
        s.ask("chartuse", "沉浸式星图", "先捏亮点")
        s.show()
        assertTrue(s.current!!.fromGuide)
        s.next()
        s.show()
        assertTrue(s.current!!.requested)
        assertFalse(s.current!!.fromGuide)
        assertEquals("waypoint", s.current!!.key)
        s.next()
        assertNull(s.current)
        s.discover(DiscoveryLesson.CHART)
        assertEquals("chart", s.current!!.key)
        assertTrue(saved.isEmpty())
        assertEquals(listOf("empty"), followUpClips("scan", false))
        assertEquals(listOf("scan"), followUpClips("scan", true))
    }

    @Test fun hudRequiresUninterruptedDwellOnTheSameVisiblePanel() {
        val h = TutorialHud()
        repeat(7) { assertNull(h.observe(HudPanelSlot.HUD_1, .1f)) }
        assertNull(h.observe(null, .1f))
        repeat(7) { assertNull(h.observe(HudPanelSlot.HUD_1, .1f)) }
        assertNull(h.observe(HudPanelSlot.HUD_2, .1f))
        repeat(6) { assertNull(h.observe(HudPanelSlot.HUD_2, .1f)) }
        assertEquals(DiscoveryLesson.CELESTIAL, h.observe(HudPanelSlot.HUD_2, .1f))
        assertNull(h.observe(HudPanelSlot.HUD_2, .1f))
    }
}
