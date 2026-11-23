package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.platform.toVector3
import com.spacetraveler.warp.WarpLens
import com.spacetraveler.warp.WarpRedshiftCurtain
import kotlin.math.sqrt

/**
 * 红移 / 蓝移遮罩（[WarpRedshiftCurtain]）的**平台侧网格封装**。
 *
 * 纯几何在 `warp/` 里算好（那里不 `import com.pico.spatial.*`，JVM 可测），
 * 本文件只做两件事：把 `Vec3` / `0xRRGGBB` 换成 SDK 的 `Vector3` / `Color4`，
 * 以及给包围盒。这样"遮罩长什么样"能在单测里断言，"怎么交给 ECS"只此一处。
 *
 * ## 为什么颜色直接进顶点色
 *
 * 遮罩是加法混合（`SKY_ADDITIVE_DRAW_STYLE`）：加法加 0 就是不可见，
 * 所以**顶点色就是强度**，不需要逐顶点 alpha、不需要 shader（`gpu-dual-path.mdc` 的模拟器版）。
 *
 * ## 法线
 *
 * 无光照材质不用法线，但 [MeshModel] 必须给。这里给"指向眼睛"的反向单位向量
 * （与球壳内壁同一条约定）：将来若换成带光照的材质，看到的仍是内壁而不是一片黑。
 */
internal object RedshiftCurtainMesh {

    /**
     * 建模型。
     *
     * @param geometry 纯几何（眼睛为原点、`+z` 朝船头的局部坐标）
     * @return 可直接交给 [createMesh] 的模型；空几何时返回空模型
     */
    fun createModel(geometry: WarpRedshiftCurtain.Geometry): MeshModel {
        if (geometry.isEmpty) return EMPTY_MODEL
        val positions = geometry.positions.map { it.toVector3() }
        val normals = positions.map { position -> inwardNormal(position) }
        val colors =
            geometry.colors.map { rgb ->
                Color4(
                    ((rgb shr 16) and 0xFF) / 255f,
                    ((rgb shr 8) and 0xFF) / 255f,
                    (rgb and 0xFF) / 255f,
                    1f,
                )
            }
        return MeshModel(
            positions = positions,
            triangleIndices = geometry.indices,
            normals = normals,
            colors = colors,
            uv0 = List(positions.size) { Vector2(0f, 0f) },
        )
    }

    /**
     * 建网格资源。
     *
     * @param model [createModel] 的产物
     * @return 可直接挂到实体上的网格资源
     */
    fun createMesh(model: MeshModel): MeshResource =
        MeshResource.createWithMeshModel(model, boundingBox(), MESH_NAME)

    /**
     * 局部包围盒（中心在原点）。
     *
     * 半边长取"最粗那一档的梭半径"与"梭长"再各留 30%：遮罩顶点全在梭壁上，
     * 任何档位都不会超出；偏大只影响剔除，偏小会让整片遮罩被整体剔掉。
     */
    fun boundingBox(): BoundingBox {
        val extent = WarpLens.radiusM(ThrottleTier.JUMP_SECTOR) * BOX_MARGIN
        val longitudinal = WarpLens.HALF_LENGTH_M * BOX_MARGIN
        return BoundingBox(Vector3.ZERO, Vector3(extent, extent, longitudinal))
    }

    /** 指向眼睛的反向单位向量；原点退化时给 `+z`（无光照下不影响画面）。 */
    private fun inwardNormal(position: Vector3): Vector3 {
        val length = sqrt(
            position.x * position.x + position.y * position.y + position.z * position.z,
        )
        if (!(length > MINIMUM_LENGTH) || !length.isFinite()) return Vector3(0f, 0f, 1f)
        return Vector3(-position.x / length, -position.y / length, -position.z / length)
    }

    /** 包围盒余量（相对梭半径 / 梭长）。 */
    private const val BOX_MARGIN = 1.3f

    /** 法线退化的判定阈值（米）。 */
    private const val MINIMUM_LENGTH = 1e-5f

    /** 网格资源名（调试 / 资源池读数里能认出是哪一份）。 */
    private const val MESH_NAME = "RedshiftCurtain"

    /** 空模型（`fade = 0` 时用，避免建一份零顶点的网格资源）。 */
    private val EMPTY_MODEL =
        MeshModel(
            positions = emptyList(),
            triangleIndices = emptyList(),
            normals = emptyList(),
            colors = emptyList(),
            uv0 = emptyList(),
        )
}
