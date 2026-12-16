package com.spacetraveler.musicbox.record

import com.spacetraveler.musicbox.body.BodyIdentityCodec
import java.security.MessageDigest

/**
 * 读文件的抽象：容器编解码只需要"长度 + 按偏移读一段"。
 *
 * ## 为什么不让领域层直接开 `RandomAccessFile`
 *
 * 单测要能用 `ByteArray` 造出"被手改过的坏唱片"，而不用先落一个临时文件；
 * 适配层则用 `RandomAccessFile` 实现这个接口（见 `MusicBoxRecordStore`）。
 * 这样"拒绝哪些文件"这类规则完全在 JVM 里可断言。
 */
interface RecordByteSource {

    /** 文件总长（字节）。 */
    val length: Long

    /**
     * 读一段字节。
     *
     * @return 读到的字节（可能短于 [count]，到文件尾）；越界 / IO 失败返回 `null`
     */
    fun read(offset: Long, count: Int): ByteArray?
}

/**
 * 外来唱片的第一道门：**不信任文件内容**。
 *
 * 这一步的产出只有两种：可以导入（给出 footer + 清单），或**类型化拒绝**。
 * 任何拒绝都发生在写 MediaStore / 落盘之前，所以失败的导入不会留下半个文件。
 *
 * ## 校验顺序（先便宜后昂贵）
 *
 * 1. 总长 ≥ 最小长度；
 * 2. 读尾部 64 字节 → 魔数 / 版本 / 布局自洽；
 * 3. 读清单（≤ 32 KiB）→ 解析 + 数量约束 + 条目名合法性；
 * 4. 条目越界 / 重叠；
 * 5. CRC32（覆盖 footer 前 58 字节 + 清单）；
 * 6. 内容哈希（要流式过一遍 payload，最贵，放最后）。
 *
 * 前 5 步都是常数级开销，能挡掉绝大部分损坏与伪造文件。
 */
object RecordImportGuard {

    /** 校验结果。 */
    sealed interface Result {
        /**
         * 可以导入。
         *
         * @param footer 已解析的 footer
         * @param manifest 已解析的清单
         */
        data class Accepted(val footer: RecordContainer.Footer, val manifest: RecordManifest) : Result

        /**
         * 拒绝。
         *
         * @param reason 类型化原因（UI 文案键）
         * @param detail 给日志用的细节（条目名 / 期望值 vs 实际值）
         */
        data class Rejected(val reason: Reason, val detail: String = "") : Result
    }

    /**
     * 校验一个外来文件。
     *
     * @param source 文件字节来源
     * @param verifyContentHash 是否校验内容哈希（默认 `true`；大文件导入时先做结构校验
     *   再异步算哈希的调用方可以传 `false` 并自行调用 [contentHashOf]）
     */
    fun inspect(source: RecordByteSource, verifyContentHash: Boolean = true): Result {
        if (source.length < RecordContainer.MIN_FILE_BYTES) return Result.Rejected(Reason.TOO_SMALL)
        val footerBytes = source.read(source.length - RecordContainer.FOOTER_SIZE, RecordContainer.FOOTER_SIZE)
            ?: return Result.Rejected(Reason.READ_FAILED, "读取 footer 失败")
        val footer = RecordContainer.decodeFooter(footerBytes)
            ?: return Result.Rejected(Reason.BAD_FOOTER, "footer 魔数 / 版本 / 字段不自洽")
        RecordContainer.verifyLayout(footer, source.length)?.let { error ->
            return Result.Rejected(Reason.BAD_LAYOUT, error.name)
        }
        val manifestBytes = source.read(footer.manifestOffset, footer.manifestLength)
            ?: return Result.Rejected(Reason.READ_FAILED, "读取清单失败")
        if (manifestBytes.size != footer.manifestLength) {
            return Result.Rejected(Reason.BAD_LAYOUT, "清单被截断")
        }
        val manifest = RecordManifestCodec.decode(manifestBytes.toString(Charsets.UTF_8))
            ?: return Result.Rejected(Reason.BAD_MANIFEST, "清单不可解析或数量越界")
        if (manifest.recordId != footer.recordId) {
            return Result.Rejected(Reason.ID_MISMATCH, "清单与 footer 的唱片 id 不一致")
        }
        // 封面必须真的以 JPEG 的 SOI 开头：否则"文件管理器能显示图标"这个前提不成立
        val coverHead = source.read(0, 3) ?: return Result.Rejected(Reason.READ_FAILED, "读取封面失败")
        if (coverHead.size < 3 || coverHead[0] != 0xFF.toByte() || coverHead[1] != 0xD8.toByte()) {
            return Result.Rejected(Reason.NOT_JPEG, "封面不是 JPEG（缺 SOI）")
        }
        if (manifest.coverOffset != 0L ||
            manifest.coverLength < RecordContainer.MIN_COVER_BYTES ||
            manifest.coverLength > footer.payloadEnd
        ) {
            return Result.Rejected(Reason.BAD_MANIFEST, "封面区间非法")
        }
        val overlap = RecordContainer.verifyEntries(manifest.entries, footer.payloadEnd, manifest.coverLength)
        if (overlap != null) return Result.Rejected(Reason.BAD_LAYOUT, "条目越界或重叠：$overlap")
        if (!RecordContainer.verifyChecksum(footerBytes, manifestBytes)) {
            return Result.Rejected(Reason.BAD_CHECKSUM, "CRC32 不符")
        }
        val totalBytes = footer.payloadEnd + footer.manifestCapacity + RecordContainer.FOOTER_SIZE
        if (totalBytes > RecordLimits.MAX_TOTAL_BYTES) {
            return Result.Rejected(Reason.TOO_LARGE, "$totalBytes 字节")
        }
        // 档案必须存在且能解析：没有它，接收方拿不到天体信息（"自包含"是硬要求）
        val bodyEntry = manifest.entry("body.json")
            ?: return Result.Rejected(Reason.MISSING_BODY, "缺少 body.json")
        if (bodyEntry.length !in 1L..RecordSurface.MAX_DESCRIPTOR_BYTES.toLong()) {
            return Result.Rejected(Reason.BAD_BODY, "档案过大")
        }
        val bodyBytes = source.read(bodyEntry.offset, bodyEntry.length.toInt())
            ?: return Result.Rejected(Reason.READ_FAILED, "读取 body.json 失败")
        val bodyText = bodyBytes.toString(Charsets.UTF_8)
        val descriptor = com.spacetraveler.musicbox.body.BodyDescriptorCodec.decode(bodyText)
            ?: return Result.Rejected(Reason.BAD_BODY, "body.json 不可解析")
        if (!descriptor.canMakeRecord) return Result.Rejected(Reason.BAD_BODY, "特殊天体无法制作唱片")
        if (descriptor.bake.recipeVersion >= 2 || manifest.entry(RecordLayout.HEIGHT_ENTRY) != null) {
            val surface = RecordSurface.read(descriptor) { name, limit ->
                val entry = manifest.entry(name) ?: return@read null
                if (entry.length in 1L..limit.toLong()) source.read(entry.offset, entry.length.toInt()) else null
            }
            if (surface == null || descriptor.identity.fingerprint != manifest.bodyFingerprint) {
                return Result.Rejected(Reason.BAD_BODY, "视差贴图缺失、尺寸或哈希不符")
            }
        }
        if (verifyContentHash) {
            val actual = contentHashOf(source, manifest) ?: return Result.Rejected(Reason.READ_FAILED, "算内容哈希失败")
            if (actual != manifest.contentHash) {
                return Result.Rejected(Reason.BAD_CONTENT_HASH, "内容哈希不符")
            }
        }
        return Result.Accepted(footer, manifest)
    }

    /**
     * 算内容哈希：封面字节 + 各条目按清单顺序拼接后的 SHA-256（设计 §5.3）。
     *
     * 流式读（1 MiB 一块），不把 500 MB 读进内存。
     *
     * @return 十六进制小写 SHA-256；读取失败返回 `null`
     */
    fun contentHashOf(source: RecordByteSource, manifest: RecordManifest): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        if (!updateRange(digest, source, 0L, manifest.coverLength)) return null
        for (entry in manifest.entries) {
            if (!updateRange(digest, source, entry.offset, entry.length)) return null
        }
        val bytes = digest.digest()
        return BodyIdentityCodec.hex(bytes)
    }

    private fun updateRange(
        digest: MessageDigest,
        source: RecordByteSource,
        offset: Long,
        length: Long,
    ): Boolean {
        var remaining = length
        var cursor = offset
        while (remaining > 0) {
            val chunk = minOf(remaining, HASH_CHUNK_BYTES.toLong()).toInt()
            val bytes = source.read(cursor, chunk) ?: return false
            if (bytes.size != chunk) return false
            digest.update(bytes)
            cursor += chunk
            remaining -= chunk
        }
        return true
    }

    /** 流式读的块大小：1 MiB 在模拟器上是"足够大又不占内存"的折中。 */
    private const val HASH_CHUNK_BYTES: Int = 1024 * 1024

    /** 拒绝原因（类型化；UI 与日志共用一套键）。 */
    enum class Reason {
        /** 文件比容器的结构下限还短。 */
        TOO_SMALL,

        /** 读文件失败（IO / 越界）。 */
        READ_FAILED,

        /** 尾部 64 字节不是本格式的 footer。 */
        BAD_FOOTER,

        /** footer 与文件长度的关系不自洽（文件被截断 / 前面被插字节）。 */
        BAD_LAYOUT,

        /** 清单不可解析、数量越界或字段不自洽。 */
        BAD_MANIFEST,

        /** 封面不是 JPEG。 */
        NOT_JPEG,

        /** 清单与 footer 的唱片 id 不一致。 */
        ID_MISMATCH,

        /** CRC32 不符（内容被改过）。 */
        BAD_CHECKSUM,

        /** 总体积超过 500 MiB。 */
        TOO_LARGE,

        /** 缺少天体档案。 */
        MISSING_BODY,

        /** 天体档案不可解析。 */
        BAD_BODY,

        /** 内容哈希不符（音频 / 贴图被改过）。 */
        BAD_CONTENT_HASH,
    }
}
