package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.warp.WarpRedshiftCurtain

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
        // 梭壁仅决定采样方向。两半球的环、扇区和方向固定，换档只变采样距离和顶点色。
        val shell = if (geometry.positions.first().z > 0f) front else rear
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
            positions = shell.positions,
            triangleIndices = geometry.indices,
            normals = shell.normals,
            colors = colors,
            uv0 = shell.uv,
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

    // 以眼睛为中心，把各方向投到同一个球面。原梭尖延伸到 12 m，穿过了 9.2 m 的盘面。
    // 保留舷窗宇宙内的绘制范围；深度测试和写入在 PortholeSpace 中均关闭。
    private const val DRAW_RADIUS_M = 7f

    private class Shell(rearSide: Boolean) {
        private val directions = WarpRedshiftCurtain.halfDirections(rearSide)
        val positions = directions.map { (it * DRAW_RADIUS_M).toVector3() }
        val normals = directions.map { (-it).toVector3() }
        val uv = List(directions.size) { Vector2(0f, 0f) }
    }

    private val front by lazy { Shell(false) }
    private val rear by lazy { Shell(true) }

    fun boundingBox(): BoundingBox {
        val extent = DRAW_RADIUS_M * 1.3f
        return BoundingBox(Vector3.ZERO, Vector3(extent, extent, extent))
    }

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
