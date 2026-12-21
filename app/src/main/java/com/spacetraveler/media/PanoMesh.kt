package com.spacetraveler.media

import kotlin.math.cos
import kotlin.math.sin

/**
 * 全景网格的**纯几何**：一个（部分）球的内壁 + 等距柱状 UV。
 *
 * ## 为什么要自己算，而不是用平台的 `MeshResource.createSphere`
 *
 * 平台的 `createSphere` 只有"整球"一种：180° 片源铺上去会被当成整 360° 铺满，
 * 横向被压扁一半（人变瘦、地平线错位），"180° 是弯的"这件事就只剩弧度、没有正确画面。
 * 半球需要**只覆盖经度 [-90°, +90°]** 的网格，只能自己生成顶点。
 *
 * ## 坐标系与朝向（Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）
 *
 * - 经度 `lon = 0` ⇒ 正前方（−Z）；`lon = +90°` ⇒ 右（+X）；`lon = −90°` ⇒ 左（−X）。
 * - 纬度 `lat = 0` ⇒ 赤道（与眼同高）；`+90°` 天顶、`−90°` 脚底。
 * - UV：`u = (lon + halfLon) / (2 * halfLon)`，`v = (90 + lat) / 180`
 *   ⇒ `u = 0.5` 永远是玩家正前方，`v = 1` 天顶、`v = 0.5` 赤道、`v = 0` 脚底。
 *
 * ## 顶点绕序
 *
 * 三角形按"从球外看是逆时针"生成（正面朝外）。渲染侧再用 `MaterialCullingMode.FRONT`
 * 剔掉正面，就能从球**内侧**看见画面 —— 与平台整球的做法一致。
 *
 * @property positionsXyz 顶点坐标（米，Stage 坐标），长度 = 顶点数 × 3
 * @property normalsXyz 顶点法线（**朝外**的单位向量），长度同 [positionsXyz]
 * @property uv 纹理坐标，长度 = 顶点数 × 2
 * @property indices 三角形索引（每 3 个一个三角形，正面朝外）
 */
data class PanoMeshData(
    val positionsXyz: FloatArray,
    val normalsXyz: FloatArray,
    val uv: FloatArray,
    val indices: IntArray,
) {

    /** 顶点数。 */
    val vertexCount: Int
        get() = positionsXyz.size / 3

    /** 三角形数。 */
    val triangleCount: Int
        get() = indices.size / 3
}

/**
 * 生成全景网格数据。
 *
 * @param halfLongitudeDegrees 半经度跨度（度）：180° 片源传 90，360° 片源传 180
 * @param radiusM 球半径（米），必须为正
 * @param latitudeSteps 纬度方向的分段数（越大越圆滑）；至少 2
 * @param longitudeSteps 经度方向的分段数；至少 2
 * @return 顶点 / 法线 / UV / 索引；`halfLongitudeDegrees <= 0` 或半径非正时返回空网格
 *
 * 顶点排列：`(latIndex, lonIndex)` 先行后列，`latIndex ∈ [0, latitudeSteps]`、
 * `lonIndex ∈ [0, longitudeSteps]`，共 `(latitudeSteps + 1) * (longitudeSteps + 1)` 个。
 */
fun buildPanoMesh(
    halfLongitudeDegrees: Float,
    radiusM: Float,
    latitudeSteps: Int = DEFAULT_LATITUDE_STEPS,
    longitudeSteps: Int = DEFAULT_LONGITUDE_STEPS,
): PanoMeshData {
    val rings = latitudeSteps.coerceAtLeast(2)
    val segments = longitudeSteps.coerceAtLeast(2)
    if (halfLongitudeDegrees <= 0f || radiusM <= 0f || !radiusM.isFinite()) {
        return PanoMeshData(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))
    }
    val rowCount = rings + 1
    val columnCount = segments + 1
    val vertexCount = rowCount * columnCount
    val positions = FloatArray(vertexCount * 3)
    val normals = FloatArray(vertexCount * 3)
    val uv = FloatArray(vertexCount * 2)

    for (latIndex in 0..rings) {
        // 从天顶向下遍历，VideoMaterial 的 V 轴向上。
        val rowFraction = latIndex.toFloat() / rings
        val latRad = Math.toRadians(90.0 - rowFraction * 180.0)
        val cosLat = cos(latRad)
        val sinLat = sin(latRad)
        for (lonIndex in 0..segments) {
            val u = lonIndex.toFloat() / segments
            val lonRad = Math.toRadians(
                -halfLongitudeDegrees.toDouble() + u * (2.0 * halfLongitudeDegrees),
            )
            // 朝外单位向量：lon=0 在 -Z，lon=+90° 在 +X。
            val nx = (cosLat * sin(lonRad)).toFloat()
            val ny = sinLat.toFloat()
            val nz = (-cosLat * cos(lonRad)).toFloat()
            val vertex = latIndex * columnCount + lonIndex
            positions[vertex * 3] = nx * radiusM
            positions[vertex * 3 + 1] = ny * radiusM
            positions[vertex * 3 + 2] = nz * radiusM
            normals[vertex * 3] = nx
            normals[vertex * 3 + 1] = ny
            normals[vertex * 3 + 2] = nz
            uv[vertex * 2] = u
            uv[vertex * 2 + 1] = 1f - rowFraction
        }
    }

    val indices = IntArray(rings * segments * 6)
    var cursor = 0
    for (latIndex in 0 until rings) {
        for (lonIndex in 0 until segments) {
            val a = latIndex * columnCount + lonIndex
            val b = a + 1
            val c = (latIndex + 1) * columnCount + lonIndex + 1
            val d = (latIndex + 1) * columnCount + lonIndex
            // 从球外看逆时针：a→b→c、a→c→d（见文件头"顶点绕序"）。
            indices[cursor++] = a
            indices[cursor++] = b
            indices[cursor++] = c
            indices[cursor++] = a
            indices[cursor++] = c
            indices[cursor++] = d
        }
    }
    return PanoMeshData(positions, normals, uv, indices)
}

/** 默认纬度分段：32 段 ≈ 5.6° 一格，12 m 球上约 1.2 m 一段，投影误差肉眼不可见。 */
const val DEFAULT_LATITUDE_STEPS: Int = 32

/** 默认经度分段：64 段 ≈ 5.6° 一格。 */
const val DEFAULT_LONGITUDE_STEPS: Int = 64
