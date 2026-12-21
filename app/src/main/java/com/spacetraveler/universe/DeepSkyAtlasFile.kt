package com.spacetraveler.universe

/**
 * 离线烘焙形态图集（`assets/deepsky/deep_sky_atlas.bin`）的**编解码**。
 *
 * ## 为什么是裸 RGB 而不是 PNG
 *
 * 三层原因，都是实测 / 硬约束：
 *
 * 1. **没有编码器**：主源码禁用 `java.awt` / `javax.imageio`（要能在 Android 上跑），
 *    单测的 classpath 就是 android.jar，连 `javax.imageio` 都没有 —— 用 PNG 就要自己写
 *    一个 PNG 编解码器（zlib + 5 种滤波），为了省 240 KB 不值得。
 * 2. **运行时更快**：PNG 要解码一次（2048×64 真彩约 15 ms 量级）再拷进位图；
 *    裸 RGB 直接 `setPixels`，没有第二次解压。
 * 3. **可逐字节校验**：`DeepSkyAtlasAssetTest` 直接读这份文件的统计量，
 *    不需要任何图像库，于是"入库的图集有没有糊成一片"能进普通单测。
 *
 * 代价是文件大（393 KB vs PNG 的 156 KB）。它只解一次、只进一张 0.5 MB 的贴图，
 * 与"启动路径上现烘十几秒"相比，体积不是问题。
 *
 * ## 文件布局（小端）
 *
 * | 偏移 | 长度 | 内容 |
 * | --- | --- | --- |
 * | 0 | 4 | magic `DSAT`（ASCII） |
 * | 4 | 1 | 格式版本（[VERSION]） |
 * | 5 | 1 | 保留（写 0） |
 * | 6 | 2 | 宽（像素，u16 小端） |
 * | 8 | 2 | 高（像素，u16 小端） |
 * | 10 | w×h×3 | 行优先 RGB，每像素 3 字节，无 alpha |
 *
 * 不存 alpha：图集用加法混合，alpha 恒为 255（黑 = 什么都不加），
 * 与 `GalaxyPlate` 与 `DeepSkyAtlas` 的约定一致。
 */
object DeepSkyAtlasFile {

    /** magic 四个字节：`DSAT`（Deep Sky ATlas）。 */
    const val MAGIC: String = "DSAT"

    /** 当前格式版本。改布局必须递增，旧文件会被 [decode] 判为不兼容。 */
    const val VERSION: Int = 1

    /** 头部字节数（magic + 版本 + 保留 + 宽 + 高）。 */
    const val HEADER_BYTES: Int = 10

    /**
     * 编码成文件字节。
     *
     * @param rgb 行优先 RGB（长度必须 = `width × height × 3`）
     * @param width 宽（像素）
     * @param height 高（像素）
     * @return 完整文件内容
     */
    fun encode(rgb: ByteArray, width: Int, height: Int): ByteArray {
        require(width in 1..65535 && height in 1..65535) { "尺寸超界：${width}x$height" }
        require(rgb.size == width * height * 3) { "RGB 长度 ${rgb.size} 与 ${width}x$height 不符" }
        val out = ByteArray(HEADER_BYTES + rgb.size)
        MAGIC.forEachIndexed { index, character -> out[index] = character.code.toByte() }
        out[4] = VERSION.toByte()
        out[5] = 0
        writeShortLittleEndian(out, 6, width)
        writeShortLittleEndian(out, 8, height)
        rgb.copyInto(out, HEADER_BYTES)
        return out
    }

    /**
     * 解码文件字节。
     *
     * 任何不合法（magic / 版本 / 长度）都返回 `null` 而不是抛异常：
     * 调用方（启动路径）只能力所能及地回退到解析图集，不该因为资产损坏而崩。
     *
     * @param bytes 文件内容
     * @return 解码结果；不合法时为 `null`
     */
    fun decode(bytes: ByteArray): DeepSkyAtlasPixels? {
        if (bytes.size < HEADER_BYTES) return null
        for (index in MAGIC.indices) {
            if (bytes[index] != MAGIC[index].code.toByte()) return null
        }
        if (bytes[4].toInt() and 0xFF != VERSION) return null
        val width = readShortLittleEndian(bytes, 6)
        val height = readShortLittleEndian(bytes, 8)
        if (width <= 0 || height <= 0) return null
        val expected = width * height * 3
        if (bytes.size != HEADER_BYTES + expected) return null
        return DeepSkyAtlasPixels(
            width = width,
            height = height,
            rgb = bytes.copyOfRange(HEADER_BYTES, HEADER_BYTES + expected),
        )
    }

    /** 写一个 16 位小端整数。 */
    private fun writeShortLittleEndian(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    /** 读一个 16 位小端整数。 */
    private fun readShortLittleEndian(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or ((source[offset + 1].toInt() and 0xFF) shl 8)
}

/**
 * 解码后的形态图集像素。
 *
 * @param width 宽（像素）
 * @param height 高（像素）
 * @param rgb 行优先 RGB，每像素 3 字节
 */
class DeepSkyAtlasPixels(val width: Int, val height: Int, val rgb: ByteArray) {

    /**
     * 取某像素的三个通道（0–255）；越界返回全 0。
     *
     * @param x 列（像素）
     * @param y 行（像素）
     * @return `(红, 绿, 蓝)`
     */
    fun rgbAt(x: Int, y: Int): Triple<Int, Int, Int> {
        if (x !in 0 until width || y !in 0 until height) return Triple(0, 0, 0)
        val offset = (y * width + x) * 3
        return Triple(
            rgb[offset].toInt() and 0xFF,
            rgb[offset + 1].toInt() and 0xFF,
            rgb[offset + 2].toInt() and 0xFF,
        )
    }
}
