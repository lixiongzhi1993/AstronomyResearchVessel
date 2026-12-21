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
    fun `倒车位移必须真的移动船位`() {
        // BUG-0067：`advance()` 的首行判据 `> 0.0` 把负位移当非法输入丢掉 ⇒
        // HUD 速度显示为负、姿态在变，但窗外完全静止（玩家读作"卡住了"）。
        val start = SystemCruiseState.dockedAt(1.0)
        val backward = start.advance(Vec3(0f, 0f, 1f), -0.1)
        assertEquals("倒车必须真的改船位", -1.1, backward.zAu, 1e-9)
        assertTrue("倒车应远离主星", backward.distanceToStarAu() > start.distanceToStarAu())
    }

    @Test
    fun `零位移与非法位移不移动船位`() {
        val start = SystemCruiseState.dockedAt(1.0)
        assertEquals(start, start.advance(Vec3(0f, 0f, 1f), 0.0))
        assertEquals(start, start.advance(Vec3(0f, 0f, 1f), Double.NaN))
        assertEquals(start, start.advance(Vec3(0f, 0f, 1f), Double.POSITIVE_INFINITY))
    }

    @Test
    fun `引力井限速对倒车只压幅度不丢符号`() {
        // 井内倒车：限速要生效（幅度被压小），方向必须还是负的
        val arrival = 0.02
        val rawBackward = -SystemCruiseState.distanceAuOf(299_792.458 * 2001.0, 0.2)
        assertTrue("原始倒车位移应很大：$rawBackward", rawBackward < -0.5)
        val capped =
            SystemCruiseState.gravityWellCappedStepAu(
                requestedAu = rawBackward,
                distanceToStarAu = arrival,
                arrivalDistanceAu = arrival,
                deltaSeconds = 0.2,
            )
        assertTrue("井内倒车必须被限速（读数 $capped）", capped > rawBackward)
        assertTrue("倒车符号不能被丢掉（读数 $capped）", capped < 0.0)
        val far =
            SystemCruiseState.gravityWellCappedStepAu(
                requestedAu = rawBackward,
                distanceToStarAu = arrival * SystemCruiseState.GRAVITY_WELL_FREE_PROXIMITY,
                arrivalDistanceAu = arrival,
                deltaSeconds = 0.2,
            )
        assertEquals("井外不截断，且符号原样保留", rawBackward, far, 1e-12)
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
