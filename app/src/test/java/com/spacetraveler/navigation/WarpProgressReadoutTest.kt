package com.spacetraveler.navigation

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.warp.WarpPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 跃迁面板**唯一那条进度条**的读数锁（BUG-0110）。
 *
 * ## 为什么要单测
 *
 * "哪一相位该出现哪种颜色的条"是纯数据判断，但一旦写错，表现是**模拟器里看不到条**
 * —— 那种失败靠截图很难分辨（可能是被裁掉、也可能是没数据）。锁在 JVM 上，
 * 面板挪位置 / 改字号都不会再把类型弄丢。
 *
 * 覆盖四件事：类型对不对（颜色）、进度值夹没夹、"两种读数同时存在时谁优先"，
 * 以及标签在两种界面语言下都出得来（2026-11-23 起标签从数据类挪到 `ReadoutTexts`）。
 */
class WarpProgressReadoutTest {

    /** 造一份只关心跃迁字段的快照；其它字段用最小合法值。 */
    private fun telemetry(
        phase: WarpPhase = WarpPhase.IDLE,
        chargeProgress: Float = 0f,
        countdownSeconds: Double? = null,
    ): FlightTelemetry =
        FlightTelemetry(
            speedKmPerSecond = 0.0,
            forwardSpeedKmPerSecond = 0.0,
            throttle = 0f,
            throttleLeverPosition = ThrottleLever.ZERO_SPEED_POSITION,
            tier = ThrottleTier.SUBLIGHT,
            odometerMeters = 0.0,
            targetDescription = null,
            isStationary = true,
            warpPhase = phase,
            warpChargeProgress = chargeProgress,
            warpCountdownSeconds = countdownSeconds,
        )

    /** 充能中：橙条，读数按百分比。 */
    @Test
    fun `充能阶段给充能条`() {
        val snapshot = telemetry(phase = WarpPhase.CHARGING, chargeProgress = 0.5f)
        val readout = snapshot.warpProgressReadout
        requireNotNull(readout) { "充能中必须有进度条" }
        assertEquals(WarpProgressKind.CHARGE, readout.kind)
        assertEquals(0.5f, readout.fraction, 1e-6f)
        assertEquals("充能 50%", snapshot.warpProgressLabel(ReadoutTexts.Chinese))
        assertEquals("Charge 50%", snapshot.warpProgressLabel(ReadoutTexts.English))
    }

    /** 10 s 跳出窗口：青条，条越满越接近窗口结束。 */
    @Test
    fun `跳出窗口给倒计时条`() {
        val snapshot = telemetry(phase = WarpPhase.TRANSIT, countdownSeconds = 5.0)
        val readout = snapshot.warpProgressReadout
        requireNotNull(readout) { "窗口内必须有进度条" }
        assertEquals(WarpProgressKind.EXIT_WINDOW, readout.kind)
        assertEquals(0.5f, readout.fraction, 1e-6f)
        assertEquals("跳出窗口 5.0 s", snapshot.warpProgressLabel(ReadoutTexts.Chinese))
        assertEquals("Exit window 5.0 s", snapshot.warpProgressLabel(ReadoutTexts.English))
    }

    /** 两种读数同时存在时窗口优先：不允许出现两条条 / 类型抖动。 */
    @Test
    fun `窗口优先于充能`() {
        val readout =
            telemetry(
                phase = WarpPhase.CHARGING,
                chargeProgress = 0.2f,
                countdownSeconds = 2.5,
            ).warpProgressReadout
        requireNotNull(readout)
        assertEquals(WarpProgressKind.EXIT_WINDOW, readout.kind)
        assertEquals(0.75f, readout.fraction, 1e-6f)
    }

    /** 进度值必须夹在 0..1：窗口刚开时是 0，结束时是 1，越界数据不该画到条外。 */
    @Test
    fun `进度值夹在零到一之间`() {
        val full = telemetry(phase = WarpPhase.TRANSIT, countdownSeconds = 0.0).warpProgressReadout
        requireNotNull(full)
        assertEquals(1f, full.fraction, 1e-6f)

        val beyond = telemetry(phase = WarpPhase.TRANSIT, countdownSeconds = 12.0).warpProgressReadout
        requireNotNull(beyond)
        assertEquals(0f, beyond.fraction, 1e-6f)

        val charging = telemetry(phase = WarpPhase.CHARGING, chargeProgress = 1.4f).warpProgressReadout
        requireNotNull(charging)
        assertEquals(1f, charging.fraction, 1e-6f)
    }

    /** 待机 / 跃迁途中没有窗口 / 已抵达：都不画条（槽位留空，但高度仍占着）。 */
    @Test
    fun `没有进度时不画条`() {
        assertNull(telemetry(phase = WarpPhase.IDLE).warpProgressReadout)
        assertNull(telemetry(phase = WarpPhase.TRANSIT).warpProgressReadout)
        assertNull(telemetry(phase = WarpPhase.ARRIVED).warpProgressReadout)
        assertNull(telemetry(phase = WarpPhase.MISSED).warpProgressReadout)
    }
}

