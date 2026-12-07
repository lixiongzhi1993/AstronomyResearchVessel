package com.spacetraveler.universe

import com.spacetraveler.skin.EarthIdentity
import com.spacetraveler.universe.BodyDiscSkinRules
import com.spacetraveler.universe.DWARF_ICE_MAX_TEMPERATURE_K
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.adapter.BodyDiscSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T0 圆面「槽位路由」的自检：每一类天体是不是真的走到了它该用的图集槽。
 *
 * ## 为什么要单独锁这一层
 *
 * 槽位分错的可见症状只有两种：「圆面是一团灰」或「颜色不对」。而贴图没上传好、
 * 相位算成夜面、T0 被圆面接管 —— 三种缺陷给出的是**同一个症状**（KB C20 说明
 * 空间层截图还不能作为判据）。所以把 `Planet → BodyDiscSkin` 这条纯函数判据锁死：
 * 它错了就一定在这里红，不必再去猜画面。
 *
 * 判据全部用**真实的太阳系天体**（`SolarSystem.SYSTEM`），不构造虚构行星：
 * 这样"冥王星是冰质、谷神星是岩质"这类结论与玩家真正能看到的天体一一对应，
 * 换了星表也会跟着变。
 */
class BodyDiscSkinRulesTest {

    /** 按名字取真实太阳系行星（取不到说明星表被人改过，直接让用例红）。 */
    private fun planetNamed(name: String): Planet =
        SolarSystem.planetNamed(name) ?: error("太阳系里必须有 $name")

    @Test
    fun `地球走真实反照率槽`() {
        assertEquals(BodyDiscSkin.EARTH, BodyDiscSkinRules.of(planetNamed("地球")))
    }

    @Test
    fun `气巨走暖棕条带槽`() {
        assertEquals(BodyDiscSkin.GAS_GIANT, BodyDiscSkinRules.of(planetNamed("木星")))
        assertEquals(BodyDiscSkin.GAS_GIANT, BodyDiscSkinRules.of(planetNamed("土星")))
    }

    @Test
    fun `冰巨走青蓝条带槽`() {
        assertEquals(BodyDiscSkin.ICE_GIANT, BodyDiscSkinRules.of(planetNamed("天王星")))
        assertEquals(BodyDiscSkin.ICE_GIANT, BodyDiscSkinRules.of(planetNamed("海王星")))
    }

    @Test
    fun `干旱类地行星走荒漠槽`() {
        // 火星（ARID）与金星（CLOUDED）都不是温带海洋世界，不该借通用槽的类地蓝
        assertEquals(BodyDiscSkin.DESERT, BodyDiscSkinRules.of(planetNamed("火星")))
        assertEquals(BodyDiscSkin.DESERT, BodyDiscSkinRules.of(planetNamed("金星")))
    }

    @Test
    fun `温带类地行星走通用槽`() {
        // 目前没有第二颗"温带海洋"行星，用类地行星里非地球的那颗验证分支可达；
        // 若星表将来加了超级地球，这条用例仍按气候判，不需要改。
        val terrestrial =
            SolarSystem.SYSTEM.planets.filter {
                it.kind == PlanetKind.TERRESTRIAL && !EarthIdentity.isEarth(it.name)
            }
        assertTrue("星表里必须有非地球的类地行星", terrestrial.isNotEmpty())
        for (planet in terrestrial) {
            val skin = BodyDiscSkinRules.of(planet)
            assertTrue(
                "${planet.name} 的槽位只能是通用 / 荒漠（当前 ${skin.name}）",
                skin == BodyDiscSkin.GENERIC || skin == BodyDiscSkin.DESERT,
            )
        }
    }

    @Test
    fun `近处矮行星是岩质 远处矮行星是冰质`() {
        // 谷神星在 2.77 AU（≈164 K）→ 荒漠；柯伊伯带四颗（≈28–37 K）→ 冰质。
        // 这条同时是 `PlanetPreset.ICE` 的**可达路径**用例（B1 的验收项之一）。
        assertEquals(BodyDiscSkin.DESERT, BodyDiscSkinRules.of(planetNamed("谷神星")))
        for (name in listOf("冥王星", "妊神星", "鸟神星", "阋神星")) {
            val planet = planetNamed(name)
            assertTrue(
                "冰质判据要求 $name 远低于分界温度（实际 ${planet.equilibriumTemperatureK} K）",
                planet.equilibriumTemperatureK < DWARF_ICE_MAX_TEMPERATURE_K,
            )
            assertEquals(
                "$name 应走冰质槽（平衡温度 ${planet.equilibriumTemperatureK} K）",
                BodyDiscSkin.ICE,
                BodyDiscSkinRules.of(planet),
            )
        }
    }

    @Test
    fun `冰质与荒漠的分界两侧都留有余量`() {
        // 分界值本身也要被锁：把 120 K 改成 20 K 会让柯伊伯带的天体悄悄变回荒漠，
        // 而画面上只是"颜色不对"，不会报错。
        val ceres = planetNamed("谷神星")
        val pluto = planetNamed("冥王星")
        assertTrue(
            "谷神星（${ceres.equilibriumTemperatureK} K）必须高于分界",
            ceres.equilibriumTemperatureK > DWARF_ICE_MAX_TEMPERATURE_K,
        )
        assertTrue(
            "冥王星（${pluto.equilibriumTemperatureK} K）必须低于分界",
            pluto.equilibriumTemperatureK < DWARF_ICE_MAX_TEMPERATURE_K,
        )
        assertTrue(
            "分界两侧余量都该 ≥ 20 K，否则改恒星光度就会翻面",
            ceres.equilibriumTemperatureK - DWARF_ICE_MAX_TEMPERATURE_K >= 20.0 &&
                DWARF_ICE_MAX_TEMPERATURE_K - pluto.equilibriumTemperatureK >= 20.0,
        )
    }

    @Test
    fun `卫星一律走荒漠槽`() {
        // 月球是灰的，不该借地球的蓝色。卫星没有气候输入，判据里也不许读母行星。
        assertEquals(BodyDiscSkin.DESERT, BodyDiscSkinRules.ofMoon())
    }

    @Test
    fun `同一颗行星两次判定必须同槽`() {
        // 生产者有两条路径（巡航快照 / 等分布局），同一天体换槽就是"换一张脸"。
        for (planet in SolarSystem.SYSTEM.planets) {
            assertEquals(
                "${planet.name} 两次判定换了槽",
                BodyDiscSkinRules.of(planet),
                BodyDiscSkinRules.of(planet),
            )
        }
    }
}
