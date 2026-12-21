package com.spacetraveler.companion

/** Match a whole named topic, never a substring of a generated planet name or a flight question. */
data class AstronomyCard(val names: List<String>, val kind: String, val body: String, val url: String, val domestic: String, val keyword: String,
    val localCredit: String? = null,
) {
    companion object {
        private val prefix = Regex("^(?:请问|请)?(?:帮我|给我)?(?:介绍一下|介绍|讲讲|说说|什么是|查看|打开|生成一张|生成|查询|查一下|告诉我|我想了解一下|我想了解|我想看看|看看)?")
        private val suffix = Regex("(?:是什么样的|是什么|是怎样的|有哪些特点|的介绍|的?(?:天文)?(?:知识卡片?|资料卡片?|资料)|的知识)?(?:吧|呢|呀|吗)?$")

        private val attribute = Regex(
            "(?:的?(?:亮度|视星等|温度|直径|质量|半径|公转周期|距离)(?:是?多少)?|" +
                "(?:距离|距|离)(?:地球|我们|太阳)(?:有?多远|多少光年)|有?多远|有多亮|是几等星|" +
                "(?:属于|位于|是|在)(?:哪个|什么)星座)$"
        )

        fun subject(query: String, locked: String?): String? {
            val topic = query.removePrefix("我想知道").replaceFirst(prefix, "").replaceFirst(suffix, "")
            val name = topic.replaceFirst(attribute, "").ifBlank { topic }
            return when (name) {
                "这", "它", "这个天体", "这颗星球", "当前天体", "锁定目标", "当前目标", "这颗行星" -> locked ?: return null
                else -> name
            }
        }

        fun find(cards: List<AstronomyCard>, query: String, locked: String?): AstronomyCard? {
            val topic = subject(query, locked) ?: return null
            return cards.firstOrNull { topic in it.names }
        }
    }
}
