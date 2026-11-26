package com.spacetraveler.autopilot

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 航线执行器**一帧驱动**的回归锁（A1 的接线判据）。
 *
 * ## 这一组测试替代的是什么
 *
 * 旧实现里"发意图 / 判到达 / 请求降落 / 请求起飞"全部写在组合根的 `advanceRoute` 里，
 * 任何一条分支写错都不会变红（审查 §3.2）。搬进 [RouteDirector] 之后，
 * 这里用假实现把每条分支都走一遍：
 *
 * - 导航意图每个航点**只发一次**（不是每帧重发）；
 * - 没有推进者时**超时跳过**并记 `UNREACHABLE`；
 * - 产品拒绝降落时**留在等落点重试**，不把阶段改回去假装成功；
 * - 最后一点停靠后**不再请求起飞**；
 * - 停靠标志接错（`docked=false` 而地表阶段是 `IDLE`）会走"接近取消 → 跳过"，
 *   不会静默地"以为成功了"。
 */
class RouteDirectorTest {

    /** 假飞船：记录收到的意图，并允许逐帧改遥测。 */
    private class FakeShip(var telemetry: ShipTelemetry = ShipTelemetry()) : ShipOperations {
        /** 收到的意图（按顺序，便于断言"只发一次"）。 */
        val received = ArrayList<String>()

        var acceptApproach: Boolean = true

        /** 产品对降落请求的回答（默认受理）。 */
        var landingAttempt: LandingAttempt = LandingAttempt.Accepted
        var acceptTakeoff: Boolean = true

        override fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean {
            received += "attitude"
            return true
        }

        override fun requestThrustLever(position: Float): Boolean {
            received += "thrust"
            return true
        }

        override fun requestTier(tier: ThrottleTier): Boolean {
            received += "tier"
            return true
        }

        override fun requestWaypointApproach(waypoint: ShipWaypoint): Boolean {
            received += "approach:${waypoint.bodyLabel}"
            return acceptApproach
        }

        override fun cancelWaypointApproach(): Boolean {
            received += "cancel"
            return true
        }

        override fun requestLanding(): LandingAttempt {
            received += "landing"
            return landingAttempt
        }

        override fun requestTakeoff(): Boolean {
            received += "takeoff"
            return acceptTakeoff
        }

        override fun abortLanding(): Boolean {
            received += "abort"
            return true
        }

        override fun readTelemetry(): ShipTelemetry = telemetry
    }

    private fun twoLandPlan() = RoutePlan(
        listOf(
            RouteTarget("谷神星", latitudeDegrees = 0.0, longitudeDegrees = 0.0),
            RouteTarget("地球", latitudeDegrees = 30.5, longitudeDegrees = 114.3),
        ),
    )

    /** 船已在某天体上空、落点判定生效的遥测。 */
    private fun overBody(label: String, altitudeM: Double = 150.0) =
        ShipTelemetry(
            surfacePhase = SurfacePhase.IDLE,
            docked = false,
            altitudeM = altitudeM,
            siteBodyLabel = label,
            siteReady = true,
        )

    @Test
    fun `导航意图每个航点只发一次且到点后进入等落点`() {
        val ship = FakeShip()
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        assertTrue(director.start())

        val first = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.SEEKING), first.map { it.kind })
        assertEquals(listOf("approach:谷神星"), ship.received)
        assertEquals(RouteRunPhase.SEEKING, director.phase)

        // 还没有推进：同一航点不重复发意图、也不进阶段。
        assertTrue(director.advance(deltaSeconds = 0.1f).isEmpty())
        assertEquals(listOf("approach:谷神星"), ship.received)

        // 遥测报"已到" → 进入等落点。
        ship.telemetry = overBody("谷神星")
        val arrived = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.ARRIVED), arrived.map { it.kind })
        assertEquals(RouteRunPhase.WAITING_SITE, director.phase)
    }

    /**
     * A2 的锁：**导航消费者报"已到"**就进入等落点，不再要求离地 ≤ 200 m。
     *
     * 真实系内巡航的到达点是"进入目标天体的接近壳"（地球约 311 km 高度），
     * 之后 300 km → 200 m 由地表接近的 `APPROACH` 段负责。若到达判据仍要求 200 m，
     * 航线会在接近壳体处空等到超时（或永远等不到）。
     */
    @Test
    fun `导航消费者报到达即进入等落点`() {
        val ship =
            FakeShip(
                ShipTelemetry(
                    surfacePhase = SurfacePhase.IDLE,
                    docked = false,
                    altitudeM = 311_000.0,
                    siteBodyLabel = "谷神星",
                    siteReady = false,
                    arrivedBodyLabel = "谷神星",
                ),
            )
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()

        // 第一帧：发导航意图；遥测已报到达，所以同一帧也会记 ARRIVED。
        val first = director.advance(deltaSeconds = 0.1f)

        assertEquals(listOf(RouteEventKind.SEEKING, RouteEventKind.ARRIVED), first.map { it.kind })
        assertEquals(RouteRunPhase.WAITING_SITE, director.phase)
        // 311 km 高度不进事件的高度字段以外的判定：旧判据（≤200 m）若仍生效，这里会空等。
        assertEquals(311_000.0, first[1].altitudeM, 1e-6)
    }

    /**
     * A2 的锁：到达报告只对**报的那个天体**生效，别处的高度再低也不当到达。
     */
    @Test
    fun `其它天体的到达报告不让航点提前到达`() {
        val ship =
            FakeShip(
                ShipTelemetry(
                    surfacePhase = SurfacePhase.IDLE,
                    altitudeM = 150.0,
                    siteBodyLabel = "地球",
                    siteReady = true,
                    arrivedBodyLabel = "地球",
                ),
            )
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f)

        assertTrue("航点是谷神星，地球的到达报告不算", director.advance(deltaSeconds = 0.1f).isEmpty())
        assertEquals(RouteRunPhase.SEEKING, director.phase)
    }

    /**
     * A2 的锁：**距离在缩就永远不超时**，哪怕总时长已经远超 `seekTimeoutSeconds`。
     *
     * 模拟器实测单段 159 s，旧的"总时长 180 s"只剩 21 s 余量；更远的航点必然假超时。
     */
    @Test
    fun `距离持续缩小不会在到达前超时`() {
        val ship = FakeShip(ShipTelemetry(targetDistanceAu = 1.0))
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                seekTimeoutSeconds = 1.0,
            )
        director.start()

        var distance = 1.0
        repeat(60) {
            ship.telemetry = ShipTelemetry(targetDistanceAu = distance)
            assertTrue("第 $it 帧不该超时（距离在缩）", director.advance(deltaSeconds = 0.1f).none {
                it.kind == RouteEventKind.SKIPPED
            })
            distance *= 0.99
        }
        // 累计 6 s ≫ 1 s 上限，但仍在 SEEKING。
        assertEquals(RouteRunPhase.SEEKING, director.phase)
        assertEquals(0, director.runner.currentIndex)
    }

    /**
     * A2 的锁：距离**不再改善**时，无进展计时照样生效（不能因为读到有限距离就免死）。
     */
    @Test
    fun `距离不变无进展时仍会超时跳过`() {
        val ship = FakeShip(ShipTelemetry(targetDistanceAu = 0.5))
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                seekTimeoutSeconds = 1.0,
            )
        director.start()

        assertTrue(director.advance(deltaSeconds = 0.6f).none { it.kind == RouteEventKind.SKIPPED })
        val events = director.advance(deltaSeconds = 0.5f)

        assertEquals(listOf(RouteEventKind.SKIPPED), events.map { it.kind })
        assertEquals(RouteSkipReason.UNREACHABLE, events[0].reason)
    }

    /**
     * A2 的锁：**越飞越远**不算进展，同样要走进无进展超时。
     */
    @Test
    fun `距离变远不算进展`() {
        val ship = FakeShip(ShipTelemetry(targetDistanceAu = 0.5))
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                seekTimeoutSeconds = 1.0,
            )
        director.start()

        ship.telemetry = ShipTelemetry(targetDistanceAu = 0.6)
        assertTrue(director.advance(deltaSeconds = 0.6f).none { it.kind == RouteEventKind.SKIPPED })
        ship.telemetry = ShipTelemetry(targetDistanceAu = 0.7)
        val events = director.advance(deltaSeconds = 0.5f)

        assertEquals(listOf(RouteEventKind.SKIPPED), events.map { it.kind })
        assertEquals(RouteSkipReason.UNREACHABLE, events[0].reason)
    }

    @Test
    fun `没有推进者时超时跳过并记不可达`() {
        val ship = FakeShip()
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                seekTimeoutSeconds = 1.0,
            )
        director.start()

        assertEquals(listOf(RouteEventKind.SEEKING), director.advance(deltaSeconds = 0.5f).map { it.kind })
        assertTrue(director.advance(deltaSeconds = 0.4f).isEmpty())
        val timeout = director.advance(deltaSeconds = 0.2f)

        assertEquals(listOf(RouteEventKind.SKIPPED), timeout.map { it.kind })
        assertEquals(RouteSkipReason.UNREACHABLE, timeout[0].reason)
        assertEquals(0, timeout[0].waypointIndex)
        assertEquals(1, director.runner.currentIndex)
        // 下一航点：重新发一次导航意图。
        director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf("approach:谷神星", "approach:地球"), ship.received)
    }

    @Test
    fun `导航意图被拒立刻跳过该航点`() {
        val ship = FakeShip().apply { acceptApproach = false }
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()

        val events = director.advance(deltaSeconds = 0.1f)

        assertEquals(
            listOf(RouteEventKind.NAVIGATION_REJECTED, RouteEventKind.SKIPPED),
            events.map { it.kind },
        )
        assertEquals(RouteSkipReason.UNREACHABLE, events[1].reason)
        assertEquals(1, director.runner.currentIndex)
    }

    @Test
    fun `产品暂时不可请求时留在等落点重试且只报一次`() {
        val ship =
            FakeShip(overBody("谷神星")).apply {
                landingAttempt = LandingAttempt.Retryable(LandingRejectReason.NO_TERRAIN)
            }
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点
        assertEquals(RouteRunPhase.WAITING_SITE, director.phase)

        val rejected = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.LANDING_REJECTED), rejected.map { it.kind })
        assertEquals(LandingRejectReason.NO_TERRAIN.label, rejected[0].detail)
        assertEquals(RouteRunPhase.WAITING_SITE, director.phase)
        assertEquals(1, ship.received.count { it == "landing" })

        // 持续不可请求：仍每帧问产品，但不再刷事件。
        assertTrue(director.advance(deltaSeconds = 0.1f).isEmpty())
        assertEquals(2, ship.received.count { it == "landing" })

        // 产品恢复受理：同一次即可进入下降。
        ship.landingAttempt = LandingAttempt.Accepted
        val accepted = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.LANDING_REQUESTED), accepted.map { it.kind })
        assertEquals(RouteRunPhase.DESCENDING, director.phase)
    }

    /**
     * 审查 #12 的锁：**判定不是 `READY` 也能进入接近**。
     *
     * `SCAN` 段就是用来横向漂移找可落点的；如果入口要求 `siteReady`，它永远不可达。
     */
    @Test
    fun `脚印判定未就绪时也允许请求接近`() {
        val ship = FakeShip(overBody("谷神星").copy(siteReady = false))
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点

        val requested = director.advance(deltaSeconds = 0.1f)

        assertEquals(listOf(RouteEventKind.LANDING_REQUESTED), requested.map { it.kind })
        assertEquals(RouteRunPhase.DESCENDING, director.phase)
    }

    /**
     * 审查 #14 的锁：产品**明确拒绝**时重试一次，仍拒绝就带着产品原因跳过。
     *
     * 不能记成 `SCAN_TIMEOUT`——扫描根本没开始过。
     */
    @Test
    fun `产品明确拒绝降落重试一次后带原因跳过`() {
        val ship =
            FakeShip(overBody("谷神星")).apply {
                landingAttempt = LandingAttempt.Rejected(LandingRejectReason.ALREADY_DOCKED)
            }
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点

        // 第一次：报拒绝，并重试一次。
        val first = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.LANDING_REJECTED), first.map { it.kind })
        assertEquals(RouteRunPhase.WAITING_SITE, director.phase)

        // 第二次仍拒绝：跳过，原因与产品给的一致。
        val second = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.SKIPPED), second.map { it.kind })
        assertEquals(RouteSkipReason.LANDING_REJECTED, second[0].reason)
        assertEquals(LandingRejectReason.ALREADY_DOCKED.label, second[0].detail)
        assertEquals(1, director.runner.currentIndex)
        assertEquals(2, ship.received.count { it == "landing" })
    }

    @Test
    fun `等落点超时跳过并记不可降落`() {
        // 产品一直回"下一帧再试"（例如脚下没有解析地形）：等满上限后跳过。
        // 判定是否 READY 已不再是前提（审查 #12），所以这里用产品答案造场景。
        val ship =
            FakeShip(overBody("谷神星").copy(siteReady = false)).apply {
                landingAttempt = LandingAttempt.Retryable(LandingRejectReason.NO_TERRAIN)
            }
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                siteTimeoutSeconds = 1.0,
            )
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点

        // 第一帧就会请求产品并收到"可重试"（报一次，不刷屏）。
        val first = director.advance(deltaSeconds = 0.6f)
        assertEquals(listOf(RouteEventKind.LANDING_REJECTED), first.map { it.kind })
        assertTrue(director.advance(deltaSeconds = 0.3f).isEmpty())
        // 累计 1.2 s > 1.0 s 上限：跳过并带上产品给的原因。
        val events = director.advance(deltaSeconds = 0.3f)

        assertEquals(listOf(RouteEventKind.SKIPPED), events.map { it.kind })
        assertEquals(RouteSkipReason.NOT_LANDABLE, events[0].reason)
        assertEquals(LandingRejectReason.NO_TERRAIN.label, events[0].detail)
        assertEquals(1, director.runner.currentIndex)
    }

    @Test
    fun `停靠后请求起飞且最后一点停靠即完成`() {
        val ship = FakeShip(overBody("谷神星"))
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点
        director.advance(deltaSeconds = 0.1f) // 请求降落
        assertEquals(RouteRunPhase.DESCENDING, director.phase)

        // 产品报停靠 → 请求起飞。
        ship.telemetry = overBody("谷神星").copy(surfacePhase = SurfacePhase.DOCKED, docked = true)
        val docked = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.TAKE_OFF_REQUESTED), docked.map { it.kind })
        assertEquals(RouteRunPhase.TAKING_OFF, director.phase)

        // 起飞到位（阶段回 IDLE）→ 前进到下一点。
        ship.telemetry = overBody("谷神星").copy(surfacePhase = SurfacePhase.IDLE)
        val finishedTakeoff = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.TAKE_OFF_FINISHED), finishedTakeoff.map { it.kind })
        assertEquals(1, director.runner.currentIndex)

        // 第二个航点：到点 → 降落 → 停靠。这是最后一点，不能再要求起飞。
        director.advance(deltaSeconds = 0.1f) // 发"去地球"的意图
        ship.telemetry = overBody("地球")
        director.advance(deltaSeconds = 0.1f) // 到点
        director.advance(deltaSeconds = 0.1f) // 请求降落
        ship.telemetry = overBody("地球").copy(surfacePhase = SurfacePhase.DOCKED, docked = true)
        val lastDock = director.advance(deltaSeconds = 0.1f)

        assertEquals(listOf(RouteEventKind.FINISHED), lastDock.map { it.kind })
        assertTrue(director.runner.isFinished)
        assertEquals(1, ship.received.count { it == "takeoff" })
    }

    @Test
    fun `停靠标志接错成未停靠时会被判为接近取消而不是静默成功`() {
        // 故意把 docked 接成 false、同时地表阶段报 IDLE：接线写错的典型形态。
        // 正确行为是"接近已取消 → 跳过该航点并记录原因"，不是当成降落成功。
        val ship = FakeShip(overBody("谷神星"))
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f)
        director.advance(deltaSeconds = 0.1f)
        assertEquals(RouteRunPhase.DESCENDING, director.phase)

        ship.telemetry = overBody("谷神星").copy(surfacePhase = SurfacePhase.IDLE, docked = false)
        val events = director.advance(deltaSeconds = 0.1f)

        assertEquals(listOf(RouteEventKind.SKIPPED), events.map { it.kind })
        assertEquals(RouteSkipReason.APPROACH_ABORTED, events[0].reason)
        assertEquals(1, director.runner.currentIndex)
        assertFalse(director.runner.isFinished)
    }

    /**
     * BUG-0197 的锁：下降段**没有进展**超时必须**先中止接近、再结束航线**，
     * 不能"跳过该航点继续下一点" —— 那会报 `FINISHED + 跳过=1`，而船还悬在空中。
     */
    @Test
    fun `下降无进展超时中止接近并结束航线`() {
        val ship = FakeShip(overBody("谷神星"))
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                descentTimeoutSeconds = 1.0,
            )
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点
        director.advance(deltaSeconds = 0.1f) // 请求降落
        assertEquals(RouteRunPhase.DESCENDING, director.phase)

        // 产品一直不报停靠、横距也不缩：阶段停在 DESCENT。
        ship.telemetry =
            overBody("谷神星")
                .copy(surfacePhase = SurfacePhase.DESCENT, alignErrorM = 750_000.0)
        assertTrue(director.advance(deltaSeconds = 0.6f).isEmpty())
        val events = director.advance(deltaSeconds = 0.5f)

        assertEquals(listOf(RouteEventKind.ROUTE_ABORTED), events.map { it.kind })
        assertEquals(RouteSkipReason.DESCENT_TIMEOUT, events[0].reason)
        assertTrue("超时必须先中止接近", ship.received.contains("abort"))
        assertEquals("超时不能把该站记成跳过", 0, director.runner.skippedWaypoints.size)
        assertEquals(
            "航线要以 abortReason 结束（不是静默走完）",
            RouteSkipReason.DESCENT_TIMEOUT,
            director.runner.abortReason,
        )
        assertTrue(director.runner.isFinished)
    }

    /**
     * BUG-0197 的另一半：横距一直在缩时**不能**超时。
     *
     * 低空 500 m 高度上 2 190 km 的横距要飞 274 s，比默认 240 s 还长 ——
     * 旧的总时长判据会把这种**正常**航段判成卡住。现在的判据是"没有进展"：
     * 每缩 5% 就清零计时，所以 2 190 km 全程都在缩时不会触发。
     */
    @Test
    fun `下降横距持续收敛时不判超时`() {
        val ship = FakeShip(overBody("谷神星"))
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                descentTimeoutSeconds = 1.0,
            )
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点
        director.advance(deltaSeconds = 0.1f) // 请求降落
        assertEquals(RouteRunPhase.DESCENDING, director.phase)

        // 每帧缩 10%（> 5% 的进展门槛）：总共 3 s，远超 1 s 的"无进展"上限。
        var errorM = 2_190_000.0
        repeat(30) {
            ship.telemetry =
                overBody("谷神星")
                    .copy(surfacePhase = SurfacePhase.APPROACH, alignErrorM = errorM)
            val events = director.advance(deltaSeconds = 0.1f)
            assertTrue("横距在缩时不应报任何中止 / 跳过，实际 ${events.map { it.kind }}", events.isEmpty())
            errorM *= 0.9
        }
        assertEquals(RouteRunPhase.DESCENDING, director.phase)
        assertEquals(null, director.runner.abortReason)
    }

    /**
     * 审查 #13 的锁：起飞超时**结束航线**，不把已停靠成功的那一站记成"跳过"。
     */
    @Test
    fun `起飞超时结束航线且不记跳过`() {
        val ship = FakeShip(overBody("谷神星"))
        val director =
            RouteDirector(
                runner = RouteRunner(twoLandPlan()),
                ship = ship,
                takeoffTimeoutSeconds = 1.0,
            )
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点
        director.advance(deltaSeconds = 0.1f) // 请求降落
        ship.telemetry = overBody("谷神星").copy(surfacePhase = SurfacePhase.DOCKED, docked = true)
        director.advance(deltaSeconds = 0.1f) // 停靠 → 请求起飞
        assertEquals(RouteRunPhase.TAKING_OFF, director.phase)

        // 起飞一直没到位（阶段停在 TAKEOFF）。
        ship.telemetry = overBody("谷神星").copy(surfacePhase = SurfacePhase.TAKEOFF)
        assertTrue(director.advance(deltaSeconds = 0.6f).isEmpty())
        val events = director.advance(deltaSeconds = 0.5f)

        assertEquals(listOf(RouteEventKind.ROUTE_ABORTED), events.map { it.kind })
        assertEquals(RouteSkipReason.TAKEOFF_TIMEOUT, events[0].reason)
        assertTrue(director.runner.isFinished)
        assertEquals(RouteSkipReason.TAKEOFF_TIMEOUT, director.runner.abortReason)
        assertTrue("已停靠成功的航点不能记成跳过", director.runner.skippedWaypoints.isEmpty())
    }

    /**
     * 审查 #14 的锁：产品主动放弃时，产品给的原因要原样进事件，不被吞成 `APPROACH_ABORTED`。
     */
    @Test
    fun `产品主动放弃时原因原样上报`() {
        val ship = FakeShip(overBody("谷神星"))
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f) // 到点
        director.advance(deltaSeconds = 0.1f) // 请求降落
        assertEquals(RouteRunPhase.DESCENDING, director.phase)

        val event = director.noteProductAbort(RouteSkipReason.SCAN_TIMEOUT)

        assertEquals(RouteEventKind.SKIPPED, event?.kind)
        assertEquals(RouteSkipReason.SCAN_TIMEOUT, event?.reason)
        assertEquals(1, director.runner.currentIndex)
        // 产品已经取消过接近；下一帧航线的下一站开始寻的（只前进一格，不重复跳过）。
        ship.telemetry = overBody("谷神星").copy(surfacePhase = SurfacePhase.IDLE)
        val next = director.advance(deltaSeconds = 0.1f)
        assertEquals(listOf(RouteEventKind.SEEKING), next.map { it.kind })
        assertEquals(1, director.runner.currentIndex)
    }

    @Test
    fun `航线停止后不再发任何意图`() {
        val ship = FakeShip()
        val director = RouteDirector(runner = RouteRunner(twoLandPlan()), ship = ship)
        director.start()
        director.advance(deltaSeconds = 0.1f)

        director.stop()
        val afterStop = director.advance(deltaSeconds = 0.1f)

        assertTrue(afterStop.isEmpty())
        assertEquals(RouteRunPhase.IDLE, director.phase)
        assertTrue(ship.received.contains("cancel"))
    }
}
