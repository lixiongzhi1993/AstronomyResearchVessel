package com.spacetraveler.musicbox.record

/**
 * 天体唱片容器的**布局与 footer 编解码**（纯函数）。
 *
 * ## 容器长什么样（设计 §5.2）
 *
 * ```text
 * [0, coverLen)                合法 JPEG 封面（以 FF D9 结束）—— 文件管理器就靠这一段出缩略图
 * [coverLen, payloadEnd)       body.json | albedo.png | playback.json | tracks/NN.ext
 * [payloadEnd, +capacity)      manifest.json（UTF-8）+ 0x00 填充，capacity = 32 KiB
 * [+capacity, +64)             footer（本文件负责）
 * ```
 *
 * ## 为什么不把清单放在文件头
 *
 * JPEG 解码器要求封面从头开始连续；任何前置字节都会让"文件管理器把它当图片"失效。
 * 所以清单与 footer 只能放尾部，且**长度固定**（可原地重写身份而不搬 payload）。
 *
 * ## 为什么 footer 只有 64 字节
 *
 * 它要能用一个读替换精确取到（`RandomAccessFile.seek(length - 64)`），
 * 所以只放"怎么找到清单"的最少信息；`contentHash` 这类描述性字段在清单里。
 */
object RecordContainer {

    /** footer 里的魔数（8 字节 ASCII）。换格式必须换魔数，否则旧文件会被误读。 */
    val MAGIC: ByteArray = "STMBREC1".toByteArray(Charsets.US_ASCII)

    /** footer 总长（字节）。 */
    const val FOOTER_SIZE: Int = 64

    /** 清单区容量（字节）。32 KiB 能放下 10 首曲目 + 32 条谱系 + 全部条目描述。 */
    const val MANIFEST_CAPACITY: Int = 32 * 1024

    /** 当前容器格式版本。 */
    const val FORMAT_VERSION: Int = 1

    /** 封面最小长度：一个合法的 1×1 JPEG 也有几百字节；低于这个数一定不是 JPEG。 */
    const val MIN_COVER_BYTES: Long = 128

    /** 文件的最小总长（封面 + 清单区 + footer）。 */
    val MIN_FILE_BYTES: Long get() = MIN_COVER_BYTES + MANIFEST_CAPACITY + FOOTER_SIZE

    /**
     * footer 的内存形态。
     *
     * @param formatVersion 容器格式版本
     * @param manifestOffset 清单区起始偏移（= `payloadEnd`）
     * @param manifestLength 清单实际字节数（不含 0 填充）
     * @param manifestCapacity 清单区容量（恒为 [MANIFEST_CAPACITY]，写进文件是为了校验）
     * @param payloadEnd payload 结束位置（= 清单区起始）
     * @param recordId 唱片 id（16 字节 UUID 的十六进制串）
     * @param originRecordId 谱系源头 id
     */
    data class Footer(
        val formatVersion: Int,
        val manifestOffset: Long,
        val manifestLength: Int,
        val manifestCapacity: Int,
        val payloadEnd: Long,
        val recordId: String,
        val originRecordId: String,
    )

    /**
     * 编码 footer。
     *
     * @param footer footer 内容
     * @param manifestBytes 清单字节（用于算 CRC32；必须是**未填充**的实际内容）
     * @return 恰好 [FOOTER_SIZE] 字节
     */
    fun encodeFooter(footer: Footer, manifestBytes: ByteArray): ByteArray {
        require(manifestBytes.size <= footer.manifestCapacity) { "清单超出容量" }
        val bytes = ByteArray(FOOTER_SIZE)
        System.arraycopy(MAGIC, 0, bytes, 0, MAGIC.size)
        putShort(bytes, 8, footer.formatVersion)
        putInt(bytes, 10, footer.manifestOffset.toInt())
        putInt(bytes, 14, footer.manifestLength)
        putInt(bytes, 18, footer.manifestCapacity)
        putInt(bytes, 22, footer.payloadEnd.toInt())
        writeUuid(bytes, 26, footer.recordId)
        writeUuid(bytes, 42, footer.originRecordId)
        // CRC 覆盖 footer 前 58 字节 + 清单内容：任一被改都会失配
        val crcInput = bytes.copyOfRange(0, 58) + manifestBytes
        putInt(bytes, 58, crc32(crcInput).toInt())
        // 62..64 保留（0）
        return bytes
    }

    /**
     * 解码 footer（不做 CRC 校验 —— 那需要清单内容，见 [verifyChecksum]）。
     *
     * @param bytes 恰好 64 字节的尾部
     * @return 解码结果；魔数 / 版本 / 字段不自洽返回 `null`
     */
    fun decodeFooter(bytes: ByteArray): Footer? {
        if (bytes.size != FOOTER_SIZE) return null
        for (index in MAGIC.indices) {
            if (bytes[index] != MAGIC[index]) return null
        }
        val formatVersion = readShort(bytes, 8)
        if (formatVersion < 1) return null
        val footer =
            Footer(
                formatVersion = formatVersion,
                manifestOffset = readInt(bytes, 10).toLong() and 0xFFFF_FFFFL,
                manifestLength = readInt(bytes, 14),
                manifestCapacity = readInt(bytes, 18),
                payloadEnd = readInt(bytes, 22).toLong() and 0xFFFF_FFFFL,
                recordId = readUuid(bytes, 26),
                originRecordId = readUuid(bytes, 42),
            )
        if (footer.manifestCapacity != MANIFEST_CAPACITY) return null
        if (footer.manifestOffset != footer.payloadEnd) return null
        if (footer.manifestLength <= 0 || footer.manifestLength > footer.manifestCapacity) return null
        return footer
    }

    /**
     * 校验 CRC32。
     *
     * @param footerBytes 文件尾部 64 字节
     * @param manifestBytes 清单区的前 `manifestLength` 字节
     */
    fun verifyChecksum(footerBytes: ByteArray, manifestBytes: ByteArray): Boolean {
        if (footerBytes.size != FOOTER_SIZE) return false
        val expected = readInt(footerBytes, 58)
        val actual = crc32(footerBytes.copyOfRange(0, 58) + manifestBytes).toInt()
        return expected == actual
    }

    /**
     * 布局自洽性检查（不读内容，只看 footer 与文件长度）。
     *
     * @return `null` = 自洽；否则给出**类型化**原因（UI 与日志用同一套文案键）
     */
    fun verifyLayout(footer: Footer, fileLength: Long): LayoutError? {
        if (fileLength < MIN_FILE_BYTES) return LayoutError.TOO_SMALL
        val expectedFooterStart = footer.payloadEnd + footer.manifestCapacity
        if (expectedFooterStart + FOOTER_SIZE != fileLength) return LayoutError.FOOTER_POSITION
        if (footer.manifestOffset < MIN_COVER_BYTES) return LayoutError.COVER_TOO_SHORT
        if (footer.manifestOffset > fileLength) return LayoutError.MANIFEST_OUT_OF_RANGE
        return null
    }

    /**
     * 条目的越界 / 重叠检查。
     *
     * @param entries 清单条目
     * @param payloadEnd payload 结束偏移（条目必须落在这之前）
     * @param coverLength 封面长度（条目必须落在封面之后）
     * @return `null` = 合法；否则返回第一个出问题的条目名
     */
    fun verifyEntries(entries: List<RecordEntry>, payloadEnd: Long, coverLength: Long): String? {
        var cursor = coverLength
        for (entry in entries.sortedBy { it.offset }) {
            if (entry.offset < coverLength || entry.length <= 0) return entry.name
            if (entry.offset + entry.length > payloadEnd) return entry.name
            if (entry.offset < cursor) return entry.name
            cursor = entry.offset + entry.length
        }
        return null
    }

    /** 布局错误（类型化，便于 UI 显示与日志归类）。 */
    enum class LayoutError {
        /** 文件比"封面最小值 + 清单区 + footer"还短。 */
        TOO_SMALL,

        /** footer 不在"清单区结束处"，文件被截断或前面被插了字节。 */
        FOOTER_POSITION,

        /** 封面短于 [MIN_COVER_BYTES]，不可能是一个真实 JPEG。 */
        COVER_TOO_SHORT,

        /** 清单偏移超出文件长度。 */
        MANIFEST_OUT_OF_RANGE,
    }

    /**
     * CRC32（IEEE 802.3，与 `java.util.zip.CRC32` 同多项式）。
     *
     * 自己实现是为了让整个容器编解码留在**纯 Kotlin**：JVM 测试不需要 Android，
     * 也不依赖 `java.util.zip` 在目标设备上的行为。
     */
    fun crc32(bytes: ByteArray): Long {
        var crc = 0xFFFF_FFFFL
        for (byte in bytes) {
            crc = crc xor (byte.toLong() and 0xFF)
            repeat(8) {
                crc = if (crc and 1L != 0L) (crc ushr 1) xor POLYNOMIAL else crc ushr 1
            }
        }
        return crc xor 0xFFFF_FFFFL
    }

    private const val POLYNOMIAL: Long = 0xEDB8_8320L

    private fun putShort(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun putInt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun readShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    /** UUID 字符串 → 16 原始字节（高位在前，与 `UUID.toString` 的字段顺序一致）。 */
    fun writeUuid(target: ByteArray, offset: Int, uuidText: String) {
        // 去掉连字符后按两位一组解析：16 组正好 16 字节；非法字符按 0 处理（由调用方校验来源）
        val compact = uuidText.replace("-", "").padEnd(32, '0')
        for (index in 0 until 16) {
            val pair = compact.substring(index * 2, index * 2 + 2)
            target[offset + index] = (pair.toIntOrNull(16) ?: 0).toByte()
        }
    }

    /** 16 原始字节 → 标准 UUID 字符串（8-4-4-4-12）。 */
    fun readUuid(bytes: ByteArray, offset: Int): String {
        var high = 0L
        var low = 0L
        for (index in 0 until 8) {
            high = (high shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        for (index in 0 until 8) {
            low = (low shl 8) or (bytes[offset + 8 + index].toLong() and 0xFF)
        }
        val hex = buildString {
            repeat(16) { append(HEX[((high ushr (60 - it * 4)) and 0xF).toInt()]) }
            repeat(16) { append(HEX[((low ushr (60 - it * 4)) and 0xF).toInt()]) }
        }
        return buildString {
            append(hex, 0, 8).append('-')
            append(hex, 8, 12).append('-')
            append(hex, 12, 16).append('-')
            append(hex, 16, 20).append('-')
            append(hex, 20, 32)
        }
    }

    private const val HEX = "0123456789abcdef"
}
