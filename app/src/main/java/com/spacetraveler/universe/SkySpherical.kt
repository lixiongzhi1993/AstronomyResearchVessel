package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天球排布的**球面小工具**：切平面基、偏离中心的方向、按序号等分的角距与方位角。
 *
 * ## 为什么单独一份
 *
 * 行星系（[SystemSkyLayout]）与星系 / 星系团（[GalacticSkyLayout]）要做同一件事：
 * 把一个"中心方向 + 若干成员"摊成窗外看得见的位置。两处各写一遍球面参数化，
 * 必然在退化处理（方向贴着 ±Y 时叉积为零）与方位角归一上出现分歧 ——
 * 而这种分歧只会在特定的目标方向上暴露出来，很难复现。
 *
 * 所以这里只放**纯几何**：不读时钟、不碰 SDK、不用全局 `Random`。
 * 角位置全部是**显示约定**（见 [SystemSkyLayout] 的类注释），不是物理位置。
 */

/**
 * 天球方向的一组切向量。
 *
 * 右手系：`right × up = forward`，与 `SkyFlightRig` 施加的姿态矩阵同手性。
 * 三轴都是**单位向量**（天球方向的切平面坐标，无量纲）。
 *
 * @param right 指向"右"（从 forward 看向上方向时）的单位切向量
 * @param up 指向"上"的单位切向量
 */
internal data class SkyTangentBasis(val right: Vec3, val up: Vec3)

/**
 * 由中心方向构造切平面基。
 *
 * 退化处理与 `DeepSkyMesh.northTangent`、`BodyImpostorMesh.tangentBasis` 一致：
 * 方向接近 ±Y 时改用 +X 当参考轴，否则叉积为零向量、成员会全部塌到同一条线上。
 *
 * @param forward 中心单位方向（不要求严格归一，内部会归一化）
 * @return 正交基；`forward` 是零向量时退回 [Vec3.FORWARD] 的基
 */
internal fun tangentBasisOf(forward: Vec3): SkyTangentBasis {
    val unit = forward.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it }
    val reference = if (abs(unit.y) < 0.9f) Vec3.UP else Vec3(1f, 0f, 0f)
    val right = Vec3.cross(reference, unit).normalized()
    val up = Vec3.cross(unit, right).normalized()
    return SkyTangentBasis(right = right, up = up)
}

/**
 * 从中心方向出发，偏 [offsetDegrees]、绕方位角 [azimuthDegrees] 的方向。
 *
 * 球面小圆参数化：`f·cosθ + (right·cosφ + up·sinφ)·sinθ`。
 *
 * @param forward 中心单位方向
 * @param basis [tangentBasisOf] 给出的基（必须与 [forward] 对应）
 * @param offsetDegrees 与中心的夹角（度）；≥ 0
 * @param azimuthDegrees 方位角（度，从 right 量向 up）
 * @return 单位方向
 */
internal fun offsetDirectionOf(
    forward: Vec3,
    basis: SkyTangentBasis,
    offsetDegrees: Float,
    azimuthDegrees: Float,
): Vec3 {
    val theta = Math.toRadians(offsetDegrees.toDouble())
    val phi = Math.toRadians(azimuthDegrees.toDouble())
    val tangent = basis.right * cos(phi).toFloat() + basis.up * sin(phi).toFloat()
    return (forward * cos(theta).toFloat() + tangent * sin(theta).toFloat()).normalized()
}

/**
 * 按序号**等分**落在 `[innermostDegrees, outermostDegrees]` 上的角距（度）。
 *
 * 等分而不是按物理尺寸取比例：真实比例下最内侧成员会贴到中心天体的光晕里
 * （行星贴主星、恒星系贴星系核），玩家数不清有几个。
 *
 * @param index 序号（0 = 最内侧）
 * @param count 成员总数；`0` 或 `1` 时返回区间中点
 * @param innermostDegrees 最内侧角距（度）
 * @param outermostDegrees 最外侧角距（度）
 */
internal fun evenlySpacedOffsetDegrees(
    index: Int,
    count: Int,
    innermostDegrees: Float,
    outermostDegrees: Float,
): Float {
    if (count <= 1) return (innermostDegrees + outermostDegrees) * 0.5f
    val fraction = index.toFloat() / (count - 1).toFloat()
    return innermostDegrees + fraction * (outermostDegrees - innermostDegrees)
}

/**
 * 按序号**均匀分布**再加一个固定抖动的方位角（度，0–360）。
 *
 * 均匀分布避免所有成员挤在同一侧；抖动让"两个都有 5 个成员的星系"看起来不一样。
 * 抖动来自 `fnv1a64("<seedKey><index>")`，所以同一个目标永远同一套排布 ——
 * 回访同一个星系看到的是同一张天图。
 *
 * @param seedKey 种子前缀（调用方拼成 `"<目标 id>/<用途>"`）
 * @param index 序号
 * @param count 成员总数；≤ 0 时返回 0
 * @param jitterFraction 抖动幅度占一个扇格的比例（0 = 完全均分）
 */
internal fun evenlySpacedAzimuthDegrees(
    seedKey: String,
    index: Int,
    count: Int,
    jitterFraction: Float,
): Float {
    if (count <= 0) return 0f
    val sector = 360f / count
    val random = SplitMix64(fnv1a64("$seedKey$index"))
    val jitter = (random.nextDouble() * 2.0 - 1.0).toFloat() * jitterFraction * sector
    val azimuth = index * sector + jitter
    // 归一到 [0, 360)：负角对 sin/cos 无害，但日志与断言读起来别扭
    return ((azimuth % 360f) + 360f) % 360f
}
