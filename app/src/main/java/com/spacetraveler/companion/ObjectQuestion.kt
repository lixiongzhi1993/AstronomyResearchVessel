package com.spacetraveler.companion

/** 只接受完整指代问句。具名问题、方向天体、转述及否定仍由原路处理。 */
internal object ObjectQuestion {
    private val prefix = Regex("^(?:请问|我想知道|请告诉我|告诉我|能不能告诉我|帮我看看|你能告诉我|能告诉我|麻烦你|请你)?(?:现在|此刻)?")
    private val subject = "(?:(?:我)?(?:眼前|面前|正前方|看到|看见|看着|注视|盯着|正看着|正在看的?|正在注视着?|正盯着|眼睛看着)的?)?" +
        "(?:这|那)?(?:个|件|台|块|根|张|扇)?(?:物体|物品|东西|设备|装置|玩意儿?|面板|屏幕|屏|小球|模型)?"
    private val identify = Regex("($subject)(?:是(?:个)?(?:什么|啥)(?:东西|物体|设备)?|有什么用|是?干什么用的?|是做什么的|怎么(?:用|操作|使用)|如何使用)")
    private val explain = Regex("(?:请)?(?:帮我|给我)?(?:介绍一下|讲讲|说说)($subject)")
    private val vague = setOf("这", "那", "这个", "那个", "它")

    fun matches(body: String): Boolean {
        val text = CompanionCommand.normalize(body).replaceFirst(prefix, "").trimEnd('啊', '呀', '呢', '嘛', '吧')
        val target = identify.matchEntire(text)?.groupValues?.get(1)
            ?: explain.matchEntire(text)?.groupValues?.get(1)
        return target?.isNotEmpty() == true || text in setOf("它是什么", "它怎么用", "它有什么用")
    }

    /** 模糊的“这是什么”没有设备命中时，保留已锁定天体的介绍。 */
    fun answerId(body: String, hit: String?, locked: Boolean): String? {
        if (!matches(body)) return null
        if (hit != null) return hit
        // 眼前没有设备时，方位问句和指代已锁定天体的短问仍可交回天文卡片。
        val text = CompanionCommand.normalize(body)
        if (SkyQuestion.parse(text) != null || locked && text.replaceFirst(prefix, "").substringBefore("是") in vague) return null
        return "lookcloser"
    }
}
