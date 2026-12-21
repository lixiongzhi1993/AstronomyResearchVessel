// 动态与音色件：模态敲击、磁带抖动、前瞻限幅、低频单声道化。
//
// 参考的开源实现（只借思路，不拷代码——本仓库零第三方依赖）：
//   · Mutable Instruments elements/rings 的 modal resonator：一组带阻尼的谐振模态，
//     非谐波间距 + 高 Q，敲一下就有"金属被敲"的质感（STM32 部分 MIT）。
//   · Airwindows 的 Tape / Pressure 系列：磁带抖动（wow）与低频向上压缩的听感。
//   · 电影 boom 的标准做法：crack（几毫秒）+ body（200–600 ms）+ 30–60 Hz 下坠 sub + 长尾。
package com.spacetraveler.audio.synth

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 模态敲击：若干条"会自己衰减的正弦"叠在一起。
 *
 * 与旧的 `addBell` 的区别：
 *   · 间距是非谐波的（1 : 2.37 : 3.83 …），所以听起来是"金属/船体"，不是"音阶"；
 *   · 每条模态有独立衰减与轻微失谐，避免整块声音一起消失；
 *   · 起音处加 1–3 ms 的噪声，给出"被什么敲到了"的方位感。
 */
fun addModalStrike(
    mix: StereoMix,
    length: Int,
    sampleRate: Double,
    at: Double,
    baseHz: Double,
    amplitude: Double,
    decaySeconds: Double,
    pan: Double,
    send: Double,
    rng: Rng,
    brightness: Double = 0.5,
) {
    val start = (at * sampleRate).toInt()
    if (start >= length || amplitude <= 1e-6) return
    val ratios = doubleArrayOf(1.0, 2.37, 3.83, 5.42, 7.71)
    val gains = doubleArrayOf(1.0, 0.52, 0.30, 0.16, 0.08)
    val decays = doubleArrayOf(1.0, 0.60, 0.40, 0.26, 0.16)
    val phases = DoubleArray(ratios.size) { rng.nextDouble() }
    val detune = DoubleArray(ratios.size) { 1.0 + rng.between(-0.0035, 0.0035) }
    val angle = (pan.coerceIn(-1.0, 1.0) + 1.0) * PI / 4.0
    val gainL = cos(angle)
    val gainR = sin(angle)
    val total = (decaySeconds * 2.6 * sampleRate).toInt().coerceAtLeast(32)
    val hp = Biquad().apply { highpass(90.0, 0.7, sampleRate) }
    val strike = WhiteNoise(rng)
    val strikeHp = Biquad().apply { highpass(2400.0 + 2600.0 * brightness, 0.8, sampleRate) }
    for (k in 0 until total) {
        val i = start + k
        if (i >= length) break
        val t = k / sampleRate
        var v = 0.0
        for (p in ratios.indices) {
            val hz = baseHz * ratios[p] * detune[p]
            phases[p] += hz / sampleRate
            if (phases[p] >= 1.0) phases[p] -= 1.0
            v += sin(TAU * phases[p]) * gains[p] * exp(-t / (decays[p] * decaySeconds))
        }
        val click = strikeHp.process(strike.next()) * exp(-t / 0.0035) * (0.35 + 0.5 * brightness)
        v = hp.process(v) + click
        // 高频模态衰减更快：越亮越"薄"，避免长时间金属味堆在 3 kHz 以上
        val tilt = 1.0 - 0.35 * brightness * min(1.0, t / 0.5)
        v *= amplitude * tilt
        mix.addWithSend(i, v * gainL, v * gainR, send)
    }
}

/**
 * 磁带式抖动（wow）：用一条被低频调制的延迟线轻微"晃"信号。
 *
 * 只用在持续层（轰鸣 / 船体），不要用在重击上——那会把瞬态磨圆，
 * 重音失去"砸下来"的感觉。
 */
class TapeWow(
    private val sampleRate: Double,
    private val rateHz: Double,
    private val depthSeconds: Double,
    delaySeconds: Double = 0.011,
) {
    private val line = DelayLine((sampleRate * 0.08).toInt().coerceAtLeast(64))
    private val baseDelay = delaySeconds * sampleRate
    private var phase = 0.0

    fun process(x: Double): Double {
        line.write(x)
        phase += rateHz / sampleRate
        if (phase >= 1.0) phase -= 1.0
        val delay = baseDelay + depthSeconds * sampleRate * sin(TAU * phase)
        return line.read(delay.coerceAtLeast(1.0))
    }
}

/**
 * 前瞻限幅器。
 *
 * 为什么不用压缩器当最后一级：压缩器会按 release 把整段电平拉来拉去，
 * 重音的"峰值因数"（peak/RMS）会被磨平，听感变成"很响但没劲"。
 * 限幅器只在越界时动手，其余时间增益恒为 1，瞬态因此保得住。
 *
 * 实现是"反向扫描 + 慢释放"：等价于给每个采样准备足够长的前瞻，
 * 但只花 O(n) 时间，不需要 O(n·W) 的滑动最小值。
 */
object LookaheadLimiter {
    fun apply(
        mix: StereoMix,
        sampleRate: Int,
        ceilingDb: Double = -1.0,
        releaseMs: Double = 130.0,
    ) {
        if (mix.length == 0) return
        val ceiling = dbToGain(ceilingDb)
        val release = exp(-1.0 / (sampleRate * releaseMs / 1000.0))
        val gains = DoubleArray(mix.length)
        var gain = 1.0
        for (i in mix.length - 1 downTo 0) {
            val level = max(abs(mix.left[i]), abs(mix.right[i]))
            val need = if (level > ceiling) ceiling / level else 1.0
            gain = if (need < gain) need else need + (gain - need) * release
            gains[i] = gain
        }
        for (i in 0 until mix.length) {
            mix.left[i] *= gains[i]
            mix.right[i] *= gains[i]
        }
    }
}

/**
 * 低频单声道化：把 [cutoffHz] 以下的中侧分量去掉。
 *
 * 两个理由：次低频在立体声里相位不一致会互相抵消（小音箱上直接消失），
 * 而且游戏混音总线的 LFE 通常也是单声道。
 */
fun monoBass(mix: StereoMix, sampleRate: Int, cutoffHz: Double = 115.0) {
    if (cutoffHz <= 0.0 || mix.length == 0) return
    val lp = Biquad().apply { lowpass(cutoffHz, 0.7, sampleRate.toDouble()) }
    for (i in 0 until mix.length) {
        val mid = (mix.left[i] + mix.right[i]) * 0.5
        val side = (mix.left[i] - mix.right[i]) * 0.5
        val lowSide = lp.process(side)
        val sideHigh = side - lowSide
        mix.left[i] = mid + sideHigh
        mix.right[i] = mid - sideHigh
    }
}

/** 峰值因数（dB）：peak/RMS。越大越"打击性"，越小越像一堵墙。 */
fun crestFactorDb(samples: DoubleArray): Double {
    if (samples.isEmpty()) return 0.0
    var peak = 0.0
    var sum = 0.0
    for (v in samples) {
        val a = abs(v)
        if (a > peak) peak = a
        sum += v * v
    }
    val rms = kotlin.math.sqrt(sum / samples.size)
    return if (rms <= 1e-9) 0.0 else 20.0 * kotlin.math.log10(peak / rms)
}
