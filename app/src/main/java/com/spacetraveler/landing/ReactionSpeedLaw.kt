package com.spacetraveler.landing

/**
 * **反应时间限速**：接近 / 离开任何接触面时，速度上限 = `max(h / 5, 1 m/s)`。
 *
 * ## 这条律解决什么
 *
 * 自动驾驶要在"完全看不见接触面"的情况下也不穿模。判据不是"离地多近就减速"这种
 * 手感参数，而是一条**可算的**约束：任何时刻都至少留 [REACTION_SECONDS] 秒的反应时间。
 *
 * ```
 * v(h) ≤ h / REACTION_SECONDS        ⇒  距离 h 走完至少用 5 s
 * ```
 *
 * 距离很小时再除下去速度会趋近 0，船永远到不了 —— 所以给一个 [MIN_SPEED_M_PER_SECOND]
 * 的下限（1 m/s）。1 m/s 在 5 m 高度意味着最后 5 m 要 5 s，观感是"轻轻放下"。
 *
 * ## 用在哪三条流程
 *
 * | 流程 | `h` 的含义 | 方向 |
 * | --- | --- | --- |
 * | 航线降落末段（200 m → 5 m 悬停） | 离 5 m 停靠高度还差多少米 | 下降 |
 * | 起飞（5 m → 100 m） | 离 100 m 还差多少米 | 上升 |
 * | 越界档 / 系内超巡的接触面保护 | 到接触面的距离 | 双向 |
 *
 * ## 实测依据（由 [secondsToCoverM] 解析给出，单测锁住）
 *
 * - 200 m → 5 m 悬停：**约 23.4 s**（`5·ln(200/5) ≈ 18.4 s` + 最后 5 m 的 1 m/s 尾段 5.0 s）；
 * - 5 m → 100 m 起飞：**约 20.0 s**（`5·ln(100/5) ≈ 15.0 s` + 5 m 的 1 m/s 尾段 5.0 s）。
 *
 * 两条都由同一份公式给出，改常数时单测会立刻红。
 */
object ReactionSpeedLaw {

    /**
     * 反应时间（秒）。速度上限就是 `h / 这个数`。
     *
     * 为什么是 5：本项目里最慢的一档事件（贴图上传 0.8–0.9 s、网格/平面 1–8 s）都在这个量级以内，
     * 5 s 留足余量；再大则 200 m 段要 40 s 以上，降落变成"飘"。
     */
    const val REACTION_SECONDS: Double = 5.0

    /**
     * 速度下限（米/秒）。
     *
     * 0 会让下沉停住（`h` 再也不减，靠"到达判据"才收尾），所以留 1 m/s 保证单调收敛。
     */
    const val MIN_SPEED_M_PER_SECOND: Double = 1.0

    /**
     * 距接触面（或目标高度）还有 [heightM] 米时的速度大小（米/秒）。
     *
     * @param heightM 剩余距离（米；负值按 0 处理，非有限值按 0 处理）
     * @return `max(heightM / REACTION_SECONDS, MIN_SPEED_M_PER_SECOND)`
     */
    fun speedM(heightM: Double): Double {
        if (!heightM.isFinite() || heightM <= 0.0) return MIN_SPEED_M_PER_SECOND
        return maxOf(heightM / REACTION_SECONDS, MIN_SPEED_M_PER_SECOND)
    }

    /**
     * 一步之后还差多少米。
     *
     * 用**区间中点**的速度积分：一步里速度本身在变，取起点速度会系统性超调
     * （一帧卡到 200 ms 时差 4 mm —— 落到 5 m 停靠高度上会变成"穿下去一点"）。
     *
     * @param heightM 当前剩余距离（米）
     * @param deltaSeconds 帧时长（秒）；非有限或 ≤ 0 时原样返回
     * @return 新的剩余距离（米，不小于 0）
     */
    fun nextHeightM(heightM: Double, deltaSeconds: Double): Double {
        if (!heightM.isFinite() || heightM <= 0.0) return 0.0
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0.0) return heightM
        val startSpeed = speedM(heightM)
        val fullStep = startSpeed * deltaSeconds
        if (fullStep >= heightM) return 0.0
        val midSpeed = speedM(heightM - fullStep * 0.5)
        return (heightM - midSpeed * deltaSeconds).coerceAtLeast(0.0)
    }

    /**
     * 从 [fromM] 米走完需要的秒数（解析解，只用于判据与文档，不参与逐帧推进）。
     *
     * 分两段：`h > MIN_SPEED × REACTION_SECONDS` 时按 `dh/dt = −h/5` 解出指数段；
     * 之后按 [MIN_SPEED_M_PER_SECOND] 匀速。
     *
     * @param fromM 起始剩余距离（米）
     * @return 秒数；非法输入返回 0
     */
    fun secondsToCoverM(fromM: Double): Double {
        if (!fromM.isFinite() || fromM <= 0.0) return 0.0
        // 指数段与匀速段的分界：速度刚好等于下限时的高度。
        val switchHeightM = MIN_SPEED_M_PER_SECOND * REACTION_SECONDS
        if (fromM <= switchHeightM) return fromM / MIN_SPEED_M_PER_SECOND
        val exponentialSeconds = REACTION_SECONDS * kotlin.math.ln(fromM / switchHeightM)
        return exponentialSeconds + switchHeightM / MIN_SPEED_M_PER_SECOND
    }
}
