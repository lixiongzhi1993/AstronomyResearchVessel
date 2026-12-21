package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.DeterministicRandom
import kotlin.math.max
import kotlin.math.min
import com.spacetraveler.drive.TierController

/**
 * 逼近调度的相位。
 *
 * ```
 * CRUISE ──进入触发视界──▶ APPROACH ──时间预算走完──▶ PERFORMANCE ──5..10 s 走完──▶ DONE
 * ```
 *
 * 与 [WarpPhase] 的分工：那个是**跃迁时间线**（对齐 / 充能 / 抵达），
 * 这个是**抵达前的最后一段**（调速 / 表演）。两者正交：`APPROACH` 与 `PERFORMANCE`
 * 都发生在 [WarpPhase.TRANSIT] 里。
 *
 * @property labelZh 中文名（日志 / HUD 用）
 */
enum class ApproachPhase(val labelZh: String) {

    /** 没接管：速度按杆位走（现状）。 */
    CRUISE("巡航"),

    /** 接管：按剩余距离与时间预算反推速度，把"还有多久到"控制住。 */
    APPROACH("逼近"),

    /** 停止前进，只放表演（贴脸 / 光斑 / 白闪）。**到站门在这段里关着**。 */
    PERFORMANCE("表演"),

    /** 调度结束：交回时间线，让 `WarpTransit` 判到站。 */
    DONE("完成"),
    ;

    /** 是否正由调度器接管（`APPROACH` / `PERFORMANCE`）。 */
    val isControlling: Boolean get() = this == APPROACH || this == PERFORMANCE
}

/**
 * 一次逼近的**时间预算**（一条航段锁一次，不重抽）。
 *
 * ## 为什么是随机的
 *
 * 需求 3 的原话是"10 到 100 秒随机"与"5 到 10 秒（数值随机）"。固定值会让每次跃迁
 * 的节奏一模一样 —— 玩家飞到第三个目标就会发现"每次都这样"，戏剧性变成机械感。
 *
 * ## 为什么加载提前量单列
 *
 * 目标天体是抵达后才摊出来的（`ArrivalBodyPreload`），加载要**提前**开始，
 * 但它不该串行占掉飞行时间。所以它只进入"触发视界"的计算（[WarpApproachPlanner.shouldBegin]），
 * 不进速度闭环。
 *
 * @param transitSeconds 飞行段时长（秒，`APPROACH` 的预算）
 * @param performanceSeconds 表演段时长（秒，`PERFORMANCE` 的预算）
 * @param loadLeadSeconds 目标加载提前量（秒）；`0` = 不等加载
 */
data class ApproachBudget(
    val transitSeconds: Double,
    val performanceSeconds: Double,
    val loadLeadSeconds: Double = 0.0,
) {
    init {
        require(transitSeconds >= 0.0) { "飞行段时长不能为负（现在是 $transitSeconds s）" }
        require(performanceSeconds >= 0.0) { "表演段时长不能为负（现在是 $performanceSeconds s）" }
        require(loadLeadSeconds >= 0.0) { "加载提前量不能为负（现在是 $loadLeadSeconds s）" }
    }

    /** 触发视界用的总时长（秒）：加载 + 飞行 + 表演。 */
    val totalSeconds: Double get() = loadLeadSeconds + transitSeconds + performanceSeconds
}

/**
 * 一次逼近的**运行时状态**（不可变；每帧由 [WarpApproachPlanner.advance] 换一个新值）。
 *
 * @param budget 本航段锁定的预算
 * @param phase 当前相位
 * @param transitSecondsLeft `APPROACH` 剩余秒；速度被上限卡住时**不递减**（见 [WarpApproachPlanner.advance]）
 * @param performanceSecondsLeft `PERFORMANCE` 剩余秒
 */
data class ApproachRun(
    val budget: ApproachBudget,
    val phase: ApproachPhase,
    val transitSecondsLeft: Double,
    val performanceSecondsLeft: Double,
) {

    /**
     * 闭环里的"剩余时间"（秒）。
     *
     * `APPROACH` 时是 `飞行剩余 + 表演时长`：这样速度一直按"**表演结束时**刚好到站"来算，
     * 进入表演那一刻剩余行程正好等于表演时长（推导见 [WarpApproachPlanner.advance]）。
     */
    val remainingSeconds: Double
        get() =
            when (phase) {
                ApproachPhase.APPROACH -> transitSecondsLeft + budget.performanceSeconds
                ApproachPhase.PERFORMANCE -> performanceSecondsLeft
                else -> 0.0
            }

    /** 是否正在接管（见 [ApproachPhase.isControlling]）。 */
    val isControlling: Boolean get() = phase.isControlling
}

/**
 * 调度器每帧的输出。
 *
 * @param phase 本帧相位
 * @param targetSpeedKmPerSecond 本帧应该飞多快（km/s）；`null` = 不接管速度
 * @param downshiftTo 建议降到的档位；`null` = 不降档
 * @param performanceSecondsLeft 表演剩余秒（只有 `PERFORMANCE` 非空，视觉时间线拿它当时钟）
 */
data class ApproachCommand(
    val phase: ApproachPhase,
    val targetSpeedKmPerSecond: Double?,
    val downshiftTo: ThrottleTier?,
    val performanceSecondsLeft: Double?,
) {

    /** 本帧是否由调度器接管速度。 */
    val isControlling: Boolean get() = phase.isControlling && targetSpeedKmPerSecond != null

    companion object {
        /** 不接管（`CRUISE`）。 */
        val NONE = ApproachCommand(ApproachPhase.CRUISE, null, null, null)
    }
}

/**
 * **有目标跃迁、抵达前的逼近调度器**（纯函数，可 JVM 测）。
 *
 * ## 它解决什么
 *
 * 旧实现里"抵达前的 10 秒"既当退出窗口又当逼近时钟：剩余时间归零的那一帧直接降档，
 * 玩家看到的星系还没来得及靠近，白光就闪了。需求 2/3 把这一段拆成三件事：
 *
 * | 段 | 时长 | 谁驱动 |
 * | --- | --- | --- |
 * | 飞行（`APPROACH`） | 10–100 s（随机） | 本类：按剩余距离反推速度 |
 * | 表演（`PERFORMANCE`） | 5–10 s（随机） | 视觉时间线（`WarpApproachTimeline`） |
 * | 退出 / 捕获窗口 | 10 s | `WarpTransit`（本类不碰） |
 *
 * ## 速度闭环
 *
 * ```
 * v_required = p · D / (T_transit_left + T_perf)      // APPROACH
 * v_required = p · D / T_perf_left                    // PERFORMANCE
 * v          = clamp(v_required, 本档下限, 本段上限)
 * ```
 *
 * `p = ` [DECELERATION_PROFILE]（`2.0`）。`p = 1` 时 `v = D/T` 是匀速解（永不减速，
 * BUG-0106），所以必须大于 1；推导见该常量的注释。
 *
 * 用闭环而不是"开环算一次目标速度然后固定"，是因为加速度斜坡、帧率抖动、降档重标定
 * 都会让开环的结果差出几秒到几十秒，而且不可测。闭环每帧只做一次除法。
 *
 * ## 越界档：上限**跨档连续**（2026-11-15 负责人要求）
 *
 * 需求原话：
 *
 * > 在抵达目标自动降档阶段如果油门在"无限加速档位"，则此时速度上限是档位之间连续的，
 * > 并且实际速度根据目标加载、贴脸抵达表演时间的总和，**先定抵达时间，再根据时间
 * > 反计算速度**（避免过快抵达影响体验，或者到达时间太长玩家没耐心）。
 *
 * 所以越界档的上限不再是"上一档下限"（阶梯首尾相接之后那条已经没有余量了），
 * 而是**本段距离允许的最高速** `tierForDistance(d_leg).max`：它跨过整条阶梯，
 * 让 `D ÷ T` 反算出来的速度可以直接生效，档位随后由 [TierController] 自然补升。
 *
 * 这个上限同时也是"20 分钟横跨可观测宇宙"那条标定的**执行点**：45 Gly 的航段
 * 上限就是顶档 75.7 Mly/s，反算速度再大也压不上去。
 *
 * ## 表演期间到站门怎么关
 *
 * 本类不改 `WarpTransit`。`FlightSession` 在 `PERFORMANCE` 期间把
 * "到目标还剩多少秒"喂成 [ApproachRun.performanceSecondsLeft]（一个正数），
 * 于是 `WarpTransit` 的到站判定恰好在表演结束那一帧才成立。这样**两个时间线
 * 各管各的**，不需要把 10 秒窗口的语义改掉（那会挂一片既有测试）。
 */
object WarpApproachPlanner {

    /** 飞行段时长下限（秒）：需求 3 的"10 到 100 秒随机"。 */
    const val TRANSIT_MIN_SECONDS = 10.0

    /** 飞行段时长上限（秒）。 */
    const val TRANSIT_MAX_SECONDS = 100.0

    /** 表演段时长下限（秒）：需求 2 的"5 到 10 秒"。 */
    const val PERFORMANCE_MIN_SECONDS = 5.0

    /** 表演段时长上限（秒）。 */
    const val PERFORMANCE_MAX_SECONDS = 10.0

    /**
     * 顶档最高速（km/s）：越界档在没有给出"本段距离上限"时的兜底上限。
     *
     * 2026-11-15 起**不再有"突破到上一档下限"这一层**：阶梯首尾相接，
     * 上一档下限就等于本档上限，越界档的余量改由**本段距离**给出（见 [speedCapKmPerSecond]）。
     * 这条兜底只为"没传上限"的调用方（调试 / 单测）留一个确定值，
     * 它等于顶档上限，也就是**任何情况下都不会超过 20 分钟横跨宇宙**那条标定。
     */
    private val TOP_CEILING_KM_PER_SECOND: Double =
        ThrottleTier.JUMP_TOP_MAX_LY_PER_SECOND * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR

    /**
     * 判定"速度被上限卡住"的比例：`v_required >= cap × 该值` 就认为撞到上限。
     *
     * 0.999 而不是 1.0：闭环每帧一次除法，帧间抖动会让 `v_required` 在 cap 附近
     * 反复跨越；卡在边界上会让"飞行段时钟"一帧走一帧停，预算变成随机数。
     */
    const val CAPPED_RATIO = 0.999

    /** 闭环剩余时间的下限（秒）：避免除零；到这一步说明该进表演了。 */
    private const val MINIMUM_REMAINING_SECONDS = 1e-3

    /** 视为"已经到站"的剩余距离（光年）：浮点残渣不当成还在飞。 */
    private const val ARRIVAL_DISTANCE_LIGHT_YEARS = 1e-9

    /** 单步最大 dt（秒），与 `FlightDynamics.MAX_STEP_SECONDS` 同值。 */
    private const val MAX_STEP_SECONDS = 0.1

    /**
     * 由种子生成一份预算（同种子同预算，测试可复现）。
     *
     * @param seed 种子（`FlightSession` 用"目标 id 哈希 + 航段计数"给）
     * @param loadLeadSeconds 目标加载提前量（秒）
     */
    fun budgetFor(seed: Long, loadLeadSeconds: Double = 0.0): ApproachBudget {
        val random = DeterministicRandom(seed)
        val transit =
            TRANSIT_MIN_SECONDS +
                random.nextDouble() * (TRANSIT_MAX_SECONDS - TRANSIT_MIN_SECONDS)
        val performance =
            PERFORMANCE_MIN_SECONDS +
                random.nextDouble() * (PERFORMANCE_MAX_SECONDS - PERFORMANCE_MIN_SECONDS)
        return ApproachBudget(
            transitSeconds = transit,
            performanceSeconds = performance,
            loadLeadSeconds = max(loadLeadSeconds, 0.0),
        )
    }

    /** 开始一次逼近（相位 `APPROACH`，飞行时钟满格）。 */
    fun begin(budget: ApproachBudget): ApproachRun =
        ApproachRun(
            budget = budget,
            phase = ApproachPhase.APPROACH,
            transitSecondsLeft = budget.transitSeconds,
            performanceSecondsLeft = 0.0,
        )

    /**
     * 是否已到"该接管速度"的时候（**触发视界**）。
     *
     * 判据：`剩余距离 ≤ `[horizonLightYears]。由于那个视界正是"接管那一刻要求速度
     * 恰好等于本段上限"的距离，接管与减速都是连续的（BUG-0106）。
     *
     * ## 为什么上限由距离给，而不是由当前档给（2026-11-15 改）
     *
     * 旧实现用"当前档的上限"算视界。档位改为按距离分级之后，远处的航段会在
     * 起跳后几秒内升到"这段距离该有的那一档"，而**这一段最多能跑多快**由距离定
     * （[com.spacetraveler.drive.ThrottleTier.tierForDistance]）。若仍按"当前档"
     * 判视界，起跳那一刻档位还停在最低跃迁档，视界只有几十光年，于是
     * 45 Gly 的航段会一路裸飞到终点前几十光年才接管 —— 全程没有任何减速准备。
     *
     * 反过来，用距离上限判视界又会让**中短航段**（上限约为 `d / 60 s`）在
     * 起跳瞬间就进入接管。这不是缺陷：那一段本来就该用 `d / 预算` 的速度飞完，
     * 上下只差一个预算因子（详见 [command] 的闭环）。
     *
     * ## 为什么这里**不看越界档**
     *
     * 突破上限只是刹车包络，不是可达巡航速度（2026-11-15 实测：按越界档算视界，
     * `JUMP_SYSTEM` 被放大 700 倍，330 kly 外就接管，而档位还在最低档，
     * 速度只能爬到 34 ly/s，预算时钟冻在 99.5 s，跃迁永远到不了站）。
     *
     * @param distanceLy 到目标剩余距离（光年，`<= 0` 视为已到站）
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）；
     *   非有限值 / `<= 0` 时退回顶档上限
     * @param budget 本航段预算
     */
    fun shouldBegin(
        distanceLy: Double,
        ceilingKmPerSecond: Double,
        budget: ApproachBudget,
    ): Boolean {
        if (budget.totalSeconds <= 0.0) return false
        if (distanceLy <= ARRIVAL_DISTANCE_LIGHT_YEARS) return true
        val horizon = horizonLightYears(ceilingKmPerSecond, budget)
        if (horizon <= 0.0) return false
        return distanceLy <= horizon
    }

    /**
     * 本帧的速度上限（km/s）。
     *
     * | 油门 | 上限 | 含义 |
     * | --- | --- | --- |
     * | 行程内 | `min(本档上限, 本段上限)` | 玩家没要加速，档位就是上限 |
     * | 越界档 | `max(本档上限, 本段上限)` | **档位之间连续**：不受本档区间限制，只受本段距离限制 |
     *
     * 越界档那一条就是负责人 2026-11-15 说的"在抵达目标自动降档阶段，如果油门在
     * 无限加速档位，则此时速度上限是档位之间连续的"。它让 [command] 反算出来的
     * `距离 ÷ 剩余时间` 能一路超过当前档区间，而不必先等玩家把档位升上去 ——
     * 档位随后由 [TierController] 按"速度已超过本档上限"自然补升。
     *
     * @param tier 当前档位
     * @param overdrive 油门是否在越界档
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）；缺省 = 顶档上限
     */
    fun speedCapKmPerSecond(
        tier: ThrottleTier,
        overdrive: Boolean,
        ceilingKmPerSecond: Double = TOP_CEILING_KM_PER_SECOND,
    ): Double {
        val bandMax = tier.speedBandKmPerSecond().max
        val ceiling = sanitizeCeiling(ceilingKmPerSecond)
        return if (overdrive) max(bandMax, ceiling) else min(bandMax, ceiling)
    }

    /** 上限的合法化：非有限 / 非正数一律退回顶档上限（调用方不必自己判）。 */
    private fun sanitizeCeiling(ceilingKmPerSecond: Double): Double =
        if (ceilingKmPerSecond.isFinite() && ceilingKmPerSecond > 0.0) {
            ceilingKmPerSecond
        } else {
            TOP_CEILING_KM_PER_SECOND
        }

    /**
     * 逼近的**减速剖面系数** `p`：要求速度 = `p × 剩余距离 ÷ 剩余时间`。
     *
     * ## 为什么不是 1（2026-11-15 修正，BUG-0106）
     *
     * `p = 1` 时 `v = D / T` 是**中性解**：飞船以这个速度前进时 `D` 与 `T` 同比例减少，
     * 比值恒等于起飞那一刻的值 ⇒ **整段匀速、从不减速**。实测表现就是"逼近接管了，
     * 但档位一直停在最高档、速度一位没掉，到站时仍以 75.7 Mly/s 冲过去"。
     *
     * `p > 1` 时令 `T` 从 `T₀` 走到 0，可得 `D = D₀ · (T / T₀)^p`（代入 `dD/dt = -p·D/T`），
     * 于是速度 `v = p · D/T = p · (D₀/T₀) · (T/T₀)^(p-1)`：
     *
     * - 取 `p = 2` ⇒ `v` 随时间**线性降到 0**（"匀速 → 停住"的一半斜率），
     * - 到站时刻仍严格是 `T₀`（`D = 0` 当且仅当 `T = 0`），预算不被拖长，
     * - 中段速度掉一半 ⇒ 星尘、疾驰波浪、档位都能看出"在减速"。
     *
     * 速度掉到哪一档就由 [downshiftTarget] 逐档往下走 —— 这就是"抵达前自动降档减速"。
     * 注意阶跃是**阈值型**（档位差 10.4 倍），所以低档的几次降档会挤在最后几秒，
     * 这与"档位是对数的"是同一件事，不是额外的缺陷。
     */
    const val DECELERATION_PROFILE = 2.0

    /** 秒 → 剩余光年的换算（速度单位 km/s）。 */
    private fun lightYearsPer(kmPerSecond: Double): Double =
        kmPerSecond / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR

    /**
     * **触发视界**（光年）：从多远开始接管。
     *
     * 使 [requiredSpeedKmPerSecond] 在接管那一刻正好等于本段上限 —— 于是接管是
     * **速度连续**的（不会一接管就把速度拽下一截），而减速从这一刻开始。
     *
     * `horizon = 上限速度 × 总预算 ÷ p`。旧式（`÷ 1`）在 `p = 2` 下会让接管瞬间
     * 要求速度是上限的两倍，被上限卡住、飞行段时钟冻住半个预算（BUG-0106 的第二种形态）。
     *
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）；非有限 / `<= 0` 时退回顶档上限
     * @param budget 本航段预算
     * @return 视界距离（光年，`>= 0`）；预算为 0 时返回 0（不接管）
     */
    fun horizonLightYears(
        ceilingKmPerSecond: Double,
        budget: ApproachBudget,
    ): Double {
        if (budget.totalSeconds <= 0.0) return 0.0
        val cap = sanitizeCeiling(ceilingKmPerSecond)
        if (cap <= 0.0) return 0.0
        return lightYearsPer(cap) * budget.totalSeconds / DECELERATION_PROFILE
    }

    /**
     * 按预算反推的**要求速度**（km/s）。
     *
     * `v = p · D ÷ T`（`p = ` [DECELERATION_PROFILE]）：`p > 1` 才真的减速，
     * 推导见 [DECELERATION_PROFILE] 的注释。
     *
     * @param run 当前运行状态（提供剩余时间）
     * @param distanceLy 剩余距离（光年）
     * @return 要求速度；未知（无距离 / 无时间）时返回 `0.0`（由调用方夹到本档下限）
     */
    fun requiredSpeedKmPerSecond(run: ApproachRun, distanceLy: Double): Double {
        if (distanceLy <= 0.0) return 0.0
        val remaining = run.remainingSeconds
        if (remaining <= MINIMUM_REMAINING_SECONDS) return 0.0
        return DECELERATION_PROFILE * distanceLy * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / remaining
    }

    /**
     * 推进一帧（纯函数）。
     *
     * ## 为什么"被上限卡住时飞行段时钟不走"
     *
     * 预算成立的前提是速度落在 `[本档下限, 上限]` 里。若撞上上限（距离太远 / 没开越界档），
     * 按原时钟走完就会在**离目标还很远**的地方进入表演 —— 表演放完、到站门一开，
     * 飞船却还在几光年外，于是又触发一次逼近，无限循环。
     *
     * 所以：撞上限的那一帧**不递减** [ApproachRun.transitSecondsLeft]。距离按上限速度缩短，
     * 要求速度随之下降，降到上限之下时钟才继续走。这样"进入表演那一刻，剩余行程
     * 恰好等于表演时长按剖面折掉的那一份"这条不变量恒成立
     * （推导：`v = p · D / (T_left + T_perf)`，`T_left → 0` 时 `D / v = T_perf / p`）。
     *
     * @param run 当前状态
     * @param distanceLy 到目标剩余距离（光年）
     * @param tier 当前档位
     * @param overdrive 油门是否在越界档
     * @param deltaSeconds 本帧秒数
     * @return 推进后的新状态（不可变）
     */
    fun advance(
        run: ApproachRun,
        distanceLy: Double,
        tier: ThrottleTier,
        overdrive: Boolean,
        deltaSeconds: Double,
        ceilingKmPerSecond: Double = TOP_CEILING_KM_PER_SECOND,
    ): ApproachRun {
        val delta = deltaSeconds.coerceIn(0.0, MAX_STEP_SECONDS)
        if (delta <= 0.0) return run
        return when (run.phase) {
            ApproachPhase.APPROACH -> {
                val arrived = distanceLy <= ARRIVAL_DISTANCE_LIGHT_YEARS
                val capped =
                    !arrived &&
                        requiredSpeedKmPerSecond(run, distanceLy) >=
                            speedCapKmPerSecond(tier, overdrive, ceilingKmPerSecond) * CAPPED_RATIO
                val transitLeft =
                    if (capped) run.transitSecondsLeft else max(run.transitSecondsLeft - delta, 0.0)
                if (arrived || transitLeft <= 0.0) {
                    run.copy(
                        phase = ApproachPhase.PERFORMANCE,
                        transitSecondsLeft = 0.0,
                        performanceSecondsLeft = run.budget.performanceSeconds,
                    )
                } else {
                    run.copy(transitSecondsLeft = transitLeft)
                }
            }

            ApproachPhase.PERFORMANCE -> {
                val performanceLeft = run.performanceSecondsLeft - delta
                if (performanceLeft <= 0.0) {
                    run.copy(phase = ApproachPhase.DONE, performanceSecondsLeft = 0.0)
                } else {
                    run.copy(performanceSecondsLeft = performanceLeft)
                }
            }

            ApproachPhase.CRUISE, ApproachPhase.DONE -> run
        }
    }

    /**
     * 建议降到的档位。
     *
     * 判据：要求速度掉到本档下限以下（按本档最低速飞都会**早于**预算抵达）。
     * 这时才应该降档 —— 否则降档会让速度上限骤降 25–700 倍，反而完不成预算。
     *
     * @param requiredKmPerSecond 要求速度（km/s）
     * @param tier 当前档位
     * @return 建议档位；不该降档时 `null`
     */
    fun downshiftTarget(requiredKmPerSecond: Double, tier: ThrottleTier): ThrottleTier? {
        // 要求速度为 0 表示"已经到站 / 时间用完"，那不是"该降档"的信号 ——
        // 拿它去找档位会一路掉到 SUBLIGHT（速度上限 200 km/s），飞船当场停死。
        if (!(requiredKmPerSecond > 0.0)) return null
        if (requiredKmPerSecond >= tier.speedBandKmPerSecond().min) return null
        // 只降到**能容纳**这个要求速度的**跃迁档**（`v_min <= v <= v_max`）。
        //
        // 2026-11-15 实测缺陷：候选里混进超巡 / 亚光速时，逼近末尾 D/T 落到 10⁷ km/s 量级
        // 就会把档位从 JUMP_SYSTEM 一路降到 SUPERCRUISE —— 而超巡不是跃迁档，
        // `FlightSession.advanceApproach` 下一帧见到 `!tier.isJump` 直接交还控制权，
        // 于是"降档"变成"取消逼近调度"，飞船以超巡速度在最后几百 AU 上爬
        //（日志：f=3801 档位 JUMP_SYSTEM → SUPERCRUISE、速度 6.57e12 → 2.37e7 km/s，
        // 之后 500 s 都没到站）。降档只能发生在 JUMP_CLUSTER → JUMP_GALAXY → JUMP_SYSTEM 之间；
        // 已经在最低跃迁档就**留在原档**：跑得比 D/T 快只会早到，不会到不了。
        val candidate =
            ThrottleTier.entries.firstOrNull { entry ->
                if (!entry.isJump) return@firstOrNull false
                val band = entry.speedBandKmPerSecond()
                requiredKmPerSecond >= band.min && requiredKmPerSecond <= band.max
            } ?: return null
        return if (candidate.ordinal < tier.ordinal) candidate else null
    }

    /**
     * 本帧该发什么指令。
     *
     * @param run 当前状态
     * @param distanceLy 剩余距离（光年）
     * @param tier 当前档位
     * @param overdrive 油门是否在越界档
     */
    fun command(
        run: ApproachRun,
        distanceLy: Double,
        tier: ThrottleTier,
        overdrive: Boolean,
        ceilingKmPerSecond: Double = TOP_CEILING_KM_PER_SECOND,
    ): ApproachCommand {
        if (!run.isControlling) {
            return ApproachCommand(run.phase, null, null, null)
        }
        val required = requiredSpeedKmPerSecond(run, distanceLy)
        // 表演段不再改档：那一段飞船已经停在目标门口，档位变化只会让视觉上的
        // "贴脸"中途掉一档（降档要重标定速度，模型会抖一下）
        val downshift =
            if (run.phase == ApproachPhase.APPROACH) downshiftTarget(required, tier) else null
        val effectiveTier = downshift ?: tier
        val band = effectiveTier.speedBandKmPerSecond()
        val cap =
            if (downshift != null) {
                band.max
            } else {
                speedCapKmPerSecond(tier, overdrive, ceilingKmPerSecond)
            }
        val speed = required.coerceIn(band.min, max(band.min, cap))
        return ApproachCommand(
            phase = run.phase,
            targetSpeedKmPerSecond = speed,
            downshiftTo = downshift,
            performanceSecondsLeft =
                if (run.phase == ApproachPhase.PERFORMANCE) run.performanceSecondsLeft else null,
        )
    }

    /**
     * 一行状态文本（HUD / 日志用）。
     *
     * @param run 当前状态
     * @param distanceLy 剩余距离（光年）
     * @param tier 当前档位
     */
    fun statusText(run: ApproachRun, distanceLy: Double, tier: ThrottleTier): String =
        when (run.phase) {
            ApproachPhase.CRUISE -> "巡航"
            ApproachPhase.APPROACH ->
                "逼近 ${"%.1f".format(java.util.Locale.US, run.transitSecondsLeft)} s" +
                    " · 剩余 ${"%.3g".format(java.util.Locale.US, distanceLy)} ly" +
                    " · 目标速度 ${"%.3g".format(java.util.Locale.US, requiredSpeedKmPerSecond(run, distanceLy))} km/s"
            ApproachPhase.PERFORMANCE ->
                "表演 ${"%.1f".format(java.util.Locale.US, run.performanceSecondsLeft)} s"
            ApproachPhase.DONE -> "逼近完成（${tier.titleZh}）"
        }
}
