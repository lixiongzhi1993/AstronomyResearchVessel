package com.spacetraveler.surface.adapter

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.avatar.AvatarMotion
import com.spacetraveler.avatar.AvatarMotionInput
import com.spacetraveler.avatar.AvatarMotionOutput
import com.spacetraveler.avatar.AvatarRig
import com.spacetraveler.avatar.AvatarLamp
import com.spacetraveler.avatar.AvatarLampGlow
import com.spacetraveler.avatar.adapter.AvatarGroundGlow
import com.spacetraveler.avatar.adapter.AvatarRigEntity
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
import com.spacetraveler.locomotion.Holoport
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
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.Vec3
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.surface.AtmosphereSky
import com.spacetraveler.surface.CloudLayer
import com.spacetraveler.surface.GroundSkyLook
import com.spacetraveler.surface.GroundSkyOrientation
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.surface.SunDisk
import com.spacetraveler.surface.SurfaceAmbientLight
import com.spacetraveler.surface.SurfaceAmbientLightModel
import com.spacetraveler.surface.SurfaceColorizer
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SurfaceSunLight
import com.spacetraveler.surface.SurfaceSunLightModel
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainTakeoverGate
import com.spacetraveler.surface.groundSkyLook
import com.spacetraveler.tablet.TERRAIN_CHUNK_SHADER_PATH
import com.spacetraveler.tablet.surface.SurfaceBandAssembly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.math.sin

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SURFACE_WORLD = "SpaceTraveler"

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
 * **地表世界装配层**：把舱内那套地形 / 天空在 `StageStyle.Full` 里重挂一遍。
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
     * 地面天空的网格装配（穹顶 / 云 / 云团）。
     *
     * `reliefOf` 只为 T2 曲壳带服务，本 rig **不调用** T2 路径（地表没有窗），
     * 所以给程序化途径即可；写成 lambda 而不是空实现，是为了将来接"地表远山"时不用改签名。
     */
    private val bands = SurfaceBandAssembly { _, body -> com.spacetraveler.surface.ProceduralTerrainRelief(body.seed) }

    /** 地形流式 rig。槽位数与舱内同一个默认值：两边的"能画几块"预算必须一致。 */
    private var terrainRig: TerrainSurfaceRig? = null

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
     * 关掉只影响**第三人称**那一段（全息移动中）：第一人称本来就不画身体。
     * 存在的理由与其它图层开关相同 —— 判断"这一块画面是谁画的"必须能逐层关掉。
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

    /** 飞船加载是否**已有结论**（成功或失败都算）：遮罩不能无限等一个失败。 */
    private var shipSettled: Boolean = false

    /** 是否打过"超时"日志（只打一次）。 */
    private var timeoutLogged: Boolean = false

    /** 最近一帧的读数。 */
    var lastTick: SurfaceWorldTick? = null
        private set

    // ---- 调试图层开关（只给 `surface world <层> <on|off>` 用；产品恒为 true）----
    // 存在的理由：地表画面由四层叠出来，判断"这一片白是谁画的"必须能逐层关掉做 A/B
    // （`.cursor/skills/emulator-screenshot` §3）。

    /** 地形层是否可见（`false` 时流式调度按"零块"走，地形会被回收）。 */
    var debugTerrainVisible: Boolean = true

    /** 地面天空穹顶是否可见。 */
    var debugSkyDomeVisible: Boolean = true

    /** 云层（穹顶 + 云团）是否可见。 */
    var debugCloudVisible: Boolean = true

    /** 飞船整机是否可见。 */
    var debugShipVisible: Boolean = true
        set(value) {
            field = value
            shipRig?.setVisible(value)
        }

    /**
     * 太阳平行光是否可见（`surface world sun on|off` 调试图层）。
     *
     * 关掉是**把强度写 0**（不摘实体）：A/B 截图里"暗部消失了"就是这一处开关的效果，
     * 而摘实体再建要走一次实体创建（`createWithMeshModel` 约 0.5 s/次）。
     * 重新打开后下一帧由 [applySunLight] 按当前太阳方向写回。
     */
    var debugSunlightVisible: Boolean = true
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
    var debugAmbientVisible: Boolean = true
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
    var debugIndicatorVisible: Boolean = true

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
        if (handover.surfaceKind != PlanetSurfaceKind.ROCKY) {
            Log.w(
                TAG_SURFACE_WORLD,
                "SURFACE-WORLD: 表面类型=${handover.surfaceKind} 不是岩质（只会画天空与飞船）",
            )
            return false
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
        val attached = rig.attach(handover.body, handover.field, handover.sunDirectionBody)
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
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: 形象已装配 片段=${rig.clipNames}")
        // 形象的 PBR 点光源按 rig 里的开关 / 强度补一次（光池那半在创建时就独立存在）
        applyLampToAvatar()
        // 首帧就该站在玩家脚下：不等第一次 update 才"从原点冒出来"
        lastLocomotion?.let { applyAvatarPose(it, 0.0) }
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
        val eyeHeightM =
            if (eye == null) {
                FALLBACK_EYE_HEIGHT_M
            } else {
                (eye.y - floorY).toDouble().coerceIn(MIN_EYE_HEIGHT_M, MAX_EYE_HEIGHT_M)
            }

        // 摇杆走必须在"地形摆放之前"推进：对齐会挪锚点，本帧的地形与天空要按新锚点画，
        // 否则对齐那一帧会先画旧世界再跳一下（一帧的可见错位）。
        advanceLocomotion(headForward, deltaSeconds)
        // 形象必须在摇杆走之后摆：本帧的形象位置 / 速度 / 朝向都来自上一步的输出
        lastLocomotion?.let { applyAvatarPose(it, deltaSeconds) }
        // 随身光池跟形象脚下走（第一人称时形象就在玩家脚下，第三人称时跟着形象走）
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
            resident = tick?.residentChunkCount ?: 0
            wanted = tick?.wantedChunkCount ?: 0
        }
        applySky(handover, eye)
        applyBeacon(eye, originStageM)
        // 起落架动画：每帧推进并在播完后钉在末帧（平台会自己循环，见 SurfaceShipRig.update）
        shipRig?.update(deltaSeconds.toFloat())

        val ready =
            shipSettled && wanted > 0 &&
                resident >= TerrainTakeoverGate.requiredResidentChunks(wanted)
        advanceCurtain(nowNanos, ready)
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
        runCatching { thumbstick.stop() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 停止摇杆追踪失败 -> ${it.message}") }
        runCatching { avatarRig?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 形象释放失败 -> ${it.message}") }
        avatarRig = null
        runCatching { shipRig?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 飞船释放失败 -> ${it.message}") }
        shipRig = null
        runCatching { indicator?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 指示器释放失败 -> ${it.message}") }
        indicator = null
        runCatching { groundGlow?.close() }
            .onFailure { Log.w(TAG_SURFACE_WORLD, "SURFACE-WORLD: 随身光池释放失败 -> ${it.message}") }
        groundGlow = null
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
        return "AVATAR · 阶段=${step?.phase ?: "未推进"} 推杆=${"%.2f".format(stickMagnitude)} " +
            "形象=${step?.avatarGround?.describe() ?: "—"} " +
            "速度=${"%.2f".format(step?.avatarSpeedMps ?: 0.0)}m/s " +
            "累计平移=${totalWorldShiftM.describe()} " +
            "脚下地面=${ground?.let { "%.2f".format(it) } ?: "—"}m " +
            "指示器=${if (debugIndicatorVisible) "on" else "off"} " +
            "形象本体=$body 摇杆输入=$stickText 随身光=$lamp$refusal"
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
     */
    private fun advanceLocomotion(headForward: Vec3?, deltaSeconds: Double) {
        val sampler = groundSampler ?: return
        val eyeGround = lastEyeGround ?: return
        val command = resolveStickCommand(headForward)
        stickMagnitude = command.magnitude
        val yaw = command.yawRadians
        val step =
            driver.advance(
                HoloportInput(
                    deltaSeconds = deltaSeconds,
                    headGround = eyeGround,
                    headYawRadians = yaw,
                    stickMagnitude = command.magnitude,
                    // 房间中心 = Stage 原点（`DemoRoom` 的口径：Stage 原点就是玩家脚下 / 房间中心）
                    roomCenter = ROOM_CENTER_STAGE,
                ),
                sampler,
            )
        lastLocomotion = step
        when (step.phase) {
            HoloportPhase.SETTLE -> {
                applyWorldShift(step, sampler, eyeGround)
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
     */
    private fun resolveStickCommand(headForward: Vec3?): StickCommand {
        val headYaw = Holoport.yawOf(headForward?.x ?: 0f, headForward?.z ?: -1f)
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
     * 把本帧移动读数落到形象本体上：摆位 → 动作档位 → 播放速率 → 第一/第三人称。
     *
     * ## 位置从哪来
     *
     * 只用 [HoloportStep.avatarGround]（`locomotion` 的纯输出），Y 由地面采样器给：
     * 形象原点在脚底，所以"脚下地面的 Stage Y"就是实体的位置 Y
     * （`AvatarRigEntity` 再抬 2 cm 避开三角化误差）。
     *
     * ## 为什么第一人称整隐藏
     *
     * 交付件是单个蒙皮网格（头部没拆出来），无法只隐头；而身体走时形象与玩家**重合**，
     * 不隐藏就会有一具躯干挡在眼前。全息移动（`AIM`）才显示 —— 那时玩家在第三人称看自己走。
     * 见 `avatar-and-locomotion.md` §3.4。
     *
     * @param step 本帧移动读数
     * @param deltaSeconds 本帧时长（秒）
     */
    private fun applyAvatarPose(step: HoloportStep, deltaSeconds: Double) {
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
        // 只有全息移动是第三人称；身体走 / 对齐那一帧都不该看见自己的身体
        rig.setVisible(debugAvatarVisible && step.phase == HoloportPhase.AIM)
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
     * @param step 本帧的移动结果（`worldShift` 必须有值）
     * @param sampler 地面采样器（平移要同时改它的锚点）
     * @param eyeGround 玩家的脚下水平位置（米，Stage）——对齐后形象必须落在这里
     */
    private fun applyWorldShift(
        step: HoloportStep,
        sampler: StageGroundSampler,
        eyeGround: HorizontalPoint,
    ) {
        val shift = step.worldShift ?: return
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
        val groundUnderFeet = sampler.stageGroundYAt(eyeGround)
        val avatarToPlayerM = step.avatarGround.distanceTo(eyeGround)
        val line =
            "avatar align：世界平移=${shift.describe()} 竖直=${
                "%.2f".format(dy)
            }m 累计=${totalWorldShiftM.describe()} 脚下地面=${
                groundUnderFeet?.let { "%.2f".format(it) } ?: "—"
            }m 形象-玩家=${"%.2f".format(avatarToPlayerM)}m"
        Log.i(TAG_SURFACE_WORLD, "SURFACE-WORLD: $line")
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
                val target = beamXZ ?: HorizontalPoint(origin!!.x.toDouble(), origin.z.toDouble())
                kotlin.math.hypot(eye.x - target.xM, eye.z - target.zM)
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
        val look =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = handover.sunDirectionBody,
                skyToStage = handover.skyToStage,
                hasAtmosphere = body.hasAtmosphere,
                daySky = GroundSkyPalette.daySkyOf(body.climate),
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
        space.showSkyDome(
            model = bands.ensureAtmosphereDome(skyRadiusM),
            rotation = look.enuToStage,
            red = look.horizon.red,
            green = look.horizon.green,
            blue = look.horizon.blue,
        )
        // 调试图层开关：A/B 时把穹顶真藏掉（而不是留一层不写），否则"地平线色"与
        // "地形雾色"分不清是谁。产品路径恒为 true。
        if (!debugSkyDomeVisible) space.hideSkyDome()

        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        val sunUp = AtmosphereSky.sunUp(handover.sunDirectionBody, frame.up)
        val cloudColor = CloudLayer.cloudBaseColor(body.hasAtmosphere, sunUp)
        val cloudDome =
            if (body.hasAtmosphere) {
                bands.ensureCloudDome(
                    skyRadiusM = skyRadiusM,
                    seed = body.seed,
                    coverage = appearance.cloudCoverage,
                    frame = frame,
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
        // 云团粒子层：与穹顶同源（种子 / 云量 / 落点），烘焙没完成时返回 null ⇒ 不画
        val cloudPuffs =
            if (body.hasAtmosphere) {
                bands.ensureCloudPuffs(
                    skyRadiusM = skyRadiusM,
                    seed = body.seed,
                    coverage = appearance.cloudCoverage,
                    frame = frame,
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

        val sunEnu = SurfaceSunLightModel.enuDirectionOf(handover.sunDirectionBody, frame)
        val sunBrightness = SunDisk.brightness(sunUp)
        if (sunBrightness > 0f) {
            space.showSunDisk(
                directionEnu = sunEnu,
                rotation = look.enuToStage,
                halfAngleDeg = SunDisk.HALF_ANGLE_DEG,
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
                                PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, handover.body),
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
