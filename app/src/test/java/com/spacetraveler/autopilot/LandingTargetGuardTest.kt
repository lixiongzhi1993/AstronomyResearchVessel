package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `LandingTargetGuard` 的锁：只有"导航目标 = 降落候选"才放行。
 *
 * 背景见 BUG-0172：抵达海王星（无高度场）后评估挑中冥王星，
 * `requestLanding` 受理后把船一步拖了 9.5 AU。
 */
class LandingTargetGuardTest {

    @Test
    fun `导航目标是候选天体时放行`() {
        assertNull(LandingTargetGuard.rejectionFor("地球", "地球"))
    }

    @Test
    fun `气巨航点挑到远处岩石天体时必须拒绝`() {
        assertEquals(
            LandingRejectReason.TARGET_HAS_NO_TERRAIN,
            LandingTargetGuard.rejectionFor("海王星", "冥王星"),
        )
    }

    @Test
    fun `没有导航目标时放行（手动降落与调试摆位）`() {
        assertNull(LandingTargetGuard.rejectionFor(null, "地球"))
    }

    @Test
    fun `候选还没记下名字时放行（交给前置分支报没有评估）`() {
        assertNull(LandingTargetGuard.rejectionFor("地球", null))
    }
}
