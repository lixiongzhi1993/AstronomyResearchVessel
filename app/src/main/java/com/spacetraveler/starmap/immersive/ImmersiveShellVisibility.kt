package com.spacetraveler.starmap.immersive

/**
 * 微波背景球壳的显隐（负责人 2026-12-04：「星图放大后，微波背景辐射球壳应该消失隐藏」）。
 *
 * ## 为什么球壳必须随放大淡出
 *
 * 球壳是一个**面**：站在外面看到的是一颗球；放大到一定程度就相当于站进了球里面，
 * 这时再画球面只会把内部（体积雾 / 光点 / 下一层结构）整块挡住。
 * 旧桌面沙盘星图用的是同一口径（`StarMapScale.cmbOpacity`：开局 1.0 → 放大 0.5 → 装不进边界 0），
 * 本对象把这套档位搬到沉浸星图，改成**连续淡出**：
 * 家位不透明，一放大就开始变淡，放大到位就完全不画。
 *
 * ## 两段口径（都是纯函数，JVM 可测）
 *
 * | 场景 | 淡出区间 | 依据 |
 * | --- | --- | --- |
 * | 选中微波背景后捏合 / 缩放条放大 | 半径 家位 → 家位 × [ZOOM_HIDDEN_RATIO] | 选中缩放的硬上限是 `边界 × 1.05 = 家位 × 1.1025`，取 1.10 刚好在限位处完全消失 |
 * | 展开过渡（选中光圈里的目标放大） | 目标放大进度 [EXPAND_FADE_START] → 1 | 展开前期球壳还在长大，最后四成才淡出，避免"一开始放大就没了" |
 *
 * ## 为什么还要 [visible]
 *
 * 平台的 `BlendingMode.TRANSPARENT` 在 alpha 接近 0 时不一定画成完全透明（见 BUG-0262），
 * 所以低到 [HIDDEN_EPSILON] 以下时**整块不画**，不依赖混合结果。
 */
object ImmersiveShellVisibility {

    /**
     * 放大到多少倍算"完全看不见"。
     *
     * 1.10：选中缩放的上限是 `boundaryRadiusM × (1 + 5%) = markedStructureRadiusM × 1.1025`，
     * 取 1.10 让球壳在到达限位前刚好淡到 0（限位附近的几毫米仍是 0，不会闪回）。
     */
    const val ZOOM_HIDDEN_RATIO: Double = 1.10

    /**
     * 低于这个不透明度就整块不画。
     *
     * 0.06：再低的半透明在实机上几乎看不出，但 `TRANSPARENT` 的混合结果不可靠，
     * 直接隐藏比留一层极淡的壳更安全。
     */
    const val HIDDEN_EPSILON: Float = 0.06f

    /**
     * 展开过渡里从哪个"目标放大进度"开始淡出。
     *
     * 0.55：前一半多球壳还在正常显示（观众看见"球被放大"），后 45% 才淡出交给下一层。
     */
    const val EXPAND_FADE_START: Double = 0.55

    /**
     * 选中缩放时球壳的不透明度。
     *
     * @param homeRadiusM 家位半径（米，= 被选中半径默认值，通常 20 cm）
     * @param radiusM 当前显示半径（米）
     * @return 1 = 完全显示；0 = 完全不画。半径等于家位时恒为 1
     */
    fun opacityForZoom(homeRadiusM: Double, radiusM: Double): Float {
        if (!homeRadiusM.isFinite() || homeRadiusM <= 0.0) return 1f
        if (!radiusM.isFinite()) return 1f
        val ratio = radiusM / homeRadiusM
        if (ratio <= 1.0) return 1f
        val span = ZOOM_HIDDEN_RATIO - 1.0
        val progress = ((ratio - 1.0) / span).coerceIn(0.0, 1.0)
        return (1.0 - progress).toFloat()
    }

    /**
     * 展开过渡时球壳的不透明度。
     *
     * @param innerProgress 选中光圈里目标放大的进度（0..1，加载阶段恒为 0）
     * @return 1 = 完全显示；0 = 完全不画
     */
    fun opacityForExpand(innerProgress: Double): Float {
        if (!innerProgress.isFinite()) return 1f
        if (innerProgress <= EXPAND_FADE_START) return 1f
        val span = 1.0 - EXPAND_FADE_START
        val progress = ((innerProgress - EXPAND_FADE_START) / span).coerceIn(0.0, 1.0)
        return (1.0 - progress).toFloat()
    }

    /**
     * 渲染层判据：这一帧到底画不画。
     *
     * @param opacity [opacityForZoom] / [opacityForExpand] 的结果
     */
    fun visible(opacity: Float): Boolean = opacity > HIDDEN_EPSILON
}
