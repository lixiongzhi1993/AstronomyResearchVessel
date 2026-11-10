package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        while (session.tier() != ThrottleTier.JUMP_SYSTEM && frames < 400) {
            session.advanceBy(frame)
            frames++
        }
        assertEquals("充能结束后应入档到行星系跃迁", ThrottleTier.JUMP_SYSTEM, session.tier())
        assertTrue("入档后应进入跃迁相位，实际 ${session.warp.phase}", session.warp.phase == WarpPhase.TRANSIT)
        assertTrue("充能用了 $frames 帧，应在 3 s 量级", frames in 1..400)
    }

    @Test
    fun `抵达后退出到超巡并进入目标层级`() {
        // 目标极近：一旦入档，剩余时间立刻落进 10 s 窗口并马上到 0
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(clusterAhead(distanceLightYears = 1.0e-6))),
            )
        session.dockNext()

        assertEquals("抵达后必须退出到超巡（铁律 §7.1）", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("抵达后应进入该星系团所在层级", "cluster:test", session.location.clusterId)
        assertNull("抵达后目标清空，下一帧重新捕获", session.warpTarget())
    }

    @Test
    fun `抵达后停靠在恒星附近并面向主星`() {
        // "停靠"= 面向主星 + 速度归位：负责人要求跃迁跳出时不能带着跃迁余速刷过去
        val target = clusterAhead(distanceLightYears = 1.0e-6)
        val session = FlightSession(targeting = WarpTargeting(listOf(target)))
        session.dockNext()

        val landed = session.state.value
        val landedSpeed = kotlin.math.abs(landed.velocity.forwardKmPerSecond)
        assertTrue(
            "到站必须停住：落地速度 $landedSpeed km/s 应远低于超巡上限",
            landedSpeed < ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND * 0.1,
        )
        val cosine = Vec3.dot(landed.headingDirection(), target.direction.normalized())
        assertTrue("船头应正对主星，实际余弦 $cosine", cosine > 0.999f)
    }

    @Test
    fun `抵达后记下抵达目标供组合根生成行星系`() {
        // 组合根要在抵达后"生成并显示那个行星系"，而 warp.reset() 已经清掉了目标；
        // arrivedTarget 是它唯一的来源。丢了这一份，抵达后窗外只有星空。
        val target = clusterAhead(distanceLightYears = 1.0e-6)
        val session = FlightSession(targeting = WarpTargeting(listOf(target)))
        assertNull("没出发过时不该有抵达目标", session.arrivedTarget)
        session.dockNext()

        assertEquals("抵达后必须留下抵达目标", target, session.arrivedTarget)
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
        val target = clusterAhead(distanceLightYears = 1.0e-6)
        val session = FlightSession(targeting = WarpTargeting(listOf(target)))
        assertTrue("没出发过时队列应为空", session.drainArrivals().isEmpty())
        session.dockNext()

        val drained = session.drainArrivals()
        assertEquals("抵达后队列里应有这一次抵达", listOf(target), drained.map { it.target })
        val docked = drained.single().dockedState
        assertTrue(
            "停靠姿态必须是 0 速（实测帧末可能已重新加速，所以必须记到站那一刻）",
            docked.velocity.magnitude() < 1e-3f,
        )
        val cosine = Vec3.dot(docked.headingDirection().normalized(), target.direction.normalized())
        assertTrue("停靠时船头应正对目标，实际余弦 $cosine", cosine > 0.999f)
        assertTrue("取走后不能再吐出同一个目标", session.drainArrivals().isEmpty())
    }

    @Test
    fun `一帧内的多次抵达按先后顺序排队`() {
        // 调试钻取的压缩帧里一帧推进好几秒，可能「星系团 → 星系」落在同一帧。
        // 只记最后一次会让中间那层连日志都看不出来过；WarpEvent 更会把它直接清掉。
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
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster, galaxy)),
                initialLocation = WarpLocation(),
            )

        // 全程不取，模拟"一帧推进了很多子步"：两层都攒在队列里
        session.dockNext()
        var hops = 0
        while (session.arrivedTarget?.id != galaxy.id && hops < 5) {
            session.dockNext()
            hops++
        }

        assertEquals(
            "两次抵达都要在队列里，且按发生先后排列",
            listOf(cluster.id, galaxy.id),
            session.drainArrivals().map { it.target.id },
        )
        assertTrue("取空之后就不能再冒出来", session.drainArrivals().isEmpty())
    }

    @Test
    fun `跃迁到星系团会落在它边缘的行星系旁`() {
        // 负责人 2026-11-01：速度太快，跳不出结构中心，只能被边缘行星系捕获
        val cluster = clusterAhead(distanceLightYears = 1.0e-6)
        val galaxies = com.spacetraveler.universe.ProceduralUniverse.galaxiesOf(cluster)
        val systems = galaxies.flatMap { com.spacetraveler.universe.ProceduralUniverse.systemsOf(it) }
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(cluster) + galaxies + systems),
                initialLocation = WarpLocation(),
            )
        session.dockNext()

        assertTrue("抵达团后必须落在某个行星系旁（实际 ${session.location}）", session.location.isAtSystem)
        assertEquals("所在星系必须是该团的成员", cluster.id, session.location.clusterId)
        val landing = session.lastLanding ?: error("有成员就应该有落点")
        assertEquals(landing.system.id, session.location.systemId)
        assertTrue(
            "落点距离必须在 0.05–0.3 AU，实际 ${landing.distanceFromCenterAu}",
            landing.distanceFromCenterAu in
                com.spacetraveler.warp.WarpLanding.MIN_DISTANCE_AU..com.spacetraveler.warp.WarpLanding.MAX_DISTANCE_AU,
        )
        // 到站那一刻：停住 + 船头正对落点中心天体（用记录里的姿态，帧末会被油门重新加速）
        val record = session.drainArrivals().last()
        assertTrue("到站必须停住", record.dockedState.velocity.magnitude() < 1e-3f)
        val cosine =
            Vec3.dot(
                record.dockedState.headingDirection().normalized(),
                landing.centerDirection.normalized(),
            )
        assertTrue("船头应正对落点中心天体，实际余弦 $cosine", cosine > 0.999f)
        assertEquals("抵达目标仍是锁定的那个团", cluster, session.arrivedTarget)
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
        assertEquals("充能刚结束时应还在行星系跃迁档", ThrottleTier.JUMP_SYSTEM, session.tier())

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
    fun `到站时还压着越界档会越过目标并保持跃迁中`() {
        // 负责人 2026-11-01 选的 `overshoot`：不减速就直接飞过去，不会"自动停车"
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilTransit()

        // 走完 10 秒退出窗口：压着越界档不动 ⇒ 窗口结束时判"越过"
        repeat(WINDOW_FRAMES) { session.advanceBy(frame) }

        assertTrue(
            "应判定为越过（实际 overshot=${session.warp.overshot}, phase=${session.warp.phase}, " +
                "tier=${session.tier()}, target=${session.warpTarget()?.id}, arrived=${session.arrivedTarget?.id}）",
            session.warp.overshot,
        )
        assertEquals("越过之后仍在跃迁途中", WarpPhase.TRANSIT, session.warp.phase)
        assertNull("越过没有落点", session.lastLanding)
        assertEquals("越过不改层级", layering.origin, session.location)
        assertTrue("越过不算抵达", session.drainArrivals().isEmpty())
        assertTrue("越过不是空中退出", session.drainVoidExits().isEmpty())
        assertEquals("越过不清档位", ThrottleTier.JUMP_SYSTEM, session.tier())
    }

    @Test
    fun `越过目标后拉回杆位只会停在虚空`() {
        // 目标在身后，当前档位也不够跨到下一个同级目标：只能停在虚空（负责人 2026-11-01）
        val layering = layeredTargets(distanceLightYears = 1.0e-6)
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilTransit()
        // 压着越界档走完退出窗口 ⇒ 越过
        repeat(WINDOW_FRAMES) { session.advanceBy(frame) }
        assertTrue("前提：已经越过目标", session.warp.overshot)

        session.setThrottleLever(0f)
        session.advanceBy(frame)

        assertNull("越过之后没有落点", session.lastLanding)
        assertEquals(
            "停在出发星系内的虚空（不在任何行星系旁）",
            WarpLocation(clusterId = layering.cluster.id, galaxyId = layering.galaxy.id),
            session.location,
        )
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("应记一次空中退出", 1, session.drainVoidExits().size)
        assertTrue("不是抵达", session.drainArrivals().isEmpty())
    }

    @Test
    fun `推力杆零点随档位变化`() {
        // 跃迁档没有后退区，零点落在降档档位边界（本档最低速），而不是正中
        val session = FlightSession()
        session.setTier(ThrottleTier.JUMP_SYSTEM)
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
        session.setTier(ThrottleTier.JUMP_SYSTEM)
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
     * 一套"有更大一级结构可锁"的目标：验"越过目标后**不自动换锁**"。
     *
     * ## 为什么新造一套而不是复用 [layeredTargets]
     *
     * [layeredTargets] 的出发点在 `galaxy` **内部**，而"已经在其中的那个星系"
     * 会被 `priorityOf` 排除（不能拿它当目标）—— 那样就只剩团可以锁，
     * 行星系跃迁越过后（要看星系候选）就什么都测不出来。
     *
     * 这里让飞船在团内、**星系之外**，于是：
     * - 本系的伙伴行星系（priority 0）→ 一开始锁它，行星系跃迁 → 越过；
     * - 另一个星系（priority 1）→ 越过后**成为候选**，但要玩家点按钮才会锁；
     * - 两个星系同向，只有大小之分。
     */
    private data class MultiLevelTargets(
        val cluster: WarpTarget,
        /** 飞船所在的星系（**不能**当跃迁目标，`priorityOf` 会排除）。 */
        val homeGalaxy: WarpTarget,
        /** 前方那个更大的星系：越过之后成为候选（不会自动锁）。离轴 30°。 */
        val aheadGalaxy: WarpTarget,
        /** 本系里的伙伴行星系：第一段跃迁的目标，距离极近，入档即越过。 */
        val neighbor: WarpTarget,
    ) {
        val all: List<WarpTarget> get() = listOf(cluster, homeGalaxy, aheadGalaxy, neighbor)

        /** 出发层级：团内、本星系内、某个行星系旁。 */
        val origin: WarpLocation
            get() =
                WarpLocation(
                    clusterId = cluster.id,
                    galaxyId = homeGalaxy.id,
                    systemId = "${homeGalaxy.id}-S0",
                )
    }

    private fun multiLevelTargets(): MultiLevelTargets {
        val cluster = clusterAhead(distanceLightYears = 1.0e8)
        val homeGalaxy =
            WarpTarget(
                id = "galaxy:home",
                name = "本星系",
                kind = WarpTargetKind.GALAXY,
                direction = forward,
                distanceLightYears = 1.0e6,
                parentId = cluster.id,
            )
        // 离轴 30°：在 60° 兜底锥内、8° 瞄准锥外，用来验"候选可以是兜底的"
        val offAxisDirection =
            FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(30.0).toFloat()).rotate(forward)
        val aheadGalaxy =
            WarpTarget(
                id = "galaxy:ahead",
                name = "前方形系",
                kind = WarpTargetKind.GALAXY,
                direction = offAxisDirection,
                distanceLightYears = 2.0e6,
                parentId = cluster.id,
            )
        val neighbor =
            WarpTarget(
                id = "${homeGalaxy.id}-S1",
                name = "本系伙伴",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = forward,
                distanceLightYears = 1.0e-6,
                parentId = homeGalaxy.id,
            )
        return MultiLevelTargets(
            cluster = cluster,
            homeGalaxy = homeGalaxy,
            aheadGalaxy = aheadGalaxy,
            neighbor = neighbor,
        )
    }

    /** 推进到"已入档且已经越过目标"（越界档不松）。 */
    private fun FlightSession.runUntilOvershoot(limitFrames: Int = 3_000): Int {
        var frames = runUntilTransit(limitFrames)
        while (!warp.overshot && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    @Test
    fun `越过目标后不会自动换锁`() {
        // 2026-11-08 全手动锁定：越过之后**不自动重锁**更大一级结构。
        // 目标留在原处（HUD 会显示"在后方"），要不要换由玩家点按钮决定。
        val layering = multiLevelTargets()
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilOvershoot()

        assertTrue("前提：已经越过级内目标", session.warp.overshot)
        assertEquals("越过之后锁定目标不变（不自动换）", layering.neighbor.id, session.warpTarget()?.id)
        assertEquals("仍在跃迁途中（越过后不会再充能）", WarpPhase.TRANSIT, session.warp.phase)
        // 候选是"这一档该看的那一级"，但它只是显示：换锁要玩家点按钮，而 TRANSIT 里不允许改
        assertEquals(
            "候选仍是同一级的伙伴行星系（没有偷偷换成更大的星系）",
            layering.neighbor.id,
            session.headingCandidate?.target?.id,
        )
        assertFalse("跃迁途中不能改主意（锁定按钮此时无效）", session.lockHeadingCandidate())
    }

    @Test
    fun `越过目标后拉回杆落在虚空 目标清空需重新锁定`() {
        // "不升档就保持已越过、拉杆落虚空"（负责人 2026-11-01）；
        // 之后要跳更远，必须由玩家**自己**点锁定（全手动）。
        val layering = multiLevelTargets()
        val session = FlightSession(targeting = WarpTargeting(layering.all), initialLocation = layering.origin)
        session.runUntilOvershoot()
        repeat(30) { session.advanceBy(frame) }

        session.setThrottleLever(0f)
        session.advanceBy(frame)

        assertTrue("应在虚空（没有落点）", session.lastLanding == null)
        assertEquals(
            "停在出发星系内的虚空",
            WarpLocation(clusterId = layering.cluster.id, galaxyId = layering.homeGalaxy.id),
            session.location,
        )
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("应记一次空中退出", 1, session.drainVoidExits().size)
        assertTrue("不是抵达", session.drainArrivals().isEmpty())
        assertNull("虚空退出后目标已清空", session.warpTarget())

        // 玩家重新点"锁定"：锁的是此刻的候选（船头正前方的伙伴行星系）
        assertEquals("候选是前方那个行星系", layering.neighbor.id, session.headingCandidate?.target?.id)
        assertTrue("应该能锁上", session.lockHeadingCandidate())
        assertEquals("锁上之后就是它", layering.neighbor.id, session.warpTarget()?.id)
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
        session.advanceBy(frame)

        assertEquals("就绪后先开 10 秒退出窗口，而不是当帧到站", WarpPhase.TRANSIT, session.warp.phase)
        assertTrue("窗口应打开", session.warp.isWithinCaptureWindow)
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
}
