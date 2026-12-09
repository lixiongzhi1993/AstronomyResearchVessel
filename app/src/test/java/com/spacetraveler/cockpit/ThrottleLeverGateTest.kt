package com.spacetraveler.cockpit

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 推杆机械卡位闸的回归锁（用户 2026-12-09 需求第 2 条）。
 *
 * 五条判据：
 *
 * 1. **推进越界档卡 1.0 s**，期间杆停在越界档下沿、震动强度为满；
 * 2. **退出越界档卡 0.5 s**，期间杆仍算越界档（速度不回落）；
 * 3. **进退档档位卡 1.0 s**，停留期间持续震动；
 * 4. **降档到低速档后自动上拉回速度 0**，且退档档位变成不可用（一直顶住 + 震动）；
 * 5. **卡位计时以 dt 累计**，不用墙钟：同一段输入序列可以逐帧重放。
 */
class ThrottleLeverGateTest {

    /** 60 fps 的帧间隔：与产品帧循环同量级，卡位时长按 60 帧计数好核对。 */
    private val dt = 1f / 60f

    /** 推进若干帧，返回最后一份输出（每帧都用同一个指令杆位）。 */
    private fun hold(
        gate: ThrottleLeverGate,
        desired: Float?,
        tier: ThrottleTier,
        seconds: Float,
    ): ThrottleLeverGate.Output {
        var out = gate.step(desired, tier, dt)
        repeat((seconds / dt).toInt() - 1) { out = gate.step(desired, tier, dt) }
        return out
    }

    @Test
    fun `推进越界档要先卡满一秒且全程震动`() {
        val gate = ThrottleLeverGate()
        // 从零速点直接推到底：前 0.95 s 杆被挡在越界档下沿，震动为满
        val mid = hold(gate, 1f, ThrottleTier.SUBLIGHT, 0.5f)
        assertEquals(ThrottleLeverGate.Phase.OVERDRIVE_ENTER, mid.phase)
        assertEquals("卡位期间杆停在越界档下沿", ThrottleLever.TRAVEL_ZONE_END, mid.position, 1e-4f)
        assertEquals("卡位期间必须震", 1f, mid.shake, 1e-6f)

        // 再推 0.6 s（累计 1.1 s > 1.0 s）：放行到手指的位置
        val after = hold(gate, 1f, ThrottleTier.SUBLIGHT, 0.6f)
        assertEquals(ThrottleLeverGate.Phase.FREE, after.phase)
        assertEquals("卡满之后跟到指令位", 1f, after.position, 1e-4f)
        assertEquals("放行之后不再震", 0f, after.shake, 1e-6f)
    }

    @Test
    fun `从越界档拉回要先卡半秒且期间仍算越界档`() {
        val gate = ThrottleLeverGate()
        gate.snapTo(1f)
        // 拉回零速点：0.4 s 时仍卡住，位置停在"刚好还算越界档"
        val mid = hold(gate, ThrottleLever.ZERO_SPEED_POSITION, ThrottleTier.SUBLIGHT, 0.4f)
        assertEquals(ThrottleLeverGate.Phase.OVERDRIVE_EXIT, mid.phase)
        assertTrue("卡住期间仍必须算越界档", ThrottleLever.isOverdrive(mid.position))
        assertEquals(1f, mid.shake, 1e-6f)

        // 再拉 0.2 s（累计 0.6 s > 0.5 s）：跟到零速点
        val after = hold(gate, ThrottleLever.ZERO_SPEED_POSITION, ThrottleTier.SUBLIGHT, 0.2f)
        assertEquals(ThrottleLeverGate.Phase.FREE, after.phase)
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, after.position, 1e-4f)
    }

    @Test
    fun `拉进退档档位要先卡一秒且停留期间一直震`() {
        val gate = ThrottleLeverGate()
        val entering = hold(gate, 0f, ThrottleTier.SUPERCRUISE, 0.5f)
        assertEquals(ThrottleLeverGate.Phase.DOWNSHIFT_ENTER, entering.phase)
        assertEquals("卡位期间杆停在退档档位边界", ThrottleLever.DOWNSHIFT_ZONE_END, entering.position, 1e-4f)
        assertEquals(1f, entering.shake, 1e-6f)

        // 卡满之后进入"退档档位保持"：杆跟手、持续震动（降档流程由飞控推进）
        val held = hold(gate, 0f, ThrottleTier.SUPERCRUISE, 3f)
        assertEquals(ThrottleLeverGate.Phase.DOWNSHIFT_HELD, held.phase)
        assertEquals(0f, held.position, 1e-4f)
        assertEquals("保持在退档档位期间必须一直震", 1f, held.shake, 1e-6f)
    }

    @Test
    fun `降档到低速档后杆自动上拉回速度0`() {
        val gate = ThrottleLeverGate()
        // 先在超巡里拉进退档档位
        hold(gate, 0f, ThrottleTier.SUPERCRUISE, 1.2f)
        assertEquals(ThrottleLeverGate.Phase.DOWNSHIFT_HELD, gate.phase)

        // 飞控降档成功：这一帧档位变成低速。手还压着（desired = 0），但杆必须自己上拉
        val rising = gate.step(0f, ThrottleTier.SUBLIGHT, dt)
        assertEquals(ThrottleLeverGate.Phase.RETURN_TO_ZERO, rising.phase)
        assertTrue("自动上拉期间不许震", rising.shake == 0f)

        // 手一直压着（desired = 0）：杆仍然自己上拉，且上拉期间不震
        var previous = rising.position
        var peak = rising.position
        var frames = 0
        while (gate.phase == ThrottleLeverGate.Phase.RETURN_TO_ZERO && frames < 60) {
            val frame = gate.step(0f, ThrottleTier.SUBLIGHT, dt)
            assertTrue("自动上拉必须单调上升，实际 ${frame.position} < $previous", frame.position >= previous)
            assertEquals("自动上拉期间不许震", 0f, frame.shake, 1e-6f)
            previous = frame.position
            peak = maxOf(peak, frame.position)
            frames++
        }
        assertEquals("必须上拉到速度 0", ThrottleLever.ZERO_SPEED_POSITION, peak, 1e-4f)

        // 上拉到零速点之后手还压着：退档档位已不可用，杆被挡在边界上并一直震
        val blocked = hold(gate, 0f, ThrottleTier.SUBLIGHT, 1f)
        assertEquals(ThrottleLeverGate.Phase.DOWNSHIFT_BLOCKED, blocked.phase)
        assertEquals(ThrottleLever.DOWNSHIFT_ZONE_END, blocked.position, 1e-4f)
        assertEquals("不可用状态下必须一直震", 1f, blocked.shake, 1e-6f)
    }

    @Test
    fun `低速档下拉到边界是滑过去而不是瞬移`() {
        val gate = ThrottleLeverGate()
        gate.snapTo(ThrottleLever.ZERO_SPEED_POSITION)
        // 一帧之后位置只移动"滑行速度 × dt"，不是直接落到 0.03
        val first = gate.step(0f, ThrottleTier.SUBLIGHT, dt)
        val moved = ThrottleLever.ZERO_SPEED_POSITION - first.position
        val expected = ThrottleLeverGate.BLOCKED_SLIDE_PER_SECOND * dt
        assertEquals("单帧位移应是滑行速度 × dt", expected, moved, 1e-5f)
        assertTrue("还没滑到边界", first.position > ThrottleLever.DOWNSHIFT_ZONE_END)
    }

    @Test
    fun `没有指令时杆停住且清掉未攒满的卡位`() {
        val gate = ThrottleLeverGate()
        val entering = hold(gate, 1f, ThrottleTier.SUBLIGHT, 0.3f)
        assertEquals(ThrottleLeverGate.Phase.OVERDRIVE_ENTER, entering.phase)

        // 松手：卡位计时清零，杆停在原处
        val released = gate.step(null, ThrottleTier.SUBLIGHT, dt)
        assertEquals(ThrottleLeverGate.Phase.FREE, released.phase)
        assertEquals(0f, released.shake, 1e-6f)
        assertEquals(ThrottleLever.TRAVEL_ZONE_END, released.position, 1e-4f)

        // 重新推：必须重新计时满 1 s，不能接着上次的进度
        val again = hold(gate, 1f, ThrottleTier.SUBLIGHT, 0.5f)
        assertEquals(ThrottleLeverGate.Phase.OVERDRIVE_ENTER, again.phase)
    }

    @Test
    fun `暂停帧不会推进卡位计时`() {
        val gate = ThrottleLeverGate()
        val before = gate.step(1f, ThrottleTier.SUBLIGHT, dt)
        val paused = gate.step(1f, ThrottleTier.SUBLIGHT, 0f)
        assertEquals("dt = 0 原样返回", before.position, paused.position, 1e-6f)
        assertEquals(before.phase, paused.phase)
        assertFalse("暂停帧不算卡住", paused.phase == ThrottleLeverGate.Phase.FREE)
    }

    @Test
    fun `快照不经过卡位`() {
        val gate = ThrottleLeverGate()
        gate.snapTo(1f)
        assertEquals(1f, gate.position, 1e-6f)
        assertEquals(ThrottleLeverGate.Phase.FREE, gate.phase)
        // 复位回零速点
        gate.reset()
        assertEquals(ThrottleLever.ZERO_SPEED_POSITION, gate.position, 1e-6f)
    }
}
