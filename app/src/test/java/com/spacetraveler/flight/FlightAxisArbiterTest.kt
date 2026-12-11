package com.spacetraveler.flight

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模拟轴**来源仲裁**的口径锁（2026-12-09 审查 R1 / R2 的结构性修复）。
 *
 * ## 为什么要这一层
 *
 * 以前同一条轴只有一个值，谁最后写谁赢：手握着实体杆时另一路（平板 / 自动驾驶）写同一轴，
 * 杆模型就会在手下跳走；而"手松开不写"又让最后的杆位永久留在飞行控制里。
 *
 * 现在每个来源各持一份意图，[FlightInputState.axis] 取优先级最高的一份。
 * 这里锁三件事：
 * 1. 优先级顺序就是设计里写的那一条（手 > 平板轮盘 > 平板滑条 > 自动 > 调试）；
 * 2. **让出**（release）会落到下一个来源，**写 0** 不会；
 * 3. `releaseAxes` / `releaseSource` 的作用范围不串。
 */
class FlightAxisArbiterTest {

    @Test
    fun `来源优先级从高到低与设计一致`() {
        assertEquals(
            listOf("MANUAL", "TABLET_PAD", "TABLET_SLIDER", "AUTOPILOT", "DEBUG"),
            FlightAxisSource.byPriority.map { it.name },
        )
    }

    @Test
    fun `手压住同一轴的平板`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.PITCH, 0.4f)
        input.setAxis(FlightAxisSource.MANUAL, FlightAxis.PITCH, 0.8f)
        assertEquals("手优先", 0.8f, input.axis(FlightAxis.PITCH), 1e-6f)

        input.releaseSource(FlightAxisSource.MANUAL)
        assertEquals("手让出后落到平板", 0.4f, input.axis(FlightAxis.PITCH), 1e-6f)

        input.releaseSource(FlightAxisSource.TABLET_PAD)
        assertEquals("都让出就是 0", 0f, input.axis(FlightAxis.PITCH), 1e-6f)
    }

    @Test
    fun `写 0 是持有而不是让出`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.AUTOPILOT, FlightAxis.ROLL, 0.6f)
        input.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.ROLL, 0f)
        assertEquals("优先级更高的来源写 0，就是要求停在 0", 0f, input.axis(FlightAxis.ROLL), 1e-6f)

        input.releaseAxis(FlightAxisSource.TABLET_PAD, FlightAxis.ROLL)
        assertEquals("让出后自动控制接上", 0.6f, input.axis(FlightAxis.ROLL), 1e-6f)
    }

    @Test
    fun `调试摆位低于自动控制`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.DEBUG, FlightAxis.YAW, 1f)
        input.setAxis(FlightAxisSource.AUTOPILOT, FlightAxis.YAW, 0.5f)
        assertEquals("航线在跑时自动优先", 0.5f, input.axis(FlightAxis.YAW), 1e-6f)

        input.releaseSource(FlightAxisSource.AUTOPILOT)
        assertEquals("航线停了调试摆位才生效", 1f, input.axis(FlightAxis.YAW), 1e-6f)
    }

    @Test
    fun `releaseAxes 只让出列出的轴`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.PITCH, 0.3f)
        input.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, 0.7f)
        input.releaseAxes(FlightAxisSource.TABLET_PAD, FlightAxis.YAW)
        assertEquals("让出的那一条回 0", 0f, input.axis(FlightAxis.YAW), 1e-6f)
        assertEquals("没让出的那条不动", 0.3f, input.axis(FlightAxis.PITCH), 1e-6f)
    }

    @Test
    fun `releaseSource 不碰其它来源`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.MANUAL, FlightAxis.PITCH, 0.9f)
        input.setAxis(FlightAxisSource.TABLET_SLIDER, FlightAxis.ROLL, 0.5f)
        input.releaseSource(FlightAxisSource.MANUAL)
        assertEquals(0f, input.axis(FlightAxis.PITCH), 1e-6f)
        assertEquals(0.5f, input.axis(FlightAxis.ROLL), 1e-6f)
    }

    @Test
    fun `快照与显示读数同源`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.PITCH, 0.25f)
        input.setAxis(FlightAxisSource.MANUAL, FlightAxis.PITCH, 0.5f)
        assertEquals("显示件读到的必须就是动力学用的那一份", 0.5f, input.snapshot().pitch, 1e-6f)
        input.releaseSource(FlightAxisSource.MANUAL)
        assertEquals(0.25f, input.snapshot().pitch, 1e-6f)
    }

    @Test
    fun `全停清掉所有来源`() {
        val input = FlightInputState()
        input.setAxis(FlightAxisSource.MANUAL, FlightAxis.ROLL, 1f)
        input.setAxis(FlightAxisSource.AUTOPILOT, FlightAxis.YAW, 1f)
        input.releaseAll()
        assertEquals(0f, input.axis(FlightAxis.ROLL), 0f)
        assertEquals(0f, input.axis(FlightAxis.YAW), 0f)
    }

    /**
     * 记录型替身：只区分两件事 —— 这条轴**被写入了意图**，还是**被让出了**。
     *
     * [FlightControl] 的其余成员都有默认实现，所以这里只覆盖关心的几条。
     */
    private class AxisRecorder : FlightControl {
        /** 写上来的意图：轴 → 值（被让出时移除）。 */
        val intents = HashMap<FlightAxis, Float>()

        /** 让出次数（按轴计）。 */
        val released = ArrayList<FlightAxis>()

        override fun press(operation: FlightOperation) {}

        override fun release(operation: FlightOperation) {}

        override fun releaseAll() {
            intents.clear()
        }

        override fun setAxis(axis: FlightAxis, value: Float) {
            intents[axis] = value
        }

        override fun setAxis(source: FlightAxisSource, axis: FlightAxis, value: Float) {
            intents[axis] = value
        }

        override fun releaseAxis(source: FlightAxisSource, axis: FlightAxis) {
            intents.remove(axis)
            released.add(axis)
        }

        override fun releaseSource(source: FlightAxisSource) {
            intents.clear()
        }

        override fun setThrottle(fraction: Float) {}

        override fun setThrottleLever(position: Float) {}

        override fun axis(axis: FlightAxis): Float = intents[axis] ?: 0f

        override fun throttleLever(): Float = 0.5f

        override fun tier(): ThrottleTier = ThrottleTier.SUBLIGHT
    }

    @Test
    fun `归零入口把 0 落成让出而不是写意图`() {
        val control = AxisRecorder()
        control.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, 0.6f)

        val held = control.setAxisOrRelease(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, 0f)

        assertFalse("0 不是意图", held)
        assertEquals("必须走 releaseAxis", listOf(FlightAxis.YAW), control.released)
        assertNull("不许留下一条 0 意图（否则会压住自动驾驶，BUG-0347）", control.intents[FlightAxis.YAW])
    }

    @Test
    fun `归零入口对非零值仍写意图`() {
        val control = AxisRecorder()

        val held = control.setAxisOrRelease(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, -0.4f)

        assertTrue(held)
        assertEquals(-0.4f, control.intents[FlightAxis.YAW]!!, 1e-6f)
        assertTrue("非零不该让出", control.released.isEmpty())
    }

    @Test
    fun `负零也按让出处理`() {
        val control = AxisRecorder()
        control.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, 0.2f)

        val held = control.setAxisOrRelease(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, -0f)

        assertFalse("-0f 与 0f 是同一个「归零」语义", held)
        assertNull(control.intents[FlightAxis.YAW])
    }
}
