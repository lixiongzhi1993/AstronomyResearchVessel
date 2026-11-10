package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 系内超巡船位积分。 */
class SystemCruiseStateTest {

    @Test
    fun `到站停靠在负Z`() {
        val docked = SystemCruiseState.dockedAt(0.2)
        assertEquals(0.0, docked.xAu, 1e-12)
        assertEquals(0.0, docked.yAu, 1e-12)
        assertEquals(-0.2, docked.zAu, 1e-12)
        assertEquals(0.2, docked.distanceToStarAu(), 1e-12)
    }

    @Test
    fun `沿船头前进距离单调接近或远离取决于方向`() {
        val start = SystemCruiseState.dockedAt(1.0)
        // 局部 +Z = 朝向主星：应缩短到星距离
        val toward = start.advance(Vec3(0f, 0f, 1f), 0.1)
        assertTrue(toward.distanceToStarAu() < start.distanceToStarAu())
        // 局部 −Z = 背离：应拉远
        val away = start.advance(Vec3(0f, 0f, -1f), 0.1)
        assertTrue(away.distanceToStarAu() > start.distanceToStarAu())
    }

    @Test
    fun `超巡速度换算为正位移`() {
        val d = SystemCruiseState.distanceAuOf(forwardKmPerSecond = 299_792.458, deltaSeconds = 1.0)
        assertEquals(SystemCruiseState.AU_PER_SECOND_AT_C, d, 1e-9)
    }

    @Test
    fun `引力井在落点距附近截断超巡满速`() {
        val arrival = 0.02
        val rawFull =
            SystemCruiseState.distanceAuOf(
                forwardKmPerSecond = 299_792.458 * 2001.0,
                deltaSeconds = 0.2,
            )
        // 满速 0.2 s ≈ 0.8 AU，远大于落点距；井内必须压到远小于此
        assertTrue("原始满速位移应很大：$rawFull", rawFull > 0.5)
        val capped =
            SystemCruiseState.gravityWellCappedStepAu(
                requestedAu = rawFull,
                distanceToStarAu = arrival,
                arrivalDistanceAu = arrival,
                deltaSeconds = 0.2,
            )
        assertTrue("井内应截断：$capped vs $rawFull", capped < rawFull * 0.05)
        assertTrue("井内仍应能缓慢离开：$capped", capped > 0.0)
        val far =
            SystemCruiseState.gravityWellCappedStepAu(
                requestedAu = rawFull,
                distanceToStarAu = arrival * SystemCruiseState.GRAVITY_WELL_FREE_PROXIMITY,
                arrivalDistanceAu = arrival,
                deltaSeconds = 0.2,
            )
        assertEquals("井外不截断", rawFull, far, 1e-12)
    }
}
