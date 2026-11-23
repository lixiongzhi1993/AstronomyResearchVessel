package com.spacetraveler.starmap

/**
 * 一份**有序、去重、有容量上限**的星图目标 id 列表（书签 / 最近访问）。
 *
 * ## 为什么不是 `List<String>` 就完事
 *
 * 三条规则都要在**同一处**实现，否则书签与历史会各漂一套：
 * 1. 同一个目标只留一条（重复收藏 = 列表里出现两个一模一样的名字）；
 * 2. 最近一次操作的排在最前（玩家找的是"刚才那个"，不是最早那个）；
 * 3. 超过容量就丢末尾（历史不设上限会无限长，存在偏好里迟早撑爆）。
 *
 * ## id 必须严格校验
 *
 * 存盘的是 `chart:group/<PGC>[/g0[/s<序号>]]`。用一个不存在的层级（如 `/g1`）写进去，
 * 下次启动解析不出来 —— 玩家看到的是"书签自己消失了"，而日志里什么都没有。
 * 所以 [add] 与 [decode] 都过 [StarMapSearch.isValidId]。
 *
 * @param ids 目标 id，**最近操作的在前**
 * @param capacity 容量上限（必须 > 0）
 */
data class StarMapTargetList(
    val ids: List<String>,
    val capacity: Int,
) {

    init {
        require(capacity > 0) { "星图目标列表容量必须为正，收到 $capacity" }
        require(ids.size <= capacity) { "星图目标列表 ${ids.size} 条超过容量 $capacity" }
        require(ids.distinct().size == ids.size) { "星图目标列表不允许重复 id" }
    }

    /** 是否为空（界面据此决定画不画这一区）。 */
    val isEmpty: Boolean get() = ids.isEmpty()

    /** 条数。 */
    val size: Int get() = ids.size

    /** 是否已包含这个 id。 */
    fun contains(id: String): Boolean = ids.contains(id)

    /**
     * 收藏 / 记录一个目标：已有的移到最前，没有的插到最前，超出容量丢末尾。
     *
     * @param id 目标 id；不是合法的星图 id 时**原样返回**（不抛异常：调用方来自界面）
     */
    fun add(id: String): StarMapTargetList {
        if (!StarMapSearch.isValidId(id)) return this
        if (ids.firstOrNull() == id) return this
        val next = ArrayList<String>(minOf(ids.size + 1, capacity))
        next.add(id)
        for (existing in ids) {
            if (existing == id) continue
            if (next.size >= capacity) break
            next.add(existing)
        }
        val result = copy(ids = next)
        return if (result == this) this else result
    }

    /**
     * 移除一个目标。
     *
     * @param id 目标 id
     */
    fun remove(id: String): StarMapTargetList =
        if (!ids.contains(id)) this else copy(ids = ids.filter { it != id })

    /** 清空（保留容量）。 */
    fun clear(): StarMapTargetList = if (ids.isEmpty()) this else copy(ids = emptyList())

    /**
     * 编成一段文本（整份存一个键，避免"写一半被杀进程"留下自相矛盾的存档）。
     *
     * 格式：
     * ```
     * v=1
     * ids=chart:group/1014|chart:group/2000/g0
     * ```
     */
    fun encode(): String = "$VERSION_LINE\n$IDS_PREFIX${ids.joinToString("|")}"

    companion object {

        /** 书签容量：够放几十个常用目标，又不至于让偏好文件变成第二个目标表。 */
        const val BOOKMARK_CAPACITY: Int = 32

        /** 最近访问容量：一屏读完的"最近去过哪"就够，历史越长越没人翻。 */
        const val HISTORY_CAPACITY: Int = 16

        /** 存档版本行。格式一变就必须升版本号，旧版本会被明确拒绝（不是"缺键就用默认值"）。 */
        private const val VERSION_LINE: String = "v=1"

        /** id 列表的行前缀。 */
        private const val IDS_PREFIX: String = "ids="

        /** 一份空列表。 */
        fun empty(capacity: Int): StarMapTargetList = StarMapTargetList(emptyList(), capacity)

        /**
         * 解析存档。
         *
         * 严格：版本不对、行数不对、id 非法、重复、超容量 —— 任一条成立就整份作废。
         * 部分接受会让"一个坏 id"悄悄吃掉整份列表的顺序，而玩家只会觉得"顺序乱了"。
         *
         * @param text 存档文本
         * @param capacity 期望容量
         * @return 解析成功的列表；没有存档 / 不可信时返回 `null`
         */
        fun decode(text: String?, capacity: Int): StarMapTargetList? {
            if (capacity <= 0 || text.isNullOrBlank()) return null
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (lines.size != 2) return null
            if (lines[0] != VERSION_LINE) return null
            if (!lines[1].startsWith(IDS_PREFIX)) return null
            val body = lines[1].removePrefix(IDS_PREFIX).trim()
            if (body.isEmpty()) return empty(capacity)
            val ids = body.split('|').map { it.trim() }
            if (ids.size > capacity) return null
            if (ids.any { !StarMapSearch.isValidId(it) }) return null
            if (ids.distinct().size != ids.size) return null
            return StarMapTargetList(ids, capacity)
        }
    }
}
