package com.spacetraveler.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地表接近状态机的回归锁：整条 `200 m → 摆平 → 扫描 → 5 m 停靠 → 起飞 100 m` 流程。
 *
 * 用一个"按指令直接摆高度"的假宿主把流程跑完 —— 这正是真实宿主做的事
 * （`advanceLandingDescent` 把船摆到目标距离）。不这么做的话，时序只能靠模拟器人眼看，
 * 而这里要锁的恰恰是"到底会不会停在 5.00 m"这种 1 cm 级的判据。
 */
class SurfaceApproachTest {

    /** 60 帧/秒，与产品帧率同量级：一帧 1/60 s。 */
    private val dt = 1.0 / 60.0

    /** 假宿主的"当前高度"（米）：每次 tick 之后按指令摆到目标高度。 */
    private var heldAltitudeM = 0.0

    /**
     * 跑一帧：喂读数、按指令摆高度。
     *
     * @param approach 被测控制器
     * @param tiltDegrees 当前船体倾角（度）
     * @param siteReady 脚下是否可降落
     * @return 本帧指令（[heldAltitudeM] 已按指令更新）
     */
    private fun tick(
        approach: SurfaceApproach,
        tiltDegrees: Double = 0.0,
        siteReady: Boolean = false,
    ): SurfaceCommand {
        val command =
            approach.step(
                SurfaceTelemetry(
                    altitudeM = heldAltitudeM,
                    tiltDegrees = tiltDegrees,
                    siteReady = siteReady,
                ),
                dt,
            )
        command.targetAltitudeM?.let { heldAltitudeM = it }
        return command
    }

    /** 一直 tick 到谓词成立（最多 [maxSeconds] 秒），返回总用时；超时返回 `null`。 */
    private fun runUntil(
        approach: SurfaceApproach,
        maxSeconds: Double = 300.0,
        tiltDegrees: Double = 0.0,
        siteReady: (elapsedSeconds: Double) -> Boolean = { false },
        predicate: (SurfaceCommand) -> Boolean,
    ): Pair<Double, SurfaceCommand>? {
        var elapsed = 0.0
        while (elapsed < maxSeconds) {
            val command = tick(approach, tiltDegrees, siteReady(elapsed))
            elapsed += dt
            if (predicate(command)) return elapsed to command
        }
        return null
    }

    @Test
    fun `从五百米开始先降到二百米再摆平`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 500.0

        assertEquals(SurfacePhase.APPROACH, approach.begin(heldAltitudeM))

        val reached = runUntil(approach, maxSeconds = 60.0) { it.phase == SurfacePhase.LEVEL }
        assertNotNull("应能在 60 s 内降到 200 m 并切到摆平段", reached)
        assertTrue("降段结束时高度应接近 200 m，实际 ${heldAltitudeM}", heldAltitudeM in 199.0..200.01)
        // 300 m 的剩余高度按 max(h/5, 1) 走完：5·ln(300/5) + 5 ≈ 25.5 s。
        assertTrue("从 500 m 降到 200 m 应约 25.5 s，实际 ${reached!!.first}", reached.first in 24.0..27.0)
    }

    @Test
    fun `两百米以下直接进摆平段`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 150.0

        assertEquals(SurfacePhase.LEVEL, approach.begin(heldAltitudeM))
    }

    @Test
    fun `倾角不达标时一直不扫描`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 190.0
        approach.begin(heldAltitudeM)

        repeat(600) {
            val command = tick(approach, tiltDegrees = 12.0)
            assertTrue(command.levelAttitude)
            assertEquals(SurfacePhase.LEVEL, command.phase)
        }
    }

    @Test
    fun `倾角达标要连续保持半秒才进扫描`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 190.0
        approach.begin(heldAltitudeM)

        // 先抖一帧 10°：达标计时必须被清零，否则"蹭一下"就过去了。
        repeat(20) { tick(approach, tiltDegrees = 3.0) }
        tick(approach, tiltDegrees = 10.0)

        val reached = runUntil(approach, maxSeconds = 5.0, tiltDegrees = 3.0) {
            it.phase == SurfacePhase.SCAN
        }
        assertNotNull("倾角持续达标后应进入扫描段", reached)
        assertTrue(
            "从清零后到进扫描应约 0.5 s（60 帧），实际 ${reached!!.first}",
            reached.first in 0.45..0.62,
        )
    }

    @Test
    fun `扫描段找到可落点立刻转下降`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 190.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }

        val scanning = tick(approach, siteReady = false)
        assertEquals(SurfacePhase.SCAN, scanning.phase)
        assertEquals(SurfaceApproach.SCAN_SPEED_M_PER_SECOND, scanning.lateralSpeedM, 1e-9)
        assertTrue(scanning.levelAttitude)

        val descending = tick(approach, siteReady = true)
        assertEquals(SurfacePhase.DESCENT, descending.phase)
        assertEquals(0.0, descending.lateralSpeedM, 1e-9)
        assertFalse(descending.docked)
    }

    @Test
    fun `下降段从二百米到五米约二十三点四秒并精确停在五米`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 190.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        tick(approach, siteReady = true)
        assertEquals(SurfacePhase.DESCENT, approach.phase)
        // 把高度摆到 200 m 再计时：扫描段本来就停在 200 m。
        heldAltitudeM = 200.0

        val reached = runUntil(approach, maxSeconds = 120.0, siteReady = { true }) { it.finished }
        assertNotNull("应能在 120 s 内降到 5 m", reached)

        val command = reached!!.second
        assertEquals(SurfacePhase.DOCKED, command.phase)
        assertTrue(command.docked)
        assertEquals(5.0, command.targetAltitudeM ?: Double.NaN, 1e-9)
        assertEquals(5.0, heldAltitudeM, 1e-9)
        // 解析时长 5·ln(200/5) + 5 ≈ 23.39 s；逐帧中点积分允许 1 s 的偏差。
        assertTrue("200→5 m 应约 23.4 s，实际 ${reached.first}", reached.first in 22.0..25.0)
    }

    @Test
    fun `停靠后不再前进也不再改高度`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        val docked = tick(approach, siteReady = true)
        assertTrue(docked.docked)

        val idleFrame = tick(approach, siteReady = true)
        assertEquals(SurfacePhase.DOCKED, idleFrame.phase)
        assertTrue(idleFrame.docked)
        assertFalse("停靠完成只在那一帧报告，不逐帧重复", idleFrame.finished)
        assertEquals(5.0, heldAltitudeM, 1e-9)
        assertEquals(0.0, idleFrame.lateralSpeedM, 1e-9)
    }

    @Test
    fun `扫描超时按跳过处理并回到空闲`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 200.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }

        val timedOut =
            runUntil(approach, maxSeconds = 120.0, siteReady = { false }) {
                it.skipReason != null
            }
        assertNotNull("扫满 60 s 应报跳过", timedOut)
        val command = timedOut!!.second
        assertEquals(RouteSkipReason.SCAN_TIMEOUT, command.skipReason)
        assertEquals(SurfacePhase.IDLE, command.phase)
        assertEquals(SurfacePhase.IDLE, approach.phase)
        assertTrue("扫描超时应约 60 s，实际 ${timedOut.first}", timedOut.first in 59.0..61.0)
    }

    @Test
    fun `起飞从五米到一百米约二十秒`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        tick(approach, siteReady = true)

        assertTrue(approach.beginTakeoff())
        assertEquals(SurfacePhase.TAKEOFF, approach.phase)

        val reached = runUntil(approach, maxSeconds = 60.0) { it.finished }
        assertNotNull("应能在 60 s 内升到 100 m", reached)
        assertEquals(SurfacePhase.IDLE, reached!!.second.phase)
        assertEquals(100.0, reached.second.targetAltitudeM ?: Double.NaN, 1e-9)
        assertEquals(100.0, heldAltitudeM, 1e-9)
        // 解析时长 5·ln(95/5) + 5 ≈ 19.7 s。
        assertTrue("5→100 m 应约 20 s，实际 ${reached.first}", reached.first in 18.5..21.5)
    }

    @Test
    fun `没停靠时起飞被拒绝 停靠时取消被忽略`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 150.0
        approach.begin(heldAltitudeM)

        assertFalse(approach.beginTakeoff())

        approach.cancel()
        assertEquals(SurfacePhase.IDLE, approach.phase)

        // 停靠之后再取消：不允许（只能起飞离开）。
        heldAltitudeM = 5.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        tick(approach, siteReady = true)
        assertEquals(SurfacePhase.DOCKED, approach.phase)
        approach.cancel()
        assertEquals(SurfacePhase.DOCKED, approach.phase)
    }

    @Test
    fun `非法的帧长不会让流程空转`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 190.0
        approach.begin(heldAltitudeM)

        val command = approach.step(SurfaceTelemetry(heldAltitudeM, 0.0, false), Double.NaN)
        assertEquals(SurfacePhase.LEVEL, command.phase)
        assertEquals("摆平段保持进入时的高度，不该把船顶回 200 m", 190.0, command.targetAltitudeM ?: Double.NaN, 1e-9)
    }

    @Test
    fun `取证悬停从一百米降到八十六米 一帧只走限速律那一步`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 100.0
        approach.begin(heldAltitudeM)
        assertEquals(SurfacePhase.LEVEL, approach.phase)

        assertEquals(86.0, approach.hoverAt(86.0) ?: Double.NaN, 1e-9)
        assertEquals(SurfacePhase.HOVER, approach.phase)

        val firstFrame = tick(approach)
        val stepM = 100.0 - (firstFrame.targetAltitudeM ?: Double.NaN)
        // 限速律：剩余 14 m 时速度 = max(14/5, 1) = 2.8 m/s ⇒ 一帧 1/60 s 只走约 4.7 cm。
        assertTrue("一帧位移应约 4.7 cm，实际 $stepM", stepM in 0.04..0.05)
        assertTrue("悬停不许一帧跳到目标（那是瞬移）", heldAltitudeM > 86.0)
        assertEquals(0.0, firstFrame.lateralSpeedM, 1e-9)
        assertFalse("悬停不摆平（取证要的是原姿态下的画面）", firstFrame.levelAttitude)
        assertFalse(firstFrame.docked)
        assertFalse(firstFrame.finished)
    }

    @Test
    fun `取证悬停收敛到八十六米且不触地`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 100.0
        approach.begin(heldAltitudeM)
        approach.hoverAt(86.0)

        val reached = runUntil(approach, maxSeconds = 60.0) {
            kotlin.math.abs(heldAltitudeM - 86.0) <= 0.01
        }
        assertNotNull("应能在 60 s 内降到 86 m", reached)
        assertEquals(SurfacePhase.HOVER, reached!!.second.phase)
        // 14 m 的剩余：前 9 m 走指数段（5·ln(14/5) ≈ 5.2 s），最后 5 m 走 1 m/s 尾段 ≈ 5 s。
        assertTrue("100→86 m 应约 10.2 s，实际 ${reached.first}", reached.first in 8.5..12.0)
        // 到位之后每帧仍然重申 86 m，不会继续往下走、也不会锁存。
        val steady = tick(approach)
        assertEquals(86.0, steady.targetAltitudeM ?: Double.NaN, 1e-9)
        assertFalse(steady.docked)
        assertEquals(SurfacePhase.HOVER, approach.phase)
    }

    @Test
    fun `取证悬停也能往上走`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 86.0
        approach.begin(heldAltitudeM)
        approach.hoverAt(88.0)

        val reached = runUntil(approach, maxSeconds = 60.0) {
            kotlin.math.abs(heldAltitudeM - 88.0) <= 0.01
        }
        assertNotNull("应能升到 88 m", reached)
        assertEquals(88.0, heldAltitudeM, 0.011)
    }

    @Test
    fun `取证悬停的高度被钳到五米到二百米`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 100.0
        approach.begin(heldAltitudeM)

        assertEquals(5.0, approach.hoverAt(1.0) ?: Double.NaN, 1e-9)
        assertEquals(200.0, approach.hoverAt(500.0) ?: Double.NaN, 1e-9)
        assertEquals("非有限值直接拒绝，不改阶段", true, approach.hoverAt(Double.NaN) == null)
        assertEquals(200.0, approach.hoverAltitudeM, 1e-9)
    }

    @Test
    fun `停靠态不接受悬停`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        tick(approach, siteReady = true)
        assertEquals(SurfacePhase.DOCKED, approach.phase)

        assertEquals(true, approach.hoverAt(86.0) == null)
        assertEquals(SurfacePhase.DOCKED, approach.phase)
        assertEquals(5.0, heldAltitudeM, 1e-9)
    }

    /**
     * **调试换系归零**（BUG-0176）：`cancel()` 对 DOCKED 的拒绝是产品纪律，
     * 但调试瞬移必须能把状态清回 IDLE —— 否则 `DOCKED` 会跨行星系存活。
     */
    @Test
    fun `调试归零能从停靠态清回空闲`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        tick(approach, siteReady = true)
        assertEquals(SurfacePhase.DOCKED, approach.phase)

        approach.resetForDebugTeleport()

        assertEquals(SurfacePhase.IDLE, approach.phase)
        assertFalse("归零后不再是停靠态", approach.isDocked)
        assertFalse("归零后不再算接近中", approach.isActive)
        // 悬停 / 保持高度一并回到默认，避免下一颗天体沿用上一个系的读数
        assertEquals(SurfaceApproach.LEVEL_ALTITUDE_M, approach.hoverAltitudeM, 1e-9)
    }

    @Test
    fun `调试归零后可以重新开始接近`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0
        approach.begin(heldAltitudeM)
        runUntil(approach, maxSeconds = 5.0) { it.phase == SurfacePhase.SCAN }
        tick(approach, siteReady = true)
        approach.resetForDebugTeleport()

        heldAltitudeM = 150.0
        assertEquals(SurfacePhase.LEVEL, approach.begin(heldAltitudeM))
    }
}
