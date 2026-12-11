package com.spacetraveler.companion

/**
 * 玩家对「啾啾」说的一句话，解析成**意图**（纯函数，零 SDK，JVM 可测）。
 *
 * ## 为什么先解析成意图再分发
 *
 * 语音输入有三条来源（STT 最终文本 / 调试文本注入 / 将来的 AI 工具回执），
 * 它们都必须落到**同一张词表**上，否则"真机听得懂、模拟器里调不出来"。
 * 词表与规范化只在这里写一份，其余地方只认识 [Intent]。
 *
 * ## 口径（需求 2026-12-11 第 c 条）
 *
 * - 命令 = **宠物名 + 指令**：先出现「啾啾」，再出现指令；中间的逗号 / 空格 / 句号都忽略；
 * - 没叫名字的说法（「过来」「吃饭」）**不执行** —— 房间里的对话很多，
 *   不能因为一句"我吃过了"就把它叫来；
 * - 只认本表里的四条指令；其余（含"啾啾你好"）返回 `null`，由上层决定要不要交给 AI。
 */
object CompanionCommand {

    /** 宠物名（也是命令前缀）。换名字只改这里。 */
    const val PET_NAME: String = "啾啾"

    /** 「安静」持续多久（秒）：需求写的是 60 分钟，且**其他指令会打断静音**。 */
    const val QUIET_SECONDS: Float = 60f * 60f

    /** 可执行的意图。 */
    enum class Intent(
        /** 调试 / 日志里的名字（小写唯一口径）。 */
        val wireName: String,
        /** 中文名（日志与调试回执用；**不**画成气泡，气泡只说鸟自己的话）。 */
        val designName: String,
    ) {
        /** 「过来」：飞到手边悬停，再按手势落到手掌 / 绕食指。 */
        COME("come", "过来"),

        /** 「去那边 / 去那里」：飞向玩家注视点最近的水平位置。 */
        GO_THERE("go_there", "去那边"),

        /** 「来吃饭」：飞到平整的天星花蜜上采蜜。 */
        EAT("eat", "来吃饭"),

        /** 「安静」：60 分钟内不主动叫，其他指令会打断它。 */
        QUIET("quiet", "安静"),
    }

    /**
     * 解析一句话。
     *
     * @param text 语音识别 / 调试注入的原文（可以带标点与空格）
     * @return 命中的意图；**没叫名字**或指令不在表里返回 `null`
     */
    fun parse(text: String): Parsed? {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return null
        val nameIndex = normalized.indexOf(PET_NAME)
        if (nameIndex < 0) return null
        val body = normalized.substring(nameIndex + PET_NAME.length)
        if (body.isEmpty()) return null
        val intent =
            when {
                // 长的先判：「来吃饭」含「吃饭」，但两条都映射 EAT，顺序不影响语义；
                // 保留"长词优先"的写法是为了将来加「去吃饭的地方」这类更长的命令。
                EAT_PHRASES.any { body.contains(it) } -> Intent.EAT
                GO_THERE_PHRASES.any { body.contains(it) } -> Intent.GO_THERE
                QUIET_PHRASES.any { body.contains(it) } -> Intent.QUIET
                // 「过来」放最后：它最短，先判会把「别过来」也当成 COME；
                // 词表里没有"别过来"，所以这里只判包含，命中即算。
                COME_PHRASES.any { body.contains(it) } -> Intent.COME
                else -> return null
            }
        return Parsed(intent, text.trim())
    }

    /**
     * 规范化：去掉所有标点与空白，统一小写。
     *
     * 只保留汉字 / 字母 / 数字 —— 标点集合写死在这里，避免用正则 `\p{P}` 把
     * "「」·" 这类中文标点漏掉（它们会被 STT 原样返回）。
     */
    fun normalize(text: String): String {
        val builder = StringBuilder(text.length)
        for (character in text) {
            when {
                character.isWhitespace() -> Unit
                character in PUNCTUATION -> Unit
                else -> builder.append(character.lowercaseChar())
            }
        }
        return builder.toString()
    }

    /**
     * 一条解析结果。
     *
     * @param intent 意图
     * @param rawText 原话（日志与调试回执用，保留玩家原本的措辞；**不**画成气泡 ——
     *   气泡只说鸟自己的话，见 `CompanionUtterance`）
     */
    data class Parsed(val intent: Intent, val rawText: String)

    /** 常见标点（中英文都列上，STT 会按语言混着给）。 */
    private val PUNCTUATION: Set<Char> =
        setOf(
            '，', '。', '！', '？', '、', '；', '：', '“', '”', '‘', '’', '（', '）', '「', '」', '·',
            ',', '.', '!', '?', ';', ':', '"', '\'', '(', ')', '~', '—', '-', '…',
        )

    private val COME_PHRASES: List<String> = listOf("过来", "过来吧", "过来一下")

    private val GO_THERE_PHRASES: List<String> = listOf("去那边", "去那里", "去那儿")

    private val EAT_PHRASES: List<String> = listOf("来吃饭", "吃饭啦", "吃饭了", "吃饭吧", "吃饭")

    private val QUIET_PHRASES: List<String> = listOf("安静", "别吵", "小声点", "闭嘴")
}
