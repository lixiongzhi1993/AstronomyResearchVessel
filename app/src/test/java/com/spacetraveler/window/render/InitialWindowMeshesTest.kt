package com.spacetraveler.window.render

import com.spacetraveler.window.model.FrameProfile
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.shape.Point2
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialWindowMeshesTest {
    private val tasks = ArrayDeque<Runnable>()
    private val released = mutableListOf<String>()
    private val created = mutableListOf<String>()
    private val record = PortholeRecord(
        id = 8L,
        state = PortholeState.REAL,
        shapes = emptyList(),
        outline = listOf(Point2(-2f, -1f), Point2(2f, -1f), Point2(2f, 1f), Point2(-2f, 1f)),
        style = PortholeStyle(),
        host = null,
        anchor = Point2(0.125f, -0.625f),
    )

    private fun request(onBand: () -> Unit = {}) = InitialWindowMeshes<String>(
        Executor { tasks.addLast(it) },
        release = { released.add(it) },
        face = { name, triangles ->
            assertTrue(triangles.isNotEmpty())
            created.add(name)
            name
        },
        band = { name, triangles ->
            assertTrue(triangles.isNotEmpty())
            onBand()
            created.add(name)
            name
        },
    )

    @Test fun blockedRendererDoesNotBlockPollingOrScheduleDuplicates() {
        val slot = request()
        repeat(1500) { assertNull(slot.poll(record)) }
        assertTrue(created.isEmpty())
        assertEquals(1, tasks.size)
        tasks.removeFirst().run()
        val transfer = slot.poll(record)!!.getOrThrow()
        assertTrue(transfer.coldStart)
        val outline = regionOutline(record)
        val glass = localWindowFace(outline, record.anchor)
        val band = localWindowBand(windowSolid(outline, record.style), record.anchor)
        assertEquals("PortholeFace_8", transfer.take("PortholeFace_8", glass) { true })
        assertEquals("PortholeBand_8", transfer.take("PortholeBand_8", band) { true })
        assertNull(transfer.take("PortholeBand_8", band) { true })
        transfer.clear()
        slot.clear()
        assertTrue(released.isEmpty())
    }

    @Test fun replacementBeforeStartSkipsOldWorkAndBindsOnlyNewProfile() {
        val slot = request()
        val latest = record.copy(style = record.style.copy(profile = FrameProfile.TRAPEZOID))
        assertNull(slot.poll(record))
        assertNull(slot.poll(latest))
        tasks.removeFirst().run()
        assertTrue(created.isEmpty())
        tasks.removeFirst().run()
        val ready = slot.poll(latest)!!.getOrThrow()
        val current = localWindowBand(windowSolid(regionOutline(latest), latest.style), latest.anchor)
        assertEquals("PortholeBand_8", ready.take("PortholeBand_8", current) { true })
        ready.clear()
        assertEquals(listOf("PortholeFace_8"), released)
    }

    @Test fun changingAnchorAfterBuildDiscardsBothOldResources() {
        val slot = request()
        assertNull(slot.poll(record))
        tasks.removeFirst().run()
        assertNull(slot.poll(record.copy(anchor = Point2(0f, 0f))))
        assertEquals(listOf("PortholeFace_8", "PortholeBand_8"), released)
        slot.clear()
        tasks.removeFirst().run()
        assertEquals(2, created.size)
    }

    @Test fun removingWindowDuringUploadClosesLateResultOnce() {
        lateinit var slot: InitialWindowMeshes<String>
        slot = request { slot.clear() }
        assertNull(slot.poll(record))
        tasks.removeFirst().run()
        slot.clear()
        assertEquals(listOf("PortholeFace_8", "PortholeBand_8"), released)
    }

    @Test fun failedBandUploadReleasesGlassAndReportsFailure() {
        val slot = request { error("renderer unavailable") }
        slot.poll(record)
        tasks.removeFirst().run()
        val result = slot.poll(record)!!
        assertTrue(result.isFailure)
        assertEquals("renderer unavailable", result.exceptionOrNull()?.message)
        assertEquals(listOf("PortholeFace_8"), released)
        assertTrue(tasks.isEmpty())
    }

    @Test fun emptyOutlineNeedsNoUpload() {
        val slot = request()
        val empty = record.copy(outline = emptyList())
        slot.poll(empty)
        tasks.removeFirst().run()
        val ready = slot.poll(empty)!!.getOrThrow()
        assertFalse(ready.contains("PortholeBand_8"))
        assertTrue(created.isEmpty())
        ready.clear()
    }
}
