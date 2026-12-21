package com.spacetraveler.universe

import android.content.Context
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 深空天体的类型（来自 OpenNGC 的 `Type` 字段与 Abell 星系团表）。
 *
 * 顺序**必须**与 `tools/deep-sky/build_deep_sky_catalog.py` 的 `TYPE_CODES` 一致：
 * 二进制里只存类型码，改动任何一项都要同时改生成脚本并重新生成资产。
 *
 * @param label 中文名（界面与日志用）
 * @param red 显示色红分量（0–1）
 * @param green 显示色绿分量（0–1）
 * @param blue 显示色蓝分量（0–1）
 *
 * 显示色的取法：星系偏蓝白、球状星团偏暖黄、行星状星云偏青 —— 这是观测照片里最容易
 * 辨认的差异，比"一律白色"更有辨识度。
 * **发射类星云的色现在由谱线算**（`universe/NebulaSpectrum.kt`，见
 * `docs/design/universe-visuals.md` §6.15）；这里的 rgb 只对星系 / 星团 / 暗星云生效，
 * 对发射类星云保留为"改谱线表之前的旧值"，让界面与日志仍有一个稳定的类型色
 */
enum class DeepSkyType(val label: String, val red: Float, val green: Float, val blue: Float) {
    GALAXY("星系", 0.74f, 0.82f, 0.98f),
    GALAXY_PAIR("双重星系", 0.78f, 0.84f, 0.98f),
    GALAXY_TRIPLE("三重星系", 0.80f, 0.86f, 0.98f),
    GALAXY_GROUP("星系群", 0.86f, 0.88f, 1.00f),
    PLANETARY_NEBULA("行星状星云", 0.55f, 0.96f, 0.86f),
    HII_REGION("电离氢区", 0.98f, 0.55f, 0.62f),
    NEBULA("星云", 0.86f, 0.62f, 0.72f),
    REFLECTION_NEBULA("反射星云", 0.60f, 0.74f, 1.00f),
    EMISSION_NEBULA("发射星云", 0.98f, 0.50f, 0.58f),
    SUPERNOVA_REMNANT("超新星遗迹", 0.92f, 0.66f, 0.60f),
    OPEN_CLUSTER("疏散星团", 0.82f, 0.90f, 1.00f),
    GLOBULAR_CLUSTER("球状星团", 1.00f, 0.86f, 0.62f),
    CLUSTER_WITH_NEBULA("星团+星云", 0.94f, 0.70f, 0.86f),
    STELLAR_ASSOCIATION("星协", 0.78f, 0.86f, 1.00f),
    DARK_NEBULA("暗星云", 0.42f, 0.46f, 0.56f),
    GALAXY_CLUSTER("星系团", 0.90f, 0.86f, 1.00f),
}

/**
 * 星系的哈勃形态分类（只保留渲染用得上的两维）。
 *
 * 数据来自 OpenNGC 的 `Hubble` 字段，由 `tools/deep-sky/build_deep_sky_catalog.py`
 * 的 `parse_hubble` 压成一个字节。**顺序必须与脚本的 `MORPH_CLASSES` 一致。**
 *
 * @param galaxyClass 粗分类：椭圆 / 透镜 / 旋涡 / 棒旋 / 不规则
 */
enum class GalaxyClass {
    /** 椭圆星系：平滑椭球辉光，没有旋臂也没有盘 */
    ELLIPTICAL,
    /** 透镜星系：有盘但没有可辨的旋臂 */
    LENTICULAR,
    /** 旋涡星系：无棒的旋臂 */
    SPIRAL,
    /** 棒旋星系：有棒 + 旋臂（含 `SAB` 弱棒） */
    BARRED_SPIRAL,
    /** 不规则星系：斑块状，没有对称结构 */
    IRREGULAR,
    /** 星表没记录或无法识别 */
    UNKNOWN,
}

/**
 * 星系的形态。
 *
 * @param galaxyClass 粗分类
 * @param stage 阶段码 0–7：0 a（早型、缠得紧）→ 7 m（麦哲伦型、缠得松）。
 *   对 [GalaxyClass.ELLIPTICAL] 它表示椭率 E0–E7，含义完全不同，别混用
 * @param barred 是否有棒。`SAB`（弱棒）也算 true
 */
data class GalaxyMorphology(
    val galaxyClass: GalaxyClass,
    val stage: Int,
    val barred: Boolean = galaxyClass == GalaxyClass.BARRED_SPIRAL,
) {
    /** 阶段码对应的字母（`a`…`m`），给日志与 HUD 用。 */
    val stageLabel: String
        get() = STAGE_LABELS.getOrElse(stage) { "?" }

    /** 是否属于"有盘"的形态（旋臂类），尘埃带与旋臂生成只对它们有意义。 */
    val isDiscGalaxy: Boolean
        get() = galaxyClass == GalaxyClass.SPIRAL || galaxyClass == GalaxyClass.BARRED_SPIRAL

    companion object {
        /** 形态未知的哨兵值（脚本写 255）。 */
        const val UNKNOWN_CODE = 255

        private val STAGE_LABELS = listOf("a", "ab", "b", "bc", "c", "cd", "d", "m")

        /**
         * 从 1 字节形态码还原：`类序号 × 8 + 阶段`。
         *
         * @param code 星表里的形态码
         * @return 解析出的形态；哨兵值或越界时返回 `null`（调用方按"未知"处理）
         */
        fun fromCode(code: Int): GalaxyMorphology? {
            if (code == UNKNOWN_CODE) return null
            val classIndex = code / STAGE_COUNT
            val stage = code % STAGE_COUNT
            val galaxyClass = GalaxyClass.entries.getOrNull(classIndex) ?: return null
            return GalaxyMorphology(galaxyClass = galaxyClass, stage = stage)
        }

        /** 每个分类占 8 个阶段槽位。 */
        private const val STAGE_COUNT = 8
    }
}

/**
 * 星表里的一个深空天体。
 *
 * @param name 显示名（常用名优先，梅西耶编号已去掉前导零，例如 `M31 Andromeda Galaxy`）
 * @param type 类型
 * @param rightAscensionHours 赤经（小时，0–24）
 * @param declinationDegrees 赤纬（度，−90–+90）
 * @param magnitude 视星等；`null` 表示星表里没有记录（**不要当成 0 等**）
 * @param majorAxisArcmin 长轴（角分）。星团类数据是符号尺寸，见生成脚本
 * @param minorAxisArcmin 短轴（角分）；`null` 表示未记录，按长轴圆形处理
 * @param positionAngleDegrees 位置角（度，从北向东量，0–179）；`null` 表示未记录
 * @param distanceLightYears 距离（光年）；`null` = 没有可靠距离。
 *   只有 Abell 星系团与 `z ≥ 0.01` 的星系才有（红移按哈勃定律估算），
 *   近邻星系**故意留空** —— 它们的红移被本动速度主导，算出来可能是负的
 * @param morphology 星系形态；非星系或未记录时为 `null`
 * @param surfaceBrightness 平均表面亮度（mag/arcsec²，25 mag 等照度内）；`null` = 未记录。
 *   它比总星等更能决定"看起来像不像"：同样 9 等，面亮度 22 的是致密星系、24 的是弥散的一团雾
 * @param redshift 红移（无量纲）；负值 = 蓝移（真实存在，如 M31）；`null` = 未记录
 */
data class DeepSkyObject(
    val name: String,
    val type: DeepSkyType,
    val rightAscensionHours: Float,
    val declinationDegrees: Float,
    val magnitude: Float?,
    val majorAxisArcmin: Float,
    val minorAxisArcmin: Float?,
    val positionAngleDegrees: Float?,
    val distanceLightYears: Float?,
    val morphology: GalaxyMorphology? = null,
    val surfaceBrightness: Float? = null,
    val redshift: Float? = null,
) {
    /** 短轴（角分）：未记录或非法时退回长轴，保证画出来是圆而不是压扁成线。 */
    val effectiveMinorAxisArcmin: Float
        get() = (minorAxisArcmin ?: majorAxisArcmin).takeIf { it > 0f } ?: majorAxisArcmin
}

/**
 * 深空天体的运行时容器。
 *
 * 数据来源与许可见 `app/src/main/assets/deepsky/SOURCE.md`
 * （OpenNGC，CC BY-SA 4.0；Abell / HEASARC，NASA 公共领域）。
 * 二进制格式见 `docs/astronomy/deep-sky-catalog.md`。
 *
 * 这里**不做任何筛选或排序**：生成脚本已经筛好、按赤经排好。
 * 运行时只负责解析，避免"同一份数据在两处各判一次"。
 */
class DeepSkyCatalog(
    val objects: List<DeepSkyObject>,
    /** 来源标识，写进日志便于确认加载的是哪份数据。 */
    val source: String,
) {

    companion object {
        /** 资产路径：构建期由 `tools/deep-sky/build_deep_sky_catalog.py` 生成。 */
        const val DEFAULT_ASSET_PATH = "deepsky/deep_sky_catalog.bin"

        /** 文件头长度：魔数 4 + 版本 2 + 数量 4。 */
        private const val HEADER_BYTES = 10

        /** 每条记录的定长部分：见格式说明（名字之外的部分）。 */
        private const val RECORD_FIXED_BYTES = 23

        private val MAGIC = byteArrayOf(0x44, 0x53, 0x43, 0x33) // "DSC3"
        private const val FORMAT_VERSION = 3

        /** 表面亮度编码零点（mag/arcsec²）：星表里存的是 `round((sb - 15) × 10)`。 */
        private const val SURFACE_BRIGHTNESS_OFFSET = 15f

        /** 表面亮度编码步长：0.1 mag/arcsec²。 */
        private const val SURFACE_BRIGHTNESS_STEP = 10f

        /** 表面亮度未知的哨兵值。 */
        private const val NO_SURFACE_BRIGHTNESS = 255

        /** 红移编码倍数：星表里存的是 `round(z × 1_000_000)`。 */
        private const val REDSHIFT_SCALE = 1_000_000f

        /**
         * 从 assets 读深空星表。
         *
         * 失败时返回 `null` 而不是抛异常：深空天体是画面元素，
         * 读不到应该降级（星空照常，只是少了星系 / 星云），不该让整个 Stage 起不来。
         *
         * @param assetPath 相对 assets 根的路径
         * @return 解析好的星表；文件缺失 / 魔数不符 / 长度不匹配时返回 null
         */
        fun load(context: Context, assetPath: String = DEFAULT_ASSET_PATH): DeepSkyCatalog? =
            try {
                val bytes = context.assets.open(assetPath).use { it.readBytes() }
                parse(bytes, source = "asset://$assetPath")
            } catch (t: Throwable) {
                Log.w(TAG_DEEP_SKY, "DEEP-SKY: 读取失败 $assetPath -> ${t.message}")
                null
            }

        /**
         * 解析星表字节（小端序）。
         *
         * 对长度做严格校验，任何一项不符就整体判失败 ——
         * 半个星表比没有星表更糟（会随机缺掉一部分天区，肉眼完全看不出来是数据问题）。
         */
        fun parse(bytes: ByteArray, source: String): DeepSkyCatalog? {
            if (bytes.size < HEADER_BYTES) {
                Log.w(TAG_DEEP_SKY, "DEEP-SKY: 文件过短 ${bytes.size} < $HEADER_BYTES")
                return null
            }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            val magic = ByteArray(4).also { buffer.get(it) }
            if (!magic.contentEquals(MAGIC)) {
                Log.w(TAG_DEEP_SKY, "DEEP-SKY: 魔数不符 ${magic.toHexString()}")
                return null
            }
            val version = buffer.short.toInt() and 0xFFFF
            if (version != FORMAT_VERSION) {
                Log.w(TAG_DEEP_SKY, "DEEP-SKY: 版本 $version != $FORMAT_VERSION")
                return null
            }
            val count = buffer.int
            if (count < 0) {
                Log.w(TAG_DEEP_SKY, "DEEP-SKY: 数量非法 $count")
                return null
            }

            val objects = ArrayList<DeepSkyObject>(count)
            repeat(count) {
                if (buffer.remaining() < RECORD_FIXED_BYTES) {
                    Log.w(TAG_DEEP_SKY, "DEEP-SKY: 第 ${objects.size + 1} 条记录被截断")
                    return null
                }
                val raRaw = buffer.short.toInt() and 0xFFFF
                val decRaw = buffer.short.toInt()
                val magRaw = buffer.get().toInt() and 0xFF
                val majorRaw = buffer.short.toInt() and 0xFFFF
                val minorRaw = buffer.short.toInt() and 0xFFFF
                val angleRaw = buffer.short.toInt()
                val distanceKly = buffer.int
                val typeCode = buffer.get().toInt() and 0xFF
                val morphologyCode = buffer.get().toInt() and 0xFF
                val surfaceBrightnessRaw = buffer.get().toInt() and 0xFF
                val redshiftRaw = buffer.int
                val nameLength = buffer.get().toInt() and 0xFF

                if (buffer.remaining() < nameLength) {
                    Log.w(TAG_DEEP_SKY, "DEEP-SKY: 第 ${objects.size + 1} 条名字被截断")
                    return null
                }
                val nameBytes = ByteArray(nameLength).also { buffer.get(it) }
                val name = String(nameBytes, Charsets.UTF_8)

                val type =
                    DeepSkyType.entries.getOrNull(typeCode)
                        ?: run {
                            Log.w(TAG_DEEP_SKY, "DEEP-SKY: 未知类型码 $typeCode（$name），整表判失败")
                            return null
                        }

                objects +=
                    DeepSkyObject(
                        name = name,
                        type = type,
                        rightAscensionHours = raRaw / 65535f * 24f,
                        declinationDegrees = (decRaw + 32768) / 65535f * 180f - 90f,
                        magnitude = if (magRaw == NO_MAGNITUDE) null else magRaw / 10f - 5f,
                        majorAxisArcmin = majorRaw / 100f,
                        minorAxisArcmin = if (minorRaw == 0) null else minorRaw / 100f,
                        positionAngleDegrees = if (angleRaw < 0) null else angleRaw.toFloat(),
                        distanceLightYears = if (distanceKly <= 0) null else distanceKly * 1000f,
                        morphology = GalaxyMorphology.fromCode(morphologyCode),
                        surfaceBrightness =
                            if (surfaceBrightnessRaw == NO_SURFACE_BRIGHTNESS) {
                                null
                            } else {
                                surfaceBrightnessRaw / SURFACE_BRIGHTNESS_STEP + SURFACE_BRIGHTNESS_OFFSET
                            },
                        // 0 是"没有记录"的哨兵：真实红移恰为 0 的星系不存在，
                        // 而蓝移（M31）是负值，不会被误判成缺失。
                        redshift = if (redshiftRaw == 0) null else redshiftRaw / REDSHIFT_SCALE,
                    )
            }

            if (buffer.hasRemaining()) {
                Log.w(TAG_DEEP_SKY, "DEEP-SKY: 文件末尾还有 ${buffer.remaining()} 字节未解析")
            }
            Log.i(
                TAG_DEEP_SKY,
                "DEEP-SKY: $source -> ${objects.size} 个天体（" +
                    objects.groupingBy { it.type }.eachCount().entries.joinToString { "${it.key.label}=${it.value}" } +
                    "），形态已记录 ${objects.count { it.morphology != null }} 个，" +
                    "表面亮度已记录 ${objects.count { it.surfaceBrightness != null }} 个，" +
                    "红移已记录 ${objects.count { it.redshift != null }} 个",
            )
            return DeepSkyCatalog(objects = objects, source = source)
        }

        /** 星等字段的"没有记录"哨兵值。 */
        private const val NO_MAGNITUDE = 255
    }
}

private fun ByteArray.toHexString(): String = joinToString(" ") { String.format("%02X", it) }

private const val TAG_DEEP_SKY = "SpaceTraveler"
