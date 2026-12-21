package com.spacetraveler.starmap

import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.WarpTarget
import java.util.Locale

/**
 * 星图搜索：**在整张星表上**按 PGC 命中，不受 8 000 条目标表预算限制。
 *
 * ## 为什么不能拿 `ChartUniverse.expand()` 的结果来搜
 *
 * 跃迁目标表按距离分层抽样只收 [ChartUniverse.CLUSTER_BUDGET] 个群（800），
 * 而星表里有 38 053 个群。星图上每一个光点都能被瞄准圈咬住，
 * 搜索却查不到其中 37 000 多个 —— 那是"看得见、搜不到"的假缺口。
 *
 * 所以搜索的输入是 [ChartCatalog]（全表）+ [ChartUniverse.targetsOf]（按群展开），
 * 与组合根的 `chartTargetById` 用的是**同一套** id 解析与层级展开。
 *
 * ## 命中规则（从强到弱）
 *
 * | 查询形态 | 例子 | 命中 |
 * | --- | --- | --- |
 * | 完整 id | `chart:group/1014/g0/s4` | 恰好那一条 |
 * | 列表标签回填 | `星系群 PGC 1014 · 行星系 #4` / `cluster PGC 1014 · planetary system #4` | 恰好那一条（与 [labelOf] 往返一致） |
 * | 精确 PGC | `1014` / `PGC 1014` / `星系群 PGC 1014` | 群 + 中心星系 + 前 8 个行星系 |
 * | PGC 前缀 | `101` | 所有 PGC 以 101 开头的群 |
 * | PGC 包含 | `014` | 所有 PGC 含 014 的群 |
 *
 * 前缀 / 包含只列"群"这一级：一次输入命中几百个群时，把每群的 10 个成员都摊开
 * 只会让候选行全是同一个群的成员，反而找不到别的群。
 *
 * ## 为什么认 `/s<序号>` 但不认更大的序号
 *
 * 目标表每群只展开前 [ChartUniverse.SYSTEMS_PER_GROUP] 个行星系（内存原因，见 BUG-0111）。
 * 搜索若放过 `s9`，锁上之后 `registerChartGroupForLock` 补不进这一条，
 * 就会出现"搜得到、锁了却解析不出上级"的两套行为。**搜不到 = 老老实实说搜不到**。
 */
object StarMapSearch {

    /** 默认最多给几行。平板一屏能读 8–10 行，再多就要滚。 */
    const val DEFAULT_LIMIT: Int = 10

    /**
     * PGC 最多几位。真实表里 7 位；9 位是 int 的安全上限，
     * 再长的输入一定是手滑（或把别的数字贴进来了），不要拿 `toIntOrNull` 去猜。
     *
     * 只约束 PGC 编号，不限制名称或完整路径输入。
     */
    const val MAX_QUERY_DIGITS: Int = 9

    /**
     * 前缀 / 包含命中的排序档位偏移。
     *
     * 精确 PGC 的成员用 0..9 表示"群 → 星系 → 行星系"的展开顺序；
     * 前缀 / 包含接在它后面，保证"输完整 PGC"永远排在最前。
     */
    private const val RANK_GROUP_PREFIX: Int = 100

    /**
     * 一条命中。
     *
     * @param target 可以直接交给锁定入口的目标（与 `chartTargetById` 同源）
     * @param label 一行可读名（`星系群 PGC 1014` / `… · 行星系 #4`）。
     *   `target.name` 对星系 / 行星系是虚拟坐标名，太长，列表里读不出来
     * @param rank 匹配强度（0 最强）——排序与单测都读它
     */
    data class Hit(
        val target: WarpTarget,
        val label: String,
        val rank: Int,
    )

    /**
     * 搜索。
     *
     * @param catalog 全量星表（**不是**抽样后的目标表）
     * @param query 玩家 / 调试指令给的查询串
     * @param limit 最多返回几条（`<= 0` 返回空表）
     * @param virtualBodies 「开启虚拟天体」开关：关闭时只命中群这一级
     * @return 按匹配强度、再按距离排序的命中；没有命中时为空表。
     *   查询里写明了层级（完整 id / 路径 / 列表标签的 `· 星系`、`· 行星系 #4`）时只回那一条。
     */
    fun search(
        catalog: ChartCatalog,
        query: String,
        limit: Int = DEFAULT_LIMIT,
        virtualBodies: Boolean = true,
    ): List<Hit> {
        if (limit <= 0) return emptyList()
        // 具名致密天体（天鹅座 X-1 等）**不在星表里**，且名字里常带数字：
        // `parse("天鹅座X-1")` 会把那个 1 当成 PGC 1 去查群，结果什么都查不到。
        // 所以先查目录，命中就只回目录结果（它们是真实天体，比 PGC 更精确）。
        val named = if (query.any(Char::isLetter) && !query.contains("pgc", ignoreCase = true))
            CompactRemnantCatalog.search(query, limit) else emptyList()
        if (named.isNotEmpty()) {
            return named.mapIndexed { index, remnant ->
                Hit(
                    target = remnant.warpTarget,
                    label =
                        String.format(
                            Locale.US,
                            "%s · %s · 距 %.3g ly",
                            remnant.kind.label,
                            remnant.name,
                            remnant.distanceLightYears,
                        ),
                    rank = index,
                )
            }
        }
        val parsed = parse(query) ?: return emptyList()
        // 前导零（如 `014`）不是"精确 PGC 14"：那是玩家在键盘上敲的一段前缀。
        // 拿它去查 14 号群会让"搜 014 却跳出 14 号群"看起来像 id 冲突。
        if (!parsed.explicit && parsed.digits != parsed.pgc.toString()) {
            return searchGroupDigits(parsed.digits, catalog, limit)
        }
        val group = catalog.groupOf(parsed.pgc)
        if (group == null) {
            // 明确写了 id / 路径却查不到那一群：不要退化成前缀搜索。
            // 否则 `chart:group/9999999` 会悄悄返回一堆"像它的"群，玩家会以为 id 生效了。
            if (parsed.explicit) return emptyList()
            return searchGroupDigits(parsed.pgc.toString(), catalog, limit)
        }
        val members =
            ChartUniverse.targetsOf(group, virtualBodies).mapIndexed { index, target ->
                Hit(target = target, label = labelOf(target), rank = index)
            }
        // 「写明了层级」= 完整 id / 路径，或者列表标签里的 `· 星系` / `· 行星系 #4`。
        // 两种情况都只回那一条：标签是玩家抄下来的一条目标，摊开同级成员等于没命中。
        val wantsExact = parsed.explicit || parsed.level != SearchLevel.CLUSTER
        if (wantsExact) {
            val wanted =
                when (parsed.level) {
                    SearchLevel.CLUSTER -> StarMapTargets.clusterIdOf(group.pgc)
                    SearchLevel.GALAXY -> StarMapTargets.galaxyIdOf(group.pgc)
                    SearchLevel.SYSTEM ->
                        StarMapTargets.systemIdOf(group.pgc, parsed.ordinal ?: return emptyList())
                }
            return members.filter { it.target.id == wanted }.take(limit)
        }
        return members.take(limit)
    }

    /**
     * 按 id 解析出**恰好那一条**目标。
     *
     * 与 [search] 的区别：不认前缀 / 包含，也不展开同级成员。
     * 书签 / 历史恢复与组合根的 `chartTargetById` 都该走这一条 ——
     * 存下来的 id 只应该解析成它自己，解析不出来就明确失败。
     *
     * @param id 目标 id（`chart:group/<PGC>[/g0[/s<序号>]]`）
     * @param catalog 全量星表
     * @param virtualBodies 「开启虚拟天体」开关
     * @return 命中；不是星图 id / 群不在表里 / 该层级不存在时返回 `null`
     */
    fun hitOf(
        id: String,
        catalog: ChartCatalog,
        virtualBodies: Boolean = true,
    ): Hit? {
        val targetId = id.trim().lowercase(Locale.US)
        CompactRemnantCatalog.remnantOf(targetId)?.let { return Hit(it.warpTarget, it.name, 0) }
        val pgc = StarMapTargets.pgcOf(targetId) ?: return null
        val group = catalog.groupOf(pgc) ?: return null
        val target =
            ChartUniverse.targetsOf(group, virtualBodies).firstOrNull { it.id == targetId }
                ?: return null
        return Hit(target = target, label = labelOf(target), rank = 0)
    }

    /** [hitOf] 只要目标时的便捷入口。 */
    fun targetById(
        id: String,
        catalog: ChartCatalog,
        virtualBodies: Boolean = true,
    ): WarpTarget? = hitOf(id, catalog, virtualBodies)?.target

    /**
     * 目标 id → 一行可读名。
     *
     * 认三种路径（与 [StarMapTargets] 同一套格式）；不是星图 id 时返回 `null`，
     * 调用方退回 `target.name`。
     *
     * @param id 目标 id
     */
    fun labelOfId(id: String): String? {
        val pgc = StarMapTargets.pgcOf(id) ?: return null
        val parts = id.removePrefix(StarMapTargets.ID_PREFIX).split('/')
        if (parts.size <= 1) return "星系群 PGC $pgc"
        if (parts.size == 2) return "星系群 PGC $pgc · 星系"
        val ordinal = parts[2].removePrefix("s").toIntOrNull() ?: return "星系群 PGC $pgc · 星系"
        return "星系群 PGC $pgc · 行星系 #$ordinal"
    }

    /** 目标的一行可读名：星图 id 用路径名，其余目标原样用 `name`。 */
    fun labelOf(target: WarpTarget): String = labelOfId(target.id) ?: target.name

    /**
     * id 是否是**本结构会产生的那三种形态**之一（群 / 星系 / 前 8 个行星系）。
     *
     * 与 [StarMapTargets.pgcOf] 的区别：那个只认前缀与 PGC（`chart:group/12/any` 也能过），
     * 适合"补表"这种宽松用途；书签 / 历史是把 id 长期存盘，必须严格 ——
     * 存进一个 `chart:group/12/g1` 之后每次启动都解析不出来，玩家只会看到"书签自己没了"。
     *
     * @param id 目标 id
     */
    fun isValidId(id: String): Boolean {
        if (!id.startsWith(StarMapTargets.ID_PREFIX)) return false
        val parts = id.removePrefix(StarMapTargets.ID_PREFIX).split('/')
        if (parts.size !in 1..3) return false
        val pgc = parts[0].toIntOrNull() ?: return false
        if (pgc <= 0) return false
        if (parts.size == 1) return true
        if (parts[1] != CENTER_GALAXY_SEGMENT) return false
        if (parts.size == 2) return true
        val ordinal = parts[2].removePrefix("s").toIntOrNull() ?: return false
        if (parts[2] != "s$ordinal") return false
        return ordinal in 0 until ChartUniverse.SYSTEMS_PER_GROUP
    }

    /** 群中心星系的路径段（与 [StarMapTargets] 里的 `g0` 同值，这里只用于形状校验）。 */
    private const val CENTER_GALAXY_SEGMENT: String = "g0"

    /**
     * 把用户 / 调试指令给的一段文本规范成星图 id。
     *
     * 接受：合法 id（原样返回）、带 `PGC` 前缀的数字、`<PGC>/g0[/s<n>]` 路径。
     * 以 `chart:group/` 开头却不合法的路径**不猜**（返回 `null`）：
     * 书签不该因为"看起来像 id"就存进一个解析不出的层级。
     *
     * @param text 用户输入（`chart:group/1014` / `1014` / `PGC 1014` / `1014/g0`）
     */
    fun normalizeIdOf(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.startsWith(StarMapTargets.ID_PREFIX)) {
            return if (isValidId(trimmed)) trimmed else null
        }
        val parsed = parse(trimmed) ?: return null
        // 前导零 / 前缀不是"精确 PGC"：规范化会把它变成另一个目标，不如明确失败
        if (!parsed.explicit && parsed.digits != parsed.pgc.toString()) return null
        return when (parsed.level) {
            SearchLevel.CLUSTER -> StarMapTargets.clusterIdOf(parsed.pgc)
            SearchLevel.GALAXY -> StarMapTargets.galaxyIdOf(parsed.pgc)
            SearchLevel.SYSTEM ->
                parsed.ordinal?.let { StarMapTargets.systemIdOf(parsed.pgc, it) }
        }
    }

    // ---------------------------------------------------------------- 内部解析

    /** 查询要的是哪一层。 */
    private enum class SearchLevel { CLUSTER, GALAXY, SYSTEM }

    /**
     * 解析后的查询。
     *
     * @param pgc 星系群 PGC
     * @param digits 查询里的**原始数字串**（保留前导零）：`014` 与 `14` 是两种查询
     * @param level 要的层级
     * @param ordinal 行星系序号（只有 [SearchLevel.SYSTEM] 有值）
     * @param explicit 查询里**写明了 id 或路径**（`chart:group/…` 或含 `/`）。
     *   这种查询不做前缀 / 包含兜底
     */
    private data class ParsedQuery(
        val pgc: Int,
        val digits: String,
        val level: SearchLevel,
        val ordinal: Int?,
        val explicit: Boolean,
    )

    /**
     * 从查询串里取出 PGC 与层级。
     *
     * 允许数字前面有任意说明文字（`PGC`、`星系群 PGC`、英文的 `cluster`），因为平板数字键盘写的是纯数字，
     * 调试指令里则可能带前缀。数字后面接受：
     *
     * | 写法 | 层级 |
     * | --- | --- |
     * | 空 | 群（与旧行为一致） |
     * | `/g0`、`· galaxy`、`· 星系` | 中心星系 |
     * | `/g0/s<n>`、`/s<n>`、`· system #<n>`、`· 行星系 #<n>` | 行星系 #n |
     *
     * 后四种带 `·` 的写法是给**列表标签回填**用的：`labelOf` 生成的那串字
     * （`星系群 PGC 1014 · 行星系 #4`，英文显示为 `cluster PGC 1014 · system #4`）
     * 必须能被原样粘回搜索框并解析到同一条目标，否则"看得到、抄不回来"。
     *
     * 其余后缀一律判为不命中（例如 `chart:group/12abc`、`/g1`）。
     *
     * @param query 原始查询串
     * @return 解析结果；没有数字、PGC 为 0、或后缀不认识时返回 `null`
     */
    private fun parse(query: String): ParsedQuery? {
        val text = query.trim().lowercase(Locale.US)
        if (text.isEmpty()) return null
        val explicit = text.startsWith(StarMapTargets.ID_PREFIX) || text.contains('/')
        val body =
            if (text.startsWith(StarMapTargets.ID_PREFIX)) {
                text.removePrefix(StarMapTargets.ID_PREFIX)
            } else {
                text
            }
        val digitsStart = body.indexOfFirst { it.isDigit() }
        if (digitsStart < 0) return null
        if (body.take(digitsStart).filterNot(Char::isWhitespace) !in setOf(
                "", "pgc", "星系群", "星系团", "星系群pgc", "星系团pgc", "cluster", "group",
                "clusterpgc", "grouppgc", "galaxycluster", "galaxygroup", "galaxyclusterpgc", "galaxygrouppgc",
            )) return null
        val digitsLength = body.substring(digitsStart).takeWhile { it.isDigit() }.length
        val digitsEnd = digitsStart + digitsLength
        val digits = body.substring(digitsStart, digitsEnd)
        if (digits.isEmpty() || digits.length > MAX_QUERY_DIGITS) return null
        val pgc = digits.toIntOrNull() ?: return null
        if (pgc <= 0) return null
        // 列表标签是 `… · 星系` 这种：`·` 不是空白，得单独剥掉（`trim` 不会动它）
        val rest = body.substring(digitsEnd).trim().removePrefix(LABEL_SEPARATOR).trim()
        return when {
            rest.isEmpty() -> ParsedQuery(pgc, digits, SearchLevel.CLUSTER, null, explicit)
            rest == "/g0" || rest == LABEL_GALAXY_ZH || rest == LABEL_GALAXY_EN ->
                ParsedQuery(pgc, digits, SearchLevel.GALAXY, null, explicit)
            rest.startsWith("/g0/s") || rest.startsWith("/s") -> {
                val ordinalText =
                    if (rest.startsWith("/g0/s")) rest.removePrefix("/g0/s") else rest.removePrefix("/s")
                val ordinal = ordinalText.toIntOrNull() ?: return null
                if (ordinal !in 0 until ChartUniverse.SYSTEMS_PER_GROUP) return null
                ParsedQuery(pgc, digits, SearchLevel.SYSTEM, ordinal, explicit)
            }
            else -> {
                val ordinal = labelSystemOrdinalOf(rest) ?: return null
                if (ordinal !in 0 until ChartUniverse.SYSTEMS_PER_GROUP) return null
                ParsedQuery(pgc, digits, SearchLevel.SYSTEM, ordinal, explicit)
            }
        }
    }

    /**
     * 列表标签里"中心星系"那一段的两种写法（`labelOf` 生成，`· ` 已经被剥掉）。
     *
     * 中英都认：英文界面显示 `cluster PGC 1014 · galaxy`，中文界面显示 `星系群 PGC 1014 · 星系`，
     * 两者都必须能粘回搜索框。
     */
    private const val LABEL_GALAXY_ZH: String = "星系"

    /** 英文那一份（见 [LABEL_GALAXY_ZH]）。 */
    private const val LABEL_GALAXY_EN: String = "galaxy"

    /** 列表标签里层级前的分隔符（`星系群 PGC 1014 · 星系`）；`trim` 不会剥掉它。 */
    private const val LABEL_SEPARATOR: String = "·"

    /**
     * 列表标签里"行星系 #n"那一段的序号。
     *
     * 认 `行星系 #4`（中文界面）与 `planetary system #4`（英文界面，见 `ReadoutTexts`
     * 的前缀表：`行星系` → `planetary system`），也接受裸的 `system`。
     *
     * @param rest 数字之后、已剥掉 `·` 与空白的尾巴
     * @return 序号；不是这几种写法时返回 `null`
     */
    private fun labelSystemOrdinalOf(rest: String): Int? {
        val body =
            when {
                rest.startsWith("行星系") -> rest.removePrefix("行星系")
                rest.startsWith("planetary system") -> rest.removePrefix("planetary system")
                rest.startsWith("system") -> rest.removePrefix("system")
                else -> return null
            }
        val ordinalText = body.trim().removePrefix("#").trim()
        if (ordinalText.isEmpty() || !ordinalText.all { it.isDigit() }) return null
        return ordinalText.toIntOrNull()
    }

    /**
     * 按 PGC 数字前缀 / 包含搜群，只出"群"这一级。
     *
     * @param digits 纯数字（调用方保证）
     * @param catalog 全量星表
     * @param limit 最多几条
     */
    private fun searchGroupDigits(
        digits: String,
        catalog: ChartCatalog,
        limit: Int,
    ): List<Hit> {
        val hits = ArrayList<Hit>()
        for (group in catalog.nearestGroups) {
            val text = group.pgc.toString()
            val strength =
                when {
                    text == digits -> 0
                    text.startsWith(digits) -> 1
                    text.contains(digits) -> 2
                    else -> continue
                }
            val rank = RANK_GROUP_PREFIX + strength
            if (hits.size == limit && rank >= hits.last().rank) continue
            val target = StarMapTargets.clusterTargetOf(group) ?: continue
            val index = hits.indexOfFirst { it.rank > rank }.let { if (it < 0) hits.size else it }
            if (hits.size == limit) hits.removeAt(hits.lastIndex)
            hits.add(index, Hit(target, labelOf(target), rank))
            if (hits.size == limit && hits.last().rank <= RANK_GROUP_PREFIX + 1) break
        }
        return hits
    }
}
