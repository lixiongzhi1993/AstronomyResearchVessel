package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **由预算反推跃迁档的锁**（方案 §6.2 / §10 第 5 步）。
 *
 * 取代写死的 60 s 参考（`ThrottleTier.tierForDistance`）：装载估计 8 s 与 40 s 的两段
 * 同样距离，要求的全程平均速度不同，档位就该不同。
 *
 * 锁四件事：
 * 1. 选的是**能容纳 `v_avg` 的最低档**（不是最近档、不是最高档）；
 * 2. `v_avg` 低于底档下限时返回 `null`（本段不该走跃迁）；
 * 3. 装载估计变大 → 档位不升（单调性）；
 * 4. 距离变大 / 时间变短 → 档位不降。
 */
class ThrottleTierFromBudgetTest {

    /** 装配一份固定时长的预算（飞行 + 抵达给定，装载估计可变）。 */
    private fun budget(
        loadEstimateSeconds: Double,
        flightSeconds: Double = 60.0,
        arrivalSeconds: Double = 8.0,
    ) =
        LegBudget(
            stage = LegLoadStage.SYSTEM_TO_ARRIVAL,
            loadEstimateSeconds = loadEstimateSeconds,
            flightSeconds = flightSeconds,
            arrivalSeconds = arrivalSeconds,
        )

    /** 100 ly / 100 s ⇒ 1.0 ly/s ⇒ 只能落在恒星际跃迁（0.55–5.72 ly/s）。 */
    @Test
    fun `按平均速度选最低能容纳的档`() {
        val tier =
            LegPacingPlanner.tierForBudget(
                budget = budget(loadEstimateSeconds = 32.0, flightSeconds = 60.0, arrivalSeconds = 8.0),
                distanceLy = 100.0,
            )
        assertEquals(ThrottleTier.JUMP_STELLAR, tier)
    }

    /** 选中的档**必须真的容纳 `v_avg`**，且低一档容纳不下（否则就不是"最低"）。 */
    @Test
    fun `选中档容纳平均速度且低一档容不下`() {
        val distanceLy = 12_000.0
        val legBudget = budget(loadEstimateSeconds = 10.0, flightSeconds = 90.0, arrivalSeconds = 9.0)
        val tier = LegPacingPlanner.tierForBudget(legBudget, distanceLy)
        assertNotNull("这个平均速度必须有档位可用", tier)
        val average = distanceLy / legBudget.totalSeconds
        assertTrue(
            "本档必须容纳 v_avg=$average ly/s，档上限=${tier!!.maxLightYearsPerSecond}",
            average <= tier.maxLightYearsPerSecond,
        )
        val jumpTiers = ThrottleTier.jumpTiers
        val index = jumpTiers.indexOf(tier)
        if (index > 0) {
            assertTrue(
                "低一档不该容纳 v_avg=$average ly/s",
                average > jumpTiers[index - 1].maxLightYearsPerSecond,
            )
        }
    }

    /** 底档下限以下 ⇒ `null`（交回超巡 / 亚光速，不许硬套跃迁档）。 */
    @Test
    fun `平均速度低于底档下限时返回 null`() {
        // 1 ly / (0 + 60 + 8) s ≈ 0.0147 ly/s，远低于 0.55 ly/s
        assertNull(
            LegPacingPlanner.tierForBudget(
                budget = budget(loadEstimateSeconds = 0.0),
                distanceLy = 1.0,
            ),
        )
    }

    /** 距离非正 / 非有限 ⇒ `null`（坏数据不许挑档）。 */
    @Test
    fun `非法距离返回 null`() {
        val legBudget = budget(loadEstimateSeconds = 10.0)
        assertNull(LegPacingPlanner.tierForBudget(legBudget, 0.0))
        assertNull(LegPacingPlanner.tierForBudget(legBudget, -5.0))
        assertNull(LegPacingPlanner.tierForBudget(legBudget, Double.NaN))
    }

    /** 装载越久 ⇒ 总时长越长 ⇒ 平均速度越低 ⇒ 档位不升（方案 §6.3 ① 的单调性）。 */
    @Test
    fun `装载估计变大档位不升`() {
        val distanceLy = 4_000.0
        var previous: ThrottleTier? = null
        for (loadSeconds in listOf(0.0, 5.0, 15.0, 40.0, 90.0)) {
            val tier = LegPacingPlanner.tierForBudget(budget(loadSeconds), distanceLy)
            if (previous != null && tier != null) {
                assertTrue(
                    "装载 ${loadSeconds}s 时档位不该比更短的装载更高：$tier > $previous",
                    tier.ordinal <= previous!!.ordinal,
                )
            }
            previous = tier
        }
    }

    /** 距离越大 ⇒ 平均速度越高 ⇒ 档位不降。 */
    @Test
    fun `距离变大档位不降`() {
        val legBudget = budget(loadEstimateSeconds = 10.0)
        var previous: ThrottleTier? = null
        for (distanceLy in listOf(10.0, 100.0, 10_000.0, 1_000_000.0, 100_000_000.0)) {
            val tier = LegPacingPlanner.tierForBudget(legBudget, distanceLy)
            if (previous != null && tier != null) {
                assertTrue(
                    "距离 ${distanceLy}ly 时档位不该比更近的更低：$tier < $previous",
                    tier.ordinal >= previous!!.ordinal,
                )
            }
            previous = tier
        }
    }

    /** `budgetFor` 产出的预算能直接被 `tierForBudget` 消费（接线自检）。 */
    @Test
    fun `预算种子产物可直接推档`() {
        val legBudget =
            LegPacingPlanner.budgetFor(
                seed = 42L,
                stage = LegLoadStage.GALAXY_TO_SYSTEM,
                loadEstimateSeconds = 12.0,
            )
        val tier = LegPacingPlanner.tierForBudget(legBudget, distanceLy = 2_500.0)
        assertNotNull("同一种子的预算必须能推出档位", tier)
        assertTrue("飞行时长必须落在表演区间内", legBudget.flightSeconds in 30.0..120.0)
        assertTrue("抵达时长必须落在表演区间内", legBudget.arrivalSeconds in 5.0..10.0)
    }
}
