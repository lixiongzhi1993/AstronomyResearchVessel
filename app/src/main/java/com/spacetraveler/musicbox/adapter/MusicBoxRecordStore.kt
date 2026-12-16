package com.spacetraveler.musicbox.adapter

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.spacetraveler.musicbox.CollectedBody
import com.spacetraveler.musicbox.body.BodyBakeKey
import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.body.BodyRelief
import com.spacetraveler.musicbox.body.BodyRing
import com.spacetraveler.musicbox.record.RecordBuildStage
import com.spacetraveler.musicbox.record.RecordContainer
import com.spacetraveler.musicbox.record.RecordEntry
import com.spacetraveler.musicbox.record.RecordLayout
import com.spacetraveler.musicbox.record.RecordLineageEntry
import com.spacetraveler.musicbox.record.RecordManifest
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import com.spacetraveler.musicbox.record.RecordPlaybackState
import com.spacetraveler.musicbox.record.RecordPlaybackStateCodec
import com.spacetraveler.musicbox.record.RecordSurface
import com.spacetraveler.musicbox.record.RecordWriteSpec
import com.spacetraveler.musicbox.track.TrackCandidate
import com.spacetraveler.musicbox.track.TrackImportRules
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID

/**
 * 唱片文件的**读写适配**（唯一碰真实文件的地方）。
 *
 * ## 分层
 *
 * | 层 | 做什么 |
 * | --- | --- |
 * | 领域 `record/RecordLayout` | 算偏移、算清单与 footer（纯函数，JVM 可测） |
 * | 本类 | 按偏移**流式**写 / 读、算 SHA-256、解包音轨、读音频元数据 |
 *
 * 流式是硬要求：500 MiB 的唱片如果先读成 `ByteArray` 再拼，模拟器上必然 OOM。
 * 写的时候一遍过（封面 → 各条目 → 清单 → footer），哈希同步算，不二次读。
 *
 * ## 文件放哪
 *
 * `filesDir/musicbox/records/<recordId>.jpg`：
 * - 扩展名是 `.jpg`，文件管理器会按图片给缩略图（容器开头就是合法 JPEG）；
 * - 放在应用私有目录，卸载即清；导出 / 赠予走 `MediaStore`（后续切片）。
 */
class MusicBoxRecordStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val resolver: ContentResolver get() = appContext.contentResolver

    internal val surfaces = BodySurfaceBaker(appContext)

    /** 只缓存可重新生成的封面。颜色和高度属于收藏档案。 */
    private val bakeCache: BodyBakeCache = BodyBakeCache(File(appContext.filesDir, BAKE_DIR))

    /** 唱片目录（不存在时创建）。 */
    fun recordsDir(): File =
        File(appContext.filesDir, RECORDS_DIR).apply { if (!exists()) mkdirs() }

    /** 一张唱片的文件（**不保证存在**）。 */
    fun recordFile(recordId: String): File = File(recordsDir(), "$recordId.jpg")

    /** APK 内只读唱片不落第二份。每次读取由 AssetManager 定位到资源自身的起点。 */
    private val earthInput by lazy {
        runCatching {
            val length = appContext.assets.openFd(EarthRecord.ASSET).use { it.length }
            RecordInput(length) { appContext.assets.open(EarthRecord.ASSET, android.content.res.AssetManager.ACCESS_RANDOM) }
        }.onFailure { Log.w(TAG, "MUSICBOX: 无法打开地球示例唱片", it) }.getOrNull()
    }

    /** 预设只允许本地修改播放模式，清单与原始文件仍由安装包提供。 */
    private val presetModes by lazy { appContext.getSharedPreferences("musicbox-preset-modes", Context.MODE_PRIVATE) }

    private fun inputOf(recordId: String): RecordInput? =
        if (recordId == EarthRecord.ID) earthInput else recordFile(recordId).takeIf { it.isFile }?.let(::RecordInput)

    /** 列表与调试摘要共用的完整容器字节数。 */
    internal fun lengthOf(recordId: String): Long = inputOf(recordId)?.length ?: 0L

    /** 解包音轨的缓存目录（按唱片 id 隔离）。 */
    private fun unpackDir(recordId: String): File =
        File(appContext.cacheDir, "musicbox/$recordId").apply { if (!exists()) mkdirs() }

    /** 已生成唱片 id 列表（按文件名，不含 `manifest` 细节）。 */
    fun recordIds(): List<String> =
        recordsDir().listFiles()
            ?.filter { it.isFile && it.name.endsWith(".jpg") }
            ?.map { it.name.removeSuffix(".jpg") }
            ?: emptyList()

    /** 删除一张唱片文件（库里挂着的引用由 `CelestialLibrary` 负责摘）。 */
    fun delete(recordId: String): Boolean {
        unpackDir(recordId).deleteRecursively()
        if (recordId == EarthRecord.ID) {
            // 删除后若立刻退出，异步写可能留下上一次的播放模式。
            return presetModes.edit().remove(recordId).commit()
        }
        return recordFile(recordId).delete()
    }

    // ---- 音轨导入 ----

    /**
     * 读一首选中音频的元数据（**不读音频字节**）。
     *
     * @param uri 系统文件选择器 / MediaStore 给的地址
     * @return 元数据；读不到（不是音频 / 权限丢失 / 文件消失）返回 `null`
     */
    fun candidateOf(uri: Uri): TrackCandidate? {
        val displayName = displayNameOf(uri) ?: uri.lastPathSegment ?: ""
        val size = sizeOf(uri) ?: 0L
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        val durationMs = durationOf(uri)
        if (size <= 0L) return null
        val extension = TrackImportRules.audioExtensionOf(displayName, mime)
        val candidate = TrackCandidate(
            sourceUri = uri.toString(),
            displayName = displayName,
            title = "",
            durationMs = durationMs,
            sizeBytes = size,
            mimeType = mime,
            extension = extension,
        )
        return if (TrackImportRules.isAudio(candidate)) candidate else null
    }

    /**
     * 读一首**设备路径**音频的元数据（调试通道用：模拟器没有文件选择器）。
     *
     * @param path 设备上的绝对路径（例如 `/sdcard/Music/demo.wav`）
     */
    fun candidateOfPath(path: String): TrackCandidate? {
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val displayName = file.name
        val extension = TrackImportRules.audioExtensionOf(displayName, null)
        val candidate = TrackCandidate(
            sourceUri = file.absolutePath,
            displayName = displayName,
            title = "",
            durationMs = durationOfPath(path),
            sizeBytes = file.length(),
            mimeType = "",
            extension = extension,
        )
        return if (TrackImportRules.isAudio(candidate)) candidate else null
    }

    private fun displayNameOf(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun sizeOf(uri: Uri): Long? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }.getOrNull()

    private fun durationOf(uri: Uri): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(0L)

    private fun durationOfPath(path: String): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(0L)

    // ---- 生成唱片 ----

    /** 生成结果。 */
    sealed interface BuildResult {
        /**
         * 成功。
         *
         * @param file 落盘文件
         * @param manifest 已写入的清单（可直接挂进库里）
         */
        data class Ok(val file: File, val manifest: RecordManifest) : BuildResult

        /**
         * 失败。
         *
         * @param reason 类型化原因（UI 文案键）
         * @param detail 给日志的细节
         */
        data class Failed(val reason: Reason, val detail: String = "") : BuildResult
    }

    /** 生成失败原因。 */
    enum class Reason {
        SPECIAL_BODY,
        /** 曲目列表不通过规则（0 首 / >10 首 / 非音频 / 超 500 MiB）。 */
        TRACKS_REJECTED,

        /** 容器排布被拒（缺档案 / 条目非法 / 清单溢出）。 */
        LAYOUT_REJECTED,

        /** 写文件失败（空间不足 / IO）。 */
        WRITE_FAILED,

        /** 源音频读不出来（URI 失效 / 权限丢失）。 */
        SOURCE_FAILED,

        /** 写完后自检没过（结构 / CRC / 内容哈希）。 */
        VERIFY_FAILED,

        /**
         * 未预期的异常（不是上面任何一种类型化原因）。
         *
         * 存在理由：生成跑在 `Dispatchers.Main` 的协程里，异常一旦逃出去就是**进程闪退**；
         * 调用方（`MusicBoxSystem`）会把它包成这一档，界面照样能显示"生成失败"而不是消失。
         */
        UNEXPECTED,
    }

    /**
     * 生成一张唱片（阻塞 IO；调用方必须在后台线程）。
     *
     * @param recordId 本机唱片 id（调用方生成，便于失败时清理）
     * @param displayName 天体展示名（封面名字）
     * @param descriptor 天体档案（会写进 `body.json`，**含 size 档位**）
     * @param body 库内天体（提供 fingerprint）
     * @param tracks 待打包曲目（顺序即 `tracks/NN` 顺序）
     * @param mode 播放模式
     * @param playerId 谱系里的操作者 id
     * @param playerName 操作者展示名
     */
    fun build(
        recordId: String,
        displayName: String,
        descriptor: BodyDescriptor,
        body: CollectedBody,
        tracks: List<TrackCandidate>,
        mode: RecordPlaybackMode,
        playerId: String,
        playerName: String,
        nowMs: Long = System.currentTimeMillis(),
        onStage: (RecordBuildStage) -> Unit = {},
    ): BuildResult {
        if (!body.canMakeRecord || !descriptor.canMakeRecord) {
            return BuildResult.Failed(Reason.SPECIAL_BODY, "特殊天体无法制作唱片")
        }
        onStage(RecordBuildStage.PREPARING)
        val rejection = TrackImportRules.rejectBuilding(tracks)
        if (rejection != null) return BuildResult.Failed(Reason.TRACKS_REJECTED, rejection.name)
        val playback = RecordPlaybackState(
            mode = mode,
            trackIndex = 0,
            seekMs = 0L,
            playing = false,
            updatedAtMs = nowMs,
        )
        val playbackBytes = RecordPlaybackStateCodec.encode(playback).toByteArray(Charsets.UTF_8)
        // 分阶段计时：40 MB 音轨的唱片在模拟器上实测 47–67 s（2026-12-08），
        // 没有分段读数就只能猜是"光栅慢"还是"写盘慢"（见 BUG-0319 的排查记录）。
        val bakeStartMs = System.currentTimeMillis()
        onStage(RecordBuildStage.BAKING_ALBEDO)
        val surface = runCatching { surfaces.snapshot(descriptor) }.getOrElse {
            return BuildResult.Failed(Reason.WRITE_FAILED, "视差贴图生成失败：${it.message}")
        }
        onStage(RecordBuildStage.BAKING_COVER)
        // 同一配方可装载不同的离线全球图。封面缓存按实际像素哈希隔离。
        val coverKey = BodyBakeKey.icon(
            descriptor.appearance, BodyBakeSpec.RECIPE_VERSION, COVER_SIZE, surface.albedoHash, surface.ring,
        )
        val coverBytes = bakeCache.iconJpeg(coverKey) {
            encodeJpeg(BodySurfaceBaker.icon(descriptor, surface, COVER_SIZE), COVER_SIZE, COVER_SIZE)
        } ?: return BuildResult.Failed(Reason.WRITE_FAILED, "封面编码失败")
        val bodyBytes = BodyDescriptorCodec.encode(surface.archive(descriptor, coverBytes)).toByteArray()
        val bakeMs = System.currentTimeMillis() - bakeStartMs
        // 源音频的**真实**长度：清单里的 offset/length 必须与写入字节一致，
        // 用候选对象的 sizeBytes 会在"文件被替换 / URI 报告大小不准"时写出越界条目。
        onStage(RecordBuildStage.READING_SOURCE)
        val sourceStartMs = System.currentTimeMillis()
        val sourceLengths = tracks.map { sourceLength(it) ?: return BuildResult.Failed(Reason.SOURCE_FAILED, it.displayName) }
        val sourceMs = System.currentTimeMillis() - sourceStartMs
        val payloadBytes = mapOf(
            RecordLayout.BODY_ENTRY to bodyBytes,
            RecordLayout.ALBEDO_ENTRY to surface.albedo,
            RecordLayout.HEIGHT_ENTRY to surface.height,
            RecordLayout.PLAYBACK_ENTRY to playbackBytes,
        )
        val entrySpecs = payloadBytes.map { (name, bytes) ->
            RecordLayout.EntrySpec(name, bytes.size.toLong())
        }.toMutableList()
        tracks.forEachIndexed { index, track ->
            entrySpecs += RecordLayout.EntrySpec(
                name = com.spacetraveler.musicbox.record.RecordLimits.trackEntryName(index + 1, track.extension),
                length = sourceLengths[index],
                title = track.label.take(com.spacetraveler.musicbox.record.RecordLimits.MAX_TITLE_LENGTH),
                durationMs = track.durationMs.takeIf { it > 0L },
            )
        }
        val lineage = listOf(
            RecordLineageEntry(
                action = RecordLineageEntry.ACTION_CREATE,
                playerId = playerId,
                playerDisplayName = playerName,
                atMs = nowMs,
                note = displayName,
            ),
        )
        fun spec(hash: String) = RecordWriteSpec(
            recordId = recordId,
            originRecordId = recordId,
            displayName = displayName,
            bodyFingerprint = body.fingerprint,
            contentHash = hash,
            coverLength = coverBytes.size.toLong(),
            entries = entrySpecs,
            mode = mode,
            createdAtMs = nowMs,
            lineage = lineage,
        )
        // 第一遍只为了拿"排序后的条目顺序"，哈希留空（清单此时不落盘）
        val dryRun = RecordLayout.plan(spec(""))
        if (dryRun is RecordLayout.Result.Rejected) {
            return BuildResult.Failed(Reason.LAYOUT_REJECTED, "${dryRun.reason}:${dryRun.detail}")
        }
        val ordered = (dryRun as RecordLayout.Result.Ok).entries
        val target = recordFile(recordId)
        val digest = MessageDigest.getInstance("SHA-256")
        onStage(RecordBuildStage.WRITING)
        val writeStartMs = System.currentTimeMillis()
        val written = runCatching {
            RandomAccessFile(target, "rw").use { file ->
                file.setLength(0L)
                file.write(coverBytes)
                digest.update(coverBytes)
                ordered.forEach { entry ->
                    val inline = payloadBytes[entry.name]
                    if (inline != null) {
                        file.write(inline)
                        digest.update(inline)
                    } else {
                        val trackIndex = trackIndexOf(entry, ordered)
                        if (trackIndex == null) error("未知条目 ${entry.name}")
                        if (!copySource(tracks[trackIndex], file, digest)) error("读源失败 ${entry.name}")
                    }
                }
                val hash = hex(digest.digest())
                val finalPlan = RecordLayout.plan(spec(hash))
                if (finalPlan is RecordLayout.Result.Rejected) error("${finalPlan.reason}:${finalPlan.detail}")
                val ok = finalPlan as RecordLayout.Result.Ok
                // 写完 payload 后才写清单 + footer：哈希必须覆盖真实字节
                file.write(ok.manifestBytes)
                val padding = RecordContainer.MANIFEST_CAPACITY - ok.manifestBytes.size
                if (padding > 0) file.write(ByteArray(padding))
                file.write(ok.footerBytes)
                if (file.length() != ok.totalBytes) error("文件长度 ${file.length()} != 规划 ${ok.totalBytes}")
                ok.manifest
            }
        }.getOrElse { error ->
            Log.w(TAG, "MUSICBOX: 写唱片失败 $recordId -> ${error.message}")
            runCatching { target.delete() }
            return BuildResult.Failed(Reason.WRITE_FAILED, error.message.orEmpty())
        }
        val writeMs = System.currentTimeMillis() - writeStartMs
        val verifyStartMs = System.currentTimeMillis()
        onStage(RecordBuildStage.VERIFYING)
        val verify = verifyFile(target)
        if (verify != null) {
            runCatching { target.delete() }
            return BuildResult.Failed(Reason.VERIFY_FAILED, verify)
        }
        Log.i(
            TAG,
            "MUSICBOX: 唱片已生成 $recordId ${target.length()} 字节 ${tracks.size} 首 " +
                "mode=$mode tier=${descriptor.size.tier}",
        )
        // 分阶段读数：光栅（albedo+封面）/ 读源 / 写盘 / 校验，四处合计即一次生成的真实耗时。
        Log.i(
            TAG,
            "MUSICBOX: 生成分段 $recordId 光栅=${bakeMs}ms 读源=${sourceMs}ms " +
                "写盘=${writeMs}ms 校验=${System.currentTimeMillis() - verifyStartMs}ms",
        )
        return BuildResult.Ok(target, written)
    }

    /** 生成后自检：走与外来回读**同一条**门禁（结构 / CRC / 内容哈希）。 */
    private fun verifyFile(file: File): String? {
        val source = RecordInput(file)
        return when (val result = com.spacetraveler.musicbox.record.RecordImportGuard.inspect(source)) {
            is com.spacetraveler.musicbox.record.RecordImportGuard.Result.Accepted -> null
            is com.spacetraveler.musicbox.record.RecordImportGuard.Result.Rejected ->
                "${result.reason}:${result.detail}"
        }
    }

    /** 仅按清单读取图像条目，不在切换尺寸时解包、扫描音轨。v1 从原图补出相对高度。 */
    internal fun surfaceOf(recordId: String?, descriptor: BodyDescriptor): RecordSurface {
        if (recordId != null) {
            runCatching { embeddedSurface(recordId, descriptor.identity.fingerprint) }
                .onFailure { Log.w(TAG, "MUSICBOX: 内嵌贴图无法读取 $recordId", it) }
                .getOrNull()?.let { return surfaces.withLegacyRing(descriptor, it) }
        }
        return surfaces.snapshot(descriptor)
    }

    /** 本地配方缺失时仍可凭唱片本身恢复。只读小档案，像素在工作线程按需加载。 */
    internal fun archivedDescriptor(recordId: String, key: String): BodyDescriptor? {
        val manifest = manifestOf(recordId) ?: return null
        if (manifest.bodyFingerprint != key) return null
        return readDescriptor(inputOf(recordId) ?: return null, manifest)
    }

    private fun readDescriptor(file: RecordInput, manifest: RecordManifest): BodyDescriptor? {
        val entry = manifest.entry(RecordLayout.BODY_ENTRY) ?: return null
        if (entry.length !in 1L..RecordSurface.MAX_DESCRIPTOR_BYTES.toLong()) return null
        val bytes = file.read(entry.offset, entry.length.toInt()) ?: return null
        return BodyDescriptorCodec.decode(bytes.toString(Charsets.UTF_8))
            ?.takeIf { it.identity.fingerprint == manifest.bodyFingerprint }
    }

    private fun embeddedSurface(recordId: String, key: String): RecordSurface? {
        val manifest = manifestOf(recordId) ?: return null
        if (manifest.bodyFingerprint != key) return null
        val file = inputOf(recordId) ?: return null
        fun load(name: String, limit: Int): ByteArray? {
            val entry = manifest.entry(name) ?: return null
            if (entry.length !in 1L..limit.toLong()) return null
            return file.read(entry.offset, entry.length.toInt())
        }
        val archived = readDescriptor(file, manifest) ?: return null
        if (archived.bake.recipeVersion >= 2) return RecordSurface.read(archived, ::load)
        val png = load(RecordLayout.ALBEDO_ENTRY, RecordSurface.MAX_LEGACY_PNG_BYTES) ?: return null
        val width = RecordSurface.pngWidth(png) ?: return null
        val colors = BodySurfaceBaker.decodeAlbedo(png, BodyRelief.WIDTH)
        val height = BodyRelief.fromColor(colors, BodyRelief.WIDTH)
        return RecordSurface(png, height, width, BodyRing.fromDescriptor(archived))
    }

    // ---- 读唱片 / 解包音轨 ----

    /**
     * 解包一张唱片的音轨到缓存目录，并按清单顺序返回。
     *
     * @return 音轨列表（可能为空 = 文件读不出来）；调用方据此决定"能不能播"
     */
    fun unpackTracks(recordId: String): List<UnpackedTrack> {
        val input = inputOf(recordId) ?: return emptyList()
        val manifest = input.manifest() ?: return emptyList()
        val dir = unpackDir(recordId)
        return runCatching {
            val buffer = ByteArray(COPY_BUFFER)
            manifest.tracks().map { entry ->
                val target = File(dir, entry.name.replace('/', '_'))
                input.unpack(entry, target, buffer)
                UnpackedTrack(
                    name = entry.name,
                    title = entry.title.orEmpty(),
                    durationMs = entry.durationMs ?: 0L,
                    absolutePath = target.absolutePath,
                )
            }
        }.onFailure { Log.w(TAG, "MUSICBOX: 解包音轨失败 $recordId -> ${it.message}") }.getOrDefault(emptyList())
    }

    /** 读一张唱片的清单（不校验内容哈希；用于列表与调试读数）。 */
    fun manifestOf(recordId: String): RecordManifest? {
        val manifest = inputOf(recordId)?.manifest()?.takeIf { it.recordId == recordId } ?: return null
        if (recordId != EarthRecord.ID) return manifest
        val saved = presetModes.getString(recordId, null) ?: return manifest
        val mode = RecordPlaybackMode.entries.firstOrNull { it.name == saved } ?: return manifest
        return manifest.copy(mode = mode)
    }

    /**
     * **原地重写清单**（只改身份 / 模式 / 谱系这类小字段）。
     *
     * ## 为什么可以原地改而不动 payload
     *
     * 内容哈希只覆盖"封面 + 各条目字节"，**不覆盖清单本身**（见设计 §5.3）。
     * 偏移与长度都没变，所以改一个模式的枚举名不会让哈希失效 —— 这是"清单放独立
     * 固定 32 KiB 区"换来的能力：改一个字节不用重写几百兆。
     *
     * @param recordId 唱片 id
     * @param transform 旧清单 → 新清单（调用方只该改 mode / displayName / lineage）
     * @return 新清单；文件不存在 / 新清单超容量返回 `null`
     */
    fun updateManifest(
        recordId: String,
        transform: (RecordManifest) -> RecordManifest,
    ): RecordManifest? {
        if (recordId == EarthRecord.ID) {
            val current = manifestOf(recordId) ?: return null
            val next = transform(current)
            if (next != current.copy(mode = next.mode)) return null
            return next.takeIf { presetModes.edit().putString(recordId, next.mode.name).commit() }
        }
        val file = recordFile(recordId)
        if (!file.isFile) return null
        return runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val length = raf.length()
                val footerBytes = ByteArray(RecordContainer.FOOTER_SIZE)
                raf.seek(length - RecordContainer.FOOTER_SIZE)
                raf.readFully(footerBytes)
                val footer = RecordContainer.decodeFooter(footerBytes) ?: return null
                val manifestBytes = ByteArray(footer.manifestLength)
                raf.seek(footer.manifestOffset)
                raf.readFully(manifestBytes)
                val manifest = com.spacetraveler.musicbox.record.RecordManifestCodec
                    .decode(manifestBytes.toString(Charsets.UTF_8)) ?: return null
                val next = transform(manifest)
                val nextBytes = com.spacetraveler.musicbox.record.RecordManifestCodec
                    .encode(next).toByteArray(Charsets.UTF_8)
                if (nextBytes.size > footer.manifestCapacity) {
                    Log.w(TAG, "MUSICBOX: 新清单超容量 ${nextBytes.size}")
                    return null
                }
                val nextFooter = footer.copy(manifestLength = nextBytes.size)
                val nextFooterBytes = RecordContainer.encodeFooter(nextFooter, nextBytes)
                raf.seek(footer.manifestOffset)
                raf.write(nextBytes)
                val padding = footer.manifestCapacity - nextBytes.size
                if (padding > 0) raf.write(ByteArray(padding))
                raf.write(nextFooterBytes)
                next
            }
        }.onFailure { Log.w(TAG, "MUSICBOX: 重写清单失败 $recordId -> ${it.message}") }.getOrNull()
    }

    /** 读文件里记录的播放状态；缺 `playback.json` 或损坏时返回 `null`。 */
    fun playbackStateOf(recordId: String): RecordPlaybackState? {
        val input = inputOf(recordId) ?: return null
        val entry = input.manifest()?.entry(RecordPlaybackState.ENTRY_NAME) ?: return null
        if (entry.length !in 1L..RecordContainer.MANIFEST_CAPACITY.toLong()) return null
        val bytes = input.read(entry.offset, entry.length.toInt()) ?: return null
        return RecordPlaybackStateCodec.decode(bytes.toString(Charsets.UTF_8))
    }

    /** 一首已解包的音轨。 */
    data class UnpackedTrack(
        val name: String,
        val title: String,
        val durationMs: Long,
        val absolutePath: String,
    )

    // ---- 内部 ----

    private fun trackIndexOf(entry: RecordEntry, ordered: List<RecordEntry>): Int? {
        val index = ordered.indexOfFirst { it.name == entry.name }
        if (index < 0) return null
        val trackOrdinal = ordered.take(index).count { it.isTrack }
        return if (entry.isTrack) trackOrdinal else null
    }

    private fun sourceLength(track: TrackCandidate): Long? = runCatching {
        val uri = track.sourceUri
        if (uri.startsWith("content://")) {
            sizeOf(Uri.parse(uri))
        } else {
            File(uri).takeIf { it.isFile }?.length()
        }
    }.getOrNull()?.takeIf { it > 0L }

    /** 把一首源音频流式写进容器，并把字节喂给哈希。 */
    private fun copySource(track: TrackCandidate, file: RandomAccessFile, digest: MessageDigest): Boolean =
        runCatching {
            val uri = track.sourceUri
            val input = if (uri.startsWith("content://")) {
                resolver.openInputStream(Uri.parse(uri))
            } else {
                File(uri).inputStream()
            } ?: return false
            input.use { stream ->
                val buffer = ByteArray(COPY_BUFFER)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    file.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                }
            }
            true
        }.getOrDefault(false)

    private fun encodeJpeg(pixels: IntArray, width: Int, height: Int): ByteArray? = runCatching {
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            ByteArrayOutputStream().also { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, COVER_QUALITY, stream))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: JPEG 编码失败 -> ${it.message}") }.getOrNull()

    private fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    companion object {
        /** 应用私有目录下的唱片子目录。 */
        const val RECORDS_DIR: String = "musicbox/records"

        /**
         * 贴图缓存子目录（相对 `filesDir`）。
         *
         * 与唱片文件分开：清缓存不应动唱片，反之亦然。
         */
        private const val BAKE_DIR: String = "musicbox/bake"

        /** 封面边长（像素）：文件管理器缩略图够用，JPEG 约 30–60 KB。 */
        const val COVER_SIZE: Int = 512

        /** 封面 JPEG 质量（0..100）：90 在深色星体上仍能看出大气边缘。 */
        const val COVER_QUALITY: Int = 90

        /** 流式拷贝块大小（1 MiB）。 */
        private const val COPY_BUFFER: Int = 1024 * 1024

        private const val HEX = "0123456789abcdef"

        private const val TAG = "SpaceTraveler"

        /** 生成一个新唱片 id（UUID v4 文本）。 */
        fun newRecordId(): String = UUID.randomUUID().toString()
    }
}
