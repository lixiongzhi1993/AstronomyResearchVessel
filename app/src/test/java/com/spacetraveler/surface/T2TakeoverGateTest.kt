package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1 → T2 交接门的行为锁（[BUG-0157] 根因 D）。
 *
 * 失败形态是"窗外黑一下"——JVM 里看不见画面，所以把"什么时候可以接管"写成可断言的状态时序：
 * 少一扇窗的内容、确认帧数、内容中途丢失、休眠窗、夜面归因。
 *
 * [BUG-0157]: ../../../../../../../../docs/bugs/BUG-0157-surface-handover-black-frame.md
 */
class T2TakeoverGateTest {

    /** 一扇"CPU 贴图已就绪"的窗。 */
    private fun cpuReady(windowId: Long) =
        WindowContentState(windowId = windowId, dormant = false, gpuSurfaceAlive = false, cpuTextureReady = true)

    /** 一扇"CPU 贴图还没建好、也没有 GPU 窗面"的窗 —— BUG-0157 的空窗。 */
    private fun empty(windowId: Long) =
        WindowContentState(windowId = windowId, dormant = false, gpuSurfaceAlive = false, cpuTextureReady = false)

    /** 一扇"GPU 着色器窗面已经在画"的窗（没有 CPU 贴图是正常的）。 */
    private fun gpuReady(windowId: Long) =
        WindowContentState(windowId = windowId, dormant = false, gpuSurfaceAlive = true, cpuTextureReady = false)

    /** 休眠窗：Portal 关 / 已换玻璃，本来就不显示，不该拖住接管。 */
    private fun dormant(windowId: Long) =
        WindowContentState(windowId = windowId, dormant = true, gpuSurfaceAlive = false, cpuTextureReady = false)

    @Test
    fun `三扇窗里有一扇还没有内容时不得接管`() {
        // 这条就是 BUG-0157 的回归锁：旧判据 `hasTexture ?: true` 会在这里返回 true
        val gate = T2TakeoverGate(requiredConfirmFrames = 2)
        val decision = gate.decide(listOf(cpuReady(0L), cpuReady(1L), empty(2L)))
        assertFalse(decision.takenOver)
        assertEquals(T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY, decision.verdict)
        assertEquals(2, decision.readyWindows)
        assertEquals(3, decision.totalWindows)
    }

    @Test
    fun `内容齐了也要连续确认够帧数才接管`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 2)
        val states = listOf(cpuReady(0L), cpuReady(1L))
        val first = gate.decide(states)
        assertEquals(T2TakeoverVerdict.WAIT_NOT_CONFIRMED, first.verdict)
        assertFalse(first.takenOver)
        assertEquals(1, first.confirmedFrames) // 含本帧
        val second = gate.decide(states)
        assertEquals(T2TakeoverVerdict.TAKE_OVER, second.verdict)
        assertTrue(second.takenOver)
        assertEquals(2, second.confirmedFrames)
    }

    @Test
    fun `中途一扇窗失去内容时连续确认归零`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 2)
        val full = listOf(cpuReady(0L), cpuReady(1L))
        gate.decide(full)
        val lost = gate.decide(listOf(cpuReady(0L), empty(1L)))
        assertEquals(T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY, lost.verdict)
        assertEquals(0, gate.confirmedFrames)
        // 重新齐了还要重新数满，不能拿之前的帧数顶
        assertEquals(T2TakeoverVerdict.WAIT_NOT_CONFIRMED, gate.decide(full).verdict)
        assertEquals(T2TakeoverVerdict.TAKE_OVER, gate.decide(full).verdict)
    }

    @Test
    fun `休眠窗不参与判据也不拖住接管`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 1)
        val decision = gate.decide(listOf(cpuReady(0L), dormant(1L), dormant(2L)))
        assertTrue(decision.takenOver)
        assertEquals(3, decision.readyWindows)
    }

    @Test
    fun `GPU 窗面在画的窗算就绪_即使没有 CPU 贴图`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 1)
        val decision = gate.decide(listOf(gpuReady(0L), gpuReady(1L)))
        assertTrue(decision.takenOver)
    }

    @Test
    fun `一条 GPU_一条 CPU_都算就绪`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 1)
        assertTrue(gate.decide(listOf(gpuReady(0L), cpuReady(1L))).takenOver)
    }

    @Test
    fun `requiredConfirmFrames 为 0 或负数时按 1 处理`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 0)
        assertTrue(gate.decide(listOf(cpuReady(0L))).takenOver)
    }

    @Test
    fun `接管之后确认帧数封顶_读数稳定不再刷日志`() {
        // 回归锁：不封顶时 `confirmedFrames` 每帧 +1，`logT2TakeoverIfChanged` 就每帧打一行
        // （实测 2152 行 / 112 s，把换带日志淹掉）
        val gate = T2TakeoverGate(requiredConfirmFrames = 2)
        val states = listOf(cpuReady(0))
        repeat(2) { gate.decide(states) }
        assertEquals(2, gate.confirmedFrames)
        repeat(5) { gate.decide(states) }
        assertEquals(2, gate.confirmedFrames)
    }

    @Test
    fun `reset 之后要重新确认`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 2)
        val states = listOf(cpuReady(0L))
        gate.decide(states)
        gate.decide(states)
        assertTrue(gate.confirmedFrames >= 2)
        gate.reset()
        assertEquals(0, gate.confirmedFrames)
        assertEquals(T2TakeoverVerdict.WAIT_NOT_CONFIRMED, gate.decide(states).verdict)
    }

    @Test
    fun `接管之后连续三帧失去内容要退回代理`() {
        // BUG-0157 根因 D 的镜像情形：接管是"粘住"的（代理一直跳过），
        // 若接管后窗面塌掉而没人收回，那扇窗背后就没有东西 ⇒ 空窗。
        val gate = T2TakeoverGate(requiredConfirmFrames = 2)
        val full = listOf(cpuReady(0L), cpuReady(1L))
        repeat(2) { gate.decide(full) }
        assertTrue(gate.takeOverActive)
        val half = listOf(cpuReady(0L), empty(1L))
        assertEquals(T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY, gate.decide(half).verdict)
        assertEquals(T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY, gate.decide(half).verdict)
        val release = gate.decide(half)
        assertEquals(T2TakeoverVerdict.RELEASE_TO_PROXY, release.verdict)
        assertTrue(release.released)
        assertFalse(release.takenOver)
        assertEquals(0, release.confirmedFrames)
        assertFalse(gate.takeOverActive)
        // 退回之后要重新走"内容齐 + 连续确认"，不能因为代理回来了就直接再接管
        assertEquals(T2TakeoverVerdict.WAIT_NOT_CONFIRMED, gate.decide(full).verdict)
        assertTrue(gate.decide(full).takenOver)
    }

    @Test
    fun `接管后只丢一两帧内容不算退回_防抖`() {
        // 窗口拖动 / GPU→CPU 降级的单帧抖动不该让代理与窗面反复横跳
        val gate = T2TakeoverGate(requiredConfirmFrames = 1)
        val full = listOf(cpuReady(0L))
        val lost = listOf(empty(0L))
        assertTrue(gate.decide(full).takenOver)
        repeat(T2TakeoverGate.RELEASE_CONFIRM_FRAMES - 1) {
            assertEquals(T2TakeoverVerdict.WAIT_WINDOWS_NOT_READY, gate.decide(lost).verdict)
        }
        // 内容回来了：接管保持，退回计数归零
        assertTrue(gate.decide(full).takenOver)
        assertEquals(0, gate.notReadyFramesSinceTakeOver)
        // 再丢同样的帧数仍然不退回（计数确实被清零了，而不是累积到门槛）
        repeat(T2TakeoverGate.RELEASE_CONFIRM_FRAMES - 1) { gate.decide(lost) }
        assertTrue(gate.decide(full).takenOver)
    }

    @Test
    fun `reset 之后接管状态也要清掉_不许沿用旧的已接管`() {
        val gate = T2TakeoverGate(requiredConfirmFrames = 1)
        val full = listOf(cpuReady(0L))
        assertTrue(gate.decide(full).takenOver)
        gate.reset()
        assertFalse(gate.takeOverActive)
        assertEquals(0, gate.notReadyFramesSinceTakeOver)
        // 重置后即使一直缺内容也不会误报"退回"（本来就没接管过）
        repeat(T2TakeoverGate.RELEASE_CONFIRM_FRAMES + 2) {
            assertFalse(gate.decide(listOf(empty(0L))).released)
        }
    }

    @Test
    fun `夜面判据_晨昏线附近不算夜面`() {
        assertTrue(isNightSide(-0.5))
        assertTrue(isNightSide(NIGHT_SIDE_COS - 0.01))
        assertFalse(isNightSide(NIGHT_SIDE_COS))
        // 晨昏线附近（太阳高度 ≈ 0）是"暗但不是夜"，不能给黑帧当借口
        assertFalse(isNightSide(0.0))
        assertFalse(isNightSide(0.8))
        // 读不出来时必须不算夜面：宁可把黑帧算成缺陷，也不要放过它
        assertFalse(isNightSide(Double.NaN))
    }

    @Test
    fun `太阳高度余弦就是两单位方向的点乘`() {
        assertEquals(1.0, sunElevationCos(1.0, 0.0, 0.0, 1.0, 0.0, 0.0), 1e-12)
        assertEquals(0.0, sunElevationCos(1.0, 0.0, 0.0, 0.0, 1.0, 0.0), 1e-12)
        assertEquals(-1.0, sunElevationCos(0.0, 0.0, 1.0, 0.0, 0.0, -1.0), 1e-12)
        // 非有限输入 ⇒ NaN（日志里必须显示"读不出来"，不能悄悄当成 0）
        assertTrue(sunElevationCos(Double.NaN, 0.0, 0.0, 1.0, 0.0, 0.0).isNaN())
    }
}
