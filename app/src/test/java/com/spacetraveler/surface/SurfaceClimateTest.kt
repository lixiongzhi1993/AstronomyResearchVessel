package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceClimateRules
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SystemSkyLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表面气候 → 外观配方的**回归锁**（2026-11-18 用户反馈）。
 *
 * ## 锁的是什么
 *
 * 用户看 `v2-landing.mp4` 的原话：火星"靠近时突然切换成绿色低特效球体"、
 * "陆地看起来就是一块块绿色贴图块"。根因是外观分派只判 `hasAtmosphere`，
 * 而火星有薄大气 ⇒ 被判成地球 ⇒ 整颗星用蓝海 + 绿地色板。
 *
 * 所以这里锁三件事，缺一不可：
 *
 * 1. **气候判定**：三颗真实行星的观测值必须落到不同档（火星干旱 / 地球温带 / 金星浓云）；
 * 2. **配方映射**：干旱档必须给出 `MARTIAN`（无液态水海洋、色板不偏绿）；
 * 3. **远景同源**：T0 的磁盘颜色也必须偏红，不能还是"灰白斑点"。
 *
 * 数值来源：`universe/SolarSystem.kt` 的 `PLANET_SEEDS`（反照率）与
 * `PlanetModel.equilibriumTemperatureK`（平衡温度，太阳 5772 K / 1 R☉）。
 */
class SurfaceClimateTest {

    /** 火星：1.5237 AU、反照率 0.250 ⇒ T_eq ≈ 210 K。 */
    private val mars =
        Planet(
            name = "火星",
            kind = PlanetKind.TERRESTRIAL,
            semiMajorAxisAu = 1.5237,
            radiusEarth = 0.532,
            massEarth = 0.107,
            surfaceGravityG = 0.379,
            equilibriumTemperatureK = 209.6,
            albedo = 0.250,
            orbitalPeriodYears = 1.8808,
        )

    /** 地球：1 AU、反照率 0.306 ⇒ T_eq ≈ 255 K。 */
    private val earth =
        Planet(
            name = "地球",
            kind = PlanetKind.TERRESTRIAL,
            semiMajorAxisAu = 1.0,
            radiusEarth = 1.0,
            massEarth = 1.0,
            surfaceGravityG = 1.0,
            equilibriumTemperatureK = 255.0,
            albedo = 0.306,
            orbitalPeriodYears = 1.0,
        )

    /** 金星：反照率 0.760（浓云）⇒ T_eq ≈ 229 K，比火星高但低于液态水阈值。 */
    private val venus =
        Planet(
            name = "金星",
            kind = PlanetKind.TERRESTRIAL,
            semiMajorAxisAu = 0.7233,
            radiusEarth = 0.9499,
            massEarth = 0.815,
            surfaceGravityG = 0.905,
            equilibriumTemperatureK = 229.0,
            albedo = 0.760,
            orbitalPeriodYears = 0.6152,
        )

    // ── 1. 气候判定 ────────────────────────────────────────────────

    @Test
    fun `火星是干旱档`() {
        assertEquals(
            SurfaceClimate.ARID,
            SurfaceClimateRules.of(true, mars.albedo, mars.equilibriumTemperatureK),
        )
    }

    @Test
    fun `地球是温带档`() {
        assertEquals(
            SurfaceClimate.TEMPERATE,
            SurfaceClimateRules.of(true, earth.albedo, earth.equilibriumTemperatureK),
        )
    }

    /** 顺序锁：金星 T_eq(229 K) 低于液态水下界，若先判"太冷"就会被判成沙漠。 */
    @Test
    fun `金星是浓云档`() {
        assertEquals(
            SurfaceClimate.CLOUDED,
            SurfaceClimateRules.of(true, venus.albedo, venus.equilibriumTemperatureK),
        )
    }

    @Test
    fun `无大气优先于温度与反照率`() {
        assertEquals(SurfaceClimate.AIRLESS, SurfaceClimateRules.of(false, 0.9, 800.0))
        assertEquals(SurfaceClimate.AIRLESS, SurfaceClimateRules.of(false, 0.05, 30.0))
    }

    /** 太热（水留不住）与太冷（全球封冻）都读不出海洋，因此都归干旱。 */
    @Test
    fun `过热与过冷都归干旱`() {
        assertEquals(SurfaceClimate.ARID, SurfaceClimateRules.of(true, 0.1, 440.0))
        assertEquals(SurfaceClimate.ARID, SurfaceClimateRules.of(true, 0.3, 200.0))
    }

    // ── 2. 配方映射 ────────────────────────────────────────────────

    /** 火星必须以 `MARTIAN` 配方进入 T1 / T2 / T3 三条渲染路径。 */
    @Test
    fun `火星用火星色板而不是地球色板`() {
        val body = PlanetLanding.bodyScaleOf(mars)
        assertEquals(SurfaceClimate.ARID, body.climate)
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        assertEquals(PlanetPreset.MARTIAN, appearance.preset)
        assertEquals("火星没有液态水海洋，海平面必须是 0", 0.0, appearance.seaLevel, 1e-12)
    }

    /**
     * 色板里不能有"绿大于红的陆地色" ——
     * 这正是用户看到的"一块块绿色贴图块"，锁住它比锁 preset 名更贴近现象。
     */
    @Test
    fun `火星色板没有绿色地表`() {
        val appearance =
            PlanetAppearanceSource.appearanceOf(
                PlanetSurfaceKind.ROCKY,
                PlanetLanding.bodyScaleOf(mars),
            )
        // 陆地色从第 2 段起（`SurfaceColorizer.biomeColorInto` 的 lowestLandIndex）
        appearance.palette.drop(2).forEach { color ->
            assertTrue(
                "陆地色 R=${color.r} 必须不小于 G=${color.g}（火星是铁锈色，不是植被）",
                color.r >= color.g,
            )
        }
    }

    /** 地球仍是温带配方，海平面必须 > 0（否则海洋会消失）。 */
    @Test
    fun `地球仍用类地色板`() {
        val appearance =
            PlanetAppearanceSource.appearanceOf(
                PlanetSurfaceKind.ROCKY,
                PlanetLanding.bodyScaleOf(earth),
            )
        assertEquals(PlanetPreset.EARTHLIKE, appearance.preset)
        assertTrue("地球必须有液态水海洋", appearance.seaLevel > 0.0)
    }

    // ── 3. 远景（T0）同源 ─────────────────────────────────────────

    /** T0 磁盘：火星必须是暖红，不能还是旧的灰白 `(0.62, 0.66, 0.72)`。 */
    @Test
    fun `火星远景偏红`() {
        val tint = SystemSkyLayout.tintOf(mars)
        assertTrue("红通道必须最大：$tint", tint.red > tint.green && tint.red > tint.blue)
        assertTrue("蓝通道不能超过绿通道：$tint", tint.blue <= tint.green + 1e-6f)
    }

    /** 地球远景保持中性灰蓝：这次修复不能把类地行星也染红。 */
    @Test
    fun `地球远景仍是中性灰蓝`() {
        val tint = SystemSkyLayout.tintOf(earth)
        assertTrue("地球远景不应偏红：$tint", tint.blue > tint.red)
    }
}
