package com.spacetraveler.universe

/**
 * 停靠表演的**刹车滑行**：白光散去那一帧到停稳之间，结构占的角径怎么长。
 *
 * ## 它是什么（负责人 2026-11-16 澄清）
 *
 * > 抵达时增加的全角 10 度，是指为视场最大角度预留 10 度用于表演飞船跃迁"刹车"向前滑行靠近天体，
 * > 不是最终此天体占据的视场角度。
 *
 * 所以终值是**停稳角径**（[SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG] = 30° 半角 / 60° 全角），
 * 起始值是 `终值 − 10°/2`（= 25° 半角 / 50° 全角）。这两个数、以及 4 s 的时长，
 * **只有一份来源** —— 本对象不再复制常数字面量，全部从 [SystemSkyLayout] 读。
 *
 * ## 为什么单独一个对象
 *
 * 行星系的中央天体、停靠的星系模型、停靠的星系团构图，三者的"要画多大"必须是同一条曲线；
 * 各写一份 `lerp` 迟早会在某一条路径上算成"从 0 长到 60°"或者"忘了收尾永远在长"。
 * 纯函数 ⇒ JVM 可测（模拟器 Stage 帧循环头姿静止时只有约 1 Hz，靠截图看边界必然错过，KB C31）。
 */
object DockingSweep {

    /** 刹车滑行时长（秒）：白光散去 → 停稳。 */
    const val SECONDS = 4.0

    /** 起始半角（度）：白光散去那一帧。见 [SystemSkyLayout.sweepStartHalfAngleDeg]。 */
    val startHalfAngleDeg: Float =
        SystemSkyLayout.sweepStartHalfAngleDeg(SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG)

    /** 停稳半角（度）：滑行结束。 */
    val finalHalfAngleDeg: Float = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG

    /**
     * 本帧应占的半角（度）。
     *
     * 曲线取 `easeOut`（开头快、结尾慢）：读起来是"飞船急刹后还在滑，越滑越慢"，
     * 而不是"结构在原地匀速放大"。与 [ArrivalApproach.easeOut] 同一个形状，
     * 但那条是观测距的插值（AU），不能直接复用。
     *
     * @param elapsedSeconds 白光散去之后经过的秒数；负数按 0 处理，超过 [SECONDS] 按终值
     * @return 半角（度），落在 `[startHalfAngleDeg, finalHalfAngleDeg]`
     */
    fun halfAngleDegAt(elapsedSeconds: Float): Float {
        val progress = progressAt(elapsedSeconds)
        val eased = 1f - (1f - progress) * (1f - progress)
        return startHalfAngleDeg + (finalHalfAngleDeg - startHalfAngleDeg) * eased
    }

    /**
     * 滑行进度（`0..1`）。
     *
     * @param elapsedSeconds 经过的秒数；非有限值按 0（不要在 NaN 上做比较）
     */
    fun progressAt(elapsedSeconds: Float): Float {
        if (!elapsedSeconds.isFinite()) return 0f
        return (elapsedSeconds / SECONDS.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * 滑行是否已经结束。
     *
     * 组合根用它决定"还要不要每帧重算角径" —— 结束后角度恒定，
     * 再算下去只是每帧一次无意义的除法。
     *
     * @param elapsedSeconds 经过的秒数
     */
    fun isFinished(elapsedSeconds: Float): Boolean =
        progressAt(elapsedSeconds) >= 1f
}
