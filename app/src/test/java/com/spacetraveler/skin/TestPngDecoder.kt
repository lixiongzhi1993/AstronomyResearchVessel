package com.spacetraveler.skin

import java.io.File
import java.util.zip.Inflater

/**
 * 测试专用的极简 PNG 解码器（8 位、非隔行、灰度 / RGB / RGBA）。
 *
 * ## 为什么不用 `javax.imageio`
 *
 * Android 单测跑在 `android.jar` 上，`javax.imageio` 在编译期就不可见
 * （`EarthSkinTest` 第一次编译时报 `Unresolved reference: imageio`）。
 * 而我们要断言的是**仓库里那份真实资产**，不能只测合成数组 ——
 * 那正是"珠峰变 71 m"这类整盘错位唯一能被拦住的地方。
 *
 * ## 为什么这叫"够用"而不是"不严谨"
 *
 * 只解本项目自己烘的图（`bake_earth.py` 的产物：Pillow 输出的 8 位 PNG，
 * 不会带调色板 / 16 位 / Adam7）。遇到不支持的形态直接抛异常，
 * **不允许**静默返回错数据。
 */
object TestPngDecoder {

    /** 解码结果：`0xRRGGBB` 扁平数组 + 尺寸（按 [stride] 跳采后）。 */
    class PngImage(val argb: IntArray, val width: Int, val height: Int) {
        /** 取某点颜色（`0xRRGGBB`）。 */
        fun at(x: Int, y: Int): Int = argb[y * width + x]
    }

    /**
     * 解码一张 PNG。
     *
     * @param file PNG 文件
     * @param stride 跳采步长（1 = 全分辨率；2 = 每两像素取一个，尺寸减半）
     */
    fun decode(file: File, stride: Int = 1): PngImage {
        require(stride >= 1) { "stride 必须 ≥ 1：$stride" }
        val bytes = file.readBytes()
        require(bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) {
            "不是 PNG 文件：${file.absolutePath}"
        }
        var offset = 8
        var width = 0
        var height = 0
        var colorType = -1
        var bitDepth = -1
        var interlace = 0
        val idat = ArrayList<ByteArray>()
        while (offset + 8 <= bytes.size) {
            val length = readInt(bytes, offset)
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val dataStart = offset + 8
            when (type) {
                "IHDR" -> {
                    width = readInt(bytes, dataStart)
                    height = readInt(bytes, dataStart + 4)
                    bitDepth = bytes[dataStart + 8].toInt() and 0xFF
                    colorType = bytes[dataStart + 9].toInt() and 0xFF
                    interlace = bytes[dataStart + 12].toInt() and 0xFF
                }
                "IDAT" -> idat.add(bytes.copyOfRange(dataStart, dataStart + length))
                "IEND" -> break
            }
            offset = dataStart + length + 4
        }
        require(bitDepth == 8) { "只支持 8 位 PNG，实际 $bitDepth" }
        require(interlace == 0) { "不支持隔行 PNG" }
        val channels =
            when (colorType) {
                0 -> 1
                2 -> 3
                6 -> 4
                else -> error("不支持的 PNG 颜色类型：$colorType（只支持灰度 / RGB / RGBA）")
            }
        val raw = inflate(idat)
        val rowBytes = width * channels
        val outWidth = (width + stride - 1) / stride
        val outHeight = (height + stride - 1) / stride
        val out = IntArray(outWidth * outHeight)
        val previous = ByteArray(rowBytes)
        val current = ByteArray(rowBytes)
        var position = 0
        for (y in 0 until height) {
            val filter = raw[position++].toInt() and 0xFF
            System.arraycopy(raw, position, current, 0, rowBytes)
            position += rowBytes
            unfilter(filter, current, previous, channels)
            if (y % stride == 0) {
                val outRow = (y / stride) * outWidth
                for (x in 0 until width step stride) {
                    val base = x * channels
                    val red = current[base].toInt() and 0xFF
                    val green = if (channels >= 3) current[base + 1].toInt() and 0xFF else red
                    val blue = if (channels >= 3) current[base + 2].toInt() and 0xFF else red
                    out[outRow + x / stride] = (red shl 16) or (green shl 8) or blue
                }
            }
            System.arraycopy(current, 0, previous, 0, rowBytes)
        }
        return PngImage(out, outWidth, outHeight)
    }

    /** 把多段 IDAT 拼起来一次 inflate。 */
    private fun inflate(chunks: List<ByteArray>): ByteArray {
        val total = chunks.sumOf { it.size }
        val compressed = ByteArray(total)
        var cursor = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, compressed, cursor, chunk.size)
            cursor += chunk.size
        }
        val inflater = Inflater()
        inflater.setInput(compressed)
        val sink = java.io.ByteArrayOutputStream(total * 4)
        val buffer = ByteArray(1 shl 16)
        try {
            while (!inflater.finished()) {
                val read = inflater.inflate(buffer)
                if (read > 0) {
                    sink.write(buffer, 0, read)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
        } finally {
            inflater.end()
        }
        val result = sink.toByteArray()
        require(result.isNotEmpty()) { "PNG 数据为空" }
        return result
    }

    /** PNG 行滤波逆变换（0 None / 1 Sub / 2 Up / 3 Average / 4 Paeth）。 */
    private fun unfilter(filter: Int, row: ByteArray, previous: ByteArray, bpp: Int) {
        when (filter) {
            0 -> Unit
            1 ->
                for (index in bpp until row.size) {
                    row[index] = (row[index] + row[index - bpp]).toByte()
                }
            2 ->
                for (index in row.indices) {
                    row[index] = (row[index] + previous[index]).toByte()
                }
            3 ->
                for (index in row.indices) {
                    val left = if (index >= bpp) row[index - bpp].toInt() and 0xFF else 0
                    val up = previous[index].toInt() and 0xFF
                    row[index] = (row[index] + ((left + up) / 2)).toByte()
                }
            4 ->
                for (index in row.indices) {
                    val left = if (index >= bpp) row[index - bpp].toInt() and 0xFF else 0
                    val up = previous[index].toInt() and 0xFF
                    val upLeft = if (index >= bpp) previous[index - bpp].toInt() and 0xFF else 0
                    row[index] = (row[index] + paeth(left, up, upLeft)).toByte()
                }
            else -> error("不支持的 PNG 行滤波：$filter")
        }
    }

    /** Paeth 预测子（PNG 规范 9.4）。 */
    private fun paeth(left: Int, up: Int, upLeft: Int): Int {
        val estimate = left + up - upLeft
        val distanceLeft = kotlin.math.abs(estimate - left)
        val distanceUp = kotlin.math.abs(estimate - up)
        val distanceUpLeft = kotlin.math.abs(estimate - upLeft)
        return when {
            distanceLeft <= distanceUp && distanceLeft <= distanceUpLeft -> left
            distanceUp <= distanceUpLeft -> up
            else -> upLeft
        }
    }

    /** 大端 32 位整数。 */
    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
}
