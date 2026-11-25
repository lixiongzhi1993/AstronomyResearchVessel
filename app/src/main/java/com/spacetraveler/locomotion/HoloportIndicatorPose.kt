package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3

/**
 * 一次落点指示器的**几何**（全部是 Stage 坐标 / 米，纯数据）。
 *
 * 存在的理由：`locomotion/adapter/HoloportIndicator` 只该做"把数写进 ECS"，
 * 而"弧从哪开始、落点在哪、地面高差多少"是纯几何换算 —— 放在这里就能 JVM 单测，
 * 也让组合根不必知道抛物线的画法。
 *
 * @param originStageM 弧起点（形象脚下，Stage 米）
 * @param yawRadians 弧的朝向（弧度，绕 +Y；0 = 朝 Stage −Z）
 * @param landingOffsetM 落点相对弧起点的**水平**偏移（米）
 * @param landingHeightM 落点地面相对弧起点地面的高度差（米；不可用时为 0）
 * @param apexHeightM 弧顶相对"起点 → 落点"直线的抬高（米）
 * @param usable 落点是否站得住（决定颜色：可用 = 冷白，不可用 = 红）
 * @param hasLandingRing 是否画落点圈（落点不可用时没有地面点，不画圈）
 */
data class HoloportIndicatorPose(
    val originStageM: Vec3,
    val yawRadians: Float,
    val landingOffsetM: HorizontalPoint,
    val landingHeightM: Double,
    val apexHeightM: Double,
    val usable: Boolean,
    val hasLandingRing: Boolean,
) {

    /** 落点圈的 Stage 位置（米）；`null` = 没有落点圈。 */
    fun landingRingStageM(): Vec3? {
        if (!hasLandingRing) return null
        return Vec3(
            (originStageM.x + landingOffsetM.xM).toFloat(),
            (originStageM.y + landingHeightM).toFloat(),
            (originStageM.z + landingOffsetM.zM).toFloat(),
        )
    }

    companion object {

        /**
         * 由一次瞄准结果生成指示器几何（不改任何状态）。
         *
         * 两种情形：
         * - **落点可用**：弧画到落点，末端落在落点的地面上（`landingHeightM` 让弧不会悬空）；
         * - **落点被拒**（悬崖 / 无地形）：仍然按推杆量画一条红弧到"想去的距离"，
         *   但不画落点圈 —— 玩家需要看见"推杆有反应，只是那里站不住"，
         *   而不是松手才发现"什么都没发生"（设计 §2.3.3「弧变红」）。
         *
         * @param aim 瞄准结果（`Idle` 不该传进来，调用方先判）
         * @param originStageM 弧起点（形象脚下，Stage 米）
         * @param yawRadians 推杆方位（弧度，绕 +Y）
         * @param landingGroundYM 落点处的地面 Stage Y（米）；`null` 或不可用时按起点高度算
         */
        fun of(
            aim: HoloportAim,
            originStageM: Vec3,
            yawRadians: Float,
            landingGroundYM: Double?,
        ): HoloportIndicatorPose {
            val landing = aim.landing
            if (landing != null) {
                val origin = HorizontalPoint(
                    xM = originStageM.x.toDouble(),
                    zM = originStageM.z.toDouble(),
                )
                val groundY = landingGroundYM ?: originStageM.y.toDouble()
                return HoloportIndicatorPose(
                    originStageM = originStageM,
                    yawRadians = yawRadians,
                    landingOffsetM = landing - origin,
                    landingHeightM = groundY - originStageM.y,
                    apexHeightM = aim.arcHeightM,
                    usable = aim.isUsable,
                    hasLandingRing = true,
                )
            }
            val requested = if (aim.requestedDistanceM.isFinite()) {
                aim.requestedDistanceM.coerceIn(0.0, Holoport.MAX_DISTANCE_M)
            } else {
                0.0
            }
            return HoloportIndicatorPose(
                originStageM = originStageM,
                yawRadians = yawRadians,
                landingOffsetM = Holoport.forwardOf(yawRadians) * requested,
                landingHeightM = 0.0,
                apexHeightM = Holoport.arcHeightOf(requested),
                usable = false,
                hasLandingRing = false,
            )
        }
    }
}
