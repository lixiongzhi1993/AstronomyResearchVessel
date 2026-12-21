package com.spacetraveler.universe

/**
 * 一个装载项的**建件状态**。
 *
 * 只表达"排到哪一步了"，不表达"建得好不好"：失败会立刻降级（[LoadPipeline.onFailed]），
 * 状态回到 [QUEUED] 并带着更低的层级 —— 不允许"等它成功"阻塞抵达表演。
 */
enum class LoadStageState {
    /** 排队中（还没开始建件）。 */
    QUEUED,

    /** 已经开始建件，等回调。 */
    BUILDING,

    /** 该层级已就位。 */
    READY,

    /** 已降到最低层级仍失败（本帧不画独立实体，退共享层）。 */
    FAILED,
}

/**
 * 本帧要**真正开始建**的一项（组合根拿它去调具体建件器）。
 *
 * @param id 目标 id
 * @param tier 建哪一档
 * @param role 角色（决定后续是否允许继续升档）
 * @param estimatedCostMs 采用的成本估计（毫秒；只用于预算记账与日志）
 */
data class LoadJob(
    val id: String,
    val tier: RenderTier,
    val role: RenderRole,
    val estimatedCostMs: Double,
)

/**
 * 一次失败降级的记录（对应日志 `LOAD-DEGRADE`）。
 *
 * @param id 目标 id
 * @param fromTier 失败的层级
 * @param toTier 降到的层级（`null` = 已到最低档，本次不画独立实体）
 * @param reason 原因（建件器给的字符串，只进日志）
 */
data class LoadDegrade(
    val id: String,
    val fromTier: RenderTier,
    val toTier: RenderTier?,
    val reason: String,
)

/**
 * 闲置释放的记录（对应日志 `LOAD-RELEASE`）。
 *
 * @param id 目标 id
 * @param releasedTier 被释放掉的最高层级（GPU 内存在这里）
 * @param keptTier 保留的层级（通常是 `PLATE`；`null` = 连贴片都没有）
 */
data class LoadRelease(
    val id: String,
    val releasedTier: RenderTier,
    val keptTier: RenderTier?,
)

/**
 * 一帧装载泵的结果。
 *
 * @param started 本帧开始建的项（至多 [LoadPipeline.MAX_STARTS_PER_TICK] 个）
 * @param spentMs 本帧装载泵花掉的预算（毫秒）
 * @param released 本帧闲置释放的项
 * @param skippedByBudget 因为预算不够而顺延的项数（顺延不是失败，下一帧继续）
 */
data class LoadTick(
    val started: List<LoadJob>,
    val spentMs: Double,
    val released: List<LoadRelease>,
    val skippedByBudget: Int,
)

/**
 * 一个装载项的对外读数（`LOAD-STAGE` 探针用）。
 *
 * @param id 目标 id
 * @param role 角色
 * @param arrivalTier 入场级别（可能是降级后的值；`null` = 已判失败）
 * @param readyTier 已就位的最高层级（`null` = 一级都没好）
 * @param state 当前状态
 * @param idleSeconds 连续"不属于任何角色"的秒数（≥ 20 触发释放）
 */
data class LoadStatus(
    val id: String,
    val role: RenderRole,
    val arrivalTier: RenderTier?,
    val readyTier: RenderTier?,
    val state: LoadStageState,
    val idleSeconds: Double,
)

/**
 * **分级装载流水线**（纯 Kotlin，可 JVM 测；方案 §8）。
 *
 * ## 它解决的问题
 *
 * 旧实现是"全有或全无"：`setLegLoadReadyProbe` 只回答 `ready / not ready`，
 * 而天体层冷启实测 73 s（KB C86）—— 这 73 s 里抵达表演一次也开不了。
 *
 * 本类把装载拆成"按渲染层级排队"，抵达表演只要求**入场级别**就位，其余级别在表演的
 * 5–10 s 里热替换。
 *
 * ## 五条规则（全部可断言）
 *
 * 1. **主目标全级别优先**：主目标的排队位置永远在次目标之前。
 * 2. **次目标封顶 `PLATE`**：`LOW` 以上的建件只给主目标（`roleCeiling` 是硬上限）。
 * 3. **同帧预算**：装载泵每帧 ≤ [FRAME_BUDGET_MS]，与 `pumpPendingBuilds` 的 8 ms
 *    合计 ≤ [TOTAL_FRAME_BUDGET_MS]；超预算顺延（不是取消）。
 * 4. **失败降级**：某级失败 ⇒ 立刻降到下一档并记录 [LoadDegrade]，不阻塞抵达表演。
 * 5. **取消保留 + 闲置过期**：目标离开视野只取消排队、保留已就位级别；连续 20 s
 *    不属于任何角色 ⇒ 释放到 `PLATE` 以下（只降不拆）。
 *
 * ## 线程约定
 *
 * 只在组合根的帧回调里读写，不加锁。回调（建件完成 / 失败）允许来自主线程的任何时刻，
 * 但必须在同一帧线程调用 —— 与 `PortholeEditorHost` 的现有约定一致。
 *
 * @param tierCostMs 各层级的**建件启动成本**估计（毫秒）。可注入：真机与模拟器差一个量级，
 *   测试用固定值。缺省见 [DEFAULT_COST_MS]
 */
class LoadPipeline(
    private val tierCostMs: (RenderTier) -> Double = { DEFAULT_COST_MS.getValue(it) },
) {

    /** 一个目标在流水线里的全部状态（可变；外部只能经 [statusOf] 读快照）。 */
    private class Entry(
        val id: String,
        var role: RenderRole,
        /** 入场级别：抵达表演开始前必须就位的最低层级（会被失败降级改写）。 */
        var arrivalTier: RenderTier?,
        /** 这个角色允许建到的最高层级（主目标 = 完整层级，其余封顶 `PLATE`）。 */
        var buildCeiling: RenderTier,
        var readyTier: RenderTier? = null,
        var state: LoadStageState = LoadStageState.QUEUED,
        /**
         * 已取消排队（目标离开视野 / 闲置释放）。
         *
         * 只停止**开始新的层级**，已就位级别原样保留（评审 R15 的前半段）。
         * 再次 [request] 会清掉它。
         */
        var cancelled: Boolean = false,
        var lastActiveSeconds: Double = 0.0,
        var requestOrder: Long = 0L,
    )

    private val entries = LinkedHashMap<String, Entry>()

    /** 请求序号：同角色同层级时按先来后到排（可复现，测试不依赖哈希顺序）。 */
    private var nextOrder: Long = 0L

    /**
     * 请求（或更新）一个目标的装载。
     *
     * 同一 id 重复请求是**更新**：角色 / 入场级别可以变，已就位的层级保留
     * （不拆件 —— 拆件比留着贵）。
     *
     * @param id 目标 id
     * @param role 本帧角色
     * @param arrivalTier 抵达表演要求的入场级别
     * @param fullTier 这个目标"完整"应到的层级（`tierFromAngle` 的结果）
     * @param nowSeconds 当前时刻（秒，单调时钟）
     */
    fun request(
        id: String,
        role: RenderRole,
        arrivalTier: RenderTier,
        fullTier: RenderTier,
        nowSeconds: Double,
    ) {
        val ceiling = buildCeilingOf(role, fullTier)
        val arrival = RenderTiers.strictest(arrivalTier, ceiling)
        val existing = entries[id]
        if (existing == null) {
            entries[id] =
                Entry(
                    id = id,
                    role = role,
                    arrivalTier = arrival,
                    buildCeiling = ceiling,
                    lastActiveSeconds = nowSeconds,
                    requestOrder = nextOrder++,
                )
            return
        }
        existing.role = role
        existing.arrivalTier = arrival
        // 角色变化会让"允许建到哪一档"变化（主 → 次 要收窄）
        existing.buildCeiling = ceiling
        existing.cancelled = false
        existing.lastActiveSeconds = nowSeconds
        if (existing.state == LoadStageState.FAILED) existing.state = LoadStageState.QUEUED
    }

    /**
     * 取消一个目标的排队（目标离开视野 / 目标改变）。
     *
     * **保留已就位级别**（评审 R15 的前半段）：拆件比留着贵，且贴片可以当兜底。
     * 在途的那一层也保留（它建完就用，不浪费）；再 [request] 会重新允许排队。
     *
     * @param id 目标 id
     */
    fun cancel(id: String) {
        val entry = entries[id] ?: return
        entry.cancelled = true
    }

    /**
     * 标记本帧"仍属于某个角色"的目标集合；其余目标的闲置计时开始累积。
     *
     * 闲置超过 [IDLE_RELEASE_SECONDS] 的目标由 [advance] 释放到 `PLATE` 以下。
     *
     * @param nowSeconds 当前时刻（秒）
     * @param activeIds 本帧分类里角色不是 `AMBIENT` 的 id 集合
     */
    fun markActive(nowSeconds: Double, activeIds: Set<String>) {
        for (entry in entries.values) {
            if (entry.id in activeIds) entry.lastActiveSeconds = nowSeconds
        }
    }

    /**
     * 推进一帧：先处理闲置释放，再按预算开始建件。
     *
     * @param nowSeconds 当前时刻（秒）
     * @param alreadySpentMs 本帧别处（`pumpPendingBuilds`）已经花掉的毫秒
     * @return 本帧要做的事（开始哪些建件 / 释放了哪些）
     */
    fun advance(
        nowSeconds: Double,
        alreadySpentMs: Double = 0.0,
    ): LoadTick {
        val releases = releaseIdle(nowSeconds)
        val selection = nextJob(alreadySpentMs)
        val job = selection.job
        if (job == null) {
            return LoadTick(
                started = emptyList(),
                spentMs = 0.0,
                released = releases,
                skippedByBudget = selection.skippedByBudget,
            )
        }
        val entry = entries.getValue(job.id)
        entry.state = LoadStageState.BUILDING
        return LoadTick(
            started = listOf(job),
            spentMs = job.estimatedCostMs,
            released = releases,
            skippedByBudget = selection.skippedByBudget,
        )
    }

    /**
     * 报告某一层就位。
     *
     * @param id 目标 id
     * @param tier 就位的层级
     * @param nowSeconds 当前时刻（秒）
     */
    fun onReady(id: String, tier: RenderTier, nowSeconds: Double) {
        val entry = entries[id] ?: return
        // readyTier 记"已就位的**最高**层级"：建到更高层时不能被 strictest 压回去
        val previous = entry.readyTier
        entry.readyTier = if (previous == null || tier.ordinal > previous.ordinal) tier else previous
        entry.state = LoadStageState.READY
        entry.lastActiveSeconds = nowSeconds
    }

    /**
     * 报告某一层失败：**立刻降级**，不等它成功。
     *
     * 降级同时收窄 [Entry.buildCeiling]，否则下一帧会再挑同一层重试，形成死循环
     * （失败 → 排队 → 又挑它 → 又失败）。
     *
     * @param id 目标 id
     * @param tier 失败的层级
     * @param reason 原因（只进日志）
     * @return 降级记录（`toTier = null` 表示已到最低档 `PLATE`，本目标本次放弃）
     */
    fun onFailed(id: String, tier: RenderTier, reason: String): LoadDegrade? {
        val entry = entries[id] ?: return null
        val lower = lowerTier(tier)
        entry.arrivalTier = lower
        // 失败的那一层及以上的层级本次不再尝试（`null` = 连 `PLATE` 都建不出来）
        entry.buildCeiling = RenderTiers.strictest(entry.buildCeiling, lower)
        entry.state = if (lower == null) LoadStageState.FAILED else LoadStageState.QUEUED
        return LoadDegrade(id = id, fromTier = tier, toTier = lower, reason = reason)
    }

    /** 入场级别（抵达表演开始前必须就位的最低层级）；`null` = 已判失败 / 未请求。 */
    fun arrivalTierOf(id: String): RenderTier? = entries[id]?.arrivalTier

    /** 入场级别是否已就位。 */
    fun isArrivalReady(id: String): Boolean {
        val entry = entries[id] ?: return false
        val arrival = entry.arrivalTier ?: return false
        val ready = entry.readyTier ?: return false
        return ready.ordinal >= arrival.ordinal
    }

    /** 目标的当前读数（探针用）。 */
    fun statusOf(id: String, nowSeconds: Double = 0.0): LoadStatus? {
        val entry = entries[id] ?: return null
        return LoadStatus(
            id = entry.id,
            role = entry.role,
            arrivalTier = entry.arrivalTier,
            readyTier = entry.readyTier,
            state = entry.state,
            idleSeconds = (nowSeconds - entry.lastActiveSeconds).coerceAtLeast(0.0),
        )
    }

    /** 一行汇总（`RENDER-TARGET` / `LOAD-STAGE` 探针用）。 */
    fun describe(): String {
        val ready = entries.values.count { it.state == LoadStageState.READY }
        val building = entries.values.count { it.state == LoadStageState.BUILDING }
        val queued = entries.values.count { it.state == LoadStageState.QUEUED }
        val failed = entries.values.count { it.state == LoadStageState.FAILED }
        return "装载 就位=$ready 在建=$building 排队=$queued 失败=$failed"
    }

    // ─── 内部 ──────────────────────────────────────────────────────────────

    /**
     * 本目标允许建到的最高层级。
     *
     * 主目标拿到完整层级；其余角色**封顶 `PLATE`**（方案 §8.2 第 2 条）。
     */
    private fun buildCeilingOf(role: RenderRole, fullTier: RenderTier): RenderTier =
        if (role == RenderRole.PRIMARY) {
            RenderTiers.strictest(fullTier, RenderTiers.roleCeiling(role))
        } else {
            RenderTiers.strictest(fullTier, RenderTiers.roleCeiling(role), RenderTier.PLATE)
        }

    /**
     * 选本帧要开始建的那一项。
     *
     * 排序（稳定）：
     * 1. 角色：`PRIMARY` 最先，`SALIENT` / `SECONDARY` 次之，`AMBIENT` 最后；
     * 2. 层级：**入场级别低的先建**（抵达表演的门槛是入场级别，先把门槛垫上）；
     * 3. 请求顺序。
     *
     * 预算门：本帧已经花掉 [alreadySpentMs] 时，若再加一项会越过
     * [TOTAL_FRAME_BUDGET_MS]，则**整个跳过**（顺延到下一帧，不是取消）。
     * 本帧一分钱没花时仍放行一项 —— 进度优先，代价在 `LOAD-STAGE` 里可见。
     *
     * @return 选中的任务 + 因预算放弃的项数
     */
    private fun nextJob(alreadySpentMs: Double): JobSelection {
        val candidates =
            entries.values
                .asSequence()
                // READY 也要考虑：入场级别就位后还要继续升到 buildCeiling（`nextTierToBuild` 兜住上限）
                .filter { !it.cancelled && (it.state == LoadStageState.QUEUED || it.state == LoadStageState.READY) }
                .mapNotNull { entry -> nextTierToBuild(entry)?.let { entry to it } }
                .sortedWith(
                    compareBy<Pair<Entry, RenderTier>> { roleRank(it.first.role) }
                        .thenBy { it.second.ordinal }
                        .thenBy { it.first.requestOrder },
                )
                .toList()
        if (candidates.isEmpty()) return JobSelection(null, 0)
        var skipped = 0
        for ((entry, tier) in candidates) {
            val cost = tierCostMs(tier)
            val total = alreadySpentMs + cost
            if (total > TOTAL_FRAME_BUDGET_MS) {
                skipped++
                // 一项就超总预算、而本帧还没花过钱：仍然放行（否则永远没有人开始建）
                if (alreadySpentMs <= 0.0) {
                    return JobSelection(LoadJob(entry.id, tier, entry.role, cost), 0)
                }
                continue
            }
            return JobSelection(LoadJob(entry.id, tier, entry.role, cost), skipped)
        }
        return JobSelection(null, skipped)
    }

    /** [nextJob] 的结果：选中的任务（可空）+ 因预算顺延的项数。 */
    private class JobSelection(val job: LoadJob?, val skippedByBudget: Int)

    /**
     * 这个目标下一步该建哪一层。
     *
     * 只建"还没就位、且不超过 [Entry.buildCeiling] 的最高层级"；一级都没有时从入场级别
     * 或构建上限里取较低的那个（先让抵达门槛成立）。
     */
    private fun nextTierToBuild(entry: Entry): RenderTier? {
        val arrival = entry.arrivalTier ?: return null
        val ready = entry.readyTier
        if (ready != null && ready.ordinal >= entry.buildCeiling.ordinal) return null
        if (ready != null && ready.ordinal >= arrival.ordinal) {
            // 入场门槛已过：继续往上建到 buildCeiling
            return tierAfter(ready)?.let { next ->
                if (next.ordinal <= entry.buildCeiling.ordinal) next else null
            }
        }
        return RenderTiers.strictest(arrival, entry.buildCeiling)
    }

    /** 下一层（序数 +1）；`WORLD` 之后没有。 */
    private fun tierAfter(tier: RenderTier): RenderTier? =
        RenderTier.entries.getOrNull(tier.ordinal + 1)

    /**
     * 失败后降到的**下一档**；`PLATE` 之下没有可独立建的档（`POINT` / `BLOB` 由共享层承载）。
     *
     * @param tier 失败的层级
     * @return 下一档；[tier] 已经是 `PLATE` 或更低时返回 `null`
     */
    private fun lowerTier(tier: RenderTier): RenderTier? {
        if (tier.ordinal <= RenderTier.PLATE.ordinal) return null
        return RenderTier.entries[tier.ordinal - 1]
    }

    /** 释放闲置目标：连续 [IDLE_RELEASE_SECONDS] 秒不属于任何角色 ⇒ 降到 `PLATE` 以下。 */
    private fun releaseIdle(nowSeconds: Double): List<LoadRelease> {
        val released = ArrayList<LoadRelease>()
        for (entry in entries.values) {
            val idle = nowSeconds - entry.lastActiveSeconds
            if (idle < IDLE_RELEASE_SECONDS) continue
            val ready = entry.readyTier ?: continue
            if (ready.ordinal <= RenderTier.PLATE.ordinal) continue
            val kept = RenderTier.PLATE
            released += LoadRelease(entry.id, ready, kept)
            entry.readyTier = kept
            entry.state = LoadStageState.READY
            // 释放后不再往下建：下一次被请求时按新角色重新排队
            entry.cancelled = true
            entry.arrivalTier = RenderTiers.strictest(entry.arrivalTier, RenderTier.PLATE)
        }
        return released
    }

    private fun roleRank(role: RenderRole): Int =
        when (role) {
            RenderRole.PRIMARY -> 0
            RenderRole.SALIENT -> 1
            RenderRole.SECONDARY -> 1
            RenderRole.AMBIENT -> 2
        }

    companion object {
        /** 装载泵每帧预算（毫秒）。 */
        const val FRAME_BUDGET_MS: Double = 6.0

        /** 与 `pumpPendingBuilds` 合计的帧预算上限（毫秒）。 */
        const val TOTAL_FRAME_BUDGET_MS: Double = 10.0

        /** 每帧最多开始几个建件（与 T3 的时间闸门同一条纪律：至少一个、不贪多）。 */
        const val MAX_STARTS_PER_TICK: Int = 1

        /** 闲置多久释放到 `PLATE` 以下（秒）。 */
        const val IDLE_RELEASE_SECONDS: Double = 20.0

        /**
         * 各层级的**建件启动成本**估计（毫秒）。
         *
         * 来源与量级：
         * - `PLATE` 512² 离屏烘焙 + 上传 ≈ 0.3 s（KB C87）—— 但那是**后台**烘焙，
         *   主线程只付"提交 + 绑参数"，这里按 0.4 ms 计；
         * - `LOW` 星系底盘 32² ≈ 1.2 s（KB C67）同样是后台，主线程计 1.2 ms；
         * - `PROXY` / `SHELL` 只提交已有资源，计 1.5 ms / 1.2 ms；
         * - `WORLD` 走 T3 的 100 ms/帧闸门，不在这里一次建完，计 6 ms（本泵的整帧预算）。
         *
         * 这些数字**是预算记账用的**，不是实测帧耗时；真机 / 模拟器差异由
         * [LoadPipeline] 的构造参数注入替换。
         */
        val DEFAULT_COST_MS: Map<RenderTier, Double> =
            mapOf(
                RenderTier.POINT to 0.0,
                RenderTier.BLOB to 0.0,
                RenderTier.PLATE to 0.4,
                RenderTier.LOW to 1.2,
                RenderTier.PROXY to 1.5,
                RenderTier.SHELL to 1.2,
                RenderTier.WORLD to 6.0,
            )
    }
}
