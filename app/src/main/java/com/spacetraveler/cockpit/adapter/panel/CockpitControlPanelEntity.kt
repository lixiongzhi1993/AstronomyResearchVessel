package com.spacetraveler.cockpit.adapter.panel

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
import com.spacetraveler.cockpit.CockpitControlLayout
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.platform.attachInteractableSurface
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.setSurfaceInteractive
import com.spacetraveler.platform.toVector3
import com.spacetraveler.math.Vec3
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 座舱按钮面板在场景里的**一块发光四边形**（底座根的子实体）。
 *
 * ## 为什么不用 `hud/adapter/HudPanelEntity`
 *
 * 那块面板属于 HUD 模块（加法混合 + 自己的网格缓存），而这里要的是**底座附属件**：
 * 跟着推杆 / 摇杆根实体一起被搬走，深度测试要开（不能被仪表台挡住的地方还亮着）。
 * 跨 feature 模块 import 会让"删掉 hud 就编译不过"（`modular-decoupling.mdc`），
 * 所以保持独立的一份；与 `MediaBarEntity` 同一套贴图所有权纪律。
 *
 * ## 贴图所有权
 *
 * 1. 只在内容变化时提交上传（去重键由 [CockpitControlPanelRig] 保证）；
 * 2. 换绑时**先绑新的、再关旧的**；
 * 3. [close] 里关贴图、材质、网格，幂等。
 *
 * 线程：公开方法只在渲染线程调；贴图创建在调用方给的后台执行器上跑。
 */
class CockpitControlPanelEntity private constructor(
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

    /** 已经挂过可命中体积（幂等：每帧调也安全）。 */
    private var interactable: Boolean = false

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
                    Log.w(TAG, "COCKPIT-BUTTON: 贴图创建失败（$name）-> ${error.message}")
                    null
                } finally {
                    bitmap?.let { if (!it.isRecycled) it.recycle() }
                }
            pendingUpload.set(PendingUpload(created, widthPx, heightPx))
            // 失败也要放开忙标志，否则这块面板永远停在旧内容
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

    /**
     * 切换"能不能被平台眼追 / 捏合选中"（跟随 hud-4 收放 / 面板可见性）。
     *
     * @param interactive `true` = 挂碰撞体 + 可交互组件；`false` = 撤掉
     */
    fun setInteractive(interactive: Boolean) {
        if (this.interactable == interactive) return
        this.interactable = interactive
        entity.setSurfaceInteractive(interactive = interactive, label = name)
    }

    /**
     * 写**底座局部**姿态与尺寸（面板是底座根的子实体，搬底座时由平台矩阵带过来）。
     *
     * @param centerLocalM 面板中心（底座局部，米）
     * @param upLocal 面板上方向（底座局部）
     * @param toEyeLocal 面板正面朝向（底座局部，实体 +Z）
     * @param widthM 宽（米）
     * @param heightM 高（米）
     */
    fun applyLocalPose(
        centerLocalM: Vec3,
        upLocal: Vec3,
        toEyeLocal: Vec3,
        widthM: Float,
        heightM: Float,
    ) {
        val transform = entity.components[TransformComponent::class.java] ?: return
        val right = Vec3.cross(upLocal, toEyeLocal).normalized()
        transform.setPosition(centerLocalM.toVector3())
        transform.setQuaternion(
            quatFromBasis(
                xAxis = right.toVector3(),
                yAxis = upLocal.toVector3(),
                zAxis = toEyeLocal.toVector3(),
            ),
        )
        transform.setScaleVector(Vector3(widthM, heightM, 1f))
    }

    /** 一行诊断读数。 */
    fun describe(): String {
        val transform = entity.components[TransformComponent::class.java]
        val visible = entity.components[ModelComponent::class.java]?.isVisible
        val position = transform?.position
        return String.format(
            java.util.Locale.US,
            "%s pos=(%.3f,%.3f,%.3f)m vis=%s tex=%s 可点=%s",
            name,
            position?.x ?: 0f,
            position?.y ?: 0f,
            position?.z ?: 0f,
            visible ?: "?",
            textureSize ?: "—",
            interactable,
        )
    }

    /** 释放（幂等）：贴图 → 材质 → 网格。 */
    fun close() {
        TextureBinding.retire(texture, name)
        texture = null
        runCatching { material.close() }
        runCatching { mesh.close() }
        Log.i(TAG, "COCKPIT-BUTTON: 已释放 $name")
    }

    companion object {

        /**
         * 建一块面板四边形并挂到底座根下。
         *
         * @param content 场景内容容器（实体要挂进场景才会被渲染）
         * @param parent 底座根实体（`throttleRoot` / `stickRoot`）；`null` = 挂到场景根
         * @param name 实体名（`scene objects` 里区分用）
         * @param widthM 世界宽（米；父级缩放为 1 时等于局部宽度）
         * @param heightM 世界高（米）
         * @param artwork 只读标识在挂载前一次绘制，不注册碰撞体或输入组件
         * @return `null` = 网格或材质建不出来（按钮不显示，飞行照常）
         */
        fun create(
            content: SpatialViewContent,
            parent: com.pico.spatial.core.ecs.Entity?,
            name: String,
            widthM: Float,
            heightM: Float,
            artwork: (() -> Bitmap)? = null,
        ): CockpitControlPanelEntity? =
            runCatching {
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
                        "CockpitButtonQuad",
                    )
                // 加法混合：贴图底色是纯黑（不发光），芯片是亮色 —— 与 HUD 同一观感。
                // 深度测试开：面板是底座附属件，不能被它后面的东西"穿过来"。
                val material =
                    UnlitMaterial.create(BlendingMode.ADD).apply {
                        setBaseColor(Color4.WHITE)
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthWrite(false)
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
                val panel = CockpitControlPanelEntity(entity, material, quad, name)
                if (artwork != null) {
                    try {
                        val bitmap = artwork()
                        val texture = try {
                            TextureResource.create(bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                        panel.texture = texture
                        check(TextureBinding.bindBaseColor(material, texture, name))
                    } catch (error: Throwable) {
                        panel.close()
                        throw error
                    }
                }
                if (parent != null) {
                    parent.addChild(entity)
                } else {
                    content.addRoomEntity(entity)
                }
                // 平台能命中的体积：没有它，眼追 / 捏合永远选不中这块按钮面
                if (artwork == null) entity.attachInteractableSurface(label = name)
                Log.i(
                    TAG,
                    "COCKPIT-BUTTON: 面板已建 $name 尺寸=" +
                        "${"%.1f".format(widthM * 100f)}x${"%.1f".format(heightM * 100f)}cm",
                )
                panel
            }
                .onFailure { Log.w(TAG, "COCKPIT-BUTTON: 面板创建失败（$name）-> ${it.message}") }
                .getOrNull()

        /** 面板宽度取布局常量（建件与命中同一份）。 */
        fun widthOf(panel: CockpitControlLayout.Panel): Float =
            when (panel) {
                CockpitControlLayout.Panel.THROTTLE -> CockpitControlLayout.THROTTLE_PANEL_WIDTH_M
                CockpitControlLayout.Panel.STICK -> CockpitControlLayout.STICK_PANEL_WIDTH_M
            }

        /** 面板高度取布局常量。 */
        fun heightOf(panel: CockpitControlLayout.Panel): Float =
            when (panel) {
                CockpitControlLayout.Panel.THROTTLE -> CockpitControlLayout.THROTTLE_PANEL_HEIGHT_M
                CockpitControlLayout.Panel.STICK -> CockpitControlLayout.STICK_PANEL_HEIGHT_M
            }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG = "SpaceTraveler"
