package com.spacetraveler.universe

import com.spacetraveler.universe.AuthoredPlanetarySystemSource
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.celestialBodySeedOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "行星系来源注册表"与"天体种子派生"的单测。
 *
 * ## 锁的是什么
 *
 * | 断言 | 为什么值得锁 |
 * | --- | --- |
 * | 真实数据来源认领太阳系、且地球在 1.00 AU | 真实天体不能被生成器覆盖 |
 * | 程序化来源兜底任何 id | 注册表少一个兜底会让落点链直接抛异常 |
 * | 同一 id + 同一 seed 两次生成逐字段相同 | 地形 / 锁定 / HUD 全都建立在这个前提上 |
 * | 换 seed 结果不同 | 否则"平行宇宙种子"是个死参数（曾经踩过同类：参数接了但没人读） |
 * | 天体种子跨语言可复算 | 预研工程要用 Python 复算同一颗星球，`hashCode()` 不可照抄 |
 */
class CelestialSystemSourceTest {

    @Test
    fun `真实数据来源认领太阳系且地球在 1 AU`() {
        val system = PlanetarySystemSources.systemOf(SolarSystem.ID)
        assertEquals("authored", PlanetarySystemSources.sourceNameOf(SolarSystem.ID))
        val earth = system.planets[SolarSystem.EARTH_INDEX]
        assertEquals("地球", earth.name)
        assertEquals("地球半长轴必须是 1 AU（真实观测值）", 1.0, earth.semiMajorAxisAu, 1e-12)
        assertEquals("太阳系是 8 行星 + 5 矮行星", 13, system.planets.size)
        assertEquals("矮行星单独算", 5, system.planets.count { it.kind == PlanetKind.DWARF_PLANET })
    }

    @Test
    fun `真实天体不随平行宇宙种子变化`() {
        // 观测值不该随种子变；否则"按真实天文数据生成"这句话不成立
        val first = PlanetarySystemSources.systemOf(SolarSystem.ID, seed = 0L)
        val other = PlanetarySystemSources.systemOf(SolarSystem.ID, seed = 999L)
        assertEquals(
            first.planets.map { it.name to it.semiMajorAxisAu },
            other.planets.map { it.name to it.semiMajorAxisAu },
        )
    }

    @Test
    fun `程序化来源兜底任意 id`() {
        val system = PlanetarySystemSources.systemOf("A1656-G3-S2")
        assertEquals("procedural", PlanetarySystemSources.sourceNameOf("A1656-G3-S2"))
        assertTrue("生成器保底至少一颗行星", system.planets.isNotEmpty())
    }

    @Test
    fun `注册表永远能给出系统`() {
        // 兜底来源缺失时 `systemOf` 会抛异常；这条用例就是那个不变式
        assertNotNull(PlanetarySystemSources.systemOfOrNull("没有这个系统"))
        assertNotNull(PlanetarySystemSources.systemOfOrNull(""))
    }

    @Test
    fun `同一个 id 与种子两次生成逐字段相同`() {
        val a = PlanetarySystemSources.systemOf("A1656-G3-S4", seed = 7L)
        val b = PlanetarySystemSources.systemOf("A1656-G3-S4", seed = 7L)
        assertEquals(a.id, b.id)
        assertEquals(a.star, b.star)
        assertEquals(a.centerKind, b.centerKind)
        assertEquals(a.planets, b.planets)
    }

    @Test
    fun `换种子会换一个平行宇宙`() {
        val a = PlanetarySystemSources.systemOf("A1656-G3-S4", seed = 0L)
        val b = PlanetarySystemSources.systemOf("A1656-G3-S4", seed = 99L)
        assertNotEquals("换种子必须真的改生成结果", a.planets, b.planets)
    }

    @Test
    fun `天体种子只由路径决定且跨语言可复算`() {
        // FNV-1a 64 的已知值：空串 = offset basis，方便任何语言对照
        assertEquals(
            "空串的 FNV-1a 64 必须是 offset basis（其它语言照这个对表）",
            -0x340d631b7bdddcdbL,
            celestialBodySeedOf(""),
        )
        assertEquals(celestialBodySeedOf("Sol/planet/2"), celestialBodySeedOf("Sol/planet/2"))
        assertNotEquals(celestialBodySeedOf("Sol/planet/2"), celestialBodySeedOf("Sol/planet/3"))
        assertNotEquals("行星与它的卫星必须是不同的星球", celestialBodySeedOf("Sol/planet/2"), celestialBodySeedOf("Sol/moon/2/0"))
    }

    @Test
    fun `未认领的 id 返回空而不是抛异常`() {
        // 单个来源自己只回答"认不认领"，兜底由注册表负责
        assertNull(AuthoredPlanetarySystemSource.systemOfOrNull("A1656-G3-S2", seed = 0L))
        assertNotNull(AuthoredPlanetarySystemSource.systemOfOrNull(SolarSystem.ID, seed = 0L))
    }
}
