package com.spacetraveler.predev.navigator.language

import com.spacetraveler.predev.navigator.context.UniverseContext

/**
 * 本地小模型（SLM）的接入点。
 *
 * ## 职责边界（重要）
 *
 * 小模型**只负责改写措辞**，不负责决定"回答什么"，也不允许引入新事实。
 * 事实由 [com.spacetraveler.predev.navigator.reply.NavigatorResponder] 给出；
 * 改写结果还要过一遍 [com.spacetraveler.predev.navigator.reply.GroundingValidator]，
 * 出现任何没有出处的数字就整句丢弃、退回规则回复。
 *
 * 这样做的代价是"小模型的价值被限制在语气上"；收益是导航员永远不会报错距离。
 */
interface NavigatorLanguageModel {
    /** 模型标识，写进日志（例如 `ollama:qwen2.5:1.5b`）。 */
    val id: String

    /** 探测是否可用；实现必须自带短超时，不能阻塞会话。 */
    fun isAvailable(): Boolean

    /**
     * 改写一句已核实过的事实陈述。
     *
     * @return 改写后的文本；不可用 / 超时 / 输出为空返回 null（调用方保留原句）。
     */
    fun rewrite(draft: String, context: UniverseContext): String?
}

/**
 * 测试 / 演示用：给定函数产生"改写结果"。
 *
 * 让单测可以在不联网的情况下验证"小模型胡说 → 被拦下"这条路径。
 */
class StubLanguageModel(
    override val id: String = "stub",
    private val available: Boolean = true,
    private val rewriter: (String, UniverseContext) -> String?,
) : NavigatorLanguageModel {

    override fun isAvailable(): Boolean = available

    override fun rewrite(draft: String, context: UniverseContext): String? =
        if (available) rewriter(draft, context) else null
}

/**
 * 把"事实草稿"包装成给本地模型的提示词。
 *
 * 提示词里刻意重复三条硬约束：不加数字、不加新事实、保持简短。
 * 小模型不遵守是常态，所以提示词只是"提高合规率"，真正的保证在校验器。
 */
object RewritePrompt {

    /** 系统提示词。 */
    const val SYSTEM: String =
        "你是太空飞船的导航员。把给定的事实陈述改写成一句中文口语，语气冷静简短。" +
            "禁止添加任何新数字、新名称或新事实；禁止省略原有数字；只改变措辞。"

    /** 组合用户提示。 */
    fun user(draft: String, context: UniverseContext): String = buildString {
        appendLine("当前目标：${context.targetName ?: "无"}")
        appendLine("事实陈述：$draft")
        append("只输出改写后的那一句话，不要解释。")
    }
}
