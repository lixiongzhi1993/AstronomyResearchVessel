package com.spacetraveler.locomotion.adapter

import android.util.Log
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider

/**
 * 右手柄**摇杆轴**的适配层（唯一 import `com.pico.spatial.tracking.controller.*` 的地方）。
 *
 * ## 为什么需要它
 *
 * `locomotion` 的摇杆走一直只有调试通道（`avatar stick <0…1>`）：模拟器不派发手柄轴
 * （KB 05 C15），真机输入一直没有接。2026-11-24 用户明确要求"玩家使用右 VR 手柄摇杆前推"，
 * 于是这一层只做一件事：**把最新一次摇杆回调的原始 `x / y` 交出来**。
 * 死区、方向解算、落点、行走全部留在纯函数与领域层（`ThumbstickSteering` / `Holoport`）。
 *
 * ## 平台事实（档位：`未验证`，不要在文档里写成已验证）
 *
 * | 项 | 现状 |
 * | --- | --- |
 * | `ControllerActionData.right.thumbstickValue` 字段存在 | `javap` 已核对（`tracking-6.2.8.aar`） |
 * | 回调里带摇杆读数 | **未验证**（模拟器没有摇杆；真机未实测） |
 * | `x / y` 的正负方向 | **未验证**，符号只在 `ThumbstickSteering.FORWARD_SIGN` 一处 |
 * | 回调频率（变化时 / 每帧） | **未验证**。所以这里**不做超时清零**：只保存最后一个读数 |
 *
 * ## 线程
 *
 * 回调在 SDK 线程，字段是 `@Volatile`；主线程每帧读一次。**不在回调里做业务**，
 * 也不回调业务（单一所有者，见 `modular-decoupling.mdc` §三）。
 */
class ThumbstickInput {

    /** 平台的手柄追踪提供者。只在 [start] 成功后读数据。 */
    private val provider = ControllerTrackingProvider()

    /** 是否已启动；[stop] 之后置回 false，可重复启动。 */
    private var started = false

    /**
     * 最近一次摇杆读数。
     *
     * @param x 摇杆 X（右为正，无单位）
     * @param y 摇杆 Y（见 `ThumbstickSteering.FORWARD_SIGN`）
     */
    data class Reading(val x: Float, val y: Float)

    @Volatile private var stickX: Float = 0f

    @Volatile private var stickY: Float = 0f

    /** 是否收到过任何一次摇杆读数（= 这个输入源有摇杆能力）。 */
    @Volatile private var signalSeen: Boolean = false

    /** 最近一次摇杆事件的时刻（`System.nanoTime()`，秒）；`0` = 还没收到过。 */
    @Volatile private var lastEventAtSeconds: Double = 0.0

    /** 一次性日志标记：只记第一帧读数，避免逐帧刷屏。 */
    @Volatile private var loggedFirstSignal: Boolean = false

    /** 摇杆动作监听器；[stop] 时要用同一个实例摘掉。 */
    private val actionListener =
        object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                val right = data.right ?: return
                val stick = right.thumbstickValue ?: return
                val x = stick.x
                val y = stick.y
                if (!x.isFinite() || !y.isFinite()) return
                stickX = x
                stickY = y
                lastEventAtSeconds = System.nanoTime() * NANOS_TO_SECONDS
                signalSeen = true
                if (!loggedFirstSignal) {
                    loggedFirstSignal = true
                    Log.i(
                        TAG_THUMBSTICK,
                        "THUMBSTICK: 收到右手摇杆 x=${"%.2f".format(x)} y=${"%.2f".format(y)}（原始读数）",
                    )
                }
            }
        }

    /**
     * 启动手柄追踪并注册摇杆监听。
     *
     * @return 是否启动成功；失败时 [current] 恒为 `null`（摇杆走退回"没推杆"）
     */
    fun start(): Boolean {
        if (started) return true
        return runCatching {
                Log.i(TAG_THUMBSTICK, "THUMBSTICK: supportState=${provider.supportState}")
                val result = provider.start()
                started = true
                provider.addControllerActionListener(actionListener)
                Log.i(TAG_THUMBSTICK, "THUMBSTICK: start=$result state=${provider.state}")
                true
            }
            .onFailure {
                Log.w(TAG_THUMBSTICK, "THUMBSTICK: 启动失败 -> ${it.javaClass.name}: ${it.message}")
            }
            .getOrDefault(false)
    }

    /**
     * 当前摇杆读数。
     *
     * @return 最近一次回调的 `x / y`；没启动 / 从没收到过读数时返回 `null`
     *   （调用方按"摇杆在中心"处理，而不是当成"玩家推满了"）
     */
    fun current(): Reading? {
        if (!started) return null
        if (!signalSeen) return null
        return Reading(x = stickX, y = stickY)
    }

    /** 这个输入源是否**真的**收到过摇杆读数（`avatar status` 用它区分"归零"与"没有这个输入"）。 */
    fun hasSignal(): Boolean = started && signalSeen

    /** 最近一次读到的原始分量（给 `avatar status`；没有信号时是 `null`）。 */
    fun lastRaw(): Reading? = if (hasSignal()) Reading(stickX, stickY) else null

    /**
     * 距最近一次摇杆事件的时间（秒）；`null` = 还没有过事件。
     *
     * 只用于读数与排查（"推了没反应"是没事件还是方向错了），**不**用来清零：
     * 回调到底是"变化时发"还是"每帧发"没有验证，按超时清零会把"按住不放"变成松杆。
     */
    fun secondsSinceLastEvent(): Double? {
        if (!signalSeen) return null
        return System.nanoTime() * NANOS_TO_SECONDS - lastEventAtSeconds
    }

    /** 停止追踪。**幂等**；不调用会一直占着追踪会话。 */
    fun stop() {
        if (!started) return
        started = false
        runCatching { provider.removeControllerActionListener(actionListener) }
        runCatching { provider.stop() }
            .onFailure { Log.w(TAG_THUMBSTICK, "THUMBSTICK: 停止失败 -> ${it.message}") }
    }
}

/** 纳秒 → 秒。 */
private const val NANOS_TO_SECONDS = 1e-9

/** 日志标签（与项目其它模块同一串）。 */
private const val TAG_THUMBSTICK = "SpaceTraveler"
