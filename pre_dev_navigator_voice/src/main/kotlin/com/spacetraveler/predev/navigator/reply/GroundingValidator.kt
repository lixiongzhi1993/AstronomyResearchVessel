package com.spacetraveler.predev.navigator.reply

import com.spacetraveler.predev.navigator.context.UniverseContext

/**
 * 事实校验：回复里出现的每个数字，必须能追溯到快照。
 *
 * ## 为什么需要它
 *
 * 小模型（本地 SLM）会"顺手"补一个看起来很合理的数字。导航员说错距离比不说话更糟：
 * 玩家会按错的距离做决策。所以在**念出来之前**做一次机械校验，不合规就退回规则回复。
 *
 * ## 白名单由三部分组成
 *
 * 1. 规则回复里通过 [ReplyBuilder.fact] 插入的片段；
 * 2. 快照里所有字符串字段（目标名 `开普勒-186f` 自带数字，必须允许）；
 * 3. 快照里的 notableFacts（父项目写好的句子）。
 *
 * ## 已知边界
 *
 * - 只校验"阿拉伯数字"。中文数字（"三分钟"）无法机械校验，约定**一律不使用**。
 * - 不校验语义（"燃料 63%" 是否真的是燃料），这靠生成路径只允许引用字段来保证。
 */
object GroundingValidator {

    /** 匹配阿拉伯数字（含小数）；不做千分位，格式化时就不用逗号。 */
    private val numberPattern = Regex("[0-9]+(?:\\.[0-9]+)?")

    /**
     * 找出没有出处的数字。
     *
     * @return 违规的数字片段（按出现顺序、去重）；空表示合规。
     */
    fun ungroundedNumbers(
        reply: String,
        factsUsed: List<String>,
        context: UniverseContext,
    ): List<String> {
        val allowed = HashSet<String>()
        (factsUsed + context.allStringFacts()).forEach { source ->
            allowed += numberPattern.findAll(source).map { it.value }
        }
        return numberPattern.findAll(reply)
            .map { it.value }
            .filterNot { it in allowed }
            .distinct()
            .toList()
    }

    /** 合规判定。 */
    fun isGrounded(reply: String, factsUsed: List<String>, context: UniverseContext): Boolean =
        ungroundedNumbers(reply, factsUsed, context).isEmpty()
}

/** 快照里所有可能"自带数字"的字符串，供 [GroundingValidator] 使用。 */
private fun UniverseContext.allStringFacts(): List<String> = buildList {
    add(shipName)
    add(currentSystem)
    add(currentGalaxy)
    targetName?.let(::add)
    add(targetKind.spokenName)
    add(hazard.spokenName)
    addAll(notableFacts)
}
