package com.spacetraveler.tablet.ui

internal data class HomePage<T>(val items: List<T>, val index: Int, val last: Int)

/** 安装、卸载和外部包变化后，仍可到达有内容的最后一页。 */
internal fun <T> homePage(tiles: List<T>, columns: Int, requested: Int): HomePage<T> {
    require(columns > 0)
    val capacity = columns * 3
    val last = (tiles.size - 1).coerceAtLeast(0) / capacity
    val index = requested.coerceIn(0, last)
    val from = index * capacity
    return HomePage(tiles.subList(from, minOf(tiles.size, from + capacity)), index, last)
}
