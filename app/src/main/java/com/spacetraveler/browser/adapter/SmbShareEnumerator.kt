package com.spacetraveler.browser.adapter

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

// One presentation context (SRVSVC 3.0 / NDR32 2.0), one outstanding call.
// SMBJ handles session authentication and transport security.
internal class SmbShareEnumerator(
    private val write: (ByteArray) -> Int,
    private val read: (ByteArray) -> Int,
) {
    private val input = ByteArray(65535)
    private var offset = 0
    private var limit = 0
    private val ndr = syntax("045d888aeb1cc9119fe808002b104860", 2)
    private val srvsvc = syntax("c84f324b7016d30112785a47bf6ee188", 3)

    private fun syntax(uuid: String, version: Int): ByteArray =
        buffer(20).apply {
            uuid.chunked(2).forEach { put(it.toInt(16).toByte()) }
            putInt(version)
        }.array()

    private fun buffer(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun send(type: Int, id: Int, body: ByteArray) {
        val packet = buffer(16 + body.size).apply {
            put(5).put(0).put(type.toByte()).put(3)
            putInt(16).putShort(capacity().toShort()).putShort(0).putInt(id)
            put(body)
        }.array()
        if (write(packet) != packet.size) throw IOException("共享列表请求发送不完整")
    }

    private fun receive(size: Int): ByteBuffer {
        val out = buffer(size)
        while (out.hasRemaining()) {
            if (offset == limit) {
                limit = read(input)
                requireShareData(limit in 1..input.size)
                offset = 0
            }
            val length = minOf(out.remaining(), limit - offset)
            out.put(input, offset, length)
            offset += length
        }
        out.flip()
        return out
    }

    private fun fragment(id: Int, type: Int, first: Boolean): Pair<ByteBuffer, Boolean> {
        val header = receive(16)
        requireShareData(header.word() == 5)
        val actual = header.get().toInt()
        val flags = header.get().toInt()
        requireShareData((flags and 1 != 0) == first && header.int == 16)
        val size = header.word()
        requireShareData(size in 24..4280 && header.word() == 0 && header.int == id)
        val body = receive(size - 16)
        if (actual == 3 && body.remaining() >= 12 && body.getInt(8) == 5) throw IOException("ACCESS_DENIED")
        requireShareData(actual == type)
        return body to (flags and 2 != 0)
    }

    private fun bind() {
        send(11, 1, buffer(56).apply {
            putShort(4280).putShort(4280).putInt(0)
            putInt(1).putShort(0).putShort(1).put(srvsvc).put(ndr)
        }.array())
        val (ack, last) = fragment(1, 12, true)
        requireShareData(last && ack.remaining() >= 10)
        ack.position(8)
        val length = ack.word()
        requireShareData(length <= ack.remaining())
        ack.position(ack.position() + length)
        ack.align4()
        requireShareData(ack.remaining() == 28 && ack.get().toInt() == 1)
        ack.position(ack.position() + 3)
        requireShareData(ack.word() == 0)
        ack.word()
        requireShareData(ByteArray(20).also { ack.get(it) }.contentEquals(ndr))
    }

    private fun page(id: Int, stub: ByteArray): SharePage {
        send(0, id, buffer(8 + stub.size).apply {
            putInt(stub.size).putShort(0).putShort(15).put(stub)
        }.array())
        val result = ByteArrayOutputStream()
        repeat(256) { index ->
            val (body, last) = fragment(id, 2, index == 0)
            body.int // allocation hint
            requireShareData(body.word() == 0)
            body.word() // cancel count and reserved
            result.write(body.array(), body.position(), body.remaining())
            if (last) return ShareNdr.decode(result.toByteArray())
        }
        throw IOException("共享列表响应分片过多")
    }

    fun list(host: String): List<SmbFolder> {
        bind()
        val folders = sortedMapOf<String, SmbFolder>(String.CASE_INSENSITIVE_ORDER)
        val seen = mutableSetOf<Int>()
        var resume = 0
        repeat(64) { index ->
            requireShareData(seen.add(resume))
            val page = page(index + 2, ShareNdr.request(host, resume))
            page.folders.forEach { folders[it.name] = it }
            requireShareData(folders.size <= 4096)
            resume = page.next ?: return folders.values.toList()
        }
        throw IOException("共享列表分页过多")
    }
}
