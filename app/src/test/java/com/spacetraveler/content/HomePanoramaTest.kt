package com.spacetraveler.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePanoramaTest {
    private class MapTexture(val id: String) {
        var pinned = false
        var valid = true
        fun detach() {
            if (!pinned) valid = false
        }
    }

    private val old = MapTexture("2K")
    private val next = MapTexture("4K")
    private val events = mutableListOf<String>()
    private var canPin = true
    private val home = HomePanorama(
        old,
        hold = {
            events.add("hold ${it.id}")
            it.pinned = canPin && it.valid
            it.pinned
        },
        retire = {
            events.add("retire ${it.id}")
            check(it.valid)
            it.valid = false
        },
    )

    @Test fun coldStartSurvivesMultipleUnboundFlightsAndMediaReturn() {
        assertTrue(home.retain())
        repeat(6) {
            home.current.detach()
            assertTrue(home.current.valid)
            assertTrue(home.retain())
            assertSame(old, home.current)
        }
        assertEquals(listOf("hold 2K"), events)
    }

    @Test fun failedInitialPinCanBeRetriedBeforeTransfer() {
        canPin = false
        assertFalse(home.retain())
        assertTrue(old.valid)
        canPin = true
        assertTrue(home.retain())
        old.detach()
        assertTrue(old.valid)
        assertEquals(listOf("hold 2K", "hold 2K"), events)
    }

    @Test fun reselectSameInstanceDoesNotRetireIt() {
        assertTrue(home.retain())
        assertTrue(home.replace(old, { error("dome") }, { error("window") }))
        assertTrue(old.valid)
        assertEquals(listOf("hold 2K"), events)
    }

    @Test fun replacementIsPinnedBeforeBindingAndOldLivesUntilBothConsumersAccept() {
        assertTrue(home.retain())
        assertTrue(home.replace(next, {
            assertTrue(it.pinned && old.valid)
            events.add("dome")
        }, {
            assertTrue(it.pinned && old.valid)
            events.add("windows")
        }))
        next.detach()
        assertTrue(home.retain())
        assertTrue(next.valid)
        assertFalse(old.valid)
        assertSame(next, home.current)
        assertEquals(listOf("hold 2K", "hold 4K", "dome", "windows", "retire 2K"), events)
    }

    @Test fun pinFailureKeepsActiveMapAndNeverBindsRejectedMap() {
        home.retain()
        canPin = false
        assertFalse(home.replace(next, { error("dome") }, { error("window") }))
        assertTrue(old.valid)
        assertSame(old, home.current)
        assertFalse(next.valid)
        assertEquals(listOf("hold 2K", "hold 4K", "retire 4K"), events)
    }

    @Test fun domeFailureSkipsWindowChange() {
        home.retain()
        assertFalse(home.replace(next, { false }, { error("window") }))
        assertTrue(old.valid)
        assertSame(old, home.current)
        assertFalse(next.valid)
    }

    @Test fun windowFailureRollsDomeBackBeforeRetiringCandidate() {
        home.retain()
        assertFalse(home.replace(next, { events.add("dome ${it.id}") }, {
            events.add("windows rejected")
            false
        }))
        assertTrue(old.valid)
        assertSame(old, home.current)
        assertFalse(next.valid)
        assertEquals(
            listOf("hold 2K", "hold 4K", "dome 4K", "windows rejected", "dome 2K", "retire 4K"),
            events,
        )
    }
}
