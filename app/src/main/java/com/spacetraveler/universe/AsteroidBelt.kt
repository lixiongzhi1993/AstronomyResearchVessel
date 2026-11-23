package com.spacetraveler.universe

import kotlin.math.max
import kotlin.math.min

/**
 * **小行星带**（天球投影淡带的渲染输入）：把带内一圈圈同心轨道投成天球方向。
 *
 * ## 为什么是"一圈圈淡线"而不是一张实心环面
 *
 * 小行星带是一大片**稀疏的岩石分布**（2.1–3.3 AU 之间，绝大部分是空的空间），
 * 不是土星环那样的连续物质盘。所以它不该画成实心环面，而该画成**许多圈很淡的同心轨道**：
 * 径向有密度起伏（内缘外缘渐隐），角向大体均匀 —— 离远了看就是黄道面上的一条淡灰色带。
 *
 * 更关键的是**船会穿进带内**（超巡可以开过 2.1–3.3 AU）。任何挂在太阳上的固定 3D 环面
 * 在相机进入带内时都会产生深度裁剪与穿插；而"天球投影带"与行星轨道线走同一套投影管线
 * （[com.spacetraveler.navigation.SystemOrbitRings]），船进带内时外圈自然投成绕船一整圈的
 * 大圆，不需要任何裁剪分支。
 *
 * ## 与行星轨道线的区别
 *
 * - 带内没有"行星"可高亮，每一圈亮度**只由径向密度 × 重合归一**决定；
 * - 颜色是灰褐色的尘埃色，明显暗于黄色导航线（[ORBIT_LINE_TINT]）。
 *
 * @param innerAu 带内缘半长轴（AU，太阳系主带 2.1）
 * @param outerAu 带外缘半长轴（AU，太阳系主带 3.3）
 * @param ringCount 投成多少圈同心轨道（越大越像"带"，越贵；每圈最多 128 采样）
 * @param tint 顶点色（线性空间）；应明显暗于导航线，作为背景尘埃
 * @param halfWidthDegrees 线宽半角（度）。**不得大于** [ORBIT_LINE_HALF_WIDTH_DEG]：
 *   渲染层用"半宽 > 轨道线半宽"判"锁定线"，带圈再宽一点就会被误判成锁定线。
 */
data class AsteroidBelt(
    val innerAu: Double,
    val outerAu: Double,
    val ringCount: Int,
    val tint: SkyTint,
    val halfWidthDegrees: Float,
) {
    init {
        require(innerAu > 0.0 && outerAu > innerAu) { "带半径非法：内缘 $innerAu、外缘 $outerAu" }
        require(ringCount >= 2) { "带至少 2 圈才有内外缘：$ringCount" }
    }

    /**
     * 投成天球的同心轨道半长轴（AU），从 [innerAu] 到 [outerAu] **均分含端点**。
     *
     * 端点圈落在密度渐隐区、亮度为 0（见 [densityOf]），起"界桩"作用；
     * 真正可见的是中间那 [ringCount] - 2 圈。
     */
    val radii: List<Double>
        get() =
            (0 until ringCount).map { index ->
                innerAu + (outerAu - innerAu) * (index.toDouble() / (ringCount - 1))
            }

    /**
     * 带在半径 [radiusAu] 处的**径向密度**（0..1）：内缘外缘各 [EDGE_FADE_AU] 内平滑渐隐，
     * 中间恒为 1。
     *
     * 平滑阶跃保证带没有硬边 —— 硬边在天球投影里会变成一条亮线，破坏"尘埃带"的观感。
     * 真实主带的柯克伍德空隙（2.5 / 2.82 / 2.95 AU）与 2.5 AU 附近的密度峰**不建模**：
     * 它们在一圈圈淡线上已经看不出起伏，加了只让密度公式变复杂。
     */
    fun densityOf(radiusAu: Double): Double {
        val rise = smoothStep(innerAu, innerAu + EDGE_FADE_AU, radiusAu)
        val fall = 1.0 - smoothStep(outerAu - EDGE_FADE_AU, outerAu, radiusAu)
        return (rise * fall).coerceIn(0.0, 1.0)
    }

    companion object {
        /** 内外缘的密度渐隐宽度（AU）：0.15 AU ≈ 主带宽度的 12.5%。 */
        const val EDGE_FADE_AU = 0.15
    }
}

/**
 * 各行星系的小行星带（authored，与 [PlanetRings] 同一思路）：
 * 目前只有太阳系有主带（2.1–3.3 AU），生成系统不产带。
 *
 * ## 为什么不进生成器
 *
 * 生成器的行星半长轴是随机抽的，没有稳定的"岩石带位置"可挂；
 * 主带位置由木星共振决定，只对太阳系有意义。所以带和环一样是手写数据。
 */
object AsteroidBelts {

    /**
     * 太阳系主带：2.1–3.3 AU、24 圈。
     *
     * ## 圈数为什么是 24（不是 20 也不是 30）
     *
     * - 圈距 = 1.2 AU / 23 ≈ 0.052 AU，在 1–5 AU 的巡航距离上相邻圈的天球角距约 1–3°，
     *   肉眼能分开（太密会糊成一片、太稀会看成一条条孤线）；
     * - 24 圈 × 128 采样 × 4 顶点 ≈ 1.2 万顶点（带内整圈时），与行星轨道线 13 条的上限同量级，
     *   拆成 6 组后单次重传仍在预算内。
     *
     * 颜色 `(0.22, 0.20, 0.17)`：比导航线黄 `(0.45, 0.32, 0.027)` 暗约一半，
     * 灰褐色调，读作"尘埃"而不是"导航信息"。
     */
    val MAIN_BELT = AsteroidBelt(
        innerAu = 2.1,
        outerAu = 3.3,
        ringCount = 24,
        tint = SkyTint(0.22f, 0.20f, 0.17f),
        halfWidthDegrees = 0.06f,
    )

    /** 按系统 id 查带；查不到 = 该系统没有小行星带。 */
    fun beltOf(systemId: String): AsteroidBelt? = if (systemId == SolarSystem.ID) MAIN_BELT else null
}

/** 三次平滑阶跃（Double）：[value] ≤ [edge0] 得 0，≥ [edge1] 得 1，中间三次曲线平滑过渡。 */
private fun smoothStep(edge0: Double, edge1: Double, value: Double): Double {
    if (!(edge1 > edge0)) return if (value >= edge1) 1.0 else 0.0
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}
