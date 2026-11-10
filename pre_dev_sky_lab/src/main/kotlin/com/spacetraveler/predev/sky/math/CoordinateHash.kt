package com.spacetraveler.predev.sky.math

/**
 * 坐标哈希：把像素坐标变成稳定、无状态的 `[0,1)` 随机数。
 *
 * ## 为什么不用 [DeterministicRandom]
 *
 * 光线步进的抖动是**逐像素**的：2 亿次采样如果都去推进同一个随机状态，
 * 一来不线程安全，二来结果会依赖遍历顺序（改成并行渲染就换了一张图）。
 * 逐像素哈希没有状态，任何线程顺序、任何切片渲染都给出同一张图。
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
