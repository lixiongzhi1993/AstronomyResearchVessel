package com.spacetraveler.predev.audio.dsp

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

/**
 * 母带处理：去直流 → 软削波 → 峰值归一到目标。
 *
 * ## 为什么必须有这一步
 *
 * 合成出来的音效动态范围极大（撞击瞬间 +30 dBFS 都可能）。直接量化成 16-bit 会：
 * 1. 削平瞬态，听起来"破"；2. 或者为了不削波把整体压得太小，进游戏后被音乐盖住。
 *
 * 这里用**软削波**保留瞬态的"硬度"但不出硬拐点，再归一到 -1 dBFS 留出编码余量。
 */
object Mastering {

    /** 交付标准：峰值不超过 -1 dBFS（给编码与混音留余量）。 */
    const val TARGET_PEAK_DBFS = -1.0

    /** 线性幅度 → dBFS。 */
    fun toDecibels(amplitude: Double): Double =
        if (amplitude <= 1e-12) -120.0 else 20.0 * kotlin.math.log10(amplitude)

    /**
     * 归一化峰值。
     *
     * @param maxBoostDb 允许的最大提升（dB）。默认 0 = 只降不升：
     *   安静素材不该被硬拉起来（噪声底会被放大）；需要统一响度时显式传值或走 [matchRms]。
     */
    fun normalizePeak(
        buffer: AudioBuffer,
        targetDbfs: Double = TARGET_PEAK_DBFS,
        maxBoostDb: Double = 0.0,
    ) {
        val peak = buffer.peak()
        if (peak <= 1e-9) return
        val target = 10.0.pow(targetDbfs / 20.0)
        var factor = target / peak
        if (factor > 1.0) {
            factor = factor.coerceAtMost(10.0.pow(maxBoostDb / 20.0))
        }
        buffer.gain(factor)
    }

    /**
     * 软削波：`tanh(drive·x) / tanh(drive)`。
     *
     * @param drive 1 = 几乎线性；2–4 开始有可听的"饱和"，适合撞击与低频。
     */
    fun softClip(buffer: AudioBuffer, drive: Double = 1.6) {
        if (drive <= 1.0) return
        val normalizer = tanh(drive)
        val left = buffer.left
        val right = buffer.right
        for (index in 0 until buffer.frameCount) {
            left[index] = tanh(drive * left[index]) / normalizer
            right[index] = tanh(drive * right[index]) / normalizer
        }
    }

    /**
     * 完整母带链。
     *
     * @param saturation 饱和量；撞击类素材 3–6，环境类 1–2。
     * @return 处理后的同一缓冲（原地）。
     */
    fun master(
        buffer: AudioBuffer,
        targetPeakDbfs: Double = TARGET_PEAK_DBFS,
        saturation: Double = 2.0,
        maxBoostDb: Double = 0.0,
    ): AudioBuffer {
        buffer.removeDcOffset()
        softClip(buffer, saturation)
        normalizePeak(buffer, targetPeakDbfs, maxBoostDb)
        return buffer
    }

    /** 检查是否有样本超过满刻度（真实"硬削波"）。 */
    fun hasHardClipping(buffer: AudioBuffer): Boolean = buffer.clippedSamples(1.0) > 0

    /** 增益到指定 RMS（用于把不同 profile 拉到可比的响度，谨慎使用）。 */
    fun matchRms(buffer: AudioBuffer, targetRms: Double) {
        val current = buffer.rms()
        if (current <= 1e-9) return
        buffer.gain(targetRms / current)
        normalizePeak(buffer)
    }

    /** 峰值与 RMS 的差（dB）；用于判断"是不是只有一下很响"。 */
    fun crestFactorDb(buffer: AudioBuffer): Double {
        val rms = buffer.rms()
        if (rms <= 1e-12) return 0.0
        return toDecibels(buffer.peak()) - toDecibels(abs(rms))
    }
}
