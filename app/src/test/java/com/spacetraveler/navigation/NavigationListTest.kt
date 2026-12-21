package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.readout.ReadoutTexts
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
 *
 * 2026-11-23（P3-C8b）：行里存的是**枚举 + 结构化距离**，措辞由 `ReadoutTexts` 渲染；
 * 中文断言逐字保留，另加英文断言。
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
        assertEquals(
            listOf("恒星", "行星", "行星"),
            rows.map { ReadoutTexts.Chinese.kindLabel(it.kind) },
        )
        assertEquals(
            "星体距离按 AU 写，且标明是轨道而不是观测",
            "轨道 0.42 AU",
            ReadoutTexts.Chinese.targetDistance(rows[1].distance),
        )
        assertEquals(
            "中心天体用观测距离",
            "观测 5.00 AU",
            ReadoutTexts.Chinese.targetDistance(rows[0].distance),
        )
        assertTrue(
            "星体目标用 AU（结构目标才用光年）",
            ReadoutTexts.Chinese.targetDistance(rows[1].distance).endsWith("AU"),
        )
        // 同一行切到英文：层级与距离都不许残留中文（P3-C8b）
        assertEquals("planet", ReadoutTexts.English.kindLabel(rows[1].kind))
        assertEquals("Orbit 0.42 AU", ReadoutTexts.English.targetDistance(rows[1].distance))
    }

    @Test
    fun `锁定读数区分有无目标`() {
        assertEquals("未锁定目标", navigationLockReadout(null))
        assertEquals("已锁定 G 型黄星 · 恒星", navigationLockReadout(star))
        assertEquals("已锁定 气态巨星 II · 行星", navigationLockReadout(outerPlanet))
    }

    @Test
    fun `锁定读数的英文版不含中文`() {
        assertEquals("No target locked", navigationLockReadout(null, texts = ReadoutTexts.English))
        assertEquals(
            "Locked G 型黄星 · star",
            navigationLockReadout(star, texts = ReadoutTexts.English),
        )
    }

    /**
     * 停靠结构：锁定已在抵达时清空，读数必须落到"已停靠"，且距离是**星表值**。
     *
     * 这条锁的是设计稿 §2.2 的硬要求：团 / 星系的 `R` 是渲染量（盘半径 3 m），
     * 按"60° 角径反算"得到的 5 m 级距离写进 HUD 就是假数。
     */
    @Test
    fun `停靠团时读数带星表距离而不是渲染距离`() {
        val cluster =
            WarpTarget(
                id = "chart:group/41220",
                name = "星系群 PGC 41220",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = Vec3.FORWARD,
                distanceLightYears = 164.0 * 3.26156e6,
                memberCount = 164,
            )
        val text = navigationLockReadout(locked = null, docked = cluster)
        assertTrue("必须写「已停靠」而不是「未锁定目标」：$text", text.startsWith("已停靠 星系群 PGC 41220"))
        assertTrue("必须带星表距离：$text", text.contains("观测 "))
        assertFalse("不能把渲染距离写成 m：$text", text.contains(" m"))

        // 英文版：措辞换成 Docked，距离走 SI 前缀，目标名的星表前缀也按界面语言译掉
        // （`星系群 PGC` → `cluster PGC`；id 不变，锁定与存档仍用 id / 数据名）。
        val english = navigationLockReadout(locked = null, docked = cluster, texts = ReadoutTexts.English)
        assertTrue("英文版要写 Docked：$english", english.startsWith("Docked "))
        assertTrue("距离要用 SI 前缀：$english", english.contains("530 Mly"))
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

    /**
     * 专名只在**渲染层**换语言：`id` 与锁定匹配不受影响，中文界面仍是数据名。
     *
     * 这是"英文界面写 Mercury、存档里仍存 水星"这条口径的锁 ——
     * 若哪天有人图省事把 `Planet.name` 改成英文，这条与
     * `docs/changes/2026-11-23-hud-deck-localization.md` §2.4 会一起失败。
     */
    @Test
    fun `英文行把水星映射成 Mercury 而 id 与中文行不变`() {
        val mercury =
            WarpTarget(
                id = "sys/mercury",
                name = "水星",
                kind = WarpTargetKind.PLANET,
                direction = Vec3.FORWARD,
                distanceLightYears = 0.39 * LIGHT_YEARS_PER_AU,
                parentId = "sol",
                orbitalRadiusAu = 0.39,
            )
        val chineseRows = navigationBodyRows(listOf(mercury), lockedId = "sys/mercury")
        val englishRows = navigationBodyRows(listOf(mercury), lockedId = "sys/mercury", texts = ReadoutTexts.English)
        assertEquals("水星", chineseRows.single().name)
        assertEquals("Mercury", englishRows.single().name)
        assertEquals("id 与语言无关", chineseRows.single().id, englishRows.single().id)
        assertTrue("锁定匹配不能用显示名", englishRows.single().locked)
        assertEquals("Mercury", hudPlanetRows(listOf(mercury), lockedId = null, texts = ReadoutTexts.English).single().name)
        assertEquals("水星", hudPlanetRows(listOf(mercury), lockedId = null).single().name)
    }

    /** 星表结构目标：英文读数是 `cluster PGC …`，中文读数仍带「星系群」。 */
    @Test
    fun `英文停靠读数把星表前缀译掉`() {
        val cluster =
            WarpTarget(
                id = "chart:group/1014",
                name = "星系群 PGC 1014",
                kind = WarpTargetKind.GALAXY_CLUSTER,
                direction = Vec3.FORWARD,
                distanceLightYears = 100.0 * 3.26156e6,
                memberCount = 20,
            )
        val english = navigationLockReadout(locked = null, docked = cluster, texts = ReadoutTexts.English)
        assertTrue("前缀要译成 cluster：$english", english.contains("cluster PGC 1014"))
        assertFalse("不能残留中文前缀：$english", english.contains("星系群"))
        assertTrue(
            "中文界面仍按数据名读：${navigationLockReadout(locked = null, docked = cluster)}",
            navigationLockReadout(locked = null, docked = cluster).contains("星系群 PGC 1014"),
        )
    }
}
