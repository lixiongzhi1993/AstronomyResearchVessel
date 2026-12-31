package com.spacetraveler.hud

import com.spacetraveler.math.Vec3

/** 靠近顶板。普通说明的摇杆位于纹理宽度的 36% 处。 */
internal fun controllerLabelPose(
    eye: Vec3, grip: Vec3, aim: Vec3, up: Vec3, left: Boolean,
): HudPanelPose? =
    controllerThumbPose(eye, grip, aim, up, rightM = if (left) .044f else .030f)

/**
 * Windows 模式只有左手菜单键的提示。PSP 系统窗可能盖住伸向视野中央的文字。
 * 将 16 cm 宽的文字贴在左手外侧，靠近手柄的一边离拇指投影 14 mm，略低于按键。
 * 锚点只随手柄和眼位移动，不受窗口位置、分辨率或应用名称影响。
 */
internal fun controllerMenuPose(eye: Vec3, grip: Vec3, aim: Vec3, up: Vec3): HudPanelPose? =
    controllerThumbPose(eye, grip, aim, up, rightM = -.094f, downM = .048f)

/**
 * Anchor near the controller's top plate, then billboard text toward the eyes.
 * The SDK exposes a grip pose, not per-button coordinates. All vectors are in room metres.
 */
private fun controllerThumbPose(
    eye: Vec3, grip: Vec3, aim: Vec3, up: Vec3, rightM: Float, downM: Float = 0f,
): HudPanelPose? {
    val thumb = grip + up * .032f + aim * .015f
    val toward = eye - thumb
    if (toward.length() !in .10f..2.5f) return null
    val normal = toward.normalized()
    val horizontal = Vec3.cross(Vec3.UP, normal).normalized()
    if (horizontal == Vec3.ZERO) return null
    val vertical = Vec3.cross(normal, horizontal).normalized()
    val center = thumb + normal * .008f + horizontal * rightM
    return HudPanelPose(if (downM == 0f) center else center - vertical * downM, normal, vertical)
}

/** 操作限制随握把移动。速度提示在右握把右侧，飞行提示在杆顶上方。 */
internal fun cockpitHintPose(eye: Vec3, grip: Vec3, throttle: Boolean): HudPanelPose? {
    val toward = eye - grip
    if (toward.length() !in .10f..5f) return null
    val normal = toward.normalized()
    val right = Vec3.cross(Vec3.UP, normal).normalized()
    if (right == Vec3.ZERO) return null
    val up = Vec3.cross(normal, right).normalized()
    val center = grip + normal * .012f +
        if (throttle) right * .122f + up * .035f else up * .078f
    return HudPanelPose(center, normal, up)
}

/** 置于方向文字上方，独立显示，不遮住速度或 A/B 键提示。 */
internal fun HudPanelPose.controllerHintPose(): HudPanelPose =
    copy(centerM = centerM + upAxis * .068f)
