package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.acos

/**
 * 导航球上"目标光点 vs 准星"的**可记录坐标**（纯几何，JVM 可测）。
 *
 * ## 导航球坐标口径（与实现一致）
 *
 * 球面坐标以**准星**为原点：
 *
 * | 量 | 定义 | 准星 |
 * | --- | --- | --- |
 * | 极角 `polar` | 与船头（船体 `−Z`）的夹角，0° = 正前方 | **恒为 0°** |
 * | 方位角 `azimuth` | 绕船头轴的角度，0° = 正上方、+90° = 右手边 | **未定义（记 0°）** |
 *
 * 目标光点画在**天球坐标**里（实体旋转 `R`），但它的极角 / 方位角仍按
 * "船体坐标下的方向"计算（`A⁻¹ · d`）—— 所以光点与准星在球面上的夹角
 * 就是"目标离船头多少度"。两者相差多少，直接由 [targetPolarDegrees] 给出。
 *
 * ## 为什么要额外算"眼位夹角"
 *
 * 球心在锚点模型处，而玩家从**眼睛**看这面球。两个方向从球心看是重合的，
 * 从偏离球心的眼睛看会有一个视差角：
 *
 * ```
 * 眼位夹角 ≠ 球心夹角，差值随 眼到球心距离 / 球半径 增大
 * ```
 *
 * 用户报的"几次跃迁后目标光点偏离准心"可能有两种完全不同的原因：
 *
 * 1. **船头没对准**（球心夹角 > 0）：自动驾驶 / 转向真的偏了；
 * 2. **只是视差**（球心夹角 ≈ 0，眼位夹角 > 0）：球心相对眼睛移动了，几何必然偏移。
 *
 * 只记一个数会混淆两者，所以本文件同时给出两个角，并显式写出它们的差。
 */
const val NAV_PROBE_DRIFT_THRESHOLD_DEGREES = 0.30f

/**
 * 一次目标光点采样。
 *
 * @param targetId 目标 id
 * @param targetName 目标显示名
 * @param distanceLightYears 到目标距离（光年）
 * @param targetPolarDegrees 光点在**船体坐标**下的极角（度，0 = 正前方）
 * @param targetAzimuthDegrees 光点在**船体坐标**下的方位角（度，0 = 上，+90 = 右）
 * @param centerSeparationDegrees 从**球心**看，准星与光点的夹角（度）
 * @param eyeSeparationDegrees 从**眼睛**看，准星与光点的夹角（度；玩家真正看到的偏移）
 * @param eyeOffsetFromCenterM 眼睛到球心的距离（米）
 * @param radiusM 导航球半径（米，已钳制）
 * @param shipEuler 船体三轴读数（度）
 * @param visibleHalfAngleDegrees 目标可见范围半角（度）
 * @param stronglyLocked 是否强锁定目标
 */
data class NavSphereProbeSample(
    val targetId: String,
    val targetName: String,
    val distanceLightYears: Double,
    val targetPolarDegrees: Float,
    val targetAzimuthDegrees: Float,
    val centerSeparationDegrees: Float,
    val eyeSeparationDegrees: Float,
    val eyeOffsetFromCenterM: Float,
    val radiusM: Float,
    val shipEuler: ShipEulerDegrees,
    val visibleHalfAngleDegrees: Float,
    val stronglyLocked: Boolean,
) {

    /** 眼位看到的偏移是否已经超过光点外半径（0.30°）——超过就不是"套在准星里"了。 */
    val drifted: Boolean get() = eyeSeparationDegrees > NAV_PROBE_DRIFT_THRESHOLD_DEGREES

    /** 视差贡献：眼位夹角 − 球心夹角（有符号，度）。 */
    val parallaxDegrees: Float get() = eyeSeparationDegrees - centerSeparationDegrees

    /** 光点是否落在"目标可见范围"内（范围内不画指向箭头）。 */
    val insideVisibleRange: Boolean get() = targetPolarDegrees < visibleHalfAngleDegrees
}

/**
 * 为本帧每个目标生成采样；没有目标时返回空表。
 *
 * @param state 本帧渲染态（球心 / `Δ` / `R` / 半径 / 目标表）
 * @param shipAttitude 船体 → 天球姿态 `A`（`FlightState.shipAttitude`）
 * @param eyeM 眼睛位置（Stage 米）；用它算玩家真正看到的夹角
 */
fun navSphereProbeSamples(
    state: NavSphereRenderState,
    shipAttitude: FlightQuat,
    eyeM: Vec3,
): List<NavSphereProbeSample> {
    if (state.targetMarkers.isEmpty()) return emptyList()
    val radius = NavSphereSpec.clampRadius(state.radiusM)
    val center = state.centerM
    val euler = NavSphereGeometry.shipEulerDegrees(shipAttitude)
    // 准星在**球心坐标**里的方向 = Δ · (−Z)；实体按同一份 Δ 摆位。
    val reticleDirection = state.modelAttitude.rotate(Vec3.FORWARD).normalized()
    val reticlePoint = center + reticleDirection * radius
    return state.targetMarkers.map { marker ->
        val skyDirection = marker.directionSky.normalized()
        // 光点画在**目标光点层**的旋转下（默认 = `R`，贴地带 ≠ `R_ground`）。
        val dotDirection = state.targetSkyRotation.rotate(skyDirection).normalized()
        val dotPoint = center + dotDirection * radius
        // 船体坐标下的极角 / 方位角：这就是"目标离准星多少度、在哪个方向"。
        val bodyDirection = navTargetBodyDirection(shipAttitude, skyDirection)
        NavSphereProbeSample(
            targetId = marker.id,
            targetName = marker.name,
            distanceLightYears = marker.distanceLightYears,
            targetPolarDegrees = navTargetOffAngleDegrees(bodyDirection),
            targetAzimuthDegrees = navTargetAzimuthDegrees(bodyDirection),
            centerSeparationDegrees = angleDegrees(reticleDirection, dotDirection),
            eyeSeparationDegrees = angleDegrees(reticlePoint - eyeM, dotPoint - eyeM),
            eyeOffsetFromCenterM = (eyeM - center).length(),
            radiusM = radius,
            shipEuler = euler,
            visibleHalfAngleDegrees = state.targetVisibleHalfAngleDegrees,
            stronglyLocked = marker.stronglyLocked,
        )
    }
}

/**
 * 把一次采样摊成一行日志。
 *
 * 显式写出"准星 = 球面原点"，是因为用户问的就是"坐标起点是不是准星"——
 * 日志里应当能直接读到答案，而不是靠读代码才知道。
 */
fun navSphereProbeLine(sample: NavSphereProbeSample): String =
    String.format(
        Locale.US,
        "目标=%s id=%s 距离=%s 强锁=%s | 准星=球面原点(极角=0.0° 方位未定义) | " +
            "光点 极角=%.2f° 方位=%+.1f°（0=上 +90=右） | 球心夹角=%.2f° | " +
            "眼位夹角=%.2f°（视差=%+.2f°） | 眼至球心=%.2fm 半径=%.2fm | " +
            "船体 方位=%.1f° 俯仰=%.1f° 滚转=%.1f° | 可见范围=%.1f° 在范围内=%s | 偏离=%s",
        sample.targetName,
        sample.targetId,
        distanceText(sample.distanceLightYears),
        if (sample.stronglyLocked) "是" else "否",
        sample.targetPolarDegrees,
        sample.targetAzimuthDegrees,
        sample.centerSeparationDegrees,
        sample.eyeSeparationDegrees,
        sample.parallaxDegrees,
        sample.eyeOffsetFromCenterM,
        sample.radiusM,
        sample.shipEuler.azimuthDegrees,
        sample.shipEuler.pitchDegrees,
        sample.shipEuler.rollDegrees,
        sample.visibleHalfAngleDegrees,
        if (sample.insideVisibleRange) "是" else "否",
        if (sample.drifted) "是（>0.30°）" else "否",
    )

/** 距离的人读文本：近处给 AU，远处给光年。 */
private fun distanceText(lightYears: Double): String =
    when {
        !lightYears.isFinite() -> "—"
        lightYears <= 0.0 -> "0"
        lightYears < 1.0 / 63_241.0 -> String.format(Locale.US, "%.4f AU", lightYears * 63_241.0)
        lightYears < 1_000.0 -> String.format(Locale.US, "%.4f ly", lightYears)
        else -> String.format(Locale.US, "%.3e ly", lightYears)
    }

/** 两个方向（不必单位化）的夹角（度）；任一退化时返回 0。 */
private fun angleDegrees(first: Vec3, second: Vec3): Float {
    val a = first.normalized()
    val b = second.normalized()
    if (a.lengthSquared() < 0.5f || b.lengthSquared() < 0.5f) return 0f
    val cosine = Vec3.dot(a, b).coerceIn(-1f, 1f)
    return (acos(cosine.toDouble()) * 180.0 / PI).toFloat()
}
