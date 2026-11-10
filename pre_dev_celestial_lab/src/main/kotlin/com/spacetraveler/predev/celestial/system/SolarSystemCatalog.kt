package com.spacetraveler.predev.celestial.system

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.planet.AtmosphereSpec
import com.spacetraveler.predev.celestial.planet.LightSpec
import com.spacetraveler.predev.celestial.planet.PlanetAppearance
import com.spacetraveler.predev.celestial.planet.PlanetPreset
import com.spacetraveler.predev.celestial.planet.SurfaceKind

/**
 * 太阳系**真实数据的只读目录**：太阳 + 八大行星（可选冥王星）+ 两条小天体带。
 *
 * ## 数据来源（全部是公开天文资料，不做逆向、不抄商业软件）
 *
 * | 数据 | 来源 |
 * | --- | --- |
 * | 轨道根数与每世纪变化率 | E. M. Standish, *Approximate Positions of the Planets*, JPL SSD, Table 1：https://ssd.jpl.nasa.gov/planets/approx_pos.html |
 * | 半径、自转、反照率、北极指向 | NASA NSSDCA *Planetary Fact Sheet*（按天体分页，例如土星：https://nssdc.gsfc.nasa.gov/planetary/factsheet/saturnfact.html） |
 * | 土星环内外缘 / 光学厚度 | NASA NSSDCA *Saturnian Rings Fact Sheet*：https://nssdc.gsfc.nasa.gov/planetary/factsheet/satringfact.html |
 * | 冥王星平均根数 | NASA NSSDCA *Pluto Fact Sheet*：https://nssdc.gsfc.nasa.gov/planetary/factsheet/plutofact.html |
 *
 * ## 数据不是"生成"的
 *
 * 这些数字是观测/历表拟合值，不是随机生成。随机只出现在**表面纹理**（`PlanetAppearance.seed`）
 * 与环的径向细纹里，且都由显式 `seed` 派生；同 seed + 同 epoch 必然得到同一张图。
 *
 * ## 显示用 vs 物理量
 *
 * 本目录只存物理量（km、AU、度）。"怎么把 30 AU 压进一张图"是显示变换的职责，
 * 见 `SolarSystemScene` 与 ADR-0002，**不要**在这里提前把半径改大。
 */

/** 行星分类，只用于标签与外观分派。 */
enum class SolarBodyKind(val label: String) {
    /** 岩石行星：水星 / 金星 / 地球 / 火星。 */
    TERRESTRIAL("岩石行星"),

    /** 气态巨行星：木星 / 土星。 */
    GAS_GIANT("气态巨行星"),

    /** 冰巨行星：天王星 / 海王星。 */
    ICE_GIANT("冰巨行星"),

    /** 矮行星：冥王星。 */
    DWARF_PLANET("矮行星"),
}

/**
 * 中心恒星（本 demo 只有太阳）。
 *
 * @param radiusKm 体积平均半径（km）
 * @param effectiveTemperatureK 有效温度（K）；决定黑体色与日面亮度
 * @param luminositySolar 光度（太阳光度）
 * @param poleRightAscensionDeg 自转北极的赤经（J2000，度）
 * @param poleDeclinationDeg 自转北极的赤纬（J2000，度）
 */
data class StarBody(
    val id: String,
    val displayName: String,
    val radiusKm: Double,
    val effectiveTemperatureK: Double,
    val luminositySolar: Double,
    val poleRightAscensionDeg: Double,
    val poleDeclinationDeg: Double,
)

/**
 * 一颗行星的物理数据 + 外观配方 + 可选环系。
 *
 * @param elements J2000 平均轨道根数（含变化率）
 * @param poleRightAscensionDeg 自转北极赤经（J2000，度）；决定环面与纬向带的方向
 * @param poleDeclinationDeg 自转北极赤纬（J2000，度）
 * @param axialTiltDeg 自转轴相对轨道面的倾角（度，资料值，仅用于 HUD / 调试）
 * @param bondAlbedo 邦德反照率（0–1）；本渲染器只把它当"整体亮度参考"，不直接乘颜色
 * @param brightness 场景里的主观亮度系数（1 = 标准）；艺术参数，不是观测值
 * @param appearance 表面纹理配方；`seed` 已按天体序号派生
 * @param rings 环系；无环为 `null`
 */
data class PlanetBody(
    val id: String,
    val displayName: String,
    val kind: SolarBodyKind,
    val radiusKm: Double,
    val elements: KeplerianElements,
    val poleRightAscensionDeg: Double,
    val poleDeclinationDeg: Double,
    val axialTiltDeg: Double,
    val rotationPeriodHours: Double,
    val bondAlbedo: Double,
    val brightness: Double,
    val appearance: PlanetAppearance,
    val rings: RingSystemSpec? = null,
)

/**
 * 一条小天体带（小行星带 / 柯伊伯带）的统计参数。
 *
 * ## 为什么用统计参数而不是逐颗小行星
 *
 * 预研只需要"带的存在感"。逐颗真实小行星的轨道根数既不必要，也会让文件膨胀。
 * 这里用确定性随机在环带内撒点，同 seed 同位置。
 *
 * @param innerAu 内缘（AU）
 * @param outerAu 外缘（AU）
 * @param bodyCount 撒点数量
 * @param verticalThicknessAu 垂直于黄道面的厚度（AU，半高）
 * @param meanEccentricity 平均偏心率（只用于让轨道略微偏心，0 = 正圆）
 * @param color 小点颜色（线性）
 */
data class BeltSpec(
    val id: String,
    val displayName: String,
    val innerAu: Double,
    val outerAu: Double,
    val bodyCount: Int,
    val verticalThicknessAu: Double,
    val meanEccentricity: Double,
    val color: LinearColor,
)

/** 一个太阳系场景需要的全部数据（不含相机与时序）。 */
data class SolarSystem(
    val star: StarBody,
    val planets: List<PlanetBody>,
    val belts: List<BeltSpec>,
) {
    /** 按 id 找行星；找不到返回 `null`。 */
    fun planet(id: String): PlanetBody? = planets.firstOrNull { it.id.equals(id, ignoreCase = true) }
}

/** 太阳系目录的构造入口。 */
object SolarSystemCatalog {

    /** 派生种子步长：`seed + DERIVED_SEED_STEP * layerIndex`（与项目规则一致）。 */
    private const val DERIVED_SEED_STEP = 0x9E37L

    /** 场景渲染器忽略 `appearance.light`；这里给一个中性值，保证单行星渲染器也能用同一配方。 */
    private val CATALOG_LIGHT =
        LightSpec(
            direction = Vec3(0.55, 0.38, 0.74),
            intensity = 1.35,
            ambient = 0.045,
        )

    /**
     * 构造太阳系。
     *
     * @param seed 表面纹理种子；同一 seed 必须给出同一套纹理
     * @param includeDwarfPlanets 是否包含冥王星（默认包含，作为"边界感"的参照物）
     */
    fun of(seed: Long, includeDwarfPlanets: Boolean = true): SolarSystem {
        val planets =
            buildList {
                add(mercury(seed, 0))
                add(venus(seed, 1))
                add(earth(seed, 2))
                add(mars(seed, 3))
                add(jupiter(seed, 4))
                add(saturn(seed, 5))
                add(uranus(seed, 6))
                add(neptune(seed, 7))
                if (includeDwarfPlanets) add(pluto(seed, 8))
            }
        return SolarSystem(
            star = SUN,
            planets = planets,
            belts =
                listOf(
                    AsteroidBelt,
                    KuiperBelt,
                ),
        )
    }

    // ────────────────────────────── 数据：太阳 ──────────────────────────────

    /** 太阳：NASA Sun Fact Sheet（半径 696,340 km，有效温度 5,772 K，北极 RA 286.13° / Dec 63.87°）。 */
    private val SUN =
        StarBody(
            id = "sun",
            displayName = "太阳",
            radiusKm = 696_340.0,
            effectiveTemperatureK = 5_772.0,
            luminositySolar = 1.0,
            poleRightAscensionDeg = 286.13,
            poleDeclinationDeg = 63.87,
        )

    // ────────────────────────────── 数据：行星 ──────────────────────────────

    private fun mercury(seed: Long, index: Int) =
        PlanetBody(
            id = "mercury",
            displayName = "水星",
            kind = SolarBodyKind.TERRESTRIAL,
            radiusKm = 2_439.7,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 0.38709927,
                    eccentricity = 0.20563593,
                    inclinationDeg = 7.00497902,
                    meanLongitudeDeg = 252.25032350,
                    longitudeOfPerihelionDeg = 77.45779628,
                    longitudeOfAscendingNodeDeg = 48.33076593,
                    semiMajorAxisRateAuPerCentury = 0.00000037,
                    eccentricityRatePerCentury = 0.00001906,
                    inclinationRateDegPerCentury = -0.00594749,
                    meanLongitudeRateDegPerCentury = 149_472.67411175,
                    longitudeOfPerihelionRateDegPerCentury = 0.16047689,
                    longitudeOfAscendingNodeRateDegPerCentury = -0.12534081,
                ),
            poleRightAscensionDeg = 281.01,
            poleDeclinationDeg = 61.45,
            axialTiltDeg = 0.034,
            rotationPeriodHours = 1_407.6,
            bondAlbedo = 0.088,
            brightness = 0.95,
            appearance =
                rockyAppearance(
                    seed = derivedSeed(seed, index),
                    preset = PlanetPreset.DESERT,
                    palette =
                        listOf(
                            srgb(28, 26, 24),
                            srgb(58, 54, 50),
                            srgb(96, 90, 82),
                            srgb(138, 130, 118),
                            srgb(188, 180, 168),
                        ),
                    seaLevel = 0.01,
                    continentScale = 2.25,
                    continentWarp = 1.15,
                    ridgeStrength = 0.95,
                    cloudCoverage = 0.0,
                    cloudScale = 0.0,
                    cloudColor = LinearColor.WHITE,
                    subsurface = 0.0,
                    atmosphereColor = srgb(190, 202, 220),
                    atmosphereStrength = 0.04,
                    atmosphereRimPower = 5.0,
                ),
        )

    private fun venus(seed: Long, index: Int) =
        PlanetBody(
            id = "venus",
            displayName = "金星",
            kind = SolarBodyKind.TERRESTRIAL,
            radiusKm = 6_051.8,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 0.72333566,
                    eccentricity = 0.00677672,
                    inclinationDeg = 3.39467605,
                    meanLongitudeDeg = 181.97909950,
                    longitudeOfPerihelionDeg = 131.60246718,
                    longitudeOfAscendingNodeDeg = 76.67984255,
                    semiMajorAxisRateAuPerCentury = 0.00000390,
                    eccentricityRatePerCentury = -0.00004107,
                    inclinationRateDegPerCentury = -0.00078890,
                    meanLongitudeRateDegPerCentury = 58_517.81538729,
                    longitudeOfPerihelionRateDegPerCentury = 0.00268329,
                    longitudeOfAscendingNodeRateDegPerCentury = -0.27769418,
                ),
            poleRightAscensionDeg = 272.76,
            poleDeclinationDeg = 67.16,
            axialTiltDeg = 177.4,
            rotationPeriodHours = -5_832.5,
            bondAlbedo = 0.76,
            brightness = 1.25,
            appearance =
                rockyAppearance(
                    seed = derivedSeed(seed, index),
                    preset = PlanetPreset.DESERT,
                    palette =
                        listOf(
                            srgb(120, 92, 40),
                            srgb(178, 142, 72),
                            srgb(214, 180, 110),
                            srgb(232, 204, 148),
                            srgb(246, 228, 190),
                        ),
                    seaLevel = 0.0,
                    continentScale = 2.7,
                    continentWarp = 0.7,
                    ridgeStrength = 0.15,
                    // 金星的真实表面被硫酸云完全遮住：云量接近 1，云色偏黄。
                    cloudCoverage = 0.94,
                    cloudScale = 1.4,
                    cloudColor = srgb(240, 216, 164),
                    subsurface = 0.0,
                    atmosphereColor = srgb(255, 226, 170),
                    atmosphereStrength = 1.15,
                    atmosphereRimPower = 2.6,
                ),
        )

    private fun earth(seed: Long, index: Int) =
        PlanetBody(
            id = "earth",
            displayName = "地球",
            kind = SolarBodyKind.TERRESTRIAL,
            radiusKm = 6_371.0,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 1.00000261,
                    eccentricity = 0.01671123,
                    inclinationDeg = -0.00001531,
                    meanLongitudeDeg = 100.46457166,
                    longitudeOfPerihelionDeg = 102.93768193,
                    longitudeOfAscendingNodeDeg = 0.0,
                    semiMajorAxisRateAuPerCentury = 0.00000562,
                    eccentricityRatePerCentury = -0.00004392,
                    inclinationRateDegPerCentury = -0.01294668,
                    meanLongitudeRateDegPerCentury = 35_999.37244981,
                    longitudeOfPerihelionRateDegPerCentury = 0.32327364,
                    longitudeOfAscendingNodeRateDegPerCentury = 0.0,
                ),
            poleRightAscensionDeg = 0.0,
            poleDeclinationDeg = 90.0,
            axialTiltDeg = 23.44,
            rotationPeriodHours = 23.9345,
            bondAlbedo = 0.306,
            brightness = 1.0,
            appearance =
                rockyAppearance(
                    seed = derivedSeed(seed, index),
                    preset = PlanetPreset.EARTHLIKE,
                    palette =
                        listOf(
                            srgb(6, 22, 56),
                            srgb(20, 74, 120),
                            srgb(36, 92, 52),
                            srgb(106, 94, 64),
                            srgb(232, 238, 244),
                        ),
                    seaLevel = 0.46,
                    continentScale = 1.55,
                    continentWarp = 0.85,
                    ridgeStrength = 0.45,
                    // 0.50：42% 时云层实际盖住了大半张脸，地球会变成白球。
                    cloudCoverage = 0.50,
                    cloudScale = 2.35,
                    cloudColor = LinearColor(0.92, 0.95, 1.0),
                    subsurface = 0.25,
                    atmosphereColor = srgb(96, 158, 255),
                    atmosphereStrength = 1.0,
                    atmosphereRimPower = 3.1,
                ),
        )

    private fun mars(seed: Long, index: Int) =
        PlanetBody(
            id = "mars",
            displayName = "火星",
            kind = SolarBodyKind.TERRESTRIAL,
            radiusKm = 3_389.5,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 1.52371034,
                    eccentricity = 0.09339410,
                    inclinationDeg = 1.84969142,
                    meanLongitudeDeg = -4.55343205,
                    longitudeOfPerihelionDeg = -23.94362959,
                    longitudeOfAscendingNodeDeg = 49.55953891,
                    semiMajorAxisRateAuPerCentury = 0.00001847,
                    eccentricityRatePerCentury = -0.00007882,
                    inclinationRateDegPerCentury = -0.00813131,
                    meanLongitudeRateDegPerCentury = 19_140.30268499,
                    longitudeOfPerihelionRateDegPerCentury = 0.44441088,
                    longitudeOfAscendingNodeRateDegPerCentury = -0.29257343,
                ),
            poleRightAscensionDeg = 317.68,
            poleDeclinationDeg = 52.89,
            axialTiltDeg = 25.19,
            rotationPeriodHours = 24.6229,
            bondAlbedo = 0.250,
            brightness = 1.05,
            appearance =
                rockyAppearance(
                    seed = derivedSeed(seed, index),
                    preset = PlanetPreset.DESERT,
                    palette =
                        listOf(
                            srgb(44, 22, 14),
                            srgb(92, 42, 22),
                            srgb(150, 72, 38),
                            srgb(190, 116, 74),
                            srgb(226, 200, 176),
                        ),
                    seaLevel = 0.22,
                    continentScale = 1.9,
                    continentWarp = 1.25,
                    ridgeStrength = 0.7,
                    cloudCoverage = 0.07,
                    cloudScale = 3.4,
                    cloudColor = srgb(238, 228, 214),
                    subsurface = 0.0,
                    atmosphereColor = srgb(255, 170, 120),
                    atmosphereStrength = 0.3,
                    atmosphereRimPower = 4.2,
                ),
        )

    private fun jupiter(seed: Long, index: Int) =
        PlanetBody(
            id = "jupiter",
            displayName = "木星",
            kind = SolarBodyKind.GAS_GIANT,
            radiusKm = 69_911.0,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 5.20288700,
                    eccentricity = 0.04838624,
                    inclinationDeg = 1.30439695,
                    meanLongitudeDeg = 34.39644051,
                    longitudeOfPerihelionDeg = 14.72847983,
                    longitudeOfAscendingNodeDeg = 100.47390909,
                    semiMajorAxisRateAuPerCentury = -0.00011607,
                    eccentricityRatePerCentury = -0.00013253,
                    inclinationRateDegPerCentury = -0.00183714,
                    meanLongitudeRateDegPerCentury = 3_034.74612775,
                    longitudeOfPerihelionRateDegPerCentury = 0.21252668,
                    longitudeOfAscendingNodeRateDegPerCentury = 0.20469106,
                ),
            poleRightAscensionDeg = 268.06,
            poleDeclinationDeg = 64.50,
            axialTiltDeg = 3.13,
            rotationPeriodHours = 9.925,
            bondAlbedo = 0.503,
            brightness = 1.1,
            appearance =
                gasAppearance(
                    seed = derivedSeed(seed, index),
                    palette =
                        listOf(
                            srgb(110, 78, 56),
                            srgb(190, 152, 112),
                            srgb(240, 222, 190),
                            srgb(188, 86, 56),
                        ),
                    bandFrequency = 7.2,
                    bandTurbulence = 1.4,
                    stormStrength = 0.55,
                    atmosphereColor = srgb(255, 214, 176),
                    atmosphereStrength = 0.7,
                    atmosphereRimPower = 3.8,
                ),
        )

    private fun saturn(seed: Long, index: Int) =
        PlanetBody(
            id = "saturn",
            displayName = "土星",
            kind = SolarBodyKind.GAS_GIANT,
            radiusKm = 58_232.0,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 9.53667594,
                    eccentricity = 0.05386179,
                    inclinationDeg = 2.48599187,
                    meanLongitudeDeg = 49.95424423,
                    longitudeOfPerihelionDeg = 92.59887831,
                    longitudeOfAscendingNodeDeg = 113.66242448,
                    semiMajorAxisRateAuPerCentury = -0.00125060,
                    eccentricityRatePerCentury = -0.00050991,
                    inclinationRateDegPerCentury = 0.00193609,
                    meanLongitudeRateDegPerCentury = 1_222.49362201,
                    longitudeOfPerihelionRateDegPerCentury = -0.41897216,
                    longitudeOfAscendingNodeRateDegPerCentury = -0.28867794,
                ),
            poleRightAscensionDeg = 40.59,
            poleDeclinationDeg = 83.54,
            axialTiltDeg = 26.73,
            rotationPeriodHours = 10.656,
            bondAlbedo = 0.342,
            brightness = 1.05,
            appearance =
                gasAppearance(
                    seed = derivedSeed(seed, index),
                    palette =
                        listOf(
                            srgb(150, 122, 82),
                            srgb(206, 180, 134),
                            srgb(246, 230, 196),
                            srgb(212, 172, 116),
                        ),
                    bandFrequency = 5.6,
                    bandTurbulence = 0.9,
                    stormStrength = 0.12,
                    atmosphereColor = srgb(255, 226, 180),
                    atmosphereStrength = 0.55,
                    atmosphereRimPower = 4.0,
                ),
            rings = saturnRings(seed + DERIVED_SEED_STEP * 5),
        )

    private fun uranus(seed: Long, index: Int) =
        PlanetBody(
            id = "uranus",
            displayName = "天王星",
            kind = SolarBodyKind.ICE_GIANT,
            radiusKm = 25_362.0,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 19.18916464,
                    eccentricity = 0.04725744,
                    inclinationDeg = 0.77263783,
                    meanLongitudeDeg = 313.23810451,
                    longitudeOfPerihelionDeg = 170.95427630,
                    longitudeOfAscendingNodeDeg = 74.01692503,
                    semiMajorAxisRateAuPerCentury = -0.00196176,
                    eccentricityRatePerCentury = -0.00004397,
                    inclinationRateDegPerCentury = -0.00242939,
                    meanLongitudeRateDegPerCentury = 428.48202785,
                    longitudeOfPerihelionRateDegPerCentury = 0.40805281,
                    longitudeOfAscendingNodeRateDegPerCentury = 0.04240589,
                ),
            poleRightAscensionDeg = 257.31,
            poleDeclinationDeg = -15.18,
            axialTiltDeg = 97.77,
            rotationPeriodHours = -17.24,
            bondAlbedo = 0.300,
            brightness = 1.15,
            appearance =
                gasAppearance(
                    seed = derivedSeed(seed, index),
                    palette =
                        listOf(
                            srgb(64, 124, 140),
                            srgb(118, 186, 198),
                            srgb(176, 224, 226),
                            srgb(92, 158, 172),
                        ),
                    bandFrequency = 2.8,
                    bandTurbulence = 0.55,
                    stormStrength = 0.08,
                    atmosphereColor = srgb(150, 230, 240),
                    atmosphereStrength = 0.95,
                    atmosphereRimPower = 3.2,
                ),
            rings = uranusRings(seed + DERIVED_SEED_STEP * 6),
        )

    private fun neptune(seed: Long, index: Int) =
        PlanetBody(
            id = "neptune",
            displayName = "海王星",
            kind = SolarBodyKind.ICE_GIANT,
            radiusKm = 24_622.0,
            elements =
                KeplerianElements(
                    semiMajorAxisAu = 30.06992276,
                    eccentricity = 0.00859048,
                    inclinationDeg = 1.77004347,
                    meanLongitudeDeg = -55.12002969,
                    longitudeOfPerihelionDeg = 44.96476227,
                    longitudeOfAscendingNodeDeg = 131.78422574,
                    semiMajorAxisRateAuPerCentury = 0.00026291,
                    eccentricityRatePerCentury = 0.00005105,
                    inclinationRateDegPerCentury = 0.00035372,
                    meanLongitudeRateDegPerCentury = 218.45945325,
                    longitudeOfPerihelionRateDegPerCentury = -0.32241464,
                    longitudeOfAscendingNodeRateDegPerCentury = -0.00508664,
                ),
            poleRightAscensionDeg = 299.36,
            poleDeclinationDeg = 43.46,
            axialTiltDeg = 28.32,
            rotationPeriodHours = 16.11,
            bondAlbedo = 0.290,
            brightness = 1.1,
            appearance =
                gasAppearance(
                    seed = derivedSeed(seed, index),
                    palette =
                        listOf(
                            srgb(18, 44, 110),
                            srgb(42, 84, 170),
                            srgb(88, 140, 214),
                            srgb(24, 52, 128),
                        ),
                    bandFrequency = 3.2,
                    bandTurbulence = 0.85,
                    stormStrength = 0.22,
                    atmosphereColor = srgb(90, 150, 255),
                    atmosphereStrength = 1.1,
                    atmosphereRimPower = 3.0,
                ),
        )

    private fun pluto(seed: Long, index: Int) =
        PlanetBody(
            id = "pluto",
            displayName = "冥王星",
            kind = SolarBodyKind.DWARF_PLANET,
            radiusKm = 1_188.3,
            elements =
                // NASA Pluto Fact Sheet 的平均根数；变化率取 0：预研只覆盖近现代静帧。
                KeplerianElements(
                    semiMajorAxisAu = 39.48211675,
                    eccentricity = 0.24882730,
                    inclinationDeg = 17.14001206,
                    meanLongitudeDeg = 238.92903833,
                    longitudeOfPerihelionDeg = 224.06891629,
                    longitudeOfAscendingNodeDeg = 110.30393684,
                    semiMajorAxisRateAuPerCentury = 0.0,
                    eccentricityRatePerCentury = 0.0,
                    inclinationRateDegPerCentury = 0.0,
                    meanLongitudeRateDegPerCentury = 0.0,
                    longitudeOfPerihelionRateDegPerCentury = 0.0,
                    longitudeOfAscendingNodeRateDegPerCentury = 0.0,
                ),
            poleRightAscensionDeg = 132.99,
            poleDeclinationDeg = -6.16,
            axialTiltDeg = 122.53,
            rotationPeriodHours = -153.2928,
            bondAlbedo = 0.5,
            brightness = 0.95,
            appearance =
                iceAppearance(
                    seed = derivedSeed(seed, index),
                    palette =
                        listOf(
                            srgb(40, 32, 30),
                            srgb(96, 70, 58),
                            srgb(160, 132, 112),
                            srgb(206, 188, 168),
                            srgb(242, 238, 230),
                        ),
                    seaLevel = 0.18,
                    continentScale = 2.0,
                    continentWarp = 0.9,
                    ridgeStrength = 0.8,
                    cloudCoverage = 0.0,
                    cloudScale = 0.0,
                    cloudColor = LinearColor.WHITE,
                    subsurface = 0.15,
                    atmosphereColor = srgb(180, 200, 230),
                    atmosphereStrength = 0.12,
                    atmosphereRimPower = 4.5,
                ),
        )

    // ────────────────────────────── 数据：小天体带 ──────────────────────────────

    /** 主小行星带：2.1–3.3 AU，约 900 个确定性撒点。 */
    private val AsteroidBelt =
        BeltSpec(
            id = "asteroid-belt",
            displayName = "小行星带",
            innerAu = 2.1,
            outerAu = 3.3,
            bodyCount = 900,
            verticalThicknessAu = 0.22,
            meanEccentricity = 0.08,
            color = srgb(150, 132, 112),
        )

    /** 柯伊伯带：30–48 AU，更暗更稀，用来给画面外缘一点结构。 */
    private val KuiperBelt =
        BeltSpec(
            id = "kuiper-belt",
            displayName = "柯伊伯带",
            innerAu = 30.0,
            outerAu = 48.0,
            bodyCount = 1_400,
            verticalThicknessAu = 1.6,
            meanEccentricity = 0.06,
            color = srgb(110, 128, 150),
        )

    // ────────────────────────────── 环系 ──────────────────────────────

    /** 土星环：D / C / B / 卡西尼缝 / A / F，半径与光学厚度按 NASA 环表。 */
    private fun saturnRings(seed: Long) =
        RingSystemSpec(
            bands =
                listOf(
                    RingBand(66_900.0, 74_510.0, 0.0001, 0.05, "D 环"),
                    RingBand(74_658.0, 91_975.0, 0.20, 0.25, "C 环"),
                    RingBand(91_975.0, 117_507.0, 1.20, 0.55, "B 环"),
                    RingBand(117_507.0, 122_340.0, 0.05, 0.30, "卡西尼缝"),
                    RingBand(122_340.0, 136_780.0, 0.60, 0.50, "A 环"),
                    RingBand(139_800.0, 139_900.0, 0.10, 0.60, "F 环"),
                ),
            baseColor = srgb(232, 216, 186),
            seed = seed,
        )

    /**
     * 天王星环：ε/δ/γ/η/β/α 等窄环，数据取 NASA Uranus Fact Sheet 的量级。
     *
     * 窄环在太阳系全景里只有亚像素宽，基本是"一条暗线"—— 这是真实尺度，
     * 不要为了好看把它加宽（细节视图里才需要）。
     */
    private fun uranusRings(seed: Long) =
        RingSystemSpec(
            bands =
                listOf(
                    RingBand(41_837.0, 41_940.0, 0.30, 0.15, "6 号环"),
                    RingBand(42_234.0, 42_330.0, 0.30, 0.15, "5 号环"),
                    RingBand(42_571.0, 42_670.0, 0.30, 0.15, "4 号环"),
                    RingBand(44_718.0, 44_820.0, 0.40, 0.18, "α 环"),
                    RingBand(45_661.0, 45_760.0, 0.40, 0.18, "β 环"),
                    RingBand(47_175.0, 47_280.0, 0.35, 0.16, "η 环"),
                    RingBand(47_627.0, 47_730.0, 0.45, 0.18, "γ 环"),
                    RingBand(48_300.0, 48_400.0, 0.50, 0.20, "δ 环"),
                    RingBand(51_149.0, 51_250.0, 0.60, 0.22, "ε 环"),
                ),
            baseColor = srgb(150, 170, 185),
            seed = seed,
        )

    // ────────────────────────────── 外观配方 ──────────────────────────────

    /** 派生种子：同一 `seed` 下每个天体的纹理互不相关，但同 seed 可复现。 */
    private fun derivedSeed(seed: Long, index: Int): Long = seed + DERIVED_SEED_STEP * index

    private fun rockyAppearance(
        seed: Long,
        preset: PlanetPreset,
        palette: List<LinearColor>,
        seaLevel: Double,
        continentScale: Double,
        continentWarp: Double,
        ridgeStrength: Double,
        cloudCoverage: Double,
        cloudScale: Double,
        cloudColor: LinearColor,
        subsurface: Double,
        atmosphereColor: LinearColor,
        atmosphereStrength: Double,
        atmosphereRimPower: Double,
    ) = PlanetAppearance(
        preset = preset,
        seed = seed,
        kind = SurfaceKind.ROCKY,
        palette = palette,
        seaLevel = seaLevel,
        continentScale = continentScale,
        continentWarp = continentWarp,
        ridgeStrength = ridgeStrength,
        bandFrequency = 0.0,
        bandTurbulence = 0.0,
        stormStrength = 0.0,
        cloudCoverage = cloudCoverage,
        cloudScale = cloudScale,
        cloudColor = cloudColor,
        subsurface = subsurface,
        atmosphere = AtmosphereSpec(atmosphereColor, atmosphereStrength, atmosphereRimPower),
        light = CATALOG_LIGHT,
    )

    private fun gasAppearance(
        seed: Long,
        palette: List<LinearColor>,
        bandFrequency: Double,
        bandTurbulence: Double,
        stormStrength: Double,
        atmosphereColor: LinearColor,
        atmosphereStrength: Double,
        atmosphereRimPower: Double,
    ) = PlanetAppearance(
        preset = PlanetPreset.GAS_GIANT,
        seed = seed,
        kind = SurfaceKind.GAS,
        palette = palette,
        seaLevel = 0.0,
        continentScale = 0.0,
        continentWarp = 0.0,
        ridgeStrength = 0.0,
        bandFrequency = bandFrequency,
        bandTurbulence = bandTurbulence,
        stormStrength = stormStrength,
        cloudCoverage = 0.0,
        cloudScale = 0.0,
        cloudColor = LinearColor.WHITE,
        subsurface = 0.0,
        atmosphere = AtmosphereSpec(atmosphereColor, atmosphereStrength, atmosphereRimPower),
        light = CATALOG_LIGHT,
    )

    private fun iceAppearance(
        seed: Long,
        palette: List<LinearColor>,
        seaLevel: Double,
        continentScale: Double,
        continentWarp: Double,
        ridgeStrength: Double,
        cloudCoverage: Double,
        cloudScale: Double,
        cloudColor: LinearColor,
        subsurface: Double,
        atmosphereColor: LinearColor,
        atmosphereStrength: Double,
        atmosphereRimPower: Double,
    ) = PlanetAppearance(
        preset = PlanetPreset.ICE,
        seed = seed,
        kind = SurfaceKind.ICE,
        palette = palette,
        seaLevel = seaLevel,
        continentScale = continentScale,
        continentWarp = continentWarp,
        ridgeStrength = ridgeStrength,
        bandFrequency = 0.0,
        bandTurbulence = 0.0,
        stormStrength = 0.0,
        cloudCoverage = cloudCoverage,
        cloudScale = cloudScale,
        cloudColor = cloudColor,
        subsurface = subsurface,
        atmosphere = AtmosphereSpec(atmosphereColor, atmosphereStrength, atmosphereRimPower),
        light = CATALOG_LIGHT,
    )

    /** 8 位 sRGB 取色（转线性），便于把公开资料里的色号直接写进表。 */
    private fun srgb(red: Int, green: Int, blue: Int): LinearColor = LinearColor.fromSrgb255(red, green, blue)
}
