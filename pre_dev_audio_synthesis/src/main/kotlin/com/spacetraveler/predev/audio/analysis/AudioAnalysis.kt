package com.spacetraveler.predev.audio.analysis

import com.spacetraveler.predev.audio.dsp.AudioBuffer
import com.spacetraveler.predev.audio.dsp.Fft
import com.spacetraveler.predev.audio.dsp.Filters
import com.spacetraveler.predev.audio.dsp.Mastering
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 一段音频的客观指标。
 *
 * 这些指标**不能**判断"好不好听"，只能判断"有没有明显工程问题"：
 * 太轻、削波、过亮、单声道塌陷、尾巴被切、只剩一下撞击。
 */
data class AudioReport(
    val durationSeconds: Double,
    val peakDbfs: Double,
    val rmsDbfs: Double,
    val crestFactorDb: Double,
    val clippedSamples: Int,
    val lowBandRatio: Double,
    val midBandRatio: Double,
    val highBandRatio: Double,
    val spectralCentroidHz: Double,
    val channelCorrelation: Double,
    val leadInSilenceSeconds: Double,
    val tailSilenceSeconds: Double,
    /** 最后 100ms 的 RMS（dBFS）：判断"有没有真的淡出去"。 */
    val tailRmsDbfs: Double,
) {
    /** 人类可读摘要。 */
    fun summary(): String = buildString {
        append("时长=%.2fs".format(durationSeconds))
        append(" 峰值=%.1fdBFS".format(peakDbfs))
        append(" RMS=%.1fdBFS".format(rmsDbfs))
        append(" 峰值因数=%.1fdB".format(crestFactorDb))
        append(" 频段=低%.0f%%/中%.0f%%/高%.0f%%".format(lowBandRatio * 100, midBandRatio * 100, highBandRatio * 100))
        append(" 重心=%.0fHz".format(spectralCentroidHz))
        append(" 声道相关=%.2f".format(channelCorrelation))
        append(" 首尾静音=%.2fs/%.2fs".format(leadInSilenceSeconds, tailSilenceSeconds))
        append(" 尾RMS=%.0fdBFS".format(tailRmsDbfs))
    }

    /** 工程问题清单（空 = 没有明显问题）。 */
    fun warnings(): List<String> = buildList {
        if (clippedSamples > 0) add("有 $clippedSamples 个样本超过满刻度：会破音")
        if (peakDbfs > -0.2) add("峰值 %.1f dBFS 太接近满刻度".format(peakDbfs))
        if (rmsDbfs < -40.0) add("整体太轻（RMS %.1f dBFS），进游戏会被音乐盖住".format(rmsDbfs))
        if (crestFactorDb > 26.0) add("峰值因数 %.1f dB 过高：可能只有一瞬很响，主体听不见".format(crestFactorDb))
        if (highBandRatio > 0.55) add("高频占比 %.0f%%：可能刺耳".format(highBandRatio * 100))
        if (lowBandRatio > 0.85) add("低频占比 %.0f%%：小扬声器上会几乎听不见".format(lowBandRatio * 100))
        if (channelCorrelation < 0.2) add("声道相关 %.2f：单声道下可能明显变小或抵消".format(channelCorrelation))
        if (durationSeconds > 1.0 && tailRmsDbfs > -40.0) {
            add("结尾还有 %.0f dBFS：没有淡出，进游戏时可能被硬切断".format(tailRmsDbfs))
        }
        if (durationSeconds > 8.0 && leadInSilenceSeconds > 0.5) add("开头静音 %.2fs 偏长，触发时会像「没响」".format(leadInSilenceSeconds))
    }
}

/** 指标计算。 */
object AudioAnalysis {

    /** 认为"已经静音"的幅度阈值（约 -72 dBFS）。 */
    private const val SILENCE_THRESHOLD = 2.5e-4

    /** 计算指标。 */
    fun analyze(buffer: AudioBuffer): AudioReport {
        val mono = buffer.toMono()
        val (lowRatio, midRatio, highRatio) = bandRatios(buffer, mono)
        return AudioReport(
            durationSeconds = buffer.durationSeconds(),
            peakDbfs = Mastering.toDecibels(buffer.peak()),
            rmsDbfs = Mastering.toDecibels(buffer.rms()),
            crestFactorDb = buffer.crestFactorDb(),
            clippedSamples = buffer.clippedSamples(1.0),
            lowBandRatio = lowRatio,
            midBandRatio = midRatio,
            highBandRatio = highRatio,
            spectralCentroidHz = spectralCentroid(buffer, mono),
            channelCorrelation = buffer.channelCorrelation(),
            leadInSilenceSeconds = leadingSilence(mono, buffer.sampleRate),
            tailSilenceSeconds = trailingSilence(mono, buffer.sampleRate),
            tailRmsDbfs = tailRms(buffer, mono),
        )
    }

    /** 最后 100ms 的 RMS（dBFS）。 */
    private fun tailRms(buffer: AudioBuffer, mono: DoubleArray): Double {
        val frames = (0.1 * buffer.sampleRate).toInt().coerceAtLeast(1)
        val start = (mono.size - frames).coerceAtLeast(0)
        var sum = 0.0
        for (index in start until mono.size) sum += mono[index] * mono[index]
        val count = mono.size - start
        if (count <= 0) return -120.0
        return Mastering.toDecibels(sqrt(sum / count))
    }

    /** 三频段能量占比：低 < 250 Hz、中 250–4 kHz、高 > 4 kHz。 */
    private fun bandRatios(buffer: AudioBuffer, mono: DoubleArray): Triple<Double, Double, Double> {
        val lowFilter = Filters.OnePoleLowpass(buffer.sampleRate, 250.0)
        val highSplit = Filters.OnePoleLowpass(buffer.sampleRate, 4_000.0)
        var lowEnergy = 0.0
        var midEnergy = 0.0
        var highEnergy = 0.0
        for (sample in mono) {
            val low = lowFilter.process(sample)
            val belowHigh = highSplit.process(sample)
            val mid = belowHigh - low
            val high = sample - belowHigh
            lowEnergy += low * low
            midEnergy += mid * mid
            highEnergy += high * high
        }
        val total = lowEnergy + midEnergy + highEnergy
        if (total < 1e-12) return Triple(0.0, 0.0, 0.0)
        return Triple(lowEnergy / total, midEnergy / total, highEnergy / total)
    }

    /** 频谱重心：取能量最大的一段 4096 帧做 FFT。 */
    private fun spectralCentroid(buffer: AudioBuffer, mono: DoubleArray): Double {
        val windowSize = Fft.nextPowerOfTwo(4_096)
        if (mono.size < windowSize) return 0.0

        var bestStart = 0
        var bestEnergy = -1.0
        var start = 0
        while (start + windowSize <= mono.size) {
            var energy = 0.0
            for (index in 0 until windowSize) {
                energy += mono[start + index] * mono[start + index]
            }
            if (energy > bestEnergy) {
                bestEnergy = energy
                bestStart = start
            }
            start += windowSize
        }

        val window = DoubleArray(windowSize) { index ->
            // Hann 窗，减少边缘泄漏。
            val coefficient = 0.5 - 0.5 * kotlin.math.cos(2.0 * Math.PI * index / (windowSize - 1))
            mono[bestStart + index] * coefficient
        }
        val magnitudes = Fft.magnitudes(window)
        var weighted = 0.0
        var total = 0.0
        magnitudes.forEachIndexed { bin, value ->
            val frequency = Fft.binToHz(bin, windowSize, buffer.sampleRate)
            if (frequency < 20.0) return@forEachIndexed
            weighted += frequency * value
            total += value
        }
        return if (total < 1e-9) 0.0 else weighted / total
    }

    /** 开头静音时长。 */
    private fun leadingSilence(mono: DoubleArray, sampleRate: Int): Double {
        val firstAudible = mono.indexOfFirst { abs(it) > SILENCE_THRESHOLD }
        return if (firstAudible < 0) mono.size.toDouble() / sampleRate
        else firstAudible.toDouble() / sampleRate
    }

    /** 结尾静音时长。 */
    private fun trailingSilence(mono: DoubleArray, sampleRate: Int): Double {
        val lastAudible = mono.indexOfLast { abs(it) > SILENCE_THRESHOLD }
        return if (lastAudible < 0) mono.size.toDouble() / sampleRate
        else (mono.size - 1 - lastAudible).toDouble() / sampleRate
    }

    /** 两个缓冲的相似度（`1` 完全相同）；长度不同时按较短的对齐比较。 */
    fun similarity(first: AudioBuffer, second: AudioBuffer): Double {
        val frames = minOf(first.frameCount, second.frameCount)
        require(frames > 0) { "空缓冲无法比较" }
        var dot = 0.0
        var firstEnergy = 0.0
        var secondEnergy = 0.0
        for (index in 0 until frames) {
            dot += first.left[index] * second.left[index] + first.right[index] * second.right[index]
            firstEnergy += first.left[index].pow(2) + first.right[index].pow(2)
            secondEnergy += second.left[index].pow(2) + second.right[index].pow(2)
        }
        val denominator = sqrt(firstEnergy * secondEnergy)
        return if (denominator < 1e-12) 1.0 else (dot / denominator).coerceIn(-1.0, 1.0)
    }
}
