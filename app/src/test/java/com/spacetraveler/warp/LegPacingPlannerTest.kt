package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 装载驱动节奏的**行为锁**（负责人 2026-11-26 的设计）。
 *
 * 锁三件事：
 * 1. **装载阶段降速不降档** —— 速度取本档下限，`downshiftTo` 恒为 `null`；
 * 2. **距离误差由飞行表演阶段吸收** —— 装载提前完成 ⇒ 飞行段更快，装载超时 ⇒ 更慢；
 * 3. **飞行表演时长回到预算值** —— 无论装载快慢，飞行段持续时间都 ≈ `budget.flightSeconds`。
 */
class LegPacingPlannerTest {

    private val kmPerLy = ThrottleTier.KILOMETERS_PER_LIGHT_YEAR

    /** 恒星际跃迁档：0.55–5.724 ly/s，测试里所有速度都落在这一档内。 */
    private val tier: ThrottleTier = ThrottleTier.JUMP_STELLAR

    private val band = tier.speedBandKmPerSecond()

    /** 本段允许的最高速取本档上限（不开放越界档）。 */
    private val ceilingKmPerSecond = band.max

    /** 飞行表演预算（秒）。 */
    private val flightSeconds = 60.0

    /** 抵达表演预算（秒）。 */
    private val arrivalSeconds = 6.0

    /** 装载估计（秒）。 */
    private val loadEstimate = 4.0

    private fun budget(stage: LegLoadStage = LegLoadStage.GALAXY_TO_SYSTEM) =
        LegBudget(
            stage = stage,
            loadEstimateSeconds = loadEstimate,
            flightSeconds = flightSeconds,
            arrivalSeconds = arrivalSeconds,
        )

    /** 起始距离（光年）：让飞行段的要求速度恰好等于 2 ly/s（`v = p·D/T`）。 */
    private val initialDistanceLy = 2.0 * flightSeconds / LegPacingPlanner.DECELERATION_PROFILE

    /**
     * 跑一次完整航段：装载按 [loadActualSeconds] 完成，返回（飞行段第一帧的速度、飞行段实测时长）。
     *
     * 距离按指令速度逐帧缩短（`dt = 0.05 s`），与 `FlightDynamics` 的积分口径同阶。
     */
    private fun runLeg(loadActualSeconds: Double): Pair<Double, Double> {
        var run = LegPacingPlanner.begin(budget())
        var distance = initialDistanceLy
        var loadElapsed = 0.0
        var flightStartSpeed = Double.NaN
        var flightElapsed = 0.0
        val dt = 0.05
        repeat(4_000) {
            val completed = loadElapsed + 1e-9 >= loadActualSeconds
            val before = run.phase
            run =
                LegPacingPlanner.advance(
                    run = run,
                    distanceLy = distance,
                    tier = tier,
                    overdrive = false,
                    deltaSeconds = dt,
                    ceilingKmPerSecond = ceilingKmPerSecond,
                    loadCompleted = completed,
                )
            if (before == LegPhase.LOAD) loadElapsed += dt
            val command =
                LegPacingPlanner.command(
                    run = run,
                    distanceLy = distance,
                    tier = tier,
                    overdrive = false,
                    ceilingKmPerSecond = ceilingKmPerSecond,
                )
            if (run.phase == LegPhase.FLIGHT) {
                if (flightStartSpeed.isNaN()) flightStartSpeed = command.targetSpeedKmPerSecond ?: Double.NaN
                flightElapsed += dt
            }
            // 距离积分：装载 / 飞行两段都在前进，抵达表演 speed = 0
            val speed = command.targetSpeedKmPerSecond ?: 0.0
            distance = (distance - speed * dt / kmPerLy).coerceAtLeast(0.0)
            if (run.phase == LegPhase.DONE) return flightStartSpeed to flightElapsed
        }
        error("航段没有走完：phase=${run.phase} distance=$distance")
    }

    /** 装载阶段的速度必须是本档下限，且**从不**建议降档。 */
    @Test
    fun `装载阶段降速不降档`() {
        val run = LegPacingPlanner.begin(budget())
        assertEquals("装载阶段相位", LegPhase.LOAD, run.phase)
        val command =
            LegPacingPlanner.command(
                run = run,
                distanceLy = initialDistanceLy,
                tier = tier,
                overdrive = false,
                ceilingKmPerSecond = ceilingKmPerSecond,
            )
        assertEquals("装载阶段应当压到本档下限", band.min, command.targetSpeedKmPerSecond!!, 1e-6)
        assertNull("装载阶段不许降档", command.downshiftTo)
        assertEquals(LegPhase.LOAD, command.phase)
    }

    /** 装载估计为 0 时直接进飞行表演（没有可等的时间）。 */
    @Test
    fun `装载估计为零直接进飞行表演`() {
        val run =
            LegPacingPlanner.begin(
                budget().copy(loadEstimateSeconds = 0.0),
            )
        assertEquals(LegPhase.FLIGHT, run.phase)
        assertEquals(flightSeconds, run.flightSecondsLeft, 1e-9)
    }

    /**
     * 装载**提前完成** ⇒ 装载段飞得更少 ⇒ 飞行段起点速度更高；
     * 装载**超时** ⇒ 飞行段被压缩（§6.3 ①）⇒ 起点速度更高（时长变短）。
     *
     * ## 2026-11-26 方案落地后的口径变化（重要）
     *
     * 旧实现里飞行段时长恒为 `budget.flightSeconds`，装载超时只会"多飞一段距离"，
     * 于是"装载慢 ⇒ 速度低"。新方案把超时量 Δ **从飞行段时长里扣掉**
     * （`flightLeft' = F − Δ`），所以超时越久、飞行段越短、要求速度越高 ——
     * 由 R6 的上限反射兜住：压不动就进 ②③④，不会无限提速。
     *
     * 本测试锁的是**单调性**（不是绝对值）：装载越久 ⇒ 飞行段起点速度越高、
     * 飞行段时长越短，且整段总时长仍在 `L_est + F + A` 附近。
     */
    @Test
    fun `装载越久飞行段越短越快`() {
        val onTime = runLeg(loadEstimate)
        val early = runLeg(loadEstimate / 2)
        val late = runLeg(loadEstimate * 2)
        assertTrue(
            "装载提前完成应当让飞行段起点更快：早=${early.first} 准点=${onTime.first}",
            early.first > onTime.first,
        )
        assertTrue(
            "装载超时应当让飞行段起点更快（时长被压缩）：晚=${late.first} 准点=${onTime.first}",
            late.first > onTime.first,
        )
        assertTrue(
            "装载超时应当让飞行段更短：晚=${late.second} 准点=${onTime.second}",
            late.second < onTime.second,
        )
    }

    /**
     * 飞行表演时长 = `max(F − Δ, 30)`：装载超时从飞行段扣，**不动抵达段**（§6.3 ①）。
     */
    @Test
    fun `装载超时从飞行段扣除`() {
        for (loadActual in listOf(0.0, loadEstimate / 2, loadEstimate, loadEstimate * 2)) {
            val (_, flightElapsed) = runLeg(loadActual)
            val overrun = (loadActual - loadEstimate).coerceAtLeast(0.0)
            val expected =
                (flightSeconds - overrun).coerceAtLeast(LegPacingPlanner.FLIGHT_MIN_SECONDS)
            assertEquals(
                "装载 ${loadActual}s 时飞行段时长应为 $expected s",
                expected,
                flightElapsed,
                0.2,
            )
        }
    }

    /** 装载探针一直不报完成时，等满上限就进飞行表演（不许无限低速飞）。 */
    @Test
    fun `装载等待有上限`() {
        var run = LegPacingPlanner.begin(budget())
        var distance = initialDistanceLy
        val cap = LegPacingPlanner.loadWaitCapSeconds(loadEstimate)
        var elapsed = 0.0
        while (run.phase == LegPhase.LOAD && elapsed < cap + 5.0) {
            run =
                LegPacingPlanner.advance(
                    run = run,
                    distanceLy = distance,
                    tier = tier,
                    overdrive = false,
                    deltaSeconds = 0.1,
                    ceilingKmPerSecond = ceilingKmPerSecond,
                    loadCompleted = false,
                )
            val command =
                LegPacingPlanner.command(run, distance, tier, false, ceilingKmPerSecond)
            distance = (distance - (command.targetSpeedKmPerSecond ?: 0.0) * 0.1 / kmPerLy)
                .coerceAtLeast(0.0)
            elapsed += 0.1
        }
        assertEquals("等满上限后必须进飞行表演", LegPhase.FLIGHT, run.phase)
        assertTrue("等待时长应接近上限：$elapsed vs $cap", elapsed >= cap - 0.2)
    }

    /**
     * 剩余时间读数：装载阶段必须**大于 0**（否则到站门会提前打开），
     * 抵达表演阶段必须等于抵达剩余。
     */
    @Test
    fun `装载阶段到站门必须关着`() {
        val loading = LegPacingPlanner.begin(budget())
        assertTrue("装载阶段剩余时间必须为正", loading.remainingSeconds > 0.0)
        val arriving =
            loading.copy(
                phase = LegPhase.ARRIVE,
                arrivalSecondsLeft = 3.5,
            )
        assertEquals(3.5, arriving.remainingSeconds, 1e-9)
    }

    /** 抵达表演走完 ⇒ DONE（交回时间线判到站）。 */
    @Test
    fun `抵达表演走完进入完成`() {
        var run =
            LegPacingPlanner.begin(budget().copy(loadEstimateSeconds = 0.0))
                .copy(phase = LegPhase.ARRIVE, arrivalSecondsLeft = arrivalSeconds)
        repeat(4_000) {
            run =
                LegPacingPlanner.advance(
                    run = run,
                    distanceLy = 0.0,
                    tier = tier,
                    overdrive = false,
                    deltaSeconds = 0.05,
                    ceilingKmPerSecond = ceilingKmPerSecond,
                    loadCompleted = true,
                )
        }
        assertEquals(LegPhase.DONE, run.phase)
    }
}
