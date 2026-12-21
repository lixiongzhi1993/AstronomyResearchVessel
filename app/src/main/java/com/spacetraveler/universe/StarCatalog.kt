package com.spacetraveler.universe

import android.content.Context
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 星表里的一颗恒星。
 *
 * @param rightAscensionHours 赤经（小时，0–24）。对应天球经度，是**观测者看到的位置**
 * @param declinationDegrees 赤纬（度，−90–+90）。+90 是北天极
 * @param magnitude 视星等。**越小越亮**，全天最亮恒星天狼星为 −1.46
 * @param colorIndex B−V 色指数。0.0 ≈ 10000 K 蓝白，0.65 ≈ 太阳色，1.8 ≈ 橙红
 * @param distanceParsecs 距离（秒差距）；`null` = 星表未记录（HYG 用 100000 当哨兵）
 * @param spectralType 光谱型；`null` = 未记录或无法解析。
 *   **B−V 是退化的**（红矮星与红巨星可以同一个 B−V），所以判断"能不能看出圆面"必须看它
 */
data class CatalogStar(
    val rightAscensionHours: Float,
    val declinationDegrees: Float,
    val magnitude: Float,
    val colorIndex: Float,
    val distanceParsecs: Float? = null,
    val spectralType: SpectralType? = null,
)

/**
 * 光谱型（只有"画星点"用得上的两维）。
 *
 * @param stellarClass 光谱类 O→M。决定色温与半径的大致量级
 * @param luminosity 光度级。决定它是矮星还是巨星/超巨星
 */
data class SpectralType(
    val stellarClass: StellarClass,
    val luminosity: LuminosityClass,
)

/** 光谱类（O 最热、M 最冷）。表中没收录的（白矮星 `DA`、亚矮星 `sdB` 等）归入 [UNKNOWN]。 */
enum class StellarClass {
    O, B, A, F, G, K, M, UNKNOWN;

    companion object {
        /** 编码时"未知"用的哨兵值。 */
        const val UNKNOWN_SPECTRAL_CODE = 255

        /** 每个光谱类占 6 个槽位，够装下 [LuminosityClass] 的 6 档。 */
        const val LUMINOSITY_CODE_COUNT = 6

        /**
         * 从编码值还原光谱型：`光谱类序号 × 6 + 光度级序号`。
         *
         * @param code 星表里的 1 字节光谱码
         * @return 解析出的光谱型；哨兵值或越界时返回 `null`（调用方按"未知"处理）
         */
        fun fromCode(code: Int): SpectralType? {
            if (code == UNKNOWN_SPECTRAL_CODE) return null
            val classIndex = code / LUMINOSITY_CODE_COUNT
            val luminosityIndex = code % LUMINOSITY_CODE_COUNT
            val stellarClass = StellarClass.entries.getOrNull(classIndex) ?: return null
            val luminosity = LuminosityClass.entries.getOrNull(luminosityIndex) ?: return null
            return SpectralType(stellarClass, luminosity)
        }
    }
}

/** 光度级（Yerkes）：I 超巨星 → V 主序。[UNKNOWN] 表示光谱串里没写。 */
enum class LuminosityClass { SUPERGIANT, BRIGHT_GIANT, GIANT, SUBGIANT, MAIN_SEQUENCE, UNKNOWN }

/**
 * 星表的运行时容器。
 *
 * 数据来源与许可见 `docs/astronomy/SOURCE.md`（HYG v4.1，CC BY-SA 4.0）。
 * 二进制格式见 `docs/astronomy/star-catalog.md`。
 */
class StarCatalog(
    val stars: List<CatalogStar>,
    /** 来源标识，写进日志便于确认加载的是哪份数据。 */
    val source: String,
) {
    /** 该星表里最亮的星等（最小数值），用于亮度映射时定标。 */
    val brightestMagnitude: Float = stars.minOfOrNull { it.magnitude } ?: 0f

    companion object {
        /** 资产路径：构建期由 `tools/star-catalog/build_star_catalog.ps1` 生成。 */
        const val DEFAULT_ASSET_PATH = "stars/star_catalog.bin"

        /** 文件头长度：魔数 4 + 版本 2 + 数量 4。 */
        private const val HEADER_BYTES = 10

        /** 每颗星的字节数：RA 2 + Dec 2 + mag 1 + ci 1 + dist 2 + spect 1。 */
        private const val STAR_BYTES = 9

        /** 距离编码步长（秒差距）：星表里存的是 `round(pc / 0.1)`。 */
        private const val DISTANCE_STEP_PARSECS = 0.1f

        /**
         * 从 assets 读星表。
         *
         * 失败时返回 `null` 而不是抛异常：星空是画面元素，
         * 读不到应该降级（调用方可以用程序化星图兜底），不该让整个 Stage 起不来。
         *
         * @param assetPath 相对 assets 根的路径
         * @return 解析好的星表；文件缺失 / 魔数不符 / 长度不匹配时返回 null
         */
        fun load(context: Context, assetPath: String = DEFAULT_ASSET_PATH): StarCatalog? =
            try {
                val bytes = context.assets.open(assetPath).use { it.readBytes() }
                parse(bytes, source = "asset://$assetPath")
            } catch (t: Throwable) {
                Log.w(TAG_STAR_CATALOG, "STAR-CATALOG: 读取失败 $assetPath -> ${t.message}")
                null
            }

        /**
         * 解析星表字节。
         *
         * 小端序；对长度做严格校验，任何一项不符就整体判失败 ——
         * 半个星表比没有星表更糟（星空会缺掉一部分天区，肉眼看不出来但难以排查）。
         */
        fun parse(bytes: ByteArray, source: String): StarCatalog? {
            if (bytes.size < HEADER_BYTES) {
                Log.w(TAG_STAR_CATALOG, "STAR-CATALOG: 文件过短 ${bytes.size} < $HEADER_BYTES")
                return null
            }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            val magic = ByteArray(4).also { buffer.get(it) }
            if (!magic.contentEquals(MAGIC)) {
                Log.w(TAG_STAR_CATALOG, "STAR-CATALOG: 魔数不符 ${magic.toHex()}")
                return null
            }
            val version = buffer.short.toInt() and 0xFFFF
            if (version != FORMAT_VERSION) {
                Log.w(TAG_STAR_CATALOG, "STAR-CATALOG: 版本 $version != $FORMAT_VERSION")
                return null
            }
            val count = buffer.int
            val expected = HEADER_BYTES + count * STAR_BYTES
            if (count < 0 || bytes.size != expected) {
                Log.w(
                    TAG_STAR_CATALOG,
                    "STAR-CATALOG: 长度不符 count=$count 期望 $expected 实际 ${bytes.size}",
                )
                return null
            }

            val stars = ArrayList<CatalogStar>(count)
            repeat(count) {
                val raRaw = buffer.short.toInt() and 0xFFFF
                val decRaw = buffer.short.toInt() // 有符号：中心在 0 附近
                val magRaw = buffer.get().toInt() and 0xFF
                val ciRaw = buffer.get().toInt() and 0xFF
                val distRaw = buffer.short.toInt() and 0xFFFF
                val spectRaw = buffer.get().toInt() and 0xFF

                stars +=
                    CatalogStar(
                        rightAscensionHours = raRaw / 65535f * 24f,
                        declinationDegrees = (decRaw + 32768) / 65535f * 180f - 90f,
                        magnitude = magRaw / 20f - 2f,
                        colorIndex = ciRaw / 40f - 0.5f,
                        distanceParsecs = if (distRaw == 0) null else distRaw * DISTANCE_STEP_PARSECS,
                        spectralType = StellarClass.fromCode(spectRaw),
                    )
            }

            Log.i(
                TAG_STAR_CATALOG,
                "STAR-CATALOG: $source -> ${stars.size} 颗，星等 ${stars.minOf { it.magnitude }}..${stars.maxOf { it.magnitude }}，" +
                    "距离已记录 ${stars.count { it.distanceParsecs != null }} 颗，" +
                    "光谱型已记录 ${stars.count { it.spectralType != null }} 颗",
            )
            return StarCatalog(stars = stars, source = source)
        }

        private val MAGIC = byteArrayOf(0x53, 0x54, 0x43, 0x32) // "STC2"
        private const val FORMAT_VERSION = 2
    }
}

private fun ByteArray.toHex(): String = joinToString(" ") { String.format("%02X", it) }

private const val TAG_STAR_CATALOG = "SpaceTraveler"
