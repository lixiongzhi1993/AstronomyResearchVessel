package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb
import kotlin.math.cos
import kotlin.math.sin

/**
 * 星体某一层的**纯网格数据**（单精度、局部坐标，不含任何 SDK 类型）。
 *
 * 与 `surface/TerrainChunkMesh` 同一个约定：领域层只产出数组，转换与资源注册
 * 交给适配层（`star/adapter`）。
 *
 * @param positions 顶点位置（局部坐标，圆盘在 z = 0 平面、半径 1）
 * @param normals 顶点法线（圆盘 = +Z）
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
 * 恒星**圆盘公告板**：半径 1、位于 `z = 0` 平面、法线 `+Z`、UV 铺满 `[0,1]²`。
 *
 * ## 为什么不是球
 *
 * 圆面的细节（米粒 / 黑子 / 临边昏暗）全部烘在一张**圆面贴图**里
 * （见 `StarSurfaceDisc`）：贴图就是"从眼睛看过去的样子"，所以载体只需要一块
 * 正对眼睛的圆盘。球体的唯一额外信息是"近侧更近"的深度差 —— 在舱内看 25° 圆面时
 * 那个差值是几米，挡不住任何东西（见 `StarSurfaceDisc` 的文件头）。
 *
 * 收益是数量级的：65 个顶点取代 40,962 个；贴图给出 1024 纹素级的细节；
 * 临边昏暗天然跟着眼睛（公告板每帧正对眼睛），不再需要"按建模方向烘死"。
 *
 * ## 为什么是 64 段
 *
 * 圆的弓高：`1 − cos(π/64) ≈ 0.0012`，25° 圆面在整墙舷窗上约 1000 px 直径
 * ⇒ 轮廓偏离真圆 0.6 px。32 段是 2.4 px，会看出多边形；128 段只是多 64 个顶点，
 * 收益不到 1 px。64 段是"看不出、也不浪费"的档。
 *
 * ## UV 为什么不会绕圈
 *
 * 圆盘的 UV 是位置的线性映射 `uv = position × 0.5 + 0.5`，没有经度环绕 —— 
 * 这也正是它比球面贴图（经线接缝）可靠的原因。
 */
object StarDisc {

    /** 圆周分段数（见文件头）。 */
    const val SEGMENTS = 64

    /** 顶点数 = 圆心 1 + 圆周 [SEGMENTS]（日志与预算核对用）。 */
    const val VERTEX_COUNT = SEGMENTS + 1

    /**
     * 构建单位圆盘网格（半径 1，球心在原点，法线 `+Z`）。
     *
     * @return 顶点数 = 1 + [SEGMENTS]，三角形数 = [SEGMENTS]
     */
    fun build(segments: Int = SEGMENTS): StarMeshData {
        require(segments in 3..1024)
        val vertexCount = segments + 1
        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 3) { 1f }
        val uvs = FloatArray(vertexCount * 2)

        // 顶点 0：圆心（uv 正中）
        uvs[0] = 0.5f
        uvs[1] = 0.5f
        normals[2] = 1f

        for (segment in 0 until segments) {
            val angle = 2.0 * Math.PI * segment / segments
            val x = cos(angle).toFloat()
            val y = sin(angle).toFloat()
            val vertex = segment + 1
            positions[vertex * 3] = x
            positions[vertex * 3 + 1] = y
            positions[vertex * 3 + 2] = 0f
            normals[vertex * 3 + 2] = 1f
            uvs[vertex * 2] = x * 0.5f + 0.5f
            uvs[vertex * 2 + 1] = y * 0.5f + 0.5f
        }

        val indices = IntArray(segments * 3)
        for (segment in 0 until segments) {
            val current = segment + 1
            val next = if (segment == segments - 1) 1 else segment + 2
            indices[segment * 3] = 0
            // 逆时针（从 +Z 看）：圆心 → 当前 → 下一个
            indices[segment * 3 + 1] = current
            indices[segment * 3 + 2] = next
        }

        return StarMeshData(positions, normals, colors, uvs, indices)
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
 * 日冕在视觉上就是**平面发光结构**（没有可分辨的景深），做成球要多花
 * 一个网格对象（约 0.5 s 的 `create`），收益为零。
 *
 * @param halfSizeM 半边长（米）
 * @param distanceM 板心到局部原点的距离（米，负 Z 方向）。通常与光球中心一致
 * @param color 顶点色（线性 RGB）。强度写在这里，材质基色决定整体亮度
 * @return 纯网格数据（4 顶点 / 2 三角形）
 */
fun starBillboardMesh(
    halfSizeM: Float,
    distanceM: Float,
    color: LinearRgb,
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
            0f, 0f,
            1f, 0f,
            1f, 1f,
            0f, 1f,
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
