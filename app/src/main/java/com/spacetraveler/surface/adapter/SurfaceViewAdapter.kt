package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.surface.SurfaceViewImage

/**
 * `surface` 域的 **T2 窗面投影适配层**：把一张 [SurfaceViewImage] 变成场景里的一块四边形。
 *
 * ## 为什么是"贴图 + 四边形"而不是"每帧重写网格"
 *
 * 平台每帧能重写的顶点预算只有约 700 个（`landing-and-terrain.md` §6.1：
 * `replaceWithMeshModel` ≈ 11.5 ms / 1000 顶点）。按这个预算，一个 625 顶点的块
 * 只够画出 25×25 个采样点；而一张 144×96 的位图是 **13,824** 个采样点，
 * 且 `TextureResource.create` 的成本几乎与像素数无关（对象成本，不是逐像素搬运）。
 *
 * 所以"靠近时地表放大"用**贴图**表达，四边形只负责承载它 —— 网格一次建好、
 * 之后每帧只换贴图与变换。
 *
 * ## 贴图所有权（**必须遵守**，否则显存泄漏）
 *
 * `TextureResource` 占的是 `com.pico.spatial.runtime` 的独立内存池（KB C30），
 * 不 `close()` 就一直是占着的。本文件里 [createSurfaceViewTexture] 的产物**归调用方所有**：
 * 换贴图时必须先 `setBaseColorTexture(new)`，再 `close()` 旧的那张
 * （顺序反了会让正在被引用的贴图被释放 —— [SurfaceWindowMaterialSlot] 已经按正确顺序封装）。
 */

/** 日志标签（与 `PortholeSpace` 同一串，便于一次筛出整条链路）。 */
private const val TAG_SURFACE_ADAPTER = "SpaceTraveler"

/**
 * 一块**填满窗面**的四边形（局部 `+X` 右、`+Y` 上、`+Z` 朝玩家），**单位尺寸 1×1**。
 *
 * 为什么是单位尺寸而不是直接按米建：窗面尺寸随天体角径每帧都在变
 * （`2·d·tanθ`），按米建就要每帧重建网格 —— 而 `createWithMeshModel` 是 0.5 s 级的操作。
 * 单位网格 + 实体缩放只有一次矩阵乘法，尺寸变化是免费的。
 *
 * 顶点顺序（从 `+Z` 看是逆时针，即正面朝玩家）：
 * `0 = 左下、1 = 右下、2 = 右上、3 = 左上`；`uv0` 与该顺序一致，
 * 所以纹理的 `v = 1` 落在**上边缘**，与 `SurfaceViewImage` 的"第 0 行是顶部"对齐
 * （行方向的翻转在 `SurfaceViewRasterizer` 里一次性处理过，这里不再翻第二次）。
 */
fun createSurfaceViewQuadMeshModel(): MeshModel {
    val half = 0.5f
    val positions =
        listOf(
            Vector3(-half, -half, 0f),
            Vector3(half, -half, 0f),
            Vector3(half, half, 0f),
            Vector3(-half, half, 0f),
        )
    // UnlitMaterial 不用法线，但缺省法线会让平台的剔除模式行为不确定，显式给 +Z
    val normals = List(4) { Vector3(0f, 0f, 1f) }
    val uvs =
        listOf(
            Vector2(0f, 0f),
            Vector2(1f, 0f),
            Vector2(1f, 1f),
            Vector2(0f, 1f),
        )
    return MeshModel(
        positions = positions,
        triangleIndices = listOf(0, 1, 2, 0, 2, 3),
        normals = normals,
        uv0 = uvs,
    )
}

/**
 * 建窗面四边形的网格资源（单位尺寸，跨窗共用一份即可）。
 *
 * `createWithMeshModel` 实测约 0.5 s（KB 06 §7.4），所以**只在建窗时调一次**；
 * 之后相邻高度变化只改实体的缩放，不重建网格。
 *
 * @param name 资源名（出现在平台日志里，便于排查泄漏）
 */
fun createSurfaceViewQuadResource(name: String = "SurfaceWindowQuad"): MeshResource =
    MeshResource.createWithMeshModel(createSurfaceViewQuadMeshModel(), unitQuadBoundingBox(), name)

/**
 * 单位四边形的包围盒。
 *
 * `BoundingBox(center, halfExtent)` 的第二个参数是**半尺寸**（KB 06 已用 `javap` 核对）。
 * 留 1.05 倍余量：包围盒只参与视锥剔除，偏大没有代价，偏小会让窗面在边缘被整块剔掉。
 * 厚度给 1 cm：四边形没有厚度，零厚度的包围盒在退化视角下可能被判为不可见。
 */
fun unitQuadBoundingBox(): BoundingBox =
    BoundingBox(Vector3.ZERO, Vector3(BOUNDING_HALF_EXTENT, BOUNDING_HALF_EXTENT, 0.01f))

/**
 * 把一张窗面图像写成 **[Bitmap]**（**纯 CPU，不碰 GPU 资源池**）。
 *
 * 与 [createSurfaceViewTexture] 拆开，是为了让"位图准备"和"贴图创建"能分在**两个线程**：
 * 实测 `TextureResource.create` 在模拟器上单次 800–900 ms（BUG-0065），它必须在后台线程，
 * 否则每上传一次就卡死一帧。位图准备（分配 + `setPixels`）只有几十微秒，留在主线程无所谓。
 *
 * @param image 光栅化结果
 * @return 新位图；**归调用方所有**，上传完成后要 `recycle()`
 */
fun surfaceViewBitmapOf(image: SurfaceViewImage): Bitmap {
    val bitmap = Bitmap.createBitmap(image.widthPx, image.heightPx, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(image.argb, 0, image.widthPx, 0, 0, image.widthPx, image.heightPx)
    return bitmap
}

/**
 * 把位图变成 GPU 贴图。
 *
 * ## 线程约束（**实测过的事，不要想当然**）
 *
 * 官方 api-reference 的 `TextureResource.create` **没有** `@MainThread` 标注
 * （`MeshResource.createWithMeshModel` 同样没有），文档只建议"复杂资源用协程加载"。
 * 所以本项目按"允许后台"实现（`PortholeSpace` 的 `ST-T2-Upload` 单线程执行器），
 * 并在**失败时降级回主线程同步上传** —— 两种平台的差异只在这一处兜底。
 *
 * 已知坑：**几乎全透明**的位图会被拒（`INVALID_CONTENT`），见 `StarGlareTexture.kt`。
 *
 * @param bitmap 源位图（调用期间不可修改）
 * @return GPU 贴图；**归调用方所有**，换下来时必须 `close()`
 */
fun createSurfaceViewTextureFromBitmap(bitmap: Bitmap): TextureResource = TextureResource.create(bitmap)

/**
 * 把一张窗面图像上传成 GPU 贴图（**同步版**，主线程兜底路径用）。
 *
 * `alpha` 恒按图像里的值写：未命中地表的像素 alpha = 0，配合
 * [BlendingMode.TRANSPARENT] 就是"地平线以上什么都没有"。
 *
 * ⚠️ **已知限制**：几乎全透明的位图 `TextureResource.create` 会报 `INVALID_CONTENT`
 * （`StarGlareTexture.kt` 有记录）。曲壳带（60°–85°）圆面必然占满大部分画面，
 * 所以正常路径不会碰到；但"只扫到边缘"的极端视角需要调用方自己兜住
 * （见 [SurfaceWindowMaterialSlot.upload] 的失败分支）。
 *
 * @param image 光栅化结果
 * @return GPU 贴图；**归调用方所有**，换下来时必须 `close()`
 */
fun createSurfaceViewTexture(image: SurfaceViewImage): TextureResource {
    val bitmap = surfaceViewBitmapOf(image)
    try {
        return createSurfaceViewTextureFromBitmap(bitmap)
    } finally {
        // Bitmap 只在 CPU 侧用一次，上传完立刻回收（8 位 ARGB 的 144×96 只有 55 KB，
        // 但每帧一张就是每秒十几 MB 的垃圾）
        bitmap.recycle()
    }
}

/**
 * 窗面材质：无光照 + 基色白 + 贴图 + 双面。
 *
 * ## 四个必须显式设置的项
 *
 * | 项 | 值 | 不设会怎样 |
 * | --- | --- | --- |
 * | 基色 | 白 `(1,1,1,1)` | 默认基色不一定白，贴图会被乘暗（S0 探针踩过） |
 * | 剔除 | [MaterialCullingMode.NONE] | 四边形朝墙外侧时整块被剔掉，窗外一片空白 |
 * | 混合 | [BlendingMode.TRANSPARENT] | 地平线以上的像素会被画成黑方块 |
 * | 色调映射 | `false` | **有可见压暗**：平台默认 `true`，实测把 50% 灰压到 22%、纯白压到 80%（KB C56） |
 *
 * 色调映射必须关的理由不只是"和别处一致"：行星地表与它背后的星空**画在同一扇窗里**
 * （星空层全部关了映射，见 `universe/PortholeSpace.kt`），一边映射一边不映射会在
 * 地平线 / 晨昏线交界处跳一个亮度台阶。
 */
fun createSurfaceViewMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setCullingMode(MaterialCullingMode.NONE)
        // 窗面是"贴在天空里的一张图"，不写深度：否则会挡住同一方向的其他天空层
        setDepthWrite(false)
        setDepthTest(true)
        setApplyToneMapping(false)
    }

/**
 * 一块窗面的**贴图槽**：持有材质与当前贴图，负责"换新图 → 关旧图"的顺序与失败降级。
 *
 * ## 为什么要单独封装
 *
 * 换贴图的正确顺序是 `setBaseColorTexture(new)` 然后 `close(old)`。写反了会释放
 * 正在被材质引用的贴图（画面变白/黑，且日志里看不出原因）；漏了 `close` 会一路吃满
 * 显存池。这两件事都不该让每个调用点各写一遍。
 *
 * ## 失败降级
 *
 * `create` 可能因为资源池紧张或"几乎全透明"而抛异常。此时**保留上一张贴图**
 * （画面停在上一帧的表面，仍能看出是地表），并只打一次警告 ——
 * 每帧重复申请失败会把日志刷爆（`PortholeSpace` 的程序化天图踩过同一条）。
 */
class SurfaceWindowMaterialSlot {

    /** 窗面材质（一次创建，之后只换贴图）。 */
    val material: UnlitMaterial = createSurfaceViewMaterial()

    /** 当前绑在材质上的贴图；`null` = 还没有任何一帧成功过。 */
    private var texture: TextureResource? = null

    /** 已经打过一次上传失败警告（避免每帧刷日志）。 */
    private var warnedOnFailure = false

    /**
     * 上一次写进材质的整体不透明度（跨带淡化）。
     *
     * 初值 1 = 与 [createSurfaceViewMaterial] 的基色 alpha 一致：斜坡没启动时
     * 一次都不写材质（`setBaseColor` 有 IPC 成本，每窗每帧写一次是纯浪费）。
     */
    private var lastOpacity: Float = 1f

    /**
     * 当前贴图是否**属于这一颗天体**。
     *
     * 换天体时贴图槽里还是上一颗的地表（那张图不删 —— 反复关闭会让渲染池碎片化，
     * 见 KB C30），但它**绝不能显示**：进带首帧会看到"另一颗行星"的地表。
     * 所以用这个标记把"有图"与"图是这一颗的"分开，`hasTexture` 两者都要满足。
     */
    private var contentFresh = true

    /** 是否已经有一张**属于当前天体**的可显示图像。 */
    val hasTexture: Boolean get() = texture != null && contentFresh

    /**
     * 把内容标脏：保留旧贴图（省一次 `TextureResource.create`），但在下一次
     * [upload] / [bind] 成功之前不让它显示。
     *
     * 用于"换天体"：调用方随后会重新光栅化同一扇窗，成功时自动恢复可见。
     */
    fun markStale() {
        contentFresh = false
    }

    /**
     * 设置这一块窗面的整体不透明度（跨带交叉淡化用）。
     *
     * 只改材质基色的 alpha：贴图里的 alpha（地平线以上 = 0）继续逐像素生效，
     * 两者相乘得到"整块淡入淡出"。材质本来就是 `TRANSPARENT`，所以这条是即时的，
     * 不需要重建材质或贴图。
     *
     * @param opacity 0 = 完全透出（露出后面的球面代理 / 星空），1 = 满强度
     */
    fun setOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        if (clamped == lastOpacity) return
        lastOpacity = clamped
        runCatching { material.setBaseColor(Color4(1f, 1f, 1f, clamped)) }
    }

    /**
     * 上传新一帧并换绑。
     *
     * @param image 光栅化结果
     * @return 是否成功；失败时画面保持上一帧
     */
    fun upload(image: SurfaceViewImage): Boolean {
        val created =
            try {
                createSurfaceViewTexture(image)
            } catch (error: Throwable) {
                if (!warnedOnFailure) {
                    warnedOnFailure = true
                    Log.w(TAG_SURFACE_ADAPTER, "SURFACE-VIEW: 贴图上传失败（保留上一帧）-> ${error.message}")
                }
                return false
            }
        val previous = texture
        // 守卫：平台的写入是异步的，贴图在"调用"与"落盘"之间被关掉会从线程池协程里抛
        // `closed TextureResource`，`runCatching` 拦不住（见 `TextureBinding` 的说明）。
        // 无效时保持上一帧的图（`contentFresh` 也不动，避免把死图当可显示）。
        // 这张新图没人会再引用，当场关掉（对已关闭的资源 `close()` 是空操作）。
        if (!TextureBinding.bindBaseColor(material, created, SITE_SLOT_UPLOAD)) {
            if (created !== previous) runCatching { created.close() }
            return false
        }
        texture = created
        contentFresh = true
        // 顺序：先换绑，再关旧图。旧图可能还有一帧前的写入在排队，所以走延迟退役
        // （`TextureBinding` 文件头：异步写入撞到已关闭贴图会从平台协程里抛异常）。
        if (previous !== created) TextureBinding.retire(previous, SITE_SLOT_UPLOAD_RETIRE)
        return true
    }

    /**
     * 换绑一张**已经建好**的贴图，并关掉旧的。
     *
     * 顺序不能反：先 `setBaseColorTexture(new)` 再 `close(old)` —— 反了会释放正在被
     * 材质引用的贴图（画面变白/黑，且日志里看不出原因）。
     *
     * 与 [upload] 的区别只是"贴图由谁建"：本方法接受后台线程建好的贴图，
     * 自己只在**主线程**做换绑与释放。
     *
     * @param created 新贴图（归本槽所有；本方法会接管它的生命周期）
     */
    fun bind(created: TextureResource) {
        val previous = texture
        if (!TextureBinding.bindBaseColor(material, created, SITE_SLOT_BIND)) {
            // 新图无效：保持上一帧，并且关掉它（没人会再引用它，留着只是占池子）
            if (created !== previous) runCatching { created.close() }
            return
        }
        texture = created
        contentFresh = true
        // 同一张图换绑给自己时**绝不能**关：平台的写入是异步的，
        // "先绑→再关同一张"会让异步写入撞到已关闭的资源（`TextureBinding` 文件头有实测）。
        // 旧图走延迟退役：它上一帧也交出去过，队列里可能还有一次写入。
        if (previous !== created) TextureBinding.retire(previous, SITE_SLOT_BIND_RETIRE)
    }

    /**
     * 记一次上传失败（**只警告一次**，避免每帧刷日志），画面保持上一帧。
     *
     * @param message 失败原因（可为 `null`）
     */
    fun noteFailure(message: String?) {
        if (warnedOnFailure) return
        warnedOnFailure = true
        Log.w(TAG_SURFACE_ADAPTER, "SURFACE-VIEW: 贴图上传失败（保留上一帧）-> $message")
    }

    /** 释放贴图与材质（场景销毁 / 该窗不再需要曲壳带时）。 */
    fun close() {
        // 拆场这一刻正是"上一帧的写入还在排队"的高发点（木星出舱闪退的现场）：
        // 贴图延迟退役，材质仍当场关（材质自己不再被写入）。
        TextureBinding.retire(texture, SITE_SLOT_CLOSE_RETIRE)
        texture = null
        contentFresh = true
        runCatching { material.close() }
    }
}

/** 把 `SurfaceWindowMaterialSlot` 建出来；创建材质失败时返回 `null`（该窗退回纯几何代理）。 */
fun createSurfaceWindowMaterialSlot(): SurfaceWindowMaterialSlot? =
    runCatching { SurfaceWindowMaterialSlot() }
        .onFailure { Log.w(TAG_SURFACE_ADAPTER, "SURFACE-VIEW: 窗面材质创建失败 -> ${it.message}") }
        .getOrNull()

/** 单位四边形的包围盒半尺寸余量（只影响视锥剔除，不影响绘制）。 */
private const val BOUNDING_HALF_EXTENT = 0.525f

/** 守卫日志站点标签：主线程同步上传（[SurfaceWindowMaterialSlot.upload]）。 */
private const val SITE_SLOT_UPLOAD = "T2窗面槽-同步上传"

/** 守卫日志站点标签：后台建好后回主线程换绑（[SurfaceWindowMaterialSlot.bind]）。 */
private const val SITE_SLOT_BIND = "T2窗面槽-后台换绑"

/** 延迟退役站点标签：同步上传换图后释放旧图（[SurfaceWindowMaterialSlot.upload]）。 */
private const val SITE_SLOT_UPLOAD_RETIRE = "T2窗面槽-换图退役"

/** 延迟退役站点标签：后台换绑后释放旧图（[SurfaceWindowMaterialSlot.bind]）。 */
private const val SITE_SLOT_BIND_RETIRE = "T2窗面槽-换绑退役"

/** 延迟退役站点标签：拆场收尾（[SurfaceWindowMaterialSlot.close]）。 */
private const val SITE_SLOT_CLOSE_RETIRE = "T2窗面槽-拆场退役"
