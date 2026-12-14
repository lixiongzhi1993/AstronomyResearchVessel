package com.spacetraveler.surface.cdlod

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey

/**
 * CDLOD **共享网格**（纯函数，不 import 平台 SDK，JVM 可测）。
 *
 * ## 它是什么
 *
 * 六面四叉树所有节点复用**同一张** 9×9 顶点平面网格（81 顶点 / 128 三角）。
 * 每个节点只是这张网格的一个 `MeshInstancesResource` 实例：顶点着色器把平面网格的
 * 每个顶点投影到该节点覆盖的球面片，再按高度场位移、再 morph。**没有"每块建一次网格"**。
 *
 * ## 网格坐标编码（对应 v3 §3.3 步骤 0）
 *
 * 顶点 (i,j)（行优先，i=列 0..8，j=行 0..8）→ 面内归一化坐标
 * `u = i/8 ∈ [0,1]`、`v = j/8 ∈ [0,1]`。
 *
 * 编码进 `position`：`position.x = u − 0.5`、`position.y = 0`、`position.z = v − 0.5`
 * （边长 1 m 的居中平面）。顶点着色器读 object 空间 `position` 反推 `(u,v)`。
 * 设计文档 §3.3 写的是 `ND_vertexindex` 推 (i,j)（"避免 position 浮点编码"）；本实现
 * 用 position 编码是同一件事的等价写法：9×9 的 (u,v) 只有 9 个离散值，Float32 对
 * `k/8`（k∈0..8）的舍入误差 ~1e-8，球面投影后方向误差 < 1e-7 弧度（微角秒级），
 * 对 morph 与高度连续无影响。若后续把网格加密到 > 128×128 再换 vertexIndex。
 *
 * ## 为什么从 17×17 降到 9×9（2026-12-13 真机帧率优化）
 *
 * 17×17（289 顶点）在坡面法线（每顶点 3 次 12 段 `cdHeight` 差分）下，367 实例 ≈ 10.6 万
 * 顶点把真机 GPU 顶点 ALU 压到 99% 占用、19 fps。9×9（81 顶点）省 72% 顶点 ALU；
 * 顶点间距 2.4 m → 4.8 m 自动让 `CdlodBandBudget.maxBandForDistance` 收紧一档（裁掉 band 10 的
 * 5.5 m 波长 / 0.35 m 振幅），贴地 200 m 高度该频带投影到亚像素不可见。v3 设计口径
 * "几何不必到厘米，贴地质感由高频补"不变 —— 只是几何顶点间距从 2.4 m 放宽到 4.8 m。
 *
 * ## 为什么网格边长取 1 m（不是节点实际边长）
 *
 * 节点实际边长从几十公里（L0 面）到 38 m（L18 块）不等，由 instance transform 的 scale
 * 与 customData 的"面内起点 + 尺度"表达；共享网格只提供 `[0,1]²` 的归一化参数空间，
 * 边长取 1 m 让 `u = position.x + 0.5` 这条反算不含任何量纲换算。
 */
object CdlodSharedGrid {

    /** 每边顶点数。9 = 8 个格子 + 1（CDLOD 论文的 `2^n + 1` 形，n=3）。 */
    const val RESOLUTION = 9

    /** 每边格子数（= [RESOLUTION] − 1）。8 是 2 的幂，保证奇偶顶点退化干净。 */
    const val QUADS = 8

    /** 顶点总数。 */
    const val VERTEX_COUNT = RESOLUTION * RESOLUTION

    /** 三角形总数。 */
    const val TRIANGLE_COUNT = QUADS * QUADS * 2

    /**
     * 顶点 (i,j) → 面内归一化坐标 `(u,v) ∈ [0,1]²`。
     *
     * @param i 列号 0..[QUADS]
     * @param j 行号 0..[QUADS]
     */
    fun uvOf(i: Int, j: Int): Pair<Double, Double> =
        (i.toDouble() / QUADS.toDouble()) to (j.toDouble() / QUADS.toDouble())

    /**
     * 顶点 (i,j) 是不是**奇顶点**（i 或 j 为奇数）。
     *
     * 奇顶点在 morph 时向偶顶点弯曲（CDLOD 的 8 三角 → 2 三角退化）；偶顶点
     * （i、j 都是偶数）是"粗一级网格"的原像，位置不动（它们与粗级共享边界）。
     */
    fun isOddVertex(i: Int, j: Int): Boolean = (i and 1) == 1 || (j and 1) == 1

    /**
     * 奇顶点的**偶顶点映射**（CDLOD morph 的核心，GPU 顶点着色器逐顶点调用同款）。
     *
     * `(i, j) → (i − (i&1), j − (j&1))`：向它所在 2×2 四边形的"左上"偶顶点弯曲。
     * 当 morphK = 1 时所有奇顶点都落在偶顶点上，9×9 网格退化成 5×5 的偶顶点网格，
     * 正好匹配粗一级节点 —— 这是"细级网格与粗级网格共享边界、无 T 缝"的几何来源。
     *
     * 例：`(1,0)→(0,0)`、`(0,1)→(0,0)`、`(1,1)→(0,0)`、`(7,8)→(6,8)`、
     * `(2,3)→(2,2)`、`(8,8)→(8,8)`（偶顶点映射到自己）。
     */
    fun evenIndexOf(i: Int, j: Int): Pair<Int, Int> =
        (i - (i and 1)) to (j - (j and 1))

    /**
     * 生成共享网格的顶点位置（扁平 FloatArray，长度 3×[VERTEX_COUNT]，行优先）。
     *
     * 布局：`positions[3*(j*RESOLUTION + i) + 0..2] = (u−0.5, 0, v−0.5)`。
     * 顶点顺序必须行优先、列连续 —— 顶点着色器靠 `position.x/z` 反推 (u,v)，
     * 若顺序错位，morph 的奇偶判定与球面投影会整片错乱。
     */
    fun positions(): FloatArray {
        val out = FloatArray(VERTEX_COUNT * 3)
        var p = 0
        for (j in 0 until RESOLUTION) {
            val v = j.toFloat() / QUADS.toFloat()
            for (i in 0 until RESOLUTION) {
                val u = i.toFloat() / QUADS.toFloat()
                out[p++] = u - 0.5f
                out[p++] = 0f
                out[p++] = v - 0.5f
            }
        }
        return out
    }

    /**
     * 生成三角形索引（扁平 IntArray，长度 3×[TRIANGLE_COUNT]）。
     *
     * 每个格子两个三角形，绕序与 R0 探针 `buildCdlodGrid` 一致：
     * `(tl, bl, tr)` 与 `(tr, bl, br)`（CCW）。`tl = j*RESOLUTION + i` 行优先。
     */
    fun indices(): IntArray {
        val out = IntArray(TRIANGLE_COUNT * 3)
        var p = 0
        for (j in 0 until QUADS) {
            for (i in 0 until QUADS) {
                val topLeft = j * RESOLUTION + i
                val topRight = topLeft + 1
                val bottomLeft = topLeft + RESOLUTION
                val bottomRight = bottomLeft + 1
                out[p++] = topLeft
                out[p++] = bottomLeft
                out[p++] = topRight
                out[p++] = topRight
                out[p++] = bottomLeft
                out[p++] = bottomRight
            }
        }
        return out
    }
}

/**
 * CDLOD 顶点投影的 **CPU 参考实现**（纯函数）。
 *
 * ## 为什么要有它（`gpu-dual-path.mdc` 的 JVM 侧）
 *
 * 顶点着色器（GLSL）里的球面投影 + 高度位移 + morph 是"真机 GPU 版"；本对象是
 * 同一算法的 JVM 参考，用来：
 * 1. 单测锁 morph 与球面投影的数学（GPU 与 CPU 必须位对位，见 v3 §3.3 的
 *    "CPU/GPU 位对位硬约束"）；
 * 2. 供后续"碰撞偏差 V5"在 CPU 侧复算顶点位置，量渲染 vs 碰撞的偏差。
 *
 * 顶点着色器 GLSL 必须与本对象逐式对照（`cdlodVertex.glsl`），改一边要改另一边。
 */
object CdlodVertexProject {

    /**
     * 面内归一化坐标 `(u,v) ∈ [-1,1]²` → 天体方向（单位向量）。
     *
     * 直接复用 [TerrainChunkKey.faceDirection]（六面立方球展开），保证 CPU 与
     * 现有碰撞 / 高度场 / 相邻面接缝**同一条映射**。
     */
    fun faceDirection(face: Int, u: Double, v: Double): DoubleVec3 =
        TerrainChunkKey.faceDirection(face, u, v)

    /**
     * 顶点的**细级球面位置**（morph 前）：`dir(u,v) × (R + h)`。
     *
     * @param face 立方球面编号 0..5
     * @param u 面内横向坐标（-1..1，绝对面坐标，非块内）
     * @param v 面内纵向坐标（-1..1）
     * @param radiusM 天体半径（米）
     * @param heightM 该方向的高度（米，相对海平面；由高度场纯函数给出）
     */
    fun spherePosition(face: Int, u: Double, v: Double, radiusM: Double, heightM: Double): DoubleVec3 {
        val dir = faceDirection(face, u, v)
        return dir * (radiusM + heightM)
    }

    /**
     * morph 后的顶点位置：`mix(finePos, evenPos, morphK)`。
     *
     * [morphK] 由 [CdlodMorph.morphFactor] 逐顶点给出；偶顶点 `evenPos == finePos`，
     * 所以这条对偶顶点也是恒等（顶点着色器可以无分支统一调用）。
     */
    fun morphedPosition(finePos: DoubleVec3, evenPos: DoubleVec3, morphK: Double): DoubleVec3 =
        finePos + (evenPos - finePos) * morphK
}
