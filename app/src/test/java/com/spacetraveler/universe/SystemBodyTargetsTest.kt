package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.centerKindToTargetKind
import com.spacetraveler.universe.systemBodyTargetsOf
import com.spacetraveler.warp.SystemBodyTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星体目标（恒星 / 行星）的构造与锁定单测。
 *
 * ## 为什么要守"锁定的方向 = 画出来的方向"
 *
 * 玩家锁的是**窗外那个光点**。所以目标方向**必须**取自这一帧真正交给
 * `showSkyBodies` 的那份 `bodies`。历史上有两种口径：`SystemSkyLayout`（显示约定，
 * 1.6°–34° 均分）与 `SystemSkyFromCruise`（按船位 + 半长轴的物理位置）。
 * 曾经目标表一律按前者重算，超巡时窗外却是后者，于是"地球就在窗外正中、
 * 候选是 8000 光年外的星系团"（BUG-0057）。本文件把这条不变式钉在单测里。
 */
class SystemBodyTargetsTest {

    private val forward = Vec3(0f, 0f, -1f)
    private val system: PlanetarySystem = PlanetarySystemGenerator.generate("A1656-G3-S3")

    private fun offAxis(degrees: Float): Vec3 =
        com.spacetraveler.math.FlightQuat
            .fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat())
            .rotate(forward)

    /**
     * 用**显示约定**摊开的天体算星体目标（到站第一眼、调试摆位用的那一套）。
     *
     * 锁定方向必须取"这一帧要画的那份 `bodies`"，所以测试也走同一条路：
     * 先摊开、再把同一份喂给 `systemBodyTargetsOf`。
     */
    private fun targetsOf(system: PlanetarySystem, starDirection: Vec3): List<WarpTarget> =
        systemBodyTargetsOf(
            system,
            SystemSkyLayout.bodiesOf(system, starDirection),
            SystemSkyLayout.observerDistanceAu(system),
        )

    @Test
    fun `中心天体在前且带系统命名`() {
        val targets = targetsOf(system, forward)
        val star = targets.first()
        assertTrue("第一项必须是中心天体（恒星 / 中子星 / 黑洞）", star.kind.isSystemCenter)
        assertEquals("中心天体的 id = 系统 id + A（键不能随显示名变）", "${system.id} A", star.id)
        assertEquals(
            "生成的系统里中心天体显示名必须标成虚拟",
            VirtualDesignation.centerNameOf(system, forward),
            star.name,
        )
        assertTrue("显示名必须是虚拟命名", VirtualDesignation.isVirtual(star.name))
        assertNull("中心天体的轨道半长轴无意义", star.orbitalRadiusAu)
        assertTrue("距离必须为正（WarpTarget 的约束）", star.distanceLightYears > 0.0)
    }

    @Test
    fun `中心天体的层级由生成结果的中心类型决定`() {
        // 直接构造三种中心，验证映射（生成器只保证 6% 是致密天体，不适合当唯一来源）
        assertEquals(WarpTargetKind.STAR, centerKindToTargetKind(SystemCenterKind.STAR))
        assertEquals(WarpTargetKind.NEUTRON_STAR, centerKindToTargetKind(SystemCenterKind.NEUTRON_STAR))
        assertEquals(WarpTargetKind.BLACK_HOLE, centerKindToTargetKind(SystemCenterKind.BLACK_HOLE))
        val blackHole = system.copy(centerKind = SystemCenterKind.BLACK_HOLE)
        val centerTarget = targetsOf(blackHole, forward).first()
        assertEquals(WarpTargetKind.BLACK_HOLE, centerTarget.kind)
        assertEquals("黑洞", centerTarget.kind.label)
    }

    @Test
    fun `行星数量与顺序与生成器一致`() {
        val targets = targetsOf(system, forward)
        assertEquals(system.planets.size + system.moons.size + 1, targets.size)
        val satellites = targets.drop(1 + system.planets.size)
        assertEquals(system.moons.map { it.name }, satellites.map { it.id })
        assertTrue(satellites.all { it.kind == WarpTargetKind.MOON })
        val planets = targets.drop(1).take(system.planets.size)
        assertEquals(system.planets.map { it.name }, planets.map { it.id })
        planets.forEachIndexed { index, target ->
            assertEquals(WarpTargetKind.PLANET, target.kind)
            assertEquals(system.planets[index].semiMajorAxisAu, target.orbitalRadiusAu!!, 1e-9)
        }
    }

    @Test
    fun `锁定方向与窗外天体层的方向一致`() {
        val skyBodies = SystemSkyLayout.bodiesOf(system, forward)
        val targets = targetsOf(system, forward)
        assertEquals(skyBodies.size, targets.size)
        targets.forEachIndexed { index, target ->
            assertEquals("第 $index 个天体的方向必须与画出来的一致", skyBodies[index].direction, target.direction)
            assertEquals(skyBodies[index].label, target.name)
        }
    }

    @Test
    fun `瞄准锥内的星体会被锁`() {
        val targets = targetsOf(system, forward)
        val aim = SystemBodyTargeting.acquire(forward, targets)
        assertNotNull(aim)
        assertTrue(aim!!.target.kind.isSystemCenter)
        assertEquals(0f, aim.angularDistanceDegrees, 1e-3f)
    }

    @Test
    fun `瞄准锥外的星体不会兜底`() {
        // 主星偏 20°：结构目标的兜底锥能兜到，星体必须锁不到
        val targets = targetsOf(system, offAxis(20f))
        assertNull(SystemBodyTargeting.acquire(forward, targets))
        // 但把船头转过去就锁得到
        assertNotNull(SystemBodyTargeting.acquire(offAxis(20f), targets))
    }

    @Test
    fun `非星体目标不会被星体检索器收下`() {
        val structure =
            WarpTarget(
                id = "S2",
                name = "恒星系",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = forward,
                distanceLightYears = 3.0,
            )
        assertNull(SystemBodyTargeting.acquire(forward, listOf(structure)))
    }

    @Test
    fun `零方向视为没有视线`() {
        val targets = targetsOf(system, forward)
        assertNull(SystemBodyTargeting.acquire(Vec3.ZERO, targets))
    }

    // ────────────────────── BUG-0057：锁定方向与窗外同源 ──────────────────────

    /**
     * **把船头摆到地球上时能锁到地球**（BUG-0057 的回归锁）。
     *
     * 回归现场：船在太阳系里、船头正对地球，窗外的地球就在正中，
     * 但候选是 8000 光年外的星系团 —— 因为星体目标按 `SystemSkyLayout` 的
     * **显示约定角距**（1.6°–34° 均分）摊开，而窗外画的是 `SystemSkyFromCruise` 的
     * **物理位置**，两者相差 10° 以上，8° 瞄准锥必然落空。
     * 开局船头现在朝太阳；这条测试自己把船头摆到地球方向，锁的是「瞄准锥与窗外同源」。
     *
     * 判据写成"锁定方向与窗外方向逐位相同"+"地球在锥内"两条：
     * 前者防结构漂移，后者是玩家真会遇到的那一幕。
     */
    @Test
    fun `太阳系开局船头对着地球时能锁到地球`() {
        val cruise = SolarSystemOpening.cruise
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val bodies = SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, cruise, starDirection)
        val targets =
            systemBodyTargetsOf(SolarSystem.SYSTEM, bodies, cruise.distanceToStarAu())
        val heading = SolarSystemOpening.earthStageDirection

        val aim = SystemBodyTargeting.acquire(heading, targets)
        assertNotNull("船头正对地球时必须锁得到地球（曾因显示约定角距而落空）", aim)
        assertEquals("地球", aim!!.target.name)
        assertEquals(WarpTargetKind.PLANET, aim.target.kind)
        assertTrue("地球必须落在 8° 瞄准锥内：实际 ${aim.angularDistanceDegrees}°", aim.angularDistanceDegrees <= 8f)

        // 结构不变式：锁定方向 = 窗外那一帧画出来的方向（逐位）
        bodies.forEachIndexed { index, body ->
            assertEquals("第 $index 个天体的锁定方向必须与窗外方向逐位相同", body.direction, targets[index].direction)
        }
    }

    /**
     * 显示约定与物理位置**不是同一套** —— 这条把 BUG-0057 的成因钉住。
     *
     * 若将来有人把 `systemBodyTargetsOf` 改回"自己按 `SystemSkyLayout` 重算"，
     * 上面的回归锁会失败；而这条说明"两者本来就该不同"，避免有人反向"修复"。
     */
    @Test
    fun `太阳系地球的物理方向与显示约定方向不同`() {
        val cruise = SolarSystemOpening.cruise
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val physical =
            SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, cruise, starDirection)
                .getOrNull(SolarSystem.EARTH_INDEX + 1)
        val display =
            SystemSkyLayout.bodiesOf(SolarSystem.SYSTEM, starDirection)
                .getOrNull(SolarSystem.EARTH_INDEX + 1)
        assertNotNull(physical)
        assertNotNull(display)
        val gap = angularDistanceDegrees(physical!!.direction, display!!.direction)
        assertTrue(
            "两者必须不同（否则这条回归就没有意义）：实际相差 ${gap}°",
            gap > 1f,
        )
    }
}

