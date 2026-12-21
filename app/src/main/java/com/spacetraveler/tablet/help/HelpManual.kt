package com.spacetraveler.tablet.help

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject

/** 来自内置 HTML 中的一个操作标签。id 与浏览器中的锚点相同。 */
internal data class HelpPage(
    val id: String,
    val chapter: String,
    val topic: String,
    val title: String,
    val heading: String,
    val action: String,
    val gestures: List<String>,
    val diagram: String,
    val caption: String,
    val steps: List<String>,
    val tip: String,
    val links: List<String>,
) {
    val label: String get() = if (action.isEmpty()) title else "$title · $action"
}

/** 速查表中的一行按同一物件的不同抓握部位分列。 */
internal data class HelpShortcut(val component: String, val targets: List<Pair<String, String>>)

/** 由 tools/tablet/export_help.cjs 从网页导出，平板打开时只解码所需插图。 */
internal class HelpManual(assets: AssetManager) {
    private val data = assets.open("help/manual.json").bufferedReader().use { JSONObject(it.readText()) }
    val pages = data.getJSONArray("pages").mapItems { i ->
        val page = getJSONObject(i)
        HelpPage(
            id = page.getString("id"),
            chapter = page.getString("chapter"),
            topic = page.getString("topic"),
            title = page.getString("title"),
            heading = page.getString("heading"),
            action = page.getString("action"),
            gestures = page.getString("gesture").split(" ").filter { it.isNotBlank() },
            diagram = page.getString("diagram"),
            caption = page.getString("caption"),
            steps = page.getJSONArray("steps").mapItems { getString(it) },
            tip = page.getString("tip"),
            links = page.getJSONArray("links").mapItems { getString(it) },
        )
    }
    val byId = pages.associateBy { it.id }
    val chapters = pages.distinctBy { it.chapter }
    val topics = pages.distinctBy { it.topic }.groupBy { it.chapter }
    val actions = pages.groupBy { it.topic }
    val shortcuts = data.getJSONArray("quick").mapItems { i ->
        val row = getJSONArray(i)
        HelpShortcut(
            row.getString(0),
            (1 until row.length()).map { j ->
                val link = row.getJSONArray(j)
                link.getString(0) to link.getString(1)
            },
        )
    }

    /** 仅五种基础手势有适用范围标记。 */
    fun scope(topic: String): String? = data.getJSONObject("poses").optJSONArray(topic)?.getString(1)
}

private inline fun <T> JSONArray.mapItems(read: JSONArray.(Int) -> T): List<T> =
    List(length()) { read(it) }

