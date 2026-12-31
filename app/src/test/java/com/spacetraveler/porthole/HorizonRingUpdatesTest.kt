package com.spacetraveler.porthole

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonRingUpdatesTest {
    @Test
    fun failedUpdateCanBeRetriedWithoutLosingLastDirection() {
        val updates = HorizonRingUpdates()
        val initial = Vec3.FORWARD
        assertTrue(updates.changed(initial, 30f))
        updates.commit(initial, 30f)
        assertFalse(updates.changed(initial, 30.04f))
        assertTrue(updates.changed(initial, 30.06f))
        assertTrue(updates.changed(Vec3.UP, 30f))
        assertSame(initial, updates.axis)
        assertTrue(updates.changed(Vec3.UP, 30f))
        updates.commit(Vec3.UP, 30f)
        assertFalse(updates.changed(Vec3.UP, 30f))
    }

    @Test
    fun hideKeepsBufferButReleaseDropsIt() {
        val updates = HorizonRingUpdates()
        val writer = updates.writer()
        updates.commit(Vec3.UP, 10f)
        updates.hide()
        assertNull(updates.axis)
        assertEquals(-1f, updates.halfAngleDegrees, 0f)
        assertTrue(updates.changed(Vec3.UP, 10f))
        assertSame(writer, updates.writer())
        updates.commit(Vec3.UP, 10f)
        updates.release()
        assertNull(updates.axis)
        assertNotSame(writer, updates.writer())
    }
}
