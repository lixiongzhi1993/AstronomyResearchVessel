package com.spacetraveler.universe.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyCloud
import com.spacetraveler.galaxy.GalaxyModelAtlas
import com.spacetraveler.galaxy.GalaxyPlate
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
 * ## 建件为什么必须一次
 *
 * `MeshResource.createWithMeshModel` 实测 0.5–1.0 s（KB 06 §7.4），
 * 而且**掉 1 帧**。所以整件（底盘 + 6 k 星点）走**一个** mesh + **一张**图集，
 * 建完就不再上传：逼近过程只改实体变换（[placeAt]），零重建。
 *
 * ## 逼近只改距离
 *
 * 单眼画面里"放大"与"靠近"逐帧等价，但视差只有靠近才有。所以模型尺寸固定、
 * 距离从远收到近（[distanceForHalfAngle] 给"要多大张角需要多近"）。
 *
 * ## 用法（P3 的逼近时间线调用）
 *
 * ```kotlin
 * val report = rig.show(cloud, plate, diskRadiusM = 3.0f, axisRatio = 0.6)
 * rig.placeAt(centerM = eye + direction * distance, towardViewer = -direction)
 * rig.setVisible(false)   // 白闪那一帧隐藏
 * rig.close()             // 换目标 / 退出星系时释放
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
) {

    /** 图集贴图（底盘 + PSF 拼在一张里，见 [GalaxyModelAtlas]）。 */
    private var texture: TextureResource? = null

    /** 整件网格（底盘面 + 全部星点）。 */
    private var mesh: MeshResource? = null

    /** 材质：无光照 + 加法 + 不写深度 + 关色调映射。 */
    private var material: UnlitMaterial? = null

    /** 场景里的那一个实体。 */
    private var entity: Entity? = null

    /** 实体当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /** 是否已经建好（建好之后 [show] 才会跳过重建）。 */
    val isBuilt: Boolean get() = entity != null

    /**
     * 建出整件并挂进场景（**覆盖**之前那一件）。
     *
     * 重复调用会先释放旧的资源：模型是"换目标才换"的东西，留着旧的只会占
     * GPU 内存（6 k 星点 + 一张图集在低内存设备上不是小数）。
     *
     * 失败时返回 `null` 并**不留半成品**：P3 的降级路径要能据此退回"贴片贴脸"。
     *
     * @param cloud 点云（`GalaxyCloudBuilder.build` 的产物）
     * @param plate 底盘贴片（`GalaxyBake.impostor` 的产物，正方形）
     * @param diskRadiusM 盘半径的渲染尺寸（米）；贴脸时盘要铺满整扇窗
     * @param axisRatio 短轴 / 长轴（0–1），**必须**与烘底盘时用的值相同
     * @return 建件报告；失败返回 `null`
     */
    fun show(
        cloud: GalaxyCloud,
        plate: GalaxyPlate,
        diskRadiusM: Float,
        axisRatio: Double,
    ): GalaxyModelBuildReport? = showInternal(
        cloud = cloud,
        atlas = GalaxyModelAtlas.compose(plate),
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
    ): GalaxyModelBuildReport? = showInternal(
        cloud = cloud,
        atlas = GalaxyModelAtlas.psfOnly(),
        diskRadiusM = diskRadiusM,
        axisRatio = axisRatio,
        includeDiskPlate = false,
    )

    /**
     * 建件主流程（底盘是否入网格由 [includeDiskPlate] 决定）。
     *
     * @param atlas 已经拼好的图集（CPU 底盘路含底盘块；着色器底盘路只有 PSF）
     */
    private fun showInternal(
        cloud: GalaxyCloud,
        atlas: GalaxyModelAtlas.AtlasPixels,
        diskRadiusM: Float,
        axisRatio: Double,
        includeDiskPlate: Boolean,
    ): GalaxyModelBuildReport? {
        val startedAtNanos = System.nanoTime()
        close()

        val builtTexture = buildTexture(atlas) ?: return null
        texture = builtTexture
        val textureMillis = (System.nanoTime() - startedAtNanos) / 1_000_000

        val meshStartedAtNanos = System.nanoTime()
        val model = createGalaxyModelMeshModel(
            cloud = cloud,
            atlas = atlas,
            diskRadiusM = diskRadiusM,
            axisRatio = axisRatio,
            includeDiskPlate = includeDiskPlate,
        )
        val builtMesh = runCatching { createGalaxyModelMesh(model, diskRadiusM) }
            .onFailure {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull()
        if (builtMesh == null) {
            close()
            return null
        }
        mesh = builtMesh
        val meshMillis = (System.nanoTime() - meshStartedAtNanos) / 1_000_000

        val builtMaterial = runCatching {
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTexture(builtTexture)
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
        if (builtMaterial == null) {
            close()
            return null
        }
        material = builtMaterial

        val builtEntity = runCatching {
            ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName("GalaxyModel") }
        }
            .onFailure {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull()
        if (builtEntity == null) {
            close()
            return null
        }
        entity = builtEntity
        // 有宇宙世界就直接挂进去（**不要**先 addEntity 到房间再迁：中间那一步会把实体
        // 从房间渲染树摘掉，而 `addChild` 之后它未必重新进渲染图 —— 2026-11-15 实测
        // "日志说已挂进宇宙世界、窗外还是没有"）
        val world = universeWorld?.invoke()
        if (world != null) {
            world.addChild(builtEntity)
            hostedWorld = world
            Log.i(TAG_GALAXY_MODEL, "GALAXY-MODEL: 已挂进宇宙世界（窗外 Portal 可见）")
        } else {
            content.addEntity(builtEntity)
            hostedWorld = null
        }
        val hasTransform = builtEntity.components?.get(TransformComponent::class.java) != null
        if (!hasTransform) {
            Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 新建实体没有 TransformComponent —— 它会被钉在原点")
        }

        val totalMillis = (System.nanoTime() - startedAtNanos) / 1_000_000
        val report = GalaxyModelBuildReport(
            starCount = cloud.stars.size,
            vertexCount = model.positions.size,
            triangleCount = model.triangleIndices.size / INDICES_PER_TRIANGLE,
            atlasWidthPx = atlas.widthPx,
            atlasHeightPx = atlas.heightPx,
            textureMillis = textureMillis,
            meshMillis = meshMillis,
            totalMillis = totalMillis,
        )
        Log.i(
            TAG_GALAXY_MODEL,
            "WARP-APPROACH: 模型建件 ${report.starCount} 星 / ${report.vertexCount} 顶点 / " +
                "${report.triangleCount} 三角形 / 图集 ${report.atlasWidthPx}x${report.atlasHeightPx} / " +
                "贴图 ${report.textureMillis} ms / 网格 ${report.meshMillis} ms / 总 ${report.totalMillis} ms",
        )
        return report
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
        val entity = entity ?: return
        val world = universeWorld?.invoke()
        if (world === hostedWorld) return
        val previous = hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(entity) }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 从旧宇宙世界摘除失败 -> ${it.message}") }
        } else {
            runCatching { content.removeEntity(entity) }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 从房间摘除失败 -> ${it.message}") }
        }
        if (world == null) {
            // 世界还没建：留在房间里（看不见，但下一帧世界建好就会迁过去）
            content.addEntity(entity)
            hostedWorld = null
            return
        }
        world.addChild(entity)
        hostedWorld = world
        Log.i(TAG_GALAXY_MODEL, "GALAXY-MODEL: 已挂进宇宙世界（窗外 Portal 可见）")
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
    fun placeAt(centerM: Vector3, towardViewerM: Vector3) {
        val transform = entity?.components?.get(TransformComponent::class.java)
        if (transform == null) {
            // 静默返回过一次就够贵了：日志里"建件成功"、画面上什么都没有，
            // 排查方向会被引到渲染而不是摆位（2026-11-15 的教训）
            Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 实体没有变换组件，摆位被跳过（模型会停在原点）")
            return
        }
        transform.setPosition(centerM)
        if (towardViewerM.length() < MINIMUM_DIRECTION_LENGTH) return
        // 网格的四边形朝 +Z；把 +Z 转到"指向观察者"就等于正对观察者
        runCatching { transform.setQuaternion(quatFromTo(Vector3.FORWARD, towardViewerM.normalize())) }
            .onFailure {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 设置朝向失败 -> ${it.message}")
            }
    }

    /** 平台侧实体**真的**在哪（Stage 坐标，米）；`null` = 没有实体 / 没有变换组件。 */
    val positionM: Vector3?
        get() = entity?.components?.get(TransformComponent::class.java)?.position

    /**
     * 设置曝光倍率（逼近第 ③ 段的"从过曝降到正常"）。
     *
     * 做法是把**基色**乘上倍率：材质是无光照 + 加法，像素值直接等于
     * `图集色 × 基色`，所以 `2.5` 就是"过曝 2.5 倍"，不需要另一套材质
     * （换材质要重建 0.5–1.0 s，正好会打断显形）。
     *
     * @param exposure 曝光倍率（`>= 1`；小于 1 按 1 处理，压暗由光斑负责）
     */
    fun setExposure(exposure: Float) {
        val material = material ?: return
        val level = exposure.coerceIn(1f, MAX_EXPOSURE)
        runCatching { material.setBaseColor(Color4(level, level, level, 1f)) }
            .onFailure {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 设置曝光失败 -> ${it.message}")
            }
    }

    /**
     * 设置沿**视线方向**的拉伸倍率（逼近第 ⑤ 段的"拉出直线光束"）。
     *
     * 模型局部 +Z 就是"指向观察者"的方向（见 [placeAt]），所以 `scale.z = stretch`
     * 正好是把整盘沿视线拉长 —— 星点四边形被拉成细长的亮条，
     * 而盘面本身因为正对视线几乎看不出变化。零几何重建。
     *
     * 为什么不用线几何另画一套：`streak` 的时长只有 0.6 s，
     * 为它再建一件 6 k 顶点的网格（`MeshResource.createWithMeshModel` 0.5–1.0 s）
     * 反而会掉一帧。拉伸同一个实体是这份时间线里最便宜的近似（§2.4 A 档）。
     *
     * @param stretch 拉伸倍率（`1` = 不拉伸；上限见 [MAX_STRETCH]）
     */
    fun setStretch(stretch: Float) {
        val transform = entity?.components?.get(TransformComponent::class.java) ?: return
        val clamped = stretch.coerceIn(1f, MAX_STRETCH)
        runCatching { transform.setScaleVector(Vector3(1f, 1f, clamped)) }
            .onFailure {
                Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 设置拉伸失败 -> ${it.message}")
            }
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
        val model = entity?.components?.get(ModelComponent::class.java) ?: return
        model.isVisible = visible
    }

    /**
     * 释放整件资源（幂等）。
     *
     * 顺序有意为之：先摘实体、再关网格 / 贴图 / 材质。反过来的话平台可能还在
     * 用旧网格画这一帧，表现为闪一下黑。
     */
    fun close() {
        entity?.let { current ->
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 从宇宙世界摘除实体失败 -> ${it.message}") }
            } else {
                runCatching { content.removeEntity(current) }
                    .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 摘除实体失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedWorld = null
        mesh?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 释放网格失败 -> ${it.message}") }
        }
        mesh = null
        texture?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 释放贴图失败 -> ${it.message}") }
        }
        texture = null
        material?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG_GALAXY_MODEL, "GALAXY-MODEL: 释放材质失败 -> ${it.message}") }
        }
        material = null
    }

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
    }
}

/**
 * 一次模型建件的读数（P2 的验收数据，进日志也进调用方）。
 *
 * @param starCount 星点数（点云的星 / HII 数量）
 * @param vertexCount 顶点数（底盘 4 + 每颗星 4）
 * @param triangleCount 三角形数
 * @param atlasWidthPx 图集宽（像素）
 * @param atlasHeightPx 图集高（像素）
 * @param textureMillis 图集合成 + 贴图上传耗时（毫秒）
 * @param meshMillis `createWithMeshModel` 耗时（毫秒）—— 这就是"掉的那一帧"
 * @param totalMillis 整件耗时（毫秒）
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
)

/** 日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_GALAXY_MODEL = "SpaceTraveler"
