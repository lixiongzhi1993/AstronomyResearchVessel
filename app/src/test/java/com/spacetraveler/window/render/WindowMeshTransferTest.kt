package com.spacetraveler.window.render

import com.spacetraveler.window.shape.PlaneTriangle
import com.spacetraveler.window.shape.Point2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class WindowMeshTransferTest {
    private val released = mutableListOf<Any>()
    private val transfer = WindowMeshTransfer<Any> { released += it }
    private val face = "PortholeFace_7"
    private val band = "PortholeBand_7"
    private val a = PlaneTriangle(Point2(0f, 0f), Point2(1f, 0f), Point2(1f, 1f))
    private val b = PlaneTriangle(Point2(0f, 0f), Point2(1f, 1f), Point2(0f, 1f))
    private val mesh = Any()

    @Test fun identicalIndependentGeometryHasOneOwner() {
        val original = mutableListOf(a, b)
        transfer.put(face, original, mesh)
        original.clear()
        assertSame(mesh, transfer.take(face, listOf(a.copy(), b.copy())) { true })
        assertNull(transfer.take(face, listOf(a, b)) { true })
        transfer.clear()
        assertEquals(0, released.size)
    }

    @Test fun sameWindowAndCountWithDifferentCoordinatesNeedsUpload() {
        transfer.put(face, listOf(a, b), mesh)
        val changed = b.copy(third = Point2(0.00001f, 1f))
        assertNull(transfer.take(face, listOf(a, changed)) { true })
        assertSame(mesh, released.single())
    }

    @Test fun reverseWindingMustNotReuse() {
        transfer.put(face, listOf(a), mesh)
        assertNull(transfer.take(face, listOf(a.copy(second = a.third, third = a.second))) { true })
        assertSame(mesh, released.single())
    }

    @Test fun otherWindowAndBandCannotTakeFace() {
        transfer.put(face, listOf(a), mesh)
        assertNull(transfer.take(band, listOf(a)) { true })
        assertNull(transfer.take("PortholeFace_8", listOf(a)) { true })
        assertSame(mesh, transfer.take(face, listOf(a)) { true })
    }

    @Test fun invalidHandleIsRetiredAndNeverReused() {
        transfer.put(face, listOf(a), mesh)
        assertNull(transfer.take(face, listOf(a)) { false })
        assertNull(transfer.take(face, listOf(a)) { true })
        assertSame(mesh, released.single())
    }

    @Test fun replacedOrUnclaimedResourcesReleasedOnce() {
        val newer = Any()
        transfer.put(face, listOf(a), mesh)
        transfer.put(face, listOf(b), newer)
        transfer.clear()
        transfer.clear()
        assertEquals(listOf(mesh, newer), released)
    }

    @Test fun reserveRequiresExactLayoutAndSuccessfulFullWrite() {
        transfer.offerUnused(false, mesh)
        assertNull(transfer.takeUnused(true) { error("不能把平面槽交给带 UV 的窗框") })
        assertNull(transfer.take(face, listOf(a)) { true })
        assertSame(mesh, transfer.takeUnused(false) { true })
        transfer.clear()
        assertEquals(emptyList<Any>(), released)
    }

    @Test fun failedWritePressureAndLateWorkerReleaseOnlyUnclaimedResources() {
        val invalid = Any()
        val spare = Any()
        val late = Any()
        transfer.offerUnused(true, mesh)
        transfer.offerUnused(true, invalid)
        transfer.offerUnused(true, spare)
        assertNull(transfer.takeUnused(true) { false })
        assertNull(transfer.takeUnused(true) { error("SDK") })
        transfer.stopPreparing()
        transfer.offerUnused(false, late)
        transfer.clear()
        assertEquals(listOf(mesh, invalid, spare, late), released)
    }
}
