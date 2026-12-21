package com.spacetraveler.universe

import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.StellarModel
import com.spacetraveler.universe.SystemCenterKind
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行星系**中心天体类型**（恒星 / 中子星 / 黑洞）的单测。
 *
 * ## 守什么
 *
 * 1. **不扰动既有系统**：主序星中心的三个派生量必须与质量链完全一致 ——
 *    引入致密天体是"加一个类型"，不能让 94% 的系统参数漂移。
 * 2. **致密天体的量级是对的**：中子星 12 km / 10⁶ K、黑洞可见尺度 = 吸积盘内缘，
 *    这些数值决定了舷窗里的张角与行星的温度，写错了没人能从画面上发现。
 * 3. **稀有度是玩法值**：6% 不能变成"到处是黑洞"，也不能低到抽不到。
 */
class SystemCenterTest {

    /** 抽样多少个系统来统计致密天体比例。2000 个的期望值 120 个，统计足够稳。 */
    private val sampleCount = 2000

    private fun systemOf(centerKind: SystemCenterKind): PlanetarySystem =
        PlanetarySystemGenerator.generate("A1656-G3-S2").copy(centerKind = centerKind)

    /**
     * 找一个**真正生成出来**的、指定中心类型的系统。
     *
     * 不能用 `copy(centerKind = ...)`：行星的平衡温度是**生成时算好存下来**的，
     * 只改 `centerKind` 不会重算温度，测出来的是假的。
     *
     * @param kind 目标中心类型（致密天体各占 6%×40% / 6%×60%，扫 2000 个必然能撞上）
     */
    private fun generatedWith(kind: SystemCenterKind, limit: Int = 2000): PlanetarySystem =
        (0 until limit)
            .asSequence()
            .map { PlanetarySystemGenerator.generate("probe-$it") }
            .first { it.centerKind == kind }

    // ── 主序星：不能因为加了枚举就变样 ──

    @Test
    fun `主序星中心的派生量与母星质量链完全一致`() {
        val system = systemOf(SystemCenterKind.STAR)
        assertEquals(system.starMassSolar, system.centerMassSolar, 0.0)
        assertEquals(system.starRadiusSolar, system.centerRadiusSolar, 0.0)
        assertEquals(system.starTemperatureK, system.centerTemperatureK, 1e-9)
        assertEquals(system.starLuminositySolar, system.centerLuminositySolar, 1e-9)
        assertEquals(system.star.label, system.centerLabel)
    }

    @Test
    fun `温度反解与质量链同式`() {
        // SystemCenterKind.temperatureK 必须等价于 StellarModel.effectiveTemperatureK，
        // 否则"中心温度"与谱型标签会各说一套
        val mass = 1.7
        assertEquals(
            StellarModel.effectiveTemperatureK(StellarModel.luminositySolar(mass), StellarModel.radiusSolar(mass)),
            SystemCenterKind.STAR.temperatureK(mass),
            1e-9,
        )
    }

    // ── 中子星 ──

    @Test
    fun `中子星的半径是十二公里`() {
        val expectedSolar = SystemCenterKind.NEUTRON_STAR_RADIUS_KM / SystemCenterKind.KILOMETERS_PER_SUN_RADIUS
        assertEquals(expectedSolar, SystemCenterKind.NEUTRON_STAR.radiusSolar(1.4), 1e-18)
        // 换成 AU：约 8e-8 AU —— 在 0.1 AU 的落点上张角不到 0.001°，由显示下限兜住
        assertTrue(expectedSolar * PlanetModel.SUN_RADIUS_IN_AU < 1e-6)
    }

    @Test
    fun `中子星系统的中心温度与光度是年轻脉冲星的量级`() {
        val system = systemOf(SystemCenterKind.NEUTRON_STAR)
        assertEquals(SystemCenterKind.NEUTRON_STAR_TEMPERATURE_K, system.centerTemperatureK, 0.0)
        assertEquals(SystemCenterKind.NEUTRON_STAR_MASS_SOLAR, system.centerMassSolar, 0.0)
        // 10⁶ K + 12 km ≈ 0.27 L☉：与太阳同量级，所以宜居带仍在 0.5 AU 附近
        assertTrue("光度 ${system.centerLuminositySolar} L☉ 应在 0.1–1 之间", system.centerLuminositySolar in 0.1..1.0)
    }

    // ── 白矮星 ──

    @Test
    fun `白矮星的半径与温度是简并残骸的量级`() {
        val radiusSolar =
            SystemCenterKind.WHITE_DWARF_RADIUS_KM / SystemCenterKind.KILOMETERS_PER_SUN_RADIUS
        assertEquals(radiusSolar, SystemCenterKind.WHITE_DWARF.radiusSolar(0.6), 1e-18)
        assertEquals(SystemCenterKind.WHITE_DWARF_TEMPERATURE_K, SystemCenterKind.WHITE_DWARF.temperatureK(0.6), 0.0)
        assertEquals(SystemCenterKind.WHITE_DWARF_MASS_SOLAR, SystemCenterKind.massSolar(SystemCenterKind.WHITE_DWARF, 1.0), 0.0)
        // 半径约 0.01 R☉（与地球同量级），远小于任何主序星
        assertTrue("白矮星半径应 < 0.02 R☉（实际 $radiusSolar）", radiusSolar < 0.02)
    }

    @Test
    fun `白矮星是致密天体且光度远低于太阳`() {
        assertTrue(SystemCenterKind.WHITE_DWARF.isCompact)
        val luminosity = SystemCenterKind.WHITE_DWARF.luminositySolar(0.6)
        // 12 000 K + 0.01 R☉ ≈ 2×10⁻³ L☉：暗但可辨认，不是 0
        assertTrue("白矮星光度 $luminosity 应在 1e-4…1e-2 之间", luminosity in 1e-4..1e-2)
    }

    // ── 黑洞 ──

    @Test
    fun `黑洞的可见半径是吸积盘内缘`() {
        val massSolar = 10.0
        val expected =
            SystemCenterKind.BLACK_HOLE_DISK_INNER_RADII *
                SystemCenterKind.SCHWARZSCHILD_KM_PER_SOLAR_MASS * massSolar /
                SystemCenterKind.KILOMETERS_PER_SUN_RADIUS
        assertEquals(expected, SystemCenterKind.BLACK_HOLE.radiusSolar(massSolar), 1e-18)
        // 10 M☉ 的视界只有 29.5 km，吸积盘内缘 88.6 km —— 都比太阳小 4 个数量级
        assertTrue(expected < 1e-3)
    }

    @Test
    fun `黑洞的剩余质量不低于恒星级黑洞下限`() {
        assertEquals(SystemCenterKind.MIN_STELLAR_BLACK_HOLE_SOLAR, SystemCenterKind.massSolar(SystemCenterKind.BLACK_HOLE, 0.08), 0.0)
        // 40 M☉ 母星留下 12 M☉
        assertEquals(12.0, SystemCenterKind.massSolar(SystemCenterKind.BLACK_HOLE, 40.0), 1e-9)
    }

    @Test
    fun `黑洞系统的行星温度按吸积盘亮温算而不是零`() {
        val system = generatedWith(SystemCenterKind.BLACK_HOLE)
        assertTrue("黑洞系统里不该全是 0 K", system.planets.all { it.equilibriumTemperatureK > 0.0 })
        // 平衡温度必须能由中心天体的当前参数复算出来（生成时用的就是这一组）
        system.planets.forEach { planet ->
            assertEquals(
                "${planet.name} 的温度与中心天体参数不符",
                PlanetModel.equilibriumTemperatureK(
                    starTemperatureK = system.centerTemperatureK,
                    starRadiusSolar = system.centerRadiusSolar,
                    semiMajorAxisAu = planet.semiMajorAxisAu,
                    albedo = planet.albedo,
                ),
                planet.equilibriumTemperatureK,
                1e-9,
            )
        }
        // 最近的行星比最远的热
        val temps = system.planets.map { it.equilibriumTemperatureK }
        assertEquals(temps.sortedDescending(), temps)
    }

    @Test
    fun `致密天体系统的行星数不超过上限`() {
        var checked = 0
        (0 until sampleCount).forEach { index ->
            val system = PlanetarySystemGenerator.generate("compact-$index")
            if (!system.centerKind.isCompact) return@forEach
            checked++
            assertTrue(
                "${system.id} 有 ${system.planets.size} 颗行星，超过上限 ${SystemCenterKind.COMPACT_MAX_PLANETS}",
                system.planets.size <= SystemCenterKind.COMPACT_MAX_PLANETS,
            )
            // 截断之后仍要满足下限与非空
            assertTrue(system.planets.isNotEmpty())
        }
        assertTrue("抽样里应该出现致密天体系统（实际 $checked 个）", checked > 0)
    }

    // ── 稀有度与确定性 ──

    @Test
    fun `致密中心约占百分之六且两种都出现`() {
        val kinds = (0 until sampleCount).map { PlanetarySystemGenerator.generate("share-$it").centerKind }
        val compact = kinds.count { it.isCompact }
        val share = compact.toDouble() / sampleCount
        assertTrue(
            "致密中心占比 $share 偏离目标 ${SystemCenterKind.COMPACT_CENTER_SHARE}",
            abs(share - SystemCenterKind.COMPACT_CENTER_SHARE) < 0.02,
        )
        assertTrue("应该抽到中子星", kinds.any { it == SystemCenterKind.NEUTRON_STAR })
        assertTrue("应该抽到黑洞", kinds.any { it == SystemCenterKind.BLACK_HOLE })
    }

    @Test
    fun `同一个 id 的中心类型永远相同`() {
        (0 until 50).forEach { index ->
            val id = "stable-$index"
            assertEquals(
                PlanetarySystemGenerator.generate(id).centerKind,
                PlanetarySystemGenerator.generate(id).centerKind,
            )
        }
    }

    @Test
    fun `行星温度按中心天体缩放而不是母星`() {
        // 生成一个黑洞系统，再按"如果中心是主序星"重算温度，两者必须不同 ——
        // 这证明生成时读的是中心天体而不是母星的质量链
        val system = generatedWith(SystemCenterKind.BLACK_HOLE)
        val starTemperature = system.starTemperatureK
        val starRadius = system.starRadiusSolar
        val asIfStar =
            PlanetModel.equilibriumTemperatureK(
                starTemperatureK = starTemperature,
                starRadiusSolar = starRadius,
                semiMajorAxisAu = system.planets.first().semiMajorAxisAu,
                albedo = system.planets.first().albedo,
            )
        assertTrue(
            "黑洞系统的行星温度 ${system.planets.first().equilibriumTemperatureK} K 不该等于母星温度链算出的 $asIfStar K",
            abs(system.planets.first().equilibriumTemperatureK - asIfStar) > 1e-6,
        )
    }

    @Test
    fun `吸积盘亮温的等效光度在一个可玩的区间`() {
        // 1–40 M☉ 的恒星级黑洞：光度 10⁻²–10⁰ L☉，宜居带 0.1–1 AU
        listOf(1.0, 5.0, 10.0, 40.0).forEach { mass ->
            val luminosity = SystemCenterKind.BLACK_HOLE.luminositySolar(mass)
            val habitable = 1.0 * luminosity.pow(0.5)
            assertTrue("$mass M☉ 的光度 $luminosity 应在 1e-3…10 之间", luminosity in 1e-3..10.0)
            assertTrue("$mass M☉ 的宜居带 $habitable 应在 0.03…3 AU", habitable in 0.03..3.0)
        }
    }
}
