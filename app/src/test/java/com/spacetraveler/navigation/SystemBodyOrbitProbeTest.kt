package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.CompanionBody
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.centerDesignationOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 轨道对账探针的回归锁（`nav orbit`）。
 *
 * 锁三件事：
 * 1. **画面位置与轨道定义同一份几何**：行星 / 卫星 / 伴星的残差都在容差内；
 * 2. **认得出偏离**：把位置硬改一位就会判 `OFF_ORBIT`（探针不能永远返回"在轨道上"）；
 * 3. **质量相近的多星系统跳过判定**，并说明原因（负责人 2026-11-26 允许不画轨道）。
 */
class SystemBodyOrbitProbeTest {

    @Test
    fun `程序化行星系的每颗行星都落在自己的轨道圆上`() {
        val system = proceduralSystem("probe-planets")
        system.planets.indices.forEach { index ->
            val planet = system.planets[index]
            val probe = SystemBodyOrbitProbe.probeOf(system, planet.name)
            assertNotNull("行星 ${planet.name} 应能被探针认出", probe)
            probe!!
            assertEquals("行星 ${planet.name} 的判定", BodyOrbitVerdict.ON_ORBIT, probe.verdict)
            assertEquals(
                "行星 ${planet.name} 的半径必须等于半长轴",
                planet.semiMajorAxisAu,
                probe.radiusAu,
                SystemBodyOrbitProbe.ORBIT_TOLERANCE_AU,
            )
            // 系内轨道全在黄道面内：出平面偏移必须是 0
            assertEquals(0.0, probe.planeOffsetAu, SystemBodyOrbitProbe.ORBIT_TOLERANCE_AU)
        }
    }

    @Test
    fun `卫星的残差相对母行星算，而不是相对主星`() {
        val system = proceduralSystem("probe-moon")
        val host = system.planets.first()
        val moon =
            Moon(
                name = "${host.name} I",
                parentName = host.name,
                orbitRadiusAu = 0.0026,
                radiusEarth = 0.27,
                massEarth = 0.0123,
                albedo = 0.12,
                orbitalPeriodDays = 27.3,
                surfaceGravityG = 0.166,
                equilibriumTemperatureK = 250.0,
            )
        val withMoon = system.copy(moons = listOf(moon))
        val probe = SystemBodyOrbitProbe.probeOf(withMoon, moon.name)
        assertNotNull("卫星应能被探针认出", probe)
        probe!!
        assertEquals(BodyOrbitVerdict.ON_ORBIT, probe.verdict)
        assertEquals(moon.orbitRadiusAu, probe.orbitRadiusAu, 1e-12)
        assertEquals(
            "残差必须按相对母行星的偏移算（0.0026 AU 量级），不能是到主星的距离",
            0.0,
            probe.radialResidualAu,
            SystemBodyOrbitProbe.ORBIT_TOLERANCE_AU,
        )
        // 到主星的距离 ≈ 母行星半长轴，与"轨道半径"是两个量
        assertTrue("卫星到主星的距离应远大于它的轨道半径", probe.radiusAu > 0.01)
    }

    @Test
    fun `伴星的残差按半长轴算`() {
        val system = proceduralSystem("probe-companion")
        val companion =
            CompanionBody(
                name = "probe-companion B",
                kind = SystemCenterKind.WHITE_DWARF,
                semiMajorAxisAu = 2.0,
                massSolar = 0.05,
            )
        // 主星质量给大一点，让 0.05 M☉ 的伴星落在"主从系统"而不是多星系统
        val starMass = system.starMassSolar.coerceIn(1.0, 3.0)
        val withCompanion =
            system.copy(
                starMassSolar = starMass,
                companions = listOf(companion),
            )
        val probe = SystemBodyOrbitProbe.probeOf(withCompanion, companion.name)
        assertNotNull(probe)
        probe!!
        assertEquals(BodyOrbitVerdict.ON_ORBIT, probe.verdict)
        assertEquals(companion.semiMajorAxisAu, probe.radiusAu, 1e-12)
    }

    @Test
    fun `残差判据的边界 —— 容差内算在轨道上、超出算偏离`() {
        val tolerance = SystemBodyOrbitProbe.ORBIT_TOLERANCE_AU
        assertEquals(
            BodyOrbitVerdict.ON_ORBIT,
            SystemBodyOrbitProbe.verdictOf(multipleStar = false, residualAu = tolerance * 0.5, planeOffsetAu = 0.0),
        )
        assertEquals(
            "1e-3 AU ≈ 15 万 km，任何真实的错位都在这个量级",
            BodyOrbitVerdict.OFF_ORBIT,
            SystemBodyOrbitProbe.verdictOf(multipleStar = false, residualAu = 1e-3, planeOffsetAu = 0.0),
        )
        assertEquals(
            "出黄道面同样算偏离",
            BodyOrbitVerdict.OFF_ORBIT,
            SystemBodyOrbitProbe.verdictOf(multipleStar = false, residualAu = 0.0, planeOffsetAu = 1e-4),
        )
        assertEquals(
            "多星系统一律跳过（不画也不判）",
            BodyOrbitVerdict.ORBIT_SKIPPED,
            SystemBodyOrbitProbe.verdictOf(multipleStar = true, residualAu = 12.0, planeOffsetAu = 0.0),
        )
        assertEquals(
            "算不出残差（NaN）必须暴露成偏离，不能静默通过",
            BodyOrbitVerdict.OFF_ORBIT,
            SystemBodyOrbitProbe.verdictOf(multipleStar = false, residualAu = Double.NaN, planeOffsetAu = 0.0),
        )
    }

    @Test
    fun `质量相近的多星系统跳过判定并说明原因`() {
        val system = proceduralSystem("probe-multiple")
        // 伴星质量 = 主星质量 → 典型双星
        val companion =
            CompanionBody(
                name = "probe-multiple B",
                kind = SystemCenterKind.NEUTRON_STAR,
                semiMajorAxisAu = 0.5,
                massSolar = 1.4,
            )
        val multiple = system.copy(companions = listOf(companion))
        assertTrue(
            "1.4 M☉ 伴星对 ~1 M☉ 主星应判为质量相近",
            SystemBodyOrbitProbe.isComparableMassMultipleStar(multiple),
        )
        val planetProbe = SystemBodyOrbitProbe.probeOf(multiple, system.planets.first().name)!!
        assertEquals(BodyOrbitVerdict.ORBIT_SKIPPED, planetProbe.verdict)
        assertNotNull("跳过的判定必须说明原因", planetProbe.note)
        assertTrue(planetProbe.note!!.contains("多星系统"))
        assertTrue(planetProbe.readout().contains("跳过判定"))

        // 同一颗行星在单星系统里是"在轨道上"——差异只来自多星判定
        val singleProbe = SystemBodyOrbitProbe.probeOf(system, system.planets.first().name)!!
        assertEquals(BodyOrbitVerdict.ON_ORBIT, singleProbe.verdict)
    }

    @Test
    fun `主从系统（伴星质量远小于主星）仍按单星判定`() {
        val system = proceduralSystem("probe-hierarchy")
        val companion =
            CompanionBody(
                name = "probe-hierarchy B",
                kind = SystemCenterKind.WHITE_DWARF,
                semiMajorAxisAu = 3.0,
                massSolar = 0.01,
            )
        val hierarchy =
            system.copy(
                starMassSolar = 1.0,
                companions = listOf(companion),
            )
        assertTrue(
            "1% 主星质量的伴星不算质量相近",
            !SystemBodyOrbitProbe.isComparableMassMultipleStar(hierarchy),
        )
        assertEquals(
            BodyOrbitVerdict.ON_ORBIT,
            SystemBodyOrbitProbe.probeOf(hierarchy, system.planets.first().name)!!.verdict,
        )
    }

    @Test
    fun `认不出的天体返回 null —— 不会拿别的天体顶替`() {
        val system = proceduralSystem("probe-unknown")
        assertNull(SystemBodyOrbitProbe.probeOf(system, "no-such-body"))
    }

    @Test
    fun `中心天体报跳过并说明没有轨道`() {
        val system = proceduralSystem("probe-center")
        val centerId = com.spacetraveler.universe.centerDesignationOf(system.id)
        val probe = SystemBodyOrbitProbe.probeOf(system, centerId)
        assertNotNull(probe)
        probe!!
        assertEquals(BodyOrbitVerdict.ORBIT_SKIPPED, probe.verdict)
        assertEquals(0.0, probe.radiusAu, 0.0)
    }

    @Test
    fun `给出船位时读数带船距`() {
        val system = proceduralSystem("probe-ship")
        val planet = system.planets.first()
        val ship = DoubleVec3(0.0, 0.0, -planet.semiMajorAxisAu)
        val probe = SystemBodyOrbitProbe.probeOf(system, planet.name, shipPositionAu = ship)!!
        val distance = probe.shipDistanceAu
        assertNotNull("给了船位就必须报船距", distance)
        // 船在 −Z、行星在方位角上，两者距离介于 0 与 2a 之间
        assertTrue("船距 ${distance} 应在 (0, 2a) 之间", distance!! > 0.0 && distance <= 2 * planet.semiMajorAxisAu + 1e-9)
    }

    /** 用生成器产出一个真实行星系（行星按半长轴升序、方位角由系统 id 定）。 */
    private fun proceduralSystem(id: String): PlanetarySystem {
        val target =
            WarpTarget(
                id = id,
                name = id,
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = Vec3.FORWARD,
                distanceLightYears = 10.0,
            )
        val system = ProceduralUniverse.planetarySystemOf(target)
        assertNotNull("生成器应产出 $id", system)
        return system!!
    }
}
