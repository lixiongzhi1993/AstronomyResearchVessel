package com.spacetraveler.math

import kotlin.math.PI
import kotlin.math.sqrt

/**
 * 正二十面体细分球（icosphere）的几何数据。
 *
 * ## 为什么独立成 `math` 里的一份
 *
 * 地形球面代理（`surface/SphereProxy`）与星体光球（`star/`）都要一颗**均匀细分、
 * 顶点可复用**的球。两处各写一份的下场是：细分级别的顶点数说法会漂移
 * （一处说 L4 是 2,562、另一处说 2,560），而"顶点数决定 `replace` 耗时"
 * 是 KB 06 §7.4.1 的预算依据 —— 数字对不上就没法核预算。
 *
 * ## 细分级别与顶点数
 *
 * | 级别 | 三角形 | 顶点 |
 * | --- | --- | --- |
 * | 0 | 20 | 12 |
 * | 4 | 5,120 | 2,562 |
 * | 5 | 20,480 | 10,242 |
 *
 * 关系：`顶点 = 10 × 4^level + 2`、`三角形 = 20 × 4^level`。
 *
 * ## 为什么共用边中点必须复用同一个顶点
 *
 * 相邻两个三角形各自算一次中点，浮点结果会差最后一位，画出来是一道**裂缝**。
 * 这里用"顶点编号对"做键缓存，保证边上的中点在整颗球上只有一份。
 */
object Icosphere {

    /**
     * 细分后的顶点（已单位化，可当法线用）。
     *
     * @param subdivision 细分级别（0..6）。6 级 = 40,962 顶点，是 [MAX_VERTICES_PER_KEY] 的上限
     */
    fun vertices(subdivision: Int): List<DoubleVec3> = build(subdivision).first

    /**
     * 细分后的三角形索引（扁平化，每 3 个一组，逆时针朝外）。
     *
     * @param subdivision 细分级别（0..6）
     */
    fun indices(subdivision: Int): IntArray = build(subdivision).second

    /**
     * 等边三角形的平均边长（**弧度**）：`√(16π / (√3 · 三角形数))`。
     *
     * 用途是"这个细分级别在给定张角下会不会露出多边形棱"的几何估算
     * （弓高 ≈ 屏幕像素 × (1 − cos(边长/2))）。
     *
     * @param subdivision 细分级别
     */
    fun edgeAngleRad(subdivision: Int): Double {
        val faces = 20 shl (2 * subdivision)
        return sqrt(16.0 * PI / (sqrt(3.0) * faces))
    }

    /** 已算过的细分结果（上层会反复取同一级别的顶点与索引）。 */
    private val cache = java.util.concurrent.ConcurrentHashMap<Int, Pair<List<DoubleVec3>, IntArray>>()

    /**
     * 取（并缓存）某个级别的顶点与索引。
     *
     * 缓存是**安全的**：两个数组都是只读使用，调用方拿到后不得原地修改。
     */
    private fun build(subdivision: Int): Pair<List<DoubleVec3>, IntArray> {
        require(subdivision in 0..MAX_SUBDIVISION) {
            "细分级别必须在 0..$MAX_SUBDIVISION，收到 $subdivision"
        }
        return cache.computeIfAbsent(subdivision) { icosphere(it) }
    }

    /** 二十面体的 12 个基础顶点（未单位化；标准构造，边长 2、外接球半径 √(1+t²)）。 */
    private fun baseVertices(): List<DoubleVec3> {
        val t = (1.0 + sqrt(5.0)) / 2.0
        return listOf(
            DoubleVec3(-1.0, t, 0.0),
            DoubleVec3(1.0, t, 0.0),
            DoubleVec3(-1.0, -t, 0.0),
            DoubleVec3(1.0, -t, 0.0),
            DoubleVec3(0.0, -1.0, t),
            DoubleVec3(0.0, 1.0, t),
            DoubleVec3(0.0, -1.0, -t),
            DoubleVec3(0.0, 1.0, -t),
            DoubleVec3(t, 0.0, -1.0),
            DoubleVec3(t, 0.0, 1.0),
            DoubleVec3(-t, 0.0, -1.0),
            DoubleVec3(-t, 0.0, 1.0),
        ).map { it.normalized() }
    }

    /** 二十面体的 20 个三角形（逆时针朝外，编号对应 [baseVertices]）。 */
    private val BASE_FACES: Array<IntArray> =
        arrayOf(
            intArrayOf(0, 11, 5),
            intArrayOf(0, 5, 1),
            intArrayOf(0, 1, 7),
            intArrayOf(0, 7, 10),
            intArrayOf(0, 10, 11),
            intArrayOf(1, 5, 9),
            intArrayOf(5, 11, 4),
            intArrayOf(11, 10, 2),
            intArrayOf(10, 7, 6),
            intArrayOf(7, 1, 8),
            intArrayOf(3, 9, 4),
            intArrayOf(3, 4, 2),
            intArrayOf(3, 2, 6),
            intArrayOf(3, 6, 8),
            intArrayOf(3, 8, 9),
            intArrayOf(4, 9, 5),
            intArrayOf(2, 4, 11),
            intArrayOf(6, 2, 10),
            intArrayOf(8, 6, 7),
            intArrayOf(9, 8, 1),
        )

    /**
     * 逐级细分：每个三角形切成 4 个，共边中点复用同一顶点。
     *
     * @return 单位化顶点表 与 扁平化索引
     */
    private fun icosphere(subdivision: Int): Pair<List<DoubleVec3>, IntArray> {
        val vertices = baseVertices().toMutableList()
        var faces = BASE_FACES.map { it.copyOf() }.toMutableList()

        repeat(subdivision) {
            val midpoints = HashMap<Long, Int>()
            val nextFaces = ArrayList<IntArray>(faces.size * 4)

            fun midpoint(first: Int, second: Int): Int {
                val low = minOf(first, second)
                val high = maxOf(first, second)
                val key = low.toLong() * MAX_VERTICES_PER_KEY + high.toLong()
                midpoints[key]?.let { return it }
                val middle = (vertices[low] + vertices[high]).normalized()
                vertices += middle
                val newIndex = vertices.size - 1
                midpoints[key] = newIndex
                return newIndex
            }

            for (face in faces) {
                val a = face[0]
                val b = face[1]
                val c = face[2]
                val ab = midpoint(a, b)
                val bc = midpoint(b, c)
                val ca = midpoint(c, a)
                // 保持原三角形的绕向：(a, ab, ca) 等四个都在同一侧
                nextFaces += intArrayOf(a, ab, ca)
                nextFaces += intArrayOf(b, bc, ab)
                nextFaces += intArrayOf(c, ca, bc)
                nextFaces += intArrayOf(ab, bc, ca)
            }
            faces = nextFaces
        }

        val indices = IntArray(faces.size * 3)
        var cursor = 0
        for (face in faces) {
            indices[cursor++] = face[0]
            indices[cursor++] = face[1]
            indices[cursor++] = face[2]
        }
        return vertices to indices
    }

    /** 支持的最大细分级别（6 级 = 40,962 顶点，仍在键空间内）。 */
    const val MAX_SUBDIVISION = 6

    /**
     * 中点缓存的键空间基数。
     *
     * 6 级细分后顶点数 = 10 × 4⁶ + 2 = 40,962 < 65,536，所以用 2¹⁶ 做基数不会撞键。
     */
    private const val MAX_VERTICES_PER_KEY = 65_536L
}
