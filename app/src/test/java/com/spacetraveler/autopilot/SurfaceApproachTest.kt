package com.spacetraveler.autopilot

import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.SurfaceContact
import com.spacetraveler.surface.SurfaceDrawDistance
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
    fun `取证悬停的高度被钳到五米到两千米`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 100.0
        approach.begin(heldAltitudeM)

        assertEquals(5.0, approach.hoverAt(1.0) ?: Double.NaN, 1e-9)
        // 500 m 必须**原样接受**：它落在新版换层边界（地球 545 m）下方，是 A/B 取证的一侧。
        // 旧契约钳到 200 m，那时 500 m 会被静默改值 ⇒ 取证点根本到不了边界附近。
        assertEquals(500.0, approach.hoverAt(500.0) ?: Double.NaN, 1e-9)
        assertEquals(
            "超过上限必须钳到 ${SurfaceApproach.HOVER_MAX_ALTITUDE_M}",
            SurfaceApproach.HOVER_MAX_ALTITUDE_M,
            approach.hoverAt(5_000.0) ?: Double.NaN,
            1e-9,
        )
        assertEquals("非有限值直接拒绝，不改阶段", true, approach.hoverAt(Double.NaN) == null)
        assertEquals(SurfaceApproach.HOVER_MAX_ALTITUDE_M, approach.hoverAltitudeM, 1e-9)
        // 上限必须能跨过旧的换层边界（地球 545 m）：A/B 取证的"边界两侧"都要在悬停可达范围内。
        // 有大气天体已经没有"接管上沿"这条判据（全程分级加载），所以这里只锁无大气那一档。
        val airlessBoundaryM =
            SurfaceDrawDistance.altitudeForHalfAngleM(
                SurfaceDrawDistance.groundCeilingAngleRad(BodyScale.EARTH_RADIUS_M),
                BodyScale.EARTH_RADIUS_M,
            )
        assertTrue(
            "无大气换层边界 $airlessBoundaryM m 必须 ≤ 悬停上限 ${SurfaceApproach.HOVER_MAX_ALTITUDE_M} m",
            airlessBoundaryM <= SurfaceApproach.HOVER_MAX_ALTITUDE_M,
        )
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

    /**
     * **停靠恢复**（`P4-D6d-2` / 审查 S4）：回舱 / 读档时把状态机摆回 DOCKED，
     * 一个位移都不做 —— 船位由存档给，控制器只负责"它本来停在这里"。
     */
    @Test
    fun `恢复停靠后阶段是停靠且每帧重申五米`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0

        assertTrue("空闲态应能恢复到停靠", approach.restoreDocked())
        assertEquals(SurfacePhase.DOCKED, approach.phase)
        assertTrue(approach.isDocked)
        assertTrue("停靠也算接近中，否则输入闸不会生效", approach.isActive)

        val steady = tick(approach)
        assertEquals("恢复后不许把船挪走", 5.0, steady.targetAltitudeM ?: Double.NaN, 1e-9)
        assertTrue(steady.docked)
        assertFalse("恢复不是'刚到位'那一帧，不该报 finished", steady.finished)
        assertEquals(5.0, heldAltitudeM, 1e-9)
    }

    @Test
    fun `重复恢复停靠是幂等的`() {
        val approach = SurfaceApproach()
        assertTrue(approach.restoreDocked())
        assertTrue("重复调用不该改变状态", approach.restoreDocked())
        assertEquals(SurfacePhase.DOCKED, approach.phase)
    }

    @Test
    fun `接近流程进行中拒绝恢复停靠 不覆盖正在跑的那条`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 500.0
        approach.begin(heldAltitudeM)
        assertEquals(SurfacePhase.APPROACH, approach.phase)

        assertFalse("已有流程在跑时不该被恢复硬改成停靠", approach.restoreDocked())
        assertEquals("阶段必须原样保留", SurfacePhase.APPROACH, approach.phase)
    }

    @Test
    fun `取证悬停中拒绝恢复停靠`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 100.0
        approach.begin(heldAltitudeM)
        approach.hoverAt(86.0)

        assertFalse("悬停是正在进行的取证，不是停靠", approach.restoreDocked())
        assertEquals(SurfacePhase.HOVER, approach.phase)
    }

    @Test
    fun `恢复停靠后可以直接起飞到一百米`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 5.0
        approach.restoreDocked()

        assertTrue("恢复出来的停靠必须和降落到位一样可起飞", approach.beginTakeoff())
        assertEquals(SurfacePhase.TAKEOFF, approach.phase)

        val reached = runUntil(approach, maxSeconds = 60.0) { it.finished }
        assertNotNull("应能在 60 s 内升到 100 m", reached)
        assertEquals(100.0, heldAltitudeM, 1e-9)
    }

    /**
     * **落点对准**（BUG-0191）：还有横向偏差时不许开始下降。
     *
     * 下降段是沿径向摆位的 —— 一旦开始下降，落点就固定在当时正下方，
     * 后面的摆平 / 扫描都不会再把它改回请求的经纬度。
     */
    @Test
    fun `有横向偏差时保持高度先横移不下降`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 300_000.0
        approach.begin(heldAltitudeM)
        assertEquals(SurfacePhase.APPROACH, approach.phase)

        val command =
            approach.step(
                SurfaceTelemetry(
                    altitudeM = heldAltitudeM,
                    tiltDegrees = 0.0,
                    siteReady = false,
                    lateralErrorM = 5_000.0,
                ),
                dt,
            )

        assertEquals("仍在对准段，不许切走", SurfacePhase.APPROACH, command.phase)
        assertEquals("高度必须保持（不降）", heldAltitudeM, command.targetAltitudeM ?: Double.NaN, 1e-9)
        // 速度仍走同一条反应时间律：剩余 5 km ⇒ 1 km/s。
        assertEquals(1_000.0, command.lateralSpeedM, 1e-6)
    }

    @Test
    fun `横向对准到容差内才开始下降`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 300_000.0
        approach.begin(heldAltitudeM)

        var lateralErrorM = 20_000.0
        var frame = 0
        val maxFrames = 60 * 300
        var descentStarted = false
        while (frame < maxFrames && !descentStarted) {
            val command =
                approach.step(
                    SurfaceTelemetry(
                        altitudeM = heldAltitudeM,
                        tiltDegrees = 0.0,
                        siteReady = false,
                        lateralErrorM = lateralErrorM,
                    ),
                    dt,
                )
            if (lateralErrorM > 100.0) {
                // 宿主会按指令横移：这一步把误差按同一速度律减掉。
                lateralErrorM = (lateralErrorM - command.lateralSpeedM * dt).coerceAtLeast(0.0)
                assertTrue("对准段不许下降", (command.targetAltitudeM ?: Double.NaN) >= 290_000.0)
            } else {
                descentStarted = true
                assertEquals(SurfacePhase.APPROACH, command.phase)
                assertTrue(
                    "对准完成后应开始下降，实际目标高度 ${command.targetAltitudeM}",
                    (command.targetAltitudeM ?: Double.MAX_VALUE) < heldAltitudeM,
                )
            }
            command.targetAltitudeM?.let { heldAltitudeM = it }
            frame++
        }
        assertTrue("应能在 300 s 内完成对准", descentStarted)
    }

    @Test
    fun `没有落点读数时照旧直接下降`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 300_000.0
        approach.begin(heldAltitudeM)

        // `lateralErrorM` 缺省就是 NaN —— 与改动前的行为必须逐帧一致。
        val command =
            approach.step(
                SurfaceTelemetry(altitudeM = heldAltitudeM, tiltDegrees = 0.0, siteReady = false),
                dt,
            )
        assertEquals(SurfacePhase.APPROACH, command.phase)
        assertTrue(
            "没有落点请求时应照常下降，实际目标高度 ${command.targetAltitudeM}",
            (command.targetAltitudeM ?: Double.MAX_VALUE) < heldAltitudeM,
        )
        assertEquals(0.0, command.lateralSpeedM, 1e-9)
    }

    /**
     * **低空入口**：进入接近时本来就不高于 200 m，会直接进 `LEVEL`；
     * 这时落点还差很远也必须先在同一高度横移对准，再去摆平 / 扫描 / 下降。
     */
    @Test
    fun `低空入口先横移对准再摆平`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 150.0
        assertEquals(SurfacePhase.LEVEL, approach.begin(150.0))

        val command =
            approach.step(
                SurfaceTelemetry(
                    altitudeM = heldAltitudeM,
                    tiltDegrees = 0.0,
                    siteReady = false,
                    lateralErrorM = 4_000.0,
                ),
                dt,
            )
        assertEquals(SurfacePhase.LEVEL, command.phase)
        assertEquals("对准期间高度保持 150 m", 150.0, command.targetAltitudeM ?: Double.NaN, 1e-9)
        assertTrue("应给出横向速度（4000 m / 5 s = 800 m/s）", command.lateralSpeedM > 0.0)
        assertTrue("对准期间仍要求摆平", command.levelAttitude)
    }

    /**
     * **扫掠上限必须真的生效**：3000 km 残差在 200 km 高度上不许给出 625 km/s。
     *
     * 这条是"速度上限随尺度自动调节"在横向这一类的验收判据：
     * 同样 3000 km 残差，**低空**要被压住，**高空**（天体半径很小 / 高度很大）允许更快。
     */
    @Test
    fun `大残差的横速被扫掠上限压住`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 200_000.0
        approach.begin(heldAltitudeM)

        val command =
            approach.step(
                SurfaceTelemetry(
                    altitudeM = heldAltitudeM,
                    tiltDegrees = 0.0,
                    siteReady = false,
                    lateralErrorM = 3_000_000.0,
                    bodyRadiusM = 6_371_000.0,
                ),
                dt,
            )
        assertEquals(SurfacePhase.APPROACH, command.phase)
        // 地球 200 km 高度：可见地面直径 ≈ 3218 km ÷ 20 s ≈ 161 km/s
        assertTrue(
            "横速 ${command.lateralSpeedM} 应被压到约 161 km/s",
            command.lateralSpeedM < 170_000.0,
        )
        assertTrue("但必须仍然在飞（不是 0）", command.lateralSpeedM > 100_000.0)

        // 半径未知（旧调用方）时退回反应律：3 000 km / 5 s = 600 km/s
        val legacy =
            approach.step(
                SurfaceTelemetry(
                    altitudeM = heldAltitudeM,
                    tiltDegrees = 0.0,
                    siteReady = false,
                    lateralErrorM = 3_000_000.0,
                ),
                dt,
            )
        assertEquals(600_000.0, legacy.lateralSpeedM, 1e-6)
    }

    /**
     * **对准爬升**（BUG-0197）：500 m 高度上 2 190 km 的横距要 274 s（扫掠上限 7.98 km/s），
     * 比航线的下降超时还长。正确剖面是"先爬高再横移"：爬多高由扫掠律反解（约 10.4 km），
     * 而且是**一帧一步的连续剖面**，不是瞬移。
     */
    @Test
    fun `远距离对准先爬高再横移`() {
        val approach = SurfaceApproach()
        val bodyRadiusM = 6_371_000.0
        heldAltitudeM = 500.0
        var lateralErrorM = 2_190_000.0
        assertEquals(SurfacePhase.APPROACH, approach.begin(heldAltitudeM))

        var peakAltitudeM = heldAltitudeM
        var maxFrameStepM = 0.0
        var seconds = 0.0
        while (seconds < 180.0 && approach.phase != SurfacePhase.LEVEL) {
            val altitudeBeforeM = heldAltitudeM
            val command =
                approach.step(
                    SurfaceTelemetry(
                        altitudeM = heldAltitudeM,
                        tiltDegrees = 0.0,
                        siteReady = false,
                        lateralErrorM = lateralErrorM,
                        bodyRadiusM = bodyRadiusM,
                        alignCeilingM = 280_000.0,
                    ),
                    dt,
                )
            command.targetAltitudeM?.let { heldAltitudeM = it }
            maxFrameStepM = maxOf(maxFrameStepM, kotlin.math.abs(heldAltitudeM - altitudeBeforeM))
            peakAltitudeM = maxOf(peakAltitudeM, heldAltitudeM)
            lateralErrorM = (lateralErrorM - command.lateralSpeedM * dt).coerceAtLeast(0.0)
            seconds += dt
        }

        assertTrue("对准应爬高（500 m 的扫掠上限只有 7.98 km/s），实际峰值 $peakAltitudeM", peakAltitudeM > 9_000.0)
        assertTrue(
            "2 190 km 按扫掠律反解约 10.4 km，不该冲到接近壳（280 km），实际峰值 $peakAltitudeM",
            peakAltitudeM < 20_000.0,
        )
        assertTrue(
            "爬升必须是连续剖面（一帧最多走限速律一步），实际单帧最大 ${maxFrameStepM}m",
            maxFrameStepM < 100.0,
        )
        assertEquals("对准收敛后应进入摆平段", SurfacePhase.LEVEL, approach.phase)
    }

    /**
     * 上限为 `NaN`（宿主没给 / 半径未知）时**不许爬高**：保持改动前的"在进入高度上横移"。
     * 这条锁保证"没有上限信息"不会变成"往上冲"。
     */
    @Test
    fun `没有对准上限时不爬高`() {
        val approach = SurfaceApproach()
        heldAltitudeM = 500.0
        approach.begin(heldAltitudeM)

        val command =
            approach.step(
                SurfaceTelemetry(
                    altitudeM = heldAltitudeM,
                    tiltDegrees = 0.0,
                    siteReady = false,
                    lateralErrorM = 2_190_000.0,
                    bodyRadiusM = 6_371_000.0,
                    alignCeilingM = Double.NaN,
                ),
                dt,
            )
        assertEquals("没有上限就不该动高度", 500.0, command.targetAltitudeM ?: Double.NaN, 1e-9)
        // 500 m 高度上的扫掠上限仍是 7.98 km/s（改动前行为）。
        assertTrue("横速应被 500 m 的扫掠上限压住，实际 ${command.lateralSpeedM}", command.lateralSpeedM < 8_100.0)
    }

    /**
     * 低空入口（直接进 `LEVEL`）爬高对准后，**必须先降回摆平高度**再进扫描：
     * 扫描段要贴地找落点，停在 8 km 上扫没有意义。
     */
    @Test
    fun `低空入口爬高对准后降回摆平高度再扫描`() {
        val approach = SurfaceApproach()
        val bodyRadiusM = 6_371_000.0
        heldAltitudeM = 150.0
        var lateralErrorM = 2_000_000.0
        assertEquals(SurfacePhase.LEVEL, approach.begin(heldAltitudeM))

        var peakAltitudeM = heldAltitudeM
        var seconds = 0.0
        var sawScan = false
        while (seconds < 240.0) {
            val command =
                approach.step(
                    SurfaceTelemetry(
                        altitudeM = heldAltitudeM,
                        tiltDegrees = 0.0,
                        siteReady = false,
                        lateralErrorM = lateralErrorM,
                        bodyRadiusM = bodyRadiusM,
                        alignCeilingM = 280_000.0,
                    ),
                    dt,
                )
            command.targetAltitudeM?.let { heldAltitudeM = it }
            peakAltitudeM = maxOf(peakAltitudeM, heldAltitudeM)
            if (command.phase == SurfacePhase.SCAN) {
                sawScan = true
                break
            }
            if (lateralErrorM > 0.0) {
                lateralErrorM = (lateralErrorM - command.lateralSpeedM * dt).coerceAtLeast(0.0)
            }
            seconds += dt
        }

        assertTrue("2 000 km 的横距应爬高到千米量级，实际峰值 $peakAltitudeM", peakAltitudeM > 3_000.0)
        assertTrue("应在 240 s 内进扫描", sawScan)
        assertEquals("进扫描时必须已经回到摆平高度", 150.0, heldAltitudeM, 0.5)
    }

    /**
     * 回归锁（BUG-0208）：入口读数**低于着陆地板**时，摆平段仍然必须能收敛。
     *
     * 实测形态：地形低于平均球面（0°N 0°E 一带 −12.7 m）时 `landing start` 拿到的入口高度
     * 可以是负值；若把它原样当作保持高度，`LEVEL` 段会一直命令"降到 −12.7 m"，
     * 而降落地板把船钉在 5.0 m ⇒ 高度永远收敛不了、倾角计时器一步都走不到，阶段永久停在
     * `LEVEL`（模拟器实测 2 分钟以上，航线只能超时）。
     *
     * 这里用"按指令摆高度、但**不低于地板**"的假宿主复现真实地板：假宿主若不做夹取，
     * 这条测试就锁不住 bug（控制器会自己降到负高度，误打误撞收敛）。
     */
    @Test
    fun `入口高度低于着陆地板时摆平段仍能进扫描`() {
        val approach = SurfaceApproach()
        val floorM = SurfaceContact.LANDING_HOVER_ALTITUDE_M
        heldAltitudeM = floorM
        var seconds = 0.0
        var sawScan = false

        assertEquals(
            "负的入口高度应直接进摆平段",
            SurfacePhase.LEVEL,
            approach.begin(-12.697),
        )
        while (seconds < 30.0) {
            val command =
                approach.step(
                    SurfaceTelemetry(altitudeM = heldAltitudeM, tiltDegrees = 0.0, siteReady = false),
                    dt,
                )
            // 真实宿主的落位：目标低于地板时被地板夹住（`SurfaceMode.floorAltitudeM`）。
            command.targetAltitudeM?.let { heldAltitudeM = maxOf(it, floorM) }
            if (command.phase == SurfacePhase.SCAN) {
                sawScan = true
                break
            }
            seconds += dt
        }

        assertTrue("保持高度被夹到地板之上后，摆平段必须能在 30 s 内进扫描", sawScan)
        assertTrue("摆平段不得把船摆到地板以下，实际 $heldAltitudeM", heldAltitudeM >= floorM - 1e-6)
    }

    /**
     * 回归锁（BUG-0208）：负的入口高度 + 脚下可落，必须能走完 `LEVEL → SCAN → DESCENT → DOCKED`。
     *
     * 比上一条更严格：只把"进扫描"锁住还不够 —— 停靠才是航线的验收判据
     * （`RouteDirector.waitForDock` 等的就是 `docked`）。
     */
    @Test
    fun `入口高度低于着陆地板时仍能降到五米停靠`() {
        val approach = SurfaceApproach()
        val floorM = SurfaceContact.LANDING_HOVER_ALTITUDE_M
        heldAltitudeM = floorM
        var seconds = 0.0
        var lastPhase: SurfacePhase? = null

        approach.begin(-12.697)
        while (seconds < 60.0) {
            val command =
                approach.step(
                    SurfaceTelemetry(altitudeM = heldAltitudeM, tiltDegrees = 0.0, siteReady = true),
                    dt,
                )
            lastPhase = command.phase
            command.targetAltitudeM?.let { heldAltitudeM = maxOf(it, floorM) }
            if (command.docked) break
            seconds += dt
        }

        assertEquals("应停靠在地板上（阶段=${lastPhase?.name}）", floorM, heldAltitudeM, 1e-9)
        assertTrue("停靠判据必须由阶段给出，实际 ${lastPhase?.name}", lastPhase == SurfacePhase.DOCKED)
    }

    /**
     * 回归锁（BUG-0207）：**下降侧的全部阶段位移归控制器所有**，停靠 / 起飞 / 空闲不归。
     *
     * ## 这条锁的是什么
     *
     * 宿主看到 `ownsMotion = true` 就把飞船自身速度清零。少清一次，杆位那一路的速度
     * 会与剖面叠加：实际高度 = 剖面 − `v·dt`，收敛点停在 `h ≈ 5·v` 而不是 5 m。
     * 模拟器实测（杆位 1.00、亚光速）：从 3 km 起飞到 33 km 后卡在 12.9–21 km 来回，
     * 阶段永远停在 `APPROACH`，T3 因此进不去。
     *
     * 反过来，`TAKEOFF` 若也被标成"归控制器"，杆位起飞会被每帧清零 —— 船起不来。
     */
    @Test
    fun `下降侧阶段的位移归控制器_停靠与起飞不归`() {
        fun commandOf(phase: SurfacePhase) =
            SurfaceCommand(
                phase = phase,
                targetAltitudeM = null,
                lateralSpeedM = 0.0,
                levelAttitude = false,
                docked = phase == SurfacePhase.DOCKED,
                finished = false,
            )

        val ownedByController =
            listOf(
                SurfacePhase.APPROACH,
                SurfacePhase.LEVEL,
                SurfacePhase.SCAN,
                SurfacePhase.DESCENT,
                SurfacePhase.HOVER,
            )
        for (phase in ownedByController) {
            assertTrue("${phase.name} 的位移应由控制器摆出", commandOf(phase).ownsMotion)
        }
        val ownedByFlight =
            listOf(SurfacePhase.IDLE, SurfacePhase.DOCKED, SurfacePhase.TAKEOFF)
        for (phase in ownedByFlight) {
            assertFalse("${phase.name} 不应把飞船速度清零", commandOf(phase).ownsMotion)
        }
    }

    /**
     * 回归锁（BUG-0207 第 4 次复现，2026-12-10 真机）：**轨迹所有权与输入闸必须是同一句判据**。
     *
     * ## 这条锁的是什么
     *
     * 只把船位摆过去、却让飞控继续按杆位积分速度，等价于每帧先把船推出 `a·dt²`
     * 再被摆回来：平衡点 `h ≈ 5·a·dt`，与帧长成正比 —— 真机 3 fps 卡 28 km、
     * 50 fps 卡 6 km，`速度` 读数还是 0.0（每帧末被清零）。
     *
     * 所以组合根问"要不要把速度钉在 0"时读的必须是**同一个** `ownsMotion`：
     * 它来自 [SurfacePhase.ownsMotion]，`SurfaceCommand` 与 `SurfaceApproach` 都只是转述。
     */
    @Test
    fun `轨迹所有权在阶段上只有一处定义_命令与控制器同源`() {
        for (phase in SurfacePhase.values()) {
            val command = SurfaceCommand(
                phase = phase,
                targetAltitudeM = null,
                lateralSpeedM = 0.0,
                levelAttitude = false,
                docked = phase == SurfacePhase.DOCKED,
                finished = false,
            )
            assertEquals(
                "阶段 ${phase.name} 的 ownsMotion 在命令与阶段上必须一致",
                phase.ownsMotion,
                command.ownsMotion,
            )
        }
    }
}
