package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 逼近调度的纯函数锁（需求 2 / 3）。
 *
 * 这里钉的是**时间预算**与**速度区间**，不是手感：模拟器帧循环在头姿静止时只有约 1 Hz
 * （KB C31），"飞了 58 秒还是 61 秒"靠截图根本看不出来，只能在这里用固定步长积分证明。
 *
 * 全部速度用 km/s、距离用光年 —— 与 `FlightState.velocity` / `WarpTarget.distanceLightYears`
 * 同一套单位，避免"测试里对、产品里差 9.46e12 倍"。
 */
class WarpApproachPlannerTest {

    /** 秒 → 本帧能飞的光年数（速度单位 km/s）。 */
    private fun lightYearsPerSecond(kmPerSecond: Double): Double =
        kmPerSecond / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR

    /**
     * 用固定步长跑完一次逼近，返回 `(结束状态, 总用时, 每帧速度)`。
     *
     * 速度每帧取调度器的指令（这就是产品里 `FlightInput` 被覆盖的那条路），
     * 距离按 `v · dt` 缩短并在 0 处夹住。
     */
    private fun simulate(
        distanceLy: Double,
        tier: ThrottleTier,
        overdrive: Boolean,
        budget: ApproachBudget,
        stepSeconds: Double = 1.0 / 60.0,
        maxSeconds: Double = 5_000.0,
    ): Simulation {
        var run = WarpApproachPlanner.begin(budget)
        var currentTier = tier
        var distance = distanceLy
        var elapsed = 0.0
        val speeds = ArrayList<Double>()
        val downshifts = ArrayList<ThrottleTier>()
        while (run.phase != ApproachPhase.DONE && elapsed < maxSeconds) {
            run = WarpApproachPlanner.advance(run, distance, currentTier, overdrive, stepSeconds)
            val command = WarpApproachPlanner.command(run, distance, currentTier, overdrive)
            val speed = command.targetSpeedKmPerSecond ?: break
            command.downshiftTo?.let {
                downshifts += it
                currentTier = it
            }
            speeds += speed
            distance = (distance - lightYearsPerSecond(speed) * stepSeconds).coerceAtLeast(0.0)
            elapsed += stepSeconds
        }
        return Simulation(
            run = run,
            elapsedSeconds = elapsed,
            distanceLy = distance,
            speeds = speeds,
            finalTier = currentTier,
            downshifts = downshifts,
        )
    }

    private class Simulation(
        val run: ApproachRun,
        val elapsedSeconds: Double,
        val distanceLy: Double,
        val speeds: List<Double>,
        val finalTier: ThrottleTier,
        val downshifts: List<ThrottleTier>,
    )

    // ---- ① 预算 ----

    @Test
    fun `预算落在需求写的区间内`() {
        for (seed in 1L..200L) {
            val budget = WarpApproachPlanner.budgetFor(seed)
            assertTrue(
                "飞行段 ${budget.transitSeconds} s 超出 10–100（种子 $seed）",
                budget.transitSeconds in WarpApproachPlanner.TRANSIT_MIN_SECONDS..
                    WarpApproachPlanner.TRANSIT_MAX_SECONDS,
            )
            assertTrue(
                "表演段 ${budget.performanceSeconds} s 超出 5–10（种子 $seed）",
                budget.performanceSeconds in WarpApproachPlanner.PERFORMANCE_MIN_SECONDS..
                    WarpApproachPlanner.PERFORMANCE_MAX_SECONDS,
            )
        }
    }

    @Test
    fun `同一种子给同一份预算`() {
        val first = WarpApproachPlanner.budgetFor(20261115L)
        val second = WarpApproachPlanner.budgetFor(20261115L)
        assertEquals(first, second)
        // 不同种子必须真的不一样，否则"随机"是假的
        val other = WarpApproachPlanner.budgetFor(20261116L)
        assertTrue("不同种子给出了同一份预算", other != first)
    }

    @Test
    fun `加载提前量只进触发视界 不进速度闭环`() {
        val withLead = WarpApproachPlanner.budgetFor(7L, loadLeadSeconds = 30.0)
        val withoutLead = WarpApproachPlanner.budgetFor(7L)
        assertEquals(withLead.transitSeconds, withoutLead.transitSeconds, 0.0)
        assertEquals(withLead.performanceSeconds, withoutLead.performanceSeconds, 0.0)
        assertEquals(30.0, withLead.totalSeconds - withoutLead.totalSeconds, 1e-9)
    }

    // ---- ② 速度上限（越界档突破） ----

    @Test
    fun `非越界档的上限就是本档上限`() {
        for (tier in ThrottleTier.entries) {
            assertEquals(
                tier.speedBandKmPerSecond().max,
                WarpApproachPlanner.speedCapKmPerSecond(tier, overdrive = false),
                1e-9,
            )
        }
    }

    @Test
    fun `越界档上限由本段距离给出且跨档连续`() {
        // 2026-11-15 新规则：阶梯首尾相接之后，"突破到上一档下限"已经没有余量，
        // 越界档的余量改为**本段距离允许的最高速**（`tierForDistance(leg).max`）。
        val tier = ThrottleTier.JUMP_STELLAR
        val legCeiling = ThrottleTier.tierForDistance(330_000.0).maxKmPerSecond
        val cap = WarpApproachPlanner.speedCapKmPerSecond(tier, overdrive = true, ceilingKmPerSecond = legCeiling)
        assertEquals("越界档上限必须正好是本段距离上限", legCeiling, cap, 1e-9)
        assertTrue(
            "这一段的上限必须跨过当前档（330 kly 的上限是星系际跃迁，比恒星际高 3 档）",
            cap > tier.speedBandKmPerSecond().max * 12,
        )
        // 行程内（非越界档）仍然被本档压住：不接受"不推越界档就拿满速度"
        assertEquals(
            tier.speedBandKmPerSecond().max,
            WarpApproachPlanner.speedCapKmPerSecond(tier, overdrive = false, ceilingKmPerSecond = legCeiling),
            1e-9,
        )
    }

    @Test
    fun `越界档任何情况下都不超过顶档标定`() {
        // 20 分钟横跨宇宙是硬标定：越界档也不许把它顶穿
        val top = ThrottleTier.JUMP_OBSERVABLE.maxKmPerSecond
        for (tier in ThrottleTier.entries) {
            val cap = WarpApproachPlanner.speedCapKmPerSecond(tier, overdrive = true)
            assertTrue("${tier.titleZh} 越界档上限 $cap 超过了顶档 $top", cap <= top * (1 + 1e-9))
        }
        val mlyPerSecond = top / (1_000_000.0 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR)
        assertEquals("顶档上限必须是 75.72 Mly/s", 75.723, mlyPerSecond, 1e-3)
    }

    // ---- ③ 触发视界 ----

    @Test
    fun `触发视界按本段上限速度判 而不是按当前速度`() {
        val budget = ApproachBudget(transitSeconds = 50.0, performanceSeconds = 8.0)
        val ceiling = ThrottleTier.JUMP_GALACTIC.maxKmPerSecond
        // 视界 = 上限速度 × 总预算 ÷ 减速度剖面系数（p=2.0 ⇒ 只有"上限速度 × 一半预算"）
        val horizonLy =
            lightYearsPerSecond(ceiling) * budget.totalSeconds /
                WarpApproachPlanner.DECELERATION_PROFILE

        assertTrue(
            "视界内没有接管",
            WarpApproachPlanner.shouldBegin(horizonLy * 0.99, ceiling, budget),
        )
        assertTrue(
            "正好在视界上应该接管",
            WarpApproachPlanner.shouldBegin(horizonLy, ceiling, budget),
        )
        assertTrue(
            "视界外不该接管",
            !WarpApproachPlanner.shouldBegin(horizonLy * 1.01, ceiling, budget),
        )
    }

    @Test
    fun `视界上的要求速度正好等于本段上限`() {
        // 这条不变量是"接管与减速连续"的全部依据：视界若偏大，接管那一刻要求速度高于
        // 本段上限，速度会被压住 → 预算时钟冻结 → 飞船在远处爬行（BUG-0106 的镜像形态）。
        val budget = ApproachBudget(transitSeconds = 50.0, performanceSeconds = 8.0)
        val ceiling = ThrottleTier.JUMP_GALACTIC.maxKmPerSecond
        val horizonLy = WarpApproachPlanner.horizonLightYears(ceiling, budget)
        val run = WarpApproachPlanner.begin(budget)
        assertEquals(
            ceiling,
            WarpApproachPlanner.requiredSpeedKmPerSecond(run, horizonLy),
            ceiling * 1e-9,
        )
    }

    @Test
    fun `视界只由本段距离上限决定 与当前档位无关`() {
        // 2026-11-15 实测修正的延伸：视界若跟着"当前档位"走，起跳那一刻档位还在最低档，
        // 45 Gly 的航段会一路裸飞到终点前几十 ly 才接管。所以视界只看本段上限。
        val budget = ApproachBudget(transitSeconds = 20.0, performanceSeconds = 5.0)
        val ceiling = ThrottleTier.tierForDistance(330_000.0).maxKmPerSecond
        val horizonLy =
            lightYearsPerSecond(ceiling) * budget.totalSeconds /
                WarpApproachPlanner.DECELERATION_PROFILE
        // 330 kly 的航段上限速度足以在 25 s 里飞过 137.5 kly，剖面上限是它的一半
        assertTrue("视界 $horizonLy ly 应该小于航段本身", horizonLy < 330_000.0)

        assertTrue(WarpApproachPlanner.shouldBegin(horizonLy * 0.5, ceiling, budget))
        assertTrue(WarpApproachPlanner.shouldBegin(horizonLy * 0.999, ceiling, budget))
        // 视界外不接管（先按本段上限巡航）
        assertTrue(!WarpApproachPlanner.shouldBegin(horizonLy * 1.5, ceiling, budget))
    }

    // ---- ④ 总时长 = 飞行 + 表演 ----

    @Test
    fun `不超预算时总用时等于飞行加表演`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val budget = ApproachBudget(transitSeconds = 50.0, performanceSeconds = 8.0)
        // 用 4 成上限（小于剖面允许的 1/p = 一半），保证整段都不撞上限
        val distanceLy =
            lightYearsPerSecond(tier.speedBandKmPerSecond().max * 0.4) * budget.totalSeconds

        val result = simulate(distanceLy, tier, overdrive = false, budget = budget)

        assertEquals(ApproachPhase.DONE, result.run.phase)
        assertEquals(
            "总用时 ${result.elapsedSeconds} s 应该正好是 50 + 8",
            budget.totalSeconds,
            result.elapsedSeconds,
            2.0 / 60.0,
        )
        assertTrue("结束时还剩 ${result.distanceLy} ly 没走完", result.distanceLy < 1e-3)
    }

    @Test
    fun `表演段全程不超过十秒且不短于五秒`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        for (seed in 1L..40L) {
            val budget = WarpApproachPlanner.budgetFor(seed)
            val distanceLy =
                lightYearsPerSecond(tier.speedBandKmPerSecond().max * 0.4) * budget.totalSeconds
            var run = WarpApproachPlanner.begin(budget)
            var distance = distanceLy
            var performanceSeconds = 0.0
            val step = 1.0 / 60.0
            var elapsed = 0.0
            while (run.phase != ApproachPhase.DONE && elapsed < 5_000.0) {
                run = WarpApproachPlanner.advance(run, distance, tier, false, step)
                val command = WarpApproachPlanner.command(run, distance, tier, false)
                if (run.phase == ApproachPhase.PERFORMANCE) performanceSeconds += step
                val speed = command.targetSpeedKmPerSecond ?: break
                distance = (distance - lightYearsPerSecond(speed) * step).coerceAtLeast(0.0)
                elapsed += step
            }
            assertEquals(
                "表演段实测 ${performanceSeconds} s（预算 ${budget.performanceSeconds} s）",
                budget.performanceSeconds,
                performanceSeconds,
                2.0 / 60.0,
            )
        }
    }

    // ---- ⑤ 锁外情况 ----

    @Test
    fun `距离近时先降档 把预算用完再贴脸`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val budget = ApproachBudget(transitSeconds = 50.0, performanceSeconds = 8.0)
        // 按本档下限飞只要十几秒。要求速度会掉到本档下限以下，
        // 而星区跃迁区间（5.72–59.6 ly/s）正好能容纳它 —— 所以应该**降档**继续按预算飞，
        // 而不是以 620 ly/s 冲到目标上（需求 4 的"自动降档"）。
        val distanceLy = lightYearsPerSecond(tier.speedBandKmPerSecond().min) * 14.0
        val result = simulate(distanceLy, tier, overdrive = false, budget = budget)

        assertEquals(ApproachPhase.DONE, result.run.phase)
        // 剖面 p=2 下要求速度随时间**线性降到 0**（不是降到某一档就停），所以降档会
        // 一路走到"还装得下当前要求速度"的那一档。起点 28.8 ly/s 在星区跃迁区间里，
        // 末尾滑进 0.55–5.72 的行星系跃迁区间 —— 落点那一档才是最终档。
        assertEquals(
            "降档序列必须逐级向下（实际 ${result.downshifts}）",
            listOf(ThrottleTier.JUMP_SECTOR, ThrottleTier.JUMP_STELLAR),
            result.downshifts,
        )
        assertEquals("最终档位是行星系跃迁", ThrottleTier.JUMP_STELLAR, result.finalTier)
        assertEquals(
            "降档后总用时应该仍然贴着预算（实测 ${result.elapsedSeconds} s）",
            budget.totalSeconds,
            result.elapsedSeconds,
            2.0 / 60.0,
        )
        assertTrue("结束时还剩 ${result.distanceLy} ly", result.distanceLy < 1e-3)
    }

    @Test
    fun `顶档远航段逼近段必须真的减速并降档 而不是一路裸飞到白光`() {
        // BUG-0106 的锁：p=1 时要求速度恒等于"当前距离 ÷ 剩余时间"，飞多快都是它自己，
        // 于是档位一直顶在 JUMP_OBSERVABLE、速度一位没掉，预算走完那一刻才降档 ——
        // 玩家看到的就是"最高档跃迁白光一闪、丢目标、没有任何减速过程"。
        // 剖面（p=2）下速度随时间**线性降到 0**，必须穿过档位边界，因此降档序列逐级向下。
        //
        // 注意这里只能要求"至少一级"：档间阶梯是 10.4 倍一级，而飞行段末尾的要求速度
        // 是上限的 `表演 ÷ 总预算`（本用例 5/105 ≈ 4.8%），也就是一个来回只能跨
        // 一到两级。想看到"连降四五级"必须把剖面系数再抬高（见
        // `docs/changes/2026-11-15-approach-deceleration-and-arrival.md` 的未决项）。
        val tier = ThrottleTier.JUMP_OBSERVABLE
        val budget = ApproachBudget(transitSeconds = 100.0, performanceSeconds = 5.0)
        val cap = tier.speedBandKmPerSecond().max
        // 取剖面允许的最大距离（起点要求速度正好等于本档上限），保证从顶档开始降
        val distanceLy =
            lightYearsPerSecond(cap) * budget.totalSeconds /
                WarpApproachPlanner.DECELERATION_PROFILE

        val result = simulate(distanceLy, tier, overdrive = true, budget = budget)

        assertEquals(ApproachPhase.DONE, result.run.phase)
        assertTrue(
            "逼近段必须发生降档（实际 ${result.downshifts}）",
            result.downshifts.isNotEmpty(),
        )
        assertTrue(
            "降档之后档位必须低于起点（实际 ${result.downshifts}）",
            result.downshifts.all { it.ordinal < tier.ordinal },
        )
        // 只降不升、且严格递减：任何一次升档都会让速度指令跳档（HUD 抖动 10 倍）
        for (index in 1 until result.downshifts.size) {
            assertTrue(
                "降档序列必须严格递减（实际 ${result.downshifts}）",
                result.downshifts[index].ordinal < result.downshifts[index - 1].ordinal,
            )
        }
        // 速度剖面单调不增（允许帧间相等）
        for (index in 1 until result.speeds.size) {
            assertTrue(
                "速度必须单调下降，第 $index 帧从 ${result.speeds[index - 1]} 涨到 ${result.speeds[index]}",
                result.speeds[index] <= result.speeds[index - 1] * (1 + 1e-9),
            )
        }
    }

    @Test
    fun `飞行段速度必须掉到上限的一成以下 否则玩家看不到减速`() {
        // 表演段不降档（那一段飞船已经停在目标门口，改档只会让贴脸中途抖一下），
        // 所以"减速过程"全部发生在飞行段：这一段必须掉一个数量级以上。
        // p=2 的解析解：飞行段末尾要求速度 = 上限 × 表演 ÷ 总预算 = 5/105 ≈ 4.8%。
        val tier = ThrottleTier.JUMP_OBSERVABLE
        val budget = ApproachBudget(transitSeconds = 100.0, performanceSeconds = 5.0)
        val cap = WarpApproachPlanner.speedCapKmPerSecond(tier, overdrive = true)
        val distanceLy =
            lightYearsPerSecond(cap) * budget.totalSeconds /
                WarpApproachPlanner.DECELERATION_PROFILE
        val step = 1.0 / 60.0
        var run = WarpApproachPlanner.begin(budget)
        var distance = distanceLy
        var firstSpeed: Double? = null
        var lastSpeed = 0.0
        while (true) {
            run = WarpApproachPlanner.advance(run, distance, tier, overdrive = true, deltaSeconds = step)
            if (run.phase != ApproachPhase.APPROACH) break
            val speed =
                WarpApproachPlanner.command(run, distance, tier, overdrive = true).targetSpeedKmPerSecond
                    ?: break
            if (firstSpeed == null) firstSpeed = speed
            lastSpeed = speed
            distance = (distance - lightYearsPerSecond(speed) * step).coerceAtLeast(0.0)
        }
        assertNotNull("飞行段一帧都没走", firstSpeed)
        assertTrue(
            "飞行段速度几乎没掉（$firstSpeed km/s → $lastSpeed km/s，上限 $cap）",
            lastSpeed <= firstSpeed!! * 0.08,
        )
    }

    @Test
    fun `连最低档都慢不下来时才提前进表演`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val budget = ApproachBudget(transitSeconds = 50.0, performanceSeconds = 8.0)
        // 20 ly 在 58 s 里按剖面要求 2×20/58 ≈ 0.69 ly/s —— 仍高于行星系跃迁下限（0.55 ly/s），
        // 所以要把距离再放近一点（10 ly ⇒ 0.34 ly/s），才轮到"没有任何一档能容纳它"。
        val distanceLy = 10.0
        // 没有任何一档能容纳它（再往下是超巡，慢 7 个数量级），于是只能以本档最低速
        // 提前抵达 —— 这正是"距离太近"的兜底分支。
        val result = simulate(distanceLy, tier, overdrive = false, budget = budget)

        assertEquals(ApproachPhase.DONE, result.run.phase)
        assertTrue(
            "没有任何档能容纳要求速度时不应该降档（实际 ${result.downshifts}）",
            result.downshifts.isEmpty(),
        )
        assertTrue(
            "这时应该早于预算进入表演（实测 ${result.elapsedSeconds} s / 预算 ${budget.totalSeconds} s）",
            result.elapsedSeconds < budget.totalSeconds,
        )
    }

    @Test
    fun `速度撞上限时飞行段时钟暂停 不会被截断成假的到站`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val budget = ApproachBudget(transitSeconds = 30.0, performanceSeconds = 6.0)
        val cap = tier.speedBandKmPerSecond().max
        // 预算只够飞 36 s 的量，这里给 4 倍距离：一定超支
        val distanceLy = lightYearsPerSecond(cap) * budget.totalSeconds * 4.0

        var run = WarpApproachPlanner.begin(budget)
        // 前 10 帧无论如何都不该走时钟（要求速度远超上限）
        repeat(10) {
            run = WarpApproachPlanner.advance(run, distanceLy, tier, false, 1.0 / 60.0)
        }
        assertEquals(ApproachPhase.APPROACH, run.phase)
        assertEquals(
            "撞上限时飞行段时钟必须原地不动",
            budget.transitSeconds,
            run.transitSecondsLeft,
            1e-6,
        )

        val result = simulate(distanceLy, tier, overdrive = false, budget = budget, maxSeconds = 2_000.0)
        assertEquals(ApproachPhase.DONE, result.run.phase)
        assertTrue(
            "超预算时总用时必须超过预算（实测 ${result.elapsedSeconds} s / 预算 ${budget.totalSeconds} s）",
            result.elapsedSeconds > budget.totalSeconds,
        )
        assertTrue("结束时还剩距离", result.distanceLy < 1e-3)
    }

    // ---- ⑥ 速度区间 ----

    @Test
    fun `每一帧的目标速度都落在本档区间内`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val band = tier.speedBandKmPerSecond()
        val budget = ApproachBudget(transitSeconds = 40.0, performanceSeconds = 7.0)
        val distanceLy = lightYearsPerSecond(band.max * 0.4) * budget.totalSeconds

        val result = simulate(distanceLy, tier, overdrive = true, budget = budget)
        val cap = WarpApproachPlanner.speedCapKmPerSecond(tier, overdrive = true)
        for (speed in result.speeds) {
            assertTrue("速度 $speed 低于本档下限 ${band.min}", speed >= band.min - 1e-6)
            assertTrue("速度 $speed 高于越界档上限 $cap", speed <= cap + 1e-6)
        }
    }

    @Test
    fun `不接管时不发速度指令`() {
        val run = ApproachRun(
            budget = ApproachBudget(10.0, 5.0),
            phase = ApproachPhase.DONE,
            transitSecondsLeft = 0.0,
            performanceSecondsLeft = 0.0,
        )
        val command =
            WarpApproachPlanner.command(run, distanceLy = 1.0, tier = ThrottleTier.JUMP_GALACTIC, overdrive = false)
        assertEquals(ApproachPhase.DONE, command.phase)
        assertNull(command.targetSpeedKmPerSecond)
        assertTrue(!command.isControlling)
    }

    // ---- ⑦ 降档 ----

    @Test
    fun `要求速度掉到本档下限以下时建议降一档`() {
        // 465 ly/s 落在星系内跃迁区间（59.6–620 ly/s）里，比团跃迁下限（67 kly/s）低得多
        val required = ThrottleTier.JUMP_GALACTIC.speedBandKmPerSecond().max * 0.75
        val target = WarpApproachPlanner.downshiftTarget(required, ThrottleTier.JUMP_CLUSTER)
        assertNotNull("应该建议降档", target)
        assertEquals(ThrottleTier.JUMP_GALACTIC, target)
    }

    @Test
    fun `要求速度落在本档下限以下若干档时直接降到能容纳它的档`() {
        // 阶梯首尾相接（2026-11-15）之后档间没有空隙：低速区间由本档下限以下的那一档接住。
        // 星系跃迁上限的 0.75 倍 = 465 ly/s，落在星系内跃迁（59.6–620 ly/s）里。
        val required = ThrottleTier.JUMP_GALACTIC.speedBandKmPerSecond().max * 0.75
        val target = WarpApproachPlanner.downshiftTarget(required, ThrottleTier.JUMP_CLUSTER)
        assertEquals(ThrottleTier.JUMP_GALACTIC, target)
        // 比目标档位更低的现状不再降（只降不升）
        assertNull(WarpApproachPlanner.downshiftTarget(required, ThrottleTier.JUMP_SECTOR))
    }

    @Test
    fun `要求速度低于最底一跃迁档下限时不降档`() {
        val bottom = ThrottleTier.entries.first { it.isJump }
        assertNull(
            WarpApproachPlanner.downshiftTarget(
                bottom.speedBandKmPerSecond().min * 0.5,
                ThrottleTier.JUMP_SECTOR,
            ),
        )
        // 高于最底档下限就一定找得到容纳它的一档（没有空隙可掉）
        for (requiredKmPerSecond in
            listOf(bottom.speedBandKmPerSecond().min * 1.01, 42.0 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR, 7_000.0 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR)) {
            assertNotNull(
                "要求速度 $requiredKmPerSecond km/s 落在档间空隙里了",
                WarpApproachPlanner.downshiftTarget(requiredKmPerSecond, ThrottleTier.JUMP_OBSERVABLE),
            )
        }
    }

    @Test
    fun `要求速度还在本档区间内时不降档`() {
        val band = ThrottleTier.JUMP_GALACTIC.speedBandKmPerSecond()
        assertNull(WarpApproachPlanner.downshiftTarget(band.min * 1.5, ThrottleTier.JUMP_GALACTIC))
        // 已是最低档时不许再降
        assertNull(
            WarpApproachPlanner.downshiftTarget(
                ThrottleTier.SUBLIGHT.speedBandKmPerSecond().min * 0.5,
                ThrottleTier.SUBLIGHT,
            ),
        )
    }

    // ---- ⑧ 相位推进 ----

    @Test
    fun `表演结束进入 DONE 于是到站门才会打开`() {
        val budget = ApproachBudget(transitSeconds = 1.0, performanceSeconds = 0.25)
        var run = WarpApproachPlanner.begin(budget)
        // 距离已经为 0：这一帧就该进表演（单帧 dt 上限 0.1 s，所以用小步）
        run = WarpApproachPlanner.advance(run, distanceLy = 0.0, tier = ThrottleTier.JUMP_GALACTIC, overdrive = false, deltaSeconds = 0.05)
        assertEquals(ApproachPhase.PERFORMANCE, run.phase)
        assertEquals(0.25, run.performanceSecondsLeft, 1e-9)
        repeat(6) {
            run = WarpApproachPlanner.advance(run, distanceLy = 0.0, tier = ThrottleTier.JUMP_GALACTIC, overdrive = false, deltaSeconds = 0.05)
        }
        assertEquals(ApproachPhase.DONE, run.phase)
        assertEquals(0.0, run.performanceSecondsLeft, 0.0)
    }

    @Test
    fun `单帧 dt 超过上限时按上限推进`() {
        val budget = ApproachBudget(transitSeconds = 10.0, performanceSeconds = 5.0)
        val run = WarpApproachPlanner.begin(budget)
        val after = WarpApproachPlanner.advance(
            run,
            distanceLy = 1.0,
            tier = ThrottleTier.JUMP_GALACTIC,
            overdrive = false,
            deltaSeconds = 5.0,
        )
        // MAX_STEP_SECONDS = 0.1 s：切后台回来的一大帧不能把预算一口吃掉
        assertEquals(budget.transitSeconds - 0.1, after.transitSecondsLeft, 1e-6)
    }
}
