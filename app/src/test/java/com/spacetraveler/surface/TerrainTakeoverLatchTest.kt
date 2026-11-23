package com.spacetraveler.surface

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TerrainTakeoverLatch] 的回归锁：T3 一旦接管，就不再因为换 LOD 的块数抖动退回 T2。
 *
 * 场景全部取自 BUG-0160 的实测日志（2026-11-21，模拟器，一次 150 m → 5 m 自动停靠）：
 * 接管那一刻 `在画=9`，随后换块时掉到 `8`，旧写法每掉一次就整层退回 T2。
 */
class TerrainTakeoverLatchTest {

    @Test
    fun `第一次接管必须凑够内环九块`() {
        val latch = TerrainTakeoverLatch()
        assertFalse(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 9, wantedChunkCount = 36))
    }

    @Test
    fun `接管之后块数掉到八块不许退回 T2`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = 9, wantedChunkCount = 36)
        assertTrue(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 9, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
    }

    @Test
    fun `接管之后只剩一块仍然守住`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = 9, wantedChunkCount = 36)
        assertTrue(latch.update(residentChunkCount = 1, wantedChunkCount = 36))
    }

    @Test
    fun `接管之后一块都不剩才退回 T2`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = 9, wantedChunkCount = 36)
        assertFalse(latch.update(residentChunkCount = 0, wantedChunkCount = 36))
        // 退回之后又要重新凑够内环，不能一有块就接管
        assertFalse(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 9, wantedChunkCount = 36))
    }

    @Test
    fun `下降全程只接管一次`() {
        val latch = TerrainTakeoverLatch()
        // 实测序列：0→9 之后在 8/9 之间反复抖 4 次，再涨到 30+
        val sequence =
            listOf(0, 3, 6, 9, 8, 9, 8, 9, 8, 9, 10, 12, 18, 24, 30, 36)
        var takeovers = 0
        var previous = false
        sequence.forEach { resident ->
            val owns = latch.update(residentChunkCount = resident, wantedChunkCount = 36)
            if (owns && !previous) takeovers++
            previous = owns
        }
        assertTrue("整段下降只允许换一次画法，实际 $takeovers 次", takeovers == 1)
    }

    @Test
    fun `计划块数不足九块时按计划数放宽`() {
        val latch = TerrainTakeoverLatch()
        assertFalse(latch.update(residentChunkCount = 3, wantedChunkCount = 4))
        assertTrue(latch.update(residentChunkCount = 4, wantedChunkCount = 4))
    }

    @Test
    fun `计划为零时一律不接管`() {
        val latch = TerrainTakeoverLatch()
        assertFalse(latch.update(residentChunkCount = 36, wantedChunkCount = 0))
        latch.update(residentChunkCount = 9, wantedChunkCount = 36)
        assertFalse(latch.update(residentChunkCount = 9, wantedChunkCount = 0))
    }

    @Test
    fun `复位之后重新按第一次接管的门槛判`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = 9, wantedChunkCount = 36)
        latch.reset()
        assertFalse(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 9, wantedChunkCount = 36))
    }

    @Test
    fun `守门块数不超过计划块数`() {
        assertTrue(TerrainTakeoverLatch.keepResidentChunks(0) == 0)
        assertTrue(TerrainTakeoverLatch.keepResidentChunks(36) == 1)
    }
}
