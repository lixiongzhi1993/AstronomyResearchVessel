package com.spacetraveler.universe

import com.spacetraveler.celestial.photometry.StellarConstants
import kotlin.math.pow

/**
 * 恒星：「质量 → 光度 → 半径 → 有效温度」的**纯函数链**。
 *
 * ## 为什么需要这一层
 *
 * 旧实现把恒星做成 7 档常数表（[StarClass]），每档一个固定质量。那样
 * 「雪线随光度缩放」（`2.7 AU · √(L/L☉)`）就**算不出来** —— 而这正是
 * 「O 型星旁边却长着岩石行星」的直接原因。
 *
 * 这里质量是唯一输入，其余全是派生量：
 *
 * ```
 * m ──► L ──► Teff ──► 颜色（复用 StarMapTexture 的 kelvinToRgb）
 *   └─► R ──┘
 * ```
 *
 * ## 来源
 *
 * - 质量分布：Kroupa (2001) 初始质量函数的四段幂律（公开文献，不是逆向任何软件）；
 * - 质量–光度：分段主序经验式，两段各自按自己的标准式定标（见 [luminositySolar]）；
 * - 质量–半径：`R ∝ m^0.8` 主序近似；
 * - 有效温度：Stefan–Boltzmann 定律反解。
 *
 * 参数表与算好的核验值见 `docs/design/celestial-generation-params.md` §1。
 *
 * ## 纯函数
 *
 * 本对象**不含随机状态**：随机只从调用方传进来的 [SplitMix64] 取。
 * 同一个质量永远给同一个光度 —— 这是「同一种子必然同一个宇宙」的基础。
 */
object StellarModel {

    /** 恒星质量下限（太阳质量）。0.08 是氢燃烧极限，再轻就是褐矮星。 */
    const val MIN_MASS_SOLAR = 0.08

    /** 恒星质量上限（太阳质量）。40 处仍能算出 O 型，再高被抽到的概率趋近 0。 */
    const val MAX_MASS_SOLAR = 40.0

    /**
     * 光度关系的分段点（太阳质量）。
     *
     * 0.43 是"低质量主序"与"中质量主序"的经验分界。
     * **这条边界上光度有约 1.6 倍的跳变，是故意的**：两段各自按自己的标准式定标，
     * 强行接成连续会把整段红矮星的 L 抬高约 2 倍（0.35 M☉ 从 0.015 变成 0.032），
     * 有效温度随之偏黄 400 K，所有红矮星都会被判成 K 型。详见
     * `docs/design/celestial-generation-params.md` §1.2。
     */
    const val LUMINOSITY_PIVOT_SOLAR = 0.43

    /** 低质量段 `L = 0.23 · m^2.3` 的系数。数值来自低质量主序的经验拟合。 */
    const val LOW_MASS_LUMINOSITY_COEFFICIENT = 0.23

    /** 低质量段的光度指数。 */
    const val LOW_MASS_LUMINOSITY_EXPONENT = 2.3

    /** 中高质量段的光度指数。`L = m^3.5` 在 1 M☉ 处给出 `L = 1`。 */
    const val MID_MASS_LUMINOSITY_EXPONENT = 3.5

    /** 质量–半径指数。`R = m^0.8` 在 1 M☉ 处给出 `R = 1`。 */
    const val MASS_RADIUS_EXPONENT = 0.8

    /**
     * 太阳有效温度（K），Stefan–Boltzmann 反解的定标点。
     *
     * 别名：数值由 `StellarConstants.SUN_TEMPERATURE_K` 持有（观测侧也要读，
     * 不能只留在生成侧）。**不要在这里写第二份数值。**
     */
    const val SUN_TEMPERATURE_K = StellarConstants.SUN_TEMPERATURE_K

    /**
     * 有效温度的下限截断（K）。
     *
     * 按当前定标最低质量端算出来是 2570 K（真实 M8 约 2500 K），**正常情况用不到这条**。
     * 它只是防止将来改参数时把温度推到物理上不存在的区间。
     * **不要把它当修正手段**：一旦结果顶到边界，说明模型已经偏了。
     */
    const val MIN_TEMPERATURE_K = 2400.0

    /** 有效温度的上限截断（K）。40 M☉ 算出来约 33 300 K，同样只是保险。 */
    const val MAX_TEMPERATURE_K = 45_000.0

    /**
     * 初始质量函数的分段（Kroupa 2001）。
     *
     * 每段 `ξ(m) ∝ m^(−α)`。**不要为了"更均匀"改这些 α**：
     * 低段 α 越小，红矮星越少；高段 α 越小，蓝白星越多。
     */
    private val segments =
        listOf(
            MassSegment(minMassSolar = MIN_MASS_SOLAR, maxMassSolar = 0.50, alpha = 1.3),
            MassSegment(minMassSolar = 0.50, maxMassSolar = 2.00, alpha = 2.3),
            MassSegment(minMassSolar = 2.00, maxMassSolar = MAX_MASS_SOLAR, alpha = 2.7),
        )

    /**
     * 按初始质量函数抽一个恒星质量（太阳质量）。
     *
     * 逆变换抽样：先在所有分段的累计权重上取一个点，再在该段内反查质量。
     * 这样"每颗星被抽到的概率"与 `ξ(m)` 成正比，不需要拒绝采样。
     *
     * @param random 已播种的随机源（按 1 次调用消耗）
     * @return 质量（太阳质量），落在 [MIN_MASS_SOLAR]…[MAX_MASS_SOLAR]
     */
    internal fun sampleMassSolar(random: SplitMix64): Double {
        val totalWeight = segments.sumOf { it.weightSolar }
        var roll = random.nextDouble() * totalWeight
        for (segment in segments) {
            if (roll <= segment.weightSolar) {
                val mass = sampleWithinSegment(segment.minMassSolar, segment.alpha, roll)
                return mass.coerceIn(MIN_MASS_SOLAR, MAX_MASS_SOLAR)
            }
            roll -= segment.weightSolar
        }
        // 浮点累减可能剩最后一丁点没扣完；返回上限而不是抛异常（与 pickStar 的旧处理一致）
        return MAX_MASS_SOLAR
    }

    /**
     * 质量 → 光度（太阳光度）。
     *
     * ```
     * m < 0.43   L = 0.23 · m^2.3
     * m ≥ 0.43   L = m^3.5
     * ```
     *
     * @param massSolar 质量（太阳质量）；非正数返回 0（调用方不该传，但不要抛）
     */
    fun luminositySolar(massSolar: Double): Double {
        if (massSolar <= 0.0) return 0.0
        return if (massSolar < LUMINOSITY_PIVOT_SOLAR) {
            LOW_MASS_LUMINOSITY_COEFFICIENT * massSolar.pow(LOW_MASS_LUMINOSITY_EXPONENT)
        } else {
            massSolar.pow(MID_MASS_LUMINOSITY_EXPONENT)
        }
    }

    /**
     * 质量 → 半径（太阳半径）。
     *
     * @param massSolar 质量（太阳质量）；非正数返回 0
     */
    fun radiusSolar(massSolar: Double): Double {
        if (massSolar <= 0.0) return 0.0
        return massSolar.pow(MASS_RADIUS_EXPONENT)
    }

    /**
     * Stefan–Boltzmann 反解有效温度。
     *
     * `Teff = 5772 K · (L/L☉)^0.25 · (R/R☉)^(−0.5)`，结果截断到
     * [MIN_TEMPERATURE_K]…[MAX_TEMPERATURE_K]。
     *
     * @param luminositySolar 光度（太阳光度），必须 > 0
     * @param radiusSolar 半径（太阳半径），必须 > 0
     * @return 有效温度（K）；入参非法时返回 0
     */
    fun effectiveTemperatureK(luminositySolar: Double, radiusSolar: Double): Double {
        if (luminositySolar <= 0.0 || radiusSolar <= 0.0) return 0.0
        val kelvin =
            SUN_TEMPERATURE_K * luminositySolar.pow(0.25) * radiusSolar.pow(-0.5)
        return kelvin.coerceIn(MIN_TEMPERATURE_K, MAX_TEMPERATURE_K)
    }

    /**
     * 质量 → 有效温度（K）。等价于 [radiusSolar] → [luminositySolar] → [effectiveTemperatureK]
     * 三步串起来，只是省掉调用方自己拼。
     *
     * @param massSolar 质量（太阳质量）
     */
    fun temperatureKOf(massSolar: Double): Double =
        effectiveTemperatureK(luminositySolar(massSolar), radiusSolar(massSolar))

    /**
     * 有效温度 → 光谱型标签（`universe-generation.md` §2.2 的阈值）。
     *
     * 注意这是**显示标签**，不参与生成：质量才是输入。
     *
     * @param kelvin 有效温度（K）
     */
    fun spectralClassOfTemperatureK(kelvin: Double): StarClass =
        when {
            kelvin >= 28_000.0 -> StarClass.O
            kelvin >= 10_000.0 -> StarClass.B
            kelvin >= 7_500.0 -> StarClass.A
            kelvin >= 6_000.0 -> StarClass.F
            kelvin >= 4_900.0 -> StarClass.G
            kelvin >= 3_500.0 -> StarClass.K
            else -> StarClass.M
        }

    /**
     * IMF 的一段：`[minMassSolar, maxMassSolar)` 内 `ξ ∝ m^(−α)`。
     *
     * @param weightSolar 该段的积分 `∫ m^(−α) dm`，即被抽中的相对概率；构造时算好
     */
    private class MassSegment(
        val minMassSolar: Double,
        val maxMassSolar: Double,
        val alpha: Double,
    ) {
        val weightSolar: Double = segmentIntegral(minMassSolar, maxMassSolar, alpha)
    }

    /**
     * `∫_a^b m^(−α) dm`。
     *
     * 用解析式而不是数值积分：`(b^(1−α) − a^(1−α)) / (1−α)`，α ≠ 1 恒成立（本项目的 α ≥ 1.3）。
     */
    private fun segmentIntegral(minMass: Double, maxMass: Double, alpha: Double): Double {
        val exponent = 1.0 - alpha
        return (maxMass.pow(exponent) - minMass.pow(exponent)) / exponent
    }

    /**
     * 在单段内做逆变换：给定段内的累计量 `roll`，反查质量。
     *
     * 由 `∫_a^m t^(−α) dt = roll` 解出 `m = (a^(1−α) + roll·(1−α))^(1/(1−α))`。
     *
     * @param minMass 段下界
     * @param alpha 该段的幂指数
     * @param roll 段内累计量，范围 `[0, 该段权重]`
     */
    private fun sampleWithinSegment(minMass: Double, alpha: Double, roll: Double): Double {
        val exponent = 1.0 - alpha
        return (minMass.pow(exponent) + roll * exponent).pow(1.0 / exponent)
    }
}
