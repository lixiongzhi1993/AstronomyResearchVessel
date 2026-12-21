package com.spacetraveler.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抵达扑面时间线的判据（负责人 2026-11-15：「整个行星系都画好，然后行星系铺面而来」）。
 *
 * 这些断言锁的是"三样东西（中心天体 / 行星 / 轨道线）共用同一个观测距"这条不变式
 * 的**数据来源**：只要 [ArrivalApproach.observerDistanceAu] 在 p=0 时等于起点、
 * p=1 时等于落点距、中间单调递减，组合根把三个消费者接成同一份就不会再错位。
 */
class ArrivalApproachTest {

    @Test
    fun `扑面起点在系统外缘之外 能看见整片轨道线`() {
        // 最外侧 30 AU（海王星量级）⇒ 1.4 倍 = 42 AU
        val far = ArrivalApproach.farDistanceAuForOutermost(30.0, 0.018)
        assertEquals(42.0, far, 1e-9)
    }

    @Test
    fun `扑面起点至少是到站距离的两倍 否则等于没有表演`() {
        // 紧凑系统：最外侧只有 0.005 AU ⇒ 1.4 倍 = 0.007 AU，比落点距还小
        val far = ArrivalApproach.farDistanceAuForOutermost(0.005, 0.02)
        assertTrue("起点必须 ≥ 落点距 × 2，实际 $far", far >= 0.04 - 1e-12)
    }

    @Test
    fun `没有行星时起点退到下限 且仍是到站距离的两倍`() {
        val far = ArrivalApproach.farDistanceAuForOutermost(0.0, 0.018)
        assertTrue(far >= ArrivalApproach.MIN_FAR_DISTANCE_AU)
        assertTrue(far >= 0.036 - 1e-12)
    }

    @Test
    fun `进度 0 是起点 进度 1 是落点距`() {
        val far = 42.0
        val near = 0.018
        assertEquals(far, ArrivalApproach.observerDistanceAu(far, near, 0f), 1e-9)
        assertEquals(near, ArrivalApproach.observerDistanceAu(far, near, 1f), 1e-12)
    }

    @Test
    fun `观测距随进度单调递减`() {
        val far = 42.0
        val near = 0.018
        var previous = Double.MAX_VALUE
        for (step in 0..20) {
            val distance = ArrivalApproach.observerDistanceAu(far, near, step / 20f)
            assertTrue("第 $step 步（$distance AU）没有比上一步更近", distance <= previous)
            previous = distance
        }
    }

    @Test
    fun `对数插值在中点给出几何平均 而不是算术平均`() {
        val far = 100.0
        val near = 1.0
        // easeOut(0.5) = 0.75 ⇒ 100 × 0.01^0.75 = 100 × 0.0316228 ≈ 3.16228
        val middle = ArrivalApproach.observerDistanceAu(far, near, 0.5f)
        assertEquals(3.1622776601683795, middle, 1e-9)
        // 若写成线性插值，中点会是 50.5 —— 差 16 倍，观感是"前 90% 不动、最后砸脸"
        assertTrue("中点必须远小于线性中点 50.5，实际 $middle", middle < 5.0)
    }

    @Test
    fun `非法进度与非法距离都有兜底 不返回 NaN 或零`() {
        assertEquals(2.0, ArrivalApproach.observerDistanceAu(2.0, 1.0, Float.NaN), 1e-9)
        assertEquals(2.0, ArrivalApproach.observerDistanceAu(2.0, 1.0, -5f), 1e-9)
        assertEquals(1.0, ArrivalApproach.observerDistanceAu(2.0, 1.0, 99f), 1e-12)
        val fallback = ArrivalApproach.observerDistanceAu(Double.NaN, 1.0, 0.5f)
        assertTrue("非法起点必须退回一个有意义的正数", fallback > 0.0 && fallback.isFinite())
    }

    @Test
    fun `扑面船位与到站船位同一条约定 最后一帧不会跳`() {
        val near = 0.018
        assertEquals(
            SystemCruiseState.dockedAt(near),
            ArrivalApproach.cruiseAt(near),
        )
    }
}
