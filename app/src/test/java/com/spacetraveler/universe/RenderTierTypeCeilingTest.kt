package com.spacetraveler.universe

import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **评审 R5 的锁**：类型上限让"没有那种东西"的天体到不了那一档。
 *
 * 没有这张表时，一颗贴到 70° 的恒星会被角径一路判成 `SHELL`，然后露出"发光的假地表"；
 * 气巨会被当成"可降落"，打开 T3 地形与降落判定 —— 两条都是 P1 级别的假模拟。
 */
class RenderTierTypeCeilingTest {

    @Test
    fun `类型上限表逐条成立`() {
        assertEquals(RenderTier.LOW, RenderTiers.typeCeiling(RenderBodyKind.STAR))
        assertEquals(RenderTier.LOW, RenderTiers.typeCeiling(RenderBodyKind.BLACK_HOLE))
        assertEquals(RenderTier.SHELL, RenderTiers.typeCeiling(RenderBodyKind.GAS_GIANT))
        assertEquals(RenderTier.WORLD, RenderTiers.typeCeiling(RenderBodyKind.ROCKY))
        assertEquals(RenderTier.LOW, RenderTiers.typeCeiling(RenderBodyKind.STRUCTURE))
    }

    @Test
    fun `恒星贴到 89 度也到不了 SHELL`() {
        // 89° 角径单独判是 WORLD，但类型上限把它压回 LOW
        val tier =
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 89.0,
                kind = RenderBodyKind.STAR,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = Double.POSITIVE_INFINITY,
            )
        assertEquals(RenderTier.LOW, tier)
        assertTrue("恒星不允许有地表档", tier.ordinal < RenderTier.SHELL.ordinal)
    }

    @Test
    fun `气巨可以到 SHELL 但到不了 WORLD`() {
        val atSeventy =
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 70.0,
                kind = RenderBodyKind.GAS_GIANT,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 10.0,
            )
        assertEquals(RenderTier.SHELL, atSeventy)

        val atEightyNine =
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 89.0,
                kind = RenderBodyKind.GAS_GIANT,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 10.0,
            )
        assertEquals(RenderTier.SHELL, atEightyNine)
    }

    @Test
    fun `只有岩质天体可以到 WORLD`() {
        for (kind in RenderBodyKind.entries) {
            val tier =
                RenderTiers.resolve(
                    physicalHalfAngleDegrees = 89.0,
                    kind = kind,
                    role = RenderRole.PRIMARY,
                    altitudeAboveGroundM = 10.0,
                )
            assertEquals(
                "kind=$kind 的上限应恰好是 typeCeiling",
                RenderTiers.typeCeiling(kind),
                tier,
            )
        }
    }

    @Test
    fun `角色上限是硬上限 次目标到不了 WORLD`() {
        assertEquals(RenderTier.WORLD, RenderTiers.roleCeiling(RenderRole.PRIMARY))
        assertEquals(RenderTier.PROXY, RenderTiers.roleCeiling(RenderRole.SALIENT))
        assertEquals(RenderTier.PROXY, RenderTiers.roleCeiling(RenderRole.SECONDARY))
        assertEquals(RenderTier.BLOB, RenderTiers.roleCeiling(RenderRole.AMBIENT))

        val secondaryOnRocky =
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 89.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.SECONDARY,
                altitudeAboveGroundM = 10.0,
            )
        assertEquals(RenderTier.PROXY, secondaryOnRocky)
    }
}
