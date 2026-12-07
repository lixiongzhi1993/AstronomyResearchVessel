package com.spacetraveler.avatar.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.AnimationTransitionMode
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.avatar.ArmChainGeometry
import com.spacetraveler.avatar.ArmChainPose
import com.spacetraveler.avatar.ArmChainSolver
import com.spacetraveler.avatar.AvatarHandBinding
import com.spacetraveler.avatar.AvatarHeadVisibility
import com.spacetraveler.avatar.AvatarMotionOutput
import com.spacetraveler.avatar.AvatarParts
import com.spacetraveler.avatar.AvatarRig
import com.spacetraveler.avatar.AvatarViewpoint
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandTarget
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_AVATAR = "SpaceTraveler"

/**
 * 脚底抬高量（米）。
 *
 * 地形是**解析高度场的三角化近似**：两个顶点之间，网格面比真实高度面低几厘米是正常的，
 * 脚底按解析高度摆就会陷进面里。2 cm 小于鞋底厚度，肉眼看不出来，也挡不住"踩在石头上"。
 */
private const val FOOT_LIFT_M = 0.02f

/**
 * **虚拟形象的实体层**：加载 GLB、摆位、播片段、显隐、手挂件绑定、销毁（只在这里 import SDK）。
 *
 * ## 实体结构（与飞船同一套"缩放隔离"）
 *
 * ```
 * root（容器：位置 = 形象脚下、绕 +Y 偏航、缩放恒 1）
 * └── model（GLB 整机：缩放 = AvatarRig.DISPLAY_SCALE）
 *     ├── BodyCore / BodyHead / BodyArms（蒙皮，同骨架，可被片段驱动）
 *     ├── AvatarFpUpperArmL/R（刚性，枢轴 = 肩；前臂挂在它下面）
 *     │   ├── AvatarFpForearmL/R（刚性，枢轴 = 肘；手挂在它下面）
 *     │   │   └── AvatarFpHandL/R（刚性，枢轴 = 腕）
 *     │   └── AvatarFpJointElbowL/R（关节球，球心在肘上）
 *     ├── AvatarFpJointShoulderL/R（关节球，球心在肩上）
 *     ├── AvatarHeadPivot（无网格：头中心，算"眼睛离头多远"）
 *     └── 骨架（Root → Hips → …）
 * ```
 *
 * 容器恒 `scale = 1`，缩放只写在 GLB 那一层：将来要在形象旁边挂"手势提示 / 名字牌"
 * 这类世界米的物件时，不会被身高缩放二次放大。
 *
 * ## 第一人称与第三人称
 *
 * 交付件（`AvatarRig.ASSET_PATH`）同时带**两套手臂**，按观察方式二选一；
 * 头不在这张表里 —— 头的显隐只看"眼睛离头中心的距离"（[AvatarHeadVisibility]）。
 *
 * | 观察方式 | 手臂 | 头 |
 * | --- | --- | --- |
 * | 第一人称 [AvatarViewpoint.FIRST_PERSON]（玩家与形象重合） | 刚性链（肩 / 肘 / 腕三层，每帧 IK） | 眼在头里 ⇒ 藏；眼离开 ⇒ 显示 |
 * | 第三人称 [AvatarViewpoint.THIRD_PERSON]（全息移动中形象在别处走） | 蒙皮手臂（跟片段动） | 眼离得远 ⇒ 显示 |
 *
 * 为什么第一人称不能继续用蒙皮手臂：平台**写骨骼不出画**（KB 06 §7.5），蒙皮做不了 IK，
 * 手跟手柄走、蒙皮手臂停在片段给的位置 ⇒ 看起来"手脱开了"。刚性链可行是因为
 * 普通节点（`skins = 0`）写 `setQuaternion` **会出画**（KB 06 §7.5.1）。
 * 枢轴落在关节点上、三块父子嵌套 ⇒ 运行时**只写旋转**，平移是烘死的静止偏移。
 * 代价与取舍写在 `docs/design/avatar-and-locomotion.md` §3.4。
 *
 * ## 资源所有权
 *
 * 实体（骨架 / 贴图 / 材质 / 片段）由 `Entity.loadSuspend` 建、[close] 时 `destroy()`。
 * 动画资源**属于实体**，不能在这里单独关，否则实体销毁时二次释放（BUG-0091 的教训）。
 */
class AvatarRigEntity private constructor(
    /** 容器实体：位置 / 偏航的唯一写者，缩放恒 1。 */
    private val root: Entity,
    /** GLB 整机：只写缩放，不写位置 / 旋转。 */
    private val model: Entity,
    private val skeletonRoots: List<Entity>,
    private val clips: Map<String, AnimationResource>,
    /** 按 [AvatarParts] 的节点名找到的部件（找不到的不在表里 —— 旧资产会整表为空）。 */
    private val partNodes: Map<String, Entity>,
    /** 左右刚性手臂链（三层节点 + 回读的静止尺寸；找不到的不在表里）。 */
    private val armChains: Map<HandSide, ArmChain>,
    /** 头中心在模型空间的平移（米，未乘身高缩放）；`null` = 资产没有锚点节点。 */
    private val headPivotLocalM: Vec3?,
    /** 随身隐形光源（`null` = 平台挂不上，降级为"只有环境光"）。 */
    private val lamp: AvatarLampRig?,
) {

    /** 当前整机是否可见（`false` = 调试隐藏 / 还没就位）。 */
    var visible: Boolean = false
        private set

    /**
     * 当前观察方式（唯一写者是 [setViewpoint]）。
     *
     * 默认第一人称：形象一装好就与玩家重合，此时最不该看见的就是自己的头。
     */
    var viewpoint: AvatarViewpoint = AvatarViewpoint.FIRST_PERSON
        private set

    /** 本帧有数据的手（只用于读数：没有数据的那一侧手臂回到静止姿势）。 */
    private var handsWithData: Set<HandSide> = emptySet()

    /** 已经写过"静止姿势"的手（避免每帧重复写三个节点）。 */
    private var restingSides: MutableSet<HandSide> = HashSet(2)

    /** 本帧是否藏头（唯一写者：[tickHeadVisibility]）。 */
    private var headHidden: Boolean = false

    /** 最近一帧的眼睛位置（米，Stage 坐标）；`null` = 还没拿到头姿。 */
    private var eyeStageM: Vec3? = null

    /** 当前脚下位置（米，Stage 坐标）；`null` = 还没摆过。 */
    var stagePositionM: Vector3? = null
        private set

    /** 当前偏航（弧度，绕 +Y，**已含模型朝向补偿**）。 */
    var yawRadians: Float = 0f
        private set

    /** 当前容器姿态（单位四元数，局部 → 世界）：手挂件的坐标换算要它的逆。 */
    private var rootQuaternion: FlightQuat = FlightQuat.IDENTITY

    /** 资产里实际存在的片段名（给回执与降级判定）。 */
    val clipNames: List<String> = clips.keys.toList()

    /** 资产里实际找到的部件名（体检用：缺哪个写哪个）。 */
    val presentPartNames: List<String> = partNodes.keys.toList()

    /** 缺的必需骨（空 = 资产齐全）；缺骨不影响播片段，但会影响将来手部 IK。 */
    var missingBones: List<String> = emptyList()
        private set

    /** 正在播的片段名；`null` = 还没播过。 */
    var currentClipName: String? = null
        private set

    /** 最近一次写进控制器的播放速率（倍）。 */
    var playbackRate: Float = 1f
        private set

    /** 当前播放控制器（`null` = 播失败 / 还没播）。 */
    private var controller: AnimationPlaybackController? = null

    /** 正在采样的跨帧保持探针（`null` = 没在跑）。唯一写者：主线程。 */
    private var holdProbe: JointHoldProbe? = null

    /** 上一次跨帧保持探针的结论行（`null` = 没跑过 / 这一轮还没采完）。 */
    private var lastHoldReport: String? = null

    /**
     * 摆到某一处。
     *
     * @param xM 脚下 X（米，Stage）
     * @param groundYM 脚下地面在 Stage 里的 Y（米）—— 形象原点在脚底，所以直接就是位置 Y
     * @param zM 脚下 Z（米，Stage）
     * @param avatarYawRadians 形象朝向（弧度，`Holoport.yawOf` 口径：朝 −Z 为 0）
     */
    fun place(xM: Float, groundYM: Double, zM: Float, avatarYawRadians: Float) {
        val y = (groundYM + FOOT_LIFT_M).toFloat()
        val position = Vector3(xM, y, zM)
        stagePositionM = position
        // 模型面朝 +X、Stage 正前方是 −Z ⇒ 补 90°（`AvatarRig.MODEL_YAW_RADIANS`）
        val yaw = avatarYawRadians + AvatarRig.MODEL_YAW_RADIANS
        yawRadians = yaw
        val quaternion = yawQuaternion(yaw)
        rootQuaternion = FlightQuat(quaternion.x, quaternion.y, quaternion.z, quaternion.w)
        runCatching {
            transformOf(root)?.apply {
                setPosition(position)
                setQuaternion(quaternion)
            }
        }.onFailure { Log.w(TAG_AVATAR, "AVATAR: 形象摆位失败 -> ${it.message}") }
    }

    /**
     * 写一帧动作：换片段（带交叉淡入）并按输出写播放速率。
     *
     * 为什么每帧都写 `setSpeed`：平台在 `playAnimation` 时会重建控制器，
     * 新控制器的速度是 1.0；只在"换片段那一帧"写会让换挡后速率回到原速（走起来像快放）。
     */
    fun apply(output: AvatarMotionOutput) {
        if (output.changed || controller == null) {
            playClip(output)
        }
        playbackRate = output.playbackRate
        runCatching { controller?.setSpeed(output.playbackRate) }
            .onFailure { Log.w(TAG_AVATAR, "AVATAR: 播放速率写入失败 -> ${it.message}") }
    }

    /**
     * 整机显隐（调试开关 / 还没就位时整体隐藏）。
     *
     * 只切"整机可不可见"；**哪个部件该藏**由 [setViewpoint] 决定，头另由 [tickHeadVisibility]
     * 按距离决定，三者相乘后写进各部件。
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        refreshVisibility()
    }

    /**
     * 切观察方式（第一人称 ↔ 第三人称）。
     *
     * 只切**用哪套手臂**；**不决定头藏不藏**（头由 [tickHeadVisibility] 按距离判）。
     * 幂等：同一档重复调用不重写显隐（每次都要遍历整棵子树，见 [refreshVisibility]）。
     */
    fun setViewpoint(viewpoint: AvatarViewpoint) {
        if (this.viewpoint == viewpoint) return
        this.viewpoint = viewpoint
        refreshVisibility()
    }

    /**
     * 绑定两只手：把手部数据解成"上臂 / 前臂 / 手"三个节点的旋转（**每帧写**）。
     *
     * ## 换算（世界 → 模型局部）
     *
     * 手部数据在 **Stage 世界坐标 / 世界米**；刚性链节点在**模型空间**（身高缩放之前）。
     * 所以先把腕目标搬进模型空间：
     *
     * ```
     * localPos  = R_root⁻¹ · (worldPos − rootPos) / DISPLAY_SCALE
     * handRot   = R_root⁻¹ · worldRot · PROP_ORIENTATION
     * ```
     *
     * 漏掉 `/DISPLAY_SCALE` 时手会飘在身体外侧（差 1.6 倍半径）；
     * 漏掉 `R_root⁻¹` 时手会随形象转身一起转（像挂在伞上）。
     *
     * ## 只写旋转，不写平移
     *
     * 三个节点的枢轴在 GLB 里烘死（肩 / 肘 / 腕），父子嵌套 ⇒ "只写 `setQuaternion`"就够了。
     * 这不是风格选择：平台只验证过**普通节点写旋转会出画**（KB 06 §7.5.1），
     * 写平移那条通道没有验证，能不用就不用。
     *
     * ## 没有数据的那一侧
     *
     * 回到**静止姿势**（三个节点旋转写单位四元数），而不是把整条链藏起来：
     * 第一人称里蒙皮手臂是关掉的，藏链就等于"没有胳膊"（比"手停在静止位"更糟）。
     * 静止姿势与源件逐点一致（构建脚本 `--verify` 会校验），看起来就是一段正常的手臂。
     *
     * @param targets 本帧两只手的目标（0–2 个；世界坐标 / 世界米）
     */
    fun applyHands(targets: List<HandTarget>) {
        if (!visible || viewpoint != AvatarViewpoint.FIRST_PERSON) {
            // 第三人称用蒙皮手臂，刚性链完全不参与（也避免写了位姿但看不见带来的困惑）
            if (handsWithData.isNotEmpty()) {
                handsWithData = emptySet()
                restingSides = HashSet(2)
            }
            return
        }
        val rootPosition = stagePositionM ?: return
        val inverseRotation = rootQuaternion.conjugate()
        val scale = 1f / AvatarRig.DISPLAY_SCALE
        val solved = HashSet<HandSide>(2)
        val clampedSides = HashSet<HandSide>(1)
        for (side in HandSide.entries) {
            val chain = armChains[side] ?: continue
            val target = targets.firstOrNull { it.side == side }
            if (target == null) {
                restoreRestPose(chain, side)
                continue
            }
            val offset = target.positionM - Vec3(rootPosition.x, rootPosition.y, rootPosition.z)
            val localPosition = inverseRotation.rotate(offset) * scale
            val localRotation = (inverseRotation * target.rotation * AvatarHandBinding.PROP_ORIENTATION).normalized()
            val pose = ArmChainSolver.solve(chain.geometry, localPosition, localRotation) ?: continue
            if (pose.clamped) clampedSides += side
            val written = writeChain(chain, pose)
            if (written) {
                solved += side
                restingSides.remove(side)
            }
        }
        handsWithData = solved
        lastClampedSides = clampedSides
    }

    /**
     * 把一次求解结果写进三个节点（**只在旋转通道上**）。
     *
     * @return 三个节点都写成功时 `true`（任一失败只记日志，别让一条链写失败影响另一侧）
     */
    private fun writeChain(chain: ArmChain, pose: ArmChainPose): Boolean {
        val upper = writeRotation(chain.upper, pose.upperRotation) ?: return false
        val forearm = writeRotation(chain.forearm, pose.forearmRotation) ?: return false
        val hand = writeRotation(chain.hand, pose.handRotation) ?: return false
        return upper && forearm && hand
    }

    /**
     * 写一个节点的局部旋转。
     *
     * @return 写成功 `true`；节点没有 `TransformComponent` 或平台抛异常时 `null`（已记日志）
     */
    private fun writeRotation(entity: Entity, rotation: FlightQuat): Boolean? =
        runCatching {
            val transform = transformOf(entity) ?: return@runCatching false
            transform.setQuaternion(Quat(rotation.x, rotation.y, rotation.z, rotation.w))
            true
        }
            .onFailure { Log.w(TAG_AVATAR, "AVATAR: 手臂旋转写入失败（${entity.getName()}）-> ${it.message}") }
            .getOrNull()

    /**
     * 把一侧手臂放回静止姿势（没有手部数据 / 手部追踪没权限 / 手柄离手）。
     *
     * 只写一次：同一侧连续多帧没有数据时不再重复写（每帧写三个四元数没有收益）。
     */
    private fun restoreRestPose(chain: ArmChain, side: HandSide) {
        if (side in restingSides) return
        val written =
            runCatching {
                transformOf(chain.upper)?.setQuaternion(IDENTITY_QUAT)
                transformOf(chain.forearm)?.setQuaternion(IDENTITY_QUAT)
                transformOf(chain.hand)?.setQuaternion(IDENTITY_QUAT)
            }
                .onFailure { Log.w(TAG_AVATAR, "AVATAR: 手臂静止姿势写入失败（$side）-> ${it.message}") }
                .isSuccess
        if (written) {
            restingSides += side
            handsWithData = handsWithData - side
        }
    }

    /**
     * 每帧更新"头要不要藏"（**距离判据**，与观察方式无关）。
     *
     * 只在状态翻转时改显隐：整棵子树遍历约 6–8 层，不能每帧跑。
     *
     * @param eyeStageM 眼睛位置（米，Stage 坐标）；`null` = 平台还没给头姿
     */
    fun tickHeadVisibility(eyeStageM: Vec3?) {
        this.eyeStageM = eyeStageM
        applyHeadVisibility()
    }

    /**
     * 头中心在 Stage 坐标里的位置（米）。
     *
     * ```text
     * anchor = rootPos + R_root · (headPivotLocal × DISPLAY_SCALE)
     * ```
     *
     * 资产没有 `AvatarHeadPivot` 节点时退化成"脚下 + 身高 × 头心比例"（见
     * [AvatarRig.HEAD_ANCHOR_HEIGHT_FRACTION]）：玩家上传的第三方资产不会有这个节点。
     */
    fun headAnchorStageM(): Vec3? {
        val rootPosition = stagePositionM ?: return null
        val local =
            headPivotLocalM?.let { pivot -> pivot * AvatarRig.DISPLAY_SCALE }
                ?: Vec3(0f, AvatarRig.TARGET_HEIGHT_M.toFloat() * AvatarRig.HEAD_ANCHOR_HEIGHT_FRACTION, 0f)
        return Vec3(rootPosition.x, rootPosition.y, rootPosition.z) + rootQuaternion.rotate(local)
    }

    /** 本帧是否藏头（读数用）。 */
    val isHeadHidden: Boolean get() = headHidden

    /**
     * 一行头部读数（`avatar status` 用）：`头=藏 距离=0.24m 阈值=0.50m`。
     *
     * 它是"到底为什么看不见头"的可读判据：模拟器上不方便逐节点点选，
     * 但日志与回执能直接对上百米级/厘米级的距离。
     */
    fun headLine(): String = AvatarHeadVisibility.describe(eyeStageM, headAnchorStageM(), headHidden)

    /** 一行手臂读数（`avatar hand status` 用）：有数据的手 / 是否夹到可达边界。 */
    fun handLine(): String {
        val hands = if (handsWithData.isEmpty()) "无" else handsWithData.joinToString(",") { it.name }
        val chains = if (armChains.isEmpty()) "无" else armChains.keys.joinToString(",") { it.name }
        return "手=$hands 链=$chains 可达=${"%.2f".format(ArmChainSolver.REACH_FRACTION)}x " +
            "夹取=${if (lastClampedSides.isEmpty()) "无" else lastClampedSides.joinToString(",") { it.name }}"
    }

    /** 最近一次求解里"够不着、被夹到可达边界"的手（读数用）。 */
    private var lastClampedSides: Set<HandSide> = emptySet()

    /**
     * 按"整机可见 × 观察方式 × 头部距离"重写各部件显隐。
     *
     * 顺序是刻意的：先把整棵子树设成 [visible]，再逐个关掉该藏的部件。
     * 这样"资产里多了一个新部件"默认可见（宁可多看见，也不要悄悄丢一个部件），
     * 而旧资产（一个部件名都找不到）自然退化成"整机一起显隐"，不会崩。
     *
     * 最后一定要重新套一遍头部的距离判据：`setSubtreeVisible(root, ...)` 会把头也点亮。
     */
    private fun refreshVisibility() {
        if (partNodes.isEmpty()) {
            // 没拆过件的旧资产：只能整体显隐（V1 的降级分支）；头也无从单独藏
            setSubtreeVisible(root, visible)
            return
        }
        setSubtreeVisible(root, visible)
        if (!visible) return
        for (name in AvatarParts.hiddenParts(viewpoint)) {
            partNodes[name]?.let { setSubtreeVisible(it, false) }
        }
        applyHeadVisibility(force = true)
    }

    /**
     * 把"头藏不藏"落到部件上（唯一判据：[AvatarHeadVisibility]）。
     *
     * 只在翻转时写：显隐写入要遍历整棵子树（6–8 层），每帧跑一遍纯属浪费。
     */
    private fun applyHeadVisibility(force: Boolean = false) {
        if (partNodes.isEmpty()) return
        val hidden =
            AvatarHeadVisibility.hidden(
                eyeStageM = eyeStageM,
                headAnchorStageM = headAnchorStageM(),
                fallbackHidden = viewpoint == AvatarViewpoint.FIRST_PERSON,
            )
        if (!visible) {
            // 整机不可见时只记状态：真正的显隐由 [refreshVisibility] 统一关
            headHidden = hidden
            return
        }
        if (hidden == headHidden && !force) return
        headHidden = hidden
        for (name in AvatarParts.HEAD_PARTS) {
            partNodes[name]?.let { setSubtreeVisible(it, !hidden) }
        }
    }

    /**
     * 随身光源开关（`avatar lamp on|off`）。
     *
     * 注意它**不**跟 [setVisible] 走：第一人称隐藏身体时灯照常亮（玩家要的是"看不见自己、
     * 但四周被照亮"）。这条口径写在 [AvatarLampRig] 的类注释里。
     *
     * @param value `true` = 按当前强度点亮
     * @return 一行回执（形象没装配时由调用方处理，这里只管灯自身）
     */
    fun setLampEnabled(value: Boolean): String {
        val rig = lamp ?: return "avatar lamp：随身光没有挂上（本场景只有环境光）"
        rig.setEnabled(value)
        return "avatar lamp：${if (value) "点亮" else "熄灭"} ${rig.describe()}"
    }

    /**
     * 随身光源强度（原生量纲，`avatar lamp intensity <f>`）。
     *
     * @param value 期望强度；由 [com.spacetraveler.avatar.AvatarLamp.clampIntensity] 夹取
     * @return 一行回执（含夹取后的实际值）
     */
    fun setLampIntensity(value: Float): String {
        val rig = lamp ?: return "avatar lamp：随身光没有挂上（本场景只有环境光）"
        rig.setIntensity(value)
        return "avatar lamp：强度=${"%.1f".format(rig.intensity)}（请求=${"%.2f".format(value)}） ${rig.describe()}"
    }

    /** 随身光一行读数（`avatar status` 用）。 */
    fun lampLine(): String = lamp?.describe() ?: "未接入"

    /**
     * 一行部件读数（`avatar hand status` 用）：观察方式 / 找到的部件 / 正在藏谁 / 手臂链 / 头。
     *
     * 它是"第一人称到底藏对了没有"的**可读判据**：模拟器上不方便逐节点点选，
     * 但日志与回执能直接对上下表。
     */
    fun layoutLine(): String {
        val viewText = if (viewpoint == AvatarViewpoint.FIRST_PERSON) "第一人称" else "第三人称"
        val hidden = if (visible) AvatarParts.hiddenParts(viewpoint) else setOf("整机")
        return "观察=$viewText 可见=$visible 部件=${presentPartNames.size}/${AvatarParts.ALL.size} " +
            "隐藏=${hidden.joinToString(",")} 手=${handLine()} ${headLine()}"
    }

    /** 释放：销毁整机实体（片段 / 骨架 / 贴图随实体一起释放）。 */
    fun close() {
        controller = null
        // 灯是 root 的子节点：先单独销毁，再销毁 root（与 BUG-0091 同一条"先摘子资源"纪律）
        lamp?.close()
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_AVATAR, "AVATAR: 形象实体销毁失败 -> ${it.message}") }
        Log.i(TAG_AVATAR, "AVATAR: 形象已销毁")
    }

    /**
     * V1 探针：**骨架关节的局部旋转是否可写**（写完能否立刻读回同一个值）。
     *
     * ## 为什么需要它
     *
     * `avatar-and-locomotion.md` §7 的 V1 决定"手势"走哪条路：
     * 关节可写 ⇒ 将来能手部 IK / 逐指弯曲；不可写（或写了被动画系统立刻盖掉）⇒ 只能预烘焙手势片段。
     * 这条只能实测，官方文档没有"ECL 关节实体是否允许外部写变换"的说明。
     *
     * ## 判据
     *
     * 选一根必需骨（`J_Bip_L_Hand`，找不到就退到第一根存在的必需骨），
     * 把它的局部旋转改写成"绕 +Y 转 30°"，**立刻读回**并比较：
     * 读回值与该四元数的夹角 < 1° ⇒ 可写；否则不可写。读完**还原**原值。
     *
     * 只改一根骨、只改一帧、立刻还原：不播片段、不影响用户看到的姿态（除了那一帧可能抖一下）。
     *
     * @return 一行回执（含骨名 / 写前 / 写后 / 夹角 / 是否还原成功）
     */
    fun probeJointWritability(): String {
        val boneName = PROBE_BONE_NAMES.firstOrNull { name -> findBoneEntity(name) != null }
            ?: return "AVATAR-PROBE: 没找到探测骨（${PROBE_BONE_NAMES.joinToString("/")}）—— 跳过"
        val bone = findBoneEntity(boneName) ?: return "AVATAR-PROBE: 探测骨「$boneName」查找失败"
        val transform = transformOf(bone) ?: return "AVATAR-PROBE: 探测骨「$boneName」没有 TransformComponent"
        val before =
            runCatching { transform.quaternion }
                .onFailure { Log.w(TAG_AVATAR, "AVATAR-PROBE: 读局部旋转失败 -> ${it.message}") }
                .getOrNull()
                ?: return "AVATAR-PROBE: 读局部旋转失败（getQuaternion 不可用）"

        val expected = yawQuaternion(PROBE_YAW_RADIANS)
        val writeFailure = runCatching { transform.setQuaternion(expected) }.exceptionOrNull()
        if (writeFailure != null) {
            return "AVATAR-PROBE: 写局部旋转失败 -> ${writeFailure.message}"
        }
        val after =
            runCatching { transform.quaternion }
                .getOrNull()
                ?: return "AVATAR-PROBE: 写后读不回来（getQuaternion 不可用）"
        val restored =
            runCatching { transform.setQuaternion(before) }
                .onFailure { Log.w(TAG_AVATAR, "AVATAR-PROBE: 还原局部旋转失败 -> ${it.message}") }
                .isSuccess

        // 两个单位四元数的夹角：q 与 -q 表示同一旋转，所以取 |dot| 再折成角度。
        val dot = kotlin.math.abs(
            (after.x * expected.x + after.y * expected.y + after.z * expected.z + after.w * expected.w)
                .coerceIn(-1f, 1f),
        )
        val angleDeg = Math.toDegrees(2.0 * kotlin.math.acos(dot.coerceIn(-1f, 1f)))
        val writable = angleDeg <= PROBE_WRITABLE_TOLERANCE_DEG
        Log.i(
            TAG_AVATAR,
            "AVATAR-PROBE: 骨=$boneName 写前=(${before.x.fmt()},${before.y.fmt()},${before.z.fmt()},${before.w.fmt()}) " +
                "写后=(${after.x.fmt()},${after.y.fmt()},${after.z.fmt()},${after.w.fmt()}) " +
                "偏差=${"%.2f".format(angleDeg)}° 还原=$restored 结论=${if (writable) "关节可写（V1 通过）" else "关节不可写（V1 不通过）"}",
        )
        return "AVATAR-PROBE: 骨=$boneName 偏差=${"%.2f".format(angleDeg)}° 还原=$restored " +
            "结论=${if (writable) "关节可写（同一帧可读回）" else "关节不可写（手势只能预烘焙片段）"}"
    }

    /**
     * 布下**跨帧保持探针**（V1 第二段）：把探测骨写成固定姿态，之后每帧由 [tickJointHoldProbe] 读回。
     *
     * ## 为什么还需要这一段
     *
     * [probeJointWritability] 只在**同一帧**里写 → 读，能证明"平台不拒绝写入"，
     * 但不能证明这姿态能出画：骨骼动画若每帧重算关节变换，同帧读回是 0°、下一帧就被盖回原值。
     * 那时"手部 IK 直接写关节"这条路走不通，手势只能预烘焙片段（见 `avatar-and-locomotion.md` §7 V1）。
     *
     * 探针**不还原**，只在采样窗口结束时把原值写回去（窗口内原值被动画覆盖也无所谓）：
     * 一旦还原就会污染下一帧的读数。
     *
     * @param boneName 目标骨（null = 按 [PROBE_BONE_NAMES] 顺序取第一根存在的，默认手）
     * @param yawDegrees 写入的绕 +Y 偏航（度）；第三人称视觉取证用 60–90° 更明显
     * @param totalFrames 采样窗口（帧）。模拟器约 20–30 fps，默认 45 帧 ≈ 1.5–2.3 s
     * @return 一行回执（骨名 / 角度 / 帧数 / 下一步怎么读结论）
     */
    fun startJointHoldProbe(
        boneName: String? = null,
        yawDegrees: Float = PROBE_HOLD_YAW_DEGREES,
        totalFrames: Int = PROBE_HOLD_FRAMES,
    ): String {
        val resolvedName =
            boneName
                ?: PROBE_BONE_NAMES.firstOrNull { name -> findBoneEntity(name)?.let(::transformOf) != null }
                ?: return "AVATAR-PROBE: 没找到可写关节（${PROBE_BONE_NAMES.joinToString("/")}）—— 跳过"
        val transform =
            findBoneEntity(resolvedName)?.let(::transformOf)
                ?: return "AVATAR-PROBE: 找不到骨「$resolvedName」（节点名不匹配或没有 TransformComponent）"
        val original =
            runCatching { transform.quaternion }.getOrNull()
                ?: return "AVATAR-PROBE: 读局部旋转失败（quaternion 不可用）"
        val expected = yawQuaternion(Math.toRadians(yawDegrees.toDouble()).toFloat())
        val writeFailure = runCatching { transform.setQuaternion(expected) }.exceptionOrNull()
        if (writeFailure != null) {
            return "AVATAR-PROBE: 写局部旋转失败 -> ${writeFailure.message}"
        }
        holdProbe =
            JointHoldProbe(
                boneName = resolvedName,
                transform = transform,
                expected = expected,
                original = original,
                totalFrames = totalFrames.coerceAtLeast(1),
            )
        lastHoldReport = null
        return "AVATAR-PROBE-HOLD: 已布下 骨=$resolvedName 角度=${"%.0f".format(yawDegrees)}° " +
            "窗口=$totalFrames 帧（每帧读回；采样结束后发 `avatar probe report` 读结论）"
    }

    /**
     * 每帧推进跨帧保持探针。**调用点必须在动画写入之后**（[SurfaceWorldRig.applyAvatarPose] 里
     * `apply()` 之后），否则读到的是本帧动画还没算过的旧值，结论就没有意义。
     *
     * 采样窗口结束后把原值写回，并打一行 `AVATAR-PROBE-HOLD` 结论。
     */
    fun tickJointHoldProbe() {
        val probe = holdProbe ?: return
        val current = runCatching { probe.transform.quaternion }.getOrNull()
        if (current == null) {
            holdProbe = null
            lastHoldReport = "AVATAR-PROBE-HOLD: 读回失败（quaternion 不可用）—— 探针中止，骨=${probe.boneName}"
            return
        }
        val deviationDeg = angleBetweenDegrees(current, probe.expected)
        probe.sampledFrames += 1
        probe.maxDeviationDeg = maxOf(probe.maxDeviationDeg, deviationDeg)
        if (probe.sampledFrames == 1) probe.firstDeviationDeg = deviationDeg
        if (deviationDeg <= PROBE_WRITABLE_TOLERANCE_DEG) {
            probe.survivedFrames += 1
        } else if (probe.firstOverwriteFrame == null) {
            probe.firstOverwriteFrame = probe.sampledFrames
        }
        if (probe.sampledFrames < probe.totalFrames) return

        holdProbe = null
        val restored = runCatching { probe.transform.setQuaternion(probe.original) }.isSuccess
        val first = probe.firstOverwriteFrame
        val report =
            "AVATAR-PROBE-HOLD: 骨=${probe.boneName} 采样=${probe.sampledFrames}帧 " +
                "保持=${probe.survivedFrames}帧 首次偏离=${first?.let { "第${it}帧" } ?: "无"} " +
                "首帧偏差=${"%.2f".format(probe.firstDeviationDeg)}° " +
                "最大偏差=${"%.2f".format(probe.maxDeviationDeg)}° 还原=$restored " +
                "结论=${
                    if (first == null) {
                        "写入跨帧保持（动画系统不重算关节局部旋转）"
                    } else {
                        "写入被动画系统覆盖（关节不能逐帧当 IK 用）"
                    }
                }"
        lastHoldReport = report
        Log.i(TAG_AVATAR, report)
    }

    /** 跨帧保持探针的结论（没跑完时给出进度，读不出时说明下一步）。 */
    fun jointHoldReportLine(): String =
        lastHoldReport
            ?: holdProbe?.let { "AVATAR-PROBE-HOLD: 还在采样（已 ${it.sampledFrames}/${it.totalFrames} 帧），稍后再发一次" }
            ?: "AVATAR-PROBE-HOLD: 还没有结果（先发 `avatar probe`，等约 2 秒）"

    /** 按节点名在整棵子树里找第一个实体；找不到返回 `null`。 */
    private fun findBoneEntity(name: String): Entity? {
        val pending = ArrayDeque<Entity>()
        pending.addLast(model)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (runCatching { current.getName() }.getOrNull() == name) return current
            for (child in current.getChildren()) pending.addLast(child)
        }
        return null
    }

    /** 播放一个片段（找不到就记一条警告，不抛）。 */
    private fun playClip(output: AvatarMotionOutput) {
        val resource = clips[output.clip.clipName]
        if (resource == null) {
            Log.w(TAG_AVATAR, "AVATAR: 资产里没有片段「${output.clip.clipName}」，形象保持静态")
            return
        }
        val target = skeletonRoots.firstOrNull() ?: model
        val config =
            AnimationPlayConfig(
                transitionDuration = AvatarRig.CROSSFADE_SECONDS,
                transitionMode = AnimationTransitionMode.CROSSFADE,
            )
        controller =
            runCatching { target.playAnimation(resource, config) }
                .onFailure { Log.w(TAG_AVATAR, "AVATAR: 片段播放失败（${output.clip.clipName}）-> ${it.message}") }
                .getOrNull()
        currentClipName = output.clip.clipName
        Log.i(
            TAG_AVATAR,
            "AVATAR: 播放 anim=${output.clip.clipName}（${output.clip.designName}）时长=" +
                "${"%.2f".format(output.clip.cycleSeconds)}s 速率=${"%.2f".format(output.playbackRate)} " +
                "循环=${output.clip.loops} 骨架根=${skeletonRoots.size}",
        )
    }

    companion object {

        /**
         * 加载并装配（**初始不可见**）。
         *
         * 失败返回 `null` 并打日志：地表照常能走，只是看不到自己的形象（降级而不是崩）。
         *
         * @param content 地表世界的场景内容容器
         */
        suspend fun load(content: SpatialViewContent): AvatarRigEntity? {
            val model =
                runCatching { Entity.loadSuspend(AvatarRig.ASSET_PATH) }
                    .onFailure {
                        Log.w(TAG_AVATAR, "AVATAR: 形象加载失败（本场景不显示形象）-> ${it.message}")
                    }
                    .getOrNull()
                    ?: return null
            return runCatching { build(content, model) }
                .onFailure {
                    Log.w(TAG_AVATAR, "AVATAR: 形象装配失败（本场景不显示形象）-> ${it.message}")
                    runCatching { model.destroy() }
                }
                .getOrNull()
        }

        private fun build(content: SpatialViewContent, model: Entity): AvatarRigEntity {
            model.setName("AvatarModel")
            val root = Entity().apply { setName("Avatar") }
            root.addChild(model)
            content.addEntity(root)

            // 缩放只写在 GLB 那一层：容器恒 1（手 / 提示这类世界米物件将来挂在容器下）
            transformOf(model)?.setScaleVector(
                Vector3(AvatarRig.DISPLAY_SCALE, AvatarRig.DISPLAY_SCALE, AvatarRig.DISPLAY_SCALE),
            )
            setSubtreeVisible(root, false)

            // 部件节点：按名字找（构建脚本写进去的名字，唯一口径在 `AvatarParts`）
            val partNodes = LinkedHashMap<String, Entity>()
            for (name in AvatarParts.ALL) {
                findEntityNamed(model, name)?.let { partNodes[name] = it }
            }
            val armChains = buildArmChains(partNodes)
            val headPivotLocalM = partNodes[AvatarParts.HEAD_PIVOT]?.let(::modelLocalPosition)

            val skeletonRoots =
                runCatching { model.findSkeletonRootEntity(true).toList() }
                    .onFailure { Log.w(TAG_AVATAR, "AVATAR: 骨骼根查找失败 -> ${it.message}") }
                    .getOrDefault(emptyList())
            val clips =
                runCatching {
                    (skeletonRoots.flatMap { it.getAnimationResources().toList() }
                        .ifEmpty { model.getAnimationResources().toList() })
                        .associateBy { it.getName() }
                }
                    .onFailure { Log.w(TAG_AVATAR, "AVATAR: 片段枚举失败 -> ${it.message}") }
                    .getOrDefault(emptyMap())
            val nowBones = runCatching { boneNames(model) }.getOrDefault(emptyList())
            val missingRequired = AvatarRig.Bones.REQUIRED.filterNot { it in nowBones }
            // 随身光挂在容器下（scale = 1）：GLB 带 1.6× 身高缩放，挂上去会被二次放大
            val lamp = AvatarLampRig.attach(root)
            val missingParts = AvatarParts.ALL - partNodes.keys
            Log.i(
                TAG_AVATAR,
                "AVATAR: 形象已加载 骨架根=${skeletonRoots.size} 片段=${clips.keys} " +
                    "部件=${partNodes.keys} 缺部件=${missingParts.ifEmpty { listOf("无") }} " +
                    "手臂链=${
                        armChains.entries.joinToString(", ") { (side, chain) ->
                            "$side(上臂=${"%.3f".format(chain.geometry.upperArmLengthM)}m " +
                                "前臂=${"%.3f".format(chain.geometry.forearmLengthM)}m)"
                        }.ifEmpty { "无" }
                    } 头锚=${headPivotLocalM ?: "缺（用身高比例降级）"} " +
                    "缺必需骨=${missingRequired.ifEmpty { listOf("无") }} " +
                    "缩放=${AvatarRig.DISPLAY_SCALE} 随身光=${if (lamp == null) "未接入" else "已挂"}",
            )
            return AvatarRigEntity(
                root = root,
                model = model,
                skeletonRoots = skeletonRoots,
                clips = clips,
                partNodes = partNodes,
                armChains = armChains,
                headPivotLocalM = headPivotLocalM,
                lamp = lamp,
            ).also { it.missingBones = missingRequired }
        }

        /**
         * 装配两侧刚性手臂链：三个节点 + 从节点平移回读的静止尺寸。
         *
         * ## 为什么从节点回读，而不是写常量
         *
         * 肩 / 肘 / 腕的位置与两段长度是**资产属性**（换形象就变）。它们在 GLB 里正好是
         * 三层节点的静止平移（构建脚本 `build_avatar_fp_rig.py` 烘的），读一次就够，
         * 不必在 Kotlin 里再抄一份（抄了就一定会漂）。
         *
         * ## 缺节点时
         *
         * 该侧不建链（`armChains` 里没有这一侧）：`applyHands` 会跳过它，手臂保持静止姿势。
         */
        private fun buildArmChains(partNodes: Map<String, Entity>): Map<HandSide, ArmChain> {
            val names =
                mapOf(
                    HandSide.LEFT to Triple(AvatarParts.UPPER_ARM_LEFT, AvatarParts.FOREARM_LEFT, AvatarParts.HAND_LEFT),
                    HandSide.RIGHT to Triple(AvatarParts.UPPER_ARM_RIGHT, AvatarParts.FOREARM_RIGHT, AvatarParts.HAND_RIGHT),
                )
            val chains = LinkedHashMap<HandSide, ArmChain>()
            for ((side, nodes) in names) {
                val upper = partNodes[nodes.first] ?: continue
                val forearm = partNodes[nodes.second] ?: continue
                val hand = partNodes[nodes.third] ?: continue
                // 上臂的平移就是肩（模型空间）；前臂 / 手的平移是相对父节点的静止偏移
                val shoulder = modelLocalPosition(upper) ?: continue
                val elbowOffset = modelLocalPosition(forearm) ?: continue
                val wristOffset = modelLocalPosition(hand) ?: continue
                val geometry =
                    ArmChainGeometry(
                        shoulderM = shoulder,
                        upperArmLengthM = elbowOffset.length(),
                        forearmLengthM = wristOffset.length(),
                        restUpperArmDirection = elbowOffset.normalized(),
                        restForearmDirection = wristOffset.normalized(),
                    )
                if (!geometry.isUsable()) {
                    Log.w(TAG_AVATAR, "AVATAR: $side 手臂链的节点平移不可用（上臂/前臂长度退化），该侧手臂保持静止")
                    continue
                }
                chains[side] = ArmChain(upper, forearm, hand, geometry)
            }
            return chains
        }

        /**
         * 读一个节点的本地平移（米）。读不到返回 `null`。
         *
         * 只用于**装配时**回读静止尺寸 / 头锚点，不进每帧路径。
         */
        private fun modelLocalPosition(entity: Entity): Vec3? =
            runCatching {
                transformOf(entity)?.position?.let { Vec3(it.x, it.y, it.z) }
            }
                .onFailure { Log.w(TAG_AVATAR, "AVATAR: 读节点平移失败（${entity.getName()}）-> ${it.message}") }
                .getOrNull()

        /**
         * 按节点名在整棵子树里找第一个实体；找不到返回 `null`。
         *
         * 平台没有"按名字取实体"的 API，只能逐层遍历（深度约 6–8 层）。
         * 只在装配时调一次，不进每帧路径。
         */
        private fun findEntityNamed(rootEntity: Entity, name: String): Entity? {
            val pending = ArrayDeque<Entity>()
            pending.addLast(rootEntity)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                if (runCatching { current.getName() }.getOrNull() == name) return current
                for (child in current.getChildren()) pending.addLast(child)
            }
            return null
        }

        /**
         * 实体子树里的节点名集合。
         *
         * 平台没有"列出骨骼"的 API（`findSkeletonRootEntity` 只给根），所以骨名只能按节点名读：
         * glTF 的关节就是普通节点，名字原样保留。这里只用于**日志与体检**，不参与摆放。
         */
        private fun boneNames(entity: Entity): List<String> {
            val names = ArrayList<String>()
            val pending = ArrayDeque<Entity>()
            pending.addLast(entity)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                // `getName()` 是平台上的普通函数（不是 Kotlin 属性），所以不能写 `current.name`
                val nodeName = runCatching { current.getName() }.getOrNull()
                if (!nodeName.isNullOrBlank()) names.add(nodeName)
                for (child in current.getChildren()) pending.addLast(child)
            }
            return names
        }
    }
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 单位四元数的平台写法（"回到静止姿势"用）。 */
private val IDENTITY_QUAT: Quat = Quat(0f, 0f, 0f, 1f)

/** 探针候选骨（按顺序取第一根存在的）：手是最能代表"将来要逐指做手势"的那根。 */
private val PROBE_BONE_NAMES = listOf(
    AvatarRig.Bones.HAND_L,
    AvatarRig.Bones.HEAD,
    AvatarRig.Bones.SPINE,
)

/** 探针写入的偏航角（弧度）：30° 足够大（不会被浮点误差吃掉），又小到不会让手翻折。 */
private const val PROBE_YAW_RADIANS = (Math.PI / 6.0).toFloat()

/**
 * 跨帧保持探针的默认写入角度（度）。
 *
 * 30°：手部 / 头部在这个角度下"能看出转了"，又不会让关节翻折；
 * 视觉取证（第三人称看形象）要更明显时可传 60–90°。
 */
private const val PROBE_HOLD_YAW_DEGREES = 30f

/**
 * 跨帧保持探针的采样窗口（帧）。
 *
 * 45 帧：模拟器实测 20–30 fps ⇒ 1.5–2.3 s，足够跨过"动画每帧重算"的那一秒；
 * 再长会拖慢调试回合，再短可能落在同一批动画更新之间（读数会显得"一直保持"的假象）。
 */
private const val PROBE_HOLD_FRAMES = 45

/**
 * 一侧刚性手臂链：三个节点 + 静止尺寸（[AvatarRigEntity] 内部用）。
 *
 * 节点的父子关系由 GLB 决定（上臂 → 前臂 → 手），这里只持有引用：
 * 运行时写旋转的顺序无关，因为三个旋转都是各自相对父节点的绝对局部旋转。
 */
private class ArmChain(
    /** 上臂节点（枢轴 = 肩，父节点是模型根）。 */
    val upper: Entity,
    /** 前臂节点（枢轴 = 肘，父节点是上臂）。 */
    val forearm: Entity,
    /** 手节点（枢轴 = 腕，父节点是前臂）。 */
    val hand: Entity,
    /** 从三层节点平移回读的静止尺寸。 */
    val geometry: ArmChainGeometry,
)

/**
 * 跨帧保持探针的采样状态（[AvatarRigEntity] 内部用；可变字段的唯一写者是主线程 [AvatarRigEntity.tickJointHoldProbe]）。
 */
private class JointHoldProbe(
    /** 探测骨名（日志与结论用）。 */
    val boneName: String,
    /** 探测骨变换组件（读写对象）。 */
    val transform: TransformComponent,
    /** 写进去的局部旋转（单位四元数）。 */
    val expected: Quat,
    /** 写之前读到的原值，窗口结束时还原。 */
    val original: Quat,
    /** 采样窗口（帧）。 */
    val totalFrames: Int,
) {
    /** 已采样帧数。 */
    var sampledFrames: Int = 0

    /** 偏差仍在容差内的帧数。 */
    var survivedFrames: Int = 0

    /** 首次偏离（被动画覆盖）的帧序号，1 起；`null` = 一直保持。 */
    var firstOverwriteFrame: Int? = null

    /** 第一帧的偏差（度）——判断"动画下一帧就把写值盖了"看这个最快。 */
    var firstDeviationDeg: Double = 0.0

    /** 窗口内的最大偏差（度）。 */
    var maxDeviationDeg: Double = 0.0
}

/**
 * 两个单位四元数的夹角（度）。`q` 与 `-q` 表示同一旋转，所以先取 `|dot|`：
 * 不取的话，动画把四元数取反就会被误判成"偏差 30°"。
 */
private fun angleBetweenDegrees(a: Quat, b: Quat): Double {
    val dot = kotlin.math.abs((a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w).coerceIn(-1f, 1f))
    return Math.toDegrees(2.0 * kotlin.math.acos(dot))
}

/**
 * "写进去的值等于读回来的值"的容差（度）。
 *
 * 1°：远大于平台可能的浮点误差（1e-6 级），又远小于"写入被忽略"（那时偏差是 30°）。
 */
private const val PROBE_WRITABLE_TOLERANCE_DEG = 1.0

/** 四元数分量的日志格式（4 位小数够看出"写进去了没有"）。 */
private fun Float.fmt(): String = "%.4f".format(this)

/** 绕 +Y 的偏航四元数（弧度）。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}

/** 单实体显隐（网格常在子节点上，所以显隐必须走整棵子树）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        .onFailure { Log.w(TAG_AVATAR, "AVATAR: 可见性写入失败 -> ${it.message}") }
}

/** 整棵子树显隐（深度 = 骨架层级，约 6–8 层，只在翻转时走）。 */
private fun setSubtreeVisible(root: Entity, visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        setEntityVisible(current, visible)
        for (child in current.getChildren()) pending.addLast(child)
    }
}
