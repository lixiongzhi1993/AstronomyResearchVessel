package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.companion.CompanionSpec
import com.spacetraveler.companion.adapter.CompanionSystem
import com.spacetraveler.gaze.GazeResult
import com.spacetraveler.hud.HudDeckHit
import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.hudDeckPickVisible
import com.spacetraveler.hud.hudPanelPointM
import com.spacetraveler.interaction.GrabCalibrationBoxes
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.tutorial.TutorialRay
import com.spacetraveler.tutorial.hudTopic

/** 仅收到指代问句时读取当前物体。视线来源与操作面板一致，眼追降级使用头朝向。 */
internal fun PortholeEditorHost.focusedGuide(
    gaze: GazeResult,
    panels: Map<HudPanelSlot, HudDeckVisiblePanel>,
    tablet: Boolean,
    cockpit: Boolean,
    anchor: Boolean,
    chart: Boolean,
    companion: CompanionSystem?,
): String? {
    val pick = TutorialRay(gaze.originM, gaze.direction)
    val pointer = HudPointer(pick.eye, pick.ray)
    val hit = hudDeckPickVisible(pointer, null, panels) as? HudDeckHit.Panel
    if (hit != null) {
        val panel = panels.getValue(hit.slot)
        val point = hudPanelPointM(panel.visiblePose, hit.point, panel.widthM, panel.heightM)
        pick.offer(hit.slot.hudTopic.answer, point.distanceTo(pick.eye))
    }
    fun fixture(id: String, clip: String, origin: Vec3, rotation: FlightQuat) {
        val shape = GrabCalibrationBoxes.of(id) ?: return
        pick.box(clip, origin + rotation.rotate(shape.centerM), shape.halfM, rotation)
    }
    if (tablet) entityPoseOf(tabletBackplate)?.let { (at, q) -> fixture(GrabCatalog.tablet.id, "seetablet", at, q) }
    if (cockpit) cockpitRig?.grabFixtures()?.forEach { part ->
        val at = part.positionM()?.toVec3() ?: return@forEach
        val clip = when (part.id) {
            GrabCatalog.throttle.id, GrabCatalog.throttleLever.id -> "seelever"
            GrabCatalog.joystick.id, GrabCatalog.joystickLever.id -> "seestick"
            else -> "seeconsole"
        }
        fixture(part.id, clip, at, part.rootQuat() ?: FlightQuat.IDENTITY)
    }
    if (anchor) navAnchorPositionM?.let {
        pick.sphere("shipanchor", it, GrabCalibrationBoxes.NAV_ANCHOR_HALF_M)
    }
    cabinPortholeGrab.gazeDistance(pick.eye, pick.ray)?.let { pick.offer("seewindow", it) }
    musicBoxSystem?.let { box ->
        if (box.shownForGuide) box.instrumentCalibrationPose()?.let {
            pick.sphere("discplay", it.first, GrabCalibrationBoxes.MUSIC_BOX_HALF_M)
        }
        box.visitGuideRecords { at, radius -> pick.sphere("seedisc", at, radius) }
    }
    if (chart && immersiveChartHost.visible && immersiveChartHost.rigReady) {
        val pose = immersiveChartHost.placement
        val half = immersiveChartHost.session.params.cubeEdgeM.toFloat() * .5f
        pick.box("chartuse", pose.centerM, Vec3(half, half, half), pose.rotation)
    }
    companion?.let { bird ->
        bird.visibleHeadM?.let { pick.sphere("seebird", it, .07f) }
        bird.perchBaseM()?.let {
            val half = CompanionSpec.PERCH_SIZE_M * .5f
            pick.box("seeperch", it + Vec3.UP * half.y, half, bird.perchRotation())
        }
        bird.nectarBaseM()?.let {
            val half = CompanionSpec.FLOWER_SIZE_M * .5f
            pick.box("seeflower", it + Vec3.UP * half.y, half)
        }
    }
    val source = if (gaze.hasEyeData && gaze.stabilized?.degraded == false) "eye" else "head"
    Log.i("SpaceTraveler", "TUTORIAL: 指代 source=$source hit=${pick.id} meters=${pick.distanceM}")
    return pick.id
}
