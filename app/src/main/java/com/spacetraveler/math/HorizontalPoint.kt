package com.spacetraveler.math

import kotlin.math.hypot

/**
 * 水平面上的一个点（**米**）。
 *
 * 只表达"脚下那一块地板"的位置，Y 由调用方另算（地形接触面高度）。
 * 用在四处，四处都是 Stage 坐标的水平分量（X 向右、Z 向后，Y 向上）：
 * - 出舱：玩家脚下 / 传送门中心 / 光柱落点 / 世界平移量 `Δ`；
 * - 地表世界装配：飞船原点与光柱落点的对齐；
 * - 舱内传送门摆放：默认位与地板边界夹取；
 * - 地表移动（`locomotion`）：全息落点、形象位置、对齐时的世界平移量。
 *
 * 不叫 `Vec2`：本项目已有 `Vec3` / `DoubleVec3`，再造一个通用向量类型会让
 * "这是米还是模型单位"重新变得看不出来。
 *
 * 2026-11-24 从 `egress` 搬到 `math`：`locomotion` 也要用它，
 * 而"地表移动"不该依赖"出舱"（删掉 `egress` 时 `locomotion` 必须还能编译）。
 */
data class HorizontalPoint(val xM: Double, val zM: Double) {

    /** 到另一点的水平距离（米）。 */
    fun distanceTo(other: HorizontalPoint): Double = hypot(xM - other.xM, zM - other.zM)

    /** 两点相加（用于"落点 + 外移量"）。 */
    operator fun plus(other: HorizontalPoint): HorizontalPoint =
        HorizontalPoint(xM + other.xM, zM + other.zM)

    /** 两点相减（`a - b` = 从 b 指向 a 的位移）。 */
    operator fun minus(other: HorizontalPoint): HorizontalPoint =
        HorizontalPoint(xM - other.xM, zM - other.zM)

    /** 乘以标量（用于沿单位方向外移）。 */
    operator fun times(scale: Double): HorizontalPoint = HorizontalPoint(xM * scale, zM * scale)

    /** 水平长度（米）：到原点的距离。 */
    val lengthM: Double get() = hypot(xM, zM)

    /**
     * 单位化；长度接近 0 时返回 `null`。
     *
     * 返回 `null` 而不是零向量：零向量当方向用会让外移逻辑原地打转，
     * 调用方必须显式处理"没有方向"这个退化情况。
     */
    fun normalizedOrNull(): HorizontalPoint? {
        val length = lengthM
        if (length < DEGENERATE_LENGTH_M) return null
        return HorizontalPoint(xM / length, zM / length)
    }

    companion object {
        /** 判零长度（米）：远小于任何有意义的外移步长（0.1 m）。 */
        const val DEGENERATE_LENGTH_M = 1e-6

        /** 原点（米）。 */
        val ORIGIN: HorizontalPoint = HorizontalPoint(0.0, 0.0)
    }

    /** 日志用的一行表示（两位小数，米）：与 `Vec3.describe` 同一口径。 */
    fun describe(): String = String.format(java.util.Locale.US, "(%.2f, %.2f)", xM, zM)
}
