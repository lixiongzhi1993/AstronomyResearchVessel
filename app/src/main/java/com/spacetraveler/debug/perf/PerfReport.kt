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

    /** 两位小数 + 单位已在调用处；统一格式避免报告里三种小数位混排。 */
    private fun fmt(millis: Float): String = String.format(Locale.US, "%.3f", millis)

    /** 占比（0–100%）；分母为 0 时返回 `-`。 */
    private fun percent(part: Float, whole: Float): String =
        if (whole <= 0f) "-" else String.format(Locale.US, "%.0f%%", part / whole * 100f)
}
