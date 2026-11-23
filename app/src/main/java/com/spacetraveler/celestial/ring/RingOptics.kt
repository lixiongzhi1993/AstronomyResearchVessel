// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/ring/RingOptics.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.ring

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.math.DoubleVec3
import java.util.concurrent.atomic.LongAdder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 星环的**体积光学**：沿一条光线积分"尘埃雾 + 细颗粒 + 陨石"，给出这条光线看到的结果。
 *
 * ## 为什么不是一张贴图
 *
 * 环是三维的（有厚度、有扇形、相机可能穿进去）。贴图/单层圆环在"相机进到环里"
 * 或"环的边缘掠射"时会露出平面、硬边、断口（中子星喷流那一类问题的同一个根因，
 * 见 `docs/bugs/BUG-0018-neutron-jet-volume-cut.md`）。
 * 这里全部沿视线求交并积分：同一条代码路径覆盖"从远处看整圈"和"站在环里朝侧面看"。
 *
 * ## 三层的成本随距离下降
 *
 * | 看到的东西 | 判据 | 成本 |
 * | --- | --- | --- |
 * | 尘埃雾（平滑体积） | 总是算 | 每条光线 8–36 个样本，密度查表 |
 * | 细颗粒（亚像素亮点） | 并入雾的亮度 | 0 |
 * | 陨石（有轮廓的模型） | 投影半径 ≥ 1.2 像素才进格点遍历 | 最多 640 格/光线 |
 *
 * 所以远景只是一次体积积分（快），只有近景才会走陨石遍历。
 *
 * ## 确定性
 *
 * 噪声、颗粒位置、陨石形状全部由显式 seed 派生；积分是固定步数的中点法，
 * 并行只按行分块，每个像素只被一个线程写。同参数 → 同像素。
 */
object RingOptics {

    /**
     * 尘埃的消光系数（每"单位归一化密度 × 行星半径"）。
     *
     * 薄环（厚 0.01）正面穿过的光学厚度约 `0.01 × 22 × 密度`，正面是半透明的纱；
     * 掠射时路径被拉长几十倍，才会变成不透光的环面 —— 和真实环带的观感方向一致。
     */
    const val EXTINCTION_PER_DENSITY = 22.0

    /** 尘埃发光系数：让光学厚的环最终收敛到接近 `颜色 × 反照率 × 受光`。 */
    private const val EMISSION_SCALE = 1.05

    /** 细颗粒的额外发光（`particleDensity` 直接乘在这里）。 */
    private const val GRAIN_GAIN = 1.15

    /** 颗粒只在统计意义上并入雾时的亮度系数（按截面积算，不做模型）。 */
    private const val STATISTICAL_ROCK_GAIN = 1.7

    /** 每个区间的积分步数上下限。 */
    private const val MIN_STEPS = 8

    /**
     * 步长上限（行星半径倍数）。
     *
     * 环纹的最短周期约 0.042 R，一个步长必须短于它的一半才不会把明暗环采丢；
     * 0.010 R 对三层八度的径向噪声也够。步数上限只是防"从环内看出去 3 R 的长弦"
     * 把单帧拖成几分钟。
     */
    private const val STEP_TARGET = 0.010

    private const val MAX_STEPS = 192

    /** 一条光线穿过环带的合成结果。 */
    data class Composite(
        /** 环贡献的颜色（线性光，已含自吸收）。 */
        val color: LinearColor,
        /** 透射率：环后面的东西还要乘它。 */
        val transmittance: Double,
    ) {
        /** 环挡住后面景物的比例。 */
        val alpha: Double get() = 1.0 - transmittance

        companion object {
            /** 完全透明。 */
            val CLEAR = Composite(LinearColor.BLACK, 1.0)
        }
    }

    /** 逐帧统计（并行安全），只用来写指标与证明 LOD 真的生效。 */
    class Counters internal constructor() {
        internal val rockHits = LongAdder()
        internal val glintHits = LongAdder()
        internal val traversedIntervals = LongAdder()
        internal val hazeOnlyIntervals = LongAdder()

        /** 这一帧累计的"可分辨陨石"命中次数。 */
        fun rockHitCount(): Long = rockHits.sum()

        /** 这一帧累计的"亚像素亮点"次数。 */
        fun glintHitCount(): Long = glintHits.sum()

        /** 走了陨石格点遍历的环带区间数。 */
        fun traversedIntervalCount(): Long = traversedIntervals.sum()

        /** 直接用统计雾（没走格点）的环带区间数。 */
        fun hazeOnlyIntervalCount(): Long = hazeOnlyIntervals.sum()
    }

    /** 一个环带在光线上的区间。 */
    private data class RingInterval(val bandIndex: Int, val start: Double, val end: Double)

    /**
     * 合成一条光线穿过的星环。
     *
     * @param sampler 环带采样器（整帧共享）
     * @param origin 相机位置（行星半径倍数）
     * @param direction 光线方向（单位向量）
     * @param pixelAngle 一个像素的张角（弧度），决定 LOD
     * @param maxDistance 只积分到这个距离（环后面的行星会传它）
     * @param sunDirection 指向太阳的单位向量
     * @param counters 统计累加器；不需要时传 `null`
     */
    fun shade(
        sampler: RingSampler,
        origin: DoubleVec3,
        direction: DoubleVec3,
        pixelAngle: Double,
        maxDistance: Double,
        sunDirection: DoubleVec3,
        counters: Counters? = null,
    ): Composite {
        val intervals = collectIntervals(sampler, origin, direction, maxDistance)
        if (intervals.isEmpty()) return Composite.CLEAR

        val particles = RingParticleField(sampler)
        val hits = ArrayList<ParticleHit>(16)
        val haze = RingParticleField.HazeContribution()
        var color = LinearColor.BLACK
        var transmittance = 1.0

        for (interval in intervals) {
            val band = sampler.system.bands[interval.bandIndex]
            val span = interval.end - interval.start
            if (span <= 0.0) continue
            val traverse = shouldTraverseParticles(sampler, interval, pixelAngle)
            hits.clear()
            haze.color = LinearColor.BLACK
            haze.opticalDepth = 0.0
            if (traverse) {
                particles.collect(
                    bandIndex = interval.bandIndex,
                    origin = origin,
                    direction = direction,
                    tStart = interval.start,
                    tEnd = interval.end,
                    pixelAngle = pixelAngle,
                    sunDirection = sunDirection,
                    hits = hits,
                    haze = haze,
                )
                counters?.traversedIntervals?.increment()
                counters?.glintHits?.add(haze.glints)
            } else {
                counters?.hazeOnlyIntervals?.increment()
            }

            var localColor = LinearColor.BLACK
            var localT = 1.0
            var hitIndex = 0
            var previous = interval.start
            val steps = integrationSteps(band, span)
            for (step in 0 until steps) {
                val next = interval.start + span * (step + 1) / steps
                // 先合成落在这段之前的陨石；后面的雾也就不会盖到它前面去。
                while (hitIndex < hits.size && hits[hitIndex].distance < next) {
                    val hit = hits[hitIndex]
                    hitIndex++
                    localColor += hit.color * (hit.coverage * localT)
                    localT *= 1.0 - hit.coverage * 0.92
                    counters?.rockHits?.increment()
                }
                val middle = (previous + next) * 0.5
                // 径向足迹：一个像素在这一步覆盖多宽的半径。远处它大于环纹周期，
                // 交给 mip 平均，否则环纹会闪成噪点。
                val footprint = pixelAngle * middle
                val profile = sampler.segmentDensity(
                    bandIndex = interval.bandIndex,
                    origin = origin,
                    direction = direction,
                    t0 = previous,
                    t1 = next,
                    footprint = footprint,
                )
                if (profile > 0.0) {
                    val segment = next - previous
                    val point = origin + direction * middle
                    localColor += sampleEmission(
                        sampler = sampler,
                        band = band,
                        point = point,
                        profile = profile,
                        direction = direction,
                        sunDirection = sunDirection,
                        statisticalParticles = !traverse,
                        segment = segment,
                        transmittance = localT,
                    )
                    localT *= exp(-opticalDepthRate(band, profile, traverse) * segment)
                }
                previous = next
            }

            // 亚像素颗粒在区间里的分布是均匀的，按区间平均透射率并进来即可。
            if (haze.opticalDepth > 0.0 || haze.color.r + haze.color.g + haze.color.b > 0.0) {
                localColor += haze.color * (0.92 * localT)
                localT *= exp(-haze.opticalDepth)
            }

            // 环带的"最大不透明度"：雾可以设成半透明的纱。
            val localAlpha = (1.0 - localT).coerceIn(0.0, 1.0)
            val cappedAlpha = min(localAlpha, band.opacity)
            if (cappedAlpha <= 0.0) continue
            val rescale = if (localAlpha > 1e-9) cappedAlpha / localAlpha else 0.0
            color += localColor * (rescale * transmittance)
            transmittance *= 1.0 - cappedAlpha
            if (transmittance < 1e-4) {
                transmittance = 0.0
                break
            }
        }
        return Composite(color, transmittance)
    }

    /**
     * 这一段尘埃/颗粒的发光（已经乘了当前透射率）。
     *
     * @param statisticalParticles 没走格点遍历时，陨石只能按截面积并进雾
     */
    private fun sampleEmission(
        sampler: RingSampler,
        band: RingBand,
        point: DoubleVec3,
        profile: Double,
        direction: DoubleVec3,
        sunDirection: DoubleVec3,
        statisticalParticles: Boolean,
        segment: Double,
        transmittance: Double,
    ): LinearColor {
        val light = sampler.sunLight(point, sunDirection)
        // 前向散射：视线朝太阳穿过环时更亮（背光看环会发亮，这是真实观感）。
        val towardSun = max(0.0, direction.dot(sunDirection))
        val phase = 1.0 + 0.85 * towardSun.pow(3.0)

        var emission = LinearColor.BLACK
        val dustSigma = profile * band.dustDensity * EXTINCTION_PER_DENSITY
        if (dustSigma > 0.0) {
            emission += band.color * (band.albedo * light * phase * EMISSION_SCALE * dustSigma)
        }
        val grainSigma = profile * band.particleDensity * GRAIN_GAIN
        if (grainSigma > 0.0) {
            emission += band.color * (1.10 * light * grainSigma)
        }
        if (statisticalParticles && band.asteroidDensity > 0.0) {
            // 陨石的截面积 × 数密度：远景里的一层"亮尘"，没有个体形状。
            val crossSection = PI * band.asteroidRadius * band.asteroidRadius * 1.35
            val numberDensity = band.asteroidDensity / (band.asteroidCell * band.asteroidCell * band.asteroidCell)
            val rockSigma = profile * numberDensity * crossSection * STATISTICAL_ROCK_GAIN
            val rockTone = band.color.mix(LinearColor.fromSrgb255(150, 144, 136), 0.55) * 0.85
            emission += rockTone * (light * rockSigma)
        }
        return emission * (segment * transmittance)
    }

    /**
     * 尘埃 + 统计颗粒的消光率（每单位长度）。
     *
     * 细颗粒与陨石的消光各按很小的权重计入：它们主要提供亮度，不该把环面压成黑片。
     */
    private fun opticalDepthRate(band: RingBand, profile: Double, traversed: Boolean): Double {
        var rate = profile * band.dustDensity * EXTINCTION_PER_DENSITY
        rate += profile * band.particleDensity * GRAIN_GAIN * 0.10
        if (!traversed && band.asteroidDensity > 0.0) {
            val crossSection = PI * band.asteroidRadius * band.asteroidRadius * 1.35
            val numberDensity = band.asteroidDensity / (band.asteroidCell * band.asteroidCell * band.asteroidCell)
            rate += profile * numberDensity * crossSection * STATISTICAL_ROCK_GAIN * 0.45
        }
        return rate
    }

    /**
     * 这条光线要不要做陨石格点遍历。
     *
     * 判据是**最近处陨石的投影半径**：小于 [ParticleLod.GLINT_MIN_PIXELS] 时，
     * 一颗石头连一个像素的十分之一都不到，逐颗求交只是白花时间 —— 直接并进雾。
     */
    private fun shouldTraverseParticles(sampler: RingSampler, interval: RingInterval, pixelAngle: Double): Boolean {
        val band = sampler.system.bands[interval.bandIndex]
        if (band.asteroidDensity <= 0.0) return false
        val nearest = max(interval.start, 1.0e-4)
        val screenRadius = band.asteroidRadius / nearest / pixelAngle
        return screenRadius >= ParticleLod.GLINT_MIN_PIXELS
    }

    /** 区间内的积分步数：按环纹周期定步长，长弦有上限。 */
    private fun integrationSteps(band: RingBand, span: Double): Int {
        val target = min(STEP_TARGET, max(2.0e-3, band.thickness * 0.45))
        return (span / target).toInt().coerceIn(MIN_STEPS, MAX_STEPS)
    }

    /**
     * 行星表面某点被环挡住多少（1 = 没被挡，0 = 完全在环影里）。
     *
     * 从表面点朝太阳方向找环面交点，取那一处的尘埃密度，再乘穿过环带的斜路径。
     * 只有太阳在环面另一侧时才有影子，所以先看 `sun·法线` 的符号。
     *
     * @param point 行星表面点（行星半径倍数，球面半径 1）
     * @param sunDirection 指向太阳的单位向量
     */
    fun shadowTransmittance(sampler: RingSampler, point: DoubleVec3, sunDirection: DoubleVec3): Double {
        val axis = sampler.axis
        val denominator = sunDirection.dot(axis)
        if (abs(denominator) < 1e-6) return 1.0
        val distance = -point.dot(axis) / denominator
        if (distance <= 0.0) return 1.0
        val ringPoint = point + sunDirection * distance
        val radius = sampler.radius(ringPoint)
        if (radius < sampler.system.innerRadius || radius > sampler.system.outerRadius) return 1.0
        var opticalDepth = 0.0
        for (index in sampler.system.bands.indices) {
            val band = sampler.system.bands[index]
            val density = sampler.density(index, ringPoint)
            if (density <= 0.0) continue
            val slant = band.thickness / max(abs(denominator), 0.12)
            opticalDepth += density * band.dustDensity * EXTINCTION_PER_DENSITY * slant
        }
        return exp(-opticalDepth)
    }

    /**
     * 收集所有环带在这条光线上的区间，按进入距离排序。
     */
    private fun collectIntervals(
        sampler: RingSampler,
        origin: DoubleVec3,
        direction: DoubleVec3,
        maxDistance: Double,
    ): List<RingInterval> {
        val axis = sampler.axis
        val h0 = origin.dot(axis)
        val hd = direction.dot(axis)
        val originPlanar = origin - axis * h0
        val directionPlanar = direction - axis * hd
        val quadratic = directionPlanar.dot(directionPlanar)
        val linear = 2.0 * originPlanar.dot(directionPlanar)
        val constant = originPlanar.dot(originPlanar)

        val result = ArrayList<RingInterval>()
        for (index in sampler.system.bands.indices) {
            val band = sampler.system.bands[index]
            val slabStart: Double
            val slabEnd: Double
            if (abs(hd) < 1e-12) {
                if (abs(h0) > band.halfThickness) continue
                slabStart = Double.NEGATIVE_INFINITY
                slabEnd = Double.POSITIVE_INFINITY
            } else {
                val first = (-band.halfThickness - h0) / hd
                val second = (band.halfThickness - h0) / hd
                slabStart = min(first, second)
                slabEnd = max(first, second)
            }
            val outer = radialInterval(quadratic, linear, constant - band.outerRadius * band.outerRadius) ?: continue
            val inner = radialInterval(quadratic, linear, constant - band.innerRadius * band.innerRadius)
            for (piece in subtractInterval(outer, inner)) {
                val start = max(piece.first, slabStart).coerceAtLeast(0.0)
                val end = min(piece.second, slabEnd).coerceAtMost(maxDistance)
                if (end > start + 1e-9) result.add(RingInterval(index, start, end))
            }
        }
        result.sortBy { it.start }
        return result
    }

    /**
     * 解 `a t² + b t + c ≤ 0`。
     *
     * @return 区间；不相交返回 `null`
     */
    private fun radialInterval(a: Double, b: Double, c: Double): Pair<Double, Double>? {
        if (a < 1e-12) {
            // 光线与环面平行：半径不变。
            return if (c <= 0.0) Pair(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY) else null
        }
        val discriminant = b * b - 4.0 * a * c
        if (discriminant <= 0.0) return null
        val root = kotlin.math.sqrt(discriminant)
        val denominator = 2.0 * a
        val first = (-b - root) / denominator
        val second = (-b + root) / denominator
        return Pair(min(first, second), max(first, second))
    }

    /** 从区间里挖掉一个内圆区间（环带中间是空的）。 */
    private fun subtractInterval(
        outer: Pair<Double, Double>,
        inner: Pair<Double, Double>?,
    ): List<Pair<Double, Double>> {
        if (inner == null) return listOf(outer)
        val from = max(outer.first, inner.first)
        val to = min(outer.second, inner.second)
        if (to <= from) return listOf(outer)
        val pieces = ArrayList<Pair<Double, Double>>(2)
        if (from > outer.first) pieces.add(Pair(outer.first, from))
        if (outer.second > to) pieces.add(Pair(to, outer.second))
        return pieces
    }
}
