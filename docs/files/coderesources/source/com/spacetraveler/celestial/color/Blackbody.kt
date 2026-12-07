// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/color/Blackbody.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.color

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * 黑体色：有效温度 → 线性 sRGB。
 *
 * 在 380–780 nm 上把普朗克谱辐亮度乘 CIE 1931 配色函数，再变到线性 sRGB。
 * 配色函数用 Wyman、Sloan、Shirley 2013 的单峰拟合
 * （JCGT 2(2)，公式 2，https://jcgt.org/published/0002/02/01/）。
 * sRGB 矩阵是 IEC 61966-2-1 的 D65 线性变换。
 *
 * 以前只在 620 / 545 / 465 nm 取三个辐亮度。短波的 λ⁻⁵ 把 5772 K 抬成蓝白，
 * 3200 K 也只是淡褐，光谱型在画面上分不开。配色函数按人眼加权之后，
 * 太阳是淡黄，M 型是橙红，O 型是蓝。
 *
 * 返回值仍是相对色（最大通道 = 1），亮度由调用方另乘。
 * 温度限制在 1500–40000 K。同一次进程里每个整数开尔文只积分一次。
 */
fun blackbodyLinearColor(temperatureK: Double): LinearColor {
    val kelvin = temperatureK.coerceIn(1_500.0, 40_000.0).toInt()
    return blackbodyCache.computeIfAbsent(kelvin, ::integrateBlackbody)
}

/**
 * 把黑体色沿原来的色相拉开，供主序星显示。
 *
 * CIE 1931 下的 G 型几乎是白的，M 型和 O 型的差别也偏淡。
 * 这里不改色相角，只把离开灰色的分量放大再归一化，最大通道仍是 1。
 * 3.6 是画面用的夸张：公开的恒星画面里 O 型是电蓝、G 型是金、M 型是橙红，
 * 比安静的日光更艳。物理黑体仍由 [blackbodyLinearColor] 单独提供。
 *
 * @param physical [blackbodyLinearColor] 的返回值
 * @return 同色相、更高饱和度的线性色
 */
fun vividStellarColor(physical: LinearColor): LinearColor {
    val luma = physical.luminance().coerceAtLeast(1.0e-4)
    val red = (luma + (physical.r - luma) * STELLAR_CHROMA).coerceAtLeast(0.0)
    val green = (luma + (physical.g - luma) * STELLAR_CHROMA).coerceAtLeast(0.0)
    val blue = (luma + (physical.b - luma) * STELLAR_CHROMA).coerceAtLeast(0.0)
    val peak = max(red, max(green, blue))
    if (peak <= 0.0) return physical
    return LinearColor(red / peak, green / peak, blue / peak)
}

/** 离开灰色的放大倍数。再小，G 型在色调映射后仍接近奶油白。 */
private const val STELLAR_CHROMA = 3.6

/** 已积分过的温度。键是整数 K，1 K 的差别在这套归一化颜色里看不出来。 */
private val blackbodyCache = ConcurrentHashMap<Int, LinearColor>()

/**
 * 一个整数温度的线性 sRGB。
 *
 * @param kelvin 有效温度（K），调用前已经夹在 1500–40000
 */
private fun integrateBlackbody(kelvin: Int): LinearColor {
    var x = 0.0
    var y = 0.0
    var z = 0.0
    var wavelengthNm = BAND_START_NM
    while (wavelengthNm <= BAND_END_NM) {
        val radiance = planckRadiance(wavelengthNm * 1.0e-9, kelvin.toDouble())
        val matching = colorMatching(wavelengthNm)
        x += radiance * matching[0]
        y += radiance * matching[1]
        z += radiance * matching[2]
        wavelengthNm += BAND_STEP_NM
    }
    // IEC 61966-2-1，XYZ（D65）→ 线性 sRGB。负值是色域外的光谱色，显示前夹到 0。
    val red = (3.2406 * x - 1.5372 * y - 0.4986 * z).coerceAtLeast(0.0)
    val green = (-0.9689 * x + 1.8758 * y + 0.0415 * z).coerceAtLeast(0.0)
    val blue = (0.0557 * x - 0.2040 * y + 1.0570 * z).coerceAtLeast(0.0)
    val peak = max(red, max(green, blue))
    if (peak <= 0.0) return LinearColor.WHITE
    return LinearColor(red / peak, green / peak, blue / peak)
}

/**
 * CIE 1931 2° 配色函数的单峰拟合。波长单位是纳米。
 *
 * 系数来自 Wyman 等 2013 公式 2，不是从色表里抄的采样点。
 */
private fun colorMatching(wavelengthNm: Double): DoubleArray {
    val xBar = 1.065 * gaussian(wavelengthNm, 595.8, 33.33) +
        0.366 * gaussian(wavelengthNm, 446.8, 19.44)
    val yBar = 1.014 * logGaussian(wavelengthNm, 556.3, 0.075)
    val zBar = 1.839 * logGaussian(wavelengthNm, 449.8, 0.051)
    return doubleArrayOf(xBar, yBar, zBar)
}

/** 普通高斯。Wyman 公式里 x̄ 的两个峰用这个形状。 */
private fun gaussian(wavelengthNm: Double, centerNm: Double, widthNm: Double): Double {
    val offset = (wavelengthNm - centerNm) / widthNm
    return exp(-0.5 * offset * offset)
}

/** 对数高斯。Wyman 公式里 ȳ 和 z̄ 用这个形状，峰值在 [centerNm]。 */
private fun logGaussian(wavelengthNm: Double, centerNm: Double, width: Double): Double {
    val offset = (ln(wavelengthNm) - ln(centerNm)) / width
    return exp(-0.5 * offset * offset)
}

/**
 * 普朗克谱辐亮度（相对值）。
 *
 * @param wavelengthMeters 波长（米）
 * @param temperatureK 温度（K）
 */
private fun planckRadiance(wavelengthMeters: Double, temperatureK: Double): Double {
    val numerator = 2.0 * PLANCK_CONSTANT * SPEED_OF_LIGHT * SPEED_OF_LIGHT
    val lambdaPower = wavelengthMeters.pow(5)
    val exponent = PLANCK_CONSTANT * SPEED_OF_LIGHT / (wavelengthMeters * BOLTZMANN_CONSTANT * temperatureK)
    // exp(大数) 会溢出成 Infinity，此时辐亮度趋近 0；直接返回 0 避免 NaN。
    if (exponent > 700.0) return 0.0
    return (numerator / lambdaPower) / (exp(exponent) - 1.0)
}

/** 积分起点（nm）。可见光短波端。 */
private const val BAND_START_NM = 380.0

/** 积分终点（nm）。可见光长波端。 */
private const val BAND_END_NM = 780.0

/** 波长步长（nm）。5 nm 对归一化后的色相已经稳，不必再密。 */
private const val BAND_STEP_NM = 5.0

/** 普朗克常数（J·s）。 */
private const val PLANCK_CONSTANT = 6.626_070_15e-34

/** 真空光速（m/s）。 */
private const val SPEED_OF_LIGHT = 2.997_924_58e8

/** 玻尔兹曼常数（J/K）。 */
private const val BOLTZMANN_CONSTANT = 1.380_649e-23
