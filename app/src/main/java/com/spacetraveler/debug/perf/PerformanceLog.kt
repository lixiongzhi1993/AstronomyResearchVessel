package com.spacetraveler.debug.perf

import java.io.File
import java.io.InputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 设备上仅保留两段 JSONL。每个窗口一次追加，下载时锁定长度，不让慢速电脑阻塞采样。 */
internal class PerformanceLog(directory: File, private val limitBytes: Long = 16L * 1024 * 1024) {
    private val current = File(directory, "performance.jsonl")
    private val previous = File(directory, "performance.previous.jsonl")
    private var firstWrite = true

    /** 仅写入单行完整窗口。掉电后若尾行不完整，下一段仍可按行独立解析。 */
    @Synchronized
    fun append(line: String) {
        if (current.length() >= limitBytes) {
            Files.move(current.toPath(), previous.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        if (firstWrite && current.length() > 0) {
            RandomAccessFile(current, "rw").use {
                it.seek(it.length() - 1)
                if (it.read() != '\n'.code) it.write('\n'.code)
            }
        }
        firstWrite = false
        current.appendText(line + "\n")
    }

    /** 只回收本模块的确切文件，不触碰同目录中的存档或其他诊断日志。 */
    @Synchronized
    fun delete(): Boolean {
        val cleared = !current.exists() || current.delete()
        return (!previous.exists() || previous.delete()) && cleared
    }

    /** 打开后即使同时轮换文件，下载仍按原来的顺序、原来的长度结束。 */
    fun download(headers: (Long) -> Unit, output: OutputStream) {
        val parts = mutableListOf<Pair<InputStream, Long>>()
        try {
            synchronized(this) {
                for (file in listOf(previous, current)) {
                    if (file.isFile) parts.add(Files.newInputStream(file.toPath()) to file.length())
                }
            }
            headers(parts.sumOf { it.second })
            val buffer = ByteArray(32 * 1024)
            for ((stream, length) in parts) {
                var remaining = length
                while (remaining > 0) {
                    val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read < 0) throw IOException("Short performance log")
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
        } finally {
            parts.forEach { runCatching { it.first.close() } }
        }
    }
}
