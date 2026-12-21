package com.spacetraveler.tablet

import com.spacetraveler.cockpit.CockpitStickChannels
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightAxisSource
import com.spacetraveler.flight.FlightControl

/**
 * 实体摇杆五轴的**唯一写入者**（2026-12-09 审查 R1 / R2）。
 *
 * 两件事必须成对发生，所以收在一个句柄里，免得各个调用点各写一半：
 *
 * 1. 手在推杆：按 [FlightAxisSource.MANUAL] 写五条轴，并记 `noteManualInput()`；
 * 2. 手不在杆上（松手 / 收起驾驶组件 / 关掉 perf 模块 / 装配未就绪）：
 *    把 MANUAL 源**整个让出去**。
 *
 * ## 为什么让出而不是写 0
 *
 * 写 0 是"我要这一轴停在 0"，会压住优先级更低的来源（平板 `TABLET_*`、自动驾驶
 * `AUTOPILOT`、调试 `DEBUG`）。旧实现"手松开就不写"，于是最后一条杆位永久留在
 * 飞行控制里 —— 收起驾驶组件后船会一直按那个杆位转 / 平移（审查 R1）。
 *
 * ## 线程
 *
 * 只在主线程的帧循环里用（`PortholeEditorHost.advanceCockpit`），不持有协程。
 */
class CockpitStickAxes {

    /** 上一次是否把五轴写进过控制（决定"让出"要不要真的做）。 */
    private var held = false

    /**
     * 本帧写一次五轴。
     *
     * @param control 飞行控制；`null` 时只清本地标记
     * @param channels 本帧五通道；`null` = 手不在杆上，等价于 [release]
     */
    fun write(control: FlightControl?, channels: CockpitStickChannels?) {
        if (channels == null) {
            release(control)
            return
        }
        control?.setAxis(FlightAxisSource.MANUAL, FlightAxis.PITCH, channels.pitch)
        control?.setAxis(FlightAxisSource.MANUAL, FlightAxis.YAW, channels.yaw)
        control?.setAxis(FlightAxisSource.MANUAL, FlightAxis.ROLL, channels.roll)
        control?.setAxis(FlightAxisSource.MANUAL, FlightAxis.STRAFE_HORIZONTAL, channels.strafeRight)
        control?.setAxis(FlightAxisSource.MANUAL, FlightAxis.STRAFE_VERTICAL, channels.strafeUp)
        // 手在推杆 = 玩家亲手输入（与平板轮盘同一条口径）：航线运行中据此退出自动驾驶。
        control?.noteManualInput()
        held = true
    }

    /**
     * 让出 MANUAL 源（幂等）。
     *
     * @param control 飞行控制；`null` 时只清本地标记
     */
    fun release(control: FlightControl?) {
        if (!held) return
        control?.releaseSource(FlightAxisSource.MANUAL)
        held = false
    }
}
