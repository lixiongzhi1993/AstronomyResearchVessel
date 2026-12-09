package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleVec3

/**
 * 抓握命中判据：**手与可抓握部位的几何重叠**（球体近似）。
 *
 * 用户 2026-12-07 的判据原话是"手位于摇杆重叠位置"——看的是**手在哪**，
 * 不是手柄射线指向哪。这条与射线判据（[aimedAtGrabPoint]）是两件事：
 * 射线可以指向远处的东西，但伸手抓握必须手真的够到。
 *
 * 为什么用球而不是"打到模型的三角面"：可抓握部位是设计口径（杆 / 底座 / 外边框），
 * 不是网格上的某个面；球体判据可以脱离引擎单测，也不受模型版本替换影响。
 *
 * @param handPositionM 手的位置（米，与 [anchorM] 同一坐标系，通常是 Stage）
 * @param anchorM 抓握点（米）
 * @param radiusM 部位半径（米）：抓握点周围多大范围算"这个部位"
 * @return 是否重叠（手球与部位球相交）
 */
fun handOverlapsGrabVolume(
    handPositionM: DoubleVec3,
    anchorM: DoubleVec3,
    radiusM: Double,
): Boolean {
    if (!radiusM.isFinite() || radiusM <= 0.0) return false
    val reachM = radiusM + HAND_RADIUS_M
    return (anchorM - handPositionM).length() <= reachM
}

/**
 * 抓握点命中判据：**射线到抓握点的距离**（球体近似）。
 *
 * 调试通道 / 手柄射线仍用它（模拟器给的是静态射线，手位姿不存在）。
 * 产品路径的"伸手抓握"用 [handOverlapsGrabVolume]。
 *
 * @param rayOriginM 射线起点（米）
 * @param rayDirection 射线方向（不必单位化）
 * @param anchorM 抓握点（米，同一坐标系）
 * @param radiusM 抓握区半径（米）：射线离抓握点多近才算"指到了"
 * @param maxDistanceM 最大抓握距离（米）：从射线起点算，超过它不算
 * @return 是否命中
 */
fun aimedAtGrabPoint(
    rayOriginM: DoubleVec3,
    rayDirection: DoubleVec3,
    anchorM: DoubleVec3,
    radiusM: Double,
    maxDistanceM: Double,
): Boolean {
    if (!radiusM.isFinite() || radiusM <= 0.0) return false
    if (!maxDistanceM.isFinite() || maxDistanceM <= 0.0) return false
    val direction = rayDirection.normalized()
    if (direction.lengthSquared() < 1e-12) return false
    val toAnchor = anchorM - rayOriginM
    val along = DoubleVec3.dot(toAnchor, direction)
    // 抓握点在射线背后：不算命中（否则"身后"的物体也会被抓）
    if (along < 0.0 || along > maxDistanceM) return false
    val perpendicular = toAnchor - direction * along
    return perpendicular.length() <= radiusM
}

/**
 * 把手掌近似成一个半径 [HAND_RADIUS_M] 的球。
 *
 * 0.055 m ≈ 成人手掌半宽（拇指外展时约 10–12 cm 宽）。抓握时手会**包住**部位，
 * 只用掌心的点距离会把"手已经贴上去了"判成够不到，所以必须有这个半径。
 */
const val HAND_RADIUS_M: Double = 0.055

/**
 * 抓握最远距离（米）：站立时手臂加探身约 1.2 m，再远就不是"伸手可及"。
 *
 * 只用于射线判据（调试 / 手柄指向）；手重叠判据不需要它 —— 手够不到就是没重叠。
 */
const val GRAB_MAX_DISTANCE_M: Double = 1.2
