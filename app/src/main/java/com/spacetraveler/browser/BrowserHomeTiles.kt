package com.spacetraveler.browser

/**
 * 首页一个标签 / 快捷卡片的**去向**。
 *
 * 首页第 1 位固定是 [Streaming]（内置页）；其余都是普通网址。
 */
sealed interface BrowserTileTarget {

    /** 打开 APK 内置的「流媒体播放」页（本机视频 + SMB + WebDAV）。 */
    data object Streaming : BrowserTileTarget

    /** 打开一个普通网址。 */
    data class Web(val url: String) : BrowserTileTarget
}

/**
 * 浏览器首页的一个标签。
 *
 * @param id 稳定标识（`streaming` 被固定位占用，用户标签不许用它）
 * @param label 显示名
 * @param target 点开去哪
 */
data class BrowserTile(
    val id: String,
    val label: String,
    val target: BrowserTileTarget,
)

/**
 * 首页标签行的**规则**：第 1 位永远是「流媒体播放」，不可删除、不可替换、不可移位。
 *
 * ## 为什么把这条规则写成纯函数
 *
 * 用户的原话是「第一个标签为"流媒体播放"，此标签始终在第一位，不允许被替换」。
 * 这类"不许被破坏"的约束如果只写在界面里，下一个改动界面的人很容易把
 * `tiles.first()` 换成 `tiles.last()`，或者让"删除"按钮能删到它。
 * 所以规则落在 [normalize] 里，界面只负责按顺序画，测试直接断言顺序与内容。
 *
 * ## 规则的具体含义
 *
 * | 操作 | 结果 |
 * | --- | --- |
 * | 任何输入 | 输出第 1 项必为 [STREAMING_TILE] |
 * | 用户标签里混进了 `id = streaming` | 丢弃它（不允许顶替固定位） |
 * | 用户标签里有重复 id | 只留第一次出现的那项 |
 * | 想删除 / 替换固定位 | [without] / [replacing] 直接返回原列表，不做改动 |
 *
 * 全部函数都**不修改入参**，返回新列表 —— 便于单测，也便于界面按引用比较重组。
 */
object BrowserHomeTiles {

    /** 固定第 1 位的 id。用户标签不能占用它。 */
    const val STREAMING_ID: String = "streaming"

    /** 固定第 1 位的显示名（用户指定，不可改）。 */
    const val STREAMING_LABEL: String = "流媒体播放"

    /** 固定第 1 位本身。 */
    val STREAMING_TILE: BrowserTile =
        BrowserTile(
            id = STREAMING_ID,
            label = STREAMING_LABEL,
            target = BrowserTileTarget.Streaming,
        )

    /**
     * 首次打开的默认标签行（固定位之后是几条常用站点的空占位）。
     *
     * 为什么不预置真实站点：模拟器与离线环境都连不上外网，预置一堆打不开的书签
     * 会让"浏览器坏了"和"没网"混成同一个现象。用户第一次点 `+` 自己加即可。
     */
    val DEFAULT_USER_TILES: List<BrowserTile> = emptyList()

    /**
     * 把任意一批用户标签规整成**可显示的顺序**：固定位在最前，其余按原顺序。
     *
     * @param userTiles 用户加的标签（可以是任意顺序、可能含固定位 id）
     * @return 第 1 项必为 [STREAMING_TILE] 的新列表
     */
    fun normalize(userTiles: List<BrowserTile>): List<BrowserTile> {
        val seen = HashSet<String>()
        seen.add(STREAMING_ID)
        val rest =
            userTiles.filter { tile ->
                tile.id != STREAMING_ID && seen.add(tile.id)
            }
        return listOf(STREAMING_TILE) + rest
    }

    /**
     * 在末尾追加一个用户标签。
     *
     * @return 规整后的新列表；`tile.id` 与固定位冲突或已存在时返回规整后的原列表
     */
    fun withAdded(userTiles: List<BrowserTile>, tile: BrowserTile): List<BrowserTile> {
        val current = normalize(userTiles)
        if (tile.id == STREAMING_ID) return current
        if (current.any { it.id == tile.id }) return current
        return current + tile
    }

    /**
     * 删除一个用户标签。
     *
     * 固定位**删不掉**：传入 [STREAMING_ID] 时原样返回（界面不应提供这个按钮，
     * 这里兜住"从别处调过来"的情况）。
     */
    fun without(userTiles: List<BrowserTile>, id: String): List<BrowserTile> {
        val current = normalize(userTiles)
        if (id == STREAMING_ID) return current
        return current.filterNot { it.id == id }
    }

    /**
     * 替换某个位置的标签内容（保留位置）。
     *
     * 固定位**换不掉**：传入 [STREAMING_ID] 时原样返回。
     */
    fun replacing(
        userTiles: List<BrowserTile>,
        id: String,
        replacement: BrowserTile,
    ): List<BrowserTile> {
        val current = normalize(userTiles)
        if (id == STREAMING_ID || replacement.id == STREAMING_ID) return current
        return current.map { if (it.id == id) replacement else it }
    }

    /** 这一项是不是固定位（界面据此隐藏"删除 / 编辑"入口）。 */
    fun isFixed(tile: BrowserTile): Boolean = tile.id == STREAMING_ID
}
