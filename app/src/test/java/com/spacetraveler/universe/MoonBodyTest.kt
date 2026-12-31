package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.readout.orbitRadiusTextOf
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.celestialBodySeedOf
import com.spacetraveler.universe.systemBodyTargetsOf
import com.spacetraveler.warp.SystemBodyTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 卫星（月球）作为**可锁定 + 可着陆**天体的契约锁。
 *
 * ## 这个文件守的四条不变式
 *
 * 1. **位置**：卫星中心 = 母行星中心 + 绕母行星的偏移，偏移量 = 轨道半径，且落在黄道面内。
 * 2. **锁定**：`systemBodyTargetsOf` 摊出 `WarpTargetKind.MOON`，方向与窗外那一帧逐位相同。
 * 3. **可着陆**：`PlanetLanding` 给出固体半径、无大气、种子来自路径哈希（ADR-0018 §2.1）。
 * 4. **不错位**：天体表顺序被打乱时仍按 `bodyId` 认领（两级天体不能靠位置对齐）。
 *
 * 为什么必须锁住第 4 条：卫星与行星是两级结构，靠位置对齐时**错一格**就会出现
 * "指着月亮锁到木星"这种玩家当场能看出来的错误，而单测里若只比数量，永远发现不了。
 */
class MoonBodyTest {

    private val system: PlanetarySystem = SolarSystem.SYSTEM

    private fun moon(): Moon = system.moons.first()

    private val moonEarthRadiusAu: Double = moon().radiusEarth / SystemSkyFromCruise.EARTH_RADII_PER_AU

    @Test
    fun `太阳系有一颗月球且母行星是地球`() {
        assertEquals(1, system.moons.count { it.parentName == "地球" })
        val m = moon()
        assertEquals("月球", m.name)
        assertEquals("地球", m.parentName)
        assertTrue("轨道半径应为 0.00257 AU 量级：实际 ${m.orbitRadiusAu}", m.orbitRadiusAu in 0.002f..0.003f)
        assertTrue("月球半径应为 0.2727 R⊕：实际 ${m.radiusEarth}", m.radiusEarth in 0.26..0.28)
        assertTrue("月球平衡温度应为 200–350 K：实际 ${m.equilibriumTemperatureK}", m.equilibriumTemperatureK in 200.0..350.0)
    }

    @Test
    fun `卫星中心等于母行星中心加轨道偏移且落在黄道面内`() {
        val moonEntries = SystemSkyFromCruise.moonsWithCentersLocalAu(system)
        assertEquals("每颗卫星都要有位置（母行星必须能找到）", system.moons.size, moonEntries.size)
        val (m, center) = moonEntries.first()
        assertEquals(m.name, "月球")
        val earthIndex = system.planets.indexOfFirst { it.name == m.parentName }
        val earth = SystemSkyFromCruise.planetCentersLocalAuDouble(system)[earthIndex]
        val dx = center.x - earth.x
        val dy = center.y - earth.y
        val dz = center.z - earth.z
        assertEquals("卫星与母行星同在一个黄道面上（y 相同）", 0.0, dy, 1e-12)
        assertEquals("偏移量必须等于轨道半径", m.orbitRadiusAu, kotlin.math.sqrt(dx * dx + dz * dz), 1e-12)
    }

    @Test
    fun `卫星位置是确定性的`() {
        val first = SystemSkyFromCruise.moonsWithCentersLocalAu(system).first().second
        val second = SystemSkyFromCruise.moonsWithCentersLocalAu(system).first().second
        assertEquals(first, second)
    }

    @Test
    fun `窗外天体层给卫星写 bodyId 且方向与目标表逐位相同`() {
        val cruise = SolarSystemOpening.cruise
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, starDirection)
        val targets = systemBodyTargetsOf(system, bodies, cruise.distanceToStarAu())

        val moonBody = bodies.firstOrNull { it.bodyId == "月球" }
        assertNotNull("窗外必须画出月球这一颗（bodyId 认领）", moonBody)
        val moonTarget = targets.firstOrNull { it.id == "月球" }
        assertNotNull("月球必须在可锁定目标表里", moonTarget)
        assertEquals(WarpTargetKind.MOON, moonTarget!!.kind)
        assertEquals("卫星", moonTarget.kind.label)
        assertTrue("卫星属于可锁定星体", moonTarget.kind.isCelestialBody)
        assertFalse("卫星不是行星（不能画本系轨道线）", moonTarget.kind.isPlanetLike)
        assertEquals(moonBody!!.direction, moonTarget.direction)
        assertEquals(moon().orbitRadiusAu, moonTarget.orbitalRadiusAu!!, 1e-12)
        assertTrue("距离字段必须为正（WarpTarget 的约束）", moonTarget.distanceLightYears > 0.0)
    }

    @Test
    fun `船头指着月球时能锁到月球`() {
        // 必须把船摆到地球附近：99 AU 外月地视方向在 Float 里并成同一条（差 0.0015°），
        // 那时"指着月亮"与"指着地球"在几何上确实不可分辨（见下一条测试的说明）。
        // 这里验的是玩家真会遇到的那一幕：飞到地月附近再锁月球。
        val earthCenter =
            SystemSkyFromCruise.planetCentersLocalAuDouble(system)[SolarSystem.EARTH_INDEX]
        val cruise =
            SystemCruiseState(
                xAu = earthCenter.x,
                yAu = earthCenter.y,
                zAu = earthCenter.z - 0.01,
            )
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, starDirection)
        val targets = systemBodyTargetsOf(system, bodies, cruise.distanceToStarAu())
        val moonBody = bodies.first { it.bodyId == "月球" }
        val aim = SystemBodyTargeting.acquire(moonBody.direction, targets)
        assertNotNull("船头正对月球必须锁得到月球", aim)
        assertEquals("月球", aim!!.target.name)
        assertEquals(WarpTargetKind.MOON, aim.target.kind)
        // 指着地球时仍然锁的是地球：月球的视方向与它分开 10° 以上，不会抢走
        val earthBody = bodies.first { it.bodyId == "地球" }
        val earthAim = SystemBodyTargeting.acquire(earthBody.direction, targets)
        assertNotNull(earthAim)
        assertEquals("地球", earthAim!!.target.name)
    }

    /**
     * 远距离时月地视方向在 Float 里并成一条：锁定落到母行星。
     *
     * 这不是缺陷，而是**信息量**的限制 —— 100 AU 外月地相隔 0.0015°，
     * 已经低于 `Vec3`（Float）能表达的角度分辨率，任何"按方向选"的算法都分不开。
     * 玩家此时仍能在导航页 / HUD 列表里选中月球（目标表里两项都在），
     * 所以"月球锁不到"这个说法在这种距离上不成立。
     */
    @Test
    fun `远距离时月地视方向不可分辨时锁定落在母行星`() {
        val cruise = com.spacetraveler.navigation.OuterSolarView.cruise
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, starDirection)
        val targets = systemBodyTargetsOf(system, bodies, cruise.distanceToStarAu())
        val earthBody = bodies.first { it.bodyId == "地球" }
        val moonBody = bodies.first { it.bodyId == "月球" }
        val gap = angularDistanceDegrees(earthBody.direction, moonBody.direction)
        assertTrue("远距下两者应当并成一条（<$gap°）", gap < 0.01f)
        val aim = SystemBodyTargeting.acquire(moonBody.direction, targets)
        assertNotNull(aim)
        assertEquals("并成一条时优先母行星（导航页仍可选中月球）", "地球", aim!!.target.name)
        assertEquals("月球依然在目标表里", 1, targets.count { it.id == "月球" })
    }

    @Test
    fun `天体表顺序被打乱时仍按 bodyId 认领目标`() {
        val cruise = SolarSystemOpening.cruise
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, starDirection)
        val shuffled = listOf(bodies.first()) + bodies.drop(1).reversed()
        val targets = systemBodyTargetsOf(system, shuffled, cruise.distanceToStarAu())
        val moonTarget = targets.first { it.id == "月球" }
        val moonBody = bodies.first { it.bodyId == "月球" }
        assertEquals("目标方向必须跟着 bodyId 走，而不是跟着位置", moonBody.direction, moonTarget.direction)
    }

    @Test
    fun `卫星走种子的可着陆链且无大气`() {
        val m = moon()
        val body = PlanetLanding.bodyScaleOf(system.id, m)
        assertEquals("种子必须来自路径哈希（ADR-0018 §2.1）", celestialBodySeedOf("${system.id}/moon/${m.name}"), body.seed)
        assertFalse("卫星一律无大气外壳", body.hasAtmosphere)
        assertEquals("半径应等于观测值的公里数", 1737.4, body.radiusKm, 1.0)
        assertEquals("重力应约 0.166 g", 0.166, body.gravityG, 0.01)

        val profile = PlanetLanding.profileOf(system.id, m)
        assertTrue("岩质档必须有位移地形", profile.displacementEnabled)
        assertTrue("最低带半径必须为正", profile.surfaceRadiusM > 0.0)
        assertEquals(moonEarthRadiusAu, PlanetLanding.surfaceRadiusAuOf(system.id, m), 1e-12)
    }

    @Test
    fun `卫星种子与行星种子不同源`() {
        val moonSeed = PlanetLanding.bodyScaleOf(system.id, moon()).seed
        val earthSeed = PlanetLanding.bodyScaleOf(system.planets.first { it.name == "地球" }).seed
        assertTrue("月球与地球不能共用同一份地形", moonSeed != earthSeed)
    }

    @Test
    fun `卫星轨道读数用千公里而不是零 AU`() {
        val text = orbitRadiusTextOf(moon().orbitRadiusAu, WarpTargetKind.MOON)
        assertTrue("卫星的轨道半径必须用千 km 读数：实际 $text", text.contains("千 km"))
        assertFalse("不能出现 0.00 AU 这种看起来像零的读数：实际 $text", text.contains("0.00 AU"))
        assertTrue("行星仍用 AU 读数", orbitRadiusTextOf(0.42).contains("AU"))
    }

    @Test
    fun `卫星不出现在本系行星行里`() {
        val cruise = SolarSystemOpening.cruise
        val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, SolarSystemOpening.STAR_STAGE_DIRECTION)
        val targets = systemBodyTargetsOf(system, bodies, cruise.distanceToStarAu())
        val rows =
            com.spacetraveler.navigation.hudPlanetRows(
                targets,
                lockedId = null,
            )
        assertTrue(
            "HUD 的「本系」行只列行星 / 矮行星：${rows.map { it.name }}",
            rows.none { it.name == "月球" },
        )
    }

    @Test
    fun `远景到站距离下月球仍在母行星旁边`() {
        val cruise = com.spacetraveler.navigation.OuterSolarView.cruise
        val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, starDirection)
        val earth = bodies.first { it.bodyId == "地球" }
        val moonBody = bodies.first { it.bodyId == "月球" }
        val gap = angularDistanceDegrees(earth.direction, moonBody.direction)
        assertTrue(
            "月球必须紧贴地球方向（到站距离下应远小于 1°）：实际 $gap°",
            gap < 1f,
        )
        assertTrue("月球方向必须是单位向量", moonBody.direction.lengthSquared() in 0.99f..1.01f)
    }

    /**
     * 地形振幅：卫星比行星低一档（设计口径 0.5–3 km），且**碰撞与着色器必须是同一个数**。
     *
     * 这条锁的是"画出来的山"与"撞停判定用的山"分家 —— 那种偏差不会崩，
     * 表现是"撞在画面之上"或"脚陷进山里"，玩家一眼看得出、代码里查不到。
     */
    @Test
    fun `卫星地形振幅取卫星档且不超过半径上界`() {
        val m = moon()
        val profile = PlanetLanding.profileOf(system.id, m)
        val body = PlanetLanding.bodyScaleOf(system.id, m).copy(radiusM = profile.surfaceRadiusM)
        val field = TerrainHeightField.forBody(body, TerrainHeightField.MOON_BASE_AMPLITUDE_M)
        assertEquals("卫星基准振幅必须是 3 km", 3_000.0, field.amplitudeM, 1e-9)
        assertTrue(
            "设计口径是 0.5–3 km：实际 ${field.amplitudeM}",
            field.amplitudeM in 500.0..3_000.0,
        )
        assertTrue(
            "振幅上界必须小于 0.004 R：实际 ${field.amplitudeM} vs ${body.radiusM * 0.004}",
            field.amplitudeM < body.radiusM * 0.004,
        )
        val planetField =
            TerrainHeightField.forBody(
                PlanetLanding.bodyScaleOf(system.planets.first { it.name == "地球" })
                    .copy(radiusM = PlanetLanding.profileOf(system.planets.first { it.name == "地球" }).surfaceRadiusM),
            )
        assertEquals(
            "行星仍用行星档 6 km",
            TerrainHeightField.BASE_AMPLITUDE_M,
            planetField.amplitudeM,
            1e-9,
        )
    }
}

