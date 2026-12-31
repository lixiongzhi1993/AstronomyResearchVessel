package com.spacetraveler.universe

import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceIdentity
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.planet.SurfaceStyle
import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 已编目的卫星。空字段表示无可靠数值，保留输入便于区分观测、估计和游戏生成量。
 * key 是不随译名改变的目录路径。长度用 km，GM 用 km³/s²，周期用日。
 */
data class MoonData(
    val key: String,
    val name: String,
    val orbitKm: Double? = null,
    val radiusKm: Double? = null,
    val gm: Double? = null,
    val periodDays: Double? = null,
    val style: SurfaceStyle? = null,
    val albedo: Double? = null,
)

/** 以行星为独立单元补全天体。所有随机抽样都在独立子流，不改变行星序列。 */
internal object MoonModel {
    /** IAU 天文单位与地球引力参数（JPL）。 */
    const val KM_PER_AU = 149_597_870.7
    private const val EARTH_GM = 398_600.436
    private const val EARTH_KM = BodyScale.EARTH_RADIUS_M / 1_000.0

    /**
     * 目录按母行星认领。空表表示已知没有，缺键才按类型决定是否生成。
     * 没有合适空间的程序行星可以没有卫星。资料中已有的卫星不经过概率筛选。
     */
    fun forSystem(
        system: PlanetarySystem,
        seed: Long,
        catalog: Map<String, List<MoonData>> = emptyMap(),
    ): List<Moon> = buildList {
        for (parent in system.planets) {
            val known = catalog[parent.name]
            val key = parent.surface?.bodyId ?: "${system.id}/planet/${parent.name}"
            val branch = celestialBodySeedOf("$key/satellites/v1") xor seed
            if (known != null) {
                for ((index, entry) in known.withIndex()) {
                    add(resolve(system, parent, entry, index, branch))
                }
                continue
            }
            // 编目以外的统计规则是游戏模型，不代表实测发生率。致密遗迹不借用前身星的光谱。
            val random = SplitMix64(branch)
            val chance = when (parent.kind) {
                PlanetKind.GAS_GIANT -> 0.91
                PlanetKind.ICE_GIANT -> 0.74
                PlanetKind.SUPER_EARTH -> 0.43
                PlanetKind.TERRESTRIAL -> 0.31
                PlanetKind.DWARF_PLANET -> 0.18
            }
            val exposure = when {
                system.centerKind.isCompact -> 0.15
                system.star == StarClass.O || system.star == StarClass.B -> 0.55
                parent.equilibriumTemperatureK > 700 -> 0.35
                else -> 1.0
            }
            if (random.nextDouble() >= chance * exposure) continue
            val slots = when (parent.kind) {
                PlanetKind.GAS_GIANT -> random.nextInt(1, 6)
                PlanetKind.ICE_GIANT -> random.nextInt(1, 4)
                else -> if (random.nextDouble() < 0.18) 2 else 1
            }
            // 圆轨道近似。内侧避开星环和流体洛希极限，外侧只用希尔球的 35%。
            val maxOrbit = outerLimitKm(system, parent)
            var orbit = innerLimitKm(parent) * (1.04 + random.nextDouble() * 0.45)
            for (index in 0 until slots) {
                if (orbit > maxOrbit) break
                add(resolve(system, parent, null, index, branch, orbit))
                orbit *= 1.85 + 0.65 * random.nextDouble()
            }
        }
    }

    /**
     * 仅用于缺测的程序轨道。取稳定区与相邻日心轨道间距的较小值。
     * 双方各用间距的 40%，中间还余 20%。有明确轨道或周期的记录直接沿用。
     */
    fun outerLimitKm(system: PlanetarySystem, parent: Planet): Double {
        val stable = 0.35 * parent.semiMajorAxisAu * KM_PER_AU *
            cbrt(parent.massEarth / (3.0 * system.centerMassSolar * PlanetModel.SUN_MASS_IN_EARTH_MASSES))
        var gap = Double.POSITIVE_INFINITY
        for (other in system.planets) {
            if (other.name != parent.name) gap = minOf(gap, kotlin.math.abs(other.semiMajorAxisAu - parent.semiMajorAxisAu))
        }
        for (other in system.companions) gap = minOf(gap, kotlin.math.abs(other.semiMajorAxisAu - parent.semiMajorAxisAu))
        return minOf(stable, 0.40 * gap * KM_PER_AU)
    }


    /** 取冰质卫星低密度值 1.4 g/cm³ 保守估算流体洛希半径，最少留 3.2 个母星半径。 */
    fun innerLimitKm(parent: Planet): Double = EARTH_KM *
        maxOf(3.2 * parent.radiusEarth, 2.44 * cbrt(parent.massEarth * 5.514 / 1.4))

    /** 按字段补全。轨道与周期可互推，质量和半径可通过类型密度互推。 */
    private fun resolve(
        system: PlanetarySystem,
        parent: Planet,
        data: MoonData?,
        index: Int,
        branch: Long,
        generatedOrbitKm: Double? = null,
    ): Moon {
        val name = data?.name ?: "${parent.name}-${VirtualDesignation.moonNumeralOf(index)}"
        val path = "${system.id}/moon/${data?.key ?: name}"
        val random = SplitMix64(celestialBodySeedOf(path) xor branch)
        val cold = parent.equilibriumTemperatureK < 175.0
        // 体密度相对地球。冰岩混合和岩质卫星分开处理。
        val icy = data?.style?.let { it.regime == SurfaceRegime.ICE } ?: cold
        val density = (if (icy) 1.7 else 3.3) / 5.514
        val radius = when {
            data?.radiusKm != null -> data.radiusKm / EARTH_KM
            data?.gm != null -> cbrt(data.gm / EARTH_GM / density)
            else -> {
                // 约束卫星的质量占比和半径占比，避免给低密度气巨星配一个类行星伴星。
                val giant = parent.kind == PlanetKind.GAS_GIANT || parent.kind == PlanetKind.ICE_GIANT
                val budget = if (giant) 0.00012 else 0.009
                minOf(parent.radiusEarth * 0.24, cbrt(parent.massEarth * budget / density)) *
                    (0.15 + 0.85 * random.nextDouble())
            }
        }
        val mass = data?.gm?.div(EARTH_GM) ?: (density * radius.pow(3))
        val gm = (parent.massEarth + mass) * EARTH_GM
        val axis = data?.orbitKm ?: generatedOrbitKm
            ?: data?.periodDays?.let { cbrt(gm * (it * 86400.0 / (2 * PI)).pow(2)) }
            ?: innerLimitKm(parent) * 1.9.pow(index) * (1.05 + random.nextDouble() * 0.3)
        val period = data?.periodDays ?: (2 * PI * sqrt(axis.pow(3) / gm) / 86400.0)
        return withSurface(system, parent, data, name, path, axis, radius, mass, period)
    }

    /**
     * 仅组装外观及派生读数，不再取随机数。将多组 Double 的求解与 Moon 构造分开，
     * 避免非混淆构建的 D8 在长方法末尾为构造参数分配重叠的宽寄存器。
     */
    private fun withSurface(
        system: PlanetarySystem, parent: Planet, data: MoonData?, name: String, path: String,
        axis: Double, radius: Double, mass: Double, period: Double,
    ): Moon {
        val cold = parent.equilibriumTemperatureK < 175.0
        val spectrum = system.star.takeUnless { system.centerKind.isCompact }
        val style = data?.style ?: when {
            parent.equilibriumTemperatureK >= 1350 -> SurfaceStyle.L1
            period < 2.0 && parent.kind == PlanetKind.GAS_GIANT && radius >= 0.12 -> SurfaceStyle.V1
            cold && radius >= 0.12 -> SurfaceStyle.I1
            cold && spectrum == StarClass.M -> SurfaceStyle.I4
            cold -> SurfaceStyle.I2
            spectrum == StarClass.O || spectrum == StarClass.B -> SurfaceStyle.M1
            parent.equilibriumTemperatureK > 650 -> SurfaceStyle.R5
            radius < 0.08 -> SurfaceStyle.R2
            else -> SurfaceStyle.R1
        }
        val albedo = data?.albedo ?: when {
            style.regime == SurfaceRegime.ICE -> 0.52
            style == SurfaceStyle.V1 -> 0.55
            style == SurfaceStyle.O3 -> 0.27
            style == SurfaceStyle.R2 -> 0.08
            else -> 0.18
        }
        val identity = SurfaceIdentity(
            path, style, if (data?.style == null) SurfaceOrigin.INFERRED else SurfaceOrigin.CATALOG,
            celestialBodySeedOf("${system.id}/moon/$name"),
        )
        return Moon(
            name, parent.name, axis / KM_PER_AU, radius, mass, albedo, period,
            PlanetModel.surfaceGravityG(mass, radius),
            PlanetModel.equilibriumTemperatureK(system.centerTemperatureK, system.centerRadiusSolar, parent.semiMajorAxisAu, albedo),
            identity, data,
        )
    }
}
