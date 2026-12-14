package com.spacetraveler.companion

/** Only explicit requests can move the bird. Similarity is used exclusively for read-only help. */
class CompanionGuide(lines: List<String>) {
    data class Answer(val id: String, val text: String)

    private val aliases = mapOf(
        "教教我" to "怎么", "教我" to "怎么", "我想学习" to "怎么", "我想学" to "怎么",
        "离开地面" to "起飞", "的方法" to "", "才能" to "", "怎样" to "怎么", "如何" to "怎么", "咋" to "怎么", "着陆" to "降落",
        "升空" to "起飞", "掌心" to "手掌", "小鸟" to "蜂鸟", "啥" to "什么",
        "为啥" to "为什么", "为何" to "为什么", "没法" to "不能", "无法" to "不能",
        "灰色" to "灰", "按键" to "按钮", "饲养" to "喂", "喂养" to "喂",
        "天体音乐盒" to "唱片机", "音乐盒" to "唱片机", "留声机" to "唱片机",
        "唱片工作室" to "唱片", "唱片工厂" to "唱片", "天体唱片" to "唱片",
        "唱片儿" to "唱片", "铃当" to "铃铛", "铃铛儿" to "铃铛", "唱针" to "铃铛",
        "天文知识卡" to "天文资料卡", "歌单" to "曲目列表",
    )
    private val question = Regex("怎么|什么|为什么|多少|哪里|在哪|多久|哪些|教我|吗|能否|能不能|可不可以")
    private val filler = Regex("请问|请告诉我|一下|[呀呢嘛啊啦哦吧的了]")
    // Daily phrases must not affect tutorial IDF or compete with technical questions.
    private val daily = mutableMapOf<String, Answer>()
    private val answers = mutableMapOf<String, Answer>()
    private val exact = mutableMapOf<String, Answer>()
    private val normalizedQuestions = mutableMapOf<String, Answer?>()
    private val practice = mutableMapOf<String, Answer>()
    private val topics = mutableMapOf<Answer, MutableSet<String>>()
    private val ask = Regex("谁|几时|几点|多远|多大|多高|多长|多重|哪|为何|是不是|有没有|能不能|讲讲|介绍|告诉我|查询|资料|说说|咋|[?？]")
    private val tutorial: IntentIndex<Answer>
    private val chat: IntentIndex<Answer>
    private val chatFiller = Regex("请问|现在|此刻|目前|一下|真的|呀|啊|呢|哦|啦")
    private val technical = Regex("怎么|如何|为什么|哪里|在哪|什么|哪颗|飞船|星系|天体|行星|按钮|教程|别|不要|没有|不是")
    private fun casual(body: String) = body.replace(chatFiller, "")
        .replace("在我身边吗", "在吗").replace("有没有在听我说话", "听得见我说话吗")

    init {
        val rows = lines.filter { it.isNotBlank() }.flatMap { line ->
            val parts = line.split('|')
            require(parts.size >= 3 && parts.first().matches(Regex("[a-z]+")))
            val answer = Answer(parts[0], parts[1])
            answers[answer.id] = answer
            if (answer.id.startsWith("chat")) {
                for (phrase in parts.drop(2)) {
                    val key = CompanionCommand.normalize(phrase)
                    require(daily.put(key, answer) == null) { "重复的日常问法 $key" }
                }
                emptyList()
            } else if (answer.id.startsWith("howpractice")) {
                for (phrase in parts.drop(2)) {
                    practice[clean(phrase)] = answer
                }
                emptyList()
            } else parts.drop(2).map {
                require(exact.put(CompanionCommand.normalize(it), answer) == null) { "重复教程 $it" }
                val text = clean(it)
                if (text !in normalizedQuestions) normalizedQuestions[text] = answer
                else if (normalizedQuestions[text] != answer) normalizedQuestions[text] = null
                topics.getOrPut(answer) { mutableSetOf() }.addAll(subjectTerms(text))
                answer to text
            }
        }
        tutorial = IntentIndex(rows)
        val reserved = setOf("chatlocation", "chatgalaxy", "chatnearest", "chatdirection",
            "chatnotarget", "chatlost", "chatunknown")
        // Extended small talk stays phrase-only, especially for short and negative statements.
        chat = IntentIndex(daily.filterValues {
            it.id !in reserved && !it.id.startsWith("chatdaily") &&
                !it.id.startsWith("chatfriend") && !it.id.startsWith("chatplay")
        }.map { (q, a) -> a to casual(q) })
    }

    fun byId(id: String): Answer? = answers[id]

    /** 自定义名只显示在本地气泡中。音频使用不带默认名字的通用录音。 */
    fun personalize(answer: Answer, name: String): Answer {
        if (answer.id != "chatname" || name == CompanionCommand.PET_NAME) return answer
        return Answer("chatrename", "我叫${name}，是陪你旅行的小蜂鸟。")
    }

    fun conversation(body: String): Answer? {
        daily[body]?.let { return it }
        if (body in exact) return null
        if (body.length !in 2..40) return null
        val text = casual(body)
        daily[text]?.let { return it }
        if (technical.containsMatchIn(body) || text.length < 4) return null
        return chat.match(text, 0.74, 0.12)
    }

    /** Called only after the wake gate, exact commands and object lookup. */
    fun reply(body: String, hasTarget: Boolean, explicitQuestion: Boolean): Answer? {
        return conversation(body) ?: afterConversationMiss(body, hasTarget, explicitQuestion)
    }

    internal fun afterConversationMiss(body: String, hasTarget: Boolean, explicitQuestion: Boolean): Answer? {
        if (!hasTarget && AstronomyCard.subject(body, null) == null) return byId("chatlost")
        tutorialAnswer(body)?.let { return it }
        if (explicitQuestion || question.containsMatchIn(clean(body)) || ask.containsMatchIn(body)) {
            return byId("chatunknown")
        }
        return null
    }

    private fun clean(body: String) =
        aliases.entries.fold(body) { s, (a, b) -> s.replace(a, b) }.replace(filler, "")
            .replace("我要怎么", "怎么").replace("怎么飞船", "飞船怎么")

    /** Input has already passed the name gate. Reject unrelated questions and close ties. */
    fun lookup(body: String): Answer? {
        conversation(body)?.let { return it }
        return tutorialAnswer(body)
    }

    private fun tutorialAnswer(body: String): Answer? {
        if (body.length !in 2..80) return null
        val normalized = CompanionCommand.normalize(body)
        exact[normalized]?.let { return it }
        val text = clean(normalized)
        practice[text]?.let { return it }
        normalizedQuestions[text]?.let { return it }
        if (text in setOf("唱片", "唱片机")) return byId("disclink")
        if (text.contains("星座") || text.contains("视星等") || text.endsWith("光年")) return null
        if (!question.containsMatchIn(text) && !ask.containsMatchIn(text)) return null
        musicIntent(text)?.let { return byId(it) }
        val best = tutorial.match(text, 0.39, 0.065) ?: return null
        // A question word or the device name alone cannot identify the requested operation.
        return best.takeIf { subjectTerms(text).any(topics.getValue(best)::contains) }
    }

    private fun subjectTerms(text: String): List<String> {
        val subject = text.replace(question, "").replace("唱片机", "").replace("唱片", "")
        return if (subject.length == 1) listOf(subject) else subject.windowed(2)
    }

    private val music = Regex("唱片|铃铛|音乐|听歌|放歌|播歌|歌曲|曲目")

    private val musicRules = listOf(
        "权限|授权" to "discgrant",
        "切歌|换歌|下一首|换曲" to "discswitch",
        "暂停" to "discpause",
        "停止" to "discstop",
        "快进|快退|调.*进度|搓唱片" to "discseek",
        "不响|没声音|没有声音|放不出|播不|播放不|不能播|没声" to "discwait",
        "添加音乐|加歌|导入歌曲|导入音乐" to "discadd",
        "生成失败|做不出|不能生成" to "discfail",
        "上轨|装唱片|唱片放到|放进唱片机|生成.*之后" to "discorbit",
        "制作|做唱片|生成唱片|创建唱片" to "discmake",
        "铃铛.*哪|哪.*铃铛" to "discbell",
        "播放模式" to "discmodes",
        "单曲循环" to "discloop",
        "随机" to "discrandom",
        "全部循环" to "discping",
        "皮肤|换成钢琴|换成琵琶" to "skin",
        "收起唱片机" to "discdismiss",
        "取出唱片机|召唤唱片机|唱片机在哪" to "record",
        "播放|听歌|听音乐|放歌|播歌|放音乐|唱片机怎么用|怎么使用唱片机" to "discplay",
        "什么是唱片|唱片机?是什么|介绍.*唱片|有什么区别|什么关系" to "disclink",
    ).map { (pattern, id) -> Regex(pattern) to id }

    private fun musicIntent(text: String): String? {
        if (!music.containsMatchIn(text)) return null
        return musicRules.firstOrNull { it.first.containsMatchIn(text) }?.second
    }
}
