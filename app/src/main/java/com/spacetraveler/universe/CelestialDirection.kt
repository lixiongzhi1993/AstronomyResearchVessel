package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 赤道坐标（赤经 / 赤纬）→ 天球单位方向（**纯 Kotlin**，Stage 坐标）。
 *
 * ## 约定（写错这里，星点、银河贴图、深空天体三者会互相错位）
 *
 * - 赤经 0h 指向 `+X`，赤纬 +90° 指向 `+Y`，赤经 6h 指向 `−Z`；
 * - 与银河带贴图的等距柱面映射一致（横轴 = RA/24，纵轴 = (90−dec)/180）。
 *
 * SDK 侧（`StarPointMesh.celestialDirection`）与这一份**同源**：
 * 那边只是把它转成 SDK 的 `Vector3`，不在别处再写一遍公式。
 *
 * @param raHours 赤经（小时，0–24）
 * @param decDegrees 赤纬（度，−90–+90）
 * @return 单位方向向量（Stage 坐标）
 */
fun celestialUnitDirection(raHours: Float, decDegrees: Float): Vec3 {
    val raRadians = Math.toRadians(raHours * 15.0)
    val decRadians = Math.toRadians(decDegrees.toDouble())
    val cosDec = cos(decRadians).toFloat()
    return Vec3(
        x = cosDec * cos(raRadians).toFloat(),
        y = sin(decRadians).toFloat(),
        z = -cosDec * sin(raRadians).toFloat(),
    )
}

/**
 * 天球上一个深空天体离某个方向的角距（度）。
 *
 * @param direction 视线方向（世界 / Stage 坐标，不必单位化）
 * @return 角距（度，0 = 正对）。方向退化为零向量时返回 180（视为"什么都看不到"）
 */
fun angularDistanceDegrees(direction: Vec3, objectDirection: Vec3): Float {
    val a = direction.normalized()
    if (a.lengthSquared() < 1e-6f) return 180f
    val dot = Vec3.dot(a, objectDirection.normalized()).coerceIn(-1f, 1f)
    return Math.toDegrees(kotlin.math.acos(dot).toDouble()).toFloat()
}
