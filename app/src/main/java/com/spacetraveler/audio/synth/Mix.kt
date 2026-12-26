// 混音总线、母带处理与音频统计。
//
// 这个文件**不依赖任何桌面 API**：`StereoMix` 写入、`Master` 母带、频段/质心/起音分析
// 全部是纯 Kotlin，可原样搬进游戏或 Android 模块。
// 频谱图绘制在 `SoundImage.kt`（需要 java.awt），实验室专用。
package com.spacetraveler.audio.synth

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 立体声混音总线。
 *
 * `left/right` 是干声，`sendLeft/sendRight` 是混响发送；
 * 生成器逐层写入，最后统一过一次混响，避免每层各建一套混响。
 */
class StereoMix(length: Int) {
    /** 有效帧数。循环折尾之后底层数组仍保留渲染尾音的容量。 */
    var length: Int = length
        private set

    val left = DoubleArray(length)
    val right = DoubleArray(length)
    val sendLeft = DoubleArray(length)
    val sendRight = DoubleArray(length)

    /** 母带完成后保留前 [frames] 帧，发送总线恢复为空，避免再分配四条整曲数组。 */
    internal fun finishLoop(frames: Int) {
        require(frames in 0..length)
        length = frames
        sendLeft.fill(0.0, 0, frames)
        sendRight.fill(0.0, 0, frames)
    }

    fun add(index: Int, l: Double, r: Double) {
        left[index] += l
        right[index] += r
    }

    fun addMono(index: Int, value: Double) {
        left[index] += value
        right[index] += value
    }

    /** 写入干声，同时按 [send] 比例复制到混响总线。 */
    fun addWithSend(index: Int, l: Double, r: Double, send: Double) {
        left[index] += l
        right[index] += r
        if (send != 0.0) {
            sendLeft[index] += l * send
            sendRight[index] += r * send
        }
    }

    fun mixReverb(sampleRate: Int, wet: Double, roomSize: Double, damping: Double, width: Double, preDelay: Double) {
        if (wet <= 0.0) return
        val reverb = Freeverb(sampleRate, roomSize, damping, width, preDelay)
        // Freeverb 内部输入增益是 0.0075，湿声相对干声偏小；这里统一补偿。
        val trim = wet * 26.0
        for (i in 0 until length) {
            reverb.process(sendLeft[i], sendRight[i])
            left[i] += reverb.wetLeft * trim
            right[i] += reverb.wetRight * trim
        }
    }

    /** 升到立体声（单声道样本按 1:1 写入）。 */
    fun copyToInterleaved(): DoubleArray {
        val out = DoubleArray(length * 2)
        for (i in 0 until length) {
            out[i * 2] = left[i]
            out[i * 2 + 1] = right[i]
        }
        return out
    }

    fun peak(): Double {
        var p = 0.0
        for (i in 0 until length) {
            p = max(p, max(abs(left[i]), abs(right[i])))
        }
        return p
    }

    fun rms(): Double {
        if (length == 0) return 0.0
        var sum = 0.0
        for (i in 0 until length) {
            sum += left[i] * left[i] + right[i] * right[i]
        }
        return sqrt(sum / (length * 2.0))
    }

    /** 中侧处理：宽度 1 = 原样，<1 收窄，>1 拉宽。 */
    fun stereoWidth(width: Double) {
        val w = width.coerceIn(0.0, 2.0)
        for (i in 0 until length) {
            val mid = (left[i] + right[i]) * 0.5
            val side = (left[i] - right[i]) * 0.5 * w
            left[i] = mid + side
            right[i] = mid - side
        }
    }
}

/** 母带：去直流 → 低频单声道 → 饱和 → 轻压缩 → 淡入淡出 → 限幅 → 归一化。 */
object Master {
    fun finish(
        mix: StereoMix,
        sampleRate: Int,
        targetPeakDbfs: Double = -1.0,
        fadeInSeconds: Double = 0.01,
        fadeOutSeconds: Double = 0.2,
        drive: Double = 1.2,
        compression: Boolean = true,
        width: Double = 1.0,
        compressionThresholdDb: Double = -17.0,
        compressionRatio: Double = 2.2,
        monoBelowHz: Double = 0.0,
        limiter: Boolean = false,
        limiterReleaseMs: Double = 130.0,
    ) {
        if (mix.length == 0) return
        dcBlock(mix, sampleRate)
        // 低频收成单声道：立体声的次低频在小音箱 / 单声道总线上会互相抵消。
        if (monoBelowHz > 0.0) monoBass(mix, sampleRate, monoBelowHz)
        if (width != 1.0) mix.stereoWidth(width)
        if (drive > 0.0) {
            for (i in 0 until mix.length) {
                mix.left[i] = saturateAsym(mix.left[i], drive)
                mix.right[i] = saturateAsym(mix.right[i], drive)
            }
        }
        if (compression) {
            // 先在固定电平上压缩，避免"层混得越响、压得越狠"导致不同 seed 动态不一致。
            normalize(mix, -6.0)
            compress(
                mix, sampleRate,
                thresholdDb = compressionThresholdDb,
                ratio = compressionRatio,
                attackMs = 12.0,
                releaseMs = 260.0,
            )
        }
        applyFades(mix, sampleRate, fadeInSeconds, fadeOutSeconds)
        // 限幅器放在淡入淡出之后：它只削越界的尖峰，不会把重音压平。
        if (limiter) LookaheadLimiter.apply(mix, sampleRate, targetPeakDbfs, limiterReleaseMs)
        normalize(mix, targetPeakDbfs)
    }

    fun dcBlock(mix: StereoMix, sampleRate: Int) {
        val hpL = Biquad().apply { highpass(22.0, 0.7, sampleRate.toDouble()) }
        val hpR = Biquad().apply { highpass(22.0, 0.7, sampleRate.toDouble()) }
        for (i in 0 until mix.length) {
            mix.left[i] = hpL.process(mix.left[i])
            mix.right[i] = hpR.process(mix.right[i])
        }
    }

    fun compress(
        mix: StereoMix,
        sampleRate: Int,
        thresholdDb: Double = -18.0,
        ratio: Double = 2.5,
        attackMs: Double = 10.0,
        releaseMs: Double = 250.0,
    ) {
        val attack = exp(-1.0 / (sampleRate * attackMs / 1000.0))
        val release = exp(-1.0 / (sampleRate * releaseMs / 1000.0))
        var envelope = 0.0
        val slope = 1.0 - 1.0 / ratio.coerceAtLeast(1.0)
        for (i in 0 until mix.length) {
            val level = max(abs(mix.left[i]), abs(mix.right[i]))
            envelope = if (level > envelope) {
                attack * envelope + (1.0 - attack) * level
            } else {
                release * envelope + (1.0 - release) * level
            }
            val envelopeDb = 20.0 * log10(envelope.coerceAtLeast(1e-7))
            val over = envelopeDb - thresholdDb
            val gain = if (over <= 0.0) 1.0 else dbToGain(-over * slope)
            mix.left[i] *= gain
            mix.right[i] *= gain
        }
    }

    fun applyFades(mix: StereoMix, sampleRate: Int, fadeInSeconds: Double, fadeOutSeconds: Double) {
        val fadeIn = (fadeInSeconds * sampleRate).toInt().coerceIn(0, mix.length)
        for (i in 0 until fadeIn) {
            val g = i.toDouble() / fadeIn
            mix.left[i] *= g
            mix.right[i] *= g
        }
        val fadeOut = (fadeOutSeconds * sampleRate).toInt().coerceIn(0, mix.length)
        for (k in 0 until fadeOut) {
            val i = mix.length - 1 - k
            val g = k.toDouble() / fadeOut
            mix.left[i] *= g
            mix.right[i] *= g
        }
    }

    fun normalize(mix: StereoMix, targetPeakDbfs: Double) {
        val peak = mix.peak()
        if (peak <= 1e-9) return
        val target = dbToGain(targetPeakDbfs)
        val gain = target / peak
        for (i in 0 until mix.length) {
            mix.left[i] *= gain
            mix.right[i] *= gain
        }
    }
}

/** 频段能量占比：用来机械地检查"有没有低频压迫感 / 高频刺不刺"。 */
data class BandEnergy(
    val sub: Double,    // < 60 Hz
    val low: Double,    // 60–250 Hz
    val mid: Double,    // 250 Hz – 2 kHz
    val high: Double,   // 2 kHz – 8 kHz
    val air: Double,    // > 8 kHz
) {
    fun describe(): String = "sub %.1f%% / low %.1f%% / mid %.1f%% / high %.1f%% / air %.1f%%".format(
        sub * 100, low * 100, mid * 100, high * 100, air * 100,
    )

    /** 各频段相对总能量的电平（dB）：比百分比更容易判断"高频是不是太弱"。 */
    fun levels(): String {
        fun level(value: Double): Double = 10.0 * log10(value.coerceAtLeast(1e-7))
        return "sub %+.1f / low %+.1f / mid %+.1f / high %+.1f / air %+.1f dB".format(
            level(sub), level(low), level(mid), level(high), level(air),
        )
    }
}

/** 逐秒 RMS（dBFS），用来观察"是否越来越压"。 */
fun secondBySecondRms(samples: DoubleArray, channels: Int, sampleRate: Int): List<Double> {
    return secondBySecondStats(samples, channels, sampleRate).map { it.rmsDb }
}

/** 逐秒统计：响度、质心、低频占比。 */
data class SecondStats(val rmsDb: Double, val centroidHz: Double, val lowRatio: Double)

fun secondBySecondStats(samples: DoubleArray, channels: Int, sampleRate: Int): List<SecondStats> {
    val frames = samples.size / channels
    val seconds = frames / sampleRate
    val fftSize = 2048
    val result = ArrayList<SecondStats>(seconds)
    val real = DoubleArray(fftSize)
    val imag = DoubleArray(fftSize)
    val window = DoubleArray(fftSize) { 0.5 - 0.5 * kotlin.math.cos(TAU * it / (fftSize - 1)) }
    for (s in 0 until seconds) {
        val start = s * sampleRate
        val end = min(frames, start + sampleRate)
        var sum = 0.0
        for (f in start until end) {
            for (c in 0 until channels) {
                val v = samples[f * channels + c]
                sum += v * v
            }
        }
        val count = (end - start) * channels
        var weighted = 0.0
        var magnitudeSum = 0.0
        var lowPower = 0.0
        var totalPower = 0.0
        var position = start
        while (position + fftSize <= end) {
            for (k in 0 until fftSize) {
                var mono = 0.0
                for (c in 0 until channels) mono += samples[(position + k) * channels + c]
                real[k] = mono / channels * window[k]
                imag[k] = 0.0
            }
            Fft.transform(real, imag)
            for (bin in 1 until fftSize / 2) {
                val freq = bin.toDouble() * sampleRate / fftSize
                val magnitude = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin])
                val power = magnitude * magnitude
                weighted += freq * magnitude
                magnitudeSum += magnitude
                totalPower += power
                if (freq < 250.0) lowPower += power
            }
            position += fftSize
        }
        result += SecondStats(
            rmsDb = gainToDb(sqrt(sum / count.coerceAtLeast(1))),
            centroidHz = if (magnitudeSum <= 1e-12) 0.0 else weighted / magnitudeSum,
            lowRatio = if (totalPower <= 1e-12) 0.0 else lowPower / totalPower,
        )
    }
    return result
}

/**
 * 频段能量：对整段做 4096 点 FFT，把所有帧的功率谱累加后分频段求和。
 * 少量帧（每 50 ms 一帧）就足够做统计，不需要全量 STFT。
 */
fun bandEnergy(samples: DoubleArray, channels: Int, sampleRate: Int): BandEnergy {
    val frames = samples.size / channels
    val fftSize = 4096
    val hop = sampleRate / 20
    if (frames < fftSize) return BandEnergy(0.0, 0.0, 0.0, 0.0, 0.0)
    val bands = DoubleArray(5)
    val real = DoubleArray(fftSize)
    val imag = DoubleArray(fftSize)
    val window = DoubleArray(fftSize) { 0.5 - 0.5 * kotlin.math.cos(TAU * it / (fftSize - 1)) }
    var start = 0
    while (start + fftSize <= frames) {
        for (k in 0 until fftSize) {
            var v = 0.0
            for (c in 0 until channels) v += samples[(start + k) * channels + c]
            real[k] = v / channels * window[k]
            imag[k] = 0.0
        }
        Fft.transform(real, imag)
        for (bin in 1 until fftSize / 2) {
            val freq = bin.toDouble() * sampleRate / fftSize
            val power = real[bin] * real[bin] + imag[bin] * imag[bin]
            when {
                freq < 60.0 -> bands[0] += power
                freq < 250.0 -> bands[1] += power
                freq < 2000.0 -> bands[2] += power
                freq < 8000.0 -> bands[3] += power
                else -> bands[4] += power
            }
        }
        start += hop
    }
    val total = bands.sum().coerceAtLeast(1e-12)
    return BandEnergy(bands[0] / total, bands[1] / total, bands[2] / total, bands[3] / total, bands[4] / total)
}

/** 频谱质心（Hz）：数值越高越"亮/刺"。 */
fun spectralCentroid(samples: DoubleArray, channels: Int, sampleRate: Int): Double {
    val frames = samples.size / channels
    val fftSize = 4096
    val hop = sampleRate / 20
    if (frames < fftSize) return 0.0
    val real = DoubleArray(fftSize)
    val imag = DoubleArray(fftSize)
    var weighted = 0.0
    var total = 0.0
    var start = 0
    while (start + fftSize <= frames) {
        for (k in 0 until fftSize) {
            var v = 0.0
            for (c in 0 until channels) v += samples[(start + k) * channels + c]
            real[k] = v / channels * (0.5 - 0.5 * kotlin.math.cos(TAU * k / (fftSize - 1)))
            imag[k] = 0.0
        }
        Fft.transform(real, imag)
        for (bin in 1 until fftSize / 2) {
            val freq = bin.toDouble() * sampleRate / fftSize
            val magnitude = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin])
            weighted += freq * magnitude
            total += magnitude
        }
        start += hop
    }
    return if (total <= 1e-12) 0.0 else weighted / total
}


// ---------------------------------------------------------------------------
// 节奏分析：把"我听出来有重音"变成可验证的数字
// ---------------------------------------------------------------------------

data class OnsetStats(
    /** 检测到的起音个数。 */
    val count: Int,
    /** 相邻起音间隔的中位数（秒）；没有足够起音时为 0。 */
    val medianInterval: Double,
    /** 最强起音 / 中位起音强度。> 1 说明有"重音"而不是均匀脉冲。 */
    val accentRatio: Double,
    /** 起音时间点（秒）。 */
    val times: List<Double>,
) {
    /** 由间隔反推的脉速（BPM）；只用于和配方里的 BPM 对照。 */
    val bpm: Double get() = if (medianInterval <= 1e-6) 0.0 else 60.0 / medianInterval
}

/**
 * 低频起音检测：短时能量对数的正向差分 + 峰值拾取。
 *
 * 为"低频重击"而调：先 160 Hz 低通，只数船体/低频的那一下，
 * 不把高频颗粒、推进器细响算成重音。再做 3 帧平滑与 0.2 s 最小间隔，
 * 避免把同一次撞击的几个频段算成多次。
 */
fun detectOnsets(
    samples: DoubleArray,
    channels: Int,
    sampleRate: Int,
    hop: Int = 256,
    window: Int = 1024,
): OnsetStats {
    val frames = samples.size / channels
    if (frames < window * 2) return OnsetStats(0, 0.0, 0.0, emptyList())
    val lowpass = Biquad().apply { lowpass(160.0, 0.7, sampleRate.toDouble()) }
    val mono = DoubleArray(frames)
    for (f in 0 until frames) {
        var v = 0.0
        for (c in 0 until channels) v += samples[f * channels + c]
        mono[f] = lowpass.process(v / channels)
    }
    val frameCount = (frames - window) / hop + 1
    val energy = DoubleArray(frameCount)
    for (f in 0 until frameCount) {
        val start = f * hop
        var sum = 0.0
        for (k in 0 until window) {
            val v = mono[start + k]
            sum += v * v
        }
        energy[f] = kotlin.math.ln(1e-9 + sum / window)
    }
    val rawFlux = DoubleArray(frameCount)
    for (f in 1 until frameCount) {
        val d = energy[f] - energy[f - 1]
        rawFlux[f] = if (d > 0.0) d else 0.0
    }
    val flux = DoubleArray(frameCount)
    for (f in 1 until frameCount - 1) {
        flux[f] = (rawFlux[f - 1] + 2.0 * rawFlux[f] + rawFlux[f + 1]) / 4.0
    }
    val mean = flux.average()
    val variance = flux.sumOf { (it - mean) * (it - mean) } / flux.size
    val threshold = mean + 1.0 * kotlin.math.sqrt(variance).coerceAtLeast(1e-9)
    val minGapFrames = (0.20 * sampleRate / hop).toInt().coerceAtLeast(2)
    val peaks = ArrayList<Int>()
    for (f in 2 until frameCount - 2) {
        val v = flux[f]
        if (v < threshold) continue
        if (v < flux[f - 1] || v < flux[f + 1] || v < flux[f - 2] || v < flux[f + 2]) continue
        val last = peaks.lastOrNull()
        if (last != null && f - last < minGapFrames) {
            if (v > flux[last]) peaks[peaks.size - 1] = f
            continue
        }
        peaks += f
    }
    if (peaks.size < 2) {
        return OnsetStats(peaks.size, 0.0, 0.0, peaks.map { it * hop.toDouble() / sampleRate })
    }
    val strengths = peaks.map { flux[it] }.sorted()
    val medianStrength = strengths[strengths.size / 2].coerceAtLeast(1e-9)
    val intervals = peaks.zipWithNext { a, b -> (b - a).toDouble() * hop / sampleRate }.sorted()
    return OnsetStats(
        count = peaks.size,
        medianInterval = intervals[intervals.size / 2],
        accentRatio = strengths.last() / medianStrength,
        times = peaks.map { it * hop.toDouble() / sampleRate },
    )
}
