package com.spacetraveler.telescope.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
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
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 支架屏准星旁的**目标名字条**（一块贴了文字的加法混合面片）。
 *
 * ## 为什么是贴图而不是网格
 *
 * 名字是中文（"太阳" / "地球" / "木卫二"），不可能用顶点拼字形；平台又没有
 * 3D 文字组件。能用的通道只有"`TextureResource.create(Bitmap)` +
 * `UnlitMaterial.setBaseColorTexture`"——`NavTargetReadoutQuad` 已经把这条
 * 通道在模拟器上跑通过（锁定读数面片）。
 *
 * 文字画成**白字 + 黑色背景**，材质用**加法混合**：黑色部分加 0，于是只有字浮在
 * 星空上，不需要 alpha 抠图（加法混合在平台上按 `rgb` 生效，alpha 不可靠）。
 *
 * ## 为什么异步 + 缓存
 *
 * `TextureResource.create` 在模拟器上单次 0.8–0.9 s（KB C50），同步做会卡住主线程。
 * 所以沿用 HUD 的三段式：**主线程判定名字变了 → 后台光栅化 + 建贴图 → 下一帧换绑**。
 * 另外按名字缓存（同一个目标来回看时不重复建）——缓存命中就立刻换绑，没有延迟。
 *
 * ## 什么时候显示
 *
 * 只有"已绑定贴图的名字 == 当前要显示的名字"时才显示：换名字的那几百毫秒里宁可空着，
 * 也不要把上一个目标的名字挂在新目标旁边（那是读数类界面最误导的错误）。
 */
@OptIn(ExperimentalSpatialApi::class)
class TelescopeNamePlate private constructor(
    private val root: Entity,
    private val paintEntity: Entity,
    private val material: UnlitMaterial,
    private val rasterizer: TelescopeNameRasterizer,
    private val executor: Executor,
) {

    /** 后台建好、等主线程换绑的贴图。 */
    private class PendingUpload(val texture: TextureResource?, val label: String)

    /** 在飞的任务；同一时刻只允许一个（否则扫过一串目标会堆一串 0.8 s 的建图）。 */
    private val pending = AtomicReference<PendingUpload?>(null)

    /** 是否有后台任务在跑。 */
    private val uploadBusy = AtomicBoolean(false)

    /** 名字 → 已建好的贴图（插入顺序淘汰）。 */
    private val cache = LinkedHashMap<String, TextureResource>()

    /** 已绑定贴图对应的名字；`null` = 还没有任何贴图。 */
    private var boundLabel: String? = null

    /** 当前绑在材质上的贴图（同时也在 [cache] 里，**不要**在这里重复关）。 */
    private var texture: TextureResource? = null

    /** 本帧要显示的名字；`null` = 不显示。 */
    private var wanted: String? = null

    /** 可见性幂等写入的缓存值。 */
    private var visible: Boolean? = null

    /** 叠层整体是否可见（`TelescopePanelRig.setVisible` 转发进来；默认可见）。 */
    private var globallyVisible: Boolean = true

    /**
     * 设置本帧要显示的名字（每帧调用）。
     *
     * @param label 目标名；`null` / 空串 = 隐藏名字条
     */
    fun setLabel(label: String?) {
        val wantedLabel = label?.trim()?.takeIf { it.isNotEmpty() }
        if (wantedLabel == wanted) {
            applyVisibility()
            return
        }
        wanted = wantedLabel
        if (wantedLabel == null) {
            applyVisibility()
            return
        }
        val cached = cache[wantedLabel]
        if (cached != null) {
            bind(cached, wantedLabel)
        } else {
            submit(wantedLabel)
        }
        applyVisibility()
    }

    /**
     * 主线程换绑后台建好的贴图（每帧一次，**必须在主线程**）。
     */
    fun pump() {
        val done = pending.getAndSet(null) ?: return
        uploadBusy.set(false)
        val created = done.texture
        if (created == null) return
        cache[done.label] = created
        // 结果回来时玩家可能已经看向别处：仍然放进缓存，但只在本帧仍要它时换绑
        if (done.label == wanted) bind(created, done.label)
        evictIfNeeded()
        applyVisibility()
    }

    /** 释放（幂等）：贴图、材质、实体。 */
    fun dispose() {
        pending.getAndSet(null)?.texture?.let { runCatching { it.close() } }
        cache.values.forEach { runCatching { it.close() } }
        cache.clear()
        texture = null
        boundLabel = null
        runCatching { material.close() }
        runCatching { root.destroy() }
    }

    /** 一行读数（`telescope status`）。 */
    fun describe(): String =
        "名字条=${wanted ?: "关"}${if (boundLabel == wanted && wanted != null) "" else "（等贴图）"} 缓存=${cache.size}"

    /** 把贴图换绑到材质（主线程）。贴图的关闭只发生在缓存淘汰，不在这里。 */
    private fun bind(created: TextureResource, label: String) {
        if (texture === created) {
            boundLabel = label
            return
        }
        texture = created
        boundLabel = label
        runCatching { material.setBaseColorTexture(created) }
            .onFailure { Log.w(TAG_NAME_PLATE, "TELESCOPE-PLATE: 换绑名字贴图失败 -> ${it.message}") }
    }

    /**
     * 缓存淘汰：超过上限时关掉**最久远的、且当前没绑在材质上**的那一张。
     *
     * 正在显示的那张永远不会被淘汰 —— 关掉它会让面片变成黑块（贴图已释放）。
     */
    private fun evictIfNeeded() {
        while (cache.size > MAX_CACHED_LABELS) {
            val candidate = cache.keys.firstOrNull { cache[it] !== texture } ?: return
            runCatching { cache.remove(candidate)?.close() }
        }
    }

    /** 提交一次后台光栅化任务（节流：同一时刻只飞一个）。 */
    private fun submit(label: String) {
        if (!uploadBusy.compareAndSet(false, true)) return
        val task =
            Runnable {
                var bitmap: Bitmap? = null
                val created =
                    try {
                        bitmap = rasterizer.render(label)
                        TextureResource.create(bitmap)
                    } catch (error: Throwable) {
                        Log.w(TAG_NAME_PLATE, "TELESCOPE-PLATE: 名字光栅化 / 建贴图失败 -> ${error.message}")
                        null
                    } finally {
                        bitmap?.let { if (!it.isRecycled) it.recycle() }
                    }
                pending.set(PendingUpload(created, label))
            }
        try {
            executor.execute(task)
        } catch (error: Throwable) {
            uploadBusy.set(false)
            Log.w(TAG_NAME_PLATE, "TELESCOPE-PLATE: 后台任务提交失败 -> ${error.javaClass.simpleName}")
        }
    }

    /** 可见性 = 有要显示的名字 && 绑定贴图的名字与它一致 && 叠层整体可见。 */
    private fun applyVisibility() {
        val show = wanted != null && boundLabel == wanted && globallyVisible
        if (visible == show) return
        visible = show
        // 必须写到**带网格的那个子实体**上：`root` 是纯 `Entity()`（没有 `ModelComponent`），
        // 给 root 写 `isVisible` 是空操作 —— 之前名字条因此永远是"该显示却没切到显示"的状态。
        runCatching { paintEntity.components[ModelComponent::class.java]?.isVisible = show }
    }

    /**
     * 叠层整体显隐（由 [com.spacetraveler.telescope.adapter.TelescopePanelRig.setVisible] 转发）。
     *
     * @param visible `false` = 整块支架屏被关掉（离开望远镜视角 / 拆装），名字条一起消失
     */
    fun setVisible(visible: Boolean) {
        if (globallyVisible == visible) return
        globallyVisible = visible
        applyVisibility()
    }

    companion object {

        /** 日志标签（与望远镜其余链路同一个，方便一次筛全）。 */
        private const val TAG_NAME_PLATE = "ST-TELESCOPE-PANEL"

        /** 名字条的物理尺寸（米）：宽 / 高。 */
        const val PLATE_WIDTH_M: Float = 0.070f
        const val PLATE_HEIGHT_M: Float = 0.012f

        /**
         * 名字条中心相对面板中心的偏移（米）。
         *
         * `x` 用 **−0.042**：面板本地 −X 是观测者的**右手边**（正面朝 −Z），
         * 名字条要在准星右侧，所以取负。`y = +0.010` 抬到准星上方一点。
         */
        const val PLATE_OFFSET_X_M: Float = -0.042f

        /** 名字条相对面板中心的高度（米，正 = 上）。 */
        const val PLATE_OFFSET_Y_M: Float = 0.010f

        /** 名字条所在的层（米，越负越靠近观测者；在准星之后一点，避免共面）。 */
        const val PLATE_Z_M: Float = -0.0009f

        /** 同时缓存多少个名字的贴图。 */
        private const val MAX_CACHED_LABELS: Int = 10

        /**
         * 在面板叠层根下建出名字条。
         *
         * @param parent 面板叠层根（`TelescopePanelRoot`）
         * @param executor 后台执行器（组合根提供，与 HUD 贴图共用一条线程）
         * @param typeface 字体（组合根传入 HUD 已选好的那个，避免缺中文字形画成方框）
         * @return 名字条；缺执行器 / 字体或平台拒绝时 `null`（准星照常工作，只是不显示名字）
         */
        fun attach(parent: Entity, executor: Executor?, typeface: Typeface?): TelescopeNamePlate? {
            if (executor == null || typeface == null) {
                Log.i(TAG_NAME_PLATE, "TELESCOPE-PLATE: 缺执行器 / 字体，名字条不建（准星照常）")
                return null
            }
            return runCatching {
                    val material =
                        UnlitMaterial.create(BlendingMode.ADD).apply {
                            setBaseColor(Color4.WHITE)
                            setCullingMode(MaterialCullingMode.NONE)
                            setDepthWrite(false)
                            setDepthTest(true)
                            setApplyToneMapping(false)
                            setOpacity(1f)
                        }
                    val mesh =
                        MeshResource.createWithMeshModel(unitQuadModel(), plateBoundingBox(), "TelescopeNamePlateMesh")
                    val entity =
                        ModelEntity(mesh = mesh, material = material).apply {
                            setName("TelescopeNamePlate")
                            components[TransformComponent::class.java]?.let { transform ->
                                transform.setPosition(Vector3(PLATE_OFFSET_X_M, PLATE_OFFSET_Y_M, PLATE_Z_M))
                                transform.setScaleVector(Vector3(PLATE_WIDTH_M, PLATE_HEIGHT_M, 1f))
                            }
                        }
                    val root = Entity().apply { setName("TelescopeNamePlateRoot") }
                    root.addChild(entity)
                    parent.addChild(root)
                    TelescopeNamePlate(
                        root = root,
                        paintEntity = entity,
                        material = material,
                        rasterizer = TelescopeNameRasterizer(typeface),
                        executor = executor,
                    )
                }
                .onFailure { error ->
                    Log.w(
                        TAG_NAME_PLATE,
                        "TELESCOPE-PLATE: 名字条建立失败（名字不显示，准星照常）-> " +
                            "${error.javaClass.simpleName}: ${error.message}",
                    )
                }
                .getOrNull()
        }

        /**
         * 单位四边形（−0.5…0.5，法线 −Z 朝观测者）；缩放由 `TransformComponent` 给。
         *
         * ## UV 必须显式给，而且 `u` 与局部 `x` **反向**
         *
         * 不写 `uv0` 时平台采样不到 UV（整片面片只取到一个纹素），名字根本不显示。
         * 而屏面正面朝 −Z 意味着本地 `+X` 在观测者**左手边**，所以"贴图左边（`u = 0`）"
         * 必须落在本地 `+X` 上，字才不是镜像的 —— 与 `HudPanelSpec` 的"+Z 正面"约定
         * 正好相反（那里 `u = 0` 在 −X）。
         */
        private fun unitQuadModel(): MeshModel {
            val positions =
                listOf(
                    Vector3(-0.5f, -0.5f, 0f),
                    Vector3(0.5f, -0.5f, 0f),
                    Vector3(0.5f, 0.5f, 0f),
                    Vector3(-0.5f, 0.5f, 0f),
                )
            val normals = List(4) { Vector3(0f, 0f, -1f) }
            val colors = List(4) { Color4.WHITE }
            val uv0 =
                listOf(
                    Vector2(1f, 0f),
                    Vector2(0f, 0f),
                    Vector2(0f, 1f),
                    Vector2(1f, 1f),
                )
            val indices = listOf(0, 1, 2, 0, 2, 3)
            return MeshModel(
                positions = positions,
                triangleIndices = indices,
                normals = normals,
                colors = colors,
                uv0 = uv0,
            )
        }

        /** 包围盒：单位四边形的半尺寸（缩放前）。 */
        private fun plateBoundingBox(): BoundingBox = BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.005f))
    }
}

/**
 * 名字条的光栅化器：把一行中文 / 数字画进**白字黑底**的位图。
 *
 * 黑底不是"背景"而是加法混合的零点：画到材质上时只有字会加进画面。
 */
internal class TelescopeNameRasterizer(private val typeface: Typeface) {

    /** 复用的画笔：字号每次 `render` 里重设，省一次对象分配。 */
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = this@TelescopeNameRasterizer.typeface
            isSubpixelText = true
            color = Color.WHITE
        }

    /**
     * 画一行名字。
     *
     * @param label 名字（中文 / 数字都可）
     * @return 新位图（调用方负责 `recycle`）；背景纯黑
     */
    fun render(label: String): Bitmap {
        val width = TEXTURE_WIDTH_PX
        val height = TEXTURE_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val maxWidth = width - 2f * PADDING_PX
        val text = fit(label, maxWidth)
        paint.color = Color.WHITE
        paint.textSize = TEXT_PX
        val baseline = (height + paint.textSize) * 0.5f - paint.descent()
        canvas.drawText(text, PADDING_PX, baseline, paint)
        return bitmap
    }

    /** 字号缩到放得下；再放不下就从尾部截断（名字的有效信息在开头）。 */
    private fun fit(text: String, maxWidth: Float): String {
        var size = TEXT_PX
        paint.textSize = size
        while (size > MIN_TEXT_PX && paint.measureText(text) > maxWidth) {
            size -= TEXT_SIZE_STEP_PX
            paint.textSize = size
        }
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ELLIPSIS) > maxWidth) end--
        return text.substring(0, end) + ELLIPSIS
    }

    private companion object {

        /** 贴图宽（像素）：与 0.070 m 的面片同宽高比（5.83）。 */
        const val TEXTURE_WIDTH_PX = 384

        /** 贴图高（像素）。 */
        const val TEXTURE_HEIGHT_PX = 66

        /** 左右留白（像素）。 */
        const val PADDING_PX = 8f

        /** 字号（像素）：贴图 66 px 高，字高约 40 px。 */
        const val TEXT_PX = 40f

        /** 缩字号的下限。 */
        const val MIN_TEXT_PX = 16f

        /** 每次缩多少像素。 */
        const val TEXT_SIZE_STEP_PX = 2f

        /** 截断后缀。 */
        const val ELLIPSIS = "…"
    }
}
