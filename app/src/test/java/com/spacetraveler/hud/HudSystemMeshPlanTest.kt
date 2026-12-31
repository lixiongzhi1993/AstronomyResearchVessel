package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-TEST 行星系后台模型与面板图层必须使用同一份几何，不能让旧舞台的结果重新挂接。 */
class HudSystemMeshPlanTest {
    private val body = HudDiagramBody("火星", 0.5f, 0f, 123, "行星")
    private val page = HudCelestialPage("HUD", HudCelestialMode.SYSTEM, "Sol", bodies = listOf(body))
    private val changed = page.copy(bodies = listOf(body.copy(azimuthDegrees = 30f)))
    private val plan = HudSystemMeshPlan()

    @Test fun selectionDoesNotRebuild() {
        val job = checkNotNull(plan.request(page.copy(selectedIndex = 0)))
        assertNull(job.selectedIndex)
        assertNull(plan.request(page.copy(lockedIndex = 0)))
        assertFalse(plan.mayShow(page))
        plan.published(job)
        assertTrue(plan.mayShow(page.copy(selectedIndex = 0)))
        assertNull(plan.request(page.copy(lockedIndex = 0)))
        assertFalse(plan.accepts(job))
    }

    @Test fun noDoubleDrawingBeforeTextureSwap() {
        val job = checkNotNull(plan.request(page))
        plan.textureBound(page.copy(use3dModel = false))
        plan.published(job)
        assertTrue(plan.ready(page))
        assertFalse(plan.mayShow(page))
        plan.textureBound(page)
        assertTrue(plan.mayShow(page))
        assertFalse(plan.mayShow(changed))
    }

    @Test fun lateCommitAfterLeavingAndReturningToSameSystem() {
        plan.published(checkNotNull(plan.request(page)))
        val stale = checkNotNull(plan.request(changed))
        assertNull(plan.request(page))
        assertFalse(plan.accepts(stale))
        assertTrue(plan.ready(page))
        assertTrue(plan.clear())
        assertFalse(plan.clear())
        assertFalse(plan.ready(page))
        assertFalse(plan.accepts(stale))
        assertTrue(plan.accepts(checkNotNull(plan.request(changed))))
    }

    @Test fun freezeGeometryWhileBaking() {
        val rows = mutableListOf(body)
        val current = page.copy(bodies = rows)
        val first = checkNotNull(plan.request(current))
        rows[0] = changed.bodies.first()
        assertEquals(body, first.bodies.first())
        val second = checkNotNull(plan.request(current))
        assertFalse(plan.accepts(first))
        assertTrue(plan.accepts(second))
    }
}
