package com.spacetraveler.surface.gpu

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.floor

/**
 * T3 地形块**反照率细节 / 微法线**所使用的「绝对整数格坐标」基准（每块一份，纯数据）。
 *
 * ## 它解决什么问题
 *
 * 细节噪声必须在**相邻块之间连续**（否则块边界上出现一条纹理缝），又必须在片元里
 * 用 float32 算（ADR-0003：6.4e6 量级上 ulp 0.5 m，`direction × (R/λ)` 直接崩 ——
 * BUG-0123 根因 B）。
 *
 * 做法：把「块锚点的绝对格坐标」拆成**整数部分**与**小数部分**两个端口。
 *
 * ```
 * 片元格坐标 = 整数格号（CPU，double 取整，float32 可精确表示）
 *            + 格内小数（CPU，[0,1)，float32 精度足够）
 *            + fragPos / cellM（片元，块内相对坐标除法，量级 ≤ 1e4）
 * ```
 *
 * 整数部分走 `ivec3` 加法（精确），小数部分走 float —— 两个块描述**同一个物理点**时，
 * 得到的是同一个绝对格号，所以噪声逐像素连续，**不需要任何带锚点、不需要 rebase**。
 *
 * ## 为什么细格与粗格各传一份
 *
 * 两个八度（[FINE_CELL_M] / [COARSE_CELL_M]）格号相差 4 倍。片元里对整数格号做除法
 * 需要负数下的 floor 语义（GLSL 的 `int /` 向零截断），既难写又容易在编译器上翻车；
 * 所以粗格的整数 / 小数部分在 CPU 侧另算一份，片元只做整数加法。
 *
 * ## 精度上界
 *
 * 整数格号必须能被 float32 **精确**表示，即 ≤ 2^24 = [EXACT_INTEGER_LIMIT]。
 * 最大岩石行星 2.5 R⊕ = 1.59e7 m ⇒ 细格号 ≤ 7.96e6，安全（噪声生成器不允许气巨进 T3）。
 * 超出时 [of] 会把格号**截断到上界**并记入 [isExact]；调用方据此决定是否记日志。
 *
 * @param fineCellBase 细格整数格号（无量纲，各分量是整数值）
 * @param fineCellFraction 细格格内小数位置（各分量 [0,1)）
 * @param coarseCellBase 粗格整数格号（无量纲，整数值）
 * @param coarseCellFraction 粗格格内小数位置（各分量 [0,1)）
 * @param isExact 两个格号是否都落在 float32 可精确表示的范围内
 */
data class TerrainChunkDetailFrame(
    val fineCellBase: DoubleVec3,
    val fineCellFraction: DoubleVec3,
    val coarseCellBase: DoubleVec3,
    val coarseCellFraction: DoubleVec3,
    val isExact: Boolean,
) {
    /**
     * 某个块内相对位置在本帧里的**细格绝对坐标**（double，测试与排查用）。
     *
     * 片元里算的是同一件事：`fineCellBase + fineCellFraction + fragPos / FINE_CELL_M`。
     *
     * @param offsetBodyM 相对块锚点的天体坐标偏移（米），量级 ≤ 块半径
     * @return 绝对格坐标（无量纲；整数部分 = 格号，小数部分 = 格内位置）
     */
    fun fineCellCoordinateAt(offsetBodyM: DoubleVec3): DoubleVec3 = cellCoordinateAt(offsetBodyM, FINE_CELL_M)

    /**
     * 同 [fineCellCoordinateAt]，但用粗格（[COARSE_CELL_M]）。
     *
     * @param offsetBodyM 相对块锚点的天体坐标偏移（米）
     * @return 绝对粗格坐标（无量纲）
     */
    fun coarseCellCoordinateAt(offsetBodyM: DoubleVec3): DoubleVec3 = cellCoordinateAt(offsetBodyM, COARSE_CELL_M)

    /** 任意格宽下的绝对格坐标：`整数格号 + 格内小数 + 偏移/格宽`。 */
    private fun cellCoordinateAt(offsetBodyM: DoubleVec3, cellM: Double): DoubleVec3 {
        val base = if (cellM == FINE_CELL_M) fineCellBase else coarseCellBase
        val fraction = if (cellM == FINE_CELL_M) fineCellFraction else coarseCellFraction
        return DoubleVec3(
            base.x + fraction.x + offsetBodyM.x / cellM,
            base.y + fraction.y + offsetBodyM.y / cellM,
            base.z + fraction.z + offsetBodyM.z / cellM,
        )
    }

    companion object {
        /**
         * 细格格宽（米）。
         *
         * 取 2 m 的理由：近环块顶点间距约 0.8 m（19 m / 24 段），2 m 的格子略大于顶点间距，
         * 细节是"顶点之间"的补充而不是与顶点抢频率，也不会在 24 段网格上产生摩尔纹。
         * **与 `terrainChunk.glsl` 的 `TC_DETAIL_CELL_FINE_M` 必须同值**（有单测锁）。
         */
        const val FINE_CELL_M = 2.0

        /**
         * 粗格格宽（米）。取细格的 4 倍：两个八度差两档，纹理既有大块也能看到细部。
         * **与 `terrainChunk.glsl` 的 `TC_DETAIL_CELL_COARSE_M` 必须同值**（有单测锁）。
         */
        const val COARSE_CELL_M = FINE_CELL_M * 4.0

        /**
         * float32 能**精确**表示的最大整数（2^24）。
         *
         * 超过它之后整数格号会被舍入到偶数，两个相邻块的格号不再保证一致 ⇒ 接缝。
         */
        const val EXACT_INTEGER_LIMIT = 16_777_216.0

        /**
         * 按块锚点的**绝对天体坐标位置**构造格坐标基准。
         *
         * @param anchorBodyM 块锚点的天体坐标位置（米，量级 R + 地形高度，典型 6.4e6）。
         *   必须与 `ChunkMesh` 的 `anchorPosition` 是同一个量（`TerrainChunkMeshBuilder` 用
         *   `anchorDirection * (radiusM + heightM(anchorDirection))` 建块），否则片元还原出的
         *   绝对坐标会整体偏移，块间出现固定错位（不是缝，是整块纹理相对地面滑移）。
         * @return 格坐标基准；超出精确整数范围时截断并把 `isExact` 置 `false`
         */
        fun of(anchorBodyM: DoubleVec3): TerrainChunkDetailFrame {
            val fine = splitCell(anchorBodyM, FINE_CELL_M)
            val coarse = splitCell(anchorBodyM, COARSE_CELL_M)
            val exact = fine.exact && coarse.exact
            return TerrainChunkDetailFrame(
                fineCellBase = fine.base,
                fineCellFraction = fine.fraction,
                coarseCellBase = coarse.base,
                coarseCellFraction = coarse.fraction,
                isExact = exact,
            )
        }

        /**
         * 把一个绝对位置拆成「整数格号 + 格内小数」。
         *
         * 用 `floor` 而不是截断：南半球 / 负坐标时截断会把格号偏一格（格内小数变负），
         * 表现为该半球细节整体错位半格。
         */
        private fun splitCell(bodyPointM: DoubleVec3, cellM: Double): CellSplit {
            val cellX = bodyPointM.x / cellM
            val cellY = bodyPointM.y / cellM
            val cellZ = bodyPointM.z / cellM
            val baseX = floor(cellX)
            val baseY = floor(cellY)
            val baseZ = floor(cellZ)
            val inRange = isExactInteger(baseX) && isExactInteger(baseY) && isExactInteger(baseZ)
            return CellSplit(
                base = DoubleVec3(baseX.coerceIn(-EXACT_INTEGER_LIMIT, EXACT_INTEGER_LIMIT), baseY.coerceIn(-EXACT_INTEGER_LIMIT, EXACT_INTEGER_LIMIT), baseZ.coerceIn(-EXACT_INTEGER_LIMIT, EXACT_INTEGER_LIMIT)),
                fraction = DoubleVec3(cellX - baseX, cellY - baseY, cellZ - baseZ),
                exact = inRange,
            )
        }

        /** 这个整数格号能否被 float32 精确表示。 */
        private fun isExactInteger(value: Double): Boolean = abs(value) <= EXACT_INTEGER_LIMIT

        /** 一次拆分的结果（内部用，不暴露）。 */
        private data class CellSplit(val base: DoubleVec3, val fraction: DoubleVec3, val exact: Boolean)
    }
}
