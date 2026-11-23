// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/math/DeterministicRandom.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.math

/**
 * 确定性伪随机数（xorshift64*）。
 *
 * ## 为什么不用 `kotlin.random.Random`
 *
 * `Random(seed)` 的算法不承诺跨版本稳定；预研要"同 seed 同天球"，且测试要能锁指纹。
 * 这里用固定算法，跨 JVM 版本一致。
 *
 * 用法：**只用来生成一次性分布**（星系中心、角径、亮度），不要放进逐像素循环——
 * 那样会退化成"每个像素都不同的噪声"，既慢又不可复现。
 */
class DeterministicRandom(seed: Long) {

    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

    /** 下一个 64 位值。 */
    fun nextLong(): Long {
        var x = state
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        state = x
        return x * 2685821657736338717L
    }

    /** `[0, 1)` 的均匀分布。 */
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / 9007199254740992.0

    /** `[min, max)` 的均匀分布。 */
    fun nextBetween(min: Double, max: Double): Double = min + (max - min) * nextDouble()

    /** `[0, bound)` 的均匀整数；用 `nextDouble` 而不是取模，避免低位周期。 */
    fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound 必须 > 0（现在是 $bound）" }
        return (nextDouble() * bound).toInt().coerceIn(0, bound - 1)
    }

    /** 近似正态（Box-Muller），用于"集中在中面附近"的分布。 */
    fun nextGaussian(): Double {
        val u1 = nextDouble().coerceAtLeast(1e-12)
        val u2 = nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
    }
}
