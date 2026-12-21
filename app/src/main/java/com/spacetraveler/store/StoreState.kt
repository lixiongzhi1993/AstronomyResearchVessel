package com.spacetraveler.store

/**
 * 玩家的商城持有状态：**买了什么、装了什么**（唯一写者）。
 *
 * ## 为什么是纯 Kotlin
 *
 * 购买上限（珍藏 1 / 消耗 99）、"同组皮肤只能装一件"、"用一张扣一张"都是**规则**，
 * 必须能在 JVM 里断言。这里不 import 任何 Android / SDK 类型，
 * 落盘放在 `StoreRepository`，界面只读 [version] 与快照。
 *
 * ## 单一写者
 *
 * 本类是该状态的唯一写者（[purchase] / [takeOut] / [putAway] / [useConsumable] / [restore]）。
 * 宿主与界面都只读；两份状态一定会出现"商城显示已买、世界里没有"这类漂移。
 *
 * ## 快照与通知
 *
 * 领域层不持有 Compose 状态（`androidx.compose.*` 不进领域层）。装配层订阅 [addListener]，
 * 在回调里把 [version] 灌进 `mutableStateOf` 触发重组。
 *
 * ## 不变式
 *
 * 1. `owned[id]` 的取值恒在 `1..maxOwned`；不存在 `0`（不拥有就不该有键）；
 * 2. 每个皮肤组**至多**一件在装（`equipped` 是 `组 → 商品 id` 的单值映射）；
 * 3. 在装的商品一定被拥有，且在装的分组与商品的 [StoreItem.equipGroup] 一致；
 * 4. 目录里不存在的 id 一律丢弃（[restore] 的容错口径）。
 */
class StoreState(private val items: List<StoreItem> = StoreCatalog.ITEMS) {

    private val byId: Map<String, StoreItem> = items.associateBy { it.id }

    /** 商品 id → 持有数量（只记 > 0 的）。 */
    private val ownedCounts = LinkedHashMap<String, Int>()

    /** 皮肤组 / 商品键 → 正在装的商品 id。 */
    private val equippedByGroup = LinkedHashMap<String, String>()

    private val listeners = ArrayList<() -> Unit>()

    /** 每次内容变化 +1；装配层用它触发重组。 */
    var version: Long = 0L
        private set

    /** 订阅变更（装配层持有；生命周期与宿主一致，不需要反订阅）。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    /** 按 id 查目录项；不认识返回 `null`。 */
    fun item(id: String): StoreItem? = byId[id]

    /** 持有数量；不拥有返回 0。 */
    fun ownedCount(id: String): Int = ownedCounts[id] ?: 0

    /** 是否已拥有（数量 ≥ 1）。 */
    fun owns(id: String): Boolean = ownedCount(id) > 0

    /** 某个皮肤组 / 商品键当前装着哪一件；没有返回 `null`。 */
    fun equippedIn(group: String): String? = equippedByGroup[group]

    /** 这件商品是否正在装。 */
    fun isEquipped(id: String): Boolean = equippedByGroup.values.any { it == id }

    /**
     * 购买一件商品。
     *
     * 珍藏品只能买 1 次；消耗品每次 +1，到 [StoreItem.maxOwned] 为止
     * （需求第 4、5 条：可以继续购买至 99 个）。
     */
    fun purchase(id: String): PurchaseOutcome {
        val item = byId[id] ?: return PurchaseOutcome.UNKNOWN_ITEM
        val current = ownedCount(id)
        if (current >= item.maxOwned) {
            return if (item.isCollectible) PurchaseOutcome.ALREADY_OWNED else PurchaseOutcome.AT_LIMIT
        }
        ownedCounts[id] = current + 1
        mutate()
        return PurchaseOutcome.BOUGHT
    }

    /**
     * 取出珍藏品（装进房间）。
     *
     * 同一皮肤组已有别的皮肤在装时**替换**它（需求第 6 条），返回被替换的商品 id，
     * 由宿主负责把旧实体换掉 —— 替换必须由世界执行，商城只改状态。
     *
     * 消耗品没有"取出"：花 / 收藏卡是"使用"（[useConsumable]）。
     */
    fun takeOut(id: String): TakeOutOutcome {
        val item = byId[id] ?: return TakeOutOutcome.UnknownItem
        if (!item.isCollectible) return TakeOutOutcome.NotCollectible
        if (!owns(id)) return TakeOutOutcome.NotOwned
        val current = equippedByGroup[item.equipGroup]
        if (current == id) return TakeOutOutcome.AlreadyEquipped(id)
        equippedByGroup[item.equipGroup] = id
        mutate()
        return TakeOutOutcome.TakenOut(replacedId = current)
    }

    /**
     * 收起珍藏品。
     *
     * @return 原本在装返回 `true`；没在装 / 不认识返回 `false`
     */
    fun putAway(id: String): Boolean {
        val item = byId[id] ?: return false
        if (equippedByGroup[item.equipGroup] != id) return false
        equippedByGroup.remove(item.equipGroup)
        mutate()
        return true
    }

    /** 收起某个皮肤组里当前装着的那一件（"收起"按钮按组收起时用）。 */
    fun putAwayGroup(group: String): String? {
        val id = equippedByGroup.remove(group) ?: return null
        mutate()
        return id
    }

    /**
     * 用掉一件消耗品。
     *
     * @return 真的扣掉返回 `true`；没拥有 / 不是消耗品返回 `false`（调用方据此**不**做世界动作）
     */
    fun useConsumable(id: String): Boolean {
        val item = byId[id] ?: return false
        if (!item.isConsumable) return false
        val current = ownedCount(id)
        if (current <= 0) return false
        if (current == 1) ownedCounts.remove(id) else ownedCounts[id] = current - 1
        mutate()
        return true
    }

    /** 持有数量快照（落盘用）。 */
    fun ownedSnapshot(): Map<String, Int> = LinkedHashMap(ownedCounts)

    /** 在装状态快照（落盘用）。 */
    fun equippedSnapshot(): Map<String, String> = LinkedHashMap(equippedByGroup)

    /**
     * 恢复一份快照（启动装载）。
     *
     * 容错口径：目录里没有的 id 丢弃；数量夹到 `1..maxOwned`；
     * 在装项若没拥有 / 商品不见了，也一并丢弃 —— 宁可"已买但没装"，
     * 不要出现"世界里有一台买不起的机器"。
     */
    fun restore(owned: Map<String, Int>, equipped: Map<String, String>) {
        ownedCounts.clear()
        equippedByGroup.clear()
        owned.forEach { (id, rawCount) ->
            val item = byId[id] ?: return@forEach
            val count = rawCount.coerceIn(1, item.maxOwned)
            ownedCounts[id] = count
        }
        equipped.forEach { (group, id) ->
            val item = byId[id] ?: return@forEach
            if (!item.isCollectible) return@forEach
            if (!owns(id)) return@forEach
            if (item.equipGroup != group) return@forEach
            equippedByGroup[group] = id
        }
        mutate()
    }

    private fun mutate() {
        version += 1
        listeners.forEach { it() }
    }

    /** [purchase] 的结果。 */
    enum class PurchaseOutcome {
        /** 买到了（珍藏品从无到有，消耗品 +1）。 */
        BOUGHT,

        /** 珍藏品已经买过（只能买 1 次）。 */
        ALREADY_OWNED,

        /** 消耗品已经到 99 件上限。 */
        AT_LIMIT,

        /** 目录里没有这个 id。 */
        UNKNOWN_ITEM,
    }

    /** [takeOut] 的结果。 */
    sealed interface TakeOutOutcome {

        /**
         * 已取出。
         *
         * @param replacedId 同组被替换掉的旧皮肤 id；`null` = 这一组原本空着
         */
        data class TakenOut(val replacedId: String?) : TakeOutOutcome

        /** 同一件已经在装（重复点"取出"不改任何状态）。 */
        data class AlreadyEquipped(val id: String) : TakeOutOutcome

        /** 还没买。 */
        data object NotOwned : TakeOutOutcome

        /** 消耗品没有"取出"，应走使用。 */
        data object NotCollectible : TakeOutOutcome

        /** 目录里没有这个 id。 */
        data object UnknownItem : TakeOutOutcome
    }
}
