package com.spacetraveler.universe

import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 七档阈值的**边界**与**滞回**（方案 `render-target-tiers-and-leg-pacing.md` §4、§9.2）。
 *
 * 这张表就是"画多细"的唯一口径：所有取严都按 [RenderTier.ordinal] 比大小，所以边界
 * 落错一格（例如 `2.0°` 写成 `<=`）会让一整类天体在整条飞行里错档，必须逐条钉住。
 */
class RenderTierTest {

    @Test
    fun `七档阈值边界逐一对上表`() {
        // POINT / BLOB：0.05°
        assertEquals(RenderTier.POINT, RenderTiers.tierFromAngle(0.0499))
        assertEquals(RenderTier.BLOB, RenderTiers.tierFromAngle(0.05))

        // BLOB / PLATE：0.5°
        assertEquals(RenderTier.BLOB, RenderTiers.tierFromAngle(0.4999))
        assertEquals(RenderTier.PLATE, RenderTiers.tierFromAngle(0.5))

        // PLATE / LOW：2°
        assertEquals(RenderTier.PLATE, RenderTiers.tierFromAngle(1.9999))
        assertEquals(RenderTier.LOW, RenderTiers.tierFromAngle(2.0))

        // LOW / PROXY：12°
        assertEquals(RenderTier.LOW, RenderTiers.tierFromAngle(11.999))
        assertEquals(RenderTier.PROXY, RenderTiers.tierFromAngle(12.0))

        // PROXY / SHELL：60°
        assertEquals(RenderTier.PROXY, RenderTiers.tierFromAngle(59.999))
        assertEquals(RenderTier.SHELL, RenderTiers.tierFromAngle(60.0))

        // SHELL / WORLD：85°
        assertEquals(RenderTier.SHELL, RenderTiers.tierFromAngle(84.999))
        assertEquals(RenderTier.WORLD, RenderTier.entries.last())
        assertEquals(RenderTier.WORLD, RenderTiers.tierFromAngle(85.0))
    }

    @Test
    fun `坏数据退化为星点而不升档`() {
        // 一个 NaN 半角如果不退化，会一路落到 else 分支变成 WORLD（给坏数据建真地形）
        assertEquals(RenderTier.POINT, RenderTiers.tierFromAngle(Double.NaN))
        assertEquals(RenderTier.POINT, RenderTiers.tierFromAngle(Double.NEGATIVE_INFINITY))
        assertEquals(RenderTier.POINT, RenderTiers.tierFromAngle(-3.0))
    }

    @Test
    fun `上下界函数与阈值表一致`() {
        assertEquals(0.05, RenderTiers.upperBoundaryDegrees(RenderTier.POINT), 1e-12)
        assertEquals(0.5, RenderTiers.upperBoundaryDegrees(RenderTier.BLOB), 1e-12)
        assertEquals(2.0, RenderTiers.upperBoundaryDegrees(RenderTier.PLATE), 1e-12)
        assertEquals(12.0, RenderTiers.upperBoundaryDegrees(RenderTier.LOW), 1e-12)
        assertEquals(60.0, RenderTiers.upperBoundaryDegrees(RenderTier.PROXY), 1e-12)
        assertEquals(85.0, RenderTiers.upperBoundaryDegrees(RenderTier.SHELL), 1e-12)
        assertTrue(
            "WORLD 之上没有下一档",
            RenderTiers.upperBoundaryDegrees(RenderTier.WORLD) == Double.POSITIVE_INFINITY,
        )

        assertEquals(0.0, RenderTiers.lowerBoundaryDegrees(RenderTier.POINT), 1e-12)
        assertEquals(0.05, RenderTiers.lowerBoundaryDegrees(RenderTier.BLOB), 1e-12)
        assertEquals(85.0, RenderTiers.lowerBoundaryDegrees(RenderTier.WORLD), 1e-12)
    }

    @Test
    fun `取严按序数取最小值`() {
        assertEquals(
            RenderTier.PLATE,
            RenderTiers.strictest(RenderTier.WORLD, RenderTier.PLATE, RenderTier.PROXY),
        )
        assertEquals(RenderTier.BLOB, RenderTiers.strictest(null, RenderTier.BLOB))
        assertEquals(
            "全部为 null 时退到最低档（不会崩、也不会误升档）",
            RenderTier.POINT,
            RenderTiers.strictest(null, null),
        )
    }

    @Test
    fun `升档要过 max(10%, 0_02) 余量且停够 0_5 秒`() {
        // 边界 0.05°：余量 max(0.005, 0.02) = 0.02° ⇒ 门槛 0.07°；停留 ≥ 0.5 s
        assertEquals(
            "越过余量：升档",
            RenderTier.BLOB,
            RenderTiers.applyHysteresis(RenderTier.POINT, 0.07, 0.5),
        )
        assertEquals(
            "只有比值余量（0.06°）不够：绝对下限要 0.02°",
            RenderTier.POINT,
            RenderTiers.applyHysteresis(RenderTier.POINT, 0.06, 1.0),
        )
        assertEquals(
            "差一点点：不跨",
            RenderTier.POINT,
            RenderTiers.applyHysteresis(RenderTier.POINT, 0.054, 1.0),
        )
        assertEquals(
            "角径够了但没停够 0.5 s：不升",
            RenderTier.POINT,
            RenderTiers.applyHysteresis(RenderTier.POINT, 0.08, 0.4),
        )
    }

    @Test
    fun `降档要过 max(10%, 0_02) 余量且停够 1 秒`() {
        // 从 BLOB 降档：下界 0.05°，余量 0.02° ⇒ 门槛 0.03°；必须停够 1.0 s
        assertEquals(
            "越过余量：降档",
            RenderTier.POINT,
            RenderTiers.applyHysteresis(RenderTier.BLOB, 0.03, 1.0),
        )
        assertEquals(
            "只有比值余量（0.044°）不够",
            RenderTier.BLOB,
            RenderTiers.applyHysteresis(RenderTier.BLOB, 0.044, 5.0),
        )
        assertEquals(
            "在 0.03–0.05 之间：保持 BLOB（否则星点层会闪）",
            RenderTier.BLOB,
            RenderTiers.applyHysteresis(RenderTier.BLOB, 0.048, 5.0),
        )
        assertEquals(
            "没停够 1.0 s：不降",
            RenderTier.BLOB,
            RenderTiers.applyHysteresis(RenderTier.BLOB, 0.02, 0.9),
        )
    }

    @Test
    fun `阈值附近的抖动不产生换档`() {
        // 这个夹缝（0.03–0.07）就是滞回带：来回抖也不换档
        val jitter = doubleArrayOf(0.052, 0.048, 0.053, 0.047)
        var tier = RenderTier.BLOB
        for (angle in jitter) {
            tier = RenderTiers.applyHysteresis(tier, angle, 2.0)
            assertEquals("θ=$angle 不该换档", RenderTier.BLOB, tier)
        }
    }

    @Test
    fun `上一帧层级为 WORLD 时大幅后退才降档`() {
        assertEquals(
            "84° 只跌了 1°，余量 8.5° 没到：保持 WORLD",
            RenderTier.WORLD,
            RenderTiers.applyHysteresis(RenderTier.WORLD, 84.0, 2.0),
        )
        assertEquals(
            "86° 仍是 WORLD",
            RenderTier.WORLD,
            RenderTiers.applyHysteresis(RenderTier.WORLD, 86.0, 2.0),
        )
        assertEquals(
            "跌到 76°（< 85 − 8.5）：降一档到 SHELL（不一步掉到 PROXY）",
            RenderTier.SHELL,
            RenderTiers.applyHysteresis(RenderTier.WORLD, 76.0, 2.0),
        )
    }
}
