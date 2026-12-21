package com.spacetraveler.media.adapter

import com.spacetraveler.platform.addRoomEntity
import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.media.MediaBarPose
import com.spacetraveler.platform.attachInteractableSurface
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.setSurfaceInteractive
import com.spacetraveler.platform.toVector3
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * **播放控制条**在场景里的那一块实心四边形。
 *
 * ## 与 `hud/adapter/HudPanelAdapter` 的关系（为什么看起来像抄的）
 *
 * `hud` 里的 `HudPanelEntity` 用的是**加法混合**（黑 = 透明），这是 HUD 的形态；
 * 而控制条必须**压暗**画面才读得清，所以这里用 `BlendingMode.OPAQUE`。
 * 两者只差"混合方式 + 各约 130 行实体管理"，但跨 feature 模块 import 会让
 * 「删掉 hud 就编译不过」（违反 `modular-decoupling.mdc`）。所以这里保持独立的一份，
 * 只保留本模块真正需要的接口；将来若要合并，应提到公共渲染模块，而不是互相 import。
 *
 * ## 贴图所有权（与 HUD 同一条纪律）
 *
 * 每帧失败重传会吃满空间渲染池（KB C30），所以：
 * 1. 只在内容变化时提交上传（由 `MediaImmersiveBarRig` 的去重键保证）；
 * 2. 换绑时**先绑新的、再关旧的**；
 * 3. `close()` 里关贴图、材质、网格，幂等。
 *
 * 线程：公开方法只在渲染线程调；贴图创建在调用方给的后台执行器上跑。
 */
class MediaBarEntity private constructor(
    val entity: ModelEntity,
    private val material: UnlitMaterial,
    private val mesh: MeshResource,
    private val name: String,
) {

    /** 后台建好、等主线程换绑的贴图。只允许一个 in-flight。 */
    private class PendingUpload(val texture: TextureResource?, val widthPx: Int, val heightPx: Int)

    private val pendingUpload = AtomicReference<PendingUpload?>(null)

    /** 是否有后台任务在跑：`true` 时本帧直接丢（避免排队堆积）。 */
    private val uploadBusy = AtomicBoolean(false)

    /** 当前绑在材质上的贴图；`null` = 还没有一帧上传成功。 */
    private var texture: TextureResource? = null

    /** 当前贴图像素尺寸（日志用）。 */
    var textureSize: String? = null
        private set

    /** 实体当前是否可见（避免重复写 ECS）。 */
    var visible: Boolean = true
        private set

    /** 写姿态：位置 / 朝向 / 尺寸一次写完。 */
    fun applyPose(pose: MediaBarPose) {
        val transform = entity.components[TransformComponent::class.java] ?: return
        transform.setPosition(pose.centerM.toVector3())
        transform.setQuaternion(
            quatFromBasis(
                xAxis = pose.rightAxis().toVector3(),
                yAxis = pose.upAxis.toVector3(),
                zAxis = pose.toEye.toVector3(),
            ),
        )
        transform.setScaleVector(Vector3(pose.widthM, pose.heightM, 1f))
    }

    /** 显示 / 隐藏（隐藏只改可见性，不摘实体）。 */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
            .onFailure { Log.w(TAG, "MEDIA-BAR: 可见性写入失败 -> ${it.message}") }
        // 隐藏时必须一起关掉可命中体积：碰撞体不跟着可见性走，否则收起的控制条
        // 会继续抢走眼追落点与捏合点击（表现为"看着画面中心，点下去没反应"）
        entity.setSurfaceInteractive(visible, label = name)
    }

    /**
     * 提交一次后台上传（光栅化 + 建贴图都在 [executor] 上）。
     *
     * @return `true` = 真的提交了；`false` = 上一张还没建完（调用方下帧重试）
     */
    fun uploadAsync(producer: () -> Bitmap?, executor: Executor): Boolean {
        if (!uploadBusy.compareAndSet(false, true)) return false
        executor.execute {
            var bitmap: Bitmap? = null
            var widthPx = 0
            var heightPx = 0
            val created =
                try {
                    bitmap = producer()
                    widthPx = bitmap?.width ?: 0
                    heightPx = bitmap?.height ?: 0
                    bitmap?.let { TextureResource.create(it) }
                } catch (error: Throwable) {
                    Log.w(TAG, "MEDIA-BAR: 贴图创建失败 -> ${error.message}")
                    null
                } finally {
                    bitmap?.let { if (!it.isRecycled) it.recycle() }
                }
            pendingUpload.set(PendingUpload(created, widthPx, heightPx))
            // 失败也要放开忙标志，否则这张条永远停在旧内容
            uploadBusy.set(false)
        }
        return true
    }

    /**
     * 主线程换绑（O(1)）。
     *
     * @return 是否本帧换上了新图
     */
    fun pumpPendingUpload(): Boolean {
        val pending = pendingUpload.getAndSet(null) ?: return false
        val created = pending.texture ?: return false
        val previous = texture
        material.setBaseColorTexture(created)
        texture = created
        textureSize = "${pending.widthPx}x${pending.heightPx}"
        // 先绑新的、再关旧的：写反会让正在被引用的贴图被释放（画面变白）
        previous?.let { runCatching { it.close() } }
        return true
    }

    /** 一行诊断读数。 */
    fun describe(): String {
        val transform = entity.components[TransformComponent::class.java]
        val position = transform?.position
        val visibleNow = entity.components[ModelComponent::class.java]?.isVisible
        return "pos=" +
            (position?.let {
                String.format(java.util.Locale.US, "(%.2f,%.2f,%.2f)m", it.x, it.y, it.z)
            } ?: "—") +
            " vis=$visibleNow tex=${textureSize ?: "—"}"
    }

    /** 释放（幂等）：贴图 → 材质 → 网格。 */
    fun close() {
        texture?.let { runCatching { it.close() } }
        texture = null
        runCatching { material.close() }
        runCatching { mesh.close() }
        Log.i(TAG, "MEDIA-BAR: 已释放 $name")
    }

    companion object {

        /**
         * 建控制条四边形。
         *
         * @param content 场景内容容器
         * @param name 实体名（`scene objects` 里区分用）
         * @param widthM 初始宽度（米）
         * @param heightM 初始高度（米）
         * @return `null` = 网格或材质建不出来（控制条不显示，播放照常）
         */
        fun create(
            content: SpatialViewContent,
            name: String,
            widthM: Float,
            heightM: Float,
        ): MediaBarEntity? =
            runCatching {
                // 单位四边形：尺寸只体现在 Transform 的缩放上，换尺寸不需要重建网格
                val model =
                    MeshModel(
                        positions =
                            listOf(
                                Vector3(-0.5f, -0.5f, 0f),
                                Vector3(0.5f, -0.5f, 0f),
                                Vector3(0.5f, 0.5f, 0f),
                                Vector3(-0.5f, 0.5f, 0f),
                            ),
                        triangleIndices = listOf(0, 1, 2, 0, 2, 3),
                        normals = List(4) { Vector3(0f, 0f, 1f) },
                        uv0 =
                            listOf(
                                Vector2(0f, 0f),
                                Vector2(1f, 0f),
                                Vector2(1f, 1f),
                                Vector2(0f, 1f),
                            ),
                    )
                val quad =
                    MeshResource.createWithMeshModel(
                        model,
                        BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)),
                        "MediaBarQuad",
                    )
                val material =
                    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                        setBaseColor(Color4.WHITE)
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthWrite(true)
                        setDepthTest(true)
                        setApplyToneMapping(false)
                        setOpacity(1f)
                    }
                val entity =
                    ModelEntity(mesh = quad, material = material).apply {
                        setName(name)
                    }
                entity.components[TransformComponent::class.java]?.setScaleVector(
                    Vector3(widthM, heightM, 1f),
                )
                content.addRoomEntity(entity)
                // 平台能命中的体积：没有它，眼追 / 捏合永远选不中这条控制条
                // （2026-12-07 真机实测的断点就在这里，见 `interaction/SpatialClick.kt`）
                entity.attachInteractableSurface(label = name)
                Log.i(
                    TAG,
                    "MEDIA-BAR: 控制条已建 $name 尺寸=" +
                        "${"%.0f".format(widthM * 100f)}x${"%.0f".format(heightM * 100f)}cm（贴图后台生成）",
                )
                MediaBarEntity(entity, material, quad, name)
            }
                .onFailure { Log.w(TAG, "MEDIA-BAR: 控制条创建失败（$name）-> ${it.message}") }
                .getOrNull()
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG = "SpaceTraveler"
