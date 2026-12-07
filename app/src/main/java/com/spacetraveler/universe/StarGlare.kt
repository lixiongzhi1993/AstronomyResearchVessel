package com.spacetraveler.universe

import com.spacetraveler.celestial.photometry.SunAngularSize
import kotlin.math.max

/**
 * 一颗**发光中央天体**在眼底形成的眩光（视觉适应结果）。
 *
 * 只有三个量：占多大角、什么颜色、多亮。三者都直接喂给 impostor 网格
 * （`PortholeSpace.showStarGlare`），不需要任何颜色后处理通道。
 *
 * @param halfAngleDegrees 眩光**圆面**的半角（度）：恒等于恒星的显示角径（V7 起不再放大）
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
 * | 远（物理角径不可分辨） | 一个**圆形**光源，比本体略亮 | 角径吃显示下限，亮度饱和到 1 |
 * | 中（接近中） | 本体大小按物理角径长，光晕变淡 | 角径不变，亮度按 `(G/θ)²` 掉 |
 * | 近 | 只剩恒星表面纹理，外晕消失 | 2°–[HANDOFF_HALF_ANGLE_DEG] 平滑淡出 |
 *
 * ## 2026-11-28（V7）：眩光**不再**把圆面放大
 *
 * 旧模型是 `Θ = √(θ² + G²)`、`L = (G/Θ)²`：把眩光画成比恒星本体更大的圆盘，
 * 靠"面积变大、亮度同比下降"来守恒总光通量。物理上说得通（眼球的过载扩散），
 * 但这一层用的是**圆面贴图**（`sharedBodyImpostorTexture`）而不是点扩散函数，
 * 于是在 1 AU 处画出一个 **0.843° 半角的实心亮盘**（物理 0.267° 的 3.16 倍）——
 * 比恒星本体（显示下限 0.6°）还大，用户看到的就是"太阳太大 / 两个太阳"（BUG-0168）。
 *
 * 现在改成 `Θ = max(θ, G)`、`L = (G/Θ)²`：
 *
 * - **角径恒等于恒星本体的显示角径**，眩光层只负责"多亮"，不可能再画出第二个盘；
 * - 总光通量守恒仍然成立（`L · Θ² = G²` 对任意 θ）；
 * - "越近越暗"仍然成立（θ 涨 ⇒ L 按 1/θ² 掉），交接带淡出照旧。
 *
 * `G` 的语义因此从"眩光下限角"变成"**亮度为 1 的参考角**"：
 * 显示角径 ≤ G 时眩光满亮（远距恒星看起来是个亮源），更大就按面积反比变淡。
 * 取值与显示下限同源（[SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG]），
 * 于是"什么时候开始变淡"与"什么时候不再需要显示下限"是同一个距离。
 */
object StarGlareModel {

    /**
     * 眩光亮度为 1 的**参考半角**（度）= 0.15°。
     *
     * 与 [`SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG`] 同值：显示角径小于它时
     * 物理角径已不可分辨（≤ 1.78 AU 之外的星点），此时眩光满亮；
     * 角径更大的天体（1 AU 处太阳 0.267°、贴脸恒星 2°+）按 `(G/θ)²` 变淡。
     *
     * 旧名 `GLARE_FLOOR_HALF_ANGLE_DEG` 的 0.8° 不做"下限"用而是参与 `√(θ²+G²)`
     * 放大，正是 BUG-0168 的根源之一。
     */
    const val GLARE_UNITY_HALF_ANGLE_DEG = SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG

    /**
     * 低于这个亮度直接不画。
     *
     * 0.01：1% 的加法白光叠在恒星轮廓上肉眼不可分辨，所以在这里收掉不会看到"亮点没了"。
     * 旧值 0.04 会让眩光在两个交接判据（亮度阈值 / 交接淡出）里**先撞上哪个就断在哪个**，
     * 实测断点落在 4° 附近 —— 表现为"星越大、外晕越突然消失"。
     *
     * 新模型下这条阈值等价于"半角 > 1.5° 不再画眩光"（`G/√0.01`），
     * 恰好落在 3D 恒星球接手（2°）之后、交接淡出带（3.6°–6°）之前。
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
        val unity = GLARE_UNITY_HALF_ANGLE_DEG
        // 角径**不放大**（V7）：取本体角径与参考角的较大者，避免亚像素天体在屏幕上抖
        val angle = max(theta, unity)
        // 恒星光通量守恒：L · Θ² = G²（Θ = 圆面角径，G = 亮度为 1 的参考角）
        val fluxBrightness = (unity / angle) * (unity / angle)
        val handoffFade = 1f - smoothStep(HANDOFF_START_FRACTION * handoffHalfAngleDeg, handoffHalfAngleDeg, theta)
        val brightness = fluxBrightness * handoffFade
        if (brightness < HIDE_BELOW_BRIGHTNESS || handoffFade <= 0f) return null
        // 光斑颜色 = 恒星光色，亮度压到 0..1；越靠近越暗（同一份光摊到更大面积上）
        val tint = brightness.coerceIn(0f, 1f)
        return StarGlare(
            halfAngleDegrees = angle,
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
