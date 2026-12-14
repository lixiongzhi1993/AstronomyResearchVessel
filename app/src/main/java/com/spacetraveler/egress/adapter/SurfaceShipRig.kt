package com.spacetraveler.egress.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.egress.EgressPlacement
import com.spacetraveler.egress.EgressSceneContent
import com.spacetraveler.egress.HatchAnchor
import com.spacetraveler.egress.HatchAnchors
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.egress.LightPillar
import com.spacetraveler.egress.ShipPose
import com.spacetraveler.landing.ShipLandingGear

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SURFACE_SHIP = "SpaceTraveler"

/** 飞船整机在 APK assets 里的路径（来源与尺寸见 `app/src/main/assets/starship/SOURCE.md`）。 */
private const val SHIP_ASSET = "asset://starship/starship_v1_rigged.glb"

/**
 * 停靠姿态才播的动画名。
 *
 * **按名字取，不按下标**：Blender 按动作名排序导出，下标会随重导变化；
 * 名字是唯一标识（`docs/design/egress.md` §1.3）。
 */
private const val DEPLOY_ANIMATION_NAME = "LandingGear_Deploy"

/**
 * 起落架动画"钉在末帧"的安全边距（秒）。
 *
 * 不到 `duration` 的整整末尾取姿态，是为了避开平台把 `time == duration` 直接回绕成 0
 * 的实现差异（回绕 = 一帧闪回绑定位姿，看起来像抽了一下）。0.02 s ≈ 50 Hz 下的一帧，
 * 肉眼看不出少走了最后一帧。
 */
private const val DEPLOY_END_MARGIN_S = 0.02f

/**
 * 冻结后允许的末帧时刻偏差（秒）：超过它就重写一次 `setTime`（自愈）。
 *
 * 平台若在 `pause()` 之后仍推进时间（或外部又调了一次 `playAnimation`），
 * 只冻结一次是不够的；这里用一个很小的容差判断"是否需要再钉一次"。
 */
private const val DEPLOY_END_TOLERANCE_S = 0.05f

/** 出舱口光环的内 / 外半径（米）。外径 ≈ 0.68 m，贴在蓝圈内侧不挡贴图。 */
private const val HATCH_RING_INNER_RADIUS_M = 0.26f
private const val HATCH_RING_OUTER_RADIUS_M = 0.34f

/**
 * 地面回舱光圈（2026-12-11）：与回舱触发半径同口径，外沿 0.60 m。
 *
 * 画在接引光柱落点的地面上，玩家"回到飞船后面的光圈内"才出现回舱弹窗。
 * 内沿 0.50 m ⇒ 10 cm 宽带，远看是一条圈，不是一块实心圆盘。
 */
private const val BOARDING_RING_INNER_RADIUS_M = 0.50f
private const val BOARDING_RING_OUTER_RADIUS_M = 0.60f

/** 地面光圈离地高度（米）：5 mm 防 z-fighting，肉眼看不出来。 */
private const val BOARDING_RING_LIFT_M = 0.005f

/** 接引光柱与出舱口光环的浅蓝色（加法混合下不参与 alpha，强度写在 RGB）。 */
private val PILLAR_COLOR: Color4 = Color4(0.55f, 0.78f, 1.0f, 1f)

/**
 * 地面回舱光圈的基色：比光柱稍暗（约 0.78×），免得贴地的加法叠加把地形照亮一条白边。
 *
 * 不跟 [setBeaconIntensity] 变暗 —— 玩家走进圈里时正是最该看清它的时刻。
 */
private val BOARDING_RING_COLOR: Color4 = Color4(0.43f, 0.61f, 0.78f, 1f)

/**
 * 光柱加法强度的最小写入间隔。
 *
 * 低于 2% 的变化在加法混合下肉眼不可辨（浅蓝基色乘 0.98 ≈ 差 1/255），
 * 每帧都写材质纯属浪费；2% 也保证 0.45 m → 1.20 m 这段过渡有约 50 级台阶。
 */
private const val BEACON_INTENSITY_STEP: Float = 0.02f

/**
 * **飞船整机**在地表场景里的适配层：加载、接地摆放、起落架动画、接引光柱、出舱口光环。
 *
 * ## 实体结构（缩放隔离）
 *
 * ```
 * root（容器：位置 = 飞船原点、绕 +Y 偏航、缩放恒 1）
 * ├── hull（GLB 整机：缩放 = ShipLandingGear.DISPLAY_SCALE）
 * ├── pillar×3（接引光柱：世界米，不受整机缩放影响）
 * ├── ring×3（出舱口光环：世界米位置，XZ 缩放跟随整机）
 * └── boardingRing（地面回舱光圈：世界米位置，贴在接引光柱落点地面）
 * ```
 *
 * 为什么分两层：整机要放大（负责人 2026-11-24），而光柱的长度是**世界米**
 * （从出舱口打到地形接触面）。若光柱挂在被缩放过的整机下，它的 Y 缩放会被再乘一次
 * 缩放因子，长度就错了。容器恒 `scale = 1` 把这两件事分开。
 *
 * ## 它只在 `ON_SURFACE` / `BOARDING` 出现
 *
 * 舱内是玩家自己的真实房间（`StageStyle.Mixed`），**飞船外形与光柱一律不画**。
 * 显隐不是各处 `if`，而是由 [applyContent] 按 `EgressSceneContent`
 * （[com.spacetraveler.egress.EgressScenePolicy] 的产物）一次性写入 ——
 * 这条是"房间驾驶舱是异空间舱室"在渲染上的唯一执行点。
 *
 * ## 高度：与驾驶舱 5 m **没有关系**
 *
 * 摆放只吃 [ShipPose.originHeightM]（由地形接触面 + 最低接地点算出），
 * 本类**不读** `SurfaceContact.LANDING_HOVER_ALTITUDE_M`。
 * 一旦这里出现 `5.0f` 或"减起落架"，就是旧口径回潮（`design/egress.md` §1.2）。
 *
 * ## 资源所有权
 *
 * - 整机实体（含骨骼 / 贴图 / 材质）由 `Entity.loadSuspend` 建，[close] 时 `destroy()`；
 * - 光柱 / 出舱口光环 / 地面回舱光圈的 `MeshResource` / `UnlitMaterial` 是本类自建，必须单独 `close()`（BUG-0091 的顺序：
 *   先摘实体、再关资源）；
 * - 动画资源**属于实体**，不能在这里 `close()`，否则实体销毁时会二次释放。
 */
class SurfaceShipRig private constructor(
    /** 容器实体：位置 / 偏航的**唯一写者**，缩放恒 1（子实体的坐标因此都是世界米）。 */
    private val root: Entity,
    /** 整机实体（GLB 根）：只写缩放，不写位置 / 旋转（由 [root] 承载）。 */
    private val hull: Entity,
    private val pillarMesh: MeshResource,
    private val pillarMaterial: UnlitMaterial,
    private val ringMesh: MeshResource,
    private val ringMaterial: UnlitMaterial,
    private val pillars: Map<Int, ModelEntity>,
    private val rings: Map<Int, ModelEntity>,
    /** 地面回舱光圈（2026-12-11）：挂在 [root] 下，位置 = 接引光柱落点的地面。 */
    private val boardingRing: ModelEntity,
    private val boardingRingMesh: MeshResource,
    private val boardingRingMaterial: UnlitMaterial,
    private val skeletonRoots: List<Entity>,
    private val deployAnimation: AnimationResource?,
) {

    /** 当前飞船原点（米，Stage 坐标）；读数给调试回执用。 */
    var originM: Vector3 = Vector3.ZERO
        private set

    /** 当前整机显示缩放（无单位）；[place] 写入，默认 [ShipLandingGear.DISPLAY_SCALE]。 */
    var displayScale: Float = ShipLandingGear.DISPLAY_SCALE.toFloat()
        private set

    /** 起落架展开是否已经播过（每份加载只播一次；重播要显式 [playDeployOnce]）。 */
    var deployPlayed: Boolean = false
        private set

    /**
     * 起落架动画是否已经**冻结在末帧**（`true` = 不再推进，也不会再回绕）。
     *
     * 平台播完会从头再来（实测：展开一次后无限循环），所以"播完停住"必须由本类
     * 按累计时间在 [update] 里主动钉住，见 [freezeDeployAtEnd]。
     */
    var deployFrozen: Boolean = false
        private set

    /** 起落架动画已累计推进的秒数（只由 [update] 写；用于到点冻结）。 */
    private var deployElapsedS: Float = 0f

    /** 最近一次播放控制器（调试回执读时长 / 进度；完成事件由平台发）。 */
    var deployController: AnimationPlaybackController? = null
        private set

    /**
     * 跨度算不出来（出舱口贴地 / 地形高于出舱口）的槽位。
     *
     * 这些槽位的光柱即使"被点亮"也不能画：长度为 0 的圆柱是退化几何。
     * 用集合记录而不是直接隐藏实体，是因为可见性由 [applyContent] 一次写入，
     * 在这里写会被下一次策略刷新覆盖。
     */
    private val pillarWithoutSpan = mutableSetOf<Int>()

    /**
     * 当前已写进材质的加法强度（0…1）。
     *
     * 光柱与光环是**加法混合**：强度写在基色 RGB 上（alpha 不参与）。
     * 缓存它是为了只在跨过 [{@link BEACON_INTENSITY_STEP}] 时才调 `setBaseColor`，
     * 否则每帧一次材质写入会在 72 Hz 下变成无意义的开销。
     */
    private var beaconIntensity: Float = 1f

    /**
     * 按相机到光柱轴心的水平距离调光柱 / 光环的加法强度。
     *
     * 为什么需要它：出舱后玩家**就站在光柱轴心上**（光柱落点 = 钉在脚下的锚点）。
     * 加法圆柱 + 不剔除背面 ⇒ 相机在柱内时整屏被加亮成浅蓝白（实测均值 184.84，
     * 关掉飞船同帧 69.40），地形与天空全部看不见。见 [LightPillar.beaconIntensity]。
     *
     * 强度按**基色 RGB 缩放**而不是 `setOpacity`：加法混合下 alpha 不参与合成，
     * 只有 RGB 会加到画面上。
     *
     * @param factor 0 = 完全不画（站在柱内），1 = 原色（远看）
     */
    fun setBeaconIntensity(factor: Float) {
        val clamped = if (factor.isFinite()) factor.coerceIn(0f, 1f) else 1f
        if (kotlin.math.abs(clamped - beaconIntensity) < BEACON_INTENSITY_STEP) return
        beaconIntensity = clamped
        val scaled =
            Color4(
                PILLAR_COLOR.red * clamped,
                PILLAR_COLOR.green * clamped,
                PILLAR_COLOR.blue * clamped,
                1f,
            )
        runCatching { pillarMaterial.setBaseColor(scaled) }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱强度写入失败 -> ${it.message}") }
        runCatching { ringMaterial.setBaseColor(scaled) }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 光环强度写入失败 -> ${it.message}") }
    }

    /**
     * 按 [EgressSceneContent] 一次性写入整机 / 光柱 / 光环的可见性。
     *
     * 光柱点亮槽位由 `EgressScenePolicy.litPillarSlots(playerCount)` 给出（单机 `[1]`）；
     * 这里不再判断人数，避免出现第二个"谁该亮"的口径。
     *
     * @param content 场景内容白名单（`shipHull` 为 `false` 时整机连同光柱 / 光环一起隐藏）
     * @param litSlots 需要点亮的出舱口槽位（0 / 1 / 2）
     */
    fun applyContent(content: EgressSceneContent, litSlots: List<Int>) {
        val hullVisible = content.shipHull
        setSubtreeVisible(root, hullVisible)
        val litSet = litSlots.toSet()
        for ((slot, pillar) in pillars) {
            // 只有整机可见 + 该槽位被点亮 + 跨度有效才画：舱内与未点亮的槽位一律隐藏
            setEntityVisible(pillar, hullVisible && slot in litSet && slot !in pillarWithoutSpan)
        }
        for ((slot, ring) in rings) {
            // 光环跟着光柱走：单机只亮中间那圈，另外两个位置留空（联机才点亮）
            setEntityVisible(ring, hullVisible && slot in litSet)
        }
        // 地面回舱光圈只在"刚从这里出舱"的那个槽位上画：与回舱触发半径同口径
        setEntityVisible(
            boardingRing,
            hullVisible && HatchAnchors.middle.slot in litSet,
        )
        if (hullVisible) {
            Log.i(
                TAG_SURFACE_SHIP,
                "EGRESS: 飞船整机可见 原点=$originM 缩放=$displayScale " +
                    "光柱槽位=${litSet - pillarWithoutSpan} 起落架动画=$deployPlayed 冻结末帧=$deployFrozen",
            )
        }
    }

    /**
     * 把飞船摆到地面上，并同步重算三根光柱的跨度。
     *
     * 摆放口径：`position.y = ShipPose.originHeightM`（**最低接地点贴地形**，`design/egress.md` §1.4）。
     * `pitch` / `roll` 本轮恒 0；偏航用 [yawQuaternion] 写进四元数。
     *
     * @param pose 由 [com.spacetraveler.egress.ShipLandingPose.of] 得到（只吃地形接触面高度）
     * @param worldXZ 飞船原点在 Stage 水平面上的位置（米）
     * @param terrainContactHeightAt 给定落点时该处的地形接触面高度（米）；由调用方接高度场
     * @param landingShiftM 光柱落点相对出舱口的**机尾向外移量**（米，0 = 不移动）。
     *   机腹净空不足时由 `EgressPlacement.hatchLandingShift` 给出：人站在光柱里要站得直，
     *   光柱就必须和落点一起挪到机尾外侧（`design/egress.md` §2.3）。光环不挪 —— 它贴在机背的圈上。
     */
    fun place(
        pose: ShipPose,
        worldXZ: HorizontalPoint,
        terrainContactHeightAt: (HorizontalPoint) -> Double,
        landingShiftM: Double = 0.0,
        scale: Double = ShipLandingGear.DISPLAY_SCALE,
    ) {
        displayScale = scale.toFloat()
        originM = Vector3(worldXZ.xM.toFloat(), pose.originHeightM.toFloat(), worldXZ.zM.toFloat())
        root.components[TransformComponent::class.java]?.apply {
            setPosition(originM)
            setQuaternion(yawQuaternion(pose.yawRadians))
            // 容器缩放恒 1：光柱 / 光环的坐标都是世界米（整机缩放写在 hull 上）
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        transformOf(hull)?.setScaleVector(
            Vector3(displayScale, displayScale, displayScale),
        )
        for ((slot, pillar) in pillars) {
            val anchor = HatchAnchors.forSlot(slot).scaledBy(scale)
            val beamAnchor =
                if (landingShiftM == 0.0) {
                    anchor
                } else {
                    anchor.copy(zM = anchor.zM + landingShiftM)
                }
            updatePillar(pillar, beamAnchor, pose, worldXZ, terrainContactHeightAt)
        }
        for ((slot, ring) in rings) {
            val anchor = HatchAnchors.forSlot(slot).scaledBy(scale)
            // 光环贴在机背蓝圈上：位置跟着整机放大，自身半径也要同比放大（否则描不上圈）
            transformOf(ring)?.apply {
                setPosition(
                    Vector3(anchor.xM.toFloat(), anchor.yM.toFloat(), anchor.zM.toFloat()),
                )
                setScaleVector(Vector3(displayScale, 1f, displayScale))
            }
        }
        placeBoardingRing(pose, worldXZ, terrainContactHeightAt, scale, landingShiftM)
    }

    /**
     * 把地面回舱光圈摆到**接引光柱落点**的地面上（与回舱弹窗同一个触发中心）。
     *
     * 光圈是 [root] 的子实体，所以位置用飞船局部坐标写：XZ = 中间出舱口锚点
     * （含机尾外移量），Y = 落点地形接触面 − 飞船原点高度。
     *
     * 为什么不跟着 [setBeaconIntensity] 变暗：玩家站在光圈里时相机水平距离约 0.6 m，
     * 按光柱的强度曲线会掉到 0.3 左右；而这条圈是"这里能回舱"的唯一地面标记，
     * 越靠近越该看得清，所以它用固定基色。
     */
    private fun placeBoardingRing(
        pose: ShipPose,
        worldXZ: HorizontalPoint,
        terrainContactHeightAt: (HorizontalPoint) -> Double,
        scale: Double,
        landingShiftM: Double,
    ) {
        val anchor = HatchAnchors.middle.scaledBy(scale).let {
            if (landingShiftM == 0.0) it else it.copy(zM = it.zM + landingShiftM)
        }
        val landing = EgressPlacement.landingPoint(anchor, worldXZ, pose.yawRadians)
        val bottomWorldYM = terrainContactHeightAt(landing)
        val localY = bottomWorldYM - pose.originHeightM + BOARDING_RING_LIFT_M
        transformOf(boardingRing)?.apply {
            setPosition(Vector3(anchor.xM.toFloat(), localY.toFloat(), anchor.zM.toFloat()))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
    }

    /**
     * 播一次 `LandingGear_Deploy`（起落架放下）。
     *
     * 为什么是 `Deploy` 而不是反向播 `Retract`：资产里三段动画都有，
     * 反向播会得到一条中间姿态错误的曲线（`design/egress.md` §1.3 的"不要做"）。
     *
     * 骨架根 / 动画资源都缺失时返回 `false` 并打日志：降级为**静态放下姿态**
     * （绑定姿态本身就是放下的，见 §1.4），画面仍是"船停在地上"，只是腿不动。
     *
     * @return `true` = 已发起播放；`false` = 没有可播的资源（已降级）
     */
    fun playDeployOnce(): Boolean {
        val resource = deployAnimation
        if (resource == null) {
            Log.w(
                TAG_SURFACE_SHIP,
                "EGRESS: 未找到 $DEPLOY_ANIMATION_NAME（降级为静态放下姿态）" +
                    " 骨架根=${skeletonRoots.size} 资源=${root.getAnimationResources().size}",
            )
            return false
        }
        if (deployPlayed) return true
        val target = skeletonRoots.firstOrNull() ?: root
        deployController =
            runCatching { target.playAnimation(resource) }
                .onFailure {
                    Log.w(TAG_SURFACE_SHIP, "EGRESS: $DEPLOY_ANIMATION_NAME 播放失败（降级为静态姿态）-> ${it.message}")
                }
                .getOrNull()
        deployPlayed = deployController != null
        deployElapsedS = 0f
        deployFrozen = false
        deployController?.let { controller ->
            Log.i(
                TAG_SURFACE_SHIP,
                String.format(
                    java.util.Locale.US,
                    "EGRESS: 起落架展开播放 anim=%s 时长=%.2fs 骨架根=%d",
                    DEPLOY_ANIMATION_NAME,
                    controller.getDuration(),
                    skeletonRoots.size,
                ),
            )
        }
        return deployPlayed
    }

    /**
     * 每帧推进起落架动画，并在播完后把它**钉在末帧**。
     *
     * ## 为什么要自己钉
     *
     * 平台的 `playAnimation` 播完会从头再来（2026-11-24 实测：起落架展开后无限循环），
     * 而这段动画是**一次性动作**（放下起落架，`docs/resources/starship_v1_rigged/README.md`
     * "收起 / 展开是一次性的"）。所以到点后主动 `setTime(末帧)` + `pause()`：
     * 姿态停在"三条腿支好"的那一帧，不再回绕。
     *
     * ## 为什么按累计时间而不是读 `isComplete()`
     *
     * 循环播放时 `isComplete()` 永远不为真（状态被回绕清掉），只能自己数。
     * 累计时间只由本函数写、只增不减；`pause` 之后若平台仍推进（或外部再播一次），
     * 用 [DEPLOY_END_TOLERANCE_S] 判据重钉一次，做到自愈。
     *
     * @param deltaSeconds 距上一帧的秒数（≤ 0 或非有限值时只做自愈检查，不累计）
     */
    fun update(deltaSeconds: Float) {
        val controller = deployController ?: return
        // 控制器可能随实体销毁而失效：所有读取都包在 runCatching 里，
        // 拿不到时长（0 / 抛异常）就当成"没有动画在跑"，不影响其它模块。
        val durationS = runCatching { controller.getDuration() }.getOrDefault(0f)
        if (!durationS.isFinite() || durationS <= 0f) return
        val endTimeS = (durationS - DEPLOY_END_MARGIN_S).coerceAtLeast(0f)
        if (deployFrozen) {
            // 自愈：平台若在暂停后又推进了时间，把它拨回末帧（只在真的偏了才写）
            val timeS = runCatching { controller.getTime() }.getOrNull() ?: return
            val stillPlaying = runCatching { controller.isPlaying() }.getOrDefault(false)
            if (stillPlaying && kotlin.math.abs(timeS - endTimeS) > DEPLOY_END_TOLERANCE_S) {
                runCatching { controller.setTime(endTimeS) }
            }
            return
        }
        if (deltaSeconds.isFinite() && deltaSeconds > 0f) {
            deployElapsedS += deltaSeconds
        }
        if (deployElapsedS + DEPLOY_END_MARGIN_S < durationS) return
        freezeDeployAtEnd(controller, endTimeS, durationS)
    }

    /**
     * 把起落架动画冻结在末帧（只做一次）。
     *
     * 顺序是**先定位、再暂停**：`setTime` 写姿态，`pause` 只停止推进 —— 反过来
     * 先暂停再定位在部分实现里会被当成"暂停时忽略写入"。
     *
     * 失败（控制器已在别处被停掉）时只打日志并把 [deployFrozen] 置真：
     * 起落架停住是靠 `pause`，停不住也不该让整机跟着出问题。
     *
     * @param controller 播放控制器（刚播完的那一段）
     * @param endTimeS 末帧时刻（秒，已减去 [DEPLOY_END_MARGIN_S]）
     * @param durationS 动画总时长（秒，只用于日志）
     */
    private fun freezeDeployAtEnd(
        controller: AnimationPlaybackController,
        endTimeS: Float,
        durationS: Float,
    ) {
        runCatching {
            controller.setTime(endTimeS)
            controller.pause()
        }.onFailure {
            Log.w(TAG_SURFACE_SHIP, "EGRESS: 起落架末帧冻结失败（停不住也不会回绕）-> ${it.message}")
        }
        deployFrozen = true
        Log.i(
            TAG_SURFACE_SHIP,
            String.format(
                java.util.Locale.US,
                "EGRESS: 起落架展开已冻结在末帧 t=%.2fs / 总长=%.2fs（不再循环）",
                endTimeS,
                durationS,
            ),
        )
    }

    /**
     * 整机（含光柱 / 光环）显隐，**只给调试取证用**。
     *
     * `emulator-screenshot` §3 的纪律：要判断"某一片白/黑是谁画的"，只能逐层关掉做 A/B。
     * 产品路径不调它（产品里飞船一直在）。
     *
     * @param visible `false` 时连同子节点一起隐藏
     */
    fun setVisible(visible: Boolean) {
        setSubtreeVisible(root, visible)
    }

    /**
     * 释放实体与自建资源。
     *
     * 顺序按 BUG-0091：先停动画、销毁实体（连同子树），再关网格 / 材质。
     * 动画资源不在这里关（属于实体）。
     */
    fun close() {
        // 骨骼根上的控制器不一定挂在容器上：两处都停，避免解析到已销毁实体
        runCatching { skeletonRoots.forEach { it.stopAllAnimations() } }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 停骨骼动画失败 -> ${it.message}") }
        runCatching { root.stopAllAnimations() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 停动画失败 -> ${it.message}") }
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 飞船实体释放失败 -> ${it.message}") }
        runCatching { pillarMaterial.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱材质释放失败 -> ${it.message}") }
        runCatching { pillarMesh.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱网格释放失败 -> ${it.message}") }
        runCatching { ringMaterial.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 出舱口光环材质释放失败 -> ${it.message}") }
        runCatching { ringMesh.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 出舱口光环网格释放失败 -> ${it.message}") }
        runCatching { boardingRingMaterial.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 地面光圈材质释放失败 -> ${it.message}") }
        runCatching { boardingRingMesh.close() }
            .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 地面光圈网格释放失败 -> ${it.message}") }
    }

    /**
     * 重算一根光柱的位置、长度与可见性。
     *
     * 光柱挂在**容器**（未缩放）下，所以这里的坐标都是**世界米**：
     * [anchor] 必须已经乘过显示缩放（[HatchAnchor.scaledBy]），方向就是容器本地 +Y。
     * 圆柱网格是**单位高度**（1 m，几何中心在原点），所以长度写进 Y 缩放。
     *
     * @param anchor 出舱口锚点（世界米，以飞船原点为基准）
     */
    private fun updatePillar(
        pillar: ModelEntity,
        anchor: HatchAnchor,
        pose: ShipPose,
        worldXZ: HorizontalPoint,
        terrainContactHeightAt: (HorizontalPoint) -> Double,
    ) {
        val landing = EgressPlacement.landingPoint(anchor, worldXZ, pose.yawRadians)
        val bottomWorldYM = terrainContactHeightAt(landing)
        val span = LightPillar.span(
            hatchLocalYM = anchor.yM,
            shipOriginWorldYM = pose.originHeightM,
            bottomWorldYM = bottomWorldYM,
        )
        val transform = pillar.components[TransformComponent::class.java]
        if (span == null) {
            // 极端地形（出舱口贴地 / 地形高于出舱口）：记下来，由 applyContent 统一隐藏；
            // 缩放保持最小正值，避免 0 缩放的退化矩阵
            pillarWithoutSpan.add(anchor.slot)
            transform?.setScaleVector(Vector3(1f, LightPillar.MIN_VISIBLE_LENGTH_M.toFloat(), 1f))
            Log.w(TAG_SURFACE_SHIP, "EGRESS: 光柱槽位=${anchor.slot} 长度不足，已隐藏（落点地形=$bottomWorldYM）")
            return
        }
        pillarWithoutSpan.remove(anchor.slot)
        transform?.apply {
            setPosition(Vector3(anchor.xM.toFloat(), span.centerLocalYM.toFloat(), anchor.zM.toFloat()))
            setScaleVector(Vector3(1f, span.lengthM.toFloat(), 1f))
        }
    }

    companion object {

        /**
         * 加载整机并挂进场景（**初始不可见**）。
         *
         * `Entity.loadSuspend` 是平台提供的异步加载路径（3 张 2048² 贴图 + 9.3 k 顶点，
         * 同步加载足以卡住一帧，ADR-0014 §2.7）；调用方放在主线程协程里即可。
         *
         * 失败返回 `null` 并打日志：地表世界照常可走，只是看不到船（降级而不是崩）。
         *
         * @param content 地表世界的场景内容容器（与地形同一个根）
         */
        suspend fun load(content: SpatialViewContent): SurfaceShipRig? {
            val hull =
                runCatching { Entity.loadSuspend(SHIP_ASSET) }
                    .onFailure {
                        Log.w(TAG_SURFACE_SHIP, "EGRESS: 飞船整机加载失败（本场景不显示飞船）-> ${it.message}")
                    }
                    .getOrNull()
                    ?: return null
            return runCatching { build(content, hull) }
                .onFailure {
                    Log.w(TAG_SURFACE_SHIP, "EGRESS: 飞船整机装配失败（本场景不显示飞船）-> ${it.message}")
                    runCatching { hull.destroy() }
                }
                .getOrNull()
        }

        /**
         * 把已加载的整机装配成 rig：建容器、找出骨骼根与 Deploy 动画、建光柱 / 光环、挂进场景。
         *
         * 装配失败时调用方负责销毁 [hull]（[load] 已经处理）。
         *
         * @param content 场景内容容器
         * @param hull `Entity.loadSuspend` 加载出来的整机实体（会成为容器的子实体）
         */
        private fun build(content: SpatialViewContent, hull: Entity): SurfaceShipRig {
            hull.setName("SurfaceShipHull")
            // 容器承载位置 / 偏航：整机缩放写在 hull 上，光柱与光环挂在容器下用世界米
            val root = Entity().apply { setName("SurfaceShip") }
            root.addChild(hull)
            // 进场景前先隐藏：策略层在 ON_SURFACE 之前不允许看见任何船体
            setSubtreeVisible(root, false)

            val pillarMesh = MeshResource.createCylinder(PILLAR_HEIGHT_M, LightPillar.RADIUS_M.toFloat())
            val pillarMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(PILLAR_COLOR)
                    // 加法光柱从任何角度看都该有：不剔除，避免绕船走一圈时光柱消失
                    setCullingMode(MaterialCullingMode.NONE)
                    // 不写深度：光柱不该挡住地形 / 星点（与星尘同一口径）
                    setDepthWrite(false)
                    setDepthTest(true)
                    // 平台默认开映射会把浅蓝压暗（KB C56）
                    setApplyToneMapping(false)
                }

            val pillars = LinkedHashMap<Int, ModelEntity>()
            for (anchor in HatchAnchors.all) {
                val pillar = ModelEntity(mesh = pillarMesh, material = pillarMaterial).apply {
                    setName("SurfaceShipPillar${anchor.slot}")
                    transformOf(this)?.apply {
                        // 初始位置按模型米写，真正位置由 [place] 按显示缩放写一次
                        setPosition(Vector3(anchor.xM.toFloat(), anchor.yM.toFloat(), anchor.zM.toFloat()))
                        setScaleVector(Vector3(1f, 0f, 1f))
                    }
                }
                setEntityVisible(pillar, false)
                root.addChild(pillar)
                pillars[anchor.slot] = pillar
            }

            val ringMesh =
                MeshResource.createWithMeshModel(
                    ringMeshModel(HATCH_RING_INNER_RADIUS_M, HATCH_RING_OUTER_RADIUS_M),
                    ringBoundingBox(HATCH_RING_OUTER_RADIUS_M),
                    "HatchRing",
                )
            val ringMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(PILLAR_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val rings = LinkedHashMap<Int, ModelEntity>()
            for (anchor in HatchAnchors.all) {
                val ring = ModelEntity(mesh = ringMesh, material = ringMaterial).apply {
                    setName("SurfaceShipHatchRing${anchor.slot}")
                    transformOf(this)?.setPosition(
                        Vector3(anchor.xM.toFloat(), anchor.yM.toFloat(), anchor.zM.toFloat()),
                    )
                }
                setEntityVisible(ring, false)
                root.addChild(ring)
                rings[anchor.slot] = ring
            }

            // 地面回舱光圈：位置由 [place] 写到接引光柱落点；初始隐藏（ON_SURFACE 之前不可见）
            val boardingRingMesh =
                MeshResource.createWithMeshModel(
                    ringMeshModel(BOARDING_RING_INNER_RADIUS_M, BOARDING_RING_OUTER_RADIUS_M),
                    ringBoundingBox(BOARDING_RING_OUTER_RADIUS_M),
                    "BoardingRing",
                )
            val boardingRingMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(BOARDING_RING_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                }
            val boardingRing =
                ModelEntity(mesh = boardingRingMesh, material = boardingRingMaterial).apply {
                    setName("SurfaceShipBoardingRing")
                    transformOf(this)?.setPosition(
                        Vector3(
                            HatchAnchors.middle.xM.toFloat(),
                            HatchAnchors.middle.yM.toFloat(),
                            HatchAnchors.middle.zM.toFloat(),
                        ),
                    )
                }
            setEntityVisible(boardingRing, false)
            root.addChild(boardingRing)

            content.addEntity(root)

            val skeletonRoots = runCatching { hull.findSkeletonRootEntity(true).toList() }
                .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 骨骼根查找失败 -> ${it.message}") }
                .getOrDefault(emptyList())
            val deployAnimation = findAnimationByName(skeletonRoots, hull)
            if (!HatchAnchors.VISUALLY_CALIBRATED) {
                Log.i(TAG_SURFACE_SHIP, "EGRESS: 出舱口锚点为临时几何值（未视觉校准），光柱位置仅作参考")
            }
            val animationNames =
                runCatching { hull.getAnimationResources().map { it.getName() } }
                    .getOrDefault(emptyList())
            Log.i(
                TAG_SURFACE_SHIP,
                "EGRESS: 飞船整机已加载 骨架根=${skeletonRoots.size} 动画=$animationNames 光柱=3 光环=3 " +
                    "地面光圈=1 显示缩放=${ShipLandingGear.DISPLAY_SCALE}",
            )
            return SurfaceShipRig(
                root = root,
                hull = hull,
                pillarMesh = pillarMesh,
                pillarMaterial = pillarMaterial,
                ringMesh = ringMesh,
                ringMaterial = ringMaterial,
                pillars = pillars,
                rings = rings,
                boardingRing = boardingRing,
                boardingRingMesh = boardingRingMesh,
                boardingRingMaterial = boardingRingMaterial,
                skeletonRoots = skeletonRoots,
                deployAnimation = deployAnimation,
            )
        }

        /**
         * 在骨骼根上按名字找 Deploy 动画。
         *
         * 骨骼根优先：平台文档明确"骨骼根才是 Skin 动画的播放入口"；
         * 找不到骨骼根时退回整机实体的资源（单网格资产常见），仍然按名字匹配。
         *
         * @param skeletonRoots 找到的骨骼根（可能为空）
         * @param hull 整机实体（骨骼根为空时的兜底来源）
         */
        private fun findAnimationByName(skeletonRoots: List<Entity>, hull: Entity): AnimationResource? {
            val resources = skeletonRoots.flatMap { it.getAnimationResources().toList() }
                .ifEmpty { hull.getAnimationResources().toList() }
            return resources.firstOrNull { it.getName() == DEPLOY_ANIMATION_NAME }
        }

        /** 与 [SurfaceShipRig] 里圆柱网格一致：单位高度，Y 缩放即长度（米）。 */
        private const val PILLAR_HEIGHT_M = 1f
    }
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 绕 +Y 的偏航四元数（弧度）。SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half)).normalize()
}

/** 单实体显隐（`ModelComponent` 不在根上时是空操作，见 [setSubtreeVisible]）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        .onFailure { Log.w(TAG_SURFACE_SHIP, "EGRESS: 可见性写入失败 -> ${it.message}") }
}

/**
 * 整棵子树显隐。
 *
 * glTF 的根节点**不一定**带 `ModelComponent`（网格常在子节点上），
 * 只写根的 `isVisible` 在部分资产上等于什么都没做（与 `navsphere/adapter` 同一条结论）。
 * 深度很小（整机 9 个节点 + 3 根光柱 + 3 圈光环），只在可见性翻转时走。
 */
private fun setSubtreeVisible(root: Entity, visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        setEntityVisible(current, visible)
        for (child in current.getChildren()) {
            pending.addLast(child)
        }
    }
}

/**
 * 圆环的几何：XZ 平面上的**圆环**（内 / 外两根圆，法线 +Y）。
 *
 * 为什么自己建而不是用 `createCylinder`：圆柱是实心盘，套在出舱口上会盖住贴图里的蓝圈，
 * 玩家就看不到"光柱是从哪个口出来的"。圆环只有一个薄圈，正好描出那个圆。
 * 出舱口光环与地面回舱光圈共用这套几何，半径由调用方给。
 *
 * @param innerRadiusM 内圈半径（米，恒 > 0）
 * @param outerRadiusM 外圈半径（米，必须大于内圈）
 */
private fun ringMeshModel(innerRadiusM: Float, outerRadiusM: Float): MeshModel {
    val segments = 48
    val positions = ArrayList<Vector3>((segments + 1) * 2)
    val normals = ArrayList<Vector3>((segments + 1) * 2)
    val colors = ArrayList<Color4>((segments + 1) * 2)
    for (index in 0..segments) {
        val angle = Math.PI * 2.0 * index / segments
        val cos = kotlin.math.cos(angle).toFloat()
        val sin = kotlin.math.sin(angle).toFloat()
        positions.add(Vector3(cos * innerRadiusM, 0f, sin * innerRadiusM))
        positions.add(Vector3(cos * outerRadiusM, 0f, sin * outerRadiusM))
        normals.add(Vector3.UP)
        normals.add(Vector3.UP)
        colors.add(Color4.WHITE)
        colors.add(Color4.WHITE)
    }
    val indices = ArrayList<Int>(segments * 6)
    for (index in 0 until segments) {
        val innerA = index * 2
        val outerA = innerA + 1
        val innerB = innerA + 2
        val outerB = innerA + 3
        // 两个三角形（顺/逆序都关剔除，绕向不影响可见性）
        indices.add(innerA)
        indices.add(outerA)
        indices.add(outerB)
        indices.add(innerA)
        indices.add(outerB)
        indices.add(innerB)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/** 圆环包围盒（本地坐标）：覆盖外圈，Y 给 1 cm 余量方便剔除判定。 */
private fun ringBoundingBox(outerRadiusM: Float): BoundingBox {
    val half = outerRadiusM * 1.1f
    return BoundingBox(Vector3.ZERO, Vector3(half, 0.01f, half))
}
