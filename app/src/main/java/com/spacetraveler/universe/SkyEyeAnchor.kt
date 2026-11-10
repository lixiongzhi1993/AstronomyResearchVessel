package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import kotlin.math.sqrt

/**
 * 天球「跟死眼位」策略：球心每帧钉在眼睛上（只平移、不旋转）。
 *
 * ## 2026-11-03：去掉 1 cm 网格与 10 Hz 节流
 *
 * 旧实现量化到 1 cm + 组合根 10 Hz 采样，步行时球心阶跃被读成「天跟着顿」。
 * 跟死 = 每帧写当前眼位；仅用亚毫米 epsilon 挡住浮点抖，避免无意义的 ECS 写入。
 *
 * ## 为什么必须跟眼
 *
 * 1. **球面翻转**：只画背面；球心不在眼上时玩家走出球外会镜像穿帮。
 * 2. **方向恒定**：跟眼后所有天空层相对眼睛只有方向、没有平移视差 —— 无限远应有行为。
 *
 * 朝向仍由飞行姿态写在另一实体上，不跟头转（挂 HMD 会叠转两次）。
 */
object SkyEyeAnchor {

    /**
     * 球心写入的最小位移（米）。
     *
     * 0.5 mm：低于头显噪声与站立微抖的常见量级，避免「站着不动仍每帧 setPosition」；
     * 远小于旧 1 cm 阶跃，步行时视觉连续。
     */
    const val MOVE_EPSILON_METERS = 0.0005f

    /**
     * 眼到球心的距离上限，以球半径的比例表示（`|eye − center| ≤ 0.8 R`）。
     *
     * 0.8 留 20% 余量：球面不翻转的安全判据。
     */
    const val EYE_ENCLOSURE_SHARE = 0.8f

    /**
     * 规范化眼位：非有限值压成 0，避免 NaN 写进 Transform 后整颗天球永久消失。
     *
     * 不再做厘米网格量化（旧 [SNAP_METERS] 已废止）。
     *
     * @param eyeWorldM 眼睛位置（米，Stage 坐标）
     */
    fun snap(eyeWorldM: Vec3): Vec3 =
        Vec3(
            finiteOrZero(eyeWorldM.x),
            finiteOrZero(eyeWorldM.y),
            finiteOrZero(eyeWorldM.z),
        )

    /**
     * 球心是否需要重新写一次。
     *
     * @param currentAnchorM 当前球心；`null` = 还没摆过
     * @param nextAnchorM 目标球心（应已过 [snap]）
     */
    fun needsMove(currentAnchorM: Vec3?, nextAnchorM: Vec3): Boolean {
        if (currentAnchorM == null) return true
        val dx = currentAnchorM.x - nextAnchorM.x
        val dy = currentAnchorM.y - nextAnchorM.y
        val dz = currentAnchorM.z - nextAnchorM.z
        return sqrt(dx * dx + dy * dy + dz * dz) > MOVE_EPSILON_METERS
    }

    /**
     * 眼睛是否被球安全地包住。
     *
     * @param eyeWorldM 眼睛位置（米）
     * @param centerWorldM 球心（米）
     * @param radiusM 球半径（米）
     */
    fun encloses(eyeWorldM: Vec3, centerWorldM: Vec3, radiusM: Float): Boolean {
        if (radiusM <= 0f) return false
        return eyeWorldM.distanceTo(centerWorldM) <= EYE_ENCLOSURE_SHARE * radiusM
    }

    private fun finiteOrZero(valueM: Float): Float = if (!valueM.isFinite()) 0f else valueM

    /**
     * 旧常量名保留为 [MOVE_EPSILON_METERS] 的别名，避免外部调试代码编译失败。
     *
     * 语义已变：不再是 1 cm 网格步长。
     */
    @Deprecated("已改为 MOVE_EPSILON_METERS（跟死，无厘米网格）", ReplaceWith("MOVE_EPSILON_METERS"))
    const val SNAP_METERS = MOVE_EPSILON_METERS
}
