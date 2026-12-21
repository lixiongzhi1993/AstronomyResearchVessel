package com.spacetraveler.universe

import com.spacetraveler.universe.BudgetCeilingLatch
import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * **评审 R2 的锁**：预算只压"可以压"的目标。
 *
 * 1. `PRIMARY` 永不受压 —— 否则抵达表演的入场级别会被压到贴片以下，表演开不了；
 * 2. 贴地带（θ_phys ≥ 60° 或离地 ≤ 40 km）完全豁免 —— 脚下的地面降成贴片会露出
 *    "世界尽头"硬边，那是 P2 硬缺陷，比掉帧严重；
 * 3. 预算只往下压，不上抬；
 * 4. 3 s 滞回由 [BudgetCeilingLatch] 负责，单帧压力不生效。
 */
class RenderTierBudgetCeilingTest {

    @Test
    fun `PRIMARY 永不受预算影响`() {
        val tier =
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 30.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 1_000_000.0,
                budgetCeiling = RenderTier.PLATE,
            )
        assertEquals(RenderTier.PROXY, tier)
    }

    @Test
    fun `贴地带内预算降档必须被拒`() {
        // 条件一：θ_phys ≥ 60°（高度取贴地，避免 R16 的高度上限先把它压成 PROXY）
        assertEquals(
            RenderTier.SHELL,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 70.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 10.0,
                budgetCeiling = RenderTier.PLATE,
            ),
        )

        // 条件二：离地 ≤ 40 km（这里角径只有 20°，单靠角度不豁免）
        assertEquals(
            RenderTier.PROXY,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 20.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.SECONDARY,
                altitudeAboveGroundM = 40_000.0,
                budgetCeiling = RenderTier.PLATE,
            ),
        )
    }

    @Test
    fun `远离地面且不在贴地带时预算才生效`() {
        assertEquals(
            RenderTier.PLATE,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 20.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.SECONDARY,
                altitudeAboveGroundM = 40_001.0,
                budgetCeiling = RenderTier.PLATE,
            ),
        )
    }

    @Test
    fun `预算只往下压不上抬`() {
        assertEquals(
            "角径只值 BLOB 时，预算给 PLATE 也不能把它抬上去",
            RenderTier.BLOB,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 0.2,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.SECONDARY,
                altitudeAboveGroundM = Double.POSITIVE_INFINITY,
                budgetCeiling = RenderTier.WORLD,
            ),
        )
    }

    @Test
    fun `单帧压力不生效 连续超预算 3 秒才下压`() {
        val latch = BudgetCeilingLatch()
        assertNull("第一帧：还没到 3 s", latch.update(overBudget = true, ceiling = RenderTier.PLATE, deltaSeconds = 1.0))
        assertNull("2.9 s：还差一点", latch.update(overBudget = true, ceiling = RenderTier.PLATE, deltaSeconds = 1.9))
        assertEquals(
            "攒满 3 s 才压",
            RenderTier.PLATE,
            latch.update(overBudget = true, ceiling = RenderTier.PLATE, deltaSeconds = 0.2),
        )
        assertEquals(
            "保持",
            RenderTier.PLATE,
            latch.update(overBudget = true, ceiling = RenderTier.PLATE, deltaSeconds = 0.1),
        )
    }

    @Test
    fun `恢复也要连续 3 秒才解除`() {
        val latch = BudgetCeilingLatch()
        // 先压下去（3 s）
        latch.update(true, RenderTier.PLATE, 3.1)
        assertEquals(RenderTier.PLATE, latch.activeCeiling)
        // 恢复 2.9 s：还没到，保持压力
        assertEquals(RenderTier.PLATE, latch.update(false, null, 2.9))
        // 再 0.2 s：解除
        assertNull(latch.update(false, null, 0.2))
    }
}
