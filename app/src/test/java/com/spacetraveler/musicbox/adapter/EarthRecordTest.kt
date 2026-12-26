package com.spacetraveler.musicbox.adapter

import com.spacetraveler.musicbox.CelestialLibrary
import com.spacetraveler.musicbox.CelestialLibraryCodec
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.body.BodyIdentityCodec
import com.spacetraveler.musicbox.collectedBody
import com.spacetraveler.musicbox.record.RecordImportGuard
import com.spacetraveler.musicbox.record.RecordLayout
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import com.spacetraveler.musicbox.record.RecordPlaybackState
import com.spacetraveler.musicbox.record.RecordPlaybackStateCodec
import java.io.File
import java.io.FileInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 对 Gradle 的实际随包产物做回读，覆盖首次收藏、旧库、改名和删除。 */
class EarthRecordTest {
    @get:Rule val cache = TemporaryFolder()

    @Test
    fun earthIsRecognizedByOriginEvenAfterRenameAndDeletion() {
        val earth = EarthRecord.descriptor()
        val body = earth.collectedBody("故乡", 1L, EarthRecord.ID)
        val library = CelestialLibrary()
        assertFalse(EarthRecord.alreadyCollected(library.bodies(), earth))
        library.collect(body)
        assertTrue(EarthRecord.alreadyCollected(library.bodies(), earth))
        assertTrue(library.detachRecord(body.fingerprint))
        val reload = CelestialLibraryCodec.decode(CelestialLibraryCodec.encode(library.bodies()))
        assertEquals(body.copy(recordId = null), reload.single())
        assertTrue(EarthRecord.alreadyCollected(reload, earth))
        val old = body.copy(fingerprint = "legacy", recordId = "player-record")
        assertTrue(EarthRecord.alreadyCollected(listOf(old), earth))
        val namesake = old.copy(displayName = "地球", originBodyLabel = "火星")
        assertFalse(EarthRecord.alreadyCollected(listOf(namesake), earth))
        assertNull(CelestialLibraryCodec.decodeOrNull("[truncated"))
    }

    @Test
    fun packagedRecordMatchesEarthAndEveryOriginalRecording() {
        val file = File(checkNotNull(System.getProperty("musicbox.assets")), EarthRecord.ASSET)
        val source = RecordInput(file)
        val manifest = checkNotNull(source.manifest())
        val accepted = RecordImportGuard.inspect(source) as RecordImportGuard.Result.Accepted
        assertEquals(manifest, accepted.manifest)
        assertEquals(EarthRecord.ID, manifest.recordId)
        assertEquals(10, manifest.trackCount)
        assertEquals(RecordPlaybackMode.DEFAULT, manifest.mode)
        fun text(name: String): String {
            val entry = checkNotNull(manifest.entry(name))
            return checkNotNull(source.read(entry.offset, entry.length.toInt())).toString(Charsets.UTF_8)
        }
        val body = checkNotNull(BodyDescriptorCodec.decode(text(RecordLayout.BODY_ENTRY)))
        assertEquals(EarthRecord.descriptor().identity, body.identity)
        assertEquals(721619L, body.assetSeed)
        assertEquals(3616163428340483055L, body.appearance.seed)
        val cover = checkNotNull(source.read(0, manifest.coverLength.toInt()))
        assertEquals(body.bake.iconHash, BodyIdentityCodec.sha256Hex(cover))
        assertEquals(512, body.bake.iconWidth)
        assertTrue(cover.takeLast(2) == listOf(0xff.toByte(), 0xd9.toByte()))
        assertEquals(RecordPlaybackState.DEFAULT, RecordPlaybackStateCodec.decode(text(RecordLayout.PLAYBACK_ENTRY)))
        val credits = text("credits.md")
        assertTrue(credits.contains("https://creativecommons.org/licenses/by/4.0/"))
        val table = File("../tools/musicbox/earth-tracks.tsv").readLines().filterNot { it.startsWith("#") }
        val buffer = ByteArray(64 * 1024)
        manifest.tracks().forEachIndexed { index, entry ->
            val (relative, duration, sha256) = table[index].split('\t')
            val title = File(relative).nameWithoutExtension
            assertEquals(title, entry.title)
            assertEquals(duration.toLong(), entry.durationMs)
            assertTrue(title.split(" - ").all { it in credits })
            val track = File(cache.root, "track.mp3")
            source.unpack(entry, track, buffer)
            assertEquals(sha256, BodyIdentityCodec.sha256Hex(track.readBytes()))
            assertTrue(track.delete())
        }
    }

    @Test
    fun readsRelativeOffsetsEvenIfStreamSkipsOnlyPartOfTheRequest() {
        val data = cache.newFile().apply { writeText("0123456789") }
        val source = RecordInput(data.length()) {
            object : FileInputStream(data) {
                override fun skip(count: Long): Long = super.skip(minOf(count, 2L))
            }
        }
        assertEquals("789", source.read(7, 3)?.decodeToString())
        assertNull(source.read(7, 4))
        assertNull(source.manifest())
    }
}
