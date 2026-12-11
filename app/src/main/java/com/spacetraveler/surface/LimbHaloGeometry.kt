package com.spacetraveler.surface

import kotlin.math.sqrt

/**
 * 体心临边光晕（A 层）的**几何换算**：把"一颗球在眼里的剪影"变成"一张朝向眼睛的平面圆环"。
 *
 * ## 为什么需要换算（而不是直接拿天体半径）
 *
 * 舷窗外那颗天体在 T3 里是一颗**真球**（半径 R，眼到球心 d = R + 离地高度）。
 * 光晕用的是一张**平面**加法贴图（[com.spacetraveler.surface.adapter.PlanetLimbHalo]，
 * 与 T2 圆面同一份贴图与同一条径向分布）：贴图上 `r = 1.0` 那一圈必须**正好落在剪影上**。
 *
 * 平面贴图放在**球心距离** d 的平面上，则"看起来与剪影重合"的那一圈的平面半径是
 * 剪影半角的**正切**乘 d：
 *
 * ```
 * sin θ = R / d        （球的剪影半角）
 * 平面半径 = d·tan θ = R·d / √(d² − R²)
 * ```
 *
 * 直接拿 R 当平面半径是错的：低空时差别看不出来（地球 5 km 时 0.08%），
 * 但 400 km 时平面半径比 R 大 12%、985 km 时大 30% ⇒ 光晕整圈缩进剪影以内，
 * 看起来像"球外面套了一个略小的亮环"。
 *
 * ## 与压缩空间无关
 *
 * `terrainRoot` 的远带压缩（`1/k`）是**以眼为中心**的等比缩放，角度不变
 * （见 [com.spacetraveler.surface.TerrainRenderCompression] 的推导）。所以本文件
 * 一律用**真实米**算：把结果写进 `terrainRoot` 的子变换，父级自动按 `1/k` 缩。
 */
object LimbHaloGeometry {

    /**
     * 光晕外径 / 剪影半径（1.16）。
     *
     * 唯一权威：适配层的 `PLANET_HALO_RADIUS_RATIO` 直接引用本常量（同一份贴图、
     * 同一条径向分布），两处不得各写一个字面量。
     */
    const val RADIUS_RATIO: Float = 1.16f

    /**
     * 剪影在"球心平面"上的半径（真实米）——光晕贴图 `r = 1.0` 那一圈的平面半径。
     *
     * @param bodyRadiusM 天体半径（米，> 0）
     * @param eyeDistanceM 眼到**球心**的距离（米，必须 > 半径；贴地时约等于半径）
     * @return 平面半径（米）；几何退化（`d ≤ R`、非有限）时返回 0，调用方应视为"不画"
     */
    fun silhouettePlaneRadiusM(bodyRadiusM: Double, eyeDistanceM: Double): Double {
        if (!bodyRadiusM.isFinite() || !eyeDistanceM.isFinite()) return 0.0
        if (bodyRadiusM <= 0.0) return 0.0
        if (eyeDistanceM <= bodyRadiusM) return 0.0
        val horizontal = eyeDistanceM * eyeDistanceM - bodyRadiusM * bodyRadiusM
        if (horizontal <= 0.0) return 0.0
        return bodyRadiusM * eyeDistanceM / sqrt(horizontal)
    }

    /**
     * 光晕四边形在**体固定系米**里的半边长。
     *
     * = 剪影平面半径 × [RADIUS_RATIO]（与 T2 圆面外圈同一个外扩量）。
     *
     * @param bodyRadiusM 天体半径（米）
     * @param eyeDistanceM 眼到球心的距离（米）
     * @return 半边长（米）；退化时 0
     */
    fun quadHalfExtentM(bodyRadiusM: Double, eyeDistanceM: Double): Double =
        silhouettePlaneRadiusM(bodyRadiusM, eyeDistanceM) * RADIUS_RATIO
}
