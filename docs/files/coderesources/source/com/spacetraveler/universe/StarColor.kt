package com.spacetraveler.universe

import kotlin.math.exp
import kotlin.math.pow

/**
 * 恒星颜色的**物理链路**：普朗克黑体谱 × CIE 1931 配色函数 → sRGB。
 *
 * ## 为什么不用"分段拟合"（旧实现是 Tanner Helland 的经验公式）
 *
 * 旧公式是为"给色温滑块配一个看起来对的颜色"设计的，问题在两端：
 *
 * | 温度 | 旧拟合 | 黑体 × CIE（本文件） | 真实恒星 |
 * | --- | --- | --- | --- |
 * | 2500 K | 近似 (1.00, 0.55, 0.16) | (1.00, 0.63, 0.28) | 红矮星 / 碳星：橙 |
 * | 30000 K | 通道被夹成 (0.56, 0.65, 1.00) | (0.63, 0.70, 1.00) | O 型星：蓝白 |
 *
 * 旧式在通道接近饱和处被 `coerceIn(0,1)` 夹断，蓝端与红端的斜率都失真；
 * 而本项目已经有 `B−V → 色温`（[colorIndexToKelvin]，Ballesteros 公式），
 * 后面的色温 → 颜色再用一个"看着像"的拟合，等于把物理链路换了两次近似。
 *
 * ## 链路（可直接对照文献）
 *
 * ```
 * 普朗克谱  B(λ,T) ∝ 1 / (λ⁵ · (exp(C₂/(λT)) − 1))      C₂ = 1.4388×10⁷ nm·K
 *      ↓  × CIE 1931 配色函数 x̄(λ), ȳ(λ), z̄(λ)（Wyman 2013 多瓣高斯拟合，误差 < 1%）
 * XYZ（对 380–780 nm 按 5 nm 步长积分）
 *      ↓  × sRGB/D65 矩阵
 * 线性 sRGB → 归一化（最亮通道 = 1）→ sRGB 传输曲线
 * ```
 *
 * 归一化到"最亮通道 = 1"是**有意的**：颜色只表达色度，亮度由星等映射承担
 * （见 `StarPointMesh.normalizedBrightness`）。若按 `Y` 归一化，
 * 高色温星会被压暗到几乎看不见 —— 而真实观感里 O 型星是最亮的。
 *
 * ## 为什么最后还要做一次 sRGB 传输曲线
 *
 * 本项目的顶点色是**显示编码空间**的值（银河带 176/190/225、星系类型色都是 0–255 的 sRGB），
 * 且星点材质 `setApplyToneMapping(false)`，管线不会替我们做线性 → sRGB。
 * 所以这里必须显式编码；否则 3000 K 的 (1, 0.48, 0.15) 会被当 sRGB 显示，
 * 看起来像"烧红的铁"而不是恒星。
 *
 * ## 缓存
 *
 * 建星点网格时每颗星都要算一次（全天 8920 颗 + 贴图 8920 颗）。
 * 单次积分 81 个波长点，不缓存约 140 万次 `exp`；按 50 K 分桶缓存后
 * 实际只算约 60 次（色温分布集中），建网格耗时可忽略。
 */
/**
 * 恒星**显示色**：B−V 色指数 → 黑体谱 → sRGB 编码值（0–1，最亮通道恰为 1）。
 *
 * 只给 `universe` 之外的模块用（望远镜像面）；内部星点网格仍直接调 [blackbodySrgb]，
 * 避免多一次中间对象。语义与星点完全一致：颜色只表达**色度**，亮度由调用方按星等乘。
 *
 * @param colorIndex B−V 色指数（星表原值）
 * @return `[red, green, blue]`，sRGB 编码空间（材质 `setApplyToneMapping(false)` 时直接显示）
 */
fun starDisplaySrgb(colorIndex: Float): FloatArray {
    val (red, green, blue) = blackbodySrgb(colorIndexToKelvin(colorIndex))
    return floatArrayOf(red, green, blue)
}

internal fun blackbodySrgb(kelvin: Float): Triple<Float, Float, Float> {
    val clamped = kelvin.coerceIn(MIN_BLACKBODY_KELVIN, MAX_BLACKBODY_KELVIN)
    val bucket = (clamped / CACHE_BUCKET_KELVIN).toInt()
    val cached = synchronized(srgbCache) { srgbCache[bucket] }
    val channels =
        cached
            ?: computeBlackbodySrgb(bucket * CACHE_BUCKET_KELVIN).also {
                synchronized(srgbCache) { srgbCache[bucket] = it }
            }
    return Triple(channels[0], channels[1], channels[2])
}

/**
 * 某色温的线性 CIE XYZ 三刺激值。
 *
 * 抽出来是为了单测能核对"白点是否落在 D65 附近"这类物理性质，
 * 而不必先把结果压成 RGB。
 *
 * @param kelvin 色温（开尔文），调用方负责夹到有效区间
 * @return `[X, Y, Z]`，任意单位
 */
internal fun blackbodyXyz(kelvin: Float): FloatArray {
    var x = 0f
    var y = 0f
    var z = 0f
    var wavelength = WAVELENGTH_START_NM
    while (wavelength <= WAVELENGTH_END_NM) {
        val radiance = planckRelativeRadiance(wavelength, kelvin)
        val matchX = cieXBar(wavelength)
        val matchY = cieYBar(wavelength)
        val matchZ = cieZBar(wavelength)
        x += radiance * matchX
        y += radiance * matchY
        z += radiance * matchZ
        wavelength += WAVELENGTH_STEP_NM
    }
    return floatArrayOf(x, y, z)
}

/**
 * 普朗克黑体谱的相对值（只取色度，常数因子不影响结果）。
 *
 * @param wavelengthNm 波长（纳米）
 * @param kelvin 色温（开尔文）
 * @return 相对谱辐射亮度
 */
private fun planckRelativeRadiance(wavelengthNm: Float, kelvin: Float): Float {
    val exponent = SECOND_RADIATION_CONSTANT_NM_K / (wavelengthNm * kelvin)
    // 指数过大时 exp 溢出到无穷，但此时辐射已经小到可以忽略，直接返回 0
    if (exponent > MAX_PLANCK_EXPONENT) return 0f
    return 1f / (wavelengthNm.pow(5f) * (exp(exponent) - 1f))
}

/** CIE 1931 `x̄(λ)`：Wyman/Sloan/Shirley 2013 的多瓣高斯拟合。 */
internal fun cieXBar(wavelengthNm: Float): Float =
    1.056f * gaussianLobe(wavelengthNm, 599.8f, 37.9f, 31.0f) +
        0.362f * gaussianLobe(wavelengthNm, 442.0f, 16.0f, 26.7f) -
        0.065f * gaussianLobe(wavelengthNm, 501.1f, 20.4f, 26.2f)

/** CIE 1931 `ȳ(λ)`：同上的拟合。 */
internal fun cieYBar(wavelengthNm: Float): Float =
    0.821f * gaussianLobe(wavelengthNm, 568.8f, 46.9f, 40.5f) +
        0.286f * gaussianLobe(wavelengthNm, 530.9f, 16.3f, 31.1f)

/** CIE 1931 `z̄(λ)`：同上的拟合。 */
internal fun cieZBar(wavelengthNm: Float): Float =
    1.217f * gaussianLobe(wavelengthNm, 437.0f, 11.8f, 36.0f) +
        0.681f * gaussianLobe(wavelengthNm, 459.0f, 26.0f, 13.8f)

/**
 * 非对称高斯瓣：中心左侧用 `sigmaLow`、右侧用 `sigmaHigh`。
 *
 * CIE 配色函数本身就是非对称的（长波侧尾巴更长），单个对称高斯拟合不掉。
 */
private fun gaussianLobe(
    wavelengthNm: Float,
    centerNm: Float,
    sigmaLow: Float,
    sigmaHigh: Float,
): Float {
    val sigma = if (wavelengthNm < centerNm) sigmaLow else sigmaHigh
    val offset = (wavelengthNm - centerNm) / sigma
    return exp(-0.5f * offset * offset)
}

/** 完成 XYZ → 线性 sRGB → 归一化 → sRGB 编码的全过程。 */
private fun computeBlackbodySrgb(kelvin: Float): FloatArray {
    return xyzToEncodedSrgb(blackbodyXyz(kelvin))
}

/**
 * XYZ 三刺激值 → 归一化的 sRGB（显示编码）。
 *
 * 抽出来给**所有发光体**共用（恒星黑体谱、星云的发射线谱）：色度归一化约定只有一份，
 * 就不会出现"恒星按最亮通道归一、星云按 Y 归一"这种两套亮度语义。
 *
 * 归一化到"最亮通道 = 1"是**有意的**：颜色只表达色度，亮度由星等 / 表面亮度承担。
 *
 * @param xyz `[X, Y, Z]`，任意单位（只取色度）
 * @return 三个 0–1 的显示编码分量，最亮通道恰为 1；全黑输入退化成白色
 */
internal fun xyzToEncodedSrgb(xyz: FloatArray): FloatArray {
    var red = SRGB_FROM_XYZ_R_RED * xyz[0] + SRGB_FROM_XYZ_R_GREEN * xyz[1] + SRGB_FROM_XYZ_R_BLUE * xyz[2]
    var green = SRGB_FROM_XYZ_G_RED * xyz[0] + SRGB_FROM_XYZ_G_GREEN * xyz[1] + SRGB_FROM_XYZ_G_BLUE * xyz[2]
    var blue = SRGB_FROM_XYZ_B_RED * xyz[0] + SRGB_FROM_XYZ_B_GREEN * xyz[1] + SRGB_FROM_XYZ_B_BLUE * xyz[2]
    // 超出 sRGB 色域的分量会被截到 0（黑体谱在蓝端会略超出，截断后仍然单调）
    if (red < 0f) red = 0f
    if (green < 0f) green = 0f
    if (blue < 0f) blue = 0f
    val peak = maxOf(red, green, blue)
    if (peak <= 0f) return floatArrayOf(1f, 1f, 1f)
    red /= peak
    green /= peak
    blue /= peak
    return floatArrayOf(srgbEncode(red), srgbEncode(green), srgbEncode(blue))
}

/**
 * 线性分量 → sRGB 编码值（IEC 61966-2-1 传输曲线）。
 *
 * @param linear 0–1 的线性分量
 * @return 0–1 的显示编码值
 */
private fun srgbEncode(linear: Float): Float {
    val value = linear.coerceIn(0f, 1f)
    return if (value <= SRGB_LINEAR_THRESHOLD) {
        value * SRGB_LINEAR_SLOPE
    } else {
        SRGB_ENCODE_SCALE * value.pow(1f / SRGB_ENCODE_POWER) - SRGB_ENCODE_OFFSET
    }
}

/** 色温缓存：桶号 → 编码后的 RGB。 */
private val srgbCache = HashMap<Int, FloatArray>()

/** 缓存分桶宽度（开尔文）：50 K 内色差远低于 1/255，肉眼看不出。 */
private const val CACHE_BUCKET_KELVIN = 50f

/** 色温下限（K）：低于此值的恒星不存在，避免 λT 过小导致数值病态。 */
private const val MIN_BLACKBODY_KELVIN = 1200f

/** 色温上限（K）：已知最热的 O 型星约 5 万 K，取 4 万已覆盖全部星表值。 */
private const val MAX_BLACKBODY_KELVIN = 40000f

/** 积分起点（纳米）：CIE 配色函数在 380 nm 以下已有明显值，但恒星贡献可忽略。 */
private const val WAVELENGTH_START_NM = 380f

/** 积分终点（纳米）：人眼响应在 780 nm 以上归零。 */
private const val WAVELENGTH_END_NM = 780f

/** 积分步长（纳米）：5 nm 已能复现配色函数形状（Wyman 拟合本身就是连续函数）。 */
private const val WAVELENGTH_STEP_NM = 5f

/** 第二辐射常数 `C₂ = hc/k`，单位 nm·K。 */
private const val SECOND_RADIATION_CONSTANT_NM_K = 1.4388e7f

/** `exp` 超过该指数直接判 0（避免 Float 溢出成 Infinity 后污染积分）。 */
private const val MAX_PLANCK_EXPONENT = 80f

/** sRGB 传输曲线的线性段阈值。 */
private const val SRGB_LINEAR_THRESHOLD = 0.0031308f

/** sRGB 传输曲线线性段斜率（12.92）。 */
private const val SRGB_LINEAR_SLOPE = 12.92f

/** sRGB 传输曲线幂段系数（1.055）。 */
private const val SRGB_ENCODE_SCALE = 1.055f

/** sRGB 传输曲线幂段指数倒数（1/2.4）。 */
private const val SRGB_ENCODE_POWER = 2.4f

/** sRGB 传输曲线幂段偏移（0.055）。 */
private const val SRGB_ENCODE_OFFSET = 0.055f

// sRGB (D65) ← XYZ 矩阵，IEC 61966-2-1
private const val SRGB_FROM_XYZ_R_RED = 3.2406f
private const val SRGB_FROM_XYZ_R_GREEN = -1.5372f
private const val SRGB_FROM_XYZ_R_BLUE = -0.4986f
private const val SRGB_FROM_XYZ_G_RED = -0.9689f
private const val SRGB_FROM_XYZ_G_GREEN = 1.8758f
private const val SRGB_FROM_XYZ_G_BLUE = 0.0415f
private const val SRGB_FROM_XYZ_B_RED = 0.0557f
private const val SRGB_FROM_XYZ_B_GREEN = -0.2040f
private const val SRGB_FROM_XYZ_B_BLUE = 1.0570f
