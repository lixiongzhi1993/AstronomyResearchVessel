package com.spacetraveler.testing

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 写 8 位 RGB PNG（**不依赖 `java.awt`**：Android 单测的 bootclasspath 里没有 AWT）。
 *
 * ## 为什么放在测试代码里
 *
 * 模拟器的 `screencap` 抓不到空间层（KB C20），所以"画出来像不像"只能靠
 * **在 JVM 里用产品同一批纯函数重演一遍**再导出图片给人看。
 * 星空预览（`StarVisualPreviewTest`）与深空形态图集预览（`DeepSkyAtlasPreviewTest`）
 * 都要导出 PNG，写文件的格式细节只该有一份 —— 两处各写一遍，
 * 迟早一处漏了 CRC、一处漏了 IEND，症状是"某张图打不开"而另一张正常。
 *
 * 结构固定：签名（8 字节）+ IHDR + IDAT（Deflater 压缩、每行过滤器 0）+ IEND。
 *
 * @param file 目标文件（目录不存在时由调用方保证已创建）
 * @param rgb 逐像素 RGB 字节，长度必须是 `width × height × 3`
 * @param width 宽（像素）
 * @param height 高（像素）
 */
internal fun writeRgbPng(file: File, rgb: ByteArray, width: Int, height: Int) {
    require(rgb.size == width * height * 3) {
        "RGB 缓冲长度 ${rgb.size} 与 ${width}×${height}×3 不符"
    }
    val raw = ByteArray((width * 3 + 1) * height)
    for (y in 0 until height) {
        // 每行首字节是过滤器类型：0 = 不过滤
        raw[y * (width * 3 + 1)] = 0
        System.arraycopy(rgb, y * width * 3, raw, y * (width * 3 + 1) + 1, width * 3)
    }
    val deflater = Deflater(Deflater.BEST_COMPRESSION)
    deflater.setInput(raw)
    deflater.finish()
    val compressed = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (!deflater.finished()) {
        val produced = deflater.deflate(buffer)
        compressed.write(buffer, 0, produced)
    }
    deflater.end()

    FileOutputStream(file).use { out ->
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val header = ByteArrayOutputStream()
        header.writeIntBytes(width)
        header.writeIntBytes(height)
        header.write(8) // 位深
        header.write(2) // 颜色类型：RGB
        header.write(0) // 压缩方法
        header.write(0) // 过滤器方法
        header.write(0) // 隔行扫描方法
        out.writeChunk("IHDR", header.toByteArray())
        out.writeChunk("IDAT", compressed.toByteArray())
        out.writeChunk("IEND", ByteArray(0))
    }
}

/** 大端写一个 int（PNG 的长度与 CRC 字段都是大端）。 */
private fun ByteArrayOutputStream.writeIntBytes(value: Int) {
    write((value ushr 24) and 0xFF)
    write((value ushr 16) and 0xFF)
    write((value ushr 8) and 0xFF)
    write(value and 0xFF)
}

/**
 * 写一个 PNG 块：长度 + 类型 + 载荷 + CRC（CRC 覆盖类型与载荷）。
 *
 * @param type 四字符块类型（`IHDR` / `IDAT` / `IEND`）
 * @param payload 块载荷
 */
private fun FileOutputStream.writeChunk(type: String, payload: ByteArray) {
    val typeBytes = type.toByteArray(Charsets.US_ASCII)
    val body = ByteArrayOutputStream().apply {
        write(typeBytes)
        write(payload)
    }.toByteArray()
    writeIntBytes(payload.size)
    write(body)
    val crc = CRC32().apply { update(body) }
    writeIntBytes(crc.value.toInt())
}

/** 大端写一个 int（`FileOutputStream` 版本）。 */
private fun FileOutputStream.writeIntBytes(value: Int) {
    write((value ushr 24) and 0xFF)
    write((value ushr 16) and 0xFF)
    write((value ushr 8) and 0xFF)
    write(value and 0xFF)
}
