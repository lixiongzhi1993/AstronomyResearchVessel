package com.spacetraveler.flight

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierShiftReason
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.ApproachPhase
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M3 接线单测：**目标捕获 → 对齐 → 充能 → 入档 → 倒计时 → 抵达**。
 *
 * 这里验的不是时间线本身（那在 `WarpTransitTest`），而是三件事的**顺序与所有权**：
 *
 * 1. 充能期间档位必须**停在旧档**（否则 3 秒充能等于没有）；
 * 2. 充能完成那一帧档位才切到跃迁档；
 * 3. 抵达后必须退出到超巡并更新所在层级（铁律 §7.1）。
 *
 * 接线错了的典型症状是"推到底当帧就入档"，规则单测全过也发现不了。
 */
class FlightSessionWarpTest {

    /** 模拟 60 fps 的一帧。 */
    private val frame = 1f / 60f

    /**
     * 10 秒退出窗口在 60 fps 下的帧数，外加两成余量。
     *
     * 窗口是 `WarpTransit.COUNTDOWN_SECONDS`，按 0.1 s 上限截断单步 dt，
     * 所以 660 帧（11 s 模拟时间）足够走完，且不会因为丢一帧就判不到。
     */
    private val WINDOW_FRAMES = 660

    /** 船头方向：初始姿态是单位四元数，所以船头是 Stage 的 −Z。 */
    private val forward = Vec3(0f, 0f, -1f)

    /**
     * 造一个正前方、距离任意的星系团目标。
     *
     * @param distanceLightYears 距离（光年）；默认 1 亿，只用于"很远"的场景
     */
    private fun clusterAhead(distanceLightYears: Double = 1.0e8): WarpTarget =
        WarpTarget(
            id = "cluster:test",
            name = "Abell 1656",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = forward,
            distanceLightYears = distanceLightYears,
        )

    /**
     * 造一个正前方、**孤立**的星系目标（航点、没有登记任何成员）。
     *
     * 用途：造"错过"（`WarpDescent` 的 `DEAD_END`）。2026-11-15 起行星系抵达是落点，
     * 不再有"冲过终点"，只有"航点没有可用下一级"才会放开锁定 —— 孤立星系正好是这种。
     */
    private fun loneGalaxyAhead(distanceLightYears: Double = 1.0e-6): WarpTarget =
        WarpTarget(
            id = "galaxy:lone",
            name = "孤立方系",
            kind = WarpTargetKind.GALAXY,
            direction = forward,
            distanceLightYears = distanceLightYears,
            parentId = clusterAhead().id,
        )

    /**
     * 先算一帧"船头候选"，再**手动锁定**它（2026-11-08 起锁定全手动，测试也必须点这一下）。
     *
     * 为什么不能直接 `lockTarget(...)`：那样测试会绕开"候选是怎么算出来的"这一段，
     * 而"按钮锁到的就是界面显示的"正是这次改动的核心，测试必须走同一条路。
     *
     * @return 锁上的目标；没有候选时 `null`
     */
    private fun FlightSession.lockHeading(): WarpTarget? {
        advanceBy(frame)
        return if (lockHeadingCandidate()) warpTarget() else null
    }

    /**
     * 推进到"刚好进入跃迁档"之前：把杆推到底，等速度爬满亚光速 → 超巡 → 开始充能。
     *
     * 没锁目标时**先点一次"锁定"**（[lockHeading]）：2026-11-08 起锁定全手动，
     * 不锁目标就升不了跃迁档 —— 这是设计，不是测试要绕开的障碍。
     *
     * @return 推进用的帧数
     */
    private fun FlightSession.runUntilCharging(limitFrames: Int = 2_000): Int {
        if (warpTarget() == null) lockHeading()
        setThrottleLever(1f)
        var frames = 0
        while (warp.phase != WarpPhase.CHARGING && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    /**
     * 推进到"已经入档、正在跃迁途中"（对齐 + 充能都走完）。
     *
     * @return 推进用的帧数
     */
    private fun FlightSession.runUntilTransit(limitFrames: Int = 3_000): Int {
        if (warpTarget() == null) lockHeading()
        setThrottleLever(1f)
        var frames = 0
        while (warp.phase != WarpPhase.TRANSIT && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    /**
     * 模拟一次完整的"推到底 → 入档 → 松油门 → 被捕获"到站动作。
     *
     * ## 为什么必须分两段
     *
     * 升档要求杆在越界档（`ThrottleLever.isOverdrive`），而到站时**还压着越界档
     * 等于没减速** → 飞船会直接越过目标（负责人 2026-11-01 选的 `overshoot` 规则）。
     * 所以"到站"这个动作本身就是两段：推到越界档入档，然后在倒计时窗口里松油门。
     *
     * 旧测试只用一段（一直推到底）就期望抵达，在加入 overshoot 之后必然失败 ——
     * 那是测试在违反规则，不是规则错了。
     *
     * @param limitFrames 两段合计最多推进多少帧（60 fps，3000 帧 = 50 s）
     * @return 实际推进的帧数
     */
    private fun FlightSession.dockNext(limitFrames: Int = 3_000): Int {
        var frames = 0
        // 前置：锁定（全手动）。没有目标就没有"到站"这件事
        if (warpTarget() == null) lockHeading()
        // 第一段：推到越界档，等对齐 + 充能走完真正入档
        setThrottleLever(1f)
        while (warp.phase != WarpPhase.TRANSIT && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        if (warp.phase != WarpPhase.TRANSIT) return frames
        // 第二段：入档后立刻松油门（退出越界档）= "减速到站"；继续压着就会飞过去
        setThrottleLever(0.5f)
        while (warp.phase == WarpPhase.TRANSIT && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    /**
     * 一组"团 → 星系 → 行星系"的层级目标：验落点（捕获到行星系）与虚空退出用。
     *
     * @param cluster 星系团（最外层）
     * @param galaxy 团内星系
     * @param neighbor 同星系里的**另一个**行星系（自所在的那个会被排除，不能当跃迁目标）
     */
    private data class LayeredTargets(
        val cluster: WarpTarget,
        val galaxy: WarpTarget,
        val neighbor: WarpTarget,
    ) {
        /** 三者拼成的目标表。 */
        val all: List<WarpTarget> get() = listOf(cluster, galaxy, neighbor)

        /**
         * 出发时所在的层级：同星系里的**另一个**行星系。
         *
         * 必须带 `systemId`：不带的话"团外深空"的优先级会让最外层那个团（1e8 ly）
         * 压过 1e-6 ly 的伙伴行星系，测试就变成"跃迁到极远的团"，永远到不了站。
         */
        val origin: WarpLocation
            get() =
                WarpLocation(
                    clusterId = cluster.id,
                    galaxyId = galaxy.id,
                    systemId = "${galaxy.id}-S0",
                )
    }

    /**
     * 造一组层级目标，`parentId` 已连好。
     *
     * @param distanceLightYears 伙伴行星系到飞船的距离（光年）。决定"多久抵达"：
     *   跃迁档满速约 40 ly/s，所以 1000 ly ≈ 25 s 才能进 10 s 倒计时窗口
     */
    private fun layeredTargets(distanceLightYears: Double): LayeredTargets {
        val cluster = clusterAhead(distanceLightYears = 1.0e8)
        val galaxy =
            WarpTarget(
                id = "galaxy:test-g1",
                name = "Abell 1656 G1",
                kind = WarpTargetKind.GALAXY,
                direction = forward,
                distanceLightYears = 1.0e6,
                parentId = cluster.id,
            )
        val neighbor =
            WarpTarget(
                id = "${galaxy.id}-S1",
                name = "Abell 1656 G1-S1",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = forward,
                distanceLightYears = distanceLightYears,
                parentId = galaxy.id,
            )
        return LayeredTargets(cluster = cluster, galaxy = galaxy, neighbor = neighbor)
    }

    @Test
    fun `船头正前方的目标只成为候选 不会自动锁定`() {
        // 2026-11-08 负责人：导航球不再自动锁定，只有平板上的"锁定"按钮才锁
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead())), initialLocation = WarpLocation())
        session.advanceBy(frame)
        assertNull("没点锁定按钮就不该锁上", session.warpTarget())
        assertEquals("但候选要算出来（界面那一行显示的就是它）", "Abell 1656", session.headingCandidate?.target?.name)
        assertEquals(WarpPhase.IDLE, session.warp.phase)
        assertFalse("正前方的目标不算兜底", session.headingCandidate?.viaFallback ?: true)
        assertTrue("有候选时按钮应可用", session.canLockHeadingCandidate)
    }

    @Test
    fun `点锁定按钮后才真的锁上候选`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead())), initialLocation = WarpLocation())
        val locked = session.lockHeading()
        assertNotNull("按钮点下去应该锁上", locked)
        assertEquals("锁的就是候选那一个", "Abell 1656", session.warpTarget()?.name)
        assertEquals("锁上后候选仍是同一个（界面显示不会跳）", locked?.id, session.headingCandidate?.target?.id)
    }

    @Test
    fun `偏离太远的目标连候选都不是`() {
        // 90° 外的目标：连 60° 兜底锥都不在
        val side =
            WarpTarget(
                id = "cluster:side",
                name = "侧面团",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = Vec3(-1f, 0f, 0f),
                distanceLightYears = 1e8,
            )
        val session = FlightSession(targeting = WarpTargeting(listOf(side)))
        repeat(10) { session.advanceBy(frame) }
        assertNull("兜底锥外不该成为候选", session.headingCandidate)
        assertNull("更不该被锁定", session.warpTarget())
        assertFalse("没有候选时按钮必须禁用", session.canLockHeadingCandidate)
        assertFalse("没有候选时点按钮也不该成功", session.lockHeadingCandidate())
    }

    @Test
    fun `瞄准锥外的目标由兜底捕获`() {
        // 20° 偏角：手推杆的真实命中误差就在这个量级（旧 2° 锥锁不上）
        val offAxis =
            WarpTarget(
                id = "cluster:offAxis",
                name = "偏角团",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(20.0).toFloat())
                    .rotate(Vec3(0f, 0f, -1f)),
                distanceLightYears = 1e8,
            )
        val session = FlightSession(targeting = WarpTargeting(listOf(offAxis)))
        session.advanceBy(frame)
        assertEquals("兜底锥里应成为候选", "cluster:offAxis", session.headingCandidate?.target?.id)
        assertNull("但仍然不会自动锁定", session.warpTarget())
        assertTrue("应标记为兜底捕获", session.headingCandidate?.viaFallback ?: false)
        assertEquals("点了按钮才锁上", "cluster:offAxis", session.lockHeading()?.id)
    }

    @Test
    fun `充能期间档位停在超巡而不是立刻入档`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead())))
        val frames = session.runUntilCharging()
        assertTrue("应该真的进入充能相位，实际 ${session.warp.phase}（$frames 帧）", session.warp.phase == WarpPhase.CHARGING)
        assertEquals(
            "充能期间必须先停在超巡：3 秒充能不能被瞬间入档跳过",
            ThrottleTier.SUPERCRUISE,
            session.tier(),
        )
    }

    @Test
    fun `充能完成后才切到跃迁档`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead())))
        session.runUntilCharging()

        // 充能 3 s（最多 3.0/0.1 = 30 个子步；用 60 fps 的帧推进够）
        var frames = 0
        while (session.tier() != ThrottleTier.JUMP_STELLAR && frames < 400) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals("充能结束后应入档到行星系跃迁", ThrottleTier.JUMP_STELLAR, session.tier())
        assertTrue("入档后应进入跃迁相位，实际 ${session.warp.phase}", session.warp.phase == WarpPhase.TRANSIT)
        assertTrue("充能用了 $frames 帧，应在 3 s 量级", frames in 1..400)
    }

    @Test
    fun `抵达行星系后退出到超巡并进入目标层级`() {
        // 终点语义（行星系）：落点 + 退出跃迁。团 / 星系是**航点**，见后面的下潜用例。
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session =
            FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.dockNext()

        assertEquals("抵达后必须退出到超巡（铁律 §7.1）", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("抵达行星系后应落在它上面", layering.neighbor.id, session.location.systemId)
        assertNull("抵达后目标清空，下一帧重新捕获", session.warpTarget())
    }

    @Test
    fun `抵达后停靠在恒星附近并面向主星`() {
        // "停靠"= 面向主星 + 速度归位：负责人要求跃迁跳出时不能带着跃迁余速刷过去
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session =
            FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.dockNext()

        val landed = session.state.value
        val landedSpeed = kotlin.math.abs(landed.velocity.forwardKmPerSecond)
        assertTrue(
            "到站必须停住：落地速度 $landedSpeed km/s 应远低于超巡上限",
            landedSpeed < ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND * 0.1,
        )
        val cosine = Vec3.dot(landed.headingDirection(), layering.neighbor.direction.normalized())
        assertTrue("船头应正对主星，实际余弦 $cosine", cosine > 0.999f)
    }

    @Test
    fun `抵达后记下抵达目标供组合根生成行星系`() {
        // 组合根要在抵达后"生成并显示那个行星系"，而 warp.reset() 已经清掉了目标；
        // arrivedTarget 是它唯一的来源。丢了这一份，抵达后窗外只有星空。
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session =
            FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        assertNull("没出发过时不该有抵达目标", session.arrivedTarget)
        session.dockNext()

        assertEquals("抵达后必须留下抵达目标", layering.neighbor, session.arrivedTarget)
        assertNull("抵达后时间线上的目标仍然要清空（下一帧重新捕获）", session.warpTarget())
    }

    @Test
    fun `充能前船头会自动转到目标方向`() {
        // 20° 偏角：旧实现只锁定不转向，抵达时 "停靠" 是偏的
        val offAxisDirection =
            FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(20.0).toFloat()).rotate(Vec3(0f, 0f, -1f))
        val offAxis =
            WarpTarget(
                id = "cluster:offAxis",
                name = "偏角团",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = offAxisDirection,
                distanceLightYears = 1.0e8,
            )
        val session = FlightSession(targeting = WarpTargeting(listOf(offAxis)))
        session.runUntilCharging()

        val cosine = Vec3.dot(session.state.value.headingDirection(), offAxisDirection.normalized())
        assertTrue("对齐 0.6 s 后船头应指向目标，实际余弦 $cosine", cosine > 0.999f)
    }

    @Test
    fun `没有星表时仍然能升到超巡`() {
        // 目标表没加载（星表缺失）时不能把飞行卡死：M2 的档位规则照常生效
        val session = FlightSession()
        session.setThrottleLever(1f)
        var frames = 0
        while (session.tier() == ThrottleTier.SUBLIGHT && frames < 600) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `主动取消跃迁落回超巡并清空目标`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead(distanceLightYears = 1.0e8))))
        session.runUntilCharging()
        assertTrue("应能取消进行中的跃迁", session.abortWarp())
        assertEquals("取消后落到超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("取消后相位回到空闲", WarpPhase.IDLE, session.warp.phase)
    }

    @Test
    fun `推力杆拉回降档区会取消跃迁`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead(distanceLightYears = 1.0e8))))
        session.runUntilCharging()
        // 玩家反悔：一把拉到底（降档区）
        session.setThrottleLever(0f)
        session.advanceBy(frame)
        assertEquals("拉回杆位即取消，落回超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals(WarpPhase.IDLE, session.warp.phase)
        assertNull("取消后不再锁定原目标", session.warpTarget())
    }

    @Test
    fun `退出跃迁不会替玩家动推力杆`() {
        // 玩家把杆拉到最下想停，若退出逻辑顺手把杆收回半档，就变成"越停越快"
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead(distanceLightYears = 1.0e8))))
        session.runUntilCharging()
        session.setThrottleLever(0f)
        session.advanceBy(frame)
        assertEquals("取消后杆位仍是玩家放的位置", 0f, session.throttleLever(), 1e-6f)
        assertEquals("但档位已经落回超巡", ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `抵达队列可以被取走且只取一次`() {
        // 组合根每帧 drain 一次：同一件事不能因为"队列里还剩着"被重复生成两次
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session =
            FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        assertTrue("没出发过时队列应为空", session.drainArrivals().isEmpty())
        session.dockNext()

        val drained = session.drainArrivals()
        assertEquals("抵达后队列里应有这一次抵达", listOf(layering.neighbor.id), drained.map { it.target.id })
        val docked = drained.single().dockedState
        assertTrue(
            "停靠姿态必须是 0 速（实测帧末可能已重新加速，所以必须记到站那一刻）",
            docked.velocity.magnitude() < 1e-3f,
        )
        val cosine =
            Vec3.dot(docked.headingDirection().normalized(), layering.neighbor.direction.normalized())
        assertTrue("停靠时船头应正对目标，实际余弦 $cosine", cosine > 0.999f)
        assertTrue("取走后不能再吐出同一个目标", session.drainArrivals().isEmpty())
    }

    @Test
    fun `团到星系到行星系 逐级降档并最终落点`() {
        // P3 的验收链路：团（航点，降一档）→ 星系（航点，降一档）→ 行星系（终点，落点）。
        // 三层的距离都设成"入档即成窗口"，这样一帧推进多秒也能在几十帧内走完。
        val cluster = clusterAhead(distanceLightYears = 1.0e-6)
        val galaxy =
            WarpTarget(
                id = "galaxy:test-g1",
                name = "Abell 1656 G1",
                kind = WarpTargetKind.GALAXY,
                direction = forward,
                distanceLightYears = 1.0e-6,
                parentId = cluster.id,
            )
        val system =
            WarpTarget(
                id = "${galaxy.id}-S1",
                name = "Abell 1656 G1-S1",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = forward,
                distanceLightYears = 1.0e-6,
                parentId = galaxy.id,
            )
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster, galaxy, system)),
                initialLocation = WarpLocation(),
            )
        session.runUntilTransit()
        // 入档后松油门（不在越界档）⇒ 到站是"减速到站"而不是"越过"
        session.setThrottleLever(0.5f)
        // 航段只有一两秒到几秒（`WarpDescent.legDistanceLightYears` 的下限），
        // 所以一次推进里可能连续走完两级航点。推进到真正落点为止再统一断言行进顺序。
        var frames = 0
        while (session.lastLanding == null && frames < 40 * WINDOW_FRAMES) {
            session.advanceBy(frame)
            frames++
        }

        val waypoints = session.drainWaypoints()
        assertEquals("团 → 星系两级航点都要走（实际 ${waypoints.map { it.arrived.id }}）", 2, waypoints.size)
        assertEquals("第一级到的是团", cluster.id, waypoints[0].arrived.id)
        assertEquals("团之后锁它的成员星系", galaxy.id, waypoints[0].nextTarget.id)
        // 三层都设成 1e-6 ly（"入档即成窗口"），所以距离决定的档位就是最底一跃迁档；
        // 结构那一刀再降一档会掉进超巡（= 退出跃迁），因此夹在最底档（见 WarpDescent.tierBelow）。
        assertEquals("团跃迁降一档（已在最底跃迁档则不动）", ThrottleTier.JUMP_STELLAR, waypoints[0].nextTier)
        assertEquals("第二级到的是星系", galaxy.id, waypoints[1].arrived.id)
        assertEquals("星系之后锁它的成员行星系", system.id, waypoints[1].nextTarget.id)
        assertEquals("星系跃迁降一档（同上）", ThrottleTier.JUMP_STELLAR, waypoints[1].nextTier)
        // 航段行程必须按**星表几何**算（2026-11-15）：上一段航点副本的
        // `distanceLightYears` 已经被改成本段行程（团 → 星系那 2 万 ly），
        // 拿它当上级日心距离会算出"行星系跃迁要飞 2 万光年"（≈ 5000 s）。
        assertTrue(
            "行星系航段应是星表距离差（${waypoints[1].nextTarget.distanceLightYears} ly），" +
                "不是上一段行程",
            waypoints[1].nextTarget.distanceLightYears < 10.0,
        )

        // 第三级是终点：行星系 → 落点 + 退出到超巡
        assertEquals(
            "行星系是终点，应落点（帧=$frames 相位=${session.warp.phase} 档=${session.tier()} " +
                "目标=${session.warpTarget()?.id} 目标距离=${session.warpTarget()?.distanceLightYears} " +
                "剩余秒=${session.warp.matchingSecondsLeft} " +
                "速度=${session.state.value.velocity.forwardKmPerSecond}）",
            system.id,
            session.lastLanding?.system?.id,
        )
        assertEquals("落点后退出到超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("终点记一条抵达", 1, session.drainArrivals().size)
    }

    @Test
    fun `跃迁到星系团是航点 降档转向成员星系`() {
        // 2026-11-15 §4.1：团 / 星系是航点，不再"落在团边缘的行星系旁"
        val cluster = clusterAhead(distanceLightYears = 1.0e-6)
        val galaxies = com.spacetraveler.universe.ProceduralUniverse.galaxiesOf(cluster)
        val systems = galaxies.flatMap { com.spacetraveler.universe.ProceduralUniverse.systemsOf(it) }
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster) + galaxies + systems),
                initialLocation = WarpLocation(),
            )
        session.runUntilTransit()
        session.setThrottleLever(0.5f)
        // 只推进到**第一个**航点出现（航段可能只有一两秒，一次推进里能走完好几级）
        val seen = mutableListOf<WaypointRecord>()
        var frames = 0
        while (seen.isEmpty() && frames < WINDOW_FRAMES) {
            session.advanceBy(frame)
            seen += session.drainWaypoints()
            frames++
        }
        val waypoint = seen.single()
        assertTrue("到的是团", waypoint.arrived.kind == WarpTargetKind.GALAXY_CLUSTER)
        assertEquals("下一级必须是团内的星系", WarpTargetKind.GALAXY, waypoint.nextTarget.kind)
        assertEquals("成员星系的上级就是这个团", cluster.id, waypoint.nextTarget.parentId)
        assertEquals("层级推进到团内", cluster.id, session.location.clusterId)
        assertEquals("航点不落点", null, session.lastLanding)
        assertTrue("航点不算抵达", session.drainArrivals().isEmpty())
    }

    @Test
    fun `充能中取消不会把飞船挪走`() {
        // 负责人 2026-11-01 补充：只有"抵达"才会被行星系捕获。
        // 充能只是准备动作（档位都还没切），这一步取消等于原地反悔，不该瞬移到团边缘
        val cluster = clusterAhead()
        val galaxies = com.spacetraveler.universe.ProceduralUniverse.galaxiesOf(cluster)
        val systems = galaxies.flatMap { com.spacetraveler.universe.ProceduralUniverse.systemsOf(it) }
        val origin = WarpLocation(clusterId = cluster.id)
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster) + galaxies + systems),
                initialLocation = origin,
            )
        // 全手动锁定：先点一次"锁定"（船头正前方的团），再推杆
        assertNotNull("应能手动锁定团内目标", session.lockHeading())
        session.setThrottleLever(1f)
        var frames = 0
        while (session.warp.phase != WarpPhase.CHARGING && frames < 2_000) {
            session.advanceBy(frame)
            frames++
        }
        assertTrue("应已锁定团内目标并开始充能（实际 ${session.warp.phase}）", session.warp.phase == WarpPhase.CHARGING)

        assertTrue("应能取消", session.abortWarp())
        assertNull("充能中取消不该产生落点", session.lastLanding)
        assertEquals("层级必须原地不动", origin, session.location)
        assertEquals("取消也落到超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("取消后回到空闲", WarpPhase.IDLE, session.warp.phase)
        assertTrue("没有位移就不该有空中退出记录", session.drainVoidExits().isEmpty())
    }

    @Test
    fun `跃迁途中退出停在虚空并保留所在星系`() {
        // 行星系跃迁半路退出：速度不足以跨到下一个行星系，所以停在星系内的虚空。
        // 出发时"在某个行星系旁"这一层必须被清掉，否则层级链会撒谎
        val cluster = clusterAhead()
        val galaxy =
            WarpTarget(
                id = "galaxy:test-g1",
                name = "Abell 1656 G1",
                kind = WarpTargetKind.GALAXY,
                direction = forward,
                distanceLightYears = 1.0e6,
                parentId = cluster.id,
            )
        // 同星系里的**另一个**行星系才是可跃迁目标（自己所在的那个会被排除）
        val neighbor =
            WarpTarget(
                id = "galaxy:test-g1-S1",
                name = "Abell 1656 G1-S1",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = forward,
                distanceLightYears = 2.0e3,
                parentId = galaxy.id,
            )
        val origin =
            WarpLocation(clusterId = cluster.id, galaxyId = galaxy.id, systemId = "${galaxy.id}-S0")
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster, galaxy, neighbor)),
                initialLocation = origin,
            )
        val frames = session.runUntilTransit()
        assertTrue("应该真的进入跃迁途中（$frames 帧，实际 ${session.warp.phase}）", session.warp.phase == WarpPhase.TRANSIT)
        assertEquals("充能刚结束时应还在行星系跃迁档", ThrottleTier.JUMP_STELLAR, session.tier())

        assertTrue("应能取消", session.abortWarp())
        assertNull("虚空里没有落点", session.lastLanding)
        assertEquals(
            "半路退出仍在出发星系内，只是不在任何行星系旁",
            WarpLocation(clusterId = cluster.id, galaxyId = galaxy.id),
            session.location,
        )
        assertEquals("退出落到超巡", ThrottleTier.SUPERCRUISE, session.tier())
        val forwardSpeed = session.state.value.velocity.forwardKmPerSecond
        assertTrue(
            "速度必须重标定到超巡区间（实际 $forwardSpeed km/s）",
            forwardSpeed <= ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND * 1.001,
        )
        val exits = session.drainVoidExits()
        assertEquals("应记一次空中退出", 1, exits.size)
        assertEquals("记录里要能看出原本要跳向谁", neighbor, exits.single().target)
        assertEquals(session.location, exits.single().location)
    }

    @Test
    fun `团跃迁半路退出落进星系际深空`() {
        // 团与团之间：两头都不在，四级链条全空
        val homeCluster =
            WarpTarget(
                id = "cluster:home",
                name = "出发团",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = Vec3(0f, 0f, 1f),
                distanceLightYears = 1.0e8,
            )
        val farCluster = clusterAhead(distanceLightYears = 1.0e8)
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(homeCluster, farCluster)),
                initialLocation = WarpLocation(clusterId = homeCluster.id),
            )
        // 全手动锁定：先锁船头正前方的那个团（出发团在身后，被层级规则排除）
        assertNotNull("应能手动锁定前方的团", session.lockHeading())
        session.setThrottleLever(1f)
        var frames = 0
        while (
            (session.tier() != ThrottleTier.JUMP_CLUSTER || session.warp.phase != WarpPhase.TRANSIT) &&
            frames < 5_000
        ) {
            session.advanceBy(frame)
            frames++
        }
        assertTrue("应升到团跃迁档并进入途中（$frames 帧，实际 ${session.tier()} / ${session.warp.phase}）", session.tier() == ThrottleTier.JUMP_CLUSTER)

        assertTrue("应能取消", session.abortWarp())
        assertNull("虚空里没有落点", session.lastLanding)
        assertEquals("团与团之间连星系团都没有", WarpLocation(), session.location)
    }

    @Test
    fun `抵达预告十秒真实推进直到停靠`() {
        val route = layeredTargets(distanceLightYears = 1_000.0)
        val ship = FlightSession(targeting = WarpTargeting(route.all), initialLocation = route.origin)
        ship.runUntilTransit()
        ship.setThrottleLever(.9f)
        var frames = 0
        while (!ship.warp.isWithinCaptureWindow && frames++ < 40_000) ship.advanceBy(frame)
        assertTrue(ship.warp.isWithinCaptureWindow)
        val before = ship.warpTravelledLightYears
        var ticks = 0
        while (ship.warp.isWithinCaptureWindow && ticks++ < 660) {
            val prior = ship.warpTravelledLightYears
            assertTrue("high speed at tick $ticks", ship.state.value.velocity.forwardKmPerSecond > 1e5)
            ship.advanceBy(frame)
            if (ship.warp.isWithinCaptureWindow) assertTrue("distance at tick $ticks", ship.warpTravelledLightYears > prior)
        }
        assertTrue(before < route.neighbor.distanceLightYears)
        assertTrue("preview $ticks", ticks in 599..601)
        assertEquals(1, ship.drainArrivals().size)
        assertTrue(ship.state.value.velocity.magnitude() < 1e-3f)
    }

    @Test
    fun `倒计时窗口内拉杆会被目标行星系捕获`() {
        // "减速到站"的第二种入口：不需要把倒计时等完，窗口内拉杆 = 主动跳出 → 被捕获。
        // 负责人 2026-11-01：到达导航目标时**必然**落在某个行星系中心天体旁
        val layering = layeredTargets(distanceLightYears = 1_000.0)
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)

        // 推到越界档入档，然后立刻**松开越界档**（不然 1.8 s 后会升到星系跃迁，一帧就飞过去）
        session.runUntilTransit()
        assertEquals("应锁定级内的伙伴行星系", layering.neighbor.id, session.warpTarget()?.id)
        session.setThrottleLever(0.9f)

        var frames = 0
        // 上限压到 1/10 之后，同样的航程要 10 倍帧数才走到窗口前。
        // 1000 ly ÷ 4 ly/s ≈ 250 s ≈ 15,000 帧，留 3 倍余量。
        while (session.warp.countdownSeconds == null && frames < 40_000) {
            session.advanceBy(frame)
            frames++
        }
        assertTrue("应进入 10 s 抵达倒计时（$frames 帧，实际 ${session.warp.phase}）", session.warp.isWithinCaptureWindow)

        assertTrue("应能取消", session.abortWarp())

        // 被捕获：有落点、层级落到那个行星系、速度停住、不算空中退出
        val landing = session.lastLanding ?: error("抵达目标时必须有落点")
        assertEquals("落点就是锁定的那个行星系", layering.neighbor.id, landing.system.id)
        assertEquals(layering.neighbor.id, session.location.systemId)
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
        assertTrue("被捕获就该停住", session.state.value.velocity.magnitude() < 1e-3f)
        assertTrue("被捕获不是空中退出", session.drainVoidExits().isEmpty())
        assertEquals("应记一次抵达", 1, session.drainArrivals().size)
    }

    @Test
    fun `压着越界档抵达行星系也会减速到站 不会被当成越过`() {
        // 2026-11-15 修正（BUG-0106）。旧判据**只看杆位**：抵达那一刻只要还压着越界档，
        // 就当成"没减速、直接飞过去" ⇒ 白光一闪、解除锁定。可逼近调度接管之后，
        // 减速是**调度器**做的，杆位压在越界档是玩家的正常操作（"我要更快"）。
        // 抵达前的减速由**逼近调度器**负责（它会按 `p·D/T` 剖面逐级降档），
        // 杆位留在越界档只是"我还想更快"，不再代表"没减速"。
        // 于是这类抵达一律落在"减速到站"。
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilTransit()

        // 一直压着越界档：不再松油门，等它自己走完贴近 + 表演 + 退出窗口
        var frames = 0
        while (session.warp.phase == WarpPhase.TRANSIT && frames < 3_000) {
            session.advanceBy(frame)
            frames++
        }

        assertEquals("压着越界档也应该到站（实际 ${session.warp.phase}）", WarpPhase.IDLE, session.warp.phase)
        assertEquals("落点就是锁定的那个行星系", layering.neighbor.id, session.lastLanding?.system?.id)
        assertEquals("到站后回到超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("应记一次抵达", 1, session.drainArrivals().size)
        assertTrue("到站不是空中退出", session.drainVoidExits().isEmpty())
    }

    @Test
    fun `孤立星系没有登记成员时按终点落在星系上 不会丢目标`() {
        // 2026-11-16 修正（BUG-0107）：星图只把抽样出来的群展开成目标（800 / 38 053）。
        // 锁一个抽样外的群时 `childrenOf` 一定为空，旧实现把它判成"错过"（清目标），
        // 于是**只降一档目标就没了**，而离恒星际跃迁还有 6 档。
        // 现在按终点处理：落在这个结构自身上，锁定走"抵达"这条路。
        val galaxy = loneGalaxyAhead()
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(galaxy)),
                initialLocation = WarpLocation(clusterId = galaxy.parentId),
            )
        session.runUntilTransit()
        var frames = 0
        while (session.warp.phase == WarpPhase.TRANSIT && frames < 8_000) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals(
            "应走完一次到站（实际 ${session.warp.phase}）",
            WarpPhase.IDLE,
            session.warp.phase,
        )
        assertNull("结构里没有成员 ⇒ 没有可落的天体", session.lastLanding)
        assertEquals(
            "层级要推进到星系内（它属于锁定时所在的那个团）",
            WarpLocation(clusterId = galaxy.parentId, galaxyId = galaxy.id),
            session.location,
        )
        assertEquals("到站后回超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("应记一次抵达", 1, session.drainArrivals().size)
        assertTrue("不能走空中退出那条路（那才是丢目标）", session.drainVoidExits().isEmpty())
        assertNull("抵达是三条解除锁定之一", session.warpTarget())
        // 停在星系旁 = 停靠结构（2026-11-16）：窗外要按 60° 靠近景画，而不是"团内自由飞"
        assertEquals("停在星系上要记下停靠结构", galaxy.id, session.dockedStructureId)
    }

    @Test
    fun `停靠结构挡路时推满油门也起不了跳`() {
        // 闸门的作用点：`advanceTier` 的 `upshiftBlocked`。这里直接写会话标志，
        // 判据本身（船头夹角 + 回滞）在 `StructureApproachGateTest` 里锁。
        fun session(blocked: Boolean): FlightSession {
            val created =
                FlightSession(
                    targeting = WarpTargeting(listOf(clusterAhead())),
                    initialLocation = WarpLocation(),
                )
            created.setStructureApproachBlocked(blocked)
            created.lockHeading()
            created.setThrottleLever(1f)
            repeat(1_200) { created.advanceBy(frame) }
            return created
        }

        val free = session(blocked = false)
        assertTrue("对照组应已进入跃迁档（实际 ${free.tier()}）", free.tier().isJump)

        val blocked = session(blocked = true)
        assertEquals(
            "挡路期间档位必须停在超巡（实际 ${blocked.tier()}）",
            ThrottleTier.SUPERCRUISE,
            blocked.tier(),
        )    }

    @Test
    fun `调试摆位会清掉停靠结构与挡路锁存`() {
        val galaxy = loneGalaxyAhead()
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(galaxy)),
                initialLocation = WarpLocation(clusterId = galaxy.parentId),
            )
        session.runUntilTransit()
        var frames = 0
        while (session.warp.phase == WarpPhase.TRANSIT && frames < 8_000) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals("前提：已经停在这个星系旁", galaxy.id, session.dockedStructureId)
        session.setStructureApproachBlocked(true)
        session.forceLocationForDebug(WarpLocation(clusterId = galaxy.parentId))
        assertNull("调试摆位后不该还挂着停靠结构", session.dockedStructureId)
        assertFalse("挡路闸门也要一并复位", session.structureApproachBlocked)
    }

    @Test
    fun `抽样外的群按需补表后能逐级下潜到行星系`() {
        // 2026-11-16（BUG-0107 的 A2 修复）：星图只把抽样出来的群展开成目标（800 / 38 053），
        // 锁到采样外的群时表里没有它的成员。组合根在锁定时现场解析成员、`addWarpTargets` 并进表，
        // 于是这一趟的阶梯与采样内的群完全一致：团 → 星系 → 行星系。
        val cluster = clusterAhead(distanceLightYears = 1.0e-6)
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster)),
                initialLocation = WarpLocation(),
            )
        val locked = session.lockHeading()
        assertEquals("前提：只锁得到那个群（成员还没进表）", cluster.id, locked?.id)

        val galaxies = com.spacetraveler.universe.ProceduralUniverse.galaxiesOf(cluster)
        val systems = galaxies.flatMap { com.spacetraveler.universe.ProceduralUniverse.systemsOf(it) }
        assertTrue("前提：这个群确实有成员", galaxies.isNotEmpty() && systems.isNotEmpty())
        assertEquals(
            "应把星系与行星系都补进表",
            galaxies.size + systems.size,
            session.addWarpTargets(galaxies + systems),
        )
        assertEquals("同一批再补一次不新增", 0, session.addWarpTargets(galaxies + systems))

        session.runUntilTransit()
        // 入档后松油门：到站要"减速到站"而不是"越过"
        session.setThrottleLever(0.5f)
        var frames = 0
        while (session.lastLanding == null && frames < 40 * WINDOW_FRAMES) {
            session.advanceBy(frame)
            frames++
        }

        val waypoints = session.drainWaypoints()
        assertTrue("至少应下潜过一次（帧=$frames 相位=${session.warp.phase}）", waypoints.isNotEmpty())
        assertEquals("第一段航点应是从团到它的成员星系", cluster.id, waypoints.first().arrived.id)
        assertTrue(
            "第一段的目的地必须是补进来的星系（实际 ${waypoints.first().nextTarget.id}）",
            waypoints.first().nextTarget.id in galaxies.map { it.id },
        )
        assertTrue(
            "补表之后应一路下潜到行星系（实际落到 ${session.lastLanding?.system?.id}）",
            session.lastLanding?.system?.id in systems.map { it.id },
        )
        assertTrue("逐级下潜到终点，不该走空中退出那条路", session.drainVoidExits().isEmpty())
    }

    @Test
    fun `跃迁中全停在帧线程解除航段并保持静止`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead(distanceLightYears = 1.0e8))))
        session.runUntilTransit()
        val epoch = session.manualInputEpoch()
        session.press(FlightOperation.STOP)
        assertTrue(session.manualInputEpoch() > epoch)
        repeat(120) { session.advanceBy(frame) }
        assertEquals(WarpPhase.IDLE, session.warp.phase)
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, session.throttleLever(), 1e-6f)
        assertTrue(session.state.value.isStationary(tolerance = 1f))
    }

    @Test
    fun `推力杆零点随档位变化`() {
        // 跃迁档没有后退区，零点落在降档档位边界（本档最低速），而不是正中
        val session = FlightSession()
        session.setTier(ThrottleTier.JUMP_STELLAR)
        session.press(FlightOperation.STOP)
        assertEquals(
            ThrottleLever.DOWNSHIFT_ZONE_END,
            session.throttleLever(),
            1e-6f,
        )
    }

    @Test
    fun `跃迁档只能向前 转向与平移输入被归零`() {
        // 负责人 2026-11-01：低速与超巡可以转向 / 倒退 / 平移，跃迁状态只能向前。
        // 归零做在输入层，所以无论按键还是模拟轴都走同一条路
        val session = FlightSession()
        session.setTier(ThrottleTier.JUMP_STELLAR)
        session.setAxis(FlightAxis.YAW, 1f)
        session.setAxis(FlightAxis.PITCH, 1f)
        session.setAxis(FlightAxis.ROLL, 1f)
        session.setAxis(FlightAxis.STRAFE_HORIZONTAL, 1f)
        session.setAxis(FlightAxis.STRAFE_VERTICAL, -1f)
        session.press(FlightOperation.BACKWARD)

        val locked = session.inputSnapshot()
        assertEquals("跃迁档不许转向", 0f, locked.yaw, 1e-6f)
        assertEquals(0f, locked.pitch, 1e-6f)
        assertEquals(0f, locked.roll, 1e-6f)
        assertEquals("跃迁档不许平移", 0f, locked.strafeRight, 1e-6f)
        assertEquals(0f, locked.strafeUp, 1e-6f)
        assertEquals("跃迁档不许后退", 0f, locked.longitudinal, 1e-6f)

        // 对照组：同一批输入在超巡必须照常生效，否则"归零"就是一刀切坏了操控
        val cruise = FlightSession()
        cruise.setTier(ThrottleTier.SUPERCRUISE)
        cruise.setAxis(FlightAxis.YAW, 1f)
        cruise.setAxis(FlightAxis.STRAFE_HORIZONTAL, 1f)
        cruise.press(FlightOperation.BACKWARD)
        val free = cruise.inputSnapshot()
        assertEquals("超巡必须能转向", 1f, free.yaw, 1e-6f)
        assertEquals("超巡必须能平移", 1f, free.strafeRight, 1e-6f)
        assertEquals("超巡必须有后退", -1f, free.longitudinal, 1e-6f)
    }

    /**
     * 推进到"已入档且**已经放开原来那个目标**"（越界档不松）。
     *
     * 2026-11-15 起越过目标会**放开锁定**，所以判据从 `warp.overshot` 改成
     * "锁定的目标不再是出发时那一个" —— `overshot` 在同一次调用里就被清掉了。
     */
    private fun FlightSession.runUntilOvershoot(limitFrames: Int = 3_000): Int {
        var frames = runUntilTransit(limitFrames)
        val original = warpTarget()?.id
        while (warpTarget()?.id == original && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    @Test
    fun `落到孤立星系之后进入空闲 不会自动补锁同级`() {
        // 2026-11-15 §4.4：越过之后放开锁定，越界档会补一个**更大一级**结构。
        // 2026-11-16：孤立结构不再算"错过"（它按终点落点），所以这里守的是另一件事 ——
        // **抵达之后**不能又顺手把刚到的那个星系锁回去（那会让 10 s 窗口重开、无限循环）。
        val galaxy = loneGalaxyAhead()
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(galaxy)),
                initialLocation = WarpLocation(clusterId = galaxy.parentId),
            )
        session.runUntilTransit()
        var frames = 0
        while (session.warp.phase == WarpPhase.TRANSIT && frames < 8_000) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals("前提：已经到站", WarpPhase.IDLE, session.warp.phase)
        repeat(120) { session.advanceBy(frame) }
        assertNull("抵达之后不该自动补锁（手动锁优先，且它已在当前层级里）", session.warpTarget())
    }

    @Test
    fun `距离降档每 5 秒最多一档 且一次只降一档`() {
        // 负责人 2026-11-16：「触界降档之后每 5 秒检测一次距离降档条件，如果符合则降一档」。
        // 两条自动降档路径（逼近段 / 巡航段）共用同一个节拍，所以这里对两种原因一起断言。
        // 场景：直接锁 1 亿光年外的星系团（不是站在团里锁成员），从顶档开始，
        // 于是逼近段要连着降好几档 —— 正是"阶梯"能看出来的地方。
        val cluster = clusterAhead(distanceLightYears = 1.0e8)
        val session = FlightSession(targeting = WarpTargeting(listOf(cluster)))
        session.runUntilTransit()
        // 顶档起跳：不这样做会从恒星级开始，没有可以往下的台阶
        session.setTier(ThrottleTier.JUMP_OBSERVABLE)
        session.setThrottleLever(1f)

        val distanceDriven =
            listOf(TierShiftReason.APPROACH_DESCENT, TierShiftReason.DISTANCE_DESCENT)
        var seconds = 0.0
        var anchorSeconds = 0.0
        var previousTier = session.tier()
        val gapsSeconds = mutableListOf<Double>()
        val stepSizes = mutableListOf<Int>()
        var frames = 0
        while (session.warp.phase == WarpPhase.TRANSIT && frames < 9_000) {
            session.advanceBy(frame)
            seconds += frame
            frames++
            val tier = session.tier()
            if (tier == previousTier) continue
            val reason = session.lastTierTransition()?.reason ?: TierShiftReason.NONE
            when {
                reason in distanceDriven -> {
                    gapsSeconds += seconds - anchorSeconds
                    stepSizes += previousTier.ordinal - tier.ordinal
                    anchorSeconds = seconds
                }
                // 触界降档 = 新的节拍起点：此后才允许第一次距离降档
                reason == TierShiftReason.WAYPOINT_DESCENT -> anchorSeconds = seconds
            }
            previousTier = tier
        }

        assertTrue("这一段应至少自动降过一次档（实际 ${gapsSeconds.size} 次）", gapsSeconds.isNotEmpty())
        gapsSeconds.forEachIndexed { index, gap ->
            assertTrue(
                "第 ${index + 1} 次距离降档距上一次节拍只有 ${"%.2f".format(gap)} s，应 ≥ 5 s",
                gap >= 5.0 - frame.toDouble() * 1.5,
            )
        }
        stepSizes.forEachIndexed { index, step ->
            assertEquals("第 ${index + 1} 次距离降档必须只降一档（实际降了 $step 档）", 1, step)
        }
    }

    @Test
    fun `跃迁途中拉杆每 2 秒降一档 降到恒星际后退出跃迁`() {
        // 负责人 2026-11-16：「跃迁途中拉杆降档，每 2 秒降低 1 档，直到退出跃迁」。
        // 旧实现是一帧 `abortWarp()`：从最高档直接落到超巡，玩家看到"白光一闪、目标没了"。
        val cluster = clusterAhead(distanceLightYears = 1.0e8)
        val session = FlightSession(targeting = WarpTargeting(listOf(cluster)))
        session.runUntilTransit()
        session.setTier(ThrottleTier.JUMP_GALACTIC)
        session.setThrottleLever(0f)

        // 差一帧不满 2 s：不许降档（旧规则是当帧就退，这条差值就是"看得见过程"）
        repeat(119) { session.advanceBy(frame) }
        assertEquals("不满 2 s 不许降档", ThrottleTier.JUMP_GALACTIC, session.tier())
        session.advanceBy(frame)
        assertEquals("满 2 s 降一档", ThrottleTier.JUMP_SECTOR, session.tier())

        repeat(120) { session.advanceBy(frame) }
        assertEquals("再满 2 s 再降一档", ThrottleTier.JUMP_STELLAR, session.tier())
        assertEquals("恒星级还没退出跃迁", WarpPhase.TRANSIT, session.warp.phase)

        repeat(120) { session.advanceBy(frame) }
        assertEquals("恒星级再按满 2 s 才退出跃迁", WarpPhase.IDLE, session.warp.phase)
        assertEquals("退出后落超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("记一次空中退出", 1, session.drainVoidExits().size)
        assertTrue("不是抵达", session.drainArrivals().isEmpty())
        assertEquals("半路跳出保留锁定（2026-11-15）", cluster.id, session.warpTarget()?.id)
    }

    @Test
    fun `目标天体没就绪时不进倒计时也不到站`() {
        // 负责人 2026-11-01 选的 `gate_only`：时间仍按"剩余距离 ÷ 速度"算，
        // 但补一道前置 —— 目标天体加载完成才允许进入完成倒计时 / 判到站
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        var bodiesReady = false
        val session =
            FlightSession(
                targeting = WarpTargeting(layering.all),
                initialLocation = layering.origin,
                arrivalReadiness = { bodiesReady },
            )

        session.runUntilTransit()
        // 松油门：否则 1.8 s 后会升档，测试对象就从"到站"变成"继续跃迁"
        session.setThrottleLever(0.5f)
        repeat(30) { session.advanceBy(frame) }

        assertNull("目标天体没就绪时不该出现倒计时", session.warp.countdownSeconds)
        assertTrue("应处在等待目标天体加载的状态", session.warp.awaitingTargetLoad)
        assertEquals("不许到站", WarpPhase.TRANSIT, session.warp.phase)
        assertTrue("没有抵达记录", session.drainArrivals().isEmpty())

        bodiesReady = true
        // 2026-11-15 起"到站门"在**表演段结束**那一帧才成立（需求 4：贴脸特写 5–10 s，
        // 表演完才开 10 s 退出窗口）。所以"就绪"不会当帧开窗，要推进到表演走完。
        // 上限给 900 帧（15 s）：够 10 s 表演 + 几帧余量，又不至于把"门永远不开"也放过去。
        var frames = 0
        while (!session.warp.isWithinCaptureWindow && frames < 900) {
            session.advanceBy(frame)
            frames++
        }
        assertTrue("窗口应打开（实际 $frames 帧）", session.warp.isWithinCaptureWindow)
        assertEquals("就绪后先开 10 秒退出窗口，而不是当帧到站", WarpPhase.TRANSIT, session.warp.phase)
        assertTrue("窗口内还没到站", session.drainArrivals().isEmpty())

        // 需求：窗口内退出 = 抵达；什么都不做则窗口走完自动抵达
        repeat(WINDOW_FRAMES) { session.advanceBy(frame) }
        assertEquals("窗口走完自动到站", 1, session.drainArrivals().size)
        assertEquals("落点就是锁定的那个行星系", layering.neighbor.id, session.lastLanding?.system?.id)
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `抵达前会预告落点供组合根预加载`() {
        // 组合根靠 `predictedLanding` 提前装天体；没有它，那道加载门永远打不开
        val layering = layeredTargets(distanceLightYears = 400.0)
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilTransit()
        assertNull("刚入档时还早（>30 s），不该有落点预告", session.predictedLanding)

        session.setThrottleLever(0.5f)
        var frames = 0
        // 400 ly ÷ 4 ly/s ≈ 100 s ≈ 6,000 帧；预告要在剩余 30 s 内才出现，
        // 所以约 4,200 帧后才看得到。上限压到 1/10 之前这里写的是 4,000（当时刚好够）。
        while (session.predictedLanding == null && frames < 20_000) {
            session.advanceBy(frame)
            frames++
        }

        assertEquals(
            "快到时应预告落到的行星系（$frames 帧）",
            layering.neighbor.id,
            session.predictedLanding?.system?.id,
        )
    }

    // ---- 有目标跃迁的时序 / 锁定解除条件（2026-11-15，BUG-0098）----

    @Test
    fun `锁行星系时升档上限由实际距离决定 不再看目标结构`() {
        // 2026-11-15 改规则：升档上限 = `tierForDistance(到目标的实际距离)`。
        // 旧规则（上限 = 目标结构层级）在"行星系远在另一个超星系团"时会退化成一档爬 45 Gly，
        // 而"行星系就在隔壁"时又会升到星系际跃迁 —— 同一类目标两种体验。
        val layering = layeredTargets(distanceLightYears = 2.0e3)
        val session =
            FlightSession(
                targeting = WarpTargeting(layering.all),
                initialLocation = layering.origin,
            )
        assertNotNull("应能锁上正前方的行星系", session.lockHeading())
        assertEquals(WarpTargetKind.PLANETARY_SYSTEM, session.warpTarget()?.kind)
        session.setThrottleLever(1f)
        repeat(3_000) { session.advanceBy(frame) }
        assertEquals(
            "2 kly 的航段应停在距离允许的档（实际 ${session.tier()}）",
            ThrottleTier.tierForDistance(2.0e3),
            session.tier(),
        )
        assertNotEquals("不该停在最底一跃迁档", ThrottleTier.JUMP_STELLAR, session.tier())
    }

    @Test
    fun `半路退出跃迁不解除目标锁定`() {
        // 解除锁定只有三条路：手动解除、抵达目的地、错过目的地。
        // 半路拉杆跳出是第四条路吗？不是 —— 跳出之后目标还在前方，必须继续锁着。
        val layering = layeredTargets(distanceLightYears = 2.0e3)
        val session =
            FlightSession(
                targeting = WarpTargeting(layering.all),
                initialLocation = layering.origin,
            )
        assertNotNull("应能锁上正前方的行星系", session.lockHeading())
        val lockedId = session.warpTarget()?.id
        assertNotNull(lockedId)
        session.runUntilTransit()

        assertTrue("应能取消", session.abortWarp())
        assertEquals("半路跳出不该偷走锁定", lockedId, session.warpTarget()?.id)
        assertEquals("导航也该继续报它", lockedId, session.navigationTarget()?.id)
        assertEquals("跳出后仍停在超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("跳出后时间线回到空闲", WarpPhase.IDLE, session.warp.phase)
    }

    @Test
    fun `航点续飞时导航只报最初锁定的结构`() {
        // 玩家在星图上锁的是"一片光点"（团），锁定那一刻无从指定里面的哪个行星系：
        // 后台按落点链逐级下潜，界面始终只报那个团。
        val cluster = clusterAhead(distanceLightYears = 1.0e-6)
        val galaxies = com.spacetraveler.universe.ProceduralUniverse.galaxiesOf(cluster)
        val systems = galaxies.flatMap { com.spacetraveler.universe.ProceduralUniverse.systemsOf(it) }
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster) + galaxies + systems),
                initialLocation = WarpLocation(),
            )
        session.runUntilTransit()
        session.setThrottleLever(0.5f)
        val seen = mutableListOf<WaypointRecord>()
        var frames = 0
        while (seen.isEmpty() && frames < WINDOW_FRAMES) {
            session.advanceBy(frame)
            seen += session.drainWaypoints()
            frames++
        }

        val waypoint = seen.single()
        assertEquals("第一级是团", cluster.id, waypoint.arrived.id)
        assertEquals("导航仍报团", cluster.id, session.navigationTarget()?.id)
        assertEquals("飞行目标已换成团内星系", WarpTargetKind.GALAXY, session.warpTarget()?.kind)
        assertNull("航点不许出现 10 秒倒计时", session.warp.countdownSeconds)
        assertNotEquals(
            "航点不是终点，档位必须降下来",
            ThrottleTier.JUMP_OBSERVABLE,
            session.tier(),
        )
    }

    /**
     * 需求 2 / 4 的时序判据（设计 §1 判据 2、§4.2）：一条航段上
     * **逼近段（10–100 s）与表演段（5–10 s）各出现一次**，之后才开 10 s 捕获窗口。
     *
     * 为什么必须在**会话层**验而不是只验 `WarpApproachPlanner`：
     * 预算只是纯函数的一串数，真正决定"玩家看到多久"的是
     * `FlightSession` 把哪段时钟喂给 `WarpTransit`（[arrivalGateSeconds]）。
     * 喂错的表现是"表演段被窗口吃掉"或"窗口在表演中间就打开"，
     * 两种都不会让纯函数测试失败。
     */
    @Test
    fun `逼近段与表演段各出现一次且时长落在设计区间`() {
        val layering = layeredTargets(distanceLightYears = 400.0)
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilTransit()
        // 杆位压在中段：不在越界档（会升档），也不在降档区（会取消跃迁）
        session.setThrottleLever(0.5f)

        var frames = 0
        var approachFrames = 0
        var performanceFrames = 0
        var windowOpened = false
        // 400 ly ÷ 4 ly/s = 100 s 走完；逼近段最多 100 s + 表演 10 s，40 000 帧（≈666 s）足够发现"永远不开窗"
        while ((!windowOpened || session.warp.isWithinCaptureWindow) && frames < 40_000) {
            session.advanceBy(frame)
            frames++
            when (session.approachPhase) {
                ApproachPhase.APPROACH -> approachFrames++
                ApproachPhase.PERFORMANCE -> performanceFrames++
                else -> Unit
            }
            if (session.warp.isWithinCaptureWindow) windowOpened = true
        }
        assertTrue("抵达表演与预告窗口同时开启（$frames 帧）", windowOpened)

        val approachSeconds = approachFrames * frame.toDouble()
        val performanceSeconds = performanceFrames * frame.toDouble()
        // 逼近段会因"撞上限时时钟不走"略长于预算，所以上限给 110 s（预算是 10–100 s）
        assertTrue("逼近段应 ≥ 10 s（实际 %.1f s）".format(approachSeconds), approachSeconds >= 9.5)
        assertTrue("逼近段应 ≤ 110 s（实际 %.1f s）".format(approachSeconds), approachSeconds <= 110.0)
        // 表演段由时间线独占，不参与"上限冻结"，所以能严格卡在 5–10 s
        assertTrue("表演段应 ≥ 5 s（实际 %.1f s）".format(performanceSeconds), performanceSeconds >= 4.5)
        assertTrue("表演段应 ≤ 10 s（实际 %.1f s）".format(performanceSeconds), performanceSeconds <= 10.5)
    }

    /**
     * 装载驱动节奏在**会话层**的耦合（负责人 2026-11-26）。
     *
     * 纯函数锁（`LegPacingPlannerTest`）只能证明公式对，证明不了 `FlightSession`
     * 真的把探针接上了。这条锁三件事：
     *
     * 1. 探针报"没装好"时，相位停在装载、**速度压到本档下限但不降档**；
     * 2. 装载期间不进抵达表演（`approachPhase` 保持 `APPROACH`）；
     * 3. 探针报"装好了"后当帧离开装载。
     */
    @Test
    fun `装载未完成时降速不降档且不进抵达表演`() {
        val layering = layeredTargets(distanceLightYears = 400.0)
        val session =
            FlightSession(
                targeting = WarpTargeting(layering.all),
                initialLocation = layering.origin,
            )
        session.runUntilTransit()
        session.setThrottleLever(0.5f)
        session.setLegLoadReadyProbe { _, _ -> false }

        var frames = 0
        while (session.approachPhase == ApproachPhase.CRUISE && frames < 2_000) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals("逼近应已接管", ApproachPhase.APPROACH, session.approachPhase)
        assertTrue("装载未完成时应标记为等待装载", session.isAwaitingTargetLoad)

        val tierDuringLoad = session.tier()
        repeat(120) { session.advanceBy(frame) } // 2 s
        assertEquals("装载阶段不许降档", tierDuringLoad, session.tier())
        assertEquals("装载期间不许进抵达表演", ApproachPhase.APPROACH, session.approachPhase)
        assertTrue("装载期间仍在等", session.isAwaitingTargetLoad)

        // 速度必须被压到本档下限附近（不是 0，也不是本档上限）
        val speedKmPerSecond = session.state.value.velocity.forwardKmPerSecond.toDouble()
        val band = tierDuringLoad.speedBandKmPerSecond()
        assertTrue(
            "装载阶段速度应压到本档下限：速度=%.3g 下限=%.3g".format(speedKmPerSecond, band.min),
            speedKmPerSecond <= band.min * 1.05 + 1.0,
        )

        session.setLegLoadReadyProbe { _, _ -> true }
        session.advanceBy(frame)
        assertFalse("装载完成后应当离开装载阶段", session.isAwaitingTargetLoad)
    }
}
