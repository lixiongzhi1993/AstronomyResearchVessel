package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [StarMapBuildPacer] 的锁。
 *
 * 覆盖的是 BUG-0049 第 17 次复现的那条因果链：**"一帧建一个"不等于"不会连续建"**。
 * 这些用例在不动模拟器的前提下就能拦住"把闸门改回按帧计数"或"把间隔调到 0"。
 */
class StarMapBuildPacerTest {

    @Test
    fun `第一次创建总是放行`() {
        assertTrue(StarMapBuildPacer.canStart(lastStartNanos = 0L, nowNanos = 1234L))
    }

    @Test
    fun `间隔未到时拒绝创建（连续两帧不许连建）`() {
        val first = 1_000_000_000L
        // 下一帧只过了 83 ms（模拟器 12 fps）——正是当年连建的那一串
        assertFalse(
            StarMapBuildPacer.canStart(first, first + 83_000_000L),
        )
    }

    @Test
    fun `间隔到了就放行`() {
        val first = 1_000_000_000L
        assertTrue(
            StarMapBuildPacer.canStart(first, first + StarMapBuildPacer.CREATE_INTERVAL_NANOS),
        )
    }

    @Test
    fun `时钟回拨不放行（宁晚不连建）`() {
        val first = 5_000_000_000L
        assertFalse(StarMapBuildPacer.canStart(first, first - 1_000_000L))
    }

    @Test
    fun `间隔可覆盖成更短的值（单测与现场试跑用）`() {
        val first = 1_000_000_000L
        assertTrue(StarMapBuildPacer.canStart(first, first + 10L, intervalNanos = 10L))
        assertFalse(StarMapBuildPacer.canStart(first, first + 9L, intervalNanos = 10L))
    }

    @Test
    fun `构件还在排队时不上传光点或雾`() {
        assertEquals(
            StarMapMeshUpload.NONE,
            nextStarMapMeshUpload(
                pieceQueueBusy = true,
                dotsPending = true,
                fogPending = true,
                lastStartNanos = 0L,
                nowNanos = 1L,
            ),
        )
    }

    @Test
    fun `同一档只上传一张且先光点后雾`() {
        val start = 1_000_000_000L
        val ready = start + StarMapBuildPacer.CREATE_INTERVAL_NANOS
        assertEquals(
            StarMapMeshUpload.DOTS,
            nextStarMapMeshUpload(false, dotsPending = true, fogPending = true, start, ready),
        )
        assertEquals(
            StarMapMeshUpload.FOG,
            nextStarMapMeshUpload(false, dotsPending = false, fogPending = true, start, ready),
        )
        assertEquals(
            StarMapMeshUpload.NONE,
            nextStarMapMeshUpload(false, dotsPending = true, fogPending = true, start, start + 83_000_000L),
        )
    }
}
