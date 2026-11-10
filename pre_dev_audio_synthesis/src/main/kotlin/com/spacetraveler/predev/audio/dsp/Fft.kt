package com.spacetraveler.predev.audio.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 基-2 快速傅里叶变换（只用于分析：频谱重心、亮度）。
 *
 * 不追求极致速度，只要求**确定**与**无依赖**。长度不是 2 的幂会自动补零。
 */
object Fft {

    /**
     * 计算幅度谱。
     *
     * @param samples 时域样本（长度任意，内部补零到 2 的幂）。
     * @return 长度 = 补零后的帧长 / 2 的幅度数组（不含直流之后的镜像）。
     */
    fun magnitudes(samples: DoubleArray): DoubleArray {
        val size = nextPowerOfTwo(samples.size)
        val real = DoubleArray(size)
        val imaginary = DoubleArray(size)
        samples.copyInto(real)

        transform(real, imaginary)

        val half = size / 2
        val magnitudes = DoubleArray(half)
        for (index in 0 until half) {
            magnitudes[index] = magnitude(real[index], imaginary[index])
        }
        return magnitudes
    }

    /** 原地 FFT（输入长度必须是 2 的幂）。 */
    private fun transform(real: DoubleArray, imaginary: DoubleArray) {
        val size = real.size
        if (size <= 1) return

        // 位反转置换
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tempReal = real[i]
                real[i] = real[j]
                real[j] = tempReal
                val tempImaginary = imaginary[i]
                imaginary[i] = imaginary[j]
                imaginary[j] = tempImaginary
            }
        }

        var length = 2
        while (length <= size) {
            val angle = -2.0 * PI / length
            val wReal = cos(angle)
            val wImaginary = sin(angle)
            var start = 0
            while (start < size) {
                var currentReal = 1.0
                var currentImaginary = 0.0
                for (offset in 0 until length / 2) {
                    val evenIndex = start + offset
                    val oddIndex = evenIndex + length / 2
                    val oddReal = real[oddIndex] * currentReal - imaginary[oddIndex] * currentImaginary
                    val oddImaginary = real[oddIndex] * currentImaginary + imaginary[oddIndex] * currentReal
                    real[oddIndex] = real[evenIndex] - oddReal
                    imaginary[oddIndex] = imaginary[evenIndex] - oddImaginary
                    real[evenIndex] += oddReal
                    imaginary[evenIndex] += oddImaginary
                    val nextReal = currentReal * wReal - currentImaginary * wImaginary
                    currentImaginary = currentReal * wImaginary + currentImaginary * wReal
                    currentReal = nextReal
                }
                start += length
            }
            length = length shl 1
        }
    }

    /** 大于等于 [value] 的最小 2 的幂。 */
    fun nextPowerOfTwo(value: Int): Int {
        if (value <= 1) return 1
        var result = 1
        while (result < value) result = result shl 1
        return result
    }

    /** 频率 → 下标（分析用的辅助）。 */
    fun binToHz(bin: Int, frameSize: Int, sampleRate: Int): Double =
        bin.toDouble() * sampleRate / frameSize
}
