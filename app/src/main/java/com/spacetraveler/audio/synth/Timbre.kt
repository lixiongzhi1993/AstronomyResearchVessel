// 音色基调（palette）：seed 选中的"底色"。
//
// 为什么需要这一层：2026-12 用户反馈"seed 几乎不影响结果"。
// 之前 seed 只改根音、调式、几个时间点——所有声音仍出自同一条
// "锯齿 + 低通" 的铺底，听感自然差不多。现在 seed 直接决定：
//   · 泛音结构（哪些次谐波强、有没有不谐波分量）
//   · 失谐宽度、气息噪声比例、空气层强度
//   · 起音快慢、混响尺度、次低音的驱动量
// 于是"换 seed"等于换一件乐器 / 换一种空间，而不只是移个调。
//
// 实现上用**单周期波表**：把泛音权重预先合成为一张 2048 点表，
// 每个声部只做两次查表插值。比逐次谐波算 sin 便宜两个数量级，
// 又不像"锯齿 + 低通"那样所有音色都长一个样。
package com.spacetraveler.audio.synth

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * 一件"乐器"的性格。
 *
 * @property partials 第 k 个元素是第 k+1 次谐波的幅度（k=0 即基频）。
 * @property inharmonicRatios 额外的不谐波分量（相对基频的倍数），用于金属/钟体。
 * @property detuneCents 两个振荡器之间的失谐，单位音分；越大越"宽"。
 * @property noiseMix 气息噪声混入比例，给"空灵"一点呼吸。
 * @property airLevel 高频空气层强度。
 * @property attackBias 0 = 直接涌起，1 = 很慢地浮上来。
 * @property reverbScale 混响尺度倍率。
 * @property bassDrive 次低音层的 tanh 驱动量（决定谐波厚度）。
 * @property shimmerLevel 高八度"光晕"层强度。
 * @property cutoffScale 铺底滤波器基准截止的倍率。
 */
data class Palette(
    val name: String,
    val partials: DoubleArray,
    val inharmonicRatios: DoubleArray = DoubleArray(0),
    val inharmonicGains: DoubleArray = DoubleArray(0),
    val detuneCents: Double = 6.0,
    val noiseMix: Double = 0.0,
    val airLevel: Double = 0.3,
    val attackBias: Double = 0.5,
    val reverbScale: Double = 1.0,
    val bassDrive: Double = 1.8,
    val shimmerLevel: Double = 0.5,
    val cutoffScale: Double = 1.0,
    /** 是否适合给跃迁段的重音当"铜管/号角"音源。 */
    val usableForImpact: Boolean = true,
)

object Palettes {

    /** 七种底色：从"冰"到"铜"，听感差别要大到盲听能分辨。 */
    val ALL: List<Palette> = listOf(
        Palette(
            name = "冰晶玻璃",
            // 只留奇次谐波：空、薄、像被敲的玻璃管
            partials = doubleArrayOf(1.0, 0.06, 0.55, 0.05, 0.31, 0.03, 0.17, 0.02),
            detuneCents = 4.0,
            noiseMix = 0.03,
            airLevel = 0.60,
            attackBias = 0.30,
            reverbScale = 1.15,
            bassDrive = 1.35,
            shimmerLevel = 0.85,
            cutoffScale = 1.40,
            usableForImpact = false,
        ),
        Palette(
            name = "深海铜管",
            // 全谐波、低次强：厚、暖、像远处的低音号
            partials = doubleArrayOf(1.0, 0.62, 0.48, 0.34, 0.26, 0.18, 0.12, 0.08, 0.05),
            detuneCents = 9.0,
            noiseMix = 0.02,
            airLevel = 0.22,
            attackBias = 0.55,
            reverbScale = 1.0,
            bassDrive = 2.1,
            shimmerLevel = 0.35,
            cutoffScale = 0.85,
        ),
        Palette(
            name = "星云弦簇",
            // 近似锯齿的缓降谐波 + 大失谐：弦乐团的"沙沙"
            partials = doubleArrayOf(1.0, 0.50, 0.34, 0.25, 0.20, 0.16, 0.13, 0.10, 0.08, 0.06),
            detuneCents = 14.0,
            noiseMix = 0.04,
            airLevel = 0.32,
            attackBias = 0.70,
            reverbScale = 1.10,
            bassDrive = 1.65,
            shimmerLevel = 0.45,
            cutoffScale = 0.95,
        ),
        Palette(
            name = "共鸣金属",
            // 谐波很弱、不谐波很强：像被弓擦到的钢板
            partials = doubleArrayOf(0.35, 0.10, 0.20, 0.05, 0.10),
            inharmonicRatios = doubleArrayOf(1.0, 2.37, 3.83, 5.42),
            inharmonicGains = doubleArrayOf(0.50, 0.34, 0.20, 0.10),
            detuneCents = 3.0,
            noiseMix = 0.02,
            airLevel = 0.38,
            attackBias = 0.28,
            reverbScale = 1.25,
            bassDrive = 1.55,
            shimmerLevel = 0.60,
            cutoffScale = 1.10,
        ),
        Palette(
            name = "管风琴穹顶",
            // 拉杆风琴：只有 1/2/3/4/6/8/10 次谐波
            partials = doubleArrayOf(1.0, 0.55, 0.42, 0.30, 0.0, 0.18, 0.0, 0.12, 0.0, 0.07),
            detuneCents = 2.5,
            noiseMix = 0.01,
            airLevel = 0.20,
            attackBias = 0.45,
            reverbScale = 1.05,
            bassDrive = 2.2,
            shimmerLevel = 0.30,
            cutoffScale = 0.90,
        ),
        Palette(
            name = "幽灵合唱",
            // 少谐波 + 多气息 + 大失谐：一团"人声一样"的雾
            partials = doubleArrayOf(1.0, 0.45, 0.30, 0.12, 0.06),
            detuneCents = 18.0,
            noiseMix = 0.11,
            airLevel = 0.50,
            attackBias = 0.80,
            reverbScale = 1.30,
            bassDrive = 1.30,
            shimmerLevel = 0.55,
            cutoffScale = 1.05,
        ),
        Palette(
            name = "极简穹顶",
            // 几乎只有基频：最"空"，靠混响与空气撑场面
            partials = doubleArrayOf(1.0, 0.18, 0.06, 0.02),
            detuneCents = 5.0,
            noiseMix = 0.02,
            airLevel = 0.55,
            attackBias = 0.85,
            reverbScale = 1.40,
            bassDrive = 1.20,
            shimmerLevel = 0.40,
            cutoffScale = 1.25,
            usableForImpact = false,
        ),
    )

    /** 跃迁音效：只用"敲得响"的几种（玻璃太脆、极简太软，都不适合当号角）。 */
    val impactPool: List<Palette> = ALL.filter { it.usableForImpact }
}

/**
 * 单周期波表。
 *
 * 2048 点是"够用且便宜"的折中：基频最低 ~30 Hz，一个周期 1600 个采样，
 * 查表插值的误差远小于人耳能分辨的谐波失真；
 * 表长是 2 的幂，回绕用 `and (size-1)`，比取模快。
 */
class Wavetable private constructor(private val data: DoubleArray) {
    val size: Int = data.size

    fun sample(phase: Double): Double {
        val wrapped = phase - floor(phase)
        val position = wrapped * size
        val index = position.toInt()
        val next = (index + 1) and (size - 1)
        val fraction = position - index
        return data[index and (size - 1)] + (data[next] - data[index and (size - 1)]) * fraction
    }

    companion object {
        fun of(palette: Palette, size: Int = 2048): Wavetable = fromPartials(palette.partials, size)

        /** 直接给一组谐波幅度造表；人声的"声带脉冲"用这个。 */
        fun fromPartials(partials: DoubleArray, size: Int = 2048): Wavetable {
            val data = DoubleArray(size)
            for (k in partials.indices) {
                val amplitude = partials[k]
                if (amplitude == 0.0) continue
                val harmonic = k + 1
                if (harmonic >= size / 2) break
                val step = TAU * harmonic / size
                for (i in 0 until size) {
                    data[i] += amplitude * sin(step * i)
                }
            }
            var peak = 1e-9
            for (v in data) {
                val a = abs(v)
                if (a > peak) peak = a
            }
            for (i in data.indices) data[i] /= peak
            return Wavetable(data)
        }
    }
}

/** 音分的频率比。 */
fun centsRatio(cents: Double): Double = Math.pow(2.0, cents / 1200.0)

/** 跃迁段重音用的和声骨架：由 seed 选，保证不出现"诡异"的三全音。 */
enum class BraamChord(val label: String, val ratios: DoubleArray) {
    PURE("根音 + 五度", doubleArrayOf(1.0, 1.5, 2.0)),
    POWER("根音 + 五度 + 双八度", doubleArrayOf(1.0, 1.5, 2.0, 3.0)),
    MINOR("小三和弦", doubleArrayOf(1.0, 1.1892, 1.4983, 2.0)),
    QUARTAL("四度堆叠", doubleArrayOf(1.0, 1.3348, 1.7818, 2.0)),
}
