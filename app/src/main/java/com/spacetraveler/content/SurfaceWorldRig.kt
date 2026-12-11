package com.spacetraveler.content

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.avatar.AvatarHandBinding
import com.spacetraveler.avatar.AvatarMotion
import com.spacetraveler.avatar.AvatarMotionInput
import com.spacetraveler.avatar.AvatarMotionOutput
import com.spacetraveler.avatar.AvatarRig
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandTarget
import com.spacetraveler.avatar.AvatarLamp
import com.spacetraveler.avatar.AvatarLampGlow
import com.spacetraveler.avatar.adapter.AvatarGroundGlow
import com.spacetraveler.avatar.adapter.AvatarRigEntity
import com.spacetraveler.avatar.adapter.HandPoseSource
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureClassifier
import com.spacetraveler.avatar.gesture.HandGestureTracker
import com.spacetraveler.avatar.gesture.HandGestureEvidence
import com.spacetraveler.avatar.gesture.SwordFingerSwipeDetector
import com.spacetraveler.avatar.gesture.SwordSwipeEvent
import com.spacetraveler.egress.EgressPhase
import com.spacetraveler.egress.EgressPlacement
import com.spacetraveler.egress.EgressScene
import com.spacetraveler.egress.EgressScenePolicy
import com.spacetraveler.egress.HatchAnchors
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.egress.LightPillar
import com.spacetraveler.egress.ShipLandingPose
import com.spacetraveler.egress.SurfaceHandover
import com.spacetraveler.egress.adapter.SurfaceShipRig
import com.spacetraveler.landing.ShipLandingGear
import com.spacetraveler.lighting.adapter.SystemLightRig
import com.spacetraveler.lighting.SystemLightModel
import com.spacetraveler.locomotion.Holoport
import com.spacetraveler.locomotion.GunAim
import com.spacetraveler.locomotion.GunPointCommand
import com.spacetraveler.locomotion.GunPointController
import com.spacetraveler.locomotion.GunPointPhase
import com.spacetraveler.locomotion.HoloportAimResult
import com.spacetraveler.locomotion.HoloportDriver
import com.spacetraveler.locomotion.HoloportIndicatorPose
import com.spacetraveler.locomotion.HoloportInput
import com.spacetraveler.locomotion.HoloportPhase
import com.spacetraveler.locomotion.HoloportSettleRefusal
import com.spacetraveler.locomotion.HoloportStep
import com.spacetraveler.locomotion.ThumbstickSteering
import com.spacetraveler.locomotion.adapter.HoloportIndicator
import com.spacetraveler.locomotion.adapter.ThumbstickInput
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.celestial.photometry.StellarConstants
import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.surface.AtmosphereSky
import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.surface.CloudLayer
import com.spacetraveler.surface.GasGiantSeaFloor
import com.spacetraveler.surface.GroundShadow
import com.spacetraveler.surface.GroundSkyLook
import com.spacetraveler.surface.GroundSkyOrientation
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.surface.SunDisk
import com.spacetraveler.surface.SurfaceAmbientLight
import com.spacetraveler.surface.SurfaceAmbientLightModel
import com.spacetraveler.surface.SurfaceColorizer
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SurfaceSkyDistance
import com.spacetraveler.surface.SurfaceSunLight
import com.spacetraveler.surface.SurfaceSunLightModel
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainPath
import com.spacetraveler.surface.VehicleSummonPlacement
import com.spacetraveler.surface.TerrainStreamer
import com.spacetraveler.surface.cloud.CloudDomeParams
import com.spacetraveler.surface.cloud.CloudDomeGpuSteps
import com.spacetraveler.surface.cloud.CloudLayerSpec
import com.spacetraveler.surface.cloud.SurfaceSkyDomeParams
import com.spacetraveler.surface.tiled.TileBudget
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.debug.command.DebugCommand.SurfaceWorldLayer
import com.spacetraveler.debug.DEBUG_PAIRED_PORTAL_DOOR_FLIP
import com.spacetraveler.debug.perf.ProbeMeter
import com.spacetraveler.portal.DoorAnchorPairing
import com.spacetraveler.portal.DoorFaceSide
import com.spacetraveler.portal.DoorPose
import com.spacetraveler.portal.DoorTraversal
import com.spacetraveler.portal.MaskSpec
import com.spacetraveler.portal.PairedPortalModel
import com.spacetraveler.portal.PairedPortalPairing
import com.spacetraveler.portal.PortalDoorAnchor
import com.spacetraveler.portal.PortalDoorWalkTrajectory
import com.spacetraveler.portal.PortalTraversal
import com.spacetraveler.portal.PortalWindowOcclusion
import com.spacetraveler.portal.RoomDepthSource
import com.spacetraveler.surface.adapter.HoverVehicleRig
import com.spacetraveler.surface.adapter.DisabledHorizonShadowSource
import com.spacetraveler.surface.adapter.GroundShadowDisc
import com.spacetraveler.surface.adapter.StageGroundSampler
import com.spacetraveler.surface.adapter.SurfaceAmbientRig
import com.spacetraveler.surface.adapter.TerrainSurfaceRig
import com.spacetraveler.surface.GateGroundSample
import com.spacetraveler.surface.GatePlacement
import com.spacetraveler.surface.SurfaceGatePlacement
import com.spacetraveler.portal.adapter.PortalDoorRig
import com.spacetraveler.surface.TerrainTakeoverGate
import com.spacetraveler.surface.groundSkyLook
import com.spacetraveler.tablet.TERRAIN_CHUNK_SHADER_PATH
import com.spacetraveler.tablet.surface.SurfaceBandAssembly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SURFACE_WORLD = "SpaceTraveler"

/** 一秒的纳秒数（`Double` 形式，给云演化时间等需要小数秒的地方用）。 */
private const val NANOS_PER_SECOND = 1_000_000_000.0

/**
 * 加载遮罩（"循环光影"）的颜色：浅蓝白。加法混合下它就是"加多少光"。
 *
 * 取偏蓝而不是纯白：与出舱口光柱同一色族（`SurfaceShipRig.PILLAR_COLOR`），
 * 让"遮罩 → 光柱"读起来是同一件事的两个阶段。
 */
private const val CURTAIN_RED = 0.62f
private const val CURTAIN_GREEN = 0.80f
private const val CURTAIN_BLUE = 1.0f

/** 呼吸光的中心不透明度（0–1）与振幅。低于 0.35 时会露出黑底，高于 0.9 时看不出"在呼吸"。 */
private const val CURTAIN_BASE_OPACITY = 0.62f
private const val CURTAIN_PULSE_AMPLITUDE = 0.16f

/** 呼吸频率（弧度/秒）。2.4 rad/s ≈ 0.38 Hz，比心跳慢一点，不像故障闪烁。 */
private const val CURTAIN_PULSE_RAD_PER_SECOND = 2.4

/** 淡出时长（秒）：与 `docs/design/surface-world.md` §5 的 0.8 s 同一口径。 */
private const val CURTAIN_FADE_SECONDS = 0.8

/**
 * 装配超时（秒）。超过它就不再等：停在当前画面并打日志。
 *
 * 20 s 的来历：舱内建窗最坏 1.5 s + 地形首批块 1–8 s + 飞船 1 s，再留一倍余量。
 * 超时后**不回舱** —— 回舱会把玩家丢进另一个半加载场景，比停在半成品里更难查。
 */
private const val CURTAIN_TIMEOUT_SECONDS = 20.0

/** 眼离地高度的兜底值（米）与允许区间：平台首帧给零值时不要把地形摆到脚下 0 m。 */
private const val FALLBACK_EYE_HEIGHT_M = 1.6
private const val MIN_EYE_HEIGHT_M = 0.8
private const val MAX_EYE_HEIGHT_M = 2.5

/**
 * 人偶影子的**半影宽度**（米）。
 *
 * 真实半影来自太阳张角（0.27°）× 离地高度，1.7 m 的人只有几毫米；但纯硬边影子
 * 在低分辨率移动 VR 上会闪成一排锯齿。0.10 m 是"看得软、又不糊掉腿的缺口"的取值。
 */
private const val AVATAR_SHADOW_PENUMBRA_M = 0.10

/**
 * 飞船影子的**半影宽度**（米）。
 *
 * 船体离地 3–6 m，半影按几何本该更宽（≈ 0.5 m）；取 0.45 m 让翼尖边缘不至于糊成一团，
 * 同时保留"椭圆盘"那种贴纸感的反面 —— 翼与机身之间要能看出缺口。
 */
private const val SHIP_SHADOW_PENUMBRA_M = 0.45

/**
 * 行星飞行器召唤落点纯函数在 `surface/VehicleSummonPlacement.kt`
 * （`VehicleSummonPlacement.DISTANCE_M` 是唯一一份距离常量）。
 */

/**
 * 人偶影子网格每边采样点数：20×20 = 400 顶点。
 *
 * 人偶的覆盖矩形约 1 m 见方 ⇒ 格距 5 cm，两条腿（半径 0.10 m、间距 0.21 m）分得开；
 * `replaceWithMeshModel` 约 4.6 ms/次（KB 06 §7.4.1 的 11.5 ms/千顶点）。
 */
private const val AVATAR_SHADOW_RESOLUTION = 20

/**
 * 飞船影子网格每边采样点数：26×26 = 676 顶点（约 7.8 ms/次）。
 *
 * 船的覆盖矩形低太阳时会到 40 m 量级 ⇒ 格距 1.5 m；再高就超出重建预算，
 * 再低则翼展（半径 1.1 m）会被采样成一条糊边。船停着时几乎不重建，所以取上限。
 */
private const val SHIP_SHADOW_RESOLUTION = 26

/** 影子浓度系数的上限（`surface world shadow strength` 用；产品恒 1）。 */
private const val MAX_SHADOW_STRENGTH = 2f

/** 取一半的除数（用于"船体中心高度 = 船高 / 2"这类换算，避免散落的 0.5 字面量）。 */
private const val HALF_SHARE = 0.5

/**
 * 房间中心（米，Stage 水平坐标）：`DemoRoom` 的口径 —— Stage 原点就是房间中心 / 玩家脚下。
 *
 * 只用于摇杆走"对齐"的舒适度判据（玩家离中心 > 1.2 m 时拒绝本次对齐）。
 * 平台没有给出房间边界的现成 API，所以取 Stage 原点而不是"扫出来的房间中心"。
 */
private val ROOM_CENTER_STAGE: HorizontalPoint = HorizontalPoint.ORIGIN

/** 指示弧日志的"距离实质变化"阈值（米）：小于它不重复打日志（72 Hz 会刷屏）。 */
private const val LOGGED_AIM_STEP_M = 0.05

/**
 * `avatar probe hold` 的采样窗口（帧）。
 *
 * 150 帧：模拟器 20–30 fps ⇒ 5–7 s，够"发指令 → 走到形象可见 → 连拍取证"这一整个调试回合；
 * 数值判据（`avatar probe`）用的是 45 帧的短窗口，不需要这么长。
 */
private const val AVATAR_VISUAL_HOLD_FRAMES = 150

/**
 * 取"落点地面反照率"时声明的采样足迹（米）。
 *
 * 2 m：环境光是**低频**项，不需要米级细节；同时又不能放宽到大陆尺度
 * （`CONTINENT_FOOTPRINT_M`），否则同一座山会被当成低地取色 ——
 * 2026-11-24 实测就是这样把暖沙取成了深绿 `(0.07,0.11,0.04)`。
 * 真实反照率贴图的 mip 由这个足迹选择，所以它同时决定"看到的是哪一级贴图"。
 */
private const val AMBIENT_GROUND_ALBEDO_FOOTPRINT_M = 2.0

/**
 * `T3-CLOUD` 读数行的最小间隔（纳秒）。
 *
 * 2 s：与 `docs/design/tellux-visual-alignment.md` §8 的"每 2 s 一行"同值。
 * 更密会让日志淹没帧日志（这条与 `T3-DIAG` 一样是逐帧可打的），更疏则抓不到
 * "云量在某一帧突变"的时刻。
 */
private const val CLOUD_READOUT_INTERVAL_NANOS = 2_000_000_000L

/**
 * `T3-FRAME` 环形缓冲的样本数：120 帧 ≈ 2 s（60 Hz）。
 *
 * 取 2 s 是为了让 p95 落在**同一批**瓦片上传（几秒一次）之内 —— 窗口跨过两次上传时
 * p95 会被摊平，"放开槽位后峰值帧时"就量不出来了。
 */
private const val FRAME_SAMPLE_CAPACITY = 120

/** 遮罩所处的阶段。 */
enum class SurfaceCurtainPhase {
    /** 装配中：呼吸光。 */
    LOADING,

    /** 就绪后淡出。 */
    FADING,

    /** 已经收掉（之后不再写材质）。 */
    HIDDEN,
}

/**
 * 一帧的读数（只用于日志与"遮罩该不该收"的判定）。
 *
 * @param residentChunks 在画的地形块数
 * @param wantedChunks 本帧计划的地形块数
 * @param eyeAboveGroundM 眼离地高度（米）
 * @param curtain 遮罩阶段
 * @param terrainReady 地形首批块是否已够（判据复用 [TerrainTakeoverGate]）
 */
data class SurfaceWorldTick(
    val residentChunks: Int,
    val wantedChunks: Int,
    val eyeAboveGroundM: Double,
    val curtain: SurfaceCurtainPhase,
    val terrainReady: Boolean,
)

/**
 * **地表世界装配层**：把舱内那套地形 / 天空在 `StageStyle.Mixed` 里重挂一遍。
 * （`Mixed` 而不是 `Full`：舱外门 `B2` 面要靠 `PASSTHROUGH` 看见真实房间，
 * `Full` 会把透传关掉。代价是天穹 + 地形必须盖满整个视野，见
 * `EgressStageTransition.SURFACE_STAGE_STYLE`。）
 *
 * ## 它做什么
 *
 * 1. 用一个**无 Portal** 的宇宙世界（[PortholeSpace.createSurfaceWorld]）承载星点 / 银河带；
 * 2. 复用 [com.spacetraveler.surface.adapter.TerrainSurfaceRig] 画地形 —— 高度场是**交接来的实例**，
 *    所以与舱内逐顶点相同（不是"同参数重建"）；
 * 3. 复用 `PortholeSpace` 的地面天空 API（穹顶 / 云 / 太阳盘），**不重写天空**；
 * 4. 复用 [SurfaceShipRig] 放整机 + 光柱 + 光环，水平位置由 [EgressPlacement.shipWorldForLandingPoint] 反解；
 * 5. 装配期间在眼睛外画一层**呼吸光壳**，就绪后 0.8 s 淡出。
 *
 * ## 坐标口径（关键）
 *
 * 地形锚点是**进场那一刻的脚下点**（[originStageM]），之后玩家走动**不改锚点** ——
 * 世界必须钉在房间里，人从它上面走过去；如果每帧把锚点改成"当前脚下"，
 * 山会跟着人滑，玩家一动就会以为"地形在飘"。
 *
 * 单帧 update 里传给地形 rig 的 `viewpoint` = `锚点 + 上方向 × 眼高`，
 * `eyeAboveGround` = 眼高 ⇒ 接触点正好落在锚点上（与舱内"窗心下方 = 接触点"同一套换算）。
 *
 * ## 生命周期
 *
 * [attach] → [update] 每帧 → [release]（**先**摘实体、关自建资源，**再**由 Stage 侧 `space.dispose()`）。
 * 任何一步失败都降级（少画一样），不抛给 Stage：地表"能站、有光"比"每样都在"优先。
 */
class SurfaceWorldRig(
    private val content: SpatialViewContent,
    private val space: PortholeSpace,
    private val skyRadiusM: Float,
    private val context: Context,
) {
    /** 后台生成作用域：跟着本 rig 的生命周期走，`release()` 时取消。 */
    private val buildScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 追踪空间（Stage）→ 本 Stage 内容空间的换算器。
     *
     * 手挂件（[AvatarHandBinding]）与手枪指向都拿它把 `HandFrame` 换到 content：
     * 形象实体在 content 里，用 Stage 腕位会让手相对模型偏一个房间向量
     * （舱内真机实测 `|T| = 25.6 cm`，见 `docs/review/2026-12-09-coordinate-space-audit.md`）。
     */
    private val stageFrame = StageToContentFrame(content)

    /**
     * 地面天空的网格装配（穹顶 / 云 / 云团）。
     *
     * `reliefOf` 只为 T2 曲壳带服务，本 rig **不调用** T2 路径（地表没有窗），
     * 所以给程序化途径即可；写成 lambda 而不是空实现，是为了将来接"地表远山"时不用改签名。
     */
    private val bands = SurfaceBandAssembly { _, body -> com.spacetraveler.surface.ProceduralTerrainRelief(body.seed) }

    /** 地形流式 rig。槽位数与舱内同一个默认值：两边的"能画几块"预算必须一致。 */
    private var terrainRig: TerrainSurfaceRig? = null

    /**
     * 天空层半径顶到上限的告警是否已经打过（BUG-0217）。
     *
     * 顶到上限意味着"加法天空层比地形远"这条不变式失效，画面会出现那圈硬边；
     * 只在第一次越线时打一条 `SURFACE-WORLD` 告警，避免高高度时每帧刷屏。
     */
    private var skyLayerCeilingWarned: Boolean = false

    /** 摇杆走的落点指示器（弧 + 落点圈）；`null` = 还没建 / 建失败。 */
    private var indicator: HoloportIndicator? = null

    /**
     * 随身光的**贴地光池**（`avatar/adapter/AvatarGroundGlow`）；`null` = 还没建 / 建失败。
     *
     * 与 [indicator] 同一时机创建（锚点钉住之后），因为每帧要按地面高度重采顶点。
     * 地形不吃点光源（自写着色器图），"照亮脚下"这件事只能由它画出来。
     */
    private var groundGlow: AvatarGroundGlow? = null

    /**
     * 贴身软影子（`surface/adapter/GroundShadowDisc`）：人偶 / 飞船各一块。
     *
     * ## 为什么这里自己画，而不是开平台阴影
     *
     * 地形是自写着色器图，平台 `DirectionalLightComponent` 的阴影贴图投不到它上面；
     * 官方 `GroundShadowComponent` 又固定"影子在物体正下方"（跟着光源不动）。
     * 所以要"影子随太阳偏"这件事只能由这两个贴地面片画出来，几何与浓度见 [GroundShadow]。
     *
     * `null` = 还没建 / 建失败（只少一层影子，地形与船照常）。
     */
    private var avatarShadow: GroundShadowDisc? = null
    private var shipShadow: GroundShadowDisc? = null

    /**
     * 影子总开关（产品值 = 开）。**唯一的写者**是 [setShadowVisible] / 调试通道。
     *
     * 关掉时把 `strength = 0` 传进 `tick`，两类影子一起隐藏 —— 取证 A/B 只需要一次调用，
     * 不用在两个实体上各切一次（那会让"关了一半"变成可能的中间态）。
     */
    private var shadowVisible: Boolean = true

    /** 影子浓度系数（产品值 = 1，0–2；调试通道可加倍用于 A/B 判读）。 */
    private var shadowStrength: Float = 1f

    /**
     * 最近一帧的**太阳 Stage 方向**（单位向量，Stage 坐标）；`null` = 还没算过。
     *
     * 与太阳圆盘 / 平行光 / 穹顶同一个 `sunEnu` 乘 `look.enuToStage`（`applySky` 里写）。
     * 影子方向必须与"画面上的太阳在哪"同源 —— 两套方向会让影子相对太阳错位（BUG-0057 的形态）。
     */
    private var lastSunStage: Vec3? = null

    /** 最近一次摆船时的船体原点（Stage 水平坐标，米）；`null` = 还没摆过。 */
    private var lastShipXZ: HorizontalPoint? = null

    /** 最近一次摆船时的船体中心离地高度（米，已乘显示缩放）；`0` = 还没摆过。 */
    private var lastShipCenterHeightM: Double = 0.0

    /** 最近一次摆船时脚下的地形接触面高度（Stage Y，米）；音源位置要它把"离地高度"还原成坐标。 */
    private var lastShipGroundY: Double = 0.0

    /**
     * 最近一次摆船时的机头偏航（弧度；与 `Stage` 口径一致：0 = 机头朝 −Z）。
     *
     * 影子骨架的 +X = 机头、+Z = 右翼，靠它转到 Stage；不另存一套朝向。
     */
    private var lastShipYawRadians: Double = 0.0

    /**
     * 随身光开关（产品值 = 开）。**唯一的写者**是 [setAvatarLampEnabled] / 调试通道。
     *
     * 为什么状态放在 rig 而不是形象实体里：形象可能加载失败（`avatarRig == null`），
     * 但随身光池仍然要能开关（它不依赖 GLB）。点光源那一半由 [applyLampToAvatar] 同步过去。
     */
    private var avatarLampEnabled: Boolean = true

    /** 随身光强度（流明，产品值 = [AvatarLamp.DEFAULT_INTENSITY]）。同上，rig 内唯一写者。 */
    private var avatarLampIntensity: Float = AvatarLamp.DEFAULT_INTENSITY

    /**
     * Stage 水平坐标 → 地面（弧的落点解算用）。
     *
     * 只在**锚点钉住之后**才有意义（换算要用锚点在 Stage 里的位置），所以它在第一帧
     * 有效头姿之后才创建；之前的瞄准请求一律回"还没钉住"。
     */
    private var groundSampler: StageGroundSampler? = null

    /** 飞船整机（光柱 / 光环在它内部）；`null` = 还没加载好或加载失败。 */
    private var shipRig: SurfaceShipRig? = null

    /**
     * 舱外门（成对矩形门里的地表那一扇）；`null` = 开关关着 / 还没建 / 建失败。
     *
     * 只在 [DEBUG_PAIRED_PORTAL_DOOR] 为 `true` 时创建（P4 取证），位置由
     * `PairedPortalModel.exteriorDoorPose` 给出。产品接线（R1 同帧成对、R7 显隐、R8 编辑锁）
     * 属于 P6，**不要**在渲染循环里加 `if (出舱)` 分支来凑。
     */
    private var exteriorDoor: PortalDoorRig? = null

    /**
     * 穿门请求的处理者（组合根注入）：返回 `false` = 已有切换在跑 / 导航句柄缺失。
     *
     * **只由组合根注入**，rig 不知道"回舱"是什么：这样删掉 `egress` 或换 Stage 方案时，
     * 这里不需要改（`modular-decoupling.mdc` 的"删掉模块只改组合根"）。
     */
    var onDoorTraversal: ((String) -> Boolean)? = null

    /**
     * 跨门判定的锚点（上一帧采样）。
     *
     * 为什么不是裸字段：世界是"人不动、世界动"的实现方式，门的**位置**每帧都变，
     * 所以"锚点什么时候有效"本身是一条规则。**走路**的位移不能作废锚点（那正是"人走过去"
     * 的实现形式），但**一次传送**（`avatar travel`，一帧几米）必须作废，否则会在净开口里
     * 插值出一个假跨越、把玩家送回舱内（BUG-0284）。规则收在 [PortalDoorAnchor] 里。
     */
    private val doorAnchor = PortalDoorAnchor()

    /**
     * 已经发出穿门请求、正在等 Stage 切换。
     *
     * 切换要几百毫秒（`closeStage()` + 重试 `openStage`），这期间眼位已经越过门平面：
     * 若照常按观察侧切到背面，窗面会先关闭、露出地表再切走 —— 那就是玩家看到的
     * "从房间弹出到地表"。所以这段时间**保持正面呈现**，让画面一次切完。
     */
    private var traversalPending: Boolean = false

    /**
     * 本扇舱外门是从舱内**第几代**配置派生出来的（R1 配对，来自 `SurfaceHandover`）。
     *
     * 与舱内 `door status` 的 `配对代数` 对照：相同 = 这扇门确实来自这次舱内配置。
     * 只做取证，不参与几何。
     */
    private var exteriorDoorGeneration: Long = -1L

    /**
     * 舱外门**摆位那一刻**的配对读数（R1）：门必须精确立在出舱点前方约定距离、正面朝出舱点。
     *
     * `null` = 还没摆位。存读数不存输入：之后世界平移（人走动）会改变 Stage 坐标，
     * 但"这扇门当初摆在哪"是事实，不该随眼位漂。
     */
    private var exteriorDoorPlacementPairing: DoorAnchorPairing? = null

    /**
     * 玩家用 `door place` 指定的舱外门位置：`(距离米, 相对船头偏角)`；`null` = 用默认位。
     *
     * 存**相对参数**而不是 Stage 坐标：世界平移（`totalWorldShiftM`）会整体挪动地表，
     * 存死坐标会让门留在原地、船走掉。重摆时由 [exteriorDoorDecision] 从当前出舱点重算。
     */
    private var exteriorDoorPlacementOverride: Pair<Double, Double>? = null

    /** 最后一次交接单里的飞船偏航（弧度）：`door place` 需要它才能把"朝向"换算成世界方向。 */
    private var exteriorDoorShipYawRadians: Float? = null

    /**
     * `door walk` 的假设眼位轨迹（**调试专用**，见 `DebugCommand.DoorWalk`）；`null` = 没在走。
     *
     * 模拟器头位挪不动（KB C34），而舱外门的判据是"人跨过门平面"——
     * 没有这条轨迹就只能靠真人走过去验，模拟器上永远测不到回舱那段。
     * 轨迹只替换**喂给判定的眼位**，不动物理头姿、不改 Stage 状态
     * （`first-principles.mdc` §四：调试后门不得进产品路径）。
     */
    private var doorWalk: PortalDoorWalkTrajectory? = null

    /**
     * 当前生效的遮罩配置（`d_far` + 来源）；`null` = 还没算过。
     *
     * 只用来**去重日志**：`d_far` 在稳态下是常量，每帧打一行会把 logcat 冲掉。
     * 去重键用整份 [MaskSpec]（含来源），这样"来源从网格掉到兜底"也会被记下来。
     */
    private var lastMaskSpec: MaskSpec? = null

    /**
     * 地表太阳平行光（`DirectionalLightComponent` 的适配封装）；`null` = 还没建或建失败。
     *
     * 与舱内那盏灯是**两份实体**：舱内 Stage 拆除时那盏跟着走，地表必须自己挂一盏
     * （同一套换算与写入节流，见 [SystemLightRig]）。没有它，PBR 飞船只剩自发光，
     * 机腹 `5–17/255`（`design/egress.md` §5 欠账）。
     */
    private var sunLightRig: SystemLightRig? = null

    /** 环境光（IBL）；`null` = 平台建不出来（画面退回没有环境光）。 */
    private var ambientRig: SurfaceAmbientRig? = null

    /**
     * 下半球地面反弹份额的**调试覆盖值**（产品值 = [SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE]）。
     *
     * 只由 `surface world env bounce <0…1>` 改写；[applyAmbientLight] 每帧把它传给模型。
     * 放在这里而不是只放在 rig 里，是因为 rig 可能还没建（首帧）或被关掉 ——
     * 那时也要能记住"这一轮实验要的份额是多少"，否则重新打开会悄悄回到产品值。
     */
    private var ambientGroundBounceShareOverride: Float = SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE

    /**
     * 落点地表的**未受光底色**（线性光）：环境光下半球的色相来源。
     *
     * `null` = 取不到（还没 attach 或高度场异常），下半球退回天空色。
     * 落点固定 ⇒ 只算一次；见 [groundAlbedoOf]。
     */
    private var ambientGroundAlbedo: LinearRgb? = null

    /** 是否已经尝试过求落点底色（失败也算"试过"，避免每帧重复采样噪声）。 */
    private var ambientGroundAlbedoResolved: Boolean = false

    /**
     * 最近一帧的**直射阳光份额**（0–1，`SurfaceSunLightModel.daylightShare(sunUp)`）。
     *
     * 环境光下半球按它衰减（[SurfaceAmbientLightModel.effectiveBounceShare]）：白天 `1`，
     * 暮光段连续下降，太阳落到地平线以下（仰角 ≤ −5.7°）为 `0`。
     *
     * 为什么要在这里存一份：调试入口 `surface world env bounce` 要在**同一帧的口径**下
     * 立刻重建贴图（`SurfaceAmbientRig.setGroundBounceShare`），而 rig 自己不知道太阳高度。
     * 初值 `1` = "还没算过太阳"，此时按白天满直射处理（不会误把反弹清零）。
     */
    private var ambientSunlightShare: Float = 1f

    /** 交接单（只读；`null` = 还没 attach）。 */
    private var handover: SurfaceHandover? = null

    /**
     * 本场景地表外观配方（在 [attach] 里按交接单的表面类别选定一次）。
     *
     * 岩质 = `PlanetAppearanceSource.appearanceOf(ROCKY, body)`；
     * 气巨 / 冰巨 = [GasGiantSeaFloor.appearanceOf]（光谱海色板）。
     * 天空穹顶（[applySky]）与落点底色（[groundAlbedoOf]）都读它 ——
     * 三处各取一次 `appearanceOf` 迟早会分叉成"地面灰白、天空地球蓝"。
     */
    private var surfaceAppearance: com.spacetraveler.celestial.appearance.PlanetAppearance? = null

    /** 锚点（米，Stage 坐标）：进场那一刻的脚下点。`null` = 还没拿到有效头姿。 */
    private var originStageM: Vec3? = null

    /**
     * 摇杆走（Holoport）的状态机：**唯一**的形象位置来源。
     *
     * 每帧只在锚点钉住之后推进（[update]）。推杆量的来源见 [stickSource]：
     * 产品路径读右手柄摇杆（[thumbstick]），模拟器没有摇杆轴时用调试通道
     * [setSimulatedStick]（KB 05 C15）。
     */
    private val driver: HoloportDriver = HoloportDriver()

    /** 右手柄摇杆轴（SDK 适配层）；`null` 读数 = 没有这个输入，按"摇杆在中心"处理。 */
    private val thumbstick: ThumbstickInput = ThumbstickInput()

    /** 本帧推杆量的来源。产品恒为 [StickSource.LIVE]；`avatar stick` 会切成调试。 */
    private var stickSource: StickSource = StickSource.LIVE

    /** 本帧**有效**的推杆量（0…1）。默认 0 = 不推杆（[HoloportPhase.IDLE]，形象跟头显）。 */
    private var stickMagnitude: Float = 0f

    /** 调试通道设的推杆量（0…1）；只在 [StickSource.DEBUG] 下生效。 */
    private var debugStickMagnitude: Float = 0f

    /** 调试推杆的方位覆盖（弧度，绕 +Y）；`null` = 用头部偏航（产品口径）。 */
    private var debugStickYawOverrideRadians: Float? = null

    /** 最近一次读到的右手摇杆原始分量（给 `avatar status`；`null` = 没有信号）。 */
    private var lastRawStick: ThumbstickInput.Reading? = null

    /**
     * 自进场以来累计的世界平移量（米，Stage 水平面）：`avatar align` 每发生一次加一次。
     *
     * 世界里**不跟地形一起重算**的东西（飞船 / 光柱落点）必须按它挪，
     * 否则对齐之后飞船会"跟着玩家一起瞬移"（那是错的：飞船钉在世界上）。
     */
    private var totalWorldShiftM: HorizontalPoint = HorizontalPoint.ORIGIN

    /** 出舱光柱落点的 Stage 水平位置（米）：进场第一帧钉住，之后只随累计平移走。 */
    private var egressLandingStageXZ: HorizontalPoint? = null

    /** 上一次 [update] 的脚下水平位置（米，Stage）：调试回执与对齐日志用；`null` = 还没头姿。 */
    private var lastEyeGround: HorizontalPoint? = null

    /**
     * 上一次 [update] 拿到的**眼睛位置**（米，Stage）。
     *
     * 只给"不经过 update 的摆位路径"用（首帧装配、`avatar travel` 的调试落位）：
     * 那里没有本帧 `eyeWorldM` 参数，但头的显隐仍然要按真实眼位判，不能退回"第一人称一律藏"。
     * `null` = 还没拿到过头姿（此时 [AvatarHeadVisibility.hidden] 会按降级判据走）。
     */
    private var lastEyeStageForAvatar: Vec3? = null

    /**
     * 最近一帧的**头部偏航**（弧度，绕 +Y，`Holoport.yawOf` 口径）。
     *
     * 调试虚拟位移（`avatar travel`）没给方位时沿它走：取头部而不是取推杆方位，
     * 因为"往哪走"在取证时就是"往哪看"，而推杆方位可能被调试覆盖写过。
     */
    private var lastHeadYawRadians: Float = 0f

    /**
     * 最近一帧的**头部前向**（Stage 坐标，水平分量才用；`null` = 还没头姿）。
     *
     * 召唤行星飞行器时用它决定"出现在玩家正前方多远、车头朝谁"：
     * 取水平投影，竖直分量丢掉（不能把载具挂到玩家看着的天空方向）。
     */
    private var lastHeadForwardStage: Vec3? = null

    /**
     * 行星飞行器（hud-4「行星飞行器」）：`null` = 还没加载。
     *
     * 只在玩家第一次召唤时异步加载（约 1 s），之后一直留在场景里，
     * 收起 / 放出只是 `setVisible`（可逆、不掉帧）。
     */
    private var vehicleRig: HoverVehicleRig? = null

    /** 飞行器正在加载（防止同一帧连点两次发两次 `loadSuspend`）。 */
    private var vehicleLoading: Boolean = false

    /** 飞行器的加载作用域：跟本 rig 生命周期走，[release] 时取消。 */
    private var vehicleScope: CoroutineScope? = null

    /**
     * 飞行器的**世界固定落点**（Stage 坐标，米，**未含** [totalWorldShiftM]）。
     *
     * 存"世界平移前"的坐标而不是当前 Stage 坐标：世界平移（松杆对齐）会让整片地形挪，
     * 飞行器钉在世界上就必须跟着挪同样的量，否则玩家走两步载具就跑到脚下。
     * 摆位时用 `base + totalWorldShiftM` 现算，与`egressLandingStageXZ` 同一条口径。
     */
    private var vehicleBaseM: Vec3? = null

    /** 飞行器召唤时的机头偏航（弧度，绕 +Y，0 = 机头朝 −Z）：车头永远对着召唤时玩家的方向。 */
    private var vehicleYawRadians: Float = 0f

    /**
     * 上一次为"指示弧出现"打日志时的落点距离（米）；`NaN` = 当前没有弧。
     *
     * 用途只有一个：把 72 Hz 的逐帧瞄准压成"距离实质变化才打一行"，
     * 否则一次推杆会刷出上百行 `AVATAR: 指示弧`，把对齐那行冲掉。
     */
    private var lastLoggedAimDistanceM: Double = Double.NaN

    /**
     * 最近一帧的移动读数（给 `avatar status` 用）。
     *
     * 放进一个数据类而不是一堆松散字段：调试回执要一次说清"阶段 / 形象位置 / 速度 / 累计平移"，
     * 分开暴露会让 Stage 那边拼出两种口径。
     */
    var lastLocomotion: HoloportStep? = null
        private set

    /** 形象实体（GLB + 骨架 + 片段）；`null` = 还没加载好或加载失败。 */
    private var avatarRig: AvatarRigEntity? = null

    /**
     * 手部数据源（手柄位姿 / 手部 26 关节）；`null` = 形象还没装配或已释放。
     *
     * ## 为什么跟形象同生命周期
     *
     * 手挂件是形象的一部分（`AvatarFpHandL/R` 是 GLB 里的节点）。形象没装配时开追踪
     * 只是白占会话；形象释放后再读数据会写到已经 destroy 的实体上。
     *
     * ## 唯一写者
     *
     * [startHandSource] / [release] 建与拆；每帧只有 [update] 读它（`sample()` 不抛）。
     */
    private var handSource: HandPoseSource? = null

    /** 最近一帧的手部数据（`avatar hand status` 用；空 = 这一帧没有手）。 */
    var lastHandFrames: List<HandFrame> = emptyList()
        private set

    /** 右手手势的多帧稳定器（进入 3 帧 / 退出 2 帧；唯一写者：[update]）。 */
    private val rightHandGestureTracker = HandGestureTracker()

    /**
     * 剑指竖直滑动判定器（召唤 / 收起 HUD 切换按钮）。
     *
     * 时间用本类自建的单调时钟 [handClockSeconds]，**不用 `System.nanoTime()` 转 Float**：
     * 进程跑一小时后 `nanoTime/1e9` 已到 1e4 量级，Float 只剩约 1 ms 分辨率，
     * 0.15 s 的窗口判据会被量化噪声弄偏。
     */
    private val swordSwipe = SwordFingerSwipeDetector()

    /** 剑指滑动事件（组合根接到 HUD 切换按钮的召唤 / 收起）。 */
    var onSwordSwipe: ((SwordSwipeEvent) -> Unit)? = null

    /** 本帧剑指是否在"占用"手（滑动前后吞掉捏合点击，见手势规范 §五「互斥」）。 */
    var swordSuppressesPointer: Boolean = false
        private set

    /** 上一帧是否处于剑指：只用于打「→ Sword / ← Sword」两行状态日志。 */
    private var swordActiveLastFrame: Boolean = false

    /** 手部采样用的单调时钟（秒，从本 Rig 建起来开始累加）。 */
    private var handClockSeconds: Float = 0f

    /**
     * 上一帧右手是否稳定为捏合 —— 取**上升沿**用，避免按住不放连点。
     *
     * 捏合是本项目的系统默认"点击"手势（见 `docs/design/hand-gestures.md`）：
     * 它不产生位移，只在"刚捏上"那一帧往 HUD 点击通道注入一次。
     */
    private var rightPinchHeld: Boolean = false

    /**
     * 捏合点击的消费端（由组合根接到 HUD 射线的 `injectClick()`）。
     *
     * 为什么不在这里直接持有点击通道：本 Rig 属于地表世界，HUD 弹窗属于 Stage 层，
     * 两者解耦（`modular-decoupling.mdc`）——这里只把"玩家捏了一下"作为事件抛出去。
     */
    var onPinchTap: (() -> Unit)? = null

    /** 最近一帧稳定后的右手手势 + 判定依据（`avatar gesture status` 用）。 */
    var lastGestureEvidence: HandGestureEvidence = HandGestureEvidence.NONE
        private set

    /** 手枪指向移动的状态机（唯一写者：[advanceLocomotion]）。 */
    private val gunPoint = GunPointController()

    /** 本帧手枪移动给推杆的命令（`avatar gesture status` 用）。 */
    var lastGunCommand: GunPointCommand = GunPointCommand.INACTIVE
        private set

    /** 最近一帧真的写进挂件的手（日志与取证用）。 */
    private var lastHandTargets: List<HandTarget> = emptyList()

    /** 形象动作状态机（唯一写者：主线程 [update]）。 */
    private val avatarMotion: AvatarMotion = AvatarMotion()

    /** 最近一帧的形象动作读数（给 `avatar status` 用）。 */
    var lastAvatarMotion: AvatarMotionOutput? = null
        private set

    /** 本帧是否收到"跳"（调试 / 将来的手柄键写，[update] 消费后清掉）。 */
    private var jumpRequested: Boolean = false

    /**
     * 调试图层：形象本体是否可见（`avatar body on|off`）。
     *
     * 关掉 = 整机不画（连自己的身体与双手也不画）。产品路径本来就在全息移动段整机不画
     * （第三人称已移除，见 `applyAvatarPose`），这一条开关是给"这块画面是谁画的"取证用的。
     */
    var debugAvatarVisible: Boolean = true

    /** 遮罩阶段（单一写者：本类的主线程 update）。 */
    var curtain: SurfaceCurtainPhase = SurfaceCurtainPhase.LOADING
        private set

    /** 遮罩淡出起始时刻（`System.nanoTime()`）；`null` = 还没开始淡出。 */
    private var fadeStartNanos: Long? = null

    /** 是否已经打过"世界参数"那行日志（只打一次：用来与舱内 `T3-DIAG` 逐项对比）。 */
    private var worldParamsLogged: Boolean = false

    /** 是否已经打过"太阳平行光"那行日志（只打一次：与舱内 `SYSTEM-LIGHT` 逐项对照）。 */
    private var sunLightLogged: Boolean = false

    /** 环境光参数是否已打过一次日志（同 `sunLightLogged` 的理由）。 */
    private var ambientLogged: Boolean = false

    /** 进场时刻（`System.nanoTime()`）：超时判定用。 */
    private var attachNanos: Long = 0L

    /**
     * 本进程的起点（`System.nanoTime()`，构造时取）：**云演化时间**的零点。
     *
     * 为什么不用 [attachNanos]：进出一次 Stage 就会重置，云会在着陆瞬间"跳回"初始形态
     * —— 那是穿过云层时最容易被看见的破绽。用进程起点，云的漂移在整段会话里连续。
     */
    private val sessionStartNanos: Long = System.nanoTime()

    /** 飞船加载是否**已有结论**（成功或失败都算）：遮罩不能无限等一个失败。 */
    private var shipSettled: Boolean = false

    /** 是否打过"超时"日志（只打一次）。 */
    private var timeoutLogged: Boolean = false

    /** 最近一帧的读数。 */
    var lastTick: SurfaceWorldTick? = null
        private set

    /**
     * 最近一帧**真的写进 GPU 云穹顶着色器**的参数；`null` = 这一帧走的是 CPU 云
     * （或还没开启 GPU 实现）。
     *
     * 单一写者 [applySky]。`cloud status` 靠它回答"云量 / 眼高 / 太阳方向到底喂了什么"，
     * 而不是靠"开关是开的"推测 —— 材质加载失败会静默退回 CPU，那种情况下开关仍是 `true`。
     */
    private var lastGpuCloudParams: CloudDomeParams? = null

    /**
     * 最近一帧**真的写进 GPU 合成天空穹顶**的云参数；`null` = 这一帧走的是
     * 顶点色穹顶 + 独立云穹顶。
     *
     * 单一写者 [applySky]。`cloud status` 用它在"合成天空"与"两条独立层"之间给出判据 ——
     * 只看 `DebugSwitches.cloudGpu` 会把"材质加载失败已降级"误报成"GPU 在画"。
     */
    private var lastGpuSkyParams: CloudDomeParams? = null

    /**
     * 上一次打 `T3-CLOUD` 读数行的时刻（`System.nanoTime()`）。
     *
     * 每 2 s 一行（`docs/design/tellux-visual-alignment.md` §8 的日志判据）：帧循环每帧都调
     * [applySky]，不节流会把日志淹没；而这一行是"云到底喂了什么参数"的唯一可引证据。
     */
    private var lastCloudLogNanos: Long = 0L

    /**
     * `cloud freeze on` 锁存的演化时刻（秒）：第一次看到开关打开时的实时秒数，冻结期间一直用。
     *
     * 为什么要锁存而不是取 0：`cloud freeze on` 的语义是"**停在现在这一片云上**"，
     * 取 0 会让每朵云都回到种子初态，看起来像"云瞬移"，取证时两张图的云形也会一起变。
     * `cloud freeze <秒>` 走显式值，不经过这个字段。
     */
    private var cloudEvolutionLatchedSec: Double? = null

    /**
     * 最近 [FRAME_SAMPLE_CAPACITY] 帧的帧间隔（毫秒）与地形 tick 耗时（毫秒）。
     *
     * 为什么要在产品路径里恒量：`SURF-12` 的槽位数（64 / 96）到底能不能放开，
     * 唯一判据是"放开之后还掉不掉帧"。没有这条读数，`P3` 只能靠"看起来卡不卡"决定，
     * 而模拟器帧时不能当真机帧时（`shared-knowledge-base.mdc` 的档位纪律）。
     *
     * 环形缓冲、单线程写（只在 [update] 里写），不参与任何渲染决策。
     */
    private val frameIntervalMs = DoubleArray(FRAME_SAMPLE_CAPACITY)

    /** 同 [frameIntervalMs]：本帧地形 tick（计划 + 调度 + 上传）的墙钟耗时（毫秒）。 */
    private val terrainTickMs = DoubleArray(FRAME_SAMPLE_CAPACITY)

    /** 环形缓冲当前写位置（0..[FRAME_SAMPLE_CAPACITY]−1）。 */
    private var frameSampleCursor: Int = 0

    /** 环形缓冲里已有的样本数（≤ [FRAME_SAMPLE_CAPACITY]）。 */
    private var frameSampleCount: Int = 0

    /** 上一次打 `T3-FRAME` 读数行的时刻；节流口径与 `T3-CLOUD` 相同（每 2 s）。 */
    private var lastFrameLogNanos: Long = 0L

    // ---- 调试图层开关（只给 `surface world <层> <on|off>` 用；产品恒为 true）----
    // 存在的理由：地表画面由四层叠出来，判断"这一片白是谁画的"必须能逐层关掉做 A/B
    // （`.cursor/skills/emulator-screenshot` §3）。

    /** 地形层是否可见（`false` 时流式调度按"零块"走，地形会被回收）。 */
    var debugTerrainVisible: Boolean =
        DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.TERRAIN)

    /** 地面天空穹顶是否可见。 */
    var debugSkyDomeVisible: Boolean =
        DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.SKY_DOME)

    /** 云层（穹顶 + 云团）是否可见。 */
    var debugCloudVisible: Boolean =
        DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.CLOUD)

    /**
     * 空气透视层（云前面那段空气，见 `AerialPerspective`）是否可见。
     *
     * 与 [debugCloudVisible] 分开：这一层的核心契约是"空白天区逐像素不变"，
     * 只有单独开关它才能量出这条恒等性质（连带云一起关，差值里混着云）。
     */
    var debugAirVisible: Boolean = DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.AIR)

    /** 飞船整机是否可见。 */
    var debugShipVisible: Boolean = DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.SHIP)
        set(value) {
            field = value
            shipRig?.setVisible(value)
        }

    /**
     * 回舱接引光柱的**当前** Stage 落点（米，XZ；已含累计世界平移）。
     *
     * 与 `applyBeacon` 用的是同一个坐标：光柱画在哪，回舱触发区就在哪，不可能错位。
     * `null` = 出舱落点还没钉住（还没有有效头姿 / 尚未装配完）。
     *
     * 为什么由 rig 提供而不是让 Stage 自己算：`egressLandingStageXZ` 与
     * `totalWorldShiftM` 都是私有的，且世界平移每帧在变；外面复制一份必然漂移。
     */
    fun boardingBeaconXZ(): HorizontalPoint? = egressLandingStageXZ?.let { it + totalWorldShiftM }

    /**
     * 飞船中心的**当前** Stage 坐标（米）：地表空间音效（起降声）的音源就在这里。
     *
     * 与影子用的是同一组量（`lastShipXZ` / `lastShipGroundY` / `lastShipCenterHeightM`），
     * 所以"影子在哪、声音就在哪"；世界平移已经算进 `lastShipXZ`（摆船时用的就是平移后的落点）。
     *
     * `null` = 还没摆过船（出舱交接或飞船装配未完成）。
     */
    fun shipCenterStageM(): Vec3? =
        lastShipXZ?.let { xz ->
            Vec3(
                x = xz.xM.toFloat(),
                y = (lastShipGroundY + lastShipCenterHeightM).toFloat(),
                z = xz.zM.toFloat(),
            )
        }

    /**
     * 太阳平行光是否可见（`surface world sun on|off` 调试图层）。
     *
     * 关掉是**把强度写 0**（不摘实体）：A/B 截图里"暗部消失了"就是这一处开关的效果，
     * 而摘实体再建要走一次实体创建（`createWithMeshModel` 约 0.5 s/次）。
     * 重新打开后下一帧由 [applySunLight] 按当前太阳方向写回。
     */
    var debugSunlightVisible: Boolean =
        DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.SUNLIGHT)
        set(value) {
            field = value
            if (!value) sunLightRig?.hide()
        }

    /**
     * 环境光（IBL）是否可见（`surface world env on|off` 调试图层）。
     *
     * 与 [debugSunlightVisible] 是两条独立通道：关太阳时**机腹不会变暗**
     * （它不吃方向光），关环境光时机腹才会变暗。这个对比就是"这块暗缺哪种光"的判据。
     */
    var debugAmbientVisible: Boolean =
        DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.AMBIENT)
        set(value) {
            field = value
            ambientRig?.setEnabled(value)
        }

    /**
     * 调试用：改环境光强度指数并重建（`surface world env exponent <f>`）。
     *
     * @param value 新的指数（0…8，解析层已校验）
     * @return 是否生效（环境光还没喂过参数 / 平台拒绝时为 `false`）
     */
    fun debugSetAmbientExponent(value: Float): Boolean = ambientRig?.setIntensityExponent(value) == true

    /** 当前环境光强度指数；`null` = 环境光还没建过（`surface world` 状态行用）。 */
    val ambientIntensityExponent: Float?
        get() = ambientRig?.intensityExponent

    /**
     * 调试用：改下半球的**白天基准**地面反弹份额（`surface world env bounce <0…1>`）。
     *
     * 产品值固定为 [SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE]；这里改的值会一直生效到
     * Stage 重建，并且**同时改本 rig 的下一帧输入**（否则下一次 [applyAmbientLight] 会把
     * 它按产品值算回去，看起来像"改了没效果"）。
     *
     * 传进 rig 的是**有效值**（基准 × 当前直射份额）：夜里直射份额是 `0`，所以夜里改它
     * 不会让机腹亮起来 —— 这是有意的，见 [SurfaceAmbientLightModel.effectiveBounceShare]。
     * 要在夜里看下半球内容，请先在舱内 `sun phase` 把太阳抬起来再 `egress`。
     *
     * @param value 新的**基准**反弹份额（0–1，解析层已校验）
     * @return 是否立即生效；环境光还没喂过参数时为 `false`（值仍被记住，下一帧按它算）
     */
    fun debugSetAmbientGroundBounce(value: Float): Boolean {
        ambientGroundBounceShareOverride = value
        val effective = SurfaceAmbientLightModel.effectiveBounceShare(value, ambientSunlightShare)
        return ambientRig?.setGroundBounceShare(effective) == true
    }

    /** 当前下半球的**有效**地面反弹份额（含直射衰减；`surface world` 状态行用）。 */
    val ambientGroundBounceShare: Float
        get() = ambientRig?.groundBounceShare
            ?: SurfaceAmbientLightModel.effectiveBounceShare(
                ambientGroundBounceShareOverride,
                ambientSunlightShare,
            )

    /** 当前下半球的**白天基准**份额（调试入口改的那个值；状态行用来对照"有没有被夜面压掉"）。 */
    val ambientGroundBounceBaseShare: Float
        get() = ambientGroundBounceShareOverride

    /**
     * 当前下半球用的**落点地形底色**（线性光）；`null` = 取不到，下半球退回天空色。
     *
     * 状态行会把它打出来 —— "机腹偏褐了"必须能指到一个具体的地形色，
     * 而不是"看起来暖了一点"。
     */
    val ambientGroundAlbedoColor: LinearRgb?
        get() = ambientGroundAlbedo

    /**
     * 落点指示器是否可见（`surface world indicator on|off` 调试图层）。
     *
     * 关掉时**不写弧的几何**（连重建都跳过），这样 A/B 截图里"弧消失了"就是这一处开关的效果，
     * 而不是"弧被别的东西盖住了"。
     */
    var debugIndicatorVisible: Boolean =
        DebugSwitches.surfaceLayerPresetOf(SurfaceWorldLayer.INDICATOR)

    /**
     * 装配：挂地形 rig + 建天空网格。**不**建飞船（异步，见 [loadShip]）。
     *
     * @param handover 舱内交接单（高度场 / 天体 / 太阳 / 天球旋转都在里面）
     * @return `false` = 地形 rig 建不出来（天空与飞船仍会画）
     */
    fun attach(handover: SurfaceHandover): Boolean {
        this.handover = handover
        attachNanos = System.nanoTime()
        // 右手摇杆轴：产品路径的推杆来源。模拟器没有摇杆（KB C15），启动成功也只会没有事件，
        // 此时 `current()` 返回 null ⇒ 推杆量恒 0 ⇒ 退回"身体走"，不会把场景卡在 AIM。
        thumbstick.start()
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 开始装配 ${handover.describe()}")
        if (!handover.isSelfConsistent()) {
            // 不自洽 = 采集点取错了方向。仍然装配（画面能看），但必须留证据：
            // 这类错误的表现是"地形整体偏一段"，不写日志就永远查不到采集点。
            Log.w(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 交接单不自洽（落点高度=${handover.groundHeightM} " +
                    "高度场=${handover.field.contactHeightM(handover.anchorDirection)}）",
            )
        }
        // 气巨 / 冰巨：站在**光谱海面**上（P2-B10 第二阶段，2026-11-30）。
        // 交接单里的高度场已经是恒 0 的伪高度场（`TerrainHeightField.flat`，接触面 = 流体层顶
        // 10 bar），所以海面本来就是平的，地形 rig 不需要为它换一套网格生成器。
        // 唯一要换的是**颜色**：条带色板是"从太空看这颗星"，脚下要的是光谱海色板。
        // 组合根在这里选定外观（`GasGiantSeaFloor`），rig 自己不判类别。
        val seaFloor = GasGiantSeaFloor.isSeaFloor(handover.surfaceKind)
        if (handover.surfaceKind != PlanetSurfaceKind.ROCKY && !seaFloor) {
            Log.w(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 表面类型=${handover.surfaceKind} 不是岩质（只会画天空与飞船）",
            )
            return false
        }
        surfaceAppearance =
            if (seaFloor) {
                GasGiantSeaFloor.appearanceOf(handover.surfaceKind, handover.body)
            } else {
                PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, handover.body)
            }
        if (seaFloor) {
            // R18：这里原来连用 3 次 `surfaceAppearance!!.palette.first()`。它只在气态天体分支走到，
            // 而 `palette` 此时"理论上"已算好 —— 但那是注释级保证，不是类型级。改成空安全链 +
            // 兜底文本，行为不变（算好了就走同一句），只是不会因为一次未就绪就崩掉整条出舱链路。
            val seaColor = surfaceAppearance?.palette?.firstOrNull()
            val seaColorText =
                if (seaColor == null) {
                    "(色板未就绪)"
                } else {
                    "(${"%.3f".format(seaColor.r)}, ${"%.3f".format(seaColor.g)}, ${"%.3f".format(seaColor.b)})"
                }
            Log.i(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 气态天体的光谱海地表 类型=${handover.surfaceKind} " +
                    "流层顶高=${handover.groundHeightM}m 海面色=$seaColorText",
            )
        }
        // 太阳平行光先挂：它是"看得见飞船"的前提，且不依赖地形 / 飞船加载
        // （建不出来只降级成"没有直射光"，画面里就是既有的暗部欠账）。
        sunLightRig = SystemLightRig.attach(content)
        ambientRig = SurfaceAmbientRig.attach(context, content)
        val rig =
            runCatching {
                TerrainSurfaceRig(
                    content = content,
                    universeWorld = { space.sharedUniverseWorldRoot() },
                    buildScope = buildScope,
                    // 与舷窗路径同一套槽位口径：瓦片流 64、环带 36（`DebugSwitches.terrainPath`）。
                    // 这里只在 `attach`（落地 / 出舱）读一次：走在地表时改路径要重新进出一次。
                    slotCapacity =
                        if (DebugSwitches.terrainPath == TerrainPath.TILED) {
                            TileBudget.SLOT_CAPACITY_TARGET
                        } else {
                            TerrainStreamer.DEFAULT_SLOT_CAPACITY
                        },
                    terrainPath = DebugSwitches.terrainPath,
                    // 与舱内同一个片元路径：两条路径的色板 / 雾 / 光照口径不同，
                    // 地表若降级成顶点色，出舱瞬间地形会换个脸色（`gpu-dual-path.mdc` 同一理由）
                    shaderMaterialPath = TERRAIN_CHUNK_SHADER_PATH,
                    // 自阴影先关：真烘是 512² 后台任务，地表首帧不需要它就能看；
                    // 差异只在"背光面是否有软阴影"，记在 `surface-world.md` §9
                    horizonSource = DisabledHorizonShadowSource,
                )
            }
                .onFailure {
                    Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 地形 rig 建失败（只画天空）-> ${it.message}")
                }
                .getOrNull()
                ?: return false
        terrainRig = rig
        // 载具照明灯（2026-12-11）：出舱后船就停在接引光柱旁边，灯留着 —— 这是
        // "落地以后落点还被照得清清楚楚"的那个因果，不是给玩家头顶点一盏头灯。
        rig.setShipLampGain(DebugSwitches.shipLampGain)
        val attached =
            rig.attach(
                body = handover.body,
                field = handover.field,
                sunDirection = handover.sunDirectionBody,
                appearanceOverride = surfaceAppearance,
            )
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 地形上下文已挂 attach=$attached")
        return attached
    }

    /**
     * 加载飞船整机（异步，主线程协程里调）。
     *
     * 失败时把 [shipSettled] 置真：遮罩不能等一个永远不会来的模型。
     */
    suspend fun loadShip() {
        val handover = handover ?: return
        val rig =
            runCatching { SurfaceShipRig.load(content) }
                .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船加载抛异常 -> ${it.message}") }
                .getOrNull()
        shipRig = rig
        shipSettled = true
        // 调试图层开关可能在飞船就绪前就被关掉了：这里补一次，避免"关了又自己出现"。
        rig?.setVisible(debugShipVisible)
        if (rig == null) {
            Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船不可用（本场景只画地形与光柱占位）")
            return
        }
        val contentModel =
            EgressScenePolicy.contentFor(
                scene = EgressScene.SURFACE,
                phase = EgressPhase.ON_SURFACE,
                playerCount = handover.playerCount,
            )
        rig.applyContent(contentModel, EgressScenePolicy.litPillarSlots(handover.playerCount))
        // 直立矩形舱外门 2026-12-06 按用户需求停用：出舱 / 回舱一律走
        // 「舱内地面圆形盖」与「地表飞船尾部光束 + HUD 弹窗确认」，不再保留穿透门。
        // 门一旦被建出来，`tickExteriorDoor` 就会在玩家走过门平面时**自动**回舱，
        // 绕过「是否返回驾驶舱？」的确认 —— 手枪指向移动把形象走到门口时被弹回舱内，
        // 就是这个旧触发在生效。字段与 tick 的判空分支保留，需要门时只改这一处。
        exteriorDoor = null
        placeShip(rig, handover)
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船已装配（${rig.originM}）")
    }

    /**
     * 加载虚拟形象（异步，主线程协程里调）。
     *
     * 与 [loadShip] 同一时机：装配阶段结束前把两件"要读文件"的东西都发出去，
     * 遮罩就不必等两轮。失败只降级（看不到形象），不阻塞走动与对齐。
     */
    suspend fun loadAvatar() {
        val rig =
            runCatching { AvatarRigEntity.load(content) }
                .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 形象加载抛异常 -> ${it.message}") }
                .getOrNull()
            ?: return
        avatarRig = rig
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 形象已装配 片段=${rig.clipNames} 部件=${rig.presentPartNames}")
        // 手部数据源与形象同生命周期：形象在，手挂件才有地方写
        startHandSource()
        // 形象的 PBR 点光源按 rig 里的开关 / 强度补一次（光池那半在创建时就独立存在）
        applyLampToAvatar()
        // 首帧就该站在玩家脚下：不等第一次 update 才"从原点冒出来"
        // （还没头姿 ⇒ 传 null 让头走降级判据，下一次 update 会立刻按真实距离纠正）
        lastLocomotion?.let { applyAvatarPose(it, 0.0, null) }
    }

    /**
     * 启动手部数据源（`HandTrackingProvider` + `ControllerTrackingProvider`）。
     *
     * 失败只降级：没有手数据 ⇒ 刚性手挂件不画（手臂停在静止姿势），不影响走动与对齐。
     */
    private fun startHandSource() {
        if (handSource != null) return
        val source =
            runCatching { HandPoseSource(context) }
                .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 手部数据源创建失败 -> ${it.message}") }
                .getOrNull()
                ?: return
        val started =
            runCatching { source.start() }
                .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 手部数据源启动失败 -> ${it.message}") }
                .getOrDefault(false)
        if (!started) {
            Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 手部数据源不可用（手挂件不画，手臂停在静止姿势）")
            return
        }
        handSource = source
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 手部数据源已启动 ${source.label}")
    }

    /**
     * 每帧推进：地形 / 天空 / 遮罩 / 摇杆走。
     *
     * @param eyeWorldM 当前眼睛位置（米，Stage 坐标）；平台还没给头姿时传 `null`
     * @param headForward 当前头部前向（Stage 坐标，不必单位化）；`null` = 头姿不可用。
     *   摇杆走的"推杆方位 = 头部偏航"要用它（与 `Holoport.yawOf` 同一口径）
     * @param floorY 地板平面（米，Stage 坐标）。地形接触面会落在这个高度上
     * @param deltaSeconds 距上一帧的秒数
     */
    fun update(
        eyeWorldM: Vec3?,
        headForward: Vec3?,
        floorY: Double,
        deltaSeconds: Double,
    ): SurfaceWorldTick {
        // 顺序契约见 `frame.SurfaceFrameStage`（本函数对应 EYE_ANCHOR → FRAME_READOUT 共 11 段），
        // 由 `SurfaceFrameStageOrderTest` 读源码锁住。挪动下面任何一段之前先读那张表的 why。
        val handover = handover
            ?: return SurfaceWorldTick(0, 0, 0.0, curtain, terrainReady = false)
        val nowNanos = System.nanoTime()
        val eye = eyeWorldM
        if (eye != null && originStageM == null) {
            // 第一帧有效头姿：把锚点钉在脚下。之后**不再改**（人从世界上走过去）
            val origin = Vec3(eye.x, floorY.toFloat(), eye.z)
            originStageM = origin
            egressLandingStageXZ = HorizontalPoint(eye.x.toDouble(), eye.z.toDouble())
            Log.i(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 锚点已钉 脚下=${origin.describe()} 眼高=${"%.2f".format(eye.y - floorY)}m",
            )
            shipRig?.let { placeShip(it, handover) }
            // 锚点定下来才能把 Stage 水平坐标换算成天体方向（见 StageGroundSampler 的换算链）
            createLocomotionRig(origin)
        }
        val origin = originStageM
        if (eye != null) lastEyeGround = HorizontalPoint(eye.x.toDouble(), eye.z.toDouble())
        lastEyeStageForAvatar = eye
        if (headForward != null) lastHeadForwardStage = headForward
        val eyeHeightM =
            if (eye == null) {
                FALLBACK_EYE_HEIGHT_M
            } else {
                (eye.y - floorY).toDouble().coerceIn(MIN_EYE_HEIGHT_M, MAX_EYE_HEIGHT_M)
            }

        // 摇杆走必须在"地形摆放之前"推进：对齐会挪锚点，本帧的地形与天空要按新锚点画，
        // 否则对齐那一帧会先画旧世界再跳一下（一帧的可见错位）。
        // 手部采样必须比摇杆解算早：手枪指向是本帧推杆输入的一种（见 resolveStickCommand）。
        handClockSeconds += deltaSeconds.toFloat().coerceAtLeast(0f)
        sampleHandGesture()
        advanceLocomotion(headForward, deltaSeconds, lastGestureEvidence.gesture)
        // 形象必须在摇杆走之后摆：本帧的形象位置 / 速度 / 朝向都来自上一步的输出
        lastLocomotion?.let { applyAvatarPose(it, deltaSeconds, eye) }
        // 随身光池跟形象脚下走（可见时形象就在玩家脚下；全息移动段跟着形象走，标记落点）
        lastLocomotion?.let { tickGroundGlow(it) }

        var resident = 0
        var wanted = 0
        if (origin != null) {
            val frame =
                SurfaceFrame(
                    anchorDirection = handover.anchorDirection,
                    bodyRadiusM = handover.surfaceRadiusM,
                    anchorAltitudeM = handover.groundHeightM,
                )
            // 视点 = 锚点 + 上 × 眼高；与 eyeAboveGround 同一个数 ⇒ 接触点回到锚点。
            // 锚点的 Y 不是恒 0：世界平移后它表示"锚点那片地在 Stage 里的高度"（见 applyWorldShift）。
            val currentOrigin = originStageM ?: origin
            val viewpoint = Vec3(currentOrigin.x, (currentOrigin.y + eyeHeightM).toFloat(), currentOrigin.z)
            val tickStartedNanos = System.nanoTime()
            val tick =
                terrainRig?.update(
                    frame = frame,
                    skyToStage = handover.skyToStage,
                    viewpointWorldM = viewpoint,
                    eyeAboveGroundM = eyeHeightM,
                    // 无注视偏好：地表这一轮不做"看向哪边就优先铺哪边"（与舱内等价于全向）
                    viewDirectionBody = DoubleVec3.ZERO,
                    deltaSeconds = deltaSeconds,
                    isTerrainEnabled = debugTerrainVisible,
                )
            recordFrameSample(deltaSeconds, (System.nanoTime() - tickStartedNanos) / 1_000_000.0)
            resident = tick?.residentChunkCount ?: 0
            wanted = tick?.wantedChunkCount ?: 0
        }
        applySky(handover, eye)
        tickShadows()
        applyBeacon(eye, originStageM)
        // 舱外门的观察侧（P4 的 A2-1 分侧呈现）：眼位拿不到就沿用上一帧判定
        eye?.let { tickExteriorDoor(it) }
        // 起落架动画：每帧推进并在播完后钉在末帧（平台会自己循环，见 SurfaceShipRig.update）
        shipRig?.update(deltaSeconds.toFloat())

        val ready =
            shipSettled && wanted > 0 &&
                resident >= TerrainTakeoverGate.requiredResidentChunks(wanted)
        advanceCurtain(nowNanos, ready)
        logFrameReadoutOnce(eyeHeightM, resident, wanted)
        return SurfaceWorldTick(
            residentChunks = resident,
            wantedChunks = wanted,
            eyeAboveGroundM = eyeHeightM,
            curtain = curtain,
            terrainReady = ready,
        ).also { lastTick = it }
    }

    /**
     * 释放：取消后台作用域 → 关飞船 → 关地形。
     *
     * 顺序与 BUG-0091 同一纪律：先摘实体 / 停后台任务，再放资源。
     * 宇宙世界（`PortholeSpace`）由 Stage 侧 `dispose()` 收尾，**不在这里**关。
     */
    fun release() {
        runCatching { buildScope.cancel() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 取消后台作用域失败 -> ${it.message}") }
        runCatching { vehicleScope?.cancel() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 取飞行器作用域失败 -> ${it.message}") }
        vehicleScope = null
        runCatching { vehicleRig?.dispose() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 行星飞行器释放失败 -> ${it.message}") }
        vehicleRig = null
        vehicleBaseM = null
        runCatching { thumbstick.stop() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 停止摇杆追踪失败 -> ${it.message}") }
        runCatching { handSource?.stop() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 停止手部数据源失败 -> ${it.message}") }
        handSource = null
        lastHandFrames = emptyList()
        lastHandTargets = emptyList()
        lastGestureEvidence = HandGestureEvidence.NONE
        gunPoint.reset()
        rightHandGestureTracker.reset()
        runCatching { avatarRig?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 形象释放失败 -> ${it.message}") }
        avatarRig = null
        runCatching { shipRig?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船释放失败 -> ${it.message}") }
        shipRig = null
        runCatching { exteriorDoor?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 舱外门释放失败 -> ${it.message}") }
        exteriorDoor = null
        lastMaskSpec = null
        runCatching { indicator?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 指示器释放失败 -> ${it.message}") }
        indicator = null
        runCatching { groundGlow?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 随身光池释放失败 -> ${it.message}") }
        groundGlow = null
        runCatching { avatarShadow?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 人偶影子释放失败 -> ${it.message}") }
        avatarShadow = null
        runCatching { shipShadow?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船影子释放失败 -> ${it.message}") }
        shipShadow = null
        groundSampler = null
        runCatching { terrainRig?.dispose() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 地形释放失败 -> ${it.message}") }
        terrainRig = null
        runCatching { sunLightRig?.release() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 太阳平行光释放失败 -> ${it.message}") }
        sunLightRig = null
        runCatching { ambientRig?.release() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 环境光释放失败 -> ${it.message}") }
        ambientRig = null
        runCatching { space.setSurfaceCover(0f, 0f, 0f, 0f) }
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 已释放")
    }

    /**
     * 建地表移动的两样东西：地面采样器 + 落点指示器（**只在锚点钉住之后**调用一次）。
     *
     * ## 为什么这样拆
     *
     * 采样器要把 Stage 水平坐标换算成天体方向（`StageGroundSampler`），它必须先知道
     * 锚点在 Stage 里的位置 —— 那是第一帧有效头姿才有的量。指示器与采样器相互独立，
     * 但都只建一次：网格对象建一次（`createWithMeshModel` 约 0.5 s/次，KB §7.4）。
     *
     * 失败一律降级：没有指示器时瞄准只写日志（弧画不出来），没有采样器时瞄准直接回"不可用"。
     */
    private fun createLocomotionRig(origin: Vec3) {
        val handover = handover ?: return
        if (groundSampler != null) return
        val frame =
            SurfaceFrame(
                anchorDirection = handover.anchorDirection,
                bodyRadiusM = handover.surfaceRadiusM,
                anchorAltitudeM = handover.groundHeightM,
            )
        groundSampler = StageGroundSampler(handover = handover, frame = frame, anchorStageM = origin)
        // 形象初始位置 = 锚点脚下（摇杆走的落点从这里量；不同步会让第一次推杆就"从别处出发"）
        driver.resetAvatar(HorizontalPoint(origin.x.toDouble(), origin.z.toDouble()))
        val createdIndicator =
            runCatching { HoloportIndicator.create(content) }
                .onFailure {
                    Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 指示器创建失败 -> ${it.message}")
                }
                .getOrNull()
        indicator = createdIndicator
        if (createdIndicator == null) {
            Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 落点指示器不可用（瞄准只写日志）")
        }
        // 随身光池：与采样器同批创建（它每帧要按地面高度重采顶点）。
        // 建不出来只降级成"脚下没有光"，不阻塞移动与形象（形象自己还有 PBR 点光源可用）。
        groundGlow =
            runCatching { AvatarGroundGlow.create(content) }
                .onFailure {
                    Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 随身光池创建失败 -> ${it.message}")
                }
                .getOrNull()
        if (groundGlow == null) {
            Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 随身光池不可用（地面只剩环境光）")
        }
        // 贴地软影子（人偶 / 飞船）：与光池同一时机创建，因为两者都要求"能按地面高度重采顶点"。
        // 建不出来只降级成"地上没有影子"，不阻塞移动与形象。
        avatarShadow =
            runCatching { GroundShadowDisc.create(content, "AvatarGroundShadow", AVATAR_SHADOW_RESOLUTION) }
                .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 人偶影子创建失败 -> ${it.message}") }
                .getOrNull()
        shipShadow =
            runCatching { GroundShadowDisc.create(content, "ShipGroundShadow", SHIP_SHADOW_RESOLUTION) }
                .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船影子创建失败 -> ${it.message}") }
                .getOrNull()
        if (avatarShadow == null || shipShadow == null) {
            Log.w(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 影子不完整（人偶=${avatarShadow != null} 飞船=${shipShadow != null}）—— 缺的那块不画",
            )
        }
    }

    /**
     * 调试：按"推杆到 [distanceM]"画一次落点指示器（`avatar aim <米>`）。
     *
     * 走的是与产品路径**同一个** `Holoport.resolveAim` + `HoloportIndicatorPose.of`，
     * 唯一差别是推杆量由距离反算（[Holoport.stickMagnitudeFor]）—— 模拟器没有可用的
     * 手柄摇杆轴，但落点解算 / 地形采样 / 弧的画法必须能在模拟器上验（设计 §6）。
     *
     * @param distanceM 期望水平距离（米，0…[Holoport.MAX_DISTANCE_M]，超出夹取）
     * @param originXZ 弧起点（玩家脚下的水平坐标，米，Stage）
     * @param yawRadians 推杆方位（弧度，绕 +Y；通常取头部偏航）
     * @return 一行回执（距离 / 落点高差 / 坡度 / 是否可用），宿主脚本据此判断
     */
    fun aimIndicator(distanceM: Double, originXZ: HorizontalPoint, yawRadians: Float): String {
        val sampler = groundSampler
        if (sampler == null) return "地面采样器还没就绪（要等第一帧有效头姿把锚点钉住）"
        val requested = distanceM.coerceIn(0.0, Holoport.MAX_DISTANCE_M)
        val stick = Holoport.stickMagnitudeFor(requested)
        val aimResult = Holoport.resolveAim(originXZ, yawRadians, stick, sampler)
        val aim =
            (aimResult as? HoloportAimResult.Aim)?.aim
                ?: return "avatar aim：推杆量 ${"%.2f".format(stick)} 仍在死区内（距离=${"%.2f".format(requested)}m）"
        val originGroundY = sampler.stageGroundYAt(originXZ)
        if (originGroundY == null) return "avatar aim：起点解析不到地形（${originXZ.describe()}）"
        if (!debugIndicatorVisible) {
            indicator?.hide()
            return "avatar aim：指示器图层已关（`avatar` 调试图层 off），只写读数不画弧"
        }
        val landingGroundY = aim.landing?.let { sampler.stageGroundYAt(it) }
        val pose =
            HoloportIndicatorPose.of(
                aim = aim,
                originStageM = Vec3(originXZ.xM.toFloat(), originGroundY.toFloat(), originXZ.zM.toFloat()),
                yawRadians = yawRadians,
                landingGroundYM = landingGroundY,
            )
        indicator?.tick(pose)
        val landingText = aim.landing?.describe() ?: "—"
        val slopeText = aim.landing?.let { "${"%.1f".format(sampler.slopeDegreesAt(it))}°" } ?: "—"
        val heightText =
            if (aim.landing == null || landingGroundY == null) "—" else "${"%.2f".format(landingGroundY - originGroundY)}m"
        val line =
            "avatar aim：距离=${"%.2f".format(aim.distanceM)}m（要求=${"%.2f".format(aim.requestedDistanceM)}m " +
                "缩短=${aim.shortened}）落点=$landingText 高差=$heightText 坡度=$slopeText " +
                "弧高=${"%.2f".format(aim.arcHeightM)}m 可用=${aim.isUsable} 阻塞=${aim.block}"
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: $line")
        return line
    }

    /** 调试：收起落点指示器（相当于松杆）。 */
    fun clearAimIndicator(): String {
        val indicator = indicator ?: return "指示器不可用（没有建出来）"
        indicator.hide()
        lastLoggedAimDistanceM = Double.NaN
        return "avatar aim：指示器已收起"
    }

    /**
     * 调试：设置"推杆量"（`avatar stick <0…1> [yaw°]`），下一帧起由 [driver] 走产品路径。
     *
     * ## 为什么这是一条**输入**而不是一次摆位
     *
     * 模拟器没有可用的手柄摇杆轴（KB C15），但"推杆 → 落点 → 形象走 → 松杆对齐"
     * 这条链路必须在模拟器上验（`design/avatar-and-locomotion.md` §6）。
     * 这里只伪造**摇杆读数本身**，之后落点解算 / 地形采样 / 世界平移全部走产品路径
     * （与 `.cursor/rules/first-principles.mdc` §四"自动驾驶不得摆位"同一条纪律）。
     *
     * @param magnitude 推杆量（0…1；≤ [Holoport.DEADZONE] 视为松杆，会触发对齐）
     * @param yawDegrees 推杆方位覆盖（度，绕 +Y；`null` = 用头部偏航，产品口径）
     * @return 一行回执（推杆量 / 期望距离 / 方位）；真正的走与对齐在下一帧的日志里
     */
    fun setSimulatedStick(magnitude: Float, yawDegrees: Float?): String {
        if (!magnitude.isFinite()) return "avatar stick：推杆量不是有限数（$magnitude）"
        val clamped = magnitude.coerceIn(0f, 1f)
        val yawRadians = yawDegrees?.let { Math.toRadians(it.toDouble()).toFloat() }
        stickSource = StickSource.DEBUG
        debugStickMagnitude = clamped
        debugStickYawOverrideRadians = yawRadians
        stickMagnitude = clamped
        lastLocomotion = null
        val yawText =
            if (yawRadians == null) {
                "头部偏航"
            } else {
                "${"%.1f".format(yawDegrees)}°"
            }
        val liveHint = "（`avatar stick live` 交回右手柄摇杆）"
        if (clamped <= Holoport.DEADZONE) {
            return "avatar stick：松杆（推杆量=${"%.2f".format(clamped)}）→ 下一帧执行对齐" +
                (groundSampler?.let { "" } ?: "（地面采样器还没就绪，本帧不会发生位移）") +
                liveHint
        }
        val requested = Holoport.requestedDistanceM(clamped)
        return "avatar stick：推杆量=${"%.2f".format(clamped)} 期望距离=${"%.2f".format(requested)}m 方位=$yawText" +
            "（下一帧起：弧出现、形象朝落点走；`avatar stick 0` 松杆对齐）$liveHint"
    }

    /**
     * 把推杆量交回**右手柄摇杆**（`avatar stick live`）。
     *
     * 与 [setSimulatedStick] 配对：调试通道设过推杆之后，产品输入就收不到生效了
     * （那会把"玩家推了没反应"伪装成输入坏了）。这条指令把来源切回 [StickSource.LIVE]，
     * 并清掉调试量。模拟器没有摇杆轴时切回来等于"恒松杆"，这是预期行为。
     *
     * @return 一行回执（含当前是否有摇杆信号）
     */
    fun useLiveStick(): String {
        stickSource = StickSource.LIVE
        debugStickMagnitude = 0f
        debugStickYawOverrideRadians = null
        stickMagnitude = 0f
        lastLocomotion = null
        val signal =
            if (thumbstick.hasSignal()) {
                "有摇杆信号"
            } else {
                "还没有摇杆信号（模拟器不派发摇杆轴，KB C15）"
            }
        return "avatar stick：推杆来源 = 右手柄摇杆（$signal）"
    }

    /**
     * 随身光源开关（`avatar lamp on|off`）。
     *
     * 一盏灯的两半一起开关：形象容器下的 PBR 点光源（飞船 / 形象吃光）+ 贴地光池
     * （地形不吃光，见 `avatar/AvatarLampGlow.kt`）。形象没装配时只有光池那半生效。
     *
     * @param visible `true` = 按当前强度点亮
     * @return 一行回执（含光池当前亮度）
     */
    fun setAvatarLampEnabled(visible: Boolean): String {
        avatarLampEnabled = visible
        applyLampToAvatar()
        return "avatar lamp：${if (visible) "点亮" else "熄灭"} ${lampLine()}"
    }

    /**
     * 随身光源强度（`avatar lamp intensity <f>`，**流明**，由 `AvatarLamp` 夹取）。
     *
     * @param intensity 期望强度（0 = 关灯）
     * @return 一行回执（含夹取后的实际值与光池亮度）
     */
    fun setAvatarLampIntensity(intensity: Float): String {
        avatarLampIntensity = AvatarLamp.clampIntensity(intensity)
        applyLampToAvatar()
        return "avatar lamp：强度=${"%.1f".format(avatarLampIntensity)}（请求=${"%.2f".format(intensity)}） ${lampLine()}"
    }

    /**
     * 贴地软影子总开关（`surface world shadow on|off`）。
     *
     * 一次管两块（人偶 + 飞船）：取证 A/B 要的是"同一机位、同一太阳下有没有影子"，
     * 分两次切会留下"只关了一半"的中间态，差值就不再是影子的贡献。
     *
     * @param visible `true` = 按当前浓度画
     * @return 一行回执（含当前浓度与两块影子是否装配）
     */
    fun setShadowVisible(visible: Boolean): String {
        shadowVisible = visible
        return "surface world：影子 -> ${if (visible) "显示" else "隐藏"} ${shadowLine()}"
    }

    /**
     * 召唤**行星飞行器**（hud-4「行星飞行器」）。
     *
     * ## 为什么"第一次召唤"要做三件事
     *
     * 1. 落点：玩家**正前方** [VEHICLE_SUMMON_DISTANCE_M] 米的地面（用头部前向的水平投影，
     *    不是推杆方位 —— 召唤意图是"我要的东西出现在我面前"）；
     * 2. 加载：`Entity.loadSuspend` 约 1 s，第一次点击只能回"加载中"，加载完自动放出；
     * 3. 记世界固定点：落点存成"世界平移前"的坐标（[vehicleBaseM]），
     *    玩家之后走动（世界平移）时载具留在原地，不会被"拖着走"。
     *
     * 已在场景里时只做"放出 + 按当前世界平移重摆"，不重复加载。
     *
     * @return 一行回执（合成面板没有 toast，日志 + 返回值是唯一反馈）
     */
    fun summonVehicle(): String {
        val base =
            vehicleBaseM ?: vehicleStandPointM()
                ?: return "行星飞行器：还没有可用落点（地表锚点 / 头姿未就绪）"
        vehicleBaseM = base
        vehicleYawRadians = vehicleNoseTowardsPlayerYaw()
        val rig = vehicleRig
        if (rig != null) {
            val placed = applyVehiclePlacement(rig, base)
            rig.setVisible(true)
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 行星飞行器 放出 placed=$placed ${rig.describe()}")
            return "行星飞行器 → 放出（${if (placed) "" else "摆位失败：根实体没有变换 · "}${rig.describe()}）"
        }
        if (vehicleLoading) return "行星飞行器：加载中（加载完自动放出）"
        vehicleLoading = true
        val scope =
            vehicleScope
                ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { vehicleScope = it }
        scope.launch {
            val loaded = HoverVehicleRig.load(content)
            vehicleLoading = false
            if (loaded == null) {
                // 失败不锁死：下次点击会重试（与望远镜"下一帧再试"同一个口径）
                Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 行星飞行器加载失败（下次召唤重试）")
                return@launch
            }
            vehicleRig = loaded
            val placed = applyVehiclePlacement(loaded, base)
            loaded.setVisible(true)
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 行星飞行器 首次召唤完成 placed=$placed ${loaded.describe()}")
        }
        return "行星飞行器 → 加载中（落点已记，加载完自动放出）"
    }

    /**
     * 收起行星飞行器（hud-4「行星飞行器」再点一次）。
     *
     * 只改显隐、不销毁：再次召唤要立刻出现（重建一次要 1 s + 一次贴图解码）。
     *
     * @return 一行回执
     */
    fun dismissVehicle(): String {
        val rig = vehicleRig ?: return "行星飞行器：还没召出（没有可收起的实例）"
        rig.setVisible(false)
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 行星飞行器 收起 ${rig.describe()}")
        return "行星飞行器 → 收起（${rig.describe()}）"
    }

    /** 行星飞行器一行读数（`surface vehicle` 调试指令 / hud-4 结果行共用）。 */
    fun vehicleLine(): String =
        when {
            vehicleRig != null -> vehicleRig?.describe() ?: "行星飞行器 —"
            vehicleLoading -> "行星飞行器：加载中"
            else -> "行星飞行器：未加载"
        }

    /**
     * 行星飞行器是否已放出（hud-4 的「行星飞行器」按钮状态读它）。
     *
     * 不要用 [vehicleLine] 的文案去判断："还没召出" 与 "召出又收起" 都要显示未放出，
     * 而两者的文案不同 —— 文本判断迟早漂。
     */
    fun isVehicleDeployed(): Boolean = vehicleRig?.visible == true

    /**
     * 飞行器的召唤落点（Stage 坐标，**未含**世界平移；`null` = 前提不足）。
     *
     * 玩家脚下 + 头部前向水平投影 × [VEHICLE_SUMMON_DISTANCE_M]，地面高度取采样器现算。
     * 头姿没有水平分量（抬头看天）时退回 −Z：宁可出现在"玩家正前方"这种默认朝向，
     * 也不要把载具挂到天上或原地叠在玩家身上。
     */
    private fun vehicleStandPointM(): Vec3? {
        val sampler = groundSampler ?: return null
        val eyeGround = lastEyeGround ?: return null
        val forward = lastHeadForwardStage
        val spot =
            VehicleSummonPlacement.spotFor(
                forwardX = forward?.x ?: 0f,
                forwardZ = forward?.z ?: -1f,
            )
        val xz =
            HorizontalPoint(
                eyeGround.xM + spot.offsetXM,
                eyeGround.zM + spot.offsetZM,
            )
        val groundY = sampler.stageGroundYAt(xz) ?: originStageM?.y?.toDouble() ?: return null
        // 存"世界平移前"坐标：摆位时再加 totalWorldShiftM（见 vehicleBaseM 的注释）
        return Vec3(
            (xz.xM - totalWorldShiftM.xM).toFloat(),
            groundY.toFloat(),
            (xz.zM - totalWorldShiftM.zM).toFloat(),
        )
    }

    /**
     * 机头朝向：让车头**对着玩家**（召唤时玩家就在落点后方 6 m）。
     *
     * 口径与限制都在 [VehicleSummonPlacement.spotFor]（纯函数，JVM 可测）。
     */
    private fun vehicleNoseTowardsPlayerYaw(): Float {
        val forward = lastHeadForwardStage
        return VehicleSummonPlacement.spotFor(
            forwardX = forward?.x ?: 0f,
            forwardZ = forward?.z ?: -1f,
        ).yawRadians
    }

    /**
     * 按当前世界平移把飞行器摆到它的世界固定点上。
     *
     * @param rig 飞行器
     * @param baseM 世界固定落点（Stage，未含平移）
     * @return `false` = 根实体没有变换 / 地面还没解析出来（下一帧没人重试，只在日志里留痕）
     */
    private fun applyVehiclePlacement(rig: HoverVehicleRig, baseM: Vec3): Boolean {
        val sampler = groundSampler ?: return false
        val xz =
            HorizontalPoint(
                baseM.x + totalWorldShiftM.xM,
                baseM.z + totalWorldShiftM.zM,
            )
        val groundY = sampler.stageGroundYAt(xz) ?: return false
        return rig.placeOnGround(Vec3(xz.xM.toFloat(), groundY.toFloat(), xz.zM.toFloat()), vehicleYawRadians)
    }

    /**
     * 影子"探针色"开关（`surface world shadow tint probe|normal`，只用于取证）。
     *
     * ## 为什么需要它
     *
     * 2026-11-29 实测：影子开关读回正常（`人偶=在画`），但同机位 A/B **整帧 0 像素差**。
     * 这时有两种完全不同的原因 —— "几何没被光栅化"和"黑色压深色地面看不出来"，
     * 截图分不开。把顶点 RGB 换成品红后：出画面 ⇒ 光栅化正常，问题在浓度/轮廓；
     * 仍不出 ⇒ 实体/材质/包围盒没进渲染。产品恒 `normal`。
     *
     * @param probe `true` = 品红实色，`false` = 正常透明黑
     * @return 一行回执
     */
    fun setShadowProbeTint(probe: Boolean): String {
        avatarShadow?.setProbeTint(probe)
        shipShadow?.setProbeTint(probe)
        return "surface world：影子探针色=${if (probe) "品红" else "正常"} ${shadowLine()}"
    }

    /**
     * 影子浓度系数（`surface world shadow strength <f>`，0–2）。
     *
     * 产品值恒 1；>1 只用于判读"影子到底压在哪些像素上"（1.5 时差异更容易从截图里量出来）。
     *
     * @param strength 期望系数（夹在 0–2）
     * @return 一行回执
     */
    fun setShadowStrength(strength: Float): String {
        if (!strength.isFinite()) return "surface world：影子浓度必须是有限数（当前 $strength）"
        shadowStrength = strength.coerceIn(0f, MAX_SHADOW_STRENGTH)
        return "surface world：影子浓度=${"%.2f".format(shadowStrength)} ${shadowLine()}"
    }

    /**
     * 影子一行读数：开关 / 浓度 / 两块是否装配 / 本帧太阳高度。
     *
     * 太阳高度要在这里报：`shadow off` 的画面差异为 0 时，"太阳是不是已经下山了"
     * 与"影子没画出来"是两种完全不同的原因，从截图上分不开。
     */
    fun shadowLine(): String {
        val sun = lastSunStage
        val sunText =
            sun?.let { "太阳上分量=${"%.2f".format(it.y)}" } ?: "太阳方向还没算过"
        // 三态文案抽成局部函数，避免在字符串模板里连写 `x!!.isVisible`（R18）
        fun stateOf(present: Boolean, visible: Boolean): String =
            when {
                !present -> "未接入"
                visible -> "在画"
                else -> "隐藏"
            }
        return "开关=${if (shadowVisible) "on" else "off"} 浓度=${"%.2f".format(shadowStrength)} " +
            "人偶=${stateOf(avatarShadow != null, avatarShadow?.isVisible == true)} " +
            "飞船=${stateOf(shipShadow != null, shipShadow?.isVisible == true)} " +
            sunText
    }

    /**
     * 随身光一行读数（`avatar status`）：点光源（PBR 那半）+ 光池（地形那半）。
     *
     * 两半必须分开报：只报"点光源已挂"会让人以为地面也被照亮了（模拟器上它照不亮地形）。
     */
    private fun lampLine(): String {
        val light = avatarRig?.lampLine() ?: "未接入（形象没装配）"
        val brightness = AvatarLampGlow.brightnessOf(avatarLampEnabled, avatarLampIntensity)
        val glow =
            if (groundGlow == null) {
                "未接入"
            } else {
                "亮度=${"%.2f".format(brightness)} 半径=${"%.0f".format(AvatarLampGlow.RADIUS_M)}m"
            }
        return "开关=${if (avatarLampEnabled) "on" else "off"} 点光源=[$light] 光池=[$glow]"
    }

    /**
     * 请求一次跳跃（调试通道 `avatar jump`；将来由手柄键写同一处）。
     *
     * 只置一帧的电平：真正起跳由 [AvatarMotion] 在下一帧按上升沿判定，
     * 所以这里不关心是否落地 —— "能不能跳"是状态机的事，不是输入的事（`modular-decoupling` 同一条）。
     */
    fun requestJump(): String =
        if (avatarRig == null) {
            "avatar jump：形象还没装配（本体不可见，跳跃不产生画面）"
        } else {
            jumpRequested = true
            "avatar jump：已请求（下一帧播 ${AvatarRig.JUMP.designName}，站住时生效）"
        }

    /**
     * 骨架关节可写性探针（`avatar probe`，V1）。
     *
     * 一次发两条结论：同帧"写→读"（平台是否接受写入）+ 布下跨帧保持探针
     * （写进去的姿态会不会在下一帧被动画系统盖掉）。后者约 2 s 后由 `avatar probe report` 取回。
     *
     * @return 一行回执（形象没装配时给出原因，不抛）
     */
    fun probeAvatarJoint(): String {
        val rig = avatarRig ?: return "avatar probe：形象还没装配（本场景不显示形象）"
        val immediate = rig.probeJointWritability()
        if (immediate.contains("关节可写（同一帧可读回）")) {
            return immediate + "\n" + rig.startJointHoldProbe()
        }
        return immediate
    }

    /** 跨帧保持探针的结论（`avatar probe report`）。 */
    fun probeAvatarJointReport(): String =
        avatarRig?.jointHoldReportLine() ?: "avatar probe：形象还没装配（本场景不显示形象）"

    /**
     * 按指定骨 / 角度布下跨帧保持探针（`avatar probe hold <骨> <度>`）。
     *
     * 与 [probeAvatarJoint] 同一套采样，只是换了目标骨与角度：数值判据用默认的左手 30°，
     * "写进去能不能出画"用头 / 脊椎 60–90°。
     *
     * @param boneName VRM 节点名（由解析层从口语名映射好）
     * @param yawDegrees 绕 +Y 的偏航（度）
     */
    fun holdAvatarJoint(boneName: String, yawDegrees: Float): String =
        avatarRig?.startJointHoldProbe(boneName, yawDegrees, totalFrames = AVATAR_VISUAL_HOLD_FRAMES)
            ?: "avatar probe：形象还没装配（本场景不显示形象）"

    /**
     * 一行移动读数（`avatar status`）：
     * 阶段 / 推杆 / 形象位置 / 速度 / 累计世界平移 / 脚下的地面高度 / 形象本体动作。
     *
     * `脚下地面` 是**对齐正确性**的判据：不论之前平移过多少次，玩家站在 Stage 原点，
     * 脚下的地形永远是 Stage Y ≈ 0（不为 0 就是竖直对齐算错了）。
     */
    fun avatarStatusLine(): String {
        val step = lastLocomotion
        val ground = groundSampler?.let { sampler -> lastEyeGround?.let { sampler.stageGroundYAt(it) } }
        val refusal =
            if (step?.settleRefusal == null || step.settleRefusal == HoloportSettleRefusal.NONE) {
                ""
            } else {
                " 上次对齐=${step.settleRefusal}"
            }
        val motion = lastAvatarMotion
        val body =
            if (avatarRig == null) {
                "未接入"
            } else {
                val clip = motion?.clip?.clipName ?: "—"
                val rate = motion?.playbackRate ?: 0f
                "${motion?.activity ?: "—"}/$clip 速率=${"%.2f".format(rate)} 可见=${
                    if (avatarRig?.visible == true) "是" else "否"
                }"
            }
        val stickText =
            when (stickSource) {
                StickSource.DEBUG ->
                    "调试通道（`avatar stick live` 交回手柄）" +
                        (debugStickYawOverrideRadians?.let { " + 方位覆盖" } ?: "")
                StickSource.LIVE ->
                    lastRawStick?.let { raw ->
                        "右手柄 x=${"%.2f".format(raw.x)} y=${"%.2f".format(raw.y)}"
                    } ?: "右手柄（无信号，模拟器不派发摇杆轴）"
            }
        val lamp = lampLine()
        val layout = avatarRig?.layoutLine() ?: "观察=未装配"
        return "AVATAR · 阶段=${step?.phase ?: "未推进"} 推杆=${"%.2f".format(stickMagnitude)} " +
            "形象=${step?.avatarGround?.describe() ?: "—"} " +
            "速度=${"%.2f".format(step?.avatarSpeedMps ?: 0.0)}m/s " +
            "累计平移=${totalWorldShiftM.describe()} " +
            "脚下地面=${ground?.let { "%.2f".format(it) } ?: "—"}m " +
            "指示器=${if (debugIndicatorVisible) "on" else "off"} " +
            "形象本体=$body 摇杆输入=$stickText 随身光=$lamp $layout$refusal"
    }

    /**
     * 手部读数（`avatar hand` / `avatar hand status`）：
     * 数据源 / 手部追踪状态 / 本帧有几只手 / 每只手的腕位姿 / 挂件写没写进去。
     *
     * ## 为什么单独一行
     *
     * "手没动"有三种完全不同的原因：没权限（数据源没起来）、有数据但挂件没写（换算 / 实体问题）、
     * 写了但看不见（观察方式或显隐问题）。挤在 `avatar status` 里会混在一起，
     * 所以这里把手部链路的三段各报一段。
     */
    fun avatarHandStatusLine(): String {
        val source = handSource
            ?: return "avatar hand：手部数据源未建立（形象还没装配 / 已释放）"
        val rig = avatarRig ?: return "avatar hand：形象还没装配"
        val frames = lastHandFrames
        val targets = lastHandTargets
        val hands =
            frames.joinToString(" | ") { frame ->
                val wrist = frame.joints[HandJointKind.WRIST]
                val kind = frame.source.name
                if (wrist == null) {
                    "${frame.side}=$kind(无腕关节)"
                } else {
                    val p = wrist.positionM
                    "${frame.side}=$kind (${"%.2f".format(p.x)},${"%.2f".format(p.y)},${"%.2f".format(p.z)})" +
                        " 关节=${frame.joints.size}"
                }
            }.ifEmpty { "无" }
        val inject = if (source.isInjecting()) "注入=on" else "注入=off"
        val tracking = if (source.handTrackingActive()) "在给数据" else "未启动/无数据"
        return "AVATAR-HAND · 来源=${source.label} 手部追踪=$tracking" +
            (source.handSupportName()?.let { " support=$it" } ?: "") +
            " $inject 本帧手=[$hands] 挂件目标=${targets.size} 问题=${source.lastIssue ?: "无"}" +
            " | ${rig.layoutLine()}"
    }

    /**
     * 打开 / 关闭**假手位姿注入**（`avatar hand inject on|off`）。
     *
     * 用途：模拟器的手柄位姿是静态占位（KB C37）、手部追踪要开实验室设置。
     * 注入走的是产品同一条 `HandJointSource.sample()` 出口，所以调的是"手挂件跟不跟位姿"本身。
     *
     * @param enabled true = 右手摆在脸前缓慢摆动（左手在身侧）
     */
    fun debugInjectHands(enabled: Boolean): String {
        val source = handSource ?: return "avatar hand：手部数据源未建立（形象还没装配 / 已释放）"
        source.injectTestPose(enabled)
        return "avatar hand inject：${if (enabled) "打开（双手摆在眼前 0.4m、指尖朝前，缓慢摆动）" else "关闭（回到手柄 / 手部追踪）"}" +
            " 来源=${source.label}"
    }

    /**
     * 手势读数（`avatar gesture` / `avatar gesture status`）：
     * 稳定手势 / 几何证据 / 手枪阶段 / 锁存落点 / 是否注入。
     *
     * 分开报"识别"与"状态机"两段：识别对了但状态机没动，通常是手部帧没进这条链路；
     * 状态机在动但形象不走，通常是落点不可用或推杆被别的来源覆盖。
     */
    fun avatarGestureStatusLine(): String {
        val source = handSource ?: return "avatar gesture：手部数据源未建立（形象还没装配 / 已释放）"
        val evidence = lastGestureEvidence
        val command = lastGunCommand
        val latched = gunPoint.latchedSample()
        val inject = source.injectedGestureOrNull()?.name ?: "off"
        return "AVATAR-GESTURE · 注入=$inject ${evidence.describe()}" +
            " | 手枪阶段=${gunPoint.phase.name} 接管=${command.active} 确认=${command.confirmed}" +
            " 推杆=${"%.2f".format(command.magnitude)} 方位=${"%.1f".format(GunAim.degrees(command.yawRadians))}°" +
            " 锁存=${"%.2f".format(latched.requestedDistanceM)}m 可用=${latched.usable}"
    }

    /**
     * 注入一个**合成手势**（`avatar gesture fist|gun|confirm|pinch|palm|off`），模拟器上验手势链路。
     *
     * @param gesture 要注入的手势；`null` = 关闭注入
     */
    fun debugInjectGesture(gesture: HandGesture?): String {
        val source = handSource ?: return "avatar gesture：手部数据源未建立（形象还没装配 / 已释放）"
        source.injectGesture(gesture)
        return "avatar gesture inject：${gesture?.name ?: "关闭（回到手柄 / 手部追踪）"}" +
            " 来源=${source.label}"
    }

    /**
     * 每帧推进摇杆走（`AIM → SETTLE`）并写落点指示器。
     *
     * 三段各自的动作（`design/avatar-and-locomotion.md` §2.3.3）：
     * - `AIM`：形象朝落点走，弧 + 落点圈**每帧**按同一个锚点重画（弧不随形象前进而前移）；
     * - `SETTLE`：一次世界平移（[applyWorldShift]），弧收起；
     * - `IDLE`：不写指示器 —— 调试探针 `avatar aim` 画的那条弧不该被这里抹掉。
     *
     * @param headForward 头部前向（Stage，不必单位化）；`null` = 头姿不可用（推杆方位退回 −Z）
     * @param deltaSeconds 本帧时长（秒）
     * @param gesture 本帧稳定后的右手手势（手枪指向 / 确认会抢走推杆输入）
     */
    private fun advanceLocomotion(headForward: Vec3?, deltaSeconds: Double, gesture: HandGesture) {
        val sampler = groundSampler ?: return
        val eyeGround = lastEyeGround ?: return
        val headYaw = Holoport.yawOf(headForward?.x ?: 0f, headForward?.z ?: -1f)
        lastHeadYawRadians = headYaw
        // 手枪指向：食指射线打到地面 → 折成"推杆量 + 世界方位"；不成立时返回 null
        val gunSample =
            GunAim.sample(
                avatarGround = driver.avatarGround,
                indexTipM = lastGestureEvidence.indexTipM,
                indexDirection = lastGestureEvidence.indexDirection,
                groundYAt = sampler::stageGroundYAt,
                sampler = sampler,
            )
        lastGunCommand = gunPoint.update(gesture, gunSample)
        val command = resolveStickCommand(headForward, headYaw)
        stickMagnitude = command.magnitude
        val yaw = command.yawRadians
        // 手枪瞄准中：画落点弧，但**不移动**（确认在下一步才把位移量交出去）。
        // 驱动这一帧是 Idle，不会自己画指示器，所以预览必须在这里补。
        val preview = lastGunCommand.previewAim
        if (preview is HoloportAimResult.Aim) tickIndicator(preview, yaw)
        val step =
            driver.advance(
                HoloportInput(
                    deltaSeconds = deltaSeconds,
                    headGround = eyeGround,
                    headYawRadians = yaw,
                    stickMagnitude = command.magnitude,
                    // 房间中心 = Stage 原点（`DemoRoom` 的口径：Stage 原点就是玩家脚下 / 房间中心）
                    roomCenter = ROOM_CENTER_STAGE,
                    // 出舱 = 整片星球，没有墙；平台的全景边界（约 1.5 m 物理球）也不是应用能取消的，
                    // 所以"玩家离房间中心太远"这条拒绝在Stage 里不成立（见 HoloportInput 的注释）。
                    enforceRoomCenterLimit = false,
                ),
                sampler,
            )
        lastLocomotion = step
        // 手枪确认后走到落点：驱动已站住（速度 0、仍在 AIM）就发起世界平移
        if (lastGunCommand.confirmed && step.phase == HoloportPhase.AIM && step.avatarSpeedMps == 0.0) {
            if (gunPoint.notifyArrived()) {
                Log.i(TAG_SURFACE_WORLD, "GUN: 已到落点，发起世界平移（锁存=${gunPoint.latchedSample().requestedDistanceM}m）")
            }
        }
        when (step.phase) {
            HoloportPhase.SETTLE -> {
                val shift = step.worldShift
                if (shift != null) {
                    applyWorldShift(
                        shift = shift,
                        avatarGround = step.avatarGround,
                        sampler = sampler,
                        eyeGround = eyeGround,
                    )
                }
                gunPoint.notifySettled()
                indicator?.hide()
                lastLoggedAimDistanceM = Double.NaN
            }
            HoloportPhase.AIM -> tickIndicator(step.aim, yaw)
            HoloportPhase.IDLE -> Unit
        }
    }

    /**
     * 本帧推杆解算（**唯一**决定"谁在写推杆量"的地方）。
     *
     * ## 产品路径（[StickSource.LIVE]）
     *
     * 右手柄摇杆 `(x, y)` → [ThumbstickSteering] 按头部朝向解成"推杆量 + 世界方位"。
     * 没有摇杆信号时返回"0 + 头部偏航"：不是失败，而是**摇杆在中心**（模拟器恒为这一档）。
     *
     * ## 调试通道（[StickSource.DEBUG]）
     *
     * `avatar stick <0…1> [yaw°]` 写死的量；`yaw°` 缺省时仍用头部偏航（与产品口径一致）。
     * 调试通道只是**输入**的替身，落点 / 行走 / 对齐仍走产品路径（`first-principles.mdc` §四）。
     *
     * @param headForward 头部前向（Stage，不必单位化）；`null` = 头姿不可用
     * @param headYaw 本帧头部偏航（弧度，`Holoport.yawOf` 口径）：调试通道没给方位时用它
     */
    private fun resolveStickCommand(headForward: Vec3?, headYaw: Float): StickCommand {
        // 手枪指向优先：食指锁到落点后，摇杆不再参与（确认帧锁存的就是这个方向与距离）
        val gun = lastGunCommand
        if (gun.active) return StickCommand(magnitude = gun.magnitude, yawRadians = gun.yawRadians)
        if (stickSource == StickSource.DEBUG) {
            return StickCommand(
                magnitude = debugStickMagnitude,
                yawRadians = debugStickYawOverrideRadians ?: headYaw,
            )
        }
        val reading = thumbstick.current()
        lastRawStick = reading
        if (reading == null) return StickCommand(magnitude = 0f, yawRadians = headYaw)
        val aim = ThumbstickSteering.resolve(headForward, reading.x, reading.y)
            ?: return StickCommand(magnitude = 0f, yawRadians = headYaw)
        return StickCommand(magnitude = aim.magnitude, yawRadians = aim.yawRadians)
    }

    /**
     * 本帧推杆命令（米 / 弧度）。
     *
     * @param magnitude 推杆量（0…1）
     * @param yawRadians 世界方位（弧度，绕 +Y；`Holoport.yawOf` 口径）
     */
    private data class StickCommand(val magnitude: Float, val yawRadians: Float)

    /**
     * 把本帧移动读数落到形象本体上：摆位 → 动作档位 → 播放速率 → 显隐 → 手挂件。
     *
     * ## 位置从哪来
     *
     * 只用 [HoloportStep.avatarGround]（`locomotion` 的纯输出），Y 由地面采样器给：
     * 形象原点在脚底，所以"脚下地面的 Stage Y"就是实体的位置 Y
     * （`AvatarRigEntity` 再抬 2 cm 避开三角化误差）。
     *
     * ## 只在第一人称画（2026-12-10 起）
     *
     * | 阶段 | 表现 |
     * | --- | --- |
     * | `IDLE`（身体走，形象与玩家重合） | 刚性手臂链跟手柄 / 手部关节；头按"眼睛离头中心多远"隐藏 |
     * | `AIM`（摇杆走，形象在别处走） | **整机不画**，只留落点弧与脚下的随身暖光 |
     * | `SETTLE`（松杆对齐那一帧） | 沿用上一档，形象一帧内回到玩家脚下，画面不该闪一下 |
     *
     * 第三人称整机已移除：它跟着落点走时正好挡在正中视线上，且当前资产观感不达标
     * （负责人 2026-12-10 判定）。设计改动见
     * [`docs/changes/2026-12-10-remove-third-person-avatar.md`](../../../../../../docs/changes/2026-12-10-remove-third-person-avatar.md)。
     *
     * `SETTLE` 不切回可见是刻意的：它是"世界平移"的瞬间，紧接着就是 `IDLE`，
     * 切换会在那一帧多一次整棵子树的显隐重写（约 6–8 层遍历），收益为零。
     *
     * @param step 本帧移动读数
     * @param deltaSeconds 本帧时长（秒）
     * @param eyeStageM 本帧眼睛位置（米，Stage 坐标）；`null` = 还没拿到头姿。
     *   头的显隐按"眼睛离头中心多远"判（[com.spacetraveler.avatar.AvatarHeadVisibility]）
     */
    private fun applyAvatarPose(step: HoloportStep, deltaSeconds: Double, eyeStageM: Vec3?) {
        val rig = avatarRig ?: return
        val sampler = groundSampler ?: return
        val groundY = sampler.stageGroundYAt(step.avatarGround) ?: return
        rig.place(
            xM = step.avatarGround.xM.toFloat(),
            groundYM = groundY,
            zM = step.avatarGround.zM.toFloat(),
            avatarYawRadians = step.avatarYawRadians,
        )
        val motion =
            avatarMotion.advance(
                AvatarMotionInput(
                    deltaSeconds = deltaSeconds,
                    speedMps = step.avatarSpeedMps,
                    jumpRequested = jumpRequested,
                    availableClips = rig.clipNames.toSet(),
                ),
            )
        // 跳跃键是"一次性电平"：消费掉，下一帧不按就不算起跳
        jumpRequested = false
        lastAvatarMotion = motion
        if (motion.degraded) {
            Log.w(TAG_SURFACE_WORLD, "AVATAR: 缺片段「${motion.activity}」，已降级到 ${motion.clip.clipName}")
        }
        rig.apply(motion)
        // 跨帧保持探针必须在 `apply()` 之后读：动画写入发生在本帧 apply 与平台求值之间，
        // 早读会把"还没被覆盖"误判成"一直保持"（见 AvatarRigEntity.tickJointHoldProbe）。
        rig.tickJointHoldProbe()
        if (step.phase == HoloportPhase.SETTLE) avatarMotion.reset()
        // 形象只在"玩家就在形象里面"时画；全息移动段整机不画（第三人称已移除，见本函数 KDoc）
        rig.setVisible(debugAvatarVisible && step.phase != HoloportPhase.AIM)
        // 头的显隐与本帧头姿绑在一起：眼睛离开头中心超过阈值就要把头显示出来
        rig.tickHeadVisibility(eyeStageM)
        applyAvatarHands(rig, step)
    }

    /**
     * 每帧把手部数据写成刚性手挂件的位姿（**只在形象可见时**）。
     *
     * ## 为什么全息移动段不写
     *
     * `AIM` 段整机不画（第三人称已移除），写手臂位姿既看不见也白费；
     * `AvatarRigEntity.applyHands` 自己也会按"整机可见"短路，这里提前判是为了不白算。
     * **数据不在本函数采集**：手势判定要用同一帧数据（手枪指向在摇杆解算之前），
     * 所以采集在 [sampleHandGesture]，这里只消费 [lastHandFrames]。
     *
     * ## 数据形状
     *
     * `HandFrame`（可能 0–2 个）→ `HandTarget`（世界位姿）。换算成模型局部坐标由
     * `AvatarRigEntity.applyHands` 做（它持有形象的位姿）。
     *
     * @param rig 形象实体
     * @param step 本帧移动读数（只用到阶段）
     */
    private fun applyAvatarHands(rig: AvatarRigEntity, step: HoloportStep) {
        if (step.phase == HoloportPhase.AIM) {
            // 不动 lastHandFrames：手势链路仍在读同一帧（否则手枪指向会自杀）
            if (lastHandTargets.isNotEmpty()) {
                lastHandTargets = emptyList()
                rig.applyHands(emptyList())
            }
            return
        }
        val frames = lastHandFrames
        val targets = frames.mapNotNull(AvatarHandBinding::targetOf)
        lastHandTargets = targets
        rig.applyHands(targets)
    }

    /**
     * 每帧采一帧手部数据并判定右手手势（**唯一**的手部采样点）。
     *
     * 必须在 [advanceLocomotion] 之前调用：手枪指向会把"食指方向 + 落点"折成推杆输入。
     * 同时写 [lastHandFrames] 给 [applyAvatarHands] 消费，避免一帧采两次 SDK。
     */
    private fun sampleHandGesture() {
        val source = handSource
        if (source == null) {
            lastHandFrames = emptyList()
            lastGestureEvidence = HandGestureEvidence.NONE
            rightHandGestureTracker.update(null)
            rightPinchHeld = false
            swordSuppressesPointer = false
            swordActiveLastFrame = false
            swordSwipe.reset()
            return
        }
        val frames = source.sample().map { stageFrame.toContent(it) }
        lastHandFrames = frames
        val right = frames.firstOrNull { it.side == HandSide.RIGHT } ?: frames.firstOrNull()
        val evidence = HandGestureClassifier.classify(right)
        val stable = rightHandGestureTracker.update(right)
        lastGestureEvidence = evidence.copy(gesture = stable)

        // ---- 剑指竖直滑动（用户 2026-12-07 手势规范） ----
        // 手形用**稳定后**的语义（防抖动），掌心位置用原始几何。
        // 判定器只吃"掌心 + 是否剑指"，时间由其内部窗口负责。
        val swipe =
            swordSwipe.update(
                nowSeconds = handClockSeconds,
                palmM = evidence.palmM,
                isSword = stable == HandGesture.SWORD,
            )
        swordSuppressesPointer = swipe.suppressPointer
        if (swipe.isSword != swordActiveLastFrame) {
            swordActiveLastFrame = swipe.isSword
            Log.i(
                TAG_SURFACE_WORLD,
                if (swipe.isSword) "SURFACE-WORLD: 手 → Sword（剑指） ${evidence.describe()}"
                else "SURFACE-WORLD: 手 ← Sword（退出剑指）",
            )
        }
        swipe.event?.let { event ->
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 剑指滑动 → ${event.describe()}")
            onSwordSwipe?.invoke(event)
        }

        // 捏合 → 一次点击（上升沿）。走与手柄扳机同一条点击通道，HUD / 弹窗判定不分来源。
        // 剑指期间**禁止**产生点击：同一次手势只允许一个语义（手势规范 §五）。
        val pinch = stable == HandGesture.PINCH
        if (pinch && !rightPinchHeld && !swordSuppressesPointer) {
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 捏合 → 注入一次点击（系统默认点击手势）")
            onPinchTap?.invoke()
        }
        rightPinchHeld = pinch
    }

    /**
     * 每帧把随身光池摆到形象脚下。
     *
     * ## 位置取的是"形象"而不是"眼睛"
     *
     * 第一人称（`IDLE`）两者重合；全息移动（`AIM`）时玩家镜头不动、形象在别处走，
     * 灯要跟着**形象**（灯挂在角色身上，这是用户要的因果）。松杆对齐后两者再次重合。
     *
     * 关灯 / 解析不到地形时由 [AvatarGroundGlow] 自己挪到隐藏位（不切 `isVisible`）。
     */
    private fun tickGroundGlow(step: HoloportStep) {
        val glow = groundGlow ?: return
        val sampler = groundSampler ?: return
        glow.tick(
            center = step.avatarGround,
            groundYAt = sampler::stageGroundYAt,
            brightness = AvatarLampGlow.brightnessOf(avatarLampEnabled, avatarLampIntensity),
        )
    }

    /**
     * 每帧写两块**贴地剪影影子**（人偶 + 飞船）。
     *
     * ## 太阳方向从哪来
     *
     * [lastSunStage] 由 `applySky` 每帧写（与太阳圆盘 / 平行光同源）。还没写过（首帧）就
     * 整帧不画：宁可晚一帧出现，也不要先画一块"方向随便"的影子、下一帧再跳过去。
     *
     * ## 形状从哪来
     *
     * 两块都是 `GroundShadow` 的**骨架投影**（不是椭圆）：人偶 = 躯干 + 头 + 两条腿；
     * 飞船 = 机身 + 翼展 + 尾部。每个骨架点按自己的高度沿背太阳方向平移，
     * 所以低太阳时影子会被几何自身拉长，不需要额外的 `1/sin` 拟合。
     *
     * ## 失败形态
     *
     * 任何一块建不出来（[avatarShadow] / [shipShadow] 为 `null`）就只少那一块；
     * 太阳落地平线下 / 地面采样失败时 [GroundShadowDisc] 自己挪到隐藏位。
     */
    private fun tickShadows() {
        val sampler = groundSampler ?: return
        val sun = lastSunStage ?: return
        val sunStageX = sun.x.toDouble()
        val sunStageZ = sun.z.toDouble()
        val sunUp = sun.y.toDouble()
        val strength = if (shadowVisible) shadowStrength else 0f
        val groundYAt = sampler::stageGroundYAt

        avatarShadow?.tick(
            shape =
                lastLocomotion?.let { step ->
                    val yaw = step.avatarYawRadians.toDouble()
                    GroundShadow.shapeOf(
                        anchor = step.avatarGround,
                        // 骨架高度已经是"从脚下算起"的绝对高度，接地点不再额外抬升
                        heightM = 0.0,
                        bones = GroundShadow.avatarBones(),
                        axisX = sin(yaw),
                        axisZ = -cos(yaw),
                        sunStageX = sunStageX,
                        sunStageZ = sunStageZ,
                        sunUp = sunUp,
                        penumbraM = AVATAR_SHADOW_PENUMBRA_M,
                    )
                },
            strength = strength,
            groundYAt = groundYAt,
        )

        shipShadow?.tick(
            shape =
                lastShipXZ?.let { shipXZ ->
                    val scale = ShipLandingGear.DISPLAY_SCALE
                    GroundShadow.shapeOf(
                        anchor = shipXZ,
                        heightM = lastShipCenterHeightM,
                        bones =
                            GroundShadow.shipBones(
                                halfLengthM = ShipLandingGear.hullHalfLengthM(scale),
                                halfWidthM = ShipLandingGear.hullHalfWidthM(scale),
                                halfHeightM = ShipLandingGear.MODEL_HEIGHT_M * scale * HALF_SHARE,
                            ),
                        axisX = sin(lastShipYawRadians),
                        axisZ = -cos(lastShipYawRadians),
                        sunStageX = sunStageX,
                        sunStageZ = sunStageZ,
                        sunUp = sunUp,
                        penumbraM = SHIP_SHADOW_PENUMBRA_M,
                    )
                },
            strength = strength,
            groundYAt = groundYAt,
        )
    }

    /**
     * 把当前开关 / 强度同步到形象的 PBR 点光源（形象没装配时静默跳过）。
     *
     * 点光源与光池是**同一盏灯的两半**：前者照会受光的材质（飞船 / 形象），
     * 后者照自写着色器的地形。任何一半缺失都不影响另一半工作。
     */
    private fun applyLampToAvatar() {
        val rig = avatarRig ?: return
        rig.setLampEnabled(avatarLampEnabled)
        rig.setLampIntensity(avatarLampIntensity)
    }

    /**
     * 把本帧的瞄准结果写进指示器（纯画法：弧 + 落点圈）。
     *
     * 弧的起点是**瞄准锚点**（[HoloportAim.origin]），不是形象当前位置：
     * 锚点在一次推杆内不动，弧才不会跟着形象一路前移（见 [HoloportAim] 的注释）。
     *
     * @param aimResult 本帧瞄准（`Idle` 不该传进来）
     * @param yawRadians 推杆方位（弧度，绕 +Y）
     */
    private fun tickIndicator(aimResult: HoloportAimResult, yawRadians: Float) {
        val indicator = indicator ?: return
        if (!debugIndicatorVisible) {
            indicator.hide()
            return
        }
        val sampler = groundSampler ?: return
        val aim = (aimResult as? HoloportAimResult.Aim)?.aim ?: return
        val originGroundY = sampler.stageGroundYAt(aim.origin) ?: return
        val landingGroundY = aim.landing?.let { sampler.stageGroundYAt(it) }
        indicator.tick(
            HoloportIndicatorPose.of(
                aim = aim,
                originStageM =
                    Vec3(aim.origin.xM.toFloat(), originGroundY.toFloat(), aim.origin.zM.toFloat()),
                yawRadians = yawRadians,
                landingGroundYM = landingGroundY,
            ),
        )
        // 每帧打日志会淹掉 logcat（72 Hz）；只在距离实质变化时打一行（一次推杆通常只有一行）
        if (!(kotlin.math.abs(aim.distanceM - lastLoggedAimDistanceM) <= LOGGED_AIM_STEP_M)) {
            lastLoggedAimDistanceM = aim.distanceM
            Log.i(
                TAG_SURFACE_WORLD,
                "AVATAR: 指示弧 距离=${"%.2f".format(aim.distanceM)}m " +
                    "高差=${landingGroundY?.let { "%.2f".format(it - originGroundY) } ?: "—"}m " +
                    "弧高=${"%.2f".format(aim.arcHeightM)}m 可用=${aim.isUsable} 阻塞=${aim.block}",
            )
        }
    }

    /**
     * 松杆对齐：**一次性**把世界平移 `Δ = 玩家脚下 − 形象位置`（不插值，设计 §2.3.3）。
     *
     * ## 为什么平移"锚点"就等于平移世界
     *
     * 地形 root 的位置由锚点给出（`viewpoint = 锚点 + 上 × 眼高`），块顶点是**体固定系**偏移。
     * 锚点在 Stage 里挪 `Δ` ⇒ 整片地形跟着挪 `Δ`，而体固定系里的块一个都不用重建
     * （流式调度看到的只是"视点在锚点系里动了"，与玩家自己走过去是同一条路径）。
     *
     * ## 竖直分量为什么必须算
     *
     * 地形是高度场：平移 `Δ` 之后，玩家脚下换成了落点那片地，它的高度与原来不同。
     * 竖直必须同时挪 `−(落点相对高度)`，否则玩家会"陷进地里 / 浮在空中"（8 m、5° 的坡约 0.7 m）。
     * 判据写在一行日志里：`脚下地面=` 必须回到 `0.00m`（`avatar status` 每帧也在报这个数）。
     *
     * @param shift 要执行的世界平移（米，Stage 水平面）；`null` 已在调用方过滤
     * @param avatarGround 平移后形象应该落在哪（米，世界水平坐标）；对齐时 = 玩家脚下
     * @param sampler 地面采样器（平移要同时改它的锚点）
     * @param eyeGround 玩家的脚下水平位置（米，Stage）——对齐后形象必须落在这里
     * @param isTeleport `true` = 这一帧的眼位是**被搬过去**的（`avatar travel` 一次跨几米），
     *   不是走过去的。走路是世界的逐帧小位移，必须照常判穿门；传送必须作废舱外门的穿门锚点，
     *   否则一帧扫过门平面会在净开口里插值出一个假跨越、把玩家送回舱内（BUG-0284）。
     */
    private fun applyWorldShift(
        shift: HorizontalPoint,
        avatarGround: HorizontalPoint,
        sampler: StageGroundSampler,
        eyeGround: HorizontalPoint,
        logLabel: String = "avatar align",
        isTeleport: Boolean = false,
    ) {
        val before = originStageM ?: return
        // 1) 水平：锚点与整片地形一起挪 Δ（玩家不动、世界动）
        sampler.shiftStage(shift.xM, 0.0, shift.zM)
        // 2) 竖直：让"玩家脚下那片地"回到 Stage Y = 0
        val relativeY = sampler.contactHeightM(eyeGround) ?: 0.0
        val targetAnchorY = -relativeY
        val dy = targetAnchorY - before.y.toDouble()
        sampler.shiftStage(0.0, dy, 0.0)
        originStageM =
            Vec3(before.x + shift.xM.toFloat(), targetAnchorY.toFloat(), before.z + shift.zM.toFloat())
        totalWorldShiftM += shift
        // 3) 世界里不跟地形重算的东西（飞船 / 光柱）按同一次平移重摆
        handover?.let { placeShipIfReady(it) }
        // 3b) 传送（不是走路）：眼位这一帧被搬了几米，跨门判定必须在**重摆之后**作废锚点。
        // 放在这里而不是调用方：重摆会换掉门的位姿，锚点必须按新位姿对齐才作废得干净。
        if (isTeleport) {
            doorAnchor.invalidate()
            traversalPending = false
            Log.i(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: $logLabel 是传送（一帧 ${"%.2f".format(shift.lengthM)}m）" +
                    "—— 已作废舱外门穿门锚点（传送不算走过去，BUG-0284）",
            )
        }
        // 行星飞行器同样钉在世界上：不重摆的话对齐之后载具会"跟着玩家瞬移"
        val vehicleBase = vehicleBaseM
        val vehicle = vehicleRig
        if (vehicleBase != null && vehicle != null) {
            val replanted = applyVehiclePlacement(vehicle, vehicleBase)
            Log.i(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 行星飞行器随世界平移重摆 placed=$replanted ${vehicle.describe()}",
            )
        }
        val groundUnderFeet = sampler.stageGroundYAt(eyeGround)
        // 平移**之后**形象与玩家的水平差：正确时恒为 0（平移前差多少由调用方各自负责：
        // 产品对齐是"形象走了多远"，调试平移是"指令给的距离"）。写 0 才是一条可断言的判据。
        val avatarToPlayerM = (avatarGround + shift).distanceTo(eyeGround)
        val line =
            "$logLabel：世界平移=${shift.describe()} 竖直=${
                "%.2f".format(dy)
            }m 累计=${totalWorldShiftM.describe()} 脚下地面=${
                groundUnderFeet?.let { "%.2f".format(it) } ?: "—"
            }m 形象-玩家=${"%.2f".format(avatarToPlayerM)}m"
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: $line")
    }

    /**
     * 调试取证：让玩家**虚拟前进** [distanceM]（世界反方向平移同样距离）。
     *
     * ## 为什么需要它
     *
     * 平台的全景边界是**沉浸空间约 1.5 m 的物理球**（官方 `space-status`：走出球外，
     * 系统切透视并显示应用入口）。应用无法取消这条安全边界，所以"出舱后走到飞船外"只能
     * 走**世界动、人不动**这条路 —— 与产品 `avatar align` 共用 [applyWorldShift]，
     * 区别只有"距离由指令给"，不是"形象走到落点"。
     *
     * ## 它是调试摆位，不是行走
     *
     * 跳过行走过程，但**不跳过**两件事：
     * 1. 落点必须落在地形上（高度场解析不出来就拒绝，不把人放进虚空）；
     * 2. 竖直由 [StageGroundSampler] 接高度场（[applyWorldShift] 里统一处理），不会浮空 / 入地。
     *
     * 还有一条与舱外门有关的：**传送不算"走过去"**（`isTeleport = true`）。一次平移几米
     * 会在门的净开口里插值出一个假跨越，于是"前进取证"变成"回舱"（BUG-0284）；
     * 回执里会写清这一趟有没有跨门，以及反向方位是多少。
     * 坡度不拒绝但会写进回执：取证要看的是天空，站在 40° 的坡上不影响；
     * 若拒绝，取证者还得先找一块平地，反而要试很多次。
     *
     * 只接调试通道，**不得**被产品路径复用（`first-principles.mdc` §四）。
     *
     * @param distanceM 前进距离（米，> 0；解析层限单次上限，可重复调用累加）
     * @param yawDegrees 世界方位（度，0 = Stage 正前方、+90 = 右手边）；`null` = 头部偏航
     * @return 一行回执（成功含落点坡度 / 累计平移 / 脚下地面；失败说明原因）
     */
    fun debugTravel(distanceM: Double, yawDegrees: Float?): String {
        val sampler = groundSampler ?: return "avatar travel：地表世界还没装配（地面采样器未建立）"
        val player = lastEyeGround ?: return "avatar travel：还没拿到有效头姿（锚点未钉住）"
        if (!distanceM.isFinite() || distanceM <= 0.0) {
            return "avatar travel：距离必须是正数（米）：$distanceM"
        }
        val yaw = yawDegrees?.let { Math.toRadians(it.toDouble()).toFloat() } ?: lastHeadYawRadians
        val destination = player + Holoport.forwardOf(yaw) * distanceM
        val sample = sampler.sample(destination)
        if (!sample.hasTerrain) {
            return "avatar travel：落点解析不到地形（$destination）——换个方位或缩短距离"
        }
        // 形象与玩家一起被"搬到"落点：世界反向平移 Δ = 玩家 − 落点（与松杆对齐同一个式子）。
        // `isTeleport = true`：这一帧眼位跨了几米，不是走过去的 —— 跨门锚点必须作废，
        // 否则一次平移会在舱外门净开口里插值出一个假跨越、把玩家送回舱内（BUG-0284）。
        val doorOffsetBefore = exteriorDoor?.pose?.let { PairedPortalModel.signedFrontOffsetM(door = it, pointXZ = player) }
        applyWorldShift(
            shift = player - destination,
            avatarGround = destination,
            sampler = sampler,
            eyeGround = player,
            logLabel = "avatar travel（调试平移）",
            isTeleport = true,
        )
        val doorOffsetAfter = exteriorDoor?.pose?.let { PairedPortalModel.signedFrontOffsetM(door = it, pointXZ = player) }
        driver.resetAvatar(destination, lastHeadYawRadians)
        // 回填一帧"已站定"读数：`avatar status` 与形象摆位都读它，否则调试平移之后
        // 会显示"未推进"，而形象还停在旧位置。
        lastLocomotion =
            HoloportStep(
                phase = HoloportPhase.SETTLE,
                avatarGround = destination,
                avatarYawRadians = lastHeadYawRadians,
                avatarSpeedMps = 0.0,
                aim = HoloportAimResult.Idle,
                worldShift = null,
                settleRefusal = HoloportSettleRefusal.NONE,
            )
        lastLocomotion?.let { applyAvatarPose(it, 0.0, lastEyeStageForAvatar) }
        val groundUnderFeet = sampler.stageGroundYAt(player)
        // 回执里说清"这一趟跨过了舱外门"：本条调试平移**不会**回舱（BUG-0284），
        // 但方位选在门那一侧意味着取证者下一步还会撞上它，不如当场告诉他换个方位。
        val doorHint =
            if (doorOffsetBefore != null && doorOffsetAfter != null && doorOffsetBefore > 0.0 && doorOffsetAfter < 0.0) {
                "；本方位跨过舱外门（偏移 ${"%.2f".format(doorOffsetBefore)}→${"%.2f".format(doorOffsetAfter)}m）" +
                    "—— 传送已忽略回舱判定，反向取证请用 yaw=${"%.0f".format((Math.toDegrees(yaw.toDouble()) + 180.0) % 360.0)}°"
            } else {
                ""
            }
        return "avatar travel：前进=${"%.2f".format(distanceM)}m 方位=${"%.1f".format(Math.toDegrees(yaw.toDouble()))}° " +
            "落点坡度=${"%.1f".format(sample.slopeDegrees)}° 累计平移=${totalWorldShiftM.describe()} " +
            "脚下地面=${groundUnderFeet?.let { "%.2f".format(it) } ?: "—"}m$doorHint" +
            "（**调试平移**，不是行走；`avatar status` 读回）"
    }

    /** 飞船就绪时重摆一次（对齐 / 首批头姿；没就绪就等 [loadShip] 自己摆）。 */
    private fun placeShipIfReady(handover: SurfaceHandover) {
        val rig = shipRig ?: return
        placeShip(rig, handover)
    }

    /**
     * 把飞船摆到"光柱落点 = 锚点"的位置。
     *
     * `yaw` 恒 0（机头朝 Stage −Z）；姿态只吃地形接触面高度（[ShipLandingPose] 的单一入口）。
     * 光柱底端统一取锚点高度：出舱口附近的坡度在本轮的判定门槛内（≤ 35°），
     * 用常量底端与"逐点接高度场"差不超过几厘米，但省掉一次 Stage→天体方向的换算。
     * 这个近似写在 `surface-world.md` §9，接真高度场时改这里一处。
     */
    private fun placeShip(rig: SurfaceShipRig, handover: SurfaceHandover) {
        val origin = originStageM ?: return
        // 光柱落点 = 出舱那一刻的脚下点，之后随**世界平移**一起挪（`avatar align` 时飞船不动，
        // 是玩家脚下的世界在动）。用累计量而不是锚点：锚点在对齐后指向"玩家现在站的那片地"，
        // 已经与光柱不是同一处了。
        val landingStageXZ = (egressLandingStageXZ ?: HorizontalPoint(origin.x.toDouble(), origin.z.toDouble())) +
            totalWorldShiftM
        // 飞船脚下的地形高度：有采样器就逐点接高度场（对齐后世界挪了，锚点高度不再代表飞船处在哪一层）；
        // 没有采样器（锚点还没钉住）就退回锚点高度 —— 与原来那套常量底端同口径。
        val groundY = groundSampler?.stageGroundYAt(landingStageXZ) ?: origin.y.toDouble()
        // 整机显示缩放（`ShipLandingGear.DISPLAY_SCALE`）：锚点 / 净空 / 包围盒一律乘它，
        // 不要用模型原始米（那套数只在 scale = 1 时成立）。
        val scale = ShipLandingGear.DISPLAY_SCALE
        val pose =
            ShipLandingPose.of(
                contactHeightM = groundY,
                yawRadians = handover.shipYawRadians,
                scale = scale,
            )
        // 出舱落点默认就在中间出舱口圆形**正下方**（外移 0）。
        // 依据：该口正下方 0.7 m 邻域内船体最低 Y=2.2055 m ⇒ 局部净空 2.4283 m ≥ 2.2 m，
        // 1.7 m 的人站得直（`ShipLandingGear.HATCH_LOCAL_CLEARANCE_M`，BUG-0186）；
        // 放大 1.25 倍后净空同比变为 3.04 m，判据只会更宽。
        // 外移只在该口局部净空真的不足时发生（兜底），此时光柱与落点一起挪到机尾外侧。
        val anchorWorld = HatchAnchors.middle.scaledBy(scale)
        val shift =
            EgressPlacement.hatchLandingShift(
                anchor = anchorWorld,
                bellyClearanceM = ShipLandingGear.hatchClearanceM(scale),
                hullHalfXM = ShipLandingGear.hullHalfWidthM(scale),
                hullHalfZM = ShipLandingGear.hullHalfLengthM(scale),
            )
        val beamAnchor = anchorWorld.copy(zM = anchorWorld.zM + shift.shiftM)
        val shipXZ =
            EgressPlacement.shipWorldForLandingPoint(
                anchor = beamAnchor,
                landing = landingStageXZ,
                yawRadians = handover.shipYawRadians,
            )
        // 影子用：船体水平中心 + 中心离地高度（船高的一半 + 接地点上抬量）。
        // 不另算一套尺寸 —— 全部由 ShipLandingGear 的派生函数给。
        lastShipXZ = shipXZ
        lastShipYawRadians = handover.shipYawRadians.toDouble()
        lastShipGroundY = groundY
        lastShipCenterHeightM =
            (pose.originHeightM - groundY) + ShipLandingGear.MODEL_HEIGHT_M * scale * HALF_SHARE
        rig.place(
            pose = pose,
            worldXZ = shipXZ,
            terrainContactHeightAt = { groundY },
            landingShiftM = shift.shiftM,
            scale = scale,
        )
        rig.playDeployOnce()
        Log.i(
            TAG_SURFACE_WORLD,
            "SURFACE-WORLD: 飞船已落地 原点=(${"%.2f".format(shipXZ.xM)}, ${"%.2f".format(pose.originHeightM)}, " +
                "${"%.2f".format(shipXZ.zM)}) 光柱落点=(${"%.2f".format(landingStageXZ.xM)}, " +
                "${"%.2f".format(landingStageXZ.zM)}) 缩放=$scale",
        )
        // 一律打这行，**包括外移 0**：判据是"这一行必须出现且为 0.00m"。
        // 只在非零时才打，会让"误改回全船最低点"变成"日志里什么都没有"（BUG-0186 §7.2）。
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: ${EgressPlacement.outwardShiftLogLine(shift)}")
        placeExteriorDoor(handover)
    }

    /**
     * 摆舱外门（P4）：出舱点沿**船头方向**前方 `1.20 m`，`B2` 正面朝出舱点。
     *
     * 位姿全部由 `PairedPortalModel.exteriorDoorPose` 给（纯函数）；
     * 这里只补一次"门所在位置的地形接触面高度"—— 地面在 `1.2 m` 内可能有坡，
     * 用出舱点的高度会让门槛悬空或埋进土里。
     *
     * 出舱落点还没钉住（还没有有效头姿）时直接返回：`placeShip` 会在锚点钉住后重跑一次。
     */
    private fun placeExteriorDoor(handover: SurfaceHandover) {
        val door = exteriorDoor ?: return
        val landing = egressLandingStageXZ?.let { it + totalWorldShiftM } ?: return
        val landingGroundY = groundSampler?.stageGroundYAt(landing) ?: originStageM?.y?.toDouble() ?: return
        exteriorDoorShipYawRadians = handover.shipYawRadians
        var pose =
            PairedPortalModel.exteriorDoorPose(
                egressPoint = landing,
                shipYawRadians = handover.shipYawRadians,
                contactHeightM = landingGroundY,
            )
        // 门自己那一点的地面高度（坡地时与出舱点不同）
        groundSampler?.stageGroundYAt(pose.centerM)?.let { doorGroundY ->
            pose = pose.copy(floorYM = doorGroundY)
        }
        // R8：玩家用 `door place` 挪过位置就以那份"距离 + 朝向"为准（世界平移后要重算，
        // 所以存的是相对出舱点的参数，不是 Stage 坐标）。边界不成立时退回默认位并按警告记录。
        var expectedDistanceM = PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M
        exteriorDoorPlacementOverride?.let { (distanceM, headingDegrees) ->
            val decision =
                exteriorDoorDecision(
                    landing = landing,
                    shipYawRadians = handover.shipYawRadians,
                    distanceM = distanceM,
                    headingDegrees = headingDegrees,
                )
            if (decision != null && decision.accepted) {
                pose = decision.pose ?: pose
                expectedDistanceM = decision.distanceM
                Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 舱外门按玩家摆放重建 ${decision.describe()}")
            } else {
                Log.w(
                    TAG_SURFACE_WORLD,
                    "SURFACE-WORLD: 玩家摆放的舱外门已不成立（${decision?.reason ?: "采样不足"}），退回默认位 " +
                        "距离=${PairedPortalModel.EXTERIOR_DOOR_DISTANCE_M}m",
                )
                exteriorDoorPlacementOverride = null
            }
        }
        if (DEBUG_PAIRED_PORTAL_DOOR_FLIP) {
            // 调试后门：转 180° 让 A2（背面）朝出舱点，模拟器上眼睛移不动也能判 A2-1
            pose = pose.copy(yawRadians = pose.yawRadians + Math.PI.toFloat())
        }
        val previousPose = door.pose
        door.place(pose)
        // 朝向变了（首次摆放 / 调试翻转 180°）⇒ 上一帧采样作废，否则会造出一次假穿越。
        // 位置变化**不作废**：门的移动就是"人走过去"的实现方式（世界平移）；只有**传送**
        // 才作废，那一条在 `applyWorldShift` 里按调用方声明的意图处理（BUG-0284）。
        if (previousPose == null || previousPose.yawRadians != pose.yawRadians) {
            doorAnchor.invalidate()
            traversalPending = false
        }
        door.setMaskOpacity(0f)
        door.setVisible(true)
        // A2 可达性：用舱口竖直净空判（**不是**离船体水平距离 —— 门就在机腹下方，量出来会是 0）
        val reachability =
            PairedPortalModel.a2Reachability(
                door = pose,
                clearanceAboveM = ShipLandingGear.hatchClearanceM(ShipLandingGear.DISPLAY_SCALE),
            )
        Log.i(
            TAG_SURFACE_WORLD,
            "SURFACE-WORLD: 舱外门 A2可达=${reachability.reachable} ${reachability.reason} " +
                "站位=${reachability.behindPoint.describe()}" +
                if (DEBUG_PAIRED_PORTAL_DOOR_FLIP) "（调试翻转 180°，当前看到的是 A2 侧）" else "",
        )
        // R1 配对：代数来自舱内那一份交接单；读数在本侧坐标系里量（两扇门不共用一个坐标）
        exteriorDoorGeneration = handover.portalGeneration
        // 期望距离 = 这扇门这次**实际**用的距离（玩家挪过之后就不再是约定的 2.0 m 了，
        // 但"门立在出舱点正前方 d 米、正面朝出舱点、没有横向偏"这条关系仍然必须成立）。
        val pairing = PairedPortalPairing.exterior(pose, landing, expectedDistanceM)
        exteriorDoorPlacementPairing = pairing
        val line = "SURFACE-WORLD: 舱外门配对代数=$exteriorDoorGeneration ${pairing.describe()}"
        // 调试翻转 180° 时配对必然"不成立"（正面朝反了）—— 那是调试态，不该按警告刷屏。
        if (pairing.ok || DEBUG_PAIRED_PORTAL_DOOR_FLIP) Log.i(TAG_SURFACE_WORLD, line)
        else Log.w(TAG_SURFACE_WORLD, line)
    }

    /**
     * `door place <距离> <朝向度>`：把舱外门挪到玩家指定位置（需求 R8）。
     *
     * 四道边界（距离 / 朝向 / 水面 / 坡降）全在纯函数
     * [com.spacetraveler.surface.SurfaceGatePlacement.evaluate] 里，这里只提供采样。
     * **拒绝也必须给回执**：理由是"为什么不能放这儿"，玩家据此换个位置再试。
     *
     * @param distanceM 门中心到出舱点的水平距离（米）
     * @param headingDegrees 相对船头的偏角（度；正 = 左舷侧）
     */
    fun placeExteriorDoorAt(distanceM: Float, headingDegrees: Float): String {
        val door = exteriorDoor ?: return "door place 被拒：舱外门还没建（还没出舱 / 建件失败）"
        val sampler = groundSampler ?: return "door place 被拒：地面采样器还没就绪（地形还在装配）"
        val landing = egressLandingStageXZ?.let { it + totalWorldShiftM } ?: return "door place 被拒：出舱落点还没钉住"
        val shipYaw =
            exteriorDoorShipYawRadians ?: return "door place 被拒：还没有交接单（不知道船头朝向）"
        val decision =
            exteriorDoorDecision(
                landing = landing,
                shipYawRadians = shipYaw,
                distanceM = distanceM.toDouble(),
                headingDegrees = headingDegrees.toDouble(),
                sampler = sampler,
            ) ?: return "door place 被拒：请求点周围没有地形数据（地形还在流式加载）"
        if (!decision.accepted) {
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 舱外门摆放被拒 ${decision.describe()}")
            return "door place 被拒：${decision.reason}"
        }
        val pose = decision.pose ?: return "door place 被拒：判定成立但位姿为空（内部错误）"
        // 记下"相对参数"，之后世界平移 / 重摆都从这里重算（存死 Stage 坐标会跟丢）
        exteriorDoorPlacementOverride = decision.distanceM to decision.headingDegrees
        val previousPose = door.pose
        door.place(pose)
        if (previousPose == null || previousPose.yawRadians != pose.yawRadians) {
            doorAnchor.invalidate()
            traversalPending = false
        }
        door.setMaskOpacity(0f)
        door.setVisible(true)
        exteriorDoorPlacementPairing =
            PairedPortalPairing.exterior(pose, landing, decision.distanceM)
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 舱外门摆放受理 ${decision.describe()}")
        return "door place 受理：${decision.describe()}"
    }

    /**
     * 用纯函数 [com.spacetraveler.surface.SurfaceGatePlacement] 判一次"能不能放这里"。
     *
     * 采样全部转成"接触面高度（Stage Y）+ 是否水面"两个量；判据本身不在这里。
     *
     * @param landing 出舱点（米，Stage 水平坐标）
     * @param shipYawRadians 飞船偏航（弧度）
     * @param distanceM 门中心到出舱点的距离（米）
     * @param headingDegrees 相对船头的偏角（度）
     * @param sampler 地面采样器（默认取当前那个；`null` 时返回 `null`）
     */
    private fun exteriorDoorDecision(
        landing: HorizontalPoint,
        shipYawRadians: Float,
        distanceM: Double,
        headingDegrees: Double,
        sampler: StageGroundSampler? = groundSampler,
    ): GatePlacement? {
        val ground = sampler ?: return null
        return SurfaceGatePlacement.evaluate(
            egressPointM = landing,
            shipYawRadians = shipYawRadians,
            distanceM = distanceM,
            headingDegrees = headingDegrees,
            groundAt = { point ->
                val contactY = ground.stageGroundYAt(point)
                if (contactY == null) {
                    null
                } else {
                    GateGroundSample(
                        contactHeightM = contactY,
                        isWater = ground.isWaterAt(point),
                    )
                }
            },
        )
    }

    /**
     * 每帧推进舱外门：**先判观察侧（`A2-1` 分侧呈现），再写遮罩权重（R11）**。
     *
     * 判据都在纯函数里（`PairedPortalModel.faceSideOf` / `PortalWindowOcclusion.weightAt`），
     * 这里只喂眼位与距离 —— 不要把判据复制进来，否则舱内 / 舱外两扇门会各判一套。
     * 眼位拿不到时不动 —— 沿用上一帧的判定比"猜一侧"安全（猜错会闪一块黑片）。
     *
     * @param eye 当前眼睛位置（米，Stage 坐标）
     */
    private fun tickExteriorDoor(eye: Vec3) {
        val door = exteriorDoor ?: return
        val pose = door.pose ?: return
        // 调试：`door walk` 在跑时用**假设眼位**覆盖真实眼位（产品路径这个分支永远进不来）
        val tickEye = advanceDoorWalk(pose) ?: eye
        val eyeXZ = HorizontalPoint(tickEye.x.toDouble(), tickEye.z.toDouble())
        // 判定本身在纯函数里（`PortalDoorTick`），与舱内门**同一套**：采样 / 穿行 / 观察侧。
        // 锚点的存取交给 `PortalDoorAnchor`：传送 / 重摆时它已经被作废，这里不需要再判一次。
        val previous = doorAnchor.lastSample
        val step =
            doorAnchor.step(
                eyeXZ = eyeXZ,
                eyeYM = tickEye.y.toDouble(),
                pose = pose,
                previousSide = door.faceSide,
            )

        // 已经发出穿门请求：保持正面呈现（见 [traversalPending] 的注释），不再换侧、不再写遮罩
        if (traversalPending) return

        if (step.traversal != DoorTraversal.NONE && previous != null) {
            Log.i(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: ${PortalTraversal.describe(step.traversal, previous, step.sample)}",
            )
        }
        // 只有"从正面穿到背面"才传送：反向跨平面等于从门外走回正面，应当留在原地
        if (step.traversal == DoorTraversal.THROUGH && step.towardBack) {
            if (!door.acceptsTraversal) {
                Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 穿门被拒 —— 门正在移动（R9）")
            } else {
                val request = onDoorTraversal
                val accepted = request?.invoke("穿门") ?: false
                Log.i(
                    TAG_SURFACE_WORLD,
                    if (accepted) {
                        "SURFACE-WORLD: 穿门成功 —— 已受理回舱，保持正面呈现直到切换完成"
                    } else {
                        "SURFACE-WORLD: 穿门被拒（导航句柄缺失或已有切换在跑），按普通换侧继续"
                    },
                )
                if (accepted) {
                    traversalPending = true
                    return
                }
            }
        }

        door.applyFaceSide(step.side)
        applyExteriorDoorMask(door, pose, tickEye)
    }

    /**
     * 推进 `door walk` 的假设眼位（**调试专用**）；没在走时返回 `null`。
     *
     * 每帧消费一帧轨迹，所以它必须在**每次 tick** 里被调一次；走完自动收尾。
     * 眼高沿用站立眼高 1.6 m（与舱内门 `PORTAL_STANDING_EYE_HEIGHT_M` 同口径），
     * 这样两扇门的"高度是否落在净开口内"用同一个数，日志之间可比。
     */
    private fun advanceDoorWalk(pose: DoorPose): Vec3? {
        val walk = doorWalk ?: return null
        if (!walk.hasNext()) {
            doorWalk = null
            // 眼位从"假设位置"瞬移回真实位置：这不是一次跨越，必须丢弃上一帧采样，
            // 否则日志里会出现一条"穿门 THROUGH 偏移 −0.4→+2.0"的假穿越（会被误读成忘了拒）。
            doorAnchor.invalidate()
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: door walk 结束（假设眼位已走完）")
            return null
        }
        val offsetM = walk.offsetAtNext()
        val xM = pose.centerM.xM + pose.frontDirection.xM * offsetM
        val zM = pose.centerM.zM + pose.frontDirection.zM * offsetM
        if (!walk.hasNext()) {
            // 最后一步：本帧仍用它判定（跨越就发生在这一帧），下一帧起交还给真实眼位
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: door walk 末帧 偏移=%+.3fm".format(offsetM))
        }
        return Vec3(
            xM.toFloat(),
            (pose.floorYM + FALLBACK_EYE_HEIGHT_M).toFloat(),
            zM.toFloat(),
        )
    }

    /**
     * `door walk [米]`：从当前眼位（或舱外门正面偏移）往**背面**推进。
     *
     * @return 给调试通道的一行回执
     */
    fun startDoorWalk(distanceM: Float): String {
        val door = exteriorDoor ?: return "door walk 被拒：舱外门还没建"
        val pose = door.pose ?: return "door walk 被拒：舱外门还没摆位"
        val eye = lastEyeGround
            ?: return "door walk 被拒：还没有眼位（地表世界还没开始出帧）"
        val from = PairedPortalModel.signedFrontOffsetM(door = pose, pointXZ = eye)
        val walk =
            PortalDoorWalkTrajectory.towardBack(fromOffsetM = from, distanceM = distanceM.toDouble())
                ?: return "door walk 被拒：距离必须是 ≥ ${PortalDoorWalkTrajectory.MIN_DISTANCE_M} m 的数"
        doorWalk = walk
        val to = from - distanceM.toDouble()
        Log.i(
            TAG_SURFACE_WORLD,
            "SURFACE-WORLD: door walk 开始 偏移 %+.3f → %+.3f m（%d 帧，假设眼位）".format(
                from,
                to,
                walk.frameCount,
            ),
        )
        return "door walk 开始：偏移 %+.2f → %+.2f m".format(from, to)
    }

    /** `door move start|end`：跑舱外门的 R9 移动锁（产品侧的编辑手势还没做）。 */
    fun setDoorMoving(moving: Boolean): String {
        val door = exteriorDoor ?: return "door move 被拒：舱外门还没建"
        door.setMoving(moving, reason = "调试口令 door move")
        return "舱外门 移动锁=$moving（两侧全透明 + 拒绝穿行）"
    }

    /**
     * `door edit cabin` 的拒绝回执（R7 取证）。
     *
     * R7：**舱外状态下舱内门不可移动 / 不可编辑**。架构上它由两个互斥 Stage 保证
     * （舱内门只存在于 `UniverseStage`，地表 Stage 里根本没有那个实体），但"架构上不可能"
     * 不等于"玩家能得到反馈"：没有回执，请求看起来就是丢包。所以这里给一句话说清
     * 谁拥有它、地表侧能编辑哪一扇（R8 的舱外门）。
     */
    fun cabinDoorEditRefusal(): String =
        "door edit cabin 被拒：舱内门不在本 Stage（已停靠 → 舱内门由舱内 Stage 拥有，R7 不可编辑）；" +
            "地表侧只能编辑舱外门 —— 用 `door place <距离> <朝向度>`（R8）"

    /** `door status`：舱外门的一行读数（位姿 / 移动锁 / 是否接受穿行 / 调试走位）。 */    fun doorStatusLine(): String {
        val door = exteriorDoor ?: return "舱外门：未建（开关关着 / 还没出舱 / 建件失败）"
        val pose = door.pose ?: return "舱外门：已建、未摆位"
        return "舱外门：${PairedPortalModel.describe("门", pose)} " +
            "移动锁=${door.isMoving} 接受穿行=${door.acceptsTraversal} " +
            "调试走位=${doorWalk != null}\n" +
            "配对代数=$exteriorDoorGeneration " +
            (exteriorDoorPlacementPairing?.describe() ?: "配对=未记录")
    }

    /**
     * 写舱外门遮罩的权重 `w(d)`（方案 §7.5 / 需求 R11）。
     *
     * ## 为什么是"眼到门框中心"的水平距离
     *
     * `w` 判的是"站在多远看这个洞"，与视线角度无关：低头 / 抬头不该改变遮不遮。
     * 用水平距离还能避免"走到门正下方时 `d → 0`"那种因高度产生的假象。
     *
     * ## `d_far` 的来源
     *
     * 按方案 §7.5.1 应由房间几何现算。当前（P5 第一版）还没有 `sense` 网格 / 平面的
     * `w_room` 提供者，所以走**显式兜底**（[RoomDepthSource.FALLBACK]，`2.40 m`），
     * 并在 `d_far` 变化时打一行日志 —— 静默用兜底会让真机上"遮得太早 / 太晚"无法归因。
     *
     * @param door 舱外门 rig
     * @param pose 当前门位姿
     * @param eye 眼睛位置（米，Stage 坐标）
     */
    private fun applyExteriorDoorMask(door: PortalDoorRig, pose: DoorPose, eye: Vec3) {
        val spec = PortalWindowOcclusion.dFarFor(roomDepthM = null, source = RoomDepthSource.GRID)
        if (spec != lastMaskSpec) {
            lastMaskSpec = spec
            Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 舱外门 ${PortalWindowOcclusion.describe(spec)}")
        }
        val distanceM = kotlin.math.hypot(eye.x - pose.centerM.xM, eye.z - pose.centerM.zM)
        door.setMaskOpacity(PortalWindowOcclusion.weightAt(distanceM, spec))
    }

    /**
     * 每帧写接引光柱的加法强度（人站在柱内时整根不画）。
     *
     * 光柱轴心 = 光柱落点 = 出舱那一刻的脚下点 **加上累计世界平移**
     * （[egressLandingStageXZ] + [totalWorldShiftM]）。**不要**用地形锚点：对齐之后
     * 锚点指向"玩家现在站的那片地"，与光柱已经不是同一处，用它会让人走开以后光柱仍按"站在柱内"处理。
     *
     * 关掉光照贴图的层级开关（`surface world ship off`）时这里照常跑：
     * 强度只乘基色，不影响可见性。
     *
     * @param eye 当前眼睛位置（米，Stage 坐标）；还没头姿时传 `null`
     * @param origin 地形锚点（米，Stage 坐标）：只在还没有光柱落点时兜底
     */
    private fun applyBeacon(eye: Vec3?, origin: Vec3?) {
        val rig = shipRig ?: return
        val beamXZ = egressLandingStageXZ?.let { it + totalWorldShiftM }
        val horizontalOffsetM =
            if (eye == null || (beamXZ == null && origin == null)) {
                // 还没有头姿 / 锚点：按"远看"处理，避免遮罩期间把光柱闪没
                LightPillar.BEACON_FULL_RADIUS_M
            } else {
                // `beamXZ` 与 `origin` 至少有一个非空（上面的判据），但那是"复合条件级"的保证，
                // Kotlin 证不出来。这里写成空安全链 + 兜底，避免 `origin!!`（R18）。
                val target =
                    beamXZ ?: origin?.let { HorizontalPoint(it.x.toDouble(), it.z.toDouble()) }
                if (target == null) {
                    LightPillar.BEACON_FULL_RADIUS_M
                } else {
                    kotlin.math.hypot(eye.x - target.xM, eye.z - target.zM)
                }
            }
        rig.setBeaconIntensity(LightPillar.beaconIntensity(horizontalOffsetM))
    }

    /**
     * 每帧写天空：穹顶 / 云 / 太阳盘 / 星空朝向。
     *
     * 全部走 `PortholeSpace` 的公开 API —— 与舱内是**同一份实现**，
     * 所以地平线色、太阳方位、昼夜都按同一个 `groundSkyLook` 算出来（I2）。
     */
    private fun applySky(handover: SurfaceHandover, eye: Vec3?) {
        val frame =
            SurfaceFrame(
                anchorDirection = handover.anchorDirection,
                bodyRadiusM = handover.surfaceRadiusM,
                anchorAltitudeM = handover.groundHeightM,
            )
        val body = handover.body
        // 外观只在 attach 里定一次（气巨 = 光谱海色板）；这里不重新 `appearanceOf`，
        // 否则天空会按条带色板算而地面是海色，地平线上一条色差带（原则 2）。
        val appearance = surfaceAppearance
            ?: PlanetAppearanceSource.appearanceOf(handover.surfaceKind, body)
        val atmosphere = AtmosphereProfile.of(body)
        val deck = CloudDeck.of(atmosphere)
        val seaFloor = GasGiantSeaFloor.isSeaFloor(handover.surfaceKind)
        val look =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = handover.sunDirectionBody,
                skyToStage = handover.skyToStage,
                hasAtmosphere = body.hasAtmosphere,
                // 气巨抬头看到的是云墙，不是地球蓝：白昼天空色直接取光谱海的云墙色。
                daySky =
                    if (seaFloor) {
                        GasGiantSeaFloor.daySkyColorOf(handover.surfaceKind, body)
                    } else {
                        GroundSkyPalette.daySkyOf(body.climate)
                    },
                // 云感知（W7）：阴天穹顶与环境光一起压暗去饱和
                cloudCoverage01 = atmosphere.cloudCoverage01,
                // 逐通道天顶份额（V3）：没有它天顶就是"地平线同色相压暗"，臭氧的蓝看不见
                profile = atmosphere,
            )
        // 一次性日志：与舱内 `T3-DIAG` 的「锚向 / 接触面高 / 天空=」逐项对比，
        // 是"出舱前后是同一片天、同一座山"的唯一数值判据（肉眼对比截图不算）。
        if (!worldParamsLogged) {
            worldParamsLogged = true
            Log.i(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 世界参数 锚向=(${"%.3f".format(handover.anchorDirection.x)}, " +
                    "${"%.3f".format(handover.anchorDirection.y)}, ${"%.3f".format(handover.anchorDirection.z)}) " +
                    "接触面高=${"%.1f".format(handover.groundHeightM)}m 半径=${"%.0f".format(handover.surfaceRadiusM)}m " +
                    "天空=(${"%.3f".format(look.horizon.red)}, ${"%.3f".format(look.horizon.green)}, " +
                    "${"%.3f".format(look.horizon.blue)}) 大气=${body.hasAtmosphere} 种子=${handover.body.seed}",
            )
        }
        // 天空层半径（BUG-0217）：这四层是"读深度、不写深度"的透明层，必须**比地形远**，
        // 否则加法天空层会通过深度测试压在地面上，只在脚下 10 m 以内被地形挡掉 ⇒ 一圈硬边。
        // 半径只能由地形自己报（覆盖半径随眼高变），所以这里按它的真实覆盖反算，不写常数。
        applySkyLayerRadius()

        val sunUp = AtmosphereSky.sunUp(handover.sunDirectionBody, frame.up)
        val cloudColor = CloudLayer.cloudBaseColor(body.hasAtmosphere, sunUp)

        // ── 天空实现二选一（SURF-13 / C2）─────────────────────────────────────────
        //
        // GPU 合成天空：大气渐变 + 体积云在**同一次片元**里合成（`out = 天空 × 透射率 + 散射`）。
        // 顶点色穹顶 + 独立云穹顶：加法混合下"云 = 天空 + 散射光"，晴天基色蓝通道已 0.88，
        // 再加一层不透明的云必然饱和 —— 2026-11-28 实测整片天顶 `(237,239,245)`、
        // 逐行标准差 < 2，云只剩一块白板。所以 GPU 路径下三者（顶点色穹顶 / CPU 云 / GPU 云）
        // 全部让位，整片天由它一个负责；材质加载失败时退回原来的两条。
        val gpuSkyWant = DebugSwitches.cloudGpu && debugSkyDomeVisible
        val gpuCloudParams =
            if (gpuSkyWant) {
                cloudDomeParamsOf(
                    handover = handover,
                    frame = frame,
                    look = look,
                    sunUp = sunUp,
                    // 没有大气就没有云：合成天空只画渐变（`coverage = 0` 时步进直接空转）。
                    // 调试图层开关也要走这里（2026-11-28）：`surface world cloud off` 在合成天空
                    // 路径下拉 `coverage = 0`，天空照常画 —— 否则「关云」在合成路径上无效，
                    // 取证时拿不到"同一片天的无云参照"，云面积 / 云边判据都测不了。
                    coverage =
                        if (body.hasAtmosphere && debugCloudVisible) {
                            // 调试覆盖优先（`cloud coverage`，标定用）；null = 行星自己的云量
                            DebugSwitches.cloudCoverageOverride?.toDouble() ?: appearance.cloudCoverage
                        } else {
                            0.0
                        },
                    eye = eye,
                    // 云底环境光取**未压暗**的天空色：压暗是为了造假阴天，真实云自己会挡光
                    skyColor = look.clearHorizon,
                )
            } else {
                null
            }
        val gpuSkyShown =
            gpuCloudParams != null &&
                space.showGpuSkyDome(
                    SurfaceSkyDomeParams.of(gpuCloudParams, look.clearHorizon, look.zenithShares),
                    look.enuToStage,
                )
        if (gpuSkyShown) {
            // 合成天空独占整片天：另外三条都必须隐藏，否则同一片天空被加两遍
            space.hideSkyDome()
            space.hideCloudDome()
            space.hideGpuCloudDome()
            lastGpuSkyParams = gpuCloudParams
            lastGpuCloudParams = null
            logCloudReadoutOnce(gpuCloudParams, look)
        } else {
            space.hideGpuSkyDome()
            lastGpuSkyParams = null
        }

        if (!gpuSkyShown) {
            space.showSkyDome(
                model = bands.ensureAtmosphereDome(skyRadiusM, look.zenithShares),
                rotation = look.enuToStage,
                red = look.horizon.red,
                green = look.horizon.green,
                blue = look.horizon.blue,
            )
            // 调试图层开关：A/B 时把穹顶真藏掉（而不是留一层不写），否则"地平线色"与
            // "地形雾色"分不清是谁。产品路径恒为 true。
            if (!debugSkyDomeVisible) space.hideSkyDome()
        }

        // ── 独立的云穹顶（只在合成天空没接管时走）─────────────────────────────────
        //
        // 两条**不能同屏**（同一个球位置叠两份云 = 双倍亮度），所以这里是一个显式的
        // 互斥分支，不是"两个开关各管一份"。GPU 不可用（材质没加载）时**退回 CPU**，
        // 绝不允许画成"一片没有云的天" —— 那在截图上看不出是降级还是没云。
        val gpuCloudWant = !gpuSkyShown && DebugSwitches.cloudGpu && debugCloudVisible && body.hasAtmosphere
        val legacyCloudParams =
            if (gpuCloudWant) {
                cloudDomeParamsOf(
                    handover = handover,
                    frame = frame,
                    look = look,
                    sunUp = sunUp,
                    coverage = appearance.cloudCoverage,
                    eye = eye,
                    skyColor = look.horizon,
                )
            } else {
                null
            }
        val gpuCloudShown = legacyCloudParams != null && space.showGpuCloudDome(legacyCloudParams, look.enuToStage)
        if (!gpuCloudShown) space.hideGpuCloudDome()
        // 读数只保留"这一帧真的写进着色器"的那一份（降级到 CPU 时置空，别让日志说 GPU 在画）
        lastGpuCloudParams = if (gpuCloudShown) legacyCloudParams else null

        // 合成天空（GPU）接管时**连建都不建** CPU 云穹顶：它在 13:49 实测里白烘了 11.2 s
        // 后台，而且因为"先建后藏"的顺序（本帧先按 gpuSkyShown 藏、再按 cloudDome != null 显示）
        // 会被重新显示在合成天空之上 —— 加法叠一层 α=0 的空穹顶看不出来，但一旦覆盖率
        // 让 α 非零就是"同一朵云画两遍"。判据只留一处：`gpuSkyShown`。
        val cloudDome =
            if (body.hasAtmosphere && !gpuCloudShown && !gpuSkyShown) {
                bands.ensureCloudDome(
                    skyRadiusM = skyRadiusM,
                    seed = body.seed,
                    coverage = appearance.cloudCoverage,
                    frame = frame,
                    deck = deck,
                )
            } else {
                null
            }
        if (cloudDome == null || !debugCloudVisible) {
            space.hideCloudDome()
        } else {
            space.showCloudDome(
                model = cloudDome,
                rotation = look.enuToStage,
                red = cloudColor.red,
                green = cloudColor.green,
                blue = cloudColor.blue,
            )
        }
        // 云团粒子层是 CPU 版的"软边"手段（逐片扇形 alpha）；GPU 版云边由片元给出，
        // 再叠粒子层等于把同一朵云画两遍 —— 所以 GPU 路径下**连建都不建**（建一次几百毫秒）。
        // 云团粒子层：与穹顶同源（种子 / 云量 / 落点），烘焙没完成时返回 null ⇒ 不画
        val cloudPuffs =
            if (body.hasAtmosphere && !gpuCloudShown && !gpuSkyShown) {
                bands.ensureCloudPuffs(
                    skyRadiusM = skyRadiusM,
                    seed = body.seed,
                    coverage = appearance.cloudCoverage,
                    frame = frame,
                    deck = deck,
                )
            } else {
                null
            }
        if (cloudPuffs == null || !debugCloudVisible) space.hideCloudPuffs() else space.showCloudPuffs(
            model = cloudPuffs,
            rotation = look.enuToStage,
            red = cloudColor.red,
            green = cloudColor.green,
            blue = cloudColor.blue,
        )

        // 空气透视层：云前面那段空气。必须**最后 show**（半径 0.25 档比云穹顶与云团都靠内，
        // "远 → 近"排序由半径决定，不需要额外的排序开关）。
        // 基色取 horizon（与天空穹顶同一个值）—— 这一层的恒等性质全靠它；
        // 整体不透明度写昼夜因子：夜里整层退场，否则气辉底光会把星星洗灰。
        //
        // 可见性**不跟云层联动**：这一层在空白天区上是恒等的（等于没画），
        // 所以"关掉云"不该顺带关掉它；独立开关才能做 `cloud off` 下的恒等性 A/B。
        //
        // ## 合成天空接管时必须整层退场（2026-11-28 实测）
        //
        // 恒等性质的推导前提是"这一层混进的那片天与它自己是同一个颜色"。CPU 路径满足
        // （天空穹顶的基色就是 `look.horizon`），合成天空**不满足**：它用 `look.clearHorizon`
        // （比压暗后的 horizon 亮一档），于是这一层变成"在已经更亮的天上再叠一层"。
        // 实测（地球 23°N 10°E、太阳 45°、`terrain path tiled` + `cloud gpu on`）：
        // 同一机位 `surface world air off` → 天顶蓝 `241`，`air on` → `250`，
        // 低仰角被夹到 `255`，**蓝通道整片饱和**、渐变被吃掉。
        // 所以两条实现二选一：合成天空在着色器里已经按透射率把远处云压向天空色，
        // 不能再叠一层外部雾。
        val airDome =
            if (body.hasAtmosphere && !gpuSkyShown) {
                bands.ensureAirDome(
                    skyRadiusM = skyRadiusM,
                    seed = body.seed,
                    frame = frame,
                    zenithShares = look.zenithShares,
                    profile = atmosphere,
                    deck = deck,
                )
            } else {
                null
            }
        val airVisible = airDome != null && debugAirVisible
        if (!airVisible) {
            space.hideAirDome()
        } else {
            space.showAirDome(
                model = airDome,
                rotation = look.enuToStage,
                red = look.horizon.red,
                green = look.horizon.green,
                blue = look.horizon.blue,
                opacity = AtmosphereSky.dayFactor(body.hasAtmosphere, sunUp).toFloat(),
            )
        }

        val sunEnu = SurfaceSunLightModel.enuDirectionOf(handover.sunDirectionBody, frame)
        // 影子的方向来源：与太阳圆盘 / 平行光 / 穹顶**同一个** `sunEnu`，只转到 Stage 系。
        // 不在这里算第二套太阳（BUG-0057 的教训：两套数据源画同一件事必然错位）。
        lastSunStage = SurfaceSunLightModel.stageDirectionOf(sunEnu, look.enuToStage)
        val sunBrightness = SunDisk.brightness(sunUp)
        if (sunBrightness > 0f) {
            // 半角按**真实角径**现算（V7）：交接单只带光度与温度，用 Stefan–Boltzmann 反解半径，
            // 与 T1 / T2 同一个 `SunAngularSize` 入口。固定 0.267° 会把火星的太阳画大 52%。
            val starRadiusSolar =
                SunAngularSize.radiusSolarOfLuminosity(handover.starLuminositySolar, handover.starTemperatureK)
            val starRadiusAu = starRadiusSolar * StellarConstants.SUN_RADIUS_IN_AU
            val sunHalfAngleDeg = SunAngularSize.halfAngleDegreesOfAu(starRadiusAu, handover.starDistanceAu)
            space.showSunDisk(
                directionEnu = sunEnu,
                rotation = look.enuToStage,
                halfAngleDeg =
                    if (sunHalfAngleDeg > 0f) sunHalfAngleDeg else SunDisk.HALF_ANGLE_DEG,
                red = SunDisk.DISK_COLOR_RED * sunBrightness,
                green = SunDisk.DISK_COLOR_GREEN * sunBrightness,
                blue = SunDisk.DISK_COLOR_BLUE * sunBrightness,
            )
        } else {
            space.hideSunDisk()
        }
        applySunLight(handover, look, sunEnu, sunUp)
        applyAmbientLight(handover, look, sunUp)
        // 星空朝向：当地地平线基 + 天体基准姿态（与舱内 T3 同一行调用）
        space.setGroundSkyOrientation(
            GroundSkyOrientation.rotation(
                look.enuToStage,
                GroundSkyOrientation.enuFromBody(frame.east, frame.north, frame.up),
                GroundSkyOrientation.bodyBaseAttitude(body.seed),
            ),
        )
        // 天球跟眼：站得越远，银河带 / 星点必须仍在"无穷远"上
        eye?.let { space.followEye(it) }
    }

    /**
     * 每帧把**地表天空层**（穹顶 / 云 / 云团 / 太阳盘）的半径推到地形之外（BUG-0217）。
     *
     * ## 为什么每帧算、却几乎不写 ECS
     *
     * 需要的半径 = `1.5 × 地形真实覆盖半径`（[SurfaceSkyDistance.layerRadiusM]），
     * 而覆盖半径只在换 LOD 档时变一档，眼高连续变化只让它抖几个百分点。
     * `PortholeSpace.setSkyLayerRadiusM` 自带 2% 阈值，所以稳态下一帧零写入。
     *
     * ## 为什么必须先于 `showSkyDome`
     *
     * 四层是懒建的：第一次 `show` 时才建网格与实体。缩放要在建件那一刻就生效
     * （`buildDome` / `showSunDisk` 会读当前缩放），否则第一帧又会看到那个 10 m 小球。
     */
    private fun applySkyLayerRadius() {
        val reachM = terrainRig?.viewDistanceM ?: 0.0
        val radiusM = SurfaceSkyDistance.layerRadiusM(reachM)
        space.setSkyLayerRadiusM(radiusM.toFloat())
        // 顶到上限时不变式就保不住了（天空层会重新落进地形里）—— 必须留下一条告警，
        // 而不是让"半径够不够"这件事静默失效。只打一次，避免高高度时刷屏。
        if (!skyLayerCeilingWarned && SurfaceSkyDistance.exceedsCeiling(reachM)) {
            skyLayerCeilingWarned = true
            Log.w(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 天空层半径顶到上限 ${"%.0f".format(SurfaceSkyDistance.MAX_LAYER_RADIUS_M)}m —— " +
                    "地形已画到 ${"%.0f".format(reachM)}m，加法天空层可能重新落进地面（BUG-0217 的不变式失效）",
            )
        }
    }

    /**
     * 把近景视差（R1）的深度倍率写到当前地形 rig（`surface relief` 的地表 Stage 入口）。
     *
     * 只重写一个 uniform，不重建网格 —— 这是"同一机位扫深度"的唯一通道
     * （跨构建 A/B 会连机位一起换掉，读数不可比，见 BUG-0220）。
     *
     * @return 实际写入的槽位数；还没有地形 rig 时为 0（新块上传时会带上当前倍率）
     */
    fun applyReliefDepthScale(): Int = terrainRig?.applyReliefDepthScale() ?: 0

    /**
     * 把照片细节贴图（T4）的混合权重写到当前地形 rig（`surface texture` 的地表 Stage 入口）。
     *
     * 只重写一个 uniform：贴图与 UV 不变，"有关 / 无贴图"在同一机位上只差这一个数。
     *
     * @return 实际写入的槽位数；还没有地形 rig 时为 0（新块上传时会带上当前权重）
     */
    fun applyDetailTextureMix(): Int = terrainRig?.applyDetailTextureMix() ?: 0

    /**
     * 让地形流水线按当前 `DebugSwitches.terrainEdgeBand` 重建全部块（`terrain edges` 的地表 Stage 入口）。
     *
     * 边界带是**烘进顶点缓冲**的，改开关只改一个 bool 不会让已上传的块变化；
     * 必须整条流水线重传，否则在 T3 里切开关"看起来没生效"。
     *
     * @return 本次释放重建的槽位数；还没有地形 rig 时为 0（新块上传时会读当前开关）
     */
    fun applyTerrainEdgeBand(): Int = terrainRig?.rebuildAllChunks() ?: 0

    /**
     * 让地形流水线按当前 `DebugSwitches.terrainSeamStitch` 重建全部块（`terrain seam` 的地表 Stage 入口）。
     *
     * 缝合结果烘在顶点高度里，改开关必须重传，否则同机位 A/B 只会拿到两张一样的帧。
     *
     * @return 本次释放重建的槽位数；还没有地形 rig 时为 0
     */
    fun applyTerrainSeamStitch(): Int = terrainRig?.rebuildAllChunks() ?: 0

    /**
     * 把照片细节贴图**宏观层**的强度写到当前地形 rig（`surface macro` 的地表 Stage 入口）。
     *
     * 与 [applyDetailTextureMix] 同一条：只重写一个 uniform，贴图与 UV 不变，
     * 所以"有没有宏观层"在同一机位上只差这一个数（BUG-0220 的 A/B 纪律）。
     *
     * @return 实际写入的槽位数；还没有地形 rig 时为 0（新块上传时会带上当前强度）
     */
    fun applyDetailMacroStrength(): Int = terrainRig?.applyDetailMacroStrength() ?: 0

    /**
     * 把**载具照明灯**增益写到当前地形 rig（`surface lamp` 的地表 Stage 入口）。
     *
     * 灯心就是观察者，出舱后它落在落点附近 —— 与"船停在光柱旁"是同一处，
     * 所以这条在 T3 里也成立，不需要另算船的位置。
     *
     * @return 实际写入的槽位数；还没有地形 rig 时为 0（新块上传时会带上当前增益）
     */
    fun applyShipLamp(): Int = terrainRig?.applyShipLamp() ?: 0

    /**
     * GPU 云穹顶的本帧读数（`cloud status` 用）。
     *
     * @return 一行读数；这一帧走 CPU 时说明"GPU 未激活"
     */
    fun gpuCloudReadout(): String {
        lastGpuSkyParams?.let { return "GPU 天空+云（合成）=${it.describe()}" }
        val params = lastGpuCloudParams ?: return "GPU 云=未激活（这一帧走 CPU 实现）"
        return "GPU 云=${params.describe()}"
    }

    /**
     * 本帧要写进 **GPU 云穹顶**的一组参数（`SURF-13` / C1）。
     *
     * ## 每一项的出处都必须与"别处画同一样东西"的那个量同源
     *
     * | 字段 | 出处 | 为什么不能用别的 |
     * | --- | --- | --- |
     * | 太阳方向 | [SurfaceSunLightModel.enuDirectionOf] | 与太阳圆盘 / 平行光 / 地形着色器同一个向量 |
     * | 昼夜份额 | [SurfaceSunLightModel.daylightShare] | 与平行光同一档暮光带，否则云亮着而地面是黑的 |
     * | 环境色 | `look.horizon` × 0.55 | 云底的环境光只能来自天空，取地平线色是唯一同源量 |
     * | 眼高 | `groundHeightM + 眼在 Stage 的 y` | Stage 的 +Y 就是当地上方向（`SurfaceFrame` 的约定） |
     * | 噪声锚点 | 眼睛在 ENU 里的水平投影 | 云必须钉在世界上：用眼位当原点，走路时云会跟着人走 |
     *
     * ## 为什么噪声锚点要投影到 ENU 而不是直接用 Stage 坐标
     *
     * ENU 与 Stage 之间只差一个 `enuToStage` 旋转，而着色器要的是"东 / 北 / 上"三个分量
     * （它的半球判定用 z 当天顶）。直接喂 Stage 的 x/y 会让云跟着**船头朝向**转，
     * 而穹顶本身是按 `enuToStage` 摆的 —— 两处用两套系就是"云在天上滑"的经典错位。
     *
     * @param handover 交接单（天体种子 / 半径 / 恒星参数）
     * @param frame 锚点系（提供 ENU 基）
     * @param look 本帧天空参数（提供 `enuToStage` 与地平线色）
     * @param sunUp 太阳方向在上方向的分量（`sin(仰角)`）
     * @param coverage 云量（0–1，来自 `PlanetAppearance`）
     * @param eye 眼睛位置（米，Stage 坐标）；还没头姿时传 `null`
     * @param skyColor 云底环境光的来源色（线性光）：独立云穹顶用 W7 压暗后的
     *   `look.horizon`（它没有真实云，压暗就是"阴天"）；合成天空用 `look.clearHorizon`
     *   （云自己会挡光，再压暗就是暗两次）
     */
    private fun cloudDomeParamsOf(
        handover: SurfaceHandover,
        frame: SurfaceFrame,
        look: GroundSkyLook,
        sunUp: Double,
        coverage: Double,
        eye: Vec3?,
        skyColor: LinearRgb,
    ): CloudDomeParams {
        // ENU 的两条水平基旋到 Stage：眼睛在 Stage 里的位移点乘它们，就是"向东 / 向北走了多少米"
        val eastStage = look.enuToStage.rotate(frame.east.toVec3())
        val northStage = look.enuToStage.rotate(frame.north.toVec3())
        val eyeEastM = eye?.let { Vec3.dot(it, eastStage) } ?: 0f
        val eyeNorthM = eye?.let { Vec3.dot(it, northStage) } ?: 0f
        val eyeAboveAnchorM = eye?.y ?: 0f
        val (starRed, starGreen, starBlue) = SystemLightModel.colorOf(handover.starTemperatureK)
        return CloudDomeParams.of(
            sunDirectionEnu = SurfaceSunLightModel.enuDirectionOf(handover.sunDirectionBody, frame),
            daylight = SurfaceSunLightModel.daylightShare(sunUp),
            starRed = starRed,
            starGreen = starGreen,
            starBlue = starBlue,
            skyColor = skyColor,
            eyeEnuEastM = eyeEastM,
            eyeEnuNorthM = eyeNorthM,
            eyeAltitudeM = handover.groundHeightM + eyeAboveAnchorM,
            planetRadiusM = handover.surfaceRadiusM,
            coverage = coverage,
            timeSec = cloudEvolutionSeconds(),
            seed = handover.body.seed,
            debugMode = DebugSwitches.cloudGpuDebugMode,
        )
    }

    /**
     * 这一帧云场用的演化时刻（秒）。
     *
     * 正常路径 = 进入地表世界后经过的秒数。`cloud freeze on` 时改成**锁存值**：第一次
     * 发现开关打开时把当前秒数记下来，之后一直用这个值 —— 这样"开云 / 关云"两张图是
     * 同一片云在动与不动之间的同一时刻，差异只来自云量（`BUG-0220` 的测量纪律）。
     *
     * @return 演化时间（秒，≥ 0）
     */
    private fun cloudEvolutionSeconds(): Double {
        val live = (System.nanoTime() - sessionStartNanos) / NANOS_PER_SECOND
        if (!DebugSwitches.cloudEvolutionFrozen) {
            cloudEvolutionLatchedSec = null
            return live
        }
        DebugSwitches.cloudEvolutionFrozenSec?.let { return it.toDouble() }
        cloudEvolutionLatchedSec?.let { return it }
        return live.also { cloudEvolutionLatchedSec = it }
    }

    /**
     * 每帧写**太阳平行光**（地表 Stage 唯一的方向光）。
     *
     * ## 为什么单独一盏、不沿用舱内那盏
     *
     * 舱内那盏挂在舱内 `SpatialViewContent` 上，出舱换 Stage 时随舱内一起拆掉；
     * 地表是另一个内容容器，必须自己挂一盏（`SystemLightRig` 的换算 / 节流 / 照射轴全复用）。
     *
     * ## 方向与颜色从哪来（**同源**）
     *
     * 与这一帧的太阳圆盘、天空穹顶昼夜、地形着色器用的 `sunDirectionBody` 是**同一个量**：
     * ENU 方向由 [SurfaceSunLightModel.enuDirectionOf] 给出（与圆盘同一个函数），
     * 再只乘一次 `enuToStage`。绝不能再乘飞行姿态 —— 灯必须钉在世界里。
     *
     * ## 观感判据（模拟器可做）
     *
     * `surface world sun off` / `on` 两张截图：站在机腹下时视野上部应"亮起来"，
     * 且亮的那一侧**朝向太阳**（与穹顶亮边同侧）。反了就翻
     * `SystemLightRig.LIGHT_TRAVEL_LOCAL_AXIS` 的那一个向量，不要在这里改符号。
     *
     * @param handover 交接单（主星温度 / 光度 / 距离）
     * @param look 本帧天空参数（提供 `enuToStage`）
     * @param sunEnu 太阳在 ENU 里的单位方向（与太阳圆盘同一个向量）
     * @param sunUp 太阳方向在当地上方向上的分量（`sin(仰角)`）
     */
    private fun applySunLight(
        handover: SurfaceHandover,
        look: GroundSkyLook,
        sunEnu: Vec3,
        sunUp: Double,
    ) {
        val rig = sunLightRig ?: return
        if (!debugSunlightVisible) {
            rig.hide()
            return
        }
        val light =
            SurfaceSunLightModel.of(
                directionToStarStage = SurfaceSunLightModel.stageDirectionOf(sunEnu, look.enuToStage),
                sunUp = sunUp,
                starTemperatureK = handover.starTemperatureK,
                starLuminositySolar = handover.starLuminositySolar,
                starDistanceAu = handover.starDistanceAu,
            )
        if (!light.isVisible) {
            rig.hide()
            logSunLightOnce(light, sunUp)
            return
        }
        rig.update(
            directionToStar = light.directionToStarStage,
            red = light.red,
            green = light.green,
            blue = light.blue,
            intensity = light.intensity,
        )
        logSunLightOnce(light, sunUp)
    }

    /**
     * 每帧喂**环境光**（地表 Stage 的间接光，`StageEnvironmentLightingComponent`）。
     *
     * ## 数据从哪来
     *
     * 上半球只用穹顶**地平线色**（与天空穹顶、地形雾、太阳平行光的色温同源），
     * 不再单独算一套"环境色"—— 同一件事两个数据源必然错位（BUG-0057 的教训）。
     * 昼夜 / 大气衰减已经在那一个值里了。
     *
     * 下半球再加一份**落点地形底色**（[groundAlbedoOf]），只用来定色相：
     * 被太阳照亮的褐色地面反弹的光是褐的，不该把机腹反射成天空蓝
     * （2026-11-24 实测机腹 `(17,25,36)` 蓝偏）。亮度仍由份额决定，见
     * [SurfaceAmbientLightModel.bounceOf]。
     *
     * 份额还要再乘**直射阳光份额**：地面不会被"没照到它的太阳"照亮，所以夜面 / 真空里
     * 下半球是 `0`（见 [SurfaceAmbientLightModel.effectiveBounceShare]）。
     *
     * ## 为什么不是每帧重建
     *
     * 重建 = 生成贴图 + 写盘 + GPU 上传，几十毫秒级。太阳在 2 s 内几乎不动，
     * 所以 `SurfaceAmbientRig` 内部按量化签名 + 2 s 间隔节流（见那个类的注释）。
     *
     * @param handover 交接单（高度场 / 天体 / 落点方向，用于取地形底色）
     * @param look 本帧天空参数（地平线色在这里）
     * @param sunUp 太阳方向在当地上方的分量（`sin(仰角)`）；决定直射份额，从而决定反弹份额
     */
    private fun applyAmbientLight(handover: SurfaceHandover, look: GroundSkyLook, sunUp: Double) {
        val rig = ambientRig ?: return
        if (!debugAmbientVisible) return
        val sunlightShare = SurfaceSunLightModel.daylightShare(sunUp).toFloat()
        ambientSunlightShare = sunlightShare
        val light =
            SurfaceAmbientLightModel.of(
                horizon = look.horizon,
                groundBounceShare = ambientGroundBounceShareOverride,
                groundAlbedo = groundAlbedoOf(handover),
                sunlightShare = sunlightShare,
                // 与穹顶同一组逐通道份额：否则船体吃到的上半球是灰的、窗外天顶是蓝的
                zenithShares = look.zenithShares,
            )
        rig.update(light)
        logAmbientOnce(light, sunUp)
    }

    /**
     * 落点地表的**未受光底色**（线性光，只取一次）。
     *
     * ## 取哪一层颜色
     *
     * 与地形**同一套取色规则**（`TerrainSurfacePainter.baseColorInto` 的两条分支）：
     *
     * 1. 途径有真实反照率（类地行星走 `EarthSkin` 的 4096 贴图）⇒ 直接采那张贴图
     *    （[TerrainHeightField.albedoInto]），否则"脚下一片褐色沙地、船底却反射出草绿"
     *    —— 2026-11-24 实测就是这个错位：色板给 `(0.07,0.11,0.04)` 深绿，而近地像素
     *    是 `(234,212,190)` 暖沙。
     * 2. 没有真实反照率 ⇒ 按**近景高度比** `heightM / amplitudeM` 查 `SurfaceColorizer` 色带
     *    （不是 `SphereProxy` 的大陆尺度过采样，那一层会把山地的褐色压成低地绿）。
     *
     * 只算一次：落点固定，且真实反照率采样要走 mip 选择。
     *
     * @return 底色；取不到（高度场异常 / 装配未完成）时返回 `null`，下半球退回天空色
     */
    private fun groundAlbedoOf(handover: SurfaceHandover): LinearRgb? {
        if (!ambientGroundAlbedoResolved) {
            ambientGroundAlbedoResolved = true
            ambientGroundAlbedo =
                runCatching {
                    val direction = handover.anchorDirection
                    val sampled = MutableLinearRgb()
                    val usesRealAlbedo =
                        handover.field.albedoInto(
                            direction.x,
                            direction.y,
                            direction.z,
                            AMBIENT_GROUND_ALBEDO_FOOTPRINT_M,
                            sampled,
                        )
                    if (usesRealAlbedo) {
                        sampled.toLinearRgb()
                    } else {
                        val heightRatio =
                            (handover.field.heightM(direction) / handover.field.amplitudeM)
                                .coerceIn(-1.0, 1.0)
                        SurfaceColorizer.biomeColor(
                            heightRatio = heightRatio,
                            appearance =
                                surfaceAppearance
                                    ?: PlanetAppearanceSource.appearanceOf(handover.surfaceKind, handover.body),
                        )
                    }
                }
                    .onFailure {
                        Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 落点地形底色取不到 -> ${it.message}")
                    }
                    .getOrNull()
        }
        return ambientGroundAlbedo
    }

    /**
     * 每 2 s 打一行 `T3-FRAME` 读数（P3 的槽位门控判据）。
     *
     * ## 为什么这条读数在产品路径里常开
     *
     * 槽位 64 是先验值、96 是目标值（`TileBudget.SLOT_CAPACITY_TARGET` 的注释），
     * "能不能放开"只能由**实测帧时**回答。这一行把三件事放在一起：
     * 当前槽位（几何容量）、帧间隔分位（掉不掉帧）、地形 tick 分位（主线程里地形吃了多少）。
     *
     * 判据（写死在这里，避免下次重新解释）：
     * - `tick p95` < 8 ms：还可以继续加槽；
     * - `tick p95` ≥ 16 ms：整帧被地形吃掉一半，**不许**再加槽（先降每帧上传上限）。
     *
     * ## 分位怎么算
     *
     * 直接对 [FRAME_SAMPLE_CAPACITY] 个样本排序取 p50 / p95，不维护滑窗直方图：
     * 120 个 double 排序约 10 µs，2 s 一次，可以忽略。
     *
     * @param eyeAboveGroundM 眼离地高度（米，只进日志，用来分辨"贴地"与"半空"两种负载）
     * @param residentChunks 在画块数（与槽位一起读，才知道槽位是不是真的用满了）
     * @param wantedChunks 计划块数
     */
    private fun logFrameReadoutOnce(eyeAboveGroundM: Double, residentChunks: Int, wantedChunks: Int) {
        val now = System.nanoTime()
        if (now - lastFrameLogNanos < CLOUD_READOUT_INTERVAL_NANOS) return
        lastFrameLogNanos = now
        if (frameSampleCount <= 0) return
        val stats = frameStats()
        Log.i(
            TAG_SURFACE_WORLD,
            "T3-FRAME 样本=${stats.sampleCount} 帧间隔=(${"%.1f".format(stats.intervalP50Ms)}/${
                "%.1f".format(stats.intervalP95Ms)
            })ms 地形tick=(${"%.1f".format(stats.tickP50Ms)}/${"%.1f".format(stats.tickP95Ms)})ms " +
                "槽位=${stats.slotCapacity} 在画=$residentChunks/计划=$wantedChunks " +
                "${terrainRig?.seamReadout() ?: "缝合=-"} " +
                "眼高=${"%.1f".format(eyeAboveGroundM)}m",
        )
    }

    /**
     * 一帧耗时读数（`T3-FRAME` 日志与 `surface world` 回执共用）。
     *
     * @param sampleCount 窗口内样本数
     * @param intervalP50Ms 帧间隔 p50（毫秒）：越小越顺
     * @param intervalP95Ms 帧间隔 p95（毫秒）：掉帧时这一项先炸
     * @param tickP50Ms 地形 tick p50（毫秒）
     * @param tickP95Ms 地形 tick p95（毫秒）：槽位能不能放开看这一项
     * @param slotCapacity 本 rig 的槽位数（几何叶子上限）
     */
    private data class FrameStats(
        val sampleCount: Int,
        val intervalP50Ms: Double,
        val intervalP95Ms: Double,
        val tickP50Ms: Double,
        val tickP95Ms: Double,
        val slotCapacity: Int,
    )

    /** 按当前环形缓冲算一次分位（样本为空时返回全 0，槽位仍如实给出）。 */
    private fun frameStats(): FrameStats {
        val slots = terrainRig?.slotCapacityValue() ?: 0
        if (frameSampleCount <= 0) {
            return FrameStats(0, 0.0, 0.0, 0.0, 0.0, slots)
        }
        val frames = DoubleArray(frameSampleCount) { frameIntervalMs[it] }
        val ticks = DoubleArray(frameSampleCount) { terrainTickMs[it] }
        frames.sort()
        ticks.sort()
        fun p50(values: DoubleArray): Double = values[(values.size * 50) / 100]
        fun p95(values: DoubleArray): Double = values[minOf(values.size - 1, (values.size * 95) / 100)]
        return FrameStats(
            sampleCount = frameSampleCount,
            intervalP50Ms = p50(frames),
            intervalP95Ms = p95(frames),
            tickP50Ms = p50(ticks),
            tickP95Ms = p95(ticks),
            slotCapacity = slots,
        )
    }

    /** `surface world` 回执里的帧时片段（`T3-FRAME` 的同一份数）。 */
    fun frameReadout(): String {
        val stats = frameStats()
        if (stats.sampleCount <= 0) return "帧=无样本 槽位=${stats.slotCapacity}"
        return "帧=(${"%.1f".format(stats.intervalP50Ms)}/${"%.1f".format(stats.intervalP95Ms)})ms " +
            "地形tick=(${"%.1f".format(stats.tickP50Ms)}/${"%.1f".format(stats.tickP95Ms)})ms 槽位=${stats.slotCapacity}"
    }

    /**
     * 记一帧样本（[FRAME_SAMPLE_CAPACITY] 环形缓冲）。
     *
     * `deltaSeconds` 非有限或 ≤ 0 时记 0：一帧坏数不该把 p95 拉飞。
     * 地形 tick 耗时是墙钟（`System.nanoTime()`），含计划、调度与 `replaceWithMeshModel`。
     *
     * @param deltaSeconds 距上一帧的秒数
     * @param tickWallClockMs 本帧地形 tick 的墙钟耗时（毫秒）
     */
    private fun recordFrameSample(deltaSeconds: Double, tickWallClockMs: Double) {
        val intervalMs = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds * 1000.0 else 0.0
        // 地形 tick 是地表 Stage 每帧最重的一段（计划 + 调度 + replaceWithMeshModel）；
        // 它也进 `PERF-LIVE` 的帧外任务表，这样不必再发 `surface world` 才能看到地形成本。
        if (tickWallClockMs.isFinite() && tickWallClockMs > 0.0) {
            ProbeMeter.record("surface.terrainTick", (tickWallClockMs * 1_000_000.0).toLong())
        }
        frameIntervalMs[frameSampleCursor] = intervalMs
        terrainTickMs[frameSampleCursor] = if (tickWallClockMs.isFinite()) tickWallClockMs else 0.0
        frameSampleCursor = (frameSampleCursor + 1) % FRAME_SAMPLE_CAPACITY
        if (frameSampleCount < FRAME_SAMPLE_CAPACITY) frameSampleCount++
    }

    /**
     * 每 2 s 打一行 `T3-CLOUD` 读数（`docs/design/tellux-visual-alignment.md` §8 的日志判据）。
     *
     * 写这一行的理由：云的观感全由**喂进端口的数字**决定（云量、演化时间、太阳/环境散射色、
     * 渐变两端），而"开关是开的"不能证明这些数是对的 —— 材质加载失败会静默降级，
     * 云量算错会画成另一片天。这一行把"这一帧实际合成用的参数"与截图绑在一起，
     * 事后不用重跑就能对上号。
     *
     * 层数取 [CloudLayerSpec.DEFAULT_LAYERS]，步数取 [CloudDomeGpuSteps]（着色器
     * `cloudDome.glsl` 的 `CD_LOW_STEPS` / `CD_MID_STEPS` / `CD_HIGH_STEPS` 在 Kotlin 侧的唯一副本，
     * 由 `CloudDomeShaderParityTest` 逐项比对，改一边不改另一边会红）。
     *
     * @param params 本帧真的写进合成天空端口的云参数
     * @param look 本帧的天空观感（取地平线淡色与天顶份额做两端读数）
     */
    private fun logCloudReadoutOnce(params: CloudDomeParams, look: GroundSkyLook) {
        val now = System.nanoTime()
        if (now - lastCloudLogNanos < CLOUD_READOUT_INTERVAL_NANOS) return
        lastCloudLogNanos = now
        val sky = SurfaceSkyDomeParams.of(params, look.clearHorizon, look.zenithShares)
        Log.i(
            TAG_SURFACE_WORLD,
            "T3-CLOUD 层=${CloudLayerSpec.DEFAULT_LAYERS.size} 步=${CloudDomeGpuSteps.readout} " +
                "覆盖=${"%.2f".format(params.coverage)} 演化=${"%.1f".format(params.timeSec)}s" +
                (if (DebugSwitches.cloudEvolutionFrozen) "（冻结）" else " ") +
                "眼高=${"%.0f".format(params.eyeAltitudeM)}m " +
                "日照色=(${"%.2f".format(params.sunLight.x)}, ${"%.2f".format(params.sunLight.y)}, " +
                "${"%.2f".format(params.sunLight.z)}) " +
                "环境色=(${"%.2f".format(params.ambientLight.x)}, ${"%.2f".format(params.ambientLight.y)}, " +
                "${"%.2f".format(params.ambientLight.z)}) " +
                "地平淡=(${"%.3f".format(sky.horizonSky.red)}, ${"%.3f".format(sky.horizonSky.green)}, " +
                "${"%.3f".format(sky.horizonSky.blue)}) " +
                "天顶淡=(${"%.3f".format(sky.zenithSky.red)}, ${"%.3f".format(sky.zenithSky.green)}, " +
                "${"%.3f".format(sky.zenithSky.blue)}) 合成=GPU",
        )
    }

    /**
     * 只打一次"环境光"日志：与穹顶地平线色逐分量对照，
     * 是"天空看起来是什么色、间接光就是什么色"的数值判据。
     */
    private fun logAmbientOnce(light: SurfaceAmbientLight, sunUp: Double) {
        if (ambientLogged) return
        ambientLogged = true
        Log.i(
            TAG_SURFACE_WORLD,
            "SURFACE-WORLD: 环境光参数 天空=(${"%.3f".format(light.horizonSky.red)}, " +
                "${"%.3f".format(light.horizonSky.green)}, ${"%.3f".format(light.horizonSky.blue)}) " +
                "地面=(${"%.3f".format(light.groundBounce.red)}, ${"%.3f".format(light.groundBounce.green)}, " +
                "${"%.3f".format(light.groundBounce.blue)}) 反弹=${"%.2f".format(light.groundBounceShare)}" +
                "(基准=${"%.2f".format(ambientGroundBounceShareOverride)} " +
                "直射=${"%.2f".format(ambientSunlightShare)}) " +
                "反照率=${
                    light.groundAlbedo?.let {
                        "(${"%.3f".format(it.red)}, ${"%.3f".format(it.green)}, ${"%.3f".format(it.blue)})"
                    } ?: "无"
                } " +
                "可见=${light.isVisible} " +
                "仰角=${"%.1f".format(Math.toDegrees(kotlin.math.asin(sunUp.coerceIn(-1.0, 1.0))))}°",
        )
    }

    /**
     * 只打一次"太阳光"日志：与舱内 `SYSTEM-LIGHT` 那行逐项对照，
     * 是"出舱前后是同一颗太阳"的数值判据（截图看起来"都挺亮"不算）。
     */
    private fun logSunLightOnce(light: SurfaceSunLight, sunUp: Double) {
        if (sunLightLogged) return
        sunLightLogged = true
        Log.i(
            TAG_SURFACE_WORLD,
            "SURFACE-WORLD: 太阳平行光 ${light.describe()} 仰角=${"%.1f".format(Math.toDegrees(kotlin.math.asin(sunUp.coerceIn(-1.0, 1.0))))}°",
        )
    }

    /**
     * 推进遮罩：呼吸 → 淡出 → 收掉。
     *
     * 判据只有一条：**地形够画 + 飞船有结论**（不是定时器）。超时只是兜底。
     */
    private fun advanceCurtain(nowNanos: Long, ready: Boolean) {
        when (curtain) {
            SurfaceCurtainPhase.HIDDEN -> return
            SurfaceCurtainPhase.LOADING -> {
                val elapsedSeconds = (nowNanos - attachNanos) / 1_000_000_000.0
                if (ready) {
                    fadeStartNanos = nowNanos
                    curtain = SurfaceCurtainPhase.FADING
                    Log.i(
                        TAG_SURFACE_WORLD,
                        "SURFACE-WORLD: 装配就绪（${"%.2f".format(elapsedSeconds)}s），遮罩开始淡出",
                    )
                } else if (elapsedSeconds > CURTAIN_TIMEOUT_SECONDS) {
                    fadeStartNanos = nowNanos
                    curtain = SurfaceCurtainPhase.FADING
                    if (!timeoutLogged) {
                        timeoutLogged = true
                        val tick = lastTick
                        Log.w(
                            TAG_SURFACE_WORLD,
                            "SURFACE-WORLD: 装配超时 ${"%.1f".format(elapsedSeconds)}s " +
                                "（地形 ${tick?.residentChunks}/${tick?.wantedChunks} 飞船有结论=$shipSettled）；" +
                                "停在当前画面，不回舱",
                        )
                    }
                }
                val pulse = sin(elapsedSeconds * CURTAIN_PULSE_RAD_PER_SECOND)
                space.setSurfaceCover(
                    CURTAIN_RED,
                    CURTAIN_GREEN,
                    CURTAIN_BLUE,
                    CURTAIN_BASE_OPACITY + CURTAIN_PULSE_AMPLITUDE * pulse.toFloat(),
                )
            }
            SurfaceCurtainPhase.FADING -> {
                val start = fadeStartNanos ?: nowNanos
                val progress = ((nowNanos - start) / 1_000_000_000.0 / CURTAIN_FADE_SECONDS).coerceIn(0.0, 1.0)
                val opacity = (CURTAIN_BASE_OPACITY * (1.0 - progress)).toFloat().coerceAtLeast(0f)
                space.setSurfaceCover(CURTAIN_RED, CURTAIN_GREEN, CURTAIN_BLUE, opacity)
                if (progress >= 1.0) {
                    curtain = SurfaceCurtainPhase.HIDDEN
                    space.setSurfaceCover(0f, 0f, 0f, 0f)
                    Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 遮罩已收，地表世界完全可见")
                }
            }
        }
    }
}

/**
 * 本帧推杆量的来源。
 *
 * 只有两档，且**只在组合根（本 rig）里选**：领域层的 `HoloportDriver` 只收一个 0…1 的数，
 * 不关心它来自真手柄还是调试通道（`modular-decoupling.mdc` 的"输入与判定分离"）。
 */
private enum class StickSource {

    /** 产品路径：右手柄摇杆轴（`ThumbstickInput`）。没有信号 = 摇杆在中心。 */
    LIVE,

    /** 调试通道：`avatar stick <0…1> [yaw°]` 写死的推杆量与可选方位。 */
    DEBUG,
}
