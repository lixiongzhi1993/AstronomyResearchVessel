// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/color/LinearColor.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.color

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

    /**
     * 只做 gamma、不做 ACES 的 8 位缓冲。
     *
     * 地面贴图还要在光栅里加高光，不能先压成显示色再解回来。
     * 线性光先除以 [STORED_HEADROOM]。地面漫反射大多低于 1；再大就会削平，高光在光栅里另加。
     */
    fun toStoredSrgb(): Triple<Int, Int, Int> = Triple(
        encodeGamma(r / STORED_HEADROOM),
        encodeGamma(g / STORED_HEADROOM),
        encodeGamma(b / STORED_HEADROOM),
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

        /**
         * 把线性光打成显示用的 24 位 sRGB。
         * 走 2048 档查表，和 [toDisplaySrgb] 的曲线相同，差在一档以内。
         * 地面每个像素都要编码，不能在内循环里做幂。
         */
        fun packDisplaySrgb(red: Double, green: Double, blue: Double): Int =
            (displayByte(red) shl 16) or (displayByte(green) shl 8) or displayByte(blue)

        /** [toStoredSrgb] 的单通道逆。256 档表，和逐次解码相同。 */
        fun storedChannelToLinear(channel: Int): Double = storedToLinear[channel and 0xFF]

        /**
         * [toStoredSrgb] 的逆。乘回 [STORED_HEADROOM]，得到烘图时的线性漫反射。
         */
        fun fromStoredSrgb(red: Int, green: Int, blue: Int): LinearColor =
            fromSrgb255(red, green, blue) * STORED_HEADROOM

        /**
         * 中间缓冲能存下的最大线性光。
         * 取 1 而不是更大：8 位要留住贴图百分之几的明暗，再除下去相邻格会变成同一个字节。
         */
        const val STORED_HEADROOM = 1.0

        /** sRGB 8 位 → 线性。 */
        private fun decodeChannel(value: Int): Double {
            val v = value.coerceIn(0, 255) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }

        /** 线性 0–1 → sRGB。与 [decodeChannel] 互逆，不含 ACES。 */
        private fun encodeGamma(unit: Double): Int {
            val x = unit.coerceIn(0.0, 1.0)
            val encoded = if (x <= 0.0031308) x * 12.92 else 1.055 * x.pow(1.0 / 2.4) - 0.055
            return min(255, max(0, (encoded * 255.0 + 0.5).toInt()))
        }

        /** 显示编码表覆盖的最大线性光。高光上限 2.5，再留一点天光。 */
        private const val DISPLAY_LUT_MAX = 6.0

        private const val DISPLAY_LUT_LAST = 2047

        private val storedToLinear = DoubleArray(256) { decodeChannel(it) * STORED_HEADROOM }

        private val displayLut = IntArray(DISPLAY_LUT_LAST + 1) { index ->
            encodeChannel(index * DISPLAY_LUT_MAX / DISPLAY_LUT_LAST)
        }

        private fun displayByte(linear: Double): Int {
            if (linear <= 0.0) return displayLut[0]
            if (linear >= DISPLAY_LUT_MAX) return displayLut[DISPLAY_LUT_LAST]
            val index = (linear / DISPLAY_LUT_MAX * DISPLAY_LUT_LAST).toInt()
            return displayLut[index]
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
