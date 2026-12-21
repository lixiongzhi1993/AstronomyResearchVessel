package com.spacetraveler.starmap

import android.content.Context
import android.util.Log

/**
 * **星图书签与最近访问的持久化**：写进 `SharedPreferences`（缺口 #20）。
 *
 * ## 为什么两个列表要落盘
 *
 * 玩家在星图里找目标平均要翻十几屏。收藏一个星系团、或记住"上次去过哪个星系"，
 * 如果重启就没了，那这个功能只在一次会话里成立 —— 而跃迁本身是跨会话的长流程。
 *
 * ## 为什么书签与历史共用一份偏好、但各占一个键
 *
 * 同一份偏好文件 = 清书签不会连带清历史（一个 `clear()` 只删自己那个键）；
 * 各自的容量与排序规则不同（见 [StarMapTargetList]），所以不合并成一条记录。
 *
 * ## 写失败 / 读失败怎么办
 *
 * - 读失败 / 版本不符 / 任一条 id 非法：返回 `null`，调用方回空列表。**不抛异常**。
 * - 写失败：只记一行警告。书签是"下次启动的便利"，不是运行时依赖。
 */
class StarMapNavStore(context: Context) {

    private val preferences =
        runCatching {
            context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        }.onFailure { Log.w(TAG, "STARMAP-NAV: 打开偏好失败 -> ${it.message}") }
            .getOrNull()

    /**
     * 读书签；没有记录 / 记录不可信时返回 `null`。
     *
     * @return 书签列表；`null` = 没有存档或存档无效
     */
    fun readWaypoints(): StarMapTargetList =
        read("waypoints", StarMapTargetList.BOOKMARK_CAPACITY)
            ?: StarMapTargetList.empty(StarMapTargetList.BOOKMARK_CAPACITY)

    fun writeWaypoints(value: StarMapTargetList): Boolean =
        write("waypoints", value, StarMapTargetList.BOOKMARK_CAPACITY)

    fun readBookmarks(): StarMapTargetList? = read(KEY_BOOKMARKS, StarMapTargetList.BOOKMARK_CAPACITY)

    /**
     * 读书签；没有 / 无效时给空列表（界面直接用这个，不必判空）。
     */
    fun bookmarks(): StarMapTargetList =
        readBookmarks() ?: StarMapTargetList.empty(StarMapTargetList.BOOKMARK_CAPACITY)

    /**
     * 覆盖写书签。
     *
     * @param bookmarks 新的书签列表
     * @return 是否真的写下去了
     */
    fun writeBookmarks(bookmarks: StarMapTargetList): Boolean =
        write(KEY_BOOKMARKS, bookmarks, StarMapTargetList.BOOKMARK_CAPACITY)

    /**
     * 读最近访问；没有记录 / 记录不可信时返回 `null`。
     */
    fun readHistory(): StarMapTargetList? = read(KEY_HISTORY, StarMapTargetList.HISTORY_CAPACITY)

    /**
     * 读最近访问；没有 / 无效时给空列表。
     */
    fun history(): StarMapTargetList =
        readHistory() ?: StarMapTargetList.empty(StarMapTargetList.HISTORY_CAPACITY)

    /**
     * 覆盖写最近访问。
     *
     * @param history 新的历史列表
     * @return 是否真的写下去了
     */
    fun writeHistory(history: StarMapTargetList): Boolean =
        write(KEY_HISTORY, history, StarMapTargetList.HISTORY_CAPACITY)

    /** 清掉书签（只删自己那个键）。 */
    fun clearBookmarks() = clear(KEY_BOOKMARKS, "书签")

    /** 清掉最近访问（只删自己那个键）。 */
    fun clearHistory() = clear(KEY_HISTORY, "最近访问")

    private fun read(key: String, capacity: Int): StarMapTargetList? {
        val prefs = preferences ?: return null
        val text =
            runCatching { prefs.getString(key, null) }
                .onFailure { Log.w(TAG, "STARMAP-NAV: 读取 $key 失败 -> ${it.message}") }
                .getOrNull()
        if (text.isNullOrBlank()) return null
        val list = StarMapTargetList.decode(text, capacity)
        if (list == null) {
            // 明确说"存档无效"而不是静默回空：玩家报"书签没了"时要能指到这一行
            Log.w(TAG, "STARMAP-NAV: $key 存档无效（长度=${text.length}），回空列表")
            return null
        }
        Log.i(TAG, "STARMAP-NAV: 读到 $key ${list.size} 条")
        return list
    }

    private fun write(key: String, list: StarMapTargetList, capacity: Int): Boolean {
        val prefs = preferences ?: return false
        if (list.capacity != capacity) {
            // 容量是这份存档的契约：拿一个容量 3 的列表写进容量 32 的槽位，
            // 下次读回来会被 reject（超容量），等于静默丢数据。
            Log.w(
                TAG,
                "STARMAP-NAV: $key 容量不符（列表 ${list.capacity} / 槽位 $capacity），拒绝写入",
            )
            return false
        }
        return runCatching {
            // `commit()`：书签是稀疏动作（玩家点一下），而"点完就退出"很常见。
            prefs.edit().putString(key, list.encode()).commit()
        }.onFailure { Log.w(TAG, "STARMAP-NAV: 写入 $key 失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    private fun clear(key: String, label: String) {
        val prefs = preferences ?: return
        runCatching { prefs.edit().remove(key).commit() }
            .onFailure { Log.w(TAG, "STARMAP-NAV: 清除$label 失败 -> ${it.message}") }
        Log.i(TAG, "STARMAP-NAV: 已清除$label")
    }

    private companion object {
        /** 与飞行存档 / 航线草稿 / 舷窗布置分开：清一个不应连带清另一个。 */
        const val PREFERENCES_NAME = "starmap_nav"

        /** 书签键。 */
        const val KEY_BOOKMARKS = "nav.bookmarks"

        /** 最近访问键。 */
        const val KEY_HISTORY = "nav.history"

        const val TAG = "SpaceTraveler"
    }
}
