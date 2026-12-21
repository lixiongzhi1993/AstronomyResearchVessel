package com.spacetraveler.browser.adapter

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbShareEnumeratorTest {
    private fun ints(vararg values: Int): ByteArray =
        ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            values.forEach { putInt(it) }
        }.array()

    private fun string(value: String): ByteArray {
        val bytes = (value + "\u0000").toByteArray(Charsets.UTF_16LE)
        return ints(value.length + 1, 0, value.length + 1) + bytes + ByteArray(-bytes.size and 3)
    }

    private fun one(name: String, resume: Int = 0) =
        ints(1, 1, 1, 1, 2, 1, 3, 0, 0) + string(name) +
            ints(2, 4, resume, if (resume == 0) 0 else 234)

    private fun frame(id: Int, type: Int, flags: Int, data: ByteArray): ByteArray =
        ints(5 or (type shl 16) or (flags shl 24), 16, data.size + 16, id) + data

    private val ack = frame(1, 12, 3, ints(0x10b810b8, 0, 0, 1, 0,
        0x8a885d04.toInt(), 0x11c91ceb, 0x0008e89f, 0x6048102b, 2))

    private fun reply(id: Int, bytes: ByteArray, flags: Int = 3) =
        frame(id, 2, flags, ints(bytes.size, 0) + bytes)

    private fun rejected(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IOException")
        } catch (_: IOException) { }
    }

    @Test fun mixedSharesAndDeferredRemarks() {
        val bytes = ints(1, 1, 1, 3, 2, 3, 3, 0, 4, 5, Int.MIN_VALUE, 0, 6, 1, 0) +
            string("家庭 影片") + string("映像🎞") + string("C$") + string("打印机") + ints(3, 0, 0)
        assertEquals(listOf(SmbFolder("家庭 影片", "映像🎞", false), SmbFolder("C$", "", true)),
            ShareNdr.decode(bytes).folders)
    }

    @Test fun emptyAndDenied() {
        val empty = ints(1, 1, 1, 0, 0, 0, 0)
        assertTrue(ShareNdr.decode(empty + ints(0)).folders.isEmpty())
        try {
            ShareNdr.decode(empty + ints(5))
            throw AssertionError()
        } catch (e: IOException) {
            assertTrue(remoteFailure(e, true).contains("拒绝"))
        }
    }

    @Test fun bug0396AndTruncation() {
        val valid = one("Movies")
        rejected { ShareNdr.decode(valid + byteArrayOf(0)) }
        for (n in valid.indices) rejected { ShareNdr.decode(valid.copyOf(n)) }
        rejected { ShareNdr.decode(ints(1, 1, 1, Int.MAX_VALUE, 2)) }
        rejected { ShareNdr.decode(one("../other")) }
    }

    @Test fun splitReadsFragmentsAndPages() {
        val page = one("视频", 42)
        val stream = ByteArrayInputStream(ack + reply(2, page.copyOf(13), 1) +
            reply(2, page.copyOfRange(13, page.size), 2) + reply(3, one("Movies")))
        val sent = mutableListOf<ByteArray>()
        val client = SmbShareEnumerator({ sent.add(it); it.size }, { stream.read(it, 0, 7) })
        assertEquals(listOf("Movies", "视频"), client.list("nas").map { it.name })
        assertEquals(3, sent.size)
        assertEquals(72, sent.first().size)
        assertEquals(15, sent[1][22].toInt())
        assertTrue(sent.last().takeLast(4).toByteArray().contentEquals(ints(42)))
    }

    @Test fun invalidCallOrRepeatedResume() {
        for (wire in listOf(ack + reply(3, one("A")),
            ack + reply(2, one("A", 1)) + reply(3, one("B", 1)))) {
            val input = ByteArrayInputStream(wire)
            rejected { SmbShareEnumerator({ it.size }, { input.read(it) }).list("nas") }
        }
    }
}
