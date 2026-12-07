package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetOccurrence
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.StarClass
import com.spacetraveler.universe.StellarModel
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行星系生成器的单测。
 *
 * 这一层是**确定性生成**的地基：同一 id 必须永远给出同一个系统（存档、落点、回访
 * 三处都依赖它）。所以断言的重点不是"行星好不好看"，而是
 * **可复算**、**物理自洽**、**参数在合理区间**。
 *
 * 恒星与行星各自的纯函数另有 `StellarModelTest` / `PlanetModelTest` /
 * `PlanetOccurrenceTest`；这里只测"把它们串起来的那个顺序对不对"。
 */
class PlanetarySystemTest {

    /** 抽样多少次算"覆盖" —— 200 个系统足够让统计类断言稳定，又不至于跑太久。 */
    private val sampleCount = 200

    @Test
    fun `同一个 id 与种子给出完全一样的系统`() {
        val a = PlanetarySystemGenerator.generate("A1656-G3-S2")
        val b = PlanetarySystemGenerator.generate("A1656-G3-S2")
        assertEquals(a, b)
    }

    @Test
    fun `不同 id 给出不同系统`() {
        val a = PlanetarySystemGenerator.generate("A1656-G3-S2")
        val b = PlanetarySystemGenerator.generate("A1656-G3-S3")
        // 行星数量、恒星类型、轨道三者不可能全同；全同说明种子没打散
        assertNotEquals("相邻 id 应该生成不同系统", a, b)
    }

    @Test
    fun `换一个平行宇宙种子会改掉系统`() {
        val seed0 = PlanetarySystemGenerator.generate("A1656-G3-S2", seed = 0L)
        val seed1 = PlanetarySystemGenerator.generate("A1656-G3-S2", seed = 1L)
        assertNotEquals(seed0, seed1)
    }

    // ── 恒星：标签必须与质量链算出的温度一致 ──

    @Test
    fun `恒星的三个派生量与质量链一致`() {
        val system = PlanetarySystemGenerator.generate("A1656-G3-S2")
        assertEquals(system.starMassSolar.pow(0.8), system.starRadiusSolar, 1e-9)
        assertEquals(
            StellarModel.spectralClassOfTemperatureK(system.starTemperatureK),
            system.star,
        )
        assertEquals(
            StellarModel.luminositySolar(system.starMassSolar),
            system.starLuminositySolar,
            1e-9,
        )
    }

    @Test
    fun `恒星的温度与质量是同向的`() {
        // 枚举里的典型值是显示用的，仍必须单调（防止有人为了排序把 M 放到最前）
        StarClass.entries.zipWithNext().forEach { (hot, cool) ->
            assertTrue("${hot.name} 的温度应高于 ${cool.name}", hot.temperatureK > cool.temperatureK)
            assertTrue("${hot.name} 的质量应大于 ${cool.name}", hot.massSolar > cool.massSolar)
            assertTrue("${hot.name} 的半径应大于 ${cool.name}", hot.radiusSolar > cool.radiusSolar)
        }
    }

    // ── 行星数量与轨道 ──

    @Test
    fun `行星数量在 1 到 8 之间`() {
        (0 until sampleCount).forEach { index ->
            val system = PlanetarySystemGenerator.generate("probe-S$index")
            assertTrue(
                "第 $index 个系统的行星数 ${system.planets.size} 越界",
                system.planets.size in PlanetarySystemGenerator.MIN_PLANETS..PlanetarySystemGenerator.MAX_PLANETS,
            )
        }
    }

    @Test
    fun `轨道半长轴严格递增且间隔足够`() {
        // 周期比 ≥ 1.25，经开普勒（a ∝ P^(2/3)）后轨道比 ≥ 1.25^(2/3) ≈ 1.160
        val minimumRatio = PlanetOccurrence.MIN_PERIOD_RATIO.pow(2.0 / 3.0)
        (0 until sampleCount).forEach { index ->
            val system = PlanetarySystemGenerator.generate("orbit-S$index")
            system.planets.zipWithNext().forEach { (inner, outer) ->
                assertTrue(
                    "第 $index 个系统的轨道没有递增：${inner.semiMajorAxisAu} -> ${outer.semiMajorAxisAu}",
                    outer.semiMajorAxisAu >= inner.semiMajorAxisAu * minimumRatio,
                )
            }
        }
    }

    @Test
    fun `公转周期与半长轴互相自洽`() {
        // 生成流程是"抽周期 → 算半长轴"，这个测试按反方向复算一遍：
        // 两个方向必须一致，否则将来手写的系统会和生成的系统对不上。
        val system = PlanetarySystemGenerator.generate("A1656-G3-S2")
        system.planets.forEach { planet ->
            val expected = sqrt(planet.semiMajorAxisAu.pow(3) / system.starMassSolar)
            assertEquals("${planet.name} 的周期不符", expected, planet.orbitalPeriodYears, 1e-9)
            val back =
                PlanetarySystemGenerator.semiMajorAxisAu(
                    planet.orbitalPeriodYears * 365.25,
                    system.starMassSolar,
                )
            assertEquals("${planet.name} 的半长轴反算不符", planet.semiMajorAxisAu, back, 1e-9)
        }
    }

    @Test
    fun `周期都在抽样区间内`() {
        (0 until sampleCount).forEach { index ->
            PlanetarySystemGenerator.generate("period-S$index").planets.forEach { planet ->
                assertTrue(
                    "${planet.name} 的周期 ${planet.orbitalPeriodYears} 年越界",
                    planet.orbitalPeriodYears >= PlanetOccurrence.MIN_PERIOD_DAYS / 365.25 &&
                        planet.orbitalPeriodYears <= PlanetOccurrence.MAX_PERIOD_DAYS / 365.25,
                )
            }
        }
    }

    // ── 行星的派生量 ──

    @Test
    fun `每颗行星的质量与重力都是正的`() {
        (0 until sampleCount).forEach { index ->
            PlanetarySystemGenerator.generate("mass-S$index").planets.forEach { planet ->
                assertTrue("${planet.name} 的质量 ${planet.massEarth} 应为正", planet.massEarth > 0.0)
                assertTrue("${planet.name} 的重力 ${planet.surfaceGravityG} 应为正", planet.surfaceGravityG > 0.0)
                assertEquals(
                    "${planet.name} 的重力不等于 M/R²",
                    planet.massEarth / (planet.radiusEarth * planet.radiusEarth),
                    planet.surfaceGravityG,
                    1e-9,
                )
            }
        }
    }

    @Test
    fun `每颗行星的平衡温度都是正的`() {
        (0 until sampleCount).forEach { index ->
            PlanetarySystemGenerator.generate("temp-S$index").planets.forEach { planet ->
                assertTrue("${planet.name} 的温度 ${planet.equilibriumTemperatureK} 应为正", planet.equilibriumTemperatureK > 0.0)
            }
        }
    }

    @Test
    fun `同一天体的半径在类型区间内`() {
        (0 until sampleCount).forEach { index ->
            PlanetarySystemGenerator.generate("radius-S$index").planets.forEach { planet ->
                val (min, max) =
                    when (planet.kind) {
                        PlanetKind.TERRESTRIAL -> PlanetOccurrence.ROCKY_MIN_RADIUS_EARTH to 1.5
                        PlanetKind.SUPER_EARTH -> 1.5 to 2.5
                        PlanetKind.ICE_GIANT -> 2.5 to 6.0
                        PlanetKind.GAS_GIANT -> 6.0 to PlanetOccurrence.GIANT_MAX_RADIUS_EARTH
                        // 生成器不产矮行星（见 `kindOfRadiusEarth` 的注释）；
                        // 真出现了说明有人绕过了半径分类，这条用例当场失败
                        PlanetKind.DWARF_PLANET ->
                            throw AssertionError("${planet.name} 是生成器产物，不该被标成矮行星")
                    }
                assertTrue(
                    "${planet.name} 的半径 ${planet.radiusEarth} 不在 $min..$max",
                    planet.radiusEarth >= min - 1e-9 && planet.radiusEarth <= max + 1e-9,
                )
            }
        }
    }

    @Test
    fun `气巨不会落在反查退化区`() {
        // 半径 ≥ 11.1 R⊕ 必须走独立质量抽样，否则质量为 0、重力为 0
        (0 until sampleCount).forEach { index ->
            PlanetarySystemGenerator.generate("giant-S$index").planets
                .filter { it.radiusEarth >= PlanetModel.DEGENERATE_RADIUS_MIN_EARTH }
                .forEach { planet ->
                    assertTrue("${planet.name} 落在退化区却没有质量", planet.massEarth > 0.0)
                }
        }
    }

    // ── 雪线与宜居带 ──

    @Test
    fun `雪线与宜居带跟着中心天体的光度缩放`() {
        val system = PlanetarySystemGenerator.generate("A1656-G3-S2")
        // 用 centerLuminositySolar 而不是 starLuminositySolar：致密天体中心时两者不同
        // （前者是吸积盘/表面光度，后者是母星的质量–光度关系）
        assertEquals(2.7 * sqrt(system.centerLuminositySolar), system.snowLineAu, 1e-9)
        assertEquals(0.95 * sqrt(system.centerLuminositySolar), system.habitableZoneAu.start, 1e-9)
        assertEquals(1.37 * sqrt(system.centerLuminositySolar), system.habitableZoneAu.endInclusive, 1e-9)
        assertTrue("宜居带必须整体在雪线之内", system.habitableZoneAu.endInclusive < system.snowLineAu)
    }

    // ── 命名与摘要 ──

    @Test
    fun `行星名字带系统 id 与序号`() {
        val system = PlanetarySystemGenerator.generate("A1656-G3-S2")
        system.planets.forEachIndexed { index, planet ->
            assertEquals("A1656-G3-S2 ${'b' + index}", planet.name)
        }
    }

    @Test
    fun `系统摘要是一行短文本`() {
        val summary = PlanetarySystemGenerator.generate("A1656-G3-S2").summary()
        assertTrue("摘要太长会撑开 HUD：$summary", summary.length <= 20)
        assertTrue(summary.contains("颗行星"))
    }

    // ── 开普勒公式的边界 ──

    @Test
    fun `零质量或零轨道的开普勒公式返回零`() {
        assertEquals(0.0, PlanetarySystemGenerator.orbitalPeriodYears(0.0, 1f), 0.0)
        assertEquals(0.0, PlanetarySystemGenerator.orbitalPeriodYears(1.0, 0f), 0.0)
        assertTrue(PlanetarySystemGenerator.orbitalPeriodYears(1.0, 1f) in 0.99..1.01)
        assertEquals(0.0, PlanetarySystemGenerator.semiMajorAxisAu(0.0, 1.0), 0.0)
        assertEquals(0.0, PlanetarySystemGenerator.semiMajorAxisAu(365.25, 0.0), 0.0)
        assertEquals(1.0, PlanetarySystemGenerator.semiMajorAxisAu(365.25, 1.0), 1e-9)
    }

    // ── 目标 → 行星系 → 天体列表（M4 的数据链）──

    @Test
    fun `天体列表里中心天体在第一项且没有轨道`() {
        val system = PlanetarySystemGenerator.generate("cluster:Abell 1656-G1-S1")
        val direction = Vec3(0.32f, 0.11f, -0.94f)
        val bodies = ProceduralUniverse.bodiesOf(system, direction)
        assertEquals("中心天体 + 全部行星", system.planets.size + 1, bodies.size)
        val star = bodies.first()
        assertNull("中心天体不该有轨道半径", star.semiMajorAxisAu)
        assertEquals(system.centerLabel, star.kindLabel)
        assertEquals(system.centerMassSolar * PlanetModel.SUN_MASS_IN_EARTH_MASSES, star.massEarth, 1e-6)
        assertEquals(system.centerTemperatureK, star.equilibriumTemperatureK, 1e-9)
        // 行星段与 system.planets 一一对应（名字与轨道都要对上）。
        // 名字是**显示名**：生成系统走虚拟命名（`(虚拟)未知行星-…`），
        // 行星的 id（`Planet.name`）不变，所以按 `planetNameOf` 比。
        bodies.drop(1).forEachIndexed { index, body ->
            assertEquals(
                VirtualDesignation.planetNameOf(system, system.planets[index], index, direction),
                body.name,
            )
            assertEquals(system.planets[index].semiMajorAxisAu, body.semiMajorAxisAu!!, 1e-9)
        }
    }

    @Test
    fun `只有恒星系目标能取到行星系`() {
        val systemTarget = warpTarget("cluster:Abell 1656-G1-S1", WarpTargetKind.PLANETARY_SYSTEM)
        val galaxyTarget = warpTarget("cluster:Abell 1656-G1", WarpTargetKind.GALAXY)
        val clusterTarget = warpTarget("cluster:Abell 1656", WarpTargetKind.GALAXY_CLUSTER)
        assertTrue("恒星系应该有行星系", ProceduralUniverse.planetarySystemOf(systemTarget) != null)
        assertNull("星系不该有行星系", ProceduralUniverse.planetarySystemOf(galaxyTarget))
        assertNull("星系团不该有行星系", ProceduralUniverse.planetarySystemOf(clusterTarget))
    }

    @Test
    fun `目标版本与 id 版本给出同一个系统`() {
        val target = warpTarget("cluster:Abell 1656-G1-S1", WarpTargetKind.PLANETARY_SYSTEM)
        assertEquals(
            ProceduralUniverse.planetarySystemOf("cluster:Abell 1656-G1-S1"),
            ProceduralUniverse.planetarySystemOf(target),
        )
    }

    // ── 哈希 ──

    @Test
    fun `哈希对相邻字符串差异明显`() {
        // FNV-1a 的关键性质：差一个字符也要彻底打散，否则 "S1"/"S2" 会生成几乎一样的系统
        assertNotEquals(fnv1a64("A1656-G3-S1"), fnv1a64("A1656-G3-S2"))
        assertTrue("哈希不能是 0（会退化成无种子）", abs(fnv1a64("S1")) > 0)
    }

    /**
     * 造一个跃迁目标（只关心 kind，方向与距离不影响行星系生成）。
     *
     * @param id 目标 id
     * @param kind 层级
     */
    private fun warpTarget(id: String, kind: WarpTargetKind): WarpTarget =
        WarpTarget(
            id = id,
            name = id,
            kind = kind,
            direction = Vec3.UP,
            distanceLightYears = 1e6,
        )
}
