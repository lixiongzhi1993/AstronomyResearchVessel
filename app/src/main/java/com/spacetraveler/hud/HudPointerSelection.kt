package com.spacetraveler.hud

import com.spacetraveler.gaze.GazeResult

/** 命中、光标和诊断共用同一次选择，连接手柄不意味着选中了手柄。 */
enum class HudRayOrigin(val label: String) {
    EYE("眼追"), HEAD("头向（无眼追）"), DEGRADED("头向（眼追退化）"), CONTROLLER("手柄"), NONE("无")
}

internal data class HudPointerSelection(val pointer: HudPointer?, val origin: HudRayOrigin) {
    val fromController get() = origin == HudRayOrigin.CONTROLLER
}

internal fun selectHudPointer(
    mode: HoverRaySource,
    gaze: GazeResult,
    controller: HudPointer?,
): HudPointerSelection {
    if (mode == HoverRaySource.CONTROLLER ||
        (mode == HoverRaySource.PLATFORM_DEFAULT && !gaze.hasEyeData && controller != null)
    ) {
        return HudPointerSelection(controller, if (controller == null) HudRayOrigin.NONE else HudRayOrigin.CONTROLLER)
    }
    val origin = when {
        !gaze.hasEyeData -> HudRayOrigin.HEAD
        gaze.stabilized?.degraded == true -> HudRayOrigin.DEGRADED
        else -> HudRayOrigin.EYE
    }
    return HudPointerSelection(HudPointer(gaze.originM, gaze.direction), origin)
}
