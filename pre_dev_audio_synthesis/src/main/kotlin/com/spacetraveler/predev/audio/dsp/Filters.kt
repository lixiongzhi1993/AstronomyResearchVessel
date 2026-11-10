package com.spacetraveler.predev.audio.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 最常用的几个滤波器。
 *
 * ## 为什么只有一阶 / 状态变量
 *
 * 这是一阶音效预研：需要的是"噪声扫频""给撞击去毛刺""做一层低频垫"，
 * 不需要线性相位与陡峭截止。一阶无延迟、无过冲、系数直观，调起来快。
 */
object Filters {

    /**
     * 一阶低通。
     *
     * @param cutoffHz 截止频率；调用方可逐样本改（做扫频）。
     */
    class OnePoleLowpass(sampleRate: Int, cutoffHz: Double) {
        private val sampleRate: Double = sampleRate.toDouble()
        private var coefficient = coefficientFor(cutoffHz)
        private var state = 0.0

        /** 改截止频率（扫频用）。 */
        fun setCutoff(hz: Double) {
            coefficient = coefficientFor(hz)
        }

        /** 处理一个样本。 */
        fun process(input: Double): Double {
            state += coefficient * (input - state)
            return state
        }

        private fun coefficientFor(hz: Double): Double {
            val clamped = hz.coerceIn(1.0, sampleRate * 0.45)
            return 1.0 - exp(-2.0 * PI * clamped / sampleRate)
        }
    }

    /** 对整段做低通（原地）。 */
    fun lowpass(buffer: AudioBuffer, cutoffHz: Double) {
        val leftFilter = OnePoleLowpass(buffer.sampleRate, cutoffHz)
        val rightFilter = OnePoleLowpass(buffer.sampleRate, cutoffHz)
        for (index in 0 until buffer.frameCount) {
            buffer.left[index] = leftFilter.process(buffer.left[index])
            buffer.right[index] = rightFilter.process(buffer.right[index])
        }
    }

    /** 对整段做高通（原地）：`x - lowpass(x)`。 */
    fun highpass(buffer: AudioBuffer, cutoffHz: Double) {
        val leftFilter = OnePoleLowpass(buffer.sampleRate, cutoffHz)
        val rightFilter = OnePoleLowpass(buffer.sampleRate, cutoffHz)
        for (index in 0 until buffer.frameCount) {
            val leftLow = leftFilter.process(buffer.left[index])
            val rightLow = rightFilter.process(buffer.right[index])
            buffer.left[index] -= leftLow
            buffer.right[index] -= rightLow
        }
    }

    /**
     * 状态变量滤波器（Chamberlin）：同时给出低通 / 带通 / 高通。
     *
     * 用在"带通脉冲""噪声撞在某个频段"这类需要**共振**的地方。
     *
     * @param q 阻尼：越大越尖（建议 1–8）。
     */
    class StateVariable(sampleRate: Int, cutoffHz: Double, q: Double = 2.0) {
        private val sampleRateDouble = sampleRate.toDouble()
        private var frequency = 2.0 * sin(PI * cutoffHz.coerceIn(20.0, sampleRate * 0.24) / sampleRateDouble)
        private val damping = 1.0 / q.coerceAtLeast(0.3)
        private var low = 0.0
        private var band = 0.0

        /** 改截止频率（不要每个样本都调，会有系数突变声）。 */
        fun setCutoff(hz: Double) {
            frequency = 2.0 * sin(PI * hz.coerceIn(20.0, sampleRateDouble * 0.24) / sampleRateDouble)
        }

        /** 低通输出。 */
        fun lowpass(input: Double): Double {
            band += frequency * (input - low - damping * band)
            low += frequency * band
            return low
        }

        /** 带通输出（最常用于"有音高的噪声"）。 */
        fun bandpass(input: Double): Double {
            band += frequency * (input - low - damping * band)
            low += frequency * band
            return band
        }

        /** 高通输出。 */
        fun highpass(input: Double): Double = input - low - damping * band
    }
}

/** 线性插值读取噪声/缓冲的工具（扫频与延迟线需要）。 */
internal fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

/** 半周期正弦查表（避免每个样本都调 `sin` 的开销；精度足够音效使用）。 */
internal class SineTable(size: Int = 4096) {
    private val table = DoubleArray(size) { sin(2.0 * PI * it / size) }
    private val mask = size - 1

    init {
        require(size and (size - 1) == 0) { "表长必须是 2 的幂" }
    }

    /** 相位 `[0, 1)`。 */
    fun value(phase: Double): Double {
        val wrapped = phase - kotlin.math.floor(phase)
        val scaled = wrapped * table.size
        val index = scaled.toInt() and mask
        val next = (index + 1) and mask
        return lerp(table[index], table[next], scaled - scaled.toInt())
    }
}

/** 频率 → 采样周期数（用于延迟线）。 */
internal fun delaySamplesFromSeconds(seconds: Double, sampleRate: Int): Int =
    (seconds * sampleRate).toInt().coerceAtLeast(1)

/** 平方和开方，便于读代码。 */
internal fun magnitude(real: Double, imaginary: Double): Double = sqrt(real * real + imaginary * imaginary)
