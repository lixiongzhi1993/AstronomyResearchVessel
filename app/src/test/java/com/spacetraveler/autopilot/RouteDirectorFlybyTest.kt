package com.spacetraveler.autopilot

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `FLYBY` 航点的回归锁（需求 2026-11-30：观察土星图形星环）。
 *
 * 三件事必须钉住：
 * 1. 飞越航点交出去的**观测距离是 8 R**（进接近壳 1.05 R 会穿进光环）；
 * 2. 到点只报 `FLYBY_PASSED` 就前进，**不请求降落、不进等落点**；
 * 3. 最后一点是飞越时航线直接结束，不请求起飞。
 */
class RouteDirectorFlybyTest {

    /** 假飞船：只记意图，遥测由测试逐帧改。 */
    private class FakeShip(var telemetry: ShipTelemetry = ShipTelemetry()) : ShipOperations {
        val received = ArrayList<String>()

        override fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean = true

        override fun requestThrustLever(position: Float): Boolean = true

        override fun requestTier(tier: ThrottleTier): Boolean = true

        override fun requestWaypointApproach(waypoint: ShipWaypoint): Boolean {
            received += "approach:${waypoint.bodyLabel}@${waypoint.standoffMultiple}"
            return true
        }

        override fun cancelWaypointApproach(): Boolean {
            received += "cancel"
            return true
        }

        override fun requestLanding(): LandingAttempt {
            received += "landing"
            return LandingAttempt.Accepted
        }

        override fun requestTakeoff(): Boolean {
            received += "takeoff"
            return true
        }

        override fun abortLanding(): Boolean {
            received += "abort"
            return true
        }

        override fun readTelemetry(): ShipTelemetry = telemetry
    }

    /** 8 R 处"到达土星"的遥测（远高于 200 m，也不该有落点判定）。 */
    private fun overSaturn() =
        ShipTelemetry(
            surfacePhase = SurfacePhase.IDLE,
            docked = false,
            altitudeM = 3_000_000.0,
            siteBodyLabel = "土星",
            siteReady = false,
            arrivedBodyLabel = "土星",
        )

    @Test
    fun `飞越航点交出去的观测距离是八倍半径`() {
        val flyby = RouteTarget("土星", action = RouteAction.FLYBY).toShipWaypoint()
        val landing = RouteTarget("土星", action = RouteAction.LAND).toShipWaypoint()
        assertEquals(RouteTarget.FLYBY_STANDOFF_MULTIPLE, flyby.standoffMultiple, 1e-9)
        assertEquals("降落航点仍然走接近壳", 0.0, landing.standoffMultiple, 1e-9)
    }

    @Test
    fun `飞越到点直接前进且不请求降落`() {
        val plan =
            RoutePlan(
                listOf(
                    RouteTarget("土星", action = RouteAction.FLYBY),
                    RouteTarget("地球", latitudeDegrees = 31.2, longitudeDegrees = 121.5),
                ),
            )
        val ship = FakeShip(overSaturn())
        val director = RouteDirector(runner = RouteRunner(plan), ship = ship)
        assertTrue(director.start())

        val first = director.advance(deltaSeconds = 0.1f)

        assertEquals(
            listOf(RouteEventKind.SEEKING, RouteEventKind.FLYBY_PASSED),
            first.map { it.kind },
        )
        assertEquals("必须前进到下一个航点", 1, director.runner.currentIndex)
        // 关键：飞越**不进**等落点（那一段的含义是"脚下找可落点"）
        assertEquals(RouteRunPhase.SEEKING, director.phase)
        assertFalse("飞越不能请求降落", ship.received.contains("landing"))
        assertEquals(
            listOf("approach:土星@${RouteTarget.FLYBY_STANDOFF_MULTIPLE}"),
            ship.received,
        )

        // 下一帧开始寻的下一点。
        director.advance(deltaSeconds = 0.1f)
        assertEquals("approach:地球@0.0", ship.received.last())
    }

    @Test
    fun `最后一点是飞越时航线直接结束且不请求起飞`() {
        val plan = RoutePlan(listOf(RouteTarget("土星", action = RouteAction.FLYBY)))
        val ship = FakeShip(overSaturn())
        val director = RouteDirector(runner = RouteRunner(plan), ship = ship)
        director.start()

        val events = director.advance(deltaSeconds = 0.1f)

        assertEquals(
            listOf(
                RouteEventKind.SEEKING,
                RouteEventKind.FLYBY_PASSED,
                RouteEventKind.FINISHED,
            ),
            events.map { it.kind },
        )
        assertEquals(RouteRunPhase.FINISHED, director.phase)
        assertTrue(director.runner.isFinished)
        assertFalse("飞越没有停靠，谈不上起飞", ship.received.contains("takeoff"))
        assertFalse(ship.received.contains("landing"))
    }

    @Test
    fun `飞越航点也能在航线文本里往返`() {
        val plan = RoutePlan(listOf(RouteTarget("土星", action = RouteAction.FLYBY)))
        val decoded = RoutePlan.decode(plan.encode())
        assertTrue(decoded is RoutePlanParse.Success)
        val waypoints = (decoded as RoutePlanParse.Success).plan.waypoints
        assertEquals(1, waypoints.size)
        assertEquals(RouteAction.FLYBY, waypoints.single().action)
        assertEquals("土星", waypoints.single().bodyLabel)
    }
}
