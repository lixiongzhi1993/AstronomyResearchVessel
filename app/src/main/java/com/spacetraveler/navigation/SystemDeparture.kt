package com.spacetraveler.navigation

/**
 * **什么时候算"已经飞出这个行星系"**：撤下窗外天体 / 轨道线 / 恒星眩光的唯一判据。
 *
 * ## 为什么必须是一条纯函数
 *
 * 2026-11-15 的缺陷（BUG-0099）是"行星系跃迁档下船位没有推进"，于是轨道线永远钉在
 * 前方。修法有两侧：一是在跃迁档也按真实速度推进语义船位（`PortholeEditorHost`），
 * 二是"走多远算离开"这条门槛。前者需要模拟器观察，后者必须能在 JVM 里钉住 ——
 * 所以门槛从组合根里搬到这里，组合根只剩一次调用。
 *
 * ## 门槛取"最外轨道 × 4，且不低于 100 AU"
 *
 * | 项 | 理由 |
 * | --- | --- |
 * | 最外轨道 × 4 | 到那里时最外轨道的显示角径只有几角秒，最内轨道早已是亚像素；继续每帧投影 8 条轨道线既看不见又按顶点线性收费（BUG-0065） |
 * | 下限 100 AU | 紧致行星系（0.05–1 AU）的 4 倍只有 4 AU，超巡一帧就能走掉 4 AU，会在"还能清楚看到行星"的距离上突然撤场景 |
 *
 * ## 跃迁档一帧就过门槛（这是刻意的）
 *
 * 行星系跃迁最低速 0.55 ly/s ≈ 34 800 AU/s。即使 40 Hz 的一帧也走 870 AU，
 * 是太阳系门槛（120 AU）的 7 倍 —— 所以跃迁档下"撤下出发系"本来就应该发生在
 * 一两帧内，玩家看到的是"恒星与轨道线瞬间退到身后"，而不是"长期钉在前方"。
 * 超巡档反之：200c 一帧只有 0.01 AU，不会误撤。
 */
object SystemDeparture {

    /**
     * 撤场景门槛相对**最外侧轨道半长轴**的倍数。
     *
     * 4 倍：30 AU 的海王星轨道在 120 AU 处约 14°（半角 7°）→ 3.5°，再远就只剩几角秒。
     */
    const val OUTERMOST_ORBIT_FACTOR = 4.0

    /**
     * 撤场景门槛的**下限**（AU）。
     *
     * 100 AU：紧致行星系的 4 倍只有几 AU，而超巡一帧就能走掉几 AU ——
     * 没有这条地板会在"窗外还有清楚可读的行星"时撤场景。
     */
    const val MIN_DETACH_DISTANCE_AU = 100.0

    /**
     * 这个行星系的撤场景门槛（AU）。
     *
     * @param outermostOrbitAu 最外侧行星的轨道半长轴（AU）；没有行星时传 0
     * @return 到主星距离超过它就撤下窗外内容（AU，`> 0`）
     */
    fun detachDistanceAu(outermostOrbitAu: Double): Double {
        val orbit = if (outermostOrbitAu.isFinite() && outermostOrbitAu > 0.0) outermostOrbitAu else 0.0
        return maxOf(orbit * OUTERMOST_ORBIT_FACTOR, MIN_DETACH_DISTANCE_AU)
    }

    /**
     * 飞船是否已经飞出这个行星系（到主星距离超过门槛）。
     *
     * @param distanceToStarAu 当前到主星的距离（AU）；非有限值按"还没离开"处理
     *   —— 读数异常时宁可继续画，也不要凭空把场景撤掉（撤掉之后没有日志以外的线索）
     * @param outermostOrbitAu 最外侧轨道半长轴（AU）
     */
    fun hasDeparted(distanceToStarAu: Double, outermostOrbitAu: Double): Boolean {
        if (!distanceToStarAu.isFinite()) return false
        return distanceToStarAu > detachDistanceAu(outermostOrbitAu)
    }
}
