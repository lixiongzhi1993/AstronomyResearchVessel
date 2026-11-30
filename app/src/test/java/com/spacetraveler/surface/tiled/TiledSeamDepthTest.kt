package com.spacetraveler.surface.tiled

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainChunkMeshBuilder
import com.spacetraveler.surface.TerrainHeightField
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 不同级相邻的 **T 形接缝深度**：把「裙边盖得住吗」从一句先验变成一条可断言的数。
 *
 * ## 为什么需要这条测试
 *
 * `tiled-terrain-path.md` §4.4 要求相邻叶子级别差 ≤ 1，`T3-TILED` 却读出 `失衡=46`：
 * 64 个槽位在贪心细化阶段就花光，平衡阶段拆不动粗块（每拆一块净增 3 块）。
 * 也就是说**产品路径上存在级别差 ≥ 2 的相邻块**，靠每块的裙边（`0.05 × 块边长`）遮缝。
 *
 * "裙边能盖住"以前只是一句先验。这里把它算出来：
 *
 * 1. 粗块的边界在网格上是 24 段**弦**（`GRID_QUADS`），弦与真实高度场的偏差就是裂缝深度；
 * 2. 细块那一侧贴得比弦紧得多（细节尺度小两个级别），所以用**真实高度场**当细侧，是保守估计；
 * 3. 缝在竖直方向被裙边盖住的条件：`裂缝深度 ≤ min(细块裙边深, 粗块裙边深)`，
 *    取细块的（更浅的那个）作判据 —— 细块更高时靠它自己的裙边往下兜，粗块更高时靠粗块的。
 *
 * 判据与实现都用 `TerrainChunkKey.directionAt` 的**同一组归一化坐标**取样：
 * 相邻块给同一 `(u, v)` 必得同一方向 ⇒ 这一条同时验证了"同级边界天然重合"的前提。
 *
 * 档位：JVM 已验证（高度场与规划器都是纯函数，不依赖模拟器）。
 */
class TiledSeamDepthTest {

    /** 地球半径（米）：与规划器测试同一常量，口径一致才可互相引用读数。 */
    private val earthRadiusM = 6_371_000.0

    /** 地球种子：只进块地址，不进高度计算（高度是方向的纯函数）。 */
    private val earthSeed = -4213041532L

    /** 落地脚下方向（与规划器测试同一条，便于把两边的读数放在一起看）。 */
    private val groundDirection = DoubleVec3(0.2, 0.3, 0.9)

    /**
     * 真实高度场：取**岩质天体基准振幅 6 km**（`TerrainHeightField.BASE_AMPLITUDE_M`）。
     *
     * 不用更大值：这颗天体的振幅上界是 `0.004 R` = 25.5 km，但产品口径就是 6 km，
     * 拿 25 km 量裂缝会得到一个"更安全"的假数（坡更陡、弦更偏），与画面对不上。
     */
    private val field =
        TerrainHeightField(
            bodySeed = earthSeed,
            amplitudeM = TerrainHeightField.BASE_AMPLITUDE_M,
            bandLimitRadiusM = earthRadiusM,
        )

    /** 水平前视方向（与脚下方向正交）：出舱平视是这个姿态，`T3-TILED` 的 46 对失衡也在这里读出。 */
    private val horizontalView: DoubleVec3 = run {
        val up = groundDirection.normalized()
        // 任取一个与 up 不平行的方向做叉积，得到切平面里的"东"
        val helper = if (abs(up.z) < 0.9) DoubleVec3(0.0, 0.0, 1.0) else DoubleVec3(1.0, 0.0, 0.0)
        DoubleVec3.cross(helper, up).normalized()
    }

    @Test
    fun `贴地1点6米平视_不同级邻居的裂缝深度都不超过裙边`() {
        // 1.6 m 是出舱眼高的实测值（`2026-11-28-p3-slots-and-frame-readout.md` §2.4）
        assertSeamsCovered(eyeAltitudeM = 1.6, viewDirection = horizontalView, label = "1.6m 平视")
    }

    @Test
    fun `贴地5米平视_不同级邻居的裂缝深度都不超过裙边`() {
        // 5 m 是设计文档与规划器测试的标称眼高
        assertSeamsCovered(eyeAltitudeM = 5.0, viewDirection = horizontalView, label = "5m 平视")
    }

    @Test
    fun `贴地5米俯视_不同级邻居的裂缝深度都不超过裙边`() {
        // 俯视是"低头看脚下"的极端姿态：种子块最粗、近处最细，级别差最大
        assertSeamsCovered(eyeAltitudeM = 5.0, viewDirection = -groundDirection.normalized(), label = "5m 俯视")
    }

    @Test
    fun `300米巡航_不同级邻居的裂缝深度都不超过裙边`() {
        // 高空巡航：槽位压力更大（块更大、覆盖更远），是失衡对数最容易失控的一档
        assertSeamsCovered(eyeAltitudeM = 300.0, viewDirection = horizontalView, label = "300m 平视")
    }

    // ---------------- 判据实现 ----------------

    /** 一对接缝的测量结果（米）。 */
    private data class SeamSample(
        val levelGap: Int,
        val crackM: Double,
        val skirtM: Double,
        val higherSide: String,
    ) {
        /** 余量 = 裙边深 / 裂缝深（≥ 1 才算盖住；裙边越深越安全）。 */
        val margin: Double get() = if (crackM <= 1e-9) Double.POSITIVE_INFINITY else skirtM / crackM
    }

    private fun assertSeamsCovered(eyeAltitudeM: Double, viewDirection: DoubleVec3, label: String) {
        val plan =
            TiledTerrainPlanner().plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = groundDirection,
                eyeAltitudeM = eyeAltitudeM,
                viewDirection = viewDirection,
            )
        val leaves = plan.ranked.map { it.key }
        val samples = ArrayList<SeamSample>()
        for (i in leaves.indices) {
            for (j in i + 1 until leaves.size) {
                val a = leaves[i]
                val b = leaves[j]
                if (a.face != b.face) continue
                if (a.level == b.level) continue
                val fine = if (a.level > b.level) a else b
                val coarse = if (a.level > b.level) b else a
                val gap = fine.level - coarse.level
                val edges = sharedEdges(fine, coarse)
                for (edge in edges) {
                    val sample = measureCrack(fine, coarse, edge) ?: continue
                    samples += sample.copy(levelGap = gap)
                }
            }
        }
        val byGap = samples.groupBy { it.levelGap }.toSortedMap()
        println(
            "SEAM $label 叶=${plan.leafCount} 读数[${plan.describe()}] " +
                "接缝=${samples.size} 分档=" +
                byGap.entries.joinToString { (gap, list) ->
                    "差$gap(${list.size}条/最深${fmtM(list.maxOf { it.crackM })})"
                },
        )
        assertTrue("$label：规划器应当至少产生一条不同级接缝（否则这条测试什么都没测）", samples.isNotEmpty())

        val uncovered = samples.filter { it.crackM > it.skirtM }
        for (s in samples.sortedByDescending { it.crackM }.take(5)) {
            println(
                "SEAM $label 最深 差${s.levelGap} 裂缝=${fmtM(s.crackM)} 裙边=${fmtM(s.skirtM)} " +
                    "余量=${"%.1f".format(s.margin)}× 高的一侧=${s.higherSide}",
            )
        }
        assertTrue(
            "$label：${uncovered.size}/${samples.size} 条接缝的裂缝比裙边深（最深 " +
                "${fmtM(uncovered.maxOfOrNull { it.crackM } ?: 0.0)} vs 裙边 " +
                "${fmtM(uncovered.minOfOrNull { it.skirtM } ?: 0.0)}）—— 会漏出天光",
            uncovered.isEmpty(),
        )
    }

    /** 粗块上被细块贴住的那些边（最多两条；只共角时为空）。 */
    private fun sharedEdges(fine: TerrainChunkKey, coarse: TerrainChunkKey): List<SharedEdge> {
        val d = fine.level - coarse.level
        if (d <= 0) return emptyList()
        val cell = 1 shl d
        // 细块在粗块**归一化坐标**下的区间（0..1 覆盖整块粗块）
        val ux0 = fine.x.toDouble() / cell - coarse.x
        val ux1 = ux0 + 1.0 / cell
        val uy0 = fine.y.toDouble() / cell - coarse.y
        val uy1 = uy0 + 1.0 / cell
        val epsilon = 1e-9
        val edges = ArrayList<SharedEdge>(2)
        if (abs(ux1) < epsilon) edges += SharedEdge(EdgeSide.LEFT, max(0.0, uy0), min(1.0, uy1))
        if (abs(ux0 - 1.0) < epsilon) edges += SharedEdge(EdgeSide.RIGHT, max(0.0, uy0), min(1.0, uy1))
        if (abs(uy1) < epsilon) edges += SharedEdge(EdgeSide.BOTTOM, max(0.0, ux0), min(1.0, ux1))
        if (abs(uy0 - 1.0) < epsilon) edges += SharedEdge(EdgeSide.TOP, max(0.0, ux0), min(1.0, ux1))
        return edges
    }

    /**
     * 在一块粗块的某条边上量**弦与真实高度场的最大偏差**。
     *
     * 粗块的边被 24 段弦连起来（与 `TerrainChunkMeshBuilder` 的 `GRID_QUADS` 同源），
     * 细块贴住的那一段里，弦与真实地面之间的竖直距离就是没有被网格盖住的缝。
     *
     * @param rangeFrom 沿该边的归一化起点（含）
     * @param rangeTo 沿该边的归一化终点（含）
     * @return 裂缝最深处的测量；边退化（区间为空）时返回 `null`
     */
    private fun measureCrack(fine: TerrainChunkKey, coarse: TerrainChunkKey, edge: SharedEdge): SeamSample? {
        val from = edge.fromFraction
        val to = edge.toFraction
        if (to - from < 1e-6) return null
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        // 弦的端点：粗块网格实际取的 25 个样点
        val chordHeights = DoubleArray(quads + 1) { k -> heightOnEdge(coarse, edge.side, k.toDouble() / quads) }
        var worst = 0.0
        var fineHigher = false
        // 沿边按**细块尺度**取样：细块在这条边上每 1/24 个细块边长一个顶点，
        // 相对粗块就是 1/(24·2^d) 个粗块边长；取 4 倍密度，避免漏掉极值。
        val samples = 4 * quads * (1 shl (fine.level - coarse.level)).coerceAtMost(8)
        for (step in 0..samples) {
            val t = from + (to - from) * step.toDouble() / samples
            val truth = heightOnEdge(coarse, edge.side, t)
            val chord = chordAt(chordHeights, t * quads)
            val delta = truth - chord
            if (abs(delta) > worst) {
                worst = abs(delta)
                fineHigher = delta > 0.0
            }
        }
        // 细块的裙边更深吗？细块边长 = 粗块边长 / 2^d，所以细块裙边恒更浅 ——
        // 取两者中**更浅**的那个作判据（细块更高时只能靠它自己的裙边往下兜）
        val skirtFineM = fine.chunkEdgeM(earthRadiusM) * TerrainChunkMeshBuilder.SKIRT_DEPTH_FRACTION
        return SeamSample(
            levelGap = fine.level - coarse.level,
            crackM = worst,
            skirtM = skirtFineM,
            higherSide = if (fineHigher) "细" else "粗",
        )
    }

    /** 粗块某条边上归一化位置 [t]（0..1）处的真实高度（米）。 */
    private fun heightOnEdge(coarse: TerrainChunkKey, side: EdgeSide, t: Double): Double {
        val direction =
            when (side) {
                EdgeSide.LEFT -> coarse.directionAt(uFraction = 0.0, vFraction = t)
                EdgeSide.RIGHT -> coarse.directionAt(uFraction = 1.0, vFraction = t)
                EdgeSide.BOTTOM -> coarse.directionAt(uFraction = t, vFraction = 0.0)
                EdgeSide.TOP -> coarse.directionAt(uFraction = t, vFraction = 1.0)
            }
        return field.heightM(direction)
    }

    /** 在 24 段弦上按浮点位置 [position]（0..24）线性取值。 */
    private fun chordAt(chordHeights: DoubleArray, position: Double): Double {
        val clamped = position.coerceIn(0.0, chordHeights.size - 1.0)
        val index = clamped.toInt().coerceAtMost(chordHeights.size - 2)
        val frac = clamped - index
        return chordHeights[index] + (chordHeights[index + 1] - chordHeights[index]) * frac
    }

    /** 粗块的哪条边被细块贴住。 */
    private enum class EdgeSide { LEFT, RIGHT, BOTTOM, TOP }

    /**
     * 一条共享边：在哪一侧，以及在**粗块的边参数**上的区间（0..1）。
     *
     * 细块通常只贴住粗块边长的一部分（例如级别差 2 时是 1/4），量裂缝必须限制在这一段：
     * 粗块剩下的边上并没有细块，那部分即使弦偏得远也不会露出天光。
     */
    private data class SharedEdge(val side: EdgeSide, val fromFraction: Double, val toFraction: Double)

    /** 米制格式化：远处接缝是几十厘米级，用厘米更易读。 */
    private fun fmtM(valueM: Double): String =
        if (valueM >= 10.0) "${"%.1f".format(valueM)}m" else "${"%.2f".format(valueM)}m"
}
