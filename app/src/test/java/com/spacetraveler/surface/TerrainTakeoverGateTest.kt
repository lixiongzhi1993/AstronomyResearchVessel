package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T3 接管门控的**不变式锁**（2026-11-18 "着陆后看到黑色深空"）。
 *
 * 三条断言对应三件事，改任何一条都要重新想清楚接管时序：
 *
 * 1. 一块都没上屏时**绝对不能**接管（这是那次黑窗的直接原因）；
 * 2. 门槛是内环一圈（9 块），不是 1 块（只上一块时窗外其余方向仍是空的）；
 * 3. 计划块数比 9 少时按计划数放宽（否则小天体永远接管不了）。
 */
class TerrainTakeoverGateTest {

    @Test
    fun `零块上屏不允许接管`() {
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 0, wantedChunkCount = 36))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 0, wantedChunkCount = 0))
    }

    @Test
    fun `内环未满不允许接管`() {
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 1, wantedChunkCount = 36))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 8, wantedChunkCount = 36))
    }

    @Test
    fun `内环满一圈允许接管`() {
        assertTrue(TerrainTakeoverGate.canTakeOver(residentChunkCount = 9, wantedChunkCount = 36))
        assertTrue(TerrainTakeoverGate.canTakeOver(residentChunkCount = 20, wantedChunkCount = 36))
    }

    @Test
    fun `计划块数少于内环时按计划数放宽`() {
        assertEquals(4, TerrainTakeoverGate.requiredResidentChunks(4))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 3, wantedChunkCount = 4))
        assertTrue(TerrainTakeoverGate.canTakeOver(residentChunkCount = 4, wantedChunkCount = 4))
    }

    /** 负数（装配失败的异常返回）一律当成"不能接管"，而不是"要求 0 块"。 */
    @Test
    fun `非法计划数不构成接管条件`() {
        assertEquals(0, TerrainTakeoverGate.requiredResidentChunks(-5))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 0, wantedChunkCount = -5))
    }
}
