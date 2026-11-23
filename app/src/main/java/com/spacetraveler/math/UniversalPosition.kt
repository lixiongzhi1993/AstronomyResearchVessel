package com.spacetraveler.math

import kotlin.math.sqrt

/**
 * 飞船（或任意天体）的**全局语义位置**，单位光年，原点 = 星图原点（银河系中心）。
 *
 * ## 为什么必须是全局坐标而不是"所属星系内的局部坐标"
 *
 * 跃迁中途跳出会停在**星系之间的星际空间**，那里没有"所属星系"（ADR-0003 §2.1 的修正）。
 * 局部坐标在那种状态下无法表达位置，所以这份位置的坐标原点只能是宇宙中的固定点。
 * 星系局部坐标是 [UniversalPosition] 减去星系中心后的**派生视图**，不承担存储职责。
 *
 * ## 为什么必须是 Double
 *
 * 1 光年 ≈ 9.46×10¹⁵ m。Float 的 24 位有效位在 10⁹ ly 量级上的最小间隔约 60 ly，
 * 而亚光速一秒钟只走几千公里 —— 用 Float 存全局位置，飞船会在一帧之内被量化成
 * "每次跳 60 光年"（缺口 #33 的同一根源）。所以本类型只收 `Double`。
 *
 * ## 与 `Vec3` 的分工
 *
 * | 类型 | 用途 | 精度 |
 * | --- | --- | --- |
 * | [UniversalPosition] | "我在宇宙里的哪一点"（存档、返航方向、距离） | Double |
 * | [Vec3] | 渲染 / 天球方向 / 房间内的米 | Float |
 *
 * 两者之间**不提供隐式换算**：把 ly 直接喂给 `setPosition` 是 ADR-0003 点名的头号错误。
 *
 * @param xLy 星图 X 轴分量（光年）
 * @param yLy 星图 Y 轴分量（光年，超星系北）
 * @param zLy 星图 Z 轴分量（光年）
 */
data class UniversalPosition(
    val xLy: Double,
    val yLy: Double,
    val zLy: Double,
) {

    /** 三个分量都是有限值（存档读回的判据之一：NaN / Infinity 必须被拒）。 */
    val isFinite: Boolean
        get() = xLy.isFinite() && yLy.isFinite() && zLy.isFinite()

    /** 到原点的距离（光年）；分量非有限时返回 `NaN`，由调用方判掉。 */
    val lengthLy: Double
        get() = sqrt(xLy * xLy + yLy * yLy + zLy * zLy)

    /** 是否就落在原点（容差 1 ly ≈ 星图分辨率之下）。 */
    fun isAtOrigin(): Boolean = lengthLy < ORIGIN_TOLERANCE_LY

    /** 两点之差（光年）：`this - other`，结果仍是全局位置向量。 */
    fun minus(other: UniversalPosition): UniversalPosition =
        UniversalPosition(xLy - other.xLy, yLy - other.yLy, zLy - other.zLy)

    /** 一行读数（日志用）：`(12.345, -0.678, 9.000) ly`。 */
    fun describe(): String =
        String.format(java.util.Locale.US, "(%.3f, %.3f, %.3f) ly", xLy, yLy, zLy)

    companion object {

        /** 原点：母星系（银河系）中心。 */
        val ORIGIN: UniversalPosition = UniversalPosition(0.0, 0.0, 0.0)

        /**
         * 原点容差（光年）。
         *
         * 1 ly 远小于任何一次跃迁的航段长度（最短的系内航段也有 10⁻³ ly 量级的反算下限），
         * 但足以吸收星表坐标换算里的浮点尾差。落在容差内即视为"在母星系里"。
         */
        const val ORIGIN_TOLERANCE_LY: Double = 1.0

        /**
         * 星图坐标（Mpc）→ 全局位置（ly）。
         *
         * 星图（Cosmicflows）与目标表（`WarpTarget.distanceLightYears`）必须换算出**同一个**
         * 距离，否则星图上锁的目标与窗外那条方向标会差一截。换算常数只有
         * [AstronomicalScale.LY_PER_MPC] 一份。
         *
         * @param xMpc 星图 X（Mpc）
         * @param yMpc 星图 Y（Mpc，超星系北）
         * @param zMpc 星图 Z（Mpc）
         */
        fun ofMegaparsecs(xMpc: Double, yMpc: Double, zMpc: Double): UniversalPosition =
            UniversalPosition(
                xLy = xMpc * AstronomicalScale.LY_PER_MPC,
                yLy = yMpc * AstronomicalScale.LY_PER_MPC,
                zLy = zMpc * AstronomicalScale.LY_PER_MPC,
            )
    }
}
