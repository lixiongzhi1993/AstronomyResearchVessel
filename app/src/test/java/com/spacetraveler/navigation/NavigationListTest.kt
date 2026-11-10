package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.LIGHT_YEARS_PER_AU
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板「导航」应用的行数据单测。
 *
 * ## 锁住的是「第几行 = 哪颗天体」
 *
 * 这一层最容易出的错不是格式，而是**顺序**：`systemBodyList()` 的顺序同时被
 * 界面行与瞄准锁定使用，一旦这里按名字或角距重排，就会出现
 * "点第 3 行锁到了第 4 颗"。这种错误在模拟器上必须靠肉眼比对，所以在这里钉死。
 */
class NavigationListTest {

    /** 主星：观测距离 5 AU。 */
    private val star =
        WarpTarget(
            id = "sys/center",
            name = "G 型黄星",
            kind = WarpTargetKind.STAR,
            direction = Vec3.FORWARD,
            distanceLightYears = 5.0 * LIGHT_YEARS_PER_AU,
        )

    /** 内侧行星：半长轴 0.42 AU。 */
    private val innerPlanet =
        WarpTarget(
            id = "sys/p1",
            name = "岩石行星 I",
            kind = WarpTargetKind.PLANET,
            direction = Vec3.FORWARD,
            distanceLightYears = 0.42 * LIGHT_YEARS_PER_AU,
            parentId = "sys",
            orbitalRadiusAu = 0.42,
        )

    /** 外侧行星：半长轴 1.80 AU。 */
    private val outerPlanet =
        WarpTarget(
            id = "sys/p2",
            name = "气态巨星 II",
            kind = WarpTargetKind.PLANET,
            direction = Vec3.FORWARD,
            distanceLightYears = 1.8 * LIGHT_YEARS_PER_AU,
            parentId = "sys",
            orbitalRadiusAu = 1.8,
        )

    @Test
    fun `行顺序与输入完全一致`() {
        val rows = navigationBodyRows(listOf(star, innerPlanet, outerPlanet), lockedId = null)
        assertEquals(listOf("sys/center", "sys/p1", "sys/p2"), rows.map { it.id })
    }

    @Test
    fun `空列表给空行表`() {
        assertTrue(navigationBodyRows(emptyList(), lockedId = null).isEmpty())
    }

    @Test
    fun `只有 id 匹配的那一行被标记为已锁定`() {
        val rows = navigationBodyRows(listOf(star, innerPlanet, outerPlanet), lockedId = "sys/p2")
        assertEquals(listOf(false, false, true), rows.map { it.locked })
    }

    @Test
    fun `没有锁定时没有任何行被标记`() {
        val rows = navigationBodyRows(listOf(star, innerPlanet), lockedId = null)
        assertFalse("lockedId 为 null 时不能有行落在选中态", rows.any { it.locked })
    }

    @Test
    fun `行里带层级标签与已格式化的距离`() {
        val rows = navigationBodyRows(listOf(star, innerPlanet, outerPlanet), lockedId = null)
        assertEquals(listOf("恒星", "行星", "行星"), rows.map { it.kindLabel })
        assertEquals("星体距离按 AU 写，且标明是轨道而不是观测", "轨道 0.42 AU", rows[1].detailText)
        assertEquals("中心天体用观测距离", "观测 5.00 AU", rows[0].detailText)
        assertTrue("结构目标才用光年", rows[1].detailText.endsWith("AU"))
    }

    @Test
    fun `锁定读数区分有无目标`() {
        assertEquals("未锁定目标", navigationLockReadout(null))
        assertEquals("已锁定 G 型黄星 · 恒星", navigationLockReadout(star))
        assertEquals("已锁定 气态巨星 II · 行星", navigationLockReadout(outerPlanet))
    }

    @Test
    fun `换系统后同一下标不会锁错天体`() {
        // 同一位置（下标 1）在两个系统里是不同天体：判据必须是 id 而不是下标
        val first = navigationBodyRows(listOf(star, innerPlanet), lockedId = "sys/p1")
        val second = navigationBodyRows(listOf(star, outerPlanet), lockedId = "sys/p1")
        assertTrue(first[1].locked)
        assertFalse("换成另一个系统后，下标 1 不该继续是选中态", second[1].locked)
    }

    /** 第三颗行星：半长轴 3.10 AU（用于验证"最多 3 行"。） */
    private val farPlanet =
        WarpTarget(
            id = "sys/p3",
            name = "冰巨 III",
            kind = WarpTargetKind.PLANET,
            direction = Vec3.FORWARD,
            distanceLightYears = 3.1 * LIGHT_YEARS_PER_AU,
            parentId = "sys",
            orbitalRadiusAu = 3.1,
        )

    /** 第四颗行星：半长轴 6.20 AU（超出 3 行上限的那一颗）。 */
    private val farthestPlanet =
        WarpTarget(
            id = "sys/p4",
            name = "岩石行星 IV",
            kind = WarpTargetKind.PLANET,
            direction = Vec3.FORWARD,
            distanceLightYears = 6.2 * LIGHT_YEARS_PER_AU,
            parentId = "sys",
            orbitalRadiusAu = 6.2,
        )

    @Test
    fun `面板行星行只挑行星 不含主星`() {
        val rows = hudPlanetRows(listOf(star, innerPlanet, outerPlanet), lockedId = null)
        assertEquals(listOf("sys/p1", "sys/p2"), rows.map { it.id })
        assertFalse("主星是恒星，不属于「本系行星」", rows.any { it.name == "G 型黄星" })
    }

    @Test
    fun `面板行星行按轨道由近到远且最多三行`() {
        val bodies = listOf(star, farthestPlanet, outerPlanet, innerPlanet, farPlanet)
        val rows = hudPlanetRows(bodies, lockedId = null)
        assertEquals("乱序输入也必须按半长轴升序", listOf("sys/p1", "sys/p2", "sys/p3"), rows.map { it.id })
        assertEquals(3, rows.size)
    }

    @Test
    fun `锁定的行星永远占第一行`() {
        // 锁的是最外侧那颗：它必须出现在第 1 行，否则面板无法回答"我锁的是谁"
        val bodies = listOf(star, innerPlanet, outerPlanet, farPlanet, farthestPlanet)
        val rows = hudPlanetRows(bodies, lockedId = "sys/p4")
        assertEquals("sys/p4", rows.first().id)
        assertTrue("锁定行要带上标记", rows.first().locked)
        assertEquals("其余按轨道由近到远补满", 3, rows.size)
        assertEquals(listOf("sys/p4", "sys/p1", "sys/p2"), rows.map { it.id })
    }

    @Test
    fun `不在行星系时面板行星行为空`() {
        assertTrue(hudPlanetRows(emptyList(), lockedId = null).isEmpty())
        assertTrue("只有主星时也算没有行星", hudPlanetRows(listOf(star), lockedId = null).isEmpty())
    }
}
