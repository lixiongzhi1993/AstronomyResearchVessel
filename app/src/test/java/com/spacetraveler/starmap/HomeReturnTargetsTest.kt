package com.spacetraveler.starmap

import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 返航目标的回归锁（P1-A7，缺口 #8）。
 *
 * 母星系在原点，无法静态写进目标表 —— 必须由船位现算。锁两件事：
 * 1. **什么时候不建**（在母星系里 / 位置不可信）—— 距离 0 的目标算不出跃迁时间；
 * 2. **方向必须是"从船指向原点"** —— 写反的话玩家按返航会飞得离银河系越来越远。
 */
class HomeReturnTargetsTest {

    @Test
    fun `在母星系里不建返航目标`() {
        assertTrue(
            "原点容差内 = 已经在家，返航没有意义",
            HomeReturnTargets.of(UniversalPosition.ORIGIN).isEmpty(),
        )
        assertTrue(
            "容差内的小偏移同理（1 ly 以内）",
            HomeReturnTargets.of(UniversalPosition(0.5, -0.4, 0.3)).isEmpty(),
        )
    }

    @Test
    fun `位置不可信时不建返航目标`() {
        assertTrue(
            "NaN 位置算不出方向，宁可没有目标也不能指向 NaN",
            HomeReturnTargets.of(UniversalPosition(Double.NaN, 0.0, 0.0)).isEmpty(),
        )
    }

    @Test
    fun `飞出母星系后必须给出银河系与太阳系两条目标`() {
        val ship = UniversalPosition(1.0e6, 0.0, 0.0)
        val targets = HomeReturnTargets.of(ship)
        assertEquals("必须是两条：航点（银河系）+ 子目标（太阳系）", 2, targets.size)
        val home = targets[0]
        val sol = targets[1]
        assertEquals(HomeGalaxy.ID, home.id)
        assertEquals("母星系必须是星系类目标（抵达后才会降档找成员）", WarpTargetKind.GALAXY, home.kind)
        assertEquals(SolarSystem.ID, sol.id)
        assertEquals(WarpTargetKind.PLANETARY_SYSTEM, sol.kind)
        assertEquals("太阳系必须挂在母星系下面，下潜链才接得上", HomeGalaxy.ID, sol.parentId)
    }

    @Test
    fun `两条目标同方向同距离`() {
        val ship = UniversalPosition(3.0e5, 4.0e5, 0.0) // 5e5 ly，故意取 3-4-5
        val targets = HomeReturnTargets.of(ship)
        assertEquals(2, targets.size)
        assertEquals("距离 = 船到原点的距离", 5.0e5, targets[0].distanceLightYears, 1e-9)
        assertEquals(
            "两条同距：这一段没有额外的光年可飞",
            targets[0].distanceLightYears,
            targets[1].distanceLightYears,
            1e-9,
        )
        assertEquals("两条同方向", targets[0].direction, targets[1].direction)
    }

    @Test
    fun `方向必须从船指向原点`() {
        // 船在 +X 方向 1 Mly：返航方向必须与"从原点指向船"的方向相反。
        // 不直接断言某个分量符号：星图 → Stage 要过两次固定旋转，写死符号等于把旋转矩阵也焊在测试里。
        val ship = UniversalPosition(1.0e6, 0.0, 0.0)
        val outbound = ChartDirection.stageDirection(ChartVector(1.0e6, 0.0, 0.0))
        val homeward = HomeReturnTargets.of(ship).first().direction
        val dot = outbound.x * homeward.x + outbound.y * homeward.y + outbound.z * homeward.z
        assertTrue("返航方向必须与出航方向反向（点积 ≈ −1），实际=$dot", dot < -0.99f)
        assertEquals("方向必须是单位向量", 1f, homeward.length(), 1e-4f)
    }

    @Test
    fun `返航目标判定只认母星系与太阳系`() {
        assertTrue(HomeReturnTargets.isReturnTarget(HomeGalaxy.ID))
        assertTrue(HomeReturnTargets.isReturnTarget(SolarSystem.ID))
        assertTrue("普通星图目标不是返航对", !HomeReturnTargets.isReturnTarget("chart:group/12345"))
    }
}
