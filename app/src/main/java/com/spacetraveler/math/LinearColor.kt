// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/color/LinearColor.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.math

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 线性光三通道颜色，分量约定在 `[0, ∞)`（允许 HDR > 1，由色调映射压回显示范围）。
 *
 * ## 为什么不用 0–255 的整数颜色
 *
 * 大气边缘光、太阳高光、多次散射叠加都会超过 1.0。用整数颜色会在叠加时截断，
 * 得到"发灰发脏"的图。渲染管线全程线性，只在输出 PNG 时做一次色调映射 + sRGB 编码。
 */
data class LinearColor(val r: Double, val g: Double, val b: Double) {

    operator fun plus(other: LinearColor): LinearColor = LinearColor(r + other.r, g + other.g, b + other.b)

    operator fun minus(other: LinearColor): LinearColor = LinearColor(r - other.r, g - other.g, b - other.b)

    operator fun times(scale: Double): LinearColor = LinearColor(r * scale, g * scale, b * scale)

    /** 逐通道乘（调色 / 吸收）。 */
    fun modulate(other: LinearColor): LinearColor = LinearColor(r * other.r, g * other.g, b * other.b)

    /** 与另一颜色按 `t ∈ [0,1]` 线性插值。 */
    fun mix(other: LinearColor, t: Double): LinearColor {
        val clamped = t.coerceIn(0.0, 1.0)
        return LinearColor(
            r + (other.r - r) * clamped,
            g + (other.g - g) * clamped,
            b + (other.b - b) * clamped,
        )
    }

    /** Rec.709 亮度权重。 */
    fun luminance(): Double = 0.2126 * r + 0.7152 * g + 0.0722 * b

    /** 显示用 8 位 sRGB 三元组：ACES 近似曲线 + gamma 2.2。 */
    fun toDisplaySrgb(): Triple<Int, Int, Int> = Triple(
        encodeChannel(r),
        encodeChannel(g),
        encodeChannel(b),
    )

    companion object {
        val BLACK = LinearColor(0.0, 0.0, 0.0)
        val WHITE = LinearColor(1.0, 1.0, 1.0)

        /** 从 0–255 的 sRGB 粗略取色（转线性），便于在预置里写人能读的色号。 */
        fun fromSrgb255(red: Int, green: Int, blue: Int): LinearColor = LinearColor(
            decodeChannel(red),
            decodeChannel(green),
            decodeChannel(blue),
        )

        /** sRGB 8 位 → 线性。 */
        private fun decodeChannel(value: Int): Double {
            val v = value.coerceIn(0, 255) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }

        /** 线性 → ACES 近似 → gamma。Narkowicz 拟合，足够做静帧评审。 */
        private fun encodeChannel(linear: Double): Int {
            val x = max(0.0, linear)
            val mapped = (x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14)
            val gamma = mapped.coerceIn(0.0, 1.0).pow(1.0 / 2.2)
            return min(255, max(0, (gamma * 255.0 + 0.5).toInt()))
        }
    }
}
