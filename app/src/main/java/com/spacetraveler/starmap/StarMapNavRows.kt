package com.spacetraveler.starmap

import com.spacetraveler.readout.ReadoutTexts

/**
 * 星图搜索区的一行。
 *
 * @param id 目标 id（点行时用它回查目标，不用下标 —— 列表可能在按下那一帧变了）
 * @param label 一行可读名（`星系群 PGC 1014 · 行星系 #4` → `cluster PGC 1014 · planetary system #4`）；
 *   **由数据 id 派生**，显示时按界面语言映射（见 `ReadoutTexts.displayName`），
 *   锁定 / 收藏 / 回查仍然走 [id]，不使用这一行文本
 * @param distanceLightYears 星表距离（光年）
 * @param etaSeconds 最快到达时间（秒）；`null` = 没有跃迁航段（星体目标 / 不可达）
 * @param locked 是否是当前锁定目标（画绿字「已锁定」，并禁止再点）
 *
 * 距离与 ETA 在 2026-11-23（P3-C8b）改成数值：原先存的是拼好的
 * `1.2 亿 ly · 约 2 min 10 s`，切到 English 后这半行仍是中文。
 * 措辞由 [detailText] 按界面语言渲染；不带参数时是中文（日志 / 调试回执用）。
 */
data class StarMapNavRow(
    val id: String,
    val label: String,
    val distanceLightYears: Double,
    val etaSeconds: Double?,
    val locked: Boolean,
    val target: com.spacetraveler.universe.WarpTarget,
) {

    /** 距离 · ETA：`1.2 亿 ly · 约 2 min 10 s` / `120 Mly · ~ 2 min 10 s`。 */
    fun detailText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        texts.starMapDetail(distanceLightYears, etaSeconds)
}

/**
 * 平板导航页「星图」区的只读快照（缺口 #20）。
 *
 * 搜索 / 书签 / 历史共用同一套行结构：三块地方的同一个目标必须长得一模一样，
 * 否则玩家会怀疑"收藏的和搜到的是不是两个东西"。
 *
 * @param query 数字键盘当前输入（空串 = 还没输入）
 * @param hits 搜索结果（按匹配强度、再按距离）
 * @param bookmarks 书签（最近收藏在前）
 * @param history 最近访问（最近锁定在前）
 * @param notice 最近一次操作的反馈（平板没有 toast）
 * @param catalogReady 星表是否已载入（未载入时键盘可以按，但列表只会是空的）
 * @param catalogUnavailable 星表载入失败（与"还在载入"必须分开说）
 */
data class StarMapNavSectionState(
    val query: String = "",
    val hits: List<StarMapNavRow> = emptyList(),
    val bookmarks: List<StarMapNavRow> = emptyList(),
    val history: List<StarMapNavRow> = emptyList(),
    val notice: String? = null,
    val catalogReady: Boolean = false,
    val catalogUnavailable: Boolean = false,
) {

    /** 键盘上是否已经输入了东西（决定「清空」按钮是否可点）。 */
    val hasQuery: Boolean get() = query.isNotEmpty()
}

/**
 * 一条命中 → 一行。
 *
 * @param hit 搜索结果
 * @param lockedId 当前锁定目标 id；`null` = 没有锁定
 * @param texts 界面语言文案（专名映射用；默认中文 = 数据名原样）
 */
fun starMapNavRowOf(
    hit: StarMapSearch.Hit,
    lockedId: String?,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): StarMapNavRow {
    val reading = StarMapTargetReadouts.of(hit.target)
    return StarMapNavRow(
        id = hit.target.id,
        label = texts.displayName(hit.label),
        distanceLightYears = reading.distanceLightYears,
        etaSeconds = reading.etaSeconds,
        locked = hit.target.id == lockedId,
        target = hit.target,
    )
}

/**
 * 搜索结果 → 行（星表未就绪 / 查询为空时给空表）。
 *
 * @param catalog 全量星表；`null` = 还没载入
 * @param query 数字键盘输入
 * @param lockedId 当前锁定目标 id
 * @param limit 最多几行
 * @param virtualBodies 「开启虚拟天体」开关
 * @param texts 界面语言文案（专名映射用）
 */
fun starMapSearchRows(
    catalog: ChartCatalog?,
    query: String,
    lockedId: String?,
    limit: Int = StarMapSearch.DEFAULT_LIMIT,
    virtualBodies: Boolean = true,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): List<StarMapNavRow> {
    if (catalog == null || query.isEmpty() || limit <= 0) return emptyList()
    return StarMapSearch.search(catalog, query, limit, virtualBodies)
        .map { starMapNavRowOf(it, lockedId, texts) }
}

/**
 * 书签 / 历史 → 行。
 *
 * 存档里可能出现"合法但当前星表里没有"的 id（换了一份星表 / 手改过偏好）。
 * 这种条目**跳过而不是画成一行空名字**：宁可少一行，也不让玩家点到一个解析不出目标的条目。
 *
 * @param catalog 全量星表；`null` = 还没载入
 * @param ids 目标 id（最近操作的在前）
 * @param lockedId 当前锁定目标 id
 * @param virtualBodies 「开启虚拟天体」开关
 * @param texts 界面语言文案（专名映射用）
 */
fun starMapListRows(
    catalog: ChartCatalog?,
    ids: List<String>,
    lockedId: String?,
    virtualBodies: Boolean = true,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): List<StarMapNavRow> {
    if (catalog == null || ids.isEmpty()) return emptyList()
    return ids.mapNotNull { id ->
        StarMapSearch.hitOf(id, catalog, virtualBodies)?.let { starMapNavRowOf(it, lockedId, texts) }
    }
}
