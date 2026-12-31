package com.spacetraveler.universe

import com.spacetraveler.cockpit.ConsoleScreenLayout
import com.spacetraveler.cockpit.consoleNavigationBodiesOf
import com.spacetraveler.hud.HudSystemDiagramLayout
import com.spacetraveler.hud.hudSystemBodiesOf
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.*
import com.spacetraveler.store.StoreCardBody
import com.spacetraveler.store.StoreCardDiagram
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln1p

/** T-TEST 对任意相位都应成立。对比整圈包络，不能只按截图里某一刻的卫星球心算。 */
class OrbitDiagramTest {
    private val solar = SolarSystem.SYSTEM
    private val host = ImmersiveStructure("local/Sol", ImmersiveTier.PLANETARY_SYSTEM, "太阳系", Vec3.ZERO, 0.18)
    private val targets = ChartFlightMap.bodies(solar.id, Vec3.FORWARD)

    private fun checkBands(system: PlanetarySystem) {
        val layout = requireNotNull(system.orbitDiagram)
        val rows = (system.planets.map { it.name to it.semiMajorAxisAu } +
            system.companions.map { it.name to it.semiMajorAxisAu })
            .sortedWith(compareBy<Pair<String, Double>> { it.second }.thenBy { it.first })
        var previous = 0f
        for ((id, _) in rows) {
            val center = requireNotNull(layout.fraction(id))
            val satellites = system.moonDiagrams.values.filter { it.parentId == id }.sortedBy { it.index }
            val planet = layout.bodyFraction
            var reach = if (system.companions.any { it.name == id }) 1.65f * planet else planet
            var last = 0f
            for (moon in satellites) {
                val ring = moon.distance(planet)
                assertTrue(ring > planet * 1.5f && ring > last)
                assertTrue(ring <= planet * 3.551f)
                reach = ring + 0.5f * planet
                last = ring
            }
            assertTrue("${system.id} $id", center - reach > previous)
            previous = center + reach
        }
        assertTrue(previous < 1f)
    }

    @Test fun generatedSystemsReserveBothEdgesAndOrderByActualRadius() {
        var active = 0
        var empty = 0
        for (i in 0 until 256) {
            val s = PlanetarySystemGenerator.generate("lane-$i", 231L)
            if (s.moons.isEmpty()) {
                assertNull(s.orbitDiagram)
                empty++
            } else {
                checkBands(s)
                active++
            }
        }
        assertTrue(active > 0 && empty > 0)
        println("orbit systems active=$active empty=$empty")
        checkBands(solar)
        val crowded = solar.copy(planets = solar.planets.reversed().map { it.copy(semiMajorAxisAu = 2.0) })
        checkBands(crowded)
    }

    @Test fun solarChartLeavesRoomForEveryMoonAndKeepsShipAndPreviewOnTheirBodies() {
        for (half in listOf(0.5, 0.75, 1.0, 4.0)) {
            val items = ChartFlightMap.bodyItems(host, targets, half)
            val byId = items.associateBy { it.flightTarget!!.id }
            val normal = byId.getValue("地球").body!!.orbitNormal
            assertTrue(normal.y > 0.8f && normal.z > 0.3f)
            val preview = previewBodies(host, items)
            val model = ImmersiveSystem.of(items, preview = true)
            val full = ImmersiveSystem.of(items)
            assertEquals(46, full.orbits.size)
            for (diagram in listOf(full, model)) {
                val width = diagram.orbits.first { it.center == Vec3.ZERO }.thickness
                for (rings in diagram.orbits.filter { it.center != Vec3.ZERO }.groupBy { it.center }.values) {
                    for (ring in rings) assertEquals(width / 2, ring.thickness, 1e-7f)
                    for ((a, b) in rings.sortedBy { it.radius }.zipWithNext()) {
                        assertTrue(b.radius - a.radius > a.thickness + b.thickness)
                    }
                }
            }
            assertTrue(full.extent <= half)
            for ((i, item) in items.withIndex()) {
                assertEquals(0f, Vec3.dot(item.centerM, normal), 0.000002f)
                val ship = requireNotNull(DiagramProjection.ship(requireNotNull(item.orbitSourceAu), items))
                assertEquals(item.name, 0f, (ship - item.centerM).length(), 0.000003f)
                val ball = model.balls[i]
                assertEquals(0f, (preview[i].centerM - Vec3(ball.x, ball.y, ball.z) * host.radiusM.toFloat()).length(), 1e-6f)
                val moon = solar.moonDiagrams[item.flightTarget!!.id] ?: continue
                val parent = byId.getValue(moon.parentId)
                val orbit = (item.centerM - parent.centerM).length()
                val gap = solar.planets.filter { it.name != moon.parentId }
                    .minOf { abs(byId.getValue(it.name).centerM.length() - parent.centerM.length()) }
                assertTrue(orbit + item.radiusM + 0.00105 < gap)
                assertTrue(orbit < 0.55f * gap)
                assertEquals(preview[i].moonOrbitCenterM, preview[items.indexOf(parent)].centerM)
                assertEquals(parent.radiusM / 2, item.radiusM, 1e-7)
            }
            if (half == 0.75) {
                val outer = solar.planets.maxOf { it.semiMajorAxisAu }
                for (planet in solar.planets.sortedBy { it.semiMajorAxisAu }) {
                    val id = planet.name
                    val p = byId.getValue(id)
                    val family = solar.moonDiagrams.values.filter { it.parentId == id }
                    val oldR = half * 0.86 * ln1p(planet.semiMajorAxisAu * 10) / ln1p(outer * 10)
                    val oldM = family.maxOfOrNull { 0.012 * (2.35 + 5.2 * it.index / maxOf(3, it.count - 1)) } ?: 0.0
                    val newM = family.maxOfOrNull { it.distance(p.radiusM.toFloat()) } ?: 0f
                    println("band,$id,${family.size},$oldR,$oldM,${p.centerM.length()},$newM,${p.radiusM}")
                }
            }
        }
    }

    @Test fun flatPanelsKeepTheOuterEdgesOfAllSatelliteIconsAwayFromOtherPlanetLines() {
        val hud = hudSystemBodiesOf(solar, targets)
        val cockpit = consoleNavigationBodiesOf(solar, targets, null)
        val cards = hud.map { b ->
            StoreCardBody(b.name, b.name, b.kindLabel, b.orbitFraction, b.azimuthDegrees, b.tintArgb,
                b.moon?.parentId, b.isCenter, b.moon, b.bodyFraction)
        }
        val console = ConsoleScreenLayout
        val display = HudSystemDiagramLayout
        val card = StoreCardDiagram
        val (cx, cy) = console.navDiagramCenterPx()
        fun consoleRadius(i: Int): Float {
            val (x, y) = console.parentPixelOf(cockpit[i])
            return hypot(x - cx, y - cy)
        }
        for ((i, satellite) in hud.withIndex()) {
            val parentId = satellite.moon?.parentId ?: continue
            val h = hud.indexOfFirst { it.targetId == parentId }
            val (x, y) = console.planetPixelOf(cockpit[i])
            val (a, b) = console.parentPixelOf(cockpit[i])
            for (j in solar.planets.indices) {
                if (j == h) continue
                val gap = abs(display.radiusOf(hud[h]) - display.radiusOf(hud[j]))
                assertTrue(display.radiusOf(satellite) + display.bodyRadiusOf(satellite) * 0.5f < gap)
                assertTrue(hypot(x - a, y - b) + console.navBodyRadiusPx(cockpit[i]) * 0.5f < abs(consoleRadius(j) - consoleRadius(h)))
                for (width in listOf(240, 640, 1100)) {
                    fun r(k: Int) = card.orbitRadiusPx(cards[k], width, 400)
                    assertTrue(r(i) + card.bodyRadiusPx(cards[i], width, 400) * 0.5f < abs(r(j) - r(h)))
                }
            }
        }
    }

    @Test fun generatedOrbitsRespectBothNearbyPlanetsAndCompanionsWithoutMovingCatalogMoons() {
        val earth = solar.planets.single { it.name == "地球" }
        val near = earth.semiMajorAxisAu + 0.0001
        val neighbor = earth.copy(name = "near", semiMajorAxisAu = near)
        val companion = CompanionBody("B", SystemCenterKind.STAR, near, 1.0)
        val pair = solar.copy(planets = listOf(earth, neighbor), moons = emptyList())
        val binary = pair.copy(planets = listOf(earth), companions = listOf(companion))
        for (system in listOf(pair, binary)) {
            val limit = MoonModel.outerLimitKm(system, earth)
            assertEquals(0.00004 * MoonModel.KM_PER_AU, limit, 0.001)
            assertTrue(limit < MoonModel.innerLimitKm(earth))
            for (seed in 0L..40L) assertTrue(MoonModel.forSystem(system, seed).isEmpty())
        }
        checkBands(solar.copy(companions = listOf(companion)))
        val reverse = solar.copy(planets = solar.planets.reversed(), moons = solar.moons.reversed())
        assertEquals(solar.moonDiagrams, reverse.moonDiagrams)
        for (p in solar.planets) assertEquals(solar.orbitDiagram!!.fraction(p.name), reverse.orbitDiagram!!.fraction(p.name))
    }

    @Test fun seedPopulationReservesTheSpaceOnBothSidesOfEachPlanet() {
        var active = 0
        var total = 0
        var maxRatio = 0.0
        var maxFamily = 0
        for (i in 0 until 8192) {
            val system = PlanetarySystemGenerator.generate("extent-$i", i * 738569L)
            if (system.moons.isEmpty()) continue
            checkBands(system)
            active++
            total += system.moons.size
            for (family in system.moons.groupBy { it.parentName }) {
                maxFamily = maxOf(maxFamily, family.value.size)
                val a = system.planets.single { it.name == family.key }.semiMajorAxisAu
                val gap = system.planets.filter { it.name != family.key }.minOfOrNull { abs(it.semiMajorAxisAu - a) } ?: continue
                val ratio = family.value.maxOf { it.orbitRadiusAu } / gap
                assertTrue(ratio <= 0.400001)
                maxRatio = maxOf(maxRatio, ratio)
            }
        }
        assertTrue(active > 0 && active < 8192 && maxFamily > 1)
        println("seed-sweep n=8192 active=$active moons=$total maxFamily=$maxFamily maxRatio=$maxRatio")
    }

    @Test fun allPanelsUseTheSameDirectionsAsTheTiltedChartAndTheSameLocalOrigin() {
        for (key in listOf(solar.id) + (0..23).map { "chart:group/1014/g0/s$it" }) {
            val system = PlanetarySystemSources.systemOf(key)
            val target = ChartFlightMap.bodies(key, Vec3.FORWARD)
            val chart = ChartFlightMap.bodyItems(host, target, 0.75).associateBy { it.flightTarget!!.id }
            val hud = hudSystemBodiesOf(system, target)
            val cockpit = consoleNavigationBodiesOf(system, target, null)
            for (body in cockpit) {
                val flat = hud.single { it.targetId == body.id }
                val item = chart.getValue(body.id)
                val direction = item.centerM - (item.moonOrbitCenterM ?: Vec3.ZERO)
                if (direction.length() < 1e-6f) continue
                val hp = HudSystemDiagramLayout.pointOf(flat)
                val ho = HudSystemDiagramLayout.originOf(flat)
                val h = Vec3(hp.u - ho.u, 0f, (hp.v - ho.v) / HudSystemDiagramLayout.V_PER_U).normalized()
                val (px, py) = ConsoleScreenLayout.planetPixelOf(body)
                val (ox, oy) = if (body.moon != null) ConsoleScreenLayout.parentPixelOf(body)
                    else ConsoleScreenLayout.navDiagramCenterPx()
                val c = Vec3(px - ox, 0f, py - oy).normalized()
                val z = if (system.orbitDiagram == null) direction.z else direction.z / DiagramProjection.NORMAL.y
                val visual = Vec3(direction.x, 0f, z).normalized()
                assertTrue(body.id, Vec3.dot(h, visual) > 0.9999f)
                assertTrue(body.id, Vec3.dot(c, visual) > 0.9999f)
                if (key == solar.id && body.id == "土卫六")
                    println("Titan u=${px / ConsoleScreenLayout.TEXTURE_WIDTH_PX} v=${py / ConsoleScreenLayout.TEXTURE_HEIGHT_PX}")
            }
        }
    }
}
