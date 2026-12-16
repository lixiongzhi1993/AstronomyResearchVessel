package com.spacetraveler.musicbox.adapter

import com.spacetraveler.musicbox.record.RecordByteSource
import com.spacetraveler.musicbox.record.RecordContainer
import com.spacetraveler.musicbox.record.RecordEntry
import com.spacetraveler.musicbox.record.RecordManifest
import com.spacetraveler.musicbox.record.RecordManifestCodec
import java.io.DataInputStream
import java.io.File
import java.io.InputStream

/** 私有文件与未压缩 APK 唱片共用的偏移读取。每次独立开流，避免图标和音轨共用游标。 */
internal class RecordInput(
    override val length: Long,
    private val open: () -> InputStream,
) : RecordByteSource {
    constructor(file: File) : this(file.length(), { file.inputStream() })

    /** 两端均支持 seek，偏移相对于唱片开头，不能拿去直接定位 APK 文件。 */
    private fun <T> at(offset: Long, block: (DataInputStream) -> T): T =
        DataInputStream(open()).use { input ->
            var remaining = offset
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                check(skipped > 0) { "唱片偏移越界 $offset" }
                remaining -= skipped
            }
            block(input)
        }

    override fun read(offset: Long, count: Int): ByteArray? {
        if (count < 0 || offset < 0 || offset > length - count) return null
        return runCatching { at(offset) { input -> ByteArray(count).also { input.readFully(it) } } }.getOrNull()
    }

    /** 列表只读尾部和清单。完整内容哈希在制片时由 RecordImportGuard 校验。 */
    fun manifest(): RecordManifest? {
        val bytes = read(length - RecordContainer.FOOTER_SIZE, RecordContainer.FOOTER_SIZE) ?: return null
        val footer = RecordContainer.decodeFooter(bytes) ?: return null
        if (RecordContainer.verifyLayout(footer, length) != null) return null
        val json = read(footer.manifestOffset, footer.manifestLength) ?: return null
        if (!RecordContainer.verifyChecksum(bytes, json)) return null
        return RecordManifestCodec.decode(json.toString(Charsets.UTF_8))?.takeIf {
            it.recordId == footer.recordId &&
                RecordContainer.verifyEntries(it.entries, footer.payloadEnd, it.coverLength) == null
        }
    }

    /** 工作线程解包一首原版音轨。临时文件完整写入才能成为可播放的缓存。 */
    fun unpack(entry: RecordEntry, target: File, buffer: ByteArray) {
        if (target.isFile && target.length() == entry.length) return
        val pending = File.createTempFile("track-", ".tmp", target.parentFile)
        try {
            at(entry.offset) { input ->
                pending.outputStream().use { output ->
                    var remaining = entry.length
                    while (remaining > 0) {
                        val count = minOf(remaining, buffer.size.toLong()).toInt()
                        input.readFully(buffer, 0, count)
                        output.write(buffer, 0, count)
                        remaining -= count
                    }
                }
            }
            check(pending.renameTo(target)) { "无法保存 ${entry.name}" }
        } finally {
            pending.delete()
        }
    }
}
