package com.spacetraveler.porthole

import android.util.Log
import com.spacetraveler.surface.adapter.createSurfaceViewTextureFromBitmap
import com.spacetraveler.surface.adapter.surfaceViewBitmapOf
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
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.PhaseBasis
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.phaseBasisOf
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.blackhole.BlackHoleGlowPaths
import com.spacetraveler.blackhole.GravitationalLens
import com.spacetraveler.blackhole.adapter.BlackHoleLensBakeJob
import com.spacetraveler.blackhole.adapter.createBlackHoleLensTexture
import com.spacetraveler.compact.CompactStructure
import com.spacetraveler.star.StarApproach
import com.spacetraveler.star.StarCorona
import com.spacetraveler.star.StarDisc
import com.spacetraveler.star.StarExposure
import com.spacetraveler.star.StarLimbStructures
import com.spacetraveler.star.StarSurfaceDisc
import com.spacetraveler.star.buildJetMesh
import com.spacetraveler.star.buildJetPlumeMesh
import com.spacetraveler.star.adapter.StarLayerEntities
import com.spacetraveler.star.adapter.StarSurfaceBakeJob
import com.spacetraveler.star.adapter.CORONA_TEXTURE_SIZE_PX
import com.spacetraveler.star.adapter.PLACEHOLDER_TEXTURE_SIZE_PX
import com.spacetraveler.star.adapter.attachStarLayer
import com.spacetraveler.star.adapter.createAccretionRingTexture
import com.spacetraveler.star.adapter.createCoronaTexture
import com.spacetraveler.star.adapter.createLimbStructureTexture
import com.spacetraveler.star.adapter.createStarMeshResource
import com.spacetraveler.star.adapter.createStarSurfaceTexture
import com.spacetraveler.star.adapter.limbGlowColor
import com.spacetraveler.star.adapter.starBillboardBoundingBox
import com.spacetraveler.star.adapter.textureFromArgbPixels
import com.spacetraveler.star.adapter.unitStarDiscBoundingBox
import com.spacetraveler.star.starBillboardMesh
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.CrossBandFade
import com.spacetraveler.surface.cloud.CloudDomeParams
import com.spacetraveler.surface.cloud.SurfaceSkyDomeParams
import com.spacetraveler.surface.EarthSkinSuitability
import com.spacetraveler.surface.EscapeConeGuide
import com.spacetraveler.surface.GazeConeLod
import com.spacetraveler.surface.GazeConeMembership
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.RingProxy
import com.spacetraveler.surface.SphereProxy
import com.spacetraveler.surface.SurfaceBand
import com.spacetraveler.surface.SurfaceBandBodyFrame
import com.spacetraveler.surface.SurfaceBandSpec
import com.spacetraveler.surface.SurfaceQuadCoverage
import com.spacetraveler.surface.SurfaceViewImage
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.surface.SurfaceViewRasterizer
import com.spacetraveler.surface.T2TakeoverDecision
import com.spacetraveler.surface.T2TakeoverGate
import com.spacetraveler.surface.WindowContentState
import com.spacetraveler.surface.isNightSide
import com.spacetraveler.surface.sunElevationCos
import com.spacetraveler.surface.SURFACE_VIEW_SLICE_COUNT
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainRelief
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface
import com.spacetraveler.surface.adapter.SurfaceCarrier
import com.spacetraveler.surface.adapter.SurfaceWindowMaterialSlot
import com.spacetraveler.surface.adapter.createSurfaceViewQuadResource
import com.spacetraveler.surface.adapter.createSurfaceWindowMaterialSlot
import com.spacetraveler.surface.adapter.createRingMaterial
import com.spacetraveler.surface.adapter.createRingResource
import com.spacetraveler.surface.adapter.createSphereProxyMaterial
import com.spacetraveler.surface.adapter.createSphereProxyResource
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.surface.PlanetSurfaceView
import com.spacetraveler.surface.gpu.LandformPorts
import com.spacetraveler.surface.gpu.PlanetSurfaceRecipe
import com.spacetraveler.surface.gpu.PlanetSurfaceShaderRequest
import com.spacetraveler.skin.EarthIdentity
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.platform.EmulatorRuntime
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.horizon.WorldHorizon
import com.spacetraveler.navigation.StarDustFrame
import com.spacetraveler.navigation.StarDustStreak
import com.spacetraveler.navigation.StarDustWindowFrame
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.navigation.starDustApertureOf
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.warp.WarpLens
import com.spacetraveler.warp.WarpRedshiftCurtain
import com.spacetraveler.window.activity.SkyLayerVisibility
import com.spacetraveler.window.activity.WorldContentTier
import com.spacetraveler.window.activity.skyLayerVisibility
import com.spacetraveler.universe.adapter.cloudDomeRadiusM
import com.spacetraveler.universe.adapter.skyDomeRadiusM
import com.spacetraveler.universe.toImpostorKey
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.Locale
import com.spacetraveler.navigation.adapter.SkyOrientationSink
import com.spacetraveler.universe.adapter.BODY_HALO_SCALE
import com.spacetraveler.universe.BODY_SOLID_DRAW_STYLE
import com.spacetraveler.universe.adapter.BodyDiscSkin
import com.spacetraveler.universe.CelestialDepthCompression
import com.spacetraveler.universe.CelestialRenderPlacement
import com.spacetraveler.universe.CenterBodySurface
import com.spacetraveler.universe.CenterBodySurfaceStyle
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.adapter.EarthDiscRefresher
import com.spacetraveler.universe.adapter.DiscCloudInput
import com.spacetraveler.universe.adapter.ORBIT_LINE_HALF_WIDTH_DEG
import com.spacetraveler.universe.adapter.ORBIT_LINE_LOCKED_HALF_WIDTH_DEG
import com.spacetraveler.universe.adapter.ORBIT_RING_GROUP_COUNT
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.PERIPHERAL_STAR_MAGNITUDE_LIMIT
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetRings
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.SKY_ADDITIVE_DRAW_STYLE
import com.spacetraveler.universe.SKY_BACKGROUND_DRAW_STYLE
import com.spacetraveler.universe.adapter.SkyBackdropCover
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyImpostorGate
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.adapter.SkyDome
import com.spacetraveler.universe.SkyEyeAnchor
import com.spacetraveler.universe.SkyFrameGeometry
import com.spacetraveler.universe.SkyLayerDrawStyle
import com.spacetraveler.universe.SkyLayerRadii
import com.spacetraveler.universe.SkyNebula
import com.spacetraveler.universe.SkyStarPlacement
import com.spacetraveler.universe.SkyStarSpeckle
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.StarGlare
import com.spacetraveler.universe.StarGlareModel
import com.spacetraveler.universe.adapter.StarfieldSpec
import com.spacetraveler.universe.adapter.UniverseWorldDecorator
import com.spacetraveler.universe.VoidGalaxy
import com.spacetraveler.universe.adapter.VoidGalaxyImpostor
import com.spacetraveler.universe.adapter.VoidGalaxyImpostorScale
import com.spacetraveler.universe.adapter.bodyImpostorBoundingBox
import com.spacetraveler.universe.centerBodySurfaceOf
import com.spacetraveler.universe.compactStructureKindOf
import com.spacetraveler.universe.adapter.cachedBodyDiscAtlasOrNull
import com.spacetraveler.universe.adapter.createBodyImpostorMesh
import com.spacetraveler.universe.adapter.createBodyImpostorMeshModel
import com.spacetraveler.universe.adapter.createPlaceholderBodyDiscAtlas
import com.spacetraveler.universe.adapter.createClosedSkyLineMeshModel
import com.spacetraveler.universe.adapter.createCloudDomeEntity
import com.spacetraveler.universe.adapter.createCloudPuffEntity
import com.spacetraveler.universe.adapter.createDeepSkyMesh
import com.spacetraveler.universe.adapter.createDeepSkyMeshModel
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.universe.adapter.createProceduralStarPointMesh
import com.spacetraveler.universe.adapter.createSkyCoverEntity
import com.spacetraveler.universe.adapter.createSkyCoverMesh
import com.spacetraveler.universe.adapter.createSkyDomeEntity
import com.spacetraveler.universe.adapter.createStarHaloMesh
import com.spacetraveler.universe.adapter.createStarPointMesh
import com.spacetraveler.universe.adapter.createStarfieldEntity
import com.spacetraveler.universe.adapter.createStarfieldMaterial
import com.spacetraveler.universe.adapter.createSunDiskEntity
import com.spacetraveler.universe.adapter.createSunDiskMeshModel
import com.spacetraveler.universe.adapter.createVoidGalaxyMesh
import com.spacetraveler.universe.adapter.createVoidGalaxyMeshModel
import com.spacetraveler.universe.adapter.deepSkyBoundingBox
import com.spacetraveler.universe.adapter.staticDiscSlotPixels
import com.spacetraveler.universe.adapter.orbitGroupShouldShow
import com.spacetraveler.universe.adapter.orbitRingBoundingBox
import com.spacetraveler.universe.adapter.orbitRingGroupChanged
import com.spacetraveler.universe.adapter.splitOrbitRingGroups
import com.spacetraveler.universe.playerEyePositionM
import com.spacetraveler.universe.adapter.probePortalMaterial
import com.spacetraveler.universe.adapter.primeBodyDiscAtlasAsync
import com.spacetraveler.universe.adapter.sharedBodyImpostorTexture
import com.spacetraveler.universe.adapter.sharedDeepSkyAtlasTexture
import com.spacetraveler.universe.adapter.sharedStarDustStreakTexture
import com.spacetraveler.universe.adapter.sharedStarGlareTexture
import com.spacetraveler.universe.adapter.skyCoverRadiusM
import com.spacetraveler.universe.adapter.voidGalaxyBoundingBox
import com.spacetraveler.universe.adapter.voidGalaxyRadiusM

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
 * ⚠️ **上面那句只在太空段成立**（参照系是惯性系）。**表面段**（T3/T4）参照系是
 * **当地地平线** `SurfaceFrame.up`：玩家走一段弧 `up` 就转，同一片星空必须跟着转，
 * 否则表现为"怎么走星空都不变"。表面朝向改由 `GroundSkyOrientation` 给，
 * 见 `design/landing-and-terrain.md` §8.5 与 `changes/2026-11-17-ground-sky-and-airless-stars.md`。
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
 * @param deepSkyAtlasProvider 深空形态图集的**取用入口**（见 [sharedDeepSkyAtlasTexture]）。
 *   传 lambda 而不是贴图本身，是为了保留"首次用到才注册"的时机：图集是全局共享的 0.5 MB
 *   贴图，`TextureResource.create` 在模拟器上一次要 800–919 ms（KB C50），
 *   在构造期无条件建出来会把这段成本挪到每一次场景重建上。
 *   领域层不认识 `Context`，所以"读哪份图集"由组合根决定（带资产的/不带资产的）。
 * @param earthSkinProvider 真实地球皮肤的取用入口（见 [EarthSkin]）
 * @param starStageDirectionProvider 本系"到站船头"（天球系里系内局部 `+Z` 的方向）。
 *   仅用于把天球方向换算成天体固定系再查皮肤 / 地形（见 [SkyToBodyFrame] 与 BUG-0149 根因 C）。
 *   传 lambda 而不是值：到站方向会随"换一个行星系"改变，构造时固定一份必然过期。
 * @param terrainReliefProvider 地形**生成途径**的取用入口；`null` = 程序化（旧行为）。
 *   组合根按天体名决定走哪条途径（真实高程只有地球有数据），窗面模块只负责使用。
 *   第二个参数是**整份天体尺度**（种子 / 半径 / 气候 / 大气）：地貌配方按气候档挑、
 *   晶格尺度按半径换算，只给种子与半径会让"图案规律"与"选不选地貌"各缺一半输入。
 *   传 lambda 而不是实例，理由与 [deepSkyAtlasProvider] 相同：需要真实数据的途径
 *   才去读资产，`PortholeSpace` 不该在构造期就决定这件事。
 */
class PortholeSpace(
    private val content: SpatialViewContent,
    private var texture: TextureResource,
    private val catalog: StarCatalog?,
    private val deepSky: DeepSkyCatalog? = null,
    private val skyRadiusM: Float = PORTHOLE_SKY_RADIUS_M,
    private val deepSkyAtlasProvider: () -> TextureResource = { sharedDeepSkyAtlasTexture() },
    private val earthSkinProvider: () -> EarthSkin? = { null },
    private val starStageDirectionProvider: () -> Vec3 = { Vec3.FORWARD },
    private val terrainReliefProvider: ((label: String, body: BodyScale) -> TerrainRelief)? = null,
    /**
     * DEM 贴图来源（ADR-0024 §4 的 P2）：交给 GPU 窗面材质当 `DemElevationImage_file`。
     *
     * `null` = 不绑，着色器继续采样 `.usda` 里的 8 条灰带占位图（一眼看出贴图没进来）。
     */
    private val demTextureProvider: (() -> TextureResource?)? = null,
    /**
     * 真实反照率来源（P2-B4 / Gap 17b）：交给 GPU 窗面材质当 `AlbedoImage_file`。
     *
     * 与 [demTextureProvider] 分开：高程图是灰度、反照率是彩色，两者进不同的 image 节点。
     * `null` = 不绑，着色器继续采占位斜坡（`debug 28` 看到 8 条灰带即为"没绑上"）。
     */
    private val albedoTextureProvider: (() -> TextureResource?)? = null,
) : SkyOrientationSink {

    /**
     * 真实地球皮肤（进程内只解一次；失败为 `null`）。
     *
     * `lazy` 而不是每帧问一次：解码是 2048×1024 + 四级 mip，约 30 ms / 11 MB，
     * 绝不能出现在帧循环里。`null` 时 T1 退回程序化色板（旧行为）。
     */
    private val earthSkin: EarthSkin? by lazy { earthSkinProvider() }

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
     * 跃迁逼近的**目的地星系占位**实体（独立于团成员层，见 [showVoidGalaxyImpostor]）。
     *
     * `null` = 还没挂过（或已摘掉）。平时只隐藏、不摘：同一条逼近里"贴脸后又拉远"很常见。
     */
    private var voidGalaxyImpostor: Entity? = null

    /** 占位的材质（亮度写这里；与网格分开持有，才能逐帧改色而不重建几何）。 */
    private var voidGalaxyImpostorMaterial: UnlitMaterial? = null

    /** 占位的网格（单位四边形，tint 与图集格烘在顶点色 / UV 里）。 */
    private var voidGalaxyImpostorMesh: MeshResource? = null

    /** 占位身份指纹（label + 图集格 + 方位）；`null` = 当前没挂。 */
    private var voidGalaxyImpostorKey: String? = null

    /** 占位的天球方向（重算位置用；单位向量）。 */
    private var voidGalaxyImpostorDirection: Vec3? = null

    /** 上一次写进实体的半边（米）；`< 0` = 还没写过。 */
    private var voidGalaxyImpostorHalfSizeM: Float = -1f

    /** 上一次写进材质基色的亮度；`< 0` = 还没写过。 */
    private var voidGalaxyImpostorBrightness: Float = -1f

    /**
     * 星点 / 晕圈两层是否被剖面**关掉**（虚空档为 true）。
     *
     * 关掉的不是"不显示"，而是"不该存在"：HYG 是太阳邻域的星表（见 `navigation/SkyProfile`），
     * 站在别的星系团里那些恒星既不该在、也没有坐标意义。所以除了隐藏实体，
     * 还要让 [attachSkyLayers] 的补建逻辑**不要**把它们建回来。
     */
    private var starCatalogSuppressed: Boolean = false

    /**
     * 程序化星点层要用哪颗星系的星点（`null` = 当前剖面不需要这一层）。
     *
     * 母星系 / 虚空 / 疾驰档传 `null`：那几档的星点来自 HYG 星表或干脆没有，
     * 拿别处撒的程序化星点凑数会与窗外内容矛盾。
     *
     * 只存**星系 id**、不直接存星点表：星点表要等 `SkyStarPlacement` 的权重表烘好
     * （主线程烘 = 3.1 s 卡死），所以真正的生成放在 [pumpProceduralStars] 里按帧等。
     */
    private var proceduralStarGalaxyId: String? = null

    /** 已生成好的程序化星点表（`null` = 还没生成 / 当前不需要）。 */
    private var proceduralStarSpecks: List<SkyStarSpeckle.Speck>? = null

    /**
     * 程序化星点层的**共用网格**（全场景一份）。
     *
     * 与 [sharedStarPointMesh] 分开持有：两者可能同时存在（切剖面时旧的还没关），
     * 共用一个字段会让"关旧网格"把新的也关掉。
     */
    private var sharedProceduralStarMesh: MeshResource? = null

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
     * 天体层的材质（**全场景一份**，与 [bodyImpostorMesh] 同属一个实体）。
     *
     * 为什么要留引用：地球圆面（T0）会按观察者重烘贴图（BUG-0149 方案 A），
     * 重烘完成后要把新图集换绑到这份材质上。每次换贴图都从实体上现取材质
     * 要走 `ModelComponent.materials` 那条反射路径（见 `planetProxyMaterials` 的注释），
     * 而这里换绑频率是"每转 10° 一次"，没有理由冒这个险。
     *
     * `null` = 天体实体还没建出来（或建失败）。
     */
    private var bodyImpostorMaterial: UnlitMaterial? = null

    /**
     * 当前挂在材质上的天体圆面图集（`null` = 仍是 [BodyLayerPresentation.texture] 那份首建图）。
     *
     * 与 [bodyImpostorMaterial] 配对：换绑之后旧图集由本类关闭（BUG-0112 / 0115 的纪律：
     * 材质换下来、且没人再引用时才能关）。
     */
    private var currentBodyDiscTexture: TextureResource? = null

    /**
     * 地球圆面重烘的后台线程（单线程，见 [EarthDiscRefresher] 的参数约定）。
     *
     * 与 T2 窗面贴图那条 [surfaceUploadExecutor] 分开：两条链的节流与优先级不同，
     * 共用一个线程会让"重烘圆面"把窗面上传挤后几百毫秒。
     */
    private val earthDiscUploadExecutor: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ST-T0-EarthDisc").apply { isDaemon = true }
        }

    /** 重烘结果回主线程换绑（`setBaseColorTexture` / `close` 都在主线程）。 */
    private val earthDiscUploadHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 地球圆面（T0）按观察者重烘的调度器；`null` = 没有真实皮肤（`DEBUG_EARTH_REAL_SKIN=false`）。
     *
     * 初值取 [PhaseBasis.DEFAULT_VIEW]：首建图集烘的就是 `+Z` 那半球，
     * 所以"观察者正好在 0°E / 0°N 上空"时不会白烘一次。
     */
    private val earthDiscRefresher: EarthDiscRefresher? by lazy {
        // 退化路径（加法圆面）没有图集槽，也就没有"地球槽"可重烘：直接不建调度器
        if (!discAtlasEnabled()) return@lazy null
        val skin = earthSkin ?: return@lazy null
        EarthDiscRefresher(
            skin = skin,
            // 传函数而不是数组：首次重烘要现算四张行星圆面（真机 5020 ms），
            // 必须在 refresher 自己的后台线程上花，不能在这里（主线程）先算一遍（BUG-0342）
            staticSlots = ::staticDiscSlotPixels,
            executor = earthDiscUploadExecutor,
            postToMain = { runnable -> earthDiscUploadHandler.post(runnable) },
            onTextureReady = ::applyEarthDiscAtlas,
        )
    }

    /**
     * 地球（T0 圆面）当前要叠的云层；`null` = 本系里没有地球 / 地球没有大气 / 云量为 0。
     *
     * ## 为什么放在这里、而不是每次重烘时现算
     *
     * 云层只在**行星系变化**时才会变（种子来自星球名，云量来自它的外观配方），
     * 而重烘请求每帧都可能来。每帧重建一个 [DiscCloudInput] 只是多一次哈希，
     * 但更重要的是"重烘判据"要能比较**同一个对象**：放进字段之后，
     * `EarthDiscRefresher` 用 `==` 就能判断"这张图的云层过期了吗"（BUG-0156 复现 #4：
     * 首建图集时还没有云数据，不重烘就永远画不出云）。
     *
     * 线程：只在主线程写（[updateCruiseSkyBodies]）与读（[requestEarthDiscRefresh]）。
     */
    private var earthCloud: DiscCloudInput? = null

    /** [skyToBodyFrameOf] 的缓存键：上一次换算用的到站船头（换系时就变）。 */
    private var cachedBodyFrameForward: Vec3? = null

    /** [skyToBodyFrameOf] 的缓存值；与 [cachedBodyFrameForward] 成对出现。 */
    private var cachedBodyFrame: SkyToBodyFrame? = null

    /**
     * 天球系 → 天体固定系 的映射（按到站船头缓存，换系时重算）。
     *
     * ## 为什么圆面 / 球面代理必须先过这一层
     *
     * `SkyBody.direction` 是**天球系**的眼 → 球心方向，而皮肤（真实反照率、经纬度、
     * 地形高度）全部按**天体固定系**索引。少这一层换算，经度就会差 180°
     * （`starStageDirection = (0,0,-1)` 时映射是 `(−x, y, −z)`）：
     * 2026-11-20 实测 `land 50000000 2 23 10`（撒哈拉上空）时圆面中心被烘成 23°N / 170°W
     * （BUG-0149 根因 C）。地形那一侧早在 BUG-0138 就改用天体固定系了，
     * 这里补上之后三档才看的是同一片大陆。
     *
     * 缓存理由：每帧每个天体都会问一次，而 `SkyToBodyFrame` 里有两个叉积 + 三次归一化。
     */
    private fun skyToBodyFrameOf(): SkyToBodyFrame {
        val forward = starStageDirectionProvider()
        val cachedForward = cachedBodyFrameForward
        if (cachedForward != null && cachedForward.distanceTo(forward) < 1e-6f) {
            cachedBodyFrame?.let { return it }
        }
        val frame = SkyToBodyFrame(forward.toDoubleVec3())
        cachedBodyFrameForward = forward
        cachedBodyFrame = frame
        return frame
    }

    /**
     * 天体 impostor 的重建门控：方位 / 半角 / 颜色 / 相位太阳方向都没明显变化时跳过
     * `replaceWithMeshModel`。超巡平飞时约 96% 的帧被挡掉（视差角 0.002°/帧 < 0.05° 阈值）。
     *
     * 只被 [replaceBodyImpostorsWithoutDetachingStar] 读写；走"拆球重建"的另一条路径
     * （[showBodyImpostors] / [clearSkyBodies]）必须 `reset()`，否则旧签名会挡掉必要的一次重建。
     */
    private val bodyImpostorGate = SkyBodyImpostorGate()

    /**
     * 跃迁退出窗口期的**信标**网格（白像素→光斑）；与真天体层分离。
     *
     * 窗口内真中心天体隐藏，只显示这一层；抵达后清空。
     */
    private var warpBeaconMesh: MeshResource? = null

    /**
     * 系内行星轨道线网格，**按半长轴分组**（内→外，当前 [ORBIT_RING_GROUP_COUNT] 组），每组一份网格。
     *
     * ## 为什么不是一份（2026-11-10，BUG-0065 §12）
     *
     * `replaceWithMeshModel` 是**按顶点线性**的平台成本（KB `06-api-surface` §7.4.1：
     * 11.5 ms / 1000 顶点）。13 条 × 128 段 = 6.7k 顶点 ⇒ 整块替换一次 **79–95 ms**，
     * 超巡时每 4 帧付一次，主线程一半时间耗在这上面。
     *
     * 拆组后每次只重传"真的变了"的那组（6 组时约 1/6 顶点 ⇒ 19 ms，实测见常量注释），
     * 而且各组的角速度天然不同：船动一点，内行星轨道投到天球上的方向变化
     * 最快、外行星最慢，正好对应"各自按需重建"。
     *
     * 首建成本也按组摊：`createWithMeshModel` 约 0.5 s/个（KB 同节），
     * 三份必须**分帧**建（[pumpOrbitGroupBuilds]），否则一次 1.5 s 会重演启动 ANR。
     */
    private val orbitGroupMeshes = arrayOfNulls<MeshResource>(ORBIT_RING_GROUP_COUNT)

    /**
     * 每组**上一次真正烘进网格**的那批轨道线（用于判断这一组还要不要重建）。
     *
     * `null` = 这组还没画过。判据见 [orbitRingGroupChanged]：只比较采样方向与样式，
     * 不比较船位 —— 船位只是"要不要看"的粗筛（在 `OrbitRingRefreshGate` 里），
     * 到了这里必须按"这一组的线到底偏了多少"决定，否则所有组又会被一起重建。
     */
    private val orbitGroupDrawnPaths = arrayOfNulls<List<OrbitRingPath>>(ORBIT_RING_GROUP_COUNT)

    /**
     * 待建网格的组：组号 → 这一组要画的线。
     *
     * 键存在即"这组还没建出 `MeshResource`"。队列顺序 = 组号从小到大（内→外），
     * 让玩家先看到离自己最近的那几条轨道。
     */
    private val orbitGroupPendingPaths = HashMap<Int, List<OrbitRingPath>>()

    /**
     * 轨道线当前是否该显示。
     *
     * 网格建过就一直在（只做显隐），所以"新建的窗该不该把轨道线露出来"
     * 不能靠网格是否存在判断，必须单独记一位。
     */
    private var orbitRingsVisible: Boolean = false

    /**
     * 每一组轨道线是否属于**当前**行星系（`true` = 这一组这帧该被看见）。
     *
     * ## 为什么必须单独记（BUG-0278）
     *
     * 六个组一旦建过网格就常驻：换到行星更少的系时，分不到线的组如果只是"跳过"，
     * 上一次行星系烘进去的网格会继续显示 —— 实测形态是 HUD 写"行星 1"、窗外却有
     * 七八条同心轨道，且恒星不在环心（环心还是上一个系的恒星方向）。
     *
     * 所以"该不该显示"必须由**这一帧的轨道线列表**显式算出来
     * （[com.spacetraveler.universe.orbitGroupShouldShow]），不能由"网格是否存在"推断。
     * 所有显隐写入（`showOrbitRings` / `pumpPendingOrbitGroupBuilds` / `clearOrbitRings`）
     * 都必须乘上这一位。
     */
    private val orbitGroupActive = BooleanArray(ORBIT_RING_GROUP_COUNT)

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

    /** 天体世界视界线网格；轴向变化 > 0.15° 或角半径变化 > 0.05° 时才重建。 */
    private var worldHorizonMesh: MeshResource? = null

    /** 上一帧画出的世界视界线轴向（船 → 天体球心，天球坐标）。 */
    private var worldHorizonAxis: Vec3? = null

    /** 上一帧画出的世界视界线角半径（度）。 */
    private var worldHorizonHalfAngleDeg: Float = -1f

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
     * 地面天空太阳盘（Phase 2.2）的**四边形网格**。
     *
     * 与 [starGlareMesh] 是两样东西：那个是巡航天球系里随船旋转的眩光，这个是贴地时
     * 按当地 ENU 方向摆的太阳本体。方向 bake 进顶点，太阳方向变了才重建
     * （换落点 / 行星自转，几分钟量级，不是每帧）。
     */
    private var sunDiskMesh: MeshResource? = null

    /** 建太阳盘网格时用的方向（ENU，单位向量）；用来判断"太阳方向变没变、要不要重建"。 */
    private var sunDiskDirectionEnu: Vec3? = null

    /** 建太阳盘网格时用的半角（度）；用来判断"半角变没变、要不要重建"。 */
    private var sunDiskHalfAngleDeg: Float = -1f

    /**
     * 行星 T1 球面代理：按 label 缓存网格（换细分才重建）。
     *
     * `createWithMeshModel` ~0.5 s，禁止每帧重建；接近时只改 Transform。
     */
    private val planetProxyMeshes = HashMap<String, PlanetProxyMeshCache>()

    /**
     * 行星星环代理网格缓存（阶段 2.4）：key = `行星名#太阳方向量化键`。
     *
     * 环面几何不随细分换档（环的径向/角向段数固定），但顶点色把 Lambert + 行星阴影
     * 烘进去了，所以与球面代理一样按 [quantizedSunDirectionKey] 分桶缓存。
     */
    private val planetRingMeshes = HashMap<String, MeshResource>()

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

    /**
     * 上一次打印「着色器入射参数」数值读数的时间戳（纳秒）；[Long.MIN_VALUE] = 还没打过。
     *
     * 用途见 `useShaderSurface` 里 `SURFACE-GPU-RAY:` 那条日志：窗面被淡化混色之后，
     * 屏幕像素不能反推 `centerDirStage` / 射线基，只能从写入侧取证（BUG-0154 §10.7）。
     *
     * 初值必须是 `0L` 而不是 `Long.MIN_VALUE`：`System.nanoTime()` 减 `Long.MIN_VALUE`
     * 会溢出成负数，条件恒为假 ⇒ 一条日志都打不出来（2026-11-22 实测踩到）。
     */
    private var lastShaderRayLogNanos = 0L

    /** `SURFACE-GPU-RAY:` 的打点间隔（纳秒）：2 s 一条，够看，又不刷屏。 */
    private val shaderRayLogIntervalNanos = 2_000_000_000L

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
     * 每扇窗上一次算出的**像素足迹**（米，键 = 舷窗 id）。
     *
     * 只用于 [surfaceBandStatusText]：GPU 判据（≥ 64 m）的输入必须能回读，
     * 否则"GPU 为什么没接管"只能靠猜 —— 本项排查就卡在这一点上。
     */
    private val lastFootprintByWindow = HashMap<Long, Double>()

    /**
     * 每扇窗**上一次被 GPU 拒绝的原因**（键 = 舷窗 id；`null` = 已接管或还没算）。
     *
     * 只在**原因变化时**打一行日志（同一条原因每帧打会把日志冲掉）。
     * 为什么需要它：`supportsGpuPath` 现在的判据有三条（足迹 / 球内 / 地貌闸门），
     * 少了这一行就只能看到"GPU 没接管"，分不清是"没进 T2"还是"进了但走了 CPU"。
     */
    private val gpuGateReasonByWindow = HashMap<Long, String>()

    /**
     * 每扇窗**在途**的分片光栅化任务（键 = 舷窗 id，插入顺序 = 推进顺序）。
     *
     * ## 为什么要分片（BUG-0065 §9 未决项 1）
     *
     * 帧预算只能限制"一帧画几扇"，限制不了**单扇**成本：模拟器一整扇 130–270 ms。
     * 分片把它摊到 [SURFACE_VIEW_SLICE_COUNT] 帧上，单片约 33–68 ms，
     * 才可能落进帧预算量级。
     *
     * ## 为什么按窗存而不是一个大队列
     *
     * 各窗几何独立（`eyeM` / `viewport` / `painter` 都冻结在任务里）。
     * 存成按窗的 map 后，同一扇窗下一帧只是"接着画"，不会因为别的窗插队而丢掉进度。
     *
     * 清空时机：换天体、窗休眠、离开 T2 带、dispose —— 四处都要清，
     * 否则旧任务会把上一个天体的地表画到新窗上。
     */
    private val surfaceRenderTasks = LinkedHashMap<Long, SurfaceRenderTask>()

    /**
     * 窗面贴图槽里现在装的是**哪一颗天体**的地表（`null` = 还没装过）。
     *
     * 用途只有两件事，都靠"换天体"这个事件触发：
     * 1. 在途分片任务作废（它们冻结的是上一颗天体的几何）；
     * 2. 贴图槽标脏（旧图保留但先不显示，见 `SurfaceWindowMaterialSlot.markStale`）。
     *
     * **离开带时不要清空它**：同一颗天体离开再回来，旧图仍然有效，
     * 清了就白付一次 800–919 ms 的贴图重建。
     */
    private var surfaceTextureBodyLabel: String? = null

    /**
     * 上一次记录的「天球圆面没接管」原因**类别**（key = 天体 label，value = 括号前的类别键）。
     *
     * 存在的理由：外部视角下"窗外没有行星"有两种完全不同的原因 —— **框不进窗**
     * 与**该画但没画**（参数不可用 / 别的带已接管 / 世界根未建）。两者在截图上都是星空，
     * 只能靠这条读数区分。只在**类别**变化时打一行，60 Hz 下不刷屏
     * （存整条原因串会让逐帧变的夹角值把去重顶掉，见 [logDiscSkip] / BUG-0183）。
     */
    private val discSkipReasons = HashMap<String, String>()

    /**
     * 记一次「圆面没接管」的原因（同一天体、同一**类别**只打一次日志）。
     *
     * 去重键用 [discSkipLogCategory]（括号前的类别），**不是**整条原因串：
     * 原因里带着「最近窗法线夹角=47.0° 天体半角=0.03°」这种逐帧变的量，按整串比等于没去重 ——
     * 2026-11-23 实测 T1 接近段每帧一条（5 s 内 537 行），把「圆面已接管」那一行顶出了
     * logcat 环缓冲，取证时只能看到"未接管"看不到"接管过"（BUG-0183，与 BUG-0179 / BUG-0128 同类）。
     *
     * 换类别（锥外 → 角径过小 → T2 接管）时照旧各打一行，读数不会因此变哑。
     *
     * @param label 天体 label（与 [SkyBody.label] 同一套 key）
     * @param reason 一句话原因，取值来自 [updatePlanetSphereProxies] 的几个出口
     */
    private fun logDiscSkip(label: String, reason: String) {
        val category = discSkipLogCategory(reason)
        if (discSkipReasons.put(label, category) == category) return
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-DISC: 未接管 天体=$label 原因=$reason")
    }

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
     * 后台建贴图的**单线程**执行器。
     *
     * ## 为什么必须离开主线程（2026-11-10，BUG-0065）
     *
     * 模拟器实测 `TextureResource.create(bitmap)` 单次 **800–919 ms**（128×85 与 128×131 一样慢，
     * 说明是平台的对象成本，不是像素搬运）。按"每帧换一张图"的写法，这一项就占满整帧，
     * 帧率退到 0.5 fps —— 而 `t2Raster`（真正的光栅化）现在只有 108–233 ms。
     *
     * 官方 api-reference 的 `TextureResource.create` **没有 `@MainThread`** 标注，
     * 所以按"允许后台"实现；若平台实际要求线程绑定，`create` 会抛异常，
     * 由 [backgroundTextureUploadUsable] 永久降级回主线程同步路径。
     *
     * 单线程而非线程池：贴图要按提交顺序绑到各自的窗上，并发反而会打乱"新图先于旧图"的顺序。
     */
    private val surfaceUploadExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ST-T2-Upload").apply { isDaemon = true }
        }

    /** 后台建好贴图后回主线程换绑（`setBaseColorTexture` / `close` 都在主线程）。 */
    private val surfaceUploadHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 后台建贴图是否可用。
     *
     * `false` = 平台要求线程绑定（`create` 在后台抛异常），此后**永久**走主线程同步上传 ——
     * 慢，但至少是对的。这个开关只在第一次真跑时才会翻，不用配置。
     */
    @Volatile private var backgroundTextureUploadUsable = true

    /** 本对象是否已 dispose：后台任务回来时用它挡掉"往已销毁实体上绑贴图"。 */
    @Volatile private var disposed = false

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
     * T2 窗面（CPU 贴图四边形）的**跨带淡化**斜坡。
     *
     * 只对 CPU 四边形生效：GPU 窗面（`ShaderGraphMaterial`）平台拿不到可变 alpha
     * （KB 06 §4.0.4.2 第 8 条：`inputs:opacity` 只能是常量），所以那条路上层切换仍是瞬时的。
     *
     * 为什么值得留着：CPU 路径是 GPU 材质加载失败时的**唯一降级**，也是 `surface gpu
     * product off` 的 A/B 路径；两条路的表现不该一个是硬切、一个是渐变。
     */
    private val surfaceViewFade = CrossBandFade()

    /** 上一帧推进 T2 淡化斜坡的时刻（纳秒）；与球面代理的时钟分开，避免互相吞掉步长。 */
    private var lastSurfaceFadeNanos = 0L

    /** 上一次 T2 淡化斜坡的目标（1 / 0）；只在换向时打一行日志，不每帧刷屏。 */
    private var lastSurfaceFadeTarget = -1f

    /**
     * 产品舷窗的 T2 窗面**允不允许走 GPU 着色器**。
     *
     * 默认 `true`（这就是"把地表渲染交给 GPU"这条路线本身）。
     * 置 `false` 时全部退回 CPU 光栅 —— 唯一的用途是在同一进程、同一视点做
     * A/B（`surface gpu product on|off`），用来判"画面对不对"是 GPU 这一侧的问题，
     * 还是本来就不对。**不是产品开关**：玩家没有入口，也没有持久化。
     */
    private var productShaderSurfaceEnabled = true

    /**
     * 天球圆面外圈的**临边大气光晕**是否显示（`surface gpu halo on|off` 的口子）。
     *
     * 与 [productShaderSurfaceEnabled] 同一条定位：只服务于同帧 A/B，不是产品开关。
     * 关掉之后圆面照画，只是没有那一圈"大气比本体大一点"的发光。
     */
    private var skyDiscHaloEnabled = true

    /**
     * 正被 T2 窗面贴图接管的天体 label（`null` = 没有）。
     *
     * 同一颗天体**不能同时**用两种画法：T1 球面代理是 3D 球，T2 是贴在窗平面上的
     * 逐像素贴图。两者叠在一起时，贴图遮蔽球体，但球体仍在深度里（多一次绘制、
     * 边缘还可能从贴图缝隙露出来）。所以 [updatePlanetSphereProxies] 会跳过这个 label。
     *
     * ## 什么时候才写（BUG-0069 的教训）
     *
     * 不是"一进带"就写，而是**每一扇有窗面的窗都拿到了这一颗天体的图**之后才写。
     * 贴图在后台建（800–919 ms），此前窗面四边形是隐藏的；若提前宣布接管，
     * 球面代理会同时被跳过 ⇒ 窗外只剩星空，读起来像"天体消失了"。
     *
     * 只由 [showSurfaceView] / [hideSurfaceView] 写。
     */
    private var surfaceViewBodyLabel: String? = null

    /**
     * 上次打过的"中心天体远场层被 T2 窗面收起"的读数（`天体|收起`）。
     *
     * 只用来**去重日志**：本帧"远场纸板 / 真球该不该收起"是每帧算的，
     * 每帧打一行会把 `SURFACE-*` 全淹掉（BUG-0128 的同一课）。
     *
     * 为什么值得单独打一行：模拟器截图管道会冻结（KB C93），
     * "远场层到底收起了没有"在画面上取证不到，只能靠这行日志对账。
     */
    private var lastCenterFarFieldLog: String? = null

    /**
     * T1 → T2 交接门（逐帧喂每扇窗的内容状态，连续确认够帧数才允许接管）。
     *
     * 存在的理由见 [T2TakeoverGate] 与
     * [BUG-0157](../docs/bugs/BUG-0157-surface-handover-black-frame.md) 根因 D：
     * 旧判据把"这扇窗还没有四边形"当成就绪，导致"代理已淡走、窗面还没出来"的黑缝。
     *
     * 生命周期：只由 [showSurfaceView] 每帧 [T2TakeoverGate.decide] 推进；
     * 换天体 / 退出窗面时 [T2TakeoverGate.reset]（那之后"连续确认"不再有意义）。
     */
    private val t2TakeoverGate = T2TakeoverGate()

    /**
     * 这一帧哪些窗的 **GPU 窗面**（`ShaderGraphMaterial`）正在显示。
     *
     * 只由 [showSurfaceView] 的逐窗分支维护：GPU 分支加、CPU 分支减。
     * 它不是"画过一帧就算"的持久标记 —— 一旦某扇窗这一帧退回 CPU（足迹太小 /
     * 着色器塌了），它必须立刻从集合里去掉，否则接管门会拿一个不存在的窗面当就绪。
     *
     * 为什么不读 `rig.shaderSurface?.isBuilt`：`isBuilt` 只代表实体在，"可见"是靠
     * `setVisible` 把实体挪出 / 挪回视野实现的（平台没有可读的 `isVisible`，KB 06 §4.0.4.1），
     * 所以"活着"只能由**这一帧真的走了 GPU 分支**来表达。
     */
    private val gpuSurfaceWindowIds = HashSet<Long>()

    /**
     * 逐窗的**太阳高度余弦**（窗心处 `光向 · 视线` 余弦，>0 = 白天侧，<0 = 夜面）。
     *
     * 用途只有一个：给"黑帧"归因。纯黑的一帧可能是**夜面本来就在阴影里**（真实），
     * 也可能是**首帧退化**（缺陷）；两者在截图上长得一样，只能靠这条几何读数区分
     * （BUG-0157 §5）。只在 GPU 路径写（CPU 路径没有主星方向可用）。
     */
    private val sunElevationCosByWindow = HashMap<Long, Double>()

    /** 上一次打出的 T2 接管门读数；只在变化时打日志，避免每帧刷屏。 */
    private var lastT2TakeoverReadout: String? = null

    /**
     * **T3 真几何地形**正在画的那颗天体（label）。`null` = T3 没接管。
     *
     * ## 为什么不能复用 `surfaceViewBodyLabel`
     *
     * T3 接管时必须调 [hideSurfaceView]（把 T2 窗面四边形收起来），而它会清掉
     * `surfaceViewBodyLabel`；于是下一帧 [updateCruiseSkyBodies] 会把这颗天体当成
     * "没人画"，重新建出 T1 球面代理 —— 球心被壳深钳在 0.92 × 天球半径、半径按
     * 保角径撑到几乎等于球心距，**球面离眼只剩约 5 m**（实测 1000 m 壳、贴地 30 m
     * 时：球心 920 m、半径 915 m、张角 84°）。结果是一颗光滑的球糊满整扇窗，
     * 地形块全被挡在球外，观感是"一片没有细节的平板"（2026-11-17 用户反馈「效果极差」）。
     *
     * 所以这里需要一条**独立于 T2 交接**的抑制通道：T3 期间这颗天体的代理与 impostor
     * 一律不建（由 [com.spacetraveler.surface.adapter.TerrainSurfaceRig] 的地形块代替它）。
     *
     * 只由 [setTerrainOwnedBody] 写。切片 G2/G3 把窗面四边形从产品路径退掉之后，
     * 这条通道会成为"谁画这颗天体"的唯一开关。
     */
    private var terrainOwnedBodyLabel: String? = null

    /**
     * T1 球面代理的**跨带淡化**状态：`天体 label → 斜坡`（世界级一份，与实体同一套 key）。
     *
     * 用户 2026-11-18 反馈：「靠近时突然切换成球体模型」「飞行一段距离球体突变一次」。
     * 那条"突变"是层切换本身造成的：代理只在某一帧整层出现 / 整层消失。
     * 这里给每个 label 一条 [com.spacetraveler.surface.CrossBandFade] 斜坡，
     * 由 [updatePlanetSphereProxies] 每帧推进，写进代理材质的 `setOpacity`。
     *
     * 只在 [updatePlanetSphereProxies] 里读写，不进任何日志字符串（每帧变动的量）。
     */
    private val planetProxyFades = HashMap<String, ProxyFadeState>()

    /**
     * 上一帧推进淡化斜坡的时刻（纳秒）。`0` = 还没跑过第一帧（第一帧 `deltaSeconds` 按 0）。
     *
     * 为什么不用调用方传 dt：`updatePlanetSphereProxies` 是"每帧一次"的内部步骤，
     * 它的调用链上有多处提前 return（无天体 / 跃迁档），传参会到处漏；时钟在这里取一次最可靠。
     */
    private var lastPlanetProxyFadeNanos = 0L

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
     * 共享宇宙世界的**根实体**（`null` = 世界还没建）。
     *
     * 给"要在窗外可见"的实体用：舷窗窗面是 **Portal**，玩家透过窗只看到这棵树里的东西。
     * 只 `SpatialViewContent.addEntity` 的实体属于房间世界，摆在窗外 9.2 m 处时
     * 窗外一片空白（2026-11-15 模拟器实测：截图与"什么都没画"逐像素相同）。
     *
     * 世界根在 Stage 原点、`TransformComponent` 为零，所以**局部坐标 = Stage 坐标**，
     * 挂上去的实体按 Stage 坐标摆位即可，不需要换算。
     */
    val universeWorldRoot: Entity?
        get() = sharedWorld?.world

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
     * 本帧的**渲染分级计划**（`天体 id → 层级`）；空 = 按旧判据（单一角径阈值）画。
     *
     * ## 它解决什么
     *
     * 方案 `docs/design/render-target-tiers-and-leg-pacing.md` §10 第 7 步要求"按层级选建件
     * 路径"。分级判据（`universe/RenderTiers`）是纯函数，画法是本类的事 —— 中间必须有一份
     * **只读的计划**，否则本类就得自己再判一次角径与角色，两套判据必然漂移。
     *
     * ## 语义
     *
     * - `null` 之外的空表 = 分级关闭（`render tiers off`）：所有分支退回旧阈值；
     * - 表里没有某个天体 = 这一档不由分级决定，同样退回旧阈值。
     *
     * 写者只有一个：组合根（`PortholeEditorHost.advanceRenderTiers`）。
     */
    var renderTierPlan: Map<String, RenderTier> = emptyMap()

    /**
     * 本帧**实际画出来**的层级（`天体 id → 层级`）；空 = 这一帧窗外没有分级管理的天体。
     *
     * ## 它和 [renderTierPlan] 的分工（这一对不能合并）
     *
     * | 表 | 谁写 | 含义 |
     * | --- | --- | --- |
     * | [renderTierPlan] | 组合根 | **要求**画到哪一档（分级判据的结论） |
     * | `drawnTierPlan` | 本类 | **实际**画到了哪一档（这一帧真的走了哪条画法） |
     *
     * 两张表在正常帧里应当一致；不一致就是"渲染侧没能兑现计划"（例如代理网格建失败退回
     * impostor）。分级装载流水线要的就位事件只能取自后者 —— 拿计划当就位等于"没有实体也报
     * 就位"（方案 §8.1 的硬约束）。
     *
     * ## 为什么按天体拆开（§15.3 S3「逐天体拆档」）
     *
     * 旧实现只有一句笼统的"天体层建好了"。抵达门问的是**主目标那一颗**是否到位，
     * 而画法有四条互斥路径（T2 窗面 / T3 地形 / 球面代理 / impostor 合批）。不逐天体记账，
     * 就只能回答"这一层里有没有东西"，那会把"别人画好了"当成"它画好了"。
     *
     * ## 取值口径
     *
     * - `WORLD` / `SHELL`：T3 地形 / T2 窗面接管；
     * - `PROXY`：球面代理且物理半角 ≥ 12°；
     * - `LOW`：球面代理且物理半角 < 12°（低模球，方案 §4），或中心天体真球；
     * - `PLATE`：离屏圆面 / impostor 合批里的四边形；
     * - 表里**没有**某个天体 = 这一帧它一个实体都没有（建件失败 / 不在视野）。
     *
     * 写者只有一个：本类的天体层刷新（[updateCruiseSkyBodies] / [showSkyBodies]）；
     * 读者只有一个：组合根（`PortholeEditorHost.advanceRenderTiers` 转给分级泵）。
     */
    var drawnTierPlan: Map<String, RenderTier> = emptyMap()
        private set

    /**
     * 本帧**建件失败**的天体（`天体 id → 原本要建的层级`）；空 = 没有失败。
     *
     * ## 为什么必须和 [drawnTierPlan] 分开
     *
     * "这一帧没画出来"有两种完全不同的原因，混在一起就会把前者当成后者：
     *
     * | 原因 | 正确反应 |
     * | --- | --- |
     * | 本来就不该画（不在注视锥 / 分级计划只要求贴片） | **什么都不做**，下一帧还在就还在 |
     * | 该画却没画出来（网格 / 材质建失败） | 报 `reportFailed`，让装载流水线降级 |
     *
     * 只看"计划 ≠ 实际"分不出这两种：注视锥外的行星计划是 `PROXY`、实际是贴片，
     * 那是设计如此，报失败会把入场级别降掉。所以失败由**真正尝试建件的那一处**记账，
     * 组合根只负责转发。
     *
     * 写者只有一个：本类的天体层刷新；读者只有一个：组合根（`advanceRenderTiers`）。
     */
    var failedTierPlan: Map<String, RenderTier> = emptyMap()
        private set

    /**
     * 天体在本项目里的**目标 id**：`bodyId` 优先，老快照没有时退回显示名。
     *
     * 必须与组合根 `renderTargetIdOf` 同一条规则，否则"计划"与"实际"对不上号。
     *
     * @param body 窗外天体
     */
    private fun drawnTierIdOf(body: SkyBody): String = body.bodyId ?: body.label

    /**
     * 窗外这个天体在本帧分级计划里应走哪一档；分级关闭 / 没登记时 `null`。
     *
     * @param body 窗外天体
     */
    private fun plannedTierOf(body: SkyBody): RenderTier? =
        renderTierPlan[body.bodyId ?: body.label]

    /**
     * 中心天体是否按**真球**画（[showCenterBodySphere]）。
     *
     * ## 为什么 `LOW` 就画真球
     *
     * `typeCeiling(STAR) = LOW` 的意思是"恒星没有地表带，低模球就是它的终态"
     * （`RenderTiers.typeCeiling` 的 KDoc），**不是**"要画得比现在差"。
     * 现有 `showCenterBodySphere` 画的正是这颗恒星的终态（光球 + 光晕，没有地形），
     * 所以分级接管时 `LOW` 及以上都走它 —— 与旧阈值 2° 的结果逐段相同。
     *
     * ## 分级关闭时的旧判据
     *
     * `halfAngleDegrees > SPHERE_STAR_MIN_HALF_ANGLE_DEG`（2°）：抵达时 14°、远景 0.6°，
     * 两者都不落在模糊带上。
     *
     * @param body 中心天体
     * @return `true` = 真球；`false` = impostor 纸板
     */
    /**
     * 这一帧 T2 窗面是否**真的在画** `label` 这颗天体（而不是仅仅"宣布接管"）。
     *
     * 判据比 `surfaceViewBodyLabel` 严一档：贴图要真的在槽里、四边形要真的可见。
     * 只用 label 会有一种坏情形（2026-11-30 实测，见 [showSurfaceView] 开头的注释）：
     * 窗 rig 还没建好时接管门判空真，`surfaceViewBodyLabel` 已经被写上，
     * 而窗外一块窗面都没有 —— 此时若把远场层收掉，窗就彻底空了。
     *
     * @param label 天体标签（与 `SkyBody.label` 同源）
     */
    private fun t2PaneIsShowing(label: String): Boolean {
        if (surfaceViewBodyLabel != label) return false
        return skyRigs.any { rig ->
            val quad = rig.surface ?: return@any false
            quad.slot.hasTexture && isEntityVisible(quad.entity)
        }
    }

    private fun shouldDrawCenterBodyAsSphere(body: SkyBody): Boolean {
        val planned = plannedTierOf(body)
        if (planned != null) return planned.ordinal >= RenderTier.LOW.ordinal
        return body.halfAngleDegrees > SPHERE_STAR_MIN_HALF_ANGLE_DEG
    }

    /**
     * 记录"中心天体的远场层（impostor 纸板 / 真球）这一帧是否被 T2 窗面收起"。
     *
     * 只在**读数变化**时打一行（每帧都会调用，同一状态静默）。
     *
     * ## 为什么要有这一行
     *
     * 模拟器截图管道在贴地场景会冻结成同一帧（KB C93），"远场层到底让位了没有"
     * 在画面上取证不到。这行日志是唯一可对账的证据：
     * 出现「已收起」且随后 `[RENDER] T2 窗面 …` 持续在打 ⇒ 窗外只剩窗面着色器画的画面。
     *
     * @param label 中心天体标签；`null` = 这一帧没有中心天体
     * @param suppressed `true` = T2 窗面正在画这颗天体，远场层已收起
     */
    private fun logCenterFarField(label: String?, suppressed: Boolean) {
        if (label == null) {
            lastCenterFarFieldLog = null
            return
        }
        val readout = "$label|$suppressed"
        if (readout == lastCenterFarFieldLog) return
        lastCenterFarFieldLog = readout
        Log.i(
            TAG_PORTHOLE_SPACE,
            if (suppressed) {
                "PORTHOLE-SPACE: 中心天体远场层已收起（T2 窗面接管） 天体=$label"
            } else {
                "PORTHOLE-SPACE: 中心天体远场层已恢复 天体=$label"
            },
        )
    }

    /**
     * 地面天空的**天球朝向覆盖**（切片 H，`t3-terrain-implementation-plan.md` §6.7 / R-T3-4）。
     *
     * 贴地（T3 地形）时，星空层的朝向来源从"飞行姿态"换成"当地地平线基"
     * （`GroundSkyOrientation.rotation`），否则玩家在球面上走一段弧、`up` 转了一个角，
     * 星星相对地平线纹丝不动（R-T3-4 的根因）。`null` = 不覆盖，用飞行姿态。
     *
     * 它由组合根每帧写（[setGroundSkyOrientation]），因为地面朝向随走动变化、
     * 与飞行姿态无关；而 [applySkyOrientation] 里的飞行姿态在站着不动时会跳过写 ECS。
     * 两件事的写者不同，所以这里只存"覆盖值"、不掺进 [skyRotation]。
     */
    private var groundSkyRotation: FlightQuat? = null

    /**
     * 银河带**方位角**（弧度）：星系内位移带来的额外偏航，只作用在天球球面这一层。
     *
     * ## 为什么方位角用旋转、不用重烘（方案 §3.2）
     *
     * 程序化档（`SkyProfile.PROCEDURAL`）里星点与深空两层都关掉了，**天球是唯一一层**。
     * 在盘内换个方位角，看到的带只是整体转了一个相位 —— 旋转实体就能免费实现，
     * 而重烘一张 128×64 / 64 步要 9.3 s。所以方位角不进 [GalacticOdometry.bucketKey]，
     * 也不触发重烘，只有半径 / 高度才触发。
     *
     * ## 合成顺序
     *
     * 最终朝向 = `yaw(方位角) · R`（`R` = 飞行姿态）。yaw 是**世界系**旋转，绕
     * [galaxyBandYawAxisSky]（银极在天球里的方向），所以倾斜星系也能转对轴：
     * 若绕天球本地 +Y，tilt ≠ 0 时带会被转出盘面。
     * 星点 / 深空 / 行星球面代理**不吃**这个 yaw（它们用的是 `R`）。
     *
     * 符号：正的方位角（观察者朝 `l = 90°` 方向移动）对应**负**的 yaw —— 观测者前进时，
     * 盘内结构在视野里反向扫过。推导见 `SkyFollow.bandYawRadiansOf`。
     *
     * 来源：`GalacticOdometry.observer.azimuthDegrees`（相对进入点的累计角）。
     */
    private var galaxyBandYawRadians: Float = 0f

    /**
     * 银河带方位角的**旋转轴**（天球坐标；默认 +Y = 未倾斜盘面的银极）。
     *
     * 由组合根在进入星系时按 `GalacticFrame.poleSky` 写入：星系盘面在世界里是斜的，
     * 绕天球 +Y 转会在地图上把带拧出盘面。
     */
    private var galaxyBandYawAxisSky: Vec3 = Vec3.UP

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
     * 地面天空穹顶的**共享球网格**（切片 H，世界级一份）。
     *
     * 半径由组合根按 `天球半径 × SKY_DOME_RADIUS_SHARE` 烘进顶点（穹顶是球，
     * 半径只能进几何，不像 `SkyBackdropCover` 那样能靠实体缩放）。所以换天球半径
     * 就换模型、也就换这一份网格（`showSkyDome` 按模型引用判断要不要重建）。
     */
    private var atmosphereDomeMesh: MeshResource? = null

    /**
     * 地面天空**云穹顶**的共享球网格（阶段 1.3 模拟器版，世界级一份）。
     *
     * 与 [atmosphereDomeMesh] 同构、同一条重建规则：半径烘进顶点，换天球半径就换模型。
     * 顶点色是「不透明度 + 亮度」两个量（`CloudDomeShading`），与天空穹顶是**两个**球
     * （混合模式不同：天空加法、云透明；基色也不同：天空每帧写地平线蓝、云每帧写云白）。
     */
    private var cloudDomeMesh: MeshResource? = null

    /**
     * 地面天空**云团粒子层**的共享网格（穹顶 + 粒子混合方案，世界级一份）。
     *
     * 与 [cloudDomeMesh] 同一条重建规则（模型实例变了才重建），但它是几百片四边形、
     * 顶点带 UV（图集块号），材质额外绑一张 `CloudPuffAtlas` 的贴图。
     */
    private var cloudPuffMesh: MeshResource? = null

    /**
     * 地面天空**空气透视层**的共享球网格（世界级一份）。
     *
     * 与 [cloudDomeMesh] 同一条重建规则（模型实例变了才重建）。顶点色是
     * 「天空份额 RGB + 消光 alpha」（`airDomeMeshModel`），半径固定取
     * `AIR_DOME_RADIUS_SHARE = 0.25` 档，所以它比云穹顶与云团都靠内 ⇒ 画在所有云之后。
     */
    private var airDomeMesh: MeshResource? = null

    /** 云团粒子层的现场探针是否已经打过（只打一次，避免每帧刷日志）。 */
    private var puffProbeLogged: Boolean = false

    /**
     * 云团粒子层诊断日志的上一行时刻（纳秒）。
     *
     * 为什么需要它（2026-11-27，BUG-0167 §18）：T3 里"云穹顶在画、云团几乎零贡献"，
     * 但探针看不到共享世界里的实体，只能靠这条日志区分「没调 show」与「调了但没画」。
     * 每 2 s 一行：`show` 次数一直涨 + `visible=true` ⇒ 渲染侧问题；`hide` 一直涨 ⇒ 模型为 null。
     */
    private var puffDebugLastNanos: Long = 0L

    /** 云团粒子层的 `showCloudPuffs` 累计调用次数（诊断日志用）。 */
    private var puffShowCount: Int = 0

    /** 云团粒子层的 `hideCloudPuffs` 累计调用次数（诊断日志用）。 */
    private var puffHideCount: Int = 0

    /**
     * 地表天空层（大气穹顶 / 云穹顶 / 云团 / 太阳盘）当前的**半径缩放**（1 = 用网格自带半径）。
     *
     * ## 为什么是实体缩放而不是烘进顶点
     *
     * 这四层的半径都按 `天球半径 × share` 烘进顶点，而地表世界的天球半径沿用舱内那档 10 m
     * ⇒ 穹顶只有 9.8 m，比地形（≈1948 m）近两个数量级，加法层会通过深度测试压在地面上，
     * 形成一圈约 10 m 的硬边（BUG-0217）。地表侧要把这一类几何整体推到地形之外，
     * 而**顶点数不随半径变**，所以缩放实体与重建网格在画面上完全等价，代价却只有一次
     * `TransformComponent` 写入（重建一次约 0.5 s，见 KB 06 §7.4）。
     *
     * 唯一写者是 [setSkyLayerRadiusM]（组合根 `SurfaceWorldRig` 每帧按地形覆盖半径换算）。
     * 舱内 / 太空段不调它 ⇒ 恒为 1，行为与改动前逐字节相同。
     */
    private var skyLayerRadiusScale: Float = 1f

    /**
     * GPU 体积云穹顶（SURF-13 / C1，世界级一份）。
     *
     * 与 [cloudDomeMesh] 是**两条互斥的实现**：CPU 烘顶点色 / GPU 片元步进。
     * 只在 `cloud gpu on` 时建，`off` 时不动它（保留建件成本，切回来是即时的）。
     */
    private var cloudDomeGpu: ShaderDomeGpu? = null

    /**
     * GPU **天空 + 云合成**穹顶（SURF-13 / C2，世界级一份）。
     *
     * 与 [cloudDomeGpu] / 顶点色 [atmosphereDomeMesh] 三选一：加法混合下"云 = 天空 + 散射光"
     * 会把整片天顶压成饱和的白（2026-11-28 实测 `(237,239,245)`、逐行标准差 < 2）。
     * 启用时它**单独**负责整片天（含云），顶点色天空与两种云穹顶都必须隐藏。
     */
    private var skyDomeGpu: ShaderDomeGpu? = null

    /** GPU 云不可用的告警只打一行（每帧重试会刷屏，而结论不会变）。 */
    private var gpuFailureLogged = false

    /** GPU 天空穹顶不可用的告警同样只打一行（理由同上）。 */
    private var skyFailureLogged = false

    /**
     * 红移 / 蓝移遮罩的实体（**世界级一份**，挂在第一扇窗的 `skyAnchor` 下）。
     *
     * 遮罩是"绕眼睛的梭形水幕"，与具体哪扇窗无关：所有窗共用同一套顶点与材质。
     * 但它**不进** `rotatingEntities` —— 朝向由船头（透镜系）独占，进那条链路会被
     * 天球姿态每帧覆盖。
     */
    private var redshiftCurtain: Entity? = null

    /** 遮罩材质（自己建的，换档 / 释放时要显式关）。 */
    private var redshiftCurtainMaterial: UnlitMaterial? = null

    /** 遮罩网格（自己建的，同上）。 */
    private var redshiftCurtainMesh: MeshResource? = null

    /** 上一次装上的遮罩实体是否可见（避免每帧写 ECS 可见性）。 */
    private var redshiftCurtainVisible = false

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
     * 星体（光球圆面 / 日冕）两层网格与两张贴图，**全场景共用一份**。
     *
     * 网格都是**单位几何**，各窗只差实体缩放（见 `star/adapter/StarLayer`）。
     * 共用是必须的：每份 `createWithMeshModel` 约 0.5–1.0 s（KB 06 §7.4.1），
     * 每扇窗各建一份会让多舷窗启动慢好几秒。
     *
     * 2026-11-26 之前光球是 L6 二十面体（40 962 顶点、顶点色烘米粒），
     * 现在换成 **64 段圆盘 + 1024² 圆面贴图**（65 顶点）：顶点数降三个数量级，
     * 而米粒/纤维的分辨率从"每顶点 1.08°"变成"每纹素 0.1°"。
     * 依据见 `docs/changes/2026-11-26-star-corona-and-surface.md`。
     */
    private var starDiscMesh: MeshResource? = null
    private var starCoronaMesh: MeshResource? = null
    private var starCoronaTexture: TextureResource? = null

    /**
     * 圆面外结构（日珥 / 针状体）贴图。`null` = 当前天体没有这一层，
     * 或还没烘出来（占位与成品都记在这一个字段里）。
     */
    private var starLimbTexture: TextureResource? = null

    /**
     * 中子星两极射流的共享网格（核 / 鞘两份，单位 = 星体半径）。
     *
     * 与圆盘 / 日冕网格同一份生命周期：`ensureStarResources` 建、[releaseStarResources] 关。
     * 网格里不含种子（弯折相位固定），换一颗中子星只改磁轴与颜色 —— 重建一次要 0.5 s
     * （KB 06 §7.4），而射流形状的差异玩家看不出来。
     */
    private var starJetCoreMesh: MeshResource? = null
    private var starJetSheathMesh: MeshResource? = null

    /**
     * 光球圆面贴图（1024²，ARGB 无 alpha：圆外会被网格裁掉，不需要透明）。
     *
     * 缓存的键是 [starResourcesSurface]：换中心天体时整组作废（见 [releaseStarResources]）。
     * 只烘一次 —— 每帧重烘一张 1 M 纹素的贴图约 200 ms，远不够 72 Hz。
     */
    private var starSurfaceTexture: TextureResource? = null

    /**
     * 后台烘焙作业：圆面 + 日冕两张 512² 贴图（见 [StarSurfaceBakeJob]）。
     *
     * `null` = 没在烘。成品由 [pollStarBake] 取走并写进材质；换星 / 关场景时
     * [releaseStarResources] 会 `cancel()` + `close()`。
     */
    private var starBakeJob: StarSurfaceBakeJob? = null

    /**
     * [starSurfaceTexture] / [starCoronaTexture] 是按哪个种子烘的。
     *
     * 与 `starSeed` 不等 ⇒ 缓存的是上一颗星（占位或成品都算），必须重烘。
     * 单独一个字段而不是复用 [starResourcesSurface]：同一套表面配两个种子
     * （换一个同类别的恒星）也必须重烘。
     */
    private var starTextureSeed: Long? = null

    /**
     * 黑洞的**引力透镜贴图帧**（后台烘焙完成后上载的那一组）。
     *
     * 与 [starAccretionTexture]（旧吸积环，现在的降级路径）分开缓存：两者边缘比例不同，
     * 混用一个字段会让"降级后比例还是烘焙的 0.28"这种错位无声发生。
     *
     * 为什么是"一组"而不是一张：吸积盘有**流转**（`BlackHoleGlowPaths.ANIMATION_FRAME_COUNT`
     * 帧），每帧是同一套几何 + 不同 `timeRs` 的着色结果。动画由
     * [animateBlackHoleGlow] 用两层公告板交叉淡化实现，换帧时只改材质上的贴图。
     */
    private var starBlackHoleFrames: List<TextureResource> = emptyList()

    /** [starBlackHoleFrames] 是按哪个种子烘的：种子决定盘面条纹，换黑洞必须作废。 */
    private var starBlackHoleFrameSeed: Long? = null

    /**
     * 当前**前层**用的是第几帧（`0..帧数-1`）。
     *
     * 交叉淡化时前层权重由 1 降到 0，降到 0 的那一刻前层整体换帧、权重回到 1，
     * 而后层（一直是下一帧）成为新的前层 —— 于是画面连续，看不到"跳帧"。
     */
    private var starBlackHoleFrameIndex: Int = 0

    /** 吸积盘流转的累计秒数（只在有黑洞帧时推进；换天体时归零，避免"回来时花纹跳一段"）。 */
    private var starBlackHoleGlowSeconds: Float = 0f

    /** 正在后台烘焙的作业；`null` = 没在烘。 */
    private var blackHoleBakeJob: BlackHoleLensBakeJob? = null

    private var starAccretionTexture: TextureResource? = null

    /** 当前正在画的那颗恒星（`null` = 这一层没装）。 */
    private var starBody: SkyBody? = null

    /**
     * 当前背景星空生效的**引力透镜**（`null` = 不透镜）。
     *
     * 只有"黑洞当中心天体、且已到站"时才非空。它是星点网格的**烘焙输入**，
     * 一变就得重建三层星点（见 [applySkyLens]）。
     *
     * ## 为什么用固定角径而不是跟着阴影的瞬时角径
     *
     * 超巡中各扇窗的阴影角径被 `CelestialDepthCompression` 连续压缩（2°–14°），
     * 星点网格的建造成本约 0.3–0.5 s/层。若角径逐帧变化就逐帧重建，
     * 一次进近会卡十几次。所以取**到站角径**（[LENS_SHADOW_HALF_ANGLE_DEG] 由
     * 到站 14° 阴影定标）作常量：进近过程中阴影还很小，环看着略大一点，
     * 到站时环正好压在阴影外侧 —— 观感上就是"越来越像一个黑洞"。
     */
    private var skyLens: GravitationalLens? = null

    /** 星体表面扰动的种子；同一个种子始终给出同一个表面（便于 A/B 对比截图）。 */
    private var starSeed: Long = STAR_DEFAULT_SEED

    /**
     * 当前行星系中心天体的有效温度（K）；`NaN` = 还没有系统数据。
     *
     * 只用来决定光球的米粒对比度与黑子覆盖率（[StarAppearance.activityOfTemperatureK]）：
     * O/B 型没有对流米粒，M 型的米粒与星斑更强。由 [updateCruiseSkyBodies] 从
     * `PlanetarySystem.centerTemperatureK` 灌进来 —— 那一条是**唯一**的温度来源，
     * 这里不重新算温度（否则"颜色由温度定"与"质感由温度定"会各有一个成因）。
     */
    private var centerTemperatureK: Double = Double.NaN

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
     * 中心天体建失败后的**重试退避**（毫秒）：连续失败按 1 → 2 → 4 → 8 s 递增，成功即清零。
     *
     * 为什么需要它：`showCenterBodySphere` 的上游是"天体层在这一帧还没有真球"这个条件，
     * 条件不成立就每帧都会再调一次。一旦它连续失败（实测 6520 次），日志会被同一行刷满，
     * 而每帧真的去建六个实体本身就是白烧帧时间。
     * 退避期间窗外保留已挂上的 impostor 纸板（失败分支已经把它亮出来了），画面不会更空。
     */
    private var starLayerRetryDelayMs = 0L

    /** 下一次允许重试中心天体的时刻（[nowMilliseconds] 的同一时基）；`0` = 不限制。 */
    private var starLayerRetryAtMs = 0L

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
     * 中心天体两层需要的共享资源。
     *
     * @param discMesh 单位圆盘（64 段三角扇，UV 覆盖 [0,1]²，正对眼睛摆放）
     * @param coronaMesh 半边长 1 的光晕公告板（日冕 / 吸积盘共用同一块几何）
     * @param surfaceTexture 光球圆面贴图（1024²，随 [surface] 一起重建）
     * @param coronaTexture 光晕贴图：恒星 / 中子星是日冕，黑洞是引力透镜烘焙的吸积盘
     * @param coronaEdgeRatio 光晕贴图里圆面半径占板半边的比例（与 [coronaTexture] 配套）
     * @param limbTexture 圆面外结构（日珥 / 针状体）贴图；`null` = 这个天体没有这一层
     *   （致密残骸、无对流恒星、黑洞）
     * @param surface 表面参数（基色 / 光晕色都从这里读）
     */
    private class StarResources(
        val discMesh: MeshResource,
        val coronaMesh: MeshResource,
        val surfaceTexture: TextureResource,
        val coronaTexture: TextureResource,
        val coronaEdgeRatio: Double,
        val limbTexture: TextureResource?,
        val surface: CenterBodySurface,
        /** 射流核网格（单位 = 星体半径）；`null` = 这个天体没有射流。 */
        val jetCoreMesh: MeshResource? = null,
        /** 射流鞘网格（单位 = 星体半径）；`null` = 没有射流。 */
        val jetSheathMesh: MeshResource? = null,
    )

    /**
     * 一份光晕贴图与它配套的**边缘比例**。
     *
     * 两件事必须一起传递：贴图决定"圆面在贴图里的位置"，边缘比例决定"板子多大"，
     * 分开传过一次就会错位（环套在球外面 / 缩进球里）。
     *
     * @param texture 平台贴图
     * @param edgeRatio 圆面半径占板半边的比例
     */
    private class GlowTexture(
        val texture: TextureResource,
        val edgeRatio: Double,
    )

    /**
     * 一次行星球面代理刷新（[updatePlanetSphereProxies]）的结论。
     *
     * ## 为什么分两列返回，而不是一个 `Map<label, tier>`
     *
     * 两张表要回答两个不同的问题，键的规则也不同：
     *
     * 1. **谁还留给 impostor**：按显示名（`SkyBody.label`）过滤，因为 impostor 合批按它去重；
     * 2. **每个天体实际画到了哪一档**：按目标 id（`bodyId ?: label`）记账，因为分级流水线的
     *    目标 id 就是这一条（与组合根 `renderTargetIdOf` 同源）。
     *
     * 合成一张表就只能二选一，另一边必然要做一次"这个词到底是谁"的转换 —— BUG-0117 / 0180
     * 都是这么来的。
     *
     * @param labels 本帧已接管（圆面 / 代理 / T2 / T3）的天体**显示名**集合
     * @param tiersById 本帧实际画出来的层级（`天体 id → 层级`）
     * @param failuresById 本帧尝试建件但失败的天体（`天体 id → 原本要建的层级`）
     */
    private class PlanetProxyDrawResult(
        val labels: Set<String>,
        val tiersById: Map<String, RenderTier>,
        val failuresById: Map<String, RenderTier>,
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
            for (groupIndex in 0 until ORBIT_RING_GROUP_COUNT) {
                state.orbitGroups[groupIndex]?.let { setEntityVisible(it, orbitRingsVisible) }
            }
            attachEscapeRingIfReady(rig)
            state.escape?.let { setEntityVisible(it, escapeRingAxis != null) }
            // 世界视界线同样是"按事件刷新"的图层，新窗晚于它出现时必须补挂
            attachWorldHorizonRingIfReady(rig)
            state.horizon?.let { setEntityVisible(it, worldHorizonAxis != null) }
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
    private fun buildSharedUniverseWorld(apertureless: Boolean = false): SharedUniverseWorld {
        val world =
            Entity().apply {
                setName(if (apertureless) "SurfaceWorld@shared" else "UniverseWorld@shared")
                // 舷窗世界必须持 `PortalWorldComponent`：内容只从 Portal 里可见。
                // 地表世界**不能**持它 —— 没有窗，Portal 世界的内容不会出现在画面上
                // （docs/design/surface-world.md §3）。
                if (!apertureless) components.set(PortalWorldComponent())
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

        // 天球朝向由 `navigation/adapter/SkyFlightRig` 统一施加（飞行姿态 → 天球旋转）：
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
            apertureless = apertureless,
        )
    }

    /**
     * 建**地表世界**的宇宙根：与舷窗共用全部天空层，但世界根**不持 Portal**。
     *
     * ## 与 [createUniverseWorld] 的差别只有两条
     *
     * 1. 世界根是普通实体（没有 `PortalWorldComponent`），所以银河带 / 星点 / 穹顶 / 太阳盘
     *    直接进画面，不需要窗；
     * 2. 登记一个 `windowId` 为负的 [SkyRig]（"虚拟窗"）：它只承担"HUD / 图层挂在哪个天球根下"，
     *    不参与 T2 曲壳带、不挂星尘、不参与休眠判定。
     *
     * ## 为什么复用而不是另写一套天空
     *
     * 星等、银河带贴图、地面穹顶色、云量口径都在 `PortholeSpace` 里是**唯一实现**。
     * 地表若另起一套，"出舱后满天的星不一样"这类漂移无法定位（`docs/design/surface-world.md` §3）。
     *
     * @param eyeWorldM 当前眼睛位置（米，Stage 坐标）。天球球心会先 snap 到这里，
     *   否则第一帧玩家会站在天球外/贴边
     * @return `true` = 世界已就绪（重复调用幂等）
     */
    fun createSurfaceWorld(eyeWorldM: Vec3): Boolean =
        runCatching {
            val worldStartNanos = System.nanoTime()
            var worldCreated = false
            val state =
                sharedWorld
                    ?: buildSharedUniverseWorld(apertureless = true).also {
                        sharedWorld = it
                        worldCreated = true
                        universeWorlds += it.world
                    }
            if (!state.apertureless) {
                // 舷窗世界已经存在（玩家从舱内走过来却没关 Stage）：拒绝在地表复用它。
                // 症状会是"地表看不到天空"，所以这里必须说清而不是静默通过。
                Log.w(
                    TAG_PORTHOLE_SPACE,
                    "PORTHOLE-SPACE: 地表世界请求被拒 —— 当前共享世界是舷窗世界（$worldCreated）",
                )
                return false
            }
            state.openWindowCount++
            val initialAnchorM = SkyEyeAnchor.snap(eyeWorldM)
            state.anchorWorldM = initialAnchorM
            setEntityPosition(state.skyAnchor, (initialAnchorM - state.originM).toVector3())
            // 虚拟窗：windowId 用负数，与真实窗的 id 空间不重叠（不会误删 / 误唤醒）。
            val rig =
                SkyRig(
                    windowId = SURFACE_WINDOW_ID,
                    worldState = state,
                    windowCenterM = initialAnchorM,
                    viewport = null,
                )
            skyRigs += rig
            if (state.cover == null) state.cover = attachSkyCover(state.skyAnchor)
            attachSkyLayers(rig)
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 地表宇宙世界就绪 天球半径=${skyRadiusM.round2()}m " +
                    "球心=$initialAnchorM 星点=${state.starPoints != null} " +
                    "深空=${state.deepSky != null} 新建=$worldCreated 耗时=" +
                    "${(System.nanoTime() - worldStartNanos) / NANOS_PER_MILLISECOND}ms",
            )
            true
        }
            .onFailure {
                Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 地表宇宙世界创建失败 -> ${it.message}")
            }
            .getOrDefault(false)

    /**
     * 写**地表加载遮罩**（"循环光影"）的颜色与不透明度。
     *
     * 复用世界的背景闪光壳（[SkyBackdropCover]）：它挂在**天球根**下，天球根每帧跟眼，
     * 所以这层壳永远以眼睛为球心、半径 0.92 R，任何朝向都被覆盖，不需要跟头姿。
     *
     * @param red / green / blue 加法光颜色（0–1）
     * @param opacity 0–1；0 时实体直接摘出渲染队列
     * @return `false` = 还没有地表世界（调用方照常往下跑，只是没有遮罩）
     */
    fun setSurfaceCover(red: Float, green: Float, blue: Float, opacity: Float): Boolean {
        val cover = sharedWorld?.cover ?: return false
        cover.setColor(red, green, blue)
        cover.setOpacity(opacity)
        return true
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
        // 程序化星点：与上面三层同一条"网格先建、实体后挂"的路径。
        // 网格按**星系内容**烘（星点表来自该星系的权重表），所以只在 [proceduralStarSpecks]
        // 非空时才有东西可挂；关掉剖面时 `setProceduralStarGalaxy(null)` 已经摘干净。
        if (proceduralStarSpecks != null && rig.proceduralStarPoints == null) {
            if (sharedProceduralStarMesh != null) {
                addProceduralStarPoints(rig.skyAnchor)?.let { entity ->
                    rig.proceduralStarPoints = entity
                    rig.rotatingEntities += entity
                    skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
                    added++
                }
            } else {
                requestedSharedLayers += SharedSkyLayer.PROCEDURAL_STARS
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
        // 程序化星点要先等权重表烘好才能登记建网格请求；这一步很便宜（查一次缓存）
        pumpProceduralStars()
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
     * 程序化星点层的**分帧准备**：等权重表烘好 → 生成星点 → 登记"建网格"请求。
     *
     * ## 为什么分成两步（等表 / 建网格）
     *
     * 1. **权重表**要积分 3.1 s（`SkyStarPlacement`，模拟器实测），只能由天图烘焙线程烘。
     *    本方法在主线程（每帧 [pumpSkyLayers] 里）跑，所以只允许**问缓存**，
     *    绝不在未命中时开烘 —— 那会让首帧卡 3 s。
     * 2. **网格**一次 `createWithMeshModel`（1.7 万颗星 ≈ 6.7 万顶点）。
     *    它和星点 / 晕圈 / 深空一样走 [requestedSharedLayers] 的"每帧一层"队列，
     *    避免与建窗同帧做两份重活（BUG-0049 的错峰纪律）。
     *
     * 星点表本身生成很快（1.7 万次逆 CDF 采样 + 黑体色，毫秒级），放在这里做。
     * 生成之后立刻登记，不等下一帧判定：`specks != null` 就是"这一层该有"的开关。
     */
    private fun pumpProceduralStars() {
        val galaxyId = proceduralStarGalaxyId ?: return
        if (proceduralStarSpecks != null) {
            // 表有了但网格还没建（建失败 / 刚换星系）：重新登记，由补建节流去重试
            if (sharedProceduralStarMesh == null) {
                requestedSharedLayers += SharedSkyLayer.PROCEDURAL_STARS
            }
            return
        }
        val field = SkyStarPlacement.cachedFieldOf(galaxyId) ?: return
        val startNanos = System.nanoTime()
        val specks = SkyStarSpeckle.specks(seed = SkyNebula.seedOf(galaxyId), field = field)
        proceduralStarSpecks = specks
        requestedSharedLayers += SharedSkyLayer.PROCEDURAL_STARS
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 程序化星点已撒好 星系=$galaxyId 颗数=${specks.size}" +
                " 耗时=${(System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND}ms" +
                "（等网格；网格建好后与贴图里的同名星叠成「锐利核心 + 淡晕」）",
        )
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
                        SharedSkyLayer.PROCEDURAL_STARS ->
                            proceduralStarSpecks?.let {
                                buildProceduralStarMesh(it, SkyLayerRadii.starPointRadiusM(skyRadiusM))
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
            SharedSkyLayer.PROCEDURAL_STARS -> sharedProceduralStarMesh
        }

    /**
     * 建出程序化星点层的共用网格（**只建一次**，失败不缓存）。
     *
     * 与 [sharedStarPointMesh] 同一套"失败不缓存 null"的理由：资源池偶发失败后
     * 下一次节流点要能重试（KB C30）。没有可见星点（全暗于阈值）时返回 `null`，
     * 调用方会把它当成"这一次建不成"，下一轮再试 —— 但那种情况不会自愈，
     * 所以真正的判据是 `specks` 非空（[pumpProceduralStars] 保证）。
     *
     * @param specks 该星系的星点表
     * @param radiusM 星点球半径（米）
     */
    private fun buildProceduralStarMesh(
        specks: List<SkyStarSpeckle.Speck>,
        radiusM: Float,
    ): MeshResource? {
        sharedProceduralStarMesh?.let { return it }
        return createProceduralStarPointMesh(specks, radiusM)
            .also { sharedProceduralStarMesh = it }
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
        // 新窗继承当前的闪光壳不透明度，否则切换中新开窗会漏出一帧天空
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
    override fun maintainSkyLayers() {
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
     * 天球层**实际使用**的旋转（天球坐标 → Stage）。
     *
     * 贴地带（T3）的星空层被 [setGroundSkyOrientation] 覆盖成"当地地平线基"，
     * 此时所有「天球方向 → Stage」的换算都必须用**这个**覆盖，而不是飞行姿态
     * [skyRotation]。两者混用的后果是整扇窗的地表 / 天体偏掉一个船体姿态：
     *
     * - 2026-11-22 实测（`land 100 2 23 10`，贴地约 435 m，地形带已接管）：
     *   `debug 16` 读出「眼→球心」= (−0.39, 0.05, 0.92)，而正确值应是正下方
     *   (0, −1, 0)。方向偏到窗外水平之后，着色器里 `tHit = b − sqrt(disc)` 恒为负，
     *   整窗落进"没打到球"分支 —— 表面看起来像"GPU 窗面完全没有接上"（BUG-0154 §10.7）。
     * - 同一类 fork 已经修过一次：`BUG-0145` §3.2 的视界线 / 逃逸圈，
     *   "贴地时它既不对齐星空，也不对齐地形"。
     *
     * 取值口径与 [applyRotationToStarLayer] 一致：有地面覆盖就用覆盖，否则用飞行姿态。
     * 银河带方位角（[galaxyBandYawRadians]）是装饰性偏航，**不参与**方向换算 ——
     * [setGroundSkyOrientation] 覆盖时同样不加它。
     */
    private val effectiveSkyRotation: FlightQuat?
        get() = groundSkyRotation ?: skyRotation

    /**
     * 设置整个天球的朝向（**飞行姿态的唯一入口**）。
     *
     * @param rotation 天球旋转 `R`（天球坐标 → Stage 坐标）。飞行层的取值是
     *   `skyRotation(state, shake)` = `state.skyRotation · S`，见 `navigation/adapter/SkyFlightRig.kt`
     */
    override fun applySkyOrientation(rotation: FlightQuat) {
        skyRotation = rotation
        // 有地面天空覆盖时，飞行姿态只记不写：星空朝向归 [setGroundSkyOrientation] 管，
        // 本方法退成"记住飞行姿态"，等退出地表时再把星空摆回飞行朝向。
        applyRotationToStarLayer(groundSkyRotation ?: rotation, withGalaxyBandYaw = true)
    }

    /**
     * 设置 / 解除**地面天空的天球朝向覆盖**（切片 H）。
     *
     * 组合根在 T3 贴地带每帧调（传 `GroundSkyOrientation.rotation` 的结果），
     * 离开带时传 `null` 解除。解除会立刻把星空摆回最近一次飞行姿态（[skyRotation]），
     * 不依赖下一帧 [applySkyOrientation] 是否被 `SkyFlightRig` 的缓存跳过。
     *
     * ## 为什么覆盖时**不加**银河带方位角
     *
     * 银河带方位角是"星系内巡航位移"的偏航（[setGalaxyBandYaw]），贴地时没有这个量；
     * 地表星空只有"当地地平线基"这一层旋转，加方位角会把银河带转离本地北。
     *
     * @param rotation 地面天球旋转（天球坐标 → Stage）；`null` = 解除覆盖
     */
    fun setGroundSkyOrientation(rotation: FlightQuat?) {
        val previous = groundSkyRotation
        if (rotation == null && previous == null) return
        if (rotation != null && previous != null && closeEnoughQuat(rotation, previous)) return
        groundSkyRotation = rotation
        val effective = rotation ?: skyRotation ?: return
        applyRotationToStarLayer(effective, withGalaxyBandYaw = false)
    }

    /**
     * 两个四元数是否"几乎相同"（曼哈顿距离，`q` 与 `−q` 表示同一姿态）。
     *
     * 地面朝向每帧重算，稳定站着时各分量应逐位相同，但 [GroundSkyOrientation.rotation]
     * 末端有 `.normalized()`，浮点连乘的末位噪声会让 `data class` 的 `==` 偶发为假；
     * 用阈值比较避免"站着不动也每帧写 ECS"。阈值 1e-4 与 `SkyFlightRig` 同一档。
     */
    private fun closeEnoughQuat(a: FlightQuat, b: FlightQuat): Boolean {
        val direct = abs(a.x - b.x) + abs(a.y - b.y) + abs(a.z - b.z) + abs(a.w - b.w)
        if (direct < 1e-4f) return true
        val flipped = abs(a.x + b.x) + abs(a.y + b.y) + abs(a.z + b.z) + abs(a.w + b.w)
        return flipped < 1e-4f
    }

    /**
     * 把星空各层（银河带球 / 星点 / 晕圈 / 深空 / 天体 impostor / 星体）摆到给定朝向。
     *
     * [applySkyOrientation] 与 [setGroundSkyOrientation] 的**共用尾部**：两者只在
     * "用哪个四元数、加不加银河带方位角"上不同，旋转实体的方式完全一样，
     * 抽出来避免两处漂移。
     *
     * @param rotation 天球旋转（天球坐标 → Stage）
     * @param withGalaxyBandYaw true = 天球球面再绕银极转一个方位角（飞行巡航用）
     */
    private fun applyRotationToStarLayer(rotation: FlightQuat, withGalaxyBandYaw: Boolean) {
        val sdkRotation = rotation.toSdkQuat()
        // 银河带方位角只加给天球球面：星点 / 深空 / 行星球面代理仍用纯飞行姿态。
        // 世界系左乘：先按飞行姿态摆好，再绕**银极**转一个方位角（倾斜盘也转对轴）
        val bandRotation =
            if (!withGalaxyBandYaw || galaxyBandYawRadians == 0f) {
                sdkRotation
            } else {
                (FlightQuat.fromAxisAngle(galaxyBandYawAxisSky, galaxyBandYawRadians) * rotation).toSdkQuat()
            }
        val eye = eyeWorldM.toVector3()
        // 世界级：共享世界下天球 / 各层只有一份，按窗遍历会重复旋转 6 次同一批实体
        worldRigs.forEach { rig ->
            val sphere = rig.sphere
            rig.rotatingEntities.forEach { entity ->
                applyRotation(entity, if (entity === sphere) bandRotation else sdkRotation)
            }
            // 星体三层的四元数是"天球姿态 × 自转"，位置还要按天球方向重算，
            // 必须走自己的合成，不能直接套 rotation
            rig.star?.applySkyOrientation(sdkRotation, eye)
        }
        maintainSkyLayers()
    }

    /**
     * 设置**银河带方位角**（弧度）：星系内位移带来的额外偏航（方案 §3.2）。
     *
     * 每帧调一次也不会写 ECS —— 与上次相差小于 [BAND_YAW_EPSILON_RADIANS] 直接返回。
     * 真正的合成在 [applySkyOrientation] 里做，所以这里只是"记一个数 + 立刻重应用一次"。
     *
     * @param yawRadians 相对进入点的累计偏航（弧度，可超过 ±2π）
     * @param poleAxisSky yaw 的旋转轴（天球坐标，银极方向）；传零向量会退回 `+Y`
     * @return 本次是否真的改了天球朝向
     */
    fun setGalaxyBandYaw(yawRadians: Float, poleAxisSky: Vec3 = Vec3.UP): Boolean {
        if (!yawRadians.isFinite()) return false
        val axis = if (poleAxisSky.lengthSquared() < BAND_YAW_AXIS_EPSILON_SQUARED) Vec3.UP else poleAxisSky.normalized()
        val axisChanged = axis != galaxyBandYawAxisSky
        val angleChanged = kotlin.math.abs(yawRadians - galaxyBandYawRadians) >= BAND_YAW_EPSILON_RADIANS
        if (!axisChanged && !angleChanged) return false
        galaxyBandYawRadians = yawRadians
        galaxyBandYawAxisSky = axis
        // 没喂过飞行姿态时先只记下来：第一帧 `applySkyOrientation` 会一并应用
        skyRotation?.let { applySkyOrientation(it) }
        return true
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
     * ⚠️ **只对太空段成立**。表面世界（T3/T4）的参照系是**当地地平线**，
     * 走一段弧 `up` 就转，星空必须跟着转（R-T3-4）；那里朝向由 `GroundSkyOrientation` 给，
     * 不能沿用本方法的结论，否则表现为"怎么走星空都不变"。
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
        // 地表世界没有窗：不存在"全部窗都休眠"，天球必须每帧跟眼（否则走动时星空漂移）
        if (state.apertureless) return false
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
     * **共享宇宙世界**的根实体（`null` = 还没有任何舷窗 / 世界已随最后一扇窗销毁）。
     *
     * ## 为什么要把这个根交出去
     *
     * 玩家透过舷窗看到的**只有**这棵树（窗面是 Portal，房间侧实体窗外一律不可见）。
     * 逼近到贴脸的 3D 星系模型、以及验远平面的测试图，都必须挂在这棵树下面才能被看见 ——
     * 它们由组合根建（`universe/adapter` 里的 rig 自己不认识窗），所以需要一条
     * "拿当前世界根"的只读通道（`GalaxyModelRig` 的 `universeWorld` 参数就是它的消费者）。
     *
     * 只读：本类仍然是世界生命周期的唯一所有者。调用方**不能**持有返回值跨帧使用，
     * 每次现取（世界可能被重建，见 `universeWorlds.clear()`）。
     */
    fun sharedUniverseWorldRoot(): Entity? = universeWorlds.firstOrNull()

    /**
     * 离眼睛**最近**的那扇窗的窗心（米，Stage 坐标）；没有窗时为 `null`。
     *
     * ## 为什么窗外内容要按窗心摆，而不是按眼睛摆
     *
     * 舷窗是 Portal：窗内只渲染**窗平面之外**的世界（[windowPlaneDistanceM] 的注释：
     * 比窗平面更近的球面会"插进房间"，被裁剪掉）。而眼睛站在房间侧、离窗平面还有几米，
     * 所以"把窗外内容摆在眼睛周围"等于把整片内容摆进了房间 —— 玩家什么都看不到。
     *
     * 也就是说：**窗外世界是以窗心为视点建的**（天球 / 星尘 / 曲壳带四边形全都如此），
     * T3 的 `terrainRoot` 也必须按同一条规则摆（`t3-terrain-implementation-plan.md` §6.3
     * 原文就是"窗心 + 锚点方向 × 锚点离眼距离"）。
     *
     * 多窗时取最近的那一扇：与 [windowPlaneDistanceM] 同一条取舍，保证"净空按最近的窗算"。
     *
     * @return 窗心（米，Stage 坐标）；没有窗时 `null`（调用方退回眼睛位置）
     */
    fun nearestWindowCenterM(): Vec3? {
        var nearest = Double.MAX_VALUE
        var center: Vec3? = null
        skyRigs.forEach { rig ->
            val dx = (rig.windowCenterM.x - eyeWorldM.x).toDouble()
            val dy = (rig.windowCenterM.y - eyeWorldM.y).toDouble()
            val dz = (rig.windowCenterM.z - eyeWorldM.z).toDouble()
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            if (distance.isFinite() && distance < nearest) {
                nearest = distance
                center = rig.windowCenterM
            }
        }
        return center
    }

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
     * T2 曲壳带的**逐窗实际状态**（`surface gpu status` 的读数，诊断"窗外为什么什么都没有"用）。
     *
     * ## 为什么要逐窗报四件事
     *
     * "画面不对"有四种完全不同的根因，只有读 ECS 才能分开：
     * 1. `图=无` —— 贴图还没建好（`TextureResource.create` 800–919 ms）或一直在失败；
     * 2. `四边形=隐藏` —— [showSurfaceView] 按 `hasTexture` 收起了四边形（BUG-0070 的防闪规则）；
     * 3. `GPU=未建 / 建了但收起` —— 着色器窗面没建出来或参数写不进去；
     * 4. `接管=未` —— `surfaceViewBodyLabel` 还没交接，球面代理仍占着窗外。
     *
     * 只看"T2 激活"这一位会把这四种混成一件事（本项排查就踩到过）。
     *
     * @return 一行读数；本对象还没建任何窗时返回 `null`
     */
    fun surfaceBandStatusText(): String? {
        if (skyRigs.isEmpty()) return null
        val windows =
            skyRigs.joinToString(" ") { rig ->
                val quad = rig.surface
                val quadVisible = quad?.entity?.components?.get(ModelComponent::class.java)?.isVisible == true
                val gpu = rig.shaderSurface
                "窗${rig.windowId}[图=${if (quad?.slot?.hasTexture == true) "有" else "无"}" +
                    "在途=${if (quad?.uploadInFlight == true) "是" else "否"}" +
                    "四边形=${if (quadVisible) "可见" else "隐藏"}" +
                    "GPU=${if (gpu == null) "未建" else if (gpu.isBuilt) "已建" else "建失败"}" +
                    "足迹=${lastFootprintByWindow[rig.windowId]?.let { "%.3f".format(it) } ?: "未算"}m" +
                    // GPU 判据的三条（足迹 / 球内 / 地貌闸门）拒绝原因：没有它就只能靠猜
                    (gpuGateReasonByWindow[rig.windowId]?.let { " CPU原因=$it" } ?: "") +
                    (gpu?.debugStateText()?.let { " $it" } ?: "") + "]"
            }
        return "T2=${if (surfaceViewActive) "激活" else "未激活"} 画=$surfaceRasterCount " +
            "接管=${surfaceViewBodyLabel ?: "未"} $windows"
    }

    /**
     * 当前**实际生效**的天球姿态 `R`（天球坐标 → Stage 坐标）；还没建天球时 `null`。
     *
     * 只给"对准 / 摆位"类调试指令用。它们不能读 `FlightState.skyRotation`：
     * 舷窗这边还会叠加地面天空覆盖（[setGroundSkyOrientation]）与抖动，
     * 两者差一次旋转就足以让解出来的姿态偏 30°（实测：解算残差 0.00°，
     * 圆面却只在窗角露出一条边）。
     *
     * 实现取 [effectiveSkyRotation]：贴地带星空层实际用的是地面覆盖，
     * 这里若还返回飞行姿态，`face window body` 就会"对准了一个不存在的天球"
     * （2026-11-22 实测：贴地 435 m 时 `face window` 之后窗法线仍与球心方向差 90°）。
     */
    fun appliedSkyRotation(): FlightQuat? = effectiveSkyRotation

    /**
     * 某颗天体**这一帧**在 Stage 里的中心方向（单位向量，已乘实际生效的天球姿态）。
     *
     * 与 [appliedSkyRotation] 同一用途：调试指令要读"窗外到底在哪个方向"，
     * 不能拿天球系方向自己乘一个飞行姿态。
     *
     * @param label 天体的显示名**或**生产者的名字（两种都收：显示名不一定是身份键，见 BUG-0182）；
     *   当前天体层里没有它时返回 `null`
     */
    fun stageDirectionOfBody(label: String): DoubleVec3? {
        // 两种口径都收（BUG-0182）：调试指令传的是显示名，圆面读数是生产者的名字，
        // 只认一种会让另一条路径静默返回 null（`FACE-CHECK` 于是什么都不打）。
        val body = skyBodies.firstOrNull { it.matchesLabelOrBodyName(label) } ?: return null
        return SkyFrameGeometry.stageDirection(body.direction, effectiveSkyRotation ?: FlightQuat.IDENTITY)
            .toDoubleVec3()
            .normalized()
    }

    /**
     * 天球圆面（ADR-0026 Phase B）的 ECS 读数：每颗被接管的**天体一个括号**。
     *
     * 只回答一件 `surface gpu status` 现在回答不了的事：件建好了、参数写了，
     * 实体**究竟在哪、多大、挂在哪个根**。三种情况在画面上都是"窗里一片黑"：
     * 挂错根（房间树 vs 共享宇宙世界）、摆在视野外、缩放退化。
     *
     * ## 为什么每块圆面后面还要跟一个 `现夹角=`
     *
     * 括号里的 `位置 / 应在 / 前轴` 是**上一次写进实体**的值。圆面被跳过
     * （注视锥外 / T2 窗面接管 / T3 地形接管）时这条路径不再执行，三个字段就定格在
     * 那一刻 —— 2026-11-23 实测它们可以整整几分钟不变，而同一行里 `光晕=在画`
     * 也是旧标记。读的人会把旧值当成现状（本轮就因为把 30.9° 的旧值当成"对齐失败"
     * 而怀疑 `face window` 有缺陷）。
     *
     * `现夹角` 改读**天球表 + 生效天球旋转**（现算，与实体里存的摆位量无关），
     * 于是两种情形第一次可以分开：`现夹角≈0 而 应在 偏 30°` = 实体没被搬过去；
     * `现夹角≈30° 而 face window 报残差 0` = 对齐解算本身错了。
     *
     * @return 一行读数；一块圆面都没有时返回 `null`
     */
    fun skyDiscStatesText(): String? {
        val discs = worldRigs.flatMap { rig -> rig.planetDiscs.map { (label, disc) -> label to disc } }
        if (discs.isEmpty()) return null
        return discs.joinToString("; ") { (label, disc) ->
            val live = liveWindowAngleText(label)
            "圆面$label[" + (disc.debugStateText() ?: "未建件") + live + "]"
        }
    }

    /**
     * 天体**此刻**离最近窗法线的夹角（度），从 [skyBodies] + 生效天球旋转现算。
     *
     * 与 [minWindowNormalAngleDeg] 同一个量，但按 label 取：圆面读数里要并排打印它，
     * 才能区分"实体真的画在那里"与"读数停在旧帧"（见 [skyDiscStatesText] 的注释）。
     *
     * ## 为什么连天球方向与旋转本身也打出来
     *
     * 2026-11-23 实测 `face window body 2` 报"残差 0.02°"而同帧现算夹角是 **31.1°**。
     * 只报夹角的话，无法分辨是"天体方向取错了一份"还是"旋转不是同一份"——
     * 这两条修法完全不同（一个是列表同源，一个是写入路径）。
     * 因此这里把 `R`（天球 → Stage 四元数）与天体的**天球系**方向一起打印：
     * `R.rotate(天向)` 应当逐位等于圆面实体里的 `前轴` 的反向，手算就能对上。
     *
     * @param label 生产者给的天体名（`Planet.name` / `Moon.name`，**不是**显示名）
     * @return 读数片段（以空格开头，便于直接拼进括号）；天体不在表里时说明原因
     */
    private fun liveWindowAngleText(label: String): String {
        // 两种口径都收（BUG-0182）：`label` 是生产者的名字，`skyBodies.label` 是显示名，
        // 生成行星系里两者不相等 —— 只比 `label` 会让每个虚拟天体的读数都变成"天体不在表里"。
        val sky =
            skyBodies.firstOrNull { it.matchesLabelOrBodyName(label) }
                ?: return " 现夹角=天体不在表里"
        val angle = minWindowNormalAngleDeg(sky)
        val angleText =
            if (angle == Double.MAX_VALUE) "无窗" else "%.1f".format(Locale.US, angle) + "°"
        val rotation = effectiveSkyRotation ?: FlightQuat.IDENTITY
        return " 现夹角=$angleText" +
            " 天向=(${"%.3f".format(Locale.US, sky.direction.x)}, " +
            "${"%.3f".format(Locale.US, sky.direction.y)}, " +
            "${"%.3f".format(Locale.US, sky.direction.z)})" +
            " R=(${"%.3f".format(Locale.US, rotation.w)}, " +
            "${"%.3f".format(Locale.US, rotation.x)}, " +
            "${"%.3f".format(Locale.US, rotation.y)}, " +
            "${"%.3f".format(Locale.US, rotation.z)})"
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
        pushSkyCover()
    }

    /**
     * 换上（或刷新）跃迁疾驰档的**红移 / 蓝移遮罩**（需求 2 / 4）。
     *
     * ## 它是什么
     *
     * 两片贴在梭形扭曲场外壁上的加法"水幕"：正前方 30°（全角）蓝移、正后方 30° 红移。
     * 几何由 [WarpRedshiftCurtain] 在纯函数里算好（顶点落在梭壁上、亮度写进顶点色），
     * 本方法只负责"建一次实体 + 每次换一份网格"。
     *
     * ## 为什么实体挂 `skyAnchor`、但不进 `rotatingEntities`
     *
     * - 挂 `skyAnchor`：那个实体每帧被 [followEye] 平移到眼睛上，于是遮罩天然绕眼；
     * - 不进 `rotatingEntities`：那一组的四元数由**天球姿态**每帧写，而遮罩的朝向
     *   只跟**船头**（透镜系）有关，两头写同一个四元数就是"谁后写谁赢"。
     *
     * ## 代价
     *
     * `replaceWithMeshModel` 按顶点线性（约 300 顶点），调用方按
     * [WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS] 节流到 10 Hz，远低于每帧。
     *
     * @param geometry 纯几何（眼睛为原点、`+z` 朝船头的局部坐标）
     * @param forwardStage 船头方向（Stage 单位向量）；退化时不改朝向
     */
    fun showRedshiftCurtain(geometry: WarpRedshiftCurtain.Geometry, forwardStage: Vec3) {
        if (geometry.isEmpty) {
            hideRedshiftCurtain()
            return
        }
        val rig = worldRigs.firstOrNull() ?: return
        val model = RedshiftCurtainMesh.createModel(geometry)
        val existingMesh = redshiftCurtainMesh
        val entity =
            if (redshiftCurtain != null && existingMesh != null) {
                runCatching { existingMesh.replaceWithMeshModel(model, RedshiftCurtainMesh.boundingBox()) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 红移遮罩换网格失败 -> ${it.message}") }
                redshiftCurtain
            } else {
                createRedshiftCurtain(rig, model)
            }
            ?: return
        applyRedshiftCurtainOrientation(entity, forwardStage)
        if (!redshiftCurtainVisible) {
            setEntityVisible(entity, true)
            redshiftCurtainVisible = true
        }
    }

    /**
     * 只更新红移遮罩的**朝向**（不重建网格）。
     *
     * 朝向来自船头 / 透镜轴，玩家一转弯就变；几何（波浪）按 10–20 Hz 才变。
     * 拆成两个入口是为了"每帧写四元数（便宜）+ 每几帧换网格（较贵）"。
     *
     * @param forwardStage 船头方向（Stage，单位向量）；退化时保持上一帧朝向
     */
    fun orientRedshiftCurtain(forwardStage: Vec3) {
        val entity = redshiftCurtain ?: return
        applyRedshiftCurtainOrientation(entity, forwardStage)
    }

    /**
     * 隐藏红移遮罩（退出疾驰档 / 降到 0 之后调）。
     *
     * 只隐藏，不摘实体、不关网格：疾驰档会反复进出，重建一次要付
     * `createWithMeshModel`（约 ms 级，但没必要）。
     */
    fun hideRedshiftCurtain() {
        val entity = redshiftCurtain ?: return
        if (!redshiftCurtainVisible) return
        setEntityVisible(entity, false)
        redshiftCurtainVisible = false
    }

    /** 首次进入疾驰档时建实体 + 材质 + 网格；失败返回 `null`（降级为"没有遮罩"）。 */
    private fun createRedshiftCurtain(rig: SkyRig, model: MeshModel): Entity? {
        detachRedshiftCurtain()
        val mesh =
            runCatching { RedshiftCurtainMesh.createMesh(model) }
                .onFailure { logLayerBuildFailure("红移遮罩网格", it) }
                .getOrNull()
                ?: return null
        val material =
            runCatching {
                    UnlitMaterial.create(SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()).apply {
                        setBaseColor(Color4.WHITE)
                        // 两片水幕都是单面薄壳，从哪边看都得有：不剔除
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                        setDepthTest(true)
                        // 自发光：走色调映射会把"水幕"压成灰
                        setApplyToneMapping(false)
                        setOpacity(1f)
                    }
                }
                .onFailure { logLayerBuildFailure("红移遮罩材质", it) }
                .getOrNull()
        if (material == null) {
            closeQuietly(mesh, "红移遮罩网格")
            return null
        }
        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = material).apply {
                        setName(REDSHIFT_CURTAIN_ENTITY_NAME)
                    }
                }
                .onFailure { logLayerBuildFailure("红移遮罩实体", it) }
                .getOrNull()
        if (entity == null) {
            closeQuietly(mesh, "红移遮罩网格")
            runCatching { material.close() }
            return null
        }
        rig.skyAnchor.addChild(entity)
        redshiftCurtain = entity
        redshiftCurtainMaterial = material
        redshiftCurtainMesh = mesh
        redshiftCurtainVisible = false
        Log.i(
            TAG_PORTHOLE_SPACE,
            "WARP-SHEAR: 红移遮罩装好 顶点=${model.positions.size} " +
                "边缘=%.0f°…%.0f°".format(
                    WarpRedshiftCurtain.RIM_ANGLE_MIN_DEG,
                    WarpRedshiftCurtain.RIM_ANGLE_MAX_DEG,
                ),
        )
        return entity
    }

    /** 把船头方向写成实体的四元数（透镜系：`+z` = 船头、`+x` = 右手、`+y` = 上）。 */
    private fun applyRedshiftCurtainOrientation(entity: Entity, forwardStage: Vec3) {
        val frame = WarpLens.frameOf(forwardStage) ?: return
        val basis = FlightQuat.quatFromBasis(frame.right, frame.up, frame.forward)
        runCatching {
                entity.components[TransformComponent::class.java]?.setQuaternion(basis.toSdkQuat())
            }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 红移遮罩朝向写入失败 -> ${it.message}") }
    }

    /** 摘掉红移遮罩并关掉网格 / 材质（换世界 / 释放时调）。 */
    private fun detachRedshiftCurtain() {
        val entity = redshiftCurtain
        if (entity != null) {
            worldRigs.forEach { rig -> runCatching { rig.skyAnchor.removeChild(entity) } }
        }
        redshiftCurtainMesh?.let { closeQuietly(it, "红移遮罩网格") }
        redshiftCurtainMaterial?.let { material ->
            runCatching { material.close() }
                .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 释放红移遮罩材质失败 -> ${it.message}") }
        }
        redshiftCurtain = null
        redshiftCurtainMaterial = null
        redshiftCurtainMesh = null
        redshiftCurtainVisible = false
    }

    /**
     * 把"背景切换白闪"写进闪光壳。
     *
     * 疾驰档的红移色层**不再走这一层**（它已经是独立的梭形水幕网格，见
     * [showRedshiftCurtain]）—— 这里只剩白闪一种写入者，颜色恒为纯白。
     */
    private fun pushSkyCover() {
        worldRigs.forEach { rig ->
            rig.cover?.apply {
                setColor(1f, 1f, 1f)
                setOpacity(coverOpacity)
            }
        }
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
        // 入口先验有效性：调用方可能拿着一个已被 `close()` 的贴图（BUG-0084 第 2 次复现，
        // 疾驰档回落母星系档时命中）。无效就直接返回、不动当前底图 —— 让窗外保留上一张，
        // 而不是把材质指向已释放的纹理再被平台拒绝一次（那样日志里只剩一条噪声）。
        if (!newTexture.valid) {
            Log.w(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 换贴图被拒（贴图已关闭 identity=${System.identityHashCode(newTexture)}），保留当前底图",
            )
            return null
        }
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
     * @param visible true = 母星系档（星点该在）；false = 虚空档（HYG 不该存在）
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
     * @param visible true = 母星系 / 虚空档（深空该在）；false = 程序化档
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
     * 设置**程序化星点层**该画哪颗星系的星（`null` = 关掉这一层）。
     *
     * ## 为什么要这一层（2026-12-06 负责人反馈）
     *
     * "星光看起来像素太低，有明显的方格样式"——程序化档的星点原来只烘在天图贴图里：
     * 2048 宽的等距柱面在舷窗 12.5° 视野里，一个纹素约占 4–5 屏幕像素，
     * 一颗"1 纹素亮"的星被双线性放成 9 px 的软方块。加大贴图治不了
     * （几何星点与贴图分辨率无关，见 `createProceduralStarPointMesh`）。
     *
     * ## 为什么只传星系 id、不直接传星点表
     *
     * 星点要按 [SkyStarPlacement] 的权重表撒（沿银河带聚）。那张表在缓存未命中时
     * 要积分 3.1 s —— **不能在这个入口烘**（组合根在主线程调它）。
     * 所以这里只记 id，由 [pumpProceduralStars] 每帧问一次"烘好了没有"。
     *
     * 关掉（`null`）时立刻摘实体并关网格：这个网格里的星属于**某颗特定星系**，
     * 换星系必须重建，否则窗外会出现上一颗星系的星野。
     *
     * @param galaxyId 星系稳定 id（与天图、星云同一条种子链）；`null` = 当前剖面不需要这一层
     */
    fun setProceduralStarGalaxy(galaxyId: String?) {
        if (proceduralStarGalaxyId == galaxyId) return
        val previous = proceduralStarGalaxyId
        proceduralStarGalaxyId = galaxyId
        // 无论开关还是换星系，旧内容都得先下架：网格按星系内容烘，不能复用
        detachProceduralStarPoints()
        sharedProceduralStarMesh?.let { closeQuietly(it, "程序化星点网格") }
        sharedProceduralStarMesh = null
        proceduralStarSpecks = null
        requestedSharedLayers.remove(SharedSkyLayer.PROCEDURAL_STARS)
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 程序化星点层${if (galaxyId == null) "关闭" else "待建 星系=$galaxyId"}" +
                "（旧星系=${previous ?: "-"}，等星点权重表烘好）",
        )
    }

    /**
     * 摘掉所有窗的程序化星点实体（网格另有关闭路径）。
     *
     * 不在这里关网格：调用方可能是"换星系"（要重建网格）也可能只是摘实体，
     * 关闭时机由调用方决定（[setProceduralStarGalaxy] / [close]）。
     */
    private fun detachProceduralStarPoints() {
        worldRigs.forEach { rig ->
            rig.proceduralStarPoints?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure {
                        Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 摘程序化星点实体失败 -> ${it.message}")
                    }
                rig.rotatingEntities.remove(entity)
            }
            rig.proceduralStarPoints = null
        }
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
     * **销毁**虚空星系层（离开星系团尺度时调：进团内某个星系 / 转疾驰档 / 回到母星系档）。
     *
     * ## 为什么不再"只隐藏"
     *
     * 负责人 2026-11-25 的世界尺度契约：进入下一级天文结构也算离开上级。
     * 团成员层的实体以前只 `isVisible=false`，记账却已清空 —— 下一次 `showVoidGalaxies`
     * 走"已有网格"分支原地替换，实体仍在旧世界树里。这正是 BUG-0103 那类
     * "记账清了、东西还在"的半清形态。销毁之后这条缝不存在。
     *
     * ## 代价
     *
     * 再回团外要付一次 `createWithMeshModel`（约 0.5 s）。换来的确定性：窗外不可能残留
     * 上一档的星系网格。团是"最后一个世界"（没有更上层），回访频率低，这个代价可接受。
     */
    fun clearVoidGalaxies() {
        if (voidGalaxies.isEmpty() && voidGalaxyMesh == null) return
        var entities = 0
        worldRigs.forEach { rig ->
            rig.voidGalaxies?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "VOID-DISPOSE: 摘团成员实体失败 -> ${it.message}") }
                rig.rotatingEntities.remove(entity)
                entities++
            }
            rig.voidGalaxies = null
        }
        voidGalaxyMesh?.let {
            closeQuietly(it, "虚空星系网格（拆场）")
        }
        voidGalaxyMesh = null
        voidGalaxies = emptyList()
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 虚空星系层已销毁 实体=${entities}件 网格=1件",
        )
    }

    /**
     * 挂上跃迁逼近时的**目的地星系占位**（独立实体、单位四边形）。
     *
     * ## 为什么与团成员层分开
     *
     * 旧实现让它**顶替**团成员层（`showVoidGalaxies(listOf(impostor))`），于是"清占位"和
     * "恢复团成员"搅在一起，一旦有一边没做就是"目的星系的小贴片永远留在窗外"
     * （[BUG-0103]）。现在它是自己的一份实体：清占位只动它自己，团成员层原样不动。
     *
     * ## 角径与亮度不进网格
     *
     * 网格半边烘成 **1**，实体位置 = `方向 × 天球半径`、实体缩放 = `tan(角径) × 半径`
     * （[VoidGalaxyImpostorScale]），亮度写材质基色。整段逼近**一次网格都不用重建** ——
     * 旧实现把这两个连续量烘进顶点，光斑段实测 9.6 次/秒重建（[BUG-0104]）。
     *
     * ## 幂等
     *
     * 同一颗星系（同 label / 图集格 / 方位）重复调用只确保可见，不重建任何资源。
     * 换一颗才重建一次网格（tint 与图集格烘在顶点色 / UV 里）。
     *
     * 清场走 [clearVoidGalaxyImpostor]：**摘实体 + 关网格 + 关材质**（世界尺度契约）。
     *
     * [BUG-0103]: ../../../../docs/bugs/BUG-0103-galaxy-impostor-lingering-after-arrival.md
     * [BUG-0104]: ../../../../docs/bugs/BUG-0104-approach-impostor-rebuilt-every-frame.md
     *
     * @param galaxy 目的地星系（tint 按**满亮**给；亮度由 [setVoidGalaxyImpostorLook] 单独写）
     */
    fun showVoidGalaxyImpostor(galaxy: VoidGalaxy) {
        val rig = worldRigs.firstOrNull() ?: return
        if (galaxy.direction.lengthSquared() < IMPOSTOR_MINIMUM_DIRECTION_LENGTH_SQUARED) return
        val key = voidGalaxyImpostorKeyOf(galaxy)
        val existing = voidGalaxyImpostor
        if (existing != null && voidGalaxyImpostorKey == key) {
            setEntityVisible(existing, true)
            return
        }
        val model = VoidGalaxyImpostor.createModel(galaxy)
        if (model.positions.isEmpty()) return
        detachVoidGalaxyImpostor()
        val mesh =
            runCatching { VoidGalaxyImpostor.createMesh(model) }
                .onFailure { logLayerBuildFailure("目的地占位网格", it) }
                .getOrNull()
                ?: return
        val material =
            runCatching {
                    UnlitMaterial.create(SKY_ADDITIVE_DRAW_STYLE.blending.toSdkBlending()).apply {
                        setBaseColor(Color4.WHITE)
                        bindGuarded(deepSkyAtlasProvider(), "目的地占位")
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
                        setDepthTest(true)
                        setApplyToneMapping(false)
                        setOpacity(1f)
                    }
                }
                .onFailure { logLayerBuildFailure("目的地占位材质", it) }
                .getOrNull()
        if (material == null) {
            closeQuietly(mesh, "目的地占位网格")
            return
        }
        val entity =
            runCatching { ModelEntity(mesh = mesh, material = material).apply { setName(IMPOSTOR_ENTITY_NAME) } }
                .onFailure { logLayerBuildFailure("目的地占位实体", it) }
                .getOrNull()
        if (entity == null) {
            closeQuietly(mesh, "目的地占位网格")
            return
        }
        rig.skyAnchor.addChild(entity)
        rig.rotatingEntities += entity
        voidGalaxyImpostor = entity
        voidGalaxyImpostorMaterial = material
        voidGalaxyImpostorMesh = mesh
        voidGalaxyImpostorKey = key
        voidGalaxyImpostorDirection = galaxy.direction
        voidGalaxyImpostorHalfSizeM = -1f
        voidGalaxyImpostorBrightness = -1f
        // 四元数交给"随天球旋转"那条链路（本实体在 rotatingEntities 里）；朝向已烘进顶点
        skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
        applyVoidGalaxyImpostorLook(galaxy.halfAngleDegrees, 1f)
        VoidGalaxyImpostor.logInstalled(galaxy, galaxy.halfAngleDegrees)
    }

    /**
     * 更新占位的**角径与亮度**（每帧可调，不重建网格）。
     *
     * 两个量都走"相对变化小于步长就跳过"的写法：`setScaleVector` / `setBaseColor` 各是一次
     * 跨进程写入，逐帧无条件写没有意义（加法混合下人眼分辨不出 0.5% 的尺寸差与 1% 的亮度差）。
     *
     * @param halfAngleDegrees 目标半角（度）
     * @param brightness 亮度倍率 `0..1`（写进材质基色）
     */
    fun setVoidGalaxyImpostorLook(halfAngleDegrees: Float, brightness: Float) {
        if (voidGalaxyImpostor == null) return
        applyVoidGalaxyImpostorLook(halfAngleDegrees, brightness)
    }

    /**
     * **销毁**目的地占位（贴脸段之后 / 退出窗口时调）。
     *
     * 按世界尺度契约（`docs/changes/2026-11-25-world-scale-scene-teardown.md`），
     * 这一段（逼近窗口）结束后占位就该没：**摘实体 + 关网格 + 关材质**，不留"不可见的实体"。
     * 它只有一块四边形，重建成本可以忽略；留下不可证实已隐藏的实体才是真代价。
     */
    fun clearVoidGalaxyImpostor() {
        if (voidGalaxyImpostor == null && voidGalaxyImpostorMesh == null) return
        detachVoidGalaxyImpostor()
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 目的地占位已销毁（实体+网格+材质）")
    }

    /**
     * 本帧把角径（实体缩放 + 位置）与亮度（材质基色）写进占位。
     *
     * @param halfAngleDegrees 目标半角（度）
     * @param brightness 亮度倍率 `0..1`
     */
    private fun applyVoidGalaxyImpostorLook(halfAngleDegrees: Float, brightness: Float) {
        val entity = voidGalaxyImpostor ?: return
        val radiusM = voidGalaxyRadiusM(SkyLayerRadii.deepSkyRadiusM(skyRadiusM))
        val direction = voidGalaxyImpostorDirection
        if (direction != null) {
            setEntityPosition(entity, direction.toVector3().normalize().times(radiusM))
        }
        val halfSizeM = VoidGalaxyImpostorScale.halfSizeM(radiusM, halfAngleDegrees)
        val changed =
            halfSizeM > 0f &&
                (voidGalaxyImpostorHalfSizeM <= 0f ||
                    abs(halfSizeM - voidGalaxyImpostorHalfSizeM) >=
                        voidGalaxyImpostorHalfSizeM * IMPOSTOR_SCALE_STEP_RATIO)
        if (changed) {
            voidGalaxyImpostorHalfSizeM = halfSizeM
            entity.components[TransformComponent::class.java]
                ?.setScaleVector(Vector3(halfSizeM, halfSizeM, halfSizeM))
        }
        val material = voidGalaxyImpostorMaterial ?: return
        val clamped = if (brightness.isFinite()) brightness.coerceIn(0f, 1f) else 0f
        val brightnessChanged =
            voidGalaxyImpostorBrightness < 0f ||
                abs(clamped - voidGalaxyImpostorBrightness) >= IMPOSTOR_BRIGHTNESS_STEP
        if (!brightnessChanged) return
        voidGalaxyImpostorBrightness = clamped
        runCatching { material.setBaseColor(Color4(clamped, clamped, clamped, 1f)) }
    }

    /**
     * 摘掉占位实体并关掉它的网格（换一颗星系 / 释放）。
     *
     * 网格必须显式关：它不在应用堆里，丢掉引用等于漏一份池子占用（KB C30）。
     */
    private fun detachVoidGalaxyImpostor() {
        val entity = voidGalaxyImpostor
        if (entity != null) {
            worldRigs.forEach { rig ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                rig.rotatingEntities.remove(entity)
            }
        }
        voidGalaxyImpostorMesh?.let { closeQuietly(it, "目的地占位网格") }
        // 材质与网格一样是**自己建的**（不走 entity 的资源回收），换一颗星系就得关一份
        voidGalaxyImpostorMaterial?.let { material ->
            runCatching { material.close() }
                .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 释放目的地占位材质失败 -> ${it.message}") }
        }
        voidGalaxyImpostor = null
        voidGalaxyImpostorMaterial = null
        voidGalaxyImpostorMesh = null
        voidGalaxyImpostorKey = null
        voidGalaxyImpostorDirection = null
        voidGalaxyImpostorHalfSizeM = -1f
        voidGalaxyImpostorBrightness = -1f
    }

    /**
     * 占位的身份指纹：同一颗星系（label + 图集格 + 方位）才算"同一个占位"。
     *
     * 角径与亮度**不进指纹** —— 它们每帧都变，进来就等于取消去重。
     *
     * @param galaxy 目的地星系
     * @return 可直接用 `==` 比较的字符串
     */
    private fun voidGalaxyImpostorKeyOf(galaxy: VoidGalaxy): String =
        "${galaxy.label}|${galaxy.tileIndex}|" +
            "${galaxy.direction.x},${galaxy.direction.y},${galaxy.direction.z}"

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
        // 中央恒星的眩光：**与这一帧画出来的那颗星同一个数据源**（颜色取它的顶点色）。
        // 以前只有巡航路径（`PortholeEditorHost.advanceSystemCruise`）驱动它，
        // 到站快照 / 调试摆位走不到那里 —— 于是"从远处看恒星不发光"（2026-11-26 负责人报）。
        showStarGlareOf(bodies)
        // 行星系中心天体（恒星 / 中子星 / 黑洞）的角径超过"纸板能撑住的上限"时改用真球，
        // 见 showCenterBodySphere。判据优先取**分级计划**（`shouldDrawCenterBodyAsSphere`），
        // 分级关闭时退回旧阈值 SPHERE_STAR_MIN_HALF_ANGLE_DEG（2°）：抵达时半角 14°，
        // 远景层的星系成员只有 0.6°，两者都不落在"看不出差别"的模糊带上。
        val lead = bodies.firstOrNull()
        // T2 窗面正在画窗外的那一颗天体时，**远场那一层必须收起**（`surfaceViewBodyLabel`）。
        // 行星代理链早有这条判据（`updatePlanetSphereProxies` 里跳过 T2 接管的天体），
        // 但"中心天体真球"与"impostor 合批"两条路都没有 —— 2026-11-30 实测（BUG-0233）：
        // 黑洞贴在视界 5 m 上时，远场按发光区 `3 R_s` 画的纸板视直径 176°，
        // 把整扇窗糊成一块暖白盘，视界地表着色器（黑地面 + 逃逸锥）完全露不出来。
        val t2OwnsLead = lead != null && t2PaneIsShowing(lead.label)
        logCenterFarField(lead?.label, suppressed = t2OwnsLead)
        val displayedBodies =
            if (surfaceViewBodyLabel == null) {
                bodies
            } else {
                bodies.filter { it.label != surfaceViewBodyLabel }
            }
        // 中子星的本体只有约 0.7°，分级计划会判成 POINT；但这一帧要画的是**射流**
        // （结构占 60°），所以有射流时强制挂真球 —— 与 `updateCruiseSkyBodies` 同一判据。
        val forceCenterSphere =
            lead != null && CompactStructure.hasJets(compactStructureKindOf(lead.kind))
        if (!t2OwnsLead &&
            lead != null &&
            lead.kind.isSystemCenter &&
            (forceCenterSphere || shouldDrawCenterBodyAsSphere(lead))
        ) {
            showCenterBodySphere(lead)
            // 真球装上去了才算画到 `LOW`；建件失败的降级分支会退回 impostor，
            // 那种情况下面那一行 `PLATE` 才是真的（判据是实体存在，不是"调过这个函数"）。
            drawnTierPlan =
                if (worldRigs.any { it.star != null }) {
                    mapOf(drawnTierIdOf(lead) to RenderTier.LOW)
                } else {
                    platePlanOf(bodies)
                }
            // 星体层懒挂（首帧可能还没挂上）：不把"还没挂"当"建失败"，理由同 `updateCruiseSkyBodies`
            failedTierPlan = emptyMap()
            return
        }
        // 中心天体被 T2 窗面接管：纸板被过滤掉了，星体层还得单独收起
        // （它是眼睛锚定的真几何，画在窗面之前，留着就会盖住窗面）。
        if (t2OwnsLead) {
            worldRigs.forEach { rig -> rig.star?.setVisible(false) }
        }
        showBodyImpostors(displayedBodies)
        val drawnInSnapshot = HashMap<String, RenderTier>(platePlanOf(displayedBodies))
        if (t2OwnsLead && lead != null) drawnInSnapshot[drawnTierIdOf(lead)] = RenderTier.SHELL
        drawnTierPlan = drawnInSnapshot
        // 快照路径没有"按天体建件"的失败：`showBodyImpostors` 建不出来时 `platePlanOf` 返回空表，
        // 那就是"一个都没画出来"，由调用方按空表处理。
        failedTierPlan = emptyMap()
    }

    /**
     * "这一批天体由 impostor 合批画出来"的实际档位账本（`PLATE`）。
     *
     * impostor 网格建失败时返回空表 —— 表里没有天体 = 这一帧一个实体都没有，
     * 分级流水线据此判失败 / 降级，而不是把"打算画"当"已经画"。
     *
     * @param bodies 交给 impostor 合批的天体
     */
    private fun platePlanOf(bodies: List<SkyBody>): Map<String, RenderTier> {
        if (bodyImpostorMesh == null) return emptyMap()
        val plan = HashMap<String, RenderTier>(bodies.size)
        for (body in bodies) plan[drawnTierIdOf(body)] = RenderTier.PLATE
        return plan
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
            // `clearSkyBodies` 在"本来就空"时会提前返回，这两份账必须在这里归零 ——
            // 否则离开行星系之后组合根还会把上一帧的"就位"当成本帧的事实
            drawnTierPlan = emptyMap()
            failedTierPlan = emptyMap()
            return
        }
        val lead = bodies.first()
        // 眩光跟着"这一帧窗外画的那颗星"走（颜色 / 方向都取它，不另算一遍）
        showStarGlareOf(bodies)
        // 中心天体的温度：只影响**光球质感**（米粒对比度 / 黑子覆盖率），颜色由顶点色给。
        // 放在这里是因为它是本类唯一拿得到 `PlanetarySystem` 的地方（`ensureStarResources`
        // 只有 `SkyBody`，从颜色反推温度会造出第二个温度来源）。
        centerTemperatureK = system.centerTemperatureK
        // T0 地球圆面的云层：**必须在任何 impostor 重建之前**定下来，
        // 因为 `showBodyImpostors` / `replaceBodyImpostorsWithoutDetachingStar`
        // 里都会按这个字段去请求重烘（BUG-0156 复现 #4：T0 以前完全不画云）。
        earthCloud = earthDiscCloudOf(system)
        val arrivalRenderM = arrivalRenderDistanceM()
        // ---- 中心天体的球是**眼睛锚定**的（`StarLayerLayout` 用 `眼睛 + 方向 × 距离`）----
        // 所以间隙必须按"眼睛 → 窗平面"来算，而不是固定的 0.35 m：
        // 眼睛在窗后 `eyeToSkyRootM` 米，球面一旦比窗平面更近，整个房间就落在球内，
        // 玩家看到的是恒星内表面。判据：球面停在窗平面之后 0.35 m ⇒ 眼睛净空 = 窗距 + 0.35。
        val eyeToSkyRootM = windowPlaneDistanceM()
        val centerEyeClearanceM =
            eyeToSkyRootM + CelestialDepthCompression.MIN_EYE_CLEARANCE_M
        // 结构包络（星体半径倍数）：中子星 = 射流网格的外包络球（≈72.9），其余 = 1（本体）。
        // 摆位用包络半径，本体半径由包络除以同一个倍数得到 —— 两个角径同时保真：
        // 射流占 60° 全角时本体只剩约 0.7°（用户 2026-11-26 的口径）。
        val structureKind = compactStructureKindOf(lead.kind)
        val envelopeRadii = CompactStructure.envelopeRadii(structureKind)
        val placement =
            CelestialDepthCompression.placementOf(
                radiusAu = centerRadiusAu * envelopeRadii,
                distanceAu = centerDistanceAu,
                arrivalDistanceAu = arrivalDistanceAu,
                arrivalRenderDistanceM = arrivalRenderM,
                // 最远只放到天球壳内九成：再远就出天球，会被背景壳挡住
                maxRenderDistanceM = skyRadiusM * SKY_BODY_DEPTH_FRACTION,
                minEyeClearanceM = centerEyeClearanceM,
            )
        val bodyRenderRadiusM = placement.renderRadiusM / envelopeRadii
        val bodyHalfAngleDegrees =
            if (placement.renderDistanceM > 0.0) {
                Math.toDegrees(asin((bodyRenderRadiusM / placement.renderDistanceM).coerceIn(0.0, 1.0)))
            } else {
                0.0
            }
        val displayLead =
            lead.copy(
                halfAngleDegrees = bodyHalfAngleDegrees.toFloat().coerceAtLeast(0.001f),
                physicalHalfAngleDegrees =
                    Math.toDegrees(
                        asin((centerRadiusAu / centerDistanceAu).coerceIn(0.0, 1.0)),
                    ).toFloat(),
            )
        skyBodies = bodies.mapIndexed { index, body ->
            if (index == 0) displayLead else body
        }

        // 中子星：分级计划会把 0.7° 的本体判成 POINT，但这一帧要画的是**射流**
        // （结构占 60°）。所以有射流时强制走真球层 —— 射流挂在星体层里，
        // 星体层不在就没有射流（`CompactStructure.hasJets` 的定义见领域层）。
        val hasJets = CompactStructure.hasJets(structureKind)
        // T2 窗面正在画**中心天体**（贴地 / 贴视界）：远场那一层必须收起。
        // 行星代理链早有这条判据（`updatePlanetSphereProxies` skip `surfaceViewBodyLabel`），
        // 中心天体没有 —— 2026-11-30 实测（BUG-0233）：黑洞贴在视界 5 m 上时，
        // 远场纸板按发光区 `3 R_s` 画、视直径 176°，把整扇窗糊成一块暖白盘。
        val centerOwnedByT2 = t2PaneIsShowing(displayLead.label)
        logCenterFarField(displayLead.label, suppressed = centerOwnedByT2)
        val useCenterSphere =
            !centerOwnedByT2 &&
                displayLead.kind.isSystemCenter &&
                (hasJets || shouldDrawCenterBodyAsSphere(displayLead))

        if (centerOwnedByT2) {
            // 星体层是**眼睛锚定**的真几何，画在窗面之前：只过滤 impostor 不够，必须收起来。
            // 不 `detach`（离开 T2 还要用）：`setVisible(false)` 之后同一帧照样会被摆位，代价可忽略。
            perfTrace("ST/skyCenterHide") {
                worldRigs.forEach { rig -> rig.star?.setVisible(false) }
            }
        } else if (useCenterSphere) {
            if (skyRigs.none { it.star != null }) {
                showCenterBodySphere(displayLead)
            }
            val direction = displayLead.direction.toVector3()
            perfTrace("ST/skyCenter") {
                worldRigs.forEach { rig ->
                    val star = rig.star ?: return@forEach
                    val windowArrivalM = star.approach.arrivalDistanceM
                    val windowPlacement =
                        CelestialDepthCompression.placementOf(
                            radiusAu = centerRadiusAu * envelopeRadii,
                            distanceAu = centerDistanceAu,
                            arrivalDistanceAu = arrivalDistanceAu,
                            arrivalRenderDistanceM = windowArrivalM,
                            maxRenderDistanceM = skyRadiusM * SKY_BODY_DEPTH_FRACTION,
                            minEyeClearanceM = centerEyeClearanceM,
                        )
                    star.setRenderPlacement(
                        distanceM = windowPlacement.renderDistanceM,
                        // 星体层画的是**本体**，结构包络只用于摆位
                        radiusM = windowPlacement.renderRadiusM / envelopeRadii,
                        skyDirection = direction,
                    )
                    // 射流亮度按**结构**半角淡出：飞进射流内部时网格内壁会露馅，
                    // 所以贴近后把它化成 0（画面只剩本体表面）。
                    // 这里必须用"本体角 × 48"反算的结构角：包络球半角在抵达时是 61°，
                    // 直接喂进去会把射流整层关掉（2026-11-26 自查发现）。
                    star.setJetLevel(
                        CompactStructure.jetLevel(
                            CompactStructure.structureHalfAngleDegrees(
                                structureKind,
                                bodyHalfAngleDegrees,
                            ),
                        ),
                    )
                }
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
                    "PORTHOLE-SPACE: 中心天体摆位 ${"%.2f".format(placement.physicalHalfAngleDegrees)}°(结构物理) " +
                        "本体=${"%.2f".format(bodyHalfAngleDegrees)}° 射流=${hasJets} " +
                        "距=${"%.2f".format(placement.renderDistanceM)}m " +
                        "结构半径=${"%.2f".format(placement.renderRadiusM)}m " +
                        "本体半径=${"%.2f".format(bodyRenderRadiusM)}m " +
                        "眼净空=${"%.2f".format(eyeClearanceM)}m " +
                        "眼到窗=${"%.2f".format(windowPlaneM)}m " +
                        (if (eyeClearanceM >= windowPlaneM) "结构在窗外" else "▲球面插进房间"),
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
        // 代理链单独切片：它里面既有"每帧都跑的算术"（placement / 注视锥 / Transform 写入），
        // 也有"跨细分档才发生的建网格"。不分开就只能看到一个笼统的 `ST/cruiseSkyUpdate`。
        val proxyDraw = perfTrace("ST/skyProxy") { updatePlanetSphereProxies(system, cruise, planetBodies) }
        // T3 地形接管的天体同样不许留 impostor：球被跳过之后它会落进"没代理"的名单，
        // 于是窗外又出现一张贴在天球上的纸板（与代理球同一个根因，只是换个画法）。
        val impostorPlanets =
            planetBodies.filter { it.label !in proxyDraw.labels && it.label != terrainOwnedBodyLabel }
        // 中心体没有走真球时，它自己也必须留一张 impostor，否则窗外少了中心天体；
        // 但被 T2 窗面接管的那一份不许画 —— 纸板按发光区画的角径（黑洞 176°）会把窗面糊满。
        val impostorBodies =
            (if (useCenterSphere || centerOwnedByT2) emptyList() else listOf(displayLead)) +
                impostorPlanets
        if (impostorBodies.isNotEmpty()) {
            replaceBodyImpostorsWithoutDetachingStar(impostorBodies)
        } else {
            worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, false) } }
        }
        // ---- 逐天体的**实际**档位账本（分级装载的就位事件只认这一份）----
        val drawn = HashMap<String, RenderTier>(proxyDraw.tiersById.size + impostorBodies.size + 1)
        drawn.putAll(proxyDraw.tiersById)
        if (useCenterSphere) {
            // 中心天体的真球就是它的终态（`typeCeiling(STAR) = LOW`，见 `shouldDrawCenterBodyAsSphere`）。
            // 只有星体层真的挂上去了才算画出来：建件失败会退回 impostor，那时 `PLATE` 才是真的。
            if (worldRigs.any { it.star != null }) {
                drawn[drawnTierIdOf(displayLead)] = RenderTier.LOW
            }
        }
        if (centerOwnedByT2) {
            // T2 窗面就是这颗天体的终态（与行星代理那条 `RenderTier.SHELL` 同一口径）
            drawn[drawnTierIdOf(displayLead)] = RenderTier.SHELL
        }
        // impostor 合批建不出来时**一个都不报**：表里没有 = 这一帧没有实体，
        // 分级流水线要据此判失败 / 降级，而不是拿"打算画"当"已经画"。
        if (impostorBodies.isNotEmpty() && bodyImpostorMesh != null) {
            for (body in impostorBodies) drawn[drawnTierIdOf(body)] = RenderTier.PLATE
        }
        drawnTierPlan = drawn
        // ---- 建件失败的账：只转"真的去建了但没建出来"的那些（锥外 / 门槛不到不在此列）----
        // 中心天体真球的降级不在这里记：星体层是懒挂的（首帧可能还没挂上），
        // 把"还没挂"当"建失败"会让入场级别被无端降掉。它建不出来时 `drawn` 里就是 `PLATE`，
        // 流水线看到的是"只到贴片"，不会误判成"已经到位"。
        failedTierPlan = proxyDraw.failuresById

    }

    /**
     * 本帧可走**球面代理**链的天体（行星在前、卫星在后），带着代理需要的全部派生量。
     *
     * ## 为什么行星与卫星必须共用这一个入口
     *
     * 代理链要的只有五样东西：label、中心、最低带半径、视觉档、天体尺度（种子 / 大气）。
     * 行星与卫星在这五样上**只是取值不同**，没有行为差异。若在代理函数里写两遍循环，
     * 下一次加"矮行星的环"或"多级卫星"就要再抄一遍，而且两边必然漂移。
     *
     * ## 每帧算一次的代价
     *
     * [PlanetLanding.profileOf] / [PlanetLanding.bodyScaleOf] 是纯算术（几个乘除 + 一次哈希），
     * 每帧对十几颗天体算一遍是纳秒级；真正贵的 `TerrainHeightField` 与网格仍在缓存命中路径里。
     *
     * @param system 行星系
     * @return 本帧有外景代理可能的天体（顺序：行星按半长轴，卫星在后）
     */
    /**
     * 本系地球在 T0 圆面上要叠的云层；`null` = 没有地球 / 没有大气 / 云量为 0。
     *
     * ## 为什么是"地球专属"
     *
     * T0 图集只有两个槽：通用径向渐变（所有天体共用）与真实地球（`BodyDiscSkin.EARTH`）。
     * 只有地球槽带反照率，也只有它需要云 —— 通用槽是一张中心对称的灰面，
     * 叠云反而不如不叠（会显得像"一颗雾球"）。
     *
     * ## 种子必须与 T1 / T2 同源
     *
     * `PlanetLanding.bodyScaleOf(planet)` 的 seed 是 `planet.name.hashCode()`，
     * 与球面代理（T1）和窗面片元（T2）读的是同一份 —— 换了种子，12° 交接时
     * 云系会整片换位置（BUG-0156 反复强调的"换带跳变"）。
     *
     * @param system 当前行星系
     * @return 传给 [DiscCloudInput] 的两个数；不满足条件时 `null`（图集不画云）
     */
    private fun earthDiscCloudOf(system: PlanetarySystem): DiscCloudInput? {
        val planet = system.planets.firstOrNull { EarthIdentity.isEarth(it.name) } ?: return null
        val body = PlanetLanding.bodyScaleOf(planet)
        if (!body.hasAtmosphere) return null
        val coverage = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body).cloudCoverage
        if (coverage <= 0.001) return null
        return DiscCloudInput(seed = body.seed, coverage = coverage)
    }

    private fun proxyBodiesOf(system: PlanetarySystem): List<ProxyBodySource> {
        val result = ArrayList<ProxyBodySource>(system.planets.size + system.moons.size)
        SystemSkyFromCruise.planetCentersLocalAu(system).forEachIndexed { index, center ->
            val planet = system.planets.getOrNull(index) ?: return@forEachIndexed
            val profile = PlanetLanding.profileOf(planet)
            result +=
                ProxyBodySource(
                    label = planet.name,
                    centerAu = center,
                    radiusAu = profile.surfaceRadiusM / SurfaceProximity.METERS_PER_AU,
                    profile = profile,
                    body =
                        PlanetLanding.bodyScaleOf(planet).copy(radiusM = profile.surfaceRadiusM),
                    surfaceKind = PlanetLanding.surfaceKindOf(planet),
                )
        }
        SystemSkyFromCruise.moonsWithCentersLocalAu(system).forEach { (moon, center) ->
            val profile = PlanetLanding.profileOf(system.id, moon)
            result +=
                ProxyBodySource(
                    label = moon.name,
                    centerAu =
                        Vec3(center.x.toFloat(), center.y.toFloat(), center.z.toFloat()),
                    radiusAu = profile.surfaceRadiusM / SurfaceProximity.METERS_PER_AU,
                    profile = profile,
                    body =
                        PlanetLanding.bodyScaleOf(system.id, moon)
                            .copy(radiusM = profile.surfaceRadiusM),
                    surfaceKind = PlanetSurfaceKind.ROCKY,
                )
        }
        return result
    }

    /**
     * 把半角 ≥ T0→T1 边界的行星升格为球面代理；返回已代理的 label 集合。
     *
     * 网格按 label+细分缓存；每帧只改位置/缩放。近域落点用该行星「表面间隙」对齐壳，
     * 不用主星到站距（避免深度错位）。
     *
     * @return 已接管的 label 集合（调用方用它决定谁还留给 impostor）+ **逐天体实际档位**
     *   （`天体 id → 层级`，见 `drawnTierPlan`）。两者键不同：前者是显示名（与
     *   `SkyBody.label` 同源），后者是 `bodyId ?: label`（与分级流水线的目标 id 同源）。
   */
    private fun updatePlanetSphereProxies(
        system: PlanetarySystem,
        cruise: SystemCruiseState,
        planetBodies: List<SkyBody>,
    ): PlanetProxyDrawResult {
        val active = HashSet<String>()
        // 本帧**实际画出来**的层级：逐天体一条，写进 `drawnTierPlan`。
        val drawnTiers = HashMap<String, RenderTier>()
        // 本帧**建件失败**的天体：只有"真的去建了、建不出来"才记，跳过（锥外 / 门槛不到）不记。
        val buildFailures = HashMap<String, RenderTier>()
        // 跨带淡化的本帧步长（秒）。取不到时钟（首帧）按 0：不让斜坡在"第一帧"凭空走一步
        val frameDeltaSeconds = planetProxyFadeDeltaSeconds()
            // 本帧激活代理的读数（天体 / 细分 / 半角 / 渲染距 / 半径），只在集合变化时打一行
            val activeDetails = ArrayList<String>()
            // 本帧由**天球圆面**（ADR-0026 Phase B）接管的 label：用来在末尾隐藏过期的圆面
            val discLabels = HashSet<String>()
        val arrivalRenderM = arrivalRenderDistanceM()
        // 球面必须停在窗平面之后：眼睛在窗后这么多米（天球根跟着眼睛走，
        // 所以不能拿天球根量，见 windowPlaneDistanceM）
        val windowPlaneM = windowPlaneDistanceM()
        val ship = cruise.positionAu()
        // 注视锥（ADR-0012）：本帧"在锥内"的 `行星@窗` 集合，用于变化沿日志
        val gazeInside = HashSet<String>()
        // 本帧所有达到 T1 的 `行星@窗`：成员资格表只保留它们，其余的一律丢弃
        val gazeCandidates = HashSet<String>()
        // 行星与卫星走**同一条**代理链：两者都是"窗外一颗会长大的球"，
        // 差别只在 label / 中心 / 半径 / 视觉档 / 种子（见 `proxyBodiesOf`）。
        proxyBodiesOf(system).forEach { source ->
            // **按身份键认领，不按显示名**（BUG-0117 的同一课，这里是第三个漏掉的消费者）。
            // `source.label` 是生产者的 `Planet.name` / `Moon.name`，而 `planetBodies` 的
            // `label` 是显示名 —— 只比 `label` 时生成行星系里永远匹配不到 ⇒ 行星永远升不到
            // T1 球面代理（BUG-0180）。判据与理由见 [proxyBodyClaimOf]。
            val sky = proxyBodyClaimOf(planetBodies, source.label) ?: return@forEach
            // T2 窗面贴图正在画这颗天体：不要再建 / 显示 3D 代理。
            // 但仍要把 label 记进 `active`，否则调用方会把它当成"没代理"退回 impostor 贴片，
            // 于是窗里同时出现"贴图地表 + 远处一颗贴片太阳"。
            //
            // T3 真几何地形同理：地形块接管这颗天体时，代理球会被壳深钳到离眼约 5 m
            // （见 [terrainOwnedBodyLabel] 的算术），必须一并跳过。
            if (sky.label == surfaceViewBodyLabel || sky.label == terrainOwnedBodyLabel) {
                logDiscSkip(
                    sky.label,
                    if (sky.label == terrainOwnedBodyLabel) "T3 地形接管" else "T2 窗面接管",
                )
                active += sky.label
                // T3 地形 / T2 窗面自己画这颗天体：实际档位就是它们各自的层级
                drawnTiers[drawnTierIdOf(sky)] =
                    if (sky.label == terrainOwnedBodyLabel) RenderTier.WORLD else RenderTier.SHELL
                // 跨带混合（2026-11-18）：T2 窗面 / T3 地形已经接管这颗天体，
                // 但球面代理不"立刻消失"，而是按斜坡淡出（`CrossBandFade`）。
                // 淡到 0 之后才由 [applyPlanetProxyFade] 收起实体 —— 两层在同一帧里共画一段时间，
                // 玩家看到的是一次溶解而不是"球突然没了"。
                applyPlanetProxyFade(sky.label, targetAlpha = 0f, deltaSeconds = frameDeltaSeconds)
                return@forEach
            }
            // 半角下限**不是** T0→T1 边界：圆面（ADR-0026 Phase B）覆盖 T0 与 T1 两段，
            // 判据在算出摆位之后（`MIN_DISC_HALF_ANGLE_DEG`），这里只保留注视锥过滤。
            // ---- 注视锥过滤（逐窗）：锥外的那扇窗不建 / 不显示代理 ----
            // 锥轴是**该窗朝外的法线**（不是船头）：见 isPlanetInsideWindowGazeCone 的注释。
            val rigsSeeing = skyRigs.indices.filter { rigIndex ->
                isPlanetInsideWindowGazeCone(rigIndex, sky)
            }
            rigsSeeing.forEach { gazeCandidates += gazeKey(sky.label, it) }
            if (rigsSeeing.isEmpty()) {
                logDiscSkip(
                    sky.label,
                    "注视锥外（最近窗法线夹角=${"%.1f".format(minWindowNormalAngleDeg(sky))}°" +
                        " 天体半角=${"%.2f".format(sky.halfAngleDegrees)}°）",
                )
                return@forEach
            }
            gazeInside += rigsSeeing.map { gazeKey(sky.label, it) }
            // 圆面的**像素足迹**要用"这一扇窗"的几何：窗半宽与眼到窗面距离。
            // 取第一扇看得见它的窗即可 —— 足迹只参与带限，不改变几何。
            val discViewport = rigsSeeing.firstNotNullOfOrNull { skyRigs.getOrNull(it)?.viewport }
            val center = source.centerAu
            // 最低带半径：气巨 / 冰巨取**云顶**（参考壳 × 1.02），岩质取固体半径。
            // 与逼停 / 刷回 / T2 地平线同一个数（`PlanetLanding`），差一层就会"球比地表小一圈"。
            val radiusAu = source.radiusAu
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
            // 光源方向：**与 impostor 用同一份数据**（`SkyBody.sunDirectionStage`，天球单位方向）。
            // 两处各算一遍必然错位 —— 曾经这里写死 `(0,0,1)`，于是绕到行星背面时球面代理的
            // 明暗完全不跟着变，读不出"绕到暗面了"（BUG-0067）。
            //
            // 这里的坐标系是**天球系**（未乘 `skyRotation`）：代理实体自己会套上天球姿态
            // （`applyRotation` + `rotatingEntities`），网格顶点与光源在同一局部系里才一致。
            val sunDirectionBody =
                sky.sunDirectionStage?.toDoubleVec3()?.normalized() ?: DoubleVec3.ZERO
            // 缓存键必须带上方向：顶点色是按光源方向烘进网格的，方向变了网格就得重建。
            // 量化到约 6° 一档 —— 晨昏线位置只由它决定，6° 的两档差异在 4.3° 顶点间距上
            // 看不出来，却能把"每帧重建 2 562–10 242 个顶点"压成一次。
            //
            // 2026-11-20 追加两段：
            // * `#earth`：真实地球皮肤与程序化色板是两套底色，缓存不能互相复用；
            // * `#view…`：海面高光依赖观察者方向，方向变了高光位置就得重新烘。
            //   量化到 10°（`VIEW_DIRECTION_QUANTUM_DEG`）：高光是一片 30° 宽的亮斑，
            //   10° 一档重建 2 562–10 242 个顶点不会被看出来，却能把每帧重建压成偶发。
            val useEarthSkin =
                earthSkin != null &&
                    EarthSkinSuitability.appliesTo(source.surfaceKind, source.body, source.label)
            // 天球未旋转系里指向天体中心的方向：代理的位置与顶点色都按这个系算
            val dir = sky.direction.normalized()
            val viewDirectionBody = viewDirectionInSkyFrame(dir)
            val skyToStage = effectiveSkyRotation ?: FlightQuat.IDENTITY
            // ---- 天球圆面（ADR-0026 Phase B）----
            // 球面代理只能用顶点色（L4/L5 顶点间距 4.3°/2.2°），画不出体积云；圆面走
            // **同一份** `planetSurface.glsl`：云有云顶 / 云底与前后遮挡，边缘就是天体剪影
            // （材质 OPAQUE 也能正确遮住星空，因为圆面之外根本没有像素）。
            // 着色器不可用 / 参数非法时返回空，下面照旧走球面代理 —— 这层降级必须在每帧都成立。
            //
            // 它也覆盖 T0（1.2°–12°）：那一档原本是离线烘焙的 T0 圆面贴片（只有径向亮度剖面），
            // 云同样是贴图，而这正是"外部视角云最差"的一段。圆面接管之后 impostor 会被
            // `active` 名单过滤掉，见 [showBodyImpostors] 的调用点。
            // 分级计划要求 `LOW` 及以上的天体走**低模球**（方案 §4：`LOW` = icosphere L4 的低模球）。
            // 2°–12° 这一档此前由 T0 圆面（`MIN_DISC_HALF_ANGLE_DEG` 起）画成贴片 ——
            // 圆面在 12° 附近边缘是一块纸板，正是 `LOW` 要替掉的那一段。
            // `render tiers off` 时计划为空 ⇒ 逐字退回旧行为（圆面照旧接管）。
            val wantsLowSphere =
                plannedTierOf(sky)?.let { it.ordinal >= RenderTier.LOW.ordinal } == true
            val discRecipe =
                if (SKY_DISC_PLANETS_ENABLED && !wantsLowSphere &&
                    sky.halfAngleDegrees >= MIN_DISC_HALF_ANGLE_DEG
                ) {
                    skyDiscRecipeOf(
                        source = source,
                        sky = sky,
                        placement = placement,
                        sunDirectionSky = sunDirectionBody,
                        skyToStage = skyToStage,
                        windowHalfWidthM = discViewport?.halfWidthM ?: 1.0,
                        windowPlaneDistanceM = windowPlaneM,
                    )
                } else {
                    null
                }
            if (discRecipe == null) {
                // 三种原因分开写：角径过小（设计如此）/ 开关关掉 / 本该画却参数不合法。
                // 混成一句"参数不可用"时，读数里 `半角=0.00°` 会被误当成配置错误（2026-11-21 排查时踩过）。
                val skipReason =
                    when {
                        wantsLowSphere ->
                            "分级计划要求低模球（半角=${"%.2f".format(sky.halfAngleDegrees)}°）"
                        !SKY_DISC_PLANETS_ENABLED ->
                            "开关关闭（天体半角=${"%.2f".format(sky.halfAngleDegrees)}°）"
                        sky.halfAngleDegrees < MIN_DISC_HALF_ANGLE_DEG ->
                            "角径过小（半角=${"%.2f".format(sky.halfAngleDegrees)}°" +
                                " < ${MIN_DISC_HALF_ANGLE_DEG}°，该由 impostor 画）"
                        else ->
                            "参数不可用（半角=${"%.2f".format(sky.halfAngleDegrees)}° 开关=$SKY_DISC_PLANETS_ENABLED）"
                    }
                logDiscSkip(sky.label, skipReason)
            }
            if (discRecipe != null) {
                val stageDirection = skyDirectionToStage(dir.toDoubleVec3(), skyToStage)
                val directionUnit =
                    Vector3(
                        stageDirection.x.toFloat(),
                        stageDirection.y.toFloat(),
                        stageDirection.z.toFloat(),
                    )
                val disc =
                    ensureSkyDisc(
                        label = source.label,
                        recipe = discRecipe,
                        directionUnit = directionUnit,
                        radiusM = placement.renderRadiusM,
                        distanceM = placement.renderDistanceM,
                        eyeM = eyeWorldM.toVector3(),
                    )
                // 建件失败（网格 / 材质不可用）⇒ 本帧退回球面代理（降级分支必须每帧成立）
                if (disc != null) {
                    disc.updateDisc(
                        directionUnit = directionUnit,
                        radiusM = placement.renderRadiusM,
                        distanceM = placement.renderDistanceM,
                        eyeM = eyeWorldM.toVector3(),
                        recipe = discRecipe,
                    )
                    disc.setVisible(true)
                    active += sky.label
                    discLabels += sky.label
                    // 圆面 = 一张离屏烘焙的贴片，按分级口径就是 `PLATE`
                    drawnTiers[drawnTierIdOf(sky)] = RenderTier.PLATE
                    // 这一帧由圆面画：球面代理必须收起（否则顶点色球会盖住圆面）
                    worldRigs.firstOrNull()?.planetProxies?.get(sky.label)?.let { setEntityVisible(it, false) }
                    // 跨带斜坡归零：圆面没有 alpha 淡入，留着斜坡只会让下一次回退时闪一下
                    snapPlanetProxyFade(sky.label)
                    // 星环照旧跟着这颗行星（环是半透明尘层，与圆面互不替代）
                    val discLocal =
                        SkyFrameGeometry.localPositionM(dir, skyToStage, placement.renderDistanceM)
                    worldRigs.firstOrNull()?.let { rig ->
                        placePlanetRingProxy(rig, source, sunDirectionBody, discLocal, placement.renderRadiusM)
                    }
                    return@forEach
                }
            }
            // 圆面没接管（关闭 / 建件失败 / 分级要求低模球）：≥ T0→T1 边界仍走球面代理；
            // 2°–12° 若分级计划给的是 `LOW` 也走低模球（`LOW` = 低模球，方案 §4）。
            if (sky.halfAngleDegrees < SurfaceBandSpec.T0_T1_BOUNDARY_DEG && !wantsLowSphere) {
                return@forEach
            }
            val skinKey = if (useEarthSkin) "#earth" else ""
            val viewKey = if (useEarthSkin) quantizedViewDirectionKey(viewDirectionBody) else ""
            // 皮肤采样要用的"天球 → 天体固定系"映射（BUG-0149 根因 C）：它的三个轴参与顶点色，
            // 换了行星系（到站船头不同）就得重建，所以缓存键里必须带上。
            //
            // **判定只看档**（`SurfaceBandBodyFrame`）：T1 的顶点在天球系，所有天体都必须
            // 换算 —— 改前只有真实皮肤的天体换，程序化天体于是在 12° 处与 T2/T3 不同一片
            // （跨带点积 −1.0，见 `SurfaceBandBodyFrameConsistencyTest`）。
            val skinFrame =
                SurfaceBandBodyFrame.bodyFrameFor(SurfaceBand.T1_SPHERE_PROXY, skyToBodyFrameOf())
                    ?: error("T1 球面代理必须换算到天体固定系：SurfaceBandBodyFrame 的判定被改坏了")
            val frameKey = "#body${quantizedSunDirectionKey(skinFrame.forward)}"
            val cacheKey =
                "${source.label}#$subdivision#${quantizedSunDirectionKey(sunDirectionBody)}$skinKey$viewKey$frameKey"
            val meshCache =
                planetProxyMeshes[cacheKey]
                    ?: run {
                        // 视觉档决定"最低带半径"和"顶点色怎么来"（`PlanetLanding`，阶段 L0）：
                        // 气巨 / 冰巨的球面必须是条带壳，不能沿用岩质的海陆顶点色。
                        val profile = source.profile
                        val body = source.body
                        // 取证行：球面代理是**另一条**底色路径（顶点色），它有没有拿到真实皮肤
                        // 只能靠这行区分。曾经 13° 有地貌、40° 变成一整颗绿球，
                        // 就是因为这条路径的 `useEarthSkin` 在这一档静默变成 false。
                        Log.i(
                            TAG_PORTHOLE_SPACE,
                            "PORTHOLE-SPACE: 球面代理建网格 天体=${source.label} 细分=$subdivision" +
                                " 真实皮肤=$useEarthSkin 表面类别=${source.surfaceKind}" +
                                " 大气=${body.hasAtmosphere} 气候=${body.climate}" +
                                // 接线证据（缺口 #10）：2026-11-22 起**所有天体**都换算到天体固定系，
                                // 改前这里对程序化天体是不换算的（与 T2/T3 差经度 180°）
                                " 体固系=已换算(${quantizedSunDirectionKey(skinFrame.forward)})" +
                                " 太阳方向=${sunDirectionBody.describe()}",
                        )
                        val meshData =
                            if (profile.displacementEnabled) {
                                SphereProxy.build(
                                    subdivision = subdivision,
                                    field =
                                        if (terrainReliefProvider == null) {
                                            TerrainHeightField.forBody(body)
                                        } else {
                                            TerrainHeightField.forBody(
                                                body,
                                                relief = terrainReliefProvider.invoke(source.label, body),
                                            )
                                        },
                                    body = body,
                                    sunDirection = sunDirectionBody,
                                    earthSkin = if (useEarthSkin) earthSkin else null,
                                    viewDirection = if (useEarthSkin) viewDirectionBody else DoubleVec3.ZERO,
                                    skinFrame = skinFrame,
                                )
                            } else {
                                SphereProxy.buildBandedShell(
                                    subdivision = subdivision,
                                    body = body,
                                    sunDirection = sunDirectionBody,
                                    kind = source.surfaceKind,
                                    skinFrame = skinFrame,
                                )
                            }
                        val resource =
                            runCatching {
                                    createSphereProxyResource(meshData, "PlanetProxy-${source.label}")
                                }
                                .onFailure { logLayerBuildFailure("行星球面代理", it) }
                                .getOrNull()
                                ?: run {
                                    // 真的去建了、建不出来 ⇒ 记失败（这条会转发给分级流水线降级）。
                                    // 与"锥外 / 门槛不到"的跳过严格区分，见 `failedTierPlan` 的 KDoc。
                                    buildFailures[drawnTierIdOf(sky)] =
                                        if (placement.physicalHalfAngleDegrees <
                                            SurfaceBandSpec.T0_T1_BOUNDARY_DEG
                                        ) {
                                            RenderTier.LOW
                                        } else {
                                            RenderTier.PROXY
                                        }
                                    return@forEach
                                }
                        // 代理网格按天体名 + 细分 + 光照方向缓存，跨"离开 / 重进这个行星系"复用；
                        // 而 `clearPlanetSphereProxies()` 会把实体摘下去（之后可能被 GC 掉）。
                        // 不钉成全局资源的话，平台会连带把这份网格关掉 ⇒ 再进 T1 时
                        // `ModelEntity` 抛 closed MeshResource（与 BUG-0112 同一个机制）
                        PlanetProxyMeshCache(subdivision, persistSharedResource(resource, "行星球面代理网格"))
                            .also {
                                planetProxyMeshes[cacheKey] = it
                            }
                    }
            active += sky.label
            // 球面代理的实际档位：≥ 12° 是 `PROXY`（T1 真球面），2°–12° 是 `LOW`（低模球）。
            // 判据用**物理**半角（`placement.physicalHalfAngleDegrees`）—— 与分级判据同一把尺子。
            drawnTiers[drawnTierIdOf(sky)] =
                if (placement.physicalHalfAngleDegrees < SurfaceBandSpec.T0_T1_BOUNDARY_DEG) {
                    RenderTier.LOW
                } else {
                    RenderTier.PROXY
                }

            val distanceM = placement.renderDistanceM
            val radiusM = placement.renderRadiusM
            // 行星代理挂在**天球根**下，而天球根跟着眼睛走（`followEye`），
            // 所以 `distanceM` 本来就是**眼睛到球心**，日志不要再做二次换算。
            val eyeDistanceM = distanceM
            // **天球方向必须先乘天球姿态**：代理是"每个天体一个实体"，位置不会因为
            // 实体自身的四元数而改变。旧实现直接把天球方向当房间方向写进 Transform，
            // 于是转向时球停在原方位、只有地表跟着姿态自转（2026-11-03 用户报告）。
            val local = SkyFrameGeometry.localPositionM(dir, effectiveSkyRotation ?: FlightQuat.IDENTITY, distanceM)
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
                val entity = rig.planetProxies[sky.label] ?: return@forEach
                entity.components[TransformComponent::class.java]?.apply {
                    setPosition(local.toVector3())
                    setScaleVector(Vector3(radiusM.toFloat(), radiusM.toFloat(), radiusM.toFloat()))
                }
                setEntityVisible(entity, true)
                // 满强度目标：新出现的代理从 0 淡入、已在画的保持 1（斜坡自身是幂等的）
                applyPlanetProxyFade(sky.label, targetAlpha = 1f, deltaSeconds = frameDeltaSeconds)
                placePlanetRingProxy(rig, source, sunDirectionBody, local, radiusM)
            }
        }
        // 隐藏本帧未激活的代理：世界级一份，"还有没有任一扇窗的锥里有它"用 label 判
        worldRigs.forEach { rig ->
            rig.planetProxies.forEach { (label, entity) ->
                val stillSeen = gazeInside.any { it.startsWith("$label@") }
                if (!stillSeen) {
                    // 离开注视锥 = 这扇窗根本看不到它，没有"淡出"可看：斜坡直接归零，
                    // 免得下次进锥从"上一轮残留的中间 alpha"起步（会闪一下半透明）。
                    snapPlanetProxyFade(label)
                    setEntityVisible(entity, false)
                }
            }
            // 星环跟着行星走：行星离开注视锥时环也必须一起藏起来，否则只剩一圈孤环。
            rig.planetRings.forEach { (label, entity) ->
                val stillSeen = gazeInside.any { it.startsWith("$label@") }
                if (!stillSeen) setEntityVisible(entity, false)
            }
            // 天球圆面同理：不在本帧 `discLabels` 里的一律收起（不摘除 —— 再进锥只改可见性）。
            rig.planetDiscs.forEach { (label, disc) ->
                if (label !in discLabels) disc.setVisible(false)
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
        return PlanetProxyDrawResult(
            labels = active,
            tiersById = drawnTiers,
            failuresById = buildFailures,
        )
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
     * ## 锥要按天体角径放大（BUG-0147）
     *
     * 判据是 `angle < 30° + 天体半角`，不是 `angle < 30°`：锥回答的是"这扇窗看不看得见它"，
     * 而天体张开自己的角半径 —— 一颗 30° 的天体球心偏出窗轴 40°，`40° − 30° = 10°`
     * 仍落在窗内（半视场约 27.5°）。旧判据把它算成"看不见"并退回 impostor 贴片，
     * 实测饱和度从 0.224 掉到 0.102、角向亮度标准差从 33 掉到 11（一张只有径向剖面的圆盘）。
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
        val skyToStage = effectiveSkyRotation ?: FlightQuat.IDENTITY
        val stageDirection = SkyFrameGeometry.stageDirection(sky.direction, skyToStage)
        // 窗外方向 = 窗法线反向（`WindowViewport.normalAxis` 指向房间内侧，见其注释）
        val outward = Vec3(-viewport.normalAxis.x.toFloat(), -viewport.normalAxis.y.toFloat(), -viewport.normalAxis.z.toFloat())
        val membership =
            gazeMemberships.getOrPut(gazeKey(sky.label, rigIndex)) { GazeConeMembership() }
        val angle = GazeConeLod.angleRadOf(outward.toDoubleVec3(), stageDirection.toDoubleVec3())
        // 锥按天体自己的角径放大：占满窗口的天体即使球心偏出窗轴 40° 也还在窗里，
        // 判成"锥外"就会退回只有径向剖面的 impostor 贴片（BUG-0147 实测）。
        val bodyHalfAngleRad = Math.toRadians(sky.halfAngleDegrees.toDouble())
        return membership.update(angle, bodyHalfAngleRad, System.nanoTime() * NANOS_TO_SECONDS)
    }

    /** 注视锥成员资格的 key：`行星 label@窗序号`（两个维度都必须进 key，否则多窗会互相覆盖）。 */
    private fun gazeKey(label: String, rigIndex: Int): String = "$label@$rigIndex"

    /**
     * 这颗天体的中心方向离**最近的窗法线**还差多少度（取所有窗里最小的那个）。
     *
     * 只给 [logDiscSkip] 的"锥外"归因用：锥外有两种完全不同的成因 ——
     * 天体在窗外侧但偏得太多（框不进窗），或这扇窗根本没朝那边（摆位问题）。
     * 读数里带上这个角就能区分，不用靠截图猜。
     *
     * @return 最小夹角（度）；没有窗时返回 [Double.MAX_VALUE]
     */
    private fun minWindowNormalAngleDeg(sky: SkyBody): Double {
        val skyToStage = effectiveSkyRotation ?: FlightQuat.IDENTITY
        val stageDirection = SkyFrameGeometry.stageDirection(sky.direction, skyToStage)
        var best = Double.MAX_VALUE
        skyRigs.forEach { rig ->
            val viewport = rig.viewport ?: return@forEach
            // 窗外 = −法线（`WindowViewport.normalAxis` 朝房间内）
            val outward =
                DoubleVec3(
                    -viewport.normalAxis.x.toDouble(),
                    -viewport.normalAxis.y.toDouble(),
                    -viewport.normalAxis.z.toDouble(),
                )
            val angle =
                GazeConeLod.angleRadOf(outward, stageDirection.toDoubleVec3()) * 180.0 / PI
            if (angle < best) best = angle
        }
        return best
    }

    /**
     * 推进某个天体球面代理的**跨带淡化**，并把结果写进它的材质。
     *
     * 只做三件事：推进斜坡 → 写 `setOpacity` → 淡到 0 时收起实体。
     * 位置 / 缩放由调用方在别处写，本方法不碰变换。
     *
     * @param label 天体 label（与 `SkyBody.label`、`planetProxies` 同一套 key）
     * @param targetAlpha 目标透明度：1 = 这层该满强度显示，0 = 正在被别的层取代
     * @param deltaSeconds 本帧步长（秒，已由 [planetProxyFadeDeltaSeconds] 取过时钟）
     */
    private fun applyPlanetProxyFade(label: String, targetAlpha: Float, deltaSeconds: Float) {
        val state = planetProxyFades.getOrPut(label) { ProxyFadeState() }
        state.fade.aimAt(targetAlpha)
        val alpha = state.fade.advance(deltaSeconds)
        // 换向时打一行（`BAND-FADE`）：取证用 —— 它证明"接管这一刻触发的是斜坡，不是硬切"。
        // 只在目标值变化时打，60 Hz 下不刷屏。
        if (state.announcedTarget != targetAlpha) {
            state.announcedTarget = targetAlpha
            Log.i(
                TAG_PORTHOLE_SPACE,
                "BAND-FADE: $label 球面代理 目标=${if (targetAlpha > 0f) "淡入" else "淡出"}" +
                    " 起点=${"%.2f".format(alpha)} 斜坡=${CrossBandFade.DEFAULT_RAMP_SECONDS}s",
            )
            state.announcedSettled = false
        }
        // 到达目标时再打一行：证明斜坡**真的走完了**（0 → 1），而不是卡在中途。
        // 中途卡住是"斜坡被重置"的典型症状（实体每帧重建会把 alpha 拍回 0）。
        if (state.fade.isSettled && !state.announcedSettled) {
            state.announcedSettled = true
            Log.i(TAG_PORTHOLE_SPACE, "BAND-FADE: $label 球面代理 到达 alpha=${"%.2f".format(alpha)}")
        }
        val rig = worldRigs.firstOrNull() ?: return
        val entity = rig.planetProxies[label] ?: return
        val material = rig.planetProxyMaterials[label] ?: return
        // 只在真的变了才写材质：斜坡停住之后每帧仍会调到这里（调用方无条件调），
        // 而 `setOpacity` 是一次平台侧写入，60 Hz × N 颗天体不值得重复。
        if (abs(alpha - state.writtenAlpha) >= FADE_WRITE_EPSILON) {
            runCatching { material.setOpacity(alpha) }
            state.writtenAlpha = alpha
        }
        // 淡出到头：收起实体（不摘除、不关材质 —— 下一次进带只用改 alpha，不重建）
        if (!state.fade.isVisible && targetAlpha <= 0f) {
            setEntityVisible(entity, false)
        }
    }

    /**
     * 把某个天体的代理淡化**直接归零**（没有过渡）。
     *
     * 用在"这一层根本看不见"的场合：离开注视锥、清空场景、撤贴地所有权。
     * 那些时刻画一帧半透明只会露出底下的星空。
     */
    private fun snapPlanetProxyFade(label: String) {
        val state = planetProxyFades[label] ?: return
        state.fade.snapTo(0f)
        state.writtenAlpha = -1f
        worldRigs.firstOrNull()?.planetProxyMaterials?.get(label)?.let { material ->
            runCatching { material.setOpacity(0f) }
        }
    }

    /**
     * 本帧的淡化步长（秒），并把时钟推进到这一刻。
     *
     * 首帧（还没有基准时刻）返回 0：`CrossBandFade` 的 alpha 初值是 0，
     * 首帧就走一步会让"刚建出来的代理"带着一个非零 alpha 出现。
     */
    private fun planetProxyFadeDeltaSeconds(): Float {
        val now = System.nanoTime()
        val previous = lastPlanetProxyFadeNanos
        lastPlanetProxyFadeNanos = now
        if (previous == 0L) return 0f
        return ((now - previous) * NANOS_TO_SECONDS).toFloat()
    }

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
            // 重建必须留下痕迹：它是一次"实体换掉"的事件，排查淡入淡出异常时要能看到。
            Log.i(
                TAG_PORTHOLE_SPACE,
                "BAND-FADE: $label 球面代理 重建 细分=${rig.planetProxySubdivisions[label]}→$subdivision" +
                    "（斜坡沿用当前 alpha=${"%.2f".format(planetProxyFades[label]?.fade?.alpha ?: 0f)}）",
            )
            runCatching { rig.skyAnchor.removeChild(existing) }
            rig.rotatingEntities.remove(existing)
            rig.planetProxies.remove(label)
            rig.planetProxyMaterials.remove(label)
        }
        // 材质与实体一起建：跨带淡化每帧要写 setOpacity，留一份引用比每帧从 ECS 里取便宜
        val material =
            runCatching { createSphereProxyMaterial() }
                .onFailure { logLayerBuildFailure("行星球面代理材质", it) }
                .getOrNull()
                ?: return
        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = material)
                        .apply { setName("PlanetProxy-$label") }
                }
                .onFailure {
                    // 实体建失败：材质由本方法建，也要由本方法关（否则漏一份材质）
                    runCatching { material.close() }
                    logLayerBuildFailure("行星球面代理实体", it)
                }
                .getOrNull()
                ?: return
        rig.skyAnchor.addChild(entity)
        rig.rotatingEntities += entity
        // 新建的代理必须**立刻**套上当前天球姿态：它的地表纹理在实体局部坐标里，
        // 四元数不写的话会停在"天球 = Stage"的旧朝向上，转一次头才突然对齐。
        skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
        rig.planetProxies[label] = entity
        rig.planetProxyMaterials[label] = material
        rig.planetProxySubdivisions[label] = subdivision
        // 新材质的 opacity 初值是 1（不透明）：必须**在挂上之前**就写成"这一帧该有的 alpha"，
        // 否则建出来的那一帧会闪一下满强度。
        //
        // 写什么值由"是不是换档重建"决定：
        // - 换档重建（细分 4↔5，飞近时每跨一档发生一次）：**沿用斜坡当前值**。拍回 0 会让
        //   天体在逼近途中突然变半透明再淡回来（一次可见的暗闪），而斜坡本身还在正确推进；
        // - 第一次建（这个天体还没淡过）：斜坡值本来就是 0，新实体就该从 0 淡入。
        val state = planetProxyFades.getOrPut(label) { ProxyFadeState() }
        runCatching { material.setOpacity(state.fade.alpha) }
        state.writtenAlpha = state.fade.alpha
    }

    /**
     * 保证该行星的星环代理实体存在（阶段 2.4，世界级一份）。
     *
     * 环套在行星赤道面、与球面代理共用位置 / 缩放 / 天球姿态，所以这里**只建实体**，
     * Transform 由 [updatePlanetSphereProxies] 每帧写（与球面代理同一个 `local` / `radiusM`）。
     * 材质是 `createRingMaterial()`（透明混合），与球面代理的 OPAQUE 分开：环是半透明尘层，
     * 覆盖率烘在顶点 alpha 里。
     *
     * @param rig 目标窗（世界级，只建一份）
     * @param label 行星名（与 [SkyBody.label] 一致）
     * @param mesh 已缓存的星环网格（行星半径单位）
     */
    private fun ensurePlanetRingEntity(rig: SkyRig, label: String, mesh: MeshResource) {
        if (rig.planetRings[label] != null) return
        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = createRingMaterial())
                        .apply { setName("PlanetRing-$label") }
                }
                .onFailure { logLayerBuildFailure("行星星环代理实体", it) }
                .getOrNull()
                ?: return
        rig.skyAnchor.addChild(entity)
        rig.rotatingEntities += entity
        // 与球面代理同一条要求：新建的环必须立刻套上当前天球姿态，环面法线才对得上
        // 行星自转轴（否则第一帧停在旧朝向上，转一次头才突然对齐）。
        skyRotation?.let { applyRotation(entity, it.toSdkQuat()) }
        rig.planetRings[label] = entity
    }

    /**
     * 保证该天体有一块**天球圆面**（ADR-0026 Phase B，世界级一份，幂等）。
     *
     * ## 建件顺序：先摆位，再建件
     *
     * `show()` 结束时用上一次存下的摆放量写 42 个端口；实体还不存在 / 摆放量为空时它会
     * 放弃并把实体拆掉（2026-11-16 在 T2 上踩过一次）。所以这里先调 [PlanetSurfaceShaderSurface.placeDisc]
     * 把中心方向 / 基 / 半径填上，再 `show`。
     *
     * ## 模拟器 / 真机两套着色器
     *
     * 与 T2 同一条规定（`gpu-dual-path.mdc`）：模拟器只能用 Lite 版（真机版会把渲染线程冻住，
     * KB C73）。选档**只在这一处**。
     *
     * @return `null` = 建不出来（网格 / 材质失败）；调用方必须退回球面代理 / impostor
     */
    private fun ensureSkyDisc(
        label: String,
        recipe: PlanetSurfaceRecipe,
        directionUnit: Vector3,
        radiusM: Double,
        distanceM: Double,
        eyeM: Vector3,
    ): PlanetSurfaceShaderSurface? {
        val rig = worldRigs.firstOrNull()
        if (rig == null) {
            logDiscSkip(label, "宇宙世界根未建")
            return null
        }
        // 建过又塌了（世界重建 / 资源池拒绝）：当没有，按新建处理
        rig.planetDiscs[label]?.let { existing ->
            if (existing.isBuilt) return existing
            existing.close()
            rig.planetDiscs.remove(label)
        }
        val materialPath =
            if (EmulatorRuntime.isEmulator()) {
                PlanetSurfaceShaderSurface.MATERIAL_PATH_LITE
            } else {
                PlanetSurfaceShaderSurface.MATERIAL_PATH
            }
        val created =
            PlanetSurfaceShaderSurface(
                content = content,
                // 挂**世界根**（不跟天球姿态转）：圆面的参数与实体变换都按 Stage 位姿算
                universeWorld = { rig.world },
                materialPath = materialPath,
                    demTextureProvider = demTextureProvider,
                    albedoTextureProvider = albedoTextureProvider,
                    carrier = SurfaceCarrier.SKY_DISC,
                entityName = SKY_DISC_ENTITY_PREFIX + label,
            )
        // 先摆位再建件（见方法头注释）
        if (!created.placeDisc(directionUnit, radiusM, distanceM, eyeM) || !created.show(recipe)) {
            created.close()
            Log.w(TAG_PORTHOLE_SPACE, "SURFACE-DISC: 圆面建件失败 天体=$label，本帧退回球面代理")
            return null
        }
        created.setVisible(true)
        // 光晕开关在"建件之前"被关过：新圆面也要守住这个状态（否则下一次进锥又亮回来）
        if (!skyDiscHaloEnabled) created.setLimbHaloEnabled(false)
        rig.planetDiscs[label] = created
        // 接管成功后清掉"未接管"的原因记录：下一次真的退回时还要能看见那一行
        discSkipReasons.remove(label)
        Log.i(
            TAG_PORTHOLE_SPACE,
            "SURFACE-DISC: 圆面已接管 天体=$label 着色器=${if (materialPath.endsWith("LiteMaterial")) "模拟器版" else "真机版"}" +
                " 渲染半角=${"%.2f".format(asin((radiusM / distanceM).coerceIn(0.0, 1.0)) * 180.0 / PI)}°" +
                " 足迹=${"%.0f".format(recipe.texelGroundM)} m" +
                // 云 / 大气是"外部视角云很差"这一现象的第一组自变量：没有这两项就没法归因
                " 云量=${"%.2f".format(recipe.cloudCoverage)} 大气=${recipe.hasAtmosphere}",
        )
        return created
    }

    /**
     * 为**天球圆面**构造一份 `planetSurface.glsl` 参数（逐天体，逐帧变的部分只有方向与距离）。
     *
     * ## 用哪一版「天体固定系」
     *
     * 圆面与球面代理必须画**同一颗星**，而球面代理的顶点色也是"先换到天体固定系再采样"
     * （`SphereProxy.vertexColorAt` 的 `skinFrame`）。判定只有一份：
     * [SurfaceBandBodyFrame.bodyFrameFor] —— 与天体身份、是否真实皮肤**无关**。
     * 着色器里的 lat/lon、噪声、云场全部读 `toBodyX/Y/Z` 换出来的方向，
     * 所以这里与 T1 / T2 / T3 必须用同一把尺子（审查 §3.1：改前这里按
     * `useEarthSkin` 分叉，程序化天体跨 12° 时地貌换一片）。
     *
     * | 档 | `toBodyX/Y/Z` | `sunDirectionBody` |
     * | --- | --- | --- |
     * | T0 圆面 | 天体固定系三轴乘天球姿态（`skyToStage`） | 同一系（`frame.toBody(太阳)`） |
     *
     * ## 为什么半径 / 眼距用**物理**米（BUG-0165）
     *
     * 着色器里的大气标高（8 km）、云壳半径（6–12 km）、DEM 高程都是**物理**量，求交必须
     * 用同一套物理米；用渲染米（压缩后 217 m 半径 / 900 m 视距）会让大气厚度变成半径的
     * 37 倍 ⇒ 整颗行星被判成"泡在大气最底层"，`debug 0` 全黑。
     *
     * 剪影不会因此偏移：球面求交只看 `sinθ = R/d`，两种单位下是同一个值；圆面实体自己的
     * 位置与缩放仍走渲染米（`placeDisc`），栅格化边界与着色器射线命中同一条剪影。
     *
     * @param placement 该天体的渲染位姿（角径 = 物理 θ）
     * @param sunDirectionSky 指向主星的方向（**天球系**单位向量）
     * @param skyToStage 天球姿态（飞行姿态）
     * @return `null` = 这类天体没有逐像素地表（当前只有恒星 / 黑洞，不会走到这里）
     */
    private fun skyDiscRecipeOf(
        source: ProxyBodySource,
        sky: SkyBody,
        placement: CelestialRenderPlacement,
        sunDirectionSky: DoubleVec3,
        skyToStage: FlightQuat,
        windowHalfWidthM: Double,
        windowPlaneDistanceM: Double,
    ): PlanetSurfaceRecipe? {
        if (!(placement.renderRadiusM > 0.0) || !(placement.renderDistanceM > placement.renderRadiusM)) {
            return null
        }
        val body = source.body
        val relief =
            terrainReliefProvider?.invoke(source.label, body)
        val request =
            PlanetSurfaceView.shaderRequest(
                kind = source.surfaceKind,
                body = body,
                // 先随便给一个方向，下面按"地表用哪个系"统一覆盖
                sunDirectionBody = sunDirectionSky,
                relief = relief,
            )
        // 跨带统一映射（`SurfaceBandBodyFrame`）：T0 圆面的方向在天球系，必须换算到天体固定系。
        // 判据只看档，不看天体身份 / 是否真实皮肤 —— 改前这里按 `useEarthSkin` 分叉。
        val bodyFrame =
            SurfaceBandBodyFrame.bodyFrameFor(SurfaceBand.T0_IMPOSTOR, skyToBodyFrameOf())
                ?: error("T0 圆面必须换算到天体固定系：SurfaceBandBodyFrame 的判定被改坏了")
        val toBodyX: DoubleVec3
        val toBodyY: DoubleVec3
        val toBodyZ: DoubleVec3
        val sunDirectionBody: DoubleVec3
        run {
            val sun = sunDirectionSky.normalized()
            toBodyX = skyDirectionToStage(bodyFrame.right, skyToStage)
            toBodyY = skyDirectionToStage(bodyFrame.up, skyToStage)
            toBodyZ = skyDirectionToStage(bodyFrame.forward, skyToStage)
            sunDirectionBody = bodyFrame.toBody(sun)
        }
        // 圆面中心方向（Stage）：天球方向乘天球姿态后归一化
        val centerStage = skyDirectionToStage(sky.direction.toDoubleVec3(), skyToStage)
        val centerLength = centerStage.length()
        if (!(centerLength > 0.0) || !centerLength.isFinite()) return null
        val centerUnit =
            DoubleVec3(centerStage.x / centerLength, centerStage.y / centerLength, centerStage.z / centerLength)
        // 平面圆半径（渲染米）由 `placeDisc` 自己按同一个 `R/cosθ` 算，这里不需要
        val sinHalf = (placement.renderRadiusM / placement.renderDistanceM).coerceIn(0.0, 1.0)
        val cosHalf = sqrt(1.0 - sinHalf * sinHalf)
        if (!(cosHalf > 1e-6)) return null
        // 像素足迹必须用**物理**米：着色器的带限拿它和 85 m / 26 km 这些**物理**波长比，
        // 用渲染米（压缩后小两三个数量级）会把所有频带都留着 → 逐像素噪点。
        // 距离由 `sinθ = R/d` 反解（θ 取物理半角，壳深钳制前的值）。
        val physicalRadiusM = source.body.radiusM
        val physicalAngleRad =
            (placement.physicalHalfAngleDegrees * PI / 180.0).coerceIn(1e-4, 1.5533)
        val physicalDistanceM = physicalRadiusM / sin(physicalAngleRad).coerceAtLeast(1e-6)
        // 像素足迹用**窗自己的几何**：窗半宽 × 2、眼到窗面距离、基础纹素宽。
        // 以前这里拿"天体平面直径"当窗宽、拿"眼到球心"当窗距，算出的足迹比真值大
        // 三四个数量级（13.98° 时报 77.8 km/px），云与地形的细节频带被整片裁掉 ——
        // 这正是"外部视角云效果很差"的直接原因之一。
        val footprintM =
            PlanetSurfaceRecipe.footprintM(
                groundDistanceM = (physicalDistanceM - physicalRadiusM).coerceAtLeast(1.0),
                windowWidthM = (windowHalfWidthM * 2.0).coerceAtLeast(1e-3),
                windowDistanceM = windowPlaneDistanceM,
                widthPx = SKY_DISC_WINDOW_WIDTH_PX,
                incidenceCos = 1.0,
            )
        return request
            .recipeOf(
                centerDirectionUnit = centerUnit,
                // 求交用**物理**米：大气标高 8 km、云壳 6–12 km 都是物理量。
                // 用渲染米（压缩后 217 m 半径 / 900 m 视距）时，8 km 标高相对半径是 37 倍，
                // 整颗行星被当成"泡在大气最底层" ⇒ debug 0 全黑、debug 10 才有底色（实测）。
                // 截影仍然与栅格化的圆面重合：`sinθ = R/d` 在两种单位下都是同一个值。
                eyeDistanceM = physicalDistanceM,
                texelGroundM = footprintM,
            )
            .copy(
                toBodyX = toBodyX,
                toBodyY = toBodyY,
                toBodyZ = toBodyZ,
                sunDirectionBody = sunDirectionBody,
                radiusM = physicalRadiusM,
            )
    }

    /**
     * 摆一颗行星的星环代理（幂等；没有环系统的天体直接返回）。
     *
     * 环套在行星赤道面上，与球面代理同一位置、同一 `radiusM` 缩放、同一份天球姿态旋转
     * （[ensurePlanetRingEntity] 里进 `rotatingEntities`）。网格单位是行星半径倍数，
     * 所以环内缘 1.24 R 自然落在球面之外。
     *
     * 抽成函数是因为**两条渲染路径**（球面代理 / 天球圆面）都要摆它，而环本身与
     * "行星表面怎么画"无关 —— 圆面接管时环不能跟着消失。
     *
     * @param local 天体中心在该根局部系里的位置（米；天球根 = 天球姿态已乘）
     * @param radiusM 渲染半径（米），环网格以行星半径为单位
     */
    private fun placePlanetRingProxy(
        rig: SkyRig,
        source: ProxyBodySource,
        sunDirectionBody: DoubleVec3,
        local: Vec3,
        radiusM: Double,
    ) {
        PlanetRings.ringSystemOf(source.label, source.body.seed)?.let { ringSystem ->
            val ringMesh =
                planetRingMeshes.getOrPut("${source.label}#${quantizedSunDirectionKey(sunDirectionBody)}") {
                    val built = RingProxy.build(ringSystem, sunDirectionBody)
                    persistSharedResource(
                        createRingResource(built, "PlanetRing-${source.label}"),
                        "行星星环代理网格",
                    )
                }
            ensurePlanetRingEntity(rig, source.label, ringMesh)
            rig.planetRings[source.label]?.let { ringEntity ->
                ringEntity.components[TransformComponent::class.java]?.apply {
                    setPosition(local.toVector3())
                    setScaleVector(Vector3(radiusM.toFloat(), radiusM.toFloat(), radiusM.toFloat()))
                }
                setEntityVisible(ringEntity, true)
            }
        }
    }

    /** 摘掉所有行星球面代理实体（不关网格缓存，下一次进 T1 还要用）。 */
    private fun clearPlanetSphereProxies() {        worldRigs.forEach { rig ->
            rig.planetProxies.values.forEach { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                rig.rotatingEntities.remove(entity)
            }
            rig.planetProxies.clear()
            rig.planetProxySubdivisions.clear()
            rig.planetProxyMaterials.clear()
            rig.planetRings.values.forEach { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                rig.rotatingEntities.remove(entity)
            }
            rig.planetRings.clear()
            // 天球圆面：关掉整件（材质是每颗天体一份，比网格更贵），引用一起丢
            rig.planetDiscs.values.forEach { disc ->
                runCatching { disc.close() }
            }
            rig.planetDiscs.clear()
        }
        // 清空实体后集合必须归零，否则下一次激活的"变化沿"判定会漏掉
        lastActivePlanetProxyLabels = emptySet()
        // 斜坡状态跟着实体一起丢弃：新实体由 `ensurePlanetProxyEntity` 从 0 起淡入
        planetProxyFades.clear()
        // "未接管"的原因也一起丢弃：换天体 / 换房间后要能重新打第一行
        discSkipReasons.clear()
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
     * @param bodyLabel 天体标签（换天体时作废在途任务与旧贴图）
     * @param shader 这一天体的 **GPU 版参数**（`appearance` + `body` + 高程振幅）；
     *   `null` = 这类天体没有 GPU 版（恒星 / 黑洞），一律走 CPU 光栅。
     *   逐窗量（中心方向 / 眼距 / 足迹）由本类补上，见 [PlanetSurfaceShaderRequest]
     * @return 本次是否真的上传了一帧新图像（走 GPU 时恒为 `false`：那一侧没有贴图）
     */
    fun showSurfaceView(
        painter: SurfaceViewPainter,
        bodyLabel: String,
        shader: PlanetSurfaceShaderRequest? = null,
    ): Boolean {
        // 一扇窗的 rig 都没有（房间刚重建、窗还挂在"悬浮"位置没收回墙上）时**什么都不做**。
        //
        // 判据必须在这里拦：下面 T2 接管门是"每一扇该画的窗都就绪"才宣布接管，
        // 而 `skyRigs` 为空时那个 `all {}` 是**空真** —— 会立刻宣布"T2 已接管"，
        // 于是球面代理被跳过、中心天体远场层被收起，窗外却在画一块**根本不存在的窗面**
        // （2026-11-30 实测：重启后窗挂在"悬浮"位，`surface gpu status` 报
        // `T2=激活 画=6 接管=BH-Test A`，而 `surfaceBandStatusText()` 因 `skyRigs` 为空返回 null）。
        if (skyRigs.isEmpty()) return false
        surfaceViewActive = true
        // 换天体：在途分片画的是**上一个天体**的地表，拼起来会是两个天体的像素混在一张图里，
        // 所以整体丢弃（不是逐扇判断 —— 同一帧里所有窗看的都是同一个天体）。
        // 同时把贴图槽标脏：旧图不能删（关来关去会把渲染池切碎，KB C30），但**绝不能显示**，
        // 否则第二颗行星进带的首帧会闪一下上一颗的地表（BUG-0070）。
        if (surfaceTextureBodyLabel != bodyLabel) {
            surfaceRenderTasks.clear()
            surfaceTextureBodyLabel = bodyLabel
            skyRigs.forEach { rig -> rig.surface?.slot?.markStale() }
            // 上一颗天体的 T2 接管必须立刻失效：新天体的球面代理要能继续按真实角径长大
            surfaceViewBodyLabel = null
            // 交接门的"连续确认"是新天体的重新开始：旧天体攒的帧数不能算在新天体头上
            t2TakeoverGate.reset()
            lastT2TakeoverReadout = null
            // 夜面读数也是逐天体的（换天体 = 换主星方向），留着会给出错误的"夜面"归因
            sunElevationCosByWindow.clear()
        }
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
        val skyToStage = effectiveSkyRotation ?: FlightQuat.IDENTITY
        val eyeStageM = DoubleVec3(eyeWorldM.x.toDouble(), eyeWorldM.y.toDouble(), eyeWorldM.z.toDouble())
        var rasterizedWindows = 0
        var throttledPeripheralWindows = 0
        var dormantSkippedWindows = 0
        // ---- 阶段 A：逐窗判定，把"这一帧该画"的窗收集起来，但**先不画** ----
        //
        // 为什么要分两阶段（2026-11-10，BUG-0065）：原先在 `forEach` 里边判边画，
        // 于是"一帧画几扇"完全由判据决定 —— 3 扇窗同时到点就一帧付 3 份光栅化
        // （实测 567–1008 ms），帧率随之塌到 0.8 Hz。而帧率一塌，时间判据下一帧又全部满足。
        // 现在把"要不要画"与"这一帧画得动几扇"拆成两件事：判据决定候选，帧预算决定配额。
        val pending = ArrayList<PendingSurfaceRaster>(skyRigs.size)
        // 本帧有没有哪一扇窗走的是 GPU 窗面（`ShaderGraphMaterial`）。淡化逻辑要用它决定
        // "要不要让 CPU 四边形也参与" —— GPU 那条路拿不到可变 alpha（见 `surfaceViewFade` 注释）。
        var gpuSurfaceDrawnThisFrame = false
        skyRigs.forEach { rig ->
            val viewport = rig.viewport ?: return@forEach
            // ---- GPU 优先：这一扇窗这一帧整块交给着色器，看起来就是窗外地表 ----
            //
            // 判据在 `useShaderSurface` 里（足迹 ≥ 64 m、眼睛在球外、材质真的能加载）。
            // 任何一条不成立就往下走 CPU 光栅 —— 两条路是**同一帧**的互斥分支，
            // 不会出现"GPU 画一层、CPU 再叠一层"。
            if (shader != null &&
                productShaderSurfaceEnabled &&
                useShaderSurface(rig, viewport, shader, painter, refresh, skyToStage, eyeStageM)
            ) {
                // CPU 四边形必须收起来：它的贴图是上一颗天体 / 更远距离的，留着会在 GPU 画面上闪
                rig.surface?.let { entry -> setEntityVisible(entry.entity, false) }
                gpuSurfaceDrawnThisFrame = true
                // 逐窗登记"这块窗的 GPU 窗面已经在画"：T2 接管判据按窗读它
                // （旧判据 `surface?.slot?.hasTexture ?: true` 把"没有 CPU 四边形"当成就绪，
                // 于是 GPU 首帧就宣布接管 ⇒ 见 BUG-0157 的根因 D）
                gpuSurfaceWindowIds += rig.windowId
                return@forEach
            }
            // 这一扇窗这一帧走 CPU：它的 GPU 窗面必须收起，且不再算"GPU 已就绪"
            gpuSurfaceWindowIds -= rig.windowId
            rig.shaderSurface?.setVisible(false)
            val entry = ensureSurfaceWindowEntry(rig, mesh, viewport) ?: return@forEach
            // 窗被拉大 / 缩小 / 拖动 / 换墙后，四边形必须跟着走 —— 否则窗内边缘会露出一圈星空
            // （`updateUniverseViewport` 只改数据，实体变换要在这里收敛）。
            applySurfaceWindowTransform(entry, rig, viewport)
            // **贴图就绪之前不许显示**（BUG-0070）：首次进带时 `TextureResource.create` 走
            // 后台路径（实测 800–919 ms），四边形若先可见，玩家看到的是一块没有贴图的方块，
            // 或者上一颗天体的地表（槽里还留着那张图）。`hasTexture` 已经把"图属于这一颗"算进来。
            setEntityVisible(entry.entity, entry.slot.hasTexture)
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
                    // 在途分片也要丢：这扇窗看不见，继续占帧预算只会拖慢注视窗
                    surfaceRenderTasks.remove(rig.windowId)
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
            pending +=
                PendingSurfaceRaster(
                    windowId = rig.windowId,
                    peripheral = rig.peripheral,
                    entry = entry,
                    viewport = viewport,
                    hasTexture = entry.slot.hasTexture,
                    lastNanos = lastNanos,
                )
        }
        // 优先级：**还没图的最先**（否则窗面一直是空的）→ 注视窗优先（外周窗慢一点没人察觉）→ 最久未刷新优先
        // （否则某扇窗可能连着好几帧都被别的窗抢掉配额）。
        // `lastNanos == null`（从没画过）用 `Long.MIN_VALUE` 参与排序，与"最早"同义。
        if (pending.size > 1) {
            pending.sortWith(
                compareBy<PendingSurfaceRaster>(
                    { if (it.hasTexture) 1 else 0 },
                    { if (it.peripheral) 1 else 0 },
                    { it.lastNanos ?: Long.MIN_VALUE },
                ),
            )
        }
        // ---- 阶段 B：分片推进 ----
        //
        // 单扇成本 130–270 ms（模拟器）不是"要不要画"能解决的，必须把**一幅图**拆到多帧。
        // 做法：本帧的候选窗先确保各自有一个在途任务（几何冻结在任务里），
        // 然后按插入顺序推进，每帧最多推 SURFACE_VIEW_SLICE_COUNT 片或 25 ms（谁先到算谁），
        // **至少推一片**（否则时间预算在冷启动首帧会直接否决全部工作，窗面永远不出第一张图）。
        val budgetStartedNanos = System.nanoTime()
        var slicesThisFrame = 0
        // 1) 候选 → 在途任务。同窗已有任务且尺寸一致就复用（跨帧接着画），
        //    尺寸变了（窗被缩放）只可能是另一个窗面形状，旧缓冲拼不出正确图像，重建。
        pending.forEach { item ->
            val viewport = item.viewport
            val widthPx = SURFACE_VIEW_BASE_WIDTH_PX
            val heightPx =
                (widthPx * (viewport.halfHeightM / viewport.halfWidthM))
                    .toInt()
                    .coerceIn(SURFACE_VIEW_MIN_HEIGHT_PX, SURFACE_VIEW_MAX_HEIGHT_PX)
            val existing = surfaceRenderTasks[item.windowId]
            if (existing != null && existing.widthPx == widthPx && existing.heightPx == heightPx) {
                // 四边形可能被重建过（换天体 / 换材质），贴图槽以最新实例为准
                existing.entry = item.entry
            } else {
                // 窗面位姿换到**天球坐标**再光栅化：`painter.centerDirectionUnit` 是天球方向，
                // 两者必须在同一坐标系。留在 Stage 的话，"转向"根本不会改变射线与球心的夹角，
                // 整窗会永远糊满地表 —— 用户报的"天体在视角方位不动、无法飞离星球"。
                surfaceRenderTasks[item.windowId] =
                    SurfaceRenderTask(
                        windowId = item.windowId,
                        entry = item.entry,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        job =
                            SurfaceViewRasterizer.newJob(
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
                                // 天气演化时间：单调真时（与 `membership` 用同一口径）。
                                // 用 `nanoTime` 而不是游戏时钟 —— 气巨的风浪不随"暂停 / 存档"停摆，
                                // 它也不参与任何判定，只决定画面细节。
                                timeSeconds = System.nanoTime() * NANOS_TO_SECONDS,
                            ),
                    )
            }
        }
        // 2) 推进。完成的当场收尾（羽化）并上传，然后从在途表里摘掉。
        //    先快照成列表：`finish` 之后要 `remove`，直接在 values 上迭代再改 map 会抛并发修改。
        //    `deferredByBudget` = "本帧没轮到推进的任务数"，用列表下标算，避免 remove 后 size 变小算成负数。
        val taskSnapshot = surfaceRenderTasks.values.toList()
        var deferredByBudget = 0
        for (index in taskSnapshot.indices) {
            if (slicesThisFrame >= SURFACE_VIEW_SLICE_COUNT) {
                deferredByBudget = taskSnapshot.size - index
                break
            }
            if (slicesThisFrame > 0 &&
                System.nanoTime() - budgetStartedNanos >= SURFACE_VIEW_FRAME_BUDGET_NANOS
            ) {
                deferredByBudget = taskSnapshot.size - index
                break
            }
            val task = taskSnapshot[index]
            perfTrace("ST/t2Raster") { task.job.renderNextSlice() }
            slicesThisFrame++
            if (!task.job.isComplete) continue
            // 羽化必须等所有行齐了（要看上下邻居），所以它落在最后一片这一帧。
            val image = perfTrace("ST/t2Raster") { task.job.finish() }
            readout = image
            // 上传与光栅化分开记账：上传是一次 `TextureResource` 写入（**平台对象成本 800–919 ms**，
            // 见 `surfaceUploadExecutor`），光栅化是每纹素几十层噪声 —— 两者混在一个数里，修法完全不同。
            //
            // 上传走**后台线程**：主线程只准备位图（几十微秒）。同一扇窗在途时不重复提交
            // （`uploadInFlight`），否则慢帧下会堆出一串待建贴图，全部建完再一张张绑，画面反而更晚。
            if (task.entry.uploadInFlight) {
                // 上一张还在建：本帧保持上一帧的画面，不排队
            } else if (backgroundTextureUploadUsable) {
                uploaded = submitBackgroundUpload(task.entry, image) || uploaded
            } else if (perfTrace("ST/t2Upload") { task.entry.slot.upload(image) }) {
                uploaded = true
            }
            surfaceRasterNanosByWindow[task.windowId] = nowNanos
            surfaceRasterFrameByWindow[task.windowId] = frameIndex
            surfaceRasterCount++
            rasterizedWindows++
            surfaceRenderTasks.remove(task.windowId)
        }
        if (refresh) {
            lastSurfaceViewRasterNanos = nowNanos
            surfaceViewFirstFramePending = false
        }
        // T2 接管的判据 = **每一扇该画的窗**都已经有这一颗天体的内容，且连续确认够帧数。
        //
        // 为什么不能一进带就写：贴图要 800–919 ms 才建好，这期间窗面四边形是隐藏的。
        // 若此时就宣布"T2 已接管"，`updatePlanetSphereProxies` 会跳过这颗行星的球面代理，
        // 窗外会出现"一块黑 / 星空占位"的空窗（BUG-0070）。
        //
        // ## 为什么不能再写 `surface?.slot?.hasTexture ?: true`（BUG-0157 根因 D）
        //
        // 那个 `?: true` 把"这扇窗**还没有**四边形"读成"已就绪"：三扇窗里有一扇的贴图还没
        // 建出来、另两扇已就绪 ⇒ `all` 立刻为真 ⇒ 球面代理开始淡出（0.45 s）⇒ 那一扇窗背后
        // 什么都没有 ⇒ 玩家看到"黑屏一下"。现在改走 [T2TakeoverGate]：
        // 逐窗读"GPU 窗面在画 / CPU 贴图就绪 / 休眠窗不参与"，缺一扇就继续让代理画。
        val contentStates =
            skyRigs.map { rig ->
                WindowContentState(
                    windowId = rig.windowId,
                    // 没有窗面位姿的窗（被拆掉 / 还没布局）与休眠窗一样不参与判据
                    dormant = rig.dormant || rig.viewport == null,
                    gpuSurfaceAlive = rig.windowId in gpuSurfaceWindowIds,
                    cpuTextureReady = rig.surface?.slot?.hasTexture == true,
                )
            }
        val takeoverDecision = t2TakeoverGate.decide(contentStates)
        if (takeoverDecision.takenOver) {
            surfaceViewBodyLabel = bodyLabel
        } else if (takeoverDecision.released) {
            // 接管之后又有窗连续失去内容（GPU 窗面塌掉 / 贴图被作废）：必须把 T2 收回。
            // 不收回的话 `updatePlanetSphereProxies` 会一直跳过这颗天体的代理，
            // 而那一扇窗背后什么都没有 ⇒ 空窗（BUG-0157 根因 D 的镜像情形）。
            // 门自己已经把接管状态与确认帧数清零，这里只清 label。
            surfaceViewBodyLabel = null
        }
        logT2TakeoverIfChanged(takeoverDecision)
        // ---- 跨带淡化（2026-11-18）：CPU 窗面四边形的整体不透明度 ----
        //
        // 目标值只看"这一帧有没有一块贴图四边形真的在画"：图还没建好（800–919 ms）时
        // 四边形是隐藏的，此时推进斜坡等于把淡入白白走完，等图到了已经是满强度 —— 又变回硬切。
        //
        // GPU 窗面在画时**直接跳到满强度**（不回斜坡）：那条路没有可变 alpha，
        // 若此刻把 CPU 斜坡归零，等 GPU 降级回 CPU 时会从 0 淡入 —— 反而多出一次
        // "地表消失 0.45 s"的闪烁（比原来的硬切更糟）。
        val cpuQuadDrawn =
            skyRigs.any { rig ->
                val entry = rig.surface ?: return@any false
                entry.slot.hasTexture && isEntityVisible(entry.entity)
            }
        if (gpuSurfaceDrawnThisFrame) {
            surfaceViewFade.snapTo(1f)
        } else {
            surfaceViewFade.aimAt(if (cpuQuadDrawn) 1f else 0f)
        }
        val surfaceAlpha = surfaceViewFade.advance(surfaceFadeDeltaSeconds(nowNanos))
        // 换向时打一行（取证用）：证明"窗面从 0 淡进来"而不是整块闪现。
        val surfaceTarget = if (gpuSurfaceDrawnThisFrame || cpuQuadDrawn) 1f else 0f
        if (lastSurfaceFadeTarget != surfaceTarget) {
            lastSurfaceFadeTarget = surfaceTarget
            Log.i(
                TAG_PORTHOLE_SPACE,
                "BAND-FADE: T2 窗面 目标=${if (surfaceTarget > 0f) "淡入" else "淡出"}" +
                    " 起点=${"%.2f".format(surfaceAlpha)}" +
                    " 路径=${if (gpuSurfaceDrawnThisFrame) "GPU(无 alpha，直接满强度)" else "CPU(斜坡)"}",
            )
        }
        // `slot.setOpacity` 自己会跳过"没变"的写入，所以这里逐窗调是安全的
        skyRigs.forEach { rig -> rig.surface?.slot?.setOpacity(surfaceAlpha) }
        val latest = readout
        if (latest != null) {
            val text = latest.describe()
            if (text != lastSurfaceViewReadout) {
                lastSurfaceViewReadout = text
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "SURFACE-VIEW: 曲壳带窗面 $text 窗数=" +
                        "${skyRigs.count { it.surface != null }} 刷新=本帧 " +
                        "（本帧完成 $rasterizedWindows 扇、推 $slicesThisFrame 片、" +
                        "在途 ${surfaceRenderTasks.size} 扇、延后 $deferredByBudget 扇、" +
                        "外周节流省 $throttledPeripheralWindows 扇、" +
                        "休眠跳过 $dormantSkippedWindows 扇；" +
                        "全质量 ${SURFACE_VIEW_MIN_INTERVAL_MS}ms、外周 ${SURFACE_VIEW_PERIPHERAL_INTERVAL_MS}ms" +
                        " 或隔 ${SURFACE_VIEW_PERIPHERAL_FRAME_GAP - 1} 帧、" +
                        "帧预算 ${SURFACE_VIEW_FRAME_BUDGET_NANOS / 1_000_000}ms）",
                )
            }
        }
        return uploaded
    }

    /**
     * 把 T2 接管门的判定打进日志（**只在读数变化时**打一行）。
     *
     * ## 为什么必须有这行日志
     *
     * "窗外黑了一下"这类现象没有可回读的像素判据（空间层截图不可靠，KB C20），
     * 事后只能靠日志对账：是"内容没齐就让代理淡走"（等待窗），还是"确认帧数不够"
     * （首帧还没被合成器显示），还是"真的接管了、但窗心在夜面"（真实黑）。
     * 三个原因对应三种完全不同的修法，没有读数就只能改代码重装去二分。
     *
     * @param decision 本帧判定
     */
    private fun logT2TakeoverIfChanged(decision: T2TakeoverDecision) {
        // 夜面读数：逐窗太阳高度余弦里最小的那个（最暗的一扇决定"整窗看起来黑不黑"）
        val nightWindows =
            skyRigs.mapNotNull { rig ->
                val cos = sunElevationCosByWindow[rig.windowId] ?: return@mapNotNull null
                if (!isNightSide(cos)) return@mapNotNull null
                "窗${rig.windowId}=${"%.2f".format(Locale.US, cos)}"
            }
        val readout =
            "T2-接管门: ${decision.describe()}" +
                if (nightWindows.isEmpty()) " 夜面=无" else " 夜面=${nightWindows.joinToString(" ")}"
        if (readout == lastT2TakeoverReadout) return
        lastT2TakeoverReadout = readout
        Log.i(TAG_PORTHOLE_SPACE, readout)
    }

    /**
     * 这一扇窗这一帧要不要**整块交给 GPU 着色器**（`planetSurface.glsl`）。
     *
     * ## 判据（全部成立才走 GPU）
     *
     * 1. 逐窗参数算得出来，且 [PlanetSurfaceRecipe.supportsGpuPath]：
     *    **像素足迹 ≥ 64 m**（float32 在更细的频带上没有小数位）且**眼睛在球外**；
     * 2. 着色器窗面能建出来（网格 + 材质，材质失败一次之后不再重试，
     *    免得每帧白付一次 bundle 解析）；
     * 3. 参数真的写得进去（[PlanetSurfaceShaderSurface.apply] 的读回校验）。
     *
     * ## 为什么只在 `refresh` 那一拍写参数
     *
     * 写一次要 `setParameter` 31 次（见 `applyParameters`），每帧写是纯浪费：
     * 窗面与墙体都不动，只有眼位在变，而 CPU 那条路的刷新节奏本来就是
     * [SURFACE_VIEW_MIN_INTERVAL_MS]（200 ms）。两侧同一节奏，来回切换时画面不会跳。
     *
     * ## 坐标
     *
     * [SurfaceViewPainter.centerDirectionUnit] 是**天球坐标**；着色器要的是 **Stage**。
     * 用 [SkyFrameGeometry.localPositionM] 乘 `skyToStage`（与球面代理 / 星尘同一个转换），
     * 天体基 `toBodyX/Y/Z` 同样乘这一次旋转 —— 三个轴一起转才是正交基。
     *
     * @return `true` = 本帧这扇窗由 GPU 画（调用方必须跳过 CPU 光栅）；
     *   `false` = 走不了，调用方退回 CPU（**不许**两边都画）
     */
    private fun useShaderSurface(
        rig: SkyRig,
        viewport: WindowViewport,
        request: PlanetSurfaceShaderRequest,
        painter: SurfaceViewPainter,
        refresh: Boolean,
        skyToStage: FlightQuat,
        eyeStageM: DoubleVec3,
    ): Boolean {
        val center = viewport.centerM
        val eye = eyeStageM
        val toWindowX = center.x.toDouble() - eye.x
        val toWindowY = center.y.toDouble() - eye.y
        val toWindowZ = center.z.toDouble() - eye.z
        val windowDistanceM = sqrt(toWindowX * toWindowX + toWindowY * toWindowY + toWindowZ * toWindowZ)
        // 中心方向与天体基都在**天球坐标**里定义，统一乘一次天球姿态。
        // `FlightQuat.rotate` 收的是项目里的 float `Vec3`，所以进出各转一次类型
        // （天球方向本身是单位向量，float 精度足够：只用于摆位与着色器入射方向）。
        val centerStage = skyDirectionToStage(painter.centerDirectionUnit, skyToStage)
        val distanceLength = sqrt(centerStage.x * centerStage.x + centerStage.y * centerStage.y + centerStage.z * centerStage.z)
        if (!(distanceLength > 0.0) || !distanceLength.isFinite()) return false
        // 方向**不取负**：`SurfaceViewPainter.centerDirectionUnit` 的契约就是
        // 「眼睛 → 天体中心」（`SurfaceView.kt` 的同名属性注释、`TerrainSurfacePainter` 的
        // `@param`），着色器的求交算式要的也是同一个方向（`centerStage = 眼→球心 · 眼距`）。
        //
        // ## 为什么这里曾经取负、以及为什么又改回来（2026-11-23 实测）
        //
        // 2026-11-22 观察到 `SURFACE-GPU-RAY` 的球心与窗心接近反平行，于是在**装配处**取负。
        // 那一次改动的判据是"窗里出不出地面"，而当时摆位本身没对准，取负恰好把另一处的
        // 反号抵消掉，于是看起来"修好了"（BUG-0154 §10.8）。
        //
        // 2026-11-23 用 `face window body 3` 做可验证的摆位后，反号有了可判定的证据：
        // `FACE-CHECK: 天体=地球 窗外法线实际夹角=0.01°`（窗法线 = 眼→球心方向）之后，
        // 同一帧 `SURFACE-GPU-RAY` 打出 `球心=(-0.046,0.079,0.996) 窗心=(0.018,0.074,-0.997)`
        // ⇒ 球心方向恰好是窗法线的**负极**，`b < 0`、`tHit <= 0`，整窗落进"没打到球"分支，
        // `debug 16` 读回 0.0（= 相差 180°），`debug 28` 读到的是天空色（30,59,117）。
        // 也就是说：取负才是反号的那一处，`face window` 摆位反而是对的。
        //
        // 归属同一族缺陷：`BUG-0138`（同一个"球心方向"被两种消费者要成相反的两件事）。
        val centerDirStage =
            DoubleVec3(
                centerStage.x / distanceLength,
                centerStage.y / distanceLength,
                centerStage.z / distanceLength,
            )
        // 窗心入射余弦 = |眼→天体中心方向 · 眼→窗心方向|：贴地正下方 ≈ 1，
        // 窗边越掠越小，足迹随 1/cos 拉伸（与 CPU 光栅同一条修正，BUG-0123 根因 B）。
        val incidenceCos =
            if (windowDistanceM > 0.0) {
                abs(
                    centerDirStage.x * toWindowX / windowDistanceM +
                        centerDirStage.y * toWindowY / windowDistanceM +
                        centerDirStage.z * toWindowZ / windowDistanceM,
                )
            } else {
                1.0
            }
        // 近表面足迹 = 眼到**地面**（不是眼到天体中心）乘像素角宽除以入射余弦。
        val groundDistanceM = painter.eyeDistanceM - painter.radiusM
        val footprintM =
            PlanetSurfaceRecipe.footprintM(
                groundDistanceM = groundDistanceM,
                windowWidthM = viewport.halfWidthM * 2.0,
                windowDistanceM = windowDistanceM,
                widthPx = SURFACE_VIEW_BASE_WIDTH_PX,
                incidenceCos = incidenceCos,
            )
        // 读数用：判据的输入必须能回读，否则"GPU 为什么没接管"只能靠猜
        lastFootprintByWindow[rig.windowId] = footprintM
        val toBodyX = skyDirectionToStage(request.toBodyX, skyToStage)
        val toBodyY = skyDirectionToStage(request.toBodyY, skyToStage)
        val toBodyZ = skyDirectionToStage(request.toBodyZ, skyToStage)
        val recipe =
            request
                .recipeOf(
                    centerDirectionUnit = centerDirStage,
                    eyeDistanceM = painter.eyeDistanceM,
                    texelGroundM = footprintM,
                )
                .copy(toBodyX = toBodyX, toBodyY = toBodyY, toBodyZ = toBodyZ)
        // 窗心处的太阳高度余弦（纯几何，不需要像素回读）：`sunDirectionBody` 在天体基里，
        // 用同一组（已转到 Stage 的）天体轴把它换到 Stage，再与窗心方向点乘。
        // 只作"黑帧归因"读数用（见 [sunElevationCosByWindow]），不参与任何画面分支。
        sunElevationCosByWindow[rig.windowId] =
            sunElevationCos(
                sunX = toBodyX.x * request.sunDirectionBody.x +
                    toBodyY.x * request.sunDirectionBody.y +
                    toBodyZ.x * request.sunDirectionBody.z,
                sunY = toBodyX.y * request.sunDirectionBody.x +
                    toBodyY.y * request.sunDirectionBody.y +
                    toBodyZ.y * request.sunDirectionBody.z,
                sunZ = toBodyX.z * request.sunDirectionBody.x +
                    toBodyY.z * request.sunDirectionBody.y +
                    toBodyZ.z * request.sunDirectionBody.z,
                centerX = centerDirStage.x,
                centerY = centerDirStage.y,
                centerZ = centerDirStage.z,
            )
        // 门槛按着色器变体取：真机版 64 m，模拟器 Lite 版放宽到 1 m（片元已改锚点相对坐标）。
        val minFootprintM =
            if (EmulatorRuntime.isEmulator()) {
                PlanetSurfaceRecipe.GPU_MIN_FOOTPRINT_LITE_M
            } else {
                PlanetSurfaceRecipe.GPU_MIN_FOOTPRINT_M
            }
        if (!recipe.supportsGpuPath(minFootprintM)) {
            reportGpuGate(
                windowId = rig.windowId,
                reason = gpuGateReasonOf(recipe, minFootprintM, footprintM),
                footprintM = footprintM,
                landforms = recipe.landforms,
            )
            return false
        }
        // 接管成功：清掉上一次的拒绝原因（下次再被拒要重新打一行）
        if (gpuGateReasonByWindow.remove(rig.windowId) != null) {
            Log.i(TAG_PORTHOLE_SPACE, "SURFACE-VIEW: 窗 ${rig.windowId} 的 GPU 判据恢复满足，改回 GPU 窗面")
        }
        val existingSurface = rig.shaderSurface
        if (existingSurface != null && !existingSurface.isBuilt) {
            // 建过又塌了（世界重建 / 资源池拒绝）：当没有，按新建处理
            existingSurface.close()
            rig.shaderSurface = null
        }
        val eyeVector = eye.toVector3()
        val surface = rig.shaderSurface
        if (surface == null) {
            val created = createShaderSurface(rig) ?: return false
            // 先摆位再建件：`show` 结束时按窗的三轴写 31 个端口，
            // 没有摆位就只能放弃（`apply` 返回 false，实体被拆掉 —— 2026-11-16 踩过）。
            created.placeAt(viewport = viewport, eyeM = eyeVector)
            if (!created.show(recipe)) {
                created.close()
                rig.shaderSurface = null
                Log.w(
                    TAG_PORTHOLE_SPACE,
                    "SURFACE-VIEW: GPU 窗面建件失败，本窗退回 CPU 光栅（足迹 ${footprintM.toLong()} m）",
                )
                return false
            }
            created.setVisible(true)
            Log.i(
                TAG_PORTHOLE_SPACE,
                "SURFACE-VIEW: GPU 窗面已接管窗 ${rig.windowId}（足迹 ${footprintM.toLong()} m，" +
                    "眼距 ${painter.eyeDistanceM.toLong()} m，" +
                    "窗面 ${"%.2f".format(viewport.halfWidthM * 2.0)}×" +
                    "${"%.2f".format(viewport.halfHeightM * 2.0)} m，" +
                    // 云量 / 雾色 / 大气是"发白 / 整片糊住"这类现象的第一组自变量：
                    // 没有这三项读数时，只能靠改代码再重装去二分（2026-11-18 T2 发白排查）。
                    "云量 ${"%.2f".format(recipe.cloudCoverage)}，" +
                    "雾色 (${"%.2f".format(recipe.hazeColor.red)}," +
                    "${"%.2f".format(recipe.hazeColor.green)}," +
                    "${"%.2f".format(recipe.hazeColor.blue)})，" +
                    "大气=${if (recipe.hasAtmosphere) "有" else "无"}，" +
                    // 地貌读数：P2-B5b 的验收判据是"近处接管时 GPU 真的算了坑"，
                    // 没有这一行只能靠人眼比对画面与碰撞。
                    "地貌=${landformPortsTextOf(recipe)}）",
            )
            return true
        }
        if (refresh) {
            surface.placeAt(viewport = viewport, eyeM = eyeVector)
            if (!surface.apply(recipe)) return false
            // 入射参数数值读数（BUG-0154 §10.7 取证）：屏幕像素会被窗面淡化混色，
            // 读数靠不住；这里直接打"着色器拿到的是什么"。
            // 只判三件事：球心方向是否指向地面、射线基是否指向窗外、眼距是否为物理米。
            val nowNanos = System.nanoTime()
            if (nowNanos - lastShaderRayLogNanos >= shaderRayLogIntervalNanos) {
                lastShaderRayLogNanos = nowNanos
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "SURFACE-GPU-RAY: 窗${rig.windowId}" +
                        " 球心=(${"%.3f".format(Locale.US, centerDirStage.x)}," +
                        "${"%.3f".format(Locale.US, centerDirStage.y)}," +
                        "${"%.3f".format(Locale.US, centerDirStage.z)})" +
                        " 窗心=(${"%.3f".format(Locale.US, toWindowX / windowDistanceM)}," +
                        "${"%.3f".format(Locale.US, toWindowY / windowDistanceM)}," +
                        "${"%.3f".format(Locale.US, toWindowZ / windowDistanceM)})" +
                        " 入射余弦=${"%.3f".format(Locale.US, incidenceCos)}" +
                        " 眼距=${painter.eyeDistanceM.toLong()}m" +
                        " 半径=${painter.radiusM.toLong()}m" +
                        " 天球旋转=${if (groundSkyRotation != null) "贴地覆盖" else "飞行姿态"}",
                )
            }
        }
        surface.setVisible(true)
        return true
    }

    /**
     * GPU 判据被拒的**原因名**（只用于日志与状态读数）。
     *
     * 顺序与 [PlanetSurfaceRecipe.supportsGpuPath] 的三条判据一致，
     * 这样"日志里写的原因"与"代码里先卡哪一条"不会各说各话。
     *
     * @param recipe 本帧着色器参数
     * @param minFootprintM 本变体的足迹门槛（真机 64 m / 模拟器 Lite 1 m）
     * @param footprintM 本窗算出的像素足迹（米）
     * @return 形如 `地貌槽(不精确)` / `足迹(12m<64m)` / `球内` 的短文本；满足时返回 `null`
     */
    private fun gpuGateReasonOf(
        recipe: PlanetSurfaceRecipe,
        minFootprintM: Double,
        footprintM: Double,
    ): String? {
        if (footprintM < minFootprintM) {
            return "足迹(${"%.1f".format(Locale.US, footprintM)}m<${"%.0f".format(Locale.US, minFootprintM)}m)"
        }
        if (recipe.eyeDistanceM <= recipe.radiusM) {
            return "球内(眼距 ${"%.0f".format(Locale.US, recipe.eyeDistanceM)}m ≤ 半径 ${"%.0f".format(Locale.US, recipe.radiusM)}m)"
        }
        if (!recipe.landforms.exact) {
            return "地貌槽(五槽装不下这份配方)"
        }
        return null
    }

    /**
     * 记一条"GPU 判据拒绝原因"，**只在原因变化时**打日志。
     *
     * 为什么不能每帧打：`useShaderSurface` 逐帧逐窗调用，每帧一行会把
     * `SURFACE-VIEW` 的接管日志冲掉（本文件已经踩过"日志刷屏导致现场看不出先后"）。
     *
     * @param windowId 舷窗 id
     * @param reason [gpuGateReasonOf] 的结果（`null` = 判据其实满足，调用方不该调这里）
     * @param footprintM 本窗足迹（米，日志用）
     * @param landforms 本帧的地貌端口写法（日志用：有没有地貌 / 装不装得下）
     */
    private fun reportGpuGate(
        windowId: Long,
        reason: String?,
        footprintM: Double,
        landforms: LandformPorts,
    ) {
        val text = reason ?: "未知"
        if (gpuGateReasonByWindow[windowId] == text) return
        gpuGateReasonByWindow[windowId] = text
        val landformText =
            when {
                !landforms.exact -> "五槽装不下"
                landforms.anyActive -> "有（五槽）"
                else -> "无"
            }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "SURFACE-VIEW: 窗 $windowId 本帧走 CPU 光栅，GPU 判据未满足 —— $text" +
                "（足迹 ${"%.1f".format(Locale.US, footprintM)}m，地貌 $landformText）",
        )
    }

    /**
     * 地貌五槽的一行读数（接管日志用）：`无` / `大坑0.20@45000 中坑0.11@12000 …`。
     *
     * 只读端口写法，不做任何判断：目的是让现场能从日志直接看出"GPU 这一帧到底拿到哪些地貌"。
     */
    private fun landformPortsTextOf(recipe: PlanetSurfaceRecipe): String {
        val ports = recipe.landforms
        if (!ports.anyActive) return if (ports.exact) "无" else "无(槽不精确)"
        val parts = mutableListOf<String>()
        fun append(label: String, slot: com.spacetraveler.surface.gpu.LandformSlot) {
            if (!slot.isActive) return
            parts += "$label${"%.2f".format(Locale.US, slot.strength01)}@${slot.featureScaleM.toLong()}"
        }
        append("大坑", ports.craterLarge)
        append("中坑", ports.craterSmall)
        append("峡谷", ports.canyon)
        append("火山", ports.volcano)
        append("沙丘", ports.dune)
        return parts.joinToString(" ")
    }

    /**
     * 天球方向 → Stage 方向（同一个旋转，天体基三轴必须一起转才是正交基）。
     *
     * @param skyDirection 天球坐标里的单位方向
     * @param skyToStage 天球 → Stage 的旋转
     * @return Stage 坐标里的方向（长度仍为 1）
     */
    private fun skyDirectionToStage(
        skyDirection: DoubleVec3,
        skyToStage: FlightQuat,
    ): DoubleVec3 {
        val rotated =
            skyToStage.rotate(
                Vec3(skyDirection.x.toFloat(), skyDirection.y.toFloat(), skyDirection.z.toFloat()),
            )
        return DoubleVec3(rotated.x.toDouble(), rotated.y.toDouble(), rotated.z.toDouble())
    }

    /**
     * 为这扇窗建一块 GPU 窗面（幂等；失败返回 `null` 并记一条日志，本帧退回 CPU）。
     *
     * 「模拟器用哪一版着色器」只在**这一处**决定（`gpu-dual-path.mdc`：斜切只在组合根）：
     * 模拟器上真机版会把渲染线程冻住（KB C73），所以模拟器走 `planetSurfaceLite.glsl`；
     * 真机走与 CPU 高度场逐位同源的正式版。
     */
    private fun createShaderSurface(rig: SkyRig): PlanetSurfaceShaderSurface? {
        val materialPath =
            if (EmulatorRuntime.isEmulator()) {
                PlanetSurfaceShaderSurface.MATERIAL_PATH_LITE
            } else {
                PlanetSurfaceShaderSurface.MATERIAL_PATH
            }
        val created =
            PlanetSurfaceShaderSurface(
                content = content,
                universeWorld = { rig.world },
                materialPath = materialPath,
                demTextureProvider = demTextureProvider,
                albedoTextureProvider = albedoTextureProvider,
            )
        Log.i(
            TAG_PORTHOLE_SPACE,
            "SURFACE-VIEW: GPU 窗面着色器 = ${if (materialPath.endsWith("LiteMaterial")) "模拟器版" else "真机版"}",
        )
        rig.shaderSurface = created
        return created
    }

    /**
     * 把一张窗面图像**提交到后台**建贴图，建好后回主线程换绑。
     *
     * ## 为什么提交也算"上传成功"
     *
     * 调用方（[showSurfaceView]）的返回值语义是"这一帧有没有产出新图"，不是"GPU 上已经换好了"。
     * 后台建一张要 800 ms 以上，期间画面停在上一帧 —— 这是**刻意**的：宁可见到 1–2 s 前的
     * 地表（内容本来就是缓慢放大），也不要每帧卡死。
     *
     * ## 失败降级
     *
     * 平台若要求贴图在**渲染线程**创建（`create` 内部绑 GL context），后台调用会抛异常。
     * 这里把 [backgroundTextureUploadUsable] 永久置 `false`，之后回到主线程同步上传 ——
     * 慢，但不会整条 T2 消失。
     *
     * @param entry 窗面实体与贴图槽
     * @param image 这一帧的光栅化结果（`argb` 会被拷进新位图，之后调用方可以改它）
     * @return 是否成功提交（`false` = 位图分配失败，本帧没有新图）
     */
    private fun submitBackgroundUpload(entry: SurfaceWindowEntry, image: SurfaceViewImage): Boolean {
        val bitmap =
            runCatching { surfaceViewBitmapOf(image) }
                .onFailure { entry.slot.noteFailure(it.message) }
                .getOrNull()
                ?: return false
        entry.uploadInFlight = true
        surfaceUploadExecutor.execute {
            val created = runCatching { createSurfaceViewTextureFromBitmap(bitmap) }
            runCatching { bitmap.recycle() }
            if (created.isFailure) {
                // 平台不接受后台建贴图 ⇒ 永久回主线程（只翻一次，不要每张都试）
                backgroundTextureUploadUsable = false
                Log.w(
                    TAG_PORTHOLE_SPACE,
                    "SURFACE-VIEW: 后台建贴图失败，后续改回主线程 -> ${created.exceptionOrNull()?.message}",
                )
            }
            surfaceUploadHandler.post {
                entry.uploadInFlight = false
                if (disposed) {
                    created.getOrNull()?.let { runCatching { it.close() } }
                    return@post
                }
                created
                    .onSuccess { perfTrace("ST/t2Bind") { entry.slot.bind(it) } }
                    .onFailure { entry.slot.noteFailure(it.message) }
            }
        }
        return true
    }

    /**
     * 声明"这颗天体的窗外部分由 **T3 真几何地形**负责"，或解除声明（`null`）。
     *
     * 与 [showSurfaceView] / [hideSurfaceView] 是**两个独立开关**，原因见
     * [terrainOwnedBodyLabel] 的算术：T3 必须收起 T2 窗面（否则同一块地面被画两次），
     * 但收起窗面会让 T2 的交接标记失效，于是一个 5 m 外的大球会顶上来。
     *
     * 幂等：重复传同一个 label 不打日志、不改状态。
     *
     * @param bodyLabel 天体 label（与 `SkyBody.label`、`proxyBodiesOf` 里的 key 同一套）；
     *   `null` = 解除（离开 T3 / 退回 T2 / 清空场景都要调）
     * @return 是否发生了状态变化
     */
    fun setTerrainOwnedBody(bodyLabel: String?): Boolean {
        if (terrainOwnedBodyLabel == bodyLabel) return false
        terrainOwnedBodyLabel = bodyLabel
        Log.i(
            TAG_PORTHOLE_SPACE,
            "SURFACE-VIEW: T3 地形接管 天体=${bodyLabel ?: "解除（退回 T1/T2）"}",
        )
        return true
    }

    /**
     * 把**地表天空层**（大气穹顶 / 云穹顶 / 云团 / 太阳盘）推到离眼睛 [radiusM] 米处。
     *
     * ## 为什么需要它（BUG-0217）
     *
     * 这四层的半径都是 `天球半径 × share` 烘进顶点的，材质是"加法 / 半透明 + 读深度 +
     * 不写深度"，**依赖"地形比它们近"** 才能让地形遮住地平线以下的部分。
     * 地表世界的天球半径沿用舱内那档 10 m ⇒ 穹顶 9.8 m，而地形画到 ≈1948 m，
     * 不变式反向成立：加法天空层压在地面上，只在半径 `√(R²−眼高²) ≈ 9.7 m` 以内被地形挡掉
     * ⇒ 脚下出现一圈硬边圆弧（用户读成"雾没覆盖"）。
     *
     * ## 实现选择
     *
     * 顶点数不随半径变，所以**缩放实体**与重建网格在画面上完全等价，而代价只有一次
     * `TransformComponent` 写入。逐档重建会在起降过程中卡 0.5 s，还会碰大几何的内存账（KB C36）。
     *
     * ## 幂等 / 节流
     *
     * 变化小于 [SKY_LAYER_SCALE_STEP] 不写（组合根每帧都会调；地形覆盖半径只在换 LOD 档时变，
     * 但眼高连续变化会让它抖动）。返回 `true` 表示真的改了，调用方据此打日志。
     *
     * @param radiusM 期望的大气穹顶半径（米）；`≤ 0` / 非有限值 = 退回网格自带半径（缩放 1）
     * @return 本次是否真的写了 ECS
     */
    fun setSkyLayerRadiusM(radiusM: Float): Boolean {
        val bakedRadiusM = skyDomeRadiusM(skyRadiusM)
        val wantedScale =
            if (radiusM > 0f && radiusM.isFinite()) radiusM / bakedRadiusM else 1f
        if (kotlin.math.abs(wantedScale - skyLayerRadiusScale) < SKY_LAYER_SCALE_STEP) return false
        skyLayerRadiusScale = wantedScale
        // 已经装上的五层跟着改；还没建的由 buildDome / showSunDisk 建件时套用同一个缩放
        sharedWorld?.let { state ->
            state.dome?.setRadiusScale(wantedScale)
            state.cloudDome?.setRadiusScale(wantedScale)
            state.cloudPuffs?.setRadiusScale(wantedScale)
            state.airDome?.setRadiusScale(wantedScale)
            state.sunDisk?.setRadiusScale(wantedScale)
        }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 地表天空层半径 -> ${"%.1f".format(bakedRadiusM * wantedScale)}m " +
                "缩放=${"%.3f".format(wantedScale)}× 网格半径=${"%.2f".format(bakedRadiusM)}m " +
                "天球半径=${"%.2f".format(skyRadiusM)}m",
        )
        return true
    }

    /**
     * 显示 / 更新**地面天空穹顶**（切片 H，`t3-terrain-implementation-plan.md` §6.7）。
     *
     * 每帧调一次也不会重建资源：网格只在第一次（或换半径）时建。
     *
     * ## 为什么朝向由调用方给、而不是乘天球姿态
     *
     * 地平线由**当地重力方向**决定，与船头朝向无关。天球姿态（`applySkyOrientation`）
     * 描述的是"飞船往哪看"，乘上去会让地平线跟着船头歪。
     * 组合根给的是 `ENU → Stage`（`groundSkyLook`），只含当地基与天体姿态。
     *
     * ## 为什么模型由调用方建
     *
     * 顶点色来自 `AtmosphereSky.brightnessShare`（领域层）；本类住在 `universe`，
     * 不能反过来 import `surface`（`modular-decoupling.mdc` §一）。所以网格模型在
     * 适配层建好传进来，本类只负责"建资源 + 挂实体 + 每帧写基色"。
     *
     * @param model 穹顶网格模型（顶点色 = 相对地平线的亮度份额）
     * @param rotation `ENU → Stage` 的旋转（写成穹顶实体的四元数）
     * @param red / green / blue 地平线色（线性光，0–1）
     * @return `false` = 宇宙世界还不存在 / 网格建失败（调用方照常跑，只是没有天空）
     */
    fun showSkyDome(model: MeshModel, rotation: FlightQuat, red: Float, green: Float, blue: Float): Boolean {
        val state = sharedWorld ?: return false
        val dome =
            state.dome?.takeIf { it.model === model }
                ?: buildSkyDome(state, model)
                ?: return false
        // BUG-0164 §8：这一行是"穹顶整颗消失"的触发点 —— 写非单位四元数之后平台就不画它了
        // （同一构建下不写四元数时画面立刻出现）。修法未定，见该缺陷记录的「候选修法」。
        applyRotation(dome.entity, rotation.toSdkQuat())
        dome.setColor(red, green, blue)
        dome.setVisible(true)
        return true
    }

    /**
     * 隐藏地面天空穹顶（离开 T3 贴地带 / 地形没接管时调）。
     *
     * 只切可见性、**不释放网格**：地表起降与超巡会反复进出带，反复建 0.5 s 的网格
     * 会让"每次贴地都卡一下"。真正的释放在 [dispose]。
     */
    fun hideSkyDome() {
        sharedWorld?.dome?.setVisible(false)
    }

    /**
     * 建穹顶资源与实体（世界级一份）。
     *
     * `MeshResource.createWithMeshModel` 实测约 0.5 s（KB 06 §7.4），所以只在第一次进
     * T3 时付一次，并打一行带耗时的日志 —— 这是"穹顶真的进场景了吗"的唯一判定依据。
     *
     * @param state 世界级装配
     * @param model 穹顶网格模型
     * @return 建好的穹顶；失败时为 `null`（不抛，让地形照常画，只是没有天空）
     */
    private fun buildSkyDome(state: SharedUniverseWorld, model: MeshModel): SkyDome? {
        releaseDome(state, state.dome, atmosphereDomeMesh, "地面天空穹顶旧网格")
        atmosphereDomeMesh = null
        state.dome = null
        val built =
            buildDome(
                state = state,
                model = model,
                entityName = "AtmosphereDome",
                labelZh = "地面天空穹顶",
                degradeNoteZh = "地形照常画，只是窗外没有天空色",
            ) ?: return null
        atmosphereDomeMesh = built.second
        state.dome = built.first
        return built.first
    }

    /**
     * 拆掉一份旧穹顶：从 `skyAnchor` 下摘实体、关掉它的网格。
     *
     * 只做"摘 + 关"，不碰调用方自己的字段 —— 因为三个穹顶各有一份网格字段，
     * 谁清哪个由调用方决定（本类不替它们写状态）。
     *
     * @param state 世界级装配
     * @param dome 旧穹顶（`null` = 本来就没有）
     * @param mesh 旧网格（`null` = 本来就没有）
     * @param meshLabelZh 释放日志里的中文名
     */
    private fun releaseDome(
        state: SharedUniverseWorld,
        dome: SkyDome?,
        mesh: MeshResource?,
        meshLabelZh: String,
    ) {
        if (dome != null) runCatching { state.skyAnchor.removeChild(dome.entity) }
        if (mesh != null) closeQuietly(mesh, meshLabelZh)
    }

    /**
     * 建一份穹顶的网格与实体 —— 天空 / 云 / 太阳盘三个穹顶唯一的建件路径。
     *
     * `MeshResource.createWithMeshModel` 实测约 0.5 s（KB 06 §7.4），所以只在第一次进
     * T3 时付一次，并打一行带耗时的日志 —— 这是"穹顶真的进场景了吗"的唯一判定依据。
     *
     * @param state 世界级装配
     * @param model 穹顶网格模型（半径已烘进顶点）
     * @param entityName `MeshResource` 名（GPU 资源名 / 日志标识）
     * @param labelZh 日志里的中文名（"地面天空穹顶" 等）
     * @param degradeNoteZh 建失败时补的一句"降级后是什么样"
     * @param createEntity 实体 + 材质的建法（天空是加法、云是透明，见各自工厂）
     * @return 实体与网格；任一步失败返回 `null`（不抛，让其余图层照常画）
     */
    private fun buildDome(
        state: SharedUniverseWorld,
        model: MeshModel,
        entityName: String,
        labelZh: String,
        degradeNoteZh: String,
        createEntity: (MeshResource, MeshModel) -> SkyDome = ::createSkyDomeEntity,
    ): Pair<SkyDome, MeshResource>? {
        val startedNanos = System.nanoTime()
        val mesh =
            perfTrace("ST/skyDomeBuild") {
                runCatching { MeshResource.createWithMeshModel(model, atmosphereDomeBoundingBox(model), entityName) }
                    .onFailure {
                        Log.w(
                            TAG_PORTHOLE_SPACE,
                            "PORTHOLE-SPACE: ${labelZh}网格建立失败 -> ${it.javaClass.simpleName}: ${it.message}" +
                                "（$degradeNoteZh）",
                        )
                    }
                    .getOrNull()
            }
                ?: return null
        val dome =
            runCatching { createEntity(mesh, model) }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: ${labelZh}实体建立失败 -> ${it.message}")
                    closeQuietly(mesh, "${labelZh}建实体失败后回收的网格")
                }
                .getOrNull()
                ?: return null
        // 挂实体本身
        state.skyAnchor.addChild(dome.entity)
        // 地表档：天空层必须在地形之外（BUG-0217）。缩放是幂等写入，舱内档这里恒为 1（不写）
        dome.setRadiusScale(skyLayerRadiusScale)
        val elapsedMs = (System.nanoTime() - startedNanos) / NANOS_PER_MILLISECOND
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: ${labelZh}已装上 半径=${"%.1f".format(atmosphereDomeRadiusM(model))}m " +
                "顶点=${model.positions.size} 建件=${elapsedMs}ms",
        )
        return dome to mesh
    }

    /**
     * 显示 / 更新**地面天空云穹顶**（阶段 1.3 模拟器版）。
     *
     * 与 [showSkyDome] 同一条生命周期：网格只在第一次（或换半径 / 换云量 / 换落点格）时建，
     * 之后每帧只写旋转 + 云基色 + 可见性。云与天空是**两个**球（混合模式不同：
     * 天空加法、云透明），朝向用同一个 `ENU → Stage`，所以地平线对齐。
     *
     * @param model 云穹顶网格模型（顶点 alpha = 不透明度、RGB = 相对亮度，见 `CloudDomeShading`）
     * @param rotation `ENU → Stage` 的旋转（与天空穹顶同一个）
     * @param red / green / blue 云基色（线性光，0–1；白昼云白 / 夜里黑），与顶点亮度相乘
     * @return `false` = 宇宙世界还不存在 / 网格建失败（调用方照常跑，只是没有云）
     */
    fun showCloudDome(model: MeshModel, rotation: FlightQuat, red: Float, green: Float, blue: Float): Boolean {
        val state = sharedWorld ?: return false
        val dome =
            state.cloudDome?.takeIf { it.model === model }
                ?: buildCloudDome(state, model)
                ?: return false
        // 云穹顶与天空穹顶同一条：旋转写在实体上
        applyRotation(dome.entity, rotation.toSdkQuat())
        dome.setColor(red, green, blue)
        dome.setVisible(true)
        return true
    }

    /**
     * 隐藏地面天空云穹顶（离开 T3 贴地带 / 地形没接管时调）。
     *
     * 只切可见性、不释放网格，与 [hideSkyDome] 同一条理由。
     */
    fun hideCloudDome() {
        sharedWorld?.cloudDome?.setVisible(false)
    }

    /**
     * 显示 / 更新**GPU 体积云穹顶**（SURF-13 / C1）。
     *
     * 与 [showCloudDome] 并列的另一条实现：几何是一个单位球 + 一份 `ShaderGraphMaterial`
     * （`CloudDomeScene`），每帧只写 10 个参数端口与一次变换。**两者不能同屏** ——
     * 同一个球位置叠两份云会让亮度翻倍，所以组合根按 `cloud gpu on|off` 二选一。
     *
     * 半径 = `cloudDomeRadiusM(天球半径) × 天空层缩放`（与 CPU 版同一个物理半径，
     * 只是它烘在缩放里而不是顶点里）。
     *
     * @param params 本帧参数（纯数据，见 `CloudDomeParams`）
     * @param rotation `ENU → Stage` 的旋转（与天空穹顶 / 太阳盘同一个）
     * @return `false` = 材质没加载 / 世界还没建（调用方保留 CPU 云，不许画成空天）
     */
    fun showGpuCloudDome(params: CloudDomeParams, rotation: FlightQuat): Boolean {
        val state = sharedWorld ?: return false
        val gpu = cloudDomeGpu ?: ShaderDomeGpu(content, CLOUD_DOME_SPEC).also { cloudDomeGpu = it }
        val radiusM = cloudDomeRadiusM(skyRadiusM) * skyLayerRadiusScale
        val shown = gpu.showCloud(params, rotation, radiusM, state.skyAnchor)
        if (!shown && !gpuFailureLogged) {
            gpuFailureLogged = true
            Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: GPU 云穹顶不可用，退回 CPU 云（只打这一行）")
        }
        return shown
    }

    /** 隐藏 GPU 云穹顶（不释放；与 [hideCloudDome] 同一条理由）。 */
    fun hideGpuCloudDome() {
        cloudDomeGpu?.hide()
    }

    /**
     * 显示 / 更新 **GPU 天空 + 云合成穹顶**（SURF-13 / C2）。
     *
     * 与 [showSkyDome] + [showCloudDome] 是**互斥**的第三条实现：它一趟画完
     * "大气渐变 × 透射率 + 散射光"，不需要顶点色穹顶托底。启用时调用方必须
     * 同时隐藏顶点色天空穹顶、CPU 云穹顶与 GPU 云穹顶（否则天空被加两遍）。
     *
     * @param params 本帧参数（纯数据，见 [SurfaceSkyDomeParams]）
     * @param rotation `ENU → Stage` 的旋转（与顶点色穹顶 / 太阳盘同一个）
     * @return `false` = 材质没加载 / 世界还没建（调用方**必须**退回顶点色天空，不许画成空天）
     */
    fun showGpuSkyDome(params: SurfaceSkyDomeParams, rotation: FlightQuat): Boolean {
        val state = sharedWorld ?: return false
        val gpu = skyDomeGpu ?: ShaderDomeGpu(content, SURFACE_SKY_SPEC).also { skyDomeGpu = it }
        val radiusM = cloudDomeRadiusM(skyRadiusM) * skyLayerRadiusScale
        val shown =
            perfTrace("ST/skyDomeUpdate") {
                gpu.showSky(params, rotation, radiusM, state.skyAnchor)
            }
        if (!shown && !skyFailureLogged) {
            skyFailureLogged = true
            Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: GPU 天空穹顶不可用，退回顶点色天空（只打这一行）")
        }
        return shown
    }

    /** 隐藏 GPU 天空穹顶（不释放；与 [hideSkyDome] 同一条理由）。 */
    fun hideGpuSkyDome() {
        skyDomeGpu?.hide()
    }

    /** 释放 GPU 云穹顶整件资源（拆场 / 销毁时调；幂等）。 */
    fun releaseGpuCloudDome() {
        cloudDomeGpu?.close()
        cloudDomeGpu = null
        gpuFailureLogged = false
    }

    /** 释放 GPU 天空穹顶整件资源（拆场 / 销毁时调；幂等）。 */
    fun releaseGpuSkyDome() {
        skyDomeGpu?.close()
        skyDomeGpu = null
        skyFailureLogged = false
    }

    /**
     * 建云穹顶资源与实体（世界级一份）。
     *
     * 与 [buildSkyDome] 同一条成本：`MeshResource.createWithMeshModel` 实测约 0.5 s，
     * 只在第一次进 T3 时付一次。
     *
     * @param state 世界级装配
     * @param model 云穹顶网格模型
     * @return 建好的云穹顶；失败时为 `null`（不抛，让天空照常画，只是没有云）
     */
    private fun buildCloudDome(state: SharedUniverseWorld, model: MeshModel): SkyDome? {
        releaseDome(state, state.cloudDome, cloudDomeMesh, "地面天空云穹顶旧网格")
        cloudDomeMesh = null
        state.cloudDome = null
        val built =
            buildDome(
                state = state,
                model = model,
                entityName = "CloudDome",
                labelZh = "地面天空云穹顶",
                degradeNoteZh = "天空照常画，只是窗外没有云",
                // 云穹顶是**透明**层（顶点 alpha = 不透明度、RGB = 亮度），不是加法球：
                // 加法只能变亮，云底永远无法比身后的天空暗（BUG-0167 §11.4 第一条）
                createEntity = ::createCloudDomeEntity,
            ) ?: return null
        cloudDomeMesh = built.second
        state.cloudDome = built.first
        // 一次性诊断行：云"看不见"时用它分辨"烘焙没出 alpha"与"层没被画出来"。
        // 顶点 alpha 是"这条视线被云挡住的比例"的唯一载体，与半径 / 几何无关（见 CloudDomeShading）。
        val alphaValues = model.colors.orEmpty().map { it.alpha }
        val opaqueShare =
            if (alphaValues.isEmpty()) {
                0.0
            } else {
                alphaValues.count { it > CLOUD_ALPHA_VISIBLE_THRESHOLD }.toDouble() / alphaValues.size
            }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "T3-SKY: 云穹顶不透明度 顶点=${alphaValues.size} " +
                "alpha>${CLOUD_ALPHA_VISIBLE_THRESHOLD} 占比=${"%.1f".format(opaqueShare * 100)}% " +
                "max=${"%.3f".format(alphaValues.maxOrNull() ?: 0f)} " +
                "mean=${"%.3f".format(if (alphaValues.isEmpty()) 0.0 else alphaValues.average())}",
        )
        return built.first
    }

    /**
     * 显示 / 更新**地面天空空气透视层**（`docs/design/sky-scattering-and-ambient-research.md` §3.2）。
     *
     * 与云穹顶同一条生命周期：网格只在模型实例变了（换天体 / 换落点格 / 换眼高）时重建，
     * 之后每帧只写旋转 + 基色 + 整体不透明度 + 可见性。
     *
     * **基色必须是本帧的地平线色**（与天空穹顶同一个值）：这一层的恒等性质
     * `天空·(1−α) + 基色·份额·α = 天空` 就建立在"基色 = 地平线色、顶点 RGB = 份额"上，
     * 换成别的颜色会让整片天空被二次叠加。整体不透明度写昼夜因子，
     * 夜里整层退场（否则气辉底光会把星星洗灰，见 `SkyDome.setOpacity`）。
     *
     * @param model 空气透视层网格（顶点色 = 份额 RGB + 消光 alpha，见 `airDomeMeshModel`）
     * @param rotation `ENU → Stage` 的旋转（与天空穹顶同一个）
     * @param red / green / blue 地平线色（线性光，与天空穹顶同一个值）
     * @param opacity 整体不透明度（0–1，传昼夜因子）
     * @return `false` = 世界不存在 / 网格建失败（调用方照常跑，只是没有空气透视）
     */
    fun showAirDome(
        model: MeshModel,
        rotation: FlightQuat,
        red: Float,
        green: Float,
        blue: Float,
        opacity: Float,
    ): Boolean {
        val state = sharedWorld ?: return false
        val dome =
            state.airDome?.takeIf { it.model === model }
                ?: buildAirDome(state, model)
                ?: return false
        applyRotation(dome.entity, rotation.toSdkQuat())
        dome.setColor(red, green, blue)
        dome.setOpacity(opacity)
        dome.setVisible(true)
        return true
    }

    /**
     * 隐藏空气透视层（无大气 / 离开 T3 贴地带 / 调试 A-B 时调）。
     *
     * 只切可见性、不释放网格，与 [hideCloudDome] 同一条理由。
     */
    fun hideAirDome() {
        sharedWorld?.airDome?.setVisible(false)
    }

    /**
     * 建空气透视层的资源与实体（世界级一份）。
     *
     * 透明混合、不写深度、读深度 —— 与云穹顶完全同族（`createCloudDomeEntity`），
     * 差别只有名字与它承担的含义。
     *
     * @param state 世界级装配
     * @param model 空气透视层网格模型
     * @return 建好的层；失败时为 `null`（不抛，天空 / 云照常画）
     */
    private fun buildAirDome(state: SharedUniverseWorld, model: MeshModel): SkyDome? {
        releaseDome(state, state.airDome, airDomeMesh, "空气透视层旧网格")
        airDomeMesh = null
        state.airDome = null
        val built =
            buildDome(
                state = state,
                model = model,
                entityName = "AirDome",
                labelZh = "空气透视层",
                degradeNoteZh = "天空与云照常画，只是远处的云不会被空气洗淡",
                createEntity = ::createCloudDomeEntity,
            ) ?: return null
        airDomeMesh = built.second
        state.airDome = built.first
        // 一次性诊断行：这一层的 alpha 是"云被空气洗淡多少"的唯一载体。
        // 与云穹顶的同名日志并列，A/B 时直接比两行的 max / mean。
        val alphaValues = model.colors.orEmpty().map { it.alpha }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "T3-SKY: 空气透视层 顶点=${alphaValues.size} " +
                "alpha>${CLOUD_ALPHA_VISIBLE_THRESHOLD} 占比=" +
                "${"%.1f".format(if (alphaValues.isEmpty()) 0.0 else alphaValues.count { it > CLOUD_ALPHA_VISIBLE_THRESHOLD }.toDouble() / alphaValues.size * 100)}% " +
                "max=${"%.3f".format(alphaValues.maxOrNull() ?: 0f)} " +
                "mean=${"%.3f".format(if (alphaValues.isEmpty()) 0.0 else alphaValues.average())}",
        )
        return built.first
    }

    /**
     * 显示 / 更新**云团粒子层**（"穹顶 + 粒子"混合方案的粒子那一半）。
     *
     * 只在模型实例变了（换天体 / 换落点格 / 换云量）时重建网格与实体；之后每帧只写
     * 旋转 + 基色 + 可见性，与云穹顶同一条生命周期。
     *
     * 没有贴图依赖：软边来自每片椭圆自己的顶点 alpha 环（见 `cloudPuffMeshModel`
     * 文件头的 A/B 数据），所以本函数不需要"等图集预热"这一档降级。
     *
     * @param model 云团扇形网格（壳半径已 bake 进顶点，无 UV）
     * @param rotation `ENU → Stage` 的旋转（与天空穹顶同一个）
     * @param red / green / blue 云基色（线性光 0–1，与云穹顶同一个值）
     * @return `false` = 世界不存在 / 一片云团都没烘出来 / 网格建失败（调用方照常跑，只是没有粒子层）
     */
    fun showCloudPuffs(model: MeshModel, rotation: FlightQuat, red: Float, green: Float, blue: Float): Boolean {
        val state = sharedWorld ?: return false
        // 一片都没烘出来（云量极低 / 方向全被筛掉）：没有可画的椭圆，直接降级
        if (model.positions.isEmpty()) return false
        val puffs =
            state.cloudPuffs?.takeIf { it.model === model }
                ?: buildCloudPuffs(state, model)
                ?: return false
        // 与云穹顶同一条：旋转写在实体上（两层必须共用同一个 ENU → Stage，否则地平线会错开）
        applyRotation(puffs.entity, rotation.toSdkQuat())
        puffs.setColor(red, green, blue)
        puffs.setVisible(true)
        puffShowCount++
        logPuffDebug("show", puffs, rotation)
        if (!puffProbeLogged) {
            puffProbeLogged = true
            val first = model.positions.first()
            val firstColor = model.colors?.firstOrNull()
            Log.i(
                TAG_PORTHOLE_SPACE,
                "T3-SKY: 云团粒子探针 顶点=${model.positions.size} 首片=(${first.x},${first.y},${first.z}) " +
                    "首片色=${firstColor} 可见=${puffs.isVisible} " +
                    "四元数=(${rotation.x},${rotation.y},${rotation.z},${rotation.w})",
            )
        }
        return true
    }

    /**
     * 隐藏云团粒子层（没进 T3 / 还没烘好 / 云层被调试开关关掉时调）。
     *
     * 只切可见性、不释放网格，与 [hideCloudDome] 同一条理由。
     */
    fun hideCloudPuffs() {
        puffHideCount++
        sharedWorld?.cloudPuffs?.setVisible(false)
        logPuffDebug("hide", sharedWorld?.cloudPuffs, null)
    }

    /**
     * 云团粒子层的诊断日志（2 s 一行）。
     *
     * 只记"调用到了没有 / 实体在不在 / 可见不可见"，不记每帧几何 —— 这条日志是为
     * BUG-0167 §18「云穹顶在画、云团零贡献」取证用的，取证完可以删（不影响任何行为）。
     *
     * @param action `show` 或 `hide`
     * @param dome 当前的云团实体；`null` = 世界或实体还不存在
     * @param rotation `ENU → Stage` 的旋转；`hide` 路径传 `null`
     */
    private fun logPuffDebug(action: String, dome: SkyDome?, rotation: FlightQuat?) {
        val now = System.nanoTime()
        if (puffDebugLastNanos != 0L && now - puffDebugLastNanos < PUFF_DEBUG_INTERVAL_NANOS) return
        puffDebugLastNanos = now
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PUFF-DBG $action 次数=show$puffShowCount/hide$puffHideCount " +
                "实体=${if (dome != null) "有" else "无"} " +
                "可见=${dome?.isVisible} 顶点数=${dome?.model?.positions?.size ?: 0} " +
                "四元数=${rotation?.let { "(${it.x},${it.y},${it.z},${it.w})" } ?: "-"}",
        )
    }

    /**
     * 建云团粒子层的网格与实体（世界级一份）。
     *
     * 与 [buildCloudDome] 共用 [buildDome]：网格 / 实体 / 挂载 / 日志的流程完全一致，
     * 差别只有实体工厂（粒子那份的网格是扇形椭圆，材质参数与云穹顶逐条相同）。
     *
     * @param state 世界级装配
     * @param model 云团网格模型
     * @return 建好的粒子层；失败时为 `null`（不抛，让底云照常画）
     */
    private fun buildCloudPuffs(
        state: SharedUniverseWorld,
        model: MeshModel,
    ): SkyDome? {
        releaseDome(state, state.cloudPuffs, cloudPuffMesh, "云团粒子旧网格")
        cloudPuffMesh = null
        state.cloudPuffs = null
        val built =
            buildDome(
                state = state,
                model = model,
                entityName = "CloudPuff",
                labelZh = "云团粒子层",
                degradeNoteZh = "底云照常画，只是云的边缘仍是网格折线",
                // 与云穹顶同一个材质配置，只换实体名（见 createCloudLayerEntity）
                createEntity = ::createCloudPuffEntity,
            ) ?: return null
        cloudPuffMesh = built.second
        state.cloudPuffs = built.first
        return built.first
    }

    /**
     * 显示 / 更新**地面天空太阳盘**（Phase 2.2）。
     *
     * 太阳盘的四边形网格由本类按 [directionEnu] 现建（方向 bake 进顶点），
     * 材质基色每帧写一次（太阳色 × 亮度），所以「太阳落山慢慢变暗」不触发重建；
     * 只有太阳方向变了（换落点 / 行星自转，几分钟量级）才重建网格。
     *
     * @param directionEnu 太阳方向（当地 ENU，`x = 东, y = 北, z = 上`；不要求单位化）
     * @param rotation `ENU → Stage` 的旋转（与天空穹顶同一个 `groundSkyLook.enuToStage`）
     * @param halfAngleDeg 太阳盘半角（度）；用 [com.spacetraveler.surface.SunDisk.HALF_ANGLE_DEG]
     * @param red / green / blue 太阳盘基色（线性光 0–1，已乘亮度）
     * @return `false` = 宇宙世界还不存在 / 网格建失败（调用方照常跑，只是没有太阳盘）
     */
    fun showSunDisk(
        directionEnu: Vec3,
        rotation: FlightQuat,
        halfAngleDeg: Float,
        red: Float,
        green: Float,
        blue: Float,
    ): Boolean {
        val state = sharedWorld ?: return false
        val normalized = directionEnu.normalized().let {
            if (it.lengthSquared() < 0.5f) Vec3.UP else it
        }
        val previous = sunDiskDirectionEnu
        val directionChanged =
            previous == null || Vec3.dot(previous, normalized) < STAR_GLARE_REBUILD_DOT
        val halfAngleChanged = abs(sunDiskHalfAngleDeg - halfAngleDeg) > STAR_GLARE_REBUILD_HALF_ANGLE_DEG

        if (sunDiskMesh == null || directionChanged || halfAngleChanged) {
            // **不用贴图**（BUG-0216）：绑基色贴图会让这个实体整批不画（平台行为，
            // 与云团粒子层同一张 A/B 表，见 `createSunDiskMeshModel` 的文件头）。
            // 圆面 / 亮边 / 外发光全部由这条扇面网格的顶点色承担。
            val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM) * 0.995f
            val model =
                createSunDiskMeshModel(
                    direction = normalized,
                    halfAngleDeg = halfAngleDeg.coerceAtLeast(0.01f),
                    radiusM = radiusM,
                    red = 1f,
                    green = 1f,
                    blue = 1f,
                )
            val existing = sunDiskMesh
            if (existing == null) {
                val mesh =
                    runCatching { createBodyImpostorMesh(model, radiusM) }
                        .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 地面太阳盘网格失败 -> ${it.message}") }
                        .getOrNull()
                        ?: return false
                sunDiskMesh = mesh
                val dome =
                    runCatching { createSunDiskEntity(mesh, model) }
                        .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 地面太阳盘实体建立失败 -> ${it.message}") }
                        .getOrNull()
                        ?: return false
                state.skyAnchor.addChild(dome.entity)
                // 地表档：太阳盘同样必须在地形之外，否则会被画到地面以上（BUG-0217 同一处设计）
                dome.setRadiusScale(skyLayerRadiusScale)
                state.sunDisk = dome
                // 一次性诊断行（V7 尾项 · T3 日盘取证）：2026-11-28 实测「实体在、画面一个像素都没有」，
                // 而这条日志当时只有 ENU 方向与半角，判不出是**姿态落到地平线下**还是**尺寸亚像素**。
                // 所以补三项：ENU→Stage 后的 Stage 方向（用来和 `surface world` 的 `forward=` 比夹角）、
                // 四边形半径（米）、以及材质基色（亮度为 0 时它本身就是黑的，与几何无关）。
                val stageDirection = rotation.rotate(normalized)
                // 顶点数与"四边形整宽"：区分候选 C（几何退化）。四边形 = 圆面 × BODY_HALO_SCALE，
                // 所以整宽约 `2 × atan(tan(半角) × 2.6)`；若这里读数与半角对不上，就是建模型时被跳过。
                val quadHalfWidthDeg =
                    Math.toDegrees(
                        kotlin.math.atan(
                            kotlin.math.tan(Math.toRadians(halfAngleDeg.toDouble())) * BODY_HALO_SCALE,
                        ),
                    )
                Log.i(
                    TAG_PORTHOLE_SPACE,
                    "SUN-DISK: 已装上 半角=${"%.3f".format(halfAngleDeg)}° 半径=${"%.2f".format(radiusM)}m " +
                        "顶点=${model.positions.size} 四边形=${"%.2f".format(quadHalfWidthDeg * 2)}° " +
                        "ENU=(${"%.3f".format(normalized.x)},${"%.3f".format(normalized.y)},${"%.3f".format(normalized.z)}) " +
                        "Stage=(${"%.3f".format(stageDirection.x)},${"%.3f".format(stageDirection.y)},${"%.3f".format(stageDirection.z)}) " +
                        "仰角=${"%.2f".format(Math.toDegrees(kotlin.math.asin(stageDirection.y.coerceIn(-1f, 1f)).toDouble()))}° " +
                        "基色=(${"%.3f".format(red)},${"%.3f".format(green)},${"%.3f".format(blue)})",
                )
            } else {
                // 换方向走原地重写网格（与恒星光斑同一条）：实体仍指向这个资源，无需重建
                runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
            }
            sunDiskDirectionEnu = normalized
            sunDiskHalfAngleDeg = halfAngleDeg
        }

        val dome = state.sunDisk ?: return false
        applyRotation(dome.entity, rotation.toSdkQuat())
        dome.setColor(red, green, blue)
        dome.setVisible(true)
        return true
    }

    /**
     * 隐藏地面天空太阳盘（离开 T3 贴地带 / 太阳落到地平线以下时调）。
     *
     * 只切可见性、不释放网格，与 [hideSkyDome] 同一条理由。
     *
     * ## 为什么这里要打"谁隐藏的"
     *
     * BUG-0216：T3 里这个实体的参数全对却一个像素都没有，而 `showSunDisk` 有**两个**调用方
     * （`SurfaceWorldRig.applySky` 与 `PortholeEditorHost` 的舱内 T3 路径）。只打"已装上"
     * 分不清"装上了又被同帧另一个所有者关掉"。所以只在**真的翻成隐藏**时打一行并附调用栈，
     * 且前 3 次之后不再附栈（若真出现两个所有者逐帧互抢，日志量会爆）。
     */
    fun hideSunDisk() {
        val dome = sharedWorld?.sunDisk ?: return
        if (!dome.isVisible) return
        hideSunDiskLogCount++
        Log.i(
            TAG_PORTHOLE_SPACE,
            "SUN-DISK: 被隐藏（第 $hideSunDiskLogCount 次）",
            if (hideSunDiskLogCount <= SUN_DISK_HIDE_STACK_TRACE_COUNT) Throwable("谁隐藏了太阳盘") else null,
        )
        dome.setVisible(false)
    }

    /** `hideSunDisk` 的累计次数（只用于节流"是否附调用栈"，见该函数注释）。 */
    private var hideSunDiskLogCount: Int = 0

    /** 当前是否有天体由 T3 地形接管（`true` = 贴地带内，巡航眩光应让位给地面太阳盘）。 */
    fun isTerrainActive(): Boolean = terrainOwnedBodyLabel != null

    /**
     * 窗外画面**归属读数**（只读，1 Hz 探针用）：各图层此刻到底有没有在画。
     *
     * ## 为什么需要它（2026-11-25，用户报"飞往火星时舷窗下半部还是地面"）
     *
     * 已有日志打的是**状态与指令**（`SURFACE-EXIT: 撤贴地所有权`、`T2 曲壳带 退出`、
     * `天空穹顶 收起`），它们只能证明"我们叫了清理"，**证明不了实体真的没画**。
     * 旧场景没清干净时两组事实会分叉，而分叉只存在于 ECS 里 —— 事后看日志全是"已撤"，
     * 画面上却还有一块地面，这种矛盾没有读数就只能靠重装复现去二分。
     *
     * 本函数读的是**实体自己的可见性**（GPU 窗面读 [PlanetSurfaceShaderSurface.isDiscVisible]，
     * 因为它的隐藏方式是"挪出视野"而不是切换 `isVisible`）。`曲壳带=关` 而 `T2窗面>0`
     * 就是"没闭环"的判据。
     *
     * @return 一行可 grep 的读数；一扇窗都没建时返回 `未建`
     */
    fun windowOwnershipProbe(): String {
        // 「世界」这一项必须打：贴地走的是 SurfaceStage 的无窗世界（只进 `universeWorlds`，
        // 不进 `sharedWorld`），`SharedUniverseWorld` 里的天穹 / 云 / 太阳盘都读不到。
        // 少了这一项会把"这层本来就没有"误判成"这层被撤掉了"。
        val state = sharedWorld
        val worldText =
            when {
                state != null -> "共享"
                universeWorlds.isNotEmpty() -> "无窗(${universeWorlds.size})"
                else -> "无"
            }
        // T2 逐窗计数：CPU 四边形读实体可见性，GPU 窗面读它自己的记录值（见函数注释）
        val t2Windows =
            skyRigs.count { rig ->
                rig.surface?.let { isEntityVisible(it.entity) } == true ||
                    rig.shaderSurface?.isDiscVisible == true
            }
        val dustWindows = skyRigs.count { rig -> rig.dust?.let { isEntityVisible(it) } == true }
        // 贴地点缀层只有在共享世界里才有实体：没有就把四项写成 `-`（不是"关"）
        fun layer(visible: Boolean?): String =
            when (visible) {
                null -> "-"
                true -> "开"
                false -> "关"
            }
        return "世界=$worldText 曲壳带=${if (hasSurfaceView()) "开" else "关"} 窗面=${t2Windows}扇" +
            " T3=${if (isTerrainActive()) "接管" else "无"}" +
            " 天穹=${layer(state?.dome?.isVisible)}" +
            " 云穹=${layer(state?.cloudDome?.isVisible)}" +
            " 云团=${layer(state?.cloudPuffs?.isVisible)}" +
            " 太阳盘=${layer(state?.sunDisk?.isVisible)}" +
            " 星尘=${dustWindows}扇"
    }

    /**
     * 天穹实体的调试读数（`surface world` 末尾追加）。
     *
     * 为什么单独一条：`windowOwnershipProbe()` 只回答"应用层认为它可见吗"，
     * 而"零像素"的三种常见形态（实体被剔除 / 缩放到 0 / 父层级丢了）在那一行里
     * 都看不出来。2026-11-28 排查"天穹=开 但 dome on/off 差 0.00"时补的。
     *
     * @return 一行读数；没有穹顶时返回 `穹顶=未建`
     */
    fun skyDomeDebugLine(): String {
        val dome = sharedWorld?.dome ?: return "穹顶=未建"
        return "穹顶[${dome.describeDebug()} 层缩放=${"%.3f".format(skyLayerRadiusScale)}" +
            " 天球=${"%.1f".format(skyRadiusM)}m]"
    }

    /**
     * 退出 **T2 曲壳带**：隐藏窗面四边形（保留贴图与材质，下一次进带不用重建）。
     *
     * 贴图不在这里关：它只占几十 KB，而反复 `TextureResource.create` 会把渲染池
     * 切成碎片（KB C30）。真正的释放统一在 [dispose]。
     */
    /**
     * T2 窗面这一帧的**覆盖度**（0 = 完全看不见，1 = 不透明地盖满整窗）。
     *
     * ## 谁读它（起飞侧的层交接）
     *
     * `PortholeEditorHost.advanceTerrainBand` 在"视距门刚关"的那几帧会拿它当
     * **新层就位**的判据：只有窗面盖满了才允许把地形收掉（KSP / Cesium 的
     * "旧层等新层淡入完再退"，`changes/2026-11-30-ground-draw-ceiling-100km.md` §7）。
     * 在它到 1 之前，星空 + 地形的背板必须留着，否则那一帧是"两层都不满"——肉眼就是闪一下。
     *
     * ## 为什么它等于 CPU 斜坡的 alpha
     *
     * - CPU 四边形：`Slot.setOpacity` 就是这条斜坡，alpha 即真实不透明度；
     * - GPU 窗面：平台拿不到可变 alpha（KB 06 §4.0.4.2），但那条路在画时会把斜坡
     *   `snapTo(1)`（见 `surfaceViewFade` 的注释）—— 所以"GPU 在画"自然表现为 1；
     * - 贴图还没建好（首帧光栅 800–919 ms）：`cpuQuadDrawn` 为假 ⇒ 目标 0 ⇒ 读到 0，
     *   上层因此继续留地形。这正是我们要的：**没内容时不退旧层**。
     *
     * @return 0..1；窗面未激活时为 0
     */
    fun surfaceViewCoverage(): Float {
        if (!surfaceViewActive) return 0f
        return surfaceViewFade.alpha
    }

    fun hideSurfaceView() {
        // 只认**是否在画**，不认"实体还在不在"：窗面实体是刻意留着复用的（见下方注释），
        // 用 `rig.surface != null` 当"还在显示"的判据会让带外的每一次调用都走完整段清理
        // 并打一行日志 —— 目标离开曲壳带之后 `advanceSurfaceShellBand` 每帧调这条，
        // 实测刷到 10+ 行/秒，把 `SURFACE-EXIT` / `SURFACE-GATE` 全淹掉（BUG-0128）。
        if (!surfaceViewActive) return
        surfaceViewActive = false
        surfaceViewBodyLabel = null
        // 交接门归零：下一次进带要按"新的一轮交接"重新确认连续帧数
        t2TakeoverGate.reset()
        lastT2TakeoverReadout = null
        gpuSurfaceWindowIds.clear()
        sunElevationCosByWindow.clear()
        // 曲壳带退出：淡化斜坡归零（下一轮进带重新从 0 淡入）。
        // 不归零的话，第二次进带会以"上一轮残留的满强度"起步 —— 又是一次硬切。
        surfaceViewFade.snapTo(0f)
        lastSurfaceFadeNanos = 0L
        skyRigs.forEach { rig -> rig.surface?.slot?.setOpacity(1f) }
        lastSurfaceViewRasterNanos = Long.MIN_VALUE
        surfaceViewFirstFramePending = true
        lastSurfaceViewReadout = null
        surfaceRasterNanosByWindow.clear()
        surfaceRasterFrameByWindow.clear()
        lastFootprintByWindow.clear()
        gpuGateReasonByWindow.clear()
        // 在途分片同样作废：它们冻结的是"还在带内"的几何，重进带后要按新几何重画
        surfaceRenderTasks.clear()
        // `surfaceTextureBodyLabel` **不清**：同一颗天体离开再回来时，贴图槽里的图仍然有效
        // （内容属于它、只是这一刻不该显示），清了就白付一次 800–919 ms 的贴图重建。
        skyRigs.forEach { rig -> rig.surface?.let { setEntityVisible(it.entity, false) } }
        // GPU 版同样收起来：它没有贴图要留，直接挪到视野外即可（保留实体，重进带不重建）
        skyRigs.forEach { rig -> rig.shaderSurface?.setVisible(false) }
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-VIEW: 曲壳带窗面已隐藏（退回贴片 / 球面代理）")
    }

    /** 窗外当前是否在画 T2 曲壳带（日志与调试用）。 */
    fun hasSurfaceView(): Boolean =
        skyRigs.any { it.surface != null || it.shaderSurface != null } && surfaceViewActive

    /**
     * 「天体表面世界」现在还有没有**任何**场景内容（实体或资源）。
     *
     * 与 [hasSurfaceView] 的区别：那个回答"这一刻在不在画"，本函数回答"拆场之后还有没有东西可拆"。
     * 拆场排队用它当判据 —— 已经拆干净（`false`）就不必再排队，否则会在太空里每 2 s 排一次空队。
     *
     * 只统计表面世界自己的东西：T2 窗面（CPU / GPU 两条路）、共享窗面网格、天空四件。
     * 星点 / 深空 / 天球底图属于更高尺度，不算在这里（拆错了会把整片星空带走）。
     */
    fun hasSurfaceWorldContent(): Boolean {
        if (surfaceViewQuadMesh != null) return true
        if (skyRigs.any { it.surface != null || it.shaderSurface != null }) return true
        val state = sharedWorld ?: return false
        return state.dome != null || state.cloudDome != null ||
            state.cloudPuffs != null || state.airDome != null || state.sunDisk != null
    }

    /**
     * **销毁**「天体表面世界」的全部场景：T2 曲壳带窗面 + 地面天空四件（天穹 / 云穹 / 云团 / 太阳盘）。
     *
     * ## 与 [hideSurfaceView] 的分工（2026-11-25，负责人要求）
     *
     * | | [hideSurfaceView] | 本函数 |
     * | --- | --- | --- |
     * | 什么时候用 | 带内的临时收起（换画法、视距不够的上一帧） | **离开这个天文尺度**时 |
     * | 做什么 | 置不可见 / 挪到视野外，资源留着 | 摘实体 + `close()` 网格 / 材质 / 贴图 |
     * | 再进来的代价 | 0（一帧的事） | 重建（天穹 / 云穹 / 云团 / 太阳盘各约 0.5 s） |
     *
     * 负责人口径：「离开天体表面世界就销毁地形场景，而不是 isVisible 切换」。
     * 身份（`bodyPath`）不在这里保存 —— 它由调用方持有，场景一律按身份重建（ADR-0018）。
     *
     * ## 为什么连"世界级一份"的穹顶也拆
     *
     * 天穹 / 云穹 / 云团 / 太阳盘只属于**表面世界**：在太空里它们一件都不该存在。
     * 留着它们的代价不只是显存，还有"下一次落地时看得见上一颗天体的天空色"这类残留
     * （`SkyDome` 的基色是逐天体写的，实体留着就有被重新显示出来的机会）。
     *
     * @param reason 日志用：哪条路径拆的（出带超时 / 跃迁 / 飞出星系）
     * @return 一行读数（窗面数 / 天空件数），给组合根拼进 `世界拆场` 日志
     */
    fun disposeSurfaceWorld(reason: String): String {
        var windows = 0
        skyRigs.forEach { rig ->
            rig.surface?.let { entry ->
                runCatching { rig.world.removeChild(entry.entity) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SURFACE-DISPOSE: 摘窗面实体失败 -> ${it.message}") }
                runCatching { entry.slot.close() }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SURFACE-DISPOSE: 关窗面失败 -> ${it.message}") }
                windows++
            }
            rig.surface = null
            rig.shaderSurface?.let { surface ->
                runCatching { surface.close() }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SURFACE-DISPOSE: 关 GPU 窗面失败 -> ${it.message}") }
                windows++
            }
            rig.shaderSurface = null
        }
        var skyPieces = 0
        val state = sharedWorld
        if (state != null) {
            state.dome?.let {
                releaseDome(state, it, atmosphereDomeMesh, "地面天空穹顶网格（拆场）")
                skyPieces++
            }
            atmosphereDomeMesh = null
            state.dome = null
            state.cloudDome?.let {
                releaseDome(state, it, cloudDomeMesh, "地面天空云穹顶网格（拆场）")
                skyPieces++
            }
            cloudDomeMesh = null
            state.cloudDome = null
            state.cloudPuffs?.let {
                releaseDome(state, it, cloudPuffMesh, "云团粒子层网格（拆场）")
                skyPieces++
            }
            cloudPuffMesh = null
            state.cloudPuffs = null
            state.airDome?.let {
                releaseDome(state, it, airDomeMesh, "空气透视层网格（拆场）")
                skyPieces++
            }
            airDomeMesh = null
            state.airDome = null
            state.sunDisk?.let {
                releaseDome(state, it, sunDiskMesh, "地面太阳盘网格（拆场）")
                skyPieces++
            }
            sunDiskMesh = null
            state.sunDisk = null
            // 方向 / 半角一并清：留着的话下一次 `showSunDisk` 会以为"方向没变"，不重建网格
            sunDiskDirectionEnu = null
            sunDiskHalfAngleDeg = -1f
        }
        // 共享窗面网格：所有窗都用它，拆场时必须一起关（否则每拆一次漏一份）
        surfaceViewQuadMesh?.let { closeQuietly(it, "曲壳带窗面网格（拆场）") }
        surfaceViewQuadMesh = null
        // 记账归零：下一次进带按"新的一轮"重新交接
        surfaceViewActive = false
        surfaceViewBodyLabel = null
        surfaceTextureBodyLabel = null
        surfaceViewFirstFramePending = true
        lastSurfaceViewRasterNanos = Long.MIN_VALUE
        lastSurfaceViewReadout = null
        surfaceRasterNanosByWindow.clear()
        surfaceRasterFrameByWindow.clear()
        lastFootprintByWindow.clear()
        gpuGateReasonByWindow.clear()
        gpuSurfaceWindowIds.clear()
        sunElevationCosByWindow.clear()
        surfaceRenderTasks.clear()
        t2TakeoverGate.reset()
        lastT2TakeoverReadout = null
        surfaceViewFade.snapTo(0f)
        lastSurfaceFadeNanos = 0L
        val readout = "T2窗面=${windows}件 天空件=${skyPieces}件"
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-DISPOSE: 表面世界已销毁（$reason）$readout")
        return readout
    }

    /**
     * 切换产品舷窗的 **GPU 窗面**（`surface gpu product on|off`），返回切换后的状态。
     *
     * 置 `false` 时立刻把已有的着色器窗面挪出视野，下一帧起由 CPU 光栅接管 ——
     * 两侧用的是同一份外观与同一颗天体，所以 A/B 只差画法。
     *
     * @param enabled `true` = 允许 GPU 接管（默认）；`false` = 全部走 CPU
     * @return 切换后的状态
     */
    fun setProductShaderSurfaceEnabled(enabled: Boolean): Boolean {
        productShaderSurfaceEnabled = enabled
        if (!enabled) skyRigs.forEach { rig -> rig.shaderSurface?.setVisible(false) }
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-VIEW: 产品 GPU 窗面 ${if (enabled) "开" else "关"}")
        return productShaderSurfaceEnabled
    }

    /** 产品舷窗当前是否允许 GPU 窗面（调试读数用）。 */
    fun isProductShaderSurfaceEnabled(): Boolean = productShaderSurfaceEnabled

    /**
     * 给**产品舷窗**（真实 T2 窗面）的着色器写入 `debugMode` 端口。
     *
     * ## 为什么必须能写产品路径
     *
     * 调试探针（`PlanetSurfaceGpuProbe`）是另一块四边形、另一套参数：它能把着色器
     * 每一档单独跑通，但**不能回答**"这一扇窗为什么发白"——窗面的问题只在窗面自己的
     * 那组端口值上。2026-11-18 T2 地球舷窗发白的排查里，探针全绿而产品窗面依旧是白的，
     * 两条路必须能分别体检。
     *
     * 档位语义与探针完全一致（0 正常 / 1 命中二元 / 2 法线 / 3 天空 / 4 品红 /
     * 5 参数体检 / 6 太阳方向 / 7 云量 / 8 命中距离 / 9 陆地细节），见
     * `planetSurfaceLite.glsl` 的主函数。
     *
     * @param mode 档位（0–9，超范围在窗面内部夹住）
     * @return 一行回执；当前没有任何在画的 GPU 窗面时返回 `null`
     */
    fun setProductShaderDebugMode(mode: Float): String? {
        // 圆面（ADR-0026 Phase B）也算"产品窗面"：外部视角下窗里画的是它，
        // 只写 T2 四边形会让这一档调试在 12°–27° 完全没有反应（取证会误判成"档位坏了"）。
        val surfaces =
            skyRigs.mapNotNull { it.shaderSurface } +
                worldRigs.flatMap { rig -> rig.planetDiscs.values }
        if (surfaces.isEmpty()) return null
        val written = surfaces.count { it.setDebugMode(mode) }
        return "产品窗面 debugMode=$mode（写上 $written/${surfaces.size} 块）"
    }

    /**
     * 天球圆面外圈**临边大气光晕**的总开关（`surface gpu halo on|off`）。
     *
     * ## 为什么要留这个开关
     *
     * 光晕是加法层，它和圆面里那条临边大气（`psApplyLimbHaze`）在剪影处相接：
     * 观感好不好、有没有过曝、夜面那一圈该不该亮，只能靠同帧 A/B 判
     * （两次启动之间房间亮度不同，跨启动比像素不成立）。
     *
     * 只有**有大气**的圆面才有光晕件；关掉时圆面照画。
     *
     * @return 一行回执（没有任何圆面时返回 `null`）
     */
    fun setSkyDiscHaloEnabled(enabled: Boolean): String? {
        skyDiscHaloEnabled = enabled
        val discs = worldRigs.flatMap { rig -> rig.planetDiscs.values }
        if (discs.isEmpty()) return null
        val withHalo = discs.count { it.setLimbHaloEnabled(enabled) }
        val result =
            "SURFACE-HALO: 临边光晕 ${if (enabled) "开" else "关"}" +
                "（有光晕的圆面 $withHalo/${discs.size} 块）"
        Log.i(TAG_PORTHOLE_SPACE, result)
        return result
    }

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
     * 让**逐像素窗面四边形**安全接管这颗天体所需的最小物理半角（度）；`null` = 没有窗能被它盖满。
     *
     * ## 为什么需要它（ADR-0026）
     *
     * T2 四边形是不透明的，只有当"天体圆面铺满整窗"时才能接管 —— 否则圆面外面的像素
     * 会被画成一片假大气（`psSky`），把星空糊掉。判据本体在
     * [com.spacetraveler.surface.SurfaceQuadCoverage]（纯函数），这里只负责把
     * 本帧的**窗位姿 + 眼位 + 天球姿态**喂进去。
     *
     * ## 为什么要取各窗的最小值
     *
     * 接管状态是**天体级**的（`SurfaceHandoverLatch` 只有一个），而同一颗天体可能同时
     * 落在两扇窗里：只要**有一扇**窗能被盖满，四边形就是安全的（另一扇窗看到的也是同一份几何）。
     * 取最小值 = 最宽松的那扇窗说了算，与"注视锥里有没有哪扇窗看得见"同一条口径。
     *
     * @param skyDirection 天球未旋转系里眼 → 天体中心的单位方向（`SkyBody.direction`）
     * @return 所需半角（度）；没有窗 / 窗面位姿缺失 / 眼贴在窗面上时返回 `null`（保持原判据）
     */
    fun surfaceQuadCoverageDeg(skyDirection: Vec3): Double? {
        if (skyRigs.isEmpty()) return null
        val skyToStage = effectiveSkyRotation ?: FlightQuat.IDENTITY
        val stageDirection = SkyFrameGeometry.stageDirection(skyDirection, skyToStage).toDoubleVec3()
        val eye = eyeWorldM.toDoubleVec3()
        var requiredDegrees = Double.MAX_VALUE
        skyRigs.forEach { rig ->
            val viewport = rig.viewport ?: return@forEach
            val offAxis = SurfaceQuadCoverage.offAxisDeg(viewport, stageDirection)
            val windowAngle = SurfaceQuadCoverage.maxWindowAngleDeg(viewport, eye)
            val required = SurfaceQuadCoverage.requiredHalfAngleDeg(offAxis, windowAngle)
            if (required < requiredDegrees) requiredDegrees = required
        }
        return if (requiredDegrees == Double.MAX_VALUE) null else requiredDegrees
    }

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
        rig.world.addChild(entity)
        // 注意：**不进** rotatingEntities —— 图像按 Stage 位姿算，跟着天球转会立刻错位
        val entry = SurfaceWindowEntry(entity, slot)
        // 建件那一帧就把位姿写上（大小 / 中心用**当前** viewport，不是建 rig 时的副本）
        applySurfaceWindowTransform(entry, rig, viewport)
        rig.surface = entry
        return entry
    }

    /**
     * 把**当前**窗面位姿写进 T2 四边形实体的变换（位置 / 朝向 / 尺寸）。
     *
     * ## 为什么不能只在建件时写一次
     *
     * `ensureSurfaceWindowEntry` 拿到的 viewport 在窗口重建那一刻就被拍下来了：
     * 玩家之后用平板把窗拉大 / 缩小、拖到别的方位，布置流程在启动后再排一次整墙窗，
     * 或者窗所在的墙换掉时，四边形都会停在旧尺寸与旧中心上。表现有两种（都会出现）：
     *
     * - 四边形比窗**小** ⇒ 窗内边缘露出一圈星空 / 窗面，画面像"天体嵌在一块悬空的板里"；
     * - 四边形比窗**大** ⇒ 地表溢出到窗框与墙皮上。
     *
     * ## 判据为什么是整份位姿
     *
     * 只比宽高挡不住"拖动"与"换墙"：那两种变化里尺寸不变而中心 / 朝向变了。
     * [WindowViewport] 是 data class，整份比较即可，写一次之后稳态零开销。
     *
     * @param entry 这扇窗的 T2 四边形
     * @param rig 窗所属的天空装配（只用来取世界原点）
     * @param viewport 本帧的窗面位姿（Stage 米）
     */
    private fun applySurfaceWindowTransform(
        entry: SurfaceWindowEntry,
        rig: SkyRig,
        viewport: WindowViewport,
    ) {
        if (entry.appliedViewport == viewport) return
        entry.appliedViewport = viewport
        val transform = entry.entity.components[TransformComponent::class.java] ?: return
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
        // 世界根在 Stage 原点 ⇒ 世界局部坐标 = Stage 坐标，直接用窗面中心。
        // 旧实现在窗心建世界，所以这里是 `Vector3.ZERO`（共享世界后必须改，否则
        // 所有窗的曲壳带四边形都会叠在房间原点、只剩最后一张可见）。
        transform.setPosition((viewport.centerM.toVec3() - rig.worldState.originM).toVector3())
        runCatching { transform.setQuaternion(basis.toSdkQuat()) }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SURFACE-VIEW: 写四边形朝向失败 -> ${it.message}") }
        transform.setScaleVector(
            Vector3(
                (2.0 * viewport.halfWidthM).toFloat(),
                (2.0 * viewport.halfHeightM).toFloat(),
                1f,
            ),
        )
        Log.i(
            TAG_PORTHOLE_SPACE,
            "SURFACE-VIEW: 曲壳带窗面按窗位姿摆放 窗=${rig.windowId} " +
                "半宽=${"%.2f".format(viewport.halfWidthM)} 半高=${"%.2f".format(viewport.halfHeightM)} " +
                "中心=(${"%.2f".format(viewport.centerM.x)}, ${"%.2f".format(viewport.centerM.y)}, " +
                "${"%.2f".format(viewport.centerM.z)})",
        )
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
        // T0 地球圆面按观察者重烘：**必须在门控之前**，因为它与网格门控无关
        // （门控只管几何，圆面半球是贴图内容；挡掉网格的那些帧照样可能转了十几度）
        requestEarthDiscRefresh(bodies)
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM)
        // 门控在**建模型之前**：`createBodyImpostorMeshModel` 本身也要几毫秒，
        // 决定跳过就该整段跳过。判据与阈值见 `SkyBodyImpostorGate` 的类注释
        // （超巡平飞时约 96% 的帧可以挡掉，因为视差角只有 0.002°/帧）。
        val keys = bodies.map { it.toImpostorKey() }
        if (!bodyImpostorGate.shouldRebuild(keys, radiusM)) {
            // 没换网格不等于没事做：窗是新建的、或网格刚在别处建好时仍要补挂，
            // 漏掉这两个状态会导致"新开一扇窗看不到任何天体"（BUG-0064 同族）。
            worldRigs.forEach { attachBodyImpostorIfReady(it) }
            worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, true) } }
            return
        }
        val model = perfTrace("ST/skyImpostorModel") { createBodyImpostorMeshModel(bodies, radiusM, discAtlas = discAtlasEnabled()) }
        logBodyImpostorRebuild(bodies, model, radiusM)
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
            if (mesh == null) {
                // 门控已经把本帧的键记为"已烘"，建失败必须作废，否则下一帧会被自己挡掉、
                // 天体层永远建不出来（表现为"窗外一颗天体都没有"，而且每帧都"很便宜"）
                bodyImpostorGate.reset()
                return
            }
            bodyImpostorMesh = mesh
            worldRigs.forEach { attachBodyImpostorIfReady(it) }
        } else {
            perfTrace("ST/skyImpostorSwap") {
                runCatching { existing.replaceWithMeshModel(model, bodyImpostorBoundingBox(radiusM)) }
                    .onFailure {
                        // 同理：替换失败时下次必须重试，不能拿本帧的签名当"已烘"
                        bodyImpostorGate.reset()
                        Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 巡航行星网格替换失败 -> ${it.message}")
                    }
            }
            worldRigs.forEach { attachBodyImpostorIfReady(it) }
        }
        worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, true) } }
    }

    /**
     * 按本帧画在窗外的天体，请求把**地球圆面**重烘成"正对观察者的那半球"。
     *
     * ## 为什么要从 impostor 列表里找地球
     *
     * 只有地球走 `BodyDiscSkin.EARTH` 槽（真实反照率），也只有它的贴图内容依赖观察者；
     * 通用槽是中心对称的径向渐变，转不转半张图看不出来。所以这里一旦找不到地球，
     * 整段就是一次 `firstOrNull` 的代价。
     *
     * ## 方向取 `-direction`
     *
     * [SkyBody.direction] 是"从观察者指向球心"（天球未旋转系），而圆面烘的是
     * "球心指向观察者"的半球 —��� 所以取反。**必须与 T1 球面代理取色用的方向是同一个系**
     * （`SphereProxy` 的顶点方向就在这个天球未旋转系里），否则两层又会各画一个半球。
     *
     * @param bodies 本帧窗外的天体（含地球时才会触发）
     */
    private fun requestEarthDiscRefresh(bodies: List<SkyBody>) {
        val refresher = earthDiscRefresher ?: return
        val earth = bodies.firstOrNull { it.discSkin == BodyDiscSkin.EARTH } ?: return
        val direction = earth.direction
        // 天球系的观察基：`phaseBasisOf(−direction)` 与圆面四边形（`BodyImpostorMesh.discBasisOf`）
        // 用的是同一份构造，所以贴图的 u / v 与四边形严格对应。
        val skyBasis =
            phaseBasisOf(
                DoubleVec3(
                    -direction.x.toDouble(),
                    -direction.y.toDouble(),
                    -direction.z.toDouble(),
                ),
            )
        // 再整体映射到天体固定系：皮肤 / 经纬度只认这个系（BUG-0149 根因 C）
        refresher.request(skyToBodyFrameOf().basisToBody(skyBasis), earthCloud)
    }

    /**
     * 新地球圆面图集烘好了：把每个窗的天体材质换绑过去（**主线程**）。
     *
     * ## 换绑顺序不能反
     *
     * `setBaseColorTexture(new)` 然后 `close(old)`。写反了会关掉正在被材质引用的贴图
     * （画面变白 / 变黑，日志里看不出原因）；漏了 `close` 会每 10° 漏 512 KB 显存
     * （与 `SurfaceWindowMaterialSlot` 同一套纪律，BUG-0112 / 0115）。
     *
     * ## 贴图必须钉成全局资源
     *
     * 同一张图集被交给**每个窗**的天体材质，平台在实体回收时会连带关掉挂着的贴图
     * （BUG-0112 实测）。所以先 `toGlobal()`，把生命周期从"某个实体"提到"进程"。
     *
     * 换绑失败会让异常冒到 [EarthDiscRefresher] 的 `onTextureReady` 调用点：
     * 那边负责关掉这张没人用的新图并记日志（这里不吞异常，否则新图会漏）。
     *
     * @param texture 新图集（调用方移交所有权）
     * @param view 它对应的观察基（用于记录"已生效的方向"）
     */
    private fun applyEarthDiscAtlas(texture: TextureResource, view: PhaseBasis, cloud: DiscCloudInput?) {
        if (disposed) {
            runCatching { texture.close() }
            return
        }
        runCatching { texture.toGlobal() }
            .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 地球圆面图集转全局资源失败 -> ${it.message}") }
        val material = bodyImpostorMaterial
        if (material == null) {
            // 天体实体还没建出来：把新图留作"下一次挂载用"，不重试（否则每帧重烘）。
            // 画面此时还没有圆面，所以推迟一拍没有任何可见代价。
            val previous = currentBodyDiscTexture
            currentBodyDiscTexture = texture
            previous?.let { runCatching { it.close() } }
            earthDiscRefresher?.noteApplied(view, cloud)
            Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 地球圆面重烘就绪（天体实体未建，留待挂载）中心=${view.outward.describe(2)}")
            return
        }
        val previous = currentBodyDiscTexture
        // 抛异常时由 refresher 关掉 texture 并记日志：这里不做 runCatching。
        // 守卫只为"这张图在排队期间已被关掉"这一种情况兜底（见 `TextureBinding`）。
        if (!com.spacetraveler.platform.TextureBinding.bindBaseColor(material, texture, "地球圆面图集")) {
            if (texture !== previous) runCatching { texture.close() }
            return
        }
        currentBodyDiscTexture = texture
        // 旧图集上一帧也交给过材质，队列里可能还有一次异步写入 ⇒ 延迟退役
        if (previous !== texture) com.spacetraveler.platform.TextureBinding.retire(previous, "圆面图集退役")
        earthDiscRefresher?.noteApplied(view, cloud)
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 地球圆面重烘生效 中心=${view.outward.describe(2)} 累计=${earthDiscRefresher?.bakeCount}",
        )
    }

    /**
     * 天体层重建时的取证行（每次真正重建只打一行）。
     *
     * ## 为什么必须有这一行
     *
     * 天体层的观感只能靠人眼看（KB C20：空间层截图不可靠），而"地球圆面是不是真的用了
     * 真实反照率"取决于三件**看不见**的东西：槽位是否分到 `EARTH`、UV 是否按图集平移、
     * 顶点色是不是已经被换成白。三者任何一处错，症状都是"一颗深蓝色的球"，
     * 与"相位是夜面""贴图没上传好"完全一样，只能靠这行区分。
     *
     * @param bodies 本次建网格用到的天体表
     * @param model 刚建好的网格模型（顶点数 0 说明整层是空的）
     * @param radiusM 四边形所在球半径（米）
     */
    private fun logBodyImpostorRebuild(bodies: List<SkyBody>, model: MeshModel, radiusM: Float) {
        val earth = bodies.firstOrNull { it.discSkin == BodyDiscSkin.EARTH }
        val earthSlotCount = bodies.count { it.discSkin == BodyDiscSkin.EARTH }
        // 顶点色必须从**网格**里读：`SkyBody` 上的 tint 只是生成侧输入，
        // 地球槽会在 `createBodyImpostorMeshModel` 里被换成白（见该函数的 bakeCarriesAlbedo）。
        // 曾经这里打的是 `SkyBody.red`，日志显示 0.29/0.31/0.34 而画面已经是白 ——
        // 拿它判断"顶点色到底是不是白"会得出相反的结论。
        val earthIndex = bodies.indexOfFirst { it.discSkin == BodyDiscSkin.EARTH }
        val earthVertexColor = model.colors?.getOrNull(earthIndex * 4)
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 天体层重建 天体数=${bodies.size} 顶点=${model.positions.size} 半径=${radiusM.round2()}m" +
                " 图集=${discAtlasEnabled()} 地球槽=$earthSlotCount 真实皮肤=${earthSkin != null}" +
                " 槽位=${bodyDiscSlotSummary(bodies)}" +
                earth?.let {
                    " 地球半角=${"%.2f".format(Locale.US, it.halfAngleDegrees)}°" +
                        earthVertexColor?.let { color ->
                            " 地球顶点色=${"%.2f".format(Locale.US, color.red)}/" +
                                "${"%.2f".format(Locale.US, color.green)}/${"%.2f".format(Locale.US, color.blue)}"
                        }.orEmpty() +
                        " 地球相位=${it.sunDirectionStage != null}"
                }.orEmpty(),
        )
    }

    /**
     * 天体层重建日志里的「哪颗天体走了哪个图集槽」摘要。
     *
     * ## 为什么要有这一行
     *
     * 「气巨应该走条带槽」这条规则原来只体现在**画面**上：槽位没分对时症状是
     * 「圆面是一团灰 / 颜色不对」，与「贴图没上传好」「相位算成夜面」完全同形，
     * 人眼（甚至截图）都分不开。所以把**路由结果**直接打出来：
     * 走错槽时这一行就是判据，不必再去猜画面。
     *
     * 只列半角最大的 3 颗：一个系统有 14 个天体，全列会让这行淹没在日志里；
     * 而角径小的天体在窗面上只有几个像素，本来也无法肉眼区分槽位。
     *
     * @param bodies 本次建网格的天体表
     * @return 形如 `木星:GAS_GIANT 地球:EARTH 月球:DESERT`；没有够大的天体时是 `-`
     */
    private fun bodyDiscSlotSummary(bodies: List<SkyBody>): String =
        bodies
            .sortedByDescending { it.halfAngleDegrees }
            .take(DISC_SLOT_SUMMARY_BODY_COUNT)
            .joinToString(" ") { "${it.label}:${it.discSkin.name}" }
            .ifEmpty { "-" }

    /**
     * 把天体画成 impostor 四边形（原 [showSkyBodies] 的实现，只服务"小角径"情形）。
     *
     * @param bodies 天体列表（主星在前）
     */
    private fun showBodyImpostors(bodies: List<SkyBody>) {
        // 从"星体球"切回四边形时，球会留在窗外一整块挡住画面
        detachStarLayer()
        skyBodies = bodies
        // 这条路径也是"窗外有地球圆面"的一种（到站 / 换系统的一次性重挂）：
        // 圆面半球同样要按当下观察者重烘，否则换目标之后又会停在旧半球
        requestEarthDiscRefresh(bodies)
        // 这条路径是"到站 / 换系统"的一次性重挂，必须无条件重建，所以门控先忘掉旧签名
        bodyImpostorGate.reset()
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM)
        // 模型建一次、两处共用：既喂给平台，也用来打"到底画了多少几何"的日志。
        // 天体层能不能看见只能靠人眼（KB C20），所以顶点数与首个天体的视直径必须留在日志里：
        // 下次报"前方没有天体"时，先看这行是"没画出来"还是"画小了"
        val model = createBodyImpostorMeshModel(bodies, radiusM, discAtlas = discAtlasEnabled())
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
    /**
     * 中子星磁轴在**天球坐标**里的方向：与来船方向垂直，方位由天体种子定。
     *
     * 与来船方向垂直 = 抵达时看到的是**磁赤道视角**：两条射流分列本体两侧，
     * 本体只占中间一小块（子项目 `DescentScene.shellLanding` 的构图）。
     * 如果让磁轴随机指，有一半概率"射流正对镜头"，那会退化成一根迎面顶来的管子。
     *
     * @param direction 天体在天球坐标里的方向（= 抵达时来船方向的反向）
     * @param seed 天体种子（`starSeedOf(label)`），保证同一颗星每次都是同一个侧向
     */
    private fun jetAxisSkyOf(direction: Vec3, seed: Long): Vector3 {
        val phase = ((seed ushr 16) and 0xFFFFL) / 65_536.0 * 2.0 * PI
        val axis =
            CompactStructure.equatorViewAxis(
                DoubleVec3(direction.x.toDouble(), direction.y.toDouble(), direction.z.toDouble()),
                phase,
            )
        return axis.toVector3()
    }

    private fun showCenterBodySphere(body: SkyBody) {
        // 退避期直接返回：上一轮已经失败，窗外挂着 impostor 纸板，再喊一遍只会重复失败
        if (starLayerRetryAtMs > 0L && nowMilliseconds() < starLayerRetryAtMs) return
        val direction = body.direction
        if (direction.lengthSquared() < 0.5f) return
        starBody = body
        // 到站后再挂球（新开窗 / 换窗）：透镜已经该生效，挂完就得让星空跟着扭曲，
        // 否则补建出来的星点与"这一刻的黑洞"对不上
        refreshSkyLens()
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
            scheduleStarLayerRetry()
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
                            discMesh = resources.discMesh,
                            coronaMesh = resources.coronaMesh,
                            surfaceTexture = resources.surfaceTexture,
                            coronaTexture = resources.coronaTexture,
                            photosphereColor = resources.surface.appearance.baseColor,
                            glowColor = resources.surface.glowColor,
                            glowEdgeRatio = resources.coronaEdgeRatio,
                            approach = approach,
                            starSkyDirection = direction.toVector3(),
                            skyRootWorldM = rig.anchorWorldM.toVector3(),
                            eyeWorldM = eye.toVector3(),
                            approachProgress = starApproachProgress,
                            // 黑洞要双层光晕才能做交叉淡化流转；恒星 / 中子星省一次 draw call
                            glowCrossfade =
                                resources.surface.style == CenterBodySurfaceStyle.ACCRETION_SHADOW,
                            // 圆面外结构（日珥）：只有光球类表面且真正活跃的恒星才有贴图
                            limbTexture = resources.limbTexture,
                            limbColor =
                                resources.limbTexture?.let {
                                    limbGlowColor(resources.surface.appearance.baseColor)
                                },
                            // 射流：只有中子星有网格。磁轴与来船方向垂直（磁赤道视角），
                            // 方位由种子定 —— 抵达时两条射流分列本体两侧，不是一根管子迎面顶来。
                            jetCoreMesh = resources.jetCoreMesh,
                            jetSheathMesh = resources.jetSheathMesh,
                            jetAxisSky = jetAxisSkyOf(direction, starSeed),
                            jetColor = JET_SYNCHROTRON_COLOR,
                        )
                    }
                    .onFailure { logLayerBuildFailure("中心天体实体", it) }
                    .getOrNull()
                    ?: return@forEach
            rig.star = layer
            // 快照路径没有逐帧的 `updateCruiseSkyBodies`：射流亮度必须在这里就定下来，
            // 否则 `JetEntities` 初始 level=0，射流一直不可见（只有巡航帧才会点亮它）。
            layer.setJetLevel(
                CompactStructure.jetLevel(
                    CompactStructure.structureHalfAngleDegrees(
                        compactStructureKindOf(body.kind),
                        body.halfAngleDegrees.toDouble(),
                    ),
                ),
            )
            // 新窗要立刻对上当前姿态：天体的位置由天球方向决定，晚一帧就会"先出现在正前方"
            skyRotation?.let { layer.applySkyOrientation(it.toSdkQuat(), eye.toVector3()) }
            installed++
        }

        if (installed == 0) {
            // 资源齐了却一个窗都没挂上（每扇窗的 `attachStarLayer` 都抛了）：等同失败，
            // 否则调用方"还没有真球"的判据依旧成立，下一帧又会再来一轮（BUG-0112 的刷屏）
            showBodyImpostors(listOf(body))
            scheduleStarLayerRetry()
            return
        }
        resetStarLayerRetry()

        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 中心天体球已装上 天体=${body.label} 类型=${body.kind.label} " +
                "视直径=${"%.2f".format(2f * body.halfAngleDegrees)}° 窗数=$installed " +
                "天球方向=${direction.describe()} " +
                "逼近=${"%.2f".format(starApproachProgress)} " +
                "圆盘顶点=${StarDisc.VERTEX_COUNT} 圆面贴图=${StarSurfaceDisc.TEXTURE_SIZE_PX}² " +
                "光晕板=1 " +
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
            centerBodySurfaceOf(body, starSeed, centerTemperatureK)
                ?: error("中心天体类型不合法：${body.kind.label}（${body.label}）")

        // 缓存被平台收掉时先清空再重建：不清的话每一帧都会拿到同一份 closed 网格（BUG-0112）。
        // 清空会顺带把 `starResourcesSurface` 置 null，所以下面的表面比较必然判定为"要重建"。
        if (starResourceCacheIsClosed()) {
            Log.w(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 中心天体的共享资源已被平台释放，重建一份（兜底路径）",
            )
            detachStarLayer()
            releaseStarResources()
        }

        // 圆面贴图是**烘死**的（临边昏暗 / 米粒 / 黑子都写进纹素），
        // 所以"换了一个颜色或表面不同的天体"必须重建贴图，不能沿用上一份缓存。
        // 不重建的症状：抵达第二个恒星系时圆面还是上一颗的颜色（只有光晕色调会变）。
        // 比较整份 surface 而不是只比 appearance：黑洞 → 中子星这种"颜色接近但表面类型不同"
        // 的切换必须同时换光晕贴图（日冕 ⇄ 吸积盘）。
        if (starResourcesSurface != surface) {
            // 先摘掉实体再关资源：实体还引用着旧网格时 close 会留下悬空句柄
            detachStarLayer()
            // 黑洞透镜贴图要留：一张 10 s 才烘出来，而"去趟中子星再回黑洞"很常见
            releaseStarResources(keepBlackHoleLensTexture = true)
            starResourcesSurface = surface
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 换中心天体重建表面 类型=${body.kind.label} " +
                    "基色=${"%.2f/%.2f/%.2f".format(body.red, body.green, body.blue)} " +
                    "种子=0x${java.lang.Long.toHexString(starSeed)}",
            )
        }

        val discMesh =
            starDiscMesh
                ?: run {
                    // 单位圆盘：半径 1、位于 z=0、UV 覆盖 [0,1]²，尺寸由实体缩放给。
                    // 没有顶点色 —— 一切表面细节都在圆面贴图里（`StarSurfaceDisc`）
                    val meshData = StarDisc.build()
                    persistSharedResource(
                        createStarMeshResource(meshData, unitStarDiscBoundingBox(), "StarDisc"),
                        "圆盘网格",
                    ).also { starDiscMesh = it }
                }

        // 两张贴图：先 96² 占位（一帧量级），512² 在后台烘（BUG-0203 / KB C50）。
        // 成品到达前星体已经能画 —— 占位与成品同配方，只差清晰度。
        ensureStarTextures(
            surface = surface,
            bakeCorona = surface.style != CenterBodySurfaceStyle.ACCRETION_SHADOW,
        )
        // 占位建失败（内存不足这类极端情况）时**这里再试一次**：拿不到圆面贴图就没有星面，
        // 只能退回 impostor（调用方统一降级），不能把 null 传进 StarResources。
        val surfaceTexture =
            starSurfaceTexture
                ?: persistSharedResource(
                    createStarSurfaceTexture(PLACEHOLDER_TEXTURE_SIZE_PX, surface.appearance),
                    "圆面贴图（兜底）",
                ).also { starSurfaceTexture = it }

        val coronaMesh =
            starCoronaMesh
                ?: run {
                    // 单位板：半边长 1、位于 z=0；尺寸由实体缩放给（见 attachStarLayer）
                    val meshData = starBillboardMesh(
                        halfSizeM = 1f,
                        distanceM = 0f,
                        color = LinearRgb(1f, 1f, 1f),
                    )
                    persistSharedResource(
                        createStarMeshResource(
                            meshData,
                            starBillboardBoundingBox(meshData),
                            "StarCorona",
                        ),
                        "日冕网格",
                    ).also { starCoronaMesh = it }
                }

        val glow =
            when (surface.style) {
                // 黑洞没有日冕：它的"光晕"是**引力透镜成像的吸积盘** —— 阴影内部纯黑、
                // 盘的后方被弯到阴影边缘上方形成次级像、朝向侧多普勒增亮。
                // 用日冕贴图会画成放射状冕流，读起来像"会喷火的黑色圆点"（AccretionRing 文件头）
                CenterBodySurfaceStyle.ACCRETION_SHADOW -> ensureBlackHoleGlow()

                CenterBodySurfaceStyle.PHOTOSPHERE, CenterBodySurfaceStyle.SMOOTH_COMPACT ->
                    GlowTexture(
                        texture =
                            starCoronaTexture
                                ?: persistSharedResource(
                                    createCoronaTexture(
                                        sizePx = PLACEHOLDER_TEXTURE_SIZE_PX,
                                        seed = starSeed,
                                    ),
                                    "日冕贴图（兜底）",
                                ).also { starCoronaTexture = it },
                        edgeRatio = StarCorona.DISC_EDGE_RATIO.toDouble(),
                    )
            }

        // 两极射流：只有中子星有。网格以**星体半径**为单位，换星只改磁轴与颜色，
        // 所以脊柱 / 羽两份网格常驻（建一次 0.5 s，换一次星不能重付这个代价）。
        // 2026-12-06 第七轮：由「两层锥面（核 + 鞘）」改成「细亮的脊柱 + 六条化开的羽丝」，
        // 面亮度沿长度按 `CompactStructure.emissionLevel` 走（Blandford & Königl）。
        val hasJets = CompactStructure.hasJets(compactStructureKindOf(body.kind))
        val jetCore =
            if (hasJets) {
                starJetCoreMesh
                    ?: run {
                        val data =
                            buildJetMesh(
                                phaseRadians = JET_SHAPE_PHASE_RADIANS,
                                bodyRadiusRadii = CompactStructure.JET_SPINE_RADII,
                                red = 1f,
                                green = 1f,
                                blue = 1f,
                            )
                        persistSharedResource(
                            createStarMeshResource(
                                data,
                                starBillboardBoundingBox(data),
                                "JetCore",
                            ),
                            "射流脊柱网格",
                        ).also { starJetCoreMesh = it }
                    }
            } else {
                null
            }
        val jetSheath =
            if (hasJets) {
                starJetSheathMesh
                    ?: run {
                        val data =
                            buildJetPlumeMesh(
                                phaseRadians = JET_SHAPE_PHASE_RADIANS,
                                red = 1f,
                                green = 1f,
                                blue = 1f,
                            )
                        persistSharedResource(
                            createStarMeshResource(
                                data,
                                starBillboardBoundingBox(data),
                                "JetSheath",
                            ),
                            "射流羽网格",
                        ).also { starJetSheathMesh = it }
                    }
            } else {
                null
            }

        // 圆面外结构：只有"光球 + 有对流"的星才有。占位 96² 先挂上（一帧量级），
        // 1024² 成品由后台作业补（`StarSurfaceBakeJob.bakeLimb`）。
        val limbTexture =
            if (surface.style == CenterBodySurfaceStyle.PHOTOSPHERE &&
                StarLimbStructures.hasStructures(surface.appearance)
            ) {
                starLimbTexture
                    ?: runCatching {
                            persistSharedResource(
                                createLimbStructureTexture(
                                    sizePx = PLACEHOLDER_TEXTURE_SIZE_PX,
                                    appearance = surface.appearance,
                                ),
                                "日珥贴图（占位）",
                            )
                        }
                        .onFailure {
                            Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 日珥占位贴图失败 -> ${it.message}")
                        }
                        .getOrNull()
            } else {
                null
            }

        return StarResources(
            discMesh = discMesh,
            coronaMesh = coronaMesh,
            surfaceTexture = surfaceTexture,
            coronaTexture = glow.texture,
            coronaEdgeRatio = glow.edgeRatio,
            limbTexture = limbTexture,
            surface = surface,
            jetCoreMesh = jetCore,
            jetSheathMesh = jetSheath,
        )
    }

    /**
     * 保证"当前这颗恒星的两张贴图"存在：**先放 96² 占位，再起后台作业烘 512²**。
     *
     * ## 为什么不是"等烘完再挂星"（交接里的前置问题）
     *
     * 等 = 主线程停约 **1.3 s**（模拟器实测：圆面 910 ms + 日冕 400 ms），正是 BUG-0203。
     * 占位与成品用**同一套配方**（同一个 [StarSurfaceBakeJob.appearance] / 种子），
     * 所以换图那一刻只差清晰度：轮廓、颜色、临边昏暗、冕流相位全都不变，
     * 不是"换一张脸"（`first-principles.mdc` 原则 2 的硬切禁令）。
     *
     * ## 幂等
     *
     * 判据是 [starTextureSeed]：同一个种子已经挂着贴图（占位或成品）就直接返回。
     * 作业在途时也不会重复起第二个 —— 重新进入 `ensureStarResources` 的路径只有
     * "窗外一个星体都没有"，此时占位已经挂上。
     *
     * @param surface 中心天体表面（外观参数进光栅）
     * @param bakeCorona `false` = 只要圆面（黑洞的光晕走引力透镜烘焙）
     */
    private fun ensureStarTextures(surface: CenterBodySurface, bakeCorona: Boolean) {
        if (starTextureSeed == starSeed && starSurfaceTexture != null) return
        // 上一颗星的作业先停：它的结果已经没人要了（换星 / 换种子）
        starBakeJob?.let { job ->
            job.cancel()
            job.close()
        }
        starBakeJob = null
        val startedAtNanos = System.nanoTime()
        starSurfaceTexture =
            runCatching {
                    persistSharedResource(
                        createStarSurfaceTexture(PLACEHOLDER_TEXTURE_SIZE_PX, surface.appearance),
                        "圆面贴图（占位）",
                    )
                }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 圆面占位贴图失败 -> ${it.message}")
                }
                .getOrNull()
        starCoronaTexture =
            if (bakeCorona) {
                runCatching {
                        persistSharedResource(
                            createCoronaTexture(PLACEHOLDER_TEXTURE_SIZE_PX, seed = starSeed),
                            "日冕贴图（占位）",
                        )
                    }
                    .onFailure {
                        Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 日冕占位贴图失败 -> ${it.message}")
                    }
                    .getOrNull()
            } else {
                null
            }
        starLimbTexture =
            if (surface.style == CenterBodySurfaceStyle.PHOTOSPHERE &&
                StarLimbStructures.hasStructures(surface.appearance)
            ) {
                runCatching {
                        persistSharedResource(
                            createLimbStructureTexture(PLACEHOLDER_TEXTURE_SIZE_PX, surface.appearance),
                            "日珥贴图（占位）",
                        )
                    }
                    .onFailure {
                        Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 日珥占位贴图失败 -> ${it.message}")
                    }
                    .getOrNull()
            } else {
                null
            }
        starTextureSeed = starSeed
        starBakeJob =
            StarSurfaceBakeJob(
                appearance = surface.appearance,
                seed = starSeed,
                bakeCorona = bakeCorona,
            ).start()
        val placeholderMs = (System.nanoTime() - startedAtNanos) / 1_000_000
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 恒星贴图改后台烘焙 占位=${PLACEHOLDER_TEXTURE_SIZE_PX}² " +
                "占位耗时=${placeholderMs}ms 成品=${StarSurfaceDisc.TEXTURE_SIZE_PX}²" +
                (if (bakeCorona) "" else "（日冕走透镜烘焙，跳过）"),
        )
    }

    /**
     * 取回后台烘好的星体贴图并写进材质。**每帧一次**，通常只是两次 volatile 读。
     *
     * ## 为什么主线程还要兜一手
     *
     * 后台建图依赖 KB C50 的结论（`TextureResource.create` 没有线程亲和）。万一平台
     * 换了实现、后台调用抛异常，作业会把**已经烘好的像素数组**留下来，这里在主线程补建
     * —— 慢（约 300 ms），但不会让星体没有表面。补建失败只影响观感，不抛到帧循环。
     */
    private fun pollStarBake() {
        val job = starBakeJob ?: return
        job.takeSurfaceTexture()?.let { bindStarSurfaceTexture(it) }
        job.takeCoronaTexture()?.let { bindStarCoronaTexture(it) }
        job.takeLimbTexture()?.let { bindStarLimbTexture(it) }
        job.takeSurfacePixels()?.let { pixels ->
            runCatching { textureFromArgbPixels(pixels, job.surfaceSizePx) }
                .onSuccess { bindStarSurfaceTexture(it) }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 主线程补建圆面贴图失败 -> ${it.message}")
                }
        }
        job.takeCoronaPixels()?.let { pixels ->
            runCatching { textureFromArgbPixels(pixels, job.coronaSizePx) }
                .onSuccess { bindStarCoronaTexture(it) }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 主线程补建日冕贴图失败 -> ${it.message}")
                }
        }
        job.takeLimbPixels()?.let { pixels ->
            runCatching { textureFromArgbPixels(pixels, job.limbSizePx) }
                .onSuccess { bindStarLimbTexture(it) }
                .onFailure {
                    Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 主线程补建日珥贴图失败 -> ${it.message}")
                }
        }
    }

    /**
     * 把 512² 圆面贴图换到所有活着的星体层上。
     *
     * 旧图在这里关：它是全场景共用的全局资源，**每个活着的实体都已经换成新图之后**
     * 才关，否则会留下悬空句柄（BUG-0112 的同族）。实体重建时用字段里的这一份。
     *
     * @param texture 新贴图（所有权转给本类）
     */
    private fun bindStarSurfaceTexture(texture: TextureResource) {
        if (starSurfaceTexture === texture) return
        val previous = starSurfaceTexture
        starSurfaceTexture = persistSharedResource(texture, "圆面贴图")
        worldRigs.forEach { rig -> rig.star?.replaceSurfaceTexture(texture) }
        previous?.let { runCatching { it.close() } }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 圆面贴图已换成后台成品（${StarSurfaceDisc.TEXTURE_SIZE_PX}²）")
    }

    /**
     * 把 512² 日冕贴图换到所有活着的星体层上；旧图在全部实体换完之后关。
     *
     * 只对"有日冕"的层生效：黑洞的光晕是引力透镜帧，作业根本没烘日冕
     * （`bakeCorona = false`），所以这里不会被调用到黑洞层上。
     *
     * @param texture 新贴图（所有权转给本类）
     */
    private fun bindStarCoronaTexture(texture: TextureResource) {
        if (starCoronaTexture === texture) return
        val previous = starCoronaTexture
        starCoronaTexture = persistSharedResource(texture, "日冕贴图")
        worldRigs.forEach { rig ->
            rig.star?.replaceGlowTexture(texture, StarCorona.DISC_EDGE_RATIO.toDouble())
        }
        previous?.let { runCatching { it.close() } }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 日冕贴图已换成后台成品（${CORONA_TEXTURE_SIZE_PX}²）")
    }

    /**
     * 把 1024² 日珥贴图换到所有活着的星体层上；旧图在全部实体换完之后关。
     *
     * 只对"有这一层"的层生效（致密残骸 / 无对流恒星根本没建）。
     *
     * @param texture 新贴图（所有权转给本类）
     */
    private fun bindStarLimbTexture(texture: TextureResource) {
        if (starLimbTexture === texture) return
        val previous = starLimbTexture
        starLimbTexture = persistSharedResource(texture, "日珥贴图")
        worldRigs.forEach { rig -> rig.star?.replaceLimbTexture(texture) }
        previous?.let { runCatching { it.close() } }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 日珥贴图已换成后台成品（${StarLimbStructures.TEXTURE_SIZE_PX}²）",
        )
    }

    /**
     * 黑洞的光晕贴图：**优先引力透镜烘焙**，未就绪 / 失败时退回旧的吸积环贴图（降级路径）。
     *
     * ## 两条路径的取舍
     *
     * | 路径 | 画什么 | 什么时候用 |
     * | --- | --- | --- |
     * | 透镜烘焙（[BlackHoleLensPixels]） | 逐像素零测地线：阴影 / 光子环 / 盘的主像与次级像 / 多普勒色差 | 烘焙完成后的每一帧 |
     * | 吸积环（[createAccretionRingTexture]） | 一圈高斯亮环 + 幂律衰减的盘面，**没有透镜结构** | 抵达的那几秒（烘焙还没完成）/ 烘焙抛异常 |
     *
     * 降级必须换**边缘比例**：吸积环的圆面在贴图里占 0.45，透镜贴图只占 0.28
     * （`BlackHoleGlowPaths.BAKED_EDGE_RATIO`）。用错比例的症状是"环套在球外面/缩进球里"。
     *
     * ## 为什么是异步
     *
     * 512² 在模拟器上实测 ≈ 5.6 s（2026-11-25）。同步烘会把抵达那一帧冻住 5.6 s，
     * 违反"逐帧渐变"。所以这里**只启动后台作业并立刻返回吸积环**，
     * 贴图到达后由 [pollBlackHoleBake] 换到活着的实体上（[StarLayerEntities.replaceGlowTexture]）。
     * 烘焙完成时若已换了别的天体，结果只进缓存、不往上贴（种子比对，见下）。
     *
     * ## 种子作废
     *
     * 盘面条纹由种子（天体名派生）决定。缓存里的贴图与当前 [starSeed] 不一致时必须丢掉，
     * 否则换个黑洞会看到"上一颗黑洞的盘"，而它静止不动，很难被发现。
     */
    private fun ensureBlackHoleGlow(): GlowTexture {
        val cached = starBlackHoleFrames.firstOrNull()
        if (cached != null) {
            if (starBlackHoleFrameSeed == starSeed) {
                return GlowTexture(cached, BlackHoleGlowPaths.BAKED_EDGE_RATIO.toDouble())
            }
            // 种子变了：旧盘作废。这里是唯一关它的地方之一（另一处是 releaseStarResources）
            closeBlackHoleFrames()
        }
        startBlackHoleBakeIfNeeded()
        val ring =
            starAccretionTexture
                ?: persistSharedResource(
                    // 降级贴图用与烘焙相同的边长：它在抵达那一刻**同步**生成，
                    // 1024² 要 600 ms 量级，512² 只要 150 ms —— 降级路径本来就该是最便宜的
                    createAccretionRingTexture(
                        sizePx = BlackHoleGlowPaths.BAKED_TEXTURE_SIZE_PX,
                        seed = starSeed,
                    ),
                    "吸积盘贴图（降级）",
                ).also { starAccretionTexture = it }
        return GlowTexture(ring, StarCorona.DISC_EDGE_RATIO.toDouble())
    }

    /**
     * 需要时启动黑洞透镜贴图的后台烘焙（同一颗黑洞只会启一次）。
     *
     * 判据用种子而不是"有没有作业"：换了黑洞（种子变了）必须重烘，
     * 而同一颗黑洞在重挂窗口时不该重复烧 5 s CPU。
     */
    private fun startBlackHoleBakeIfNeeded() {
        val running = blackHoleBakeJob
        if (running != null && running.seed == starSeed && !running.finished) return
        if (running != null) running.cancel()
        val job = BlackHoleLensBakeJob(seed = starSeed).start()
        blackHoleBakeJob = job
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 黑洞透镜贴图开始后台烘焙 " +
                "尺寸=${job.sizePx} 帧数=${job.frameCount} " +
                "倾角=${"%.1f".format(job.inclinationDegrees)}° " +
                "种子=0x${java.lang.Long.toHexString(job.seed)}（完成前用吸积环降级）",
        )
    }

    /**
     * 检查后台烘焙是否完成；完成就上载贴图并换到活着的实体上。**每帧调一次**（几纳秒的判空）。
     *
     * ## 只看缓存、不看当前天体
     *
     * 烘焙期间玩家可能已经跃迁走了。此时贴图照样上载进缓存（下次回到这颗黑洞直接用），
     * 但**不往上贴** —— 判据是"缓存的那份是不是当前种子的"（[starBlackHoleFrameSeed]）。
     * 反过来"烘焙完成就贴"会让跃迁途中的画面突然从吸积环换成透镜盘，像换了一张脸。
     */
    private fun pollBlackHoleBake() {
        val job = blackHoleBakeJob ?: return
        if (!job.finished) return
        blackHoleBakeJob = null
        val baked = job.frames
        if (baked.isNullOrEmpty()) {
            val reason = job.failure?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "已取消"
            Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 黑洞透镜贴图烘焙未产出（$reason），继续用吸积环")
            return
        }
        if (starBlackHoleFrames.isNotEmpty() && starBlackHoleFrameSeed == job.seed) return
        // 帧线程只做 setPixels + 建贴图；像素计算早就在后台算完了（BlackHoleLensBakeJob）
        val uploaded = ArrayList<TextureResource>(baked.size)
        for (pixels in baked) {
            val texture =
                runCatching { createBlackHoleLensTexture(pixels = pixels, sizePx = job.sizePx) }
                    .onFailure {
                        Log.w(
                            TAG_PORTHOLE_SPACE,
                            "PORTHOLE-SPACE: 黑洞透镜贴图上载失败，继续用吸积环 -> ${it.message}",
                        )
                    }
                    .getOrNull()
                    ?: break
            uploaded += persistSharedResource(texture, "黑洞透镜贴图")
        }
        if (uploaded.isEmpty()) return
        closeBlackHoleFrames()
        starBlackHoleFrames = uploaded
        starBlackHoleFrameSeed = job.seed
        starBlackHoleFrameIndex = 0
        starBlackHoleGlowSeconds = 0f
        if (starSeed != job.seed) {
            // 烘焙期间换了天体：贴图只进缓存，等下次回到这颗黑洞时由 ensureBlackHoleGlow 取用
            Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 黑洞透镜贴图已缓存（当前已是别的天体）")
            return
        }
        var swapped = 0
        worldRigs.forEach { rig ->
            val layer = rig.star ?: return@forEach
            val ok =
                runCatching {
                    layer.replaceGlowTexture(
                        texture = uploaded.first(),
                        edgeRatio = BlackHoleGlowPaths.BAKED_EDGE_RATIO.toDouble(),
                    )
                    // 后层先挂"下一帧"、权重给 0：交叉淡化从第一帧正放开始，不会先闪一下
                    if (layer.hasGlowCrossfade) {
                        layer.replaceGlowTexture(
                            texture = uploaded[1 % uploaded.size],
                            edgeRatio = BlackHoleGlowPaths.BAKED_EDGE_RATIO.toDouble(),
                            back = true,
                        )
                        layer.setGlowCrossfade(1f)
                    }
                }.isSuccess
            if (ok) swapped++
        }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 黑洞透镜贴图已换上（窗数=$swapped，帧数=${uploaded.size}，" +
                "边缘比例=${"%.2f".format(BlackHoleGlowPaths.BAKED_EDGE_RATIO)}）",
        )
    }

    /**
     * 推进吸积盘的**流转**（两层公告板交叉淡化）。**每帧调一次**。
     *
     * ## 为什么用交叉淡化而不是"逐帧换贴图"
     *
     * 换贴图只有 6 档（`ANIMATION_FRAME_COUNT`），直接按时间轮换会看到 6 次/循环的跳变。
     * 两层同时画、权重互补（`w` / `1−w`）之后，任意时刻都是"A 淡出、B 淡入"的
     * 连续画面；换帧只发生在其中一层权重正好为 0 的时刻，所以看不出来
     * （见 [com.spacetraveler.blackhole.BlackHoleGlowPaths.ANIMATION_CYCLE_SECONDS]）。
     *
     * ## 成本
     *
     * 每帧只有几次浮点运算；真正的 ECS 写入（两层的基色 = 权重）由
     * [StarLayerEntities.setGlowCrossfade] 攒到星体动画的 12 Hz 节流点一起提交。
     * 换帧时各写一次贴图（每循环 6×2 次），不随帧率增长。
     *
     * @param deltaSeconds 距上一帧的秒数；`<= 0` 不推进（暂停时画面停住）
     */
    private fun animateBlackHoleGlow(deltaSeconds: Float) {
        val frames = starBlackHoleFrames
        if (frames.size <= 1) return
        if (!(deltaSeconds > 0f) || !deltaSeconds.isFinite()) return
        val frameCount = frames.size
        starBlackHoleGlowSeconds += deltaSeconds
        val cycleSeconds = BlackHoleGlowPaths.ANIMATION_CYCLE_SECONDS.coerceAtLeast(0.1f)
        // 相位 = 已经走过几个"帧步"（含小数）。卡顿时可能一次跨过多步，所以直接按累计时间算，
        // 而不是"每帧 +1"——后者会让丢帧变成"动画变慢"。
        val phase = (starBlackHoleGlowSeconds / cycleSeconds) * frameCount
        val stepIndex = kotlin.math.floor(phase).toInt()
        val newIndex = ((stepIndex % frameCount) + frameCount) % frameCount
        val fraction = (phase - kotlin.math.floor(phase)).toFloat()
        // 前层是"当前帧"，权重从 1 降到 0；后层一直是"下一帧"
        val frontWeight = 1f - fraction
        if (newIndex != starBlackHoleFrameIndex) {
            starBlackHoleFrameIndex = newIndex
            val nextIndex = (newIndex + 1) % frameCount
            val edgeRatio = BlackHoleGlowPaths.BAKED_EDGE_RATIO.toDouble()
            worldRigs.forEach { rig ->
                val layer = rig.star ?: return@forEach
                if (!layer.hasGlowCrossfade) return@forEach
                runCatching {
                    layer.replaceGlowTexture(frames[newIndex], edgeRatio)
                    layer.replaceGlowTexture(frames[nextIndex], edgeRatio, back = true)
                }
            }
        }
        worldRigs.forEach { rig ->
            rig.star?.takeIf { it.hasGlowCrossfade }?.setGlowCrossfade(frontWeight)
        }
    }

    /**
     * 关掉所有黑洞透镜帧（换种子 / 关场景）。
     *
     * 只在这里与 [releaseStarResources] 关它们 —— 账只有一处，见
     * [persistSharedResource] 的说明。
     */
    private fun closeBlackHoleFrames() {
        starBlackHoleFrames.forEach { runCatching { it.close() } }
        starBlackHoleFrames = emptyList()
        starBlackHoleFrameSeed = null
        starBlackHoleFrameIndex = 0
        starBlackHoleGlowSeconds = 0f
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
        // 中心天体没了 ⇒ 黑洞那种"星空被拽向一点"的扭曲也必须撤掉，
        // 否则离开黑洞系之后整片星空仍然是变形的（且再也解释不了）
        applySkyLens(null)
    }

    /**
     * 让背景星空按**当前中心天体**施加 / 撤销引力透镜（黑洞周围的环境扭曲）。
     *
     * ## 为什么必须重建网格
     *
     * 透镜改的是**星点位置**（顶点），平台没有"按材质参数扭曲顶点"的通道；
     * 星点 / 晕圈 / 轻量星点三份网格又是全场景共用的。所以只能
     * 摘实体 → 关共用网格 → 重新登记 (`requestedSharedLayers`)，
     * 由 [pumpSkyLayers] 分帧建（一层一帧，见它的说明）。
     * 观感代价：星点在 1 s 内逐层消失再逐层回来；只在**进站 / 离站**各发生一次。
     *
     * ## 幂等
     *
     * 上游每帧都会调（`setStarApproachProgress` / `showCenterBodySphere`），
     * 判据是 [GravitationalLens.matches]（方向 2°、角径 10% 容差）：
     * 落在容差里就只更新引用，**不重建**。
     *
     * ## 网格还没建时
     *
     * 什么都不做 —— 下一次 `buildSharedLayerMesh` 取网格时自然带上新透镜。
     *
     * @param lens 新透镜；`null` = 撤销（未透镜的星空）
     */
    private fun applySkyLens(lens: GravitationalLens?) {
        if ((lens == null && skyLens == null) || (lens != null && lens.matches(skyLens))) return
        skyLens = lens
        val layers =
            buildList {
                if (sharedStarPointMesh != null) add(SharedSkyLayer.STAR_POINTS)
                if (sharedStarHaloMesh != null) add(SharedSkyLayer.STAR_HALOS)
                if (sharedStarPointLightMesh != null) add(SharedSkyLayer.STAR_POINTS_LIGHT)
            }
        if (layers.isEmpty()) {
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 星空引力透镜已登记（网格未建，下次建时生效） ${
                    lens?.let { describeLens(it) } ?: "无"
                }",
            )
            return
        }
        var detached = 0
        worldRigs.forEach { rig ->
            rig.starPoints?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "LENS-REBUILD: 摘星点实体失败 -> ${it.message}") }
                rig.rotatingEntities.remove(entity)
                rig.starPoints = null
                detached++
            }
            rig.starHalos?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "LENS-REBUILD: 摘晕圈实体失败 -> ${it.message}") }
                rig.rotatingEntities.remove(entity)
                rig.starHalos = null
                detached++
            }
            rig.lightStarPoints?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure {
                        Log.w(TAG_PORTHOLE_SPACE, "LENS-REBUILD: 摘轻量星点实体失败 -> ${it.message}")
                    }
                rig.rotatingEntities.remove(entity)
                rig.lightStarPoints = null
                detached++
            }
        }
        // 关掉共用网格：下一次 `pumpSkyLayers` 会用新透镜重新烘顶点
        sharedStarPointMesh?.let { closeQuietly(it, "星点网格（透镜重建）") }
        sharedStarPointMesh = null
        sharedStarHaloMesh?.let { closeQuietly(it, "晕圈网格（透镜重建）") }
        sharedStarHaloMesh = null
        sharedStarPointLightMesh?.let { closeQuietly(it, "轻量星点网格（透镜重建）") }
        sharedStarPointLightMesh = null
        requestedSharedLayers += layers
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 星空引力透镜${if (lens == null) "撤销" else "生效"} ${
                lens?.let { describeLens(it) } ?: "无"
            } 摘实体=${detached}件 重建层=${layers.joinToString("/") { it.label }}",
        )
    }

    /** 透镜的一行读数（日志用）：阴影半角 / 爱因斯坦环半角 / 中心方向。 */
    private fun describeLens(lens: GravitationalLens): String =
        "阴影=${"%.2f".format(Math.toDegrees(lens.shadowHalfAngleRad))}° " +
            "环=${"%.2f".format(Math.toDegrees(lens.einsteinHalfAngleRad))}°"

    /**
     * 按"当前中心天体 + 到站进度"决定透镜该开还是该关（幂等，可每帧调）。
     *
     * 开：中心天体是黑洞，且已到站（[LENS_APPLY_PROGRESS]）—— 此时阴影已到 14°，
     * 环落在 20° 的一圈上。
     * 关：其余全部情况（恒星 / 中子星 / 白矮星 / 还没到站 / 已经离站）。
     *
     * 走 `applySkyLens` 而不是直接写字段，是因为"开 / 关"都可能要重建三层星点网格 ——
     * 那份逻辑只该有一处。
     */
    private fun refreshSkyLens() {
        val body = starBody
        val lens =
            if (body != null &&
                body.kind == SkyBodyKind.BLACK_HOLE &&
                starApproachProgress >= LENS_APPLY_PROGRESS
            ) {
                GravitationalLens.of(
                    DoubleVec3(
                        body.direction.x.toDouble(),
                        body.direction.y.toDouble(),
                        body.direction.z.toDouble(),
                    ),
                    Math.toRadians(LENS_SHADOW_HALF_ANGLE_DEG),
                )
            } else {
                null
            }
        applySkyLens(lens)
    }

    /**
     * 安排一次延迟重试：连续失败按 1 → 2 → 4 → 8 s 退避（上限 8 s）。
     *
     * 上限 8 s 的理由：天体重建一次要 0.5–1 s，退避过短等于没有退避（每帧一发），
     * 过长会让"资源池临时紧张"这种可恢复故障看起来像永久坏了。
     */
    private fun scheduleStarLayerRetry() {
        starLayerRetryDelayMs =
            if (starLayerRetryDelayMs <= 0L) {
                STAR_LAYER_RETRY_INITIAL_DELAY_MS
            } else {
                (starLayerRetryDelayMs * 2).coerceAtMost(STAR_LAYER_RETRY_MAX_DELAY_MS)
            }
        starLayerRetryAtMs = nowMilliseconds() + starLayerRetryDelayMs
    }

    /** 中心天体已经装上了：清掉退避，下次换星体立刻生效。 */
    private fun resetStarLayerRetry() {
        starLayerRetryDelayMs = 0L
        starLayerRetryAtMs = 0L
        starLayerFailureLogged = false
    }

    /**
     * 中心天体三层的共享资源缓存里，**有没有已经被平台关掉的**。
     *
     * 平台的资源是**跟着引用者活**的：实体被销毁 / 实体被回收时，`ModelComponent`
     * 会把网格与材质放掉，材质再把它挂着的贴图放掉（官方 resource-management
     * §"资源被提前释放"）。我们的六份资源是**全场景共用**的，缓存不清就会永远拿到
     * 一份 `valid == false` 的网格 —— 每次 `ModelEntity` 都抛
     * `You can't construct ModelComponent with a closed MeshResource`，
     * 症状是"抵达某个行星系窗外没有中央天体"，日志里同一行刷几千次（BUG-0112）。
     *
     * 2026-11-16 起这六份资源都 `toGlobal()`（见 [persistSharedResource]），平台不再回收它们；
     * 这个判据留作**兜底**：万一还有别的路径把它们关掉（例如我们自己 release 漏了记账），
     * 下一帧重建一份，而不是永久坏掉。
     */
    private fun starResourceCacheIsClosed(): Boolean =
        listOfNotNull(
            starDiscMesh,
            starSurfaceTexture,
            starCoronaMesh,
            starCoronaTexture,
            starLimbTexture,
            starBlackHoleFrames.firstOrNull(),
            starAccretionTexture,
        ).any { !it.valid }

    /**
     * 把一份**全场景共用**的资源钉成全局资源（`toGlobal`）。
     *
     * ## 为什么必须钉
     *
     * 缓存里的资源会被反复交给**新建的实体**（星体三层、行星球面代理……）。平台按引用计数释放：
     * 旧实体一消失（`removeChild` 后靠 GC，或显式 `destroy()`）→ 网格与材质一起被放掉 →
     * 我们缓存里的那一份也跟着 `valid == false`，下一次 `ModelEntity(mesh = …)` 直接抛
     * `You can't construct ModelComponent with a closed MeshResource`（BUG-0112）。
     * 所以"共用一份"的前提是它必须**不跟着任何实体活**。
     *
     * 钉成全局之后，释放责任完全在我们：各自的释放函数（星体是 [releaseStarResources]，
     * 行星球面代理是关闭场景那一段）负责 `close()`。**记账点只有一处，不要在别处关**。
     *
     * @param resource 网格或贴图（`Resource` 家族的公共父类）
     * @param label 日志里的中文名
     * @return 同一个实例（便于 `?: run { … }` 链式写法）
     */
    private fun <T : Resource> persistSharedResource(resource: T, label: String): T {
        runCatching { resource.toGlobal() }
            .onFailure {
                Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: $label 转全局资源失败 -> ${it.message}")
            }
        return resource
    }

    /**
     * 推进星体动画（位置朝向 / 自转 / 亮度脉动 / 抵达逼近）。**每帧调一次**，没有星体时是几次字段判断。
     *
     * @param elapsedSeconds 场景累计秒数（由组合根维护，单调递增）
     * @param deltaSeconds 距上一帧的秒数（抵达逼近动画按它推进）；`<= 0` 不推进动画
     */
    fun updateStarAnimation(elapsedSeconds: Float, deltaSeconds: Float = 0f) {
        // 后台烘焙完成的贴图在这里换到活着的实体上：帧线程只做 setPixels + 建贴图（几毫秒），
        // 零测地线的 5.6 s 在后台线程里跑完（BlackHoleLensBakeJob）
        pollBlackHoleBake()
        // 星面 / 日冕的 512² 贴图同理（StarSurfaceBakeJob）：占位先顶着，成品到达后换图
        pollStarBake()
        // 吸积盘流转：只在黑洞帧就绪后动（帧数 ≤ 1 时是几次字段判断）
        animateBlackHoleGlow(deltaSeconds)
        // 抵达逼近进度必须先推进、且与"窗外有没有真球"无关：
        // 恒星在远处还是个 impostor 时（`starBody == null`），进度若被那句早退拦住，
        // 就会永远停在 0 —— 旧的"扑面只动真球"实现正好把这个缺陷遮住了。
        advanceStarArrivalApproach(deltaSeconds)
        if (starBody == null) return
        val eye = eyeWorldM.toVector3()
        worldRigs.forEach { rig ->
            val star = rig.star ?: return@forEach
            // 视觉光照自适应：近看压暗光球与日冕，让米粒 / 黑子的层次回来；
            // 远看满亮度（"越远看起来越亮"）。增益只写材质基色，不动几何。
            star.setSurfaceExposure(surfaceExposureGainOf(star))
            star.updateAnimation(elapsedSeconds, eye)
        }
    }

    /**
     * 一颗星当前的**表面曝光增益**（见 `StarExposure`）。
     *
     * 视半角由这一层的渲染几何反推：`asin(R / d)`，`R` 与 `d` 都取
     * [StarLayerEntities.currentRadiusM] / [StarLayerEntities.currentDistanceM] ——
     * 也就是**画面里真正画出来的那一个角径**（超巡压缩后可能与物理角径不同，
     * 但自适应跟的是画面，不是物理量）。
     *
     * @param star 星体层（多扇窗各有一份，位姿可能不同 ⇒ 各自算）
     * @return 增益，范围见 `StarExposure.CLOSE_SURFACE_GAIN..1`
     */
    private fun surfaceExposureGainOf(star: StarLayerEntities): Float {
        val distanceM = star.currentDistanceM()
        val radiusM = star.currentRadiusM()
        if (!(distanceM > 0.0) || !(radiusM > 0.0)) return 1f
        val ratio = (radiusM / distanceM).coerceIn(0.0, 1.0)
        val halfAngleDeg = Math.toDegrees(kotlin.math.asin(ratio)).toFloat()
        return StarExposure.surfaceGain(halfAngleDeg)
    }

    /**
     * `star seam`：把**每一扇窗**的星层接缝读数合成一行（没有星层时 `null`）。
     *
     * 多扇窗各有一份星层、位姿可能不同（`worldRigs`），所以逐窗列出，
     * 不做平均 —— 平均值会把"只有一扇窗有黑边"这种情况抹平。
     *
     * @return 一行读数；当前没有任何星层时 `null`
     */
    fun starSeamReport(): String? {
        val reports =
            worldRigs.mapNotNull { rig ->
                rig.star?.seamReportLine()?.let { line -> rig.windowId to line }
            }
        if (reports.isEmpty()) return null
        return reports.joinToString(" | ") { (windowId, line) ->
            if (windowId == SURFACE_WINDOW_ID) "地表窗: $line" else "窗#$windowId: $line"
        }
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
        orbitRingsVisible = true
        val lockedCount = paths.count { it.halfWidthDegrees > ORBIT_LINE_HALF_WIDTH_DEG }
        val previousLockedCount = orbitRingLockedCount
        orbitRingLockedCount = lockedCount
        // 按半长轴顺序（`paths` 与 `system.planets` 同序、内→外）均分成 [ORBIT_RING_GROUP_COUNT] 组。
        val groups = splitOrbitRingGroups(paths)
        // 哪些组属于当前行星系：分不到线的组必须显式收掉，不能沿用上一次行星系的网格（BUG-0278）。
        val shouldShow = orbitGroupShouldShow(paths)
        for (groupIndex in 0 until ORBIT_RING_GROUP_COUNT) {
            orbitGroupActive[groupIndex] = shouldShow[groupIndex]
            val groupPaths = groups[groupIndex]
            if (groupPaths.isEmpty()) {
                // 这一组在当前系没有线：丢掉旧账，下一次重新分到线时必须重烘网格，
                // 否则可能拿上一次行星系的几何当"没变"直接显示。
                orbitGroupPendingPaths.remove(groupIndex)
                orbitGroupDrawnPaths[groupIndex] = null
                continue
            }
            val mesh = orbitGroupMeshes[groupIndex]
            if (mesh == null) {
                // 网格还没建：登记待建（本帧最多建一个，见下面的 pump）。
                orbitGroupPendingPaths[groupIndex] = groupPaths
                continue
            }
            if (!needsOrbitGroupRebuild(orbitGroupDrawnPaths[groupIndex], groupPaths)) continue
            replaceOrbitGroupMesh(groupIndex, mesh, groupPaths, radiusM)
        }
        // 首建按组摊到多帧：`createWithMeshModel` 约 0.5 s/个（KB §7.4.1），
        // 一次建三个就是 1.5 s 的主线程停顿。
        pumpOrbitGroupBuilds(radiusM)
        worldRigs.forEach { rig -> attachOrbitRingsIfReady(rig) }
        applyOrbitRingVisibility()
        if (previousLockedCount != null && previousLockedCount != lockedCount) {
            // 锁定 / 解锁只走替换路径（网格早就建好），首次那条日志不会重打，
            // 所以翻转时补一条 —— 线"变亮变粗"是否真的换了样式，只能靠它取证。
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 轨道线样式翻转 → 锁定=${lockedCount}条 条数=${paths.size}",
            )
        }
    }

    /**
     * 把"显示 / 收起"推到每一组的实体上：**只有属于当前行星系的那几组**才可能显示。
     *
     * 分组与"该不该显示"都是显式状态（[orbitGroupActive]），不能靠 `rig.orbitGroup(i) != null`
     * 推断 —— 旧行星系的网格是常驻的，只挂不显示（BUG-0278）。
     *
     * 三个入口（`showOrbitRings` / `pumpPendingOrbitGroupBuilds` / `clearOrbitRings`）
     * 都走这一个方法，避免出现"某条路径忘了乘 active"的第二种写法。
     */
    private fun applyOrbitRingVisibility() {
        worldRigs.forEach { rig ->
            for (groupIndex in 0 until ORBIT_RING_GROUP_COUNT) {
                rig.orbitGroup(groupIndex)?.let { entity ->
                    setEntityVisible(entity, orbitRingsVisible && orbitGroupActive[groupIndex])
                }
            }
        }
    }

    /**
     * 这一组轨道线是否需要重新烘网格。
     *
     * 判据本身抽成了顶层纯函数 [orbitRingGroupChanged]（同包），这样能脱离模拟器单测 ——
     * 本类其余部分都绑着平台对象，测不了。
     *
     * @param before 上一次烘进网格的线；`null` = 没画过
     * @param after 这一帧算出来的线
     */
    private fun needsOrbitGroupRebuild(
        before: List<OrbitRingPath>?,
        after: List<OrbitRingPath>,
    ): Boolean = orbitRingGroupChanged(before, after)

    /**
     * 原地替换**某一组**轨道线的网格，并记下这次烘进去的线。
     *
     * @param groupIndex 组号（0 = 内）
     * @param mesh 这一组已经建好的网格
     * @param groupPaths 这一组这一帧的线
     * @param radiusM 天球半径（米），必须与建网格时同一个
     */
    private fun replaceOrbitGroupMesh(
        groupIndex: Int,
        mesh: MeshResource,
        groupPaths: List<OrbitRingPath>,
        radiusM: Float,
    ) {
        // 埋点保留在"单组替换"上：各组各算各的，拆分后的单价就是这一组真实要付的钱。
        val model = perfTrace("ST/cruiseOrbitModel") { createOrbitRingMeshModel(groupPaths, radiusM) }
        val bounds = orbitRingBoundingBox(radiusM)
        perfTrace("ST/cruiseOrbitSwap") { runCatching { mesh.replaceWithMeshModel(model, bounds) } }
        orbitGroupDrawnPaths[groupIndex] = groupPaths
    }

    /**
     * 推进"轨道线网格分组建"的待办（组合根每帧调一次）。
     *
     * 单独开这个入口，是因为分组首建要摊到多帧，而 `showOrbitRings` 只在
     * `OrbitRingRefreshGate` 判"该重建"时才被调用 —— 船停着不动时门控永远不通过，
     * 第 2、3 组就会一直缺着（窗外只剩三分之一的轨道线）。
     *
     * @return 本帧是否真的建出了一个网格
     */
    fun pumpPendingOrbitGroupBuilds(): Boolean {
        if (orbitGroupPendingPaths.isEmpty()) return false
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM) * 0.98f
        val built = pumpOrbitGroupBuilds(radiusM)
        if (!built) return false
        worldRigs.forEach { rig -> attachOrbitRingsIfReady(rig) }
        // 同 `showOrbitRings`：只能让**属于当前行星系**的组显示（BUG-0278）。
        applyOrbitRingVisibility()
        return true
    }

    /**
     * 每帧最多建**一个**组的轨道线网格（两阶段：本帧只建，下一帧起才参与替换）。
     *
     * `createWithMeshModel` 约 0.5 s/个（KB §7.4.1），三个组同帧建就是 1.5 s。
     * 字典按组号升序取（内组先出），玩家先看到离自己最近的轨道。
     *
     * @param radiusM 天球半径（米）
     * @return 是否建出了一个网格
     */
    private fun pumpOrbitGroupBuilds(radiusM: Float): Boolean {
        val groupIndex = orbitGroupPendingPaths.keys.minOrNull() ?: return false
        val groupPaths = orbitGroupPendingPaths.remove(groupIndex) ?: return false
        val model = perfTrace("ST/cruiseOrbitModel") { createOrbitRingMeshModel(groupPaths, radiusM) }
        val bounds = orbitRingBoundingBox(radiusM)
        val mesh =
            runCatching {
                    MeshResource.createWithMeshModel(model, bounds, "OrbitRings$groupIndex")
                }
                .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 轨道线网格($groupIndex)失败 -> ${it.message}") }
                .getOrNull()
        if (mesh == null) {
            // 失败不再无限重试：下一次 `showOrbitRings` 会重新登记这一组。
            return false
        }
        orbitGroupMeshes[groupIndex] = mesh
        orbitGroupDrawnPaths[groupIndex] = groupPaths
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 轨道线已装上 组=$groupIndex 条数=${groupPaths.size} " +
                "段数=${model.triangleIndices.size / 6} " +
                "线宽=${"%.2f".format(ORBIT_LINE_HALF_WIDTH_DEG * 2)}° " +
                (if (groupPaths.any { it.halfWidthDegrees > ORBIT_LINE_HALF_WIDTH_DEG }) {
                    "含锁定(粗 ${"%.2f".format(ORBIT_LINE_LOCKED_HALF_WIDTH_DEG * 2)}°)"
                } else {
                    "无锁定"
                }),
        )
        return true
    }

    /** 清空轨道环。 */
    fun clearOrbitRings() {
        orbitRingsVisible = false
        // 清空"这一帧该画哪些组"的账：下一次 `showOrbitRings` 必须按新行星系重新分组。
        // 只清显隐、不清账的话，旧几何会被下一次 `needsOrbitGroupRebuild` 当成"没变"（BUG-0278）。
        orbitGroupActive.fill(false)
        orbitGroupDrawnPaths.fill(null)
        orbitGroupPendingPaths.clear()
        orbitRingLockedCount = null
        applyOrbitRingVisibility()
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
     * ## 轴是**世界（Stage）方向**，不是天球方向（BUG-0145）
     *
     * 实体直接挂在 `skyAnchor` 下、**不进** `rotatingEntities`：圈是世界辅助线，
     * 它的方向已经由组合根从"天球方向"换算成世界方向（`PortholeEditorHost.ringWorldAxis`）。
     * 再套一次天球旋转就会多转一层，贴地时表现为圈翻到脚下。
     *
     * @param axis 背离最近天体的 **Stage 世界**方向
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
     * 画出**天体世界视界线**：一圈实心细线，圈住当前所在天体的世界视界。
     *
     * ## 几何（负责人 2026-11-19 手绘口径）
     *
     * 圆轴 = "船 → 天体球心"方向，角半径 = `WorldHorizon.ringHalfAngleDegrees(...)`
     * （视界球**轮廓** ⇒ `asin(R_horizon / d)`）。圈上每一点都落在
     * `R_horizon = R_地表 + 1.2 × H_atm` 这层球面上，所以在画面里它**贴在天体临边外侧**、
     * 与临边同心，比本体大 1.66%（`d = 2·R_horizon` 时 30.00° vs 29.46°，差 0.54°）。
     * 因为它是画在**天球**上的圆（方向串 → 天球半径上的顶点），玩家转任何角度都能看全一整圈 ——
     * 这正是需求要的"无论从任何角度看都存在"（真 3D 圆环侧看会退化成一条线）。
     *
     * ## 为什么是细线，不是一圈圆点（2026-11-19 第 10 条）
     *
     * 旧画法用 128 个 `SkyBody` 圆点搭接成环（`ringDotHalfAngleDegrees`），
     * 每颗圆点在 0.1°–1.7° 量级，凑近看是一圈"珠子"。视界是**世界边界**，
     * 边界应该是一条线；且线宽必须与距离无关（玩家视角恒定粗细），
     * 所以走与轨道线同一套几何：切平面内偏移 `半径 × tan(半角)`，见
     * [createClosedSkyLineMeshModel]。
     *
     * 实线而不是虚线：本项目视觉语言里黄虚线 = "干扰范围 / 逃逸锥"（`EscapeConeGuide`）。
     *
     * ## 重建条件
     *
     * 轴向变化超过 [WORLD_HORIZON_REBUILD_DOT]（约 0.15°）或角半径变化超过 0.05° 才重建网格。
     * 这个圈的角半径在低空从 90° 开始降，只有刚出壳那一段变化快。
     *
     * ## 别把它塞回 `rotatingEntities`（BUG-0145）
     *
     * `solidRingDirections` 出来的是**世界（Stage）方向**，实体直接挂在 `skyAnchor` 下。
     * 若再进 `rotatingEntities`，它会跟着天球被转第二遍，圈就跑到背后/头顶去。
     *
     * @param axis 圆轴：船 → 天体球心，**Stage 世界方向**（组合根已补完天球 → 世界那一步）
     * @param halfAngleDegrees 圆的角半径（度，从"指向天体球心"的方向量起）：
     *   刚飞出视界球面时 ≈ 90°（圈就是地平线），越飞越小，最后贴在天体临边外侧
     *   （见 `WorldHorizon.ringHalfAngleDegrees`）
     */
    fun showWorldHorizonRing(axis: Vec3, halfAngleDegrees: Float) {
        val normalized =
            axis.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        val previousAxis = worldHorizonAxis
        val axisChanged = previousAxis == null || Vec3.dot(previousAxis, normalized) < WORLD_HORIZON_REBUILD_DOT
        val halfAngleChanged = kotlin.math.abs(worldHorizonHalfAngleDeg - halfAngleDegrees) > 0.05f
        if (worldHorizonMesh != null && !axisChanged && !halfAngleChanged) {
            worldRigs.forEach { rig ->
                if (rig.horizon == null) attachWorldHorizonRingIfReady(rig)
                rig.horizon?.let { setEntityVisible(it, true) }
            }
            return
        }
        val directions = WorldHorizon.solidRingDirections(normalized, halfAngleDegrees, WORLD_HORIZON_SEGMENTS)
        // 与轨道线同半径：两者都是画在天球上的辅助线（加法混合、不写深度，不存在 z-fight）
        val radiusM = SkyLayerRadii.bodyImpostorRadiusM(skyRadiusM) * 0.98f
        val model =
            createClosedSkyLineMeshModel(
                directions = directions,
                radiusM = radiusM,
                halfWidthDegrees = WORLD_HORIZON_LINE_HALF_WIDTH_DEG,
                tint = WORLD_HORIZON_TINT,
            )
        val bounds = orbitRingBoundingBox(radiusM)
        val existing = worldHorizonMesh
        if (existing == null) {
            val mesh =
                runCatching { MeshResource.createWithMeshModel(model, bounds, "WorldHorizonRing") }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 视界圈网格失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return
            worldHorizonMesh = mesh
            Log.i(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 世界视界圈已装上 段数=$WORLD_HORIZON_SEGMENTS " +
                    "角半径=${"%.2f".format(halfAngleDegrees)}° " +
                    "线宽=${"%.2f".format(WORLD_HORIZON_LINE_HALF_WIDTH_DEG * 2f)}°",
            )
            worldRigs.forEach { attachWorldHorizonRingIfReady(it) }
        } else {
            runCatching { existing.replaceWithMeshModel(model, bounds) }
            worldRigs.forEach { rig ->
                attachWorldHorizonRingIfReady(rig)
                rig.horizon?.let { setEntityVisible(it, true) }
            }
        }
        worldHorizonAxis = normalized
        worldHorizonHalfAngleDeg = halfAngleDegrees
    }

    /** 收起世界视界线（飞出视界时由组合根调用）。 */
    fun clearWorldHorizonRing() {
        if (worldHorizonMesh == null && worldHorizonAxis == null) return
        worldRigs.forEach { rig -> rig.horizon?.let { setEntityVisible(it, false) } }
        worldHorizonAxis = null
        worldHorizonHalfAngleDeg = -1f
    }

    /**
     * 这一帧天球是否被"贴地覆盖"接管（`groundSkyRotation != null`）。
     *
     * 组合根用它决定两条辅助圈该按天球方向算、还是直接按当地 ENU 的 ±天顶算：
     * 贴地覆盖只是为了"星星相对地平线不动"，不承载天体几何，星与视界线的真实方向
     * 只由当地 ENU 决定（见 `PortholeEditorHost.ringWorldAxis`）。
     */
    fun isGroundSkyActive(): Boolean = groundSkyRotation != null

    /**
     * 两条天空圈**当前画在哪**的只读快照（调试指令 `ring status` 用）。
     *
     * 两条圈的顶点现在直接是 **Stage（世界）方向**，并且**不进** `rotatingEntities`
     * （BUG-0145 的结构性修法）：圈是世界辅助线，不随天球转，所以"轴"就是"画出来的方向"，
     * 不再有"基准方向 × 旋转"这一步。
     *
     * 判据：轴与当地天顶（ENU +Z 经 `enuToStage`）的点积应为
     * `+1`（逃逸圈，背离天体）/ `−1`（世界视界线，指向天体）。
     *
     * @return 只读快照；`*AxisStage` 为 `null` 表示这条圈还没建
     */
    fun skyRingAxes(): SkyRingAxes =
        SkyRingAxes(
            escapeAxisStage = escapeRingAxis,
            escapeHalfAngleDegrees = escapeRingHalfAngleDeg,
            horizonAxisStage = worldHorizonAxis,
            horizonHalfAngleDegrees = worldHorizonHalfAngleDeg,
            // 只作诊断：说明"天球"这一帧吃的是飞行姿态还是贴地覆盖（圈本身已经不吃了）
            skyFrameSource = when {
                groundSkyRotation != null -> SkyRingAxisFrame.GROUND
                skyRotation != null -> SkyRingAxisFrame.FLIGHT
                else -> SkyRingAxisFrame.NONE
            },
        )

    /**
     * 按**这一帧窗外画的天体表**驱动中央恒星的眩光（`showStarGlare`）。
     *
     * ## 为什么放在 `PortholeSpace` 而不是组合根
     *
     * 眩光必须盖在**同一颗、同一种颜色**的恒星上（BUG-0057 的教训：两套数据源画同一件事
     * 必然错位）。组合根以前只在自己那条巡航路径上算一次，到站快照 / 调试摆位
     * （走 [showSkyBodies]）就没有眩光 —— 负责人报的"恒星从远处看不发光"正是这个缺口。
     * 现在两条路径都在本类里，方向与颜色都取自同一份 `bodies`。
     *
     * ## 什么时候不画
     *
     * - 中心天体不是恒星（行星 / 黑洞 / 中子星没有"刺眼"这一说）；
     * - 贴地带（T3）内：那一段天球被切到当地 ENU 基，巡航眩光的方向对不上号，
     *   真正的太阳亮斑由 `advanceTerrainBand` 的地面太阳盘负责 —— 两团光会同时出现。
     *
     * @param bodies 窗外天体（主星在前，见 `SystemSkyLayout.bodiesOf`）
     */
    private fun showStarGlareOf(bodies: List<SkyBody>) {
        if (isTerrainActive()) {
            clearStarGlare()
            return
        }
        val lead = bodies.firstOrNull()
        if (lead == null || !lead.isStar) {
            clearStarGlare()
            return
        }
        val glare =
            StarGlareModel.glareOfBody(
                physicalHalfAngleDeg = lead.halfAngleDegrees,
                red = lead.red,
                green = lead.green,
                blue = lead.blue,
            )
        showStarGlare(lead.direction, glare)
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

    /**
     * 把某一组轨道线实体挂到天球根上（该组网格已就绪时）。
     *
     * @param groupIndex 组号（0 = 内）
     */
    private fun attachOrbitRingGroupIfReady(rig: SkyRig, groupIndex: Int): Boolean {
        if (rig.orbitGroup(groupIndex) != null) return true
        val mesh = orbitGroupMeshes[groupIndex] ?: return false
        val entity = createAdditiveLineEntity(mesh, "UniverseOrbitArcs$groupIndex") ?: return false
        skyRotation?.let { rotation -> applyRotation(entity, rotation.toSdkQuat()) }
        rig.skyAnchor.addChild(entity)
        rig.setOrbitGroup(groupIndex, entity)
        rig.rotatingEntities += entity
        return true
    }

    /** 把各组轨道线实体都挂上（已挂的跳过）。 */
    private fun attachOrbitRingsIfReady(rig: SkyRig): Boolean {
        var attached = false
        for (groupIndex in 0 until ORBIT_RING_GROUP_COUNT) {
            if (attachOrbitRingGroupIfReady(rig, groupIndex)) attached = true
        }
        return attached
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
        rig.skyAnchor.addChild(entity)
        rig.escape = entity
        // **不进** `rotatingEntities`、也不套天球旋转：圈的顶点已经是 Stage（世界）方向，
        // 它是一条"画在世界里"的辅助线，不是天球内容。跟着天球转会多转一层（BUG-0145）。
        return true
    }

    /**
     * 把天体世界视界线挂到一扇窗的天球根上。
     *
     * 与 [attachEscapeRingIfReady] 同一套"网格世界级共用 + 实体每扇窗一个"，但材质走
     * [createAdditiveLineEntity]（**无基色贴图**）：视界线是细长四边形带，贴上那张
     * "中心亮、边缘圆"的圆面贴图会在每一段中间亮一下、两头断开，看上去又变回虚线。
     * **不进** `rotatingEntities` —— 顶点已经是 Stage 方向，再转一次就会翻到背后（BUG-0145）。
     */
    private fun attachWorldHorizonRingIfReady(rig: SkyRig): Boolean {
        if (rig.horizon != null) return true
        val mesh = worldHorizonMesh ?: return false
        val entity = createAdditiveLineEntity(mesh, "UniverseWorldHorizonRing") ?: return false
        rig.skyAnchor.addChild(entity)
        rig.horizon = entity
        // 与逃逸圈同一条规矩：顶点是 Stage 方向，不跟着天球转（BUG-0145）。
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
                                    bindGuarded(sharedBodyImpostorTexture(), "加法天体实体")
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
        // 到站（及离站）时开 / 关黑洞的星空引力透镜。中间进度不动：
        // 透镜用的是到站角径，进近时开会让"小阴影配大环"（见 LENS_APPLY_PROGRESS）
        refreshSkyLens()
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
        if (skyBodies.isEmpty() && bodyImpostorMesh == null && planetProxyMeshes.isEmpty() &&
            starGlareMesh == null
        ) {
            return
        }
        skyBodies = emptyList()
        drawnTierPlan = emptyMap()
        failedTierPlan = emptyMap()
        detachStarLayer()
        clearPlanetSphereProxies()
        // 眩光是"中央恒星"的一层，天体层清空后它必须一起走：留着就是天球上一个没有本体的光斑
        clearStarGlare()
        // 天体层清空后旧签名不再代表任何画面：不清掉，重进同一个行星系的首帧会被挡掉
        bodyImpostorGate.reset()
        hideSurfaceView()
        worldRigs.forEach { rig -> rig.bodies?.let { setEntityVisible(it, false) } }
        Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 天体层已隐藏")
    }

    /**
     * 行星系层现在还有没有内容（实体或网格缓存）。
     *
     * 判据是"销毁真的有事可做"，不是"窗外看不看得见"：只隐藏过的实体也在这里算有内容 ——
     * 那正是要拆掉的那一类。组合根据此决定要不要叫 [disposePlanetSystemWorld]。
     */
    fun hasPlanetSystemWorldContent(): Boolean {
        if (bodyImpostorMesh != null || starGlareMesh != null) return true
        if (planetProxyMeshes.isNotEmpty() || planetRingMeshes.isNotEmpty()) return true
        if (orbitGroupMeshes.any { it != null }) return true
        if (starDiscMesh != null || starSurfaceTexture != null || starCoronaMesh != null) return true
        return worldRigs.any { rig ->
            rig.bodies != null ||
                rig.star != null ||
                rig.glare != null ||
                rig.planetProxies.isNotEmpty() ||
                rig.planetRings.isNotEmpty() ||
                rig.planetDiscs.isNotEmpty() ||
                (0 until ORBIT_RING_GROUP_COUNT).any { rig.orbitGroup(it) != null }
        }
    }

    /**
     * **销毁**行星系层（离开这个行星系时调）：代理 / 星环 / 轨道环 / 系统天体 /
     * 恒星眩光 / 中心天体三层，实体与 GPU 资源一起没了。
     *
     * ## 为什么不再"留缓存下次用"
     *
     * 负责人 2026-11-25 定的世界尺度契约：离开某级世界就销毁该级场景，只保留稳定 id
     * （`system.id` / `bodyPath`），回访时按同一 id 重建。理由不是省显存，而是
     * **显隐 / 停车这类"只藏不拆"的状态会让残留实体在下一次换天 / 换世界树之后
     * 被重新解释到别的相对方位上**（BUG-0103 的形态）。销毁之后没有"谁忘了清"这个问题。
     *
     * ## 顺序
     *
     * 先摘实体、再关资源。反过来的话平台可能还在用已关闭的网格画这一帧
     * （表现为闪一下黑，见 [GalaxyModelRig.close] 的同一条注释）。
     *
     * @param reason 调用原因（只进日志：`SYSTEM-DETACH` / 调试指令）
     * @return 一行读数（实体数 / 网格数），写进组合根日志
     */
    fun disposePlanetSystemWorld(reason: String): String {
        if (!hasPlanetSystemWorldContent()) {
            Log.i(TAG_PORTHOLE_SPACE, "SYSTEM-DISPOSE: 行星系层已销毁（$reason）无内容")
            return "无内容"
        }
        var entities = 0
        var meshes = 0

        // 1. 逐窗摘"世界级"实体：系统天体 / 轨道线 / 恒星眩光
        worldRigs.forEach { rig ->
            rig.bodies?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SYSTEM-DISPOSE: 摘系统天体实体失败 -> ${it.message}") }
                rig.rotatingEntities.remove(entity)
                entities++
            }
            rig.bodies = null
            for (groupIndex in 0 until ORBIT_RING_GROUP_COUNT) {
                rig.orbitGroup(groupIndex)?.let { entity ->
                    runCatching { rig.skyAnchor.removeChild(entity) }
                        .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SYSTEM-DISPOSE: 摘轨道线实体失败 -> ${it.message}") }
                    rig.rotatingEntities.remove(entity)
                    entities++
                }
                rig.setOrbitGroup(groupIndex, null)
            }
            rig.glare?.let { entity ->
                runCatching { rig.skyAnchor.removeChild(entity) }
                    .onFailure { Log.w(TAG_PORTHOLE_SPACE, "SYSTEM-DISPOSE: 摘恒星眩光实体失败 -> ${it.message}") }
                rig.rotatingEntities.remove(entity)
                entities++
            }
            rig.glare = null
        }

        // 2. 行星代理 / 星环 / 圆面：实体在这里摘掉，材质随实体一起丢
        clearPlanetSphereProxies()

        // 3. 代理与环的网格缓存（真正占 GPU 的那一份）
        planetProxyMeshes.values.forEach {
            closeQuietly(it.mesh, "行星球面代理网格（拆场）")
            meshes++
        }
        planetProxyMeshes.clear()
        planetRingMeshes.values.forEach {
            closeQuietly(it, "行星星环代理网格（拆场）")
            meshes++
        }
        planetRingMeshes.clear()

        // 4. 轨道环网格与登记表
        orbitGroupMeshes.forEachIndexed { index, mesh ->
            mesh?.let {
                closeQuietly(it, "轨道环网格$index（拆场）")
                meshes++
            }
        }
        orbitGroupMeshes.fill(null)
        orbitGroupDrawnPaths.fill(null)
        orbitGroupPendingPaths.clear()
        orbitRingsVisible = false

        // 5. 系统天体层 / 恒星眩光：网格 + 材质引用一起丢
        bodyImpostorMesh?.let {
            closeQuietly(it, "系统天体网格（拆场）")
            meshes++
        }
        bodyImpostorMesh = null
        bodyImpostorMaterial = null
        starGlareMesh?.let {
            closeQuietly(it, "恒星光斑网格（拆场）")
            meshes++
        }
        starGlareMesh = null
        starGlareDirection = null
        starGlareHalfAngleDeg = -1f
        starGlareBrightness = -1f

        // 6. 中心天体三层：摘实体 + 释放共享网格 / 贴图
        //    黑洞透镜图**留着**：它是每张 9.7 s 烘出来的，拆一次行星系不等一次重烘
        //    （同 `releaseStarResources` 的注释）。
        detachStarLayer()
        releaseStarResources(keepBlackHoleLensTexture = true)

        // 7. 本层的记账字段全部归零：销毁之后不允许留"字段还在、资源已关"的中间态
        skyBodies = emptyList()
        bodyImpostorGate.reset()
        lastActivePlanetProxyLabels = emptySet()
        planetProxyFades.clear()
        discSkipReasons.clear()

        val readout = "实体=${entities}件 网格=${meshes}件 恒星三层=已释放"
        Log.i(TAG_PORTHOLE_SPACE, "SYSTEM-DISPOSE: 行星系层已销毁（$reason）$readout")
        return readout
    }

    /**
     * 天体层要用的（绘制策略 + 贴图），**首次挂天体时**才解析。
     *
     * ## 主线程只建占位图集，行星圆面在后台补（BUG-0342）
     *
     * 真实图集的四张行星圆面要走 `PlanetSurfaceShader`，真机实测 **5020 ms**；它落在主线程
     * 就必然越过 5 s 输入派发超时 ⇒「应用无响应」弹窗。所以这里：
     *
     * 1. 缓存里已经有真实图集 ⇒ 直接用；
     * 2. 没有 ⇒ 建一份**占位图集**（每槽通用灰圆面，毫秒级）并把它当"当前图集"挂上，
     *    同时排一次后台补全；
     * 3. 补全回来 ⇒ [applyPrimedBodyDiscAtlas] 换绑一次贴图（UV / 几何都不变）。
     *
     * 为什么不是"先退化回加法圆面"：加法贴图是**单张**径向图，UV 必须覆盖全幅，
     * 换成图集要改 UV 与网格 ⇒ 得把天体实体拆了重挂，那是天体层最容易丢层的地方
     * （BUG-0064 / 0112 / 0115）。占位图集与真实图集**槽位布局完全相同**，只换像素。
     *
     * 实体圆面贴图带真 alpha，注册仍可能失败（`INVALID_CONTENT` / `NO_MEMORY`，KB C30）。
     * 建不出来照样退化回旧的**加法圆面**：观感回到"半透明"，但天体层还在 ——
     * 比整层消失（下面 `runCatching` 的默认结局）好得多。
     */
    private val bodyLayerPresentation: BodyLayerPresentation by lazy {
        val ready = cachedBodyDiscAtlasOrNull()
        if (ready != null) return@lazy BodyLayerPresentation(BODY_SOLID_DRAW_STYLE, ready)
        val presentation =
            runCatching {
                val placeholder = createPlaceholderBodyDiscAtlas()
                currentBodyDiscTexture = placeholder
                primeBodyDiscAtlasAsync(
                    earthSkin = earthSkin,
                    earthCloud = earthCloud,
                    executor = earthDiscUploadExecutor,
                    postToMain = { runnable -> earthDiscUploadHandler.post(runnable) },
                    onReady = ::applyPrimedBodyDiscAtlas,
                )
                BodyLayerPresentation(BODY_SOLID_DRAW_STYLE, placeholder)
            }
        presentation.getOrElse {
            Log.w(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 实体圆面贴图创建失败，天体层退化回加法圆面 -> ${it.message}",
            )
            // 退化路径不能走 `sharedBodyDiscTexture`：那会在主线程再烘一次 5 s 的行星圆面
            BodyLayerPresentation(SKY_ADDITIVE_DRAW_STYLE, sharedBodyImpostorTexture())
        }
    }

    /**
     * 后台补全的行星圆面图集就绪：把每个窗的天体材质换绑过去（**主线程**）。
     *
     * 与 [applyEarthDiscAtlas] 同一套纪律：`setBaseColorTexture(new)` 之后才退役旧图，
     * 写反了会关掉正在被材质引用的贴图（画面变白 / 变黑）。区别只有"没有观察基"——
     * 这张图是默认半球，不参与 [EarthDiscRefresher] 的方向记账。
     *
     * @param texture 新图集（已在 adapter 侧进缓存）
     * @param superseded 被顶掉的占位图集；`null` = 当时没有占位图（不该出现）
     */
    private fun applyPrimedBodyDiscAtlas(texture: TextureResource, superseded: TextureResource?) {
        if (disposed) {
            // 销毁路径已经把 `currentBodyDiscTexture`（就是这张占位图）关掉了，这里不能再关一次
            return
        }
        val material = bodyImpostorMaterial
        if (material == null) {
            // 天体实体还没建出来：缓存已经是新图，下一次挂载会取它；占位图没人引用，直接退役
            superseded?.let { com.spacetraveler.platform.TextureBinding.retire(it, "占位圆面图集退役") }
            Log.i(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 行星圆面图集就绪（天体实体未建，留待挂载）")
            return
        }
        val previous = currentBodyDiscTexture
        if (!com.spacetraveler.platform.TextureBinding.bindBaseColor(material, texture, "行星圆面图集")) {
            Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 行星圆面图集换绑失败（沿用占位图集）")
            return
        }
        currentBodyDiscTexture = texture
        // 旧图集上一帧也交给过材质，队列里可能还有一次异步写入 ⇒ 延迟退役
        if (previous != null && previous !== texture) {
            com.spacetraveler.platform.TextureBinding.retire(previous, "占位圆面图集退役")
        }
        Log.i(
            TAG_PORTHOLE_SPACE,
            "PORTHOLE-SPACE: 行星圆面图集换绑成功（占位 → 真实行星圆面，UV 未变）",
        )
    }

    /**
     * 天体网格的 UV 是否按**图集槽位**分配。
     *
     * 只有"实体圆面图集建出来了"时才按槽位分配。退化回加法圆面时贴图是单张径向图，
     * UV 必须覆盖全幅，否则圆面只会采到左半张、画出来是半个弧（见
     * `createBodyImpostorMeshModel` 的 `discAtlas` 参数）。
     *
     * @return `true` = 用图集槽位
     */
    private fun discAtlasEnabled(): Boolean =
        bodyLayerPresentation.style == BODY_SOLID_DRAW_STYLE

    /**
     * 给一扇窗挂上系统天体实体（网格还没建时直接返回）。
     *
     * 材质走 `BODY_SOLID_DRAW_STYLE`（**alpha over**），不是星点那种加法：
     * 天体是实体，加法混合会让银河带与星点**透过行星**继续画出来 —— 负责人 2026-11-03
     * 的截图里"远景行星半透明、没有实体"就是这个原因。理由详见
     * `SkyLayerDrawStyle.BODY_SOLID_DRAW_STYLE` 的注释。
     *
     * 贴图用的是**实体圆面图集**（`BodyImpostorTexture.createBodyDiscAtlas`：alpha 当覆盖度，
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
        // 圆面图集可能已经被"按观察者重烘"换过一张（BUG-0149 方案 A），新窗必须跟着用最新的
        val discTexture = currentBodyDiscTexture ?: presentation.texture
        val material =
            runCatching {
                    UnlitMaterial.create(presentation.style.blending.toSdkBlending())
                        .apply {
                            setBaseColor(Color4.WHITE)
                            bindGuarded(discTexture, "系统天体圆面")
                            setCullingMode(MaterialCullingMode.NONE)
                            setDepthWrite(presentation.style.depthWrite)
                            setDepthTest(true)
                            setApplyToneMapping(false)
                            setOpacity(1f)
                        }
                }
                .onFailure {
                    if (!bodyImpostorFailureLogged) {
                        bodyImpostorFailureLogged = true
                        logLayerBuildFailure("系统天体材质", it)
                    }
                }
                .getOrNull()
                ?: return false
        val entity =
            runCatching {
                    ModelEntity(mesh = mesh, material = material)
                        .apply { setName("UniverseSystemBodies") }
                }
                .onFailure {
                    // 材质还没被交给实体：所有权仍在本类，必须自己关（BUG-0112 的同族泄漏）
                    runCatching { material.close() }
                    if (!bodyImpostorFailureLogged) {
                        bodyImpostorFailureLogged = true
                        logLayerBuildFailure("系统天体实体", it)
                    }
                }
                .getOrNull()
                ?: return false
        bodyImpostorMaterial = material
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
     * 读实体的可见性。
     *
     * 与 [setEntityVisible] 对称：拿不到组件时返回 `false`（当作不可见），
     * 因为调用方只用它决定"要不要推进淡化斜坡"—— 读不到就当作没画，代价是多等一帧。
     *
     * @param entity 目标实体
     * @return `true` = 组件存在且可见
     */
    private fun isEntityVisible(entity: Entity): Boolean =
        runCatching { entity.components[ModelComponent::class.java]?.isVisible == true }.getOrDefault(false)

    /**
     * 本帧 T2 淡化斜坡的步长（秒），并把时钟推进到 [nowNanos]。
     *
     * 与球面代理的时钟分开：两个时钟共用一份的话，谁先调谁就把步长"吃掉"，
     * 另一条斜坡的步长恒为 0（首帧之后永远停住）。
     *
     * @param nowNanos 本帧时刻（`System.nanoTime()`，由调用方在帧首取一次）
     */
    private fun surfaceFadeDeltaSeconds(nowNanos: Long): Float {
        val previous = lastSurfaceFadeNanos
        lastSurfaceFadeNanos = nowNanos
        if (previous == 0L) return 0f
        return ((nowNanos - previous) * NANOS_TO_SECONDS).toFloat()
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
        // 先立"已销毁"标记再释放资源：后台线程可能正拿着这扇窗的贴图往主线程回投，
        // `submitBackgroundUpload` 的回调看到它就直接 close 新贴图，不再碰已回收的实体。
        disposed = true
        surfaceUploadExecutor.shutdown()
        // 地球圆面重烘：先停调度器，再关线程与它换下来的那张图（顺序反了会让后台结果回投到
        // 已销毁的实体上 —— 与 `surfaceUploadExecutor` 同一约定）
        earthDiscRefresher?.dispose()
        earthDiscUploadExecutor.shutdown()
        earthDiscUploadHandler.removeCallbacksAndMessages(null)
        currentBodyDiscTexture?.let { texture ->
            // 这张图刚交给材质过（异步写入可能还在队列里）⇒ 延迟退役，别当场 close
            com.spacetraveler.platform.TextureBinding.retire(texture, "圆面图集拆场")
        }
        currentBodyDiscTexture = null
        bodyImpostorMaterial = null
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
        sharedProceduralStarMesh?.let { closeQuietly(it, "程序化星点网格") }
        skyRigs.forEach { rig -> rig.dustMesh?.let { closeQuietly(it, "星尘网格") } }
        bodyImpostorMesh?.let { closeQuietly(it, "系统天体网格") }
        warpBeaconMesh?.let { closeQuietly(it, "跃迁信标网格") }
        orbitGroupMeshes.forEachIndexed { index, mesh -> mesh?.let { closeQuietly(it, "轨道环网格$index") } }
        escapeRingMesh?.let { closeQuietly(it, "逃逸圈网格") }
        worldHorizonMesh?.let { closeQuietly(it, "世界视界圈网格") }
        starGlareMesh?.let { closeQuietly(it, "恒星光斑网格") }
        voidGalaxyMesh?.let { closeQuietly(it, "虚空星系网格") }
        detachVoidGalaxyImpostor()
        coverMesh?.let { closeQuietly(it, "背景闪光壳网格") }
        atmosphereDomeMesh?.let { closeQuietly(it, "地面天空穹顶网格") }
        atmosphereDomeMesh = null
        cloudDomeMesh?.let { closeQuietly(it, "地面天空云穹顶网格") }
        cloudDomeMesh = null
        // GPU 云穹顶（SURF-13）：网格 / 材质 / 实体一起释放，否则每进出一次 Stage 漏一份
        releaseGpuCloudDome()
        // GPU 天空穹顶（SURF-13 / C2）：同上，两份额外的网格 / 材质
        releaseGpuSkyDome()
        // 云团粒子层的网格以前**漏关**（2026-11-25 审计）：拆舞台时只关了天穹 / 云穹 / 太阳盘，
        // 这一份每进出一次 Stage 就漏一张。与上面三个同生同死的资源，必须一起关。
        cloudPuffMesh?.let { closeQuietly(it, "云团粒子层网格") }
        cloudPuffMesh = null
        sunDiskMesh?.let { closeQuietly(it, "地面太阳盘网格") }
        sunDiskMesh = null
        sunDiskDirectionEnu = null
        sunDiskHalfAngleDeg = -1f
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
            rig.shaderSurface?.close()
            rig.shaderSurface = null
        }
        surfaceViewQuadMesh = null
        surfaceViewActive = false
        lastSurfaceViewRasterNanos = Long.MIN_VALUE
        surfaceViewFirstFramePending = true
        lastSurfaceViewReadout = null
        surfaceRasterNanosByWindow.clear()
        surfaceRasterFrameByWindow.clear()
        lastFootprintByWindow.clear()
        gpuGateReasonByWindow.clear()
        surfaceRenderTasks.clear()
        surfaceTextureBodyLabel = null
        clearPlanetSphereProxies()
        planetProxyMeshes.values.forEach { closeQuietly(it.mesh, "行星球面代理网格") }
        planetProxyMeshes.clear()
        planetRingMeshes.values.forEach { closeQuietly(it, "行星星环代理网格") }
        planetRingMeshes.clear()
        detachStarLayer()
        releaseStarResources()
        sharedStarPointMesh = null
        sharedStarHaloMesh = null
        sharedDeepSkyMesh = null
        sharedStarPointLightMesh = null
        sharedProceduralStarMesh = null
        // 星点表跟着网格一起丢：下一颗星系要重新按自己的权重表撒点
        proceduralStarSpecks = null
        proceduralStarGalaxyId = null
        worldContentTier = WorldContentTier.FULL
        lastAppliedLayerVisibility = null
        requestedSharedLayers.clear()
        lastSharedLayerAttemptFailed = false
        lastSharedLayerFailureNanos = 0L
        maxSharedLayerBuildMs.clear()
        bodyImpostorMesh = null
        warpBeaconMesh = null
        orbitGroupMeshes.fill(null)
        orbitGroupDrawnPaths.fill(null)
        orbitGroupPendingPaths.clear()
        orbitRingsVisible = false
        escapeRingMesh = null
        escapeRingAxis = null
        escapeRingAligned = null
        escapeRingHalfAngleDeg = -1f
        worldHorizonMesh = null
        worldHorizonAxis = null
        worldHorizonHalfAngleDeg = -1f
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
        detachRedshiftCurtain()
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
     *
     * ## 这里是唯一的释放点
     *
     * 八份资源在 [ensureStarResources] 里都 `toGlobal()` 过（[persistSharedResource]），
     * 平台不再替我们回收 —— 换一种说法：**忘记在这里关就等于泄漏**，
     * 而"别处也关一下"会把共用的那一份关掉，下一次挂载就撞
     * `closed MeshResource`（BUG-0112）。新增星体资源请一并加进这里。
     *
     * ## 黑洞透镜贴图例外：换天体时留着
     *
     * 它是**一组**烘出来的帧（模拟器 384² × 6 帧，一次几何 + 5 次着色），而"去趟中子星再回黑洞"
     * 在演示里很常见。清掉等于每次回来都要再冻几秒的降级画面。所以换表面时
     * 传 `keepBlackHoleLensTexture = true`，只在关闭场景（`dispose`）时真关。
     * 代价是至多 6 张 384² 贴图（≈3.4 MB）常驻，仍在预算内。
     *
     * @param keepBlackHoleLensTexture 换天体时保留已烘好的黑洞透镜帧
     */
    private fun releaseStarResources(keepBlackHoleLensTexture: Boolean = false) {
        starDiscMesh?.let { closeQuietly(it, "圆盘网格") }
        starSurfaceTexture?.let { runCatching { it.close() } }
        starCoronaMesh?.let { closeQuietly(it, "日冕网格") }
        starCoronaTexture?.let { runCatching { it.close() } }
        starLimbTexture?.let { runCatching { it.close() } }
        starJetCoreMesh?.let { closeQuietly(it, "射流核网格") }
        starJetSheathMesh?.let { closeQuietly(it, "射流鞘网格") }
        if (!keepBlackHoleLensTexture) {
            closeBlackHoleFrames()
        }
        starAccretionTexture?.let { runCatching { it.close() } }
        starDiscMesh = null
        starSurfaceTexture = null
        starCoronaMesh = null
        starCoronaTexture = null
        starLimbTexture = null
        starJetCoreMesh = null
        starJetSheathMesh = null
        // 烘焙作业在跑就取消：它的结果已经没人要了（换天体 / 关场景），没必要烧完 10 s
        blackHoleBakeJob?.cancel()
        blackHoleBakeJob = null
        // 星面 / 日冕的后台作业同理；作业里还没被取走的贴图由它自己关
        starBakeJob?.let { job ->
            job.cancel()
            job.close()
        }
        starBakeJob = null
        starTextureSeed = null
        starAccretionTexture = null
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
        if (!replaceStarDustMesh(existing, streaks, stableStarDustBounds(streaks))) {
            // 只报第一次：重烘是 40 Hz，失败后会反复重试，逐次打会把日志冲干净
            if (!dustReplaceFailureLogged) {
                dustReplaceFailureLogged = true
                Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 星尘网格替换失败（保留上一帧几何）")
            }
        }
        // 图层补建单独计价：它有 0.5 s 节流，但命中的那一帧要建实体 / 绑材质，
        // 与"换星尘顶点"混在同一个 `ST/starDustSwap` 里会把两者的量级看混（BUG-0065 §16）
        perfTrace("ST/skyLayerRepair") { maintainSkyLayers() }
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
                                    bindGuarded(sharedStarDustStreakTexture(), "星尘拖尾")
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
                                        bindGuarded(sharedStarGlareTexture(), "星点晕圈")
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
     * 程序化星点层实体（程序化档用）。
     *
     * 与 [addStarPoints] 完全同构，只换网格：星点来自该星系的 [SkyStarSpeckle] 而不是
     * HYG 星表。半径也必须是 [SkyLayerRadii.starPointRadiusM]（略小于背景球，
     * 否则整层看不见或被背景球包住，见 [SkyLayerRadii] 的类注释）。
     *
     * 材质刻意与 HYG 星点**同一套绘制策略**（[SKY_ADDITIVE_DRAW_STYLE]）：
     * 切换剖面时星点不该从"加法"变成"半透明"，否则同一条银河带会突然变暗。
     *
     * @param skyAnchor 天球根实体（局部原点 = 天球球心）
     * @return 实体；网格没建 / 建实体失败时为 null（调用方照常只放银河带）
     */
    private fun addProceduralStarPoints(skyAnchor: Entity): Entity? {
        val mesh = sharedProceduralStarMesh ?: return null
        return runCatching {
                val points =
                    ModelEntity(
                            mesh = mesh,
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
                        .apply { setName("UniverseProceduralStarPoints") }
                skyAnchor.addChild(points)
                points
            }
            .onFailure { logLayerBuildFailure("程序化星点", it) }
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
                                        bindGuarded(deepSkyAtlasProvider(), "深空形态图集")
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
        return createStarPointMesh(stars, radiusM, lens = skyLens).also { sharedStarPointMesh = it }
    }

    /** 取（必要时建）共用的亮星晕圈网格；与 [sharedStarPointMesh] 同一套理由。 */
    private fun sharedStarHaloMesh(stars: StarCatalog, radiusM: Float): MeshResource {
        sharedStarHaloMesh?.let { return it }
        return createStarHaloMesh(stars, radiusM, lens = skyLens).also { sharedStarHaloMesh = it }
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
                lens = skyLens,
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
                                        bindGuarded(deepSkyAtlasProvider(), "虚空星系")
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

}

/** 日志里保留两位小数（米）。 */
private fun Float.round2(): String = String.format("%.2f", this)

/**
 * 中子星射流的基色：同步辐射的蓝白（线性 RGB）。
 *
 * `(0.42, 0.70, 1.00)` 取自子项目 `ShellBody.photosphere` 的 `jets` 分支。
 * 不跟着表面色走：射流与光球的物理来源不同，跟着 10⁶ K 的归一化蓝白会被洗成同一个色块。
 */
private val JET_SYNCHROTRON_COLOR = LinearRgb(0.42f, 0.70f, 1.00f)

/**
 * 射流网格的**形状相位**（弯折绕轴的起始角，弧度）。
 *
 * 固定 0 是因为核 / 鞘两份网格在换星时**不重建**（建一次 0.5 s，KB 06 §7.4）：
 * 每颗星的差异放在磁轴方位上（由种子派生），形状本身共用一份。
 * 若将来要"每颗星的弯折都不一样"，这里换成按种子派生并接受重建代价。
 */
private const val JET_SHAPE_PHASE_RADIANS = 0.0

/** 图层建失败日志的抽样间隔（每 N 次打一条）。 */
private const val LAYER_FAILURE_SUMMARY_EVERY = 20

/**
 * 「天体层重建」那行日志里列几颗天体的图集槽位（按半角降序取前几）。
 *
 * 3 是"能覆盖一个系统里所有大天体"的最小值：太阳系里角径上得台面的通常只有
 * 主星 + 1–2 颗行星，其余 10 余颗在窗面上不到几像素，列出来只是噪声。
 */
private const val DISC_SLOT_SUMMARY_BODY_COUNT = 3

/**
 * 天球圆面总开关（ADR-0026 Phase B）。
 *
 * `false` 时整条路径回退到 2026-11-21 之前的画法（≥12° 球面代理 + T0 烘焙贴片），
 * 用来在真机上二分"这是圆面的问题还是别的问题"。**不是**运行期可调项：模拟器 / 真机
 * 选哪一版着色器由 [ensureSkyDisc] 按 `EmulatorRuntime.isEmulator()` 决定。
 */
private const val SKY_DISC_PLANETS_ENABLED = true

/**
 * 圆面接管的最小半角（度）。
 *
 * 低于这个角径，天体在 2064 px 宽的舷窗里只有**几像素**（1.2° ≈ 30 px），
 * 逐像素着色器与 128 px 级烘焙贴片的差别看不出来，而每颗天体一份材质 / 42 个端口的
 * 代价照付。取 1.2° 覆盖到"能看出圆面轮廓"的那一档（地球 ≈ 高度 3.4 万 km 以内）。
 */
private const val MIN_DISC_HALF_ANGLE_DEG = 1.2

/** 圆面实体名前缀（场景树 / 日志里认得出；`label` 拼在后面，一天体一份）。 */
private const val SKY_DISC_ENTITY_PREFIX = "SkyDisc-"

/**
 * 天球圆面的**窗面像素宽**（纹素），只喂 `PlanetSurfaceRecipe.footprintM` 的带限。
 *
 * 为什么不是 [SURFACE_VIEW_BASE_WIDTH_PX]（128）：那个数是 **CPU 光栅贴图**的宽度；
 * 圆面走 GPU，逐像素分辨率就是窗在屏幕上的实际像素宽。用 128 会把足迹放大 13 倍左右，
 * 着色器只留最低频那一段（云与地形细节被整片裁掉）。
 *
 * 1776 = 模拟器 2064×2208 截图里舷窗成像矩形的宽度（KB C72 实测 x≈285–2064）。
 * 真机上窗面像素更多，这一档只会更保守，不会画错。
 */
private const val SKY_DISC_WINDOW_WIDTH_PX = 1776

/**
 * 云团粒子层诊断日志的节流间隔（纳秒，2 s）。
 *
 * 只在 `BUG-0167 §18` 的取证期存在：它要区分「每帧都调了 show」与「每帧都在 hide」。
 * 间隔不能更短 —— 这条日志每行要读几个字段，1 s 以内会挤掉正常的 `T3-SKY` 行。
 */
private const val PUFF_DEBUG_INTERVAL_NANOS: Long = 2_000_000_000L

/**
 * 「圆面没接管」原因串 → 去重用的**类别键**（取第一个全角括号之前的文字）。
 *
 * 各出口的原因串都写成 `类别（逐帧会变的数字）`：
 * `注视锥外（最近窗法线夹角=47.0° 天体半角=0.03°）`、`角径过小（半角=7.60° < …）`。
 * 括号里那半截每帧都不同（夹角随飞船位置变），拿整串当去重键等于每帧一条。
 *
 * 为什么类别键只取到括号前：**括号前的类别才是"为什么没画"的答案**，括号里只是当帧的数值；
 * 而数值一旦进了去重键，日志量就由帧率决定（2026-11-23 实测 5 s 537 行，BUG-0183）。
 *
 * @param reason 一句原因串（见 [PortholeSpace.updatePlanetSphereProxies] 的各出口）
 * @return 括号前的类别；没有括号时返回整串（原样比较，行为与旧实现一致）
 */
internal fun discSkipLogCategory(reason: String): String = reason.substringBefore('（').trim()
