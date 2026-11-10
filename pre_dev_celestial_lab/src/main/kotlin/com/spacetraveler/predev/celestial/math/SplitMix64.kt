package com.spacetraveler.predev.celestial.math

/**
 * 确定性伪随机源（SplitMix64）。
 *
 * ## 为什么不用 `kotlin.random.Random`
 *
 * `Random` 的实现细节属于标准库，换 Kotlin / JVM 版本不保证给出同一串数；
 * 本项目要求"同 seed 同像素"，所以随机源必须是仓库里写死的那几行位运算。
 *
 * 算法出处：Steele, Lea & Flood, *Fast Splittable Pseudorandom Number Generators* (2014)，
 * 公开的 SplitMix64 参考实现（public domain）：
 * https://prng.di.unimi.it/splitmix64.c
 *
 * ## 用法约定
 *
 * 每个"随机流"用自己的种子：`SplitMix64(seed)`。**不要**在多个不相关的生成步骤之间
 * 共享一条流 —— 那样给某一颗行星调参数会改变后面所有行星。
 *
 * @param seed 初始种子（Long，显式传入，不允许用系统时间）
 */
class SplitMix64(seed: Long) {

    /** 当前状态。每取一个数就前进一个黄金分割常数。 */
    private var state: Long = seed

    /**
     * 下一个 64 位值（按有符号 Long 解释，位模式均匀）。
     */
    fun nextLong(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_MULTIPLIER_1
        z = (z xor (z ushr 27)) * MIX_MULTIPLIER_2
        return z xor (z ushr 31)
    }

    /**
     * `[0, 1)` 的双精度值：取高 53 位（与 Double 尾数同宽）。
     */
    fun nextDouble(): Double = (nextLong() ushr 11) * DOUBLE_UNIT

    /**
     * `[boundMin, boundMaxExclusive)` 的整数。
     *
     * @param boundMin 下界（含）
     * @param boundMaxExclusive 上界（不含）；`<= boundMin` 时直接返回下界
     */
    fun nextInt(boundMin: Int, boundMaxExclusive: Int): Int {
        val span = boundMaxExclusive - boundMin
        if (span <= 0) return boundMin
        // 用 31 位无符号余数：span ≤ 2^31 时模偏差可忽略（这里的 span 都是几十到几千）。
        return boundMin + ((nextLong() ushr 33) % span).toInt()
    }

    private companion object {
        /** SplitMix64 的黄金分割增量（固定值）。 */
        const val GOLDEN_GAMMA = -0x61c8864680b583ebL

        const val MIX_MULTIPLIER_1 = -0x40a7b892e31b1a47L

        const val MIX_MULTIPLIER_2 = -0x6b2fb644ecceee15L

        /** `2^-53`：把 53 位整数映射到 `[0, 1)`。 */
        const val DOUBLE_UNIT = 1.0 / (1L shl 53)
    }
}

/**
 * FNV-1a 64 位哈希：把字符串（天体 id、图层名）变成稳定种子。
 *
 * 为什么不用 `String.hashCode()`：32 位、对短字符串分布差，且属于 JVM 实现细节。
 *
 * @param text 输入文本
 * @return 64 位哈希
 */
fun fnv1a64(text: String): Long {
    var hash = FNV_OFFSET_BASIS
    text.forEach { char ->
        hash = hash xor char.code.toLong()
        hash *= FNV_PRIME
    }
    return hash
}

/** FNV-1a 的 64 位初始值。 */
private const val FNV_OFFSET_BASIS = -0x340d631b7bdddcdbL

/** FNV-1a 的 64 位乘数。 */
private const val FNV_PRIME = 0x100000001b3L
