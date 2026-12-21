package com.spacetraveler.telescope.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeMountAngles
import com.spacetraveler.telescope.TelescopeMountScale
import kotlin.math.cos
import kotlin.math.sin

/**
 * 望远镜整机的**关节装配**：把 `telescope_rigged_v5.glb` 的四个关节接上运行时的角度。
 *
 * ## 为什么能直接写节点变换（2026-12-02 模拟器已验证）
 *
 * KB 06 §7.5 记的是**蒙皮骨骼**写变换不出画。望远镜整机是 `skins = 0` 的**纯 glTF 节点层级**，
 * 性质不同，所以单独做了 S3 门控探针（同机位时间 A/B）：
 * 写 `YawJoint` / `PitchJoint` / 两个球关节后，同一视角下整机区域 7.3% 像素变化 >60，
 * 画面其余区域 0%，且 `findEntity(节点名)` 全部命中 ⇒ 节点确实变成了可写子实体。
 *
 * ## 层级与角度口径（施工图 §2.6 / §8）
 *
 * ```
 * 装配根（scale = s，只承载房间摆放位置与朝向）
 * └── 整机 GLB
 *     ├── Base
 *     ├── YawJoint   local=(0, 1.215, 0)  rotation = Quat(+Y, ψ)
 *     │   ├── Fork
 *     │   └── PitchJoint local=(0, 0.240, 0) rotation = Quat(+X, φ)
 *     │       └── Tube  ← 目镜锚点挂在这里
 *     └── ScreenArmJoint local=(0.0925, 1.105, 0.015) rotation = qA
 *         ├── Arm
 *         └── ScreenWristJoint local=(0.2051, 0.0140, 0.2051) rotation = qW
 *             └── Screen
 * ```
 *
 * ## 三条硬约束（违反任何一条都会让"模拟对"变成"看起来对"）
 *
 * 1. **缩放只写在装配根这一层**：五份 / 整机的世界尺度只有 [TelescopeMountScale.scale] 一个值。
 * 2. **方位角写在 `YawJoint`、不写在装配根**：写在根上三脚架会跟着转，底座变成转盘。
 * 3. **不写任何关节的位置**：球关节的位置由连杆方向决定（施工图 §5.9），写位置会让"连杆长度不变"失效。
 *
 * 失败策略：四个关节里任何一个找不到，就把 [available] 置 `false` 并在日志里说明是哪个；
 * 整机照样摆进场景（看得见、转不了），不抛异常拖死 Stage。
 *
 * @param assembly 装配根（调用方已摆好位置 / 朝向，本类只负责写缩放）
 * @param model 整机实体（`asset://telescope/telescope_rigged_v5.glb`）
 * @param mountScale 一次算好的装配组合（缩放 / 转轴高 / 窗心高 / d / ρ）
 */
@OptIn(ExperimentalSpatialApi::class)
class TelescopeMountRig private constructor(
    val assembly: Entity,
    val model: Entity,
    private val mountScale: TelescopeMountScale,
) {

    /** 关节句柄；`null` = 资产里没有这个节点名（日志里已说明）。 */
    private val yawJoint: Entity? = model.findEntitySafely(JOINT_YAW)
    private val pitchJoint: Entity? = model.findEntitySafely(JOINT_PITCH)
    private val armJoint: Entity? = model.findEntitySafely(JOINT_SCREEN_ARM)
    private val wristJoint: Entity? = model.findEntitySafely(JOINT_SCREEN_WRIST)

    /** 目镜眼杯锚点（空实体，挂在 `Tube` 下）。S4 的像面盘挂在它下面。 */
    val eyepieceAnchor: Entity = Entity()

    /** 控制屏网格节点（`Screen`）；数字画面叠层挂在它下面，跟着球关节一起动。 */
    val screenNode: Entity? = model.findEntitySafely(NODE_SCREEN)

    /** 四个关节是否全部就位。`false` 时整机只能看不能转。 */
    val available: Boolean =
        yawJoint != null && pitchJoint != null && armJoint != null && wristJoint != null

    /** 最近一次成功写入的指向（读回用；写失败时保持旧值）。 */
    var appliedAngles: TelescopeMountAngles = TelescopeMountAngles(0.0, 0.0)
        private set

    init {
        eyepieceAnchor.setName(EYEPIECE_ANCHOR_NAME)
        runCatching {
            eyepieceAnchor.components[TransformComponent::class.java]
                ?.setPosition(Vector3(EYEPIECE_OFFSET_X_M, EYEPIECE_OFFSET_Y_M, EYEPIECE_OFFSET_Z_M))
        }
        // 目镜锚点必须挂在镜筒下：俯仰一动它就跟着动，S4 的像面盘才不会脱开目镜。
        val tube = model.findEntitySafely(NODE_TUBE)
        if (tube != null) {
            runCatching { tube.addChild(eyepieceAnchor) }
        } else {
            Log.w(TAG, "TELESCOPE-MOUNT: 找不到 $NODE_TUBE，目镜锚点改挂整机（俯仰时会脱开）")
            runCatching { model.addChild(eyepieceAnchor) }
        }
        applyScale()
        if (!available) {
            Log.w(
                TAG,
                "TELESCOPE-MOUNT: 关节不全 yaw=${yawJoint != null} pitch=${pitchJoint != null} " +
                    "arm=${armJoint != null} wrist=${wristJoint != null} —— 整机只能看不能转",
            )
        } else {
            Log.i(TAG, "TELESCOPE-MOUNT: 四关节就位；${mountScale.describe()}")
        }
    }

    /**
     * 把 [TelescopeMountScale.scale] 原子地写到装配根。
     *
     * 只写这一层 = "整机 / 舷窗 / 窗心高共用同一个 s"在代码上的唯一落点。
     */
    fun applyScale() {
        val scale = mountScale.scale.toFloat()
        runCatching {
            assembly.components[TransformComponent::class.java]?.scaleVector = Vector3(scale, scale, scale)
        }.onFailure { Log.w(TAG, "TELESCOPE-MOUNT: 装配根缩放失败 -> ${it.message}") }
    }

    /**
     * 写方位 / 俯仰。
     *
     * 传进来的角度必须**已经夹紧**（`TelescopeMountAngles.withPitchClamped()`）。
     * 本类不再夹一次：夹紧是飞控口径（`TelescopePointing`），第二处夹紧会让两套限位漂移。
     *
     * @return 两个关节是否都写成功
     */
    fun applyMount(angles: TelescopeMountAngles): Boolean {
        val yawOk = writeRotation(yawJoint, axisYQuat(angles.yawRadians))
        val pitchOk = writeRotation(pitchJoint, axisXQuat(angles.pitchRadians))
        if (yawOk && pitchOk) appliedAngles = angles
        return yawOk && pitchOk
    }

    /**
     * 写屏幕的两个球关节。
     *
     * [armQuat] = 连杆绕根部球心的旋转（锥角 ≤ 20°），[wristQuat] = 屏幕绕腕球心的旋转（≤ 30°）。
     * **只写旋转**：连杆长度由资产几何保证，写位置会让它变长 / 变短。
     *
     * @return 两个关节是否都写成功
     */
    fun applyScreen(armQuat: Quat, wristQuat: Quat): Boolean =
        writeRotation(armJoint, armQuat) and writeRotation(wristJoint, wristQuat)

    /** 整机是否已经挂进场景（供组合根判断是否需要重试加载）。 */
    fun isAttachedTo(content: SpatialViewContent): Boolean = runCatching {
        assembly.getParent() == null
    }.getOrDefault(true).not()

    /** 从场景摘掉（整机加载失败 / 换房间时的清理路径；`destroy` 失败只打日志）。 */
    fun detach() {
        runCatching { assembly.removeFromParent() }
            .onFailure { Log.w(TAG, "TELESCOPE-MOUNT: 摘除失败 -> ${it.message}") }
    }

    /** 一行状态日志（调试指令 `telescope` 用）。 */
    fun describe(): String =
        "available=$available 已应用[${appliedAngles.describe()}] ${mountScale.describe()}"

    /** 转轴到墙面（球冠窗心）的距离 `d`（米）：像面求值要用它算虚距读数。 */
    val apertureDistanceM: Double get() = mountScale.apertureDistanceM

    /** 整机缩放 `s`：调试读数与"力臂"换算用。 */
    val mountScaleValue: Double get() = mountScale.scale

    /**
     * 目镜眼杯顶的**世界位置**（Stage 坐标，米）。
     *
     * 用来判"玩家是不是凑到目镜前了"（[TelescopeAim.ENGAGE_RADIUS_M]）。SDK 没有
     * 世界变换查询（KB 06 未列 `worldPosition`），所以这里按资产拓扑自己乘一遍：
     *
     * ```
     * local = RotY(ψ)·(0, 1.215, 0) + RotY(ψ)·RotX(φ)·(0, 0.240 + 0.147, 0.652)   // 米，s = 1
     * world = assemblyPos + assemblyRot · (s · local)
     * ```
     *
     * 第三个分量 0.652 是眼杯在镜筒本地的**前后位置**（资产事实，见
     * [EYEPIECE_OFFSET_Z_M]）：目镜在镜筒尾部而不是轴心正上方。
     *
     * 只在**已经写过至少一次** `applyMount` 时可信（`appliedAngles` 就是写进去的值）；
     * 装配根位姿读回失败时返回 `null`（调用方按"判不了 = 不接管"处理）。
     */
    fun eyepieceWorldPositionM(): DoubleVec3? {
        val transform = assembly.components[TransformComponent::class.java] ?: return null
        val position = runCatching { transform.position }.getOrNull() ?: return null
        val rotation = runCatching { transform.quaternion }.getOrNull() ?: return null
        val assemblyRotation = toDoubleQuat(rotation)
        val yawRotation = axisYRotation(appliedAngles.yawRadians)
        val yawOffset = yawRotation.rotate(DoubleVec3(0.0, YAW_AXIS_Y_OFFSET_M, 0.0))
        val armRotation = yawRotation * axisXRotation(appliedAngles.pitchRadians)
        val armOffset =
            armRotation.rotate(
                DoubleVec3(
                    EYEPIECE_OFFSET_X_M.toDouble(),
                    PITCH_AXIS_Y_OFFSET_M + EYEPIECE_OFFSET_Y_M.toDouble(),
                    EYEPIECE_OFFSET_Z_M.toDouble(),
                ),
            )
        val scaled = (yawOffset + armOffset) * mountScale.scale
        val world = assemblyRotation.rotate(scaled)
        return DoubleVec3(
            position.x.toDouble() + world.x,
            position.y.toDouble() + world.y,
            position.z.toDouble() + world.z,
        )
    }

    /**
     * Stage 坐标 → **目镜锚点本地坐标**（米，未乘整机缩放）。
     *
     * 目镜锚点挂在 `Tube` 下、只写了位置没写旋转，所以它的本地轴就是镜筒的轴：
     * `assemblyRot · RotY(ψ) · RotX(φ)`。侧滚不在里面（`PitchJoint` 只绕 +X 转）。
     *
     * 用途：像面盘要按"眼睛在孔口下方多深"沿 **+Y** 滑动
     * （[TelescopeEyepiecePlane]），这一个换算就是那条产品路径的唯一入口。
     *
     * @param stagePositionM Stage 坐标（米）
     * @return 锚点本地坐标（米，`+Y` = 孔轴朝眼睛）；装配根位姿 / 缩放读不到时 `null`
     */
    fun stageToEyepieceLocalM(stagePositionM: DoubleVec3): DoubleVec3? {
        val anchor = eyepieceWorldPositionM() ?: return null
        val scale = mountScale.scale
        if (!scale.isFinite() || scale <= 1e-6) return null
        val transform = assembly.components[TransformComponent::class.java] ?: return null
        val rotation = runCatching { transform.quaternion }.getOrNull() ?: return null
        val tubeRotation =
            toDoubleQuat(rotation) *
                axisYRotation(appliedAngles.yawRadians) *
                axisXRotation(appliedAngles.pitchRadians)
        return tubeRotation.conjugate().rotate(stagePositionM - anchor) / scale
    }

    /**
     * 镜筒光轴的世界方向（Stage 坐标，单位向量）：`assemblyRot · RotY(ψ)·RotX(φ)·(0,0,−1)`。
     */
    fun tubeAxisWorldDirection(): Vec3? {
        val transform = assembly.components[TransformComponent::class.java] ?: return null
        val rotation = runCatching { transform.quaternion }.getOrNull() ?: return null
        val assemblyRotation = toDoubleQuat(rotation)
        val local =
            (axisYRotation(appliedAngles.yawRadians) * axisXRotation(appliedAngles.pitchRadians))
                .rotate(DoubleVec3(0.0, 0.0, -1.0))
        val world = assemblyRotation.rotate(local)
        return Vec3(world.x.toFloat(), world.y.toFloat(), world.z.toFloat())
    }

    /**
     * 俯仰轴原点在**装配根坐标**里的位置（米）。
     *
     * 镜筒绕它转，所以"手离镜筒多近"要先量手到这条轴的横向距离；
     * 与 [eyepieceWorldPositionM] 同一条资产拓扑，只是不带眼杯的 +0.147 m 偏移。
     * 只在已经写过至少一次 `applyMount` 时可信（`appliedAngles` 就是写进去的值）。
     */
    fun pitchAxisAssemblyPositionM(): DoubleVec3 {
        val yaw = axisYRotation(appliedAngles.yawRadians)
        val yawOffset = yaw.rotate(DoubleVec3(0.0, YAW_AXIS_Y_OFFSET_M, 0.0))
        val pitchOffset =
            (yaw * axisXRotation(appliedAngles.pitchRadians))
                .rotate(DoubleVec3(0.0, PITCH_AXIS_Y_OFFSET_M, 0.0))
        return (yawOffset + pitchOffset) * mountScale.scale
    }

    private fun writeRotation(joint: Entity?, rotation: Quat): Boolean {
        if (joint == null) return false
        val transform = joint.components[TransformComponent::class.java] ?: return false
        return runCatching { transform.setQuaternion(rotation); true }
            .onFailure { Log.w(TAG, "TELESCOPE-MOUNT: 写 ${joint.getName()} 失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    companion object {

        /** 整机资产路径（`asset://` 根 = `app/src/main/assets/`）。 */
        const val ASSET_PATH: String = "asset://telescope/telescope_rigged_v5.glb"

        /** 资产里的四个关节节点名（施工图 §2.6 表，与 `tools/asset/build_telescope.py` 对应）。 */
        const val JOINT_YAW: String = "YawJoint"
        const val JOINT_PITCH: String = "PitchJoint"
        const val JOINT_SCREEN_ARM: String = "ScreenArmJoint"
        const val JOINT_SCREEN_WRIST: String = "ScreenWristJoint"

        /** 镜筒节点名（目镜锚点挂它下面）。 */
        const val NODE_TUBE: String = "Tube"

        /** 控制屏网格节点名（数字画面叠层挂它下面）。 */
        const val NODE_SCREEN: String = "Screen"

        /**
         * 目镜观察孔半径（米）：v5 资产事实（顶圈内孔 0.018 m）。
         *
         * 运行时像面盘半径必须 ≤ 它；取值见 `TelescopeImageRig.DISK_RADIUS_M`。
         */
        const val EYEPIECE_BORE_RADIUS_M: Double = 0.018

        /**
         * 控制屏的静止姿态（资产事实）：`R0 = RotY(168°) · RotX(23°)`。
         *
         * 它挂在 `Screen` 网格节点上（不是关节）；运行时算屏幕平面时要把这一项乘进去，
         * 否则射线求交会打在"屏幕朝墙"的旧姿态上（BUG-0242 的同一形态）。
         */
        const val SCREEN_REST_YAW_DEGREES: Double = 168.0
        const val SCREEN_REST_TILT_DEGREES: Double = 23.0

        /** 目镜锚点名字（S4 按名找它，不要在别处硬编码字符串）。 */
        const val EYEPIECE_ANCHOR_NAME: String = "TelescopeEyepieceAnchor"

        /** 眼杯相对镜筒轴的高度（米）：v5 资产事实（轴 1.455 + 目镜高出 0.145，取眼杯顶 +0.147）。 */
        const val EYEPIECE_OFFSET_Y_M: Float = 0.147f

        /** 眼杯沿镜筒轴的偏移（米）：资产里目镜在镜筒**尾部**，不前后偏是错的。 */
        const val EYEPIECE_OFFSET_X_M: Float = 0f

        /**
         * 眼杯沿镜筒轴的前后位置（米，镜筒本地 `+Z` = 朝向观察者）。
         *
         * **2026-12-02 修正**：这里原来是 `0`，注释写"目镜就在俯仰轴正上方"—— 那是错的。
         * 资产事实（`tools/asset/build_telescope.py`：`DIAGONAL_CENTER_Z_M = 0.652`，
         * 眼杯 z 实测 0.625–0.679）是目镜在镜筒尾部、离俯仰轴 **0.652 m**。
         *
         * 写成 0 的后果：像面盘与整个目镜锚点落在镜筒中段上方 3.5 cm 的空中，
         * 玩家从目镜口看进去永远是空的（用户截图 1 的"目镜内没有画面"）。
         */
        const val EYEPIECE_OFFSET_Z_M: Float = 0.652f

        /**
         * 方位轴原点相对装配根的高度（米，s = 1 时的资产事实）。
         *
         * 立柱顶面中心 `(0, 1.215, 0)`；`YawJoint` 的固定局部平移就写在这个高度上。
         */
        const val YAW_AXIS_Y_OFFSET_M: Double = 1.215

        /**
         * 俯仰轴相对方位轴原点的高度（米，s = 1 时的资产事实）。
         *
         * `PitchJoint` 的固定局部平移 `(0, 0.240, 0)`；加上 [EYEPIECE_OFFSET_Y_M] 就是
         * 眼杯相对方位轴的高度（0.387 m）。
         */
        const val PITCH_AXIS_Y_OFFSET_M: Double = 0.240

        /**
         * 加载整机并装配成 rig；已把 `assembly` 挂进 [content]。
         *
         * @param content 场景内容容器
         * @param assembly 已摆好位置与朝向的装配根（本方法只写它的缩放）
         * @param mountScale 装配组合（缩放只来自它）
         * @return 装配好的 rig；加载失败返回 `null`（Stage 照常运行，只是没有望远镜）
         */
        suspend fun load(
            content: SpatialViewContent,
            assembly: Entity,
            mountScale: TelescopeMountScale,
        ): TelescopeMountRig? {
            val model =
                runCatching { Entity.loadSuspend(ASSET_PATH) }
                    .onFailure { Log.w(TAG, "TELESCOPE-MOUNT: 整机加载失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
                    ?: return null
            model.setName("TelescopeRiggedModel")
            return runCatching {
                assembly.addChild(model)
                content.addRoomEntity(assembly)
                TelescopeMountRig(assembly, model, mountScale)
            }.onFailure {
                Log.w(TAG, "TELESCOPE-MOUNT: 装配失败 -> ${it.message}")
                runCatching { model.destroy() }
            }.getOrNull()
        }

        /** 绕 +Y 的四元数。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
        fun axisYQuat(radians: Double): Quat {
            val half = (radians / 2.0).toFloat()
            return Quat(0f, sin(half), 0f, cos(half)).normalize()
        }

        /** 绕 +X 的四元数（正角 = 抬头，与 `TelescopeMountAngles.direction()` 同一手性）。 */
        fun axisXQuat(radians: Double): Quat {
            val half = (radians / 2.0).toFloat()
            return Quat(sin(half), 0f, 0f, cos(half)).normalize()
        }
    }
}

/**
 * `findEntity` 的容错包装：节点不存在是**正常情形**（资产版本不同），不该让调用方每次 `runCatching`。
 *
 * 注意这是**深搜**（PICO `manage-entity-hierarchies`）：同名节点有多份时只返回第一个。
 */
private fun Entity.findEntitySafely(name: String): Entity? = runCatching { findEntity(name) }.getOrNull()

/** 绕 `+Y` 的双精度旋转（方位，左手性与 `TelescopeMountAngles` 一致）。 */
private fun axisYRotation(radians: Double): DoubleQuat = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, radians)

/** 绕 `+X` 的双精度旋转（俯仰，正角 = 抬头）。 */
private fun axisXRotation(radians: Double): DoubleQuat = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, radians)

/** SDK `Quat` → 双精度四元数（逐分量搬运，不做坐标系换算）。 */
private fun toDoubleQuat(quat: Quat): DoubleQuat =
    DoubleQuat(quat.x.toDouble(), quat.y.toDouble(), quat.z.toDouble(), quat.w.toDouble()).normalized()

private const val TAG = "ST-TELESCOPE-MOUNT"
