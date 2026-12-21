package com.spacetraveler.starmap

import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ChartFlightMap
import com.spacetraveler.starmap.immersive.ImmersiveStructure
import com.spacetraveler.starmap.immersive.ImmersiveStructureSource
import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTarget
import java.text.Normalizer

/** 资料 UID 和飞控 ID 是两个命名空间。只有能核对的对应关系才允许转为飞行目标。 */
class SkySearchIndex(cards: List<Card>) {
    class Card(val uid: String, val name: String, val kind: String, aliases: List<String>) {
        internal val terms = (listOf(name, uid.substringAfterLast(':')) + aliases).map(::key).filter(String::isNotEmpty).distinct()
    }

    data class Match(val id: String, val label: String, val kind: String, val card: Card? = null,
        val position: SkyPositions.Position? = null)

    private val byUid = cards.associateBy { it.uid }
    private val remnants = CompactRemnantCatalog.entries.map {
        Card(it.systemId, it.name, it.kind.label, it.aliases + it.key + it.systemId)
    }
    private val outer = listOf(
        Card(ImmersiveStructure.MICROWAVE_BACKGROUND_ID, "微波背景辐射", "", listOf("CMB", "cosmic microwave background")),
        Card(ImmersiveStructure.OBSERVABLE_UNIVERSE_ID, "可观测宇宙", "", listOf("observable universe")),
    )

    fun search(
        query: String,
        catalog: ChartCatalog?,
        bodies: List<WarpTarget>,
        virtual: Boolean,
        limit: Int = StarMapSearch.DEFAULT_LIMIT,
    ): List<Match> {
        val raw = Normalizer.normalize(query, Normalizer.Form.NFKC).trim().lowercase()
        val needle = key(raw)
        if (needle.isBlank() || limit <= 0) return emptyList()
        val best = ArrayList<Pair<Int, Match>>()
        fun offer(score: Int, match: Match) {
            val old = best.indexOfFirst { it.second.id == match.id }
            if (old >= 0) {
                if (best[old].first <= score) return
                best.removeAt(old)
            }
            val at = best.indexOfFirst { it.first > score }.let { if (it < 0) best.size else it }
            if (at >= limit) return
            if (best.size == limit) best.removeAt(best.lastIndex)
            best.add(at, score to match)
        }
        val allBodies = if (bodies.firstOrNull()?.parentId == SolarSystem.ID) bodies else bodies + solarBodies
        val local = allBodies.associateBy { it.name }
        val numeric = needle.all(Char::isDigit)
        // 路径按需展开，避免预先生成数千万个行星系。完整路径永远不退化为名称匹配。
        if (catalog != null) {
            val explicit = raw.startsWith(StarMapTargets.ID_PREFIX) || raw.matches(shortPath)
            val path = when {
                explicit -> StarMapTargets.ID_PREFIX + raw.removePrefix(StarMapTargets.ID_PREFIX)
                else -> memberPath(raw)
            }
            if (path != null) {
                val target = ChartFlightMap.path(path, catalog, virtual).lastOrNull { it.id == path }
                if (target != null) offer(-1, chartMatch(target))
                if (explicit || target != null) return best.map { it.second }
            }
            if (pgcQuery.matches(raw)) {
                val hits = StarMapSearch.search(catalog, raw, limit, virtual)
                for (hit in hits) {
                    if (StarMapTargets.structureOf(hit.target.id) != null)
                        offer(if (hit.rank < 100) -1 else 20, chartMatch(hit.target))
                }
            } else {
                val suffix = when {
                    needle in setOf("pgc", "星系团", "星系群", "group", "cluster", "galaxygroup", "galaxycluster") -> ""
                    virtual -> levelSuffix(needle)
                    else -> null
                }
                if (suffix != null) {
                    for (group in catalog.nearestGroups.take(limit)) {
                        val id = StarMapTargets.clusterIdOf(group.pgc) + suffix
                        ChartFlightMap.path(id, catalog, virtual).lastOrNull { it.id == id }
                            ?.let { offer(19, chartMatch(it)) }
                    }
                }
            }
        }
        fun consider(card: Card, id: String, source: Card? = null) {
            var score = Int.MAX_VALUE
            for (term in card.terms) {
                val rank = when {
                    term == needle -> 0
                    term.startsWith(needle) -> 10
                    term.contains(needle) -> 20
                    !numeric && needle.length >= 2 && subsequence(needle, term) -> 30
                    else -> continue
                }
                score = minOf(score, rank + (term.length - needle.length).coerceAtMost(8))
                if (score == 0) break
            }
            if (score == Int.MAX_VALUE || (best.size == limit && score >= best.last().first)) return
            val position = catalog?.positions?.get(card.uid)
            offer(score, Match(if (position == null) id else SkyPositions.PREFIX + card.uid,
                card.name, card.kind, source, position))
        }
        for (item in allBodies) {
            val names = listOf(item.id, ReadoutTexts.English.displayName(item.name))
            consider(Card(item.id, item.name, item.kind.label, names), item.id,
                if (item.parentId == SolarSystem.ID) solarByName[item.name] else null)
        }
        consider(Card(SolarSystem.ID, "太阳系", "行星系", listOf("sol", "solar system")),
            SolarSystem.ID, byUid["solar:solar-system"])
        consider(Card(HomeGalaxy.ID, "银河系", "星系", listOf("milky way")),
            HomeGalaxy.ID, byUid["concept:milky-way"])
        for (card in remnants) consider(card, card.uid)
        for (card in outer) consider(card, card.uid)
        for (card in byUid.values) {
            val id = when {
                card.uid == "solar:solar-system" -> SolarSystem.ID
                card.uid == "concept:milky-way" -> HomeGalaxy.ID
                card.uid.startsWith("solar:") -> local[card.name]?.takeIf { it.parentId == SolarSystem.ID }?.id
                card.uid.startsWith("group:cf4:") -> card.uid.substringAfterLast(':').toIntOrNull()
                    ?.takeIf { catalog?.groupOf(it) != null }?.let(StarMapTargets::clusterIdOf)
                else -> null
            }
            consider(card, id ?: card.uid, card)
        }
        return best.map { it.second }
    }

    private val solarByName = cards.filter { it.uid.startsWith("solar:") }.associateBy { it.name }

    private fun chartMatch(target: WarpTarget): Match {
        val ref = checkNotNull(StarMapTargets.structureOf(target.id))
        val label = buildString {
            append("星系群 PGC ").append(ref.pgc)
            if (ref.kind != StarMapStructureRef.Kind.GALAXY_CLUSTER) append(" · 星系 ").append(ref.galaxyIndex)
            ref.starIndex?.let { append(" · 行星系 ").append(it + 1) }
        }
        return Match(target.id, label, target.kind.label,
            if (ref.kind == StarMapStructureRef.Kind.GALAXY_CLUSTER) byUid["group:cf4:" + ref.pgc] else null)
    }

    companion object {
        val solarBodies by lazy { ChartFlightMap.bodies(SolarSystem.ID, Vec3.FORWARD) }
        private val shortPath = Regex("""\d+/g\d+(?:/s\d+)?""")
        private val pgcQuery = Regex("""(?:(?:星系[团群]|(?:galaxy\s*)?(?:group|cluster))\s*)?(?:pgc\s*)?\d+(?:\s*·.*)?""")
        private val member = Regex("""(?:星系[团群]|galaxycluster|galaxygroup|group|cluster)?(?:pgc)?(\d+)(?:(?:星系|galaxy|g)(\d+))?(?:(?:行星系|恒星系|planetarysystem|system|s)(\d+))?""")
        private val tier = Regex("""(galaxy|星系|行星系|恒星系|planetarysystem|system)(\d*)""")

        private fun levelSuffix(needle: String): String? {
            val (level, number) = tier.matchEntire(needle)?.destructured ?: return null
            val galaxy = level == "星系" || level == "galaxy"
            val n = if (number.isEmpty()) (if (galaxy) 0 else 1) else number.toIntOrNull() ?: return null
            return when {
                galaxy && n in 0 until ImmersiveStructureSource.MAX_GALAXIES -> "/g" + n
                !galaxy && n in 1..ImmersiveStructureSource.MAX_SYSTEMS -> "/g0/s" + (n - 1)
                else -> null
            }
        }

        private val numbers = Regex("""(?:pgc\s*)?(\d+)\s+(\d+)(?:\s+(\d+))?""")

        /** 显示序号与立方体一致，星系从 0 开始，行星系从 1 开始。原始 /sN 路径仍从 0 开始。 */
        private fun memberPath(raw: String): String? {
            if ('#' in raw) return null // 兼容旧标签中的零基 #N
            val parts = (numbers.matchEntire(raw) ?: member.matchEntire(key(raw)))?.groupValues ?: return null
            if (parts[2].isEmpty() && parts[3].isEmpty()) return null
            val g = parts[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            if (g !in 0 until ImmersiveStructureSource.MAX_GALAXIES) return null
            val base = StarMapTargets.ID_PREFIX + parts[1] + "/g$g"
            if (parts[3].isEmpty()) return base
            val system = parts[3].toIntOrNull() ?: return null
            if (system !in 1..ImmersiveStructureSource.MAX_SYSTEMS) return null
            return "$base/s" + (system - 1)
        }

        private fun key(text: String) = text.lowercase().filter(Char::isLetterOrDigit)

        /** 允许跳字，编号必须连续，避免 M31 命中 M301。 */
        private fun subsequence(query: String, term: String): Boolean {
            var offset = 0
            for ((i, ch) in query.withIndex()) {
                val found = term.indexOf(ch, offset)
                if (found < 0 || (i > 0 && ch.isDigit() && query[i - 1].isDigit() && found != offset)) return false
                offset = found + 1
            }
            return true
        }
    }
}
