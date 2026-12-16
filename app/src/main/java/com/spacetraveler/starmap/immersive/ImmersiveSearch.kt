package com.spacetraveler.starmap.immersive

import com.spacetraveler.starmap.ChartCatalog

/**
 * 星图 HUD「搜索」页用的**模糊搜索**（2026-12-04 需求星图第 10 条）。
 *
 * ## 搜什么
 *
 * 名称是程序化生成的（`星系团 PGC 12` / `星系 3` / `行星系 5`），单看名称会大量重名，
 * 所以索引里每条结果都带**整条路径**（`PGC 12 · 星系 3 · 行星系 5`）与 id 片段。
 * 玩家输入 `12 3 5` 也能定位到同一个结构。
 *
 * ## 索引深度
 *
 * 只到「行星系」这一级：天体是终点层，数量按 160×36×24×12 爆炸，全量建索引会
 * 直接把主线程卡住。搜索到行星系后点「查看」进入它，天体就在立方体里可点。
 *
 * ## 评分
 *
 * 子序列匹配 + 连续命中加成 + 前缀加成：输入 `pgc12` 能命中 `PGC 12 · 星系 3`，
 * 输入 `行星系5` 也能命中。没有命中的返回 `null`。
 */
object ImmersiveSearch {

    /** 下拉列表最多列几行（与 HUD 版式的 [ImmersiveHudLayout.SEARCH_RESULT_ROWS] 对齐）。 */
    const val MAX_RESULTS: Int = ImmersiveHudLayout.SEARCH_RESULT_ROWS

    /** 每个星系团最多索引多少个成员星系（再深的分支靠展开后点选）。 */
    const val INDEXED_GALAXIES_PER_CLUSTER: Int = 8

    /** 一条搜索结果。 */
    data class Hit(
        /** 目标结构（点击「查看」后要被选中的那一个） */
        val structure: ImmersiveStructure,
        /** 目标所在的容器（上级尺度）；`null` = 可观测宇宙（最外层） */
        val parent: ImmersiveStructure?,
        /** 路径文字（面包屑，也用于搜索匹配） */
        val path: String,
        /** 匹配得分（越大越靠前） */
        val score: Int,
        internal val normalizedText: String = normalize("${structure.name} $path ${structure.id}"),
    )

    /**
     * 建立索引（纯函数）。
     *
     * @param params 几何参数
     * @param catalog 星表；`null` 时只索引微波背景 / 可观测宇宙
     */
    fun index(
        params: ImmersiveChartParams,
        catalog: ChartCatalog?,
    ): List<Hit> {
        val result = ArrayList<Hit>(512)
        val cmb = ImmersiveStructure.microwaveBackground(params)
        val universe = ImmersiveStructure.observableUniverse(params, cmb)
        result += Hit(
            structure = cmb,
            parent = null,
            path = cmb.name,
            score = 0,
        )
        result += Hit(
            structure = universe,
            parent = cmb,
            path = universe.name,
            score = 0,
        )
        if (catalog == null) return result

        // 可观测宇宙 → 星系团
        val clusters = ImmersiveStructureSource.structuresOf(universe, params, catalog)
        for (cluster in clusters) {
            result += Hit(
                structure = cluster,
                parent = universe,
                path = cluster.name,
                score = 0,
            )
            // 星系团 → 星系（限量，避免索引爆炸）
            val galaxies = ImmersiveStructureSource
                .structuresOf(cluster, params, catalog)
                .take(INDEXED_GALAXIES_PER_CLUSTER)
            for (galaxy in galaxies) {
                val galaxyPath = "${cluster.name} · ${galaxy.name}"
                result += Hit(
                    structure = galaxy,
                    parent = cluster,
                    path = galaxyPath,
                    score = 0,
                )
                // 星系 → 行星系
                for (system in ImmersiveStructureSource.structuresOf(galaxy, params, catalog)) {
                    result += Hit(
                        structure = system,
                        parent = galaxy,
                        path = "$galaxyPath · ${system.name}",
                        score = 0,
                    )
                }
            }
        }
        return result
    }

    private val ranking = compareByDescending<Hit> { it.score }
        .thenBy { it.structure.tier.ordinal }
        .thenBy { it.path }

    /**
     * 执行模糊搜索。
     *
     * @param index [index] 的结果
     * @param query 玩家输入（大小写不敏感；空白按一个空格处理）
     * @param limit 最多返回几条
     */
    fun search(index: List<Hit>, query: String, limit: Int = MAX_RESULTS): List<Hit> {
        val needle = normalize(query)
        if (needle.isBlank()) return emptyList()
        if (limit <= 0) return emptyList()
        // HUD 只展示前几项。相同分数和路径保持原始索引顺序。
        val best = ArrayList<Hit>(minOf(limit, index.size))
        for (hit in index) {
            val score = fuzzyScore(needle, hit.normalizedText) ?: continue
            if (best.size == limit && score < best.last().score) continue
            val candidate = hit.copy(score = score)
            var at = best.size
            while (at > 0 && ranking.compare(candidate, best[at - 1]) < 0) at--
            if (at >= limit) continue
            if (best.size == limit) best.removeAt(limit - 1)
            best.add(at, candidate)
        }
        return best
    }

    /**
     * 模糊匹配：needle 的字符按顺序出现在 haystack 里即算命中。
     *
     * 得分：每命中一个字符 +1；连续命中再 +3；命中词首 +4。越靠前越好。
     *
     * @param needle 已归一化的查询
     * @param haystack 已归一化的候选文本
     * @return 得分；不匹配返回 `null`
     */
    fun fuzzyScore(needle: String, haystack: String): Int? {
        if (needle.isEmpty()) return null
        if (haystack.isEmpty()) return null
        var haystackIndex = 0
        var score = 0
        var previousMatch = -2
        for (character in needle) {
            var found = -1
            while (haystackIndex < haystack.length) {
                if (haystack[haystackIndex] == character) {
                    found = haystackIndex
                    break
                }
                haystackIndex++
            }
            if (found < 0) return null
            score += 1
            if (found == previousMatch + 1) score += 3
            if (found == 0 || haystack[found - 1] == ' ') score += 4
            previousMatch = found
            haystackIndex = found + 1
        }
        // 越短的候选越可能是"正主"
        return score - haystack.length / 24
    }

    private val whitespace = Regex("\\s+")

    /**
     * 归一化：小写、全角空格 / 连续空白压成一个空格。
     *
     * @param text 原始文本
     */
    fun normalize(text: String): String =
        text.lowercase().replace('\u3000', ' ').trim().replace(whitespace, " ")

    /** 面包屑：给结果行左边显示（层级 · 名称）。 */
    fun labelOf(hit: Hit): String = "${hit.structure.tier.displayName} · ${hit.structure.name}"
}
