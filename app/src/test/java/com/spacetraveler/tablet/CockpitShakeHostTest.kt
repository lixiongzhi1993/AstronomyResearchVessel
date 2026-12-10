package com.spacetraveler.tablet

import com.spacetraveler.autopilot.SurfacePhase
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierShiftReason
import com.spacetraveler.drive.TierTransition
import com.spacetraveler.flight.CockpitShake
import com.spacetraveler.flight.ShakeModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 座舱抖动**事件判定**（`CockpitShakeHost`）的单测。
 *
 * 为什么在这里钉：抖动的波形在模拟器里看不出来（Stage 帧循环头姿静止时约 1 Hz，
 * 2 s 只落两帧），而"该抖的时候有没有抖"完全由这一层决定。这里逐帧喂相位 / 速度，
 * 断言事件成对出现，等价于断言"抖动与音效走了同一条边沿"（需求 2026-12-10 第 1–4 条）。
 */
class CockpitShakeHostTest {

    /** 一帧的时间步长（秒）：用 1/72 与真实帧长同量级，避免"0 秒帧"被当成暂停。 */
    private val frameStep = 1.0f / 72.0f

    /** 推一帧并返回这一帧的事件。 */
    private fun CockpitShakeHost.frame(
        phase: SurfacePhase,
        speedKmPerSecond: Double = 0.0,
        transition: TierTransition? = null,
        deltaSeconds: Float = frameStep,
    ): List<ShakeEvent> = update(deltaSeconds, phase, speedKmPerSecond, transition)

    @Test
    fun `降落到位产出 Landing 且起飞被打断不算降落`() {
        val host = CockpitShakeHost()
        host.frame(SurfacePhase.DESCENT)
        assertEquals(listOf(ShakeEvent.Landing), host.frame(SurfacePhase.DOCKED))
        // 起飞被打断（TAKEOFF → DOCKED）不是"落下去"：音频侧同样不播 landing
        host.frame(SurfacePhase.TAKEOFF)
        assertFalse(ShakeEvent.Landing in host.frame(SurfacePhase.DOCKED))
    }

    @Test
    fun `起飞前半段随相位起停 后半段只在真的飞起来时补一记`() {
        val host = CockpitShakeHost()
        host.frame(SurfacePhase.DOCKED)
        assertEquals(listOf(ShakeEvent.TakeoffLoopStart), host.frame(SurfacePhase.TAKEOFF))
        assertEquals(
            listOf(ShakeEvent.TakeoffLoopRelease, ShakeEvent.TakeoffFinish),
            host.frame(SurfacePhase.IDLE),
        )
        // 被打断（回 DOCKED）：只收循环，不补"起飞完成"
        host.frame(SurfacePhase.DOCKED)
        host.frame(SurfacePhase.TAKEOFF)
        assertEquals(listOf(ShakeEvent.TakeoffLoopRelease), host.frame(SurfacePhase.DOCKED))
    }

    @Test
    fun `贴脸结束的 pending 只产出一次`() {
        val host = CockpitShakeHost()
        host.frame(SurfacePhase.IDLE)
        host.requestArrivalTouchdown()
        assertEquals(listOf(ShakeEvent.ArrivalTouchdown), host.frame(SurfacePhase.IDLE))
        assertTrue(host.frame(SurfacePhase.IDLE).isEmpty())
    }

    @Test
    fun `0 速度两侧跨越各产出一次引擎启停`() {
        val host = CockpitShakeHost()
        host.frame(SurfacePhase.IDLE, speedKmPerSecond = 0.0)
        assertEquals(
            listOf(ShakeEvent.EngineStartStop),
            host.frame(SurfacePhase.IDLE, speedKmPerSecond = 5.0),
        )
        // 阈值内的小幅抖动不算启停（两侧都还在"在动"）
        assertTrue(host.frame(SurfacePhase.IDLE, speedKmPerSecond = 5.2).isEmpty())
        assertEquals(
            listOf(ShakeEvent.EngineStartStop),
            host.frame(SurfacePhase.IDLE, speedKmPerSecond = 0.0),
        )
        // 非 IDLE 相位里的速度变化是流程的结果，不叠"引擎启停"
        host.frame(SurfacePhase.DESCENT, speedKmPerSecond = 0.0)
        assertTrue(host.frame(SurfacePhase.DESCENT, speedKmPerSecond = 9.0).isEmpty())
    }

    @Test
    fun `同一档位迁移只抖一次 换新迁移才再抖`() {
        val host = CockpitShakeHost()
        val upshift =
            TierTransition(
                from = ThrottleTier.SUBLIGHT,
                to = ThrottleTier.SUPERCRUISE,
                reason = TierShiftReason.OVERDRIVE_UPSHIFT,
                requiresCharge = false,
            )
        assertEquals(listOf(ShakeEvent.TierShift(upshift)), host.frame(SurfacePhase.IDLE, transition = upshift))
        assertTrue(host.frame(SurfacePhase.IDLE, transition = upshift).isEmpty())
        val downshift = upshift.copy(to = ThrottleTier.SUBLIGHT, reason = TierShiftReason.DOWN_LEVER)
        assertEquals(
            listOf(ShakeEvent.TierShift(downshift)),
            host.frame(SurfacePhase.IDLE, transition = downshift),
        )
    }

    @Test
    fun `事件与配方一一对应 且每条都留 SHAKE 日志`() {
        val shake = CockpitShake()
        val logs = ArrayList<String>()
        val host = CockpitShakeHost()

        host.applyEvents(listOf(ShakeEvent.Landing), shake) { logs += it }
        assertEquals("AA", shake.activeProfile()?.code)
        assertEquals(ShakeModel.Presets.LANDING.durationSeconds, shake.activeProfile()?.durationSeconds)
        assertTrue(logs.single().startsWith("SHAKE: 触发 降落到位"))

        host.applyEvents(listOf(ShakeEvent.TakeoffLoopStart), shake) { logs += it }
        assertTrue(shake.isSustaining)
        assertEquals("AA", shake.activeSustain()?.code)

        host.applyEvents(listOf(ShakeEvent.TakeoffLoopRelease), shake) { logs += it }
        assertFalse(shake.isSustaining)

        host.applyEvents(listOf(ShakeEvent.TakeoffFinish), shake) { logs += it }
        assertEquals("CB", shake.activeProfile()?.code)

        host.applyEvents(listOf(ShakeEvent.ArrivalTouchdown), shake) { logs += it }
        assertEquals("BC", shake.activeProfile()?.code)

        host.applyEvents(listOf(ShakeEvent.EngineStartStop), shake) { logs += it }
        assertEquals("CA", shake.activeProfile()?.code)

        assertEquals(6, logs.size)
        assertTrue(logs.all { it.startsWith("SHAKE: ") })
    }
}
