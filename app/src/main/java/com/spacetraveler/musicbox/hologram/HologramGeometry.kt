package com.spacetraveler.musicbox.hologram

import com.spacetraveler.math.Vec3

/**
 * 平板全息预览的**几何与判定**（纯函数，JVM 可测）。
 *
 * ## 需求口径（设计 §7.3 / §7.4）
 *
 * | 项 | 值 | 来源 |
 * | --- | --- | --- |
 * | 球心位置 | 屏幕中心 + 屏幕法线 × 0.40 m | 用户"平板前方约40cm" |
 * | 直径 | 0.20 m | 用户"直径20cm" |
 * | 脱离阈值 | 球心偏离原位 ≥ 0.05 m | 用户"偏离达到5cm即变成实体" |
 * | 放回判定 | 松手点在原位 0.12 m 内，且在平板正面半球 | 设计 §7.4（宽容一点，玩家不必瞄准） |
 * | 打开动画 | 0.2 → 1.0 缩放，0.35 s | 设计 §7.4 |
 *
 * ## 为什么不把这几条写进 `MusicBoxSystem`
 *
 * "离原位多远算拿走"被三种输入共享：手部捏合、未来的手柄射线、调试指令。
 * 写成纯函数后，判定本身可以单测（本项目历史上"阈值散落三处"造成过多次不一致），
 * 而适配层只负责把实体摆到算出来的位置上。
 */
object HologramGeometry {

    /** 球心到屏幕中心的距离（米）。需求"球心距离平板中心 40cm"。 */
    const val SCREEN_TO_BODY_M: Float = 0.40f

    /** 全息球直径（米）。需求"直径 20cm"。 */
    const val BODY_DIAMETER_M: Float = 0.20f

    /** 半径（米）：实体按半径缩放。 */
    const val BODY_RADIUS_M: Float = BODY_DIAMETER_M * 0.5f

    /**
     * 打开动画起点缩放比例：从 0.2 长到 1.0。
     *
     * 为什么不是 0：完全从零长出来在 0.35 s 里只有几帧是可见的，
     * 看起来像"闪了一下"；0.2 起步能看出"从屏幕里长出来"。
     */
    const val OPEN_START_SCALE: Float = 0.2f

    /** 打开 / 关闭动画时长（秒）。 */
    const val OPEN_SECONDS: Float = 0.35f

    /** 脱开阈值（米）：球心偏离原位达到这个距离即"变成实体"。需求"5cm"。 */
    const val DETACH_THRESHOLD_M: Float = 0.05f

    /** 放回判定半径（米）：松手点到原位这么近就算"想放回平板"。 */
    const val PUT_BACK_RADIUS_M: Float = 0.12f

    /**
     * 抓握命中球半径（米）。
     *
     * 6 cm 而不是 10 cm（球的半径）：组合根给的是**掌心**，掌心比指尖低 4–6 cm，
     * 2 cm 的球会让"看得见捏住"与"判定命中"对不上。6 cm 仍在 20 cm 球附近，
     * 不会把"伸手去摸别的物体"误判成抓球。
     */
    const val PICK_RADIUS_M: Float = 0.06f

    /** 全息球球心的世界位置（米，Stage 坐标）。 */
    fun slotCenterM(screenCenterM: Vec3, normalM: Vec3): Vec3 {
        val normal = normalizeOrForward(normalM)
        return screenCenterM + normal * SCREEN_TO_BODY_M
    }

    /**
     * 点是否在平板**正面**半球。
     *
     * 放回判定必须同时满足这一条：玩家把手伸到平板背后松手，
     * 那里的球心投影距离可能也在 12 cm 内，但玩家看不到、显然不是"放回"。
     */
    fun isInFrontHemisphere(pointM: Vec3, screenCenterM: Vec3, normalM: Vec3): Boolean {
        val normal = normalizeOrForward(normalM)
        return Vec3.dot(pointM - screenCenterM, normal) > 0f
    }

    /** 球心离原位多远（米）。 */
    fun offsetFromSlotM(pointM: Vec3, screenCenterM: Vec3, normalM: Vec3): Float =
        pointM.distanceTo(slotCenterM(screenCenterM, normalM))

    /** 是否已经达到"变成实体"的阈值。 */
    fun shouldDetach(pointM: Vec3, screenCenterM: Vec3, normalM: Vec3): Boolean =
        offsetFromSlotM(pointM, screenCenterM, normalM) >= DETACH_THRESHOLD_M

    /**
     * 松手点能否把天体放回平板。
     *
     * @return `true` = 距离原位 ≤ 12 cm 且在正面半球
     */
    fun canPutBack(releaseM: Vec3, screenCenterM: Vec3, normalM: Vec3): Boolean {
        val normal = normalizeOrForward(normalM)
        val toPoint = releaseM - screenCenterM
        if (Vec3.dot(toPoint, normal) <= 0f) return false
        return releaseM.distanceTo(screenCenterM + normal * SCREEN_TO_BODY_M) <= PUT_BACK_RADIUS_M
    }

    /**
     * 打开 / 关闭动画的当前缩放比例。
     *
     * @param openFraction 0..1 的进度（由 [advanceFraction] 推进）
     * @return 0.2..1.0
     */
    fun scaleOf(openFraction: Float): Float {
        val f = openFraction.coerceIn(0f, 1f)
        return OPEN_START_SCALE + (1f - OPEN_START_SCALE) * f
    }

    /**
     * 按帧间隔推进打开进度（0 → 1 或 1 → 0）。
     *
     * @param current 当前进度
     * @param opening `true` = 走向 1，`false` = 走向 0
     * @param deltaSeconds 帧间隔（秒）
     */
    fun advanceFraction(current: Float, opening: Boolean, deltaSeconds: Float): Float {
        val step = (deltaSeconds / OPEN_SECONDS).coerceAtLeast(0f)
        return if (opening) (current + step).coerceAtMost(1f) else (current - step).coerceAtLeast(0f)
    }

    /** 法线退化（零向量 / 平台坏值）时退回 Stage 正前方，避免 NaN 四元数让实体消失。 */
    private fun normalizeOrForward(normalM: Vec3): Vec3 {
        if (normalM.lengthSquared() < MIN_NORMAL_LENGTH_SQUARED) return Vec3.FORWARD
        return normalM.normalized()
    }

    /** 法线"够不够长"的判据（模长平方，无单位）。 */
    private const val MIN_NORMAL_LENGTH_SQUARED = 1e-8f
}
