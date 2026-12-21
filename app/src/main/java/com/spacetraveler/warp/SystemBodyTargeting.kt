package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.angularDistanceDegrees

/**
 * 系统内**星体**（恒星 / 行星）的锁定。
 *
 * ## 与 [WarpTargeting] 的三处不同（每处都是一个决定）
 *
 * | 项 | [WarpTargeting] | 本类 | 为什么 |
 * | --- | --- | --- | --- |
 * | 候选集 | 程序化宇宙的三层结构 | 已抵达星系的恒星 + 行星 | 星体是抵达后现场摊出来的，不在目标表里 |
 * | 锥 | 8° 瞄准锥 + 60° 兜底锥 | **只有 8° 瞄准锥** | 兜底 60° 会让"刚抵达、正对着主星"时永远锁着主星，想跃迁出本系必须先转 60°。8° 只认玩家指着的方向：转开就自然回落到上层结构 |
 * | 排序 | 层级 → 角距 → 线距 | 只比角距 | 同系天体之间没有层级差，玩家指点哪颗就锁哪颗 |
 *
 * ## 为什么单独一个对象而不是塞进 `WarpTargeting`
 *
 * `WarpTargeting` 是**无状态检索器**，拿一份固定的目标表工作；星体表会随抵达改变。
 * 分开之后两边都能各自单测：想验"星体只在 8° 锥内被锁"，不需要造一个宇宙。
 */
object SystemBodyTargeting {

    /**
     * 星体锁定的锥半角（度）。
     *
     * 直接取结构目标的瞄准锥（[WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES] = 8°）：
     * 同一个"指着谁锁谁"的手感，玩家不用学第二套角度。
     */
    const val ACQUIRE_CONE_HALF_ANGLE_DEGREES = WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES

    /**
     * 在瞄准锥里挑一个星体。
     *
     * @param heading 船头方向（天球坐标，不必单位化）
     * @param bodies 本系星体（主星在前、行星在后，见
     *   [com.spacetraveler.universe.systemBodyTargetsOf]）
     * @param maxAngleDegrees 锥半角（度）
     * @return 命中的星体与角距；锥内没有星体时返回 `null`（调用方随后退到上层结构）
     */
    fun acquire(
        heading: Vec3,
        bodies: List<WarpTarget>,
        maxAngleDegrees: Float = ACQUIRE_CONE_HALF_ANGLE_DEGREES,
    ): WarpAim? {
        if (bodies.isEmpty()) return null
        val unit = heading.normalized()
        // 零方向 = 没有视线（与 WarpTargeting 同一判据：SDK 的 normalize 在零向量上会抛）
        if (unit.lengthSquared() < 0.5f) return null
        var best: WarpTarget? = null
        var bestAngle = Float.MAX_VALUE
        bodies.forEach { body ->
            if (!body.kind.isCelestialBody) return@forEach
            val angle = angularDistanceDegrees(unit, body.direction)
            if (angle > maxAngleDegrees) return@forEach
            // 同角距时几乎不可能出现（方向都不同）；挑了先出现的那个，结果确定即可
            if (angle < bestAngle) {
                bestAngle = angle
                best = body
            }
        }
        return best?.let { WarpAim(target = it, angularDistanceDegrees = bestAngle) }
    }
}
