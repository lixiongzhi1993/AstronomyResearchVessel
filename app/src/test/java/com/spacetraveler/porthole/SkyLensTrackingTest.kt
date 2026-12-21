package com.spacetraveler.porthole

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.porthole.SkyLensTracking.Change
import com.spacetraveler.surface.GazeConeLod
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.*
import org.junit.Test

class SkyLensTrackingTest {
    private val hole = SkyBody(Vec3.FORWARD, 82.04931f, 1f, 1f, 1f, SkyBodyKind.BLACK_HOLE, "PGC")
    private val tracking = SkyLensTracking()

    @Test fun `静止黑洞一万帧只首次偏折 投影与平面阴影相符`() {
        assertEquals(Change.WARP, tracking.sample(hole, 0))
        val baseline = tracking.lens!!
        assertEquals(44.72, Math.toDegrees(baseline.shadowHalfAngleRad), 0.02)
        for (i in 1L..10000L) {
            val step = tracking.sample(hole, i * 16)
            assertTrue(step == Change.NONE || step == Change.CHECK_LAYERS)
            assertSame(baseline, tracking.lens)
        }
        assertEquals(Change.RESTORE, tracking.sample(null, 200000))
        assertFalse(tracking.clear())
        assertEquals(Change.NONE, tracking.sample(null, 200016))
    }

    @Test fun `离开与换目标作废在途工作并保持进退阈值`() {
        assertEquals(Change.NONE, tracking.sample(hole.copy(halfAngleDegrees = 1.9f), 0))
        assertEquals(Change.WARP, tracking.sample(hole.copy(halfAngleDegrees = 2f), 10))
        assertEquals(Change.WARP, tracking.sample(hole.copy(halfAngleDegrees = 1.7f), 200))
        val old = tracking.lens
        assertEquals(Change.RESTORE, tracking.sample(hole.copy(label = "B"), 202, busy = true))
        assertNull(tracking.lens)
        assertEquals(Change.WARP, tracking.sample(hole, 204))
        assertNotSame(old, tracking.lens)
        assertEquals(Change.RESTORE, tracking.sample(hole.copy(halfAngleDegrees = 1.59f), 205))
        assertEquals(Change.NONE, tracking.sample(hole.copy(direction = Vec3.ZERO), 206))
        assertEquals(Change.NONE, tracking.sample(hole.copy(halfAngleDegrees = Float.NaN), 207))
    }

    @Test fun `斜视窗口仍覆盖边角而完全越出窗边才降档`() {
        val eye = DoubleVec3(-1.5, 0.0, 0.0)
        val window = WindowViewport(
            DoubleVec3(0.0, 0.0, -1.0), DoubleVec3(1.0, 0.0, 0.0),
            DoubleVec3(0.0, 1.0, 0.0), DoubleVec3(0.0, 0.0, 1.0), 1.1, 0.68,
        )
        for (x in 0..10) for (y in 0..10) {
            val ray = (window.planePointAt(x / 10.0, y / 10.0) - eye).normalized()
            assertEquals(0.0, GazeConeLod.outsideWindowRad(eye, window, ray), 1e-7)
        }
        val outside = DoubleVec3(-1.0, 0.0, -1.0).normalized()
        assertTrue(GazeConeLod.outsideWindowRad(eye, window, outside) > Math.toRadians(40.0))
    }
}
