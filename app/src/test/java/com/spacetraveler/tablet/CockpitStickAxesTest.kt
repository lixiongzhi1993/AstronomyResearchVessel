package com.spacetraveler.tablet

import com.spacetraveler.cockpit.CockpitStickChannels
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightAxisSource
import com.spacetraveler.flight.FlightControl
import com.spacetraveler.flight.FlightOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 实体摇杆五轴的**写入 / 让出**口径锁（2026-12-09 审查 R1）。
 *
 * 缺陷形态：手推着杆时收起驾驶组件，`advanceCockpit` 早退，五个轴停在最后的值上，
 * 船一直按那个杆位转 / 平移。修法是把「写入」与「让出」做成一对，
 * 让出用 `releaseSource`（不是写 0 —— 写 0 会压住平板与自动驾驶）。
 */
class CockpitStickAxesTest {

    /** 记录型替身：只关心"写了哪些轴、什么来源、让出了几次"。 */
    private class Recorder : FlightControl {
        val axes = HashMap<FlightAxis, Pair<FlightAxisSource, Float>>()
        var releases = 0
        var manualInputs = 0

        override fun press(operation: FlightOperation) {}

        override fun release(operation: FlightOperation) {}

        override fun releaseAll() {}

        override fun setAxis(axis: FlightAxis, value: Float) {
            setAxis(FlightAxisSource.MANUAL, axis, value)
        }

        override fun setAxis(source: FlightAxisSource, axis: FlightAxis, value: Float) {
            axes[axis] = source to value
        }

        override fun releaseSource(source: FlightAxisSource) {
            releases += 1
        }

        override fun setThrottle(fraction: Float) {}

        override fun setThrottleLever(position: Float) {}

        override fun axis(axis: FlightAxis): Float = axes[axis]?.second ?: 0f

        override fun throttleLever(): Float = 0.5f

        override fun tier(): ThrottleTier = ThrottleTier.SUBLIGHT

        override fun noteManualInput() {
            manualInputs += 1
        }
    }

    private fun channels(pitch: Float, yaw: Float) =
        CockpitStickChannels(pitch = pitch, yaw = yaw)

    @Test
    fun `手在杆上按 MANUAL 写五轴并记一次手动输入`() {
        val control = Recorder()
        val writer = CockpitStickAxes()
        writer.write(control, channels(pitch = 0.6f, yaw = -0.4f))

        assertEquals(5, control.axes.size)
        assertEquals(FlightAxisSource.MANUAL to 0.6f, control.axes[FlightAxis.PITCH])
        assertEquals(FlightAxisSource.MANUAL to -0.4f, control.axes[FlightAxis.YAW])
        assertEquals(FlightAxisSource.MANUAL to 0f, control.axes[FlightAxis.STRAFE_VERTICAL])
        assertEquals("推杆算玩家亲手输入", 1, control.manualInputs)
        assertEquals("没有松手就不该让出", 0, control.releases)
    }

    @Test
    fun `手不在杆上让出 MANUAL 且只让出一次`() {
        val control = Recorder()
        val writer = CockpitStickAxes()
        writer.write(control, channels(pitch = 0.6f, yaw = 0f))
        writer.write(control, null)
        writer.write(control, null)

        assertEquals("重复让出必须幂等（否则每帧都发一次 releaseSource）", 1, control.releases)
    }

    @Test
    fun `没写过就不让出`() {
        val control = Recorder()
        CockpitStickAxes().release(control)
        assertEquals("没持有过任何轴，让出应当是空操作", 0, control.releases)
    }

    @Test
    fun `控制为空也不崩`() {
        val writer = CockpitStickAxes()
        writer.write(null, channels(pitch = 1f, yaw = 1f))
        writer.release(null)
        assertTrue(true)
    }
}
