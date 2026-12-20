package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3

/**
 * 长按 Home 回正时锚点模型到玩家眼睛的前方距离（米）。
 *
 * 0.5 m：伸手可及（约一臂距离）又不会压到鼻尖；比默认面板距离 1.5 m 近，
 * 让回正后第一眼就能看到锚点模型、并作为后续摆放的参照物。用户需求为"0.5m 左右"。
 */
internal const val RECENTER_ANCHOR_FORWARD_M = 0.50f

/**
 * 计算回正后锚点模型应放的位置（米，内容 / Stage 坐标）。
 *
 * 沿头显**视线方向**前移 [distanceM]，不是只取水平方向：这样戴着看地面 / 天花板的玩家
 * 回正后锚点仍落在视野中心附近，而不是掉到视野外。方向退化（零向量）时退回 -Z 朝前。
 *
 * @param eyeM 头显眼睛位置（米，内容空间）
 * @param headForward 头显当前朝向（单位向量或近似，非零即可）
 * @param distanceM 前移距离（米），默认 [RECENTER_ANCHOR_FORWARD_M]
 * @return 锚点模型世界位置（米，内容空间）
 */
internal fun recenterAnchorPosition(
    eyeM: Vec3,
    headForward: Vec3,
    distanceM: Float = RECENTER_ANCHOR_FORWARD_M,
): Vec3 {
    val unit = headForward.normalized()
    val direction = if (unit.lengthSquared() < 0.5f) Vec3.FORWARD else unit
    return eyeM + direction * distanceM
}
