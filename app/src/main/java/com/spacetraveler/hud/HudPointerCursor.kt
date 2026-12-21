package com.spacetraveler.hud

import com.spacetraveler.math.Vec3

/**
 * 指向光标的一次摆位（米，Stage 坐标）。
 *
 * 光标是**手柄射线的落点反馈**：玩家抬手指向 HUD 时，必须能看见"我正指着哪"，
 * 否则面板、图标都只是"感觉上应该点得到"的东西（用户 2026-11-04 反馈：
 * "手柄的指向光点无法出现在收缩按钮上，所以打不开虚拟面板"）。
 *
 * @param pose 四边形中心的姿态（正面朝眼睛，上方向为世界 +Y 的投影）
 * @param sizeM 四边形边长（米）：按角尺寸与到眼睛的距离反算，所以远近看起来一样大
 * @param onTarget `true` = 停在命中点上（图标 / 球 / 面板某一行）；
 *   `false` = 没命中任何东西，停在固定深度的兜底位置（玩家仍然能看见指向）
 */
data class HudCursorPlacement(
    val pose: HudPanelPose,
    val sizeM: Float,
    val onTarget: Boolean,
)

/**
 * 把一条指向换算成"光标摆在哪、多大"。
 *
 * ## 为什么光标要按角度而不是按米定尺寸
 *
 * 命中点可能在图标上（0.95 m），也可能在某块面板上（1.15 m）；同一块面板上，
 * 中心与斜着看的角也差几厘米。固定米数会让光标"近处一大坨、远处一个小点"，
 * 玩家读不到"这一下点得准不准"。按 [HudDeckSpec.CURSOR_ANGULAR_DIAMETER_DEGREES]
 * 反算物理边长，看起来就始终是同一个大小。
 *
 * ## 为什么没命中也要画
 *
 * 只在命中时画光标，玩家扫过空处时界面毫无反应 —— 会以为手柄断了。
 * 没命中时把它停在 [HudDeckSpec.CURSOR_MISS_DISTANCE_M] 的正前方，
 * 至少"指向还在、只是没落在可点的东西上"这件事是看得见的。
 *
 * 纯函数（不碰 SDK），可单测。
 *
 * @param pointer 指向（手柄射线；注视一般不需要光标，由调用方决定要不要画）
 * @param eyeM 眼睛位置（米，Stage 坐标）——光标正面朝它，斜看不会扁
 * @param anchorM 命中点（米）；`null` = 没命中任何可点目标
 * @return 摆位；指向退化成零向量时返回 `null`（这一帧不画）
 */
fun hudCursorPlacement(pointer: HudPointer, eyeM: Vec3, anchorM: Vec3?): HudCursorPlacement? {
    val direction = pointer.direction.normalized()
    if (direction == Vec3.ZERO) return null
    val center = anchorM ?: (pointer.originM + direction * HudDeckSpec.CURSOR_MISS_DISTANCE_M)
    val toEyeRaw = eyeM - center
    val distanceM = toEyeRaw.length()
    // 光标正好落在眼睛位置上（几何退化）：用"反方向"当正面，并按兜底深度给尺寸
    val toEye = if (distanceM > MIN_CURSOR_DISTANCE_M) toEyeRaw / distanceM else -direction
    val sizeM =
        HudDeckSpec.cursorSizeMeters(
            if (distanceM > MIN_CURSOR_DISTANCE_M) distanceM else HudDeckSpec.CURSOR_MISS_DISTANCE_M,
        )
    return HudCursorPlacement(
        pose = HudPanelPose(centerM = center, toEye = toEye, upAxis = orthogonalUp(toEye, Vec3.UP)),
        sizeM = sizeM,
        onTarget = anchorM != null,
    )
}

/** 光标与眼睛的最小距离（米）：再近就贴在脸上，正面朝向没有意义。 */
private const val MIN_CURSOR_DISTANCE_M = 0.05f
