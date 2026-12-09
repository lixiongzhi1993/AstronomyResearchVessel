package com.spacetraveler.frame

import java.util.Locale

/**
 * 自适应调度的**仲裁器**（纯逻辑，可在 JVM 单测里把时序、压力、上下文全部钉死）。
 *
 * ## 它解决的问题
 *
 * 2026-12-07 的帧预算报告（`docs/perf/2026-12-07-frame-budget-and-ablation.md`）结论是：
 * 主线程只用掉一帧的 6.8–16 ms，四核只用 16%，**帧间隔却是 25 ms**。
 * 所以「再多开线程把 CPU 塞满」没有用 —— 有用的是**少做现在没人看的事**。
 *
 * 但现有代码里没有一个地方能回答「现在没人看吗」。7 个闸门各自为政
 * （舷窗 A/B/C、世界内容档、装载泵 6 ms、星图固定 2.5 s、望远镜 cooldown、
 * 星尘脏窗、`budgetCeiling` 恒为 null），它们的判据互不相通，
 * 所以「浏览器全屏盖住视野」这件事传不到任何一处。
 *
 * ## 三层放行
 *
 * ```
 * ① 上下文：这件事现在做了有没有意义（FrameContext）
 * ② 压力  ：这一帧有没有余量（FramePressureTracker）
 * ③ 节拍  ：距上次放行够不够久（每个任务自己的 lastAdmit）
 * ```
 *
 * **上下文优先**：上下文说「不需要」时不管压力多低都不做。反过来不成立 ——
 * 压力大不能把「玩家正贴着目镜看」的取样停掉（那是玩家唯一在看的东西）。
 *
 * ## 单一写者
 *
 * [beginFrame] 只由帧循环调用（`UniverseStage`），是全部可变状态的唯一写入口；
 * [admit] / [admitHeavy] 读状态并推进各自的时间戳，也只在帧循环里调用。
 * 调试线程只调 [snapshot] / [describe]（加锁读一份拷贝）。
 *
 * ## 不做什么
 *
 * - 不读 `FrameBudgetMeter`（它每次快照要排序 240 项，不该进帧循环）；
 * - 不直接改渲染状态（它只回答「放不放行」，改画面是组合根的事）；
 * - 不做线程池调度（35 段里 30 段写同一份 ECS 世界，并行只会换来同步争用）。
 */
class FrameSchedulingCore(
    private val pressure: FramePressureTracker = FramePressureTracker(),
    /** 可花预算的容量上限（毫秒）。40 ≈ 两帧多一点：攒得再多也没法一次花掉。 */
    private val spareCapacityMs: Float = 40f,
) {

    /** 每个任务上次被放行的时刻（秒）；初值 [NEVER_ADMITTED] = 从没放过。 */
    private val lastAdmitSeconds = FloatArray(FrameTask.entries.size) { NEVER_ADMITTED }

    /** 每个重活上次开工的时刻（秒）。 */
    private val lastHeavySeconds = FloatArray(FrameTask.entries.size) { NEVER_ADMITTED }

    /**
     * 每个任务的**放行台账**（下标 = `task.ordinal * [Ledger.COUNT] + 槽位`）。
     *
     * 为什么要有它：A/B 报告里"调度器只拿回 0–2 ms"有两种完全不同的解释 ——
     * 「闸门没拦住」和「拦住的那段本来就不贵」。没有台账时只能靠猜；
     * 有了它，`perf degrade` 就能直接回答：抽帧真的发生了吗、被谁拦的、重活在等什么。
     */
    private val ledger = IntArray(FrameTask.entries.size * Ledger.COUNT)

    /** 已推进的帧数（台账的分母；`perf degrade reset` 与切场景清零）。 */
    private var frameCount: Int = 0

    /** 攒下来的可花预算（毫秒）。见 [beginFrame]。 */
    private var spareBudgetMs: Float = 0f

    /** 连续「健康帧」数：压力 ≤ NORMAL 且帧体没超预算。 */
    private var healthyFrames: Int = 0

    /** 最近一次压力读数。 */
    private var reading: FramePressureReading = FramePressureReading(
        level = FramePressureLevel.NORMAL,
        budgetMs = DEFAULT_BUDGET_MS,
        intervalEmaMs = 0f,
        bodyEmaMs = 0f,
        ratio = 0f,
        sampleCount = 0,
    )

    /** 本帧上下文。 */
    private var context: FrameContext = FrameContext()

    /** 调度器是否启用（`perf degrade off` 时全部闸门放行）。 */
    var enabled: Boolean = true
        private set

    /** 上一帧的时刻（秒）；`NaN` = 还没开始。 */
    private var nowSeconds: Double = Double.NaN

    /**
     * 推进一帧（**帧循环唯一入口**）。
     *
     * ## 可花预算（`spareBudgetMs`）怎么攒
     *
     * 每帧把「预算 − 帧体」的正差值存进一个上限 [spareCapacityMs] 的桶。
     * 帧率好的时候桶会满，于是延后型的活（星图重建、地形补块）可以提前开工；
     * 帧率差的时候桶见底，这些活自动退回去等 —— 这就是「错峰」，不是「延迟」。
     *
     * 为什么用「预算 − 帧体」而不是「预算 − 帧间隔」：帧间隔里那 10–15 ms 是
     * 平台的 present / 合成，我们花不到它。用间隔算会让桶永远见底。
     *
     * @param intervalNanos 与上一帧的时间差（纳秒）；首帧传 0
     * @param bodyNanos 本帧在帧回调里执行的纳秒数
     * @param nowSeconds 单调时钟（秒）
     * @return 本帧的调度读数
     */
    @Synchronized
    fun beginFrame(intervalNanos: Long, bodyNanos: Long, nowSeconds: Double): FrameSchedulingSnapshot {
        this.nowSeconds = nowSeconds
        if (frameCount < Int.MAX_VALUE) frameCount++
        val intervalMs = plausibleIntervalMs(intervalNanos)
        val bodyMs = bodyNanos / 1_000_000f
        reading = pressure.update(intervalMs, bodyMs, nowSeconds)

        // 攒余量：只有「预算真的没被我们花掉」的那部分才算攒到
        val left = reading.budgetMs - bodyMs
        spareBudgetMs = (spareBudgetMs + left.coerceIn(-spareCapacityMs, spareCapacityMs))
            .coerceIn(0f, spareCapacityMs)

        // 健康帧：压力不高、且本帧我们没超预算。重活只在这些帧里开新工
        val healthy = reading.sampleCount == 0 ||
            (!reading.level.atLeast(FramePressureLevel.TIGHT) && bodyMs <= reading.budgetMs)
        healthyFrames = if (healthy) (healthyFrames + 1).coerceAtMost(HEALTHY_FRAMES_CAP) else 0

        return snapshotLocked()
    }

    /** 设置本帧上下文（组合根在 `advanceFlight` 里算好之后写一次）。 */
    @Synchronized
    fun setContext(next: FrameContext) {
        context = next
    }

    /** 本帧上下文（只读）。 */
    @Synchronized
    fun currentContext(): FrameContext = context

    /**
     * 可抽帧任务这一帧放不放行。
     *
     * 放行时**立刻推进**该任务的放行时刻，所以同一帧里连调两次只会有一次 true。
     *
     * @param task 任务（必须是 [FrameTaskKind.CADENCE]；重活用 [admitHeavy]）
     * @return true = 这一帧该跑
     */
    @Synchronized
    fun admit(task: FrameTask): Boolean {
        bump(task, Ledger.ADMIT_CALLS)
        if (!enabled) {
            bump(task, Ledger.ADMIT_ALLOWED)
            return true
        }
        if (!contextAllows(task)) {
            bump(task, Ledger.BLOCKED_CONTEXT)
            return false
        }
        val now = nowSeconds
        if (!now.isFinite()) {
            bump(task, Ledger.ADMIT_ALLOWED)
            return true
        }
        val period = effectivePeriodSeconds(task)
        val last = lastAdmitSeconds[task.ordinal]
        if (last != NEVER_ADMITTED && now - last < period) {
            bump(task, Ledger.BLOCKED_CADENCE)
            return false
        }
        lastAdmitSeconds[task.ordinal] = now.toFloat()
        bump(task, Ledger.ADMIT_ALLOWED)
        return true
    }

    /**
     * 事件驱动的强制放行（抵达那一帧的星图、玩家刚凑到目镜前的那一帧……）。
     *
     * 强制放行也**会**推进放行时刻，避免「强制一次」紧接着又被节拍挡住一帧。
     *
     * @param task 任务
     * @return 恒为 true（调用方据此直接把这段跑掉）
     */
    @Synchronized
    fun admitForced(task: FrameTask): Boolean {
        bump(task, Ledger.FORCED_ADMITS)
        if (nowSeconds.isFinite()) lastAdmitSeconds[task.ordinal] = nowSeconds.toFloat()
        return true
    }

    /**
     * 不可中断的重活这一帧能不能**开新工**。
     *
     * 三道判据缺一不可（顺序即优先级）：
     * 1. 上下文：窗外现在不值得全精度 → 不开工；
     * 2. 健康：最近 [MIN_HEALTHY_FRAMES] 帧都不吃紧（重活一旦开始就撤不回，
     *    在已经掉帧的时候开工等于把它按在地上）；
     * 3. 节拍：距上次开工够久。
     *
     * @param task 任务（必须是 [FrameTaskKind.HEAVY]）
     * @return true = 可以开始
     */
    @Synchronized
    fun admitHeavy(task: FrameTask): Boolean {
        bump(task, Ledger.HEAVY_CALLS)
        if (!enabled) {
            bump(task, Ledger.HEAVY_ALLOWED)
            return true
        }
        if (!contextAllows(task)) {
            bump(task, Ledger.HEAVY_BLOCKED_CONTEXT)
            return false
        }
        if (healthyFrames < MIN_HEALTHY_FRAMES) {
            bump(task, Ledger.HEAVY_BLOCKED_HEALTH)
            return false
        }
        val now = nowSeconds
        if (!now.isFinite()) {
            bump(task, Ledger.HEAVY_ALLOWED)
            return true
        }
        val period = effectivePeriodSeconds(task)
        val last = lastHeavySeconds[task.ordinal]
        if (last != NEVER_ADMITTED && now - last < period) {
            bump(task, Ledger.HEAVY_BLOCKED_CADENCE)
            return false
        }
        lastHeavySeconds[task.ordinal] = now.toFloat()
        bump(task, Ledger.HEAVY_ALLOWED)
        return true
    }

    /** 花掉一段可花预算（重活真正跑完之后按实测 ms 记账）。 */
    @Synchronized
    fun consumeSpare(spentMs: Float) {
        if (!spentMs.isFinite()) return
        spareBudgetMs = (spareBudgetMs - spentMs).coerceIn(0f, spareCapacityMs)
    }

    /** 打开 / 关掉自适应调度（`perf degrade on|off`）。关掉时全部闸门放行。 */
    @Synchronized
    fun setEnabled(next: Boolean) {
        enabled = next
    }

    /** 清空统计与全部时间戳（切场景 / 重建 Stage）。 */
    @Synchronized
    fun reset() {
        pressure.reset()
        java.util.Arrays.fill(lastAdmitSeconds, NEVER_ADMITTED)
        java.util.Arrays.fill(lastHeavySeconds, NEVER_ADMITTED)
        java.util.Arrays.fill(ledger, 0)
        frameCount = 0
        spareBudgetMs = 0f
        healthyFrames = 0
        reading = FramePressureReading(
            level = FramePressureLevel.NORMAL,
            budgetMs = DEFAULT_BUDGET_MS,
            intervalEmaMs = 0f,
            bodyEmaMs = 0f,
            ratio = 0f,
            sampleCount = 0,
        )
        context = FrameContext()
        nowSeconds = Double.NaN
    }

    /** 取一份读数（调试线程用）。 */
    @Synchronized
    fun snapshot(): FrameSchedulingSnapshot = snapshotLocked()

    /**
     * 取某个任务的**放行台账**（调试读，纯读不推进任何状态）。
     *
     * @param task 任务
     * @return 进程级累加计数；`reset()` / `perf degrade reset` 清零
     */
    @Synchronized
    fun admissionOf(task: FrameTask): FrameTaskAdmission = admissionLocked(task)

    /**
     * 现在是否已经超预算（**每帧都会读的高频访问器**，不构造快照对象）。
     *
     * 供 `RenderTierPump` 的 `budgetCeiling` 用：这个信号过去在组合根里从没被传过，
     * 于是「天体七档分级」对真实帧时间完全无感（`overBudget` 恒为默认 `false`）。
     */
    @Synchronized
    fun overBudgetNow(): Boolean = enabled && reading.level.atLeast(FramePressureLevel.TIGHT)

    /**
     * 某个任务在当前压力 + 上下文下的**有效间隔**（秒）。
     *
     * 纯计算：不改任何状态，所以单测可以直接断言「TIGHT 档下 HUD 是 1.5 帧」。
     *
     * @param task 任务
     * @return 秒；`0` = 每帧所有放行
     */
    @Synchronized
    fun effectivePeriodSeconds(task: FrameTask): Double {
        val base = task.basePeriodSeconds
        val scale = task.periodScaleAt(reading.level)
        // base > 0：按任务自己的节拍放大（星图建件 2.5 s → 3.75 s …）
        // base = 0：把「倍数」翻成「间隔」，倍数 = **跳过的帧数** + 1。
        //         这里必须用**实测帧长**换算：用预算换算的话，"3 倍"在 33 ms 的帧上会算成
        //         33.9 ms 的间隔 —— 实际只跳过 1 帧，掉帧越多反而抽得越轻（方向错了）。
        var period =
            if (base > 0.0) {
                base * scale
            } else {
                (scale - 1f).toDouble() * frameSeconds()
            }
        // 上下文下限：跃迁途中沙盘没必要每帧刷（窗外全是疾驰光束，标记来不及读）
        if (task == FrameTask.STAR_MAP_REFRESH && context.warpInTransit) {
            period = maxOf(period, STAR_MAP_WARP_PERIOD_SECONDS)
        }
        // 上下文上限：窗外不值得全精度时，代理球更新降到 10 Hz（它只是"摆位置"）
        if (task == FrameTask.SKY_PROXY && !context.backdropFullFidelity) {
            period = maxOf(period, BACKDROP_SPARSE_PERIOD_SECONDS)
        }
        return period
    }

    /**
     * 建议的降级级数 0..3。
     *
     * | 级 | 触发 | 组合根该做什么 | 现在接线到哪 |
     * | --- | --- | --- | --- |
     * | 0 | RELAXED / NORMAL 且窗外要全精度 | 不降 | — |
     * | 1 | TIGHT | 撤晕圈 / 星点降等 / 重活全停 | `overBudget` → `RenderTierPump.budgetCeiling`；`admit` 系列已抽帧 |
     * | 2 | 浏览器盖视野 / CRITICAL | 再加：撤云穹顶 / 大气穹顶、地形降档 | **未接线**（见下） |
     * | 3 | CRITICAL 且浏览器盖视野 | 再加：天体封顶 `PROXY`、星图降到 1 Hz | 1 Hz 已由 `STAR_MAP_REFRESH` 的上下文下限承担；封顶未接线 |
     *
     * 为什么浏览器盖视野直接从 2 起：那不是"来不及"，而是"没必要"。
     *
     * ## 2 / 3 级为什么还没接线
     *
     * 这两级的动作（撤穹顶、地形降档、代理球封顶）都落在**同一次绘制**里，
     * 而当前实现没有把「每帧位置更新」与「跨档建网格」分开：例如
     * `PortholeSpace.updatePlanetSphereProxies` 的返回值同时被下游用来决定
     * 「哪些行星要留 impostor」—— 跳过它一帧，账本就会把在画的天体标成没画，
     * 于是窗外多出一张不属于这里的纸板（原则 2 的硬受伤，得不偿失）。
     *
     * 所以接线的前提是先把这类函数拆成「只摆位置（可抽帧）」+「建网格（`admitHeavy`）」两段。
     * 在那之前宁可不接线：**算出级数但不动画面**，好过为了省 0.6 ms 造出画面缺陷。
     */
    @Synchronized
    fun degradeStep(): Int {
        if (!enabled) return 0
        val byPressure =
            when {
                !reading.level.atLeast(FramePressureLevel.TIGHT) -> 0
                reading.level == FramePressureLevel.TIGHT -> 1
                else -> 2
            }
        val backdropWasted = !context.backdropFullFidelity
        val byContext = if (backdropWasted) 2 else 0
        val base = maxOf(byPressure, byContext)
        return if (backdropWasted && reading.level == FramePressureLevel.CRITICAL) 3 else base
    }

    /**
     * 本机现在一帧有多长（秒），用于把「跳过几帧」翻成间隔。
     *
     * 优先用实测帧间隔的平滑值；还没有样本时退回帧预算（首帧不该把间隔算成 0）。
     */
    /**
     * 把「一帧到底隔了多久」翻成可以喂给压力判定的毫秒数。
     *
     * ## 为什么需要这一层（不是多余的防御）
     *
     * 调用方手上有三个长得很像的纳秒量：`intervalNanos`（相邻两帧之差）、
     * `frameNanos`（**开机以来的绝对时刻**）、`System.nanoTime()`。传错一个不会有编译错误，
     * 但后果是**压力永久判 CRITICAL**：所有抽帧长期生效、重活永远不开工、天体永久封顶。
     * 2026-12-07 模拟器实测踩到过一次 —— `间隔=4314360ms`（= 72 分钟开机时长），比阈值大 25 万倍。
     *
     * 所以这里按上限截断：
     * - **> [MAX_PLAUSIBLE_INTERVAL_MS]（2 s）**：当作「暂停过」，返回 0 让压力计**忽略**这一帧
     *   （应用被切到后台 / Stage 重开时的第一帧就是这种形态，把它算进来会误判）。
     * - **[INTERVAL_CAP_MS]–2 s**：截到 200 ms 再喂。它仍然是"严重卡顿"，会立刻推 CRITICAL，
     *   但不会让 EMA 被一个 1.9 s 的离群值拖住几十帧。
     *
     * @param intervalNanos 相邻两帧的时间差（纳秒）；首帧传 0
     * @return 毫秒；`0` = 这一帧不参与间隔统计
     */
    private fun plausibleIntervalMs(intervalNanos: Long): Float {
        if (intervalNanos <= 0L) return 0f
        val millis = intervalNanos / 1_000_000f
        if (!millis.isFinite() || millis > MAX_PLAUSIBLE_INTERVAL_MS) return 0f
        return millis.coerceAtMost(INTERVAL_CAP_MS)
    }

    private fun frameSeconds(): Double {
        val millis =
            if (reading.sampleCount > 0 && reading.intervalEmaMs > 0f) {
                reading.intervalEmaMs
            } else {
                reading.budgetMs
            }
        return (millis / 1000.0).coerceAtLeast(MIN_FRAME_SECONDS)
    }

    /**
     * 上下文闸门：这件事现在做了有没有意义。
     *
     * @param task 任务
     * @return false = 现在别做
     */
    private fun contextAllows(task: FrameTask): Boolean {
        // 望远镜冻结：取样与支架屏缩略图都不做（玩家离得远，像面已淡到不可见）
        if (context.telescopeFrozen &&
            (task == FrameTask.TELESCOPE_SAMPLE || task == FrameTask.TELESCOPE_PANEL)
        ) {
            return false
        }
        // 窗外不值得全精度：重活一律不开工（省下来的是建块 / 建层 / 重烘的主线程时间）
        if (!context.backdropFullFidelity) {
            when (task) {
                FrameTask.TERRAIN_BAND,
                FrameTask.SKY_LAYER_REPAIR,
                FrameTask.STAR_DUST_BAKE,
                FrameTask.STAR_MAP_BUILD,
                -> return false
                else -> Unit
            }
        }
        return true
    }

    /** 加锁版本的快照构造（供已持锁的公开方法复用）。 */
    private fun snapshotLocked(): FrameSchedulingSnapshot =
        FrameSchedulingSnapshot(
            pressure = reading,
            context = context,
            enabled = enabled,
            degradeStep = degradeStep(),
            spareBudgetMs = spareBudgetMs,
            heavyAllowed = enabled && healthyFrames >= MIN_HEALTHY_FRAMES &&
                context.backdropFullFidelity,
            overBudget = enabled && reading.level.atLeast(FramePressureLevel.TIGHT),
        )

    /** 一行读数（`perf degrade`）。 */
    @Synchronized
    fun describe(): String {
        val head = snapshotLocked().describe()
        val lines = ArrayList<String>(FrameTask.entries.size + 2)
        lines += "FRAME-SCHED: $head"
        for (task in FrameTask.entries) {
            val period = effectivePeriodSeconds(task)
            val kind = if (task.kind == FrameTaskKind.HEAVY) "重活" else "抽帧"
            lines += String.format(
                Locale.US,
                "FRAME-SCHED: %-16s %-4s 间隔=%.2fs %s",
                task.key,
                kind,
                period,
                task.titleZh,
            )
        }
        // 台账只在真的推进过帧之后才有意义（第一帧之前全是 0，打出来只会误导）
        if (frameCount > 0) {
            lines += String.format(
                Locale.US,
                "FRAME-SCHED: 台账 帧数=%d（`perf degrade reset` 清零；0 帧=闸门还没被问过）",
                frameCount,
            )
            for (task in FrameTask.entries) {
                val admission = admissionLocked(task)
                lines += if (task.kind == FrameTaskKind.HEAVY) {
                    String.format(
                        Locale.US,
                        "FRAME-SCHED: 台账 %-16s 重活 开工=%d/%d 上下文=%d 健康=%d 节拍=%d",
                        task.key,
                        admission.heavyAllowed,
                        admission.heavyCalls,
                        admission.heavyBlockedByContext,
                        admission.heavyBlockedByHealth,
                        admission.heavyBlockedByCadence,
                    )
                } else {
                    String.format(
                        Locale.US,
                        "FRAME-SCHED: 台账 %-16s 抽帧 放行=%d/%d 上下文=%d 节拍=%d 强制=%d 抽帧率=%.0f%%",
                        task.key,
                        admission.admitAllowed,
                        admission.admitCalls,
                        admission.blockedByContext,
                        admission.blockedByCadence,
                        admission.forcedAdmits,
                        admission.cadenceBlockRatio * 100f,
                    )
                }
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * 台账槽位（`ledger` 的列下标）。
     *
     * 用一维 `IntArray` 而不是每任务一个对象：`admit` 是每帧多次的热路径，
     * 这里只该做一次整数加法（`modular-decoupling.mdc` 的"高频数据不要一帧一事件"）。
     */
    private object Ledger {
        const val ADMIT_CALLS = 0
        const val ADMIT_ALLOWED = 1
        const val BLOCKED_CONTEXT = 2
        const val BLOCKED_CADENCE = 3
        const val FORCED_ADMITS = 4
        const val HEAVY_CALLS = 5
        const val HEAVY_ALLOWED = 6
        const val HEAVY_BLOCKED_CONTEXT = 7
        const val HEAVY_BLOCKED_HEALTH = 8
        const val HEAVY_BLOCKED_CADENCE = 9

        /** 每任务的列数。 */
        const val COUNT = 10
    }

    /** 记一笔（热路径：一次数组读改写）。 */
    private fun bump(task: FrameTask, slot: Int) {
        ledger[task.ordinal * Ledger.COUNT + slot]++
    }

    /** 读某一列。 */
    private fun read(task: FrameTask, slot: Int): Int = ledger[task.ordinal * Ledger.COUNT + slot]

    /** 加锁版本的台账快照（供已持锁的 [describe] 复用）。 */
    private fun admissionLocked(task: FrameTask): FrameTaskAdmission =
        FrameTaskAdmission(
            admitCalls = read(task, Ledger.ADMIT_CALLS),
            admitAllowed = read(task, Ledger.ADMIT_ALLOWED),
            blockedByContext = read(task, Ledger.BLOCKED_CONTEXT),
            blockedByCadence = read(task, Ledger.BLOCKED_CADENCE),
            forcedAdmits = read(task, Ledger.FORCED_ADMITS),
            heavyCalls = read(task, Ledger.HEAVY_CALLS),
            heavyAllowed = read(task, Ledger.HEAVY_ALLOWED),
            heavyBlockedByContext = read(task, Ledger.HEAVY_BLOCKED_CONTEXT),
            heavyBlockedByHealth = read(task, Ledger.HEAVY_BLOCKED_HEALTH),
            heavyBlockedByCadence = read(task, Ledger.HEAVY_BLOCKED_CADENCE),
        )

    private companion object {
        /** 「从没放行过」的哨兵值。 */
        const val NEVER_ADMITTED = -1_000.0f

        /** 开重活前需要的连续健康帧数。3 帧 ≈ 50 ms：一次瞬间抖动不算健康。 */
        const val MIN_HEALTHY_FRAMES = 3

        /** 健康帧计数的饱和值（不需要精确数，只需「够」）。 */
        const val HEALTHY_FRAMES_CAP = 60

        /** 跃迁途中星图刷新的硬下限（秒）：1 Hz。 */
        const val STAR_MAP_WARP_PERIOD_SECONDS = 1.0

        /** 窗外不值得全精度时，代理球更新的间隔（秒）：10 Hz。 */
        const val BACKDROP_SPARSE_PERIOD_SECONDS = 0.1

        /** 一帧时长的下限（秒）：8.3 ms（120 Hz），防止异常短的平滑值把间隔压成 0。 */
        const val MIN_FRAME_SECONDS = 0.0083

        /**
         * 单帧间隔的可用上限（毫秒）：2 s。
         * 超过它几乎不可能是"这一帧算得久"，而是应用被切后台 / Stage 重开 / 断点暂停。
         * 把它算进 EMA 会让压力在之后几十帧里一直判 CRITICAL（实测踩过，见 `plausibleIntervalMs`）。
         */
        const val MAX_PLAUSIBLE_INTERVAL_MS = 2_000f

        /** 参与统计的间隔截断值（毫秒）：200 ms ≈ 5 fps。更长仍算"严重卡顿"，但不拖累 EMA。 */
        const val INTERVAL_CAP_MS = 200f
    }
}

/**
 * 一个任务的**放行台账**（纯计数；`perf degrade` 的读数来源）。
 *
 * 存在的理由：A/B 报告里"调度器只拿回 1–2 ms"有两种完全不同的解释 ——
 * 「闸门没拦住」和「拦住的那段本来就不贵」。台账把这两种情况分开：
 *
 * | 问题 | 看哪个字段 |
 * | --- | --- |
 * | 抽帧真的发生了吗 | [admitAllowed] / [admitCalls]（配合 [cadenceBlockRatio]） |
 * | 是"没人看"还是"来不及" | [blockedByContext] vs [blockedByCadence] |
 * | 重活到底在等什么 | [heavyBlockedByHealth]（缺健康帧）/ [heavyBlockedByContext] / [heavyBlockedByCadence] |
 * | 有没有调用点根本没接线 | `admitCalls == 0` |
 *
 * 计数是进程级累加，`FrameScheduler.reset()` 与 `perf degrade reset` 清零。
 *
 * @param admitCalls [FrameSchedulingCore.admit] 被调用的次数
 * @param admitAllowed 其中放行的次数
 * @param blockedByContext 上下文闸门拦下的次数（"现在做了也没意义"）
 * @param blockedByCadence 节拍闸门拦下的次数（"还没到下一次"；压力抽帧只体现在这里）
 * @param forcedAdmits [FrameSchedulingCore.admitForced] 的次数（事件驱动，不算抽帧）
 * @param heavyCalls [FrameSchedulingCore.admitHeavy] 被调用的次数
 * @param heavyAllowed 其中放行开工的次数
 * @param heavyBlockedByContext 上下文拦下的次数
 * @param heavyBlockedByHealth 健康帧不足拦下的次数（压力侧的真正原因）
 * @param heavyBlockedByCadence 节拍拦下的次数
 */
data class FrameTaskAdmission(
    val admitCalls: Int = 0,
    val admitAllowed: Int = 0,
    val blockedByContext: Int = 0,
    val blockedByCadence: Int = 0,
    val forcedAdmits: Int = 0,
    val heavyCalls: Int = 0,
    val heavyAllowed: Int = 0,
    val heavyBlockedByContext: Int = 0,
    val heavyBlockedByHealth: Int = 0,
    val heavyBlockedByCadence: Int = 0,
) {
    /**
     * 被节拍挡掉的比例（0..1）。
     *
     * 这是"抽帧真的生效了吗"的唯一判据：上下文拦掉的那部分不是抽帧，是"没人看"。
     */
    val cadenceBlockRatio: Float
        get() = if (admitCalls > 0) blockedByCadence.toFloat() / admitCalls else 0f
}

/**
 * 进程级调度器单例（与 `PerfModuleSwitches` / `FrameBudgetMeter` 同一形态）。
 *
 * 为什么是单例而不是从组合根一路传下去：35 个阶段散在 `PortholeEditorHost`
 * （一万多行）、舷窗渲染在 `PortholeSpace`、望远镜在 `TelescopeAssemblyRig`。
 * 把调度器做成参数会让这三处都多一个字段，而它们**只读**，
 * 真正写入的只有帧循环一处。这与既有 `PerfModuleSwitches` 的口径一致。
 *
 * 纪律：**只有帧循环能调 [beginFrame]**；其余代码只调 `admit` / `admitHeavy` / `snapshot`。
 */
object FrameScheduler {

    /** 底层核心（测试可以直接 new 一个自己的实例，不碰这个单例）。 */
    private val core = FrameSchedulingCore()

    /** 推进一帧（帧循环唯一入口）。 */
    fun beginFrame(intervalNanos: Long, bodyNanos: Long, nowSeconds: Double): FrameSchedulingSnapshot =
        core.beginFrame(intervalNanos, bodyNanos, nowSeconds)

    /** 设置本帧上下文。 */
    fun setContext(context: FrameContext) = core.setContext(context)

    /** 本帧上下文。 */
    fun currentContext(): FrameContext = core.currentContext()

    /** 可抽帧任务这一帧放不放行。 */
    fun admit(task: FrameTask): Boolean = core.admit(task)

    /** 事件驱动的强制放行。 */
    fun admitForced(task: FrameTask): Boolean = core.admitForced(task)

    /** 不可中断的重活这一帧能不能开新工。 */
    fun admitHeavy(task: FrameTask): Boolean = core.admitHeavy(task)

    /** 花掉一段可花预算。 */
    fun consumeSpare(spentMs: Float) = core.consumeSpare(spentMs)

    /** 打开 / 关掉自适应调度。 */
    fun setEnabled(enabled: Boolean) = core.setEnabled(enabled)

    /** 是否启用。 */
    val enabled: Boolean get() = core.snapshot().enabled

    /** 清空统计与时间戳（切场景）。 */
    fun reset() = core.reset()

    /** 取一份读数。 */
    fun snapshot(): FrameSchedulingSnapshot = core.snapshot()

    /**
     * 取某个任务的放行台账（调试用）。
     *
     * @param task 任务
     * @return 进程级累加计数
     */
    fun admissionOf(task: FrameTask): FrameTaskAdmission = core.admissionOf(task)

    /**
     * 现在是否已超预算（高频读，不构造快照）。
     *
     * 组合根把它传给 `RenderTierPump` 的 `budgetCeiling`：
     * 这一路信号此前**从未被赋值**（`overBudget` 恒为默认 `false`），
     * 也就是七档天体分级从来没有因为掉帧而降过级。
     */
    val overBudget: Boolean get() = core.overBudgetNow()

    /** 一行（多行）读数。 */
    fun describe(): String = core.describe()
}
