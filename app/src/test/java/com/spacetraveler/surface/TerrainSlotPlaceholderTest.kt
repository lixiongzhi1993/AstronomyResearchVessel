package com.spacetraveler.surface

import com.spacetraveler.surface.TerrainChunkMeshBuilder.VertexColorRole
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt

/**
 * [TerrainSlotPlaceholder] 的契约锁：占位网格必须与真实块**同形**。
 *
 * 为什么这条要锁住：槽位池先用占位网格建 `MeshResource`，之后用 `replaceWithMeshModel`
 * 换成真实块。两者顶点数一旦不一致，第一次换块会变成一次隐式重建（尺寸变化），
 * 预热的收益当场消失 —— 而且现象只是"落地时又卡一下"，很难联想到是这里。
 */
class TerrainSlotPlaceholderTest {

    /** 真实块的顶点预算：`(quads+1)²` 个网格顶点 + 四条边的裙边（每边 `quads` 个）。 */
    private val expectedVertexCount: Int =
        (TerrainChunkMeshBuilder.GRID_QUADS + 1) * (TerrainChunkMeshBuilder.GRID_QUADS + 1) +
            4 * TerrainChunkMeshBuilder.GRID_QUADS

    @Test
    fun `占位网格与真实块顶点数一致`() {
        val chunk = TerrainSlotPlaceholder.chunk(VertexColorRole.PURE_ALBEDO)
        assertEquals(expectedVertexCount, chunk.vertexCount)
        assertEquals(4 * TerrainChunkMeshBuilder.GRID_QUADS, chunk.skirtVertexCount)
    }

    @Test
    fun `占位网格索引数与主网格加裙边一致`() {
        val chunk = TerrainSlotPlaceholder.chunk(VertexColorRole.PURE_ALBEDO)
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        val gridTriangles = 2 * quads * quads
        val skirtTriangles = 2 * 4 * quads
        assertEquals((gridTriangles + skirtTriangles) * 3, chunk.indices.size)
    }

    @Test
    fun `两种顶点色角色形状相同`() {
        val pure = TerrainSlotPlaceholder.chunk(VertexColorRole.PURE_ALBEDO)
        val lit = TerrainSlotPlaceholder.chunk(VertexColorRole.LIT_SURFACE)
        assertEquals(pure.vertexCount, lit.vertexCount)
        assertEquals(pure.indices.size, lit.indices.size)
    }

    @Test
    fun `占位块锚点落在平均球面上（零起伏）`() {
        val chunk = TerrainSlotPlaceholder.chunk(VertexColorRole.PURE_ALBEDO)
        val anchor = chunk.anchorPositionM
        val radius = sqrt(anchor.x * anchor.x + anchor.y * anchor.y + anchor.z * anchor.z)
        // 锚点 = 方向 × (半径 + 块中心地势高)；零起伏 ⇒ 地势高恒 0 ⇒ 半径逐位对得上
        assertEquals(TerrainSlotPlaceholder.PLACEHOLDER_RADIUS_M, radius, 1.0)
    }
}
