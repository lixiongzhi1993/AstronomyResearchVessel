package com.spacetraveler.porthole

import com.spacetraveler.platform.removeRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.surface.cloud.CloudDomeParams
import com.spacetraveler.surface.cloud.SurfaceSkyDomeParams
import kotlin.math.cos
import kotlin.math.sin

/**
 * 用一份 `ShaderGraphMaterial` 画的**球面穹顶**（GPU 云穹顶 / GPU 天空穹顶共用）。
 *
 * ## 它是什么
 *
 * 一个单位球网格 + 一份着色器图材质 + 一组参数端口。几何半径烘成 1，真实半径由
 * 实体缩放给；着色器只吃 `normalize(objPos)` 与端口值。两种用途只是
 * [GpuDomeSpec] 不同（材质路径 + 端口名），绘制逻辑完全一样：
 *
 * | 用途 | res3d 场景 | 着色器入口 | 输出含义 |
 * | --- | --- | --- | --- |
 * | 云（SURF-13 / C1） | `CloudDomeScene` | `cloudDome` | 只加云的光；叠在顶点色天空之上 |
 * | 天空+云（SURF-13 / C2） | `SurfaceSkyScene` | `surfaceSky` | 天空 × 透射率 + 散射；一趟画完 |
 *
 * ## 为什么天空要单独一个入口（2026-11-28）
 *
 * 加法混合下"云 = 天空 + 散射光"，晴天基色蓝通道已 0.88，再加一层不透明的云必然饱和：
 * 实测整片天顶读 `(237,239,245)`、逐行标准差 < 2，云只剩一块白板。
 * `surfaceSky` 在同一次片元里做 `天空 × 透射率 + 散射`，云核与空隙都能读出结构。
 *
 * ## 混合方式固定 ADD
 *
 * `Custom Function` 拿不到逐像素 alpha（平台限制，见 `cloudDome.glsl` 文件头），
 * 颜色只能按"预乘 alpha 的散射光量"给出、由平台**加到**背景上。天空入口的输出
 * 已经是完整合成结果，背景（星空）足够暗时加法等价于替换。
 *
 * ## 线程
 *
 * 全部方法只在主线程调用（要碰 ECS）。材质加载同步（bundle 已缓存时是毫秒级）。
 */
internal class ShaderDomeGpu(
    private val content: SpatialViewContent,
    private val spec: GpuDomeSpec,
) {

    private var mesh: MeshResource? = null
    private var material: ShaderGraphMaterial? = null
    private var entity: ModelEntity? = null

    /** 当前宿主（天球根）。换根之后要重新挂，否则窗外 / 地表都看不见。 */
    private var hostedOn: Entity? = null

    /** 上一次写进端口的参数（`null` = 还没写过；逐帧去重靠它）。 */
    private var appliedValues: List<Any>? = null

    /** 上一次写进变换的半径缩放（1 = 网格自己的半径）。 */
    private var appliedRadiusScale = Float.NaN

    /** 上一次写进变换的四元数分量（逐帧比较，避免重复写 ECS）。 */
    private var appliedRotation: FlightQuat? = null

    /** 是否已经建好（建好之后 [show] 只更新参数，不重建）。 */
    val isBuilt: Boolean get() = entity != null

    /**
     * 建出 / 更新**云穹顶**并挂到 [anchor] 下。
     *
     * @param params 本帧参数（[CloudDomeParams.of] 的产物）
     * @param enuToStage 当地 ENU → Stage 的旋转（与天空穹顶 / 太阳盘**同一个**四元数）
     * @param radiusM 穹顶半径（米；实体缩放 = 它）
     * @param anchor 宿主实体（天球根：跟着眼睛走、不跟飞行姿态转）
     * @return 是否可用；`false` = 材质没加载成功（调用方保留 CPU 云，不许画成空天）
     */
    fun showCloud(params: CloudDomeParams, enuToStage: FlightQuat, radiusM: Float, anchor: Entity): Boolean {
        require(spec.portNames.size == CLOUD_PORT_COUNT) {
            "云穹顶端口数应为 $CLOUD_PORT_COUNT，实际 ${spec.portNames.size}"
        }
        return show(valuesOf(params), enuToStage, radiusM, anchor)
    }

    /**
     * 建出 / 更新**天空 + 云合成穹顶**并挂到 [anchor] 下。
     *
     * @param params 本帧参数（[SurfaceSkyDomeParams.of] 的产物：云参数 + 渐变两端）
     * @param enuToStage 当地 ENU → Stage 的旋转（与顶点色天空穹顶 / 太阳盘同一个）
     * @param radiusM 穹顶半径（米；实体缩放 = 它）
     * @param anchor 宿主实体（天球根）
     * @return 是否可用；`false` = 材质没加载成功（调用方必须退回顶点色天空 + CPU 云）
     */
    fun showSky(params: SurfaceSkyDomeParams, enuToStage: FlightQuat, radiusM: Float, anchor: Entity): Boolean {
        require(spec.portNames.size == SKY_PORT_COUNT) {
            "天空穹顶端口数应为 $SKY_PORT_COUNT，实际 ${spec.portNames.size}"
        }
        val values = valuesOf(params.cloud) + listOf(vec3Of(params.horizonSky), vec3Of(params.zenithSky))
        return show(values, enuToStage, radiusM, anchor)
    }

    /** 建件、挂载、写变换与参数（两个入口唯一的差别就是 [values] 的长度）。 */
    private fun show(values: List<Any>, enuToStage: FlightQuat, radiusM: Float, anchor: Entity): Boolean {
        if (entity == null && !build()) return false
        val dome = entity ?: return false
        if (hostedOn !== anchor) {
            val previous = hostedOn
            if (previous != null) {
                runCatching { previous.removeChild(dome) }
                    .onFailure { Log.w(TAG, "${spec.labelZh}: 从旧宿主摘除失败 -> ${it.message}") }
            }
            anchor.addChild(dome)
            hostedOn = anchor
        }
        setVisible(true)
        applyRadius(radiusM)
        applyRotation(enuToStage)
        return applyValues(values)
    }

    /** 隐藏（不释放；下次 [show] 只切可见性）。 */
    fun hide() {
        val dome = entity ?: return
        runCatching { dome.components[ModelComponent::class.java]?.isVisible = false }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 隐藏失败 -> ${it.message}") }
    }

    /** 释放整件资源（幂等；先摘实体再关网格 / 材质）。 */
    fun close() {
        entity?.let { dome ->
            val host = hostedOn
            if (host != null) {
                runCatching { host.removeChild(dome) }
                    .onFailure { Log.w(TAG, "${spec.labelZh}: 从宿主摘除失败 -> ${it.message}") }
            } else {
                runCatching { content.removeRoomEntity(dome) }
                    .onFailure { Log.w(TAG, "${spec.labelZh}: 从场景摘除失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedOn = null
        appliedValues = null
        appliedRotation = null
        appliedRadiusScale = Float.NaN
        mesh?.let { runCatching { it.close() }.onFailure { error -> Log.w(TAG, "${spec.labelZh}: 关网格失败 -> ${error.message}") } }
        mesh = null
        material?.let {
            runCatching { it.close() }.onFailure { error -> Log.w(TAG, "${spec.labelZh}: 关材质失败 -> ${error.message}") }
        }
        material = null
    }

    /** 建网格 / 材质 / 实体（只在第一次调用时走）。 */
    private fun build(): Boolean {
        val startedAtNanos = System.nanoTime()
        val builtMesh =
            runCatching {
                MeshResource.createWithMeshModel(
                    cloudDomeUnitSphereMeshModel(),
                    cloudDomeUnitSphereBoundingBox(),
                    spec.entityName,
                )
            }
                .onFailure { Log.w(TAG, "${spec.labelZh}: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull() ?: return false
        mesh = builtMesh

        val builtMaterial =
            runCatching { ShaderGraphMaterial.loadFromAssetBundle(spatialAssetBundle() ?: return false, spec.materialPath) }
                .onFailure {
                    Log.w(TAG, "${spec.labelZh}: 材质加载失败（${spec.materialPath}）-> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return false
        material = builtMaterial
        // 颜色是"预乘 alpha 的散射光"，必须用 ADD：TRANSPARENT 会让整块球面按不透明画，
        // 也就是把天空和人眼之间塞进一块盖住一切的幕布（`GalaxyDiskShader` 的 A/B 结论）。
        runCatching { builtMaterial.setBlendingMode(BlendingMode.ADD) }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 写混合方式失败 -> ${it.message}") }
        // 双面：相机的眼睛在球心，看到的永远是内侧；但射线方向与绕向无关，
        // 关掉剔除就没有"绕向变了整片天空消失"的风险（一次整屏绘制，代价可忽略）。
        runCatching { builtMaterial.setCullingMode(MaterialCullingMode.NONE) }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 写剔除方式失败 -> ${it.message}") }

        val builtEntity =
            runCatching { ModelEntity(mesh = builtMesh, material = builtMaterial) }
                .onFailure { Log.w(TAG, "${spec.labelZh}: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull() ?: run {
                close()
                return false
            }
        builtEntity.setName(spec.entityName)
        runCatching { builtEntity.components[ModelComponent::class.java]?.isVisible = false }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 初始隐藏失败 -> ${it.message}") }
        entity = builtEntity
        val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
        Log.i(
            TAG,
            "${spec.labelZh}: 着色器建件 ${millis} ms（单位球 ${CLOUD_DOME_UNIT_SPHERE_PARALLEL_SEGMENTS}×" +
                "${CLOUD_DOME_UNIT_SPHERE_MERIDIAN_SEGMENTS}，材质 ${spec.materialPath}，端口 ${spec.portNames.size} 个）",
        )
        return true
    }

    /** 半径只进实体缩放（见类注释）。 */
    private fun applyRadius(radiusM: Float) {
        if (!(radiusM > 0f) || !radiusM.isFinite()) return
        if (radiusM == appliedRadiusScale) return
        val transform = entity?.components?.get(TransformComponent::class.java) ?: return
        runCatching { transform.setScaleVector(Vector3(radiusM, radiusM, radiusM)) }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 写半径失败 -> ${it.message}") }
            .onSuccess { appliedRadiusScale = radiusM }
    }

    /** 朝向：与顶点色天空穹顶 / 太阳盘同一个 `enuToStage`。 */
    private fun applyRotation(enuToStage: FlightQuat) {
        if (enuToStage == appliedRotation) return
        val transform = entity?.components?.get(TransformComponent::class.java) ?: return
        runCatching { transform.setQuaternion(enuToStage.toSdkQuat()) }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 写朝向失败 -> ${it.message}") }
            .onSuccess { appliedRotation = enuToStage }
    }

    /** 可见性（只在这里切；每帧切 `isVisible` 会让渲染层反复重建批次）。 */
    private fun setVisible(visible: Boolean) {
        val model = entity?.components?.get(ModelComponent::class.java) ?: return
        if (model.isVisible == visible) return
        runCatching { model.isVisible = visible }
            .onFailure { Log.w(TAG, "${spec.labelZh}: 写可见性失败 -> ${it.message}") }
    }

    /**
     * 逐个端口写参数。
     *
     * 端口顺序必须与着色器入口的形参顺序一致（`.usda` 的 `inputs:Default_1..N`）：
     * 写错一位**不会报错**，只会画出一片错的天空（KB 06 §4.0.4 第 2 条）。
     * 逐帧去重：`timeSec` 每帧都在变，其余量在稳态几乎不变，比较一遍能省掉大部分 JNI 调用。
     */
    private fun applyValues(values: List<Any>): Boolean {
        val material = material ?: return false
        if (values.size != spec.portNames.size) {
            error("${spec.labelZh}: 参数 ${values.size} 个，端口 ${spec.portNames.size} 个 —— 数量不一致会静默错位")
        }
        if (values == appliedValues) return true
        var allWritten = true
        for (index in spec.portNames.indices) {
            val name = spec.portNames[index]
            runCatching { setParameter(material, name, values[index]) }.onFailure {
                allWritten = false
                Log.w(TAG, "${spec.labelZh}: setParameter($name) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        if (allWritten) appliedValues = values
        return allWritten
    }

    /** 云参数 → 端口值（顺序与 `cloudDome` 的形参一致）。 */
    private fun valuesOf(params: CloudDomeParams): List<Any> =
        listOf(
            vec3Of(params.sunDirectionLocal),
            vec3Of(params.sunLight),
            vec3Of(params.ambientLight),
            vec3Of(params.noiseOrigin),
            params.eyeAltitudeM,
            params.inverseTwoScale,
            params.coverage,
            params.timeSec,
            params.densityGain,
            params.debugMode,
        )

    /**
     * 按值的类型选重载写参数。
     *
     * `setParameter(String, Float)` / `(String, Vector3)` 是两个重载；`Any` 装箱会走到
     * `Unsupported parameter type: Object`（KB 06 §4.0.5）。
     */
    private fun setParameter(material: ShaderGraphMaterial, name: String, value: Any) {
        when (value) {
            is Float -> material.setParameter(name, value)
            is Vector3 -> material.setParameter(name, value)
            else -> error("不支持的参数类型：${value::class.java.simpleName}")
        }
    }

    private fun vec3Of(vector: Vec3): Vector3 = Vector3(vector.x, vector.y, vector.z)

    private fun vec3Of(color: com.spacetraveler.math.LinearRgb): Vector3 =
        Vector3(color.red, color.green, color.blue)

    private companion object {

        /** 与全局一致的日志标签。 */
        private const val TAG = "SpaceTraveler"
    }
}

/**
 * 一种穹顶着色器：材质路径 + **按形参顺序**排好的端口名。
 *
 * 端口顺序是唯一会静默出错的地方（写错一位不报错），所以它和材质路径绑在同一个
 * 常量里，由 [ShaderDomeGpu] 的 `require` 卡住数量、由 `SurfaceSkyShaderParityTest`
 * 卡住"端口名 / 顺序"与 `.usda` 一致。
 *
 * @property entityName `MeshResource` / 实体名（GC 与日志里一眼认出来）
 * @property materialPath bundle 内的全路径（叶子名不行，KB 06 §4.0.3）
 * @property labelZh 日志里的中文名
 * @property portNames 端口名，顺序 = 着色器入口的形参顺序（`objPos` 是连线，不在表里）
 */
internal data class GpuDomeSpec(
    val entityName: String,
    val materialPath: String,
    val labelZh: String,
    val portNames: List<String>,
)

/** 云穹顶：端口数 = `cloudDome` 形参 − `objPos`。 */
internal const val CLOUD_PORT_COUNT = 10

/** 天空穹顶：端口数 = `surfaceSky` 形参 − `objPos`（云 10 个 + 渐变两端）。 */
internal const val SKY_PORT_COUNT = 12

/** GPU 云穹顶（`CloudDomeScene` / `cloudDome`）。 */
internal val CLOUD_DOME_SPEC =
    GpuDomeSpec(
        entityName = "CloudDomeGpu",
        materialPath = "Scenes/CloudDomeScene/Root/CloudDome/CloudDomeMaterial",
        labelZh = "GPU 云穹顶",
        portNames =
            listOf(
                "CustomFunction_Default_1",
                "CustomFunction_Default_2",
                "CustomFunction_Default_3",
                "CustomFunction_Default_4",
                "CustomFunction_Default_5",
                "CustomFunction_Default_6",
                "CustomFunction_Default_7",
                "CustomFunction_Default_8",
                "CustomFunction_Default_9",
                "CustomFunction_Default_10",
            ),
    )

/** GPU 天空穹顶（`SurfaceSkyScene` / `surfaceSky`）。 */
internal val SURFACE_SKY_SPEC =
    GpuDomeSpec(
        entityName = "SurfaceSkyGpu",
        materialPath = "Scenes/SurfaceSkyScene/Root/SurfaceSky/SurfaceSkyMaterial",
        labelZh = "GPU 天空穹顶",
        portNames =
            listOf(
                "CustomFunction_Default_1",
                "CustomFunction_Default_2",
                "CustomFunction_Default_3",
                "CustomFunction_Default_4",
                "CustomFunction_Default_5",
                "CustomFunction_Default_6",
                "CustomFunction_Default_7",
                "CustomFunction_Default_8",
                "CustomFunction_Default_9",
                "CustomFunction_Default_10",
                "CustomFunction_Default_11",
                "CustomFunction_Default_12",
            ),
    )

/**
 * 云穹顶的**单位球网格**（object 空间半径 1，顶点色白，UV 是摆设）。
 *
 * 顶点顺序与 `atmosphereDomeMeshModel` 逐字相同：`(east, north, up)` —— 也就是
 * ENU 里 **+Z 是天顶**。着色器按同一个约定取 `dir.z` 当"上"，两处必须一致；
 * 写反的表现是"云带绕着正东方向横躺"，而天空本身看起来仍然正常。
 *
 * UV 是摆设（材质不采样贴图），但部分平台要求 `uv0` 与顶点数一致，所以照标准铺满。
 */
internal fun cloudDomeUnitSphereMeshModel(): MeshModel {
    val meridianCount = CLOUD_DOME_UNIT_SPHERE_MERIDIAN_SEGMENTS
    val parallelCount = CLOUD_DOME_UNIT_SPHERE_PARALLEL_SEGMENTS
    val vertexCount = (meridianCount + 1) * (parallelCount + 1)
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val uvs = ArrayList<Vector2>(vertexCount)
    val indices = ArrayList<Int>(meridianCount * parallelCount * 6)

    for (meridian in 0..meridianCount) {
        // 仰角从 -90°（正下）到 +90°（天顶）
        val elevation = Math.PI * (meridian.toDouble() / meridianCount - 0.5)
        val cosElevation = cos(elevation).toFloat()
        val sinElevation = sin(elevation).toFloat()
        for (parallel in 0..parallelCount) {
            val azimuth = 2.0 * Math.PI * (parallel.toDouble() / parallelCount)
            val east = (cosElevation * sin(azimuth)).toFloat()
            val north = (cosElevation * cos(azimuth)).toFloat()
            val up = sinElevation
            positions += Vector3(east, north, up)
            normals += Vector3(east, north, up)
            colors += Color4.WHITE
            uvs += Vector2(parallel.toFloat() / parallelCount, meridian.toFloat() / meridianCount)
        }
    }

    val rowStride = parallelCount + 1
    for (meridian in 0 until meridianCount) {
        for (parallel in 0 until parallelCount) {
            val lowerLeft = meridian * rowStride + parallel
            val lowerRight = lowerLeft + 1
            val upperLeft = lowerLeft + rowStride
            val upperRight = upperLeft + 1
            indices += lowerLeft
            indices += lowerRight
            indices += upperRight
            indices += lowerLeft
            indices += upperRight
            indices += upperLeft
        }
    }

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/** 单位球的包围盒（中心在原点、对称；见 [ShaderDomeGpu] 类注释）。 */
internal fun cloudDomeUnitSphereBoundingBox(): BoundingBox {
    val extent = 1.2f
    return BoundingBox(Vector3.ZERO, Vector3(extent, extent, extent))
}

/**
 * 球面网格的经线分段数（从南极到北极切多少条）。
 *
 * 着色器只用方向，所以分段只决定**方向插值误差**：32 段时一片四边形的对角跨度
 * 约 5.6°，插值出的方向与真实方向差 < 0.1°，云不会沿网格边出现折线。
 */
private const val CLOUD_DOME_UNIT_SPHERE_MERIDIAN_SEGMENTS = 32

/** 球面网格的纬线分段数（绕一圈切多少条，见 [CLOUD_DOME_UNIT_SPHERE_MERIDIAN_SEGMENTS]）。 */
private const val CLOUD_DOME_UNIT_SPHERE_PARALLEL_SEGMENTS = 64

/**
 * 资产包缓存：本进程只 `AssetBundle.load` 一次（两种穹顶共用同一个 bundle）。
 *
 * 放在文件级而不是某个类的 companion 里：两份 [ShaderDomeGpu] 实例共享它，
 * 各自持一份会重复解析 1.3 MB 的包。
 */
private var cachedBundle: AssetBundle? = null

/**
 * 取（或首次加载）随 APK 打包的资产包。
 *
 * @return `null` = 包加载失败（调用方必须降级，不许画成空天）
 */
internal fun spatialAssetBundle(): AssetBundle? {
    cachedBundle?.let { return it }
    val loaded =
        runCatching { AssetBundle.load(BUNDLE_URL) }
            .onFailure { Log.w("SpaceTraveler", "穹顶: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull() ?: return null
    cachedBundle = loaded
    return loaded
}

/** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
private const val BUNDLE_URL = "asset://editor-asset.bundle"

/**
 * 组合根用：指定的穹顶着色器这次运行能不能用。
 *
 * 判据是"材质真的能加载"（不是"bundle 里有这个文件"）—— 加载会完整解析节点图，
 * 失败形态与运行时一致（`GalaxyDiskShader.isAvailable` 同一条）。
 *
 * @param spec 要检查的穹顶（云 / 天空）
 * @return 能否加载（`false` = 调用方必须走降级路径）
 */
internal fun isDomeShaderAvailable(spec: GpuDomeSpec): Boolean {
    val bundle = spatialAssetBundle() ?: return false
    return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, spec.materialPath) }
        .onFailure {
            Log.w("SpaceTraveler", "${spec.labelZh}: 不可用（${spec.materialPath}）-> ${it.javaClass.simpleName}: ${it.message}")
        }
        .isSuccess
}
