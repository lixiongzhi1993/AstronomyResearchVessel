package com.spacetraveler.telescope.adapter

import android.util.Log
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.telescope.TelescopeHand
import com.spacetraveler.telescope.TelescopeHandPose
import com.spacetraveler.telescope.TelescopeGrabShells
import com.spacetraveler.telescope.TelescopeInstallation
import com.spacetraveler.telescope.TelescopeMountAngles
import com.spacetraveler.telescope.TelescopeTubeGrab
import com.spacetraveler.telescope.TelescopeTubeGrip
import com.spacetraveler.telescope.TelescopeTubeTurn
import java.util.Locale

/**
 * 镜筒的**握持接线**：把手柄位姿喂给 [TelescopeTubeGrip]，返回本帧该摆到的角度。
 *
 * ## 与握屏的关系
 *
 * 两个握持共用同一个按键。仲裁在 `TelescopeAssemblyRig` 里：先看手离屏幕够不够近，
 * 不够再试镜筒。本类只负责"这只手是否在镜筒旁"与"握住后怎么转"。
 *
 * ## 松手锁定
 *
 * `HOLDING` → 松握持 / 手丢帧超过 [HAND_LOST_GRACE_SECONDS] → `IDLE`。
 * **不回位、不缓动**：镜筒停在最后写入的角度（用户 2026-12-02 原话「松开握持键即停止
 * 望远镜转向，锁定当前角度」）。
 *
 * ## 模拟器边界
 *
 * 模拟器只给一条**静态**右手位姿、且不派发握持事件（KB 05 C37），所以产品握筒在模拟器上
 * 只能验"没有输入时不动"；转动手感由调试指令 `telescope tube grab/turn/release` 注入，
 * 走的是同一条 [TelescopeTubeGrip.turn]。
 *
 * @param installation 安装结果（装配根位姿 / 缩放）
 */
class TelescopeTubeGripRig(private val installation: TelescopeInstallation) {

    /** 握持状态（两态）。 */
    enum class State { IDLE, HOLDING }

    /** 当前状态。 */
    var state: State = State.IDLE
        private set

    /** 抓筒的是哪只手；`IDLE` 时为 `null`。 */
    var grabbedHand: TelescopeHand? = null
        private set

    /** 抓取起点；`IDLE` 时为 `null`。 */
    private var grab: TelescopeTubeGrab? = null

    /** 最近一帧的转向结果（读数用）。 */
    var lastTurn: TelescopeTubeTurn? = null
        private set

    /** 已写关节的帧数。 */
    var writeFrames: Int = 0
        private set

    /** 当前握持是调试注入的（忽略"松开握持"）。 */
    var debugHoldActive: Boolean = false
        private set

    /** 手部追踪丢帧累计（秒）。 */
    private var handLostSeconds: Double = 0.0

    /**
     * 尝试握住镜筒。
     *
     * @param hand 手部位姿（Stage；[TelescopeHandPose.gripHeld] 必须按住）
     * @param angles 当前镜筒指向（装配根坐标）
     * @return `true` = 本帧进入握持态
     */
    fun tryBegin(hand: TelescopeHandPose, angles: TelescopeMountAngles): Boolean {
        if (state == State.HOLDING) return false
        if (!hand.gripHeld) return false
        if (!TelescopeTubeGrip.isUsable(hand.rotation)) return false

        val gapM =
            TelescopeTubeGrip.distanceToTubeM(
                handPositionStage = hand.positionM,
                assemblyPositionM = installation.assemblyPositionM,
                assemblyRotation = installation.assemblyRotation,
                scale = installation.scale,
                angles = angles,
            )
        if (gapM > TelescopeGrabShells.REACH_M) return false

        grab = TelescopeTubeGrip.begin(hand.hand, hand.rotation, angles)
        state = State.HOLDING
        grabbedHand = hand.hand
        handLostSeconds = 0.0
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "TELESCOPE-TUBE: 握住镜筒 手=%s 离筒面=%.3fm 起点=%s",
                hand.hand,
                gapM,
                angles.describe(),
            ),
        )
        return true
    }

    /**
     * 推进一帧握持。
     *
     * @param deltaSeconds 帧间隔（秒）
     * @param hand 本帧手部位姿；`null` = 追踪丢帧
     * @param thetaMaxDegrees 指向锥半角（度）
     * @return 本帧应摆到的角度；没在握持 / 没写时 `null`
     */
    fun update(
        deltaSeconds: Double,
        hand: TelescopeHandPose?,
        thetaMaxDegrees: Double,
    ): TelescopeTubeTurn? {
        if (state != State.HOLDING) return null
        val currentGrab = grab ?: run {
            release("抓取起点丢失")
            return null
        }
        // 调试握筒期间忽略真实手：模拟器只给一条静态右手位姿（KB 05 C37），
        // 让它参与会让每帧都按"静态手相对调试起点"重算，转角直接跳到指向锥边缘。
        if (debugHoldActive) {
            handLostSeconds = 0.0
            return null
        }
        if (hand != null && !hand.gripHeld) {
            release("松开握持")
            return null
        }
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0
        if (hand == null) {
            handLostSeconds += dt
            if (handLostSeconds >= HAND_LOST_GRACE_SECONDS) release("手部追踪丢帧")
            return null
        }
        handLostSeconds = 0.0
        if (!TelescopeTubeGrip.isUsable(hand.rotation)) return null

        val turn = TelescopeTubeGrip.turn(
            grab = currentGrab,
            handRotationStage = hand.rotation,
            assemblyRotation = installation.assemblyRotation,
            apertureThetaMaxDegrees = thetaMaxDegrees,
        )
        lastTurn = turn
        writeFrames++
        return turn
    }

    /** 松手：停在当前角度（不回位）。 */
    fun release(reason: String = "手动松开") {
        if (state == State.IDLE) {
            debugHoldActive = false
            return
        }
        state = State.IDLE
        grab = null
        grabbedHand = null
        handLostSeconds = 0.0
        debugHoldActive = false
        lastTurn?.let { Log.i(TAG, "TELESCOPE-TUBE: $reason ${it.describe()}（锁定）") }
            ?: Log.i(TAG, "TELESCOPE-TUBE: $reason（锁定）")
    }

    /**
     * 调试注入：在装配根坐标里把"手"放到镜筒旁并握住。
     *
     * @param handPositionAssemblyM 手的位置（装配根坐标，米）
     * @param handRotation 手的姿态（手局部 → 装配根）
     * @param angles 当前镜筒指向
     * @return 是否进入握持态
     */
    fun debugGrab(
        handPositionAssemblyM: DoubleVec3,
        handRotation: DoubleQuat = DoubleQuat.IDENTITY,
        angles: TelescopeMountAngles,
    ): Boolean {
        if (state == State.HOLDING) release("调试重新抓取")
        val scale = if (installation.scale.isFinite() && installation.scale > 0.0) installation.scale else 1.0
        val positionStage =
            installation.assemblyPositionM + installation.assemblyRotation.rotate(handPositionAssemblyM * scale)
        val rotationStage = (installation.assemblyRotation * handRotation).normalized()
        grab = TelescopeTubeGrip.begin(TelescopeHand.RIGHT, rotationStage, angles)
        state = State.HOLDING
        grabbedHand = TelescopeHand.RIGHT
        debugHoldActive = true
        handLostSeconds = 0.0
        Log.i(TAG, "TELESCOPE-TUBE: 调试握筒 手=${handPositionAssemblyM.describe()} 起点=${angles.describe()}")
        return true
    }

    /**
     * 调试注入：把"手"从抓取姿态再转一个相对旋转（装配根坐标）。
     *
     * @param deltaRotation 相对抓取瞬间的旋转增量（装配根坐标）
     * @param angles 当前镜筒指向（只在重新抓取时用到；握持中由 [grab] 的起点算）
     * @param thetaMaxDegrees 指向锥半角（度）
     * @return 本帧结果；没在握持时 `null`
     */
    fun debugTurn(
        deltaRotation: DoubleQuat,
        angles: TelescopeMountAngles,
        thetaMaxDegrees: Double,
    ): TelescopeTubeTurn? {
        val currentGrab = grab ?: return null
        val deltaStage =
            (installation.assemblyRotation * deltaRotation * installation.assemblyRotation.conjugate()).normalized()
        val handRotationStage = (deltaStage * currentGrab.handRotationStage).normalized()
        val turn = TelescopeTubeGrip.turn(
            grab = currentGrab,
            handRotationStage = handRotationStage,
            assemblyRotation = installation.assemblyRotation,
            apertureThetaMaxDegrees = thetaMaxDegrees,
        )
        lastTurn = turn
        writeFrames++
        return turn
    }

    /** 一行状态（`telescope status`）。 */
    fun describe(): String {
        val turn = lastTurn
        return String.format(
            Locale.US,
            "镜筒 %s%s 写入=%d帧%s",
            state,
            grabbedHand?.let { " 手=$it" } ?: "",
            writeFrames,
            if (turn != null) " ${turn.describe()}" else "",
        )
    }

    companion object {

        /** 日志标签。 */
        private const val TAG = "ST-TELESCOPE-TUBE"

        /** 手部追踪丢帧的宽限（秒）：与握屏同一口径（0.15 s）。 */
        const val HAND_LOST_GRACE_SECONDS: Double = 0.15
    }
}
