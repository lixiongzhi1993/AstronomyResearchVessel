package com.spacetraveler.surface

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32

/** 仅用于恢复热度。文件清单始终以磁盘上可验证的图集为准。 */
internal class SkinHeatSnapshot(folder: File) {
    data class Row(val name: String, val time: Long, val heat: Double, val inMemory: Boolean)
    private val live = File(folder, "heat.bin")
    private val pending = File(folder, "heat.tmp")
    private val magic = 0x53540001
    private val headerBytes = 16L
    private val rowBytes = 83L // UTF 长度、64 个 ASCII 字符、毫秒、热度、驻留位
    val size get() = live.length() + pending.length()
    fun reservation(entries: Int) = size + headerBytes + rowBytes * entries

    fun read(entries: Int): Map<String, Row> {
        pending.delete()
        if (!live.isFile || live.length() !in headerBytes..(headerBytes + rowBytes * (entries + 1024))) {
            return emptyMap()
        }
        return runCatching {
            val bytes = live.readBytes()
            DataInputStream(bytes.inputStream()).use { input ->
                require(input.readInt() == magic)
                val count = input.readInt()
                require(count >= 0 && bytes.size.toLong() == headerBytes + rowBytes * count)
                require(input.readLong() == CRC32().apply { update(bytes, 16, bytes.size - 16) }.value)
                val result = HashMap<String, Row>()
                repeat(count) {
                    val row = Row(input.readUTF(), input.readLong(), input.readDouble(), input.readBoolean())
                    require(row.name.length == 64 && row.time >= 0 && row.heat in 0.0..32.0)
                    result[row.name] = row
                }
                result
            }
        }.getOrDefault(emptyMap())
    }

    fun write(rows: Collection<Row>) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            for (row in rows) {
                out.writeUTF(row.name)
                out.writeLong(row.time)
                out.writeDouble(row.heat)
                out.writeBoolean(row.inMemory)
            }
        }
        val payload = bytes.toByteArray()
        try {
            pending.outputStream().use { stream ->
                val output = DataOutputStream(stream.buffered())
                output.writeInt(magic)
                output.writeInt(rows.size)
                output.writeLong(CRC32().apply { update(payload) }.value)
                output.write(payload)
                output.flush()
                stream.fd.sync()
            }
            Files.move(pending.toPath(), live.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
    }

    fun discard() { live.delete() }
}
