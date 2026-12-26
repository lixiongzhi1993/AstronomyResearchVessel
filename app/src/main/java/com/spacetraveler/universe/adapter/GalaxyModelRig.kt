package com.spacetraveler.universe.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import com.spacetraveler.math.StructureApproachGeometry
import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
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
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyCloud
import com.spacetraveler.galaxy.GalaxyModelAtlas
import com.spacetraveler.galaxy.GalaxyPlate
import com.spacetraveler.galaxy.GalaxyPointLod
import com.spacetraveler.platform.quatFromTo

/**
 * 星系 3D 模型在**平台一侧**的生命周期：图集贴图 → mesh → 材质 → 实体。
 *
 * ## 它只做"建 / 摆 / 隐 / 关"四件事
 *
 * | 职责 | 在哪 | 为什么分开 |
 * | --- | --- | --- |
 * | 像素（底盘 + PSF 拼图集） | [GalaxyModelAtlas]（纯 Kotlin） | 能在 JVM 里测像素 |
 * | 几何（顶点 / UV / 索引） | [createGalaxyModelMeshModel]（只碰 `MeshModel`） | 能在 JVM 里测数值事实 |
 * | 资源与实体 | 本类（唯一 import SDK 的地方） | 需要 GPU 与场景，只能在设备上验 |
 *
 * 逼近时，每层一个实体和一份材质，整套模型共用一张图集。模型提前上传，
 * [attachApproach] 每帧装一层，全部就绪后一起显示。缩放期间只改变换和基色。
 * 0..3 是不同深度的星点，其后是远盘、近云、拖迹和初始光点。团仅有成员和光点。
 * 离别和诊断仍可用 [showLayered] 同步建件。
 *
 * ## 用法（P3 的逼近时间线调用）
 *
 * ```kotlin
 * val report = rig.showLayered(clouds, plate, diskRadiusM = 3.0f, axisRatio = 0.6)
 * rig.placeAt(centerM = eye + direction * distance, towardViewer = -direction)
 * rig.setScale(1.8f)          // 原地放大
 * rig.setPointFill(0.5f)      // 放出第二层星点
 * rig.setVisible(false)       // 白闪那一帧隐藏
 * rig.close()                 // 换目标 / 退出星系时释放
 * ```
 *
 * 日志标签 `WARP-APPROACH`：建件耗时、顶点数、星点数、图集尺寸 ——
 * `galaxy-model-and-approach.md` §7 R1/R2 要的就是这几个数。
 */
class GalaxyModelRig(
    private val content: SpatialViewContent,
    /**
     * 共享宇宙世界（窗外那座 Portal 世界）的根实体提供者；`null` = 只挂房间 content。
     *
     * ## 为什么必须有这条通道（2026-11-15 模拟器实测）
     *
     * 舷窗的窗面是 **Portal**：玩家透过窗看到的**只有 `UniverseWorld@shared` 这一棵树**。
     * 只 `content.addEntity` 的实体属于房间世界 —— 摆在窗外 9.2 m 处时，
     * 窗外一片空白（截图与"什么都没有"逐像素相同），因为它根本没进 Portal 渲染的那棵树。
     * 逼近的贴脸模型必须在窗外可见，所以默认挂在宇宙世界根下面（世界根在 Stage 原点，
     * 局部坐标 = Stage 坐标，[placeAt] 不用换算）。
     */
    private val universeWorld: (() -> Entity?)? = null,
    private val approach: Boolean = false,
) {

    /**
     * 一层星点（一个实体 + 一份网格 + 一份材质）。
     *
     * 材质必须**每层一份**：填充淡入改的是基色，而基色是材质级参数
     * （共用一份材质就只能整层一起亮，填充就没有"逐个亮起来"的效果）。
     * 贴图仍然共用 [texture] —— 那是大对象，重复建一张要多花几百毫秒。
     */
    private class StarLayer(
        /** 场景里的实体。 */
        val entity: Entity,
        /** 这一层的网格（`close` 时释放）。 */
        val mesh: MeshResource,
        /** 这一层的材质（`close` 时释放）。 */
        val material: UnlitMaterial,
    ) {
        // 填充、拖迹和曝光同帧更新时，只向 SDK 写入真正变化的层。
        var appliedLevel = Float.NaN
        var worldScale = 1f
    }

    /** 只保存本批烘出的纹理。团成员的进程共享图集只借给材质，绝不能在这里关闭。 */
    private var texture: TextureResource? = null

    /** 星点层（索引 0 = 最亮的一层，必要时带底盘四边形）。 */
    private val layers = ArrayList<StarLayer>(GalaxyPointLod.DEFAULT_SHELL_COUNT)

    /** 每层的填充淡入系数（`0..1`；索引 0 恒为 1）。由 [setPointFill] 写。 */
    private var layerRamps = FloatArray(0)

    /** 实体当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /** 当前曝光倍率（写进每层材质的基色，见 [setExposure]）。 */
    private var exposure = 1f

    /** 当前原地放大倍率（见 [setScale]）。 */
    private var scale = 1f

    /** 当前沿视线拉伸倍率（见 [setStretch]）。 */
    private var stretch = 1f

    /** 仅星系逼近有独立拖迹材质，团和离别模型仍只含普通层。 */
    private var trailIndex = -1
    private var pointIndex = -1
    private var gasIndex = -1

    /** 当前可见性（只在 [setVisible] 里改）。 */
    private var visible = true

    /** 是否已经建好（建好之后 [show] 才会跳过重建）。 */
    val isBuilt: Boolean get() = pending == null && layers.isNotEmpty()
    private var pending: Uploaded? = null
    private var diskIndex = -1
    private var detailIndex = -1
    private var longestAttachMs = 0L

    /** 建了几层星点（日志 / 自检用；`0` = 没建）。 */
    val layerCount: Int get() = layers.size

    /**
     * 建出整件并挂进场景（**覆盖**之前那一件）。
     *
     * 重复调用会先释放旧的资源：模型是"换目标才换"的东西，留着旧的只会占
     * GPU 内存（6 k 星点 + 一张图集在低内存设备上不是小数）。
     *
     * 失败时返回 `null` 并**不留半成品**：P3 的降级路径要能据此退回"贴片放大"。
     *
     * @param cloud 点云（`GalaxyCloudBuilder.build` 的产物）
     * @param plate 底盘贴片（`GalaxyBake.impostor` 的产物，正方形）
     * @param diskRadiusM 盘半径的渲染尺寸（米）；放大到出框前盘要能铺满整扇窗
     * @param axisRatio 短轴 / 长轴（0–1），**必须**与烘底盘时用的值相同
     * @return 建件报告；失败返回 `null`
     */
    fun show(
        cloud: GalaxyCloud,
        plate: GalaxyPlate,
        diskRadiusM: Float,
        axisRatio: Double,
    ): GalaxyModelBuildReport? = showLayered(
        clouds = listOf(cloud),
        plate = plate,
        diskRadiusM = diskRadiusM,
        axisRatio = axisRatio,
        includeDiskPlate = true,
    )

    /**
     * 只建**星点**（底盘由 `GalaxyDiskShader` 那块着色器四边形画）。
     *
     * 图集缩成只有 PSF 一块（[GalaxyModelAtlas.psfOnly]），网格不带底盘四边形。
     * 这条路的收益是**烘焙不再发生**：盘面分辨率不再受 32² 的窗口预算限制
     * （ADR-0022 §2.1）。
     *
     * @param cloud 点云（星点位置与颜色仍来自 CPU —— 视差不能丢）
     * @param diskRadiusM 盘半径的渲染尺寸（米）
     * @param axisRatio 短轴 / 长轴，必须与着色器的 `axisRatio` 相同
     * @return 建件报告；失败返回 `null`（调用方退回 CPU 底盘）
     */
    fun showStarsOnly(
        cloud: GalaxyCloud,
        diskRadiusM: Float,
        axisRatio: Double,
    ): GalaxyModelBuildReport? = showLayered(
        clouds = listOf(cloud),
        plate = null,
        diskRadiusM = diskRadiusM,
        axisRatio = axisRatio,
        includeDiskPlate = false,
    )

    /**
     * 建**多层**星点（原地放大时逐层填充）。
     *
     * 每层一个实体、一份材质，共用一张图集贴图；**只有第一层**会带底盘四边形
     * （`includeDiskPlate = true` 时），因为底盘只需要画一次。
     *
     * @param clouds 从亮到暗的点云层（[GalaxyPointLod.splitIntoShells] 的产物）；
     *   空列表按"只有一层的空云"处理（建出来的就是一块底盘）
     * @param plate 底盘贴片（只在 [includeDiskPlate] 时用）
     * @param diskRadiusM 盘半径的渲染尺寸（米）
     * @param axisRatio 短轴 / 长轴（0–1）
     * @param includeDiskPlate 是否把底盘四边形并进第一层
     * @return 建件报告；失败返回 `null`
     */
    fun showLayered(
        clouds: List<GalaxyCloud>,
        plate: GalaxyPlate?,
        diskRadiusM: Float,
        axisRatio: Double,
        includeDiskPlate: Boolean,
        lensStrength: Float = 0f,
    ): GalaxyModelBuildReport? {
        // 要底盘就必须有贴片：缺料时直接失败，让调用方退回上一档表现（不许画空场景）
        if (includeDiskPlate && plate == null) {
            Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 要画底盘但没有贴片，模型不建")
            return null
        }
        return showInternal(
            clouds = clouds,
            atlas = if (includeDiskPlate) {
                GalaxyModelAtlas.compose(plate!!)
            } else {
                GalaxyModelAtlas.psfOnly()
            },
            diskRadiusM = diskRadiusM,
            axisRatio = axisRatio,
            lensStrength = lensStrength,
            includeDiskPlate = includeDiskPlate,
        )
    }

    /**
     * 建件主流程（底盘是否入网格由 [includeDiskPlate] 决定）。
     *
     * @param clouds 从亮到暗的星点层
     * @param atlas 已经拼好的图集（CPU 底盘路含底盘块；着色器底盘路只有 PSF）
     */
    private fun showInternal(
        clouds: List<GalaxyCloud>,
        atlas: GalaxyModelAtlas.AtlasPixels,
        diskRadiusM: Float,
        axisRatio: Double,
        includeDiskPlate: Boolean,
        lensStrength: Float = 0f,
    ): GalaxyModelBuildReport? {
        val startedAtNanos = System.nanoTime()
        close()

        val builtTexture = buildTexture(atlas) ?: return null
        texture = builtTexture
        val textureMillis = (System.nanoTime() - startedAtNanos) / 1_000_000

        // 空层没有意义：一件零顶点网格只会白掉一帧。至少保留一层（那份云可能是空的）。
        val effectiveClouds = clouds.filter { it.stars.isNotEmpty() }.ifEmpty { clouds.take(1) }
        if (effectiveClouds.isEmpty()) {
            Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 没有任何点云层可建（模型不建）")
            close()
            return null
        }

        val models =
            effectiveClouds.mapIndexed { index, cloud ->
                // 只有首层带底盘，各层使用同一份首星亮度基准。
                modelForCloud(cloud, atlas, diskRadiusM, axisRatio, includeDiskPlate && index == 0,
                    lensStrength, effectiveClouds.first())
            }
        return buildLayerEntities(
            models = models,
            atlasWidthPx = atlas.widthPx,
            atlasHeightPx = atlas.heightPx,
            starCount = effectiveClouds.sumOf { it.stars.size },
            diskRadiusM = diskRadiusM,
            textureMillis = textureMillis,
            startedAtNanos = startedAtNanos,
        )
    }

    private fun modelForCloud(
        cloud: GalaxyCloud, atlas: GalaxyModelAtlas.AtlasPixels, radiusM: Float, axisRatio: Double,
        plate: Boolean, lens: Float, reference: GalaxyCloud,
    ) = createGalaxyModelMeshModel(
        cloud = cloud, atlas = atlas, diskRadiusM = radiusM, axisRatio = axisRatio,
        includeDiskPlate = plate, lensStrength = lens, approach = approach,
        referencePeak = reference.stars.firstOrNull()?.flux,
    )

    /** 离场复用同一配方与上传路径。只读点云和常量，绝不在这里操作实体。 */
    internal fun uploadDeparture(
        galaxy: GalaxyModelBake.BakedGalaxy, radiusM: Float, axisRatio: Double, includePlate: Boolean,
    ): Uploaded {
        val atlas = if (includePlate) GalaxyModelAtlas.compose(checkNotNull(galaxy.plate)) else GalaxyModelAtlas.psfOnly()
        val cloud = galaxy.cloud
        val model = modelForCloud(cloud, atlas, radiusM, axisRatio, includePlate, 0f, cloud)
        return upload(galaxy.galaxyId, cloud.stars.size, listOf(model), radiusM, atlas)
    }

    /** 单层离场没有逼近的分层亮度和拉线索引。appendLayer 失败时同时关闭纹理。 */
    internal fun attachDeparture(batch: Uploaded): Boolean {
        close()
        texture = batch.atlas
        if (!appendLayer(batch.meshes.removeFirst(), batch.atlas)) return false
        layerRamps = floatArrayOf(1f)
        hostLayers()
        return true
    }

    /**
     * 建层：每层一个网格 + 一份材质 + 一个实体，最后挂进世界并写初始变换与颜色。
     *
     * 调试与离别回退同步建件，逼近分帧装配。各路径共享 [appendLayer] 的回滚逻辑。
     *
     * @param models 从亮到暗的各层网格
     * @param atlasWidthPx 贴图宽（像素，读数用）
     * @param atlasHeightPx 贴图高（像素）
     * @param starCount 各层星 / 贴片总数（读数用）
     * @param diskRadiusM 单件模型的渲染半径（米）：只用于包围盒
     * @param textureMillis 图集合成 + 上传耗时（毫秒；贴片层没有这一步，传 0）
     * @param startedAtNanos 建件起点（纳秒），用于总耗时
     */
    private fun buildLayerEntities(
        models: List<MeshModel>,
        atlasWidthPx: Int,
        atlasHeightPx: Int,
        starCount: Int,
        diskRadiusM: Float,
        textureMillis: Long,
        startedAtNanos: Long,
    ): GalaxyModelBuildReport? {
        val currentTexture = texture
        if (currentTexture == null) {
            Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 没有贴图就建不了材质（模型不建）")
            return null
        }
        val meshStartedAtNanos = System.nanoTime()
        var vertexCount = 0
        var triangleCount = 0
        for ((index, model) in models.withIndex()) {
            val mesh = runCatching { createGalaxyModelMesh(model, diskRadiusM) }.getOrElse {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 网格建件失败 层=$index", it)
                close()
                return null
            }
            if (!appendLayer(mesh, currentTexture)) return null
            vertexCount += model.positions.size
            triangleCount += model.triangleIndices.size / INDICES_PER_TRIANGLE
        }
        layerRamps = FloatArray(layers.size) { if (it == 0) 1f else 0f }
        val meshMillis = (System.nanoTime() - meshStartedAtNanos) / 1_000_000

        // 有宇宙世界就直接挂进去（**不要**先 addEntity 到房间再迁：中间那一步会把实体
        // 从房间渲染树摘掉，而 `addChild` 之后它未必重新进渲染图 —— 2026-11-15 实测
        // "日志说已挂进宇宙世界、窗外还是没有"）
        hostLayers()

        val totalMillis = (System.nanoTime() - startedAtNanos) / 1_000_000
        val report =
            GalaxyModelBuildReport(
                starCount = starCount,
                vertexCount = vertexCount,
                triangleCount = triangleCount,
                atlasWidthPx = atlasWidthPx,
                atlasHeightPx = atlasHeightPx,
                textureMillis = textureMillis,
                meshMillis = meshMillis,
                totalMillis = totalMillis,
                layerCount = layers.size,
            )
        Log.i(
            TAG_GALAXY_MODEL,
            "WARP-APPROACH: 模型建件 ${report.starCount} 星 / ${report.vertexCount} 顶点 / " +
                "${report.triangleCount} 三角形 / ${report.layerCount} 层 / " +
                "图集 ${report.atlasWidthPx}x${report.atlasHeightPx} / " +
                "贴图 ${report.textureMillis} ms / 网格 ${report.meshMillis} ms / 总 ${report.totalMillis} ms",
        )
        return report
    }

    private fun appendLayer(builtMesh: MeshResource, currentTexture: TextureResource): Boolean {
        val builtMaterial = createMaterial(currentTexture)
        if (builtMaterial == null) {
            runCatching { builtMesh.close() }
            close()
            return false
        }
        val builtEntity =
            runCatching {
                ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName(ENTITY_NAME) }
            }
                .onFailure {
                    Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull()
        if (builtEntity == null) {
            runCatching { builtMesh.close() }
            runCatching { builtMaterial.close() }
            close()
            return false
        }
        layers += StarLayer(entity = builtEntity, mesh = builtMesh, material = builtMaterial)
        return true
    }

    /** 队列只持有尚未交给实体的网格。团图集是共享资源，不由这次逼近释放。 */
    internal class Uploaded(
        val id: String, val count: Int, val atlas: TextureResource, val memberAtlas: TextureResource?,
        val meshes: ArrayDeque<MeshResource>,
    ) {
        fun releaseRemaining() {
            while (meshes.isNotEmpty()) runCatching { meshes.removeFirst().close() }
        }

        fun discard() {
            releaseRemaining()
            runCatching { atlas.close() }
        }
    }

    /** 后台仅创建资源。和 SkyLayerPreload、SkyLayer 的贴图上传使用相同的线程边界。 */
    internal fun upload(
        id: String, count: Int, models: List<MeshModel>, radiusM: Float,
        pixels: GalaxyModelAtlas.AtlasPixels, memberAtlas: TextureResource? = null,
    ): Uploaded {
        val atlas = checkNotNull(buildTexture(pixels))
        val batch = Uploaded(id, count, atlas, memberAtlas, ArrayDeque())
        try {
            for (model in models) batch.meshes.addLast(createGalaxyModelMesh(model, radiusM))
            return batch
        } catch (e: Throwable) {
            discardOnMain(batch)
            throw e
        }
    }

    /** 主线程每帧装配一层。换目标时无论装配到哪一步，都释放已经接收的资源。 */
    internal fun attachApproach(ready: Uploaded?): Boolean {
        if (ready != null) {
            close()
            pending = ready
            texture = ready.atlas
            longestAttachMs = 0L
        }
        val batch = pending ?: return true
        val start = System.nanoTime()
        // 团成员共享深空图集，只有弥散光与信标使用本批拥有的纹理。
        val atlas = if (layers.isEmpty()) batch.memberAtlas ?: batch.atlas else batch.atlas
        if (!appendLayer(batch.meshes.removeFirst(), atlas)) return false
        if (batch.meshes.isEmpty()) {
            if (batch.memberAtlas == null) {
                diskIndex = StructureApproachGeometry.LAYER_COUNT
                detailIndex = diskIndex + 1
                trailIndex = detailIndex + 1
            } else {
                gasIndex = 1
            }
            pointIndex = layers.lastIndex
            layerRamps = FloatArray(layers.size) { if (it == 0) 1f else 0f }
            pending = null
            hostLayers()
        }
        longestAttachMs = maxOf(longestAttachMs, (System.nanoTime() - start) / 1_000_000)
        if (pending == null) {
            Log.i(TAG_GALAXY_MODEL, "WARP-APPROACH: 分帧装配 目标=${batch.id} 星点=${batch.count} " +
                "层数=${layers.size} 最长=${longestAttachMs}ms")
        }
        return true
    }

    internal fun discardOnMain(batch: Uploaded) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { batch.discard() }
    }

    private fun hostLayers() {
        val world = universeWorld?.invoke()
        for (layer in layers) {
            if (world != null) {
                world.addChild(layer.entity)
            } else {
                content.addRoomEntity(layer.entity)
            }
            if (layer.entity.components?.get(TransformComponent::class.java) == null) {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 新建实体没有 TransformComponent —— 它会被钉在原点")
            }
        }
        hostedWorld = world
        if (world != null) {
            Log.i(TAG_GALAXY_MODEL, "GALAXY-MODEL: 已挂进宇宙世界（窗外 Portal 可见，${layers.size} 层）")
        }
        applyTransform()
        applyLayerColors()
        applyVisibility()
    }

    /** 模型是否挂在共享宇宙世界下（`false` = 还在房间 content 上，窗外看不见）。 */
    val hostedInUniverseWorld: Boolean get() = hostedWorld != null

    /**
     * 把实体迁到**当前**的共享宇宙世界根下（幂等，每帧调只花两次比较）。
     *
     * 两种时机要用它：
     * - 建件时世界还没建（玩家还没开窗）→ 先挂房间 content，世界建好后再迁；
     * - 世界被重建过（`universeWorlds.clear()`，例如换房间 / 重扫）→ 旧根已废，迁到新根。
     */
    fun ensureUniverseHosted() {
        if (layers.isEmpty()) return
        val world = universeWorld?.invoke()
        if (world === hostedWorld) return
        val previous = hostedWorld
        for (layer in layers) {
            if (previous != null) {
                runCatching { previous.removeChild(layer.entity) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 从旧宇宙世界摘除失败 -> ${it.message}") }
            } else {
                runCatching { content.removeRoomEntity(layer.entity) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 从房间摘除失败 -> ${it.message}") }
            }
            if (world != null) {
                world.addChild(layer.entity)
            } else {
                // 世界还没建：留在房间里（看不见，但下一帧世界建好就会迁过去）
                content.addRoomEntity(layer.entity)
            }
        }
        hostedWorld = world
        if (world != null) {
            Log.i(TAG_GALAXY_MODEL, "GALAXY-MODEL: 已挂进宇宙世界（窗外 Portal 可见）")
        }
    }

    /**
     * 把模型摆到 Stage 某点，并让它正对观察者。
     *
     * ## 为什么不提供"绕自身旋转"
     *
     * 逼近期间玩家只沿视线靠近，模型的盘面倾角已经烘进几何与像素里
     * （见 [createGalaxyModelMeshModel] 的推导），再叠一个自转角只会让点云与底盘错开。
     *
     * @param centerM 模型中心（Stage 坐标，米）
     * @param towardViewerM 从模型中心**指向观察者**的方向（不必归一化；长度过小时保持原朝向）
     */
    fun placeAt(centerM: Vector3, towardViewerM: Vector3, skyRadiusM: Float? = null) {
        if (layers.isEmpty()) {
            // 静默返回过一次就够贵了：日志里"建件成功"、画面上什么都没有，
            // 排查方向会被引到渲染而不是摆位（2026-11-15 的教训）
            Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 实体没有变换组件，摆位被跳过（模型会停在原点）")
            return
        }
        val degenerate = towardViewerM.length() < MINIMUM_DIRECTION_LENGTH
        val normal = if (degenerate) null else towardViewerM.normalize()
        val quaternion = normal?.let { quatFromTo(Vector3.FORWARD, it) }
        val radius = skyRadiusM ?: StructureApproachGeometry.REFERENCE_DISTANCE_M
        val plane = if (approach && skyRadiusM != null && normal != null) {
            StructureApproachGeometry.approachPlaneM(radius)
        } else radius
        for ((index, layer) in layers.withIndex()) {
            val transform = layer.entity.components?.get(TransformComponent::class.java) ?: continue
            // 盘面、远处轮廓、初始光点和拖迹共用远平面。只有新增的中央点层在更近处。
            val depth = when {
                !approach || index == trailIndex || index == pointIndex -> plane
                index == detailIndex -> StructureApproachGeometry.layerDistanceM(plane, 2)
                else -> StructureApproachGeometry.layerDistanceM(plane, index)
            }
            layer.worldScale = depth / StructureApproachGeometry.REFERENCE_DISTANCE_M
            val shift = radius - depth
            transform.setPosition(
                if (shift == 0f || normal == null) centerM else Vector3(
                    centerM.x + normal.x * shift,
                    centerM.y + normal.y * shift,
                    centerM.z + normal.z * shift,
                ),
            )
            // 网格的四边形朝 +Z；把 +Z 转到"指向观察者"就等于正对观察者
            if (quaternion != null) {
                runCatching { transform.setQuaternion(quaternion) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 设置朝向失败 -> ${it.message}") }
            }
        }
    }

    /** 平台侧实体**真的**在哪（Stage 坐标，米）；`null` = 没有实体 / 没有变换组件。 */
    val positionM: Vector3?
        get() = layers.firstOrNull()?.entity?.components?.get(TransformComponent::class.java)?.position

    /**
     * 设置曝光倍率（逼近第 ③ 段的"从过曝降到正常"）。
     *
     * 做法是把**基色**乘上倍率：材质是无光照 + 加法，像素值直接等于
     * `图集色 × 基色`，所以 `2.5` 就是"过曝 2.5 倍"，不需要另一套材质
     * （换材质要重建 0.5–1.0 s，正好会打断显形）。
     *
     * @param exposure 曝光倍率，团收尾时降至零
     */
    fun setExposure(exposure: Float) {
        this.exposure = exposure.coerceIn(0f, MAX_EXPOSURE)
        applyLayerColors()
    }

    /**
     * 设置**原地放大**倍率（逼近第 ④ 段；2026-12-11 起不再收缩距离）。
     *
     * 逼近时只改平面投影，纵深固定。离别和诊断视图保留等比缩放。
     *
     * @param scale 均匀放大倍率（`1` = 建件时的盘半径；上限见 [MAX_SCALE]）
     */
    fun setScale(scale: Float) {
        this.scale = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        applyTransform()
        if (pointIndex >= 0) applyLayerColors()
    }

    /** 逼近用此值控制预建径向拖迹的亮度，不能将星点沿视线推到眼前。 */
    fun setStretch(stretch: Float) {
        val value = stretch.coerceIn(1f, MAX_STRETCH)
        if (this.stretch == value) return
        this.stretch = value
        if (approach) applyLayerColors() else applyTransform()
    }

    /**
     * 设置点云**填充进度**（`0..1`）：逐层淡入更暗的星点。
     *
     * 第 0 层恒亮；其余层按 [GalaxyPointLod.layerRamp] 在自己那一段窗口里淡入。
     * 淡入是材质基色乘系数（加法混合下系数 0 = 这层完全不发光），
     * 所以不会出现"整层突然弹出"。
     *
     * @param fraction 填充进度（`0` = 只有最亮一层；`1` = 全部层都亮）
     */
    fun setPointFill(fraction: Float) {
        if (layers.size <= 1) return
        val count = when {
            diskIndex >= 0 -> diskIndex
            trailIndex >= 0 -> trailIndex
            pointIndex >= 0 -> pointIndex
            else -> layers.size
        }
        var changed = false
        for (index in 0 until count) {
            val next = GalaxyPointLod.layerRamp(fraction, index, count)
            if (layerRamps[index] == next) continue
            layerRamps[index] = next
            changed = true
        }
        if (changed) applyLayerColors()
    }

    /**
     * 显示 / 隐藏模型（**不释放资源**）。
     *
     * 白闪峰值那一帧换天时隐藏；同一个目标再次逼近时直接显示，不用重建
     * （一次重建就是 0.5–1.0 s 的掉帧）。
     *
     * @param visible 是否可见
     */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        applyVisibility()
    }

    /**
     * 释放整件资源（幂等）。
     *
     * 顺序有意为之：先摘实体、再关网格 / 贴图 / 材质。反过来的话平台可能还在
     * 用旧网格画这一帧，表现为闪一下黑。贴图放最后关：材质还引用着它。
     */
    fun close() {
        val attached = pending == null
        pending?.releaseRemaining()
        pending = null
        diskIndex = -1
        detailIndex = -1
        for (layer in layers) {
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(layer.entity) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 从宇宙世界摘除实体失败 -> ${it.message}") }
            } else if (attached) {
                runCatching { content.removeRoomEntity(layer.entity) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 摘除实体失败 -> ${it.message}") }
            }
            runCatching { layer.mesh.close() }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 释放网格失败 -> ${it.message}") }
            runCatching { layer.material.close() }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 释放材质失败 -> ${it.message}") }
        }
        layers.clear()
        trailIndex = -1
        pointIndex = -1
        gasIndex = -1
        stretch = 1f
        hostedWorld = null
        val current = texture
        texture = null
        // 共用的贴图（深空形态图集）不归本类：关掉它会让所有深空层一起变黑
        current?.let {
            runCatching { it.close() }
                .onFailure { error -> Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 释放贴图失败 -> ${error.message}") }
        }
        layerRamps = FloatArray(0)
    }

    /** 把缩放与拉伸写回每个实体的变换（放大 × 拉伸，局部 +Z 是"指向观察者"）。 */
    private fun applyTransform() {
        for ((index, layer) in layers.withIndex()) {
            val transform = layer.entity.components?.get(TransformComponent::class.java) ?: continue
            // 每个实体一份新的向量：平台可能持有引用，共用同一个实例会互相改写
            val expansion = if (diskIndex >= 0) GalaxyPointLod.expansion(scale, index, detailIndex) else 1f
            val xy = scale * layer.worldScale * expansion
            // 光点阶段同时收窄纵深，放大后限制纵深，避免近侧点穿过观察者。
            val z = if (approach) minOf(1f, scale) * layer.worldScale else scale * stretch
            runCatching { transform.setScaleVector(Vector3(xy, xy, z)) }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 设置缩放失败 -> ${it.message}") }
        }
    }

    /** 曝光 × 该层填充系数写进每层材质的基色。 */
    private fun applyLayerColors() {
        for ((index, layer) in layers.withIndex()) {
            val ramp = layerRamps.getOrElse(index) { if (index == 0) 1f else 0f }
            // 白闪有自己的遮罩。盘面只接受部分过曝，保留旋臂与核球的色差。
            val gain = if (index == diskIndex) 1.05f + (exposure - 1f) * 0.14f else exposure
            val level = gain * when (index) {
                // 星点核在约 0.4° 至 5° 半角内淡去，避免在盘面中央留下大亮斑。
                pointIndex -> {
                    val core = (1f - (scale - 0.02f) / 0.25f).coerceIn(0f, 1f)
                    // 团没有星系底盘。保留微弱的弥散核，补足成员尚小于一像素的阶段。
                    core * core
                }
                gasIndex -> 0.72f
                trailIndex -> ((stretch - 1f) / 7f).coerceIn(0f, 1f)
                diskIndex -> 1f - 0.72f * GalaxyPointLod.nearWeight(scale)
                detailIndex -> 0.78f * GalaxyPointLod.nearWeight(scale)
                else -> if (diskIndex >= 0) GalaxyPointLod.approachLight(scale, index, ramp) else ramp
            }
            if (level == layer.appliedLevel) continue
            runCatching { layer.material.setBaseColor(Color4(level, level, level, 1f)) }
                .onSuccess { layer.appliedLevel = level }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 设置曝光失败 -> ${it.message}") }
        }
    }

    /** 可见性写到每个实体的 `ModelComponent`。 */
    private fun applyVisibility() {
        for (layer in layers) {
            val model = layer.entity.components?.get(ModelComponent::class.java) ?: continue
            model.isVisible = visible
        }
    }

    /**
     * 建一份星点材质（与首版一致：无光照 + 加法 + 不写深度 + 关色调映射）。
     *
     * @param texture 共用的图集贴图
     * @return 材质；失败返回 `null`
     */
    private fun createMaterial(texture: TextureResource): UnlitMaterial? =
        runCatching {
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTexture(texture)
                // 底盘与星点都是"从任何角度看都是正面"的四边形；关剔除避免侧看时消失
                setCullingMode(MaterialCullingMode.NONE)
                // 不写深度：加法叠加，星点之间靠叠亮而不是遮挡
                setDepthWrite(false)
                setDepthTest(true)
                setApplyToneMapping(false)
                setOpacity(1f)
            }
        }
            .onFailure {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull()

    /**
     * 把图集像素传成平台贴图。
     *
     * `bitmap.recycle()` 必须在 `TextureResource.create` **之后**：平台在 create 里
     * 就拷贝了像素（`DeepSkyAtlas` / 星图雷达屏走同一条路径）。
     *
     * @param atlas 图集像素
     * @return 贴图；失败返回 `null`
     */
    private fun buildTexture(atlas: GalaxyModelAtlas.AtlasPixels): TextureResource? =
        runCatching {
            val bitmap = Bitmap.createBitmap(atlas.widthPx, atlas.heightPx, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(atlas.argb, 0, atlas.widthPx, 0, 0, atlas.widthPx, atlas.heightPx)
            val created = TextureResource.create(bitmap)
            bitmap.recycle()
            created
        }
            .onFailure {
                Log.w(
                    TAG_GALAXY_MODEL,
                    "GALAXY-MODEL: 图集贴图创建失败（${atlas.widthPx}x${atlas.heightPx}）-> " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }
            .getOrNull()

    /** 一个三角形 3 个索引。 */
    private companion object {

        /** 与全局一致的日志标签。 */
        const val TAG_GALAXY_MODEL = "SpaceTraveler"

        /** 实体名（从实体列表里一眼认出来）。 */
        const val ENTITY_NAME = "GalaxyModel"

        /** 三角形数 = 索引数 ÷ 3。 */
        const val INDICES_PER_TRIANGLE = 3

        /** 判定"方向退化"的长度下限（米）：小于它就不改朝向，避免归一化出 NaN。 */
        const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /**
         * 曝光上限（倍）。
         *
         * 2.5 是显形起点的设计值（`WarpApproachTimeline.REVEAL_EXPOSURE`）；
         * 再高只会把整盘推成一块白饼（图集色本身已接近饱和），看不出结构。
         */
        const val MAX_EXPOSURE = 3f

        /**
         * 拉伸上限（倍）。
         *
         * 8 是拉线末段的设计值（`WarpApproachTimeline.STREAK_STRETCH`）。
         * 上限比它略宽松一点，留出"以后想拉更长"的余地而又不至于贴到天上。
         */
        const val MAX_STRETCH = 12f

        /**
         * 放大倍率上限（倍）。
         *
         * 与着色器底盘共用，仅约束角度倍率（150° 约 11.45 倍），单位换算另算。
         */
        const val MAX_SCALE = GalaxyPointLod.MAX_IN_PLACE_SCALE

        /** 放大倍率下限：小于 0.05 的点云只剩像素级噪点，没有意义。 */
        const val MIN_SCALE = 0.001f
    }
}

/**
 * 一次模型建件的读数（P2 的验收数据，进日志也进调用方）。
 *
 * @param starCount 星点数（点云的星 / HII 数量，各层合计）
 * @param vertexCount 顶点数（底盘 4 + 每颗星 4）
 * @param triangleCount 三角形数
 * @param atlasWidthPx 图集宽（像素）
 * @param atlasHeightPx 图集高（像素）
 * @param textureMillis 图集合成 + 贴图上传耗时（毫秒）
 * @param meshMillis 所有层的 `createWithMeshModel` 合计耗时（毫秒）—— 这就是"掉的那几帧"
 * @param totalMillis 整件耗时（毫秒）
 * @param layerCount 建了几层星点（`1` = 不分层，原地放大时没有逐层填充）
 */
data class GalaxyModelBuildReport(
    val starCount: Int,
    val vertexCount: Int,
    val triangleCount: Int,
    val atlasWidthPx: Int,
    val atlasHeightPx: Int,
    val textureMillis: Long,
    val meshMillis: Long,
    val totalMillis: Long,
    val layerCount: Int = 1,
)
