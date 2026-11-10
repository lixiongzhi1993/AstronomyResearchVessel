package com.spacetraveler.predev.navigator.reply

import com.spacetraveler.predev.navigator.context.HazardLevel
import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.intent.NavigatorIntent

/**
 * 规则回复器：把意图 + 快照变成一句完整的导航员台词。
 *
 * ## 语气
 *
 * 冷静、简短、只报事实；不说"很可能 / 大约"。缺数据就明说缺数据，
 * 不用推测填空 —— 这是导航员可信度的来源。
 *
 * ## 结构
 *
 * 每个分支只做三件事：判断字段是否有值 → 通过 [ReplyBuilder.fact] 插值 → 收尾。
 * 任何分支都**不允许**出现手写数字。
 */
class NavigatorResponder(
    private val formatter: FactFormatter = FactFormatter(),
) {

    /** 生成回复。 */
    fun respond(intent: NavigatorIntent, context: UniverseContext): NavigatorReply = when (intent) {
        NavigatorIntent.DistanceToTarget -> distance(context)
        NavigatorIntent.EtaToTarget -> eta(context)
        NavigatorIntent.CurrentLocation -> location(context)
        NavigatorIntent.TargetBriefing -> briefing(context)
        NavigatorIntent.SystemScan -> scan(context)
        NavigatorIntent.ShipStatus -> status(context)
        NavigatorIntent.Help -> help()
        is NavigatorIntent.Unknown -> unknown()
    }

    private fun distance(context: UniverseContext): NavigatorReply {
        val targetName = context.targetName
        if (targetName == null) {
            return ReplyBuilder().say("当前没有锁定目标。锁定之后我再报距离").build()
        }
        val distance = context.distanceMeters
            ?: return ReplyBuilder().say("目标 $targetName 已锁定，但距离数据还没同步过来").build()
        return ReplyBuilder()
            .say("距离 $targetName 还有 ")
            .fact(formatter.distance(distance))
            .alsoHazard(context)
            .build()
    }

    private fun eta(context: UniverseContext): NavigatorReply {
        val targetName = context.targetName
        if (targetName == null) {
            return ReplyBuilder().say("没有目标，谈不上到达时间").build()
        }
        val eta = context.etaSeconds
            ?: return ReplyBuilder().say("目标 $targetName 已锁定，但到达时间还没算出来").build()
        return ReplyBuilder()
            .say("预计 ")
            .fact(formatter.duration(eta))
            .say(" 后抵达 $targetName")
            .alsoHazard(context)
            .build()
    }

    private fun location(context: UniverseContext): NavigatorReply =
        ReplyBuilder()
            .say("我们在 ")
            .say(context.currentGalaxy)
            .say(" 的 ")
            .say(context.currentSystem)
            .say(" 行星系")
            .build()

    private fun briefing(context: UniverseContext): NavigatorReply {
        val targetName = context.targetName
            ?: return ReplyBuilder().say("当前没有锁定目标，没有可介绍的物件").build()

        val builder = ReplyBuilder()
            .say("目标是 $targetName，一颗 ${context.targetKind.spokenName}")
        if (context.hazard == HazardLevel.HIGH || context.hazard == HazardLevel.CRITICAL) {
            builder.say("，威胁等级 ${context.hazard.spokenName}，务必小心")
        }
        builder.say("。")

        // 只说快照里给出的两条，避免把"背景故事"当成事实编出来。
        context.notableFacts.take(2).forEach { fact ->
            builder.say(fact.replace(Regex("[。.]$"), "")).say("。")
        }
        return builder.build()
    }

    private fun scan(context: UniverseContext): NavigatorReply {
        val builder = ReplyBuilder()
            .say("这里是 ${context.currentSystem} 行星系，已扫描 ")
            .fact("${context.scannedBodyCount} 个天体")
        val fact = context.notableFacts.firstOrNull()
        if (fact != null) builder.say("。").say(fact.replace(Regex("[。.]$"), "")).say("。")
        return builder.build()
    }

    private fun status(context: UniverseContext): NavigatorReply {
        val builder = ReplyBuilder().say("${context.shipName}：")
        val fuel = context.fuelPercent
        val hull = context.hullPercent
        if (fuel == null && hull == null) {
            return ReplyBuilder().say("船况数据还没同步过来").build()
        }
        fuel?.let { builder.say("燃料 ").fact(formatter.percent(it)) }
        if (fuel != null && hull != null) builder.say("，")
        hull?.let { builder.say("船体 ").fact(formatter.percent(it)) }
        context.speedMetersPerSecond?.let {
            builder.say("，当前速度 ").fact(formatter.speed(it))
        }
        return builder.build()
    }

    private fun help(): NavigatorReply = ReplyBuilder()
        .say("你可以问我：还有多远、还要多久、我在哪、目标是什么、扫描到了什么、船况怎么样")
        .build()

    private fun unknown(): NavigatorReply = ReplyBuilder()
        .say("这句我没听懂。可以说“还有多远”或者“我在哪”")
        .build()

    /**
     * 高威胁时补一句提醒（不带数字）。
     *
     * 只在距离 / ETA 这类"正在接近"的回答后追加：玩家此刻最需要知道"靠过去有风险"。
     */
    private fun ReplyBuilder.alsoHazard(context: UniverseContext): ReplyBuilder {
        if (context.hazard == HazardLevel.HIGH || context.hazard == HazardLevel.CRITICAL) {
            say("，注意${context.hazard.spokenName}威胁")
        }
        return this
    }
}
