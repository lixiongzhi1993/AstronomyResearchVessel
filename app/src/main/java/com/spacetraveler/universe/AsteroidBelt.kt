package com.spacetraveler.universe

/**
 * 天球投影的小行星带。径向采样描述稀疏尘埃的相对密度。
 * [com.spacetraveler.navigation.SystemOrbitRings] 用同一批方位连接相邻采样，
 * 由顶点透明度产生内外软边。贴着带面看时退化成单条薄带。
 * 所有行星系共用颜色和不透明度上限，带内没有行星高亮。
 *
 * @param innerAu 带内缘半长轴（AU，太阳系主带 2.1）
 * @param outerAu 带外缘半长轴（AU，太阳系主带 3.3）
 * @param ringCount 径向采样数，含内外缘，远处会合并相邻的同密度行
 * @param tint 尘带色调（线性空间）
 * @param halfWidthDegrees 侧视薄带的半宽（度）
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
     * 它们在远景里已经看不出起伏，加了只让密度公式变复杂。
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

    /** 太阳系主带，2.1–3.3 AU，24 个径向采样。灰褐色在渲染时按公共上限等比压暗。 */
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
