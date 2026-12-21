package com.spacetraveler.surface

/**
 * 大气两层的**高度交接曲线**：眼心天穹（D 层）⇄ 体心临边光晕（A 层）。
 *
 * ## 为什么需要这条曲线（BUG-0360 的成因）
 *
 * 这两层是**同一份大气**的两种几何表达，各自只在一种视角下成立：
 *
 * | 高度 | 谁成立 | 为什么 |
 * | --- | --- | --- |
 * | 眼在大气**内部**（贴地…60 km） | 眼心天穹 | 大气确实在各个方向包围着玩家 |
 * | 眼在大气**之上**（120 km 以上） | 体心临边光晕 | 此时"整个天空发蓝"是错的，只有行星边缘那一圈空气在发光 |
 *
 * 2026-12-11 之前这条边界是**硬切**（`ATMOSPHERIC_LAYER_MAX_ALTITUDE_M = 100 km`，
 * `SURFACE-LAYERS` 里能读到 `大气=关(>100km)`）：下降穿过 100 km 那一帧，窗内
 * 从"一颗没有大气的硬边球"跳到"整片蓝色"，而中途（曲壳带入口 ~985 km 到 100 km）
 * 这颗天体**一点大气都没有** —— 这正是"天体靠近的过程缺失"里最明显的一段。
 *
 * ## 为什么是 [FADE_START_M, FADE_END_M] 这一段
 *
 * - **60 km** 起淡出眼心天穹：地球 60 km 处的空气密度已 < 1e-4 × 海平面，天空本来就该
 *   从这一带开始变黑（中间层顶 85 km 之上再无可见散射）；再高就一定是"太空被染色"。
 * - **120 km** 收干净：卡门线（100 km）之上，任何"包住眼睛的蓝球"都是错的。
 * - 两段共用同一个窗口，于是 `dome + limb ≡ 1`：**总大气不消失、也不加倍**，
 *   只是从"以眼为心"换成"以天体为心"。这是本文件唯一的不变式。
 *
 * ## 只依赖离地高度
 *
 * 输入是**离脚下接触面**的高度（米，盆地/海面已扣掉地形高度，见
 * `SurfaceContact`），不是海拔、不是眼到球心距离。两者在深盆地差 2 km 量级，
 * 而这条曲线的两端（60 / 120 km）都远离这一量级，所以口径差异不会改变判定。
 */
object AtmosphereLayerFade {

    /** 眼心天穹开始淡出的离地高度（米）。 */
    const val FADE_START_M = 60_000.0

    /** 眼心天穹完全消失 / 体心光晕完全成立的离地高度（米）。 */
    const val FADE_END_M = 120_000.0

    /**
     * 眼心天穹（天空穹顶 / 云穹顶 / 空气透视）的强度（0–1）。
     *
     * @param eyeAboveGroundM 眼离脚下接触面的高度（米；负数按 0 处理）
     * @return 1 = 全强度（贴地那一档）；0 = 完全收起（太空）
     */
    fun domeStrength01(eyeAboveGroundM: Double): Float {
        if (!eyeAboveGroundM.isFinite()) return 0f
        if (eyeAboveGroundM <= FADE_START_M) return 1f
        if (eyeAboveGroundM >= FADE_END_M) return 0f
        return (1.0 - smoothStep01((eyeAboveGroundM - FADE_START_M) / (FADE_END_M - FADE_START_M))).toFloat()
    }

    /**
     * 体心临边光晕（A 层）的强度（0–1）。
     *
     * 与 [domeStrength01] **互补**：同一高度上两者之和恒为 1。
     *
     * @param eyeAboveGroundM 眼离脚下接触面的高度（米）
     * @return 0 = 不画（贴地：那一圈会被自己的地形挡住，画了只是地平线上一道假亮线）；
     *   1 = 全强度（太空）
     */
    fun limbStrength01(eyeAboveGroundM: Double): Float {
        if (!eyeAboveGroundM.isFinite()) return 0f
        if (eyeAboveGroundM <= FADE_START_M) return 0f
        if (eyeAboveGroundM >= FADE_END_M) return 1f
        return smoothStep01((eyeAboveGroundM - FADE_START_M) / (FADE_END_M - FADE_START_M)).toFloat()
    }

    /** 一行读数（`SURFACE-LAYERS` 用）：`开(0.62)` / `关`。 */
    fun describe(eyeAboveGroundM: Double, hasAtmosphere: Boolean): String {
        if (!hasAtmosphere) return "无"
        val dome = domeStrength01(eyeAboveGroundM)
        val limb = limbStrength01(eyeAboveGroundM)
        return when {
            dome >= 1f -> "穹=1.00 晕=0.00"
            dome <= 0f -> "穹=0.00 晕=1.00"
            else -> "穹=${"%.2f".format(dome)} 晕=${"%.2f".format(limb)}"
        }
    }

    /**
     * 三次平滑（`3t² − 2t³`）：端点一阶导为 0，跨过两端时不会看到"起步一帧就跳"。
     *
     * 用平滑而不是线性：线性的斜率突变在下降段会表现为"蓝雾忽然开始变淡"，
     * 与这整条曲线要解决的"硬切"是同一类问题。
     */
    private fun smoothStep01(t: Double): Double {
        val clamped = t.coerceIn(0.0, 1.0)
        return clamped * clamped * (3.0 - 2.0 * clamped)
    }
}
