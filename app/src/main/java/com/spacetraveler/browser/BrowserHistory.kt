package com.spacetraveler.browser

/**
 * 浏览器前进 / 后退栈（不可变值对象）。
 *
 * ## 为什么单独一个类
 *
 * "后退到哪一页"是纯字符串栈语义，与平台无关；写成不可变值对象后可以直接 JVM 断言，
 * 也避免界面层用两个 `val` 拼出一个必然会有边界 bug 的状态机。
 *
 * ## 语义（与桌面浏览器一致）
 *
 * - 从中间位置再导航 ⇒ 丢弃"前进"那一段（不是追加到末尾）
 * - 重复导航到当前页 ⇒ 不产生新条目（否则按一次后退会"没反应"）
 * - 条数上限 [MAX_ENTRIES]：超出时丢最旧的一条，避免长会话无限增长
 *
 * @param entries 历史条目（最旧在前）
 * @param index 当前停在第几条（合法范围 `0 until entries.size`）
 */
data class BrowserHistory(
    val entries: List<String> = emptyList(),
    val index: Int = -1,
) {

    /** 当前页；空历史为 `null`。 */
    val current: String?
        get() = entries.getOrNull(index)

    /** 能不能后退。 */
    val canGoBack: Boolean
        get() = index > 0

    /** 能不能前进。 */
    val canGoForward: Boolean
        get() = index >= 0 && index < entries.lastIndex

    /**
     * 打开一个新页面。
     *
     * @return 新历史；`url` 与当前页相同、或为空白时原样返回（不产生"空后退"）
     */
    fun push(url: String): BrowserHistory {
        val target = url.trim()
        if (target.isEmpty()) return this
        if (target == current) return this
        // 丢弃前进段：从中间位置导航后，"前进"那条支路已经不存在了
        val kept = entries.subList(0, (index + 1).coerceIn(0, entries.size))
        val appended = kept + target
        val trimmed =
            if (appended.size > MAX_ENTRIES) appended.subList(appended.size - MAX_ENTRIES, appended.size)
            else appended
        return BrowserHistory(trimmed, trimmed.lastIndex)
    }

    /** 后退一页；不能后退时原样返回。 */
    fun back(): BrowserHistory = if (!canGoBack) this else copy(index = index - 1)

    /** 前进一页；不能前进时原样返回。 */
    fun forward(): BrowserHistory = if (!canGoForward) this else copy(index = index + 1)

    private companion object {
        /** 上限 64 条：够覆盖一次浏览会话，又不会把整段历史留在内存里。 */
        const val MAX_ENTRIES: Int = 64
    }
}
