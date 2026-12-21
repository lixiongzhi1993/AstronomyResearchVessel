package com.spacetraveler.musicbox.geometry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 单位 UV 球的顶点与三角形数据（**纯函数，可 JVM 测**）。
 *
 * ## 为什么从适配层搬出来
 *
 * 2026-12-11 报的「3D 视角看见天体模型内部的面」根因是**三角形绕序朝内**：
 * 材质用 `MaterialCullingMode.BACK` 只画正面，而旧索引把"正面"算成了球的内壁，
 * 于是外侧被剔掉、看到的是远半球的内表面。
 *
 * 绕序对不对不能靠截图猜（本项目截图管道会冻结，KB C93），所以把索引生成做成纯函数，
 * 用「每个三角形的几何法线与顶点质心同向」这条不变式在 JVM 里锁住。
 *
 * ## 坐标与 UV 约定（与 `BodyBake.bakeAlbedo` 对齐）
 *
 * - 半径 1、`+Y` 为北极；
 * - `u = 经度 / 2π`（0 → 2π 对应 0 → 1）；
 * - `v = 1 − 纬度比`（北极 `v = 1`，与"第 0 行是北极"的位图约定一致）。
 *
 * @param positions 顶点位置，按 `x, y, z` 连续存放（单位球，无单位）
 * @param normals 顶点法线，与 [positions] 一一对应（单位球上等于位置本身）
 * @param uvs 顶点 UV，按 `u, v` 连续存放
 * @param indices 三角形索引（每 3 个一组，**逆时针朝外**）
 */
data class UnitSphereGeometry(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
) {
    /** 顶点数（= `positions.size / 3`）。 */
    val vertexCount: Int get() = positions.size / 3
}

/** [UnitSphereGeometry] 的生成入口。 */
object UnitSphereGeometryFactory {

    /**
     * 生成一张单位 UV 球。
     *
     * ## 绕序为什么是 `(a, a+1, b)` / `(a+1, b+1, b)`
     *
     * 纬度圈 `ring` 的极角 `polar = v · π`，经度 `longitude = u · 2π`：
     * `x = sin(polar)·cos(longitude)`、`y = cos(polar)`、`z = sin(polar)·sin(longitude)`。
     * 取赤道附近的两个三角形，`(v1 − v0) × (v2 − v0)` 指向 **+X（球外）** 才符合平台默认的
     * 逆时针正面约定（`PortholeSpace` 的球用 `CULLING FRONT` 看内壁，反证了这一点）。
     * 旧代码用 `(a, b, a+1)`，同一算法得到 **−X（球内）**，正是内壁 bug 的来源。
     *
     * @param segments 经度分段（≥ 3）
     * @param rings 纬度分段（≥ 2）
     */
    fun create(segments: Int, rings: Int): UnitSphereGeometry {
        require(segments >= 3) { "segments 至少要 3（当前 $segments）" }
        require(rings >= 2) { "rings 至少要 2（当前 $rings）" }

        val stride = segments + 1
        val vertexCount = stride * (rings + 1)
        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)

        var vertex = 0
        for (ring in 0..rings) {
            val v = ring.toFloat() / rings
            val polar = v * PI.toFloat()
            val sinPolar = sin(polar)
            val cosPolar = cos(polar)
            for (segment in 0..segments) {
                val u = segment.toFloat() / segments
                val longitude = u * 2f * PI.toFloat()
                val x = sinPolar * cos(longitude)
                val z = sinPolar * sin(longitude)
                val base = vertex * 3
                positions[base] = x
                positions[base + 1] = cosPolar
                positions[base + 2] = z
                normals[base] = x
                normals[base + 1] = cosPolar
                normals[base + 2] = z
                val uvBase = vertex * 2
                uvs[uvBase] = u
                uvs[uvBase + 1] = 1f - v
                vertex++
            }
        }

        val indices = IntArray(rings * segments * 6)
        var cursor = 0
        for (ring in 0 until rings) {
            for (segment in 0 until segments) {
                val a = ring * stride + segment
                val b = a + stride
                // 朝外（逆时针）绕序：见上面的 KDoc
                indices[cursor++] = a
                indices[cursor++] = a + 1
                indices[cursor++] = b
                indices[cursor++] = a + 1
                indices[cursor++] = b + 1
                indices[cursor++] = b
            }
        }
        return UnitSphereGeometry(positions, normals, uvs, indices)
    }
}
