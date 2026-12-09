package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 望远镜工作档判定的**回归锁**。
 *
 * 这条判据决定「玩家离得远时要不要停止采样」，所以两种错法都要锁住：
 * - 冻得太早 → 隔着 1 m 就已经看不清画面（玩家以为望远镜坏了）；
 * - 冻得太晚 → 站在舱门另一头还在为一片漆黑的像面做星表采样（省不下来）。
 *
 * 另外两个边界必须永远成立：
 * - **距离未知时不许冻结**（模拟器 / 取证截图拿不到眼位）；
 * - **走近立刻恢复**（凑过来一帧都不能等），走远才要迟滞。
 */
class TelescopeVisibilityGateTest {

    /** 一帧 25 ms 的时钟步进。 */
    private val step = 0.025

    /** 在固定眼距下连续推进若干帧，返回最终档位。 */
    private fun hold(
        gate: TelescopeVisibilityGate,
        distanceM: Double?,
        frames: Int,
        startSeconds: Double,
    ): TelescopeVisibilityTier {
        var seconds = startSeconds
        var tier = gate.update(distanceM, seconds)
        repeat(frames) {
            seconds += step
            tier = gate.update(distanceM, seconds)
        }
        return tier
    }

    @Test
    fun `贴在目镜前是全速`() {
        val gate = TelescopeVisibilityGate()
        assertEquals(
            TelescopeVisibilityTier.ACTIVE,
            hold(gate, 0.28, frames = 40, startSeconds = 0.0),
        )
    }

    @Test
    fun `隔一步仍不冻结`() {
        val gate = TelescopeVisibilityGate()
        // 1.0 m：还在可观察距离内（FREEZE_M = 1.20）
        assertEquals(
            TelescopeVisibilityTier.ACTIVE,
            hold(gate, 1.0, frames = 40, startSeconds = 0.0),
        )
    }

    @Test
    fun `走出冻结距离且持续够久进入盖板档`() {
        val gate = TelescopeVisibilityGate()
        assertEquals(
            TelescopeVisibilityTier.COVERED,
            hold(gate, 1.5, frames = 40, startSeconds = 0.0),
        )
        assertFalse("盖板档不许取样", TelescopeVisibilityTier.COVERED.allowsCapture)
    }

    @Test
    fun `走出可观察距离进入隐藏档`() {
        val gate = TelescopeVisibilityGate()
        assertEquals(
            TelescopeVisibilityTier.HIDDEN,
            hold(gate, 3.0, frames = 40, startSeconds = 0.0),
        )
    }

    @Test
    fun `刚走出冻结距离的前几帧不冻结`() {
        val gate = TelescopeVisibilityGate()
        // 0.3 s 迟滞：前 10 帧（0.25 s）还没到，应当仍是全速
        assertEquals(
            TelescopeVisibilityTier.ACTIVE,
            hold(gate, 1.5, frames = 10, startSeconds = 0.0),
        )
    }

    @Test
    fun `走近立刻恢复全速`() {
        val gate = TelescopeVisibilityGate()
        hold(gate, 3.0, frames = 40, startSeconds = 0.0)
        assertEquals(TelescopeVisibilityTier.HIDDEN, gate.tier)
        // 单帧回到 0.5 m：立刻 ACTIVE，不等停留
        assertEquals(TelescopeVisibilityTier.ACTIVE, gate.update(0.5, 1.05))
        assertTrue(gate.tier.allowsCapture)
    }

    @Test
    fun `距离未知按全速处理`() {
        val gate = TelescopeVisibilityGate()
        assertEquals(TelescopeVisibilityTier.ACTIVE, hold(gate, null, frames = 40, startSeconds = 0.0))
        assertEquals(TelescopeVisibilityTier.ACTIVE, hold(gate, Double.NaN, frames = 5, startSeconds = 2.0))
        gate.update(3.0, 3.0)
        // 冻结后被"未知距离"打断：必须立刻回到全速（取证优先）
        assertEquals(TelescopeVisibilityTier.ACTIVE, gate.update(null, 3.1))
    }

    @Test
    fun `冻结档之间不需要再等停留`() {
        val gate = TelescopeVisibilityGate()
        hold(gate, 1.5, frames = 40, startSeconds = 0.0)
        assertEquals(TelescopeVisibilityTier.COVERED, gate.tier)
        // COVERED → HIDDEN 同一帧生效
        assertEquals(TelescopeVisibilityTier.HIDDEN, gate.update(5.0, 1.05))
        assertEquals(TelescopeVisibilityTier.COVERED, gate.update(1.5, 1.075))
    }

    @Test
    fun `时钟不可用时不冻结`() {
        val gate = TelescopeVisibilityGate()
        repeat(100) { gate.update(5.0, Double.NaN) }
        assertEquals(TelescopeVisibilityTier.ACTIVE, gate.tier)
    }

    @Test
    fun `阈值口径与目镜视图一致`() {
        // 冻结点必须落在"还能看见"的带内，否则会出现"已经看不见但还在算"
        assertTrue(TelescopeEyepieceView.FREEZE_M <= TelescopeEyepieceView.FADED_OUT_M)
        assertTrue(TelescopeEyepieceView.FREEZE_M > TelescopeEyepieceView.FULLY_VISIBLE_M)
        // 冻结点与淡出下限之间必须还有一段可见区域（不然盖板永远看不到）
        assertEquals(2.20, TelescopeEyepieceView.FADED_OUT_M, 1e-9)
    }

    @Test
    fun `reset 回到全速`() {
        val gate = TelescopeVisibilityGate()
        hold(gate, 5.0, frames = 40, startSeconds = 0.0)
        gate.reset()
        assertEquals(TelescopeVisibilityTier.ACTIVE, gate.tier)
        // reset 也清掉迟滞计时：重新走远仍要等停留
        assertEquals(TelescopeVisibilityTier.ACTIVE, gate.update(5.0, 1.0))
    }
}
