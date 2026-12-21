package com.spacetraveler.portal.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.portal.PortalBackgroundMode
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color3
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.portal.DoorFaceSide
import com.spacetraveler.portal.DoorPose
import com.spacetraveler.portal.PairedPortalModel
import com.spacetraveler.portal.PortalLoadingCurtain
import com.spacetraveler.universe.adapter.probePortalMaterial
import kotlin.math.cos
import kotlin.math.sin

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_PORTAL_DOOR = "SpaceTraveler"

/** 门框 GLB 在 APK assets 里的路径（来源 / 许可 / 尺寸见 `app/src/main/assets/portal/SOURCE.md`）。 */
private const val PORTAL_FRAME_ASSET = "asset://portal/portal_frame_slim_v1.glb"

/**
 * 窗面（洞）在门框局部坐标里的 Z（米）。
 *
 * `0.3 m` 厚的门框取中截面：这一层既没有侧梁遮挡，也不与门框任何一面共面。
 */
private const val PANE_LOCAL_Z_M = 0.0f

/**
 * 遮罩板在门框局部坐标里的 Z（米）：`−0.02` = 朝**正面**（`A1` / `B2` 侧）偏 2 cm。
 *
 * 局部 `−Z` 是门的正面（`PairedPortalModel.DoorPose.frontDirection` 的同一约定），
 * 遮罩必须站在正面这一侧才能"从远处看时先挡住洞"，
 * 偏 2 cm 是为了不与窗面共面（共面会逐帧闪，`EgressPortalRig` 的三层贴地同一个原因）。
 */
private const val MASK_LOCAL_Z_M = -PairedPortalModel.MASK_OFFSET_FROM_PANE_M.toFloat()

/**
 * 紫色光幕在门框局部坐标里的 Z（米）：`−0.01` = 在窗面（`0`）与遮罩板（`−0.02`）之间。
 *
 * 三层顺序（从正面看，由远到近）：遮罩板 → 光幕 → 窗面。光幕必须在窗面**前面**
 * 才盖得住洞，又必须在遮罩板**后面**，这样 R11 的远距磨砂板仍然是最外层。
 */
private const val CURTAIN_LOCAL_Z_M = -0.010f

/** 遮罩板基色（线性 RGB）：中性灰，`opacity = 0` 时完全看不见，只作为 P5 的载体。 */
private val MASK_BASE_COLOR: Color4 = Color4(0.38f, 0.39f, 0.42f, 1f)

/**
 * 光幕低于这个不透明度就整块隐藏：`0.02`。
 *
 * 依据：淡出曲线是线性的，最后一段是 `0.86 → 0`；不隐藏的话实体一直挂着一个
 * `opacity ≈ 0.001` 的透明四边形，每个门每帧多一次绘制，且"是否还在加载"的
 * 显隐日志永远停在"可见"。
 */
private const val CURTAIN_MIN_VISIBLE_OPACITY: Float = 0.02f

/**
 * **一扇立式矩形门**：门框（GLB）+ 窗面（洞）+ 遮罩板。
 *
 * ## 三件东西为什么必须分开
 *
 * | 件 | 做法 | 为什么 |
 * | --- | --- | --- |
 * | 门框 | 直接加载 `portal_frame_slim_v1.glb` | 资产已按净开口 `1.190 × 1.911 m` 做好，重画会漂移 |
 * | 窗面 | 与净开口同形的独立四边形 + `PortalComponent` | Portal 是否吃材质 `opacity` **未验证**，遮罩不能赌在它身上 |
 * | 遮罩板 | 比净开口大 `4 cm` 的四边形，透明 `UnlitMaterial` | 遮罩只需要透明度（P5 用 `setMaskOpacity`） |
 * | 光幕 | 同尺寸四边形，紫色 `UnlitMaterial` | R10：窗内内容还没装配好时盖住洞口，就绪后淡出 |
 *
 * ## 分侧呈现（`A2-1`，2026-11-30 拍板）
 *
 * 眼在**正面**（舱内 `A1` / 舱外 `B2`）⇒ `PortalComponent.enable = true` + 窗面用 Portal 材质；
 * 眼在**背面**（舱内 `B1` / 舱外 `A2`）⇒ `enable = false` + 窗面换成**完全不画**的材质。
 *
 * 两条硬约束（方案 §7.2.1）：
 * 1. 关 Portal **必须**同时换窗面呈现 —— 只 `enable = false` 会留下 `PortalMaterial` 黑底（BUG-0024）；
 * 2. **隐藏实体不是手段** —— 隐藏挡不住 Portal，必须先 `enable = false`。
 *
 * ## 生命周期
 *
 * [load] 是唯一入口（GLB 要异步加载）；[close] 释放实体、网格与材质。
 * 材质一律 `toGlobal()`：本 rig 会在"Portal 材质 / 全透明材质"之间反复换，
 * 非 global 的材质被换下时会被平台回收，再写回去会直接报 `closed`（BUG-0025）。
 */
class PortalDoorRig private constructor(
    /** 门框容器：位置 / 偏航写它，子实体一律用门框局部米。 */
    private val root: Entity,
    /** GLB 门框实体；加载失败时为 `null`（只有窗面与遮罩，日志会写明降级）。 */
    private val frame: Entity?,
    /** 窗面（洞）实体。 */
    private val pane: Entity,
    /** 窗面在正面侧用的材质（`PortalMaterial`，拿不到时是洋红兜底）。 */
    private val panePortalMaterial: Material,
    /** 窗面在背面侧用的材质（全透明：不写深度、不剔除）。 */
    private val paneHiddenMaterial: UnlitMaterial,
    /** 遮罩板实体。 */
    private val mask: Entity,
    /** 遮罩板材质（`opacity` 由 `setMaskOpacity` 写）。 */
    private val maskMaterial: UnlitMaterial,
    /** 紫色光幕实体（R10）：窗内内容还没装配好时盖住洞口。 */
    private val curtain: Entity,
    /** 光幕材质（`opacity` 由 `setContentReady` 按 `PortalLoadingCurtain` 写）。 */
    private val curtainMaterial: UnlitMaterial,
    /** 窗面网格（释放时还回池子）。 */
    private val paneMesh: MeshResource,
    /** 遮罩板网格。 */
    private val maskMesh: MeshResource,
    /** 光幕网格。 */
    private val curtainMesh: MeshResource,
    /** 窗内渲染的世界实体（`PortalComponent` 构造必需）。 */
    private val portalWorld: Entity,
    /**
     * 窗内世界是不是**本门自己建的**。
     *
     * `false` = 借用了别人的世界（舱内门借舷窗那份 `UniverseWorld@shared`，见
     * [load] 的 `borrowedWorld`）。借用时 [close] **不能**销毁它 ——
     * 一销毁整片舷窗夜空就没了，而且世界上还有别的 Portal 在用。
     */
    private val ownsWorld: Boolean,
) {

    /**
     * 窗内渲染用的世界实体（**只读**，供取证比对"门的世界是否还是当前共享世界"）。
     *
     * 舱内门这里就是借来的舷窗世界（`UniverseWorld@shared`）；舱外门是自建的那个。
     * 调用方不得用它改世界级状态（`panelColor` / `backgroundMode` 会波及所有引用者）。
     */
    val portalWorldEntity: Entity
        get() = portalWorld

    /** 当前位姿；`null` = 还没摆（[place] 未调用）。 */
    var pose: DoorPose? = null
        private set

    /** 当前分侧呈现；`null` = 还没判定（第一帧由调用方给）。 */
    var faceSide: DoorFaceSide? = null
        private set

    /** 当前是否可见（只在翻转时写 ECS）。 */
    private var visible: Boolean = false

    /** 当前窗面用的是不是 Portal 呈现（避免每帧重复换材质）。 */
    private var portalPresentation: Boolean? = null

    /** 当前遮罩透明度（避免每帧重复写材质）。 */
    private var maskOpacity: Float? = null

    /**
     * 光幕开始等待的时刻（`System.nanoTime()`）；`null` = **从没亮过**（内容一直就绪）。
     *
     * "从没亮过"必须是独立状态：若用数字表示（比如 `0`），
     * `PortalLoadingCurtain` 会把"加载了很久"算成"早就该淡出完了"，两件事就分不清了。
     */
    private var curtainLoadingSinceNanos: Long? = null

    /** 光幕等到内容的时刻；`null` = 还在等（或从没亮过）。 */
    private var curtainReadyAtNanos: Long? = null

    /**
     * 上一次告诉本 rig 的**内容身份**（由调用方给的一个数，通常是地形 rig 的 `identityHashCode`）。
     *
     * 为什么要它：`ready` 只有真假两态，分不清"同一段内容还在加载"与"换了一段内容重新加载"。
     * 没有身份就只能用时间猜，结果就是超时淡出之后又重新点亮 —— 每 7 s 闪一次紫块
     * （2026-12-02 上机实测）。
     */
    private var curtainContentToken: Int = 0

    /**
     * 这一段内容**已经超时淡出过**：不再重亮，直到这一段内容真的就绪过、或内容身份变了。
     *
     * 依据：超时的意义是"内容可能一直没接管，别永远挡着"；再重亮就把这句话推翻了。
     */
    private var curtainTimedOut: Boolean = false

    /** 当前光幕不透明度（避免每帧重复写材质）。 */
    private var curtainOpacity: Float? = null

    /** 光幕当前是否可见（只在变化时写 ECS）。 */
    private var curtainVisible: Boolean = false

    /**
     * 是否处在"被移动 / 被编辑"状态（需求 R9）。
     *
     * 移动期两侧全透明 + 拒绝穿行：门正在被挪走时还允许传送，玩家会穿进**上一处**的洞口。
     */
    var isMoving: Boolean = false
        private set

    /** 本帧是否接受穿行请求（R9：移动中一律拒绝）。调用方在发穿行请求前读它。 */
    val acceptsTraversal: Boolean
        get() = !isMoving

    /**
     * 摆一次（**不是每帧跟人**）：把门框容器写到 [pose]。
     *
     * 口径：舱内门落在玩家前方 `1.2 m` 的地板上、舱外门落在出舱点前方 `1.2 m` 的地形接触面；
     * 都由 [PairedPortalModel] 算好（纯函数），本类只负责写 ECS。
     *
     * @param newPose 门位姿（米，Stage 坐标）
     */
    fun place(newPose: DoorPose) {
        pose = newPose
        runCatching {
            transformOf(root)?.apply {
                setPosition(
                    Vector3(
                        newPose.centerM.xM.toFloat(),
                        newPose.floorYM.toFloat(),
                        newPose.centerM.zM.toFloat(),
                    ),
                )
                setQuaternion(yawQuaternion(newPose.yawRadians))
            }
        }.onFailure {
            Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 摆位失败（变换写入异常）-> ${it.message}")
        }
        Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 已摆位 ${PairedPortalModel.describe("门", newPose)}")
    }

    /**
     * 按"眼在门的哪一侧"切换呈现（`enable` + 窗面材质**同时**换）。
     *
     * 换侧的判定本身是纯函数（`PairedPortalModel.faceSideOf`，带 `0.02 m` 消抖），
     * 本方法只接收结果 —— 不要把判据复制进来，否则舱内 / 舱外两扇门会各判一套。
     *
     * @param side 本帧的观察侧
     */
    fun applyFaceSide(side: DoorFaceSide) {
        // 移动锁期间保持全透明：这一帧的观察侧判定不改变呈现（R9）
        if (isMoving) return
        if (faceSide == side) return
        faceSide = side
        val wantPortal = side == DoorFaceSide.FRONT
        setPortalPresentation(wantPortal, reason = "观察侧=$side")
        // 遮罩板只在**正面**侧有意义：它是"从远处挡住洞"的那一块。
        // 背面侧（`A2` / `B1`）按 R4 应当"透过去看自己这侧的世界"（全透明），
        // 留一块灰板在背面就是把 `A2` 侧画成了不透明 —— 2026-12-01 读代码发现；
        // 画面侧未验证（转身会挪动模拟器眼位），见 docs/changes/2026-12-01-portal-door-distance-2m-and-traversal.md §2.3。
        setEntityVisible(mask, wantPortal)
        // R10：光幕也只在正面有意义（背面不盖，理由见 `refreshCurtainVisibility`）
        refreshCurtainVisibility()
        Log.i(
            TAG_PORTAL_DOOR,
            "PAIRED-PORTAL: 呈现已换侧 side=$side portal=$wantPortal 遮罩可见=$wantPortal",
        )
    }

    /**
     * 进出"被移动"状态（需求 R9）。
     *
     * 进锁：两侧全透明（`enable = false` + 窗面不画）+ 遮罩板收起 + [acceptsTraversal] 变假。
     * 出锁：按**当前观察侧**重新呈现（`faceSide` 清空后重写，否则同侧会被 `applyFaceSide` 跳过）。
     *
     * @param moving `true` = 开始移动 / 编辑，`false` = 移动结束
     * @param reason 日志里说明是谁要求的（调试口令 / 编辑手势）
     */
    fun setMoving(moving: Boolean, reason: String) {
        if (isMoving == moving) return
        isMoving = moving
        if (moving) {
            setPortalPresentation(false, reason = "移动中（$reason）")
            setEntityVisible(mask, false)
            // R10：移动期两侧全透明（R9），光幕也必须收掉 —— 否则"移动中"的洞里仍有一块紫板
            refreshCurtainVisibility()
            Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 进入移动锁（$reason）—— 两侧全透明 + 拒绝穿行")
            return
        }
        val side = faceSide ?: DoorFaceSide.FRONT
        faceSide = null
        applyFaceSide(side)
        Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 解除移动锁（$reason）—— 恢复 ${side} 侧呈现")
    }

    /**
     * 写遮罩透明度（P5 的 `w(d)` 入口）。
     *
     * ## 为什么只在"值变了"时打日志
     *
     * 调用方每帧都喂同一个权重（稳态下 `w` 是常量），每帧打一行会把 logcat 冲掉。
     * 但**变了就必须打**：P5-4 的判据是"跨过 `d_far` 的那一帧直接是 `0 → 1`，中间没有
     * 半透明帧"，只有把每次变化（含数值）打进日志才能证明这一点。
     *
     * @param weight `0` = 洞全开（看见透传），`1` = 全遮（只剩磨砂板）
     */
    fun setMaskOpacity(weight: Float) {
        val clamped = weight.coerceIn(0f, 1f)
        if (maskOpacity == clamped) return
        maskOpacity = clamped
        val written = runCatching { maskMaterial.setOpacity(clamped) }.isSuccess
        if (written) {
            Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 遮罩 w=${"%.2f".format(clamped)}")
        } else {
            Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 遮罩透明度写入失败（$clamped）")
        }
    }

    /**
     * 窗内内容就绪与否（R10 紫色光幕的驱动口）。**每帧调一次**，幂等。
     *
     * ## 三条状态转移
     *
     * | 之前 | 现在 | 动作 |
     * | --- | --- | --- |
     * | 从没亮过 | 未就绪 | 亮起（开始呼吸） |
     * | 亮着（在等） | 就绪 | 记下就绪时刻 → 淡出 `0.8 s` |
     * | 已淡出 / 亮着 | 又未就绪 | 回到加载态（重新呼吸，比如换了一颗行星） |
     *
     * ## 为什么只盖正面
     *
     * 背面（`A2` / `B1`）按 R4 是"透过去看自己这侧的世界"，窗面本来就不画；
     * 在背面摆一块紫板等于把 R4 的结果盖掉。所以可见性 = 正面 × 未收工 × 门可见 × 不在移动锁。
     *
     * @param ready 内容是否已经能看（舱内门喂 V3 CDLOD 的 `CdlodSurfaceRig.isVisible()`）
     * @param nowNanos 当前时刻（`System.nanoTime()`）
     */
    fun setContentReady(ready: Boolean, nowNanos: Long, contentToken: Int = 0) {
        // 换了一份内容（地形 rig 被重建 / 换路径）：这是一个**新的加载段**，
        // 之前那一段的"超时已淡出"不能继承过来，否则重建时洞会一直空着不提示。
        if (contentToken != curtainContentToken) {
            curtainContentToken = contentToken
            curtainLoadingSinceNanos = null
            curtainReadyAtNanos = null
            curtainTimedOut = false
        }
        val loadingSince = curtainLoadingSinceNanos
        if (!ready) {
            when {
                // 已经超时过一次：这一段内容不再反复糊上去。
                // 没有这条，超时淡出后的下一帧就会重新点亮 —— 7 s 一个周期地闪紫块，
                // 比"一直亮着"和"一直空着"都更难看（2026-12-02 上机实测到该振荡）。
                curtainTimedOut -> Unit
                loadingSince == null -> {
                    curtainLoadingSinceNanos = nowNanos
                    curtainReadyAtNanos = null
                    Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 窗内内容未就绪 —— 紫色光幕亮起（R10）")
                }
                curtainReadyAtNanos != null -> {
                    // 同一段内容先就绪过、又掉回未就绪（槽位换批 / 瓦片流重排）：重新盖一次
                    curtainLoadingSinceNanos = nowNanos
                    curtainReadyAtNanos = null
                    Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 窗内内容又未就绪 —— 紫色光幕回到加载态（R10）")
                }
                (nowNanos - loadingSince) / 1_000_000_000.0 >= PortalLoadingCurtain.TIMEOUT_SECONDS -> {
                    // 超时兜底：内容一直没来，也要让玩家看见洞里到底是什么（不能永远一块紫板）
                    curtainReadyAtNanos = nowNanos
                    curtainTimedOut = true
                    Log.w(
                        TAG_PORTAL_DOOR,
                        "PAIRED-PORTAL: 窗内内容等待超过 ${"%.1f".format(PortalLoadingCurtain.TIMEOUT_SECONDS)}s " +
                            "—— 紫幕超时淡出（内容可能一直没接管；这一段不再重亮）",
                    )
                }
            }
        } else {
            // 内容回来了：清掉"超时过"的记号，下一次真的未就绪时还能再提示
            curtainTimedOut = false
            if (loadingSince != null && curtainReadyAtNanos == null) {
                curtainReadyAtNanos = nowNanos
                Log.i(
                    TAG_PORTAL_DOOR,
                    "PAIRED-PORTAL: 窗内内容就绪（等了 " +
                        "${"%.2f".format((nowNanos - loadingSince) / 1_000_000_000.0)}s）—— 紫幕开始淡出（R10）",
                )
            }
        }
        val start = curtainLoadingSinceNanos ?: run {
            writeCurtainOpacity(0f)
            refreshCurtainVisibility()
            return
        }
        writeCurtainOpacity(PortalLoadingCurtain.opacityAt(start, curtainReadyAtNanos, nowNanos))
        refreshCurtainVisibility()
    }

    /**
     * 写光幕不透明度（只在变化时写材质，否则每帧一次写入会刷爆日志且浪费）。
     *
     * @param opacity `0..1`
     */
    private fun writeCurtainOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        if (curtainOpacity == clamped) return
        curtainOpacity = clamped
        runCatching { curtainMaterial.setOpacity(clamped) }.onFailure {
            Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 紫幕透明度写入失败（$clamped）-> ${it.message}")
        }
    }

    /**
     * 按"正面 × 未收工 × 门可见 × 不在移动锁"刷新光幕显隐。
     *
     * 四条里任何一条不满足就藏起来：背面不盖（R4）、移动中两侧全透明（R9）、
     * 整扇门不摆的时候也不该留一块紫板在场景里。
     */
    private fun refreshCurtainVisibility() {
        val want =
            visible &&
                !isMoving &&
                faceSide == DoorFaceSide.FRONT &&
                (curtainOpacity ?: 0f) > CURTAIN_MIN_VISIBLE_OPACITY
        if (curtainVisible == want) return
        curtainVisible = want
        setEntityVisible(curtain, want)
        Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 紫幕可见=$want（w=${"%.2f".format(curtainOpacity ?: 0f)}）")
    }

    /**
     * 整扇门显隐（hud-4「传送门」收起 / 未停靠 / 切换中）。
     *
     * ## 为什么收起必须先关 Portal
     *
     * **隐藏挡不住 Portal**（方案 §6.1）：`ModelComponent.isVisible = false` 只摘掉门框 / 窗面
     * 这些网格的绘制，`PortalComponent` 仍按自己的世界渲染那一块**透视画面** ——
     * 结果就是"门框收起了、窗内画面还挂在原处"（2026-12-03 用户截图）。
     * 所以收起要按 [setPortalPresentation] 那套走：`enable = false` + 窗面换全透明材质，
     * 再做子树隐藏。摆回来时按当前观察侧恢复呈现。
     *
     * @param newVisible `true` = 摆出这扇门；`false` = 整扇收起（含窗内画面）
     */
    fun setVisible(newVisible: Boolean) {
        if (visible == newVisible) return
        visible = newVisible
        if (!newVisible) {
            // 顺序：先关 Portal（窗内画面立刻消失），再藏子树。
            // 反了的话，藏子树那一帧里 Portal 还在按旧材质画，会闪一块透视残影。
            setPortalPresentation(false, reason = "整扇门收起")
        }
        setSubtreeVisible(root, newVisible)
        if (newVisible) {
            // 整棵子树显隐会顺手把遮罩板 / 光幕也点开：背面侧必须重新收回去，
            // 否则"世界平移后重摆门"会把灰板重新露给 `A2` 侧（同上 §2.3 的同类形态）。
            setEntityVisible(mask, faceSide != DoorFaceSide.BACK)
            // 收起时被强制关成了"不画"，摆回来要恢复当前观察侧的呈现。
            // 先清 `faceSide` 再交给 `applyFaceSide`，否则同侧会被它的"没变就跳过"吃掉。
            val side = faceSide ?: DoorFaceSide.FRONT
            faceSide = null
            applyFaceSide(side)
        }
        // R10：光幕同理 —— `setSubtreeVisible(true)` 会把光幕一起点开，
        // 所以先按"子树刚打开/关闭"对齐缓存值，再让四条条件重新收一遍。
        curtainVisible = newVisible
        refreshCurtainVisibility()
    }

    /** 释放：实体、网格、材质一起还回池子（顺序不重要，全部 `runCatching`）。 */
    fun close() {
        runCatching { paneMesh.close() }
        runCatching { maskMesh.close() }
        runCatching { curtainMesh.close() }
        runCatching { panePortalMaterial.close() }
        runCatching { paneHiddenMaterial.close() }
        runCatching { maskMaterial.close() }
        runCatching { curtainMaterial.close() }
        runCatching { root.destroy() }
        // 世界实体与门框可能被 root.destroy 一并收走（GLB 是 root 的子实体），
        // 单独 destroy 一次是幂等的保护；失败只说明已经被收走。
        frame?.let { entity -> runCatching { entity.destroy() } }
        // 借来的世界**不是我们的**：销毁它会让舷窗那一片夜空整块消失（见 [ownsWorld]）
        if (ownsWorld) runCatching { portalWorld.destroy() }
        pose = null
        faceSide = null
        visible = false
        portalPresentation = null
        maskOpacity = null
        curtainLoadingSinceNanos = null
        curtainReadyAtNanos = null
        curtainOpacity = null
        curtainVisible = false
        isMoving = false
    }

    /**
     * 换窗面呈现：**先关 Portal，再换材质**（顺序不能反 —— 反了会闪一帧 `PortalMaterial` 黑底）。
     *
     * @param enabled `true` = Portal 透传；`false` = 窗面完全不画
     * @param reason 日志里说明为什么换（观察侧 / 移动期 / 显隐）
     */
    private fun setPortalPresentation(enabled: Boolean, reason: String) {
        if (portalPresentation == enabled) return
        val component = pane.components[PortalComponent::class.java]
        if (component == null) {
            Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 窗面缺 PortalComponent，无法换呈现（$reason）")
            portalPresentation = enabled
            return
        }
        runCatching { component.enable = enabled }
            .onFailure {
                Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: Portal enable=$enabled 写入失败 -> ${it.message}")
                return
            }
        val material = if (enabled) panePortalMaterial else paneHiddenMaterial
        val written =
            runCatching { pane.components[ModelComponent::class.java]?.materials?.set(0, material) }
                .onFailure {
                    Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 窗面换材质失败 -> ${it.message}")
                }
                .isSuccess
        // 写入失败时**不要**记下新状态：下次调用还要重试（BUG-0025 的教训）
        if (!written) return
        portalPresentation = enabled
        Log.i(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 窗面呈现 portal=$enabled（$reason）")
    }

    companion object {

        /**
         * 加载门框并装配成一扇门（**初始不可见**）。
         *
         * `Entity.loadSuspend` 是平台的异步加载路径（GLB 922 KB + 两张 1024² 贴图），
         * 调用方放在主线程协程里即可。
         *
         * 失败返回 `null` 并打日志：场景照常可走，只是没有这扇门（降级而不是崩）。
         *
         * ## 窗内的世界：自建还是借用
         *
         * - `borrowedWorld = null`（舱外门）：自建一个 `PortalWorldComponent` 实体并设成
         *   `PASSTHROUGH` —— 窗内是**真实房间**，不是虚拟内容。
         * - `borrowedWorld != null`（舱内门）：借用**舷窗那份 `UniverseWorld@shared`**
         *   （`PortholeSpace.sharedUniverseWorldRoot()`）。依据：
         *   一个世界可以被多个 Portal 引用（KB 06 §7.2，模拟器已验证），
         *   而"舱内看到的天体表面"本来就是那一份世界（`docs/design/surface-world.md` §3）。
         *   **不新建第二份世界**：两份世界会有两套天空 / 地形锚点，同一片地表画两遍。
         *
         * 借用时**不写** `panelColor` / `backgroundMode`：这两个是**世界级**状态
         * （KB 06 §7.2），一写就会把 6 扇舷窗的底色一起改掉。
         *
         * @param content 场景内容容器（舱内 / 地表都可以，门不关心挂在哪棵树上）
         * @param name 实体名前缀（同一场景两扇门不要重名）
         * @param borrowedWorld 借用别人的世界实体（舱内门传舷窗的世界根）；`null` = 自建
         */
        suspend fun load(
            content: SpatialViewContent,
            name: String,
            borrowedWorld: Entity? = null,
        ): PortalDoorRig? {
            val portalWorld =
                borrowedWorld
                    ?: runCatching {
                        Entity().apply {
                            setName("${name}World")
                            components.set(PortalWorldComponent())
                            content.addRoomEntity(this)
                        }
                    }.onFailure {
                        Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: $name 的 Portal 世界建不出来 -> ${it.message}")
                    }.getOrNull() ?: return null

            // 门框加载失败不致命：窗面与遮罩自己就是完整的一扇"洞"，只是没有边框。
            val frame =
                runCatching { Entity.loadSuspend(PORTAL_FRAME_ASSET) }
                    .onFailure {
                        Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 门框加载失败（降级为无框）-> ${it.message}")
                    }
                    .getOrNull()

            return runCatching {
                build(
                    content = content,
                    name = name,
                    portalWorld = portalWorld,
                    frame = frame,
                    ownsWorld = borrowedWorld == null,
                )
            }
                .onFailure {
                    Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: $name 装配失败 -> ${it.message}")
                    frame?.let { entity -> runCatching { entity.destroy() } }
                    if (borrowedWorld == null) runCatching { portalWorld.destroy() }
                }
                .getOrNull()
        }

        /** 装配：容器 + 门框 + 窗面（挂 Portal）+ 遮罩板。 */
        @OptIn(ExperimentalSpatialApi::class)
        private fun build(
            content: SpatialViewContent,
            name: String,
            portalWorld: Entity,
            frame: Entity?,
            ownsWorld: Boolean,
        ): PortalDoorRig {
            val root = Entity().apply { setName(name) }
            if (frame != null) {
                frame.setName("${name}Frame")
                root.addChild(frame)
            }
            setSubtreeVisible(root, false)

            val paneMesh =
                buildRectMesh(
                    widthM = PairedPortalModel.PANE_WIDTH_M,
                    heightM = PairedPortalModel.PANE_HEIGHT_M,
                    name = "${name}Pane",
                )
            val maskMesh =
                buildRectMesh(
                    widthM = PairedPortalModel.MASK_WIDTH_M,
                    heightM = PairedPortalModel.MASK_HEIGHT_M,
                    name = "${name}Mask",
                )
            // 光幕与遮罩同形（**必须盖满净开口**，比它小就会在边缘漏出空洞的黑色）
            val curtainMesh =
                buildRectMesh(
                    widthM = PairedPortalModel.MASK_WIDTH_M,
                    heightM = PairedPortalModel.MASK_HEIGHT_M,
                    name = "${name}Curtain",
                )

            // Portal 材质：`PortalMaterial` 的 Kotlin 构造器是 internal，只能反射（`probePortalMaterial`）。
            // 拿不到时用洋红占位 —— 房间里 / 地表上都不会出现这个颜色，一看就知道是降级。
            val portalMaterial: Material = probePortalMaterial() ?: magentaFallback()
            runCatching { portalMaterial.toGlobal() }
                .onFailure {
                    Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: $name Portal 材质转 global 失败 -> ${it.message}")
                }

            val hiddenMaterial =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(0f, 0f, 0f, 0f))
                    setOpacity(0f)
                    // 双面 + 不写深度：背面侧"完全不画"，背后内容必须原样露出（P0-4 已验）
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setApplyToneMapping(false)
                    toGlobal()
                }

            val maskMaterial =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(MASK_BASE_COLOR)
                    setOpacity(0f)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setApplyToneMapping(false)
                    toGlobal()
                }

            // R10 紫色光幕：颜色与不透明度曲线都来自 `PortalLoadingCurtain`（纯函数，JVM 已测）。
            // 双面 + 不写深度，跟遮罩板同一套（正面侧可见，背面侧由 `refreshCurtainVisibility` 收掉）。
            val curtainMaterial =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(
                        Color4(
                            PortalLoadingCurtain.RED,
                            PortalLoadingCurtain.GREEN,
                            PortalLoadingCurtain.BLUE,
                            1f,
                        ),
                    )
                    setOpacity(0f)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setApplyToneMapping(false)
                    toGlobal()
                }

            val pane =
                ModelEntity(mesh = paneMesh, material = portalMaterial).apply {
                    setName("${name}Pane")
                    transformOf(this)?.setPosition(
                        Vector3(0f, PairedPortalModel.PANE_CENTER_ABOVE_FLOOR_M, PANE_LOCAL_Z_M),
                    )
                    // 分侧呈现初值：先按"正面"建 Portal，第一帧的 `applyFaceSide` 会纠正
                    setEntityVisible(this, true)
                }
            root.addChild(pane)
            attachPortal(pane = pane, world = portalWorld, name = name, passthrough = ownsWorld)

            val mask =
                ModelEntity(mesh = maskMesh, material = maskMaterial).apply {
                    setName("${name}Mask")
                    transformOf(this)?.setPosition(
                        Vector3(0f, PairedPortalModel.PANE_CENTER_ABOVE_FLOOR_M, MASK_LOCAL_Z_M),
                    )
                    setEntityVisible(this, true)
                }
            root.addChild(mask)

            // 光幕初始**不可见**：只有 `setContentReady(false, …)` 之后才会亮（R10）。
            // 外建实体不在这里 `setEntityVisible(true)` 再收 —— 那会在首帧闪一块紫板。
            val curtain =
                ModelEntity(mesh = curtainMesh, material = curtainMaterial).apply {
                    setName("${name}Curtain")
                    transformOf(this)?.setPosition(
                        Vector3(0f, PairedPortalModel.PANE_CENTER_ABOVE_FLOOR_M, CURTAIN_LOCAL_Z_M),
                    )
                    setEntityVisible(this, false)
                }
            root.addChild(curtain)

            content.addRoomEntity(root)
            Log.i(
                TAG_PORTAL_DOOR,
                "PAIRED-PORTAL: $name 已装配 门框=${frame != null} " +
                    "净开口=${PairedPortalModel.PANE_WIDTH_M}×${PairedPortalModel.PANE_HEIGHT_M}m " +
                    "门槛=${PairedPortalModel.THRESHOLD_HEIGHT_M}m 遮罩=${PairedPortalModel.MASK_WIDTH_M}×" +
                    "${PairedPortalModel.MASK_HEIGHT_M}m",
            )
            return PortalDoorRig(
                root = root,
                frame = frame,
                pane = pane,
                panePortalMaterial = portalMaterial,
                paneHiddenMaterial = hiddenMaterial,
                mask = mask,
                maskMaterial = maskMaterial,
                curtain = curtain,
                curtainMaterial = curtainMaterial,
                paneMesh = paneMesh,
                maskMesh = maskMesh,
                curtainMesh = curtainMesh,
                portalWorld = portalWorld,
                ownsWorld = ownsWorld,
            )
        }

        /**
         * 给窗面挂 Portal。
         *
         * - `allowClipping = false`：与舷窗同一条纪律（BUG-0056，开着会剔掉近场内容）；
         * - `passthrough = true`（舱外门）：`backgroundMode = PASSTHROUGH` 看真实房间，
         *   `panelColor` 设成蓝 —— 万一退化，窗面是**蓝**而不是黑
         *   （黑色与舱壁阴影分不开，这是 P0 踩过的坑，2026-11-30）；
         * - `passthrough = false`（舱内门）：**一个字都不写**世界级状态。窗内是借来的
         *   `UniverseWorld@shared`，`panelColor` / `backgroundMode` 是**世界级**的
         *   （KB 06 §7.2），写一次就把 6 扇舷窗的底色一起改掉。
         */
        @OptIn(ExperimentalSpatialApi::class)
        private fun attachPortal(pane: Entity, world: Entity, name: String, passthrough: Boolean) {
            runCatching {
                val component = PortalComponent(world)
                component.allowClipping = false
                if (passthrough) {
                    component.panelColor =
                        Color3(PASSTHROUGH_FALLBACK_RED, PASSTHROUGH_FALLBACK_GREEN, PASSTHROUGH_FALLBACK_BLUE)
                    component.backgroundMode = PortalBackgroundMode.PASSTHROUGH
                }
                component.enable = true
                pane.components.set(component)
                Log.i(
                    TAG_PORTAL_DOOR,
                    "PAIRED-PORTAL: $name 窗面挂 Portal OK " +
                        (if (passthrough) "mode=${component.backgroundMode}" else "mode=沿用借用世界（未写世界级状态）") +
                        " enable=${component.enable}",
                )
            }.onFailure {
                Log.w(
                    TAG_PORTAL_DOOR,
                    "PAIRED-PORTAL: $name 窗面挂 Portal 失败 -> ${it.javaClass.simpleName}: ${it.message}",
                )
            }
        }
    }
}

/** `PASSTHROUGH` 退化兜底色的红分量（纯蓝，与 P0 探针同一口径）。 */
private const val PASSTHROUGH_FALLBACK_RED = 0.05f

/** `PASSTHROUGH` 退化兜底色的绿分量。 */
private const val PASSTHROUGH_FALLBACK_GREEN = 0.15f

/** `PASSTHROUGH` 退化兜底色的蓝分量。 */
private const val PASSTHROUGH_FALLBACK_BLUE = 0.90f

/** 洋红兜底（`PortalMaterial` 反射失败时用）：房间里 / 地表上都不会出现。 */
private fun magentaFallback(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4(1f, 0.05f, 0.9f, 1f))
        setCullingMode(MaterialCullingMode.NONE)
        setApplyToneMapping(false)
    }

/**
 * 建一块**竖直矩形**（法线 −Z、正面朝 −Z，原点在矩形中心，单位米）。
 *
 * ## 为什么法线朝 −Z 而不是 +Z
 *
 * 门框的**正面**在局部 `−Z`（`PairedPortalModel.DoorPose.frontDirection` 的同一约定：
 * 舱内门正面朝玩家、舱外门正面朝落点）。窗面与遮罩必须跟门框同向，
 * 否则玩家站在正面看到的是**背面**：Portal 材质与三角形绕序都按正面算，
 * 背面要么被剔掉、要么什么都画不出（2026-12-01 实测：`PASSTHROUGH` 在背面
 * 渲成一块纯黑，`std = 0`，而同一帧 `SOLID_COLOR` 能正常出蓝底）。
 *
 * 绕序也跟着反过来（`(0,2,1)` / `(3,5,4)`）：正面朝向由**绕序**决定，
 * 只把法线翻过来会让光照 / 背面剔除与法线不一致。
 *
 * 顶点按两个三角形展开（不合并索引）：一共 6 个顶点，省掉索引映射。
 * 包围盒厚度给 `1 mm`：零厚度包围盒会让射线 / 剔除算不出交点（与探针同一约定）。
 *
 * @param widthM 宽度（米）
 * @param heightM 高度（米）
 * @param name 资源名（出现在渲染调试信息里）
 */
private fun buildRectMesh(widthM: Float, heightM: Float, name: String): MeshResource {
    val halfWidth = widthM / 2f
    val halfHeight = heightM / 2f
    val positions =
        listOf(
            Vector3(-halfWidth, -halfHeight, 0f),
            Vector3(halfWidth, -halfHeight, 0f),
            Vector3(halfWidth, halfHeight, 0f),
            Vector3(-halfWidth, -halfHeight, 0f),
            Vector3(halfWidth, halfHeight, 0f),
            Vector3(-halfWidth, halfHeight, 0f),
        )
    // 逆时针从 +Z 看是正面；门的正面在 −Z，所以三角形按 `(0,2,1)` / `(3,5,4)` 反绕
    val indices = listOf(0, 2, 1, 3, 5, 4)
    val normals = positions.map { Vector3(0f, 0f, -1f) }
    val model = MeshModel(positions = positions, triangleIndices = indices, normals = normals)
    return MeshResource.createWithMeshModel(
        model,
        BoundingBox(Vector3.ZERO, Vector3(halfWidth, halfHeight, 0.001f)),
        name,
    )
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]

/** 绕 +Y 的偏航四元数（弧度）：`SDK` 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, sin(half), 0f, cos(half)).normalize()
}

/** 单实体显隐（`ModelComponent` 不在该实体上时是空操作）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        .onFailure { Log.w(TAG_PORTAL_DOOR, "PAIRED-PORTAL: 可见性写入失败 -> ${it.message}") }
}

/**
 * 整棵子树显隐。
 *
 * glTF 根节点不一定带 `ModelComponent`，只写根的 `isVisible` 在部分资产上等于什么都没做
 * （`SurfaceShipRig` 同一结论）。本 rig 深度只有两层，逐层写没有成本。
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
