package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **全球壳**（S 层）网格的判据（BUG-0359 的结构锁）。
 *
 * 这一层存在的唯一理由是"代理淡出之后每个方向还有东西"。所以测试只锁三件
 * 会直接让画面破洞的性质：
 *
 * 1. **闭全球**：六个面各有 `2^level` 格、顶点都落在单位球上（没有缝、没有塌陷）；
 * 2. **外向绕向**：每个三角形的几何法线与质心方向同号（绕向反了 = 整颗球被背面剔除）；
 * 3. **同种子同色**：顶点色只由 `(高度场, 天体, 太阳方向)` 决定（换帧不闪）。
 *
 * 壳的**视觉保真**不在这里判：那要靠真机截图（本层是背景，近层出图时它被挡住）。
 */
class TerrainShellTest {

    private val earth =
        BodyScale(
            radiusM = 6_371_000.0,
            gravityG = 1.0,
            hasAtmosphere = true,
            seed = 0x1EAF_2026L,
        )

    private val sun = DoubleVec3(1.0, 0.0, 0.0)

    private fun field(amplitudeM: Double = 6_000.0) =
        TerrainHeightField(bodySeed = earth.seed, amplitudeM = amplitudeM)

    @Test
    fun `四个级别都给闭全球_顶点与三角形数按立方球公式`() {
        for (level in 2..4) {
            val mesh = TerrainShell.build(field(), earth, sun, level)
            val cells = 1 shl level
            assertEquals(
                "L$level 顶点数 = 6 面 × (格数+1)²",
                TerrainChunkKey.FACE_COUNT * (cells + 1) * (cells + 1),
                mesh.vertexCount,
            )
            assertEquals(
                "L$level 三角形数 = 6 面 × 2 × 格数²",
                TerrainChunkKey.FACE_COUNT * 2 * cells * cells,
                mesh.triangleCount,
            )
            assertEquals("级别必须回读", level, mesh.level)
        }
    }

    @Test
    fun `所有顶点都在单位球上`() {
        val mesh = TerrainShell.build(field(), earth, sun, TerrainShell.DEFAULT_LEVEL)
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * 3
            val length =
                sqrt(
                    mesh.positions[base] * mesh.positions[base] +
                        mesh.positions[base + 1] * mesh.positions[base + 1] +
                        mesh.positions[base + 2] * mesh.positions[base + 2],
                )
            // 单位球换成 float 后的相对误差只有几个 ulp；1e-5 已经远宽于实际
            assertEquals("顶点 $vertex 的单位长度", 1.0, length.toDouble(), 1e-5)
        }
    }

    @Test
    fun `每个三角形的绕向都朝外`() {
        val mesh = TerrainShell.build(field(), earth, sun, 3)
        fun px(index: Int) = mesh.positions[index * 3].toDouble()
        fun py(index: Int) = mesh.positions[index * 3 + 1].toDouble()
        fun pz(index: Int) = mesh.positions[index * 3 + 2].toDouble()

        var inward = 0
        for (triangle in 0 until mesh.triangleCount) {
            val ia = mesh.indices[triangle * 3]
            val ib = mesh.indices[triangle * 3 + 1]
            val ic = mesh.indices[triangle * 3 + 2]
            // 几何法线 = (b − a) × (c − a)
            val e1x = px(ib) - px(ia)
            val e1y = py(ib) - py(ia)
            val e1z = pz(ib) - pz(ia)
            val e2x = px(ic) - px(ia)
            val e2y = py(ic) - py(ia)
            val e2z = pz(ic) - pz(ia)
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            // 质心方向（单位球上即外法线方向）
            val centroidX = (px(ia) + px(ib) + px(ic)) / 3.0
            val centroidY = (py(ia) + py(ib) + py(ic)) / 3.0
            val centroidZ = (pz(ia) + pz(ib) + pz(ic)) / 3.0
            val dot = nx * centroidX + ny * centroidY + nz * centroidZ
            if (dot <= 0.0) inward++
        }
        assertEquals("朝内绕向的三角形数（反了就会把整颗球背面剔除）", 0, inward)
    }

    @Test
    fun `同种子同太阳给同一份顶点色_换帧不闪`() {
        val first = TerrainShell.build(field(), earth, sun, 3)
        val second = TerrainShell.build(field(), earth, sun, 3)
        assertTrue("顶点色必须逐位相同", first.colors.contentEquals(second.colors))
        assertTrue("顶点位置必须逐位相同", first.positions.contentEquals(second.positions))
    }

    @Test
    fun `壳半径比近层略小_避免同深度打架`() {
        assertTrue("壳必须内缩（z-fighting 的判据）", TerrainShell.RADIUS_SCALE < 1.0)
        // 内缩不能太大：0.1% 在地球上是 6.4 km，远小于任何地形起伏的量级
        assertTrue(TerrainShell.RADIUS_SCALE > 0.995)
        assertTrue(abs(TerrainShell.RADIUS_SCALE - 0.999) < 1e-9)
    }
}
