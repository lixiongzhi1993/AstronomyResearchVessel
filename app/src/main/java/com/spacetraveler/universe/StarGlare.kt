package com.spacetraveler.universe

import kotlin.math.max
import kotlin.math.sqrt

/**
 * 一颗**发光中央天体**在眼底形成的眩光（视觉适应结果）。
 *
 * 只有三个量：占多大角、什么颜色、多亮。三者都直接喂给 impostor 网格
 * （`PortholeSpace.showStarGlare`），不需要任何颜色后处理通道。
 *
 * @param halfAngleDegrees 眩光光斑的半角（度，≥ 恒星真实半角）
 * @param red 顶点色 R（0..1；加法混合叠在恒星 impostor 之上）
 * @param green 顶点色 G
 * @param blue 顶点色 B
 */
data class StarGlare(
    val halfAngleDegrees: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
) {
    /** 亮度是否还值得画（全为 0 时调用方应直接清掉这一层）。 */
    val isVisible: Boolean
        get() = halfAngleDegrees > 0f && (red + green + blue) > 0f
}

/**
 * 恒星眩光与视觉适应的**纯函数**模型。
 *
 * ## 它要复现的现象
 *
 * 玩家在星系里看恒星：
 *
 * | 距离 | 玩家看到 | 模型对应 |
 * | --- | --- | --- |
 * | 远（恒星的双眼视差不可分辨） | 一个圆形**平面**光源，比真实角径大一圈 | [GLARE_FLOOR_HALF_ANGLE_DEG] 主导 |
 * | 中（接近中） | 光源**放大、变暗**，边缘开始看出球面 | Θ 随 θ 增大，亮度按 1/Θ² 掉 |
 * | 近 | 眩光消失，直接看见恒星表面纹理 | 亮度 < [HIDE_BELOW_BRIGHTNESS] ⇒ 返回 `null` |
 *
 * ## 为什么是 `Θ = √(θ² + G²)` 与 `L = (G/Θ)²`
 *
 * 真实眼球的眩光源自"光强过载后扩散到周围像素"。把总光通量守恒写成一个约束：
 * `L · Θ² = 常数`（常数取 `G²`，即"在眩光下限角上亮度为 1"）。
 * 于是 θ 变大（离得近）时 Θ 变大、亮度按面积反比下降 —— 放大与变暗是**同一个**参数的两面，
 * 不会出现"只放大不变暗"（那会让恒星糊满视野还刺眼）或"只变暗不放大"（那会突然出现一个点）。
 *
 * 取 `G = 0.8°`：太阳在 1 AU 处的真实半角是 0.267°，模型给出的光斑半角 0.843°、
 * 亮度 0.90 —— 比真实圆面大一圈但仍是一眼能认出的"圆盘"，与肉眼所见一致。
 *
 * ## 与 3D 恒星球的交接
 *
 * 恒星角径超过 `SPHERE_STAR_MIN_HALF_ANGLE_DEG = 2°` 时，渲染层换成真正的 3D 恒星球
 * （`PortholeSpace.showCenterBodySphere`）。眩光层必须在**同一处**退场，否则换球那一帧
 * 会出现"亮点没了 / 亮点突然出现"的跳变。所以亮度里乘一个按 θ 的交叉淡出因子，
 * 让它在 [HANDOFF_START_FRACTION] × 交接角 到 交接角 之间平滑归零。
 */
object StarGlareModel {

    /**
     * 眩光**下限**半角（度）。
     *
     * 0.8°：太阳在 1 AU 处真实半角 0.267° 的 3 倍，对应 2K 舷窗上约 16 px 的光斑 ——
     * 足够"看起来是个光源"，又不至于把行星吞掉（水星最大角径 0.02°）。
     * 调大的代价是远距恒星变成一个白饼；调小则远看像一颗普通亮星。
     */
    const val GLARE_FLOOR_HALF_ANGLE_DEG = 0.8f

    /**
     * 低于这个亮度直接不画。
     *
     * 0.04：模型在 Θ ≈ 4°（相当于太阳 0.07 AU ≈ 1 000 万 km）处降到这个值，
     * 而 3D 恒星球在 2° 就接手了 —— 所以眩光实际上是在交接淡出里消失的，
     * 这个阈值只是"万一交叉淡出没生效"时的兜底。
     */
    const val HIDE_BELOW_BRIGHTNESS = 0.04f

    /**
     * 交接淡出的起点占交接角的比例。
     *
     * 0.6：从 1.2° 开始压暗，到 2° 归零，给出约 1.2° 的过渡带（舷窗上约 24 px）。
     */
    const val HANDOFF_START_FRACTION = 0.6f

    /**
     * 算一颗中央恒星的眩光。
     *
     * @param physicalHalfAngleDeg 恒星**真实**角半径（度，= `asin(R/d)`，来自 `SkyBody.halfAngleDegrees`）
     * @param temperatureK 色温（K），用来给光斑上色；≤ 0 时按太阳 5 778 K 处理
     * @param handoffHalfAngleDeg 交给 3D 恒星球的角径（度），默认与渲染层的 2° 一致
     * @return 眩光；亮度已低到不值得画时返回 `null`
     */
    fun glareOf(
        physicalHalfAngleDeg: Float,
        temperatureK: Float,
        handoffHalfAngleDeg: Float = 2f,
    ): StarGlare? {
        if (!(physicalHalfAngleDeg > 0f)) return null
        val theta = physicalHalfAngleDeg
        val floor = GLARE_FLOOR_HALF_ANGLE_DEG
        // 恒星光通量守恒：总亮度 × 面积 = 常数（常数取 G²）
        val widened = sqrt(theta * theta + floor * floor)
        val fluxBrightness = (floor / widened) * (floor / widened)
        val handoffFade = 1f - smoothStep(HANDOFF_START_FRACTION * handoffHalfAngleDeg, handoffHalfAngleDeg, theta)
        val brightness = fluxBrightness * handoffFade
        if (brightness < HIDE_BELOW_BRIGHTNESS || handoffFade <= 0f) return null
        val (red, green, blue) = kelvinToRgb(max(temperatureK, 1f))
        // 光斑颜色 = 恒星光色，亮度压到 0..1；越靠近越暗（同一份光摊到更大面积上）
        val tint = brightness.coerceIn(0f, 1f)
        return StarGlare(
            halfAngleDegrees = widened.coerceAtLeast(theta),
            red = red * tint,
            green = green * tint,
            blue = blue * tint,
        )
    }

    /** 平滑阶跃（与 `SystemOrbitRings` 内那份同义，仅本文件的淡出使用）。 */
    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        if (!(edge1 > edge0)) return if (value >= edge1) 1f else 0f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
