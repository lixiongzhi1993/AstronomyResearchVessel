package com.spacetraveler.telescope.adapter

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.telescope.TelescopeAim
import com.spacetraveler.telescope.TelescopeAimPick
import com.spacetraveler.telescope.TelescopeCrosshair
import com.spacetraveler.telescope.TelescopeCrosshairLink
import com.spacetraveler.telescope.TelescopeCrosshairState
import com.spacetraveler.telescope.TelescopeEyepiecePlane
import com.spacetraveler.telescope.TelescopeEyepieceView
import com.spacetraveler.telescope.TelescopeFrame
import com.spacetraveler.telescope.TelescopeHandPose
import com.spacetraveler.telescope.TelescopeMountAngles
import com.spacetraveler.telescope.TelescopeNavDrift
import com.spacetraveler.telescope.TelescopeObservation
import com.spacetraveler.telescope.TelescopePanelControl
import com.spacetraveler.telescope.TelescopePanelDrag
import com.spacetraveler.telescope.TelescopePanelFrame
import com.spacetraveler.telescope.TelescopePanelHit
import com.spacetraveler.telescope.TelescopePanelLayout
import com.spacetraveler.telescope.TelescopePanelRay
import com.spacetraveler.telescope.TelescopePanelSteer
import com.spacetraveler.telescope.TelescopePanelZone
import com.spacetraveler.telescope.TelescopePointing
import com.spacetraveler.telescope.TelescopePointingState
import com.spacetraveler.telescope.TelescopeScreenGrab
import com.spacetraveler.telescope.TelescopeSkyOrientation
import com.spacetraveler.telescope.TelescopeSkySampler
import com.spacetraveler.telescope.TelescopeGrabShells
import com.spacetraveler.telescope.TelescopeTubeGrip
import com.spacetraveler.frame.FrameScheduler
import com.spacetraveler.frame.FrameTask
import com.spacetraveler.telescope.TelescopeVisibilityGate
import com.spacetraveler.telescope.TelescopeVisibilityTier
import com.spacetraveler.telescope.TelescopeZoom
import com.spacetraveler.universe.CatalogStar
import com.spacetraveler.universe.SkyBody
import android.graphics.Typeface
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.acos

/**
 * 一架**已经装好、能看、能调**的望远镜：四个部件（整机 / 舷窗 / 像面 / 控制屏）每帧一步。
 *
 * ## 一帧的顺序（施工图 §6，顺序不能换）
 *
 * ```
 * ① 握持仲裁：屏幕握屏（TelescopeScreenRig）优先，其次镜筒握持（TelescopeTubeGripRig）
 * ② 刻度拖动：扳机 + 手柄射线打在三块刻度上 → 直接改 θ / 倍率（只在本帧没有握持时）
 * ③ 指向：TelescopePointing（θ / φ 三态 + 0.5° 死区）→ 只有写了才动镜筒
 * ④ 求值：θ + F → TelescopeSkySampler（节流 20 Hz，指纹挡重建）
 * ⑤ 上屏：TelescopeImageRig.apply（目镜） + TelescopePanelRig（支架屏）
 * ⑥ 显隐：眼到目镜的距离 → 像面淡入淡出 + 冻结支架屏缩略图
 * ```
 *
 * ## 为什么 θ 用"逻辑视向"而镜筒用"物理视向"
 *
 * 玩家转得快时镜筒来不及（0.2 s 时间常数），但画面必须跟手 —— 这就是两级指向。
 * 反过来（画面等镜筒）会让 30° 档下"甩头看不到东西"，那是交互缺陷。
 *
 * 但**直接操作**（刻度、握筒）是另一回事：玩家手已经握着实物，画面再滞后就是"拖不动"。
 * 所以这两条路径调 [applyDirect] 一次把 θ 与 φ 同时写到位，指向状态机随后看到
 * `logical == physical`，不会再多走一段缓动。
 *
 * ## 边界
 *
 * - 模拟器上玩家凑不到目镜前（眼位固定），瞄准链路要 `telescope aim` 调试注入才能验；
 * - 手柄是静态占位位姿（KB C37），刻度拖动 / 握筒同样只能验"没有输入时不动"与调试注入；
 * - 星表没载入（`stars` 为空）时像面只有天体 / 黑盘，这是可接受的降级，不是失败。
 *
 * @param installation 安装结果（装配根位姿 / 球冠几何；本类只读）
 * @param mount 整机关节装配（写 ψ / φ / qA / qW 的唯一出口）
 * @param image 目镜像面盘（`null` = 建失败，望远镜照样能指向，只是没有画面）
 * @param screen 控制屏握持接线
 * @param panel 控制屏数字画面（刻度 / 缩略图 / 指示块；`null` = 建失败）
 * @param tube 镜筒握持接线
 * @param skyOrientation Stage → 天球的方向换算（组合根注入）
 */
@OptIn(ExperimentalSpatialApi::class)
class TelescopeAssemblyRig private constructor(
    private val installation: TelescopeInstallationRig,
    private val image: TelescopeImageRig?,
    private val screen: TelescopeScreenRig,
    private val panel: TelescopePanelRig?,
    private val tube: TelescopeTubeGripRig,
    private val skyOrientation: TelescopeSkyOrientation,
) {

    /** 转轴到窗心的距离 `d`（米）：像面观测要用它算虚距。 */
    private val apertureDistanceM: Double = installation.installation.assemblyDistanceM()

    /** 指向锥半角（度）：光轴不能偏出窗缘。 */
    private val apertureThetaMaxDegrees: Double =
        installation.installation.aperture.thetaMaxDegrees.coerceAtLeast(0.0)

    /** 指向锥半角（弧度）。 */
    private val apertureThetaMaxRadians: Double = Math.toRadians(apertureThetaMaxDegrees)

    /**
     * 镜筒能指到的最远角度（度，指向锥半角）。
     *
     * 用途：点准星时"画面里没有可导航光点"的兜底检索范围 —— 只在这个锥里找目标，
     * 锥外的目标摆过去也会被 `aimAtDirectionStage` 夹回边界（机械事实，不能假装转到了）。
     */
    val pointingConeHalfDegrees: Double
        get() = apertureThetaMaxDegrees

    /**
     * 倍率的归一化位置 `f ∈ [0,1]`：`M = 3000^f`。
     *
     * 取"连续 + 对数"而不是离散档位：右侧刻度是一条连续滑条（用户 2026-12-02 原话
     * "向上滑动是放大画面……向下滑动则是缩小画面"），离散档位会让滑条出现 6 段跳变。
     */
    var zoomFraction: Double = 0.0
        private set

    /** 逻辑视向 θ（画面跟它）。 */
    var logicalAngles: TelescopeMountAngles = TelescopeMountAngles(0.0, 0.0)
        private set

    /** 物理视向 φ（镜筒跟它）。 */
    var physicalAngles: TelescopeMountAngles = TelescopeMountAngles(0.0, 0.0)
        private set

    /** 指向状态机当前状态。 */
    var pointingState: TelescopePointingState = TelescopePointingState.HOLD
        private set

    /** 最近一帧像面求值结果；`null` = 还没求过（星表没载入 / 首帧）。 */
    var lastFrame: TelescopeFrame? = null
        private set

    /** 镜筒写入次数（调试读数）。 */
    var mountWrites: Int = 0
        private set

    /** 像面求值次数（调试读数）。 */
    var sampleCount: Int = 0
        private set

    /** 当前正在拖的刻度；`null` = 没在拖。 */
    var screenDrag: TelescopePanelDrag? = null
        private set

    /** 最近一帧射线打在面板上的位置；`null` = 没有射线 / 没打中。 */
    var lastPanelHit: TelescopePanelHit? = null
        private set

    /**
     * 支架屏上的射线落点光标本帧是否可见（转发 [TelescopePanelRig.isCursorVisible]）。
     *
     * 组合根用它做"一帧只画一个指向点"的仲裁；屏没建出来时恒为 `false`。
     */
    val panelCursorVisible: Boolean get() = panel?.isCursorVisible == true

    private var panelVisible = true
    private var reticleTapped = false
    private data class Pinch(val side: HandSide, val handM: Vec3, val hit: TelescopePanelHit)
    private var pinch: Pinch? = null
    val pinchSide get() = pinch?.side

    private fun Vec3.precise() = DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())

    val panelSurface: SpatialSurface = object : SpatialSurface {
        override val surfaceId = "telescope.panel"
        private fun hit(pointM: Vec3) = if (panel == null || !panelVisible) null else
            TelescopePanelLayout.project(panelFrame(), pointM.precise())?.takeIf { it.inside }

        override fun contains(pointM: Vec3) = hit(pointM) != null
        override fun consume(pointM: Vec3): Boolean {
            if (screenDrag != null || pinch != null || hit(pointM)?.zone != TelescopePanelZone.RETICLE) return false
            reticleTapped = true
            return true
        }
    }

    fun takeReticleTap(): Boolean = reticleTapped.also { reticleTapped = false }

    /** 注视选刻度，捏住后锁定轴。准星点击由平台单独派发。 */
    fun pinchPanel(side: HandSide, handM: Vec3?, originM: Vec3, direction: Vec3): Boolean {
        if (panel == null || !panelVisible) return false
        val ray = TelescopePanelRay(originM.precise(), direction.precise())
        val hit = TelescopePanelLayout.hit(panelFrame(), ray)?.takeIf { it.inside } ?: return false
        if (hit.zone != TelescopePanelZone.RETICLE && hit.zone != TelescopePanelZone.PREVIEW &&
            handM != null && screenDrag == null
        ) pinch = Pinch(side, handM, hit)
        return true
    }

    /**
     * 准星与导航联动的状态机（黄 / 绿、锁定 id、显示名）。
     *
     * 只由**导航回执**写（[applyLockFeedback] / [syncNavTarget]），不由"按下"写：
     * 用户 2026-12-02 的联动口径是"望远镜通知、导航判定、结果反馈"。
     */
    private val crosshair = TelescopeCrosshairLink()

    /** 准星状态（黄 = 未锁定 / 绿 = 已锁定）；只反映导航回执。 */
    val crosshairState: TelescopeCrosshairState get() = crosshair.state

    /** 已锁定的目标 id；`null` = 未锁定。 */
    val lockedTargetId: String? get() = crosshair.lockedTargetId

    /** 已锁定目标的显示名（绿准星旁显示的名字）；未锁定时 `null`。 */
    val lockedLabel: String? get() = crosshair.lockedLabel

    /** 最近一帧落在准星中心区域里的光点（瞄准 → 显示名字）。 */
    var aimedPick: TelescopeAimPick? = null
        private set

    /** 准星是否已锁定（绿色）。 */
    val isCrosshairLocked: Boolean get() = crosshair.isLocked

    /** 最近一帧的拖动结果（读数用）。 */
    var lastPanelSteer: TelescopePanelSteer? = null
        private set

    /** 最近一次算出的眼到目镜距离（米）；`null` = 没有眼位数据。 */
    var eyeDistanceM: Double? = null
        private set

    /**
     * 眼距 → 工作档的判定器（带 0.3 s 迟滞）。
     *
     * 判据与阈值见 [TelescopeVisibilityGate]：超过 [TelescopeEyepieceView.FREEZE_M]
     * 之后停取样、像面换单色盖板；那是本模块最大的一笔省法
     * （`ST/telescopeView` 实测 1.2–1.9 ms / 帧，而玩家常常离得很远）。
     */
    private val visibilityGate: TelescopeVisibilityGate = TelescopeVisibilityGate()

    /** 本帧判出的工作档（调试读数用）。 */
    var visibilityTier: TelescopeVisibilityTier = TelescopeVisibilityTier.ACTIVE
        private set

    /**
     * 调试强制距离（米）：**非 `null` 时压过真实眼位**。
     *
     * 模拟器的眼位固定在房间外、没有移动相机的 API（`emulator-screenshot` 技能），
     * 所以"凑到目镜前"这个产品条件在模拟器上永远不成立 —— 像面会一直淡出。
     * 这条后门只替换**距离输入**，淡入淡出 / 冻结缩略图仍走同一条产品代码。
     */
    private var forcedEyeDistanceM: Double? = null

    /**
     * 调试强制"相机—像面"间隙（米）：`null` = 产品值 [TelescopeEyepiecePlane.EYE_GAP_M]。
     *
     * 只给 `telescope gap` 用来量近裁剪面：5 mm 若被整块裁掉，真机上看到的是空筒，
     * 光看日志无法区分"没跟随"和"跟随了但被裁掉"。
     */
    private var forcedEyeGapM: Double? = null

    /**
     * 调试强制像面可见性（`telescope image on|off`）：`true` = 按产品逻辑。
     *
     * 只挡"产品路径的整体隐藏"（离开房间 / 拆装），不改采样与画面内容；
     * 截图 A/B 取证时靠它把像面单独关掉。
     */
    private var forcedImageVisible: Boolean = true

    /** 距上次玩家输入的时间（秒）。 */
    private var idleSeconds: Double = 0.0

    /** 像面求值节流剩余时间（秒）。 */
    private var sampleCooldown: Double = 0.0

    /** θ 或倍率自上帧以来是否被改过（决定要不要重新求值）。 */
    private var aimDirty: Boolean = true

    /** 上一次求值用的星表引用（换星表 = 必须重新求值）。 */
    private var lastStarsRef: List<CatalogStar>? = null

    /**
     * 上一次求值用的天体表**内容**指纹。
     *
     * `arrivedBodies` 由 `SystemSkyFromCruise.bodiesOf` **每帧重建**，引用恒变。
     * 2026-12-05 之前这里存的是引用，于是 `tablesChanged` 每帧为真 ——
     * 望远镜静止时也在按 20 Hz 重采样整张星表（实测 `ST/teleSample` 11–31 ms/帧，
     * 占望远镜视图开销的 80%）。改存内容指纹后，只有天体真的动了 / 换了才重采样。
     */
    private var lastBodiesSignature: Long? = null

    /** 上一次求值用的 θ 方向（装配根坐标），用来判"是否真的转了"。 */
    private var lastSampledDirection: DoubleVec3? = null

    /**
     * 上一次求值用的**天球**方向（含船姿 / 天球旋转），用来判"星场是否真的变了"。
     *
     * 只比镜筒角度是不够的：飞船转向时镜筒没动，但看到的整片星空会平移。
     * （以前这件事被"天体表每帧新引用"掩盖，修掉那个之后必须显式比它。）
     */
    private var lastSampledSkyDirection: DoubleVec3? = null

    /** 当前视场全角（度）。 */
    val fieldDegrees: Double get() = TelescopeZoom.fieldDegreesOf(zoomFraction)

    /** 当前倍率。 */
    val magnification: Double get() = TelescopeZoom.magnificationOf(zoomFraction)

    /** 控制屏握持状态（组合根用来判"现在射线该不该改指向"）。 */
    fun heldScreenShell() = if (screen.state == TelescopeScreenRig.State.HOLDING) screen.screenShellStageM() else null

    fun heldTubeShell() = if (tube.state == TelescopeTubeGripRig.State.HOLDING) {
        with(installation.installation) {
            TelescopeGrabShells.tubeShellM(assemblyPositionM, assemblyRotation, scale, logicalAngles)
        }
    } else null

    val screenState: TelescopeScreenRig.State get() = screen.state

    /** 镜筒握持状态。 */
    val tubeState: TelescopeTubeGripRig.State get() = tube.state

    /** 目镜眼杯顶的世界位置（Stage 米）；装配根位姿读不到时 `null`。 */
    fun eyepieceWorldPositionM(): DoubleVec3? = installation.mount.eyepieceWorldPositionM()

    /** 镜筒光轴的世界方向（Stage 单位向量）；读不到时 `null`。 */
    fun tubeAxisWorldDirection(): Vec3? = installation.mount.tubeAxisWorldDirection()

    /**
     * 准星当前的**天空方向**（天球坐标单位向量）。
     *
     * 十字准星是像面中心，它指向的就是逻辑视向 θ —— 采样用的是同一条方向
     * （[sampleAndPaint] 里 `stageDirection → skyDirection` 的同一段换算），
     * 所以"锁到的"与"目镜里看到的"永远是同一个方向。
     *
     * @return 天球坐标单位向量；换算结果退化时 `null`
     */
    fun skyAxisDirection(): Vec3? {
        val local = logicalAngles.direction()
        val stage = installation.installation.assemblyRotation.rotate(local)
        val sky =
            skyOrientation.toSky(Vec3(stage.x.toFloat(), stage.y.toFloat(), stage.z.toFloat()))
        return if (sky.x.isFinite() && sky.y.isFinite() && sky.z.isFinite() && sky.lengthSquared() > 1e-8f) {
            sky.normalized()
        } else {
            null
        }
    }

    /**
     * 推进一帧。
     *
     * @param input 本帧输入（双手位姿 / 扳机 / 屏幕射线 / 眼位 / 星表 / 天体表）
     * @return `true` = 本帧写了镜筒、像面或屏幕（调试读数用；`false` 是完全静止的一帧）
     */
    fun update(input: TelescopeUpdateInput): Boolean {
        val dt = if (input.deltaSeconds.isFinite() && input.deltaSeconds > 0.0) input.deltaSeconds else 0.0
        var wrote = false

        // ---- ⓪ 工作档：先把「玩家看不看得见」判出来 ----
        // 必须排在最前：眼距是后面每个分支都要用的量，而"看不见就停算"是本模块最大的一笔省法
        // （`ST/telescopeView` 实测 1.2–1.9 ms/帧，而玩家绝大多数时间不在目镜前）。
        // 判据本身带 0.3 s 迟滞（`TelescopeVisibilityGate`），所以"走远"不会抖、"凑近"立刻恢复。
        val eyeDistance = forcedEyeDistanceM ?: distanceToEyepieceM(input.eyePositionStage)
        eyeDistanceM = eyeDistance
        // 手里握着实物时不冻结：冻结会停掉 screen/tube 的 update，握持状态会卡在 HOLDING
        val gripFree =
            screen.state != TelescopeScreenRig.State.HOLDING &&
                tube.state != TelescopeTubeGripRig.State.HOLDING
        visibilityTier = visibilityGate.update(eyeDistance, input.nowSeconds)
        val panelProbe = perfTrace("ST/teleProbe") { probePanel(input) }
        val panelHit = panelProbe?.hit
        lastPanelHit = panelHit
        if (!visibilityTier.allowsCapture && gripFree && panelHit?.inside != true && screenDrag == null && pinch == null) {
            panel?.setCursor(null)
            // BUG-0306（2026-12-08 真机）：降级档**只停取样 / 上屏，不改画面**。
            // 旧实现在这里额外做了两件"改画面"的事 —— `setFrozenCover` 把像面换成单色板、
            // `setPreviewFrozen` 把支架屏星场关掉 —— 于是玩家在 1.7 m 的正常站位看到
            // 「白底 + 刻度 + 准星」，读成故障。那套盖板没有需求依据，已删除。
            //
            // 保留的只有 `setProximity`：它按眼距把像面透明度淡出，是距离的自然表现，
            // 不属于"降级换画面"。像面停在**最后一帧真实观测**上，凑近时立刻恢复实时。
            if (image?.setProximity(eyeDistance) == true) wrote = true
            return wrote
        }

        // ---- ① 握持仲裁：屏幕优先，其次镜筒 ----
        // 两个握持共用同一个按键。先看手离屏幕近不近，不够近再试镜筒；同一帧只允许一个生效。
        perfTrace("ST/teleGrip") {
            if (screen.state == TelescopeScreenRig.State.HOLDING) {
                if (!screen.debugHoldActive) {
                    val hand = input.handPosesStage.firstOrNull { it.hand == screen.grabbedHand }
                    wrote = screen.update(dt, hand) || wrote
                }
            } else if (tube.state == TelescopeTubeGripRig.State.HOLDING) {
                val hand = input.handPosesStage.firstOrNull { it.hand == tube.grabbedHand }
                val turn = tube.update(dt, hand, apertureThetaMaxDegrees)
                if (turn != null && applyDirect(turn.angles)) {
                    wrote = true
                }
            } else {
                val gripping = input.handPosesStage.filter { it.gripHeld }
                val candidates =
                    gripping.map { pose ->
                        pose to
                            ScreenOrTube(
                                screenDistanceM = screen.distanceToScreenM(pose),
                                tubeDistanceM =
                                    TelescopeTubeGrip.distanceToTubeM(
                                        handPositionStage = pose.positionM,
                                        assemblyPositionM = installation.installation.assemblyPositionM,
                                        assemblyRotation = installation.installation.assemblyRotation,
                                        scale = installation.installation.scale,
                                        angles = logicalAngles,
                                    ),
                            )
                    }
                val screenHand =
                    candidates
                        .filter { it.second.screenDistanceM <= TelescopeGrabShells.REACH_M }
                        .minByOrNull { it.second.screenDistanceM }
                val tubeHand =
                    candidates
                        .filter { it.second.tubeDistanceM <= TelescopeGrabShells.REACH_M }
                        .minByOrNull { it.second.tubeDistanceM }
                if (screenHand != null && (tubeHand == null || screenHand.second.screenDistanceM <= tubeHand.second.tubeDistanceM)) {
                    screen.tryBegin(screenHand.first)
                } else if (tubeHand != null) {
                    tube.tryBegin(tubeHand.first, logicalAngles)
                }
            }
        }

        // ---- ② 刻度拖动 + 射线落点光标 ----
        // 光标是 0.7° 角直径：尺寸必须按**本帧眼到落点**算，不能用固定标称距离
        // （2026-12-04 用户截图 #3：支架屏的环比中间屏 / HUD 大一号）。
        val eyeToCursorM =
            panelProbe?.let { probe ->
                val hit = probe.hit
                val eye = input.eyePositionStage
                if (hit == null || eye == null) {
                    null
                } else {
                    (probe.frame.pointAt(hit.u, hit.v) - eye).length()
                }
            }
        if (panel?.setCursor(panelHit, eyeToCursorM) == true) wrote = true
        // 有任一只手正握着实物（屏幕 / 镜筒）时不接受刻度：两种输入同时改一个自由度会打架。
        if (screen.state == TelescopeScreenRig.State.IDLE && tube.state == TelescopeTubeGripRig.State.IDLE) {
            wrote = updatePanelDrag(input.triggerHeld || pinch != null, panelHit) || wrote
        } else {
            pinch = null
            screenDrag = null
        }

        // ---- ③ 指向：θ → φ（HOLD 时零写入） ----
        val pointing =
            perfTrace("ST/telePointing") {
                TelescopePointing.update(
                    logical = logicalAngles,
                    physical = physicalAngles,
                    state = pointingState,
                    deltaSeconds = dt,
                    idleSeconds = idleSeconds,
                    fieldDegrees = fieldDegrees,
                )
            }
        pointingState = pointing.state
        if (pointing.wrote && installation.mount.applyMount(pointing.physical)) {
            physicalAngles = pointing.physical
            mountWrites++
            wrote = true
        }

        // ---- ④ 求值 + ⑤ 上屏 ----
        sampleCooldown -= dt
        val directionLocal = logicalAngles.direction()
        // 星场方向 = 镜筒方向 → 装配根 → Stage → 天球。判"变没变"必须用天球方向：
        // 飞船转向时镜筒角度不变，但整片星空会平移（见 `lastSampledSkyDirection`）。
        val stageDirection = installation.installation.assemblyRotation.rotate(directionLocal)
        val skyDirection =
            skyOrientation.toSky(
                Vec3(stageDirection.x.toFloat(), stageDirection.y.toFloat(), stageDirection.z.toFloat()),
            )
        val skyDirectionD =
            DoubleVec3(skyDirection.x.toDouble(), skyDirection.y.toDouble(), skyDirection.z.toDouble())
        val skyMoved =
            lastSampledSkyDirection?.let {
                directionChanged(it, skyDirectionD, SKY_DIRECTION_EPSILON_RADIANS)
            } ?: true
        val bodiesSignature = bodiesSignatureOf(input.bodies)
        val tablesChanged =
            lastStarsRef !== input.stars || lastBodiesSignature != bodiesSignature
        if ((aimDirty || skyMoved || tablesChanged) && sampleCooldown <= 0.0) {
            // 压力闸（`FrameTask.TELESCOPE_SAMPLE`）：TIGHT 起把取样降到 1.5 / 3 倍间隔。
            // 只抽"求值 + 上屏"，不动上面的瞄准与天球方向判定 —— 那两条是"变没变"的判据，
            // 跳过它们会让下一帧误以为"没变"，画面就此停住。
            if (FrameScheduler.admit(FrameTask.TELESCOPE_SAMPLE)) {
                wrote =
                    perfTrace("ST/teleSample") {
                        sampleAndPaint(input, directionLocal, skyDirectionD, bodiesSignature)
                    } || wrote
            }
        }

        // ---- ⑥ 显隐：眼镜头的距离决定像面透明度 ----
        // 支架屏**不跟眼位联动**：它装在目镜旁边，凑近读屏 / 点准星时眼距必然小于接管半径，
        // 拿"凑到目镜前"当"不看支架屏"会让星空整块消失（BUG-0250）。
        // 眼距在 ⓪ 已经算过（那是判工作档的输入），这里直接复用，不再重复求一次向量长度。
        if (image?.setProximity(eyeDistance) == true) wrote = true
        // 同一帧把像面推到"相机前一个间隙"（产品 30 mm，见 TelescopeEyepiecePlane.EYE_GAP_M）：
        // 玩家把头凑进目镜筒时，固定孔口的平面会落到相机后方（2026-12-03 用户实测）。
        // 只改位置不改内容，所以不触发网格重建。
        perfTrace("ST/teleImage") {
            if (image?.setEyeLocal(eyeLocalFor(input), eyeGapM()) == true) wrote = true
            // 压力闸（`FrameTask.TELESCOPE_PANEL`）：支架屏是**辅助读数**，抽帧只让数值晚一两帧到。
            // `setIndicators`（刻度 / 准星）不抽：那是玩家用来瞄准的量，晚一帧就对不上手。
            if (FrameScheduler.admit(FrameTask.TELESCOPE_PANEL)) {
                if (panel?.setPreview(lastFrame) == true) wrote = true
            }
            if (panel?.setIndicators(logicalAngles, zoomFraction, apertureThetaMaxRadians) == true) wrote = true
        }

        // ---- ⑦ 准星：瞄准谁 → 名字；锁定态 → 黄 / 绿 ----
        perfTrace("ST/teleCrosshair") {
            aimedPick = TelescopeCrosshair.aimedSpot(lastFrame)
            val label = crosshair.displayLabel(aimedPick?.label)
            if (panel?.setCrosshair(crosshair.state, label) == true) wrote = true
        }
        return wrote
    }

    /**
     * 屏幕刻度的一帧。
     *
     * 拖动是**绝对映射**（起点 + 当前偏移）：射线回到同一个 `(u, v)`，角度就回到同一个值。
     * 拖动期间射线划出面板边缘仍然继续（允许 `u` / `v` 越界），否则手指一离开刻度就卡住。
     *
     * @param hit 本帧射线与屏面的交点（已在 [update] 里算过；`null` = 没有射线 / 平行）
     * @return 本帧是否改了角度或倍率
     */
    private fun updatePanelDrag(held: Boolean, hit: TelescopePanelHit?): Boolean {
        val drag = screenDrag

        if (drag == null) {
            if (!held || hit == null) return false
            val started =
                TelescopePanelControl.begin(
                    zone = hit.zone,
                    hit = hit,
                    angles = logicalAngles,
                    zoomFraction = zoomFraction,
                    thetaMaxRadians = apertureThetaMaxRadians,
                ) ?: return false
            screenDrag = started
            lastPanelSteer = null
            Log.i(TAG, "TELESCOPE-VIEW: 抓住刻度 ${started.zone} u=${"%.3f".format(started.startU)} v=${"%.3f".format(started.startV)}")
            return true
        }

        if (!held) {
            screenDrag = null
            lastPanelSteer?.let { Log.i(TAG, "TELESCOPE-VIEW: 松手 ${it.describe()} 倍率=${"%.1f".format(magnification)}×") }
            return false
        }
        if (hit == null) return false

        val steer = TelescopePanelControl.update(drag, hit.u, hit.v, zoomFraction)
        lastPanelSteer = steer
        var changed = false
        if (steer.zoomFraction != zoomFraction) {
            zoomFraction = TelescopeZoom.clampFraction(steer.zoomFraction)
            aimDirty = true
            sampleCooldown = 0.0
            changed = true
        }
        if (!sameAngles(steer.angles, logicalAngles)) {
            changed = applyDirect(steer.angles) || changed
        }
        return changed
    }

    /**
     * 本帧手柄射线与支架屏的**交点和屏面**（纯几何，每帧一次）。
     *
     * 与 [TelescopePanelLayout.frameOf] 同源：屏幕的两个球关节旋转 + 整机摆放，
     * 不查平台的世界变换（平台没有这个接口）。屏面一起返回，是因为落点光标的
     * 角直径要按"眼到落点"换算（[TelescopePanelRig] 的 `cursorScaleFor`）。
     *
     * @return 交点与屏面；没有射线 / 与屏面平行时 `null`
     */
    private fun probePanel(input: TelescopeUpdateInput): PanelProbe? {
        val start = pinch
        val handM = input.pinchPointM
        val frame = panelFrame()
        if (start != null && handM != null) {
            val hit = TelescopePanelLayout.dragHit(frame, start.hit, (handM - start.handM).precise())
            if (hit != null) return PanelProbe(frame, hit)
        }
        if (start != null) {
            pinch = null
            screenDrag = null
        }
        val ray = input.panelRayStage ?: return null
        return PanelProbe(frame, TelescopePanelLayout.hit(frame, ray))
    }

    private fun panelFrame() =
        TelescopePanelLayout.frameOf(
            armRotation = screen.armRotation,
            wristRotation = screen.wristRotation,
            assemblyPositionM = installation.installation.assemblyPositionM,
            assemblyRotation = installation.installation.assemblyRotation,
            scale = installation.installation.scale,
        )

    /**
     * 直接操作：把 θ 与 φ 同时写到位（不再走 0.2 s 缓动）。
     *
     * 玩家手里抓着实物时，画面滞后会被读成"拖不动"；这一条与"射线改瞄准"不同，
     * 它本身就是玩家的输入，不是"想看的方位"。
     *
     * @return 是否写成功
     */
    private fun applyDirect(angles: TelescopeMountAngles): Boolean {
        if (!installation.mount.applyMount(angles)) return false
        logicalAngles = angles
        physicalAngles = angles
        pointingState = TelescopePointingState.HOLD
        idleSeconds = 0.0
        aimDirty = true
        sampleCooldown = 0.0
        mountWrites++
        return true
    }

    /** 换档：`+1` 放大、`-1` 缩小。返回新档位的一行读数。 */
    fun zoom(direction: Int): String {
        val steps = TelescopeObservation.FIELD_STEPS_DEGREES
        val nearest =
            steps.indices.minByOrNull { index ->
                val ratio = steps[index] / fieldDegrees.coerceAtLeast(TelescopeZoom.MIN_FIELD_DEGREES)
                abs(kotlin.math.ln(ratio))
            } ?: 0
        val next = (nearest + direction).coerceIn(0, steps.lastIndex)
        zoomFraction = TelescopeZoom.fractionOfFieldDegrees(steps[next])
        aimDirty = true
        sampleCooldown = 0.0
        val text = TelescopeAim.describeField(next)
        Log.i(TAG, "TELESCOPE-VIEW: 换档 $text")
        return text
    }

    /** 调试：直接设档位下标（越界自动夹住）。 */
    fun setFieldStep(index: Int): String {
        val steps = TelescopeObservation.FIELD_STEPS_DEGREES
        val clamped = index.coerceIn(0, steps.lastIndex)
        zoomFraction = TelescopeZoom.fractionOfFieldDegrees(steps[clamped])
        aimDirty = true
        sampleCooldown = 0.0
        return TelescopeAim.describeField(clamped)
    }

    /**
     * 调试：把 θ 设成给定的装配根角度（不经过玩家输入）。
     *
     * 模拟器上眼位固定、手柄射线不动，刻度 / 握筒的**产品路径**在模拟器上验不到；
     * 这条后门改的是 θ，之后仍然走 `TelescopePointing` / 采样 / 上屏的同一条产品代码。
     *
     * @param yawDegrees 方位角（度，绕 +Y；正 = 左舷）
     * @param pitchDegrees 俯仰角（度，正 = 抬头）
     * @return 一行回执
     */
    fun debugAim(yawDegrees: Double, pitchDegrees: Double): String {
        val requested =
            TelescopeMountAngles(Math.toRadians(yawDegrees), Math.toRadians(pitchDegrees))
        val clipped =
            TelescopeScreenGrab.clampToCone(requested.direction(), TelescopeAim.REST_DIRECTION, apertureThetaMaxRadians)
        logicalAngles = TelescopeMountAngles.fromDirection(clipped).withPitchClamped()
        idleSeconds = 0.0
        aimDirty = true
        sampleCooldown = 0.0
        val text =
            String.format(
                Locale.US,
                "瞄准 θ=%s（请求 %+.2f°/%+.2f°，指向锥 ±%.2f°）",
                logicalAngles.describe(),
                yawDegrees,
                pitchDegrees,
                apertureThetaMaxDegrees,
            )
        Log.i(TAG, "TELESCOPE-VIEW: 调试 $text")
        return text
    }

    /**
     * 调试：把准星对准一条**Stage 方向**（`telescope aim body <下标>` 的落点）。
     *
     * 与 [debugAim] 的区别只在输入：那条吃"装配根的角度"，这条吃"世界里的一个方向"。
     * 后续完全同一条产品链（装配根换算 → 锥角夹紧 → 俯仰限位 → 指向 → 采样 → 上屏）。
     *
     * @param directionStage Stage 空间的方向（不必单位化）
     * @return 一行回执；方向退化时说明失败
     */
    fun debugAimDirectionStage(directionStage: Vec3): String = aimAtDirectionStage(directionStage)

    /**
     * **产品路径**：把望远镜指向一条 Stage 方向（点准星锁定时自动瞄准目标用）。
     *
     * 与调试入口共用同一条链（装配根换算 → 锥角夹紧 → 俯仰限位 → 指向 → 采样），
     * 区别只在日志前缀：这一条是"玩家点了准星，仪器自己转过去"，不是后门。
     *
     * 指向锥夹紧仍然生效：目标在窗外锥外时转不到位，**画面里也就看不到它** ——
     * 这是镜筒的机械事实，不能靠"多转一点"绕开。
     *
     * @param directionStage Stage 空间的方向（不必单位化）
     * @return 一行回执
     */
    fun aimAtDirectionStage(directionStage: Vec3): String {
        if (!isUsable(directionStage)) return "瞄准失败：方向非法"
        val local = toAssemblyLocal(directionStage)
        val clipped = TelescopeScreenGrab.clampToCone(local, TelescopeAim.REST_DIRECTION, apertureThetaMaxRadians)
        logicalAngles = TelescopeMountAngles.fromDirection(clipped).withPitchClamped()
        idleSeconds = 0.0
        aimDirty = true
        sampleCooldown = 0.0
        // 夹过角就说明"自动对准"没真的把目标放到准星上：回执里必须说清，
        // 否则玩家只看到准星绿了、目标却还在画面边缘，会以为瞄准坏了。
        val clampedDegrees = angleBetweenDegrees(local, clipped)
        val note =
            if (clampedDegrees > AIM_CLAMP_NOTE_DEGREES) {
                String.format(Locale.US, "（超出指向锥，已夹到边界 %.2f°）", clampedDegrees)
            } else {
                ""
            }
        val text =
            String.format(
                Locale.US,
                "瞄准 θ=%s（朝向世界方向 %.3f/%.3f/%.3f，指向锥 ±%.2f°）%s",
                logicalAngles.describe(),
                directionStage.x,
                directionStage.y,
                directionStage.z,
                apertureThetaMaxDegrees,
                note,
            )
        Log.i(TAG, "TELESCOPE-VIEW: $text")
        return text
    }

    /**
     * 准星点击时"该锁谁"：整幅画面里离准星最近、**且有跃迁目标**的光点。
     *
     * 只读：本函数不改任何状态（瞄准 / 通知导航 / 回执全在 [applyLockFeedback] 与组合根）。
     *
     * @return 候选光点；画面里没有可锁定天体时 `null`
     */
    fun lockCandidate(): TelescopeAimPick? = TelescopeCrosshair.nearestLockableSpot(lastFrame)

    /** 上次 [lockCandidate] 时被跳过的不可锁定光点（日志用；没有 = 空表）。 */
    fun skippedLockSpots(): List<String> = TelescopeCrosshair.skippedSpots(lastFrame, lockCandidate())

    /**
     * **导航回执**：把准星设成已锁定（绿）或未锁定（黄）。
     *
     * 用户口径：望远镜只发通知，导航判定后把结果回执过来 —— 成功才变绿。
     * 望远镜**不跟随**导航改锁的新目标（那条由 [syncNavTarget] 变黄处理）。
     *
     * @param targetId 导航回执里锁定的目标 id
     * @param label 目标显示名（绿准星旁显示它）
     * @param success 导航是否执行了锁定
     * @param note 回执说明（日志用）
     */
    fun applyLockFeedback(targetId: String?, label: String?, success: Boolean, note: String) {
        val locked = success && !targetId.isNullOrEmpty()
        if (locked) {
            crosshair.confirmLock(targetId!!, label)
        } else {
            crosshair.rejectLock()
        }
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "TELESCOPE-VIEW: 导航回执 %s → 准星%s · %s",
                if (locked) "锁定成功" else "未锁定",
                if (locked) "绿" else "黄",
                note,
            ),
        )
    }

    /**
     * **每帧**同步导航当前锁定的目标 id（单向：只读驾驶会话，不反向指挥它）。
     *
     * 导航被别处改锁（平板选行 / 抵达 / 错过）时，望远镜准星必须回黄，
     * 但**不跟着去瞄**新目标 —— 用户 2026-12-02 原话：
     * "如果锁定失败，或者被导航系统切换了锁定目标，则望远镜准心变黄，
     * 望远镜不会跟随导航系统去瞄准新目标"。
     *
     * @param navTargetId 驾驶会话当前锁定目标 id；`null` = 没有锁定
     */
    fun syncNavTarget(navTargetId: String?) {
        val previous = lockedTargetId
        when (crosshair.observeNavigation(navTargetId)) {
            TelescopeNavDrift.NOT_LOCKED,
            TelescopeNavDrift.STILL_LOCKED,
            -> Unit
            TelescopeNavDrift.NAV_CLEARED ->
                Log.i(TAG, "TELESCOPE-VIEW: 导航清锁 → 准星变黄（望远镜不跟随）")
            TelescopeNavDrift.NAV_SWITCHED ->
                Log.i(
                    TAG,
                    "TELESCOPE-VIEW: 导航改锁（$previous → ${navTargetId ?: "无"}）→ 准星变黄；望远镜不跟随新目标",
                )
        }
    }

    /**
     * **手动解除锁定**：准星立刻回黄（导航清锁由组合根调 `clearWarpTarget`）。
     *
     * @param note 触发说明（日志用）
     * @return 之前是否处于锁定态
     */
    fun unlockCrosshair(note: String): Boolean {
        val wasLocked = crosshair.release()
        if (wasLocked) Log.i(TAG, "TELESCOPE-VIEW: 解除锁定 → 准星变黄 · $note")
        return wasLocked
    }

    /**
     * 调试：在装配根坐标里抓住屏幕（`telescope grab x y z`）。
     *
     * @param handPositionAssemblyM 手的位置（装配根坐标，米）
     * @return 是否进入握持态
     */
    fun debugGrabScreen(handPositionAssemblyM: DoubleVec3): Boolean =
        screen.debugGrab(handPositionAssemblyM)

    /**
     * 调试：把手移到新位置（装配根坐标，米），走真实反解。
     *
     * @return 是否写成功
     */
    fun debugMoveScreen(handPositionAssemblyM: DoubleVec3): Boolean =
        screen.debugMove(handPositionAssemblyM)

    /** 调试：松手（姿态停在原处）。 */
    fun debugReleaseScreen() {
        screen.release("调试松手")
    }

    /** 调试：两个球关节回静止姿态（后门；产品松手不回位）。 */
    fun debugResetScreen(): Boolean = screen.resetToRest()

    /**
     * 调试：在镜筒旁握住镜筒（`telescope tube grab`）。
     *
     * 起点取"俯仰轴 + 沿光轴 0.25 m + 向上 5 cm"——一定落在抓取半径内，
     * 之后由 `telescope tube turn` 注入相对旋转，走同一条 [TelescopeTubeGrip.turn]。
     *
     * @return 是否进入握持态
     */
    fun debugGrabTube(): Boolean {
        val direction = logicalAngles.direction()
        val handLocal =
            TelescopeTubeGrip.PITCH_AXIS_LOCAL_M +
                direction * 0.25 +
                DoubleVec3(0.0, 0.05, 0.0)
        val ok = tube.debugGrab(handLocal, DoubleQuat.IDENTITY, logicalAngles)
        if (ok) {
            Log.i(TAG, "TELESCOPE-VIEW: 调试握筒 手=${handLocal.describe()}")
        }
        return ok
    }

    /**
     * 调试：在握筒状态下注入一次相对旋转（装配根坐标，度）。
     *
     * @param yawDegrees 绕 +Y 的增量（正 = 左舷）
     * @param pitchDegrees 绕 +X 的增量（正 = 抬头）
     * @return 是否写成功
     */
    fun debugTurnTube(yawDegrees: Double, pitchDegrees: Double): Boolean {
        val delta =
            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, Math.toRadians(yawDegrees)) *
                DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, Math.toRadians(pitchDegrees))
        val turn = tube.debugTurn(delta, logicalAngles, apertureThetaMaxDegrees) ?: return false
        return applyDirect(turn.angles)
    }

    /** 调试：松开镜筒（停在当前角度）。 */
    fun debugReleaseTube() {
        tube.release("调试松手")
    }

    /**
     * 调试：强制眼到目镜的距离（`telescope eye on|off|<米>`）。
     *
     * 负值有意义：目镜口是"眼杯顶"，玩家的头可以继续往里伸到筒底
     * （`TelescopeEyepiecePlane.BORE_BOTTOM_OFFSET_Y_M`），像面跟着退到筒底。
     * 模拟器的头显位姿走不到那里，只能用这条后门验"跟随 → 触底"。
     *
     * @param distanceM 距离（米，允许负值）；`null` = 恢复真实眼位。`0` = 按"贴着眼杯"处理
     * @return 一行回执
     */
    fun debugForceEyepiece(distanceM: Double?): String {
        forcedEyeDistanceM =
            if (distanceM != null && distanceM.isFinite()) distanceM else null
        val text =
            if (forcedEyeDistanceM == null) {
                "目镜距离恢复真实眼位"
            } else {
                String.format(Locale.US, "目镜距离强制 %.3fm（可见度 %.2f）", forcedEyeDistanceM!!, TelescopeEyepieceView.opacityForDistance(forcedEyeDistanceM))
            }
        Log.i(TAG, "TELESCOPE-VIEW: 调试 $text")
        return text
    }

    /**
     * 调试：强制"相机—像面"的跟随间隙（`telescope gap <毫米>|off`）。
     *
     * 存在的理由：产品口径的 5 mm 可能落在平台的**近裁剪面**之内（太近会被整块裁掉，
     * 画面反而变成空筒）。这条指令让间隙可调，用同一机位 A/B 就能量出"从多少毫米起
     * 才画得出来"，是真机上唯一能验证这件事的手段。
     *
     * @param gapM 间隙（米）；`null` = 恢复 [TelescopeEyepiecePlane.EYE_GAP_M]
     * @return 一行回执
     */
    fun debugForceEyeGap(gapM: Double?): String {
        forcedEyeGapM = if (gapM != null && gapM.isFinite()) gapM else null
        val effective = eyeGapM()
        val text =
            String.format(
                Locale.US,
                "跟随间隙=%s（生效 %.1fmm）",
                if (forcedEyeGapM == null) "产品值" else "调试值",
                effective * 1000.0,
            )
        Log.i(TAG, "TELESCOPE-VIEW: 调试 $text")
        return text
    }

    /** 当前生效的跟随间隙（米）：调试值夹进合法区间，否则产品值。 */
    private fun eyeGapM(): Double =
        TelescopeEyepiecePlane.effectiveGapM(forcedEyeGapM ?: TelescopeEyepiecePlane.EYE_GAP_M)

    /**
     * 调试：强制像面可见 / 隐藏（`telescope image on|off`）。
     *
     * 只用于截图 A/B 取证：同一机位拍两张求差，就能量出像面画在哪、有多亮。
     * 它绕过的是"接近淡入淡出"这一层，采样与画面内容仍走产品代码。
     *
     * @param visible `true` = 强制可见，`false` = 强制隐藏
     * @return 一行回执
     */
    fun debugForceImage(visible: Boolean): String {
        forcedImageVisible = visible
        image?.setVisible(visible)
        val text = if (visible) "像面强制可见" else "像面强制隐藏（A/B 取证用）"
        Log.i(TAG, "TELESCOPE-VIEW: 调试 $text")
        return text
    }

    /**
     * 调试：模拟一次刻度拖动（不经过射线）。
     *
     * @param zone 拖动哪条刻度
     * @param deltaU 横向拖动量（归一化面板宽；右为正）
     * @param deltaV 纵向拖动量（归一化面板高；上为正）
     * @return 一行回执
     */
    fun debugSlide(zone: TelescopePanelZone, deltaU: Double, deltaV: Double): String {
        val start =
            when (zone) {
                TelescopePanelZone.LEFT_PITCH -> TelescopePanelHit(u = 0.07, v = 0.5, distanceM = 0.5)
                TelescopePanelZone.BOTTOM_YAW -> TelescopePanelHit(u = 0.5, v = 0.09, distanceM = 0.5)
                TelescopePanelZone.RIGHT_ZOOM -> TelescopePanelHit(u = 0.93, v = 0.5, distanceM = 0.5)
                else -> return "telescope：这条分区不能拖动（$zone）"
            }
        val drag =
            TelescopePanelControl.begin(zone, start, logicalAngles, zoomFraction, apertureThetaMaxRadians)
                ?: return "telescope：起点非法"
        val steer = TelescopePanelControl.update(drag, start.u + deltaU, start.v + deltaV, zoomFraction)
        if (steer.zoomFraction != zoomFraction) {
            zoomFraction = TelescopeZoom.clampFraction(steer.zoomFraction)
            aimDirty = true
            sampleCooldown = 0.0
        }
        val wrote = if (!sameAngles(steer.angles, logicalAngles)) applyDirect(steer.angles) else false
        return String.format(
            Locale.US,
            "telescope：%s 写入=%s · %s · 视场=%.4f° 倍率=%.1f×%s",
            steer.describe(),
            if (wrote) "是" else "否",
            logicalAngles.describe(),
            fieldDegrees,
            magnification,
            if (steer.clamped) "（限位）" else "",
        )
    }

    /** 调试：把镜筒立刻摆到 θ（跳过缓动，只用于看"镜筒真的转了"）。 */
    fun debugSnapMount(): Boolean {
        val ok = installation.mount.applyMount(logicalAngles)
        if (ok) {
            physicalAngles = logicalAngles
            pointingState = TelescopePointingState.HOLD
            mountWrites++
            Log.i(TAG, "TELESCOPE-VIEW: 调试 镜筒直接摆到 ${logicalAngles.describe()}")
        }
        return ok
    }

    /** 像面整体可见性（离开房间 / 拆装时关掉，省一次 draw）。 */
    fun setImageVisible(visible: Boolean) {
        panelVisible = visible
        if (!visible) {
            pinch = null
            screenDrag = null
            reticleTapped = false
            lastPanelHit = null
        }
        image?.setVisible(visible && forcedImageVisible)
        panel?.setVisible(visible)
    }

    /**
     * 调试：把支架屏叠层沿屏面法线外移 [offsetMm] 毫米（正 = 更靠近观测者，0 = 产品位置）。
     *
     * 判据只有一条：外移之后刻度 / 准星 / 光标**出现了** ⇒ 图层是被屏体挡住的（位姿问题）；
     * 怎么挪都不出现 ⇒ 图层根本没画出来（材质 / 网格问题）。两种结论的修法完全不同。
     *
     * @param offsetMm 额外法线偏移（毫米）
     * @return 一行回执（带叠层根局部坐标）
     */
    fun debugPanelLift(offsetMm: Double): String {
        val rig = panel ?: return "telescope：支架屏没建（叠层缺失）"
        val ok = rig.setDebugNormalOffset((offsetMm / 1000.0).toFloat())
        return if (ok) {
            String.format(
                Locale.US,
                "telescope：支架屏叠层外移 %.1f mm · %s",
                offsetMm,
                rig.describe(),
            )
        } else {
            "telescope：叠层外移失败（位姿没写进去）"
        }
    }

    /**
     * 目镜眼杯顶的世界坐标（Stage 坐标，米）。
     *
     * 用来验证锚点是否真的落在资产的眼杯上 —— 2026-12-02 之前
     * `EYEPIECE_OFFSET_Z_M` 写成 0，锚点落在镜筒中段上方 0.65 m 的空中，
     * 目镜孔里自然是空的。这条读数就是那类错误的判据。
     */
    private fun eyepiecePoseText(): String {
        val position = eyepieceWorldPositionM() ?: return "目镜锚点=未知"
        return String.format(Locale.US, "目镜锚点=(%.3f, %.3f, %.3f)m", position.x, position.y, position.z)
    }

    /**
     * 支架屏平面在 Stage 里的位姿（`telescope status` 用）。
     *
     * 与求交（`TelescopePanelLayout.hit`）**同一份** `frameOf` 结果：这一行的中心就是
     * 射线命中 `u = 0.5 / v = 0.5` 时打到的世界点。排查"射线打不中屏 / 光标落错格"时
     * 先比这一行与截图里屏面的位置，能立刻分清是**平面算错**还是**图层没画出来**。
     */
    private fun panelPlaneText(): String {
        val placed = installation.installation
        val frame =
            TelescopePanelLayout.frameOf(
                armRotation = screen.armRotation,
                wristRotation = screen.wristRotation,
                assemblyPositionM = placed.assemblyPositionM,
                assemblyRotation = placed.assemblyRotation,
                scale = placed.scale,
            )
        return String.format(
            Locale.US,
            "屏面=中心(%.3f, %.3f, %.3f)m 右(%+.2f, %+.2f, %+.2f) 上(%+.2f, %+.2f, %+.2f) 法线(%+.2f, %+.2f, %+.2f) %.0f×%.0fmm",
            frame.centerM.x,
            frame.centerM.y,
            frame.centerM.z,
            frame.rightAxis.x,
            frame.rightAxis.y,
            frame.rightAxis.z,
            frame.upAxis.x,
            frame.upAxis.y,
            frame.upAxis.z,
            frame.normal.x,
            frame.normal.y,
            frame.normal.z,
            frame.widthM * 1000.0,
            frame.heightM * 1000.0,
        )
    }

    /** 从屏幕上读一行读数（`telescope status`）：视场 / θ / φ / 像面 / 屏幕状态。 */
    fun describe(): String {
        val viewText =
            String.format(
                Locale.US,
                "θ=%s φ=%s 状态=%s 视场=%.4f° 倍率=%.1f× 倍率刻度=%.3f 指向锥=±%.2f°",
                logicalAngles.describe(),
                physicalAngles.describe(),
                pointingState,
                fieldDegrees,
                magnification,
                zoomFraction,
                apertureThetaMaxDegrees,
            )
        val imageText = image?.describe() ?: "像面=缺失"
        val frameText = lastFrame?.describe() ?: "尚未求值"
        val panelText = panel?.describe() ?: "支架屏=缺失"
        val dragText =
            when {
                screenDrag != null -> "拖动中 ${screenDrag!!.zone}"
                lastPanelSteer != null -> "上次拖动 ${lastPanelSteer!!.describe()}"
                else -> "未拖动"
            }
        val hitText =
            lastPanelHit?.let {
                String.format(Locale.US, "命中(%s u=%.3f v=%.3f)", it.zone, it.u, it.v)
            } ?: "无命中"
        val lockText =
            String.format(
                Locale.US,
                "准星=%s 锁定=%s 瞄准=%s",
                if (isCrosshairLocked) "绿" else "黄",
                lockedTargetId ?: "无",
                aimedPick?.describe() ?: "无",
            )
        return "$viewText | $imageText | $frameText | $panelText | $dragText $hitText | $lockText | 镜筒写入=$mountWrites 求值=$sampleCount | ${screen.describe()} | ${tube.describe()} | ${eyepiecePoseText()} | ${assemblyPoseText()} | ${panelPlaneText()}" +
            (forcedEyeDistanceM?.let { String.format(Locale.US, " | 目镜距离强制=%.3fm", it) } ?: "") +
            (if (forcedImageVisible) "" else " | 像面强制隐藏")
    }

    /**
     * 装配根在世界里的位姿（`telescope status` 用）。
     *
     * 支架屏的**平面**由这两个量 + 两个球关节算出（见 `TelescopePanelLayout.frameOf`），
     * 但 `屏幕 … 屏心=` 是**装配根坐标**。要在模拟器上用 `telescope ray` 打屏，
     * 必须先把装配根坐标换到 Stage：有这一行才能换，不用猜墙在哪。
     */
    private fun assemblyPoseText(): String {
        val installation = installation.installation
        val yawDegrees = Math.toDegrees(installation.facingYawRadians)
        return String.format(
            Locale.US,
            "整机=%s 装配根=(%.3f, %.3f, %.3f)m 偏航=%+.1f° 缩放=%.3f",
            if (this.installation.summoned) "放出" else "收起",
            installation.assemblyPositionM.x,
            installation.assemblyPositionM.y,
            installation.assemblyPositionM.z,
            yawDegrees,
            installation.scale,
        )
    }

    /** 拆掉像面与数字画面（整机与舷窗由 `TelescopeInstallationRig` 自己释放）。 */
    fun dispose() {
        image?.dispose()
        panel?.dispose()
    }

    /** 求值一帧并画到像面盘。 */
    private fun sampleAndPaint(
        input: TelescopeUpdateInput,
        directionLocal: DoubleVec3,
        skyDirection: DoubleVec3,
        bodiesSignature: Long,
    ): Boolean {
        val observation =
            runCatching {
                    TelescopeObservation(
                        axis = skyDirection,
                        fieldDegrees = fieldDegrees,
                        apertureDistanceM = apertureDistanceM,
                    )
                }
                .onFailure { Log.w(TAG, "TELESCOPE-VIEW: 观测参数非法 -> ${it.message}") }
                .getOrNull()
                ?: return false

        val frame = TelescopeSkySampler.sample(observation, input.stars, input.bodies)
        lastFrame = frame
        lastSampledDirection = directionLocal
        lastSampledSkyDirection = skyDirection
        lastStarsRef = input.stars
        lastBodiesSignature = bodiesSignature
        sampleCooldown = TelescopeAim.SAMPLE_INTERVAL_SECONDS
        aimDirty = false
        sampleCount++
        val painted = image?.apply(frame) ?: false
        return painted
    }

    /**
     * 天体表的**内容**指纹（不是引用）：`label` + 量化方向（0.01°）+ 量化角径（0.01°）+ 颜色（1/255）。
     *
     * `arrivedBodies` 每帧由 `SystemSkyFromCruise.bodiesOf` 重建，但系内天体在相邻帧之间
     * 的方向 / 角径变化远小于量化步长。这里只混算十几项整数（< 10 µs），换来
     * "内容没变就不重采样 8 900 颗恒星"。
     *
     * 量化到 0.01° 的依据：30° 档 512 px 像面 ≈ 0.059°/px，0.01° 是 1/6 px —— 
     * 小于它能看出的差别，而巡航时天体每帧的角位移又常常小于它。
     */
    private fun bodiesSignatureOf(bodies: List<SkyBody>): Long {
        var hash = bodies.size.toLong() * 1_000_003L
        for (body in bodies) {
            hash = hash * 31 + body.label.hashCode()
            hash = hash * 31 + (body.direction.x * 100.0).toLong()
            hash = hash * 31 + (body.direction.y * 100.0).toLong()
            hash = hash * 31 + (body.direction.z * 100.0).toLong()
            hash = hash * 31 + (body.effectivePhysicalHalfAngleDegrees * 100.0).toLong()
            hash = hash * 31 + (body.red * 255.0).toLong()
            hash = hash * 31 + (body.green * 255.0).toLong()
            hash = hash * 31 + (body.blue * 255.0).toLong()
        }
        return hash
    }

    /** 眼睛到目镜眼杯顶的距离（米）；没有眼位或算不出眼杯时 `null`。 */
    private fun distanceToEyepieceM(eyeStage: DoubleVec3?): Double? {
        val eye = eyeStage ?: return null
        val eyepiece = eyepieceWorldPositionM() ?: return null
        return (eye - eyepiece).length()
    }

    /**
     * 眼睛在**目镜锚点本地坐标**里的位置（米）；没有眼位 / 位姿读不到时 `null`。
     *
     * 调试强制距离（`telescope eye <米>`）时合成一个"沿孔轴、横向为 0"的眼位：
     * 模拟器的相机搬不到孔里，不合成的话 [TelescopeEyepiecePlane] 这条产品路径
     * 就永远只有"静止"一个分支可验。
     */
    private fun eyeLocalFor(input: TelescopeUpdateInput): DoubleVec3? {
        val forced = forcedEyeDistanceM
        if (forced != null) {
            return DoubleVec3(
                0.0,
                -TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M + forced,
                0.0,
            )
        }
        val eye = input.eyePositionStage ?: return null
        return installation.mount.stageToEyepieceLocalM(eye)
    }

    /** Stage 方向 → 装配根坐标（只转，不平移：方向向量）。 */
    private fun toAssemblyLocal(directionStage: Vec3): DoubleVec3 =
        installation.installation.assemblyRotation
            .conjugate()
            .rotate(
                DoubleVec3(
                    directionStage.x.toDouble(),
                    directionStage.y.toDouble(),
                    directionStage.z.toDouble(),
                ),
            )

    /** 一次握持候选的两个距离（米）。 */
    private data class ScreenOrTube(val screenDistanceM: Double, val tubeDistanceM: Double)

    companion object {

        /** 日志标签。 */
        private const val TAG = "ST-TELESCOPE-VIEW"

        /** θ 变化判据（弧度）：小于它当作"没动"，不触发重新求值。 */
        private const val DIRECTION_EPSILON_RADIANS: Double = 1e-5

        /**
         * **天球**方向变化判据（弧度）：0.05° ≈ 8.7e-4 rad。
         *
         * 比镜筒的 1e-5 粗得多，因为这一项含船姿 / 天球旋转的抖动：模拟器上头显位姿
         * 每帧都有微小漂移，用 1e-5 会让望远镜"静止时也在重采样"。
         * 0.05° 在 30° 档 512 px 像面上约 0.85 px —— 小于它能看出的星点位移。
         */
        private const val SKY_DIRECTION_EPSILON_RADIANS: Double = 8.7e-4

        /** 角度判据（弧度）：0.001° 以内当作同一角度。 */
        private const val ANGLE_EPSILON_RADIANS: Double = 1.7e-5

        /**
         * 夹角阈值（度）：自动瞄准被指向锥夹过多少才算"没真的对准"。
         *
         * 0.2° 约等于准星十字自身的半宽在 30° 档下的对应角 —— 比它小就当已经居中，
         * 免得每次微小的浮点夹取都在回执里多一句解释。
         */
        private const val AIM_CLAMP_NOTE_DEGREES: Double = 0.2

        /**
         * 建出可交互的一架望远镜。
         *
         * 像面 / 数字画面建失败（平台拒绝 MeshResource）不算安装失败：望远镜照样能指向，
         * 只是目镜里没有画面 —— 玩家看到的是真实的目镜与窗外星空。
         *
         * @param installation 已装好的整套（整机 + 球冠舷窗 + 窗内世界）
         * @param skyOrientation Stage → 天球的方向换算
         * @return 可交互的 rig
         */
        fun attach(
            installation: TelescopeInstallationRig,
            skyOrientation: TelescopeSkyOrientation = TelescopeSkyOrientation.IDENTITY,
            namePlateExecutor: Executor? = null,
            namePlateTypeface: Typeface? = null,
        ): TelescopeAssemblyRig {
            val image =
                if (installation.mount.available) {
                    TelescopeImageRig.attach(installation.mount.eyepieceAnchor)
                } else {
                    null
                }
            val screen = TelescopeScreenRig(installation.mount, installation.installation)
            val panel = TelescopePanelRig.attach(installation.mount.screenNode, namePlateExecutor, namePlateTypeface)
            val tube = TelescopeTubeGripRig(installation.installation)
            Log.i(
                TAG,
                "TELESCOPE-VIEW: 建好 像面=${image != null} 支架屏=${panel != null} 握屏=${screen.jointsAvailable} " +
                    "d=${String.format(Locale.US, "%.3f", installation.installation.assemblyDistanceM())}m " +
                    "指向锥=±${String.format(Locale.US, "%.2f", installation.installation.aperture.thetaMaxDegrees)}°",
            )
            return TelescopeAssemblyRig(
                installation = installation,
                image = image,
                screen = screen,
                panel = panel,
                tube = tube,
                skyOrientation = skyOrientation,
            )
        }

        /** 方向是否真的变了（按夹角，不按分量：分量差在大角度下不可比）。 */
        private fun directionChanged(
            previous: DoubleVec3,
            current: DoubleVec3,
            epsilon: Double = DIRECTION_EPSILON_RADIANS,
        ): Boolean = TelescopeScreenGrab.angleBetween(previous, current) > epsilon

        /** 两个角度是否相同（含 yaw 的 ±π 回绕，用方向夹角判）。 */
        private fun sameAngles(first: TelescopeMountAngles, second: TelescopeMountAngles): Boolean =
            TelescopeScreenGrab.angleBetween(first.direction(), second.direction()) <= ANGLE_EPSILON_RADIANS

        /** 方向是否可用（有限、非零）。 */
        private fun isUsable(direction: Vec3): Boolean =
            direction.x.isFinite() &&
                direction.y.isFinite() &&
                direction.z.isFinite() &&
                abs(direction.x) + abs(direction.y) + abs(direction.z) > 1e-4f

        /**
         * 两个方向的夹角（度）。
         *
         * 用点积而不是分量差：分量差在大角度下与真实夹角不成比例。
         * 非单位向量先归一化；退化输入返回 0（调用方只用来决定"要不要打提示"）。
         */
        private fun angleBetweenDegrees(first: DoubleVec3, second: DoubleVec3): Double {
            val a = first.normalized()
            val b = second.normalized()
            val dot = DoubleVec3.dot(a, b)
            if (!dot.isFinite()) return 0.0
            return Math.toDegrees(acos(dot.coerceIn(-1.0, 1.0)))
        }
    }
}

/**
 * 一帧的支架屏探测结果：屏面 + 射线交点。
 *
 * 两者来自**同一份** `TelescopePanelLayout.frameOf`（与求交、`telescope status` 的
 * `屏面=` 读数同源），所以"点在哪"与"光标多大"不会各算一遍。
 *
 * @param frame 本帧屏面（Stage 坐标：中心 / 三轴 / 宽高，已含整机缩放）
 * @param hit 射线交点（归一化坐标 + 命中距离）；`null` = 射线与屏面平行 / 在背面
 */
private data class PanelProbe(
    val frame: TelescopePanelFrame,
    val hit: TelescopePanelHit?,
)

/**
 * 一帧的望远镜输入。
 *
 * @param deltaSeconds 帧间隔（秒；非有限 / `<= 0` 按 0 处理）
 * @param handPosesStage 本帧双手位姿（Stage 坐标，米）；空表 = 没有手部数据（模拟器常态）
 * @param triggerHeld 右手扳机是否**按住**（刻度拖动用；点击语义仍归 HUD）
 * @param panelRayStage 手柄射线（Stage 坐标）；`null` = 没有射线
 * @param eyePositionStage 眼睛位置（Stage 米）；`null` = 没有眼位数据
 * @param stars 星表恒星（空表 = 只看天体）
 * @param bodies 本帧天体表（与舷窗同一份，顺序 = 主星在前）
 */
data class TelescopeUpdateInput(
    val deltaSeconds: Double,
    val handPosesStage: List<TelescopeHandPose> = emptyList(),
    val triggerHeld: Boolean = false,
    val panelRayStage: TelescopePanelRay? = null,
    val eyePositionStage: DoubleVec3? = null,
    val stars: List<CatalogStar> = emptyList(),
    val bodies: List<SkyBody> = emptyList(),
    /**
     * 单调时钟（秒），供 [TelescopeVisibilityGate] 的停留计时用。
     *
     * `NaN` = 调用方不给时钟：此时冻结会被推迟（见 gate 的说明），
     * 也就是退回"一直全速"，不会因为缺时钟而误冻结。
     */
    val nowSeconds: Double = Double.NaN,
    val pinchPointM: Vec3? = null,
)
