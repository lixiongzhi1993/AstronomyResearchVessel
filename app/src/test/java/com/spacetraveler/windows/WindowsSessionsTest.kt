package com.spacetraveler.windows

import com.spacetraveler.hud.HudDeckRuntime
import com.spacetraveler.hud.HudInventoryPage
import com.spacetraveler.hud.HudPageHit
import com.spacetraveler.hud.HudPanelPoint
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudWindowList
import com.spacetraveler.hud.hitAt
import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.windows.adapter.windowsExitPage
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WindowsSessionsTest {
    private fun program(id: String) = WindowsProgram(id, "$id.exe", 8, id, File("$id.exe"))
    private var paused = 0
    private var restored = 0
    private val sessions = WindowsSessions {
        paused++
        val restore: () -> Unit = { restored++ }
        restore
    }

    @Test fun firstOpenAndLastExitAreTheOnlyFlightTransitions() {
        val a = sessions.open(program("a")) {}
        assertEquals(a, sessions.open(program("a")) { fail("duplicate") })
        val b = sessions.open(program("b")) {}
        assertTrue(sessions.active)
        assertEquals(1, paused)
        assertFalse(sessions.ended("stale"))
        assertTrue(sessions.ended(a.token))
        assertFalse(sessions.ended(a.token))
        assertEquals(0, restored)
        assertEquals(listOf(b), sessions.all)
        assertTrue(sessions.ended(b.token))
        assertFalse(sessions.active)
        assertEquals(1, restored)
        val reopened = sessions.open(program("b")) {}
        assertNotEquals(b.token, reopened.token)
        assertFalse(sessions.ended(b.token))
        assertTrue(sessions.active)
        sessions.ended(reopened.token)
        assertEquals(2, paused)
        assertEquals(2, restored)
    }

    @Test fun rejectedFirstLaunchRestoresAndRejectedSecondLaunchLeavesSiblingAlive() {
        fun declined() {
            assertTrue(runCatching { sessions.open(program("b")) { error("OS rejected") } }.isFailure)
        }
        declined()
        assertFalse(sessions.active)
        assertEquals(1, restored)
        val a = sessions.open(program("a")) {}
        declined()
        assertEquals(listOf(a), sessions.all)
        assertEquals(1, restored)
        sessions.ended(a.token)
        assertEquals(2, restored)
    }

    @Test fun captureFailureDoesNotClaimAWindow() {
        val failed = WindowsSessions { error("stage gone") }
        assertTrue(runCatching { failed.open(program("a")) { fail() } }.isFailure)
        assertFalse(failed.active)
    }

    @Test fun lateEntitiesAndPreHiddenRootsRetainTheirOriginalVisibility() {
        val visible = mutableSetOf(1, 3, 4, 5)
        val gate = VisibilitySnapshot<Int>({ it in visible }, { id, show ->
            if (show) visible.add(id) else visible.remove(id)
        }, { it != 5 })
        listOf(1, 2, 3, 5).forEach(gate::suppress)
        assertEquals(setOf(4, 5), visible)
        visible.add(2)
        listOf(1, 2, 3, 4).forEach(gate::suppress)
        assertEquals(setOf(5), visible)
        assertEquals(3, gate.hiddenCount)
        gate.restore()
        gate.restore()
        assertEquals(setOf(1, 3, 4, 5), visible)
    }

    @Test fun emptyWindowsPageHasASmallerExitAndNoInventoryHits() {
        for (language in AppLanguage.entries) {
            val content = windowsExitPage(language)
            assertEquals(HudPanelSlot.HUD_4, content.slot)
            val page = content.page as HudInventoryPage
            assertTrue(page.entries.isEmpty())
            assertEquals(if (language == AppLanguage.ZH) "退出windows应用" else "Exit Windows apps", page.exitWindowsLabel)
            assertEquals(HudPageHit.ExitWindows, page.hitAt(HudPanelPoint(.5f, .85f)))
            assertNull(page.hitAt(HudPanelPoint(.5f, .2f), targetEntityRow = 1))
            assertNull(page.hitAt(HudPanelPoint(.5f, .5f)))
            assertNull(page.hitAt(HudPanelPoint(.95f, .85f)))
            val rect = page.windowButtons.single().bounds
            assertTrue(rect.u1 - rect.u0 < .82f && rect.v1 - rect.v0 < .36f)
        }
    }

    @Test fun minimizeWakesOnlyOnceAndNormalIdleAndGazeStillWorkWithHiddenApps() {
        val deck = HudDeckRuntime(5.0)
        val slot = HudPanelSlot.HUD_4
        var time = 2.0
        var wakes = 0
        val windows = MinimizedWindows { _, wake ->
            if (wake) {
                deck.expand(slot, time)
                wakes++
            }
        }
        deck.snapAllHidden(0.0)
        deck.expand(HudPanelSlot.HUD_1, 0.0)
        assertFalse(deck.isExpanded(slot))
        windows.hide("guest", "GameNative")
        assertTrue(deck.isExpanded(slot))
        assertEquals(listOf(HudPanelSlot.HUD_1), deck.advance(5.0))
        time = 6.9
        windows.hide("guest", "GameNative")
        assertTrue(deck.advance(time).isEmpty())
        assertEquals(listOf(slot), deck.advance(7.0))
        windows.hide("guest", "GameNative")
        assertEquals(1, wakes)
        assertFalse(deck.isExpanded(slot))
        assertEquals(slot, deck.lookAt(slot, 8.0))
        deck.lookAt(slot, 10.0)
        assertTrue(deck.advance(14.99).isEmpty())
        assertEquals(listOf(slot), deck.advance(15.0))
        windows.remove("guest")
        windows.remove("guest")
        assertEquals(1, wakes)
        time = 16.0
        windows.hide("guest", "GameNative")
        assertEquals(2, wakes)
        assertEquals(listOf(slot), deck.advance(21.0))
    }

    @Test fun restoredEntriesDisappearWithoutAffectingSiblingsOrReusingTitlesAsKeys() {
        var list = HudWindowList()
        var changes = 0
        val hidden = MinimizedWindows { snapshot, _ -> list = snapshot; changes++ }
        hidden.hide("gn", "GameNative")
        val before = windowsExitPage(AppLanguage.ZH, list).page as HudInventoryPage
        assertEquals("GameNative", before.windowButtons.first().label)
        assertEquals(HudPageHit.RestoreWindow("gn"), before.hitAt(HudPanelPoint(.5f, .4f), 7))
        assertNull(before.hitAt(HudPanelPoint(.5f, .62f)))
        assertEquals(HudPageHit.ExitWindows, before.hitAt(HudPanelPoint(.5f, .85f)))
        hidden.remove("gn")
        assertTrue(list.entries.isEmpty())
        assertNull(windowsExitPage(AppLanguage.ZH, list).page.hitAt(HudPanelPoint(.5f, .4f)))
        hidden.hide("a", "Notes")
        hidden.hide("b", "Notes")
        hidden.remove("gn")
        assertEquals(4, changes)
        val page = windowsExitPage(AppLanguage.EN, list).page
        assertEquals(HudPageHit.RestoreWindow("a"), page.hitAt(HudPanelPoint(.2f, .26f)))
        assertEquals(HudPageHit.RestoreWindow("b"), page.hitAt(HudPanelPoint(.7f, .26f)))
        assertNull(page.hitAt(HudPanelPoint(.5f, .26f)))
        hidden.remove("a")
        hidden.hide("c", "Notes")
        hidden.remove("a")
        assertEquals(listOf("b", "c"), list.entries.map { it.token })
        assertTrue("a" !in hidden)
    }

    @Test fun everyMinimizedWindowIsReachableAndPagingNeverWakesThePanel() {
        var list = HudWindowList()
        var wakes = 0
        val hidden = MinimizedWindows { state, wake -> list = state; if (wake) wakes++ }
        repeat(17) { hidden.hide(it.toString(), "Window " + it) }
        assertEquals(2, list.page)
        val reached = mutableSetOf<String>()
        for (i in 2 downTo 0) {
            val page = windowsExitPage(AppLanguage.ZH, list).page as HudInventoryPage
            assertEquals(i, list.page)
            for (button in page.windowButtons) {
                val r = button.bounds
                val center = HudPanelPoint((r.u0 + r.u1) * .5f, (r.v0 + r.v1) * .5f)
                assertEquals(button.hit, page.hitAt(center))
                assertTrue(r.u0 >= 0 && r.u1 <= 1f && r.v0 >= .15f && r.v1 <= 1f)
                assertTrue(page.windowButtons.none { other ->
                    val b = other.bounds
                    other !== button && b.u0 <= r.u1 && r.u0 <= b.u1 && b.v0 <= r.v1 && r.v0 <= b.v1
                })
                (button.hit as? HudPageHit.RestoreWindow)?.let { reached.add(it.token) }
            }
            hidden.turn(-1)
        }
        assertEquals(17, reached.size)
        hidden.turn(1)
        hidden.turn(1)
        hidden.turn(1)
        assertEquals(2, list.page)
        repeat(5) { hidden.remove((it + 12).toString()) }
        assertEquals(1, list.page)
        assertEquals(17, wakes)
    }
}
