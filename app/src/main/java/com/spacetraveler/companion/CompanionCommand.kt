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
 * ## 口径（需求 2026-12-11 第 c 条 + 2026-12-14 同音容错）
 *
 * - 命令 = **宠物名 + 指令**：先出现名字（规范名或 §2.4 的同音变体），再出现指令；
 *   中间的逗号 / 空格 / 句号都忽略；
 * - 没叫名字的说法（「过来」「吃饭」）**不执行** —— 房间里的对话很多，
 *   不能因为一句"我吃过了"就把它叫来；
 * - 默认名和动作只认显式词表，自定义名额外允许句首逐字同音，不做编辑距离匹配：
 *   STT 真机把「啾啾过来」听成「舅舅，过来！」（2026-12-14 实测），模糊匹配会把日常对话
 *   （"我舅舅过来了"）也吸进来。词表与规则见 `docs/design/hummingbird-companion.md` §2.4；
 * - 只叫名字、没有指令（「啾啾」「舅舅？」）由 [isNameOnly] 判出，由上层用两声鸣叫回应；
 * - 只认本表里的五条指令；其余（含"啾啾你好"）返回 `null`，由上层决定要不要交给 AI。
 */
object CompanionCommand {

    /** 默认唤醒名。 */
    const val PET_NAME: String = "啾啾老师"

    /**
     * 名字的**同音 / 近音变体**（含规范名，顺序无关）。
     *
     * 为什么写成穷举表而不是"按拼音相似度生成"：生成器会把"我舅舅过来了"这类日常对话
     * 也当成在叫鸟（需求要的是"鹦鹉学舌"级的容错，不是语音助手级的误解）。
     * 依据（真机日志 / 同音理由）写在 `docs/design/hummingbird-companion.md` §2.4；
     * 新增一条必须同时补一条测试，否则下一次回归时表与测试会各说各话。
     */
    val PET_NAME_VARIANTS: List<String> =
        listOf(
            "啾啾", // 简称
            "舅舅", // 真机实测（2026-12-14：「舅舅，过来！」）
            "究究", // 同音 jiū
            "揪揪", // 同音 jiū
            "赳赳", // 同音 jiū
            "秋秋", // 近音 qiū
            "球球", // 近音 qiú
            "九九", // 同音 jiǔ
            "久久", // 同音 jiǔ
            "酒酒", // 同音 jiǔ
        )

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

        /** 「回去」：飞回休息支架（栖杆）落地收翅；没有支架时不空飞。 */
        GO_BACK("go_back", "回去"),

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
    fun parse(text: String, petName: String = PET_NAME): Parsed? {
        val body = addressedBody(text, petName) ?: return null
        return parseBody(body, text)
    }

    private fun parseBody(body: String, text: String): Parsed? {
        // “吃饭了”可以叫鸟采蜜，“吃饭了吗”是问候，不能先剥掉问句尾词。
        if (body == "吃饭了吗") return null
        val request = body.replaceFirst(prefix, "").replaceFirst(suffix, "")
        val intent = when (request) {
            in EAT_PHRASES -> Intent.EAT
            in GO_THERE_PHRASES -> Intent.GO_THERE
            in GO_BACK_PHRASES -> Intent.GO_BACK
            in QUIET_PHRASES -> Intent.QUIET
            in COME_PHRASES -> Intent.COME
            else -> spokenIntent(body) ?: return null
        }
        return Parsed(intent, text.trim())
    }

    // 只接受完整请求，避免问句、否定、转述和冲突目标误触发。
    private val prefix = Regex("^(?:请你|请|你能不能|能不能|你可以|可以|麻烦你|快点|快)")
    private val suffix = Regex("(?:一下)?(?:好不好|好吗|可以吗|吧|呀|啦|啊|哦|吗)?$")

    // 只剥离请求语气，剩余部分必须整句匹配，禁止靠相似度忽略否定、转述或第二个目标。
    private val lead = Regex("^(?:请你|请|麻烦你|我想让你|我希望你)?你?(?:可不可以|能不能|能否|可以|能)?(?:先|稍微|赶紧|快点|快|慢慢地|慢慢)?")
    private val end = Regex("(?:一下子|一下|一会儿|一会|一小会儿|一点点|一点|点)?(?:好不好|好么|好吗|可以吗|行不行|行吗|吧|呀|啦|啊|哦|吗|嘛|呗)?$")
    private val requests = mapOf(
        Intent.COME to Regex("(?:飞?过来|飞来|飞?(?:到|来)我的?(?:这边|这里|这儿|身边|旁边|跟前|手边|手上|手掌上)来?|靠近我|离我近|来找我)(?:陪陪我|陪我)?"),
        Intent.GO_THERE to Regex("(?:飞到|飞去|去|到|飞往)(?:那边儿?|那儿|那里|我(?:正?在)?看着?的地方|那个地方)去?"),
        Intent.GO_BACK to Regex("飞?回(?:去|来|家|到?(?:你的|自己的?|休息)?(?:小?窝里?|架子上?|支架上?|栖杆上?)去?)(?:休息|歇|歇歇)?"),
        Intent.EAT to Regex("(?:飞去|去|过来|来|飞过来)?(?:吃(?:点|一些|一点)?(?:东西|饭|花蜜)|喝(?:点|一些|一点|口)?花蜜|采蜜|进食)"),
        Intent.QUIET to Regex("(?:保持安静|安静|小声|别再?(?:叫|吵|出声)了?|不要再?(?:叫|吵|出声)了?)"),
    )

    private fun spokenIntent(body: String): Intent? {
        if (body.length !in 2..48) return null
        val core = body.replaceFirst(lead, "").replaceFirst(end, "")
        return requests.entries.firstOrNull { it.value.matches(core) }?.key
    }

    const val MAX_NAME_LENGTH = 4
    private val savedName = Regex("[A-Za-z一-鿿]{2,8}")

    fun isValidName(name: String): Boolean = name.length <= MAX_NAME_LENGTH && isSavedName(name)

    /** 保留旧版已保存的 5–8 字唤醒词，重新命名时使用 isValidName。 */
    fun isSavedName(name: String): Boolean = savedName.matches(name)

    // tools/companion_voice/wake_pinyin.py 生成。零表示未知读音，不能互相匹配。
    private val syllables by lazy {
        CompanionCommand::class.java.getResourceAsStream("/wake/mandarin.bin")?.use { stream ->
            val data = java.io.DataInputStream(stream.buffered())
            ShortArray('鿿' - '一' + 1) { data.readShort() }
        }
    }

    private fun matchesCustomName(spoken: String, name: String): Boolean {
        if (spoken.length < name.length) return false
        if (spoken.startsWith(name, ignoreCase = true)) return true
        val start = if (name.startsWith("啾啾") && PET_NAME_VARIANTS.any { spoken.startsWith(it) })
            "啾啾".length else 0
        for (i in start until name.length) {
            val expected = name[i]
            val heard = spoken[i]
            if (expected.lowercaseChar() == heard) continue
            if (expected !in '一'..'鿿' || heard !in '一'..'鿿') return false
            val table = syllables ?: return false
            val id = table[expected - '一']
            if (id.toInt() == 0 || id != table[heard - '一']) return false
        }
        return true
    }

    fun addressedBody(text: String, petName: String = PET_NAME): String? {
        val spoken = normalize(text)
        if (petName != PET_NAME) {
            if (!isSavedName(petName) || !matchesCustomName(spoken, petName)) return null
            return spoken.substring(petName.length)
        }
        // 优先匹配完整称呼，再兼容旧版简称，避免把“老师”当成指令内容。
        if (matchesCustomName(spoken, PET_NAME)) {
            val fullName = spoken.take(PET_NAME.length)
            var end = fullName.length
            while (spoken.startsWith(fullName, end)) end += fullName.length
            return spoken.substring(end)
        }
        val name = firstPetName(spoken)?.takeIf { it.index == 0 } ?: return null
        var end = name.variant.length
        while (spoken.startsWith(name.variant, end)) end += name.variant.length
        return spoken.substring(end)
    }

    /** 收起只隐藏模型。在任何行为副作用前统一分流，含仅叫名字和静音。 */
    sealed interface Request {
        data object Ignore : Request
        data object Inactive : Request
        data object NameOnly : Request
        data class Question(val body: String) : Request
        data class Action(val parsed: Parsed) : Request
    }

    fun route(text: String, requested: Boolean, loaded: Boolean, petName: String = PET_NAME): Request {
        val body = addressedBody(text, petName) ?: return Request.Ignore
        val present = requested && loaded
        if (body.isEmpty()) return if (present) Request.NameOnly else Request.Inactive
        val parsed = parseBody(body, text) ?: return Request.Question(body)
        return if (present) Request.Action(parsed) else Request.Inactive
    }

    /**
     * 这句话是不是**只叫了名字、没有具体指令**（例如「啾啾」「舅舅？」）。
     *
     * 用途：鸟用**两声鸣叫**回应"你叫我干嘛？"，不执行任何动作、也不出气泡。
     * 判据收得很紧：名字必须**在句首**（仅忽略标点与空白）、且之后没有任何字符。
     * 这样「啾啾你好」（在闲聊）、「过来，啾啾」（指令在前 + 称呼在后）都不会被当成"只叫名字"。
     *
     * @param text 语音识别 / 调试注入的原文
     * @return `true` = 名字在句首、且没有指令；其余一律 `false`
     */
    fun isNameOnly(text: String, petName: String = PET_NAME): Boolean = addressedBody(text, petName) == ""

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
     * 句子里**最早出现**的名字变体。
     *
     * 同一位置命中多个变体时取更长的那一个（例如将来加入三字变体时，不会只吃掉前两个字）。
     *
     * @param normalized [normalize] 之后的文本
     * @return 命中的变体与下标；没有命中时为 `null`
     */
    private fun firstPetName(normalized: String): NameHit? {
        var bestIndex = Int.MAX_VALUE
        var bestVariant: String? = null
        for (variant in PET_NAME_VARIANTS) {
            val index = normalized.indexOf(variant)
            if (index < 0) continue
            if (index < bestIndex || (index == bestIndex && variant.length > (bestVariant?.length ?: 0))) {
                bestIndex = index
                bestVariant = variant
            }
        }
        val variant = bestVariant ?: return null
        return NameHit(variant, bestIndex)
    }

    /** 一次名字命中：哪个变体、从哪个下标开始。 */
    private data class NameHit(val variant: String, val index: Int)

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

    /**
     * 「过来」。
     *
     * `郭来` / `过拉` 是近音推演（`guò lái` 的声母 / 韵母常见混淆，**未真机取证**）：
     * 收它们的理由是"过来"是最常用的指令，漏识别的代价高于多认一个近音词；
     * 若真机复测发现误触发，按 §2.4 规则 4 删行并同步删测试。
     */
    private val COME_PHRASES: List<String> = listOf("过来", "过来吧", "过来一下", "郭来", "过拉", "飞过来", "到我这儿来", "飞到我身边", "来我这里", "靠近我一点", "到我这里来")

    /** 「去那边」：按玩家注视点找落点。 */
    private val GO_THERE_PHRASES: List<String> = listOf("去那边", "去那里", "去那儿", "去那边儿", "飞到那儿", "飞到那边", "去我看的地方")

    /**
     * 「回去」：飞回休息支架。
     *
     * `回来` 是真机 STT 实测的说法（2026-12-14 10:54:55 `最终「啾啾回来。」`）：
     * 玩家口语里"回来"与"回去"混用，STT 按发音给的也是"回来"，所以两条都收。
     * 与「过来」不冲突：`回来` 里没有 `过来` 这个子串。
     */
    private val GO_BACK_PHRASES: List<String> = listOf("回去", "回去吧", "回去啦", "回来", "回来吧", "回家", "回架子上去", "回去休息", "飞回栖杆", "回去歇一会儿")

    private val EAT_PHRASES: List<String> = listOf("来吃饭", "吃饭啦", "吃饭了", "吃饭吧", "吃饭", "去吃点东西", "去喝花蜜", "开饭", "去吃饭")

    private val QUIET_PHRASES: List<String> = listOf("安静", "别吵", "小声点", "闭嘴", "别叫", "别叫了", "不要出声", "先不要出声", "安静一点")
}
