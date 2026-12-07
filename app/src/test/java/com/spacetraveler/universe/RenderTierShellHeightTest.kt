package com.spacetraveler.universe

import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTiers
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **评审 R16 的锁**：`SHELL` / `WORLD` 只允许在"贴地"时使用。
 *
 * T2 曲壳带是贴在窗外 1 m、相对舱室不动的四边形。离地超过 40 km 还让它生效，
 * 玩家看到的就不是"一颗星球"而是"一张跟着船走的地表" —— 这正是 BUG-0127 复现 #3
 * 的观感来源。所以超过 40 km 必须退 `PROXY`（真球面代理），**不是**退贴片：
 * 那颗天体在画面上依然很大，只是不该再"贴窗"。
 */
class RenderTierShellHeightTest {

    @Test
    fun `离地 500 km 时 SHELL 退 PROXY`() {
        assertEquals(
            RenderTier.PROXY,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 70.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 500_000.0,
            ),
        )
    }

    @Test
    fun `离地正好 40 km 仍可用 SHELL`() {
        assertEquals(
            RenderTier.SHELL,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 70.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = RenderTiers.SURFACE_TIER_MAX_ALTITUDE_M,
            ),
        )
    }

    @Test
    fun `超过 40 km 一毫米就退档`() {
        assertEquals(
            RenderTier.PROXY,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 70.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = RenderTiers.SURFACE_TIER_MAX_ALTITUDE_M + 0.001,
            ),
        )
    }

    @Test
    fun `高度上限只压 SHELL 与 WORLD 不压 PROXY 及以下`() {
        // 离地 500 km 时 20° 本来就是 PROXY，高度规则不该再往下压
        assertEquals(
            RenderTier.PROXY,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 20.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 500_000.0,
            ),
        )
        // 10° 是 LOW，高度规则不参与
        assertEquals(
            RenderTier.LOW,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 10.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = 500_000.0,
            ),
        )
    }

    @Test
    fun `高度未知按不再贴窗处理`() {
        assertEquals(
            RenderTier.PROXY,
            RenderTiers.resolve(
                physicalHalfAngleDegrees = 89.0,
                kind = RenderBodyKind.ROCKY,
                role = RenderRole.PRIMARY,
                altitudeAboveGroundM = Double.POSITIVE_INFINITY,
            ),
        )
    }
}
