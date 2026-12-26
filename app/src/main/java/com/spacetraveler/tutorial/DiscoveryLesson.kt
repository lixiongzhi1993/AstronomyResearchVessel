package com.spacetraveler.tutorial

/** 稳定的存档键不依赖中文标题或枚举顺序。一个触发点可包含多句可独立重听的演示。 */
internal enum class DiscoveryLesson(val id: String, val title: String, vararg val clips: String) {
    HUD("hud.gesture", "剑指控制四屏", "hudopen", "hudclose"),
    LOCATION("hud.location", "位置与航线", "location"),
    CELESTIAL("hud.celestial", "天体与轨道", "celestial"),
    FLIGHT("hud.flight", "载具状态", "flight"),
    INVENTORY("hud.inventory", "物品栏", "inventory"),
    TABLET("tablet.home", "平板电脑", "tablet"),
    WINDOW("tablet.window", "新建舷窗", "newwindow", "sky"),
    CHART_PLACEMENT("chart.placement", "放置星图", "placechart"),
    CHART("chart.use", "沉浸式星图", "chart", "waypoint"),
    PLANETS("chart.planets", "行星与卫星", "chartplanet"),
    GEAR_PLACEMENT("cockpit.placement", "放置驾驶组件", "gear"),
    COCKPIT("cockpit.use", "驾驶组件", "throttle", "stick", "console"),
    PLAYER("record.player", "天体唱片机", "record", "orbit", "bell", "stow"),
}

internal data class TutorialPage(
    val id: String,
    val title: String,
    val clips: List<String>,
    val answer: String? = null,
    val index: Int = 0,
) {
    val key get() = clips[index]
    val requested get() = answer != null
    val fromGuide get() = requested && index == 0
}

/** 操作问法先直接回答，再提供按句跳过的相关示范。首用标记仍只由自动触发写入。 */
internal fun followUpClips(id: String, roomScanned: Boolean): List<String> = when (id) {
    "findinventory" -> listOf("gettablet")
    "howsettingsitemx" -> listOf("getchart", "placechart")
    "chartuse" -> listOf("waypoint")
    "getchart" -> listOf("chart")
    "disclink" -> listOf("record", "orbit", "bell", "stow")
    "showanchor" -> listOf("anchor", "sight")
    "shipanchor" -> listOf("showanchor")
    "scan" -> listOf(if (roomScanned) "scan" else "empty")
    else -> emptyList()
}

/** 出舱再回舱会重建编辑器。只在真正进入一次游戏时更换集合。 */
internal object TutorialRun {
    var seen: MutableSet<String> = mutableSetOf()
        private set

    fun begin() { seen = mutableSetOf() }
}

/**
 * 触发、显示、存档分开。等待上一个讲解结束的项目尚未被玩家看到，退出时不会误记。
 * 主动询问不受首用过滤，原先的自动课留在队首，回答完毕后从被打断的那一句继续。
 */
internal class TutorialSchedule(
    private val repeatOnLaunch: Boolean,
    private val saved: Set<String>,
    private val seen: MutableSet<String>,
    private val remember: (String) -> Unit,
) {
    private val waiting = ArrayDeque<TutorialPage>()
    var current: TutorialPage? = null
        private set

    fun discover(lesson: DiscoveryLesson) {
        if (lesson.id in seen || !repeatOnLaunch && lesson.id in saved ||
            current?.id == lesson.id || waiting.any { it.id == lesson.id }) return
        val page = TutorialPage(lesson.id, lesson.title, lesson.clips.toList())
        val active = current
        // 玩家需要立即知道如何恢复四屏或放下预览。让主动提问先讲完，再讲限时操作。
        val immediate = lesson == DiscoveryLesson.HUD || lesson == DiscoveryLesson.CHART_PLACEMENT ||
            lesson == DiscoveryLesson.GEAR_PLACEMENT
        when {
            active == null -> current = page
            !immediate -> waiting.addLast(page)
            active.requested -> waiting.addFirst(page)
            else -> {
                waiting.addFirst(active)
                current = page
            }
        }
    }

    fun ask(id: String, title: String, answer: String, roomScanned: Boolean = false) {
        current?.takeUnless { it.requested }?.let { waiting.addFirst(it) }
        current = TutorialPage("ask.$id", title, listOf(id) + followUpClips(id, roomScanned), answer)
    }

    fun presented(page: TutorialPage) {
        if (page === current && !page.requested && seen.add(page.id) && page.id !in saved) remember(page.id)
    }

    fun next() {
        val page = current ?: return
        if (page.index + 1 == page.clips.size) skip()
        else current = page.copy(index = page.index + 1)
    }

    fun skip() { current = waiting.removeFirstOrNull() }

    /** 布置完成或取消后不再教玩家放下已经离手的设备。 */
    fun endPlacement(lesson: DiscoveryLesson) {
        waiting.removeAll { it.id == lesson.id }
        if (current?.id == lesson.id) skip()
    }
}
