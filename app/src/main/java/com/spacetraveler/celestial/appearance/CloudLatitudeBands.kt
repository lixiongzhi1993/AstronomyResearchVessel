package com.spacetraveler.celestial.appearance

/**
 * 云的**纬度带**：把"整颗行星到处一样密"改成地球那种**纬向分区**的云量。
 *
 * ## 解决的现象（用户 2026-11-26 反馈）
 *
 * 旧实现里云量只是一个标量（`PlanetAppearance.cloudCoverage`），阈值与纬度无关，
 * 于是从太空看地球是一层**均匀铺满**的云毯：既看不出赤道辐合带，也看不出副热带沙漠带。
 *
 * ## 用哪条曲线
 *
 * 地球的**纬向平均云量**（多年平均）可以粗略拟合成一个六倍角余弦：
 *
 * | 纬度 | 环流 | 云量 | `cos(6φ)` |
 * | --- | --- | --- | --- |
 * | 0° | 赤道辐合带（ITCZ，上升） | 最多 | +1 |
 * | ±30° | 副热带下沉（沙漠带） | 最少 | −1 |
 * | ±60° | 中纬风暴带（极锋上升） | 次多 | +1 |
 * | ±90° | 极地 | 中等偏少 | −1 |
 *
 * 再叠一个二倍角项（`cos 2φ`）把极区从"最干"抬回"中等偏少"——
 * 只用六倍角会让两极和副热带同样干，观感上两极出现不该有的黑帽子。
 *
 * 这条曲线是**纯几何 / 纯纬度**的：不随经度、不随时间变化，所以同一颗天体在
 * 任何会话、任何视距、四条绘制路径（T0 圆面 / T1 球面代理 / T2 窗面 / T3 天空穹顶）
 * 下取到的云量完全相同 —— 换带时云不会"重新洗牌"。
 *
 * ## 为什么写成多项式
 *
 * 采样点在热循环里（体积云一次步进最多 16 步 × 自阴影 3 步）。方向是**单位向量**，
 * 所以 `dirY = sin(纬度)` 直接可得；用切比雪夫多项式从 `dirY` 算余弦，省掉三角函数：
 *
 * ```
 * cos(6φ) = 1 − 18y² + 48y⁴ − 32y⁶
 * cos(2φ) = 1 − 2y²            (y = sin φ)
 * ```
 *
 * 推导：`y = sin φ = cos(90° − φ)`，而 `Tₙ(cos θ) = cos(nθ)`，取 `θ = 90° − φ`
 * 即 `T₆(y) = cos(540° − 6φ) = −cos(6φ)`，故上式整体取反得到 `cos(6φ)`。
 * 三次乘法即可，与 GLSL 侧 `psCloudLatitudeGain` 逐字同构。
 *
 * @see PlanetAppearance.cloudClearThreshold
 * @see com.spacetraveler.surface.CloudField.clearThresholdAt
 */
object CloudLatitudeBands {

    /**
     * 六倍角振幅：`±0.20` ⇒ 赤道 / 中纬的云量比标称高 20%，副热带低 20%。
     *
     * 依据（标称云量 0.44，阈值 = 1 − 云量 × 增益，包络场均值 0.5、σ≈0.118）：
     * 赤道阈值 ≈ 0.51（约 48% 面积有云）、副热带 ≈ 0.65（约 10%，沙漠带）、
     * 中纬 ≈ 0.47（约 59%）、极区 ≈ 0.63（约 13%）。
     * 2026-11-26 先用 0.22 出过一版 T0 圆面：中纬云带被抬到接近整圈满云、
     * 整体云量从 48% 掉到 17%（`tmp/cloud-disc-*.png` 的人眼对比），偏"条纹化"，收到 0.20。
     * 再大（0.30 以上）副热带会干到"整条纬度没有云"，过渡带出现硬边；
     * 再小（0.15 以下）分区看不出来，又回到"均匀云毯"。
     */
    const val SIXFOLD_AMPLITUDE: Double = 0.20

    /**
     * 二倍角振幅（取负）：把极区从"最干"抬到"中等偏少"。
     *
     * `−0.08` ⇒ 极点增益 0.84（而不是六倍角单独给的 0.80），
     * 同时把赤道的增益从 1.20 压到 1.12 —— ITCZ 不该比中纬风暴带更白。
     */
    const val TWOFOLD_AMPLITUDE: Double = -0.08

    /** 增益下限：防止调用方传入奇怪的云量时把云整片算没（安全夹，不参与观感调参）。 */
    const val GAIN_MIN: Double = 0.60

    /** 增益上限：同上，防止云量被放大到"阈值 0 ⇒ 全云"而出现没有缝的白球。 */
    const val GAIN_MAX: Double = 1.40

    /**
     * 某个纬度上的云量倍率（1 = 标称云量）。
     *
     * @param directionY 天体坐标系单位方向的分量 **y**（极轴为 +Y），即 `sin(纬度)`。
     *   不做归一化：调用方给的就是单位向量（体积云路径乘过 `1 + h/R`，误差 0.2%，
     *   换算成纬度约 0.13°，远小于云带宽度）。
     * @return `[GAIN_MIN, GAIN_MAX]` 内的倍率；非法输入（NaN / ∞）返回 1（不做调制）
     */
    fun coverageGain(directionY: Double): Double {
        if (!directionY.isFinite()) return 1.0
        val y = directionY.coerceIn(-1.0, 1.0)
        val y2 = y * y
        val y4 = y2 * y2
        // cos(6φ) 与 cos(2φ)：见类注释的切比雪夫推导
        val sixfold = 1.0 - 18.0 * y2 + 48.0 * y4 - 32.0 * y4 * y2
        val twofold = 1.0 - 2.0 * y2
        return (1.0 + SIXFOLD_AMPLITUDE * sixfold + TWOFOLD_AMPLITUDE * twofold)
            .coerceIn(GAIN_MIN, GAIN_MAX)
    }

    /**
     * 某个纬度上的**有效云量**（0–1）：标称云量 × [coverageGain]，并夹到 0–1。
     *
     * @param directionY 天体坐标系单位方向的 y 分量（`sin(纬度)`）
     * @param coverage 标称云量（`PlanetAppearance.cloudCoverage`）
     */
    fun coverageAt(directionY: Double, coverage: Double): Double {
        if (coverage <= 0.0) return 0.0
        if (!coverage.isFinite()) return 0.0
        return (coverage * coverageGain(directionY)).coerceIn(0.0, 1.0)
    }
}
