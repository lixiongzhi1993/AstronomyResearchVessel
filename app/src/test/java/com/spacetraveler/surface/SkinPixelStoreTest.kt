package com.spacetraveler.surface

import com.spacetraveler.surface.adapter.skinRecipe
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetarySystemSources
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkinPixelStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1000L
    private var space = 50_000_000L
    private val direct = Executor { it.run() }

    private fun store(system: String = "home", bytes: Long = 1024L, writer: Executor = direct) =
        SkinPixelStore(tmp.root, bytes, writer, { space }, { now }, 0L).apply { open(system) }

    private fun SkinPixelStore.get(key: String, demand: Boolean = true, home: String = "home") =
        obtain(key, home, 128, { true }, { demand }) { IntArray(128) { key.hashCode() + it } }

    @Test fun pressureEvictsColdestResidentButKeepsEveryFileAndDoesNotForceRebuild() {
        val cache = store()
        cache.get("rare", demand = false)
        cache.get("visible")
        val disk = cache.used
        assertEquals(512L, cache.resizeResident(512L, "home"))
        assertEquals(true, cache.inMemory("visible"))
        assertEquals(false, cache.inMemory("rare"))
        assertEquals("disk", cache.get("rare", demand = false).source)
        assertEquals(disk, cache.used)
        cache.resizeResident(0L, "home")
        assertEquals("disk", cache.get("visible").source)
        assertEquals(false, cache.inMemory("visible"))
        cache.resizeResident(Long.MAX_VALUE, "home")
        assertEquals("disk", cache.get("visible").source)
        assertEquals("ram", cache.get("visible").source)
    }

    @Test fun shrinkingWhileWritingKeepsImmediateUseAndHonorsLimitAfterBackup() {
        val queue = ArrayDeque<Runnable>()
        val cache = store(writer = Executor { queue.add(it) })
        val pixels = cache.get("first").pixels
        cache.resizeResident(0, "home")
        assertNull(cache.inMemory("first"))
        assertSame(pixels, cache.get("first").pixels)
        queue.removeFirst().run()
        assertEquals(false, cache.inMemory("first"))
        assertArrayEquals(pixels, cache.get("first").pixels)
    }

    @Test fun budgetFallsImmediatelyAndRecoversOneLevelAfterSixQuietSamples() {
        val budget = PixelCacheBudget(1600)
        assertEquals(1600L, budget.sample(300, 1000, null))
        assertEquals(800L, budget.sample(720, 1000, 0))
        assertEquals(200L, budget.sample(400, 1000, 260))
        repeat(5) { assertEquals(200L, budget.sample(600, 1000, 0)) }
        assertEquals(200L, budget.sample(660, 1000, 0))
        repeat(5) { assertEquals(200L, budget.sample(600, 1000, 0)) }
        assertEquals(800L, budget.sample(600, 1000, 0))
        repeat(6) { budget.sample(500, 1000, null) }
        assertEquals(1600L, budget.limit)
        assertEquals(200L, budget.sample(900, 1000, null))
    }

    @Test fun immediateReuseWhileDiskIsBlockedAndTrimCannotResurrectPixels() {
        val disk = Executors.newSingleThreadExecutor()
        val release = CountDownLatch(1)
        val writing = CountDownLatch(1)
        val io = Executors.newSingleThreadExecutor()
        try {
            var opening = true
            val cache = SkinPixelStore(tmp.root, 8192, disk, {
                if (!opening) {
                    writing.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
                space
            }, { now }, 0)
            cache.open("home")
            opening = false
            val first = io.submit<SkinPixelStore.Load> { cache.get("rock") }.get(3, TimeUnit.SECONDS)
            assertTrue(writing.await(3, TimeUnit.SECONDS))
            assertNull(cache.inMemory("rock"))
            val second = io.submit<SkinPixelStore.Load> { cache.get("rock") }.get(3, TimeUnit.SECONDS)
            assertSame(first.pixels, second.pixels)
            assertEquals("ram", second.source)
            cache.trim()
            release.countDown()
            disk.submit {}.get(3, TimeUnit.SECONDS)
            assertEquals(false, cache.inMemory("rock"))
            assertEquals("disk", cache.get("rock").source)
            assertEquals(true, cache.inMemory("rock"))
        } finally {
            release.countDown()
            disk.shutdownNow()
            io.shutdownNow()
        }
    }

    @Test fun hotAdmissionEvictsColderFilesAndBypassIsStillUsable() {
        space = 7600L // 两份 512 字节图，加头部和表备份。第三份需要替换。
        val c = store()
        c.get("hot")
        c.get("cold", false)
        c.get("hot")
        c.get("new")
        assertNull(c.inMemory("cold"))
        assertEquals(true, c.inMemory("hot"))
        assertEquals(true, c.inMemory("new"))
        c.get("rare", false)
        assertNull(c.inMemory("rare"))
        assertEquals("ram", c.get("rare", false).source)
        assertNotNull(c.inMemory("hot"))
        assertTrue(c.used <= c.budget)
        assertEquals(2, tmp.root.listFiles()!!.count { it.extension == "argb" })
    }

    @Test fun repeatedVisibilityPromotesRejectedEntryWithoutRebaking() {
        space = 4250
        val c = store()
        c.get("one")
        val first = c.get("two", false)
        assertNull(c.inMemory("two"))
        c.touch("two")
        assertNull(c.inMemory("one"))
        assertTrue(c.inMemory("two") == true)
        assertSame(first.pixels, c.get("two").pixels)
    }

    @Test fun cannotPurgeColdFileIfTotalLowerRankedBytesAreInsufficient() {
        space = 7600
        val c = store()
        c.get("cold", false)
        c.get("hot")
        c.get("hot")
        c.obtain("large", "home", 230, { true }) { IntArray(230) }
        assertNull(c.inMemory("large"))
        assertNotNull(c.inMemory("cold"))
        assertNotNull(c.inMemory("hot"))
    }

    @Test fun largeCandidateCannotDisplaceMoreValuableGroup() {
        space = 7600L
        val c = store()
        c.get("a", false)
        c.get("b", false)
        c.obtain("large", "home", 240, { true }) { IntArray(240) }
        assertNull(c.inMemory("large"))
        assertNotNull(c.inMemory("a"))
        assertNotNull(c.inMemory("b"))
    }

    @Test fun startupMatchesParentGalaxyOnSegmentBoundaries() {
        val c = store()
        c.get("sky:nearest", false, "chart:group/9/g1")
        c.get("sky:similar", false, "chart:group/9/g10")
        now += 3 * 86_400_000L
        val reopened = store("chart:group/9/g1/s4")
        assertEquals(false, reopened.inMemory("sky:nearest"))
        assertNull(reopened.inMemory("sky:similar"))
    }

    @Test fun failedBackupAndBackpressurePreserveImmediateUseWithoutFalseMembership() {
        val tasks = mutableListOf<Runnable>()
        val c = store(bytes = 8192, writer = Executor { tasks.add(it) })
        repeat(6) { assertEquals("bake", c.get("p$it").source) }
        assertEquals(4, tasks.size)
        assertNull(c.inMemory("p0"))
        space = 0
        tasks.toList().forEach { it.run() }
        assertNull(c.inMemory("p0"))
        assertEquals("ram", c.get("p0").source)
        space = 500000
        tasks.last().run()
        assertEquals(true, c.inMemory("p0"))
    }

    @Test fun diskOnlyRestoreAndDamagedPayloadRebakesAtOriginalPrecision() {
        val c = store(bytes = 512)
        c.get("hot")
        c.get("hot")
        val cold = c.get("cold", false)
        assertEquals(true, c.inMemory("hot"))
        assertEquals(false, c.inMemory("cold"))
        c.trim()
        assertArrayEquals(cold.pixels, c.get("cold").pixels)
        c.trim()
        for (f in tmp.root.listFiles()!!.filter { it.extension == "argb" }) {
            val payload = f.readBytes()
            payload[payload.lastIndex] = payload.last().inc()
            f.writeBytes(payload)
        }
        assertEquals("bake", c.get("cold").source)
        assertEquals("disk", store().get("cold").source)
    }

    @Test fun minuteSnapshotsProtectCurrentSystemAndIgnoreStaleRamFlags() {
        val c = store()
        c.get("near", false)
        c.get("remote", false, "far")
        c.get("popular", false, "far")
        c.touch("popular")
        now += 2_000
        assertFalse(c.maintain())
        assertFalse(tmp.root.resolve("heat.bin").exists())
        now += 58_000
        assertTrue(c.maintain())
        assertTrue(SkinHeatSnapshot(tmp.root).read(3).values.any { it.inMemory })
        now += 3 * 86_400_000L
        val fresh = store()
        assertNull(fresh.inMemory("remote"))
        assertEquals(false, fresh.inMemory("near"))
        assertEquals(false, fresh.inMemory("popular"))
        assertEquals("disk", fresh.get("popular").source)
    }

    @Test fun corruptSnapshotAndPartialWriteNeverDestroyUnrelatedFiles() {
        store().get("test")
        val folder = tmp.root
        val partial = folder.resolve("0".repeat(64) + ".tmp").apply { writeText("partial") }
        val other = folder.resolve("other.tmp").apply { writeText("saved") }
        folder.resolve("heat.bin").writeBytes(ByteArray(99))
        assertEquals("disk", store().get("test").source)
        assertFalse(partial.exists())
        assertEquals("saved", other.readText())
    }

    @Test fun generatedSystemIdAndBothProjectionsRoundTripWithoutChangingPixels() {
        val system = PlanetarySystemSources.systemOf("chart:group/1014/g0/s4")
        val planet = PlanetLanding.bodyScaleOf(system.planets[1])
        val field = TerrainHeightField.forBody(planet)
        val recipe = skinRecipe(field, planet)
        assertNotEquals(recipe, skinRecipe(field, planet.copy(radiusM = planet.radiusM + 1)))
        val original = BodySkinAtlasBake.bake(field, planet, 16)
        val eq = BodySkinAtlasBake.bakeEquirect(field, planet, 32, 16)
        val cache = store()
        for ((key, argb) in listOf("cube:16:$recipe" to original.pixels, "eq:32x16:$recipe" to eq.pixels)) {
            cache.obtain(key, system.id, argb.size, { true }) { argb }
            val cold = store(system.id).obtain(key, system.id, argb.size, { true }) { error("rebake") }
            assertEquals("disk", cold.source)
            assertArrayEquals(argb, cold.pixels)
        }
    }
}
