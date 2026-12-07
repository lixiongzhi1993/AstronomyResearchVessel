package com.spacetraveler.universe

import com.spacetraveler.celestial.photometry.StellarConstants
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 行星：「半径 → 质量 → 表面重力」与「轨道 → 温度」的纯函数集合。
 *
 * ## 来源（全部是公开文献，不是逆向任何商业软件）
 *
 * | 关系 | 来源 |
 * | --- | --- |
 * | 半径 → 质量 | Chen & Kipping (2017), ApJ 834, 17, Table 2 的四段幂律 |
 * | 表面重力 | 重力定义式 `g = GM/R²`，用地球单位归一 |
 * | 平衡温度 | 标准式 `Teq = Teff·√(R★/(2a))·(1−A)^0.25` |
 * | 雪线 | 太阳系的 2.7 AU 按 `√L` 缩放 |
 * | 宜居带 | Kasting et al. (1993) 的保守式 `[0.95, 1.37]·√L` |
 *
 * 参数表与算好的核验值见 `docs/design/celestial-generation-params.md` §2。
 *
 * ## 一条不能绕过的边界
 *
 * 半径 → 质量的第三段斜率是**负的**，所以 `11.1 ≤ Rp < 14.3 R⊕` 这个区间里
 * **一个半径对应多个质量**（官方文档明确说不要反查）。气巨必须走
 * [sampleGiantMassEarth] 单独抽质量，不要硬套公式。
 */
object PlanetModel {

    /**
     * 太阳半径折合天文单位。`1 R☉ = 0.00465047 AU`。
     *
     * 别名：数值由 `StellarConstants.SUN_RADIUS_IN_AU` 持有（观测侧与地表也要读）。
     */
    const val SUN_RADIUS_IN_AU = StellarConstants.SUN_RADIUS_IN_AU

    /** 太阳半径折合地球半径。用于把恒星与行星的半径放进同一张表。 */
    const val SUN_RADIUS_IN_EARTH_RADII = 109.2

    /**
     * 太阳质量折合地球质量。`1 M☉ = 332 946 M⊕`。
     *
     * 只用于"把恒星与行星的质量放进同一张表"（`BodySummary`），不参与生成：
     * 恒星质量始终以太阳质量为单位，避免 1e5 量级的数字进随机流。
     */
    const val SUN_MASS_IN_EARTH_MASSES = 332_946.0

    /** 太阳系雪线的标定值（AU）。真实雪线有 2–3 AU 的估计区间，取中值。 */
    const val SUN_SNOW_LINE_AU = 2.7

    /** 宜居带内边界系数（× √(L/L☉)）。Kasting 1993 的"最近可居住"近似。 */
    const val HABITABLE_ZONE_INNER_FACTOR = 0.95

    /** 宜居带外边界系数（× √(L/L☉)）。 */
    const val HABITABLE_ZONE_OUTER_FACTOR = 1.37

    /** 默认反照率：岩质行星 0.3（地球约 0.31）。 */
    const val ALBEDO_ROCKY = 0.30

    /** 气态巨行星反照率 0.5（云顶反射率高，木星约 0.5）。 */
    const val ALBEDO_GAS_GIANT = 0.50

    /** 冰质行星反照率 0.6（冰面反射率高）。 */
    const val ALBEDO_ICY = 0.60

    /** 木星质量折合地球质量。`1 M_J = 317.8 M⊕`。 */
    const val JUPITER_MASS_EARTH = 317.8

    /**
     * 褐矮星边界（木星质量）。13 M_J 以上就该点燃氘了，不再是行星。
     * 气巨的质量抽样上限取这个值。
     */
    const val BROWN_DWARF_LIMIT_JUPITER = 13.0

    /**
     * 气巨质量抽样下限（木星质量）。
     * 0.3 M_J 约等于土星（0.299），再轻的"气巨"在大气上就保不住了。
     */
    const val MIN_GIANT_MASS_JUPITER = 0.3

    /**
     * Chen & Kipping (2017) 的四段常数。
     *
     * 表里的形式是 `log10(R/R⊕) = C + S·log10(M/M⊕)`（质量推半径），
     * 这里反着用（半径推质量），所以只保留能反查的三段。
     */
    private val MASS_RADIUS_SEGMENTS =
        listOf(
            MassRadiusSegment(maxRadiusEarth = 1.23, constant = 0.00346, slope = 0.2790),
            MassRadiusSegment(maxRadiusEarth = 11.1, constant = -0.0925, slope = 0.589),
            // 11.1–14.3 是退化区，故意不列；14.3 以上恢复可反查
            MassRadiusSegment(maxRadiusEarth = Double.MAX_VALUE, constant = -2.85, slope = 0.881),
        )

    /** 退化区的下界（地球半径）。 */
    const val DEGENERATE_RADIUS_MIN_EARTH = 11.1

    /** 退化区的上界（地球半径）。 */
    const val DEGENERATE_RADIUS_MAX_EARTH = 14.3

    /**
     * 半径 → 质量（地球质量）。
     *
     * @param radiusEarth 行星半径（地球半径），必须 > 0
     * @return 质量（地球质量）；落在 `[11.1, 14.3) R⊕` 的退化区时返回 `null`
     *   （半径不唯一确定质量，调用方应改用 [sampleGiantMassEarth]）
     */
    fun massEarthFromRadiusOrNull(radiusEarth: Double): Double? {
        if (radiusEarth <= 0.0) return null
        if (radiusEarth >= DEGENERATE_RADIUS_MIN_EARTH &&
            radiusEarth < DEGENERATE_RADIUS_MAX_EARTH
        ) {
            return null
        }
        val segment =
            MASS_RADIUS_SEGMENTS.firstOrNull { radiusEarth < it.maxRadiusEarth }
                ?: return null
        val logRadius = log10(radiusEarth)
        val logMass = (logRadius - segment.constant) / segment.slope
        return 10.0.pow(logMass)
    }

    /**
     * 表面重力，单位是"地球重力"。
     *
     * `g/g⊕ = (M/M⊕) / (R/R⊕)²`
     *
     * @param massEarth 质量（地球质量），必须 > 0
     * @param radiusEarth 半径（地球半径），必须 > 0
     * @return 重力（地球重力 g）；入参非法时返回 0
     */
    fun surfaceGravityG(massEarth: Double, radiusEarth: Double): Double {
        if (massEarth <= 0.0 || radiusEarth <= 0.0) return 0.0
        return massEarth / (radiusEarth * radiusEarth)
    }

    /**
     * 行星平衡温度（K）。
     *
     * `Teq = Teff · √(R★/(2a)) · (1 − A)^0.25`，其中恒星半径与轨道半径都换算成 AU。
     *
     * 这是**平衡温度**，不是表面温度：没有温室效应、没有自转、没有大气环流。
     * 地表层的群系判定以它为基础，需要时再加一个温室增量。
     *
     * @param starTemperatureK 恒星有效温度（K）
     * @param starRadiusSolar 恒星半径（太阳半径）
     * @param semiMajorAxisAu 轨道半长轴（AU），必须 > 0
     * @param albedo 反照率（0–1）
     * @return 平衡温度（K）；入参非法时返回 0
     */
    fun equilibriumTemperatureK(
        starTemperatureK: Double,
        starRadiusSolar: Double,
        semiMajorAxisAu: Double,
        albedo: Double,
    ): Double {
        if (starTemperatureK <= 0.0 || starRadiusSolar <= 0.0 || semiMajorAxisAu <= 0.0) return 0.0
        val starRadiusAu = starRadiusSolar * SUN_RADIUS_IN_AU
        val geometric = sqrt(starRadiusAu / (2.0 * semiMajorAxisAu))
        val absorption = (1.0 - albedo.coerceIn(0.0, 0.99)).pow(0.25)
        return starTemperatureK * geometric * absorption
    }

    /**
     * 雪线（AU）：`2.7 AU · √(L/L☉)`。
     *
     * 这是"水冰能凝结"的距离，用来划分"内侧只能形成岩石行星 / 外侧才能保住气壳"。
     *
     * @param luminositySolar 恒星光度（太阳光度）；非正数返回 0
     */
    fun snowLineAu(luminositySolar: Double): Double {
        if (luminositySolar <= 0.0) return 0.0
        return SUN_SNOW_LINE_AU * sqrt(luminositySolar)
    }

    /**
     * 宜居带内边界（AU）：`0.95 · √(L/L☉)`。
     *
     * @param luminositySolar 恒星光度（太阳光度）
     */
    fun habitableZoneInnerAu(luminositySolar: Double): Double {
        if (luminositySolar <= 0.0) return 0.0
        return HABITABLE_ZONE_INNER_FACTOR * sqrt(luminositySolar)
    }

    /**
     * 宜居带外边界（AU）：`1.37 · √(L/L☉)`。
     *
     * @param luminositySolar 恒星光度（太阳光度）
     */
    fun habitableZoneOuterAu(luminositySolar: Double): Double {
        if (luminositySolar <= 0.0) return 0.0
        return HABITABLE_ZONE_OUTER_FACTOR * sqrt(luminositySolar)
    }

    /**
     * 抽一个气态巨行星的质量（地球质量）。
     *
     * 为什么不用 Chen & Kipping 反查：气巨的半径对质量几乎不敏感（第三段斜率是负的），
     * 一个半径对应一串质量。所以**质量单独抽**，半径仍由半径档决定。
     *
     * 0.3–13 M_J 对数均匀：下限约土星，上限是褐矮星边界。
     *
     * @param random 已播种的随机源（按 1 次调用消耗）
     */
    internal fun sampleGiantMassEarth(random: SplitMix64): Double {
        val logMin = log10(MIN_GIANT_MASS_JUPITER)
        val logMax = log10(BROWN_DWARF_LIMIT_JUPITER)
        val jupiterMass = 10.0.pow(logMin + random.nextDouble() * (logMax - logMin))
        return jupiterMass * JUPITER_MASS_EARTH
    }

    /**
     * Chen & Kipping 的一段：`[0, maxRadiusEarth)` 内 `log R = C + S·log M`。
     *
     * @param maxRadiusEarth 该段半径上界（地球半径，不含）
     * @param constant C（log10 单位）
     * @param slope S
     */
    private class MassRadiusSegment(
        val maxRadiusEarth: Double,
        val constant: Double,
        val slope: Double,
    )
}
