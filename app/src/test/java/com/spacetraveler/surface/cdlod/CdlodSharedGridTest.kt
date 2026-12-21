package com.spacetraveler.surface.cdlod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 共享网格与 morph 投影的纯函数测试。
 *
 * 锁的核心不变量：CDLOD 的"8 三角 → 2 三角退化"——当 morphK = 1 时，9×9 网格的
 * 所有顶点都落在 5×5 的偶顶点网格上（奇顶点 = 其偶顶点映射位置），因此细级节点
 * 与粗级节点**共享同一条边界**，这就是"无 T 缝"的几何来源。
 */
class CdlodSharedGridTest {

    private val radiusM = 6_371_000.0

    @Test
    fun `grid has the documented counts`() {
        assertEquals(9, CdlodSharedGrid.RESOLUTION)
        assertEquals(8, CdlodSharedGrid.QUADS)
        assertEquals(81, CdlodSharedGrid.VERTEX_COUNT)
        assertEquals(128, CdlodSharedGrid.TRIANGLE_COUNT)
    }

    @Test
    fun `uv encoding covers the unit square`() {
        assertEquals(0.0 to 0.0, CdlodSharedGrid.uvOf(0, 0))
        assertEquals(1.0 to 1.0, CdlodSharedGrid.uvOf(8, 8))
        assertEquals(0.5 to 0.5, CdlodSharedGrid.uvOf(4, 4))
    }

    @Test
    fun `even index mapping degenerates odd vertices toward even corners`() {
        // 奇顶点（i 或 j 奇）向所在 2×2 四边形的左上偶顶点弯曲
        assertEquals(0 to 0, CdlodSharedGrid.evenIndexOf(1, 0))
        assertEquals(0 to 0, CdlodSharedGrid.evenIndexOf(0, 1))
        assertEquals(0 to 0, CdlodSharedGrid.evenIndexOf(1, 1))
        assertEquals(2 to 2, CdlodSharedGrid.evenIndexOf(2, 3))
        assertEquals(6 to 8, CdlodSharedGrid.evenIndexOf(7, 8))
        assertEquals(6 to 6, CdlodSharedGrid.evenIndexOf(7, 7))
        // 偶顶点映射到自己
        assertEquals(2 to 2, CdlodSharedGrid.evenIndexOf(2, 2))
        assertEquals(8 to 8, CdlodSharedGrid.evenIndexOf(8, 8))
        assertEquals(0 to 0, CdlodSharedGrid.evenIndexOf(0, 0))
    }

    @Test
    fun `odd vertex predicate matches mapping`() {
        for (j in 0 until CdlodSharedGrid.RESOLUTION) {
            for (i in 0 until CdlodSharedGrid.RESOLUTION) {
                val odd = CdlodSharedGrid.isOddVertex(i, j)
                val (ei, ej) = CdlodSharedGrid.evenIndexOf(i, j)
                assertEquals("偶顶点映射后必须都是偶数 (i=$i,j=$j)", 0, ei and 1)
                assertEquals("偶顶点映射后必须都是偶数 (i=$i,j=$j)", 0, ej and 1)
                if (!odd) {
                    assertEquals("偶顶点映射到自身 (i=$i,j=$j)", i, ei)
                    assertEquals("偶顶点映射到自身 (i=$i,j=$j)", j, ej)
                }
            }
        }
    }

    @Test
    fun `positions and indices are well formed`() {
        val positions = CdlodSharedGrid.positions()
        assertEquals(81 * 3, positions.size)

        // position 反推 (u,v)：x = u − 0.5, z = v − 0.5
        for (j in 0 until CdlodSharedGrid.RESOLUTION) {
            for (i in 0 until CdlodSharedGrid.RESOLUTION) {
                val base = (j * CdlodSharedGrid.RESOLUTION + i) * 3
                val u = positions[base] + 0.5f
                val v = positions[base + 2] + 0.5f
                assertEquals("u 反算 (i=$i)", i / 8f, u, 1e-6f)
                assertEquals("v 反算 (j=$j)", j / 8f, v, 1e-6f)
                assertEquals("y 恒 0 (i=$i,j=$j)", 0f, positions[base + 1], 0f)
            }
        }

        val indices = CdlodSharedGrid.indices()
        assertEquals(128 * 3, indices.size)
        for (idx in indices) {
            assertTrue("索引必须在顶点范围内，得 $idx", idx in 0 until 81)
        }
        // 无退化三角形：每个三角形三个顶点互异
        for (t in 0 until CdlodSharedGrid.TRIANGLE_COUNT) {
            val a = indices[t * 3]
            val b = indices[t * 3 + 1]
            val c = indices[t * 3 + 2]
            assertTrue("三角形退化 (t=$t)", a != b && b != c && a != c)
        }
    }

    @Test
    fun `morph at k equals 1 collapses the grid onto the even lattice`() {
        // 用一个节点覆盖整个 face 0（u,v ∈ [−1,1]²），高度取 0（球面）聚焦 morph 几何。
        val face = 0
        val finePositions = HashMap<Pair<Int, Int>, com.spacetraveler.math.DoubleVec3>()
        for (j in 0 until CdlodSharedGrid.RESOLUTION) {
            for (i in 0 until CdlodSharedGrid.RESOLUTION) {
                val (u01, v01) = CdlodSharedGrid.uvOf(i, j)
                val u = u01 * 2.0 - 1.0
                val v = v01 * 2.0 - 1.0
                finePositions[i to j] = CdlodVertexProject.spherePosition(face, u, v, radiusM, 0.0)
            }
        }

        // morphK=1：每个顶点落到它的偶顶点映射位置
        for (j in 0 until CdlodSharedGrid.RESOLUTION) {
            for (i in 0 until CdlodSharedGrid.RESOLUTION) {
                val fine = finePositions[i to j]!!
                val (ei, ej) = CdlodSharedGrid.evenIndexOf(i, j)
                val even = finePositions[ei to ej]!!
                val morphed = CdlodVertexProject.morphedPosition(fine, even, 1.0)
                assertEquals(
                    "morphK=1 时顶点应完全落在偶顶点上 (i=$i,j=$j)",
                    0.0,
                    morphed.distanceTo(even),
                    1e-9,
                )
            }
        }

        // morphK=0：顶点位置不动（细级原位置）
        for (j in 0 until CdlodSharedGrid.RESOLUTION) {
            for (i in 0 until CdlodSharedGrid.RESOLUTION) {
                val fine = finePositions[i to j]!!
                val (ei, ej) = CdlodSharedGrid.evenIndexOf(i, j)
                val even = finePositions[ei to ej]!!
                val morphed = CdlodVertexProject.morphedPosition(fine, even, 0.0)
                assertEquals(0.0, morphed.distanceTo(fine), 1e-9)
            }
        }

        // 偶顶点在 morph 全程恒等（evenPos == finePos）
        for (j in 0 until CdlodSharedGrid.RESOLUTION step 2) {
            for (i in 0 until CdlodSharedGrid.RESOLUTION step 2) {
                val fine = finePositions[i to j]!!
                val (ei, ej) = CdlodSharedGrid.evenIndexOf(i, j)
                val even = finePositions[ei to ej]!!
                assertEquals("偶顶点映射到自身 (i=$i,j=$j)", 0.0, fine.distanceTo(even), 1e-9)
            }
        }
    }

    @Test
    fun `face direction round trips with chunk key inverse`() {
        // 球面投影用的 faceDirection 必须与 TerrainChunkKey.containing 严格互逆（同一方向 → 同一块）
        val seed = 42L
        for (face in 0 until 6) {
            val dir = CdlodVertexProject.faceDirection(face, 0.3, -0.7)
            val key = com.spacetraveler.surface.TerrainChunkKey.containing(seed, dir, level = 5)
            assertEquals("面编号应还原 (face=$face)", face, key.face)
        }
    }
}
