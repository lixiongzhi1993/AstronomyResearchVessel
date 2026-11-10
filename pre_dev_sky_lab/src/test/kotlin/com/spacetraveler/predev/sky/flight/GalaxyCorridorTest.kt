package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.galaxy.GalaxyParameters
import com.spacetraveler.predev.sky.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 走廊路线（世界坐标星系）的几何与换天规则。
 *
 * 这里锁的是三件"错了一眼看不出来"的事：
 * 1. 相邻两颗星系的盘**不重叠**，否则"飞出一颗再飞进下一颗"会变成两片天同时生效；
 * 2. 天空权重随距离**单调**，否则进出星系时天会闪；
 * 3. 贴片的长轴方向 = 盘面法线与视线的叉积，长短轴比例 = 张开度
 *    （这条最容易写反，而且写反了整帧仍然"像个星系"，肉眼很难发现）。
 */
class GalaxyCorridorTest {

    /** 造一颗固定几何的星系：默认盘面法线朝 +Y，半径 1,000 ly。 */
    private fun galaxyAt(position: Vec3, normal: Vec3 = Vec3(0.0, 1.0, 0.0)): WorldGalaxy =
        WorldGalaxy(
            id = "T1",
            positionLightYears = position,
            diskRadiusLightYears = 1_000.0,
            normal = normal,
            brightness = 1.0,
            parameters = GalaxyParameters.milkyWay(7L),
            armSummary = "测试用",
            skyEntryRadiusLightYears = 1_000.0 * GalaxyCorridor.SKY_ENTRY_RADIUS_FACTOR,
        )

    /** 空贴片：只关心摆放几何，不关心像素内容。边长取构造允许的最小值 16。 */
    private fun blankImpostor(majorAxisDegrees: Double = 0.0, openness: Double = 0.5): GalaxyImpostor =
        GalaxyImpostor(
            size = 16,
            pixels = FloatArray(16 * 16 * 3),
            majorAxisDegrees = majorAxisDegrees,
            openness = openness,
            meanLuminance = 0.05,
        )

    @Test
    fun `同 seed 生成的走廊完全一致`() {
        val origin = Vec3(30_000.0, 400.0, 0.0)
        val first = GalaxyCorridor.generate(seed = 7L, count = 4, originLightYears = origin)
        val second = GalaxyCorridor.generate(seed = 7L, count = 4, originLightYears = origin)

        assertEquals(first.galaxies.size, second.galaxies.size)
        for (index in first.galaxies.indices) {
            val a = first.galaxies[index]
            val b = second.galaxies[index]
            assertEquals(a.id, b.id)
            assertEquals(a.diskRadiusLightYears, b.diskRadiusLightYears, 1e-12)
            assertEquals(a.brightness, b.brightness, 1e-12)
            assertEquals(a.positionLightYears, b.positionLightYears)
            assertEquals(a.normal, b.normal)
            assertEquals(a.armSummary, b.armSummary)
        }
    }

    @Test
    fun `走廊沿轴排开且相邻盘不重叠`() {
        val origin = Vec3(30_000.0, 400.0, 0.0)
        val corridor = GalaxyCorridor.generate(seed = 7L, count = 6, originLightYears = origin)

        for (index in 1 until corridor.galaxies.size) {
            val previous = corridor.galaxies[index - 1]
            val current = corridor.galaxies[index]
            val gap = (current.positionLightYears - previous.positionLightYears).length()
            // 两颗的"天空生效半径"之和必须小于间距，否则会出现两片天同时权重 > 0。
            val need = previous.skyEntryRadiusLightYears + current.skyEntryRadiusLightYears
            assertTrue(
                "第 $index 与第 ${index + 1} 颗太近：间距 $gap < 天空生效半径之和 $need",
                gap > need,
            )
        }
    }

    @Test
    fun `天空权重从星系外部到内部单调升到 1`() {
        val galaxy = galaxyAt(Vec3.ZERO)
        val entry = galaxy.skyEntryRadiusLightYears

        assertEquals(0.0, galaxy.skyWeight(entry * 2.0), 1e-9)
        assertEquals(0.0, galaxy.skyWeight(entry), 1e-9)
        assertEquals(1.0, galaxy.skyWeight(entry * 0.5), 1e-9)
        assertEquals(1.0, galaxy.skyWeight(0.0), 1e-9)

        // 单调性：从外到内权重只能上升。
        var previous = -1.0
        var radius = entry * 1.2
        while (radius > 0.0) {
            val weight = galaxy.skyWeight(radius)
            assertTrue("权重在 r=$radius 处回退：$previous → $weight", weight >= previous - 1e-9)
            previous = weight
            radius -= entry * 0.02
        }
    }

    @Test
    fun `真空里没有生效的星系天空`() {
        val galaxy = galaxyAt(Vec3(0.0, 0.0, 10_000.0))
        val corridor = GalaxyCorridor(listOf(galaxy), Vec3(0.0, 0.0, 1.0), Vec3.ZERO)
        val deck = corridor.deckAt(Vec3.ZERO)
        assertEquals(-1, deck.activeIndex)
        assertEquals(0.0, deck.weight, 1e-9)
        assertTrue(deck.isVoid)
    }

    @Test
    fun `站在星系里时天空权重是 1`() {
        val galaxy = galaxyAt(Vec3(0.0, 0.0, 10_000.0))
        val corridor = GalaxyCorridor(listOf(galaxy), Vec3(0.0, 0.0, 1.0), Vec3.ZERO)
        val deck = corridor.deckAt(Vec3(0.0, 0.0, 10_000.0))
        assertEquals(0, deck.activeIndex)
        assertEquals(1.0, deck.weight, 1e-9)
        assertEquals("T1", deck.galaxyName)
    }

    @Test
    fun `贴片长轴水平且沿短轴压扁`() {
        // 盘面法线 +Y、相机在 -Z 一侧朝 +Z 看：交点线 = Y × Z = ±X，屏幕长轴应当水平。
        val galaxy = galaxyAt(Vec3.ZERO)
        val camera = FlightCamera.facing(Vec3(0.0, 700.0, -4_000.0), Vec3(0.0, -700.0, 4_000.0))
        val placement = galaxyPlacementOf(
            galaxy = galaxy,
            impostor = blankImpostor(openness = 0.5),
            camera = camera,
            widthPixels = 320,
            heightPixels = 180,
            verticalFovDegrees = 62.0,
        )
        assertNotNull(placement)
        val geometry = placement!!

        assertEquals(0.0, geometry.rotationRadians, Math.toRadians(0.5))
        // 相机在盘面上方约 10°，短轴应当明显小于长轴。
        assertTrue(
            "短轴没有压扁：${geometry.minorHalfPixels} vs ${geometry.majorHalfPixels}",
            geometry.minorHalfPixels < geometry.majorHalfPixels * 0.6,
        )
    }

    @Test
    fun `正对盘面时贴片接近圆形`() {
        // 法线朝相机：张开度 ≈ 1，贴片的短轴应接近长轴。
        val galaxy = galaxyAt(Vec3.ZERO, normal = Vec3(0.0, 0.0, -1.0))
        val camera = FlightCamera.facing(Vec3(0.0, 0.0, -4_000.0), Vec3(0.0, 0.0, 4_000.0))
        val placement = galaxyPlacementOf(
            galaxy = galaxy,
            impostor = blankImpostor(openness = 0.95),
            camera = camera,
            widthPixels = 320,
            heightPixels = 180,
            verticalFovDegrees = 62.0,
        )
        assertNotNull(placement)
        val geometry = placement!!
        val ratio = geometry.minorHalfPixels / geometry.majorHalfPixels
        assertTrue("正对盘面时不该被压扁：比例 $ratio", abs(ratio - 1.0) < 0.2)
    }

    @Test
    fun `星系在相机背后时不摆放`() {
        val galaxy = galaxyAt(Vec3(0.0, 0.0, 5_000.0))
        val camera = FlightCamera.facing(Vec3(0.0, 0.0, -4_000.0), Vec3(0.0, 0.0, -1.0))
        val placement = galaxyPlacementOf(
            galaxy = galaxy,
            impostor = blankImpostor(),
            camera = camera,
            widthPixels = 320,
            heightPixels = 180,
            verticalFovDegrees = 62.0,
        )
        assertNull(placement)
    }

    @Test
    fun `飞过走廊尽头会自动回到起点重飞`() {
        // 两颗星系、走廊沿 +X；相机朝 +X（yaw = 90°）以远高于巡航的速度推进。
        val corridor = GalaxyCorridor.generate(
            seed = 7L,
            count = 2,
            originLightYears = Vec3.ZERO,
            axis = Vec3(1.0, 0.0, 0.0),
        )
        val simulation = FlightSimulation(
            seed = 7L,
            corridor = corridor,
            cruiseSpeedLightYearsPerSecond = 12_000.0,
            startCamera = FlightCamera(Vec3.ZERO, 90.0, 0.0, 0.0),
        )

        var previousAlong = 0.0
        var sawRestart = false
        repeat(400) {
            simulation.advance(deltaSeconds = 1.0)
            val along = simulation.camera.positionLightYears.dot(corridor.axis)
            // 走廊尽头 = 最后一颗 + 一个间距；超过它就是 bug（会一直飞进无限虚空）。
            val limit = corridor.galaxies.last().positionLightYears.dot(corridor.axis) +
                GalaxyCorridor.SPACING_LIGHT_YEARS * 3.0
            assertTrue("第 $it 步飞过了尽头还没重飞：along=$along > $limit", along < limit)
            if (along < previousAlong - 1.0) sawRestart = true
            previousAlong = along
        }
        assertTrue("连续推进 400 步都没有回到起点，说明走廊没有循环", sawRestart)
    }
}
