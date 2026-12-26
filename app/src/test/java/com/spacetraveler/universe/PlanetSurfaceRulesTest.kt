package com.spacetraveler.universe

import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.Vec3
import com.spacetraveler.planet.LimbScattering
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.planet.SurfaceStyle
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartUniverse
import com.spacetraveler.starmap.immersive.ChartFlightMap
import com.spacetraveler.starmap.immersive.ImmersiveStructure
import com.spacetraveler.starmap.immersive.ImmersiveTier
import com.spacetraveler.surface.AppearanceCap
import com.spacetraveler.surface.BodySkinAtlasBake
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.surface.PlanetTextureSampler
import com.spacetraveler.surface.RockyAlbedo
import com.spacetraveler.surface.SavedAppearance
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainRelief
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 配方 v2 的固定向量、资料优先级与渲染入口回归。 */
class PlanetSurfaceRulesTest {
    private val systemId = "chart:group/100169/g0/s0"
    private val sample = PlanetarySystemSources.systemOf(systemId).planets.first()

    @Test
    fun `水星按稳定目录键关闭大气和云层而保留旧地貌`() {
        val mercury = SolarSystem.SYSTEM.planets.first().copy(name = "Mercury")
        val scale = PlanetLanding.bodyScaleOf(mercury)
        assertEquals(LimbScattering.NONE, scale.scattering)
        assertTrue(!scale.hasAtmosphere)
        assertEquals(SurfaceClimate.AIRLESS, scale.climate)
        assertEquals(SurfaceClimate.ARID, scale.reliefClimate)
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetLanding.surfaceKindOf(mercury), scale)
        assertEquals(0.0, appearance.cloudCoverage, 0.0)
        val solar = SolarSystem.SYSTEM.planets.map { PlanetLanding.bodyScaleOf(it).scattering }
        assertEquals(LimbScattering.CLOUD, solar[1])
        assertEquals(LimbScattering.CLEAR, solar[2])
        assertEquals(LimbScattering.DUST, solar[3])
        assertEquals(LimbScattering.NONE, solar[4])
        assertEquals(LimbScattering.HYDROGEN, solar[5])
        assertEquals(LimbScattering.METHANE, solar[8])
    }

    @Test
    fun `固定地表的气层由重力和温度决定且不重排地形种子`() {
        val planet = sample.copy(
            surface = requireNotNull(sample.surface).copy(style = SurfaceStyle.R3),
            kind = PlanetKind.TERRESTRIAL, radiusEarth = 1.0, surfaceGravityG = 1.0,
            equilibriumTemperatureK = 460.0, albedo = 0.18,
        )
        val dusty = PlanetLanding.bodyScaleOf(planet)
        val bare = PlanetLanding.bodyScaleOf(planet.copy(surfaceGravityG = 0.15))
        assertEquals(LimbScattering.DUST, dusty.scattering)
        assertEquals(LimbScattering.NONE, bare.scattering)
        assertEquals(dusty.seed, bare.seed)
        assertEquals(dusty.appearanceSeed, bare.appearanceSeed)
        assertEquals(dusty.reliefClimate, bare.reliefClimate)
        assertEquals(LimbScattering.FROST, PlanetSurfaceRules.scatteringOf(planet.copy(equilibriumTemperatureK = 140.0)))
        assertEquals(LimbScattering.HYDROGEN, PlanetSurfaceRules.scatteringOf(planet.copy(kind = PlanetKind.GAS_GIANT)))
    }

    @Test
    fun `无离线包时岩石与冰巨星图集按高清同源取色器采样`() {
        for (p in listOf(sample, PlanetarySystemSources.systemOf("chart:group/10052/g0/s5").planets[1])) {
            val body = PlanetLanding.bodyScaleOf(p)
            val texture = PlanetTextureSampler(body, PlanetLanding.surfaceKindOf(p), hd = false)
            val atlas = BodySkinAtlasBake.bakeEquirect(TerrainHeightField.forBody(body), body, 9, 5)
            assertEquals(texture.rgb(0.0, 0.0, 1.0, 1.0), atlas.pixels[22] and 0xffffff)
        }
    }

    @Test
    fun `大洋和群岛在轨道取色时滤掉方格脊线且不改变近地水线`() {
        val planets = PlanetarySystemSources.systemOf("chart:group/10052/g0/s0").planets
        for ((index, style) in listOf(2 to SurfaceStyle.O1, 3 to SurfaceStyle.O2)) {
            val body = PlanetLanding.bodyScaleOf(planets[index])
            assertEquals(style, body.surface?.style)
            // 两份地形仅在细脊处有差异。模拟原先把相邻格点交替抬出水面的情形。
            fun field(sign: Double) = TerrainHeightField.forBody(body, relief = object : TerrainRelief {
                override val id = "coast-test"
                override val label = "海岸回归"
                override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double {
                    assertEquals(1.0, x * x + y * y + z * z, 1e-10)
                    return sign * com.spacetraveler.celestial.terrain.SurfaceTerrain.bandWeightFor(360_000.0, footprintM)
                }
            })
            val low = field(-1.0)
            val high = field(1.0)
            val color = MutableLinearRgb()
            for (layers in listOf(4, 10)) {
                val albedo = RockyAlbedo(body, octaves = layers)
                albedo.sampleOrbitalInto(low, 0.0, 0.0, 1.0, color)
                val sea = color.toLinearRgb()
                albedo.sampleOrbitalInto(high, 0.0, 0.0, 1.0, color)
                assertEquals(sea, color.toLinearRgb())
                albedo.sampleInto(0.0, 0.0, 1.0, low.continentHeightM(0.0, 0.0, 1.0) / low.amplitudeM, color)
                assertTrue(color.blue > color.red)
                albedo.sampleInto(0.0, 0.0, 1.0, high.continentHeightM(0.0, 0.0, 1.0) / high.amplitudeM, color)
                assertTrue(color.red > color.blue)
            }
        }
    }

    @Test
    fun `目录优先且显示名和轨道顺序不影响身份`() {
        val system = PlanetarySystemSources.systemOf(SolarSystem.ID, 798L)
        assertEquals(13, system.planets.size)
        for (p in system.planets.reversed()) {
            val known = requireNotNull(p.surface)
            assertEquals(SurfaceOrigin.CATALOG, known.origin)
            val renamed = p.copy(name = "译名", equilibriumTemperatureK = 2900.0)
            assertEquals(known, PlanetSurfaceRules.resolve("alias", 99, StarClass.O, SystemCenterKind.STAR, renamed))
            assertEquals(PlanetLanding.bodyScaleOf(p).seed, PlanetLanding.bodyScaleOf(renamed).seed)
        }
        assertEquals(SurfaceStyle.C1, SolarSystem.planetNamed("金星")?.surface?.style)
        assertEquals(SurfaceStyle.S1, SolarSystem.planetNamed("谷神星")?.surface?.style)
        assertEquals(SurfaceStyle.I6, SolarSystem.planetNamed("冥王星")?.surface?.style)
        assertEquals(SurfaceOrigin.CATALOG, system.moons.single { it.name == "月球" }.surface?.origin)
        assertEquals(721619L, PlanetLanding.bodyScaleOf(system.planets[SolarSystem.EARTH_INDEX]).seed)
    }

    @Test
    fun `无抽签分支且配方与位置分别变化`() {
        val p = sample.copy(radiusEarth = 0.62, kind = PlanetKind.TERRESTRIAL, orbitalPeriodYears = 1.0)
        fun resolve(host: StarClass, k: Double, id: String = systemId, center: SystemCenterKind = SystemCenterKind.STAR) =
            PlanetSurfaceRules.resolve(id, 0, host, center, p.copy(equilibriumTemperatureK = k))
        val reference = resolve(StarClass.K, 500.0)
        assertEquals(-7416724046547406636L, reference.seed)
        assertEquals(SurfaceStyle.R3, reference.style)
        assertEquals(SurfaceStyle.M1, resolve(StarClass.A, 500.0).style)
        assertEquals(SurfaceStyle.M2, resolve(StarClass.O, 500.0).style)
        assertEquals(reference, resolve(StarClass.O, 500.0, center = SystemCenterKind.NEUTRON_STAR))
        assertEquals(reference.seed, resolve(StarClass.O, 1950.0).seed)
        assertEquals(SurfaceStyle.L1, resolve(StarClass.A, 1400.0).style)
        assertEquals(SurfaceStyle.L3, resolve(StarClass.M, 1950.0).style)
        assertNotEquals(SurfaceRegime.MOLTEN, resolve(StarClass.A, 1399.99).style.regime)
        val a = resolve(StarClass.K, 500.0, "Aa")
        val b = resolve(StarClass.K, 500.0, "BB")
        assertEquals(a.legacySeed, b.legacySeed)
        assertEquals(a.style, b.style)
        assertNotEquals(a.seed, b.seed)
        assertNotEquals(
            PlanetLanding.bodyScaleOf(p.copy(surface = a)).skinKey,
            PlanetLanding.bodyScaleOf(p.copy(surface = b)).skinKey,
        )
    }

    @Test
    fun `星图按飞行目标取记录且同址重复烘图逐像素相同`() {
        val parent = ImmersiveStructure("preview", ImmersiveTier.PLANETARY_SYSTEM, "预览", Vec3.ZERO, 0.01)
        val targets = ChartFlightMap.bodies(systemId, Vec3.UP).filter { it.id == sample.name }
        val preview = requireNotNull(ChartFlightMap.bodyItems(parent, targets, 1.0).single().body)
        val body = PlanetLanding.bodyScaleOf(sample)
        assertEquals(body, preview.scale)
        assertEquals(body.appearanceSeed, preview.seed)
        assertEquals(body.appearanceSeed, PlanetAppearanceSource.appearanceOf(PlanetLanding.surfaceKindOf(sample), body).seed)
        fun bake(p: Planet): IntArray {
            val scale = PlanetLanding.bodyScaleOf(p)
            return BodySkinAtlasBake.bakeEquirect(TerrainHeightField.forBody(scale), scale, 48, 24).pixels
        }
        val first = bake(sample)
        assertTrue(first.toSet().size > 20)
        assertArrayEquals(first, bake(PlanetarySystemSources.systemOf(systemId).planets.first().copy(name = "新译名")))
    }

    @Test
    fun `v2 全球图中心与高清球冠同轴且向右为东`() {
        val center = BodySkinAtlasBake.directionOfEquirectTexel(4, 2, 9, 5, useDemUv = true)
        val east = BodySkinAtlasBake.directionOfEquirectTexel(5, 2, 9, 5, useDemUv = true)
        assertEquals(1.0, center.dot(AppearanceCap.saved.center), 1e-12)
        assertTrue(east.dot(AppearanceCap.saved.east) > 0)
    }

    @Test
    fun `高清包要求路径种子分型及半径全部一致且禁止抢占目录贴图`() {
        val body = PlanetLanding.bodyScaleOf(sample)
        val identity = requireNotNull(body.surface)
        val r = body.radiusM
        val pack = SavedAppearance(identity.seed, 4 * Math.PI * r * r * r / 3, identity.bodyId, identity.style)
        assertTrue(pack.matches(body))
        assertTrue(!pack.copy(bodyId = "other").matches(body))
        assertTrue(!pack.copy(seed = 0).matches(body))
        assertTrue(!pack.copy(style = SurfaceStyle.I2).matches(body))
        assertTrue(!pack.matches(body.copy(radiusM = r * 1.1)))
        assertTrue(!pack.matches(body.copy(surface = identity.copy(origin = SurfaceOrigin.CATALOG))))
        assertTrue(SavedAppearance(456L, pack.volumeM3).matches(body))
    }

    @Test
    fun `所有外观可按固定方向独立采样且与并发分块顺序无关`() {
        val original = requireNotNull(sample.surface)
        for (style in SurfaceStyle.entries) {
            val p = sample.copy(
                kind = if (style.regime == SurfaceRegime.GIANT) PlanetKind.GAS_GIANT else PlanetKind.TERRESTRIAL,
                surface = original.copy(style = style),
            )
            val body = PlanetLanding.bodyScaleOf(p)
            fun sampler() = PlanetTextureSampler(body, PlanetLanding.surfaceKindOf(p), hd = true)
            val a = sampler()
            val b = sampler()
            val north = a.rgb(0.0, 1.0, 0.0, 1.0)
            val center = a.rgb(0.0, 0.0, 1.0, 1.0)
            assertEquals(center, b.rgb(0.0, 0.0, 1.0, 1.0))
            assertEquals(north, b.rgb(0.0, 1.0, 0.0, 1.0))
            assertTrue(center in 0..0xffffff && north in 0..0xffffff)
        }
    }

    @Test
    fun `默认星表无重复外观种子且逆序重建结果相同`() {
        val catalog = ChartCatalog.parse(File("src/main/assets/starmap/cosmicflows4-groups.tsv").readText())
        val ids = ChartUniverse.expand(catalog, virtualBodies = true)
            .filter { it.kind == WarpTargetKind.PLANETARY_SYSTEM }.map { it.id }.distinct()
        val first = ids.associateWith { id -> PlanetarySystemSources.systemOf(id).planets.map { requireNotNull(it.surface) } }
        for (id in ids.asReversed()) {
            assertEquals(first.getValue(id), PlanetarySystemSources.systemOf(id).planets.map { it.surface })
        }
        val all = first.values.flatten()
        assertEquals(all.size, all.map { it.bodyId }.toSet().size)
        assertEquals(all.size, all.map { it.seed }.toSet().size)
        val counts = all.groupingBy { it.style }.eachCount()
        assertEquals(SurfaceStyle.entries.toSet(), counts.keys)
        assertTrue("单类超过 15%：$counts", counts.values.max() <= all.size * 0.15)
    }
}
