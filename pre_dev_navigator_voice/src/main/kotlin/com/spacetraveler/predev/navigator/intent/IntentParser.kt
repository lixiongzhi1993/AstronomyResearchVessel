package com.spacetraveler.predev.navigator.intent

/**
 * 关键词驱动的意图识别。
 *
 * ## 为什么先做规则而不是直接上小模型
 *
 * 1. 导航员的问题空间很小（七类），规则命中率足够，且**完全可预测**；
 * 2. 小模型不可用（机器没装、模型没下）时，规则路径必须能独立跑通；
 * 3. 规则是"意图"的基准线：小模型以后只负责改写措辞，不负责决定回答什么。
 *
 * ## 不做的事
 *
 * - 不做槽位抽取（"到木星还有多远"里的"木星"）：目标的唯一权威是上下文快照，
 *   玩家口头说的目标不改变导航员的事实来源。
 * - 不做模糊拼音匹配：写错字就按"没听懂"处理，宁可少答也不乱答。
 */
object IntentParser {

    /** 唤醒词：出现在句首时剥掉，避免"导航员，还有多远"识别成未知意图。 */
    private val wakeWords = listOf("嘿导航员", "导航员", "navigator", "hey navigator")

    /** 意图关键词：**顺序即优先级**，先命中先返回。 */
    private val rules: List<Pair<NavigatorIntent, List<String>>> = listOf(
        NavigatorIntent.Help to listOf("能做什么", "会做什么", "帮助", "怎么用", "help", "what can you do"),
        NavigatorIntent.EtaToTarget to listOf("还要多久", "还有多久", "多久到", "多长时间", "eta", "how long"),
        NavigatorIntent.DistanceToTarget to listOf("多远", "距离", "离目标", "how far", "distance"),
        NavigatorIntent.CurrentLocation to listOf("我在哪", "我们在哪", "当前位置", "哪个星系", "在哪", "where am i", "where are we"),
        NavigatorIntent.SystemScan to listOf("扫描", "探测", "有什么", "星系里", "scan", "what's here"),
        NavigatorIntent.TargetBriefing to listOf("目标是什么", "目标", "介绍一下", "是什么", "what is the target", "target"),
        NavigatorIntent.ShipStatus to listOf("状态", "船体", "燃料", "船况", "status", "hull", "fuel"),
    )

    /**
     * 解析一句玩家输入。
     *
     * @param text 原始识别文本（可能是空串或纯标点）。
     * @return 命中的意图；没有命中返回 [NavigatorIntent.Unknown]（原话放在 `heard`）。
     */
    fun parse(text: String): NavigatorIntent {
        val normalized = normalize(text)
        if (normalized.isBlank()) return NavigatorIntent.Unknown(text)

        for ((intent, keywords) in rules) {
            if (keywords.any { normalized.contains(it) }) return intent
        }
        return NavigatorIntent.Unknown(text)
    }

    /**
     * 小写化、剥唤醒词、把标点换成空格、折叠多余空白。
     *
     * **保留空格**：英文关键词是词组（`how far` / `where are we`），把空格删掉会把
     * `the target` 拼成 `theta rget` 之类的怪串，进而误命中 `eta`。
     */
    fun normalize(text: String): String {
        var normalized = text.lowercase().trim()
        wakeWords.forEach { word ->
            if (normalized.startsWith(word)) normalized = normalized.removePrefix(word)
        }
        val cleaned = buildString {
            normalized.forEach { character ->
                append(if (character.isWhitespace() || character in punctuation) ' ' else character)
            }
        }
        return cleaned.replace(Regex("\\s+"), " ").trim()
    }

    /** 归一化时要清掉的标点（中英文都列出来，避免依赖 Unicode 分类的版本差异）。 */
    private const val punctuation = "，。！？、；：“”‘’（）…—,.!?;:\"'()"
}
