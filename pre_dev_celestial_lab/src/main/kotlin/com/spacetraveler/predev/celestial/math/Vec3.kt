package com.spacetraveler.predev.celestial.math

import kotlin.math.sqrt

/**
 * 双精度三维向量。
 *
 * ## 单位与坐标约定
 *
 * - 本子项目里**天体半径归一化为 1**，所以长度是无量纲比值；集成到父项目时乘真实半径（米）。
 * - 坐标是右手系、Y 向上；相机朝 -Z 看，与父项目 Stage 坐标的"Y 向上、−Z 为正前方"一致。
 * - 颜色不要用本类型传递（用 [com.spacetraveler.predev.celestial.color.LinearColor]），
 *   否则"向量加色"的语义会和"着色"混在一起。
 */
data class Vec3(val x: Double, val y: Double, val z: Double) {

    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)

    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)

    operator fun times(scale: Double): Vec3 = Vec3(x * scale, y * scale, z * scale)

    /** 逐分量乘（用于按通道缩放颜色以外的量）。 */
    fun componentMultiply(other: Vec3): Vec3 = Vec3(x * other.x, y * other.y, z * other.z)

    fun dot(other: Vec3): Double = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )

    fun length(): Double = sqrt(dot(this))

    /** 归一化；零向量返回 [ZERO] 而不是 NaN（调用方应自行判断是否需要）。 */
    fun normalized(): Vec3 {
        val length = length()
        return if (length < 1e-12) ZERO else this * (1.0 / length)
    }

    companion object {
        /** 零向量（不是"上方向"）。 */
        val ZERO = Vec3(0.0, 0.0, 0.0)
    }
}
