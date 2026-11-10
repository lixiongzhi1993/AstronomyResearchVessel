package com.spacetraveler.predev.navigator.speech

import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/**
 * 16-bit PCM WAV 写出。
 *
 * 只支持单声道 / 多声道交织、44.1k 与 48k 等常见采样率；足够本子项目与音频合成子项目使用。
 */
object WavWriter {

    /**
     * 写 WAV 文件。
     *
     * @param samples 归一化样本，取值 `[-1, 1]`；越界会被钳制（宁可削平也不爆音）。
     * @param channels 声道数（1 = 单声道，2 = 立体声，样本按 L,R,L,R 排列）。
     */
    fun write(path: Path, samples: DoubleArray, sampleRate: Int, channels: Int = 1) {
        require(sampleRate > 0) { "采样率必须 > 0" }
        require(channels in 1..8) { "声道数不合理：$channels" }

        val byteRate = sampleRate * channels * 2
        val dataSize = samples.size * 2

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM 子块长度
        header.putShort(1) // 编码：PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * 2).toShort()) // 块对齐
        header.putShort(16) // 位深
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        path.parent?.let { Files.createDirectories(it) }
        BufferedOutputStream(Files.newOutputStream(path)).use { output ->
            output.write(header.array())
            val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            samples.forEach { sample ->
                val clamped = sample.coerceIn(-1.0, 1.0)
                buffer.putShort((clamped * Short.MAX_VALUE).toInt().toShort())
            }
            output.write(buffer.array())
        }
    }
}
