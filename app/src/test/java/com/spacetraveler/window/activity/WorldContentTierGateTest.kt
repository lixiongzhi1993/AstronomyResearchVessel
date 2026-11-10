package com.spacetraveler.window.activity

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [WorldContentTierGate] 的行为锁（ADR-0017 §6.5）。
 *
 * 这些用例钉死的是**方向相反的对称性**：降档慢（要连续 1 s 没有注视窗）、
 * 恢复快（出现注视窗就同帧回去）。两者写反了都不会崩，只会让玩家"看着糊一帧"
 * 或者"整片星空在转头时闪烁"，所以必须有测试。
 */
class WorldContentTierGateTest {

    /** 造一个 1 扇外周窗、0 扇注视窗的常见场景：这就是会降档的那一帧。 */
    private fun peripheralOnly(now: Double) = TierCall(gaze = 0, peripheral = 1, now = now)

    private fun fullOnly(now: Double) = TierCall(gaze = 0, peripheral = 0, now = now)

    private fun gazeWithPeripheral(now: Double) = TierCall(gaze = 1, peripheral = 1, now = now)

    private data class TierCall(val gaze: Int, val peripheral: Int, val now: Double)

    private fun WorldContentTierGate.at(call: TierCall): WorldContentTier =
        update(call.gaze, call.peripheral, call.now)

    @Test
    fun `刚进入外周不动档，要等满停留时间`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(10.0)))
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(10.5)))
        // 差 0.999 s 还不够
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(10.999)))
    }

    @Test
    fun `连续满 1 秒没有注视窗就降到轻量`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        gate.at(peripheralOnly(10.0))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(11.0)))
        // 之后一直保持，不需要再计时
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(11.1)))
    }

    @Test
    fun `出现注视窗立刻回全质量，不等停留`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        gate.at(peripheralOnly(10.0))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(11.0)))
        // 同一帧出现 A 档窗：必须在**这一帧**回到 FULL
        assertEquals(WorldContentTier.FULL, gate.at(gazeWithPeripheral(11.01)))
    }

    @Test
    fun `注视窗消失后要重新数满停留时间`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        gate.at(peripheralOnly(10.0))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(11.0)))
        gate.at(gazeWithPeripheral(11.5))
        // 11.5 起重新计时：第一个"没有注视窗"的观测帧（11.9）把计时起点定在 11.9，
        // 所以 11.9 + 1.0 = 12.9 才够满 —— 起点取的是观测帧，最多晚一帧，方向是保守的
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(11.9)))
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(12.5)))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(12.9)))
    }

    @Test
    fun `全部休眠时不降档，避免醒来时来回切可见性`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        // 3 s 一直是"没有 A 档窗、也没有外周窗"（全休眠）
        assertEquals(WorldContentTier.FULL, gate.at(fullOnly(10.0)))
        assertEquals(WorldContentTier.FULL, gate.at(fullOnly(13.0)))
    }

    @Test
    fun `全休眠打断计时，之后要重新数`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        gate.at(peripheralOnly(10.0))
        // 0.6 s 时进入全休眠：计时被清掉
        gate.at(fullOnly(10.6))
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(11.0)))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(12.0)))
    }

    @Test
    fun `时钟回退不会把负停留当成已经够久`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        gate.at(peripheralOnly(10.0))
        // 时钟倒退到 5 s：重新计时，不能因为 now - since 是负数就立刻降档
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(5.0)))
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(5.5)))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(6.0)))
    }

    @Test
    fun `时钟无效时保持全质量`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(Double.NaN)))
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(Double.POSITIVE_INFINITY)))
    }

    @Test
    fun `reset 之后要重新数满停留时间`() {
        val gate = WorldContentTierGate(holdSeconds = 1.0f)
        gate.at(peripheralOnly(10.0))
        gate.reset()
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(10.5)))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(11.5)))
    }

    @Test
    fun `非正的停留时间退回默认值`() {
        val gate = WorldContentTierGate(holdSeconds = 0f)
        gate.at(peripheralOnly(10.0))
        // 默认是 1 s：0.5 s 后还不该降
        assertEquals(WorldContentTier.FULL, gate.at(peripheralOnly(10.5)))
        assertEquals(WorldContentTier.LIGHT, gate.at(peripheralOnly(11.0)))
    }
}
