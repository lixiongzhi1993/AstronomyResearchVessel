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
 * | 近 | 只剩恒星表面纹理，外晕褪到看不见 | 2°–[HANDOFF_HALF_ANGLE_DEG] 平滑淡出，表面亮度另按 `StarExposure` 降档 |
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
 * （`PortholeSpace.showCenterBodySphere`）。眩光**不会**因此消失：它是独立的一层，
 * 光斑半角 `Θ = √(θ² + G²)` 永远 ≥ 恒星真实角径（所以"填满整个恒星"），
 * 亮度按 `(G/Θ)²` 随角径继续下降。交接带内（2°–6°）它只剩一圈很淡的外晕，
 * 到 [HANDOFF_HALF_ANGLE_DEG] 才平滑归零 —— 2026-11-26 之前它在 2° 就归零，
 * 于是"远看发光、近看没有光晕"之间是一刀切的，负责人报的就是这个跳变感。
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
     * 0.01：1% 的加法白光叠在恒星轮廓上肉眼不可分辨，所以在这里收掉不会看到"亮点没了"。
     * 旧值 0.04 会让眩光在两个交接判据（亮度阈值 / 交接淡出）里**先撞上哪个就断在哪个**，
     * 实测断点落在 4° 附近 —— 表现为"星越大、外晕越突然消失"。
     */
    const val HIDE_BELOW_BRIGHTNESS = 0.01f

    /**
     * 交接淡出的起点占交接角的比例。
     *
     * 0.6：从 3.6° 开始压暗，到 6° 归零，给出约 2.4° 的过渡带（舷窗上约 48 px）。
     */
    const val HANDOFF_START_FRACTION = 0.6f

    /**
     * 眩光完全退场的半角（度）。
     *
     * 6°：恒星在舷窗里已经占满视野的三分之一，此时光照自适应基本到位（表面纹理是主角），
     * 再保留外晕只会让米粒发灰。**必须 ≥ `SPHERE_STAR_MIN_HALF_ANGLE_DEG`（2°）**，
     * 否则一换 3D 球眩光就断（那正是 2026-11-26 之前的写法）。
     */
    const val HANDOFF_HALF_ANGLE_DEG = 6f

    /**
     * 算一颗中央恒星的眩光（按**色温**上色）。
     *
     * @param physicalHalfAngleDeg 恒星**真实**角半径（度，= `asin(R/d)`，来自 `SkyBody.halfAngleDegrees`）
     * @param temperatureK 色温（K），用来给光斑上色；≤ 0 时按太阳 5 778 K 处理
     * @param handoffHalfAngleDeg 眩光退场的角径（度），默认 [HANDOFF_HALF_ANGLE_DEG]
     * @return 眩光；亮度已低到不值得画时返回 `null`
     */
    fun glareOf(
        physicalHalfAngleDeg: Float,
        temperatureK: Float,
        handoffHalfAngleDeg: Float = HANDOFF_HALF_ANGLE_DEG,
    ): StarGlare? {
        val (red, green, blue) = kelvinToRgb(max(temperatureK, 1f))
        return glareOfBody(physicalHalfAngleDeg, red, green, blue, handoffHalfAngleDeg)
    }

    /**
     * 算一颗中央恒星的眩光（按**窗外那一帧的顶点色**上色）。
     *
     * ## 为什么要有这个版本
     *
     * 窗外 impostor 的颜色来自 `SkyBody` 的顶点色（生产者已经乘过亮度），
     * 眩光必须盖在**同一颗、同一种颜色**上 —— 再按色温推一次颜色就是第二个数据源，
     * 冷星 / 双色星上会出现"本体偏黄、光晕偏白"（与 BUG-0057 同一族错误）。
     *
     * @param physicalHalfAngleDeg 恒星真实角半径（度）
     * @param red 恒星顶点色 R（0..1，已含亮度）
     * @param green 恒星顶点色 G
     * @param blue 恒星顶点色 B
     * @param handoffHalfAngleDeg 眩光退场的角径（度），默认 [HANDOFF_HALF_ANGLE_DEG]
     * @return 眩光；亮度已低到不值得画时返回 `null`
     */
    fun glareOfBody(
        physicalHalfAngleDeg: Float,
        red: Float,
        green: Float,
        blue: Float,
        handoffHalfAngleDeg: Float = HANDOFF_HALF_ANGLE_DEG,
    ): StarGlare? {
        if (!(physicalHalfAngleDeg > 0f)) return null
        if (!red.isFinite() || !green.isFinite() || !blue.isFinite()) return null
        val theta = physicalHalfAngleDeg
        val floor = GLARE_FLOOR_HALF_ANGLE_DEG
        // 恒星光通量守恒：总亮度 × 面积 = 常数（常数取 G²）
        val widened = sqrt(theta * theta + floor * floor)
        val fluxBrightness = (floor / widened) * (floor / widened)
        val handoffFade = 1f - smoothStep(HANDOFF_START_FRACTION * handoffHalfAngleDeg, handoffHalfAngleDeg, theta)
        val brightness = fluxBrightness * handoffFade
        if (brightness < HIDE_BELOW_BRIGHTNESS || handoffFade <= 0f) return null
        // 光斑颜色 = 恒星光色，亮度压到 0..1；越靠近越暗（同一份光摊到更大面积上）
        val tint = brightness.coerceIn(0f, 1f)
        return StarGlare(
            halfAngleDegrees = widened.coerceAtLeast(theta),
            red = red.coerceIn(0f, 1f) * tint,
            green = green.coerceIn(0f, 1f) * tint,
            blue = blue.coerceIn(0f, 1f) * tint,
        )
    }

    /** 平滑阶跃（与 `SystemOrbitRings` 内那份同义，仅本文件的淡出使用）。 */
    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        if (!(edge1 > edge0)) return if (value >= edge1) 1f else 0f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
