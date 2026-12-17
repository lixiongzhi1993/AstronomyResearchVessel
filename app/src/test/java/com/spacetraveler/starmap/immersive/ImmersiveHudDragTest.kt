package com.spacetraveler.starmap.immersive

import com.spacetraveler.flight.PadDeflection
import com.spacetraveler.flight.PadShaping
import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class ImmersiveHudDragTest {
    private val pad = ImmersiveHudLayout.panPadRect()
    private val radius = (pad.width * ImmersiveHud.PANEL_WIDTH_M / 2).toFloat()
    private val hand = Vec3(0.4f, 1.1f, -0.2f)
    private val front = pose(ImmersiveCubeFace.FRONT)

    private fun pose(face: ImmersiveCubeFace) = ImmersiveGeometry.hudPoseOnFace(
        face, face.normalAxis * 1.45f, Vec3.ZERO, ImmersiveChartParams.DEFAULT,
    )

    private fun point(pose: ImmersiveHudPose, rect: ImmersiveHudLayout.Rect = pad) =
        pose.centerM + pose.right * ((rect.centerU - 0.5) * ImmersiveHud.PANEL_WIDTH_M).toFloat() +
            pose.up * ((rect.centerV - 0.5) * ImmersiveHud.PANEL_HEIGHT_M).toFloat()

    private fun center(pose: ImmersiveHudPose) =
        ImmersiveHudPointer.atPoint(pose, point(pose), ImmersiveHudTab.SETTINGS)!!

    @Test
    fun radialCaptureExcludesCornersAndPointsBehindThePanel() {
        val p = point(front)
        assertEquals(ImmersiveHudLayout.Target.Button(ImmersiveHudAction.PAN_PAD), center(front).target)
        val corner = p + (front.up + front.right) * (radius * 0.9f)
        assertNull(ImmersiveHudPointer.atPoint(front, corner, ImmersiveHudTab.SETTINGS)!!.target)
        assertNull(ImmersiveHudPointer.atPoint(front, p - front.normal * 0.02f, ImmersiveHudTab.SETTINGS))
        assertNull(ImmersiveHudPointer.atPoint(front, Vec3(Float.NaN, 0f, 0f), ImmersiveHudTab.SETTINGS))
    }

    @Test
    fun diagonalHoldClampsSpeedInThePlaneOfEveryFace() {
        for (face in ImmersiveCubeFace.entries) {
            val pose = pose(face)
            val drag = ImmersiveHudDrag()
            assertTrue(drag.begin(pose, center(pose), hand))
            val direction = (pose.right * 3f + pose.up * 4f).normalized()
            val delta = drag.step(0.05f, pose, hand + direction * 0.3f, null)
            assertEquals(1f, drag.knob.radius, 1e-5f)
            assertEquals(0.015f, Vec3.dot(direction, delta), 1e-6f)
            assertEquals(0f, Vec3.dot(pose.normal, delta), 1e-6f)
        }
    }

    @Test
    fun deadZoneDoesNotPanAndReleaseSpringsOnlyTheKnob() {
        val session = ImmersiveChartSession()
        val drag = ImmersiveHudDrag()
        drag.begin(front, center(front), hand)
        assertEquals(0f, drag.step(0.05f, front, hand + front.right * 0.003f, null).length(), 1e-6f)
        val moved = hand + front.right * radius
        repeat(10) { session.dragChartBy(drag.step(0.05f, front, moved, null)) }
        val before = session.state.panM
        assertEquals(0.15f, before.length(), 1e-5f)
        assertEquals(Vec3.ZERO, drag.step(0.04f, front, null, null))
        assertFalse(drag.active)
        assertTrue(drag.knob.radius in 0.1f..0.9f)
        assertEquals(Vec3.ZERO, drag.step(PadShaping.SPRING_RETURN_SECONDS, front, moved, null))
        assertEquals(PadDeflection.CENTER, drag.knob)
        assertEquals(before, session.state.panM)
    }

    @Test
    fun leavingOrSwitchingTheFaceCancelsCaptureAndLongFramesAreCapped() {
        val drag = ImmersiveHudDrag()
        drag.begin(front, center(front), hand)
        val moved = hand + front.up
        assertEquals(0.03f, drag.step(5f, front, moved, null).length(), 1e-6f)
        assertEquals(Vec3.ZERO, drag.step(0.05f, pose(ImmersiveCubeFace.LEFT), moved, null))
        assertFalse(drag.active)
        drag.begin(front, center(front), hand)
        assertEquals(Vec3.ZERO, drag.step(0.05f, null, moved, null))
        assertFalse(drag.active)
    }

    @Test
    fun triggerCanLeaveThePadWithoutChangingControl() {
        val drag = ImmersiveHudDrag()
        drag.begin(front, center(front))
        val origin = front.centerM + front.normal
        val ray = ImmersivePickRay(origin, (front.centerM + front.right - origin).normalized())
        assertTrue(Vec3.dot(drag.step(0.03f, front, hand, ray), front.right) > 0f)
        assertNull(drag.zoom)
        assertEquals(Vec3.ZERO, drag.step(0.03f, front, hand, null))
        assertFalse(drag.active)
    }

    @Test
    fun sliderCaptureDoesNotPanAndReleaseClearsItsThumb() {
        val drag = ImmersiveHudDrag()
        val track = ImmersiveHudLayout.zoomTrackRect()
        val hit = ImmersiveHudPointer.atPoint(front, point(front, track), ImmersiveHudTab.SETTINGS)!!
        assertTrue(drag.begin(front, hit, hand))
        assertFalse(drag.begin(front, center(front), hand))
        assertEquals(Vec3.ZERO, drag.step(0.03f, front, hand + front.up, null))
        assertEquals(1f, drag.zoom)
        drag.step(0.03f, front, null, null)
        assertNull(drag.zoom)
    }

    @Test
    fun platformAndRayAgreeOnEveryControlAcrossAllPages() {
        val contexts = listOf(
            ImmersiveHudLayout.Context(stopCount = 8, firstStop = 5),
            ImmersiveHudLayout.Context(ImmersiveHudLayout.SearchMode.RESULTS, resultCount = 5),
        )
        for (page in ImmersiveHudTab.entries) for (context in contexts) {
            for (region in ImmersiveHudLayout.regions(page, context)) {
                val pos = point(front, region.rect)
                val hit = ImmersiveHudPointer.atPoint(front, pos + front.normal * 0.002f, page, context)
                assertEquals(region.target, hit?.target)
                val ray = ImmersivePickRay(pos + front.normal, -front.normal)
                assertEquals(region.target, ImmersiveHudPointer.hit(front, ray, page, context)?.target)
            }
        }
    }
}
