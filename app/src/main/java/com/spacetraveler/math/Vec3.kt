package com.spacetraveler.math

/**
 * 三维向量（纯 Kotlin，米）。
 *
 * ## 为什么自己写一个，而不是直接用 SDK 的 `Vector3`
 *
 * `modular-decoupling.mdc` 要求「领域层不得 import `com.pico.spatial.*`」，理由是
 * SDK 类型进领域层之后，模拟器/真机的差异会散落到各处、换一个 API 要改十个文件。
 * 房间扫描（[com.spacetraveler.room.RoomScan]）与星空朝向都是**纯几何数据**，
 * 与"跑在哪个平台上"无关，所以用本项目的类型表示；只有真正要交给 ECS / 材质的地方
 * 才在适配层（`platform/VectorBridge.kt`）转成 SDK 的 `Vector3`。
 *
 * 附带的好处：`room/` 与 `universe/` 的单测不再随 SDK 版本一起坏。
 *
 * ## 约定
 *
 * - 分量单位一律**米**；方向向量必须自行保证是单位长度（见 [normalized]）。
 * - 坐标系跟随使用方：本项目统一用 **Stage 坐标**（原点在玩家脚下、Y 向上、−Z 为正前方）。
 * - 不可变值类型：所有运算返回新实例，不修改原值（与 SDK 的 `Vector3` 一致）。
 *
 * @param x X 分量（米）
 * @param y Y 分量（米，竖直向上为正）
 * @param z Z 分量（米，玩家正前方为 −Z）
 */
data class Vec3(
    val x: Float,
    val y: Float,
    val z: Float,
) {

    /** 逐分量相加。 */
    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)

    /** 逐分量相减（`this - other`，结果从 [other] 指向 `this`）。 */
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)

    /** 数乘。 */
    operator fun times(scale: Float): Vec3 = Vec3(x * scale, y * scale, z * scale)

    /** 数除；[divisor] 不得为 0（调用方需自行保证，除零会得到 Inf/NaN）。 */
    operator fun div(divisor: Float): Vec3 = Vec3(x / divisor, y / divisor, z / divisor)

    /** 反向向量。 */
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    /**
     * 模长（米）。
     *
     * 平方和用 `Double` 累加：跃迁时 `positionMeters` 会到 1e23 米量级，
     * `Float` 的平方在这里直接溢出成 `Infinity`，HUD 的航程就变成"—"。
     */
    fun length(): Float {
        val dx = x.toDouble()
        val dy = y.toDouble()
        val dz = z.toDouble()
        return kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).toFloat()
    }

    /** 模长的平方，比 [length] 少一次开方：只比较长短时用它。 */
    fun lengthSquared(): Float = x * x + y * y + z * z

    /**
     * 单位化。
     *
     * **零向量不会抛异常**，而是返回 [ZERO]。SDK 的 `normalize()` 在零向量上会抛
     * `IllegalArgumentException`（原代码用 `normalizedOrZero()` 捕 `Throwable` 兜住），
     * 而在几何管线里"法线算成零"只是一帧画错，不该让整条扫描链路崩掉。
     */
    fun normalized(): Vec3 {
        val length = length()
        return if (length < NORMALIZE_EPSILON) ZERO else Vec3(x / length, y / length, z / length)
    }

    /** 到 [other] 的距离（米）。 */
    fun distanceTo(other: Vec3): Float = (this - other).length()

    /** 调试日志用的一行表示（两位小数，米）。 */
    fun describe(): String =
        "(${x.round2()}, ${y.round2()}, ${z.round2()})"

    companion object {

        /** 零向量：原点，或"没有方向"的占位值。 */
        val ZERO = Vec3(0f, 0f, 0f)

        /** 世界 +Y（竖直向上）。 */
        val UP = Vec3(0f, 1f, 0f)

        /** 世界 −Z：Stage 约定里的"正前方"。 */
        val FORWARD = Vec3(0f, 0f, -1f)

        /** 世界 +X：Stage 约定里的"右手边"（方位角 +90° 的方向）。 */
        val RIGHT = Vec3(1f, 0f, 0f)

        /**
         * 点积。
         *
         * 单位向量之间：1 = 同向，0 = 垂直，−1 = 反向。
         */
        fun dot(a: Vec3, b: Vec3): Float = a.x * b.x + a.y * b.y + a.z * b.z

        /** 叉积（右手系）。两个平行向量的叉积是 [ZERO]。 */
        fun cross(a: Vec3, b: Vec3): Vec3 =
            Vec3(
                a.y * b.z - a.z * b.y,
                a.z * b.x - a.x * b.z,
                a.x * b.y - a.y * b.x,
            )
    }
}

/**
 * 判零阈值（米）。
 *
 * 1e-6 远小于本项目任何有意义的尺寸（最小量级是毫米级的窗框线宽），
 * 只用来避免除零得到 NaN。
 */
private const val NORMALIZE_EPSILON = 1e-6f

/** 日志保留两位小数。 */
private fun Float.round2(): String = String.format("%.2f", this)
