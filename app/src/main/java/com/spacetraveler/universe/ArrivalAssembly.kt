package com.spacetraveler.universe

import java.util.Locale
import kotlin.math.max

/**
 * 装配窗口的**相位**（方案 `docs/design/render-target-tiers-and-leg-pacing.md` §16.3）。
 *
 * ```
 * CLOSED ──抵达表演第一帧──▶ OPEN ──抵达剩余 ≤ 2 s + 1 帧──▶ FROZEN ──离开 ARRIVE──▶ CLOSED
 * ```
 */
enum class AssemblyPhase(val titleZh: String) {
    /** 不在抵达表演（装载 / 飞行 / 完成 / 没接管）：窗口不改写计划。 */
    CLOSED("未开窗"),

    /** 抵达表演内、尚未到冻结线：允许画面上的换件（由渲染侧懒建件兑现）。 */
    OPEN("装配中"),

    /** 抵达剩余 ≤ 2 s + 1 帧：计划锁为"已画层级"，不再开建件、不接受降级。 */
    FROZEN("已冻结"),
}

/**
 * 装配窗口的一帧输入（组合根 / 泵每帧填一次，**不含任何平台类型**）。
 *
 * @param primaryId 本帧主渲染目标 id；`null` = 本帧没有主目标（窗口无法工作）
 * @param arrivalSecondsLeft 抵达表演剩余秒；`null` = 不在抵达表演
 * @param deltaSeconds 本帧步长（秒），用于冻结线的一帧余量
 * @param targetTier 泵**解析后**的目标层级（角径 + 滞回 + 四条上限已合完）；`null` = 无意见
 * @param lastDrawnTier 上一帧**实际画出来**的层级（泵从 `reportDrawn` 缓存）
 * @param entryTier 本段入场级别（`LegBudget.arrivalTier`）：没有已画层级时的兜底锁值
 * @param primaryBuildFailed 本帧主目标是否报了建件失败（泵从 `reportFailed` 转来）
 */
data class AssemblyInput(
    val primaryId: String?,
    val arrivalSecondsLeft: Double?,
    val deltaSeconds: Double,
    val targetTier: RenderTier?,
    val lastDrawnTier: RenderTier?,
    val entryTier: RenderTier?,
    val primaryBuildFailed: Boolean = false,
)

/**
 * 装配窗口的一帧输出。
 *
 * @param phase 本帧相位
 * @param planId 计划要作用的**天体 id**；`null` = 本帧不改写任何计划
 * @param planTier 要写进计划表的层级；`null` = 不改写（用分类结果）
 * @param allowBuild 是否允许继续往上建件（冻结 / 失败回退后为 `false`）
 * @param logLines 待落日志的行（`ASSEMBLY:` 前缀，变化才打）
 */
data class AssemblyOutput(
    val phase: AssemblyPhase,
    val planId: String?,
    val planTier: RenderTier?,
    val allowBuild: Boolean,
    val logLines: List<String>,
) {
    companion object {
        /** 不改写、不落日志的输出（`OFF` 模式 / 不在抵达表演）。 */
        val INACTIVE =
            AssemblyOutput(
                phase = AssemblyPhase.CLOSED,
                planId = null,
                planTier = null,
                allowBuild = true,
                logLines = emptyList(),
            )
    }
}

/**
 * **装配窗口状态机**（方案 §16；纯 Kotlin，可 JVM 测）。
 *
 * ## 它回答的唯一问题
 *
 * 抵达表演的 5–10 s 里，主目标从**入场级别**（可能是贴片）换到**完整层级**（真球），
 * 到哪一刻为止还能换、换失败怎么办、剩余 2 s 之后怎么锁。它**不分类**、不重新算角径，
 * 只对泵已经解析出的 `targetTier` 做三件事：
 *
 * | 时机 | 动作 |
 * | --- | --- |
 * | `OPEN` | 不改写计划（分类结果就是目标）；分类若给出更低的目标 ⇒ 抑制降档并留痕 |
 * | 建件失败 | 锁为"上一帧已画层级"，本段不再升 |
 * | `FROZEN` | 锁为"上一帧已画层级"，`allowBuild = false` |
 *
 * ## 为什么锁"已画"而不是"目标"
 *
 * 锁本身必须对画面**零影响**。若上一帧画的是 `PLATE`、计划是 `PROXY`（代理还没建完），
 * 锁 `PLATE` 只是把计划拉回屏幕上已经存在的状态；锁 `PROXY` 会在表演尾段再请求一次换件，
 * 正是方案 §6.4 要禁止的形态。
 *
 * ## 线程约定
 *
 * 只在组合根的帧回调里调用，不加锁。
 */
class ArrivalAssembly {

    /** 当前相位（只读；`render tiers status` 与单测用）。 */
    var phase: AssemblyPhase = AssemblyPhase.CLOSED
        private set

    /** 当前窗口服务的主目标 id；窗口关闭时为 `null`。 */
    var primaryId: String? = null
        private set

    /** 本段已发生的**实际换件**次数（已画层级在窗口内升过几次档）。 */
    var swapCount: Int = 0
        private set

    /** 本段是否已经因为主目标变化重开过一次窗口（同一段最多一次）。 */
    private var reopened = false

    /** 本段是否已经因建件失败锁死（锁死之后不再升）。 */
    private var failed = false

    /** 当前锁值（`FROZEN` / 失败回退后的计划层级）。 */
    private var lockedTier: RenderTier? = null

    /** 窗口内见过的最高目标层级（抑制降档用）。 */
    private var highestTargetTier: RenderTier? = null

    /** 上一次看到的已画层级（检测换件 + 冻结锁值来源）。 */
    private var lastDrawnTier: RenderTier? = null

    /** 本段入场级别（锁值兜底）。 */
    private var entryTier: RenderTier? = null

    /** 已经打过"抑制降档"的那一对（旧 → 新），避免同一对每帧刷。 */
    private var announcedSuppression: Pair<RenderTier, RenderTier>? = null

    /** 是否已经打过"低于入场级别"（每段一次）。 */
    private var announcedBelowEntry = false

    /** 是否已经打过"冻结"（每段一次）。 */
    private var announcedFreeze = false

    /** 是否已经打过"换件失败"（每段一次）。 */
    private var announcedFailure = false

    /**
     * 推进一帧。
     *
     * @param input 本帧输入
     * @return 本帧输出（同时推进内部状态）
     */
    fun advance(input: AssemblyInput): AssemblyOutput {
        val remaining = input.arrivalSecondsLeft
        if (remaining == null || input.primaryId == null) return close()

        if (phase == AssemblyPhase.CLOSED) {
            val opened = open(input, remaining, reopen = false)
            // 开窗时已经越过冻结线（例如第一帧就已经只剩 2 s）：当帧就冻，
            // 不许在已经该锁的时刻还放行一次换件。
            return if (remaining <= freezeThresholdSeconds(input.deltaSeconds)) {
                val frozen = freeze(input, remaining)
                frozen.copy(logLines = opened.logLines + frozen.logLines)
            } else {
                opened
            }
        }

        if (input.primaryId != primaryId) {
            // 主目标换了：旧锁立刻失效，新主目标重开一次窗口；已重开过就不再开（§16.4）
            return if (!reopened) open(input, remaining, reopen = true) else hold(input)
        }

        // 换件检测必须在"是否冻结"之前：冻结那一帧画出来的东西也是事实
        val swapLines = detectSwapAndBelowEntry(input, remaining)

        if (remaining <= freezeThresholdSeconds(input.deltaSeconds)) {
            return withLines(swapLines, freeze(input, remaining))
        }
        if (phase == AssemblyPhase.FROZEN) return withLines(swapLines, hold(input))
        // 失败回退之后同样不再升：`failed` 期间每帧都是"保持锁值"，不回到 maintain
        if (failed) return withLines(swapLines, hold(input))
        if (input.primaryBuildFailed) return withLines(swapLines, fallbackOnFailure(input))
        return withLines(swapLines, maintain(input))
    }

    /** 静默复位（`render tiers off` / 未接线时用）：不落日志、不保留锁）。 */
    fun reset() {
        phase = AssemblyPhase.CLOSED
        primaryId = null
        reopened = false
        failed = false
        lockedTier = null
        highestTargetTier = null
        lastDrawnTier = null
        entryTier = null
        swapCount = 0
        announcedSuppression = null
        announcedBelowEntry = false
        announcedFreeze = false
        announcedFailure = false
    }

    // ─── 状态转移 ──────────────────────────────────────────────────────────

    /** 开窗（`reopen = true` 表示主目标变化导致的第二次开窗）。 */
    private fun open(
        input: AssemblyInput,
        remainingSeconds: Double,
        reopen: Boolean,
    ): AssemblyOutput {
        if (reopen) reopened = true
        phase = AssemblyPhase.OPEN
        primaryId = input.primaryId
        entryTier = input.entryTier
        highestTargetTier = input.targetTier
        lockedTier = null
        failed = false
        announcedFreeze = false
        announcedFailure = false
        announcedSuppression = null
        announcedBelowEntry = false
        lastDrawnTier = input.lastDrawnTier
        // 换件计数按**整段**累加：主目标变化重开时不清零，否则"结束"行会漏掉前一段的换件。
        if (!reopen) swapCount = 0
        val format = Locale.US
        val lines = ArrayList<String>(2)
        lines +=
            "ASSEMBLY: ${if (reopen) "重开" else "开"}" +
                " 主=${input.primaryId}" +
                " 入场=${input.entryTier?.titleZh ?: "无"}" +
                " 目标=${input.targetTier?.titleZh ?: "无"}" +
                " 已画=${input.lastDrawnTier?.titleZh ?: "无"}" +
                " 窗口=${"%.1f".format(format, remainingSeconds)}s"
        val below = belowEntryGap(input)
        if (below != null) {
            announcedBelowEntry = true
            lines += below
        }
        return AssemblyOutput(
            phase = phase,
            planId = null,
            planTier = null,
            allowBuild = true,
            logLines = lines,
        )
    }

    /** 窗口内维持：不改写计划，只在分类给出更低目标时抑制。 */
    private fun maintain(input: AssemblyInput): AssemblyOutput {
        val target = input.targetTier
        if (target == null) return hold(input)
        val highest = highestTargetTier
        if (highest != null && target.ordinal < highest.ordinal) {
            val pair = highest to target
            val lines =
                if (announcedSuppression == pair) {
                    emptyList()
                } else {
                    announcedSuppression = pair
                    listOf(
                        "ASSEMBLY: 抑制降档 主=${input.primaryId}" +
                            " ${highest.titleZh}→${target.titleZh}（被抑制）" +
                            " 原因=抵达表演内只升不降",
                    )
                }
            return AssemblyOutput(
                phase = phase,
                planId = input.primaryId,
                planTier = highest,
                allowBuild = true,
                logLines = lines,
            )
        }
        highestTargetTier = target
        announcedSuppression = null
        return AssemblyOutput(
            phase = phase,
            planId = null,
            planTier = null,
            allowBuild = true,
            logLines = emptyList(),
        )
    }

    /** 冻结：锁为"上一帧已画层级"，之后零改写。 */
    private fun freeze(input: AssemblyInput, remainingSeconds: Double): AssemblyOutput {
        val lock = input.lastDrawnTier ?: lockedTier ?: entryTier ?: input.targetTier
        lockedTier = lock
        phase = AssemblyPhase.FROZEN
        val lines = ArrayList<String>(1)
        if (!announcedFreeze) {
            announcedFreeze = true
            val achieved =
                lock != null &&
                    (input.targetTier == null || lock.ordinal >= input.targetTier.ordinal)
            val format = Locale.US
            lines +=
                "ASSEMBLY: 冻结 主=${input.primaryId}" +
                    " 保持=${lock?.titleZh ?: "无"}" +
                    " 目标=${input.targetTier?.titleZh ?: "无"}" +
                    " 剩余=${"%.1f".format(format, remainingSeconds)}s" +
                    " 达成=${if (achieved) "是" else "否"}"
        }
        return AssemblyOutput(
            phase = phase,
            planId = input.primaryId,
            planTier = lock,
            allowBuild = false,
            logLines = lines,
        )
    }

    /** 冻结后的每一帧：计划恒等于锁值，不建件。 */
    private fun hold(input: AssemblyInput): AssemblyOutput =
        AssemblyOutput(
            phase = phase,
            planId = input.primaryId,
            planTier = lockedTier,
            allowBuild = false,
            logLines = emptyList(),
        )

    /** 建件失败：锁为"失败前的已画层级"，本段不再升（§16.6 ②）。 */
    private fun fallbackOnFailure(input: AssemblyInput): AssemblyOutput {
        failed = true
        val lock = input.lastDrawnTier ?: lockedTier ?: entryTier
        lockedTier = lock
        val lines =
            if (announcedFailure) {
                emptyList()
            } else {
                announcedFailure = true
                listOf(
                    "ASSEMBLY: 换件失败 主=${input.primaryId}" +
                        " 目标=${input.targetTier?.titleZh ?: "无"}" +
                        " 保持=${lock?.titleZh ?: "无"}" +
                        " 原因=建件失败",
                )
            }
        return AssemblyOutput(
            phase = phase,
            planId = input.primaryId,
            planTier = lock,
            allowBuild = false,
            logLines = lines,
        )
    }

    /** 离开抵达表演：落一行"结束"，回到 `CLOSED`。 */
    private fun close(): AssemblyOutput {
        if (phase == AssemblyPhase.CLOSED) return AssemblyOutput.INACTIVE
        val closedId = primaryId
        // 达成看**实际画出来**的层级，不看锁值：没冻结过就结束时 `lockedTier` 还是 null。
        val drawn = lastDrawnTier
        val achieved =
            drawn != null &&
                (highestTargetTier == null || drawn.ordinal >= highestTargetTier!!.ordinal)
        val line =
            "ASSEMBLY: 结束 主=$closedId" +
                " 换件=$swapCount" +
                " 达成=${if (achieved) "是" else "否"}"
        phase = AssemblyPhase.CLOSED
        primaryId = null
        reopened = false
        failed = false
        lockedTier = null
        highestTargetTier = null
        lastDrawnTier = null
        entryTier = null
        swapCount = 0
        announcedSuppression = null
        announcedBelowEntry = false
        announcedFreeze = false
        announcedFailure = false
        return AssemblyOutput(
            phase = phase,
            planId = null,
            planTier = null,
            allowBuild = true,
            logLines = listOf(line),
        )
    }

    // ─── 内部 ──────────────────────────────────────────────────────────────

    /**
     * 把本帧的换件日志并进状态转移的输出。
     *
     * 写成函数而不是 `lines + output`：`List<String> + AssemblyOutput` 在 Kotlin 里会退化成
     * `List<Any>`（编译器只认 `Iterable.plus(element)`），编译期就报返回类型不匹配。
     *
     * @param lines 前置日志（换件 / 低于入场级别）
     * @param output 状态转移的输出
     * @return 合并后的输出（日志顺序：先换件，后状态转移）
     */
    private fun withLines(lines: List<String>, output: AssemblyOutput): AssemblyOutput =
        if (lines.isEmpty()) output else output.copy(logLines = lines + output.logLines)

    /** 冻结线：`2 s + max(dt, 0.1 s)`（计划 → 屏幕差一帧，§16.3）。 */
    private fun freezeThresholdSeconds(deltaSeconds: Double): Double =
        FREEZE_SECONDS + max(deltaSeconds, MIN_STEP_SECONDS)

    /**
     * 换件与"低于入场级别"的检测（看**实际画出**的层级，不看计划）。
     *
     * @param input 本帧输入
     * @param remainingSeconds 抵达剩余秒（调用方已确认非空）
     * @return 需要落日志的行（可能为空）
     */
    private fun detectSwapAndBelowEntry(
        input: AssemblyInput,
        remainingSeconds: Double,
    ): List<String> {
        val drawn = input.lastDrawnTier
        val previous = lastDrawnTier
        val lines = ArrayList<String>(1)
        if (drawn != null && previous != null && drawn.ordinal > previous.ordinal) {
            swapCount++
            val format = Locale.US
            lines +=
                "ASSEMBLY: 换件 主=${input.primaryId}" +
                    " ${previous.titleZh}→${drawn.titleZh}" +
                    " 剩余=${"%.1f".format(format, remainingSeconds)}s"
        }
        lastDrawnTier = drawn ?: lastDrawnTier
        val below = if (announcedBelowEntry) null else belowEntryGap(input)
        if (below != null) {
            announcedBelowEntry = true
            lines += below
        }
        return lines
    }

    /** 已画层级低于入场级别的一行读数（P2 缺陷诊断）；没低时为 `null`。 */
    private fun belowEntryGap(input: AssemblyInput): String? {
        val drawn = input.lastDrawnTier ?: return null
        val entry = entryTier ?: return null
        if (drawn.ordinal >= entry.ordinal) return null
        return "ASSEMBLY: 低于入场级别 主=${input.primaryId}" +
            " 入场=${entry.titleZh} 实画=${drawn.titleZh}"
    }

    companion object {
        /**
         * 冻结线（秒）：直接复用方案 §6.4 的装配预留，不另立一个数。
         *
         * 与 `LegPacingPlanner.ARRIVAL_ASSEMBLY_RESERVE_SECONDS` 同值；
         * 两个类分属 `universe` / `warp` 包，`universe` 不能反向 import（依赖方向），
         * 所以这里显式写同一个数，并由单测锁住"等于 2.0"。
         */
        const val FREEZE_SECONDS: Double = 2.0

        /** 一帧余量的下界（秒）：与 `LegPacingPlanner` 的单步上限同值。 */
        const val MIN_STEP_SECONDS: Double = 0.1
    }
}
