package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ImmersiveSystemTest {
    private val params = ImmersiveChartParams()
    private fun system(index: Int) = ImmersiveStructure(
        "ic:system:2:1:$index", ImmersiveTier.PLANETARY_SYSTEM, "S", Vec3.ZERO, 0.01,
    )
    private fun bodies(index: Int) = ImmersiveStructureSource.structuresOf(system(index), params, null)
    private fun expanded(index: Int) = ImmersiveChartSession().apply {
        val parent = ImmersiveStructure("ic:galaxy:2:1", ImmersiveTier.GALAXY, "G", Vec3.ZERO, 0.01)
        assertTrue(focusOn(ImmersiveSearch.Hit(system(index), parent, "", 1)))
        repeat(10) { advance(0.3) }
        assertTrue(expand())
        worldReady()
        repeat(10) { advance(0.3) }
        assertEquals(ImmersiveTier.PLANETARY_SYSTEM, state.container?.tier)
    }

    @Test
    fun stableOrbitsContainTheirBallsInBothViewsAndBinaryIsDrawnOnce() {
        val multiplicities = mutableSetOf<Int>()
        for (i in 0..48) {
            val items = bodies(i)
            multiplicities += items.count { it.body!!.star }
            val full = ImmersiveSystem.of(items)
            val preview = ImmersiveSystem.of(items, preview = true)
            assertTrue(full.orbits.isNotEmpty())
            assertEquals(items.filter { it.orbitFraction > 0.0 }.distinctBy { it.orbitFraction }.size, full.orbits.size)
            assertEquals(full.orbits.size, preview.orbits.size)
            for ((j, item) in items.withIndex()) {
                assertTrue(item.body!!.seed == ImmersivePreviewFactory.seedOf(item.id))
                if (item.orbitFraction <= 0.0) continue
                for (model in listOf(full, preview)) {
                    val b = model.balls[j]
                    val p = Vec3(b.x, b.y, b.z)
                    val orbit = model.orbits.single { abs(it.radius - p.length()) < 1e-5f }
                    assertEquals(0f, Vec3.dot(orbit.u, orbit.v), 1e-5f)
                    assertEquals(0f, Vec3.dot(p, Vec3.cross(orbit.u, orbit.v)), 1e-5f)
                }
            }
        }
        assertEquals(setOf(1, 2, 3), multiplicities)
    }

    @Test
    fun pinchingEmptySpaceInSystemNeverSnapsOrCreatesACellLock() {
        val session = expanded(3)
        val items = bodies(3)
        val ball = items.first { it.body?.star == false }
        assertFalse(session.pinch(Vec3.UP * 0.22f, items))
        assertFalse(session.pinch(Vec3(Float.NaN, 0f, 0f), items))
        session.scaleBy(1.25)
        session.dragChartBy(Vec3(0.06f, 0f, -0.04f))
        val center = session.state.panM + ball.centerM * session.state.pose.layerZoom(params)
        assertFalse(session.pinch(center + Vec3.UP * 0.026f, listOf(ball)))
        assertTrue(session.pinch(center + Vec3.UP * 0.006f, items))
        assertNull(session.state.pose.lock)
        assertEquals(ball.id, session.state.selection?.id)
        assertEquals(center, session.state.selectionCenterAbsoluteM)
        val scene = ImmersiveSceneBuilder.build(session.state, items, Vec3.UP)
        assertNotNull(scene.selection?.preview?.body)
        assertNull(scene.selection?.fog)
        assertEquals(items.size - 1, scene.system!!.balls.size)
        assertEquals(ImmersiveSystem.of(items).orbits, scene.system.orbits)
        assertFalse(session.pinch(center, items))
        assertTrue(session.cancelSelection())
        assertTrue(session.pinch(center, items))
    }

    @Test
    fun galaxyGridSurvivesSystemPreviewAndReturnsAfterCollapse() {
        val session = expanded(3)
        val space = Vec3(0.05f, 0.18f, -0.09f)
        val target = system(3).copy(centerM = Vec3(0.41f, 0f, 0f))
        assertFalse(session.pinch(space, bodies(3)))
        assertTrue(session.collapse())
        repeat(10) { session.advance(0.3) }
        assertEquals(ImmersiveTier.GALAXY, session.state.container?.tier)
        assertEquals(ImmersiveTier.PLANETARY_SYSTEM, session.state.selection?.tier)
        assertTrue(session.pinch(space, listOf(target)))
        val lock = requireNotNull(session.state.pose.lock)
        assertEquals(ImmersivePinchGrid.cellAt(space, params.cubeEdgeM)?.center, lock.cell.center)
        repeat(10) { session.advance(0.3) }
        assertTrue(session.expand())
        session.worldReady()
        repeat(10) { session.advance(0.3) }
        assertNull(session.state.pose.lock)
        assertFalse(session.pinch(space, bodies(3)))
        assertTrue(session.pinch(bodies(3).last().centerM, bodies(3)))
        assertNull(session.state.pose.lock)
    }

    @Test
    fun clippingAndNavigationCannotSelectAnInvisibleBody() {
        val session = expanded(1)
        val outside = bodies(1).first().copy(centerM = Vec3(0.749f, 0f, 0f))
        assertFalse(session.pinch(outside.centerM, listOf(outside)))
        session.setNavigating(true)
        assertFalse(session.pinch(bodies(1)[1].centerM, bodies(1)))
    }

    @Test
    fun mapsAreOpaqueSeamlessAndDifferentAcrossSeeds() {
        val body = ImmersivePreviewBody(ImmersiveFogColor(0.4f, 0.68f, 0.87f), false, seed = 21L)
        val a = ImmersiveSurface.pixels(body)
        assertArrayEquals(a, ImmersiveSurface.pixels(body))
        assertFalse(a.contentEquals(ImmersiveSurface.pixels(body.copy(seed = 22L))))
        assertTrue(a.all { (it ushr 24) == 255 })
        assertTrue(a.distinct().size > 256)
        for (y in 0 until ImmersiveSurface.HEIGHT) {
            val start = y * ImmersiveSurface.WIDTH
            assertEquals(a[start], a[start + ImmersiveSurface.WIDTH - 1])
        }
    }

    @Test
    fun foregroundStarsAndOrbitsDoNotCrossTheSelectedImage() {
        val eye = Vec3(0f, 0f, 0.65f)
        val focus = ImmersiveFocus(eye, Vec3.ZERO, 0.21f)
        val front = Vec3(0f, 0f, 0.3f)
        val outside = Vec3(0.4f, 0f, 0.3f)
        val view = ImmersiveFieldView(eye, Vec3.ZERO, 1f, 0.75f, focus = focus)
        assertEquals(0f, view.radius(front, 0.015f), 0f)
        assertEquals(0.015f, view.radius(outside, 0.015f), 1e-6f)
        assertFalse(ImmersiveSystem.visible(front, 0.01f, 0.75f, focus))
        assertTrue(ImmersiveSystem.visible(outside, 0.01f, 0.75f, focus))
        assertFalse(expanded(3).pinch(front, listOf(bodies(3).last().copy(centerM = front)), focus))
    }

    @Test
    fun headMustClearAllSixFacesAndLeavingRestoresScene() {
        for (axis in listOf(Vec3.RIGHT, Vec3.UP, Vec3(0f, 0f, 1f))) for (sign in listOf(1f, -1f)) {
            fun opacity(distance: Float) = ImmersiveGeometry.exteriorOpacity(axis * (sign * distance), 1.5)
            assertEquals(0f, opacity(0.8f), 0f)
            assertEquals(0f, opacity(0.70f), 0f)
            assertTrue(opacity(0.63f) in 0.3f..0.6f)
            assertTrue(opacity(0.45f) in 0.80f..0.99f)
            assertEquals(0f, opacity(0.75f), 0f)
        }
        assertEquals(0f, ImmersiveGeometry.exteriorOpacity(Vec3(Float.NaN, 0f, 0f), 1.5), 0f)
    }

    @Test
    fun spiralAndCloudsSharePlaneAndClippedDiskPreservesItsCoordinates() {
        val galaxy = ImmersiveStructure("ic:galaxy:2:1", ImmersiveTier.GALAXY, "G", Vec3.ZERO, 0.01)
        val disk = ImmersiveDisk(galaxy.id.hashCode().toLong())
        val children = ImmersiveStructureSource.structuresOf(galaxy, params, null)
        assertTrue(children.all { abs(Vec3.dot(disk.axis, it.centerM)) < 0.06f })
        val field = ImmersiveField()
        field.prepare(ImmersiveSceneFog.of(galaxy.tier, ImmersiveFog.paletteFor(galaxy), Vec3.ZERO, 1.0, 1f, disk.seed))
        assertEquals(field.disk?.axis, disk.axis)
        val view = ImmersiveFieldView(Vec3.UP, Vec3(0.3f, 0.14f, -0.4f), 1.7f, 0.75f)
        val polygon = disk.polygon(view)
        assertTrue(polygon.size >= 3)
        for (v in polygon) {
            assertTrue(ImmersiveGeometry.isInsideCube(v * view.scale + view.offset, 1.5001))
            assertEquals(0f, Vec3.dot(v, disk.axis), 1e-5f)
        }
        val pixels = disk.pixels()
        assertEquals(0xff000000.toInt(), pixels.first())
        val middle = (ImmersiveDisk.SIDE / 2) * (ImmersiveDisk.SIDE + 1)
        assertTrue((pixels[middle] and 255) > 170)
        assertArrayEquals(pixels, ImmersiveDisk(disk.seed).pixels())
    }
}
