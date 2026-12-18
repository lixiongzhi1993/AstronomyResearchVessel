package com.spacetraveler.hud

import com.spacetraveler.gaze.EyeGazeRay
import com.spacetraveler.gaze.GazeOriginSource
import com.spacetraveler.gaze.GazePipeline
import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class HudPointerSelectionTest {
    private val controller = HudPointer(Vec3.UP, Vec3.RIGHT)
    private val pipeline = GazePipeline()
    private fun step(direction: Vec3?, time: Long) =
        pipeline.advance(direction?.let { EyeGazeRay(Vec3.UP, it, time) }, Vec3.UP, Vec3.FORWARD)

    @Test fun gazeWinsAndNeverEnablesControllerCursor() {
        val gaze = step(Vec3.RIGHT, 1)
        val missing = step(null, 2)
        val auto = HoverRaySource.PLATFORM_DEFAULT
        for (ray in listOf(null, controller)) {
            val pick = selectHudPointer(auto, gaze, ray)
            assertEquals(HudRayOrigin.EYE, pick.origin)
            assertFalse(pick.fromController)
            assertEquals(Vec3.RIGHT, pick.pointer!!.direction)
        }
        assertEquals(HudRayOrigin.HEAD, selectHudPointer(auto, missing, null).origin)
        assertTrue(selectHudPointer(auto, missing, controller).fromController)
        assertFalse(selectHudPointer(HoverRaySource.GAZE, missing, controller).fromController)
        assertNull(selectHudPointer(HoverRaySource.CONTROLLER, gaze, null).pointer)
        assertTrue(selectHudPointer(HoverRaySource.CONTROLLER, gaze, controller).fromController)
    }

    @Test fun degradedWithControllerUsesHeadAndHidesCursor() {
        step(Vec3.FORWARD, 1)
        step(Vec3.RIGHT, 2)
        step(Vec3.FORWARD, 3)
        val gaze = step(Vec3.RIGHT, 4)
        assertTrue(gaze.hasEyeData)
        assertEquals(GazeOriginSource.HUD_EYE, gaze.originSource)
        val pick = selectHudPointer(HoverRaySource.PLATFORM_DEFAULT, gaze, controller)
        assertEquals(Vec3.FORWARD, pick.pointer!!.direction)
        assertEquals(HudRayOrigin.DEGRADED, pick.origin)
        assertFalse(pick.fromController)
    }
}
