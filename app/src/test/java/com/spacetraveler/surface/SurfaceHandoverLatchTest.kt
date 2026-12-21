package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1↔T2 接管判定的回归锁（BUG-0069）。
 *
 * ## 这些断言在防什么
 *
 * 接管阈值 = "球面代理还能保角径的上限"，它随**眼到窗的距离**变化：
 * 眼到窗 4.47 m 时 27.7°、3.97 m（往前走 0.5 m）时 31.3°。而回滞只有 2°，
 * 所以旧实现（进入 / 退出都用实时阈值）会在临界角上"走两步就硬切一次"。
 *
 * 锁的形状：**阈值漂移不改变已经做出的决定**，但退出之后必须按新房间尺度重新取样。
 */
class SurfaceHandoverLatchTest {

    /** 实测值（2026-11-03 模拟器：舷窗 1.2×0.8 m、天球壳 10 m × 0.90）。 */
    private val enterNear = 27.7
    private val enterAfterStepForward = 31.3

    @Test
    fun `未到阈值不进带`() {
        val latch = SurfaceHandoverLatch()
        assertFalse(latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 27.0))
        assertNull("没进带就不该锁阈值", latch.latchedEnterDegrees)
    }

    @Test
    fun `越过阈值进带并锁定当时的阈值`() {
        val latch = SurfaceHandoverLatch()
        assertTrue(latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 28.0))
        assertEquals(enterNear, latch.latchedEnterDegrees!!, 1e-9)
    }

    @Test
    fun `走动导致阈值抬升不会把已经进带的画面切回去`() {
        // 站在 28° 上往前走 0.5 m：实时阈值从 27.7° 抬到 31.3°，高于当前角径。
        // 旧实现会在这里判"不在带内" ⇒ 退回球面代理；再退半步又满足 ⇒ 硬切回来。
        val latch = SurfaceHandoverLatch()
        latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 28.0)
        val stillActive =
            latch.update(liveEnterDegrees = enterAfterStepForward, halfAngleDegrees = 28.0)
        assertTrue("锁定阈值后，走动不该踢出 T2（实时阈值 ${enterAfterStepForward}°）", stillActive)
        assertEquals("锁定值不能被实时值覆盖", enterNear, latch.latchedEnterDegrees!!, 1e-9)
    }

    @Test
    fun `张角抖动半度不会在带边界上反复翻转`() {
        val latch = SurfaceHandoverLatch()
        latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = enterNear + 0.3)
        var flips = 0
        var previous = latch.isActive
        // 模拟"站在临界角上"的角径抖动：±0.4° 来回 40 帧，同时眼位在两档之间漂
        repeat(40) { frame ->
            val jitter = if (frame % 2 == 0) 0.4 else -0.4
            val live = if (frame % 7 == 0) enterAfterStepForward else enterNear
            latch.update(liveEnterDegrees = live, halfAngleDegrees = enterNear + jitter)
            if (latch.isActive != previous) flips++
            previous = latch.isActive
        }
        assertEquals("抖动期间不该发生带切换", 0, flips)
    }

    @Test
    fun `退到锁定阈值减回滞以下才退出 并清锁`() {
        val latch = SurfaceHandoverLatch(hysteresisDeg = 2.0)
        latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 30.0)
        assertTrue(latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 26.0))
        assertFalse("低于 27.7° − 2° 必须退出", latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 25.0))
        assertNull("退出后要清锁，下一次按新房间尺度重新取样", latch.latchedEnterDegrees)
    }

    @Test
    fun `退出后按新的实时阈值重新判定 不沿用旧锁`() {
        val latch = SurfaceHandoverLatch(hysteresisDeg = 2.0)
        latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 30.0)
        latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 20.0) // 退出
        // 房间已经变了：实时阈值 31.3°。28° 不够进带。
        assertFalse(
            "退出后必须用实时阈值（28° < 31.3°）",
            latch.update(liveEnterDegrees = enterAfterStepForward, halfAngleDegrees = 28.0),
        )
        assertTrue(
            "越过新的实时阈值才重新进带",
            latch.update(liveEnterDegrees = enterAfterStepForward, halfAngleDegrees = 32.0),
        )
        assertEquals(enterAfterStepForward, latch.latchedEnterDegrees!!, 1e-9)
    }

    @Test
    fun `reset 之后回到未进带状态`() {
        val latch = SurfaceHandoverLatch()
        latch.update(liveEnterDegrees = enterNear, halfAngleDegrees = 40.0)
        latch.reset()
        assertFalse(latch.isActive)
        assertNull(latch.latchedEnterDegrees)
    }
}
