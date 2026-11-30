package com.spacetraveler.surface

import com.spacetraveler.math.LinearRgb

/**
 * 天空的**光学修正项**：臭氧吸收、多次散射补偿、阴天压暗去饱和（W7）。
 *
 * ## 为什么单独一个对象
 *
 * 这三件事要同时被两条天空路径用到：
 *
 * | 用在哪 | 谁调 |
 * | --- | --- |
 * | `AtmosphericSky.sampleInto`（T2 CPU 光栅 / 深空窗面） | 臭氧 + 多次散射 |
 * | `groundSkyLook`（T3 贴地穹顶 + 地表环境光） | 阴天压暗 |
 *
 * 分成两份实现必然漂移（"穹顶看着阴、环境光还是晴"）。这里只放**纯函数**，
 * 不引任何平台类型，JVM 可测。
 *
 * ## 算法来源（`algorithm-provenance.mdc` 档 1）
 *
 * | 项 | 出处 | 本项目的处理 |
 * | --- | --- | --- |
 * | 臭氧 Chappuis 带吸收 | 公开光谱数据（O₃ 截面 500–700 nm 峰值在 600 nm） | 取三条 RGB 代理波长 600 / 550 / 450 nm 的光学厚度，做成 `exp(−τ·airMass)` |
 * | 多次散射近似 | Hillaire 2020, *A Scalable and Production Ready Sky and Atmosphere Rendering Technique* 的 multiple-scattering 思路（解析的几何级数近似） | 不搬 LUT，用一条饱和型经验式补回单次散射丢掉的那部分能量 |
 * | 阴天辐照衰减 | 公开观测口径（阴天太阳总辐照约为晴天的 1/4–1/3；这里只取**天空散射**那一半） | 保守取"全阴时天空与环境光降 26%" |
 *
 * 所有常量都是**本项目重新标定的**，不是外部项目的数值。
 */
object SkyOptics {

    /**
     * 全阴时天空辐照的**最大衰减比例**（0–1）。
     *
     * 26% 的依据：真实全阴天太阳总辐照降到晴天的约 1/4，但那包含直射光；
     * 本项目要做的是"天空这一半"（环境光 / 穹顶），直射光由平行光与云影自己负责。
     * 取 26% 使地球档（云量 0.55）实际只降 11% —— 观感上"阴了一点"，不会让
     * 已经标定过的天空与地表一起发灰。
     */
    const val MAX_OVERCAST_DIMMING = 0.26

    /**
     * 全阴时的最大去饱和混比（0–1）。
     *
     * 38% 的依据：阴天的天空是"灰蓝"而不是纯灰 —— 云层多次散射把色相拉平，
     * 但没有把天空变成黑白。地球档（0.55）实际混 21%。
     */
    const val MAX_OVERCAST_GRAY_MIX = 0.38

    /**
     * 云量 → 压暗指数的幂。
     *
     * 1.4：云量 0.5 时只降 `0.5^1.4 = 0.38` 的全额，0.9 时降 0.86 ——
     * 云越满，边际效果越陡，符合"从少云到多云观感变化小、到全阴突然变暗"的直觉。
     */
    private const val OVERCAST_DIMMING_EXPONENT = 1.4

    /**
     * 多次散射补偿的最大增益（1 之上再加多少）。
     *
     * 12%：单次散射模型在暮光段与地平线附近会偏暗（真实天空有 2–3 次散射回填），
     * 但本项目没有 LUT，补多了会与已标定的地平线色打架。12% 是"暮光不再发黑、
     * 正午看不出变化"的那一档（见 `SkyOpticsTest` 的单调与上限判据）。
     */
    const val MAX_MULTIPLE_SCATTER_GAIN = 0.12

    /** 最小仰角正弦（约 1.7°）：再低时 airMass 发散，按 33 倍气柱饱和处理。 */
    private const val MIN_SIN_ELEVATION = 0.03

    /**
     * 阴天的两个系数：压暗多少、去饱和多少。
     *
     * @param dimming 亮度降低的比例（0–1）
     * @param grayMix 往"同亮度灰"混的比例（0–1）
     */
    data class Overcast(
        val dimming: Double,
        val grayMix: Double,
    ) {
        /** 是否完全没有阴天效果（云量 0）。 */
        val isNone: Boolean get() = dimming <= 0.0 && grayMix <= 0.0
    }

    /**
     * 云量 → 阴天系数。
     *
     * @param cloudCoverage01 云量（0–1，`AtmosphereProfile.cloudCoverage01`）
     * @return 阴天系数；非有限 / ≤ 0 时返回 [Overcast.isNone] 的那一档
     */
    fun overcastOf(cloudCoverage01: Double): Overcast {
        if (!cloudCoverage01.isFinite() || cloudCoverage01 <= 0.0) return Overcast(0.0, 0.0)
        val coverage = cloudCoverage01.coerceIn(0.0, 1.0)
        val dimming = MAX_OVERCAST_DIMMING * coverage.pow(OVERCAST_DIMMING_EXPONENT)
        val grayMix = MAX_OVERCAST_GRAY_MIX * coverage
        return Overcast(dimming, grayMix)
    }

    /**
     * 把阴天系数作用到一束天空色（地平线色 / 穹顶基色 / 环境光）上。
     *
     * 两步：先**压暗**（乘 `1 − dimming`，亮度与色度一起降），再朝"同亮度灰"**去饱和**。
     * 顺序不能反：先灰后压暗会让压暗量被灰的亮度掩盖，全阴时降不到位。
     *
     * @param color 晴天的天空色（线性光）
     * @param overcast [overcastOf] 的结果
     * @return 阴天的天空色；[Overcast.isNone] 时**逐位**返回输入
     */
    fun applyOvercast(color: LinearRgb, overcast: Overcast): LinearRgb {
        if (overcast.isNone) return color
        val scale = (1.0 - overcast.dimming).toFloat().coerceIn(0f, 1f)
        val dimmed = color * scale
        val luminance = luminanceOf(dimmed)
        val gray = LinearRgb(luminance, luminance, luminance)
        return dimmed.lerp(gray, overcast.grayMix.toFloat())
    }

    /**
     * 视线斜程的**空气质量倍数**（air mass）：1 = 天顶，33 = 贴地平线。
     *
     * 用平面平行大气的 `1/sin(仰角)`，夹在 1–33：33 是地平线处一阶近似的常用上限
     * （约 87.7° 仰角），再低的值对这个尺度的天空没有意义。
     *
     * @param sinElevation 仰角的正弦（视线方向与当地天顶的点积）
     */
    fun airMassOf(sinElevation: Double): Double {
        if (!sinElevation.isFinite()) return MAX_AIR_MASS
        return (1.0 / kotlin.math.max(sinElevation, MIN_SIN_ELEVATION)).coerceIn(1.0, MAX_AIR_MASS)
    }

    /**
     * 臭氧透过率 `exp(−τ·airMass)`，逐通道写入 [out]。
     *
     * 为什么红通道衰减最强：臭氧的 Chappuis 吸收带峰值在 600 nm（橙红），
     * 550 nm 次之、450 nm 基本不吸收。这正是"天顶更蓝、暮光不越过紫红"的来源 ——
     * 长斜程把红抽掉，剩下的蓝就浮出来了。
     *
     * @param tauOzoneRgb 垂直光学厚度（R/G/B，`AtmosphereProfile.tauOzoneRgb`）
     * @param airMass 斜程倍数（[airMassOf]）
     * @param out 长度 ≥ 3 的复用数组
     */
    fun ozoneTransmittance(
        tauOzoneRgb: DoubleArray,
        airMass: Double,
        out: DoubleArray,
    ) {
        require(out.size >= 3) { "臭氧透过率输出数组至少 3 个元素，收到 ${out.size}" }
        for (channel in 0 until 3) {
            out[channel] = ozoneTransmittanceOf(tauOzoneRgb.getOrElse(channel) { 0.0 }, airMass)
        }
    }

    /**
     * 单通道的臭氧透过率 `exp(−τ·airMass)`。
     *
     * 与数组版同一条公式；热循环（逐像素采样天空）用这个，避免为三个数分配一个数组。
     *
     * @param tauOzone 该通道的垂直光学厚度（负数 / 非有限按 0）
     * @param airMass 斜程倍数（[airMassOf]）
     */
    fun ozoneTransmittanceOf(tauOzone: Double, airMass: Double): Double {
        val mass = if (airMass.isFinite() && airMass > 0.0) airMass else 0.0
        val safeTau = if (tauOzone.isFinite() && tauOzone > 0.0) tauOzone else 0.0
        return kotlin.math.exp(-safeTau * mass)
    }

    /**
     * 多次散射补偿增益（≥ 1）：乘到**单次散射**的辐照上。
     *
     * 形式 `1 + G·(1 − exp(−τ·airMass))`：光学厚度小（天顶、薄大气）时几乎不动，
     * 斜程长 / 大气厚时趋于 `1 + G`。它与色相无关（三项同乘），所以不会把天空染红或染蓝 ——
     * 多次散射回填的能量在真实大气里本来就是近似各向同性的。
     *
     * @param opticalDepth 该天体的垂直总光学厚度（Rayleigh 三通道之和 + Mie）
     * @param airMass 斜程倍数（[airMassOf]）
     * @return `[1, 1 + MAX_MULTIPLE_SCATTER_GAIN]`
     */
    fun multipleScatterGain(opticalDepth: Double, airMass: Double): Double {
        if (!opticalDepth.isFinite() || opticalDepth <= 0.0) return 1.0
        val mass = if (airMass.isFinite() && airMass > 0.0) airMass else 0.0
        val saturation = 1.0 - kotlin.math.exp(-opticalDepth * mass)
        return 1.0 + MAX_MULTIPLE_SCATTER_GAIN * saturation.coerceIn(0.0, 1.0)
    }

    /** Rec.709 亮度（线性光），与 `SurfaceAmbientLightModel` / `AtmosphereSky` 同一组权重。 */
    fun luminanceOf(color: LinearRgb): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    /** 空气质量倍数的上限：33 ≈ 87.7° 仰角处的平面平行近似值。 */
    private const val MAX_AIR_MASS = 33.0

    /** `Double.pow` 的别名，避免为一个乘法引入 `kotlin.math` 的整包导入。 */
    private fun Double.pow(exponent: Double): Double = Math.pow(this, exponent)
}
