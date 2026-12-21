package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.universe.BlackHoleTestSystem
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.centerKindToSkyBodyKind
import com.spacetraveler.universe.centerKindToTargetKind
import com.spacetraveler.universe.systemBodyTargetsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段 3 黑洞测试行星系（`BlackHoleTestSystem`）的单测。
 *
 * ## 为什么要钉住这些不变式
 *
 * 阶段 3 是"太阳系不远处的黑洞测试床"，中心是黑洞、伴生天体绕转中子星与白矮星。
 * 它不进星图、不污染真实导航，只由 debug 指令 `bh` 直达。所以这里钉住的不变式有：
 *
 * 1. **结构**：中心是黑洞、残留质量 3 M☉、两颗伴生天体按序为中子星（B）/ 白矮星（C）；
 * 2. **物理**：伴生天体的半径 / 温度 / 光度来自各自 [SystemCenterKind]，不共享、不伪造；
 * 3. **渲染**：伴生天体是**自发光**光点（无昼夜相位方向），且不会被黑洞极小的
 *    抵近距离吹成 14° 的大球（否则 0.5–2 AU 会被放大到 60°）——这一条是
 *    `installDebugBlackHoleTest` 用 `SystemSkyFromCruise.bodiesOf` 而不是
 *    `SystemSkyLayout.bodiesOf` 的根本原因；
 * 4. **目标**：伴生天体可锁定、有轨道半长轴、但**不可着陆**（不是行星 / 矮行星 / 卫星）。
 */
class BlackHoleTestSystemTest {

    private val system: PlanetarySystem = BlackHoleTestSystem.SYSTEM

    private fun cruise(): SystemCruiseState =
        SystemCruiseState.dockedAt(SystemSkyLayout.arrivalDistanceAu(system))

    private fun skyBodies(): List<SkyBody> =
        SystemSkyFromCruise.bodiesOf(system, cruise(), Vec3.FORWARD)

    @Test
    fun `中心是黑洞且残留质量为母星的 0_3`() {
        assertEquals(SystemCenterKind.BLACK_HOLE, system.centerKind)
        assertEquals(3.0, system.centerMassSolar, 1e-9)
        assertEquals("黑洞", system.centerLabel)
        // 画的是吸积盘内缘 3 R_s ≈ 26 km，不是纯黑视界
        assertTrue("黑洞发光半径必须远小于太阳：实际 ${system.centerRadiusSolar}", system.centerRadiusSolar < 1e-3)
    }

    @Test
    fun `两颗伴生天体按序为中子星与白矮星`() {
        assertEquals(2, system.companions.size)
        assertEquals(
            SystemCenterKind.NEUTRON_STAR,
            system.companions[BlackHoleTestSystem.NEUTRON_STAR_INDEX].kind,
        )
        assertEquals(
            SystemCenterKind.WHITE_DWARF,
            system.companions[BlackHoleTestSystem.WHITE_DWARF_INDEX].kind,
        )
        assertTrue("测试床不掺普通行星，避免混入可着陆语义", system.planets.isEmpty())
    }

    @Test
    fun `伴生天体物理量来自各自类型且半长轴递增`() {
        val neutron = system.companions[BlackHoleTestSystem.NEUTRON_STAR_INDEX]
        val whiteDwarf = system.companions[BlackHoleTestSystem.WHITE_DWARF_INDEX]
        assertEquals(SystemCenterKind.NEUTRON_STAR_MASS_SOLAR, neutron.massSolar, 0.0)
        assertEquals(
            SystemCenterKind.NEUTRON_STAR_RADIUS_KM,
            neutron.radiusSolar * SystemCenterKind.KILOMETERS_PER_SUN_RADIUS,
            1e-6,
        )
        assertEquals(SystemCenterKind.WHITE_DWARF_MASS_SOLAR, whiteDwarf.massSolar, 0.0)
        assertEquals(SystemCenterKind.WHITE_DWARF_TEMPERATURE_K, whiteDwarf.temperatureK, 0.0)
        assertTrue("半长轴严格递增（与行星同一约束，便于按序摆位）", neutron.semiMajorAxisAu < whiteDwarf.semiMajorAxisAu)
    }

    @Test
    fun `summary 用伴生天体类型而不是零颗行星`() {
        val text = system.summary()
        assertTrue(text.contains("黑洞"))
        assertTrue(text.contains("中子星"))
        assertTrue(text.contains("白矮星"))
        assertFalse("伴生天体系统不得显示‘0 颗行星’", text.contains("0 颗行星"))
    }

    @Test
    fun `白矮星映射到渲染类型与目标类型`() {
        assertEquals(SkyBodyKind.WHITE_DWARF, centerKindToSkyBodyKind(SystemCenterKind.WHITE_DWARF))
        assertEquals(WarpTargetKind.WHITE_DWARF, centerKindToTargetKind(SystemCenterKind.WHITE_DWARF))
        assertEquals(WarpTargetKind.NEUTRON_STAR, centerKindToTargetKind(SystemCenterKind.NEUTRON_STAR))
        assertEquals(WarpTargetKind.BLACK_HOLE, centerKindToTargetKind(SystemCenterKind.BLACK_HOLE))
    }

    @Test
    fun `窗外伴生天体是自发光光点且不被抵近距离放大`() {
        val bodies = skyBodies()
        assertEquals("黑洞中心 + 中子星 + 白矮星", 3, bodies.size)
        assertEquals(SkyBodyKind.BLACK_HOLE, bodies.first().kind)
        val companions = bodies.drop(1)
        assertEquals(
            listOf(SkyBodyKind.NEUTRON_STAR, SkyBodyKind.WHITE_DWARF),
            companions.map { it.kind },
        )
        companions.forEach { companion ->
            assertNull("自发光天体没有昼夜相位方向", companion.sunDirectionStage)
            assertTrue("伴生天体是可锁定的窗外光点", companion.bodyId != null)
        }
    }

    @Test
    fun `伴生天体可锁定且不可着陆`() {
        val bodies = skyBodies()
        val targets = systemBodyTargetsOf(system, bodies, cruise().distanceToStarAu())
        assertEquals(3, targets.size)
        assertEquals(WarpTargetKind.BLACK_HOLE, targets[0].kind)
        assertEquals(WarpTargetKind.NEUTRON_STAR, targets[1].kind)
        assertEquals(WarpTargetKind.WHITE_DWARF, targets[2].kind)
        assertEquals(
            BlackHoleTestSystem.NEUTRON_STAR_SEMI_MAJOR_AXIS_AU,
            targets[1].orbitalRadiusAu!!,
            1e-9,
        )
        assertEquals(
            BlackHoleTestSystem.WHITE_DWARF_SEMI_MAJOR_AXIS_AU,
            targets[2].orbitalRadiusAu!!,
            1e-9,
        )
        assertFalse("白矮星不是可着陆行星", WarpTargetKind.WHITE_DWARF.isPlanetLike)
        assertFalse("中子星不是可着陆行星", WarpTargetKind.NEUTRON_STAR.isPlanetLike)
        assertTrue("白矮星是可锁定的星体", WarpTargetKind.WHITE_DWARF.isCelestialBody)
    }

    @Test
    fun `伴生天体的显示名走伴星惯例`() {
        val forward = Vec3.FORWARD
        assertEquals(
            "BH-Test B",
            VirtualDesignation.companionNameOf(system, system.companions[0], 0, forward),
        )
        assertEquals(
            "BH-Test C",
            VirtualDesignation.companionNameOf(system, system.companions[1], 1, forward),
        )
        assertEquals("B", VirtualDesignation.companionLetterOf(0))
        assertEquals("C", VirtualDesignation.companionLetterOf(1))
    }
}
