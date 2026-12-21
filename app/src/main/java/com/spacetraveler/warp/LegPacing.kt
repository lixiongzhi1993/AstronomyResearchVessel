package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.DeterministicRandom
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.max
import kotlin.math.min

/**
 * 一条航段的**装载阶段**（世界层级切换时真正要准备的那一份数据）。
 *
 * ## 为什么要分三级
 *
 * 玩家的三段跃迁各自在换一个世界层级，换的东西完全不同：
 *
 * | 阶段 | 目标 | 装载的是什么 | 现有实现 |
 * | --- | --- | --- | --- |
 * | [CLUSTER_TO_GALAXY] | 星系 | 星系内景天图（程序化烘焙 / 离线网格） | `universe/SkyFollow` 的待烘槽 |
 * | [GALAXY_TO_SYSTEM] | 行星系 | 行星系成员表 + 窗外天体层 | `universe/ArrivalBodyPreload` |
 * | [SYSTEM_TO_ARRIVAL] | 落点天体 | 落点天体层（与上一级同源，但距离更近） | 同上 |
 *
 * 三级的**实际耗时差一个量级**（天图 0.5–9 s、天体层 0.2–15 s），
 * 所以装载耗时估计必须按阶段分别统计（见 `universe/LoadTimeEstimator`）。
 *
 * @property titleZh 日志 / 探针里的中文名
 */
enum class LegLoadStage(val titleZh: String) {
    /** 星系团 → 星系：装载星系内景天图。 */
    CLUSTER_TO_GALAXY("团→星系"),

    /** 星系 → 行星系：装载行星系成员与窗外天体层。 */
    GALAXY_TO_SYSTEM("星系→行星系"),

    /** 行星系 → 抵达：装载落点天体层。 */
    SYSTEM_TO_ARRIVAL("行星系→抵达"),
}

/**
 * 一条航段的**时间预算**（锁定那一刻算一次，之后只在装载实测偏离时改飞行段速度）。
 *
 * ## 时间的优先级（负责人 2026-11-26）
 *
 * > 不是速度决定飞行时间，而是下一阶段加载的实际时间 + 飞行表演时间 + 抵达表演时间。
 * > 时间优先级中预加载时间优先级最高。
 *
 * 所以三个量按这个顺序参与排期：
 *
 * 1. [loadEstimateSeconds] —— **最高优先**，先按估计值给它留出整段时间；
 * 2. [flightSeconds] —— 飞行表演（最长的一段，通常 30 s–120 s），同时充当装载的时间缓存；
 * 3. [arrivalSeconds] —— 抵达表演（5–10 s），这一段飞船已经贴脸，不再前进。
 *
 * 速度是**由时间倒推出来的**，不是输入（见 [LegPacingPlanner.command]）。
 *
 * @param stage 本段装载阶段
 * @param loadEstimateSeconds 装载耗时估计（秒）：来自 `LoadTimeEstimator` 的自适应均值
 * @param flightSeconds 飞行表演时长（秒）：30–120 s，距离误差的唯一吸收段
 * @param arrivalSeconds 抵达表演时长（秒）：5–10 s
 * @param arrivalTier 抵达表演开始前**必须**就位的最低渲染层级（方案 §5.3 / §8.1）。
 *   装载流水线只保证这一级；更高层级在装配窗口里热替换（§6.4）。
 *   默认 [RenderTier.PROXY]：行星系内抵达时主目标至少是一颗真球，
 *   冷启超时时可降一档到 `LOW` / `PLATE`（[LegPacingPlanner.degradedArrivalTier]）。
 */
data class LegBudget(
    val stage: LegLoadStage,
    val loadEstimateSeconds: Double,
    val flightSeconds: Double,
    val arrivalSeconds: Double,
    val arrivalTier: RenderTier = RenderTier.PROXY,
) {
    init {
        require(loadEstimateSeconds >= 0.0) { "装载估计不能为负（现在是 $loadEstimateSeconds s）" }
        require(flightSeconds >= 0.0) { "飞行表演时长不能为负（现在是 $flightSeconds s）" }
        require(arrivalSeconds >= 0.0) { "抵达表演时长不能为负（现在是 $arrivalSeconds s）" }
    }

    /** 计划总时长（秒）：装载 + 飞行 + 抵达。倒计时与视界都按它算。 */
    val totalSeconds: Double get() = loadEstimateSeconds + flightSeconds + arrivalSeconds
}

/**
 * 一条航段的相位。
 *
 * ```
 * LOAD ──装载完成（或到达等待上限）──▶ FLIGHT ──表演时钟走完──▶ ARRIVE ──▶ DONE
 * ```
 *
 * 与 `ApproachPhase`（旧的逼近调度器）不同：这里 **LOAD 是独立的、排在最前面的一段**，
 * 它有自己的时钟和速度，而不是"提前量只进触发视界"。
 */
enum class LegPhase(val titleZh: String) {
    /** 不在接管（自由飞行）。 */
    CRUISE("巡航"),

    /** 装载阶段：降速不降档，把时间让给后台装载。 */
    LOAD("装载"),

    /**
     * 飞行表演阶段：距离误差全部在这里吸收 ——
     * 装载提前完成 ⇒ 剩余距离更大 ⇒ 加速；装载超时 ⇒ 剩余距离更小 ⇒ 减速。
     * 目标是让本段时长回到 [LegBudget.flightSeconds]。
     */
    FLIGHT("飞行表演"),

    /** 抵达表演：飞船已贴脸，只放视觉（5–10 s）。 */
    ARRIVE("抵达表演"),

    /** 本段结束：交回时间线判到站。 */
    DONE("完成"),
    ;

    /** 是否正在接管速度（装载 / 飞行 / 抵达）。 */
    val isControlling: Boolean get() = this == LOAD || this == FLIGHT || this == ARRIVE
}

/**
 * 一条航段的运行时状态（不可变；每帧由 [LegPacingPlanner.advance] 换一个新值）。
 *
 * @param budget 本段锁定的预算
 * @param phase 当前相位
 * @param loadElapsedSeconds 装载阶段已经过去多少秒（实测，不是估计）
 * @param loadCompleted 后台装载是否已经完成（由探针每帧报告）
 * @param flightSecondsLeft 飞行表演剩余秒（被速度上限卡住时不递减，理由见 [LegPacingPlanner.advance]）
 * @param arrivalSecondsLeft 抵达表演剩余秒
 * @param loadOverrunSeconds 装载**超时**量 Δ = 实测 − 估计（秒，装载段结束时定值，之后不再变）。
 *   它是 §6.3 降级链 ①→②→③→④ 的触发量；`0` = 没有超时。
 * @param flightCompressedToFloor 飞行段是否已经被压到 [LegPacingPlanner.FLIGHT_MIN_SECONDS] 仍消化不完 Δ。
 *   为 `true` 时组合根该走 ②（让出次目标装载带宽）→ ③（把入场级别降一档）→ ④（待命圈）。
 * @param loadHandoverEarly 装载段是否因为"剩余距离不够按本档下限飞"而**提前让渡**给飞行段（§6.6 R10）。
 */
data class LegRun(
    val budget: LegBudget,
    val phase: LegPhase,
    val loadElapsedSeconds: Double = 0.0,
    val loadCompleted: Boolean = false,
    val flightSecondsLeft: Double = 0.0,
    val arrivalSecondsLeft: Double = 0.0,
    val loadOverrunSeconds: Double = 0.0,
    val flightCompressedToFloor: Boolean = false,
    val loadHandoverEarly: Boolean = false,
) {

    /**
     * 本帧的"剩余时间"（秒）：交给 `WarpTransit` 的到站门。
     *
     * 装载阶段返回 `飞行 + 抵达`（门一定关着：装载还没完，玩家不该看到倒计时归零）；
     * 飞行阶段返回 `飞行剩余 + 抵达`；抵达阶段返回 `抵达剩余`。
     */
    val remainingSeconds: Double
        get() =
            when (phase) {
                LegPhase.LOAD -> budget.flightSeconds + budget.arrivalSeconds
                LegPhase.FLIGHT -> flightSecondsLeft + budget.arrivalSeconds
                LegPhase.ARRIVE -> arrivalSecondsLeft
                LegPhase.CRUISE, LegPhase.DONE -> 0.0
            }

    /** 是否正在接管（见 [LegPhase.isControlling]）。 */
    val isControlling: Boolean get() = phase.isControlling

    /**
     * 装配窗口剩余秒（§6.4）：`抵达剩余 − 2 s`，只在抵达表演段有定义。
     *
     * 最后 2 s 不再换件（换件会掉帧，落在表演尾巴上最明显），所以窗口 = 抵达剩余 − 2。
     *
     * @return 秒（`>= 0`）；不在抵达段时 `null`
     */
    val assemblyWindowSecondsLeft: Double?
        get() =
            if (phase == LegPhase.ARRIVE) {
                max(arrivalSecondsLeft - LegPacingPlanner.ARRIVAL_ASSEMBLY_RESERVE_SECONDS, 0.0)
            } else {
                null
            }
}

/**
 * 本帧指令（速度 + 相位 + 降档建议）。
 *
 * @param phase 本帧相位
 * @param targetSpeedKmPerSecond 本帧速度（km/s）；`null` = 不接管
 * @param downshiftTo 建议降到的档位：**装载阶段恒为 `null`**（降速不降档）
 * @param loadSecondsLeft 装载阶段的估计剩余秒（日志用）
 */
data class LegCommand(
    val phase: LegPhase,
    val targetSpeedKmPerSecond: Double?,
    val downshiftTo: ThrottleTier?,
    val loadSecondsLeft: Double?,
) {
    /** 本帧是否接管速度。 */
    val isControlling: Boolean get() = phase.isControlling && targetSpeedKmPerSecond != null

    companion object {
        /** 不接管（自由飞行）。 */
        val NONE = LegCommand(LegPhase.CRUISE, null, null, null)
    }
}

/**
 * **装载驱动的航段节奏**（纯函数，可 JVM 测）。
 *
 * ## 它与 `WarpApproachPlanner` 的分工
 *
 * `WarpApproachPlanner` 的时钟是"随机抽到的飞行秒数"，装载只是触发视界里的一个常量提前量，
 * 所以装载慢只能**在到站门口干等**。本类把装载提到时间轴的第一段：
 *
 * | 段 | 速度 | 时钟 | 距离误差 |
 * | --- | --- | --- | --- |
 * | LOAD | `本档下限`（**降速不降档**） | **实测装载耗时**（不是估计值） | 无（这一段不追预算） |
 * | FLIGHT | `v_min + p·(D_rem − v_min·T_left) ÷ T_left` | 固定 [LegBudget.flightSeconds] | **全部在这里吸收** |
 * | ARRIVE | 0（贴脸） | [LegBudget.arrivalSeconds] | 无 |
 *
 * ## 为什么"总时长 = 实际装载 + 飞行表演 + 抵达表演"
 *
 * 装载段的时钟是**实测**（探针报完成才结束），所以装载慢 ⇒ 这一段自动变长、
 * 飞过的距离更多 ⇒ 飞行段剩余距离更少 ⇒ 飞行段降速，而飞行段时长仍回到预算值。
 * 这三条合起来就是负责人 2026-11-26 的那句话：
 * 「先计算并度过预加载时间，才能进入飞行表演阶段，最后才是目标抵达表演阶段」。
 *
 * ## 为什么飞行段能吸收距离误差
 *
 * 飞行段的速度是"把**当前剩余距离**在**当前剩余飞行时间**内飞完"的闭式解
 * （`p = 2` 的减速剖面，到站时刻严格等于 `T_left`）。于是：
 *
 * - 装载比估计**快** ⇒ 装载阶段少飞了距离 ⇒ `D_rem` 更大 ⇒ 飞行段速度更高
 *   （若撞上本档上限就飞得久一点，日志写明"预算未达成"）；
 * - 装载比估计**慢** ⇒ 装载阶段多飞了距离 ⇒ `D_rem` 更小 ⇒ 飞行段速度更低。
 *
 * 两种情形下**飞行段的持续时长都回到（压缩后的）[LegBudget.flightSeconds]**（未被上限卡住时），
 * 这正是负责人 2026-11-26 要的"飞行表演阶段充当装载的时间缓存库"。
 *
 * ## 三段优先级（2026-11-26 方案 §6）
 *
 * | 优先级 | 段 | 可压缩？ |
 * | --- | --- | --- |
 * | 1 | 装载 | 不压时间，只压**级别**（先让入场级别就位） |
 * | 2 | 抵达表演 | **不可压缩**（永远 `budget.arrivalSeconds`） |
 * | 3 | 飞行表演 | **唯一可压缩段**（`Δ = L_act − L_est` 在这里吸收） |
 *
 * 所以装载超时不再"无声顺延"，而是显式地压飞行段（[compressedFlightSeconds]）。
 * 压到 [FLIGHT_MIN_SECONDS] 仍消化不完时，[LegRun.flightCompressedToFloor] 为真，
 * 组合根按 §6.3 的 ②→③→④ 继续降级。
 */
object LegPacingPlanner {

    /** 减速剖面系数，与 `WarpApproachPlanner.DECELERATION_PROFILE` 同值同理由。 */
    const val DECELERATION_PROFILE: Double = 2.0

    /** 视为"已经到站"的剩余距离（光年）：浮点残渣不当成还在飞。 */
    private const val ARRIVAL_DISTANCE_LIGHT_YEARS = 1e-9

    /** 单步最大 dt（秒），与 `FlightDynamics.MAX_STEP_SECONDS` 同值。 */
    private const val MAX_STEP_SECONDS = 0.1

    /** 飞行表演时长区间（秒）：负责人 2026-11-26「通常 30 秒到 1 或 2 分钟」。 */
    const val FLIGHT_MIN_SECONDS = 30.0
    const val FLIGHT_MAX_SECONDS = 120.0

    /** 抵达表演时长区间（秒）：沿用旧逼近调度器的 5–10 s。 */
    const val ARRIVAL_MIN_SECONDS = 5.0
    const val ARRIVAL_MAX_SECONDS = 10.0

    /**
     * 抵达表演**最后 2 s 不换件**（§6.4 装配窗口）。
     *
     * 装配窗口 = `抵达剩余 − 2 s`：热替换会掉一帧，落在表演尾巴上最明显。
     */
    const val ARRIVAL_ASSEMBLY_RESERVE_SECONDS = 2.0

    /**
     * 装载等待上限的下界（秒）：30 s。
     *
     * §6.3 的 `T_load_cap = clamp(3 × L_est + 20, 30, 120)`。下界 30 保证"估计值很小"
     * 时仍然给后台一次真正的机会 —— 天体层冷启实测 73 s（KB C86），但估计值在冷启
     * 前是 0，夹到 30 s 才不至于第一帧就直接跳过装载。
     */
    const val LOAD_WAIT_CAP_MIN_SECONDS = 30.0

    /**
     * 装载等待上限的上界（秒）：120 s。
     *
     * 旧值 `3 × L_est + 20` 没有上限：ETA 取 45 s 时等 155 s，玩家体验是
     * **两分半的低速飞**（§3 现状缺口 #2）。超过 120 s 就按"探针掉线"处理，
     * 交给飞行段与到站门兜底。
     */
    const val LOAD_WAIT_CAP_MAX_SECONDS = 120.0

    /**
     * 目标层级 → 本段装载阶段。
     *
     * 跃迁是逐级下潜的：锁星系团 ⇒ 下一段飞到星系（装载天图）；锁星系 ⇒ 下一段飞到
     * 行星系（装载天体层）；锁行星系 ⇒ 最后一段飞向落点（同一天体层，提前量更短）。
     *
     * @param kind 锁定目标层级
     * @return 对应的装载阶段；星体级目标按最后一段处理
     */
    fun stageFor(kind: WarpTargetKind): LegLoadStage =
        when (kind) {
            WarpTargetKind.GALAXY_CLUSTER -> LegLoadStage.CLUSTER_TO_GALAXY
            WarpTargetKind.GALAXY -> LegLoadStage.GALAXY_TO_SYSTEM
            else -> LegLoadStage.SYSTEM_TO_ARRIVAL
        }

    /**
     * 由种子生成一份航段预算（同种子同预算，测试可复现）。
     *
     * 飞行表演与抵达表演的时长仍带随机性（观感上每段不一样），但**装载耗时不吃随机**：
     * 它是本机实测估计，是排期的第一优先级。
     *
     * @param seed 种子（`FlightSession` 用目标 id 哈希给）
     * @param stage 本段装载阶段（只影响估计来源，不影响时长抽签）
     * @param loadEstimateSeconds 装载耗时估计（秒）
     * @param arrivalTier 抵达表演的入场级别（§5.3；缺省 `PROXY`）
     */
    fun budgetFor(
        seed: Long,
        stage: LegLoadStage,
        loadEstimateSeconds: Double,
        arrivalTier: RenderTier = RenderTier.PROXY,
    ): LegBudget {
        val random = DeterministicRandom(seed)
        val flight =
            FLIGHT_MIN_SECONDS + random.nextDouble() * (FLIGHT_MAX_SECONDS - FLIGHT_MIN_SECONDS)
        val arrival =
            ARRIVAL_MIN_SECONDS +
                random.nextDouble() * (ARRIVAL_MAX_SECONDS - ARRIVAL_MIN_SECONDS)
        return LegBudget(
            stage = stage,
            loadEstimateSeconds = max(loadEstimateSeconds, 0.0),
            flightSeconds = flight,
            arrivalSeconds = arrival,
            arrivalTier = arrivalTier,
        )
    }

    /**
     * 触发视界：是否已经该接管速度。
     *
     * 判据与旧调度器一致 —— `剩余距离 ≤ 本段上限 × 总时长`，
     * 于是接管那一刻要求速度恰好等于上限，接管与减速连续（BUG-0106 的修法）。
     *
     * @param distanceLy 剩余距离（光年）
     * @param ceilingKmPerSecond 本段允许的最高速（km/s）
     * @param budget 本段预算
     */
    fun shouldBegin(
        distanceLy: Double,
        ceilingKmPerSecond: Double,
        budget: LegBudget,
    ): Boolean {
        if (budget.totalSeconds <= 0.0) return false
        if (distanceLy <= ARRIVAL_DISTANCE_LIGHT_YEARS) return true
        if (!ceilingKmPerSecond.isFinite() || ceilingKmPerSecond <= 0.0) return false
        val horizon =
            ceilingKmPerSecond * budget.totalSeconds / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        return horizon > 0.0 && distanceLy <= horizon
    }

    /** 闭环剩余时间的下限（秒），避免除零。 */
    private const val MINIMUM_REMAINING_SECONDS = 1e-3

    /**
     * 装载阶段的最长等待（秒）：`clamp(3 × 估计 + 20, 30, 120)`。
     *
     * 为什么要有上限：装载探针如果永远不报完成（后台线程卡住 / 探针掉线），
     * 没有上限就会一直低速飞。旧值是无夹紧的 `3×估计+20`：ETA 45 s ⇒ 155 s，
     * 玩家看到的是两分半的低速飞（方案 §3 现状缺口 #2、§6.3 的 `T_load_cap`）。
     *
     * 为什么要有下限 30 s：冷启时估计值还是 0（还没有样本），若按 `0+20=20 s` 收尾，
     * 天体层 73 s 的装载（KB C86）一次也等不到。夹到 30 s 至少给后台一次机会。
     *
     * @param estimateSeconds 装载耗时估计（秒，负数按 0 处理）
     */
    fun loadWaitCapSeconds(estimateSeconds: Double): Double =
        (max(estimateSeconds, 0.0) * 3.0 + 20.0)
            .coerceIn(LOAD_WAIT_CAP_MIN_SECONDS, LOAD_WAIT_CAP_MAX_SECONDS)

    /**
     * 装载超时后**飞行段应压到多少秒**（§6.3 ①，含 R6 的上限反射）。
     *
     * ```
     * Δ = L_act − L_est
     * 目标 = max(F − Δ, FLIGHT_MIN)
     * 若按目标时长需要的平均速度 > 本帧上限 ⇒ 只压到"上限允许"的程度
     * ```
     *
     * R6 说的是原稿漏掉的那一步：直接按 `F − Δ` 压，压完要求速度撞 `v_max`，
     * 按上限飞又超时 ⇒ 死循环。所以先按 `v_max` 反算最多能压到多少：
     * `flight' = D / v_max − arrival`，再与 `F − Δ` 取**较大**者（少压一点），
     * 最后夹到 `[FLIGHT_MIN, F]`。
     *
     * 返回 `FLIGHT_MIN_SECONDS` 且 Δ 仍消化不完时，调用方应当继续 ②→③→④
     * （[LegRun.flightCompressedToFloor] 已经把这个判据标好）。
     *
     * @param budget 本段预算
     * @param loadActualSeconds 装载**实测**时长（秒）
     * @param distanceLy 装载段结束时剩余距离（光年）
     * @param tier 当前档位（取本档上限）
     * @param overdrive 油门是否在越界档
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）
     * @return 飞行段时长（秒，`[FLIGHT_MIN_SECONDS, budget.flightSeconds]`）
     */
    fun compressedFlightSeconds(
        budget: LegBudget,
        loadActualSeconds: Double,
        distanceLy: Double,
        tier: ThrottleTier,
        overdrive: Boolean,
        ceilingKmPerSecond: Double,
    ): Double {
        val overrun = max(loadActualSeconds - budget.loadEstimateSeconds, 0.0)
        if (overrun <= 0.0) return budget.flightSeconds
        val target = max(budget.flightSeconds - overrun, FLIGHT_MIN_SECONDS)
        val maxSpeed = speedCapKmPerSecond(tier, overdrive, ceilingKmPerSecond) * CAPPED_RATIO
        val distanceKm =
            (if (distanceLy.isFinite()) max(distanceLy, 0.0) else 0.0) *
                ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        if (!maxSpeed.isFinite() || maxSpeed <= 0.0 || distanceKm <= 0.0) return target
        val remainingTime = (target + budget.arrivalSeconds).coerceAtLeast(MINIMUM_REMAINING_SECONDS)
        val requiredAverage = distanceKm / remainingTime
        if (requiredAverage <= maxSpeed) return target
        val allowed = distanceKm / maxSpeed - budget.arrivalSeconds
        return max(min(budget.flightSeconds, allowed), FLIGHT_MIN_SECONDS)
    }

    /**
     * 入场级别降一档（§6.3 ③）：`PROXY → LOW → PLATE`。
     *
     * 允许"贴片先上"，但抵达表演只有 5–10 s，装配窗口内必须换回（§6.4）。
     *
     * @param tier 当前入场级别
     * @return 降一档后的层级；已经是 `PLATE`（或更低，由共享层承载）时 `null` = 降无可降
     */
    fun degradedArrivalTier(tier: RenderTier): RenderTier? =
        when (tier) {
            RenderTier.WORLD -> RenderTier.SHELL
            RenderTier.SHELL -> RenderTier.PROXY
            RenderTier.PROXY -> RenderTier.LOW
            RenderTier.LOW -> RenderTier.PLATE
            RenderTier.PLATE, RenderTier.BLOB, RenderTier.POINT -> null
        }

    /**
     * 本帧是否允许"装载超时 ⇒ 入场级别降一档"（§6.3 ③ 的前置闸门；方案 §16.6 ①）。
     *
     * ## 为什么抵达表演内一律不许
     *
     * 降级的目的是保护**抵达门**（宁可贴片先上，也不让装载把整段拉长），不是让表演中途换脸。
     * 表演开始后 `arrivalTier` 已经被渲染侧的装配窗口接管，此时再降会出现"计划降档、
     * 屏幕还停在旧档"的两份状态，正是 §16.7 第 2 条禁止的形态。
     *
     * 抽成纯函数而不是写在会话里：这条判定只依赖 `LegRun` 两个字段，能 JVM 直接锁，
     * 不必造一条真的装载超时航段。
     *
     * @param run 当前航段状态
     * @return `true` = 允许降级（压到地板且不在抵达表演）
     */
    fun mayDegradeArrivalTier(run: LegRun): Boolean =
        run.flightCompressedToFloor && run.phase != LegPhase.ARRIVE

    /**
     * 待命圈是否该**放弃等待**（§6.3 ④ 第 3 条）：剩余距离已经不够按本档下限飞 1 s。
     *
     * 这时候再等就是"贴脸静止"，观感比降级还差 —— 必须进场即开演。
     *
     * @param distanceLy 剩余距离（光年）
     * @param tier 当前档位
     */
    fun shouldAbandonLoadHold(distanceLy: Double, tier: ThrottleTier): Boolean =
        distanceLy * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR <=
            tier.speedBandKmPerSecond().min * 1.0

    /**
     * 由**本次预算**反推本段该用的跃迁档（方案 §6.2）。
     *
     * ```
     * v_avg = D_total / (L_est + F + A)
     * tier  = 区间能容纳 v_avg 的**最低**跃迁档
     * ```
     *
     * 取代写死的 60 s 参考（`ThrottleTier.tierForDistance`）：装载估计 8 s 与 40 s 的
     * 两段同样距离，要求的全程平均速度不同，档位就该不同。
     *
     * **为什么取"最低能容纳"**：档位越高下限越高，装载段按 `v_min` 飞会飞得更远；
     * 取最低档让装载段的"多飞"最小，把距离误差留给飞行段（§6.2 末段）。
     *
     * @param budget 本段预算
     * @param distanceLy 本段总距离（光年；**不是**剩余距离）
     * @return 档位；`v_avg` 低于底档下限时为 `null`（本段不该走跃迁，交回超巡 / 亚光速）
     */
    fun tierForBudget(budget: LegBudget, distanceLy: Double): ThrottleTier? {
        if (!distanceLy.isFinite() || distanceLy <= 0.0) return null
        val seconds = budget.totalSeconds
        if (!seconds.isFinite() || seconds <= 0.0) return null
        val averageLyPerSecond = distanceLy / seconds
        val jumpTiers = ThrottleTier.jumpTiers
        if (jumpTiers.isEmpty()) return null
        val lowestMin =
            jumpTiers.first().speedBandKmPerSecond().min / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        if (averageLyPerSecond < lowestMin) return null
        return jumpTiers.firstOrNull { averageLyPerSecond <= it.maxLightYearsPerSecond }
            ?: jumpTiers.last()
    }

    /** 开始一条航段（相位 [LegPhase.LOAD]，时钟归零）。 */
    fun begin(budget: LegBudget): LegRun =
        LegRun(
            budget = budget,
            phase = if (budget.loadEstimateSeconds <= 0.0) LegPhase.FLIGHT else LegPhase.LOAD,
            flightSecondsLeft = budget.flightSeconds,
            arrivalSecondsLeft = 0.0,
        )

    /**
     * 本帧速度上限：**不因装载阶段而降档**，只受本档上限与本段距离上限约束。
     *
     * @param tier 当前档位
     * @param overdrive 油门是否在越界档（沿用 `WarpApproachPlanner` 的口径）
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）
     */
    fun speedCapKmPerSecond(
        tier: ThrottleTier,
        overdrive: Boolean,
        ceilingKmPerSecond: Double,
    ): Double {
        val bandMax = tier.speedBandKmPerSecond().max
        val ceiling =
            if (ceilingKmPerSecond.isFinite() && ceilingKmPerSecond > 0.0) {
                ceilingKmPerSecond
            } else {
                ThrottleTier.JUMP_TOP_MAX_LY_PER_SECOND * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
            }
        return if (overdrive) max(bandMax, ceiling) else min(bandMax, ceiling)
    }

    /**
     * 要求的飞行速度（km/s）。
     *
     * ## 公式与推导（为什么不是简单的 `p·D/T`）
     *
     * 简单的 `v = p·D/T` 在 `D → 0` 时要求 `v → 0`，但跃迁档的**速度下限不为 0**
     * （最低档 0.55 ly/s）。夹到下限之后，最后一段会比预算提前结束 ——
     * 实测：60 s 预算只剩 51.75 s，"表演时长回到估计值"这条就破了（本类的 JVM 锁会拦下）。
     *
     * 所以剖面改成**收尾速度钉在本档下限**：
     *
     * ```
     * v(T) = v_min + p · (D − v_min · T) / T
     * ```
     *
     * 它满足两个端点：`T → 0` 时 `v → v_min`（不是 0），且 `D(T)` 是从当前
     * `(D, T)` 出发、到 `T = 0` 时恰好 `D = 0` 的解（同一 `p = 2` 的减速剖面）。
     * 于是装载快慢造成的距离误差，仍然**全部**由飞行段的速度吸收，
     * 而飞行段时长回到预算值 —— 这正是负责人 2026-11-26 要的语义。
     *
     * 若 `D < v_min · T`（距离太短，本档下限也来不及拖满时间），物理上不可能按时，
     * 返回 `v_min` 并让本段提前结束（调用方按 `D` 先到 0 处理，日志可区分）。
     *
     * @param run 当前状态
     * @param distanceLy 剩余距离（光年）
     * @param tier 当前档位（取它的速度下限）
     * @return 要求速度（km/s）；不在飞行段时返回 `0.0`
     */
    fun requiredFlightSpeedKmPerSecond(
        run: LegRun,
        distanceLy: Double,
        tier: ThrottleTier,
        reserveArrival: Boolean = false,
    ): Double {
        if (run.phase != LegPhase.FLIGHT) return 0.0
        val remaining = run.flightSecondsLeft + if (reserveArrival) run.budget.arrivalSeconds else 0.0
        if (remaining <= MINIMUM_REMAINING_SECONDS) return 0.0
        val bandMin = tier.speedBandKmPerSecond().min
        val floorDistanceLy = bandMin * remaining / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        val excessLy = distanceLy - floorDistanceLy
        val profileSpeed =
            bandMin +
                DECELERATION_PROFILE * excessLy * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / remaining
        return max(bandMin, profileSpeed)
    }

    /**
     * 推进一帧。
     *
     * ## 装载阶段的结束条件
     *
     * 四种都会结束它：① 探针报完成；② 已经等满 [loadWaitCapSeconds]；③ 剩余距离已经不够飞
     * （快贴脸了，再慢也买不到时间）；④ **装载段提前让渡**（§6.6 R10：剩余距离已经不够
     * 按本档下限押着飞完剩余装载时间，再等就贴脸）。
     *
     * ## 三段优先级：装载 > 抵达 > 飞行（2026-11-26 方案 §6）
     *
     * 装载实测超出估计的 Δ 由**飞行段**吸收：离开装载段时按
     * [compressedFlightSeconds] 把 `flightSecondsLeft` 一次压好（含 R6 的上限反射）。
     * 抵达表演**不可压缩** —— `arrivalSecondsLeft` 永远从 `budget.arrivalSeconds` 起算，
     * 本方法里没有任何一处会缩短它。Δ 压不完时把
     * [LegRun.flightCompressedToFloor] 标成 `true`，由组合根继续 ②→③→④。
     *
     * ## 为什么飞行段被上限卡住时不递减时钟
     *
     * 与 `WarpApproachPlanner.advance` 同一条理由：预算成立的前提是速度落在本档区间里。
     * 撞上限时若照常递减，会在**离目标还很远**的地方进入抵达表演，于是又触发一次接管、
     * 无限循环。撞上限的那一帧不递减，距离按上限速度缩短，要求速度随之下降，
     * 降到上限之下时钟才继续走。
     *
     * @param run 当前状态
     * @param distanceLy 剩余距离（光年）
     * @param tier 当前档位
     * @param overdrive 油门是否在越界档
     * @param deltaSeconds 本帧秒数
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）
     * @param loadCompleted 后台装载是否已完成（探针读数）
     * @return 推进后的新状态（不可变）
     */
    fun advance(
        run: LegRun,
        distanceLy: Double,
        tier: ThrottleTier,
        overdrive: Boolean,
        deltaSeconds: Double,
        ceilingKmPerSecond: Double,
        loadCompleted: Boolean,
        reserveArrival: Boolean = false,
    ): LegRun {
        val delta = deltaSeconds.coerceIn(0.0, MAX_STEP_SECONDS)
        if (delta <= 0.0) return run
        val completed = run.loadCompleted || loadCompleted
        return when (run.phase) {
            LegPhase.CRUISE, LegPhase.DONE -> run

            LegPhase.LOAD -> {
                val elapsed = run.loadElapsedSeconds + delta
                val tooLong = elapsed >= loadWaitCapSeconds(run.budget.loadEstimateSeconds)
                val arrived = distanceLy <= ARRIVAL_DISTANCE_LIGHT_YEARS
                // §6.6 R10：装载段速度恒为 v_min；"别飞过头"改由早期让渡处理
                val distanceKm =
                    (if (distanceLy.isFinite()) max(distanceLy, 0.0) else 0.0) *
                        ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
                val remainingLoad = max(run.budget.loadEstimateSeconds - elapsed, 0.0)
                val handoverEarly =
                    !completed && !tooLong && !arrived &&
                        distanceKm <= tier.speedBandKmPerSecond().min * remainingLoad
                if (completed || tooLong || arrived || handoverEarly) {
                    val overrun = max(elapsed - run.budget.loadEstimateSeconds, 0.0)
                    val flightLeft =
                        if (arrived) {
                            0.0
                        } else {
                            compressedFlightSeconds(
                                budget = run.budget,
                                loadActualSeconds = elapsed,
                                distanceLy = distanceLy,
                                tier = tier,
                                overdrive = overdrive,
                                ceilingKmPerSecond = ceilingKmPerSecond,
                            )
                        }
                    run.copy(
                        phase = LegPhase.FLIGHT,
                        loadElapsedSeconds = elapsed,
                        loadCompleted = completed,
                        flightSecondsLeft = flightLeft,
                        loadOverrunSeconds = overrun,
                        flightCompressedToFloor =
                            overrun > 0.0 && flightLeft <= FLIGHT_MIN_SECONDS + 1e-6,
                        loadHandoverEarly = handoverEarly,
                    )
                } else {
                    run.copy(loadElapsedSeconds = elapsed, loadCompleted = completed)
                }
            }

            LegPhase.FLIGHT -> {
                // 装载还没完成就继续计时（用于超时上限与超时补偿）
                val waited =
                    if (completed) run.loadElapsedSeconds else run.loadElapsedSeconds + delta
                // 装载等得太久：放行（与 LOAD 段同一个上限，避免永远卡在贴脸）
                val released =
                    completed || waited >= loadWaitCapSeconds(run.budget.loadEstimateSeconds)
                val arrived = distanceLy <= ARRIVAL_DISTANCE_LIGHT_YEARS
                val capped =
                    !arrived &&
                        requiredFlightSpeedKmPerSecond(run, distanceLy, tier, reserveArrival) >=
                            speedCapKmPerSecond(tier, overdrive, ceilingKmPerSecond) * CAPPED_RATIO
                val flightLeft =
                    if (capped) run.flightSecondsLeft else max(run.flightSecondsLeft - delta, 0.0)
                // **装载没完成不进抵达表演**：时钟走完也只是停在飞行段（速度已经在降），
                // 否则玩家会在目标还没装好时先看完 5–10 s 表演，然后对着空场景等。
                if (released && (arrived || flightLeft <= 0.0)) {
                    run.copy(
                        phase = LegPhase.ARRIVE,
                        loadElapsedSeconds = waited,
                        loadCompleted = true,
                        flightSecondsLeft = 0.0,
                        arrivalSecondsLeft = run.budget.arrivalSeconds,
                    )
                } else {
                    run.copy(
                        flightSecondsLeft = flightLeft,
                        loadElapsedSeconds = waited,
                        loadCompleted = released,
                    )
                }
            }

            LegPhase.ARRIVE -> {
                val arrivalLeft = run.arrivalSecondsLeft - delta
                if (arrivalLeft <= 0.0) {
                    run.copy(
                        phase = LegPhase.DONE,
                        loadCompleted = completed,
                        arrivalSecondsLeft = 0.0,
                    )
                } else {
                    run.copy(arrivalSecondsLeft = arrivalLeft, loadCompleted = completed)
                }
            }
        }
    }

    /**
     * 建议降到的档位（只用在飞行表演段；**装载段永不降档**）。
     *
     * ## 判据（与旧调度器不同，2026-11-26）
     *
     * 旧判据是"要求速度掉到本档下限以下"，因为旧剖面 `v = 2D/T` 末尾会趋近 0。
     * 新剖面把收尾速度钉在本档下限，`v` 永远不会低于下限 ⇒ 旧判据**永不成立**，
     * 档位会一直停在高档、用下限速度把短航段提前飞完（飞行表演时长就短了）。
     *
     * 所以改成看**平均速度** `D ÷ T`：
     *
     * - `D/T ≥ 本档下限` ⇒ 本档的下限速度来得及拖满预算，不降档；
     * - `D/T < 本档下限` ⇒ 就算一直按本档下限飞也会早于预算抵达，降到
     *   **区间能容纳 `D/T` 的那一档**（`band.min ≤ D/T ≤ band.max`）。
     *
     * 候选只取跃迁档：否则末尾 `D/T` 落到超巡量级时，档位会一路降到 `SUPERCRUISE`，
     * 而超巡不是跃迁档 ⇒ 下一帧交还控制权，逼近调度被取消（BUG-0106 的形态）。
     *
     * @param distanceLy 剩余距离（光年）
     * @param flightSecondsLeft 飞行表演剩余预算（秒）
     * @param tier 当前档位
     * @return 建议档位；不该降档时 `null`
     */
    fun downshiftTarget(
        distanceLy: Double,
        flightSecondsLeft: Double,
        tier: ThrottleTier,
    ): ThrottleTier? {
        if (distanceLy <= 0.0 || flightSecondsLeft <= MINIMUM_REMAINING_SECONDS) return null
        val averageKmPerSecond =
            distanceLy * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / flightSecondsLeft
        if (averageKmPerSecond >= tier.speedBandKmPerSecond().min) return null
        val candidate =
            ThrottleTier.entries.firstOrNull { entry ->
                if (!entry.isJump) return@firstOrNull false
                val band = entry.speedBandKmPerSecond()
                averageKmPerSecond >= band.min && averageKmPerSecond <= band.max
            } ?: return null
        return if (candidate.ordinal < tier.ordinal) candidate else null
    }

    /**
     * 本帧速度指令。
     *
     * | 相位 | 速度 | 降档 |
     * | --- | --- | --- |
     * | LOAD | 本档**下限** `v_min`（降速不降档；"别飞过头"由提前让渡处理） | **从不** |
     * | FLIGHT | `p·D_rem / T_left`，夹进 `[本档下限, 上限]` | 允许（沿用旧调度器规则） |
     * | ARRIVE | `0`（贴脸） | 从不 |
     *
     * 装载段**不能用 `min(v_min, D/剩余装载时间)`**（方案 R10）：`v_min` 是档位下限，
     * 飞控会把低于它的请求钳回 `v_min`，那个 `min` 永远不会生效；真正的"别飞过头"
     * 由 [advance] 的早期让渡（`loadHandoverEarly`）完成。
     *
     * @param run 当前状态
     * @param distanceLy 剩余距离（光年）
     * @param tier 当前档位
     * @param overdrive 油门是否在越界档
     * @param ceilingKmPerSecond 本段距离允许的最高速（km/s）
     */
    fun command(
        run: LegRun,
        distanceLy: Double,
        tier: ThrottleTier,
        overdrive: Boolean,
        ceilingKmPerSecond: Double,
        reserveArrival: Boolean = false,
    ): LegCommand {
        if (!run.isControlling) return LegCommand(run.phase, null, null, null)
        val band = tier.speedBandKmPerSecond()
        val cap = speedCapKmPerSecond(tier, overdrive, ceilingKmPerSecond)
        return when (run.phase) {
            LegPhase.LOAD ->
                LegCommand(
                    phase = LegPhase.LOAD,
                    targetSpeedKmPerSecond = band.min.coerceAtLeast(0.0),
                    downshiftTo = null,
                    loadSecondsLeft = max(
                        run.budget.loadEstimateSeconds - run.loadElapsedSeconds,
                        0.0,
                    ),
                )

            LegPhase.FLIGHT -> {
                val required = requiredFlightSpeedKmPerSecond(run, distanceLy, tier, reserveArrival)
                // 飞行段允许降档（装载段不许）：按平均速度判定，见 [downshiftTarget]。
                val downshift =
                    downshiftTarget(distanceLy, run.flightSecondsLeft, tier)
                val effectiveTier = downshift ?: tier
                val effectiveBand = effectiveTier.speedBandKmPerSecond()
                val effectiveCap =
                    if (downshift != null) {
                        effectiveBand.max
                    } else {
                        cap
                    }
                val speed = required.coerceIn(effectiveBand.min, max(effectiveBand.min, effectiveCap))
                LegCommand(
                    phase = LegPhase.FLIGHT,
                    targetSpeedKmPerSecond = speed,
                    downshiftTo = downshift,
                    loadSecondsLeft = 0.0,
                )
            }

            LegPhase.ARRIVE ->
                LegCommand(
                    phase = LegPhase.ARRIVE,
                    targetSpeedKmPerSecond = 0.0,
                    downshiftTo = null,
                    loadSecondsLeft = 0.0,
                )

            LegPhase.CRUISE, LegPhase.DONE -> LegCommand.NONE
        }
    }

    /** 判定"速度被上限卡住"的比例：与 `WarpApproachPlanner.CAPPED_RATIO` 同值同理由。 */
    const val CAPPED_RATIO: Double = 0.999

    /**
     * 一行状态文本（HUD / 日志用）。
     *
     * @param run 当前状态
     * @param distanceLy 剩余距离（光年）
     */
    fun statusText(run: LegRun, distanceLy: Double): String =
        when (run.phase) {
            LegPhase.CRUISE -> "巡航"
            LegPhase.LOAD ->
                "装载 ${"%.1f".format(java.util.Locale.US, run.loadElapsedSeconds)} s" +
                    " / 估计 ${"%.1f".format(java.util.Locale.US, run.budget.loadEstimateSeconds)} s" +
                    " 剩余 ${"%.3g".format(java.util.Locale.US, distanceLy)} ly"
            LegPhase.FLIGHT ->
                "飞行表演 ${"%.1f".format(java.util.Locale.US, run.flightSecondsLeft)} s" +
                    " · 剩余 ${"%.3g".format(java.util.Locale.US, distanceLy)} ly"
            LegPhase.ARRIVE ->
                "抵达表演 ${"%.1f".format(java.util.Locale.US, run.arrivalSecondsLeft)} s"
            LegPhase.DONE -> "本段完成"
        }

    /**
     * `PACE` 探针的**追加读数**（§9.1：新增 `入场级别=` 与 `装配窗口剩余=`）。
     *
     * 与 [statusText] 分开是为了不改既有日志行的解析口径：`statusText` 是"玩家看到的三段"，
     * 本函数是"装载 / 装配的内部账"。
     *
     * @param run 当前状态
     * @return 一行形如 `入场=球面代理 装配窗口=- 超时=0.0s`（无接管时返回空串）
     */
    fun paceDetailText(run: LegRun): String {
        if (!run.isControlling) return ""
        val window = run.assemblyWindowSecondsLeft
        val windowText =
            if (window == null) "-" else "%.1f s".format(java.util.Locale.US, window)
        val overrun = "%.1f s".format(java.util.Locale.US, run.loadOverrunSeconds)
        val floorText = if (run.flightCompressedToFloor) " 飞行已在最低段" else ""
        val handoverText = if (run.loadHandoverEarly) " 装载提前让渡" else ""
        return "入场=${run.budget.arrivalTier.titleZh} 装配窗口=$windowText 超时=$overrun$floorText$handoverText"
    }
}
