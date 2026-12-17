package com.spacetraveler.starmap.immersive.adapter

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.starmap.immersive.ImmersiveHudDrag
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.starmap.immersive.ImmersiveAction
import com.spacetraveler.starmap.immersive.ImmersiveAnchor
import com.spacetraveler.starmap.immersive.ImmersiveMenuLayout
import com.spacetraveler.settings.ImmersiveChartSettings
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.immersive.ImmersiveChartCommand
import com.spacetraveler.starmap.immersive.ImmersiveChartState
import com.spacetraveler.starmap.immersive.ImmersiveChartScene
import com.spacetraveler.starmap.immersive.ImmersiveChartSession
import com.spacetraveler.starmap.immersive.ImmersiveFog
import com.spacetraveler.starmap.immersive.ImmersiveGestureStep
import com.spacetraveler.starmap.immersive.ImmersiveGestureSource
import com.spacetraveler.starmap.immersive.ImmersiveGestureTracker
import com.spacetraveler.starmap.immersive.ImmersiveGestureInput
import com.spacetraveler.starmap.immersive.ImmersiveGrabTarget
import com.spacetraveler.starmap.immersive.ImmersiveHud
import com.spacetraveler.starmap.immersive.ImmersiveHudAction
import com.spacetraveler.starmap.immersive.ImmersiveHudHit
import com.spacetraveler.starmap.immersive.ImmersiveHudLayout
import com.spacetraveler.starmap.immersive.ImmersiveHudPointer
import com.spacetraveler.starmap.immersive.ImmersiveHudPose
import com.spacetraveler.starmap.immersive.ImmersiveHudTab
import com.spacetraveler.starmap.immersive.ImmersivePhase
import com.spacetraveler.starmap.immersive.ImmersivePickRay
import com.spacetraveler.starmap.immersive.ImmersiveRoute
import com.spacetraveler.starmap.immersive.ChartFlightMap
import com.spacetraveler.starmap.immersive.ChartRoutePort
import com.spacetraveler.starmap.immersive.ChartRouteSnapshot
import com.spacetraveler.starmap.immersive.frameOf
import com.spacetraveler.starmap.immersive.dragPoint
import com.spacetraveler.starmap.immersive.pickAttachment
import com.spacetraveler.starmap.immersive.previewBodies
import com.spacetraveler.starmap.immersive.waypointOf
import com.spacetraveler.starmap.immersive.ImmersiveSceneBuilder
import com.spacetraveler.starmap.immersive.ImmersiveSearch
import com.spacetraveler.starmap.immersive.ImmersiveStructure
import com.spacetraveler.starmap.immersive.ImmersiveStructureSource
import com.spacetraveler.starmap.immersive.ImmersiveWaypointDraft
import com.spacetraveler.starmap.immersive.ImmersiveWaypointPlacement
import com.spacetraveler.starmap.immersive.ImmersiveTier
import com.spacetraveler.starmap.immersive.layerZoom
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 沉浸式立方体星图的**组合根**：会话状态机 → 场景装配 → 实体层。
 *
 * ## 三层分工（与旧沙盘同一套分层）
 *
 * | 层 | 谁 | 做什么 |
 * | --- | --- | --- |
 * | 纯逻辑 | [ImmersiveChartSession] / [ImmersiveSceneBuilder] / [ImmersiveStructureSource] | 相位、半径、选中、光点位置（JVM 可测） |
 * | 实体层 | [ImmersiveStarMapRig] | 建网格、每帧写变换（只在主线程） |
 * | 装配 | 本类 | 参数灌入、结构表缓存、调试指令 |
 *
 * ## 为什么交互走调试指令
 *
 * 模拟器**从不给手柄位姿**（KB C13 / `03-input-modes`），握持拖动、双手拉伸、扳机选中
 * 在模拟器上无法用真实输入触发。所以 `chart ...` 调试指令是**唯一的模拟器验收通道**；
 * 真机上前景输入只需把同一批 `session` 方法接到手柄事件上（接口已经就位）。
 *
 * @param settings 平板设置里的星图参数（立方体边长 / 边界半径 / 挤压进程）
 * @param catalogProvider 星表；`null` = 还没读完（此时只有微波背景壳）
 * @param virtualBodies 「开启虚拟天体」开关（关闭时下层结构不可展开，需求第 11 条）
 */
class ImmersiveStarMapHost(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: ImmersiveChartSettings,
    private val catalogProvider: () -> ChartCatalog?,
    private val routePort: ChartRoutePort,
    private val virtualBodies: () -> Boolean = { true },
) {

    /** 星图状态机（参数由设置页灌入）。 */
    val session: ImmersiveChartSession = ImmersiveChartSession(settings.params)

    /** 当前内容层的光点（按容器缓存，见 [refreshStructures]）。 */
    var structures: List<ImmersiveStructure> = emptyList()
        private set

    /**
     * 整块星图的显隐（hud-4 的「星图」开关）。
     *
     * 默认 `false`（2026-12-04 用户要求）：星图在舱内会挡住仪表台与舷窗，
     * 不主动召唤就不出现。与 [com.spacetraveler.tablet.PortholeEditorHost.hudDeployedItems]
     * 的初始集合必须一致，否则 hud-4 会显示"已放出"而画面上什么都没有。
     */
    var visible: Boolean = false
        private set

    /** 调试回执的一行（调试面板 / 日志用）。 */
    val statusLine: String get() = lastScene?.let(::statusTextOf).orEmpty()
    private var lastScene: ImmersiveChartScene? = null

    private val appContext: Context = context.applicationContext

    private var rig: ImmersiveStarMapRig? = null
    private var content: SpatialViewContent? = null

    private var anchor = ImmersiveAnchor(Vec3.ZERO)
    internal val placement: ImmersiveAnchor get() = anchor
    private var anchorTargetM = Vec3.ZERO
    var placedByHand = false
        private set
    var menuUnderGaze = false
        private set

    /** 是否正在把立方体从旧锚点滑到新锚点。 */
    private var anchorSliding: Boolean = false

    /** 锚点是否已经由宿主写入过（没写之前不建星图，避免建在原点）。 */
    private var anchorReady: Boolean = false

    /** 结构表缓存键：容器 id + 立方体边长 + 星表身份。 */
    private var structuresKey: String = ""

    /** 预览子结构缓存键：选中 id + 立方体边长。 */
    private var previewChildrenKey: String = ""

    /** 预览子结构（选中光圈里的行星系 / 星系预览）；只读。 */
    private var previewChildren: List<ImmersiveStructure> = emptyList()

    /** 等待目标世界数据的累计秒数（超时降级放行，见 [advanceWorldLoad]）。 */
    private var loadWaitSeconds: Double = 0.0

    // 索引覆盖全部层，切换展示层不必重建。后台只读不可变参数与星表快照。
    private var indexedCatalog: ChartCatalog? = null
    private var indexedParams: com.spacetraveler.starmap.immersive.ImmersiveChartParams? = null
    private var searchIndex: Deferred<List<ImmersiveSearch.Hit>>? = null
    private var searchJob: Job? = null
    private var submittedQuery: String? = null
    private var searchPending = false

    /** 当前搜索查询串（HUD 搜索页输入框）。 */
    private var searchQuery: String = ""

    /** 当前搜索结果（查询串变化时重算）。 */
    private var searchResults: List<ImmersiveSearch.Hit> = emptyList()

    /** 搜索页当前子页：键盘输入 / 结果列表。 */
    private var searchMode: ImmersiveHudLayout.SearchMode = ImmersiveHudLayout.SearchMode.KEYBOARD

    /** 缩放滑块最近一次的归一化位置（0 = 底 / 缩到最小，1 = 顶 / 放到最大）。 */
    private var zoomThumb: Float = 0.5f

    /** 航线（只读镜像给场景装配）。 */
    private val route: ImmersiveRoute get() = routePort.read().project(session.state, structures)
    private var draftOwner: String? = null
    private var dragging = false
    private var feedback = ""
    private var feedbackUntil = 0L

    /** 未确认的航点草稿。 */
    private var waypointDraft: ImmersiveWaypointDraft? = null

    /** 调试强制 HUD 显隐：`null` = 按玩家位置自动判定。 */
    private var hudForced: Boolean? = null

    /** 下一次重建 HUD 贴图时顺手落盘（`chart hud dump`）；落完自动清掉。 */
    private var hudDumpRequested: Boolean = false

    /**
     * 调试注入的指向（度）：`null` = 用真实手柄射线。
     *
     * 模拟器没有手柄位姿（KB C13），"指向点落在 HUD 哪里、点下去触发哪个按钮"
     * 只能靠注入一条角度确定的射线来验（`chart ray <方位> <仰角>`）。
     */
    private var debugRayAzimuthDegrees: Double? = null
    private var debugRayElevationDegrees: Double = 0.0

    /** 最近一帧手柄或眼追射线（**内容空间**；组合根已按 StageToContentFrame 换算）；`null` = 平台没给位姿。 */
    private var lastRealPointerRay: ImmersivePickRay? = null

    /** 最近一帧的 HUD 位姿（`chart click` 要按"当前这一帧的面板"重新求命中）。 */
    private var lastHudPose: ImmersiveHudPose? = null

    /**
     * 最近一帧射线落在 HUD 面板上的结果；`null` = 没落在面板上。
     *
     * 真实扳机的仲裁要用它：**指着星图面板扣扳机**才消费这次点击，
     * 指着别处时把点击留给四面板 HUD（`consumeTriggerClick` 是读后清的，
     * 谁先读谁得，见 [PortholeEditorHost] 的帧序）。
     */
    private var lastHudHit: ImmersiveHudHit? = null
    private val hudDrag = ImmersiveHudDrag()
    var hudDragHand: HandSide? = null
        private set
    val draggingHud get() = hudDrag.active

    // 平台回调只投递。拖动由捏合/扳机从按下沿持有，松手生成的 tap 不能再点一次。
    private var pendingTap: ImmersiveHudHit? = null
    val hudSurface: SpatialSurface = object : SpatialSurface {
        override val surfaceId = "chart.hud"

        private fun hit(pointM: Vec3): ImmersiveHudHit? {
            val current = rig ?: return null
            if (!visible || !current.hudVisible) return null
            return ImmersiveHudPointer.atPoint(
                lastHudPose ?: return null, anchor.localPoint(pointM), current.hudTab, hudContext(),
            )
        }

        override fun contains(pointM: Vec3) = hit(pointM) != null

        override fun consume(pointM: Vec3): Boolean {
            if (rig?.hudCurrent != true || hudDrag.active) return false
            val hit = hit(pointM) ?: return false
            val action = (hit.target as? ImmersiveHudLayout.Target.Button)?.action
            if (hit.target == null || action == ImmersiveHudAction.PAN_PAD || action == ImmersiveHudAction.ZOOM_SLIDER) {
                return false
            }
            pendingTap = hit
            return true
        }
    }

    /** 最近一帧的玩家眼位（**内容空间**米）：chart place 的相对偏移以它为原点。 */
    private var lastEyeM: Vector3? = null

    /** 上一次刷帧的时间戳（纳秒）：过渡动画用真实 dt。 */
    private var lastFrameNanos: Long = 0L

    /**
     * 最近一次**重投影**出来的「基场景 + 眼位」缓存（不含 `hudPointer`）。
     *
     * 指向是每帧的（BUG-0314 R15），重投影按节拍；节拍外的那几帧只能复用这一份。
     * 取值规则（节拍外不能用空场景覆盖、首帧节拍外不写实体）见 [ImmersiveSceneCache]。
     */
    private val contentCache = ImmersiveSceneBuilder.ContentCache()
    private var lastBuiltState: ImmersiveChartState? = null
    private val baseSceneCache =
        com.spacetraveler.starmap.immersive.ImmersiveSceneCache<ImmersiveChartScene, Vec3>()

    /** 已经 `dispose()`：晚到的调用一律忽略。 */
    private var released: Boolean = false

    /**
     * 场景容器就绪。
     *
     * @param content `SpatialView` 的内容容器（场景重建时会换成新对象）
     */
    fun attachContent(content: SpatialViewContent) {
        if (released) return
        this.content = content
        ensureRig()
    }

    /** 手动放置时直接采用外框位姿，不从上一次的位置滑入。 */
    fun placeAt(centerM: Vec3, yawRadians: Float) =
        restorePlacement(centerM, FlightQuat.fromAxisAngle(Vec3.UP, yawRadians))

    internal fun restorePlacement(centerM: Vec3, rotation: FlightQuat) {
        if (released) return
        placedByHand = true
        anchor = ImmersiveAnchor(centerM, rotation)
        anchorReady = true
        anchorSliding = false
        anchorTargetM = centerM
        baseSceneCache.clear()
        lastScene = null
        rig?.moveTo(centerM.toVector3())
        rig?.orient(anchor.rotation)
        ensureRig()
    }

    /**
     * 立方体中心（**内容空间**米）。宿主在地板高度或玩家搬家后调用。
ull 容器不会换算，调用方负责给已换算的值。
     *
     * @param position 立方体中心
     */
    fun setAnchor(position: Vector3) {
        if (released) return
        anchorTargetM = position.toVec3()
        if (!anchorReady) {
            // 首次落位直接给到位，避免开局从原点飞过来
            anchor = anchor.copy(centerM = anchorTargetM)
            anchorReady = true
            anchorSliding = false
            rig?.moveTo(position)
        } else {
            // 布置确认 / 搬家：0.28 s 内滑过去（需求"物体放置动画"）
            anchorSliding = true
        }
        ensureRig()
        Log.i(TAG, "IMMERSIVE: 立方体中心 = (%.2f, %.2f, %.2f)".format(position.x, position.y, position.z))
    }

    /**
     * 每帧把锚点朝目标推进一步（指数收敛，帧率变化时观感一致）。
     *
     * 0.28 s 到位的判据：`1 − exp(−14 × 0.28) ≈ 98%`，最后 2% 直接吸附。
     */
    private fun advanceAnchorSlide(deltaSeconds: Double) {
        if (!anchorSliding) return
        val delta = anchorTargetM - anchor.centerM
        val step = (1.0 - kotlin.math.exp(-14.0 * deltaSeconds)).toFloat().coerceIn(0f, 1f)
        val next = anchor.centerM + delta * step
        anchorSliding = next.distanceTo(anchorTargetM) >= 0.004f
        anchor = anchor.copy(centerM = if (anchorSliding) next else anchorTargetM)
        rig?.moveTo(anchor.centerM.toVector3())
        if (!anchorSliding) baseSceneCache.clear()
    }

    /**
     * 实体层是否已经建起来（`ensureRig()` 成功）。
     *
     * 给组合根用：`false` 时"放出星图"必须明确拒绝并降级，不能假装成功
     * （`rig == null` 时 `setVisible` 只改了一个布尔，窗口里什么都不会出现）。
     */
    val rigReady: Boolean get() = rig != null

    /** 显示 / 隐藏整块星图；返回是否真的改了状态。 */
    fun setVisible(visible: Boolean): Boolean {
        if (this.visible == visible) return false
        this.visible = visible
        if (!visible) {
            dragging = false
            pendingTap = null
            releaseHud()
            lastHudPose = null
        }
        menuUnderGaze = false
        lastScene = null
        lastHudHit = null
        baseSceneCache.clear()
        rig?.setVisible(visible)
        Log.i(TAG, "IMMERSIVE: ${if (visible) "放出" else "收起"}整块星图（hud-4）")
        return true
    }

    /**
     * 每帧：推进过渡 → （按节拍）装配场景 → 刷新指向 → 写实体变换。
     *
     * ## 为什么"指向"与"重投影"分开（BUG-0314 R15）
     *
     * 指向点 / 悬停 / 光标必须**每帧**跟手（`pointer-cursor.mdc`），
     * 而重投影（结构采样 + 场景装配）在跃迁途中只有 1 Hz 下限。
     * 旧实现把整个 [frame] 都放在 `if (reprojectDue)` 里，于是重投影一降频，
     * 指针就跟着变成 1 Hz —— 真机上表现为"HUD 指着却按不动"。
     *
     * 现在：过渡 / 状态推进每帧跑，只有 [refreshStructures] + 场景装配按 [rebuild] 决定，
     * 指向与实体写入恒每帧执行。
     *
     * @param eyeM 玩家眼睛位置（**内容空间**米，组合根用 currentEyePositionM() 给）
     * @param pointerRay 本帧手柄指向（**内容空间**，组合根已按 StageToContentFrame 换算）；
ull = 没有手柄位姿。
     *   调试注入（`chart ray`）优先于它 —— 模拟器给的是静态占位位姿（KB C37），
     *   不注入就永远验不了"指向点落在哪个按钮上"。
     * @param rebuild 本帧要不要重投影（结构采样 + 场景装配）。`false` 时复用上一帧的
     *   基场景，只刷新指向与实体变换 —— 传 `true` 的那一帧必须真的重投影，否则读数会停在旧值。
     */
    fun frame(
        eyeM: Vector3,
        pointerRay: ImmersivePickRay? = null,
        rebuild: Boolean = true,
        gazeRay: ImmersivePickRay? = null,
        navigating: Boolean = false,
        heldHandM: Vec3? = null,
        triggerHeld: Boolean = false,
        allowHudInput: Boolean = true,
    ) {
        if (released) return
        if (session.state.navigating != navigating) {
            session.setNavigating(navigating)
            waypointDraft = null
            dragging = false
            baseSceneCache.clear()
        }
        lastEyeM = eyeM
        lastRealPointerRay = pointerRay
        val nowNanos = System.nanoTime()
        val deltaSeconds = if (lastFrameNanos == 0L) 0.0 else (nowNanos - lastFrameNanos) / 1e9
        lastFrameNanos = nowNanos

        // 设置页改了参数：状态机自己会校验并夹到合法区间
        if (session.params != settings.params) session.updateParams(settings.params)
        advanceAnchorSlide(deltaSeconds)
        // 刚捏合时先提交一帧空格。卡顿恢复后也至少保留一帧亮点再放大。
        val lock = session.state.pose.lock
        if (deltaSeconds > 0.0 && (lock == null || lock.elapsed > 0.0 || lastBuiltState === session.state)) {
            session.advance(if (lock?.animating == true) minOf(deltaSeconds, 0.075) else deltaSeconds)
        }

        if (content == null) return
        val rigNow = rig ?: return

        val tap = pendingTap
        pendingTap = null
        if (tap != null && allowHudInput && visible && rigNow.hudCurrent && !hudDrag.active) {
            Log.i(TAG, "IMMERSIVE: 平台点击 → " + activateHud(tap, rigNow.hudTab))
        }
        val controlsEnabled = allowHudInput && visible && rigNow.hudCurrent &&
            rigNow.hudTab == ImmersiveHudTab.SETTINGS && session.interactionEnabled && hudForced != false
        val zooming = hudDrag.zoom != null
        val pan = hudDrag.step(
            deltaSeconds.toFloat(), lastHudPose.takeIf { controlsEnabled },
            heldHandM?.let(anchor::localPoint), if (triggerHeld) localRayOf(eyeM) else null,
        )
        if (!hudDrag.byHand) hudDragHand = null
        if (pan.lengthSquared() > 0f) session.dragChartBy(pan)
        val slider = hudDrag.zoom
        if (slider != null && kotlin.math.abs(slider - zoomThumb) > 0.001f) zoomToThumb(slider)
        if (slider == null && zooming) releaseSlider()
        rigNow.setZoomThumb(zoomThumb.toDouble())
        rigNow.panDeflection = hudDrag.knob
        if (!visible && !session.state.awaitingWorld && lastBuiltState === session.state) return
        // 握持和过渡期间不能让压力降频把手势显示拖到 1 Hz。
        val refresh = rebuild || baseSceneCache.cachedScene == null || session.state !== lastBuiltState || anchorSliding
        if (refresh) {
            advanceWorldLoad(deltaSeconds)
            refreshStructures()
        }
        // 节拍外复用上一份「场景 + 同帧眼位」；从未装配过时 `null` = 本帧不写实体
        // （不能拿空场景覆盖已经画出来的东西）。规则全部在纯类里，见 [ImmersiveSceneCache]。
        val base =
            baseSceneCache.frame(refresh) {
                lastBuiltState = session.state
                val built = anchor.localPoint(eyeM.toVec3())
                if (draftOwner != session.state.selection?.id) waypointDraft = null
                val snapshot = routePort.read()
                val mirror = snapshot.project(session.state, structures)
                rigNow.selectedStopId?.let { if (mirror.indexOf(it) < 0) rigNow.setSelectedStopId(null) }
                var next =
                    ImmersiveSceneBuilder.build(
                        state = session.state,
                        cache = contentCache,
                        structures = structures,
                        viewerM = built,
                        route = mirror,
                        ship = snapshot.ship(session.state, structures),
                        waypointDraft = waypointDraft,
                        selectionChildren = selectionChildrenOf(session.state.selection),
                    )
                // 调试强制收 HUD：把位姿清空即可，不必改领域判据
                val selection = next.selection
                if (selection != null && (waypointDraft != null || nowNanos < feedbackUntil)) {
                    val hint = when {
                        nowNanos < feedbackUntil -> feedback
                        ImmersiveWaypointPlacement.requiresStructureSurface(selection.structure.tier) -> "扳机拖动 · 贴结构表面"
                        waypointDraft?.attachment == com.spacetraveler.starmap.immersive.ImmersiveWaypointAttachment.BODY_SURFACE -> "已吸附 · 确认降落点"
                        else -> "扳机拖动 · 贴表降落 / 离开飞越"
                    }
                    next = next.copy(selection = selection.copy(subtitle = hint))
                }
                if (hudForced == false) next = next.copy(hud = null)
                next to built
            } ?: return
        // 指向层：每帧算出来的指针只需叠到这一份场景上，不改变缓存里的基场景
        var scene = base.first
        val localEye = base.second
        // 手柄指向：射线换成立方体本地坐标后与面板求交（纯几何，见 ImmersiveHudPointer）
        val hudPose = scene.hud.takeIf { visible }
        if (hudPose?.face != lastHudPose?.face) releaseHud()
        lastHudPose = hudPose
        val localRay = localRayOf(eyeM)
        lastHudHit = null
        if (hudPose != null && localRay != null) {
            val hit = ImmersiveHudPointer.hit(
                pose = hudPose,
                ray = localRay,
                page = rigNow.hudTab,
                context = hudContext(),
            )
            if (hit != null) {
                lastHudHit = hit
                scene = scene.copy(hudPointer = hit)
            }
        }
        lastScene = scene
        if (!visible) return
        rigNow.setSearchState(
            searchMode, searchQuery, searchResults.size, searchResultLabels(), pending = searchPending,
        )
        val menuHit = gazeRay?.takeUnless { hudDrag.active || (lastHudHit != null && rigNow.hudVisible) }
            ?.let { ImmersiveMenuLayout.hit(scene, anchor.localRay(it)) }
        // 遮罩每帧使用当前眼位，不能等星表降频重投影才消失。
        rigNow.frame(scene, localEye, menuHit, if (refresh) localEye else anchor.localPoint(eyeM.toVec3()))
        menuUnderGaze = rigNow.menuVisible && menuHit != null
    }

    /** 执行一条 `chart ...` 调试指令，返回给调试通道看的一行。 */
    fun handleCommand(raw: String): String {
        val command = ImmersiveChartCommand.parse(raw)
        val reply = when (command) {
            is ImmersiveChartCommand.RouteSelect -> selectStop(command.index)
            ImmersiveChartCommand.LocalSystem -> routeButton(ImmersiveHudLayout.RouteCommand.LOCAL)
            ImmersiveChartCommand.Status -> statusLine.ifEmpty { "(还没刷过帧)" } +
                if (searchQuery.isEmpty()) "" else " 搜索「$searchQuery」=" + if (searchPending) "处理中" else "${searchResults.size}条"
            ImmersiveChartCommand.ListDots -> listReply()
            is ImmersiveChartCommand.SelectIndex -> selectByIndex(command.index)
            is ImmersiveChartCommand.SelectId -> selectById(command.id)
            ImmersiveChartCommand.Expand -> expandReply()
            ImmersiveChartCommand.Collapse -> boolReply("收回", session.collapse())
            ImmersiveChartCommand.Cancel -> cancelSelection()
            ImmersiveChartCommand.Align -> alignmentReply("星图对齐", session.align())
            ImmersiveChartCommand.Reset -> alignmentReply("重置星图", session.reset())
            is ImmersiveChartCommand.Pan -> panReply(command)
            is ImmersiveChartCommand.GrabSelection -> grabSelectionReply(command)
            is ImmersiveChartCommand.Scale -> boolReply(
                "缩放 ×%.2f".format(command.factor),
                session.scaleBy(command.factor.toDouble()),
            )
            is ImmersiveChartCommand.Squeeze -> squeezeReply(command.meters)
            ImmersiveChartCommand.Release -> boolReply("松开", session.endGrip())
            is ImmersiveChartCommand.HudTab -> {
                rig?.setHudTab(command.tab)
                "HUD 页 → ${command.tab.displayName}"
            }
            is ImmersiveChartCommand.HudToggle -> {
                hudForced = command.visible
                "HUD 强制${if (command.visible) "显示" else "隐藏"}"
            }
            is ImmersiveChartCommand.HudPanel -> {
                rig?.setHudPanelHidden(!command.visible)
                "HUD 面板${if (command.visible) "显示" else "隐藏"}（保留光标和悬停，空间点击随显隐切换）"
            }
            is ImmersiveChartCommand.HudBlink -> {
                rig?.setHudPanelBlink(command.enabled)
                if (command.enabled) {
                    "HUD 面板逐帧闪烁（连拍取证：相邻帧只差面板本身）"
                } else {
                    "HUD 面板闪烁关闭"
                }
            }
            is ImmersiveChartCommand.HudDump -> {
                rig?.hudDumpRequested = true
                "HUD 贴图下一帧导出到 files/immersive-chart/hud.png"
            }
            is ImmersiveChartCommand.Ray -> {
                debugRayAzimuthDegrees = command.azimuthDegrees
                debugRayElevationDegrees = command.elevationDegrees
                "指向注入=方位 %.0f° / 仰角 %.0f°".format(
                    Locale.US, command.azimuthDegrees, command.elevationDegrees,
                )
            }
            ImmersiveChartCommand.RayOff -> {
                debugRayAzimuthDegrees = null
                debugRayElevationDegrees = 0.0
                "指向注入=关（改用真实手柄）"
            }
            ImmersiveChartCommand.Click -> clickHud()
            ImmersiveChartCommand.Waypoint -> beginWaypoint()
            ImmersiveChartCommand.ConfirmWaypoint -> confirmWaypoint()
            ImmersiveChartCommand.ClearRoute -> clearRoute()
            is ImmersiveChartCommand.DeleteWaypoint -> deleteSelectedWaypoint()
            is ImmersiveChartCommand.Params -> paramsReply(command)
            is ImmersiveChartCommand.Place -> placeReply(command)
            ImmersiveChartCommand.Probe -> probeReply()
            is ImmersiveChartCommand.Find -> findReply(command.query)
            is ImmersiveChartCommand.Open -> openSearchResult(command.index)
            is ImmersiveChartCommand.Slider -> zoomToThumb(command.position)
            ImmersiveChartCommand.SliderRelease -> releaseSlider()
            is ImmersiveChartCommand.Rejected -> command.reason
        }
        Log.i(TAG, "IMMERSIVE: chart $raw -> $reply")
        return reply
    }

    /** 切 HUD 页（未来平板 / 手柄输入直接调它）。 */
    fun setHudTab(tab: ImmersiveHudTab) {
        rig?.setHudTab(tab)
    }

    /** 释放：撤实体、取消协程。 */
    fun dispose() {
        if (released) return
        released = true
        searchJob?.cancel()
        searchIndex?.cancel()
        searchIndex = null
        runCatching { rig?.dispose() }
            .onFailure { Log.w(TAG, "IMMERSIVE: 释放实体失败 -> ${it.message}") }
        rig = null
        content = null
        lastFrameNanos = 0L
        // 复用场景必须跟着一起清：否则下一次 attach 的第一帧会拿旧锚点/旧结构画一帧
        baseSceneCache.clear()
        lastScene = null
    }

    /** 调试回执里"星图整块"的状态（给 `chart status` 用）。 */
    fun describe(): String = statusLine

    /**
     * `chart probe` 的回执：实体层诊断 + **指向链路的中间量**（眼位 / 面板位姿）。
     *
     * 为什么要把眼位和面板法线一起打出来：截图只能回答"画出来没有"，
     * 而"指向点不出现"既可能是射线没打中面板、也可能是面板摆错了位置/朝向。
     * 有了眼位本地坐标 + 面板中心 + 法线，落点该不该有可以当场算出来，
     * 不必再猜（模拟器没有手柄位姿，见 KB C13，只能靠注入射线验这一条链）。
     */
    private fun probeReply(): String {
        val rigLine = rig?.probeLine() ?: "实体未建"
        val eye = lastEyeM
        val eyeText = if (eye == null) {
            "眼本地=无"
        } else {
            val local = anchor.localPoint(eye.toVec3())
            "眼本地=(%.3f, %.3f, %.3f)".format(Locale.US, local.x, local.y, local.z)
        }
        val pose = lastHudPose
        val poseText = if (pose == null) {
            "面板=无"
        } else {
            "面板中心=(%.3f, %.3f, %.3f) 法线=(%.2f, %.2f, %.2f)".format(
                Locale.US,
                pose.centerM.x, pose.centerM.y, pose.centerM.z,
                pose.normal.x, pose.normal.y, pose.normal.z,
            )
        }
        return "$rigLine | $eyeText | $poseText"
    }

    // ------------------------------------------------------------ 装配

    /** 建实体层（幂等；需要容器 + 锚点都就绪）。 */
    private fun ensureRig() {
        if (rig != null || released) return
        val sceneContent = content ?: return
        if (!anchorReady) return
        val created = ImmersiveStarMapRig(
            appContext = appContext,
            content = sceneContent,
            anchorM = anchor.centerM.toVector3(),
            scope = scope,
        )
        runCatching { created.start() }
            .onFailure {
                Log.w(TAG, "IMMERSIVE: 星图建件失败，保持不显示 -> ${it.message}")
                runCatching { created.dispose() }
                return
            }
        created.orient(anchor.rotation)
        created.setVisible(visible)
        rig = created
        Log.i(TAG, "IMMERSIVE: 实体层已建立（立方体中心 %.2f, %.2f, %.2f）".format(
            anchor.centerM.x, anchor.centerM.y, anchor.centerM.z,
        ))
    }

    /** 内容层变了才重建结构表（容器 id / 立方体边长 / 星表引用）。 */
    private fun hudContext(): ImmersiveHudLayout.Context {
        val nodes = lastScene?.route?.nodes.orEmpty()
        return ImmersiveHudLayout.Context(searchMode, searchResults.size,
            ImmersiveHudLayout.routeStart(nodes, rig?.selectedStopId), nodes.size)
    }

    private fun children(parent: ImmersiveStructure?): List<ImmersiveStructure> {
        if (parent?.tier != ImmersiveTier.PLANETARY_SYSTEM) {
            val items = ImmersiveStructureSource.structuresOf(parent, session.params, catalogProvider())
            return if (virtualBodies()) items else items.map {
                if (it.tier == ImmersiveTier.GALAXY_CLUSTER) it.copy(expandable = false) else it
            }
        }
        val snapshot = routePort.read()
        val id = ChartFlightMap.flightId(parent.id) ?: parent.id.removePrefix("local/")
        val targets = if (snapshot.systemId == id) {
            snapshot.bodies
        } else {
            val system = ChartFlightMap.path(id, catalogProvider(), virtualBodies()).lastOrNull { it.id == id }
            ChartFlightMap.bodies(id, system?.direction ?: Vec3.FORWARD)
        }
        return ChartFlightMap.bodyItems(parent, targets, session.params.cubeHalfEdgeM)
    }

    private fun refreshStructures() {
        val container = session.state.container
        val key = "${container?.id ?: "-"}|${virtualBodies()}|${if (container?.tier == ImmersiveTier.PLANETARY_SYSTEM) routePort.read().bodies.size else 0}|${session.params.cubeEdgeM}|${System.identityHashCode(catalogProvider())}"
        if (key == structuresKey) return
        structuresKey = key
        structures = children(container)
    }

    /**
     * 选中结构的子结构（服务"选中光圈里的预览"）。
     *
     * 逐帧重算太贵（星系分支要跑一次螺旋采样），所以按「选中 id + 参数」缓存。
     * 选中对象变了才重建；预览只读，不影响会话状态。
     */
    private fun selectionChildrenOf(selection: ImmersiveStructure?): List<ImmersiveStructure> {
        if (selection == null) return emptyList()
        val key = "${selection.id}|${session.params.cubeEdgeM}|${System.identityHashCode(catalogProvider())}"
        if (key == previewChildrenKey) return previewChildren
        previewChildrenKey = key
        previewChildren = children(selection)
        return previewChildren
    }

    /**
     * 推进"展开后等待目标世界数据"的门（需求「缓冲加载」）。
     *
     * 目标层的结构是程序化即时生成的，所以这里真实的工作就是：目标子结构能算出来
     * → 立刻 `worldReady()` 放行内层展开；算不出来（例如星表缺条目）→ 等满超时后
     * 由领域侧降级放行，不让玩家卡在"外圈已经展开、内圈永远不动"。
     *
     * @param deltaSeconds 帧间隔（秒）
     */
    private fun advanceWorldLoad(deltaSeconds: Double) {
        if (!session.state.awaitingWorld) {
            loadWaitSeconds = 0.0
            return
        }
        loadWaitSeconds += deltaSeconds
        val pending = session.state.pendingContainer ?: return
        val children = children(pending)
        val timeout = loadWaitSeconds >= ImmersiveChartSession.WORLD_LOAD_TIMEOUT_SECONDS
        if (children.isNotEmpty() || timeout) {
            session.worldReady()
            loadWaitSeconds = 0.0
        }
    }

    // ------------------------------------------------------------ 指向与点击

    /**
     * 本帧的指向射线（立方体本地坐标）。
     *
     * 优先级：调试注入 → 真实手柄。注入射线从**眼睛**出发（只验命中链路，
     * 不模拟"手在胸前"的视差），所以它的落点就是几何上的真实落点。
     *
     * @param eyeM 本帧眼位（**内容空间**米）
     * @return 射线；没有注入且平台没给手柄位姿时返回 `null`
     */
    private fun localRayOf(eyeM: Vector3): ImmersivePickRay? {
        val azimuth = debugRayAzimuthDegrees
        val ray = if (azimuth != null) {
            ImmersivePickRay.fromAzimuthElevation(eyeM.toVec3(), azimuth, debugRayElevationDegrees)
        } else lastRealPointerRay ?: return null
        return anchor.localRay(ray)
    }

    /**
     * 徒手或手柄的握持手势。
     *
     * 与调试通道走**同一条会话写路径**：抓球 → [ImmersiveChartSession.dragGrabbedSelectionBy]，
     * 抓空 → [ImmersiveChartSession.dragEmptySpaceBy]，双手 → [ImmersiveChartSession.scaleBy]，
     * 松手 → [ImmersiveChartSession.endGrip]。这里不另写任何"手势 → 半径"的算法。
     *
     * @param step [ImmersiveGestureTracker] 的本帧结果
     * @return 只在握持开始 / 结束时返回一行日志文本；拖动中返回空串（避免逐帧刷屏）
     */
    fun applyGesture(step: ImmersiveGestureStep): String {
        if (released) return ""
        val delta = step.delta
        if (delta != null) {
            // 抓球 = 拖整张图但保留选中；抓空 = 拖整张图并取消选中（需求第 7 条）
            if (delta.panM.lengthSquared() > 0f) {
                // 两手拉伸时中点通常也在动，不能因这点位移先取消正在缩放的选中球。
                val preserve = step.target == ImmersiveGrabTarget.SELECTED_STRUCTURE ||
                    delta.source == ImmersiveGestureSource.TWO_HANDS && session.state.selection != null
                if (preserve) session.dragGrabbedSelectionBy(delta.panM) else session.dragEmptySpaceBy(delta.panM)
            }
            if (delta.scaleFactor != 1.0) {
                session.scaleBy(delta.scaleFactor, delta.spanDeltaM)
            }
        }
        if (step.released) {
            val handled = session.endGrip()
            return "握持结束 → endGrip=$handled 相位=${session.state.phase}"
        }
        if (step.started) {
            val grab = when (step.target) {
                ImmersiveGrabTarget.SELECTED_STRUCTURE -> "选中结构（拖整图、保留选中）"
                ImmersiveGrabTarget.EMPTY, null -> "空处（拖整图、取消选中）"
            }
            return "握持开始 → 抓取目标=$grab 相位=${session.state.phase}"
        }
        return ""
    }

    /** 外侧面板优先。按钮只等平台落点，轮盘和滑条锁定发起拖动的手。 */
    fun pinch(pointM: Vec3?, gaze: ImmersivePickRay, side: HandSide, allowPick: Boolean): Boolean {
        val currentRig = rig ?: return false
        if (!visible) return false
        val scene = lastScene
        val pose = lastHudPose
        if (pose != null && currentRig.hudVisible) {
            val hit = ImmersiveHudPointer.hit(pose, anchor.localRay(gaze), currentRig.hudTab, hudContext())
            if (hit != null) {
                if (pointM != null && currentRig.hudCurrent && session.interactionEnabled &&
                    hudDrag.begin(pose, hit, anchor.localPoint(pointM))
                ) hudDragHand = side
                return true
            }
        }
        if (scene != null && currentRig.menuVisible) {
            val hit = ImmersiveMenuLayout.hit(scene, anchor.localRay(gaze))
            if (hit != null) {
                if (currentRig.menuCurrent && session.interactionEnabled &&
                    scene.selection?.structure?.id == session.state.selection?.id && hit.action != null
                ) {
                    val result = when (hit.action) {
                        ImmersiveAction.EXPAND -> expandReply()
                        ImmersiveAction.CREATE_WAYPOINT -> beginWaypoint()
                        ImmersiveAction.CONFIRM_WAYPOINT -> confirmWaypoint()
                        ImmersiveAction.CANCEL_SELECTION -> cancelSelection()
                    }
                    baseSceneCache.clear()
                    Log.i(TAG, "IMMERSIVE: 注视菜单 → $result")
                }
                return true
            }
        }
        if (!allowPick || pointM == null || !session.interactionEnabled) return false
        val local = anchor.localPoint(pointM)
        refreshStructures()
        if (!session.pinch(local, structures, scene?.selection?.focus)) return false
        waypointDraft = null
        Log.i(TAG, "IMMERSIVE: 掐捏锁定 " + session.state.selection?.id +
            " 格心=" + session.state.pose.lock?.cell?.center + " 平移=" + session.state.panM)
        return true
    }

    /** 射线与近场手都使用星图实际锚点，平移已计入选中球中心。 */
    fun advanceGrip(tracker: ImmersiveGestureTracker, input: ImmersiveGestureInput?): String {
        val step = if (visible && rig != null && session.interactionEnabled && input != null) {
            tracker.stepInCube(input, anchor, session.state)
        } else {
            tracker.step(null)
        }
        return applyGesture(step)
    }

    /**
     * 本帧射线是否落在星图 HUD 面板上。
     *
     * 真实扳机的仲裁判据：落在面板上才消费这次点击，否则留给四面板 HUD。
     * 落在面板**空白处**也算命中（玩家指着这块面板，点击就该归它）——
     * 那时 [clickHud] 会回"指向点在 HUD 空白处"，不会误触别的按钮。
     */
    fun hudHitUnderPointer(): Boolean = visible && rig?.hudVisible == true && lastHudHit != null

    fun releaseHud() {
        if (hudDrag.zoom != null) releaseSlider()
        hudDrag.release()
        hudDragHand = null
    }

    /**
     * 真实扳机点击（与 `chart click` 走同一条 [clickHud]）。
     *
     * 别在组合根里另写一份命中逻辑：调试通道与真实手柄必须落在同一个按钮上，
     * 否则"调试能点、真机点不到"这类差异永远查不出来。
     */
    fun clickHudFromTrigger(): String {
        val pose = lastHudPose ?: return "面板已收起"
        val hit = lastHudHit ?: return "未指向面板"
        val current = rig ?: return "面板未就绪"
        if (!current.hudCurrent) return "等待面板更新"
        if (session.interactionEnabled && hudDrag.begin(pose, hit)) return "开始拖动"
        return activateHud(hit, current.hudTab)
    }

    fun dragWaypoint(held: Boolean, claim: () -> Boolean): Boolean {
        val draft = waypointDraft
        val selection = session.state.selection
        if (draft == null || !visible || selection == null || draftOwner != selection.id || !session.interactionEnabled) {
            dragging = false
            return false
        }
        if (dragging && !held) {
            dragging = false
            return true
        }
        val ray = lastEyeM?.let { localRayOf(it) } ?: return false
        val local = ray.copy(originM = ray.originM - session.state.panM)
        if (!dragging) {
            if (lastHudHit != null || lastScene?.let { ImmersiveMenuLayout.hit(it, ray) } != null) return false
            val point = dragPoint(local, draft.positionM, 0.0) ?: return false
            if ((point - draft.positionM).length() > 0.04f || !claim()) return false
            dragging = true
        }
        val frame = frameOf(selection, session.state)
        val hit = if (selection.tier == ImmersiveTier.PLANETARY_SYSTEM) {
            pickAttachment(local, previewBodies(frame, selectionChildrenOf(selection)))
        } else null
        val point = hit?.second ?: dragPoint(local, frame.centerM, frame.radiusM) ?: return true
        waypointDraft = ImmersiveWaypointPlacement.dragTo(
            draft, point, session.params, frame, hit?.first ?: frame.takeIf { it.flightTarget != null },
            panM = session.state.panM,
        )
        baseSceneCache.clear()
        return true
    }

    /**
     * `chart click`：点击当前指向点命中的标签页 / 按钮。
     *
     * 用**最近一帧的面板位姿**重新求交，而不是读上一帧的命中结果：调试时
     * `chart ray` 与 `chart click` 常常连着发，命令之间没有新帧，读旧命中会点错地方。
     *
     * @return 一行回执：切了页 / 执行了哪个动作 / 为什么没点中
     */
    private fun clickHud(): String {
        val pose = lastHudPose ?: return "HUD 没显示（先 chart hud on，或走近某个面）"
        val eye = lastEyeM ?: return "还没有眼位读数（等一帧再试）"
        val ray = localRayOf(eye) ?: return "没有指向（模拟器先 chart ray <方位> <仰角>）"
        val page = rig?.hudTab ?: ImmersiveHudTab.SETTINGS
        val hit = ImmersiveHudPointer.hit(
            pose = pose,
            ray = ray,
            page = page,
            context = hudContext(),
        ) ?: return "指向没落在 HUD 上（射线与面板无交点，或交点在面板外）"
        return activateHud(hit, page)
    }

    private fun activateHud(hit: ImmersiveHudHit, page: ImmersiveHudTab): String {
        if (session.state.navigating && page != ImmersiveHudTab.ROUTE &&
            (hit.target as? ImmersiveHudLayout.Target.Tab)?.tab != ImmersiveHudTab.ROUTE
        ) return "导航中仅可查看航线、移除非当前站或停止并清空"
        return when (val target = hit.target) {
            null -> "指向点在 HUD 空白处（u=%.2f v=%.2f）；先指向标签页或按钮".format(
                Locale.US, hit.u, hit.v,
            )
            is ImmersiveHudLayout.Target.Tab -> {
                rig?.setHudTab(target.tab)
                "切到「${target.tab.displayName}」页"
            }
            is ImmersiveHudLayout.Target.Key -> typeSearchCharacter(target.character)
            is ImmersiveHudLayout.Target.Stop -> selectStop(target.index)
            is ImmersiveHudLayout.Target.RouteButton -> routeButton(target.command)
            is ImmersiveHudLayout.Target.Result -> focusSearchResult(target.index)
            is ImmersiveHudLayout.Target.Button -> performHudAction(target.action, hit.v)
        }
    }

    /**
     * HUD 按钮的动作（与同名的 `chart` 指令走**同一条**会话写路径）。
     *
     * @param action 按钮
     * @param v 命中点归一化纵向 UV
     * @return 一行回执
     */
    private fun performHudAction(
        action: ImmersiveHudAction,
        v: Double = 0.5,
    ): String = when (action) {
        ImmersiveHudAction.ALIGN_CHART -> alignmentReply("星图对齐", session.align())
        ImmersiveHudAction.RESET_CHART -> {
            structuresKey = ""
            alignmentReply("重置星图", session.reset())
        }
        ImmersiveHudAction.CLEAR_ROUTE -> clearRoute()
        ImmersiveHudAction.DELETE_WAYPOINT -> {
            if (rigSelectedStopId().isBlank()) {
                "「删除航点」置灰：先在航线页点一个航点"
            } else {
                deleteSelectedWaypoint()
            }
        }
        ImmersiveHudAction.PAN_PAD -> "按住轮盘并拖动"
        ImmersiveHudAction.ZOOM_SLIDER -> zoomBySlider(v)
        ImmersiveHudAction.SEARCH_BACKSPACE -> {
            searchQuery = searchQuery.dropLast(1)
            refreshSearchResults()
            "搜索输入「$searchQuery」"
        }
        ImmersiveHudAction.SEARCH_CLEAR -> {
            searchQuery = ""
            refreshSearchResults()
            searchMode = ImmersiveHudLayout.SearchMode.KEYBOARD
            "搜索已清空"
        }
        ImmersiveHudAction.SEARCH_RUN -> runSearch()
        ImmersiveHudAction.SEARCH_BACK_TO_KEYS -> {
            searchMode = ImmersiveHudLayout.SearchMode.KEYBOARD
            "返回键盘（查询「$searchQuery」）"
        }
    }

    /**
     * 缩放滑块：落点越高缩得越大；松手后滑块回中，但缩放保留（需求第 9 条）。
     *
     * @param v 命中点归一化纵向 UV
     * @return 一行回执
     */
    private fun zoomBySlider(v: Double): String = zoomToThumb(ImmersiveHudLayout.zoomThumbAt(v))

    /**
     * 把缩放滑块设定到某个归一化位置（0 = 底 / 最小，1 = 顶 / 最大）。
     *
     * 倍率按"相对上一次滑块位置"算：拖动时连续多帧各自乘一小步，
     * 所以不会因为绝对映射把当前半径反复覆盖成固定值。
     *
     * @param target 目标滑块位置（0..1）
     * @return 一行回执
     */
    private fun zoomToThumb(target: Float): String {
        val clamped = target.coerceIn(0f, 1f)
        val factor = Math.pow(ZOOM_SLIDER_BASE.toDouble(), (clamped - zoomThumb).toDouble() * ZOOM_SLIDER_EXPONENT)
        zoomThumb = clamped
        val accepted = session.scaleBy(factor)
        return if (accepted) {
            "滑块 %.2f → 缩放 ×%.3f（半径 %.3f m）．松手后滑块回中".format(
                Locale.US, clamped, factor, session.state.pose.containerRadiusM,
            )
        } else {
            "此相位不能缩放（${session.state.phase}）"
        }
    }

    /** 滑块松手：只把滑块归中，不改已应用的缩放。 */
    private fun releaseSlider(): String {
        zoomThumb = 0.5f
        return "滑块归中（缩放保留，半径 %.3f m）".format(
            Locale.US, session.state.pose.containerRadiusM,
        )
    }

    /** 搜索页：点字符键追加一个字符。 */
    private fun typeSearchCharacter(character: Char): String {
        if (searchQuery.length >= SEARCH_QUERY_MAX_LENGTH) return "搜索串最长 $SEARCH_QUERY_MAX_LENGTH 字"
        searchQuery += character
        searchMode = ImmersiveHudLayout.SearchMode.KEYBOARD
        refreshSearchResults()
        return "搜索输入「$searchQuery」"
    }

    /** 搜索页：点「搜索」，切到结果列表。 */
    private fun runSearch(): String {
        refreshSearchResults()
        searchMode = ImmersiveHudLayout.SearchMode.RESULTS
        if (searchPending) return "正在搜索「$searchQuery」"
        return if (searchResults.isEmpty()) {
            "没有匹配「$searchQuery」的结构"
        } else {
            "找到 ${searchResults.size} 条：${searchResults.take(3).joinToString("、") { it.structure.name }}"
        }
    }

    /**
     * 搜索页：点某行的「查看」。
     *
     * 星图先切到目标的**上级**尺度（`focusOn` 内部负责），再把目标移到立方体中心并选中；
     * 选中后光圈直接在目标位置生成、目标在光圈内加载（与普通点选同一条路径）。
     *
     * @param index 结果行下标
     * @return 一行回执
     */
    private fun focusSearchResult(index: Int): String {
        val hit = searchResults.getOrNull(index) ?: return "结果行 $index 已失效"
        val accepted = session.focusOn(hit)
        if (accepted) waypointDraft = null
        if (!accepted) return "「${hit.structure.name}」无法聚焦（相位 ${session.state.phase}）"
        structuresKey = ""
        previewChildrenKey = ""
        return "聚焦 ${hit.structure.tier.displayName}「${hit.structure.name}」@ ${session.state.panM.describe()}"
    }

    /** 只在主线程发布当前查询。连打时取消旧查询，但保留正在生成的同一份索引。 */
    private fun refreshSearchResults() {
        val query = searchQuery
        val params = session.params
        val catalog = catalogProvider()
        val sameIndex = indexedCatalog === catalog && indexedParams == params && searchIndex != null
        if (sameIndex && submittedQuery == query) return
        searchJob?.cancel()
        submittedQuery = query
        searchResults = emptyList()
        searchPending = query.isNotBlank()
        if (!searchPending) return
        if (!sameIndex) {
            searchIndex?.cancel()
            indexedCatalog = catalog
            indexedParams = params
            searchIndex = scope.async(Dispatchers.Default) { ImmersiveSearch.index(params, catalog) }
        }
        val index = checkNotNull(searchIndex)
        searchJob = scope.launch {
            try {
                val hits = index.await()
                val matches = withContext(Dispatchers.Default) { ImmersiveSearch.search(hits, query) }
                if (released || submittedQuery != query || searchIndex !== index) return@launch
                if (catalogProvider() !== catalog || session.params != params) {
                    refreshSearchResults()
                    return@launch
                }
                searchResults = matches
                searchPending = false
                Log.i(TAG, "IMMERSIVE: 搜索完成 索引=${hits.size} 匹配=${matches.size}")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                searchPending = false
                submittedQuery = null
                if (index.isCancelled) searchIndex = null
                Log.e(TAG, "IMMERSIVE: 搜索失败", failure)
            }
        }
    }

    /** 搜索结果行文字（最多 [ImmersiveHudLayout.SEARCH_RESULT_ROWS] 行，与光栅化一致）。 */
    private fun searchResultLabels(): List<String> {
        if (searchResults.isEmpty()) return emptyList()
        return searchResults.take(ImmersiveHudLayout.SEARCH_RESULT_ROWS).map {
            "${it.structure.name} · ${it.structure.tier.displayName}"
        }
    }

    /**
     * `chart find <文本>`：直接走搜索页同一条查询路径（不改键盘态）。
     *
     * @param query 查询串
     * @return 一行回执：命中几条、前几条名字
     */
    private fun findReply(query: String): String {
        searchQuery = query
        refreshSearchResults()
        if (searchPending) return "正在搜索「$query」（chart status 查看进度）"
        return if (searchResults.isEmpty()) {
            "没有匹配「$query」的结构"
        } else {
            "匹配 ${searchResults.size} 条：" + searchResults.take(5).joinToString("、") {
                "${it.structure.name}(${it.structure.tier.displayName})"
            }
        }
    }

    /** `chart open <行号>`：按当前搜索结果打开第 N 行（等价于点「查看」）。 */
    private fun openSearchResult(index: Int): String {
        if (searchPending) return "正在搜索「$searchQuery」，完成后再打开"
        if (searchResults.isEmpty()) return "没有搜索结果（先 chart find <文本> 或先在搜索页点「搜索」）"
        return focusSearchResult(index)
    }

    // ------------------------------------------------------------ 指令实现

    private fun listReply(): String {
        if (structures.isEmpty()) return "当前层没有光点（${session.state.contentTier.displayName}）"
        val lines = ArrayList<String>(structures.size + 1)
        lines += "当前层光点 ${structures.size} 个（可点选层 ${session.state.itemTier.displayName}）"
        for ((index, structure) in structures.withIndex()) {
            lines += "%2d. %s「%s」%s".format(
                Locale.US, index, structure.tier.displayName, structure.name, structure.id,
            ) + if (structure.tier == ImmersiveTier.CELESTIAL_BODY) {
                val zoom = session.state.pose.layerZoom(session.params)
                val p = structure.centerM * zoom + session.state.panM
                " 小球中心=(%.4f, %.4f, %.4f) r=%.4fm".format(Locale.US, p.x, p.y, p.z, structure.radiusM * zoom)
            } else ""
        }
        return lines.joinToString("\n")
    }

    private fun selectByIndex(index: Int): String {
        val structure = structures.getOrNull(index)
            ?: return "序号 $index 超出范围（当前 ${structures.size} 个光点）"
        return select(structure)
    }

    private fun selectById(id: String): String {
        // 微波背景壳不在结构表里（它不是星表条目），只能按固定 id 走一次
        if (id == ImmersiveStructure.MICROWAVE_BACKGROUND_ID || id.equals("cmb", ignoreCase = true)) {
            return select(ImmersiveStructure.microwaveBackground(session.params))
        }
        val structure = structures.firstOrNull { it.id == id }
            ?: return "当前层没有 id=$id 的光点"
        return select(structure)
    }

    private fun select(structure: ImmersiveStructure): String {
        val accepted = session.select(structure)
        return if (accepted) {
            waypointDraft = null
            "选中 ${structure.tier.displayName}「${structure.name}」(${structure.id})"
        } else {
            "选不中「${structure.name}」：当前可点选层是 ${session.state.itemTier.displayName}"
        }
    }

    private fun cancelSelection(): String {
        val cancelled = session.cancelSelection()
        if (cancelled) waypointDraft = null
        return boolReply("取消选中", cancelled)
    }

    private fun expandReply(): String {
        val before = session.state.container?.tier
        val selection = session.state.selection
        if (!virtualBodies() && selection != null && ChartFlightMap.flightId(selection.id) != null) {
            return message("未开启虚拟天体，无法展开此结构")
        }
        val accepted = session.expand()
        if (!accepted) {
            val selected = session.state.selection
            return if (selected == null) {
                "没有选中结构，无法展开"
            } else if (!selected.canExpand) {
                "「${selected.name}」不可展开（无详细数据且未开启虚拟天体）"
            } else {
                "现在不能展开（相位 ${session.state.phase}）"
            }
        }
        waypointDraft = null
        structuresKey = ""
        return "展开：${before?.displayName ?: "微波背景"} → 内容层 ${selection?.tier?.displayName ?: session.state.contentTier.displayName}"
    }

    private fun panReply(command: ImmersiveChartCommand.Pan): String {
        val delta = Vec3(command.xM, command.yM, command.zM)
        // 拖空处 = 取消选中（需求第 7 条）；选中光圈内的模型退回光点 / 贴图
        val hadSelection = session.state.selection != null
        val accepted = session.dragEmptySpaceBy(delta)
        return if (accepted) {
            "平移 → ${session.state.panM.describe()}${if (hadSelection) "（空处拖动：已取消选中）" else ""}"
        } else {
            "现在不能平移（相位 ${session.state.phase}）"
        }
    }

    /**
     * `chart grabsel <x> <y> <z>`：抓握选中光圈拖动。
     *
     * 与拖空处相反：整张星图平移，选中保留，光圈被夹在立方体边界内。
     */
    private fun grabSelectionReply(command: ImmersiveChartCommand.GrabSelection): String {
        val delta = Vec3(command.xM, command.yM, command.zM)
        val accepted = session.dragGrabbedSelectionBy(delta)
        return if (accepted) {
            "抓光圈平移 → ${session.state.panM.describe()}"
        } else if (session.state.selection == null) {
            "没有选中结构，抓握落在空处（先用 chart select / 点光点选中）"
        } else {
            "现在不能平移（相位 ${session.state.phase}）"
        }
    }

    /**
     * `chart squeeze <米>`：模拟双手向内挤压（需求第 3 条）。
     *
     * **倍率必须略小于 1**：领域侧 [ImmersiveChartSession.scaleContainer] 只在
     * `factor < 1` **且**半径已到最小展开尺度时，才把双手间距变化记成"挤压进程"；
     * 传 `factor = 1.0` 会走"半径没变 ⇒ 无变化"那一支，指令永远回「现在不能挤压」。
     * 2026-12-03 模拟器实测踩到（星图已在最小展开尺度，`chart squeeze 0.05` 被判拒绝），
     * 于是需求第 3 条的"挤压到 10 cm 坍缩 / 不足 10 cm 松手回弹"在模拟器上根本验不了。
     * 倍率 0.999 只是为了让判定走对分支：半径本来就被夹在最小值，乘它不会真的缩小。
     *
     * @param meters 本次挤压的双手间距变化（米，正 = 向内挤压）
     * @return 一行回执：成功给挤压进程，失败说清是相位不对还是半径还没到最小
     */
    private fun squeezeReply(meters: Float): String {
        val accepted = session.scaleBy(
            factor = SQUEEZE_PROBE_FACTOR,
            handSpanDeltaM = -meters.toDouble(),
        )
        if (accepted) {
            return "挤压进程 %.3f m（阈值 %.3f m）".format(
                session.state.squeezeProgressM, session.params.squeezeDistanceM,
            )
        }
        val pose = session.state.pose
        return if (pose.phase != ImmersivePhase.EXPANDED) {
            "现在不能挤压（相位 ${pose.phase}；只有展开后的星图能挤压）"
        } else {
            "挤压被忽略：半径 %.3f m 还没回到最小展开尺度 %.3f m（先 chart scale 0.001 缩到底）"
                .format(Locale.US, pose.containerRadiusM, session.params.minExpandedRadiusM)
        }
    }

    private fun message(text: String): String {
        feedback = text
        feedbackUntil = System.nanoTime() + 2_500_000_000L
        baseSceneCache.clear()
        return text
    }

    private fun beginWaypoint(): String {
        val selected = session.state.selection ?: return "请先选中结构"
        if (!session.interactionEnabled) return "请等待星图过渡结束"
        val snapshot = routePort.read()
        if (snapshot.run.running || snapshot.warp) return message("请先停止自动驾驶或跃迁")
        val frame = frameOf(selected, session.state)
        val draft = ImmersiveWaypointPlacement.begin(frame, session.params) ?: return message("此层无法创建航点")
        draftOwner = selected.id
        val towardEye = lastEyeM?.let { anchor.localPoint(it.toVec3()) - session.state.panM - frame.centerM }
        val direction = towardEye?.normalized() ?: Vec3(0f, 0f, 1f)
        val lift = if (draft.attachment == com.spacetraveler.starmap.immersive.ImmersiveWaypointAttachment.FREE) 0.04 else 0.0
        waypointDraft = draft.copy(positionM = frame.centerM + direction * (frame.radiusM + lift).toFloat())
        feedbackUntil = 0L
        baseSceneCache.clear()
        return "航点草稿 ${selected.name} · 扳机拖动"
    }

    private fun confirmWaypoint(): String {
        val draft = waypointDraft ?: return "没有航点草稿"
        val selected = session.state.selection?.takeIf { it.id == draftOwner && session.interactionEnabled }
            ?: return message("选中目标已变化，请重新创建")
        val snapshot = routePort.read()
        val attached = if (draft.hostId != null && draft.hostId != selected.id) {
            previewBodies(frameOf(selected, session.state), selectionChildrenOf(selected))
                .firstOrNull { it.id == draft.hostId } ?: return message("目标已变化，请重新定位")
        } else null
        val stop = waypointOf(draft, attached ?: selected, session.state, snapshot.systemId,
            attached ?: frameOf(selected, session.state))
            ?: return message("请展开并选择可导航的结构")
        val reply = routePort.append(stop)
        if (reply.accepted) {
            waypointDraft = null
            dragging = false
            rig?.setSelectedStopId(route.stops.lastOrNull()?.id)
        }
        return message(reply.message)
    }

    private fun selectStop(index: Int): String {
        val stop = route.stopAt(index) ?: return "没有该航点"
        if (lastScene?.route?.nodes?.getOrNull(index)?.stop?.id != stop.id) return "航线已变化，请重新选择"
        rig?.setSelectedStopId(if (rigSelectedStopId() == stop.id) null else stop.id)
        return "航点 ${index + 1} · ${stop.name} · ${stop.coordinatesLabel}"
    }

    private fun routeButton(command: ImmersiveHudLayout.RouteCommand): String {
        val current = route
        val index = current.indexOf(rigSelectedStopId())
        val rows = ImmersiveHudLayout.ROUTE_ROWS
        return when (command) {
            ImmersiveHudLayout.RouteCommand.LOCAL -> {
                val local = routePort.read().localSystem() ?: return "飞船当前不在行星系"
                val hit = ImmersiveSearch.Hit(local, null, local.name, 0)
                if (!session.focusOn(hit)) return "请等待星图过渡结束"
                waypointDraft = null
                structuresKey = ""
                "已聚焦 ${local.name}，展开可选天体"
            }
            ImmersiveHudLayout.RouteCommand.PREV -> selectStop(hudContext().firstStop - rows)
            ImmersiveHudLayout.RouteCommand.NEXT -> selectStop(hudContext().firstStop + rows)
            else -> {
                if (index < 0 || current.inTransit) return "请先停止并选择航点"
                val delta = when (command) {
                    ImmersiveHudLayout.RouteCommand.UP -> -1
                    ImmersiveHudLayout.RouteCommand.DOWN -> 1
                    else -> 0
                }
                if (index + delta !in current.stops.indices) return "已到航线边界"
                val result = routePort.edit(index, delta)
                rig?.setSelectedStopId(route.stopAt(index + delta)?.id)
                baseSceneCache.clear()
                result
            }
        }
    }

    private fun clearRoute(): String {
        waypointDraft = null
        dragging = false
        rig?.setSelectedStopId(null)
        baseSceneCache.clear()
        return routePort.clear()
    }

    private fun deleteSelectedWaypoint(): String {
        val mirror = route
        val index = mirror.indexOf(rigSelectedStopId())
        if (index < 0) return "先选择航点"
        if (!mirror.canDelete(index)) return "正在前往该站，请先停止"
        rig?.setSelectedStopId(null)
        baseSceneCache.clear()
        return routePort.remove(index)
    }

    /**
     * 把整块星图搬到"眼位 + 偏移"（需求验收用：房间里被家具挡住时换一个位置看）。
     *
     * 模拟器没有相机位姿 API（KB C13），换观察角度只能移动内容；这条指令让
     * "挪一下星图 → 再看一眼"变成一次请求，不必改摆位常量重编重装。
     *
     * @param command 相对眼位的偏移（**内容空间**米，−Z 是玩家正前方）
     * @return 一行回执
     */
    private fun placeReply(command: ImmersiveChartCommand.Place): String {
        val eye = lastEyeM ?: return "还没有眼位读数（等一帧再试）"
        val target = Vector3(
            eye.x + command.dxM,
            eye.y + command.dyM,
            eye.z + command.dzM,
        )
        setAnchor(target)
        return "星图中心 → (%.2f, %.2f, %.2f) m（眼位 %+.2f / %+.2f / %+.2f）"
            .format(Locale.US, target.x, target.y, target.z, command.dxM, command.dyM, command.dzM)
    }

    private fun rigSelectedStopId(): String = rig?.selectedStopId ?: ""

    /**
     * 改几何参数（需求第 8 条）：写的是平板设置页同一个 [ImmersiveChartSettings]。
     *
     * 逐项写、每项都过 `sanitized`，因此"边长调小到装不下边界球"会被抬回去，
     * 不会出现非法中间态被下一帧拿去建网格。
     */
    private fun paramsReply(command: ImmersiveChartCommand.Params): String {
        if (command.reset) settings.resetDefaults()
        command.cubeEdgeM?.let { settings.setCubeEdgeM(it) }
        command.boundaryRadiusM?.let { settings.setBoundaryRadiusM(it) }
        command.squeezeDistanceM?.let { settings.setSqueezeDistanceM(it) }
        val now = settings.params
        return "参数 → ${now.describe()}"
    }

    private fun boolReply(label: String, accepted: Boolean): String =
        if (accepted) "$label 完成" else "$label 被拒绝（相位 ${session.state.phase}）"

    /**
     * 「对齐 / 重置」这类**没有相位门槛、只有 no-op** 的动作专用回执（BUG-0263）。
     *
     * 与 [boolReply] 的区别：那边的 `false` 通常确实是相位 / 前置条件不满足；
     * 这两个动作在目标状态上返回 `false` 的含义是「无事可做」，不是「被拒绝」。
     * 压成一个 `false` 会让下一次排查照着回执去改本来正确的状态机。
     *
     * @param label 动作名（「星图对齐」/「重置星图」）
     * @param changed 会话是否真的改了状态
     * @return 三种含义各自可区分的回执
     */
    private fun alignmentReply(label: String, changed: Boolean): String = when {
        changed -> "$label 完成"
        !session.interactionEnabled -> "$label 被拒绝（导航中 / 过渡中，星图不可操作）"
        else -> "$label 无变化（已经处于该状态）"
    }

    /**
     * 指向的**可核对**写法（`chart status` 用）。
     *
     * 模拟器截图拿不到空间层（KB C20），"光标落在哪个按钮上"必须有一条不依赖截图的证据：
     * UV 给出落点，目标名给出它此刻能点什么。
     *
     * @param hit 命中结果；`null` = 没有指向（或指向不在面板上）
     */
    private fun describePointer(hit: ImmersiveHudHit?): String {
        if (hit == null) return "无"
        val target = when (val value = hit.target) {
            null -> "空白"
            is ImmersiveHudLayout.Target.Tab -> "页「${value.tab.displayName}」"
            is ImmersiveHudLayout.Target.Button -> "钮「${value.action.displayName}」"
            is ImmersiveHudLayout.Target.Key -> "键「${value.character}」"
            is ImmersiveHudLayout.Target.Stop -> "航点 ${value.index + 1}"
            is ImmersiveHudLayout.Target.RouteButton -> value.command.label
            is ImmersiveHudLayout.Target.Result -> "结果行 ${value.index}"
        }
        return "u=%.2f v=%.2f %s".format(Locale.US, hit.u, hit.v, target)
    }

    /** 一行状态读数：验收时逐项核对（相位 / 半径 / 选中 / 光点 / 实体）。 */
    private fun statusTextOf(scene: ImmersiveChartScene): String {
        val state = session.state
        val selection = state.selection
        val tier = state.contentTier
        val fog = ImmersiveFog.paletteFor(selection ?: state.container ?: ImmersiveStructure.microwaveBackground(session.params))
        return buildString {
            append("相位=${state.phase} 过渡=${state.transition?.kind ?: "无"}")
            append(" 容器=${state.container?.let { "${it.tier.displayName}「${it.name}」" } ?: "无"}")
            append(" 内容层=${tier.displayName}")
            append(" 可点选=${state.itemTier.displayName}")
            append(" 参数=${state.params.describe()}")
            append(" 选中=${selection?.let { "${it.tier.displayName}「${it.name}」" } ?: "无"}")
            append(" 壳=${scene.shell?.let { "r=%.3f m".format(Locale.US, it.radiusM) } ?: "不画"}")
            append(" 球壳透明=%.2f".format(Locale.US, scene.shell?.opacity ?: scene.selection?.ballOpacity ?: 1f))
            append(" 边界圈=${scene.selection?.let { "r=%.3f m".format(Locale.US, it.ringRadiusM) } ?: "不画"}")
            append(" 光点=${scene.dots.size}")
            append(" 帧缩放=%.2f/%.2f".format(Locale.US, state.containerScale, state.selectionScale))
            append(" 平移=${state.panM.describe()}")
            append(" 挤压=%.3f m".format(Locale.US, state.squeezeProgressM))
            append(" 雾=${fog.inner.describe()}/${fog.outer.describe()} d=%.2f".format(Locale.US, fog.density))
            append(" HUD=${scene.hud?.let { "${it.face} d=%.2f m 倾角=%.0f°".format(Locale.US, it.distanceToPlayerM, ImmersiveHud.TILT_DEGREES) } ?: "不在触发区"}")
            append(" 指向=${describePointer(scene.hudPointer)}")
            append(" 页=${rig?.hudTab} 轮盘=${hudDrag.knob} 滑块=$zoomThumb")
            append(" 航线=${route.stops.size} 站${if (route.inTransit) "（跃迁中）" else ""}")
            state.pose.lock?.let { lock ->
                val center = lock.cell.center + state.panM
                append(" 掐捏格心=(%.4f, %.4f, %.4f)".format(Locale.US, center.x, center.y, center.z))
                append(" 锁定进度=").append((lock.growth * 100).toInt()).append('%')
            }
            append(" 导航中=${state.navigating}")
            append(" | ")
            append(rig?.statusLine() ?: "实体未建")
        }
    }

    private companion object {

        /** 日志前缀。 */
        const val TAG = "IMMERSIVE-CHART"

        /**
         * `chart squeeze` 用的半径倍率（必须 < 1，见 [squeezeReply] 的说明）。
         *
         * 取 0.999：足够小到会进入"已在最小尺度 ⇒ 记挤压进程"那一支，
         * 又足够接近 1，即使半径不在最小值也不会把画面明显缩小。
         */
        const val SQUEEZE_PROBE_FACTOR: Double = 0.999

        /**
         * 缩放滑块的倍率底数：滑块每跨满整个轨道（0→1）对应 `base^exponent` 倍。
         *
         * 取 2 / 2：底端 → 顶端是 ×4，顶端 → 底端是 ×0.25，覆盖常用观测尺度。
         */
        const val ZOOM_SLIDER_BASE: Float = 2f

        /** 缩放滑块的指数（见 [ZOOM_SLIDER_BASE]）。 */
        const val ZOOM_SLIDER_EXPONENT: Float = 2f

        /** 搜索串最大长度：面板只有一行输入框，超出就截断（也防止手滑连点刷爆贴图）。 */
        const val SEARCH_QUERY_MAX_LENGTH: Int = 18
    }
}
