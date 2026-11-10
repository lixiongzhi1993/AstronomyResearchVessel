package com.spacetraveler.predev.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 立体声浮点缓冲（线性幅度，`[-1, 1]` 是正常听域，允许短暂超出交给母带处理）。
 *
 * ## 为什么不用 `short[]`
 *
 * 合成过程是**大量叠加**：几十个振荡器 + 噪声 + 混响，中间值经常超过 1。
 * 用整数缓冲会在每一次叠加时截断，得到的不是"响"，而是"脏"。
 * 全程 `Double`，只在写 WAV 时量化一次。
 */
class AudioBuffer(val sampleRate: Int, val frameCount: Int) {

    /** 左声道样本。 */
    val left = DoubleArray(frameCount)

    /** 右声道样本。 */
    val right = DoubleArray(frameCount)

    /** 时长（秒）。 */
    fun durationSeconds(): Double = frameCount.toDouble() / sampleRate

    /**
     * 按等功率声像写入一个样本。
     *
     * @param frame 帧下标；越界忽略。
     * @param value 线性幅度。
     * @param pan `-1` 全左、`0` 居中、`+1` 全右。
     */
    fun add(frame: Int, value: Double, pan: Double = 0.0) {
        if (frame !in 0 until frameCount) return
        val angle = (pan.coerceIn(-1.0, 1.0) + 1.0) * PI / 4.0
        left[frame] += value * cos(angle)
        right[frame] += value * sin(angle)
    }

    /** 整段增益（线性）。 */
    fun gain(factor: Double) {
        for (index in 0 until frameCount) {
            left[index] *= factor
            right[index] *= factor
        }
    }

    /** 整段增益（分贝）。 */
    fun gainDb(decibels: Double) = gain(10.0.pow(decibels / 20.0))

    /** 把另一段音频叠加进来；超出本缓冲末尾的部分被忽略。 */
    fun mix(other: AudioBuffer, offsetFrames: Int = 0, gain: Double = 1.0) {
        require(other.sampleRate == sampleRate) { "采样率不一致：$sampleRate vs ${other.sampleRate}" }
        for (index in 0 until other.frameCount) {
            val target = index + offsetFrames
            if (target !in 0 until frameCount) continue
            left[target] += other.left[index] * gain
            right[target] += other.right[index] * gain
        }
    }

    /** 去直流：减去均值。低频 drone 会带直流偏移，不去会让母带余量白丢。 */
    fun removeDcOffset() {
        val leftMean = left.average()
        val rightMean = right.average()
        for (index in 0 until frameCount) {
            left[index] -= leftMean
            right[index] -= rightMean
        }
    }

    /** 淡入（秒）：避免起点"咔"一声。 */
    fun fadeIn(seconds: Double) {
        val frames = (seconds * sampleRate).toInt().coerceIn(0, frameCount)
        for (index in 0 until frames) {
            val gain = index.toDouble() / frames
            left[index] *= gain
            right[index] *= gain
        }
    }

    /** 淡出（秒）。 */
    fun fadeOut(seconds: Double) {
        val frames = (seconds * sampleRate).toInt().coerceIn(0, frameCount)
        for (offset in 0 until frames) {
            val index = frameCount - 1 - offset
            val gain = offset.toDouble() / frames
            left[index] *= gain
            right[index] *= gain
        }
    }

    /** 峰值绝对值（线性）。 */
    fun peak(): Double {
        var maximum = 0.0
        for (index in 0 until frameCount) {
            maximum = max(maximum, abs(left[index]))
            maximum = max(maximum, abs(right[index]))
        }
        return maximum
    }

    /** 均方根（两声道合并）。 */
    fun rms(): Double {
        if (frameCount == 0) return 0.0
        var sum = 0.0
        for (index in 0 until frameCount) {
            sum += left[index] * left[index] + right[index] * right[index]
        }
        return sqrt(sum / (frameCount * 2.0))
    }

    /** 峰值因数（dB）：瞬态越强越大；> 20 dB 说明有突兀的撞击。 */
    fun crestFactorDb(): Double {
        val rms = rms()
        return if (rms <= 1e-12) 0.0 else 20.0 * kotlin.math.log10(peak() / rms)
    }

    /** 超过 [threshold] 的样本数（用于"有没有削波"）。 */
    fun clippedSamples(threshold: Double = 0.999): Int {
        var count = 0
        for (index in 0 until frameCount) {
            if (abs(left[index]) > threshold) count++
            if (abs(right[index]) > threshold) count++
        }
        return count
    }

    /** 下混成单声道（分析 / 单声道兼容性检查）。 */
    fun toMono(): DoubleArray {
        val mono = DoubleArray(frameCount)
        for (index in 0 until frameCount) mono[index] = (left[index] + right[index]) * 0.5
        return mono
    }

    /** 复制一段（秒）。越界部分按静音补齐，便于固定长度切片对比。 */
    fun slice(startSeconds: Double, endSeconds: Double): AudioBuffer {
        val start = (startSeconds * sampleRate).toInt()
        val end = (endSeconds * sampleRate).toInt()
        val result = AudioBuffer(sampleRate, (end - start).coerceAtLeast(0))
        for (index in 0 until result.frameCount) {
            val source = index + start
            if (source in 0 until frameCount) {
                result.left[index] = left[source]
                result.right[index] = right[source]
            }
        }
        return result
    }

    /** 左右声道相关系数（`1` 完全同相，`0` 无关，`-1` 反相）；检查单声道兼容性。 */
    fun channelCorrelation(): Double {
        var sumLeft = 0.0
        var sumRight = 0.0
        var sumProduct = 0.0
        for (index in 0 until frameCount) {
            sumLeft += left[index] * left[index]
            sumRight += right[index] * right[index]
            sumProduct += left[index] * right[index]
        }
        val denominator = sqrt(sumLeft * sumRight)
        return if (denominator < 1e-12) 1.0 else sumProduct / denominator
    }

    companion object {
        /** 静音缓冲。 */
        fun silent(sampleRate: Int, seconds: Double): AudioBuffer =
            AudioBuffer(sampleRate, (seconds * sampleRate).toInt().coerceAtLeast(1))
    }
}
