package com.spacetraveler.starmap

/**
 * 行星系**轨道可绘制性**判据（负责人 2026-11-16 的 W1 要求）。
 *
 * ## 需求原话
 *
 * > 对于 3 星以上的复杂系统，如果无法计算轨道则不画轨道线，
 * > 只显示可以计算出的部分轨道线，其他天体直接无轨道显示。
 *
 * 所以这条不是"多星就不画"（旧实现在 `ChartPlanetarySystem` 里对三星一刀切成
 * `drawOrbits = false`），而是**逐个天体**判：这条圆轨道在动力学上是否站得住。
 *
 * ## 判据与出处
 *
 * | 情形 | 判据 | 取值 | 出处 |
 * | --- | --- | --- | --- |
 * | 双星 / 多星周围的行星（P-type，环双星） | `a_planet ≥ k × a_bin` | `k = 2.8` | Holman & Wiegert (1999) 的临界半长轴约 2.0–2.5 `a_bin`（随质量比与偏心率变），取 2.8 作安全余量 |
 * | 单星周围的行星（S-type） | 任何 `a > 0` 都可画 | — | 开普勒轨道 |
 * | 三星及以上的层级 | 外周期 / 内周期 ≥ 5 才算"层级可判定" | 5.0 | Mardling & Aarseth (2001) 的层级稳定性判据的保守形式 |
 *
 * **为什么是"近似"而不是 N 体积分**：星图里的行星系是缩略示意（`ChartOrbitingBody`
 * 的半径被放大了几个数量级），真实半长轴在 0.1–80 AU 之间、恒星分离在 0.3–2 AU 之间。
 * 在这个尺度上做 N 体积分既算不动（每帧上百个行星系），也没有观测数据可对。
 * 所以规则写成"**能判定就画、不能判定就不画**"：宁可少一条线，也不画一条错的线。
 *
 * ## 为什么阈值用"系统外接半径 × 2"而不是直接给分离度
 *
 * 星图的行星系只存**各天体相对质心的位置**（`ChartOrbitingBody.positionAu`），
 * 不存"这两颗星是一对、第三颗在外圈"这种层级结构。多星的平均分离度可以用
 * `2 × max|星位置|` 近似（两颗星分居质心两侧时恰好等于分离度），
 * 这对"能不能画一条圆轨道"这个二值判断足够；不做更细的拟合。
 */
object OrbitStability {

    /**
     * 环双星行星的轨道下限倍率：`a_planet ≥ 2.8 × a_bin`。
     *
     * 取 2.8 而不是 Holman & Wiegert 的 2.0–2.5：星图里的行星轨道是被**放大显示**的示意，
     * 留 12–40% 余量，让"画出来的那几条"在同样的视觉误差下仍然站得住。
     */
    const val CIRCUMBINARY_ORBIT_MIN_RATIO: Double = 2.8

    /** 层级可判定所需的最小周期比（外 / 内）。 */
    const val HIERARCHY_MIN_PERIOD_RATIO: Double = 5.0

    /**
     * 多星系统的"平均分离度"（AU）：`2 × 恒星到质心的最大距离`。
     *
     * @param starOffsetsAu 各恒星相对质心的位置（AU）
     * @return 近似分离度；没有恒星 / 只有一颗 / 全在质心时返回 0
     */
    fun separationAu(starOffsetsAu: List<ChartVector>): Double {
        if (starOffsetsAu.size < 2) return 0.0
        val extent = starOffsetsAu.maxOf { it.length() }
        if (!extent.isFinite() || extent <= 0.0) return 0.0
        return extent * 2.0
    }

    /**
     * 这条行星轨道画不画。
     *
     * @param orbitRadiusAu 行星的圆轨道半径（AU）；非正 = 本来就没有轨道
     * @param separationAu 系统的近似分离度（AU，见 [separationAu]）；0 = 单星
     * @return `true` = 动力学上站得住，可以画
     */
    fun planetOrbitDrawable(orbitRadiusAu: Double, separationAu: Double): Boolean {
        if (!orbitRadiusAu.isFinite() || orbitRadiusAu <= 0.0) return false
        val separation = if (separationAu.isFinite()) separationAu.coerceAtLeast(0.0) else 0.0
        if (separation <= 0.0) return true
        return orbitRadiusAu >= CIRCUMBINARY_ORBIT_MIN_RATIO * separation
    }

    /**
     * 多星系统的层级是否**可判定**（决定"星的互绕轨道"画不画）。
     *
     * 周期由开普勒第三定律给出：`T ∝ a^(3/2)`（质量同量级时只比半长轴）。
     * 周期比不足 [HIERARCHY_MIN_PERIOD_RATIO] 时，三体构型会在几个轨道周期内被扰动散开，
     * 画一条"稳定的椭圆"是错的 —— 那时一颗星的轨道线都不画。
     *
     * @param innerSeparationAu 内层双星的分离度（AU）
     * @param outerSeparationAu 外层伴星的半长轴（AU，相对内层质心）
     * @return `true` = 层级站得住，可以画互绕轨道
     */
    fun hierarchyDrawable(innerSeparationAu: Double, outerSeparationAu: Double): Boolean {
        if (!innerSeparationAu.isFinite() || innerSeparationAu <= 0.0) return false
        if (!outerSeparationAu.isFinite() || outerSeparationAu <= 0.0) return false
        val ratio = outerSeparationAu / innerSeparationAu
        // T ∝ a^1.5 ⇒ T_outer / T_inner = ratio^1.5
        return Math.pow(ratio, 1.5) >= HIERARCHY_MIN_PERIOD_RATIO
    }
}
