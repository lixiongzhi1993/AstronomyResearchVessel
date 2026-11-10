package com.spacetraveler.predev.celestial

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import com.spacetraveler.predev.celestial.render.ImageBuffer
import com.spacetraveler.predev.celestial.system.OrbitalMechanics
import com.spacetraveler.predev.celestial.system.SolarDisplayStyle
import com.spacetraveler.predev.celestial.system.SolarSystemCatalog
import com.spacetraveler.predev.celestial.system.SolarSystemSceneFactory
import com.spacetraveler.predev.celestial.system.SystemRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2

/**
 * 太阳系场景的**数据与几何锁**。
 *
 * 这里不判断"好不好看"，只锁三件容易悄悄坏掉的事：
 * 1. 轨道根数确实来自 JPL Table 1（日心距落在 a(1±e) 内、地球黄经在 J2000 附近）；
 * 2. 显示变换保持径向顺序、不把外行星裁出画幅；
 * 3. 同 seed + 同 epoch 的渲染像素完全一致。
 */
class SolarSystemTest {

    private val catalog = SolarSystemCatalog.of(seed = 7L, includeDwarfPlanets = true)

    @Test
    fun `目录包含八大行星与冥王星且按半长轴排序`() {
        val ids = catalog.planets.map { it.id }
        assertEquals(
            listOf("mercury", "venus", "earth", "mars", "jupiter", "saturn", "uranus", "neptune", "pluto"),
            ids,
        )
        val semiMajorAxes = catalog.planets.map { it.elements.semiMajorAxisAu }
        assertEquals(semiMajorAxes.sorted(), semiMajorAxes)
    }

    @Test
    fun `不带矮行星时只剩八大行星`() {
        val eight = SolarSystemCatalog.of(seed = 7L, includeDwarfPlanets = false)
        assertEquals(8, eight.planets.size)
        assertNull(eight.planet("pluto"))
    }

    @Test
    fun `关键半径与 NASA 事实表一致`() {
        assertEquals(6_371.0, catalog.planet("earth")!!.radiusKm, 1.0)
        assertEquals(58_232.0, catalog.planet("saturn")!!.radiusKm, 1.0)
        // 木星是八大行星里最大的，水星最小。
        val eight = catalog.planets.filter { it.id != "pluto" }
        assertEquals("jupiter", eight.maxBy { it.radiusKm }.id)
        assertEquals("mercury", eight.minBy { it.radiusKm }.id)
    }

    @Test
    fun `每颗行星的日心距都落在 a 乘 1 加减 e 的区间内`() {
        // T = 0（J2000）与 T = 1 儒略世纪各验一次，覆盖根数随时间线性变化。
        listOf(0.0, 1.0).forEach { centuries ->
            catalog.planets.forEach { body ->
                val elements = body.elements
                val distance = OrbitalMechanics.positionAu(elements, centuries).length()
                val minimum = elements.semiMajorAxisAu * (1.0 - elements.eccentricity)
                val maximum = elements.semiMajorAxisAu * (1.0 + elements.eccentricity)
                assertTrue(
                    "${body.id} 日心距 $distance 越界 [$minimum, $maximum]",
                    distance in (minimum - 1e-9)..(maximum + 1e-9),
                )
            }
        }
    }

    @Test
    fun `J2000 地球黄经接近平均黄经 100 46 度`() {
        val earth = catalog.planet("earth")!!
        val position = OrbitalMechanics.positionAu(earth.elements, julianCenturies = 0.0)
        val longitude = Math.toDegrees(atan2(position.y, position.x)).let { if (it < 0.0) it + 360.0 else it }
        // 真黄经 = 平均黄经 + 中心差；e≈0.0167 时中心差最大约 1.9°。
        assertTrue("地球 J2000 黄经异常：$longitude", abs(longitude - 100.46457166) < 3.0)
    }

    @Test
    fun `开普勒方程残差收敛到 1e-10 以内`() {
        listOf(0.0, 0.0167, 0.2056, 0.967).forEach { eccentricity ->
            listOf(0.0, 1.0, 3.0, 5.8).forEach { meanAnomaly ->
                val eccentricAnomaly =
                    OrbitalMechanics.solveEccentricAnomaly(meanAnomaly, eccentricity)
                val residual = eccentricAnomaly - eccentricity * kotlin.math.sin(eccentricAnomaly) - meanAnomaly
                assertTrue("e=$eccentricity M=$meanAnomaly 残差 $residual", abs(residual) < 1e-10)
            }
        }
    }

    @Test
    fun `轨道采样点数量正确且首尾闭合`() {
        val earth = catalog.planet("earth")!!
        val path = OrbitalMechanics.orbitPathAu(earth.elements, julianCenturies = 0.0, sampleCount = 360)
        assertEquals(360, path.size)
        // 采样 0..359，末点与首点差一个角步长（不是重复点）；渲染时由调用方闭环。
        val gap = (path.last() - path.first()).length()
        assertTrue("首尾间距异常：$gap", gap in 1e-6..0.03)
        // 偏心率 0.0167：所有采样点到太阳的距离都在 [0.983, 1.017] AU。
        path.forEach { point ->
            assertTrue("轨道点越界：${point.length()}", point.length() in 0.982..1.018)
        }
    }

    @Test
    fun `显示变换单调且把参考半径映射到参考显示半径`() {
        val style = SolarDisplayStyle()
        assertEquals(0.0, style.compressedRadius(0.0), 0.0)
        assertEquals(style.referenceDisplayRadius, style.compressedRadius(style.referenceAu), 1e-12)
        var previous = -1.0
        listOf(0.1, 0.39, 1.0, 5.2, 9.5, 19.2, 30.0, 48.0).forEach { radius ->
            val displayed = style.compressedRadius(radius)
            assertTrue("显示半径应单调：$radius -> $displayed", displayed > previous)
            previous = displayed
        }
        // 半径幂次压缩必须保持排序：木星 > 地球 > 水星。
        assertTrue(style.planetRadius(69_911.0) > style.planetRadius(6_371.0))
        assertTrue(style.planetRadius(6_371.0) > style.planetRadius(2_439.7))
    }

    @Test
    fun `地球自转北极相对黄道北极倾斜 23 44 度`() {
        // 地球北极在赤道坐标是 RA=0、Dec=+90；渲染坐标的 +Y 是黄道北极，
        // 两者夹角应等于黄赤交角 23.43928°（cos ≈ 0.91748）。
        val pole = SolarSystemSceneFactory.equatorialToRender(0.0, 90.0)
        assertEquals(0.9174821, pole.y, 1e-6)
        assertEquals(0.0, pole.x, 1e-9)
        assertEquals(1.0, pole.length(), 1e-9)
    }

    @Test
    fun `全景场景所有行星都落在视锥内`() {
        val scene =
            SolarSystemSceneFactory.orrery(
                system = catalog,
                epochDays = 10_000.0,
                seed = 7L,
            )
        assertEquals(catalog.planets.size, scene.planets.size)
        assertNotNull(scene.star)
        scene.planets.forEach { planet ->
            val projected = scene.camera.project(planet.position)
            assertNotNull("${planet.body.id} 不在相机前方", projected)
            val point = requireNotNull(projected)
            assertTrue("${planet.body.id} ndcX=${point.ndcX} 越界", abs(point.ndcX) <= 1.0)
            assertTrue("${planet.body.id} ndcY=${point.ndcY} 越界", abs(point.ndcY) <= 1.0)
        }
        assertEquals(catalog.planets.size, scene.orbits.size)
        assertEquals(catalog.belts.size, scene.belts.size)
        assertTrue(scene.belts.all { it.points.isNotEmpty() })
    }

    @Test
    fun `土星特写自动拉远到能装下环`() {
        val scene =
            SolarSystemSceneFactory.detail(
                system = catalog,
                bodyId = "saturn",
                epochDays = 10_000.0,
                seed = 7L,
            )
        assertEquals(1, scene.planets.size)
        assertNull(scene.star)
        val saturn = scene.planets.first()
        val ringExtent = saturn.body.rings!!.outerRadiusKm / saturn.body.radiusKm
        val distanceInRadii = scene.camera.position.length() / saturn.radius
        assertTrue(
            "相机距离 $distanceInRadii 个半径装不下环外缘 $ringExtent",
            distanceInRadii >= ringExtent * 3.0,
        )
        assertEquals(0.0, saturn.position.length(), 0.0)
    }

    @Test
    fun `土星环的 B 环厚、卡西尼缝薄、环外为零`() {
        val rings = catalog.planet("saturn")!!.rings!!
        val noise = ValueNoise3(rings.seed)
        assertEquals(66_900.0, rings.innerRadiusKm, 0.0)
        assertEquals(139_900.0, rings.outerRadiusKm, 0.0)
        assertTrue("B 环应接近不透明", rings.opticalDepthAt(100_000.0, noise) > 0.5)
        assertTrue("卡西尼缝应很薄", rings.opticalDepthAt(120_000.0, noise) < 0.15)
        assertEquals("环外不应有粒子", 0.0, rings.opticalDepthAt(50_000.0, noise), 0.0)
        // 掠射时同一半径的光学路径更长，不透明度更高。
        assertTrue(
            rings.opacityAt(100_000.0, 0.10, noise) > rings.opacityAt(100_000.0, 0.95, noise),
        )
    }

    @Test
    fun `同 seed 同 epoch 的全景像素指纹一致`() {
        val scene = SolarSystemSceneFactory.orrery(catalog, epochDays = 10_000.0, seed = 7L)
        val first = SystemRenderer.render(scene, size = 160, samplesPerAxis = 1)
        val second = SystemRenderer.render(scene, size = 160, samplesPerAxis = 1)
        assertEquals(first.fingerprint(), second.fingerprint())
    }

    @Test
    fun `换 seed 会改变星场与行星纹理`() {
        val first =
            SystemRenderer.render(
                SolarSystemSceneFactory.orrery(catalog, epochDays = 10_000.0, seed = 7L),
                size = 160,
                samplesPerAxis = 1,
            )
        val second =
            SystemRenderer.render(
                SolarSystemSceneFactory.orrery(
                    SolarSystemCatalog.of(seed = 8L, includeDwarfPlanets = true),
                    epochDays = 10_000.0,
                    seed = 8L,
                ),
                size = 160,
                samplesPerAxis = 1,
            )
        assertNotEquals(first.fingerprint(), second.fingerprint())
    }

    @Test
    fun `全景画面有内容而不是一帧黑`() {
        val scene = SolarSystemSceneFactory.orrery(catalog, epochDays = 10_000.0, seed = 7L)
        val metrics = SystemRenderer.render(scene, size = 256, samplesPerAxis = 1).metrics()
        assertTrue("平均亮度为 0：没有任何东西被画出来", metrics.meanLuminance > 0.002)
        assertTrue("对比度为 0：画面是一块纯色", metrics.contrastStdDev > 0.01)
        assertTrue("色相太单一：${metrics.hueBucketsCovered}/12", metrics.hueBucketsCovered >= 3)
        assertTrue("饱和像素比异常：${metrics.saturatedPixelRatio}", metrics.saturatedPixelRatio < 0.10)
    }

    @Test
    fun `饱和像素比按显示 sRGB 计算而不是线性值`() {
        val buffer = ImageBuffer(4, 4)
        // 线性 0.9 经 ACES 只到约 0.80 sRGB，不能算过曝。
        buffer.set(0, 0, LinearColor(0.9, 0.9, 0.9))
        // 线性 100 会被压到 255，这才是真的饱和。
        buffer.set(1, 0, LinearColor(100.0, 100.0, 100.0))
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                if (x == 0 && y == 0 || x == 1 && y == 0) continue
                buffer.set(x, y, LinearColor.BLACK)
            }
        }
        val metrics = buffer.metrics()
        assertEquals(1.0 / 16.0, metrics.saturatedPixelRatio, 1e-12)
    }
}
