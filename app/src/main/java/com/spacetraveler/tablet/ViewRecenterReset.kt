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

/**
 * 记录"重置视野后需要等新一轮房间扫描结束再做舷窗吸附"的待办标记。
 *
 * 为什么需要标记：重置视野时房间扫描是异步的，当前 [stageFrame] / 承载面还是旧geometry；
 * 若立刻吸附舷窗，会吸到旧墙上，等新 mesh 回来又偏了。只有等新扫描结果应用完（或演示
 * 房间这种同步场景）才补做一次吸附。
 */
internal class ViewRecenterState {
    /** 已请求重置视野、但尚未把新墙面应用到舷窗吸附。 */
    private var pendingWallSnap = false

    /**
     * 已停靠状态下玩家按过长按 Home 回正：本帧被收起的出舱圆盖不能在下一帧被
     * `advanceCabinEgress` 按"仍停靠"重新显形。起飞（离开停靠）时清除，下次降落再正常出现。
     */
    private var egressHatchStowed = false

    /** 标记待办；重复长按 Home 只保留一次。 */
    fun markPendingWallSnap() {
        pendingWallSnap = true
    }

    /** 是否仍有一笔待办（读操作，不消费）。 */
    fun hasPendingWallSnap(): Boolean = pendingWallSnap

    /** 标记待办已处理（消费）。 */
    fun consumePendingWallSnap(): Boolean {
        val pending = pendingWallSnap
        pendingWallSnap = false
        return pending
    }

    /** 记下"重置视野时已收起出舱圆盖"；停靠期间保持收起，避免下一帧被重新摆出来。 */
    fun markEgressHatchStowed() {
        egressHatchStowed = true
    }

    /** 出舱圆盖是否因重置视野而保持收起。 */
    fun isEgressHatchStowed(): Boolean = egressHatchStowed

    /** 离地起飞后清掉收起闩，下次降落重新按新停靠状态摆放圆盖。 */
    fun clearEgressHatchStowed() {
        egressHatchStowed = false
    }
}
