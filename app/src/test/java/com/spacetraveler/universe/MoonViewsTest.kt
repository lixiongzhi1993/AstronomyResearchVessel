package com.spacetraveler.universe

import com.spacetraveler.cockpit.ConsoleNavigationPage
import com.spacetraveler.cockpit.ConsoleScreenLayout
import com.spacetraveler.cockpit.consoleNavigationBodiesOf
import com.spacetraveler.hud.HudSystemDiagramLayout
import com.spacetraveler.hud.hudSystemBodiesOf
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.OrbitRingRefreshGate
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemOrbitRings
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.starmap.immersive.*
import com.spacetraveler.store.StoreCardBody
import com.spacetraveler.store.StoreCardDiagram
import com.spacetraveler.universe.adapter.orbitRingStyleOf
import org.junit.Assert.*
import org.junit.Test

/** T-TEST 以实际星图目标表检查所有基础视图的母星关系和命中几何。 */
class MoonViewsTest {
    private val system = SolarSystem.SYSTEM
    private val targets = ChartFlightMap.bodies(system.id, Vec3.FORWARD)
    private val diagram = hudSystemBodiesOf(system, targets)

    @Test fun bothImmersiveModelsUseLocalOrbitsAndHalfSizes() {
        val root = ImmersiveStructure("local/Sol", ImmersiveTier.PLANETARY_SYSTEM, "太阳系", Vec3.ZERO, 0.1)
        val items = ChartFlightMap.bodyItems(root, targets, 1.0)
        assertEquals(47, items.size)
        for (preview in listOf(false, true)) {
            val model = ImmersiveSystem.of(items, preview = preview)
            assertEquals(46, model.orbits.size)
            val primary = model.orbits.first()
            for (moon in system.moons) {
                val child = model.balls[items.indexOfFirst { it.flightTarget?.id == moon.name }]
                val parent = model.balls[items.indexOfFirst { it.flightTarget?.id == moon.parentName }]
                val center = Vec3(parent.x, parent.y, parent.z)
                val offset = Vec3(child.x, child.y, child.z) - center
                val orbit = model.orbits.single { it.center == center && kotlin.math.abs(it.radius - offset.length()) < 1e-5f }
                assertEquals(parent.radius * 0.5f, child.radius, 1e-6f)
                assertTrue(orbit.radius > child.radius + parent.radius)
                assertEquals(primary.thickness * 0.5f, orbit.thickness, 1e-7f)
                assertEquals(ImmersiveFogColor(1f, 0.6f, 0.6f), orbit.color)
                assertEquals(0f, (offset - orbit.u * orbit.radius).length(), 1e-5f)
            }
        }
    }

    @Test fun skyOrbitUsesCruiseFrameAndParentColorEvenWhenLocked() {
        val host = SystemSkyFromCruise.planetCentersLocalAuDouble(system)[SolarSystem.EARTH_INDEX]
        val eye = SystemCruiseState(host.x, 0.01, host.z)
        val bodies = SystemSkyFromCruise.bodiesOf(system, eye, Vec3.FORWARD)
        val luna = bodies.single { it.bodyId == "月球" }
        for (locked in listOf(false, true)) {
            val paths = SystemOrbitRings.moonPathsOf(system, eye, Vec3.FORWARD, "月球".takeIf { locked })
            val path = paths.first()
            assertTrue(Vec3.dot(luna.direction, path.directions.first()) > 0.999999f)
            val style = orbitRingStyleOf(locked)
            assertEquals(style.tint, path.tint)
            assertEquals(style.halfWidthDegrees * 0.5f, path.halfWidthDegrees, 0f)
            assertTrue(path.fades.any { it > 0f })
            assertTrue(Vec3.dot(path.directions.first(), path.directions.last()) > 0.999999f)
        }
        val gate = OrbitRingRefreshGate()
        assertTrue(gate.shouldRefresh(eye, null, 46))
        assertTrue(gate.shouldRefresh(eye.copy(yAu = 0.01001), null, 46, nearestHostAu = 0.01))
    }

    @Test fun arrivalAndVirtualLabelsRemainConsistent() {
        val sample = (0..100).asSequence().map { PlanetarySystemGenerator.generate("moon-$it", 31L) }
            .first { it.moons.isNotEmpty() }
        for (system in listOf(this.system, sample)) {
            val arrival = SystemSkyLayout.bodiesOf(system, Vec3.FORWARD)
            val cruise = SystemSkyFromCruise.bodiesOf(system, SystemCruiseState.dockedAt(1.0), Vec3.FORWARD)
            val table = SystemBodyTable.bodiesOf(system, Vec3.FORWARD, SystemSkyFromCruise.planetCentersLocalAuDouble(system),
                SystemSkyFromCruise.moonsWithCentersLocalAu(system))
            for (moon in system.moons) {
                val icon = arrival.single { it.bodyId == moon.name }
                val parent = arrival.single { it.bodyId == moon.parentName }
                assertEquals(parent.halfAngleDegrees * 0.5f, icon.halfAngleDegrees, 0f)
                assertEquals(icon.label, cruise.single { it.bodyId == moon.name }.label)
                assertNotNull(SystemBodyTable.find(table, icon.label))
            }
        }
    }

    @Test fun hudStoreAndConsoleHitVisibleMoonsAfterRedistributingPlanetOrbits() {
        val original = hudSystemBodiesOf(system.copy(moons = emptyList()), targets)
        val primary = diagram.filter { it.moon == null }
        assertEquals(original.map { it.targetId }, primary.map { it.targetId })
        assertEquals(original.map { it.azimuthDegrees }, primary.map { it.azimuthDegrees })
        assertTrue(original.zip(primary).any { (before, after) -> before.orbitFraction != after.orbitFraction })
        assertEquals(33, diagram.count { it.moon != null })
        val cards = diagram.map { body ->
            StoreCardBody(body.name, body.name, body.kindLabel, body.orbitFraction, body.azimuthDegrees,
                body.tintArgb, body.moon?.parentId, body.isCenter, body.moon, body.bodyFraction)
        }
        assertEquals(47, StoreCardDiagram.diagramBodies(cards).size)
        val console = consoleNavigationBodiesOf(system, targets, "土卫六")
        assertEquals("土卫六", console.single { it.selected }.id)
        val page = ConsoleNavigationPage("Sol", "行星系", console, null, null)
        for ((index, body) in diagram.withIndex()) {
            val hit = HudSystemDiagramLayout.pointOf(body)
            assertEquals(index, HudSystemDiagramLayout.bodyAt(hit, diagram))
            val point = StoreCardDiagram.pointPx(cards[index], 640, 360)
            assertTrue(point.x in 0f..640f && point.y in 0f..360f)
            assertEquals(cards[index], StoreCardDiagram.hitTest(cards, point.x, point.y, 640, 360))
            val (x, y) = ConsoleScreenLayout.planetPixelOf(console[index])
            val uv = ConsoleScreenLayout.Point(x / ConsoleScreenLayout.TEXTURE_WIDTH_PX, y / ConsoleScreenLayout.TEXTURE_HEIGHT_PX)
            assertEquals(console[index], ConsoleScreenLayout.planetAt(page, uv))
        }
    }
}
