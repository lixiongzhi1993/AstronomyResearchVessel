package com.spacetraveler.telescope.adapter

import android.util.Log
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeHand
import com.spacetraveler.telescope.TelescopeHandPose
import com.spacetraveler.telescope.TelescopeGrabShells
import com.spacetraveler.telescope.TelescopeInstallation
import com.spacetraveler.telescope.TelescopeScreenGrab
import com.spacetraveler.telescope.TelescopeScreenGrabOffset
import com.spacetraveler.telescope.TelescopeScreenRotations
import java.util.Locale
import kotlin.math.abs

/**
 * 望远镜控制屏的**握持接线**：把一帧手部位姿喂给 [TelescopeScreenGrab]，再把两个关节写进整机。
 *
 * ## 谁说什么语言
 *
 * | 层 | 坐标 / 口径 |
 * | --- | --- |
 * | 输入（手柄 / 手） | **Stage 坐标**（米），旋转是"手局部 → Stage" |
 * | 本类 | 换算到**装配根坐标**（`installation.assemblyRotation` 的逆）后交给纯函数 |
 * | [TelescopeScreenGrab] | 装配根坐标；只返回 `(qA, qW)`，**没有位置** |
 * | [TelescopeMountRig.applyScreen] | 写两个关节的 `TransformComponent.quaternion` |
 *
 * 为什么换算放在这一层：纯函数不认识房间摆放，`installation` 是它唯一可能需要的外部数据；
 * 而"手在 Stage 里"是平台事实，不该漏进领域层（`modular-decoupling.mdc` §一）。
 *
 * ## 状态机（只有两态）
 *
 * `IDLE` → 玩家按住握持键、且手在屏幕 [GRAB_RADIUS_M] 内 → `HOLDING`（记一次刚体偏移）；
 * `HOLDING` → 松握持 / 手丢帧超过 [HAND_LOST_GRACE_SECONDS] → `IDLE`（**保持当前姿态，不回位**）。
 *
 * 其余分支都在方案 §5.9.5 里：第二只手再抓忽略、`W*` 与根部球心重合时保持上一帧方向、
 * 松手零写入。
 *
 * ## 模拟器上的边界
 *
 * 模拟器只给一条**静态**右手位姿（KB C37），所以握屏链路在模拟器上只能验"没有输入时不动"
 * 与调试注入（`telescope grab` 指令走 `debugGrab`）。真机待测。
 *
 * @param mount 整机关节装配（写 `qA` / `qW` 的唯一出口）
 * @param installation 安装结果（提供装配根位姿，做 Stage → 装配根换算）
 */
class TelescopeScreenRig(
    private val mount: TelescopeMountRig,
    private val installation: TelescopeInstallation,
) {

    /** 握持状态。 */
    enum class State { IDLE, HOLDING }

    /**
     * 抓取判据：手到**屏面 OBB** 表面的距离上限（米）。
     *
     * 2026-12-08 起与舱内其它抓握同口径（`grab-interaction.md` §2.1）：
     * 掌心到屏面 ≤ 手球 5.5 cm + 物体侧 1 cm（见 [TelescopeGrabShells.REACH_M]）。
     * 旧实现是"到屏心 0.16 m"，球壳会把屏后 16 cm 的空气也算成贴住。
     */
    private var grabRadiusM: Double = TelescopeGrabShells.REACH_M.toDouble()

    /** 当前状态。 */
    var state: State = State.IDLE
        private set

    /** 抓住屏幕的那只手；`IDLE` 时为 `null`。 */
    var grabbedHand: TelescopeHand? = null
        private set

    /** 抓取瞬间记下的刚体偏移；`IDLE` 时为 `null`。 */
    private var grabOffset: TelescopeScreenGrabOffset? = null

    /** 当前连杆关节旋转 `qA`（相对静止方向）。 */
    var armRotation: DoubleQuat = DoubleQuat.IDENTITY
        private set

    /** 当前腕关节旋转 `qW`。 */
    var wristRotation: DoubleQuat = DoubleQuat.IDENTITY
        private set

    /** 当前连杆方向（装配根坐标）。 */
    var armDirection: DoubleVec3 = TelescopeScreenGrab.REST_DIRECTION
        private set

    /** 最近一帧反解出来的两个角度（日志用）；没在握持时为 `null`。 */
    var lastRotations: TelescopeScreenRotations? = null
        private set

    /** 手部追踪丢帧累计（秒）；超过 [HAND_LOST_GRACE_SECONDS] 才松手。 */
    private var handLostSeconds: Double = 0.0

    /**
     * 当前握持是**调试注入**的（`telescope grab`）：忽略"松开握持"输入。
     *
     * 模拟器不派发握持事件（KB C37），`gripHeld` 恒 `false`。若把"没按住"当成松手，
     * 调试抓取会在下一帧立刻被放掉，握屏链路一行都验不了。所以注入的握持自己管生命周期：
     * 只有 `telescope release` / 本类的 [release] 才结束它。
     */
    var debugHoldActive: Boolean = false
        private set

    /** 已写关节的帧数（调试读数）。 */
    var writeFrames: Int = 0
        private set

    /** 是否曾经成功写过一个关节（`false` = 资产关节缺失，握屏无效）。 */
    var jointsAvailable: Boolean = mount.available
        private set

    /**
     * 尝试开始握持。
     *
     * @param handPoseStage 手部位姿（Stage 坐标；[TelescopeHandPose.gripHeld] 必须是按住）
     * @return `true` = 本帧进入了握持态（日志里已写明手到屏幕的距离）
     */
    fun tryBegin(handPoseStage: TelescopeHandPose): Boolean {
        if (state == State.HOLDING) return false
        if (!handPoseStage.gripHeld) return false
        if (!jointsAvailable) return false

        val local = toAssemblySpace(handPoseStage)
        val gapM = distanceToScreenM(handPoseStage)
        if (gapM > TelescopeGrabShells.REACH_M) return false

        grabOffset =
            TelescopeScreenGrab.beginGrab(
                handPose = local,
                wristCenterM = wristCenterAssemblyM(),
                armRotation = armRotation,
                wristRotation = wristRotation,
            )
        handLostSeconds = 0.0
        grabbedHand = handPoseStage.hand
        state = State.HOLDING
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "TELESCOPE-SCREEN: 抓住屏幕 手=%s 手到屏面=%.3fm 连杆=%s",
                handPoseStage.hand,
                gapM,
                TelescopeScreenGrab.ARM_LENGTH_M,
            ),
        )
        return true
    }

    /**
     * 推进一帧握持。
     *
     * @param deltaSeconds 帧间隔（秒；非有限 / `<= 0` 按 0）
     * @param handPoseStage 本帧手部位姿；`null` = 追踪丢帧
     * @return `true` = 本帧写了关节
     */
    fun update(
        deltaSeconds: Double,
        handPoseStage: TelescopeHandPose?,
    ): Boolean {
        if (state != State.HOLDING) return false

        // 松握持 = 放手；不回位、不对齐（方案 §2.4）
        if (handPoseStage != null && !handPoseStage.gripHeld && !debugHoldActive) {
            release("松开握持")
            return false
        }
        val offset = grabOffset ?: run {
            release("抓取偏移丢失")
            return false
        }
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0

        if (handPoseStage == null) {
            handLostSeconds += dt
            if (handLostSeconds >= HAND_LOST_GRACE_SECONDS) {
                release("手部追踪丢帧 ${"%.2f".format(handLostSeconds)}s")
            }
            // 丢帧期间保持上一帧姿态：不写、不抖（方案 §5.9.5）
            return false
        }
        handLostSeconds = 0.0

        val local = toAssemblySpace(handPoseStage)
        val rotations =
            TelescopeScreenGrab.solve(
                handPose = local,
                offset = offset,
                previousArmDirection = armDirection,
            )
        val written = mount.applyScreen(rotations.armRotation.toSdkQuat(), rotations.wristRotation.toSdkQuat())
        if (written) {
            armRotation = rotations.armRotation
            wristRotation = rotations.wristRotation
            armDirection = rotations.armDirection
            lastRotations = rotations
            writeFrames++
        }
        return written
    }

    /** 松手：保持当前姿态，回到 `IDLE`。 */
    fun release(reason: String = "手动松开") {
        if (state == State.IDLE) {
            debugHoldActive = false
            return
        }
        state = State.IDLE
        grabOffset = null
        grabbedHand = null
        handLostSeconds = 0.0
        debugHoldActive = false
        lastRotations?.let { Log.i(TAG, "TELESCOPE-SCREEN: $reason ${it.describe()}（停在原处）") }
            ?: Log.i(TAG, "TELESCOPE-SCREEN: $reason（停在原处）")
    }

    /**
     * 调试复位：两个关节回到静止姿态（`IDENTITY`）。
     *
     * 这是**后门**，不是产品路径：产品里松手不回位（用户明确要求"模拟物理调节"）。
     * 只在调试指令里调用，方便反复验同一段行程。
     *
     * @return 是否写成功
     */
    fun resetToRest(): Boolean {
        val identity = com.pico.spatial.core.math.Quat(0f, 0f, 0f, 1f)
        val ok = mount.applyScreen(identity, identity)
        if (ok) {
            armRotation = DoubleQuat.IDENTITY
            wristRotation = DoubleQuat.IDENTITY
            armDirection = TelescopeScreenGrab.REST_DIRECTION
            lastRotations = null
            Log.i(TAG, "TELESCOPE-SCREEN: 调试复位（两个球关节回单位阵）")
        }
        return ok
    }

    /**
     * 调试注入：用装配根坐标直接握住屏幕。
     *
     * 模拟器拿不到会动的手（KB C37），所以调试指令给一组装配根坐标的手位姿，
     * 走**与真机完全相同的**反解路径 —— 这样模拟器验的是产品代码，不是另一条分支。
     *
     * @param handPositionM 手的位置（装配根坐标，米）
     * @param handRotation 手的姿态（手局部 → 装配根）
     * @return 是否进入握持态
     */
    fun debugGrab(handPositionM: DoubleVec3, handRotation: DoubleQuat = DoubleQuat.IDENTITY): Boolean {
        if (state == State.HOLDING) release("调试重新抓取")
        val pose = TelescopeHandPose(positionM = handPositionM, rotation = handRotation)
        grabOffset =
            TelescopeScreenGrab.beginGrab(
                handPose = pose,
                wristCenterM = wristCenterAssemblyM(),
                armRotation = armRotation,
                wristRotation = wristRotation,
            )
        state = State.HOLDING
        handLostSeconds = 0.0
        debugHoldActive = true
        grabbedHand = TelescopeHand.RIGHT
        Log.i(TAG, "TELESCOPE-SCREEN: 调试抓取 手=${handPositionM.describe()} 屏心=${screenCenterAssemblyM().describe()}")
        return true
    }

    /**
     * 调试注入：把"手"移到给定位置（装配根坐标），走真实反解。
     *
     * @return 是否写成功
     */
    fun debugMove(handPositionM: DoubleVec3, handRotation: DoubleQuat = DoubleQuat.IDENTITY): Boolean =
        update(
            deltaSeconds = 0.0,
            handPoseStage = fromAssemblySpace(TelescopeHandPose(handPositionM, handRotation, gripHeld = true)),
        )

    /** 屏幕中心（装配根坐标，米）：腕球心 + `qA·qW·屏幕挂点偏移`。 */
    fun screenCenterAssemblyM(): DoubleVec3 =
        wristCenterAssemblyM() + (armRotation * wristRotation).rotate(SCREEN_OFFSET_FROM_WRIST_M)

    /**
     * 控制屏的**屏面 OBB**（Stage 米，§2.1）。
     *
     * 屏心取 [screenCenterAssemblyM]（与握持反解同一个点），屏面姿态 = `qA·qW`，
     * 半尺寸取资产实测（0.235 × 0.200 × 0.044 m）再乘整机缩放。
     * 用 OBB 而不是"屏心球半径 0.16 m"：球把屏后 16 cm 的空气也算贴住，
     * 而 OBB 只在屏面前后各 2.2 cm（+ 1 cm 外扩）内成立。
     */
    fun screenShellStageM(): GrabShell.Box =
        TelescopeGrabShells.screenShellM(
            assemblyPositionM = installation.assemblyPositionM,
            assemblyRotation = installation.assemblyRotation,
            scale = installation.scale,
            screenCenterLocalM = screenCenterAssemblyM(),
            screenRotation = armRotation * wristRotation,
        )

    /**
     * 手到屏面 OBB 表面的距离（米，Stage 输入，0 = 已贴住）。
     *
     * 握持仲裁用它比较"屏幕 / 镜筒哪个更近"；与 [tryBegin] 内的判据同一个壳，
     * 不会出现"仲裁说近、真抓时又说远"的分叉。
     *
     * @param handPoseStage 手部位姿（Stage）
     */
    fun distanceToScreenM(handPoseStage: TelescopeHandPose): Double {
        val position = handPoseStage.positionM
        return screenShellStageM()
            .gapM(Vec3(position.x.toFloat(), position.y.toFloat(), position.z.toFloat()))
            .toDouble()
    }

    /** 腕球心（装配根坐标，米）：`A + qA·(静止腕偏移)`。 */
    fun wristCenterAssemblyM(): DoubleVec3 =
        TelescopeScreenGrab.wristCenterForCheck(TelescopeScreenGrab.ARM_ROOT_M, armRotation)

    /** 一行状态（`telescope status`）。 */
    fun describe(): String {
        val rotations = lastRotations
        return String.format(
            Locale.US,
            "屏幕 %s 关节=%s 写入=%d帧%s 屏心=%s",
            state,
            if (jointsAvailable) "就位" else "缺失",
            writeFrames,
            if (rotations != null) " ${rotations.describe()}" else "",
            screenCenterAssemblyM().describe(2),
        )
    }

    /** Stage → 装配根坐标（位置除以整机缩放，旋转共轭）。 */
    private fun toAssemblySpace(poseStage: TelescopeHandPose): TelescopeHandPose {
        val inverse = installation.assemblyRotation.conjugate()
        val scale = if (installation.scale.isFinite() && installation.scale > 0.0) installation.scale else 1.0
        val position =
            inverse.rotate(poseStage.positionM - installation.assemblyPositionM) / scale
        return TelescopeHandPose(
            positionM = position,
            rotation = (inverse * poseStage.rotation).normalized(),
            hand = poseStage.hand,
            gripHeld = poseStage.gripHeld,
        )
    }

    /** 装配根 → Stage 坐标（调试注入用：调试指令给的是装配根坐标）。 */
    private fun fromAssemblySpace(poseLocal: TelescopeHandPose): TelescopeHandPose {
        val scale = if (installation.scale.isFinite() && installation.scale > 0.0) installation.scale else 1.0
        return TelescopeHandPose(
            positionM = installation.assemblyPositionM + installation.assemblyRotation.rotate(poseLocal.positionM * scale),
            rotation = (installation.assemblyRotation * poseLocal.rotation).normalized(),
            hand = poseLocal.hand,
            gripHeld = poseLocal.gripHeld,
        )
    }

    /** 调试用：改抓取半径（米）。默认已与舱内统一（[TelescopeGrabShells.REACH_M]）。 */
    fun setGrabRadiusM(radiusM: Double) {
        if (radiusM.isFinite() && radiusM > 0.0) grabRadiusM = radiusM
    }

    companion object {

        /** 日志标签。 */
        private const val TAG = "ST-TELESCOPE-SCREEN"

        /** 手部追踪丢帧的宽限（秒）：方案 §5.9.5 定的 0.15 s。 */
        const val HAND_LOST_GRACE_SECONDS: Double = 0.15

        /**
         * 屏幕挂点相对腕球心的偏移（装配根坐标，米）。
         *
         * 由资产算：`screenCenter − wristRestCenter = (0.2876, 1.100, 0.2201) − (0.2976, 1.119, 0.2201)`
         * = `(−0.0100, −0.0190, 0)`。只用于"手离屏幕多远"与调试日志，
         * **不参与**任何关节写入（位置由资产拓扑固定）。
         */
        val SCREEN_OFFSET_FROM_WRIST_M: DoubleVec3 = DoubleVec3(-0.0100, -0.0190, 0.0)

        /**
         * 由手柄的"前向 / 上方向"构造手部姿态四元数。
         *
         * 手局部基（与 `ControllerRaySource` 的约定一致）：局部 **−Z** = 前向、**+Y** = 上，
         * 于是 `+X = up × forward` 的反向 …… 直接按右手系算：
         * `Z_local = −forward`、`X_local = up × Z_local`、`Y_local = Z_local × X_local`。
         *
         * @param forward 前向（单位向量，Stage 坐标）
         * @param up 上方向（单位向量，Stage 坐标；与 forward 不必严格正交）
         * @return 手局部 → Stage 的四元数；任一向量退化时返回 [DoubleQuat.IDENTITY]
         */
        fun handRotationFrom(forward: Vec3, up: Vec3): DoubleQuat {
            val zAxis = DoubleVec3(-forward.x.toDouble(), -forward.y.toDouble(), -forward.z.toDouble()).normalized()
            var xAxis = DoubleVec3(up.x.toDouble(), up.y.toDouble(), up.z.toDouble()).cross(zAxis)
            if (xAxis.lengthSquared() < 1e-12) return DoubleQuat.IDENTITY
            xAxis = xAxis.normalized()
            val yAxis = zAxis.cross(xAxis).normalized()
            return basisToQuat(xAxis, yAxis, zAxis)
        }

        /**
         * 手部追踪的腕姿 → 手部姿态四元数（同一约定：局部 **−Z** = 前向，**+Y** = 上）。
         *
         * 手部追踪直接给腕关节姿态（`HandJointPose.rotation`，局部 → 世界），
         * 与 [handRotationFrom] 重建出来的基是同一套轴；这里只做单精度 → 双精度。
         *
         * @param wristRotation 腕关节姿态（单位四元数，局部 → Stage）
         * @return 手局部 → Stage 的四元数（未归一化的原值也照传，反解内部会归一化）
         */
        fun handRotationOf(wristRotation: FlightQuat): DoubleQuat =
            DoubleQuat(
                x = wristRotation.x.toDouble(),
                y = wristRotation.y.toDouble(),
                z = wristRotation.z.toDouble(),
                w = wristRotation.w.toDouble(),
            )

        /** 数值是否都可用（调试注入的入参校验用）。 */
        fun isUsable(value: DoubleVec3): Boolean =
            value.x.isFinite() && value.y.isFinite() && value.z.isFinite() && abs(value.lengthSquared()) > 1e-9
    }
}

/**
 * 由右手正交基 `(xAxis, yAxis, zAxis)` 构造四元数（旋转矩阵 → 四元数）。
 *
 * 三个参数是基向量在父坐标里的坐标（即旋转矩阵的三列）；用 Shepperd 分支法，
 * 挑对角最大项做除数，避免 `w → 0` 时的数值放大。
 *
 * @return 基变换四元数（把局部坐标的向量转到父坐标）
 */
private fun basisToQuat(
    xAxis: DoubleVec3,
    yAxis: DoubleVec3,
    zAxis: DoubleVec3,
): DoubleQuat {
    val m00 = xAxis.x
    val m10 = xAxis.y
    val m20 = xAxis.z
    val m01 = yAxis.x
    val m11 = yAxis.y
    val m21 = yAxis.z
    val m02 = zAxis.x
    val m12 = zAxis.y
    val m22 = zAxis.z
    val trace = m00 + m11 + m22
    return if (trace > 0.0) {
        val s = kotlin.math.sqrt(trace + 1.0) * 2.0
        DoubleQuat(x = (m21 - m12) / s, y = (m02 - m20) / s, z = (m10 - m01) / s, w = 0.25 * s)
    } else if (m00 > m11 && m00 > m22) {
        val s = kotlin.math.sqrt(1.0 + m00 - m11 - m22) * 2.0
        DoubleQuat(x = 0.25 * s, y = (m01 + m10) / s, z = (m02 + m20) / s, w = (m21 - m12) / s)
    } else if (m11 > m22) {
        val s = kotlin.math.sqrt(1.0 + m11 - m00 - m22) * 2.0
        DoubleQuat(x = (m01 + m10) / s, y = 0.25 * s, z = (m12 + m21) / s, w = (m02 - m20) / s)
    } else {
        val s = kotlin.math.sqrt(1.0 + m22 - m00 - m11) * 2.0
        DoubleQuat(x = (m02 + m20) / s, y = (m12 + m21) / s, z = 0.25 * s, w = (m10 - m01) / s)
    }.normalized()
}

/** 双精度四元数 → SDK `Quat`（分量顺序一致，都是 `x, y, z, w`）。 */
private fun DoubleQuat.toSdkQuat(): com.pico.spatial.core.math.Quat =
    com.pico.spatial.core.math.Quat(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat()).normalize()
