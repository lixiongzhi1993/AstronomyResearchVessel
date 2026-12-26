package com.spacetraveler.universe

import com.spacetraveler.planet.SurfaceClimateRules
import com.spacetraveler.planet.LimbScattering
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.planet.SurfaceIdentity
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceStyle
import kotlin.math.roundToInt

/**
 * 外观配方 v2。身份只认固定路径，外观只认资料及物理量。两个分支互不读对方的输出。
 * 光谱档按默认星表的普通恒星数冻结。扩表、访问顺序、显示名及设备设置都不参与。
 */
object PlanetSurfaceRules {
    /**
     * 当前观察尺度可见的气层。已知天体认目录路径。无资料时用 gR（逃逸速度平方）
     * 与 T²（辐照平方根的近似）比较。阈值是渲染规则，不代表实测气压或大气组成。
     */
    fun scatteringOf(p: Planet): LimbScattering {
        val surface = p.surface
        if (surface?.origin == SurfaceOrigin.CATALOG) {
            when (surface.bodyId) {
                "Sol/planet/mercury" -> return LimbScattering.NONE
                "Sol/planet/earth" -> return LimbScattering.CLEAR
                "Sol/planet/mars" -> return LimbScattering.DUST
                "Sol/planet/venus" -> return LimbScattering.CLOUD
            }
        }
        when (p.kind) {
            PlanetKind.DWARF_PLANET -> return LimbScattering.NONE
            PlanetKind.ICE_GIANT -> return LimbScattering.METHANE
            PlanetKind.GAS_GIANT -> return LimbScattering.HYDROGEN
            else -> Unit
        }
        val style = surface?.style
        val t = p.equilibriumTemperatureK.coerceAtLeast(1.0)
        val binding = p.surfaceGravityG * p.radiusEarth
        // 云顶和海洋配方已假设有大气。保留既有海岸及着陆语义。
        if (style == SurfaceStyle.C1) return LimbScattering.CLOUD
        if (style == SurfaceStyle.O3) return LimbScattering.HAZE
        if (style == SurfaceStyle.O1 || style == SurfaceStyle.O2) return LimbScattering.CLEAR
        if (style?.regime == SurfaceRegime.MOLTEN) {
            return if (binding >= 0.8 && t >= 1700.0) LimbScattering.VAPOUR else LimbScattering.NONE
        }
        if (binding < 0.18 || binding < 0.22 * (t / 255.0) * (t / 255.0) ||
            (t < 80.0 && binding < 0.9)
        ) return LimbScattering.NONE
        if (t < 245.0) return LimbScattering.FROST
        return if (t < 360.0) LimbScattering.CLEAR else LimbScattering.DUST
    }

    /** 星表中直接指定的外观优先。目录键跟随记录，不能用译名或列表中的当前位置。 */
    fun catalog(bodyId: String, style: SurfaceStyle, legacySeed: Long): SurfaceIdentity =
        SurfaceIdentity(bodyId, style, SurfaceOrigin.CATALOG, legacySeed)

    /** 程序行星用原始轨道槽位（从零开始），不使用筛选或排序后的展示序号。 */
    fun resolve(
        systemId: String,
        orbitIndex: Int,
        host: StarClass,
        center: SystemCenterKind,
        planet: Planet,
    ): SurfaceIdentity {
        planet.surface?.takeIf { it.origin == SurfaceOrigin.CATALOG }?.let { return it }
        require(orbitIndex >= 0)
        val spectrum = host.takeIf { center == SystemCenterKind.STAR }
        val style = infer(planet, spectrum)
        // v1 固定名称的 JVM 散列仅用于还原原有地形与高清文件路径。
        val legacySeed = "$systemId ${'b' + orbitIndex}".hashCode().toLong()
        return SurfaceIdentity("$systemId/planet/$orbitIndex", style, SurfaceOrigin.INFERRED, legacySeed)
    }

    /**
     * 温度取整 K，半径按千分之一地球半径、周期按天量化。先区分气体与固体，再限制热区间。
     * 恒星光谱只用于调窄或放宽少见形态的适用范围，不能用来断言行星金属含量。
     * 致密天体不继承前身星的光谱。所有门槛都是可复算的视觉约定。
     */
    private fun infer(p: Planet, host: StarClass?): SurfaceStyle {
        val k = p.equilibriumTemperatureK.toInt()
        val r = (p.radiusEarth * 1000).roundToInt()
        val days = (p.orbitalPeriodYears * 365.25).roundToInt()
        val rare = host == StarClass.A || host == StarClass.B || host == StarClass.O
        val exceptional = host == StarClass.B || host == StarClass.O
        val intermediate = host == StarClass.F || host == StarClass.G
        if (p.kind == PlanetKind.GAS_GIANT || p.kind == PlanetKind.ICE_GIANT) {
            return when {
                k >= 1650 -> SurfaceStyle.G6
                k >= 1050 && (rare || k >= 1250) -> SurfaceStyle.G5
                p.kind == PlanetKind.ICE_GIANT -> if (r < 4000) SurfaceStyle.G1 else SurfaceStyle.G2
                r < 9500 -> SurfaceStyle.G3
                else -> SurfaceStyle.G4
            }
        }
        val air = p.kind != PlanetKind.DWARF_PLANET
        return when {
            k >= 1950 -> SurfaceStyle.L3
            k >= 1450 && days <= 10 -> SurfaceStyle.L2
            k >= 1400 -> SurfaceStyle.L1
            air && p.albedo >= SurfaceClimateRules.CLOUD_DECK_MIN_ALBEDO -> SurfaceStyle.C1
            k in 29..50 && r < 750 -> SurfaceStyle.I6
            k in 77..107 && air && r in 850..1400 -> SurfaceStyle.O3
            k in 56..162 && r < 600 -> SurfaceStyle.I4
            k in 90..244 && days <= 8 && r < 750 && host == StarClass.M -> SurfaceStyle.V1
            k in 140..244 && r < 560 -> SurfaceStyle.S1
            k in 213..244 && air && host == StarClass.M && days <= 15 && r >= 750 -> SurfaceStyle.I5
            k < 145 -> if (r < 1000) SurfaceStyle.I1 else SurfaceStyle.I3
            k < 245 -> SurfaceStyle.I2
            air && k < 360 -> if (r < 1150) SurfaceStyle.O1 else SurfaceStyle.O2
            k in 360..740 && r < 700 && exceptional -> SurfaceStyle.M2
            k in 360..740 && (rare && r < 950 || intermediate && r < 530) -> SurfaceStyle.M1
            air && k in 360..740 && r >= 1750 -> SurfaceStyle.C1
            r < 600 -> if (k < 650) SurfaceStyle.R1 else SurfaceStyle.R2
            k >= 900 -> SurfaceStyle.R5
            r >= 1200 -> SurfaceStyle.R4
            else -> SurfaceStyle.R3
        }
    }
}
