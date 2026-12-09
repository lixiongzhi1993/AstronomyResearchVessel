package com.spacetraveler.hud

/**
 * 玩家当前所处的**场景语境**（决定 hud-4 的清单内容）。
 *
 * 用户 2026-12-03 需求："在飞船上（房间驾驶舱内）"与"在天体世界时（飞船外面）"
 * 是两份不同的清单。这里只表达"在哪"，**不承载**任何物品状态。
 */
enum class HudSceneContext {

    /** 舱内（驾驶舱房间）：平板 / 星图 / 驾驶组件 / 天体唱片机。 */
    SHIP_CABIN,

    /** 天体表面（舱外）：只有多媒体浏览器（2026-12-07 起隐藏飞行器选项）。 */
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
 * @param surfaceLabel 天体表面清单显示名（空串 = 该语境没有这一项）
 * @param deployable `true` = 召唤 / 收起型物品（按颜色表达状态：放出 = 绿）；
 *   `false` = 一次性动作入口（例如多媒体浏览器），按钮上不写状态文字（2026-12-08 R10）
 */
enum class HudInventoryItem(
    val id: String,
    val shipLabel: String,
    val surfaceLabel: String,
    val deployable: Boolean = true,
) {

    /**
     * 平板电脑（不走抛物线放置，直接出现在玩家正前方）。
     *
     * 2026-12-07 起**舱内专属**：地表没有平板实体，用户在舱外要的是"直接打开多媒体浏览器"，
     * 所以地表的 [surfaceLabel] 留空（见 [MEDIA_BROWSER]）。
     */
    TABLET("tablet", "平板电脑", ""),

    /** 三维星图沙盘（舱内专属）。 */
    STAR_MAP("star_map", "星图", ""),

    /** 驾驶组件三件套：速度推杆 / 飞行摇杆 / 中央仪表台。 */
    COCKPIT_GEAR("cockpit_gear", "驾驶组件", ""),

    /**
     * 天文望远镜。
     *
     * 2026-12-09 起**不进玩家 hud-4**：同一格换成 [RECORD_PLAYER]。
     * 枚举与安装通道保留，调试指令 `telescope …` 仍能装 / 读；`shipLabel` 置空即从清单消失。
     */
    TELESCOPE("telescope", "", ""),

    /**
     * 天体唱片机（舱内专属）。
     *
     * 点一下在眼前召唤，再点收起。落点由 `MusicBoxSystem.summon` 按眼位与朝向算，
     * 不走抛物线布置。设计名见词汇表：这是舱内那台装置，不是平板里的唱片工作室。
     */
    RECORD_PLAYER("record_player", "天体唱片机", ""),

    /**
     * 多媒体浏览器（天体表面专属）。
     *
     * 不是"可召唤的实体"而是一个**动作入口**：点一下就把系统多媒体显示屏窗口提到前台
     * （`navigator.openWindowContainer(MediaPanelSpec.WINDOW_ID, ...)`，同一 id + tag 是复用）。
     * 地表没有平板实体，视频要能看就必须有这条直达入口（2026-12-07 用户要求）。
     */
    MEDIA_BROWSER("media_browser", "", "多媒体浏览器", deployable = false),

    /**
     * 行星飞行器（2026-12-07 起**不进任何期清单**）。
     *
     * 用户 2026-12-07 需求第 1 条：「天体世界 HUD 当前应该隐藏地面飞行器选项」。
     * 保留枚举条目而不是删掉，是因为它的召唤 / 收起仍由 `surface vehicle on|off` 调试通道
     * 与 `SurfaceWorldRig` 持有；`surfaceLabel` 置空即从 hud-4 的清单里消失。
     */
    HOVER_VEHICLE("hover_vehicle", "", "");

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
 * | 天文望远镜 | **否** | 2026-12-09 起退出玩家清单，进舱不再自动装 |
 * | 天体唱片机 | **否** | 玩家点 hud-4 才召唤 |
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
        )
}

/**
 * 某个语境下 hud-4 显示的物品清单（顺序即面板行序）。
 *
 * 顺序按清单书写顺序：舱内「平板电脑 / 星图 / 驾驶组件 / 天体唱片机」
 * （2026-12-09 起天文望远镜退出玩家清单，同一格换成天体唱片机），
 * 舱外只剩"多媒体浏览器"（2026-12-07 起把「平板电脑」换成「多媒体浏览器」：
 * 地表没有平板实体，点这一行直接打开系统多媒体显示屏窗口；
 * 同日按用户需求第 1 条隐藏「行星飞行器」选项）。
 *
 * @param context 场景语境
 */
fun hudInventoryItemsOf(context: HudSceneContext): List<HudInventoryItem> =
    HudInventoryItem.entries.filter { it.labelIn(context).isNotEmpty() }

/**
 * hud-4 上的一格：物品 + 当前是否已放出。
 *
 * @param item 物品
 * @param label 显示名（语境相关）
 * @param deployed `true` = 当前已放出（再点一次就是收起）。**只用于颜色与日志读数**：
 *   2026-12-08（R10）起按钮上不写「已放出 / 已收起」这类状态文字。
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
        HudInventoryEntry(
            item = item,
            label = item.labelIn(context),
            // 只有"召唤 / 收起型"物品才谈得上已放出：一次性动作（打开浏览器）永远是 false，
            // 否则集合里误塞一个动作键就会让那一格显示绿色"已放出"这种不存在的状态。
            deployed = item.deployable && item in deployed,
        )
    }

/**
 * hud-4 的**双列**格位布局与命中判定（与光栅化共用同一份几何）。
 *
 * ## 2026-12-08 改版（用户 R10）
 *
 * 原实现"一行一个整行按钮、行尾写状态文字"。用户要求：**左右两列、每列最多 8 个按钮、
 * 按钮上只写物品名、状态只用颜色表达**。理由是整行按钮的高宽比约 8:1，
 * 对眼追落点误差（实测约 1 行 ≈ 1.1°）最不宽容，而且"已放出 / 已收起"是注释不是信息。
 *
 * ## 为什么格高固定 8 格而不是按条目数均分
 *
 * 固定 8 格 ⇒ 第 N 件物品的位置**不随清单长度漂移**。清单在某语境下少一项时，
 * 已经形成的肌肉记忆（"星图在最上面那格"）不会被打破；均分则会整体重排。
 *
 * ## 单一真值
 *
 * 绘制（`HudDeckRasterizer.drawInventoryPage`）与命中（`HudDeckPage.hitAt`）都只调
 * [cellRect] / [cellAt]。本项目已因"画在 A、点在 B"踩过 BUG-0020 / BUG-0300，
 * 禁止再各推一份坐标。
 */
object HudInventoryLayout {

    /** 列数（左右两列）。 */
    const val COLUMNS = 2

    /** 每列最多几格（用户要求 8）。 */
    const val ROWS_PER_COLUMN = 8

    /** 一屏最多几件物品：两列各 8 格。 */
    const val MAX_CELLS = COLUMNS * ROWS_PER_COLUMN

    /** 两列之间的水平间隙（纹素）：16 px 在 640 宽贴图上约 4 mm，看得见又不浪费。 */
    private const val COLUMN_GAP_PX = 16f

    /** 贴图宽度（纹素）：与 [HudDeckSpec.PANEL_TEXTURE_WIDTH_PX] 同一个源。 */
    private val TEXTURE_WIDTH_PX = HudDeckSpec.PANEL_TEXTURE_WIDTH_PX.toFloat()

    /** 贴图高度（纹素）。 */
    private val TEXTURE_HEIGHT_PX = HudDeckSpec.PANEL_TEXTURE_HEIGHT_PX.toFloat()

    /** 内容区左边界（纹素）。 */
    private val CONTENT_LEFT_PX = HudDeckLayout.CONTENT_LEFT_PX

    /** 内容区右边界（纹素）：右边留白与其它页面一致。 */
    private val CONTENT_RIGHT_PX = TEXTURE_WIDTH_PX - HudDeckLayout.PANEL_RIGHT_PADDING_PX

    /** 单列宽度（纹素）：`(内容宽 − 间隙) / 列数`。 */
    private val COLUMN_WIDTH_PX = (CONTENT_RIGHT_PX - CONTENT_LEFT_PX - COLUMN_GAP_PX * (COLUMNS - 1)) / COLUMNS

    /**
     * 第 [index] 件物品的格位矩形（归一化）。
     *
     * 填充顺序：**先填满左列（0–7），再填右列（8–15）**。这样清单短时玩家只需看左列，
     * 与阅读顺序（从上到下）一致。
     *
     * @param index 格位下标（0 起）
     * @return 归一化矩形；越界返回空矩形（`contains` 恒为 false）
     */
    fun cellRect(index: Int): HudPanelRect {
        if (index < 0 || index >= MAX_CELLS) return EMPTY
        val column = index / ROWS_PER_COLUMN
        val row = index % ROWS_PER_COLUMN
        val left = CONTENT_LEFT_PX + column * (COLUMN_WIDTH_PX + COLUMN_GAP_PX)
        val right = left + COLUMN_WIDTH_PX
        val top = HudDeckLayout.rowTopPx(row)
        val bottom = top + HudDeckLayout.ROW_HEIGHT_PX
        return HudPanelRect(
            u0 = left / TEXTURE_WIDTH_PX,
            v0 = top / TEXTURE_HEIGHT_PX,
            u1 = right / TEXTURE_WIDTH_PX,
            v1 = bottom / TEXTURE_HEIGHT_PX,
        )
    }

    /**
     * 落点命中的物品格位。
     *
     * ## 平台给了行实体时以它为准（BUG-0307 H8）
     *
     * 拆行实体之后平台直接说"点在哪个实体上"，这是**平台的命中结果**，
     * 比 `uv → 行` 少一道反推，也就少一类"低了一格"的误差。所以 [targetEntityRow]
     * 非空且在本屏格数内时直接采信，`uv` 只用来算"格内纵向读数"。
     *
     * @param point 面板内归一化落点
     * @param cellCount 本帧实际画出的格数（= 清单长度）
     * @param targetEntityRow 平台 `targetEntity` 解析出的行下标；`null` = 平台没给（模拟器 / 未拆实体）
     * @return 格位下标；没落在任何格位上 → `null`
     */
    fun cellAt(point: HudPanelPoint, cellCount: Int, targetEntityRow: Int? = null): Int? {
        val limit = cellCount.coerceIn(0, MAX_CELLS)
        if (targetEntityRow != null && targetEntityRow in 0 until limit) return targetEntityRow
        for (index in 0 until limit) {
            if (cellRect(index).contains(point)) return index
        }
        return null
    }

    /** 空矩形（越界下标返回它）。 */
    private val EMPTY = HudPanelRect(u0 = 0f, v0 = 0f, u1 = -1f, v1 = -1f)
}
