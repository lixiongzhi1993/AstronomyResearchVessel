package com.spacetraveler.surface.cdlod

import com.spacetraveler.celestial.noise.TcHashU32

/**
 * CDLOD **频带预算**：按「顶点到相机的距离」裁剪几何频带（OVGrid「距离决定 octave」的逐顶点版）。
 *
 * ## 为什么需要它（性能 + 内存换算力的第一刀）
 *
    10| * v3 单一树在 D1 定成 Option C 时，`cdlodVertex.glsl` 的 `cdHeight` 对**每个顶点**算全部
 * 12 段几何频带（36 octave，2,800 km → 1.8 m）。但远处的节点根本看不到高频：一个 39 km
 * 边长的节点（L8）投影到屏幕上，波长 1.4 km（band 6）及以下的起伏都落在亚像素里，
 * 算了也白算。OVGrid / NoMansSkyThreeJS 的共识是「**距离决定 octave**」：远处的节点只算
 * 低频，近处的节点才加高频。
 *
 * ## 为什么必须是「逐顶点距离」而不是「节点 level」（2026-12-13 连续性缺陷的根因）
 *
 * 早期实现按**四叉树 level** 离散裁剪（`maxBandFor(level)`）：相邻 level 的节点 maxBand 差 1，
    20| * 共享边界上细侧多算一个频带（band 4 振幅 550 m、3σ 峰值 > 1.6 km），边界两侧高度悬崖，
 * 就是画面里「正方形未拼接方块」的主因。改成按**逐顶点到相机的球面距离**连续决定后，
 * 相邻节点共享边顶点的 `dist` 逐位一致 → maxBand 一致 → 高度一致（v3 §3.3 的 C2 高度连续）。
 *
 * ## 映射判据：奈奎斯特（波长 ≥ 2×顶点间距）
 *
 * 一个节点每边 [CdlodSharedGrid.QUADS] 个格子（8），顶点间距 = 块边长 / 8。
 * 几何网格能**无损表达**的最短波长是顶点间距的 2 倍（奈奎斯特）。所以：
 *
 * ```
 * maxBand = 最大的 k，使得 VERTEX_BANDS[k].wavelengthM ≥ 2 × (块边长 / 8)
    30| * ```
 *
 * 节点选择 leaf 边界 `dist ≈ levelSize × 2.5`（`LOD_DIST_SCALE=5` 的 0.5 系数），
 * 顶点间距 = `levelSize / 8`，奈奎斯特 = `levelSize / 4 = dist / 10`。于是本函数只用
 * **距离**就能算出 maxBand，不依赖节点 level / 半径：
 *
 * ```
 * nyquist = dist × 0.1
 * ```
 *
 * 波长更短的频带在这个顶点间距下会**混叠**成错误的低频，裁掉既消除混叠伪影、
 * 又省顶点 ALU。band 0（2,800 km）在一切距离都保留（maxBand 下界 0）。
    40| *
 * ## 与碰撞同源（C2）的关系
 *
 * 碰撞（`SurfaceTerrain.heightMeters`，Float64 前 12 段）**不裁剪**：玩家只在贴地（近处，
 * maxBand 已到全段）才发生碰撞，此时渲染与碰撞都在算全段。远处（maxBand < 11）渲染
 * 少算几段高频，但那里离地几十 km，没有碰撞，且高频在那个距离投影到亚像素。
 *
 * ## 纯函数
 *
 * 不 import 平台 SDK，同输入同输出，JVM 可测（`modular-decoupling.mdc` §四）。
 * 本函数是 GLSL `cdMaxBand` 的 JVM 镜像，位对位锁在 [com.spacetraveler.surface.cdlod.CdlodVertexShaderParityTest]。
    50| */
object CdlodBandBudget {

    /**
     * 奈奎斯特系数：`nyquist = dist × 0.1`。
     *
     * 推导：节点选择 leaf 边界 `dist ≈ levelSize × 2.5`，顶点间距 = `levelSize / 8`，
     * 奈奎斯特 = `2 × 顶点间距 = levelSize / 4 = dist / 10`。与 GLSL `cdMaxBand` 同源。
     */
    const val NYQUIST_DIST_RATIO = 0.1

    /**
     * 某距离下的频带上限（含，0..11）。
     *
     * @param distM 顶点到相机的**球面距离**（米，不含地形高度，与 GLSL `cdMaxBand` 的
     *   `distance(cameraBody, dir*radiusM)` 同口径）
     * @return 该距离下该算到的最高频带下标（0..11，含）。贴地返回接近 11，1 AU 返回 0。
     */
    fun maxBandForDistance(distM: Double): Int {
        require(distM >= 0.0 && distM.isFinite()) { "距离必须非负有限值：$distM" }
        val nyquistM = distM * NYQUIST_DIST_RATIO
        var maxBand = 0
        for (index in TcHashU32.VERTEX_BANDS.indices) {
            if (TcHashU32.VERTEX_BANDS[index].wavelengthM.toDouble() >= nyquistM) {
                maxBand = index
            } else {
                break
            }
        }
        return maxBand
    }
}
