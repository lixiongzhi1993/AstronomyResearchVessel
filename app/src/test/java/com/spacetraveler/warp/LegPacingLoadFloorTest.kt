package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **装载段的下限纪律**（方案 §6.3 `T_load_cap` 与 §6.6 R10）。
 *
 * 锁三件事：
 * 1. `loadWaitCapSeconds = clamp(3 × 估计 + 20, 30, 120)`；
 * 2. 装载段速度**恒为**本档下限 `v_min`（不许被 `min` 压到下限之下 —— 那个 `min` 永远不会生效）；
 * 3. "别飞过头"改由**提前让渡**处理：`D_rem ≤ v_min × 剩余装载时间` ⇒ 立刻进飞行段。
 */
class LegPacingLoadFloorTest {

    private val tier: ThrottleTier = ThrottleTier.JUMP_STELLAR

    private val band = tier.speedBandKmPerSecond()

    private val ceilingKmPerSecond = band.max

    private fun budget(loadEstimateSeconds: Double = 4.0) =
        LegBudget(
            stage = LegLoadStage.SYSTEM_TO_ARRIVAL,
            loadEstimateSeconds = loadEstimateSeconds,
            flightSeconds = 60.0,
            arrivalSeconds = 6.0,
        )

    /** 等待上限：下界 30 s、上界 120 s、中间是 `3 × 估计 + 20`。 */
    @Test
    fun `装载等待上限被夹在三十到一百二十秒`() {
        assertEquals("估计 0 ⇒ 夹到下限 30", 30.0, LegPacingPlanner.loadWaitCapSeconds(0.0), 1e-9)
        assertEquals("估计 4 ⇒ 32", 32.0, LegPacingPlanner.loadWaitCapSeconds(4.0), 1e-9)
        assertEquals(
            "估计 45 ⇒ 155 必须夹到上限 120",
            120.0,
            LegPacingPlanner.loadWaitCapSeconds(45.0),
            1e-9,
        )
        assertEquals("负估计按 0 处理", 30.0, LegPacingPlanner.loadWaitCapSeconds(-5.0), 1e-9)
    }

    /** 装载段速度恒为 `v_min`：即使剩余距离很小、也绝不返回低于下限的请求（R10）。 */
    @Test
    fun `装载段速度恒为档位下限`() {
        val run = LegPacingPlanner.begin(budget(loadEstimateSeconds = 30.0))
        assertEquals(LegPhase.LOAD, run.phase)
        // 剩余距离只够飞 0.001 ly，仍然请求 v_min —— 飞控会把更低的请求钳回 v_min，
        // 所以"压到下限以下"既无效又掩盖了真实机制
        val command =
            LegPacingPlanner.command(
                run = run,
                distanceLy = 0.001,
                tier = tier,
                overdrive = false,
                ceilingKmPerSecond = ceilingKmPerSecond,
            )
        assertEquals(band.min, command.targetSpeedKmPerSecond!!, 1e-9)
        assertEquals("装载段不许降档", null, command.downshiftTo)
    }

    /** 剩余距离不够按 `v_min` 押完剩余装载时间 ⇒ 提前让渡进飞行段（R10 的"别飞过头"）。 */
    @Test
    fun `距离不够时装载段提前让渡`() {
        val run = LegPacingPlanner.begin(budget(loadEstimateSeconds = 30.0))
        val after =
            LegPacingPlanner.advance(
                run = run,
                distanceLy = 0.1,
                tier = tier,
                overdrive = false,
                deltaSeconds = 0.1,
                ceilingKmPerSecond = ceilingKmPerSecond,
                loadCompleted = false,
            )
        assertEquals("应当提前让渡到飞行段", LegPhase.FLIGHT, after.phase)
        assertTrue("必须标记提前让渡（日志 `PACE: 装载段提前让渡`）", after.loadHandoverEarly)
        assertEquals("提前让渡不是超时", 0.0, after.loadOverrunSeconds, 1e-9)
        assertEquals(
            "提前让渡不压缩飞行段（没有超时）",
            60.0,
            after.flightSecondsLeft,
            1e-9,
        )
    }

    /** 距离充足时不提前让渡（装载段照常等探针）。 */
    @Test
    fun `距离充足时不提前让渡`() {
        val run = LegPacingPlanner.begin(budget(loadEstimateSeconds = 30.0))
        val after =
            LegPacingPlanner.advance(
                run = run,
                distanceLy = 100.0,
                tier = tier,
                overdrive = false,
                deltaSeconds = 0.1,
                ceilingKmPerSecond = ceilingKmPerSecond,
                loadCompleted = false,
            )
        assertEquals(LegPhase.LOAD, after.phase)
        assertFalse(after.loadHandoverEarly)
    }
}
