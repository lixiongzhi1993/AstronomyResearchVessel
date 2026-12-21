package com.spacetraveler.math

import kotlin.math.sqrt

/**
 * 三维向量（纯 Kotlin，**双精度**）。
 *
 * ## 为什么不能复用 [Vec3]（单精度版）
 *
 * 地表相关的一切都在 6,371 km 量级上算：单精度在那里的最小可分辨位移是 **0.5 m**
 * （1 ulp ≈ 2⁻²³ × 6.4e6），于是"离地 5 m 悬停"与"离地 0.4 m"在数值上是同一个数，
 * 地形高度会在 1 m 量级上跳台阶（`design/landing-and-terrain.md` §5.2 已写明这条）。
 * 所以体固定坐标、高度场采样、块地址换算**一律用本类型**；
 * 只有最后交给渲染（块内相对坐标 ≤ 20 km）时才降成单精度。
 *
 * ## 约定
 *
 * - 与 [Vec3] 一样不可变，运算返回新实例。
 * - **方向向量必须自己保证单位长度**（见 [normalized]）；本类不强制校验，
 *   因为顶点位置本身就是非单位的（米）。
 * - 坐标系跟随使用方：本类型既用来表示"天体中心 → 某点的方向"（单位），
 *   也用来表示"某点相对块中心的位移"（米）。
 *
 * 命名沿用 `design/landing-and-terrain.md` 的 `DoubleVector3`。
 *
 * @param x X 分量
 * @param y Y 分量
 * @param z Z 分量
 */
data class DoubleVec3(
    val x: Double,
    val y: Double,
    val z: Double,
) {

    /** 逐分量相加。 */
    operator fun plus(other: DoubleVec3): DoubleVec3 =
        DoubleVec3(x + other.x, y + other.y, z + other.z)

    /** 逐分量相减（`this - other`，结果从 [other] 指向 `this`）。 */
    operator fun minus(other: DoubleVec3): DoubleVec3 =
        DoubleVec3(x - other.x, y - other.y, z - other.z)

    /** 数乘。 */
    operator fun times(scale: Double): DoubleVec3 = DoubleVec3(x * scale, y * scale, z * scale)

    /** 数除；[divisor] 为 0 时得到 Inf/NaN，调用方需自行保证非零。 */
    operator fun div(divisor: Double): DoubleVec3 = DoubleVec3(x / divisor, y / divisor, z / divisor)

    /** 反向向量。 */
    operator fun unaryMinus(): DoubleVec3 = DoubleVec3(-x, -y, -z)

    /** 模长。 */
    fun length(): Double = sqrt(lengthSquared())

    /** 模长平方（少一次开方；只比长短时用它）。 */
    fun lengthSquared(): Double = x * x + y * y + z * z

    /**
     * 与 [other] 的点积（**实例形式**）。
     *
     * 与伴生对象里的 [Companion.dot] 是同一个表达式；这里多一份实例重载，是为了让
     * 从预研子项目（`pre_dev_celestial_lab`）迁进来的天体公式（`a.dot(b)` 写法）
     * 保持逐位不变、不需要改写调用点。
     *
     * @param other 另一个向量；**不要求**单位长度（长度会一起乘进去）
     */
    fun dot(other: DoubleVec3): Double = dot(this, other)

    /**
     * 与 [other] 的叉积（右手系，**实例形式**）。
     *
     * 与伴生对象里的 [Companion.cross] 是同一个表达式，存在理由同 [dot]。
     *
     * @param other 另一个向量；结果方向按右手定则，模长 = 两向量张成的平行四边形面积
     */
    fun cross(other: DoubleVec3): DoubleVec3 = cross(this, other)

    /**
     * 单位化。
     *
     * **零向量返回自身而不是抛异常**：高度场采样在极点附近、以及"取两个几乎同向的点做差分"
     * 时都会出现近零向量，让几何管线为此崩掉不值得（与 [Vec3.normalized] 同一取舍）。
     */
    fun normalized(): DoubleVec3 {
        val length = length()
        return if (length < NORMALIZE_EPSILON) ZERO else div(length)
    }

    /** 到 [other] 的距离。 */
    fun distanceTo(other: DoubleVec3): Double = (this - other).length()

    /**
     * 线性插值；[fraction] = 0 取 `this`，1 取 [to]。
     *
     * 用于"两个近似方向之间取中间态"（例如把细节法线按权重混回径向法线）。
     * 插值结果**不保证单位长度**：方向量插值后要自己 [normalized]。
     */
    fun lerp(to: DoubleVec3, fraction: Double): DoubleVec3 {
        val f = fraction.coerceIn(0.0, 1.0)
        return DoubleVec3(
            x + (to.x - x) * f,
            y + (to.y - y) * f,
            z + (to.z - z) * f,
        )
    }

    /** 日志用的一行表示；[digits] 控制小数位（默认 3）。 */
    fun describe(digits: Int = 3): String =
        String.format(java.util.Locale.US, "(%.${digits}f, %.${digits}f, %.${digits}f)", x, y, z)

    companion object {

        /** 零向量。 */
        val ZERO = DoubleVec3(0.0, 0.0, 0.0)

        /** 天体坐标系的 +Y（"北极"方向）。体固定坐标系里它只是一个人为选定的参考轴。 */
        val NORTH_POLE = DoubleVec3(0.0, 1.0, 0.0)

        /** 天体坐标系的 +X，用于"极点对齐时换一个参考轴"（见 `SphereProxy.phaseBasis`）。 */
        val AXIS_X = DoubleVec3(1.0, 0.0, 0.0)

        /** +Y 轴（"上"）。与 [NORTH_POLE] 同值；名字用于"绕上轴转"这类几何语境。 */
        val AXIS_Y = DoubleVec3(0.0, 1.0, 0.0)

        /** +Z 轴。用于"绕前后轴转"这类几何语境（注意场景正前是 `−Z`）。 */
        val AXIS_Z = DoubleVec3(0.0, 0.0, 1.0)

        /** 点积。单位向量之间：1 = 同向，0 = 垂直，−1 = 反向。 */
        fun dot(a: DoubleVec3, b: DoubleVec3): Double = a.x * b.x + a.y * b.y + a.z * b.z

        /** 叉积（右手系）。 */
        fun cross(a: DoubleVec3, b: DoubleVec3): DoubleVec3 =
            DoubleVec3(
                a.y * b.z - a.z * b.y,
                a.z * b.x - a.x * b.z,
                a.x * b.y - a.y * b.x,
            )

        /**
         * 三个基向量是否构成**正交右手系**（单测与运行期断言用）。
         *
         * @param tolerance 每个内积 / 叉积结果的允许误差
         */
        fun isOrthonormalRightHanded(
            first: DoubleVec3,
            second: DoubleVec3,
            third: DoubleVec3,
            tolerance: Double = 1e-9,
        ): Boolean {
            val axes = listOf(first, second, third)
            if (axes.any { kotlin.math.abs(it.length() - 1.0) > tolerance }) return false
            if (kotlin.math.abs(dot(first, second)) > tolerance) return false
            if (kotlin.math.abs(dot(second, third)) > tolerance) return false
            if (kotlin.math.abs(dot(third, first)) > tolerance) return false
            return cross(first, second).distanceTo(third) <= tolerance
        }
    }
}

/**
 * 判零阈值。
 *
 * 2.3e-308 是 `Double` 能表示的最小正规数量级；这里取 1e-12 —— 远小于本项目任何有意义的
 * 位移（最小量级是毫米级的块内坐标），又足够大以致"近零向量"不会把结果打成 NaN。
 */
private const val NORMALIZE_EPSILON = 1e-12
