package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierController

/**
 * 档位控制模式（1 类锁死 / 2 类可覆盖 / 自动）的回归锁（2026-11-18 负责人需求原话：
 * "1 类锁死速度档位仅由控制指令改变；2 类速度档位由控制指令改变但是系统状态控制允许覆盖指令控制"）。
 *
 * 这里验**接线**：同样的杆位下，三种模式的结果必须不同。规则本身在 `TierController`，
 * 但"锁死时是否真的没人再改档"只能在这一层证明 —— 漏接一个改档点，规则单测全过。
 */
class TierControlModeTest {

    /** 模拟 60 fps 的一帧。 */
    private val frame = 1f / 60f

    /** 推满杆并推进 [seconds] 秒。 */
    private fun FlightSession.pushFullLever(seconds: Float) {
        setThrottleLever(1f)
        val frames = (seconds / frame).toInt()
        repeat(frames) { advanceBy(frame) }
    }

    @Test
    fun `锁死亚光速后推满杆十秒也不升档`() {
        val session = FlightSession()
        session.setTierControl(ThrottleTier.SUBLIGHT, TierControlMode.LOCKED)
        session.pushFullLever(10f)
        assertEquals("锁死档不能被杆位自动升档推翻", ThrottleTier.SUBLIGHT, session.tier())
        assertEquals(TierControlMode.LOCKED, session.tierControlMode)
    }

    @Test
    fun `自动模式下同样的操作会升到超巡`() {
        // 对照组：不设模式时必须升档，否则上一条用例可能因为别的原因恒成立（假绿灯）
        val session = FlightSession()
        session.pushFullLever(10f)
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `两个类都能由指令设定档位`() {
        val locked = FlightSession().apply {
            setTierControl(ThrottleTier.SUPERCRUISE, TierControlMode.LOCKED)
        }
        assertEquals(ThrottleTier.SUPERCRUISE, locked.tier())
        val held = FlightSession().apply {
            setTierControl(ThrottleTier.SUPERCRUISE, TierControlMode.HOLD)
        }
        assertEquals(ThrottleTier.SUPERCRUISE, held.tier())
    }

    @Test
    fun `锁死在超巡时拉到底也不降档`() {
        val session = FlightSession()
        session.setTierControl(ThrottleTier.SUPERCRUISE, TierControlMode.LOCKED)
        session.setThrottleLever(0.01f)
        repeat(180) { session.advanceBy(frame) }
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `二类同样推杆仍会自己降档`() {
        // 2 类的定义就是"系统可覆盖指令"：杆位进降档区，1.2 s 内必须降回亚光速
        val session = FlightSession()
        session.setTierControl(ThrottleTier.SUPERCRUISE, TierControlMode.HOLD)
        session.setThrottleLever(0.01f)
        repeat(120) { session.advanceBy(frame) }
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())
    }

    @Test
    fun `解除锁死之后杆位重新生效`() {
        val session = FlightSession()
        session.setTierControl(ThrottleTier.SUBLIGHT, TierControlMode.LOCKED)
        session.pushFullLever(3f)
        assertEquals(ThrottleTier.SUBLIGHT, session.tier())

        session.clearTierControl()
        assertEquals(TierControlMode.AUTO, session.tierControlMode)
        // 模式解除不动档位；继续推满杆（此时速度已爬满）应恢复升档
        session.pushFullLever(10f)
        assertEquals(ThrottleTier.SUPERCRUISE, session.tier())
    }

    @Test
    fun `只改模式不改档位`() {
        val session = FlightSession()
        session.setTierControl(ThrottleTier.SUPERCRUISE, TierControlMode.HOLD)
        session.setTierControl(null, TierControlMode.LOCKED)
        assertEquals("tier 传 null 时档位保持", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals(TierControlMode.LOCKED, session.tierControlMode)
    }
}
