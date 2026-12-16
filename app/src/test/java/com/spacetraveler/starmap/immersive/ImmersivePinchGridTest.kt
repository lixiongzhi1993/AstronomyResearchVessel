package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersivePinchGridTest {
    private val a = ImmersiveStructure("a", ImmersiveTier.GALAXY_CLUSTER, "A", Vec3(0.1f, 0f, 0f), 0.0001)
    private val b = a.copy(id = "b", centerM = Vec3(0.4f, 0f, 0f))
    private val items = listOf(a, b)

    private fun expanded() = ImmersiveChartSession().apply {
        select(microwaveBackground)
        expand()
        worldReady()
        repeat(10) { advance(0.3) }
    }

    @Test
    fun fiveMillimeterGridCoversAllThreeAxesAndCubeFaces() {
        for (n in 0 until 300) {
            val x = ((n - 150) * 0.005).toFloat()
            val cell = ImmersivePinchGrid.cellAt(Vec3(x, x, x), 1.5)!!
            assertEquals(x + 0.0025f, cell.center.x, 1e-6f)
            assertEquals(cell.center.x, cell.center.y)
            assertEquals(cell.center.y, cell.center.z)
            assertEquals(0.0025f, cell.half.x, 1e-6f)
        }
        val corner = ImmersivePinchGrid.cellAt(Vec3(0.75f, -0.75f, -0.00001f), 1.5)!!
        assertEquals(0.7475f, corner.center.x, 1e-6f)
        assertEquals(-0.7475f, corner.center.y, 1e-6f)
        assertEquals(-0.0025f, corner.center.z, 1e-6f)
        for (bad in listOf(0.75001f, -0.75001f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertNull(ImmersivePinchGrid.cellAt(Vec3(0f, bad, 0f), 1.5))
        }
    }

    @Test
    fun partialLastCellStopsAtPositiveFace() {
        val cell = ImmersivePinchGrid.cellAt(Vec3(0.751f, 0f, 0f), 1.502)!!
        assertEquals(0.75f, cell.center.x, 1e-6f)
        assertEquals(0.001f, cell.half.x, 1e-6f)
    }

    @Test
    fun shellIsLimitedToItsMovedVolumeAndDoesNotNeedCatalogDots() {
        val session = ImmersiveChartSession()
        session.dragChartBy(Vec3(0.33f, 0f, 0f))
        assertFalse(session.pinch(Vec3.ZERO, emptyList()))
        assertTrue(session.pinch(Vec3(0.31f, 0f, 0f), emptyList()))
        assertEquals(session.microwaveBackground.id, session.state.selection?.id)
        assertEquals(0.3125f, session.state.selectionCenterAbsoluteM.x, 1e-6f)
    }

    @Test
    fun blankSpaceLocksAtCellCenterPreservingCanonicalIdentityAndOtherStars() {
        val session = expanded()
        val cache = ImmersiveSceneBuilder.ContentCache()
        fun scene() = ImmersiveSceneBuilder.build(session.state, items, Vec3.UP, cache = cache)
        val initial = scene()
        assertTrue(session.pinch(Vec3(-0.26f, 0.147f, 0.091f), items))
        val first = scene()
        assertSame(a, session.state.selection)
        assertSame(initial.dots, first.dots)
        assertNull(first.selection)
        assertEquals(0f, first.lock!!.spark, 0f)
        assertEquals(-0.2575f, first.lock.cell.center.x, 1e-6f)
        assertEquals(0.1475f, first.lock.cell.center.y, 1e-6f)
        assertFalse(session.pinch(Vec3.ZERO, items))
        assertFalse(session.expand())
        session.advance(0.09)
        assertEquals(1f, scene().lock!!.spark, 0f)
        assertNull(scene().selection)
        session.advance(0.20)
        assertTrue(scene().selection!!.radiusM in 0.001..0.16)
        assertFalse(scene().interactionEnabled)
        session.advance(0.4)
        assertEquals(0f, scene().lock!!.spark, 0f)
        assertEquals(0.2, scene().selection!!.radiusM, 1e-6)
        assertTrue(scene().interactionEnabled)
        assertTrue(session.pinch(Vec3(-0.202f, 0.147f, 0.091f), items))
        assertEquals(-0.2025f, scene().lock!!.cell.center.x, 1e-6f)
        assertTrue(session.cancelSelection())
        assertNull(scene().lock)
        assertSame(initial.dots, scene().dots)
    }

    @Test
    fun gridStaysFixedWhilePanAndZoomChangeMembershipAndIdentity() {
        val session = expanded()
        session.dragChartBy(Vec3(0.3f, 0f, 0f))
        assertFalse(session.pinch(Vec3(-0.5f, 0f, 0f), items))
        assertFalse(session.pinch(Vec3(-0.4f, 0.6f, 0f), items))
        assertTrue(session.pinch(Vec3(0.63f, 0f, 0f), items))
        assertSame(b, session.state.selection)
        session.cancelSelection()
        session.scaleBy(2.0)
        assertTrue(session.pinch(Vec3(0.63f, 0f, 0f), items))
        assertSame(a, session.state.selection)
        val scene = ImmersiveSceneBuilder.build(session.state, items, Vec3.UP)
        assertEquals(0.6325f, scene.lock!!.cell.center.x + scene.panM.x, 1e-6f)
        session.advance(0.6)
        assertEquals(0.55f, session.state.selectionCenterAbsoluteM.x, 1e-6f)
        session.dragEmptySpaceBy(Vec3.RIGHT * 0.02f)
        assertNull(session.state.pose.lock)
        assertTrue(session.pinch(Vec3(-0.5f, 0f, 0f), items))
    }

    @Test
    fun gridCannotChooseWrongTierOrSelectDuringNavigationAndTransitions() {
        val session = expanded()
        assertFalse(session.pinch(Vec3.ZERO, listOf(session.microwaveBackground)))
        assertFalse(session.pinch(Vec3.ZERO, emptyList()))
        session.setNavigating(true)
        assertFalse(session.pinch(Vec3.ZERO, items))
        session.setNavigating(false)
        assertTrue(session.pinch(Vec3.ZERO, items))
        session.advance(1.0)
        session.expand()
        assertFalse(session.pinch(Vec3.ZERO, items))
        session.worldReady()
        repeat(10) { session.advance(0.3) }
        assertNull(session.state.pose.lock)
    }

    @Test
    fun cutRemovesOnlyTheBoxIntersectionPreservingTextureAndDepth() {
        val cell = ImmersiveCell(Vec3.ZERO, Vec3(0.0025f, 0.0025f, 0.0025f))
        fun clipped(z: Float, half: Float) = ImmersiveCellCut.outside(
            cell, Vec3(0f, 0f, z), Vec3.RIGHT * half, Vec3.UP * half,
        )
        assertTrue(clipped(0f, 0.001f).isEmpty())
        fun area(z: Float): Double {
            var area = 0.0
            for (poly in clipped(z, 0.01f)) {
                for ((index, v) in poly.withIndex()) {
                    assertEquals(v.p.x / 0.02f + 0.5f, v.u, 1e-5f)
                    assertEquals(v.p.y / 0.02f + 0.5f, v.v, 1e-5f)
                    val next = poly[(index + 1) % poly.size].p
                    area += (v.p.x * next.y - v.p.y * next.x) * 0.5
                }
            }
            return abs(area)
        }
        assertEquals(0.0004 - 0.000025, area(0f), 1e-9)
        assertEquals(0.0004, area(0.005f), 1e-9)
        assertFalse(ImmersiveCellCut.nearby(cell, Vec3.UP, 0.1f))
    }

    @Test
    fun maskChangesInvalidateMeshOnceAndNormalizeToTheLayer() {
        val cell = ImmersivePinchGrid.cellAt(Vec3(0.405f, 0f, 0f), 1.5)!!
        val local = cell.relativeTo(Vec3(0.2f, 0f, 0f), 2f)
        assertEquals(0.10375f, local.center.x, 1e-6f)
        assertEquals(0.00125f, local.half.x, 1e-6f)
        fun view(cut: ImmersiveCell?) = ImmersiveFieldView(Vec3.UP, Vec3.ZERO, 2f, 0.75f, cut = cut)
        assertTrue(view(local).needsProjection(view(null)))
        assertFalse(view(local).needsProjection(view(local)))
        assertTrue(view(null).needsProjection(view(local)))
    }

    @Test
    fun luminousCoreIsNarrowAndIndependentOfTargetRadius() {
        val size = ImmersiveGlow.SIDE_PX
        val pixels = ImmersiveGlow.argb()
        val row = (size / 2) * size
        assertEquals(255, pixels[row + size / 2] ushr 24)
        assertTrue((pixels[row + size / 2 + 4] ushr 24) < 110)
        assertTrue((pixels[row + size / 2 + 7] ushr 24) > (pixels[row + 7 * size + size / 2 + 7] ushr 24))
        assertTrue(ImmersiveGlow.halfWidthM(a.id) in 0.008f..0.016f)
    }
}
