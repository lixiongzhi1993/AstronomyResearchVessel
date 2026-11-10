package com.spacetraveler.predev.audio.io

import com.spacetraveler.predev.audio.dsp.AudioBuffer
import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/**
 * 16-bit PCM WAV 读写。
 *
 * 写到 16-bit 是交付标准（一体机音频链路普遍按 16-bit 处理）；内部合成始终是 `Double`。
 */
object WavFile {

    /** 写立体声 WAV。 */
    fun write(path: Path, buffer: AudioBuffer) {
        val channels = 2
        val byteRate = buffer.sampleRate * channels * 2
        val dataSize = buffer.frameCount * channels * 2

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(channels.toShort())
        header.putInt(buffer.sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        path.parent?.let { Files.createDirectories(it) }
        BufferedOutputStream(Files.newOutputStream(path)).use { output ->
            output.write(header.array())
            val payload = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (index in 0 until buffer.frameCount) {
                payload.putShort(toPcm16(buffer.left[index]))
                payload.putShort(toPcm16(buffer.right[index]))
            }
            output.write(payload.array())
        }
    }

    /** 读 16-bit PCM WAV（单声道会复制到左右声道）。 */
    fun read(path: Path): AudioBuffer {
        val bytes = Files.readAllBytes(path)
        require(bytes.size >= 44) { "文件太短，不像 WAV：$path" }
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "不是 RIFF 文件：$path" }
        require(String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "不是 WAVE 文件：$path" }

        var channels = 1
        var sampleRate = 48_000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        // 逐块走，跳过非 fmt / data 的块（LIST 等），比固定偏移稳。
        var cursor = 12
        while (cursor + 8 <= bytes.size) {
            val chunkId = String(bytes, cursor, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(bytes, cursor + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val body = cursor + 8
            when (chunkId) {
                "fmt " -> {
                    channels = ByteBuffer.wrap(bytes, body + 2, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
                    sampleRate = ByteBuffer.wrap(bytes, body + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    bitsPerSample = ByteBuffer.wrap(bytes, body + 14, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
                }
                "data" -> {
                    dataOffset = body
                    dataSize = chunkSize.coerceAtMost(bytes.size - body)
                }
            }
            cursor = body + chunkSize + (chunkSize and 1)
        }

        require(dataOffset >= 0) { "找不到 data 块：$path" }
        require(bitsPerSample == 16) { "只支持 16-bit，实际 $bitsPerSample" }
        require(channels in 1..2) { "只支持 1–2 声道，实际 $channels" }

        val bytesPerFrame = channels * 2
        val frameCount = dataSize / bytesPerFrame
        val buffer = AudioBuffer(sampleRate, frameCount)
        for (index in 0 until frameCount) {
            val offset = dataOffset + index * bytesPerFrame
            val leftSample = ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN).short / 32768.0
            buffer.left[index] = leftSample
            if (channels == 2) {
                buffer.right[index] = ByteBuffer.wrap(bytes, offset + 2, 2).order(ByteOrder.LITTLE_ENDIAN).short / 32768.0
            } else {
                buffer.right[index] = leftSample
            }
        }
        return buffer
    }

    /** 浮点 → 16-bit，带四舍五入与钳制。 */
    private fun toPcm16(value: Double): Short {
        val scaled = (value.coerceIn(-1.0, 1.0) * 32767.0).toInt()
        return scaled.toShort()
    }

    /** 只读采样率（`analyze` 输出用）。 */
    fun describe(path: Path): String {
        val buffer = read(path)
        return "${path.fileName}：${buffer.sampleRate} Hz / ${buffer.frameCount} 帧 / " +
            "%.2f s".format(buffer.durationSeconds()) +
            " 声道=2"
    }
}
