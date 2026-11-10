package com.spacetraveler.predev.audio.synth

import com.spacetraveler.predev.audio.dsp.AudioBuffer
import com.spacetraveler.predev.audio.dsp.Filters
import com.spacetraveler.predev.audio.dsp.Noise
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** 波形：只保留音效里最常用的三种。 */
enum class Waveform {
    /** 正弦：纯净、适合低频与垫音。 */
    SINE,

    /** 锯齿：谐波丰富，适合"压迫感"。 */
    SAW,

    /** 三角：比锯齿柔和，适合钟声类提示。 */
    TRIANGLE,
}

/**
 * 事件式合成器：按"什么时候、响多久、什么音色"往缓冲里叠加。
 *
 * ## 设计取舍
 *
 * 不做节点图（那是 DAW 的事），也不做实时参数自动化。**每个音效都是一段代码**，
 * 这样参数改动可以 diff、可以复现、可以在单测里断言。
 *
 * ## 确定性
 *
 * 噪声由 `seed + layer` 决定；振荡器初相为 0；所有时间都换算成整数帧。
 */
class CueBuilder(
    val sampleRate: Int,
    val durationSeconds: Double,
    seed: Long,
) {
    /** 目标缓冲。 */
    val buffer: AudioBuffer = AudioBuffer.silent(sampleRate, durationSeconds)

    private val seed = seed

    /** 第 [layer] 层独立噪声源：改一层的调用次数不会影响另一层。 */
    fun noise(layer: Int): Noise = Noise(seed xor (0x9E3779B97F4A7C15uL.toLong() * (layer + 1)))

    /**
     * 加一个带包络的音。
     *
     * @param startSeconds 起点（秒）。
     * @param durationSeconds 时长（秒）。
     * @param frequencyHz 起始频率。
     * @param amplitude 峰值幅度（线性）。
     * @param attackSeconds 起音时间。
     * @param releaseSeconds 收音时间（不超过时长的一半）。
     * @param pan `-1` 左、`0` 中、`+1` 右。
     * @param glideToHz 若不为 null，频率在时长内从 `frequencyHz` 指数滑到它（做 sub drop / riser）。
     */
    fun tone(
        startSeconds: Double,
        durationSeconds: Double,
        frequencyHz: Double,
        amplitude: Double,
        attackSeconds: Double = 0.01,
        releaseSeconds: Double = 0.1,
        pan: Double = 0.0,
        waveform: Waveform = Waveform.SINE,
        glideToHz: Double? = null,
        detuneCents: Double = 0.0,
    ) {
        val startFrame = (startSeconds * sampleRate).toInt()
        val frames = (durationSeconds * sampleRate).toInt()
        if (frames <= 0) return
        val attackFrames = (attackSeconds * sampleRate).toInt().coerceAtLeast(1)
        val releaseFrames = (releaseSeconds * sampleRate).toInt().coerceAtLeast(1)
        val detune = 2.0.pow(detuneCents / 1_200.0)
        val startFrequency = frequencyHz * detune
        val endFrequency = (glideToHz ?: frequencyHz) * detune

        var phase = 0.0
        for (offset in 0 until frames) {
            val progress = offset.toDouble() / frames
            val frequency = startFrequency * (endFrequency / startFrequency).pow(progress)
            phase += frequency / sampleRate
            val envelope = envelopeAt(offset, frames, attackFrames, releaseFrames)
            buffer.add(startFrame + offset, waveformValue(waveform, phase) * amplitude * envelope, pan)
        }
    }

    /**
     * 加一段噪声。
     *
     * @param lowpassHz 低通截止；`0` 表示不滤。
     * @param highpassHz 高通截止；`0` 表示不滤。
     * @param decaySeconds 指数衰减时间常数（越小越"啪"）。
     */
    fun noiseBurst(
        startSeconds: Double,
        durationSeconds: Double,
        amplitude: Double,
        lowpassHz: Double = 0.0,
        highpassHz: Double = 0.0,
        decaySeconds: Double = 0.2,
        pan: Double = 0.0,
        layer: Int = 1,
    ) {
        val startFrame = (startSeconds * sampleRate).toInt()
        val frames = (durationSeconds * sampleRate).toInt()
        if (frames <= 0) return
        val source = noise(layer)
        val lowpass = if (lowpassHz > 0) Filters.OnePoleLowpass(sampleRate, lowpassHz) else null
        val highpass = if (highpassHz > 0) Filters.OnePoleLowpass(sampleRate, highpassHz) else null
        val attackFrames = (0.004 * sampleRate).toInt().coerceAtLeast(1)

        for (offset in 0 until frames) {
            var sample = source.next()
            if (lowpass != null) sample = lowpass.process(sample)
            if (highpass != null) sample -= highpass.process(sample)
            val attack = (offset.toDouble() / attackFrames).coerceAtMost(1.0)
            val decay = exp(-offset.toDouble() / (decaySeconds * sampleRate))
            buffer.add(startFrame + offset, sample * amplitude * attack * decay, pan)
        }
    }

    /**
     * 扫频噪声：截止频率随时间从 [fromHz] 指数升到 [toHz]。
     *
     * 这是"接近某物"最有效的声音之一：能量在听感上明显"往上走"。
     */
    fun noiseSweep(
        startSeconds: Double,
        durationSeconds: Double,
        fromHz: Double,
        toHz: Double,
        amplitude: Double,
        pan: Double = 0.0,
        layer: Int = 2,
        risingEnvelope: Boolean = true,
    ) {
        val startFrame = (startSeconds * sampleRate).toInt()
        val frames = (durationSeconds * sampleRate).toInt()
        if (frames <= 0) return
        val source = noise(layer)
        val lowpass = Filters.OnePoleLowpass(sampleRate, fromHz)
        for (offset in 0 until frames) {
            val progress = offset.toDouble() / frames
            lowpass.setCutoff(fromHz * (toHz / fromHz).pow(progress))
            val envelope = if (risingEnvelope) progress * progress else 1.0 - progress
            buffer.add(startFrame + offset, lowpass.process(source.next()) * amplitude * envelope, pan)
        }
    }

    /**
     * 脉冲串：每 [periodSeconds] 一次带通噪声"嗒"。
     *
     * 用于中子星这类"机械、有规律、不安"的听感。
     */
    fun pulseTrain(
        startSeconds: Double,
        endSeconds: Double,
        periodSeconds: Double,
        amplitude: Double,
        bandpassHz: Double,
        decaySeconds: Double = 0.03,
        pan: Double = 0.0,
        layer: Int = 3,
    ) {
        require(periodSeconds > 0.0) { "周期必须 > 0" }
        val source = noise(layer)
        var time = startSeconds
        var pulseIndex = 0
        while (time < endSeconds) {
            val startFrame = (time * sampleRate).toInt()
            val frames = (decaySeconds * 4.0 * sampleRate).toInt()
            val bandpass = Filters.StateVariable(sampleRate, bandpassHz, q = 4.0)
            val pulseGain = amplitude * (0.65 + 0.35 * (pulseIndex % 3) / 2.0)
            for (offset in 0 until frames) {
                if (startFrame + offset >= buffer.frameCount) break
                val decay = exp(-offset.toDouble() / (decaySeconds * sampleRate))
                buffer.add(startFrame + offset, bandpass.bandpass(source.next()) * pulseGain * decay, pan)
            }
            time += periodSeconds
            pulseIndex++
        }
    }

    /** 包络：线性起音 + 指数收音，中段为 1。 */
    private fun envelopeAt(offset: Int, frames: Int, attackFrames: Int, releaseFrames: Int): Double {
        val attack = (offset.toDouble() / attackFrames).coerceAtMost(1.0)
        val releaseStart = frames - releaseFrames
        val release = if (offset <= releaseStart) 1.0 else {
            val position = (frames - offset).toDouble() / releaseFrames
            position * position
        }
        return attack * release
    }

    /** 波形值（相位 `[0, ∞)`）。 */
    private fun waveformValue(waveform: Waveform, phase: Double): Double {
        val wrapped = phase - kotlin.math.floor(phase)
        return when (waveform) {
            Waveform.SINE -> sin(2.0 * PI * wrapped)
            Waveform.SAW -> 2.0 * wrapped - 1.0
            Waveform.TRIANGLE -> 1.0 - 4.0 * kotlin.math.abs(wrapped - 0.5)
        }
    }

    /**
     * 持续噪声：带通噪声 + 缓慢起落，用来给低频很重的声音补"中频实体"。
     *
     * 一体机扬声器在 200 Hz 以下几乎没有输出；只有低频的素材在头显里会"消失"。
     *
     * @param bandpassHz 带通中心频率；`400–900` 是"有厚度但不刺"的区间。
     */
    fun noiseSustain(
        startSeconds: Double,
        durationSeconds: Double,
        amplitude: Double,
        bandpassHz: Double,
        q: Double = 1.6,
        attackSeconds: Double = 1.2,
        releaseSeconds: Double = 1.0,
        pan: Double = 0.0,
        layer: Int = 6,
    ) {
        val startFrame = (startSeconds * sampleRate).toInt()
        val frames = (durationSeconds * sampleRate).toInt()
        if (frames <= 0) return
        val source = noise(layer)
        val bandpass = Filters.StateVariable(sampleRate, bandpassHz, q)
        val attackFrames = (attackSeconds * sampleRate).toInt().coerceAtLeast(1)
        val releaseFrames = (releaseSeconds * sampleRate).toInt().coerceAtLeast(1)
        for (offset in 0 until frames) {
            val attack = (offset.toDouble() / attackFrames).coerceAtMost(1.0)
            val releaseStart = frames - releaseFrames
            val release = if (offset <= releaseStart) 1.0 else {
                val position = (frames - offset).toDouble() / releaseFrames
                position * position
            }
            val sample = bandpass.bandpass(source.next()) * amplitude * attack * release
            buffer.add(startFrame + offset, sample, pan)
        }
    }

    /** 缓慢颤音（LFO）：把一层音的振幅按 `rateHz` 起伏。 */
    fun tremolo(buffer: AudioBuffer, rateHz: Double, depth: Double, startSeconds: Double = 0.0) {
        val startFrame = (startSeconds * sampleRate).toInt()
        for (index in startFrame until buffer.frameCount) {
            val time = (index - startFrame).toDouble() / sampleRate
            val modulation = 1.0 - depth + depth * (0.5 + 0.5 * cos(2.0 * PI * rateHz * time))
            buffer.left[index] *= modulation
            buffer.right[index] *= modulation
        }
    }
}
