package com.spacetraveler.hud.adapter

import com.spacetraveler.platform.addRoomEntity
import android.graphics.Bitmap
import android.util.Log
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelSpec
import com.spacetraveler.hud.HudTransformWriter
import com.spacetraveler.interaction.HudDeckSurfaceId
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.setSurfaceInteractive
import com.spacetraveler.platform.toVector3

/**
 * 场景里的**一块 HUD 面板**（一块加法混合的四边形 + 一张随时可换的贴图）。
 *
 * ## 三层职责的边界
 *
 * - 摆位算在 `hud/HudPanelSpec`（纯函数，可单测）；
 * - 文字画在 `hud/HudPanelRasterizer`（Android Canvas，不碰 SDK）；
 * - **本类只做**：建实体、把位图上传成贴图、写 Transform。
 *
 * ## 贴图所有权（必须遵守，否则显存泄漏）
 *
 * 每次 [upload] 都会新注册一张贴图。正确顺序是"先绑新的、再关旧的"，
 * 写反了会让正在被材质引用的贴图被释放（画面变白 / 变黑，日志里看不出原因）；
 * 漏了 `close` 会一路吃满空间渲染池（KB C30，池子在系统服务里，GC 管不到）。
 * 这两件事本类各只做一次，调用点不需要再操心。
 */
class HudPanelEntity private constructor(
    /** 实体本身：子节点 / 可见性 / 变换都由持有方通过它操作。 */
    val entity: ModelEntity,
    private val material: UnlitMaterial,
    /** 实体名（日志用：区分四块面板 / 中央球 / 图标 / 光标）。 */
    private val name: String,
    private val ownsMaterial: Boolean = true,
) {
    private val poseWriter = HudTransformWriter<TransformComponent>()

    /**
     * 一次异步上传的结果（[pumpPendingUpload] 的返回值）。
     *
     * 三态是必需的：调用方要区分「还没建好」（下帧再来）与「建失败了」（要把
     * "这张内容已上传"的标记清掉，否则这张面板永远停在失败的那一帧）。
     */
    enum class UploadOutcome {
        /** 后台还没有结果，或结果已被上一次 pump 取走。 */
        NONE,

        /** 本帧换绑成功。 */
        BOUND,

        /** 后台创建贴图失败（已记日志，保留上一张）。 */
        FAILED,
    }

    /** 后台建好、等主线程换绑的贴图。只允许一个 in-flight，由 [uploadBusy] 保证。 */
    private class PendingUpload(val texture: TextureResource?, val widthPx: Int, val heightPx: Int)

    private val pendingUpload = AtomicReference<PendingUpload?>(null)

    /** 退出场景可能早于预热结束。关闭后到达的贴图不再有下一帧接管。 */
    @Volatile private var closed = false

    /** 是否有后台任务在跑；`true` 时 [uploadAsync] 直接丢帧，避免排队堆积。 */
    private val uploadBusy = AtomicBoolean(false)

    /** 当前绑在材质上的贴图；`null` = 还没有任何一帧上传成功。 */
    private var texture: TextureResource? = null

    /** 是否已经打过一次上传失败警告（失败会持续发生，不能每帧刷日志）。 */
    private var warnedOnUpload = false

    /** 是否已经打过一次"贴图已就绪"日志（每次换绑都会绑新图，只打第一次）。 */
    private var loggedFirstBind = false

    /** 上次打"换绑偏慢"日志的时刻（纳秒）；0 = 还没打过。用来限频，避免每帧刷屏。 */
    private var lastSlowBindLogNanos = 0L

    /** 面板当前是否可见（由持有方决定，本类只记状态避免重复写 ECS）。 */
    var visible: Boolean = true
        private set

    /** 当前绑定贴图的像素尺寸（日志用；`null` = 还没绑过）。 */
    var textureSize: String? = null
        private set

    /**
     * 上传一张新贴图并换绑（**同步**，会阻塞调用线程）。
     *
     * 首帧路径不要用它：`TextureResource.create` 在模拟器上单张 700–900 ms（KB C50），
     * 四块面板 + 导航球同帧做完就是冷启动 ANR 的主因。首帧走 [uploadAsync]。
     *
     * @param bitmap 光栅化结果；**函数返回后一定被回收**，调用方不要再使用
     * @return 是否成功；失败时保留上一张贴图（面板停在上一帧，仍能读）
     */
    fun upload(bitmap: Bitmap): Boolean {
        check(ownsMaterial) { "Only the primary HUD panel may replace the shared texture" }
        val widthPx = bitmap.width
        val heightPx = bitmap.height
        val created =
            try {
                TextureResource.create(bitmap)
            } catch (error: Throwable) {
                warnUploadFailed(error)
                null
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            } ?: return false
        bindTexture(created, widthPx, heightPx)
        return true
    }

    /**
     * 提交一次**后台**上传：光栅化与 `TextureResource.create` 都在 [executor] 上做，
     * 主线程只在下一次 [pumpPendingUpload] 里换绑（O(1) 的材质写）。
     *
     * 为什么连光栅化也放后台：一次 `render` 是 640×576 的 Canvas 绘制，模拟器上几十毫秒，
     * 与创建贴图的耗时不同量级；两件都放后台才能让首帧的 HUD 成本降到"提交一次任务"。
     *
     * 同一时刻只允许一个任务在跑（[uploadBusy]）。上一张还没建完时本帧内容直接丢弃：
     * HUD 一秒画十次，丢中间的帧不影响读数，排队反而会让面板显示越来越旧的内容。
     *
     * @param producer 后台线程调用的位图生产者；返回值由本类负责回收
     * @param executor 后台执行器（由组合根持有，随舞台生命周期关闭）
     * @return 是否真的提交了；`false` = 上一张还在建（调用方应保留"未上传"标记，下帧重提）
     */
    fun uploadAsync(producer: () -> Bitmap?, executor: Executor): Boolean {
        check(ownsMaterial) { "Only the primary HUD panel may replace the shared texture" }
        if (closed || !uploadBusy.compareAndSet(false, true)) return false
        executor.execute {
            var bitmap: Bitmap? = null
            var widthPx = 0
            var heightPx = 0
            val created =
                try {
                    bitmap = producer()
                    // 宽高必须在 recycle 之前取出：回收后再读会抛 IllegalStateException
                    widthPx = bitmap?.width ?: 0
                    heightPx = bitmap?.height ?: 0
                    bitmap?.let { TextureResource.create(it) }
                } catch (error: Throwable) {
                    warnUploadFailed(error)
                    null
                } finally {
                    bitmap?.let { if (!it.isRecycled) it.recycle() }
                }
            pendingUpload.set(PendingUpload(created, widthPx, heightPx))
            if (closed) discardPendingUpload()
        }
        return true
    }

    /**
     * 把后台建好的贴图换绑到材质上（**必须在主线程调用**）。
     *
     * @return 本帧换绑结果；`BOUND` / `FAILED` 时 [uploadBusy] 已被清，可以提交下一张
     */
    fun pumpPendingUpload(): UploadOutcome {
        val pending = pendingUpload.getAndSet(null) ?: return UploadOutcome.NONE
        uploadBusy.set(false)
        val created = pending.texture ?: return UploadOutcome.FAILED
        bindTexture(created, pending.widthPx, pending.heightPx)
        return UploadOutcome.BOUND
    }

    /** 换绑并关旧图。顺序不能反：先换绑，再关旧图（写反会让正在被引用的贴图被释放）。 */
    private fun bindTexture(created: TextureResource, widthPx: Int, heightPx: Int) {
        val previous = texture
        texture = created
        textureSize = "${widthPx}x${heightPx}"
        // `setBaseColorTexture` 是主线程上的 GPU 写：GPU 正常时 <1 ms，GPU 侧在等 fence 时
        // 可以到几百毫秒甚至秒级（2026-12-14 真机 GPU 挂死那次，同帧四次换绑 = 324 ms）。
        // 这里只**记录**耗时，不做任何规避 —— 规避在调用方（每帧最多换绑一张）。
        val startedAtNanos = System.nanoTime()
        material.setBaseColorTexture(created)
        val costMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
        if (costMs >= HUD_BIND_SLOW_MS) {
            val nowNanos = System.nanoTime()
            if (lastSlowBindLogNanos == 0L || nowNanos - lastSlowBindLogNanos >= HUD_BIND_SLOW_LOG_NANOS) {
                lastSlowBindLogNanos = nowNanos
                Log.w(
                    TAG_HUD_PANEL,
                    String.format(java.util.Locale.US, "HUD: 换绑偏慢 %s %.1fms（%dx%d）", name, costMs, widthPx, heightPx),
                )
            }
        }
        previous?.let { runCatching { it.close() } }
        // 首次就绪打一行：冷启动改成后台建贴图之后，这是"面板到底有没有内容"的唯一直接证据
        // （截图里面板是黑底 + 亮字，肉眼和像素统计都容易误判成没绑上）
        if (!loggedFirstBind) {
            loggedFirstBind = true
            Log.i(TAG_HUD_PANEL, "HUD: 贴图已就绪 $name ${widthPx}x$heightPx")
        }
    }

    private fun warnUploadFailed(error: Throwable) {
        if (!warnedOnUpload) {
            warnedOnUpload = true
            Log.w(TAG_HUD_PANEL, "HUD: 面板贴图上传失败（保留上一帧）-> ${error.message}")
        }
    }

    /**
     * 切换"能不能被平台眼追 / 捏合选中"（2026-12-08，BUG-0303）。
     *
     * ## 为什么必须跟着可见性一起切
     *
     * 隐藏只是把 `ModelComponent.isVisible` 写成 `false`，**碰撞体仍在**。
     * 收起的面板会继续吃掉眼追落点与捏合点击，表现为"看着画面中心，点击却被一块
     * 看不见的面板拿走"。
     *
     * ## 为什么收进本类
     *
     * 面板的碰撞盒尺寸必须与"画多大"一致（单位四边形 × Transform 缩放），
     * 而那个缩放只有本类的 [applyPose] 知道。放在组合根里调用会把这条口径复制到调用点，
     * 也会让组合根多背一条平台 import（`HostBudgetTest` 的 import 预算）。
     *
     * @param interactable `true` = 挂碰撞体 + 可交互组件；`false` = 撤掉
     */
    fun setInteractable(interactable: Boolean) {
        entity.setSurfaceInteractive(interactive = interactable, label = "$SURFACE_ID:$name")
    }

    /**
     * 写一次位姿与尺寸。
     *
     * @param pose 面板姿态（中心 + 正对眼睛 + 上方向）
     * @param widthM 面板宽度（米）；滑进竖线的过程中会小于完整宽度
     * @param heightM 面板高度（米）
     * @param offsetAlongRightM 沿面板右方向再挪多远（米）。面板不是"原地变窄"而是
     *   "贴着竖线滑出去"，所以可见四边形要跟着移动（见 `hudPanelCrop`）
     */
    fun applyPose(pose: HudPanelPose, widthM: Float, heightM: Float, offsetAlongRightM: Float = 0f) {
        val component = entity.components[TransformComponent::class.java]
        poseWriter.write(component, pose, widthM, heightM, offsetAlongRightM) { transform ->
            val right = pose.rightAxis()
            transform.setPosition((pose.centerM + right * offsetAlongRightM).toVector3())
            transform.setQuaternion(
                quatFromBasis(
                    xAxis = right.toVector3(),
                    yAxis = pose.upAxis.toVector3(),
                    zAxis = pose.toEye.toVector3(),
                ),
            )
            transform.setScaleVector(Vector3(widthM, heightM, 1f))
        }
    }

    /**
     * 显示 / 隐藏面板。
     *
     * 隐藏时**只改可见性、不摘实体**：摘掉再挂上会让平台重新走一遍渲染资源绑定，
     * 而收起 / 展开是玩家会反复触发的操作。
     *
     * @param visible `true` = 显示
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        poseWriter.invalidate()
        this.visible = visible
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
            .onFailure { Log.w(TAG_HUD_PANEL, "HUD: 面板可见性写入失败 -> ${it.message}") }
    }

    /**
     * 一行诊断读数：实体自己的 Transform 回读 + 可见性 + 贴图尺寸。
     *
     * 排查"面板明明建出来了却看不见"时，先看这里：位置 / 缩放是不是写进去了、
     * `isVisible` 是不是被别的路径关过、贴图有没有绑上 —— 三样都不对才去怀疑材质。
     *
     * @return 形如 `pos=(0.07,0.18,0.00)m scale=(0.43,0.32,1.00) vis=true tex=512x384`
     */
    fun describeTransform(): String {
        val transform = entity.components[TransformComponent::class.java]
        val position = transform?.position
        val scale = transform?.scaleVector
        val visible = entity.components[ModelComponent::class.java]?.isVisible
        return "pos=" +
            (position?.let { String.format(java.util.Locale.US, "(%.3f,%.3f,%.3f)m", it.x, it.y, it.z) } ?: "—") +
            " scale=" +
            (scale?.let { String.format(java.util.Locale.US, "(%.2f,%.2f,%.2f)", it.x, it.y, it.z) } ?: "—") +
            " vis=${visible ?: "?"} tex=${textureSize ?: "—"}"
    }

    /**
     * 同一行字同时出现在推杆和手柄。两个实体只共用材质，位姿和显隐仍分别写入。
     * 调用方先移除副本，再关闭主面板。副本不上传贴图，也不释放主面板的材质。
     */
    internal fun mirror(content: SpatialViewContent, label: String): HudPanelEntity? {
        check(ownsMaterial && !closed)
        val mesh = unitHudQuadMesh() ?: return null
        return runCatching {
            val quad = ModelEntity(mesh = mesh, material = material).apply { setName(label) }
            HudPanelEntity(quad, material, label, ownsMaterial = false).also {
                it.setVisible(false)
                content.addRoomEntity(quad)
            }
        }.onFailure { Log.w(TAG_HUD_PANEL, "HUD: 创建同步提示失败 $label", it) }.getOrNull()
    }

    /** 主线程和后台上传结束时都可能收尾，用原子取出保证只释放一次。 */
    private fun discardPendingUpload() {
        pendingUpload.getAndSet(null)?.texture?.let { runCatching { it.close() } }
    }

    /** 释放贴图与材质（舞台拆掉时调用；**幂等**）。 */
    fun close() {
        if (closed) return
        closed = true
        poseWriter.invalidate()
        discardPendingUpload()
        texture?.let { runCatching { it.close() } }
        texture = null
        if (ownsMaterial) runCatching { material.close() }
    }

    companion object {

        /**
         * 建一块 HUD 四边形并挂进场景。
         *
         * 尺寸由调用方给（展开态是 45×40 cm、收起态图标是 6 cm 见方），
         * 网格是共享的 1×1 四边形，尺寸只体现在 Transform 的缩放上。
         *
         * @param content 场景内容容器
         * @param name 实体名（日志 / 调试用）
         * @param widthM 初始宽度（米）
         * @param heightM 初始高度（米）
         * @param mesh 要用的网格；`null` = 共享的单位四边形。
         *   四块面板要传"露出窗口"网格（`HudDeckCropMesh.meshOf`），否则滑进竖线时会整块压扁
         * @param parent 挂到哪个实体下；`null` = 直接挂到场景根（HUD 默认）。
         *   附着在实体表面的屏（中央仪表台中间屏）必须传承面根实体，才会跟着它一起移动
         * @param depthTest 是否测深度。**默认 `false`**：用户 HUD 不能被房间网格 / 舱壁遮挡
         *   （用户 2026-12-07 需求第 2 条）；需要被真实几何遮挡的面板才传 `true`。
         * @param blending 发光字默认加法混合，亮背景上的小字可选透明混合保留深色衬底。
         * @return 面板句柄；网格或材质建不出来时返回 `null`（HUD 整层不显示，不影响飞行）
         */
        fun create(
            content: SpatialViewContent,
            name: String,
            widthM: Float = HudPanelSpec.widthMeters(),
            heightM: Float = HudPanelSpec.heightMeters(),
            mesh: MeshResource? = null,
            parent: Entity? = null,
            depthTest: Boolean = false,
            blending: BlendingMode = BlendingMode.ADD,
        ): HudPanelEntity? {
            val quadMesh = mesh ?: unitHudQuadMesh() ?: return null
            return runCatching {
                    val material = createHudMaterial(depthTest, blending)
                    val entity = ModelEntity(mesh = quadMesh, material = material).apply { setName(name) }
                    entity.components[TransformComponent::class.java]?.setScaleVector(
                        Vector3(widthM, heightM, 1f),
                    )
                    if (parent != null) {
                        parent.addChild(entity)
                    } else {
                        content.addRoomEntity(entity)
                    }
                    Log.i(
                        TAG_HUD_PANEL,
                        "HUD: 四边形已挂上 $name 尺寸=" +
                            "${"%.2f".format(widthM * 100f)}x${"%.2f".format(heightM * 100f)}cm " +
                            "（姿态与可见性由调用方每帧写）",
                    )
                    HudPanelEntity(entity, material, name)
                }
                .onFailure { Log.w(TAG_HUD_PANEL, "HUD: 四边形创建失败（$name）-> ${it.message}") }
                .getOrNull()
        }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_HUD_PANEL = "SpaceTraveler"

/**
 * 换绑耗时超过它才记一行（毫秒）。
 *
 * 30 ms 的依据：正常 `setBaseColorTexture` 在本次实测里 <1 ms（`perf report raw` 的
 * `updateHud` 最大 6.7 ms 里就含着一次换绑）；30 ms 已经等于一帧的 3 倍，够格算"异常"。
 */
private const val HUD_BIND_SLOW_MS = 30.0

/** "换绑偏慢"日志的最小间隔（纳秒，2 s）：故障时可能每帧都慢，不能刷屏。 */
private const val HUD_BIND_SLOW_LOG_NANOS = 2_000_000_000L

/** 平台可点面的 id（四屏共用一条，见 `interaction/HudDeckSurfaceId`）。 */
private const val SURFACE_ID = HudDeckSurfaceId.DECK_PANEL
