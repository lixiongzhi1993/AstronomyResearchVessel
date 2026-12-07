package com.spacetraveler.hud

/**
 * 玩家当前所处的**场景语境**（决定 hud-4 的清单内容）。
 *
 * 用户 2026-12-03 需求："在飞船上（房间驾驶舱内）"与"在天体世界时（飞船外面）"
 * 是两份不同的清单。这里只表达"在哪"，**不承载**任何物品状态。
 */
enum class HudSceneContext {

    /** 舱内（驾驶舱房间）：平板 / 星图 / 驾驶组件 / 望远镜。 */
    SHIP_CABIN,

    /** 天体表面（舱外）：平板 / 行星飞行器。 */
    BODY_SURFACE,
    ;

    /** 日志用的中文短名。 */
    val label: String
        get() = if (this == SHIP_CABIN) "舱内" else "天体表面"
}

/**
 * hud-4 清单里的一件物品。
 *
 * ## 为什么用枚举而不是字符串 id
 *
 * 物品是**有限且互斥**的一组（每件最多存在一个实例），并且每件都要落到一个组合根动作上。
 * 用带 `id` 的枚举，日志、存档与点击分发共用同一个键，不会出现"显示的是星图、
 * 收起的是望远镜"这种字符串拼错的事故。
 *
 * @param id 稳定键（日志 / 调试 / 未来存档用；**不要**拿中文标签当键）
 * @param shipLabel 舱内清单显示名
 * @param surfaceLabel 天体表面清单显示名
 */
enum class HudInventoryItem(
    val id: String,
    val shipLabel: String,
    val surfaceLabel: String,
) {

    /** 平板电脑（不走抛物线放置，直接出现在玩家正前方）。 */
    TABLET("tablet", "平板电脑", "平板电脑"),

    /** 三维星图沙盘（舱内专属）。 */
    STAR_MAP("star_map", "星图", ""),

    /** 驾驶组件三件套：速度推杆 / 飞行摇杆 / 中央仪表台。 */
    COCKPIT_GEAR("cockpit_gear", "驾驶组件", ""),

    /**
     * 天文望远镜（舱内专属，只能贴前墙）。
     */
    TELESCOPE("telescope", "天文望远镜", ""),

    /** 行星飞行器（天体表面专属；本轮只做召唤 / 收起）。 */
    HOVER_VEHICLE("hover_vehicle", "", "行星飞行器");

    /** 本件物品在 [context] 下的显示名；不在清单里返回空串。 */
    fun labelIn(context: HudSceneContext): String =
        if (context == HudSceneContext.SHIP_CABIN) shipLabel else surfaceLabel
}

/**
 * 进 Stage 那一刻**场上真实存在**的已放出物品（hud-4 的初始集合）。
 *
 * ## 契约（审查 R11，2026-12-05）
 *
 * 这份集合必须与各实体层启动时的真实显隐逐项一致：
 *
 * | 物品 | 进舱时真的在场上吗 | 依据 |
 * | --- | --- | --- |
 * | 平板 | 是 | 默认挂眼前（`tabletParked = false`） |
 * | 驾驶组件三件套 | 是 | 座舱资产随舱装配 |
 * | 天文望远镜 | 是 | 贴前墙装配（`ensureTelescope`） |
 * | 星图（沉浸 / 沙盘） | **否** | 2026-12-04 用户要求默认收起；由 `ChartPresentationPolicy` 决定 |
 *
 * "谁建成谁写集合"是这一行的关键：不在这里预先声明星图，就不会出现
 * "hud-4 说已放出、场上没有东西"的假状态。
 *
 * ## 2026-12-06 起没有「传送门」这一行了
 *
 * 用户要求"去掉直立矩形传送门，退化到地面放置的圆形出舱传送盖"，出舱改走圆盖 +
 * 中央 HUD 弹窗（见 `docs/changes/2026-12-06-cabin-gesture-placement-and-egress-modal.md`），
 * 所以矩形的舱内门 / 地表门都退出 hud-4。门只留在调试开关后面（`DEBUG_CABIN_DOOR`）。
 */
object HudInitialDeployment {

    /** 舱内初始已放出集合；顺序无关（上层用 `LinkedHashSet`）。 */
    fun cabin(): Set<HudInventoryItem> =
        setOf(
            HudInventoryItem.TABLET,
            HudInventoryItem.COCKPIT_GEAR,
            HudInventoryItem.TELESCOPE,
        )
}

/**
 * 某个语境下 hud-4 显示的物品清单（顺序即面板行序）。
 *
 * 顺序按用户原话的书写顺序：舱内"平板电脑/星图/驾驶组件/天文望远镜"，
 * 舱外"平板电脑/行星飞行器"。
 *
 * @param context 场景语境
 */
fun hudInventoryItemsOf(context: HudSceneContext): List<HudInventoryItem> =
    HudInventoryItem.entries.filter { it.labelIn(context).isNotEmpty() }

/**
 * hud-4 上的一行：物品 + 当前是否已放出。
 *
 * @param item 物品
 * @param label 显示名（语境相关）
 * @param deployed `true` = 当前已放出（再点一次就是收起）
 */
data class HudInventoryEntry(
    val item: HudInventoryItem,
    val label: String,
    val deployed: Boolean,
)

/**
 * 由语境 + 已放出集合拼清单（纯函数，可单测）。
 *
 * @param context 场景语境
 * @param deployed 当前已放出的物品集合
 * @return 有序清单（长度 = 该语境的物品数）
 */
fun hudInventoryEntriesOf(
    context: HudSceneContext,
    deployed: Set<HudInventoryItem>,
): List<HudInventoryEntry> =
    hudInventoryItemsOf(context).map { item ->
        HudInventoryEntry(item = item, label = item.labelIn(context), deployed = item in deployed)
    }

/**
 * hud-4 的行布局与命中判定（与光栅化共用一份几何）。
 *
 * 一行一个按钮，占 [HudDeckLayout] 的前 5 行（第 6–8 行留给"语境说明"与将来扩展）。
 */
object HudInventoryLayout {

    /** 第一件物品在面板里的行号（0 起）：标题下面直接开始。 */
    const val FIRST_ROW = 0

    /** 一屏最多几件物品。 */
    const val MAX_ROWS = 5

    /**
     * 第 [index] 件物品的按钮矩形（归一化）。
     *
     * @param index 行号（0 起）
     * @return 归一化矩形；越界返回空矩形
     */
    fun rowRect(index: Int): HudPanelRect =
        if (index < 0 || index >= MAX_ROWS) EMPTY else HudDeckLayout.lineRect(FIRST_ROW + index)

    /**
     * 落点命中的物品下标。
     *
     * @param point 面板内归一化落点
     * @param rowCount 本帧实际画出的行数
     * @return 行号；没落在按钮上 → `null`
     */
    fun rowAt(point: HudPanelPoint, rowCount: Int): Int? {
        val limit = rowCount.coerceIn(0, MAX_ROWS)
        for (index in 0 until limit) {
            if (rowRect(index).contains(point)) return index
        }
        return null
    }

    /** 空矩形（越界下标返回它）。 */
    private val EMPTY = HudPanelRect(u0 = 0f, v0 = 0f, u1 = -1f, v1 = -1f)
}
