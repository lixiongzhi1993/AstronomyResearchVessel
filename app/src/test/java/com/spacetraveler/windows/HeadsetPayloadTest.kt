package com.spacetraveler.windows

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** T-TEST The installation uses a synthetic byte stream, never a package from a user directory. */
class HeadsetPayloadTest {
    private val cert = "a5".repeat(32)
    private val data = ByteArray(300_005) { (it * 71).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val marker = "v1:$cert:$hash"

    @Test fun exactMetadataAndMultipleBlocks() {
        val pins = requireNotNull(HeadsetPayload.parse(marker))
        assertArrayEquals(ByteArray(32) { 0xa5.toByte() }, pins.certificate)
        val out = ByteArrayOutputStream()
        pins.transfer(data.inputStream(), out)
        assertArrayEquals(data, out.toByteArray())
    }

    @Test fun rejectUnknownOrIncompleteBuildMetadata() {
        for (bad in listOf(null, "", "v2:$cert:$hash", marker + "0", marker.dropLast(1),
            marker.replace("a5", "aG"), "v1::$hash", "v1:$hash:/$cert")) {
            assertNull(HeadsetPayload.parse(bad))
        }
    }

    @Test fun aTamperedOrTruncatedInputCannotReachCommit() {
        val pins = requireNotNull(HeadsetPayload.parse(marker))
        for (bad in listOf(data.copyOf(1234), data.copyOf().apply { this[245690]++ }, byteArrayOf())) {
            val error = assertThrows(ProgramException::class.java) {
                pins.transfer(bad.inputStream(), ByteArrayOutputStream())
            }
            assertEquals(ProgramIssue.DAMAGED, error.issue)
        }
    }
}
