package com.spacetraveler.window.render

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.perfTrace
import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.portal.PortalBackgroundMode
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color3
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.debug.DEBUG_PORTAL_BACKGROUND_PROBE
import com.spacetraveler.lighting.SystemLightModel
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.shape.MeshTriangle3
import com.spacetraveler.window.shape.PlaneTriangle
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.Point3
import com.spacetraveler.window.shape.PortholeSolid
import com.spacetraveler.window.shape.buildFrameBandTriangles
import com.spacetraveler.window.shape.buildPortholeSolid
import com.spacetraveler.window.shape.triangulateSimplePolygon

/**
 * 一扇舷窗在场景里的**整套实体**（窗面 + 实体窗框 + 轮廓线 + 控制点）。
 *
 * ## 静态部分与可换部分
 *
 * 实体**层级结构**建一次就不变：`root`（摆在墙面锚点上）下面挂四类子实体。
 * 编辑期只有两样东西会变：网格顶点（[PortholeSurface.update] / [PortholeSurface.updateSolid]，
 * 原地替换）和材质（状态换色）。**绝不重建实体** —— 实测新建一个网格资源要 0.5 s（ADR-0006 R3），
 * 每拖动一次重建一次会直接卡死。
 *
 * ## 坐标
 *
 * 网格顶点是**相对锚点**的平面坐标（`point − anchor`），`root` 摆到
 * `PlaneFrame.toWorld(anchor)` 并按墙面基向量旋转。这样窗心就是局部原点，
 * 以后要绕窗心旋转也只需要改 `root` 的四元数。
 *
 * `root` 的局部 `+Z` 是墙面法线（指向房间内侧）。窗框是**有厚度的实体**：
 * `z ∈ [0, FRAME_DEPTH_M]`，玻璃凹在框里（[GLASS_RECESS_M]），轮廓线与控制点贴在框的正面上，
 * 所以各层的 `z` 偏移必须按窗框厚度算，不能再像二维版本那样只差几毫米。
 */
class PortholeVisual private constructor(
    /** 这扇舷窗的 id（`PortholeRegistry` 分配的稳定标识）。 */
    val recordId: Long,
    /** 所有子实体的父实体：位置 = 墙面上的锚点，朝向 = 墙面基向量。 */
    val root: Entity,
    private var planeFrame: PlaneFrame,
    /** 真实舷窗的 Portal 世界；虚拟舷窗为 null。 */
    private val portalWorld: Entity?,
    /** 真实舷窗窗面的材质（PortalMaterial 或洋红占位）；虚拟舷窗为 null。 */
    private val realFaceMaterial: Material?,
) {

    /** 窗面：虚拟 = 半透明填充，真实 = Portal。 */
    private var face: PortholeSurface? = null

    /** 边框：按 `style.thickness` 外扩、沿墙面法线挤出成有厚度的实体。 */
    private var band: PortholeSurface? = null

    /** 轮廓细线：只在虚拟状态出现，8 mm 宽。 */
    private var outlineLine: PortholeSurface? = null

    /** 控制点小球实体（控制点变少时隐藏，不销毁）。 */
    private val handleEntities = ArrayList<ModelEntity>()

    /**
     * 控制点小球共用的网格。
     *
     * 一次建好、所有小球复用：建一个网格资源约 0.5 s，每个小球各建一次会让
     * 一扇六边形舷窗的创建时间变成 3 s。
     */
    private var handleMesh: MeshResource? = null

    /** 材质按"键"缓存，避免拖动时每帧新建材质。键是提示色或样式。 */
    private val fillMaterials = HashMap<FillTone, Material>()
    private val outlineMaterials = HashMap<FillTone, Material>()
    internal var returningMeshes: WindowMeshTransfer<MeshResource>? = null

    private var preparing: InitialWindowMeshes<MeshResource>? = null
    private var initial: WindowMeshTransfer<MeshResource>? = null

    /** 只在首装阶段开始准备。即使揭幕已超时，也只轮询原任务，不能同步重建一份。 */
    internal fun awaitInitialMeshes(record: PortholeRecord, staging: Boolean): Boolean {
        if (record.isVirtual) {
            clearInitialMeshes()
            return true
        }
        if (returningMeshes != null || initial != null || face != null || (!staging && preparing == null)) return true
        val request = preparing ?: initialWindowMeshes().also { preparing = it }
        val result = request.poll(record) ?: return false
        preparing = null
        initial = result.onFailure {
            Log.w(TAG_PORTHOLE_RENDER, "WINDOW-PREP: 网格创建失败，恢复按需创建 id=$recordId", it)
        }.getOrNull()
        return true
    }

    internal fun clearInitialMeshes() {
        preparing?.clear()
        preparing = null
        initial?.clear()
        initial = null
    }

    internal fun transferMeshes(destination: WindowMeshTransfer<MeshResource>) {
        face?.transferTo(destination)
        band?.transferTo(destination)
    }

    private val bandMaterials = HashMap<Pair<com.spacetraveler.window.model.FrameColor, Boolean>, Material>()

    /**
     * 本扇窗创建过的**全部材质**（换呈现 / 换样式时会被换出 `ModelComponent`）。
     *
     * ## 为什么要转 global + 自己记账（BUG-0025）
     *
     * 平台在材质**离开** `ModelComponent.materials` 时按所有权释放资源。窗面在
     * "星空 / 玻璃"之间换、边框在换样式时换，被换下的材质就会被关掉；缓存里再拿出来
     * 写入时直接报 `closed ... Material`，窗面永久停在错误的那一种呈现上。
     * 转成 global 后平台不再代管，生命周期跟着本扇窗：`destroy()` 统一关闭。
     */
    private val ownedMaterials = ArrayList<Material>()

    /** 把本类新建的材质登记为 global，返回它自己（便于在 `getOrPut` 里内联）。 */
    private fun own(material: Material): Material {
        runCatching { material.toGlobal() }
            .onFailure {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 舷窗 id=$recordId 材质转 global 失败 -> ${it.message}")
            }
        ownedMaterials += material
        return material
    }

    /** 上一次实际套用的材质键，用来跳过无变化的材质写入。 */
    private var faceMaterialKey: Any? = null
    private var bandMaterialKey: Any? = null
    private var outlineMaterialKey: Any? = null

    /**
     * 真实舷窗**不贴墙**时用的窗面材质（透明玻璃）。
     *
     * 每扇窗各建一份而不是全局共享：「移除 / 挂回 Portal」时材质会被反复写进
     * `ModelComponent.materials`，共用一份会让"这扇窗的开关"波及别的窗
     * （材质写入是逐实体的，但共享实例的状态一旦被平台侧改写就说不清了）。
     */
    private val detachedGlassMaterial: Material by lazy {
        own(FrameMaterialPalette.detachedGlassMaterial())
    }

    /**
     * `PortalMaterial` 不可用时的洋红占位材质（懒建一次）。
     *
     * 以前每次 [faceMaterialFor] 都新建一份：一旦窗面在"占位 / 玻璃"之间来回切，
     * 旧的那份被平台回收，缓存键又认为"已经是占位材质"，同样会卡住。
     */
    private val placeholderFaceMaterial: Material by lazy { own(placeholderMaterial()) }

    /** 窗面当前是"虚拟填充 / 玻璃 / Portal 星空"中的哪一种。 */
    internal enum class FaceMode {
        /** 虚拟舷窗：半透明提示色，不渲染星空。 */
        VIRTUAL,

        /** 真实舷窗但没贴在墙上：只是一块透明玻璃。 */
        DETACHED_GLASS,

        /** 真实舷窗且贴在墙上：Portal 接管，窗内是星空。 */
        UNIVERSE,
    }

    /** 上一次摆放 root 用的锚点；没变就跳过变换计算。 */
    private var lastAnchor: Point2? = null

    /**
     * 抓握拖动时的**位姿覆盖**（Stage 坐标，米 / 单位四元数）；`null` = 按 [planeFrame] 摆放。
     *
     * ## 为什么需要覆盖而不是改记录
     *
     * 玩家抓着外边框拖动时，窗每帧都在动；若每帧写注册表，`PortholeScene.sync` 会走
     * `updateVisual`（重算轮廓 / 边框 / 窗面），单帧成本是毫秒级的，60 Hz 下会直接掉帧。
     * 而"跟手"只是把整棵子树刚体移动 —— 子实体的局部坐标不变，改 `root` 就够。
     *
     * 写覆盖期间 [placeRoot] 不再按锚点摆放；清掉覆盖时把 [lastAnchor] 置空，
     * 下一次 `update` 会按当时的 `frameOf(record)` 重新摆一次。
     */
    private var grabPositionM: Vec3? = null

    /** 抓握拖动时的朝向（`null` = 沿用墙面朝向）。 */
    private var grabRotation: Quat? = null

    /**
     * 眼睛是否在窗面的**房间侧**。
     *
     * 由 `PortholeScene` 每帧按眼位更新（带 2 cm 消抖）。默认 `true`：场景刚建好时玩家
     * 一定在房间里，先按房间侧画，避免首帧闪一下玻璃。
     */
    private var viewedFromRoom = true

    /**
     * 本扇窗的活跃度档位（由 `PortholeScene` 每帧按头朝向判定）。
     *
     * 只有 [WindowActivityTier.DORMANT] 会改呈现：关掉 Portal + 换玻璃，
     * 让平台不必再为看不见的窗渲染一整套世界。默认 [WindowActivityTier.GAZE]
     * （首帧还没判定时按全量画，宁可多画一帧也不要让窗先黑一下）。
     */
    private var activityTier: WindowActivityTier = WindowActivityTier.GAZE

    /**
     * 最近一次用来挑窗面材质的提示色（虚拟态的填充色）。
     *
     * 换侧时要按"形态 + 提示色"重挑材质，所以它必须留到最后一次 [update] 的值；
     * 只靠 `updateFace` 的局部参数在 `setViewedFromRoom` 里拿不到。
     */
    private var lastFaceTone: FillTone? = null

    /** 上一次的窗面形态；只在切换时打日志，避免每帧刷屏。 */
    private var faceMode: FaceMode? = null

    /**
     * 各面当前三角形数（窗面 / 边框带 / 轮廓线）。
     *
     * 只给日志与探针用：`0` 表示该面还没建或已隐藏。判断"这次更新真的换了网格"
     * 靠它，比重新遍历实体树便宜。
     */
    val triangleCounts: Triple<Int, Int, Int>
        get() =
            Triple(
                face?.triangleCount ?: 0,
                band?.triangleCount ?: 0,
                outlineLine?.triangleCount ?: 0,
            )

    /**
     * 按最新记录刷新整扇窗。
     *
     * @param record 该舷窗的逻辑状态（形状、样式、状态、重心）
     */
    // 仅进舱黑场把首次窗面与窗框错开。窗面创建失败、拖动或换墙时走完整更新。
    private var preparedFace: PortholeRecord? = null
    internal val hasPreparedFace: Boolean get() = preparedFace != null

    fun update(record: PortholeRecord, frame: PlaneFrame = planeFrame, faceOnly: Boolean = false) {
        val reuseFace = preparedFace == record && planeFrame == frame && face != null
        preparedFace = null
        if (planeFrame != frame) {
            planeFrame = frame
            lastAnchor = null
        }
        require(record.id == recordId) { "记录 id=${record.id} 与 visual id=$recordId 不一致" }
        val outline = regionOutline(record)
        if (outline.size < 3) {
            // 图元被删光或并集退化：整扇窗隐藏，但资源留着（重建要付 0.5 s）
            hideAll()
            return
        }
        placeRoot(record.anchor)
        val isReal = record.state == PortholeState.REAL
        val tone = FrameMaterialPalette.toneOf(record.state)
        // 窗面落在哪种形态只由**贴墙状态**决定：真实但不贴墙 → 玻璃（看不见星空）。
        // 这条是"舷窗不是显示屏"的硬规则，不能靠"星空太远看不见"之类的观感来凑。
        val mode =
            when {
                !isReal -> FaceMode.VIRTUAL
                record.isAttachedToWall -> FaceMode.UNIVERSE
                else -> FaceMode.DETACHED_GLASS
            }
        if (faceMode != mode) {
            // 形态切换是这条规则唯一的可观测证据（截图只能看个大概）：
            // 贴墙 → 星空；离墙 → 玻璃。留一行日志才能事后确认规则真的生效了。
            Log.i(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 舷窗 id=$recordId 窗面形态 -> ${mode.name}")
            faceMode = mode
        }

        if (!reuseFace) perfTrace("ST/portholeFace") { updateFace(outline, record.anchor, mode, tone) }
        if (faceOnly) {
            preparedFace = record
            if (captureHidden) suppressWindow()
            return
        }
        perfTrace("ST/portholeBand") { updateBand(outline, record.anchor, record.style) }
        perfTrace("ST/portholeOutline") { updateOutlineLine(outline, record.anchor, isReal, tone) }
        perfTrace("ST/portholeHandles") { updateHandles(record, record.anchor, isReal) }
        if (captureHidden) suppressWindow()
    }

    private var captureHidden = false
    private var visibleHandles = 0

    /** Preserve geometry, placement, activity and the shared universe behind the capture dome. */
    fun setCaptureHidden(hidden: Boolean) {
        if (captureHidden == hidden) return
        captureHidden = hidden
        if (hidden) {
            suppressWindow()
        } else {
            face?.takeIf { it.triangleCount > 0 }?.let { applyFacePresentation(it) }
            band?.let { it.setVisible(it.triangleCount > 0) }
            outlineLine?.let { it.setVisible(it.triangleCount > 0) }
            handleEntities.take(visibleHandles).forEach {
                it.components[ModelComponent::class.java]?.isVisible = true
            }
        }
    }

    private fun suppressWindow() {
        face?.let {
            setPortalEnabled(it, false, "全沉浸取证")
            it.setVisible(false)
        }
        band?.setVisible(false)
        outlineLine?.setVisible(false)
        handleEntities.forEach { it.components[ModelComponent::class.java]?.isVisible = false }
    }

    /**
     * 释放全部网格与实体。只在舷窗被删除或场景销毁时调用。
     *
     * ## 顺序：先销毁实体，再关原生资源
     *
     * 窗面 / 边框 / 轮廓线 / 控制点小球都是 [root] 的子实体，它们的网格与材质
     * （`handleMesh` 与 `ownedMaterials` 里的每一项）都被这些实体引用着。
     * 反过来写就是"关掉还在被场景图引用的资源"，与 BUG-0091 / BUG-0092 同一形态；
     * 项目里的正确写法见 `PortholeScene.removeUniverseWorld`。
     *
     * ## 幂等
     *
     * 关完一律置 `null` / `clear()`，重复调用只剩判空。
     */
    fun destroy() {
        clearInitialMeshes()
        // ① 实体先离场：`destroy()` 连同子树一起销毁（窗面 / 边框 / 轮廓线 / 小球）
        runCatching { root.destroy() }
        // ② 网格归还：面 / 边 / 轮廓各一份，小球共用 `handleMesh`
        face?.close()
        band?.close()
        outlineLine?.close()
        face = null
        band = null
        outlineLine = null
        // 兜底：若平台没有连子树一起销毁，上面的 `root.destroy()` 不会覆盖到小球
        handleEntities.forEach { entity -> runCatching { entity.destroy() } }
        handleEntities.clear()
        handleMesh?.let { mesh -> runCatching { mesh.close() } }
        handleMesh = null
        fillMaterials.clear()
        outlineMaterials.clear()
        bandMaterials.clear()
        // ③ 材质最后关：本扇窗自己持有的材质已转 global，平台不再随实体回收，
        // 必须在这里逐个关闭（漏掉就会每次删窗 / 换墙重建漏一份，KB C30）。
        // `realFaceMaterial` 由 `PortholeSpace` 持有，不在这里关。
        ownedMaterials.forEach { material ->
            runCatching { material.close() }
                .onFailure { Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 舷窗 id=$recordId 释放材质失败 -> ${it.message}") }
        }
        ownedMaterials.clear()
        grain?.close()
        grain = null
    }

    /** 把 root 摆到锚点并转向墙面。锚点没变时跳过。 */
    private fun placeRoot(anchor: Point2) {
        val override = grabPositionM
        if (override != null) {
            // 拖动中：整扇窗刚体跟手，局部坐标不变（见 [grabPositionM] 的说明）
            lastAnchor = null
            root.components[TransformComponent::class.java]?.let { transform ->
                transform.setPosition(override.toVector3())
                grabRotation?.let { quaternion -> transform.setQuaternion(quaternion) }
            }
            return
        }
        if (lastAnchor == anchor) return
        lastAnchor = anchor
        root.components[TransformComponent::class.java]?.let { transform ->
            transform.setPosition(planeFrame.toWorld(anchor, ROOT_LIFT_OFF_NORMAL_M).toVector3())
            transform.setQuaternion(planeFrame.rotation)
        }
    }

    /**
     * 拖动中的位姿覆盖（用户 2026-12-07：外边框自锁定抓握取下后跟随手部移动）。
     *
     * @param positionM 窗心（Stage 米）；`null` = 清掉覆盖，回到按墙面锚点摆放
     * @param rotation 窗面朝向（单位四元数）；`null` = 沿用墙面朝向
     */
    fun setGrabPose(positionM: Vec3?, rotation: Quat?) {
        grabPositionM = positionM
        grabRotation = rotation
        if (positionM == null) {
            // 清掉覆盖：下一次 update 必须重新按锚点摆（否则窗停在最后的手位）
            lastAnchor = null
            return
        }
        root.components[TransformComponent::class.java]?.let { transform ->
            transform.setPosition(positionM.toVector3())
            rotation?.let { quaternion -> transform.setQuaternion(quaternion) }
        }
    }

    /**
     * 窗面：虚拟用半透明填充，真实按贴墙状态用玻璃或 Portal。
     *
     * 三种形态共用**同一块网格**（`PortholeSurface` 原地换顶点），只换材质与 Portal 的挂载：
     * 每次状态切换都重建网格要付 0.5 s（ADR-0006 R3），贴墙 / 离墙会肉眼可见地卡一下。
     *
     * @param mode 窗面形态（虚拟 / 玻璃 / Portal）
     */
    private fun updateFace(outline: List<Point2>, anchor: Point2, mode: FaceMode, tone: FillTone) {
        val triangles = perfTrace("ST/windowTriangulate") { localWindowFace(outline, anchor) }
        if (triangles.isEmpty()) {
            face?.hide()
            lastFaceTone = null
            faceMaterialKey = null
            return
        }
        lastFaceTone = tone
        var surface = face
        if (surface == null) {
            surface =
                PortholeSurface.createOrNull(
                    parent = root,
                    name = "PortholeFace_$recordId",
                    returning = initial ?: returningMeshes,
                    triangles = triangles,
                    material = faceMaterialFor(mode, tone),
                    localPositionM = Vector3(0f, 0f, FACE_OFFSET_M),
                ) ?: return
            face = surface
            // 创建时已经上传本次三角形和包围盒，首帧只需恢复可见性。
            surface.setVisible(true)
        } else {
            surface.update(triangles)
        }
        // 形态不是"贴墙星空"时先关掉 Portal（离墙后窗内不允许再看到星空）；
        // 贴墙时的开 / 关由 `applyFacePresentation` 按观察侧决定。
        if (mode != FaceMode.UNIVERSE) setPortalEnabled(surface, enabled = false, reason = "已离墙")
        applyFacePresentation(surface)
    }

    /**
     * 窗面在本形态 / 本观察侧 / 本活跃度下该用的材质。
     *
     * 真实贴墙的窗在**背面**或**休眠档**要换成离墙玻璃用的那份材质：Portal 摘掉之后，
     * 留在窗面上的 `PortalMaterial` 仍会画出一块不透明的黑底（BUG-0024 的根因 B）。
     *
     * @param mode 窗面形态
     * @param tone 虚拟态的提示色
     * @param activityDormant 是否按休眠档呈现（`true` = 不画星空，退回玻璃）
     */
    private fun faceMaterialFor(
        mode: FaceMode,
        tone: FillTone,
        activityDormant: Boolean = activityTier == WindowActivityTier.DORMANT,
    ): Material =
        when (mode) {
            FaceMode.VIRTUAL -> fillMaterials.getOrPut(tone) { own(FrameMaterialPalette.fillMaterial(tone)) }
            FaceMode.DETACHED_GLASS -> detachedGlassMaterial
            FaceMode.UNIVERSE ->
                if (viewedFromRoom && !activityDormant) {
                    realFaceMaterial ?: placeholderFaceMaterial
                } else {
                    detachedGlassMaterial
                }
        }


    /** 给窗面挂上 Portal（同一个组件实例一直留着，之后只切换 `enable` 开关）。 */
    @OptIn(ExperimentalSpatialApi::class)
    private fun attachPortal(surface: PortholeSurface) {
        val world = portalWorld
        if (world == null) {
            Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 真实舷窗缺少 Portal 世界 id=$recordId")
            return
        }
        if (surface.entity.components[PortalComponent::class.java] != null) return
        val component = PortalComponent(world)
        // S0 探针 C（判远平面）：把窗内清屏色改成纯洋红。
        // "窗内什么都没有"时看到的就是这个颜色；背景星球的远平面若小于 60 km，
        // 整颗球会被裁掉，窗区就只剩洋红 —— 用颜色掩膜数像素即可判定，不依赖肉眼看图。
        if (DEBUG_PORTAL_BACKGROUND_PROBE) {
            runCatching {
                component.panelColor = Color3(PROBE_BACKGROUND_RED, PROBE_BACKGROUND_GREEN, PROBE_BACKGROUND_BLUE)
                component.backgroundMode = PortalBackgroundMode.SOLID_COLOR
            }.onFailure {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: [S0] 清屏色设置失败 -> ${it.message}")
            }
            Log.i(
                TAG_PORTHOLE_RENDER,
                "PORTHOLE-RENDER: [S0] 窗内清屏色=洋红 mode=${component.backgroundMode} id=$recordId",
            )
        }
        // **裁剪必须关掉**（BUG-0056，2026-11-07 模拟器 A/B 实测）。
        //
        // 平台默认 `allowClipping = true` 会在窗面上放一块裁剪平面，把 Portal 世界里的
        // **近场内容整层剔掉**：星尘（0.8–8.5 m）、摆在窗外的探针球全部不画，
        // 只剩 10 m 天球 ⇒ 窗外看起来"完全静止、没有星尘轨迹"。
        // 水平朝向的窗（朝下的地板窗 id=6、朝上的天花板窗）最直观，连 1.5 m 外的球都不出现。
        //
        // 判据（`DEBUG_STAR_DUST_RED_PROBE` 把星尘材质固定纯红，飞行档 `tier jump_system`+`lever 1`）：
        // | 设置 | 整帧红像素 | 底窗区 (1030,1380)-(1550,1660) 红像素 |
        // | --- | --- | --- |
        // | 裁剪=开（默认） | **0** | **0** |
        // | 裁剪=关 | **35,716** | 591（该框大部分是舱壁，不是窗） |
        // 关裁剪之后前风挡的逐像素差落在两帧噪声地板内（0.494 / 1,587 px vs 0.527 / 1,839 px），
        // 没有引入任何可见副作用。
        //
        // 关掉它不会把舱壁 / 房间透进窗内：Portal 渲染的是**另一个世界**
        // （`PortholeScene` 里 `universe.createWorldAt(...)` 建的那份），里面只有天球、
        // 天体与星尘，舱壁在 Stage 世界里、根本不进这条管线；真实房间也不渲染（KB C42）。
        // 所以这块裁剪平面唯一的作用就是"误裁窗外的宇宙内容"，没有需要它挡的东西。
        runCatching { component.allowClipping = false }
            .onFailure {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 关闭裁剪失败 id=$recordId -> ${it.message}")
            }
        runCatching { surface.entity.components.set(component) }
            .onFailure {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: PortalComponent 挂载失败 id=$recordId -> ${it.message}")
            }
    }

    /**
     * 开 / 关窗面上的 Portal，让它渲染星空或退回成一块普通网格。
     *
     * ## 为什么用 `enable` 而不是摘组件（2026-11-04 第二次修正）
     *
     * 上一版在背面 `components.remove(PortalComponent::class.java)`。`javap` 核过
     * `PortalComponent` 的真实 API：它自带 `enable` 开关
     * （`getEnable/setEnable`，与 `doubleSide` / `allowClipping` 并列）。
     * 摘组件要靠渲染侧重建节点才生效，而 `enable` 是**明确给"同一扇窗开关 Portal"用**的，
     * 语义清楚、可逆，也不会因反复挂 / 摘而在渲染池里留下半失效的节点。
     *
     * 关掉 Portal 之后窗面会按自己的材质画：所以调用方必须同时把材质换成透明玻璃
     * （[faceMaterialFor] 的 `DETACHED_GLASS` 分支）—— 否则留下的 `PortalMaterial`
     * 仍然会画出一块不透明的黑底（BUG-0024 的根因 B）。
     *
     * @param enabled `true` = 窗内渲染星空；`false` = 摘掉星空呈现
     * @param reason 日志里说明为什么开关（`房间侧` / `眼睛在背面` / `已离墙`）
     */
    private fun setPortalEnabled(surface: PortholeSurface, enabled: Boolean, reason: String) {
        val component = surface.entity.components[PortalComponent::class.java]
        if (enabled) {
            if (component == null) {
                attachPortal(surface)
                return
            }
            if (component.enable) return
            runCatching { component.enable = true }
                .onSuccess {
                    Log.i(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 舷窗 id=$recordId $reason，Portal 已开启")
                }
                .onFailure {
                    Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: Portal 开启失败 id=$recordId -> ${it.message}")
                }
            return
        }
        if (component == null) return
        if (!component.enable) return
        runCatching { component.enable = false }
            .onSuccess {
                Log.i(
                    TAG_PORTHOLE_RENDER,
                    "PORTHOLE-RENDER: 舷窗 id=$recordId $reason，Portal 已关闭，窗面切换为玻璃",
                )
            }
            .onFailure {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: Portal 关闭失败 id=$recordId -> ${it.message}")
            }
    }

    /**
     * 更新"眼睛在窗面哪一侧"，并让窗面按这一侧换成"星空 / 透明玻璃"。
     *
     * ## 为什么需要它（2026-11-04 负责人反馈）
     *
     * 舷窗贴墙且是 Portal 时，从**房间外**看它的背面是**一块黑片**：Portal 的
     * `doubleSide` 默认 `false`（官方《渲染 Portal》：`false` = 从背面看不到 Portal 与内部世界），
     * 于是背面剩下的就是窗面那张网格按 `PortalMaterial` 画出来的黑底 —— 既不是星空也不是玻璃。
     *
     * 需求是"从背面看应该是透明玻璃、能看见房间"。做法是**同一块面换呈现**：
     * 房间侧 = Portal 星空；背面 = 关掉 Portal（`enable = false`）+ 换成离墙玻璃材质。
     * 不隐藏窗面（隐藏挡不住 Portal，见 [setPortalEnabled]），也不开 `doubleSide`
     * （那会从背面看到同一个宇宙，与需求相反）。
     *
     * @param fromRoom `true` = 眼睛在房间侧（窗面法线一侧）
     */
    fun setViewedFromRoom(fromRoom: Boolean) {
        if (viewedFromRoom == fromRoom) return
        viewedFromRoom = fromRoom
        val surface = face
        Log.i(
            TAG_PORTHOLE_RENDER,
            "PORTHOLE-RENDER: 舷窗 id=$recordId 视线侧=${if (fromRoom) "房间" else "背面"}" +
                "（窗面=${if (fromRoom) "Portal 星空" else "透明玻璃"}）",
        )
        if (surface != null) applyFacePresentation(surface)
    }

    /** 当前眼睛所在的侧（`true` = 房间侧）；调试读数用。 */
    val isViewedFromRoom: Boolean get() = viewedFromRoom

    /** 本扇窗的活跃度档位；调试读数用。 */
    val activityTierValue: WindowActivityTier get() = activityTier

    /**
     * 设置本扇窗的活跃度档位（`PortholeScene` 每帧判定后调用）。
     *
     * ## 为什么只在档位变化时写 ECS
     *
     * 档位每帧都会算，但真正要改的只有"进出 [WindowActivityTier.DORMANT]"那两帧：
     * 关 Portal 会换材质、摘渲染节点。每帧重复写等于把省下来的成本又花回去。
     *
     * ## 休眠档为什么也要换成玻璃材质
     *
     * Portal 关掉之后，窗面上残留的 `PortalMaterial` 仍会画出一块不透明的黑底
     * （BUG-0024 的根因 B）。休眠窗虽在视野外，但既然要"关"，就必须和背面同一套呈现，
     * 否则玩家在阈值附近来回看时会瞥见一块黑片。
     *
     * @param tier 本帧档位；与当前相同时直接返回
     */
    fun setActivityTier(tier: WindowActivityTier) {
        if (activityTier == tier) return
        val previous = activityTier
        activityTier = tier
        Log.i(
            TAG_PORTHOLE_RENDER,
            "PORTHOLE-RENDER: 舷窗 id=$recordId 活跃度 $previous -> $tier" +
                if (tier == WindowActivityTier.DORMANT) "（关 Portal，窗面切玻璃）" else "（恢复渲染）",
        )
        if (faceMode == FaceMode.UNIVERSE) face?.let { applyFacePresentation(it) }
    }

    /**
     * 窗面当前的**实际**呈现（调试读数用，回读 ECS 而不是回显本类的意图）。
     *
     * `porthole side` 用它证明"背面真的把 Portal 摘了、材质真的换成玻璃了"——
     * 上一版就是因为只查了本类的布尔值，ECS 里 Portal 还挂着却看不出来。
     */
    val facePresentationText: String
        get() {
            val surface = face ?: return "无窗面"
            val components = surface.entity.components
            val visible = components[ModelComponent::class.java]?.isVisible == true
            val portal = components[PortalComponent::class.java]
            val portalText =
                when {
                    portal == null -> "未挂"
                    portal.enable -> "开"
                    else -> "关"
                }
            return "面=${faceModeLabel} 面可见=$visible Portal=$portalText " +
                "侧=${if (viewedFromRoom) "房间" else "背面"}"
        }

    /**
     * 窗面**当前实际**是哪种呈现（`星空` / `玻璃` / `虚拟`）。
     *
     * 与观察侧分开报：离墙的真实舷窗永远是玻璃（没有 Portal 世界），
     * 它的"侧"仍会随眼位变化，但用"侧"去猜呈现会把它说成"Portal 星空"（BUG-0025 排查时踩到）。
     */
    val faceModeLabel: String
        get() =
            when (faceMode) {
                // 贴在墙上、但眼睛在背面（或休眠档）时，窗面**实际**换成了玻璃
                FaceMode.UNIVERSE ->
                    if (viewedFromRoom && activityTier != WindowActivityTier.DORMANT) "星空" else "玻璃"
                FaceMode.DETACHED_GLASS -> "玻璃"
                FaceMode.VIRTUAL -> "虚拟"
                null -> "未知"
            }

    /**
     * 按 [faceMode] / [viewedFromRoom] / 活跃度把窗面刷成该有的样子：材质 + Portal 挂载。
     *
     * 每扇窗只有换侧 / 换形态 / 进出休眠档时才会走到这里，所以这里写 ECS 不做节流。
     */
    private fun applyFacePresentation(surface: PortholeSurface) {
        if (captureHidden) {
            setPortalEnabled(surface, false, "全沉浸取证")
            surface.setVisible(false)
            return
        }
        val mode = faceMode ?: return
        val tone = lastFaceTone ?: return
        val dormant = activityTier == WindowActivityTier.DORMANT
        surface.setVisible(true)
        val key = faceMaterialKeyFor(mode, viewedFromRoom, tone, activityDormant = dormant)
        if (faceMaterialKey != key) {
            // 先写材质、写成功才记账。反过来（先记账）一旦写入失败，缓存键已经变成
            // "已经是这份材质"，之后每次换侧都会跳过写入 —— 窗面永久停在玻璃上，
            // 直到这扇窗被重建（BUG-0025 的第二个根因）。
            if (surface.setMaterial(faceMaterialFor(mode, tone, activityDormant = dormant))) {
                faceMaterialKey = key
            } else {
                // 不提前 return：Portal 的开关与材质是两回事，能开就开；
                // 键不更新，下一次 applyFacePresentation 会再试一次换材质。
                Log.w(
                    TAG_PORTHOLE_RENDER,
                    "PORTHOLE-RENDER: 舷窗 id=$recordId 换回 $key 失败，保留旧键以便重试" +
                        "（PortalMaterial 可能已被平台释放，见 BUG-0025）",
                )
            }
        }
        if (mode == FaceMode.UNIVERSE && viewedFromRoom && !dormant) {
            setPortalEnabled(surface, enabled = true, reason = "眼睛在房间侧")
        } else {
            setPortalEnabled(
                surface,
                enabled = false,
                reason =
                    when {
                        mode != FaceMode.UNIVERSE -> "已离墙"
                        dormant -> "休眠档（视锥外）"
                        else -> "眼睛在背面"
                    },
            )
        }
    }

    /**
     * 窗框：外扩一圈再沿墙法线挤出成**实体**（前环面 + 外壁 + 内壁 + 后环面）。
     *
     * 只做一圈平面三角形是没厚度的薄片，从侧面看边框会"消失"（负责人 2026-10-31 反馈）。
     * 挤出后玻璃凹在框里，才有"镶嵌在墙上的玻璃"的观感。
     */
    private var grain: com.pico.spatial.core.ecs.resource.TextureResource? = null

    /** 回舱已暂存窗框时可在建树帧准备材质，避免在下一帧排到天体上传之后。材质仍由本窗独占。 */
    internal fun prepareBandMaterial(record: PortholeRecord): Boolean {
        val returning = returningMeshes?.contains("PortholeBand_$recordId") == true
        if ((!returning && (preparedFace != record || face == null)) ||
            bandMaterials.containsKey(record.style.color to managed)
        ) {
            return false
        }
        perfTrace("ST/windowBandMaterial") { bandMaterial(record.style) }
        return true
    }

    private fun bandMaterial(style: PortholeStyle): Material =
        bandMaterials.getOrPut(style.color to managed) {
            val wood = style.color == com.spacetraveler.window.model.FrameColor.OAK ||
                style.color == com.spacetraveler.window.model.FrameColor.WALNUT
            if (wood && grain == null) grain = runCatching { FrameMaterialPalette.woodGrain() }.getOrNull()
            own(FrameMaterialPalette.frameMaterial(style, grain.takeIf { wood }, selected = managed))
        }.also { litBand = if (managed) null else it as? PhysicallyBasedMaterial }

    private var litBand: PhysicallyBasedMaterial? = null
    private var spillMaterial: PhysicallyBasedMaterial? = null
    private var spillRed = 0f
    private var spillGreen = 0f
    private var spillBlue = 0f

    /** 复用窗框材质。颜色逐通道限频，离墙、背光和关灯时精确回到框的原始自发光。 */
    internal fun updateStarlight(toStar: Vec3?, red: Float, green: Float, blue: Float, intensity: Float) {
        val material = litBand
        if (material !== spillMaterial && spillMaterial != null) {
            spillMaterial?.setEmissiveColor(Color4(FRAME_EMISSIVE, FRAME_EMISSIVE, FRAME_EMISSIVE, 1f))
            spillMaterial = null
        }
        if (material == null || band == null) return
        val amount = if (faceMode == FaceMode.UNIVERSE && viewedFromRoom && !captureHidden &&
            activityTier != WindowActivityTier.DORMANT && grabPositionM == null
        ) SystemLightModel.windowSpill(planeFrame.normalAxis, toStar, intensity) else 0f
        val r = amount * red
        val g = amount * green
        val b = amount * blue
        if (amount == 0f && spillMaterial == null) return
        if (spillMaterial === material && amount > 0f &&
            maxOf(kotlin.math.abs(r - spillRed), kotlin.math.abs(g - spillGreen), kotlin.math.abs(b - spillBlue)) < 0.004f
        ) return
        material.setEmissiveColor(Color4(FRAME_EMISSIVE + r, FRAME_EMISSIVE + g, FRAME_EMISSIVE + b, 1f))
        spillMaterial = material.takeIf { amount > 0f }
        spillRed = r
        spillGreen = g
        spillBlue = b
    }

    private var managed = false
    private var currentStyle: PortholeStyle? = null

    fun setManaged(value: Boolean) {
        if (managed == value) return
        managed = value
        val style = currentStyle ?: return
        val surface = band ?: return
        if (surface.setMaterial(bandMaterial(style))) bandMaterialKey = style to managed
    }

    private fun updateBand(outline: List<Point2>, anchor: Point2, style: PortholeStyle) {
        val solid = perfTrace("ST/windowSolid") { windowSolid(outline, style) }
        face?.entity?.components?.get(TransformComponent::class.java)?.setPosition(Vector3(0f, 0f, solid.glassZ))
        val triangles = localWindowBand(solid, anchor)
        if (triangles.isEmpty()) {
            band?.hide()
            return
        }
        currentStyle = style
        val material = perfTrace("ST/windowBandMaterial") { bandMaterial(style) }
        var surface = band
        if (surface == null) {
            surface =
                PortholeSurface.createSolidOrNull(
                    parent = root,
                    name = "PortholeBand_$recordId",
                    returning = initial ?: returningMeshes,
                    triangles = triangles,
                    material = material,
                    localPositionM = Vector3(0f, 0f, BAND_OFFSET_M),
                ) ?: return
            band = surface
            surface.setVisible(true)
        } else {
            surface.updateSolid(triangles)
        }
        if (bandMaterialKey != (style to managed)) {
            bandMaterialKey = style to managed
            surface.setMaterial(material)
        }
    }

    /** 轮廓细线：虚拟状态画出来，提示"这条边就是窗面边界"。 */
    private fun updateOutlineLine(outline: List<Point2>, anchor: Point2, isReal: Boolean, tone: FillTone) {
        if (isReal) {
            outlineLine?.hide()
            return
        }
        val triangles = relativeTo(buildFrameBandTriangles(outline, OUTLINE_LINE_WIDTH_M), anchor)
        if (triangles.isEmpty()) {
            outlineLine?.hide()
            return
        }
        val material = outlineMaterials.getOrPut(tone) { own(FrameMaterialPalette.outlineMaterial(tone)) }
        var surface = outlineLine
        if (surface == null) {
            surface =
                PortholeSurface.createOrNull(
                    parent = root,
                    name = "PortholeOutline_$recordId",
                    triangles = triangles,
                    material = material,
                    localPositionM = Vector3(0f, 0f, OUTLINE_OFFSET_M),
                ) ?: return
            outlineLine = surface
            surface.setVisible(true)
        } else {
            surface.update(triangles)
        }
        if (outlineMaterialKey != tone) {
            outlineMaterialKey = tone
            surface.setMaterial(material)
        }
    }

    /** 控制点小球：只画"真能拖"的点，编辑态才有。 */
    private fun updateHandles(record: PortholeRecord, anchor: Point2, isReal: Boolean) {
        visibleHandles = 0
        if (isReal || record.state != PortholeState.EDITING) {
            handleEntities.forEach { entity -> entity.components[ModelComponent::class.java]?.isVisible = false }
            return
        }
        val points = record.shapes.flatMap { shape -> shape.controlPoints.map { point -> point - anchor } }
        if (points.isEmpty()) return
        val mesh =
            handleMesh
                ?: runCatching { MeshResource.createSphere(HANDLE_RADIUS_M) }
                    .onFailure { Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: 控制点网格创建失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return
        handleMesh = mesh
        ensureHandleEntities(points.size, mesh)
        visibleHandles = points.size
        for ((index, entity) in handleEntities.withIndex()) {
            val model = entity.components[ModelComponent::class.java]
            if (index >= points.size) {
                model?.isVisible = false
                continue
            }
            model?.isVisible = true
            entity.components[TransformComponent::class.java]
                ?.setPosition(Vector3(points[index].x, points[index].y, HANDLE_OFFSET_M))
        }
    }

    /** 控制点实体不够时补建。材质也在这里建一次（所有小球共用）。 */
    private fun ensureHandleEntities(needed: Int, mesh: MeshResource) {
        if (handleEntities.size >= needed) return
        val material = FrameMaterialPalette.handleMaterial()
        while (handleEntities.size < needed) {
            val entity =
                ModelEntity(mesh = mesh, material = material).apply {
                    setName("PortholeHandle_${recordId}_${handleEntities.size}")
                }
            root.addChild(entity)
            handleEntities += entity
        }
    }

    /** 隐藏所有可换形状的面（几何为空时用）。 */
    private fun hideAll() {
        visibleHandles = 0
        face?.hide()
        band?.hide()
        outlineLine?.hide()
        handleEntities.forEach { entity -> entity.components[ModelComponent::class.java]?.isVisible = false }
    }

    companion object {

        /**
         * 建一扇舷窗的实体树并落到场景里。
         *
         * 只建 `root`；其余子实体在第一次 [update] 拿到有效轮廓时才懒创建
         * （建网格约 0.5 s，不给"暂时没形状"的舷窗白付这笔钱）。
         *
         * @param content `SpatialView` 的内容容器
         * @param planeFrame 舷窗所在墙面的坐标系
         * @param portalWorld 真实舷窗的 Portal 世界；虚拟舷窗传 null
         * @param realFaceMaterial 真实舷窗窗面材质（PortalMaterial 或占位）；虚拟舷窗传 null
         */
        fun create(
            content: SpatialViewContent,
            recordId: Long,
            planeFrame: PlaneFrame,
            portalWorld: Entity? = null,
            realFaceMaterial: Material? = null,
        ): PortholeVisual {
            val root = Entity().apply { setName("Porthole_$recordId") }
            content.addRoomEntity(root)
            return PortholeVisual(
                recordId = recordId,
                root = root,
                planeFrame = planeFrame,
                portalWorld = portalWorld,
                realFaceMaterial = realFaceMaterial,
            )
        }
    }
}

/**
 * 窗面在当前形态 / 观察侧下该用的**材质键**：键不变就不写 ECS（换材质要过一次渲染侧）。
 *
 * ## 为什么抽成顶层纯函数
 *
 * 这条映射决定"房间侧是 Portal 星空、背面是玻璃"。如果两种呈现算出**同一个键**，
 * 缓存就会跳过换材质 —— 玩家从背面转回房间时窗面永远停在玻璃上（BUG-0025 的形态之一）。
 * 它不碰 SDK，所以可以在 JVM 里直接钉死（见 `PortholeFaceMaterialKeyTest`）。
 *
 * @param mode 窗面形态（虚拟 / 离墙玻璃 / 贴墙）
 * @param viewedFromRoom 眼睛是否在房间侧（只对 [PortholeVisual.FaceMode.UNIVERSE] 有意义）
 * @param tone 虚拟态的提示色（只有虚拟态用作键）
 * @param activityDormant 是否处于休眠档（`true` = 不画星空，与背面同样退回玻璃）
 * @return 材质缓存的键：相同键 = 已经是对的材质，无需再写
 */
internal fun faceMaterialKeyFor(
    mode: PortholeVisual.FaceMode,
    viewedFromRoom: Boolean,
    tone: FillTone,
    activityDormant: Boolean = false,
): Any =
    when (mode) {
        PortholeVisual.FaceMode.VIRTUAL -> tone
        PortholeVisual.FaceMode.DETACHED_GLASS -> DETACHED_GLASS_MATERIAL_KEY
        PortholeVisual.FaceMode.UNIVERSE ->
            if (viewedFromRoom && !activityDormant) {
                REAL_FACE_MATERIAL_KEY
            } else {
                DETACHED_GLASS_MATERIAL_KEY
            }
    }

/** 真实舷窗窗面材质在缓存里的键（只有一种，用固定字符串即可）。 */
private const val REAL_FACE_MATERIAL_KEY = "real-portal-face"

/** 离墙后的玻璃窗面在缓存里的键。 */
private const val DETACHED_GLASS_MATERIAL_KEY = "detached-glass-face"

/** 准备与装配共用同一套局部几何，复用时逐三角形核对。 */
internal fun localWindowFace(outline: List<Point2>, anchor: Point2): List<PlaneTriangle> =
    relativeTo(triangulateSimplePolygon(outline), anchor)

internal fun windowSolid(outline: List<Point2>, style: PortholeStyle): PortholeSolid =
    buildPortholeSolid(
        outline = outline,
        bandWidthM = style.thickness.bandWidthM,
        depthM = FRAME_DEPTH_M,
        glassInsetM = GLASS_RECESS_M,
        profile = style.profile,
    )

internal fun localWindowBand(solid: PortholeSolid, anchor: Point2): List<MeshTriangle3> =
    relativeToSolid(solid.frame, anchor)

/** 平面坐标 → 相对锚点的局部坐标（米）。 */
private fun relativeTo(triangles: List<PlaneTriangle>, anchor: Point2): List<PlaneTriangle> =
    triangles.map { triangle ->
        PlaneTriangle(
            triangle.first - anchor,
            triangle.second - anchor,
            triangle.third - anchor,
        )
    }

/**
 * 实体三角形 → 相对锚点的局部坐标（米）。
 *
 * 只平移 `x/y`：`z` 是沿墙面法线的厚度坐标，与锚点在墙面内的位置无关。
 */
private fun relativeToSolid(triangles: List<MeshTriangle3>, anchor: Point2): List<MeshTriangle3> =
    triangles.map { triangle ->
        MeshTriangle3(
            triangle.first.relativeTo(anchor),
            triangle.second.relativeTo(anchor),
            triangle.third.relativeTo(anchor),
        )
    }

/** 三维点减去锚点的平面分量（米）；`z` 不变。 */
private fun Point3.relativeTo(anchor: Point2): Point3 = Point3(x - anchor.x, y - anchor.y, z)

/** 真实舷窗窗面的占位材质：洋红。看到它就是"PortalMaterial 没建出来"。 */
private fun placeholderMaterial(): Material =
    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4(PORTAL_PLACEHOLDER_R, PORTAL_PLACEHOLDER_G, PORTAL_PLACEHOLDER_B, 1f))
        setApplyToneMapping(false)
    }

/**
 * 整个 root 沿法线往房间里推的距离（米）：2 mm，避开墙面网格的深度冲突。
 *
 * **与毫米档的"薄壳让位"无关**：那是行星地表（眼距几十米、深度量子毫米级）的规则，
 * 由 `MillimeterTier.placementFor` 给；这里是 Room 容器内的墙（眼距 ≤ 2.5 m、量子 < 1 µm）。
 * 见 `docs/design/millimeter-tier.md` §4.4。
 */
private const val ROOT_LIFT_OFF_NORMAL_M = 0.002f

/**
 * 窗框厚度（米）：沿墙面法线从墙面往房间里挤出。
 *
 * 40 mm 是一个窗框型材的可见厚度：侧看能明显看出框有厚度，
 * 又不会像 50 mm 的"盒子"那样把边框做成一块砖（旧的矩形窗框是 50 mm，观感偏厚）。
 */
private const val FRAME_DEPTH_M = 0.04f

/**
 * 玻璃从窗框正面往里凹的深度（米）。
 *
 * 12 mm：留出一圈内壁，侧看有"玻璃嵌在框里"的层次；再深（>20 mm）内壁会明显挡掉
 * 斜看时的窗外视野，窗会像一个小隧道。
 */
private const val GLASS_RECESS_M = 0.012f

/** 窗面（玻璃）相对 root 的 `z` 偏移（米）：凹在窗框里。 */
private const val FACE_OFFSET_M = FRAME_DEPTH_M - GLASS_RECESS_M

/** 窗框实体相对 root 的 `z` 偏移（米）：后环面贴在最底层。 */
private const val BAND_OFFSET_M = 0f

/** 轮廓细线相对 root 的 `z` 偏移（米）：贴在窗框**正面**上，否则会被实体框埋住。 */
private const val OUTLINE_OFFSET_M = FRAME_DEPTH_M + 0.001f

/** 控制点小球相对 root 的 `z` 偏移（米）：比窗框正面再高 8 mm，保证球不被框挡住。 */
private const val HANDLE_OFFSET_M = FRAME_DEPTH_M + 0.008f

/** 控制点小球半径（米）。 */
private const val HANDLE_RADIUS_M = 0.012f

/** 轮廓细线宽度（米）：8 mm，设计值（`porthole-editor.md` §7.2）。 */
private const val OUTLINE_LINE_WIDTH_M = 0.008f

/** PortalMaterial 缺失时的占位色（洋红，便于一眼辨认）。 */
private const val PORTAL_PLACEHOLDER_R = 1.0f
private const val PORTAL_PLACEHOLDER_G = 0.0f
private const val PORTAL_PLACEHOLDER_B = 1.0f

/**
 * S0 探针用的 Portal **清屏色**（纯洋红）。
 *
 * 为什么单独一组而不复用 [PORTAL_PLACEHOLDER_R]：占位色表达的是"材质没拿到"，
 * 清屏色表达的是"窗内几何被裁光"。两者会被同一段代码读到，混用之后改一个会误伤另一个。
 *
 * 纯洋红 (1,0,1) 的判据性：自然画面（星空 / 房间）里红蓝同时拉满、绿接近 0 的像素基本不存在，
 * 所以掩膜统计不会把房间墙误判成清屏色。
 */
private const val PROBE_BACKGROUND_RED = 1.0f
private const val PROBE_BACKGROUND_GREEN = 0.0f
private const val PROBE_BACKGROUND_BLUE = 1.0f
