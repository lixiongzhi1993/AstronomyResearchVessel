package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierController
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import com.spacetraveler.drive.ThrottleLever

/**
 * 跃迁**分级下潜**：抵达上级结构之后，下一步锁谁、降到哪一档、速度怎么变。
 *
 * ## 为什么这是纯函数
 *
 * 下潜判定是"跃迁手感"的核心，而它的输入全是纯数据（到达的层级、子结构表、船头方向、
 * 档位、推力杆是否在越界档）。做成纯函数之后可以在 JVM 里把每种情形钉住
 * （[WarpDescentTest]），不必上模拟器、不必等 3 s 充能、不必飞完一次跃迁
 * —— 模拟器没有可自动化的输入链路（KB C13），靠设备验这条永远验不全。
 *
 * ## 三条规则（`galaxy-model-and-approach.md` §4）
 *
 * 1. **抵达上级结构是航点，不是终点。** 团 ⇒ 降一档转向最近的成员星系；
 *    星系 ⇒ 降一档转向最近的成员行星系；行星系 ⇒ 终点（10 s 退出窗口）。
 *    **没有下一级成员时它就是终点**（星表抽样外 / 关闭「开启虚拟天体」），
 *    判据见 [isDockingTerminal]，与"飞抵之前开不开窗口"共用同一个函数。
 * 2. **降档不清零。** 前进速度按新档区间重标定（[rescaleForwardSpeed]），
 *    过渡期间速度连续；清零只留给"玩家自己拉降档档位"。
 * 3. **错过就只清目标。** 推力杆在越界档冲过航点时，不下潜、不降档、保持速度，
 *    进入无目标跃迁。
 *
 * ## 2026-11-16 修正：没有登记子结构 ≠ 错过
 *
 * 星图只把抽样出来的星系群展开成目标（`ChartUniverse.CLUSTER_BUDGET`），
 * 锁一个抽样外的群时`childrenOf` 一定找不到成员。旧实现把它判成 [DescentOutcome.DEAD_END]
 * （清目标），玩家看到的是"只降一档目标就丢了"，而离恒星际跃迁还有好几档。
 * 现在改为 [DescentOutcome.TERMINAL]：落在该结构自身上，锁定走"抵达"这条路清掉。
 *
 * ## 与"跃迁中不自动重锁"不冲突
 *
 * 规则 3 的前半句是"清目标"。只有**目标已经被清掉**之后（无目标跃迁），
 * 越界档才允许自动捕获新目标（`FlightSession` 那边的事）。
 * "朝目标跃迁中不自动重锁、全手动锁定"这条没有被放宽。
 */
object WarpDescent {

    /**
     * 抵达一个结构之后该做什么。
     *
     * @param arrivedKind 抵达的层级
     * @param outcome 结论类别
     * @param nextTier 降到的档位；`null` = 不降档
     * @param nextTarget 下一步要锁定的子结构；`null` = 不锁
     * @param opensExitWindow 是否打开 10 s 退出窗口（终点为真，见 [isDockingTerminal]）
     * @param clearsTarget 是否要清掉当前锁定（错过 / 无子结构）
     * @param reason 一行中文说明（进日志，便于事后归因）
     */
    data class DescentPlan(
        val arrivedKind: WarpTargetKind,
        val outcome: DescentOutcome,
        val nextTier: ThrottleTier?,
        val nextTarget: WarpTarget?,
        val opensExitWindow: Boolean,
        val clearsTarget: Boolean,
        val reason: String,
    )

    /** 下潜结论的类别。 */
    enum class DescentOutcome {

        /** 航点：降一档，转向下一级子结构继续跃迁。 */
        WAYPOINT,

        /** 终点：开 10 s 退出窗口，玩家拉杆即抵达。 */
        TERMINAL,

        /** 越界档冲过航点：清目标、保持档位与速度。 */
        OVERSHOOT,

        /** 结构不值得下潜：星体（不是跃迁结构）、或当前已是最低跃迁档（降无可降）。**不清目标**。 */
        DEAD_END,
    }

    /**
     * 这一层是**终点**吗（决定要不要开 10 s 退出窗口）。
     *
     * ## 为什么需要它在"飞抵之前"就能算
     *
     * 窗口不是到站那一刻才开的：`WarpTransit.tick(exitWindowAllowed)` 在剩余时间进入
     * 窗口区间时就要知道能不能开。所以判据必须只看"目标本身 + 它的成员表"，
     * 不能依赖到站后才算出来的 [planDescent] 结论。
     *
     * ## 判据
     *
     * | 层级 | 是否终点 |
     * | --- | --- |
     * | 行星系 | **是**（虚拟模式下永远有落点；真实模式下太阳系也有） |
     * | 星系 / 星系团 | 有下一级成员 ⇒ 航点（否）；**没有成员 ⇒ 是终点** |
     * | 星体（恒星 / 行星 / 卫星） | 否（它们不是跃迁终点） |
     *
     * "没有成员"这条同时覆盖两种来源：星表抽样外的群（BUG-0107 的修法）与
     * **关闭「开启虚拟天体」后的真实数据模式**（`docs/design/virtual-body-mode.md` §2）。
     * 两种情形对玩家是同一件事：飞到这一层就到头了。
     *
     * ## 与 [planDescent] 必须一致
     *
     * 两处读的是同一个 `childrenOf`、同一个"期望下级"。不一致会出现"窗口开了但抵达是航点"
     * （窗口白开、拉杆无事发生）或"窗口没开但抵达是终点"（直接跳到 ARRIVED，没有刹车表演）。
     *
     * @param kind 目标层级
     * @param id 目标 id
     * @param childrenOf 子结构查询（只返回直接成员）
     * @return `true` = 抵达时开 10 s 窗口
     */
    fun isDockingTerminal(
        kind: WarpTargetKind,
        id: String,
        childrenOf: (String) -> List<WarpTarget>,
    ): Boolean =
        when (kind) {
            WarpTargetKind.PLANETARY_SYSTEM -> true
            WarpTargetKind.GALAXY, WarpTargetKind.GALAXY_CLUSTER -> {
                val expected = childKindOf(kind)
                if (expected == null) {
                    true
                } else {
                    val children = runCatching { childrenOf(id) }.getOrDefault(emptyList())
                    children.none { it.kind == expected }
                }
            }
            else -> false
        }

    /**
     * 下潜判定。
     *
     * @param arrivedKind 抵达的结构层级
     * @param arrivedId 抵达结构的 id（用来查它的子结构）
     * @param childrenOf 子结构查询；**只返回该结构的直接成员**
     * @param heading 当前船头方向（Stage 坐标，不必归一化）；零向量时改按距离最近取
     * @param tier 当前档位
     * @param overdrive 推力杆是否在越界档
     * @param plannedChild 锁定那一刻**预定好**的下一级子结构（落点链上那一级）。
     *   给了就以它为准，不再按船头临时挑 —— 落点预告、到站停靠、下潜目标必须是同一个，
     *   三处各挑一次必然出现"预告了一个行星系、真到了另一个"（2026-11-15 决定）。
     *   它的层级不是期望的下级时忽略，退回按船头挑。
     * @return 下潜计划（永不返回 `null`，任何异常情形都落到 [DescentOutcome.DEAD_END]）
     */
    fun planDescent(
        arrivedKind: WarpTargetKind,
        arrivedId: String,
        childrenOf: (String) -> List<WarpTarget>,
        heading: Vec3,
        tier: ThrottleTier,
        overdrive: Boolean,
        plannedChild: WarpTarget? = null,
    ): DescentPlan {
        // 终点：行星系不再是航点。越界档**不参与**这一判断 ——
        // 在终点前冲过去属于"没停住"，是缺陷而不是设计（§4.4 只约束航点）。
        if (arrivedKind == WarpTargetKind.PLANETARY_SYSTEM) {
            return DescentPlan(
                arrivedKind = arrivedKind,
                outcome = DescentOutcome.TERMINAL,
                nextTier = null,
                nextTarget = null,
                opensExitWindow = true,
                clearsTarget = false,
                reason = "抵达恒星系（终点），开 10 s 退出窗口",
            )
        }

        // 星体（恒星 / 行星 / 卫星）不是跃迁结构：不该走到这条路上。
        // 保守处理成"不降档、不清目标"，让上层的既有逻辑继续跑，而不是强行降级。
        if (arrivedKind.isCelestialBody) {
            return DescentPlan(
                arrivedKind = arrivedKind,
                outcome = DescentOutcome.DEAD_END,
                nextTier = null,
                nextTarget = null,
                opensExitWindow = false,
                clearsTarget = false,
                reason = "「${arrivedKind.label}」不是跃迁结构，不做下潜",
            )
        }

        if (overdrive) {
            return DescentPlan(
                arrivedKind = arrivedKind,
                outcome = DescentOutcome.OVERSHOOT,
                nextTier = null,
                nextTarget = null,
                opensExitWindow = false,
                clearsTarget = true,
                reason = "越界档冲过「${arrivedKind.label}」航点：清目标、保持档位与速度",
            )
        }

        val expectedChildKind = childKindOf(arrivedKind)
        if (expectedChildKind == null) {
            return DescentPlan(
                arrivedKind = arrivedKind,
                outcome = DescentOutcome.DEAD_END,
                nextTier = null,
                nextTarget = null,
                opensExitWindow = false,
                clearsTarget = true,
                reason = "「${arrivedKind.label}」没有下级跃迁结构",
            )
        }

        val children = runCatching { childrenOf(arrivedId) }.getOrDefault(emptyList())
            .filter { it.kind == expectedChildKind }
        // 预定落点链优先：它保证"导航预告 / 真正停靠 / 下潜方向"是同一个行星系
        val nextTarget =
            plannedChild?.takeIf { it.kind == expectedChildKind }
                ?: nearestToHeading(children, heading)
        if (nextTarget == null) {
            // 没有登记成员**不是错过**（2026-11-16 修正，BUG-0107）：玩家确实飞到了这个结构，
            // 只是目标表里没有它的成员（星图只把抽样出来的群展开成目标，锁一个抽样外的群
            // 就会出现"表里查不到成员"）。按错过处理会当场清掉锁定 —— 玩家看到的是
            // "只降了一档，目标就没了"，而离恒星际跃迁还有好几档没走。
            //
            // 所以按**终点**处理：就地落在这个结构上（`FlightSession.arriveAtTarget` 在
            // 落点解析不出来时用 `locationAfterArrival` 写层级 + 目标自身方向停靠），
            // 锁定由"抵达"这条既有路径清掉，而不是被"错过"抢走。
            return DescentPlan(
                arrivedKind = arrivedKind,
                outcome = DescentOutcome.TERMINAL,
                nextTier = null,
                nextTarget = null,
                opensExitWindow = true,
                clearsTarget = false,
                reason = "「${arrivedKind.label}」没有登记${expectedChildKind.label}成员：按终点落在结构上",
            )
        }

        val nextTier = tierBelow(arrivedKind, tier)
        if (nextTier == null) {
            return DescentPlan(
                arrivedKind = arrivedKind,
                outcome = DescentOutcome.DEAD_END,
                nextTier = null,
                nextTarget = nextTarget,
                opensExitWindow = false,
                clearsTarget = false,
                reason = "当前不是跃迁档，无法降档转向「${nextTarget.name}」",
            )
        }

        return DescentPlan(
            arrivedKind = arrivedKind,
            outcome = DescentOutcome.WAYPOINT,
            nextTier = nextTier,
            nextTarget = nextTarget,
            opensExitWindow = false,
            clearsTarget = false,
            reason = "「${arrivedKind.label}」是航点：降档到「${nextTier.titleZh}」，转向「${nextTarget.name}」",
        )
    }

    /**
     * 抵达上级结构时该降到哪一档：**按天文嵌套结构必须降一档**（2026-11-15 新规则）。
     *
     * ## 为什么"降一档"而不是"降到某个固定档"
     *
     * 旧实现把档位绑在天文层级上（抵达团 ⇒ 星系跃迁、抵达星系 ⇒ 行星系跃迁）。
     * 2026-11-15 起档位改为**距离分级**（`ThrottleTier.tierForDistance`），同一个
     * 星系航段在 3 kly 与 300 kly 两种情形下会落在不同档 —— 再按"结构 ⇒ 固定档"
     * 就必然出现"档位被强行拉到一个跑不完这段距离的档"（旧缺陷：24 kly 要飞 7.7 小时）。
     *
     * 所以结构这一轴只负责一件事：**每深入一层结构必须降一档**（这是演出的节拍，
     * 玩家要看到"又近了一层"）。降到哪一档由当前位置决定，不是由结构名决定。
     *
     * 距离那一轴由 [tierForLeg] 在拿到下一段真实行程之后再补一刀（只许更低，不许更高），
     * 于是"结构降档"与"距离降档"叠加成最终档位。
     *
     * @param arrivedKind 抵达的结构层级
     * @param tier 当前档位
     * @return 降一档后的档位（**不低于最底一跃迁档**）；行星系 / 星体返回 `null`（它们不是航点）
     */
    fun tierBelow(arrivedKind: WarpTargetKind, tier: ThrottleTier): ThrottleTier? =
        when (arrivedKind) {
            WarpTargetKind.GALAXY_CLUSTER, WarpTargetKind.GALAXY ->
                if (tier.isJump) {
                    // 已经是最底一跃迁档时"降一档"会掉进超巡 —— 那等于抵达星系就退出跃迁，
                    // 而下一段还要飞到星系里的行星系。停在原档：演出上已经是"最慢的跃迁"，
                    // 距离那一刀（[tierForLeg]）仍会把它压到该有的档。
                    val lower = TierController.lower(tier)
                    if (lower.isJump) lower else tier
                } else {
                    null
                }
            else -> null
        }

    /**
     * 航点降档之后再按**下一段行程**补一刀（2026-11-15 新规则）。
     *
     * 规则原话：结构层级那一档是"必须降"，距离那一档是"可以再降"，两者取**更低**的那个：
     *
     * | 情形 | 结构档 | 距离档 | 结果 |
     * | --- | --- | --- | --- |
     * | 45 Gly 抵达星系，下一段 100 kly | 超星系团（降一档） | 星系际（100 kly ÷ 60 s = 1.7 kly/s） | **星系际** |
     * | 330 kly 抵达星系，下一段 24 kly | 星系群 | 星系内 | **星系内** |
     * | 20 kly 抵达星系，下一段 12 kly | 星区 | 星区 | 星区 |
     *
     * **只许降、不许升**：抵达那一刻玩家的杆位没变，速度应该往下走（演出节拍），
     * 需要更快时由"距离决定升档上限"在随后几秒里自然升回去（玩家压着越界档）。
     *
     * @param mandatoryTier 结构层级要求降到的档
     * @param legLightYears 下一段航程（光年）
     * @return 实际应用的档位
     */
    fun tierForLeg(mandatoryTier: ThrottleTier, legLightYears: Double): ThrottleTier {
        val distanceTier = ThrottleTier.tierForDistance(legLightYears)
        return if (distanceTier.ordinal < mandatoryTier.ordinal) distanceTier else mandatoryTier
    }

    /**
     * 该结构的下一级是什么。
     *
     * @param arrivedKind 抵达的层级
     * @return 下级结构层级；行星系 / 星体返回 `null`
     */
    fun childKindOf(arrivedKind: WarpTargetKind): WarpTargetKind? =
        when (arrivedKind) {
            WarpTargetKind.GALAXY_CLUSTER -> WarpTargetKind.GALAXY
            WarpTargetKind.GALAXY -> WarpTargetKind.PLANETARY_SYSTEM
            else -> null
        }

    /**
     * 该结构的上一级是什么（[childKindOf] 的逆）。
     *
     * 越过目标之后"越界档自动补一个目标"要补的是**更大一级**结构：补回同一个行星系
     * 会让玩家刚错过它就又被锁回去，10 秒窗口重开、逼近调度重来，永远到不了站
     *（2026-11-15 实测：1e-6 ly 的航段在"窗口到期 → 重新捕获 → 再逼近"里死循环）。
     *
     * @param kind 当前锁定的层级
     * @return 上级结构层级；星系团 / 星体返回 `null`（没有更大的可跃迁结构）
     */
    fun parentKindOf(kind: WarpTargetKind): WarpTargetKind? =
        when (kind) {
            WarpTargetKind.PLANETARY_SYSTEM -> WarpTargetKind.GALAXY
            WarpTargetKind.GALAXY -> WarpTargetKind.GALAXY_CLUSTER
            else -> null
        }

    /**
     * 航点之间的**航段行程**（光年）：子结构与上级结构的真实距离差。
     *
     * ## 为什么不是"子结构的 distanceLightYears"
     *
     * `WarpTarget.distanceLightYears` 是**从太阳算的日心距离**，不是"从上一个航点算的间隔"。
     * 抵达一个 65 Mly 的星系团之后再拿它成员星系的 65 Mly 当日心距离，等于让玩家
     * **把整段距离重飞一遍** —— 行星系跃迁最快 4 ly/s，那是几十万年。
     *
     * 真实可用的量是**两者之差**：同一片结构里的成员距离差就是"沿视线方向还要多飞多远"，
     * 再配上"落点取径向距离差最小的那个成员"（`WarpLanding.edgeMemberOf`），
     * 航段通常只有几 ly – 几 kly，几十秒到几分钟（2026-11-15 负责人选择）。
     *
     * ## 为什么有下限
     *
     * 星图里"星系群中心星系"与群本身是同一个位置，差值为 **0**：0 光年的航段会让
     * `剩余时间 = 0` 当帧就到站，档位与震动连着发生两次，看起来像瞬移过级。
     * 下限取"新档满杆 1 秒的行程"，保证每段都至少有一帧以上的飞行。
     *
     * @param child 下一级子结构
     * @param parent 刚抵达的上级结构
     * @param tier 降到的**新**档位（航段按新档的行程标定下限）
     * @return 航段行程（ly，`> 0`）
     */
    fun legDistanceLightYears(child: WarpTarget, parent: WarpTarget, tier: ThrottleTier): Double {
        val separation = abs(child.distanceLightYears - parent.distanceLightYears)
        val floor =
            tier.speedBandKmPerSecond().max / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR *
                MINIMUM_LEG_SECONDS
        return max(separation, floor)
    }

    /**
     * 从成员里取**与船头夹角最小**的那一个。
     *
     * ## 为什么是"夹角最小"而不是"距离最近"
     *
     * 抵达时飞船正朝前方飞，转向的代价正比于夹角。取几何最近会让"身后那颗"
     * 被选中，玩家看到的是飞船原地掉头 —— 需求原文是"朝前方最近的成员"。
     *
     * 船头退化（零向量）或所有成员方向都退化时退回"距离最近"，并保证结果确定性
     * （同距离取 id 字典序小的），这样同一场景两次运行选中的一定是同一颗。
     *
     * @param candidates 候选成员（同一层级）
     * @param heading 船头方向（不必归一化）
     */
    fun nearestToHeading(candidates: List<WarpTarget>, heading: Vec3): WarpTarget? {
        if (candidates.isEmpty()) return null
        val headingLength = heading.length()
        if (headingLength < MINIMUM_HEADING_LENGTH) {
            return candidates.sortedWith(
                compareBy({ it.distanceLightYears }, { it.id }),
            ).first()
        }
        val unitHeading = heading / headingLength
        return candidates.sortedWith(
            compareByDescending<WarpTarget> { Vec3.dot(it.direction.normalized(), unitHeading) }
                .thenBy({ it.distanceLightYears })
                .thenBy({ it.id }),
        ).first()
    }

    /**
     * 把前进速度从一档重标定到另一档（**不清零**）。
     *
     * ## 不变量是"行程比例"，不是"速度值"
     *
     * 档位之间差 4–6 个数量级（`ThrottleTier` 的定标），把 1.2×20 km/s 直接当成
     * 新档的 km/s 会让飞船瞬间掉到"静止"。所以要选一个跨档不变的无量纲量：
     * 这里取**本档前进行程比例** `f ∈ [0,1]`：
     *
     * ```
     * f    = ln(v / v_min) / ln(v_max / v_min)      （v_min > 0 的档）
     * v'   = v_min' · (v_max' / v_min')^f
     * ```
     *
     * 这就是 §4.2 那条"按新档区间做对数重标定"（取 `α = 1`）。
     * 亚光速档的 `v_min = 0`（对数发散），改用该档自己的平方曲线
     * `v = v_max · f²`（与 `ThrottleLever.forwardSpeedKmPerSecond` 一致），
     * 这样"降到亚光速"不会把有速度的飞船算成 0。
     *
     * ## 结果一定落在新档区间内
     *
     * 越界档时 `v` 可以等于旧档 `v_max`，浮点误差可能让 `f` 略微超过 1；
     * 出口按新档区间夹紧，保证"重标定之后一定是合法速度"。
     *
     * @param speedKmPerSecond 前进速度（km/s，`>= 0`；负值按 0 处理）
     * @param from 原档位
     * @param to 目标档位
     * @return 重标定后的前进速度（km/s，落在 `to.speedBandKmPerSecond()` 内）
     */
    fun rescaleForwardSpeed(speedKmPerSecond: Double, from: ThrottleTier, to: ThrottleTier): Double {
        val fromBand = from.speedBandKmPerSecond()
        val toBand = to.speedBandKmPerSecond()
        // NaN 与负值按"没有速度"处理；+Inf 保留下来（夹紧到上限）而不是当成 0 ——
        // 把"无穷快"算成"静止"会让一次异常读数表现成飞船突然停住，比夹到上限更糟。
        val safeSpeed = when {
            speedKmPerSecond.isNaN() -> 0.0
            speedKmPerSecond < 0.0 -> 0.0
            else -> speedKmPerSecond
        }
        val fraction = travelFractionOf(safeSpeed, fromBand.min, fromBand.max)
        val rescaled = speedAtFraction(fraction, toBand.min, toBand.max)
        if (rescaled.isNaN()) return toBand.min
        return rescaled.coerceIn(toBand.min, toBand.max)
    }

    /**
     * 速度在某一档里的**前进行程比例**（`0..1`）。
     *
     * @param speedKmPerSecond 速度（km/s，`>= 0`）
     * @param bandMin 档位下限（可以为 0）
     * @param bandMax 档位上限
     * @return 行程比例；速度不在区间内时夹到 0 或 1
     */
    fun travelFractionOf(speedKmPerSecond: Double, bandMin: Double, bandMax: Double): Double {
        if (bandMax <= bandMin) return 0.0
        val speed = speedKmPerSecond.coerceIn(bandMin, bandMax)
        return if (bandMin <= 0.0) {
            // 亚光速：v = v_max · f²（`ThrottleLever` 的平方曲线）
            if (bandMax <= 0.0) 0.0 else sqrt((speed / bandMax).coerceIn(0.0, 1.0))
        } else {
            val span = bandMax / bandMin
            if (span <= 1.0) 0.0 else ln(speed / bandMin) / ln(span)
        }.coerceIn(0.0, 1.0)
    }

    /**
     * 行程比例 → 该档速度（`0..1` 的反函数，见 [travelFractionOf]）。
     *
     * @param fraction 行程比例（会被夹到 `0..1`）
     * @param bandMin 档位下限（可以为 0）
     * @param bandMax 档位上限
     * @return 速度（km/s）
     */
    fun speedAtFraction(fraction: Double, bandMin: Double, bandMax: Double): Double {
        val f = fraction.coerceIn(0.0, 1.0)
        if (bandMax <= bandMin) return bandMin
        return if (bandMin <= 0.0) {
            bandMax * f * f
        } else {
            bandMin * (bandMax / bandMin).pow(f)
        }
    }

    /** 船头方向长度低于它就当作"没有船头"（与 `Vec3.normalized` 的判零阈值同量级）。 */
    private const val MINIMUM_HEADING_LENGTH = 1e-6f

    /**
     * 航段最短行程（秒，按新档满杆速度折算）：只为避免"0 光年航段当帧到站"。
     * 见 [legDistanceLightYears]。
     */
    const val MINIMUM_LEG_SECONDS = 1.0
}
