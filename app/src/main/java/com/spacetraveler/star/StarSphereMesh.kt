package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Icosphere
import com.spacetraveler.math.LinearRgb

/**
 * 星体某一层的**纯网格数据**（单精度、局部坐标，不含任何 SDK 类型）。
 *
 * 与 `surface/TerrainChunkMesh` 同一个约定：领域层只产出数组，转换与资源注册
 * 交给适配层（`star/adapter`）。
 *
 * @param positions 顶点位置（局部坐标，球体是单位球，四边形在 z ≈ 0 的平面内）
 * @param normals 顶点法线（球体 = 位置；四边形 = +Z）
 * @param colors 顶点色（线性 RGB，每顶点 3 个分量，与 `MeshModel.colors` 的 RGB 对应）
 * @param uvs 纹理坐标（每顶点 2 个分量，u、v）
 * @param indices 三角形索引（逆时针朝外）
 */
class StarMeshData(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
) {

    /** 顶点数。 */
    val vertexCount: Int get() = positions.size / 3

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 一行说明，用于日志与预算核对。 */
    fun describe(): String = "顶点 $vertexCount · 三角形 $triangleCount"
}

/**
 * 光球：**带顶点色的单位球**。
 *
 * ## 为什么是"单位球 + 变换缩放"，而不是按渲染半径建
 *
 * `MeshResource.createWithMeshModel` 实测约 0.5–1.0 s（KB 06 §7.4.1），所以网格必须
 * **一次建好、整会话复用**。而星体的张角会随飞船距离连续变化 —— 那就只改
 * `TransformComponent.setScaleVector`（`javap` 已确认存在），几何不动。
 *
 * 单位球的缩放是**等比**的，法线不会被非等比缩放破坏。
 *
 * ## 为什么顶点色在这里烘死
 *
 * 平台没有自定义着色器（`universe-visuals.md` §1.1），逐帧改顶点色要走
 * `replaceWithMeshModel` ≈ 11.5 ms / 千顶点（10,242 顶点就是 118 ms），进不了帧预算。
 * 所以临边昏暗只能按"建模那一刻的正对方向"烘死，边界见 [StarPhotosphere] 的文件头。
 */
object StarSphere {

    /**
     * 屏占比大时用的细分级别（20,480 面 / 10,242 顶点）。
     *
     * 判据是**边缘弓高 ≤ 0.5 px**：25° 半角在整墙舷窗上约占 1000 px 直径，
     * L5 的 2.2° 边长对应弓高 ≈ 1000 × (1 − cos 1.1°) ≈ 0.18 px，留足余量。
     * L4（4.3°，弓高 0.7 px）在半角 12° 以上就会看到多边形棱。
     */
    const val SUBDIVISION = 5

    /**
     * 某个细分级别的顶点数：`10 × 4^level + 2`。
     *
     * 抽成函数是为了让日志与预算核对用同一个数字来源（`Icosphere` 里那条公式
     * 是唯一的权威定义，这里只是转发，避免两处说法漂移）。
     *
     * @param subdivision 细分级别，默认 [SUBDIVISION]
     */
    fun vertexCount(subdivision: Int = SUBDIVISION): Int = 10 * (1 shl (2 * subdivision)) + 2

    /**
     * 构建光球网格。
     *
     * @param appearance 外观参数（基色、种子、扰动幅度）
     * @param subObserverDirection 天体坐标系里"正对观察者"的方向。
     *   本项目的局部坐标系里恒星中心在 −Z、观察者在原点，所以观察方向是 **+Z**
     *   （由 [StarLayerLayout.OBSERVER_DIRECTION_IN_LOCAL] 给出）
     * @param subdivision 细分级别，默认 [SUBDIVISION]
     */    fun build(
        appearance: StarAppearance,
        subObserverDirection: DoubleVec3 = StarLayerLayout.OBSERVER_DIRECTION_IN_LOCAL,
        subdivision: Int = SUBDIVISION,
    ): StarMeshData {
        val vertices = Icosphere.vertices(subdivision)
        val indices = Icosphere.indices(subdivision)
        val vertexCount = vertices.size

        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 3)

        for (index in 0 until vertexCount) {
            val direction = vertices[index]
            val base = index * 3
            // 单位球：位置即法线
            positions[base] = direction.x.toFloat()
            positions[base + 1] = direction.y.toFloat()
            positions[base + 2] = direction.z.toFloat()
            normals[base] = direction.x.toFloat()
            normals[base + 1] = direction.y.toFloat()
            normals[base + 2] = direction.z.toFloat()

            val color = StarPhotosphere.photosphereColorAt(direction, subObserverDirection, appearance)
            colors[base] = color.red
            colors[base + 1] = color.green
            colors[base + 2] = color.blue
        }

        // 光球不做 UV：所有明暗都在顶点色里，贴图只会多占一份显存
        return StarMeshData(
            positions = positions,
            normals = normals,
            colors = colors,
            uvs = FloatArray(0),
            indices = indices,
        )
    }
}

/**
 * 朝向观察者、位于局部 `z = -distanceM` 平面上的**正方形公告板**。
 *
 * ## 为什么公告板要"朝向 −Z 而不是朝向相机"
 *
 * 整座天球（包括星体）是**绕窗心整体旋转**的：实体的四元数由飞行姿态给出
 * （`SkyFlightRig`），几何本身永远建在"船头方向 = −Z"这个局部约定里。
 * 这样星体与星点 / 深空两层用同一套坐标约定，不需要每帧重算朝向。
 *
 * ## 为什么是正方形而不是球
 *
 * 日冕与日珥在视觉上就是**平面发光结构**（没有可分辨的景深），做成球要多花
 * 一个网格对象（约 0.5 s 的 `create`），收益为零。
 *
 * @param halfSizeM 半边长（米）
 * @param distanceM 板心到局部原点的距离（米，负 Z 方向）。通常与光球中心一致
 * @param color 顶点色（线性 RGB）。强度写在这里，材质基色决定整体亮度
 * @param uvRect 四角的 UV 映射，顺序为「左下、右下、右上、左上」
 * @return 纯网格数据（4 顶点 / 2 三角形）
 */
fun starBillboardMesh(
    halfSizeM: Float,
    distanceM: Float,
    color: LinearRgb,
    uvRect: UvRect = UvRect.FULL,
): StarMeshData {
    val z = -distanceM
    val positions =
        floatArrayOf(
            -halfSizeM, -halfSizeM, z,
            halfSizeM, -halfSizeM, z,
            halfSizeM, halfSizeM, z,
            -halfSizeM, halfSizeM, z,
        )
    // 法线朝 +Z（指向观察者所在的局部原点一侧）
    val normals = FloatArray(4 * 3) { if (it % 3 == 2) 1f else 0f }
    val colors =
        floatArrayOf(
            color.red, color.green, color.blue,
            color.red, color.green, color.blue,
            color.red, color.green, color.blue,
            color.red, color.green, color.blue,
        )
    val uvs =
        floatArrayOf(
            uvRect.u0, uvRect.v0,
            uvRect.u1, uvRect.v0,
            uvRect.u1, uvRect.v1,
            uvRect.u0, uvRect.v1,
        )
    return StarMeshData(
        positions = positions,
        normals = normals,
        colors = colors,
        uvs = uvs,
        // 逆时针（从 +Z 看）：(0,1,2) 与 (0,2,3)
        indices = intArrayOf(0, 1, 2, 0, 2, 3),
    )
}

/**
 * 一组公告板拼成的**单个网格**（多个三角形段共用一份材质与贴图）。
 *
 * 用途：日珥是"几条弧"而不是一条，但它们可以共用同一张贴图 —— 只要每块板的
 * UV 不同（或用 [UvRect.FLIPPED_U] 做镜像）。这样 3–5 条日珥只花**一个网格对象**
 * （约 0.5 s 的 `create`），而不是每条一个。
 */
object StarBillboardBatch {

    /**
     * 把若干块板拼进一个网格。
     *
     * @param boards 每块板的几何（半边长、中心位置、绕局部 Z 的旋转角、UV 矩形）
     * @param color 统一的顶点色
     */
    fun build(boards: List<Board>, color: LinearRgb): StarMeshData {
        require(boards.isNotEmpty()) { "公告板批次不能为空（0 顶点网格在各实现上行为不一致）" }
        val vertexCount = boards.size * 4
        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)
        val indices = IntArray(boards.size * 6)

        boards.forEachIndexed { boardIndex, board ->
            val base = boardIndex * 4
            val cos = kotlin.math.cos(board.rotationRadians)
            val sin = kotlin.math.sin(board.rotationRadians)
            val corners =
                arrayOf(
                    floatArrayOf(-board.halfSizeM, -board.halfSizeM),
                    floatArrayOf(board.halfSizeM, -board.halfSizeM),
                    floatArrayOf(board.halfSizeM, board.halfSizeM),
                    floatArrayOf(-board.halfSizeM, board.halfSizeM),
                )
            val cornerUvs =
                arrayOf(
                    floatArrayOf(board.uvRect.u0, board.uvRect.v0),
                    floatArrayOf(board.uvRect.u1, board.uvRect.v0),
                    floatArrayOf(board.uvRect.u1, board.uvRect.v1),
                    floatArrayOf(board.uvRect.u0, board.uvRect.v1),
                )
            for (corner in 0 until 4) {
                val vertex = base + corner
                val px = corners[corner][0]
                val py = corners[corner][1]
                // 绕局部 Z 旋转后再平移到板心
                val x = px * cos - py * sin + board.centerX
                val y = px * sin + py * cos + board.centerY
                positions[vertex * 3] = x
                positions[vertex * 3 + 1] = y
                positions[vertex * 3 + 2] = board.centerZ
                normals[vertex * 3 + 2] = 1f
                colors[vertex * 3] = color.red
                colors[vertex * 3 + 1] = color.green
                colors[vertex * 3 + 2] = color.blue
                uvs[vertex * 2] = cornerUvs[corner][0]
                uvs[vertex * 2 + 1] = cornerUvs[corner][1]
            }
            val cursor = boardIndex * 6
            indices[cursor] = base
            indices[cursor + 1] = base + 1
            indices[cursor + 2] = base + 2
            indices[cursor + 3] = base
            indices[cursor + 4] = base + 2
            indices[cursor + 5] = base + 3
        }

        return StarMeshData(positions, normals, colors, uvs, indices)
    }

    /**
     * 一块公告板。
     *
     * @param halfSizeM 半边长（米）。弧类元素要非正方时由 UV 与贴图比例配合
     * @param centerX 板心 X（局部米）
     * @param centerY 板心 Y（局部米）
     * @param centerZ 板心 Z（局部米，通常是负值）
     * @param rotationRadians 绕局部 Z 的旋转（弧度），用来把弧摆到圆周不同位置
     * @param uvRect UV 映射（可镜像，让同一张贴图看起来不一样）
     */
    data class Board(
        val halfSizeM: Float,
        val centerX: Float,
        val centerY: Float,
        val centerZ: Float,
        val rotationRadians: Float = 0f,
        val uvRect: UvRect = UvRect.FULL,
    )
}

/**
 * 公告板的 UV 矩形。
 *
 * @param u0 左边界
 * @param v0 下边界
 * @param u1 右边界
 * @param v1 上边界
 */
data class UvRect(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {

    companion object {

        /** 整张贴图。 */
        val FULL = UvRect(0f, 0f, 1f, 1f)

        /** 左右镜像：同一条弧换个方向看，肉眼不会觉得是复制品。 */
        val FLIPPED_U = UvRect(1f, 0f, 0f, 1f)

        /** 上下翻转。 */
        val FLIPPED_V = UvRect(0f, 1f, 1f, 0f)
    }
}
