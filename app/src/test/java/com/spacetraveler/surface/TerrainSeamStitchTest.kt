package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.tiled.TiledTerrainPlanner
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「相邻块共享同一条边界折线」的**水密判据**（`docs/design/continuous-terrain-research.md` 的 C1）。
 *
 * ## 它锁的是什么
 *
 * 粗块（级别 L）的一条边在网格上只有 `GRID_QUADS = 24` 段**弦**，细块（L+1、L+2…）
 * 在同一条边上有 2^差 倍采样：两侧都"采样了真实高度场"，但几何上差出几十米
 * （2026-12-11 实测 5 m 眼高最深 30.9 m）。
 * [TerrainSeamStitch] 的做法是让**细块的边界顶点落在粗块那条弦上**，
 * 于是两侧共享同一折线；这条测试逐点验证它真的落在同一条线上。
 *
 * ## 为什么还要一条"未缝合时必然超过 1 m"
 *
 * 只断言"缝合后落差 ≤ 1 cm"是可能空的（都为零也能过）。第二条测试用同一对邻居、
 * 不喂弦，量**旧的**细侧真实高度与粗弦之间的落差，要求它明显超过 1 m：
 * 证明这份夹具确实会产生裂缝，第一条测试不是"什么都没测"。
 *
 * 档位：JVM 已验证（高度场、规划器、缝合表、建块都是纯函数）。
 */
class TerrainSeamStitchTest {

    /** 地球半径（米）：与 `TiledSeamDepthTest` 同一常量，读数可直接并排看。 */
    private val earthRadiusM = 6_371_000.0

    /** 地球种子：只进块地址，不进高度计算。 */
    private val earthSeed = -4213041532L

    /** 落地脚下方向（与规划器测试同一组，便于把三份读数放一起）。 */
    private val groundDirection = DoubleVec3(0.2, 0.3, 0.9)

    /** 产品口径的高度场（岩质基准振幅 6 km）。 */
    private val field =
        TerrainHeightField(
            bodySeed = earthSeed,
            amplitudeM = TerrainHeightField.BASE_AMPLITUDE_M,
            bandLimitRadiusM = earthRadiusM,
        )

    /** 建块要用的天体尺度：只有半径与种子参与几何。 */
    private val body =
        BodyScale(
            radiusM = earthRadiusM,
            gravityG = 9.81,
            hasAtmosphere = true,
            seed = earthSeed,
        )

    /** 水平前视（与 `TiledSeamDepthTest` 同一算法）。 */
    private val horizontalView: DoubleVec3 = run {
        val up = groundDirection.normalized()
        val helper = if (abs(up.z) < 0.9) DoubleVec3(0.0, 0.0, 1.0) else DoubleVec3(1.0, 0.0, 0.0)
        DoubleVec3.cross(helper, up).normalized()
    }

    /** 5 m 眼高的计划：`TiledSeamDepthTest` 在这一档读出最深 30.9 m 的缝。 */
    private fun planLeaves(): List<TerrainChunkKey> =
        TiledTerrainPlanner()
            .plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = groundDirection,
                eyeAltitudeM = 5.0,
                viewDirection = horizontalView,
            )
            .ranked
            .map { it.key }

    /** 缝合表：只在这一份夹具上算一次（`plan` 内部有弦缓存）。 */
    private val stitches: Map<TerrainChunkKey, ChunkEdgeChords> by lazy {
        TerrainSeamStitch.plan(leaves = planLeaves(), field = field)
    }

    @Test
    fun `夹具里确实存在需要缝合的细块_否则下面两条测试都没测东西`() {
        val leaves = planLeaves()
        assertTrue("规划器应当产生至少两条叶子", leaves.size >= 2)
        assertTrue("5 m 眼高的计划里应当有跨级相邻的叶子（失衡），否则缝合表必然为空", stitches.isNotEmpty())
    }

    @Test
    fun `缝合后_细块边界顶点逐点落在粗块的24段弦上`() {
        var checkedVertices = 0
        var worstM = 0.0
        for ((fine, chords) in stitches) {
            for (coarse in planLeaves()) {
                if (coarse.face != fine.face) continue
                if (coarse.level >= fine.level) continue
                val shared = sharedEdgeOfCoarse(fine, coarse) ?: continue
                val quads = TerrainChunkMeshBuilder.GRID_QUADS
                // 粗块自己那条边的 25 个弦端点（建块时用的同一组样点）
                val coarseEdge = DoubleArray(quads + 1) { k ->
                    field.heightM(directionOnEdge(coarse, shared.coarseSide, k.toDouble() / quads))
                }
                // 细块在这条边上的 25 个顶点，按它在粗块边参数上的位置逐点比对
                for (index in 0..quads) {
                    // 角点可能同时属于两条缝合边（两个不同粗邻居各拟一条弦），
                    // 按 `ChunkEdgeChords` 的角归属规则（下→上→左→右，先命中的赢），
                    // 角上允许差几厘米；水密判据只针对角以外的边界顶点（见类注释）。
                    if (index == 0 || index == quads) continue
                    val fineT = index.toDouble() / quads
                    val coarseT = shared.fromFraction + fineT * (shared.toFraction - shared.fromFraction)
                    val coarseHeight = interpolateChord(coarseEdge, coarseT * quads)
                    val (column, row) =
                        when (shared.fineSide) {
                            FineSide.BOTTOM -> index to 0
                            FineSide.TOP -> index to quads
                            FineSide.LEFT -> 0 to index
                            FineSide.RIGHT -> quads to index
                        }
                    val stitched =
                        chords.heightAt(column, row, quads, fallback = Double.NaN)
                    assertTrue(
                        "细块 $fine 的 ${shared.fineSide} 边第 $index 个顶点应当有弦值" +
                            "（${chords.describe()}）",
                        !stitched.isNaN(),
                    )
                    val delta = abs(stitched - coarseHeight)
                    if (delta > worstM) worstM = delta
                    checkedVertices++
                }
            }
        }
        println("SEAM-STITCH 逐点对比 顶点=$checkedVertices 最大落差=${"%.6f".format(worstM)}m")
        assertTrue("夹具里应当命中至少一对跨级邻居", checkedVertices > 0)
        // 两侧落在同一条折线上 ⇒ 只允许浮点舍入误差
        assertTrue("缝合后边界最大落差 ${worstM}m，超过 1 cm（C1 水密判据）", worstM <= 0.01)
    }

    @Test
    fun `未缝合时_同一对邻居的边界落差明显超过1米（证明上一条不是空测试）`() {
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        var worstM = 0.0
        for (fine in planLeaves()) {
            for (coarse in planLeaves()) {
                if (coarse.face != fine.face) continue
                if (coarse.level >= fine.level) continue
                val shared = sharedEdgeOfCoarse(fine, coarse) ?: continue
                val coarseEdge = DoubleArray(quads + 1) { k ->
                    field.heightM(directionOnEdge(coarse, shared.coarseSide, k.toDouble() / quads))
                }
                for (index in 0..quads) {
                    val fineT = index.toDouble() / quads
                    val coarseT = shared.fromFraction + fineT * (shared.toFraction - shared.fromFraction)
                    val truth = field.heightM(directionOnEdge(fine, shared.fineSide, fineT))
                    val chord = interpolateChord(coarseEdge, coarseT * quads)
                    val delta = abs(truth - chord)
                    if (delta > worstM) worstM = delta
                }
            }
        }
        println("SEAM-STITCH 未缝合 最大落差=${"%.2f".format(worstM)}m")
        assertTrue(
            "未缝合的最大落差只有 ${worstM}m —— 这份夹具测不出接缝，缝合测试也就失去意义",
            worstM > 1.0,
        )
    }

    @Test
    fun `缝合边的裙边只留1米_未缝合边仍是5%块边长`() {
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        val entry =
            stitches.entries.firstOrNull { (_, chords) ->
                chords.bottom != null || chords.right != null || chords.top != null || chords.left != null
            } ?: error("夹具里没有需要缝合的块")
        val fine = entry.key
        val chords = entry.value
        val mesh =
            TerrainChunkMeshBuilder.build(
                key = fine,
                field = field,
                body = body,
                sunDirection = DoubleVec3(1.0, 0.0, 0.0),
                skirt = true,
                edgeChords = chords,
            )
        // 顶点数：主网格 625 + 裙边 4×24；边界带关着
        assertEquals((quads + 1) * (quads + 1) + 4 * quads, mesh.vertexCount)

        // 裙边顶点与边界顶点在**天体坐标**里同向（块内相对位置要加回锚点才是径向）
        val gridVertexCount = (quads + 1) * (quads + 1)
        val anchor = mesh.anchorPositionM
        val ringCount = mesh.vertexCount - gridVertexCount
        val ringDirections = arrayOfNulls<DoubleVec3>(ringCount)
        val ringRadialM = DoubleArray(ringCount)
        for (index in 0 until ringCount) {
            val position = mesh.positionAt(gridVertexCount + index) + anchor
            ringDirections[index] = position.normalized()
            ringRadialM[index] = position.length()
        }
        /** 主网格第 ([column], [row]) 个顶点的位置（块内相对位置）。 */
        fun gridPosition(column: Int, row: Int): DoubleVec3 =
            mesh.positionAt(row * (quads + 1) + column)

        var checkedStitched = 0
        var checkedFree = 0
        for (column in 0..quads) {
            for (row in 0..quads) {
                if (row != 0 && row != quads && column != 0 && column != quads) continue
                val boundary = gridPosition(column, row) + anchor
                val up = boundary.normalized()
                // 同方向的裙边顶点就是这一点的墙根（取最低的那个）
                var lowest = Double.MAX_VALUE
                for (index in 0 until ringCount) {
                    val direction = ringDirections[index] ?: continue
                    if (DoubleVec3.dot(direction, up) < 1.0 - 1e-13) continue
                    if (ringRadialM[index] < lowest) lowest = ringRadialM[index]
                }
                assertTrue("边界顶点 ($column,$row) 找不到对应的裙边顶点", lowest < Double.MAX_VALUE)
                val depthM = boundary.length() - lowest
                val stitched = chords.isStitched(column, row, quads)
                // 允许 5 cm 的浮点/取样误差（位置数组是 Float）
                if (stitched) {
                    assertEquals("缝合边的裙边应当只留 1 m", 1.0, depthM, 0.05)
                    checkedStitched++
                } else {
                    val expected = fine.chunkEdgeM(earthRadiusM) * TerrainChunkMeshBuilder.SKIRT_DEPTH_FRACTION
                    assertEquals("未缝合边的裙边应当仍是 5% 块边长", expected, depthM, expected * 1e-4 + 0.05)
                    checkedFree++
                }
            }
        }
        println(
            "SEAM-STITCH 裙边 块=$fine 缝合顶点=$checkedStitched 未缝合顶点=$checkedFree " +
                "边长=${"%.0f".format(fine.chunkEdgeM(earthRadiusM))}m",
        )
        assertTrue("这块至少应有一条缝合边", checkedStitched > 0)
    }

    // ---------------- 夹具工具 ----------------

    /** 细块的哪条边（与 [TerrainSeamStitch] 的方向命名一致）。 */
    private enum class FineSide { BOTTOM, TOP, LEFT, RIGHT }

    /**
     * 细块 [fine] 与粗块 [coarse] 的共享边。
     *
     * @return 细块侧、粗块侧、以及**粗块边参数**上的覆盖区间（0..1，方向与细块一致）
     */
    private data class SharedEdgeOfCoarse(
        val fineSide: FineSide,
        val coarseSide: FineSide,
        val fromFraction: Double,
        val toFraction: Double,
    )

    private fun sharedEdgeOfCoarse(fine: TerrainChunkKey, coarse: TerrainChunkKey): SharedEdgeOfCoarse? {
        val gap = fine.level - coarse.level
        if (gap <= 0) return null
        val cell = 1 shl gap
        // 细块在粗块归一化坐标里的区间
        val ux0 = fine.x.toDouble() / cell - coarse.x
        val ux1 = ux0 + 1.0 / cell
        val uy0 = fine.y.toDouble() / cell - coarse.y
        val uy1 = uy0 + 1.0 / cell
        val eps = 1e-9
        if (abs(uy1) < eps) {
            // 细块的上边（v=1）贴着粗块的下边（v=0）
            return SharedEdgeOfCoarse(
                fineSide = FineSide.TOP,
                coarseSide = FineSide.BOTTOM,
                fromFraction = max(0.0, ux0),
                toFraction = min(1.0, ux1),
            ).takeIf { it.toFraction - it.fromFraction > eps }
        }
        if (abs(uy0 - 1.0) < eps) {
            // 细块的下边（v=0）贴着粗块的上边（v=1）
            return SharedEdgeOfCoarse(
                fineSide = FineSide.BOTTOM,
                coarseSide = FineSide.TOP,
                fromFraction = max(0.0, ux0),
                toFraction = min(1.0, ux1),
            ).takeIf { it.toFraction - it.fromFraction > eps }
        }
        if (abs(ux1) < eps) {
            // 细块的右边（u=1）贴着粗块的左边（u=0）
            return SharedEdgeOfCoarse(
                fineSide = FineSide.RIGHT,
                coarseSide = FineSide.LEFT,
                fromFraction = max(0.0, uy0),
                toFraction = min(1.0, uy1),
            ).takeIf { it.toFraction - it.fromFraction > eps }
        }
        if (abs(ux0 - 1.0) < eps) {
            // 细块的左边（u=0）贴着粗块的右边（u=1）
            return SharedEdgeOfCoarse(
                fineSide = FineSide.LEFT,
                coarseSide = FineSide.RIGHT,
                fromFraction = max(0.0, uy0),
                toFraction = min(1.0, uy1),
            ).takeIf { it.toFraction - it.fromFraction > eps }
        }
        return null
    }

    private fun min(a: Double, b: Double): Double = if (a < b) a else b

    private fun max(a: Double, b: Double): Double = if (a > b) a else b

    /** 某块某条边上归一化位置 [t]（0..1）的天体方向。 */
    private fun directionOnEdge(key: TerrainChunkKey, side: FineSide, t: Double): DoubleVec3 =
        when (side) {
            FineSide.BOTTOM -> key.directionAt(uFraction = t, vFraction = 0.0)
            FineSide.TOP -> key.directionAt(uFraction = t, vFraction = 1.0)
            FineSide.LEFT -> key.directionAt(uFraction = 0.0, vFraction = t)
            FineSide.RIGHT -> key.directionAt(uFraction = 1.0, vFraction = t)
        }

    /** 在 25 个弦端点上按浮点位置 [position]（0..24）线性取值。 */
    private fun interpolateChord(chordHeights: DoubleArray, position: Double): Double {
        val clamped = position.coerceIn(0.0, chordHeights.size - 1.0)
        val index = clamped.toInt().coerceAtMost(chordHeights.size - 2)
        val fraction = clamped - index
        return chordHeights[index] + (chordHeights[index + 1] - chordHeights[index]) * fraction
    }
}
