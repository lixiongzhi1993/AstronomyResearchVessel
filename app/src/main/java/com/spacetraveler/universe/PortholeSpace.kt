package com.spacetraveler.universe

import android.util.Log
import com.spacetraveler.debug.DEBUG_STAR_DUST_RED_PROBE
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.star.StarApproach
import com.spacetraveler.star.StarBillboardBatch
import com.spacetraveler.star.StarLayerLayout
import com.spacetraveler.star.StarSphere
import com.spacetraveler.star.adapter.StarLayerEntities
import com.spacetraveler.star.adapter.attachStarLayer
import com.spacetraveler.star.adapter.createAccretionRingTexture
import com.spacetraveler.star.adapter.createCoronaTexture
import com.spacetraveler.star.adapter.createProminenceTexture
import com.spacetraveler.star.adapter.createStarMeshResource
import com.spacetraveler.star.adapter.starBillboardBoundingBox
import com.spacetraveler.star.adapter.unitStarBoundingBox
import com.spacetraveler.star.starBillboardMesh
import com.spacetraveler.surface.BodyScale
import com.spacetraveler.surface.EscapeConeGuide
import com.spacetraveler.surface.GazeConeLod
import com.spacetraveler.surface.GazeConeMembership
import com.spacetraveler.surface.SphereProxy
import com.spacetraveler.surface.SurfaceBandSpec
import com.spacetraveler.surface.SurfaceViewImage
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.surface.SurfaceViewRasterizer
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.WindowViewport
import com.spacetraveler.surface.adapter.SurfaceWindowMaterialSlot
import com.spacetraveler.surface.adapter.createSurfaceViewQuadResource
import com.spacetraveler.surface.adapter.createSurfaceWindowMaterialSlot
import com.spacetraveler.surface.adapter.createSphereProxyMaterial
import com.spacetraveler.surface.adapter.createSphereProxyResource
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.navigation.StarDustFrame
import com.spacetraveler.navigation.StarDustStreak
import com.spacetraveler.navigation.StarDustWindowFrame
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.navigation.starDustApertureOf
import com.spacetraveler.navigation.toSdkQuat
import com.spacetraveler.window.activity.SkyLayerVisibility
import com.spacetraveler.window.activity.WorldContentTier
import com.spacetraveler.window.activity.skyLayerVisibility
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt

/**
 * 「窗外那个宇宙」的工厂：按窗的位置建一套 Portal 世界 + 星空球 + 星点 + 深空天体。
 *
 * ## 为什么从 `Porthole.kt` 抽出来
 *
 * 旧矩形舷窗（[addPorthole]）与新的自定义形状舷窗（`window/render` 的 `PortholeVisual`）
 * 需要**同一套**窗外宇宙：一个 `PortalWorldComponent` 根实体、一颗星空球、一层几何星点。
 * 复制一份会出现"两种窗里星星亮度/数量不一样"这种难以察觉的差异。
 *
 * ## 球心跟着眼睛走（`followEye`）
 *
 * 球体用 `MaterialCullingMode.FRONT` 只画背面 —— 玩家一旦跑到球外，窗外就会出现
 * "球的另一面"、方向镜像。旧做法把球心摆在窗上，实测房间 15 × 11 m 赌不住。
 *
 * 现在球心**每帧跟死眼睛**（[followEye]，无 1 cm 阶跃），半径默认 2 km：
 * 眼睛永远在球心；天空层方向不随走动变 —— 无限远应有行为（见 `SkyEyeAnchor`）。
 *
 * 结构上因此有三层：世界根（固定，放星尘）→ 天球根（平移，放所有"天"）→ 各层实体。
 *
 * ## 飞行姿态：整片天球一起转
 *
 * 所有"看得见的天"（银河带球、几何星点、晕圈、深空天体）都是**同一个天球**的不同层。
 * 飞船转向时它们必须**一起**旋转同样的角度，否则银河带会与星点错位。
 * [applySkyOrientation] 就是这条唯一入口：每层实体都挂同一个四元数，
 * 而不是各层自己算一套 —— 一旦分头算，任何一次改坐标系都会只改对一半。
 *
 * 转的是**天球，不是玩家**（`docs/design/navigation.md` §0.1「房间不动、宇宙动」）：
 * 玩家的位置永远不动，所以不会晕动、不会穿墙。
 *
 * @param content 场景内容容器（世界实体要加进它）
 * @param texture 银河带贴图（与场景穹顶共用，不重复占显存）
 * @param catalog 星表；为 null 时只有银河带没有星点
 * @param deepSky 深空星表（星系 / 星云 / 星团 / 星系团）；为 null 时跳过这一层
 * @param skyRadiusM 星空球半径（米）
 */
class PortholeSpace(
    private val content: SpatialViewContent,
    private var texture: TextureResource,
    private val catalog: StarCatalog?,
    private val deepSky: DeepSkyCatalog? = null,
    private val skyRadiusM: Float = PORTHOLE_SKY_RADIUS_M,
) {

    /**
     * 真实舷窗窗面要用的材质（**全局资源**）。
     *
     * 反射构造 `PortalMaterial`（见 [probePortalMaterial]）；失败时为 `null`，
     * 由渲染层退回洋红占位 —— 看到洋红就是"Portal 没建出来"。
     *
     * ## 为什么必须 `toGlobal()`
     *
     * 背面玻璃的呈现要在同一块窗面上**换材质**（房间侧 PortalMaterial、背面玻璃）。
     * 平台在材质离开 `ModelComponent.materials` 时按所有权释放资源，非 global 的
     * PortalMaterial 会被就地关闭 —— 等玩家转回房间侧再写回去就报
     * 「You can't set material for ModelComponent with a closed PortalMaterial」，
     * 窗面永久停在玻璃上（BUG-0025，2026-11-04 负责人反馈）。
     *
     * 这份材质是**所有舷窗共用**的，被释放一次就是全部窗一起坏，所以转成 global、
     * 由本类在 [dispose] 时显式关闭。
     */
    private val portalMaterialHolder = lazy {
        probePortalMaterial()?.also { material ->
            runCatching { material.toGlobal() }
                .onSuccess {
                    Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: PortalMaterial 已转为 global（跨窗共用，dispose 时释放）")
                }
                .onFailure {
                    // 转不成 global 不致命：只是换材质后再写回可能失败，调用方会重试并留日志
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: PortalMaterial.toGlobal 失败 -> ${it.message}")
                }
        }
    }

    /** 见 [portalMaterialHolder]。 */
    val portalMaterial: Material? get() = portalMaterialHolder.value

    /**
     * 星点 / 晕圈 / 深空 mesh 只建一次，所有"窗外宇宙"共用。
     *
     * ## 为什么可以共用
     *
     * mesh 顶点就是**以世界原点为球心**的一层球面四边形，每个宇宙世界都把实体摆在
     * 自己的球心上（`createUniverseWorld` 里设了 Transform），所以几何完全相同。
     * 项目里已有同样的做法：`PortholeVisual` 的控制点小球共用一份 `MeshResource`。
     *
     * ## 为什么必须共用
     *
     * 一次 `MeshResource` 新建实测约 0.5 s 量级（ADR-0006 R3），星点网格含近万颗星，
     * 每扇窗各建一份会让多舷窗启动多付好几秒；显存也要多占几 MB ——
     * 模拟器空闲内存本来就只有一百多 MB（README 第 6 节）。
     */
    private var sharedStarPointMesh: MeshResource? = null
    private var sharedStarHaloMesh: MeshResource? = null
    private var sharedDeepSkyMesh: MeshResource? = null

    /**
     * **轻量档星点网格**（4.0 等上限，约 500 颗；ADR-0017 §6.5）。
     *
     * 世界级降档（[WorldContentTier.LIGHT]）要「星点限额」，而星点是一份静态网格 ——
     * 限额只能靠**另一份更小的网格 + 切可见性**，不能改现有网格（改 = 重建，一次几百毫秒）。
     *
     * ## 为什么是"按需建"
     *
     * 这份网格只有开了「注视分区」才可能用到（LIGHT 要求至少一扇 B 档窗，而 B 档只在
     * 分区开启时存在）。所以默认关的时候一分钱不花：由 [prepareLightStarPoints] 在
     * 分区打开那一刻登记进补建队列，`pumpSkyLayers` 一帧建一份。
     */
    private var sharedStarPointLightMesh: MeshResource? = null

    /**
     * 当前世界级内容档（[WorldContentTier]）。
     *
     * 只由 [setWorldContentTier] 写；[attachSkyLayers] 挂新层时按它决定初始可见性
     * （否则后挂上的层会在"已经降档"的状态下以全质量出现一帧）。
     */
    private var worldContentTier: WorldContentTier = WorldContentTier.FULL

    /**
     * 上一次**真正写进实体**的三层可见性判定（[applyWorldContentTier] 用）。
     *
     * 两个用途：日志去重（补建路径每挂一层都会收敛一次，重复行没有信息量），
     * 以及"这次判定和上次一样就什么都不做"的幂等判据。`null` = 还没写过。
     */
    private var lastAppliedLayerVisibility: SkyLayerVisibility? = null

    /**
     * 已经有人要、但**共用网格还没建出来**的天空层（2026-11-07 Phase 1.5）。
     *
     * ## 为什么要有它
     *
     * 三份共用网格（星点 / 晕圈 / 深空）只在第一次建窗时各建一次，那时三份挤在
     * **同一帧**里，实测"分层"段 1250 ms（BUG-0049 §3.5 的"其余"大头）。
     * 建成一份要几百毫秒、且**不可再分**（`createWithMeshModel` 是一次原生调用），
     * 所以只能"一帧建一份"：建窗那一帧只建天球球体，其余三帧各补一层。
     *
     * ## 顺序
     *
     * `LinkedHashSet` = 请求顺序（星点 → 晕圈 → 深空）。顺序有意义：星点是主体，
     * 先出现的那一帧至少"有星星"，深空面片最后补。
     */
    private val requestedSharedLayers = LinkedHashSet<SharedSkyLayer>()

    /**
     * 上一次**建失败**的时间（纳秒）与失败标记。
     *
     * 建成失败时不能每帧重试：一次尝试就是几百毫秒的主线程占用。
     * 所以只在"上一次失败"时按 [SKY_LAYER_REPAIR_INTERVAL_NANOS] 节流；
     * 成功后立刻可以继续建下一层（三帧内补齐，而不是三秒）。
     */
    private var lastSharedLayerFailureNanos = 0L
    private var lastSharedLayerAttemptFailed = false

    /** 三份共用图层网格各自的最坏建造成本（毫秒，打点用；不在业务逻辑里读）。 */
    private val maxSharedLayerBuildMs = LinkedHashMap<SharedSkyLayer, Long>()

    /**
     * 深空层的**顶点色亮度倍数**（1.0 = 星表原来的显示强度）。
     *
     * 由组合根按剖面写（虚空档 1.6，见 `navigation/SkyProfile`）。改它要重建模型顶点色，
     * 所以只在**剖面切换**时发生一次；[setDeepSkyBrightness] 会把这份值记住，
     * 之后建出来的网格直接用新值。
     */
    private var deepSkyBrightnessScale: Float = 1f

    /**
     * 虚空档的团成员星系网格（**全场景共用一份**）。
     *
     * 与系统天体层同一套做法：进入虚空时建一次，离开时把实体隐藏；
     * 换团再进时 `replaceWithMeshModel` 原地替换。
     */
    private var voidGalaxyMesh: MeshResource? = null

    /** 最近一次摊开的虚空星系（日志 / 判断"有没有变化"用）。 */
    private var voidGalaxies: List<VoidGalaxy> = emptyList()

    /**
     * 星点 / 晕圈两层是否被剖面**关掉**（虚空档为 true）。
     *
     * 关掉的不是"不显示"，而是"不该存在"：HYG 是太阳邻域的星表（见 `navigation/SkyProfile`），
     * 站在别的星系团里那些恒星既不该在、也没有坐标意义。所以除了隐藏实体，
     * 还要让 [attachSkyLayers] 的补建逻辑**不要**把它们建回来。
     */
    private var starCatalogSuppressed: Boolean = false

    /**
     * OpenNGC 深空层是否被剖面**关掉**（程序化档为 true）。
     *
     * 与 [starCatalogSuppressed] 同一条理由：星表天体的方向与距离都是"从地球看"的，
     * 站在另一个星系里没有意义。同样要连**补建**一起关，否则节流点会把层建回来。
     */
    private var deepSkySuppressed: Boolean = false

    /**
     * 抵达天体的网格（行星系的主星与行星 / 星系与星系团的核心与成员），**全场景共用一份**。
     *
     * 与星点 / 深空不同，这一层是**换目标时原地替换**的：`createWithMeshModel`
     * 约 0.5 s（KB §7.4），每到一个新目标就重建会把帧打穿；而列表最多十几个四边形，
     * `replaceWithMeshModel` 只有毫秒级。
     */
    private var bodyImpostorMesh: MeshResource? = null

    /**
     * 跃迁退出窗口期的**信标**网格（白像素→光斑）；与真天体层分离。
     *
     * 窗口内真中心天体隐藏，只显示这一层；抵达后清空。
     */
    private var warpBeaconMesh: MeshResource? = null

    /** 系内行星轨道线网格（每颗行星一条整圈）；船位明显变化时原地替换。 */
    private var orbitRingMesh: MeshResource? = null

    /**
     * 轨道线当前是否该显示。
     *
     * 网格建过就一直在（只做显隐），所以"新建的窗该不该把轨道线露出来"
     * 不能靠网格是否存在判断，必须单独记一位。
     */
    private var orbitRingsVisible: Boolean = false

    /**
     * 上一帧轨道线里有几条是**锁定样式**（更粗那条）。
     *
     * 网格只会"建一次 + 原地替换"，替换路径不打日志；而**锁定/解锁恰恰只走替换路径**，
     * 于是 `轨道线已装上` 那条首次日志永远写着"无锁定"，看着像锁没生效。
     * 记一份，状态翻转时补一条日志 —— 这是"锁定样式真的换成 0.18° 亮线"的唯一运行时证据。
     * `null` = 还没画过（首次装配由 `轨道线已装上` 那条负责）。
     */
    private var orbitRingLockedCount: Int? = null

    /** 干扰范围虚线圈网格；朝向变化 > 0.25° 或明暗状态变化时才重建。 */
    private var escapeRingMesh: MeshResource? = null

    /** 上一帧画出的逃逸圈轴向（用于判断要不要重建）。 */
    private var escapeRingAxis: Vec3? = null

    /** 上一帧画出的逃逸圈半角（度）。 */
    private var escapeRingHalfAngleDeg: Float = -1f

    /** 上一帧的圈内 / 圈外状态（锥内画亮）。 */
    private var escapeRingAligned: Boolean? = null

    /**
     * 中央恒星眩光（视觉适应后的圆形平面光源）网格。
     *
     * 与恒星本体 impostor **分开一层**：本体角径是 `asin(R/d)`，必须是真的；
     * 眩光是眼球的过载扩散，比本体大、比本体暗、并在换 3D 球之前淡出（见 `StarGlareModel`）。
     */
    private var starGlareMesh: MeshResource? = null

    /** 上一帧光斑方向；`null` = 现在没有眩光。 */
    private var starGlareDirection: Vec3? = null

    /** 上一帧光斑半角（度）。 */
    private var starGlareHalfAngleDeg: Float = -1f

    /** 上一帧光斑亮度（三通道均值）；只用来判断"值不值得重建"。 */
    private var starGlareBrightness: Float = -1f

    /**
     * 行星 T1 球面代理：按 label 缓存网格（换细分才重建）。
     *
     * `createWithMeshModel` ~0.5 s，禁止每帧重建；接近时只改 Transform。
     */
    private val planetProxyMeshes = HashMap<String, PlanetProxyMeshCache>()

    /**
     * T2 曲壳带的**窗面四边形网格**（全场景共用一份，单位尺寸 1×1）。
     *
     * 与所有天空层不同，它不挂在天球根上：图像是**按窗面在 Stage 里的位姿**逐纹素
     * 光栅化出来的（`SurfaceViewRasterizer`），所以四边形必须留在窗平面上、
     * 朝向房间内侧 —— 挂到跟着姿态旋转的天球上会立刻错位。
     *
     * `createWithMeshModel` 约 0.5 s，所以只在第一次进 T2 时建一次。
     */
    private var surfaceViewQuadMesh: MeshResource? = null

    /**
     * 上一次**真的**光栅化窗面图像的单调时钟读数（纳秒）。
     *
     * 用 `System.nanoTime()` 而不是帧号：帧号节流在模拟器（~24 fps）与真机（72 Hz）
     * 上意味着完全不同的实际刷新率，而贴图上传的成本是**每帧**付的定额
     * （2026-11-03 实测：128×59 一帧 CPU 光栅化约 15–30 ms，模拟器上 GC 每 200 ms 一次
     * `freed 12 MB`）。按毫秒节流才与帧率解耦。
     *
     * `Long.MIN_VALUE` 表示"还没刷过"：进带后的第一帧必须立刻出一张图，
     * 否则头几帧窗外还是旧的天空层。
     */
    private var lastSurfaceViewRasterNanos = Long.MIN_VALUE

    /** 进带后是否还没出过第一张窗面图（[hideSurfaceView] 时复位）。 */
    private var surfaceViewFirstFramePending = true

    /**
     * **逐窗**上一次真的光栅化曲壳带图像的时刻（纳秒，键 = 舷窗 id）。
     *
     * 为什么还要一份逐窗的：全局的 [lastSurfaceViewRasterNanos] 只决定"这一帧要不要刷新"，
     * 而外周窗（B 档）要更慢（[SURFACE_VIEW_PERIPHERAL_INTERVAL_MS] 且至少隔帧）——
     * 档位是**逐窗**的，所以计时也必须逐窗，否则一扇外周窗会把整轮刷新都拖慢。
     *
     * 进 / 出带与 dispose 时清空：下次进带每扇窗都该立刻出一张图。
     */
    private val surfaceRasterNanosByWindow = HashMap<Long, Long>()

    /** 每扇窗上一次光栅化发生在第几帧（配合 [surfaceRasterNanosByWindow] 做隔帧判据）。 */
    private val surfaceRasterFrameByWindow = HashMap<Long, Long>()

    /**
     * `showSurfaceView` 被调用过多少次（= 帧序号，只增不减）。
     *
     * 为什么需要帧序号：时间节流在**慢帧设备**上永远不会生效 —— 模拟器 T2 带里
     * 一帧就要 1.2 s（实测 2026-11-07），远大于 400 ms，于是外周窗每帧都在刷新。
     * 真机 72 Hz 时反过来：14 ms 一帧，时间下限才是主导。两条判据并联（都要满足）
     * 才能让"外周窗比注视窗少画"在两种帧率下都成立。
     */
    private var surfaceViewFrameIndex = 0L

    /**
     * 曲壳带累计**真光栅化**次数与**被节流省下**的次数（只用于读数，不参与逻辑）。
     *
     * 单帧日志里看不到"省了几扇"这件事：读数只在窗面图像变化时才打，而被节流的那一帧
     * 恰恰不产生新图像 —— 于是"省下"永远不出现在日志里。所以另记累计数，
     * `render gaze` 读两次的差值就能算出外周窗 / 休眠窗实际少画了几成。
     */
    private var surfaceRasterCount = 0L
    private var surfaceThrottleCount = 0L

    /**
     * 曲壳带因**休眠档**整扇跳过的累计次数（C 档收益，只用于读数）。
     *
     * 与外周节流分开记：两者是不同档位的收益，混在一起就看不出"分区到底有没有关掉
     * 那几扇看不见的窗"。分母 = 光栅化 + 外周节流 + 休眠跳过。
     */
    private var surfaceDormantSkipCount = 0L

    /** 上一次 `SURFACE-VIEW` 日志的读数；只有变化时才打，避免每帧刷屏。 */
    private var lastSurfaceViewReadout: String? = null

    /** T2 窗面是否处于激活状态（用于"进入 / 退出曲壳带"的变化沿日志）。 */
    private var surfaceViewActive = false

    /**
     * 正被 T2 窗面贴图接管的天体 label（`null` = 没有）。
     *
     * 同一颗天体**不能同时**用两种画法：T1 球面代理是 3D 球，T2 是贴在窗平面上的
     * 逐像素贴图。两者叠在一起时，贴图遮蔽球体，但球体仍在深度里（多一次绘制、
     * 边缘还可能从贴图缝隙露出来）。所以 [updatePlanetSphereProxies] 会跳过这个 label。
     *
     * 只由 [showSurfaceView] / [hideSurfaceView] 写。
     */
    private var surfaceViewBodyLabel: String? = null

    /**
     * 上一次激活的行星球面代理 label 集合。
     *
     * 只用来把「代理激活 / 全部隐藏」打成**变化沿**日志：每帧打会在 logcat 里刷爆，
     * 而阶段 V 需要的判据恰恰是"行星在越过 12° 时被升格了"这一事件。
     */
    private var lastActivePlanetProxyLabels: Set<String> = emptySet()

    /**
     * 每扇窗 × 每颗行星的**注视锥成员资格**（带回滞 + 最短停留）。
     *
     * key = `"<行星 label>@<窗序号>"`。窗序号取 [skyRigs] 的下标（建窗后稳定）。
     * 只有 [updatePlanetSphereProxies] 读写；行星离开 T1 或本层时由那里丢弃，
     * 所以不存在"跨系统继承上一次的锥内状态"。
     */
    private val gazeMemberships = HashMap<String, GazeConeMembership>()

    /**
     * 上一次"哪些 窗 × 行星 在注视锥内"的集合（同上 key 格式）。
     *
     * 只用于变化沿日志（`GAZE-CONE:`）：稳态每帧打印会把飞行日志挤出 logcat，
     * 而模拟器截不到空间层（KB C20），日志是唯一能证明"转向真的改了代理集合"的手段。
     */
    private var lastGazeInsideLabels: Set<String> = emptySet()

    /**
     * 上一次打日志时的中心天体摆位（渲染距、半径、眼净空）。
     *
     * 只在数值变化超过 1% 时再打一行：近域每帧都会更新，逐帧打印会把日志冲掉。
     * 这三个数是"房间有没有被球包住"的唯一判据（模拟器截不到空间层，KB C20）。
     */
    private var lastCenterPlacementLog: Triple<Double, Double, Double>? = null

    /** 最近一次摊开的天体列表（换系统时用来判断"有没有变化"，也供日志用）。 */
    private var skyBodies: List<SkyBody> = emptyList()

    /** 中心天体层当前是否应对玩家可见（窗口期为 false）。 */
    private var centerBodyVisible: Boolean = true

    /**
     * 星尘层的网格：**每扇窗一份**，存在 [SkyRig.dustMesh] 上。
     *
     * 为什么不能共用一份：几何烘在**窗面局部坐标**里，而每扇窗的朝向不同 ⇒
     * 同一颗尘埃在各自局部坐标里的相对速度 `v_rel = −(v_local + ω_local × p)` 也不同。
     * 共用一个网格只能让所有窗都用同一扇窗的方向场，其余窗的方向就是错的 ——
     * 那正是"方向性计算不对"的来源。
     *
     * 代价由 `StarDustField` 的粒子数控制（160 颗 × 4 顶点 = 640 顶点 ≈ 6–8 ms，
     * KB §7.4.1），且渲染层每帧**最多重烘一扇窗**（见 [updateStarDust]）。
     */

    /**
     * 全部星尘实体**共用的材质**。
     *
     * 共用是为了让"本帧亮度"只写一次 `setBaseColor`，而不是每扇窗 × 每个副本各写一次
     * （KB C35 实测每次 ECS 写都有 IPC 级成本）。参数本来就完全相同，没有共用风险。
     */
    private var dustMaterial: UnlitMaterial? = null

    /** 已建出的宇宙世界（星尘实体要逐个挂上去 / 逐个换朝向）。 */
    private val universeWorlds = ArrayList<Entity>()

    /**
     * 每个新宇宙世界建好后要通知的附加层（组合根注册；见 [UniverseWorldDecorator]）。
     *
     * 存成可空字段而不是构造器参数：场景里先有窗、后有附加层是常态
     * （导航球 rig 依赖资源与设置），[setWorldDecorator] 会对已建好的窗补挂。
     */
    private var worldDecorator: UniverseWorldDecorator? = null


    /** 每扇窗的星尘实体（每扇窗 1 个）；不参与 [applySkyOrientation] 的旋转。 */
    private val dustEntities = ArrayList<Entity>()

    /** 最近一次写进星尘实体的四元数（局部 → Stage）；`null` = 还没写过。 */
    private var dustRotation: Quat? = null

    /**
     * 最近一次**真正写进星尘实体**的四元数（局部 → Stage），供调试日志取证。
     *
     * 为什么要单独暴露它：模型层的量互相推得出来，证明不了"实体真的被写了"。
     * 这里读的是写进 ECS 的值。**判据**：它应当恒等于
     * `残余转动(Stage) · 窗面坐标系`；`ω = 0` 时残余转动是单位阵，
     * 于是实体局部 `−Z` 与"窗外"重合。
     */
    val starDustRotation: FlightQuat?
        get() = dustRotation?.let { FlightQuat(it.x, it.y, it.z, it.w) }

    /**
     * 逐窗的模型状态（残余转动 / 残余平移 / 亮度），顺序 = [skyRigs]。
     *
     * 为什么存**列表**而不是一组标量：两扇朝向不同的窗，`ω_local` 的方向不同，
     * 残余转动本来就不是同一个四元数。共用一个会让侧窗的光条在多帧之间"慢慢转歪"。
     */
    private var dustFrames: List<StarDustFrame> = emptyList()

    /** 最近一次写进共享材质的亮度；变化小于阈值就不再写。 */
    private var dustIntensityWritten: Float = -1f

    /** 星尘网格替换失败是否已经报过（避免每帧刷一条同样的警告）。 */
    private var dustReplaceFailureLogged = false

    /**
     * 当前挂着的星尘实体数（每扇窗 1 个）。
     *
     * 只给调试日志用：模拟器截不到空间层（KB C20），"星尘到底建出来没有"只能靠数字证明。
     */
    val starDustEntityCount: Int
        get() = dustEntities.size

    /**
     * 每扇真实窗的"天球装配"：球体 + 各层实体。
     *
     * 飞行姿态与贴图热切换都要**逐扇**作用到这些实体上，所以必须留引用。
     */
    private val skyRigs = ArrayList<SkyRig>()

    /**
     * 全场景**唯一**的宇宙世界（ADR-0017 §10 / Phase 3，2026-11-07）。
     *
     * 6 扇窗的 `PortalComponent` 都指向它，各自用自己的相机看同一套星空：
     * 世界根、天球球体、星点三层、天体层、导航层都只有一份。
     *
     * 逐窗的东西（星尘、T2 曲壳带四边形、视口、休眠标记）仍在 [SkyRig] 上，
     * 因为它们的几何 / 张贴图确实是"每扇窗各一份"。
     *
     * `null` = 还没建（第一扇真实窗建世时创建）。
     */
    private var sharedWorld: SharedUniverseWorld? = null

    /**
     * 去重后的世界级装配列表（共享世界模式下**只有 1 个**）。
     *
     * ## 为什么所有"世界级"循环都要用它
     *
     * 一个世界的内容只应该写一次。若按 [skyRigs] 遍历，共享世界下同一份天球 / 天体层
     * 会被写 6 遍 —— 结果是对的（同一个值），成本是错的（6 倍 ECS 写）。
     *
     * 判据：循环体只碰 [SharedUniverseWorld] 上的字段时用它；
     * 碰 `viewport` / `dormant` / `dust` / `surface` 时仍走 [skyRigs]。
     */
    private val worldRigs: List<SkyRig>
        get() = if (skyRigs.size <= 1) skyRigs else skyRigs.distinctBy { it.world }

    /** 已建过的宇宙世界数量（Phase 0 打点，只增不减；建窗很稀有，不做节流）。 */
    private var worldCreateCount = 0L

    /**
     * 单次建世界的**最坏**耗时（毫秒）。ANR 的输入是最坏值不是均值：
     * 6 扇窗里只要有一次越过系统阈值就够被杀。
     */
    private var maxWorldCreateMs = 0L

    /**
     * 当前天球姿态（**天球坐标 → Stage 坐标**）；后建的宇宙世界要立刻用上它，
     * 否则新窗会"停在初始星空"。
     *
     * 保存**本项目的纯数学四元数**而不是 SDK `Quat`：行星代理与 T2 窗面投影都要拿它
     * 参与方位换算（`SkyFrameGeometry`），跨到 SDK 类型再换回来只会多一处符号风险。
     * 写 ECS 时再 `toSdkQuat()`。
     */
    private var skyRotation: FlightQuat? = null

    /**
     * 当前**眼睛位置**（米，Stage 坐标）。
     *
     * 由 [followEye] 每帧更新；没喂过之前等于 `playerEyePositionM()`（站立眼高、Stage 原点）。
     * 天球球心、星体公告板法线、星体距离都由它派生 —— 这是"眼睛在哪"的唯一真值，
     * 不要在多处各读一次 `playerEyePositionM()`，否则玩家走动时会出现"一半跟眼、一半不跟"。
     */
    private var eyeWorldM: Vec3 = playerEyePositionM()

    /** 天球因为跟眼而真正写过 ECS 的次数（日志节流与真机验证用）。 */
    private var followMoveCount = 0

    /**
     * 上一次补建缺失图层的时间（纳秒）。
     *
     * 为什么需要节流：补建会走 `MeshResource.createWithMeshModel`（约 0.5 s）。
     * 每帧都试会把帧率打穿，所以每 [SKY_LAYER_REPAIR_INTERVAL_NANOS] 只试一次。
     */
    private var lastLayerRepairNanos = 0L

    /** 天体 impostor 建失败是否已经报过（避免每次抵达都刷一条同样的警告）。 */
    private var bodyImpostorFailureLogged = false

    /**
     * 背景切换闪光壳的**共享球网格**（所有窗共用一份）。
     *
     * 半径取 [skyCoverRadiusM]（0.92 × 天球半径），几何在世界原点，各窗只差实体位置。
     * 材质**不能共用**：不透明度是材质上的属性，而每扇窗的球壳要独立设置。
     */
    private var coverMesh: MeshResource? = null

    /** 当前闪光壳不透明度（0–1）；新开的窗要继承它，否则切换中新开窗会漏出一帧天空。 */
    private var coverOpacity = 0f

    /**
     * 天球球体的**共享网格**（所有窗共用一份，2026-11-06 Phase 1）。
     *
     * ## 为什么可以共用
     *
     * 球半径 [skyRadiusM] 与拓扑在同一个 `PortholeSpace` 生命周期里恒定，球心由各窗的
     * `skyAnchor` 实体承担 —— 几何逐顶点相同，只有 Transform 不同。平台允许
     * `ModelEntity` 共用同一份 `MeshResource`（`orbitRingMesh` / `coverMesh` /
     * `sharedStarPointMesh` 早已这么用，且实测无副作用）。
     *
     * ## 为什么必须共用（BUG-0049）
     *
     * 6 扇窗各建一次 `createSphere`，冷启动单次 445–973 ms、合计数秒，是 ANR 的主要输入。
     * 共用之后这 6 次原生创建退化为 1 次。
     *
     * 所有权在本类：与其它共享网格一样由 [dispose] 关闭，实体不持有它。
     */
    private var skySphereMesh: MeshResource? = null

    /** 共享天球网格是否已建过（只用于打一行"共用生效"的日志，不是状态判断）。 */
    private var skySphereMeshCreated = false

    /** 闪光壳建失败是否已经报过（失败只影响观感：切换仍会发生，只是不藏）。 */
    private var coverFailureLogged = false

    /**
     * 星体（光球 / 日冕 / 日珥）三层网格与两张贴图，**全场景共用一份**。
     *
     * 网格都是**单位几何**，各窗只差实体缩放（见 `star/adapter/StarLayer`）。
     * 共用是必须的：每份 `createWithMeshModel` 约 0.5–1.0 s（KB 06 §7.4.1），
     * 每扇窗各建一份会让多舷窗启动慢好几秒。
     */
    private var starPhotosphereMesh: MeshResource? = null
    private var starCoronaMesh: MeshResource? = null
    private var starProminenceMesh: MeshResource? = null
    private var starCoronaTexture: TextureResource? = null
    private var starAccretionTexture: TextureResource? = null
    private var starProminenceTexture: TextureResource? = null

    /** 当前正在画的那颗恒星（`null` = 这一层没装）。 */
    private var starBody: SkyBody? = null

    /** 星体表面扰动的种子；同一个种子始终给出同一个表面（便于 A/B 对比截图）。 */
    private var starSeed: Long = STAR_DEFAULT_SEED

    /**
     * 当前这份中心天体资源是按哪套**表面**烘出来的。
     *
     * `null` = 还没建过。与 [ensureStarResources] 算出的表面不相等时**必须重建**：
     * 光球的临边昏暗 / 米粒 / 黑子全烘在顶点色里，沿用旧网格就会出现
     * "第二颗星还是第一颗的颜色"；而黑洞 ⇄ 中子星 ⇄ 恒星之间的切换还要换光晕贴图
     * （日冕 ⇄ 吸积盘亮环），只比颜色会漏掉这一层。
     */
    private var starResourcesSurface: CenterBodySurface? = null

    /** 星体建失败是否已经报过（与天体层同样做一次性日志节流）。 */
    private var starLayerFailureLogged = false

    /**
     * 星体当前的**抵达逼近进度**（0 = 远点、1 = 到站）。
     *
     * 阶段 E 起，抵达动画改的是"眼睛到天体的距离"，而不是光球半径：半径恒定、
     * 距离按 [StarApproach] 从起点减到到站，张角序列与旧实现逐帧一致，只有视差变了。
     *
     * 值放在这里而不是只放在每个 `StarLayerEntities` 里：换目标会重建星体层，
     * 新层必须继承当前进度，否则逼近到一半的动画会跳回满尺寸。
     */
    private var starApproachProgress: Float = 1f

    /**
     * 抵达逼近动画已经跑了多少秒；`null` = 没在跑。
     *
     * 用时间而不是逐帧乘以系数：帧率不稳时逐帧推进会得到"先快后慢"的不确定时长。
     */
    private var starArrivalApproachElapsedSeconds: Float? = null

    /**
     * 中心天体三层需要的共享资源。
     *
     * @param photosphereMesh 单位球（顶点色已烘好）
     * @param coronaMesh 半边长 1 的光晕公告板（日冕 / 吸积盘共用同一块几何）
     * @param prominenceMesh 单位圆上的日珥弧板
     * @param coronaTexture 光晕贴图：恒星 / 中子星是日冕，黑洞是吸积盘亮环
     * @param prominenceTexture 日珥贴图
     * @param surface 表面参数（基色 / 日珥开关 / 光晕色都从这里读）
     */
    private class StarResources(
        val photosphereMesh: MeshResource,
        val coronaMesh: MeshResource,
        val prominenceMesh: MeshResource,
        val coronaTexture: TextureResource,
        val prominenceTexture: TextureResource,
        val surface: CenterBodySurface,
    )

    /** 累计补建成功的图层数（日志用；0 表示一次都没缺过）。 */
    private var layerRepairCount = 0

    /**
     * 图层反复建失败的次数（日志节流用）。
     *
     * 补建机制每 0.5 s 重试一次，如果每帧都打一条警告，日志会被刷满而看不到
     * 真正有用的飞行数据。这里前 3 次逐条打（方便定位首次失败原因），
     * 之后每 20 次打一条汇总。
     */
    private var layerBuildFailureCount = 0

    /**
     * 注册"宇宙世界的附加层"（组合根用它把**窗外侧的导航球**挂进每扇窗）。
     *
     * ## 为什么要对已建好的窗补挂
     *
     * 场景里先有窗、后有 rig 是常态：`PortholeSpace` 在资产就绪时创建，
     * 导航球 rig 要等设置与资源都就绪。如果只对"将来"的世界生效，
     * 玩家看到的正是负责人报的那个现象 —— 半径拉到 5 m 后透过舷窗什么都没有。
     *
     * 重复调用是安全的：实现方按世界根实体判重（见 [UniverseWorldDecorator]）。
     *
     * @param decorator 附加层；`null` = 注销（之后新建的窗不再通知）
     */
    fun setWorldDecorator(decorator: UniverseWorldDecorator?) {
        worldDecorator = decorator
        if (decorator == null) return
        universeWorlds.toList().forEach { world ->
            runCatching { decorator.decorate(world) }
                .onFailure {
                    Log.w(
                        TAG_PORTHOLE_SPACE,
                        "PORTHOLE-SPACE: 已有宇宙世界的附加层补挂失败 -> ${it.message}",
                    )
                }
        }
    }

    /**
     * 摘掉一扇窗的宇宙世界：把本类对它的全部引用一起丢掉。
     *
     * ## 为什么必须有这条（BUG-0027）
     *
     * 建世走 [createUniverseWorld]，拆世原先只有整场 [clear] —— 删掉一扇窗之后
     * [skyRigs] / [universeWorlds] / [dustEntities] 仍然握着已 `removeEntity` 的实体，
     * 于是 `applyDustField` / `updateStarDust` / `applySkyOrientation` / `maintainSkyLayers`
     * 每帧继续给死实体写变换（`runCatching` 把异常吞掉，日志上还看不出问题）。
     *
     * ## 约定
     *
     * - 由渲染层（`PortholeScene.removeUniverseWorld`）在建世实体被删**之前**调用。
     * - 只丢引用，**不释放**共享网格 / 贴图：下一扇窗还要用（KB C30 的池子）。
     * - 实体的子树随世界根一起消失，所以不需要逐个 `removeChild`。
     * - 幂等：世界不认识时什么都不做（例如建世中途失败的那扇窗）。
     *
     * @param windowId 这扇窗的记录 id（共享世界下必须按窗注销，不能按世界根）
     */
    fun removeUniverseWorld(windowId: Long) {
        val rig = skyRigs.firstOrNull { it.windowId == windowId } ?: return
        skyRigs.remove(rig)
        // 星尘实体挂在 rig 上、记在 dustEntities 里：两处都要摘，否则每帧还会摆一次
        rig.dust?.let { dustEntities.remove(it) }
        val state = rig.worldState
        state.openWindowCount = (state.openWindowCount - 1).coerceAtLeast(0)
        // 还有窗在用这个世界就只减引用计数：世界根、天球、各层必须留给它们
        if (state.openWindowCount > 0) {
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 摘掉窗口 $windowId，共享世界仍被 ${state.openWindowCount} 扇窗使用",
            )
            return
        }
        sharedWorld = null
        universeWorlds.remove(state.world)
        // 世界级的三层可见性判定随世界一起失效：下一扇窗建出来时是一次"全新收敛"，
        // 必须重新记一行日志（否则删光窗再建窗之后的读数会缺一段，BUG-0050 §6）
        lastAppliedLayerVisibility = null
        // 附加层（例如窗外侧的导航球）按世界根存引用，必须通知它一起丢掉
        runCatching { worldDecorator?.undecorate(state.world) }
            .onFailure {
                Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 宇宙世界的附加层注销失败 -> ${it.message}")
            }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 共享世界已无窗口引用（实体由渲染层删除）")
    }

    /**
     * 窗被改形状 / 缩放 / 拖动后，刷新这扇窗的**窗面位姿**。
     *
     * ## 为什么必须刷
     *
     * [createUniverseWorld] 把 `viewport` 拍进 [SkyRig] 那一刻的副本。玩家把窗拉大之后，
     * 渲染层每帧都在重算 `viewportOf`，而这里还握着旧值，两个后果同时存在：
     * 1. T2 曲壳带按旧边界投影 —— 窗外地表只铺到旧尺寸（窗内边缘空一圈或溢出）；
     * 2. 星尘孔径立体角停在旧值 —— 条数预算不随窗变大（`StarDustAperture`）。
     *
     * ## 约定
     *
     * - 只改数据，不重建实体：窗面尺寸不改变"哪一层挂在哪个实体下"。
     * - 世界不认识时什么都不做（幂等）。
     *
     * @param windowId 这扇窗的记录 id（共享世界下世界根不再唯一标识一扇窗）
     * @param viewport 新窗面位姿；`null` = 这扇窗暂时不参与 T2
     */
    fun updateUniverseViewport(windowId: Long, viewport: WindowViewport?) {
        val rig = skyRigs.firstOrNull { it.windowId == windowId } ?: return
        rig.viewport = viewport
    }

    /**
     * 取（必要时建立）**全场景共用**的天球球面网格。
     *
     * ## 为什么要共用（BUG-0049 · ADR-0017 §5 方案 B）
     *
     * `MeshResource.createSphere` 在冷启动单次 445–973 ms（Phase 0 实测，见 BUG-0049 §3.5），
     * 6 扇窗各建一次就是数秒的主线程占用 —— 这是启动 ANR 的直接输入。
     * 球半径与拓扑在整个 `PortholeSpace` 生命周期里不变（[skyRadiusM] 是构造参数），
     * 球心由各窗自己的 `skyAnchor` 承担，所以几何可以**一个实例被 6 个 `ModelEntity` 引用**。
     *
     * ## 失败时
     *
     * 创建失败返回 `null`，调用方退回"每窗各建一份"的旧路径（`createStarfieldEntity`
     * 内部会自己建）。宁可多花时间也不让整扇窗没有星空。
     *
     * @return 共用球网格；`null` = 建不出来（走旧路径）
     */
    private fun sharedSkySphereMesh(): MeshResource? {
        skySphereMesh?.let { return it }
        val created =
            runCatching {
                    MeshResource.createSphere(
                        SphereOption(skyRadiusM).setTopology(PrimitiveSphereTopology.LATLON)
                    )
                }
                .onFailure {
                    Log.w(
                        TAG_PORTHOLE_SPACE,
                        "PORTHOLE-SPACE: 共用天球网格创建失败（退回每窗一份）-> ${it.message}",
                    )
                }
                .getOrNull()
                ?: return null
        skySphereMesh = created
        if (!skySphereMeshCreated) {
            skySphereMeshCreated = true
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 共用天球网格已建立 半径=${skyRadiusM.round2()}m（后续每扇窗复用）",
            )
        }
        return created
    }

    /**
     * 建一个宇宙世界并加进场景。
     *
     * @param anchorWorldM 窗心（米，Stage 坐标），同时是星空球心
     * @param viewport 窗面位姿（Stage 坐标）。T2 曲壳带的投影必须知道"窗面朝哪、多宽多高"，
     *   所以建窗时一次交给本类；为 null 时该窗不参与 T2（只画天空层）
     * @return 世界根实体；建失败返回 null（调用方降级为占位色）
     */
    fun createUniverseWorld(
        windowId: Long,
        anchorWorldM: Vector3,
        viewport: WindowViewport? = null,
    ): Entity? =
        runCatching {
            // Phase 0 打点（ADR-0017 §5）：建世界是启动 ANR 的尖峰来源，
            // 必须能回答"这一次慢在球体网格还是后面几层"。计时只在这里（建窗很稀有）。
            val worldStartNanos = System.nanoTime()
            // 共享世界（ADR-0017 §10 / Phase 3）：整个世界只建一次，之后每扇窗只登记一个
            // [SkyRig]。世界根摆在 Stage 原点，所以世界局部坐标 = Stage 坐标。
            var worldCreated = false
            val state =
                sharedWorld
                    ?: buildSharedUniverseWorld().also {
                        sharedWorld = it
                        worldCreated = true
                    }
            state.openWindowCount++
            // 建窗时就把天球摆到"当前眼睛"上：否则开窗后的第一帧（以及头姿还没开始的
            // 那段时间）球心还在窗上，玩家是站在球外/贴边看星空的
            val initialAnchorM = SkyEyeAnchor.snap(eyeWorldM)
            state.anchorWorldM = initialAnchorM
            setEntityPosition(state.skyAnchor, (initialAnchorM - state.originM).toVector3())
            val rig =
                SkyRig(
                    windowId = windowId,
                    worldState = state,
                    windowCenterM = anchorWorldM.toVec3(),
                    viewport = viewport,
                )
            skyRigs += rig
            // 背景切换的闪光壳：世界级，只在第一次建世界时挂。
            // 建不出来不影响任何功能 —— 切换照旧发生，只是那一帧可能露一下中间态。
            val coverStartNanos = System.nanoTime()
            if (state.cover == null) state.cover = attachSkyCover(state.skyAnchor)
            val coverCreateMs = (System.nanoTime() - coverStartNanos) / NANOS_PER_MILLISECOND
            val sphereCreateMs = 0L
            // 三层几何（星点 / 晕圈 / 深空）各自独立建，缺一层不影响其余层。
            // 失败时这张表会被 `repairMissingSkyLayers` 补建，见那里的注释。
            // 网格本身全场景共用；第一扇窗那一帧只建球体，三份网格由 `pumpSkyLayers` 分帧补。
            val layersStartNanos = System.nanoTime()
            val layersAttached = attachSkyLayers(rig)
            val layersCreateMs = (System.nanoTime() - layersStartNanos) / NANOS_PER_MILLISECOND

            if (worldCreated) universeWorlds += state.world
            // 附加层（组合根注册的，例如"窗外侧的导航球"）：
            // 失败只记日志 —— 附加层画不出来不该把整扇窗的星空一起带走
            val decoratorStartNanos = System.nanoTime()
            if (worldCreated) {
                worldDecorator?.let { decorator ->
                    runCatching { decorator.decorate(state.world) }
                        .onFailure {
                            Log.w(
                                TAG_PORTHOLE_SPACE,
                                "PORTHOLE-SPACE: 宇宙附加层挂载失败 -> ${it.message}",
                            )
                        }
                }
            }
            val decoratorCreateMs = (System.nanoTime() - decoratorStartNanos) / NANOS_PER_MILLISECOND

            // 星尘网格可能还没建（第一帧飞行前不建，避免建一个空网格）；
            // 已经建好的话，新窗要立刻挂上，否则"飞行中新建的舷窗"里没有星尘
            val dustStartNanos = System.nanoTime()
            val dustAttached = attachStarDustIfReady(rig)
            // 系统天体层：已经抵达过行星系时，新窗也要立刻挂上（否则新窗里没有主星 / 行星）
            attachBodyImpostorIfReady(rig)
            // 虚空星系层：进过虚空档之后新建的窗也要立刻挂上（否则新窗里一片黑）
            attachVoidGalaxiesIfReady(rig)
            // 导航层（轨道弧 / 逃逸圈）：这两层是"按事件刷新"的，只有状态变化时才重建网格。
            // 如果新窗是在它们显示**之后**才建的，就必须在这里补挂 —— 否则那扇窗里
            // 永远看不到轨道弧（用户 2026-11-03 反馈"窗外只有旧的蓝色虚线圈"时，
            // 这类"状态早于窗"的漏挂也是一条独立成因）。
            attachOrbitRingsIfReady(rig)
            state.orbits?.let { setEntityVisible(it, orbitRingsVisible) }
            attachEscapeRingIfReady(rig)
            state.escape?.let { setEntityVisible(it, escapeRingAxis != null) }
            val tailCreateMs = (System.nanoTime() - dustStartNanos) / NANOS_PER_MILLISECOND

            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 登记宇宙世界窗口 at $anchorWorldM window=$windowId " +
                    "新建世界=$worldCreated 天球半径=${skyRadiusM.round2()}m " +
                    "图层=$layersAttached/3 星点=${state.starPoints != null} " +
                    "深空=${state.deepSky != null} 星尘=$dustAttached " +
                    "背景混合=${SKY_BACKGROUND_DRAW_STYLE.blending}",
            )
            // 建窗耗时（Phase 0 打点）：球体 / 其余层 / 总时长三档 + 本次会话最大值。
            // 判据用法：最坏值才是 ANR 的输入，均值会被冷启动那一次淹掉。
            val worldCreateMs = (System.nanoTime() - worldStartNanos) / NANOS_PER_MILLISECOND
            worldCreateCount++
            if (worldCreateMs > maxWorldCreateMs) maxWorldCreateMs = worldCreateMs
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 建窗耗时 总=${worldCreateMs}ms 球体=${sphereCreateMs}ms " +
                    "其余=${worldCreateMs - sphereCreateMs}ms" +
                    "（分层=${layersCreateMs}ms 壳=${coverCreateMs}ms 附加=${decoratorCreateMs}ms " +
                    "尾段=${tailCreateMs}ms）" +
                    " 窗数=${skyRigs.size} 共用世界窗数=${state.openWindowCount} 累计最坏=${maxWorldCreateMs}ms",
            )
            state.world
        }
        .onFailure {
            Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 宇宙世界创建失败 -> ${it.message}")
        }
        .getOrNull()

    /**
     * 建**全场景唯一**的宇宙世界（ADR-0017 §10 / Phase 3）。
     *
     * ## 坐标为什么放在 Stage 原点
     *
     * 旧实现让每个世界根落在"窗心"上，于是所有逐窗内容都写成"窗心局部坐标"。
     * 共享世界之后若仍取某一扇窗的窗心，另外五扇窗的星尘 / 曲壳带四边形就会整体偏移。
     * 把根放到原点之后**世界局部坐标 = Stage 坐标**，逐窗几何的换算退化为零偏移，
     * 而且 `followEye` 的"球心偏移"就是眼睛位置本身。
     *
     * ## 失败
     *
     * 任何一步失败都会抛给 [createUniverseWorld] 的 `runCatching`：世界建不出来时
     * 窗面退回占位色，不会留下半成品世界。
     *
     * @return 世界级装配；建失败时抛异常
     */
    private fun buildSharedUniverseWorld(): SharedUniverseWorld {
        val world =
            Entity().apply {
                setName("UniverseWorld@shared")
                components.set(PortalWorldComponent())
            }
        world.components[TransformComponent::class.java]?.setPosition(Vector3.ZERO)
        content.addEntity(world)

        // 天球自己的根：**所有"天"都挂在它下面，星尘不挂**。
        //
        // 为什么需要这一层：天球要跟着眼睛走（[followEye]，见 `SkyEyeAnchor` 的文件头），
        // 而星尘是**近处**的尘埃、位置按船体坐标给（见 `StarDustMesh`），
        // 跟着眼睛平移就会整片飘到玩家身后。所以世界根固定不动放星尘，天球根单独平移。
        val skyAnchor = Entity().apply { setName("SkyAnchor") }
        world.addChild(skyAnchor)

        // 材质单独持有：`ModelEntity` 没有公开的 `material` 读取接口
        // （`javap` 核对：只有两个构造器），而换贴图要改的就是这个材质。
        //
        // 混合方式必须走 [SKY_BACKGROUND_DRAW_STYLE]（OPAQUE），**不能**用 TRANSPARENT：
        // 这座世界里的所有图层都挂在同一个根实体上、世界坐标完全相同，
        // 半透明队列按"与相机的距离"排序时它们全部并列，谁先画由实现决定；
        // 背景是一张**不透明**的银河全景，一旦排在加法层之后就会把星点/星尘整层盖掉
        // （症状：银河带还在、星点星尘全没，见 `SkyLayerDrawStyle` 的文件头）。
        val skyStyle = SKY_BACKGROUND_DRAW_STYLE
        val skyMaterial = createStarfieldMaterial(texture, skyStyle.blending.toSdkBlending())
        skyMaterial.setDepthWrite(skyStyle.depthWrite)
        val skyEntity =
            createStarfieldEntity(
                texture = texture,
                spec = StarfieldSpec(radiusM = skyRadiusM),
                center = Vector3.ZERO, // 天球根自己已经摆在球心
                material = skyMaterial,
                mesh = sharedSkySphereMesh(),
            )
        skyAnchor.addChild(skyEntity)

        // 天球朝向由 `navigation/SkyFlightRig` 统一施加（飞行姿态 → 天球旋转）：
        // 这里不再自己对准，否则会和飞行姿态叠加成"转两次"。
        skyRotation?.let { rotation -> applyRotation(skyEntity, rotation.toSdkQuat()) }

        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 共享宇宙世界已建立（全场景 1 份）半径=${skyRadiusM.round2()}m " +
                "原点=Stage 零点 背景混合=${skyStyle.blending}",
        )
        return SharedUniverseWorld(
            world = world,
            skyAnchor = skyAnchor,
            sphere = skyEntity,
            sphereMaterial = skyMaterial,
            rotatingEntities = mutableListOf(skyEntity),
        )
    }

    /**
     * 把星点 / 晕圈 / 深空三层挂到一个宇宙世界上（已挂的层跳过）。
     *
     * ## 为什么可以"后补"
     *
     * 这三层都要 `MeshResource.createWithMeshModel`。它在模拟器上会**偶发失败**
     * （资源池紧张，KB C30），失败时旧实现只打一行警告、整次运行就再也没有星点
     * —— 表现正是负责人反复报告的「星光 / 星尘轨迹消失」，而银河带贴图还在
     * （它是 `TextureResource`，走另一条路径，所以窗外仍有“星空图景”）。
     *
     * 所以这里做成**可重复调用**：`applySkyOrientation` / `updateStarDust` 每次被调时
     * 按 [SKY_LAYER_REPAIR_INTERVAL_NANOS] 节流重试一次，成功即停。
     * 网格本身共用（`sharedStarPointMesh` 等只在成功时缓存），所以重试不会重复占显存。
     *
     * @param rig 目标窗的天球装配
     * @return 本次**新挂上**的层数（0 = 没有变化）
     */
    private fun attachSkyLayers(rig: SkyRig): Int {
        var added = 0
        val stars = catalog
        // 虚空档：星点 / 晕圈**不该存在**（HYG 是太阳邻域的星表），所以连补建都跳过。
        // 只隐藏已有的实体不够 —— 补建逻辑下一次节流点就会把它们建回来
        if (!starCatalogSuppressed && stars != null && rig.starPoints == null) {
            if (sharedStarPointMesh != null) {
                addStarPoints(rig.skyAnchor, stars)?.let { entity ->
                    rig.starPoints = entity
                    rig.rotatingEntities += entity
                    skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
                    added++
                }
            } else {
                // 网格还没建：只登记需求，由 `pumpSkyLayers` 下一帧建（见 [requestedSharedLayers]）
                requestedSharedLayers += SharedSkyLayer.STAR_POINTS
            }
        }
        if (!starCatalogSuppressed && stars != null && rig.starHalos == null) {
            if (sharedStarHaloMesh != null) {
                addStarHalos(rig.skyAnchor, stars)?.let { entity ->
                    rig.starHalos = entity
                    rig.rotatingEntities += entity
                    skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
                    added++
                }
            } else {
                requestedSharedLayers += SharedSkyLayer.STAR_HALOS
            }
        }
        // 轻量档星点（世界级）：只在 `prepareLightStarPoints()` 登记过、网格建好后挂一次。
        // 不主动登记 —— 默认关「注视分区」时它一辈子用不到。
        if (!starCatalogSuppressed && stars != null && rig.lightStarPoints == null &&
            sharedStarPointLightMesh != null
        ) {
            addLightStarPoints(rig.skyAnchor)?.let { entity ->
                rig.lightStarPoints = entity
                rig.rotatingEntities += entity
                skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
                added++
            }
        }
        val objects = deepSky
        if (!deepSkySuppressed && objects != null && rig.deepSky == null) {
            if (sharedDeepSkyMesh != null) {
                addDeepSky(rig.skyAnchor, objects)?.let { entity ->
                    rig.deepSky = entity
                    rig.rotatingEntities += entity
                    skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
                    added++
                }
            } else {
                requestedSharedLayers += SharedSkyLayer.DEEP_SKY
            }
        }
        // 新挂上的层按**当前**档位收敛可见性（否则降档期间补建出来的层会以全质量出现，
        // 而且没人会再改它 —— 档位只在下一次切换时才重写）。幂等：没有变化就不写。
        if (added > 0) applyWorldContentTier()
        return added
    }

    /**
     * 逐帧补建**共用天空层网格**（Phase 1.5：把第 1 扇窗剩下的 1 s 摊到多帧）。
     *
     * ## 每次最多建一层
     *
     * 一层网格 = 一次 `createWithMeshModel`（几百毫秒），**内部不可再分**。
     * 所以这里的粒度就是"最多一层/次"，不设毫秒预算 —— 设了也做不到，
     * 假装有预算比没有更糟。
     *
     * ## 建成之后
     *
     * 立刻给**所有**已存在的窗挂上这一层（第 2–6 扇窗此时早已建好世界，只是缺这一层）。
     * 观感上表现为"星空在 2–3 帧内补齐"：第一帧有银河带 + 天球，随后星点、晕圈、深空各到位。
     *
     * ## 失败
     *
     * 不缓存失败、不清请求：按 [SKY_LAYER_REPAIR_INTERVAL_NANOS] 节流重试。
     * 这样资源池抖动之后能自愈（KB C30 的既有策略，见 [maintainSkyLayers]）。
     *
     * @return 本次**建成并挂上**的层数（0 或 1）
     */
    fun pumpSkyLayers(): Int {
        if (requestedSharedLayers.isEmpty()) return 0
        // 只在上一次失败时节流；成功之后立刻可以建下一层（三层会在三帧内补齐）
        if (lastSharedLayerAttemptFailed &&
            System.nanoTime() - lastSharedLayerFailureNanos < SKY_LAYER_REPAIR_INTERVAL_NANOS
        ) {
            return 0
        }
        val layer = requestedSharedLayers.first()
        if (!buildSharedLayerMesh(layer)) {
            lastSharedLayerAttemptFailed = true
            lastSharedLayerFailureNanos = System.nanoTime()
            return 0
        }
        lastSharedLayerAttemptFailed = false
        requestedSharedLayers.remove(layer)
        var attached = 0
        worldRigs.forEach { attached += attachSkyLayers(it) }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 分帧补图层 ${layer.label} 建成 挂到 $attached 处 " +
                "剩余请求=${requestedSharedLayers.size} " +
                "本层最坏=${maxSharedLayerBuildMs[layer] ?: 0}ms",
        )
        return 1
    }

    /**
     * 建出某一层的**共用网格**（不建实体）。
     *
     * 与 [attachSkyLayers] 的分工：这个只负责"贵的部分"（原生网格），
     * 挂实体由 [attachSkyLayers] 完成 —— 于是"建网格"和"每扇窗挂一次实体"可以分开计费。
     *
     * @param layer 要建的层
     * @return `true` = 网格已就绪（本次建成或本来就有）；`false` = 没有数据或建失败
     */
    private fun buildSharedLayerMesh(layer: SharedSkyLayer): Boolean {
        if (sharedLayerMesh(layer) != null) return true
        val startNanos = System.nanoTime()
        val built: MeshResource? =
            runCatching {
                    when (layer) {
                        SharedSkyLayer.STAR_POINTS ->
                            catalog?.let { sharedStarPointMesh(it, SkyLayerRadii.starPointRadiusM(skyRadiusM)) }
                        SharedSkyLayer.STAR_HALOS ->
                            catalog?.let { sharedStarHaloMesh(it, SkyLayerRadii.haloRadiusM(skyRadiusM)) }
                        SharedSkyLayer.DEEP_SKY ->
                            deepSky?.let { sharedDeepSkyMesh(it, SkyLayerRadii.deepSkyRadiusM(skyRadiusM)) }
                        SharedSkyLayer.STAR_POINTS_LIGHT ->
                            catalog?.let {
                                sharedStarPointLightMesh(it, SkyLayerRadii.starPointRadiusM(skyRadiusM))
                            }
                    }
                }
                .onFailure { logLayerBuildFailure(layer.label, it) }
                .getOrNull()
        if (built == null) return false
        val buildMs = (System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND
        val previous = maxSharedLayerBuildMs[layer] ?: 0L
        if (buildMs > previous) maxSharedLayerBuildMs[layer] = buildMs
        return true
    }

    /** 某一层当前握着的共用网格（`null` = 还没建）。 */
    private fun sharedLayerMesh(layer: SharedSkyLayer): MeshResource? =
        when (layer) {
            SharedSkyLayer.STAR_POINTS -> sharedStarPointMesh
            SharedSkyLayer.STAR_HALOS -> sharedStarHaloMesh
            SharedSkyLayer.DEEP_SKY -> sharedDeepSkyMesh
            SharedSkyLayer.STAR_POINTS_LIGHT -> sharedStarPointLightMesh
        }

    /**
     * 给一扇窗挂上**背景切换闪光壳**（[SkyBackdropCover]），失败返回 null。
     *
     * 网格全场景共用一份（[coverMesh]），材质每扇窗一份 —— 因为不透明度是材质上的属性。
     * 新窗要立刻继承当前的 [coverOpacity]：切换进行中新开的窗如果从 0 开始，
     * 那一帧就会露出正在被替换的天空。
     *
     * @param skyAnchor 天球根实体（球壳随天球一起跟眼平移，不随姿态旋转）
     * @return 球壳；建失败时返回 null（**不影响**切换本身，只是不藏中间态）
     */
    private fun attachSkyCover(skyAnchor: Entity): SkyBackdropCover? {
        val mesh =
            coverMesh
                ?: runCatching { createSkyCoverMesh(skyCoverRadiusM(skyRadiusM)) }
                    .onFailure {
                        if (!coverFailureLogged) {
                            coverFailureLogged = true
                            Log.w(
                                TAG_PORTHOLE_SPACE,
                                "PORTHOLE-SPACE: 背景闪光壳网格建立失败 -> " +
                                    "${it.javaClass.simpleName}: ${it.message}（换背景时将不遮挡）",
                            )
                        }
                    }
                    .getOrNull()
                    ?.also { coverMesh = it }
                ?: return null
        val cover =
            runCatching { createSkyCoverEntity(mesh) }
                .onFailure {
                    if (!coverFailureLogged) {
                        coverFailureLogged = true
                        Log.w(
                            TAG_PORTHOLE_SPACE,
                            "PORTHOLE-SPACE: 背景闪光壳实体建立失败 -> ${it.message}（换背景时将不遮挡）",
                        )
                    }
                }
                .getOrNull()
                ?: return null
        cover.setOpacity(coverOpacity)
        skyAnchor.addChild(cover.entity)
        // 装上就报一行：这条日志是"闪光壳真的进场景了"的唯一可判定证据
        // （壳只在切换的 0.3 s 内可见，模拟器截图抓不到它，见 KB C20）
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 背景闪光壳已装上 半径=${skyCoverRadiusM(skyRadiusM).round2()}m " +
                "窗数=${skyRigs.size + 1}",
        )
        return cover
    }
    /**
     * 补建缺失的图层（**失败自愈**），按 [SKY_LAYER_REPAIR_INTERVAL_NANOS] 节流。
     *
     * 触发点选在三个"渲染侧本来就会频繁调用"的入口：姿态应用（[applySkyOrientation]）、
     * 星尘刷新（[updateStarDust]）、以及组合根每帧调用的本方法。
     * 不放进帧循环里的"每帧无条件重建"：失败时每帧一次
     * `MeshResource.createWithMeshModel`（约 0.5 s）会把帧率打穿，所以必须节流。
     *
     * 幂等且几乎零成本（几个字段判断 + 一次 `nanoTime`），可以每帧调。
     */
    fun maintainSkyLayers() {
        if (catalog == null && deepSky == null && skyRigs.none { it.dustMesh != null }) return
        val now = System.nanoTime()
        if (now - lastLayerRepairNanos < SKY_LAYER_REPAIR_INTERVAL_NANOS) return
        lastLayerRepairNanos = now
        var repaired = 0
        skyRigs.forEach { rig ->
            repaired += attachSkyLayers(rig)
            // 星尘是独立网格：网格建好但某个世界没挂上也要补
            if (rig.dust == null && rig.dustMesh != null && attachStarDustIfReady(rig)) repaired++
        }
        if (repaired > 0) {
            layerRepairCount += repaired
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 补建缺失图层 $repaired 个（累计 $layerRepairCount）",
            )
        }
    }

    /**
     * 记录一次图层建失败（日志节流）。
     *
     * 为什么带上异常类名：模拟器上的失败原因既有资源池返回错误，也有
     * `OutOfMemoryError` 这类 JVM 侧错误，只看 message 有时是空串。类名能直接区分
     * 「平台拒绝」和「内存不够」。
     *
     * @param layerName 图层中文名（星点 / 星点晕圈 / 深空 / 星尘）
     * @param error 捕获到的异常；可能为 null（`runCatching` 不会给 null，这里只做防御）
     */
    private fun logLayerBuildFailure(layerName: String, error: Throwable?) {
        layerBuildFailureCount++
        val count = layerBuildFailureCount
        // 前几次逐条打，便于定位首个失败；之后按 20 次取模汇总，避免 2 条/秒刷屏
        if (count > LAYER_FAILURE_VERBOSE_LIMIT && count % LAYER_FAILURE_SUMMARY_EVERY != 0) return
        Log.w(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: ${layerName}建立失败（第 $count 次）" +
                " -> ${error?.javaClass?.simpleName}: ${error?.message}；稍后自动重试",
        )
    }

    /**
     * 设置整个天球的朝向（**飞行姿态的唯一入口**）。
     *
     * @param rotation 天球旋转 `R`（天球坐标 → Stage 坐标）。飞行层的取值是
     *   `skyRotation(state, shake)` = `state.skyRotation · S`，见 `navigation/SkyFlightRig.kt`
     */
    fun applySkyOrientation(rotation: FlightQuat) {
        skyRotation = rotation
        val sdkRotation = rotation.toSdkQuat()
        val eye = eyeWorldM.toVector3()
        // 世界级：共享世界下天球 / 各层只有一份，按窗遍历会重复旋转 6 次同一批实体
        worldRigs.forEach { rig ->
            rig.rotatingEntities.forEach { applyRotation(it, sdkRotation) }
            // 星体三层的四元数是"天球姿态 × 自转"，位置还要按天球方向重算，
            // 必须走自己的合成，不能直接套 rotation
            rig.star?.applySkyOrientation(sdkRotation, eye)
        }
        maintainSkyLayers()
    }

    /**
     * 让天球跟着**眼睛**走（Stage A：天球跟眼）。每帧调一次，代价是几次浮点比较。
     *
     * ## 做什么
     *
     * 把每扇窗的"天球根"平移到眼睛位置（量化到 [SkyEyeAnchor.SNAP_METERS]），
     * 于是所有天空层（银河带球 / 星点 / 晕圈 / 深空 / 天体 impostor / 星体）的**方向**
     * 不再随玩家走动变化 —— 这是"无穷远"应有的行为；同时眼睛永远在球心，
     * 球面翻转再也不会发生（见 `SkyEyeAnchor` 的文件头）。
     *
     * ## 不做什么
     *
     * - **不旋转**：朝向归 [applySkyOrientation]（飞行姿态）管，两件事混在一起会转两次。
     * - **不动星尘**：星尘挂在世界根上、按船体坐标摆，跟眼会让它整片飘走（见建窗处的注释）。
     * - **不动星体层的距离设计值以外的量**：星体半径与距离一起按 `eyeDistanceM` 重算，
     *   所以张角不变（`StarLayerLayout` 的文件头）。
     *
     * @param newEyeWorldM 眼睛位置（米，Stage 坐标）；非有限值会被 `SkyEyeAnchor` 压成 0
     * @return 本次是否真的写了 ECS（`true` 表示有窗的天球被移动过）
     */
    fun followEye(newEyeWorldM: Vec3): Boolean {
        eyeWorldM = newEyeWorldM
        val targetAnchorM = SkyEyeAnchor.snap(newEyeWorldM)
        val eye = newEyeWorldM.toVector3()
        var moved = 0
        // 世界级：共享世界下天球根只有一个，按窗遍历会重复写 6 次同一个位置
        worldRigs.forEach { rig ->
            // 世界休眠 = **每一扇**用它的窗都在视锥外。只要还有一扇醒着就必须跟眼，
            // 否则醒着的那扇会看到球心停在旧位置（球面翻转 / 星星随走动漂移）。
            val worldDormant = worldFullyDormant(rig.worldState)
            if (worldDormant) return@forEach
            if (!SkyEyeAnchor.needsMove(rig.anchorWorldM, targetAnchorM)) return@forEach
            rig.anchorWorldM = targetAnchorM
            setEntityPosition(rig.skyAnchor, (targetAnchorM - rig.worldState.originM).toVector3())
            // 星体层的局部位置是"世界位置 − 天球球心"，球心一变必须重算，
            // 否则恒星会跟着球心平移（看上去像"走到哪颗星都跟着你"）
            rig.star?.moveSkyRoot(targetAnchorM.toVector3())
            moved++
        }
        if (moved > 0) {
            followMoveCount++
            // 只在前几次与每 [FOLLOW_LOG_EVERY] 次打日志：走动时这条每秒会出现好几次，
            // 逐条打会把飞行数据挤出 logcat
            if (followMoveCount <= FOLLOW_LOG_VERBOSE_LIMIT || followMoveCount % FOLLOW_LOG_EVERY == 0) {
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "PORTHOLE-SPACE: 天球跟眼 -> ${targetAnchorM.describe()} " +
                        "窗数=$moved 累计写入=$followMoveCount",
                )
            }
        }
        return moved > 0
    }

    /**
     * 这个世界的**所有**窗是不是都在休眠档。
     *
     * 共享世界下天球 / 各层只有一份，"休眠"只能是**世界级**结论：
     * 只要还有一扇窗醒着，天球就得跟眼、图层就得更新，否则醒着的那扇会看到
     * 球心停在旧位置（星星随走动漂移）或图层停在旧朝向。
     *
     * @param state 世界级装配
     * @return `true` = 用它的每一扇窗都休眠（没有窗也按休眠处理）
     */
    private fun worldFullyDormant(state: SharedUniverseWorld): Boolean {
        var hasWindow = false
        skyRigs.forEach { rig ->
            if (rig.worldState !== state) return@forEach
            hasWindow = true
            if (!rig.dormant) return false
        }
        return hasWindow
    }

    /** 当前眼睛位置（米，Stage 坐标）；星体公告板与包住判据都用它。 */
    fun eyeWorldM(): Vec3 = eyeWorldM

    /**
     * 标记哪些窗进入**休眠档**（视锥 + R 度之外，见 `ADR-0017`）。
     *
     * ## 由谁判、由谁写
     *
     * 判定在 `PortholeScene.cullInactiveWindows`（它拿得到窗面位姿与头朝向），
     * 本类只接收结论 —— 单一所有者：档位只有组合根这一个写入方，
     * 避免"渲染层说休眠、宇宙层还醒着"的半档状态。
     *
     * ## 休眠期间本类省掉什么
     *
     * - [followEye] 不再为这扇窗写天球根位置（每帧 6 次 ECS 写里的一大部分）；
     * - [applyDustField] 不再为这扇窗摆星尘实体；
     * - [showSurfaceView] 整扇跳过曲壳带光栅化（一次 15–20 ms 主线程；Portal 已关、
     *   窗面已换成玻璃，画出来也看不见 —— 见 `surfaceRasterDecision`）。
     *
     * 星尘重烘由 `StarDustRig` 侧跳过（它拿 [dormantWindowFlags]），
     * 唤醒时按 `bakeForced` 立刻补一份几何，不会出现"转回来星尘跳一下"。
     *
     * @param dormantWindowIds 进入休眠档的窗 id 集合（`PortholeScene` 判出来的）；
     *   不在这里 = 该窗活跃。共享世界下**不能**按世界根判档：6 扇窗共用同一个世界根，
     *   按世界判会把整片星空一起休眠
     */
    fun setDormantWindows(dormantWindowIds: Set<Long>) {
        // 快路径：没有变化时不打日志、不遍历写——这条每帧都会调
        var changed = 0
        skyRigs.forEach { rig ->
            val dormant = rig.windowId in dormantWindowIds
            if (rig.dormant != dormant) {
                rig.dormant = dormant
                changed++
            }
        }
        if (changed > 0) {
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 活跃度更新 -> 休眠窗=${dormantWindowIds.size} 变化=$changed",
            )
        }
    }

    /**
     * 逐窗的休眠标记，顺序 = [starDustWindowFrames]（= [skyRigs] 的顺序）。
     *
     * 组合根把它喂给 `StarDustRig.advance`：休眠窗不参与 40 Hz 轮转重烘，
     * 唤醒时强制补烘一次。
     */
    fun dormantWindowFlags(): List<Boolean> = skyRigs.map { it.dormant }

    /**
     * 设置哪些窗处于**外周档**（B 档）。
     *
     * 与 [setDormantWindows] 同一套写法（只在变化时记日志），但它**不碰** Portal：
     * B 档窗照常渲染，只在星尘重烘频率上降档。
     *
     * @param peripheralWindowIds 外周档的窗 id 集合（`PortholeScene` 判出来的）；
     *   不在集合里 = A 档
     */
    fun setPeripheralWindows(peripheralWindowIds: Set<Long>) {
        var changed = 0
        skyRigs.forEach { rig ->
            val peripheral = rig.windowId in peripheralWindowIds
            if (rig.peripheral != peripheral) {
                rig.peripheral = peripheral
                changed++
            }
        }
        if (changed > 0) {
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 内容档更新 -> 外周窗=${peripheralWindowIds.size} 变化=$changed",
            )
        }
    }

    /**
     * 逐窗的外周标记，顺序 = [starDustWindowFrames]（= [skyRigs] 的顺序）。
     *
     * 组合根把它喂给 `StarDustRig.advance`：外周窗的重烘间隔放宽到 10 Hz。
     */
    fun peripheralWindowFlags(): List<Boolean> = skyRigs.map { it.peripheral }

    /**
     * 设置**世界级内容档**（[WorldContentTier]，ADR-0017 §6.5）。
     *
     * ## 为什么世界级只能按"全局条件"切
     *
     * Phase 3 之后星点 / 晕圈 / 深空是**一份实体**、被所有窗的 Portal 面共同引用，
     * 所以做不到"只给外周那扇窗降配"。组合根先把逐窗档位汇总成
     * [`WorldContentTierGate`] 的结论（本帧没有任何 A 档窗）再喂进来。
     *
     * ## 落地的两个旋钮
     *
     * | 档 | 星点 | 晕圈 |
     * | --- | --- | --- |
     * | [WorldContentTier.FULL] | 全量网格（5.0 等，约 1638 颗） | 可见 |
     * | [WorldContentTier.LIGHT] | 轻量网格（4.0 等，约 500 颗） | **隐藏** |
     *
     * 轻量网格还没建好时**只关晕圈**并把星点留在全量档（宁可少降，也不要为了降档
     * 在主线程现建一份网格 —— 那是一次几百毫秒的卡顿）。
     *
     * 只切可见性，不重建任何网格：所以来回切是廉价的，可以在"转头看窗"那一帧立刻回全质量。
     *
     * ## 它不是唯一的写入方，但 `applyWorldContentTier` 是
     *
     * 图层是**分帧补建**的：档位切到 LIGHT 之后，星点层可能还没挂上来。所以
     * [attachSkyLayers]（新层挂上）与 [setStarCatalogVisible]（虚空档切换）都会再调一次
     * [applyWorldContentTier] 收敛 —— 判定集中在 [skyLayerVisibility] 这个纯函数里，
     * 所有路径算出的结果一致，重复调用无副作用（BUG-0051）。
     *
     * @param tier 目标档位
     * @return 档位真的变了返回 `true`
     */
    fun setWorldContentTier(tier: WorldContentTier): Boolean {
        if (tier == worldContentTier) return false
        worldContentTier = tier
        applyWorldContentTier()
        return true
    }

    /** 当前世界级内容档（调试读数用）。 */
    fun worldContentTierOf(): WorldContentTier = worldContentTier

    /**
     * 曲壳带光栅化的累计读数（`render gaze` 的尾巴）；不在 T2 带里时返回 `null`。
     *
     * 输出形如 `曲壳带光栅化：画 120、外周节流省 60、休眠跳过 30（共省 42%）`。
     * 分母 = 真的画了 + 外周节流 + 休眠跳过：三者在同一轮里互斥，加起来才是"本来要画几扇"。
     * **必须取两次读数再求差**：这些都是累计值，直接看没有意义。
     */
    fun surfaceRasterStatsOf(): String? {
        if (!surfaceViewActive) return null
        val saved = surfaceThrottleCount + surfaceDormantSkipCount
        val total = surfaceRasterCount + saved
        val savedPercent = if (total > 0L) saved * 100L / total else 0L
        return "曲壳带光栅化：画 $surfaceRasterCount、外周节流省 $surfaceThrottleCount、" +
            "休眠跳过 $surfaceDormantSkipCount（共省 $savedPercent%）"
    }

    /**
     * 预建**轻量档星点网格**（开「注视分区」时调用一次）。
     *
     * 只有开了分区才可能出现 B 档窗，也就才可能用到轻量星点。默认关的时候不建、
     * 不占显存、不多花一帧启动时间。
     *
     * 重复调用是幂等的（已建 / 已排队都不会重复登记）。
     */
    fun prepareLightStarPoints() {
        if (sharedStarPointLightMesh != null || worldRigs.any { it.lightStarPoints != null }) return
        if (catalog == null || starCatalogSuppressed) return
        requestedSharedLayers += SharedSkyLayer.STAR_POINTS_LIGHT
    }

    /**
     * 把 [worldContentTier] 与 [starCatalogSuppressed] 落到星点 / 晕圈 / 轻量星点的可见性上。
     *
     * ## 它是这三层可见性的**唯一写者**
     *
     * 旧实现由三处各写一半：本函数写"档位"、[attachSkyLayers] 挂新层时按档位写一次、
     * [setStarCatalogVisible] 又自己写一遍。三处各有一套条件，于是出现
     * 「降档期间补建出来的全量星点永远可见」（补建那一刻按档位写对了，可下一次
     * 档位没变 ⇒ 本函数不再被调用 ⇒ 没人把它收回去）、
     * 「从虚空档回来把所有星点一起打开」（`visible` 覆盖了档位判断）这类
     * 取决于"谁最后写"的缺陷（BUG-0051）。
     *
     * 现在：谁需要它被重新收敛，就调它一次；它自己按当前状态算全量结果并**幂等**写入。
     *
     * ### 判定收在一处
     *
     * [skyLayerVisibility] 是纯函数（单测直接钉住），本函数只负责"取状态 → 应用 → 记一行日志"。
     *
     * ### 日志只在结果变化时打
     *
     * 补建路径现在每挂一层就会调本函数，若每次都打日志，一次建窗会刷三行同样的
     * "世界内容档=FULL"。按 [lastAppliedLayerVisibility] 去重，读数才可比。
     */
    private fun applyWorldContentTier() {
        // 虚空档（`starCatalogSuppressed`）下星表来的三层本来就该消失：降档逻辑不能把它们打开
        val starCatalogAllowed = !starCatalogSuppressed
        var applied: SkyLayerVisibility? = null
        worldRigs.forEach { rig ->
            val visibility =
                skyLayerVisibility(
                    tier = worldContentTier,
                    lightStarPointsReady = rig.lightStarPoints != null,
                    starCatalogAllowed = starCatalogAllowed,
                )
            rig.starPoints?.let { setEntityVisible(it, visibility.fullStarPoints) }
            rig.starHalos?.let { setEntityVisible(it, visibility.starHalos) }
            rig.lightStarPoints?.let { setEntityVisible(it, visibility.lightStarPoints) }
            if (applied == null) applied = visibility
        }
        // 没有窗时也记一次"判定结果"，否则删光窗再建窗时日志会缺一段，读数对不上
        val logged =
            applied ?: skyLayerVisibility(
                tier = worldContentTier,
                lightStarPointsReady = false,
                starCatalogAllowed = starCatalogAllowed,
            )
        if (logged == lastAppliedLayerVisibility) return
        lastAppliedLayerVisibility = logged
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 世界内容档=${worldContentTier.name}" +
                "（星点=${
                    when {
                        !logged.fullStarPoints && logged.lightStarPoints -> "限额"
                        !logged.fullStarPoints && !logged.lightStarPoints -> "关"
                        worldContentTier == WorldContentTier.LIGHT -> "全量（轻量网格未就绪）"
                        else -> "全量"
                    }
                } 晕圈=${if (logged.starHalos) "开" else "关"}）",
        )
    }


    /**
     * 设置背景切换闪光壳的不透明度（0–1）。组合根每帧把
     * [`SkyBackdropTransition.coverOpacity`] 喂进来。
     *
     * ## 为什么由外部驱动而不是本类自己跑状态机
     *
     * 切换的**触发**发生在组合根（换画质 / 换剖面），而"什么时候算资产就绪"也只有
     * 组合根知道（它才拿着那张 `TextureResource`）。本类只负责"把不透明度写进材质"，
     * 于是快门时机与资产管理留在同一处，不会两边各跑一份时间表。
     *
     * 没有窗时是空操作；不透明度变化小于 [COVER_OPACITY_STEP] 时不写材质
     * （上升/下降沿每帧都在变，真正需要省的是"保持盖满"的那段：1.5 s 内几十帧都写一次
     * 是白写的 ECS 更新）。
     *
     * @param opacity 不透明度；非有限值被忽略（保留上一帧的值）
     */
    fun setSkyCoverOpacity(opacity: Float) {
        if (!opacity.isFinite()) return
        val next = opacity.coerceIn(0f, 1f)
        if (abs(next - coverOpacity) < COVER_OPACITY_STEP) return
        coverOpacity = next
        worldRigs.forEach { it.cover?.setOpacity(next) }
    }

    /**
     * 换星空贴图（4K ⇄ 8K 热切换）。
     *
     * 只改材质的基色贴图，**不重建实体、不重建 mesh**：重建会让所有窗闪一下，
     * 而且会丢掉已经建好的星点层。
     *
     * ## 旧贴图必须由调用方 `close()`
     *
     * GPU 贴图占的是 `com.pico.spatial.runtime` 的**独立内存池**（KB C30），
     * 不在应用堆里：`TextureResource` 不被 `close()` 就一直是占着的，
     * 4K 一张 33 MB、8K 一张 134 MB，来回切几次就把池子吃满。
     * 同一个实例还可能同时喂给场景穹顶，所以**本类不关**它，
     * 只把"上一张是谁"交出去，由调用方在**两个消费者都换完**之后关。
     *
     * @param newTexture 新的银河带贴图
     * @return 被替换下来的旧贴图（调用方负责 `close()`）；没有变化时为 `null`
     */
    fun replaceSkyTexture(newTexture: TextureResource): TextureResource? {
        val previous = texture
        texture = newTexture
        worldRigs.forEach { rig ->
            runCatching { rig.sphereMaterial.setBaseColorTexture(newTexture) }
                .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 换贴图失败 -> ${it.message}") }
        }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 星空贴图已替换，共用世界=${worldRigs.size}")
        return previous.takeIf { it !== newTexture }
    }

    /**
     * 按剖面开关**星点 / 晕圈**两层。
     *
     * ## 为什么"关"要连补建一起关
     *
     * 这两层允许后补（资源池偶发失败，见 [attachSkyLayers]），补建由
     * `applySkyOrientation` 每 0.5 s 节流触发。只把实体隐藏、不告诉补建逻辑，
     * 它下一次节流点就会把层建回来 —— 表现是"进虚空几帧后星星又出现了"。
     *
     * @param visible true = 照片档（星点该在）；false = 虚空档（HYG 不该存在）
     */
    fun setStarCatalogVisible(visible: Boolean) {
        if (starCatalogSuppressed == !visible) return
        starCatalogSuppressed = !visible
        // 不在这里各写一半：星点 / 晕圈 / 轻量星点三层全部交给唯一写者去收敛
        // （旧实现直接写 `visible`，从虚空档回来会把限额档的星点一起打开，BUG-0051）
        applyWorldContentTier()
        // 从虚空档回来：被抑制期间没建出来的层现在要补上（补建完会再收敛一次可见性）
        if (visible) worldRigs.forEach { attachSkyLayers(it) }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 星点层${if (visible) "恢复" else "关闭（虚空档：HYG 是太阳邻域的星表）"}" +
                " 窗数=${skyRigs.size}",
        )
    }

    /**
     * 按剖面开关**深空层**（程序化档关闭）。
     *
     * ## 为什么要单独一个开关
     *
     * 程序化档的天图是"那个星系内部的弥散星光"，而 OpenNGC 的每个天体都是
     * **从地球测到的方向与距离**。把 M31 画到另一个星系的天上，是这套系统里
     * 最容易被一眼看穿的错误。所以程序化档不是调暗、而是**不放这一层**。
     * 与星点层一样，隐藏实体之外还要让补建逻辑跳过，否则节流点会把它建回来。
     *
     * @param visible true = 照片 / 虚空档（深空该在）；false = 程序化档
     */
    fun setDeepSkyVisible(visible: Boolean) {
        if (deepSkySuppressed == !visible) return
        deepSkySuppressed = !visible
        worldRigs.forEach { rig ->
            rig.deepSky?.let { setEntityVisible(it, visible) }
        }
        // 从程序化档回来：被抑制期间没建出来的层现在要补上
        if (visible) worldRigs.forEach { attachSkyLayers(it) }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 深空层${if (visible) "恢复" else "关闭（程序化档：星表方向是地球视角）"}" +
                " 共用世界=${worldRigs.size}",
        )
    }

    /**
     * 设置深空层的亮度倍数（剖面切换时由组合根调）。
     *
     * ## 为什么只能在切换时调
     *
     * 亮度是**顶点色**的一部分（`DeepSkyMesh` 把它乘在颜色里），改它就要重算 2068 个
     * 天体 × 4 个顶点的颜色，然后 `replaceWithMeshModel`。这是毫秒级操作，
     * 但**不是每帧能做的事** —— 只允许在"进 / 出虚空"这种一次性事件里调。
     *
     * 网格还没建出来时只记住倍数：之后 [sharedDeepSkyMesh] 建的时候直接用新值，
     * 不需要先建一张错的再改。
     *
     * @param scale 亮度倍数（> 0）；与当前值相差小于 [BRIGHTNESS_SCALE_STEP] 时忽略
     */
    fun setDeepSkyBrightness(scale: Float) {
        if (!scale.isFinite() || scale <= 0f) return
        if (abs(scale - deepSkyBrightnessScale) < BRIGHTNESS_SCALE_STEP) return
        deepSkyBrightnessScale = scale
        val mesh = sharedDeepSkyMesh ?: return
        val objects = deepSky ?: return
        val radiusM = SkyLayerRadii.deepSkyRadiusM(skyRadiusM)
        val model = createDeepSkyMeshModel(objects, radiusM, scale)
        runCatching { mesh.replaceWithMeshModel(model, deepSkyBoundingBox(radiusM)) }
            .onFailure {
                Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 深空亮度替换失败 -> ${it.message}")
                return
            }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 深空亮度 ×${"%.2f".format(scale)} 天体=${objects.objects.size}",
        )
    }

    /**
     * 换上虚空档的**团成员星系**（一个网格、一次 draw call）。
     *
     * ## 与系统天体层的区别
     *
     * 系统天体（主星 / 行星）在抵达行星系时出现；本层只在**不在任何星系内**时出现，
     * 两者不会同时有意义 —— 但实现上互不相干（不同实体、不同网格），
     * 所以哪一层先建都不影响另一层。
     *
     * ## 失败不阻断
     *
     * 建不出来（资源池拒绝）时只少这一层：纯黑底照旧成立，深空层照旧在。
     * 这比"因为星系画不出来就不进虚空档"合理得多。
     *
     * @param galaxies 星系列表（`VoidSkyLayout.galaxiesOf` 的输出）；空列表 = 清空
     */
    fun showVoidGalaxies(galaxies: List<VoidGalaxy>) {
        if (galaxies.isEmpty()) {
            clearVoidGalaxies()
            return
        }
        val radiusM = voidGalaxyRadiusM(SkyLayerRadii.deepSkyRadiusM(skyRadiusM))
        val model = createVoidGalaxyMeshModel(galaxies, radiusM)
        val existing = voidGalaxyMesh
        voidGalaxies = galaxies
        if (existing == null) {
            val mesh =
                runCatching { createVoidGalaxyMesh(model, radiusM) }
                    .onFailure { logLayerBuildFailure("虚空星系", it) }
                    .getOrNull()
                    ?: return
            voidGalaxyMesh = mesh
            worldRigs.forEach { attachVoidGalaxiesIfReady(it) }
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 虚空星系层已装上 星系=${galaxies.size} " +
                    "顶点=${model.positions.size} 共用世界=${worldRigs.count { it.voidGalaxies != null }} " +
                    "半径=${radiusM.round2()}m",
            )
            return
        }
        // 换团：原地替换顶点，不重建资源（create 约 0.5 s，replace 是毫秒级）
        runCatching { existing.replaceWithMeshModel(model, voidGalaxyBoundingBox(radiusM)) }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 虚空星系网格替换失败 -> ${it.message}") }
        // 网格可能是在窗建好之前建的：补挂到还没挂上的窗
        worldRigs.forEach { attachVoidGalaxiesIfReady(it) }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 虚空星系层已切换 星系=${galaxies.size} 顶点=${model.positions.size} " +
                "共用世界=${worldRigs.count { it.voidGalaxies != null }}",
        )
    }

    /**
     * 隐藏虚空星系层（回到照片档时调）。
     *
     * 只隐藏实体、**不关网格**：同一个团来回进出时，隐藏再显示是一帧的事，
     * 关掉再建要付一次 `createWithMeshModel`（约 0.5 s）。网格由 [dispose] 统一关闭。
     */
    fun clearVoidGalaxies() {
        if (voidGalaxies.isEmpty() && voidGalaxyMesh == null) return
        voidGalaxies = emptyList()
        worldRigs.forEach { rig -> rig.voidGalaxies?.let { setEntityVisible(it, false) } }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 虚空星系层已隐藏")
    }

    /**
     * 换上"抵达的那个目标"的天体（行星系的主星 + 行星，或星系 / 星系团的核心 + 成员），或清空。
     *
     * ## 调用时机
     *
     * 只在**抵达事件**之后调用（`PortholeEditorHost` 判定 `WarpEvent.ARRIVED`），
     * 不是每帧调用。天体的角位置是显示约定、不随时间演化，所以没有每帧更新的理由。
     * 具体摊成什么由 `SystemSkyLayout`（行星系）与 `GalacticSkyLayout`（星系 / 星系团）决定，
     * 本类只负责"把一份纯数据画成一个网格"。
     *
     * ## 与其余天空层的关系
     *
     * 本层挂在**天球旋转列表**里（与星点 / 深空同一批），所以船转向时它跟着转；
     * 但它的球半径最小（[SkyLayerRadii.bodyImpostorRadiusM]），永远画在星系与恒星前面 ——
     * 行星在系统内，是最近的一层。
     *
     * @param bodies 天体列表（主星在前）；空列表 = 清空这一层（离开行星系时用）
     */
    fun showSkyBodies(bodies: List<SkyBody>) {
        if (bodies.isEmpty()) {
            clearSkyBodies()
            return
        }
        // 行星系中心天体（恒星 / 中子星 / 黑洞）的角径超过"纸板能撑住的上限"时改用真球，
        // 见 showCenterBodySphere。阈值见 SPHERE_STAR_MIN_HALF_ANGLE_DEG（2°）：抵达时半角 14°，
        // 远景层的星系成员只有 0.6°，两者都不落在"看不出差别"的模糊带上。
        val lead = bodies.firstOrNull()
        if (lead != null &&
            lead.kind.isSystemCenter &&
            lead.halfAngleDegrees > SPHERE_STAR_MIN_HALF_ANGLE_DEG
        ) {
            showCenterBodySphere(lead)
            return
        }
        showBodyImpostors(bodies)
    }

    /**
     * 系内超巡 / 近域每帧更新窗外天体：**角径保真径向压缩** + **T1 行星球面代理**。
     *
     * ## 与 [showSkyBodies] 的分工
     *
     * `showSkyBodies` 负责到站首次挂球 / 切 impostor（可 detach）。
     * 近域必须走本方法：只写 Transform；半角 ≥ 12° 的行星升格为 [SphereProxy]（S2）。
     *
     * 设计约定：**所有天体类型都允许降落**；本轮中心体仍用星体三层、行星用 T1 代理，
     * 各类型登陆视觉留后续单独规划。
     *
     * @param bodies [SystemSkyFromCruise] 摊出的天体（主星在前）
     * @param centerRadiusAu 中心天体物理半径（AU）
     * @param centerDistanceAu 船到中心距离（AU）
     * @param arrivalDistanceAu 到站落点距（AU）
     * @param system 行星系（行星 BodyScale / 代理用）
     * @param cruise 当前语义船位
     */
    fun updateCruiseSkyBodies(
        bodies: List<SkyBody>,
        centerRadiusAu: Double,
        centerDistanceAu: Double,
        arrivalDistanceAu: Double,
        system: PlanetarySystem,
        cruise: SystemCruiseState,
    ) {
        if (bodies.isEmpty()) {
            clearSkyBodies()
            clearPlanetSphereProxies()
            return
        }
        val lead = bodies.first()
        val arrivalRenderM = arrivalRenderDistanceM()
        // ---- 中心天体的球是**眼睛锚定**的（`StarLayerLayout` 用 `眼睛 + 方向 × 距离`）----
        // 所以间隙必须按"眼睛 → 窗平面"来算，而不是固定的 0.35 m：
        // 眼睛在窗后 `eyeToSkyRootM` 米，球面一旦比窗平面更近，整个房间就落在球内，
        // 玩家看到的是恒星内表面。判据：球面停在窗平面之后 0.35 m ⇒ 眼睛净空 = 窗距 + 0.35。
        val eyeToSkyRootM = windowPlaneDistanceM()
        val centerEyeClearanceM =
            eyeToSkyRootM + CelestialDepthCompression.MIN_EYE_CLEARANCE_M
        val placement =
            CelestialDepthCompression.placementOf(
                radiusAu = centerRadiusAu,
                distanceAu = centerDistanceAu,
                arrivalDistanceAu = arrivalDistanceAu,
                arrivalRenderDistanceM = arrivalRenderM,
                // 最远只放到天球壳内九成：再远就出天球，会被背景壳挡住
                maxRenderDistanceM = skyRadiusM * SKY_BODY_DEPTH_FRACTION,
                minEyeClearanceM = centerEyeClearanceM,
            )
        val displayLead =
            lead.copy(halfAngleDegrees = placement.halfAngleDegrees.toFloat().coerceAtLeast(0.001f))
        skyBodies = bodies.mapIndexed { index, body ->
            if (index == 0) displayLead else body
        }

        val useCenterSphere =
            displayLead.kind.isSystemCenter &&
                placement.halfAngleDegrees > SPHERE_STAR_MIN_HALF_ANGLE_DEG.toDouble()

        if (useCenterSphere) {
            if (skyRigs.none { it.star != null }) {
                showCenterBodySphere(displayLead)
            }
            val direction = displayLead.direction.toVector3()
            worldRigs.forEach { rig ->
                val star = rig.star ?: return@forEach
                val windowArrivalM = star.approach.arrivalDistanceM
                val windowPlacement =
                    CelestialDepthCompression.placementOf(
                        radiusAu = centerRadiusAu,
                        distanceAu = centerDistanceAu,
                        arrivalDistanceAu = arrivalDistanceAu,
                        arrivalRenderDistanceM = windowArrivalM,
                        maxRenderDistanceM = skyRadiusM * SKY_BODY_DEPTH_FRACTION,
                        minEyeClearanceM = centerEyeClearanceM,
                    )
                star.setRenderPlacement(
                    distanceM = windowPlacement.renderDistanceM,
                    radiusM = windowPlacement.renderRadiusM,
                    skyDirection = direction,
                )
            }
            starBody = displayLead
            // 判据行：眼睛净空 = 渲染距 − 半径。必须 ≥ 眼到窗距 + 0.35 m，
            // 否则房间落在球内、玩家看到的是恒星内表面（2026-11-03 用户截图）。
            val eyeClearanceM = placement.renderDistanceM - placement.renderRadiusM
            val windowPlaneM = windowPlaneDistanceM()
            val previous = lastCenterPlacementLog
            val changed =
                previous == null ||
                    kotlin.math.abs(previous.first - placement.renderDistanceM) > 0.01 * previous.first ||
                    kotlin.math.abs(previous.second - placement.renderRadiusM) > 0.01 * previous.second
            if (changed) {
                lastCenterPlacementLog =
                    Triple(placement.renderDistanceM, placement.renderRadiusM, eyeClearanceM)
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "PORTHOLE-SPACE: 中心天体摆位 ${"%.2f".format(placement.physicalHalfAngleDegrees)}°(物理) " +
                        "距=${"%.2f".format(placement.renderDistanceM)}m " +
                        "半径=${"%.2f".format(placement.renderRadiusM)}m " +
                        "眼净空=${"%.2f".format(eyeClearanceM)}m " +
                        "眼到窗=${"%.2f".format(windowPlaneM)}m " +
                        (if (eyeClearanceM >= windowPlaneM) "球面在窗外" else "▲球面插进房间"),
                )
            }
        } else {
            // 中心体角径过小：从真球退回 impostor。
            // **这里只拆球** —— 行星代理与中心体怎么画无关（离恒星远的行星照样能占满视野），
            // 旧实现在这里 `clearPlanetSphereProxies()` 并整表 impostor，导致行星永远进不了 T1。
            detachStarLayer()
        }

        // 行星：≥ T1（12°）走球面代理；更小的仍 impostor。
        // 与上面的中心体分支解耦：两件事的判据不同（中心体看自身角径，行星看各自角距）。
        val planetBodies = bodies.drop(1)
        val proxyLabels = updatePlanetSphereProxies(system, cruise, planetBodies)
        val impostorPlanets = planetBodies.filter { it.label !in proxyLabels }
        // 中心体没有走真球时，它自己也必须留一张 impostor，否则窗外少了中心天体
        val impostorBodies =
            (if (useCenterSphere) emptyList() else listOf(displayLead)) + impostorPlanets
        if (impostorBodies.isNotEmpty()) {
            replaceBodyImpostorsWithoutDetachingStar(impostorBodies)
        } else {
            worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, false) } }
        }
    }

    /**
     * 把半角 ≥ T0→T1 边界的行星升格为球面代理；返回已代理的 label 集合。
     *
     * 网格按 label+细分缓存；每帧只改位置/缩放。近域落点用该行星「表面间隙」对齐壳，
     * 不用主星到站距（避免深度错位）。
     */
    private fun updatePlanetSphereProxies(
        system: PlanetarySystem,
        cruise: SystemCruiseState,
        planetBodies: List<SkyBody>,
    ): Set<String> {
        val active = HashSet<String>()
        // 本帧激活代理的读数（天体 / 细分 / 半角 / 渲染距 / 半径），只在集合变化时打一行
        val activeDetails = ArrayList<String>()
        val centers = SystemSkyFromCruise.planetCentersLocalAu(system)
        val arrivalRenderM = arrivalRenderDistanceM()
        // 球面必须停在窗平面之后：眼睛在窗后这么多米（天球根跟着眼睛走，
        // 所以不能拿天球根量，见 windowPlaneDistanceM）
        val windowPlaneM = windowPlaneDistanceM()
        val ship = cruise.positionAu()
        // 注视锥（ADR-0012）：本帧"在锥内"的 `行星@窗` 集合，用于变化沿日志
        val gazeInside = HashSet<String>()
        // 本帧所有达到 T1 的 `行星@窗`：成员资格表只保留它们，其余的一律丢弃
        val gazeCandidates = HashSet<String>()
        system.planets.forEachIndexed { index, planet ->
            val sky = planetBodies.find { it.label == planet.name } ?: return@forEachIndexed
            // T2 窗面贴图正在画这颗天体：不要再建 / 显示 3D 代理。
            // 但仍要把 label 记进 `active`，否则调用方会把它当成"没代理"退回 impostor 贴片，
            // 于是窗里同时出现"贴图地表 + 远处一颗贴片太阳"。
            if (sky.label == surfaceViewBodyLabel) {
                active += sky.label
                return@forEachIndexed
            }
            if (sky.halfAngleDegrees < SurfaceBandSpec.T0_T1_BOUNDARY_DEG) return@forEachIndexed
            // ---- 注视锥过滤（逐窗）：锥外的那扇窗不建 / 不显示代理 ----
            // 锥轴是**该窗朝外的法线**（不是船头）：见 isPlanetInsideWindowGazeCone 的注释。
            val rigsSeeing = skyRigs.indices.filter { rigIndex ->
                isPlanetInsideWindowGazeCone(rigIndex, sky)
            }
            rigsSeeing.forEach { gazeCandidates += gazeKey(sky.label, it) }
            if (rigsSeeing.isEmpty()) return@forEachIndexed
            gazeInside += rigsSeeing.map { gazeKey(sky.label, it) }
            val center = centers.getOrNull(index) ?: return@forEachIndexed
            // 最低带半径：气巨 / 冰巨取**云顶**（参考壳 × 1.02），岩质取固体半径。
            // 与逼停 / 刷回 / T2 地平线同一个数（`PlanetLanding`），差一层就会"球比地表小一圈"。
            val radiusAu = PlanetLanding.surfaceRadiusAuOf(planet)
            val dx = (ship.x - center.x).toDouble()
            val dy = (ship.y - center.y).toDouble()
            val dz = (ship.z - center.z).toDouble()
            val distAu = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-9)
            val planetArrivalAu =
                (radiusAu + SurfaceProximity.clearanceAu(radiusAu)).coerceAtLeast(1e-9)
            val placement =
                CelestialDepthCompression.placementOf(
                    radiusAu = radiusAu,
                    distanceAu = distAu,
                    arrivalDistanceAu = planetArrivalAu,
                    arrivalRenderDistanceM = arrivalRenderM,
                    // 球心推远不能出天球壳：出了会被背景壳挡住/穿出窗口
                    maxRenderDistanceM = skyRadiusM * SKY_BODY_DEPTH_FRACTION,
                    // 球面必须停在**窗平面之后**：眼睛在窗后 `windowPlaneM` 米，
                    // 只留 0.35 m 的话整个房间会落在球内（2026-11-03 用户截图）
                    minEyeClearanceM =
                        windowPlaneM + CelestialDepthCompression.MIN_EYE_CLEARANCE_M,
                )
            // 细分按**物理**半角选档（不受眼钳制影响），避免近表面反复重建网格
            val physicalHalfAngleRad =
                CelestialDepthCompression.halfAngleRadOf(radiusAu, distAu)
            val subdivision = SphereProxy.subdivisionForHalfAngle(physicalHalfAngleRad)
            val cacheKey = "${planet.name}#$subdivision"
            val meshCache =
                planetProxyMeshes[cacheKey]
                    ?: run {
                        // 视觉档决定"最低带半径"和"顶点色怎么来"（`PlanetLanding`，阶段 L0）：
                        // 气巨 / 冰巨的球面必须是条带壳，不能沿用岩质的海陆顶点色。
                        val profile = PlanetLanding.profileOf(planet)
                        val body = PlanetLanding.bodyScaleOf(planet).copy(radiusM = profile.surfaceRadiusM)
                        val sunDirectionBody = DoubleVec3(0.0, 0.0, 1.0)
                        val meshData =
                            if (profile.displacementEnabled) {
                                SphereProxy.build(
                                    subdivision = subdivision,
                                    field = TerrainHeightField.forBody(body),
                                    body = body,
                                    sunDirection = sunDirectionBody,
                                )
                            } else {
                                SphereProxy.buildBandedShell(
                                    subdivision = subdivision,
                                    body = body,
                                    sunDirection = sunDirectionBody,
                                )
                            }
                        val resource =
                            runCatching {
                                    createSphereProxyResource(meshData, "PlanetProxy-${planet.name}")
                                }
                                .onFailure { logLayerBuildFailure("行星球面代理", it) }
                                .getOrNull()
                                ?: return@forEachIndexed
                        PlanetProxyMeshCache(subdivision, resource).also {
                            planetProxyMeshes[cacheKey] = it
                        }
                    }
            active += sky.label
            val dir = sky.direction.normalized()
            val distanceM = placement.renderDistanceM
            val radiusM = placement.renderRadiusM
            // 行星代理挂在**天球根**下，而天球根跟着眼睛走（`followEye`），
            // 所以 `distanceM` 本来就是**眼睛到球心**，日志不要再做二次换算。
            val eyeDistanceM = distanceM
            // **天球方向必须先乘天球姿态**：代理是"每个天体一个实体"，位置不会因为
            // 实体自身的四元数而改变。旧实现直接把天球方向当房间方向写进 Transform，
            // 于是转向时球停在原方位、只有地表跟着姿态自转（2026-11-03 用户报告）。
            val local = SkyFrameGeometry.localPositionM(dir, skyRotation ?: FlightQuat.IDENTITY, distanceM)
            val detail = StringBuilder()
                .append("${sky.label}@细分$subdivision")
                .append(" 物理角径=${"%.2f".format(placement.physicalHalfAngleDegrees)}°")
                .append(" 渲染角径=${"%.2f".format(placement.halfAngleDegrees)}°")
                .append(" 眼距=${"%.2f".format(eyeDistanceM)}m 半径=${"%.2f".format(radiusM)}m")
                .append(" 眼净空=${"%.2f".format(eyeDistanceM - radiusM)}m")
                .append(" 眼到窗=${"%.2f".format(windowPlaneDistanceM())}m")
                // 方位（Stage 单位向量，已乘天球姿态）：转向时这个三元组必须变，
                // 而上面的眼距 / 半径必须不变 —— 这就是 BUG-0001 的日志判据
                // （天球方向漏乘 R 时方位恒定、只有表面在转）
                .append(" 方位=${"%.3f".format(local.x / distanceM)}")
                .append("/${"%.3f".format(local.y / distanceM)}")
                .append("/${"%.3f".format(local.z / distanceM)}")
                .append(" 窗=$rigsSeeing")
            activeDetails += detail.toString()
            // 世界级：共享世界下代理实体只有**一份**，挂到（唯一）世界装配上。
            // 注视锥仍按窗判 —— "有没有哪扇窗看得见"决定要不要造这份几何；
            // 造出来之后所有窗看到的是同一份。
            worldRigs.firstOrNull()?.let { rig ->
                ensurePlanetProxyEntity(rig, sky.label, meshCache.mesh, subdivision)
                val entity = rig.planetProxies[sky.label] ?: return@forEachIndexed
                entity.components[TransformComponent::class.java]?.apply {
                    setPosition(local.toVector3())
                    setScaleVector(Vector3(radiusM.toFloat(), radiusM.toFloat(), radiusM.toFloat()))
                }
                setEntityVisible(entity, true)
            }
        }
        // 隐藏本帧未激活的代理：世界级一份，"还有没有任一扇窗的锥里有它"用 label 判
        worldRigs.forEach { rig ->
            rig.planetProxies.forEach { (label, entity) ->
                val stillSeen = gazeInside.any { it.startsWith("$label@") }
                if (!stillSeen) setEntityVisible(entity, false)
            }
        }
        // 注视锥变化沿日志：只在"哪些 窗 × 行星 在锥内"变化时打一行（稳态不刷屏）。
        // 模拟器截不到空间层（KB C20），这是唯一能证明"转向真的改了代理集合"的判据。
        if (gazeInside != lastGazeInsideLabels) {
            lastGazeInsideLabels = gazeInside
            Log.i(
                TAG_PORTHOLE_SPACE,
                "GAZE-CONE: 锥内=${gazeInside.size} ${gazeInside.sorted()} " +
                    "半角=${"%.0f".format(GazeConeLod.DEFAULT_HALF_ANGLE_DEG)}°" +
                    " 窗轴=${skyRigs.mapNotNull { it.viewport }.joinToString(",") { viewport ->
                        "%.2f/%.2f/%.2f".format(
                            -viewport.normalAxis.x,
                            -viewport.normalAxis.y,
                            -viewport.normalAxis.z,
                        )
                    }}",
            )
        }
        // 已被清出 T1 / 离开本层的行星不再保留成员资格：下一次进锥必须从"锥外"重新开始，
        // 否则会继承上一轮的停留计时（表现为"刚进带就立刻闪掉"）
        gazeMemberships.keys.retainAll(gazeCandidates)

        // 集合变化时打一行：阶段 V 的日志判据（模拟器截不到空间层，KB C20）
        if (active != lastActivePlanetProxyLabels) {
            lastActivePlanetProxyLabels = active
            if (active.isEmpty()) {
                Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 行星球面代理 全部隐藏（无 ≥12° 行星）")
            } else {
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "PORTHOLE-SPACE: 行星球面代理 激活=${active.size} 窗数=" +
                        "${worldRigs.count { rig -> rig.planetProxies.keys.any { it in active } }}" +
                        " ${activeDetails.joinToString(" | ")}",
                )
            }
        }
        return active
    }

    /**
     * 这颗行星是否落在**第 [rigIndex] 扇窗的注视锥**内（带回滞 + 最短停留）。
     *
     * ## 锥轴为什么是"窗朝外的法线"，而不是船头
     *
     * ADR-0012 写的是"头朝向"。在本项目里，**头朝向就是"透过哪扇窗看"**：
     * 舷窗固定在舱壁上，玩家靠转向改变窗外内容，头就对着窗。
     *
     * 而且 `FlightState.headingDirection()` **不能**直接当 Stage 轴用：它返回的是
     * `A · forward`（虚拟的天球朝向），而本函数要比较的天体方向已经乘过
     * `R = P · A⁻¹`（天球 → Stage）。两者跨坐标系相比，偏航 40° 会算出 80°
     * （相当于把转向放大一倍），舷窗本身倾斜（`P ≠ I`）时更不对应任何一扇窗。
     *
     * 窗法线在 Stage 里是**固定的**，天体方向随姿态转，所以"窗法线 → 天体"的夹角
     * 才是"这扇窗现在看得到谁"的正确判据；多扇窗各自一个锥，互不覆盖。
     * 这条坐标系约定由 `GazeConeFrameTest` 锁住。
     *
     * ## 坐标与降级
     *
     * 天体方向先经 [SkyFrameGeometry.stageDirection] 乘天球姿态（天球 → Stage），
     * 与窗法线同坐标系再比。**没有窗面位姿的窗不参与过滤**（返回 true）：锥过滤只是
     * 省顶点预算的优化，拿不到窗位姿时必须退回"全升格"，不能把天体藏掉。
     *
     * @param rigIndex [skyRigs] 的下标（就是"第几扇窗"）
     * @param sky 本帧的天体（方向在天球坐标）
     * @return true = 这扇窗可以升格 / 保持代理；false = 保持 impostor
     */
    private fun isPlanetInsideWindowGazeCone(rigIndex: Int, sky: SkyBody): Boolean {
        val viewport = skyRigs.getOrNull(rigIndex)?.viewport ?: return true
        val skyToStage = skyRotation ?: FlightQuat.IDENTITY
        val stageDirection = SkyFrameGeometry.stageDirection(sky.direction, skyToStage)
        // 窗外方向 = 窗法线反向（`WindowViewport.normalAxis` 指向房间内侧，见其注释）
        val outward = Vec3(-viewport.normalAxis.x.toFloat(), -viewport.normalAxis.y.toFloat(), -viewport.normalAxis.z.toFloat())
        val membership =
            gazeMemberships.getOrPut(gazeKey(sky.label, rigIndex)) { GazeConeMembership() }
        val angle = GazeConeLod.angleRadOf(outward.toDoubleVec3(), stageDirection.toDoubleVec3())
        return membership.update(angle, System.nanoTime() * NANOS_TO_SECONDS)
    }

    /** 注视锥成员资格的 key：`行星 label@窗序号`（两个维度都必须进 key，否则多窗会互相覆盖）。 */
    private fun gazeKey(label: String, rigIndex: Int): String = "$label@$rigIndex"

    /**
     * 保证**这一扇窗**有该行星的代理实体；细分换档时重建
     * （`createWithMeshModel` 贵，只在 4↔5 跨档时发生）。
     *
     * @param rig 目标窗
     * @param label 行星名（与 [SkyBody.label] 一致）
     * @param mesh 已缓存的单位球网格
     * @param subdivision 当前细分级别
     */
    private fun ensurePlanetProxyEntity(rig: SkyRig, label: String, mesh: MeshResource, subdivision: Int) {
        val existing = rig.planetProxies[label]
        if (existing != null && rig.planetProxySubdivisions[label] == subdivision) {
            return
        }
        if (existing != null) {
            runCatching { rig.skyAnchor.removeChild(existing) }
            rig.rotatingEntities.remove(existing)
            rig.planetProxies.remove(label)
        }
        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = createSphereProxyMaterial())
                        .apply { setName("PlanetProxy-$label") }
                }
                .onFailure { logLayerBuildFailure("行星球面代理实体", it) }
                .getOrNull()
                ?: return
        rig.skyAnchor.addChild(entity)
        rig.rotatingEntities += entity
        // 新建的代理必须**立刻**套上当前天球姿态：它的地表纹理在实体局部坐标里，
        // 四元数不写的话会停在"天球 = Stage"的旧朝向上，转一次头才突然对齐。
        skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
        rig.planetProxies[label] = entity
        rig.planetProxySubdivisions[label] = subdivision
    }

    /** 摘掉所有行星球面代理实体（不关网格缓存，下一次进 T1 还要用）。 */
    private fun clearPlanetSphereProxies() {
        worldRigs.forEach { rig ->
            rig.planetProxies.values.forEach { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                rig.rotatingEntities.remove(entity)
            }
            rig.planetProxies.clear()
            rig.planetProxySubdivisions.clear()
        }
        // 清空实体后集合必须归零，否则下一次激活的"变化沿"判定会漏掉
        lastActivePlanetProxyLabels = emptySet()
    }

    /**
     * 显示 / 刷新 **T2 曲壳带**：窗外是一整片地表，而不是一个球。
     *
     * ## 为什么到了这一带必须换一种画法
     *
     * T1 的球面代理受 `SKY_BODY_DEPTH_FRACTION` 限制，舷窗实测最多画到约 27.7° 半角 ——
     * 再往里，球心就得出天球壳，只能回收角径。真实 T2 的窗内是**铺满整窗的地表**，
     * 贴片 / 球面代理都表达不了。
     *
     * ## 做法：逐纹素射线 → 一张贴图
     *
     * [SurfaceViewRasterizer] 从眼睛出发，穿过窗面每个纹素打一条射线，与**平均球面**求交，
     * 再交给 [painter] 上色。于是"地表在放大"是算出来的：纹素地距随高度下降，
     * 带限门槛（山脉 2.5 km、米粒 1,000 km）在正确的物理高度上淡入细节。
     *
     * ## 为什么不每帧刷新
     *
     * 128×59 一次光栅化实测 15–20 ms（模拟器主线程）。下降到 5 m 之前窗内的图像变化很慢
     * （飞船在 T2 带里每帧只移动米级），所以按 [SURFACE_VIEW_MIN_INTERVAL_MS]（200 ms）
     * 抽帧，中间的帧复用上一张贴图 —— 肉眼看到的是一张连续放大的图，而不是抖动的噪点。
     *
     * ## 按逐窗档位抽帧（ADR-0017 §6.5）
     *
     * | 档 | 判据 | 行为 |
     * | --- | --- | --- |
     * | A 注视 | 注视区内 | 每 [SURFACE_VIEW_MIN_INTERVAL_MS] 画一次（5 Hz） |
     * | B 外周 | 注视区外、视锥内 | 时间与隔帧两条判据都满足才画（上限 2.5 Hz） |
     * | C 休眠 | Portal 已关、窗面是玻璃 | **整扇跳过**（画出来看不见，一次 15–20 ms 是纯浪费） |
     *
     * 判定收在 [surfaceRasterDecision] 这个纯函数里，四个分支都有单测。
     *
     * @param painter 地表着色器（岩质 / 气巨 / 光球，由组合根据天体类型选）
     * @return 本次是否真的上传了一帧新图像（抽帧时会返回 false）
     */
    fun showSurfaceView(painter: SurfaceViewPainter, bodyLabel: String): Boolean {
        surfaceViewActive = true
        surfaceViewBodyLabel = bodyLabel
        val mesh = ensureSurfaceViewQuadMesh() ?: return false
        surfaceViewFrameIndex++
        val frameIndex = surfaceViewFrameIndex
        val nowNanos = System.nanoTime()
        // `Long.MIN_VALUE` 是"还没画过"的哨兵：直接相减会整数溢出成负数（判据全反），所以单独处理
        val elapsedNanos =
            if (lastSurfaceViewRasterNanos == Long.MIN_VALUE) {
                Long.MAX_VALUE
            } else {
                nowNanos - lastSurfaceViewRasterNanos
            }
        val refresh = surfaceViewFirstFramePending || elapsedNanos >= SURFACE_VIEW_MIN_INTERVAL_NANOS
        var uploaded = false
        var readout: SurfaceViewImage? = null
        // 天球姿态对所有窗是同一个（`applySkyOrientation` 是 Space 级入口），
        // 所以每次刷新只取一次；`null` = 还没套过姿态，按"天球 = Stage"兜底。
        val skyToStage = skyRotation ?: FlightQuat.IDENTITY
        val eyeStageM = DoubleVec3(eyeWorldM.x.toDouble(), eyeWorldM.y.toDouble(), eyeWorldM.z.toDouble())
        var rasterizedWindows = 0
        var throttledPeripheralWindows = 0
        var dormantSkippedWindows = 0
        skyRigs.forEach { rig ->
            val viewport = rig.viewport ?: return@forEach
            val entry = ensureSurfaceWindowEntry(rig, mesh, viewport) ?: return@forEach
            setEntityVisible(entry.entity, true)
            if (!refresh && entry.slot.hasTexture) return@forEach
            // **逐窗**抽帧（ADR-0017 §6.5）：曲壳带是每窗一块四边形、各窗成本独立
            // （一次光栅化 15–20 ms），所以档位必须逐窗判。
            // 判据是纯函数（`surfaceRasterDecision`），四个分支都有单测锁。
            val lastNanos = surfaceRasterNanosByWindow[rig.windowId]
            val lastFrame = surfaceRasterFrameByWindow[rig.windowId]
            val decision =
                surfaceRasterDecision(
                    dormant = rig.dormant,
                    peripheral = rig.peripheral,
                    hasTexture = entry.slot.hasTexture,
                    // 从没画过 ⇒ 视为"很久以前"。**不要**用 `Long.MIN_VALUE`：
                    // `nowNanos - Long.MIN_VALUE` 会整数溢出成负数，判据全反。
                    elapsedNanos = if (lastNanos == null) Long.MAX_VALUE else nowNanos - lastNanos,
                    framesSinceLastRaster =
                        if (lastFrame == null) Long.MAX_VALUE else frameIndex - lastFrame,
                )
            when (decision) {
                SurfaceRasterDecision.SKIP_DORMANT -> {
                    // C 档：Portal 已关、窗面已换玻璃，画出来看不见，但仍要付 15–20 ms 主线程
                    dormantSkippedWindows++
                    surfaceDormantSkipCount++
                    return@forEach
                }
                SurfaceRasterDecision.THROTTLE_PERIPHERAL -> {
                    // 只统计**真的被省下来**的那次（没贴图的窗本来就必画，已在判据里 DRAW）
                    throttledPeripheralWindows++
                    surfaceThrottleCount++
                    return@forEach
                }
                SurfaceRasterDecision.THROTTLE_CADENCE -> return@forEach
                SurfaceRasterDecision.DRAW -> Unit
            }
            val widthPx = SURFACE_VIEW_BASE_WIDTH_PX
            val heightPx =
                (widthPx * (viewport.halfHeightM / viewport.halfWidthM))
                    .toInt()
                    .coerceIn(SURFACE_VIEW_MIN_HEIGHT_PX, SURFACE_VIEW_MAX_HEIGHT_PX)
            // 窗面位姿换到**天球坐标**再光栅化：`painter.centerDirectionUnit` 是天球方向，
            // 两者必须在同一坐标系。留在 Stage 的话，"转向"根本不会改变射线与球心的夹角，
            // 整窗会永远糊满地表 —— 用户报的"天体在视角方位不动、无法飞离星球"。
            val image =
                SurfaceViewRasterizer.render(
                    eyeM = DoubleVec3.ZERO,
                    viewport =
                        SkyFrameGeometry.skyFrameViewport(
                            eyeM = eyeStageM,
                            viewport = viewport,
                            skyToStage = skyToStage,
                        ),
                    painter = painter,
                    widthPx = widthPx,
                    heightPx = heightPx,
                )
            readout = image
            if (entry.slot.upload(image)) uploaded = true
            surfaceRasterNanosByWindow[rig.windowId] = nowNanos
            surfaceRasterFrameByWindow[rig.windowId] = frameIndex
            surfaceRasterCount++
            rasterizedWindows++
        }
        if (refresh) {
            lastSurfaceViewRasterNanos = nowNanos
            surfaceViewFirstFramePending = false
        }
        val latest = readout
        if (latest != null) {
            val text = latest.describe()
            if (text != lastSurfaceViewReadout) {
                lastSurfaceViewReadout = text
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "SURFACE-VIEW: 曲壳带窗面 $text 窗数=" +
                        "${skyRigs.count { it.surface != null }} 刷新=本帧 " +
                        "（本帧画 $rasterizedWindows 扇、外周节流省 $throttledPeripheralWindows 扇、" +
                        "休眠跳过 $dormantSkippedWindows 扇；" +
                        "全质量 ${SURFACE_VIEW_MIN_INTERVAL_MS}ms、外周 ${SURFACE_VIEW_PERIPHERAL_INTERVAL_MS}ms" +
                        " 或隔 ${SURFACE_VIEW_PERIPHERAL_FRAME_GAP - 1} 帧）",
                )
            }
        }
        return uploaded
    }

    /**
     * 退出 **T2 曲壳带**：隐藏窗面四边形（保留贴图与材质，下一次进带不用重建）。
     *
     * 贴图不在这里关：它只占几十 KB，而反复 `TextureResource.create` 会把渲染池
     * 切成碎片（KB C30）。真正的释放统一在 [dispose]。
     */
    fun hideSurfaceView() {
        if (!surfaceViewActive && skyRigs.none { it.surface != null }) return
        surfaceViewActive = false
        surfaceViewBodyLabel = null
        lastSurfaceViewRasterNanos = Long.MIN_VALUE
        surfaceViewFirstFramePending = true
        lastSurfaceViewReadout = null
        surfaceRasterNanosByWindow.clear()
        surfaceRasterFrameByWindow.clear()
        skyRigs.forEach { rig -> rig.surface?.let { setEntityVisible(it.entity, false) } }
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-VIEW: 曲壳带窗面已隐藏（退回贴片 / 球面代理）")
    }

    /** 窗外当前是否在画 T2 曲壳带（日志与调试用）。 */
    fun hasSurfaceView(): Boolean = skyRigs.any { it.surface != null } && surfaceViewActive

    /**
     * T1 球面代理**角径保真**的上限（度），以及 T2 窗面贴图的接管阈值。
     *
     * 代理的球心必须留在天球壳里（`skyRadiusM × SKY_BODY_DEPTH_FRACTION`），
     * 越靠近天体，保角径所需的球心距 `c / (1 − sinθ)` 越大；到某个角径就顶到壳深，
     * 再往里只能回收角径 —— 玩家看到"天体不再变大"。
     *
     * 所以**一超出保真范围就切 T2 贴图**，而不是等固定的 60°：
     * 60° 是物理分带边界（`SurfaceBandSpec.T1_T2_BOUNDARY_DEG`，同时是升档锁的判据），
     * 而"什么时候该换画法"取决于房间尺度（眼到窗、天球壳），不是一个固定角。
     *
     * 夹在 `[T0→T1, T1→T2]` 之间：
     * - 下限：T1 代理还没开始画，无带可切；
     * - 上限：60° 之后怎么算都该是 T2（球面代理在那一带必然失真）。
     */
    fun surfaceShellHandoverDeg(): Double =
        CelestialDepthCompression.maxFaithfulHalfAngleDeg(
            minEyeClearanceM =
                windowPlaneDistanceM() + CelestialDepthCompression.MIN_EYE_CLEARANCE_M,
            maxRenderDistanceM = skyRadiusM * SKY_BODY_DEPTH_FRACTION,
        ).coerceIn(SurfaceBandSpec.T0_T1_BOUNDARY_DEG, SurfaceBandSpec.T1_T2_BOUNDARY_DEG)

    /**
     * 取（必要时建）T2 窗面四边形网格。
     *
     * 与其它层不同，**失败不缓存**：下一次进带还会再试一次
     * （资源池紧张时 `createWithMeshModel` 会偶发失败，KB C30）。
     */
    private fun ensureSurfaceViewQuadMesh(): MeshResource? {
        surfaceViewQuadMesh?.let { return it }
        val mesh =
            runCatching { createSurfaceViewQuadResource() }
                .onFailure { logLayerBuildFailure("曲壳带窗面网格", it) }
                .getOrNull()
                ?: return null
        surfaceViewQuadMesh = mesh
        // 网格刚建出来：已经存在的窗要立刻能挂上（否则要等下一次重建窗口）
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-VIEW: 曲壳带窗面网格已建立")
        return mesh
    }

    /**
     * 为一扇窗建 T2 窗面实体（已建则直接返回）。
     *
     * 变换直接由 [WindowViewport] 给出：位置 = 窗心（世界根就在窗心，所以局部为 0）、
     * 旋转 = `(right, up, normal)` 三轴、缩放 = `(2×半宽, 2×半高, 1)`。
     * 四边形是单位 1×1，所以缩放就是窗的真实米数。
     */
    private fun ensureSurfaceWindowEntry(
        rig: SkyRig,
        mesh: MeshResource,
        viewport: WindowViewport,
    ): SurfaceWindowEntry? {
        rig.surface?.let { return it }
        val slot = createSurfaceWindowMaterialSlot() ?: return null
        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = slot.material)
                        .apply { setName("SurfaceShellBand") }
                }
                .onFailure { logLayerBuildFailure("曲壳带窗面实体", it) }
                .getOrNull()
                ?: return null
        val basis =
            FlightQuat.quatFromBasis(
                xAxis = Vec3(
                    viewport.rightAxis.x.toFloat(),
                    viewport.rightAxis.y.toFloat(),
                    viewport.rightAxis.z.toFloat(),
                ),
                yAxis = Vec3(
                    viewport.upAxis.x.toFloat(),
                    viewport.upAxis.y.toFloat(),
                    viewport.upAxis.z.toFloat(),
                ),
                zAxis = Vec3(
                    viewport.normalAxis.x.toFloat(),
                    viewport.normalAxis.y.toFloat(),
                    viewport.normalAxis.z.toFloat(),
                ),
            )
        entity.components[TransformComponent::class.java]?.apply {
            // 世界根在 Stage 原点 ⇒ 世界局部坐标 = Stage 坐标，直接用窗面中心。
            // 旧实现在窗心建世界，所以这里是 `Vector3.ZERO`（共享世界后必须改，否则
            // 所有窗的曲壳带四边形都会叠在房间原点、只剩最后一张可见）。
            setPosition((viewport.centerM.toVec3() - rig.worldState.originM).toVector3())
            setQuaternion(basis.toSdkQuat())
            setScaleVector(
                Vector3(
                    (2.0 * viewport.halfWidthM).toFloat(),
                    (2.0 * viewport.halfHeightM).toFloat(),
                    1f,
                ),
            )
        }
        rig.world.addChild(entity)
        // 注意：**不进** rotatingEntities —— 图像按 Stage 位姿算，跟着天球转会立刻错位
        val entry = SurfaceWindowEntry(entity, slot)
        rig.surface = entry
        return entry
    }

    /**
     * 眼睛到**窗平面**的距离（米）。
     *
     * ## 为什么不能拿天球根来量
     *
     * 天球根是**跟着眼睛走**的（`followEye` → `SkyEyeAnchor`），所以
     * `|天球根 − 眼睛| ≈ 0`。2026-11-03 的日志实测就是 `眼到窗=0.00m`。
     * 而玩家真正隔着的是一堵墙：`rig.windowCenterM`（窗心）恒定不动。
     *
     * ## 为什么这个数决定天体能不能画
     *
     * 舷窗只渲染窗外的世界。天体球面一旦比窗平面更近，它就插进房间里，
     * 玩家看到的是一层贴在脸前 0.35 m 的"内表面" —— 既像"在恒星内部"，
     * 又因为距离恒定而永远不变大（2026-11-03 用户截图）。
     *
     * @return 距离（米）；没有窗时返回 0（退化成旧行为）
     */
    private fun windowPlaneDistanceM(): Double {
        // 共享世界下所有窗共用一套天球 / 天体：净空必须按**最近的那扇窗**算。
        // 取任意一扇（旧实现）会让球面插进另一扇更近的窗里 —— 玩家在那一扇里
        // 看到的是球的内表面（BUG-0001 那一类"恒星内部"观感）。
        var nearest = Double.MAX_VALUE
        skyRigs.forEach { rig ->
            val dx = (rig.windowCenterM.x - eyeWorldM.x).toDouble()
            val dy = (rig.windowCenterM.y - eyeWorldM.y).toDouble()
            val dz = (rig.windowCenterM.z - eyeWorldM.z).toDouble()
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            if (distance.isFinite() && distance > 0.0 && distance < nearest) nearest = distance
        }
        return if (nearest == Double.MAX_VALUE) 0.0 else nearest
    }

    /**
     * 当前窗的到站渲染距（米）：眼睛 → 窗锚 + 天球半径，与 [showCenterBodySphere] 同式。
     */
    private fun arrivalRenderDistanceM(): Double {
        val rig = skyRigs.firstOrNull() ?: return skyRadiusM.toDouble()
        val eye = eyeWorldM
        val dx = (rig.anchorWorldM.x - eye.x).toDouble()
        val dy = (rig.anchorWorldM.y - eye.y).toDouble()
        val dz = (rig.anchorWorldM.z - eye.z).toDouble()
        val distance = sqrt(dx * dx + dy * dy + dz * dz) + skyRadiusM
        return if (distance.isFinite() && distance > 0.0) distance else skyRadiusM.toDouble()
    }

    /**
     * 只替换天体 impostor 网格，**不** [detachStarLayer]。
     *
     * 超巡真球仍在时用来刷新行星盘；`showBodyImpostors` 会拆球，不能用。
     *
     * @param bodies 通常是行星列表（不含中心真球）
     */
    private fun replaceBodyImpostorsWithoutDetachingStar(bodies: List<SkyBody>) {
        if (bodies.isEmpty()) return
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM)
        val model = createBodyImpostorMeshModel(bodies, radiusM)
        val existing = bodyImpostorMesh
        if (existing == null) {
            val mesh =
                runCatching { createBodyImpostorMesh(model, radiusM) }
                    .onFailure { error ->
                        if (!bodyImpostorFailureLogged) {
                            bodyImpostorFailureLogged = true
                            logLayerBuildFailure("系统天体", error)
                        }
                    }
                    .getOrNull()
                    ?: return
            bodyImpostorMesh = mesh
            worldRigs.forEach { attachBodyImpostorIfReady(it) }
        } else {
            runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 巡航行星网格替换失败 -> ${it.message}")
                }
            worldRigs.forEach { attachBodyImpostorIfReady(it) }
        }
        worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, true) } }
    }

    /**
     * 把天体画成 impostor 四边形（原 [showSkyBodies] 的实现，只服务"小角径"情形）。
     *
     * @param bodies 天体列表（主星在前）
     */
    private fun showBodyImpostors(bodies: List<SkyBody>) {
        // 从"星体球"切回四边形时，球会留在窗外一整块挡住画面
        detachStarLayer()
        skyBodies = bodies
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM)
        // 模型建一次、两处共用：既喂给平台，也用来打"到底画了多少几何"的日志。
        // 天体层能不能看见只能靠人眼（KB C20），所以顶点数与首个天体的视直径必须留在日志里：
        // 下次报"前方没有天体"时，先看这行是"没画出来"还是"画小了"
        val model = createBodyImpostorMeshModel(bodies, radiusM)
        val existing = bodyImpostorMesh
        if (existing == null) {
            val mesh =
                runCatching { createBodyImpostorMesh(model, radiusM) }
                    .onFailure { error ->
                        if (!bodyImpostorFailureLogged) {
                            bodyImpostorFailureLogged = true
                            logLayerBuildFailure("系统天体", error)
                        }
                    }
                    .getOrNull()
                    ?: return
            bodyImpostorMesh = mesh
            worldRigs.forEach { attachBodyImpostorIfReady(it) }
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 天体层已装上 天体数=${bodies.size} 顶点=${model.positions.size} " +
                    "共用世界=${worldRigs.count { it.bodies != null }} 半径=${radiusM.round2()}m" +
                    describeFirstBody(bodies),
            )
            return
        }
        // 换系统：原地替换顶点，不重建资源（create 约 0.5 s，replace 是毫秒级）
        runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 天体网格替换失败 -> ${it.message}") }
        // 网格可能是在窗建好之前建的：补挂到还没挂上的窗
        worldRigs.forEach { attachBodyImpostorIfReady(it) }
        worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, true) } }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 天体层已切换 天体数=${bodies.size} 顶点=${model.positions.size} 共用世界=${worldRigs.count { it.bodies != null }}${describeFirstBody(bodies)}",
        )
    }

    /**
     * 日志片段：首个天体（主星）的名字与视直径。
     *
     * 视直径是**圆面**的角度（不含光晕），等于 `2 × halfAngleDegrees`；
     * 与 `SkyBody` 的物理约定一致，可以直接和"落点距 AU"对上。
     */
    private fun describeFirstBody(bodies: List<SkyBody>): String {
        val first = bodies.firstOrNull() ?: return ""
        return " 首天体=${first.label} 视直径=${"%.2f".format(2f * first.halfAngleDegrees)}°"
    }

    /**
     * 把行星系**中心天体**画成真球（恒星 / 中子星 / 黑洞，大角径专用）。
     *
     * ## 为什么超过 12° 必须换球
     *
     * 四边形在 12° 以上时边缘永远是直的，看起来是一块纸板（`BodyImpostorMesh` 的文件头
     * 与 `landing-and-terrain.md` §2 的分带表都写了这条）。25° 半角的圆面在整墙舷窗上
     * 有 1000 px 直径，纸板一眼就能看出来。
     *
     * ## 三类中心天体共用一套几何，表面由 `CenterBodySurface` 决定
     *
     * 恒星、中子星、黑洞在"摆在哪、多大、怎么逼近"上完全一样（都是抵达时正前方
     * 14° 的中心天体），差别只在表面与光晕：
     *
     * | 类型 | 光球网格 | 光晕贴图 | 日珥 |
     * | --- | --- | --- | --- |
     * | 恒星 | 米粒 / 黑子 / 临边昏暗 | 日冕贴图 | 3 条 |
     * | 中子星 | 平滑高温面（无米粒 / 无黑子） | 日冕贴图 | 关 |
     * | 黑洞 | 近黑阴影 | 吸积盘亮环贴图 | 关 |
     *
     * ## 渲染半径按**眼睛距离**算
     *
     * 天球球心在窗面中心，玩家站在窗后约 4 m。若按天球半径（9.8 m）建，
     * 屏幕上会比设计值小约 30%（推导见 `StarLayerLayout` 的文件头）。
     * 这里显式加上眼睛到球心的距离，让"14° 半角"真的落在画面上。
     *
     * ## 行星会被球挡住
     *
     * 光球写深度，行星 impostor 在同一个天球半径上 ⇒ 落在圆面里的行星会被正确遮挡。
     * 这在物理上是对的（行星确实在中心天体后面），也是本次顺带修掉的缺陷
     * （旧实现是加法混合，背景星会**透过太阳**）。
     *
     * @param body 中心天体（[SkyBodyKind.isSystemCenter] 为真，角径已超过
     *   [SPHERE_STAR_MIN_HALF_ANGLE_DEG]）
     */
    private fun showCenterBodySphere(body: SkyBody) {
        val direction = body.direction
        if (direction.lengthSquared() < 0.5f) return
        starBody = body
        skyBodies = listOf(body)
        // 每个天体一套自己的表面：种子由**天体名**派生（label 是系统的稳定编号，如
        // `A1656-G3-S2 A`）。同一个系统永远是同一张表面，换一个系统就换一套米粒 /
        // 黑子 / 冕流 / 日珥 —— 之前用固定常量，所有恒星长得一模一样。
        starSeed = starSeedOf(body.label)
        // 天体 impostor 里也有这个天体：不隐藏会与球体重叠出现"第二个亮盘"
        worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, false) } }

        val resources =
            runCatching { ensureStarResources(body) }
                .onFailure { error ->
                    if (!starLayerFailureLogged) {
                        starLayerFailureLogged = true
                        logLayerBuildFailure("中心天体", error)
                    }
                }
                .getOrNull()
        if (resources == null) {
            // 球建不出来时退回 impostor：宁可看到一块纸板，也不要窗外空着
            showBodyImpostors(listOf(body))
            return
        }

        val eye = eyeWorldM
        var installed = 0
        // 世界级：中心天体球只有一份，按窗遍历会 detach / 重挂 6 次并漏实体
        worldRigs.forEach { rig ->
            // 每扇窗的球心不同 ⇒ 眼睛到球心的距离也不同，到站距离必须逐窗算
            val dx = (rig.anchorWorldM.x - eye.x).toDouble()
            val dy = (rig.anchorWorldM.y - eye.y).toDouble()
            val dz = (rig.anchorWorldM.z - eye.z).toDouble()
            val arrivalDistanceM = sqrt(dx * dx + dy * dy + dz * dz) + skyRadiusM
            if (!(arrivalDistanceM > 0.0) || !arrivalDistanceM.isFinite()) return@forEach
            // 远平面预算必须 ≥ 到站距：天球提到 2 km 后 arrival≈skyRadius，
            // 旧常量 300 m 会直接抛错 → 窗数=0、只剩轨道环（2026-11-03 日志）。
            val maxStartDistanceM =
                maxOf(APPROACH_MAX_START_DISTANCE_M.toDouble(), arrivalDistanceM)
            // 时间线由这扇窗自己的到站距离生成：半径恒定，起点距离按"1/20 角径"反算
            val approach =
                runCatching {
                    StarApproach.forArrival(
                        arrivalHalfAngleDegrees = body.halfAngleDegrees.toDouble(),
                        arrivalDistanceM = arrivalDistanceM,
                        maxStartDistanceM = maxStartDistanceM,
                    )
                }
                    .onFailure { logLayerBuildFailure("中心天体逼近时间线", it) }
                    .getOrNull()
                    ?: runCatching {
                        // 兜底：放弃远点动画，至少把满尺寸真球挂上（比窗外空着强）
                        StarApproach.forArrival(
                            arrivalHalfAngleDegrees = body.halfAngleDegrees.toDouble(),
                            arrivalDistanceM = arrivalDistanceM,
                            startScale = 1.0,
                            maxStartDistanceM = arrivalDistanceM,
                        )
                    }
                        .onFailure { logLayerBuildFailure("中心天体逼近兜底", it) }
                        .getOrNull()
                    ?: return@forEach

            rig.star?.detach()
            val layer =
                runCatching {
                        attachStarLayer(
                            world = rig.skyAnchor,
                            photosphereMesh = resources.photosphereMesh,
                            coronaMesh = resources.coronaMesh,
                            prominenceMesh = resources.prominenceMesh,
                            coronaTexture = resources.coronaTexture,
                            prominenceTexture = resources.prominenceTexture,
                            photosphereColor = resources.surface.appearance.baseColor,
                            glowColor = resources.surface.glowColor,
                            prominencesVisible = resources.surface.prominencesVisible,
                            approach = approach,
                            starSkyDirection = direction.toVector3(),
                            skyRootWorldM = rig.anchorWorldM.toVector3(),
                            eyeWorldM = eye.toVector3(),
                            approachProgress = starApproachProgress,
                        )
                    }
                    .onFailure { logLayerBuildFailure("中心天体实体", it) }
                    .getOrNull()
                    ?: return@forEach
            rig.star = layer
            // 新窗要立刻对上当前姿态：天体的位置由天球方向决定，晚一帧就会"先出现在正前方"
            skyRotation?.let { layer.applySkyOrientation(it.toSdkQuat(), eye.toVector3()) }
            installed++
        }

        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 中心天体球已装上 天体=${body.label} 类型=${body.kind.label} " +
                "视直径=${"%.2f".format(2f * body.halfAngleDegrees)}° 窗数=$installed " +
                "天球方向=${direction.describe()} " +
                "逼近=${"%.2f".format(starApproachProgress)} " +
                "光球顶点=${StarSphere.vertexCount()} 光晕板=1 日珥弧=${StarLayerLayout.PROMINENCE_COUNT} " +
                resources.surface.describe(),
        )
    }

    /**
     * 准备中心天体的共享资源（网格 + 贴图），已建过则直接复用。
     *
     * 失败会原样抛出（由 [showCenterBodySphere] 统一降级），因为这里的失败只有两种：
     * 资源池拒绝（KB C30）或内存不足，两者都该退回 impostor 而不是继续画球。
     *
     * @param body 中心天体（提供类型与基色）
     */
    private fun ensureStarResources(body: SkyBody): StarResources {
        val surface =
            centerBodySurfaceOf(body, starSeed)
                ?: error("中心天体类型不合法：${body.kind.label}（${body.label}）")

        // 光球的顶点色是**烘死**的（临边昏暗 / 米粒 / 黑子都写进顶点），
        // 所以"换了一个颜色或表面不同的天体"必须重建网格，不能沿用上一份缓存。
        // 不重建的症状：抵达第二个恒星系时圆面还是上一颗的颜色（只有光晕色调会变）。
        // 比较整份 surface 而不是只比 appearance：黑洞 → 中子星这种"颜色接近但表面类型不同"
        // 的切换必须同时换光晕贴图（日冕 ⇄ 吸积盘）。
        if (starResourcesSurface != surface) {
            // 先摘掉实体再关资源：实体还引用着旧网格时 close 会留下悬空句柄
            detachStarLayer()
            releaseStarResources()
            starResourcesSurface = surface
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 换中心天体重建表面 类型=${body.kind.label} " +
                    "基色=${"%.2f/%.2f/%.2f".format(body.red, body.green, body.blue)} " +
                    "种子=0x${java.lang.Long.toHexString(starSeed)}",
            )
        }

        val photosphereMesh =
            starPhotosphereMesh
                ?: run {
                    val meshData = StarSphere.build(surface.appearance)
                    createStarMeshResource(meshData, unitStarBoundingBox(), "StarPhotosphere")
                        .also { starPhotosphereMesh = it }
                }

        val coronaMesh =
            starCoronaMesh
                ?: run {
                    // 单位板：半边长 1、位于 z=0；尺寸由实体缩放给（见 attachStarLayer）
                    val meshData = starBillboardMesh(
                        halfSizeM = 1f,
                        distanceM = 0f,
                        color = LinearRgb(1f, 1f, 1f),
                    )
                    createStarMeshResource(meshData, starBillboardBoundingBox(meshData), "StarCorona")
                        .also { starCoronaMesh = it }
                }

        val prominenceMesh =
            starProminenceMesh
                ?: run {
                    val meshData =
                        StarBillboardBatch.build(
                            boards = StarLayerLayout.unitProminenceBoards(starSeed),
                            color = LinearRgb(1f, 1f, 1f),
                        )
                    createStarMeshResource(
                        meshData,
                        starBillboardBoundingBox(meshData),
                        "StarProminences",
                    ).also { starProminenceMesh = it }
                }

        val coronaTexture =
            when (surface.style) {
                // 黑洞没有日冕：它的"光晕"是吸积盘亮环（阴影内部为 0、轮廓处一圈细亮环）。
                // 用日冕贴图会画成放射状冕流，读起来像"会喷火的黑色圆点"
                CenterBodySurfaceStyle.ACCRETION_SHADOW ->
                    starAccretionTexture ?: createAccretionRingTexture(seed = starSeed).also {
                        starAccretionTexture = it
                    }

                CenterBodySurfaceStyle.PHOTOSPHERE, CenterBodySurfaceStyle.SMOOTH_COMPACT ->
                    starCoronaTexture ?: createCoronaTexture(seed = starSeed).also {
                        starCoronaTexture = it
                    }
            }
        val prominenceTexture =
            starProminenceTexture ?: createProminenceTexture().also { starProminenceTexture = it }

        return StarResources(
            photosphereMesh = photosphereMesh,
            coronaMesh = coronaMesh,
            prominenceMesh = prominenceMesh,
            coronaTexture = coronaTexture,
            prominenceTexture = prominenceTexture,
            surface = surface,
        )
    }

    /**
     * 摘掉所有窗上的星体三层（换星体 / 退回 impostor 时用）。
     *
     * 只脱离实体，**不释放网格与贴图**：下一次还会用到，而重建要 0.5–1 s。
     */
    private fun detachStarLayer() {
        if (starBody == null && worldRigs.none { it.star != null }) return
        worldRigs.forEach { rig ->
            rig.star?.detach()
            rig.star = null
        }
        starBody = null
        // 逼近进度一起清掉：下一颗星如果不是跃迁抵达的（例如开局就在恒星前），
        // 它会以"远点"尺寸出现，看起来像一颗坏掉的恒星
        starArrivalApproachElapsedSeconds = null
        starApproachProgress = 1f
    }

    /**
     * 推进星体动画（位置朝向 / 自转 / 亮度脉动 / 抵达逼近）。**每帧调一次**，没有星体时是几次字段判断。
     *
     * @param elapsedSeconds 场景累计秒数（由组合根维护，单调递增）
     * @param deltaSeconds 距上一帧的秒数（抵达逼近动画按它推进）；`<= 0` 不推进动画
     */
    fun updateStarAnimation(elapsedSeconds: Float, deltaSeconds: Float = 0f) {
        if (starBody == null) return
        val eye = eyeWorldM.toVector3()
        advanceStarArrivalApproach(deltaSeconds)
        worldRigs.forEach { it.star?.updateAnimation(elapsedSeconds, eye) }
    }

    /**
     * 把星体摆到"还很远"的起点：跃迁抵达前的状态。
     *
     * ## 为什么要在抵达窗口开始前就摆远
     *
     * 抵达窗口有 10 秒，天体是**提前加载好**的。如果按到站距离摆在那里，玩家在窗口里
     * 已经看到"贴到脸上"的恒星，真正退出跃迁时就再也没有"飞速抵近"的余地。
     * 所以加载完成即把逼近进度归零（距离 = 时间线起点），
     * 退出跃迁时由 [startStarArrivalApproach] 把距离收回到到站距离。
     */
    fun beginStarApproach() {
        starArrivalApproachElapsedSeconds = null
        setStarApproachProgress(0f)
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 星体进入远点状态 ${starApproachReadout()}",
        )
    }

    /**
     * 显示/隐藏中心天体真球（跃迁窗口期隐藏，抵达时再亮）。
     *
     * @param visible `false` = 窗口期；`true` = 抵达后扑面
     */
    fun setCenterBodyVisible(visible: Boolean) {
        centerBodyVisible = visible
        worldRigs.forEach { rig -> rig.star?.setVisible(visible) }
    }

    /**
     * 更新跃迁退出信标（正前方光斑）。
     *
     * @param direction 天球方向（通常 = 落点中心方向）
     * @param halfAngleDegrees 信标半角（度）
     * @param brightness 亮度 0..1
     */
    fun showWarpExitBeacon(direction: Vec3, halfAngleDegrees: Float, brightness: Float) {
        val body =
            SkyBody(
                direction = direction,
                halfAngleDegrees = halfAngleDegrees.coerceAtLeast(0.01f),
                red = brightness.coerceIn(0f, 1f),
                green = brightness.coerceIn(0f, 1f),
                blue = brightness.coerceIn(0f, 1f),
                kind = SkyBodyKind.PLANET,
                label = "warp-exit-beacon",
            )
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM)
        val model = createBodyImpostorMeshModel(listOf(body), radiusM)
        val existing = warpBeaconMesh
        if (existing == null) {
            val mesh =
                runCatching { createBodyImpostorMesh(model, radiusM) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 信标网格创建失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return
            warpBeaconMesh = mesh
            worldRigs.forEach { attachWarpBeaconIfReady(it) }
        } else {
            runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
            worldRigs.forEach { rig ->
                attachWarpBeaconIfReady(rig)
                rig.beacon?.let { setEntityVisible(it, true) }
            }
        }
    }

    /** 关掉跃迁信标（抵达或空中退出时）。 */
    fun clearWarpExitBeacon() {
        worldRigs.forEach { rig ->
            rig.beacon?.let { setEntityVisible(it, false) }
        }
    }

    /**
     * 刷新系内**行星轨道线**（细**黄色实线**，按天文尺度投影，见 `navigation/SystemOrbitRings`）。
     *
     * ## 几何已经算好了，这里只负责烘网格
     *
     * 每个采样方向都是"船到轨道上某一点的视线方向"，由调用方按 AU 算出来再换算到天球。
     * 本类不再自己推几何 —— 它只把方向串成四边形带，并把顶点偏移按
     * `半径 × tan(半角)` 贴在天球球面上，所以**屏幕上的粗细与天体远近无关**。
     *
     * 历史：旧实现按 `SystemSkyLayout` 的显示角距画 84° 弧段，与超巡时的天文坐标脱钩，
     * 出现了"黄线从行星旁边空过去"的缺陷（见 `docs/bugs/`）。
     *
     * @param paths 要画的轨道线（方向 + 逐点亮度 + 颜色 + 线宽）；空列表 = 清空
     */
    fun showOrbitRings(paths: List<OrbitRingPath>) {
        if (paths.isEmpty()) {
            clearOrbitRings()
            return
        }
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM) * 0.98f
        val model = createOrbitRingMeshModel(paths, radiusM)
        val bounds = orbitRingBoundingBox(radiusM)
        orbitRingsVisible = true
        val lockedCount = paths.count { it.halfWidthDegrees > ORBIT_LINE_HALF_WIDTH_DEG }
        val previousLockedCount = orbitRingLockedCount
        orbitRingLockedCount = lockedCount
        val existing = orbitRingMesh
        if (existing == null) {
            val mesh =
                runCatching { MeshResource.createWithMeshModel(model, bounds, "OrbitRings") }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 轨道线网格失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return
            orbitRingMesh = mesh
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 轨道线已装上 条数=${paths.size} 段数=${model.triangleIndices.size / 6} " +
                    "线宽=${"%.2f".format(ORBIT_LINE_HALF_WIDTH_DEG * 2)}° " +
                    (if (lockedCount > 0) {
                        "锁定=${lockedCount}条(粗 ${"%.2f".format(ORBIT_LINE_LOCKED_HALF_WIDTH_DEG * 2)}°)"
                    } else {
                        "无锁定"
                    }),
            )
            worldRigs.forEach { attachOrbitRingsIfReady(it) }
        } else {
            runCatching { existing.replaceWithMeshModel(model, bounds) }
            worldRigs.forEach { rig ->
                attachOrbitRingsIfReady(rig)
                rig.orbits?.let { setEntityVisible(it, true) }
            }
            if (previousLockedCount != null && previousLockedCount != lockedCount) {
                // 锁定 / 解锁只走替换路径（网格早就建好），首次那条日志不会重打，
                // 所以翻转时补一条 —— 线"变亮变粗"是否真的换了样式，只能靠它取证。
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "PORTHOLE-SPACE: 轨道线样式翻转 → 锁定=${lockedCount}条 条数=${paths.size}",
                )
            }
        }
    }

    /** 清空轨道环。 */
    fun clearOrbitRings() {
        orbitRingsVisible = false
        worldRigs.forEach { rig -> rig.orbits?.let { setEntityVisible(it, false) } }
    }

    /**
     * 显示 / 刷新**逃逸锥虚线圈**（干扰范围内背对天体时允许升档的边界）。
     *
     * ## 为什么按"方向 + 半角 + 明暗"三件事去重
     *
     * 圈是贴在天空上的几何，网格建一次要 64 个 impostor 四边形；每帧重建会让主线程
     * 抖动。但圈轴随船位变化（贴地时转得还不慢），所以不能只建一次。折中：
     * 轴向变化超过 [ESCAPE_RING_REBUILD_DOT]（约 0.25°）、半角变了、或"锥内/锥外"
     * 切换时才重建 —— 静止悬停时一次都不建。
     *
     * @param axis 背离最近天体的天球方向
     * @param halfAngleDegrees 圈的角半径（度）
     * @param aligned 船头是否已在锥内（决定亮度：锥内实亮、锥外压暗）
     */
    fun showEscapeRing(axis: Vec3, halfAngleDegrees: Float, aligned: Boolean) {
        val normalized = axis.normalized().let {
            if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
        }
        val previousAxis = escapeRingAxis
        val axisChanged =
            previousAxis == null || Vec3.dot(previousAxis, normalized) < ESCAPE_RING_REBUILD_DOT
        val halfAngleChanged = kotlin.math.abs(escapeRingHalfAngleDeg - halfAngleDegrees) > 0.05f
        if (escapeRingMesh != null && !axisChanged && !halfAngleChanged &&
            escapeRingAligned == aligned
        ) {
            // 网格不用重建（静止悬停时走这条路）。但仍要补挂：这一帧可能刚新建了一扇窗，
            // 而"什么时候建窗"与"什么时候进入干扰范围"没有先后保证。
            worldRigs.forEach { rig ->
                if (rig.escape == null) attachEscapeRingIfReady(rig)
                rig.escape?.let { setEntityVisible(it, true) }
            }
            return
        }
        val (red, green, blue) =
            if (aligned) {
                Triple(1.0f, 0.82f, 0.15f)
            } else {
                Triple(0.72f, 0.50f, 0.05f)
            }
        val samples =
            EscapeConeGuide.dashedRingDirections(normalized, halfAngleDegrees).map { dir ->
                SkyBody(
                    direction = dir,
                    halfAngleDegrees = ESCAPE_RING_DASH_HALF_ANGLE_DEG,
                    red = red,
                    green = green,
                    blue = blue,
                    kind = SkyBodyKind.PLANET,
                    label = "escape-cone",
                )
            }
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM) * 0.98f
        val model = createBodyImpostorMeshModel(samples, radiusM)
        val existing = escapeRingMesh
        if (existing == null) {
            val mesh =
                runCatching { createBodyImpostorMesh(model, radiusM) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 逃逸圈网格失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return
            escapeRingMesh = mesh
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 逃逸圈已装上 段数=${samples.size} " +
                    "半角=${"%.1f".format(halfAngleDegrees)}° 状态=${if (aligned) "锥内(实亮)" else "锥外(虚)"}",
            )
            worldRigs.forEach { attachEscapeRingIfReady(it) }
        } else {
            runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
            worldRigs.forEach { rig ->
                attachEscapeRingIfReady(rig)
                rig.escape?.let { setEntityVisible(it, true) }
            }
        }
        escapeRingAxis = normalized
        escapeRingHalfAngleDeg = halfAngleDegrees
        escapeRingAligned = aligned
    }

    /** 收起逃逸圈（离开干扰范围时由组合根调用）。 */
    fun clearEscapeRing() {
        if (escapeRingMesh == null && escapeRingAxis == null) return
        worldRigs.forEach { rig -> rig.escape?.let { setEntityVisible(it, false) } }
        escapeRingAxis = null
        escapeRingAligned = null
        escapeRingHalfAngleDeg = -1f
    }

    /**
     * 显示 / 刷新**中央恒星的眩光**（视觉适应后的圆形平面光源）。
     *
     * ## 为什么单独一层，而不是把恒星 impostor 画大一点
     *
     * 恒星 impostor 的角径是 `asin(R/d)`，它决定"恒星本体看起来多大"，必须是真的。
     * 眩光是眼球的过载扩散，**比本体大、比本体暗、随距离改变**，而且要在换 3D 球之前
     * 淡出到 0。两者绑在一起就没法在"看得清表面"时把眩光收掉。
     *
     * 几何与材质完全复用 impostor 那一套（同一张贴图、同一个加法混合样式），
     * 半径取 [SkyLayerRadii.bodyImpostorRadiusM] **再近一档**（× 0.995）：
     * 加法混合本身不需要遮挡，但近一档能保证它画在恒星本体之后、被深度测试放行，
     * 换球那一帧也不会与 3D 球面互相穿插。
     *
     * 去重：光斑半角变化 < [STAR_GLARE_REBUILD_HALF_ANGLE_DEG] 且亮度变化 < 0.02 时不重建
     * （超巡时恒星角径逐帧微变，每帧重建 1 个四边形不值得，但重建代价也就 1 个 quad）。
     *
     * @param direction 恒星的天球方向（与窗外那一帧同源）
     * @param glare 眩光（半角 + 颜色）；`null` 视同清空
     */
    fun showStarGlare(direction: Vec3, glare: StarGlare?) {
        if (glare == null || !glare.isVisible) {
            clearStarGlare()
            return
        }
        val normalized = direction.normalized().let {
            if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
        }
        val previousDirection = starGlareDirection
        val directionChanged =
            previousDirection == null || Vec3.dot(previousDirection, normalized) < STAR_GLARE_REBUILD_DOT
        val halfAngleChanged =
            kotlin.math.abs(starGlareHalfAngleDeg - glare.halfAngleDegrees) > STAR_GLARE_REBUILD_HALF_ANGLE_DEG
        val brightnessChanged =
            kotlin.math.abs(starGlareBrightness - (glare.red + glare.green + glare.blue) / 3f) >
                STAR_GLARE_REBUILD_BRIGHTNESS
        if (starGlareMesh != null && !directionChanged && !halfAngleChanged && !brightnessChanged) {
            // 不需要重建，但可能刚新建了一扇窗 —— 补挂一次
            worldRigs.forEach { rig ->
                if (rig.glare == null) attachStarGlareIfReady(rig)
                rig.glare?.let { setEntityVisible(it, true) }
            }
            return
        }
        val body =
            SkyBody(
                direction = normalized,
                halfAngleDegrees = glare.halfAngleDegrees.coerceAtLeast(0.01f),
                red = glare.red.coerceIn(0f, 1f),
                green = glare.green.coerceIn(0f, 1f),
                blue = glare.blue.coerceIn(0f, 1f),
                kind = SkyBodyKind.STAR,
                label = "star-glare",
            )
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM) * 0.995f
        val model = createBodyImpostorMeshModel(listOf(body), radiusM)
        val existing = starGlareMesh
        if (existing == null) {
            val mesh =
                runCatching { createBodyImpostorMesh(model, radiusM) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 恒星光斑网格失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return
            starGlareMesh = mesh
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 恒星光斑已装上 半角=${"%.2f".format(glare.halfAngleDegrees)}° " +
                    "亮度=${"%.2f".format(starGlareBrightnessOf(glare))}",
            )
            worldRigs.forEach { attachStarGlareIfReady(it) }
        } else {
            runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
            worldRigs.forEach { rig ->
                attachStarGlareIfReady(rig)
                rig.glare?.let { setEntityVisible(it, true) }
            }
        }
        starGlareDirection = normalized
        starGlareHalfAngleDeg = glare.halfAngleDegrees
        starGlareBrightness = starGlareBrightnessOf(glare)
    }

    /** 收起恒星眩光（恒星已经近到能看清表面，交给 3D 恒星球）。 */
    fun clearStarGlare() {
        if (starGlareMesh == null && starGlareDirection == null) return
        worldRigs.forEach { rig -> rig.glare?.let { setEntityVisible(it, false) } }
        starGlareDirection = null
        starGlareHalfAngleDeg = -1f
        starGlareBrightness = -1f
    }

    /**
     * 眩光的"亮度标量"（三通道均值）：只用于判断要不要重建网格。
     *
     * 单独取均值而不是逐通道比较：色温在超巡中不变，变的是亮度，
     * 逐通道比较只会让重建更频繁。
     */
    private fun starGlareBrightnessOf(glare: StarGlare): Float = (glare.red + glare.green + glare.blue) / 3f

    /** 把恒星眩光实体挂到一扇窗的天球根上。 */
    private fun attachStarGlareIfReady(rig: SkyRig): Boolean {
        if (rig.glare != null) return true
        val mesh = starGlareMesh ?: return false
        val entity = createAdditiveSkyEntity(mesh, "UniverseStarGlare") ?: return false
        skyRotation?.let { rotation -> applyRotation(entity, rotation.toSdkQuat()) }
        rig.skyAnchor.addChild(entity)
        rig.glare = entity
        rig.rotatingEntities += entity
        return true
    }

    /** 把信标实体挂到一扇窗的天球根上（网格已就绪时）。 */
    private fun attachWarpBeaconIfReady(rig: SkyRig): Boolean {
        if (rig.beacon != null) return true
        val mesh = warpBeaconMesh ?: return false
        val entity = createAdditiveSkyEntity(mesh, "UniverseWarpBeacon") ?: return false
        skyRotation?.let { rotation -> applyRotation(entity, rotation.toSdkQuat()) }
        rig.skyAnchor.addChild(entity)
        rig.beacon = entity
        rig.rotatingEntities += entity
        return true
    }

    /** 把轨道环实体挂到一扇窗的天球根上。 */
    private fun attachOrbitRingsIfReady(rig: SkyRig): Boolean {
        if (rig.orbits != null) return true
        val mesh = orbitRingMesh ?: return false
        val entity = createAdditiveLineEntity(mesh, "UniverseOrbitArcs") ?: return false
        skyRotation?.let { rotation -> applyRotation(entity, rotation.toSdkQuat()) }
        rig.skyAnchor.addChild(entity)
        rig.orbits = entity
        rig.rotatingEntities += entity
        return true
    }

    /**
     * 建一份**无贴图**的加法线实体（轨道弧 / 将来的导航辅助线用）。
     *
     * 与 [createAdditiveSkyEntity] 的唯一区别是**不设基色贴图**：
     * 那张贴图是"中心亮、边缘圆的径向衰减图"，贴到细长四边形带上会在每一段中间
     * 亮一下、两头断开 —— 正好就是用户截图里"虚线"的成因之一。
     * 线段的软边由顶点色与线宽本身提供，不需要纹理。
     *
     * @param mesh 共用网格
     * @param name 实体名（日志 / 调试）
     */
    private fun createAdditiveLineEntity(mesh: MeshResource, name: String): Entity? =
        runCatching {
                ModelEntity(
                        mesh = mesh,
                        material =
                            UnlitMaterial.create(SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending())
                                .apply {
                                    setBaseColor(Color4.WHITE)
                                    setCullingMode(MaterialCullingMode.NONE)
                                    setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                    setDepthTest(true)
                                    setApplyToneMapping(false)
                                    setOpacity(1f)
                                },
                    )
                    .apply { setName(name) }
            }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: $name 实体创建失败 -> ${it.message}") }
            .getOrNull()

    /** 把逃逸锥虚线圈挂到一扇窗的天球根上。 */
    private fun attachEscapeRingIfReady(rig: SkyRig): Boolean {
        if (rig.escape != null) return true
        val mesh = escapeRingMesh ?: return false
        val entity = createAdditiveSkyEntity(mesh, "UniverseEscapeRing") ?: return false
        skyRotation?.let { rotation -> applyRotation(entity, rotation.toSdkQuat()) }
        rig.skyAnchor.addChild(entity)
        rig.escape = entity
        rig.rotatingEntities += entity
        return true
    }

    /**
     * 创建一份与系统天体 impostor 同材质风格的加法实体。
     *
     * @param mesh 共用网格
     * @param name 实体名（日志 / 调试）
     */
    private fun createAdditiveSkyEntity(mesh: MeshResource, name: String): Entity? =
        runCatching {
                ModelEntity(
                        mesh = mesh,
                        material =
                            UnlitMaterial.create(SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending())
                                .apply {
                                    setBaseColor(Color4.WHITE)
                                    setBaseColorTexture(sharedBodyImpostorTexture())
                                    setCullingMode(MaterialCullingMode.NONE)
                                    setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                    setDepthTest(true)
                                    setApplyToneMapping(false)
                                    setOpacity(1f)
                                },
                    )
                    .apply { setName(name) }
            }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: $name 实体创建失败 -> ${it.message}") }
            .getOrNull()

    /**
     * 退出跃迁时启动"目标天体由远及近"的动画。
     *
     * 从当前进度（[beginStarApproach] 归零后的远点）推到到站，时长
     * [STAR_ARRIVAL_APPROACH_SECONDS]；进度由 [updateStarAnimation] 按真实时间推进，
     * 所以丢帧也不会变成"一次跳变"。**动的是距离，不是半径**（见 [StarApproach]）。
     */
    fun startStarArrivalApproach() {
        starArrivalApproachElapsedSeconds = 0f
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 星体抵达逼近开始 ${starApproachReadout()} " +
                "时长=${STAR_ARRIVAL_APPROACH_SECONDS}s",
        )
    }

    /** 窗外是否有星体层（抵达逼近演示与日志用；`false` = 没有可动的星体）。 */
    fun hasStarLayer(): Boolean = worldRigs.any { it.star != null }

    /** 当前抵达逼近进度（0 = 远点、1 = 到站）；日志与单测用。 */
    fun starApproachProgress(): Float = starApproachProgress

    /**
     * 抵达逼近状态的一行读数：进度 / 距离 / 半角 / 光球局部位置。
     *
     * 带上**光球实体的局部坐标**：距离是纯数学算出来的，只有这一项能证明 ECS 真的被移动了
     * （模拟器截不到空间层，见 KB C20）。
     */
    fun starApproachReadout(): String {
        val star = skyRigs.firstOrNull()?.star
            ?: return "逼近=${"%.2f".format(starApproachProgress)} 星体=无"
        val distanceM = star.currentDistanceM()
        val radiusM = star.currentRadiusM()
        val halfAngleDegrees =
            if (distanceM > 0.0) {
                // 与 placementOf 同一个角径定义（asin），否则读数会和画面不一致
                Math.toDegrees(asin((radiusM / distanceM).coerceIn(0.0, 1.0)))
            } else {
                star.approach.halfAngleDegreesAt(distanceM)
            }
        val position = star.photosphere.components[TransformComponent::class.java]?.position
        return "逼近=${"%.2f".format(starApproachProgress)} " +
            "距=${"%.1f".format(distanceM)}m 半角=${"%.2f".format(halfAngleDegrees)}° " +
            "光球局部=${position?.let { "(%.2f, %.2f, %.2f)".format(it.x, it.y, it.z) } ?: "读不到"}"
    }

    /** 把进度写到每一扇窗的星体层（新层创建时也会读到同一个值）。 */
    private fun setStarApproachProgress(progress: Float) {
        if (!progress.isFinite()) return
        val next = progress.coerceIn(0f, 1f)
        if (next == starApproachProgress) return
        starApproachProgress = next
        worldRigs.forEach { it.star?.setApproachProgress(next) }
    }

    /**
     * 推进抵达逼近动画。
     *
     * 进度**线性**推进，角径曲线由 [StarApproach.distanceAt] 内部的缓出负责
     * （与旧放大动画同一条曲线，所以张角序列不变，变的只有视差）。
     *
     * @param deltaSeconds 本帧秒数；`<= 0` 时只写当前值
     */
    private fun advanceStarArrivalApproach(deltaSeconds: Float) {
        val elapsed = starArrivalApproachElapsedSeconds
        if (elapsed == null) return
        val next =
            if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
                (elapsed + deltaSeconds).coerceAtMost(STAR_ARRIVAL_APPROACH_SECONDS)
            } else {
                elapsed
            }
        val progress = (next / STAR_ARRIVAL_APPROACH_SECONDS).coerceIn(0f, 1f)
        setStarApproachProgress(progress)
        starArrivalApproachElapsedSeconds = if (progress >= 1f) null else next
    }

    /**
     * 清空天体层（离开当前抵达的目标时）。
     *
     * 只把实体设成不可见，**不释放网格**：下一次抵达还要用，
     * 而 `createWithMeshModel` 的 0.5 s 代价比分一次显存更贵。
     */
    fun clearSkyBodies() {
        if (skyBodies.isEmpty() && bodyImpostorMesh == null && planetProxyMeshes.isEmpty()) return
        skyBodies = emptyList()
        detachStarLayer()
        clearPlanetSphereProxies()
        hideSurfaceView()
        worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, false) } }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 天体层已隐藏")
    }

    /**
     * 天体层要用的（绘制策略 + 贴图），**首次挂天体时**才解析。
     *
     * 实体圆面贴图带真 alpha，注册仍可能失败（`INVALID_CONTENT` / `NO_MEMORY`，KB C30）。
     * 一旦失败就退化回旧的**加法圆面**：观感回到"半透明"，但天体层还在 ——
     * 比整层消失（下面 `runCatching` 的默认结局）好得多。
     */
    private val bodyLayerPresentation: BodyLayerPresentation by lazy { resolveBodyLayerPresentation() }

    /**
     * 给一扇窗挂上系统天体实体（网格还没建时直接返回）。
     *
     * 材质走 `BODY_SOLID_DRAW_STYLE`（**alpha over**），不是星点那种加法：
     * 天体是实体，加法混合会让银河带与星点**透过行星**继续画出来 —— 负责人 2026-11-03
     * 的截图里"远景行星半透明、没有实体"就是这个原因。理由详见
     * `SkyLayerDrawStyle.BODY_SOLID_DRAW_STYLE` 的注释。
     *
     * 贴图用的是**实体圆面**（`BodyImpostorTexture.createBodyDiscTexture`：alpha 当覆盖度）
     * 而不是加法圆面（强度写进 RGB、alpha 恒 1）：后者在 alpha over 下会变成一块
     * 实心方玻璃 —— 圆面外那圈本来该透明的地方也会挡住星点。
     *
     * @return true = 已挂上；false = 网格未就绪或建实体失败
     */
    private fun attachBodyImpostorIfReady(rig: SkyRig): Boolean {
        if (rig.bodies != null) {
            setEntityVisible(rig.bodies!!, true)
            return true
        }
        val mesh = bodyImpostorMesh ?: return false
        val presentation = bodyLayerPresentation
        val entity =
            runCatching {
                    ModelEntity(
                            mesh = mesh,
                            material =
                                UnlitMaterial.create(
                                        presentation.style.blending.toSdkBlending()
                                    )
                                    .apply {
                                        setBaseColor(Color4.WHITE)
                                        setBaseColorTexture(presentation.texture)
                                        setCullingMode(MaterialCullingMode.NONE)
                                        setDepthWrite(presentation.style.depthWrite)
                                        setDepthTest(true)
                                        setApplyToneMapping(false)
                                        setOpacity(1f)
                                    },
                        )
                        .apply { setName("UniverseSystemBodies") }
                }
                .onFailure {
                    if (!bodyImpostorFailureLogged) {
                        bodyImpostorFailureLogged = true
                        logLayerBuildFailure("系统天体实体", it)
                    }
                }
                .getOrNull()
                ?: return false
        skyRotation?.let { rotation -> applyRotation(entity, rotation.toSdkQuat()) }
        rig.skyAnchor.addChild(entity)
        rig.bodies = entity
        rig.rotatingEntities += entity
        return true
    }

    /**
     * 改一个实体的可见性。
     *
     * 走 `ModelComponent.isVisible`（`PortholeVisual` 隐藏控制点小球用的是同一条路径）；
     * 拿不到组件时**什么都不做**而不是抛异常 —— 可见性只影响观感，不该让抵达流程失败。
     *
     * @param entity 目标实体
     * @param visible 是否可见
     */
    private fun setEntityVisible(entity: Entity, visible: Boolean) {
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
    }

    /**
     * 释放本类独占的 GPU 资源（星点 / 晕圈 / 深空 / 星尘四份共用网格）。
     *
     * ## 为什么要显式释放
     *
     * 这些资源不在应用堆里，GC 不会碰它们：舞台拆掉后如果只丢引用，
     * 池子里的占用会一直留着，直到进程结束（甚至进程结束后还要等服务端慢慢回收，
     * 见 KB C30）。**幂等**，可以重复调用。
     *
     * 贴图（银河带）**不在这里关**：它是与场景穹顶共用的，所有权在调用方。
     */
    fun dispose() {
        // 全局化的窗面材质由本类持有：`toGlobal()` 之后平台不再随实体回收它，
        // 不在这里关就会每换一次舞台漏一份（KB C30 的同类问题）。
        if (portalMaterialHolder.isInitialized()) {
            portalMaterialHolder.value?.let { material ->
                runCatching { material.close() }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 释放 Portal 窗面材质失败 -> ${it.message}") }
            }
        }
        sharedStarPointMesh?.let { closeQuietly(it, "星点网格") }
        sharedStarHaloMesh?.let { closeQuietly(it, "晕圈网格") }
        sharedDeepSkyMesh?.let { closeQuietly(it, "深空网格") }
        sharedStarPointLightMesh?.let { closeQuietly(it, "轻量星点网格") }
        skyRigs.forEach { rig -> rig.dustMesh?.let { closeQuietly(it, "星尘网格") } }
        bodyImpostorMesh?.let { closeQuietly(it, "系统天体网格") }
        warpBeaconMesh?.let { closeQuietly(it, "跃迁信标网格") }
        orbitRingMesh?.let { closeQuietly(it, "轨道环网格") }
        escapeRingMesh?.let { closeQuietly(it, "逃逸圈网格") }
        starGlareMesh?.let { closeQuietly(it, "恒星光斑网格") }
        voidGalaxyMesh?.let { closeQuietly(it, "虚空星系网格") }
        coverMesh?.let { closeQuietly(it, "背景闪光壳网格") }
        skySphereMesh?.let { closeQuietly(it, "天球球面网格") }
        skySphereMesh = null
        skySphereMeshCreated = false
        surfaceViewQuadMesh?.let { closeQuietly(it, "曲壳带窗面网格") }
        skyRigs.forEach { rig ->
            rig.surface?.let { entry ->
                runCatching { rig.world.removeChild(entry.entity) }
                entry.slot.close()
            }
            rig.surface = null
        }
        surfaceViewQuadMesh = null
        surfaceViewActive = false
        lastSurfaceViewRasterNanos = Long.MIN_VALUE
        surfaceViewFirstFramePending = true
        lastSurfaceViewReadout = null
        surfaceRasterNanosByWindow.clear()
        surfaceRasterFrameByWindow.clear()
        clearPlanetSphereProxies()
        planetProxyMeshes.values.forEach { closeQuietly(it.mesh, "行星球面代理网格") }
        planetProxyMeshes.clear()
        detachStarLayer()
        releaseStarResources()
        sharedStarPointMesh = null
        sharedStarHaloMesh = null
        sharedDeepSkyMesh = null
        sharedStarPointLightMesh = null
        worldContentTier = WorldContentTier.FULL
        lastAppliedLayerVisibility = null
        requestedSharedLayers.clear()
        lastSharedLayerAttemptFailed = false
        lastSharedLayerFailureNanos = 0L
        maxSharedLayerBuildMs.clear()
        bodyImpostorMesh = null
        warpBeaconMesh = null
        orbitRingMesh = null
        orbitRingsVisible = false
        escapeRingMesh = null
        escapeRingAxis = null
        escapeRingAligned = null
        escapeRingHalfAngleDeg = -1f
        starGlareMesh = null
        starGlareDirection = null
        starGlareHalfAngleDeg = -1f
        starGlareBrightness = -1f
        starGlareMesh = null
        starGlareDirection = null
        starGlareHalfAngleDeg = -1f
        starGlareBrightness = -1f
        voidGalaxyMesh = null
        voidGalaxies = emptyList()
        deepSkyBrightnessScale = 1f
        starCatalogSuppressed = false
        deepSkySuppressed = false
        coverMesh = null
        coverOpacity = 0f
        skyBodies = emptyList()
        skyRigs.clear()
        sharedWorld = null
        universeWorlds.clear()
        dustEntities.clear()
        // 坐标系 / 残余运动一起清：换房间后要由组合根按新锚点重新设
        dustRotation = null
        dustFrames = emptyList()
        // 注销附加层：它手里的网格/材质属于导航球 rig，rig 关掉后再通知只会拿到失效资源
        worldDecorator = null
    }

    /**
     * 关掉星体三层独占的网格与贴图，并把缓存清空（下次 [ensureStarResources] 会重建）。
     *
     * 只关资源、不摘实体：调用方必须先 [detachStarLayer]，否则实体还引用着即将
     * 关闭的 `MeshResource`。贴图同样占渲染池（KB C30），两张都必须显式关。
     */
    private fun releaseStarResources() {
        starPhotosphereMesh?.let { closeQuietly(it, "光球网格") }
        starCoronaMesh?.let { closeQuietly(it, "日冕网格") }
        starProminenceMesh?.let { closeQuietly(it, "日珥网格") }
        starCoronaTexture?.let { runCatching { it.close() } }
        starAccretionTexture?.let { runCatching { it.close() } }
        starProminenceTexture?.let { runCatching { it.close() } }
        starPhotosphereMesh = null
        starCoronaMesh = null
        starProminenceMesh = null
        starCoronaTexture = null
        starAccretionTexture = null
        starProminenceTexture = null
        starResourcesSurface = null
    }

    /**
     * 设置星尘层这一帧的摆位：**几何按窗重烘，运动仍是全帧率**。
     *
     * ## 几何烘在哪
     *
     * 粒子位置与拖尾方向都烘在**窗面局部坐标**里（`+X` 右、`+Y` 上、`−Z` = 窗外）。
     * 方向逐颗取 `v_rel = −(v_local + ω_local × p)`，**没有任何一个"整层朝向"能表达它** ——
     * 2026-11-04 那版"静态几何 + 整层旋转"做不到，2026-11-05 的"平移层 + 环流层"
     * 叠起来也不对（两簇光条而不是一条），见 `navigation/StarDustField` 类注释。
     *
     * ## 每帧只做两件便宜事
     *
     * ```
     * 实体四元数 = 窗面坐标系 · 残余转动(局部)
     * 实体位置   = 窗面坐标系 · 残余平移(局部)
     * ```
     *
     * `残余*` 是"上次重烘到现在"那一小段**刚体运动**：`v_rel` 是刚体速度场，
     * 所以两次重烘之间整团尘埃只旋转 + 平移、不会形变。于是 40 Hz 的几何更新
     * 看起来仍是全帧率连续运动，不需要每帧上传顶点。
     *
     * @param frames 逐窗的模型状态，顺序必须与 [starDustWindowFrames] 一致；
     *   亮度取第一项（各窗的活动度只取决于速度 / 角速度的模，本来相同）
     */
    fun applyDustField(frames: List<StarDustFrame>) {
        if (frames.isEmpty()) return
        dustFrames = frames
        applyDustIntensity(frames.first().intensity)
        // **每帧都摆位**，不要按"没变就跳过"：原地转向时位置不动、但残余转动在变
        onDustOrientationChanged()
    }

    /**
     * 把本帧亮度写进共享材质（变化小于阈值就不写）。
     *
     * 亮度放在**材质基色**而不是顶点色里，是为了让"越快越亮"这条不需要重建几何。
     * 阈值 0.01：加法混合下人眼分辨不出更小的差，而每次 `setBaseColor` 都有 IPC 成本。
     */
    private fun applyDustIntensity(intensity: Float) {
        // 红色探针期间不许写基色，否则每帧一次 setBaseColor 会把红色盖成灰
        if (DEBUG_STAR_DUST_RED_PROBE) return
        val material = dustMaterial ?: return
        val clamped = intensity.coerceIn(0f, 1f)
        if (dustIntensityWritten >= 0f && abs(clamped - dustIntensityWritten) < DUST_INTENSITY_STEP) return
        dustIntensityWritten = clamped
        runCatching { material.setBaseColor(Color4(clamped, clamped, clamped, 1f)) }
    }

    /**
     * 每扇窗的尘埃坐标系（Stage 坐标），顺序 = [skyRigs] 的顺序，供组合根逐窗驱动模型。
     *
     * ## 为什么必须逐窗
     *
     * 尘埃体积在**窗外**：同一颗尘埃在各自局部坐标里的相对速度是
     * `v_rel = −(v_local + ω_local × p)`，而 `v_local / ω_local` 是把飞船速度 / 角速度
     * 转到**该窗的**局部坐标里 —— 朝向不同的两扇窗，方向场本来就不同。
     * 用一份场给所有窗，就等于"每一扇侧窗都在按前窗的方向画"，那正是方向错误的来源。
     *
     * 没有 [WindowViewport] 的窗（建窗中途 / 悬浮玻璃）退回一个 Stage 轴向的默认坐标系。
     */
    fun starDustWindowFrames(): List<StarDustWindowFrame> =
        skyRigs.map { rig -> dustFrameOf(rig) }

    /**
     * 这扇窗的星尘几何是否已经建出来。
     *
     * 组合根用它做"首次补建"：新窗建出来时还没有几何，而 [takeBake] 每帧只轮一扇，
     * 若不加这一步，最后建出来那扇窗可能等很多帧才出现第一份尘埃。
     *
     * @param windowIndex [starDustWindowFrames] 的下标
     */
    fun hasStarDustGeometry(windowIndex: Int): Boolean =
        skyRigs.getOrNull(windowIndex)?.dustMesh != null

    /**
     * 刷新**一扇窗**的星尘几何（逐粒子重烘，见 `navigation/StarDustField`）。
     *
     * ## 每帧最多重烘一扇窗
     *
     * 640 顶点约 6–8 ms（KB §7.4.1）。多窗时如果一帧烘两份就会超预算，
     * 而两次重烘之间本来就有刚体运动在补，所以调用方按"每帧一个"轮转即可。
     *
     * ## 第一次调用才 `create`，之后一律原地替换
     *
     * `createWithMeshModel` 约 0.5 s（KB §7.4），`replaceWithMeshModel` 只需
     * ≈11.5 ms / 1000 顶点（§7.4.1）—— 差两个数量级，这里绝不重新 create。
     *
     * @param windowIndex [starDustWindowFrames] 的下标
     * @param streaks 光条列表（**Stage 轴向、相对该窗心**，米；P1）
     */
    fun updateStarDust(windowIndex: Int, streaks: List<StarDustStreak>) {
        if (streaks.isEmpty()) return
        val rig = skyRigs.getOrNull(windowIndex) ?: return
        val existing = rig.dustMesh
        if (existing == null) {
            createStarDustLayer(rig, streaks)
            // 建完立刻补一次其余缺失图层：星尘能建出来说明资源池此刻有空间，
            // 这一帧正是重试星点 / 晕圈 / 深空的最好时机。
            maintainSkyLayers()
            return
        }
        if (!replaceStarDustMesh(existing, streaks)) {
            // 只报第一次：重烘是 40 Hz，失败后会反复重试，逐次打会把日志冲干净
            if (!dustReplaceFailureLogged) {
                dustReplaceFailureLogged = true
                Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 星尘网格替换失败（保留上一帧几何）")
            }
        }
        maintainSkyLayers()
    }

    /**
     * 第一次刷新时才真正给这扇窗建星尘层：建网格 + 挂一个实体。
     *
     * 建失败时**不缓存 null**：下次飞行还有重试机会（与星点层的降级策略一致）。
     */
    private fun createStarDustLayer(rig: SkyRig, streaks: List<StarDustStreak>) {
        val mesh =
            runCatching { createStarDustMesh(streaks) }
                .onFailure { logLayerBuildFailure("星尘", it) }
                .getOrNull()
                ?: return
        rig.dustMesh = mesh
        dustReplaceFailureLogged = false
        attachStarDustIfReady(rig)
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 星尘层已装上 光条数=${streaks.size} 实体数=${dustEntities.size}",
        )
    }

    /**
     * 给一个宇宙世界挂上星尘实体（网格还没建时直接返回）。
     *
     * 每扇窗 1 个实体、1 份网格。材质**共用**：亮度每帧只需要写一次 `setBaseColor`
     * （而不是"窗数"次）。材质走 `BlendingMode.ADD`：星尘是**光源**，彼此叠加应该更亮，
     * 而且加法混合与绘制顺序无关，不用为这一层安排排序。
     *
     * @return true = 已挂上；false = 网格未就绪或建实体失败
     */
    private fun attachStarDustIfReady(rig: SkyRig): Boolean {
        val mesh = rig.dustMesh ?: return false
        if (rig.dust != null) return true
        val material =
            dustMaterial
                ?: runCatching {
                        UnlitMaterial.create(SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending())
                            .apply {
                                if (DEBUG_STAR_DUST_RED_PROBE) {
                                    setBaseColor(Color4(1f, 0f, 0f, 1f))
                                } else {
                                    setBaseColor(Color4.WHITE)
                                    // 横向软边、纵向均匀的条带：光条才不会缩成一个亮点
                                    setBaseColorTexture(sharedStarDustStreakTexture())
                                }
                                setCullingMode(MaterialCullingMode.NONE)
                                // 不写深度：尘埃之间靠加法叠加，不互相遮挡
                                setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                setDepthTest(true)
                                setApplyToneMapping(false)
                                setOpacity(1f)
                            }
                    }
                    .onFailure { logLayerBuildFailure("星尘材质", it) }
                    .getOrNull()
                    ?: return false
        dustMaterial = material
        // 材质刚建出来时基色是白的，亮度若已经被设过就必须重新写一次
        dustIntensityWritten = -1f

        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = material)
                        .apply { setName("UniverseStarDust") }
                }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 星尘实体建立失败 -> ${it.message}")
                }
                .getOrNull()
                ?: return false
        rig.world.addChild(entity)
        rig.dust = entity
        dustEntities += entity
        // 挂上之后立刻摆位：坐标系 / 残余运动可能在实体建出来之前就已经设好了
        placeStarDust(rig)
        return true
    }

    /**
     * 把一扇窗的星尘实体摆到位（P1：几何已是 Stage 轴向、相对窗心）。
     *
     * ```
     * 实体四元数 = 残余转动(Stage)          // 不再乘窗面旋转
     * 实体位置   = 残余平移(Stage)
     * ```
     *
     * 父空间本就是「窗心原点 + Stage 轴向」。光条坐标也按这个约定烘，
     * 所以只需叠残余刚体运动；再乘 `window.rotation` 会把方向算两遍
     * （BUG-0039 #3 六向反向的高嫌疑环节）。
     *
     * 每扇窗只有 **1 个实体**：粒子位置已经烘在几何里（含出界重生）。
     */
    private fun placeStarDust(rig: SkyRig) {
        val entity = rig.dust ?: return
        val index = skyRigs.indexOf(rig)
        val frame = dustFrames.getOrNull(index) ?: dustFrames.firstOrNull() ?: return
        val rotation = frame.residualRotation.normalized()
        applyRotation(entity, rotation.toSdkQuat())
        // 星尘几何按"窗心原点"烘，而世界根在 Stage 原点：位置必须补回窗心偏移，
        // 否则 6 扇窗的星尘会全叠在房间中心（共享世界引入的新约束）。
        setEntityPosition(
            entity,
            (rig.windowCenterM - rig.worldState.originM + frame.residualTravelM).toVector3(),
        )
        dustRotation = rotation.toSdkQuat()
    }

    /**
     * 调试：读回某扇窗星尘在**渲染侧**的真实状态（BUG-0055 复现排查用）。
     *
     * 只读，不改任何状态。数据层说"有 40 条"其实只证明烘焙函数返回了 40 条；
     * 这条读数作用是把"数据 → 网格 → 实体变换"三段的实际结果摊开：
     * 网格是否建出来、顶点数多少、实体位置是否真的被写进 ECS、是不是还没摆过位。
     *
     * @param windowIndex [starDustWindowFrames] 的下标
     * @return 形如 `实体=有 顶点=240 位置=(0.02,-0.31,-1.00) 四元数=w0.999` 的一行文本
     */
    fun starDustRenderProbe(windowIndex: Int): String {
        val rig = skyRigs.getOrNull(windowIndex) ?: return "实体=无窗"
        val mesh = rig.dustMesh ?: return "实体=无网格"
        val entity = rig.dust ?: return "实体=无实体 网格=有"
        // 几何读数：视口三轴 / 眼位 / 孔径可见性与平面深度。
        // 这条能把"看不见"劈成两类：孔径判定说不可见（数学问题）vs 判定可见但没画（渲染问题）。
        // BUG-0056 就是靠它把"探针摆错位置"的假阴性排除掉的。
        val frame = dustFrameOf(rig)
        val aperture = starDustApertureOf(frame, eyeWorldM)
        val geometryText =
            " 眼=(${eyeWorldM.x.round2()},${eyeWorldM.y.round2()},${eyeWorldM.z.round2()})" +
                " 窗外轴=(${frame.outwardAxis.x.round2()},${frame.outwardAxis.y.round2()},${frame.outwardAxis.z.round2()})" +
                " 平面深=${aperture.planeDepthM.round2()} 可见=${aperture.isVisible}" +
                " 立体角=${aperture.solidAngleSr.round2()} 预算=${aperture.streakBudget}"
        val transform = entity.components[TransformComponent::class.java]
        val position = transform?.position
        val quaternion = transform?.quaternion
        val positionText =
            if (position == null) {
                "位置=未读到"
            } else {
                "位置=(${position.x.round2()},${position.y.round2()},${position.z.round2()})"
            }
        val quaternionText = if (quaternion == null) "四元数=未读到" else "四元数=w${quaternion.w.round2()}"
        return "实体=有 网格=有 $positionText $quaternionText 休眠=${rig.dormant} 网格=${mesh.hashCode()}$geometryText"
    }

    /** 逐扇窗重新摆位（坐标系或残余刚体运动变了都要走一遍）。 */
    private fun onDustOrientationChanged() {
        // **每帧都摆位**，不要按"没变就跳过"：原地转向时位置不动、但残余转动在变
        // （BUG-0026 的教训：省下两次 set，换来"星尘钉在旧朝向里"）。
        // 休眠档例外：那扇窗的 Portal 已关，摆了也看不见，还白花一次 ECS 写。
        skyRigs.forEach { rig ->
            if (!rig.dormant) placeStarDust(rig)
        }
    }

    /**
     * 一扇窗的尘埃坐标系。
     *
     * 局部轴约定与 [WindowViewport] 一致：`+X` 右、`+Y` 上、`+Z` = 墙法线（**指向房间内侧**）。
     * 尘埃在窗外，所以尘埃体积用局部 `−Z`。
     *
     * 没有 viewport 的窗（建窗中途 / 悬浮玻璃）退回 Stage 轴向：对前墙来说
     * 局部 `+Z` 恰好吃到房间内侧的方向，`−Z` 仍是窗外。
     */
    private fun dustFrameOf(rig: SkyRig): StarDustWindowFrame {
        val viewport = rig.viewport
        if (viewport == null) {
            // 没有视口 ⇒ 没有可用孔径（窗还在建 / 悬浮玻璃）。给 0 半尺寸，
            // 孔径会算出 0 立体角、0 条预算，不会画出一团没有窗口的黑尘。
            return StarDustWindowFrame(
                windowId = rig.windowId,
                centerStageM = rig.windowCenterM,
                rightAxis = Vec3(1f, 0f, 0f),
                upAxis = Vec3(0f, 1f, 0f),
                outwardAxis = Vec3(0f, 0f, -1f),
                rotation = FlightQuat.IDENTITY,
                apertureHalfWidthM = 0f,
                apertureHalfHeightM = 0f,
            )
        }
        val right = viewport.rightAxis.toVec3().normalized()
        val up = viewport.upAxis.toVec3().normalized()
        val normal = viewport.normalAxis.toVec3().normalized()
        return StarDustWindowFrame(
            windowId = rig.windowId,
            centerStageM = viewport.centerM.toVec3(),
            rightAxis = right,
            upAxis = up,
            outwardAxis = normal * -1f,
            rotation = FlightQuat.quatFromBasis(right, up, normal),
            // 孔径 = 窗面视口的外接矩形半尺寸：与 T2 图像铺满同一个矩形，
            // 保证"星尘被裁掉的位置"和"窗外地表被画到的位置"是同一条边界。
            apertureHalfWidthM = viewport.halfWidthM.toFloat(),
            apertureHalfHeightM = viewport.halfHeightM.toFloat(),
        )
    }

    /** 把四元数写进实体变换（SDK 类型转换集中在这里）。 */
    private fun applyRotation(entity: Entity, rotation: Quat) {
        entity.components[TransformComponent::class.java]?.setQuaternion(rotation)
    }

    /** 把位置写进实体变换（SDK 类型转换集中在这里）。 */
    private fun setEntityPosition(entity: Entity, position: Vector3) {
        entity.components[TransformComponent::class.java]?.setPosition(position)
    }

    /**
     * 几何星点。
     *
     * 贴图只负责低频银河带：星点烘在贴图里会被窗内十几度的视野稀释成看不见的灰雾
     * （旧矩形窗的实测结论，见 `Porthole.kt`）。
     *
     * @param skyAnchor 天球根实体（局部原点 = 天球球心）
     * @return 星点实体；建失败时为 null（调用方照常只放星空球）
     */
    private fun addStarPoints(skyAnchor: Entity, stars: StarCatalog): Entity? {
        // 半径必须严格小于背景球，否则整层看不见 —— 这条规则在 [SkyLayerRadii] 里
        val pointRadiusM = SkyLayerRadii.starPointRadiusM(skyRadiusM)
        return runCatching {
                val points =
                    ModelEntity(
                            mesh = sharedStarPointMesh(stars, pointRadiusM),
                            // 加法混合：恒星是光源，密集区应该**叠得更亮**。
                            // 旧实现用 TRANSPARENT（alpha over），星星之间互相遮挡，
                            // 银河带里最密的地方反而变暗，是"不像真实星空"的主因之一
                            // （ADR-0007 R2）。混合 / 深度策略统一在 [SKY_ADDITIVE_DRAW_STYLE]。
                            material =
                                UnlitMaterial.create(
                                        SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()
                                    )
                                    .apply {
                                        // 必须显式给白色基色：Unlit 默认基色不保证是白色，
                                        // 不是白色时顶点色会被乘成接近黑（实测窗内一片全黑）
                                        setBaseColor(Color4.WHITE)
                                        setCullingMode(MaterialCullingMode.NONE)
                                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                        setDepthTest(true)
                                        setApplyToneMapping(false)
                                        setOpacity(1f)
                                    },
                        )
                        .apply { setName("UniverseStarPoints") }
                skyAnchor.addChild(points)
                points
            }
            .onFailure { logLayerBuildFailure("星点", it) }
            .getOrNull()
    }

    /**
     * 亮星的晕圈层（PSF 裙近似）。
     *
     * 与 [addStarPoints] 用**同一批星、同一个球半径**，只把四边形放大 2–5 倍、
     * 强度压到 1/3 左右，再叠一张径向衰减贴图。加法混合下它就表现为星点外的光晕。
     *
     * 为什么不用后期处理：本平台没有 bloom/glare 类 API
     * （`docs/design/universe-visuals.md` §1.1 已用 `javap` 全量核对），
     * 逐物体加法是唯一可行的近似（ADR-0007 R5）。
     *
     * @param skyAnchor 天球根实体（局部原点 = 天球球心）
     * @return 晕圈实体；贴图或 mesh 建失败时为 null（调用方照常显示核心层）
     */
    private fun addStarHalos(skyAnchor: Entity, stars: StarCatalog): Entity? {
        // 与星点核心**同一个球面**，否则亮星会看成"一明一暗两个点"（[SkyLayerRadii]）
        val haloRadiusM = SkyLayerRadii.haloRadiusM(skyRadiusM)
        return runCatching {
                val halos =
                    ModelEntity(
                            mesh = sharedStarHaloMesh(stars, haloRadiusM),
                            material =
                                UnlitMaterial.create(
                                        SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()
                                    )
                                    .apply {
                                        setBaseColor(Color4.WHITE)
                                        setBaseColorTexture(sharedStarGlareTexture())
                                        setCullingMode(MaterialCullingMode.NONE)
                                        // 晕圈不能写深度，否则会挡掉后面更暗的星
                                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                        setDepthTest(true)
                                        setApplyToneMapping(false)
                                        setOpacity(1f)
                                    },
                        )
                        .apply { setName("UniverseStarHalos") }
                skyAnchor.addChild(halos)
                halos
            }
            .onFailure { logLayerBuildFailure("星点晕圈", it) }
            .getOrNull()
    }

    /**
     * **轻量档**星点层（4.0 等上限，约 500 颗；ADR-0017 §6.5）。
     *
     * 与 [addStarPoints] 完全同构，只换网格（[sharedStarPointLightMesh]）。
     * 材质必须另建一份而不是复用全量档的材料：两层要能**独立**切可见性，
     * 共用材质时"隐藏一层"就得关材质，反而把另一层一起关掉。
     *
     * 挂上时由调用方决定可见性（当前是 LIGHT 才可见），所以这里保持引擎默认的可见。
     *
     * @param skyAnchor 天球根实体（局部原点 = 天球球心）
     * @return 实体；网格或材质建失败时为 null（降档退化为"只关晕圈"）
     */
    private fun addLightStarPoints(skyAnchor: Entity): Entity? {
        val stars = catalog ?: return null
        val pointRadiusM = SkyLayerRadii.starPointRadiusM(skyRadiusM)
        return runCatching {
                val points =
                    ModelEntity(
                            mesh = sharedStarPointLightMesh(stars, pointRadiusM),
                            material =
                                UnlitMaterial.create(
                                        SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()
                                    )
                                    .apply {
                                        // 与全量档同一套绘制策略：白色基色 + 加法 + 不写深度
                                        setBaseColor(Color4.WHITE)
                                        setCullingMode(MaterialCullingMode.NONE)
                                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                        setDepthTest(true)
                                        setApplyToneMapping(false)
                                        setOpacity(1f)
                                    },
                        )
                        .apply { setName("UniverseStarPointsLight") }
                skyAnchor.addChild(points)
                points
            }
            .onFailure { logLayerBuildFailure("轻量星点", it) }
            .getOrNull()
    }

    /**
     * 深空天体层（星系 / 星云 / 星团 / 星系团）。
     *
     * 与星点同半径但略靠内：深空天体是"面"，星星是"点"，
     * 点应该压在面上面（真实的星云照片里也是这样），所以面放在更里面一层。
     *
     * @param skyAnchor 天球根实体（局部原点 = 天球球心）
     * @return 深空层实体；建失败时为 null（只少这一层，星空照常）
     */
    private fun addDeepSky(skyAnchor: Entity, objects: DeepSkyCatalog): Entity? {
        // 比星点球再靠内一层（点压在面上），比例见 [SkyLayerRadii]
        val deepSkyRadiusM = SkyLayerRadii.deepSkyRadiusM(skyRadiusM)
        return runCatching {
                val entity =
                    ModelEntity(
                            mesh = sharedDeepSkyMesh(objects, deepSkyRadiusM),
                            material =
                                UnlitMaterial.create(
                                        SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()
                                    )
                                    .apply {
                                        setBaseColor(Color4.WHITE)
                                        // 形态图集：旋涡 / 椭圆 / 环 / 颗粒由星表的形态决定（见 DeepSkyAppearance）
                                        setBaseColorTexture(sharedDeepSkyAtlasTexture())
                                        setCullingMode(MaterialCullingMode.NONE)
                                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                        setDepthTest(true)
                                        setApplyToneMapping(false)
                                        setOpacity(1f)
                                    },
                        )
                        .apply { setName("UniverseDeepSky") }
                skyAnchor.addChild(entity)
                entity
            }
            .onFailure { logLayerBuildFailure("深空", it) }
            .getOrNull()
    }

    /**
     * 取（必要时建）共用的星点网格。
     *
     * 建失败时把异常抛给调用方（`addStarPoints` 的 `runCatching` 会降级成"只有银河带"），
     * 所以这里**不缓存 null** —— 缓存了下次就没有重试机会。
     *
     * @param stars 星表
     * @param radiusM 星点所在球半径（米）；同一实例内恒定，所以共用是安全的
     */
    private fun sharedStarPointMesh(stars: StarCatalog, radiusM: Float): MeshResource {
        sharedStarPointMesh?.let { return it }
        return createStarPointMesh(stars, radiusM).also { sharedStarPointMesh = it }
    }

    /** 取（必要时建）共用的亮星晕圈网格；与 [sharedStarPointMesh] 同一套理由。 */
    private fun sharedStarHaloMesh(stars: StarCatalog, radiusM: Float): MeshResource {
        sharedStarHaloMesh?.let { return it }
        return createStarHaloMesh(stars, radiusM).also { sharedStarHaloMesh = it }
    }

    /**
     * 取（必要时建）**轻量档星点网格**（4.0 等上限，约 500 颗；ADR-0017 §6.5）。
     *
     * 与全量档用**同一个球半径**，所以切换时星的位置逐颗重合，只有暗星消失 ——
     * 否则切档会看到"星星整体挪了一下"。
     */
    private fun sharedStarPointLightMesh(stars: StarCatalog, radiusM: Float): MeshResource {
        sharedStarPointLightMesh?.let { return it }
        return createStarPointMesh(
                catalog = stars,
                radiusM = radiusM,
                magnitudeLimit = PERIPHERAL_STAR_MAGNITUDE_LIMIT,
                name = "StarPointsLight",
            )
            .also { sharedStarPointLightMesh = it }
    }

    /** 取（必要时建）共用的深空天体网格；理由同上，2000 多个天体不该每窗建一遍。 */
    private fun sharedDeepSkyMesh(objects: DeepSkyCatalog, radiusM: Float): MeshResource {
        sharedDeepSkyMesh?.let { return it }
        return createDeepSkyMesh(objects, radiusM, deepSkyBrightnessScale).also { sharedDeepSkyMesh = it }
    }

    /**
     * 给一扇窗挂上**虚空星系**实体（网格还没建时直接返回）。
     *
     * 材质与深空层完全一致（同一张形态图集、同样的加法混合 + 不写深度），
     * 差别只在网格内容是"团成员"而不是"星表天体"，以及它随虚空档出现 / 消失。
     *
     * @param rig 目标窗的天球装配
     * @return true = 已挂上；false = 网格未就绪或建实体失败
     */
    private fun attachVoidGalaxiesIfReady(rig: SkyRig): Boolean {
        if (rig.voidGalaxies != null) {
            setEntityVisible(rig.voidGalaxies!!, true)
            return true
        }
        val mesh = voidGalaxyMesh ?: return false
        val entity =
            runCatching {
                    ModelEntity(
                            mesh = mesh,
                            material =
                                UnlitMaterial.create(
                                        SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()
                                    )
                                    .apply {
                                        setBaseColor(Color4.WHITE)
                                        // 与深空层共用一张形态图集：旋涡 / 椭圆由星系自己的形态决定
                                        setBaseColorTexture(sharedDeepSkyAtlasTexture())
                                        setCullingMode(MaterialCullingMode.NONE)
                                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                                        setDepthTest(true)
                                        setApplyToneMapping(false)
                                        setOpacity(1f)
                                    },
                        )
                        .apply { setName("UniverseVoidGalaxies") }
                }
                .onFailure { logLayerBuildFailure("虚空星系实体", it) }
                .getOrNull()
                ?: return false
        rig.skyAnchor.addChild(entity)
        rig.voidGalaxies = entity
        rig.rotatingEntities += entity
        skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
        return true
    }

    /**
     * 一扇窗的天球装配。
     *
     * @param world 世界根实体（固定不动；星尘挂在它下面）
     * @param skyAnchor 天球根实体（[followEye] 只平移它；所有"天"挂在它下面）
     * @param sphere 银河带球（贴图热切换改它的材质）
     * @param sphereMaterial 球体材质（保留引用，避免每次换贴图再强转一次）
     * @param rotatingEntities 需要跟着飞行姿态旋转的全部层
     * @param windowCenterM 窗心（米，Stage 坐标）：世界根所在的位置，恒定
     * @param anchorWorldM 天球球心的**当前**世界位置（米，Stage 坐标）。跟眼之后
     *   它跟着眼睛走，不再是窗心；星体的渲染半径要按"眼睛到球心 + 天球半径"算，
     *   见 `StarLayerLayout` 的文件头
     */
    /**
 * 一扇窗的尘埃坐标系（Stage 坐标），供组合根把飞船速度 / 角速度转到该窗的局部坐标里。
 *
 * 定义在 `navigation`（领域层）：它只由 `Vec3` + `FlightQuat` 组成，不碰任何平台 SDK 类型。
 *
 * 局部轴与窗面一致：`+X` 右、`+Y` 上、`+Z` = 墙法线（**指向房间内侧**）。
 * 尘埃体积在窗外，所以模型层用局部 `−Z` 作为"窗外"方向。
 *
 * @property centerStageM 窗心（米，Stage 坐标）
 * @property rightAxis 局部 `+X` 在 Stage 里的方向
 * @property upAxis 局部 `+Y` 在 Stage 里的方向
 * @property outwardAxis **窗外**方向（Stage，单位向量）= −墙法线
 * @property rotation 窗面局部 → Stage 的旋转（局部 `+Z` 映射到墙法线）
 */
private class SkyRig(
        /** 这扇窗的记录 id（共享世界下用它区分"哪扇窗在休眠 / 哪个视口"）。 */
        val windowId: Long,
        /** 世界级装配；共享世界模式下所有窗指向**同一个**实例。 */
        val worldState: SharedUniverseWorld,
        /**
         * 窗心（Stage 坐标，米）。
         *
         * 世界根在 Stage 原点（[SharedUniverseWorld.originM]），世界局部坐标 = Stage 坐标，
         * 所以它只用于"星尘 / 曲壳带四边形"这类逐窗几何的基准，不再是世界根的位置。
         */
        val windowCenterM: Vec3,

        /**
         * 窗面位姿（Stage 坐标，米）；`null` = 这扇窗不参与 T2 曲壳带。
         *
         * 建窗时由 `PortholeScene` 按记录的轮廓与墙面坐标系算出；玩家改形状 / 缩放后
         * 由 [updateUniverseViewport] 刷成新值（**不是**建窗后就永久冻结）。
         * 窗被搬到另一面墙时仍是重建整棵实体树。
         */
        var viewport: WindowViewport? = null,
    ) {
        /*
         * 世界级字段全部**代理**到 [worldState]（ADR-0017 §10 / Phase 3）：
         * 一套星空只允许挂一次，否则 6 扇窗会各自建一份同位置实体（重复 draw + 亮度翻倍）。
         * 逐窗字段（viewport / dormant / dust / surface）留在这里，它们才是"每扇窗各一份"。
         */

        /** 世界根实体（固定不动；星尘挂在它下面）。 */
        val world: Entity get() = worldState.world

        /** 天球根实体（[followEye] 只平移它；所有"天"挂在它下面）。 */
        val skyAnchor: Entity get() = worldState.skyAnchor

        /** 银河带球（贴图热切换改它的材质）。 */
        val sphere: Entity get() = worldState.sphere

        /** 球体材质（保留引用，避免每次换贴图再强转一次）。 */
        val sphereMaterial: UnlitMaterial get() = worldState.sphereMaterial

        /** 需要跟着飞行姿态旋转的全部层（**世界级**，所有窗共用一份）。 */
        val rotatingEntities: MutableList<Entity> get() = worldState.rotatingEntities

        /** 天球球心的当前世界位置（Stage 坐标）；[followEye] 会改它。 */
        var anchorWorldM: Vec3
            get() = worldState.anchorWorldM
            set(value) {
                worldState.anchorWorldM = value
            }

        /**
         * 本扇窗是否处于**休眠档**（视锥 + R 度之外，见 `ADR-0017`）。
         *
         * 休眠时：不写天球跟眼（[followEye] 跳过它）、不摆星尘实体（[placeStarDust] 跳过它）。
         * 唤醒那一帧会自然补上：`anchorWorldM` 停在旧位置 ⇒ `needsMove` 为真 ⇒ 一次 snap 到当前眼位。
         *
         * 由 `PortholeScene.cullInactiveWindows` 判、组合根通过 [setDormantWindows] 写进来。
         */
        var dormant: Boolean = false

        /**
         * 本扇窗是否处于**外周档**（B 档：注视区外、视锥 + R 度内，见 `ADR-0017`）。
         *
         * 外周窗照常渲染（Portal 开着、天球照常跟眼），只在星尘重烘上降频
         * （`StarDustRig` 把间隔从 40 Hz 上限放宽到 10 Hz）。
         * 由 `PortholeScene.cullInactiveWindows` 判、组合根通过 [setPeripheralWindows] 写进来。
         */
        var peripheral: Boolean = false
        /** 星点层；`null` = 还没建出来（等待补建）。**世界级**：一套星空只挂一次。 */
        var starPoints: Entity?
            get() = worldState.starPoints
            set(value) {
                worldState.starPoints = value
            }

        /** 亮星晕圈层（世界级）。 */
        var starHalos: Entity?
            get() = worldState.starHalos
            set(value) {
                worldState.starHalos = value
            }

        /**
         * 轻量档星点层（世界级，[WorldContentTier.LIGHT] 用）。
         *
         * 与 [starPoints] 同一个世界的两块网格，可见性成对切；引用存在
         * [SharedUniverseWorld] 上，世界一拆就一起消失（BUG-0050）。
         * 各窗走同一个 getter：多窗共享世界时 `any { it.lightStarPoints != null }` 即"已就绪"。
         */
        var lightStarPoints: Entity?
            get() = worldState.lightStarPoints
            set(value) {
                worldState.lightStarPoints = value
            }

        /** 深空天体层（世界级）。 */
        var deepSky: Entity?
            get() = worldState.deepSky
            set(value) {
                worldState.deepSky = value
            }

        /**
         * 星尘实体（每扇窗 1 个）。
         *
         * 只有一个：粒子位置已经烘在几何里（含出界重生），不需要"相差一个周期的两个副本"
         * 那种相位回绕技巧。`null` = 还没建出来。
         */
        var dust: Entity? = null

        /**
         * 这扇窗的星尘网格。每扇窗一份，因为几何烘在**该窗的局部坐标**里（见 [updateStarDust]）。
         * `null` = 还没建出来（第一次真正飞起来时才建）。
         */
        var dustMesh: MeshResource? = null

        /** 系统天体层（主星 + 行星 impostor，世界级）；`null` = 还没建出来。 */
        var bodies: Entity?
            get() = worldState.bodies
            set(value) {
                worldState.bodies = value
            }

        /** 跃迁退出窗口信标（世界级）；`null` = 未挂。 */
        var beacon: Entity?
            get() = worldState.beacon
            set(value) {
                worldState.beacon = value
            }

        /** 系内轨道投影环（世界级）；`null` = 未挂。 */
        var orbits: Entity?
            get() = worldState.orbits
            set(value) {
                worldState.orbits = value
            }

        /** 干扰范围逃逸虚线圈（世界级）；`null` = 未挂。 */
        var escape: Entity?
            get() = worldState.escape
            set(value) {
                worldState.escape = value
            }

        /** 中央恒星的眩光光斑（世界级）；`null` = 未挂。 */
        var glare: Entity?
            get() = worldState.glare
            set(value) {
                worldState.glare = value
            }

        /** 虚空档的团成员星系层（世界级）；`null` = 还没建出来（或从没进过虚空档）。 */
        var voidGalaxies: Entity?
            get() = worldState.voidGalaxies
            set(value) {
                worldState.voidGalaxies = value
            }

        /** 星体三层（光球 / 日冕 / 日珥，世界级）；`null` = 这一层没装（角径还小，用 impostor 就够）。 */
        var star: StarLayerEntities?
            get() = worldState.star
            set(value) {
                worldState.star = value
            }

        /**
         * T2 曲壳带的窗面四边形；`null` = 还没进过曲壳带（网格建失败也会留空重试）。
         *
         * 它挂在**世界根**（不是天球根）上：图像按 Stage 位姿逐纹素算出来，
         * 跟着天球姿态转会立刻与窗外天体错位。
         */
        var surface: SurfaceWindowEntry? = null

        /** 行星 T1 球面代理实体：label → Entity（**世界级**）。 */
        val planetProxies: HashMap<String, Entity> get() = worldState.planetProxies

        /** 各行星代理当前使用的细分级别（换档时重建实体，世界级）。 */
        val planetProxySubdivisions: HashMap<String, Int>
            get() = worldState.planetProxySubdivisions

        /**
         * 背景切换闪光壳；`null` = 没建出来（资源池拒绝）。
         *
         * 它挂在**天球根**上、不参与旋转（球是对称的），所以不进 `rotatingEntities`。
         * 建窗时由 [attachSkyCover] 赋值。
         */
        var cover: SkyBackdropCover?
            get() = worldState.cover
            set(value) {
                worldState.cover = value
            }
    }

    /**
     * 一个**宇宙世界**的世界级装配（ADR-0017 §10 / Phase 3：全场景一个世界）。
     *
     * ## 为什么要把这些字段搬到这里
     *
     * 一个 Portal 世界在场景里只能有一份内容：6 扇窗的 `PortalComponent` 都指向它，
     * 各自用**自己的相机**看同一套东西。所以"天球 / 星点 / 天体 / 轨道"这些由
     * 全局飞行状态决定、跟窗无关的内容，必须**只挂一次**。
     *
     * 逐窗的东西（星尘、T2 曲壳带四边形、视口）不在这里 —— 它们在 [SkyRig] 上。
     *
     * ## 坐标
     *
     * 世界根摆在 **Stage 原点**（[originM] = 零向量），于是世界局部坐标 = Stage 坐标，
     * 旧实现里"减去窗心"的偏移在共享世界下自然退化为零偏移。
     * 这样逐窗几何（星尘按窗心烘、曲壳带四边形按 Stage 位姿摆）不需要改烘法。
     *
     * @property world 世界根实体（持 `PortalWorldComponent`）
     * @property skyAnchor 天球根实体（[followEye] 平移它）
     * @property sphere 银河带球
     * @property sphereMaterial 球体材质
     * @property rotatingEntities 随飞行姿态旋转的全部层
     * @property originM 世界根在 Stage 里的位置（米）；共享世界固定在原点
     */
    private class SharedUniverseWorld(
        val world: Entity,
        val skyAnchor: Entity,
        val sphere: Entity,
        val sphereMaterial: UnlitMaterial,
        val rotatingEntities: MutableList<Entity>,
        val originM: Vec3 = Vec3.ZERO,
    ) {
        /** 天球球心的当前世界位置（Stage 坐标，米）。 */
        var anchorWorldM: Vec3 = Vec3.ZERO

        /** 星点 / 晕圈 / 深空三层（世界级，各一份）。 */
        var starPoints: Entity? = null
        var starHalos: Entity? = null
        var deepSky: Entity? = null

        /**
         * 轻量档星点实体（4.0 等上限，[WorldContentTier.LIGHT] 用）。
         *
         * ## 为什么必须挂在这个世界上，而不是挂在 [PortholeSpace] 上
         *
         * 它和 [starPoints] 是同一个世界的两块网格，可见性是**成对**切的：
         * 全量可见 ⇔ 轻量不可见。若把引用留在 [PortholeSpace] 上，
         * 而世界被拆掉（窗全删 → `removeUniverseWorld`）后引用还在，
         * 下一次降档会对着一个**已销毁的实体** `setEntityVisible` ——
         * 静默失败，且日志照旧打印"星点=限额"，窗外从此没有星点（BUG-0050）。
         * 挂在世界上 ⇒ 世界没了引用跟着没，重建后自然重挂。
         */
        var lightStarPoints: Entity? = null

        /** 天体 / 导航类世界级图层（各一份）。 */
        var bodies: Entity? = null
        var beacon: Entity? = null
        var orbits: Entity? = null
        var escape: Entity? = null
        var glare: Entity? = null
        var voidGalaxies: Entity? = null
        var star: StarLayerEntities? = null

        /** 背景切换闪光壳。 */
        var cover: SkyBackdropCover? = null

        /** 行星球面代理：label → 实体（世界级）。 */
        val planetProxies: HashMap<String, Entity> = HashMap()

        /** 各行星代理当前细分级别（世界级）。 */
        val planetProxySubdivisions: HashMap<String, Int> = HashMap()

        /**
         * 还引用这个世界的窗数。
         *
         * 删窗时先减到 0 才真正拆世界：多扇窗共享同一个世界根，
         * "第一个窗删了就拆"会把还活着的窗的星空一起带走。
         */
        var openWindowCount: Int = 0
    }
}

/**
 * 行星球面代理网格缓存条目（跨窗共用 GPU 资源）。
 *
 * @param subdivision icosphere 细分级别（4 粗 / 5 细）
 * @param mesh [createSphereProxyResource] 产物
 */
private data class PlanetProxyMeshCache(
    val subdivision: Int,
    val mesh: MeshResource,
)

/**
 * 一扇窗的 T2 曲壳带实体与它的贴图槽。
 *
 * 贴图槽负责"换新图 → 关旧图"的顺序与失败降级（见 `SurfaceWindowMaterialSlot`），
 * 本类只持有它，避免在 [PortholeSpace] 里再写一遍贴图所有权逻辑。
 */
private class SurfaceWindowEntry(
    /** 窗面四边形实体（挂在宇宙世界根下，不随天球姿态旋转）。 */
    val entity: Entity,
    /** 材质与当前贴图（每帧 / 每两帧换一次）。 */
    val slot: SurfaceWindowMaterialSlot,
)

private const val TAG_PORTHOLE_SPACE = "SpaceTraveler"

/** 逃逸圈重建的轴向阈值：与上一帧轴向的内积低于它（约 0.25°）才重建。 */
private val ESCAPE_RING_REBUILD_DOT: Float =
    kotlin.math.cos(Math.toRadians(0.25)).toFloat()

/** 逃逸圈每个虚线段的小圆点半角（度）。0.10° 在 2K 舷窗上约 1.5 px。 */
private const val ESCAPE_RING_DASH_HALF_ANGLE_DEG = 0.10f

/** 恒星光斑重建的方向阈值：与上一帧方向的内积低于它（约 0.25°）才重建。 */
private val STAR_GLARE_REBUILD_DOT: Float =
    kotlin.math.cos(Math.toRadians(0.25)).toFloat()

/**
 * 恒星光斑重建的半角阈值（度）。
 *
 * 0.02°：2K 舷窗上不到半个像素，低于它重建纯属浪费；超过它说明"看得见的大小"变了。
 */
private const val STAR_GLARE_REBUILD_HALF_ANGLE_DEG = 0.02f

/** 恒星光斑重建的亮度阈值：三通道均值变化小于它就不重建。 */
private const val STAR_GLARE_REBUILD_BRIGHTNESS = 0.02f

/* 轨道线的线宽 / 颜色已移到 `OrbitRingMesh.kt`：那条线现在完全由投影结果描述，
   线宽是它自己的属性（`ORBIT_LINE_HALF_WIDTH_DEG`），不再由本类持有第二份。 */

/* 星点 / 晕圈 / 深空的球半径比例已移到 `SkyLayerRadii`：那是可被单测断言的纯数据，
   见 `SkyLayerVisibilityTest`。这里不要再留一份，否则两处会漂移。 */

/**
 * 天体层的"用哪套混合 + 哪张贴图"，由 `PortholeSpace.bodyLayerPresentation` 解析一次。
 *
 * @param style 绘制策略（正常是 [BODY_SOLID_DRAW_STYLE]；贴图建不出来时退化回 [SKY_ADDITIVE_DRAW_STYLE]）
 * @param texture 对应的贴图（实体圆面 / 加法圆面）
 */
private data class BodyLayerPresentation(val style: SkyLayerDrawStyle, val texture: TextureResource)

/**
 * 解析天体层要用的策略与贴图，贴图创建失败时退化回加法圆面。
 *
 * 为什么要有这条退化路径：实体圆面贴图带真 alpha，而"几乎全透明的位图会被
 * `TextureResource.create` 拒绝（`INVALID_CONTENT`）"是实测过的坑
 * （见 `StarGlareTexture.kt`、KB C30）。这张图圆心有一块**完全 opaque** 的区域
 * （实体圆面半径占贴片半宽 `DISC_EDGE_RATIO ≈ 0.385`，核心占贴片面积约 9%），
 * 正常不会被拒；但天体层整层消失的代价太大（玩家会以为"前面没有天体"），
 * 所以宁可退化成半透明的旧观感，也不让实体建不出来。
 *
 * @return 策略与贴图；**不会抛异常**
 */
private fun resolveBodyLayerPresentation(): BodyLayerPresentation =
    runCatching { BodyLayerPresentation(BODY_SOLID_DRAW_STYLE, sharedBodyDiscTexture()) }
        .getOrElse {
            Log.w(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 实体圆面贴图创建失败，天体层退化回加法圆面 -> ${it.message}",
            )
            BodyLayerPresentation(SKY_ADDITIVE_DRAW_STYLE, sharedBodyImpostorTexture())
        }

/** 日志里保留两位小数（米）。 */
private fun Float.round2(): String = String.format("%.2f", this)

/**
 * 把（可单测的）混合策略翻译成 SDK 的 [BlendingMode]。
 *
 * **这里是 SDK 类型的唯一落点**：策略本身（[SkyLayerDrawStyle]）是纯 Kotlin，
 * 单测不改一行业务代码就能断言"背景必须 OPAQUE"，而 SDK 的枚举只出现在这一处。
 *
 * 注意策略里**只有一格**用 `TRANSPARENT`：[SkyLayerBlending.ALPHA]，专供天体圆面
 * （实体必须遮挡背景，见 `BODY_SOLID_DRAW_STYLE`）。背景是整张不透明贴图、
 * 前景光源全是加法 —— 除天体层之外不要再加第三个 alpha 层：半透明层要参与排序，
 * 而窗外宇宙里各图层的世界坐标是并列的（见 [SkyLayerDrawStyle] 类注释）。
 */
private fun SkyLayerBlending.toSdkBlending(): BlendingMode =
    when (this) {
        SkyLayerBlending.OPAQUE -> BlendingMode.OPAQUE
        SkyLayerBlending.ADD -> BlendingMode.ADD
        SkyLayerBlending.ALPHA -> BlendingMode.TRANSPARENT
    }

/**
 * 缺失图层补建的最小间隔（纳秒，0.5 s）。
 *
 * 为什么是 0.5 s：一次 `MeshResource.createWithMeshModel` 实测约 0.5 s（ADR-0006 R3），
 * 也就是一次重建就要吃掉半秒。补建失败时状态不变化，没有理由比"一次重建的耗时"
 * 更频繁地重试；成功时第一次就停。取 0.5 s 既能让消失的星空在半秒内回来，
 * 又不会在资源确实不够时把帧率打穿。
 */
private const val SKY_LAYER_REPAIR_INTERVAL_NANOS = 500_000_000L

/**
 * 三份**共用天空层网格**的标识（2026-11-07 Phase 1.5）。
 *
 * 顺序即补建顺序：星点是主体（先出现的那一帧至少"有星星"），
 * 晕圈是亮星的裙，深空面片最后补 —— 观感上"星星先到、光晕再厚、星云最后"最不突兀。
 *
 * @property label 日志与错误信息里的中文名（不要用 `name`，那是英文枚举名）
 */
private enum class SharedSkyLayer(val label: String) {
    STAR_POINTS("星点"),
    STAR_HALOS("星点晕圈"),
    DEEP_SKY("深空"),
    STAR_POINTS_LIGHT("轻量星点"),
}

/**
 * 天球跟眼的日志前几次逐条打（之后按 [FOLLOW_LOG_EVERY] 抽样）。
 *
 * 走动时每走过 1 cm 就会写一次，逐条打会把飞行数据挤出 logcat；
 * 而"第一次跟眼是否成功"必须看得到，所以前几次保留。
 */
private const val FOLLOW_LOG_VERBOSE_LIMIT = 5

/** 天球跟眼日志的抽样间隔（每 N 次写入打一条）。 */
private const val FOLLOW_LOG_EVERY = 100

/**
 * 闪光壳不透明度的最小写入步长。
 *
 * 0.01：上升 / 下降沿本就在每帧变（0.12 s / 0.18 s 内 7–11 帧），不需要拦；
 * 要省的是「盖满等资产」那一段 —— 最长 1.5 s 里几十帧的不透明度都是 1.0，
 * 逐帧写材质纯属白花。1% 的变化在加法混合下不到 1 个 8 位灰阶，看不出来。
 */
private const val COVER_OPACITY_STEP = 0.01f

/**
 * 深空亮度倍数的**变化阈值**。
 *
 * 0.01：剖面只有 1.0 与 1.6 两个值，差 0.6 远大于它；阈值只用来吃掉
 * "同一个值被重复请求"这种情况，避免每次进 / 出虚空都重建一遍 2068 个天体的顶点色。
 */
private const val BRIGHTNESS_SCALE_STEP = 0.01f

/** 判"流向为零"的平方阈值：低于它按静止处理（静止时流向没有意义）。 */
private const val FLOW_EPSILON = 1e-8f

/** 写星尘材质基色的最小变化量：加法混合下人眼分辨不出更小的差，而每次写都有 IPC 成本。 */
private const val DUST_INTENSITY_STEP = 0.01f

/** 图层建失败前几次逐条打日志（超过后按 [LAYER_FAILURE_SUMMARY_EVERY] 抽样）。 */
private const val LAYER_FAILURE_VERBOSE_LIMIT = 3

/**
 * T2 窗面图像的基础宽度（纹素）。
 *
 * 128：144 宽时单帧光栅化 30.9 ms（离线预览实测，144×108，JVM 服务端 JIT），
 * 128×59 约 15–20 ms。分辨率再往下压（96）会让地平线出现明显锯齿。
 *
 * 成本不再靠"每 2 帧抽一帧"摊平 —— 那个做法的实际刷新率随帧率漂移
 * （模拟器 ~12 次/s、真机 72 Hz 时 36 次/s，等于把帧预算全吃掉），
 * 现在按 [SURFACE_VIEW_MIN_INTERVAL_MS] 的**时间间隔**节流。
 */
private const val SURFACE_VIEW_BASE_WIDTH_PX = 128

/** 窗面图像的宽度范围（纹素），按窗的宽高比反算高度时夹在这里。 */
private const val SURFACE_VIEW_MIN_HEIGHT_PX = 48
private const val SURFACE_VIEW_MAX_HEIGHT_PX = 160

/**
 * 两次窗面重烘之间的**最小时间间隔**（毫秒）。
 *
 * ## 为什么按时间而不是按帧号（2026-11-03 改）
 *
 * 原实现是"每 2 帧刷一次"。光栅化的成本是**每帧定额**（128×59 约 15–20 ms），
 * 所以每 2 帧刷一次在 72 Hz 下等于 36 次/s × 20 ms = 每帧 10 ms —— 直接把
 * 13.9 ms 的帧预算吃掉大半；同一份代码在模拟器（~24 fps）上只有 12 次/s，
 * 两个环境的行为差 3 倍，而日志里看不出差别。
 *
 * ## 为什么是 200 ms
 *
 * - 5 次/s 的刷新率：T2 带里飞船每帧只移动米级、贴图内容是"缓慢放大的地表"，
 *   5 Hz 完全看不出卡顿；
 * - 单次 20 ms ⇒ 摊到每秒 100 ms，占一个核 10%，留出余量给真机（更慢）与其它层。
 *
 * 想更顺滑就往下调，但要同时接受"每次刷新都在主线程上占一帧"这件事：
 * 40 ms 以下会开始掉帧。
 */
private const val SURFACE_VIEW_MIN_INTERVAL_MS = 200L

/** [SURFACE_VIEW_MIN_INTERVAL_MS] 的纳秒形式（`System.nanoTime()` 直接比较用）。 */
internal const val SURFACE_VIEW_MIN_INTERVAL_NANOS = SURFACE_VIEW_MIN_INTERVAL_MS * 1_000_000L

/**
 * **外周窗（B 档）**曲壳带窗面图像的最短刷新间隔（毫秒）。
 *
 * 400 ms = 全质量档的一半。依据：曲壳带是"缓慢放大的地表"，5 Hz 已经看不出卡顿；
 * 外周窗既不在注视中心、又只占视野边上一块，2.5 Hz 的放大速度差异察觉不到，
 * 却能把一次 15–20 ms 的主线程光栅化省掉一半（6 扇窗全在外周时 90–120 ms/次 → 45–60 ms/次）。
 *
 * 不要调到 1 s 以上：进 T2 带 / 转头扫过外周窗时，会看到地表"一格一格地"追赶（B 档的 10 Hz
 * 星尘降频是同一个道理，但地表变化更慢、更难察觉，所以这里比星尘还能再慢一倍）。
 */
private const val SURFACE_VIEW_PERIPHERAL_INTERVAL_MS = 400L

/** [SURFACE_VIEW_PERIPHERAL_INTERVAL_MS] 的纳秒形式。 */
internal const val SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS =
    SURFACE_VIEW_PERIPHERAL_INTERVAL_MS * 1_000_000L

/**
 * 外周窗曲壳带的**隔帧下限**：两次光栅化之间至少隔 2 帧（= 最多每两帧画一次）。
 *
 * ## 为什么时间下限还不够
 *
 * 时间节流只在**帧率高于阈值**时有效。2026-11-07 在模拟器 T2 带实测：6 扇窗曲壳带
 * 一帧要 ≈1.2 s，远大于 400 ms —— 于是每帧都满足时间判据，外周窗一次也省不下。
 * 反过来，真机 72 Hz（14 ms/帧）时 400 ms 是 28 帧，隔帧判据早就满足，时间判据才是主导。
 *
 * 两条判据**并联**（都要满足）才能让"外周窗比注视窗少画"在慢帧与快帧设备上都成立：
 *
 * | 设备 | 主导判据 | 实际刷新 |
 * | --- | --- | --- |
 * | 真机 72 Hz | 400 ms | 2.5 Hz |
 * | 模拟器 T2 带（≈0.8 Hz） | 隔 2 帧 | 0.4 Hz |
 */
internal const val SURFACE_VIEW_PERIPHERAL_FRAME_GAP = 2L

/** 一扇窗在这一轮刷新里的曲壳带决策（ADR-0017 §6.5 的 A / B / C 三档落点）。 */
internal enum class SurfaceRasterDecision {
    /** 本帧要光栅化并上传一张新图。 */
    DRAW,

    /** 非外周窗、未到 [SURFACE_VIEW_MIN_INTERVAL_MS]：常规抽帧（不算降档收益）。 */
    THROTTLE_CADENCE,

    /** 外周窗（B 档）：时间与隔帧两条判据没同时满足（算 B 档收益）。 */
    THROTTLE_PERIPHERAL,

    /** 休眠窗（C 档）：Portal 已关、窗面是玻璃，这一轮整扇省掉（算 C 档收益）。 */
    SKIP_DORMANT,
}

/**
 * 判定一扇窗这一轮要不要重烘曲壳带窗面。
 *
 * ## 为什么抽成纯函数
 *
 * 「休眠档到底省了什么」只能在设备上数主线程毫秒，但**"省不省"这件事本身必须能被单测钉住**。
 * 旧实现把判据写在 `showSurfaceView` 的循环里，只认 `rig.peripheral`、不认 `rig.dormant`：
 * 一扇 Portal 已关的休眠窗照样每 200 ms 花 15–20 ms 光栅化一张没人看的图
 * （6 扇窗全休眠时占满一个核，BUG-0052）。判据抽出来之后，加档位的人必须在这里加分支。
 *
 * ## 判定顺序（顺序本身是语义）
 *
 * 1. **休眠优先**：放在 `hasTexture` 之前 —— 休眠窗不存在"首帧必须有图"的理由；
 * 2. **没贴图必画**：时间判据对一个还没有图的窗没有意义（否则窗面是空的）；
 * 3. **外周窗双判据并联**：时间与隔帧要同时满足，理由见 [SURFACE_VIEW_PERIPHERAL_FRAME_GAP]；
 * 4. **注视窗按最小间隔**：常规 5 Hz 抽帧。
 *
 * @param dormant 该窗是否休眠（C 档，Portal 已关）
 * @param peripheral 该窗是否外周（B 档，在注视区外、视锥内）
 * @param hasTexture 该窗是否已经有一张可复用的窗面图
 * @param elapsedNanos 距该窗上次光栅化的纳秒数；从没画过传 [Long.MAX_VALUE]（**不要**传 `Long.MIN_VALUE`：`now - MIN_VALUE` 会溢出成负数）
 * @param framesSinceLastRaster 距该窗上次光栅化的帧数；从未画过传 [Long.MAX_VALUE]
 */
internal fun surfaceRasterDecision(
    dormant: Boolean,
    peripheral: Boolean,
    hasTexture: Boolean,
    elapsedNanos: Long,
    framesSinceLastRaster: Long,
): SurfaceRasterDecision =
    when {
        dormant -> SurfaceRasterDecision.SKIP_DORMANT
        !hasTexture -> SurfaceRasterDecision.DRAW
        peripheral &&
            (elapsedNanos < SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS ||
                framesSinceLastRaster < SURFACE_VIEW_PERIPHERAL_FRAME_GAP) ->
            SurfaceRasterDecision.THROTTLE_PERIPHERAL
        !peripheral && elapsedNanos < SURFACE_VIEW_MIN_INTERVAL_NANOS ->
            SurfaceRasterDecision.THROTTLE_CADENCE
        else -> SurfaceRasterDecision.DRAW
    }

/** 图层建失败日志的抽样间隔（每 N 次打一条）。 */
private const val LAYER_FAILURE_SUMMARY_EVERY = 20

/**
 * 主星改画"真球 + 日冕"的半角阈值（度）。
 *
 * ## 为什么从 12° 降到 2°（2026-11-02）
 *
 * 12° 是**四边形 impostor 的上限**（弓高 < 0.5 px），但它被当成了"该不该画真球"的
 * 判据，结果是：只有调试入口（0.0103 AU，25° 半角）能看到程序生成的恒星，
 * 正常跃迁抵达永远落在 impostor 上 —— 调好的星体层等于没上线。
 *
 * 抵达距离现在按恒星半径反算（`SystemSkyLayout.arrivalDistanceAu`，半角 14°），
 * 所以 12° 这条线在抵达路径上根本不会触发。留 2° 是为了**远景层**：
 * 星系成员的行星系被画成 0.6° 的光点时仍然走 impostor
 * （10,242 顶点的球对 10 像素的盘是纯浪费）。
 *
 * 代价：0.6°–2° 之间的天体从"低顶点球"退回"贴片"。目前没有调用方会给出这个区间
 * （抵达 14°、远景成员 0.6°），是刻意留的空档。
 */
private const val SPHERE_STAR_MIN_HALF_ANGLE_DEG = 2f

/**
 * 纳秒 → 秒（`1e-9`）：注视锥的"最短停留"以秒表达（人眼可分辨量级），
 * 而帧循环里的单调时钟是 `System.nanoTime()` 的纳秒，这里是唯一换算处。
 */
private const val NANOS_TO_SECONDS = 1e-9

/**
 * 天体球心最远能放到天球壳的多少比例。
 *
 * 0.90：背景闪光壳在 `0.92 × 天球半径`，天体必须站在它**前面**，
 * 否则会被背景壳挡住或参与错误的混合。
 *
 * 这个上限与"球面停在窗平面之后 0.35 m"一起决定了**角径能保住到多大**。
 * 舷窗实测 ~4.55 m 远、1.2 × 0.8 m（半角 7.5° × 5.0°），
 * 而这里能画到的半角约 `asin((0.90×10 − 4.9)/9) ≈ 26°` —— 已经是舷窗视野的 3 倍以上，
 * 也就是**贴脸时窗内全是天体表面**。再往里需要的不是更大的球，而是 T2 曲壳带
 * （以眼睛为心的内表面穹顶），那才谈得上"看得见地表在放大"。
 */
private const val SKY_BODY_DEPTH_FRACTION = 0.90

/**
 * 抵达逼近动画的时长（秒）。
 *
 * 1.4 s 与退出跃迁的 `AC` 抖动（2 s）大致同长：天体逼近完成时抖动还在收尾，
 * 两件事读起来是"同一次减速"。再短会像瞬移，再长会让玩家等一个不动的画面。
 */
private const val STAR_ARRIVAL_APPROACH_SECONDS = 1.4f

/**
 * 抵达逼近的**起点距离上限**（米）：远平面预算下限，不是天文事实。
 *
 * 起点距离本来是"起点角径"反算出来的（14° ÷ 0.05 ⇒ 到站距离的 20 倍）。
 * 调用处会再与**本窗到站距**取 max：天球半径 ≥ 2 km 时到站距本身就超过 300 m，
 * 若仍用裸 300 会触发 `forArrival` 前置检查失败，星体一层都挂不上
 * （2026-11-03：`远平面预算不能小于到站距离：max=300 arrival=2000`，窗外只剩轨道环）。
 *
 * 真机 P0 量出远平面后，应改成 `0.8 × 实测远平面`；在那之前宁可起点被压到
 * 到站距（无扑面动画、满尺寸出现），也不能让真球装失败。
 */
private const val APPROACH_MAX_START_DISTANCE_M = 300f

/**
 * 星体表面的默认种子。
 *
 * 只在"还没有任何恒星"时占位；真正的种子由 [starSeedOf] 按天体名派生。
 * 派生而不是随机：同一个系统每次看到的表面必须一样，否则截图前后对比时
 * 米粒组织与黑子的位置会变，无法判断改动有没有效果。
 */
private const val STAR_DEFAULT_SEED = 0x5EA7_0001L

/**
 * 由天体名派生星体表面种子。
 *
 * 用 `fnv1a64` 而不是 `hashCode()`：Kotlin 字符串哈希是 32 位，几百万个系统里
 * 冲突概率不可忽略（两颗星长成同一张脸）；FNV-1a 64 位与星表 / 天体布局用的是同一套。
 *
 * @param label 天体名（系统内中心天体的编号，全局唯一）
 * @return 64 位种子；`label` 为空时退回 [STAR_DEFAULT_SEED]
 */
internal fun starSeedOf(label: String): Long =
    if (label.isEmpty()) STAR_DEFAULT_SEED else fnv1a64("star/$label")

/**
 * 关掉一个 GPU 网格资源，失败只记日志。
 *
 * 为什么不直接 `mesh.close()`：`close()` 在资源已经被平台回收（例如舞台先一步拆掉）时
 * 会抛异常；释放路径上抛异常会把后面的清理一起中断，所以逐个包一层。
 *
 * @param mesh 要释放的网格
 * @param label 日志里的中文名（哪种网格），方便定位是哪一份没关掉
 */
private fun closeQuietly(mesh: MeshResource, label: String) {
    runCatching { mesh.close() }
        .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 释放$label 失败 -> ${it.message}") }
}

/**
 * 纳秒 → 毫秒的除数。
 *
 * 用 `Long` 除法（整数毫秒）而不是浮点：建窗耗时的判据是"有没有越过 ANR 线"，
 * 亚毫秒精度没有意义，而整数日志更好比对。
 */
private const val NANOS_PER_MILLISECOND = 1_000_000L
