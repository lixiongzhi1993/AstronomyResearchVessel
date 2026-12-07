package com.spacetraveler.universe

/**
 * 预烘的**实体圆面图集静态槽**（`assets/universe/body_disc_static.bin`）的**编解码**。
 *
 * ## 为什么要有这个文件
 *
 * 图集里除地球槽以外的 6 个槽（通用 / 气巨 / 冰巨 / 荒漠 / 冰质 / 月面）内容**永远相同**：
 * 只由预设色板与固定种子决定，与皮肤、观察者、云量都无关。它原来是在进程内**第一次取用时
 * 于主线程逐像素烘**出来的 —— 模拟器 117 ms 看着没事，真机冷进程实测 **6404 ms**
 * （`圆面图集: 建图耗时 静态槽=6404ms`，2026-12-06，见 BUG-0049 第 21 次）。
 * 6.4 s 的主线程阻塞直接把首次进 Stage 打成 ANR；更糟的是真机上应用一旦失焦就变后台，
 * 后台 ANR 走 `am_kill … bg anr` **静默杀**，用户连「等待」都点不到。
 *
 * 所以改成**构建期资产**：离线烘一次、入库，运行时只做一次 `arraycopy`。
 *
 * ## 为什么是裸 ARGB 而不是 PNG
 *
 * 1. **必须保留 alpha**：实体圆面用 `alpha = 覆盖度`（`DISC_AA_BAND_SHARE` 那条临边过渡带），
 *    与深空图集的"加法混合、alpha 恒 255"不同，不能照抄它的裸 RGB 格式。
 * 2. **没有编码器**：主源码禁用 `java.awt` / `javax.imageio`（要能在 Android 上跑），
 *    用 PNG 就得自己写 zlib + 5 种滤波。
 * 3. **APK 打包会自己压**：`assets/` 下的文件默认参与 zip deflate，`AssetManager.open()`
 *    透明解压 ⇒ 裸 ARGB 落盘 1.75 MB，进 APK 后约 0.3–0.5 MB，代码侧零风险。
 *
 * 与 [DeepSkyAtlasFile] 的差别只有两处：magic 不同（`BDSC`）、每像素 4 字节带 alpha。
 *
 * ## 文件布局（小端）
 *
 * | 偏移 | 长度 | 内容 |
 * | --- | --- | --- |
 * | 0 | 4 | magic `BDSC`（ASCII） |
 * | 4 | 1 | 格式版本（[VERSION]） |
 * | 5 | 1 | 保留（写 0） |
 * | 6 | 2 | 宽（像素，u16 小端） |
 * | 8 | 2 | 高（像素，u16 小端） |
 * | 10 | w×h×4 | 行优先 ARGB，每像素一个 i32（小端），**行宽 = 图集总宽** |
 *
 * 存的是"图集行宽"，不是"单槽宽度"：地球槽会在运行时被 `fillEarthDiscSlot` 覆盖写，
 * 所以其余槽在文件里的列偏移必须与运行时一致，否则整条 UV 会错位。
 */
object BodyDiscAtlasFile {

    /** magic 四个字节：`BDSC`（Body Disc Static Cache）。 */
    const val MAGIC: String = "BDSC"
    /** 当前格式版本。改布局必须递增，旧文件会被 [decode] 判为不兼容。 */
    const val VERSION: Int = 1

    /** 头部字节数（magic + 版本 + 保留 + 宽 + 高）。 */
    const val HEADER_BYTES: Int = 10

    /**
     * 编码成文件字节。
     *
     * @param argb 行优先 ARGB（长度必须 = `width × height`）
     * @param width 图集总宽（像素）
     * @param height 图集高（= 单槽边长，像素）
     * @return 完整文件内容
     */
    fun encode(argb: IntArray, width: Int, height: Int): ByteArray {
        require(width in 1..65535 && height in 1..65535) { "尺寸超界：${width}x$height" }
        require(argb.size == width * height) { "ARGB 长度 ${argb.size} 与 ${width}x$height 不符" }
        val out = ByteArray(HEADER_BYTES + argb.size * 4)
        MAGIC.forEachIndexed { index, character -> out[index] = character.code.toByte() }
        out[4] = VERSION.toByte()
        out[5] = 0
        writeShortLittleEndian(out, 6, width)
        writeShortLittleEndian(out, 8, height)
        var offset = HEADER_BYTES
        for (pixel in argb) {
            out[offset] = pixel.toByte()
            out[offset + 1] = (pixel ushr 8).toByte()
            out[offset + 2] = (pixel ushr 16).toByte()
            out[offset + 3] = (pixel ushr 24).toByte()
            offset += 4
        }
        return out
    }

    /**
     * 解码文件字节。
     *
     * 任何不合法（magic / 版本 / 长度）都返回 `null` 而不是抛异常：
     * 资产管理失误只该让画面退回"现场烘"（慢一点），不该让整个天体层起不来。
     *
     * @param bytes 文件内容
     * @return 解码结果；不合法时为 `null`
     */
    fun decode(bytes: ByteArray): BodyDiscStaticPixels? {
        if (bytes.size < HEADER_BYTES) return null
        for (index in MAGIC.indices) {
            if (bytes[index].toInt() != MAGIC[index].code) return null
        }
        if ((bytes[4].toInt() and 0xFF) != VERSION) return null
        val width = readShortLittleEndian(bytes, 6)
        val height = readShortLittleEndian(bytes, 8)
        if (width <= 0 || height <= 0) return null
        val expected = width * height
        if (bytes.size != HEADER_BYTES + expected * 4) return null
        val argb = IntArray(expected)
        var offset = HEADER_BYTES
        for (index in 0 until expected) {
            argb[index] =
                (bytes[offset].toInt() and 0xFF) or
                    ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 3].toInt() and 0xFF) shl 24)
            offset += 4
        }
        return BodyDiscStaticPixels(width = width, height = height, argb = argb)
    }

    /** 写一个 u16 到小端位置（`ByteArray` 只有 `writeShort` 走大端，这里自己拆）。 */
    private fun writeShortLittleEndian(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    /** 读一个 u16（小端）。 */
    private fun readShortLittleEndian(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}

/**
 * 解码出来的静态槽像素。
 *
 * @param width 图集总宽（像素），应当等于 [BODY_DISC_ATLAS_WIDTH_PX]
 * @param height 图集高（= 单槽边长），应当等于 [BODY_DISC_TEXTURE_SIZE_PX]
 * @param argb 行优先 ARGB，长度 = `width × height`；**调用方会把它接进共享缓存，
 *   所以这个数组之后不得被改写**
 */
class BodyDiscStaticPixels(
    /** 图集总宽（像素）。 */
    val width: Int,
    /** 图集高（= 单槽边长，像素）。 */
    val height: Int,
    /** 行优先 ARGB 像素。 */
    val argb: IntArray,
)

/**
 * 预烘静态槽的**文件名**（位于 `assets/universe/` 下）。
 *
 * 由 `BodyDiscStaticBakeTest` 写出、[BODY_DISC_STATIC_ASSET_PATH] 读取、
 * `BodyDiscStaticAssetTest` 校验。改名字要三处一起改。
 */
const val BODY_DISC_STATIC_FILE_NAME = "body_disc_static.bin"
