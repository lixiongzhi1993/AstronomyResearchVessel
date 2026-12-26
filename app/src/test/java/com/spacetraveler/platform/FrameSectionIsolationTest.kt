package com.spacetraveler.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameSectionIsolationTest {
    @Test fun reusePreservesFrameOrderAndDropsInactiveNames() {
        fun current() = mutableListOf<Pair<String, Long>>().apply {
            FrameSectionRecorder.forEachSection { name, nanos -> add(name to nanos) }
        }
        FrameSectionRecorder.reset()
        repeat(300) { FrameSectionRecorder.add("old$it", 1) }
        FrameSectionRecorder.reset()
        FrameSectionRecorder.add("a", 3)
        FrameSectionRecorder.add("b", 0)
        FrameSectionRecorder.add("a", 4)
        assertEquals(listOf("a" to 7L, "b" to 0L), current())
        FrameSectionRecorder.reset()
        FrameSectionRecorder.add("b", 1)
        FrameSectionRecorder.add("a", 2)
        assertEquals(listOf("b" to 1L, "a" to 2L), current())
        FrameSectionRecorder.reset()
        assertEquals(emptyList<Pair<String, Long>>(), current())
    }

    @Test fun backgroundSamplingDoesNotChangeSceneBreakdown() {
        FrameSectionRecorder.reset()
        FrameSectionRecorder.add("frame", 31)
        val worker = Thread {
            FrameSectionRecorder.add("proxy", 73)
            FrameSectionRecorder.reset()
            FrameSectionRecorder.add("other", 99)
        }
        worker.start()
        worker.join()
        val snapshot = mutableMapOf<String, Long>()
        FrameSectionRecorder.forEachSection { key, value -> snapshot[key] = value }
        assertEquals(mapOf("frame" to 31L), snapshot)
        FrameSectionRecorder.reset()
    }
}
