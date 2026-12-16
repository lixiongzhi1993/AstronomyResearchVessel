package com.spacetraveler.musicbox.record

import com.spacetraveler.musicbox.body.BodyIdentityCodec
import java.security.MessageDigest

/**
 * 打包一张唱片所需的**全部输入**（长度已知，内容由适配层流式写）。
 *
 * ## 为什么这里只带"长度"而不带字节
 *
 * 一张唱片可以有 500 MiB。把音频读成 `ByteArray` 再拼容器，会在模拟器上直接 OOM
 * （实测设备进程堆上限足够放不下 500 MiB 的连续数组）。所以：
 *
 * - **领域层**只排布偏移、算清单与 footer（纯函数，JVM 可测）；
 * - **适配层**按排布好的偏移逐块写文件，边写边算 SHA-256。
 *
 * 两端共用同一个 [RecordLayout.EntrySpec] 列表，偏移不会各算一份。
 *
 * @param recordId 本机唱片 id（UUID）
 * @param originRecordId 谱系源头 id（自产 = 自己）
 * @param displayName 封面 / 列表上的天体名
 * @param bodyFingerprint 天体身份摘要（必须与 `body.json` 的 identity 一致）
 * @param contentHash 内容哈希（封面 + 各条目按清单顺序）；由 [RecordLayout.contentHashOf] 或流式写入算出
 * @param coverLength 封面 JPEG 字节数（必须以 `FF D8` 开头、`FF D9` 结尾）
 * @param entries payload 条目（`body.json` / `albedo.png` / `playback.json` / `tracks/NN`）
 * @param mode 播放模式
 * @param createdAtMs 生成时刻
 * @param lineage 谱系（首条应为 `CREATE`）
 */
data class RecordWriteSpec(
    val recordId: String,
    val originRecordId: String,
    val displayName: String,
    val bodyFingerprint: String,
    val contentHash: String,
    val coverLength: Long,
    val entries: List<RecordLayout.EntrySpec>,
    val mode: RecordPlaybackMode,
    val createdAtMs: Long,
    val lineage: List<RecordLineageEntry>,
)

/**
 * 唱片容器的**排布规划**（纯函数）。
 *
 * 它回答三个问题，别的什么都不做：
 * 1. 每个条目落在文件的哪个偏移（起点 = 封面长度，顺序排）；
 * 2. `manifest.json` 与 footer 的字节（包含 CRC32）；
 * 3. 整体是否违反 [RecordLimits]（>10 首 / >500 MiB / 缺 `body.json` / 重名）。
 *
 * 写文件由适配层 `MusicBoxRecordStore` 完成 —— 它按 [Plan.entries] 的偏移流式写，
 * 不会自己算偏移（两处算必然漂移，且漂移的表现是"导入时条目越界"这种难查的错）。
 */
object RecordLayout {

    /**
     * 一个 payload 条目。
     *
     * @param name 容器内条目名（见 [RecordLimits.isValidEntryName]）
     * @param length 字节数
     * @param title 曲名（只有 `tracks/NN` 有）
     * @param durationMs 时长（只有 `tracks/NN` 有）
     */
    data class EntrySpec(
        val name: String,
        val length: Long,
        val title: String? = null,
        val durationMs: Long? = null,
    )

    /** 规划结果。 */
    sealed interface Result {
        /**
         * 可以写。
         *
         * @param entries 已填好偏移的条目表（**顺序即写入顺序**）
         * @param coverLength 封面长度（= 第一个条目的偏移）
         * @param payloadEnd payload 结束（= 清单区起点）
         * @param manifest 清单（含全部条目）
         * @param manifestBytes 清单字节（无 0 填充）
         * @param footer footer 结构
         * @param footerBytes 64 字节 footer
         * @param totalBytes 文件总长
         */
        data class Ok(
            val entries: List<RecordEntry>,
            val coverLength: Long,
            val payloadEnd: Long,
            val manifest: RecordManifest,
            val manifestBytes: ByteArray,
            val footer: RecordContainer.Footer,
            val footerBytes: ByteArray,
            val totalBytes: Long,
        ) : Result {
            // data class 里带 ByteArray 必须手写 equals/hashCode，否则测试里两个"相同"的规划
            // 永远不相等（数组按引用比较）。这里只比较长度与条目，用于断言排布是否一致。
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is Ok) return false
                return entries == other.entries &&
                    coverLength == other.coverLength &&
                    payloadEnd == other.payloadEnd &&
                    manifestBytes.contentEquals(other.manifestBytes) &&
                    footerBytes.contentEquals(other.footerBytes) &&
                    totalBytes == other.totalBytes
            }

            override fun hashCode(): Int {
                var result = entries.hashCode()
                result = 31 * result + coverLength.hashCode()
                result = 31 * result + payloadEnd.hashCode()
                result = 31 * result + manifestBytes.contentHashCode()
                result = 31 * result + footerBytes.contentHashCode()
                result = 31 * result + totalBytes.hashCode()
                return result
            }
        }

        /**
         * 拒绝。
         *
         * @param reason 类型化原因（UI 文案键）
         * @param detail 给日志的细节（哪个条目 / 多少字节）
         */
        data class Rejected(val reason: Reason, val detail: String = "") : Result
    }

    /** 排布被拒的原因。 */
    enum class Reason {
        /** 一首曲目都没有。 */
        NO_TRACKS,

        /** 曲目超过 10 首。 */
        TOO_MANY_TRACKS,

        /** 总体积超过 500 MiB。 */
        TOO_LARGE,

        /** 缺 `body.json`。 */
        MISSING_BODY,

        /** 条目名非法 / 重名 / 长度非正。 */
        BAD_ENTRY,

        /** 封面太短（不可能是一个真 JPEG）。 */
        BAD_COVER,

        /** 清单超过 32 KiB 容量。 */
        MANIFEST_OVERFLOW,
    }

    /**
     * 按输入排布整张唱片。
     *
     * @return [Result.Ok] 或 [Result.Rejected]（不抛异常：调用方在 UI 上要显示原因）
     */
    fun plan(spec: RecordWriteSpec): Result {
        if (spec.coverLength < RecordContainer.MIN_COVER_BYTES) {
            return Result.Rejected(Reason.BAD_COVER, "封面 ${spec.coverLength} 字节")
        }
        if (spec.entries.isEmpty()) return Result.Rejected(Reason.BAD_ENTRY, "没有 payload 条目")
        if (spec.entries.size > RecordLimits.MAX_ENTRIES) {
            return Result.Rejected(Reason.BAD_ENTRY, "条目 ${spec.entries.size} 个")
        }
        if (spec.entries.none { it.name == BODY_ENTRY }) {
            return Result.Rejected(Reason.MISSING_BODY)
        }
        val names = HashSet<String>()
        for (entry in spec.entries) {
            if (!RecordLimits.isValidEntryName(entry.name)) {
                return Result.Rejected(Reason.BAD_ENTRY, "条目名非法：${entry.name}")
            }
            if (entry.length <= 0L) return Result.Rejected(Reason.BAD_ENTRY, "${entry.name} 长度为 0")
            if (!names.add(entry.name)) return Result.Rejected(Reason.BAD_ENTRY, "条目重名：${entry.name}")
        }
        val tracks = spec.entries.count { it.name.startsWith(RecordEntry.TRACK_PREFIX) }
        if (tracks == 0) return Result.Rejected(Reason.NO_TRACKS)
        if (tracks > RecordLimits.MAX_TRACKS) {
            return Result.Rejected(Reason.TOO_MANY_TRACKS, "$tracks 首")
        }
        // 偏移排布：封面之后连续排。顺序固定为"body / albedo / playback / tracks"，调用方给的顺序更稳，
        // 这里只做一次稳定化（先非曲目按名字，再曲目按名字），保证同一输入永远同一布局。
        val ordered = spec.entries.sortedWith(
            compareBy<EntrySpec> { it.name.startsWith(RecordEntry.TRACK_PREFIX) }.thenBy { it.name },
        )
        var cursor = spec.coverLength
        val entries = ArrayList<RecordEntry>(ordered.size)
        for (entry in ordered) {
            entries += RecordEntry(
                name = entry.name,
                offset = cursor,
                length = entry.length,
                title = entry.title,
                durationMs = entry.durationMs,
            )
            cursor += entry.length
        }
        val payloadEnd = cursor
        val totalBytes = payloadEnd + RecordContainer.MANIFEST_CAPACITY + RecordContainer.FOOTER_SIZE
        val rejection = RecordLimits.validate(trackCount = tracks, totalBytes = totalBytes)
        if (rejection != null) {
            val reason = when (rejection) {
                RecordLimits.RejectReason.NO_TRACKS -> Reason.NO_TRACKS
                RecordLimits.RejectReason.TOO_MANY_TRACKS -> Reason.TOO_MANY_TRACKS
                RecordLimits.RejectReason.TOO_LARGE -> Reason.TOO_LARGE
            }
            return Result.Rejected(reason, "$totalBytes 字节")
        }
        val manifest = RecordManifest(
            formatVersion = RecordContainer.FORMAT_VERSION,
            recordId = spec.recordId,
            originRecordId = spec.originRecordId,
            contentHash = spec.contentHash,
            displayName = spec.displayName,
            bodyFingerprint = spec.bodyFingerprint,
            coverOffset = 0L,
            coverLength = spec.coverLength,
            entries = entries,
            mode = spec.mode,
            createdAtMs = spec.createdAtMs,
            lineage = spec.lineage,
        )
        val manifestBytes = RecordManifestCodec.encode(manifest).toByteArray(Charsets.UTF_8)
        if (manifestBytes.size > RecordContainer.MANIFEST_CAPACITY) {
            return Result.Rejected(Reason.MANIFEST_OVERFLOW, "${manifestBytes.size} 字节")
        }
        val footer = RecordContainer.Footer(
            formatVersion = RecordContainer.FORMAT_VERSION,
            manifestOffset = payloadEnd,
            manifestLength = manifestBytes.size,
            manifestCapacity = RecordContainer.MANIFEST_CAPACITY,
            payloadEnd = payloadEnd,
            recordId = spec.recordId,
            originRecordId = spec.originRecordId,
        )
        val footerBytes = RecordContainer.encodeFooter(footer, manifestBytes)
        return Result.Ok(
            entries = entries,
            coverLength = spec.coverLength,
            payloadEnd = payloadEnd,
            manifest = manifest,
            manifestBytes = manifestBytes,
            footer = footer,
            footerBytes = footerBytes,
            totalBytes = totalBytes,
        )
    }

    /**
     * 内容哈希：封面字节 + 各条目按清单顺序拼接后的 SHA-256（设计 §5.3）。
     *
     * 只给**内存里已有全部字节**的调用方（单测 / 小唱片）。大文件走
     * `RecordImportGuard.contentHashOf` 的流式版本；两者口径必须一致，这条由
     * `MusicBoxRecordWriteTest` 交叉验证（同一个容器两条路算出同一个哈希）。
     *
     * @param cover 封面字节
     * @param payloads 各条目字节，顺序必须与 [Result.Ok.entries] 一致
     */
    fun contentHashOf(cover: ByteArray, payloads: List<ByteArray>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(cover)
        payloads.forEach { digest.update(it) }
        return BodyIdentityCodec.hex(digest.digest())
    }

    /** 必须存在的档案条目名。 */
    const val BODY_ENTRY: String = "body.json"

    /** 贴图条目名（封面之外的星球表面图）。 */
    const val ALBEDO_ENTRY: String = "albedo.png"
    const val HEIGHT_ENTRY: String = "height.r8"

    /** 播放状态条目名。 */
    const val PLAYBACK_ENTRY: String = RecordPlaybackState.ENTRY_NAME
}
