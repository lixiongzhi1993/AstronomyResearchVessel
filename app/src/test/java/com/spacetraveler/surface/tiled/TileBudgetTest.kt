package com.spacetraveler.surface.tiled

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TileBudget] 的纯函数锁：令牌桶、每帧额度、退还。
 *
 * 这些数不是"风格参数"：桶被灌满会让一帧排出一屏块（卡顿），
 * 额度不限会让 `replaceWithMeshModel` 在一帧里做十几次（掉帧）。
 * 判据在 `design/tiled-terrain-path.md` §7.5.3。
 */
class TileBudgetTest {

    @Test
    fun `初始令牌满桶_可一次排满预热`() {
        val budget = TileBudget(newTilesPerSecond = 12.0, burstSeconds = 2.0)
        assertEquals(24.0, budget.newTileTokens, 1e-9)
        assertEquals(24.0, budget.burstCapacity, 1e-9)
    }

    @Test
    fun `令牌按秒累积_并夹在桶容量`() {
        val budget = TileBudget(newTilesPerSecond = 12.0, burstSeconds = 2.0)
        repeat(24) { assertTrue(budget.admitNewTile()) }
        assertEquals(0.0, budget.newTileTokens, 1e-9)
        assertFalse("没令牌就不能再进新块", budget.canAdmitNewTile())

        budget.beginTick(0.5)
        assertEquals(6.0, budget.newTileTokens, 1e-9)
        budget.beginTick(10.0)
        assertEquals("一次卡顿 10 s 也不该灌超过 2 s 的量", 24.0, budget.newTileTokens, 1e-9)
    }

    @Test
    fun `坏 delta 按0处理_不灌满预算`() {
        val budget = TileBudget()
        budget.beginTick(Double.NaN)
        assertEquals(budget.burstCapacity, budget.newTileTokens, 1e-9)
        repeat(3) { budget.admitNewTile() }
        val before = budget.newTileTokens
        budget.beginTick(Double.NEGATIVE_INFINITY)
        assertEquals(before, budget.newTileTokens, 1e-9)
    }

    @Test
    fun `每帧额度各自独立_帧开始清零`() {
        val budget =
            TileBudget(maxBuildsPerTick = 2, maxUploadsPerTick = 1, maxEvictionsPerTick = 1)
        budget.beginTick(0.016)
        assertTrue(budget.requestBuild())
        assertTrue(budget.requestBuild())
        assertFalse("生成额度 2 用完", budget.requestBuild())
        assertTrue(budget.requestUpload())
        assertFalse("上传额度 1 用完", budget.requestUpload())
        assertTrue(budget.requestEviction())
        assertFalse(budget.requestEviction())
        assertEquals(1, budget.uploadsThisTick)

        budget.beginTick(0.016)
        assertEquals(0, budget.buildsThisTick)
        assertTrue(budget.requestBuild())
    }

    @Test
    fun `退还令牌不会超过桶容量`() {
        val budget = TileBudget(newTilesPerSecond = 12.0, burstSeconds = 2.0)
        repeat(5) { budget.refundNewTile() }
        assertEquals(24.0, budget.newTileTokens, 1e-9)
    }

    @Test
    fun `复位回到初始态`() {
        val budget = TileBudget()
        budget.beginTick(1.0)
        repeat(5) { budget.admitNewTile() }
        budget.requestBuild()
        budget.reset()
        assertEquals(budget.burstCapacity, budget.newTileTokens, 1e-9)
        assertEquals(0, budget.buildsThisTick)
    }

    @Test
    fun `默认槽位是64_与 P3 门控前一致`() {
        assertEquals(64, TileBudget().slotCapacity)
        assertEquals(64, TileBudget.SLOT_CAPACITY_TARGET)
        assertEquals(96, TileBudget.SLOT_CAPACITY_P3_TARGET)
    }
}
