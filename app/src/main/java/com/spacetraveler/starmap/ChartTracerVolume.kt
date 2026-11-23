package com.spacetraveler.starmap

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 可观测宇宙星图里的**示踪样本**：壳内除近处星系群以外的密度来源。
 *
 * 两个用途：
 * 1. **类星体点云**（`quasars`）：Quaia G<20.0 的实测位置（75.6 万个），
 *    在沙盘上勾出宇宙网状结构的亮纤维；
 * 2. **统计延续密度**（`fog`）：同一张 160³ 格子上的密度场，用来补两类空白 ——
 *    银道遮挡带（|b| < 22°，Gaia + unWISE 看不到）、以及类星体样本到不了的外层
 *    （约 6800 Mpc 以外到壳内）。**这一层不是实测天体**，是同一套 ΛCDM 参数下
 *    冻结的一次高斯随机场（`tools/prepare_observable_tracers.py`，seed 20261112，运行时不可调）。
 *
 * ## 文件布局（`pre_dev_sky_lab` 的 `observable-tracers.bin`，**大端**，与子项目逐字节一致）
 *
 * ```
 * char[4]  "UW3D"
 * uint32   version = 1
 * uint32   quasarCount = 755850
 * uint32   resolution = 160                 // 密度格子每边格数（必须等于 StructureFog.RESOLUTION）
 * float32  halfExtentMpc = 14600            // 立方体半边长；坐标**已经是 Mpc**，不用再乘它
 * float32[quasarCount * 3]                  // 类星体 xyz（Mpc），画面坐标 (SGX, SGZ, −SGY)
 * float32[resolution^3]                     // 延续密度，x 最快；没有延续的格子是 0
 * ```
 *
 * **坐标不要再除/乘 `halfExtentMpc`**：脚本写出去的就是 Mpc。`halfExtentMpc` 只用来判断
 * 「这个点在不在格子里」与核对格子尺寸 —— 早期版本曾把它当归一化因子，导致整片宇宙缩成一个点。
 *
 * ## 量纲与自洽检查
 *
 * - 类星体最远约 7250 Mpc（z ≈ 4，光度距离上限），**不等于**壳半径 13930 Mpc；
 * - 壳内 7250–13550 Mpc 那一段的亮度全部来自 `fog`（统计场），不要写成"观测到"；
 * - 与 `ChartCatalog` 的星系群（最远 773 Mpc）共用同一套超星系坐标，单位同为 Mpc。
 *
 * ## 体积纪律（读全量 ≈ 9 MB 点 + 16 MB 密度场 = 25 MB）
 *
 * - 只在**沙盘第一次要画宇宙网状结构**时读一次，读完走 [loadCached] 缓存；
 * - `fog` 可以不要（`includeFog = false`，省 16 MB）—— 只画点云时不读；
 * - 必须在后台线程读：25 MB 解析在本机约 200–400 ms，主线程读会掉帧。
 *
 * 许可见 `app/src/main/assets/starmap/SOURCE.md`（Quaia = CC BY 4.0，**发布必须署名**）。
 */
class ChartTracerVolume private constructor(
    /**
     * 类星体位置，xyz 交错，**单位 Mpc**，超星系直角坐标（`X=SGX, Y=SGZ, Z=−SGY`）。
     * 用 `FloatArray` 而不是 `List<ChartVector>`：75.6 万点建 75.6 万个对象会给 GC 添无谓压力。
     */
    val quasarXyzMpc: FloatArray,
    /** 密度格子每边格数；`fog` 为空时无意义（但仍是文件里的声明值，用于核对）。 */
    val resolution: Int,
    /** 立方体半边长（Mpc）。**只用于范围判断与尺寸核对**，不参与坐标换算。 */
    val halfExtentMpc: Double,
    /** 统计延续密度，x 最快：`(z * res + y) * res + x`；`includeFog = false` 时为空数组。 */
    val fog: FloatArray,
) {
    /** 类星体个数。画点云时据此决定每帧取点上限。 */
    val quasarCount: Int get() = quasarXyzMpc.size / 3

    /** 是否带密度场。没带就只能画点云，画不了体积吸收与遮挡带补齐。 */
    val hasFog: Boolean get() = fog.isNotEmpty()

    /** 取第 [index] 个类星体的位置（Mpc）。越界抛 [IndexOutOfBoundsException]，调用方自己钳。 */
    fun quasarAt(index: Int): ChartVector {
        val base = index * 3
        return ChartVector(
            quasarXyzMpc[base].toDouble(),
            quasarXyzMpc[base + 1].toDouble(),
            quasarXyzMpc[base + 2].toDouble(),
        )
    }

    companion object {
        /** 子项目写死的魔数，读错说明拿错了文件。 */
        private const val MAGIC = "UW3D"

        /** 当前唯一支持的版本。 */
        private const val VERSION = 1

        /** 资产路径（APK 内）。 */
        const val ASSET_PATH = "starmap/observable-tracers.bin"

        /** 文件头长度：魔数 4 + 版本 4 + 点数 4 + 格子 4 + 半宽 4。 */
        private const val HEADER_SIZE = 20

        /** 缓存：沙盘一局只读一次。`null` = 还没读过。 */
        @Volatile
        private var cachedFull: ChartTracerVolume? = null

        /**
         * 读并缓存完整版本（点云 + 密度场）。
         *
         * @param openAsset 由调用方注入（生产用 `assets.open(ASSET_PATH)`，单测用文件流），
         *   这样本类不依赖 `android.content.res.AssetManager`。
         * @throws IllegalStateException 魔数 / 版本不符，或数据长度不足（资产被截断）。
         */
        fun loadCached(openAsset: () -> InputStream): ChartTracerVolume {
            cachedFull?.let { return it }
            synchronized(this) {
                cachedFull?.let { return it }
                val loaded = load(openAsset, includeFog = true)
                cachedFull = loaded
                return loaded
            }
        }

        /** 丢掉缓存（只给测试与「释放内存」用；生产不需要主动调）。 */
        fun clearCache() {
            synchronized(this) {
                cachedFull = null
            }
        }

        /**
         * 解析一份示踪样本文件。
         *
         * @param includeFog 是否读密度场。false 时跳过尾部 16 MB（解压省不掉，但内存省得掉）。
         * @throws IllegalStateException 魔数 / 版本 / 长度不符。
         */
        fun load(openAsset: () -> InputStream, includeFog: Boolean): ChartTracerVolume {
            val raw = openAsset().use { stream ->
                DataInputStream(BufferedInputStream(stream, 1 shl 16)).readBytes()
            }
            return parse(raw, includeFog)
        }

        /**
         * 从内存字节解析（单测与预读过的资产都走这里）。
         *
         * 整块转成大端 float 视图一次读完，避免 75 万次 `readFloat`。
         */
        fun parse(raw: ByteArray, includeFog: Boolean): ChartTracerVolume {
            require(raw.size >= HEADER_SIZE) { "示踪样本不足 $HEADER_SIZE 字节，实际 ${raw.size}" }
            val header = ByteBuffer.wrap(raw, 0, HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
            val magic = ByteArray(4).also { header.get(it) }
            check(String(magic, Charsets.US_ASCII) == MAGIC) {
                "示踪样本魔数不是 $MAGIC（读到了 ${String(magic, Charsets.US_ASCII)}）"
            }
            val version = header.int
            check(version == VERSION) { "示踪样本版本 $version 不认识（本工程只认 $VERSION）" }
            val quasarCount = header.int
            val resolution = header.int
            val halfExtent = header.float.toDouble()
            check(quasarCount > 0) { "示踪样本里没有类星体（count=$quasarCount）" }
            check(resolution > 0) { "示踪样本密度格子边长非法（res=$resolution）" }
            check(halfExtent > 0.0) { "示踪样本立方体半宽非法（$halfExtent Mpc）" }

            val quasarFloatCount = quasarCount.toLong() * 3L
            val fogFloatCount = resolution.toLong() * resolution * resolution
            val required = HEADER_SIZE.toLong() + quasarFloatCount * 4L + if (includeFog) fogFloatCount * 4L else 0L
            check(raw.size.toLong() >= required) {
                "示踪样本被截断：至少需要 $required 字节（含密度场），实际 ${raw.size}"
            }

            val floats = ByteBuffer.wrap(raw, HEADER_SIZE, raw.size - HEADER_SIZE)
                .order(ByteOrder.BIG_ENDIAN)
                .asFloatBuffer()

            val quasarXyz = FloatArray(quasarCount * 3)
            for (index in quasarXyz.indices) quasarXyz[index] = floats.get(index)

            val fog = if (includeFog) {
                FloatArray(fogFloatCount.toInt()).also { target ->
                    for (index in target.indices) target[index] = floats.get(quasarCount * 3 + index)
                }
            } else {
                FloatArray(0)
            }

            return ChartTracerVolume(
                quasarXyzMpc = quasarXyz,
                resolution = resolution,
                halfExtentMpc = halfExtent,
                fog = fog,
            )
        }
    }
}
