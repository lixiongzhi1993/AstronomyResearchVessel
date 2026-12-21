package com.spacetraveler.platform

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat

/**
 * 空间几何小工具。**放在 `platform/` 是因为它返回 SDK 的 `Quat`**
 * —— `math/` 包只放纯 Kotlin 的数学类型（如 `Vec3`），不依赖平台。
 *
 * ## 为什么需要这两行
 *
 * SDK 的 `Quat` 有 `Quat(axis, angle)` 构造器，但它在 Kotlin 元数据里是 **`internal`**
 * （编译期不可用，见 ADR-0004 §4.2 同类问题），所以只能自己把轴角写成四元数。
 * `Vector3` 的 `times(Float)` 反而是公开的，直接用即可。
 */

/**
 * 求把方向 [from] 转到 [to] 所需的最小旋转。
 *
 * 两个方向平行时（叉积退化）必须特判，否则 `normalize()` 得到 NaN 四元数，
 * 实体在场景里会直接消失 —— 这是最难查的一类 bug。
 */
fun quatFromTo(from: Vector3, to: Vector3): Quat {
    val a = from.normalize()
    val b = to.normalize()
    val dot = Vector3.dot(a, b)

    // 已经同向
    if (dot > PARALLEL_DOT_EPSILON) return Quat.identity()
    // 完全反向：绕任意与之垂直的轴转 180°，这里固定用 Z 轴
    if (dot < -PARALLEL_DOT_EPSILON) return Quat(0f, 0f, 1f, 0f)

    val axis = Vector3.cross(a, b).normalize()
    val half = kotlin.math.acos(dot.coerceIn(-1f, 1f)) * 0.5f
    val s = kotlin.math.sin(half)
    return Quat(axis.x * s, axis.y * s, axis.z * s, kotlin.math.cos(half)).normalize()
}

/** 判定"两个方向平行"的阈值。留一点余量，避免浮点误差走进退化分支。 */
private const val PARALLEL_DOT_EPSILON = 0.9999f

/**
 * 由一组**正交右手基**（局部轴 → 世界方向）构造四元数。
 *
 * ## 为什么不用 `quatFromTo`
 *
 * `quatFromTo` 只锁定一个方向，绕该方向的**滚转**是任意的（最小旋转）。
 * 面板 / 箭头需要"正面对准眼睛，同时文字保持竖直"，也就是三个轴都要对齐；
 * 只对 +Z 用最小旋转会让面板在偏离正前方时带几度滚转，文字看起来是歪的。
 *
 * 公式是标准的"旋转矩阵 → 四元数"（Shepperd 分支），按 `trace` 选数值最稳的一支，
 * 避免某一个分量接近 0 时除以小量。
 *
 * @param xAxis 局部 +X 在世界中的方向（单位，与 [yAxis] / [zAxis] 正交）
 * @param yAxis 局部 +Y 在世界中的方向（单位）
 * @param zAxis 局部 +Z 在世界中的方向（单位）
 * @return 单位四元数（`q · local = world` 语义，与 SDK 的 `Quat` 一致）
 */
fun quatFromBasis(xAxis: Vector3, yAxis: Vector3, zAxis: Vector3): Quat {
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
    return when {
        trace > 0f -> {
            val s = kotlin.math.sqrt(trace + 1f) * 2f
            Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
        }
        m00 > m11 && m00 > m22 -> {
            val s = kotlin.math.sqrt(1f + m00 - m11 - m22) * 2f
            Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
        }
        m11 > m22 -> {
            val s = kotlin.math.sqrt(1f + m11 - m00 - m22) * 2f
            Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
        }
        else -> {
            val s = kotlin.math.sqrt(1f + m22 - m00 - m11) * 2f
            Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
        }
    }
        .normalize()
}

/**
 * 用一个单位四元数旋转一个方向向量（`q · v · q⁻¹`）。
 *
 * ## 为什么需要它（2026-11-02）
 *
 * 恒星的位置必须由它的**天球方向**决定（否则转向时恒星会一直贴在视野正中）。
 * 天球方向在**天球坐标**里是常量，要摆到房间里必须乘上天球姿态
 * （`SkyFlightRig` 给出的 sky → Stage 旋转）。本函数就是那一步。
 *
 * 公式取自四元数旋转的展开式，与 `FlightQuat.rotate` 同源（那里是纯 Kotlin 版本，
 * 供领域层用；这里是 SDK 类型版本，供适配层用）。两边必须给出同一个结果，
 * 所以**不要**在这里做任何符号翻转。
 *
 * [direction] 不必是单位长度，长度会被保留。
 */
fun rotateVector(rotation: Quat, direction: Vector3): Vector3 {
    // t = 2 * (q.xyz × v)；v' = v + w * t + q.xyz × t
    val tx = 2f * (rotation.y * direction.z - rotation.z * direction.y)
    val ty = 2f * (rotation.z * direction.x - rotation.x * direction.z)
    val tz = 2f * (rotation.x * direction.y - rotation.y * direction.x)
    return Vector3(
        direction.x + rotation.w * tx + (rotation.y * tz - rotation.z * ty),
        direction.y + rotation.w * ty + (rotation.z * tx - rotation.x * tz),
        direction.z + rotation.w * tz + (rotation.x * ty - rotation.y * tx),
    )
}

