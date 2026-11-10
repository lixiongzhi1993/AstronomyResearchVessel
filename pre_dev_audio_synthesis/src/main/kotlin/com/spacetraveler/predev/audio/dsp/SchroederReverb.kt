package com.spacetraveler.predev.audio.dsp

import kotlin.math.pow

/**
 * Schroeder 混响：4 个并联梳状 + 2 个串联全通（每声道一套，左右延迟略错开）。
 *
 * ## 为什么用这个而不是卷积
 *
 * 卷积混响需要 IR 文件（要么下载、要么录，都涉及来源与许可）。Schroeder 混响
 * 完全由参数决定：衰减时间、预延迟、湿度 —— 可复现、可参数化、零资产。
 *
 * ## 参数约定
 *
 * - 延迟时间按 48kHz 设计，其它采样率按比例缩放（听感基本不变）。
 * - `decaySeconds` 是 RT60（衰减 60 dB 的时间）。
 */
class SchroederReverb(
    private val sampleRate: Int,
    private val decaySeconds: Double,
    private val wetLevel: Double = 0.35,
    private val preDelaySeconds: Double = 0.02,
) {

    /** 梳状延迟（秒），取自经典 Schroeder 值，互相尽量互质。 */
    private val combDelays = doubleArrayOf(0.0297, 0.0371, 0.0411, 0.0437)

    /** 全通延迟（秒）。 */
    private val allpassDelays = doubleArrayOf(0.0050, 0.0017)

    /** 左声道相对右声道的额外延迟（秒），制造宽度。 */
    private val stereoSpreadSeconds = 0.0007

    /**
     * 处理一整段。
     *
     * @return 新的缓冲（干 + 湿的混合），输入不被修改。
     */
    fun process(dry: AudioBuffer): AudioBuffer {
        require(dry.sampleRate == sampleRate) { "采样率不一致" }

        val wet = AudioBuffer(sampleRate, dry.frameCount)
        val leftWet = renderChannel(dry.left, channelOffsetSeconds = 0.0)
        val rightWet = renderChannel(dry.right, channelOffsetSeconds = stereoSpreadSeconds)
        wet.left.indices.forEach { index ->
            wet.left[index] = leftWet[index]
            wet.right[index] = rightWet[index]
        }

        val output = AudioBuffer(sampleRate, dry.frameCount)
        for (index in 0 until dry.frameCount) {
            output.left[index] = dry.left[index] * (1.0 - wetLevel) + wet.left[index] * wetLevel
            output.right[index] = dry.right[index] * (1.0 - wetLevel) + wet.right[index] * wetLevel
        }
        return output
    }

    /** 单声道湿声：预延迟 → 并联梳状 → 串联全通。 */
    private fun renderChannel(input: DoubleArray, channelOffsetSeconds: Double): DoubleArray {
        val premix = DoubleArray(input.size)
        val preDelay = delaySamplesFromSeconds(preDelaySeconds + channelOffsetSeconds, sampleRate)
        for (index in input.indices) {
            premix[index] = if (index >= preDelay) input[index - preDelay] * 0.35 else 0.0
        }

        val combed = DoubleArray(input.size)
        combDelays.forEachIndexed { combIndex, delaySeconds ->
            val delay = delaySamplesFromSeconds(delaySeconds + channelOffsetSeconds * (combIndex + 1), sampleRate)
            // RT60：每绕一圈衰减 g，圈数 = RT60 / (delay 时长)，g = 10^(-3 * delay / RT60)。
            val feedback = 10.0.pow(-3.0 * (delay.toDouble() / sampleRate) / decaySeconds)
                .coerceIn(0.05, 0.97)
            val line = DoubleArray(delay)
            var cursor = 0
            for (index in input.indices) {
                val delayed = line[cursor]
                line[cursor] = premix[index] + delayed * feedback
                cursor = (cursor + 1) % delay
                combed[index] += delayed * 0.25
            }
        }

        var signal = combed
        allpassDelays.forEachIndexed { allpassIndex, delaySeconds ->
            val delay = delaySamplesFromSeconds(delaySeconds + channelOffsetSeconds * (allpassIndex + 1), sampleRate)
            val line = DoubleArray(delay)
            var cursor = 0
            val output = DoubleArray(signal.size)
            val gain = 0.6
            for (index in signal.indices) {
                val delayed = line[cursor]
                val inputSample = signal[index]
                output[index] = -gain * inputSample + delayed
                line[cursor] = inputSample + gain * delayed
                cursor = (cursor + 1) % delay
            }
            signal = output
        }
        return signal
    }
}
