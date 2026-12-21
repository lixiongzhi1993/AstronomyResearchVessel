package com.spacetraveler.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 单位四元数（纯 Kotlin，**双精度**）。
 *
 * ## 与 [FlightQuat] 的分工
 *
 * [FlightQuat] 是单精度、并为"船体姿态"写死了一套语义（局部 → 世界、+Y 上、−Z 前）。
 * 望远镜的握屏反解要在**任意轴**的球关节上算，而且对着"连杆长度恒 0.2904 m"这类
 * 毫米级不变量做断言；用双精度可以少一层"误差到底算谁的"的排查成本。
 * 两者分量顺序一致（`x, y, z, w`），适配层仍可逐分量搬运到 SDK 的 `Quat`。
 *
 * ## 约定
 *
 * - 分量顺序 `(x, y, z, w)`，与 PICO SDK 的 `Quat` 一致。
 * - 语义是 **局部 → 世界**：`q.rotate(v)` 把局部方向转成世界方向。
 * - 构造出的实例都保证单位长度；`Double` 运算的浮点误差由 [normalized] 兜底。
 * - 四元数 `q` 与 `−q` 表示同一姿态；[angleRadians] 用 `|w|` 处理双重覆盖。
 */
data class DoubleQuat(
    val x: Double,
    val y: Double,
    val z: Double,
    val w: Double,
) {

    /**
     * 旋转一个方向向量（`this * v * this⁻¹`）。
     *
     * [direction] 不必是单位长度，长度会被保留（与 [FlightQuat.rotate] 同一公式）。
     */
    fun rotate(direction: DoubleVec3): DoubleVec3 {
        // t = 2 * (q.xyz × v)；v' = v + w * t + q.xyz × t。
        val tx = 2.0 * (y * direction.z - z * direction.y)
        val ty = 2.0 * (z * direction.x - x * direction.z)
        val tz = 2.0 * (x * direction.y - y * direction.x)
        return DoubleVec3(
            direction.x + w * tx + (y * tz - z * ty),
            direction.y + w * ty + (z * tx - x * tz),
            direction.z + w * tz + (x * ty - y * tx),
        )
    }

    /** 模长。 */
    fun length(): Double = sqrt(x * x + y * y + z * z + w * w)

    /**
     * 单位化。
     *
     * 长度低于 [NORMALIZE_EPSILON] 时退化为 [IDENTITY]：姿态算坏时宁可回正，
     * 也不要让 NaN 在后续帧里扩散（与 [FlightQuat.normalized] 同一取舍）。
     */
    fun normalized(): DoubleQuat {
        val length = length()
        return if (length < NORMALIZE_EPSILON) IDENTITY else DoubleQuat(x / length, y / length, z / length, w / length)
    }

    /** 共轭。单位四元数下等于逆旋转（`世界 ← 局部`）。 */
    fun conjugate(): DoubleQuat = DoubleQuat(-x, -y, -z, w)

    /** 四元数乘法：`this * other` 表示"先转 other，再转 this"。 */
    operator fun times(other: DoubleQuat): DoubleQuat = DoubleQuat(
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
        w * other.w - x * other.x - y * other.y - z * other.z,
    )

    /**
     * 本四元数表示的旋转角（弧度，`0..π`）。
     *
     * 用 `2·acos(|w|)` 而不是欧拉角分解：球关节的限位是"绕任意轴转了多少度"，
     * 欧拉分解会给出随坐标系变化的怪值（`plans/2026-11-30-telescope-development-plan.md` §5.9.6）。
     * `|w|` 处理 `q` 与 `−q` 同姿态的双重覆盖。
     */
    fun angleRadians(): Double {
        val clamped = abs(w).coerceIn(0.0, 1.0)
        return 2.0 * acos(clamped)
    }

    /**
     * 旋转轴（单位向量，右手定则）。
     *
     * 旋转角接近 0 时返回 [DoubleVec3.ZERO]（轴不唯一）。
     * 负角构造出的四元数 `xyz` 会取反，读出的轴就是**实际转动方向**。
     */
    fun axis(): DoubleVec3 {
        val xyzLength = sqrt(x * x + y * y + z * z)
        if (xyzLength < NORMALIZE_EPSILON) return DoubleVec3.ZERO
        return DoubleVec3(x / xyzLength, y / xyzLength, z / xyzLength)
    }

    /** 四个分量是否都是有限数（外部输入的姿态要先过这一关）。 */
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite()

    companion object {

        /** 无旋转。 */
        val IDENTITY = DoubleQuat(0.0, 0.0, 0.0, 1.0)

        /**
         * 绕任意轴构造旋转，右手定则。
         *
         * @param axis 旋转轴（会被单位化；零向量 / 非有限向量返回 [IDENTITY]）
         * @param angleRadians 旋转角（弧度，正方向按右手定则绕 [axis]）
         */
        fun fromAxisAngle(axis: DoubleVec3, angleRadians: Double): DoubleQuat {
            val unitAxis = axis.normalized()
            if (!unitAxis.hasFiniteComponents() || unitAxis.lengthSquared() < NORMALIZE_EPSILON ||
                !angleRadians.isFinite()
            ) {
                return IDENTITY
            }
            val halfAngle = angleRadians * 0.5
            val sinHalf = sin(halfAngle)
            return DoubleQuat(unitAxis.x * sinHalf, unitAxis.y * sinHalf, unitAxis.z * sinHalf, cos(halfAngle))
        }

        /**
         * 由方向 [from] 转到方向 [to] 的**最短弧**旋转。
         *
         * 退化分支（与 `FlightQuat.aligning` 同一取舍）：
         * - 任一端是零向量 / 非有限 → [IDENTITY]；
         * - 两方向几乎同向 → [IDENTITY]；
         * - 两方向几乎反向 → 轴不唯一，取一条与 [from] 垂直的轴转 π。
         *
         * @param from 起始方向（不必单位化）
         * @param to 目标方向（不必单位化）
         */
        fun fromUnitVectors(from: DoubleVec3, to: DoubleVec3): DoubleQuat {
            val a = from.normalized()
            val b = to.normalized()
            if (!a.hasFiniteComponents() || !b.hasFiniteComponents()) return IDENTITY
            if (a.lengthSquared() < NORMALIZE_EPSILON || b.lengthSquared() < NORMALIZE_EPSILON) return IDENTITY
            val dot = DoubleVec3.dot(a, b).coerceIn(-1.0, 1.0)
            if (dot > PARALLEL_DOT_EPSILON) return IDENTITY
            if (dot < -PARALLEL_DOT_EPSILON) {
                // 完全反向：任取一条与 a 垂直的轴。选分量最小的世界轴来叉乘，
                // 避免 a 与所选轴平行导致叉积退化为零。
                val helper = if (abs(a.x) < 0.9) DoubleVec3.AXIS_X else DoubleVec3.NORTH_POLE
                return fromAxisAngle(DoubleVec3.cross(a, helper), PI)
            }
            return fromAxisAngle(DoubleVec3.cross(a, b), acos(dot))
        }

        /**
         * 球面线性插值：从 [from] 姿态平滑转到 [to] 姿态。
         *
         * 两姿态相同时先按最短弧处理（`q` 与 `−q` 等价），否则可能转 300° 的大圈。
         *
         * @param from 起始姿态（会被单位化）
         * @param to 目标姿态（会被单位化）
         * @param fraction `0` = 完全 [from]，`1` = 完全 [to]（会被截断到 `0..1`）
         */
        fun slerp(from: DoubleQuat, to: DoubleQuat, fraction: Double): DoubleQuat {
            val t = fraction.coerceIn(0.0, 1.0)
            val a = from.normalized()
            var b = to.normalized()
            var dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            if (dot < 0.0) {
                b = DoubleQuat(-b.x, -b.y, -b.z, -b.w)
                dot = -dot
            }
            if (dot > SLERP_LINEAR_THRESHOLD) {
                return DoubleQuat(
                    a.x + (b.x - a.x) * t,
                    a.y + (b.y - a.y) * t,
                    a.z + (b.z - a.z) * t,
                    a.w + (b.w - a.w) * t,
                ).normalized()
            }
            val theta = acos(dot.coerceIn(-1.0, 1.0))
            val sinTheta = sin(theta)
            val weightFrom = sin((1.0 - t) * theta) / sinTheta
            val weightTo = sin(t * theta) / sinTheta
            return DoubleQuat(
                a.x * weightFrom + b.x * weightTo,
                a.y * weightFrom + b.y * weightTo,
                a.z * weightFrom + b.z * weightTo,
                a.w * weightFrom + b.w * weightTo,
            ).normalized()
        }

        /**
         * 把旋转角夹到 [maxAngleRadians] 以内（按比例缩，不改变旋转轴）。
         *
         * 用 `slerp(IDENTITY, q, max/angle)` 而不是逐分量缩放：后者不保证结果仍是单位四元数，
         * 且角速度会随姿态漂移。
         *
         * @param rotation 待夹紧的旋转（会被单位化）
         * @param maxAngleRadians 允许的最大旋转角（弧度，`>= 0`）
         */
        fun clampedToMaxAngle(rotation: DoubleQuat, maxAngleRadians: Double): DoubleQuat {
            val q = rotation.normalized()
            val angle = q.angleRadians()
            if (angle <= maxAngleRadians + ANGLE_EPSILON) return q
            return slerp(IDENTITY, q, maxAngleRadians / angle)
        }
    }
}

/** 判零阈值：远小于任何有意义的旋转分量，只用于避免除零。 */
private const val NORMALIZE_EPSILON = 1e-12

/** "两方向平行"的判定阈值（点积）。留余量避免浮点误差走进退化分支。 */
private const val PARALLEL_DOT_EPSILON = 0.999999

/** 角度比较的余量（弧度，约 6e-5 角秒）。只用于"夹紧后判等"，不参与几何。 */
private const val ANGLE_EPSILON = 3e-10

/** slerp 退化成线性插值的点积阈值（≈ 夹角 0.16°）。 */
private const val SLERP_LINEAR_THRESHOLD = 0.999999

/** 三个分量是否都是有限数（外部输入的方向 / 轴要先过这一关）。 */
private fun DoubleVec3.hasFiniteComponents(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
