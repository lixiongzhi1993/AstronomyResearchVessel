// 音效实验室的 DSP 基础件。
//
// 全部用纯 JVM 手写，不引入第三方音频库：滤波器、噪声、振荡器、混响、FFT。
// 目标不是"通用音频框架"，而是够用来做两种声音：
//   1. 跃迁出口 → 急速逼近恒星（压迫感）
//   2. 停靠恒星附近（宏大背景乐）
package com.spacetraveler.audio.synth

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** 固定 48 kHz：素材要进游戏混音总线，和父项目保持同一采样率。 */
const val LAB_SAMPLE_RATE = 48_000

const val TAU: Double = 2.0 * PI

// ---------------------------------------------------------------------------
// 随机数：同一 seed 必须复现同一段音频（用户反馈"上一版更好"时要能回去）
// ---------------------------------------------------------------------------

/** SplitMix64：无依赖、无状态泄漏、跨版本稳定。 */
class Rng(seed: Long) {
    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15UL.toLong() else seed
    private var spare: Double = Double.NaN

    fun nextLong(): Long {
        var z = state + 0x9E3779B97F4A7C15UL.toLong()
        state = z
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
        return z xor (z ushr 31)
    }

    /** [0, 1)。 */
    fun nextDouble(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53))

    fun between(min: Double, max: Double): Double = min + (max - min) * nextDouble()

    /** 闭区间整数。 */
    fun intBetween(min: Int, max: Int): Int {
        if (max <= min) return min
        return (min + nextDouble() * (max - min + 1)).toInt().coerceAtMost(max)
    }

    fun chance(probability: Double): Boolean = nextDouble() < probability

    fun <T> pick(items: List<T>): T = items[(nextDouble() * items.size).toInt().coerceIn(0, items.size - 1)]

    /** 标准正态；用于给参数加"自然抖动"。 */
    fun gaussian(): Double {
        val cached = spare
        if (!cached.isNaN()) {
            spare = Double.NaN
            return cached
        }
        while (true) {
            val u = between(-1.0, 1.0)
            val v = between(-1.0, 1.0)
            val s = u * u + v * v
            if (s > 1e-12 && s < 1.0) {
                val factor = sqrt(-2.0 * ln(s) / s)
                spare = v * factor
                return u * factor
            }
        }
    }
}

/**
 * 按"维度盐"从 seed 里挑一项。
 *
 * 为什么不直接用 `Rng` 的第一次抽样：那样"挑音色"会占用随机流，
 * 之后任何一处新增的 `nextDouble()` 都会把整首曲子的音色、调式全部重掷。
 * 这里每个决策维度用独立的盐，互不干扰，也保证相邻 seed 不会撞同一个选择。
 */
fun <T> seededPick(seed: Long, salt: Long, items: List<T>): T {
    require(items.isNotEmpty()) { "seededPick 需要至少一项" }
    var z = seed * 0x9E3779B97F4A7C15UL.toLong() + salt
    z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
    z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
    z = z xor (z ushr 31)
    val unit = (z ushr 11).toDouble() / (1L shl 53).toDouble()
    return items[(unit * items.size).toInt().coerceIn(0, items.size - 1)]
}

/** 同上，取整数区间（闭区间）。 */
fun seededInt(seed: Long, salt: Long, min: Int, max: Int): Int {
    if (max <= min) return min
    var z = seed * 0x9E3779B97F4A7C15UL.toLong() + salt
    z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
    z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
    z = z xor (z ushr 31)
    val unit = (z ushr 11).toDouble() / (1L shl 53).toDouble()
    return (min + unit * (max - min + 1)).toInt().coerceIn(min, max)
}

// ---------------------------------------------------------------------------
// 噪声
// ---------------------------------------------------------------------------

class WhiteNoise(private val rng: Rng) {
    fun next(): Double = rng.between(-1.0, 1.0)
}

/** Paul Kellet 粉红噪声：比白噪声"厚"，适合风压、引力咆哮。 */
class PinkNoise(private val rng: Rng) {
    private var b0 = 0.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var b3 = 0.0
    private var b4 = 0.0
    private var b5 = 0.0
    private var b6 = 0.0

    fun next(): Double {
        val white = rng.between(-1.0, 1.0)
        b0 = 0.99886 * b0 + white * 0.0555179
        b1 = 0.99332 * b1 + white * 0.0750759
        b2 = 0.96900 * b2 + white * 0.1538520
        b3 = 0.86650 * b3 + white * 0.3104856
        b4 = 0.55000 * b4 + white * 0.5329522
        b5 = -0.7616 * b5 - white * 0.0168980
        val pink = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362
        b6 = white * 0.115926
        return pink * 0.11
    }
}

/** 布朗噪声：低频更沉，用来铺"船体被引力压住"的底。 */
class BrownNoise(private val rng: Rng) {
    private var state = 0.0

    fun next(): Double {
        state = (state + rng.between(-1.0, 1.0) * 0.02) * 0.998
        state = state.coerceIn(-1.0, 1.0)
        return state * 3.4
    }
}

// ---------------------------------------------------------------------------
// 振荡器
// ---------------------------------------------------------------------------

/** 相位累加器，单位是"圈"（0..1）。 */
class Phase(var frequencyHz: Double = 440.0, private val sampleRate: Double = LAB_SAMPLE_RATE.toDouble()) {
    var value: Double = 0.0

    /** 推进一个采样，返回当前相位。 */
    fun next(): Double {
        value += frequencyHz / sampleRate
        if (value >= 1.0) value -= 1.0
        if (value < 0.0) value += 1.0
        return value
    }

    fun setFrequency(hz: Double) {
        frequencyHz = hz
    }
}

/** polyBLEP 修正，压锯齿波在高频段的混叠。 */
fun polyBlep(t: Double, dt: Double): Double {
    if (dt <= 0.0) return 0.0
    return when {
        t < dt -> {
            val x = t / dt
            x + x - x * x - 1.0
        }
        t > 1.0 - dt -> {
            val x = (t - 1.0) / dt
            x * x + x + x + 1.0
        }
        else -> 0.0
    }
}

fun sawSample(t: Double, dt: Double): Double = 2.0 * t - 1.0 - polyBlep(t, dt)

// ---------------------------------------------------------------------------
// 滤波器
// ---------------------------------------------------------------------------

/**
 * 二阶状态变量滤波器（TPT / Simper）。
 *
 * 每 16~64 个采样调用一次 [update]，逐采样 [process]，比每采样算 tan 快得多，
 * 又不会像固定 biquad 那样在扫频时抽风声。
 */
class Svf {
    private var g = 0.0
    private var k = 1.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var a3 = 0.0
    private var ic1 = 0.0
    private var ic2 = 0.0

    var low: Double = 0.0
        private set
    var band: Double = 0.0
        private set
    var high: Double = 0.0
        private set

    fun update(cutoffHz: Double, q: Double, sampleRate: Double) {
        val fc = cutoffHz.coerceIn(8.0, sampleRate * 0.45)
        g = tan(PI * fc / sampleRate)
        k = 1.0 / q.coerceIn(0.05, 40.0)
        a1 = 1.0 / (1.0 + g * (g + k))
        a2 = g * a1
        a3 = g * a2
    }

    fun process(x: Double): Double {
        val v3 = x - ic2
        val v1 = a1 * ic1 + a2 * v3
        val v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2.0 * v1 - ic1
        ic2 = 2.0 * v2 - ic2
        low = v2
        band = v1
        high = x - k * v1 - v2
        return low
    }

    fun reset() {
        ic1 = 0.0
        ic2 = 0.0
        low = 0.0
        band = 0.0
        high = 0.0
    }
}

/** RBJ 双二阶：固定截止频率的场合（去直流、切超低频）用它。 */
class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun lowpass(freq: Double, q: Double, sampleRate: Double) {
        val w0 = TAU * freq.coerceIn(8.0, sampleRate * 0.45) / sampleRate
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.05))
        val cosw = cos(w0)
        val a0 = 1.0 + alpha
        b0 = (1.0 - cosw) / 2.0 / a0
        b1 = (1.0 - cosw) / a0
        b2 = b0
        a1 = -2.0 * cosw / a0
        a2 = (1.0 - alpha) / a0
    }

    fun highpass(freq: Double, q: Double, sampleRate: Double) {
        val w0 = TAU * freq.coerceIn(8.0, sampleRate * 0.45) / sampleRate
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.05))
        val cosw = cos(w0)
        val a0 = 1.0 + alpha
        b0 = (1.0 + cosw) / 2.0 / a0
        b1 = -(1.0 + cosw) / a0
        b2 = b0
        a1 = -2.0 * cosw / a0
        a2 = (1.0 - alpha) / a0
    }

    fun bandpass(freq: Double, q: Double, sampleRate: Double) {
        val w0 = TAU * freq.coerceIn(8.0, sampleRate * 0.45) / sampleRate
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.05))
        val cosw = cos(w0)
        val a0 = 1.0 + alpha
        b0 = alpha / a0
        b1 = 0.0
        b2 = -alpha / a0
        a1 = -2.0 * cosw / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y
    }
}

// ---------------------------------------------------------------------------
// 延迟 / 调制
// ---------------------------------------------------------------------------

class DelayLine(maxSamples: Int) {
    private val buffer = DoubleArray(maxSamples.coerceAtLeast(4))
    private var writeIndex = 0

    fun write(x: Double) {
        buffer[writeIndex] = x
        writeIndex++
        if (writeIndex >= buffer.size) writeIndex = 0
    }

    fun read(delaySamples: Double): Double {
        val size = buffer.size
        val delay = delaySamples.coerceIn(1.0, (size - 2).toDouble())
        var position = writeIndex - delay
        while (position < 0.0) position += size
        // 浮点误差可能让 position 恰好等于 size（例如 1632.0 - 1632.0000000000002 + 9600）。
        if (position >= size) position -= size
        val i0 = position.toInt().coerceIn(0, size - 1)
        val fraction = position - i0
        val i1 = if (i0 + 1 >= size) 0 else i0 + 1
        return buffer[i0] * (1.0 - fraction) + buffer[i1] * fraction
    }
}

/** 慢速合唱：给铺底和弦加宽度，避免"两根正弦叠在一起"的干瘪感。 */
class Chorus(
    private val sampleRate: Int,
    private val delayMs: Double = 18.0,
    private val depthMs: Double = 6.0,
    rateHz: Double = 0.21,
) {
    private val line = DelayLine((sampleRate * 0.08).toInt().coerceAtLeast(64))
    private val increment = rateHz / sampleRate
    private var phase = 0.0

    fun process(x: Double): Double {
        line.write(x)
        phase += increment
        if (phase >= 1.0) phase -= 1.0
        val delay = (delayMs + depthMs * sin(TAU * phase)) * sampleRate / 1000.0
        return line.read(delay)
    }
}

// ---------------------------------------------------------------------------
// Freeverb
// ---------------------------------------------------------------------------

/**
 * Freeverb 风格的大厅混响。
 *
 * 立体声输入 → 8 个并联梳状 + 4 个全通（左右两套，错开 23 个采样）。
 * 只做"湿声"输出，干湿比交给调用方，便于把低频留在干声里。
 */
class Freeverb(
    sampleRate: Int,
    roomSize: Double = 0.86,
    damping: Double = 0.35,
    width: Double = 1.0,
    preDelaySeconds: Double = 0.02,
) {
    private val scale = sampleRate / 44100.0
    private val feedback = roomSize.coerceIn(0.0, 1.0) * 0.28 + 0.7
    private val damp1 = damping.coerceIn(0.0, 1.0) * 0.4
    private val damp2 = 1.0 - damp1
    private val wet1 = width.coerceIn(0.0, 1.0) / 2.0 + 0.5
    private val wet2 = (1.0 - width.coerceIn(0.0, 1.0)) / 2.0

    private val combsL = COMB_TUNING.map { Comb((it * scale).toInt().coerceAtLeast(8)) }
    private val combsR = COMB_TUNING.map { Comb(((it + 23) * scale).toInt().coerceAtLeast(8)) }
    private val allpassL = ALLPASS_TUNING.map { Allpass((it * scale).toInt().coerceAtLeast(4)) }
    private val allpassR = ALLPASS_TUNING.map { Allpass(((it + 23) * scale).toInt().coerceAtLeast(4)) }

    private val preDelayL = DelayLine((sampleRate * 0.2).toInt())
    private val preDelayR = DelayLine((sampleRate * 0.2).toInt())
    private val preDelaySamples = (preDelaySeconds * sampleRate).coerceAtLeast(1.0)

    private val hpL = Biquad().apply { highpass(90.0, 0.7, sampleRate.toDouble()) }
    private val hpR = Biquad().apply { highpass(90.0, 0.7, sampleRate.toDouble()) }
    private val lpL = Biquad().apply { lowpass(10_000.0, 0.7, sampleRate.toDouble()) }
    private val lpR = Biquad().apply { lowpass(10_000.0, 0.7, sampleRate.toDouble()) }

    var wetLeft: Double = 0.0
        private set
    var wetRight: Double = 0.0
        private set

    fun process(left: Double, right: Double) {
        val input = (left + right) * 0.0075
        preDelayL.write(input)
        preDelayR.write(input)
        val inL = lpL.process(hpL.process(preDelayL.read(preDelaySamples)))
        val inR = lpR.process(hpR.process(preDelayR.read(preDelaySamples)))

        var outL = 0.0
        for (comb in combsL) outL += comb.process(inL, feedback, damp1, damp2)
        for (allpass in allpassL) outL = allpass.process(outL)

        var outR = 0.0
        for (comb in combsR) outR += comb.process(inR, feedback, damp1, damp2)
        for (allpass in allpassR) outR = allpass.process(outR)

        wetLeft = outL * wet1 + outR * wet2
        wetRight = outR * wet1 + outL * wet2
    }

    private class Comb(size: Int) {
        private val buffer = DoubleArray(size)
        private var index = 0
        private var store = 0.0

        fun process(input: Double, feedback: Double, damp1: Double, damp2: Double): Double {
            val output = buffer[index]
            store = output * damp2 + store * damp1
            buffer[index] = input + store * feedback
            index++
            if (index >= buffer.size) index = 0
            return output
        }
    }

    private class Allpass(size: Int) {
        private val buffer = DoubleArray(size)
        private var index = 0

        fun process(input: Double): Double {
            val buffered = buffer[index]
            val output = buffered - input
            buffer[index] = input + buffered * 0.5
            index++
            if (index >= buffer.size) index = 0
            return output
        }
    }

    companion object {
        private val COMB_TUNING = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val ALLPASS_TUNING = intArrayOf(556, 441, 341, 225)
    }
}

// ---------------------------------------------------------------------------
// FFT（频谱图用）
// ---------------------------------------------------------------------------

object Fft {
    /** 原地复数 FFT，长度必须是 2 的幂。 */
    fun transform(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        require(n > 0 && n and (n - 1) == 0) { "FFT 长度必须是 2 的幂：$n" }

        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        var length = 2
        while (length <= n) {
            val angle = -TAU / length
            val wReal = cos(angle)
            val wImag = sin(angle)
            var start = 0
            while (start < n) {
                var curReal = 1.0
                var curImag = 0.0
                val half = length shr 1
                for (k in 0 until half) {
                    val a = start + k
                    val b = a + half
                    val vReal = real[b] * curReal - imag[b] * curImag
                    val vImag = real[b] * curImag + imag[b] * curReal
                    real[b] = real[a] - vReal
                    imag[b] = imag[a] - vImag
                    real[a] += vReal
                    imag[a] += vImag
                    val nextReal = curReal * wReal - curImag * wImag
                    curImag = curReal * wImag + curImag * wReal
                    curReal = nextReal
                }
                start += length
            }
            length = length shl 1
        }
    }
}

// ---------------------------------------------------------------------------
// 常用工具
// ---------------------------------------------------------------------------

fun midiToHz(midi: Double): Double = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun noteName(midi: Int): String {
    val name = NOTE_NAMES[Math.floorMod(midi, 12)]
    val octave = Math.floorDiv(midi, 12) - 1
    return "$name$octave"
}

fun smoothstep(x: Double): Double {
    val t = x.coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

fun dbToGain(db: Double): Double = 10.0.pow(db / 20.0)

fun gainToDb(gain: Double): Double = 20.0 * log10(abs(gain).coerceAtLeast(1e-9))

/** 带增益补偿的软饱和；drive=1 时约等于原音量。 */
fun saturate(x: Double, drive: Double): Double {
    val d = drive.coerceIn(0.05, 20.0)
    return kotlin.math.tanh(d * x) / kotlin.math.tanh(d)
}

/** 轻微不对称饱和：多出偶次谐波，听起来"更脏、更重"。 */
fun saturateAsym(x: Double, drive: Double, bias: Double = 0.12): Double {
    val d = drive.coerceIn(0.05, 20.0)
    val v = kotlin.math.tanh(d * (x + bias * x * x))
    return v / kotlin.math.tanh(d)
}

fun clamp01(x: Double): Double = if (x < 0.0) 0.0 else if (x > 1.0) 1.0 else x

/** 以秒为单位的指数衰减包络。 */
fun expDecay(seconds: Double, tau: Double): Double = if (seconds <= 0.0) 0.0 else exp(-seconds / tau.coerceAtLeast(1e-4))
