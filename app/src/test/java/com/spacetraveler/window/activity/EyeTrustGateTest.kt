package com.spacetraveler.window.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住眼位可信闸门的**不对称防抖**（ADR-0017 §9 #9）。
 *
 * 为什么值得单独锁：两个方向的延迟必须相反 —— 下降沿立即（否则用兜底头姿真的关 Portal）、
 * 上升沿要数满（否则单帧毛刺会让分级反复停用/恢复，每次恢复都强制重烘 6 份星尘）。
 * 这两条写反了都不会崩，只会让"偶发闪一下"永远查不出来。
 *
 * ## 为什么断言不写 `t0 + hysteresis` 这个等号
 *
 * `double` 减法有 1 ulp 级误差：`(0.32 + 0.4) - 0.32 = 0.39999999999999997 < 0.4`，
 * 如实写等号会让测试随机方向地失败，而真实行为（多等 1 ulp，约 1e-16 s）完全无害。
 * 所以"数满之后"一律加一个远大于浮点误差、又远小于帧间隔的余量（1 ms）。
 */
class EyeTrustGateTest {

    /** 防抖时长用生产默认值：验收时刻按真实参数走。 */
    private val hysteresis = DEFAULT_EYE_TRUST_HYSTERESIS_SECONDS

    /** 断言"数满之后"用的余量（秒）：比 `double` 误差大 13 个数量级，比一帧小一个数量级。 */
    private val justPast = hysteresis + 0.001

    @Test
    fun `首帧可信也要数满防抖才开始判档`() {
        val gate = EyeTrustGate(hysteresis)
        // 初值保守：启动那一两帧常是零值占位头姿，不能拿它落下 C 档
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 10.0))
        assertEquals(EyeTrustPhase.RECOVERING, gate.phase)
        // 差一点点还不够
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 10.0 + hysteresis - 0.01))
        // 数满才启用
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = 10.0 + justPast))
        assertEquals(EyeTrustPhase.TRUSTED, gate.phase)
    }

    @Test
    fun `不可信立即生效不防抖`() {
        val gate = EyeTrustGate(hysteresis)
        // 先进入已确认可信态
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.0))
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = justPast))

        // 下降沿：同一帧就停用（晚一帧就会用兜底头姿判档）
        assertFalse(gate.update(eyeTrusted = false, nowSeconds = justPast + 0.001))
        assertEquals(EyeTrustPhase.DISTRUSTED, gate.phase)
        assertEquals(0.0, gate.recoveryElapsedSeconds, 1e-9)
    }

    @Test
    fun `恢复途中的单帧毛刺要重新数满`() {
        val gate = EyeTrustGate(hysteresis)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.0))
        // 已经数了 0.3 s，差一步就恢复
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.3))

        // 单帧不可信：计时归零
        assertFalse(gate.update(eyeTrusted = false, nowSeconds = 0.31))
        assertEquals(EyeTrustPhase.DISTRUSTED, gate.phase)
        assertEquals(0.0, gate.recoveryElapsedSeconds, 1e-9)

        // 重新可信：从这一刻重新数，不能接着用之前的 0.3 s
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.32))
        assertEquals(EyeTrustPhase.RECOVERING, gate.phase)
        assertEquals(0.0, gate.recoveryElapsedSeconds, 1e-9)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.32 + hysteresis - 0.01))
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = 0.32 + hysteresis + 0.001))
    }

    @Test
    fun `已在可信态时不会因为重新计时而短暂停用`() {
        val gate = EyeTrustGate(hysteresis)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.0))
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = justPast))
        // 稳态每帧都可信：必须一直保持启用，不能每帧回 RECOVERING
        var now = justPast
        repeat(100) {
            now += 0.011
            assertTrue("第 $it 帧不应掉回停用", gate.update(eyeTrusted = true, nowSeconds = now))
        }
    }

    @Test
    fun `时钟回拨时保持保守并重新数满`() {
        val gate = EyeTrustGate(hysteresis)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 100.0))
        // 回拨：不能因为"now - since 变成很大的负数"就跳过防抖
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 50.0))
        assertEquals(EyeTrustPhase.RECOVERING, gate.phase)
        assertEquals(0.0, gate.recoveryElapsedSeconds, 1e-9)
        // 从回拨后的时刻重新数
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = 50.0 + justPast))
    }

    @Test
    fun `时钟非有限值时不判档`() {
        val gate = EyeTrustGate(hysteresis)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = Double.NaN))
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 1.0))
        // NaN 之后计时被清空，必须从头数
        assertEquals(EyeTrustPhase.RECOVERING, gate.phase)
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = 1.0 + justPast))
    }

    @Test
    fun `复位回到保守初值`() {
        val gate = EyeTrustGate(hysteresis)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.0))
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = justPast))
        gate.reset()
        assertEquals(EyeTrustPhase.DISTRUSTED, gate.phase)
        assertEquals(0.0, gate.recoveryElapsedSeconds, 1e-9)
        // 复位后即使仍可信也要重新数满（旧计时属于上一份头姿来源）
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = justPast + 0.01))
    }

    @Test
    fun `防抖时长可注入以便标定`() {
        val gate = EyeTrustGate(hysteresisSeconds = 1.0)
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.0))
        assertFalse(gate.update(eyeTrusted = true, nowSeconds = 0.9))
        assertTrue(gate.update(eyeTrusted = true, nowSeconds = 1.001))
    }
}
