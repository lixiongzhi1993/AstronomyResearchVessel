package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.adapter.BodyDiscSkin
import java.util.Locale

/**
 * 一帧的输入（组合根每帧填一次）。
 *
 * @param nowSeconds 单调时钟（秒）
 * @param deltaSeconds 本帧步长（秒）
 * @param candidates 本帧候选（天球层当前画得出来的那些天体）
 * @param forward 眼位前向（**天球系**单位向量；不可信时调用方不要调 [RenderTierPump.update]）
 * @param navTargetId 导航目标 id（`null` = 无导航目标）
 * @param loadEstimateSeconds 装载耗时估计（秒；用于预判窗，取**上一帧**层级的估计）
 * @param arrivalTier 本段航班的入场级别（`FlightSession.approachArrivalTier`）
 * @param overBudget 外部预算压力信号（帧时间超标等）；内部还有一路来自装载队列自身
 * @param budgetCeiling 超预算时允许压到的层级（`null` = 用 [RenderTierPump.DEFAULT_BUDGET_CEILING]）
 */
data class RenderTierFrameInput(
    val nowSeconds: Double,
    val deltaSeconds: Double,
    val candidates: List<RenderCandidate>,
    val forward: DoubleVec3,
    val navTargetId: String?,
    val loadEstimateSeconds: Double,
    val arrivalTier: RenderTier,
    val overBudget: Boolean = false,
    val budgetCeiling: RenderTier? = null,
    val viewLimitDegrees: Double = RenderTargetClassifier.VIEW_HALF_ANGLE_DEG + RenderTargetClassifier.VIEW_MARGIN_DEG,
)

/**
 * 一帧的输出（组合根读它决定"每个目标画到哪一档"）。
 *
 * @param roles 每个候选的角色
 * @param tiers 每个候选的最终层级（`OFF` 模式下为空 = 退回旧判据）
 * @param primaryId 主目标 id（`null` = 本帧没有）
 * @param secondaryCount 次目标数
 * @param ambientCount 背景候选数
 */
data class RenderTierFrameOutput(
    val roles: Map<String, RenderRole>,
    val tiers: Map<String, RenderTier>,
    val primaryId: String?,
    val secondaryCount: Int,
    val ambientCount: Int,
) {
    /** 某个目标的层级；不在本帧输出里时 `null`（= 调用方按旧判据画）。 */
    fun tierOf(id: String): RenderTier? = tiers[id]

    /** 某个目标的角色；不在本帧输出里时按背景处理。 */
    fun roleOf(id: String): RenderRole = roles[id] ?: RenderRole.AMBIENT

    companion object {
        /** 空输出（`OFF` 模式 / 还没采样眼位）。 */
        val EMPTY =
            RenderTierFrameOutput(
                roles = emptyMap(),
                tiers = emptyMap(),
                primaryId = null,
                secondaryCount = 0,
                ambientCount = 0,
            )
    }
}

/**
 * **渲染分级泵**：把"分类 → 层级 → 分级装载 → 探针"串成一帧一次的动作（纯 Kotlin，可 JVM 测）。
 *
 * ## 它为什么独立成类
 *
 * 方案 §10 第 6 步要求把 `RenderTargetClassifier` / `LoadPipeline` 接到组合根。
 * 组合根（`PortholeEditorHost`）已经两万行，把"每帧分类 + 滞回 + 队列 + 探针"再塞进去
 * 会让它同时承担三种能力，违反 `modular-decoupling.mdc` §二。所以这里只做**编排**：
 * 不碰平台类型、不碰实体，输出只是"每个 id 该画到哪一档"。
 *
 * ## 三条规则（都来自方案正文）
 *
 * 1. **滞回**只在角径维度生效（§4.2）：角色 / 类型 / 预算上限变化时**立即**生效，
 *    否则"导航目标一锁定"要等 0.5 s 才升档，主目标的入场级别会晚到。
 * 2. **预判窗用上一帧的层级估 ETA**（R3）—— 本类只接收已经算好的估计值，
 *    不参与本帧分类，所以不存在"角色↔窗"的循环依赖。
 * 3. **本流水线只管天球层建件**（`pipelineCeiling`，默认 `PROXY`）：
 *    `SHELL` / `WORLD` 由 T2 曲壳带 / T3 地形分带负责（§8.1），不进本队列。
 *
 * ## 线程约定
 *
 * 只在组合根的帧回调里调用，不加锁。
 *
 * @param pipeline 分级装载队列（可注入，测试用固定成本）
 * @param budgetLatch 预算上限的 3 s 滞回
 * @param pipelineCeiling 本流水线能建到的最高层级（`SHELL` / `WORLD` 不归它管）
 * @param buildsPerTier 装载队列**是否接上了真实的按层建件器**。
 *
 *   2026-11-26 起组合根传 `true`（本轮接线）。接线两件事：
 *
 *   1. 渲染侧按计划选建件路径（`PortholeSpace.renderTierPlan`）；
 *   2. `PortholeSpace` 每帧算出**逐天体实际档位**（`drawnTierPlan`，`WORLD`/`SHELL`/
 *      `PROXY`/`LOW`/`PLATE` —— 它就是"按层建件器"的完成回调）与 `failedTierPlan`，
 *      组合根逐天体转给 [reportDrawn] / [reportFailed]。
 *
 *   注意：建件本身仍发生在 `PortholeSpace` 的天体层刷新里（同步、与计划同一帧），
 *   `LoadPipeline.advance` 返回的 `started` 只用于**预算记账与排队顺序**，
 *   这里不另起一套异步建件 —— 两套建件器画同一颗天体会出两份状态。
 *
 *   传 `false` 时：分类与层级照常输出，但**不进队列**、就位问题一律回答 `null`
 *   （调用方退回数据层预加载）。这是 `render tiers off` 之外的第二个退回开关，留给
 *   将来把建件搬到异步线程时使用。
 */
class RenderTierPump(
    private val pipeline: LoadPipeline = LoadPipeline(),
    private val budgetLatch: BudgetCeilingLatch = BudgetCeilingLatch(),
    private val pipelineCeiling: RenderTier = RenderTier.PROXY,
    private val buildsPerTier: Boolean = true,
) {

    /** 迁移开关（方案 R18）：`OFF` = 完整退回"按角径单一判定"的旧实现。 */
    enum class Mode {
        /** 新分级生效。 */
        AUTO,

        /** 新分级关闭：本泵输出空表，调用方按旧判据画。 */
        OFF,
    }

    /** 当前模式（默认 `AUTO`）。 */
    var mode: Mode = Mode.AUTO

    /** 本帧输出（组合根每帧读它）。 */
    var lastOutput: RenderTierFrameOutput = RenderTierFrameOutput.EMPTY
        private set

    /** 上一帧的主 / 次目标签名（`RENDER-TARGET` 只在变化时打）。 */
    private var lastTargetSignature: String? = null

    /** 每个目标的当前层级（滞回用）。 */
    private val tierOf = HashMap<String, RenderTier>()

    /** 每个目标在当前层级停留的秒数（滞回用）。 */
    private val dwellSeconds = HashMap<String, Double>()

    /** 每个目标上一次输出的层级（`TIER-SWITCH` 只在变化时打）。 */
    private val announcedTier = HashMap<String, RenderTier>()

    /** 上一帧装载队列因预算被顺延的任务数（> 0 = 队列有压力，下一次 [update] 要下压）。 */
    private var lastQueueSkippedByBudget: Int = 0

    /**
     * 抵达帧定档（BUG-0208 方案 A+）：抵达表演里目标层级只决定一次，之后整段不换。
     *
     * 为什么不是"装配窗口"：见 [ArrivalTierPin] 的类注释 —— 旧窗口的三条前提
     * （主目标在窗外 / 有 5–10 s 时间窗 / 换件由泵执行）在真实跃迁上一条都不成立。
     */
    private val arrivalPin = ArrivalTierPin()

    /** 待写的日志行（调用方 `drainLogLines()` 后自行落 Logcat）。 */
    private val logLines = ArrayList<String>()

    /**
     * 推进一帧。
     *
     * @param input 本帧输入
     * @return 本帧输出（同时写进 [lastOutput]）
     */
    fun update(input: RenderTierFrameInput): RenderTierFrameOutput {
        if (mode == Mode.OFF) {
            arrivalPin.reset()
            lastOutput = RenderTierFrameOutput.EMPTY
            return lastOutput
        }
        val window =
            RenderTargetClassifier.prefetchWindowSeconds(input.loadEstimateSeconds)
        val frame =
            RenderTargetClassifier.classify(
                candidates = input.candidates,
                forward = input.forward,
                navTargetId = input.navTargetId,
                prefetchWindowSeconds = window,
                viewLimitDegrees = input.viewLimitDegrees,
            )
        val overBudget = input.overBudget || lastQueueSkippedByBudget > 0
        val budgetCeiling =
            budgetLatch.update(
                overBudget = overBudget,
                ceiling = input.budgetCeiling ?: if (overBudget) DEFAULT_BUDGET_CEILING else null,
                deltaSeconds = input.deltaSeconds,
            )

        val roles = LinkedHashMap<String, RenderRole>(input.candidates.size)
        val tiers = LinkedHashMap<String, RenderTier>(input.candidates.size)
        val activeIds = HashSet<String>()
        for (candidate in input.candidates) {
            val role = frame.roleOf(candidate.id)
            roles[candidate.id] = role
            tiers[candidate.id] = resolveTier(candidate, role, budgetCeiling, input.deltaSeconds)
            if (role != RenderRole.AMBIENT) activeIds += candidate.id
        }
        // 抵达帧定档（BUG-0208 A+）：先结**上一帧**的到期账，再覆写被定档的那一个目标。
        // 必须排在进队列之前 —— 队列的 `fullTier` 与渲染侧的 `renderTierPlan` 读的是同一张表，
        // 先入队再改写会出现"计划定档、队列还按分类档建"的两份状态。
        logLines += arrivalPin.advance(input.nowSeconds)
        // 定档名单可能不止一颗（中心天体 + 会跨档的伴星），逐个覆写；不在本帧候选表里的
        // 目标跳过即可 —— 它还没进窗外，等到进表那一帧自然会按定档值建。
        for (pinnedId in arrivalPin.pinnedIds) {
            val pinnedTier = arrivalPin.tierFor(pinnedId) ?: continue
            if (!tiers.containsKey(pinnedId)) continue
            tiers[pinnedId] = pinnedTier
            // 滞回起点跟着定档走：解档之后若按旧起点再推一次，会在解档那一帧多一次换档。
            tierOf[pinnedId] = pinnedTier
            dwellSeconds[pinnedId] = 0.0
        }
        for (candidate in input.candidates) {
            val role = roles.getValue(candidate.id)
            val tier = tiers.getValue(candidate.id)
            announceTierSwitch(candidate, role, tier)
            if (!buildsPerTier) continue
            if (role == RenderRole.AMBIENT) {
                pipeline.cancel(candidate.id)
            } else {
                pipeline.request(
                    id = candidate.id,
                    role = role,
                    arrivalTier = arrivalTierFor(role, tier, input.arrivalTier),
                    fullTier = tier,
                    nowSeconds = input.nowSeconds,
                )
            }
        }
        // 未接线（`buildsPerTier = false`）时**不进队列**：没有建件器就永远等不到回调，
        // 那一条会永久停在 `BUILDING`，并让抵达门一直判"未就位"。
        if (buildsPerTier) {
            pipeline.markActive(input.nowSeconds, activeIds)
            val tick = pipeline.advance(input.nowSeconds, alreadySpentMs = 0.0)
            // 队列被预算顺延过 ⇒ 下一帧按"超预算"处理（§6.4 的同帧预算）。
            // 用**上一帧**的读数而不是本帧：本帧的 `advance` 刚跑完，压力是它给出的结果。
            lastQueueSkippedByBudget = tick.skippedByBudget
            if (tick.released.isNotEmpty()) {
                for (release in tick.released) {
                    logLines +=
                        "LOAD-RELEASE: ${release.id} ${release.releasedTier.titleZh}→" +
                            "${release.keptTier?.titleZh ?: "共享层"}（闲置 ${LoadPipeline.IDLE_RELEASE_SECONDS.toInt()}s）"
                }
            }
        }
        announceRenderTarget(frame, input.candidates, tiers, budgetCeiling)
        lastOutput =
            RenderTierFrameOutput(
                roles = roles,
                tiers = tiers,
                primaryId = frame.primaryId,
                secondaryCount = frame.secondaryIds.size,
                ambientCount = frame.ambientCount,
            )
        return lastOutput
    }

    /**
     * 报告"这个目标已经画到了某一层"（组合根在刷完窗外之后调用）。
     *
     * 就位事件必须来自**真实建件**（§8.1）：没有实体却报就位，抵达表演就会对着空场景放。
     *
     * @param id 目标 id
     * @param drawnTier 当前实际画出来的层级；`null` = 本帧一个实体都没有
     * @param nowSeconds 单调时钟（秒）
     */
    fun reportDrawn(id: String, drawnTier: RenderTier?, nowSeconds: Double) {
        if (!buildsPerTier) return
        if (mode == Mode.OFF) return
        if (drawnTier == null) return
        pipeline.onReady(id, drawnTier, nowSeconds)
    }

    /**
     * 报告某层建件失败（§8.2 第 4 条）。失败立刻降级，不阻塞抵达表演。
     *
     * @return 降级记录（组合根据此打 `LOAD-DEGRADE`）
     */
    fun reportFailed(id: String, tier: RenderTier, reason: String): LoadDegrade? {
        if (!buildsPerTier) return null
        if (mode == Mode.OFF) return null
        val degrade = pipeline.onFailed(id, tier, reason) ?: return null
        logLines +=
            "LOAD-DEGRADE: $id ${degrade.fromTier.titleZh}→" +
                "${degrade.toTier?.titleZh ?: "共享层"} 原因=${degrade.reason}"
        return degrade
    }

    /**
     * 主目标的**入场级别**是否已经就位。
     *
     * @param id 目标 id
     * @return `true` / `false`；本泵没有这个目标的记录时 `null`（调用方退回数据层预加载）
     */
    fun isArrivalReady(id: String?): Boolean? {
        if (!buildsPerTier) return null
        if (mode == Mode.OFF) return null
        val key = id ?: return null
        if (pipeline.statusOf(key) == null) return null
        return pipeline.isArrivalReady(key)
    }

    /**
     * **当前主目标**的入场级别是否已就位（抵达门用）。
     *
     * 为什么不让调用方自己算主目标 id：主目标每帧可能变（导航目标优先，其次是视野最大者），
     * 调用方若缓存一个 id，锁目标一变就会问错对象。这里读泵自己的结论。
     *
     * @return `true` / `false`；`OFF` 模式 / 本帧没有主目标 / 泵还没登记它时 `null`
     *  （调用方退回数据层预加载）
     */
    fun isPrimaryArrivalReady(): Boolean? {
        if (!buildsPerTier) return null
        if (mode == Mode.OFF) return null
        val primaryId = lastOutput.primaryId ?: return null
        if (pipeline.statusOf(primaryId) == null) return null
        return pipeline.isArrivalReady(primaryId)
    }

    /**
     * 把主目标的入场级别降一档（§6.3 ③）。同一次降级由调用方去重。
     *
     * @return 新的入场级别；没有可降的档时 `null`
     */
    fun degradePrimaryArrivalTier(nextTier: RenderTier, nowSeconds: Double): RenderTier? {
        if (!buildsPerTier) return null
        if (mode == Mode.OFF) return null
        val primaryId = lastOutput.primaryId ?: return null
        val status = pipeline.statusOf(primaryId, nowSeconds) ?: return null
        val fullTier = status.readyTier ?: nextTier
        pipeline.request(
            id = primaryId,
            role = RenderRole.PRIMARY,
            arrivalTier = RenderTiers.strictest(nextTier, pipelineCeiling),
            fullTier = RenderTiers.strictest(fullTier, pipelineCeiling),
            nowSeconds = nowSeconds,
        )
        logLines +=
            "LOAD-DEGRADE: $primaryId 入场级别 ${status.arrivalTier?.titleZh ?: "无"}→" +
                "${nextTier.titleZh} 原因=装载超时"
        return nextTier
    }

    /** 取出待写的日志行（取走即清空；组合根逐行 `Log.i`）。 */
    fun drainLogLines(): List<String> {
        if (logLines.isEmpty()) return emptyList()
        val copy = ArrayList<String>(logLines)
        logLines.clear()
        return copy
    }

    /** 一行状态（`render tiers status` 用）。 */
    fun describe(): String {
        val modeText = if (mode == Mode.AUTO) "auto（新分级）" else "off（旧判据）"
        val output = lastOutput
        val format = Locale.US
        // 显著目标的个数必须打出来：它既不是"主"也不是"次"，但**占用了**一名，
        // 不打的话「本帧=15 / 主=无 / 次=0 / 背景=14」这类读数会对不上账
        // （2026-11-26 实测在开局太阳系撞上这一条）。
        val salientCount = output.roles.values.count { it == RenderRole.SALIENT }
        val queueText =
            if (buildsPerTier) {
                pipeline.describe()
            } else {
                // 未接线必须明说：否则「就位=0 在建=0」看起来像队列卡住
                "装载=未接线（就位由数据层回答）"
            }
        return "渲染分级 · 模式=$modeText 本帧=${output.roles.size}(累计=${announcedTier.size})" +
            " 主=${output.primaryId ?: "无"} 显著=$salientCount 次=${output.secondaryCount}" +
            " 背景=${output.ambientCount}" +
                " · $queueText · ${budgetLatch.describe()}" +
                " 抵达定档=${arrivalPin.describe()}" +
                " 帧预算=${"%.1f".format(format, LoadPipeline.FRAME_BUDGET_MS)}ms"
    }

    /**
     * **抵达帧定档**（BUG-0208 方案 A+）：把名单里的天体在接下来一段表演里的层级一次定死。
     *
     * ## 什么时候调
     *
     * 只在"到站那一帧"（`PortholeEditorHost.showArrivalOf`，此时白闪正满盖）调一次。
     * 那一帧 `arrivedBodies` 摆的是扑面**起点**（恒星半角约 0.05°），按本帧角径分类只会得到
     * `POINT` / `BLOB`；整段扑面按那个档画，就是"一张纸板涨到 28° 再突然变成真球"。
     *
     * ## 定档之后
     *
     * [update] 每帧把名单里每个目标的层级覆写为各自的定档值，分类结果不再参与（不升也不降）；
     * 到期（[durationSeconds] 后）或显式 [releaseArrivalPin] 解档，交回常规分级。
     * 解档是**无感**的：定档值本来就是该目标在终点的合法层级，交回后分类算出的还是它。
     *
     * @param requests 定档名单（[ArrivalPinPlanner] 的输出）
     * @param nowSeconds 本帧单调时钟（秒）
     * @param durationSeconds 定档持续时长（秒，取扑面时长）
     * @param skippedCount 名单里被上限截掉的天体数（> 0 时落一行日志）
     */
    fun pinArrivalTargets(
        requests: List<ArrivalPinRequest>,
        nowSeconds: Double,
        durationSeconds: Double,
        skippedCount: Int = 0,
    ) {
        if (mode == Mode.OFF) return
        logLines +=
            arrivalPin.pin(
                requests = requests,
                nowSeconds = nowSeconds,
                durationSeconds = durationSeconds,
                pipelineCeiling = pipelineCeiling,
            )
        if (skippedCount > 0) {
            logLines +=
                "ASSEMBLY: 定档 伴星超额 跳过=$skippedCount" +
                    " 上限=${ArrivalPinPlanner.MAX_PINNED_BODIES}"
        }
    }

    /**
     * 单目标定档的便捷入口（中心天体）。
     *
     * 语义与 [pinArrivalTargets] 完全相同；保留它是因为"只有一颗恒星"的调用点与测试
     * 不需要自己拼一个单元素名单。
     *
     * @param id 目标 id（必须与 `RenderCandidate.id` 同一套）
     * @param endHalfAngleDeg **扑面终点**的物理半角（度）：定档按它判档
     * @param kind 天体类型（决定类型上限：恒星封顶 `LOW`）
     * @param nowSeconds 本帧单调时钟（秒）
     * @param durationSeconds 定档持续时长（秒，取扑面时长）
     */
    fun pinArrivalTarget(
        id: String,
        endHalfAngleDeg: Double,
        kind: RenderBodyKind,
        nowSeconds: Double,
        durationSeconds: Double,
    ) {
        pinArrivalTargets(
            requests =
                listOf(
                    ArrivalPinRequest(
                        id = id,
                        endHalfAngleDeg = endHalfAngleDeg,
                        kind = kind,
                        role = RenderRole.PRIMARY,
                    ),
                ),
            nowSeconds = nowSeconds,
            durationSeconds = durationSeconds,
        )
    }

    /**
     * 解档（幂等）：扑面结束、离开行星系、场景重建时调。
     *
     * @param reason 原因（进 `ASSEMBLY: 解档` 日志）
     */
    fun releaseArrivalPin(reason: String) {
        logLines += arrivalPin.release(reason)
    }

    // ─── 内部 ──────────────────────────────────────────────────────────────

    companion object {
        /**
         * 队列有压力时默认压到的层级（§4.1「装载排队超预算时临时下压一档」）。
         *
         * 取 `LOW` 而不是 `PLATE`：`PROXY → LOW` 是"真球退低模"，画面还有轮廓；
         * 一步退到贴片会让次目标在换档瞬间"换脸"，那是 R2 要挡的形态。
         * 压到 `LOW` 仍不够时再由下一轮的 `budgetCeiling` / 失败降级继续退。
         */
        val DEFAULT_BUDGET_CEILING: RenderTier = RenderTier.LOW
    }

    /**
     * 一个候选的最终层级：滞回只看角径，其余三条上限**立即**生效。
     *
     * @param candidate 候选
     * @param role 本帧角色
     * @param budgetCeiling 本帧预算上限（`null` = 不压）
     * @param deltaSeconds 本帧步长（秒，用于停留计时）
     */
    private fun resolveTier(
        candidate: RenderCandidate,
        role: RenderRole,
        budgetCeiling: RenderTier?,
        deltaSeconds: Double,
    ): RenderTier {
        val previous = tierOf[candidate.id]
        val angleTier =
            if (previous == null) {
                RenderTiers.tierFromAngle(candidate.physicalHalfAngleDegrees)
            } else {
                RenderTiers.applyHysteresis(
                    previous = previous,
                    physicalHalfAngleDegrees = candidate.physicalHalfAngleDegrees,
                    secondsInTier = dwellSeconds[candidate.id] ?: 0.0,
                )
            }
        // `SHELL` / `WORLD` 的离地高度上限（R16）：超过 40 km 必须退真球
        val surfaceLimited =
            if (angleTier.ordinal >= RenderTier.SHELL.ordinal &&
                candidate.altitudeAboveGroundM > RenderTiers.SURFACE_TIER_MAX_ALTITUDE_M
            ) {
                RenderTier.PROXY
            } else {
                angleTier
            }
        val budgeted =
            RenderTiers.applyBudgetCeiling(
                tier = surfaceLimited,
                role = role,
                physicalHalfAngleDegrees = candidate.physicalHalfAngleDegrees,
                altitudeAboveGroundM = candidate.altitudeAboveGroundM,
                budgetCeiling = budgetCeiling,
            )
        val tier =
            RenderTiers.strictest(
                budgeted,
                RenderTiers.typeCeiling(candidate.kind),
                RenderTiers.roleCeiling(role),
                pipelineCeiling,
            )
        // 停留计时：换了档就归零，否则累加
        if (tier == previous) {
            dwellSeconds[candidate.id] = (dwellSeconds[candidate.id] ?: 0.0) + deltaSeconds
        } else {
            dwellSeconds[candidate.id] = 0.0
            tierOf[candidate.id] = tier
        }
        return tier
    }

    /**
     * 这个目标在抵达表演前必须就位的层级。
     *
     * 主目标用本段的入场级别（§5.3）；其余角色只需要 `PLATE`（次目标封顶贴图，§8.2）。
     */
    private fun arrivalTierFor(
        role: RenderRole,
        tier: RenderTier,
        legArrivalTier: RenderTier,
    ): RenderTier =
        if (role == RenderRole.PRIMARY) {
            RenderTiers.strictest(legArrivalTier, tier)
        } else {
            RenderTiers.strictest(RenderTier.PLATE, tier)
        }

    /** `TIER-SWITCH`：每次层级变化打一行（§9.1）。 */
    private fun announceTierSwitch(
        candidate: RenderCandidate,
        role: RenderRole,
        tier: RenderTier,
    ) {
        val previous = announcedTier.put(candidate.id, tier)
        if (previous == null || previous == tier) return
        val reason =
            when {
                RenderTiers.tierFromAngle(candidate.physicalHalfAngleDegrees) != tier ->
                    "角色上限" + role.titleZh
                else -> "角径"
            }
        val format = Locale.US
        logLines +=
            "TIER-SWITCH: ${candidate.id} ${previous.titleZh}→${tier.titleZh}" +
                " 原因=$reason" +
                " θ_phys=${"%.2f".format(format, candidate.physicalHalfAngleDegrees)}°" +
                " θ_disp=${"%.2f".format(format, candidate.displayHalfAngleDegrees)}°"
    }

    /**
     * `RENDER-TARGET`：分类结果变化时打一行（§5.4 / §9.1）。
     *
     * 必须同时带 `θ_phys` 与 `θ_disp`（R17）：只打一个值就分不清层级是角径决定的
     * 还是显示截断造成的。
     */
    private fun announceRenderTarget(
        frame: RenderTargetFrame,
        candidates: List<RenderCandidate>,
        tiers: Map<String, RenderTier>,
        budgetCeiling: RenderTier?,
    ) {
        val format = Locale.US
        fun describe(id: String?): String {
            if (id == null) return "无"
            val candidate = candidates.firstOrNull { it.id == id } ?: return id
            val tier = tiers[id] ?: RenderTier.POINT
            return "$id(${tier.titleZh}" +
                " θ_phys=${"%.2f".format(format, candidate.physicalHalfAngleDegrees)}°" +
                " θ_disp=${"%.2f".format(format, candidate.displayHalfAngleDegrees)}°" +
                " 视线=${"%.1f".format(format, viewAngleDegrees(frame, id))}°)"
        }
        val signature =
            frame.primaryId + "|" + frame.secondaryIds.joinToString(",") + "|" + frame.ambientCount
        if (signature == lastTargetSignature) return
        lastTargetSignature = signature
        // 显著目标必须打出来：它既不是"主"也不是"次"，但它占了背景之外的一名。
        // 少了这一项，「主=无 次=0 背景=14」与本帧候选 15 对不上账（2026-11-26 实测）。
        val salientId = frame.entries.firstOrNull { it.role == RenderRole.SALIENT }?.id
        logLines +=
            "RENDER-TARGET: 主=${describe(frame.primaryId)}" +
                " 显著=${describe(salientId)}" +
                " 次=${frame.secondaryIds.size}[${frame.secondaryIds.joinToString(",") { describe(it) }}]" +
                " 背景=${frame.ambientCount}" +
                " 预算=${budgetCeiling?.titleZh ?: "无"}" +
                " 来源=${frame.primarySource.name}"
    }

    /** 分类结果里某个候选的视线夹角（度）。 */
    private fun viewAngleDegrees(frame: RenderTargetFrame, id: String): Double =
        frame.entries.firstOrNull { it.id == id }?.angleToViewCenterDegrees ?: Double.NaN
}

/**
 * 窗外天体 → 渲染分级用的**天体类型**（[RenderBodyKind]）。
 *
 * ## 为什么这条映射放在这里
 *
 * `SkyBodyKind` 是"窗外画什么"，`RenderBodyKind` 是"层级上限按什么算"，两者不能互相
 * import（一个是 `universe` 的资产类型，一个是分级判据）。组合根若自己写一份 `when`，
 * 以后新增一种天体就会出现"分级表更新了、组合根没更新"。放这里只有一个调用点。
 *
 * 气巨 / 冰巨的判据用**圆面槽**（[BodyDiscSkin]）：`SkyBodyKind.PLANET` 不区分巨行星，
 * 而"能不能贴脸看 / 能不能降落"正是靠这一条分开的。
 *
 * @param kind 窗外类型
 * @param discSkin 圆面图集槽（决定是不是气巨 / 冰巨）
 * @return 分级判据用的类型
 */
fun renderBodyKindOf(
    kind: SkyBodyKind,
    discSkin: BodyDiscSkin = BodyDiscSkin.GENERIC,
): RenderBodyKind =
    when (kind) {
        SkyBodyKind.STAR, SkyBodyKind.NEUTRON_STAR, SkyBodyKind.WHITE_DWARF -> RenderBodyKind.STAR
        SkyBodyKind.BLACK_HOLE -> RenderBodyKind.BLACK_HOLE
        SkyBodyKind.GALAXY -> RenderBodyKind.STRUCTURE
        SkyBodyKind.PLANET ->
            when (discSkin) {
                BodyDiscSkin.GAS_GIANT, BodyDiscSkin.ICE_GIANT -> RenderBodyKind.GAS_GIANT
                else -> RenderBodyKind.ROCKY
            }
    }
