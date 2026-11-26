package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.universe.RenderTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **三段优先级的行为锁**（方案 §6：装载 > 抵达 > 飞行）。
 *
 * 锁四件事：
 * 1. 抵达表演**不可压缩** —— 任何降级路径都不改 `budget.arrivalSeconds`；
 * 2. 装载超时先压**飞行段**（`F − Δ`，下界 30 s）；
 * 3. 压完撞本档上限时**少压一点**（R6 的上限反射），不制造"按上限飞还超时"的死循环；
 * 4. 压到最低段仍消化不完 ⇒ 标 `flightCompressedToFloor`，由组合根继续 ②③④。
 */
class LegPacingArrivalPriorityTest {

    /** 恒星际跃迁档：0.55–5.724 ly/s。 */
    private val tier: ThrottleTier = ThrottleTier.JUMP_STELLAR

    private val band = tier.speedBandKmPerSecond()

    /** 本段允许的最高速取本档上限（不开放越界档）。 */
    private val ceilingKmPerSecond = band.max

    private fun budget(
        flightSeconds: Double = 60.0,
        arrivalSeconds: Double = 6.0,
        loadEstimateSeconds: Double = 4.0,
    ) = LegBudget(
        stage = LegLoadStage.SYSTEM_TO_ARRIVAL,
        loadEstimateSeconds = loadEstimateSeconds,
        flightSeconds = flightSeconds,
        arrivalSeconds = arrivalSeconds,
    )

    /** ① 装载超时 10 s、距离不紧 ⇒ 飞行段正好扣掉 10 s，抵达段原样不动。 */
    @Test
    fun `装载超时只压飞行段不压抵达段`() {
        val legBudget = budget()
        val compressed =
            LegPacingPlanner.compressedFlightSeconds(
                budget = legBudget,
                loadActualSeconds = legBudget.loadEstimateSeconds + 10.0,
                distanceLy = 60.0,
                tier = tier,
                overdrive = false,
                ceilingKmPerSecond = ceilingKmPerSecond,
            )
        assertEquals("飞行段应扣掉超时的 10 s", 50.0, compressed, 1e-9)
        assertEquals("抵达段长度不许变", 6.0, legBudget.arrivalSeconds, 1e-9)
    }

    /** 没有超时就不压缩（提前完成 / 准点都保持预算值）。 */
    @Test
    fun `未超时不做压缩`() {
        val legBudget = budget()
        assertEquals(
            60.0,
            LegPacingPlanner.compressedFlightSeconds(
                legBudget, 4.0, 60.0, tier, false, ceilingKmPerSecond,
            ),
            1e-9,
        )
        assertEquals(
            60.0,
            LegPacingPlanner.compressedFlightSeconds(
                legBudget, 2.0, 60.0, tier, false, ceilingKmPerSecond,
            ),
            1e-9,
        )
    }

    /**
     * R6：压到目标时长后要求速度会超过本档上限 ⇒ **只压到上限允许的程度**。
     *
     * `Δ = 10 s` 的目标是 50 s，但 350 ly 在 `50 + 6 s` 内的平均速度是 6.25 ly/s，
     * 超过本档上限 5.724 ly/s。此时应停在"上限允许"的 `≈ 55.2 s`，而不是硬压到 50 s。
     */
    @Test
    fun `压缩撞上限时只压到上限允许的程度`() {
        val legBudget = budget()
        val compressed =
            LegPacingPlanner.compressedFlightSeconds(
                budget = legBudget,
                loadActualSeconds = legBudget.loadEstimateSeconds + 10.0,
                distanceLy = 350.0,
                tier = tier,
                overdrive = false,
                ceilingKmPerSecond = ceilingKmPerSecond,
            )
        val maxLyPerSecond = band.max / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        val allowed = 350.0 / (maxLyPerSecond * LegPacingPlanner.CAPPED_RATIO) - 6.0
        assertEquals("应停在 v_max 允许的时长", allowed, compressed, 1e-6)
        assertTrue("必须比目标 50 s 长（少压）", compressed > 50.0)
        assertTrue("也不能超过原预算 60 s", compressed <= 60.0)
    }

    /**
     * 压到 `FLIGHT_MIN_SECONDS` 仍消化不完 Δ ⇒ 标 `flightCompressedToFloor`，
     * 并且**抵达段仍然是完整 6 s**（不会被吃掉）。
     */
    @Test
    fun `压到最低段仍不够时进入降级链`() {
        val legBudget = budget(loadEstimateSeconds = 40.0)
        var run = LegPacingPlanner.begin(legBudget)
        // 装载探针一直不报完成，先等 100 s（上限 120 s，所以还在装载段）
        repeat(1_000) {
            run =
                LegPacingPlanner.advance(
                    run = run,
                    distanceLy = 60.0,
                    tier = tier,
                    overdrive = false,
                    deltaSeconds = 0.1,
                    ceilingKmPerSecond = ceilingKmPerSecond,
                    loadCompleted = false,
                )
        }
        assertEquals("100 s 时仍应在装载段", LegPhase.LOAD, run.phase)
        // 再一帧报完成 ⇒ 超时 Δ ≈ 60.1 s ⇒ 飞行段被压到下限
        run =
            LegPacingPlanner.advance(
                run = run,
                distanceLy = 60.0,
                tier = tier,
                overdrive = false,
                deltaSeconds = 0.1,
                ceilingKmPerSecond = ceilingKmPerSecond,
                loadCompleted = true,
            )
        assertEquals(LegPhase.FLIGHT, run.phase)
        assertEquals("飞行段必须停在最低段", LegPacingPlanner.FLIGHT_MIN_SECONDS, run.flightSecondsLeft, 1e-6)
        assertTrue("必须标记进入 ②③④ 降级链", run.flightCompressedToFloor)
        assertEquals("抵达段不许被压缩", 6.0, run.budget.arrivalSeconds, 1e-9)
    }

    /** 整段走完后，抵达表演的起始剩余秒必须**正好**等于预算值（一帧都不少）。 */
    @Test
    fun `抵达表演起始永远等于预算值`() {
        val legBudget = budget()
        var run = LegPacingPlanner.begin(legBudget)
        var distance = 60.0
        var loadElapsed = 0.0
        var arrivalStart: Double? = null
        repeat(6_000) {
            val completed = loadElapsed >= legBudget.loadEstimateSeconds + 10.0
            val before = run.phase
            run =
                LegPacingPlanner.advance(
                    run = run,
                    distanceLy = distance,
                    tier = tier,
                    overdrive = false,
                    deltaSeconds = 0.05,
                    ceilingKmPerSecond = ceilingKmPerSecond,
                    loadCompleted = completed,
                )
            if (before == LegPhase.LOAD) loadElapsed += 0.05
            if (before != LegPhase.ARRIVE && run.phase == LegPhase.ARRIVE) {
                arrivalStart = run.arrivalSecondsLeft
            }
            val command =
                LegPacingPlanner.command(run, distance, tier, false, ceilingKmPerSecond)
            val speed = command.targetSpeedKmPerSecond ?: 0.0
            distance =
                (distance - speed * 0.05 / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR)
                    .coerceAtLeast(0.0)
        }
        assertEquals(
            "抵达表演起始剩余必须等于预算值",
            legBudget.arrivalSeconds,
            arrivalStart ?: Double.NaN,
            1e-9,
        )
    }

    /** 入场级别降一档：`PROXY → LOW → PLATE`，再往下没有可独立建的档。 */
    @Test
    fun `入场级别逐档降级`() {
        assertEquals(RenderTier.LOW, LegPacingPlanner.degradedArrivalTier(RenderTier.PROXY))
        assertEquals(RenderTier.PLATE, LegPacingPlanner.degradedArrivalTier(RenderTier.LOW))
        assertNull("PLATE 之下由共享层承载，降无可降", LegPacingPlanner.degradedArrivalTier(RenderTier.PLATE))
        assertEquals(RenderTier.SHELL, LegPacingPlanner.degradedArrivalTier(RenderTier.WORLD))
        assertEquals(RenderTier.PROXY, LegPacingPlanner.degradedArrivalTier(RenderTier.SHELL))
    }

    /** 抵达表演内降级闸门必须关闭（方案 §16.6 ①）。 */
    @Test
    fun `抵达表演内不允许降入场级别`() {
        val atFloor = LegRun(budget = budget(), phase = LegPhase.FLIGHT, flightCompressedToFloor = true)
        assertTrue("飞行段压到地板时必须允许降级", LegPacingPlanner.mayDegradeArrivalTier(atFloor))
        val arriving = atFloor.copy(phase = LegPhase.ARRIVE, arrivalSecondsLeft = 4.0)
        assertFalse("抵达表演内一律不许降级", LegPacingPlanner.mayDegradeArrivalTier(arriving))
        val notCompressed = atFloor.copy(flightCompressedToFloor = false)
        assertFalse("没压到地板时本来就没有降级请求", LegPacingPlanner.mayDegradeArrivalTier(notCompressed))
    }

    /** 待命圈贴脸判据：剩余距离不足本档下限 1 s 时必须放弃等待。 */
    @Test
    fun `贴脸时放弃等待`() {
        val oneSecondLy =
            band.min / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        assertTrue(
            "剩余距离不足 v_min×1s 时必须放弃等待",
            LegPacingPlanner.shouldAbandonLoadHold(oneSecondLy * 0.5, tier),
        )
        assertFalse(
            "剩余距离还够飞就不该放弃",
            LegPacingPlanner.shouldAbandonLoadHold(oneSecondLy * 10.0, tier),
        )
    }
}
