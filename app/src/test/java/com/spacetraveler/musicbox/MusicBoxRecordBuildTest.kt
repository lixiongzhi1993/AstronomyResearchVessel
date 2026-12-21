package com.spacetraveler.musicbox

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.body.BodyIdentity
import com.spacetraveler.musicbox.body.BodyModelSpec
import com.spacetraveler.musicbox.body.BodyRelief
import com.spacetraveler.musicbox.body.BodyRing
import com.spacetraveler.musicbox.body.BodyBakeKey
import com.spacetraveler.universe.PlanetRings
import com.spacetraveler.musicbox.body.BodySizeTier
import com.spacetraveler.musicbox.record.RecordByteSource
import com.spacetraveler.musicbox.record.RecordContainer
import com.spacetraveler.musicbox.record.RecordImportGuard
import com.spacetraveler.musicbox.record.RecordLayout
import com.spacetraveler.musicbox.record.RecordLineageEntry
import com.spacetraveler.musicbox.record.RecordManifestCodec
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import com.spacetraveler.musicbox.record.RecordPlaybackState
import com.spacetraveler.musicbox.record.RecordPlaybackStateCodec
import com.spacetraveler.musicbox.record.RecordSurface
import com.spacetraveler.musicbox.record.RecordWriteSpec
import com.spacetraveler.musicbox.track.TrackCandidate
import com.spacetraveler.musicbox.track.TrackDraftCodec
import com.spacetraveler.musicbox.track.TrackImportRules
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 唱片打包链路：排布 → 拼字节 → 门禁回读 → 原地改模式。
 *
 * 这一组用例证明的是**产品路径**：平板上点"生成唱片"生成的字节，与外来唱片
 * 导入时走的是同一个 [RecordImportGuard]。任何一处偏移 / 哈希口径写错，
 * 这里会先失败，而不是等玩家导入时才报"文件损坏"。
 */
class MusicBoxRecordBuildTest {

    // ------------------------------------------------------------ 工具

    private fun descriptor(): BodyDescriptor = BodyDescriptor(
        identity = BodyIdentity(
            fingerprint = "abcdefabcdefabcd",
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

    private fun cover(): ByteArray = ByteArray(400).also {
        it[0] = 0xFF.toByte()
        it[1] = 0xD8.toByte()
        it[2] = 0xFF.toByte()
        it[3] = 0xE0.toByte()
        it[it.size - 2] = 0xFF.toByte()
        it[it.size - 1] = 0xD9.toByte()
    }

    private class BytesSource(private val bytes: ByteArray) : RecordByteSource {
        override val length: Long get() = bytes.size.toLong()

        override fun read(offset: Long, count: Int): ByteArray? {
            if (offset < 0 || offset >= bytes.size) return null
            val end = minOf(bytes.size.toLong(), offset + count).toInt()
            return bytes.copyOfRange(offset.toInt(), end)
        }
    }

    /** 按排布把 payload / 清单 / footer 拼成完整文件字节。 */
    private fun assemble(
        plan: RecordLayout.Result.Ok,
        cover: ByteArray,
        payloads: Map<String, ByteArray>,
    ): ByteArray {
        val out = ByteArray(plan.totalBytes.toInt())
        System.arraycopy(cover, 0, out, 0, cover.size)
        plan.entries.forEach { entry ->
            val bytes = payloads[entry.name] ?: return@forEach
            System.arraycopy(bytes, 0, out, entry.offset.toInt(), bytes.size)
        }
        System.arraycopy(plan.manifestBytes, 0, out, plan.payloadEnd.toInt(), plan.manifestBytes.size)
        System.arraycopy(
            plan.footerBytes,
            0,
            out,
            (plan.payloadEnd + RecordContainer.MANIFEST_CAPACITY).toInt(),
            plan.footerBytes.size,
        )
        return out
    }

    private fun buildPlan(surface: RecordSurface? = null, body: BodyDescriptor = descriptor()): Triple<RecordLayout.Result.Ok, Map<String, ByteArray>, ByteArray> {
        val cover = cover()
        val archive = surface?.archive(body, cover) ?: body
        val bodyBytes = BodyDescriptorCodec.encode(archive).toByteArray()
        val albedo = surface?.albedo ?: ByteArray(64) { it.toByte() }
        val playback = RecordPlaybackStateCodec.encode(RecordPlaybackState()).toByteArray()
        val trackA = ByteArray(1024) { (it % 97).toByte() }
        val trackB = ByteArray(512) { (it % 13).toByte() }
        val payloads = mutableMapOf(
            RecordLayout.BODY_ENTRY to bodyBytes,
            RecordLayout.ALBEDO_ENTRY to albedo,
            RecordLayout.PLAYBACK_ENTRY to playback,
            "tracks/01.mp3" to trackA,
            "tracks/02.mp3" to trackB,
        )
        if (surface != null) payloads[RecordLayout.HEIGHT_ENTRY] = surface.height
        // 哈希顺序必须与 `RecordLayout` 排布后的条目顺序一致（非曲目按名、再曲目按名），
        // 因为门禁是按清单顺序流式重算的 —— 这里刻意用它而不是 map 的插入序。
        val orderedNames = payloads.keys.sortedWith(
            compareBy<String> { it.startsWith("tracks/") }.thenBy { it },
        )
        val hash = RecordLayout.contentHashOf(cover, orderedNames.map { payloads.getValue(it) })
        val spec = RecordWriteSpec(
            recordId = "11111111-2222-3333-4444-555555555555",
            originRecordId = "11111111-2222-3333-4444-555555555555",
            displayName = "故乡",
            bodyFingerprint = descriptor().identity.fingerprint,
            contentHash = hash,
            coverLength = cover.size.toLong(),
            entries = payloads.map { (name, bytes) ->
                RecordLayout.EntrySpec(
                    name = name,
                    length = bytes.size.toLong(),
                    title = if (name.startsWith("tracks/")) "曲目 $name" else null,
                    durationMs = if (name.startsWith("tracks/")) 60_000L else null,
                )
            },
            mode = RecordPlaybackMode.PING_PONG_ALL,
            createdAtMs = 1_700_000_000_000L,
            lineage = listOf(
                RecordLineageEntry(RecordLineageEntry.ACTION_CREATE, "player", "旅行者", 1L, "故乡"),
            ),
        )
        val plan = RecordLayout.plan(spec)
        assertTrue("排布被拒：$plan", plan is RecordLayout.Result.Ok)
        return Triple(plan as RecordLayout.Result.Ok, payloads, cover)
    }

    // ------------------------------------------------------------ 用例

    private fun surface(width: Int): RecordSurface {
        // Android JVM 单测没有 Bitmap 编码器，写一张 1 bit 灰度 PNG 作为容器输入。
        val png = ByteArrayOutputStream()
        val writer = DataOutputStream(png)
        writer.writeLong(0x89504e470d0a1a0auL.toLong())
        fun chunk(name: String, data: ByteArray) {
            val content = name.toByteArray() + data
            writer.writeInt(data.size)
            writer.write(content)
            writer.writeInt(CRC32().apply { update(content) }.value.toInt())
        }
        chunk("IHDR", ByteBuffer.allocate(13).putInt(width).putInt(width / 2).put(1).array())
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write(ByteArray((width / 8 + 1) * (width / 2))) }
        chunk("IDAT", compressed.toByteArray())
        chunk("IEND", byteArrayOf())
        return RecordSurface(png.toByteArray(), ByteArray(BodyRelief.SIZE) { it.toByte() }, width)
    }

    @Test
    fun `特殊天体即使有完整音轨也不允许导入成唱片`() {
        for (name in listOf("BLACK_HOLE", "NEUTRON_STAR")) {
            val body = descriptor().let { it.copy(identity = it.identity.copy(bodyClass = name)) }
            val (plan, payloads, cover) = buildPlan(surface(512), body)
            val result = RecordImportGuard.inspect(BytesSource(assemble(plan, cover, payloads)))
            assertEquals(RecordImportGuard.Reason.BAD_BODY, (result as RecordImportGuard.Result.Rejected).reason)
        }
    }

    @Test
    fun `星环图和几何随唱片往返且封面缓存区分星环`() {
        val spec = requireNotNull(PlanetRings.ringSystemOf("土星", 5833678843491123211L))
        val pixels = IntArray(BodyRing.WIDTH * BodyRing.HEIGHT) { 0xffaa4400.toInt() or (it % 256) }
        val ring = BodyRing.capture(spec, pixels)
        val surface = surface(512).let { RecordSurface(it.albedo, it.height, it.width, ring) }
        val (plan, payloads, cover) = buildPlan(surface)
        val bytes = BytesSource(assemble(plan, cover, payloads))
        assertTrue(RecordImportGuard.inspect(bytes) is RecordImportGuard.Result.Accepted)
        val json = payloads.getValue(RecordLayout.BODY_ENTRY).decodeToString()
        val body = requireNotNull(BodyDescriptorCodec.decode(json))
        assertTrue(body.model.hasRingMesh)
        assertEquals(spec, body.rings)
        val restored = RecordSurface.read(body) { name, _ -> payloads[name] }!!
        assertArrayEquals(pixels, restored.ring!!.pixels())
        assertNull(BodyDescriptorCodec.decode(json.replace(ring.argb, "bad")))
        assertTrue(BodyBakeKey.icon(body.appearance, 2, 64, surface.albedoHash) !=
            BodyBakeKey.icon(body.appearance, 2, 64, surface.albedoHash, ring))
        val disc = IntArray(128 * 128) { 0xff112233.toInt() }
        val icon = ring.frame(disc, 128)
        assertEquals(disc.first(), icon[64 * 128 + 64])
        assertTrue(icon.any { (it and 0xffffff00.toInt()) == 0xffaa4400.toInt() })
        assertEquals(0, icon.first())
    }

    @Test
    fun parallaxRoundTripAndCorruption() {
        for (width in listOf(512, 1024)) {
            val surface = surface(width)
            val (plan, payloads, cover) = buildPlan(surface)
            val bytes = assemble(plan, cover, payloads)
            val source = BytesSource(bytes)
            val accepted = RecordImportGuard.inspect(source) as RecordImportGuard.Result.Accepted
            val archive = BodyDescriptorCodec.decode(payloads.getValue(RecordLayout.BODY_ENTRY).decodeToString())!!
            assertEquals(2, archive.bake.recipeVersion)
            assertEquals(width, archive.bake.albedoWidth)
            assertEquals(BodyRelief.WIDTH, archive.model.segments)
            assertEquals(BodyRelief.HEIGHT, archive.model.rings)
            assertNull(RecordSurface.pngWidth(surface.albedo.copyOf(surface.albedo.size - 1)))
            assertEquals(64, archive.bake.iconHash.length)
            val restored = RecordSurface.read(archive) { name, limit ->
                val entry = accepted.manifest.entry(name)!!
                assertTrue(entry.length <= limit)
                source.read(entry.offset, entry.length.toInt())
            }!!
            assertArrayEquals(surface.albedo, restored.albedo)
            assertArrayEquals(surface.height, restored.height)
            for (name in listOf(RecordLayout.HEIGHT_ENTRY, RecordLayout.ALBEDO_ENTRY)) {
                val damaged = bytes.copyOf()
                val at = plan.manifest.entry(name)!!.offset.toInt()
                damaged[at] = (damaged[at].toInt() xor 1).toByte()
                val rejected = RecordImportGuard.inspect(BytesSource(damaged), verifyContentHash = false)
                assertEquals(RecordImportGuard.Reason.BAD_BODY, (rejected as RecordImportGuard.Result.Rejected).reason)
            }
            assertNull(RecordSurface.read(archive) { name, _ -> if (name == RecordLayout.HEIGHT_ENTRY) null else payloads[name] })
            assertNull(RecordSurface.read(archive.copy(bake = archive.bake.copy(heightWidth = 0))) { name, _ -> payloads[name] })
        }
    }

    @Test
    fun `生成的唱片能通过导入门禁`() {
        val (plan, payloads, cover) = buildPlan()
        val bytes = assemble(plan, cover, payloads)
        val result = RecordImportGuard.inspect(BytesSource(bytes))
        assertTrue("门禁拒绝：$result", result is RecordImportGuard.Result.Accepted)
        val accepted = result as RecordImportGuard.Result.Accepted
        assertEquals(2, accepted.manifest.trackCount)
        assertEquals(RecordPlaybackMode.PING_PONG_ALL, accepted.manifest.mode)
        assertEquals("曲目 tracks/01.mp3", accepted.manifest.tracks().first().title)
    }

    @Test
    fun `条目从封面之后连续排布且曲目按序号`() {
        val (plan, _, cover) = buildPlan()
        assertEquals(cover.size.toLong(), plan.entries.first().offset)
        val body = plan.entries.first { it.name == "body.json" }
        val track1 = plan.entries.first { it.name == "tracks/01.mp3" }
        val track2 = plan.entries.first { it.name == "tracks/02.mp3" }
        assertTrue("非曲目必须排在曲目前面", body.offset < track1.offset)
        assertTrue("曲目按名字升序", track1.offset < track2.offset)
    }

    @Test
    fun `缺 body_json 被拒`() {
        val spec = RecordWriteSpec(
            recordId = "11111111-2222-3333-4444-555555555555",
            originRecordId = "11111111-2222-3333-4444-555555555555",
            displayName = "x",
            bodyFingerprint = "f",
            contentHash = "",
            coverLength = 400,
            entries = listOf(RecordLayout.EntrySpec("tracks/01.mp3", 100)),
            mode = RecordPlaybackMode.DEFAULT,
            createdAtMs = 0L,
            lineage = emptyList(),
        )
        val result = RecordLayout.plan(spec)
        assertEquals(RecordLayout.Reason.MISSING_BODY, (result as RecordLayout.Result.Rejected).reason)
    }

    @Test
    fun `十一首被拒`() {
        val entries = mutableListOf(RecordLayout.EntrySpec(RecordLayout.BODY_ENTRY, 10))
        (1..11).forEach { index ->
            entries += RecordLayout.EntrySpec("tracks/%02d.mp3".format(index), 10)
        }
        val spec = RecordWriteSpec(
            recordId = "11111111-2222-3333-4444-555555555555",
            originRecordId = "11111111-2222-3333-4444-555555555555",
            displayName = "x",
            bodyFingerprint = "f",
            contentHash = "",
            coverLength = 400,
            entries = entries,
            mode = RecordPlaybackMode.DEFAULT,
            createdAtMs = 0L,
            lineage = emptyList(),
        )
        val result = RecordLayout.plan(spec)
        assertEquals(RecordLayout.Reason.TOO_MANY_TRACKS, (result as RecordLayout.Result.Rejected).reason)
    }

    @Test
    fun `原地改播放模式后内容哈希仍然通过`() {
        val (plan, payloads, cover) = buildPlan()
        val bytes = assemble(plan, cover, payloads)
        val manifest = plan.manifest.copy(mode = RecordPlaybackMode.SHUFFLE)
        val manifestBytes = RecordManifestCodec.encode(manifest).toByteArray()
        val footer = plan.footer.copy(manifestLength = manifestBytes.size)
        val footerBytes = RecordContainer.encodeFooter(footer, manifestBytes)
        // 只覆写清单区 + footer，payload 一个字节都不动
        System.arraycopy(manifestBytes, 0, bytes, plan.payloadEnd.toInt(), manifestBytes.size)
        val paddingStart = plan.payloadEnd.toInt() + manifestBytes.size
        val paddingEnd = plan.payloadEnd.toInt() + RecordContainer.MANIFEST_CAPACITY
        java.util.Arrays.fill(bytes, paddingStart, paddingEnd, 0)
        System.arraycopy(
            footerBytes,
            0,
            bytes,
            (plan.payloadEnd + RecordContainer.MANIFEST_CAPACITY).toInt(),
            footerBytes.size,
        )
        val result = RecordImportGuard.inspect(BytesSource(bytes))
        assertTrue("改模式后门禁拒绝：$result", result is RecordImportGuard.Result.Accepted)
        assertEquals(
            RecordPlaybackMode.SHUFFLE,
            (result as RecordImportGuard.Result.Accepted).manifest.mode,
        )
    }

    // ------------------------------------------------------- 导入规则

    private fun track(uri: String, size: Long, ext: String = "mp3") =
        TrackCandidate(uri, "$uri.$ext", "", 1000L, size, "audio/mpeg", ext)

    @Test
    fun `导入规则拦住满额_重复_超大与非音频`() {
        val ten = (1..10).map { track("content://$it", 1024L) }
        assertEquals(
            TrackImportRules.Reason.FULL,
            TrackImportRules.rejectAdding(ten, track("content://11", 1024L)),
        )
        assertEquals(
            TrackImportRules.Reason.DUPLICATE,
            TrackImportRules.rejectAdding(listOf(track("content://1", 1024L)), track("content://1", 1024L)),
        )
        assertEquals(
            TrackImportRules.Reason.TOO_LARGE,
            TrackImportRules.rejectAdding(
                listOf(track("content://1", TrackImportRules.MAX_AUDIO_BYTES)),
                track("content://2", 2048L),
            ),
        )
        val text = TrackCandidate("content://x", "a.txt", "", 0L, 10L, "text/plain", "txt")
        assertEquals(TrackImportRules.Reason.NOT_AUDIO, TrackImportRules.rejectAdding(emptyList(), text))
        assertEquals(TrackImportRules.Reason.EMPTY_FILE, TrackImportRules.rejectAdding(emptyList(), track("content://0", 0L)))
    }

    @Test
    fun `草稿编解码往返`() {
        val tracks = listOf(track("content://1", 4096L), track("file:///sdcard/a.wav", 8192L, "wav"))
        val decoded = TrackDraftCodec.decode(TrackDraftCodec.encode(tracks))
        assertEquals(2, decoded.size)
        assertEquals(tracks[0].sourceUri, decoded[0].sourceUri)
        assertEquals(8192L, decoded[1].sizeBytes)
        assertEquals("wav", decoded[1].extension)

        assertEquals(emptyList<TrackCandidate>(), TrackDraftCodec.decode("[]"))
        assertEquals(emptyList<TrackCandidate>(), TrackDraftCodec.decode("不是 json"))
    }

    // --------------------------------------------------- playback.json

    @Test
    fun `播放状态编解码保留模式与位置`() {
        val state = RecordPlaybackState(
            mode = RecordPlaybackMode.SINGLE_LOOP,
            trackIndex = 3,
            seekMs = 12_345L,
            playing = true,
            updatedAtMs = 99L,
        )
        val decoded = RecordPlaybackStateCodec.decode(RecordPlaybackStateCodec.encode(state))
        assertEquals(state, decoded)
        assertNull(RecordPlaybackStateCodec.decode("{\"formatVersion\":99}"))
    }

    // ------------------------------------------------------ 收藏库

    @Test
    fun `收藏库编解码往返且坏条目被跳过`() {
        val body = CollectedBody(
            fingerprint = "abcdefabcdefabcd",
            displayName = "故乡",
            defaultName = "Earth",
            originSystemId = "sol",
            originBodyLabel = "Earth",
            bodyClass = "terrestrial",
            radiusKm = 6371.0,
            seed = 5L,
            collectedAtMs = 123L,
            recordId = "11111111-2222-3333-4444-555555555555",
            size = BodySizeTier.estimate(6371.0, 5L),
        )
        val text = CelestialLibraryCodec.encode(listOf(body))
        val decoded = CelestialLibraryCodec.decode(text)
        assertEquals(1, decoded.size)
        assertEquals(body, decoded[0])

        // 一条缺 fingerprint 的坏记录被跳过，而不是拖垮整库
        val mixed = "[{\"displayName\":\"坏\"}," + text.removePrefix("[").removeSuffix("]") + "]"
        assertEquals(1, CelestialLibraryCodec.decode(mixed).size)
    }

    @Test
    fun `收藏库越界档位被夹取而不是丢记录`() {
        val text = """[{"fingerprint":"f","displayName":"x","defaultName":"x","radiusKm":1.0,"seed":1,"size":{"tier":99,"diameterM":9.9,"source":"seed"}}]"""
        val decoded = CelestialLibraryCodec.decode(text)
        assertEquals(1, decoded.size)
        assertEquals(BodySizeTier.TIER_COUNT - 1, decoded[0].size.tier)
    }

    @Test
    fun `按半径分档与聚焦直径不变式`() {
        val earth = BodySizeTier.estimate(6371.0, 1L)
        assertEquals(BodySizeTier.SOURCE_RADIUS_KM, earth.source)
        assertEquals(BodySizeTier.FOCUSED_DIAMETER_M, BodySizeTier.displayDiameterM(true, earth.diameterM), 1e-6f)
        assertEquals(earth.diameterM, BodySizeTier.displayDiameterM(false, earth.diameterM), 1e-6f)
        assertNotNull(BodySizeTier.estimate(-1.0, 42L))
    }
}
