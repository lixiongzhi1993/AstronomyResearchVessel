package com.spacetraveler.starmap.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.math.Quat
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.StarMapMessage
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartLegs
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.ShipMarkerStyle
import com.spacetraveler.starmap.StarMapControls
import com.spacetraveler.starmap.StarMapFlightFeed
import com.spacetraveler.starmap.StarMapFoldRadii
import com.spacetraveler.starmap.StarMapFraming
import com.spacetraveler.starmap.StarMapLinkage
import com.spacetraveler.starmap.StarMapLinkageGoal
import com.spacetraveler.starmap.StarMapLinkagePlanner
import com.spacetraveler.starmap.StarMapLinkageStage
import com.spacetraveler.starmap.StarMapMotion
import com.spacetraveler.starmap.StarMapSandbox
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapShipLinkTone
import com.spacetraveler.starmap.StarMapStructureRef
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.starmap.StarMapTierMarks
import com.spacetraveler.starmap.StarMapView
import com.spacetraveler.starmap.StarMapWaypoint
import com.spacetraveler.starmap.StarMapWaypointLayout
import com.spacetraveler.starmap.StarMapWaypoints
import com.spacetraveler.starmap.shipMarkerOf
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.WarpLocation
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 全息星图的**组合根**：把纯逻辑（`StarMapControls` / 点云 / 标记）接到场景与面板上。
 *
 * ## 三层分工
 *
 * | 层 | 谁 | 做什么 |
 * | --- | --- | --- |
 * | 纯逻辑 | `StarMapControls` / `StarMapPointCloud` / `StarMapSandbox` | 视角、锁定、坐标换算（可在 JVM 上测） |
 * | 实体层 | [StarMapRig] | 建网格、每帧写变换（只在主线程） |
 * | 面板 | `StarMapTabletPanel` | 按钮 → 调本类的公开方法 |
 *
 * 本类只做**装配与时序**：星表何时读完、实体何时能建、面板何时能挂、锁定要不要写回飞行会话。
 * 任何"某个按钮该不该可用"的判定都不在这里（在 `StarMapControls`）。
 *
 * ## 为什么锁定要回调出去
 *
 * 锁定的**真值**在 `FlightSession`（跃迁时间线与导航球都读它）。星图只镜像显示，
 * 所以按钮按下 → 回调写飞行会话 → 成功才改本地显示。写失败（对齐 / 充能 / 跃迁中）
 * 时星图**不**显示成已锁定，否则玩家会以为锁上了而实际没生效。
 *
 * @param context 取资产用（内部转 applicationContext）
 * @param scope 长生命周期协程作用域（跟场景走；`GlobalScope` 不许用）
 * @param applyExternalLock 把锁定写进飞行会话；`null` = 解除。返回是否被接受
 * @param virtualBodies 是否允许锁定生成出来的下级目标（「开启虚拟天体」，默认开）。
 *   关闭时星图只锁到**群**这一级：成员星系 / 行星系是生成物，真实数据模式里不存在
 *   （`docs/design/virtual-body-mode.md` §1）。**每次点击现取**，切换开关后立刻生效。
 */
class StarMapSandboxHost(
    context: Context,
    private val scope: CoroutineScope,
    private val applyExternalLock: (WarpTarget?) -> Boolean,
    private val virtualBodies: () -> Boolean = { true },
) {

    private val appContext: Context = context.applicationContext

    /** 星图交互状态（面板订阅它驱动重组）。 */
    var controls: StarMapControls by mutableStateOf(StarMapControls())
        private set

    /**
     * 面板上那行状态（装配进度 / 锁定结果 / 座舱拒绝原因）。
     *
     * **结构化**：措辞在渲染时按界面语言取（`ReadoutTexts.starMapMessage`），
     * 日志与调试回执固定用 `ReadoutTexts.Chinese` 那一份。
     */
    var status: StarMapMessage by mutableStateOf(StarMapMessage.LoadingCatalog)
        private set

    /**
     * 触摸面板的文案语言（中文 / English）。
     *
     * **谁写**：组合根（`PortholeEditorHost.registerPanel`）每次重组写入当前界面语言。
     * **谁读**：面板自己的 Compose 组合（`StarMapTabletPanel`）。
     *
     * 为什么不做成 `CompositionLocal`：这块面板由平台单独组合，语言变化时重新登记
     * 面板**不会**让已组合的内容重新执行登记 lambda（2026-11-24 实测，见
     * `StarMapPanelRegistration` 的注释）。写成 state，面板读它，语言一变就重组。
     */
    var panelTexts: ReadoutTexts by mutableStateOf(ReadoutTexts.Chinese)
        private set

    /** 切换面板文案语言（幂等：同值不触发重组）。 */
    fun updatePanelTexts(texts: ReadoutTexts) {
        if (texts.language == panelTexts.language) return
        panelTexts = texts
    }

    /**
     * 星表**确定拿不到**（资产缺失 / 格式变了）。
     *
     * 与"还没读完"是两件事：调用方据此决定"再等等"还是"走降级"。
     * 只是 `catalogReady == false` 时不能当成失败 —— 解析 38 053 行在模拟器上要 4 s 上下，
     * 那几秒里把宇宙结构降级成旧的深空星表，等于建出一张马上要丢弃的目标表。
     */
    var catalogUnavailable: Boolean by mutableStateOf(false)
        private set
    /** 星表是否已就绪（面板据此决定按钮是否可点）。 */
    var catalogReady: Boolean by mutableStateOf(false)
        private set

    /**
     * 星系群表；`catalogReady` 之后非空。
     *
     * 公开给组合根：跃迁目标表要按**星表**重建（`ChartUniverse`），
     * 而那是飞行会话的事，星图不替它决定。
     */
    var catalog: ChartCatalog? = null
        private set

    /** 航段缓存随飞行会话创建。异步载入星表后自动使用当前目录。 */
    fun newFlightLegs(): ChartLegs = ChartLegs { catalog }

    /** 场景内容容器；`attachContent` 之后才有。 */
    private var content: SpatialViewContent? = null

    /** 面板实体（`attachments.entity(key)` 取回）；挂载推迟到星表就绪之后。 */
    private var panelEntity: Entity? = null

    /** 沙盘实体组。星表就绪后才建。 */
    private var rig: StarMapRig? = null

    /**
     * 整块星图是否被玩家**放出**（hud-4「星图」的召唤 / 收起）。
     *
     * 默认 `false`（2026-12-04 用户要求）：星图桌与全息沙盘在舱内会挡住仪表台与舷窗，
     * **不主动召唤就不出现**；玩家在 hud-4 点「星图」才放出（布置模式 → 扳机放置）。
     * 与 [com.spacetraveler.tablet.PortholeEditorHost.hudDeployedItems] 的初始集合必须一致。
     *
     * 收起时隐藏沙盘各层与控制台（背板 / 支臂），并把面板实体搬到 [STAR_MAP_PARKED_ANCHOR_M]
     * —— 面板是平台组合出来的 `AttachmentPanel`，写父实体的 `ModelComponent.isVisible`
     * **不会**让它停止绘制，只有把它连同宿主实体一起挪出视野才真的看不见
     * （与平板「收到视野外」同一个做法）。
     */
    private var playerVisible: Boolean = false

    /**
     * 房间地板在 Stage 里的高度（米），`0` = 假定 Stage 原点就是地面。
     *
     * 由宿主在房间扫描完成后通过 [setFloorHeightM] 告知。真机上地面通常就是 y=0，
     * 模拟器那张假房间实测在 y≈0.39 m —— 不告诉星图，桌子的下半截会埋进地板，
     * 看起来就像"桌面塌到地面舷窗上"（2026-11-13 用户反馈的现象之一）。
     */
    private var floorHeightM: Float = 0f

    /** 沙盘中心（Stage 米）。桌面离**地板** [StarMapSandbox.CENTER_HEIGHT_M]。 */
    private val anchor: Vector3
        get() = anchorOverride ?: defaultStarMapAnchorM(floorHeightM)

    /**
     * 跨会话恢复的锚点（需求 5a：下次启动沿用它）；`null` = 用默认左右布局。
     *
     * 必须在 [ensureRig] 之前写入（它只在建沙盘时读一次 anchor），
     * 之后由 [setAnchorOverride] 负责把已经在的沙盘搬过去。
     */
    private var anchorOverride: Vector3? = null
    internal var placementRotation = FlightQuat.IDENTITY
        private set

    internal fun restorePlacement(anchorM: Vec3, rotation: FlightQuat) {
        placementRotation = rotation
        rig?.orient(placementRotation.toQuat())
        setAnchorOverride(anchorM.toVector3())
    }

    /** 沙盘根在全息球心，放置外框中心在整组高度的一半。 */
    fun placeAt(centerM: Vec3, yawRadians: Float) {
        val lift = StarMapSandbox.CENTER_HEIGHT_M - StarMapSandbox.HALF_HEIGHT_M
        restorePlacement(centerM + Vec3.UP * lift, FlightQuat.fromAxisAngle(Vec3.UP, yawRadians))
    }


    /**
     * 沙盘当前实际所在的锚点（Stage 米），供宿主写回 [com.spacetraveler.platform.CabinLayoutStore]。
     *
     * 与 [anchor] 分开：`anchor` 是"按地板高度算出来的默认值"，
     * 这个值会被调试搬运 / 恢复记录改掉，才是"上次放在哪"的事实。
     */
    private var placedAnchor: Vector3 = defaultStarMapAnchorM(0f)

    /** 星表加载协程；`dispose` 时取消。 */
    private var catalogJob: Job? = null

    /** 当前飞船的世界位置（Mpc）；`null` = 不知道在哪（标记隐藏）。 */
    private var shipWorldMpc: ChartVector? = null
    private var shipLocation: WarpLocation? = null

    /** 上一帧的"是否在途中"，用来只在切换那一帧打日志。 */
    private var lastInTransit: Boolean = false

    /**
     * 正在进行的**程序驱动**联动动画（当前这一段）；`null` = 这一段走完 / 没有动画。
     *
     * 它与玩家操作互斥：任何手动平移 / 缩放都会取消**整条序列**（"玩家把手放上去，程序就松手"）。
     * 推进在 [frame] 里按真实帧间隔走，曲线与时长见 [StarMapLinkage]。
     */
    private var motion: StarMapMotion? = null

    /**
     * 当前联动序列剩下的段（按播放顺序）；空 = 没有在排队的段。
     *
     * 只存"段名"，不存预生成的动画：每段开始时用**当时的视角**现算
     * （取景半径依赖飞行中的飞船位置，见 ADR-0028 D2）。
     */
    private val linkageStages = ArrayDeque<StarMapLinkageStage>()

    /** 当前联动序列的目标参数；`null` = 没有序列。 */
    private var linkageGoal: StarMapLinkageGoal? = null

    /**
     * 瞄准圈是否还停在"瞄准中"（黄）。
     *
     * 序列开始置 true，**自然播到锁定段**才置 false；被玩家打断时**保持** true ——
     * 圈没走到位就说"已锁定"是另一种错位（规格 §7.2 / 验收 #9）。
     */
    private var aimPending: Boolean = false

    /** 玩家是否正握着星图（手柄握持）。握持期间联动不起段，并立刻取消进行中的序列。 */
    private var playerHolding: Boolean = false

    /** 当前链的三对折叠阈值（链变化时算一次；见 [StarMapWaypoints.foldRadiiOf]）。 */
    private var foldRadii: StarMapFoldRadii = StarMapFoldRadii.LEGACY

    /** 上一帧的时刻（`System.nanoTime()`）；0 = 还没跑过帧。 */
    private var lastFrameNanos: Long = 0L

    /** 上一帧的锁定 id，用来判断"锁定换了一个新目标"（只平移、不放大）。 */
    private var lastLockedId: String? = null
    private var followingShip = false

    /**
     * 上一帧实际画出去的航点链。
     *
     * 只为"途中被清空锁定"那一段兜底：`WARP-TARGET: 清空（所在=团内虚空）` 之后，
     * 没有它航线会在最长的那几段中途整条消失（见 [StarMapWaypoints.retainedChain]）。
     */
    private var lastChain: List<com.spacetraveler.starmap.StarMapWaypoint> = emptyList()

    /** [lastChain] 的 id 拼串，用来只在"链真的变了"那一帧打日志（不是每帧）。 */
    private var lastChainKey: String = ""

    /**
     * 上一帧飞船所在层级的**深度**（`WarpLocation` 里非空 id 的个数）。
     *
     * "抵达一个新层级"的判据就是它变大：团内 1 → 星系内 2 → 行星系旁 3。
     * 用深度而不是比较 id，是因为下潜链每一级都换 id，但"换 id"也可能是同层级的
     * 另一个目标（例如从 A 星系跳到 B 星系），那种情况不该触发"放大到这一层"。
     */
    private var lastShipDepth: Int = 0

    /** 本帧的航点布局（调试读数 / 面板可用）。 */
    var waypointLayout: StarMapWaypointLayout = StarMapWaypointLayout.EMPTY
        private set

    /** 面板是否已挂上（挂过一次就不再重复建背板）。 */
    private var panelAttached: Boolean = false

    /** 背板实体（面板是它的子实体）。 */
    private var panelBackplate: Entity? = null

    /** 背板的网格：本类新建、只由本类持有，`dispose()` 里显式 close（GC 管不到，KB C30）。 */
    private var panelBackplateMesh: MeshResource? = null

    /** 背板的材质：同上。 */
    private var panelBackplateMaterial: UnlitMaterial? = null

    /** 桌沿支臂实体（从桌面边沿向外挑出的那块板，面板坐在它上面）。 */
    private var consoleArm: Entity? = null

    /** 支臂的网格：与背板同理，`dispose()` 里显式 close。 */
    private var consoleArmMesh: MeshResource? = null

    /** 支臂的材质：同上。 */
    private var consoleArmMaterial: UnlitMaterial? = null

    /**
     * 接上场景内容容器：开始读星表。
     *
     * 幂等：重复调用只换引用（场景重建时正好需要）。
     *
     * @param content 场景内容容器
     */
    fun attachContent(content: SpatialViewContent) {
        this.content = content
        prefetch()
        catalog?.let { ensureRig(content, it) }
    }

    /**
     * 提前开始读星表（不等场景）。
     *
     * 宿主在构造时就该调：房间扫描要 1–8 s，星表解析是几百毫秒的 CPU 活，
     * 两件事重叠着做，等场景要建跃迁目标表时星表已经就绪 ——
     * 否则只能退到旧的深空星表，两套宇宙结构会并存。
     *
     * 幂等：重复调用不会重读。
     */
    fun prefetch() {
        if (catalogJob != null) return
        catalogJob = scope.launch {
            status = StarMapMessage.LoadingCatalog
            val loaded = ChartCatalogLoader.load(appContext)
            if (loaded == null) {
                catalogUnavailable = true
                status = StarMapMessage.CatalogUnavailable
                Log.w(TAG, "STARMAP: 星表加载失败，星图与星表宇宙一起降级")
                return@launch
            }
            catalog = loaded
            catalogReady = true
            status =
                StarMapMessage.AimRing(
                    radiusText = StarMapScale.formatRadius(controls.view.viewRadiusMpc),
                    lockedName = controls.lockedName.takeIf { controls.isLocked },
                )
            // 场景已经在了就直接建沙盘；还没到就等 `attachContent` / `bindPanel`
            this@StarMapSandboxHost.content?.let { ensureRig(it, loaded) }
            Log.i(TAG, "STARMAP: 星表就绪（${loaded.groups.size} 群）")
        }
    }

    /**
     * 告知房间地板在 Stage 里的高度（米）。房间扫描完成后调用。
     *
     * 幂等：值没变就什么都不做。沙盘与面板**已经建好**时一起挪过去
     * （扫地面和建沙盘谁先谁后不确定：星表要读几秒，但场景重建顺序不保证）。
     *
     * @param stageY 地板面的 Stage y（米）
     */
    fun setFloorHeightM(stageY: Float) {
        if (stageY == floorHeightM) return
        floorHeightM = stageY
        val target = anchor
        placedAnchor = target
        rig?.moveTo(target)
        // 控制台（背板 + 支臂）是独立的顶层实体，必须跟沙盘一起搬到新锚点，
        // 否则"地板抬高"之后面板会留在旧高度（2026-11-13 的旧版就漏过一次）。
        // 用 applyConsoleVisibility 而不是直接写位置：收起态下"搬家"必须是搬到停车场，
        // 否则一次地板高度变化就会把收起的控制台又摆回玩家面前。
        applyConsoleVisibility(target)
        Log.i(TAG, "STARMAP: 地板高度 ${"%.2f".format(stageY)} m → 沙盘中心 y=${"%.2f".format(target.y)} m")
    }

    /**
     * 换一个锚点（跨会话恢复"上次放置位置"，需求 5a）。
     *
     * 沙盘**已经建好**时一起搬过去（含面板背板与支臂，见 [setFloorHeightM] 的同款说明）。
     * 还没建时只记下来，[ensureRig] 会用它。
     *
     * @param positionM 沙盘中心（Stage 米）；`null` = 回默认左右布局
     */
    fun setAnchorOverride(positionM: Vector3?) {
        anchorOverride = positionM
        val target = anchor
        placedAnchor = target
        val current = rig ?: return
        current.moveTo(target)
        // 同 setFloorHeightM：搬家要经 applyConsoleVisibility，收起态才会搬到停车场
        applyConsoleVisibility(target)
        Log.i(TAG, "STARMAP: 沙盘锚点 → (${"%.2f".format(target.x)}, ${"%.2f".format(target.y)}, ${"%.2f".format(target.z)})")
    }

    /** 沙盘当前所在的锚点（Stage 米）：宿主在 dispose 时写回布局记录。 */
    fun placedAnchorStageM(): Vector3 = placedAnchor

    /**
     * **拖动预览**：把沙盘实体挪到指定锚点，**不**写 [anchorOverride]、**不**搬控制台。
     *
     * 用户 2026-12-07 R5.6：星图白桌是 3 s 自锁定抓握的整件搬动物。60 Hz 拖动期间只许
     * 写实体变换 —— 每帧都走 [setAnchorOverride] 会连背板 / 支臂一起搬（面板是平台 2D 视口，
     * 每帧换位置会抖），而真正的落位只发生在松手那一帧。
     *
     * @param positionM 预览锚点（Stage 米）；`null` = 写回"已放置"的位置（取消预览）
     */
    fun previewAnchorStageM(positionM: Vector3?) {
        rig?.moveTo(positionM ?: placedAnchor)
    }

    /**
     * 抓握判据用的**当前桌心**（Stage 米）。
     *
     * 与 [placedAnchorStageM] 是同一个量；单独给一个名字是为了让抓握适配层读起来是
     * "手要够到哪"，而不是"上次放在哪"。
     */
    fun grabCenterStageM(): Vector3 = placedAnchor

    /**
     * 整块星图的显隐（hud-4「星图」召唤 / 收起）。
     *
     * 三部分一起处理，缺一部分就会留下"桌子没了但控制面板浮在半空"这类半截现象：
     * 1. 沙盘各层（[StarMapRig.setVisible]：桌 / 点云 / 壳 / 瞄准圈 / 飞船 / 航点）；
     * 2. 控制台背板与支臂的整棵子树；
     * 3. 面板宿主的**位置**（组合面板不会因父实体隐藏而停止绘制）。
     *
     * 幂等：值没变就什么都不做。
     *
     * @param visible `true` = 放出（默认）/ `false` = 收起
     * @return 是否真的改了状态
     */
    fun setVisible(visible: Boolean): Boolean {
        if (playerVisible == visible) return false
        playerVisible = visible
        rig?.setVisible(visible)
        applyConsoleVisibility()
        Log.i(TAG, "STARMAP: ${if (visible) "放出" else "收起"}整块星图（hud-4）")
        return true
    }

    /** 整块星图当前是否被放出（hud-4 读数的真值来源）。 */
    val visibleForSummon: Boolean get() = playerVisible

    /**
     * 按 [playerVisible] 摆控制台（背板 + 支臂 + 面板）并写显隐。
     *
     * 放出：背板 / 支臂回到 [anchor] 算出的位置，整棵子树可见；
     * 收起：整棵子树隐藏，且宿主实体搬到 [STAR_MAP_PARKED_ANCHOR_M]（面板随之离开视野）。
     *
     * @param anchorM 当前的沙盘锚点（Stage 米）；缺省取 [anchor]
     */
    private fun applyConsoleVisibility(anchorM: Vector3 = anchor) {
        val backplate = panelBackplate
        val arm = consoleArm
        val target = if (playerVisible) anchorM else STAR_MAP_PARKED_ANCHOR_M
        runCatching {
            backplate?.applyTreeVisible(playerVisible)
            arm?.applyTreeVisible(playerVisible)
            // 支臂和面板是独立根，连同局部偏移一起转到桌子的朝向。
            backplate?.components?.get(TransformComponent::class.java)?.apply {
                setPosition(target + placementRotation.rotate(panelPositionM(Vector3.ZERO).toVec3()).toVector3())
                val tilt = quatFromTo(Vector3.FORWARD, StarMapConsoleMount.FACING)
                setQuaternion((placementRotation * FlightQuat(tilt.x, tilt.y, tilt.z, tilt.w)).toQuat())
            }
            arm?.components?.get(TransformComponent::class.java)?.apply {
                setPosition(target + placementRotation.rotate(StarMapConsoleMount.armCenterLocal().toVec3()).toVector3())
                setQuaternion(placementRotation.toQuat())
            }
        }.onFailure { Log.w(TAG, "STARMAP: 控制台显隐写入失败 -> ${it.message}") }
    }

    /**
     * 绑定触摸面板实体（`attachments.entity` 取回的那一个）。
     *
     * 面板必须挂在**能渲染的实体**下才画得出来，所以这里同时建一块背板。
     * 星表还没就绪时先记下来，就绪后自动补挂。
     *
     * @param entity 面板实体；`null` 表示 key 没对上
     */
    fun bindPanel(entity: Entity?) {
        if (entity == null) {
            Log.w(TAG, "STARMAP: 星图面板实体为空（key 或时序不对）")
            return
        }
        panelEntity = entity
        panelAttached = false
        val sceneContent = content ?: return
        catalog?.let { ensureRig(sceneContent, it) }
    }

    /**
     * 每帧推进：推进联动序列、刷新航点层、刷新标记。
     *
     * ## 联动的两个触发点（规格 §7.1 的 T4 / T3）
     *
     * | 触发 | 动作 |
     * | --- | --- |
     * | 锁定换了一个目标（自动驾驶 / 搜索 / 无目标跃迁自动锁） | **完整序列**：缩小（看情况）→ 平移 → 取景 → 锁定 |
     * | 飞船抵达新层级（团 / 星系 / 行星系） | **只取景**：把刚抵达的结构放大到刚好占满星图 |
     *
     * 两者都走 [StarMapMotion]（几秒的缓动），不是瞬间改视角。
     * 序列的段由 [StarMapLinkagePlanner] 决定，动画由每帧的 `advance` 推进（不用 `delay()`）。
     *
     * @param eyePositionM 玩家眼睛位置（Stage 米）
     * @param feed 飞行侧这一帧的只读快照（位置 / 途中 / 层级 / 锁定 / 是否在路上）。
     *   星图不持有飞行会话：快照是唯一入口（ADR-0028 D1）
     */
    fun frame(
        eyePositionM: Vector3,
        feed: StarMapFlightFeed,
    ) {
        val moved = shipLocation != feed.shipLocation
        shipWorldMpc = feed.shipWorldMpc
        shipLocation = feed.shipLocation
        val chart = catalog ?: return
        val sceneContent = content ?: return
        ensureRig(sceneContent, chart)
        val rig = rig ?: return
        val deltaSeconds = frameDeltaSeconds()
        // 星图的锁定真值在飞行会话：每帧镜像一次，外部锁定/解锁星图都能跟上
        val mirrored = controls.mirrorLock(feed.lockedTarget)
        if (mirrored !== controls) {
            controls = mirrored
            status = if (mirrored.isLocked) StarMapMessage.Locked(mirrored.lockedName.orEmpty()) else StarMapMessage.MirrorUnlocked
        }
        advanceLinkage(deltaSeconds)
        // 航点链：锁定目标的下潜链（团 → 星系 → 行星系）。
        // 途中被 WARP 清空锁定（团内虚空）时沿用上一条链，避免最长的那几段航线中途消失。
        val freshChain = if (feed.remainingIds.isEmpty()) StarMapWaypoints.chainOf(feed.lockedTarget, chart)
            else feed.remainingIds.flatMap { StarMapWaypoints.pathOf(it, chart) }.distinctBy { it.id }
        val chain = StarMapWaypoints.retainedChain(
            previous = lastChain,
            fresh = freshChain,
            lockedNow = controls.isLocked,
            inTransit = feed.routeInProgress,
        )
        val chainKey = chain.joinToString(",") { it.id }
        if (chainKey != lastChainKey) {
            lastChainKey = chainKey
            // 折叠阈值只在链变化时算一次：星系取景半径要遍历 4 200 个光点（约 1 ms）
            foldRadii = if (chain.isEmpty()) {
                StarMapFoldRadii.LEGACY
            } else {
                StarMapWaypoints.foldRadiiOf(chart, chain)
            }
            when {
                freshChain.isNotEmpty() ->
                    Log.i(TAG, "STARMAP: 航点链 ${freshChain.size} 站（${freshChain.joinToString(" → ") { it.tier.name }}）")
                chain.isNotEmpty() ->
                    Log.i(TAG, "STARMAP: 锁定已清空（途中）航点层沿用上一条链 ${chain.size} 站")
                else ->
                    Log.i(TAG, "STARMAP: 航点层清空（无锁定且不在途中）")
            }
        }
        lastChain = chain
        val shipIds = shipIdsOf(feed.shipLocation)
        val nextIndex = StarMapWaypoints.nextIndex(chain, shipIds)
        driveLinkage(chart, chain, nextIndex, feed)
        if (followingShip) {
            if (moved) locateShip()
            val point = feed.shipWorldMpc
            if (point != null && controls.view.focusMpc != point) controls = controls.copy(view = controls.view.centeredOn(point))
        }
        // 飞船标志先算：起点段的显隐与配色**与标记同源**（同一个 visible / style）
        val marker = shipMarkerOf(
            shipWorldMpc = feed.shipWorldMpc,
            view = controls.view,
            inTransit = feed.inTransit,
            ageSeconds = 0f,
        )
        val layout = StarMapWaypoints.layout(
            chain = chain,
            view = controls.view,
            nextIndex = nextIndex,
            fold = foldRadii,
            shipOriginM = if (marker.visible) marker.positionM else null,
            shipTone = if (marker.style == ShipMarkerStyle.TRANSIT_SOLID) {
                StarMapShipLinkTone.TRANSIT
            } else {
                StarMapShipLinkTone.DOCKED
            },
        )
        waypointLayout = layout
        rig.setWaypointLayout(layout)
        // 瞄准 / 取景还没走完时保持黄圈：需求是"先平移让光圈瞄准，然后变绿锁定"。
        // 被玩家打断时 `aimPending` 也保持 true（圈没到位就不说自己锁定）。
        rig.setRingLocked(controls.isLocked && !aimPending)
        // 层级形态：锁定三层结构时跟着目标走，否则表示"正在看哪一层"（判定见 StarMapTierMarks）
        rig.setTierMarker(StarMapTierMarks.shapeOf(feed.lockedTarget?.kind, controls.view.level))
        // 旧沙盘按相对锚点的眼位画面向玩家的光圈。先撤销整组偏航。
        val eye = if (placementRotation == FlightQuat.IDENTITY) eyePositionM else {
            placedAnchor + placementRotation.conjugate().rotate((eyePositionM - placedAnchor).toVec3()).toVector3()
        }
        rig.update(controls.view, marker, eye)
        if (feed.inTransit != lastInTransit) {
            lastInTransit = feed.inTransit
            Log.i(
                TAG,
                "STARMAP: 飞船标记 -> ${if (feed.inTransit) "红色半透明（途中）" else "绿色线框（停靠）"} " +
                    "位置=${marker.style} 可见=${marker.style != ShipMarkerStyle.HIDDEN}",
            )
        }
    }

    /** 帧间隔（秒），夹到 [StarMapLinkage.MAX_STEP_SECONDS] 以内。 */
    private fun frameDeltaSeconds(): Double {
        val now = System.nanoTime()
        val previous = lastFrameNanos
        lastFrameNanos = now
        if (previous == 0L) return 0.0
        return ((now - previous) / 1_000_000_000.0)
            .coerceIn(0.0, StarMapLinkage.MAX_STEP_SECONDS)
    }

    /**
     * 推进联动序列一帧。
     *
     * 一次只推进**当前这一段**；走完那一帧用 [StarMapMotion.endView] 精确落地，
     * 然后立刻取下一段（同一帧内，不留"暂停一格"）。序列由每帧调用推进，
     * **不用 `delay()`**：飞行侧只发事件与提供只读快照。
     */
    private fun advanceLinkage(deltaSeconds: Double) {
        val current = motion
        if (current != null) {
            val next = current.advance(deltaSeconds)
            if (next != null) {
                motion = next
                controls = controls.copy(view = next.viewAt(controls.view))
                return
            }
            controls = controls.copy(view = current.endView(controls.view))
            motion = null
            Log.i(TAG, "STARMAP: 联动完成一段（${current.describe()}）")
        }
        startNextStage()
    }

    /**
     * 从队列里取下一段并起动画；该段的条件已满足则跳过它继续取。
     *
     * 全部取完（或取到"锁定"段）即认为序列结束：圈变绿、清空目标参数。
     */
    private fun startNextStage() {
        val goal = linkageGoal ?: return
        while (motion == null) {
            val stage = linkageStages.removeFirstOrNull() ?: run {
                finishLinkage(goal)
                return
            }
            if (stage == StarMapLinkageStage.LOCK) {
                linkageStages.clear()
                finishLinkage(goal)
                return
            }
            val next = StarMapLinkagePlanner.motionFor(stage, controls.view, goal)
            if (next == null) {
                Log.i(TAG, "STARMAP: 联动跳过 ${stage.label}（条件已满足）")
                continue
            }
            motion = next
            Log.i(TAG, "STARMAP: 联动开始 ${next.describe()}")
            return
        }
    }

    /** 序列自然走完：瞄准圈可以变绿了。 */
    private fun finishLinkage(goal: StarMapLinkageGoal) {
        linkageGoal = null
        aimPending = false
        Log.i(
            TAG,
            "STARMAP: 联动完成（锁定）· 下一航点=${goal.waypoint.tier.name} " +
                "视半径=${StarMapScale.formatRadius(controls.view.viewRadiusMpc)}",
        )
    }

    /**
     * 判定本帧该不该起一条新的联动序列。
     *
     * ## 触发只有两类（规格 §7.1 的 T3 / T4）
     *
     * | 事件 | 序列 |
     * | --- | --- |
     * | 锁定换了一个目标（T4） | 完整序列：缩小（可选）→ 平移 → 取景 → 锁定 |
     * | 飞船抵达新层级（T3） | 只取景：把刚抵达的结构放大到刚好占满画面 |
     *
     * T1/T2（航线推进）要等航线模型带星图 id（G3/G8），本阶段**不冒充已实现**。
     *
     * ## 玩家握持期间吞掉触发
     *
     * 边沿状态（`lastLockedId` / `lastShipDepth`）**照常推进**，只是不起段。
     * 否则松手后会把"握持期间的抵达"补播一次，违反"松手不续播"（规格 §7.2）。
     *
     * @param chart 星系群表
     * @param chain 落点链
     * @param nextIndex 下一个航点下标（-1 = 链为空）
     * @param feed 本帧快照
     */
    private fun driveLinkage(
        chart: ChartCatalog,
        chain: List<StarMapWaypoint>,
        nextIndex: Int,
        feed: StarMapFlightFeed,
    ) {
        val depth = shipIdsOf(feed.shipLocation).size
        // 解锁（`lockedId` 变 null）不算"换了目标"：途中被 WARP 清空时不该再平移一次
        val lockChanged = controls.lockedId != null && controls.lockedId != lastLockedId
        lastLockedId = controls.lockedId
        val arrived = depth > lastShipDepth
        lastShipDepth = depth
        if (followingShip) {
            if (!lockChanged) return
            followingShip = false
        }
        if (!lockChanged && !arrived) return
        if (playerHolding) {
            Log.i(
                TAG,
                "STARMAP: 联动跳过（玩家握持中：${if (arrived) "抵达层级" else "锁定变化"}）",
            )
            return
        }
        if (chain.isEmpty() || nextIndex < 0) return
        val waypoint = chain[nextIndex]
        // 抵达比锁定新（规格 §4.2）：同一帧两者都成立时按抵达处理
        if (arrived) {
            startArrivalFraming(chart, waypoint, feed)
        } else {
            startWaypointSequence(chart, waypoint, feed)
        }
    }

    /**
     * T4：锁定新目标 → 完整序列（缩小 / 平移 / 取景 / 锁定）。
     *
     * 段列表在这里定下来（纯函数），每段的具体动画在 [startNextStage] 里现算。
     */
    private fun startWaypointSequence(
        chart: ChartCatalog,
        waypoint: StarMapWaypoint,
        feed: StarMapFlightFeed,
    ) {
        val shipStructure = StarMapLinkagePlanner.structureOfLocation(feed.shipLocation)
        val parent = StarMapLinkagePlanner.commonParentOf(shipStructure, waypoint)
        val goal = StarMapLinkageGoal(
            waypoint = waypoint,
            zoomOutRadiusMpc = StarMapLinkagePlanner.zoomOutRadiusMpc(
                catalog = chart,
                ship = shipStructure,
                waypoint = waypoint,
                focusMpc = controls.view.focusMpc,
            ),
            frameRadiusMpc = StarMapLinkagePlanner.frameRadiusMpc(
                catalog = chart,
                waypoint = waypoint,
                shipWorldMpc = feed.shipWorldMpc,
                parent = parent,
            ),
            label = "下一航点",
        )
        beginSequence(goal, "锁定变化")
    }

    /**
     * T3：抵达新层级 → 只取景（含焦点校正）。
     *
     * 不使用 [StarMapLinkagePlanner.stagesOf]：那会带出"平移"段，
     * 而抵达时焦点本来就该落在刚抵达的结构上（第一版行为，模拟器已验过）。
     */
    private fun startArrivalFraming(
        chart: ChartCatalog,
        waypoint: StarMapWaypoint,
        feed: StarMapFlightFeed,
    ) {
        val location = feed.shipLocation ?: return
        val structure = arrivedStructureOf(location) ?: return
        val radius = StarMapFraming.framingRadiusMpc(chart, structure, waypoint.worldMpc) ?: return
        val goal = StarMapLinkageGoal(
            waypoint = waypoint,
            zoomOutRadiusMpc = null,
            frameRadiusMpc = radius,
            label = "抵达 ${StarMapFraming.describe(structure)}",
        )
        val stages = listOf(StarMapLinkageStage.FRAME, StarMapLinkageStage.LOCK)
        beginSequence(goal, "抵达层级", stages)
    }

    /**
     * 起一条序列（覆盖进行中的那条：新事件从**当前视角**起算，不是从旧序列起点）。
     *
     * @param goal 目标参数
     * @param reason 日志用触发原因
     * @param stages 段列表；`null` = 由 [StarMapLinkagePlanner.stagesOf] 按前置判断算
     */
    private fun beginSequence(
        goal: StarMapLinkageGoal,
        reason: String,
        stages: List<StarMapLinkageStage>? = null,
    ) {
        val planned = stages ?: StarMapLinkagePlanner.stagesOf(controls.view, goal)
        linkageStages.clear()
        linkageStages.addAll(planned)
        linkageGoal = goal
        motion = null
        aimPending = true
        Log.i(
            TAG,
            "STARMAP: 联动开始 ${planned.joinToString(" → ") { it.label }}（$reason）· " +
                "视半径 ${StarMapScale.formatRadius(controls.view.viewRadiusMpc)} → " +
                "缩小 ${goal.zoomOutRadiusMpc?.let { StarMapScale.formatRadius(it) } ?: "不需要"} / " +
                "取景 ${goal.frameRadiusMpc?.let { StarMapScale.formatRadius(it) } ?: "不取景"}",
        )
        startNextStage()
    }

    /**
     * 手动操作接管：取消**整条**序列（玩家抓住星图，程序就松手）。
     *
     * 段的起点是上一段的终点，暂停再续会让起点过期；"续播"也已被否掉
     * （规格 §7.2），所以这里只清状态，不补播。
     *
     * **不**清 [aimPending]：圈还没走到位，保持黄（验收 #9）。
     */
    private fun cancelMotion(reason: String) {
        followingShip = false
        val current = motion
        val hadSequence = current != null || linkageStages.isNotEmpty() || linkageGoal != null
        if (!hadSequence) return
        motion = null
        linkageStages.clear()
        linkageGoal = null
        if (current != null) {
            Log.i(TAG, "STARMAP: 联动被 $reason 中断（${current.describe()}）")
        } else {
            Log.i(TAG, "STARMAP: 联动被 $reason 取消（还没起段）")
        }
    }

    /**
     * 玩家是否正握着星图（手柄握持）——握持期间联动不起段。
     *
     * 与 [applyGesture] 分开：握持**不动**时没有任何手势增量，但玩家仍然是"正在操作"，
     * 必须能取消序列、并吞掉握持期间发生的触发事件（规格 R10 / §7.2）。
     *
     * @param holding true = 至少一只手按着握持键
     */
    fun setPlayerHolding(holding: Boolean) {
        if (holding == playerHolding) return
        playerHolding = holding
        if (holding) cancelMotion("玩家握持")
    }

    /**
     * 飞船所在的三个层级 id（只保留非空的）。
     *
     * 用来回答"这一站是不是已经在里面了"（[StarMapWaypoints.nextIndex]）。
     */
    private fun shipIdsOf(location: WarpLocation?): Set<String> {
        if (location == null) return emptySet()
        val ids = HashSet<String>(3)
        location.clusterId?.let { ids += it }
        location.galaxyId?.let { ids += it }
        location.systemId?.let { ids += it }
        return ids
    }

    /**
     * 飞船刚抵达的那个**可放大结构**：按 行星系 → 星系 → 星系团 取第一个能解析的。
     *
     * 只用星图 id（`chart:group/…`）：开局 `"Sol"` / `galaxy:Milky Way` 这类
     * 不在星表里的层级没有"结构边界"可算，返回 `null` 时保持当前视半径（不乱放大）。
     */
    private fun arrivedStructureOf(location: WarpLocation): StarMapStructureRef? =
        sequenceOf(location.systemId, location.galaxyId, location.clusterId)
            .firstNotNullOfOrNull { StarMapTargets.structureOf(it) }

    /** 当前联动动画的一行读数（`starmap status` / 日志用）；没有时是 `无`。 */
    fun motionStatus(): String = motion?.describe() ?: "无"

    /**
     * 当前联动序列的一段读数：`缩小` / `平移` / `取景` / `待开始` / `待锁定` / `锁定` / `无`。
     *
     * 验收用（规格 §11.2 第 4 步）：序列中途能看到段名，走完报"锁定"。
     */
    private fun sequenceStatus(): String = when {
        motion != null -> motion!!.stage.label
        linkageGoal != null -> "待开始"
        aimPending -> "待锁定"
        controls.isLocked -> "锁定"
        else -> "无"
    }

    // -------------------------------------------------------------- 面板动作

    /** 「锁定」按钮此刻能不能点（圈里咬住了东西且未锁定）。 */
    fun canLock(): Boolean {
        val chart = catalog ?: return false
        return controls.canLock(chart)
    }

    /** 「定位飞船」按钮能否点（未锁定且知道飞船位置）。 */
    fun canLocateShip(): Boolean = shipWorldMpc != null

    /** 「复位」按钮能否点（未锁定）。 */
    fun canReset(): Boolean = controls.canReset

    /**
     * 目标 / 层级 id → 星图世界位置（Mpc）。
     *
     * "定位飞船"与沙盘上的飞船标记都靠它把飞行会话的层级链翻译成星图坐标。
     * 认不出的 id 返回 `null`（标记隐藏，绝不画在一个编出来的点上）。
     *
     * @param targetId 目标 id（`chart:group/<PGC>[/g0[/s<n>]]`、`galaxy:Milky Way` 等）
     */
    fun chartPositionOf(targetId: String?): ChartVector? {
        val chart = catalog ?: return null
        return StarMapTargets.positionOf(targetId, chart)
    }

    /**
     * 飞船在星图上的位置（Mpc）：行星系 → 星系 → 星系团依次试，取第一个能解析的。
     *
     * 降级的理由见 [StarMapTargets.positionOfLocation]：开局 `systemId = "Sol"` 不在星图里，
     * 只看最深一级会让标记永远不画。三级都解析不到时返回 `null`（标记隐藏）。
     *
     * @param location 飞行会话的所在层级（只读）
     */
    fun shipChartPositionOf(location: WarpLocation): ChartVector? {
        val chart = catalog ?: return null
        return StarMapTargets.positionOfLocation(location, chart)
    }

    /** 「放大」一格（视半径变小）。 */
    fun zoomIn() = applyZoom(-1)

    /** 「缩小」一格（视半径变大）。 */
    fun zoomOut() = applyZoom(1)

    /**
     * 平移瞄准圈。
     *
     * @param rightM 右方向位移（沙盘米）
     * @param upM 上方向位移（沙盘米）
     * @param forwardM 视线方向位移（沙盘米）
     */
    fun panBy(rightM: Double, upM: Double, forwardM: Double) {
        cancelMotion("手动拖拽")
        val before = controls
        val next = before.pan(rightM, upM, forwardM)
        // 锁定时的空操作会带回一句提示（view 不变）；不要把它读成"焦点已经变了"。
        if (next.view == before.view) {
            next.notice?.let { status = it }
            return
        }
        controls = next
        status = StarMapMessage.Focus(
            xText = StarMapView.formatMegaparsecs(next.view.focusMpc.x),
            yText = StarMapView.formatMegaparsecs(next.view.focusMpc.y),
            zText = StarMapView.formatMegaparsecs(next.view.focusMpc.z),
        )
    }

    /**
     * 转动星图。
     *
     * @param deltaYawRadians 方位增量（弧度）
     * @param deltaPitchRadians 俯仰增量（弧度）
     */
    fun orbitBy(deltaYawRadians: Double, deltaPitchRadians: Double) {
        val next = controls.orbit(deltaYawRadians, deltaPitchRadians)
        if (next === controls) return
        cancelMotion("手动旋转")
        controls = next
    }

    /**
     * 锁定 / 解锁。
     *
     * 先算出要锁的目标，再问飞行会话收不收；**收下才改显示**（见类注释）。
     */
    fun toggleLock() {
        val chart = catalog ?: return
        val before = controls
        if (before.isLocked) {
            if (!applyExternalLock(null)) {
                status = StarMapMessage.CabinRefusedUnlock
                return
            }
            controls = before.unlock()
            controls.notice?.let { status = it }
            Log.i(TAG, "STARMAP: 已解锁（来自星图）")
            return
        }
        val reading = before.reading(chart)
        // 关闭虚拟天体时只锁到群：成员星系 / 行星系是生成物，真实数据模式下不存在
        val target = StarMapTargets.targetOf(chart, reading, virtualBodies = virtualBodies())
        if (target == null) {
            controls = before.copy(notice = StarMapMessage.NothingToLock)
            controls.notice?.let { status = it }
            return
        }
        if (!applyExternalLock(target)) {
            status = StarMapMessage.CabinRefusedLock(target.name)
            return
        }
        controls = before.copy(
            lockedId = target.id,
            lockedName = target.name,
            notice = StarMapMessage.Locked(target.name),
        )
        controls.notice?.let { status = it }
        Log.i(TAG, "STARMAP: 已锁定 ${target.name} id=${target.id}（来自星图）")
    }

    /** 取景由飞船当前层级决定，不改飞行锁定。 */
    fun locateShip(location: WarpLocation? = shipLocation): Boolean {
        val chart = catalog ?: return false
        val point = location?.let(::shipChartPositionOf) ?: shipWorldMpc ?: return false
        cancelMotion("定位飞船")
        followingShip = true
        val radius = StarMapLinkagePlanner.structureOfLocation(location)?.let {
            StarMapFraming.framingRadiusMpc(chart, it, point)
        } ?: when {
            location?.systemId != null -> StarMapScale.SYSTEM_VIEW_MPC
            location?.galaxyId != null -> StarMapScale.GALAXY_VIEW_MPC
            else -> StarMapFraming.ABELL_RADIUS_MPC
        }
        status = StarMapMessage.ShipLocated
        controls = controls.copy(view = controls.view.centeredOn(point).copy(viewRadiusMpc = radius), notice = status)
        return true
    }

    /** 「一键复位」：回到开局的可观测宇宙。 */
    fun resetMap() {
        cancelMotion("复位")
        val next = controls.reset()
        if (next === controls) {
            controls.notice?.let { status = it }
            return
        }
        controls = next
        next.notice?.let { status = it }
    }

    /**
     * 释放本类持有的一切原生资源（网格 / 材质 / 贴图 / 协程）。
     *
     * ## 顺序
     *
     * 背板与支臂都是本类新建的实体，各自的 `MeshResource` / `UnlitMaterial` 也只由本类持有：
     * **先把实体摘掉 / 销毁，再 close 资源**（BUG-0091 —— 反过来就是"关掉还在被场景图引用的资源"）。
     * 这些资源不在应用堆上，GC 不会回收，所以漏一处就是每进出一次 Stage 漏一份（KB C30）。
     */
    fun dispose() {
        catalogJob?.cancel()
        catalogJob = null
        rig?.dispose()
        rig = null
        // 背板带着面板子实体，`destroy()` 会连子树一起销毁；外面再套 `runCatching`
        // （面板实体由平板壳体那边管，可能已经先被销毁，重复销毁不应抛）
        panelBackplate?.let { backplate ->
            runCatching { content?.removeRoomEntity(backplate) }
            runCatching { backplate.destroy() }
                .onFailure { Log.w(TAG, "STARMAP: 面板背板销毁失败 -> ${it.message}") }
        }
        panelBackplate = null
        consoleArm?.let { arm ->
            runCatching { content?.removeRoomEntity(arm) }
            runCatching { arm.destroy() }
                .onFailure { Log.w(TAG, "STARMAP: 桌沿支臂销毁失败 -> ${it.message}") }
        }
        consoleArm = null
        runCatching { panelBackplateMesh?.close() }
        panelBackplateMesh = null
        runCatching { panelBackplateMaterial?.close() }
        panelBackplateMaterial = null
        runCatching { consoleArmMesh?.close() }
        consoleArmMesh = null
        runCatching { consoleArmMaterial?.close() }
        consoleArmMaterial = null
        panelEntity = null
        panelAttached = false
        catalogReady = false
    }

    // ---------------------------------------------------------------- 调试入口

    /**
     * `starmap status`：沙盘的几何读数。
     *
     * @param eyePositionM 玩家眼睛位置（Stage 米）
     * @return 一行读数；沙盘还没建时说明卡在哪一步
     */
    fun debugStatusLine(eyePositionM: Vector3): String {
        val current = rig
            ?: return "STARMAP 沙盘 · 还没建（星表=${if (catalogReady) "就绪" else "载入中"} " +
                "内容=${if (content != null) "已接" else "未接"}）"
        val line = current.debugStatusLine(controls.view, eyePositionM)
        val next = waypointLayout.nextWaypointId
        val ring = when {
            aimPending -> "黄（瞄准中）"
            controls.isLocked -> "绿（已锁定）"
            else -> "黄"
        }
        return "$line · 序列=${sequenceStatus()} 联动=${motionStatus()} 圈=$ring " +
            "起点段=${waypointLayout.shipLink?.tone?.name ?: "无"} 下一航点=${next ?: "无"}"
    }

    /**
     * `starmap layer <层名> on|off`：单独显隐一层（截图 A/B 用）。
     *
     * @param layer `table` / `ring` / `tier` / `dots` / `shell` / `ship` / `waypoints`
     * @param visible true = 显示
     * @return 一行结果
     */
    fun debugSetLayerVisible(layer: String, visible: Boolean): String {
        val current = rig ?: return "沙盘还没建，不能显隐 $layer"
        val hit = current.debugSetLayerVisible(layer, visible)
        return when {
            hit -> "沙盘层 $layer → ${if (visible) "显示" else "隐藏"}"
            // 层名认识、但实体还没建（开局空云或建件失败）：报成"没有这一层"会把排查引到解析器上
            current.debugKnowsLayer(layer) ->
                "沙盘层 $layer 还没建出来（这一层存在，只是当前没有实体；" +
                    if (layer == "dots") {
                        "放大到有光点的取景会自动补建）"
                    } else {
                        "等建件队列排到它）"
                    }
            else -> "没有这一层「$layer」（支持 table / ring / tier / dots / shell / ship / waypoints）"
        }
    }

    /**
     * `starmap place <x> <y> <z>`：把整个沙盘搬到 Stage 某点（摆位试验用）。
     *
     * @param stageM 新的沙盘中心（Stage 米）
     * @return 一行结果
     */
    fun debugMoveTo(stageM: Vector3): String {
        val current = rig ?: return "沙盘还没建，不能搬"
        current.moveTo(stageM)
        placedAnchor = stageM
        status = StarMapMessage.MovedTo(stageM.x.toDouble(), stageM.y.toDouble(), stageM.z.toDouble())
        val text = statusText()
        Log.i(TAG, "STARMAP: $text")
        return text
    }

    /**
     * `starmap view <Mpc>`：直接设定视半径，用来跳到星系层取证。
     *
     * 不受锁定限制。星表还没就绪时不改视角。
     *
     * @param viewRadiusMpc 视半径（Mpc）
     * @return 一行结果，带夹取后的视半径和层级
     */
    fun debugSetViewRadius(viewRadiusMpc: Double): String {
        val chart = catalog ?: return "星表还没就绪，不能设定视半径"
        val next = controls.debugViewRadius(viewRadiusMpc, chart)
        controls = next
        next.notice?.let { status = it }
        val text = "${statusText()} 层级=${next.view.level}"
        Log.i(TAG, "STARMAP: $text")
        return text
    }

    /**
     * 转动星图（`starmap orbit <偏航°> <俯仰°>`）：面板旋转轮的调试入口。
     *
     * adb 复现不了手指拖，而"拖转后圆面是否还正对眼睛""壳是否跟着转"只有转起来才能验。
     * 走与面板同一个 [StarMapControls.orbit]，增量叠加，不动焦点与视半径。
     *
     * @param deltaYawDegrees 方位增量（度），向右拖为正
     * @param deltaPitchDegrees 俯仰增量（度），向上拖为正
     * @return 一行结果，带转完之后的朝向读数（度）
     */
    fun debugOrbitBy(deltaYawDegrees: Double, deltaPitchDegrees: Double): String {
        val yaw = Math.toRadians(deltaYawDegrees)
        val pitch = Math.toRadians(deltaPitchDegrees)
        orbitBy(yaw, pitch)
        val view = controls.view
        status = StarMapMessage.Orbit(
            yawDegrees = Math.toDegrees(view.yawRadians),
            pitchDegrees = Math.toDegrees(view.pitchRadians),
        )
        val text = statusText()
        Log.i(TAG, "STARMAP: $text")
        return text
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 当前状态的**中文**那一份：日志与调试回执固定中文，不随界面语言漂移
     * （与 `WarpTransit.statusText()` 同一条纪律：切了英文还能 grep 到同一条串）。
     */
    private fun statusText(): String = ReadoutTexts.Chinese.starMapMessage(status)

    private fun applyZoom(steps: Int) {
        val chart = catalog ?: return
        cancelMotion("手动缩放")
        val next = controls.zoom(steps, chart)
        if (next === controls) return
        controls = next
        next.notice?.let { status = it }
    }

    /**
     * 应用一帧**手柄手势**（拖拽 / 扭转 / 捏合）。
     *
     * 与 [panBy] / [orbitBy] / 缩放走同一批 `StarMapControls` 方法：手势只是另一个
     * "生产者"，领域层不认识手柄（`modular-decoupling.mdc` §四）。
     *
     * 判定在纯函数 [com.spacetraveler.starmap.StarMapGesture] 里，组合根只负责"谁来调"。
     *
     * @param delta 手势增量；`null` / 无动作时什么都不做
     */
    fun applyGesture(delta: com.spacetraveler.starmap.StarMapGestureDelta?) {
        if (delta == null || !delta.isActive) return
        val chart = catalog ?: return
        cancelMotion("手柄手势")
        var next = controls
        if (delta.zoomFactor != 1.0) {
            next = next.pinchZoom(delta.zoomFactor, chart)
        }
        if (delta.yawRadians != 0.0 || delta.pitchRadians != 0.0) {
            next = next.orbit(delta.yawRadians, delta.pitchRadians)
        }
        if (delta.rightM != 0.0 || delta.upM != 0.0 || delta.forwardM != 0.0) {
            next = next.pan(delta.rightM, delta.upM, delta.forwardM)
        }
        controls = next
    }

    /** 建沙盘（幂等；只在星表与内容容器都就绪时生效）。 */
    private fun ensureRig(sceneContent: SpatialViewContent, chart: ChartCatalog) {
        if (rig == null) {
            val created = createStarMapRig(
                StarMapRigParams(
                    context = appContext,
                    content = sceneContent,
                    catalog = chart,
                    anchor = anchor,
                    scope = scope,
                ),
            )
            created.orient(placementRotation.toQuat())
            rig = created
            placedAnchor = anchor
            // 沙盘可能是在玩家已经收起星图之后才建起来的（星表要读几秒）：
            // 新建的沙盘必须按当前开关状态出生，否则「收起」会被后到的沙盘打回「放出」
            created.setVisible(playerVisible)
            Log.i(TAG, "STARMAP: 沙盘构造开始（网格逐帧建，见 StarMapRig）")
        }
        attachPanelIfReady()
    }

    /**
     * 把面板挂到背板下。
     *
     * 面板必须在**能渲染的实体**下才有画面（`TabletAttachmentProbe` 的实测结论），
     * 而且要在面板自身的 `+Z` 面之外 1 mm，否则会被背板挡住。
     */
    private fun attachPanelIfReady() {
        if (panelAttached) return
        val entity = panelEntity ?: return
        val sceneContent = content ?: return
        val backplate = createPanelBackplate() ?: return
        runCatching {
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 0f, StarMapConsoleMount.PANEL_STANDOFF_M))
            }
            backplate.addChild(entity)
            sceneContent.addRoomEntity(backplate)
            panelBackplate = backplate
            panelAttached = true
            attachConsoleArm(sceneContent)
            // 玩家已经把星图收起了：后到的背板 / 支臂必须立刻按收起态摆，
            // 否则「收起后又出现一块板」—— 与平板"背板还没挂上，挂上后补放"同一条时序问题
            applyConsoleVisibility()
            Log.i(TAG, "STARMAP: 控制面板已挂上（桌沿凸台，法线朝玩家上仰 15°）")
        }
            .onFailure { Log.w(TAG, "STARMAP: 控制面板挂载失败 -> ${it.message}") }
    }

    /**
     * 建"从桌沿挑出去"的那块支臂。
     *
     * 它是**独立实体**而不是背板的子节点：背板整体上仰 15°，若支臂挂在其下，
     * 就得再乘一个反向四元数才能水平，而 SDK 的 `Quat` 没有现成的共轭入口。
     * 独立实体 + 同一份刚体偏移（[movePanelRigid]）更简单，也不会多出一种姿态来源。
     *
     * @param sceneContent 场景内容容器
     */
    private fun attachConsoleArm(sceneContent: SpatialViewContent) {
        if (consoleArm != null) return
        runCatching {
            val mesh = MeshResource.createBox(
                StarMapConsoleMount.armHalfExtents(),
                PANEL_CORNER_RADIUS_M,
            )
            val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(CONSOLE_ARM_COLOR)
                // 平台默认开映射会把设色压暗；星图桌其余材质都关了（KB C56）
                setApplyToneMapping(false)
            }
            val arm = ModelEntity(mesh = mesh, material = material)
            arm.setName("StarMapConsoleArm")
            arm.components[TransformComponent::class.java]?.setPosition(consoleArmPositionM(anchor))
            sceneContent.addRoomEntity(arm)
            consoleArm = arm
            // 记下资源本体：实体只是引用，`dispose()` 必须拿得到才能 close
            consoleArmMesh = mesh
            consoleArmMaterial = material
            // 与背板同一条时序：收起态下后到的支臂必须立刻隐藏并搬走
            applyConsoleVisibility()
            Log.i(TAG, "STARMAP: 桌沿支臂已建（外侧半径 %.3f m）".format(
                StarMapConsoleMount.ARM_OUTER_RADIUS_M,
            ))
        }
            .onFailure { Log.w(TAG, "STARMAP: 桌沿支臂建不出来 -> ${it.message}") }
    }

    private fun createPanelBackplate(): ModelEntity? =
        runCatching {
                val mesh = MeshResource.createBox(
                    Vector3(
                        StarMapConsoleMount.PANEL_WIDTH_M * 0.5f,
                        StarMapConsoleMount.PANEL_HEIGHT_M * 0.5f,
                        StarMapConsoleMount.PANEL_THICKNESS_M * 0.5f,
                    ),
                    StarMapConsoleMount.PANEL_CORNER_RADIUS_M,
                )
                val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(PANEL_COLOR)
                    // 同上：与星图桌其余材质保持同一套颜色口径（KB C56）
                    setApplyToneMapping(false)
                }
                ModelEntity(mesh = mesh, material = material).apply {
                    setName("StarMapPanelBackplate")
                    // 记下资源本体：实体只是引用，`dispose()` 必须拿得到才能 close
                    panelBackplateMesh = mesh
                    panelBackplateMaterial = material
                    components[TransformComponent::class.java]?.apply {
                        setPosition(panelPositionM(anchor))
                        setQuaternion(quatFromTo(Vector3.FORWARD, StarMapConsoleMount.FACING))
                    }
                    runCatching {
                        components.set(
                            CollisionComponent(
                                collisionShape = listOf(
                                    ShapeResource.createBox(
                                        Vector3(
                                            StarMapConsoleMount.PANEL_WIDTH_M * 0.5f,
                                            StarMapConsoleMount.PANEL_HEIGHT_M * 0.5f,
                                            StarMapConsoleMount.PANEL_THICKNESS_M * 0.5f,
                                        ),
                                    ),
                                ),
                                physicsMaterial = PhysicsMaterialResource(),
                            ),
                        )
                        components.set(InteractableComponent())
                    }
                }
            }
            .onFailure { Log.w(TAG, "STARMAP: 面板背板建不出来 -> ${it.message}") }
            .getOrNull()
}

/** 背板圆角（米）。 */
private const val PANEL_CORNER_RADIUS_M = 0.006f

/** 背板颜色：深灰，压住 Compose 面板的边框，避免纯黑在房间里像块洞。 */
private val PANEL_COLOR = Color4(0.12f, 0.13f, 0.16f, 1f)

/**
 * 支臂颜色：比背板亮一档的冷灰。
 *
 * 支臂与背板同色会糊成一整块黑板；提亮一档才能读出"面板是从桌沿挑出来的"。
 */
private val CONSOLE_ARM_COLOR = Color4(0.26f, 0.27f, 0.30f, 1f)

/**
 * 背板面心在 Stage 里的位置（米）= 沙盘中心 + 凸台局部坐标 + 沿法线外移半厚。
 *
 * @param anchor 沙盘中心（Stage 米）
 */
private fun panelPositionM(anchor: Vector3): Vector3 =
    anchor + StarMapConsoleMount.panelCenterLocal() +
        StarMapConsoleMount.FACING.times(StarMapConsoleMount.PANEL_STANDOFF_M)

/**
 * 支臂中心在 Stage 里的位置（米）。
 *
 * @param anchor 沙盘中心（Stage 米）
 */
private fun consoleArmPositionM(anchor: Vector3): Vector3 =
    anchor + StarMapConsoleMount.armCenterLocal()

private fun FlightQuat.toQuat() = Quat(x, y, z, w)

/** 日志标签。 */
private const val TAG = "SpaceTraveler"

/**
 * 星图被收起时，控制台（背板 + 面板）被搬到的 Stage 坐标（米）。
 *
 * 面板是平台组合出来的 `AttachmentPanel`，写父实体的 `ModelComponent.isVisible` 不会让它
 * 停止绘制 —— 只有把宿主实体挪出视野才真的看不见（平板「收到视野外」同一个做法）。
 * 取地下 80 m：房间里的人怎么转头都看不到，且离场景原点足够远，不会与任何几何穿插。
 */
private val STAR_MAP_PARKED_ANCHOR_M = Vector3(0f, -80f, 0f)

/**
 * 整棵子树显隐。
 *
 * glTF 根节点常没有 `ModelComponent`（网格在子节点上），只写根等于什么都没做
 * （`PortalDoorRig` / `SurfaceShipRig` 同一条教训）。
 *
 * @param visible `true` = 显示
 */
private fun Entity.applyTreeVisible(visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(this)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        current.components[ModelComponent::class.java]?.isVisible = visible
        current.getChildren().forEach { pending.addLast(it) }
    }
}

