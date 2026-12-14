package com.spacetraveler.surface.cdlod

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CDLOD 单一树 runner 纯逻辑的测试（R1-D）。
 *
 * 锁的核心不变量：
 * 1. **确定性**：同输入两次实例列表一致；
 * 2. **远/近数量**：1 AU 处只留 5 个可见根实例（背对面被地平线剔除），贴地时脚下到最细级别；
 * 3. **`u0/step` 位对位精确**：2 的幂倒数在 Float32 里精确表示；
 * 4. **相邻块边界位对位一致**：粗块右边界 == 细块(2x+1)右边界、粗块左边界 == 细块(2x)左边界
 *    —— 这是 §3.3「无裂缝」的数学来源；
 * 5. **中心位置**：`centerBodyM == centerDir × R`（球面中心）；
 * 6. **customData 打包顺序**：与 `cdlodVertex.glsl` 形参 / USDA `InstanceData0..6` 对齐。
 */
class CdlodInstanceStreamerTest {

    private val radiusM = 6_371_000.0 // 地球半径
    private val seed = 123_456_789L

    private fun streamer(
        cameraBodyM: DoubleVec3,
        maxLevel: Int = CdlodNodeSelector.DEFAULT_MAX_LEVEL,
    ) = CdlodInstanceStreamer(seed, radiusM, maxLevel)

    @Test
    fun `frame instances is deterministic`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val first = streamer(camera, maxLevel = 12).frameInstances(camera)
        val second = streamer(camera, maxLevel = 12).frameInstances(camera)
        assertEquals(first, second)
    }

    @Test
    fun `far camera yields only visible root instances`() {
        // 1 AU 处地平线角趋近 90°，背对相机的那一面（face 5）整块在地平线之下被剔除。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 1.5e11)
        val instances = streamer(camera).frameInstances(camera)
        assertEquals(5, instances.size)
        assertTrue(instances.all { it.key.level == 0 })
        assertTrue(instances.none { it.key.face == 5 })
    }

    @Test
    fun `foot of a near-surface camera reaches max level`() {
        // 相机在 +Z 方向上离地 10 m：face 4（+Z 面）应一路细分到 maxLevel
        val maxLevel = 18
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val instances = streamer(camera, maxLevel).frameInstances(camera)
        val footLeaves = instances.filter { it.key.level == maxLevel && it.key.face == 4 }
        assertTrue("脚下方向（face 4）应有最细叶子", footLeaves.isNotEmpty())
    }

    @Test
    fun `u0 v0 and step encode the node face interval exactly`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val instances = streamer(camera, maxLevel = 10).frameInstances(camera)
        assertTrue("贴地应产生若干实例", instances.isNotEmpty())
        for (desc in instances) {
            val gridSize = desc.key.gridSize.toFloat()
            val expectedU0 = desc.key.x * 2.0f / gridSize - 1.0f
            val expectedV0 = desc.key.y * 2.0f / gridSize - 1.0f
            val expectedStep = 2.0f / gridSize / CdlodSharedGrid.QUADS.toFloat()
            // 位对位：2 的幂倒数在 Float32 里精确，任何 1 ulp 差都会破坏边界一致性
            assertEquals("u0 位对位 (${desc.key.path()})", expectedU0.toRawBits(), desc.u0.toRawBits())
            assertEquals("v0 位对位 (${desc.key.path()})", expectedV0.toRawBits(), desc.v0.toRawBits())
            assertEquals("step 位对位 (${desc.key.path()})", expectedStep.toRawBits(), desc.step.toRawBits())
        }
    }

    @Test
    fun `coarse-fine boundary u is bit-identical`() {
        // 无裂缝的核心：同一物理边界，粗级（u0+8·step）与细级（邻块 u0）逐位相同。
        for (level in 0 until 12) {
            for (x in 0 until (1 shl level)) {
                val coarse = TerrainChunkKey(seed, face = 0, level = level, x = x, y = 0)
                val fineRight = TerrainChunkKey(seed, face = 0, level = level + 1, x = 2 * x + 1, y = 0)
                val fineLeft = TerrainChunkKey(seed, face = 0, level = level + 1, x = 2 * x, y = 0)
                // 左边界：粗块 u0 == 细块(2x) u0
                assertEquals(
                    "左边界位对位 (level=$level,x=$x)",
                    u0Of(coarse).toRawBits(),
                    u0Of(fineLeft).toRawBits(),
                )
                // 右边界：粗块 u0+8·step == 细块(2x+1) u0+8·step
                assertEquals(
                    "右边界位对位 (level=$level,x=$x)",
                    rightBoundaryU(coarse).toRawBits(),
                    rightBoundaryU(fineRight).toRawBits(),
                )
            }
        }
    }

    @Test
    fun `center body position is the spherical node center`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val instances = streamer(camera, maxLevel = 8).frameInstances(camera)
        for (desc in instances) {
            val expected = desc.key.centerDirection() * radiusM
            assertEquals("中心位置 (${desc.key.path()})", 0.0, expected.distanceTo(desc.centerBodyM), 1e-6)
        }
    }

    @Test
    fun `custom data packs thirteen floats in the documented order`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val desc = streamer(camera, maxLevel = 8).frameInstances(camera).first()
        val data = desc.customData()
        assertEquals(CdlodInstanceDesc.CUSTOM_DATA_COUNT, data.size)
        assertEquals(desc.face, data[CdlodInstanceDesc.INDEX_FACE])
        assertEquals(desc.u0, data[CdlodInstanceDesc.INDEX_U0])
        assertEquals(desc.v0, data[CdlodInstanceDesc.INDEX_V0])
        assertEquals(desc.step, data[CdlodInstanceDesc.INDEX_STEP])
        assertEquals(desc.lodStartM, data[CdlodInstanceDesc.INDEX_LOD_START])
        assertEquals(desc.lodEndM, data[CdlodInstanceDesc.INDEX_LOD_END])
        assertEquals(desc.maxBand, data[CdlodInstanceDesc.INDEX_MAX_BAND])
        // 片元微法线绝对格号（ADR-0034）：fineBase 是精确整数、fineFraction ∈ [0,1)。
        assertEquals(desc.fineBase.x.toFloat(), data[CdlodInstanceDesc.INDEX_FINE_BASE_X])
        assertEquals(desc.fineBase.y.toFloat(), data[CdlodInstanceDesc.INDEX_FINE_BASE_Y])
        assertEquals(desc.fineBase.z.toFloat(), data[CdlodInstanceDesc.INDEX_FINE_BASE_Z])
        assertEquals(desc.fineFraction.x.toFloat(), data[CdlodInstanceDesc.INDEX_FINE_FRACTION_X])
        assertEquals(desc.fineFraction.y.toFloat(), data[CdlodInstanceDesc.INDEX_FINE_FRACTION_Y])
        assertEquals(desc.fineFraction.z.toFloat(), data[CdlodInstanceDesc.INDEX_FINE_FRACTION_Z])
        // fineBase 必须是 float32 可精确表示的整数（≤ 2^24），否则片元 ivec3 还原会错格。
        assertTrue("fineBase 各分量必须是精确整数", desc.fineBase.x == Math.floor(desc.fineBase.x))
        assertTrue("fineBase 各分量必须是精确整数", desc.fineBase.y == Math.floor(desc.fineBase.y))
        assertTrue("fineBase 各分量必须是精确整数", desc.fineBase.z == Math.floor(desc.fineBase.z))
    }

    @Test
    fun `maxBand slot is deprecated and always zero`() {
        // customData[6] 是废弃槽位：频带改由 GLSL 逐顶点距离 cdMaxBand(dist) 决定，
        // 此槽保留只为维持 USDA InstanceData7..12 端口顺序，恒 0。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val instances = streamer(camera, maxLevel = 12).frameInstances(camera)
        for (desc in instances) {
            assertEquals("maxBand 槽位恒 0 (${desc.key.path()})", 0.0f, desc.maxBand)
        }
    }

    @Test
    fun `morph range is packed from chunk edge and lod scale`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val desc = streamer(camera, maxLevel = 8).frameInstances(camera).first()
        val levelSize = desc.key.chunkEdgeM(radiusM)
        val range = CdlodMorph.morphRange(levelSize, CdlodNodeSelector.LOD_DIST_SCALE)
        assertEquals(range.lodStartM.toFloat(), desc.lodStartM)
        assertEquals(range.lodEndM.toFloat(), desc.lodEndM)
        // lodEnd 恒大于 lodStart（morph 区间非退化）
        assertTrue("lodEnd > lodStart", desc.lodEndM > desc.lodStartM)
    }

    // ---- 辅助（与 CdlodInstanceStreamer 的公式同源，只测数学性质）----

    /** 块左下角面内 u（与 describe 同一公式：x·2/2^level − 1）。 */
    private fun u0Of(node: TerrainChunkKey): Float {
        val gridSize = node.gridSize.toFloat()
        return node.x * 2.0f / gridSize - 1.0f
    }

    /** 块右边界 u（顶点 i=8）：u0 + 8·step。 */
    private fun rightBoundaryU(node: TerrainChunkKey): Float {
        val gridSize = node.gridSize.toFloat()
        val step = 2.0f / gridSize / CdlodSharedGrid.QUADS.toFloat()
        return u0Of(node) + CdlodSharedGrid.QUADS.toFloat() * step
    }
}
