package com.spacetraveler.universe

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow

/**
 * 行星的**统计形状**：一个行星系里有几颗、各自的周期与半径是多少。
 *
 * ## 为什么这些数是"近似"而不是"原表"
 *
 * 最理想的做法是直接照抄 Hsu et al. (2019) Table 2 的 130 个分箱出现率。
 * 实际取过：VizieR 两次 504，IOP 论文网页版把**中位数整列丢了**（只剩带 `<` 的上限值）。
 * 所以本项目改用**显式近似**：形状对（小行星远多于巨行星、周期在对数上大致平坦），
 * 数值不等于任何一张原表。**注释与文档都标明这一点**，不能对外说成观测值。
 *
 * 详见 `docs/design/celestial-generation-research.md` §4.3、
 * `docs/design/celestial-generation-params.md` §2。
 *
 * ## 为什么只抽"周期 + 半径"，不抽轨道半径
 *
 * 观测分布本来就是按周期分箱的；轨道半长轴由开普勒第三定律从周期算出来，
 * 天然自洽，不会出现"两颗行星撞在一起"的组合。
 */
object PlanetOccurrence {

    /**
     * 每颗恒星的平均行星数。
     *
     * 近似值。真实 FGK 星在 500 天内的可探测行星平均约 1–2 颗；
     * 这里取 2.2 是为了"每个行星系都有东西看"。
     * **玩法优先的偏差**，不是观测数据。
     */
    const val MEAN_PLANETS_PER_STAR = 2.2

    /**
     * 行星数下限。
     *
     * **已拍板（2026-11-01）：保底 1 颗。** 真实的空系统会让"跃迁过去什么都没有"，
     * 对一个观光游戏是负收益。这个 clamp 把"至少 1 颗"的比例抬到 100%，
     * 是**有意的偏差**，调参时不要当成 bug。
     */
    const val MIN_PLANETS = 1

    /** 行星数上限。8 颗以上在一屏里排不开（沿用旧值）。 */
    const val MAX_PLANETS = 8

    /** 周期下界（日）。0.5 天 ≈ 贴着恒星飞，再近会被潮汐撕裂。 */
    const val MIN_PERIOD_DAYS = 0.5

    /** 周期上界（日）。5000 天 ≈ 13.7 年，再远的行星一辈子看不到几圈。 */
    const val MAX_PERIOD_DAYS = 5000.0

    /**
     * 相邻行星的最小周期比。
     *
     * 1.25 是"轨道不重叠"的粗略下限（真实稳定性要算 Hill 半径，对观光游戏是过度设计）。
     * 比这更小的会被丢弃 —— 这才是实际行星数低于 [MEAN_PLANETS_PER_STAR] 的主要原因。
     */
    const val MIN_PERIOD_RATIO = 1.25

    /** 岩质档的抽中权重（0.4–2.5 R⊕）。 */
    const val ROCKY_BUCKET_WEIGHT = 0.80

    /** 海王星档的抽中权重（2.5–6 R⊕）。气巨占剩下的 0.05。 */
    const val NEPTUNIAN_BUCKET_WEIGHT = 0.15

    /** 岩质档半径范围（地球半径）。下限约水星，上限略高于地球。 */
    const val ROCKY_MIN_RADIUS_EARTH = 0.4
    const val ROCKY_MAX_RADIUS_EARTH = 2.5

    /** 海王星档半径范围（地球半径）。 */
    const val NEPTUNIAN_MIN_RADIUS_EARTH = 2.5
    const val NEPTUNIAN_MAX_RADIUS_EARTH = 6.0

    /** 气巨档半径范围（地球半径）。上限 13 已接近低质量褐矮星。 */
    const val GIANT_MIN_RADIUS_EARTH = 6.0
    const val GIANT_MAX_RADIUS_EARTH = 13.0

    /**
     * 抽一个行星系的行星数量。
     *
     * 泊松抽样（Knuth 算法），再 clamp 到 [MIN_PLANETS]…[MAX_PLANETS]。
     *
     * @param random 已播种的随机源（按 `1 + 泊松样本` 次调用消耗 —— 次数随结果变，
     *   但结果本身仍然确定：同一个种子永远得到同一个数量）
     */
    internal fun samplePlanetCount(random: SplitMix64): Int {
        val limit = exp(-MEAN_PLANETS_PER_STAR)
        var sample = 0
        var cumulative = 1.0
        do {
            sample++
            cumulative *= random.nextDouble()
        } while (cumulative > limit)
        return (sample - 1).coerceIn(MIN_PLANETS, MAX_PLANETS)
    }

    /**
     * 抽一个轨道周期（日），对数均匀。
     *
     * 为什么用对数均匀：真实分布在对数周期上大致平坦（每个"十年"里的行星数相近），
     * 线性均匀会把所有行星都堆在几万天那一端。
     *
     * @param random 已播种的随机源（按 1 次调用消耗）
     */
    internal fun samplePeriodDays(random: SplitMix64): Double {
        val logMin = log10(MIN_PERIOD_DAYS)
        val logMax = log10(MAX_PERIOD_DAYS)
        return 10.0.pow(logMin + random.nextDouble() * (logMax - logMin))
    }

    /**
     * 抽一个行星半径（地球半径）。
     *
     * 先按档抽权重（岩质 0.80 / 海王星 0.15 / 气巨 0.05），档内对数均匀。
     * **必须先抽半径再定类型**，反过来会形成"类型决定半径区间、半径决定类型"的循环依赖。
     *
     * @param random 已播种的随机源（按 2 次调用消耗：一次选档、一次档内取位置）
     */
    internal fun sampleRadiusEarth(random: SplitMix64): Double {
        val bucketRoll = random.nextDouble()
        val (min, max) =
            when {
                bucketRoll < ROCKY_BUCKET_WEIGHT -> ROCKY_MIN_RADIUS_EARTH to ROCKY_MAX_RADIUS_EARTH
                bucketRoll < ROCKY_BUCKET_WEIGHT + NEPTUNIAN_BUCKET_WEIGHT ->
                    NEPTUNIAN_MIN_RADIUS_EARTH to NEPTUNIAN_MAX_RADIUS_EARTH
                else -> GIANT_MIN_RADIUS_EARTH to GIANT_MAX_RADIUS_EARTH
            }
        val logMin = log10(min)
        val logMax = log10(max)
        return 10.0.pow(logMin + random.nextDouble() * (logMax - logMin))
    }

    /**
     * 半径 → 类型。边界与 `universe-generation.md` §3.3 的表一致。
     *
     * ⚠️ **永远不返回 `DWARF_PLANET`**：矮行星是天文学分类（行星的引力主导权），
     * 不是尺寸分类 —— 谷神星 0.074 R⊕、冥王星 0.187 R⊕ 按半径都会落进
     * `TERRESTRIAL`，但它们不是行星。所以这一档只能由手写 / 真实数据来源显式标出。
     * 程序化生成器产出的天体**一律是行星**（与"生成器只产到行星一级"的既有口径一致）。
     *
     * @param radiusEarth 半径（地球半径）
     */
    fun kindOfRadiusEarth(radiusEarth: Double): PlanetKind =
        when {
            radiusEarth < 1.5 -> PlanetKind.TERRESTRIAL
            radiusEarth < 2.5 -> PlanetKind.SUPER_EARTH
            radiusEarth < 6.0 -> PlanetKind.ICE_GIANT
            else -> PlanetKind.GAS_GIANT
        }

    /**
     * 反照率，**由半径档给出，不单独抽**。
     *
     * 为什么要这样：反照率单独随机的话，会出现"气态巨行星拿到 0.3 的岩石反照率"这种
     * 自相矛盾的组合。冰面的高反照率（0.6）留给地表层按温度再补。
     *
     * @param radiusEarth 半径（地球半径）
     */
    fun albedoOfRadiusEarth(radiusEarth: Double): Double =
        if (radiusEarth < GIANT_MIN_RADIUS_EARTH) PlanetModel.ALBEDO_ROCKY else PlanetModel.ALBEDO_GAS_GIANT
}
