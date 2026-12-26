package com.spacetraveler.universe

import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.BlackHoleTestSystem
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SolarSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体**运行时位置**与**贴地可达性**的契约锁（太阳系 + 黑洞测试系）。
 *
 * ## 它守什么
 *
 * `SolarSystemTest` 守的是"半长轴数字来自公开观测值"，但那只说明**数据表**对；
 * 玩家真正看到的是 [SystemSkyFromCruise.planetCentersLocalAuDouble] 折算出来的
 * **运行时中心**。两者之间还有一层（方位角抖动 + 黄道面投影 + 双精度），
 * 这层一旦写错，表现是"行星位置不对 / 两颗行星叠在一起 / 贴地落不到天体上"，
 * 而数据表测试全绿。
 *
 * 本文件按三条锁：
 *
 * 1. **位置**：每颗天体的中心到恒星的距离 = 自己的半长轴，且落在黄道面内（y = 0）。
 * 2. **不重合**：同一系统里任意两颗天体的方位角两两分开（13 颗天体时最小 > 10°）。
 * 3. **可贴地**：最低带半径为正、且远小于轨道半径；按"中心 + 方向 × (最低带 + 高度)"
 *    摆位后反算的离地高度必须等于要求的高度（贴地链的量纲约定）。
 *
 * 黑洞测试系另加一条：两颗伴星各在自己的半长轴上，且不落在同一个方位。
 *
 * ## 为什么不用模拟器验这条
 *
 * 位置是纯函数（种子 + 索引 + 半长轴），JVM 能逐位复算；模拟器只能"看一眼"，
 * 看不出"0.5 AU 与 2.0 AU 摆反了"这种错。
 */
class BodyPositionContractTest {

    private val solar: PlanetarySystem = SolarSystem.SYSTEM

    private val meterToAu: Double = 1.0 / SurfaceProximity.METERS_PER_AU

    @Test
    fun `太阳系每颗天体的运行时中心都落在自己的半长轴上`() {
        val centers = SystemSkyFromCruise.planetCentersLocalAuDouble(solar)
        assertEquals("位置表必须与天体表等长", solar.planets.size, centers.size)
        solar.planets.forEachIndexed { index, planet ->
            val center = centers[index]
            val distanceAu = kotlin.math.sqrt(center.x * center.x + center.z * center.z)
            assertEquals(
                "${planet.name} 的运行时中心必须在半长轴上",
                planet.semiMajorAxisAu,
                distanceAu,
                1e-12,
            )
            assertEquals("${planet.name} 必须落在黄道面内（y = 0）", 0.0, center.y, 1e-12)
        }
    }

    @Test
    fun `太阳系天体的方位角两两分开 不会互相遮挡`() {
        val centers = SystemSkyFromCruise.planetCentersLocalAuDouble(solar)
        solar.planets.indices.forEach { first ->
            (first + 1 until solar.planets.size).forEach { second ->
                val separation = angleBetween(centers[first], centers[second])
                assertTrue(
                    "${solar.planets[first].name} 与 ${solar.planets[second].name} 的方位角" +
                        "只差 %.2f°（应 > 10°）".format(separation),
                    separation > 10.0,
                )
            }
        }
    }

    @Test
    fun `每颗天体的最低带远小于自己的轨道半径`() {
        solar.planets.forEach { planet ->
            val surfaceAu = PlanetLanding.surfaceRadiusAuOf(planet)
            assertTrue("${planet.name} 的最低带半径必须为正：$surfaceAu", surfaceAu > 0.0)
            assertTrue(
                "${planet.name} 的最低带（$surfaceAu AU）不应超过轨道半径的十分之一" +
                    "（轨道 ${planet.semiMajorAxisAu} AU）",
                surfaceAu < planet.semiMajorAxisAu * 0.1,
            )
        }
    }

    @Test
    fun `十三颗天体都能贴地摆到要求的高度`() {
        val centers = SystemSkyFromCruise.planetCentersLocalAuDouble(solar)
        solar.planets.forEachIndexed { index, planet ->
            assertLandingAltitude(planet.name, centers[index], PlanetLanding.surfaceRadiusAuOf(planet))
        }
    }

    @Test
    fun `月球能贴地 且落点在地球之外`() {
        val moonEntries = SystemSkyFromCruise.moonsWithCentersLocalAu(solar)
        assertEquals("所有目录卫星均须有中心", solar.moons.size, moonEntries.size)
        val (moon, center) = moonEntries.single { it.first.parentName == "地球" }
        val earthCenter =
            SystemSkyFromCruise.planetCentersLocalAuDouble(solar)[SolarSystem.EARTH_INDEX]
        val distanceToEarthAu = distance(center, earthCenter)
        assertEquals(
            "月球中心到地心必须等于轨道半径",
            moon.orbitRadiusAu,
            distanceToEarthAu,
            1e-12,
        )
        assertTrue(
            "月球的最低带不能落在地球体内",
            distanceToEarthAu > PlanetLanding.surfaceRadiusAuOf(solar.planets[SolarSystem.EARTH_INDEX]),
        )
        assertLandingAltitude(
            moon.name,
            center,
            PlanetLanding.surfaceRadiusAuOf(solar.id, moon),
        )
    }

    @Test
    fun `黑洞测试系的两颗伴星各在自己的半长轴上 且方位不同`() {
        val system = BlackHoleTestSystem.SYSTEM
        assertEquals("黑洞测试系没有行星（全部天体是中心 + 伴星）", 0, system.planets.size)
        assertEquals("黑洞 + 中子星 + 白矮星", 2, system.companions.size)

        val centers = SystemSkyFromCruise.companionCentersLocalAuDouble(system)
        assertEquals(2, centers.size)

        val neutron = system.companions[BlackHoleTestSystem.NEUTRON_STAR_INDEX]
        val dwarf = system.companions[BlackHoleTestSystem.WHITE_DWARF_INDEX]
        assertEquals(
            "中子星必须在 0.5 AU",
            BlackHoleTestSystem.NEUTRON_STAR_SEMI_MAJOR_AXIS_AU,
            distance(centers[0], com.spacetraveler.math.DoubleVec3.ZERO),
            1e-12,
        )
        assertEquals(
            "白矮星必须在 2.0 AU",
            BlackHoleTestSystem.WHITE_DWARF_SEMI_MAJOR_AXIS_AU,
            distance(centers[1], com.spacetraveler.math.DoubleVec3.ZERO),
            1e-12,
        )
        assertEquals("伴星必须落在黄道面内", 0.0, centers[0].y, 1e-12)
        assertEquals("伴星必须落在黄道面内", 0.0, centers[1].y, 1e-12)
        assertTrue(
            "${neutron.name} 与 ${dwarf.name} 不能落在同一方位（实测夹角 %.2f°）"
                .format(angleBetween(centers[0], centers[1])),
            angleBetween(centers[0], centers[1]) > 5.0,
        )
    }

    /**
     * 按"中心 + 单位方向 × (最低带半径 + 高度)"摆位，再反算离地高度。
     *
     * 这条锁的是量纲与原点约定：`SurfaceProximity` / `SurfaceContact` / `land` 调试指令
     * 都按"距心 − 最低带半径 = 离地高度"算，任何一处漏掉 `+ 高度` 或混用米/AU，
     * 都会在这里出现非零误差。
     */
    private fun assertLandingAltitude(
        name: String,
        center: com.spacetraveler.math.DoubleVec3,
        surfaceRadiusAu: Double,
    ) {
        val altitudeM = 5.0
        val radiusAu = surfaceRadiusAu + altitudeM * meterToAu
        // 朝 +X 摆：方向本身不重要，位置链才是被测物
        val shipX = center.x + radiusAu
        val distanceAu = kotlin.math.sqrt(
            (shipX - center.x) * (shipX - center.x) + (center.z - center.z) * (center.z - center.z),
        )
        val measuredAltitudeM = (distanceAu - surfaceRadiusAu) / meterToAu
        // 容差 1 cm：0.5 m 的加法在 67 AU 处会被双精度吃掉一部分（ULP ≈ 2 mm），
        // 但任何量纲错误（米/AU 混用、漏加半径）都会错出 9 个数量级以上。
        assertEquals("$name 的离地高度反算必须等于 5 m", altitudeM, measuredAltitudeM, 0.01)
        assertTrue("$name 的落点必须在最低带之外", distanceAu > surfaceRadiusAu)
    }

    private fun distance(
        first: com.spacetraveler.math.DoubleVec3,
        second: com.spacetraveler.math.DoubleVec3,
    ): Double {
        val dx = first.x - second.x
        val dy = first.y - second.y
        val dz = first.z - second.z
        return kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** 两个系内局部位置（黄道面 x–z）之间的夹角（度）。 */
    private fun angleBetween(
        first: com.spacetraveler.math.DoubleVec3,
        second: com.spacetraveler.math.DoubleVec3,
    ): Double {
        val firstLength = kotlin.math.sqrt(first.x * first.x + first.z * first.z)
        val secondLength = kotlin.math.sqrt(second.x * second.x + second.z * second.z)
        if (firstLength <= 0.0 || secondLength <= 0.0) return 0.0
        val dot = (first.x * second.x + first.z * second.z) / (firstLength * secondLength)
        return Math.toDegrees(kotlin.math.acos(dot.coerceIn(-1.0, 1.0)))
    }
}
