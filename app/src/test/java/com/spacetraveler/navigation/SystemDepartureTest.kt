package com.spacetraveler.navigation

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 撤场景门槛（[SystemDeparture]）的回归锁：BUG-0099。
 *
 * ## 锁的是哪条不变量
 *
 * "行星系跃迁档下出发系必须在一两帧内退到身后"。它由两件事共同决定：
 *
 * 1. 跃迁档**也要推进**语义船位（组合根的事，模拟器截图验）；
 * 2. 走多远算离开（本对象，纯函数）。
 *
 * 第 2 条一旦被调大（例如把下限抬到 10 万 AU），现象会退回"轨道线一直顶在前方"。
 * 所以这里同时钉住门槛数值与"跃迁档一帧就过门槛"这个量级关系。
 */
class SystemDepartureTest {

    /** 太阳系：最外轨道 30 AU → 门槛 120 AU（4 倍），不是 100 AU 的地板。 */
    @Test
    fun `太阳系门槛是最外轨道的四倍`() {
        assertEquals(120.0, SystemDeparture.detachDistanceAu(30.0), 1e-9)
    }

    /** 紧致行星系（最外 0.5 AU）：4 倍只有 2 AU，必须被 100 AU 的地板兜住。 */
    @Test
    fun `紧致行星系落在 100AU 地板上`() {
        assertEquals(SystemDeparture.MIN_DETACH_DISTANCE_AU, SystemDeparture.detachDistanceAu(0.5), 1e-9)
    }

    /** 没有行星（只有中心天体）也要有正门槛，否则"到主星 0 AU 就撤场景"。 */
    @Test
    fun `没有行星时用下限而不是零`() {
        assertEquals(SystemDeparture.MIN_DETACH_DISTANCE_AU, SystemDeparture.detachDistanceAu(0.0), 1e-9)
    }

    /** 非有限读数按"还没离开"处理：宁可多画一帧，也不要凭空撤场景。 */
    @Test
    fun `日距读数异常时不判离开`() {
        assertFalse(SystemDeparture.hasDeparted(Double.NaN, 30.0))
        assertFalse(SystemDeparture.hasDeparted(Double.POSITIVE_INFINITY, 30.0))
    }

    /**
     * 跃迁档**一帧**就过门槛（这是修 BUG-0099 的依据）。
     *
     * 恒星际跃迁最低速 0.55 ly/s ≈ 34 800 AU/s；40 Hz 一帧 870 AU，
     * 是太阳系门槛（120 AU）的 7 倍。所以"跃迁档下出发系停在原地"只能是
     * 船位没有被推进，不可能是门槛定得太高。
     */
    @Test
    fun `恒星际跃迁一帧就飞出撤场景门槛`() {
        val stepAu =
            SystemCruiseState.distanceAuOf(
                forwardKmPerSecond = ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond().min,
                deltaSeconds = 1.0 / 40.0,
            )
        assertTrue(
            "一帧走 ${"%.1f".format(stepAu)}AU，必须超过太阳系门槛 120AU",
            SystemDeparture.hasDeparted(stepAu, 30.0),
        )
    }

    /**
     * 超巡档**不能**一帧就过门槛：200c 一帧只有 0.01 AU，
     * 若判成"离开"，玩家在系内正常巡航时窗外会突然被撤掉。
     */
    @Test
    fun `超巡一帧不撤场景`() {
        val stepAu =
            SystemCruiseState.distanceAuOf(
                forwardKmPerSecond = ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND,
                deltaSeconds = 1.0 / 40.0,
            )
        assertFalse(
            "超巡一帧只走 ${"%.4f".format(stepAu)}AU，不该判离开",
            SystemDeparture.hasDeparted(stepAu, 30.0),
        )
    }
}
