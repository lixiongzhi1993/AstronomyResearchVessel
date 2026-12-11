package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.max
import kotlin.math.min

/**
 * 一块地形在**四条边上**要吸附的「粗侧弦高」。
 *
 * ## 它解决的是哪一件事
 *
 * 相邻两块级别不同时，粗块的一条边只有 [TerrainChunkMeshBuilder.GRID_QUADS] 段弦，
 * 细块在同一位置有 2^差 倍的采样点 —— 两者都"采样了真实高度场"，但差出几十米的竖直台阶
 * （2026-12-11 实测 5 m 眼高最深 **30.9 m**，见 `docs/design/continuous-terrain-research.md`）。
 * 靠裙边盖住只是把"缝"换成"幕墙"（裙边 = `0.05 × 块边长`，L11 就是 244 m）。
 *
 * 这里换一个方向：**缝不该出现**。细块把边界顶点**投影到粗块那条弦上**，
 * 于是两侧共享同一条折线，几何水密（C0），裙边就可以只兜 1 m 的浮点缝隙。
 *
 * ## 为什么是"弦高数组"而不是"邻居块地址"
 *
 * 建块函数（[TerrainChunkMeshBuilder]）只关心"这条边第 i 个顶点该多高"，不需要知道
 * 邻块是谁、级别差多少、面内怎么换算。把换算全部收在 [TerrainSeamStitch] 里，
 * 建块侧只多一次数组查表；也便于在 JVM 里对"两侧弦高逐点相等"做断言。
 *
 * ## 角的归属（为什么角上可能差几厘米）
 *
 * 一个角可能同时属于"下边"和"左边"两条被缝合的边，而两条弦是**两个不同的粗邻居**拟出来的，
 * 在角上可能差几厘米到几十厘米。这里定一条确定性规则：
 * **按下边 → 上边 → 左边 → 右边的顺序，先命中的赢**（`heightAt` 的实现顺序）。
 * 角以外的边界顶点由同一条粗弦算出，两侧**逐位相等** —— 水密判据只针对这些点。
 *
 * @param bottom v=0 边（`(quads+1)` 个高度，米，相对海平面）；`null` = 该边没有更粗的邻居
 * @param right u=1 边
 * @param top v=1 边
 * @param left u=0 边
 */
class ChunkEdgeChords(
    val bottom: DoubleArray? = null,
    val right: DoubleArray? = null,
    val top: DoubleArray? = null,
    val left: DoubleArray? = null,
) {
    /** 四条边都没有更粗的邻居。 */
    val isEmpty: Boolean
        get() = bottom == null && right == null && top == null && left == null

    /**
     * 这条块上**被缝合的边数**（0–4）。
     *
     * 只用于读数（`terrain status` 的「缝合=N块/M边」）：它回答"当前画面里到底有多少条
     * 共享边真的换成了粗侧弦"，比"计划表非空"更能说明缝合覆盖了多少块。
     */
    fun edgeCount(): Int =
        (if (bottom != null) 1 else 0) +
            (if (right != null) 1 else 0) +
            (if (top != null) 1 else 0) +
            (if (left != null) 1 else 0)

    /**
     * 第 ([column], [row]) 个网格顶点该用的高度。
     *
     * @param fallback 不在任何被缝合边上时的高度（= 真实高度场）
     */
    fun heightAt(column: Int, row: Int, quads: Int, fallback: Double): Double {
        if (row == 0) bottom?.let { return it[column] }
        if (row == quads) top?.let { return it[column] }
        if (column == 0) left?.let { return it[row] }
        if (column == quads) right?.let { return it[row] }
        return fallback
    }

    /** 该顶点是否落在被缝合的边上（裙边据此决定要不要留几十米深）。 */
    fun isStitched(column: Int, row: Int, quads: Int): Boolean =
        (row == 0 && bottom != null) ||
            (row == quads && top != null) ||
            (column == 0 && left != null) ||
            (column == quads && right != null)

    /** 一行读数，用于 `T3-SEAM` 日志。 */
    fun describe(): String {
        val parts = ArrayList<String>(4)
        bottom?.let { parts += "下" }
        right?.let { parts += "右" }
        top?.let { parts += "上" }
        left?.let { parts += "左" }
        return if (parts.isEmpty()) "无" else parts.joinToString("")
    }
}

/**
 * 「相邻块共享同一条边界折线」的**唯一口径**（纯逻辑，不 import 平台 SDK）。
 *
 * ## 算法
 *
 * 1. 只处理**同一个立方球面**内的邻居（跨面留裙边：两面网格的级别语义不同，
 *    强行对齐会把面边界压出一条带状畸变）。
 * 2. 只有**更粗**的邻居（`level` 更小）才需要吸附：细的一侧向粗的弦靠，
 *    粗的一侧一个顶点都不动 —— 这样"谁是基准"永远只有一个答案，不会互相拉扯。
 * 3. 在本块的边上按 `quads + 1` 个点取样：把本块边参数按**整数格坐标**换算成邻居边的参数，
 *    再在邻居那条边的 25 段弦上线性取值。
 * 4. 一条边可能被**两个不同级别的粗邻居**分段覆盖（四叉树边界上的常态），
 *    所以每条边按参数区间逐个填；没有粗邻居覆盖的区间填真实高度（不吸附）。
 *
 * ## 线程
 *
 * 无状态（只有纯函数与局部缓存），可从任意线程调用；但 [plan] 的结果应当
 * **叶子集变化时算一次**，不要在每块建块时各算一遍 —— 那样同一份弦会被算 N 次。
 */
object TerrainSeamStitch {

    /** 本块的四条边（与 [ChunkEdgeChords] 的四个字段同名）。 */
    enum class EdgeSide {
        BOTTOM,
        RIGHT,
        TOP,
        LEFT,
    }

    /** 本块某条边与一个更粗邻居的重合段。 */
    private class Segment(
        /** 本块边参数区间（0..1） */
        val from: Double,
        val to: Double,
        /** 粗邻居的地址 */
        val neighbor: TerrainChunkKey,
        /** 粗邻居在这一侧对应的是哪条边 */
        val neighborSide: EdgeSide,
        /** 本块边参数 t → 邻居边参数：`neighbor0 + t × neighborScale` */
        val neighbor0: Double,
        val neighborScale: Double,
    )

    /** [sharedEdge] 的结果：重合段 + 它落在**本块**的哪条边上。 */
    private class SharedEdge(val side: EdgeSide, val segment: Segment)

    /**
     * 算出每个叶子在四条边上要吸附的弦高。
     *
     * @param leaves 本帧**真正要画**的叶子（含父级兜底）；不在集合里的块不参与
     * @param field 高度场（弦高的唯一来源；与建块用的是同一份）
     * @param quads 每条边的格数（默认 [TerrainChunkMeshBuilder.GRID_QUADS]，必须与建块一致）
     * @return 只包含"至少有一条边需要吸附"的块；其余块不在表里（建块时传 `null` 即可）
     */
    fun plan(
        leaves: Collection<TerrainChunkKey>,
        field: TerrainHeightField,
        quads: Int = TerrainChunkMeshBuilder.GRID_QUADS,
    ): Map<TerrainChunkKey, ChunkEdgeChords> {
        if (leaves.size < 2) return emptyMap()
        val chordCache = HashMap<ChordKey, DoubleArray>()
        val result = HashMap<TerrainChunkKey, ChunkEdgeChords>(leaves.size)
        for (leaf in leaves) {
            val chords = chordsFor(leaf, leaves, field, quads, chordCache)
            if (!chords.isEmpty) result[leaf] = chords
        }
        return result
    }

    private data class ChordKey(val neighbor: TerrainChunkKey, val side: EdgeSide)

    private fun chordsFor(
        leaf: TerrainChunkKey,
        leaves: Collection<TerrainChunkKey>,
        field: TerrainHeightField,
        quads: Int,
        chordCache: HashMap<ChordKey, DoubleArray>,
    ): ChunkEdgeChords {
        val segments = HashMap<EdgeSide, MutableList<Segment>>(4)
        for (neighbor in leaves) {
            if (neighbor.face != leaf.face) continue
            if (neighbor.bodySeed != leaf.bodySeed) continue
            if (neighbor.level >= leaf.level) continue
            val shared = sharedEdge(leaf, neighbor) ?: continue
            segments.getOrPut(shared.side) { ArrayList(2) } += shared.segment
        }
        if (segments.isEmpty()) return EMPTY
        var bottom: DoubleArray? = null
        var right: DoubleArray? = null
        var top: DoubleArray? = null
        var left: DoubleArray? = null
        for ((side, list) in segments) {
            val array = DoubleArray(quads + 1) { index ->
                val t = index.toDouble() / quads
                val segment = list.firstOrNull { t >= it.from - 1e-9 && t <= it.to + 1e-9 }
                if (segment == null) {
                    // 这一段没有更粗的邻居（或被同级块占着）⇒ 不吸附，用真实高度
                    field.heightM(edgeDirection(leaf, side, t))
                } else {
                    val neighborParameter = segment.neighbor0 + t * segment.neighborScale
                    chordHeightAt(segment, neighborParameter, field, quads, chordCache)
                }
            }
            when (side) {
                EdgeSide.BOTTOM -> bottom = array
                EdgeSide.RIGHT -> right = array
                EdgeSide.TOP -> top = array
                EdgeSide.LEFT -> left = array
            }
        }
        return ChunkEdgeChords(bottom = bottom, right = right, top = top, left = left)
    }

    /** 邻居那条边的 `quads + 1` 个弦端点高度，并按参数线性插值。 */
    private fun chordHeightAt(
        segment: Segment,
        neighborParameter: Double,
        field: TerrainHeightField,
        quads: Int,
        cache: HashMap<ChordKey, DoubleArray>,
    ): Double {
        val key = ChordKey(segment.neighbor, segment.neighborSide)
        val heights =
            cache.getOrPut(key) {
                DoubleArray(quads + 1) { index ->
                    field.heightM(edgeDirection(segment.neighbor, segment.neighborSide, index.toDouble() / quads))
                }
            }
        val position = neighborParameter.coerceIn(0.0, 1.0) * quads
        val index = position.toInt().coerceIn(0, quads - 1)
        val fraction = position - index
        return heights[index] + (heights[index + 1] - heights[index]) * fraction
    }

    /** 块 [key] 的某条边上归一化位置 [t] 的天体方向。 */
    private fun edgeDirection(key: TerrainChunkKey, side: EdgeSide, t: Double): DoubleVec3 =
        when (side) {
            EdgeSide.BOTTOM -> key.directionAt(uFraction = t, vFraction = 0.0)
            EdgeSide.RIGHT -> key.directionAt(uFraction = 1.0, vFraction = t)
            EdgeSide.TOP -> key.directionAt(uFraction = t, vFraction = 1.0)
            EdgeSide.LEFT -> key.directionAt(uFraction = 0.0, vFraction = t)
        }

    /**
     * [leaf] 与更粗的 [neighbor] 共享哪条边，以及这条边在**本块参数**上的区间 + 参数换算系数。
     *
     * 判定在 `MAX_LEVEL` 整数格上做（与 `TiledTerrainPlanner.enforceBalance` 同一套口径）：
     * 只接受"正好贴在一起"的边，不接受角接触或重叠。
     */
    private fun sharedEdge(leaf: TerrainChunkKey, neighbor: TerrainChunkKey): SharedEdge? {
        val leafSpan = 1L shl (TerrainChunkKey.MAX_LEVEL - leaf.level)
        val neighborSpan = 1L shl (TerrainChunkKey.MAX_LEVEL - neighbor.level)
        val leafX0 = leaf.x.toLong() * leafSpan
        val leafY0 = leaf.y.toLong() * leafSpan
        val neighborX0 = neighbor.x.toLong() * neighborSpan
        val neighborY0 = neighbor.y.toLong() * neighborSpan
        val leafX1 = leafX0 + leafSpan
        val leafY1 = leafY0 + leafSpan
        val neighborX1 = neighborX0 + neighborSpan
        val neighborY1 = neighborY0 + neighborSpan
        val overlapXFrom = max(leafX0, neighborX0)
        val overlapXTo = min(leafX1, neighborX1)
        val overlapYFrom = max(leafY0, neighborY0)
        val overlapYTo = min(leafY1, neighborY1)
        // 横向边（下 / 上）：参数沿 x，邻居参数 = (x − 邻居x0) / 邻居span
        val xScale = leafSpan.toDouble() / neighborSpan.toDouble()
        val x0Offset = (leafX0 - neighborX0).toDouble() / neighborSpan.toDouble()
        if (overlapXTo > overlapXFrom && leafY0 == neighborY1) {
            // 本块的下边贴着邻居的上边 ⇒ 要吸附的是本块的 BOTTOM 边
            return SharedEdge(
                side = EdgeSide.BOTTOM,
                segment =
                    Segment(
                        from = (overlapXFrom - leafX0).toDouble() / leafSpan,
                        to = (overlapXTo - leafX0).toDouble() / leafSpan,
                        neighbor = neighbor,
                        neighborSide = EdgeSide.TOP,
                        neighbor0 = x0Offset,
                        neighborScale = xScale,
                    ),
            )
        }
        if (overlapXTo > overlapXFrom && leafY1 == neighborY0) {
            return SharedEdge(
                side = EdgeSide.TOP,
                segment =
                    Segment(
                        from = (overlapXFrom - leafX0).toDouble() / leafSpan,
                        to = (overlapXTo - leafX0).toDouble() / leafSpan,
                        neighbor = neighbor,
                        neighborSide = EdgeSide.BOTTOM,
                        neighbor0 = x0Offset,
                        neighborScale = xScale,
                    ),
            )
        }
        // 纵向边（左 / 右）：参数沿 y
        val yScale = leafSpan.toDouble() / neighborSpan.toDouble()
        val y0Offset = (leafY0 - neighborY0).toDouble() / neighborSpan.toDouble()
        if (overlapYTo > overlapYFrom && leafX0 == neighborX1) {
            return SharedEdge(
                side = EdgeSide.LEFT,
                segment =
                    Segment(
                        from = (overlapYFrom - leafY0).toDouble() / leafSpan,
                        to = (overlapYTo - leafY0).toDouble() / leafSpan,
                        neighbor = neighbor,
                        neighborSide = EdgeSide.RIGHT,
                        neighbor0 = y0Offset,
                        neighborScale = yScale,
                    ),
            )
        }
        if (overlapYTo > overlapYFrom && leafX1 == neighborX0) {
            return SharedEdge(
                side = EdgeSide.RIGHT,
                segment =
                    Segment(
                        from = (overlapYFrom - leafY0).toDouble() / leafSpan,
                        to = (overlapYTo - leafY0).toDouble() / leafSpan,
                        neighbor = neighbor,
                        neighborSide = EdgeSide.LEFT,
                        neighbor0 = y0Offset,
                        neighborScale = yScale,
                    ),
            )
        }
        return null
    }

    /** 空结果（零分配复用）。 */
    private val EMPTY = ChunkEdgeChords()
}
