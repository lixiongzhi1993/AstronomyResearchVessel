package com.spacetraveler.predev.navigator.reply

/**
 * 导航员一句回复 + 它引用了哪些事实。
 *
 * [factsUsed] 保留"原样插入回复的数值片段"，是 [GroundingValidator] 判定
 * "回复里的数字是否有出处"的唯一白名单。
 */
data class NavigatorReply(
    /** 实际要念出来的文本。 */
    val text: String,
    /** 插入回复的、来自快照的数值片段（例如 `12.4 公里`）。 */
    val factsUsed: List<String>,
    /** 是否走了降级路径（例如小模型不可用 / 输出不合规）。 */
    val degraded: Boolean = false,
    /** 降级原因，写进日志用；不降级为 null。 */
    val degradedReason: String? = null,
) {
    /** 字数（用于 TTS 时长预算与日志）。 */
    fun characterCount(): Int = text.length
}

/**
 * 拼装回复的小工具：**只有**通过 [fact] 插入的片段才进入白名单，
 * 避免先拼字符串、事后补白名单（那样一定会漏）。
 */
class ReplyBuilder {
    private val builder = StringBuilder()
    private val facts = mutableListOf<String>()

    /** 追加固定措辞（不含数值）。 */
    fun say(segment: String): ReplyBuilder {
        builder.append(segment)
        return this
    }

    /** 追加一个来自快照的数值片段，并登记为事实。 */
    fun fact(spoken: String): ReplyBuilder {
        builder.append(spoken)
        facts += spoken
        return this
    }

    /** 收尾：补句号（已有标点则不动）。 */
    fun build(): NavigatorReply {
        val trimmed = builder.toString().trim()
        val text = if (trimmed.isEmpty() || trimmed.last() in "。！？.!?") trimmed else "$trimmed。"
        return NavigatorReply(text = text, factsUsed = facts.toList())
    }
}
