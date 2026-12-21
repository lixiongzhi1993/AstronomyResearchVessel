package com.spacetraveler.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全景网格的**几何锁**：朝向、UV、绕序与规模。
 *
 * 这套纯函数决定"180° 会不会被当成 360° 铺满""左右是不是反的""从球里看是不是背面"。
 * 这些错误在截图里都像"内容不对"，没有几何断言就只能靠猜。
 *
 * 坐标约定（见 `PanoMesh.kt` 文件头）：经度 0 = 正前方（−Z），+90° = 右（+X），
 * −90° = 左（−X）；纬度 +90° = 天顶（+Y）。
 */
class PanoMeshTest {

    /** 4 纬度 × 8 经度的小网格：顶点数 = 5 × 9。 */
    private val latSteps = 4
    private val lonSteps = 8
    private val columnCount = lonSteps + 1

    private fun vertexAt(mesh: PanoMeshData, latIndex: Int, lonIndex: Int): Triple<Float, Float, Float> {
        val vertex = latIndex * columnCount + lonIndex
        return Triple(
            mesh.positionsXyz[vertex * 3],
            mesh.positionsXyz[vertex * 3 + 1],
            mesh.positionsXyz[vertex * 3 + 2],
        )
    }

    @Test
    fun `顶点数与三角形数符合行列数`() {
        val mesh = buildPanoMesh(180f, 10f, latSteps, lonSteps)
        assertEquals(5 * 9, mesh.vertexCount)
        assertEquals(latSteps * lonSteps * 2, mesh.triangleCount)
        assertEquals(mesh.vertexCount * 2, mesh.uv.size)
    }

    /** 360°：正前方（u=0.5, 赤道）落在 −Z；右 90° 落在 +X；接缝在背后。 */
    @Test
    fun `360 球面朝向`() {
        val mesh = buildPanoMesh(180f, 10f, latSteps, lonSteps)
        val front = vertexAt(mesh, latIndex = 2, lonIndex = 4)
        assertEquals(0f, front.first, 1e-4f)
        assertEquals(0f, front.second, 1e-4f)
        assertEquals(-10f, front.third, 1e-4f)

        val right = vertexAt(mesh, latIndex = 2, lonIndex = 6)
        assertEquals(10f, right.first, 1e-4f)
        assertEquals(0f, right.second, 1e-4f)
        assertEquals(0f, right.third, 1e-4f)

        val left = vertexAt(mesh, latIndex = 2, lonIndex = 2)
        assertEquals(-10f, left.first, 1e-4f)
        assertEquals(0f, left.third, 1e-4f)
    }

    /** 180°：整幅只覆盖 [-90°, +90°]，u=0 在左、u=1 在右、u=0.5 在正前方。 */
    @Test
    fun `180 半球只覆盖前半圈`() {
        val mesh = buildPanoMesh(90f, 10f, latSteps, lonSteps)
        val leftEdge = vertexAt(mesh, latIndex = 2, lonIndex = 0)
        assertEquals(-10f, leftEdge.first, 1e-4f)
        assertEquals(0f, leftEdge.third, 1e-4f)

        val rightEdge = vertexAt(mesh, latIndex = 2, lonIndex = lonSteps)
        assertEquals(10f, rightEdge.first, 1e-4f)

        val center = vertexAt(mesh, latIndex = 2, lonIndex = 4)
        assertEquals(0f, center.first, 1e-4f)
        assertEquals(-10f, center.third, 1e-4f)

        // 没有任何顶点跑到背后（+Z）：整个半球的 z 都 ≤ 0。
        for (index in 0 until mesh.vertexCount) {
            assertTrue(mesh.positionsXyz[index * 3 + 2] <= 1e-4f)
        }
    }

    @Test
    fun `半球和整球的视频纹理从脚底到天顶递增`() {
        for (halfLongitude in listOf(90f, 180f)) {
            val mesh = buildPanoMesh(halfLongitude, 10f, latSteps, lonSteps)
            for (row in 0..latSteps) {
                val column = lonSteps / 2
                val index = (row * columnCount + column) * 2
                val v = mesh.uv[index + 1]
                assertEquals(0.5f, mesh.uv[index], 1e-6f)
                assertEquals(1f - row.toFloat() / latSteps, v, 1e-6f)
                val y = vertexAt(mesh, row, column).second
                assertEquals(10f * kotlin.math.sin((v - 0.5) * Math.PI).toFloat(), y, 1e-4f)
            }
        }
    }

    /** 法线必须是单位向量且朝外；绕序必须"从球外看逆时针"（正面朝外 ⇒ 剔正面看内壁）。 */
    @Test
    fun `法线朝外且绕序正面朝外`() {
        val mesh = buildPanoMesh(180f, 10f, latSteps, lonSteps)
        for (index in 0 until mesh.vertexCount) {
            val nx = mesh.normalsXyz[index * 3]
            val ny = mesh.normalsXyz[index * 3 + 1]
            val nz = mesh.normalsXyz[index * 3 + 2]
            assertEquals(1f, kotlin.math.sqrt(nx * nx + ny * ny + nz * nz), 1e-4f)
            // 朝外：法线与半径同向
            val px = mesh.positionsXyz[index * 3]
            val py = mesh.positionsXyz[index * 3 + 1]
            val pz = mesh.positionsXyz[index * 3 + 2]
            assertTrue(nx * px + ny * py + nz * pz > 0f)
        }
        // 取第一组三角形，算三个顶点叉积，应与该处法线同向（正面朝外）。
        val ia = mesh.indices[0]
        val ib = mesh.indices[1]
        val ic = mesh.indices[2]
        val ax = mesh.positionsXyz[ia * 3]
        val ay = mesh.positionsXyz[ia * 3 + 1]
        val az = mesh.positionsXyz[ia * 3 + 2]
        val abx = mesh.positionsXyz[ib * 3] - ax
        val aby = mesh.positionsXyz[ib * 3 + 1] - ay
        val abz = mesh.positionsXyz[ib * 3 + 2] - az
        val acx = mesh.positionsXyz[ic * 3] - ax
        val acy = mesh.positionsXyz[ic * 3 + 1] - ay
        val acz = mesh.positionsXyz[ic * 3 + 2] - az
        val crossX = aby * acz - abz * acy
        val crossY = abz * acx - abx * acz
        val crossZ = abx * acy - aby * acx
        val normalX = mesh.normalsXyz[ia * 3]
        val normalY = mesh.normalsXyz[ia * 3 + 1]
        val normalZ = mesh.normalsXyz[ia * 3 + 2]
        assertTrue(crossX * normalX + crossY * normalY + crossZ * normalZ > 0f)
    }

    /** 索引全部落在顶点范围内。 */
    @Test
    fun `索引不越界`() {
        val mesh = buildPanoMesh(90f, 12f, 8, 16)
        assertTrue(mesh.indices.isNotEmpty())
        assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
    }

    /** 非法输入返回空网格（不让界面拿到半块几何去建资源）。 */
    @Test
    fun `非法参数返回空网格`() {
        assertEquals(0, buildPanoMesh(0f, 10f).vertexCount)
        assertEquals(0, buildPanoMesh(180f, 0f).vertexCount)
        assertEquals(0, buildPanoMesh(180f, -3f).vertexCount)
    }
}
