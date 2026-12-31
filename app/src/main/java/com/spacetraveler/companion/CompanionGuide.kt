package com.spacetraveler.companion

/** Only explicit requests can move the bird. Similarity is used exclusively for read-only help. */
class CompanionGuide(lines: List<String>) {
    data class Answer(val id: String, val text: String)

    private val aliases = mapOf(
        "怎样才能" to "怎么", "咋样才能" to "怎么", "怎么样才能" to "怎么",
        "该怎样" to "怎么", "要如何" to "怎么", "怎么样才可以" to "怎么",
        "怎么才能" to "怎么", "咋个" to "怎么", "哪儿" to "哪里", "在哪边" to "在哪里",
        "咋回事" to "为什么", "为啥子" to "为什么", "为啥" to "为什么",
        "飞行器" to "飞船", "船只" to "飞船", "驾驶杆" to "摇杆", "操纵杆" to "摇杆",
        "舷窗玻璃" to "舷窗", "窗户" to "舷窗", "平板电脑" to "平板", "呼出" to "叫出",
        "自动开船" to "自动驾驶", "自动飞行" to "自动驾驶", "自动驾驶仪" to "自动驾驶",
        "停歇杆子" to "栖杆", "停歇杆" to "栖杆", "休息架" to "栖杆", "鸟架" to "栖杆",
        "小蜂鸟" to "蜂鸟", "手指尖" to "指尖", "食指尖" to "指尖", "手心" to "手掌",
        "搓碟" to "搓唱片", "调节进度" to "调进度", "后退播放" to "快退",
        "教教我" to "怎么", "教我" to "怎么", "我想学习" to "怎么", "我想学" to "怎么",
        "离开地面" to "起飞", "的方法" to "", "才能" to "", "怎样" to "怎么", "如何" to "怎么", "咋" to "怎么", "着陆" to "降落",
        "升空" to "起飞", "掌心" to "手掌", "小鸟" to "蜂鸟", "啥" to "什么",
        "为何" to "为什么", "没法" to "不能", "无法" to "不能",
        "灰色" to "灰", "按键" to "按钮", "饲养" to "喂", "喂养" to "喂",
        "天体音乐盒" to "唱片机", "音乐盒" to "唱片机", "留声机" to "唱片机",
        "唱片工作室" to "唱片", "唱片工厂" to "唱片", "天体唱片" to "唱片",
        "唱片儿" to "唱片", "铃当" to "铃铛", "铃铛儿" to "铃铛", "唱针" to "铃铛",
        "天文知识卡" to "天文资料卡", "歌单" to "曲目列表",
    )
    private val question = Regex("怎么|什么|为什么|多少|哪里|在哪|多久|哪些|教我|吗|能否|能不能|可不可以")
    private val filler = Regex("请问|我想知道|麻烦告诉我|请告诉我|能不能告诉我|想请教一下|请教一下|到底|究竟|应该|一下|[呀呢嘛啊啦哦吧的了]")
    // Daily phrases must not affect tutorial IDF or compete with technical questions.
    private val daily = mutableMapOf<String, Answer>()
    private val answers = mutableMapOf<String, Answer>()
    private val exact = mutableMapOf<String, Answer>()
    private val normalizedQuestions = mutableMapOf<String, Answer?>()
    private val practice = mutableMapOf<String, Answer>()
    private val topics = mutableMapOf<Answer, MutableSet<String>>()
    private val ask = Regex("谁|几时|几点|多远|多大|多高|多长|多重|哪|为何|是不是|有没有|能不能|讲讲|介绍|告诉我|查询|资料|说说|咋|[?？]")
    private val tutorial: IntentIndex<Answer>
    // 日常问法只用整句归一化，不与教程混排。归一化后有不同答案的句子必须精确命中。
    private val conversationKeys = mutableMapOf<String, Answer?>()
    private val chatPrefix = Regex("^(?:请问|麻烦问下|我想知道|能不能告诉我|请告诉我|话说|那个)")
    private val chatFiller = Regex("现在|此刻|目前|真的|一下子?|[呀啊呢哦啦哇嘞呗嘛]")
    private val mood = Regex("^(?:我)?(?:今天|这会儿|最近)?(?:我)?(?:感觉|觉得|心里)?(?:有点儿?|有些|特别|非常|好|很|实在是|挺|太|蛮)?(累|疲惫|疲倦|难过|伤心|不开心|不高兴|无聊|害怕|紧张|担心|失望|开心|高兴|孤独|生气|兴奋|烦|着急)(?:了|的)?$")
    private val request = Regex("^(?:你)?(?:能不能|可不可以|能否|可以|能|麻烦你|请你|请)?(?:给我|帮我|为我)?(再?)(?:说|来|讲)(?:一?个|一则|一段)?(.*(?:故事|笑话|谜语|绕口令))(?:好不好|好吗|行吗|可以吗|吧|吗)?$")
    private val preference = Regex("^你(?:平时)?(?:最|比较|更)?(?:喜欢|爱|偏爱)(?:听)?(?:什么样的|哪种|哪一类|什么类型的|什么)(颜色|音乐|歌|花|动物|天气|季节|声音|游戏|礼物)$")
    private val denied = Regex("^(?:请|麻烦|我|你|我让你)?(?:别|不要|不许|不想|不用|没让|没叫|不需要|不必|并不|才不)")

    private fun casual(body: String): String {
        val text = body.replaceFirst(chatPrefix, "").replace(chatFiller, "")
            .replace("在我身边吗", "在吗").replace("有没有在听我说话", "听得见我说话吗")
            .replace("能听得见", "听得见").replace("听得到我说话", "听得见我说话")
            .replace("你在忙什么", "你在做什么").replace("你在干什么", "你在做什么")
        mood.matchEntire(text)?.let {
            return "心情" + when (val word = it.groupValues[1]) {
                "疲倦", "疲惫" -> "累"
                "伤心", "不开心", "不高兴" -> "难过"
                "高兴" -> "开心"
                else -> word
            }
        }
        request.matchEntire(text)?.let { return it.groupValues[1] + "讲" + it.groupValues[2] }
        preference.matchEntire(text)?.let { return "喜好" + it.groupValues[1].replace("歌", "音乐") }
        return text
    }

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
        daily.forEach { (phrase, answer) ->
            if (answer.id !in reserved) {
                val key = casual(phrase)
                if (key !in conversationKeys) conversationKeys[key] = answer
                else if (conversationKeys[key] != answer) conversationKeys[key] = null
            }
        }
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
        if (denied.containsMatchIn(body)) return null
        return conversationKeys[casual(body)]
    }

    fun reply(body: String, hasTarget: Boolean, explicitQuestion: Boolean): Answer? {
        return conversation(body) ?: afterConversationMiss(body, hasTarget, explicitQuestion)
    }

    internal fun afterConversationMiss(body: String, hasTarget: Boolean, explicitQuestion: Boolean): Answer? {
        if (denied.containsMatchIn(body) && body !in exact) return null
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
        if (denied.containsMatchIn(normalized)) return null
        val text = clean(normalized)
        practice[text]?.let { return it }
        normalizedQuestions[text]?.let { return it }
        if (text in setOf("唱片", "唱片机")) return byId("disclink")
        if (text.contains("星座") || text.contains("视星等") || text.endsWith("光年")) return null
        if (!question.containsMatchIn(text) && !ask.containsMatchIn(text)) return null
        musicIntent(text)?.let { return byId(it) }
        topicIntent(text)?.let { return byId(it) }
        val best = tutorial.match(text, 0.39, 0.065) ?: return null
        // “颜色”“怎么用”等通用词不足以把闲聊或其他设备的问题引到星图。
        if (best.id.startsWith("chart") && !chartTopic.containsMatchIn(text)) return null
        // A question word or the device name alone cannot identify the requested operation.
        return best.takeIf { subjectTerms(text).any(topics.getValue(best)::contains) }
    }

    private fun subjectTerms(text: String): List<String> {
        val subject = text.replace(question, "").replace("唱片机", "").replace("唱片", "")
        return if (subject.length == 1) listOf(subject) else subject.windowed(2)
    }

    // 同时确认主题和谓语，处理口语倒装。多主题或不完整的句子留给原有的歧义检查。
    private val chartTopic = Regex("星图|立方体|卫星|行星系")
    private val topicsByAction = listOf(
        "星图" to listOf("拖动|平移" to "chartmove", "选中|捏选" to "chartselect",
            "创建航点|展开菜单" to "chartmenu", "怎么用|怎么使用|怎么操作" to "chartuse"),
        "栖杆|休息支架" to listOf("挪|移|拖|搬|位置|悬空|放置" to "perchmove", "回|返回" to "home"),
        "手背|手掌|手上" to listOf("落|停|站|趴" to "hand"),
        "指尖|食指|手指" to listOf("追|跟|绕|转圈" to "howpetitema"),
        "手势|绕指|落手" to listOf("切换|换手势|来回换|有效多久" to "howpetitemc"),
        "蜂鸟" to listOf("麦克风|没听到|听不见|听不到|听不清" to "birdmic", "改名|换个名字" to "birdrename",
            "喂|吃什么" to "food", "召唤|取出|叫出来" to "summon"),
        "降落|起飞" to listOf("发灰|灰|不能|按不|点不|不了|不让|不行" to "gray"),
        "自动驾驶" to listOf("开启|启动|打开|开始|用|启用" to "autoroute"),
        "平板" to listOf("叫出|调出|拿出|取出|召唤|找不到" to "gettablet"),
        "舷窗" to listOf("远程|隔空" to "pinchwindow", "调大|放大|缩小|大小|尺寸" to "window"),
        "新手教程" to listOf("跳过|关闭|关掉|取消|禁用" to "omitlesson", "开始|开启|进入|重学" to "startlesson"),
    ).map { (topic, rules) -> Regex(topic) to rules.map { (action, id) -> Regex(action) to id } }

    private fun topicIntent(text: String): String? = topicsByAction.mapNotNull { (topic, rules) ->
        if (!topic.containsMatchIn(text)) null else rules.firstOrNull { it.first.containsMatchIn(text) }?.second
    }.distinct().singleOrNull()

    private val music = Regex("唱片|铃铛|音乐|听歌|放歌|播歌|歌曲|曲目|这首歌|播放进度")

    private val musicRules = listOf(
        "权限|授权" to "discgrant",
        "切歌|换歌|下一首|换曲" to "discswitch",
        "暂停" to "discpause",
        "停止" to "discstop",
        "绿条|绿带|绿色|变绿" to "discgreen",
        "拉多远|拉多长|几厘米|多少厘米" to "howplaybackitemk",
        "快进|快退|调.*进度|拖.*进度|进度.*(调|拖|改)|搓唱片|往[前后]拉|往回(倒|拉|拖)|跳到" to "discseek",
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
        "(?:收起|收回|收走|收起来).*唱片机|唱片机.*(?:收起|收回|收走)" to "discdismiss",
        "(?:收起|收回|收走|收进|放回|拿回).*唱片|唱片.*(?:收起|收回|收走|收进|放回|拿回)" to "discreturn",
        "取出唱片机|召唤唱片机|唱片机在哪" to "record",
        "播放|听歌|听音乐|放歌|播歌|放音乐|唱片机怎么用|怎么使用唱片机" to "discplay",
        "什么是唱片|唱片机?是什么|介绍.*唱片|有什么区别|什么关系" to "disclink",
    ).map { (pattern, id) -> Regex(pattern) to id }

    private fun musicIntent(text: String): String? {
        if (!music.containsMatchIn(text)) return null
        return musicRules.firstOrNull { it.first.containsMatchIn(text) }?.second
    }
}
