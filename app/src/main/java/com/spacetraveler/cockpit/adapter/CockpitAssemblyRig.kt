package com.spacetraveler.cockpit.adapter

import com.spacetraveler.platform.addRoomEntity
import android.content.Context
import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.cockpit.CockpitAttitudeDisplay
import com.spacetraveler.cockpit.CockpitControlDeck
import com.spacetraveler.cockpit.CockpitControlLayout
import com.spacetraveler.cockpit.CockpitGearDisplay
import com.spacetraveler.cockpit.CockpitGrabEnvelope
import com.spacetraveler.cockpit.LeverShellMotion
import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.cockpit.CockpitStickDeflection
import com.spacetraveler.cockpit.CockpitStickMode
import com.spacetraveler.cockpit.CockpitStickMotion
import com.spacetraveler.cockpit.CockpitThrottleMotion
import com.spacetraveler.cockpit.CockpitShellAsset
import com.spacetraveler.cockpit.adapter.panel.CockpitControlPanelEntity
import com.spacetraveler.cockpit.adapter.panel.CockpitControlPanelRig
import com.spacetraveler.cockpit.adapter.panel.CockpitControlSurface
import com.spacetraveler.cockpit.CockpitWireAsset
import com.spacetraveler.cockpit.ShipShell
import com.spacetraveler.cockpit.ShipWireframe
import com.spacetraveler.cockpit.liftedBy
import com.spacetraveler.cockpit.shiftedBy
import com.spacetraveler.debug.probe.cockpit.CockpitTrayProbe
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.cockpit.TargetLabelFacing
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.toVector3
import com.spacetraveler.hud.orthogonalUp
import com.spacetraveler.hud.HudCelestialPage
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.adapter.HudCelestialModelRig
import com.spacetraveler.navsphere.NavTargetReadout
import com.spacetraveler.navsphere.adapter.NavTargetReadoutQuad
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabPart
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * **座舱操作三件套**（中央仪表台 + 速度推杆 + 飞行摇杆）的装配根与每帧驱动。
 *
 * ## 一帧写什么（全部写在 `TransformComponent` 上）
 *
 * | 件 | 节点 | 写什么 | 依据 |
 * | --- | --- | --- | --- |
 * | 速度推杆 | `ThrottleSlide` | **只写位置** `(0, 0, z)`，`z = +0.070 − 0.140 × 杆位` | `design/flight-controls-model-motion.md` §3 |
 * | 飞行摇杆 | `StickPivot` | **只写旋转** `qX(pitch) · qZ(−yaw)`，每轴 ±18° | 同上 §4 |
 * | 仪表台托盘 | 子实体 | 目标全息投影 / 小飞船姿态 + 起落架折角 | `CockpitConsoleTrays` |
 *
 * 三个"不要"：不给摇杆写位置（球心 0.086 在节点 `matrix` 上，写位置会把杆挪走）、
 * 不给推杆写 x / y、不累乘四元数（每帧从输入重算，松手回正后才不会漂）。
 *
 * ## 为什么模型层不夹"该不该在这个值"
 *
 * 杆位与姿态的权威限位在功能层（`ThrottleLever` / `FlightInputState`），这里只做
 * `coerceIn` 兜底。夹两次会让"平板拖到底但船没到越界档"这类不一致无法定位。
 */
class CockpitAssemblyRig private constructor(
    private val consoleRoot: Entity,
    private val throttleRoot: Entity,
    private val stickRoot: Entity,
    private val slide: TransformComponent?,
    private val pivot: TransformComponent?,
    private val trays: CockpitConsoleTrays?,
    private val targetRoot: Entity,
    private val targetModel: HudCelestialModelRig?,
    private val targetText: NavTargetReadoutQuad?,
    private val consoleScreen: CockpitConsoleScreenRig?,
    /**
     * 推杆**模型实体**（底座模型的根；`ThrottleSlide` 在它下面）。
     *
     * 震动只挪它、不挪 `throttleRoot`：抓握壳 / 自锁定摆位 / 存档坐标都读根实体，
     * 根不动时"震 1.8 mm"不会被写进玩家布置好的位置（见 [applyThrottleShake]）。
     */
    private val throttleModel: Entity?,
    private val throttleScale: List<CockpitControlPanelEntity>,
    /** 两块按钮面板（`null` = 没建出来；按钮不显示，飞行照常）。 */
    private val controlPanels: CockpitControlPanelRig?,
) {

    /** 姿态显示（有状态：一阶低通 + 松手回正）。 */
    private val attitude = CockpitAttitudeDisplay()
    private val feedback = throttleModel?.let { ThrottleFeedbackRig(throttleRoot, it) }

    /** 起落架收放（有状态：线性推进）。 */
    private val gear = CockpitGearDisplay()

    /**
     * 座舱操作件的编排（推杆卡位 / 震动 / 速度按钮 / 摇杆模式 / 按钮反馈）。
     *
     * 跟装配同生共死：闸与按钮命令都带状态，跨一轮装配留着会让下一帧先跳一次杆位。
     * 放在这里而不是组合根：`HostBudgetRules` 锁着组合根的字段数，而这几样状态
     * 全部只服务座舱这一棵树，装配体本来就是它们的持有者。
     */
    internal var controls = CockpitControlDeck()

    /** 上一帧写进去的杆位（只用于日志与 `status`，不参与计算）。 */
    private var lastLever: Float = Float.NaN

    /** 上一帧的显示角（`status` 用）。 */
    private var lastAngles: CockpitAttitudeDisplay.Angles = CockpitAttitudeDisplay.Angles()

    /**
     * 上一帧喂给实体杆模型的**两轴偏折**（只用于 `status`，不参与计算）。
     *
     * 必须有这个读数：`摇杆角` 是四元数的**总角**，俯仰 18° 与横倾 18° 读出来一模一样，
     * 于是"滚转 / 横移模式下杆有没有横向倒"在日志里分不出来（用户 2026-12-09 第 1 / 2 条）。
     */
    private var lastStickDeflection: CockpitStickDeflection = CockpitStickDeflection.CENTER
    private var lastStickMode = CockpitStickMode.TURN

    /** 关节是否都拿到了（缺一个就是这个方案在资产侧没对齐）。 */
    val jointsAvailable: Boolean get() = slide != null && pivot != null

    /**
     * 摇杆杆身相对装配根的**枢轴倾斜**（局部 → 装配根）；没有 `pivot` 时为 `null`。
     *
     * 抓握壳要用它：杆身被推到 ±18° 时，握把顶端位移最多约 4 cm，
     * 壳留在竖直位置就会"看得见的杆身抓不到、杆旁边的空气抓得到"（BUG-0331）。
     */
    fun stickLeverTiltLocal(): FlightQuat? =
        pivot?.quaternion?.let { FlightQuat(it.x, it.y, it.z, it.w).normalized() }

    /** 摇杆枢轴在装配根局部的支点（米，`y` = 杆身根部）；没有 `pivot` 时为 `null`。 */
    fun stickPivotLocalM(): Vec3? =
        pivot?.position?.let { Vec3(it.x, it.y, it.z) }

    /**
     * 推杆滑架当前在装配根局部的 Z 偏移（米，`+` 拉、`−` 推）。
     *
     * 与 `CockpitThrottleMotion.slideOffsetM` 同源，但这里读**关节实际写进去的值**：
     * 抓握壳必须跟着滑架走，不能按"杆位应该是多少"再算一遍（两者会差一帧）。
     */
    fun throttleSlideOffsetLocalM(): Float = slide?.position?.z ?: 0f

    /** 读取本帧写回模型的关节和底座，返回与抓握壳、控制器一致的房间局部坐标。 */
    internal fun gripPositionM(throttle: Boolean): Vec3? {
        val root = if (throttle) throttleRoot else stickRoot
        val transform = root.components[TransformComponent::class.java] ?: return null
        val origin = transform.position
        val rotation = transform.quaternion
        val motion = if (throttle) LeverShellMotion(slideOffsetM = throttleSlideOffsetLocalM())
            else LeverShellMotion(pivotM = stickPivotLocalM(), tilt = stickLeverTiltLocal() ?: FlightQuat.IDENTITY)
        var local = CockpitGrabEnvelope.gripLocalM(throttle, motion)
        if (throttle) {
            throttleModel?.components?.get(TransformComponent::class.java)?.position?.let {
                local += Vec3(it.x, it.y, it.z)
            }
        }
        return Vec3(origin.x, origin.y, origin.z) +
            FlightQuat(rotation.x, rotation.y, rotation.z, rotation.w).normalized().rotate(local)
    }

    /** 右托盘模型是否可用。 */
    val hasTrays: Boolean get() = trays != null

    /** 中间屏是否建出来了（`false` = 网格 / 材质不可用，仪表台照常显示）。 */
    val hasConsoleScreen: Boolean get() = consoleScreen != null

    /**
     * 中间屏的内容**不需要在这里推**（2026-12-04 起是平台 Compose 面板）。
     *
     * 旧实现每帧把 [com.spacetraveler.cockpit.ConsoleScreenPage] 交给后台光栅化器烘一张贴图；
     * 现在是宿主把同一份页面写进 `State<ConsoleScreenPage?>`，由 Compose 自己重组。
     * 面板实体的位姿也只在建出来 / 调试偏移时才写（它是 `consoleRoot` 的子实体，
     * 仪表台被抓握搬动时由平台一层矩阵带过来，不需要每帧重算）。
     */

    /**
     * 把"仪表台这一整棵子树该不该画"转给中间屏（遮挡判定 / hud-4 收起调用）。
     *
     * 中间屏是 `consoleRoot` 的子实体，但它的 `isVisible` 只由
     * [CockpitConsoleScreenRig] 自己写（否则 4 Hz 的遮挡判定会把调试显隐抹掉）。
     * 所以遮挡判定不直接写它，而是把父级结论转到这里，由那边相乘。
     *
     * @param visible `true` = 仪表台可见
     */
    fun setConsoleScreenParentVisible(visible: Boolean) {
        consoleScreen?.setParentVisible(visible)
        if (!visible) labelFacing.hide()
        val show = visible && summonVisible
        if (targetRoot.enabled != show) targetRoot.enabled = show
    }

    /**
     * 调试通道入口：改中间屏的显隐 / 偏移 / 旧贴图外框。
     *
     * @param visible `null` = 不改
     * @param shift （右, 上, 法线）米；`null` = 不改
     * @param frame `null` = 不改；平台面板没有贴图边缘，`true` 只记日志
     * @param panelScale `null` = 不改；面板世界尺寸倍数（标定用）
     * @return 一行读数；屏没建出来时返回说明
     */
    fun debugConsoleScreen(
        visible: Boolean?,
        shift: com.spacetraveler.math.Vec3?,
        frame: Boolean? = null,
        panelScale: Float? = null,
    ): String {
        if (!hasConsoleScreen) return "COCKPIT: 中间屏还没建立（面板实体未就绪或承载盒建失败）"
        return consoleScreen!!.applyDebug(visible, shift, frame, panelScale)
    }

    /**
     * 一条 Stage 射线打到中间屏上的 UV（用于点击）。
     *
     * 仪表台根只有平移 + 绕 Y 转，所以逆变换就是"减去根位置、再转根四元数的共轭"。
     *
     * @param originStageM 射线起点（Stage 米）
     * @param directionStage 射线方向（Stage；不必归一化）
     * @return 屏幕 UV；没打中屏幕返回 `null`
     */
    fun consoleScreenPointAt(
        originStageM: Vector3,
        directionStage: Vector3,
    ): com.spacetraveler.cockpit.ConsoleScreenLayout.Point? {
        val transform = consoleRoot.components[TransformComponent::class.java] ?: return null
        val localOrigin = rotateByInverse(transform.quaternion, originStageM - transform.position)
        val localDirection = rotateByInverse(transform.quaternion, directionStage)
        return com.spacetraveler.cockpit.ConsoleScreenLayout.pointAtRay(
            com.spacetraveler.math.Vec3(localOrigin.x, localOrigin.y, localOrigin.z),
            com.spacetraveler.math.Vec3(localDirection.x, localDirection.y, localDirection.z),
        )
    }

    /**
     * 中间屏**手柄指向点**的每帧摆位。
     *
     * 2026-12-04 起中间屏是平台面板，指向点由**平台系统光标**绘制（与平板同一套样式），
     * 本类不再自绘 3D 光标，因此这个入口已删除。
     */

    /**
     * 用四元数的**共轭**旋转一个 SDK 向量（世界 → 本实体局部）。
     *
     * SDK 6.2.8 的 `Quat` 没有公开 `rotate`，所以按 `v' = v + 2·u×(u×v + w·v)` 手写，
     * 其中 `u` 取 `(-x, -y, -z)`（共轭）。
     */
    private fun rotateByInverse(rotation: Quat, value: Vector3): Vector3 {
        val ux = -rotation.x
        val uy = -rotation.y
        val uz = -rotation.z
        val uw = rotation.w
        // t = 2·(u × v)
        val tx = 2f * (uy * value.z - uz * value.y)
        val ty = 2f * (uz * value.x - ux * value.z)
        val tz = 2f * (ux * value.y - uy * value.x)
        // v' = v + w·t + u × t
        return Vector3(
            value.x + uw * tx + (uy * tz - uz * ty),
            value.y + uw * ty + (uz * tx - ux * tz),
            value.z + uw * tz + (ux * ty - uy * tx),
        )
    }

    /** 中间屏的一行状态读数（`cockpit status`）。 */
    fun describeConsoleScreen(): String = consoleScreen?.describe() ?: "中间屏=未建立"

    /**
     * 三件套的**可抓握部位**登记（抓握适配层按部位 id 找根实体，不自己判断"这是不是推杆"）。
     *
     * 每件登记两个部位（用户 2026-12-07 补充需求）：
     * - **杆 / 推杆**（`*.lever`）是**即时抓握**：手贴上去握拳即抓住，只驱动关节；
     * - **底座 / 整体**是**自锁定抓握**：握拳重合 3 s 抓住整件，平移 + 旋转，松手锁定。
     *
     * 抓握点在装配根坐标里的偏置按 v3 资产实测包络（`cockpit/SOURCE.md`）：
     * 摇杆球心 `y = 0.086`、总高 0.29 ⇒ 杆的抓握点在 `y ≈ 0.19`；
     * 推杆总高 0.20、滑架在顶部 ⇒ 推杆抓握点在 `y ≈ 0.15`；
     * 底座抓握点贴近底面（`y ≈ 0.04`），仪表台取屏幕中段（`y ≈ 0.117`）。
     *
     * 抓握**区域**不在这里取半径：每个部位的形状登记在
     * [`CockpitGrabEnvelope`]（杆 = 胶囊、底座 / 仪表台 = 长方体），此处只给
     * "手相对哪个点移动"这个原点（即时杆的位移换算要用它）。
     */
    fun grabFixtures(): List<GrabFixture> =
        listOf(
            GrabFixture(GrabCatalog.throttle, throttleRoot, Vector3(0f, 0.04f, 0f)),
            GrabFixture(GrabCatalog.throttleLever, throttleRoot, Vector3(0f, 0.15f, 0f)),
            GrabFixture(GrabCatalog.joystick, stickRoot, Vector3(0f, 0.05f, 0f)),
            GrabFixture(GrabCatalog.joystickLever, stickRoot, Vector3(0f, 0.19f, 0f)),
            GrabFixture(GrabCatalog.console, consoleRoot, Vector3(0f, CockpitLayout.CONSOLE_LIFT_M, 0f)),
        )

    /** 按 id 找可抓握实体（找不到返回 `null`）。 */
    fun grabFixture(id: String): GrabFixture? = grabFixtures().firstOrNull { it.id == id }

    /**
     * 三件套整体的**世界位置中心**（米，Stage 坐标）。
     *
     * 用三件根的算术平均，而不是装配根的位置：装配根只是资产的组织节点，
     * 玩家眼里"这一套东西在哪"由三件实体决定。任一缺变换时返回 `null`
     * （资产没加载完 / 平台不认这个节点）。
     */
    fun gearCenterM(): Vector3? {
        // 每件只取一次：同一件登记了多个部位（杆 + 底座），按部位取会重复计数
        val positions = grabFixtures().distinctBy { it.part.ownerId }.mapNotNull { it.positionM() }
        if (positions.size != 3) return null
        var x = 0f
        var y = 0f
        var z = 0f
        for (position in positions) {
            x += position.x
            y += position.y
            z += position.z
        }
        return Vector3(x / 3f, y / 3f, z / 3f)
    }

    /** 单件微调不会改变上次整体放置的朝向。 */
    var gearRotation: FlightQuat = FlightQuat.IDENTITY
        private set

    /** 按整组底座均值和偏航摆放，保持仪表台与两杆之间的相对朝向。 */
    fun moveGearTo(targetM: Vec3, yawRadians: Float): String {
        val roots = CockpitLayout.gearRootsAt(targetM, yawRadians = yawRadians)
        placeRoot(consoleRoot, roots.consoleM, CockpitLayout.CONSOLE_YAW_RADIANS + yawRadians)
        placeRoot(throttleRoot, roots.throttleM, CockpitLayout.CONTROLS_YAW_RADIANS + yawRadians)
        placeRoot(stickRoot, roots.joystickM, CockpitLayout.CONTROLS_YAW_RADIANS + yawRadians)
        gearRotation = FlightQuat.fromAxisAngle(Vec3.UP, yawRadians)
        return "（三件套底座中心=${targetM.describe()}，偏航=%.1f°）".format(Locale.US, Math.toDegrees(yawRadians.toDouble()))
    }

    /**
     * 每帧推进三件套。
     *
     * @param lever 杆位 `0..1`（0.5 = 零速；来自 `FlightControl.throttleLever()`）
     * @param pitchInput 俯仰输入 `-1..1`（+1 = 抬头）
     * @param yawInput 偏航输入 `-1..1`（+1 = 右转）
     * @param rollInput 翻滚输入 `-1..1`（+1 = 右翻滚；实体杆在滚转模式下驱动它）
     * @param stickDeflection 实体杆**模型**的两轴偏折（画面用）；模式不同也永远两轴都有值，
     *   见 [CockpitStickMapping.visualDeflection]。**不能再传 `yawInput`**：滚转 / 横移模式里
     *   偏航恒为 0，杆会僵在中间（用户 2026-12-09 实测）
     * @param gearDeployed `true` = 起落架应放下（降落 / 地面）；`false` = 收起
     * @param deltaSeconds 帧间隔（秒）
     */
    fun update(
        lever: Float,
        pitchInput: Float,
        yawInput: Float,
        rollInput: Float,
        stickDeflection: CockpitStickDeflection,
        gearDeployed: Boolean,
        deltaSeconds: Float,
    ) {
        if (lever.isFinite()) lastLever = lever
        lastStickDeflection = stickDeflection
        slide?.setPosition(Vector3(0f, 0f, CockpitThrottleMotion.slideOffsetM(lastLeverOrRest())))
        pivot?.setQuaternion(
            CockpitStickMotion
                .rotationForInputs(stickDeflection.pitch, stickDeflection.lateral)
                .toSdkQuat(),
        )

        gear.update(gearDeployed, deltaSeconds)
        lastAngles = attitude.update(pitchInput, yawInput, rollInput, deltaSeconds)
        trays?.applyShip(lastAngles, gear.current())
        // 按钮面板：命中几何每帧用底座当前位姿重算（搬完底座仍然点得中），
        // 贴图换绑也在这里做（主线程 O(1)）。
        controlPanels?.updatePoses()
        controlPanels?.pump()
    }

    /**
     * 推杆模型的**震动偏移**（底座局部，米）。
     *
     * 只挪模型实体（底座 + 滑架 + 握把整棵子树），**不挪** `throttleRoot`：
     * 后者是抓握壳、自锁定摆位、跨会话存档的坐标来源，跟着震会把 1.8 mm 抖进玩家摆好的位置。
     *
     * @param offsetM 局部平移（米）；[Vec3.ZERO] = 回到原位
     */
    fun applyThrottleShake(offsetM: Vec3) {
        val transform = throttleModel?.components[TransformComponent::class.java] ?: return
        transform.setPosition(Vector3(offsetM.x, offsetM.y, offsetM.z))
    }

    /**
     * 处理一次按钮点击（**唯一执行点**：平台捏合在输入线程只排队）。
     *
     * @param panel 按钮所在面板
     * @param button 按钮
     * @param tier 当前档位（速度按钮可用性 + 推杆卡位闸）
     * @param nowSeconds 单调时钟（秒）
     * @return 一行动作读数（日志）；置灰 / 连发抑制时 `null`
     */
    fun pressControl(
        panel: CockpitControlLayout.Panel,
        button: CockpitControlLayout.Button,
        tier: ThrottleTier,
        nowSeconds: Double,
    ): String? = controls.press(panel, button, tier, nowSeconds)

    /**
     * 写悬停（射线 / 平台落点每帧一次；`null` = 离开按钮）。
     *
     * @param button 被指着的按钮
     */
    fun setControlHover(button: CockpitControlLayout.Button?) = controls.hover(button)

    fun beginAutopilot(lever: Float) = controls.beginAutopilot(lever)

    /**
     * 推进一帧操控编排，并把结果写进模型（震动 + 按钮贴图）。
     *
     * @param tier 当前档位
     * @param handLever 手抓推杆给出的杆位 `0..1`；`null` = 没有手抓
     * @param handStickPitch 手推摇杆的前后输入 `-1..1`；`null` = 没有手推
     * @param handStickYaw 手推摇杆的左右输入 `-1..1`
     * @param externalLever `FlightControl` 里的当前杆位（平板 / 航线改过它）
     * @param nowSeconds 单调时钟（秒）
     * @param deltaSeconds 帧间隔（秒）
     * @return 本帧编排结果（组合根只消费杆位 / 通道 / 松手归零）
     */
    fun stepControls(
        eyeM: Vec3,
        tier: ThrottleTier,
        handLever: Float?,
        handStickPitch: Float?,
        handStickYaw: Float?,
        externalLever: Float,
        nowSeconds: Double,
        deltaSeconds: Float,
        autopilot: Boolean = false,
    ): CockpitControlDeck.Step {
        val step =
            controls.step(handLever, handStickPitch, handStickYaw, tier, externalLever, nowSeconds, deltaSeconds, autopilot)
        lastStickMode = step.visual.mode
        applyThrottleShake(step.shakeM)
        feedback?.update(step, tier, nowSeconds, eyeM)
        controlPanels?.updateVisual(step.visual)
        return step
    }

    /** 两块按钮面的注册入口（组合根建件成功后注册一次）。 */
    fun controlSurfaces(): List<CockpitControlSurface> = controlPanels?.surfaces().orEmpty()

    /**
     * 调试：直接切换摇杆操作模式（`cockpit mode <turn|roll|strafe>`）。
     *
     * @param mode 目标模式
     * @return 一行读数
     */
    fun debugStickMode(mode: CockpitStickMode): String = controls.setStickMode(mode)

    /**
     * 跟随 hud-4 收放按钮面：收起时撤掉碰撞体 + 可交互组件。
     *
     * @param interactive `true` = 可被平台眼追 / 捏合选中
     */
    fun setControlButtonsInteractive(interactive: Boolean) {
        controlPanels?.setInteractive(interactive)
    }

    /** 取走一次待执行的按钮点击（渲染线程每帧调一次）。 */
    fun takeControlTap(): Pair<CockpitControlLayout.Panel, CockpitControlLayout.Button>? =
        controlPanels?.takeTap()

    /**
     * 一条射线指到哪枚按钮（手柄 / 注视的悬停反馈）。
     *
     * @param originM 射线起点（Stage 米）
     * @param direction 射线方向（不必归一化）
     * @return 面板 + 按钮；没指到时 `null`
     */
    fun controlButtonAt(
        originM: Vec3,
        direction: Vec3,
    ): Pair<CockpitControlLayout.Panel, CockpitControlLayout.Button>? =
        controlPanels?.hoverButton(originM, direction)

    private val trayPose = CockpitLayout.leftTrayM().let {
        HudPanelPose(Vec3(it.x.toFloat(), it.y.toFloat(), it.z.toFloat()), Vec3(1f, 0f, 0f), Vec3.UP)
    }

    private val labelPosition = trayPose.centerM + Vec3.UP * CockpitLayout.TARGET_LABEL_LIFT_M
    private val labelFacing = TargetLabelFacing()
    private var shownTarget: HudCelestialPage? = null

    fun showTarget(page: HudCelestialPage?, readout: NavTargetReadout?, eyeM: Vec3) {
        val visible = summonVisible && targetRoot.enabled
        val visiblePage = page.takeIf { visible }
        if (shownTarget !== visiblePage) {
            targetModel?.frame(visiblePage, trayPose, CockpitLayout.TARGET_MODEL_WIDTH_M, 0f, 1f, !visible)
            shownTarget = visiblePage
        }
        val text = targetText ?: return
        if (visible && readout != null) {
            val normal = labelFacing.sample(System.nanoTime()) {
                val transform = consoleRoot.components[TransformComponent::class.java]
                if (transform == null) Vec3.ZERO else {
                    val local = rotateByInverse(transform.quaternion, eyeM.toVector3() - transform.position)
                    Vec3(local.x, local.y, local.z) - labelPosition
                }
            }
            if (normal != null) {
                val up = orthogonalUp(normal, Vec3.UP)
                val right = Vec3.cross(up, normal).normalized()
                text.place(labelPosition.toVector3(), quatFromBasis(right.toVector3(), up.toVector3(), normal.toVector3()), 1f)
            }
        } else labelFacing.hide()
        text.pump()
        text.update(readout, visible)
    }

    /**
     * 一行状态读数。飞控与滑架分别取值，收起期间不读取停更的关节。
     * T-TEST：只能在设备上取关节姿态 · cockpit status · 取消座舱诊断时删除
     */
    fun describe(flightLever: Float?): String {
        val slideZ = if (summonVisible) slide?.position?.z else null
        val stickAngle = pivot?.quaternion?.let { angleOf(it) }
        return "COCKPIT · 关节=${if (jointsAvailable) "就位" else "缺失"} " +
            describeThrottle(flightLever, summonVisible, lastLever, slideZ) + " " +
            "摇杆角=${stickAngle?.let { String.format(Locale.US, "%.2f", Math.toDegrees(it.toDouble())) } ?: "—"}° " +
            // 模式与两轴偏折：`摇杆角` 只有总角，俯仰与横倾分不出来（用户 2026-12-09 第 1 / 2 条）
            "摇杆模式=${lastStickMode.labelZh} " +
            "实体杆=(前后=${fmt(lastStickDeflection.pitch)} 左右=${fmt(lastStickDeflection.lateral)}) " +
            // 杆身壳绕这个支点转（BUG-0331）：支点读错时壳会绕错地方，必须能直接从读数看
            "枢轴=${stickPivotLocalM()?.let { String.format(Locale.US, "(%.3f,%.3f,%.3f)", it.x, it.y, it.z) } ?: "—"} " +
            "显示角=(pitch=${fmt(lastAngles.pitchDegrees)} yaw=${fmt(lastAngles.yawDegrees)} " +
            "roll=${fmt(lastAngles.rollDegrees)}) " +
            "起落架=${fmt(gear.current())} " +
            "托盘=${if (trays == null) "无" else "目标+${if (!trays.hasShip) "无飞船" else if (trays.isShell) "飞船壳(${trays.hullTriangleCount}+${trays.gearTriangleCount}面)" else "飞船线框(${trays.hullEdgeCount}+${trays.gearEdgeCount}边)"}"} " +
            "托盘抬升=${String.format(Locale.US, "%.1f", CockpitLayout.TRAY_DISPLAY_LIFT_M * 1000f)}mm " +
            "中心=${gearCenterM()?.let { String.format(Locale.US, "(%.2f, %.2f, %.2f)m", it.x, it.y, it.z) } ?: "—"} " +
            describeGrabPoses() +
            (controlPanels?.describe()?.let { " 按钮面=$it" } ?: " 按钮面=未建") +
            describeConsoleScreen()
    }

    /**
     * 抓握件的**当前根姿态**（偏航角，度）：自锁定抓握会跟手腕转，
     * 转过之后壳必须跟着转。没有这一行读数，只能靠"探某个点抓不抓得到"反推朝向，
     * 一次取证要十几次试探（2026-12-08 查 BUG-0316 时就这么绕了一圈）。
     *
     * @return 形如 `｜抓握姿态=console:0° throttle:0° `；读不到姿态的件标 `—`
     */
    private fun describeGrabPoses(): String =
        "｜抓握姿态=" +
            grabFixtures().joinToString(" ") { fixture ->
                val quat = fixture.rootQuat()
                val forward = quat?.rotate(Vec3(0f, 0f, 1f))
                val yaw =
                    forward?.let {
                        String.format(Locale.US, "%.0f°", Math.toDegrees(atan2(it.x, it.z).toDouble()))
                    } ?: "—"
                val place =
                    fixture.positionM()?.let {
                        String.format(Locale.US, "(%.2f,%.2f,%.2f)", it.x, it.y, it.z)
                    } ?: "—"
                "${fixture.id}:$yaw@$place"
            }

    /**
     * 是否处于放出态（hud-4 的开关；幂等写入用）。
     *
     * 初始 `true` = 装配出来就是可见的（与 `attach` 的默认一致），
     * 所以"建件晚于收起"那一次 `setVisible(false)` 能真正写下去。
     */
    private var summonVisible: Boolean = true

    /**
     * 三件套的放出 / 收起（hud-4「驾驶组件」）。
     *
     * 显隐写到**每个带 `ModelComponent` 的子实体**上：三个装配根都是纯 `Entity()`，
     * 只写根是空操作（与 `StarMapRig` / `CockpitOcclusionRig` 同一条教训）。
     *
     * 不销毁实体：关节节点（`ThrottleSlide` / `StickPivot`）是每帧写入目标，
     * 销毁后重建要重新按名字找节点，而且会丢杆位与姿态显示状态。
     *
     * 幂等：值没变就什么都不做 —— 帧循环每帧都会按 `hudDeployedItems` 调它一次。
     *
     * @param visible `true` = 放出
     */
    fun setVisible(visible: Boolean) {
        // 中间屏的 isVisible 只由 CockpitConsoleScreenRig 写（调试显隐 × 父级显隐）：
        // 这里只下发"父级该不该画"，不碰它的实体，也不参与下面的子树遍历。
        // 放在幂等判断之前：屏可能在建件之后才挂上，那时 summonVisible 已经是同一个值了。
        consoleScreen?.setParentVisible(visible)
        if (summonVisible == visible) return
        summonVisible = visible
        if (!visible) labelFacing.hide()
        targetRoot.enabled = visible
        if (!visible) feedback?.stop()
        var meshCount = 0
        for (root in listOf(consoleRoot, throttleRoot, stickRoot)) {
            val pending = ArrayDeque<Entity>()
            pending.addLast(root)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                // 中间屏自己管显隐（显隐有调试开关这一路），不能被整棵子树覆盖
                when (runCatching { current.getName() }.getOrNull()) {
                    CockpitConsoleScreenRig.ENTITY_NAME, "CockpitTargetRoot" -> continue
                }
                val model = current.components[ModelComponent::class.java]
                if (model != null) {
                    model.isVisible = visible
                    meshCount += 1
                }
                current.getChildren().forEach { pending.addLast(it) }
            }
        }
        Log.i(TAG_COCKPIT_RIG, "COCKPIT: 三件套${if (visible) "放出" else "收起"}（$meshCount 个网格实体）")
    }

    /** 释放装配（宿主 dispose 时调用）：先摘托盘显示，再摘三件根实体。 */
    fun close() {
        runCatching { consoleScreen?.close() }
            .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: 中间屏释放失败 -> ${it.message}") }
        runCatching { controlPanels?.close() }
            .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: 按钮面板释放失败 -> ${it.message}") }
        feedback?.close()
        throttleScale.forEach { it.close() }
        controls.reset()
        runCatching { targetModel?.close() }
        runCatching { targetText?.close() }
        runCatching { trays?.close() }
            .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: 托盘释放失败 -> ${it.message}") }
        for (root in listOf(consoleRoot, throttleRoot, stickRoot)) {
            runCatching { root.destroy() }
                .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: 装配根释放失败 -> ${it.message}") }
        }
    }

    /** 杆位还没写过时按"零速"摆（0.5 ⇒ 滑架 z = 0，正是资产的静止位）。 */
    private fun lastLeverOrRest(): Float = if (lastLever.isFinite()) lastLever else 0.5f

    private fun angleOf(quat: Quat): Float {
        val w = quat.w.coerceIn(-1f, 1f)
        return (2.0 * Math.acos(w.toDouble())).toFloat()
    }

    private fun fmt(value: Float): String =
        if (value.isFinite()) String.format(Locale.US, "%.1f", value) else "—"

    companion object {

        /** 资产路径（`asset://` 根 = `app/src/main/assets/`）。 */
        const val CONSOLE_ASSET: String = "asset://cockpit/console.glb"
        const val THROTTLE_ASSET: String = "asset://cockpit/flight_throttle_v3.glb"
        const val STICK_ASSET: String = "asset://cockpit/flight_stick_v3.glb"

        /** 关节节点名（v3 的节点树，见 `cockpit/SOURCE.md`）。 */
        const val SLIDE_NODE: String = "ThrottleSlide"
        const val PIVOT_NODE: String = "StickPivot"

        /**
         * 建出三件套并挂进场景。
         *
         * 任何一件加载失败都**不算整体失败**：推杆 / 摇杆 / 仪表台各自独立，
         * 缺件时其余照常工作，日志写明缺哪一件（部分降级优于整层不显示）。
         *
         * @param content 场景内容容器
         * @param ship 右托盘的线框小飞船；`null` = 仅保留目标投影
         * @param floorY 物理地板的高度（米，**与 [rootShiftM] 同一坐标系**）：三件套的 `y = 0`
         *   是**地板**，所以整组要抬到扫描到的地板基准上。见下方「为什么必须抬」。
         * @param rootShiftM 装配根的**水平**平移量（米，只取 `x` / `z`）：
         *   `CockpitLayout` 里的三个 `*_POSITION_M` 是**相对 Stage 原点**写的，
         *   而实体落在 `SpatialView` 内容空间里，两者差一个房间向量 `T`
         *   （真机实测 `|T| = 25.6 cm`，见 `docs/review/2026-12-09-coordinate-space-audit.md`）。
         *   不传（`null`）= 不做平移，旧行为。`y` 分量被**忽略**：高度一律由 [floorY] 管，
         *   否则 `T.y` 会与地板基准双加。
         * @return 装配句柄；三件全失败时返回 `null`
         *
         * ## 为什么必须抬（2026-12-03 实测）
         *
         * 平台给的 Stage 原点**不一定在地板上**：本机模拟器房间扫出来的地板基准是
         * `y = +0.39 m`（`room` 读数的 `floor@…0.39…`）。三件套按 `y = 0` 摆，
         * 等于整组沉在地板下 0.39 m —— 以前没有深度遮挡看不出来，
         * 一开逐像素遮挡（`RoomMeshOccluder`）仪表台就被地板吞掉 80%。
         *
         * 抬到扫描地板基准之后：
         * - 地板在 `y ≈ 0` 的设备上**恒等**（`floorY = 0`，行为不变）；
         * - 地板基准偏离时，三件套站到真实地板上，被家具挡住的只剩真正重叠的那部分。
         */
        @OptIn(ExperimentalSpatialApi::class)
        suspend fun attach(
            context: Context,
            content: SpatialViewContent,
            shell: ShipShell?,
            ship: ShipWireframe?,
            floorY: Float = 0f,
            rootShiftM: Vec3? = null,
            consolePanelEntity: Entity? = null,
            attachTargetText: (Entity) -> NavTargetReadoutQuad? = { null },
        ): CockpitAssemblyRig? {
            // 装配根的 `x` / `z` 平移（Stage → content）。`y` 不从这儿走：高度由 floorY 决定。
            val shiftXM = rootShiftM?.x ?: 0f
            val shiftZM = rootShiftM?.z ?: 0f
            val consoleModel = load(CONSOLE_ASSET, "中央仪表台")
            val throttleModel = load(THROTTLE_ASSET, "速度推杆")
            val stickModel = load(STICK_ASSET, "飞行摇杆")
            if (consoleModel == null && throttleModel == null && stickModel == null) {
                Log.w(TAG_COCKPIT_RIG, "COCKPIT: 三件全部加载失败，本轮不装配")
                return null
            }

            val consoleRoot = Entity().apply { setName("CockpitConsoleRoot") }
            placeRoot(
                consoleRoot,
                CockpitLayout.CONSOLE_POSITION_M.liftedBy(floorY).shiftedBy(shiftXM, 0f, shiftZM),
                CockpitLayout.CONSOLE_YAW_RADIANS,
            )
            consoleModel?.let { model ->
                // Tripo 版：原点在几何中心 ⇒ 先缩放、再把几何中心抬到装配根原点上方
                model.components[TransformComponent::class.java]?.apply {
                    setScaleVector(
                        Vector3(CockpitLayout.CONSOLE_SCALE, CockpitLayout.CONSOLE_SCALE, CockpitLayout.CONSOLE_SCALE),
                    )
                    setPosition(Vector3(0f, CockpitLayout.CONSOLE_LIFT_M, 0f))
                }
                consoleRoot.addChild(model)
            }
            content.addRoomEntity(consoleRoot)

            val throttleRoot = Entity().apply { setName("CockpitThrottleRoot") }
            placeRoot(
                throttleRoot,
                CockpitLayout.THROTTLE_POSITION_M.liftedBy(floorY).shiftedBy(shiftXM, 0f, shiftZM),
                CockpitLayout.CONTROLS_YAW_RADIANS,
            )
            throttleModel?.let { throttleRoot.addChild(it) }
            content.addRoomEntity(throttleRoot)

            val stickRoot = Entity().apply { setName("CockpitStickRoot") }
            placeRoot(
                stickRoot,
                CockpitLayout.JOYSTICK_POSITION_M.liftedBy(floorY).shiftedBy(shiftXM, 0f, shiftZM),
                CockpitLayout.CONTROLS_YAW_RADIANS,
            )
            stickModel?.let { stickRoot.addChild(it) }
            content.addRoomEntity(stickRoot)

            val slideNode = runCatching { throttleRoot.findEntity(SLIDE_NODE) }.getOrNull()
            val slide = slideNode?.components[TransformComponent::class.java]
            val pivot = nodeTransform(stickRoot, PIVOT_NODE)
            if (slide == null) Log.w(TAG_COCKPIT_RIG, "COCKPIT: 推杆缺关节 $SLIDE_NODE（滑架不会动）")
            if (pivot == null) Log.w(TAG_COCKPIT_RIG, "COCKPIT: 摇杆缺关节 $PIVOT_NODE（杆不会动）")

            val targetRoot = Entity().apply { setName("CockpitTargetRoot") }
            consoleRoot.addChild(targetRoot)
            val trays = CockpitConsoleTrays.attach(consoleRoot, shell, ship)
            // 中间屏附着屏：与托盘同一层挂法（仪表台根的子实体），建不出来不影响托盘
            val consoleScreen =
                if (consoleModel != null) {
                    CockpitConsoleScreenRig.attach(content, consoleRoot, consolePanelEntity)
                } else {
                    Log.w(TAG_COCKPIT_RIG, "COCKPIT: 仪表台资产不可用 → 中间屏不建立")
                    null
                }
            if (CockpitTrayProbe.ATTACHED) CockpitTrayProbe.attach(consoleRoot)
            // 两块倾斜 45° 的按钮面板（用户 2026-12-09 第 1、3 条）：底座根的子实体，
            // 搬家 / 转向由平台父子矩阵带过去；命中几何每帧用底座当前位姿重算。
            val controlPanels = CockpitControlPanelRig.create(content, throttleRoot, stickRoot)
            if (controlPanels == null) {
                Log.w(TAG_COCKPIT_RIG, "COCKPIT: 按钮面板没建出来（按钮不显示，飞行照常）")
            }
            Log.i(
                TAG_COCKPIT_RIG,
                "COCKPIT: 装配完成 仪表台=${consoleModel != null} 推杆=${throttleModel != null} " +
                    "摇杆=${stickModel != null} 关节=${slide != null}/${pivot != null} " +
                    "托盘=${if (trays == null) "无" else "有"} 地板基准 y=${"%.3f".format(floorY)}m " +
                    "根平移 x=${"%.3f".format(shiftXM)}/z=${"%.3f".format(shiftZM)}m " +
                    "位置 仪表台=${CockpitLayout.CONSOLE_POSITION_M.liftedBy(floorY).shiftedBy(shiftXM, 0f, shiftZM)} " +
                    "推杆=${CockpitLayout.THROTTLE_POSITION_M.liftedBy(floorY).shiftedBy(shiftXM, 0f, shiftZM)} " +
                    "摇杆=${CockpitLayout.JOYSTICK_POSITION_M.liftedBy(floorY).shiftedBy(shiftXM, 0f, shiftZM)}",
            )
            return CockpitAssemblyRig(
                consoleRoot = consoleRoot,
                throttleRoot = throttleRoot,
                stickRoot = stickRoot,
                slide = slide,
                pivot = pivot,
                trays = trays,
                targetRoot = targetRoot,
                targetModel = HudCelestialModelRig.create(content, targetRoot),
                targetText = attachTargetText(targetRoot),
                consoleScreen = consoleScreen,
                throttleModel = throttleModel,
                throttleScale = if (throttleModel != null && slideNode != null) {
                    ThrottleScale.attach(content, throttleModel, slideNode)
                } else emptyList(),
                controlPanels = controlPanels,
            ).also { it.feedback?.attach(context) }
        }

        /**
         * 读**半透明壳**资产（IO 线程）。
         *
         * 与线框资产是同一个生成器的兄弟（同一份源、同一套缩放基准与髋部口径）；
         * 这份读不到时托盘会降级到线框，所以失败只记日志、不抛。
         *
         * @return 解析失败的资产返回 `null`
         */
        suspend fun loadShipShell(context: Context): ShipShell? =
            withContext(Dispatchers.IO) {
                runCatching {
                        context.assets.open(CockpitShellAsset.ASSET_PATH).bufferedReader().use { it.readText() }
                    }
                    .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: 壳体资产读取失败 -> ${it.message}") }
                    .getOrNull()
                    ?.let { text ->
                        CockpitShellAsset.parse(text).also { shell ->
                            if (shell == null) {
                                Log.w(TAG_COCKPIT_RIG, "COCKPIT: 壳体资产解析失败（降级到线框）")
                            } else {
                                Log.i(TAG_COCKPIT_RIG, "COCKPIT: ${CockpitShellAsset.describe(shell)}")
                            }
                        }
                    }
            }

        /**
         * 读线框资产（IO 线程）。
         *
         * 线框现在是**降级形态**：壳读不到时才用它。仍然保留，因为它更省（682 条边 vs 5 484 面）。
         *
         * @return 解析失败的资产返回 `null`（右托盘留空，不影响另三件）
         */
        suspend fun loadShipFrame(context: Context): ShipWireframe? =
            withContext(Dispatchers.IO) {
                runCatching {
                        context.assets.open(CockpitWireAsset.ASSET_PATH).bufferedReader().use { it.readText() }
                    }
                    .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: 线框资产读取失败 -> ${it.message}") }
                    .getOrNull()
                    ?.let { text ->
                        CockpitWireAsset.parse(text).also { frame ->
                            if (frame == null) {
                                Log.w(TAG_COCKPIT_RIG, "COCKPIT: 线框资产解析失败（右托盘留空）")
                            } else {
                                Log.i(TAG_COCKPIT_RIG, "COCKPIT: ${CockpitWireAsset.describe(frame)}")
                            }
                        }
                    }
            }

        /** 加载一个 GLB；失败返回 `null` 并写清是哪一件。 */
        @OptIn(ExperimentalSpatialApi::class)
        private suspend fun load(path: String, label: String): Entity? =
            runCatching { Entity.loadSuspend(path) }
                .onFailure { Log.w(TAG_COCKPIT_RIG, "COCKPIT: $label 加载失败 $path -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()

        /** 把装配根摆到 Stage 坐标并转向：`yaw` 绕 +Y，0 = 本地 −Z 朝前。 */
        private fun placeRoot(root: Entity, position: DoubleVec3, yawRadians: Double) {
            val transform = root.components[TransformComponent::class.java]
            if (transform == null) {
                Log.e(TAG_COCKPIT_RIG, "COCKPIT: 装配根 ${root.getName()} **没有 TransformComponent**，摆位无效")
                return
            }
            transform.setPosition(Vector3(position.x.toFloat(), position.y.toFloat(), position.z.toFloat()))
            val half = yawRadians * 0.5
            transform.setQuaternion(Quat(0f, sin(half).toFloat(), 0f, cos(half).toFloat()).normalize())
            Log.i(
                TAG_COCKPIT_RIG,
                "COCKPIT: 装配根 ${root.getName()} 回读 位置=${transform.position} 四元数=${transform.quaternion}",
            )
        }

        /**
         * 按节点名取 `TransformComponent`。
         *
         * `findEntity` 是**整棵子树按名深搜**（同名只返回第一个），所以每件模型必须挂在
         * 各自的装配根下再找 —— 两份同型号同屏时不能在整个场景里找。
         */
        private fun nodeTransform(root: Entity, name: String): TransformComponent? {
            val node = runCatching { root.findEntity(name) }.getOrNull()
            if (node == null) return null
            return node.components[TransformComponent::class.java]
        }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_COCKPIT_RIG = "SpaceTraveler"

/**
 * 一件可抓握**实体**的登记：抓握适配层只认部位与抓握点，不自己判断物体是什么。
 *
 * 抓握点 = 根实体位置 + [anchorOffsetM]（装配根坐标，米）。用偏移而不是再建一个锚点实体：
 * 抓握部位都是"杆 / 底座 / 整体"，锚点跟着根走才是对的（抓起来之后锚点一起搬）。
 *
 * **可抓握区域**不在本类里取半径：形状登记在 [`CockpitGrabEnvelope`]
 * （杆 = 胶囊、底座 / 仪表台 = 长方体），本类只负责把根实体的位置交给它，
 * 于是"手够不够得到"和"手相对哪个点移动"是两件事，不会互相拉偏。
 *
 * @param part 抓握部位（语义 / 所属整件 / 部位名，见 `interaction/GrabCatalog`）
 * @param root 被抓握时移动的装配根（即时抓握不移动它，只读它的位姿）
 * @param anchorOffsetM 抓握点相对根位置的偏置（米）
 */
class GrabFixture(
    val part: GrabPart,
    val root: Entity,
    val anchorOffsetM: Vector3,
) {

    /** 部位 id（与 [GrabCatalog] 一致）。 */
    val id: String get() = part.id

    /** 所属整件 id（遮挡豁免 / 日志用它，不用部位 id）。 */
    val ownerId: String get() = part.ownerId

    /** 根实体的变换组件（平台加载失败时可能没有）。 */
    val transform: TransformComponent? get() = root.components[TransformComponent::class.java]

    /** 根实体当前位置（米，Stage 坐标）。 */
    fun positionM(): Vector3? = transform?.position

    /**
     * 本帧的可抓握壳（世界坐标，Stage 米）。
     *
     * 每帧重取一次：三件套会被 hud-4 搬到别处（`moveGearTo`），也会被自锁定抓握
     * **跟手腕转**（用户 2026-12-08 补充需求），缓存的壳会留在旧位置 / 旧朝向。
     * 姿态取根实体当前四元数 —— 仪表台建立时就带 −90°，不能用单位阵代替。
     *
     * @param motion 杆身关节当前状态（推杆滑架偏移 / 摇杆枢轴倾斜）。杆是**会动的**，
     *   壳不跟着走就会"杆在别处、壳在空气里"（BUG-0331）
     * @return 1–N 个凸体；根没有变换 / 部位未登记形状时为空表
     */
    fun shellsM(motion: LeverShellMotion = LeverShellMotion()): List<GrabShell> {
        val origin = positionM() ?: return emptyList()
        return CockpitGrabEnvelope.shellsOf(
            partId = id,
            originM = Vec3(origin.x, origin.y, origin.z),
            rotation = rootQuat() ?: FlightQuat.IDENTITY,
            motion = motion,
        )
    }

    /**
     * 手球球心到本部位**最近的表面**的距离（米，`0` = 已经贴住或穿进去）。
     *
     * 多壳取最近；没有壳时返回 [Float.MAX_VALUE]（"判不出"→ 不抓）。
     *
     * @param handM 手球球心（Stage 米）
     */
    fun gapToHandM(handM: Vec3): Float =
        shellsM().minOfOrNull { it.gapM(handM) } ?: Float.MAX_VALUE

    /**
     * 调试射线判据用的**外接球半径**（米）：部位外接盒的体对角半径。
     *
     * 射线判定（`aimedAtGrabPoint`）只认"射线离抓握点多近"，壳换不成球，
     * 所以用外接半径换算。仪表台 1.09 m 宽 ⇒ 0.65 m，射线指到两端也算指到。
     */
    fun aimRadiusM(): Float = CockpitGrabEnvelope.envelopeHalfExtentsM(id)?.length() ?: 0f

    /** 抓握点当前位置（米，Stage 坐标）；根没变换时为 `null`。 */
    fun anchorM(): Vector3? =
        positionM()?.let { position ->
            Vector3(position.x + anchorOffsetM.x, position.y + anchorOffsetM.y, position.z + anchorOffsetM.z)
        }

    /** 平移根实体（米，Stage 坐标的增量）。 */
    fun moveBy(delta: Vector3) {
        val position = positionM() ?: return
        transform?.setPosition(Vector3(position.x + delta.x, position.y + delta.y, position.z + delta.z))
    }

    /** 直接摆到某个位置（米，Stage 坐标）。 */
    fun placeAt(position: Vector3) {
        transform?.setPosition(position)
    }

    /** 根实体当前姿态（局部 → 世界）；根没变换时为 `null`。 */
    fun rootQuat(): FlightQuat? =
        transform?.quaternion?.let { FlightQuat(x = it.x, y = it.y, z = it.z, w = it.w) }

    /** 写根实体姿态（局部 → 世界；必须是单位四元数）。 */
    fun setQuat(rotation: FlightQuat) {
        transform?.setQuaternion(rotation.toSdkQuat())
    }
}

/**
 * T-TEST：区分飞控输入与停更的座舱模型 · cockpit status 及推杆接管回归 · 取消该指令时删除
 */
internal fun describeThrottle(flightLever: Float?, visible: Boolean, modelLever: Float, slideZ: Float?): String {
    fun position(value: Float): String = String.format(Locale.US, "%.3f", value)
    val control = "飞控杆位=${flightLever?.let(::position) ?: "—"}"
    if (!visible) return "$control 驾驶组件=收起 杆位=— 滑架z=— 回读杆位=—"
    val model = if (modelLever.isFinite()) position(modelLever) else "—"
    val offset = slideZ?.let { String.format(Locale.US, "%.4fm", it) } ?: "—"
    val readback = slideZ?.let { position(CockpitThrottleMotion.leverOf(it)) } ?: "—"
    return "$control 驾驶组件=展开 杆位=$model 滑架z=$offset 回读杆位=$readback"
}
