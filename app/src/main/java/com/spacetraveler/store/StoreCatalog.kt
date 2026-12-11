package com.spacetraveler.store

/**
 * 商城商品的**两大类**（需求 2026-12-11 第 1 条）。
 *
 * 两类的规则完全不同，所以用类型区分而不是一个 `isConsumable` 布尔：
 * - [COLLECTIBLE]：**一次性购买**，买完获得这项功能（取出 / 收起），同一皮肤组只能装一件；
 * - [CONSUMABLE]：**可叠加**，最多 99 件，用一次扣一件。
 *
 * 加新类别（例如"订阅"）时只加枚举 + 在 [StoreState] 里补一条规则，
 * 界面按 [StoreItemKind] 分组，不认识的新类别不会伪装成上面两类。
 */
enum class StoreItemKind {

    /** 珍藏品：一件天体唱片机皮肤、一只宠物这类"买断即拥有"的东西。 */
    COLLECTIBLE,

    /** 消耗品：天体收藏卡、天星花蜜这类"用一个少一个"的东西。 */
    CONSUMABLE,
}

/**
 * 商品取出 / 使用时要交给宿主做的事。
 *
 * ## 为什么不是字符串
 *
 * 宿主按它挑效果（召唤哪台机器、生成哪朵花）；字符串写错只会在运行时静默失败。
 * 枚举把"商城能卖什么"与"世界能生成什么"的对应关系收在一处，编译期就能发现漏接。
 *
 * [NONE] 只用于"还没接线的商品"：它仍然能买卖，但取出时会得到一行明确提示，
 * 而不是让玩家点了没反应。
 */
enum class StoreItemEffect {

    /** 还没接线（宿主尚未实现对应的世界动作）。 */
    NONE,

    /** 召唤 / 收起「天体唱片机-钢琴」。 */
    TURNTABLE_PIANO,

    /** 召唤 / 收起「天体唱片机-琵琶」。 */
    TURNTABLE_PIPA,

    /** 召唤 / 收起「智能宠物-飞轮蜂鸟」。 */
    PET_HUMMINGBIRD,

    /** 打开天体收藏卡的系统显示屏（选一颗天体收进「天体唱片」）。 */
    CELESTIAL_CARD,

    /** 生成 / 销毁「天星花蜜」花盆（鸟的采食点）。 */
    STAR_NECTAR,
}

/**
 * 一件商品的定义（**静态目录**，不是玩家的持有状态）。
 *
 * ## 价格为什么放在这里
 *
 * 需求第 2、3 条：本轮所有商品售价为 0。把价格放进目录而不是界面，
 * 以后接真实货币只改目录一处；界面只负责把 0 读成"免费"、把 > 0 读成数字。
 *
 * @param id 稳定键（落盘用；**永不改名**，改名等于把玩家已买的东西弄丢）
 * @param kind 两大类之一
 * @param displayName 中文固定名（日志 / 无资源兜底；界面优先用 `store/ui` 的本地化文案）
 * @param price 售价（信用点）；当前全为 0
 * @param maxOwned 同时最多拥有几件（珍藏品 1，消耗品 99）
 * @param skinGroup 皮肤组键；`null` = 没有皮肤（组键默认用 [id]）
 * @param effect 取出 / 使用时的世界动作
 */
data class StoreItem(
    val id: String,
    val kind: StoreItemKind,
    val displayName: String,
    val price: Int,
    val maxOwned: Int,
    val skinGroup: String? = null,
    val effect: StoreItemEffect = StoreItemEffect.NONE,
) {

    /** 同一件商品"装进房间"时的分组键：有皮肤按皮肤组，没皮肤按自己。 */
    val equipGroup: String get() = skinGroup ?: id

    /** 是否是珍藏品。 */
    val isCollectible: Boolean get() = kind == StoreItemKind.COLLECTIBLE

    /** 是否是消耗品。 */
    val isConsumable: Boolean get() = kind == StoreItemKind.CONSUMABLE
}

/**
 * 商城目录（**唯一一份**商品清单）。
 *
 * ## 当前商品（需求 2026-12-11 第 2、3、6 条）
 *
 * | id | 名称 | 类别 | 皮肤组 |
 * | --- | --- | --- | --- |
 * | `turntable_piano` | 天体唱片机-钢琴 | 珍藏品 | `turntable` |
 * | `turntable_pipa` | 天体唱片机-琵琶 | 珍藏品 | `turntable` |
 * | `pet_hummingbird` | 智能宠物-飞轮蜂鸟 | 珍藏品 | 无 |
 * | `celestial_card` | 天体收藏卡 | 消耗品 | 无 |
 * | `star_nectar` | 天星花蜜 | 消耗品 | 无 |
 *
 * ## 不变式（[StoreState] 依赖它们）
 *
 * 1. 珍藏品 `maxOwned = 1`；消耗品 `maxOwned = 99`；
 * 2. 同一 `skinGroup` 下至少有两件商品（否则"替换皮肤"这条规则永远走不到）；
 * 3. id 唯一。
 *
 * 启动时 [validate] 会断言这三条：目录写错时越早炸越好，不能让"买了两份珍藏品"
 * 这种脏状态先落盘再发现。
 */
object StoreCatalog {

    /** 珍藏品同时最多拥有 1 件（需求第 4 条）。 */
    const val COLLECTIBLE_MAX_OWNED: Int = 1

    /** 消耗品同时最多拥有 99 件（需求第 5 条）。 */
    const val CONSUMABLE_MAX_OWNED: Int = 99

    /** 天体唱片机的皮肤组键（钢琴 / 琵琶互相替换，需求第 6 条）。 */
    const val TURNTABLE_SKIN_GROUP: String = "turntable"

    /** 天体唱片机-钢琴。 */
    const val TURNTABLE_PIANO_ID: String = "turntable_piano"

    /** 天体唱片机-琵琶。 */
    const val TURNTABLE_PIPA_ID: String = "turntable_pipa"

    /** 智能宠物-飞轮蜂鸟。 */
    const val PET_HUMMINGBIRD_ID: String = "pet_hummingbird"

    /** 天体收藏卡（消耗品）。 */
    const val CELESTIAL_CARD_ID: String = "celestial_card"

    /** 天星花蜜（消耗品）。 */
    const val STAR_NECTAR_ID: String = "star_nectar"

    /**
     * 全部商品（**界面顺序 = 这里的书写顺序**：珍藏品在前、消耗品在后）。
     *
     * 需求要求"珍藏品 / 消耗品"两个分区，界面按 [StoreItem.kind] 过滤，
     * 所以这里只需要保持同类内部的顺序，不必自己分组。
     */
    val ITEMS: List<StoreItem> =
        listOf(
            StoreItem(
                id = TURNTABLE_PIANO_ID,
                kind = StoreItemKind.COLLECTIBLE,
                displayName = "天体唱片机-钢琴",
                price = 0,
                maxOwned = COLLECTIBLE_MAX_OWNED,
                skinGroup = TURNTABLE_SKIN_GROUP,
                effect = StoreItemEffect.TURNTABLE_PIANO,
            ),
            StoreItem(
                id = TURNTABLE_PIPA_ID,
                kind = StoreItemKind.COLLECTIBLE,
                displayName = "天体唱片机-琵琶",
                price = 0,
                maxOwned = COLLECTIBLE_MAX_OWNED,
                skinGroup = TURNTABLE_SKIN_GROUP,
                effect = StoreItemEffect.TURNTABLE_PIPA,
            ),
            StoreItem(
                id = PET_HUMMINGBIRD_ID,
                kind = StoreItemKind.COLLECTIBLE,
                displayName = "智能宠物-飞轮蜂鸟",
                price = 0,
                maxOwned = COLLECTIBLE_MAX_OWNED,
                effect = StoreItemEffect.PET_HUMMINGBIRD,
            ),
            StoreItem(
                id = CELESTIAL_CARD_ID,
                kind = StoreItemKind.CONSUMABLE,
                displayName = "天体收藏卡",
                price = 0,
                maxOwned = CONSUMABLE_MAX_OWNED,
                effect = StoreItemEffect.CELESTIAL_CARD,
            ),
            StoreItem(
                id = STAR_NECTAR_ID,
                kind = StoreItemKind.CONSUMABLE,
                displayName = "天星花蜜",
                price = 0,
                maxOwned = CONSUMABLE_MAX_OWNED,
                effect = StoreItemEffect.STAR_NECTAR,
            ),
        )

    /** 按 id 查商品；不认识的 id 返回 `null`（落盘数据里可能有旧商品）。 */
    fun item(id: String): StoreItem? = ITEMS.firstOrNull { it.id == id }

    /** 某一类商品（界面分区用）。 */
    fun itemsOf(kind: StoreItemKind): List<StoreItem> = ITEMS.filter { it.kind == kind }

    /**
     * 目录自检（启动时调一次）。
     *
     * @throws IllegalStateException 目录违反类注释里的三条不变式
     */
    fun validate() {
        val ids = HashSet<String>()
        ITEMS.forEach { item ->
            check(ids.add(item.id)) { "商城目录 id 重复：${item.id}" }
            check(item.price >= 0) { "商城商品售价不能为负：${item.id}=${item.price}" }
            when (item.kind) {
                StoreItemKind.COLLECTIBLE ->
                    check(item.maxOwned == COLLECTIBLE_MAX_OWNED) {
                        "珍藏品必须最多 1 件：${item.id}=${item.maxOwned}"
                    }
                StoreItemKind.CONSUMABLE ->
                    check(item.maxOwned == CONSUMABLE_MAX_OWNED) {
                        "消耗品必须最多 $CONSUMABLE_MAX_OWNED 件：${item.id}=${item.maxOwned}"
                    }
            }
        }
        val groups = ITEMS.mapNotNull { it.skinGroup }.distinct()
        groups.forEach { group ->
            val members = ITEMS.count { it.skinGroup == group }
            check(members >= 2) { "皮肤组「$group」只有 $members 件商品，无法替换" }
        }
    }
}
