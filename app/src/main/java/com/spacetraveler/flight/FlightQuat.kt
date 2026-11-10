package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 单位四元数（纯 Kotlin），表示**船体姿态**。
 *
 * ## 约定（写错这里，后面每个轴都会反）
 *
 * - 分量顺序 `(x, y, z, w)`，与 PICO SDK 的 `Quat(x, y, z, w)` 一致，适配层可以逐分量搬运。
 * - 语义是 **船体局部 → 世界**：把船体坐标里的一个方向乘上去，得到世界方向。
 * - 船体局部坐标沿用 Stage 约定：`+X` 右、`+Y` 上、`−Z` 前。
 * - 必须保持单位长度（所有构造与运算都保证；[normalized] 兜底）。
 *
 * ## 为什么自己写
 *
 * `modular-decoupling.mdc` 要求领域层不得 import `com.pico.spatial.*`。
 * 姿态积分是纯数学，用 SDK 类型会让飞行动力学无法脱离模拟器单测。
 */
data class FlightQuat(
    val x: Float,
    val y: Float,
    val z: Float,
    val w: Float,
) {

    /** 旋转一个方向向量（`this * v * this⁻¹`）。[direction] 不必是单位长度，长度会被保留。 */
    fun rotate(direction: Vec3): Vec3 {
        // t = 2 * (q.xyz × v)；v' = v + w * t + q.xyz × t。
        // 比先转矩阵少一次乘法，且不用建 4×4。
        val qx = x
        val qy = y
        val qz = z
        val tx = 2f * (qy * direction.z - qz * direction.y)
        val ty = 2f * (qz * direction.x - qx * direction.z)
        val tz = 2f * (qx * direction.y - qy * direction.x)
        return Vec3(
            direction.x + w * tx + (qy * tz - qz * ty),
            direction.y + w * ty + (qz * tx - qx * tz),
            direction.z + w * tz + (qx * ty - qy * tx),
        )
    }

    /** 单位化；长度过小时退化为 [IDENTITY]（姿态算坏时宁可回正，也不要让 NaN 扩散）。 */
    fun normalized(): FlightQuat {
        val length = length()
        return if (length < NORMALIZE_EPSILON) IDENTITY else FlightQuat(x / length, y / length, z / length, w / length)
    }

    /** 模长。 */
    fun length(): Float = sqrt(x * x + y * y + z * z + w * w)

    /** 共轭。单位四元数下等于逆旋转（`局部 ← 世界`）。 */
    fun conjugate(): FlightQuat = FlightQuat(-x, -y, -z, w)

    /**
     * 本四元数所表示旋转的轴（单位向量，右手定则）。
     *
     * 角接近 0 时返回 [Vec3.ZERO]。用负角构造时 `xyz` 会取反，
     * 读出来的轴就是**实际转动方向**（与正角绕反轴等价）——
     * 星尘残余转动用 `fromAxisAngle(ω̂, −θ)`，因此本方法读出的是 `−ω̂`，
     * 正好对上 BUG-0039 §7B.4 候选 B 的期望轴 `normalize(R_w⁻¹·(−Δ·ω̂))`。
     */
    fun rotationAxis(): Vec3 {
        val xyzLength = sqrt(x * x + y * y + z * z)
        if (xyzLength < NORMALIZE_EPSILON) return Vec3.ZERO
        return Vec3(x / xyzLength, y / xyzLength, z / xyzLength)
    }

    /** 四元数乘法：`this * other` 表示"先转 other，再转 this"（两者都是局部 → 世界时）。 */
    operator fun times(other: FlightQuat): FlightQuat = FlightQuat(
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
        w * other.w - x * other.x - y * other.y - z * other.z,
    )

    companion object {

        /** 无旋转：船体坐标与世界坐标重合（船头朝 −Z）。 */
        val IDENTITY = FlightQuat(0f, 0f, 0f, 1f)

        /**
         * 绕任意轴构造旋转，右手定则。
         *
         * @param axis 旋转轴（会被单位化；零向量返回 [IDENTITY]）
         * @param angleRadians 旋转角（弧度，正方向按右手定则绕 [axis]）
         */
        fun fromAxisAngle(axis: Vec3, angleRadians: Float): FlightQuat {
            val unitAxis = axis.normalized()
            if (unitAxis.lengthSquared() < NORMALIZE_EPSILON) return IDENTITY
            val halfAngle = angleRadians * 0.5f
            val sinHalf = sin(halfAngle)
            return FlightQuat(unitAxis.x * sinHalf, unitAxis.y * sinHalf, unitAxis.z * sinHalf, cos(halfAngle))
        }

        /**
         * 由**船体局部**欧拉角构造增量旋转：`R = Ry(yaw) * Rx(pitch) * Rz(roll)`。
         *
         * 三个轴都是船体局部轴，所以可以直接右乘到当前姿态上：
         * 抬头时不管船体已经滚成什么样，抬的都是"驾驶员的抬头方向"。
         *
         * @param yawRadians 偏航（绕局部 +Y），**正值 = 右转**（由调用方把符号翻好）
         * @param pitchRadians 俯仰（绕局部 +X），正值 = 抬头
         * @param rollRadians 翻滚（绕局部 +Z），正值 = 右翻滚
         */
        fun fromLocalEuler(yawRadians: Float, pitchRadians: Float, rollRadians: Float): FlightQuat {
            val yaw = fromAxisAngle(Vec3.UP, yawRadians)
            val pitch = fromAxisAngle(Vec3(1f, 0f, 0f), pitchRadians)
            val roll = fromAxisAngle(Vec3(0f, 0f, 1f), rollRadians)
            return (yaw * pitch * roll).normalized()
        }

        /**
         * 由**船头方向**构造姿态，滚转取"世界竖直向上"为准（不歪头）。
         *
         * 用于设定初始朝向 / 把星空对准某个目标（例如银心）。
         * 船头接近 ±Y（垂直看天）时"世界向上"退化，此时改用世界 +X 兜底，
         * 保证返回的始终是一个合法姿态。
         *
         * @param forward 船头方向（世界坐标，不必单位化）
         * @param worldUp 参考上方，默认世界 +Y
         */
        fun facing(forward: Vec3, worldUp: Vec3 = Vec3.UP): FlightQuat {
            val forwardUnit = forward.normalized()
            if (forwardUnit.lengthSquared() < NORMALIZE_EPSILON) return IDENTITY

            // 把 worldUp 投影到与船头垂直的平面上，得到船体 +Y。
            var up = worldUp - forwardUnit * Vec3.dot(worldUp, forwardUnit)
            if (up.lengthSquared() < 1e-4f) {
                up = Vec3(1f, 0f, 0f) - forwardUnit * Vec3.dot(Vec3(1f, 0f, 0f), forwardUnit)
            }
            val upUnit = up.normalized()
            // 右手系：x = y × z，而 z = −forward。
            val right = Vec3.cross(upUnit, -forwardUnit).normalized()

            // 列向量分别是船体 +X / +Y / +Z 在世界里的朝向。
            return quatFromBasis(right, upUnit, -forwardUnit)
        }

        /**
         * 由**方向 A 转到方向 B** 的最小旋转（四元数）。
         *
         * 用于"把天球上的某个方向对齐到船头"：`aligning(银心方向, 船头 −Z)`。
         * 与 [facing] 的区别：[facing] 是"给定朝向求姿态"（含滚转约定），
         * 这里是"给定一对方向求旋转"，不涉及滚转。
         *
         * @param from 起始方向（世界坐标，不必单位化）
         * @param to 目标方向（世界坐标，不必单位化）
         */
        fun aligning(from: Vec3, to: Vec3): FlightQuat {
            val a = from.normalized()
            val b = to.normalized()
            if (a.lengthSquared() < NORMALIZE_EPSILON || b.lengthSquared() < NORMALIZE_EPSILON) {
                return IDENTITY
            }
            val dot = Vec3.dot(a, b).coerceIn(-1f, 1f)
            if (dot > PARALLEL_DOT_EPSILON) return IDENTITY
            if (dot < -PARALLEL_DOT_EPSILON) {
                // 完全反向：任取一条与 a 垂直的轴转 180°。
                // 选分量最小的世界轴来叉乘，避免 a 与所选轴平行导致叉积退化为零。
                val helper = if (abs(a.x) < 0.9f) Vec3(1f, 0f, 0f) else Vec3.UP
                return fromAxisAngle(Vec3.cross(a, helper), kotlin.math.PI.toFloat())
            }
            val axis = Vec3.cross(a, b)
            return fromAxisAngle(axis, kotlin.math.acos(dot))
        }

        /**
         * 球面线性插值：从 [from] 姿态**平滑转**到 [to] 姿态。
         *
         * 用于"自动对准跃迁目标"（0.6 s 内把船头转到目标方向）。
         * 用 slerp 而不是逐分量线性插值：后者角速度前快后慢，玩家会看到
         * "猛地一顿然后慢慢贴上去"；slerp 的角速度恒定，读起来像舵机在转。
         *
         * 两个四元数表示同一姿态时，先按**最短弧**取反再插值，否则可能转 300° 的大圈。
         *
         * @param from 起始姿态（会被单位化）
         * @param to 目标姿态（会被单位化）
         * @param fraction `0` = 完全 [from]，`1` = 完全 [to]（会被截断到 `0..1`）
         */
        fun slerp(from: FlightQuat, to: FlightQuat, fraction: Float): FlightQuat {
            val t = fraction.coerceIn(0f, 1f)
            val a = from.normalized()
            var b = to.normalized()
            var dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            // 四元数 q 与 −q 是同一个姿态：取反后才是"最短弧"
            if (dot < 0f) {
                b = FlightQuat(-b.x, -b.y, -b.z, -b.w)
                dot = -dot
            }
            // 夹角极小：sin θ 接近 0，公式退化成 0/0，改用归一化线性插值
            if (dot > SLERP_LINEAR_THRESHOLD) {
                return FlightQuat(
                        a.x + (b.x - a.x) * t,
                        a.y + (b.y - a.y) * t,
                        a.z + (b.z - a.z) * t,
                        a.w + (b.w - a.w) * t,
                    )
                    .normalized()
            }
            val theta = acos(dot.coerceIn(-1f, 1f))
            val sinTheta = sin(theta)
            val weightFrom = sin((1f - t) * theta) / sinTheta
            val weightTo = sin(t * theta) / sinTheta
            return FlightQuat(
                    a.x * weightFrom + b.x * weightTo,
                    a.y * weightFrom + b.y * weightTo,
                    a.z * weightFrom + b.z * weightTo,
                    a.w * weightFrom + b.w * weightTo,
                )
                .normalized()
        }

        /**
         * 由正交基（列向量）构造四元数。标准 trace 分支法。
         *
         * @param xAxis 船体 +X 在世界里的方向
         * @param yAxis 船体 +Y 在世界里的方向
         * @param zAxis 船体 +Z 在世界里的方向
         */
        fun quatFromBasis(xAxis: Vec3, yAxis: Vec3, zAxis: Vec3): FlightQuat {
            val m00 = xAxis.x
            val m01 = yAxis.x
            val m02 = zAxis.x
            val m10 = xAxis.y
            val m11 = yAxis.y
            val m12 = zAxis.y
            val m20 = xAxis.z
            val m21 = yAxis.z
            val m22 = zAxis.z

            val trace = m00 + m11 + m22
            val quaternion = when {
                trace > 0f -> {
                    val s = sqrt(trace + 1f) * 2f
                    FlightQuat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1f + m00 - m11 - m22) * 2f
                    FlightQuat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
                }
                m11 > m22 -> {
                    val s = sqrt(1f + m11 - m00 - m22) * 2f
                    FlightQuat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
                }
                else -> {
                    val s = sqrt(1f + m22 - m00 - m11) * 2f
                    FlightQuat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
                }
            }
            return quaternion.normalized()
        }
    }
}

/** 判零阈值：远小于任何有意义的旋转分量，只用于避免除零。 */
private const val NORMALIZE_EPSILON = 1e-6f

/** "两方向平行"的判定阈值（点积）。留余量避免浮点误差走进退化分支。 */
private const val PARALLEL_DOT_EPSILON = 0.9999f

/**
 * slerp 退化成线性插值的点积阈值（≈ 夹角 1.62°）。
 *
 * 夹角再小时 `sin θ` 接近 0，球面公式会变成 0/0；此时线性插值 + 归一化
 * 与 slerp 的差异小于一个可见像素。
 */
private const val SLERP_LINEAR_THRESHOLD = 0.9996f

/** 供调试打印用：`w=..` 在前，便于和教科书公式对照。 */
fun FlightQuat.describe(): String = "w=${w.round4()} x=${x.round4()} y=${y.round4()} z=${z.round4()}"

/** 定点格式化（强制小数点，避免某些区域设置输出逗号导致日志难对齐）。 */
private fun Float.round4(): String = String.format(java.util.Locale.US, "%.4f", this)

/** 判断两个四元数是否表示同一姿态（没有用上 `abs` 之外的容差逻辑时保持简单）。 */
internal fun FlightQuat.closeTo(other: FlightQuat, tolerance: Float = 1e-4f): Boolean {
    val direct = abs(w - other.w) + abs(x - other.x) + abs(y - other.y) + abs(z - other.z)
    val flipped = abs(w + other.w) + abs(x + other.x) + abs(y + other.y) + abs(z + other.z)
    return direct < tolerance || flipped < tolerance
}
