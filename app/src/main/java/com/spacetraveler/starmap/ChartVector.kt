package com.spacetraveler.starmap

import kotlin.math.sqrt

/**
 * 星图里的双精度三维向量。
 *
 * ## 为什么不复用 `com.spacetraveler.math.Vec3`
 *
 * 那个是 `Float` 向量，给 Stage 坐标（米，量级 10⁰–10³）用。
 * 星表的坐标是 **Mpc**，最远到 1.4×10⁴，再往里要分辨天文单位（1 Mpc = 2.06×10¹¹ AU），
 * 动态范围约 10¹⁵ —— `Float` 只有 7 位有效数字，在这个范围上会把行星轨道抹成 0。
 * 所以星图自己用 `Double`，只在最后一步投到 Stage 时降精度。
 *
 * ## 坐标约定（**超星系直角坐标**，与子项目 `pre_dev_sky_lab` 一致）
 *
 * - X = SGX，Y = **超星系北**（画面朝上），Z = −SGY
 * - 原点在银河系（太阳附近）
 * - 单位：Mpc（除非参数名写明 AU / ly）
 *
 * 这个轴序是子项目 `CosmicflowsCatalog.supergalacticPosition` 定的，
 * 取 `Z = −SGY` 是为了让 X×Y=Z 成立（右手系），微波背景壳与星系位置才不会互为镜像。
 */
data class ChartVector(val x: Double, val y: Double, val z: Double) {

    operator fun plus(other: ChartVector): ChartVector =
        ChartVector(x + other.x, y + other.y, z + other.z)

    operator fun minus(other: ChartVector): ChartVector =
        ChartVector(x - other.x, y - other.y, z - other.z)

    operator fun times(scale: Double): ChartVector =
        ChartVector(x * scale, y * scale, z * scale)

    operator fun div(divisor: Double): ChartVector =
        ChartVector(x / divisor, y / divisor, z / divisor)

    /** 点积。 */
    fun dot(other: ChartVector): Double = x * other.x + y * other.y + z * other.z

    /** 叉积（右手系）。 */
    fun cross(other: ChartVector): ChartVector = ChartVector(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )

    /** 长度（与输入同单位）。 */
    fun length(): Double = sqrt(dot(this))

    /** 长度的平方。比较距离时用它，省一次开方。 */
    fun lengthSquared(): Double = dot(this)

    /**
     * 单位化。
     *
     * 零向量返回 [ZERO] 而不是 NaN：星表里 PGC 0000 那种占位行会算出零向量，
     * 让它变成 NaN 会污染后面所有点积（NaN 比较恒为 false，检索会静默锁不上任何目标）。
     */
    fun normalized(): ChartVector {
        val length = length()
        return if (length < 1e-12) ZERO else this * (1.0 / length)
    }

    companion object {
        /** 零向量（不是"上方向"）。 */
        val ZERO = ChartVector(0.0, 0.0, 0.0)

        /** 星图坐标里的"超星系北"（画面朝上）。 */
        val NORTH = ChartVector(0.0, 1.0, 0.0)
    }
}
