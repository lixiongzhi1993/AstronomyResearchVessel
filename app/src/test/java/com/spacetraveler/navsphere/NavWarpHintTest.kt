package com.spacetraveler.navsphere

import com.spacetraveler.warp.WarpPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 准星下方两态提示的回归锁（`nav-sphere.md` §14，2026-11-25 需求）。
 *
 * 判据：
 *
 * 1. **两态互斥**：任一输入组合只可能得到一个态，`READY` 没有秒数、`TIER_UP` 一定有；
 * 2. **口径写死**：`x` = 充能剩余（向上取整），不是"距下一档总量"；
 * 3. **圈半径 5.2°**：圈内不提示"准备跃迁"；
 * 4. **五种情况必须隐藏**：无锁定 / 跃迁档 / 停靠或地表接近 / 整层不画 / 跃迁过程中。
 */
class NavWarpHintTest {

    /** 一个"应该出现 `跃迁准备`"的基线：有锁定、巡航档、目标在圈外 30°。 */
    private fun readyInput(
        offAxisDegrees: Double? = 30.0,
        hasLockedTarget: Boolean = true,
        warpPhase: WarpPhase = WarpPhase.IDLE,
        tierIsJump: Boolean = false,
        chargeSecondsLeft: Double? = null,
        dockedOrSurfaceApproach: Boolean = false,
        overlayVisible: Boolean = true,
    ): WarpHintDecision? =
        navWarpHintOf(
            hasLockedTarget = hasLockedTarget,
            offAxisDegrees = offAxisDegrees,
            warpPhase = warpPhase,
            tierIsJump = tierIsJump,
            chargeSecondsLeft = chargeSecondsLeft,
            dockedOrSurfaceApproach = dockedOrSurfaceApproach,
            overlayVisible = overlayVisible,
        )

    @Test
    fun `巡航档锁定且在圈外时报跃迁准备`() {
        val decision = readyInput()
        assertNotNull(decision)
        assertEquals(WarpHintKind.READY, decision!!.kind)
        assertNull("准备态没有秒数", decision.secondsLeft)
    }

    @Test
    fun `目标进入准星圈就不提示准备`() {
        // 5.2° 由 float 派生量算得（3.2 + 2.0），边界附近会出现 1e-7 级表示误差；
        // 这里用 5.19 / 5.21 判"圈内 / 圈外"，不把浮点边界写进判据。
        assertNull("圈内沿等于已经对准", readyInput(offAxisDegrees = 5.19))
        assertNull(readyInput(offAxisDegrees = 1.6))
        assertNotNull("圈外一点点仍要提示", readyInput(offAxisDegrees = 5.21))
    }

    @Test
    fun `充能中报跃迁升级且秒数取充能剩余`() {
        val decision =
            readyInput(
                warpPhase = WarpPhase.CHARGING,
                chargeSecondsLeft = 2.4,
            )
        assertNotNull(decision)
        assertEquals(WarpHintKind.TIER_UP, decision!!.kind)
        assertEquals("2.4 s 剩余向上取整是 3 秒", 3, decision.secondsLeft)
    }

    @Test
    fun `充能剩零秒时报零而不是负数`() {
        val decision = readyInput(warpPhase = WarpPhase.CHARGING, chargeSecondsLeft = -0.3)
        assertEquals(WarpHintKind.TIER_UP, decision!!.kind)
        assertEquals(0, decision.secondsLeft)
    }

    @Test
    fun `两态互斥且准备态永远不带秒数`() {
        val phases = WarpPhase.entries
        for (phase in phases) {
            val decision = readyInput(warpPhase = phase, chargeSecondsLeft = 1.2)
            if (decision == null) continue
            when (decision.kind) {
                WarpHintKind.READY -> assertNull("准备态不许带秒数", decision.secondsLeft)
                WarpHintKind.TIER_UP -> assertNotNull("升级态必须带秒数", decision.secondsLeft)
            }
        }
    }

    @Test
    fun `没有锁定目标时整块隐藏`() {
        assertNull(readyInput(hasLockedTarget = false))
    }

    @Test
    fun `跃迁档不报准备态`() {
        assertNull(readyInput(tierIsJump = true))
    }

    @Test
    fun `跃迁过程中整块隐藏`() {
        assertNull(readyInput(warpPhase = WarpPhase.ALIGNING))
        assertNull(readyInput(warpPhase = WarpPhase.TRANSIT))
        assertNull(readyInput(warpPhase = WarpPhase.ARRIVED))
        assertNull(readyInput(warpPhase = WarpPhase.MISSED))
    }

    @Test
    fun `停靠与地表接近流程中不显示`() {
        assertNull(readyInput(dockedOrSurfaceApproach = true))
    }

    @Test
    fun `整层不画时不显示`() {
        assertNull(readyInput(overlayVisible = false))
    }

    @Test
    fun `角距算不出时不猜`() {
        assertNull(readyInput(offAxisDegrees = null))
        assertNull(readyInput(offAxisDegrees = Double.NaN))
    }

    @Test
    fun `圈半径可注入以便口径变更时只改一处`() {
        val decision =
            navWarpHintOf(
                hasLockedTarget = true,
                offAxisDegrees = 8.0,
                warpPhase = WarpPhase.IDLE,
                tierIsJump = false,
                chargeSecondsLeft = null,
                dockedOrSurfaceApproach = false,
                overlayVisible = true,
                ringDegrees = 10.0,
            )
        assertNull("10° 圈内不该提示", decision)
    }
}
