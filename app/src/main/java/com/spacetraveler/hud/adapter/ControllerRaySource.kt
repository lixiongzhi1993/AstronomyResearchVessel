package com.spacetraveler.hud.adapter

import android.util.Log
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.rotateVector
import com.spacetraveler.platform.toVec3

/**
 * 手柄射线的**适配层**（唯一 import `com.pico.spatial.tracking.controller.*` 的地方）。
 *
 * ## 为什么需要它
 *
 * 用户 2026-11-03：「面板需要增加手柄点击交互」。注视（头朝向）与手柄射线都是
 * "一条指向"，命中判定只认 [HudPointer]（见 `hud/HudDeckInput.kt`），
 * 所以这里只做一件事：**把右手柄的位姿翻译成一条射线**，业务侧不碰 SDK。
 *
 * ## 平台事实（不要当成已验证）
 *
 * | 项 | 实测/文档 | 档位 |
 * | --- | --- | --- |
 * | `ControllerTrackingProvider()` 可构造、`start()` 成功 | KB 06 §6（模拟器） | 模拟器已验证 |
 * | `latestData.left` 有值 | 模拟器恒为 `null`（KB C15） | 模拟器已验证（为 null） |
 * | `latestData.right` 有值 | 模拟器给的是**静态占位位姿**（KB C37），角度固定、不随输入变化 | 模拟器已验证 |
 * | 扳机事件在 `right` 非空时是否有载荷 | 未测 | **未验证** |
 * | 真机上右手柄位姿 / 扳机可用 | 未实测 | **未验证** |
 *
 * 所以模拟器里这个适配层**会**返回一条射线，但方向永远指向同一个方位（≈ +38° / −12°）：
 * 「手柄优先」的产品逻辑在其中会一直压过注视，验注视要走 `hud pointer gaze` 调试开关。
 * 真机拿不到位姿时才退回注视（这条 `null` 分支模拟器走不到，只能单测）。
 *
 * ## 坐标系
 *
 * 手柄 `position` 按 Stage 坐标（米）解释；`rotation` 是"手柄局部 → 世界"的四元数，
 * 局部 **−Z** 是射线方向（与头显同一约定，见 `HmdPoseSource`）。
 *
 * ## 扳机与握持
 *
 * 扳机按下会被记成一次"待消费的点击"（[consumeTriggerClick]），由组合根每帧取一次。
 * 握持键的**按下 / 松开**各记一次"待消费的边沿"（[consumeGripEdge]），同样由组合根消费。
 * 为什么不在适配层直接触发业务：回调线程不确定，业务状态只在帧循环里改（单一所有者）。
 *
 * 握持的语义（BUG-0022）：中央球是"把手"，**按住握持才拖、松开握持就放手**。
 * 在握持边沿到达之前 [gripHeld] 恒为 `false`，业务侧必须把"从没收到过握持事件"
 * 当成"这个输入源没有握持能力"（模拟器就是这种情况，KB 05 C37），
 * 否则"松握持 = 放手"会在第一帧就把每一次抓取都放掉。
 */
class ControllerRaySource {

    /** 平台的手柄追踪提供者。只在 [start] 成功后读数据。 */
    private val provider = ControllerTrackingProvider()

    /** 是否已启动；`stop()` 之后置回 false，可重复启动。 */
    private var started = false

    /** 是否打过"首次拿到手柄位姿"的日志（只打一次，避免逐帧刷屏）。 */
    private var loggedFirstPose = false

    /** 扳机是否处于"按下未消费"状态；由回调写、由 [consumeTriggerClick] 读并清。 */
    @Volatile private var triggerClickPending = false

    /**
     * 握持键当前是否按住；由回调写、由 [gripHeld] 读。
     *
     * 只在**收到过握持事件之后**才有意义（见 [gripSignalSeen]）：模拟器根本不派发握持事件，
     * 此时它恒为 `false`，业务侧必须读 [gripSignalSeen] 来区分"没按住"与"没有这个输入"。
     */
    @Volatile private var gripHeldNow = false

    /** 是否收到过任何一次握持事件（= 这个输入源有握持能力）。 */
    @Volatile private var gripSignalSeen = false

    /** 扳机动作监听器；`stop()` 时要用同一个实例摘掉。 */
    private val actionListener =
        object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                val right = data.right
                if (right?.triggerPressed == true) triggerClickPending = true
                // 握持是"按住才拖"的会话开关（BUG-0022）：按下与松开都要记，不能只记按下
                right?.let { action ->
                    gripHeldNow = action.gripPressed
                    gripSignalSeen = true
                }
            }
        }

    /**
     * 启动手柄追踪。
     *
     * @return 是否启动成功；失败时 [currentRay] 恒为 `null`（调用方退回注视）
     */
    fun start(): Boolean {
        if (started) return true
        return runCatching {
                Log.i(TAG_CTRL_RAY, "CTRL-RAY: supportState=${provider.supportState}")
                val result = provider.start()
                started = true
                provider.addControllerActionListener(actionListener)
                Log.i(TAG_CTRL_RAY, "CTRL-RAY: start=$result state=${provider.state}")
                true
            }
            .onFailure { Log.w(TAG_CTRL_RAY, "CTRL-RAY: 启动失败 -> ${it.javaClass.name}: ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 读一次右手柄射线。
     *
     * @return 射线（起点 = 手柄位置、方向 = 手柄前向）；没启动、平台没给数据或位姿退化时返回 `null`。
     *   注意模拟器会返回一条**静态**射线（KB C37），所以"能拿到"不等于"玩家在动"。
     */
    fun currentRay(): HudPointer? {
        if (!started) return null
        val data = runCatching { provider.latestData }.getOrNull() ?: return null
        val pose = data.right ?: return null
        val originM = pose.position.toVec3()
        val directionWorld: Vector3 = rotateVector(pose.rotation, LOCAL_FORWARD)
        val direction = directionWorld.toVec3().normalized()
        if (direction == Vec3.ZERO) return null
        if (!loggedFirstPose) {
            loggedFirstPose = true
            Log.i(
                TAG_CTRL_RAY,
                "CTRL-RAY: 右手 起点=${originM.describe()} 方向=${direction.describe()}（按 Stage 坐标解释）",
            )
        }
        return HudPointer(originM = originM, direction = direction)
    }

    /**
     * 取走一次扳机点击（读后清）。
     *
     * @return 自上次调用以来是否按过扳机
     */
    fun consumeTriggerClick(): Boolean {
        if (!triggerClickPending) return false
        triggerClickPending = false
        return true
    }

    /**
     * 握持键当前是否按住。
     *
     * @return `true` = 按住；没有握持输入（模拟器 / 从未收到握持事件）时恒为 `false`
     */
    fun gripHeld(): Boolean = gripHeldNow

    /**
     * 这个输入源是否**真的**有握持能力（收到过任何一次握持事件）。
     *
     * 分开暴露的理由：`gripHeld() == false` 既可能是"玩家松开了"，也可能是"这个来源
     * 根本没有握持事件"（模拟器，KB 05 C37）。业务侧只有看到 `true` 才允许把
     * "松握持"当成放手信号，否则第一次抓球就会被立刻放掉。
     */
    fun gripSignalSeen(): Boolean = gripSignalSeen

    /** 停止追踪。**幂等**；不调用会一直占着追踪会话。 */
    fun stop() {
        if (!started) return
        started = false
        runCatching { provider.removeControllerActionListener(actionListener) }
        runCatching { provider.stop() }
            .onFailure { Log.w(TAG_CTRL_RAY, "CTRL-RAY: 停止失败 -> ${it.message}") }
    }
}

/** 手柄局部的射线方向（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。 */
private val LOCAL_FORWARD = Vector3(0f, 0f, -1f)

private const val TAG_CTRL_RAY = "SpaceTraveler"
