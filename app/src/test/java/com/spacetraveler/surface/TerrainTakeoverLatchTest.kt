package com.spacetraveler.surface

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TerrainTakeoverLatch] 的回归锁：T3 一旦接管，就不再因为换 LOD 的块数抖动退回球面代理。
 *
 * 场景取自两轮实测：
 *
 * - BUG-0160（2026-11-21，模拟器，150 m → 5 m 自动停靠）：接管那一刻 `在画=9`，
 *   随后换块时掉到 `8`，旧写法每掉一次就整层退回 T2；
 * - BUG-0359（2026-12-11，真机）：门槛从 9 抬到"整份计划 90%"之后，接管发生在 33/36，
 *   之后的 LOD 抖动仍然只允许**一次**换画法；等太久由 `allowIncomplete` 兜底放行。
 */
class TerrainTakeoverLatchTest {

    /** 36 块计划下的首次接管门槛：`ceil(36 × 0.9) = 33`。 */
    private val takeoverThreshold = TerrainTakeoverGate.requiredResidentChunks(36)

    @Test
    fun `第一次接管必须等到整份计划九成上屏`() {
        val latch = TerrainTakeoverLatch()
        assertFalse(latch.update(residentChunkCount = 32, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36))
    }

    @Test
    fun `接管之后块数掉到八块不许退回代理`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36)
        assertTrue(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 9, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = 8, wantedChunkCount = 36))
    }

    @Test
    fun `接管之后只剩一块仍然守住`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36)
        assertTrue(latch.update(residentChunkCount = 1, wantedChunkCount = 36))
    }

    @Test
    fun `接管之后一块都不剩才退回代理`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36)
        assertFalse(latch.update(residentChunkCount = 0, wantedChunkCount = 36))
        // 退回之后又要重新凑够门槛，不能一有块就接管
        assertFalse(latch.update(residentChunkCount = takeoverThreshold - 1, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36))
    }

    @Test
    fun `下降全程只接管一次`() {
        val latch = TerrainTakeoverLatch()
        // 先涨到门槛、之后在门槛附近反复抖（换 LOD 的实测形态），再继续涨到满
        val sequence =
            listOf(0, 3, 6, 9, 12, 18, 24, 30, 32, 33, 32, 33, 32, 33, 34, 36)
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
        latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36)
        assertFalse(latch.update(residentChunkCount = 9, wantedChunkCount = 0))
    }

    @Test
    fun `复位之后重新按第一次接管的门槛判`() {
        val latch = TerrainTakeoverLatch()
        latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36)
        latch.reset()
        assertFalse(latch.update(residentChunkCount = takeoverThreshold - 1, wantedChunkCount = 36))
        assertTrue(latch.update(residentChunkCount = takeoverThreshold, wantedChunkCount = 36))
    }

    @Test
    fun `停滞兜底允许提前接管但至少要有一块`() {
        val latch = TerrainTakeoverLatch()
        // 一块都没有：兜底也不许接管（否则就是 2026-11-18 的黑窗）
        assertFalse(
            latch.update(residentChunkCount = 0, wantedChunkCount = 36, allowIncomplete = true),
        )
        assertTrue(
            latch.update(residentChunkCount = 1, wantedChunkCount = 36, allowIncomplete = true),
        )
        // 兜底放行之后仍按"守"的规则走：掉到 0 才退回
        assertTrue(
            latch.update(residentChunkCount = 1, wantedChunkCount = 36, allowIncomplete = true),
        )
        assertFalse(
            latch.update(residentChunkCount = 0, wantedChunkCount = 36, allowIncomplete = true),
        )
    }

    @Test
    fun `守门块数不超过计划块数`() {
        assertTrue(TerrainTakeoverLatch.keepResidentChunks(0) == 0)
        assertTrue(TerrainTakeoverLatch.keepResidentChunks(36) == 1)
    }
}
