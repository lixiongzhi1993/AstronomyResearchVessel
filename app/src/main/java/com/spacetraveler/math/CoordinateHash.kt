package com.spacetraveler.math

/**
 * 坐标哈希：把整数坐标变成稳定、无状态的 `[0,1)` 随机数。
 *
 * ## 为什么不用 [DeterministicRandom]
 *
 * 天图烘焙的**逐像素抖动**（视线步进的起点、星点的亚像素偏移）需要"同一个像素永远
 * 同一个随机数"。如果推进一个共享的随机状态：① 不是线程安全的；② 结果依赖遍历顺序，
 * 改成并行烘焙就换了一张图。逐像素哈希没有状态，任何切片方式都给出同一张天图。
 *
 * ## 来源
 *
 * 移植自子项目 `pre_dev_sky_lab`：`com/spacetraveler/predev/sky/math/CoordinateHash.kt`
 * （自研，无第三方许可约束）。移植日期 2026-11-15，逻辑未改。
 */
object CoordinateHash {

    /**
     * 二维整数坐标 → `[0,1)`。
     *
     * 常数取自常见的整数哈希（xxHash 的混合步骤），只要求分布均匀、跨 JVM 稳定，
     * 不追求密码学强度。
     */
    fun unit(x: Int, y: Int): Double {
        var hash = x * 374761393 + y * 668265263
        hash = (hash xor (hash shr 13)) * 1274126177
        hash = hash xor (hash shr 16)
        return (hash and 0x7FFFFFFF) / 2147483648.0
    }

    /**
     * 同一像素的**独立**第二个随机流（超采样的 x / y 抖动不能相关）。
     *
     * @param salt 任意整数；不同 salt 之间近似独立
     */
    fun unit(x: Int, y: Int, salt: Int): Double = unit(x + salt * 7919, y - salt * 104729)
}
