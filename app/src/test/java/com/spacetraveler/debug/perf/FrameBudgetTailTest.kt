package com.spacetraveler.debug.perf

import org.junit.Assert.assertTrue
import org.junit.Test

class FrameBudgetTailTest {
    @Test fun slowestIntervalsAreAveragedBeforeInverting() {
        with(FrameBudgetMeter) {
            reset()
            try {
                record(0, 1)
                repeat(999) { record(10_000_000, 1) }
                assertTrue(tailReport().contains("0.1%Low=N/A"))
                record(110_000_000, 1)
                assertTrue(tailReport().contains("样本=1000 1%Low=50.0 0.1%Low=9.1 超50ms=1 超100ms=1"))
                repeat(4096) { record(10_000_000, 1) }
                assertTrue(tailReport().contains("样本=4096 1%Low=100.0 0.1%Low=100.0"))
            } finally {
                reset()
            }
            assertTrue(tailReport().contains("样本=0 1%Low=N/A"))
        }
    }
}
