package com.spacetraveler.warp

import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.starmap.HomeReturnTargets
import com.spacetraveler.universe.HomeGalaxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 返航目标**能不能真的被锁到**的接线锁（P1-A7，缺口 #8）。
 *
 * [HomeReturnTargets] 只负责算几何；能不能被瞄准锥捕获由 [WarpTargeting.priorityOf] 决定。
 * 这两处任何一处漏改，症状都一样：飞出母星系后再也锁不到"银河系"，
 * 而日志里只能看到"没有候选" —— 所以必须有一份测试把两头接起来。
 */
class HomeReturnTargetingTest {

    /** 船在另一个星系里（层级三级齐全：团 / 星系 / 行星系）。 */
    private val awayLocation =
        WarpLocation(
            clusterId = "chart:group/3081121",
            galaxyId = "chart:group/3081121/g0",
            systemId = "chart:group/3081121/g0/s0",
        )

    /** 船离母星系 2 Mly。 */
    private val shipAwayLy = UniversalPosition(2.0e6, 0.0, 0.0)

    @Test
    fun `飞出母星系后船头对准原点就能锁到母星系`() {
        val targets = HomeReturnTargets.of(shipAwayLy)
        val aim = WarpTargeting(targets).acquire(targets.first().direction, awayLocation)
        assertEquals(
            "返航目标必须能在瞄准锥里被捕获（priorityOf 对母星系给了最高优先级）",
            HomeGalaxy.ID,
            aim?.target?.id,
        )
    }

    @Test
    fun `已在母星系里时同一份动态目标不能再被锁`() {
        // 回归：动态目标的距离是按"到原点"算的，已在母星系里时这个距离退化成 0，
        // 倒计时算不出来。`priorityOf` 的第一条守卫（id == location.galaxyId）必须排除它。
        val targets = HomeReturnTargets.of(shipAwayLy)
        val insideHome = WarpLocation(galaxyId = HomeGalaxy.ID, systemId = "Sol")
        val aim = WarpTargeting(targets).acquire(targets.first().direction, insideHome)
        assertNull("在母星系里不能把母星系当跃迁目标", aim)
    }

    @Test
    fun `返航目标只有在飞出母星系之后才存在`() {
        // 与 `HomeReturnTargets.of` 的分界一致：1 ly 容差内不建目标，
        // 所以"目标表里一直挂着一条距离 0 的银河系"这种坏状态不可能出现。
        assertEquals(0, HomeReturnTargets.of(UniversalPosition.ORIGIN).size)
        assertEquals(2, HomeReturnTargets.of(shipAwayLy).size)
    }
}
