package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T3 接管门控的**不变式锁**（2026-11-18 "着陆后看到黑色深空" + 2026-12-11 BUG-0359）。
 *
 * 四条断言对应四件事，改任何一条都要重新想清楚接管时序：
 *
 * 1. 一块都没上屏时**绝对不能**接管（那次黑窗的直接原因）；
 * 2. 门槛是**整份计划 ≥ 90%**，且不少于内环 9 块 —— 9/36 就接管会让球面代理淡出后
 *    露出大半没有几何的球冠（"天体整颗消失、地形随后一块块冒出来"）；
 * 3. 计划块数比 9 少时按计划数放宽（否则小天体永远接管不了）；
 * 4. 负数（装配失败的异常返回）一律当成"不能接管"，而不是"要求 0 块"。
 */
class TerrainTakeoverGateTest {

    @Test
    fun `零块上屏不允许接管`() {
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 0, wantedChunkCount = 36))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 0, wantedChunkCount = 0))
    }

    @Test
    fun `整份计划未到九成不允许接管`() {
        // 36 块计划 → 门槛 33（4 舍 5 入不适用于覆盖判据，一律向上取整）
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 1, wantedChunkCount = 36))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 9, wantedChunkCount = 36))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 32, wantedChunkCount = 36))
    }

    @Test
    fun `整份计划九成上屏才允许接管`() {
        assertTrue(TerrainTakeoverGate.canTakeOver(residentChunkCount = 33, wantedChunkCount = 36))
        assertTrue(TerrainTakeoverGate.canTakeOver(residentChunkCount = 36, wantedChunkCount = 36))
    }

    @Test
    fun `计划块数少于九块时按计划数放宽`() {
        assertEquals(4, TerrainTakeoverGate.requiredResidentChunks(4))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 3, wantedChunkCount = 4))
        assertTrue(TerrainTakeoverGate.canTakeOver(residentChunkCount = 4, wantedChunkCount = 4))
    }

    @Test
    fun `门槛不低于内环九块`() {
        // 10 块计划：90% 算出来是 9，与内环相同；门槛不许低于内环
        assertEquals(9, TerrainTakeoverGate.requiredResidentChunks(10))
        assertEquals(9, TerrainTakeoverGate.requiredResidentChunks(9))
        assertEquals(1, TerrainTakeoverGate.requiredResidentChunks(1))
    }

    /** 负数（装配失败的异常返回）一律当成"不能接管"，而不是"要求 0 块"。 */
    @Test
    fun `非法计划数不构成接管条件`() {
        assertEquals(0, TerrainTakeoverGate.requiredResidentChunks(-5))
        assertFalse(TerrainTakeoverGate.canTakeOver(residentChunkCount = 0, wantedChunkCount = -5))
    }
}
