package com.spacetraveler.starmap.immersive

import com.spacetraveler.universe.blackbodySrgb

/**
 * 沉浸星图**每一层的体积雾配色**（需求第 3、5 条）。
 *
 * ## 口径
 *
 * 需求第 5 条："每一级天文尺度下星图立方体区域内根据此天文结构的光谱弥漫以其光谱
 * 为主色调的渐变色体积雾"。
 *
 * 所以配色不是"每层写死一个颜色"，而是：
 *
 * ```
 * 主色 = 结构光谱的黑体色（sRGB）
 * 基色 = 该层的兜底色（没有光谱时用，也用来把主色往该层的识别色拉一点）
 * 雾   = 0.70 × 主色 + 0.30 × 基色
 * 内浓 = 雾 + 白 × 0.22（中心更亮）
 * 外淡 = 雾 × 0.35（边缘变暗）
 * ```
 *
 * 需求第 3 条单独点名"可观测宇宙"的雾是**紫色**：该层没有单一结构光谱，基色就是紫色。
 *
 * ## 为什么颜色是 sRGB 显示编码而不是线性
 *
 * 星图 / 雾的材质全部关掉了色调映射（`setApplyToneMapping(false)`，见 `StarMapRig`），
 * 顶点色会被直接显示。黑体色链路 `blackbodySrgb` 的出口也是 sRGB 编码，
 * 两端同一套口径，不需要再转一次。
 */
object ImmersiveFog {

    /**
     * 光谱主色在雾里的权重。
     *
     * 0.70："以光谱为主色调"（需求第 5 条），同时保留 30% 的层级识别色，
     * 让"这一团是星系团还是行星系"在光谱相近时仍分得出来。
     */
    const val SPECTRUM_WEIGHT: Double = 0.70

    /**
     * 雾的配色。
     *
     * @param tier 当前层
     * @param spectrumKelvin 结构光谱色温（开尔文）；`null` = 用基色
     */
    fun palette(tier: ImmersiveTier, spectrumKelvin: Float?): ImmersiveFogPalette {
        val baseline = baselineOf(tier)
        val spectrum = spectrumKelvin?.let { kelvin ->
            val (red, green, blue) = blackbodySrgb(kelvin)
            ImmersiveFogColor(red, green, blue)
        }
        val mix = if (spectrum == null) {
            baseline
        } else {
            baseline.lerp(spectrum, SPECTRUM_WEIGHT.toFloat())
        }
        return ImmersiveFogPalette(
            inner = mix.lerp(WHITE, 0.22f),
            outer = mix.lerp(BLACK, 0.65f),
            density = densityOf(tier),
        )
    }

    /** 由结构取配色。 */
    fun paletteFor(structure: ImmersiveStructure): ImmersiveFogPalette =
        palette(structure.tier, structure.spectrumKelvin)

    /** 每层的兜底基色（sRGB 显示编码）。 */
    fun baselineOf(tier: ImmersiveTier): ImmersiveFogColor = when (tier) {
        ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND -> ImmersiveFogColor(0.55f, 0.18f, 0.85f)
        // 需求第 3 条：可见宇宙尺度是紫色体积雾
        ImmersiveTier.OBSERVABLE_UNIVERSE -> ImmersiveFogColor(0.46f, 0.09f, 0.68f)
        ImmersiveTier.GALAXY_CLUSTER -> ImmersiveFogColor(0.62f, 0.26f, 0.82f)
        ImmersiveTier.GALAXY -> ImmersiveFogColor(0.40f, 0.48f, 0.86f)
        ImmersiveTier.PLANETARY_SYSTEM -> ImmersiveFogColor(0.86f, 0.64f, 0.34f)
        ImmersiveTier.CELESTIAL_BODY -> ImmersiveFogColor(0.42f, 0.58f, 0.86f)
    }

    /** 每层的雾浓度（0–1）：越靠近地面层越薄，避免糊住天体模型。 */
    fun densityOf(tier: ImmersiveTier): Float = when (tier) {
        ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND -> 0.35f
        ImmersiveTier.OBSERVABLE_UNIVERSE -> 0.90f
        ImmersiveTier.GALAXY_CLUSTER -> 0.75f
        ImmersiveTier.GALAXY -> 0.60f
        ImmersiveTier.PLANETARY_SYSTEM -> 0.35f
        ImmersiveTier.CELESTIAL_BODY -> 0.20f
    }

    private val WHITE = ImmersiveFogColor(1f, 1f, 1f)
    private val BLACK = ImmersiveFogColor(0f, 0f, 0f)
}

/**
 * 一个 sRGB 显示编码颜色（0–1）。
 *
 * 不用 `LinearRgb`：星图的顶点色 / 雾色都是显示编码空间（材质关掉了色调映射），
 * 类型名写清"不线性"比复用 `LinearRgb` 更不容易在下一处算错。
 *
 * @param red 红（0–1，sRGB 编码）
 * @param green 绿
 * @param blue 蓝
 */
data class ImmersiveFogColor(
    val red: Float,
    val green: Float,
    val blue: Float,
) {

    /** 线性插值；[fraction] = 0 取自己，1 取 [to]。 */
    fun lerp(to: ImmersiveFogColor, fraction: Float): ImmersiveFogColor {
        val f = fraction.coerceIn(0f, 1f)
        return ImmersiveFogColor(
            red = red + (to.red - red) * f,
            green = green + (to.green - green) * f,
            blue = blue + (to.blue - blue) * f,
        )
    }

    /** 调试 / 读数的三位小数写法。 */
    fun describe(): String = "(%.3f, %.3f, %.3f)".format(red, green, blue)
}

/**
 * 一层雾的两端颜色与浓度。
 *
 * @param inner 中心 / 近处颜色（sRGB）
 * @param outer 边缘 / 远处颜色（sRGB）
 * @param density 浓度（0–1）
 */
data class ImmersiveFogPalette(
    val inner: ImmersiveFogColor,
    val outer: ImmersiveFogColor,
    val density: Float,
)
