package com.spacetraveler.universe

import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetOccurrence
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.StarClass
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.universe.systemBodyTargetsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 太阳系样本系统：**数值必须能被玩家核对**（"以太阳系为样本"这句话的全部依据）。
 *
 * 这里不验生成器能生成什么，只验四件事：
 * 1. 13 个轨道天体齐全（8 大行星 + 5 矮行星）、顺序按半长轴严格递增
 *    （否则 `SystemSkyFromCruise` 的方位角与 HUD 序号都会错位）；
 * 2. 关键半长轴就是公开观测值（地球 1.00、木星 5.20、海王星 30.07、阋神星 67.78）；
 * 3. 派生量走 `PlanetModel`（地球平衡温度落在 250–260 K、表面重力约 1 g），
 *    而不是手写的"看起来像"的数字；
 * 4. 矮行星是**天文学分类**不是尺寸分类：它们被显式标成 `DWARF_PLANET`，
 *    而生成器永远不会产出这一档（见 `PlanetOccurrence.kindOfRadiusEarth`）。
 *
 * ⚠️ 按位置取天体（`planets[4]`）只在**同时**断言名字时才安全：加一颗矮行星就会整体错位。
 * 新用例请优先用 `planetNamed("…")`。
 */
class SolarSystemTest {

    @Test
    fun `十三个天体按半长轴严格递增`() {
        val planets = SolarSystem.SYSTEM.planets
        assertEquals("太阳系 = 8 大行星 + 5 矮行星", 13, planets.size)
        assertEquals("8 颗行星", 8, planets.count { it.kind != PlanetKind.DWARF_PLANET })
        assertEquals("5 颗矮行星", 5, planets.count { it.kind == PlanetKind.DWARF_PLANET })
        planets.zipWithNext().forEach { (inner, outer) ->
            assertTrue(
                "${inner.name}（${inner.semiMajorAxisAu} AU）必须在 ${outer.name}（${outer.semiMajorAxisAu} AU）内侧",
                inner.semiMajorAxisAu < outer.semiMajorAxisAu,
            )
        }
    }

    @Test
    fun `行星名是中文且地球在约定下标上`() {
        val planets = SolarSystem.SYSTEM.planets
        assertEquals("水星", planets.first().name)
        assertEquals("地球必须在 EARTH_INDEX 上", "地球", planets[SolarSystem.EARTH_INDEX].name)
        // 最外侧的是矮行星（阋神星比海王星远），所以"最后一颗行星"要按类型筛
        assertEquals("海王星是最外侧的行星", "海王星", planets.last { it.kind != PlanetKind.DWARF_PLANET }.name)
        assertEquals("阋神星是最外侧的天体", "阋神星", planets.last().name)
    }

    @Test
    fun `关键半长轴是公开观测值`() {
        // 全部按名字取：位置会随天体表变长而错位，名字不会
        fun axisOf(name: String): Double = SolarSystem.planetNamed(name)!!.semiMajorAxisAu
        assertEquals("地球 1.0000 AU", 1.0000, axisOf("地球"), 1e-6)
        assertEquals("木星 5.2044 AU", 5.2044, axisOf("木星"), 1e-4)
        assertEquals("海王星 30.070 AU", 30.070, axisOf("海王星"), 1e-3)
        // 矮行星：谷神星在小行星带里、冥王星在柯伊伯带、阋神星在更外侧
        assertEquals("谷神星 2.7665 AU", 2.7665, axisOf("谷神星"), 1e-4)
        assertEquals("冥王星 39.482 AU", 39.482, axisOf("冥王星"), 1e-3)
        assertEquals("阋神星 67.78 AU", 67.78, axisOf("阋神星"), 1e-2)
        assertTrue("谷神星必须落在火星与木星之间", axisOf("谷神星") in axisOf("火星")..axisOf("木星"))
        assertTrue("冥王星必须比海王星远", axisOf("冥王星") > axisOf("海王星"))
    }

    @Test
    fun `矮行星是分类不是尺寸 且生成器不会产出它`() {
        val dwarfs = SolarSystem.SYSTEM.planets.filter { it.kind == PlanetKind.DWARF_PLANET }
        assertEquals(
            "5 颗矮行星必须是这五颗（谷神星 / 冥王星 / 妊神星 / 鸟神星 / 阋神星）",
            listOf("谷神星", "冥王星", "妊神星", "鸟神星", "阋神星"),
            dwarfs.map { it.name },
        )
        // 谷神星 0.074 R⊕ 按半径会被判成岩石行星；它之所以是矮行星，只因为这里显式写了
        dwarfs.forEach { dwarf ->
            assertEquals(
                "${dwarf.name} 的半径档判出来是 ${PlanetOccurrence.kindOfRadiusEarth(dwarf.radiusEarth)}，不是矮行星",
                PlanetKind.TERRESTRIAL,
                PlanetOccurrence.kindOfRadiusEarth(dwarf.radiusEarth),
            )
        }
        // 生成器：抽 200 个系统都不能出现矮行星（它不由半径决定）
        (0 until 200).forEach { index ->
            PlanetarySystemGenerator.generate("dwarf-S$index").planets.forEach { planet ->
                assertTrue(
                    "${planet.name} 是生成器产物，不该被标成矮行星",
                    planet.kind != PlanetKind.DWARF_PLANET,
                )
            }
        }
    }

    @Test
    fun `矮行星可着陆 走岩质地表链`() {
        // 矮行星是固体：必须落到 ROCKY，而不是气巨的云顶档
        SolarSystem.SYSTEM.planets
            .filter { it.kind == PlanetKind.DWARF_PLANET }
            .forEach { dwarf ->
                assertEquals(
                    "${dwarf.name} 必须是岩质表面（可着陆）",
                    PlanetSurfaceKind.ROCKY,
                    PlanetLanding.surfaceKindOf(dwarf),
                )
                // 无大气外壳：谷神星基本没有大气，冥王星约 1 Pa，画壳只会让球发毛
                assertTrue(
                    "${dwarf.name} 不该有大气外壳",
                    !PlanetLanding.bodyScaleOf(dwarf).hasAtmosphere,
                )
            }
    }

    @Test
    fun `气巨与冰巨分别映射到各自的表面类别`() {
        val gasNames = setOf("木星", "土星")
        val iceNames = setOf("天王星", "海王星")
        SolarSystem.SYSTEM.planets.forEach { planet ->
            val kind = PlanetLanding.surfaceKindOf(planet)
            when {
                gasNames.contains(planet.name) ->
                    assertEquals("${planet.name} 是气巨", PlanetSurfaceKind.GAS_GIANT, kind)
                iceNames.contains(planet.name) ->
                    assertEquals("${planet.name} 是冰巨", PlanetSurfaceKind.ICE_GIANT, kind)
            }
        }
    }

    @Test
    fun `派生量走 PlanetModel 而非手写`() {
        val earth = SolarSystem.planetNamed("地球") ?: error("必须有地球")
        // 1 AU 处 0.306 反照率的平衡温度 ≈ 255 K（公开口径）
        assertTrue("地球平衡温度应在 240–265 K，实际 ${earth.equilibriumTemperatureK}", earth.equilibriumTemperatureK in 240.0..265.0)
        assertEquals("地球表面重力应约 1 g", 1.0, earth.surfaceGravityG, 0.05)
        assertEquals("地球公转周期应约 1 年", 1.0, earth.orbitalPeriodYears, 0.02)
        assertEquals("地球赤道半径就是 1 R⊕", 1.0, earth.radiusEarth, 1e-9)
    }

    @Test
    fun `冥王星的平衡温度落在公开量级`() {
        // 39.5 AU、反照率 0.52 ⇒ 约 40 K。这条用例专门锁"矮行星也走同一套温度公式"：
        // 一旦有人给矮行星手写温度，这里会立刻偏离。
        val pluto = SolarSystem.planetNamed("冥王星") ?: error("必须有冥王星")
        assertTrue(
            "冥王星平衡温度应在 35–60 K，实际 ${pluto.equilibriumTemperatureK}",
            pluto.equilibriumTemperatureK in 35.0..60.0,
        )
    }

    @Test
    fun `主星是 G2V 太阳并显示为太阳`() {
        val system = SolarSystem.SYSTEM
        assertEquals("太阳", centerDesignationOf(system.id))
        assertEquals(StarClass.G, system.star)
        assertEquals("1 个太阳质量", 1.0, system.starMassSolar, 1e-9)
        assertEquals("1 个太阳半径", 1.0, system.starRadiusSolar, 1e-9)
        assertTrue("太阳有效温度 5772 K", system.starTemperatureK in 5700.0..5800.0)
    }

    @Test
    fun `按 id 取到的是同一份预设`() {
        // 星表检索引擎（ProceduralUniverse）必须把 Sol 指向这份手写系统，
        // 否则"按 id 生成的随机系统"会与开局位置（Earth 1 AU）对不上
        val system = ProceduralUniverse.planetarySystemOf(SolarSystem.ID, seed = 1)
        assertNotNull(system)
        assertEquals(SolarSystem.SYSTEM.planets.size, system.planets.size)
        assertEquals("地球", system.planets[SolarSystem.EARTH_INDEX].name)
    }

    @Test
    fun `行星名与星表 id 不会撞车`() {
        // 行星名同时是 WarpTarget.id；星表结构 id 以 cluster: 开头或以 -S<n> 结尾
        SolarSystem.SYSTEM.planets.forEach { planet ->
            assertTrue("行星名不该以 cluster: 开头（${planet.name}）", !planet.name.startsWith("cluster:"))
            assertTrue("行星名不该像行星系 id（${planet.name}）", !Regex("-S\\d+$").containsMatchIn(planet.name))
        }
    }

    @Test
    fun `每个天体在锁定目标表里的类型与它的分类一致`() {
        // HUD 直接写 `kind.label`：把谷神星显示成"行星"是玩家能当场核对出来的错误
        val cruise = SystemCruiseState(0.0, 70.0, -70.0)
        val starDirection = SolarSystemOpening.viewDirectionToStar
        val bodies = SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, cruise, starDirection)
        val targets = systemBodyTargetsOf(SolarSystem.SYSTEM, bodies, observerDistanceAu = 99.0)
        SolarSystem.SYSTEM.planets.forEachIndexed { index, planet ->
            val target = targets[index + 1]
            assertEquals("${planet.name} 的锁定目标名", planet.name, target.id)
            assertEquals(
                "${planet.name} 的锁定类型",
                if (planet.kind == PlanetKind.DWARF_PLANET) WarpTargetKind.DWARF_PLANET else WarpTargetKind.PLANET,
                target.kind,
            )
            assertTrue("${planet.name} 必须可锁定（星体类）", target.kind.isCelestialBody)
            assertTrue("${planet.name} 必须算小星体（HUD 行星行 / 轨道高亮要认它）", target.kind.isPlanetLike)
        }
    }
}
