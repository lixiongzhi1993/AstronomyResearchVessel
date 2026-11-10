package com.spacetraveler.tablet

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.WindowViewport
import com.spacetraveler.surface.PlanetSurfaceView
import com.spacetraveler.surface.SurfaceBandSpec
import com.spacetraveler.surface.SurfaceContact
import com.spacetraveler.surface.PlanetSurfaceKind
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.star.PhotosphereSurfacePainter
import com.spacetraveler.universe.CenterBodySurfaceStyle
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.centerBodySurfaceOf
import com.spacetraveler.universe.starSeedOf
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.flight.CockpitShake
import com.spacetraveler.flight.ArrivalRecord
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightInput
import com.spacetraveler.flight.FlightOperation
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.isStationary
import com.spacetraveler.flight.ShakeModel
import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.flight.TierTransition
import com.spacetraveler.flight.VoidExitRecord
import com.spacetraveler.flight.describe
import com.spacetraveler.flight.isStartStopCrossing
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.navigation.FlightTelemetry
import com.spacetraveler.navigation.LocationChain
import com.spacetraveler.navigation.SkyFlightRig
import com.spacetraveler.navigation.SkyProfile
import com.spacetraveler.navigation.StarDustRig
import com.spacetraveler.navigation.StarDustWindowFrame
import com.spacetraveler.navigation.buildFlightTelemetry
import com.spacetraveler.navigation.formatWarpDistance
import com.spacetraveler.navigation.initialModelAttitude
import com.spacetraveler.navigation.initialShipAttitude
import com.spacetraveler.navigation.locationChainOf
import com.spacetraveler.navigation.shakeRotation
import com.spacetraveler.navigation.skyProfileOf
import com.spacetraveler.navigation.toSdkQuat
import com.spacetraveler.platform.DefaultContainerName
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.describe
import com.spacetraveler.navsphere.AnchorRay
import com.spacetraveler.navsphere.NavAnchorDrag
import com.spacetraveler.navsphere.NavSphereGeometry
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.anchorGripAllowed
import com.spacetraveler.navsphere.ShipAnchorPose
import com.spacetraveler.navsphere.NavSphereRenderState
import com.spacetraveler.navsphere.NavTargetBadge
import com.spacetraveler.navsphere.NavTargetMarker
import com.spacetraveler.navsphere.navTargetBadges
import com.spacetraveler.navsphere.navTargetDotLevel
import com.spacetraveler.navsphere.adapter.NavSpherePortalLayer
import com.spacetraveler.navsphere.adapter.NavSphereRig
import com.spacetraveler.settings.FoveationSettings
import com.spacetraveler.settings.NavSphereSettings
import com.spacetraveler.settings.SkyQualitySettings
import com.spacetraveler.hud.HUD_PORTAL_GLOW_COUNT
import com.spacetraveler.hud.HUD_PORTAL_MIN_VISIBLE_REVEAL
import com.spacetraveler.hud.HudDeckAutoCollapse
import com.spacetraveler.hud.HudDeckClick
import com.spacetraveler.hud.HudDeckHit
import com.spacetraveler.hud.HudDeckHubGrab
import com.spacetraveler.hud.HudDeckPortal
import com.spacetraveler.hud.HudDeckRasterizer
import com.spacetraveler.hud.HudDeckSide
import com.spacetraveler.hud.HudDeckSpec
import com.spacetraveler.hud.HudHoldDwell
import com.spacetraveler.hud.HudLockDwell
import com.spacetraveler.hud.HudPanelContent
import com.spacetraveler.hud.HudPanelExtras
import com.spacetraveler.hud.HudPanelPoint
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelRasterizer
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudPanelSpec
import com.spacetraveler.hud.HudPlanetRow
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.HudPointerSource
import com.spacetraveler.hud.HudPortalPhase
import com.spacetraveler.hud.HudSnapshot
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.edgeLineHeightMeters
import com.spacetraveler.hud.edgeLineWidthMeters
import com.spacetraveler.hud.followHudPanelPose
import com.spacetraveler.hud.hudCollapsedIconHit
import com.spacetraveler.hud.hudCursorPlacement
import com.spacetraveler.hud.hudDeckClickAction
import com.spacetraveler.hud.hudDeckContents
import com.spacetraveler.hud.hudDeckEdgeLinePose
import com.spacetraveler.hud.hudDeckHubPose
import com.spacetraveler.hud.hudDeckLineLabelAt
import com.spacetraveler.hud.hudDeckLockTargetAt
import com.spacetraveler.hud.hudDeckPick
import com.spacetraveler.hud.hudDeckSlotPose
import com.spacetraveler.hud.hudEdgeLineRgb
import com.spacetraveler.hud.hudHubPlacementDegrees
import com.spacetraveler.hud.hudPanelCrop
import com.spacetraveler.hud.hudPanelPointM
import com.spacetraveler.hud.hudPointerAzimuthDegrees
import com.spacetraveler.hud.hudPointerElevationDegrees
import com.spacetraveler.hud.hudPortalGlowRgb
import com.spacetraveler.hud.HudPortalGlowSquare
import com.spacetraveler.hud.wrapDegrees
import com.spacetraveler.hud.adapter.ControllerRaySource
import com.spacetraveler.hud.adapter.HudDeckCropMesh
import com.spacetraveler.hud.adapter.HudPanelEntity
import com.spacetraveler.hud.adapter.HudSolidQuadEntity
import com.spacetraveler.navigation.hudPlanetRows
import com.spacetraveler.navigation.skyRotation
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.navigation.OrbitRingRefreshGate
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemOrbitRings
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.ArrivalBodyPreload
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyTargetFinder
import com.spacetraveler.universe.GalaxySkyTextureCache
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.CelestialDepthCompression
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.StarGlareModel
import com.spacetraveler.universe.SkyBackdropPhase
import com.spacetraveler.universe.SkyBackdropTransition
import com.spacetraveler.lighting.SystemLightModel
import com.spacetraveler.lighting.SystemLightRig
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.VoidGalaxy
import com.spacetraveler.universe.VoidSkyLayout
import com.spacetraveler.universe.WAIT_ASSETS_TIMEOUT_SECONDS
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.sharedVoidSkyTexture
import com.spacetraveler.universe.systemBodyTargetsOf
import com.spacetraveler.warp.WarpEvent
import com.spacetraveler.warp.WarpExitBeacon
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpSkyHandoff
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit
import com.spacetraveler.universe.GalacticSkyLayout
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M
import com.spacetraveler.universe.PortholeSpace
import com.spacetraveler.universe.UniverseWorldDecorator
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.WINDOW_HEIGHT_M
import com.spacetraveler.universe.WINDOW_SILL_HEIGHT_M
import com.spacetraveler.universe.WINDOW_WIDTH_M
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.galaxyTileOf
import com.spacetraveler.universe.playerEyePositionM
import com.spacetraveler.debug.DEBUG_FLIGHT_AUTOPILOT
import com.spacetraveler.debug.DEBUG_APPROACH_DEMO
import com.spacetraveler.debug.DEBUG_SKY_BACKDROP_DEMO
import com.spacetraveler.debug.DEBUG_VOID_SKY_DEMO
import com.spacetraveler.debug.DEBUG_PROCEDURAL_SKY_DEMO
import com.spacetraveler.debug.DEBUG_MULTI_PORTHOLE_LAYOUT
import com.spacetraveler.debug.DEBUG_OBSERVATION_PORTHOLES
import com.spacetraveler.debug.DEBUG_PORTHOLE_EDIT_DEMO
import com.spacetraveler.debug.DEBUG_FLIGHT_INPUT_LOG
import com.spacetraveler.debug.DEBUG_STAR_DUST_LOG
import com.spacetraveler.debug.DEBUG_TIER_DRILL
import com.spacetraveler.debug.DEBUG_SKY_RADIUS_M
import com.spacetraveler.debug.DEBUG_COMPACT_SYSTEM_ID_PREFIX
import com.spacetraveler.debug.DEBUG_PLANET_SYSTEM_ID_PREFIX
import com.spacetraveler.debug.DEBUG_PLANET_VIEW_HALF_ANGLE_DEG
import com.spacetraveler.debug.DEBUG_START_IN_FRONT_OF_COMPACT
import com.spacetraveler.debug.DEBUG_START_IN_FRONT_OF_STAR
import com.spacetraveler.debug.DEBUG_START_NEAR_PLANET
import com.spacetraveler.debug.DEBUG_START_NEAR_STAR
import com.spacetraveler.debug.DEBUG_STAR_SYSTEM_ID_PREFIX
import com.spacetraveler.debug.DEBUG_STAR_VIEW_DISTANCE_AU
import com.spacetraveler.debug.DEBUG_WARP_AIM_TARGET
import com.spacetraveler.debug.DEBUG_WARP_DRILL
import com.spacetraveler.debug.DEBUG_TABLET_START_IN_FLIGHT
import com.spacetraveler.debug.DEBUG_TABLET_UI_TOUR
import com.spacetraveler.debug.DEBUG_HMD_TRACKING_LOG
import com.spacetraveler.debug.command.DebugCommand
import com.spacetraveler.debug.command.DebugCommandInbox
import com.spacetraveler.debug.command.DebugCommandServer
import com.spacetraveler.debug.command.FaceTarget
import com.spacetraveler.debug.command.TabletAppTarget
import com.spacetraveler.debug.command.describe
import com.spacetraveler.debug.perf.ProcessResourceMonitor
import com.spacetraveler.window.activity.GazeDirectionSmoother
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.activity.WorldContentTierGate
import com.spacetraveler.window.demo.installFlightViewport
import com.spacetraveler.window.demo.installMarkedWallViewport
import com.spacetraveler.window.demo.installMultiPortholeLayout
import com.spacetraveler.window.demo.installObservationPortholes
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PortholeScene
import com.spacetraveler.window.render.RealPortholeUniverse
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.render.buildRoomSurfaces
import com.spacetraveler.window.render.viewedFromRoomSide
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.editing.PortholeEditorState
import java.io.File
import java.io.FileOutputStream
import java.util.EnumMap
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import com.spacetraveler.window.pages.PortholePage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 舷窗编辑系统的**组合根**：把"房间扫描 / 场景容器 / 贴图"三路异步输入合成一套编辑状态。
 *
 * ## 为什么需要这一层
 *
 * 三样输入到得先后不定：
 *
 * | 输入 | 什么时候到 |
 * | --- | --- |
 * | 场景内容容器 `content` | `SpatialView` 的 `initial`，启动时一次 |
 * | 房间扫描 `RoomScan` | 协程里，环境系统按需加载，1–10 s |
 * | 星空贴图 | `content` lambda 里同步生成（约 2 MB，耗时百毫秒级） |
 *
 * 面板一出现就要能画（否则玩家看到空白板），但编辑器要等墙面才知道"窗建在哪"。
 * 所以面板先注册（显示"正在扫描"），输齐了再建状态。`sync()` 幂等，
 * 先到的先存下，后到的补上。
 *
 * ## 与旧舷窗的关系
 *
 * 旧矩形舷窗（`universe/Porthole.kt`）已于 2026-10-31 **删除**，
 * 现在场景里只有组合几何舷窗这一条路径。融合要求注册表里至少有一扇 `REAL` 舷窗，
 * 多舷窗测试布置会先写进几扇真实窗，所以「融合保存」可以直接验。
 */
class PortholeEditorHost(context: Context) {

    /**
     * 应用上下文：只在调试路径上用（把烘焙好的天图导出成 PNG，见 [dumpGalaxySkyBitmap]）。
     *
     * 存 `applicationContext` 而不是 Activity：宿主可能比 Activity 活得久，
     * 拿 Activity 引用会让整棵视图树泄漏。
     */
    private val appContext: Context = context.applicationContext

    /**
     * 系统设置（星空画质等）。
     *
     * 放在宿主上而不是 Compose 的 `remember`：设置页与组合根（换贴图）都要读它，
     * 而且面板被平台重建时设置不能丢。
     */
    val skyQuality = SkyQualitySettings(context)

    /**
     * 导航球设置（球半径 / 飞船标定物可见性）。
     *
     * 与 [skyQuality] 同样放在宿主上：平板设置页写它、组合根每帧读它，
     * 面板被平台重建时不能丢。
     */
    val navSphereSettings = NavSphereSettings(context)

    /**
     * 分级渲染设置（注视分区开关 + 注视区半角）。
     *
     * 与 [skyQuality] / [navSphereSettings] 同样放在宿主上：平板设置页与调试指令都写它，
     * 组合根每帧读它灌进 `PortholeScene.setGazePartition`（`settings/FoveationSettings.kt`）。
     */
    val foveationSettings = FoveationSettings(context)

    /**
     * 注视方向平滑器（τ = 200 ms）。
     *
     * 判档用的是它的输出而不是原始头朝向：原始朝向叠着头姿抖动，直接判会让内容档
     * 在阈值上每帧翻转（ADR-0017 §3.3）。切注视分区 / 重新标定后要 [GazeDirectionSmoother.reset]。
     */
    private val gazeSmoother = GazeDirectionSmoother()

    /** 已经灌进场景的注视区半角（`null` = 关）；`null` 同时表示"还没灌过"。 */
    private var appliedGazeHalfAngleDeg: Float? = null

    /**
     * 世界级内容档的判定器（[WorldContentTierGate]）。
     *
     * 与 [gazeSmoother] 同类：纯领域对象放在组合根，每帧喂一次判档结果。
     * 切注视分区 / 重建场景后要 `reset()` —— 否则会带着上一套参数攒下的停留时间。
     */
    private val worldContentTierGate = WorldContentTierGate()

    /** 编辑器状态；房间扫描完成前为 null（面板显示"正在扫描房间"）。 */
    var state: PortholeEditorState? by mutableStateOf(null)
        private set

    /**
     * 驾驶会话；房间扫描完成、确定船头朝向前为 null。
     *
     * 界面拿它当 `FlightControl` 用（只调 press / release / setAxis），
     * 不知道内部是 `FlightSession`，也不知道动力学参数。
     */
    var flight: FlightSession? by mutableStateOf(null)
        private set

    /** 驾驶 HUD 快照（约 10 Hz 更新，避免每帧重组面板）。 */
    var telemetry: FlightTelemetry by mutableStateOf(FlightTelemetry.IDLE)
        private set

    /**
     * 平板的导航状态（主屏 ⇄ 舷窗应用 ⇄ 各子页）。
     *
     * 放在宿主而不是 Compose 的 `remember`：面板可能被平台重建，
     * 导航位置不能跟着丢（见 [TabletShellState] 的注释）。
     */
    val shell = TabletShellState()

    /** 已建好的编辑器场景（注册表 → 实体树）。 */
    private var scene: PortholeScene? = null

    /** 舷窗注册表（唯一写者）。 */
    private val registry = PortholeRegistry()

    /** 编辑会话。 */
    private val session = PortholeEditSession(registry)

    private var content: SpatialViewContent? = null
    private var scan: RoomScan? = null
    private var texture: TextureResource? = null
    private var catalog: StarCatalog? = null

    /** 深空星表（星系 / 星云 / 星团 / 星系团）：星空的一层，同时用于"船头目标"检索。 */
    private var deepSky: DeepSkyCatalog? = null

    /** 跃迁目标表（星系团 + 程序化成员）；`null` = 星表没到 / 没有带距离的团。 */
    private var warpTargeting: WarpTargeting? = null

    /** 窗外宇宙工厂；换星空贴图、施加天球旋转都要用到它。 */
    private var space: PortholeSpace? = null

    /**
     * 舱内那盏"中央恒星"平行光（B→A 光照方案的第二半）。
     *
     * 它照亮的是**房间里的 PBR 材质**（窗框、离墙玻璃、平板背板），不是窗外的天体：
     * 窗外那些是 impostor / Unlit，不吃光（KB：不需要光照就用 `UnlitMaterial`）。
     */
    private var systemLight: SystemLightRig? = null

    /** `light intensity` 调试覆盖（`null` = 按光度 / 距离自动算）。 */
    private var systemLightIntensityOverride: Float? = null

    /** `light dir` 调试覆盖的天球方向（`null` = 跟随恒星）。 */
    private var systemLightDirectionOverride: Vec3? = null

    /** 最近一次写进灯的方向 / 强度 / 颜色，只用于 `light status` 读数。 */
    private var systemLightReport: String = "未启用"

    /** 飞行姿态 → 天球旋转的唯一接线。 */
    private var skyRig: SkyFlightRig? = null

    /**
     * 近处星尘的流动模型（速度感的唯一来源）；**每扇窗一个场**。
     *
     * 它**不属于**天球：天球在无穷远、只在转向时转；星尘在近处、按船的平移/转向流动。
     * 每扇窗必须有独立的一份粒子状态，因为几何烘在**该窗的局部坐标**里
     * （见 `StarDustWindowFrame` 与 `StarDustRig` 的类注释）。
     */
    private var starDustRig: StarDustRig? = null

    /** 星尘网格原地替换的累计次数；[DEBUG_STAR_DUST_LOG] 打开时打进日志。 */
    private var dustMeshUpdateCount: Long = 0L

    /** 距离上一次星尘状态日志的秒数（调试日志节流用）。 */
    private var dustLogElapsedSeconds: Float = 0f

    /**
     * 上一帧**船头轴**在 Stage 坐标里的方向（`A · (−Z)`，即锚点模型 / 未来飞船模型的机头）。
     *
     * 只用于日志取证：前进时各窗的"流向·窗外"应当有确定的符号（见 [logStarDustState]）。
     */
    private var dustNoseStageDirection: Vec3? = null

    /**
     * 座舱抖动状态机（换挡 / 启停）。
     *
     * 它**不属于**飞行域：抖动不改变任何飞行状态，只是窗外宇宙的一层相对运动。
     * 所以放在组合根，由 [advanceFlight] 在"这一帧发生了换挡 / 启停"时触发。
     */
    private val cockpitShake = CockpitShake()

    /** 上一帧的前进速度（km/s）：用来判"0 速度 ↔ 低速"的边沿。 */
    private var previousForwardSpeedKmPerSecond: Double = 0.0

    /**
     * 本帧有"退出跃迁抵达"，抖动要用 `WARP_EXIT`（AC）而不是档位切换（BD）。
     *
     * 由 [handleWarpExit] 置位、[updateShake] 消费：抵达会强制把档位落回超巡，
     * 若按档位切换触发，玩家看到的抖动就变成"换挡顿挫"而不是"退出跃迁"。
     */
    private var pendingArrivalShake: Boolean = false

    /** 上一次已经为它触发过抖动的档位迁移；防止同一迁移每帧重复触发。 */
    private var lastShakenTransition: TierTransition? = null

    /**
     * 最近一次抵达的**行星系**（`null` = 还没到过行星系，或到的是星系 / 星系团）。
     *
     * ## 为什么缓存这一份
     *
     * 三处要用同一份：窗外天体层（[PortholeSpace.showSkyBodies]）、
     * 跃迁面板的"已抵达"小节、日志。每处自己去生成一次会得到三个对象，
     * 一旦生成参数不一致就会出现"面板说 4 颗、天上画 5 颗"。
     */
    private var arrivedSystem: PlanetarySystem? = null

    /**
     * 抵达**星系 / 星系团**时面板上那一行摘要（`null` = 当前抵达的不是这两个层级）。
     *
     * 行星系的摘要由 [arrivedSystem] 自己给出（`PlanetarySystem.summary()`），
     * 这里只补"没有行星系、但仍然要告诉玩家我在哪"的那一半。
     */
    private var arrivalHeadline: String? = null

    /** 已挂到窗外的那批天体（场景重建后要重新挂一次，不必再生成）。 */
    private var arrivedBodies: List<SkyBody> = emptyList()

    /**
     * 当前窗外已经应用的**天空剖面**；`null` = 还没应用过（开局第一次）。
     *
     * 用它去重：剖面只在**层级变化**时切一次，不是每帧比较。
     * 切换本身要走背景闪光（`requestSkySwap`），所以这个值在**请求时**就写，
     * 不等到盖满那一帧 —— 否则 0.3 s 窗口内的第二个事件会重复请求一次。
     */
    private var appliedSkyProfile: SkyProfile? = null

    /**
     * [appliedSkyProfile] 为程序化档时，天图对应的是哪个星系。
     *
     * 为什么剖面之外还要记 id：从 A 星系飞进 B 星系，剖面**还是程序化档**，
     * 但天必须换一张。只比 `appliedSkyProfile` 会让第二次抵达保留 A 的星空 ——
     * 那是最难发现的一类错误（窗外看着"挺正常"，只是不在这个星系里）。
     */
    private var appliedProceduralGalaxyId: String? = null

    /**
     * 程序化档**当前绑定**的那张 GPU 天图（本类拥有）。
     *
     * 与照片贴图分开持有：照片贴图的所有权在调用方（同一张还给穹顶用），
     * 这张只给舷窗用，所以离开程序化档时由本类 `close()`。
     */
    private var proceduralSkyTexture: TextureResource? = null

    /** [proceduralSkyTexture] 是哪个星系的天图；`null` = 还没绑过。 */
    private var proceduralSkyGalaxyId: String? = null

    /** 程序化档正在等哪一张天图（后台烘焙中）；`null` = 没有在等。 */
    private var pendingProceduralGalaxyId: String? = null

    /**
     * 天图注册失败过的星系 id（本次舞台生命周期内不再重试）。
     *
     * 不加这个的话，池子不足时每一帧都会 `TextureResource.create` 失败一次：
     * 按 72 Hz 刷日志，还会反复申请失败，把真正需要内存的路径拖得更慢。
     * 失败后保留当前底图（通常是照片那张），窗外仍然是能看的天空。
     */
    private var proceduralSkyFailedGalaxyId: String? = null

    /**
     * 程序化天图的换底是否**已排进**闪光队列。
     *
     * 闪光要 0.3 s，而帧循环每帧都会检查"待换的天图就绪了吗"：
     * 不记这个标记就会在等待期间每帧请求一次，把"背景切换被拒"刷满日志
     * （实测 2 行/0.3 s）。被放弃时由 `onAbandoned` 复位。
     */
    private var proceduralSkySwapQueued: Boolean = false

    /**
     * 已经**处理过**的那个落点行星系 id（抵达前的门）。
     *
     * ## 它是什么
     *
     * 跃迁还剩 30 s 以内时，[FlightSession.predictedLanding] 会给出"接下来要落到哪个
     * 行星系"；本类据此**提前**生成并挂上那套天体。处理完 = 这一行被写上 id
     * （装好了，或者确认"这套天体画不出来、放行"）。
     *
     * ## 为什么它同时是"就绪探针"
     *
     * `FlightSession` 的 `arrivalReadiness` 读的就是这个字段（`== landing.system.id`）。
     * 用字段而不是回调，是为了让"好了没有"只有**一个**可读事实：
     * 处理落点的地方写它，判就绪的地方读它，中间没有第二个状态机。
     *
     * ## 为什么"画不出来"也算处理过
     *
     * 如果生成失败还坚持不开门，倒计时永远不出现、飞船会悬在"剩余 0 s"上，
     * 看起来像卡死。宁可窗外没有天体（`showArrivalOf` 会写"结构里没有可落的天体"），
     * 也不要让玩家动不了。
     *
     * 抵达 / 空中退出时会被改掉：抵达后它就是刚落到的那个系统；空中退出清 `null`
     * （虚空里没有加载好的天体，下一次跃迁要重新预加载）。
     */
    private var preloadedSystemId: String? = null

    /**
     * 落点天体后台预加载（门 1）。
     *
     * Ready/Failed 后写 [preloadedSystemId]；主线程只 bind，不在飞行帧里同步生成。
     */
    private val arrivalBodyPreload = ArrivalBodyPreload()

    /**
     * 系内超巡语义船位；`null` = 不在行星系旁或尚未到站初始化。
     */
    private var systemCruise: SystemCruiseState? = null

    /** 到站时主星天球方向（超巡重算窗外排布用）。 */
    private var cruiseStarDirection: Vec3? = null

    /** 当前驻留的行星系（超巡刷新窗外用）。 */
    private var cruiseSystem: com.spacetraveler.universe.PlanetarySystem? = null

    /**
     * 到站落点距（AU）：引力井限速与径向压缩的参照。
     *
     * 与 [SystemCruiseState.dockedAt] 用的是同一个数；空中退出后清掉。
     */
    private var cruiseArrivalDistanceAu: Double = 0.0

    /**
     * 行星轨道线重建账本：上一次烘进网格的是"哪个船位 + 锁了哪颗行星"。
     *
     * 收成一个对象而不是两个字段，是为了让"读旧值 / 写新值"只有一种顺序 ——
     * 分开放在两个字段里，先写后判会把"锁定变了"这件事吃掉（BUG-0023）。
     */
    private val orbitRingRefresh = OrbitRingRefreshGate()

    /**
     * 本帧画出去的那个逃逸圈轴向（**天球方向**）；`null` = 本帧没有干扰圈。
     *
     * 供调试指令 `face escape` 用：指令必须与**画出来的那个圈**同源，
     * 另算一份（自己做一次基变换）会让船头对准的方向与圈心差几度，
     * 于是"明明对准了圈心、锥内却不亮"。
     */
    private var lastEscapeAxisStageDirection: Vec3? = null

    /**
     * 运行时调试指令队列：网络线程投递、帧循环执行（见 `debug/command`）。
     *
     * 之所以要排队而不是在 HTTP 线程直接执行：飞行状态与场景实体都是单写者，
     * 跨线程写会与帧循环并发改同一份状态。
     */
    private val debugCommandInbox = DebugCommandInbox()

    /** 局域网调试通道；`null` = 未启动（release 包 / 端口被占用）。 */
    private var debugCommandServer: DebugCommandServer? = null

    /**
     * 「下一帧把眼位报成不可信」的一次性标记（`render trust drop`，**调试用**）。
     *
     * 为什么要有：模拟器头姿一直有效，造不出"单帧丢失"，而"分级停用 → 防抖恢复"
     * 是 E3 唯一需要人工注入才能验的路径。消费即清（见 [activityPoseSample]），
     * 所以它只影响一帧，正好复现真机上要防的那种毛刺。
     */
    private var dropEyeTrustOnce = false

    /**
     * 容器的导航句柄（`LocalSpatialNavigator`），`panel hide/show` 用它收起 / 恢复默认窗口。
     *
     * 由 `UniverseStage` 在组合好之后注入（本类拿不到 Compose 的 CompositionLocal）。
     * `null` = Stage 还没组合完，或本包没有可导航的容器；此时指令返回一句可读的失败原因，
     * 不抛异常 —— 调试通道起不来不该拖死帧循环。
     */
    private var windowNavigator: SpatialNavigator? = null

    /**
     * 平板背板是否已被"收到视野外"（`tablet hide`）。
     *
     * 只用于状态回显与"收起后不要被帧循环重新摆回来"：
     * 背板实体始终存在（见 [SetTabletVisible][com.spacetraveler.debug.command.DebugCommand.SetTabletVisible] 的注释）。
     */
    private var tabletParked: Boolean = false

    /**
     * 表面接触锁存：飞船正贴在某个天体间隙内（每帧压住前进速度）。
     *
     * 有它才能把「撞停」做成状态而不是一次性动作 —— `FlightDynamics.step` 每帧都按
     * 杆位重新加速，单次归零下一帧就恢复原速。同时让 `SURFACE-GATE` 只在进入 /
     * 离开接触时各打一行日志，不会每帧刷屏。
     */
    private var surfaceContactLatched: Boolean = false

    /**
     * 本帧真正发生接触的天体名；`null` = 本帧没有接触。
     *
     * 只用于日志：`SURFACE-GATE` 需要说清"贴的是哪颗"，否则多颗天体同时在近处时
     * 分不清是行星还是主星触发的撞停。
     */
    private var contactBodyLabel: String? = null

    /** 本帧接触时的**最小离地高度**（米，可为负 = 已进入地形内部）。只用于日志读数。 */
    private var contactAltitudeM: Double = 0.0

    /**
     * 本帧最近那个天体的**物理半角**（度，`asin(R/d)`）。
     *
     * 面板「天体」那行的次读数用它：玩家想知道的是"它在我视野里有多大"，
     * 而离地高度对大小天体不能横向比较（同样 1000 km，恒星几乎没有张角）。
     */
    private var contactHalfAngleDegrees: Float = 0f

    /**
     * 岩质行星的解析高度场缓存（按行星名）。
     *
     * ## 为什么必须缓存
     *
     * `TerrainHeightField.forBody` 每次会派生 3 个种子并构造对象；近域每帧对每颗行星
     * 调一次就是每帧十几次分配。更关键的是**碰撞与着色必须是同一个地形**：
     * T2 着色器走 `PlanetSurfaceView.painter`（内部 `forBody`），
     * 若这里每帧新建一个实例，只要振幅或种子的派生方式有一丁点不同，
     * 就会"撞在一座看不见的山上"。同名字 → 同实例 → 结论可复现。
     *
     * 生命周期：随 `cruiseSystem` 一起清空（见 `clearCruiseSystem` 一类的收尾处）。
     */
    private val terrainFieldsByPlanetName = mutableMapOf<String, TerrainHeightField>()

    /**
     * T2 曲壳带是否处于激活状态（回滞：60° 进入、58° 退出）。
     *
     * 与 `SurfaceBandSelector` 同样只由渲染侧单线程读写；不共用那个选择器是因为
     * 它的状态属于"玩家脚下那颗天体"，而这里是"窗外最大那颗"——贴地看一颗行星时，
     * 窗外另一颗远处天体的张角完全可能更大，两者的带不一定是同一条。
     */
    private var surfaceShellBandLatched: Boolean = false

    /**
     * 上一帧的升档锁状态，用来把「锁上 / 解锁」打成分辨率更高的一行日志。
     *
     * 与 [surfaceContactLatched] 分开：接触锁存说的是"撞停"，这个说的是"能不能加速"，
     * 两者可以不同时发生（例如在 30 万 km 外就已经锁升档，但还没接触）。
     */
    private var upshiftLockLatched: Boolean = false

    /**
     * 上一帧是否处在**逃逸锥**内（背对天体），用来打「进入 / 离开」的日志。
     *
     * 与 [upshiftLockLatched] 分开：锁存是回滞用的，这个是玩家朝向的实时状态。
     */
    private var escapeConeLatched: Boolean = false
    /** 程序化天图绑定失败后允许再试一次的星系 id。 */
    private var proceduralSkyRetryGalaxyId: String? = null

    /**
     * 跃迁途中正在显示的远方目标星系 impostor 的 id；`null` = 当前没挂。
     *
     * 用来在窗口提交 / 空中退出时只清「途中占位」，避免误清虚空档的团成员层。
     */
    private var warpApproachImpostorGalaxyId: String? = null

    /** 窗口期已对某个星系发起过提交（避免每帧重复 requestSkySwap）。 */
    private var warpSkyCommitRequestedGalaxyId: String? = null

    /** 距离上一次操作面输入日志的秒数（[DEBUG_FLIGHT_INPUT_LOG] 节流用）。 */
    private var inputLogElapsedSeconds: Float = 0f

    /** 距离上一次头姿日志的秒数（[DEBUG_HMD_TRACKING_LOG] 节流用）。 */
    private var hmdLogElapsedSeconds: Float = 0f

    /** 上一次记入日志的输入快照；用于边沿触发（轴值跳变立刻记一行）。 */
    private var lastLoggedInput: FlightInput? = null

    /** 上一次记入日志的推力杆位置；`null` = 还没记过（杆位不在 [FlightInput] 里）。 */
    private var lastLoggedLever: Float? = null

    /** 上一次记入日志的档位；用于只在**迁移那一次**打一行档位日志。 */
    private var lastLoggedTier: ThrottleTier? = null

    /** 上一次记入日志的跃迁相位；只在**变化那一次**打一行（心跳式日志会淹掉自己）。 */
    private var lastLoggedWarpPhase: WarpPhase? = null

    /** 上一次记入日志的跃迁目标 id；用于"锁定 / 清空"各打一行。 */
    private var lastLoggedWarpTargetId: String? = null

    /**
     * 上一次记入日志的"船头候选"目标 id；候选变化那一次打一行。
     *
     * 导航球不再自动锁定之后，"点了锁定却没反应"最常见的两个原因就是
     * ①视野里确实没有候选 ②候选是被别的东西顶掉的 —— 这行日志是唯一能区分它们的证据。
     */
    private var lastLoggedHeadingCandidateId: String? = null

    /** 距下一次跃迁倒计时日志的累计秒数（只在跃迁途中且有倒计时时消耗）。 */
    private var warpCountdownLogElapsedSeconds: Float = 0f

    /** 是否已经记过"等待目标天体加载"那一行；用于"开始了"只记一次，就绪后复位。 */
    private var lastLoggedAwaitingLoad: Boolean = false

    /**
     * 是否已经记过"速度距离匹配补偿"那一行。
     *
     * 它同时兼任"窗口刚打开"的边沿标记：补偿结束 → 窗口打开，那一刻记一行
     * `WARP-WINDOW-OPEN`。玩家最能感知的两件事（还在等 / 可以退出了）各一行。
     */
    private var lastLoggedAwaitingMatch: Boolean = false

    /** 船头目标检索（预先把 2000 多个天体的方向算好，避免每帧做三角函数）。 */
    private var targetFinder: DeepSkyTargetFinder? = null

    /** 上一次更新 HUD 的时间（纳秒）；用于把 HUD 刷新压到 [HUD_REFRESH_INTERVAL_NANOS]。 */
    private var lastTelemetryNanos: Long = 0L

    /** 自动演示已经跑了多久（秒）；只有 [DEBUG_FLIGHT_AUTOPILOT] 打开时才累加。 */
    private var autopilotElapsedSeconds: Float = 0f

    /**
     * 星体动画累计秒数（单调递增，与飞行状态无关）。
     *
     * 为什么单独一个计时器：它要驱动"恒星自转 / 日珥脉动"，而飞行层在**姿态不变时会
     * 跳过更新**（`SkyFlightRig.apply` 的 `closeEnoughTo` 短路）。挂在飞行状态上
     * 会导致"站着不动时恒星定格"。
     */
    private var starAnimationSeconds: Float = 0f

    /** 档位钻取已经跑了多久（秒）；只有 [DEBUG_TIER_DRILL] 打开时才累加。 */
    private var tierDrillElapsedSeconds: Float = 0f

    /** 档位钻取当前处在时间表第几段；`-1` = 还没开始。 */
    private var tierDrillSegment: Int = -1

    /** 自动演示当前处在时间表第几段；`-1` = 还没开始。 */
    private var autopilotSegment: Int = -1

    /** 面板实体：`initial` 里可能还没登记好，留着重试。 */
    private var panelEntity: Entity? = null

    /** 平板背板是否已挂上（挂过一次就不再重复挂，否则会叠出两块）。 */
    private var tabletAttached = false

    /**
     * 平板背板实体。搬动平板 = 改它的 `TransformComponent`（面板是它的子实体，跟着走）。
     * 挂上之前为 `null`。
     *
     * 类型是 `Entity` 而不是 `ModelEntity`：现役壳体是 `Entity.loadSuspend` 出来的 GLB 实体
     * （`assets/tablet/tablet_shell.glb`），只有降级路径才会是程序化的 `ModelEntity`。
     */
    private var tabletBackplate: Entity? = null

    /**
     * 提前加载好的平板壳体实体（还没挂上时为"待用"）。
     *
     * 为什么要提前：[`loadTabletShellAsync`] 实测在模拟器上要 **971 ms**，同步做会卡住
     * 主线程（面板挂载又必须等它），所以拆成"先在后台加载 → 加载完再挂"。
     */
    private var tabletShell: Entity? = null

    /**
     * 壳体加载结果：`false` = 还在加载，`true` = 已失败（挂盒体兜底）。
     *
     * 与 [tabletShell] 一起表达三态（加载中 / 就绪 / 失败），避免"失败后每次 sync 都重试"。
     */
    private var tabletShellFailed = false

    /** 壳体加载用的作用域：跟着 host 生命周期，`dispose()` 里取消。 */
    private var tabletShellScope: CoroutineScope? = null

    /** 壳体加载任务；非空 = 已经起过（不重复加载）。 */
    private var tabletShellJob: Job? = null

    /** 头姿来源；第一次请求"打开平板终端"时启动，`dispose()` 时停止。 */
    private var headPose: HmdPoseSource? = null

    /**
     * 最近一次采样到的**眼睛位置**（米，Stage 坐标），天球跟眼用。
     *
     * 初值取 `playerEyePositionM()`（站立眼高、Stage 原点）：头姿要几百毫秒才到，
     * 那之前天球也得有个合理的球心，否则开窗瞬间球心在窗上（见 `SkyEyeAnchor`）。
     */
    private var eyePositionM: Vec3 = playerEyePositionM()

    /**
     * 上一次读头姿的时间（纳秒）。读取按 [EYE_SAMPLE_INTERVAL_NANOS] 节流。
     *
     * 为什么不是每帧读：`latestData` 是一次跨进程调用，而天球只需要"走过 1 cm 才动"。
     * 10 Hz 采样 + 1 cm 量化，走动时最多滞后 10 cm，站着不动时一次都不读。
     */
    private var lastEyeSampleNanos = 0L

    /** 天球跟眼的采样次数（日志节流用：首次与每 N 次打一条）。 */
    private var eyeSampleCount = 0

    /**
     * 天空背景切换机（五态：抬盖 → 等资产 → 换 → 揭盖，见 `SkyBackdropTransition`）。
     *
     * 只在**组合根**推进：帧时钟只有 `UniverseStage` 拿得到，切换机不自己起定时器。
     */
    private val skyBackdrop = SkyBackdropTransition()

    /**
     * 待执行的切换动作；`null` = 当前没有切换在进行。
     *
     * 值本身也是"资产已就绪"的信号：调用方只在**解码完成之后**才请求切换
     * （贴图要先注册成 GPU 资源，见 `UniverseStage` 的画质切换），所以
     * `assetsReady` 恒为 `true`；将来若引入"边解码边抬盖"，在这里换成真实判据即可。
     */
    private var pendingSkySwap: PendingSkySwap? = null

    /** 背景切换的累计次数（日志用：每次切换都值得留一条，切换是低频事件）。 */
    private var skySwapCount = 0

    /** [DEBUG_SKY_BACKDROP_DEMO] 已累计的秒数。 */
    private var skySwapDemoElapsedSeconds = 0f

    /**
     * [DEBUG_SKY_BACKDROP_DEMO] 是否已经发起过（只发起一次）。
     */
    private var skySwapDemoDone = false

    /**
     * [DEBUG_APPROACH_DEMO] 的状态机阶段（见 `runApproachDemo` 的常量）。
     */
    private var approachDemoPhase = APPROACH_DEMO_WAIT

    /** [DEBUG_APPROACH_DEMO] 从开场算起的秒数。 */
    private var approachDemoElapsedSeconds = 0f

    /** 远点保持到这一刻（秒）；到时才开始抵近。 */
    private var approachDemoHoldUntilSeconds = 0f

    /** 下一行读数的时刻（秒）。 */
    private var approachDemoNextLogSeconds = 0f

    /**
     * 一次已受理、尚未执行的背景切换。
     *
     * 为什么需要两个回调：动作（[apply]）在盖满那一帧跑，但**切换可能根本不会执行**
     * （舞台在 0.3 s 窗口内被拆掉、或等资产超时）。那时调用方已经解码好一张
     * 33–134 MB 的贴图，没有任何人会再用它 —— 必须有人关，否则池子一直被占（KB C30）。
     *
     * @param apply 盖满时执行的动作
     * @param onAbandoned 不执行时的清理；`null` = 没有需要收拾的资产
     */
    private class PendingSkySwap(
        val apply: () -> Unit,
        val onAbandoned: (() -> Unit)?,
    )

    /** 上一帧是否处在切换中（用来在回到 Idle 的那一帧打一条结束日志）。 */
    private var skyBackdropWasBusy = false

    /** 是否还有一次"把平板搬到玩家附近"没落地（头姿没到 / 背板还没挂上）。 */
    private var tabletRefreshPending = false

    /** 玩家点过"打开平板终端"、但背板当时还没挂上：挂上后要补放一次。 */
    private var tabletTerminalRequested = false

    /** 背板缺失的告警是否已经打过（帧循环里每帧都会重试，不能每帧打一行）。 */
    private var tabletMissingLogged = false

    /** 注册进 [TabletTerminalLink] 的处理器；必须是稳定引用，注销时才能对上。 */
    private val tabletTerminalHandler: () -> Unit = { showTabletTerminal() }

    /** 已经为哪一份房间数据建过场景（避免同一份数据重建两次）。 */
    private var appliedSource: String? = null

    /**
     * 在 `attachments` 作用域里登记平板面板。
     *
     * 每帧重组都调一次是**正确行为**（平台按 key 覆盖旧面板）；
     * 这里不要加"只登记一次"的保护。
     */
    fun registerPanel(builder: AttachmentPanelBuilder) {
        builder.registerSettingsTablet(this)
    }

    /**
     * 把"打开平板终端"的处理器接到跨容器通道上（`Stage` 组合好之后调用一次）。
     *
     * 与 [dispose] 成对：`dispose` 里注销。用固定字段 [tabletTerminalHandler] 而不是
     * 每次新建 lambda，注销时才能用引用比较认出自己。
     */
    fun registerTabletTerminal() {
        TabletTerminalLink.register(tabletTerminalHandler)
    }

    /**
     * 注入容器的导航句柄（`UniverseStage` 组合好之后调用）。
     *
     * 只用于调试通道的 `panel hide/show`：收起默认窗口容器那张 2D 首页面板，
     * 好让 `screencap` 只留下 Stage 的 3D 内容（面板悬在正前方会把窗内观感挡掉）。
     *
     * 幂等：重复注入只是替换引用（平台换了 navigator 实例时正好跟上）。
     *
     * @param navigator 平台给的容器导航句柄
     */
    fun attachWindowNavigator(navigator: SpatialNavigator) {
        windowNavigator = navigator
    }

    /**
     * 把模拟平板搬到**玩家当前视角附近**（默认窗口的按钮走 [TabletTerminalLink] 调到这里）。
     *
     * 行为：
     * 1. 第一次调用时启动头显追踪（`HMDTrackingProvider`），之后复用；
     * 2. 拿到头姿就按"头前 0.75 m、略低于视线、正面朝玩家"摆放（见 [tabletPoseNearViewer]）；
     * 3. 头姿还没到（首帧之前）就先按 Stage 默认前方摆一次，并置 [tabletRefreshPending]，
     *    由帧循环在拿到真实头姿后覆盖 —— 用户点了按钮必须**立刻有反馈**，不能等 1 s 黑屏；
     * 4. 背板还没挂上（面板登记晚于按钮）时只记请求，挂上后补放（见 [sync]）。
     *
     * 幂等：重复点按钮只是把平板再摆一次，不会新建第二块。
     */
    fun showTabletTerminal() {
        tabletTerminalRequested = true
        placeTabletInFrontOfViewer(sourceLabel = "头姿")
    }

    /**
     * 按"玩家当前视角前方"摆一次平板（首次出现与每次召唤走同一条规则）。
     *
     * 读一次头姿；头姿还没到（平台首帧之前）就先按 [HmdPoseSource.DEFAULT_HEAD_POSE]
     * 摆到 Stage 正前方，并置 [tabletRefreshPending]，由帧循环拿到真实头姿后覆盖 ——
     * 点了按钮必须**立刻有反馈**，不能等追踪起来才动。
     *
     * @param sourceLabel 日志里的来源标签，用来区分"召唤"与"首次出现"
     */
    private fun placeTabletInFrontOfViewer(sourceLabel: String) {
        val source = ensureHeadPose()
        val head = source.current()
        if (head == null) {
            tabletRefreshPending = true
            Log.i(TAG_EDITOR_HOST, "TABLET-TERMINAL: 头姿未就绪，先按 Stage 默认前方放置")
            applyTabletPose(HmdPoseSource.DEFAULT_HEAD_POSE, sourceLabel = "默认前方")
            return
        }
        // 平台在 `start()` 后头一秒会给零值占位（KB C34）：这一次是按兜底眼高算的，
        // 真实眼高晚一点才到，挂一次重摆，最终位置才真的贴着玩家眼睛。
        // 注意顺序：`applyTabletPose` 成功时会把 [tabletRefreshPending] 清掉，
        // 所以"沿用兜底值"这件事必须在它之后再写回去。
        val usedFallbackEye = source.lastReadUsedFallbackPosition
        applyTabletPose(head, sourceLabel = sourceLabel)
        tabletRefreshPending = usedFallbackEye
    }

    /**
     * 按一份头姿摆放平板背板。
     *
     * 背板还没挂上时不抛异常、只把 [tabletRefreshPending] 置真，等 [sync] 补挂后重试。
     *
     * @param head 头姿（位置 + 前向，Stage 坐标）
     * @param sourceLabel 日志里的来源标签（"头姿" / "默认前方"）
     */
    private fun applyTabletPose(head: HeadPose, sourceLabel: String) {
        val backplate = tabletBackplate
        if (backplate == null) {
            tabletRefreshPending = true
            if (!tabletMissingLogged) {
                tabletMissingLogged = true
                Log.w(TAG_EDITOR_HOST, "TABLET-TERMINAL: 背板还没挂上，等 sync() 补放")
            }
            return
        }
        val pose = tabletPoseNearViewer(head.positionM, head.forward)
        runCatching {
                backplate.components[TransformComponent::class.java]?.apply {
                    setPosition(pose.positionM.toVector3())
                    // 背板局部 +Z 是正面；`quatFromTo` 把它转到"平板 → 玩家"的方向
                    setQuaternion(quatFromTo(Vector3.FORWARD, pose.facing.toVector3()))
                }
            }
            .onFailure { Log.w(TAG_EDITOR_HOST, "TABLET-TERMINAL: 摆放失败 -> ${it.message}") }
            .onSuccess {
                tabletRefreshPending = false
                Log.i(
                    TAG_EDITOR_HOST,
                    "TABLET-TERMINAL: 平板已摆到玩家附近 pos=${pose.positionM.describe()} " +
                        "朝向=${pose.facing.describe()} 来源=$sourceLabel",
                )
            }
    }

    /**
     * 帧循环里的重试：等到头姿 / 背板可用时把[挂起的请求][tabletRefreshPending]落地。
     *
     * 只有用户点过按钮且上一次没摆成才会有事可做，正常情况下这一行直接返回。
     */
    private fun retryTabletRefresh() {
        if (!tabletRefreshPending) return
        val source = headPose ?: return
        val head = source.current() ?: return
        // 平台还在给零值占位：这一帧的"头位"仍是兜底值，摆了也是同一个位置，
        // 等真实眼高到了再摆（否则每帧都会打一行日志，且位置不会变）
        if (source.lastReadUsedFallbackPosition) return
        applyTabletPose(head, sourceLabel = "头姿（延迟到达）")
    }

    /**
     * 取（必要时启动）头姿来源。
     *
     * 天球跟眼与平板摆位用的是**同一个** provider：开两个 provider 会各占一份追踪会话
     * （`HMDTrackingProvider.start()` 不是幂等共享的），而且两份位姿可能差一帧。
     *
     * @return 可读的头姿来源；启动失败时也返回实例，`current()` 会一直给 `null`，
     *   调用方退回兜底眼位
     */
    private fun ensureHeadPose(): HmdPoseSource {
        headPose?.let { return it }
        return HmdPoseSource().also {
            it.start()
            headPose = it
        }
    }

    /**
     * 当前眼睛位置（米，Stage 坐标）：天球跟眼的输入。
     *
     * ## 节流与兜底
     *
     * - 按 [EYE_SAMPLE_INTERVAL_NANOS]（10 Hz）读一次头姿，其余帧直接返回上次的值；
     * - 头姿还没到（首帧之前）、平台给零值占位、或 provider 启动失败时，
     *   保持上一次的**有效**眼位（初值 = `playerEyePositionM()`），
     *   绝不把头显的 `(0,0,0)` 当眼睛 —— 那会把球心搬到地板上。
     *
     * ## 为什么读 10 Hz 就够
     *
     * 球心只在走过 1 cm 时才写 ECS（`SkyEyeAnchor.SNAP_METERS`）。按步行 1.4 m/s 算，
     * 10 Hz 采样意味着最多滞后 14 cm 的球心位置 —— 在 10 m 半径上是 0.8° 的偏移，
     * 而球的**方向**（这才是玩家看的）完全不受影响（眼睛与球心都平移，方向不变）。
     *
     * @return 眼睛位置（米，Stage 坐标）
     */
    fun currentEyePositionM(): Vec3 {
        // 2026-11-03：每帧读眼位（去掉 10 Hz 节流），配合 SkyEyeAnchor 跟死消卡顿
        lastEyeSampleNanos = System.nanoTime()
        val head = ensureHeadPose().current() ?: return eyePositionM
        if (headPose?.lastReadUsedFallbackPosition == true) return eyePositionM
        if (head.positionM != eyePositionM) {
            eyePositionM = head.positionM
            eyeSampleCount++
            if (eyeSampleCount <= EYE_LOG_VERBOSE_LIMIT || eyeSampleCount % EYE_LOG_EVERY == 0) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "EYE: 眼位更新为 ${eyePositionM.describe()}（第 $eyeSampleCount 次采样）",
                )
            }
        }
        return eyePositionM
    }

    /**
     * 场景容器与面板实体就绪（`SpatialView` 的 `initial`）。
     *
     * 面板实体可能还没登记好（重组顺序不保证），此时只存下内容容器，
     * 由 [sync] 在后面的调用里补挂。
     *
     * @param content 场景内容容器
     * @param panelEntity `attachments.entity(SETTINGS_TABLET_KEY)`；可能为 null
     */
    fun bindContent(content: SpatialViewContent, panelEntity: Entity?) {
        this.content = content
        this.panelEntity = panelEntity
        if (panelEntity == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 面板实体未就绪，等下一次同步再挂背板")
        }
        // 壳体模型在后台加载（冷启动实测 971–1002 ms，会卡住主线程，见 `loadTabletShellAsync`）。
        // 加载完成或失败都会回调 `sync()`，那时才把面板挂上去。
        startTabletShellLoad()
        sync()
        // 场景就绪 = 可以接指令了：摆位要往场景里挂天体，太早发来的指令没有落点。
        // 只在可调试包里真正起线程（release 包也没有 INTERNET 权限）。
        startDebugCommandServerIfDebuggable()
    }

    /** 房间扫描到达（协程侧）。 */
    fun supplyRoom(roomScan: RoomScan) {
        scan = roomScan
        sync()
    }

    /**
     * 起一次平板壳体的后台加载（幂等）。
     *
     * 为什么不让 [attachSettingsTablet] 自己加载：它是同步函数，而 `Entity.load` 实测
     * 在冷启动这台模拟器上要 **1.0 s 上下**（2026-11-08 两次实测 971 / 1002 ms；修复前那版
     * 未接入异步加载时实测过 **6005 ms**），会把主线程卡住，等于掉几十帧。
     * 所以拆成"后台加载 → 回调 sync → 挂载"，面板因此晚约 1 s 才出现，
     * 但**期间主线程不阻塞**，而且平板本来就是"召唤"出来的，玩家看不到这 1 s。
     *
     * 注意"加载完成"≠"挂上的是 GLB"：`tabletShell == null` 时走盒体降级，
     * 面板的 `z / scale` 会是 `0.007 / 1.0` 而不是 `0.014 / 2.0`，
     * 日志 `TABLET: 面板变换` 就是用来一眼分辨走了哪条路径的。
     *
     * 加载完成 / 失败后都在主线程回调 [sync]（`Dispatchers.Main.immediate` 保证）。
     */
    private fun startTabletShellLoad() {
        if (tabletShellJob != null) return
        val scope =
            tabletShellScope
                ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
                    tabletShellScope = it
                }
        tabletShellJob =
            scope.launch {
                val shell = loadTabletShellAsync()
                if (shell == null) {
                    tabletShellFailed = true
                    Log.w(TAG_EDITOR_HOST, "TABLET-TERMINAL: 壳体加载失败，改用盒体背板")
                } else {
                    tabletShell = shell
                }
                // 壳体就绪（或判定失败）才可能挂上：立刻补一次，否则要等下一次房间扫描
                sync()
            }
    }

    /**
     * 星空贴图与星表到达（`content` lambda 里生成后回传）。
     *
     * @param starTexture 银河带贴图
     * @param stars 恒星表（几何星点用）；为 null 时只有银河带
     * @param deepSkyCatalog 深空天体表（星系 / 星云 / 星团 / 星系团）；为 null 时跳过这一层
     */
    fun supplyAssets(
        starTexture: TextureResource,
        stars: StarCatalog?,
        deepSkyCatalog: DeepSkyCatalog? = null,
    ) {
        texture = starTexture
        catalog = stars
        deepSky = deepSkyCatalog
        targetFinder = deepSkyCatalog?.let { DeepSkyTargetFinder(it) }
        warpTargeting = buildWarpTargeting(deepSkyCatalog)
        sync()
    }

    /**
     * 由深空星表建跃迁目标表（团 + 程序化成员）。
     *
     * 星表没到（或没有带距离的团）时返回 `null`：此时驾驶台照常能飞，
     * 只是没有目标锁定与跃迁时间线，**不能**因此让整个场景起不来。
     *
     * @param catalog 深空星表
     */
    private fun buildWarpTargeting(catalog: DeepSkyCatalog?): WarpTargeting? {
        val clusters = ProceduralUniverse.clusterTargets(catalog)
        if (clusters.isEmpty()) return null
        val all = ProceduralUniverse.expand(clusters)
        Log.i(
            TAG_EDITOR_HOST,
            "WARP: 目标表 ${all.size} 个（团 ${clusters.size} · " +
                "每团星系 ${ProceduralUniverse.GALAXIES_PER_CLUSTER} · " +
                "每星系恒星系 ${ProceduralUniverse.SYSTEMS_PER_GALAXY}）",
        )
        return WarpTargeting(all)
    }

    /**
     * 调试：开局姿态对齐到**最近的真实星系团**（[DEBUG_WARP_AIM_TARGET]）。
     *
     * 只挑星系团：它们是星表里唯一带真实距离的一层，也是"团外深空"唯一能锁的层级，
     * 所以对准它才能从开局直接进入 M3 的捕获链。
     *
     * @param targeting 跃迁目标表；`null` 或开关关闭时返回 `null`，调用方回退到默认朝向
     * @return 船头指向该团的姿态；没有可瞄准的团时为 `null`
     */
    private fun warpAimAttitude(targeting: WarpTargeting?): FlightQuat? {
        if (!DEBUG_WARP_AIM_TARGET) return null
        val target =
            targeting?.targets
                ?.filter { it.kind == WarpTargetKind.GALAXY_CLUSTER }
                ?.minByOrNull { it.distanceLightYears }
                ?: return null
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-AIM: 船头对准 ${target.name} 距离=${formatWarpDistance(target.distanceLightYears)}",
        )
        // 与 `initialShipAttitude()` 同一条路径（最小旋转），只是目标从银心换成这个团
        return FlightQuat.aligning(from = Vec3.FORWARD, to = target.direction)
    }

    /**
     * 调试：把飞船摆在**一颗主序星的正前方**，并把该行星系的天体挂到窗外
     * （[DEBUG_START_IN_FRONT_OF_STAR]）。
     *
     * ## 为什么写 `arrivedSystem` / `arrivedBodies`
     *
     * 场景会重建（换星空贴图、改设置都会走 `sync()`），重建后天体层是靠
     * `if (arrivedBodies.isNotEmpty()) space.showSkyBodies(arrivedBodies)` 重新挂上的。
     * 只调 `showSkyBodies` 而不写这两个字段，第一次重建后恒星就没了 ——
     * 表现为"看着看着窗外突然空了"，很容易被误判成渲染缺陷。
     *
     * ## 系统怎么挑
     *
     * 从 [DEBUG_STAR_SYSTEM_ID_PREFIX] 往后试，取第一个中心天体是**主序星**的系统。
     * 黑洞 / 中子星系统在这个调试场景下没有意义：窗外是黑点或蓝白亮点，
     * 看不出"恒星前方"该有的观感，也看不出将来球面代理的边缘。
     *
     * @param distanceAu 观测距离（AU）；落点距离见 [DEBUG_STAR_VIEW_DISTANCE_AU]
     */
    private fun installDebugStarAhead(distanceAu: Double = DEBUG_STAR_VIEW_DISTANCE_AU) {
        installDebugCenterBodyAhead(
            system = debugCenterSystem(preferCompact = false),
            distanceAu = distanceAu,
            tag = "调试恒星",
        )
    }

    /**
     * 调试：把飞船摆在**一个致密中心天体（黑洞 / 中子星）的正前方**
     * （[DEBUG_START_IN_FRONT_OF_COMPACT]）。
     *
     * ## 距离为什么必须由角径反算
     *
     * 中子星半径 12 km、恒星的兜底距离 0.0103 AU 下它的半角只有 0.0002° ——
     * 窗外等于什么都没有。而产品路径上中心天体的距离就是按"想要 14° 半角"
     * 反算的（`SystemSkyLayout.arrivalDistanceAu`），这里用同一个纯函数，
     * 调试看到的角径与真实抵达一致。
     */
    private fun installDebugCompactAhead() {
        val system = debugCenterSystem(preferCompact = true)
        installDebugCenterBodyAhead(
            system = system,
            distanceAu = SystemSkyLayout.arrivalDistanceAu(system),
            tag = "调试致密中心",
        )
    }

    /**
     * 把一个系统的中心天体挂到窗外正前方（两个调试入口共用）。
     *
     * @param system 行星系
     * @param distanceAu 观测距离（AU）：它决定中心天体的物理张角
     * @param tag 日志标签（"调试恒星" / "调试致密中心"）
     */
    private fun installDebugCenterBodyAhead(
        system: PlanetarySystem,
        distanceAu: Double,
        tag: String,
    ) {
        // 船头方向：与 `initialAttitude = IDENTITY` 配套，天球 +前 = 窗外正中
        val centerDirection = Vec3.FORWARD
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, distanceAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [$tag] ${system.id} 没有可画的天体")
            return
        }

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline = String.format(
            java.util.Locale.US,
            "调试 · %s 前方 %.3f AU",
            system.star.label,
            distanceAu,
        )
        space?.showSkyBodies(bodies)
        // 星体锁定候选一起换上：不然调试时想切到本系行星没有任何入口
        flight?.setSystemBodies(
            systemBodyTargetsOf(system, bodies, distanceAu),
        )
        // 运行时指令可能从任意姿态发出：把"天球 +前 = 窗外正中"这条约定重新立起来
        flight?.resetShipAttitude(FlightQuat.IDENTITY)

        val star = bodies.first()
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [$tag] ${system.id} 星=${system.star.label} " +
                "中心=${system.centerKind} 半径=${"%.2f".format(system.centerRadiusSolar)}R☉ " +
                "距离=${"%.3f".format(distanceAu)}AU " +
                "显示半角=${"%.2f".format(star.halfAngleDegrees)}° " +
                "天体=${bodies.size} 方向=${centerDirection.describe()}",
        )
    }

    /**
     * 调试：把飞船摆在**某颗行星的近旁**并以超巡档起步（[DEBUG_START_NEAR_PLANET]）。
     *
     * ## 它验的是哪条代码路径
     *
     * 除了「起始船位 / 层级 / 档位」这三项是摆出来的，之后每一帧都走产品分支：
     * `advanceSystemCruise` → 引力井限速 → `SurfaceProximity` 钳制 → `SURFACE-GATE` →
     * `PortholeSpace.updateCruiseSkyBodies` → 行星升格 T1 代理。
     *
     * ## 船位怎么定
     *
     * 行星在系内局部坐标里位于黄道面 `(a·cosφ, 0, a·sinφ)`（见
     * [SystemSkyFromCruise.planetCentersLocalAu]），局部 +Z 映射到窗外正中。
     * 把船放在行星局部坐标的 `−Z` 侧、距离 `d = R / sin(半角)`，
     * 于是「船 → 行星」正好是 +Z，行星落在窗外正中，物理半角就是传入的半角。
     *
     * ## 为什么必须写 `location`
     *
     * [advanceSystemCruise] 的第一句是 `session.location.systemId == null` 就返回 ——
     * 层级是"我在哪"的唯一真相，只摆船位不写层级的话超巡积分根本不会跑。
     *
     * @param halfAngleDegrees 期望的行星**物理**半角（度）：船位由它反解。
     *   默认取 `DEBUG_START_NEAR_PLANET` 的验收值
     * @param requestedPlanetIndex 行星下标；`null` = 自动挑半长轴最大（最外侧）那颗
     * @return 摆到的行星名；摆不成（没有行星 / 没有可画的天体）时 `null`
     */
    private fun installDebugPlanetAhead(
        halfAngleDegrees: Double = DEBUG_PLANET_VIEW_HALF_ANGLE_DEG,
        requestedPlanetIndex: Int? = null,
    ): String? {
        val system = debugPlanetSystem()
        // 挑**最外侧**那颗：离恒星最远 = 主星角径最小 = 旧实现在这里必然早退，
        // 正好检验「行星代理与中心体怎么画解耦」这条修复
        val planetIndex =
            requestedPlanetIndex ?: system.planets.indices.maxByOrNull { system.planets[it].semiMajorAxisAu }
        val planet = planetIndex?.let { system.planets.getOrNull(it) }
        if (planetIndex == null || planet == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试行星近旁] ${system.id} 没有行星，无法摆位")
            return null
        }
        val centerDirection = Vec3.FORWARD
        val arrivalAu = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, arrivalAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试行星近旁] ${system.id} 没有可画的天体")
            return null
        }
        val centerLocal = SystemSkyFromCruise.planetCentersLocalAu(system)[planetIndex]
        val radiusAu = PlanetLanding.surfaceRadiusAuOf(planet)
        val halfAngleDeg = halfAngleDegrees
        // 反解必须与角径定义一致：θ = asin(R/d) ⇒ d = R / sinθ。
        // 用 R/tanθ（旧写法）会把船放到更深处，实测 89° 会算出 d = 0.0175R（船在球内）。
        val distanceAu = radiusAu / sin(Math.toRadians(halfAngleDeg))
        val ship =
            SystemCruiseState(
                xAu = centerLocal.x.toDouble(),
                yAu = centerLocal.y.toDouble(),
                zAu = centerLocal.z.toDouble() - distanceAu,
            )

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 行星 %s 近旁 %.1f°", planet.name, halfAngleDeg)
        space?.showSkyBodies(bodies)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        // 层级 = 在这个恒星系旁；缺了它 advanceSystemCruise 会整段跳过
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            // 调试摆位从超巡起步：强制退档对任何高于亚光速的档都生效（BUG-0017），
            // 这里用超巡只是为了让第一帧就能立刻触发 SURFACE-GATE。
            session.setTier(ThrottleTier.SUPERCRUISE)
            // 姿态必须是单位四元数：天球映射是 `P · A⁻¹`，A 为单位阵时
            // 天球 +前（= 行星方向）才会落在窗外正中。
            // 运行时指令可能在任意姿态下发出（转了一半再摆位），所以这里显式复位 ——
            // 编译期入口本来就从单位姿态起步，行为不变。
            session.resetShipAttitude(FlightQuat.IDENTITY)
        }
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false

        val altitudeAu = distanceAu - radiusAu
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [调试行星近旁] ${system.id} 行星=${planet.name}(${planet.kind.label}) " +
                "半长轴=${"%.4f".format(planet.semiMajorAxisAu)}AU " +
                "半径=${"%.3f".format(planet.radiusEarth)}R⊕ " +
                "半角=${"%.2f".format(halfAngleDeg)}° 距心=${"%.6f".format(distanceAu)}AU " +
                "离表面=${"%.6f".format(altitudeAu)}AU " +
                "退超巡阈值=${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}°(半角) " +
                "星半角=${"%.2f".format(bodies.first().halfAngleDegrees)}° 档位=超巡",
        )
        return planet.name
    }

    /**
     * 调试：把飞船摆在**主星表面刷回高度**的正前方并以超巡档起步
     * （[DEBUG_START_NEAR_STAR]）。
     *
     * ## 为什么要单独一个入口
     *
     * `installDebugStarAhead` 只挂天体层、不写系内船位，于是 `advanceSystemCruise`
     * 整段跳过，中心天体永远停在"到站 14°"的 `StarApproach` 摆位 ——
     * 复现不了"贴着恒星表面"那一帧（物理半角 ≈ 87°）。
     *
     * ## 船位怎么定
     *
     * 主星在系内局部坐标原点，船放在 `−Z`、距离 `R + clearance`：
     * 于是"船 → 星"正好是 +Z，恒星落在窗外正中，且高度就是产品会刷回的那个临界值。
     */
    private fun installDebugStarNear() {
        val system = debugCenterSystem(preferCompact = false)
        val centerDirection = Vec3.FORWARD
        val arrivalAu = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, arrivalAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试贴星面] ${system.id} 没有可画的天体")
            return
        }
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        // 与 `SURFACE-GATE` 同一个临界高度：这是产品会把船刷回的位置，
        // 也就是"看得到恒星内部"最严重的一帧，拿它当验收点最有意义
        val altitudeAu = SurfaceProximity.clearanceAu(radiusAu)
        val distanceAu = radiusAu + altitudeAu
        val ship = SystemCruiseState(xAu = 0.0, yAu = 0.0, zAu = -distanceAu)

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 贴 %s 星面", system.id)
        space?.showSkyBodies(bodies)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            session.setTier(ThrottleTier.SUPERCRUISE)
            // 与 `installDebugPlanetAhead` 同理：运行时指令可能从任意姿态发出
            session.resetShipAttitude(FlightQuat.IDENTITY)
        }
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false

        val halfAngleDeg =
            Math.toDegrees(asin((radiusAu / distanceAu).coerceIn(0.0, 1.0)))
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [调试贴星面] ${system.id} 半径=${"%.6f".format(radiusAu)}AU " +
                "离表面=${"%.6f".format(altitudeAu)}AU " +
                "物理半角=${"%.2f".format(halfAngleDeg)}° 档位=超巡",
        )
    }

    // ---------------------------------------------------------------------
    // 运行时调试通道：局域网指令 → 帧循环执行（见 `debug/command`）
    // ---------------------------------------------------------------------

    /**
     * 可调试包才启动局域网指令通道。
     *
     * 判据用 `ApplicationInfo.FLAG_DEBUGGABLE` 而不是 `BuildConfig.DEBUG`：
     * 本项目没开 `buildFeatures.buildConfig`，而这个 flag 是系统在安装期写下的，
     * 与"能不能装、能不能调试"严格一致。release 包连 `INTERNET` 权限都没有
     * （见 `app/src/debug/AndroidManifest.xml`），即便误调也起不来。
     *
     * 幂等：场景重建不会重复起线程。
     */
    private fun startDebugCommandServerIfDebuggable() {
        if (debugCommandServer != null) return
        val debuggable =
            (appContext.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        val server = DebugCommandServer(debugCommandInbox)
        debugCommandServer = if (server.start()) server else null
    }

    /**
     * 帧循环入口：把排队中的指令一次执行完。
     *
     * 放在 [advanceFlight] 的**最前面**：指令改的是"这一帧的起始条件"，
     * 排在飞行推进之后会让摆位晚一帧生效，日志里的船位与窗内画面就对不上。
     */
    private fun drainDebugCommands() {
        val requests = debugCommandInbox.drain()
        if (requests.isEmpty()) return
        requests.forEach { request ->
            val result =
                try {
                    executeDebugCommand(request.command)
                } catch (t: Throwable) {
                    Log.w(
                        TAG_EDITOR_HOST,
                        "DEBUG-CMD: 执行「${request.command.describe()}」抛异常 -> " +
                            "${t.javaClass.simpleName}: ${t.message}",
                        t,
                    )
                    "失败：${t.javaClass.simpleName}: ${t.message}"
                }
            Log.i(TAG_EDITOR_HOST, "DEBUG-CMD: 执行「${request.command.describe()}」→ $result")
            // 回执：HTTP 线程正在等这一行（见 DebugCommandRequest）
            request.complete(result)
        }
    }

    /**
     * 执行一条指令（**只在帧循环线程**调用）。
     *
     * 分两级：**不依赖飞行会话**的（面板 / 平板可见性与导航）先处理，
     * 依赖飞行的走 [executeFlightDebugCommand]。这样"收起面板拍张图"在飞行会话
     * 还没建好时也能用，不必先发一条 `arrival`。
     *
     * @return 一行给人看的结果；失败时说清缺什么前置（例如"窗外还没有天体"）
     */
    private fun executeDebugCommand(command: DebugCommand): String =
        when (command) {
            is DebugCommand.SetHomePanelVisible -> setHomePanelVisible(command.visible)
            is DebugCommand.SetTabletVisible -> setTabletVisible(command.visible)
            is DebugCommand.SetHudVisible -> setHudPanelVisible(command.visible)
            is DebugCommand.SetHudExpanded -> setHudExpanded(command.expanded, "指令")
            is DebugCommand.SetHudAzimuth -> setHudAzimuth(command.degrees)
            is DebugCommand.SetHudElevation -> setHudElevation(command.degrees)
            is DebugCommand.SetHudPointerSource -> setHudPointerSource(command.source)
            is DebugCommand.SetHudRay ->
                setHudRay(command.azimuthDegrees, command.elevationDegrees)
            DebugCommand.HudToggle -> toggleHudPanel()
            DebugCommand.ReleaseHudGrab -> releaseHudGrab()
            DebugCommand.HudStatus -> "HUD · ${hudStatusLine()}"
            is DebugCommand.OpenTabletApp -> openTabletApp(command.app)
            is DebugCommand.ShowTabletPage -> showTabletPage(command.page)
            DebugCommand.TabletBack -> pressTabletBack()
            DebugCommand.TabletStop -> pressTabletStop()
            is DebugCommand.TabletAxis -> pushTabletAxis(command.axis, command.value)
            DebugCommand.TabletStatus -> tabletStatusLine()
            DebugCommand.NavStatus ->
                "NAV · ${navStatusLine()}\n${navPortalStatusLine()}"
            is DebugCommand.SetNavSphereRadius -> setNavSphereRadius(command.radiusM)
            is DebugCommand.SetNavTargetVisibleRange -> setNavTargetVisibleRange(command.halfAngleDegrees)
            is DebugCommand.SetNavTargetPreview -> setNavTargetPreview(command.active)
            is DebugCommand.SetNavPortalMirror -> setNavPortalMirror(command.enabled)
            is DebugCommand.SetNavAnchorVisible -> setNavAnchorVisible(command.visible)
            is DebugCommand.PlaceNavAnchor -> placeNavAnchorInFront(command.forwardM)
            is DebugCommand.SetNavAnchorPosition ->
                setNavAnchorPosition(command.xM, command.yM, command.zM)
            is DebugCommand.SetNavAnchorRotation ->
                setNavAnchorRotation(command.azimuthDegrees, command.pitchDegrees, command.rollDegrees)
            DebugCommand.GrabNavAnchor -> grabNavAnchor()
            DebugCommand.ReleaseNavAnchor -> releaseNavAnchor()
            is DebugCommand.AimNavReticleAtPoint ->
                aimNavReticleAt(Vec3(command.xM, command.yM, command.zM))
            DebugCommand.AimNavReticleAtWindow -> aimNavReticleAtWindow()
            DebugCommand.FaceNavAnchorAtLargestWindow -> faceNavAnchorAtLargestWindow()
            DebugCommand.PortholeSideStatus -> portholeSideLine()
            is DebugCommand.PortholeSideProbe -> portholeSideLine(normalOffsetM = command.normalOffsetM)
            is DebugCommand.PortholeSideProbeAt ->
                portholeSideLine(absoluteProbeM = Vec3(command.xM, command.yM, command.zM))
            is DebugCommand.ForcePortholeSide -> forcePortholeSideLine(command.fromRoom)
            DebugCommand.RenderTierStatus -> renderTierStatusLine()
            is DebugCommand.ForceWindowActivityTier -> forceWindowActivityTierLine(command.tier)
            DebugCommand.DropEyeTrustSample -> eyeTrustProbeLine(drop = true)
            DebugCommand.ClearEyeTrustDrop -> eyeTrustProbeLine(drop = false)
            DebugCommand.RenderGazeStatus -> renderGazeStatusLine()
            is DebugCommand.SetGazePartition -> setGazePartitionLine(command.enabled)
            is DebugCommand.SetGazeHalfAngle -> setGazeHalfAngleLine(command.degrees)
            DebugCommand.LightStatus -> systemLightStatusLine()
            is DebugCommand.SetSystemLightIntensity -> setSystemLightIntensityLine(command.intensity)
            is DebugCommand.SetSystemLightDirection ->
                setSystemLightDirectionLine(command.azimuthDegrees, command.elevationDegrees)
            DebugCommand.ResourceStatus -> ProcessResourceMonitor.describe()
            DebugCommand.ResetResourcePeaks -> {
                ProcessResourceMonitor.resetPeaks()
                "RES: 已请求清零峰值与帧统计（下一个采样窗口生效）"
            }
            else -> executeFlightDebugCommand(command)
        }

    /**
     * 收起 / 恢复默认窗口容器（房间里那张 2D 首页面板）。
     *
     * ## 为什么必须传容器名
     *
     * 平台的 `minimizeWindowContainer()` **无参重载作用于"当前容器"**
     * （`DefaultSpatialNavigator` 的 `currentContainerId` 就是调用方所在的 Stage），
     * 所以在 Stage 里调它收的是 Stage 自己 —— 实测现象是"回 success、画面一点没变"。
     * 要收默认窗口只能走 `minimizeWindowContainer(name, className)`，
     * 名字由 [DefaultContainerName] 反射读出来（SDK 没有公开 getter）。
     *
     * ## 为什么用 minimize 而不是 close
     *
     * `close` 会把容器整个销毁，重开需要它的启动参数（本项目没存）；
     * `minimize` / `restore` 是一对可逆操作，而且不影响 Stage —— 调试截图要的正是
     * "只留 3D 场景，随时能恢复"。
     *
     * @param visible `true` = 恢复，`false` = 收起
     * @return 一行结果；平台拒绝或拿不到容器名时说清原因
     */
    private fun setHomePanelVisible(visible: Boolean): String {
        val navigator = windowNavigator
            ?: return "失败：还没拿到容器导航句柄（Stage 组合完成后才有）"
        val action = if (visible) "恢复" else "收起"
        val containerName = DefaultContainerName.resolve()
        val named =
            containerName?.let { name ->
                runCatching {
                        if (visible) navigator.restoreWindowContainer(name) else navigator.minimizeWindowContainer(name)
                    }
                    .onFailure {
                        Log.w(
                            TAG_EDITOR_HOST,
                            "DEBUG-CMD: [panel] 按名${action}失败 -> ${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrDefault(false)
            } ?: false
        if (named) {
            Log.i(TAG_EDITOR_HOST, "DEBUG-CMD: [panel] 默认窗口「$containerName」已$action")
            return "默认窗口面板「$containerName」→ 已$action"
        }
        // 拿不到名字时退到无参重载：它收的是 Stage 自己，**不是**默认窗口，
        // 所以结果如实说清"可能没生效"，不要用 success 掩盖
        val fallback =
            runCatching {
                    if (visible) navigator.restoreWindowContainer() else navigator.minimizeWindowContainer()
                }
                .getOrDefault(false)
        val reason =
            if (containerName == null) "拿不到默认容器名" else "平台拒绝按名$action（可能已处于该状态）"
        return if (fallback) {
            "失败：$reason；已退回无参重载（作用于当前容器，通常不是默认面板）"
        } else {
            "失败：$reason，且无参重载也没被接受"
        }
    }

    /**
     * 召唤 / 收起 Stage 里的模拟平板。
     *
     * 收起 = 把背板搬到 [TABLET_PARKED_POSITION_M]（视野外），**不销毁实体**：
     * 面板实体是 `attachments` 按 key 管的，摘掉之后平台什么时候重建不可控；
     * 搬走是可逆的，也不会让面板 Compose 树重建（重建会丢滚动位置等临时状态）。
     *
     * @param visible `true` = 召唤到眼前，`false` = 收到视野外
     */
    private fun setTabletVisible(visible: Boolean): String {
        if (visible) {
            tabletParked = false
            showTabletTerminal()
            val attached = if (tabletBackplate == null) "背板还没挂上，挂上后补放" else "已摆到眼前"
            return "平板 → $attached（路线=${shell.route}）"
        }
        val backplate = tabletBackplate ?: return "失败：平板背板还没挂上（场景未就绪）"
        val moved =
            runCatching {
                    backplate.components[TransformComponent::class.java]?.setPosition(TABLET_PARKED_POSITION_M)
                }
                .isSuccess
        if (!moved) return "失败：平板背板没有 TransformComponent，搬不动"
        tabletParked = true
        // 清掉"还没落地"的摆位请求：否则下一帧会把它重新摆回眼前
        tabletRefreshPending = false
        tabletTerminalRequested = false
        Log.i(TAG_EDITOR_HOST, "DEBUG-CMD: [tablet] 平板已收到视野外 ${TABLET_PARKED_POSITION_M}")
        return "平板 → 已收到视野外（路线=${shell.route}）"
    }

    /**
     * 模拟点平板主屏上的应用图标 / 回主屏。
     *
     * 与真实点击走同一个 [TabletShellState] 入口，所以导航日志、页面重置规则一致。
     *
     * @param app 目标应用
     */
    private fun openTabletApp(app: TabletAppTarget): String {
        when (app) {
            TabletAppTarget.HOME -> shell.goHome()
            TabletAppTarget.FLIGHT -> shell.openFlight()
            TabletAppTarget.PORTHOLE -> shell.openPorthole()
            TabletAppTarget.NAVIGATION -> shell.openNavigation()
            TabletAppTarget.SETTINGS -> shell.openSettings()
        }
        return "平板 → ${shell.lastNavigation ?: app.name}（路线=${shell.route}）"
    }

    /**
     * 驾驶台"锁定"按钮：把**船头朝向的候选**锁下来（导航球不再自动锁定）。
     *
     * 与 [lockNavigationTarget] 的分工：那个是"列表里点了一行"，这个是"锁我正对着的东西"。
     * 两者都只写 [FlightSession] 的锁定状态，界面不持有任何目标。
     *
     * @return 一行给人看的结果（合成面板没有 toast，日志与返回值是唯一的反馈）
     */
    fun lockFlightTarget(): String {
        val session = flight ?: return "驾驶台：失败，飞行会话还没建好（场景未就绪）"
        val candidate = session.headingCandidate?.target
        if (candidate == null) {
            publishNavigationState(session)
            val result = "驾驶台：未锁定 —— 船头朝向没有可锁定目标"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        val locked = session.lockHeadingCandidate()
        publishNavigationState(session)
        val result =
            if (locked) {
                "驾驶台：已锁定 ${candidate.name}（${candidate.kind.label}）"
            } else {
                "驾驶台：未锁定 ${candidate.name} —— 相位=${session.warp.phase}（对齐 / 充能 / 跃迁中不能改目标）"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 导航页点一行：锁定该目标（与 HUD 读的是**同一份**锁定状态）。
     *
     * 界面只负责把行变成"目标对象"，锁定规则全在 [FlightSession.lockTarget]：
     * 对齐 / 充能 / 跃迁中会拒绝，这里把拒绝原因原样回给调用方（日志能判读）。
     *
     * @param target 要锁定的目标
     * @return 一行给人看的结果
     */
    fun lockNavigationTarget(target: WarpTarget): String {
        val session = flight ?: return "导航：失败，飞行会话还没建好（场景未就绪）"
        val locked = session.lockTarget(target)
        publishNavigationState(session)
        val result =
            if (locked) {
                "导航：已锁定 ${target.name}（${target.kind.label}）"
            } else {
                "导航：未锁定 ${target.name} —— 相位=${session.warp.phase}（对齐 / 充能 / 跃迁中不能改目标）"
            }
        Log.i(TAG_EDITOR_HOST, "$result 目标数=${session.systemBodyList().size}")
        return result
    }

    /**
     * 导航页解除锁定（下一次 [FlightSession.advanceBy] 会重新在瞄准锥里找目标）。
     *
     * @return 一行给人看的结果
     */
    fun clearNavigationTarget(): String {
        val session = flight ?: return "导航：失败，飞行会话还没建好（场景未就绪）"
        val cleared = session.clearWarpTarget()
        publishNavigationState(session)
        val result =
            if (cleared) "导航：已解除锁定" else "导航：没有可解除的锁定（相位=${session.warp.phase}）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 模拟在舷窗应用里切页。
     *
     * 未打开舷窗应用时 `showPortholePage` 会自己忽略并记一条导航说明 ——
     * 这里把那条说明原样回给调用方，让脚本知道"发了但没生效"。
     *
     * @param page 目标页
     */
    private fun showTabletPage(page: PortholePage): String {
        shell.showPortholePage(page)
        return "平板 → ${shell.lastNavigation}（路线=${shell.route} 页=${shell.portholePage.title}）"
    }

    /** 模拟按平板的「返回」；已在主屏时说明"不再退"。 */
    private fun pressTabletBack(): String {
        val moved = shell.back()
        return "平板「返回」→ ${shell.lastNavigation}（路线=${shell.route}，真的退了一级=$moved）"
    }

    /**
     * 模拟按驾驶台的「全停」。
     *
     * 与 UI 同一个入口（[FlightControl.press]），所以"清输入 + 杆位收回零速点"这两件事
     * 都按产品规则执行，不会出现"调试能停、界面停不下来"的分叉。
     */
    private fun pressTabletStop(): String {
        val control = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        control.press(FlightOperation.STOP)
        return String.format(
            Locale.US,
            "平板「全停」已按下：杆位=%.2f 档位=%s 速度=%.1fkm/s",
            control.throttleLever(),
            control.tier().name,
            flight?.state?.value?.velocity?.magnitude() ?: 0f,
        )
    }

    /**
     * 模拟推平板上的轮盘 / 翻滚条。
     *
     * 轴值是**保持**的（真实轮盘松手由 UI 回中；调试要的是"按住不放"的效果），
     * 发 `tablet axis <轴> 0` 或 `tablet stop` 归零。
     *
     * @param axis 轴
     * @param value `-1..1`
     */
    private fun pushTabletAxis(axis: FlightAxis, value: Float): String {
        val control = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        control.setAxis(axis, value)
        return String.format(Locale.US, "平板轴 %s = %.2f", axis.name, value)
    }

    /** 打一行平板状态：层级 / 当前页 / 背板可见性 / 最近一次导航。 */
    private fun tabletStatusLine(): String {
        val backplate =
            when {
                tabletBackplate == null -> "未挂上"
                tabletParked -> "收到视野外"
                else -> "显示中"
            }
        return "平板 路线=${shell.route} 页=${shell.portholePage.title} 背板=$backplate " +
            "最近导航=${shell.lastNavigation ?: "无"}"
    }

    /**
     * 执行一条**依赖飞行会话**的指令。
     *
     * @return 一行给人看的结果
     */
    private fun executeFlightDebugCommand(command: DebugCommand): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        return when (command) {
            is DebugCommand.PlaceNearPlanet -> {
                val planetName = installDebugPlanetAhead(command.halfAngleDegrees, command.planetIndex)
                    ?: return "失败：这个调试系统里没有可摆的行星"
                String.format(
                    Locale.US,
                    "已摆位：行星近旁 半角=%.2f° 行星=%s 档位=%s",
                    command.halfAngleDegrees,
                    planetName,
                    session.tier().name,
                )
            }
            is DebugCommand.PlaceNearCenterBody -> {
                installDebugStarAhead(command.distanceAu)
                String.format(Locale.US, "已摆位：中心天体正前方 %.5f AU", command.distanceAu)
            }
            DebugCommand.PlaceAtCenterBodySurface -> {
                installDebugStarNear()
                "已摆位：主星表面刷回高度"
            }
            is DebugCommand.PlaceAtArrival -> {
                installDebugArrival(command.halfAngleDegrees)
                String.format(Locale.US, "已摆位：到站 主星半角=%.2f° 档位=%s", command.halfAngleDegrees, session.tier().name)
            }
            is DebugCommand.SetTier -> {
                session.setTier(command.tier)
                "档位 → ${session.tier().name}"
            }
            is DebugCommand.SetThrottleLever -> {
                session.setThrottleLever(command.position)
                String.format(Locale.US, "杆位 → %.2f", session.throttleLever())
            }
            is DebugCommand.Turn -> {
                // 与飞行输入同一条数学路径：右乘在**船体局部**轴上，符号自然与操纵一致
                val delta =
                    FlightQuat.fromLocalEuler(
                        yawRadians = Math.toRadians(command.yawDegrees.toDouble()).toFloat(),
                        pitchRadians = Math.toRadians(command.pitchDegrees.toDouble()).toFloat(),
                        rollRadians = Math.toRadians(command.rollDegrees.toDouble()).toFloat(),
                    )
                session.resetShipAttitude(session.state.value.shipAttitude * delta)
                String.format(
                    Locale.US,
                    "姿态已转：偏航=%.1f° 俯仰=%.1f° 翻滚=%.1f°（船头=%s）",
                    command.yawDegrees,
                    command.pitchDegrees,
                    command.rollDegrees,
                    session.state.value.headingDirection().describe(),
                )
            }
            is DebugCommand.Face -> {
                faceDebugDirection(command.target, command.bodyIndex)
            }
            DebugCommand.Status -> debugStatusLine()
            // 面板 / 平板类的指令已在 `executeDebugCommand` 里分流，走不到这里
            else -> "失败：这条指令不属于飞行类，检查 executeDebugCommand 的分流"
        }
    }

    /**
     * 把飞船摆到**到站位置**并进入超巡（`arrival` 指令）。
     *
     * 与 `handleWarpExit` 的到站分支同一套写法：船位 `dockedAt(落点距)`、
     * 天体表来自 `SystemSkyLayout`（与轨道弧 offsets 同源）、档位超巡。
     * 差别只在"没有经历跃迁"，所以没有抵达记录与闪光。
     *
     * @param halfAngleDegrees 主星在主序星时的显示半角（度），产品到站值是 14°
     */
    private fun installDebugArrival(halfAngleDegrees: Double) {
        val system = debugCenterSystem(preferCompact = false)
        val centerDirection = Vec3.FORWARD
        val observerDistanceAu =
            SystemSkyLayout.arrivalDistanceAu(system, halfAngleDegrees.toFloat())
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, observerDistanceAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试到站] ${system.id} 没有可画的天体")
            return
        }
        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 到站 %s %.2f°", system.id, halfAngleDegrees)
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, observerDistanceAu))
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            session.setTier(ThrottleTier.SUPERCRUISE)
            session.resetShipAttitude(FlightQuat.IDENTITY)
        }
        val ship = SystemCruiseState.dockedAt(observerDistanceAu)
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = observerDistanceAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = ship,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            String.format(
                Locale.US,
                "EDITOR-HOST: [调试到站] %s 主星半角=%.2f° 落点距=%.5fAU 天体=%d 轨道线=%d 档位=超巡",
                system.id,
                bodies.first().halfAngleDegrees,
                observerDistanceAu,
                bodies.size,
                orbitRingRefresh.drawnRingCount,
            ),
        )
    }

    /**
     * 把船头对准一个**天球方向**（`face` 指令）。
     *
     * 姿态用 `aligning(FORWARD, 方向)`：`A · FORWARD = 方向` 时，
     * 该方向经 `R` 正好落在窗外正中（`R·c = Δ·(−Z)`，与 `initialShipAttitude` 同一条约定）。
     *
     * 注意"窗外正中"指**船头轴**在 Stage 里的方向（Stage 的 `−Z`），不是任何一扇窗：
     * 舷窗只是观察口，开在哪面墙上都不影响这条映射。
     *
     * @param target 对准什么
     * @param bodyIndex 仅 [FaceTarget.BODY] 用；`null` = 第一颗行星
     * @return 一行结果（失败时含缺什么前置）
     */
    private fun faceDebugDirection(target: FaceTarget, bodyIndex: Int?): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        val direction =
            when (target) {
                FaceTarget.CENTER_BODY -> cruiseStarDirection ?: Vec3.FORWARD
                FaceTarget.BODY -> {
                    if (arrivedBodies.isEmpty()) {
                        return "失败：窗外还没有天体（先发 planet / star / arrival）"
                    }
                    val index = bodyIndex ?: 1
                    val body =
                        arrivedBodies.getOrNull(index)
                            ?: return "失败：天体下标 $index 越界（当前天体数=${arrivedBodies.size}）"
                    body.direction
                }
                FaceTarget.ESCAPE_AXIS -> {
                    // 与画出来的圈同源；没有圈时（不在干扰范围）退化为"背对主星"
                    lastEscapeAxisStageDirection
                        ?: cruiseStarDirection?.let { star -> Vec3(-star.x, -star.y, -star.z) }
                        ?: Vec3.FORWARD
                }
            }
        session.resetShipAttitude(FlightQuat.aligning(Vec3.FORWARD, direction))
        return String.format(
            Locale.US,
            "船头已对准 %s%s 天球方向=%s",
            target.name,
            bodyIndex?.let { "[$it]" } ?: "",
            direction.describe(),
        )
    }

    /**
     * `status` 指令的一行输出。
     *
     * 只读：档位 / 速度 / 纵向速度 / 杆位 / 船头 / 世界速度 / 干扰 / 锥 / 船位 / 天体数 / 弧数。
     * 这些正是"窗外看到的东西对不对"的前置条件 —— 窗内观感截图命中率低（KB C20），
     * 大多数结论要靠这几个数交叉验证。
     *
     * `纵向` 是带符号的船头分量（正 = 前进、负 = 后退），与模长的 `速度` 并列打印：
     * 星尘流向由**速度方向**决定，只看模长无法区分"后退的星尘对不对"。
     *
     * 为什么要打印**船头与世界速度两个向量**：这两行是"标定物方位 → 飞行方向"这条耦合
     * 在运行时的直接证据。看 `船头` 与 `世界速度` 是否同向、以及改 `nav anchor rot` 之后
     * 两者是否一起转，就不必再靠截图像素差去猜飞船是不是真的转了向。
     */
    private fun debugStatusLine(): String {
        val session = flight ?: return "飞行会话还没建好（场景未就绪）"
        val state = session.state.value
        val cruise = systemCruise
        val ship =
            if (cruise == null) {
                "船位=无（未进入系内超巡）"
            } else {
                String.format(
                    Locale.US,
                    "船位=(%.5f, %.5f, %.5f)AU 到主星=%.5fAU",
                    cruise.xAu,
                    cruise.yAu,
                    cruise.zAu,
                    cruise.distanceToStarAu(),
                )
            }
        val heading = state.headingDirection()
        val velocityWorld = state.worldVelocityKmPerSecond()
        // 纵向分量 = 沿**船头方向**的速度分量（`FlightVelocity.forwardKmPerSecond`，正 = 前进）。
        // 为什么必须打印：`速度` 是模长，前进 42.6 与后退 42.6 读数完全一样，
        // 而后退的星尘流向必须与前进相反 —— 只靠模长分不清"没生效"和"生效了"。
        val longitudinalKmPerSecond = state.velocity.forwardKmPerSecond
        return String.format(
            Locale.US,
            "档位=%s 速度=%.1fkm/s 纵向=%+.1fkm/s 杆位=%.2f 船头=(%.2f, %.2f, %.2f) " +
                "世界速度=(%.1f, %.1f, %.1f)km/s 干扰=%s 锥=%s %s 天体=%d 弧=%d",
            session.tier().name,
            state.velocity.magnitude(),
            longitudinalKmPerSecond,
            session.throttleLever(),
            heading.x,
            heading.y,
            heading.z,
            velocityWorld.x,
            velocityWorld.y,
            velocityWorld.z,
            if (session.surfaceInterference) "是" else "否",
            if (session.escapeConeAligned) "是" else "否",
            ship,
            arrivedBodies.size,
            orbitRingRefresh.drawnRingCount,
        )
    }

    /**
     * 为 [DEBUG_PLANET_VIEW_HALF_ANGLE_DEG] 挑一个**带行星**的系统。
     *
     * 从 [DEBUG_PLANET_SYSTEM_ID_PREFIX] 往后试；一个都没有行星就退到同种子序列的第一个
     * （那种情况下 [installDebugPlanetAhead] 会自己打一行"没有行星"并放弃）。
     */
    private fun debugPlanetSystem(): PlanetarySystem {
        var fallback: PlanetarySystem? = null
        for (index in 0 until DEBUG_STAR_SYSTEM_SEARCH_LIMIT) {
            val candidate =
                ProceduralUniverse.planetarySystemOf("$DEBUG_PLANET_SYSTEM_ID_PREFIX-$index")
            if (fallback == null) fallback = candidate
            if (candidate.planets.isNotEmpty()) return candidate
        }
        return fallback ?: ProceduralUniverse.planetarySystemOf(DEBUG_PLANET_SYSTEM_ID_PREFIX)
    }

    /**
     * 两个系内局部坐标之间的语义距离（AU）。
     *
     * `Vec3` 的分量是 `Float` 投影，所以差值与平方和在 `Double` 里算：
     * 行星半径可以小到 1e-6 AU，用 `Float` 相减会丢掉有效位。
     *
     * @param a 位置 A（AU，系内局部）
     * @param b 位置 B（AU，系内局部）
     * @return 距离（AU，≥ 0）
     */
    private fun distanceAuBetween(a: Vec3, b: Vec3): Double {
        val dx = (a.x - b.x).toDouble()
        val dy = (a.y - b.y).toDouble()
        val dz = (a.z - b.z).toDouble()
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * 船位到天体中心的距离（AU，**双精度**）。
     *
     * 与 [distanceAuBetween] 的区别只在精度：`Vec3` 是 Float，1 AU 处的 ULP 约 9 km，
     * 拿它算"离地 5 m"会得到随机的撞停高度。近域接触一律走这一条。
     *
     * @param cruise 船位（AU，Double）
     * @param centerAu 天体中心（AU，Double）
     */
    private fun distanceAuFrom(cruise: SystemCruiseState, centerAu: DoubleVec3): Double {
        val dx = cruise.xAu - centerAu.x
        val dy = cruise.yAu - centerAu.y
        val dz = cruise.zAu - centerAu.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * 岩质行星的解析高度场；气巨 / 冰巨返回 `null`（云顶没有山脉，走平均球面）。
     *
     * 唯一真值仍是 `PlanetLanding`：`bodyScaleOf` 给种子与大气，`profileOf` 给最低带半径。
     * 这里只加一个 `copy(radiusM = …)`，让高度场的振幅上限（`< 0.004 R`）落在**与 T2 着色器
     * 同一个半径**上 —— 否则碰撞地形比画出来的大 2%，会出现"撞在画面之上"。
     *
     * @param planet 生成侧行星
     * @return 高度场实例（同名行星复用同一实例）；非岩质返回 `null`
     */
    private fun terrainFieldOf(planet: Planet): TerrainHeightField? {
        if (PlanetLanding.surfaceKindOf(planet) != PlanetSurfaceKind.ROCKY) return null
        return terrainFieldsByPlanetName.getOrPut(planet.name) {
            val profile = PlanetLanding.profileOf(planet)
            TerrainHeightField.forBody(
                PlanetLanding.bodyScaleOf(planet).copy(radiusM = profile.surfaceRadiusM),
            )
        }
    }

    /**
     * 离最近天体表面的高度（AU）。
     *
     * 只用于日志读数 —— 退出超巡 / 升档锁的**判据**是半角
     * （见 `SurfaceProximity.shouldForceSublight`），因为高度门槛对不同尺寸的天体不等价。
     *
     * @param cruise 当前船位
     * @param system 行星系
     * @param centerRadiusAu 中心天体半径（AU）
     * @return 最近表面高度（AU）；穿入为负
     */
    private fun nearestSurfaceAltitudeAu(
        cruise: SystemCruiseState,
        system: PlanetarySystem,
        centerRadiusAu: Double,
    ): Double {
        val ship = cruise.positionAu()
        var nearest =
            CelestialDepthCompression.surfaceAltitudeAu(cruise.distanceToStarAu(), centerRadiusAu)
        SystemSkyFromCruise.planetCentersLocalAu(system).forEachIndexed { index, center ->
            val planet = system.planets.getOrNull(index) ?: return@forEachIndexed
            val radiusAu = PlanetLanding.surfaceRadiusAuOf(planet)
            val dx = (ship.x - center.x).toDouble()
            val dy = (ship.y - center.y).toDouble()
            val dz = (ship.z - center.z).toDouble()
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            val altitude = CelestialDepthCompression.surfaceAltitudeAu(dist, radiusAu)
            if (altitude < nearest) nearest = altitude
        }
        return nearest
    }

    /**
     * 从固定前缀里找一个中心天体类型符合要求的系统（确定性的：同一个 id 永远同一个系统）。
     *
     * 试满 [DEBUG_STAR_SYSTEM_SEARCH_LIMIT] 个还找不到就退回第一个 ——
     * 极端情况下（生成器参数被改成让某一类占绝对多数）宁可看到"不对的类型"也不要崩。
     *
     * @param preferCompact true = 找黑洞 / 中子星，false = 找主序星
     */
    private fun debugCenterSystem(preferCompact: Boolean): PlanetarySystem {
        val prefix = if (preferCompact) DEBUG_COMPACT_SYSTEM_ID_PREFIX else DEBUG_STAR_SYSTEM_ID_PREFIX
        var fallback: PlanetarySystem? = null
        for (index in 0 until DEBUG_STAR_SYSTEM_SEARCH_LIMIT) {
            val candidate = ProceduralUniverse.planetarySystemOf("$prefix-$index")
            if (fallback == null) fallback = candidate
            val matches = (candidate.centerKind != SystemCenterKind.STAR) == preferCompact
            if (matches) return candidate
        }
        Log.w(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: 试了 $DEBUG_STAR_SYSTEM_SEARCH_LIMIT 个 id 都没抽到" +
                (if (preferCompact) "致密中心" else "主序星") + "，退回第一个",
        )
        return fallback ?: ProceduralUniverse.planetarySystemOf(prefix)
    }

    /** 找系统时最多试几个 id。32 个里抽不到目标类型的概率可以忽略。 */
    private val DEBUG_STAR_SYSTEM_SEARCH_LIMIT = 32

    /**
     * [DEBUG_SKY_BACKDROP_DEMO] 的发起延迟（秒）。
     *
     * 8 s：足够让场景、图层、资源池都稳定下来（星点网格建完约 0.5 s，星尘层要等飞行帧），
     * 又不至于让人以为"没生效"。太早上发起会和开场那批资源创建抢池子。
     */
    private val SKY_SWAP_DEMO_DELAY_SECONDS = 8f


    /**
     * 换星空贴图（4K ⇄ 8K 热切换）。
     *
     * 只换材质上的基色贴图：不重建实体、不重建 mesh、不重建星点层。
     * 还没建场景时会先存下来，等 `sync()` 建场景时直接用新图。
     *
     * ## 旧贴图要关
     *
     * GPU 贴图占 `com.pico.spatial.runtime` 的内存池（KB C30），不 `close()` 就一直是占着的。
     * 但同一张图还喂给场景穹顶，所以这里只把旧的**交出去**，由调用方在
     * 两个消费者都换完之后关闭。
     *
     * @param newTexture 新的银河带贴图
     * @return 被替换下来的旧贴图（调用方负责 `close()`）；没变化时为 `null`
     */
    fun replaceSkyTexture(newTexture: TextureResource): TextureResource? {
        val previous = texture
        texture = newTexture
        // 只有"照片档"才把这张图绑到窗上。虚空档窗外是黑底、程序化档窗外是现场烘的天图：
        // 那两档下换画质只是**备好**照片（等回到银河系再用），不该把银河全景贴回窗外 ——
        // 否则"在虚空 / 别的星系里调节画质"会悄悄改写最该保持的窗外内容，且没人能定位是哪一步。
        val bindsPhoto = appliedSkyProfile?.usesPhotoBackdrop ?: true
        if (bindsPhoto) space?.replaceSkyTexture(newTexture)
        return previous.takeIf { it !== newTexture }
    }

    /**
     * 请求一次**带遮挡**的天空背景切换：抬盖 0.12 s → 执行 [apply] → 揭盖 0.18 s。
     *
     * ## 为什么动作是回调而不是立刻执行
     *
     * "换底图"这一帧正是可能出现中间态的那一帧（材质从旧贴图指向新贴图，
     * 若同帧还有星点 / 深空层要换，玩家会看到天空内容突变）。所以执行时机必须交给
     * 盖满的那一帧 —— 也就是本类在 [advanceFlight] 里推进出来的 `swapNow`。
     *
     * ## 线程
     *
     * [apply] 在**主线程的帧循环**里执行（`withFrameNanos` 回调内），
     * 所以它可以安全地碰 ECS 与 Compose 状态。**不要**在回调里做解码 / IO。
     *
     * @param onAbandoned 切换**没有执行**时的清理（例如舞台在 0.3 s 窗口内被拆掉）：
     *   此时 [apply] 永远不会跑，调用方解码好的贴图必须有人关，否则白占一份池子（KB C30）
     * @param apply 盖满时执行的动作（换贴图、换星点源 …… 一起做完，别分帧）
     * @return true = 已受理，稍后执行；false = 上一次切换还没走完（**不排队**，
     *   调用方要么放弃本次、要么改为立即执行）
     */
    fun requestSkySwap(onAbandoned: (() -> Unit)? = null, apply: () -> Unit): Boolean {
        if (pendingSkySwap != null || skyBackdrop.isBusy) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换被拒（上一次还没走完）")
            return false
        }
        if (!skyBackdrop.request()) return false
        pendingSkySwap = PendingSkySwap(apply = apply, onAbandoned = onAbandoned)
        skySwapCount++
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换开始（第 $skySwapCount 次）")
        return true
    }

    /**
     * 推进背景切换（每帧一次，由 [advanceFlight] 调）。
     * 三件事各做一次：把不透明度写给闪光壳、在盖满的那一帧执行切换、资产超时时放弃。
     * 空闲时只有几次字段判断。
     *
     * @param deltaSeconds 本帧秒数（`0` 表示首帧，只会把壳写成透明）
     */
    private fun advanceSkyBackdrop(deltaSeconds: Float) {
        val pending = pendingSkySwap
        if (pending == null && !skyBackdrop.isBusy) return
        val tick = skyBackdrop.tick(deltaSeconds, assetsReady = pending != null)
        if (tick.swapNow) {
            pendingSkySwap = null
            runCatching { pending?.apply?.invoke() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换动作失败 -> ${it.message}") }
            Log.i(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: 背景切换已执行（盖满=${"%.2f".format(tick.coverOpacity)}）",
            )
        }
        if (tick.abandoned) {
            // 超时放弃：保留旧天空。绝不"换个黑屏"—— 旧内容永远比空更好
            val dropped = pendingSkySwap
            pendingSkySwap = null
            runCatching { dropped?.onAbandoned?.invoke() }
            Log.w(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: 背景切换放弃（等资产超过 ${WAIT_ASSETS_TIMEOUT_SECONDS}s，保留当前天空）",
            )
        }
        // 壳必须每帧对齐状态机：包括"取消 / 放弃 / 舞台重建"之后回到透明
        space?.setSkyCoverOpacity(tick.coverOpacity)
        // 回到 Idle 的那一帧打一条：这是"壳确实降回透明"的唯一现场证据
        // （壳不可见时在画面上没有痕迹，截图上什么也看不出来）
        if (tick.phase == SkyBackdropPhase.IDLE && skyBackdropWasBusy) {
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换结束（闪光壳已揭开）")
        }
        skyBackdropWasBusy = skyBackdrop.isBusy
    }

    /**
     * [DEBUG_APPROACH_DEMO] 的驱动：把窗外的调试恒星退到起点，再走一遍真实抵近动画。
     *
     * 只跑一次。它能证明的两件事：
     * ① **距离**从时间线起点收到到站（日志里的 `距=` 单调下降）；
     * ② **光球实体真的被挪了**（日志里的 `光球局部=` 在动）—— 这是"ECS 真的写入"的唯一现场证据，
     *   因为模拟器空间层进截图命中率低（KB C20：连拍 + 掩膜才筛得到，单张不能作证）。
     *
     * 需要 [DEBUG_START_IN_FRONT_OF_STAR] 才有星体层可动；没有就只打一行说明后停下。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun runApproachDemo(deltaSeconds: Float) {
        val portholeSpace = space ?: return
        if (approachDemoPhase == APPROACH_DEMO_DONE) return
        approachDemoElapsedSeconds += deltaSeconds.coerceAtLeast(0f)
        when (approachDemoPhase) {
            APPROACH_DEMO_WAIT -> {
                if (approachDemoElapsedSeconds < APPROACH_DEMO_DELAY_SECONDS) return
                if (!portholeSpace.hasStarLayer()) {
                    Log.w(TAG_EDITOR_HOST, "APPROACH-DEMO: 窗外没有星体层，演示停止")
                    approachDemoPhase = APPROACH_DEMO_DONE
                    return
                }
                portholeSpace.beginStarApproach()
                approachDemoPhase = APPROACH_DEMO_HOLD_FAR
                approachDemoHoldUntilSeconds = approachDemoElapsedSeconds + APPROACH_DEMO_FAR_HOLD_SECONDS
            }
            APPROACH_DEMO_HOLD_FAR -> {
                if (approachDemoElapsedSeconds < approachDemoHoldUntilSeconds) return
                portholeSpace.startStarArrivalApproach()
                approachDemoPhase = APPROACH_DEMO_WATCH
                approachDemoNextLogSeconds = approachDemoElapsedSeconds
            }
            else -> {
                if (approachDemoElapsedSeconds < approachDemoNextLogSeconds) return
                Log.i(TAG_EDITOR_HOST, "APPROACH-DEMO: ${portholeSpace.starApproachReadout()}")
                approachDemoNextLogSeconds += APPROACH_DEMO_LOG_INTERVAL_SECONDS
                if (portholeSpace.starApproachProgress() >= 1f) approachDemoPhase = APPROACH_DEMO_DONE
            }
        }
    }

    /**
     * [DEBUG_SKY_BACKDROP_DEMO] 的驱动：开局 [SKY_SWAP_DEMO_DELAY_SECONDS] 秒后发起一次切换。
     *
     * 只跑一次。演示动作是"把当前贴图再指一次"，所以**画面内容不会变** ——
     * 能看的只有日志（开始 → 已执行）与"事后窗内照常渲染"。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun runSkyBackdropDemo(deltaSeconds: Float) {
        if (skySwapDemoDone) return
        skySwapDemoElapsedSeconds += deltaSeconds
        if (skySwapDemoElapsedSeconds < SKY_SWAP_DEMO_DELAY_SECONDS) return
        skySwapDemoDone = true
        val accepted =
            requestSkySwap {
                Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: [演示] 背景切换动作已执行（贴图不变）")
            }
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [演示] 请求背景切换 accepted=$accepted" +
                "（${SKY_SWAP_DEMO_DELAY_SECONDS}s 后发起）",
        )
    }

    /**
     * [DEBUG_VOID_SKY_DEMO] 的驱动：把最近的那个星系团当作"所在团"，强制切到虚空档。
     *
     * ## 为什么需要它
     *
     * 真实入口是"跃迁途中跳出跃迁"（空中退出），而那要求先锁定目标、充能 3 s、
     * 进入跃迁再拉回油门 —— 模拟器的空间面板拖不动滑杆（KB C13），这条链路没法自动跑。
     * 而虚空档的**验收对象是画面内容**（黑底 + 团成员星系 + 深空增亮），
     * 与"怎么到达那里"无关。所以用本开关直接把那一档的视觉状态摆出来。
     *
     * ## 它不做的事
     *
     * 不改 `WarpLocation`、不改飞行状态、不改面板文字 —— 层级链仍然显示真实所在。
     * 也就是说它**伪造的只是窗外**，不伪造"我在哪"。
     *
     * 日志前缀 `VOID-SKY`，含每个成员星系与团中心方向的角距（度）和半角（度）。
     */
    private fun runVoidSkyDemo() {
        if (appliedSkyProfile == SkyProfile.VOID) return
        val catalog = deepSky ?: return
        val cluster = ProceduralUniverse.clusterTargets(catalog).firstOrNull() ?: return
        val galaxies =
            VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        appliedSkyProfile = SkyProfile.VOID
        appliedProceduralGalaxyId = null
        val apply = { applySkyProfileNow(SkyProfile.VOID, galaxies) }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) apply()
        val layout =
            galaxies.joinToString(" ") { galaxy ->
                "「${galaxy.label}」@${"%.1f".format(angularDistanceDegrees(galaxy.direction, cluster.direction))}°" +
                    "/${"%.2f".format(galaxy.halfAngleDegrees)}°"
            }
        Log.i(
            TAG_EDITOR_HOST,
            "VOID-SKY: [演示] 强制虚空档 团=${cluster.name} 星系=${galaxies.size} " +
                "闪光切换=$accepted 天图=$layout",
        )
    }

    /**
     * [DEBUG_PROCEDURAL_SKY_DEMO] 的驱动：挑一个**不是银河系**的星系，强制切到程序化档。
     *
     * ## 为什么需要它
     *
     * 真实入口是"跃迁进另一个星系的行星系"，而模拟器没有可自动化的输入链路（KB C13）。
     * 程序化档要验收的是**画面内容**（有没有带 / 核球 / 尘埃、亮度锚点对不对），
     * 与"怎么到达"无关 —— 所以直接把那一档摆出来。
     *
     * ## 它不做什么
     *
     * 不改 `WarpLocation`、不改飞行状态、不改面板文字：伪造的只是窗外。
     * 天图仍在后台烘，就绪后由 [applyPendingProceduralSky] 在闪光里换上 ——
     * 这条路径与真实抵达**完全一致**，演示不绕过它。
     */
    private fun runProceduralSkyDemo() {
        if (appliedSkyProfile?.usesProceduralBackdrop == true) return
        val targeting = warpTargeting ?: return
        val galaxy =
            targeting.targets.firstOrNull {
                it.kind == WarpTargetKind.GALAXY && it.id != HomeGalaxy.ID
            } ?: return
        appliedSkyProfile = SkyProfile.PROCEDURAL
        appliedProceduralGalaxyId = galaxy.id
        GalaxySkyTextureCache.request(galaxy.id)
        val apply = { applySkyProfileNow(SkyProfile.PROCEDURAL, emptyList(), galaxy.id) }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) apply()
        Log.i(
            TAG_EDITOR_HOST,
            "GALAXY-SKY: [演示] 强制程序化档 星系=${galaxy.id}「${galaxy.name}」" +
                " 闪光切换=$accepted（天图后台烘焙中，就绪后会在闪光里换上）",
        )
    }

    /**
     * 拆舞台时释放本宿主持有的 GPU 资源。
     *
     * 只有 `PortholeSpace` 独占的那几份网格与程序化天图归这里管；
     * 银河带贴图所有权在调用方（同一张图给穹顶用）。**幂等**。
     */
    fun dispose() {
        // 先摘掉跨容器通道：Stage 拆了之后按钮的请求不能落到已死的 host 上
        TabletTerminalLink.unregister(tabletTerminalHandler)
        // 调试指令通道同样要关：Stage 关掉之后没人再 drain 队列，线程留着只会占端口
        debugCommandServer?.close()
        debugCommandServer = null
        // 切换机必须中止：否则下一次进场景时壳可能还停在"盖满"，窗内一片白。
        // 被丢掉的那次切换还要让调用方收拾资产（解码好的贴图没人会再用了）
        skyBackdrop.cancel()
        val dropped = pendingSkySwap
        pendingSkySwap = null
        runCatching { dropped?.onAbandoned?.invoke() }
        headPose?.stop()
        headPose = null
        // 壳体加载任务要一起收：Stage 拆了之后回调 `sync()` 会落到已死的 host 上
        tabletShellJob?.cancel()
        tabletShellJob = null
        tabletShellScope?.cancel()
        tabletShellScope = null
        // 加载好但没找到挂载机会（面板实体一直没登记）：这里释放掉，
        // 否则它会一直占着 1 张 1024² 贴图（池子在系统服务里，GC 管不到，KB C30）
        if (!tabletAttached) {
            tabletShell?.let { shell ->
                runCatching { shell.destroy() }
                    .onFailure { Log.w(TAG_EDITOR_HOST, "TABLET: 闲置壳体释放失败 -> ${it.message}") }
            }
        }
        tabletShell = null
        tabletShellFailed = false
        tabletBackplate = null
        tabletAttached = false
        tabletRefreshPending = false
        tabletTerminalRequested = false
        tabletParked = false
        windowNavigator = null
        space?.dispose()
        space = null
        // HUD 的贴图 / 材质是**本类**注册的 GPU 资源，不在 `space` 里：
        // 不在这里关就没人关（池子在系统服务里，GC 管不到，KB C30）。
        // 图标实体是按需补建的，同样要关。
        hudPanels.values.forEach { runCatching { it.close() } }
        hudPanels.clear()
        hudPanelPoses.clear()
        hudContents.clear()
        hudUploadedContents.clear()
        hudHub?.close()
        hudHub = null
        hudHubUploaded = false
        hudHubPose = null
        hudIcon?.close()
        hudIcon = null
        // 门框竖线与光效是本类注册的材质（网格共享），必须在这里关
        hudEdgeLines.values.forEach { runCatching { it.close() } }
        hudEdgeLines.clear()
        hudPortalGlows.values.forEach { quads -> quads.forEach { runCatching { it.close() } } }
        hudPortalGlows.clear()
        // "露出窗口"网格不是共享网格，属于本类，必须显式释放（否则每拆一次舞台漏两张）
        hudCropMesh?.let { runCatching { it.close() } }
        hudCropMesh = null
        hudIconUploaded = false
        lastHudDrawNanos = 0L
        hudControllerRay.stop()
        hudDeckAzimuthDegrees = 0f
        hudDeckElevationOffsetDegrees = 0f
        hudCachedBodyIds = emptyList()
        hudCachedLockedId = null
        hudCachedPlanetRows = emptyList()
        resetHudGaze()
        // 导航球：实体与网格都是本类建的，舞台拆掉时要一起释放（网格不是共享资源）
        // 顺序：先关窗外侧镜像（它不拥有资源），再关 rig（资源的真正所有者）
        space?.setWorldDecorator(null)
        navSpherePortalLayer?.let { runCatching { it.close() } }
        navSpherePortalLayer = null
        navPortalMirrorEnabled = true
        navSphereRig?.let { runCatching { it.close() } }
        navSphereRig = null
        navAnchorDrag.reset()
        navAnchorGripOverride = false
        navAnchorGrabLogged = false
        // 位置清零：舞台重建后房间没变也重新按当前视角摆一次，
        // 否则换房间后标定物会停在新房间的墙外
        navAnchorPositionM = null
        // 舱内平行光：实体挂在内容容器根上，比 `space` 活得久，所以单独释放
        systemLight?.let { runCatching { it.release() } }
        systemLight = null
        systemLightIntensityOverride = null
        systemLightDirectionOverride = null
        systemLightReport = "未启用"
        // 程序化天图是**本类**注册的 GPU 资源，不在 `PortholeSpace` 里：
        // 不在这里关就没人关（池子在另一个进程，GC 管不到，KB C30）
        closeProceduralSkyTexture()
    }

    /**
     * 尝试建成编辑器；输入不全时直接返回（幂等）。
     *
     * 建成后：状态可供面板读取、场景已订阅注册表、新窗会立刻出现在墙上。
     */
    fun sync() {
        val content = content ?: return
        // HUD 面板只挂一次：它不属于舷窗场景（场景每次换房间都会重建），
        // 而面板的贴图与材质要跨场景复用，所以挂在内容容器根上
        ensureHudEntities(content)
        // 导航球同理：它属于"第三层虚拟数据"，不随舷窗场景重建
        ensureNavSphereRig(content)
        // 舱内平行光（中央恒星）也只挂一次：它是"房间里的光源"，与舷窗场景无关
        ensureSystemLight(content)
        // 背板只挂一次：面板登记可能晚于 `initial`，所以每次同步都补一次。
        // 还要等壳体加载完成（`tabletShell` 就绪或已判定失败）：面板必须挂在可渲染实体下，
        // 壳体还在后台加载时挂载只会失败。加载完成 / 失败时都会再调一次 `sync()`。
        val shellReady = tabletShell != null || tabletShellFailed
        if (!tabletAttached && shellReady) {
            val panel = panelEntity
            if (panel != null) {
                val backplate = attachSettingsTablet(content, panel, tabletShell)
                tabletAttached = backplate != null
                tabletBackplate = backplate
                // 玩家在背板挂上之前就点过「打开平板终端」：这里补放一次；
                // 没点过也要摆一次 —— 平板"出现"的位置就是玩家当前视角前方，
                // 不能靠常量 `TABLET_POSITION_M` 定死（那是头姿到达之前的占位值）
                if (tabletAttached) {
                    if (tabletTerminalRequested) {
                        showTabletTerminal()
                    } else {
                        placeTabletInFrontOfViewer(sourceLabel = "头姿·首次出现")
                    }
                }
            }
        }
        val scan = scan ?: return
        val texture = texture ?: return
        if (appliedSource == scan.source) return

        // 选墙：**还没建过窗时**用「船头墙」（面积最大、朝向前方），
        // 因为默认要装的是整墙风挡，越宽飞行的空间感越强；
        // 玩家自己画过窗之后沿用 `bestWall`（最近的墙），
        // 否则每次启动都会把已有布置的宿主平面换到别的墙上，窗位看起来"跑了"。
        val wall =
            if (registry.snapshot().isEmpty()) {
                scan.noseWall() ?: scan.bestWall(
                    windowWidth = WINDOW_WIDTH_M,
                    windowHeight = WINDOW_HEIGHT_M,
                    sillHeight = WINDOW_SILL_HEIGHT_M,
                )
            } else {
                scan.bestWall(
                    windowWidth = WINDOW_WIDTH_M,
                    windowHeight = WINDOW_HEIGHT_M,
                    sillHeight = WINDOW_SILL_HEIGHT_M,
                )
            }
        if (wall == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 没有可承载的墙，编辑器暂不启用")
            return
        }
        scan.walls.forEach { Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: ${it.describe()}") }

        // 各方位承载面（墙 + 地板 + 天花板）：融合要求同平面，多面布置（上下左右）
        // 也只需要查这一张表。前墙就是 `bestWall` 选出的那面。
        val surfaces = buildRoomSurfaces(scan, wall, playerEyePositionM())
        val frontSurface =
            surfaces.first(SurfaceKind.FRONT)
                ?: run {
                    Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 前墙没有进承载面表，编辑器暂不启用")
                    return
                }
        val hostPlane = frontSurface.hostPlane

        // 玩家新建的窗默认落在前墙中央、窗台高度（0.95 m）——
        // 与多舷窗测试布置里那扇正五边形（眼高 1.6 m）错开，不会一建就重叠。
        val spawnCenter =
            Point2(
                x = 0f,
                y = wall.surfaceVAtHeight(
                    wall.clampedWindowCenterY(WINDOW_HEIGHT_M, WINDOW_SILL_HEIGHT_M),
                ),
            )

        // 调试：多舷窗测试布置。必须在**建场景之前**写注册表 ——
        // 悬浮对照窗的"空中坐标系"是按记录 id 交给场景的（见 `PortholeScene.detachedFrames`）。
        val demo =
            if (DEBUG_MULTI_PORTHOLE_LAYOUT) {
                installMultiPortholeLayout(registry, surfaces)
                    .also { Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 多舷窗布置 ${it.describe()}") }
            } else {
                null
            }

        // 玩家还没建过窗时，默认开一扇**整墙观察窗**。
        //
        // 这纯粹是"没有窗就看不到窗外"的取证便利（窗外全被墙皮挡住），
        // **与船头方向无关**：船头由飞船姿态决定（模型姿态 `Δ` / 天球姿态 `A`），
        // 窗开在哪面墙上都不改变星空与星尘的流向（负责人 2026-11-04 明确）。
        // 只在注册表为空时装，玩家自己画过窗就不会被覆盖。
        //
        // 形状用「标点几何」（打点 → 凸包，ADR-0006 D3）：在墙面范围内按网格撒点，
        // 丢掉没有墙皮的采样点再取凸包。满铺整面墙，缺角处随墙皮缺口斜切；
        // 旧的切角矩形只保留为兜底（墙面太小 / 采样点退化时）。
        if (registry.snapshot().isEmpty()) {
            val markedId = installMarkedWallViewport(registry, frontSurface, wall.patches)
            if (markedId != null) {
                Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 默认整墙标点几何观察窗已装上 id=$markedId（仅取证用）")
            } else {
                installFlightViewport(registry, frontSurface)?.let { id ->
                    Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 标点几何窗不可用，回退切角矩形 id=$id（仅取证用）")
                }
            }
            // 五向观察舷窗（天顶 / 地面 / 左 / 右 / 后）：尺寸适中，不占整面墙。
            // 前墙那扇整墙风挡**不在这里** —— 它是船头视野，由上面两步负责。
            // 五个方向各一扇是为了实测"星尘在每扇窗的局部坐标里是否都对"：
            // 只看前窗的截图发现不了侧窗 / 后窗 / 顶窗的方向错误（2026-11-05 负责人要求）。
            if (DEBUG_OBSERVATION_PORTHOLES) {
                installObservationPortholes(registry, surfaces)
                    .also { Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 五向观察舷窗 ${it.describe()}") }
            }
        }

        val newState = PortholeEditorState(registry, session, hostPlane, spawnCenter)
        // S0 探针 C/D（V3–V4）：把窗外天球的背景壳放大到 60 km，验证两件事 ——
        // ① Portal 相机的**远平面**是否 ≥ 60 km（平台没有 CameraComponent，只能这样实测）；
        // ② 放大后星点 / 晕圈 / 深空三层是否仍全部可见。
        // 这是"背景壳随阶段放大"（`design/landing-and-terrain.md` §8.1 甲）能否成立的前提。
        // 产品构建里 `DEBUG_SKY_RADIUS_M = 0f`，等价于 `PORTHOLE_SKY_RADIUS_M`。
        val skyRadiusM = if (DEBUG_SKY_RADIUS_M > 0f) DEBUG_SKY_RADIUS_M else PORTHOLE_SKY_RADIUS_M
        if (DEBUG_SKY_RADIUS_M > 0f) {
            Log.i(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: [S0] 天球半径 $PORTHOLE_SKY_RADIUS_M -> $skyRadiusM m " +
                    "（判据：窗外仍有银河带 + 星点 ⇒ 远平面 ≥ $skyRadiusM m）",
            )
        }
        val space = PortholeSpace(content, texture, catalog, deepSky, skyRadiusM)
        this.space = space
        // 导航球已经建好的话（场景重建时是常态），新场景的每扇窗都要重新挂上"窗外侧"镜像
        navSpherePortalLayer?.let { layer -> space.setWorldDecorator(navPortalDecorator(layer)) }
        // 切换进行中重建场景（换房间 / 改画质触发重扫）：新场景的闪光壳要从当前进度起步，
        // 否则那一帧会露出正在被替换的天空
        space.setSkyCoverOpacity(skyBackdrop.coverOpacity)

        // 飞行：这里有三件事，别混（ADR-0015 §2.2）：
        // - `Δ`（`modelAttitude`）：模型在房间里的姿态 = 船体 → 舱室。开局水平正放；
        // - `R`（`skyRotation`）：整片天球在房间里的朝向 = 天球 → 舱室。只有飞行会改它；
        // - `A`（`shipAttitude`）：船在天球里的姿态，**只读导出** `R⁻¹Δ`。
        //
        // 窗外星空**不依赖任何一面墙**：舷窗只是观察口，房间哪面墙上开窗、开几扇、
        // 甚至一扇都不开，都不改变"飞船姿态 → 窗外星空"这条映射（负责人 2026-11-04 明确）。
        // 之前用前墙平面算一个 `P` 当基准，等于把"主窗"偷偷塞回设计里。
        //
        // 开局：`Δ₀ = I`（水平正放、船头朝 Stage −Z = 大舷窗那面墙）；
        // `A₀ = 银心方向`（普通开局）—— "开局窗外正前方是银心"由**船头真的指向银心**表达，
        // 不再是 `skyMount` 那种不参与代数的内容偏移（ADR-0015 §2.6 已删）。
        // 调试 / 跃迁瞄准这类"目标必须落在窗外正中"的入口自己知道目标方向，
        // 直接用那个方向当 `A₀`，不套银心基准。
        val aimingStart =
            DEBUG_START_IN_FRONT_OF_STAR ||
                DEBUG_START_IN_FRONT_OF_COMPACT ||
                DEBUG_START_NEAR_PLANET
        val aimAttitude = warpAimAttitude(warpTargeting)
        // 开局两份姿态（ADR-0015 §2.6 / §4.5）：
        // - `Δ₀ = I`：模型在房间里**水平正放、船头朝大舷窗**（负责人 2026-11-04 要求）；
        // - `A₀`：船在天球里的朝向。普通开局 = 银心方向（"窗外正前方是银心"这条观感
        //   现在由**船头真的指向银心**表达，不再靠一个不参与代数的 `skyMount` 内容偏移）；
        //   瞄准类调试入口自己知道目标，`A₀ = I` 或 `warpAimAttitude`，让目标落在窗外正中。
        // - `R₀ = Δ₀ · A₀⁻¹`：由 `withShipAttitude` 自动算出，与旧版逐位相同（画面不变）。
        val openingModelAttitude = initialModelAttitude()
        // 普通开局已经搬进太阳系（`installOpeningSolarSystem`），所以 `A₀` 要指向**太阳**：
        // 船在所有轨道圆外侧、黄道面上方，第一眼是八条绕着太阳的椭圆。
        // 太阳系之外的开局（调试摆位 / 将来的自定义出生点）仍走银心基准。
        val openingShipAttitude =
            when {
                aimingStart -> FlightQuat.IDENTITY
                else -> aimAttitude ?: FlightQuat.facing(SolarSystemOpening.viewDirectionToStar)
            }
        val flightSession =
            FlightSession(
                initialState =
                    FlightState(throttle = 1f)
                        .withModelAttitude(openingModelAttitude)
                        .withShipAttitude(openingShipAttitude),
                targeting = warpTargeting,
                // 开局在**银河系内**（见 `universe/HomeGalaxy.kt` 的类注释）：
                // 窗外的银河全景照片只在太阳附近成立，层级若写成"团外深空"，
                // 就等于"窗外身处银河系、仪表说不在任何星系里"，第一次跃迁必然自相矛盾。
                //
                // 第三级写 `systemId = Sol`：开局就**已经到站**（在太阳系里、轨道外侧），
                // 不是"跃迁到太阳系门口"。缺了它 `advanceSystemCruise` 会整段跳过，
                // 行星轨道线与地球角径都不会更新。
                initialLocation = WarpLocation(galaxyId = HomeGalaxy.ID, systemId = SolarSystem.ID),
                // 抵达前的天体门：后台预加载 Ready/Failed 后放行（见 ArrivalBodyPreload）
                arrivalReadiness = { landing -> arrivalBodyPreload.isReadyForGate(landing) },
            )
        val rig = SkyFlightRig(space)
        rig.apply(flightSession.state.value)
        flight = flightSession
        skyRig = rig
        // 剖面必须在这里定一次：开局在银河系内 = 照片档。
        // 不写这一步的话，第一次"进虚空"会以为自己在照片档、却把黑底再闪一次
        applySkyProfileOf(flightSession, "开局")

        // 开局就**已经到站**：太阳系 · 轨道外侧（唯一的"无跃迁到站"入口）。
        // 放在剖面之后、调试摆位之前：调试入口若被打开，应该盖掉这个默认开局。
        installOpeningSolarSystem()

        // 调试：开局直接挂一颗"正前方"的中心天体
        // （判据与用法见 `DEBUG_START_IN_FRONT_OF_STAR` / `DEBUG_START_IN_FRONT_OF_COMPACT`）。
        // 放在 `rig.apply` 之后：天体层的网格创建与天球朝向无关，但先摆正姿态
        // 才能保证"日志里那行角径"对应的就是玩家一睁眼看到的那个画面。
        if (DEBUG_START_IN_FRONT_OF_COMPACT) installDebugCompactAhead()
        if (DEBUG_START_IN_FRONT_OF_STAR) installDebugStarAhead()
        if (DEBUG_START_NEAR_PLANET) installDebugPlanetAhead()
        if (DEBUG_START_NEAR_STAR) installDebugStarNear()

        // 星尘：每扇窗一个场，几何烘在**该窗的局部坐标**里。
        // 同一时刻同一颗尘埃在各自局部坐标里的相对速度不同（见 `StarDustWindowFrame`），
        // 所以不能用一个场套所有窗 —— 那样侧窗 / 后窗的方向必然是错的。
        val dust = StarDustRig()
        starDustRig = dust

        telemetry =
            buildFlightTelemetry(
                state = flightSession.state.value,
                targetFinder = targetFinder,
                throttleLeverPosition = flightSession.throttleLever(),
                tier = flightSession.tier(),
                warp = flightSession.warp,
                location = flightSession.location,
                overdriveHoldFraction = flightSession.overdriveHoldFraction(),
                arrivedSystem = arrivedSystem,
                arrivalHeadline = arrivalHeadline,
                locationChain = buildLocationChain(flightSession.location),
            )
        lastTelemetryNanos = 0L

        val newScene =
            PortholeScene(
                content = content,
                defaultFrame = frontSurface.frame,
                framesByPlane = surfaces.framesByPlane,
                universe = StarPortholeUniverse(space),
                detachedFrames = demo?.detachedFrames.orEmpty(),
            ).also { it.attach(registry) }

    scene = newScene
    // 新场景的判定参数是默认值（注视分区关）：把已灌过的值作废，下一帧按设置重灌一次
    appliedGazeHalfAngleDeg = null
    state = newState
    appliedSource = scan.source
    // 场景重建后宇宙世界是新的：已抵达系统的天体层要重新挂一次（网格还是那一份）
    if (arrivedBodies.isNotEmpty()) space.showSkyBodies(arrivedBodies)
    // 轨道线网格**跟着 space 走**（它是在这个宇宙世界里的一个实体），所以重建场景后
    // 必须按当前船位重烘一次；天体表也要重新灌给新会话（新 `FlightSession` 的
    // `systemBodies` 是空的），否则平板导航页在新场景里列不出本系星体、锁定按钮永远灰着。
    val rebuildCruise = systemCruise
    val rebuildSystem = cruiseSystem
    val rebuildStarDirection = cruiseStarDirection
    if (rebuildCruise != null && rebuildSystem != null && rebuildStarDirection != null) {
        // 用**已经重新挂上去的那一份**天体算锁定方向：`arrivedBodies` 与 `showSkyBodies`
        // 是同一条数据，锁定的方向因此与窗外的光点逐位相同（BUG-0057）。
        flight?.setSystemBodies(
            systemBodyTargetsOf(rebuildSystem, arrivedBodies, rebuildCruise.distanceToStarAu()),
        )
        orbitRingRefresh.reset()
        refreshOrbitRings(
            system = rebuildSystem,
            cruise = rebuildCruise,
            starStageDirection = rebuildStarDirection,
            lockedPlanetName = flight?.warpTarget()?.takeIf { it.kind == WarpTargetKind.PLANET }?.name,
            force = true,
        )
    }
    // 剖面同理：新窗口的默认天空是"照相档的贴图 + 星点"，在虚空里重建场景要把
    // 黑底 / 星点关闭 / 深空亮度 / 团成员星系全部重写一遍（不走闪光，窗本来就是新的）
    appliedSkyProfile?.let { profile ->
        if (profile != SkyProfile.PHOTO) {
            val location = flight?.location ?: WarpLocation()
            applySkyProfileNow(
                profile = profile,
                galaxies = voidGalaxiesOf(location),
                proceduralGalaxyId = if (profile.usesProceduralBackdrop) location.galaxyId else null,
            )
        }
    }
        val openingState = flight?.state?.value
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: 就绪 墙=${wall.describe()} 平面=${hostPlane.planeId.value} " +
                "落点=(${spawnCenter.x}, ${spawnCenter.y}) 承载面=${surfaces.surfaces.size} " +
                "模型Δ=${openingState?.modelAttitude?.describe() ?: "无"} " +
                "天球R=${openingState?.skyRotation?.describe() ?: "无"} " +
                "船头(宇宙)=${openingState?.headingDirection()?.describe() ?: "无"}",
        )

        if (DEBUG_PORTHOLE_EDIT_DEMO) runAutoDemo(newState)
        if (DEBUG_TABLET_UI_TOUR) runTabletTour()
        if (DEBUG_TABLET_START_IN_FLIGHT) {
            shell.openFlight()
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 调试直达驾驶台 route=${shell.route}")
        }
    }

    // ==================================================================
    // HUD：虚拟信息面板 + 舷窗边缘目标箭头（docs/design/navigation-hud.md §5）
    // ==================================================================

    /** 面板是否**整块隐藏**（`hud hide`）。截图取证用；玩家日常用的是"收起成图标"。 */
    private var hudPanelHidden = false

    /**
     * 面板是否**展开**。`false` = 四块面板都不画，只剩中央球与 3° 图标；
     * 注视图标 0.4 s 可重新展开。
     */
    private var hudPanelExpanded = true

    /**
     * 四块面板实体（槽位 → 句柄）。
     *
     * 缺键 = 场景未就绪，或该块的网格 / 材质建不出来（缺一块不影响其余三块与飞行）。
     */
    private val hudPanels = EnumMap<HudPanelSlot, HudPanelEntity>(HudPanelSlot::class.java)

    /** 四块面板当前（阻尼后）的姿态。缺键 = 还没算过（首帧直接跟到目标）。 */
    private val hudPanelPoses = EnumMap<HudPanelSlot, HudPanelPose>(HudPanelSlot::class.java)

    /** 四块面板当前的内容快照；与 [hudUploadedContents] 相同的那块不重画。 */
    private val hudContents = EnumMap<HudPanelSlot, HudPanelContent>(HudPanelSlot::class.java)

    /** 已经上传到 GPU 的内容（相同就跳过这次 `TextureResource.create`）。 */
    private val hudUploadedContents = EnumMap<HudPanelSlot, HudPanelContent>(HudPanelSlot::class.java)

    /** 中央那颗球（整组旋转的把手）的实体；`null` = 建不出来（此时只能用 `hud azimuth`）。 */
    private var hudHub: HudPanelEntity? = null

    /** 球的贴图是否已上传：内容恒定，只画一次。 */
    private var hudHubUploaded = false

    /** 本帧球的姿态（`null` = 还没算过）。 */
    private var hudHubPose: HudPanelPose? = null

    /** 收起态图标实体（贴在球的位置；与面板共用四边形网格）。 */
    private var hudIcon: HudPanelEntity? = null

    /** 图标贴图是否已上传过：内容恒定，只画一次。 */
    private var hudIconUploaded = false

    /**
     * 手柄射线的**指向光标**实体（用户 2026-11-04 反馈"看不到指向光点"后新增）。
     *
     * 按需创建：只有真的拿到手柄射线时才挂。贴在命中点上（图标 / 球 / 某块面板），
     * 没命中时停在固定深度，玩家始终看得见"我在指哪"。
     */
    private var hudCursor: HudPanelEntity? = null

    /** 光标贴图是否已上传过：内容恒定（点 + 环），只画一次。 */
    private var hudCursorUploaded = false

    /**
     * 本帧光标到眼睛的距离（米）与是否贴在目标上；`null` = 本帧没画光标。
     *
     * 存在的唯一目的是**可从 `hud status` 判"光标贴在哪"**：贴在图标上约 0.95 m 且 `命中`，
     * 没命中时是兜底深度 1.15 m 且 `落空`（见 [HudDeckSpec.CURSOR_MISS_DISTANCE_M]）。
     * 模拟器截图拿不到空间层（KB C20），没有这个数就只能靠人眼在真机上盯。
     */
    private var hudCursorDistanceM: Float? = null

    /** 本帧光标是否贴在命中点上（`false` = 停在兜底深度）。 */
    private var hudCursorOnTarget = false

    /**
     * 四块面板的**开合表现**（沿外侧竖线滑进 / 滑出）。
     *
     * 这是"收起 / 展开"这件事的时间轴：`hudPanelExpanded` 只是**目标状态**（命中判定按它走），
     * 玩家真正看到的是这里的进度。两者分开之后，收起动画的 0.22 s 里点击语义立刻变成"收起态"，
     * 不必等画面滑完。
     */
    private val hudPortal = HudDeckPortal()

    /**
     * "露出窗口"网格（左 / 右各一张，`UV` 窗口每帧更新）。
     *
     * `null` = 两张网格建不出来：此时开合退化成"瞬间显示 / 隐藏"（不做动画），
     * 面板仍用共享的单位四边形。这条降级路径只影响观感，不影响命中与飞行。
     */
    private var hudCropMesh: HudDeckCropMesh? = null

    /** 每块面板外侧那条竖线（收起态唯一的可见物；面板从它里面滑出来）。 */
    private val hudEdgeLines = EnumMap<HudPanelSlot, HudSolidQuadEntity>(HudPanelSlot::class.java)

    /** 竖线吐出面板时跟着平移的方形光效（每块面板一组，见 `hudPortalGlowSquares`）。 */
    private val hudPortalGlows = EnumMap<HudPanelSlot, List<HudSolidQuadEntity>>(HudPanelSlot::class.java)

    /** 上一次记日志的开合阶段（只在切换时打一条，见 [logHudPortalPhaseIfChanged]）。 */
    private var hudPortalLastPhase: HudPortalPhase = HudPortalPhase.SHOWN

    /** 上一帧是否在画方形光效（只在"没有 → 有"时打一条，见 [logHudGlowSquaresIfStarted]）。 */
    private var hudPortalGlowWasVisible = false

    /**
     * 整组旋转角（度，0 = 用户拍板的默认四槽位）。
     *
     * 玩家握持中央球拖动时写它（见 [HudDeckHubGrab]），`hud azimuth` 也能直接写。
     * 四块面板的方位 = 这个角 + 槽位偏角；**球本身不跟着转**（它固定在中下方，
     * 转了就会跑到身后、再也抓不到）。
     */
    private var hudDeckAzimuthDegrees = 0f

    /**
     * 整组仰角偏移（度，调试用；产品值恒为 0）。
     *
     * 模拟器的头姿是静止的（俯角约 7°，KB C34），不给偏移就永远只能命中某一排：
     * `hud elevation -14` 把上排拉到视线上，`+14` 拉下排。
     */
    private var hudDeckElevationOffsetDegrees = 0f

    /** 行星行的停留锁定判定：指着同一块面板上的同一个目标 0.6 s 才锁定。 */
    private val hudRowDwell = HudLockDwell()

    /** 收起态图标的停留判定：一直指着它满 0.4 s 才展开。 */
    private val hudIconDwell = HudHoldDwell()

    /** 中央球的"指着 0.3 s 抓住 / 指着面板 0.2 s 放开"状态机。 */
    private val hudHubGrab = HudDeckHubGrab()

    /**
     * "视线离开面板 3 s 自动收起"的计时器（按槽位记）。
     *
     * 四块**全部**超时才整组收起成图标：只看一块时另外三块不该消失（那会让人
     * 以为界面坏了），而四块都不看时它们就是纯遮挡。
     */
    private val hudAutoCollapse = HudDeckAutoCollapse()

    /** 本次展开后已经超时收起的槽位；四块都收齐 → 整组收起成图标。 */
    private val hudExpiredSlots = mutableSetOf<HudPanelSlot>()

    /** 本帧的指向命中（注视或手柄射线）；`null` = 看着窗外。 */
    private var hudGazeHit: HudDeckHit? = null

    /** 本帧指向落在面板上的归一化点（`null` = 没打中面板）。 */
    private var hudGazePoint: HudPanelPoint? = null

    /**
     * 本帧指针的方位角 / 仰角（度，Stage 约定）。
     *
     * 为什么要单独存：`hud status` 里 `头视=` 是**头**的方向，`指向=` 只说明"用手柄还是注视"。
     * 而整组方位是由**指针**方位驱动 1:1 的，于是"面板为什么跑到侧后方"这类问题
     * 只能靠把这两个角度并排看才能定位（BUG-0023）。
     */
    private var hudPointerAzimuthDegreesLast = 0f

    /** 本帧指针的仰角（度，正 = 上）；与 [hudPointerAzimuthDegreesLast] 同一来源。 */
    private var hudPointerElevationDegreesLast = 0f

    /** 右手柄射线来源（适配层；拿不到位姿时自动退回注视）。 */
    private val hudControllerRay = ControllerRaySource()

    /**
     * 导航球的实体句柄；`null` = 还没建（房间扫描完成前）或建失败（整层不显示）。
     *
     * 与 HUD 面板一样挂在内容容器根上：它不属于任何一扇窗。
     */
    private var navSphereRig: NavSphereRig? = null

    /**
     * 导航球在**每扇舷窗 Portal 世界**里的镜像层（"窗外侧"）；`null` = 还没有 rig。
     *
     * 与 [navSphereRig] 共用同一份网格与材质，所以只要两者都活着，圈的重建与换色
     * 自动同时生效。关闭顺序：先关本层再关 rig（本层不拥有 GPU 资源）。
     */
    private var navSpherePortalLayer: NavSpherePortalLayer? = null

    /**
     * 窗外侧镜像是否允许写入（`nav portal off` 会置 false）。
     *
     * 默认 `true`；只有调试需要 A/B 时才关。关掉后 [updateNavSphere] 不再写那一份，
     * 否则玩家永远看不到"没有窗外侧"时的对照画面。
     */
    private var navPortalMirrorEnabled = true

    /**
     * 最近一帧的目标标记（`nav status` 用）。
     *
     * 为什么不在这里现算：状态行可能在飞行会话还没建好 / 不是帧循环线程时被调用，
     * 现算要么需要 `A`（船体 → 天球姿态）要么需要整批目标，都会把状态行变成第二条计算路径。
     * 存最近一帧的输出，读数与实际渲染**必然一致**（就是同一份数据）。
     */
    private var lastNavTargetMarkers: List<NavTargetMarker> = emptyList()

    /** 最近一帧的指向箭头（已分档 / 已剔除可见区内目标）；`nav status` 用。 */
    private var lastNavTargetBadges: List<NavTargetBadge> = emptyList()

    /**
     * 飞船标定物在 Stage 里的位置（米）。`null` = 还没摆过。
     *
     * 位置是**标定**结果（玩家拖着模型放到哪），与姿态分开存（见 [navAnchorAttitude]）。
     */
    private var navAnchorPositionM: Vec3? = null

    /**
     * 飞船标定物（= 锚点模型）相对**房间（Stage）**的姿态，即 ADR-0015 的 `Δ`；
     * **只有玩家抓握调整时才会变**（[FlightState.modelAttitude] 的镜像）。
     *
     * ## 为什么不再读 `FlightState` 里的"飞船姿态"
     *
     * 2026-11-04 负责人明确：房间是飞船的舱室，**房间 ↔ 飞船 ↔ 标定物三者刚性绑定**。
     * 所以推杆转向时，飞船（和它的舱室）在 Stage 里**不转**，转的是窗外的宇宙
     * （天球按 `R` 转，见 `applySkyOrientation`）。上一版这里直接读飞船姿态，
     * 于是每转一次舵，房间里的模型就跟着拧一下 —— 房间成了"会自己转的舱室"，
     * 与"刚性绑定"相悖（BUG-0033）。
     *
     * 拆分之后这份值就是 `FlightState.modelAttitude`：**不是第二份真值**，是同一份。
     * 拖动成功时用 `session.setModelAttitude(...)` 写回会话，下一帧从这里读回来；
     * 飞行 / 跃迁对准（写 `R`）永远碰不到它。
     *
     * ## 抓握门控
     *
     * 飞行中不允许抓（见 [updateNavSphere] 的 `gripHeld`）：抓着模型时飞船必然在减速 / 加速，
     * 一边转向一边重标定会让姿态真值跳变。
     */
    private var navAnchorAttitude: FlightQuat = initialModelAttitude()

    /** 标定物的抓握状态机（6DoF 拖动；纯逻辑，见 [NavAnchorDrag]）。 */
    private val navAnchorDrag = NavAnchorDrag()

    /**
     * 调试用的"握持键按住"覆盖（`nav anchor grab` 置位、`nav anchor release` 清）。
     *
     * 模拟器不派发握持事件（KB C37），没有这条覆盖就永远验不到拖动链路。
     * 真机上它恒为 `false`。
     */
    private var navAnchorGripOverride = false

    /** 上一次记录的抓握状态（只在边沿打日志）。 */
    private var navAnchorGrabLogged = false

    /** 本帧参与判定的是否是手柄射线（`hud status` 判读用）。 */
    private var hudPointerFromController = false

    /**
     * 指向来源的选择（`hud pointer` 调试指令；产品恒为 [HudPointerSource.AUTO]）。
     *
     * 模拟器会给右手柄一个静态占位位姿 ⇒ AUTO 下注视链路验不到，
     * 所以留一个强制切换的口子（见 `DebugCommand.SetHudPointerSource`）。
     */
    private var hudPointerSource = HudPointerSource.AUTO

    /**
     * 调试注入的"手柄射线"方位角（度）；`null` = 用真实手柄射线。
     *
     * 见 `DebugCommand.SetHudRay`：模拟器的右手柄位姿是静态占位（KB C37），
     * 不收这个口子就**没法**在模拟器上验"指着图标 / 面板"这条链路。
     */
    private var hudDebugRayAzimuthDegrees: Float? = null

    /** 调试注入射线的仰角（度，正 = 上）；[hudDebugRayAzimuthDegrees] 为 `null` 时忽略。 */
    private var hudDebugRayElevationDegrees: Float = 0f

    /** 上一次重画面板的时刻（纳秒）；0 = 还没画过。 */
    private var lastHudDrawNanos = 0L

    /**
     * 行星行缓存的来源星体 **id 列表**（逐项相同 = 没换系统，不必重排）。
     *
     * 不能存列表引用：巡航 / 到站流程每帧都重新摊一份星体表
     * （方向与距离必须跟着船位刷新），引用每帧都不同。
     */
    private var hudCachedBodyIds: List<String> = emptyList()

    /** 行星行缓存的锁定目标 id。 */
    private var hudCachedLockedId: String? = null

    /** 缓存的行星行（0..3 条）。 */
    private var hudCachedPlanetRows: List<HudPlanetRow> = emptyList()

    /** 四块面板内容的光栅化器（字体只选一次，长期复用）。 */
    private val hudDeckRasterizer = HudDeckRasterizer()

    /** 收起态图标的光栅化器（与旧单面板共用一套：图标内容恒定，只画一次）。 */
    private val hudIconRasterizer = HudPanelRasterizer()

    /**
     * 平板「导航」页要显示的本系星体表（可观察快照）。
     *
     * ## 为什么由组合根发布，而不是界面直接问飞行会话
     *
     * 界面要能在**抵达新系统**时自动刷新。`FlightSession.systemBodyList()` 是普通字段，
     * 读它不会触发重组；而这两个量（星体表 / 锁定目标）都是飞行会话的状态，
     * 由组合根在帧循环里统一发布成 Compose 状态，界面只订阅 ——
     * 依赖方向仍是单向的，界面也不需要知道"星体表什么时候会变"。
     */
    var navigationBodies: List<WarpTarget> by mutableStateOf(emptyList())
        private set

    /** 导航页高亮的锁定目标；`null` = 没有锁定。 */
    var navigationLockedTarget: WarpTarget? by mutableStateOf(null)
        private set

    /** 导航页右上角的所在行星系标签（中心天体类型）；`null` = 不在行星系内。 */
    var navigationSystemLabel: String? by mutableStateOf(null)
        private set

    /**
     * 建面板实体（场景就绪后由 [sync] 调用；幂等）。
     *
     * 建完**立刻**摆到当前目标姿态：不摆的话第一帧会出现在 Stage 原点（玩家脚下），
     * 看起来像"地板上闪了一块字"，而它其实只是还没被写过变换。
     */
    private fun ensureHudEntities(content: SpatialViewContent) {
        if (hudPanels.isNotEmpty()) return
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        val viewer = currentViewerPose()
        // 两块"露出窗口"网格先建：面板实体要用它们建 ModelEntity（滑进竖线时靠 UV 裁剪）。
        // 建不出来就退回共享单位四边形，开合退化成瞬间显示 / 隐藏（不影响命中与飞行）
        hudCropMesh = HudDeckCropMesh.create()
        HudPanelSlot.entries.forEach { slot ->
            val panel =
                HudPanelEntity.create(
                    content = content,
                    name = hudSlotEntityName(slot),
                    widthM = widthM,
                    heightM = heightM,
                    mesh = hudCropMesh?.meshOf(slot.side),
                ) ?: return@forEach
            val pose = hudDeckSlotPose(viewer.eyeM, slot, hudDeckAzimuthDegrees, hudDeckElevationOffsetDegrees)
            hudPanelPoses[slot] = pose
            panel.applyPose(pose, widthM, heightM)
            panel.setVisible(false)
            hudPanels[slot] = panel
        }
        ensureHudPortalDecor(content)
        // 中央那颗球：朝向眼睛的四边形贴一张径向渐变图（2.2° 下与球体网格肉眼无差）
        val hubSide = HudDeckSpec.hubDiameterMeters()
        val hub = HudPanelEntity.create(content, HUD_HUB_ENTITY_NAME, hubSide, hubSide)
        hudHub = hub
        if (hub != null) {
            val pose = hudDeckHubPose(viewer.eyeM, hudDeckAzimuthDegrees)
            hudHubPose = pose
            hub.applyPose(pose, hubSide, hubSide)
            hub.setVisible(false)
            // 手柄追踪在这里起：起不来（模拟器）就一路返回 null，判定退回注视
            hudControllerRay.start()
        }
        Log.i(
            TAG_EDITOR_HOST,
            "HUD: 四面板就绪 已挂=${hudPanels.size}/4 球=${if (hub != null) "已挂" else "未挂"} " +
                "尺寸=${"%.1f".format(widthM * 100f)}x${"%.1f".format(heightM * 100f)}cm " +
                "张角=${HudDeckSpec.PANEL_WIDTH_DEGREES}x" +
                "${"%.1f".format(HudDeckSpec.PANEL_HEIGHT_DEGREES)}° " +
                "距离=${HudDeckSpec.DISTANCE_M}m 偏角=±${"%.0f".format(HudDeckSpec.AZIMUTH_DEGREES)}° " +
                "仰角=±${"%.0f".format(HudDeckSpec.ELEVATION_TOP_DEGREES)}°",
        )
        // 四个槽位一落地就算"刚看过"：不标的话自动收起计时表里只有被指着过的槽位，
        // "四块全超时"永远凑不齐，收起就再也不会发生
        // 新舞台一律从"完全展开"开始：上一场的开合进度不能带到这一场
        hudPortal.snapShown(System.nanoTime() * NANOS_TO_SECONDS)
        markDeckSeen()
    }

    /**
     * 建导航球实体（场景就绪后由 [sync] 调用；幂等）。
     *
     * 与 HUD 一样挂在内容容器根上：它属于"第三层虚拟数据"，不随舷窗场景重建。
     * 建失败时整层不显示，**不影响飞行**（与 HUD 面板同一降级策略）。
     *
     * @param content 场景内容容器
     */
    private fun ensureNavSphereRig(content: SpatialViewContent) {
        if (navSphereRig != null) return
        if (navAnchorPositionM == null) {
            navAnchorPositionM = defaultNavAnchorPosition(currentViewerPose())
        }
        val rig = NavSphereRig.attach(content, navSphereSettings.radiusM)
        navSphereRig = rig
        // 窗外侧镜像**默认不建立**（BUG-0047 方案 A，用户 2026-11-06 选定）。
        //
        // 原因（模拟器实测）：球半径 5 m 大于"眼到舷窗窗面"的 3.3–4.7 m，球面大部分在
        // 不透明 Portal 窗面之后。原先靠这层镜像补出窗孔内那一份，结果一个标记的可见性
        // 被拆成"窗孔内 = Portal 世界相机"与"窗孔外 = 主相机"两条管线，边界处不互补，
        // 转向时整块闪 / 消失。现在 `NavSphereRig` 的线材质改为**不测深度**，
        // 房间侧一份就能连续覆盖窗孔内外，这层镜像不再需要。
        //
        // 类 `NavSpherePortalLayer` 与 `nav portal on|off` 保留：真机（房间是视频透视、
        // 没有 Portal 窗面深度）复核时可能还要用它做 A/B。
        Log.i(
            TAG_EDITOR_HOST,
            "NAV: ${if (navSphereRig == null) "建立失败（整层不显示）" else "就绪"} · ${navStatusLine()}",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "NAV: 窗外侧镜像 已停用（线条不测深度，房间侧单一路径覆盖窗孔内外）",
        )
    }

    /**
     * 建舱内那盏**平行光**（幂等）。
     *
     * ## 它为什么属于宿主而不属于舷窗场景
     *
     * 这盏灯照的是**房间里的 PBR 材质**（窗框 / 离墙玻璃 / 平板背板），
     * 与"窗外画什么"无关；舷窗场景每次换房间都会重建，灯不该跟着重来一次
     * （重建要走一次实体创建 + 首次材质编译，KB：首帧停顿）。
     *
     * 建失败只让舱内失去"真实光照"（窗框退回 `emissive` 兜底），不影响飞行。
     *
     * @param content 场景内容容器
     */
    private fun ensureSystemLight(content: SpatialViewContent) {
        if (systemLight != null) return
        systemLight = SystemLightRig.attach(content)
        systemLightReport =
            if (systemLight == null) "建立失败（窗框退回自发光兜底）" else "已挂上（等首帧写入方向）"
    }

    /**
     * 把"窗外那颗主星"落成一盏平行光（每帧调用，内部按阈值跳过重复写入）。
     *
     * ## 数据同源
     *
     * 方向取**这一帧真正画在窗外的那颗星**（`bodies.first()`），不另算一遍 ——
     * BUG-0057 的教训：两套数据源描述同一件事，必然在某个船位上错位。
     * 亮度按中心天体光度 / 船距算，色温与窗外那颗星同一个黑体拟合。
     *
     * @param system 当前行星系
     * @param starStageDirection 船 → 主星的天球单位方向；`null` = 没有主星（深空 / 星系视图）
     * @param distanceAu 船到主星的距离（AU）
     */
    private fun updateSystemLight(
        system: PlanetarySystem,
        starStageDirection: Vec3?,
        distanceAu: Double,
    ) {
        val rig = systemLight
        if (rig == null) {
            systemLightReport = "未启用（建立失败）"
            return
        }
        val direction = systemLightDirectionOverride ?: starStageDirection
        if (direction == null) {
            rig.hide()
            systemLightReport = "关灯（没有主星方向）"
            return
        }
        val intensity =
            systemLightIntensityOverride
                ?: SystemLightModel.intensityOf(system.centerLuminositySolar, distanceAu)
        val (red, green, blue) = SystemLightModel.colorOf(system.centerTemperatureK)
        rig.update(direction, red, green, blue, intensity)
        systemLightReport =
            String.format(
                Locale.US,
                "方向=(%.2f, %.2f, %.2f) 强度=%.2f 色=(%.2f, %.2f, %.2f) 来源=%s%s",
                direction.x,
                direction.y,
                direction.z,
                intensity,
                red,
                green,
                blue,
                if (systemLightDirectionOverride == null) "恒星" else "指令",
                if (systemLightIntensityOverride == null) "" else "（强度指令）",
            )
    }

    /** `light status` 的一行读数（方向 / 强度 / 颜色 / 覆盖来源）。 */
    private fun systemLightStatusLine(): String =
        "LIGHT · 灯=${if (systemLight == null) "无" else "有"} $systemLightReport"

    /**
     * `light intensity <0..8|auto>`：临时覆盖平行光强度（`null` = 回到自动）。
     *
     * @return 一行结果
     */
    private fun setSystemLightIntensityLine(intensity: Float?): String {
        systemLightIntensityOverride = intensity
        return if (intensity == null) {
            "已恢复按光度 / 距离自动算（下一帧写入）"
        } else {
            String.format(Locale.US, "强度已固定为 %.2f（下一帧写入；`light intensity auto` 恢复）", intensity)
        }
    }

    /**
     * `light dir <方位°> <仰角°|auto>`：把光的方向固定到某个天球方向（`null` = 跟随恒星）。
     *
     * 用途见 [DebugCommand.SetSystemLightDirection]：标定平行光的**方向轴向**、
     * 拍"有侧光"的舱内截图。
     *
     * @return 一行结果
     */
    private fun setSystemLightDirectionLine(azimuthDegrees: Float?, elevationDegrees: Float?): String {
        if (azimuthDegrees == null) {
            systemLightDirectionOverride = null
            return "光的方向已恢复跟随恒星（下一帧写入）"
        }
        val direction = stageDirectionOfAzimuthElevation(azimuthDegrees, elevationDegrees ?: 0f)
        systemLightDirectionOverride = direction
        return String.format(
            Locale.US,
            "光的方向已固定到 方位=%.0f° 仰角=%.0f° ⇒ (%.2f, %.2f, %.2f)（`light dir auto` 恢复）",
            azimuthDegrees,
            elevationDegrees ?: 0f,
            direction.x,
            direction.y,
            direction.z,
        )
    }

    /**
     * 方位角 / 仰角 → **Stage 天球方向**（方位 0 = 正前方 −Z、+90 = 右手边 +X）。
     *
     * 与 HUD 的方位角同一套符号（`hud azimuth` 的注释），这样两条指令的读数能直接对照。
     *
     * @param azimuthDegrees 方位角（度）
     * @param elevationDegrees 仰角（度，正 = 上）
     * @return 单位方向
     */
    private fun stageDirectionOfAzimuthElevation(azimuthDegrees: Float, elevationDegrees: Float): Vec3 {
        val azimuth = Math.toRadians(azimuthDegrees.toDouble())
        val elevation = Math.toRadians(elevationDegrees.toDouble())
        val horizontal = kotlin.math.cos(elevation)
        return Vec3(
            (kotlin.math.sin(azimuth) * horizontal).toFloat(),
            kotlin.math.sin(elevation).toFloat(),
            (-kotlin.math.cos(azimuth) * horizontal).toFloat(),
        )
    }

    /**
     * 标定物的**默认**摆位：玩家正前方 [NAV_ANCHOR_DEFAULT_FORWARD_M] 米、眼高下方
     * [NAV_ANCHOR_DEFAULT_BELOW_EYE_M] 米。
     *
     * ## 为什么是这个高度
     *
     * 四个虚拟面板在眼高 ±20° 上铺开，标定物必须**避开它们**：0.8 m 外、低 0.28 m
     * 对应仰角约 −19°，正好在面板下缘之下（实测面板下缘 ≈ −20°）。同时导航球的
     * 准星在"模型所在的水平面"上，因此会落在视野下方约 20° 处 —— 略微低头就能看全，
     * 不会整天挡在正前方。
     *
     * 水平方向只取头朝向在**水平面**上的投影（忽略俯仰）：玩家低头调平板时再放标定物，
     * 不该把模型摆到地上。
     *
     * @param viewer 当前观察者位姿
     */
    private fun defaultNavAnchorPosition(viewer: HudViewerPose): Vec3 {
        val horizontal =
            Vec3(viewer.forward.x, 0f, viewer.forward.z).normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        return viewer.eyeM +
            horizontal * NAV_ANCHOR_DEFAULT_FORWARD_M +
            Vec3.UP * (-NAV_ANCHOR_DEFAULT_BELOW_EYE_M)
    }

    /**
     * 某个槽位的实体名（日志 / 调试用）。
     *
     * @param slot 槽位
     */
    private fun hudSlotEntityName(slot: HudPanelSlot): String = "$HUD_PANEL_ENTITY_PREFIX${slot.name}"

    /**
     * 建四条"门框"竖线与每组方形光效（幂等；随面板一起建）。
     *
     * ## 为什么竖线必须是独立实体
     *
     * 面板是滑进滑出这条线的，线本身**不能跟着动**。画在面板贴图里就会一起平移，
     * 看起来只是面板上的一道装饰杠（2026-11-04 之前的实现就是这样）。
     *
     * ## 为什么光效也预先建好
     *
     * 它们只在伸出那 0.26 s 里可见，但实体 / 材质可以长期挂着（网格共享、
     * 材质不带贴图）：真正贵的 `createWithMeshModel` 只在共享网格上发生一次（KB 06 §7.4）。
     * 反过来"第一次展开才建"会让第一次展开卡半秒。
     *
     * @param content 场景内容容器
     */
    private fun ensureHudPortalDecor(content: SpatialViewContent) {
        if (hudEdgeLines.isNotEmpty()) return
        HudPanelSlot.entries.forEach { slot ->
            val line = HudSolidQuadEntity.create(content, "${HUD_EDGE_LINE_ENTITY_PREFIX}${slot.name}")
            if (line != null) hudEdgeLines[slot] = line
            val glows = ArrayList<HudSolidQuadEntity>(HUD_PORTAL_GLOW_COUNT)
            for (index in 0 until HUD_PORTAL_GLOW_COUNT) {
                val glow =
                    HudSolidQuadEntity.create(
                        content,
                        "${HUD_PORTAL_GLOW_ENTITY_PREFIX}${slot.name}_$index",
                    ) ?: continue
                glows.add(glow)
            }
            hudPortalGlows[slot] = glows
        }
        Log.i(
            TAG_EDITOR_HOST,
            "HUD: 门框竖线已挂上 ${hudEdgeLines.size}/4 光效实体会=${hudPortalGlows.values.sumOf { it.size }}",
        )
    }

    /**
     * 取收起态图标实体（必要时补建；幂等）。
     *
     * 图标**按需创建**而不是开机就建：绝大多数时间面板是展开的，
     * 多挂一个隐藏实体就多一份渲染资源；首次收起时补建的代价只有一次。
     * 它贴在**球的位置**：收起后玩家要能在一个固定、可预期的方向找到入口。
     *
     * @param content 场景内容容器
     * @return 图标句柄；网格 / 材质建不出来时 `null`（此时只能靠 `hud expand` 展开）
     */
    private fun ensureHudIcon(content: SpatialViewContent): HudPanelEntity? {
        hudIcon?.let { return it }
        val side = HudPanelSpec.collapsedIconMeters()
        val created = HudPanelEntity.create(content, HUD_ICON_ENTITY_NAME, side, side) ?: return null
        val pose = hudHubPose ?: hudDeckHubPose(currentViewerPose().eyeM, hudDeckAzimuthDegrees)
        created.applyPose(pose, side, side)
        created.setVisible(false)
        hudIcon = created
        return created
    }

    /** 当前观察者位姿（头姿没到 / 平台给零值占位时退回"眼高 + Stage 正前方"）。 */
    private fun currentViewerPose(): HudViewerPose {
        val source = headPose
        val head = source?.current()
        if (head == null || source?.lastReadUsedFallbackPosition == true) {
            return HudViewerPose(eyeM = eyePositionM, forward = Vec3.FORWARD, up = Vec3.UP)
        }
        // 头显没给 roll，上方向一律取世界 +Y：文字保持竖直，不会跟着歪头乱躺
        return HudViewerPose(eyeM = head.positionM, forward = head.forward, up = Vec3.UP)
    }

    /**
     * 本帧**判档**用的眼位 / 前向采样，附带「是否可信」。
     *
     * 与 [currentViewerPose] 分开：那个给 HUD 用，缺数据时退回"原点 + 正前方"是为了
     * **画出来**；判档拿同一个兜底值会**真的关掉舷窗 Portal**（C 档），
     * 玩家看到的是窗里星空整片消失（BUG-0054）。所以这里把"用了兜底"显式带出来，
     * 由 `cullInactiveWindows` 决定"这一帧不判档、全部按 A 档"。
     *
     * 不可信的三种来源：头姿源没起来（`current()` 为 null）、平台给零值占位
     * （`lastReadUsedFallbackPosition`）、读取异常（同样落到 null）。
     *
     * 这只约束**降档**：兜底眼位用于摆位（`followEye` / `updateFaceSide`）是无害的，
     * 别把这条判断挪过去，否则启动帧窗里会没有星空。
     *
     * ## 调试注入（`render trust drop`）
     *
     * 第四种来源是**人为注入**（[DebugCommand.DropEyeTrustSample]）：模拟器头姿一直有效，
     * 造不出"单帧丢失"，所以"分级停用 → 防抖恢复"只能靠它跑一遍。
     * 注入只作用于**一帧**，下一帧自动清掉 —— 正好是我们要防的那种毛刺。
     *
     * @return 眼位（米，Stage 坐标）· 前向（单位化）· 可信标记
     */
    private fun activityPoseSample(): ActivityPoseSample {
        if (dropEyeTrustOnce) {
            // 单帧注入：清标记在这里做，保证只影响这一帧（下一帧起恢复真实采样）
            dropEyeTrustOnce = false
            return ActivityPoseSample(eyeM = eyePositionM, forward = Vec3.FORWARD, trusted = false)
        }
        val source =
            headPose
                ?: return ActivityPoseSample(
                    eyeM = eyePositionM,
                    forward = Vec3.FORWARD,
                    trusted = false,
                )
        val head = source.current()
        if (head == null || source.lastReadUsedFallbackPosition) {
            return ActivityPoseSample(eyeM = eyePositionM, forward = Vec3.FORWARD, trusted = false)
        }
        return ActivityPoseSample(eyeM = head.positionM, forward = head.forward, trusted = true)
    }

    /**
     * 面板独有的读数（表面接触 / 干扰 / 本系信息 / 行星行 / 方位）。
     *
     * 全部在**本帧**取：面板只读不判 —— 任何"面板自己再判一次"的写法都会与飞行状态脱节。
     *
     * @param session 飞行会话（读锁定目标 / 干扰 / 星体表）
     * @param planetRows 本系行星行（已由 [hudPlanetRowsCached] 排好序）
     */
    private fun hudExtrasOf(session: FlightSession, planetRows: List<HudPlanetRow>): HudPanelExtras {
        val target = session.warpTarget()
        val system = arrivedSystem
        return HudPanelExtras(
            contactBodyLabel = contactBodyLabel,
            contactHalfAngleDegrees = contactHalfAngleDegrees,
            contactAltitudeText = contactBodyLabel?.let { formatContactAltitude(contactAltitudeM) },
            interference = session.surfaceInterference,
            escapeConeAligned = session.escapeConeAligned,
            planetCount = system?.planets?.size,
            lockedOrbitText =
                target?.orbitalRadiusAu?.let { String.format(Locale.US, "轨道 %.2f AU", it) },
            systemLabel = system?.centerLabel,
            planetRows = planetRows,
            azimuthDegrees = hudDeckAzimuthDegrees,
        )
    }

    /**
     * 本系行星行（带缓存）。
     *
     * 排序每帧做也没错，但 60 Hz × 每次一个 `sortedWith` 是纯垃圾。
     * 缓存键 = **本系星体 id 列表** + 锁定目标 id：这两样不变时行内容必然不变，
     * 而星体的方向 / 距离每帧都在变，不能拿它们参与比较。
     *
     * @param session 飞行会话
     * @return 0..3 行（锁定优先、其余按轨道由近到远）
     */
    private fun hudPlanetRowsCached(session: FlightSession): List<HudPlanetRow> {
        val bodies = session.systemBodyList()
        val lockedId = session.warpTarget()?.id
        val cachedIds = hudCachedBodyIds
        val sameBodies =
            cachedIds.size == bodies.size &&
                bodies.indices.all { index -> bodies[index].id == cachedIds[index] }
        if (sameBodies && lockedId == hudCachedLockedId) return hudCachedPlanetRows
        val rows = hudPlanetRows(bodies, lockedId)
        hudCachedBodyIds = bodies.map { body -> body.id }
        hudCachedLockedId = lockedId
        hudCachedPlanetRows = rows
        return rows
    }


    /**
     * 离面高度的读数文本。
     *
     * 三档单位（米 / 千米 / AU）而不是一律用米：贴地时 `120 m` 是玩家要的精度，
     * 而 1 万公里外写成 `10000000 m` 既难读也放不进面板那一行。
     *
     * @param altitudeM 离地高度（米，可为负 = 已在地形内部）
     */
    private fun formatContactAltitude(altitudeM: Double): String =
        when {
            altitudeM >= METERS_PER_AU * 0.01 ->
                String.format(Locale.US, "离面 %.3f AU", altitudeM / METERS_PER_AU)
            altitudeM >= 1_000.0 -> String.format(Locale.US, "离面 %.1f km", altitudeM / 1_000.0)
            else -> String.format(Locale.US, "离面 %.0f m", altitudeM)
        }

    /**
     * 每帧推进导航球（第三层虚拟数据）：抓握 → 标定物的位姿 → 实体变换。
     *
     * ## 谁决定什么
     *
     * | 量 | 来源 |
     * | --- | --- |
     * | 球心 | [navAnchorPositionM]（标定位置；默认摆位 / 玩家拖动 / 调试指令） |
     * | 球面朝向（准星 / 模型） | [navAnchorAttitude] = `Δ`（**只在抓握调整时变**，不跟操控轮盘） |
     * | 球面朝向（逃逸圈） | `state.skyRotation` = `R`（圈轴在天球坐标里，ADR-0015 §4.3） |
     * | 球半径 | 平板设置（[NavSphereSettings.radiusM]） |
     * | 逃逸圈 | 飞行域给的"背离最近天体"**天球**方向（[lastEscapeAxisStageDirection]） |
     *
     * ## 为什么准星/模型不取天球船头 `A·(−Z)`
     *
     * 房间是飞船的舱室，`房间 ↔ 飞船 ↔ 标定物`刚性绑定。推杆转向时飞船不转、窗外的宇宙转
     * （天球按 `R` 转），所以房间里的模型**也不该转**。详见 [navAnchorAttitude] 的说明。
     *
     * ## 拖动时为什么只写 `Δ`
     *
     * 负责人的语义是"以模型的姿态为整个飞船的姿态"：抓住模型转 = 重新标定飞船的安装角。
     * 拆分之后这句话有了精确形式 —— **只改 `Δ`，`R` 不动**，`A = R⁻¹Δ` 自动跟着变
     * （`setModelAttitude`）。抓握写 `A` 会把轮盘累积的航向一起覆写掉，那是 BUG-0035。
     *
     * ## 抓握判据
     *
     * 握持键按住 + 指针指着模型；且
     *
     * - **必须显示标定物**（隐藏时不可抓，负责人要求）；
     * - **飞船必须停稳**（线速度与角速度都≈0，[FlightState.isStationary]）——
     *   飞行中允许抓会让"一边转向一边重标定"把姿态真值拧乱；
     * - HUD 中央球没被抓着（两颗球不能同时被同一个握持键拖走）。
     *
     * @param session 飞行会话（拖动时写姿态）
     * @param state 本帧飞行状态（判断是否停稳）
     */
    private fun updateNavSphere(session: FlightSession, state: FlightState) {
        val rig = navSphereRig ?: return
        val anchorPosition = navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose())
        navAnchorPositionM = anchorPosition
        // 模型朝向取**它自己的**标定值：拖动本帧产生的新值在下面写回，
        // 下一帧读回来 —— 不跟天球船头（`A·(−Z)`），否则轮盘一转模型就拧。
        val pose = ShipAnchorPose(positionM = anchorPosition, attitude = navAnchorAttitude)

        // 停稳才让抓：`isStationary` 同时卡线速度与三轴角速度（负责人 2026-11-04 的选择）
        val gripHeld =
            anchorGripAllowed(
                gripPressed =
                    navAnchorGripOverride ||
                        (hudControllerRay.gripSignalSeen() && hudControllerRay.gripHeld()),
                anchorVisible = navSphereSettings.anchorVisible,
                shipStationary = state.isStationary(),
                hubGrabbed = hudHubGrab.grabbed,
            )
        val pointer =
            controllerRayOf()?.let { AnchorRay(originM = it.originM, direction = it.direction) }
        val dragged = navAnchorDrag.update(pointer, pose, gripHeld)
        if (dragged != null) {
            navAnchorPositionM = dragged.positionM
            navAnchorAttitude = dragged.attitude
            // 抓握 = 重新标定模型在房间里的安装角 ⇒ 只写 `Δ`，`R`（窗外星空）不动，
            // `A = R⁻¹Δ` 自动跟着变。这就是 BUG-0035 的修法（ADR-0015 §2.3 ②）。
            session.setModelAttitude(dragged.attitude)
        }
        if (navAnchorDrag.grabbed != navAnchorGrabLogged) {
            navAnchorGrabLogged = navAnchorDrag.grabbed
            Log.i(
                TAG_EDITOR_HOST,
                if (navAnchorDrag.grabbed) {
                    "NAV 抓住标定物 · ${navStatusLine()}"
                } else {
                    "NAV 松开标定物 · ${navStatusLine()}"
                },
            )
        }

        // 写回后的**飞行**姿态（拖动那一帧已经生效；不拖动时等于入参）。
        // 注意：这里之后的 `latest` 只用来算飞行数值（船头对准判定），
        // 不再用于模型朝向 —— 模型读 [navAnchorAttitude]。
        val latest = session.state.value
        // 逃逸圈轴是**天球坐标**（`SystemSkyFromCruise.stageDirectionOf` 的返回值，名字里的
        // "stage" 是旧称）。所以圈用 `skyRotation` 摆位，船头判定用 `A·(−Z)`：
        // 两边同在宇宙坐标系，`dot(A·(−Z), c)` 与 `dot(Δ·(−Z), R·c)` 恒等（ADR-0015 §2.5）。
        val escapeAxis = lastEscapeAxisStageDirection
        val halfAngleDegrees = (SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2.0).toFloat()
        // 目标标记：本阶段只有一个"当前锁定目标"（`session.warpTarget()`）。
        // `stronglyLocked = true` 是当前数据模型的局限 —— 会话里**没有**"用户强锁 / 自动锁定"
        // 的区分字段，而这个目标就是飞船当前锁定的那一个。多目标阶段必须改成
        // "每个目标由会话给出自己的标记"，否则权重里那 21 分会平摊到所有目标上。
        val targetMarkers =
            listOfNotNull(
                session.warpTarget()?.let { target ->
                    NavTargetMarker(
                        id = target.id,
                        name = target.name,
                        directionSky = target.direction.normalized(),
                        distanceLightYears = target.distanceLightYears,
                        stronglyLocked = true,
                    )
                },
            )
        lastNavTargetMarkers = targetMarkers
        val targetVisibleHalfAngle = navSphereSettings.targetVisibleHalfAngleDegrees
        val targetBadges =
            navTargetBadges(
                markers = targetMarkers,
                // `A`（船体 → 天球）：指向箭头要的是"目标相对船头在哪"，
                // 与准星同一个变换（ADR-0015 §2.2），不是 `Δ` 也不是 `R`。
                headingSky = latest.shipAttitude,
                visibleHalfAngleDegrees = targetVisibleHalfAngle,
            )
        lastNavTargetBadges = targetBadges
        val renderState =
            NavSphereRenderState(
                centerM = navAnchorPositionM ?: anchorPosition,
                modelAttitude = navAnchorAttitude,
                skyRotation = latest.skyRotation,
                radiusM = navSphereSettings.radiusM,
                anchorVisible = navSphereSettings.anchorVisible,
                // `hud hide` 同时收掉球面线条：那条指令的用途是"拍干净的场景图"，
                // 而球面线条也是叠加层。标定物是房间里的实体，不受它影响。
                linesVisible = !hudPanelHidden,
                escapeAxisUniverseDirection = escapeAxis,
                escapeHalfAngleDegrees = halfAngleDegrees,
                escapeAligned =
                    escapeAxis != null &&
                        NavSphereGeometry.isAimedAtRing(
                            shipForward = latest.headingDirection(),
                            axis = escapeAxis,
                            halfAngleDegrees = halfAngleDegrees,
                        ),
                targetMarkers = targetMarkers,
                targetBadges = targetBadges,
                targetVisibleHalfAngleDegrees = targetVisibleHalfAngle,
                targetVisiblePreviewActive = navSphereSettings.targetVisiblePreviewActive,
            )
        // 房间侧与窗外侧写**同一个** state：两端各算一遍必然漂（姿态 / 半径 / 圈的轴）
        rig.render(renderState)
        if (navPortalMirrorEnabled) navSpherePortalLayer?.render(renderState)
    }

    /**
     * 导航球状态行（`nav status` / 抓握日志 / 建层日志共用）。
     *
     * 一行里要能回答：球多大、模型在不、模型朝哪、**船头在宇宙里朝哪**、窗心在房间哪里、
     * 圈在不在、是不是正抓着、以及**不变式 `R = Δ·A⁻¹` 的残差**。
     *
     * ## 三个读数为什么要分开写（ADR-0015 §4.5）
     *
     * 旧的「与飞船差」是误导：那个夹角就是天球旋转 `R` 的转角，不是"两者分离"的证据，
     * 而且当时 `Δ = A` 被当成公理，读数永远解释不了"为什么窗外看着偏 150°"。
     * 现在分别写出：
     *
     * | 读数 | 含义 |
     * | --- | --- |
     * | `模型Δ=` 方位/俯仰/滚转 | 模型在**房间**里的姿态（抓握标定写的量） |
     * | `船头(宇宙)=` 方位/俯仰 | 飞船在**天球**里的朝向（`A = R⁻¹Δ`，只读导出） |
     * | `模型偏离窗口=` | `Δ·(−Z)` 与房间正前方 `−Z` 的夹角；抓握转模型时它变、推杆时它不变 |
     * | `天球R 转角=` | 窗外整片天球相对房间转了多少（飞行唯一的写入量） |
     * | `不变式残差=` | `|R − Δ·A⁻¹|`，正常必须 `0.000000`；不为 0 说明有第三个写入者 |
     */
    private fun navStatusLine(): String {
        val modelEuler = NavSphereGeometry.shipEulerDegrees(navAnchorAttitude)
        val state = flight?.state?.value
        val shipEulerText =
            state?.let { NavSphereGeometry.shipEulerDegrees(it.shipAttitude) }
        val shipText =
            if (shipEulerText == null) {
                "无飞行会话"
            } else {
                "方位 ${"%.1f".format(shipEulerText.azimuthDegrees)}° " +
                    "俯仰 ${"%.1f".format(shipEulerText.pitchDegrees)}°"
            }
        // 模型偏离窗口：抓握/`nav anchor rot` 会改它，推杆 / `turn` 不会
        val modelOffWindowDegrees =
            NavSphereGeometry.angleBetweenDegrees(navAnchorAttitude.rotate(Vec3.FORWARD), Vec3.FORWARD)
        val skyText =
            if (state == null) {
                "无飞行会话"
            } else {
                "转角 ${"%.1f".format(skyRotationTurnDegrees(state.skyRotation))}°"
            }
        val residualText =
            if (state == null) {
                "无飞行会话"
            } else {
                "%.6f".format(invariantResidual(state))
            }
        val position = navAnchorPositionM
        val positionText =
            if (position == null) {
                "未摆位"
            } else {
                "(${"%.2f".format(position.x)}, ${"%.2f".format(position.y)}, ${"%.2f".format(position.z)})"
            }
        val ringText =
            when {
                lastEscapeAxisStageDirection == null -> "无（不在干扰范围）"
                flight == null -> "有（无飞行会话）"
                else -> "有（半角 ${"%.0f".format(SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2)}°）"
            }
        // 锚点模型是异步加载的 GLB：三种态要能分开读，否则"加载失败"与"被设置隐藏"在日志里
        // 长得一模一样（都是"看不见"，但一个要重新导出资产、一个只是开关）
        val anchorModelText =
            when {
                navSphereRig?.anchorModelReady() != true -> "加载中"
                navSphereSettings.anchorVisible -> "显示"
                else -> "隐藏"
            }
        return "半径=${navSphereSettings.radiusLabel()} " +
            "窗外侧=${navSpherePortalLayer?.worldCount() ?: 0} 扇窗 " +
            "锚点模型(GLB)=$anchorModelText " +
            "位置=$positionText " +
            "模型Δ=方位 ${"%.1f".format(modelEuler.azimuthDegrees)}° " +
            "俯仰 ${"%.1f".format(modelEuler.pitchDegrees)}° " +
            "滚转 ${"%.1f".format(modelEuler.rollDegrees)}° " +
            "船头(宇宙)=$shipText " +
            "模型偏离窗口=${"%.1f".format(modelOffWindowDegrees)}° " +
            "天球R $skyText " +
            "不变式残差=$residualText " +
            "逃逸圈=$ringText 抓握=${if (navAnchorDrag.grabbed) "抓住" else "松开"} " +
            navTargetStatusText()
    }

    /**
     * 目标标记的读数（`nav status` 第一行的末尾）。
     *
     * 模拟器截图拿不到空间层（KB C20），所以"光点画在哪、箭头在第几档"在无真机期间
     * 只能靠读数：这里报**光点数 / 距离档 / 每支箭头的档位与方位**，
     * 与 `NavSphereRig` 用的是同一份 [lastNavTargetBadges]（不是另算一遍）。
     */
    private fun navTargetStatusText(): String {
        val visible = navSphereSettings.targetVisibleHalfAngleLabel()
        val preview = if (navSphereSettings.targetVisiblePreviewActive) "（预览中）" else ""
        if (lastNavTargetMarkers.isEmpty()) return "目标=无 可见范围=$visible$preview"
        val dots = lastNavTargetMarkers.joinToString("、") { marker ->
            "${marker.name}@${navTargetDotLevel(marker.distanceLightYears)}档"
        }
        val arrows =
            if (lastNavTargetBadges.isEmpty()) {
                "无（都在可见区内或没有目标）"
            } else {
                lastNavTargetBadges.joinToString("、") { badge ->
                    "${badge.name}[${badge.level}档 φ=${"%.0f".format(badge.azimuthDegrees)}° " +
                        "θ=${"%.1f".format(badge.offAngleDegrees)}° 权重=${"%.1f".format(badge.totalWeight)}]"
                }
            }
        return "目标光点=$dots 箭头=$arrows 可见范围=$visible$preview"
    }

    /**
     * 四元数代表的旋转角（度）：`2·acos(|w|)`，范围 `[0, 180]`。
     *
     * 用绝对值是因为 `q` 与 `−q` 是同一个姿态，不做这一步会出现"转了 360°"的假读数。
     */
    private fun skyRotationTurnDegrees(rotation: FlightQuat): Float {
        val radians = 2f * kotlin.math.acos(rotation.w.coerceIn(-1f, 1f))
        return (radians * 180.0 / Math.PI).toFloat()
    }

    /**
     * 不变式 I1 的残差：`max |R − Δ·A⁻¹|`（逐分量）。
     *
     * 这是"两份姿态没有脱钩"的唯一 O(1) 读数，写进 `nav status` 与每秒一行的
     * `FLIGHT-INPUT` 日志。正常恒为 0（同一个由 `R` 与 `Δ` 算出来的 `A`）；
     * 出现非零说明有人绕过了 [FlightState.withShipAttitude] / `withModelAttitude` 直接写字段。
     */
    private fun invariantResidual(state: FlightState): Float {
        val expected = state.modelAttitude * state.shipAttitude.conjugate()
        return maxOf(
            kotlin.math.abs(state.skyRotation.x - expected.x),
            kotlin.math.abs(state.skyRotation.y - expected.y),
            kotlin.math.abs(state.skyRotation.z - expected.z),
            kotlin.math.abs(state.skyRotation.w - expected.w),
        )
    }

    /**
     * 窗外侧镜像的 ECS 读数（`nav status` 的第二行）。
     *
     * 模拟器截图不含空间层（KB C20），所以"透过舷窗能不能看见"在无真机期间
     * 只能验到**实体被正确写入**这一层：有窗、局部位置随标定物变、缩放等于半径、可见性跟随。
     * 视觉结论由负责人实机确认。
     *
     * 2026-11-04 补：加上"准星↔窗心"的角距。A/B 截图要成立，准星必须真的落在窗口里，
     * 而这个角距是**唯一**能在没有画面的情况下判断"它是不是落进去了"的量。
     */
    private fun navPortalStatusLine(): String {
        val base = "NAV 窗外侧 · ${navSpherePortalLayer?.debugReadout() ?: "未建立"}"
        val center = scene?.viewportSnapshot()?.values?.firstOrNull()?.centerM ?: return base
        val anchor = navAnchorPositionM ?: return base
        val eye = eyePositionM
        val radius = navSphereSettings.radiusM
        // 准星在**房间里**的位置由 `Δ` 决定（`Δ·(−Z)`），不是天球船头 `A·(−Z)`：
        // 用 `A` 的话，只要天球与房间不同向（开局就差约 150°），这个角距就永远不接近 0，
        // 而它正是"准星是否落进窗心"的唯一无画面判据。
        val heading = flight?.state?.value?.headingInRoom() ?: Vec3.FORWARD
        val reticleWorld = anchor + heading * radius
        val windowM = Vec3(center.x.toFloat(), center.y.toFloat(), center.z.toFloat())
        val offAngle =
            NavSphereGeometry.angleBetweenDegrees(
                (reticleWorld - eye).normalized(),
                (windowM - eye).normalized(),
            )
        return base + " · 准星↔窗心=${"%.1f".format(offAngle)}° 眼到窗=${"%.2f".format(eye.distanceTo(windowM))} m"
    }

    /**
     * 每帧推进 HUD：摆位（每帧）+ 重画内容（4 Hz）+ 指向（每帧）+ 边缘箭头（每帧）。
     *
     * ## 为什么内容与姿态两个频率
     *
     * 每块面板重画都要 `TextureResource.create` 一张 640×288 的位图；60 Hz 重画四块
     * 就是每秒 240 次贴图注册（显存池会被打满，KB C30）。文字内容 4 Hz 已经比人眼读得动
     * 的速度快，姿态却必须每帧跟 —— 否则平移时面板会一格一格地跳。
     *
     * ## 顺序为什么是"摆位 → 重画 → 指向"
     *
     * 指向判定必须用**本帧已经写进实体**的姿态（`hudPanelPoses`），否则判的是"上一帧的
     * 面板位置"，玩家快速平移时会点空；重画只影响文字内容，与命中几何无关。
     *
     * @param session 飞行会话（读锁定目标 / 干扰 / 星体表）
     * @param state 当前飞行状态（读姿态，用于把目标方向换算到 Stage）
     * @param deltaSeconds 距上一帧的秒数（阻尼用）
     */
    private fun updateHud(session: FlightSession, state: FlightState, deltaSeconds: Float) {
        val viewer = currentViewerPose()
        val planetRows = hudPlanetRowsCached(session)
        hudContents.putAll(hudDeckContents(HudSnapshot.of(telemetry, hudExtrasOf(session, planetRows))))
        applyHudPlacement(viewer, deltaSeconds)
        redrawHudIfDue()
        advanceHudPointer(session, viewer)
        publishNavigationState(session)
    }

    /**
     * 把当前姿态 / 可见性写到实体上。
     *
     * 三种状态：展开（四块面板 + 球）、收起（只剩四条门框竖线 + 中央那个 3° 图标）、
     * 整块隐藏（都不画）。姿态每帧都写，隐藏时也写 —— 展开的那一刻才写的话，
     * 面板会先出现在旧位置上再飞过来。
     *
     * ## 开合动画在这里落地
     *
     * [hudPortal] 给出本帧的**露出比例**：面板四边形按它变窄、靠外边缘贴住竖线，
     * 贴图窗口同步收窄（`hudPanelCrop`）—— 于是内容是"平移出画"，不是被压扁。
     * 竖线的亮度、伸出时的方形光效也都在这里写。
     *
     * ## 为什么四块各自阻尼而不是整组一起
     *
     * 整组一起阻尼时，玩家转头让四块同时"追"眼睛；各自的姿态是同一个锚点算出来的，
     * 一起阻尼与各自阻尼在数学上等价，但各自持有 `previous` 就不必为一个 `null` 首帧
     * 写特例 —— 哪块先建出来就先动。
     *
     * @param viewer 本帧观察者位姿
     * @param deltaSeconds 距上一帧的秒数（阻尼用）
     */
    private fun applyHudPlacement(viewer: HudViewerPose, deltaSeconds: Float) {
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        hudPortal.advance(nowSeconds)
        // 整块隐藏（`hud hide`）不走动画：玩家要的是"立刻看不到 HUD"，不是"看它收进去"
        val reveal = if (hudPanelHidden) 0f else hudPortal.revealFraction(nowSeconds)
        // 光效必须由 `hudPortal.glowSquares()` 给（它按阶段过滤），不能由 reveal 推：
        // 收起过程中 reveal 也在变，用 reveal 推就会以为"收起也有光效"
        val glowSquares =
            if (hudPanelHidden) {
                emptyList()
            } else {
                hudPortal.glowSquares(nowSeconds, widthM, heightM)
            }
        logHudPortalPhaseIfChanged(reveal, glowSquares.size)
        logHudGlowSquaresIfStarted(glowSquares)
        applyHudCropWindow(reveal, widthM)
        val panelsVisible = !hudPanelHidden && reveal > HUD_PORTAL_MIN_VISIBLE_REVEAL
        HudPanelSlot.entries.forEach { slot ->
            val panel = hudPanels[slot] ?: return@forEach
            val target =
                hudDeckSlotPose(
                    eyeM = viewer.eyeM,
                    slot = slot,
                    deckAzimuthDegrees = hudDeckAzimuthDegrees,
                    elevationOffsetDegrees = hudDeckElevationOffsetDegrees,
                )
            val pose =
                followHudPanelPose(
                    previous = hudPanelPoses[slot],
                    target = target,
                    deltaSeconds = deltaSeconds,
                )
            hudPanelPoses[slot] = pose
            val crop = hudPanelCrop(reveal, slot.side, widthM)
            panel.applyPose(pose, crop.widthM, heightM, offsetAlongRightM = crop.centerOffsetM)
            panel.setVisible(panelsVisible)
        }

        val hubSide = HudDeckSpec.hubDiameterMeters()
        // 球的位置（2026-11-04 用户拍板）：未抓取 = 整组中间偏下（定位核心）；
        // 抓取中 = 指针方向（跟手走，整组只取方位角）；松手后靠位姿阻尼自然滑回去
        val hubPlacement =
            hudHubPlacementDegrees(
                grabbed = hudHubGrab.grabbed,
                pointerAzimuthDegrees = hudPointerAzimuthDegreesLast,
                pointerElevationDegrees = hudPointerElevationDegreesLast,
                deckAzimuthDegrees = hudDeckAzimuthDegrees,
                elevationLimitDegrees = HUD_HUB_DRAG_ELEVATION_LIMIT_DEGREES,
            )
        val hubPose =
            followHudPanelPose(
                previous = hudHubPose,
                target =
                    hudDeckHubPose(
                        viewer.eyeM,
                        hubPlacement.azimuthDegrees,
                        hubPlacement.elevationDegrees,
                    ),
                deltaSeconds = deltaSeconds,
            )
        hudHubPose = hubPose
        hudHub?.let { hub ->
            hub.applyPose(hubPose, hubSide, hubSide)
            // 球与面板同显同隐，而且要等面板**完全伸出**才出现：滑到一半就浮出一个可拖的把手，
            // 玩家会以为"整组已经就位了"。收起后由图标接手，留着球会让人以为还能拖
            hub.setVisible(!hudPanelHidden && hudPanelExpanded && reveal >= 1f)
        }

        applyHudPortalDecor(nowSeconds, widthM, heightM, glowSquares)

        val iconWanted = !hudPanelHidden && !hudPanelExpanded && reveal <= HUD_PORTAL_MIN_VISIBLE_REVEAL
        if (!iconWanted) {
            hudIcon?.setVisible(false)
            return
        }
        val content = content ?: return
        val icon = ensureHudIcon(content) ?: return
        if (!hudIconUploaded) {
            // 图标内容恒定：上传一次就够，收起 / 展开不必重画
            hudIconUploaded = icon.upload(hudIconRasterizer.renderCollapsedIcon())
        }
        val side = HudPanelSpec.collapsedIconMeters()
        icon.applyPose(hubPose, side, side)
        icon.setVisible(true)
    }

    /**
     * 方形光效从"没有"变成"有"时打一条日志。
     *
     * 光效只在伸出的 0.26 s 里存在（且每块自己的寿命只有 0.55 个露出进程），
     * `hud status` 单次调用 0.8–1.4 s 抓不到、空间层截图也拿不到（KB C20）。
     * 只有主动打一条，"光效真的被建出来并挂到场景里"这件事才有设备侧证据。
     *
     * @param squares 本帧的方形光效列表（空 = 这一帧不画）
     */
    private fun logHudGlowSquaresIfStarted(squares: List<HudPortalGlowSquare>) {
        val started = squares.isNotEmpty() && !hudPortalGlowWasVisible
        hudPortalGlowWasVisible = squares.isNotEmpty()
        if (!started) return
        val first = squares.first()
        Log.i(
            TAG_EDITOR_HOST,
            "HUD 光效: 伸出中 %d 块/面板（沿 %d 条竖线，首块 %.2f cm，距竖线 %.2f cm）"
                .format(
                    squares.size,
                    HudPanelSlot.entries.size,
                    first.sizeM * 100f,
                    first.travelM * 100f,
                ),
        )
    }

    /**
     * 开合阶段变化时打一条日志（模拟器上"动画播完了没有"的唯一证据）。
     *
     * 模拟器截图拿不到空间层（KB C20），而 `hud status` 单次调用有 0.8–1.4 s 开销，
     * 比 0.22 s 的收起窗口长得多 —— 只有阶段切换那一刻主动打一条，才判得出"真的走完了"。
     *
     * @param reveal 本帧的面板露出比例（0..1）
     * @param glowSquareCount 本帧每块面板的方形光效块数（0 = 不画光效）
     */
    private fun logHudPortalPhaseIfChanged(reveal: Float, glowSquareCount: Int) {
        val phase = hudPortal.phase
        if (phase == hudPortalLastPhase) return
        Log.i(
            TAG_EDITOR_HOST,
            "HUD 开合: ${hudPortalLastPhase.name} → ${phase.name}（露出 %.2f · 光效 %d 块/面板）"
                .format(reveal, glowSquareCount),
        )
        hudPortalLastPhase = phase
    }

    /**
     * 把"露出比例"写成两张网格的 UV 窗口（左 / 右各一次，同值不重建）。
     *
     * 同侧两块面板共用一段窗口，所以一帧最多两次 `replaceWithMeshModel`（4 个顶点）。
     * 展开态 / 收起态窗口不变，因此**稳态下这两行不产生任何 GPU 操作**。
     *
     * @param reveal 面板露出比例（0..1）
     * @param widthM 面板完整宽度（米）
     */
    private fun applyHudCropWindow(reveal: Float, widthM: Float) {
        val meshes = hudCropMesh ?: return
        HudDeckSide.entries.forEach { side ->
            val crop = hudPanelCrop(reveal, side, widthM)
            meshes.applyWindow(side, crop.u0, crop.u1)
        }
    }

    /**
     * 摆四条门框竖线与伸出时的方形光效。
     *
     * 竖线**两种状态都可见**：展开时是亮黄的门框，收起后变灰（`hudEdgeLineRgb` 把色相也去掉，
     * 只压亮度会看起来"还在发光只是暗了"）。光效只在伸出时存在，收起时直接隐藏 ——
     * "面板收进异空间，光效也在异空间"是用户给的观感设定，不需要淡出。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param widthM 面板完整宽度（米）
     * @param heightM 面板完整高度（米）
     * @param squares 本帧每块面板的方形光效（已按阶段过滤；收起时为空）
     */
    private fun applyHudPortalDecor(
        nowSeconds: Double,
        widthM: Float,
        heightM: Float,
        squares: List<HudPortalGlowSquare>,
    ) {
        val lineRgb = hudEdgeLineRgb(hudPortal.lineBrightness(nowSeconds))
        val lineWidthM = edgeLineWidthMeters()
        val lineHeightM = edgeLineHeightMeters()
        HudPanelSlot.entries.forEach { slot ->
            val pose = hudPanelPoses[slot]
            val line = hudEdgeLines[slot]
            val glowQuads = hudPortalGlows[slot]
            if (pose == null) {
                line?.setVisible(false)
                glowQuads?.forEach { it.setVisible(false) }
                return@forEach
            }
            val linePose = hudDeckEdgeLinePose(pose, slot.side, widthM)
            line?.applyPose(linePose, lineWidthM, lineHeightM)
            line?.setColor(lineRgb)
            line?.setVisible(!hudPanelHidden)
            if (glowQuads == null) return@forEach
            // 光效从竖线往面板内侧走：左槽位往右、右槽位往左，与面板伸出的方向一致
            val inwardSign = -slot.side.azimuthSign
            val rightAxis = pose.rightAxis()
            glowQuads.forEachIndexed { index, quad ->
                val square = squares.getOrNull(index)
                if (square == null) {
                    quad.setVisible(false)
                    return@forEachIndexed
                }
                val center =
                    linePose.centerM +
                        rightAxis * (inwardSign * square.travelM) +
                        pose.upAxis * square.alongLineM
                quad.applyPose(
                    pose = HudPanelPose(centerM = center, toEye = pose.toEye, upAxis = pose.upAxis),
                    widthM = square.sizeM,
                    heightM = square.sizeM,
                )
                quad.setColor(hudPortalGlowRgb(square.brightness))
                quad.setVisible(!hudPanelHidden)
            }
        }
    }


    /**
     * 按节流间隔重画四块面板内容（内容没变的那块不上传）。
     *
     * 贴图注册是这条链路上唯一真正贵的操作。上传失败时 `upload` 保留上一帧贴图，
     * 那块面板停在旧读数而不是变白 —— 四块各自独立，一块失败不影响其余三块。
     */
    private fun redrawHudIfDue() {
        if (hudPanelHidden || !hudPanelExpanded) return
        val now = System.nanoTime()
        if (lastHudDrawNanos != 0L && now - lastHudDrawNanos < HUD_PANEL_REDRAW_INTERVAL_NANOS) return
        lastHudDrawNanos = now
        if (!hudHubUploaded) {
            hudHub?.let { hub -> hudHubUploaded = hub.upload(hudDeckRasterizer.renderHubBall()) }
        }
        HudPanelSlot.entries.forEach { slot ->
            val panel = hudPanels[slot] ?: return@forEach
            val content = hudContents[slot] ?: return@forEach
            if (content == hudUploadedContents[slot]) return@forEach
            if (panel.upload(hudDeckRasterizer.render(content))) {
                hudUploadedContents[slot] = content
            }
        }
    }

    /**
     * 推进"指向链路"：**注视与手柄射线走同一条路**，谁有数据用谁。
     *
     * | 状态 | 判定 |
     * | --- | --- |
     * | 收起 | 指向中央 3° 图标 **或某块面板的空位**（停 0.4 s 或扣扳机）→ 展开；光标贴在图标 / 门框竖线上 |
     * | 展开 | 指向 → 命中球 / 面板行 → 拖球转整组、行星行停 0.6 s 锁定、四块都不看 3 s 收起 |
     *
     * 手柄射线优先于注视：真机上玩家抬起手柄就是要用手柄，注视只是"没手柄时"的降级。
     * 模拟器会给右手柄一个**静态占位位姿**（KB C37），所以这条分支在模拟器上也会走，
     * 只是射线方向永远是同一个方位（≈ +38° / −12°）—— 验证注视链路要用 `hud pointer gaze`。
     *
     * @param session 飞行会话（锁定目标用）
     * @param viewer 本帧观察者位姿
     */
    private fun advanceHudPointer(session: FlightSession, viewer: HudViewerPose) {
        if (hudPanelHidden) {
            resetHudGaze()
            return
        }
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        val controllerRay = controllerRayOf()
        hudPointerFromController = controllerRay != null
        val pointer = controllerRay ?: HudPointer(originM = viewer.eyeM, direction = viewer.forward)

        if (!hudPanelExpanded) {
            advanceCollapsedHudPointer(nowSeconds, viewer, controllerRay, pointer)
            return
        }
        hudIconDwell.reset()

        val hit =
            if (hudPointerSource == HudPointerSource.CONTROLLER && controllerRay == null) {
                null
            } else {
                hudDeckPick(
                    pointer = pointer,
                    deckAzimuthDegrees = hudDeckAzimuthDegrees,
                    anchorM = viewer.eyeM,
                    elevationOffsetDegrees = hudDeckElevationOffsetDegrees,
                )
            }
        hudGazeHit = hit
        hudGazePoint = (hit as? HudDeckHit.Panel)?.point
        hudPointerAzimuthDegreesLast = hudPointerAzimuthDegrees(pointer)
        hudPointerElevationDegreesLast = hudPointerElevationDegrees(pointer)

        // 扳机每帧**无条件**取走（读后清）：
        // 抓球期间它表示"把手放下"，其余时候才表示"锁行星"（BUG-0022）
        val triggerClicked = hudControllerRay.consumeTriggerClick()
        val releasedByTrigger = triggerClicked && hudHubGrab.grabbed
        // 只有这个输入源真的派发过握持事件，才把"没按住"当成放手信号（模拟器从不派发）。
        // 标定物抓着时握持键归导航球：同一颗键不能同时拖两颗球（抓握互斥）
        val gripHeld =
            hudControllerRay.gripSignalSeen() && hudControllerRay.gripHeld() && !navAnchorDrag.grabbed
        val wasGrabbed = hudHubGrab.grabbed
        val wasHeldByGrip = hudHubGrab.heldByGrip

        val rotated =
            hudHubGrab.update(
                hit = hit,
                pointerAzimuthDegrees = hudPointerAzimuthDegreesLast,
                currentDeckAzimuthDegrees = hudDeckAzimuthDegrees,
                nowSeconds = nowSeconds,
                gripHeld = gripHeld,
                releaseRequested = releasedByTrigger,
            )
        // 抓取会话的两条边沿各打一条：抓取是"整组方位"唯一的产品写入口，
        // 出问题时（面板跑到身后）必须能从日志看出"谁在什么时候抓的、怎么放的"
        if (!wasGrabbed && hudHubGrab.grabbed) {
            Log.i(
                TAG_EDITOR_HOST,
                "HUD 抓住（${if (gripHeld) "按住握持" else "指向球 0.3 s"}）· ${hudStatusLine()}",
            )
        }
        if (wasGrabbed && !hudHubGrab.grabbed) {
            // 抓球期间自动收起被跳过 ⇒ 松手那一帧所有槽位都已过期，会"松手就收起"。
            // 松手时重新起算，玩家才有正常的 3 s 回滞（BUG-0023）
            markDeckSeen()
            val reason =
                when {
                    releasedByTrigger -> "扣扳机"
                    wasHeldByGrip && !gripHeld -> "松开握持"
                    else -> "指着面板"
                }
            Log.i(TAG_EDITOR_HOST, "HUD 松手（$reason）· ${hudStatusLine()}")
        }
        if (rotated != null) {
            // 1° 以内的抖动不写：否则整组一直追一个几乎不变的目标，看起来像在微颤
            if (abs(wrapDegrees(rotated - hudDeckAzimuthDegrees)) >= HUD_AZIMUTH_DEAD_ZONE_DEGREES) {
                hudDeckAzimuthDegrees = rotated
            }
        }

        // 抓住球期间不计自动收起：玩家正在调整整组，界面不该自己消失
        if (!hudHubGrab.grabbed) {
            val lookedAt = (hit as? HudDeckHit.Panel)?.slot
            if (lookedAt != null) hudExpiredSlots.remove(lookedAt)
            // 指着中央球 = 正在操作整组的把手，不算"离开面板"。
            // 不这么写会死循环：盯着球 3 s → 收起 → 图标就长在球的位置 → 0.4 s 又展开，
            // 面板每隔 3.4 s 闪一次（2026-11-04 模拟器实测）。
            if (hit == HudDeckHit.Hub) {
                markDeckSeen()
            } else {
                val expired = hudAutoCollapse.update(lookedAt, nowSeconds)
                if (expired.isNotEmpty()) {
                    hudExpiredSlots.addAll(expired)
                    if (hudExpiredSlots.size >= HudPanelSlot.entries.size) {
                        setHudExpanded(false, "视线离开 ${"%.0f".format(HUD_AUTOCOLLAPSE_SECONDS)} s")
                        return
                    }
                }
            }
            val lockTargetId =
                (hit as? HudDeckHit.Panel)?.let { panelHit ->
                    hudContents[panelHit.slot]?.let { content -> hudDeckLockTargetAt(content, panelHit.point) }
                }
            // 手柄扣扳机 = "不用等停留，现在就锁"；本帧刚用它松手时不再当成点击（BUG-0022）
            if (triggerClicked && !releasedByTrigger) {
                val click = hudDeckClickAction(expanded = true, hit = hit, lockTargetId = lockTargetId)
                if (click is HudDeckClick.LockTarget) {
                    lockHudPlanet(session, click.targetId)
                }
            }
            hudRowDwell.update(lockTargetId, nowSeconds)?.let { targetId -> lockHudPlanet(session, targetId) }
        }
        applyHudCursor(viewer, pointer, fromController = controllerRay != null)
    }

    /**
     * 收起态的指向：只认中央图标，看不见面板。
     *
     * ## 为什么注视与手柄取**并集**（不是谁优先）
     *
     * 收起态只有**一个**可点目标，误触的代价是"面板展开、什么也没改"。
     * 取并集意味着"看着它"和"指着它"都算数 —— 真实设备上两种习惯的玩家都不会卡住。
     * 展开态才是"手柄优先"：那时候面板会挡住视野，手柄是明确的主动意图。
     *
     * ## 为什么扳机**不问指向**也展开
     *
     * 收起态没有任何别的点击目标，扳机在这里除了"打开菜单"没有第二个含义。
     * 如果要求"必须正好指到 3° 的图标"，手柄位姿不准时（模拟器恒为静态占位，KB C37）
     * 面板就变成打不开的死路 —— 这正是 BUG-0021 的现象。宁可宽松：扣扳机就展开，
     * 日志里区分"指中了图标"与"随手扣扳机"。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param viewer 本帧观察者位姿（注视来源）
     * @param controllerRay 本帧手柄射线；`null` = 拿不到（降级到注视）
     * @param pointer 本帧实际使用的指向（手柄优先）
     */
    private fun advanceCollapsedHudPointer(
        nowSeconds: Double,
        viewer: HudViewerPose,
        controllerRay: HudPointer?,
        pointer: HudPointer,
    ) {
        hudRowDwell.reset()
        hudHubGrab.reset()
        hudAutoCollapse.reset()
        hudExpiredSlots.clear()
        hudGazePoint = null
        // 图标贴在球的（阻尼后）位置：用目标姿态会在"刚收起的那几帧"把光标画到旧位置
        val iconPose = hudHubPose ?: hudDeckHubPose(viewer.eyeM, hudDeckAzimuthDegrees)
        val hit = collapsedDeckHit(iconPose, viewer, pointer)
        hudGazeHit = hit
        if (hudIconDwell.update(hit != null, nowSeconds)) {
            setHudExpanded(true, if (hit is HudDeckHit.CollapsedPanel) "视线移向面板区域" else "指向图标")
            return
        }
        if (hudControllerRay.consumeTriggerClick()) {
            val click = hudDeckClickAction(expanded = false, hit = hit, lockTargetId = null)
            setHudExpanded(
                true,
                when {
                    hit is HudDeckHit.CollapsedPanel -> "手柄点击面板区域"
                    click is HudDeckClick.Expand -> "手柄点击图标"
                    else -> "手柄点击（收起态任意位置）"
                },
            )
            return
        }
        applyHudCursor(viewer, pointer, fromController = controllerRay != null)
    }

    /**
     * 收起态"这条指向打到了什么"：中央图标，或某块面板**本该在**的那块空处。
     *
     * ## 为什么收起态现在有两个入口
     *
     * 收起后面板整块没入外侧竖线（见 [HudDeckPortal]），那块空处就是"面板的位置"。
     * 用户 2026-11-04 要求"视线移向虚拟面板区域时，竖线先亮起、面板再滑出来"，
     * 所以"看着原来那块面板的地方"必须能展开 —— 但它不能是图标那条判定的副本，
     * 于是用 [HudDeckHit.CollapsedPanel] 这个独立的命中值表达（`Icon` 仍是中央图标）。
     *
     * `hud pointer` 调试开关照旧生效：
     * - `AUTO`：手柄射线与注视**取并集**，任一命中都算；
     * - `GAZE`：只认注视（模拟器验注视链路用）；
     * - `CONTROLLER`：只认手柄（模拟真机、验"仅手柄也能开面板"）。
     *
     * @param iconPose 图标当前姿态
     * @param viewer 观察者位姿
     * @param pointer 手柄优先的指向（没有手柄数据时它就是注视）
     * @return [HudDeckHit.Icon] / [HudDeckHit.CollapsedPanel] / `null`
     */
    private fun collapsedDeckHit(
        iconPose: HudPanelPose,
        viewer: HudViewerPose,
        pointer: HudPointer,
    ): HudDeckHit? {
        val gazePointer = HudPointer(originM = viewer.eyeM, direction = viewer.forward)
        // AUTO 下降级时 `pointer` 本来就等于注视，所以这一条同时覆盖"没有手柄"的传统路径
        val byPointer = collapsedHitOf(pointer, iconPose, viewer)
        if (hudPointerSource == HudPointerSource.CONTROLLER) return byPointer
        if (hudPointerSource == HudPointerSource.GAZE) {
            return collapsedHitOf(gazePointer, iconPose, viewer)
        }
        if (byPointer != null) return byPointer
        return collapsedHitOf(gazePointer, iconPose, viewer)
    }

    /**
     * 一条指向在收起态下的命中：先判中央图标（3° 容差），再判四块面板的空位。
     *
     * 顺序有讲究：图标贴在球的位置，与四个槽位几何上不重叠，但**先判图标**能保证
     * "看着菜单按钮"永远是同一个语义，不会被将来调大面板容差吞掉。
     *
     * @param pointer 指向
     * @param iconPose 图标姿态
     * @param viewer 观察者位姿（面板空位的摆放锚点就是眼睛）
     */
    private fun collapsedHitOf(
        pointer: HudPointer,
        iconPose: HudPanelPose,
        viewer: HudViewerPose,
    ): HudDeckHit? {
        if (hudCollapsedIconHit(iconPose, pointer)) return HudDeckHit.Icon
        val deckHit =
            hudDeckPick(
                pointer = pointer,
                deckAzimuthDegrees = hudDeckAzimuthDegrees,
                anchorM = viewer.eyeM,
                elevationOffsetDegrees = hudDeckElevationOffsetDegrees,
            )
        val panelHit = deckHit as? HudDeckHit.Panel ?: return null
        return HudDeckHit.CollapsedPanel(panelHit.slot)
    }

    /**
     * 本帧的手柄射线（受 `hud pointer` 调试开关控制）。
     *
     * 顺序：强制注视 → 调试注入 → 真实手柄。注入的射线从**眼睛**出发（只验命中链路，
     * 不模拟"手在胸前"的视差），所以它的光标会落在真正的命中点上。
     *
     * @return 射线；`null` = 强制注视、或平台没给位姿
     */
    private fun controllerRayOf(): HudPointer? {
        if (hudPointerSource == HudPointerSource.GAZE) return null
        val debugAzimuth = hudDebugRayAzimuthDegrees
        if (debugAzimuth != null) {
            val azimuth = Math.toRadians(debugAzimuth.toDouble())
            val elevation = Math.toRadians(hudDebugRayElevationDegrees.toDouble())
            val horizontal =
                (Vec3.FORWARD * cos(azimuth).toFloat() + Vec3.RIGHT * sin(azimuth).toFloat()).normalized()
            val direction =
                (horizontal * cos(elevation).toFloat() + Vec3.UP * sin(elevation).toFloat()).normalized()
            return HudPointer(originM = currentViewerPose().eyeM, direction = direction)
        }
        return hudControllerRay.currentRay()
    }

    /**
     * 把指向光标摆到本帧的落点上（只有手柄射线才画）。
     *
     * 为什么只有手柄画：注视光标会跟着头一直抖，看起来像准星乱飞；而且头朝向本身
     * 就是"看向哪"的反馈，不需要额外标记。手柄是**离身**的指向，没有光标就无从判断。
     *
     * @param viewer 本帧观察者位姿（取眼睛位置）
     * @param pointer 本帧指向
     * @param fromController 本帧指向是否来自手柄
     */
    private fun applyHudCursor(viewer: HudViewerPose, pointer: HudPointer, fromController: Boolean) {
        if (!fromController || hudPanelHidden) {
            hudCursorDistanceM = null
            hudCursorOnTarget = false
            hudCursor?.setVisible(false)
            return
        }
        val sceneContent = content ?: return
        val cursor = ensureHudCursor(sceneContent) ?: return
        if (!hudCursorUploaded) {
            hudCursorUploaded = cursor.upload(hudDeckRasterizer.renderPointerDot())
        }
        val placement = hudCursorPlacement(pointer, viewer.eyeM, hudCursorAnchorM())
        if (placement == null) {
            hudCursorDistanceM = null
            hudCursorOnTarget = false
            cursor.setVisible(false)
            return
        }
        cursor.applyPose(placement.pose, placement.sizeM, placement.sizeM)
        cursor.setVisible(true)
        hudCursorDistanceM = (placement.pose.centerM - viewer.eyeM).length()
        hudCursorOnTarget = placement.onTarget
    }

    /**
     * 光标该贴在哪个世界点上。
     *
     * @return 命中点；没命中 / 拿不到对应姿态时 `null`（光标改走"固定深度"的兜底位置）
     */
    private fun hudCursorAnchorM(): Vec3? =
        when (val hit = hudGazeHit) {
            null -> null
            HudDeckHit.Icon, HudDeckHit.Hub -> hudHubPose?.centerM
            is HudDeckHit.CollapsedPanel -> {
                // 收起态指着"面板原来在的地方"：光标贴在**门框竖线**上，
                // 告诉玩家"你指的就是这条线"（它马上会亮起来把面板吐出来）
                hudPanelPoses[hit.slot]?.let { pose ->
                    hudDeckEdgeLinePose(pose, hit.slot.side, HudDeckSpec.panelWidthMeters()).centerM
                }
            }
            is HudDeckHit.Panel -> {
                val pose = hudPanelPoses[hit.slot]
                if (pose == null) {
                    null
                } else {
                    hudPanelPointM(
                        pose = pose,
                        point = hit.point,
                        widthM = HudDeckSpec.panelWidthMeters(),
                        heightM = HudDeckSpec.panelHeightMeters(),
                    )
                }
            }
        }

    /**
     * 取指向光标实体（必要时补建；幂等）。
     *
     * 与图标一样按需创建：大多数玩家用注视，没手柄的会话不该白挂一份渲染资源。
     * 尺寸先按兜底深度给，真正的尺寸每帧由 `hudCursorPlacement` 写入。
     *
     * @param sceneContent 场景内容容器
     * @return 光标句柄；网格 / 材质建不出来时 `null`（没有光标，业务判定不受影响）
     */
    private fun ensureHudCursor(sceneContent: SpatialViewContent): HudPanelEntity? {
        hudCursor?.let { return it }
        val side = HudDeckSpec.cursorSizeMeters(HudDeckSpec.CURSOR_MISS_DISTANCE_M)
        val created = HudPanelEntity.create(sceneContent, HUD_CURSOR_ENTITY_NAME, side, side) ?: return null
        created.setVisible(false)
        hudCursor = created
        return created
    }

    /**
     * 指向锁定一颗行星（与平板导航页走**同一条**入口，所以相位守卫只有一份）。
     *
     * @param session 飞行会话
     * @param targetId 目标 id（来自面板行；找不到就什么都不做 —— 换系统时行会先于表更新一帧）
     */
    private fun lockHudPlanet(session: FlightSession, targetId: String) {
        val target = session.systemBodyList().firstOrNull { it.id == targetId } ?: return
        Log.i(TAG_EDITOR_HOST, "HUD: 指向锁定 → ${lockNavigationTarget(target)}")
    }

    /** 清空指向链路的状态（隐藏 / 收起 / 换场景时调；不调的话旧计时会跨状态生效）。 */
    private fun resetHudGaze() {
        hudGazeHit = null
        hudGazePoint = null
        hudRowDwell.reset()
        hudIconDwell.reset()
        hudHubGrab.reset()
        hudAutoCollapse.reset()
        hudExpiredSlots.clear()
        // 光标也是"指向"的一部分：整块隐藏后它不该继续飘在房间里
        hudCursorDistanceM = null
        hudCursorOnTarget = false
        hudCursor?.setVisible(false)
    }

    /**
     * 把"本系星体表 / 锁定目标 / 所在系统"发布成 Compose 状态（导航页订阅）。
     *
     * 每帧写同值不会触发重组（`mutableStateOf` 用结构相等判定），
     * 所以这里不必自己节流；真正变化的只有抵达新系统与锁定 / 解锁的那一刻。
     */
    private fun publishNavigationState(session: FlightSession) {
        val bodies = session.systemBodyList()
        if (bodies !== navigationBodies) navigationBodies = bodies
        val locked = session.warpTarget()
        if (locked != navigationLockedTarget) navigationLockedTarget = locked
        val label = arrivedSystem?.centerLabel
        if (label != navigationSystemLabel) navigationSystemLabel = label
    }

    /**
     * 整块显示 / 隐藏面板（`hud show|hide`）。
     *
     * `show` **一律回到展开态**：玩家敲 `hud show` 的意图是"我要读面板"，
     * 而不是"我要一个图标"。收起态由 [setHudExpanded] 负责。
     *
     * @param visible `true` = 展开并显示
     */
    private fun setHudPanelVisible(visible: Boolean): String {
        hudPanelHidden = !visible
        if (visible) {
            hudPanelExpanded = true
            // `show` 不走开合动画：指令的语义是"立刻给我看读数"，不是"播一段伸出"
            hudPortal.snapShown(System.nanoTime() * NANOS_TO_SECONDS)
            markDeckSeen()
        } else {
            hudPortal.snapHidden(System.nanoTime() * NANOS_TO_SECONDS)
        }
        applyHudPlacement(currentViewerPose(), deltaSeconds = 0f)
        resetHudGaze()
        if (hudPanelExpanded) markDeckSeen()
        val result = "${if (visible) "展开" else "隐藏"} HUD 面板 · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 展开 / 收起（收起后只剩四条门框竖线 + 中央 3° 图标）。
     *
     * ## 目标状态与动画是两件事
     *
     * `hudPanelExpanded` 立刻翻转（命中判定、光标锚点、图标可见性都按它走），
     * **画面**由 [hudPortal] 用 0.22 s / 0.26 s 滑进去 / 滑出来。两者分开的好处：
     * 收起动画播到一半时点击语义已经是"收起态"，不会出现"面板正在消失却还能锁定行星"。
     *
     * 展开时把四个槽位都标成"刚看过"：不标的话，自动收起计时会立刻按"从来没看过"
     * 判四块全超时，展开下一帧又收回去（自杀式振荡）。
     *
     * @param expanded `true` = 展开
     * @param reason 触发原因（写进日志；`null` = 由指令触发）
     */
    private fun setHudExpanded(expanded: Boolean, reason: String? = null): String {
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        // 没有"露出窗口"网格时退回无动画（否则面板会被整块压扁，比不播动画更难看）
        val animate = hudCropMesh != null
        hudPanelExpanded = expanded
        if (expanded) hudPanelHidden = false
        if (!animate) {
            if (expanded) hudPortal.snapShown(nowSeconds) else hudPortal.snapHidden(nowSeconds)
        } else {
            if (expanded) hudPortal.expand(nowSeconds) else hudPortal.collapse(nowSeconds)
        }
        applyHudPlacement(currentViewerPose(), deltaSeconds = 0f)
        resetHudGaze()
        if (expanded) markDeckSeen()
        val suffix = reason?.let { "（$it）" } ?: ""
        val result = "HUD 面板${if (expanded) "展开" else "收起（没入竖线）"}$suffix · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /** 把四个槽位都标成"刚被看过"（展开 / 首次创建时调一次，避免自动收起立刻触发）。 */
    private fun markDeckSeen() {
        hudAutoCollapse.begin(System.nanoTime() * NANOS_TO_SECONDS)
        hudExpiredSlots.clear()
    }

    /** 三态轮换：展开 → 收起为图标 → 整块隐藏 → 展开。 */
    private fun toggleHudPanel(): String =
        when {
            hudPanelHidden -> setHudPanelVisible(true)
            hudPanelExpanded -> setHudExpanded(false)
            else -> setHudExpanded(true)
        }

    /**
     * 直接设整组旋转角（`hud azimuth <度>`；握球拖动写的是同一个状态）。
     *
     * @param degrees 整组旋转角（度，相对用户拍板的默认摆位）；超界钳到 ±180°
     */
    private fun setHudAzimuth(degrees: Float): String {
        hudDeckAzimuthDegrees = wrapDegrees(degrees)
        hudHubGrab.reset()
        val result = "HUD 整组方位=${"%.0f".format(hudDeckAzimuthDegrees)}° · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 松开正在拖动的中央球（`hud release`）。
     *
     * 产品手势是扳机 / 松开握持（见 [com.spacetraveler.hud.HudDeckHubGrab]），
     * 这条指令只是让模拟器验收不必依赖任何手势：模拟器不派发握持事件、扳机也没有注入口。
     *
     * @return 一行给人看的结果（含是否真的抓着）
     */
    private fun releaseHudGrab(): String {
        val wasGrabbed = hudHubGrab.grabbed
        hudHubGrab.release()
        // 抓球期间自动收起被跳过 ⇒ 松手那一帧所有槽位都已过期，会"松手就收起"。重新起算 3 s。
        markDeckSeen()
        val result = "HUD ${if (wasGrabbed) "已松手" else "本来就没抓着"} · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 设球半径（`nav radius <米>`）。
     *
     * 走与平板设置页同一条写路径（[NavSphereSettings.setRadius]）：客户端钳位、
     * 持久化、界面读数都会跟着变 —— 验的是真链路，不是一份调试专用状态。
     *
     * @param radiusM 目标半径（米）
     */
    private fun setNavSphereRadius(radiusM: Float): String {
        val changed = navSphereSettings.setRadius(radiusM)
        val result =
            "NAV 半径${if (changed) "→" else "已是"}${navSphereSettings.radiusLabel()}" +
                "（球面线条角宽不变，位置仍以标定物为球心）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 设目标可见范围（`nav target visible <度>`，半角）。
     *
     * 走与平板设置页同一条写路径（[NavSphereSettings.setTargetVisibleHalfAngle]）：
     * 吸附、钳位、持久化、界面读数都会跟着变 —— 验的是真链路。
     *
     * @param halfAngleDegrees 目标可见半角（度）
     */
    private fun setNavTargetVisibleRange(halfAngleDegrees: Float): String {
        val changed = navSphereSettings.setTargetVisibleHalfAngle(halfAngleDegrees)
        val result =
            "NAV 目标可见范围${if (changed) "→" else "已是"}" +
                "${navSphereSettings.targetVisibleHalfAngleLabel()} · ${navTargetStatusText()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 开 / 关可见范围预览圆（`nav target preview on|off`）。
     *
     * 与拖滑块时走同一个瞬时开关（[NavSphereSettings.setTargetVisiblePreview]）：
     * 所以这里能看到的那条圆，与玩家按住滑块时看到的**是同一条**。
     *
     * @param active `true` = 显示
     */
    private fun setNavTargetPreview(active: Boolean): String {
        navSphereSettings.setTargetVisiblePreview(active)
        val result = "NAV 可见范围预览=${if (active) "开" else "关"} · ${navTargetStatusText()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 开 / 关导航球的**窗外侧镜像**（`nav portal on|off`）。
     *
     * 关掉时把已挂的实体**隐藏**（而不是只停更），因为"停更"会让它们停在上一帧的位置，
     * 看起来像幽灵。重新打开时会通过 `setWorldDecorator` 对现有窗补挂一遍。
     *
     * **2026-11-06 起产品默认不建立这层**（BUG-0047 方案 A：线材质不测深度，房间侧单一路径
     * 已能连续覆盖窗孔内外）。类与这条调试指令保留，供真机复核做 A/B。
     *
     * @param enabled `true` = 每扇舷窗的 Portal 世界里也画同一颗球
     */
    private fun setNavPortalMirror(enabled: Boolean): String {
        navPortalMirrorEnabled = enabled
        val layer = navSpherePortalLayer
            ?: return "NAV 窗外侧镜像 已停用（BUG-0047 方案 A：线条不测深度，房间侧单一路径覆盖）"
        if (enabled) {
            // 建 / 拆两个方向都要接：只接建的话，删掉一扇窗之后 mirrors 里那份引用永远留着，
            // `worldCount()` 会多报、每帧还会遍历已删除的世界（BUG-0027）
            space?.setWorldDecorator(navPortalDecorator(layer))
        } else {
            space?.setWorldDecorator(null)
            layer.render(null)
        }
        val result =
            "NAV 窗外侧镜像=${if (enabled) "开" else "关"}（已挂 ${layer.worldCount()} 扇窗）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 显示 / 隐藏飞船标定物（`nav anchor show|hide`）。
     *
     * 隐藏时顺带松开抓握并清掉调试握持覆盖：否则"隐藏"之后模型虽然看不见，
     * 拖动状态机还在跟着射线跑，重新显示时会突然出现在别处。
     *
     * @param visible `true` = 显示（且可抓）
     */
    private fun setNavAnchorVisible(visible: Boolean): String {
        navSphereSettings.setAnchorVisible(visible)
        if (!visible) {
            navAnchorGripOverride = false
            navAnchorDrag.release()
        }
        val result =
            "NAV 标定物=${if (visible) "显示（可抓）" else "隐藏（不可抓）"} · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 把标定物摆到玩家正前方（`nav anchor place [前向米]`）。
     *
     * 只改位置，不改姿态（姿态恒等于飞船姿态，见 [updateNavSphere]）。
     *
     * @param forwardM 前向距离（米）；`null` = 默认 [NAV_ANCHOR_DEFAULT_FORWARD_M]
     */
    private fun placeNavAnchorInFront(forwardM: Float?): String {
        val viewer = currentViewerPose()
        val distance = (forwardM ?: NAV_ANCHOR_DEFAULT_FORWARD_M).coerceIn(0.3f, 5f)
        val horizontal =
            Vec3(viewer.forward.x, 0f, viewer.forward.z).normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        navAnchorPositionM =
            viewer.eyeM + horizontal * distance + Vec3.UP * (-NAV_ANCHOR_DEFAULT_BELOW_EYE_M)
        val result = "NAV 标定物摆到正前方 ${"%.2f".format(distance)} m · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 直接设标定物的 Stage 坐标（`nav anchor pos <x> <y> <z>`）。
     *
     * @param xM Stage `+X`（米，右）
     * @param yM Stage `+Y`（米，上）
     * @param zM Stage `+Z`（米，后）
     */
    private fun setNavAnchorPosition(xM: Float, yM: Float, zM: Float): String {
        navAnchorPositionM = Vec3(xM, yM, zM)
        val result = "NAV 标定物位置 → ($xM, $yM, $zM) · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 设标定物（= 模型 = 飞船在房间里）的姿态（`nav anchor rot <方位°> <俯仰°> <滚转°>`）。
     *
     * 写的是 **`Δ`**（船体 → 舱室）：模型与导航球准星会转，**窗外星空不动** ——
     * 这条就是"抓握标定"的等价操作（ADR-0015 §4.6 / 不变式 I3）。
     * 想转船头看窗外，用 `turn <偏航> <俯仰> <翻滚>`（写 `R`）。
     *
     * @return 一行回执；飞行会话还没建好时说明缺什么前置
     */
    private fun setNavAnchorRotation(azimuthDegrees: Float, pitchDegrees: Float, rollDegrees: Float): String {
        val session = flight
            ?: return "NAV: 飞行会话还没建好（等房间扫描完成，或先发 `arrival`）"
        val modelAttitude =
            NavSphereGeometry.attitudeFromEulerDegrees(
                azimuthDegrees = azimuthDegrees,
                pitchDegrees = pitchDegrees,
                rollDegrees = rollDegrees,
            )
        session.setModelAttitude(modelAttitude)
        navAnchorAttitude = session.state.value.modelAttitude
        val result =
            "NAV 模型姿态(Δ) → 方位 ${"%.1f".format(azimuthDegrees)}° " +
                "俯仰 ${"%.1f".format(pitchDegrees)}° 滚转 ${"%.1f".format(rollDegrees)}°" +
                "（窗外星空不随本指令转；要转星空用 `turn`）· " +
                navStatusLine()
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 把准星对准**面积最大**舷窗的窗心（`nav aim window`）。
     *
     * 窗心取自 [PortholeScene.viewportSnapshot]，与窗内画面是同一个视口，
     * 所以"对准窗心"就等于"准星会出现在窗口正中"，不必再对窗框做点内判定。
     * 多窗时按半宽×半高取整墙风挡，避免落到观察小窗上。
     */
    private fun aimNavReticleAtWindow(): String {
        val viewport =
            largestPortholeViewport()?.second
                ?: return "NAV: 现在没有舷窗（等房间扫描建出窗，或先在平板里建一扇）"
        return aimNavReticleAt(
            Vec3(
                viewport.centerM.x.toFloat(),
                viewport.centerM.y.toFloat(),
                viewport.centerM.z.toFloat(),
            ),
        )
    }

    /**
     * 锚点机头对齐面积最大舷窗的窗外法线（`nav face window`）。
     *
     * 窗外 = `−normalAxis`（[WindowViewport.normalAxis] 朝房间内）。
     * 写 [FlightState.modelAttitude]（`Δ`），窗外星空不动。
     */
    private fun faceNavAnchorAtLargestWindow(): String {
        val session = flight ?: return "NAV: 飞行会话还没建好（等房间扫描完成，或先发 `arrival`）"
        val (windowId, viewport) =
            largestPortholeViewport()
                ?: return "NAV: 现在没有舷窗（等房间扫描建出窗，或先在平板里建一扇）"
        val outward =
            Vec3(
                (-viewport.normalAxis.x).toFloat(),
                (-viewport.normalAxis.y).toFloat(),
                (-viewport.normalAxis.z).toFloat(),
            )
        if (outward.lengthSquared() < 0.5f) {
            return "NAV: 窗=$windowId 法线退化，未改姿态"
        }
        session.setModelAttitude(FlightQuat.facing(outward.normalized()))
        navAnchorAttitude = session.state.value.modelAttitude
        val euler = NavSphereGeometry.shipEulerDegrees(session.state.value.modelAttitude)
        val nose = session.state.value.headingInRoom()
        val noseDotOutward = Vec3.dot(nose, outward.normalized())
        val result =
            "NAV 机头正对大窗 id=$windowId " +
                "半尺寸=${"%.2f".format(viewport.halfWidthM)}x${"%.2f".format(viewport.halfHeightM)} m " +
                "窗外=${outward.normalized().describe()} " +
                "机头·窗外=${"%.3f".format(noseDotOutward)} " +
                "Δ=方位 ${"%.1f".format(euler.azimuthDegrees)}° " +
                "俯仰 ${"%.1f".format(euler.pitchDegrees)}° " +
                "滚转 ${"%.1f".format(euler.rollDegrees)}° · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 当前面积最大的舷窗（半宽 × 半高）；无窗时 `null`。
     *
     * 整墙风挡通常远大于五向观察窗，用面积挑大窗不必记 id。
     */
    private fun largestPortholeViewport(): Pair<Long, WindowViewport>? {
        val snapshot = scene?.viewportSnapshot().orEmpty()
        if (snapshot.isEmpty()) return null
        return snapshot.maxByOrNull { (_, viewport) ->
            viewport.halfWidthM * viewport.halfHeightM
        }?.let { it.key to it.value }
    }

    /**
     * 解出"眼睛看到准星落在 [targetM] 方向上"的船体姿态并写回飞行会话（`nav aim`）。
     *
     * ## 为什么不能直接把船头转向目标
     *
     * 准星在**球面**上（离球心 = 半径），而玩家的眼睛不在球心（球心 = 标定物，在眼下方
     * 0.28 m、前方 0.8 m）。把船头对准目标只能保证"从球心看"准星在目标方向上，
     * 从眼睛看会差一个 `|锚点−眼| / 距离` 量级的角度 —— 1 m 偏移在 4 m 外就是 14°，
     * 足够把准星推出窗框。
     *
     * 所以解的是共线条件：`anchor + R·f` 与 `eye→target` 同向。
     * 令 `d = anchor − eye`、`ŵ` = 单位目标方向，解 `|t·ŵ − d| = R`：
     * `t = (ŵ·d) + sqrt((ŵ·d)² − |d|² + R²)`（取大根 = 球面的远侧交点），
     * 再 `f = (t·ŵ − d) / R`。
     *
     * @param targetM 目标世界点（Stage 坐标，米）
     * @return 一行回执；无解时说明原因（不抛异常 —— 调试指令不该崩应用）
     */
    private fun aimNavReticleAt(targetM: Vec3): String {
        val session = flight ?: return "NAV: 飞行会话还没建好（等房间扫描完成，或先发 `arrival`）"
        val eye = eyePositionM
        val radius = navSphereSettings.radiusM
        val anchor = navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose())
        val toTarget = targetM - eye
        val distance = toTarget.length()
        if (distance < AIM_MIN_DISTANCE_M) {
            return "NAV: 目标点离眼睛只有 ${"%.2f".format(distance)} m，方向没有意义"
        }
        val unitTarget = toTarget * (1f / distance)
        val offset = anchor - eye
        val alongAxis = Vec3.dot(unitTarget, offset)
        val factor = offset.lengthSquared() - radius * radius
        val discriminant = alongAxis * alongAxis - factor
        if (discriminant < 0f) {
            // 眼睛到球心的距离大于半径 ⇒ 从眼睛看，整个球面都在某个锥里，
            // 目标方向落在这个锥外 —— 此时无论如何转都盖不住目标，如实说明
            return "NAV: 准星够不到这个方向（眼到球心 ${"%.2f".format(offset.length())} m " +
                "大于半径 ${"%.2f".format(radius)} m，需先 `nav radius` 放大）"
        }
        val reach = alongAxis + kotlin.math.sqrt(discriminant)
        val forward = (unitTarget * reach - offset).normalized()
        if (forward.lengthSquared() < 0.5f) return "NAV: 解出的船头方向退化，未改动姿态"
        // `nav aim window` 是"把准星挪到窗心" = 抓握标定的等价操作 ⇒ 只写 `Δ`。
        // 窗外星空不动（ADR-0015 §4.6），所以这条指令看到的现象是"准星扫过去、天空没事"。
        session.setModelAttitude(FlightQuat.aligning(Vec3.FORWARD, forward))
        navAnchorAttitude = session.state.value.modelAttitude
        val euler = NavSphereGeometry.shipEulerDegrees(session.state.value.modelAttitude)
        // 复核：眼睛看到的准星方向与目标方向的夹角。0.00° 才说明解对了，
        // 与"准星在房间里 = Δ·(−Z)"这条一致性一起构成这条指令的自证。
        val reticleWorld = anchor + session.state.value.headingInRoom() * radius
        val offAngle =
            NavSphereGeometry.angleBetweenDegrees(
                (reticleWorld - eye).normalized(),
                unitTarget,
            )
        val result =
            "NAV 准星对准 ${targetM.describe()} → 方位=${"%.1f".format(euler.azimuthDegrees)}° " +
                "俯仰=${"%.1f".format(euler.pitchDegrees)}° 滚转=${"%.1f".format(euler.rollDegrees)}° · " +
                "眼到准星角差=${"%.2f".format(offAngle)}° · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `porthole side` 的读数：每扇窗从哪一侧看、现在显示哪块面。
     *
     * 判据与渲染侧同源（[PortholeScene.faceSideSnapshot]），所以这条读数能直接用来
     * 确认"站到房间外之后窗面确实换成了玻璃"。
     *
     * @param normalOffsetM 假设眼位相对窗心沿法线的偏移（米，正 = 房间内）；
     *   给定时额外算"若眼睛在那里会显示哪一面"
     * @param absoluteProbeM 假设眼位的绝对坐标（Stage 米）；与 [normalOffsetM] 互斥
     */
    private fun portholeSideLine(
        normalOffsetM: Float? = null,
        absoluteProbeM: Vec3? = null,
    ): String {
        val scene = scene ?: return "舷窗：场景未就绪"
        val sides = scene.faceSideSnapshot()
        val roomSigns = scene.roomSideSnapshot()
        val presentations = scene.facePresentationLines()
        // 实际呈现类型单独取：离墙窗两侧都是玻璃，用"判定侧"猜呈现会把它误报成星空
        val faceModes = scene.faceModeSnapshot()
        val viewports = scene.viewportSnapshot()
        if (viewports.isEmpty()) return "舷窗：当前没有舷窗"
        val eye = currentEyePositionM()
        val parts =
            viewports.entries.map { (id, viewport) ->
                val center =
                    Vec3(
                        viewport.centerM.x.toFloat(),
                        viewport.centerM.y.toFloat(),
                        viewport.centerM.z.toFloat(),
                    )
                val normal =
                    Vec3(
                        viewport.normalAxis.x.toFloat(),
                        viewport.normalAxis.y.toFloat(),
                        viewport.normalAxis.z.toFloat(),
                    )
                val signedM = Vec3.dot(eye - center, normal)
                // 房间侧标定符号：墙面法线朝外时它是一，读数才不会把"房间里"说成"背面"
                val roomSign = roomSigns[id] ?: 1f
                val roomSideM = signedM * roomSign
                val fromRoom = sides[id] ?: (roomSideM >= 0f)
                // 几何侧与判定侧分开写：强制模式下两者会不一致，混成一个词会读错
                val geometrySide = if (roomSideM >= 0f) "房间侧" else "背面"
                val real =
                    "窗=$id 距窗面=${"%.2f".format(roomSideM)} m（几何=$geometrySide）" +
                        " 判定=${if (fromRoom) "房间侧" else "背面"}" +
                        " 显示=${faceModes[id] ?: "未知"}" +
                        " ${presentations.firstOrNull { it.startsWith("窗=$id ") }?.removePrefix("窗=$id ") ?: ""}"
                val probe = absoluteProbeM ?: normalOffsetM?.let { offsetM -> center + normal * offsetM }
                if (probe == null) return@map real
                // 用真实窗面位姿 + 真实消抖阈值试算：回答"站到那里会不会换成玻璃"
                val probeSideM = Vec3.dot(probe - center, normal) * roomSign
                val probeFromRoom = viewedFromRoomSide(probeSideM, previous = fromRoom)
                "$real · 假想眼位=${"%.2f".format(probeSideM)} m → " +
                    "${if (probeFromRoom == fromRoom) "不变" else "切到"}${if (probeFromRoom) "房间侧/星空" else "背面/玻璃"}"
            }
        val result =
            (scene.forcedFaceSide()?.let { forced -> "（强制=${if (forced) "房间侧" else "背面"}）" } ?: "") +
                "舷窗侧位 · " + parts.joinToString(" / ")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `porthole force` 的执行：切强制侧，并把执行后的真实状态回读一遍。
     *
     * 回读而不是回显参数：这条指令的用处是证明"背面真的摘了 Portal、窗面真的换成了玻璃"，
     * 所以回执必须带上窗数与强制侧，配合 logcat 里的 `已摘 Portal` / `视线侧=背面` 才算证据。
     *
     * @param fromRoom `true` = 房间侧；`false` = 背面；`null` = 恢复自动
     */
    private fun forcePortholeSideLine(fromRoom: Boolean?): String {
        val scene = scene ?: return "舷窗：场景未就绪"
        scene.forceFaceSide(fromRoom)
        val windows = scene.viewportSnapshot().keys
        if (windows.isEmpty()) return "舷窗：强制侧已设置，但当前没有舷窗"
        // 恢复自动时不读本帧快照：判定在 `updateFaceSide`（本帧稍后）才跑，现在读到的是旧值
        if (fromRoom == null) {
            val result = "舷窗强制 · 自动（下一帧按眼位重新判定）· 窗=${windows.joinToString(",")}"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        val presentations = scene.facePresentationLines()
        // 读实际呈现类型而不是"判定侧"：离墙窗两侧都是玻璃，用侧去猜会把玻璃说成星空
        val faceModes = scene.faceModeSnapshot()
        val parts =
            windows.map { id ->
                val shown = "窗=$id 显示=${faceModes[id] ?: "未知"}"
                val actual = presentations.firstOrNull { it.startsWith("窗=$id ") }
                if (actual == null) shown else "$shown（${actual.removePrefix("窗=$id ")}）"
            }
        val result =
            "舷窗强制 · ${if (fromRoom) "房间侧" else "背面"} · " +
                parts.joinToString(" / ") +
                (if (!fromRoom) "（logcat 判据：`眼睛在背面，Portal 已关闭`）" else "")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `render tier` 的执行：打一行活跃度读数。
     *
     * 判定在帧循环最前面跑（`cullInactiveWindows`），所以这里读到的是**本帧的结论**。
     */
    private fun renderTierStatusLine(): String {
        val scene = scene ?: return "活跃度：场景未就绪"
        val result = "活跃度 · ${scene.activityStatusText()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `render tier force <a|b|c|auto>` 的执行：写强制档并回读下一帧的判定依据。
     *
     * 强制档要等**下一帧**的 `cullInactiveWindows` 才落到呈现上，所以回执里说清这一点，
     * 不要让人以为指令执行完画面立刻变了。
     *
     * @param tier 目标档位；`null` = 恢复自动
     */
    private fun forceWindowActivityTierLine(tier: WindowActivityTier?): String {
        val scene = scene ?: return "活跃度：场景未就绪"
        scene.forceActivityTier(tier)
        val windows = scene.viewportSnapshot().keys
        val result =
            "活跃度强制 · ${tier?.name ?: "自动（按头朝向）"} · 窗=${windows.joinToString(",")}" +
                "（下一帧生效；logcat 判据：`活跃度 id=… DORMANT`）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 注入一次"眼位不可信"（`render trust drop`），或清掉尚未消费的注入标记。
     *
     * 只设标记、不改场景：真正的效果发生在下一帧 [activityPoseSample] 与
     * `cullInactiveWindows` 里。所以回执必须说清"下一帧生效"以及怎么判断，
     * 否则会有人以为指令没生效。
     *
     * @param drop `true` = 下一帧报不可信；`false` = 取消尚未消费的注入
     * @return 一行回执
     */
    private fun eyeTrustProbeLine(drop: Boolean): String {
        dropEyeTrustOnce = drop
        val result =
            if (drop) {
                "眼位注入 · 下一帧按不可信上报（分级停用一帧，随后进入 " +
                    "0.40 s 恢复防抖）· logcat 判据：`分级状态 DISTRUSTED` 与 " +
                    "`分级状态 RECOVERING`"
            } else {
                "眼位注入 · 已取消（按真实采样判档）"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 把分级渲染设置（注视分区开关 + 半角）灌进场景，**只在值真的变了时**写一次。
     *
     * 每帧调用，但正常路径是一次 Float 比较。值变化时同时清注视方向平滑器：
     * 半角一变，平滑器里那一份旧方向就成了"上一套参数的产物"，会拖一帧旧档位。
     */
    private fun applyGazePartitionIfNeeded() {
        val scene = scene ?: return
        val desired = foveationSettings.effectiveGazeHalfAngleDeg
        if (desired == appliedGazeHalfAngleDeg) return
        appliedGazeHalfAngleDeg = desired
        scene.setGazePartition(desired)
        gazeSmoother.reset()
        worldContentTierGate.reset()
        // 开了注视分区才可能出现 B 档窗，也就才可能需要"轻量星点"：
        // 提前预建，避免第一次降档时在主线程现建一份网格（那是一次几百毫秒的卡顿）
        if (desired != null) space?.prepareLightStarPoints()
    }

    /**
     * `render gaze` 的执行：打一行注视分区读数。
     *
     * 读数里同时给出**平滑后的注视方向**与每扇窗的夹角，这样"档位看起来不对"时
     * 能分清是方向错了（平滑器 / 头姿）还是阈值错了（半角 / 迟滞）。
     */
    private fun renderGazeStatusLine(): String {
        val scene = scene ?: return "注视分区：场景未就绪"
        val gaze = gazeSmoother.current()
        val gazeText =
            if (gaze == null) {
                "未初始化"
            } else {
                "(${"%.2f".format(gaze.x)}, ${"%.2f".format(gaze.y)}, ${"%.2f".format(gaze.z)})"
            }
        val result =
            "注视分区 · ${foveationSettings.gazePartitionLabel()} · " +
                "眼动=${if (foveationSettings.eyeTrackingAvailable) "有" else "无"} · " +
                "平滑方向=$gazeText · ${scene.activityStatusText()}${starDustBakeCountsText()}" +
                worldContentTierText()
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 世界级内容档读数（`render gaze` 的尾巴，用来验证"整层降配"有没有真的生效）。
     *
     * 输出的是**当前落地的档**（不是判定器内部的计时状态）：判断降档是否生效要看它，
     * 判断"为什么还没降"要看有没有 A 档窗 —— 那句在 `scene.activityStatusText()` 里。
     */
    private fun worldContentTierText(): String {
        val tier = space?.worldContentTierOf() ?: return ""
        val raster = space?.surfaceRasterStatsOf()
        val rasterText = if (raster == null) "" else " · $raster"
        return " · 世界内容档=${tier.name}$rasterText"
    }

    /**
     * 逐窗重烘次数（`render gaze` 的尾巴，用来验证 B 档真的降了频）。
     *
     * 输出的是**累计次数**：两次读数相隔 N 秒，差值除以 N 就是该窗的 Hz。
     * 不在这里算 Hz 是因为读数没有稳定的采样间隔（人工发指令），算出来会被当成性能指标。
     */
    private fun starDustBakeCountsText(): String {
        val dust = starDustRig ?: return ""
        if (dust.windowCount == 0) return ""
        val counts =
            (0 until dust.windowCount).joinToString("/") { index -> dust.bakeCountOf(index).toString() }
        return " · 重烘次数（窗1..${dust.windowCount}）=$counts 合计=${dust.bakeCount}"
    }

    /**
     * `render gaze on|off` 的执行：拨注视分区开关。
     *
     * 写的是 [foveationSettings]（与平板开关同一条写路径），回执里说清下一帧生效。
     *
     * @param enabled `true` = 按注视方向分 A/B 档
     */
    private fun setGazePartitionLine(enabled: Boolean): String {
        val changed = foveationSettings.setGazePartitionEnabled(enabled)
        val result =
            "注视分区 · ${if (enabled) "开" else "关"}" +
                (if (changed) "（下一帧生效）" else "（本来就是）") +
                " · ${foveationSettings.gazeHalfAngleLabel()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `render gaze <半角>` 的执行：改注视区半角（度）。
     *
     * @param degrees 目标半角（未吸附，`FoveationSettings` 会吸附到 0.5° 网格并钳制）
     */
    private fun setGazeHalfAngleLine(degrees: Float): String {
        val changed = foveationSettings.setGazeHalfAngleDeg(degrees)
        val result =
            "注视区半角 · ${foveationSettings.gazeHalfAngleLabel()}" +
                (if (changed) "（下一帧生效）" else "（值没变，可能被吸附/钳制）")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 强制抓住标定物（`nav anchor grab`，**调试用**）。
     *
     * ## 为什么要强制
     *
     * 模拟器的右手柄是静态占位位姿（KB C37），指着 20 cm 的模型这件事在模拟器上
     * 本来做不到。这里跳过"指着才抓"的判据直接进入拖动会话，之后用
     * `hud ray <方位> <仰角>` 注入新指向，逐帧看模型是否跟着平移 + 旋转。
     *
     * 顺手松开 HUD 中央球：同一颗握持键不能同时拖两颗球。
     */
    private fun grabNavAnchor(): String {
        // 与 [updateNavSphere] 同一套门控：调试指令**不许绕过**它 ——
        // 绕过就等于把"飞行中抓不住"这条需求验不到了。
        val state = flight?.state?.value
        if (state != null && !state.isStationary()) {
            val result =
                "NAV: 飞船没停稳（速度 ${state.velocity.magnitude().round2()} km/s），" +
                    "飞行中不能抓握标定物"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        if (!navSphereSettings.anchorVisible) {
            val result = "NAV: 标定物已隐藏（先 `nav anchor show`），隐藏时不可抓"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        val pose =
            ShipAnchorPose(
                positionM = navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose()),
                // 模型朝向是**它自己的**标定值，不读飞行姿态（见 [navAnchorAttitude]）
                attitude = navAnchorAttitude,
            )
        val ray =
            controllerRayOf()?.let { AnchorRay(originM = it.originM, direction = it.direction) }
                ?: return "NAV: 没有可用的指向射线（`hud pointer gaze` 会挡掉手柄，先 `hud pointer auto`）"
        hudHubGrab.release()
        val begun = navAnchorDrag.forceBegin(ray, pose)
        navAnchorGripOverride = begun
        val result =
            if (begun) {
                "NAV 已抓住标定物（接着发 `hud ray <方位> <仰角>` 移动 / 旋转它，`nav anchor release` 结束）"
            } else {
                "NAV: 射线方向退化，抓不住"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /** 松开标定物（`nav anchor release`）：清调试握持覆盖 + 结束拖动会话。 */
    private fun releaseNavAnchor(): String {
        val wasGrabbed = navAnchorDrag.grabbed
        navAnchorGripOverride = false
        navAnchorDrag.release()
        val result = "NAV ${if (wasGrabbed) "已松开" else "本来就没抓着"}标定物 · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 临时改整组仰角偏移（`hud elevation <度>`，**调试用**）。
     *
     * 产品值恒为 0；模拟器的头姿是静止的（俯角约 7°），靠它才能把某一排拉进视线里验证命中。
     *
     * @param degrees 仰角偏移（度，正 = 整组抬高）；超界钳到 ±60°
     */
    private fun setHudElevation(degrees: Float): String {
        hudDeckElevationOffsetDegrees =
            degrees.coerceIn(HudPanelSpec.ELEVATION_MIN_DEGREES, HudPanelSpec.ELEVATION_MAX_DEGREES)
        val result = "HUD 仰角偏移=${"%.0f".format(hudDeckElevationOffsetDegrees)}° · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 选"谁在指"（`hud pointer auto|gaze|controller`，**调试用**）。
     *
     * 产品恒为 AUTO（有手柄射线用手柄、没有用注视）。切到 GAZE 是为了在模拟器上验注视链路：
     * 模拟器会给右手柄一个静态占位位姿，AUTO 下它会一直命中右下那块面板。
     *
     * @param source 来源
     */
    private fun setHudPointerSource(source: HudPointerSource): String {
        hudPointerSource = source
        hudHubGrab.reset()
        val result =
            "HUD 指向来源=${source.name.lowercase()} · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 注入 / 关闭一条假的手柄射线（`hud ray`，**调试用**）。
     *
     * 模拟器的右手柄位姿是静态占位（KB C37），"指着图标 / 某块面板"在模拟器上无法用手完成；
     * 这条指令把输入层换成一条任意方向的射线，验的是命中与展开的真链路。
     *
     * @param azimuthDegrees 方位角（度）；`null` = 关闭注入，回到真实手柄射线
     * @param elevationDegrees 仰角（度）
     */
    private fun setHudRay(azimuthDegrees: Float?, elevationDegrees: Float?): String {
        hudDebugRayAzimuthDegrees = azimuthDegrees
        hudDebugRayElevationDegrees = elevationDegrees ?: 0f
        hudHubGrab.reset()
        val result =
            if (azimuthDegrees == null) {
                "HUD 手柄射线注入=关 · ${hudStatusLine()}"
            } else {
                "HUD 手柄射线注入=方位 ${"%.0f".format(azimuthDegrees)}° / " +
                    "仰角 ${"%.0f".format(hudDebugRayElevationDegrees)}° · ${hudStatusLine()}"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 一行 HUD 状态（`hud status`）。
     *
     * 模拟器截图拿不到空间层（KB C20），所以"四块面板有没有画、内容是什么、指向命中了没有"
     * 必须有一条**不依赖截图**的证据：四块各自的贴图尺寸与内容、本帧指向命中、整组方位、
     * 球是否被抓、自动收起的进度都打出来。
     */
    private fun hudStatusLine(): String =
        buildString {
            append("面板=")
            append(
                when {
                    hudPanelHidden -> "隐藏"
                    hudPanelExpanded -> "展开"
                    else -> "收起（仅门框）"
                },
            )
            append(" 实体=")
            append("${hudPanels.size}/4")
            append(" 开合=")
            append(describeHudPortal())
            append(" 球=")
            append(if (hudHub != null) "已挂" else "未挂")
            append(" 图标=")
            append(if (hudIcon != null) "已挂" else "未挂")
            append(" 光标=")
            append(
                when {
                    hudCursor == null -> "未挂"
                    hudCursor?.visible != true -> "隐藏"
                    // 距离 + 命中标志直接说明"贴在哪"：0.95 m 命中 ≈ 图标/球，1.15 m 落空 = 兜底位置
                    hudCursorDistanceM == null -> "显示"
                    else ->
                        "显示(%.2f m %s)".format(
                            hudCursorDistanceM,
                            if (hudCursorOnTarget) "命中" else "落空",
                        )
                },
            )
            append(" 整组方位=")
            append("%.0f".format(hudDeckAzimuthDegrees))
            append("° 仰角偏移=")
            append("%.0f".format(hudDeckElevationOffsetDegrees))
            append("° 头视=")
            append(describeViewerDirection())
            append(" 指向=")
            append(
                when {
                    hudPointerSource == HudPointerSource.GAZE -> "注视（强制）"
                    hudDebugRayAzimuthDegrees != null -> "手柄（注入）"
                    hudPointerFromController -> "手柄"
                    hudPointerSource == HudPointerSource.CONTROLLER -> "无（强制手柄但没位姿）"
                    else -> "注视"
                },
            )
            // 指针角度必须与 `头视=` 并排：整组方位由**指针**驱动 1:1，
            // 只有这两个角一起看才知道"面板为什么跑到那边去了"
            append(" 指针方位=")
            append("%.0f".format(hudPointerAzimuthDegreesLast))
            append("°/仰角 ")
            append("%.0f".format(hudPointerElevationDegreesLast))
            append("°")
            append(" 命中=")
            append(describeHudHit(hudGazeHit))
            append(" 落点=")
            append(hudGazePoint?.let { "%.2f,%.2f".format(it.u, it.v) } ?: "—")
            append(" 抓球=")
            append(if (hudHubGrab.grabbed) "抓住" else "未抓")
            // 握持能力的可见性：模拟器从不派发握持事件，必须能从读数区分"松开"与"没有这个输入"
            append(
                when {
                    !hudControllerRay.gripSignalSeen() -> "（握持=无输入）"
                    hudControllerRay.gripHeld() -> "（握持=按住）"
                    else -> "（握持=松开）"
                },
            )
            append(" 自动收起=")
            append("${hudExpiredSlots.size}/4")
            HudPanelSlot.entries.forEach { slot ->
                append(" [")
                append(slot.displayName)
                append(":")
                append(hudPanels[slot]?.textureSize ?: "无贴图")
                append(" ")
                append(hudContents[slot]?.readout() ?: "无内容")
                append("]")
            }
        }

    /**
     * 开合表现 → 一行判读文本（`开合=0.42 收起中 竖线亮`）。
     *
     * 模拟器截图拿不到空间层（KB C20），"面板到底滑到哪了、竖线是亮是灰"只能靠读数：
     * `reveal` 是面板露出比例（0 = 完全没入竖线），`phase` 是这一帧的阶段。
     *
     * @return 形如 `0.42 收起中 竖线亮` 的短文本
     */
    private fun describeHudPortal(): String {
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        val phase =
            when (hudPortal.phase) {
                HudPortalPhase.SHOWN -> "展开"
                HudPortalPhase.COLLAPSING -> "收起中"
                HudPortalPhase.HIDDEN -> "收起"
                HudPortalPhase.EXPANDING -> "伸出中"
            }
        val line = if (hudPortal.lineBrightness(nowSeconds) >= 0.999f) "竖线亮" else "竖线灰"
        return "%.2f %s %s".format(hudPortal.revealFraction(nowSeconds), phase, line)
    }

    /**
     * 当前头朝向的方位 / 仰角（度，与本项目的面板方位约定一致：0 = Stage 正前方，正 = 右）。
     *
     * 为什么要打进 `hud status`：注视链路只在"视线方向 ≈ 面板方向"时才可能命中，
     * 而面板方向就是 `方位=` / `仰角=` 这两个数。两个数一比就知道差多少度 ——
     * 模拟器上判"注视不命中"到底是因为没看那边，还是因为几何算错，全靠这一行。
     *
     * @return `方位 12° / 仰角 -3°` 形式的短文本
     */
    private fun describeViewerDirection(): String {
        val forward = currentViewerPose().forward.normalized()
        if (forward == Vec3.ZERO) return "—"
        val azimuthDegrees =
            Math.toDegrees(
                atan2(
                    Vec3.dot(forward, Vec3.RIGHT).toDouble(),
                    Vec3.dot(forward, Vec3.FORWARD).toDouble(),
                ),
            ).toFloat()
        val elevationDegrees = Math.toDegrees(asin(forward.y.toDouble())).toFloat()
        return "方位 %.0f° / 仰角 %.0f°".format(azimuthDegrees, elevationDegrees)
    }

    /**
     * 指向命中 → 一行短描述（日志用）。
     *
     * @param hit 本帧命中；`null` = 没指着面板
     */
    private fun describeHudHit(hit: HudDeckHit?): String =
        when (hit) {
            null -> "无"
            HudDeckHit.Hub -> "中央球"
            HudDeckHit.Icon -> "收起图标"
            is HudDeckHit.CollapsedPanel -> "${hit.slot.displayName} 空位（收起态）"
            is HudDeckHit.Panel -> "${hit.slot.displayName} 行=${hudDeckLineLabelAtOrNull(hit) ?: "空白"}"
        }

    /**
     * 命中点落在哪一行（标签），判读用。
     *
     * @param hit 面板命中
     * @return 行标签；落在标题区 / 空白处返回 `null`
     */
    private fun hudDeckLineLabelAtOrNull(hit: HudDeckHit.Panel): String? {
        val content = hudContents[hit.slot] ?: return null
        return hudDeckLineLabelAt(content, hit.point)
    }

    /**
     * 推进一帧飞行（由 `UniverseStage` 的帧循环调用）。
     *
     * ## 为什么是"推"而不是"拉"
     *
     * 帧时钟只有表现层拿得到（`withFrameNanos`）。飞行模块不自己起定时器，
     * 避免出现两个时钟（一个按 vsync、一个按延时）互相打拍子。
     *
     * HUD 每 [HUD_REFRESH_INTERVAL_NANOS] 才重算一次：`StateFlow` + Compose 每秒
     * 重组 60 次会让面板文字抖动，而人眼对 10 Hz 的读数完全够用。
     *
     * @param deltaSeconds 距上一帧的秒数；传 0 表示"只刷新 HUD"（用于首帧）
     */
    fun advanceFlight(deltaSeconds: Float) {
        // 调试指令必须先执行：它们改的是"这一帧的起始条件"（船位 / 姿态 / 档位），
        // 排在飞行推进之后会让摆位晚一帧，日志里的船位与窗内画面就对不上
        drainDebugCommands()
        // 分帧建窗（BUG-0049 修法 A）：`scene.sync` 只排队，这里每帧按预算建一扇。
        // 必须排在活跃度判定之前：新建的窗这一帧就能被判档，不会"先关一帧再开"。
        perfTrace("ST/portholeBuild") { scene?.pumpPendingBuilds() }
        // 分级渲染设置 → 场景（只在值变化时灌一次）。必须在活跃度判定之前：
        // 同一帧改的半角要在这一帧的判档里生效，否则平板读数与画面差一帧
        applyGazePartitionIfNeeded()
        // 分帧补共用天空层（Phase 1.5）：星点 / 晕圈 / 深空三份网格一次建一份，
        // 把"第 1 扇窗剩余 ~1.2 s"摊到三帧。排在建窗之后：先让窗出现（缺层的窗也有银河带）。
        perfTrace("ST/skyLayers") { space?.pumpSkyLayers() }
        // 活跃度分级（ADR-0017）：按**注视方向**给每扇窗判 A/B/C 档，C 档关 Portal、换玻璃。
        // 必须排在 followEye **之前**：先把窗判成休眠，这一帧就不写天球跟眼；
        // 反过来会让被休眠的窗先跟一次眼，省下的 ECS 写又白花回去。
        //
        // 判定用的是**平滑后的**注视方向（`GazeDirectionSmoother`，τ = 200 ms）：
        // 拿原始头朝向直接判，窗会在阈值上每帧翻转，整片内容跟着闪（ADR-0017 §3.3）。
        //
        // 眼位 / 前向取**同一次**采样，并带上"是否可信"：分两次读可能拿到不同帧的数据，
        // 而且"这次用了兜底眼位"只有采样处知道（BUG-0054）。
        val activityPose = activityPoseSample()
        // 眼位不可信时**不喂**平滑器：兜底前向（−Z）会把平滑历史带歪，恢复可信后要拖 200 ms
        // 才收敛；判档本身也会被 `eyeTrusted = false` 拦掉。
        val gazeForward =
            if (activityPose.trusted) {
                gazeSmoother.update(activityPose.forward, deltaSeconds)
            } else {
                gazeSmoother.reset()
                activityPose.forward
            }
        // 判档时钟只取一次：世界级降档的停留计时必须与逐窗判档用**同一个**时刻，
        // 否则"这一帧刚出现 A 档窗"与"已经持续 1 s 没有 A 档窗"会自相矛盾
        val activityClockSeconds = System.nanoTime() * NANOS_TO_SECONDS
        val windowActivity =
            perfTrace("ST/windowCull") {
                scene?.cullInactiveWindows(
                    eyeM = activityPose.eyeM,
                    gazeForward = gazeForward,
                    eyeTrusted = activityPose.trusted,
                    nowSeconds = activityClockSeconds,
                )
            }
        // 把结论分发给宇宙层（休眠窗不跟眼、不摆星尘）。星尘重烘在下面由同一份标记喂给 `StarDustRig`。
        space?.setDormantWindows(windowActivity?.dormantWindowIds ?: emptySet())
        space?.setPeripheralWindows(windowActivity?.peripheralWindowIds ?: emptySet())
        // 世界级内容档（ADR-0017 §6.5）：星点 / 晕圈是**一份实体**、被所有窗共用，
        // 所以只能按"本帧有没有任何一扇窗在注视区"整层切（规则见 `WorldContentTierGate`）。
        // 必须在 `cullInactiveWindows` 之后：它要的是同一帧刚判出来的档位。
        perfTrace("ST/worldContentTier") {
            val worldTier =
                worldContentTierGate.update(
                    gazeWindowCount = windowActivity?.gazeCount ?: 0,
                    peripheralWindowCount = windowActivity?.peripheralWindowIds?.size ?: 0,
                    nowSeconds = activityClockSeconds,
                )
            space?.setWorldContentTier(worldTier)
        }
        // 天球跟眼：**必须排在所有飞行逻辑之前**，而且不能因为"还没进入飞行"就跳过 ——
        // 球心一旦落后于眼睛，窗外就可能是球的外表面（翻转），那是几何错误，不只是观感
        perfTrace("ST/followEye") { space?.followEye(currentEyePositionM()) }
        // 背景切换的闪光壳：同样不能因为"还没进入飞行"就跳过 —— 画质切换可能在
        // 飞行会话建好之前就发起，那一次的抬盖/揭盖也必须走完，否则壳会卡在盖满状态
        perfTrace("ST/skyBackdrop") { advanceSkyBackdrop(deltaSeconds) }
        // 舷窗背面：按眼位判侧必须**在飞行会话存在之前就开始跑**。
        // 上一版把它放在 `flight ?: return` 之后，于是"还没抵达 / 还没进入飞行"时
        // 判侧从不执行 —— 玩家在房间里看贴墙舷窗的背面（Portal 背面黑片）时，
        // 换侧那一步永远不会发生（BUG-0024 复现的直接原因之一）。
        perfTrace("ST/portholeFaceSide") { scene?.updateFaceSide(currentEyePositionM()) }
        val session = flight ?: return
        // 平板请求可能比头姿 / 背板先到：每帧补试一次，拿到就落地（正常情况下直接返回）
        retryTabletRefresh()
        if (DEBUG_SKY_BACKDROP_DEMO) runSkyBackdropDemo(deltaSeconds)
        // 虚空档演示：只是**显示**验证，不改层级、不改飞行状态
        if (DEBUG_VOID_SKY_DEMO) runVoidSkyDemo()
        if (DEBUG_HMD_TRACKING_LOG) logHmdTracking(deltaSeconds)
        if (DEBUG_FLIGHT_AUTOPILOT) {
            autopilotElapsedSeconds += deltaSeconds
            applyAutopilot(autopilotElapsedSeconds)
        }
        // 档位钻取必须排在 advanceBy **之前**：杆位是这一帧状态机的输入，
        // 摆晚了就只能在下一帧生效，时间表与日志会错开一帧
        if (drillEnabled) {
            tierDrillElapsedSeconds += deltaSeconds * TIER_DRILL_TIME_SCALE
            applyTierDrill(tierDrillElapsedSeconds)
        }
        val state =
            if (deltaSeconds > 0f) {
                perfTrace("ST/advanceSession") { advanceSession(session, deltaSeconds) }
            } else {
                session.state.value
            }

        // ---- 抵达前预加载：落点行星系的天体先装好，倒计时才允许开始 ----
        // 必须在 handleWarpExit 之前：同一帧里"先装天体、再处理抵达"顺序才对，
        // 反过来的话第一次抵达会因为门没开而被推迟一帧（表现为到站晚一帧）
        perfTrace("ST/preloadBodies") { preloadArrivalBodies(session) }

        // ---- 抵达行星系：生成系统 + 把主星与行星挂到窗外 ----
        // 必须在 buildFlightTelemetry 之前：本帧的"已抵达"小节要读到刚生成的系统
        perfTrace("ST/handleWarpExit") { handleWarpExit(session) }

        // ---- 系内超巡：语义位移 → 窗外角位置 / 半角 / 轨道环 ----
        if (deltaSeconds > 0f) {
            perfTrace("ST/systemCruise") { advanceSystemCruise(session, state, deltaSeconds) }
        }

        // ---- 跃迁天空交接（方案 A）：途中 impostor + 窗口期提交程序化天 ----
        // 必须在抵达处理之后、pending 换底之前：窗口开的那一帧先标好 applied 剖面
        perfTrace("ST/warpSkyHandoff") { advanceWarpSkyHandoff(session) }

        // ---- 程序化天图（阶段 D）：跃迁途中预烘，就绪后在盖满那一帧换底 ----
        // 预烘必须每帧都试：目标一旦锁定就知道要去哪个星系，不必等到抵达才开始烘
        perfTrace("ST/proceduralSky") {
            if (DEBUG_PROCEDURAL_SKY_DEMO) runProceduralSkyDemo()
            prefetchProceduralSky(session)
            applyPendingProceduralSky()
        }

        // ---- 抵达逼近（阶段 E）：演示开关下把窗外的调试恒星重走一遍抵近 ----
        if (DEBUG_APPROACH_DEMO) perfTrace("ST/approachDemo") { runApproachDemo(deltaSeconds) }

        // ---- 座舱抖动：先判"这一帧发生了什么"，再推进波形，最后一次性写给天球与星尘 ----
        // 顺序不能反：抖动必须按**本帧事件**触发，否则会晚一帧，视觉上像"换完档才震"。
        val shakeOffset =
            perfTrace("ST/updateShake") {
                updateShake(deltaSeconds, session, state)
                cockpitShake.offset
            }
        // `skyRig.apply` 内部会先过一遍 `PortholeSpace.maintainSkyLayers()`（按 0.5 s 节流）
        // 再在姿态没变时提前返回，所以它是"多数帧很便宜、偶发帧很贵"的那一类，
        // 单独一个切片才能在 Perfetto 上把这两种帧分开。
        perfTrace("ST/skyOrientation") { skyRig?.apply(state, shakeOffset) }
        // 星体的自转与日珥脉动：`skyRig.apply` 在姿态不变时会提前返回，
        // 所以动画必须走**独立入口**，否则"站着不动"时恒星就是一张静止的图。
        // 注意：本函数每帧被调，但真正写 ECS 已按 12 Hz 节流（`StarAnimationCadence`）。
        if (deltaSeconds > 0f) {
            perfTrace("ST/starAnimation") {
                starAnimationSeconds += deltaSeconds
                space?.updateStarAnimation(starAnimationSeconds, deltaSeconds)
            }
        }
        // 星尘（P1）：一份 Stage 场按飞船位姿算宇宙反向相对运动；每窗只裁剪 + 烘网格。
        //
        // 网格重建时机（负责人 2026-11-05）：
        // 1) 舷窗吸附到墙（可倾斜）→ 按当时 Δ + 窗面位姿生成；
        // 2) 玩家改飞船↔房间相对位姿 Δ → 全部吸附窗标脏排队重烘；
        // 3) 常规 40 Hz 轮转（每帧最多一扇，KB §7.4.1）。
        // `StarDustRig.advance` 内自动检测 Δ / 窗位姿变化并标脏。
        if (deltaSeconds > 0f) {
            val dust = starDustRig
            if (dust != null) {
                val anchor =
                    navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose()).also {
                        navAnchorPositionM = it
                    }
                val shipFrame = state.modelAttitude
                dustNoseStageDirection = shipFrame.rotate(Vec3.FORWARD)

                val windows = space?.starDustWindowFrames() ?: emptyList()
                val angularBody = state.angularVelocityInBody()
                dust.advance(
                    deltaSeconds = deltaSeconds,
                    velocityBodyKmPerSecond = state.velocityInBodyKmPerSecond(),
                    angularBodyRadPerSecond = angularBody,
                    shipFrame = shipFrame,
                    eyeStageM = currentEyePositionM(),
                    anchorStageM = anchor,
                    windows = windows,
                    // 长度按**速度档**分级（亚光速最长 0.30 m，每升一档 +0.30 m），
                    // 档内再按速度调整各长度档出现概率（见 `StarDustLengthTable`）
                    tier = session.tier(),
                    // 休眠窗（视锥 + R 度外）不参与 40 Hz 轮转重烘；唤醒帧强制补一份
                    dormantWindowFlags = space?.dormantWindowFlags() ?: emptyList(),
                    // 外周窗（B 档）重烘降到 10 Hz：窗还看得见，但不需要 40 Hz 的条纹相位
                    peripheralWindowFlags = space?.peripheralWindowFlags() ?: emptyList(),
                )
                // 残转轴取证必须在 takeBake **之前**：bake 会把该窗残余计时清零
                if (DEBUG_STAR_DUST_LOG) {
                    logStarDustState(
                        dust = dust,
                        windows = windows,
                        shipFrame = shipFrame,
                        angularBodyRadPerSecond = angularBody,
                        deltaSeconds = deltaSeconds,
                    )
                }
                // 每帧最多重烘一扇窗（含 Δ 变化触发的脏窗队列）。
                // `ST/starDustBake` 单独切片：里面有一次 `replaceWithMeshModel`（均值 2.74 ms、
                // 最坏 12 ms），只有把它从 `ST/*` 里分出来才知道"这一帧贵在烘焙还是别处"（Phase 0 打点）。
                perfTrace("ST/starDustBake") {
                    dust.takeBake()?.let { (index, streaks) ->
                        space?.updateStarDust(index, streaks)
                        dustMeshUpdateCount++
                    }
                }
                // 窗刚吸附、还没有几何时立刻按当前 Δ 补一份
                windows.indices.forEach { index ->
                    if (space?.hasStarDustGeometry(index) == false) {
                        dust.streaksOf(index)?.let { space?.updateStarDust(index, it) }
                    }
                }
                // **必须在 takeBake / streaksOf 之后**再取残余：这两个函数会把该窗计时清零，
                // 先取会导致烘完那一帧多叠一次残余（整层跳 0.9 m / 5.7°，即"一顿一顿"）。
                space?.applyDustField(dust.framesNow())
            }
        }

        val now = System.nanoTime()
        if (lastTelemetryNanos == 0L || now - lastTelemetryNanos >= HUD_REFRESH_INTERVAL_NANOS) {
            lastTelemetryNanos = now
            telemetry =
                buildFlightTelemetry(
                    state = state,
                    targetFinder = targetFinder,
                    throttleLeverPosition = session.throttleLever(),
                    tier = session.tier(),
                    warp = session.warp,
                    location = session.location,
                    overdriveHoldFraction = session.overdriveHoldFraction(),
                    arrivedSystem = arrivedSystem,
                    arrivalHeadline = arrivalHeadline,
                    locationChain = buildLocationChain(session.location),
                    // 船头朝向的可锁定候选（只读）+ 按钮可用性：导航球不再自动锁定，
                    // 这一行是平板"锁定"按钮的唯一依据（见 FlightSession.lockHeadingCandidate）
                    headingCandidate = session.headingCandidate,
                    canLockHeadingCandidate = session.canLockHeadingCandidate,
                )
        }
        if (DEBUG_FLIGHT_INPUT_LOG) logFlightInput(session, state, deltaSeconds)
        // HUD 放在遥测之后：面板读的就是本帧刚生成的 `telemetry`，
        // 与驾驶台读数不可能出现"两份数字"（§5.2 的 ①② 两区共用同一份格式化结果）
        // 导航球排在 HUD **之前**：它先处理标定物抓握，抓握期间 HUD 要让出握持键
        // （同一颗握持键不能同时拖两颗球）
        perfTrace("ST/updateNavSphere") { updateNavSphere(session, state) }
        perfTrace("ST/updateHud") { updateHud(session, state, deltaSeconds) }
        logTierTransition(session)
        logWarpState(session, deltaSeconds)
    }

    /**
     * 把"所在层级"拼成驾驶台顶部那四级链条（星系团 / 星系 / 行星系 / 星体）。
     *
     * 名字一律从当前检索器反查（`WarpTargeting.targetById`）：`WarpLocation` 只存 id，
     * 名字表在检索器那边。查不到时那一级显示 `-`，**不要**退回 id ——
     * 玩家看到的应该是一个不认识的名字，而不是一串 A1656-G3-S3 这样的内部标识。
     *
     * **唯一的例外是 [HomeGalaxy]**：开局就"在银河系内"，而银河系不在跃迁目标表里
     * （它就是我们所在的那一个），走星表反查会得到 `-`。那一格恰恰是开局唯一有值的格子，
     * 显示 `-` 等于告诉玩家"你不知道自己在哪"，所以由 [HomeGalaxy.nameOf] 兜住。
     *
     * @param location 飞船所在层级（来自飞行会话，只读）
     */
    private fun buildLocationChain(location: WarpLocation): LocationChain =
        locationChainOf(
            location = location,
            nameOf = { id -> warpTargeting?.targetById(id)?.name ?: HomeGalaxy.nameOf(id) },
            arrivedSystem = arrivedSystem,
        )

    /**
     * 处理本帧的**跃迁退出**：抵达（装新天体层）与空中退出（清旧天体层）。
     *
     * ## 抵达：不只是行星系，星系 / 星系团的抵达也会落到行星系
     *
     * 速度太高，在星系团或星系的中心位置跳出跃迁是不可能的；飞船是扎进结构后
     * 逐级减速、被**边缘行星系**的引力捕获的（负责人 2026-11-01）。所以三条抵达路径
     * 的窗外表现最终都是同一套行星系视图，差别只在"落到哪个系统"：
     *
     * | 锁定目标 | 窗外 |
     * | --- | --- |
     * | 行星系 | 中心天体居中 + 行星按半长轴铺开（`SystemSkyLayout`） |
     * | 星系 | 该星系边缘行星系的同一套视图 |
     * | 星系团 | 团边缘星系里那个边缘行星系的同一套视图 |
     *
     * ## 为什么在这里而不是 `FlightSession` 里
     *
     * `FlightSession` 是纯飞行域（不认识行星、不认识渲染），它只记下落点与
     * `arrivedTarget`。生成系统、摊成天体、交给渲染都是**组合根**的活 ——
     * 这样换一种"抵达后表现"（例如先放一段减速动画）不用碰飞行域。
     *
     * ## 为什么用 `drainArrivals()` 而不是 `lastWarpEventValue()`
     *
     * `WarpEvent` 是一次性事件：`advanceBy` 每帧开头把它清成 `NONE`，**一帧只留最后一次**。
     * 一帧内推进多次时（调试钻取的压缩帧就是这样），中间那次抵达的事件会被下一子步清掉，
     * 组合根于是完全错过那个目标 —— 实测漏掉了「星系团」与「星系」两次抵达，
     * 只有落在最末子步的行星系被处理。
     *
     * `drainArrivals()` 返回本帧**全部**抵达（按先后顺序），逐个处理：
     * 每条都会重装天体层、各记一条日志；视觉上最后一次自然覆盖前面的，
     * 而"到过哪几层"不再被压缩帧吃掉。`deltaSeconds == 0` 的纯刷新帧队列为空，
     * 自然不会重复处理。
     *
     * @param session 飞行会话（只读：待处理的抵达 / 空中退出队列）
     */
    /**
     * 抵达前**后台**预加载落点天体，主线程只 bind（2026-11-03）。
     *
     * 请求去 [ArrivalBodyPreload]；Ready 后挂网格但**隐藏**真天体，窗口期走信标。
     * Failed 也写 [preloadedSystemId] 放行门 1。
     *
     * @param session 飞行会话（只读 [FlightSession.predictedLanding]）
     */
    private fun preloadArrivalBodies(session: FlightSession) {
        val landing = session.predictedLanding ?: return
        arrivalBodyPreload.request(landing)
        when (val state = arrivalBodyPreload.stateOf()) {
            is ArrivalBodyPreload.State.Ready -> {
                if (preloadedSystemId == state.systemId) {
                    // 已 bind 过：窗口期内只更新信标
                    updateWarpExitBeacon(session, state.centerDirection)
                    return
                }
                bindPreloadedArrival(state)
                updateWarpExitBeacon(session, state.centerDirection)
            }
            is ArrivalBodyPreload.State.Failed -> {
                if (preloadedSystemId != state.systemId) {
                    preloadedSystemId = state.systemId
                    Log.w(
                        TAG_EDITOR_HOST,
                        "ARRIVAL-PRELOAD: 落点 ${state.systemId} 失败（${state.reason}），放行到站",
                    )
                }
            }
            else -> Unit
        }
    }

    /**
     * 把后台 Ready 的落点天体绑到窗外：真天体隐藏 + 逼近归零 + 锁定候选。
     *
     * @param ready 预加载完成载荷
     */
    private fun bindPreloadedArrival(ready: ArrivalBodyPreload.State.Ready) {
        space?.showSkyBodies(ready.bodies)
        space?.beginStarApproach()
        space?.setCenterBodyVisible(false)
        flight?.setSystemBodies(
            systemBodyTargetsOf(ready.system, ready.bodies, ready.observerDistanceAu),
        )
        preloadedSystemId = ready.systemId
        Log.i(
            TAG_EDITOR_HOST,
            "ARRIVAL-PRELOAD: 落点天体就绪（后台） ${ready.systemId} ${ready.system.summary()} " +
                "天体=${ready.bodies.size} 抵达距=${"%.4f".format(ready.observerDistanceAu)}AU 真天体=隐藏",
        )
    }

    /**
     * 10 s 窗口内推进跃迁信标；窗口未开则清信标。
     *
     * @param session 飞行会话
     * @param centerDirection 目标中心方向
     */
    private fun updateWarpExitBeacon(session: FlightSession, centerDirection: Vec3) {
        val warp = session.warp
        if (!warp.isWithinCaptureWindow) {
            space?.clearWarpExitBeacon()
            return
        }
        val beacon = WarpExitBeacon.fromWindowSecondsLeft(warp.countdownSeconds)
        space?.showWarpExitBeacon(
            direction = centerDirection,
            halfAngleDegrees = beacon.halfAngleDegrees.toFloat(),
            brightness = beacon.brightness.toFloat(),
        )
    }

    /**
     * 超巡下推进系内语义船位，并**每帧**用径向压缩更新窗外天体。
     *
     * ## 到站后为什么先按住
     *
     * 抵达当帧速度虽已归零，但油门常仍在巡航区，下一子步会立刻拉到超巡标称速度。
     * 抵达逼近动画未完成时**不积分**；完成后用引力井限速。
     *
     * ## 为什么不再 0.2 s 重建真球
     *
     * 旧路径 `showSkyBodies` 按新半角 detach/attach，等价于固定壳距上改尺寸，
     * VR 下会「一顿一顿」。现在走 [PortholeSpace.updateCruiseSkyBodies]
     * （`CelestialDepthCompression`：距离与半径同乘因子，角径保真）。
     *
     * @param session 飞行会话
     * @param state 本帧飞行状态
     * @param deltaSeconds 帧时长
     */
    private fun advanceSystemCruise(session: FlightSession, state: FlightState, deltaSeconds: Float) {
        val system = cruiseSystem ?: return
        val starDir = cruiseStarDirection ?: return
        if (session.location.systemId == null) return
        // 抵达扑面未结束：保留 SystemSkyLayout 的 14° 真球，禁止超巡改写半角
        val approachProgress = space?.starApproachProgress() ?: 1f
        if (approachProgress < 1f) return
        val cruise = systemCruise ?: return
        val arrivalAu =
            if (cruiseArrivalDistanceAu > 0.0) cruiseArrivalDistanceAu else cruise.distanceToStarAu()
        val centerRadiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val tier = session.tier()
        // 系内两个档都用语义位移推进船位。
        // 亚光速也必须推进：干扰范围内禁止升档（见下方升档锁），如果亚光速不移动船位，
        // 玩家就永远走不出退出壳 —— 那是死锁，不是"落地准备"。
        // 亚光速上限 200 km/s（2026-11-03 改）：从地球 311 km 高度（退出壳）退到
        // 解锁角 60°（约 986 km）需要约 3.4 s，观感是"天体慢慢缩小"而不是被抽走。
        var live = cruise
        // 船头在**系内局部**的分量：位移积分与逃逸锥判定共用同一份。
        // 以前这两处各算一次（其中逃逸锥那处干脆用天球分量直接点积本地量），
        // 于是"朝向"在两个坐标系之间被比较，符号会翻（BUG-0018）。
        val headingLocal =
            SystemSkyFromCruise.localDirectionOf(
                skyDirection = state.headingDirection(),
                starStageDirection = starDir,
            )
        if (tier == ThrottleTier.SUPERCRUISE || tier == ThrottleTier.SUBLIGHT) {
            val requestedAu =
                SystemCruiseState.distanceAuOf(
                    forwardKmPerSecond = state.velocity.forwardKmPerSecond.toDouble(),
                    deltaSeconds = deltaSeconds.toDouble(),
                )
            val stepAu =
                SystemCruiseState.gravityWellCappedStepAu(
                    requestedAu = requestedAu,
                    distanceToStarAu = cruise.distanceToStarAu(),
                    arrivalDistanceAu = arrivalAu,
                    deltaSeconds = deltaSeconds.toDouble(),
                )
            live = cruise.advance(headingLocal, stepAu)
        }
        // ---- 主星 / 行星：退出超巡壳 + 穿模刷回 ----
        // 判据统一用**物理半角**（`asin(R/d)`），不用高度：高度门槛对小的天体太松、
        // 对大的太紧，而"天体占满视野"对每个天体都是同一个意思。
        var didSnap = false
        var maxHalfAngleRad = 0.0
        // **挡住视野的那个天体的中心**：逃逸锥要围绕它判"背对"
        // （多个天体同时干扰时取半角最大的那个 —— 它才是压在脸上的那个）
        var interfererCenterAu: DoubleVec3? = null
        // 本帧接触读数：由 applyProximity 写，下面只读（每次进入函数先清空，
        // 否则离开接触后日志会一直报上一次的天体名）
        contactBodyLabel = null
        contactAltitudeM = 0.0
        contactHalfAngleDegrees = 0f

        /**
         * 处理一个天体：先把跨过退出壳的那一帧收回到壳上，再判刷回 / 退出超巡。
         *
         * 应收回到壳上的理由见 [SurfaceProximity.clampOutsideCruiseShell]：
         * 超巡一帧能走掉整个行星系，不收的话船会先穿进天体再被弹出来。
         *
         * ## 撞停高度：岩质行星走**解析高度场**（2026-11-03 改）
         *
         * 旧实现对所有天体都用 `R + clearance`（`max(0.1% R, 100 km)`）当碰撞面。
         * 地球那个 100 km 地板让最高只能到 79.9° 半角 —— T3（85°）与 T4（5 m）
         * **在数学上不可达**，`TOUCHDOWN_ALTITUDE_M` 从来没有被任何组合根引用过。
         * 现在岩质行星按 `landing-and-terrain.md` §7.2 求真实高度：
         * `离地 = |船位 − 中心| − (表面半径 + heightAt(方向))`，到 5 m 就悬停。
         *
         * 气巨 / 冰巨 / 中心天体仍走平均球面 + 间隙：云顶与光球没有高度场，
         * 拿地形函数去采它们会得到"根本不存在的山脉"。
         *
         * @param bodyCenterAu 天体中心（AU，**双精度**：Float 在 1 AU 处 ULP ≈ 9 km）
         * @param radiusAu 最低带半径（AU，与 T2 着色器 / T1 代理同一个数）
         * @param terrain 岩质行星的解析高度场；`null` = 走平均球面路径
         * @param surfaceRadiusM 平均球面半径（米）。[terrain] 非空时与它同一颗球
         * @param label 天体名（只用于接触日志）
         */
        fun applyProximity(
            bodyCenterAu: DoubleVec3,
            radiusAu: Double,
            terrain: TerrainHeightField?,
            surfaceRadiusM: Double,
            label: String,
        ) {
            val distanceBefore = distanceAuFrom(cruise, bodyCenterAu)
            var distanceAfter = distanceAuFrom(live, bodyCenterAu)
            val crossedExitShell =
                tier == ThrottleTier.SUPERCRUISE &&
                    CelestialDepthCompression.halfAngleRadOf(radiusAu, distanceBefore) <
                    SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD &&
                    CelestialDepthCompression.halfAngleRadOf(radiusAu, distanceAfter) >=
                    SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD
            if (crossedExitShell) {
                live = SurfaceProximity.clampOutsideCruiseShellDouble(live, bodyCenterAu, radiusAu)
                distanceAfter = distanceAuFrom(live, bodyCenterAu)
            }
            val halfAngle = CelestialDepthCompression.halfAngleRadOf(radiusAu, distanceAfter)
            if (halfAngle > maxHalfAngleRad) {
                maxHalfAngleRad = halfAngle
                interfererCenterAu = bodyCenterAu
            }
            if (terrain != null) {
                // 扫掠：一帧 3.2 km（200 km/s × 16 ms）比最细地形特征（约 2.5 km）还远，
                // 单点采样会整座山漏过去（见 SurfaceContact.SWEEP_SAMPLES）
                val sample =
                    SurfaceContact.minimumAlong(
                        fromAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu),
                        toAu = DoubleVec3(live.xAu, live.yAu, live.zAu),
                        bodyCenterAu = bodyCenterAu,
                        surfaceRadiusM = surfaceRadiusM,
                        field = terrain,
                    )
                if (SurfaceContact.hasTouchedDown(sample.altitudeM)) {
                    val holdDistanceM = SurfaceContact.holdDistanceM(sample, surfaceRadiusM, terrain)
                    live =
                        SurfaceProximity.snapToDistanceAu(
                            cruise = live,
                            bodyLocalAu = bodyCenterAu,
                            targetDistanceAu = holdDistanceM / SurfaceProximity.METERS_PER_AU,
                        )
                    didSnap = true
                    contactBodyLabel = label
                    contactAltitudeM = sample.altitudeM
                }
            } else {
                val altitude = CelestialDepthCompression.surfaceAltitudeAu(distanceAfter, radiusAu)
                if (SurfaceProximity.shouldSnapToSurface(altitude, radiusAu)) {
                    live = SurfaceProximity.snapOutsideBodyDouble(live, bodyCenterAu, radiusAu)
                    didSnap = true
                    contactBodyLabel = label
                    contactAltitudeM = altitude * SurfaceProximity.METERS_PER_AU
                }
            }
        }

        applyProximity(DoubleVec3.ZERO, centerRadiusAu, terrain = null, surfaceRadiusM = 0.0, label = "主星")
        val planetCenters = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        system.planets.forEachIndexed { index, planet ->
            val center = planetCenters.getOrNull(index) ?: return@forEachIndexed
            val field = terrainFieldOf(planet)
            applyProximity(
                bodyCenterAu = center,
                radiusAu = PlanetLanding.surfaceRadiusAuOf(planet),
                terrain = field,
                surfaceRadiusM = PlanetLanding.profileOf(planet).surfaceRadiusM,
                label = planet.name,
            )
        }
        systemCruise = live
        // 面板「天体」行的次读数：本帧张角最大的那个天体（与干扰判据同一个数）
        contactHalfAngleDegrees = Math.toDegrees(maxHalfAngleRad).toFloat()
        // ---- 逃逸锥：背对挡住视野的那个天体时放行升档（2026-11-03 产品要求）----
        // 半角用 `live`（钳制 / 刷回之后的），否则贴着表面的那一帧会算出"其实还很远"。
        val interferenceActive = SurfaceProximity.shouldForceSublight(maxHalfAngleRad)
        // 船头必须换算到**系内局部**再点积（`escapeConeDot` 的另一半是"船位 − 天体中心"）。
        // 直接拿天球船头点积是跨坐标系比较：实测面向行星却判成"背对"，
        // 圈亮与升档放行全反了（BUG-0018）。换算走 `escapeConeDotFromSkyHeading`，
        // 与画圈用的 `stageDirectionOf` 互为逆 —— 两者不可能再各算一套。
        val escapeDot =
            if (interfererCenterAu != null) {
                SurfaceProximity.escapeConeDotFromSkyHeading(
                    skyHeading = state.headingDirection(),
                    starStageDirection = starDir,
                    shipAu = DoubleVec3(live.xAu, live.yAu, live.zAu),
                    bodyCenterAu = interfererCenterAu,
                )
            } else {
                Double.NEGATIVE_INFINITY
            }
        val escapeCone = interferenceActive && SurfaceProximity.isInEscapeCone(escapeDot)
        session.setSurfaceInterference(interferenceActive, escapeCone)
        // ---- 干扰范围黄色虚线圈：背离最近天体方向的 60° 全角锥边界 ----
        val center = interfererCenterAu
        if (interferenceActive && center != null) {
            // 轴向先算一次给两个消费者：画圈与 `face escape` 调试指令必须同源
            val escapeAxis =
                SystemSkyFromCruise.stageDirectionOf(
                    localDirection =
                        Vec3(
                            (live.xAu - center.x).toFloat(),
                            (live.yAu - center.y).toFloat(),
                            (live.zAu - center.z).toFloat(),
                        ),
                    starStageDirection = starDir,
                )
            lastEscapeAxisStageDirection = escapeAxis
            space?.showEscapeRing(
                axis = escapeAxis,
                halfAngleDegrees = (SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2.0).toFloat(),
                aligned = escapeCone,
            )
        } else {
            lastEscapeAxisStageDirection = null
            space?.clearEscapeRing()
        }
        if (escapeCone != escapeConeLatched && interferenceActive) {
            escapeConeLatched = escapeCone
            Log.i(
                TAG_EDITOR_HOST,
                if (escapeCone) {
                    "SURFACE-GATE: 背对天体，进入逃逸锥（船头·背离=${"%.2f".format(escapeDot)} " +
                        "锥角=${"%.1f".format(SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG)}°）" +
                        "升档放行"
                } else {
                    "SURFACE-GATE: 离开逃逸锥（船头·背离=${"%.2f".format(escapeDot)}），升档重新锁住"
                },
            )
        }
        // ---- 升档锁：按本帧**最大**物理半角判，并锁存到解锁角 ----
        val nearestAltitudeAu = nearestSurfaceAltitudeAu(live, system, centerRadiusAu)
        val upshiftLockedNow = SurfaceProximity.blocksUpshift(maxHalfAngleRad, upshiftLockLatched)
        // 生效值另外叠逃逸锥：锁存仍按原始判据记（回滞不能因为转身被重置）
        session.setUpshiftLocked(upshiftLockedNow && !escapeCone)
        if (upshiftLockedNow != upshiftLockLatched) {
            upshiftLockLatched = upshiftLockedNow
            if (upshiftLockedNow) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 进入天体干扰范围，升档已锁" +
                        "（天体半角=${"%.2f".format(Math.toDegrees(maxHalfAngleRad))}° " +
                        "离表面=${"%.6f".format(nearestAltitudeAu)}AU " +
                        "退出角=${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}° " +
                        "解锁角=${"%.1f".format(SurfaceProximity.CRUISE_REARM_HALF_ANGLE_DEG)}°" +
                        (if (escapeCone) "，已背对天体 → 升档放行" else "") + "）",
                )
            } else {
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 已飞出天体干扰范围，升档恢复" +
                        "（天体半角=${"%.2f".format(Math.toDegrees(maxHalfAngleRad))}° " +
                        "离表面=${"%.6f".format(nearestAltitudeAu)}AU）",
                )
            }
        }
        // 干扰成立 → 任何高于亚光速的档都压下来（含 JUMP_*）。
        // 旧条件 `tier == SUPERCRUISE` 会让"升到行星系跃迁后再撞恒星"整段空转，
        // 见 SurfaceProximity.shouldApplyForcedSublight 与 BUG-0017。
        // **逃逸锥内不压档**（否则刚升上去就被同一帧打回来）；触地刷回照旧压 ——
        // 但只在**没有背对天体**时压：贴着地表却已经掉头朝外，玩家是在起飞，
        // 这时每帧压回亚光速会让船永远离不开地面（见下面的 halt 闸门）。
        val forceSublight =
            SurfaceProximity.shouldForceSublightInCone(interferenceActive, escapeCone) ||
                (didSnap && !escapeCone)
        if (SurfaceProximity.shouldApplyForcedSublight(
                interferenceActive = forceSublight,
                alreadySublight = tier == ThrottleTier.SUBLIGHT,
            )
        ) {
            val tierBefore = tier
            // 跃迁充能 / 途中：先中止时间线，否则档位被压下后 warp 仍认为自己在飞，
            // 下一帧又会按跃迁速度积分（或卡在倒计时窗口里）。
            val abortedWarp =
                if (session.warp.isInTransit || session.warp.isChargingUp) {
                    session.abortWarp()
                } else {
                    false
                }
            session.setTier(ThrottleTier.SUBLIGHT)
            Log.i(
                TAG_EDITOR_HOST,
                "SURFACE-GATE: 受到天体干扰，强制退出${tierBefore.titleZh} → 亚光速" +
                    "（天体半角=${"%.2f".format(Math.toDegrees(maxHalfAngleRad))}° " +
                    "门槛=${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}°" +
                    (if (didSnap) "，表面刷回" else "") +
                    (if (abortedWarp) "，已中止跃迁" else "") + "）",
            )
        }
        if (didSnap) {
            // 亚光速贴着球面：动力学每帧都按杆位重新加速，只归零一次下一帧就回来了，
            // 所以只要还在间隙内就每帧压住。日志只在"进入接触"那一次打，避免刷屏。
            //
            // **背对天体时不再归零**：否则"贴地 → 转身 → 推满"这条逃逸路径会卡死 ——
            // 刷回把船按在壳上、归零把这一帧攒的速度清掉，每帧都从 0 起步；
            // 玩家看到的是"推满油门，离地速度 0，几乎不动"。
            if (!escapeCone) session.haltForwardSpeed()
            if (!surfaceContactLatched) {
                surfaceContactLatched = true
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 触地悬停 天体=${contactBodyLabel ?: "?"} " +
                        "最小离地=${"%.2f".format(contactAltitudeM)}m " +
                        "悬停=${"%.1f".format(SurfaceContact.HOVER_ALTITUDE_M)}m " +
                        (if (escapeCone) "（贴地但已背对天体，允许加速脱离）" else "（表面刷回，前进速度归零）"),
                )
            }
        } else if (surfaceContactLatched && !forceSublight) {
            // 离开间隙且已退出强制亚光速航程：解除锁存，下一次接触还能再报一次
            surfaceContactLatched = false
            Log.i(TAG_EDITOR_HOST, "SURFACE-GATE: 已离开表面间隙，恢复推进")
        }
        val liveDistance = live.distanceToStarAu()
        val bodies = SystemSkyFromCruise.bodiesOf(system, live, starDir)
        arrivedBodies = bodies
        space?.updateCruiseSkyBodies(
            bodies = bodies,
            centerRadiusAu = centerRadiusAu,
            centerDistanceAu = liveDistance,
            arrivalDistanceAu = arrivalAu,
            system = system,
            cruise = live,
        )
        space?.setCenterBodyVisible(true)
        // 中央恒星的**眩光**（视觉适应）：远处是一个比本体大一圈的圆形平面光源，
        // 靠近时放大 + 变暗（同一份光通量摊到更大面积），恒星角径到 2°、换成 3D 恒星球时淡出。
        // 只有 `STAR` 才画 —— 行星 / 黑洞没有"刺眼"这一说，`StarGlareModel` 也只对恒星光球成立。
        //
        // 光斑方向取 `bodies.first()`（主星）而**不是**另外算一遍：窗外画的是哪一颗，
        // 眩光就必须盖在哪一颗上（BUG-0057 的教训：两套数据源画同一件事必然错位）。
        val starBody = bodies.firstOrNull()
        val starGlare =
            if (starBody != null && system.centerKind == SystemCenterKind.STAR) {
                StarGlareModel.glareOf(
                    physicalHalfAngleDeg = starBody.halfAngleDegrees,
                    temperatureK = system.centerTemperatureK.toFloat(),
                )
            } else {
                null
            }
        if (starBody != null && starGlare != null) {
            space?.showStarGlare(starBody.direction, starGlare)
        } else {
            space?.clearStarGlare()
        }
        // ---- 舱内平行光（阶段 A）：窗外那颗主星在舱内投下真实光照 ----
        // 方向复用 `starDir`（`SystemSkyFromCruise.bodiesOf` 输入的同一个方向），
        // 强度 / 颜色按中心天体光度、色温与船距算。
        //
        // **只有恒星才开灯**：行星 / 黑洞没有可观光通量（反射光在 3D 预算里忽略），
        // 这种情况下窗框退回 `emissive` 兜底，比"被行星照亮"更符合直觉（KB：舱内亮度不随暗天体变化）。
        val hasStarCenter = system.centerKind == SystemCenterKind.STAR
        updateSystemLight(
            system = system,
            starStageDirection = if (hasStarCenter) starDir else null,
            distanceAu = liveDistance,
        )
        advanceSurfaceShellBand(bodies, live, system)
        // 行星轨道线：按**船位 + 半长轴**投影，与窗外行星同源 ⇒ 线永远穿过行星。
        // 重建判据是"视角变化量"而不是"锁定变了没有"（`OrbitRingRefreshGate`）：
        // 船在超巡时轨道线整体形状会变，只比锁定会让线停在旧船位上。
        //
        // 锁定的行星那条换亮一档 + 粗一档（`orbitRingStyleOf`），其余保持背景亮度。
        // 星体目标只在本系内才有意义，所以这里读 `warpTarget()` 的**行星**那一种：
        // 锁定恒星 / 上层结构时轨道线一律走普通样式。
        val lockedPlanetName =
            session.warpTarget()
                ?.takeIf { it.kind == WarpTargetKind.PLANET }
                ?.name
        refreshOrbitRings(
            system = system,
            cruise = live,
            starStageDirection = starDir,
            lockedPlanetName = lockedPlanetName,
        )
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, liveDistance))
    }

    /**
     * 按当前船位重建行星轨道线（**唯一入口**）。
     *
     * ## 为什么收成一个方法
     *
     * 三条路径都要画同一批线：到站预装、调试摆位、超巡每帧。三条路径各自算一遍的话，
     * "用哪个船位 / 哪个锁定名"必然在某一条上写错 —— 而错的后果是"线穿过行星"这条
     * 硬承诺悄悄失效，画面上只是"线歪了一点"，很难归因。
     *
     * 记账也在这里：`OrbitRingRefreshGate` 判"要重建"时先记账再返回 true，
     * 调用方拿不到"判定了但不记账"的中间态（BUG-0023 的教训）。
     *
     * @param system 行星系
     * @param cruise 用来投影的船位（AU）
     * @param starStageDirection 主星天球方向（与 `SystemSkyFromCruise.bodiesOf` 同一个）
     * @param lockedPlanetName 锁定行星的名字；`null` = 无锁定
     * @param force true = 跳过判据直接重建（到站 / 调试摆位这类"船位刚被外部改写"的场合）
     */
    private fun refreshOrbitRings(
        system: com.spacetraveler.universe.PlanetarySystem,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
        lockedPlanetName: String?,
        force: Boolean = false,
    ) {
        val space = space ?: return
        val ringCount = system.planets.size
        if (ringCount <= 0) {
            space.clearOrbitRings()
            orbitRingRefresh.reset()
            return
        }
        if (!force && !orbitRingRefresh.shouldRefresh(cruise, lockedPlanetName, ringCount)) return
        space.showOrbitRings(
            SystemOrbitRings.pathsOf(
                system = system,
                cruise = cruise,
                starStageDirection = starStageDirection,
                lockedPlanetName = lockedPlanetName,
            ),
        )
        // `force` 路径跳过了 `shouldRefresh`，也就跳过了它的记账；不在这里补一笔，
        // 账本会一直停在"没画过"⇒ 下一帧又整片重建一次，且状态日志里的条数永远是 0。
        if (force) orbitRingRefresh.markDrawn(cruise, lockedPlanetName, ringCount)
    }

    /**
     * 推进 **T2 曲壳带**：把窗外最大那颗天体投影成一张逐纹素光栅化的窗面图像。
     *
     * ## 为什么这一带不能继续用球面代理
     *
     * T1 的球面代理受"球心不许出天球壳"限制，舷窗 1.2×0.8 m 时最多画到约 **27.7°** 半角
     * （`PortholeSpace.surfaceShellHandoverDeg` = `maxFaithfulHalfAngleDeg`）。
     * 再往里，球面代理只能回收角径 —— 玩家看到"天体不再变大，只有花纹在变"。
     * 真实 60° 以上是**铺满整窗的地表**，球面代理只能画出一个远处的球。
     *
     * ## 判据与回滞
     *
     * 进入用 `PortholeSpace.surfaceShellHandoverDeg()`（**房间尺度算出来的保角径上限**，
     * 实测 27.7°，不是固定的 60°），退出用该阈值减 `BAND_HYSTERESIS_DEG`（2°）。
     * 60° 仍是物理分带边界（`SurfaceBandSpec.T1_T2_BOUNDARY_DEG`）与升档锁判据，
     * 两者语义不同：一个问"该怎么画"，一个问"算哪一带、能不能升档"。
     *
     * ## 超过 85° 之后怎么办
     *
     * T3（真实分块地形）尚未实现；继续用同一套逐纹素投影是正确的降级：
     * 射线-球面求交在 90° 附近依然成立，只是纹素地距更小、地表细节更满。
     *
     * @param bodies 本帧的天体列表（主星在前）
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     */
    private fun advanceSurfaceShellBand(
        bodies: List<SkyBody>,
        live: SystemCruiseState,
        system: PlanetarySystem,
    ) {
        val space = space ?: return
        // 判据必须用**物理**半角：SkyBody.halfAngleDegrees 是"显示用"的，被截在
        // MAX_HALF_ANGLE_DEG = 60°。拿它当判据等于"只要显示被截住就进带" ——
        // 今天刚好与边界同值，但把那个上限一改（比如抬到 85°）就再也不会进 T2。
        val geometry = widestSurfaceBandGeometryOf(bodies, live, system)
        if (geometry == null) {
            surfaceShellBandLatched = false
            space.hideSurfaceView()
            return
        }
        val degrees = geometry.halfAngleDegrees
        // 进入阈值不是固定的 60°：球面代理的保角径上限取决于**房间尺度**
        // （眼到窗 + 天球壳深），到那个角再往里代理只会"天体不再变大"。
        // 60° 是物理分带 / 升档锁的边界，两者语义不同（见 `surfaceShellHandoverDeg`）。
        val enterDegrees = space.surfaceShellHandoverDeg()
        val exitDegrees = enterDegrees - SurfaceBandSpec.BAND_HYSTERESIS_DEG
        val active =
            if (surfaceShellBandLatched) {
                degrees >= exitDegrees
            } else {
                degrees >= enterDegrees
            }
        if (!active) {
            if (surfaceShellBandLatched) {
                space.hideSurfaceView()
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-BAND: 退出曲壳带 天体=${geometry.body.label} 半角=${"%.2f".format(degrees)}°" +
                        "（退出阈值=${"%.0f".format(exitDegrees)}°）",
                )
            }
            surfaceShellBandLatched = false
            return
        }
        val painter =
            buildSurfaceViewPainter(geometry, system)
                ?: run {
                    // 构造失败（未知类型 / 退化方向）：退回球面代理，不要留一块黑窗
                    space.hideSurfaceView()
                    surfaceShellBandLatched = false
                    return
                }
        if (!surfaceShellBandLatched) {
            Log.i(
                TAG_EDITOR_HOST,
                "SURFACE-BAND: 进入曲壳带 天体=${geometry.body.label} 类型=${geometry.body.kind.label} " +
                    "半角=${"%.2f".format(degrees)}°（进入阈值=${"%.0f".format(enterDegrees)}°）",
            )
        }
        surfaceShellBandLatched = true
        space.showSurfaceView(painter, geometry.body.label)
    }

    /**
     * 为 T2 曲壳带选一个地表着色器。
     *
     * | 目标 | 着色器 | 半径 / 眼距 |
     * | --- | --- | --- |
     * | 行星（岩质 / 冰质） | `TerrainSurfacePainter` | `R⊕` 换算成米 |
     * | 行星（气巨 / 冰巨） | `GasGiantSurfacePainter` | 同上（云顶当表面） |
     * | 中心天体（恒星 / 中子星） | `PhotosphereSurfacePainter` | 太阳半径换算成米 |
     * | 中心天体（黑洞） | **不接管** | 吸积盘不是球面，光球画法会得到"发黑光的球" |
     *
     * ## 为什么用**物理**半径与**物理**眼距
     *
     * T2 的带限门槛是物理尺度（山脉 2.5 km、米粒 1,000 km）。用渲染米会让
     * "离地 5 km"被当成"离地 5 渲染米"，细节在完全错误的高度淡入。
     *
     * @return 着色器；无法表达时返回 null（调用方退回球面代理）
     */
    private fun buildSurfaceViewPainter(
        geometry: SurfaceBandGeometry,
        system: PlanetarySystem,
    ): SurfaceViewPainter? {
        val planet = geometry.planet
        if (planet != null) {
            // 表面类别 → 视觉档只有一处映射（`landingProfileOf`）：T2 着色器的半径必须与
            // 逼停 / 刷回用的最低带半径是同一个数 —— 差一层的话地平线与停止位置会对不上。
            val profile = PlanetLanding.profileOf(planet)
            return PlanetSurfaceView.painter(
                kind = PlanetLanding.surfaceKindOf(planet),
                body = PlanetLanding.bodyScaleOf(planet).copy(radiusM = profile.surfaceRadiusM),
                centerDirectionUnit = geometry.centerDirection,
                eyeDistanceM = geometry.distanceAu * METERS_PER_AU,
            )
        }
        // 中心天体：只有恒星 / 中子星有可表达的球面；黑洞的"表面"是吸积盘
        val surface = centerBodySurfaceOf(geometry.body, starSeedOf(geometry.body.label)) ?: return null
        if (surface.style == CenterBodySurfaceStyle.ACCRETION_SHADOW) return null
        return PhotosphereSurfacePainter(
            appearance = surface.appearance,
            radiusM = geometry.radiusAu * METERS_PER_AU,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            centerDirectionUnit = geometry.centerDirection,
            eyeDistanceM = geometry.distanceAu * METERS_PER_AU,
        )
    }

    /**
     * 挑出本帧**物理半角最大**的天体，并给出 T2 判据与着色器需要的几何。
     *
     * ## 为什么不能直接用 `SkyBody.halfAngleDegrees`
     *
     * 那个值是**显示**半角：`SystemSkyLayout.displayHalfAngleDegrees` 会把它截到
     * `MAX_HALF_ANGLE_DEG = 60°`（impostor / 球面代理能画多大）。用它当"该不该进 T2"
     * 的判据，等于把"画法上限"当成"物理张角"——今天两者在 60° 同值，看不出问题；
     * 一改上限（例如 T3 之后抬到 85°）就会变成"永远不进 T2"或"提前进 T2"。
     *
     * 这里按真实半径与真实距离算：`θ = asin(R / d)`。
     *
     * ## 为什么不先建 painter 再比大小
     *
     * painter 的构造要建高度场（`TerrainHeightField.forBody`），每帧对每颗天体建一次
     * 就是每帧十几次分配。判据只需要两个标量，所以先比再建。
     *
     * @param bodies 本帧的天体列表（主星在前）
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     * @return 物理半角最大的天体几何；没有可用天体时返回 `null`
     */
    private fun widestSurfaceBandGeometryOf(
        bodies: List<SkyBody>,
        live: SystemCruiseState,
        system: PlanetarySystem,
    ): SurfaceBandGeometry? {
        var best: SurfaceBandGeometry? = null
        for (body in bodies) {
            val geometry = surfaceBandGeometryOf(body, live, system) ?: continue
            if (best == null || geometry.halfAngleDegrees > best.halfAngleDegrees) best = geometry
        }
        return best
    }

    /**
     * 一颗天体在这一帧的**物理**几何（半径 / 距离 / 球心方向）。
     *
     * @param body 天体（`SkyBody.label` 与行星名一致；不在行星表里就按中心天体处理）
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     * @return 几何；方向退化、距离非法、或既不是行星也不是中心天体时返回 `null`
     */
    private fun surfaceBandGeometryOf(
        body: SkyBody,
        live: SystemCruiseState,
        system: PlanetarySystem,
    ): SurfaceBandGeometry? {
        val direction = body.direction.toDoubleVec3()
        if (direction.lengthSquared() < 0.5) return null
        val centerDirection = direction.normalized()
        val planetIndex = system.planets.indexOfFirst { it.name == body.label }
        if (planetIndex >= 0) {
            val planet = system.planets[planetIndex]
            val center = SystemSkyFromCruise.planetCentersLocalAu(system).getOrNull(planetIndex) ?: return null
            val ship = live.positionAu()
            val dx = (ship.x - center.x).toDouble()
            val dy = (ship.y - center.y).toDouble()
            val dz = (ship.z - center.z).toDouble()
            val distanceAu = sqrt(dx * dx + dy * dy + dz * dz)
            if (!(distanceAu > 0.0)) return null
            val radiusAu = PlanetLanding.surfaceRadiusAuOf(planet)
            return SurfaceBandGeometry(body, planet, radiusAu, distanceAu, centerDirection)
        }
        // 中心天体：半径取行星系那条唯一真值（与 painter 用同一个数）
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val distanceAu = live.distanceToStarAu()
        if (!(distanceAu > radiusAu)) return null
        return SurfaceBandGeometry(body, planet = null, radiusAu = radiusAu, distanceAu = distanceAu, centerDirection = centerDirection)
    }

    private fun handleWarpExit(session: FlightSession) {
        // 先取空两条队列：都没有就直接返回，别去读状态（本帧可能只是刷新帧）
        val arrivals = session.drainArrivals()
        val voidExits = session.drainVoidExits()
        if (arrivals.isEmpty() && voidExits.isEmpty()) return
        // 每条记录自带**抵达那一刻**的停靠姿态；不要改用 session.state.value ——
        // 油门没松时本帧剩下的子步会重新加速，帧末速度已经不是"到站那一刻"的了
        for (record in arrivals) showArrivalOf(record)
        // 退出跃迁的"减速抖动"（AC 幅频）与天体放大同帧开始。放在这里而不是 `updateShake`
        // 里是因为本帧后面还会记一次"档位切到超巡"，那会覆盖掉这次抖动 —— 见 `updateShake`
        if (arrivals.isNotEmpty()) pendingArrivalShake = true
        // 空中退出排在抵达之后处理：它只会发生在"已经在跃迁途中"的时候，
        // 与抵达不可能是同一条路径（抵达会清掉目标并重新充能，充能要 3 s）
        for (record in voidExits) showVoidExitOf(record, session.warpTarget())
        // 层级链打一行：HUD 上的"所在 团 / 星系 / 行星系 / 星体"就是这一份，
        // 进不了画面时（KB C20）靠这行判断"到站后层级有没有跟上"
        Log.i(TAG_EDITOR_HOST, "LOCATION-CHAIN: ${buildLocationChain(session.location).readout}")
        // 层级变了就可能换窗外剖面：抵达 = 进了某个星系（照片档），
        // 空中退出 = 回到虚空（团内虚空 / 团外深空）
        if (arrivals.isNotEmpty()) {
            applySkyProfileOf(session, "抵达")
        } else {
            applySkyProfileOf(session, "空中退出")
        }
    }

    /**
     * 按**所在层级**切换窗外剖面（照片档 ⇄ 程序化档 ⇄ 虚空档）。
     *
     * ## 什么时候会变
     *
     * 只有两处会改 `WarpLocation`：抵达（落进某个星系的行星系）与空中退出（截断层级）。
     * 所以本函数也只在这两个事件的收尾处调用 —— 剖面是**层级**的属性，
     * 飞船在同一个层级里怎么飞都不换天。
     *
     * ## 为什么也走背景闪光
     *
     * 换剖面要同时改四样东西：底图（照片 ↔ 程序化天图 ↔ 黑）、星点层（显示 ↔ 关闭）、
     * 深空亮度（×1.0 ↔ ×1.6）、深空层 / 团成员星系层（显示 ↔ 关闭 ↔ 显示）。
     * 其中"底图 + 星点"是同帧可见的突变，露出来就是"天闪了一下"。
     * 复用阶段 B 的闪光壳（抬盖 0.12 s → 换 → 揭盖 0.18 s）比另做一套淡入便宜。
     *
     * ## 上一轮还没走完怎么办
     *
     * 0.3 s 窗口内两次事件（罕见，但调试钻取的压缩帧会）→ 第二次直接立即执行。
     * 剖面是**当前层级**的真相，晚 0.3 s 生效比"停在错的剖面"好。
     *
     * @param session 飞行会话（只读 [FlightSession.location]）
     * @param reason 触发来源（`开局` / `抵达` / `空中退出`），只进日志
     */
    private fun applySkyProfileOf(session: FlightSession, reason: String) {
        val profile = skyProfileOf(session.location)
        // 程序化档的天图是"这一片天"的全部内容，换个星系就必须换一张：
        // 所以判重不能只比剖面，还要比它对应的星系 id
        val proceduralGalaxyId =
            if (profile.usesProceduralBackdrop) session.location.galaxyId else null
        val previous = appliedSkyProfile
        if (profile == previous && proceduralGalaxyId == appliedProceduralGalaxyId) return
        appliedSkyProfile = profile
        appliedProceduralGalaxyId = proceduralGalaxyId
        // 烘焙是秒级 CPU 活：请求要**在闪光之前**发出，那 0.3 s 也能白赚一段
        proceduralGalaxyId?.let { GalaxySkyTextureCache.request(it) }
        // 开局本来就是照片档：窗外那张贴图已经绑好了，再闪一次只是白闪 0.3 s
        if (previous == null && profile == SkyProfile.PHOTO) {
            Log.i(TAG_EDITOR_HOST, "SKY-PROFILE: 开局为${profile.label}（$reason）")
            return
        }
        val galaxies = if (profile == SkyProfile.VOID) voidGalaxiesOf(session.location) else emptyList()
        val apply = { applySkyProfileNow(profile, galaxies, proceduralGalaxyId) }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) apply()
        Log.i(
            TAG_EDITOR_HOST,
            "SKY-PROFILE: ${previous?.label ?: "-"} -> ${profile.label}（$reason）" +
                " 所在=${session.location.describe()} 团成员星系=${galaxies.size}" +
                " 天图星系=${proceduralGalaxyId ?: "-"} " +
                "闪光切换=$accepted 深空亮度=×${"%.2f".format(profile.deepSkyBrightnessScale)}",
        )
    }

    /**
     * 把一档剖面的**视觉状态**一次性写到窗外（必须同帧做完，不能分帧）。
     *
     * 各步顺序有意为之：
     *
     * 1. 星点层 / 深空层开关 —— 只改可见性，最便宜；
     * 2. 深空亮度 —— 会重建 2068 个天体的顶点色（毫秒级）；
     * 3. 底图 —— 照片 / 黑底都是现成的；程序化天图若还没烘好就**保留当前底图**；
     * 4. 团成员星系 —— 首次进虚空要 `createWithMeshModel`（约 0.5 s），
     *    放在最后是为了"即使它失败，前三步也已经生效"，窗外不会是半黑半亮。
     *
     * @param profile 要应用到的剖面
     * @param galaxies 虚空档的团成员星系（其它档传空列表）
     * @param proceduralGalaxyId 程序化档要显示的是哪个星系的天；其它档传 `null`
     */
    private fun applySkyProfileNow(
        profile: SkyProfile,
        galaxies: List<VoidGalaxy>,
        proceduralGalaxyId: String? = null,
    ) {
        val space = space ?: return
        space.setStarCatalogVisible(profile.usesStarCatalog)
        space.setDeepSkyVisible(profile.usesDeepSky)
        space.setDeepSkyBrightness(profile.deepSkyBrightnessScale)
        when {
            profile == SkyProfile.VOID -> {
                space.replaceSkyTexture(sharedVoidSkyTexture())
                space.showVoidGalaxies(galaxies)
            }
            profile.usesProceduralBackdrop -> {
                space.clearVoidGalaxies()
                if (proceduralGalaxyId == null) {
                    // 理论上不会发生（程序化档 = 在某个星系内）；宁可留一张旧天，也不换黑屏
                    pendingProceduralGalaxyId = null
                    Log.w(TAG_EDITOR_HOST, "SKY-PROFILE: 程序化档没有星系 id，保留当前底图")
                } else if (bindProceduralSkyTexture(space, proceduralGalaxyId)) {
                    pendingProceduralGalaxyId = null
                } else {
                    // 天图还在后台烘：先保留上一张（照片档那张），等烘好再走一次闪光换过去。
                    // 绝不先换黑底再等图 —— 那等于让玩家看一眼"天空施工中"。
                    pendingProceduralGalaxyId = proceduralGalaxyId
                    GalaxySkyTextureCache.request(proceduralGalaxyId)
                }
            }
            else -> {
                // 照片贴图可能还没到（首次 supplyAssets 之前）：那就留着当前贴图，等它到了再绑
                texture?.let { space.replaceSkyTexture(it) }
                // 先让材质改指照片，再关程序化天图；顺序反了会有一帧采样到已释放的纹理
                closeProceduralSkyTexture()
                space.clearVoidGalaxies()
                pendingProceduralGalaxyId = null
            }
        }
        Log.i(
            TAG_EDITOR_HOST,
            "SKY-PROFILE: 已应用${profile.label} 照片底=${profile.usesPhotoBackdrop}" +
                " 星点=${profile.usesStarCatalog} 深空=${profile.usesDeepSky}" +
                " 星系=${galaxies.size} 天图星系=${proceduralGalaxyId ?: "-"}" +
                " 等天图=${pendingProceduralGalaxyId ?: "-"}",
        )
    }

    /**
     * 把某个星系的程序化天图绑到窗外；还没烘好 / 注册失败时返回 `false`。
     *
     * ## 为什么由组合根注册
     *
     * 烘焙在后台线程（[GalaxySkyTextureCache]），而 `TextureResource.create`
     * **必须在渲染线程**（会注册 GPU 资源，见 `VoidSkyBackdrop`）：两边职责不同，
     * 所以本函数只在帧循环 / 闪光回调里被调用。
     *
     * ## 换图顺序
     *
     * 先绑新图、再关旧图：材质还指着旧图时 `close()` 会让这一帧采样到已释放的纹理。
     * 照片贴图**不在这里关** —— 它的所有权在调用方（同一张还给穹顶用）。
     *
     * @param space 当前窗外的宇宙（必须还是本类正在用的那一个）
     * @param galaxyId 要显示的星系 id
     * @return true = 窗外已换成该星系的天图
     */
    private fun bindProceduralSkyTexture(space: PortholeSpace, galaxyId: String): Boolean {
        // 允许失败后重试一次（2026-11-03：避免「到站仍是旧天、再加速才换」）
        if (proceduralSkyFailedGalaxyId == galaxyId && proceduralSkyRetryGalaxyId == galaxyId) {
            Log.w(TAG_EDITOR_HOST, "GALAXY-SKY: bind fail（已重试）星系=$galaxyId")
            return false
        }
        val existing = proceduralSkyTexture
        if (existing != null && proceduralSkyGalaxyId == galaxyId) {
            space.replaceSkyTexture(existing)
            Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: bind ok（复用）星系=$galaxyId")
            return true
        }
        val bitmap = GalaxySkyTextureCache.takeReady(galaxyId) ?: return false
        if (DEBUG_PROCEDURAL_SKY_DEMO) dumpGalaxySkyBitmap(bitmap, galaxyId)
        val created =
            try {
                TextureResource.create(bitmap)
            } catch (error: Throwable) {
                Log.w(
                    TAG_EDITOR_HOST,
                    "GALAXY-SKY: bind fail 星系=$galaxyId -> ${error.message}（保留当前底图，可再试一次）",
                )
                null
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        if (created == null) {
            if (proceduralSkyFailedGalaxyId == galaxyId) {
                proceduralSkyRetryGalaxyId = galaxyId
            } else {
                proceduralSkyFailedGalaxyId = galaxyId
                // 清失败标记前允许下一帧再 request：缓存可能仍有位图
                GalaxySkyTextureCache.request(galaxyId)
            }
            return false
        }
        space.replaceSkyTexture(created)
        closeProceduralSkyTexture()
        proceduralSkyTexture = created
        proceduralSkyGalaxyId = galaxyId
        proceduralSkyFailedGalaxyId = null
        proceduralSkyRetryGalaxyId = null
        Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: bind ok 星系=$galaxyId")
        return true
    }

    /**
     * 关掉本类持有的程序化天图（幂等）。
     *
     * 只关 GPU 贴图，不清 [GalaxySkyTextureCache] 的 CPU 缓存：
     * 同一对星系之间来回飞时，重新烘焙一次是秒级浪费。
     */
    private fun closeProceduralSkyTexture() {
        val previous = proceduralSkyTexture ?: return
        proceduralSkyTexture = null
        proceduralSkyGalaxyId = null
        runCatching { previous.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "GALAXY-SKY: 释放程序化天图失败 -> ${it.message}") }
    }

    /**
     * 把烘焙好的天图导出成 PNG（只在 [DEBUG_PROCEDURAL_SKY_DEMO] 打开时调用）。
     *
     * ## 为什么需要它
     *
     * 空间层截图抓不到窗外画面（KB C20），而"这张天图长什么样"恰恰是阶段 D
     * 唯一无法从日志判断的东西：角距、消光、亮度都能打数字，**有没有一条带**
     * 只能看图。所以在注册 GPU 之前把同一张位图落盘，`adb pull` 出来直接看。
     *
     * 产品构建里调用点被编译期常量关掉，不会产生任何文件。
     *
     * @param bitmap 即将注册的位图（本函数不回收它）
     * @param galaxyId 星系 id（进文件名，便于对照日志）
     */
    private fun dumpGalaxySkyBitmap(bitmap: Bitmap, galaxyId: String) {
        runCatching {
            val directory = File(appContext.getExternalFilesDir(null), "galaxy-sky").apply { mkdirs() }
            val safeName = galaxyId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(directory, "galaxy-sky-$safeName.png")
            FileOutputStream(file).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
            Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: [调试] 天图已导出 ${file.absolutePath}")
        }.onFailure {
            Log.w(TAG_EDITOR_HOST, "GALAXY-SKY: [调试] 天图导出失败 -> ${it.message}")
        }
    }

    /**
     * 跃迁天空交接：预烘、窗口期提交程序化天、途中远方星系 impostor。
     *
     * 见 `WarpSkyHandoff` 与 `sky-backdrop-and-approach.md` §1.5。
     *
     * @param session 飞行会话
     */
    private fun advanceWarpSkyHandoff(session: FlightSession) {
        val landing = session.predictedLanding
        val target = session.warpTarget()
        val destinationGalaxyId =
            landing?.location?.galaxyId ?: target?.let { destinationGalaxyIdOf(it) }
        val destinationDirection = landing?.centerDirection ?: target?.direction
        val decision =
            WarpSkyHandoff.decide(
                currentGalaxyId = session.location.galaxyId,
                destinationGalaxyId = destinationGalaxyId,
                destinationDirection = destinationDirection,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = session.warp.isInTransit,
                isWithinCaptureWindow = session.warp.isWithinCaptureWindow,
                overshot = session.warp.overshot,
                matchingSecondsLeft = session.warp.matchingSecondsLeft,
                alreadyAppliedProceduralGalaxyId = appliedProceduralGalaxyId,
            )
        decision.prefetchGalaxyId?.let { GalaxySkyTextureCache.request(it) }

        val impostor = decision.approachImpostor
        if (impostor != null) {
            space?.showVoidGalaxies(listOf(approachVoidGalaxyOf(impostor)))
            warpApproachImpostorGalaxyId = impostor.galaxyId
        } else {
            clearWarpApproachImpostorIfNeeded()
        }

        val commitId = decision.commitProceduralGalaxyId ?: return
        if (warpSkyCommitRequestedGalaxyId == commitId) return
        commitDestinationProceduralSkyAtWindow(commitId)
    }

    /**
     * 把途中 impostor 描述摊成一颗 [VoidGalaxy]（复用虚空档网格，不是第二张天球）。
     *
     * @param impostor [WarpSkyHandoff] 的占位描述
     */
    private fun approachVoidGalaxyOf(impostor: WarpSkyHandoff.ApproachImpostor): VoidGalaxy {
        val tint = GalacticSkyLayout.tintOfGalaxy(impostor.galaxyId)
        val morphology = GalacticSkyLayout.morphologyOfGalaxy(impostor.galaxyId)
        return VoidGalaxy(
            direction = impostor.direction,
            halfAngleDegrees = impostor.halfAngleDegrees,
            tileIndex = galaxyTileOf(morphology),
            red = tint.red * 0.85f,
            green = tint.green * 0.85f,
            blue = tint.blue * 0.85f,
            label = impostor.galaxyId,
        )
    }

    /**
     * 清掉跃迁途中挂上的远方星系 impostor（不碰虚空档团成员）。
     */
    private fun clearWarpApproachImpostorIfNeeded() {
        if (warpApproachImpostorGalaxyId == null) return
        if (appliedSkyProfile != SkyProfile.VOID) {
            space?.clearVoidGalaxies()
        }
        warpApproachImpostorGalaxyId = null
    }

    /**
     * 10 s 退出窗口一开始：提交目标星系程序化天（闪光换底）。
     *
     * 与抵达后的 [applySkyProfileOf] 共用 [applySkyProfileNow]；若已换过同一星系则早退。
     *
     * @param galaxyId 目标星系 id
     */
    private fun commitDestinationProceduralSkyAtWindow(galaxyId: String) {
        if (appliedSkyProfile == SkyProfile.PROCEDURAL && appliedProceduralGalaxyId == galaxyId) {
            warpSkyCommitRequestedGalaxyId = galaxyId
            return
        }
        appliedSkyProfile = SkyProfile.PROCEDURAL
        appliedProceduralGalaxyId = galaxyId
        warpSkyCommitRequestedGalaxyId = galaxyId
        GalaxySkyTextureCache.request(galaxyId)
        clearWarpApproachImpostorIfNeeded()
        val apply = {
            applySkyProfileNow(SkyProfile.PROCEDURAL, emptyList(), galaxyId)
        }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) {
            // 闪光忙：先标 pending，等 applyPendingProceduralSky / 下一帧再闪
            pendingProceduralGalaxyId = galaxyId
            apply()
        }
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-SKY: 窗口期提交程序化天 星系=$galaxyId 闪光切换=$accepted",
        )
    }

    /**
     * 每帧把"该烘的天图"排进后台队列。
     * 只要已经锁定了跃迁目标，就知道要进哪个星系 —— 于是可以在充能 / 跃迁的那几秒里
     * 先把天图烘好，抵达时只剩一次 GPU 注册（亚帧级）。
     *
     * **只预烘、不改任何视觉状态**：当前窗外内容仍然由 [appliedSkyProfile] 决定。
     * （[advanceWarpSkyHandoff] 也会预烘；本函数保留给未走交接机的路径，如演示开关。）
     *
     * @param session 飞行会话（只读锁定目标与所在层级）
     */
    private fun prefetchProceduralSky(session: FlightSession) {
        val target = session.warpTarget() ?: return
        val galaxyId = destinationGalaxyIdOf(target) ?: return
        // 母星系有真实照片，不必烘
        if (galaxyId == HomeGalaxy.ID) return
        GalaxySkyTextureCache.request(galaxyId)
    }

    /**
     * 跃迁目标所属的星系 id（用于预烘天图）。
     *
     * 只有两种目标能定出星系：星系本身，以及它下面的行星系（`parentId` 就是星系）。
     * 星系团与星体返回 `null` —— 前者落在虚空，后者不改变所在层级。
     *
     * @param target 当前锁定的跃迁目标
     */
    private fun destinationGalaxyIdOf(target: WarpTarget): String? =
        when (target.kind) {
            WarpTargetKind.GALAXY -> target.id
            WarpTargetKind.PLANETARY_SYSTEM -> target.parentId
            else -> null
        }

    /**
     * 程序化天图烘好后，在**盖满那一帧**把它换到窗外（每帧一次，空跑很便宜）。
     *
     * 为什么不直接换：新贴图首次绑定要上传，且"换一片天"本身是可见突变 ——
     * 与画质切换共用同一条闪光路径（`requestSkySwap`），玩家看到的是过曝后的新天。
     */
    private fun applyPendingProceduralSky() {
        if (appliedSkyProfile?.usesProceduralBackdrop != true) return
        val galaxyId = pendingProceduralGalaxyId ?: return
        // 请求可能已经过期（0.3 s 窗口里又到了别的星系）：过期就丢，绝不把旧天换上去。
        // 判据用**已应用的剖面**而不是 `flight.location`：演示开关与场景重建都只改前者，
        // 拿飞行会话比会让待换的天图被误判为过期而丢掉
        if (appliedProceduralGalaxyId != galaxyId) {
            pendingProceduralGalaxyId = null
            return
        }
        if (!GalaxySkyTextureCache.isReady(galaxyId)) return
        if (proceduralSkySwapQueued) return
        val accepted =
            requestSkySwap(
                onAbandoned = { proceduralSkySwapQueued = false },
            ) {
                proceduralSkySwapQueued = false
                // 闪光期间层级可能又变了（0.3 s 窗口内的第二次事件）：以**当前剖面**为准，
                // 过期就什么都不做，绝不把旧星系的天绑回去
                if (appliedSkyProfile?.usesProceduralBackdrop != true ||
                    appliedProceduralGalaxyId != galaxyId
                ) {
                    pendingProceduralGalaxyId = null
                    return@requestSkySwap
                }
                val live = space ?: return@requestSkySwap
                pendingProceduralGalaxyId = null
                if (bindProceduralSkyTexture(live, galaxyId)) {
                    Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: 闪光期间已换上程序化天图 星系=$galaxyId")
                } else {
                    Log.w(
                        TAG_EDITOR_HOST,
                        "GALAXY-SKY: 天图已烘好但未能绑定 星系=$galaxyId（保留当前底图）",
                    )
                }
            }
        // 上一次切换还在走：下一帧再试（待换的图仍留在缓存里）
        if (!accepted) return
        proceduralSkySwapQueued = true
        Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: 天图就绪，等待闪光换底 星系=$galaxyId")
    }

    /**
     * 当前所在星系团的成员星系（虚空档的天图内容）。
     *
     * 团外深空（`clusterId == null`）返回**空列表**而不是"最近的团"：
     * 那时玩家周围几百 Mpc 里没有任何"这个团的其他星系"，凭空补几个是最容易看穿的假。
     *
     * @param location 飞船所在层级（只读）
     * @return 摊好的成员星系；拿不到团或团没有成员时为空
     */
    private fun voidGalaxiesOf(location: WarpLocation): List<VoidGalaxy> {
        val clusterId = location.clusterId ?: return emptyList()
        val cluster = warpTargeting?.targetById(clusterId) ?: return emptyList()
        val members = ProceduralUniverse.galaxiesOf(cluster)
        return VoidSkyLayout.galaxiesOf(cluster, members)
    }

    /**
     * 展示一次**空中退出**：飞船没到目标就跳出跃迁，停在虚空。
     *
     * ## 必须清掉上一处抵达的天体层
     *
     * 抵达时挂上去的天体（中心天体 + 行星）属于**上一个**行星系。
     * 空中退出后飞船已经在星际 / 星系际虚空里，那些天体不在视野内了。
     * 不清的表现是"飞到虚空了，窗外还挂着刚才那个恒星系的行星" —— 最明显的穿帮。
     *
     * 因此这里做三件事：清窗外天体、清星体锁定候选（虚空里没有可锁的星体）、
     * 面板改成"跃迁中断"。
     *
     * @param record 空中退出记录（退出那一刻的状态 + 截断后的层级）
     * @param nextTarget 会话当前锁定目标（退出后可能已经重新捕获，仅用于日志）
     */
    private fun showVoidExitOf(record: VoidExitRecord, nextTarget: WarpTarget?) {
        arrivedSystem = null
        arrivedBodies = emptyList()
        // 虚空里没有任何"已加载好的天体"：下一次跃迁要从头预加载
        preloadedSystemId = null
        arrivalBodyPreload.clearActive()
        systemCruise = null
        cruiseStarDirection = null
        cruiseSystem = null
        cruiseArrivalDistanceAu = 0.0
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        terrainFieldsByPlanetName.clear()
        warpSkyCommitRequestedGalaxyId = null
        clearWarpApproachImpostorIfNeeded()
        flight?.setSystemBodies(emptyList())
        space?.clearWarpExitBeacon()
        space?.clearOrbitRings()
        space?.clearSkyBodies()
        val where = record.location.describe()
        arrivalHeadline =
            "跃迁中断 · 未抵达 ${record.target?.name ?: "目标"}，停在$where（可继续跃迁）"
        Log.i(
            TAG_EDITOR_HOST,
            "VOID-EXIT: 未抵达 ${record.target?.name ?: "目标"} 停在$where" +
                " 速度=${"%.4f".format(record.state.velocity.magnitude())}km/s" +
                " 层级=${buildLocationChain(record.location).readout}" +
                " 下一目标=${nextTarget?.name ?: "-"}",
        )
    }

    /**
     * **开局落点**：太阳系 · 海王星轨道外侧（黄道面上方 70 AU），档位亚光速、目标未锁定。
     *
     * ## 为什么不是一个 `ArrivalRecord`
     *
     * 跃迁到站那条链会先预加载落点天体、再放闪光、再把目标由远及近收回
     * （`showArrivalOf`）。开局没有"从哪来"，这三件事都是纯噪声：
     * 玩家一睁眼就该已经在这里。所以这里只复刻"到站之后的状态"，不复制过程。
     *
     * ## 状态必须成组写
     *
     * 五件事缺一不可，缺哪个都有具体症状：
     *
     * | 字段 | 缺了会怎样 |
     * | --- | --- |
     * | `arrivedSystem` + `arrivedBodies` | 面板"已抵达"是空的，窗外也没有地球 |
     * | `flight.setSystemBodies` | 平板导航页列不出太阳系天体，锁定按钮永远灰着 |
     * | `systemCruise` + `cruiseSystem` | `advanceSystemCruise` 整段跳过：地球角径不随船位变 |
     * | `systemId = Sol`（层级） | 同上（第一句就 `return`），而且"所在层级"显示"星系内" |
     * | 轨道线 | 窗外只有行星没有轨道，样本系统失去演示意义 |
     *
     * 姿态与层级不在这里写：层级由 `FlightSession` 的 `initialLocation` 给定，
     * 姿态由 `buildLevel` 的 `A₀` 给定（它需要知道地球方向，而这里才知道天体表）。
     */
    private fun installOpeningSolarSystem() {
        val system = SolarSystem.SYSTEM
        val ship = SolarSystemOpening.cruise
        val centerDirection = SolarSystemOpening.STAR_STAGE_DIRECTION
        val arrivalAu = ship.distanceToStarAu()
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, centerDirection)
        if (bodies.isEmpty()) {
            // 理论上不会发生（8 颗行星固定在前）。留下日志而不是静默留一个空天空：
            // 空天空会被误读成"开局渲染挂了"，排查方向完全不同。
            Log.w(TAG_EDITOR_HOST, "OPENING: ${system.id} 没有可画的天体，跳过开局摆位")
            return
        }
        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline = SolarSystemOpening.headline()
        // 预加载门已经不需要了：开局就在落点里，不存在"到了但天体还没生成完"
        preloadedSystemId = system.id
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = ship,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            "OPENING: 太阳系 · 轨道外侧 船位=(${"%.6f".format(ship.xAu)}, " +
                "${"%.6f".format(ship.yAu)}, ${"%.6f".format(ship.zAu)})AU " +
                "日距=${"%.4f".format(arrivalAu)}AU " +
                "地距=${"%.0f".format(SolarSystemOpening.distanceToEarthAu() * 149_597_870.7)}km " +
                "天体=${bodies.size} 轨道线=${orbitRingRefresh.drawnRingCount} " +
                "地球半角=${"%.2f".format(bodies.getOrNull(SolarSystem.EARTH_INDEX + 1)?.halfAngleDegrees ?: 0f)}°",
        )
    }

    /**
     * 展示一次抵达：按**落点**生成行星系并挂到窗外，同时刷新面板"已抵达"小节。
     *
     * ## 按落点而不是按锁定目标
     *
     * 锁定的可能是星系团 / 星系，但飞船实际停靠在那片结构**边缘的某个行星系**里
     * （速度太高，结构中心跳不出去 —— 见 `WarpLanding` 的类注释）。
     * 所以这里一律读 [ArrivalRecord.landing]：
     *
     * | 落点 | 窗外 | 面板"已抵达" |
     * | --- | --- | --- |
     * | 有（绝大多数） | 中心天体居中 + 行星按半长轴铺开（`SystemSkyLayout`） | 系统摘要 + 前 4 颗行星 |
     * | 没有（那片结构里没有成员） | 清空 | 只有一行"结构里没有可落的天体" |
     *
     * `GalacticSkyLayout`（团/星系成员散布）现在没有调用方：落点规则把"抵达团"变成了
     * "抵达团边缘的行星系"，团层视图不再是抵达后的第一眼。它保留为将来的**远景层**
     * （站在边缘行星系里回望星系核球），见 `docs/design/throttle-tiers-and-warp.md` §7.2。
     *
     * 同一帧连到多层时会被调用多次，**最后一次**的产物留在面板与窗外。
     *
     * @param record 抵达记录（目标 + 落点 + 抵达那一刻的停靠姿态）
     */
    private fun showArrivalOf(record: ArrivalRecord) {
        val target = record.target
        val landing = record.landing
        // 有落点就显示落到的行星系；没有落点说明那片结构里没有成员（星表缺失），无从取落点
        val systemTarget = landing?.system ?: target
        val system = ProceduralUniverse.planetarySystemOf(systemTarget)
        if (system == null) {
            arrivedSystem = null
            arrivalHeadline = "已抵达 ${target.name} · 结构里没有可落的天体"
            arrivedBodies = emptyList()
            flight?.setSystemBodies(emptyList())
            space?.clearSkyBodies()
            Log.i(TAG_EDITOR_HOST, "ARRIVAL: 抵达 ${target.name}（${target.kind.label}）没有成员，无处可落")
            return
        }
        // 船头对着的是**落点中心天体**的方向（不是锁定目标的方向）
        val centerDirection = landing?.centerDirection ?: target.direction
        // 抵达距离按恒星半径反算（固定 0.05–0.3 AU 会让红矮星过小、红超巨星落到星体内部）。
        // 这个值同时用于窗外角径、星体锁定候选与 HUD 的"落点距"，三处必须是同一个数。
        val observerDistanceAu = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, observerDistanceAu)
        if (bodies.isEmpty()) {
            // 理论上不会发生（生成器下限保证至少 1 个），留下日志而不是静默画空网格
            arrivedSystem = null
            arrivalHeadline = null
            arrivedBodies = emptyList()
            flight?.setSystemBodies(emptyList())
            space?.clearSkyBodies()
            Log.w(TAG_EDITOR_HOST, "ARRIVAL: 落点系统 ${systemTarget.name} 没有可画的天体")
            return
        }
        arrivedSystem = system
        // 星体锁定的候选表跟着抵达一起换：低速 / 超巡时先锁本系中心天体与行星
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, observerDistanceAu))
        // 真正到站 = 这一套天体确实装好了。预加载那条路径已经写过同一个 id，
        // 这里再写一次是为了覆盖"没有预加载、直接到站"（测试钻取 / 帧太长）的情况
        preloadedSystemId = system.id
        arrivalHeadline = landingHeadlineOf(record, system)
        arrivedBodies = bodies
        space?.clearWarpExitBeacon()
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        // 退出跃迁：目标天体由远及近收回（与 AC 抖动同一时刻开始）
        space?.startStarArrivalApproach()
        // 系内超巡船位：停在落点距、船头朝主星
        val ship = SystemCruiseState.dockedAt(observerDistanceAu)
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = observerDistanceAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = ship,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            "ARRIVAL: ${record.target.name}（${record.target.kind.label}）→ 落入 ${system.id} " +
                "${system.summary()} 天体=${bodies.size} " +
                "落点距=${"%.3f".format(observerDistanceAu)}AU " +
                "雪线=${"%.2f".format(system.snowLineAu)}AU " +
                "宜居带=${"%.2f".format(system.habitableZoneAu.start)}–${"%.2f".format(system.habitableZoneAu.endInclusive)}AU",
        )
        logDock(record, system, bodies.first(), observerDistanceAu)
    }

    /**
     * 抵达面板的一行摘要。
     *
     * 落点与锁定目标不是同一层时必须说明"从哪个结构被捕获"，否则玩家会以为
     * "我明明跃迁到星系团，怎么停在某个恒星系里"。同一层（直接跃迁到行星系）时
     * 只用系统摘要，不多加一句。
     *
     * @param record 抵达记录
     * @param system 落到的行星系
     */
    private fun landingHeadlineOf(record: ArrivalRecord, system: PlanetarySystem): String {
        val structure = record.landing?.capturedBy
        return if (structure == null) {
            system.summary()
        } else {
            "${system.summary()} · ${structure.name} 边缘捕获"
        }
    }

    /**
     * 记一行**停靠证据**：到站后船是停住的、船头正对落点中心天体。
     *
     * ## 为什么要专门记这一行
     *
     * "停在中心天体旁"这条要求有四个可量的面（速度 / 朝向 / 落点距 / 中心天体视径），
     * 但它们分散在飞行状态与布局约定里，日志里只能看见生成结果（`ARRIVAL`）。
     * 之前验证"停靠"只能靠读单测断言，模拟器上跑完看不出到底停没停。
     *
     * 判据：速度应为 0（[FlightSession.dockAtTarget] 把三轴速度与角速度全部归零），
     * 船头与中心天体方向的余弦应为 1。任何一项不为 0/1 都说明停靠没有真正落地。
     *
     * ⚠️ `state` 必须是**抵达那一刻**的（来自 [ArrivalRecord.dockedState]），
     * 不能用帧末的 `session.state.value`：油门没松时后续子步会重新加速，
     * 实测帧末读到过 2.1 亿 km/s，与"停住"完全相反。
     *
     * @param record 抵达记录（取停靠姿态与落点）
     * @param system 落到的行星系（生成结果）
     * @param center 天体列表第一项（中心天体），读它的显示半角
     * @param observerDistanceAu 实际抵达距离（AU）。**不能**从 `record.landing` 取：
     *   那里的 0.05–0.3 AU 与恒星大小无关，与窗外角径对不上
     */
    private fun logDock(
        record: ArrivalRecord,
        system: PlanetarySystem,
        center: SkyBody,
        observerDistanceAu: Double,
    ) {
        val state: FlightState = record.dockedState
        val centerDirection = record.landing?.centerDirection ?: record.target.direction
        val heading = state.headingDirection()
        val cosine = Vec3.dot(heading.normalized(), centerDirection.normalized())
        val offsetDegrees = Math.toDegrees(kotlin.math.acos(cosine.coerceIn(-1f, 1f).toDouble())).toFloat()
        Log.i(
            TAG_EDITOR_HOST,
            "DOCK: 停靠 ${system.id} 速度=${"%.4f".format(state.velocity.magnitude())}km/s" +
                " 角速度=${"%.4f".format(kotlin.math.abs(state.yawRateRadPerSecond) + kotlin.math.abs(state.pitchRateRadPerSecond) + kotlin.math.abs(state.rollRateRadPerSecond))}rad/s" +
                " 船头余弦=${"%.5f".format(cosine)} 偏离=${"%.3f".format(offsetDegrees)}°" +
                " 中心=${system.centerLabel} 落点距=${"%.4f".format(observerDistanceAu)}AU" +
                " 中心视半角=${"%.2f".format(center.halfAngleDegrees)}°" +
                " 最外侧轨道=${"%.2f".format(system.planets.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0)}AU",
        )
    }

    /**
     * 判定本帧是否发生了需要抖动的**事件**，并推进抖动波形。
     *
     * ## 两类事件的判定来源不同
     *
     * | 事件 | 判定依据 | 为什么 |
     * | --- | --- | --- |
     * | 引擎启停（`CA`） | 前进速度跨越 [START_STOP_SPEED_THRESHOLD_KM_PER_SECOND] | 这是"有没有在动"的边沿 |
     * | 升 / 降档（`BD`） | 会话产出了新的 [TierTransition] | 档位是状态机的输出，不该在这里重算 |
     *
     * ## 为什么用"上一个迁移对象"去重
     *
     * `lastTierTransition()` 会一直保留到下一次迁移，所以**不能**只看它非空就触发，
     * 否则整个档位期间每帧都会重新起振（抖动永远停不下来）。
     *
     * @param deltaSeconds 本帧秒数
     * @param session 飞行会话（只读：取档位迁移与速度）
     * @param state 本帧状态（取前进速度）
     */
    private fun updateShake(deltaSeconds: Float, session: FlightSession, state: FlightState) {
        val speed = state.velocity.forwardKmPerSecond
        val transition = session.lastTierTransition()
        if (deltaSeconds > 0f) {
            if (pendingArrivalShake) {
                // 退出跃迁优先于同帧的档位切换：抵达会强制落回超巡，那一跳是**结果**不是原因，
                // 让 `BD` 覆盖掉 `AC` 的话玩家看到的就不是"退出跃迁的减速抖动"了
                triggerShake(ShakeModel.Presets.WARP_EXIT, reason = "退出跃迁抵达")
            } else if (isStartStopCrossing(previousForwardSpeedKmPerSecond, speed)) {
                triggerShake(ShakeModel.Presets.START_STOP, reason = "引擎启停")
            } else if (transition != null && transition != lastShakenTransition) {
                triggerShake(ShakeModel.Presets.TIER_SHIFT, reason = "档位切换 ${transition.from.titleZh}→${transition.to.titleZh}")
            }
            pendingArrivalShake = false
            previousForwardSpeedKmPerSecond = speed
        }
        lastShakenTransition = transition
        cockpitShake.advance(deltaSeconds)
    }

    /**
     * 触发一段抖动并打一行日志。
     *
     * 日志是**唯一**能验证抖动的证据：模拟器 Stage 的帧循环在头姿静止时只有约 1 Hz
     * （KB C31），2 s 的抖动只落到两帧上，肉眼与截图都看不出波形。
     *
     * @param profile 抖动配置
     * @param reason 触发原因（日志可读性）
     */
    private fun triggerShake(profile: ShakeModel.Profile, reason: String) {
        cockpitShake.trigger(profile)
        Log.i(
            TAG_EDITOR_HOST,
            "SHAKE: 触发 $reason 幅频=${profile.code} " +
                "幅度=${profile.peakAmplitudeDegrees}° 频率=${profile.frequencyHz}Hz " +
                "时长=${profile.durationSeconds}s",
        )
    }

    /**
     * 调试：每 [HMD_TRACKING_LOG_INTERVAL_S] 秒打一行头姿（位置 + 前向）。
     *
     * 为什么需要：`HMDPose` 到底是"跟着模拟器的视角动"还是"恒为零值 + 单位四元数"，
     * 决定"把物体摆到玩家眼前"能不能在模拟器里验收（KB C34 只测了静止值）。
     * 打开后在模拟器窗口里拖动鼠标转视角，看这一行的 forward 是否跟着变即可。
     *
     * @param deltaSeconds 本帧时长（秒），只用来累加节流计时
     */
    private fun logHmdTracking(deltaSeconds: Float) {
        val source =
            headPose
                ?: HmdPoseSource().also {
                    it.start()
                    headPose = it
                }
        hmdLogElapsedSeconds += deltaSeconds
        if (hmdLogElapsedSeconds < HMD_TRACKING_LOG_INTERVAL_S) return
        hmdLogElapsedSeconds = 0f
        val pose = source.current()
        if (pose == null) {
            Log.i(TAG_EDITOR_HOST, "HMD-TRACK: 没有头姿（未启动或首帧未到）")
            return
        }
        Log.i(
            TAG_EDITOR_HOST,
            "HMD-TRACK: pos=${pose.positionM.describe()} forward=${pose.forward.describe()}",
        )
    }

    /**
     * 调试：每 0.5 s 打一行操作面输入。
     *
     * 只读 [FlightSession] 的输入快照与状态，不产生任何行为。用来在模拟器里验证
     * "拖到某个位置 ⇒ 对应轴取到某个值"，这是轮盘与滑块唯一可量化的验收方式。
     *
     * @param session 驾驶会话
     * @param state 本帧状态
     * @param deltaSeconds 本帧时长
     */
    private fun logFlightInput(session: FlightSession, state: FlightState, deltaSeconds: Float) {
        inputLogElapsedSeconds += deltaSeconds
        val input = session.inputSnapshot()
        val lever = session.throttleLever()
        val changed =
            inputAxisMaxDelta(input, lastLoggedInput) > INPUT_LOG_CHANGE_THRESHOLD ||
                // 推力杆不在这份快照里（它决定"目标速度"而不是轴值），单独判一次：
                // 否则拖杆时只有 0.5 s 心跳，抓不到拖拽过程
                kotlin.math.abs(lever - (lastLoggedLever ?: lever)) > INPUT_LOG_CHANGE_THRESHOLD
        // 两种触发：心跳（0.5 s 一次，证明"没动"也是稳定值）与边沿（轴值跳变 > 0.05，
        // 抓住拖拽过程中的中间值）。只靠心跳会漏掉快速拖拽的峰值，只靠边沿又看不出"静止"。
        if (!changed && inputLogElapsedSeconds < INPUT_LOG_INTERVAL_SECONDS) return
        inputLogElapsedSeconds = 0f
        lastLoggedInput = input
        lastLoggedLever = lever
        // 用 `formatFixed` 逐个格式化，而不是对整串调 `String.format`：
        // Kotlin 里 `"a" + "b" + "c".format(x)` 只会格式化最后一个字面量，
        // 前面几段的占位符会原样打出来（这条日志曾经就是这么错的）。
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-INPUT: 档位=${session.tier().titleEn}" +
                " 杆位=${formatFixed(session.throttleLever())}" +
                " 偏航=${formatFixed(input.yaw)}" +
                " 俯仰=${formatFixed(input.pitch)}" +
                " 翻滚=${formatFixed(input.roll)}" +
                " 平移=${formatFixed(input.strafeRight)}/${formatFixed(input.strafeUp)}" +
                " 前后=${formatFixed(input.longitudinal)}" +
                " 速度=${formatFixed(state.velocity.magnitude())} km/s",
        )
    }

    /**
     * 调试：档位**迁移那一次**打一行（不是每帧）。
     *
     * M2 的验收只看这一行：从哪个档到哪个档、什么原因、判定时那一刻的实际速度。
     * 心跳式的档位日志在跃迁档里会淹掉自己，所以只在 `lastLoggedTier` 变化时打。
     *
     * @param session 驾驶会话
     */
    private fun logTierTransition(session: FlightSession) {
        val tier = session.tier()
        val previous = lastLoggedTier
        lastLoggedTier = tier
        if (previous == null || previous == tier) return
        val transition = session.lastTierTransition()
        // 没有迁移对象 = 这次换档是"强制落点"（抵达 / 取消跃迁），不是状态机判出来的。
        // 那种情况下不能打印上一次的 原因 / 判定速度：它们属于另一次迁移。
        val detail =
            if (transition == null) {
                " 原因=强制"
            } else {
                " 原因=${transition.reason}" +
                    " 需充能=${transition.requiresCharge}" +
                    // 用迁移**判定时**的速度，不用帧末值：升档后速度会立刻朝新档目标冲，
                    // 帧末值会写出"亚光速→超巡，速度 5 亿 km/s"这种自相矛盾的数字
                    " 判定速度=${formatSpeedKmPerSecond(transition.speedAtShiftKmPerSecond)} km/s"
            }
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-TIER: ${previous.name} → ${tier.name}" +
                " 杆位=${formatFixed(session.throttleLever())}" +
                detail,
        )
    }

    /**
     * 调试：跃迁目标与相位**变化那一次**打一行，倒计时期间每秒打一行。
     *
     * M3 的验收只看这几行：锁到了谁、进入哪个相位、倒计时是否在走、最后是怎么退出的。
     * 每帧都打会把 logcat 灌满（跃迁档一帧就能跨完一档），所以全部按"变化"触发。
     *
     * @param session 驾驶会话
     * @param deltaSeconds 本帧时长（秒），用于给倒计时日志计时
     */
    private fun logWarpState(session: FlightSession, deltaSeconds: Float) {
        val warp = session.warp
        val target = warp.target

        // ① 目标变化：锁定 / 清空各一行。层级与距离都要打，否则无法判断"锁的对不对"
        val targetId = target?.id
        if (targetId != lastLoggedWarpTargetId) {
            lastLoggedWarpTargetId = targetId
            Log.i(
                TAG_EDITOR_HOST,
                if (target == null) {
                    "WARP-TARGET: 清空（所在=${session.location.describe()}）"
                } else {
                    val aim = session.lastAim
                    "WARP-TARGET: 锁定 ${target.name}" +
                        " 层级=${target.kind.label}" +
                        " 距离=${formatWarpDistance(target.distanceLightYears)}" +
                        " 角距=${aim?.let { "%.1f°".format(Locale.US, it.angularDistanceDegrees) } ?: "未知"}" +
                        " 来源=${if (aim?.viaFallback == true) "兜底（瞄准锥外）" else "瞄准"}" +
                        " 所在=${session.location.describe()}"
                },
            )
        }

        // ② 相位变化：0.6 s 对齐 → 3 s 充能 → 跃迁 → 抵达，一步一行
        val phase = warp.phase
        val previousPhase = lastLoggedWarpPhase
        lastLoggedWarpPhase = phase
        if (previousPhase == null) return
        if (previousPhase != phase) {
            warpCountdownLogElapsedSeconds = 0f
            Log.i(
                TAG_EDITOR_HOST,
                "WARP-PHASE: ${previousPhase.name} → ${phase.name}" +
                    " 目标=${target?.name ?: "无"}" +
                    " 充能=${formatFixed(warp.chargeProgress)}" +
                    " 倒计时=${warp.countdownSeconds?.let { "%.1f s".format(Locale.US, it) } ?: "未进入"}" +
                    " 档位=${session.tier().titleEn}" +
                    " 状态=${warp.statusText()}",
            )
        }

        // ③ 退出窗口：只在跃迁途中、且 10 s 窗口已打开时每秒一行
        val countdown = warp.countdownSeconds
        // ③.5 等待目标天体加载：门没开的时候没有倒计时，但玩家与排查都需要看见这件事
        if (phase == WarpPhase.TRANSIT && warp.awaitingTargetLoad) {
            if (lastLoggedAwaitingLoad.not()) {
                lastLoggedAwaitingLoad = true
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP-WAIT-BODIES: 目标天体未就绪，暂不开退出窗口 目标=${target?.name ?: "目标"}",
                )
            }
            warpCountdownLogElapsedSeconds = 0f
            return
        }
        lastLoggedAwaitingLoad = false
        // ③.55 速度距离匹配补偿：天体已就绪、飞行时间还没对上。这段可能为 0 s
        if (phase == WarpPhase.TRANSIT && warp.awaitingDistanceMatch) {
            if (lastLoggedAwaitingMatch.not()) {
                lastLoggedAwaitingMatch = true
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP-WAIT-MATCH: 天体已就绪，正在匹配速度与距离 剩余=" +
                        (warp.matchingSecondsLeft?.let { "%.1f s".format(Locale.US, it) } ?: "未知") +
                        " 目标=${target?.name ?: "目标"}",
                )
            }
            warpCountdownLogElapsedSeconds = 0f
            return
        }
        if (lastLoggedAwaitingMatch) {
            lastLoggedAwaitingMatch = false
            Log.i(
                TAG_EDITOR_HOST,
                "WARP-WINDOW-OPEN: 进入 %.0f s 退出窗口 目标=${target?.name ?: "目标"}（此窗口内拉回油门即抵达）"
                    .format(Locale.US, WarpTransit.COUNTDOWN_SECONDS),
            )
        }
        // ③.6 船头候选变化：候选是"锁定"按钮的唯一依据，变化那一次打一行。
        //     候选由每帧的锥检索算出（不写锁定），所以这里只记边沿，不刷屏。
        val candidate = session.headingCandidate?.target
        if (candidate?.id != lastLoggedHeadingCandidateId) {
            lastLoggedHeadingCandidateId = candidate?.id
            Log.i(
                TAG_EDITOR_HOST,
                "WARP-CANDIDATE: ${candidate?.let { "${it.name}（${it.kind.label}）" } ?: "无（视野内没有可锁定目标）"}" +
                    " 可锁=${session.canLockHeadingCandidate} 已锁=${target?.name ?: "无"}",
            )
        }
        if (phase != WarpPhase.TRANSIT || countdown == null) {
            warpCountdownLogElapsedSeconds = 0f
            return
        }
        warpCountdownLogElapsedSeconds += deltaSeconds
        if (warpCountdownLogElapsedSeconds < WARP_COUNTDOWN_LOG_INTERVAL_SECONDS) return
        warpCountdownLogElapsedSeconds = 0f
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-WINDOW: 退出窗口剩余 %.1f s 目标=%s（此窗口内拉回油门即抵达）"
                .format(Locale.US, countdown, target?.name ?: "目标"),
        )
    }

    /**
     * 两组输入之间**变化量最大**的那个轴。
     *
     * @param current 当前快照
     * @param previous 上一次记日志的快照；`null` 表示第一次
     * @return `0..1` 之间的最大变化量
     */
    private fun inputAxisMaxDelta(current: FlightInput, previous: FlightInput?): Float {
        if (previous == null) return 1f
        return maxOf(
            kotlin.math.abs(current.yaw - previous.yaw),
            kotlin.math.abs(current.pitch - previous.pitch),
            kotlin.math.abs(current.roll - previous.roll),
            kotlin.math.abs(current.strafeRight - previous.strafeRight),
            kotlin.math.abs(current.strafeUp - previous.strafeUp),
            kotlin.math.abs(current.longitudinal - previous.longitudinal),
        )
    }

    /** 三位小数（日志里对齐用）。 */
    private fun formatFixed(value: Float): String = "%.3f".format(Locale.US, value)

    /**
     * 速度格式化（日志用）。
     *
     * 跨 25 个数量级，所以小于 10⁶ 用定点、之上用科学计数法：
     * 统一用 `%f` 会在跃迁档打出一长串没有意义的尾数，统一用 `%e` 又让 km/s 的小数字读不出量级。
     *
     * @param value 速度（km/s）
     */
    private fun formatSpeedKmPerSecond(value: Double): String =
        if (kotlin.math.abs(value) < 1_000_000.0) {
            "%.1f".format(Locale.US, value)
        } else {
            "%.3e".format(Locale.US, value)
        }

    /**
     * 调试：每 [STAR_DUST_LOG_INTERVAL_SECONDS] 秒打一组星尘状态行。
     *
     * 只读模型、不产生任何行为。核心判据（都能在日志里直接读出，不必靠肉眼）：
     *
     * | 飞行动作 | 判据 |
     * | --- | --- |
     * | 静止 | 每窗亮度 = 0.00，且光条数不清零（几何仍在，只是不发光） |
     * | 前进 | 每窗「流向(窗局部)」的 `z` 分量：前窗 > 0、后窗 < 0、左右窗 z ≈ 0 |
     * | 原地翻滚 | 每窗 `∠残余` 在走，`流向` 的 z 分量 ≈ 0（**不能**有前后方向） |
     * | 原地偏航 | 左右窗流向的 z 分量符号相反（`ω × p` 的 z 分量 ∝ p_x） |
     * | 转向 / 翻滚 | 残转轴点积 = +1.000（BUG-0039 §7B.4 候选 B） |
     *
     * 残转轴判据（P1）：`残转轴(Stage)` 与 `normalize(−Δ·ω̂)` 的点积必须是 **+1.000**。
     * 点积 ≈ −1 ⇒ 残余转动符号反了。P1 下各窗残转轴应相同（共享 Stage 场）。
     *
     * @param dust 星尘驱动器（调用方保证非空）
     * @param windows 本帧窗面基底（与 [StarDustRig.advance] 同一份）
     * @param shipFrame `Δ`：船体 → 舱室（[FlightState.modelAttitude]）
     * @param angularBodyRadPerSecond 船体角速度（rad/s）
     * @param deltaSeconds 本帧秒数（只用于节流累计）
     */
    private fun logStarDustState(
        dust: StarDustRig,
        windows: List<StarDustWindowFrame>,
        shipFrame: FlightQuat,
        angularBodyRadPerSecond: Vec3,
        deltaSeconds: Float,
    ) {
        dustLogElapsedSeconds += deltaSeconds
        if (dustLogElapsedSeconds < STAR_DUST_LOG_INTERVAL_SECONDS) return
        dustLogElapsedSeconds = 0f
        val nose = dustNoseStageDirection?.describe() ?: "无"
        Log.i(
            TAG_EDITOR_HOST,
            "STAR-DUST: 窗数=${dust.windowCount} 峰值活动度=${dust.peakActivity().round2()} " +
                "亮度=${dust.peakIntensity().round2()} 实体=${space?.starDustEntityCount ?: 0} " +
                "换网格=${dustMeshUpdateCount} 船头(Stage)=$nose",
        )
        Log.i(TAG_EDITOR_HOST, "STAR-DUST-BAKE: ${dust.bakeDiagnostics()}")
        val angularSpeed = angularBodyRadPerSecond.length()
        val omegaHatBody =
            if (angularSpeed > RESIDUAL_AXIS_OMEGA_EPSILON) {
                angularBodyRadPerSecond / angularSpeed
            } else {
                null
            }
        // 先取一次逐窗残余补间：下面的 `streaksOf` 会把该窗的重烘计时清零，
        // 之后再算"两次重烘之间这批几何被平移了多远"会恒为 0
        val residualFrames = dust.framesNow()
        windows.forEachIndexed { index, window ->
            val flow = dust.flowDirectionOf(index)
            val flowText = flow.describe()
            // 流向沿"窗外方向"的分量：前进时应当是负的（尘埃朝观察者流来）
            val outwardDot = Vec3.dot(flow, window.outwardAxis).round2()
            val residualTravel = residualFrames.getOrNull(index)?.residualTravelM?.length() ?: 0f
            val streaks = dust.peekStreaksOf(index)
            val meanLength =
                if (streaks.isNullOrEmpty()) {
                    0f
                } else {
                    streaks.sumOf { (it.head - it.tail).length().toDouble() }.toFloat() / streaks.size
                }
            // 长度档直方图：验收"5 档真的都在出现、而且速度越快高档越多"的唯一硬证据
            val histogram = dust.levelHistogramOf(index)
            val residualAxis = dust.residualRotationOf(index).rotationAxis()
            val expectedAxis =
                if (omegaHatBody != null) {
                    // P1：normalize(−Δ · ω̂_body)，Stage，与窗旋无关
                    (shipFrame.rotate(omegaHatBody) * -1f).normalized()
                } else {
                    Vec3.ZERO
                }
            val axisDotText =
                if (residualAxis.lengthSquared() > RESIDUAL_AXIS_LENGTH_SQ_EPSILON &&
                    expectedAxis.lengthSquared() > RESIDUAL_AXIS_LENGTH_SQ_EPSILON
                ) {
                    Vec3.dot(residualAxis, expectedAxis).round3()
                } else {
                    "静止"
                }
            Log.i(
                TAG_EDITOR_HOST,
                "STAR-DUST 窗#$index(id=${window.windowId}) 中心=${window.centerStageM.describe()} " +
                    "孔径=${window.apertureHalfWidthM.round3()}x${window.apertureHalfHeightM.round3()}m " +
                    "残移=${residualTravel.round3()}m " +
                    "流向(窗局部)=$flowText " +
                    "流向·窗外=$outwardDot " +
                    "光条数=${streaks?.size ?: 0} 平均拖尾=${meanLength.round3()}m " +
                    "长度档(1→5)=${histogram.joinToString("/")} " +
                    "残转轴(Stage)=${residualAxis.describe()} " +
                    "期望轴=${expectedAxis.describe()} 点积=$axisDotText " +
                    // 渲染侧读回：数据层"有 40 条"不等于画面上有东西（BUG-0055）
                    "渲染[${space?.starDustRenderProbe(index) ?: "无 space"}]",
            )
        }
    }

    /**
     * 调试：没有点击也把平板的三级界面走一遍。
     *
     * 为什么需要它：模拟器的空间面板**收不到可靠的指针事件**（KB C13），
     * "点图标 → 进应用 → 切页 → 返回"这条链路没法用鼠标验。这段代码直接驱动
     * [TabletShellState]，配合 `TABLET-UI` 日志就能证明导航状态机是通的；
     * 剩下的"像素画得对不对"仍需截图判读。
     */
    private fun runTabletTour() {
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检开始（DEBUG_TABLET_UI_TOUR）")
        shell.openPorthole()
        PortholePage.entries.forEach { page ->
            shell.showPortholePage(page)
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation}")
        }
        // 逐级返回：子页 → 概览 → 主屏，再从主屏退一次（应当被拒绝）
        while (shell.back()) {
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation}")
        }

        // 齿轮设置 / 驾驶台：只有一个页面，进出各记一行。
        // 这两条路线是 2026-11-01 新增的（4K⇄8K 画质、6 自由度操控），
        // 巡检是它们在模拟器里唯一能被脚本证明"接上了"的方式。
        shell.openSettings()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")
        shell.back()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")
        shell.openFlight()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")
        shell.back()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")

        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检结束 route=${shell.route}")
    }

    /**
     * 调试自动演示：没有点击也要能验证"编辑状态 → 场景实体"这条链路。
     *
     * 为什么需要它：模拟器给空间面板的**触摸路径未验证**（R2 只验证了"画得出来"）。
     * 如果面板收不到点击，界面验证就会卡在"按钮按不动"。这段演示直接调状态机，
     * 把两个多边形叠起来并确定，用截图判读窗是否出现在墙上。
     */
    private fun runAutoDemo(editorState: PortholeEditorState) {
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 自动演示开始（DEBUG_PORTHOLE_EDIT_DEMO）")
        editorState.polygonSideCount = 6
        editorState.startNewWindow()
        editorState.polygonSideCount = 8
        editorState.addShapeToCurrent()
        editorState.confirm()
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: 自动演示结束 records=${registry.snapshot().size}",
        )
    }

    /**
     * 调试自动飞行：没有点击也把六个自由度走一遍。
     *
     * 为什么需要它：模拟器的空间面板**收不到可靠的指针事件**（KB C13），
     * "按住按钮 → 星空转"这条链路没法用鼠标验。这里按时间表直接调
     * [FlightControl]，配合 `FLIGHT-AUTOPILOT` 日志与前后截图就能证明
     * "姿态 → 天球旋转"是通的；剩下的"按钮点得动"仍需真机验。
     *
     * @param elapsedSeconds 自动演示开始后经过的秒数
     */
    private fun applyAutopilot(elapsedSeconds: Float) {
        val segment = AUTOPILOT_TIMELINE.indexOfLast { elapsedSeconds >= it.fromSeconds }
        if (segment == autopilotSegment) return
        autopilotSegment = segment
        val session = flight ?: return
        session.releaseAll()
        val operation = AUTOPILOT_TIMELINE.getOrNull(segment)?.operation
        if (operation != null) session.press(operation)
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-AUTOPILOT: t=${elapsedSeconds.round1()}s -> ${operation?.name ?: "松手"}",
        )
    }

    /**
     * 让会话按**真实时间**前进一帧；档位钻取打开时改成多个固定子步。
     *
     * ## 为什么要分子步
     *
     * 模拟器在头姿静止时只有约 1 fps（按需渲染），而"爬满一档"需要约 2 s 模拟时间、
     * 且 [FlightDynamics.MAX_STEP_SECONDS] 会把每帧 dt 截到 0.1 s —— 于是墙钟上
     * 跑完一档要 20 s 以上，五档全验要好几分钟。
     *
     * 子步就是**多积分几次**，不改任何动力学常量：0.1 s × [TIER_DRILL_STEPS] 步
     * 等价于让模拟时间按 [TIER_DRILL_TIME_SCALE] 倍速前进。钻取的时间表用的也是
     * 同一个倍速，所以"该升档的时刻"与日志对得上。
     *
     * @param session 驾驶会话
     * @param deltaSeconds 本帧真实时长（秒）
     * @return 推进后的状态
     */
    private fun advanceSession(session: FlightSession, deltaSeconds: Float): FlightState {
        if (!drillEnabled) return session.advanceBy(deltaSeconds)
        var latest = session.state.value
        repeat(TIER_DRILL_STEPS) {
            latest = session.advanceBy(TIER_DRILL_STEP_SECONDS)
            // 一个压缩帧里可能连升两档（速度跨了数量级），逐子步记才不会把中间那档漏掉
            logTierTransition(session)
            // 跃迁相位同理：对齐 0.6 s + 充能 3 s 在压缩帧里是 0.6 s 的墙钟，
            // 只在帧末看一次会漏掉 ALIGNING（日志里会显得"IDLE 直接跳 TRANSIT"）
            logWarpState(session, TIER_DRILL_STEP_SECONDS)
        }
        return latest
    }

    /**
     * 调试：按时间表摆推力杆（M2 档位钻取的唯一驱动）。
     *
     * 只在**进入新一段**时写杆位，段内不动：档位状态机要求速度爬到本档上限才升档，
     * 每帧重写同一个值只是白白触发输入更新日志。
     *
     * @param elapsedSeconds 钻取已经跑的秒数
     */
    private fun applyTierDrill(elapsedSeconds: Float) {
        // 两套时间表共用同一个驱动函数：它们都只是"按时间摆杆位"，
        // 差别只在验什么（M2 五档升降 vs M3 跃迁全链路）
        val timeline = if (DEBUG_WARP_DRILL) WARP_DRILL_TIMELINE else TIER_DRILL_TIMELINE
        val segment = timeline.indexOfLast { elapsedSeconds >= it.fromSeconds }
        if (segment == tierDrillSegment) return
        tierDrillSegment = segment
        val session = flight ?: return
        val step = timeline.getOrNull(segment) ?: return
        session.setThrottleLever(step.leverPosition)
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-DRILL: t=${elapsedSeconds.round1()}s 杆位=${formatFixed(step.leverPosition)}" +
                " 意图=${step.intentZh}",
        )
    }
}

/**
 * 是否启用"按时间表摆推力杆"的钻取（M2 档位钻取 / M3 跃迁钻取二选一）。
 *
 * 两个开关共用同一套驱动与相同的模拟时间倍速，只有时间表不同，
 * 所以这里合成一个判据，避免每处都写 `A || B` 而漏掉一处。
 */
private val drillEnabled: Boolean get() = DEBUG_TIER_DRILL || DEBUG_WARP_DRILL

/**
 * 自动演示的时间表：每一项表示"从第 [fromSeconds] 秒起按住 [operation]"。
 *
 * 顺序刻意安排成"先看转向、再看平移"：
 * 转向时星空整体扫过舷窗，是最容易从截图上判读的变化；
 * 平移只改 HUD 读数（星空在无穷远），放在后面验证"读数在动"。
 */
private val AUTOPILOT_TIMELINE =
    listOf(
        AutopilotSegment(0f, FlightOperation.YAW_RIGHT),
        AutopilotSegment(3f, FlightOperation.PITCH_UP),
        AutopilotSegment(5f, FlightOperation.ROLL_RIGHT),
        AutopilotSegment(7f, FlightOperation.YAW_LEFT),
        AutopilotSegment(9f, FlightOperation.FORWARD),
        AutopilotSegment(12f, FlightOperation.STRAFE_LEFT),
        AutopilotSegment(14f, FlightOperation.STOP),
    )

/**
 * 自动演示里的一段。
 *
 * @param fromSeconds 起始时间（秒，含）
 * @param operation 这一段按住的操作；[FlightOperation.STOP] 表示清空输入
 */
private class AutopilotSegment(val fromSeconds: Float, val operation: FlightOperation)

/**
 * 档位钻取的时间表：`fromSeconds` 起把推力杆摆到 `leverPosition`。
 *
 * 时长是按"一阶响应 3.5 个时间常数（≈2 s）才到 97% 本档上限"算的，
 * 每段都留够余量，保证升档条件真的能被满足（不然会看成"推到底也不升档"）。
 *
 * | 时刻 | 杆位 | 期望 |
 * | --- | --- | --- |
 * | 0 s | 0.99（越界档） | 亚光速 → 超巡 → 三档跃迁，逐档升到最高 |
 * | 12 s | 0.02（降档区） | 逐帧一路降回亚光速 |
 * | 16 s | 0.40（亚光速行程） | 稳定在小半档，不应再升降 |
 * | 20 s | 0.99（再次越界） | 再升一次，验证升档可重复 |
 *
 * 时间是**模拟时间**（钻取会把模拟时间按 [TIER_DRILL_TIME_SCALE] 倍速推进）。
 */
private val TIER_DRILL_TIMELINE =
    listOf(
        TierDrillSegment(0f, 0.99f, "越界档：逐档升"),
        TierDrillSegment(12f, 0.02f, "降档区：逐档降"),
        TierDrillSegment(16f, 0.40f, "亚光速行程中段"),
        TierDrillSegment(20f, 0.99f, "再次越界"),
    )

/**
 * 跃迁钻取的时间表（M3 验收）。
 *
 * | 时刻 | 杆位 | 期望 |
 * | --- | --- | --- |
 * | 0 s | 0.99（越界档） | 亚光速 → 超巡 → 充能 → 行星系跃迁 → 星系跃迁 → 星系团跃迁（跃迁中不重复充能） |
 * | 120 s | 0.02（降档区） | 拉回杆位：退出跃迁 → 落超巡 → 再逐档降到亚光速 |
 *
 * 120 s 不是随手定的：最近的真实星系团也在 1 亿光年量级，
 * 按 JUMP_CLUSTER 最高速 36 Mly/s 跑完要 ≈9 s，再加上三次升档与 3.6 s 充能，
 * 留足余量才能看到"抵达 → 落超巡 → 在新层级重新锁定"。
 */
private val WARP_DRILL_TIMELINE =
    listOf(
        TierDrillSegment(0f, 0.99f, "越界档长押：锁定 → 充能 → 跃迁 → 逐层深入"),
        TierDrillSegment(120f, 0.02f, "拉回杆位：退出跃迁并降档"),
    )

/**
 * 档位钻取的一段。
 *
 * @param fromSeconds 起始时间（秒，含）
 * @param leverPosition 这一段要摆到的推力杆位置 `0..1`
 * @param intentZh 这一段想验什么（只进日志，便于回看）
 */
private class TierDrillSegment(
    val fromSeconds: Float,
    val leverPosition: Float,
    val intentZh: String,
)

/**
 * 档位钻取每帧切多少个子步（每个子步 [TIER_DRILL_STEP_SECONDS]）。
 *
 * 30 × 0.1 s = 3 s 模拟时间/帧：模拟器约 1 fps 时相当于 3 倍速，
 * 四档升完约 8 s 模拟时间 ≈ 9 帧。再大就会让日志密集到看不清。
 */
private const val TIER_DRILL_STEPS = 30

/** 档位钻取的子步长度（秒）。取 `FlightDynamics.MAX_STEP_SECONDS` 的上限，积分最稳。 */
private const val TIER_DRILL_STEP_SECONDS = 0.1f

/**
 * 档位钻取的时间放大倍数。
 *
 * 必须等于"每帧实际推进的模拟时间"，否则时间表（按秒写）与物理（按子步走）会错位：
 * 表现是"该降档的时刻杆已经动了，但速度还没爬满"，看起来像状态机偶发失灵。
 */
private const val TIER_DRILL_TIME_SCALE = TIER_DRILL_STEPS * TIER_DRILL_STEP_SECONDS

/** HUD 刷新间隔（纳秒）：10 Hz。再快只会让面板文字抖动，看不出更多信息。 */
private const val HUD_REFRESH_INTERVAL_NANOS = 100_000_000L

/**
 * HUD 面板内容的重画间隔（纳秒）：4 Hz。
 *
 * 每次重画都要新注册一张 640×288 的贴图，四块各自独立判"内容有没有变"。
 * 60 Hz 重画四块会把显存池打满（KB C30），而 4 Hz 已经比人眼读一屏 4 行的速度快；
 * 姿态跟随是另一条路径，仍然每帧写。
 */
private const val HUD_PANEL_REDRAW_INTERVAL_NANOS = 250_000_000L

/**
 * 视线离开四块面板多久自动收起（秒）。
 *
 * 3 s ≈ "低头看油门再抬头"的一次完整来回：比它短的离开不该引起闪动。
 * 四块**全部**超时才收起，只看一块时另外三块不该消失。
 */
private const val HUD_AUTOCOLLAPSE_SECONDS = 3.0

/** 拖动整组方位的死区（度）：小于它的变化不写状态，避免姿态微颤。 */
private const val HUD_AZIMUTH_DEAD_ZONE_DEGREES = 1.0f

/**
 * 抓取期间球能跟到多高的仰角上限（度，正负对称）。
 *
 * 为什么是 70°：球是朝向玩家的四边形，`orthogonalUp(toEye, UP)` 在 ±90°（正上方/正下方）
 * 退化（叉乘为零）；留 20° 余量既能让"把球往上提"看起来跟手，又不会把姿态算成 NaN。
 * 松手后球会自己滑回 −20°，所以这个上限只影响拖动过程中的观感。
 */
private const val HUD_HUB_DRAG_ELEVATION_LIMIT_DEGREES = 70f

/** 纳秒 → 秒。指向计时用秒，`System.nanoTime()` 给的是纳秒。 */
private const val NANOS_TO_SECONDS = 1e-9

/** 四块面板实体的名字前缀，后面接槽位名（日志里唯一标识）。 */
private const val HUD_PANEL_ENTITY_PREFIX = "HudPanel-"

/** 中央那颗球（整组旋转把手）的实体名。 */
private const val HUD_HUB_ENTITY_NAME = "HudHub"

/** 收起态图标的实体名。 */
private const val HUD_ICON_ENTITY_NAME = "HudIcon"

/** 手柄指向光标的实体名。 */
private const val HUD_CURSOR_ENTITY_NAME = "HudCursor"

/** 面板外侧"门框"竖线实体名的前缀，后面接槽位名。 */
private const val HUD_EDGE_LINE_ENTITY_PREFIX = "HudEdgeLine-"

/**
 * 标定物的默认前向距离（米）。
 *
 * 0.8 m 是"一臂略近"的距离：模型长 20 cm 时张角约 14°，能看清机头朝向与双垂尾；
 * 再近会被头动的视差放大成"在脸前晃"，再远就小得看不清姿态。
 * 与四个虚拟面板（1.15 m）错开一个深度，靠近时不会撞在一起。
 */
private const val NAV_ANCHOR_DEFAULT_FORWARD_M = 0.8f

/**
 * 标定物默认摆在眼高下方多少米。
 *
 * 0.28 m @ 0.8 m 前 → 仰角约 −19°，正好在四面板下缘（约 −20°）之下：
 * 抬头看面板、低头看球，两层信息不会互相遮挡。
 */
private const val NAV_ANCHOR_DEFAULT_BELOW_EYE_M = 0.28f

/**
 * `nav aim` 认为"目标点太近、方向没有意义"的距离下限（米）。
 *
 * 1 cm：小于它时 `normalize(目标 − 眼)` 会被房间里的噪声放大成任意方向，
 * 解出来的姿态看起来"随机乱转"，排查时会误判成姿态算错。
 */
private const val AIM_MIN_DISTANCE_M = 0.01f

/** 方形光效实体名的前缀，后面接槽位名与序号。 */
private const val HUD_PORTAL_GLOW_ENTITY_PREFIX = "HudPortalGlow-"

/**
 * 眼睛位置采样间隔（纳秒）：历史 10 Hz；2026-11-03 起跟死每帧读，常量仅留兼容。
 *
 * 天球球心只在走过 1 cm 时才写 ECS（`SkyEyeAnchor.SNAP_METERS`），所以采样比帧率低
 * 两个数量级也不会被看出来；而 `latestData` 是一次跨进程调用，每帧读是白付开销。
 */
private const val EYE_SAMPLE_INTERVAL_NANOS = 100_000_000L

/** 眼位日志前几次逐条打（之后每 [EYE_LOG_EVERY] 次一条，避免走动时刷屏）。 */
private const val EYE_LOG_VERBOSE_LIMIT = 5

/** 眼位日志的抽样间隔。 */
private const val EYE_LOG_EVERY = 50

/** 日志保留一位小数（秒）。 */
private fun Float.round1(): String = String.format(java.util.Locale.US, "%.1f", this)

/** 日志保留两位小数（活动度 / 亮度）。 */
private fun Float.round2(): String = String.format(java.util.Locale.US, "%.2f", this)

/** 日志保留三位小数（米，拖尾长度常常只有几厘米）。 */
private fun Float.round3(): String = String.format(java.util.Locale.US, "%.3f", this)

/**
 * 星尘状态日志间隔（秒）。
 *
 * 2 s：自动飞行时间表每段只有 2–3 s，这个间隔刚好每段打一行；
 * 再密就只是重复同一组数字。
 */
private const val STAR_DUST_LOG_INTERVAL_SECONDS = 2f

/**
 * 残转轴取证：船体角速度低于此值（rad/s）视为静止，不打印点积。
 *
 * 与星尘场残余转动归零的量级同档；再小的角速度人眼读不出方向感，
 * 日志写成"静止"比打出一个噪声点积更清楚。
 */
private const val RESIDUAL_AXIS_OMEGA_EPSILON = 1e-4f

/**
 * 残转轴 / 期望轴模长平方低于此值视为零向量（点积判据不适用）。
 *
 * 1e-12 ≈ 分量 1e-6 的平方，远小于单位轴的浮点误差。
 */
private const val RESIDUAL_AXIS_LENGTH_SQ_EPSILON = 1e-12f

/**
 * 1 天文单位 = 多少米。
 *
 * 由 `SurfaceProximity.KM_PER_AU`（149,597,870.7 km，IAU 2012 定义值）派生，
 * 不在两处各写一个 1.496e11 —— 一旦两处不同，T2 的纹素地距会悄悄偏 0.1%。
 */
private const val METERS_PER_AU = SurfaceProximity.KM_PER_AU * 1_000.0

/**
 * 平板被"收到视野外"时背板所在的 Stage 坐标（米）。
 *
 * `y = −30 m`：远在房间下方。选"搬远"而不是"缩小 / 摘实体"：
 * - 缩小到 0 会在某些渲染实现里退化成退化矩阵（NaN 法线），不值得试；
 * - 摘实体之后面板什么时候被平台重建不可控（见 [com.spacetraveler.debug.command.DebugCommand.SetTabletVisible]）；
 * - 搬远只改一个 `TransformComponent`，可逆且不影响 Compose 树。
 */
private val TABLET_PARKED_POSITION_M = Vector3(0f, -30f, 0f)

/**
 * 操作面输入日志的间隔（秒）。
 *
 * 0.5 s：拖拽时人眼需要看到"滑到一半 ⇒ 轴值约 0.3"这种中间值，
 * 2 s 太稀会只抓到端点；更密则日志刷屏（`input swipe` 一次只有几帧）。
 */
private const val INPUT_LOG_INTERVAL_SECONDS = 0.5f

/**
 * 头姿调试日志的间隔（秒）。
 *
 * 1 s：转视角时"forward 是否跟着变"要在一次拖动里就能看出变化，2 s 会漏掉快速转头；
 * 更密没有额外信息（头姿是平滑量，不是逐帧事件）。
 */
private const val HMD_TRACKING_LOG_INTERVAL_S = 1f

/**
 * 跃迁倒计时日志的间隔（秒）。
 *
 * 1 s：倒计时窗口只有 10 s，1 s 一行正好能数出"10、9、8…"；
 * 0.5 s 会打出 20 行重复信息，2 s 又看不出还剩几秒。
 */
private const val WARP_COUNTDOWN_LOG_INTERVAL_SECONDS = 1f

/**
 * 边沿触发的阈值：任一轴变化超过这个量就立刻记一行。
 *
 * 0.05 ≈ 满行程的 5%。低于它的是死区边缘的抖动，记下来只会淹没真正的拖拽。
 */
private const val INPUT_LOG_CHANGE_THRESHOLD = 0.05f

/**
 * 窗外侧导航球的"宇宙世界附加层"：建世界时挂一份镜像，拆世界时把引用丢掉。
 *
 * ## 为什么两个方向都必须接（BUG-0027）
 *
 * `NavSpherePortalLayer.mirrors` 是按**世界根实体**索引的。只接 `decorate` 的话，
 * 删掉一扇窗之后那份引用永远留着：`worldCount()`（`nav status` 与建层日志都读它）会多报，
 * `render()` 每帧遍历已删除的世界，`debugReadout()` 取 `firstOrNull()` 还会指向一个
 * 已消失的世界。注册路径有、注销路径没有，是 `modular-decoupling` 里「扩展点要显式」的反例。
 *
 * @param layer 窗外侧镜像层（不拥有网格 / 材质，那些属于 `NavSphereRig`）
 */
private fun navPortalDecorator(layer: NavSpherePortalLayer): UniverseWorldDecorator =
    object : UniverseWorldDecorator {
        override fun decorate(world: Entity) {
            layer.attach(world)
        }

        override fun undecorate(world: Entity) {
            layer.detach(world)
        }
    }

/**
 * `RealPortholeUniverse` 的实现：把 `universe` 的星空能力接到渲染层。
 *
 * 放在组合根是为了守住依赖方向 —— `render` 只声明接口，`universe` 不认识 `render`。
 *
 * @param space 窗外宇宙的工厂
 */
private class StarPortholeUniverse(private val space: PortholeSpace) : RealPortholeUniverse {
    override val faceMaterial = space.portalMaterial

    override fun createWorldAt(
        windowId: Long,
        anchorWorldM: Vector3,
        viewport: WindowViewport?,
    ): Entity? = space.createUniverseWorld(windowId, anchorWorldM, viewport)

    /**
     * 窗被改形状 / 缩放 / 拖动：把新的窗面位姿交回 `PortholeSpace`。
     *
     * 不接这一步的后果是"窗变大、窗内还按旧边界画"：T2 地表铺到旧尺寸，
     * 星尘孔径预算（∝ 立体角）也永远停在建窗那一刻。
     */
    override fun updateWorldViewport(windowId: Long, viewport: WindowViewport?) {
        space.updateUniverseViewport(windowId, viewport)
    }

    /**
     * 窗被删 / 换墙重建：把 `PortholeSpace` 对这扇窗的全部引用一起摘掉。
     *
     * 不接这一步的后果是"注册路径有、注销路径没有"：`skyRigs` / `universeWorlds` /
     * `dustEntities` 会继续持有已删除的实体，每帧给死实体写变换（BUG-0027）。
     */
    override fun removeWorld(windowId: Long) {
        space.removeUniverseWorld(windowId)
    }
}

/**
 * [DEBUG_APPROACH_DEMO] 的状态机阶段。
 *
 * 顺序固定为"等开场 → 退到远点并停一会 → 走抵近 → 打完读数就停"：
 * 中间那 0.5 s 是为了让"远点的张角确实比到站小"在日志里看得出来，
 * 否则两组数字会挤在同一帧。
 */
private const val APPROACH_DEMO_WAIT = 0

/** 远点保持阶段。 */
private const val APPROACH_DEMO_HOLD_FAR = 1

/** 抵近进行中（按间隔打读数）。 */
private const val APPROACH_DEMO_WATCH = 2

/** 演示结束。 */
private const val APPROACH_DEMO_DONE = 3

/** 开场多少秒后开始演示：与星空演示错开，避免两批日志混在一起。 */
private const val APPROACH_DEMO_DELAY_SECONDS = 6f

/** 远点保持多久（秒）：足以让日志里出现一次"距≈286 m、半角≈0.7°"。 */
private const val APPROACH_DEMO_FAR_HOLD_SECONDS = 0.5f

/**
 * 读数间隔（秒）。
 *
 * 0.2 s：1.4 s 的动画能采到 7 个点，足以判断"距离单调下降、光球局部坐标在动"，
 * 又不会把日志刷成一片。
 */
private const val APPROACH_DEMO_LOG_INTERVAL_SECONDS = 0.2f

private const val TAG_EDITOR_HOST = "SpaceTraveler"

/**
 * 一颗天体在**当前帧**的物理几何：T2 曲壳带判据与着色器构造共用这一份。
 *
 * ## 为什么要单独一个类型
 *
 * 判据要的只有"半径 + 距离"，而着色器要的还有"是哪颗天体 / 球心方向"。
 * 以前判据读的是 `SkyBody.halfAngleDegrees`（**显示**半角，被截到 60°），
 * 着色器又各自重算一遍距离 —— 两处一旦不一致（一个用显示、一个用物理），
 * 就会出现"进了带却画的是另一颗天体"或"该进带却始终不进"。
 *
 * ## 单位
 *
 * [radiusAu] / [distanceAu] 都是 **AU**（系内局部坐标，与 `SystemCruiseState` 同一套）；
 * [centerDirection] 是 Stage 坐标下的单位方向。
 *
 * @param body 天体（`SkyBody.label` 与行星名一致）
 * @param planet 对应的行星；`null` = 中心天体（恒星 / 中子星 / 黑洞）
 * @param radiusAu 物理半径（AU）
 * @param distanceAu 船到球心的距离（AU）
 * @param centerDirection 眼睛 → 球心的单位方向（Stage）
 */
private class SurfaceBandGeometry(
    val body: SkyBody,
    val planet: Planet?,
    val radiusAu: Double,
    val distanceAu: Double,
    val centerDirection: DoubleVec3,
) {

    /**
     * **物理**半角（度）：`asin(R / d)`。
     *
     * 与 `SystemSkyLayout.bodiesOf` 里算显示角径用的是同一个函数，区别只是这里**不截**
     * 到 `MAX_HALF_ANGLE_DEG` —— 判据要的是"天体真的占多大"，不是"能画到多大"。
     */
    val halfAngleDegrees: Double =
        SystemSkyLayout.physicalHalfAngleDegrees(radiusAu, distanceAu).toDouble()
}

/**
 * 一帧判档用的头姿采样（`PortholeEditorHost.activityPoseSample`）。
 *
 * 把"眼位"与"是否可信"绑在一起，避免出现"某处传了眼位、某处忘了传可信标记"的
 * 半可信状态 —— 那种状态正是 BUG-0054 的成因。
 *
 * @property eyeM 眼睛位置（米，Stage 坐标）；不可信时是上一次可信值或兜底眼高
 * @property forward 头显正前方（Stage，单位向量）；不可信时是 Stage 正前方 −Z
 * @property trusted `false` = 平台没给真实头姿（零值占位 / 读取失败），此时**不判档**
 */
private class ActivityPoseSample(
    val eyeM: Vec3,
    val forward: Vec3,
    val trusted: Boolean,
)
