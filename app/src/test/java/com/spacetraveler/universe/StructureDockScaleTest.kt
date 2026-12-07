package com.spacetraveler.universe

import com.spacetraveler.universe.StructureDockScale
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「飞多远才看得出结构在变小」的回归锁（负责人 2026-11-16 的第一性原则）。
 *
 * 锁的不是某一个系数，而是**几何 + 速度表**共同给出的结论：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 停靠距离与半角互为反函数 | 起点写错（例如把直径当半径），60° 构图一开始就不对 |
 * | 半角随远离严格减小、随靠近严格增大 | 符号写反 ⇒ 飞船往前飞结构反而变大 |
 * | 超巡 60 s 的角径变化 < 1e-6° | 有人把"截断"改成每帧按速度积分，画面在亚光速就开始漂 |
 * | 团跃迁 0.3 s 跨过 0.25° 重建步长 | 反过来把角径钉死 ⇒ 跃迁档飞远了结构还占着 60° |
 * | 1% 直径 ≈ 0.29° | 判据被悄悄改成"位移超过某个固定光年数" |
 */
class StructureDockScaleTest {

    /** 停靠距离与半角互为反函数：从 `d₀` 反算回来必须是 30°。 */
    @Test
    fun `停靠距离反算回停靠半角`() {
        val radius = StructureDockScale.radiusLightYears(WarpTargetKind.GALAXY_CLUSTER, 100)
        val distance = StructureDockScale.dockingDistanceLightYears(radius)
        assertEquals(StructureDockScale.dockHalfAngleDeg, StructureDockScale.halfAngleDegrees(radius, distance), 1e-9)
        // d₀ = R / tan30° = 1.732 R
        assertEquals(radius * 1.7320508075688772, distance, 1.0)
    }

    /** 尺度表：单星系 100 kly；富团 14 Mly；没有 `Ngal` 的团按富团算。 */
    @Test
    fun `星系与富团取各自的量级`() {
        assertEquals(
            StructureDockScale.GALAXY_DIAMETER_LIGHT_YEARS,
            StructureDockScale.diameterLightYears(WarpTargetKind.GALAXY, null),
            1.0,
        )
        assertEquals(
            StructureDockScale.RICH_CLUSTER_DIAMETER_LIGHT_YEARS,
            StructureDockScale.diameterLightYears(WarpTargetKind.GALAXY_CLUSTER, 100),
            1.0,
        )
        assertEquals(
            StructureDockScale.RICH_CLUSTER_DIAMETER_LIGHT_YEARS,
            StructureDockScale.diameterLightYears(WarpTargetKind.GALAXY_CLUSTER, null),
            1.0,
        )
    }

    /** 成员数 1 的群体量上是**一颗星系**，不是一团；直径随成员数单调不减且封顶。 */
    @Test
    fun `稀疏群按单星系算且随成员数单调封顶`() {
        val single = StructureDockScale.diameterLightYears(WarpTargetKind.GALAXY_CLUSTER, 1)
        assertEquals(StructureDockScale.GALAXY_DIAMETER_LIGHT_YEARS, single, 1.0)

        var previous = single
        for (members in intArrayOf(2, 5, 10, 25, 50, 100, 164, 278, 1000)) {
            val diameter = StructureDockScale.diameterLightYears(WarpTargetKind.GALAXY_CLUSTER, members)
            assertTrue("成员 $members 的直径比上一档小：$diameter < $previous", diameter >= previous - 1e-6)
            assertTrue(
                "成员 $members 超过上限：$diameter",
                diameter <= StructureDockScale.MAX_CLUSTER_DIAMETER_LIGHT_YEARS + 1e-6,
            )
            previous = diameter
        }
    }

    /** 远离 ⇒ 半角变小；靠近 ⇒ 半角变大；贴脸被夹在 89° 以内。 */
    @Test
    fun `半角随远离变小随靠近变大`() {
        val radius = StructureDockScale.radiusLightYears(WarpTargetKind.GALAXY_CLUSTER, 164)
        val distance = StructureDockScale.dockingDistanceLightYears(radius)
        val docked = StructureDockScale.halfAngleDegrees(radius, distance)
        val further = StructureDockScale.halfAngleDegrees(radius, distance * 2.0)
        val closer = StructureDockScale.halfAngleDegrees(radius, distance * 0.5)
        assertTrue("远离后半角没有变小", further < docked)
        assertTrue("靠近后半角没有变大", closer > docked)
        // 贴脸（距离远小于半径）仍要落在可渲染区间里
        val inside = StructureDockScale.halfAngleDegrees(radius, 0.0)
        assertTrue("贴脸半角越界：$inside", inside <= StructureDockScale.MAX_HALF_ANGLE_DEG)
        assertTrue(inside >= 85.0)
    }

    /** 超巡（200c）飞一分钟，角径变化连 1e-6° 都不到 —— 这就是"截断"的来源。 */
    @Test
    fun `超巡一分钟看不出角径变化`() {
        val radius = StructureDockScale.radiusLightYears(WarpTargetKind.GALAXY_CLUSTER, 164)
        val diameter = radius * 2.0
        val distance = StructureDockScale.dockingDistanceLightYears(radius)
        // 超巡满杆 200.1c ≈ 6.34e-6 ly/s，取 60 s
        val travel = 6.34e-6 * 60.0
        val before = StructureDockScale.halfAngleDegrees(radius, distance)
        val after = StructureDockScale.halfAngleDegrees(radius, distance + travel)
        assertTrue("超巡一分钟角径变化太大：${before - after}°", before - after < 1e-6)
        val fraction = StructureDockScale.travelledFraction(travel, diameter)
        assertTrue("超巡一分钟位移占比太大：$fraction", fraction < 1e-9)
    }

    /** 星系团跃迁满杆 0.3 s 就跨过一个 0.25° 重建步长 —— 这时画面**必须**跟着变。 */
    @Test
    fun `团跃迁零点三秒跨过重建步长`() {
        val radius = StructureDockScale.radiusLightYears(WarpTargetKind.GALAXY_CLUSTER, 164)
        val distance = StructureDockScale.dockingDistanceLightYears(radius)
        // JUMP_CLUSTER 满杆 = 699 100 ly/s
        val travel = 699_100.0 * 0.3
        val before = StructureDockScale.halfAngleDegrees(radius, distance)
        val after = StructureDockScale.halfAngleDegrees(radius, distance + travel)
        assertTrue("团跃迁 0.3 s 角径只变了 ${before - after}°，小于重建步长", before - after >= 0.25)
    }

    /** 1% 直径 ≈ 0.29°，与 `visibleTravelFraction` 的反解一致。 */
    @Test
    fun `百分之一直径约等于零点二九度`() {
        val stepFraction = StructureDockScale.visibleTravelFraction(30.0, 0.25)
        assertTrue("步长比例应落在 0.8% 附近：$stepFraction", stepFraction in 0.0075..0.0090)

        val radius = 1.0
        val distance = StructureDockScale.dockingDistanceLightYears(radius)
        val before = StructureDockScale.halfAngleDegrees(radius, distance)
        val after = StructureDockScale.halfAngleDegrees(radius, distance + 0.01 * 2.0 * radius)
        assertEquals(0.29, before - after, 0.02)
    }

    /** 边界：半径非法时不炸、返回停靠半角；位移占比在直径非法时为 0。 */
    @Test
    fun `非法输入退回停靠半角`() {
        assertEquals(StructureDockScale.dockHalfAngleDeg, StructureDockScale.halfAngleDegrees(0.0, 1.0), 1e-9)
        assertEquals(StructureDockScale.dockHalfAngleDeg, StructureDockScale.halfAngleDegrees(Double.NaN, 1.0), 1e-9)
        assertEquals(0.0, StructureDockScale.dockingDistanceLightYears(0.0), 0.0)
        assertEquals(0.0, StructureDockScale.travelledFraction(1.0, 0.0), 0.0)
        assertEquals(
            StructureDockScale.MAX_HALF_ANGLE_DEG,
            StructureDockScale.clampHalfAngleDeg(120.0),
            1e-9,
        )
        assertEquals(
            StructureDockScale.MIN_HALF_ANGLE_DEG,
            StructureDockScale.clampHalfAngleDeg(-5.0),
            1e-9,
        )
    }
}
