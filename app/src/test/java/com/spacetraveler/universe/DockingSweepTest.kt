package com.spacetraveler.universe

import com.spacetraveler.universe.DockingSweep
import com.spacetraveler.universe.SystemSkyLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「刹车滑行」时间线回归锁：白光散去那一帧 50° 全角（25° 半角）→ 4 s 后 60° 全角（30° 半角）。
 *
 * 负责人 2026-11-16 澄清过：这 10° 全角是**滑行余量**，不是"到站时天体只占 10°"。
 * 所以终值必须就是停稳角径，起始值必须比它小 5° 半角。
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | `t = 0` → 25°、`t = 4` → 30° | 端点写错（例如把滑行幅度当半角用，得到 20° / 30°） |
 * | 全程单调不减 | 曲线写成弹性 / 回弹，观感变成"结构先缩一下" |
 * | 负数 / NaN 按 0，超时按终值 | NaN 一路灌进模型距离，模型消失 |
 * | 起始半角 = 终值 − 5° | 有人改了停稳角却没改滑行幅度 |
 */
class DockingSweepTest {

    /** 端点：白光散去 25°、4 s 后 30°。 */
    @Test
    fun `端点就是全角 50 度到 60 度`() {
        assertEquals(25f, DockingSweep.halfAngleDegAt(0f), 1e-4f)
        assertEquals(30f, DockingSweep.halfAngleDegAt(4f), 1e-4f)
        assertEquals(
            SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
            DockingSweep.finalHalfAngleDeg,
            1e-6f,
        )
        assertEquals(
            DockingSweep.finalHalfAngleDeg - SystemSkyLayout.BRAKING_SWEEP_FULL_ANGLE_DEG / 2f,
            DockingSweep.startHalfAngleDeg,
            1e-6f,
        )
    }

    /** 单调不减，且落在 `[起始, 终值]` 内。 */
    @Test
    fun `全程单调不减且不越界`() {
        var previous = DockingSweep.startHalfAngleDeg
        for (frame in 0..80) {
            val angle = DockingSweep.halfAngleDegAt(frame * 0.05f)
            assertTrue("第 $frame 帧比上一帧小：$angle < $previous", angle >= previous - 1e-5f)
            assertTrue(angle >= DockingSweep.startHalfAngleDeg - 1e-5f)
            assertTrue(angle <= DockingSweep.finalHalfAngleDeg + 1e-5f)
            previous = angle
        }
    }

    /** 边界：负数 / NaN 按 0，超时按终值。 */
    @Test
    fun `负数与 NaN 不炸超时按终值`() {
        assertEquals(DockingSweep.startHalfAngleDeg, DockingSweep.halfAngleDegAt(-3f), 1e-6f)
        assertEquals(DockingSweep.startHalfAngleDeg, DockingSweep.halfAngleDegAt(Float.NaN), 1e-6f)
        assertEquals(DockingSweep.finalHalfAngleDeg, DockingSweep.halfAngleDegAt(99f), 1e-6f)
    }

    /** 结束判据：4 s 之前不算结束。 */
    @Test
    fun `四秒才结束`() {
        assertFalse(DockingSweep.isFinished(3.9f))
        assertTrue(DockingSweep.isFinished(4f))
        assertTrue(DockingSweep.isFinished(10f))
    }
}
