package com.spacetraveler.tablet

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteRunner
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.autopilot.routeRunInfoOf
import com.spacetraveler.cockpit.ConsoleAutopilotPage
import com.spacetraveler.cockpit.ConsoleDriveStatus
import com.spacetraveler.cockpit.ConsoleScreenTab
import com.spacetraveler.cockpit.TargetLabelFacing
import com.spacetraveler.companion.FlightAnnouncements
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.*
import org.junit.Test

class FlightRouteTest {
    private val earth = WarpTarget("earth", "地球", WarpTargetKind.PLANET, Vec3.FORWARD, 0.1, "Sol")
    private val mars = earth.copy(id = "mars", name = "火星")
    private val moon = earth.copy(id = "moon", name = "月球", kind = WarpTargetKind.MOON)

    @Test fun singleAimAndRetargetingKeepExplicitActionsAndTail() {
        val one = routeWithAim(RouteDraft.EMPTY, null, earth)
        assertEquals(earth.flyby(), one.waypoints.single())
        val landing = one.toggled(0).append(moon.flyby())
        assertEquals(RouteAction.LAND, landing.waypoints.first().action)
        assertSame(landing, routeWithAim(landing, earth, mars))
        assertSame(landing, routeWithAim(landing, null, mars))
        assertEquals(landing.without(0), routeWithAim(landing, moon, null))
        val changed = routeWithAim(landing, mars, earth)
        assertEquals(listOf(mars.flyby(), moon.flyby()), changed.waypoints)
        assertEquals(moon.flyby(), changed.moved(1, 0).waypoints.first())
        assertSame(changed, changed.moved(0, -1))
        val parent = earth.copy(id = "Sol", kind = WarpTargetKind.PLANETARY_SYSTEM, parentId = "MilkyWay")
        assertSame(landing, routeWithAim(landing, parent, null))
        val structural = RouteDraft(listOf(parent.flyby()))
        assertSame(structural, structural.toggled(0))
    }

    @Test fun restoredLockPrefersRouteDraftFirstStopOverStaleFlightSave() {
        // 草稿首站与同步写盘的玩家计划一致，旧存档锁定（定时写盘）不能顶掉它（BUG-0412）。
        val draft = RouteDraft(listOf(mars.flyby()))
        assertEquals(
            RestoredLockSource.DraftFirstStop(mars.flyby()),
            restoredLockSource(draft, "chart:group/5064336"),
        )
        assertEquals(
            RestoredLockSource.DraftFirstStop(mars.flyby()),
            restoredLockSource(draft, null),
        )
        // 以草稿首站作为恢复后的锁定目标时，显示路线保持玩家保存的草稿不变。
        assertSame(draft, routeWithAim(draft, mars, null))
        // 草稿为空时才用飞行存档里的锁定兜底。
        assertEquals(
            RestoredLockSource.SavedLock("chart:group/5064336"),
            restoredLockSource(RouteDraft.EMPTY, "chart:group/5064336"),
        )
        assertEquals(RestoredLockSource.None, restoredLockSource(RouteDraft.EMPTY, null))
    }

    @Test fun persistStableIdsAndReadLegacyPlans() {
        val first = earth.flyby().copy(chartId = "local/Sol/body/earth", offset = Vec3.UP)
        val route = RouteDraft(listOf(first, mars.flyby()))
        assertEquals(route, RouteDraft.decode(route.encode()))
        assertFalse(first.matches(earth.copy(parentId = "AnotherSystem")))
        assertTrue(first.matches(earth.copy(name = "Earth")))
        assertTrue(RouteDraft.decode("LAND|地球|0|12")!!.waypoints.single().matches(earth))
        assertNull(RouteDraft.decode("FLYBY|a|1|2|t|s|p|NaN,0,1"))
    }

    @Test fun removeBeforeOrAfterCursorPreservesActiveLeg() {
        val runner = RouteRunner(RouteDraft(listOf(earth.flyby(), moon.flyby(), mars.flyby(), earth.flyby())).plan())
        assertTrue(runner.start())
        runner.noteFlybyPassed()
        runner.noteNavigationFailed(RouteSkipReason.UNREACHABLE)
        assertFalse(runner.removeOther(2))
        assertTrue(runner.removeOther(3))
        assertTrue(runner.removeOther(0))
        assertEquals(1, runner.currentIndex)
        assertEquals(mars.flyby(), runner.current)
        assertEquals(0, runner.skippedWaypoints.single().waypointIndex)
        runner.noteFlybyPassed()
        assertTrue(runner.isFinished)
    }

    @Test fun trayAndReticleUseOneSampleWithImmediateIdentityChanges() {
        val projection = TargetProjection()
        var calls = 0
        fun show(target: WarpTarget?, now: Long) = projection.update(target, null, "zh", now, { it }, { "${++calls} km" })
        show(earth, 0)
        val model = projection.page
        show(earth, 4_999_999_999L)
        assertEquals("1 km", projection.text?.distanceText)
        show(earth, 5_000_000_000L)
        assertSame(model, projection.page)
        assertEquals("2 km", projection.text?.distanceText)
        show(mars, 5_010_000_000L)
        assertEquals("火星", projection.page?.name)
        assertEquals("3 km", projection.text?.distanceText)
        show(null, 5_020_000_000L)
        assertNull(projection.page)
        assertNull(projection.text)
        show(mars, 5_030_000_000L)
        assertEquals(4, calls)
    }

    @Test fun labelDoesNotReadEyePosePerFrameOrRewriteStableRotation() {
        val facing = TargetLabelFacing()
        assertEquals(Vec3.UP, facing.sample(0) { Vec3.UP })
        assertNull(facing.sample(199_999_999L) { error("不应计算眼位") })
        assertNull(facing.sample(200_000_000L) { Vec3(0.001f, 1f, 0f) })
        assertEquals(Vec3.FORWARD, facing.sample(400_000_000L) { Vec3.FORWARD })
        facing.hide()
        assertEquals(Vec3.UP, facing.sample(400_000_001L) { Vec3.UP })
    }

    @Test fun cockpitFollowsCursorBeyondFirstFourStops() {
        val page = ConsoleAutopilotPage(List(12) { it.toString() }, 9, true, null, false, true)
        assertEquals("驾驶", ConsoleScreenTab.AUTOPILOT.label)
        assertEquals(8..11, page.visibleStops)
        assertTrue(page.copy(stops = emptyList()).visibleStops.isEmpty())
    }

    @Test fun finalMarsFlybyLeavesOnlyAnAimPreviewUntilRestarted() {
        val locked = routeWithAim(RouteDraft.EMPTY, mars, null)
        val runner = RouteRunner(locked.plan())
        fun page(route: RouteDraft, aim: WarpTarget?, startAllowed: Boolean = true) =
            consoleAutopilotPageOf(
                route, aim, routeRunInfoOf(runner), startAllowed, ConsoleDriveStatus.MANUAL,
                notice = null, remaining = null, travelPhase = null,
            )

        assertTrue(runner.start())
        val flying = page(locked, mars)
        assertEquals(listOf("火星"), flying.stops)
        assertEquals(listOf("飞越"), flying.actions)
        assertNull(flying.previewTarget)
        assertFalse(flying.canStart)

        runner.noteFlybyPassed()
        assertTrue(runner.isFinished)
        val preview = page(RouteDraft.EMPTY, mars)
        assertEquals("瞄准", preview.phaseText)
        assertEquals("火星", preview.previewTarget)
        assertTrue(preview.stops.isEmpty())
        assertTrue(preview.actions.isEmpty())
        assertTrue(preview.visibleStops.isEmpty())
        assertTrue(preview.canStart)
        assertFalse(page(RouteDraft.EMPTY, mars, startAllowed = false).canStart)
        assertFalse(page(RouteDraft.EMPTY, null).canStart)
        assertEquals(locked, routeWithAim(RouteDraft.EMPTY, null, mars))
    }

    @Test fun localBodyUsesApproachAndMissingBodiesTimeOut() {
        val session = FlightSession(initialLocation = WarpLocation(systemId = "Sol"))
        session.setSystemBodies(listOf(earth))
        val runner = RouteRunner(RouteDraft(listOf(earth.flyby())).plan())
        runner.start()
        val travel = RouteTravel()
        assertFalse(travel.advance(session, runner, 0.1f) { null })
        session.setSystemBodies(emptyList())
        repeat(16) { travel.advance(session, runner, 1f) { null } }
        assertTrue(runner.isFinished)
        assertEquals(RouteSkipReason.UNREACHABLE, runner.skippedWaypoints.single().reason)
    }

    @Test fun remoteDepartureTurnsBeforeThrustAndAcceleratesWhileDetouring() {
        val cluster = WarpTarget("cluster:test", "测试团", WarpTargetKind.GALAXY_CLUSTER, Vec3.RIGHT, 1.0e8)
        val session = FlightSession(targeting = WarpTargeting(listOf(cluster)))
        val runner = RouteRunner(RouteDraft(listOf(cluster.flyby())).plan())
        runner.start()
        val travel = RouteTravel()
        travel.advance(session, runner, 0.1f) { cluster }
        assertEquals("对准中", travel.phaseText)
        assertEquals(0.5f, session.throttleLever(), 0.001f)
        assertTrue(session.axis(FlightAxis.YAW) > 0f)
        travel.advance(session, runner, 0.1f, departureAim = Vec3.FORWARD) { cluster }
        assertEquals("绕行中", travel.phaseText)
        assertTrue(session.throttleLever() in 0.51f..0.95f)
        assertEquals(0f, session.axis(FlightAxis.YAW), 0.001f)
        travel.advance(session, runner, 0.1f) { cluster }
        travel.stop(session)
        assertNull(travel.phaseText)
        assertEquals(0f, session.axis(FlightAxis.YAW), 0.001f)
    }

    @Test fun deepSpaceTakeoverReleasesOnlyPilotControlsAndCanResume() {
        val cluster = WarpTarget("chart:group/1014", "星系团 PGC 1014", WarpTargetKind.GALAXY_CLUSTER, Vec3.FORWARD, 5.2e6)
        val session = FlightSession(targeting = WarpTargeting(listOf(cluster)))
        val travel = RouteTravel()
        val runner = RouteRunner(RouteDraft(listOf(cluster.flyby())).plan())
        runner.start()
        val dt = 1f / 60f
        var epoch = session.manualInputEpoch()
        var frames = 0
        while (!session.warp.isInTransit && frames++ < 1800) {
            travel.advance(session, runner, dt) { cluster }
            session.advanceBy(dt)
        }
        assertTrue(session.warp.isInTransit)
        assertEquals(epoch, session.manualInputEpoch())
        session.noteManualInput()
        travel.stop(session, session.manualThrottleSince(epoch))
        assertFalse(session.warp.isInTransit)
        assertEquals(0.5f, session.throttleLever(), 0.001f)
        epoch = session.manualInputEpoch()
        travel.advance(session, runner, dt) { cluster }
        assertEquals("加速中", travel.phaseText)
        assertEquals(1f, session.throttleLever(), 0.001f)
        session.setCockpitThrottleLever(0.62f, 0.62f)
        session.noteManualThrottleInput()
        session.noteManualInput()
        travel.stop(session, session.manualThrottleSince(epoch))
        assertFalse(travel.active)
        assertEquals(0.62f, session.throttleLever(), 0.001f)
        assertFalse(session.manualThrottleSince(session.manualInputEpoch()))
    }

    @Test fun interstellarLegWaitsForDestinationBodiesAndHandsOffLanding() {
        val cluster = WarpTarget("cluster:test", "测试团", WarpTargetKind.GALAXY_CLUSTER, Vec3.FORWARD, 1.0e8)
        val galaxy = WarpTarget("galaxy:test", "测试星系", WarpTargetKind.GALAXY, Vec3.FORWARD, 1.0e6, cluster.id)
        val system = WarpTarget("galaxy:test-S1", "邻系", WarpTargetKind.PLANETARY_SYSTEM, Vec3.FORWARD, 100.0, galaxy.id)
        val session = FlightSession(
            targeting = WarpTargeting(listOf(cluster, galaxy, system)),
            initialLocation = WarpLocation(clusterId = cluster.id, galaxyId = galaxy.id, systemId = "Sol"),
        )
        session.setSystemBodies(listOf(earth))
        val destination = earth.copy(parentId = system.id)
        val landing = destination.flyby().copy(action = RouteAction.LAND, latitudeDegrees = 35.0, longitudeDegrees = 123.0)
        val runner = RouteRunner(RouteDraft(listOf(landing, moon.flyby())).plan())
        runner.start()
        val travel = RouteTravel()
        val dt = 1f / 60f
        var frames = 0
        while (session.location.systemId != system.id && !runner.isFinished && frames++ < 15000) {
            assertTrue(travel.advance(session, runner, dt) { id -> system.takeIf { it.id == id } })
            session.advanceBy(dt)
        }
        assertEquals("phase=${session.warp.phase}, skipped=${runner.skippedWaypoints}", system.id, session.location.systemId)
        // 同名同 ID 的旧系天体不能提前触发降落。
        session.setSystemBodies(listOf(earth))
        repeat(60) { assertTrue(travel.advance(session, runner, dt) { null }) }
        session.setSystemBodies(listOf(destination))
        assertFalse(travel.advance(session, runner, dt) { null })
        assertFalse(travel.active)
        assertEquals(landing, runner.current)
        assertTrue(runner.skippedWaypoints.isEmpty())
    }

    @Test fun remoteEarthKeepsThePlanetAsDestinationDuringTheReturnToSol() {
        val solar = com.spacetraveler.starmap.SkySearchIndex.solarBodies
        val planet = solar.single { it.name == "地球" }
        val home = com.spacetraveler.starmap.HomeReturnTargets.of(
            com.spacetraveler.math.UniversalPosition(0.0, 0.0, 3000.0))
        val sol = home.last()
        val session = FlightSession(
            targeting = WarpTargeting(home),
            initialLocation = WarpLocation(galaxyId = "elsewhere", systemId = "away"),
        )
        assertTrue(session.lockTarget(sol))
        val draft = routeWithAim(RouteDraft.EMPTY, planet, null)
        val display = routeWithAim(draft, session.navigationTarget(), null)
        assertEquals(planet.flyby(), display.waypoints.single())
        val runner = RouteRunner(display.plan())
        runner.start()
        val travel = RouteTravel()
        val dt = 1f / 60f
        var frames = 0
        while (session.location.systemId != "Sol" && !runner.isFinished && frames++ < 18000) {
            travel.advance(session, runner, dt) { id -> home.firstOrNull { it.id == id } }
            session.advanceBy(dt)
        }
        assertEquals("Sol", session.location.systemId)
        assertEquals(com.spacetraveler.universe.HomeGalaxy.ID, session.location.galaxyId)
        session.setSystemBodies(solar)
        assertFalse(travel.advance(session, runner, dt) { null })
        assertTrue(runner.current!!.matches(planet))
        assertTrue(runner.skippedWaypoints.isEmpty())
    }

    @Test fun singleClusterRouteCompletesThroughNormalWarp() {
        val cluster = WarpTarget("cluster:test", "测试团", WarpTargetKind.GALAXY_CLUSTER, Vec3.FORWARD, 1.0e8)
        val session = FlightSession(targeting = WarpTargeting(listOf(cluster)))
        val runner = RouteRunner(RouteDraft(listOf(cluster.flyby())).plan())
        runner.start()
        val travel = RouteTravel()
        var frames = 0
        var status = ""
        val announcements = FlightAnnouncements()
        val clips = mutableListOf<String>()
        fun tick() {
            session.advanceBy(1f / 60f)
            val captured = session.drainArrivals().isNotEmpty()
            announcements.update(session.tier(), session.warp, frames * 1000L / 60, captured)?.let {
                if (it == "slow") assertEquals(ThrottleTier.SUBLIGHT, session.tier())
                clips.add(it)
            }
            if (!runner.isFinished) travel.advance(session, runner, 1f / 60f) { cluster }
            frames++
        }
        while (!runner.isFinished && frames < 15000) {
            if (frames % 600 == 0) status += " $frames ${session.tier()} ${session.warp.phase} ${session.approachPhase} ${session.warpTravelledLightYears}"
            tick()
        }
        assertTrue("phase=${session.warp.phase}, lever=${session.throttleLever()}", runner.isFinished)
        assertTrue("${runner.skippedWaypoints} location=${session.location} frames=$frames $status", runner.skippedWaypoints.isEmpty())
        assertEquals(cluster.id, session.location.clusterId)
        assertFalse(travel.active)
        assertEquals(0.5f, session.throttleLever(), 0.001f)
        repeat(35 * 60) {
            assertEquals(ThrottleTier.SUBLIGHT, session.tier())
            assertEquals(0.0, session.state.value.velocity.forwardKmPerSecond, 0.0)
            tick()
        }
        assertEquals(listOf("slow"), clips.filter { it == "slow" || it == "down0" })
    }

    @Test fun intermediateRemoteWaypointKeepsCruiseForNextLeg() {
        val cluster = WarpTarget("cluster:test", "测试团", WarpTargetKind.GALAXY_CLUSTER, Vec3.FORWARD, 1.0e8)
        val session = FlightSession(initialLocation = WarpLocation(clusterId = cluster.id))
        session.setTier(ThrottleTier.SUPERCRUISE)
        val runner = RouteRunner(RouteDraft(listOf(cluster.flyby(), earth.flyby())).plan())
        runner.start()
        assertTrue(RouteTravel().advance(session, runner, 1f / 60f) { null })
        assertEquals(earth.flyby(), runner.current)
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
    }
}
