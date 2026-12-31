package com.spacetraveler.porthole

import org.junit.Assert.*
import org.junit.Test

class LensBuffersTest {
    private val source = Any()
    private val first = Any()
    private val second = Any()
    private val released = mutableListOf<Any>()
    private val buffers = LensBuffers(source) { released.add(it) }

    @Test fun originalAndDisplayedLayerAreNeverLentToWorker() {
        assertSame(source, buffers.visible)
        assertNull(buffers.takeSpare())
        buffers.committed(first)
        assertNull(buffers.takeSpare())
        buffers.committed(second)
        repeat(50) {
            val visible = buffers.visible
            val back = buffers.takeSpare()!!
            assertNotSame(source, back)
            assertNotSame(visible, back)
            assertNull(buffers.takeSpare())
            buffers.committed(back)
        }
        assertTrue(released.isEmpty())
        buffers.dispose()
        buffers.dispose()
        assertEquals(listOf(second, first), released)
    }

    @Test fun restoringWhileWorkerOwnsABufferOnlyTouchesTheDisplayedMesh() {
        buffers.committed(first)
        buffers.committed(second)
        assertSame(first, buffers.takeSpare())
        buffers.restore { old, new ->
            assertSame(second, old)
            assertSame(source, new)
        }
        assertSame(source, buffers.visible)
        buffers.restore { _, _ -> fail() }
        buffers.dispose()
        assertEquals(listOf(second), released)
    }

    @Test fun failedRestoreDoesNotTransferAnyResourceToTheWorker() {
        buffers.committed(first)
        buffers.committed(second)
        assertTrue(runCatching { buffers.restore { _, _ -> error("scene gone") } }.isFailure)
        assertSame(second, buffers.visible)
        assertTrue(released.isEmpty())
        buffers.restore { _, _ -> }
        assertEquals(listOf(first), released)
        assertSame(second, buffers.takeSpare())
    }
}
