package com.spacetraveler.starmap.adapter

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.StarMapMessage
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.ShipMarkerStyle
import com.spacetraveler.starmap.StarMapControls
import com.spacetraveler.starmap.StarMapSandbox
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.starmap.StarMapTierMarks
import com.spacetraveler.starmap.StarMapView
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
 * @param currentLock 飞行会话当前的目标（星图镜像用）
 * @param virtualBodies 是否允许锁定生成出来的下级目标（「开启虚拟天体」，默认开）。
 *   关闭时星图只锁到**群**这一级：成员星系 / 行星系是生成物，真实数据模式里不存在
 *   （`docs/design/virtual-body-mode.md` §1）。**每次点击现取**，切换开关后立刻生效。
 */
class StarMapSandboxHost(
    context: Context,
    private val scope: CoroutineScope,
    private val applyExternalLock: (WarpTarget?) -> Boolean,
    private val currentLock: () -> WarpTarget?,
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

    /** 场景内容容器；`attachContent` 之后才有。 */
    private var content: SpatialViewContent? = null

    /** 面板实体（`attachments.entity(key)` 取回）；挂载推迟到星表就绪之后。 */
    private var panelEntity: Entity? = null

    /** 沙盘实体组。星表就绪后才建。 */
    private var rig: StarMapRig? = null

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

    /** 上一帧的"是否在途中"，用来只在切换那一帧打日志。 */
    private var lastInTransit: Boolean = false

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
        runCatching {
            panelBackplate?.components?.get(TransformComponent::class.java)
                ?.setPosition(panelPositionM(target))
            consoleArm?.components?.get(TransformComponent::class.java)
                ?.setPosition(consoleArmPositionM(target))
        }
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
        runCatching {
            panelBackplate?.components?.get(TransformComponent::class.java)
                ?.setPosition(panelPositionM(target))
            consoleArm?.components?.get(TransformComponent::class.java)
                ?.setPosition(consoleArmPositionM(target))
        }
        Log.i(TAG, "STARMAP: 沙盘锚点 → (${"%.2f".format(target.x)}, ${"%.2f".format(target.y)}, ${"%.2f".format(target.z)})")
    }

    /** 沙盘当前所在的锚点（Stage 米）：宿主在 dispose 时写回布局记录。 */
    fun placedAnchorStageM(): Vector3 = placedAnchor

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

    /** 每帧推进：先建一件网格，再刷新变换与标记。 */
    fun frame(eyePositionM: Vector3, shipWorldMpcIn: ChartVector?, inTransit: Boolean) {
        shipWorldMpc = shipWorldMpcIn
        val chart = catalog ?: return
        val sceneContent = content ?: return
        ensureRig(sceneContent, chart)
        val rig = rig ?: return
        // 星图的锁定真值在飞行会话：每帧镜像一次，外部锁定/解锁星图都能跟上
        val locked = currentLock()
        val mirrored = controls.mirrorLock(locked)
        if (mirrored !== controls) {
            controls = mirrored
            status = if (mirrored.isLocked) StarMapMessage.Locked(mirrored.lockedName.orEmpty()) else StarMapMessage.MirrorUnlocked
        }
        rig.setRingLocked(controls.isLocked)
        // 层级形态：锁定三层结构时跟着目标走，否则表示"正在看哪一层"（判定见 StarMapTierMarks）
        rig.setTierMarker(StarMapTierMarks.shapeOf(locked?.kind, controls.view.level))
        val marker = shipMarkerOf(
            shipWorldMpc = shipWorldMpc,
            view = controls.view,
            inTransit = inTransit,
            ageSeconds = 0f,
        )
        rig.update(controls.view, marker, eyePositionM)
        if (inTransit != lastInTransit) {
            lastInTransit = inTransit
            Log.i(
                TAG,
                "STARMAP: 飞船标记 -> ${if (inTransit) "红色半透明（途中）" else "绿色线框（停靠）"} " +
                    "位置=${marker.style} 可见=${marker.style != ShipMarkerStyle.HIDDEN}",
            )
        }
    }

    // -------------------------------------------------------------- 面板动作

    /** 「锁定」按钮此刻能不能点（圈里咬住了东西且未锁定）。 */
    fun canLock(): Boolean {
        val chart = catalog ?: return false
        return controls.canLock(chart)
    }

    /** 「定位飞船」按钮能否点（未锁定且知道飞船位置）。 */
    fun canLocateShip(): Boolean = controls.canLocateShip(shipWorldMpc)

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

    /** 「定位飞船」：把焦点移到飞船位置（标记落到瞄准圈里）。 */
    fun locateShip() {
        val next = controls.locateShip(shipWorldMpc)
        if (next === controls) {
            status = controls.notice ?: StarMapMessage.ShipUnknown
            return
        }
        controls = next
        next.notice?.let { status = it }
    }

    /** 「一键复位」：回到开局的可观测宇宙。 */
    fun resetMap() {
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
            runCatching { content?.removeEntity(backplate) }
            runCatching { backplate.destroy() }
                .onFailure { Log.w(TAG, "STARMAP: 面板背板销毁失败 -> ${it.message}") }
        }
        panelBackplate = null
        consoleArm?.let { arm ->
            runCatching { content?.removeEntity(arm) }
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
        return current.debugStatusLine(controls.view, eyePositionM)
    }

    /**
     * `starmap layer <层名> on|off`：单独显隐一层（截图 A/B 用）。
     *
     * @param layer `table` / `ring` / `dots` / `shell` / `ship`
     * @param visible true = 显示
     * @return 一行结果
     */
    fun debugSetLayerVisible(layer: String, visible: Boolean): String {
        val current = rig ?: return "沙盘还没建，不能显隐 $layer"
        val hit = current.debugSetLayerVisible(layer, visible)
        return if (hit) {
            "沙盘层 $layer → ${if (visible) "显示" else "隐藏"}"
        } else {
            "没有这一层「$layer」（支持 table / ring / dots / shell / ship）"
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
        val next = controls.zoom(steps, chart)
        if (next === controls) return
        controls = next
        next.notice?.let { status = it }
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
            rig = created
            placedAnchor = anchor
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
            sceneContent.addEntity(backplate)
            panelBackplate = backplate
            panelAttached = true
            attachConsoleArm(sceneContent)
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
            sceneContent.addEntity(arm)
            consoleArm = arm
            // 记下资源本体：实体只是引用，`dispose()` 必须拿得到才能 close
            consoleArmMesh = mesh
            consoleArmMaterial = material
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

/** 日志标签。 */
private const val TAG = "SpaceTraveler"
