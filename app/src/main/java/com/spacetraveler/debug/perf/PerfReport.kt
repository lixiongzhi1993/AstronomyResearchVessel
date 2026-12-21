package com.spacetraveler.debug.perf

import java.util.Locale

/**
 * `perf report` 的**纯排版**：把 [SectionMeter.Snapshot] 拼成人能读、脚本也能抓的文本。
 *
 * ## 为什么单独一个文件、而且全是纯函数
 *
 * 报告的格式是最容易被反复改动的东西，而它一旦直接写在调试指令的执行分支里，
 * 就只能靠"发一条指令、看日志"来验。拆成纯函数之后，JVM 单测可以拿一份**构造好的**
 * 快照断言三件事：① 排序对；② 模块聚合没有重复计数；③ 分母（总帧数）用对。
 *
 * 输出约定：每行以 `PERF:` 开头（与 `RES:` / `FRAME:` 同一习惯），便于
 * `adb logcat -s SpaceTraveler | Select-String PERF:` 直接取。
 */
object PerfReport {

    /** 每行模块后面列几个最贵的切片（再多就没法在一行里读了）。 */
    private const val SECTIONS_PER_MODULE = 3

    /**
     * 逐模块汇总。
     *
     * @param snapshot 切片快照；`null` = 还没采到样本
     * @param bodyAverageMs 帧体内均（来自 [FrameBudgetMeter]）；0 = 没有帧统计
     * @return 多行文本
     */
    fun describeByModule(snapshot: SectionMeter.Snapshot?, bodyAverageMs: Float): String {
        if (snapshot == null) {
            return "PERF: 还没有样本（先 `perf on`，跑几秒再 `perf report`）"
        }
        val lines = ArrayList<String>(PerfModule.entries.size + 6)
        val bodyNote = if (bodyAverageMs > 0f) " 帧体均=${fmt(bodyAverageMs)}ms" else ""
        lines +=
            "PERF: 样本=${snapshot.frames}帧$bodyNote 切片合计=${fmt(snapshot.totalPerFrameMs)}ms" +
            if (bodyAverageMs > 0f) "（占帧体 ${percent(snapshot.totalPerFrameMs, bodyAverageMs)}）" else ""

        // 按模块聚合：一个切片的均摊/帧只加进它唯一所属的模块
        val perModule = LinkedHashMap<PerfModule, MutableList<SectionMeter.SectionStat>>()
        val unowned = ArrayList<SectionMeter.SectionStat>()
        for (stat in snapshot.sections) {
            val owner = PerfModule.ownerBySection[stat.name]
            if (owner == null) unowned += stat else perModule.getOrPut(owner) { ArrayList() } += stat
        }
        val ordered =
            perModule.entries
                .map { (module, stats) -> module to stats.sumOf { it.perFrameMs.toDouble() }.toFloat() }
                .sortedByDescending { it.second }
        lines +=
            String.format(
                Locale.US,
                "PERF: %-9s %-9s %-8s %s",
                "模块",
                "均摊/帧",
                "占帧体",
                "最贵的切片（均摊/帧 ms）",
            )
        for ((module, sumMs) in ordered) {
            val stats = perModule.getValue(module)
            val topSections =
                stats.sortedByDescending { it.perFrameMs }
                    .take(SECTIONS_PER_MODULE)
                    .joinToString(" ") {
                        "${it.name.removePrefix("ST/")}=${fmt(it.perFrameMs)}"
                    }
            val offNote = if (PerfModuleSwitches.enabled(module)) "" else "（已关）"
            val share = if (bodyAverageMs > 0f) percent(sumMs, bodyAverageMs) else "-"
            lines +=
                String.format(
                    Locale.US,
                    "PERF: %-9s %8sms %-8s %s%s",
                    module.key,
                    fmt(sumMs),
                    share,
                    topSections,
                    offNote,
                )
        }
        if (unowned.isNotEmpty()) {
            lines +=
                "PERF: 未归属模块的切片（调试通道 / 一次性探针，不计入任何模块）：" +
                unowned.sortedByDescending { it.perFrameMs }.take(6)
                    .joinToString(" ") { "${it.name.removePrefix("ST/")}=${fmt(it.perFrameMs)}" }
        }
        val cpuInvisible =
            PerfModule.entries.filter { it.cpuInvisibleReason != null && it.ownedSections.isEmpty() }
        if (cpuInvisible.isNotEmpty()) {
            lines +=
                "PERF: 主线程读数为 0 的模块（成本在 GPU 或别的进程，看 A/B 帧间隔与 `perf children`）：" +
                cpuInvisible.joinToString(",") { it.key }
        }
        lines += "PERF: 口径 均摊/帧=累计÷总帧数；出现时=累计÷它出现过的帧数；p95/最大只看单次峰值"
        return lines.joinToString("\n")
    }

    /**
     * 逐切片明细（`perf report raw`）。
     *
     * @param snapshot 切片快照
     * @param limit 最多列几条（按均摊/帧降序）
     */
    fun describeSections(snapshot: SectionMeter.Snapshot?, limit: Int): String {
        if (snapshot == null) return "PERF: 还没有样本（先 `perf on`）"
        val head =
            "PERF: 逐切片明细 样本=${snapshot.frames}帧 合计=${fmt(snapshot.totalPerFrameMs)}ms（按均摊/帧降序）"
        val body = snapshot.sections.take(limit).joinToString("\n") { "PERF: " + it.describe() }
        return "$head\n$body"
    }

    /**
     * 静态执行顺序表：`FrameStage` 的声明顺序 + 每段的实测均摊/帧 + 所属模块。
     *
     * 为什么要有它：开发人员问的是"哪些必须顺序执行、哪些可以并行"。这个顺序**不是**
     * 从今天的耗时猜的，而是 `FrameStage` 里逐条写明的因果（"必须排在 … 之前，否则 …"）。
     * 把实测值挂在同一张表上，才能看出"顺序上必须、但成本很小"与"顺序上必须、且很贵"
     * 的差别 —— 后者才是并行化真正要动的对象（通常动不了，因为因果在那里）。
     *
     * @param stageOrder `FrameStage` 的声明顺序（由调用方传入，避免 debug 层反向依赖 frame 层）
     * @param stageTitles 与 [stageOrder] 一一对应的中文名
     * @param stageReasons 与 [stageOrder] 一一对应的"为什么必须在这个位置"
     * @param snapshot 切片快照（可为 null）
     */
    fun describeOrder(
        stageOrder: List<String>,
        stageTitles: List<String>,
        stageReasons: List<String>,
        snapshot: SectionMeter.Snapshot?,
    ): String {
        val byName = snapshot?.sections?.associateBy { it.name.removePrefix("ST/") } ?: emptyMap()
        val lines = ArrayList<String>(stageOrder.size + 2)
        lines += "PERF: 帧内执行顺序（声明顺序即合法顺序；`—` = 本段样本期内没跑）"
        stageOrder.forEachIndexed { index, id ->
            val stat = byName[id]
            val owner = PerfModule.ownerBySection["ST/$id"]
            val cost = if (stat == null) "      —" else String.format(Locale.US, "%6.3fms", stat.perFrameMs)
            val title = stageTitles.getOrNull(index) ?: id
            val module = owner?.key ?: "?"
            lines += String.format(Locale.US, "PERF: %2d. %-22s %s [%s] %s", index + 1, id, cost, module, title)
            val reason = stageReasons.getOrNull(index)
            if (!reason.isNullOrBlank()) lines += "PERF:      └ 顺序依据：$reason"
        }
        return lines.joinToString("\n")
    }

    /**
     * 帧外任务与独立帧循环的读数（`perf report` 的后半段）。
     *
     * 与 [describeByModule] 分开排：前者是**主舞台帧内**切片，这里是
     * **不在那条循环里**的成本（BGM 生成 / PCM 拉取 / 地表 Stage / 视频页）。
     * 两者不能相加进同一个"帧体"，否则分母会混。
     *
     * @param probes [ProbeMeter] 快照；`null` = 还没有样本
     * @param frameStats 主舞台帧统计（用来给出"非我方 = 间隔 − 帧体"的对照）
     * @return 多行文本（`PERF-PROBE:` 前缀）
     */
    fun describeProbes(
        probes: ProbeMeter.Snapshot?,
        frameStats: FrameBudgetMeter.FrameStats?,
    ): String {
        val lines = ArrayList<String>(12)
        lines += "PERF-PROBE: 帧外任务 / 独立帧循环（不计入主舞台帧体；`perf reset` 清空）"
        if (frameStats != null && frameStats.sampleCount > 0) {
            lines +=
                String.format(
                    Locale.US,
                    "PERF-PROBE: 主舞台 帧=%d 间隔均=%.1fms p95=%.1f 帧体均=%.1fms 最大=%.1f 非我方=%.1f → %.1ffps",
                    frameStats.sampleCount,
                    frameStats.averageIntervalMs,
                    frameStats.p95IntervalMs,
                    frameStats.averageBodyMs,
                    frameStats.maxBodyMs,
                    (frameStats.averageIntervalMs - frameStats.averageBodyMs).coerceAtLeast(0f),
                    frameStats.framesPerSecond,
                )
        }
        if (probes == null || (probes.tasks.isEmpty() && probes.loops.isEmpty())) {
            lines += "PERF-PROBE: 还没有帧外样本（`perf on` 后触发 BGM / 唱片机 / 地表 / 视频再读）"
            return lines.joinToString("\n")
        }
        for (loop in probes.loops) {
            lines += "PERF-PROBE: 循环 " + loop.describe()
        }
        for (task in probes.tasks) {
            lines += "PERF-PROBE: 任务 " + task.describe()
        }
        lines +=
            "PERF-PROBE: 口径 任务=每次调用一行（合计/均值/最大/最近）；循环=最近 240 帧（间隔含平台等待）"
        return lines.joinToString("\n")
    }

    /**
     * 周期性自报（`perf on` 期间每几秒一行，戴着头显也能采）。
     *
     * 只取**最贵的前几条**：真机 logcat 是 8 核共享的，一次刷 60 行会把有用信息冲掉。
     * 详细读数仍用 `perf report` / `perf report raw`。
     *
     * @param snapshot 主舞台切片快照
     * @param frameStats 主舞台帧统计
     * @param probes 帧外任务快照
     * @param moduleLimit 每行最多列几个模块
     * @param taskLimit 最多列几个帧外任务
     * @return 多行文本（`PERF-LIVE:` 前缀）
     */
    fun describeLive(
        snapshot: SectionMeter.Snapshot?,
        frameStats: FrameBudgetMeter.FrameStats?,
        probes: ProbeMeter.Snapshot?,
        moduleLimit: Int = 6,
        taskLimit: Int = 6,
    ): String {
        val lines = ArrayList<String>(moduleLimit + taskLimit + 6)
        if (frameStats != null && frameStats.sampleCount > 0) {
            lines +=
                String.format(
                    Locale.US,
                    "PERF-LIVE: 主舞台 帧=%d 间隔均=%.1fms p95=%.1f 帧体均=%.1f 最大=%.1f 非我方=%.1f → %.1ffps",
                    frameStats.sampleCount,
                    frameStats.averageIntervalMs,
                    frameStats.p95IntervalMs,
                    frameStats.averageBodyMs,
                    frameStats.maxBodyMs,
                    (frameStats.averageIntervalMs - frameStats.averageBodyMs).coerceAtLeast(0f),
                    frameStats.framesPerSecond,
                )
        } else {
            lines += "PERF-LIVE: 主舞台 还没有帧样本（等飞行会话 / 帧循环跑起来）"
        }
        if (snapshot != null) {
            val top =
                moduleCosts(snapshot).take(moduleLimit).joinToString(" ") {
                    "${it.first.key}=${fmt(it.second)}ms"
                }
            lines += "PERF-LIVE: 帧内模块 $top"
        } else {
            lines += "PERF-LIVE: 帧内模块 无样本（`perf on` 后才有）"
        }
        if (probes != null) {
            for (loop in probes.loops) {
                lines += "PERF-LIVE: " + loop.describe()
            }
            val tasks = probes.tasks.filter { it.count > 0 }.take(taskLimit)
            if (tasks.isNotEmpty()) {
                lines +=
                    "PERF-LIVE: 帧外任务 " +
                        tasks.joinToString(" ") {
                            "${it.name}(次数=${it.count} 均=${fmt(it.meanMs)} 最大=${fmt(it.maxMs)})"
                        }
            }
        }
        lines += "PERF-LIVE: 口径 明细 `perf report`；`perf reset` 后按用例重采"
        return lines.joinToString("\n")
    }

    /** 按模块聚合切片（一个切片的均摊/帧只进它唯一所属的模块）。 */
    private fun moduleCosts(snapshot: SectionMeter.Snapshot): List<Pair<PerfModule, Float>> {
        val perModule = LinkedHashMap<PerfModule, Double>()
        for (stat in snapshot.sections) {
            val owner = PerfModule.ownerBySection[stat.name] ?: continue
            perModule[owner] = (perModule[owner] ?: 0.0) + stat.perFrameMs
        }
        return perModule.entries
            .map { it.key to it.value.toFloat() }
            .sortedByDescending { it.second }
    }

    /** 两位小数 + 单位已在调用处；统一格式避免报告里三种小数位混排。 */
    private fun fmt(millis: Float): String = String.format(Locale.US, "%.3f", millis)

    /** 占比（0–100%）；分母为 0 时返回 `-`。 */
    private fun percent(part: Float, whole: Float): String =
        if (whole <= 0f) "-" else String.format(Locale.US, "%.0f%%", part / whole * 100f)
}
