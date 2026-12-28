package com.spacetraveler.starmap

import com.spacetraveler.flight.AttitudeFrame
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.IntergalacticOffset
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.ArrivalApproach
import com.spacetraveler.navigation.HeadingFrameBridge
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.starmap.immersive.ChartFlightMap
import com.spacetraveler.tablet.GalaxyFlightTrack
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.*
import org.junit.Test

class ChartLegsTest {
    private val group = GalaxyGroupRecord(1014, 12, ChartVector(301.0, 52.25, -7.0))
    private val other = GalaxyGroupRecord(2690, 8, ChartVector(300.9, -60.5, 7.0))
    private val chart = ChartCatalog(listOf(group, other), IntArray(0), IntArray(0))
    private val targets = WarpTargeting(ChartUniverse.targetsOf(group) + ChartUniverse.targetsOf(other))
    private val from = targets.targetById(StarMapTargets.systemIdOf(1014, 2))!!
    private val to = targets.targetById(StarMapTargets.systemIdOf(1014, 0))!!
    private val here = targets.locationAfterArrival(from)
    private val there = targets.locationAfterArrival(to)
    private val stars = ChartStarField.headStars(1014, 3)
    private val delta = stars[0].offsetMpc - stars[2].offsetMpc
    private val direction = ChartDirection.stageDirection(delta)
    private val distance = delta.length() * StarMapScale.LY_PER_MPC
    private val legs = ChartLegs { chart }

    @Test
    fun sameGalaxyLegIsIndependentOfTheDistanceToEarthAndIsReversible() {
        val s = FlightSession(targeting = targets, initialLocation = here, bearingsAt = legs::at)
        val outbound = s.legTo(to)
        assertTrue(distance in 1000.0..100000.0)
        assertEquals(distance, outbound.distanceLightYears, 1e-5)
        assertTrue((direction - outbound.direction).length() < 1e-5f)
        assertTrue(s.lockTarget(outbound))
        assertEquals(outbound, s.warpTarget())
        assertEquals(outbound, s.navigationTarget())
        val back = legs.at(there, null)!!(from)!!
        assertEquals(distance, back.distanceLightYears, 1e-5)
        assertTrue((back.direction + outbound.direction).length() < 1e-5f)
        assertTrue(to.distanceLightYears > 900_000_000.0)
        assertSame(to, targets.targetById(to.id))
    }

    @Test
    fun theSameStarHasOneCatalogFrameAndDifferentArrivalRays() {
        val s = FlightSession(targeting = targets, initialLocation = here, bearingsAt = legs::at)
        assertTrue(s.lockTarget(to))
        val landing = s.plannedLanding!!
        assertEquals(to, landing.system)
        assertTrue((direction - landing.centerDirection).length() < 1e-5f)
        val system = PlanetarySystemSources.systemOf(to.id)
        val frame = ArrivalApproach.frameOf(system.id, landing.system.direction)
        val original = ArrivalApproach.preload(system, landing.copy(centerDirection = frame), 0.1)
        for (axis in listOf(direction, -direction, Vec3.UP, -Vec3.UP, frame, -frame)) {
            val ingress = landing.copy(centerDirection = axis)
            val dock = ArrivalApproach.approachFrom(frame, axis, 0.1)
            val preview = ArrivalApproach.preload(system, ingress, 0.1)
            assertEquals(original.map { it.label }, preview.map { it.label })
            assertEquals(original.map { it.bodyId }, preview.map { it.bodyId })
            assertEquals(ingress.centerName, landing.centerName)
            for (distance in listOf(100.0, 1.0, 0.1)) {
                val ship = ArrivalApproach.alongArrival(dock, distance)
                val visible = SystemSkyFromCruise.bodiesOf(system, ship, frame)
                assertEquals(distance, ship.distanceToStarAu(), 1e-9)
                assertTrue((axis - visible.first().direction).length() < 1e-5f)
                assertEquals(preview.map { it.label }, visible.map { it.label })
            }
        }
        assertEquals(Vec3.FORWARD, ArrivalApproach.frameOf(SolarSystem.ID, direction))
    }

    @Test
    fun integratingTheLegReachesTheIndependentDiskLandingBeforeReanchoring() {
        val track = GalaxyFlightTrack()
        track.advance(here, 0.0, DoubleVec3.ZERO, false, null)
        val leg = legs.at(here, null)!!(to)!!
        val axis = with(leg.direction) { DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble()) }
        track.advance(here, leg.distanceLightYears, axis, true, here.galaxyId)
        val end = track.follow.odometry.rawObserver!!
        val expected = track.placement!!.landing(to.id)!!
        assertEquals(expected.heightKpc, end.heightKpc, 0.0001)
        assertEquals(expected.radiusKpc, end.radiusKpc, 0.0001)
        // 航行中方位连续累计，落点的 atan2 在 ±180° 回绕。
        assertEquals(0.0, Math.IEEEremainder(end.azimuthDegrees - expected.azimuthDegrees, 360.0), 0.001)
    }

    @Test
    fun surfaceHeadingAndCandidateUseSkyEvenWhenTheBodyBasisIsRotated() {
        val star = Vec3(0.4f, 0.78f, -0.25f).normalized()
        val sky = FlightState().withShipAttitude(FlightQuat.facing(direction))
        val body = HeadingFrameBridge.inFrame(sky, star, AttitudeFrame.BODY)
        assertTrue((body.headingDirection() - direction).length() > 0.1f)
        val s = FlightSession(
            initialState = body, targeting = targets, initialLocation = here, bearingsAt = legs::at,
            inSky = { HeadingFrameBridge.inFrame(it, star, AttitudeFrame.SKY) },
        )
        s.advanceBy(0.016f)
        assertEquals(to.id, s.headingCandidate?.target?.id)
        assertEquals(to.id, s.acquireStructuralTarget(direction, 0.1f)?.target?.id)
        assertTrue(s.lockHeadingCandidate())
        assertEquals(distance, s.warpTarget()!!.distanceLightYears, 1e-5)
        assertEquals(AttitudeFrame.BODY, s.state.value.attitudeFrame)
    }

    @Test
    fun chartAndImmersiveMemberOffsetsDoNotLoseDepthAtLongRange() {
        val path = ChartFlightMap.path("chart:group/1014/g3/s7", chart, true)
        val end = StarMapTargets.positionOf(path.last().id, chart)!!
        val leg = legs.at(here, null)!!(path.last())!!
        val diff = end - StarMapTargets.positionOf(from.id, chart)!!
        assertEquals(diff.length() * StarMapScale.LY_PER_MPC, leg.distanceLightYears, 1e-5)
        assertTrue((leg.direction - ChartDirection.stageDirection(diff)).length() < 1e-5f)
        val center = StarMapTargets.clusterTargetOf(other)!!
        val next = legs.at(here, null)!!(center)!!
        val d = other.positionMpc - group.positionMpc - stars[2].offsetMpc
        assertEquals(d.length() * StarMapScale.LY_PER_MPC, next.distanceLightYears, 1e-5)
        assertTrue((next.direction - ChartDirection.stageDirection(d)).length() < 1e-5f)
    }

    @Test
    fun solarReturnAndVoidMotionAreExpressedInChartAxesExactlyOnce() {
        val start = UniversalPosition(364.0, -1452.0, 2051.0)
        val toward = HomeReturnTargets.of(start).last()
        val resolved = legs.at(WarpLocation(), start)!!(toward)!!
        assertEquals(toward, resolved)
        val offset = IntergalacticOffset.ZERO.advancedBy(ChartDirection.chartAxis(toward.direction), toward.distanceLightYears)
        assertTrue(offset.from(start).lengthLy < 0.001)
        assertEquals(Vec3.ZERO, ChartDirection.chartAxis(Vec3.ZERO))
        val away = legs.at(WarpLocation(), start)!!(to)!!
        val moved = legs.at(WarpLocation(), UniversalPosition(95000.0, 0.0, 0.0))!!(to)!!
        assertNotEquals(away.distanceLightYears, moved.distanceLightYears, 1.0)
    }

    @Test
    fun localBodiesUnknownCatalogsAndCoincidentCentersKeepTheirOwnGeometry() {
        assertNull(legs.at(WarpLocation(galaxyId = HomeGalaxy.ID, systemId = SolarSystem.ID), null))
        val proj = legs.at(here, null)!!
        assertNull(proj(to.copy(kind = WarpTargetKind.MOON)))
        assertNull(proj(to.copy(id = "unknown")))
        assertNull(proj(from))
        val cluster = StarMapTargets.clusterTargetOf(group)!!
        val galaxy = StarMapTargets.galaxyTargetOf(group)!!
        assertNull(legs.at(targets.locationAfterArrival(cluster), null)!!(galaxy))
        assertNull(ChartLegs { null }.at(here, null))
    }
}
