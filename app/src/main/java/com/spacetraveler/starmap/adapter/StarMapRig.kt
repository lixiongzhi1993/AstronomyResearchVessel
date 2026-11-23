package com.spacetraveler.starmap.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartRotation
import com.spacetraveler.starmap.ChartTracerVolume
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.StarMapDotSprite
import com.spacetraveler.starmap.StarMapFogSprite
import com.spacetraveler.starmap.GpuVolumeFogShader
import com.spacetraveler.starmap.StarMapVolumeFog
import com.spacetraveler.starmap.StarMapFillSample
import com.spacetraveler.starmap.StarMapObservableFill
import com.spacetraveler.starmap.RadarFaceStyle
import com.spacetraveler.starmap.ShipMarker
import com.spacetraveler.starmap.ShipMarkerStyle
import com.spacetraveler.starmap.StarMapCloud
import com.spacetraveler.starmap.StarMapBuildPacer
import com.spacetraveler.starmap.StarMapMeshUpload
import com.spacetraveler.starmap.nextStarMapMeshUpload
import com.spacetraveler.starmap.StarMapLevel
import com.spacetraveler.starmap.StarMapLockReader
import com.spacetraveler.starmap.StarMapMaterialLatch
import com.spacetraveler.starmap.StarMapPointCloud
import com.spacetraveler.starmap.StarMapSandbox
import com.spacetraveler.starmap.StarMapDotSize
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapScenePose
import com.spacetraveler.starmap.StarMapTierMarks
import com.spacetraveler.starmap.StarMapTierShape
import com.spacetraveler.starmap.StarMapView
import com.spacetraveler.starmap.radarFaceArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 舱内那张全息星图沙盘的**实体层**：圆柱桌 + 光点云 + 微波背景壳 + 瞄准圈 + 飞船标记。
 *
 * ## 为什么建网格要排队（一帧建一个 + 时间闸门）
 *
 * `MeshResource.createWithMeshModel` 实测 **0.5–1 s / 次**（模拟器冷启动最坏 2.2 s），
 * 而且**成本主要由"建几个资源"决定，不是顶点数**（KB 06 §7.4）。这里要建 5 个资源，
 * 一口气建完就是 3–5 s 的卡死，会撞上 WindowManager 的 5 s 输入分发超时（BUG-0049）。
 *
 * 所以 [update] 的规则是**两条一起**：
 *
 * 1. 一次只建一件（同一帧不叠加）；
 * 2. 两次创建之间至少隔 [StarMapBuildPacer.CREATE_INTERVAL_NANOS]（**时间**，不是帧数）。
 *
 * 只有第 1 条时，模拟器 12 fps 的帧间隔会让 5 件在连续 5 帧里连建，主线程照样连着占 5 s ——
 * 这正是 2026-11-13 那次 ANR 的形态（见 [StarMapBuildPacer] 的日志摘录）。
 *
 * ## 所有构件挂在同一个根实体下（锚点只有一个所有者）
 *
 * 桌子 / 点云 / 壳 / 瞄准圈 / 飞船标记全部是 [rigRoot] 的子实体，**局部坐标相对沙盘中心**，
 * 根实体的位置才是 [anchorStageM]。这样"把沙盘挪个地方"只写一处变换。
 * 反面教材：2026-11-13 之前点云与壳自己拼绝对坐标却漏了锚点，
 * 结果模型沉在 Stage 原点（玩家脚下、半截埋进地板），桌上只剩一张空桌
 * （现场现象：「看不见星图模型」）。
 *
 * ## 为什么缩放不能靠实体缩放补
 *
 * 世界→沙盘的**位置**是 `P = (P_world − focus) × zoom × k`。
 * 光点是四边形，半径写在同一张网格里。实体缩放会把位置和半径一起乘，
 * 放大之后每一颗都变成圆斑（用户 2026-11-14：只应拉开间距）。
 * 所以光点与体积雾的实体缩放恒为 [StarMapScenePose.dotEntityScale]（= 1）。
 * 间距变化交给重建：放大倍数偏离上一份网格就重算顶点。
 */
class StarMapRig internal constructor(
    private val appContext: Context,
    private val catalog: ChartCatalog,
    private val content: SpatialViewContent,
    anchorStageM: Vector3,
    private val scope: CoroutineScope,
) {

    /** 沙盘中心在 Stage 里的位置（米）。可被 `starmap place` 改，用于摆位试验。 */
    private var anchorStageM: Vector3 = anchorStageM

    /**
     * 沙盘根实体：所有构件的父节点，位置 = 沙盘中心。
     *
     * 引入它是为了消灭"两套坐标"：子实体只写相对沙盘中心的局部坐标，
     * 绝对位置只由这一个 `position` 决定。
     */
    private val rigRoot: Entity = Entity().apply { setName("StarMapRigRoot") }

    /** 建网格的队列：按键名 + 闭包排队，`update` 按闸门取件（见类注释）。 */
    private val buildQueue = ArrayDeque<BuildStep>()

    /** 上一次创建网格的开始时刻（`System.nanoTime()`）；0 = 还没建过。 */
    private var lastBuildStartNanos: Long = 0L

    /** 所有实体是否都已建好。 */
    var built: Boolean = false
        private set

    // ---- 实体 ----
    /**
     * 星图桌的 GLB 实体（Tripo 生成的白色金属桌）。`null` = 还在加载 / 加载失败。
     *
     * 类型是 `Entity` 而不是 `ModelEntity`：glTF 的根节点通常**不带** `ModelComponent`
     * （网格在子节点上），所以显隐要按整棵子树做（见 [showOrHide]）。
     */
    private var tableModel: Entity? = null

    /** 桌面雷达屏圆盘（程序化网格 + 程序化贴图，压在 GLB 桌面之上 1 mm）。 */
    private var radarFaceEntity: ModelEntity? = null
    private var dotsEntity: ModelEntity? = null

    /** 体积雾（模拟器版软团）。真机着色器未绑上时也是这一层。 */
    private var fogEntity: ModelEntity? = null
    private var shellEntity: ModelEntity? = null
    private var ringEntity: ModelEntity? = null
    private var shipEntity: ModelEntity? = null

    /**
     * 层级形态标记（星系团 = 四角括号 / 星系 = 六边形环 / 行星系 = 三角环）。
     *
     * 与瞄准圈分开一个实体：圈表示"瞄准在这里"，标记表示"这一层/这个锁定的目标是什么"。
     * 形状变化时才换网格（一次 12–32 顶点，3 ms 级），不随缩放逐帧重建。
     */
    private var tierEntity: ModelEntity? = null

    // ---- 资源 ----
    private var dotsMesh: MeshResource? = null
    private var fogMesh: MeshResource? = null
    private var shipMesh: MeshResource? = null
    private var tierMesh: MeshResource? = null
    private var shellMaterial: UnlitMaterial? = null
    private var ringMaterial: UnlitMaterial? = null
    private var shipMaterial: UnlitMaterial? = null
    private var cmbTexture: TextureResource? = null
    private var cmbJob: Job? = null

    /** 星图桌 GLB 的加载协程（[dispose] 取消，避免拆场景后往旧容器加实体）。 */
    private var tableLoadJob: Job? = null

    /**
     * 类星体与统计延续的抽样。文件大约 25 MB，在 IO 线程读完再交给点云。
     *
     * 开局第一帧往往还是 null，点云先只画星系群；读完后 [fillRevision] 加一，
     * 下一次重建把外层补上。不在主线程解析，避免再撞一次建件超时。
     */
    @Volatile
    private var fillSample: StarMapFillSample? = null

    /** 统计延续的密度格。点云不画它，体积雾用它补上可观测宇宙的外层。 */
    private var tracerVolume: ChartTracerVolume? = null

    /** 抽样换过几版。和 [builtFillRevision] 不一致时必须重建点云。 */
    @Volatile
    private var fillRevision: Int = 0

    /** 当前网格是按哪一版抽样建的。-1 表示还没建过带抽样的网格。 */
    private var builtFillRevision: Int = -1

    /** 读示踪文件的任务。销毁沙盘时取消，避免回调写到已拆掉的实体。 */
    private var fillJob: Job? = null

    /** 光点软边贴图。点云材质独占，瞄准圈和飞船标记不绑它。 */
    private var dotSpriteTexture: TextureResource? = null

    /** 体积雾软边贴图。和光点贴图分开，雾没有实心核。 */
    private var fogSpriteTexture: TextureResource? = null

    /** 这一帧雾网格里有没有团块。壳不透明时仍为 false。 */
    private var fogVisible: Boolean = false

    /**
     * 微波背景壳的「材质 ↔ 贴图」配对器。
     *
     * **必须用它，不能用 `shellMaterial?.setBaseColorTexture(...)`**：材质要等建件队列
     * 排到第四件（实测 20 s），贴图解码只要 9 s，贴图先到时 `shellMaterial` 还是 null，
     * `?.` 会把这次绑定静默吞掉 —— 壳从此是一块**没有贴图的纯白球**，把点云糊死
     * （BUG-0075 第二次复现的根因）。
     */
    private val cmbLatch = StarMapMaterialLatch<UnlitMaterial, TextureResource> { material, texture ->
        material.setBaseColorTexture(texture)
    }

    // ---- 重建记账 ----
    private var buildFocusMpc: ChartVector = StarMapView.HOME.focusMpc
    private var buildZoom: Double = StarMapScale.mapZoom(StarMapView.HOME)
    private var buildLevel: Int = StarMapView.HOME.level.ordinal
    private var buildGalaxyPgc: Int? = null

    /** 上次点云是不是行星系取景。跨过这条线要换掉整团星系光点。 */
    private var buildShowsSystem: Boolean = false
    private var lastRebuildNanos: Long = 0L
    private var rebuildCount: Long = 0L

    /**
     * 最近一帧的眼睛位置（Stage 米）。光点四边形在**上传那一帧**朝它，不朝沙盘球心。
     * 头继续动不再重传网格：那一下要几十到几百毫秒，动得勤就会把输入窗口吃满。
     */
    private var latestEyeStageM: Vector3 = Vector3(0f, 1.5f, 1.2f)

    /** 当前网格按哪个眼距（米）标定过像素尺寸。-1 表示还没标过。 */
    private var builtScreenDistanceM: Float = -1f

    /** 上次上传光点时的内容偏航（弧度）。NaN 表示还没上传过。 */
    private var builtYawRadians: Double = Double.NaN

    /** 上次上传光点时的内容俯仰（弧度）。 */
    private var builtPitchRadians: Double = Double.NaN

    /** 眼距的平滑值（米）。单帧跳动不立刻重传，避免模拟器眼位噪声把主线程占住。 */
    private var smoothedScreenDistanceM: Float = -1f

    /** 上一次为了保持屏幕尺寸而重传光点的时刻。 */
    private var lastScreenResizeNanos: Long = 0L

    /**
     * 上一帧的内容偏航（弧度）。用来判断"现在是否正在被拖动"。
     *
     * 拖动是连续动作：每帧都在变。重算一次光点朝向要 100 ms 级，
     * 拖动中按 200 ms 一次会把主线程占掉一半；所以拖动中放稀，松手那一帧立刻补。
     */
    private var previousFrameYawRadians: Double = Double.NaN

    /** 上一帧的内容俯仰（弧度），用途同 [previousFrameYawRadians]。 */
    private var previousFramePitchRadians: Double = Double.NaN

    /** 上一团已经算好的光点。上传失败时留着，避免下一档拿到空云。 */
    private var cachedCloud: StarMapCloud = StarMapPointCloud.EMPTY_CLOUD

    /**
     * 取景变了、光点网格还没传。和体积雾分成两档，中间隔着 [StarMapBuildPacer] 的间隔。
     */
    private var dotsUploadPending: Boolean = false

    /** 取景变了、体积雾网格还没传。光点传完才轮到它。 */
    private var fogUploadPending: Boolean = false

    /** 这次待上传用的取景。两档都传完就清空。 */
    private var pendingView: StarMapView? = null

    // ---- 标记 / 材质状态 ----
    private var markerMeshStyle: ShipMarkerStyle = ShipMarkerStyle.DOCKED_OUTLINE
    private var ringLocked: Boolean = false
    private var shellOpacity: Float = -1f

    /**
     * 当前应当画出的层级形态。`null` = 不画。
     *
     * 初值取开局缩放层级（可观测宇宙 → 四角括号）：建件排队期间宿主可能还没调
     * [setTierMarker]，先按"看哪一层"落一个形状，第一帧就不会出现空标记。
     */
    private var requestedTierShape: StarMapTierShape? =
        StarMapTierMarks.shapeOfLevel(StarMapView.HOME.level)

    /** 已经建进 [tierMesh] 的形状；与 [requestedTierShape] 不同才需要换网格。 */
    private var builtTierShape: StarMapTierShape? = null

    /**
     * 调试强制隐藏的层（`starmap layer <名字> off` 写这里）。
     *
     * 为什么需要它：壳的可见性每帧由 [applyShellPose] 按不透明度重写、
     * 飞船标记每帧由 [applyShipMarker] 按会话状态重写 —— 只调一次 `showOrHide`
     * 下一帧就被写回来了（旧的调试入口注释里也写着"这一点很坑"）。
     * 这里改成"每帧的显隐规则**让位**给调试强制值"，A/B 截图才真的成立。
     */
    private val debugHiddenLayers: MutableSet<String> = mutableSetOf()

    /** 建沙盘（不阻塞：网格在后续帧里按时间闸门逐件建，见 [StarMapBuildPacer]）。 */
    fun start() {
        // 根实体先入场景，构件随后挂到它下面；局部坐标 = 相对沙盘中心
        runCatching {
            rigRoot.components[TransformComponent::class.java]?.setPosition(anchorStageM)
            content.addEntity(rigRoot)
        }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 沙盘根实体挂载失败 -> ${it.message}") }
        enqueueRadarFace()
        enqueueRing()
        enqueueDots()
        enqueueFog()
        enqueueShell()
        enqueueShip()
        enqueueTierMarker()
        startCmbLoad()
        startTableModelLoad()
        startFillLoad()
    }

    /**
     * 每帧更新。
     *
     * @param view 当前星图视角
     * @param marker 已经算好的飞船标记（`ShipMarkerStyle.HIDDEN` 表示不画）
     * @param eyePositionM 玩家眼睛位置（Stage 米）：瞄准圈与标记要正对它
     */
    fun update(view: StarMapView, marker: ShipMarker, eyePositionM: Vector3) {
        latestEyeStageM = eyePositionM
        buildNextIfDue()
        val pose = StarMapScenePose.of(view, buildFocusMpc, buildZoom)
        applyDotsPose(pose)
        applyFogPose(pose)
        // 壳不透明时内部不画。半透明或壳已隐藏时才看见光点与絮状结构。
        dotsEntity?.let { applyLayerVisibility("dots", it, StarMapScale.interiorVisible(view)) }
        fogEntity?.let { applyLayerVisibility("fog", it, StarMapScale.interiorVisible(view) && fogVisible) }
        applyShellPose(pose, view)
        applyRing(eyePositionM)
        applyTierMarker(eyePositionM)
        applyShipMarker(marker, pose, eyePositionM)
        maybeRebuild(view)
        uploadPendingMesh()
        refreshDotsForView(view)
        previousFrameYawRadians = view.yawRadians
        previousFramePitchRadians = view.pitchRadians
    }

    /**
     * 按闸门取一件建。
     *
     * 读取顺序很重要：**先**判闸门再记时刻，否则"本轮跳过"也会被记成一次创建，
     * 后面的件会被无谓地再拖一个间隔。
     */
    private fun buildNextIfDue() {
        if (buildQueue.isEmpty()) return
        val now = System.nanoTime()
        if (!StarMapBuildPacer.canStart(lastBuildStartNanos, now)) return
        lastBuildStartNanos = now
        val step = buildQueue.removeFirst()
        runCatching { step.build() }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 沙盘构件 ${step.label} 创建失败 -> ${it.message}") }
        val costMs = (System.nanoTime() - now) / 1_000_000.0
        Log.i(
            TAG_STAR_MAP,
            "STARMAP: 建件 ${step.label} 耗时 ${"%.0f".format(costMs)} ms（剩 ${buildQueue.size} 件）",
        )
        if (buildQueue.isEmpty()) {
            built = true
            Log.i(TAG_STAR_MAP, "STARMAP: 沙盘构件全部就绪")
        }
    }

    /**
     * 释放网格与贴图（场景销毁时调）。
     *
     * ## 顺序：先摘实体，再关资源
     *
     * 所有构件（点云 / 壳 / 瞄准圈 / 飞船标记 / CMB 平面）都是 [rigRoot] 的子实体，
     * 网格与贴图都被这些实体引用着。**关闭还在被实体引用的原生资源**是项目里已经踩过的坑
     * （BUG-0084：天球贴图先 close 又被重新登记），正确写法见 `PortholeScene.removeUniverseWorld`
     * ——「先摘实体 / 通知实现方清引用，再删」。
     *
     * 修复前 `dotSpriteTexture` / `fogSpriteTexture` / `fogMesh` 三份资源**先于** `removeEntity`
     * 被 close，而 `dotsMesh` / `shipMesh` / `cmbTexture` 又是正确的顺序 —— 同一函数两套写法，
     * 见 BUG-0091。
     *
     * 幂等：关完字段一律置 `null`，重复调用只剩几次判空。
     */
    fun dispose() {
        cmbJob?.cancel()
        cmbJob = null
        tableLoadJob?.cancel()
        tableLoadJob = null
        fillJob?.cancel()
        fillJob = null
        buildQueue.clear()
        // ① 先让实体从场景图上消失：此后没有任何实体引用下面这些原生资源
        runCatching { content.removeEntity(rigRoot) }
        // ② 再逐个 close（贴图与网格都不在应用堆里，GC 不会回收）
        runCatching { dotSpriteTexture?.close() }
        dotSpriteTexture = null
        runCatching { fogSpriteTexture?.close() }
        fogSpriteTexture = null
        runCatching { fogMesh?.close() }
        fogMesh = null
        runCatching { dotsMesh?.close() }
        dotsMesh = null
        runCatching { shipMesh?.close() }
        shipMesh = null
        runCatching { tierMesh?.close() }
        tierMesh = null
        runCatching { cmbTexture?.close() }
        cmbTexture = null
    }

    // ------------------------------------------------------------ 调试读数

    /**
     * `starmap status` 的读数（一行）：锚点、模型与桌子的半径、各构件位置与可见性。
     *
     * 存在的理由：星图是**纯几何**的，出问题（模型不在桌上、壳把点云挡住、尺寸不对）
     * 在截图上看不出是哪一条 —— 这些数值直接给判据。
     *
     * @param view 当前视角（读放大倍数与壳不透明度）
     * @param eyePositionM 玩家眼睛位置（Stage 米）
     */
    fun debugStatusLine(view: StarMapView, eyePositionM: Vector3): String {
        val zoom = StarMapScale.mapZoom(view)
        val shellRadiusM =
            StarMapView.SHELL_RADIUS_MPC * zoom * StarMapSandbox.sandboxMetersPerMpc()
        val eyeToCenterM = (anchorStageM - eyePositionM).length()
        val parts = mutableListOf(
            "锚点=(${"%.2f".format(anchorStageM.x)}, ${"%.2f".format(anchorStageM.y)}, " +
                "${"%.2f".format(anchorStageM.z)}) 眼到中心=${"%.2f".format(eyeToCenterM)} m",
            "桌半径=${"%.3f".format(StarMapSandbox.TABLE_RADIUS_M)} m " +
                "模型边界半径=${"%.3f".format(StarMapSandbox.MODEL_RADIUS_M)} m " +
                "壳半径=${"%.3f".format(shellRadiusM)} m 壳不透明度=${"%.2f".format(view.cmbOpacity())}",
            "视角=${view.level} 放大=${"%.2f".format(zoom)} 视半径=${StarMapView.formatMegaparsecs(view.viewRadiusMpc)}",
            "队列剩=${buildQueue.size} 件",
        )
        parts += "壳贴图=" + cmbLatch.pendingReason
        parts += "桌=" + (if (tableModel == null) "模型加载中" else "模型已就绪")
        parts += "屏=" + describeChild(radarFaceEntity)
        parts += "圈=" + describeChild(ringEntity)
        val fill = fillSample
        parts += "示踪=类星体${fill?.quasarCount ?: 0}/延续${fill?.continuationCount ?: 0}"
        parts += "点云=" + describeChild(dotsEntity)
        parts += "壳=" + describeChild(shellEntity)
        parts += "层级=" + describeChild(tierEntity) + " " + describeTierMarker()
        parts += "飞船=" + describeChild(shipEntity)
        return "STARMAP 沙盘 · " + parts.joinToString(" · ")
    }

    /**
     * `starmap layer <名字> on|off`：单独显隐一层，用来做 A/B 取证。
     *
     * 只改可见性、不动任何状态；下一次 [update] 里壳与飞船标记会按各自规则重新写回来，
     * 所以调试壳/标记时要先停一帧再截图 —— 读数行里会写明"当前是否被强制"。
     *
     * @param name `table` / `ring` / `tier` / `dots` / `shell` / `ship`
     * @param visible true = 显示
     * @return 是否命中了一个已知层名
     */
    fun debugSetLayerVisible(name: String, visible: Boolean): Boolean {
        val key =
            when (name.lowercase()) {
                "table", "桌" -> "table"
                "ring", "圈" -> "ring"
                "tier", "标记", "层级标记" -> "tier"
                "dots", "点云" -> "dots"
                "shell", "壳" -> "shell"
                "ship", "飞船" -> "ship"
                else -> return false
            }
        if (key == "table") {
            // 桌子由两个实体组成（GLB 桌面 + 雷达屏）：显隐必须一起改，
            // 只关其中一个会留下"屏浮在半空"或"桌子没屏"的半截观感
            if (tableModel == null && radarFaceEntity == null) return false
            if (visible) debugHiddenLayers -= key else debugHiddenLayers += key
            tableModel?.showOrHide(visible)
            radarFaceEntity?.showOrHide(visible)
            return true
        }
        val entity =
            when (key) {
                "ring" -> ringEntity
                "tier" -> tierEntity
                "dots" -> dotsEntity
                "shell" -> shellEntity
                else -> shipEntity
            } ?: return false
        if (visible) debugHiddenLayers -= key else debugHiddenLayers += key
        entity.showOrHide(visible)
        return true
    }

    /**
     * 按"每帧规则 + 调试强制值"显示 / 隐藏一层。
     *
     * 每帧都重写可见性的层（壳、飞船标记、点云）必须走这里，否则
     * `starmap layer <名字> off` 只生效到下一帧（见 [debugHiddenLayers]）。
     *
     * @param layer 层键，与调试指令里的名字一致
     * @param entity 目标实体
     * @param visibleByRule 本帧规则算出的可见性；该层被调试强制隐藏时一律不显示
     */
    private fun applyLayerVisibility(layer: String, entity: ModelEntity, visibleByRule: Boolean) {
        entity.showOrHide(visibleByRule && layer !in debugHiddenLayers)
    }

    /**
     * 把整个沙盘搬到 Stage 的某点。
     *
     * 只写根实体一个变换 —— 这正是"所有构件挂同一个根"的用处。
     * 两个调用方：`starmap place`（摆位试验）与 [StarMapSandboxHost.setFloorHeightM]
     * （房间地面不在 y=0 时把桌子抬到地板上）。
     *
     * @param stageM 新的沙盘中心（Stage 米）
     */
    fun moveTo(stageM: Vector3) {
        anchorStageM = stageM
        runCatching {
            rigRoot.components[TransformComponent::class.java]?.setPosition(stageM)
        }
    }

    /**
     * 层级标记的读数：形状 + 段数（可核对）+ 是否还没换到请求的形状。
     *
     * 为什么要把"待换"写出来：换形状是主线程上的一次网格重建，某一帧读数里
     * `built` 与 `requested` 不同是正常的；但如果它一直不同，就说明
     * `replaceWithMeshModel` 一直失败（日志里有 W 行），不是显示问题。
     */
    private fun describeTierMarker(): String {
        val built = builtTierShape ?: return "未建"
        val requested = requestedTierShape
        val pending = if (requested != null && requested != built) " 待换=${requested.label}" else ""
        return "${built.label} ${StarMapTierMarks.describe(built)}$pending"
    }

    /** 一个构件实体的读数：可见性 + 局部位置 + 缩放（半径）。 */
    private fun describeChild(entity: Entity?): String {
        if (entity == null) return "未建"
        val transform = entity.components[TransformComponent::class.java]
        val visible =
            runCatching { entity.components[ModelComponent::class.java]?.isVisible }.getOrNull()
        val position = transform?.position
        val scale = transform?.scaleVector
        val at =
            position?.let {
                "(${"%.2f".format(it.x)}, ${"%.2f".format(it.y)}, ${"%.2f".format(it.z)})"
            } ?: "?"
        // 缩放写 4 位小数：飞船标记这类毫米级构件只差 2.7 mm，3 位会把 0.0066 和 0.0093
        // 都印成 0.007 / 0.009，A/B 时看不出比例（2026-11-15 放大标记时踩到）。
        val size = scale?.let { "缩放=${"%.4f".format(it.x)}" } ?: "?"
        return "$at $size 可见=${visible ?: "?"}"
    }

    /** 瞄准圈锁定状态（黄 → 绿）。由宿主在锁定变化时调一次。 */
    fun setRingLocked(locked: Boolean) {
        if (ringLocked == locked) return
        ringLocked = locked
        runCatching { ringMaterial?.setBaseColor(if (locked) LOCKED_RING else AIM_RING) }
    }

    /**
     * 设定层级形态标记（星系团 / 星系 / 行星系三种几何，见 [StarMapTierMarks]）。
     *
     * ## 为什么形状由宿主给，而不是本类自己从视角算
     *
     * "锁到哪一层"的真值在飞行会话（`WarpTarget.kind`），星图只镜像显示；
     * 本类拿不到、也不该拿会话状态。判定收在 [StarMapTierMarks.shapeOf]，
     * 本类只负责"换网格 + 摆位"。
     *
     * 形状没变时**什么都不做**（每帧调用是安全的）：换网格要 `replaceWithMeshModel`，
     * 即使只有几十个顶点也不该逐帧付这份开销。
     *
     * @param shape 目标形态；`null` = 不画（调用方仍应当给一个值，`null` 只留给"星图关闭"）
     */
    fun setTierMarker(shape: StarMapTierShape?) {
        if (shape == requestedTierShape) return
        requestedTierShape = shape
        // 实体还没建：enqueueTierMarker 会按 requestedTierShape 建，不需要在这里补
        val entity = tierEntity ?: return
        if (shape == null) {
            applyLayerVisibility("tier", entity, false)
            Log.i(TAG_STAR_MAP, "STARMAP: 层级标记 隐藏")
            return
        }
        rebuildTierMesh(shape)
    }

    /** 层级标记换形状：一次 `replaceWithMeshModel`（12–32 顶点，3 ms 级）。 */
    private fun rebuildTierMesh(shape: StarMapTierShape) {
        val mesh = tierMesh ?: return
        runCatching { mesh.replaceWithMeshModel(buildTierMarkerMeshModel(shape), tierMarkerBoundingBox()) }
            .onSuccess {
                builtTierShape = shape
                Log.i(
                    TAG_STAR_MAP,
                    "STARMAP: 层级标记 -> ${shape.label}（${StarMapTierMarks.describe(shape)}）",
                )
            }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 层级标记换形状失败 -> ${it.message}") }
    }

    // ------------------------------------------------------------ 实体变换

    private fun applyDotsPose(pose: StarMapScenePose) {
        val entity = dotsEntity ?: return
        // 平移量也是"星图坐标系里的一个向量"，必须跟着沙盘一起转：
        // 实体的 TRS = 缩放 → 旋转 → 平移，所以平移要写成 R·offset。
        // 这里是**局部坐标**（相对沙盘中心）：沙盘在 Stage 里的位置由 `rigRoot` 一处决定。
        val offset = pose.rotation.rotate(pose.offsetM)
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(
                Vector3(
                    offset.x.toFloat(),
                    offset.y.toFloat(),
                    offset.z.toFloat(),
                ),
            )
            setQuaternion(pose.rotation.toQuat())
            val scale = StarMapScenePose.dotEntityScale()
            setScaleVector(Vector3(scale, scale, scale))
        }
    }

    /** 体积雾跟着光点同一套平移和旋转，点径同样不随放大变。 */
    private fun applyFogPose(pose: StarMapScenePose) {
        val entity = fogEntity ?: return
        val offset = pose.rotation.rotate(pose.offsetM)
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(offset.x.toFloat(), offset.y.toFloat(), offset.z.toFloat()))
            setQuaternion(pose.rotation.toQuat())
            val scale = StarMapScenePose.dotEntityScale()
            setScaleVector(Vector3(scale, scale, scale))
        }
    }

    /**
     * 微波背景壳：球心 = 模型中心在当前沙盘里的位置，半径 = 壳半径 × 放大倍数。
     *
     * 壳"跟着地图移动"是刻意的：它代表可观测宇宙的边界，地图平移之后边界球当然也走。
     * 装不过边界球时（[StarMapScale.cmbOpacity] 返回 0）隐藏。
     */
    private fun applyShellPose(pose: StarMapScenePose, view: StarMapView) {
        val entity = shellEntity ?: return
        // 壳心在"世界原点"上。**不能**再叠加 buildFocus 的平移量：
        // `localPointM(ZERO, view.focusMpc, view)` 已经用当前焦点算出了 S(0)，
        // 再叠 pose.offsetM 就会把焦点偏移数一遍两次。
        val localCenter = StarMapSandbox.localPointM(ChartVector.ZERO, view.focusMpc, view)
        val rotated = pose.rotation.rotate(localCenter)
        val position = Vector3(
            rotated.x.toFloat(),
            rotated.y.toFloat(),
            rotated.z.toFloat(),
        )
        val radiusM = (
            StarMapView.SHELL_RADIUS_MPC * StarMapScale.mapZoom(view) * StarMapSandbox.sandboxMetersPerMpc()
            ).toFloat()
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(position)
            // 贴图方位必须和内部星图同一套偏航/俯仰。只转球心、不转姿态时，
            // 拖动星图只有光点在转，微波背景壳的花纹停在原地。
            setQuaternion(pose.rotation.toQuat())
            setScaleVector(Vector3(radiusM, radiusM, radiusM))
        }
        val opacity = view.cmbOpacity().toFloat()
        if (abs(opacity - shellOpacity) > 0.01f) {
            shellOpacity = opacity
            runCatching { shellMaterial?.setOpacity(opacity) }
        }
        // 贴图没绑上之前不显示：没有 baseColorTexture 的 UnlitMaterial 画出来是一块纯白球，
        // 会把点云与整个沙盘糊掉（BUG-0075 复发）。判据必须问"绑没绑上"，不是"贴图对象在不在"。
        applyLayerVisibility("shell", entity, opacity > 0.01f && cmbLatch.isBound)
    }

    /** 瞄准圈：钉在沙盘中心，正对玩家眼睛。局部坐标 = 沙盘中心（根实体位置就是它）。 */
    private fun applyRing(eyePositionM: Vector3) {
        val entity = ringEntity ?: return
        val radius = StarMapSandbox.RETICLE_RADIUS_M
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3.ZERO)
            setQuaternion(billboardRotation(anchorStageM, eyePositionM))
            setScaleVector(Vector3(radius, radius, radius))
        }
    }

    /**
     * 层级形态标记：与瞄准圈同轴、同朝向，半径 = 瞄准圈 × [StarMapTierMarks.RETICLE_GAP_RATIO]。
     *
     * 与圈分开成一个实体，理由见 [tierEntity]；形状没变时这里只写变换（不重建）。
     * 每帧都走 [applyLayerVisibility]：`starmap layer tier off` 才能压过每帧规则。
     */
    private fun applyTierMarker(eyePositionM: Vector3) {
        val entity = tierEntity ?: return
        val shape = requestedTierShape
        applyLayerVisibility("tier", entity, shape != null)
        if (shape == null) return
        val radius = StarMapSandbox.RETICLE_RADIUS_M * StarMapTierMarks.RETICLE_GAP_RATIO
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3.ZERO)
            setQuaternion(billboardRotation(anchorStageM, eyePositionM))
            setScaleVector(Vector3(radius, radius, radius))
        }
    }

    /**
     * 飞船标记：位置跟着沙盘转，**朝向始终对着玩家**（否则轮廓会缩成一条线）。
     *
     * 样式切换时才换网格（轮廓 ↔ 实心），两次 `replaceWithMeshModel` 约 3 ms。
     */
    private fun applyShipMarker(marker: ShipMarker, pose: StarMapScenePose, eyePositionM: Vector3) {
        val entity = shipEntity ?: return
        val visible = marker.style != ShipMarkerStyle.HIDDEN
        applyLayerVisibility("ship", entity, visible)
        if (!visible) return
        // 标记必须**跟着沙盘转**：它是"宇宙里的一个位置"，不是贴在桌子上的标签。
        // 局部坐标（相对沙盘中心）；沙盘在 Stage 里的位置只由 `rigRoot` 决定。
        val rotated = pose.rotation.rotate(marker.positionM)
        val localPosition = Vector3(
            rotated.x.toFloat(),
            rotated.y.toFloat(),
            rotated.z.toFloat(),
        )
        val worldPosition = anchorStageM + localPosition
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(localPosition)
            setQuaternion(billboardRotation(worldPosition, eyePositionM))
            val scale = marker.radiusM
            setScaleVector(Vector3(scale, scale, scale))
        }
        if (marker.style != markerMeshStyle) {
            markerMeshStyle = marker.style
            replaceShipMesh(marker.style)
        }
    }

    // ------------------------------------------------------------ 重建光点

    /**
     * 眼睛在光点网格局部坐标里的位置（米）。
     *
     * 顶点是「相对当前焦点、尚未被沙盘姿态旋转」的坐标。实体随后会旋转再平移。
     * 眼睛先减掉这份平移，再乘姿态四元数的逆（单位四元数的逆是共轭），才和顶点同一套坐标。
     */
    private fun eyeInMeshSpace(view: StarMapView): Vector3 {
        val zoom = StarMapScale.mapZoom(view)
        val pose = StarMapScenePose.of(view, view.focusMpc, zoom)
        val eyeParent = ChartVector(
            (latestEyeStageM.x - anchorStageM.x).toDouble(),
            (latestEyeStageM.y - anchorStageM.y).toDouble(),
            (latestEyeStageM.z - anchorStageM.z).toDouble(),
        )
        val origin = pose.rotation.rotate(pose.offsetM)
        val local = ChartRotation(
            -pose.rotation.x,
            -pose.rotation.y,
            -pose.rotation.z,
            pose.rotation.w,
        ).rotate(eyeParent - origin)
        return Vector3(local.x.toFloat(), local.y.toFloat(), local.z.toFloat())
    }

    /** 行星系以上才锁屏幕像素。行星系天体保持世界尺寸，靠近时按透视变大。 */
    private fun screenSizeLocked(view: StarMapView): Boolean =
        !StarMapScale.showsWholeSystem(catalog, view.focusMpc, view.viewRadiusMpc)

    /**
     * 记下这次网格对应的眼距和内容旋转。
     *
     * 不记旋转的话，下一帧会以为姿态已经过期，立刻再传一次。
     */
    private fun noteDotPose(view: StarMapView) {
        val distance = eyeDistanceM()
        if (smoothedScreenDistanceM < 0f) smoothedScreenDistanceM = distance
        builtScreenDistanceM = smoothedScreenDistanceM
        builtYawRadians = view.yawRadians
        builtPitchRadians = view.pitchRadians
    }

    /** 眼睛到沙盘中心的距离（米）。 */
    private fun eyeDistanceM(): Float {
        val dx = latestEyeStageM.x - anchorStageM.x
        val dy = latestEyeStageM.y - anchorStageM.y
        val dz = latestEyeStageM.z - anchorStageM.z
        return sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.05f)
    }

    /**
     * 眼距变了大约一成，或星图被拖转了大约 3°，就用缓存点云重算光点朝向和半径。
     *
     * 不重建星表，也不动体积雾。头的单帧抖动不进这里：眼距先平滑，旋转要过 3°。
     * 重算一次 100 ms 级（2746 点实测 99 ms），所以拖动中放稀到 500 ms 一次；
     * 松手那一帧立刻补算，静止时看到的一定是正对眼睛的圆面。
     * 光点层被壳挡住时不重算。
     */
    private fun refreshDotsForView(view: StarMapView) {
        if (dotsUploadPending || fogUploadPending || buildQueue.isNotEmpty()) return
        val mesh = dotsMesh ?: return
        val cloud = cachedCloud
        if (cloud.count == 0) return
        // 壳不透明时内部根本不画（开局视半径就是这种），重算一次 100 ms 白花。
        if (!StarMapScale.interiorVisible(view)) return
        val distance = eyeDistanceM()
        smoothedScreenDistanceM = if (smoothedScreenDistanceM < 0f) {
            distance
        } else {
            smoothedScreenDistanceM + (distance - smoothedScreenDistanceM) * 0.2f
        }
        val sizeLocked = screenSizeLocked(view)
        if (builtScreenDistanceM < 0f) builtScreenDistanceM = smoothedScreenDistanceM
        val ratio = smoothedScreenDistanceM / builtScreenDistanceM
        val distanceDrifted = sizeLocked && (ratio <= 0.9f || ratio >= 1.1f)
        val rotationDrifted = ChartRotation.rotationStale(
            builtYawRadians,
            builtPitchRadians,
            view.yawRadians,
            view.pitchRadians,
        )
        if (!distanceDrifted && !rotationDrifted) return
        val now = System.nanoTime()
        val interval =
            if (isOrbitingNow(view)) ROTATION_DRAG_INTERVAL_NANOS else SCREEN_RESIZE_INTERVAL_NANOS
        if (now - lastScreenResizeNanos < interval) return
        lastScreenResizeNanos = now
        val startedAt = System.nanoTime()
        val model = buildDotMeshModel(
            cloud,
            StarMapSandbox.contentOffsetM(view.focusMpc, view),
            eyeInMeshSpace(view),
            constantScreenSize = sizeLocked,
        ) ?: return
        val replaced = runCatching { mesh.replaceWithMeshModel(model, dotCloudBoundingBox()) }.getOrDefault(false)
        if (replaced) noteDotPose(view)
        // 朝向重算要能看到"为什么重算"：拖转取证时靠这两行判断够不够跟得上。
        Log.i(
            TAG_STAR_MAP,
            "STARMAP: 光点重算朝向（旋转=${rotationDrifted} 眼距=${distanceDrifted}" +
                " 拖动中=${isOrbitingNow(view)}）" +
                " 耗时 ${"%.1f".format((System.nanoTime() - startedAt) / 1_000_000.0)} ms",
        )
    }

    /**
     * 这一帧的内容朝向是否还在被拖。
     *
     * 判据是"与上一帧相比变了"：拖动每帧都在变，松手之后不再变。
     * 不用时间窗猜，猜出来的窗口换个设备就错。
     *
     * @param view 当前视角
     * @return true = 与上一帧相比偏航或俯仰变了
     */
    private fun isOrbitingNow(view: StarMapView): Boolean {
        if (previousFrameYawRadians.isNaN() || previousFramePitchRadians.isNaN()) return false
        return abs(view.yawRadians - previousFrameYawRadians) > ROTATION_EPSILON_RADIANS ||
            abs(view.pitchRadians - previousFramePitchRadians) > ROTATION_EPSILON_RADIANS
    }

    /**
     * 取景变了就记账，这一帧不上传。
     *
     * 上传在 [uploadPendingMesh]。头的移动不进这里：几千个点的网格重传一次要几十到几百毫秒，
     * 眼位在模拟器里一直在变，跟着传就会周期性把主线程占住。
     */
    private fun maybeRebuild(view: StarMapView) {
        if (dotsMesh == null) return
        val zoom = StarMapScale.mapZoom(view)
        val galaxyPgc = focusedGalaxyPgc(view)
        val showSystem = StarMapScale.showsWholeSystem(catalog, view.focusMpc, view.viewRadiusMpc)
        val zoomDrift = if (buildZoom > 0.0) abs(zoom / buildZoom - 1.0) else 1.0
        val focusDrift = (view.focusMpc - buildFocusMpc).length()
        val contentChanged = zoomDrift > REBUILD_ZOOM_TOLERANCE ||
            focusDrift > view.viewRadiusMpc * REBUILD_FOCUS_TOLERANCE ||
            view.level.ordinal != buildLevel ||
            galaxyPgc != buildGalaxyPgc ||
            showSystem != buildShowsSystem ||
            fillRevision != builtFillRevision
        if (!contentChanged) return
        pendingView = view
        dotsUploadPending = true
        fogUploadPending = true
    }

    /**
     * 按闸门上传一张网格。光点和体积雾各占一档，不会落在同一帧。
     *
     * 构件队列还没空时让路，避免和「建下一件」叠在同一次主线程占用里。
     */
    private fun uploadPendingMesh() {
        val view = pendingView ?: return
        val now = System.nanoTime()
        val decision = nextStarMapMeshUpload(
            pieceQueueBusy = buildQueue.isNotEmpty(),
            dotsPending = dotsUploadPending,
            fogPending = fogUploadPending,
            lastStartNanos = lastBuildStartNanos,
            nowNanos = now,
        )
        if (decision == StarMapMeshUpload.NONE) return
        val mesh = dotsMesh ?: return
        lastBuildStartNanos = now
        lastRebuildNanos = now
        when (decision) {
            StarMapMeshUpload.DOTS -> {
                val zoom = StarMapScale.mapZoom(view)
                val galaxyPgc = focusedGalaxyPgc(view)
                val showSystem = StarMapScale.showsWholeSystem(catalog, view.focusMpc, view.viewRadiusMpc)
                val cloud =
                    if (showSystem) {
                        StarMapPointCloud.systemCloud(catalog, view, view.focusMpc)
                    } else if (view.level == StarMapLevel.GALAXY && galaxyPgc != null) {
                        val group = catalog.groupOf(galaxyPgc)
                        if (group == null) {
                            StarMapPointCloud.EMPTY_CLOUD
                        } else {
                            StarMapPointCloud.galaxyCloud(galaxyPgc, group.positionMpc, view, view.focusMpc)
                        }
                    } else {
                        StarMapPointCloud.universeCloud(catalog, view, view.focusMpc, fill = fillSample)
                    }
                cachedCloud = cloud
                applyCloud(mesh, cloud, view, zoom)
                dotsUploadPending = false
            }
            StarMapMeshUpload.FOG -> {
                applyFog(view)
                fogUploadPending = false
                pendingView = null
            }
            StarMapMeshUpload.NONE -> Unit
        }
    }

    /**
     * 换体积雾网格。星系以上才有内容；真机着色器未绑定时走模拟器版。
     *
     * @param view 当前视角
     */
    private fun applyFog(view: StarMapView) {
        val mesh = fogMesh ?: return
        val entity = fogEntity ?: return
        val field = StarMapVolumeFog.field(catalog, view, tracerVolume)
        val model = buildDensitySliceMesh(field, view, view.focusMpc)
        fogVisible = model != null && StarMapScale.interiorVisible(view)
        if (!fogVisible || model == null) {
            applyLayerVisibility("fog", entity, false)
            return
        }
        val replaced = runCatching { mesh.replaceWithMeshModel(model, dotCloudBoundingBox()) }.getOrDefault(false)
        if (!replaced) {
            Log.w(TAG_STAR_MAP, "STARMAP: 体积雾替换失败，保持上一帧")
            return
        }
        applyLayerVisibility("fog", entity, true)
    }

    private fun applyCloud(mesh: MeshResource, cloud: StarMapCloud, view: StarMapView, zoom: Double) {
        val entity = dotsEntity
        if (cloud.count == 0 && cloud.linkCount == 0) {
            entity?.let { applyLayerVisibility("dots", it, false) }
            return
        }
        val model = buildDotMeshModel(
            cloud,
            StarMapSandbox.contentOffsetM(view.focusMpc, view),
            eyeInMeshSpace(view),
            constantScreenSize = screenSizeLocked(view),
        )
        if (model == null) {
            entity?.let { applyLayerVisibility("dots", it, false) }
            return
        }
        val startedAt = System.nanoTime()
        val replaced = runCatching { mesh.replaceWithMeshModel(model, dotCloudBoundingBox()) }.getOrDefault(false)
        if (!replaced) {
            Log.w(TAG_STAR_MAP, "STARMAP: 光点云替换失败")
            return
        }
        entity?.let { applyLayerVisibility("dots", it, StarMapScale.interiorVisible(view)) }
        buildFocusMpc = view.focusMpc
        buildZoom = zoom
        buildLevel = view.level.ordinal
        buildGalaxyPgc = focusedGalaxyPgc(view)
        buildShowsSystem = StarMapScale.showsWholeSystem(catalog, view.focusMpc, view.viewRadiusMpc)
        builtFillRevision = fillRevision
        noteDotPose(view)
        rebuildCount++
        val costMs = (System.nanoTime() - startedAt) / 1_000_000.0
        if (costMs > REBUILD_LOG_THRESHOLD_MS || rebuildCount <= 3) {
            Log.i(
                TAG_STAR_MAP,
                "STARMAP: 光点云重建 #$rebuildCount ${cloud.count} 点 / ${cloud.dotVertexCount} 顶点 " +
                    "耗时 ${"%.1f".format(costMs)} ms（${view.level}）",
            )
        }
    }

    /** 当前取景的那颗星系（星系层才用）。 */
    private fun focusedGalaxyPgc(view: StarMapView): Int? =
        StarMapLockReader.read(catalog, view).let { it.galaxyPgc ?: it.clusterPgc }

    // ------------------------------------------------------------ 构建队列

    /**
     * 桌面雷达屏：程序化圆盘网格 + 程序化贴图（同心圆 + 十字轴）。
     *
     * 为什么屏幕不交给 Tripo 出（用户已选 `overlay`）：同心圆与十字轴在 AI 贴图里
     * 必然歪、必然不对称，而且**半径对不上球**（球直径 = 桌面直径是用户要求）。
     * 这里按几何算出来的图，圆心与十字交点严格在 (0.5, 0.5)，任何分辨率下都对称。
     *
     * 高度取 [radarFaceY]（桌面 + 1 mm），避免与 GLB 桌面共面闪面。
     */
    private fun enqueueRadarFace() {
        buildQueue += BuildStep("雷达屏") {
            val radius = radarFaceRadiusM()
            val mesh = MeshResource.createWithMeshModel(
                buildRadarDiscMeshModel(radius),
                BoundingBox(
                    // 盒心必须在实体原点（`BoundingBox(中心, 半尺寸)`；KB C77 / BUG-0164）
                    Vector3.ZERO,
                    Vector3(radius, 0.004f, radius),
                ),
                "StarMapRadarFace",
            )
            val material = createRadarFaceMaterial()
            val entity = ModelEntity(mesh = mesh, material = material)
            entity.setName("StarMapRadarFace")
            entity.components[TransformComponent::class.java]?.setPosition(radarFacePosition())
            radarFaceEntity = entity
            rigRoot.addChild(entity)
        }
    }

    /**
     * 后台加载 Tripo 生成的星图桌 GLB（`assets/starmap/hologram_table_v1.glb`）。
     *
     * ## 为什么异步
     *
     * `Entity.loadSuspend` 要在模拟器上解码 1 张 1024² 贴图 + 7463 个三角形，实测同规模的
     * 平板壳体要 **~1 s**（BUG-0060）；同步做就是一次明显掉帧。
     *
     * ## 为什么失败不降级成圆柱
     *
     * 桌子消失只是"桌上浮着一个球"，玩家能继续操作；自己再建一个圆柱反而会和
     * 已经进场景的 GLB 重叠（两条路径同时存在）。所以失败只打日志，并把尺寸读数交给
     * `starmap status`。
     */
    private fun startTableModelLoad() {
        tableLoadJob =
            scope.launch {
                val startedAtNanos = System.nanoTime()
                val entity = runCatching { Entity.loadSuspend(TABLE_MODEL_ASSET) }
                    .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 星图桌模型加载失败 -> ${it.message}") }
                    .getOrNull()
                if (entity == null) return@launch
                val costMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
                // 写进 Transform 的是"已经除掉平台渲染放大"的缩放，见 StarMapTableModel
                val scale = tableModelTransformScale()
                runCatching {
                    entity.setName("StarMapTable")
                    entity.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0f, tableModelCenterY(), 0f))
                        setScaleVector(Vector3(scale, scale, scale))
                    }
                    entity.brightenModelMaterials()
                    rigRoot.addChild(entity)
                    tableModel = entity
                }
                    .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 星图桌入场景失败 -> ${it.message}") }
                Log.i(
                    TAG_STAR_MAP,
                    "STARMAP: 星图桌已就绪（$TABLE_MODEL_ASSET · 耗时 ${"%.0f".format(costMs)} ms " +
                        "· 缩放=${"%.3f".format(scale)} · 中心 y=${"%.3f".format(tableModelCenterY())} m）",
                )
            }
    }

    private fun enqueueRing() {
        buildQueue += BuildStep("瞄准圈") {
            val mesh = MeshResource.createWithMeshModel(
                buildRingMeshModel(innerRatio = StarMapSandbox.RETICLE_INNER_RATIO),
                BoundingBox(Vector3.ZERO, Vector3(1.05f, 1.05f, 0.05f)),
                "StarMapRing",
            )
            val material = createAdditiveMaterial().apply { setBaseColor(AIM_RING) }
            val entity = ModelEntity(mesh = mesh, material = material)
            entity.setName("StarMapRing")
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3.ZERO)
                setScaleVector(
                    Vector3(
                        StarMapSandbox.RETICLE_RADIUS_M,
                        StarMapSandbox.RETICLE_RADIUS_M,
                        StarMapSandbox.RETICLE_RADIUS_M,
                    ),
                )
            }
            ringMaterial = material
            ringEntity = entity
            rigRoot.addChild(entity)
        }
    }

    private fun enqueueDots() {
        buildQueue += BuildStep("光点云") {
            val home = StarMapView.HOME
            val cloud = StarMapPointCloud.universeCloud(catalog, home, home.focusMpc, fill = fillSample)
            cachedCloud = cloud
            val model = buildDotMeshModel(
                cloud,
                StarMapSandbox.contentOffsetM(home.focusMpc, home),
                eyeInMeshSpace(home),
                constantScreenSize = screenSizeLocked(home),
            )
            if (model != null) {
                val mesh = MeshResource.createWithMeshModel(model, dotCloudBoundingBox(), "StarMapDots")
                val material = createDotMaterial()
                bindDotSprite(material)
                val entity = ModelEntity(mesh = mesh, material = material)
                entity.setName("StarMapDots")
                dotsMesh = mesh
                dotsEntity = entity
                builtFillRevision = fillRevision
                noteDotPose(home)
                rigRoot.addChild(entity)
            } else {
                Log.w(TAG_STAR_MAP, "STARMAP: 开局点云为空，星图没有光点层")
            }
        }
    }

    private fun enqueueFog() {
        buildQueue += BuildStep("体积雾") {
            val home = StarMapView.HOME
            val path = StarMapVolumeFog.resolvedPath(
                StarMapVolumeFog.ACTIVE_PATH,
                GpuVolumeFogShader.isBound,
            )
            Log.i(
                TAG_STAR_MAP,
                "STARMAP: 体积雾走 $path（着色器已绑=${GpuVolumeFogShader.isBound}）",
            )
            val field = StarMapVolumeFog.field(catalog, home, tracerVolume)
            val model = buildDensitySliceMesh(field, home, home.focusMpc) ?: emptyFogSliceMesh()
            val mesh = MeshResource.createWithMeshModel(model, dotCloudBoundingBox(), "StarMapFog")
            val material = createFogMaterial()
            bindFogSprite(material)
            val entity = ModelEntity(mesh = mesh, material = material)
            entity.setName("StarMapFog")
            fogMesh = mesh
            fogEntity = entity
            fogVisible = !field.isClear && StarMapScale.interiorVisible(home)
            applyLayerVisibility("fog", entity, fogVisible)
            rigRoot.addChild(entity)
        }
    }

    private fun enqueueShell() {
        buildQueue += BuildStep("微波背景壳") {
            val mesh = MeshResource.createSphere(
                SphereOption(1f).setTopology(PrimitiveSphereTopology.LATLON),
            )
            val material = createShellMaterial()
            val entity = ModelEntity(mesh = mesh, material = material)
            entity.setName("StarMapCmbShell")
            entity.showOrHide(false)
            shellMaterial = material
            shellEntity = entity
            rigRoot.addChild(entity)
            // 贴图常常先于本件就绪（实测：贴图 9 s，本件 20 s）。反过来登记一次，
            // 不这么做的话这一帧之后壳就永远没有贴图（BUG-0075 复发）。
            val boundNow = runCatching { cmbLatch.provideMaterial(material) }
                .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 微波背景绑定失败 -> ${it.message}") }
                .getOrDefault(false)
            if (boundNow) Log.i(TAG_STAR_MAP, "STARMAP: 微波背景贴图在建件时补绑成功")
        }
    }

    private fun enqueueShip() {
        buildQueue += BuildStep("飞船标记") {
            val mesh = MeshResource.createWithMeshModel(
                buildShipOutlineMeshModel(color = SHIP_OUTLINE_COLOR),
                BoundingBox(Vector3.ZERO, Vector3(1.05f, 1.05f, 0.05f)),
                "StarMapShipMarker",
            )
            val material = createAdditiveMaterial()
            val entity = ModelEntity(mesh = mesh, material = material)
            entity.setName("StarMapShipMarker")
            entity.showOrHide(false)
            shipMesh = mesh
            shipMaterial = material
            shipEntity = entity
            rigRoot.addChild(entity)
        }
    }

    /**
     * 层级形态标记实体：与瞄准圈同轴，只有形状变化时才换网格（见 [setTierMarker]）。
     *
     * 建造成本：星系团 8 段 · 星系 6 段 · 行星系 3 段，每段一个四边形，最多 32 顶点。
     * 初始形状取 `requestedTierShape`（宿主在建之前就已按锁定层算好）；没有就按当前
     * 默认层级给一个，保证"标记永远不缺席"。
     */
    private fun enqueueTierMarker() {
        buildQueue += BuildStep("层级标记") {
            val shape = requestedTierShape ?: StarMapTierMarks.shapeOfLevel(StarMapView.HOME.level)
            val mesh = MeshResource.createWithMeshModel(
                buildTierMarkerMeshModel(shape),
                tierMarkerBoundingBox(),
                "StarMapTierMarker",
            )
            val entity = ModelEntity(mesh = mesh, material = createAdditiveMaterial())
            entity.setName("StarMapTierMarker")
            entity.showOrHide(false)
            tierMesh = mesh
            tierEntity = entity
            builtTierShape = shape
            rigRoot.addChild(entity)
            Log.i(
                TAG_STAR_MAP,
                "STARMAP: 层级标记就绪（${shape.label} · ${StarMapTierMarks.describe(shape)}）",
            )
        }
    }

    /** 样式切换时换网格（轮廓 ↔ 实心）。颜色在顶点色里，材质保持白色加法。 */
    private fun replaceShipMesh(style: ShipMarkerStyle) {
        val mesh = shipMesh ?: return
        val model =
            when (style) {
                ShipMarkerStyle.TRANSIT_SOLID -> buildShipSilhouetteMeshModel(TRANSIT_COLOR)
                else -> buildShipOutlineMeshModel(color = SHIP_OUTLINE_COLOR)
            }
        runCatching {
            mesh.replaceWithMeshModel(model, BoundingBox(Vector3.ZERO, Vector3(1.05f, 1.05f, 0.05f)))
        }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 飞船标记换样式失败 -> ${it.message}") }
        runCatching { shipMaterial?.setBaseColor(if (style == ShipMarkerStyle.TRANSIT_SOLID) TRANSIT_TINT else Color4.WHITE) }
    }

    /**
     * 后台读示踪文件，抽出类星体和统计延续，再通知点云重建。
     *
     * 25 MB 的解析和 160³ 的筛格子都在 IO。回到调用方所在的调度器之后才写
     * [fillSample]，点云网格仍由 [maybeRebuild] 在主线程换。
     */
    private fun startFillLoad() {
        fillJob = scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.assets.open(ChartTracerVolume.ASSET_PATH).use { input ->
                        val volume = ChartTracerVolume.parse(input.readBytes(), includeFog = true)
                        volume to StarMapObservableFill.prepare(volume)
                    }
                }.onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 示踪样本读取失败 -> ${it.message}") }
                    .getOrNull()
            }
            if (loaded == null) return@launch
            tracerVolume = loaded.first
            val sample = loaded.second
            fillSample = sample
            fillRevision += 1
            Log.i(
                TAG_STAR_MAP,
                "STARMAP: 示踪就绪 类星体 ${sample.quasarCount} 延续 ${sample.continuationCount}",
            )
        }
    }

    /**
     * 把径向软边贴图绑到光点材质。失败时仍保留顶点色，只是边缘变硬。
     *
     * 贴图是白的：色相在顶点色里。再乘一次有色贴图会把色相乘暗。
     */
    private fun bindDotSprite(material: UnlitMaterial) {
        val side = StarMapDotSprite.SIDE_PX
        val pixels = StarMapDotSprite.argb(side)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, side, 0, 0, side, side)
        val texture = runCatching { TextureResource.create(bitmap) }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 光点贴图创建失败 -> ${it.message}") }
            .getOrNull()
        bitmap.recycle()
        if (texture == null) return
        runCatching { material.setBaseColorTexture(texture) }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 光点贴图绑定失败 -> ${it.message}") }
        dotSpriteTexture = texture
    }

    /** 体积雾材质。透明混合，覆盖度在顶点 alpha，软边用雾贴图。 */
    private fun createFogMaterial(): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }

    /** 把没有实心核的雾贴图绑上。失败时雾团边缘变硬，颜色仍在顶点色里。 */
    private fun bindFogSprite(material: UnlitMaterial) {
        val side = StarMapFogSprite.SIDE_PX
        val pixels = StarMapFogSprite.argb(side)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, side, 0, 0, side, side)
        val texture = runCatching { TextureResource.create(bitmap) }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 体积雾贴图创建失败 -> ${it.message}") }
            .getOrNull()
        bitmap.recycle()
        if (texture == null) return
        runCatching { material.setBaseColorTexture(texture) }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 体积雾贴图绑定失败 -> ${it.message}") }
        fogSpriteTexture = texture
    }

    // -------------------------------------------------------------- CMB 贴图

    /**
     * 后台解码 Planck 微波背景图 → **后台注册纹理** → 主线程只绑材质。
     *
     * 两段都必须离开主线程：
     * - 解码 2:1 等距圆柱图 3000×1500 在模拟器上要 200–400 ms；
     * - `TextureResource.create(Bitmap)` 单次 **800–919 ms**（KB **C50**，与像素数无关的平台对象成本）。
     *
     * C50 的结论是 `create(Bitmap)` **允许在后台线程**调用（api-reference 没有 `@MainThread`），
     * 主线程只需 `setBaseColorTexture` + `close(旧图)`。旧注释写的"只能在主线程"是未核实推断。
     *
     * ⚠️ C50 的另一半：后台创建会**和主线程抢 CPU**，不能与主线程重活同帧并行。
     * 这里与建件队列并发是既有行为（改动前解码就已经在后台），本次只是把 `create` 也搬走，
     * 主线程净减少约 0.8 s，不改变并发关系。
     */
    private fun startCmbLoad() {
        cmbJob = scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap =
                        appContext.assets.open(CMB_ASSET).use { stream -> BitmapFactory.decodeStream(stream) }
                    if (bitmap == null) {
                        null
                    } else {
                        // 解出来的位图用完就地回收：不要把它带回主线程（18 MB 的临时对象）
                        try {
                            TextureResource.create(bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }.onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 微波背景贴图注册失败 -> ${it.message}") }
                    .getOrNull()
            }
            if (loaded == null) {
                Log.w(TAG_STAR_MAP, "STARMAP: 微波背景贴图读取失败（壳保持隐藏）")
                return@launch
            }
            cmbTexture = loaded
            // 用配对器登记：材质可能还没建出来（建件排队中），那就等它建好时补绑
            val boundNow = runCatching { cmbLatch.provideTexture(loaded) }
                .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 微波背景绑定失败 -> ${it.message}") }
                .getOrDefault(false)
            Log.i(
                TAG_STAR_MAP,
                "STARMAP: 微波背景贴图已就绪（$CMB_ASSET）· 绑定=${if (boundNow) "本次完成" else cmbLatch.pendingReason}",
            )
        }
    }
}

// -------------------------------------------------------------------- 材质

/** 加法混合材质（瞄准圈 / 飞船标记）。光点不用这条：加法会把饱和色截成白。 */
private fun createAdditiveMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(Color4.WHITE)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false)
        setDepthTest(true)
        // 色调映射保持关闭。这条材质只服务瞄准圈和飞船标记，打开映射会把它们压暗。
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * 光点材质：普通透明混合。
 *
 * 顶点色是色相（最高通道为 1），覆盖度在顶点 alpha，软边在 [StarMapDotSprite]。
 * 加法混合是「往背景上加光」，亮房间里几个通道很快顶满，色相消失（BUG-0078）。
 * 透明混合是「用这块颜色盖住背景」，色相才能留下来。
 */
private fun createDotMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4.WHITE)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false)
        setDepthTest(true)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * 微波背景壳：普通透明混合（它是一张「贴图球」，不是发光层）。
 *
 * ## 为什么剔除背面（`MaterialCullingMode.BACK`）
 *
 * 眼睛永远在壳**外面**（壳半径 ≤ 0.31 m，眼睛离沙盘 ≥ 0.5 m）。`NONE` 会把近侧与远侧
 * 两层半球都画一遍：近侧那层叠在光点云前面，把点云压暗一半，观感是一颗"毛玻璃球"。
 * 只画朝外的一面，壳就是一层干净的边界。
 */
private fun createShellMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4.WHITE)
        setCullingMode(MaterialCullingMode.BACK)
        setDepthWrite(false)
        setDepthTest(true)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * 桌面雷达屏：不受光（`Unlit`）+ 程序化贴图。
 *
 * 为什么是 Unlit：它要读成"一块自发光的屏"，一旦走 PBR，房间里环境光弱的那半边
 * 屏会变暗，同心圆就看不清了。贴图在 [enqueueRadarFace] 里生成后绑上；
 * 贴图建失败时退化成深绿纯色，桌面不会变成白板。
 */
private fun createRadarFaceMaterial(): Material {
    val material = runCatching {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
    }
        .getOrElse {
            Log.w(TAG_STAR_MAP, "STARMAP: 雷达屏材质创建失败 -> ${it.message}")
            // 兜底材质也必须关映射，否则雷达屏会比正常路径暗一档（KB C56）
            return UnlitMaterial.create(BlendingMode.OPAQUE).apply { setApplyToneMapping(false) }
        }
    val texture = buildRadarFaceTexture()
    if (texture == null) {
        runCatching { material.setBaseColor(RADAR_DARK_GREEN) }
    } else {
        // 贴图是白线 + 深绿底，底色必须是纯白，否则贴图会被整体染色
        runCatching {
            material.setBaseColor(Color4.WHITE)
            material.setBaseColorTexture(texture)
        }
            .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 雷达屏贴图绑定失败 -> ${it.message}") }
    }
    return material
}

/**
 * 现场画一张雷达屏贴图（512²）。
 *
 * `Bitmap.setPixels` 要求 ARGB_8888，而 [radarFaceArgb] 给的正是这个排列，
 * 所以不需要逐像素转换（512² = 26 万次 setPixel 在模拟器上要 100 ms 以上）。
 */
private fun buildRadarFaceTexture(): TextureResource? {
    val style = RadarFaceStyle()
    val pixels = radarFaceArgb(style)
    val startedAtNanos = System.nanoTime()
    val texture = runCatching {
        val bitmap = Bitmap.createBitmap(style.sizePx, style.sizePx, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, style.sizePx, 0, 0, style.sizePx, style.sizePx)
        val created = TextureResource.create(bitmap)
        bitmap.recycle()
        created
    }
        .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 雷达屏贴图创建失败 -> ${it.message}") }
        .getOrNull()
    if (texture != null) {
        val costMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
        Log.i(TAG_STAR_MAP, "STARMAP: 雷达屏贴图已生成（${style.sizePx}² / 耗时 ${"%.0f".format(costMs)} ms）")
    }
    return texture
}

// -------------------------------------------------------------------- 工具

/** 把纯 Kotlin 的四元数搬到 SDK 类型（适配层唯一该做坐标搬运的地方）。 */
private fun ChartRotation.toQuat(): Quat = Quat(x, y, z, w)

/**
 * 让局部 +Z 正对眼睛的四元数。
 *
 * 不用 `lookAt`：它在极点退化会让面片在某个仰角突然翻转（见 `.cursor/skills/spatial-app-dev` §五）。
 * 眼睛与面片重合时退回单位四元数，避免归一化出 NaN。
 */
private fun billboardRotation(position: Vector3, eyePositionM: Vector3): Quat {
    val direction = eyePositionM - position
    if (direction.length() < 1e-4f) return Quat.identity()
    return quatFromTo(Vector3.FORWARD, direction.normalize())
}

/**
 * 把 Tripo GLB 自带的白金属 PBR 材质调到"舱内弱光下也读得出白色"的一档。
 *
 * ## 为什么必须动材质
 *
 * 模型是一块高金属度（≈1）的白色金属：PBR 里金属没有漫反射，只反射环境。
 * 舱内只有一盏平行光、没有环境光探针，于是它整块反射成**近黑**——截图里桌子
 * 只剩一条高光带，看起来像"桌子没加载"（2026-11-13 反复误判过）。
 *
 * 做法不改几何、不改贴图，只把三项压到能看清的区间：
 * - `metallic` 1.0 → 0.25：留一点金属感，同时让漫反射出来（金属度太高就是黑）
 * - `roughness` → 0.35：光泽还在，但不至于只在一个角度反光
 * - `emissive` → 0.30 的冷白：给一层自发光兜底，暗处也能看出机身轮廓
 *
 * 整段包 `runCatching`：个别材质读不出来不该让整张桌子进不了场景。
 */
private fun Entity.brightenModelMaterials() {
    runCatching {
        val pending = ArrayDeque<Entity>()
        pending.addLast(this)
        var touched = 0
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            current.components[ModelComponent::class.java]?.let { model ->
                for (index in 0 until model.materials.size) {
                    val material = runCatching { model.materials.get(index) }.getOrNull() ?: continue
                    val pbr = material as? PhysicallyBasedMaterial ?: continue
                    runCatching {
                        pbr.setMetallic(TABLE_MODEL_METALLIC)
                        pbr.setRoughness(TABLE_MODEL_ROUGHNESS)
                        pbr.setEmissiveColor(TABLE_MODEL_EMISSIVE)
                        touched += 1
                    }
                }
            }
            current.getChildren().forEach { pending.addLast(it) }
        }
        Log.i(TAG_STAR_MAP, "STARMAP: 星图桌材质已调亮（$touched 个 PBR 材质）")
    }
        .onFailure { Log.w(TAG_STAR_MAP, "STARMAP: 星图桌材质调亮失败 -> ${it.message}") }
}

/** 星图桌金属度：0.25 —— 留金属感，又让漫反射能照亮机身（1.0 会整块反射成黑）。 */
private const val TABLE_MODEL_METALLIC = 0.25f

/** 星图桌粗糙度：0.35 —— 有光泽但不在单一角度才亮。 */
private const val TABLE_MODEL_ROUGHNESS = 0.35f

/** 星图桌自发光：冷白 0.16，弱光舱内也能看出白色机身轮廓，又不至于像灯管一样发亮。 */
private val TABLE_MODEL_EMISSIVE = Color4(0.16f, 0.17f, 0.18f, 1f)

/**
 * 显示 / 隐藏一个实体。
 *
 * 平台把可见性放在 `ModelComponent.isVisible`（`Entity` 本身没有 `setVisible`）。
 * 参数是 `Entity` 而不是 `ModelEntity`：glTF 根节点常没有 `ModelComponent`，
 * 这时要按**整棵子树**写 —— 只写根节点等于什么都没做（与 `ShipAnchorModel` 同一条教训）。
 * 整段包 `runCatching`：舞台先一步拆掉时写已回收实体会抛，画面多一块不该让帧循环崩。
 */
private fun Entity.showOrHide(visible: Boolean) {
    runCatching {
        val pending = ArrayDeque<Entity>()
        pending.addLast(this)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            current.components[ModelComponent::class.java]?.isVisible = visible
            current.getChildren().forEach { pending.addLast(it) }
        }
    }
}

/** 日志标签（与全局一致，便于 `adb logcat -s SpaceTraveler`）。 */
private const val TAG_STAR_MAP = "SpaceTraveler"

/**
 * 建网格队列里的一件：键名（日志用）+ 真正建资源并挂到 [StarMapRig.rigRoot] 的闭包。
 *
 * 带键名是为了出问题时日志能直接说是"哪一件"慢，而不是只报一个总毫秒数。
 */
private class BuildStep(val label: String, val build: () -> Unit)

/** 微波背景贴图（2:1 等距圆柱，银道坐标；来源与许可见 `assets/starmap/SOURCE.md`）。 */
private const val CMB_ASSET = "starmap/cmb-planck2013.jpg"

/** 瞄准圈未锁定时的颜色：琥珀黄。 */
private val AIM_RING = Color4(1f, 0.78f, 0.22f, 1f)

/** 雷达屏贴图建不出来时的兜底底色（与 `RadarFaceStyle.backgroundArgb` 同一个绿）。 */
private val RADAR_DARK_GREEN = Color4(0.047f, 0.165f, 0.094f, 1f)

/** 瞄准圈锁定后的颜色：草绿。 */
private val LOCKED_RING = Color4(0.35f, 1f, 0.45f, 1f)

/** 飞船轮廓（常规）：绿色线条。 */
private val SHIP_OUTLINE_COLOR = Color4(0.35f, 1f, 0.5f, 1f)

/** 飞船标记（途中）：红色半透明填充。 */
private val TRANSIT_COLOR = Color4(1f, 0.22f, 0.18f, 0.55f)

/** 途中标记的材质基色（顶点色是红色，这里只压透明度）。 */
private val TRANSIT_TINT = Color4(1f, 1f, 1f, 0.55f)

/** 放大倍数变化超过 5% 才重建（更小的变化由实体缩放精确补齐）。 */
private const val REBUILD_ZOOM_TOLERANCE = 0.05

/** 为保持屏幕像素而重传光点的最小间隔。200 ms：眼距要变一成才进这里，不会每帧都传。 */
private const val SCREEN_RESIZE_INTERVAL_NANOS = 200_000_000L

/**
 * 正在被拖动时，重算光点朝向的最小间隔。500 ms。
 *
 * 重算一次实测 99 ms（2746 点），200 ms 一次会把主线程占掉一半、拖动明显掉帧。
 * 拖动中圆面最多偏 3° 以上一段时间，松手那一帧（[StarMapRig.isOrbitingNow] 转 false）
 * 立刻按 200 ms 档补算，静止时的圆面一定正对眼睛。
 */
private const val ROTATION_DRAG_INTERVAL_NANOS = 500_000_000L

/** 判定"朝向还在被拖"的弧度阈值：1e-6 弧度 ≈ 0.00006°，只用来区分"变了/没变"。 */
private const val ROTATION_EPSILON_RADIANS = 1e-6

/** 焦点移动超过视半径的这个比例才重建（更小的移动由实体平移精确补齐）。 */
private const val REBUILD_FOCUS_TOLERANCE = 0.12

/** 重建耗时超过这个值才打日志（毫秒）。 */
private const val REBUILD_LOG_THRESHOLD_MS = 120.0

/** 沙盘构造参数。 */
data class StarMapRigParams(
    val context: Context,
    val content: SpatialViewContent,
    val catalog: ChartCatalog,
    val anchor: Vector3,
    val scope: CoroutineScope,
)

/** 由 [StarMapRigParams] 建一个沙盘（不阻塞主线程，见类注释）。 */
fun createStarMapRig(params: StarMapRigParams): StarMapRig {
    val rig = StarMapRig(
        appContext = params.context.applicationContext,
        catalog = params.catalog,
        content = params.content,
        anchorStageM = params.anchor,
        scope = params.scope,
    )
    rig.start()
    return rig
}

/**
 * 沙盘中心在 Stage 里的默认位置：**玩家左侧 45°、1.15 m**（2026-11-19 第 5 条）。
 *
 * ## 为什么不再放在正前方
 *
 * 负责人要求"中间 45° 全角视野内清空，均匀放在玩家两侧"。星图桌半径约 35 cm，
 * 放在 1.15 m 时半宽张角 16.9°；中心在 −45° 时近侧边缘在 −28.1°，
 * 让开中央 ±22.5° 还有 5.6° 余量（推导见 `tablet/CABIN_SIDE_AZIMUTH_DEGREES`）。
 * 平板在右侧 +45°，两块装置左右对称。
 *
 * 桌面高度仍是 [StarMapSandbox.CENTER_HEIGHT_M]（离地），站着视线略下压就能看全。
 *
 * @param floorHeightM 房间地板在 Stage 里的高度（米）。
 *   缺省 0 = "Stage 原点就在地面"（真机常态）。模拟器那张假房间的地面实测在 y≈0.39 m，
 *   不传就会把桌子的下半截埋进地板 —— 宿主扫到地面后用
 *   `StarMapSandboxHost.setFloorHeightM` 补上。
 * @param azimuthDegrees 方位（度）：0 = Stage 正前方（−Z）、负 = 左手边
 */
fun defaultStarMapAnchorM(
    floorHeightM: Float = 0f,
    azimuthDegrees: Float = -CABIN_SIDE_AZIMUTH_DEGREES_FOR_STARMAP,
): Vector3 {
    val azimuthRad = Math.toRadians(azimuthDegrees.toDouble()).toFloat()
    // Stage 正前方是 −Z、右手边是 +X：绕 Y 转方位角得到装置方向
    val directionX = kotlin.math.sin(azimuthRad)
    val directionZ = -kotlin.math.cos(azimuthRad)
    return Vector3(
        directionX * STARMAP_ANCHOR_DISTANCE_M,
        floorHeightM + StarMapSandbox.CENTER_HEIGHT_M,
        directionZ * STARMAP_ANCHOR_DISTANCE_M,
    )
}

/**
 * 星图桌默认方位（度）：−45°（左手边）。
 *
 * 与平板的 +45° 对称。这个常量单独写在星图包里，是为了让 `starmap` 不必依赖
 * `tablet` 包（两个模块同层，互相 import 会让"删掉平板"变成删不掉）。
 */
private const val CABIN_SIDE_AZIMUTH_DEGREES_FOR_STARMAP = 45f

/** 星图桌中心到 Stage 原点的水平距离（米）：1.15 m（推导见 [defaultStarMapAnchorM]）。 */
private const val STARMAP_ANCHOR_DISTANCE_M = 1.15f
