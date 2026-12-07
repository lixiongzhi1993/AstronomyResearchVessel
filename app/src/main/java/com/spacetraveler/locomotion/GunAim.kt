package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.hypot

/**
 * 一次"手枪指向"解出的移动输入（纯数据）。
 *
 * @param yawRadians 落点方位（弧度，绕 +Y；0 = Stage 正前方 −Z）
 * @param requestedDistanceM 食指钉住的地面点离形象的期望水平距离（米）
 * @param stickMagnitude 等价的摇杆量（0…1）：喂给 [HoloportDriver] 的同一套输入
 * @param usable 落点是否站得住（`false` 时提示不显示、确认无效）
 * @param aim 本帧落点的完整解算（含落点 / 弧高 / 阻塞原因）：
 *   瞄准阶段用它画预览弧，确认之前形象**不移动**
 */
data class GunAimSample(
    val yawRadians: Float,
    val requestedDistanceM: Double,
    val stickMagnitude: Float,
    val usable: Boolean,
    val aim: HoloportAimResult = HoloportAimResult.Idle,
) {
    companion object {
        /** 不可用样本：方向 / 距离都为 0。 */
        val NONE: GunAimSample = GunAimSample(0f, 0.0, 0f, false)
    }
}

/**
 * 食指射线 → 地面落点的**纯函数**（不 import SDK）。
 *
 * ## 两条落点规则
 *
 * 1. **食指朝下**（`direction.y < -0.02`）：沿三维射线步进，找射线第一次低于地面的位置。
 *    这是"指着地上一块说去那里"的直觉动作。
 * 2. **食指近似水平 / 朝上**：取水平方向前方 [HORIZONTAL_REACH_M] 的地面点。
 *    图 1 的姿势就是水平指；此时玩家要的是"往那边走"，不是"指脚尖"，所以给一个固定前伸距离。
 *
 * 无论哪条，最终都交给 [Holoport.resolveAim] 做"沿地面站得住"的检查 —— 落点
 * 与摇杆走共用同一套坡度 / 地形判据，不另写一份。
 */
object GunAim {

    /** 食指水平时默认前伸距离（米）：3 m ≈ 舱内房间对角线，也够看清形象走位。 */
    const val HORIZONTAL_REACH_M: Double = 3.0

    /** 最小移动距离（米）：低于它容易"原地抖"，直接不给落点。 */
    const val MIN_DISTANCE_M: Double = 0.6

    /** 三维射线步长（米）：与 `Holoport.SAMPLE_STEP_M` 同一量级。 */
    const val RAY_STEP_M: Double = 0.25

    /** 判定"食指朝下"的最小俯角正弦：约 1.1°，再平就按水平处理。 */
    const val DOWNWARD_MIN_Y: Float = -0.02f

    /**
     * 解一次落点。
     *
     * @param avatarGround 形象当前水平位置（米，世界水平坐标）：行走距离从这里量
     * @param indexTipM 食指尖位置（米，Stage 坐标）：射线的起点
     * @param indexDirection 食指前向（单位向量，Stage 坐标）
     * @param groundYAt Stage 水平点 → 该点地面高度（米，Stage 坐标）；`null` = 那一点没有地形
     * @param sampler 地面坡度 / 地形采样（与摇杆走同一份）
     * @return 移动输入；食指方向退化或落点不可用时 `usable = false`
     */
    fun sample(
        avatarGround: HorizontalPoint,
        indexTipM: Vec3?,
        indexDirection: Vec3?,
        groundYAt: (HorizontalPoint) -> Double?,
        sampler: GroundSampler,
    ): GunAimSample {
        if (indexTipM == null || indexDirection == null) return GunAimSample.NONE
        val direction = indexDirection.normalized()
        if (direction == Vec3.ZERO) return GunAimSample.NONE
        val horizontal = hypot(direction.x.toDouble(), direction.z.toDouble())
        // 手指正对地面（水平分量几乎为零）时没有"往哪走"的信息
        if (horizontal < 0.20) return GunAimSample.NONE
        val yaw = Holoport.yawOf(direction.x, direction.z)
        val forward = Holoport.forwardOf(yaw)

        val requested =
            if (direction.y >= DOWNWARD_MIN_Y) {
                HORIZONTAL_REACH_M
            } else {
                firstGroundHitDistance(
                    origin = avatarGround,
                    originY = indexTipM.y.toDouble(),
                    direction = direction,
                    horizontalLength = horizontal,
                    forward = forward,
                    groundYAt = groundYAt,
                ) ?: HORIZONTAL_REACH_M
            }
        val distance = requested.coerceIn(MIN_DISTANCE_M, Holoport.MAX_DISTANCE_M)
        val magnitude = Holoport.stickMagnitudeFor(distance)
        val aim = Holoport.resolveAim(avatarGround, yaw, magnitude, sampler)
        val usable = (aim as? HoloportAimResult.Aim)?.aim?.isUsable == true
        return GunAimSample(
            yawRadians = yaw,
            requestedDistanceM = distance,
            stickMagnitude = magnitude,
            usable = usable,
            aim = aim,
        )
    }

    /**
     * 沿三维射线找第一次低于地面的水平距离。
     *
     * @return 命中的水平距离（米）；没命中返回 `null`
     */
    private fun firstGroundHitDistance(
        origin: HorizontalPoint,
        originY: Double,
        direction: Vec3,
        horizontalLength: Double,
        forward: HorizontalPoint,
        groundYAt: (HorizontalPoint) -> Double?,
    ): Double? {
        val verticalPerMeter = direction.y.toDouble() / horizontalLength
        var distance = RAY_STEP_M
        while (distance <= Holoport.MAX_DISTANCE_M) {
            val point = origin + forward * distance
            val groundY = groundYAt(point)
            if (groundY != null) {
                val rayY = originY + verticalPerMeter * distance
                if (rayY <= groundY) return distance
            }
            distance += RAY_STEP_M
        }
        return null
    }

    /** 弧度 → 度（日志用）。 */
    fun degrees(yawRadians: Float): Float = (yawRadians * 180.0 / PI).toFloat()
}
