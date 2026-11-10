package com.spacetraveler.predev.audio.dsp

/**
 * 确定性白噪声。
 *
 * ## 为什么不用 `java.util.Random`
 *
 * `Random` 的算法在不同 JDK 版本上**不保证**一致；本项目要求"同 seed 同字节"，
 * 所以用一个写死的 xorshift64*。它周期足够长（2⁶⁴-1），对音效合成绰绰有余。
 */
class Noise(seed: Long) {

    /** 内部状态；为 0 时 xorshift 会卡死，构造时兜底。 */
    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

    /** 下一个样本，范围 `[-1, 1)`。 */
    fun next(): Double {
        state = state xor (state ushr 12)
        state = state xor (state shl 25)
        state = state xor (state ushr 27)
        val value = state * 2685821657736338717L
        return (value ushr 11).toDouble() / 4503599627370496.0 - 1.0
    }

    /**
     * 粉红噪声（一阶滤波近似）：能量更偏低频，听感更像"风声 / 大气"。
     *
     * 用的是 Paul Kellet 的经典三极点近似，系数固定，跨平台一致。
     */
    fun nextPink(): Double {
        val white = next()
        b0 = 0.99765 * b0 + white * 0.0990460
        b1 = 0.96300 * b1 + white * 0.2965164
        b2 = 0.57000 * b2 + white * 1.0526913
        return (b0 + b1 + b2 + white * 0.1848) * 0.25
    }

    private var b0 = 0.0
    private var b1 = 0.0
    private var b2 = 0.0
}
