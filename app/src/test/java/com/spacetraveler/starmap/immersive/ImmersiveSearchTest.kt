package com.spacetraveler.starmap.immersive

import org.junit.Assert.assertEquals
import org.junit.Test

class ImmersiveSearchTest {
    @Test
    fun `只保留前几名仍与逐条归一化后全量稳定排序一致`() {
        val base = ImmersiveSearch.index(ImmersiveChartParams.DEFAULT, null)
        val hits = (0..89).map { i ->
            val template = base[i % 2]
            val item = template.structure.copy(name = "PGC　 101${i % 7}", id = "chart:group/$i")
            ImmersiveSearch.Hit(item, template.parent, "星系 ${i % 4}", 0)
        }
        for (query in listOf("1014", "pGc 101", "星系", "4", "无匹配", " ")) {
            val all = hits.mapNotNull { hit ->
                val text = ImmersiveSearch.normalize("${hit.structure.name} ${hit.path} ${hit.structure.id}")
                ImmersiveSearch.fuzzyScore(ImmersiveSearch.normalize(query), text)?.let { hit.copy(score = it) }
            }.sortedWith(compareByDescending<ImmersiveSearch.Hit> { it.score }
                .thenBy { it.structure.tier.ordinal }.thenBy { it.path })
            for (limit in listOf(0, 1, 5, 100)) {
                assertEquals(query, all.take(limit), ImmersiveSearch.search(hits, query, limit))
            }
        }
    }
}
