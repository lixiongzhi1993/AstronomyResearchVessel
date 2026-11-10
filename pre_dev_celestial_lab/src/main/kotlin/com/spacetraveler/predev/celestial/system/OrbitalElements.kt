package com.spacetraveler.predev.celestial.system

import com.spacetraveler.predev.celestial.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 1 天文单位折合公里（IAU 2012 定义值）。 */
const val AU_KM = 149_597_870.7

/**
 * 一颗行星的**平均轨道根数**与每世纪变化率。
 *
 * ## 坐标系与有效期
 *
 * - 参考系：J2000 平黄道与春分点（mean ecliptic and equinox of J2000）。
 * - 角度单位：度；长度单位：AU；变化率的分母是**儒略世纪**（36 525 日）。
 * - 有效期：1800–2050 AD。超出这个区间需要换 JPL Table 2（含额外周期项），
 *   本预研只做近现代太阳系的静帧，因此不做外推保证。
 *
 * ## 来源
 *
 * E. M. Standish, *Approximate Positions of the Planets*, JPL Solar System Dynamics,
 * Table 1（Keplerian elements and rates）：
 * https://ssd.jpl.nasa.gov/planets/approx_pos.html
 *
 * 表里六行分别对应 [semiMajorAxisAu]、[eccentricity]、[inclinationDeg]、
 * [meanLongitudeDeg]、[longitudeOfPerihelionDeg]、[longitudeOfAscendingNodeDeg]。
 *
 * @property meanLongitudeDeg 平黄经 `L`（度）
 * @property longitudeOfPerihelionDeg 近日点黄经 `ϖ`（度）
 * @property longitudeOfAscendingNodeDeg 升交点黄经 `Ω`（度）
 */
data class KeplerianElements(
    val semiMajorAxisAu: Double,
    val eccentricity: Double,
    val inclinationDeg: Double,
    val meanLongitudeDeg: Double,
    val longitudeOfPerihelionDeg: Double,
    val longitudeOfAscendingNodeDeg: Double,
    val semiMajorAxisRateAuPerCentury: Double,
    val eccentricityRatePerCentury: Double,
    val inclinationRateDegPerCentury: Double,
    val meanLongitudeRateDegPerCentury: Double,
    val longitudeOfPerihelionRateDegPerCentury: Double,
    val longitudeOfAscendingNodeRateDegPerCentury: Double,
) {
    init {
        require(semiMajorAxisAu > 0.0) { "半长轴必须为正：$semiMajorAxisAu" }
        require(eccentricity in 0.0..0.95) { "偏心率超出范围：$eccentricity" }
    }

    /**
     * 把根数推进到指定时刻。
     *
     * @param julianCenturies 距 J2000.0 的儒略世纪数（`(JD - 2451545.0) / 36525`）
     */
    fun atCenturies(julianCenturies: Double): KeplerianElements = KeplerianElements(
        semiMajorAxisAu = semiMajorAxisAu + semiMajorAxisRateAuPerCentury * julianCenturies,
        eccentricity = eccentricity + eccentricityRatePerCentury * julianCenturies,
        inclinationDeg = inclinationDeg + inclinationRateDegPerCentury * julianCenturies,
        meanLongitudeDeg = meanLongitudeDeg + meanLongitudeRateDegPerCentury * julianCenturies,
        longitudeOfPerihelionDeg =
            longitudeOfPerihelionDeg + longitudeOfPerihelionRateDegPerCentury * julianCenturies,
        longitudeOfAscendingNodeDeg =
            longitudeOfAscendingNodeDeg + longitudeOfAscendingNodeRateDegPerCentury * julianCenturies,
        semiMajorAxisRateAuPerCentury = semiMajorAxisRateAuPerCentury,
        eccentricityRatePerCentury = eccentricityRatePerCentury,
        inclinationRateDegPerCentury = inclinationRateDegPerCentury,
        meanLongitudeRateDegPerCentury = meanLongitudeRateDegPerCentury,
        longitudeOfPerihelionRateDegPerCentury = longitudeOfPerihelionRateDegPerCentury,
        longitudeOfAscendingNodeRateDegPerCentury = longitudeOfAscendingNodeRateDegPerCentury,
    )
}

/**
 * 开普勒轨道求解（纯函数，无状态、无随机）。
 *
 * 输入 [KeplerianElements]，输出**日心黄道坐标**（AU）：
 * `x` 指向 J2000 春分点，`z` 指向黄道北极，`y = z × x` 补齐右手系。
 *
 * 场景渲染时再把黄道坐标映射到"Y 向上"的渲染坐标（见 `SolarSystemScene`）。
 */
object OrbitalMechanics {

    /** 迭代终止条件（弧度）。`1e-12` 远小于任何像素能分辨的角度。 */
    private const val ECCENTRIC_ANOMALY_TOLERANCE_RAD = 1e-12

    /** 牛顿迭代上限；太阳系行星的偏心率 ≤ 0.25，通常 3–4 次就收敛。 */
    private const val ECCENTRIC_ANOMALY_MAX_ITERATIONS = 32

    /**
     * 某一时刻的日心位置。
     *
     * @param elements J2000 根数（含变化率）
     * @param julianCenturies 距 J2000.0 的儒略世纪数
     * @return 日心黄道坐标（AU），右手系、`z` 为黄道北
     */
    fun positionAu(elements: KeplerianElements, julianCenturies: Double): Vec3 {
        val current = elements.atCenturies(julianCenturies)
        val perihelionRad = Math.toRadians(current.longitudeOfPerihelionDeg)
        val nodeRad = Math.toRadians(current.longitudeOfAscendingNodeDeg)
        val argumentOfPerihelionRad = perihelionRad - nodeRad
        val meanAnomalyRad = normalizeToPi(Math.toRadians(current.meanLongitudeDeg - current.longitudeOfPerihelionDeg))
        val eccentricAnomalyRad = solveEccentricAnomaly(meanAnomalyRad, current.eccentricity)

        // 轨道平面内：x' 指向近日点。
        val xOrbital = current.semiMajorAxisAu * (cos(eccentricAnomalyRad) - current.eccentricity)
        val yOrbital =
            current.semiMajorAxisAu *
                sqrt(1.0 - current.eccentricity * current.eccentricity) *
                sin(eccentricAnomalyRad)

        return orbitalPlaneToEcliptic(
            xOrbital = xOrbital,
            yOrbital = yOrbital,
            argumentOfPerihelionRad = argumentOfPerihelionRad,
            nodeRad = nodeRad,
            inclinationRad = Math.toRadians(current.inclinationDeg),
        )
    }

    /**
     * 一条完整轨道在给定时刻的离散采样（用于画轨道线）。
     *
     * 采样按**偏近点角**均匀，所以近拱点附近不会比远拱点更稀。
     *
     * @param elements J2000 根数
     * @param julianCenturies 距 J2000.0 的儒略世纪数
     * @param sampleCount 采样点数（≥ 16）；首尾不重复（闭曲线靠渲染端闭合）
     * @return 日心黄道坐标（AU）的采样点
     */
    fun orbitPathAu(
        elements: KeplerianElements,
        julianCenturies: Double,
        sampleCount: Int = 720,
    ): List<Vec3> {
        require(sampleCount >= 16) { "轨道采样点太少：$sampleCount" }
        val current = elements.atCenturies(julianCenturies)
        val perihelionRad = Math.toRadians(current.longitudeOfPerihelionDeg)
        val nodeRad = Math.toRadians(current.longitudeOfAscendingNodeDeg)
        val argumentOfPerihelionRad = perihelionRad - nodeRad
        val inclinationRad = Math.toRadians(current.inclinationDeg)
        val semiMinorFactor = sqrt(1.0 - current.eccentricity * current.eccentricity)

        return List(sampleCount) { index ->
            val eccentricAnomalyRad = 2.0 * PI * index / sampleCount
            val xOrbital = current.semiMajorAxisAu * (cos(eccentricAnomalyRad) - current.eccentricity)
            val yOrbital = current.semiMajorAxisAu * semiMinorFactor * sin(eccentricAnomalyRad)
            orbitalPlaneToEcliptic(
                xOrbital = xOrbital,
                yOrbital = yOrbital,
                argumentOfPerihelionRad = argumentOfPerihelionRad,
                nodeRad = nodeRad,
                inclinationRad = inclinationRad,
            )
        }
    }

    /**
     * 解 `M = E - e·sin E`。
     *
     * 起点用 JPL 推荐的 `E₀ = M + e·sin M`；牛顿法对 e < 0.95 都是二次收敛。
     *
     * @param meanAnomalyRad 平近点角（弧度，已归一到 [-π, π]）
     * @param eccentricity 偏心率（0–0.95）
     * @return 偏近点角（弧度）
     */
    fun solveEccentricAnomaly(meanAnomalyRad: Double, eccentricity: Double): Double {
        var eccentricAnomaly = meanAnomalyRad + eccentricity * sin(meanAnomalyRad)
        repeat(ECCENTRIC_ANOMALY_MAX_ITERATIONS) {
            val residual = eccentricAnomaly - eccentricity * sin(eccentricAnomaly) - meanAnomalyRad
            val derivative = 1.0 - eccentricity * cos(eccentricAnomaly)
            val step = residual / derivative
            eccentricAnomaly -= step
            if (abs(step) < ECCENTRIC_ANOMALY_TOLERANCE_RAD) return eccentricAnomaly
        }
        return eccentricAnomaly
    }

    /**
     * 轨道平面 → 黄道：`r_ecl = Rz(-Ω)·Rx(-I)·Rz(-ω)·r'`。
     *
     * 展开式直接抄自 JPL 页面第 5 步，避免矩阵乘法时把符号写反。
     */
    private fun orbitalPlaneToEcliptic(
        xOrbital: Double,
        yOrbital: Double,
        argumentOfPerihelionRad: Double,
        nodeRad: Double,
        inclinationRad: Double,
    ): Vec3 {
        val cosOmega = cos(nodeRad)
        val sinOmega = sin(nodeRad)
        val cosOmegaOfPerihelion = cos(argumentOfPerihelionRad)
        val sinOmegaOfPerihelion = sin(argumentOfPerihelionRad)
        val cosInclination = cos(inclinationRad)
        val sinInclination = sin(inclinationRad)

        val x =
            (cosOmegaOfPerihelion * cosOmega - sinOmegaOfPerihelion * sinOmega * cosInclination) * xOrbital +
                (-sinOmegaOfPerihelion * cosOmega - cosOmegaOfPerihelion * sinOmega * cosInclination) * yOrbital
        val y =
            (cosOmegaOfPerihelion * sinOmega + sinOmegaOfPerihelion * cosOmega * cosInclination) * xOrbital +
                (-sinOmegaOfPerihelion * sinOmega + cosOmegaOfPerihelion * cosOmega * cosInclination) * yOrbital
        val z =
            (sinOmegaOfPerihelion * sinInclination) * xOrbital +
                (cosOmegaOfPerihelion * sinInclination) * yOrbital
        return Vec3(x, y, z)
    }

    /** 把角度归一到 `[-π, π]`。 */
    private fun normalizeToPi(angleRad: Double): Double {
        val wrapped = angleRad % (2.0 * PI)
        return when {
            wrapped > PI -> wrapped - 2.0 * PI
            wrapped < -PI -> wrapped + 2.0 * PI
            else -> wrapped
        }
    }
}
