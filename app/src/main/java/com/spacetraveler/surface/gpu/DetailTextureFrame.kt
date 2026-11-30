package com.spacetraveler.surface.gpu

import com.spacetraveler.math.DoubleVec3
import kotlin.math.floor

/**
 * 地形照片细节贴图（T4/T5）的取样框架：把片元位置映射到「平铺贴图」的 UV。
 * 物理边长由调用方给（细节层 `3.0 m`、宏观层 `11.1 m`），本类不写死常量。
 *
 * ## 它负责什么
 *
 * 片元里 `u = dot(块内相对坐标, 东向 / T) + biasU`。块内相对坐标由网格给，
 * **轴与偏置由本类算**（`TerrainMeshPool.setDetailUv` / `setDetailMacroUv` 逐块写进材质）：
 *
 * | 量 | 值 | 变不变 |
 * | --- | --- | --- |
 * | 轴（`east` / `north`） | 落点局部切平面 | 落地时算一次，之后不变 |
 * | 偏置 | `fract(dot(块锚点, 轴) / T)` | 每块不同 |
 *
 * ## 为什么轴不写死在 `.usda`
 *
 * 块内坐标的轴 = 天体轴（`TerrainChunkMeshBuilder` 用 `bodyPos − 块锚点`）。若把轴写死成
 * `(1,0,0)` / `(0,0,1)`，在天体上 ±X / ±Z 附近，`dot(位置, 轴)` 沿地表的方向导数为 0
 * ⇒ 贴图在那个方向上被拉成无限长的条纹。写死 `(0.667,0,0)` 这类常数只是**兜底**：
 * Kotlin 没写时贴图仍能平铺，但方向不对。
 *
 * ## 为什么不跟着地平线图的 east/north 走
 *
 * 地平线图的 UV 是"相对图中心"的，图中心每 512 m 重烘一次。细节贴图若跟着它，
 * 重烘一次（图中心移动 512 m）会让偏置整体改变 `512/3.0 ≈ 171` 个格 ⇒ 整片地面重新掷一次。
 * 而地平线图的两条轴还会随玩家位置转动：锚点在 6.4e6 量级、轴转 0.0006 rad 就是 4 km 的
 * 点积变化 ⇒ 同样会整片重掷。所以本框架**只在落地时建一次**；走 5 km 带来的投影拉伸约
 * `5 km / 6371 km ≈ 0.08%`，可忽略。
 *
 * @param eastBody 贴图 U 方向（天体坐标，单位向量）
 * @param northBody 贴图 V 方向（天体坐标，单位向量）
 */
data class DetailTextureFrame(
    val eastBody: DoubleVec3,
    val northBody: DoubleVec3,
) {
    /**
     * 算一块地形的 UV 偏置。
     *
     * 节点图里的公式是 `u = dot(fragPos, east/T) + biasU`（`fragPos` 是块内相对坐标），
     * 而"绝对位置 = 块锚点 + fragPos"，所以 `biasU = dot(块锚点, east)/T`。
     * 取 `fract` 只是为了让写进 float32 的数落在 [0,1)，避免 6.4e6 / 3.0 这种大数的量化
     * （那会让相邻块之间差出几个纹素）。
     *
     * @param chunkAnchorBodyM 块锚点（天体坐标，米，6.4e6 量级，必须用 double 算）
     * @param tileM 贴图在世界里的物理边长（米），必须与 `.usda` 里 `TexEastDot` 的 `in2` 一致
     * @return `(biasU, biasV)`，都在 [0,1)
     */
    fun biasFor(chunkAnchorBodyM: DoubleVec3, tileM: Double): Pair<Double, Double> {
        val invTile = 1.0 / tileM
        val biasU = chunkAnchorBodyM.dot(eastBody) * invTile
        val biasV = chunkAnchorBodyM.dot(northBody) * invTile
        return fract(biasU) to fract(biasV)
    }

    companion object {
        /** `x − floor(x)`：负数也能落在 [0,1)（Kotlin 的 `%` 对负数返回负值）。 */
        private fun fract(value: Double): Double = value - floor(value)

        /**
         * 以某个落点的"上"方向建一次框架。
         *
         * 轴的选择规则与 [HorizonMapFrame] 相同（`reference × up`、`up × east`），
         * 这样两套贴图在同一片地面上朝向一致；区别是本框架**不再随玩家移动更新**。
         *
         * @param anchorDirection 落点方向（天体坐标，径向向外，会被归一化）
         */
        fun of(anchorDirection: DoubleVec3): DetailTextureFrame {
            val up = anchorDirection.normalized()
            val reference =
                if (kotlin.math.abs(up.y) > 0.9) DoubleVec3(1.0, 0.0, 0.0) else DoubleVec3(0.0, 1.0, 0.0)
            val east = reference.cross(up).normalized()
            val north = up.cross(east).normalized()
            return DetailTextureFrame(eastBody = east, northBody = north)
        }
    }
}
