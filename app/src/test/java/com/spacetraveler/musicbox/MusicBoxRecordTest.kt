package com.spacetraveler.musicbox

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.body.BodyIdentity
import com.spacetraveler.musicbox.body.BodyModelSpec
import com.spacetraveler.musicbox.record.RecordByteSource
import com.spacetraveler.musicbox.record.RecordContainer
import com.spacetraveler.musicbox.record.RecordEntry
import com.spacetraveler.musicbox.record.RecordImportGuard
import com.spacetraveler.musicbox.record.RecordLimits
import com.spacetraveler.musicbox.record.RecordManifest
import com.spacetraveler.musicbox.record.RecordManifestCodec
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * 唱片容器：footer 编解码、CRC、条目越界、外来文件门禁。
 *
 * 所有用例都自己造字节，不落盘、不碰 MediaStore，因此能在 JVM 上精确复现
 * "文件被改过一个字节"这类故障。
 */
class MusicBoxRecordTest {

    // ---------------------------------------------------------------- JSON

    @Test
    fun `json 编解码支持嵌套与转义`() {
        val text = """{"a":[1,2.5,true,false,null,"带\"引号\"与\\反斜杠"],"b":{"c":"换行\n结束"}}"""
        val parsed = JsonCodec.parseObject(text)
        assertNotNull(parsed)
        assertEquals(text.length > 0, true)
        val again = JsonCodec.write(parsed!!)
        val reparsed = JsonCodec.parseObject(again)
        assertNotNull("二次解析失败：$again", reparsed)
        assertEquals(again, JsonCodec.write(reparsed!!))
    }

    @Test
    fun `坏 json 返回 null`() {
        assertNull(JsonCodec.parse("{"))
        assertNull(JsonCodec.parse("[1,]"))
        assertNull(JsonCodec.parse(""))
        assertNull(JsonCodec.parse("{\"a\":}"))
    }

    // ------------------------------------------------------------ 清单

    private fun entry(name: String, offset: Long, length: Long, title: String? = null) =
        RecordEntry(name = name, offset = offset, length = length, title = title, durationMs = 1000L)

    private fun manifest(
        entries: List<RecordEntry>,
        coverLength: Long,
        contentHash: String = "0".repeat(64),
    ) = RecordManifest(
        formatVersion = RecordContainer.FORMAT_VERSION,
        recordId = "11111111-2222-3333-4444-555555555555",
        originRecordId = "11111111-2222-3333-4444-555555555555",
        contentHash = contentHash,
        displayName = "故乡",
        bodyFingerprint = "deadbeefdeadbeef",
        coverOffset = 0L,
        coverLength = coverLength,
        entries = entries,
        mode = RecordPlaybackMode.PING_PONG_ALL,
        createdAtMs = 1_700_000_000_000L,
        lineage = emptyList(),
    )

    @Test
    fun `清单往返保留曲目与模式`() {
        val list = manifest(listOf(entry("body.json", 200, 100), entry("tracks/01.mp3", 300, 5000, "夜航")), 200)
        val decoded = RecordManifestCodec.decode(RecordManifestCodec.encode(list))
        assertNotNull(decoded)
        assertEquals(list.recordId, decoded!!.recordId)
        assertEquals(RecordPlaybackMode.PING_PONG_ALL, decoded.mode)
        assertEquals(2, decoded.entries.size)
        assertEquals("夜航", decoded.entries[1].title)
        assertEquals(1, decoded.trackCount)
    }

    @Test
    fun `清单拒绝超过 10 首的唱片`() {
        val tracks = (1..11).map { index ->
            // 序号从 1 开始；用字符串直接拼是为了绕过 trackEntryName 的 1..10 范围校验
            entry("tracks/%02d.mp3".format(index), 200L + index * 10, 10)
        }
        val text = RecordManifestCodec.encode(manifest(tracks, 200))
        assertNull("11 首必须被拒", RecordManifestCodec.decode(text))
    }

    @Test
    fun `清单拒绝路径穿越的条目名`() {
        val text = RecordManifestCodec.encode(manifest(listOf(entry("../../etc/passwd", 200, 10)), 200))
        assertNull(RecordManifestCodec.decode(text))
    }

    // ------------------------------------------------- crate 数量约束

    @Test
    fun `十首且五百兆以内可以生成`() {
        assertEquals(null, RecordLimits.validate(trackCount = 10, totalBytes = RecordLimits.MAX_TOTAL_BYTES))
    }

    @Test
    fun `十一首或超出五百兆被拒`() {
        assertEquals(
            RecordLimits.RejectReason.TOO_MANY_TRACKS,
            RecordLimits.validate(trackCount = 11, totalBytes = 1024),
        )
        assertEquals(
            RecordLimits.RejectReason.TOO_LARGE,
            RecordLimits.validate(trackCount = 1, totalBytes = RecordLimits.MAX_TOTAL_BYTES + 1),
        )
    }

    // ------------------------------------------------------------- footer

    @Test
    fun `footer 往返`() {
        val manifestBytes = """{"ok":true}""".toByteArray()
        val footer = RecordContainer.Footer(
            formatVersion = RecordContainer.FORMAT_VERSION,
            manifestOffset = 4096L,
            manifestLength = manifestBytes.size,
            manifestCapacity = RecordContainer.MANIFEST_CAPACITY,
            payloadEnd = 4096L,
            recordId = "11111111-2222-3333-4444-555555555555",
            originRecordId = "99999999-8888-7777-6666-555555555555",
        )
        val bytes = RecordContainer.encodeFooter(footer, manifestBytes)
        assertEquals(RecordContainer.FOOTER_SIZE, bytes.size)
        val decoded = RecordContainer.decodeFooter(bytes)
        assertNotNull(decoded)
        assertEquals(footer, decoded)
        assertTrue(RecordContainer.verifyChecksum(bytes, manifestBytes))
    }

    @Test
    fun `改一个字节 CRC 就失配`() {
        val manifestBytes = """{"a":1}""".toByteArray()
        val footer = RecordContainer.Footer(
            formatVersion = 1,
            manifestOffset = 512L,
            manifestLength = manifestBytes.size,
            manifestCapacity = RecordContainer.MANIFEST_CAPACITY,
            payloadEnd = 512L,
            recordId = "11111111-2222-3333-4444-555555555555",
            originRecordId = "11111111-2222-3333-4444-555555555555",
        )
        val bytes = RecordContainer.encodeFooter(footer, manifestBytes)
        val tampered = manifestBytes.copyOf()
        tampered[0] = (tampered[0] + 1).toByte()
        assertTrue(!RecordContainer.verifyChecksum(bytes, tampered))
    }

    @Test
    fun `魔数不对直接判坏 footer`() {
        val bytes = ByteArray(RecordContainer.FOOTER_SIZE) { 0x41 }
        assertNull(RecordContainer.decodeFooter(bytes))
    }

    @Test
    fun `条目重叠被拒`() {
        val overlapping = listOf(entry("a", 300, 100), entry("b", 350, 100))
        assertEquals("b", RecordContainer.verifyEntries(overlapping, payloadEnd = 1000, coverLength = 200))
        val ok = listOf(entry("a", 300, 100), entry("b", 400, 100))
        assertNull(RecordContainer.verifyEntries(ok, payloadEnd = 1000, coverLength = 200))
    }

    // -------------------------------------------------------------- 门禁

    /** 上一次 [buildValidRecord] 里音轨的起始偏移（供"改一个字节"用例定位）。 */
    private var lastTrackOffset: Int = 0

    /** 一份内存里的合法唱片（封面 + body.json + 一首音轨 + 清单 + footer）。 */
    private fun buildValidRecord(): ByteArray {
        val cover = ByteArray(300).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xD8.toByte()
            it[2] = 0xFF.toByte()
            it[3] = 0xE0.toByte()
        }
        val descriptor = BodyDescriptor(
            identity = BodyIdentity(
                fingerprint = "deadbeefdeadbeef",
                originSystemId = "sol",
                originBodyLabel = "Earth",
                displayName = "故乡",
                bodyClass = "terrestrial",
                landingClass = "rocky",
                radiusKm = 6371.0,
                collectedAtMs = 0L,
            ),
            appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 5L),
            rings = null,
            model = BodyModelSpec(),
            bake = BodyBakeSpec(recipeVersion = 1), // 旧版唱片没有高度图
        )
        val body = BodyDescriptorCodec.encode(descriptor).toByteArray()
        val track = ByteArray(2048) { (it % 251).toByte() }
        val coverLength = cover.size.toLong()
        val bodyOffset = coverLength
        val trackOffset = bodyOffset + body.size
        lastTrackOffset = trackOffset.toInt()
        val payloadEnd = trackOffset + track.size

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(cover)
        digest.update(body)
        digest.update(track)
        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        val base = manifest(
            entries = listOf(
                entry("body.json", bodyOffset, body.size.toLong()),
                entry("tracks/01.mp3", trackOffset, track.size.toLong(), "第一首"),
            ),
            coverLength = coverLength,
            contentHash = hash,
        )
        val manifestBytes = RecordManifestCodec.encode(base).toByteArray()
        val fileLength = payloadEnd + RecordContainer.MANIFEST_CAPACITY + RecordContainer.FOOTER_SIZE
        val file = ByteArray(fileLength.toInt())
        System.arraycopy(cover, 0, file, 0, cover.size)
        System.arraycopy(body, 0, file, bodyOffset.toInt(), body.size)
        System.arraycopy(track, 0, file, trackOffset.toInt(), track.size)
        System.arraycopy(manifestBytes, 0, file, payloadEnd.toInt(), manifestBytes.size)
        val footer = RecordContainer.Footer(
            formatVersion = RecordContainer.FORMAT_VERSION,
            manifestOffset = payloadEnd,
            manifestLength = manifestBytes.size,
            manifestCapacity = RecordContainer.MANIFEST_CAPACITY,
            payloadEnd = payloadEnd,
            recordId = base.recordId,
            originRecordId = base.originRecordId,
        )
        val footerBytes = RecordContainer.encodeFooter(footer, manifestBytes)
        System.arraycopy(footerBytes, 0, file, fileLength.toInt() - RecordContainer.FOOTER_SIZE, footerBytes.size)
        return file
    }

    private fun sourceOf(bytes: ByteArray) = object : RecordByteSource {
        override val length: Long = bytes.size.toLong()
        override fun read(offset: Long, count: Int): ByteArray? {
            if (offset < 0 || offset > bytes.size) return null
            val end = minOf(bytes.size.toLong(), offset + count).toInt()
            return bytes.copyOfRange(offset.toInt(), end)
        }
    }

    @Test
    fun `合法唱片通过门禁`() {
        val result = RecordImportGuard.inspect(sourceOf(buildValidRecord()))
        assertTrue("应通过，实际 $result", result is RecordImportGuard.Result.Accepted)
    }

    @Test
    fun `音轨被改一个字节则内容哈希不符`() {
        val bytes = buildValidRecord()
        val index = lastTrackOffset + 5
        bytes[index] = (bytes[index] + 7).toByte()
        val result = RecordImportGuard.inspect(sourceOf(bytes))
        assertTrue(result is RecordImportGuard.Result.Rejected)
        val rejected = result as RecordImportGuard.Result.Rejected
        assertEquals(RecordImportGuard.Reason.BAD_CONTENT_HASH, rejected.reason)
    }

    @Test
    fun `封面不是 JPEG 被拒`() {
        val bytes = buildValidRecord()
        bytes[0] = 0x00
        val result = RecordImportGuard.inspect(sourceOf(bytes), verifyContentHash = false)
        assertTrue(result is RecordImportGuard.Result.Rejected)
    }

    @Test
    fun `被截断的文件被拒`() {
        val bytes = buildValidRecord()
        val truncated = bytes.copyOfRange(0, bytes.size - 100)
        val result = RecordImportGuard.inspect(sourceOf(truncated))
        assertTrue(result is RecordImportGuard.Result.Rejected)
    }
}
