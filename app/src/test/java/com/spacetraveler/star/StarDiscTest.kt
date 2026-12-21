package com.spacetraveler.star

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 光球**圆盘网格**与**圆面贴图配方**的几何回归锁（纯 JVM，不需要 SDK）。
 *
 * 这两者一起替代了旧的 L6 二十面体光球（`StarSphere`）：
 * 圆盘负责"轮廓正圆、UV 不环绕"，贴图配方负责"每个纹素看到的是什么"。
 * 出错的表现都在真机窗外，空间层又截不到图（KB C20），所以钉在这里。
 */
class StarDiscTest {
    @Test fun `黑洞高精轮廓的边长误差在千像素半径下低于十分之一像素`() {
        val disc = StarDisc.build(256)
        assertEquals(257, disc.vertexCount)
        assertEquals(256, disc.triangleCount)
        assertEquals(1, disc.indices.last())
        assertTrue(1000.0 * (1.0 - kotlin.math.cos(Math.PI / disc.triangleCount)) < 0.1)
    }

    @Test
    fun `圆盘是 64 段三角扇 —— 顶点数 65、三角形数 64`() {
        val disc = StarDisc.build()
        assertEquals(StarDisc.VERTEX_COUNT, disc.vertexCount)
        assertEquals(65, disc.vertexCount)
        assertEquals(StarDisc.SEGMENTS, disc.triangleCount)
        assertEquals(64, disc.triangleCount)
        assertEquals("每个三角形 3 个索引", 64 * 3, disc.indices.size)
    }

    @Test
    fun `圆盘顶点都在半径 1 的圆上或圆心，法线都是 +Z`() {
        val disc = StarDisc.build()
        for (vertex in 0 until disc.vertexCount) {
            val x = disc.positions[vertex * 3]
            val y = disc.positions[vertex * 3 + 1]
            val z = disc.positions[vertex * 3 + 2]
            val radius = sqrt(x * x + y * y)
            assertTrue("第 $vertex 个顶点半径 $radius 既不是 0 也不是 1", radius < 1e-5f || abs(radius - 1f) < 1e-5f)
            assertEquals("圆盘必须落在 z = 0 平面", 0f, z, 0f)
            assertEquals(0f, disc.normals[vertex * 3], 0f)
            assertEquals(0f, disc.normals[vertex * 3 + 1], 0f)
            assertEquals("法线必须朝观察者（+Z）", 1f, disc.normals[vertex * 3 + 2], 0f)
        }
        // 圆心顶点是第 0 个，且在 uv 正中
        assertEquals(0.5f, disc.uvs[0], 0f)
        assertEquals(0.5f, disc.uvs[1], 0f)
    }

    @Test
    fun `圆盘的 UV 是位置的线性映射 —— 没有经线接缝`() {
        val disc = StarDisc.build()
        for (vertex in 0 until disc.vertexCount) {
            val x = disc.positions[vertex * 3]
            val y = disc.positions[vertex * 3 + 1]
            assertEquals("u 必须等于 x/2 + 1/2", x * 0.5f + 0.5f, disc.uvs[vertex * 2], 1e-6f)
            assertEquals("v 必须等于 y/2 + 1/2", y * 0.5f + 0.5f, disc.uvs[vertex * 2 + 1], 1e-6f)
            assertTrue("uv 必须落在 [0,1]²", disc.uvs[vertex * 2] in -1e-6f..1f + 1e-6f)
            assertTrue("uv 必须落在 [0,1]²", disc.uvs[vertex * 2 + 1] in -1e-6f..1f + 1e-6f)
        }
    }

    @Test
    fun `圆盘索引全部合法且三角形逆时针`() {
        val disc = StarDisc.build()
        disc.indices.forEach { index ->
            assertTrue("索引 $index 越界（顶点数 ${disc.vertexCount}）", index in 0 until disc.vertexCount)
        }
        // 每个三角形都含圆心（三角扇），且另外两个点在圆周上按角度递增
        for (triangle in 0 until disc.triangleCount) {
            val a = disc.indices[triangle * 3]
            val b = disc.indices[triangle * 3 + 1]
            val c = disc.indices[triangle * 3 + 2]
            assertEquals("三角扇的每个三角形都必须从圆心出发", 0, a)
            assertTrue("圆周顶点不能是圆心", b != 0 && c != 0)
            // 从 +Z 看逆时针：叉积 z 分量 > 0
            val ax = disc.positions[b * 3]
            val ay = disc.positions[b * 3 + 1]
            val bx = disc.positions[c * 3]
            val by = disc.positions[c * 3 + 1]
            assertTrue("第 $triangle 个三角形是顺时针（背面会被剔除）", ax * by - ay * bx > 0f)
        }
    }

    @Test
    fun `圆盘方向映射 —— 圆内给出单位向量、圆外返回 false`() {
        val out = DoubleArray(3)
        assertTrue(StarSurfaceDisc.directionAt(0.0, 0.0, out))
        assertEquals("圆心的 z 必须是 1（正对观察者）", 1.0, out[2], 1e-12)
        // 圆心附近与边缘附近都必须满足 x² + y² + z² = 1
        listOf(0.0 to 0.0, 0.5 to 0.0, 0.99 to 0.0, 0.36 to -0.48, -0.6 to 0.6).forEach { (x, y) ->
            assertTrue("($x, $y) 应在圆内", StarSurfaceDisc.directionAt(x, y, out))
            val norm = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
            assertEquals("($x, $y) 的方向必须是单位向量", 1.0, norm, 1e-12)
            assertTrue("z 必须非负（只看朝向观察者的半球）", out[2] >= 0.0)
        }
        assertFalse("圆外必须返回 false", StarSurfaceDisc.directionAt(1.01, 0.0, out))
        assertFalse("圆外必须返回 false", StarSurfaceDisc.directionAt(0.71, 0.71, out))
        assertFalse("NaN 必须返回 false（不能让贴图里出现 NaN 像素）", StarSurfaceDisc.directionAt(Double.NaN, 0.0, out))
    }

    @Test
    fun `圆外纹素取边缘方向 —— 双线性采样才不会吸到黑边`() {
        val out = DoubleArray(3)
        StarSurfaceDisc.edgeDirectionAt(2.0, 0.0, out)
        assertEquals(1.0, out[0], 1e-12)
        assertEquals(0.0, out[1], 1e-12)
        assertEquals("边缘方向必须落在可见半球的轮廓上（z = 0）", 0.0, out[2], 0.0)
        // 任意方向都要单位化
        StarSurfaceDisc.edgeDirectionAt(-1.2, 0.6, out)
        val norm = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
        assertEquals(1.0, norm, 1e-12)
        // 退化到原点时退回圆面中心，不得产生 NaN
        StarSurfaceDisc.edgeDirectionAt(0.0, 0.0, out)
        assertEquals(1.0, out[2], 1e-12)
    }

    @Test
    fun `纹素坐标映射 —— 行从上到下、列从左到右`() {
        val size = 1024
        // 第一行的中心在 v 的最上端（+1），最后一行在最下端（−1）
        assertTrue(StarSurfaceDisc.normalizedYOfRow(0, size) > 0.99)
        assertTrue(StarSurfaceDisc.normalizedYOfRow(size - 1, size) < -0.99)
        // 第 0 列在 −1 一侧，最后一列在 +1 一侧
        assertTrue(StarSurfaceDisc.normalizedXOfColumn(0, size) < -0.99)
        assertTrue(StarSurfaceDisc.normalizedXOfColumn(size - 1, size) > 0.99)
    }

    @Test
    fun `亮度字节编码是四舍五入而不是截断`() {
        assertEquals(0, StarSurfaceDisc.channelByte(-1f))
        assertEquals(0, StarSurfaceDisc.channelByte(0f))
        assertEquals(128, StarSurfaceDisc.channelByte(0.5f))
        assertEquals(255, StarSurfaceDisc.channelByte(1f))
        assertEquals(255, StarSurfaceDisc.channelByte(2f))
    }
}
