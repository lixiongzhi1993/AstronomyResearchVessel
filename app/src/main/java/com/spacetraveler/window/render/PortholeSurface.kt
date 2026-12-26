package com.spacetraveler.window.render

import android.util.Log
import com.spacetraveler.platform.perfTrace
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.window.shape.MeshTriangle3
import com.spacetraveler.window.shape.PlaneTriangle
import com.spacetraveler.window.shape.Point2

/**
 * 一块「可原地换形状」的平面网格，扇窗的每一个可见面（窗面、边框带、轮廓线）都是一个。
 *
 * ## 为什么必须"只建一次"
 *
 * 编辑期拖动控制点会持续改轮廓。实测（模拟器 6.1.9，见 ADR-0006 R3）：
 *
 * | 做法 | 每次耗时（均值 / 最坏） |
 * | --- | --- |
 * | `MeshResource.createWithMeshModel` 新建 | **510.79 / 1004.28 ms** |
 * | `replaceWithMeshModel` 原地换顶点 | **2.74 / 12.25 ms** |
 *
 * 差约 180 倍。新建一次要卡半秒，拖动时会一顿一顿；原地替换在一帧预算内。
 * 所以这里的 `update` **只用** `replaceWithMeshModel`，绝不重新 `create`。
 *
 * ## 空几何
 *
 * 轮廓有效时才能建网格，所以构造走 [createOrNull]：几何为空返回 `null`，
 * 调用方在几何出现后再建。已经存在时 `update(空)` 只把实体隐藏，不销毁资源
 * （销毁了又要付一次 0.5 s 的新建代价）。
 *
 * @param entity 承载网格的实体（位置/朝向由调用方摆，本类不碰）
 * @param mesh 唯一的网格资源实例，后续所有形状变化都替换它
 * @param name 网格名（调试用，平台按名字区分资源）
 */
class PortholeSurface private constructor(
    val entity: ModelEntity,
    private val mesh: MeshResource,
    private val name: String,
) {

    // 只在宿主拆场时让出网格。保存最近一次上传成功的局部几何，不以窗编号代替形状比对。
    private var uploadedTriangles: List<*> = emptyList<Any>()
    private var handedOff = false

    internal fun transferTo(destination: WindowMeshTransfer<MeshResource>) {
        if (handedOff || uploadedTriangles.isEmpty() || !mesh.valid) return
        runCatching { mesh.toGlobal() }
            .onSuccess {
                destination.put(name, uploadedTriangles, mesh)
                handedOff = true
            }
            .onFailure { Log.w(TAG_PORTHOLE_RENDER, "MEDIA-RETURN: 无法暂存网格 $name", it) }
    }

    /** 当前网格的三角形数；0 表示几何为空、实体已隐藏。 */
    var triangleCount: Int = 0
        private set

    /**
     * 把网格换成 [triangles] 对应的形状。
     *
     * @return true = 网格已更新或已隐藏；false = 替换失败（资源没换成功，画面保持原样）
     */
    fun update(triangles: List<PlaneTriangle>): Boolean =
        replaceGeometry(triangles, if (triangles.isEmpty()) null else buildMeshModel(triangles) to boundingBoxOf(triangles))

    /**
     * 把网格换成**有厚度**的实体形状（窗框）。
     *
     * 与 [update] 走同一条原地替换路径（`replaceWithMeshModel`，实测 2.7 ms），
     * 区别只在于每个顶点带自己的面法线 —— 外壁与内壁的法线是水平的，不能再用 `+z`。
     *
     * @return true = 网格已更新或已隐藏；false = 替换失败
     */
    fun updateSolid(triangles: List<MeshTriangle3>): Boolean =
        replaceGeometry(
            triangles,
            if (triangles.isEmpty()) null else buildSolidMeshModel(triangles) to boundingBoxOfSolid(triangles),
        )

    /**
     * 统一的原地换网格实现。
     *
     * @param triangles 新几何的三角形
     * @param geometry 新网格模型与包围盒；为空表示几何为空，只隐藏实体
     */
    private fun replaceGeometry(
        triangles: List<*>,
        geometry: Pair<MeshModel, BoundingBox>?,
    ): Boolean {
        val model = entity.components[ModelComponent::class.java] ?: return false
        if (geometry == null) {
            // 几何暂时为空（图元被删光、并集退化）：隐藏但保留资源，下次直接复用
            model.isVisible = false
            this.triangleCount = 0
            return true
        }
        val replaced =
            runCatching { mesh.replaceWithMeshModel(geometry.first, geometry.second) }
                .onFailure { Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name 替换网格失败 -> ${it.message}") }
                .getOrDefault(false)
        if (!replaced) {
            Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name replaceWithMeshModel 返回 false")
            return false
        }
        model.isVisible = true
        uploadedTriangles = triangles.toList()
        this.triangleCount = triangles.size
        return true
    }

    /** 整块隐藏（不释放资源）。 */
    fun hide() {
        entity.components[ModelComponent::class.java]?.isVisible = false
        triangleCount = 0
    }

    /**
     * 只切可见性，不动几何（返回可见时不会重建网格）。
     *
     * 与 [hide] 的区别：`hide()` 表示"这块面当前没有几何"（会把 [triangleCount] 归零，
     * 之后要 `update` 才能回来）；这里表达的是"几何还在，但这一帧不画它"。
     */
    fun setVisible(visible: Boolean) {
        entity.components[ModelComponent::class.java]?.isVisible = visible
    }

    /**
     * 换材质（材质实例由调用方缓存复用，这里只写入）。
     *
     * ## 为什么把成功与否返回出去（2026-11-04 舷窗卡在玻璃）
     *
     * 平台在材质**离开** `ModelComponent.materials` 时可能释放该资源（非 global 的
     * `PortalMaterial` 就是如此）。写入失败必须让调用方知道 —— 调用方的材质键缓存
     * 如果先记账再写，一次失败就会被永久跳过，窗面就永远停在玻璃上（BUG-0025）。
     *
     * @param material 要写入的材质
     * @return `true` = 已写入；`false` = 写入抛异常（调用方**不要**更新缓存键，下次重试）
     */
    fun setMaterial(material: Material): Boolean =
        runCatching { entity.components[ModelComponent::class.java]?.materials?.set(0, material) }
            .onFailure {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name 换材质失败 -> ${it.message}")
            }
            .isSuccess

    /**
     * 释放网格与实体。
     *
     * 只在舷窗真的要消失时调用 —— 实测 `close()` 与新建同为 0.5 s 量级，
     * 不能拿它当"编辑期清理"的手段（ADR-0006 R3）。
     */
    fun close() {
        runCatching { entity.destroy() }
        if (!handedOff) {
            runCatching { mesh.close() }
                .onFailure { Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name 释放失败 -> ${it.message}") }
        }
    }

    companion object {
        private fun logTransfer(name: String, cold: Boolean) {
            val message = if (cold) "WINDOW-PREP: 接收网格" else "MEDIA-RETURN: 复用网格"
            Log.i(TAG_PORTHOLE_RENDER, "$message $name")
        }

        private fun uploadWindowMesh(
            returning: WindowMeshTransfer<MeshResource>?,
            name: String,
            model: MeshModel,
            bounds: BoundingBox,
            solid: Boolean,
        ): MeshResource = perfTrace("ST/windowUpload") {
            returning?.takeUnused(solid) { mesh ->
                perfTrace("ST/windowReplace") { mesh.valid && mesh.replaceWithMeshModel(model, bounds) }
            }?.also { Log.i(TAG_PORTHOLE_RENDER, "WINDOW-PREP: 已填入真实几何 $name") }
                ?: perfTrace("ST/windowCreate") { MeshResource.createWithMeshModel(model, bounds, name) }
        }

        private fun attachSurface(
            parent: com.pico.spatial.core.ecs.Entity,
            name: String,
            mesh: MeshResource,
            material: Material,
            localPositionM: Vector3,
        ): ModelEntity? =
            runCatching {
                perfTrace("ST/windowEntity") {
                    ModelEntity(mesh = mesh, material = material).also {
                        it.setName(name)
                        it.components[TransformComponent::class.java]?.setPosition(localPositionM)
                        parent.addChild(it)
                    }
                }
            }.onFailure { error ->
                runCatching { mesh.close() }
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name 实体创建失败", error)
            }.getOrNull()



        /**
         * 建一个网格槽并挂到 [parent] 下。
         *
         * @param name 网格名，同一场景内不要重名
         * @param triangles 初始几何；为空时返回 null（无从建网格）
         * @param material 材质（不透明/半透明由调用方决定）
         * @param localPositionM 相对父实体的位置（米，局部坐标）
         */
        fun createOrNull(
            parent: com.pico.spatial.core.ecs.Entity,
            name: String,
            triangles: List<PlaneTriangle>,
            material: Material,
            localPositionM: Vector3 = Vector3.ZERO,
            returning: WindowMeshTransfer<MeshResource>? = null,
        ): PortholeSurface? {
            if (triangles.isEmpty()) return null
            val mesh =
                returning?.take(name, triangles) { it.valid }
                    ?.also { logTransfer(name, returning.coldStart) }
                    ?: runCatching {
                        val model = perfTrace("ST/windowModel") { buildMeshModel(triangles) }
                        val bounds = perfTrace("ST/windowBounds") { boundingBoxOf(triangles) }
                        uploadWindowMesh(returning, name, model, bounds, solid = false)
                    }
                    .onFailure { Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name 建网格失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return null
            val entity = attachSurface(parent, name, mesh, material, localPositionM) ?: return null
            return PortholeSurface(entity, mesh, name).apply {
                this.triangleCount = triangles.size
                uploadedTriangles = triangles.toList()
            }
        }

        /**
         * 建一个**实体网格**槽并挂到 [parent] 下（窗框用）。
         *
         * 与 [createOrNull] 的区别只有顶点法线：实体三角形自带逐面法线，
         * 外壁 / 内壁才能被正确照亮，而不是全部按 `+z` 打光。
         *
         * @param triangles 初始几何；为空时返回 null（无从建网格）
         */
        fun createSolidOrNull(
            parent: com.pico.spatial.core.ecs.Entity,
            name: String,
            triangles: List<MeshTriangle3>,
            material: Material,
            localPositionM: Vector3 = Vector3.ZERO,
            returning: WindowMeshTransfer<MeshResource>? = null,
        ): PortholeSurface? {
            if (triangles.isEmpty()) return null
            val mesh =
                returning?.take(name, triangles) { it.valid }
                    ?.also { logTransfer(name, returning.coldStart) }
                    ?: runCatching {
                        val model = perfTrace("ST/windowModel") { buildSolidMeshModel(triangles) }
                        val bounds = perfTrace("ST/windowBounds") { boundingBoxOfSolid(triangles) }
                        uploadWindowMesh(returning, name, model, bounds, solid = true)
                    }
                    .onFailure { Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: $name 建实体网格失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return null
            val entity = attachSurface(parent, name, mesh, material, localPositionM) ?: return null
            return PortholeSurface(entity, mesh, name).apply {
                this.triangleCount = triangles.size
                uploadedTriangles = triangles.toList()
            }
        }
    }
}

/**
 * 三角形列表 → `MeshModel`（平面几何，法线统一 `+Z`）。
 *
 * 每个三角形用**独立顶点**（不共享），法线统一 `+Z`（平面几何，不需要逐面法线）。
 * 顶点共享会省一些内存，但轮廓顶点数在几百量级，省下来不值得引入索引合并的复杂度。
 */
fun buildMeshModel(triangles: List<PlaneTriangle>): MeshModel {
    val positions = ArrayList<Vector3>(triangles.size * 3)
    val normals = ArrayList<Vector3>(triangles.size * 3)
    val indices = ArrayList<Int>(triangles.size * 3)
    for (triangle in triangles) {
        for (point in arrayOf(triangle.first, triangle.second, triangle.third)) {
            indices += positions.size
            positions += Vector3(point.x, point.y, 0f)
            normals += Vector3(0f, 0f, 1f)
        }
    }
    return MeshModel(positions, indices, normals)
}

/**
 * 三维三角形列表 → `MeshModel`（**逐面法线**）。
 *
 * 与 [buildMeshModel] 的差别只有法线：实体窗框的外壁 / 内壁朝向水平，
 * 用 `+z` 法线会让它们看起来像一张贴纸。这里直接取三角形自己的右手定则法线，
 * 也就是"平面着色"——框面本来就是硬的金属，不需要平滑法线。
 *
 * 顶点同样不共享：每个三角形的三个顶点各存一份，才能让同一位置的顶点有不同法线。
 */
fun buildSolidMeshModel(triangles: List<MeshTriangle3>): MeshModel {
    val uv = ArrayList<Vector2>(triangles.size * 3)
    val span = triangles.maxOf { triangle ->
        maxOf(groundSpan(triangle.first), groundSpan(triangle.second), groundSpan(triangle.third))
    }.coerceAtLeast(.4f) * 2.2f
    val positions = ArrayList<Vector3>(triangles.size * 3)
    val normals = ArrayList<Vector3>(triangles.size * 3)
    val indices = ArrayList<Int>(triangles.size * 3)
    for (triangle in triangles) {
        val normal = triangle.normal
        for (point in arrayOf(triangle.first, triangle.second, triangle.third)) {
            indices += positions.size
            positions += Vector3(point.x, point.y, point.z)
            normals += Vector3(normal.x, normal.y, normal.z)
            uv += Vector2(.5f + (point.x + point.z) / span, .5f + (point.y + point.z) / span)
        }
    }
    return MeshModel(positions, indices, normals, uv0 = uv)
}

private fun groundSpan(point: com.spacetraveler.window.shape.Point3) =
    maxOf(kotlin.math.abs(point.x), kotlin.math.abs(point.y))

/**
 * 三角形列表的包围盒。
 *
 * `z` 方向给 1 mm 而不是 0：零厚度的包围盒会让平台算不出拾取/剔除用的交点。
 */
fun boundingBoxOf(triangles: List<PlaneTriangle>): BoundingBox {
    require(triangles.isNotEmpty()) { "三角形列表为空，无法算包围盒" }
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    for (triangle in triangles) {
        for (point: Point2 in arrayOf(triangle.first, triangle.second, triangle.third)) {
            if (point.x < minX) minX = point.x
            if (point.x > maxX) maxX = point.x
            if (point.y < minY) minY = point.y
            if (point.y > maxY) maxY = point.y
        }
    }
    val center = Vector3((minX + maxX) / 2f, (minY + maxY) / 2f, 0f)
    val halfExtent = Vector3((maxX - minX) / 2f, (maxY - minY) / 2f, BOUNDING_BOX_HALF_THICKNESS_M)
    return BoundingBox(center, halfExtent)
}

/**
 * 实体三角形的包围盒（米）。
 *
 * `z` 方向按真实厚度算：窗框已经有 40 mm 的厚度，拾取盒必须包含它，
 * 否则从侧面点窗框会点不中。半厚度仍有 1 mm 下限，防止退化成零厚度。
 */
fun boundingBoxOfSolid(triangles: List<MeshTriangle3>): BoundingBox {
    require(triangles.isNotEmpty()) { "三角形列表为空，无法算包围盒" }
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var minZ = Float.MAX_VALUE
    var maxZ = -Float.MAX_VALUE
    for (triangle in triangles) {
        for (point in arrayOf(triangle.first, triangle.second, triangle.third)) {
            if (point.x < minX) minX = point.x
            if (point.x > maxX) maxX = point.x
            if (point.y < minY) minY = point.y
            if (point.y > maxY) maxY = point.y
            if (point.z < minZ) minZ = point.z
            if (point.z > maxZ) maxZ = point.z
        }
    }
    val center = Vector3((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f)
    val halfExtent =
        Vector3(
            (maxX - minX) / 2f,
            (maxY - minY) / 2f,
            maxOf((maxZ - minZ) / 2f, BOUNDING_BOX_HALF_THICKNESS_M),
        )
    return BoundingBox(center, halfExtent)
}

/** 平面网格包围盒在 `z` 方向的半厚度（米）：1 mm，只为避免零厚度包围盒。 */
private const val BOUNDING_BOX_HALF_THICKNESS_M = 0.001f

/** 渲染层日志标签，与 `window/` 其他文件用同一个，方便一起过滤。 */
internal const val TAG_PORTHOLE_RENDER = "SpaceTraveler"
