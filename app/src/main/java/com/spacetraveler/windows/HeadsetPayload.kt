package com.spacetraveler.windows

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** The pilot is part of the signed app. No URLs, intents or user files can supply a payload. */
internal class HeadsetPayload private constructor(val certificate: ByteArray, private val digest: ByteArray) {
    fun transfer(input: InputStream, output: OutputStream) {
        val sha = MessageDigest.getInstance("SHA-256")
        val bytes = ByteArray(128 * 1024)
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            sha.update(bytes, 0, count)
            output.write(bytes, 0, count)
        }
        checkProgram(MessageDigest.isEqual(digest, sha.digest()), ProgramIssue.DAMAGED)
    }

    companion object {
        const val PACKAGE = "app.gamenative.headset.psp"
        const val WINDOW_VISIBILITY_VERSION = 31L
        private val format = Regex("v1:([0-9a-f]{64}):([0-9a-f]{64})")
        private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        fun parse(value: String?): HeadsetPayload? {
            val match = value?.let(format::matchEntire) ?: return null
            return HeadsetPayload(bytes(match.groupValues[1]), bytes(match.groupValues[2]))
        }
    }
}
