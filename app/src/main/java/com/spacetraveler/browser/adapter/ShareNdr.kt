package com.spacetraveler.browser.adapter

import java.io.IOException
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class SmbFolder(val name: String, val remark: String, val hidden: Boolean)
internal data class SharePage(val folders: List<SmbFolder>, val next: Int?)

internal fun requireShareData(valid: Boolean) {
    if (!valid) throw IOException("共享列表响应格式异常，请手动填写共享路径。")
}

internal fun ByteBuffer.word() = short.toInt() and 0xffff
internal fun ByteBuffer.align4() {
    val padding = -position() and 3
    requireShareData(padding <= remaining())
    position(position() + padding)
}

// MS-SRVS NetrShareEnum, level 1, NDR32. Referents are opaque nonzero IDs.
internal object ShareNdr {
    fun request(host: String, resume: Int): ByteArray {
        requireShareData(host.length in 1..255 && '\u0000' !in host)
        val server = "\\\\$host\u0000"
        val out = ByteBuffer.allocate(640).order(ByteOrder.LITTLE_ENDIAN)
        with(out) {
            putInt(0x20000)
            putInt(server.length).putInt(0).putInt(server.length)
            put(server.toByteArray(Charsets.UTF_16LE))
            align4()
            putInt(1).putInt(1).putInt(0x20004) // level, union tag, container
            putInt(0).putInt(0) // empty input array
            putInt(65536).putInt(0x20008).putInt(resume)
        }
        return out.array().copyOf(out.position())
    }

    private fun ByteBuffer.text(): String {
        val max = int
        val offset = int
        val count = int
        requireShareData(offset == 0 && count in 1..max && count <= remaining() / 2)
        val bytes = ByteArray((count - 1) * 2)
        get(bytes)
        requireShareData(word() == 0)
        align4()
        return Charsets.UTF_16LE.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().also {
            requireShareData('\u0000' !in it)
        }
    }

    fun decode(bytes: ByteArray): SharePage = try {
        with(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)) {
            requireShareData(int == 1 && int == 1)
            val folders = mutableListOf<SmbFolder>()
            if (int != 0) {
                val count = int
                val hasBuffer = int != 0
                requireShareData(count in 0..4096 && (hasBuffer || count == 0))
                if (hasBuffer) {
                    requireShareData(int == count && count <= remaining() / 12)
                    // Fixed records precede all deferred strings in pointer order.
                    val records = List(count) {
                        requireShareData(int != 0)
                        int to (int != 0)
                    }
                    for ((type, hasRemark) in records) {
                        val name = text()
                        val remark = if (hasRemark) text() else ""
                        if ((type and 0xffff) != 0) continue
                        requireShareData(name.isNotBlank() && name !in listOf(".", "..") &&
                            name.none { it == '/' || it == '\\' || it.isISOControl() })
                        folders += SmbFolder(name, remark, type < 0 || name.endsWith("$"))
                    }
                }
            }
            int // TotalEntries is advisory, never used to size allocations.
            val resume = if (int != 0) int else null
            val status = int
            requireShareData(!hasRemaining())
            when (status) {
                0 -> SharePage(folders, null)
                234 -> {
                    requireShareData(resume != null)
                    SharePage(folders, resume)
                }
                5 -> throw IOException("ACCESS_DENIED")
                else -> throw IOException("共享列表请求失败 ($status)")
            }
        }
    } catch (e: BufferUnderflowException) {
        throw IOException("共享列表响应不完整", e)
    }
}
