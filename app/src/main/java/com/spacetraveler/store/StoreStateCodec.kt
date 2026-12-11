package com.spacetraveler.store

/**
 * 商城持有状态的落盘编解码（纯函数，`store.txt`）。
 *
 * ## 格式（版本化、按行）
 *
 * ```text
 * v1
 * owned=turntable_piano:1,star_nectar:3
 * equipped=turntable:turntable_piano
 * ```
 *
 * 选按行而不是 JSON：这份状态只有两张小表，按行更好读、更好手改，
 * 也不需要为了两个 map 引入解析器。
 *
 * ## 容错口径
 *
 * - 版本不是 [VERSION] ⇒ 返回 `null`，调用方按"空存档"处理（不猜旧格式）；
 * - 单条 `id:数量` 坏掉只丢那一条，不拖垮整份状态；
 * - 数量非数字 / 为负 ⇒ 丢那一条（[StoreState.restore] 还会再夹一次范围）；
 * - 未知 id 不在这里判，交给 [StoreState.restore]（目录才是权威）。
 */
object StoreStateCodec {

    /** 当前格式版本；改格式时 +1，并且旧版本一律丢弃。 */
    const val VERSION: String = "v1"

    /** 一份可落盘的商城快照。 */
    data class Snapshot(
        val owned: Map<String, Int>,
        val equipped: Map<String, String>,
    )

    /** 序列化。 */
    fun encode(owned: Map<String, Int>, equipped: Map<String, String>): String =
        buildString {
            append(VERSION)
            append('\n')
            if (owned.isNotEmpty()) {
                append("owned=")
                append(
                    owned.entries.joinToString(",") { (id, count) -> "$id:$count" },
                )
                append('\n')
            }
            if (equipped.isNotEmpty()) {
                append("equipped=")
                append(equipped.entries.joinToString(",") { (group, id) -> "$group:$id" })
                append('\n')
            }
        }

    /**
     * 解析。
     *
     * @return 快照；版本不认识 / 整串为空返回 `null`
     */
    fun decode(text: String): Snapshot? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return null
        if (lines.first() != VERSION) return null
        val owned = LinkedHashMap<String, Int>()
        val equipped = LinkedHashMap<String, String>()
        lines.drop(1).forEach { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) return@forEach
            val key = line.substring(0, separator)
            val value = line.substring(separator + 1)
            when (key) {
                "owned" -> parseOwned(value, owned)
                "equipped" -> parseEquipped(value, equipped)
            }
        }
        return Snapshot(owned = owned, equipped = equipped)
    }

    /** `id:count,id:count`。 */
    private fun parseOwned(value: String, into: MutableMap<String, Int>) {
        value.split(',').forEach { entry ->
            val separator = entry.lastIndexOf(':')
            if (separator <= 0) return@forEach
            val id = entry.substring(0, separator).trim()
            val count = entry.substring(separator + 1).trim().toIntOrNull() ?: return@forEach
            if (id.isEmpty() || count <= 0) return@forEach
            into[id] = count
        }
    }

    /** `group:id,group:id`。 */
    private fun parseEquipped(value: String, into: MutableMap<String, String>) {
        value.split(',').forEach { entry ->
            val separator = entry.lastIndexOf(':')
            if (separator <= 0) return@forEach
            val group = entry.substring(0, separator).trim()
            val id = entry.substring(separator + 1).trim()
            if (group.isEmpty() || id.isEmpty()) return@forEach
            into[group] = id
        }
    }
}
