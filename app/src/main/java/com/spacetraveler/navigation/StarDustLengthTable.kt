package com.spacetraveler.navigation

import com.spacetraveler.drive.ThrottleTier
import kotlin.math.exp
import kotlin.math.ln
import com.spacetraveler.drive.ThrottleLever

/**
 * 星尘拖尾长度阶梯表：把「速度档 + 档内速度」映射成 **5 档离散长度**。
 *
 * ## 需求（负责人 2026-11-05 原话）
 *
 * > 低速档星尘轨迹最大长度缩短为当前的 1/3，并且按速度档位做星尘长度分级，
 * > 星尘轨迹长度随机分布，随机概率随速度变化……分为 5 档长度(1/2/3/4/5)，
 * > 最低档只有 1 个星点，无尾拖长度为 0。速度越快，高长度的星尘轨迹出现概率越高……
 * > 速度档每增加一档，星尘长度都增加一阶。比如，低速档时 1 档长度为 0 只有星点、
 * > 5 档长度为 10（当前最大值的 1/3）；行星系巡航档 1 档为 11、5 档为 20；
 * > 行星系跃迁档 1 档为 21、5 档为 30；其他档位以此类推。
 *
 * ## 单位与取值（为什么是这些数）
 *
 * 需求里的 `0 / 10 / 11 / 20 / 21 / 30` 是**长度单位**，不是米。取
 *
 * ```
 * 1 单位 = LENGTH_UNIT_M = 0.03 m
 * ```
 *
 * 于是"低速档 5 档 = 10 单位 = **0.30 m**"，恰好是旧上限 `MAX_STREAK_LENGTH_M = 0.9 m`
 * 的 1/3 —— 这就是需求里的"缩短为当前的 1/3"。
 *
 * | 档位（`ThrottleTier`） | 档序号 | 1 档 | 5 档 | 物理长度（1→5 档） |
 * | --- | --- | --- | --- | --- |
 * | `SUBLIGHT` 亚光速 | 0 | 0（只有星点） | 10 | `0.006` → **0.30 m** |
 * | `SUPERCRUISE` 行星系超巡 | 1 | 10 | 20 | `0.30` → **0.60 m** |
 * | `JUMP_STELLAR` 恒星际跃迁 | 2 | 20 | 30 | `0.60` → **0.90 m** |
 * | `JUMP_SECTOR` 星区跃迁 | 3 | 30 | 40 | `0.90` → **1.20 m** |
 * | `JUMP_GALACTIC` 星系内跃迁 | 4 | 40 | 50 | `1.20` → **1.50 m** |
 * | 更高的跃迁档（4 档） | 5 | 50 | 60 | `1.50` → **1.80 m**（封顶） |
 *
 * 与需求原文的两处**有意的简化**（原文允许"简化计算"）：
 *
 * 1. 需求把每档写成 `11–20`、`21–30`（跨 10 个单位、起点 +1）。这里改成 `10–20`、`20–30`，
 *    让相邻两档在边界上**接住**（`a 档 5 档 == b 档 1 档`），这正是"每升一档、长度增加一阶"
 *    的直接含义。差额是 1 个单位 = **3 cm**，肉眼不可分辨。
 * 2. 5 个档位在 10 个单位里等距（每档 2.5 单位），因为需求只钉住了两端（0 与 10）。
 *
 * ## 为什么用"分位"分配长度档，而不是每帧抽随机数
 *
 * 每颗粒子在出生时拿到一个固定的**长度分位** `u ∈ [0,1)`（见 `StarDustField`），
 * 它的长度档 = "累计概率第一次超过 `u` 的那一档"。这叫**分层抽样**：
 *
 * - 比例**精确**等于目标分布（不是近似，也不会因样本少而抖）；
 * - 分布随速度平移时，只有跨过边界的那几颗换档 ⇒ 长度随速度**平滑**增长，不会每帧乱跳；
 * - 每帧零随机数开销（只在出生时取 5 次）。
 *
 * 这正是渲染里常用的 stratified sampling，替掉"每颗每帧独立抽样"就能避免闪烁。
 *
 * ## 分布形状
 *
 * 以 `center = 1 + 4 × motion` 为中心的截断高斯（`LEVEL_SPREAD = 0.9`）：
 *
 * | 档内运动量 | 结果 |
 * | --- | --- |
 * | `motion = 0`（刚起步 / 停住） | 几乎全是 1 档 ⇒ **只有星点**，与需求一致 |
 * | `motion = 0.5`（档内中速） | 以 3 档为中心、两侧对称 |
 * | `motion = 1`（档内顶速） | 几乎全是 5 档 |
 *
 * 三个可断言的性质（`StarDustLengthTableTest` 锁住）：
 * 1. `P(1 档) ` 随运动量**单调下降**；`P(5 档)` 随运动量**单调上升**；
 * 2. 每个 `motion` 下五个概率都 > 0（低档不会"绝迹"，否则混排感消失）；
 * 3. 概率和为 1（`±1e-5`）。
 */
object StarDustLengthTable {
    internal fun interpolatedLengthMeters(jump: Float, level: Int): Float {
        val tiers = ThrottleTier.jumpTiers
        val index = jump.coerceIn(0f, tiers.size.toFloat())
        val lower = index.toInt()
        val a = if (lower == 0) lengthMeters(ThrottleTier.SUPERCRUISE, level)
            else shearLengthMeters(tiers[lower - 1], level)
        if (lower == tiers.size) return a
        return a + (shearLengthMeters(tiers[lower], level) - a) * (index - lower)
    }


    /** 长度档数（需求指定 5 档）。 */
    const val LEVEL_COUNT = 5

    /**
     * 长度阶梯的最高档序号（见 [tierIndex]）。
     *
     * 5 对应"星系内跃迁"：再往上的档位拖尾不再更长（1.80 m 已经接近舱内视野的极限）。
     */
    const val MAX_TIER_INDEX = 5

    /**
     * 一个"长度单位"对应多少米。
     *
     * 0.03 m：使亚光速档的 5 档 = 10 单位 = 0.30 m = 旧上限 0.9 m 的 1/3（需求原话）。
     * 改它会整体缩放所有档位，**不要**为了"某档更长"单独改它 —— 改 [UNITS_PER_LEVEL] 才是。
     */
    const val LENGTH_UNIT_M = 0.03f

    /** 相邻两个长度档之间差多少单位。5 档均分一个档位的 10 个单位 ⇒ 2.5。 */
    const val UNITS_PER_LEVEL = 2.5f

    /** 每升一个速度档，长度整体增加多少单位（= 0.30 m）。 */
    const val UNITS_PER_TIER = 10f

    /**
     * 1 档（0 单位）的物理长度（米）。
     *
     * 需求："最低档只有 1 个星点，无尾拖长度为 0"。真正的 0 长度会被网格层当退化三角形丢掉
     * （`createStarDustMeshModel` 的 `DEGENERATE_SQUARED_M`），所以给一个"可见星点"的极小值：
     * 0.006 m 在 2 m 距离上不足 1 像素长，但远大于退化阈值，光栅化后就是一个点。
     */
    const val STAR_DOT_LENGTH_M = 0.006f

    /**
     * 截断高斯的宽度（单位：长度档）。
     *
     * 0.9：`motion = 0.5` 时 1/5 档仍各占约 4%，读起来是"长短混排"而不是"整齐的三档"。
     * 调到 0.4 会变成几乎只有相邻两档（太整齐）；调到 1.5 时 `motion = 0` 也会出现 5 档长条，
     * 与"低速档最长只有 0.3 m"的观感冲突。
     */
    private const val LEVEL_SPREAD = 0.9f

    /**
     * 档位序号（长度阶梯用）。
     *
     * 与需求里的"速度档每增加一档，长度增加一阶"一一对应：
     * 亚光速 0、行星系超巡 1、第一个跃迁档 2，往后每档 +1。
     *
     * ## 为什么封顶在 [MAX_TIER_INDEX]
     *
     * 2026-11-15 跃迁档从 4 个扩到 8 个（按距离分级）。如果让"每档 +1"一路推到
     * 第 8 个跃迁档，5 档星尘会到 `9 × 10 + 10 = 100` 单位 = **3 m**，
     * 在舱内 1–2 m 的距离上等于整块屏幕被拉丝糊住 —— 那是遮挡，不是速度感。
     * 所以顶阶之后不再增长：最快的几档共用同一个最长拖尾。
     *
     * @param tier 飞行速度档
     */
    fun tierIndex(tier: ThrottleTier): Int = tier.ordinal.coerceAtMost(MAX_TIER_INDEX)

    /**
     * 某一档速度、某一个长度档对应的拖尾长度（米）。
     *
     * @param tier 飞行速度档
     * @param level 长度档 `1..5`（超出会被夹紧，不抛异常 —— 调用方在渲染热路径上）
     * @return 长度（米）；1 档且档序号为 0 时返回 [STAR_DOT_LENGTH_M]
     */
    fun lengthMeters(tier: ThrottleTier, level: Int): Float {
        val clampedLevel = level.coerceIn(1, LEVEL_COUNT)
        val units = tierIndex(tier) * UNITS_PER_TIER + (clampedLevel - 1) * UNITS_PER_LEVEL
        return if (units <= 0f) STAR_DOT_LENGTH_M else units * LENGTH_UNIT_M
    }

    /** 该档位可能出现的最长拖尾（米），即 5 档的长度。 */
    fun maxLengthMeters(tier: ThrottleTier): Float = lengthMeters(tier, LEVEL_COUNT)

    /**
     * 疾驰档（`tier ≥ JUMP_SECTOR`）的光束最长长度（米）。
     *
     * ## 与普通拖尾的区别
     *
     * 普通拖尾最多 1.80 m（见 [MAX_TIER_INDEX]）：它要在"盘内巡航"里读成拖尾，
     * 太长就成了遮挡。疾驰档不一样 —— 那一段窗外**没有天球**，光束是画面里唯一的内容，
     * 所以直接拉到"能穿过整个窗"的量级（2.4 → 7.2 m），并且**1 档也长**
     * （需求："以天球已有光点其实生成直线光束表示星辰快速后掠"）。
     *
     * 表按"档位序号 - 第一个疾驰档"索引，越界夹到两端；低于疾驰档返回 0（= 不启用）。
     *
     * @param tier 飞行速度档
     */
    fun shearMaxLengthMeters(tier: ThrottleTier): Float {
        val index = tier.ordinal - ThrottleTier.JUMP_SECTOR.ordinal
        if (index < 0) return 0f
        return SHEAR_MAX_LENGTH_M[index.coerceAtMost(SHEAR_MAX_LENGTH_M.size - 1)]
    }

    /**
     * 疾驰档某一长度档的光束长度（米）。
     *
     * 1 档也保留一半长度（0.5 × 最长），因为疾驰档里"只有星点"读不出速度感；
     * 5 档就是 [shearMaxLengthMeters]。低于疾驰档时退回普通 [lengthMeters]。
     *
     * @param tier 飞行速度档
     * @param level 长度档 `1..5`（超出夹紧）
     */
    fun shearLengthMeters(tier: ThrottleTier, level: Int): Float {
        val maxLength = shearMaxLengthMeters(tier)
        if (maxLength <= 0f) return lengthMeters(tier, level)
        val clampedLevel = level.coerceIn(1, LEVEL_COUNT)
        val fraction = 0.5f + 0.5f * (clampedLevel - 1) / (LEVEL_COUNT - 1)
        return maxLength * fraction
    }

    /**
     * 疾驰档各档的光束最长长度（米），索引 0 = `JUMP_SECTOR`。
     *
     * 逐档 +0.8 m：0.8 m 在 2–8 m 的窗内距离上都是"看得见的差别"，
     * 又不至于让顶档的光束长到穿出整个星尘体积（那会读成"整块屏幕被划花"）。
     */
    private val SHEAR_MAX_LENGTH_M = floatArrayOf(
        2.4f, // JUMP_SECTOR
        3.2f, // JUMP_GALACTIC
        4.0f, // JUMP_INTERGALACTIC
        4.8f, // JUMP_GROUP
        5.6f, // JUMP_CLUSTER
        6.4f, // JUMP_SUPERCLUSTER
        7.2f, // JUMP_OBSERVABLE
    )

    /**
     * **档内**速度比例 `0..1`：滑块从本档零速点到顶速时，它从 0 走到 1。
     *
     * ## 为什么不用"全局速度 ÷ 巡航速度"
     *
     * 超巡上限是 200.1c，全局归一化在进入这一档的第一秒就饱和成 1.0 ——
     * 于是"档内再加速，长拖尾比例上升"完全看不出来，与需求
     * "在每档速度下，速度快，低档星尘出现概率越低"冲突。
     *
     * 有下限的档位（超巡 / 三个跃迁档）用**对数**映射，因为推力杆本身就是对数映射
     * （`ThrottleLever.forwardSpeedKmPerSecond`）：这样"杆推一半 = 长度档也到一半"，
     * 观感与手感一致。亚光速下限是 0（对数发散），改用线性。
     *
     * @param tier 飞行速度档
     * @param speedKmPerSecond 当前速度（km/s，取模，后退也算"在动"）
     * @return 档内比例 `0..1`
     */
    fun speedFraction(tier: ThrottleTier, speedKmPerSecond: Float): Float {
        if (!(speedKmPerSecond > 0f) || !speedKmPerSecond.isFinite()) return 0f
        val band = tier.speedBandKmPerSecond()
        val speed = speedKmPerSecond.toDouble()
        if (band.min <= 0.0) {
            return (speed / band.max).toFloat().coerceIn(0f, 1f)
        }
        if (speed <= band.min) return 0f
        val ratio = ln(speed / band.min) / ln(band.max / band.min)
        return ratio.toFloat().coerceIn(0f, 1f)
    }

    /**
     * 五个长度档的出现概率（`motion` = 档内运动量 `0..1`）。
     *
     * 分布形状见类注释；返回数组下标 0 对应 1 档。
     *
     * @param motion 档内运动量 `0..1`（速度比例与转向比例取大者；见 `StarDustField.advance`）
     */
    fun levelWeights(motion: Float): FloatArray {
        // 热路径上不允许抛异常：NaN / Infinity 一律按"刚起步"处理（最保守的长度）
        val safeMotion = if (motion.isFinite()) motion.coerceIn(0f, 1f) else 0f
        val center = 1f + (LEVEL_COUNT - 1) * safeMotion
        val weights = FloatArray(LEVEL_COUNT)
        var total = 0f
        for (index in 0 until LEVEL_COUNT) {
            val distance = (index + 1) - center
            val weight = exp(-(distance * distance) / (2f * LEVEL_SPREAD * LEVEL_SPREAD))
            weights[index] = weight
            total += weight
        }
        if (total <= 0f) {
            weights.fill(1f / LEVEL_COUNT)
            return weights
        }
        for (index in weights.indices) weights[index] /= total
        return weights
    }

    /**
     * 累计概率（长度 `LEVEL_COUNT`），给"分位 → 长度档"用。
     *
     * 单独给出是因为 [StarDustField] 每帧要按 160 颗粒子的分位查表：
     * 累计值只需算一次，逐颗比较是 5 次浮点比较。
     */
    fun cumulativeWeights(motion: Float): FloatArray {
        val weights = levelWeights(motion)
        val cumulative = FloatArray(LEVEL_COUNT)
        var running = 0f
        for (index in weights.indices) {
            running += weights[index]
            cumulative[index] = running
        }
        cumulative[LEVEL_COUNT - 1] = 1f
        return cumulative
    }

    /**
     * 按分位取长度档（分层抽样）。
     *
     * @param quantile 该粒子固定的分位 `[0,1)`（出生时一次取定）
     * @param cumulative [cumulativeWeights] 的结果
     * @return 长度档 `1..5`
     */
    fun levelOfQuantile(quantile: Float, cumulative: FloatArray): Int {
        val safeQuantile = if (quantile.isFinite()) quantile else 0f
        val u = safeQuantile.coerceIn(0f, 0.9999999f)
        for (index in cumulative.indices) {
            if (u < cumulative[index]) return index + 1
        }
        return LEVEL_COUNT
    }
}
