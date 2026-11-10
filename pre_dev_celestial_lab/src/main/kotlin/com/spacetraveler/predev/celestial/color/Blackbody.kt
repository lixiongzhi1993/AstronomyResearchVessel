package com.spacetraveler.predev.celestial.color

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/**
 * 黑体色近似：把有效温度换算成**线性光**三通道颜色。
 *
 * ## 做法
 *
 * 取三个代表性波长（620 / 545 / 465 nm），用普朗克定律算谱辐亮度，
 * 再除以三通道最大值归一化。这不是 CIE 色彩匹配函数的严格积分，
 * 但足以让 3 000 K 的橙星、5 772 K 的太阳、12 000 K 的蓝白星在画面里有可辨的色相。
 *
 * 公式：`B(λ,T) = (2hc²/λ⁵) / (exp(hc/(λkT)) − 1)`。
 *
 * ## 用途与边界
 *
 * - 太阳日面、日冕、星点颜色都走这里，保证"同一温度同一色"。
 * - 返回值是**相对色**（最大通道 = 1），亮度由调用方另乘曝光。
 * - 温度被限制在 1 500–40 000 K；超出范围的颜色没有实际意义。
 */
fun blackbodyLinearColor(temperatureK: Double): LinearColor {
    val temperature = temperatureK.coerceIn(1_500.0, 40_000.0)
    val red = planckRadiance(620e-9, temperature)
    val green = planckRadiance(545e-9, temperature)
    val blue = planckRadiance(465e-9, temperature)
    val maximum = max(red, max(green, blue))
    if (maximum <= 0.0) return LinearColor.WHITE
    return LinearColor(red / maximum, green / maximum, blue / maximum)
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

/** 普朗克常数（J·s）。 */
private const val PLANCK_CONSTANT = 6.626_070_15e-34

/** 真空光速（m/s）。 */
private const val SPEED_OF_LIGHT = 2.997_924_58e8

/** 玻尔兹曼常数（J/K）。 */
private const val BOLTZMANN_CONSTANT = 1.380_649e-23
