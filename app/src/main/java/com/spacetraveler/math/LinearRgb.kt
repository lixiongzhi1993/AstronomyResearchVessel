package com.spacetraveler.math

/**
 * 线性 RGB 颜色（0..1，**线性**空间，不做 gamma 编码）。
 *
 * ## 为什么单独立一个类型而不是复用 SDK 的 `Color4`
 *
 * 领域层不得 import `com.pico.spatial.*`（`modular-decoupling.mdc`），而顶点色在领域层
 * 就要算出来（光照与雾都烘进去）。转换成本只在适配层发生一次。
 *
 * ## 为什么放在 `math` 而不是它原来的 `surface`
 *
 * 2026-11-02 星体程序化着色（`star/`）也要产出顶点色。颜色是纯数值概念，
 * 放在任何一个能力模块里都会让另一个反向依赖它。`math` 是唯一没有下游依赖的一层
 * （与 [DoubleVec3] 同级），所以下沉到这里。
 */
data class LinearRgb(
    val red: Float,
    val green: Float,
    val blue: Float,
) {

    /** 数乘（用于光照）。 */
    operator fun times(factor: Float): LinearRgb =
        LinearRgb(red * factor, green * factor, blue * factor)

    /**
     * **逐通道相乘**（调制）：`this × share` 的每个分量各自相乘。
     *
     * 与 [times] 的区别是"乘一个数" vs "乘一个三通道量"。用于"基色 × 逐通道份额"
     * （T3 天空穹顶的天顶色、环境光贴图的仰角份额）：这类因子里三个通道本来就不同，
     * 用标量数乘会把色相拉平，正是 V3 要修的那件事。
     *
     * @param share 逐通道份额（通常 0–1；不钳位——调用方可能故意要 > 1 的 HDR 光）
     */
    fun modulate(share: LinearRgb): LinearRgb =
        LinearRgb(red * share.red, green * share.green, blue * share.blue)

    /** 线性插值；[fraction] = 0 取 `this`，1 取 [to]。 */
    fun lerp(to: LinearRgb, fraction: Float): LinearRgb {
        val f = fraction.coerceIn(0f, 1f)
        return LinearRgb(
            red + (to.red - red) * f,
            green + (to.green - green) * f,
            blue + (to.blue - blue) * f,
        )
    }

    /** 钳到可显示范围。雾化与光照叠加后可能超过 1，交给 GPU 之前统一压一次。 */
    fun clamped(): LinearRgb =
        LinearRgb(red.coerceIn(0f, 1f), green.coerceIn(0f, 1f), blue.coerceIn(0f, 1f))

    /**
     * 按亮度缩放，但**保持色相**：先把三个分量按峰值归一，再整体乘 [level]。
     *
     * 用于"同一个颜色做加法层"：加法混合下亮度可以直接超过 1（叠得更亮），
     * 但把 1.8 写进顶点色会被平台截断成 1，颜色也会被压成灰白。
     * 这里显式给出"色相不变、亮度单独给"的接口，调用方把 level 写进 alpha 通道
     * 或材质的基色，就不会被截断。
     *
     * @param level 亮度倍数（> 1 表示超出 1 的高光，由加法混合叠加）
     */
    fun withBrightness(level: Float): LinearRgb {
        val peak = maxOf(red, green, blue)
        if (peak <= MIN_NORMALIZATION_PEAK) return LinearRgb(level, level, level)
        return LinearRgb(red / peak * level, green / peak * level, blue / peak * level)
    }

    private companion object {

        /**
         * 归一化的最小峰值。
         *
         * 低于它（例如全黑）时归一化会除以零，直接返回等亮度灰即可：
         * 黑色乘任何倍数仍是黑色，没有色相可保。
         */
        const val MIN_NORMALIZATION_PEAK = 1e-6f
    }
}
