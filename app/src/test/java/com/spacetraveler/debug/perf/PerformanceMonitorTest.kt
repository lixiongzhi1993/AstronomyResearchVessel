package com.spacetraveler.debug.perf

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Socket
import java.util.concurrent.ScheduledThreadPoolExecutor
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PerformanceMonitorTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun framePairsKeepThePreviousBodyAcrossWindowsAndDropTheFirstInterval() {
        val frames = PerformanceFrames()
        frames.record(100, 6)
        assertEquals(0, frames.drain().size)
        frames.record(120, 7)
        assertArrayEquals(longArrayOf(120, 20, 6), frames.drain())
        frames.record(170, 11)
        assertArrayEquals(longArrayOf(170, 50, 7), frames.drain())
        assertEquals(0, frames.drain().size)
    }

    @Test fun ratesAreWeightedAndTheSlowestTailExpires() {
        val stats = PerformanceStatistics()
        fun window(count: Int, interval: Long) =
            stats.add(LongArray(count * 3) { if (it % 3 == 1) interval else 0 })!!
        assertNull(stats.add(longArrayOf()))
        assertNull(window(99, 10_000_000).low1)
        assertNull(window(900, 10_000_000).low01)
        val rates = window(1, 110_000_000)
        assertEquals(1e9 / 110_000_000, rates.minimum, 0.001)
        assertEquals(rates.current, rates.minimum, 0.0)
        assertEquals(100.0, rates.maximum, 0.0)
        assertEquals(1000 / 10.1, rates.average, 0.001)
        assertEquals(50.0, rates.low1!!, 0.001)
        assertEquals(1e9 / 110_000_000, rates.low01!!, 0.001)
        val recovered = window(4096, 10_000_000)
        assertEquals(100.0, recovered.low01!!, 0.001)
        assertEquals(5096L, recovered.count)
        assertEquals(4096, recovered.tailCount)
        assertNull(PerformanceStatistics().add(longArrayOf(1, 10, 0))!!.low1)
    }

    @Test fun missingCountersRemainNullInBothFormats() {
        assertNull(usagePercent(1, null))
        assertNull(usagePercent(0, 0))
        assertNull(usagePercent(-1, 2))
        assertEquals(50.0, usagePercent(1, 2)!!, 0.0)
        val batch = longArrayOf(1000, 50, 30)
        val reading = PerformanceReading(1234, PerformanceStatistics().add(batch)!!, 12.0, null, 60.0, null, null, null)
        val status = reading.json("abc", "surface")
        assertTrue(status.contains("\"vram_pct\":null"))
        assertTrue(status.contains("\"low_01\":null"))
        assertFalse(status.contains("samples_ns"))
        assertTrue(reading.json("abc", "surface", batch).endsWith("\"samples_ns\":[[1000,50,30]]}"))
    }

    @Test fun downloadIsBoundedAndDeletionOnlyRemovesPerformanceFiles() {
        val dir = folder.newFolder()
        val unrelated = File(dir, "save").apply { writeText("keep") }
        val log = PerformanceLog(dir, limitBytes = 4)
        log.append("aaa")
        log.append("bbb")
        log.append("ccc")
        val out = ByteArrayOutputStream()
        log.download({ length ->
            assertEquals(8L, length)
            log.append("ddd")
        }, out)
        assertEquals("bbb\nccc\n", out.toString("UTF-8"))
        assertTrue(log.delete())
        assertTrue(log.delete())
        assertEquals(listOf(unrelated), dir.listFiles()!!.toList())
    }

    @Test fun interruptedWriteDoesNotCorruptFirstSampleOnRestart() {
        val dir = folder.newFolder()
        val file = File(dir, "performance.jsonl").apply { writeText("{") }
        PerformanceLog(dir).append("{}")
        assertEquals(listOf("{", "{}"), file.readLines())
    }

    @Test fun serverAllowsOnlyAuthenticatedReadOnlyRequestsAndClosesActiveSocket() {
        val log = PerformanceLog(folder.newFolder())
        log.append("{}")
        val timer = ScheduledThreadPoolExecutor(1)
        val server = PerformanceServer("secret", log, timer) { "{\"version\":1}" }
        try {
            val port = server.start(0)
            fun request(line: String, token: String = "secret"): String =
                Socket("127.0.0.1", port).use {
                    it.soTimeout = 2500
                    it.getOutputStream().write(("$line HTTP/1.1\r\nAuthorization: Bearer $token\r\n\r\n").toByteArray())
                    it.getInputStream().bufferedReader().readText()
                }
            assertTrue(request("GET /v1/status", "wrong").startsWith("HTTP/1.1 401"))
            assertTrue(request("GET /cmd?c=help").startsWith("HTTP/1.1 404"))
            assertTrue(request("POST /v1/log").startsWith("HTTP/1.1 405"))
            assertTrue(request("GET /v1/status").endsWith("{\"version\":1}"))
            assertTrue(request("GET /v1/log").endsWith("\r\n\r\n{}\n"))
            Socket("127.0.0.1", port).use {
                it.soTimeout = 1500
                server.close()
                assertTrue(runCatching { it.getInputStream().read() == -1 }.getOrDefault(true))
            }
            assertTrue(runCatching { Socket("127.0.0.1", port).close() }.isFailure)
        } finally {
            server.close()
            timer.shutdownNow()
        }
    }
}
