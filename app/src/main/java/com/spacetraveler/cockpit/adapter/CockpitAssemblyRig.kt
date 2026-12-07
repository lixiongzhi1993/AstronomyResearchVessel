package com.spacetraveler.cockpit.adapter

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
import com.spacetraveler.cockpit.CockpitGearDisplay
import com.spacetraveler.cockpit.CockpitGrabCatalog
import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.cockpit.CockpitStickMotion
import com.spacetraveler.cockpit.CockpitThrottleMotion
import com.spacetraveler.cockpit.CockpitShellAsset
import com.spacetraveler.cockpit.CockpitWireAsset
import com.spacetraveler.cockpit.ShipShell
import com.spacetraveler.cockpit.ShipWireframe
import com.spacetraveler.cockpit.liftedBy
import com.spacetraveler.debug.probe.cockpit.CockpitTrayProbe
import com.spacetraveler.landing.LandingDiskGeometry
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

/**
 * **座舱操作三件套**（中央仪表台 + 速度推杆 + 飞行摇杆）的装配根与每帧驱动。
 *
 * ## 一帧写什么（全部写在 `TransformComponent` 上）
 *
 * | 件 | 节点 | 写什么 | 依据 |
 * | --- | --- | --- | --- |
 * | 速度推杆 | `ThrottleSlide` | **只写位置** `(0, 0, z)`，`z = +0.035 − 0.070 × 杆位` | `design/flight-controls-model-motion.md` §3 |
 * | 飞行摇杆 | `StickPivot` | **只写旋转** `qX(pitch) · qZ(−yaw)`，每轴 ±18° | 同上 §4 |
 * | 仪表台托盘 | 子实体 | 地形六边形 / 小飞船姿态 + 起落架折角 | `CockpitConsoleTrays` |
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
    private val consoleScreen: CockpitConsoleScreenRig?,
) {

    /** 姿态显示（有状态：一阶低通 + 松手回正）。 */
    private val attitude = CockpitAttitudeDisplay()

    /** 起落架收放（有状态：线性推进）。 */
    private val gear = CockpitGearDisplay()

    /** 上一帧写进去的杆位（只用于日志与 `status`，不参与计算）。 */
    private var lastLever: Float = Float.NaN

    /** 上一帧的显示角（`status` 用）。 */
    private var lastAngles: CockpitAttitudeDisplay.Angles = CockpitAttitudeDisplay.Angles()

    /** 关节是否都拿到了（缺一个就是这个方案在资产侧没对齐）。 */
    val jointsAvailable: Boolean get() = slide != null && pivot != null

    /** 左托盘地形是否可显示（有托盘时由组合根每帧喂几何）。 */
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
     * 三件**可抓握部位**的登记（抓握适配层按 id 找根实体，不自己判断"这是不是推杆"）。
     *
     * 抓握点在装配根坐标里的偏置是"底座 / 整体"的设计口径（`CockpitGrabCatalog` 的 `grabArea`）：
     * 推杆抓底座、摇杆抓底座、仪表台抓整体。半径是"射线离它多近算指到了"，
     * 推杆底座 0.10 m ≈ 底座半宽，仪表台 0.26 m ≈ 整机包络外接球。
     */
    fun grabFixtures(): List<GrabFixture> =
        listOf(
            GrabFixture(CockpitGrabCatalog.throttle.id, throttleRoot, Vector3(0f, 0.05f, 0f), 0.10f),
            GrabFixture(CockpitGrabCatalog.joystick.id, stickRoot, Vector3(0f, 0.05f, 0f), 0.06f),
            GrabFixture(CockpitGrabCatalog.console.id, consoleRoot, Vector3(0f, 0.17f, 0f), 0.26f),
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
        val positions = grabFixtures().mapNotNull { it.positionM() }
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

    /**
     * 把三件套**整体平移**到落点（`hud place cockpit_gear` 的确认路径）。
     *
     * ## 为什么整体平移、而不是按件摆
     *
     * 推杆 / 摇杆 / 仪表台是一套**坐姿配合**的装置：杆与屏幕的相对位置、高度差、
     * 面板倾角都来自 `CockpitLayout` 的座舱口径。按件摆会让"手一伸就摸到推杆"变成
     * 需要重新算，抓握点（[GrabFixture]）也会各自漂走。整体平移保留三件的相对关系，
     * 玩家得到的是"这一套搬到另一个地方"，不是"零件散落一地"。
     *
     * ## 为什么只平移、不旋转（与求解器给的 yaw 不一致，是刻意的）
     *
     * 三件的朝向是**资产里写死的**（仪表台屏幕面向座位、推杆轨道沿船体纵轴）。
     * 三个根各自旋转后，`ThrottleSlide` / `StickPivot` 的局部轴还会跟着转，
     * 杆位与姿态显示的坐标系就与座舱口径不一致了。落点朝向在虚影阶段已经给玩家看过，
     * 这里只负责"搬过去"，朝向沿用原装配。
     *
     * @param targetM 落点（Stage 米；只取 x/z，y 沿用当前高度，免得把三件按进地板）
     * @return 一行回执（含位移与移动后的中心），失败时返回原因
     */
    fun moveGearTo(targetM: Vector3): String {
        val fixtures = grabFixtures()
        val center = gearCenterM()
            ?: return "（失败：三件套根实体缺少变换，无法搬动）"
        val dx = targetM.x - center.x
        val dz = targetM.z - center.z
        for (fixture in fixtures) fixture.moveBy(Vector3(dx, 0f, dz))
        val moved = gearCenterM() ?: center
        Log.i(
            TAG_COCKPIT_RIG,
            String.format(
                Locale.US,
                "COCKPIT: 三件套整体平移 Δ=(%.2f, %.2f)m → 中心=(%.2f, %.2f, %.2f)m",
                dx,
                dz,
                moved.x,
                moved.y,
                moved.z,
            ),
        )
        return String.format(
            Locale.US,
            "（三件套整体平移 Δ=(%.2f, %.2f)m → 中心=(%.2f, %.2f, %.2f)m，朝向沿用原装配）",
            dx,
            dz,
            moved.x,
            moved.y,
            moved.z,
        )
    }

    /**
     * 每帧推进三件套。
     *
     * @param lever 杆位 `0..1`（0.5 = 零速；来自 `FlightControl.throttleLever()`）
     * @param pitchInput 俯仰输入 `-1..1`（+1 = 抬头）
     * @param yawInput 偏航输入 `-1..1`（+1 = 右转）
     * @param rollInput 翻滚输入 `-1..1`（+1 = 右翻滚；实体杆不驱动它，平板滑条驱动）
     * @param gearDeployed `true` = 起落架应放下（降落 / 地面）；`false` = 收起
     * @param deltaSeconds 帧间隔（秒）
     */
    fun update(
        lever: Float,
        pitchInput: Float,
        yawInput: Float,
        rollInput: Float,
        gearDeployed: Boolean,
        deltaSeconds: Float,
    ) {
        if (lever.isFinite()) lastLever = lever
        slide?.setPosition(Vector3(0f, 0f, CockpitThrottleMotion.slideOffsetM(lastLeverOrRest())))
        pivot?.setQuaternion(CockpitStickMotion.rotationForInputs(pitchInput, yawInput).toSdkQuat())

        gear.update(gearDeployed, deltaSeconds)
        lastAngles = attitude.update(pitchInput, yawInput, rollInput, deltaSeconds)
        trays?.applyShip(lastAngles, gear.current())
    }

    /** 刷新左托盘地形（几何由组合根从 `LandingSite.Patch` 转成六边形）。 */
    fun showTerrain(geometry: LandingDiskGeometry.Geometry, ready: Boolean, key: String): Boolean =
        trays?.showTerrain(geometry, ready, key) ?: false

    /** 收起左托盘地形。 */
    fun hideTerrain() {
        trays?.hideTerrain()
    }

    /** 一行状态读数（调试指令 `cockpit status`）。 */
    fun describe(): String {
        val slideZ = slide?.position?.z
        val stickAngle = pivot?.quaternion?.let { angleOf(it) }
        val lever =
            if (slideZ == null) "—" else String.format(Locale.US, "%.3f", CockpitThrottleMotion.leverOf(slideZ))
        return "COCKPIT · 关节=${if (jointsAvailable) "就位" else "缺失"} " +
            "杆位=${lastLever.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.3f", it) } ?: "—"} " +
            "滑架z=${slideZ?.let { String.format(Locale.US, "%.4f", it) } ?: "—"}m " +
            "回读杆位=$lever " +
            "摇杆角=${stickAngle?.let { String.format(Locale.US, "%.2f", Math.toDegrees(it.toDouble())) } ?: "—"}° " +
            "显示角=(pitch=${fmt(lastAngles.pitchDegrees)} yaw=${fmt(lastAngles.yawDegrees)} " +
            "roll=${fmt(lastAngles.rollDegrees)}) " +
            "起落架=${fmt(gear.current())} " +
            "托盘=${if (trays == null) "无" else "地形+${if (!trays.hasShip) "无飞船" else if (trays.isShell) "飞船壳(${trays.hullTriangleCount}+${trays.gearTriangleCount}面)" else "飞船线框(${trays.hullEdgeCount}+${trays.gearEdgeCount}边)"}"} " +
            "托盘抬升=${String.format(Locale.US, "%.1f", CockpitLayout.TRAY_DISPLAY_LIFT_M * 1000f)}mm " +
            "中心=${gearCenterM()?.let { String.format(Locale.US, "(%.2f, %.2f, %.2f)m", it.x, it.y, it.z) } ?: "—"} " +
            describeConsoleScreen()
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
        var meshCount = 0
        for (root in listOf(consoleRoot, throttleRoot, stickRoot)) {
            val pending = ArrayDeque<Entity>()
            pending.addLast(root)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                // 中间屏自己管显隐（显隐有调试开关这一路），不能被整棵子树覆盖
                if (runCatching { current.getName() }.getOrNull() == CockpitConsoleScreenRig.ENTITY_NAME) continue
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
         * @param ship 右托盘的线框小飞船；`null` = 只出地形
         * @param floorY 物理地板的高度（米，Stage 坐标）：三件套的 `y = 0` 是**地板**，
         *   所以整组要抬到扫描到的地板基准上。见下方「为什么必须抬」。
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
            content: SpatialViewContent,
            shell: ShipShell?,
            ship: ShipWireframe?,
            floorY: Float = 0f,
            consolePanelEntity: Entity? = null,
        ): CockpitAssemblyRig? {
            val consoleModel = load(CONSOLE_ASSET, "中央仪表台")
            val throttleModel = load(THROTTLE_ASSET, "速度推杆")
            val stickModel = load(STICK_ASSET, "飞行摇杆")
            if (consoleModel == null && throttleModel == null && stickModel == null) {
                Log.w(TAG_COCKPIT_RIG, "COCKPIT: 三件全部加载失败，本轮不装配")
                return null
            }

            val consoleRoot = Entity().apply { setName("CockpitConsoleRoot") }
            placeRoot(consoleRoot, CockpitLayout.CONSOLE_POSITION_M.liftedBy(floorY), CockpitLayout.CONSOLE_YAW_RADIANS)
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
            content.addEntity(consoleRoot)

            val throttleRoot = Entity().apply { setName("CockpitThrottleRoot") }
            placeRoot(throttleRoot, CockpitLayout.THROTTLE_POSITION_M.liftedBy(floorY), CockpitLayout.CONTROLS_YAW_RADIANS)
            throttleModel?.let { throttleRoot.addChild(it) }
            content.addEntity(throttleRoot)

            val stickRoot = Entity().apply { setName("CockpitStickRoot") }
            placeRoot(stickRoot, CockpitLayout.JOYSTICK_POSITION_M.liftedBy(floorY), CockpitLayout.CONTROLS_YAW_RADIANS)
            stickModel?.let { stickRoot.addChild(it) }
            content.addEntity(stickRoot)

            val slide = nodeTransform(throttleRoot, SLIDE_NODE)
            val pivot = nodeTransform(stickRoot, PIVOT_NODE)
            if (slide == null) Log.w(TAG_COCKPIT_RIG, "COCKPIT: 推杆缺关节 $SLIDE_NODE（滑架不会动）")
            if (pivot == null) Log.w(TAG_COCKPIT_RIG, "COCKPIT: 摇杆缺关节 $PIVOT_NODE（杆不会动）")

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
            Log.i(
                TAG_COCKPIT_RIG,
                "COCKPIT: 装配完成 仪表台=${consoleModel != null} 推杆=${throttleModel != null} " +
                    "摇杆=${stickModel != null} 关节=${slide != null}/${pivot != null} " +
                    "托盘=${if (trays == null) "无" else "有"} 地板基准 y=${"%.3f".format(floorY)}m " +
                    "位置 仪表台=${CockpitLayout.CONSOLE_POSITION_M.liftedBy(floorY)} " +
                    "推杆=${CockpitLayout.THROTTLE_POSITION_M.liftedBy(floorY)} " +
                    "摇杆=${CockpitLayout.JOYSTICK_POSITION_M.liftedBy(floorY)}",
            )
            return CockpitAssemblyRig(
                consoleRoot = consoleRoot,
                throttleRoot = throttleRoot,
                stickRoot = stickRoot,
                slide = slide,
                pivot = pivot,
                trays = trays,
                consoleScreen = consoleScreen,
            )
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
 * 一件可抓握**实体**的登记：抓握适配层只认 id 与抓握点，不自己判断物体是什么。
 *
 * 抓握点 = 根实体位置 + [anchorOffsetM]（装配根坐标，米）。用偏移而不是再建一个锚点实体：
 * 三件的抓握部位都是"底座 / 整体"，锚点跟着根走才是对的（抓起来之后锚点一起搬）。
 *
 * @param id 与 [com.spacetraveler.cockpit.CockpitGrabCatalog] 的 id 一致
 * @param root 被抓握时移动的装配根
 * @param anchorOffsetM 抓握点相对根位置的偏置（米）
 * @param radiusM 射线命中的球半径（米）
 */
class GrabFixture(
    val id: String,
    val root: Entity,
    val anchorOffsetM: Vector3,
    val radiusM: Float,
) {

    /** 根实体的变换组件（平台加载失败时可能没有）。 */
    val transform: TransformComponent? get() = root.components[TransformComponent::class.java]

    /** 根实体当前位置（米，Stage 坐标）。 */
    fun positionM(): Vector3? = transform?.position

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
}
