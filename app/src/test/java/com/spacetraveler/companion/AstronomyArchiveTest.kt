package com.spacetraveler.companion

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AstronomyArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val mars = AstronomyCard(listOf("火星"), "行星", "", "https://science.nasa.gov/mars/facts/",
        "https://www.bjp.org.cn/twzl/cszl/yzcy/index.shtml", "火星")

    @Test fun primaryWins() {
        val calls = mutableListOf<String>()
        val repo = AstronomyArchive(temp.root) {
            calls.add(it)
            """<meta name="description" content="Mars has an atmosphere and two small moons.">"""
        }
        assertEquals(mars.url, repo.update(mars).source)
        assertEquals(listOf(mars.url), calls)
    }

    @Test fun domesticFallbackAndOfflineRetention() {
        for (broken in listOf(false, true)) {
            val calls = mutableListOf<String>()
            val repo = AstronomyArchive(temp.root) {
                calls.add(it)
                if (it == mars.url) {
                    if (broken) throw java.net.SocketTimeoutException()
                    "<html>no metadata</html>"
                } else "<p>这是一段无关的内容。</p><p>火星表面的铁矿物让它看起来呈红色。</p>"
            }
            val hit = repo.update(mars)
            assertEquals(listOf(mars.url, mars.domestic), calls)
            assertEquals(mars.domestic, hit.source)
            assertTrue(hit.description.startsWith("火星"))
            val offline = AstronomyArchive(temp.root) { error("offline") }
            assertTrue(runCatching { offline.update(mars) }.isFailure)
            assertEquals(hit, offline.cached(mars))
            assertNull(offline.cached(mars.copy(keyword = "木星")))
        }
    }
}
