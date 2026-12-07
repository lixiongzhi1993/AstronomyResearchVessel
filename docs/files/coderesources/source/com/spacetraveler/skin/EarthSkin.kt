package com.spacetraveler.skin

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow

/**
 * 一颗**真实地球**的皮肤：等距圆柱的反照率 + 高程，按方向双线性采样。
 *
 * ## 为什么要有这个类（而不是继续用程序化色板）
 *
 * 2026-11-20 负责人反馈的核心问题：「外部看到一颗绿色星球，落地却是灰白地面」。
 * 根因是同一个天体被四套公式各画了一遍（见 `docs/architecture/ADR-0023-planet-skin-single-source.md`）。
 * 这里给出**一份**数据源：从太空到落地都读同一张真实地图，颜色不再由"哪一带"决定。
 *
 * ## 坐标约定（与 `SurfaceGeo` 逐条一致，不能各写一套）
 *
 * | 量 | 定义 |
 * | --- | --- |
 * | 极轴 | `+Y`（`SurfaceGeo.POLE_AXIS`） |
 * | 纬度 | `asin(direction.y)`，北正 |
 * | 本初子午线 | `+Z`；经度 `atan2(x, z)`，向东增大 |
 * | 贴图 u | `(lon + π) / 2π`，0 = 西经 180°（与 Natural Earth / Blue Marble 同向） |
 * | 贴图 v | `(π/2 − lat) / π`，0 = 北极 |
 *
 * ## 单位与量纲
 *
 * - 反照率存 **sRGB 8 位**（`0xRRGGBB`），采样时转线性；存 sRGB 是因为 8 位线性色在暗部会阶跃。
 * - 高程存**米（Float）**，负值 = 海面以下。真实数据里 −10 400 m 到 +6 500 m 都有。
 * - `footprintRad` 是**一个采样在天球上跨越的弧度**（不是像素、不是米）。
 *   它决定从哪一级 mip 取色：一个像素只能表示它覆盖范围内的平均值，取更细的层只会得到闪烁。
 *
 * ## 内存
 *
 * 2048×1024 的 ARGB 是 8 MB，四级 mip 合计约 11 MB；高程另占 2 MB。
 * 这是**一颗天体**的成本，不做全局缓存（模拟器的贴图池很小，见 KB C30）。
 */
class EarthSkin private constructor(
    /** 反照率各级的边长（像素）；下标 0 最细。 */
    private val albedoWidths: IntArray,
    /** 反照率各级的 ARGB（`0xRRGGBB`，未含 alpha）扁平数组。 */
    private val albedoLevels: Array<IntArray>,
    /** 高程图的宽（像素）。 */
    val heightWidth: Int,
    /** 高程图的高（像素）。 */
    val heightHeight: Int,
    /** 高程（米），行优先，第 0 行 = 北极。 */
    private val elevationMeters: FloatArray,
) {

    /** 反照率最细一级的宽度（像素）；对外只用于日志与调试断言。 */
    val albedoWidth: Int get() = albedoWidths[0]

    /** 反照率最细一级的高度（像素）。 */
    val albedoHeight: Int get() = albedoWidths[0] / 2

    /** mip 级数（含第 0 级）。 */
    val levelCount: Int get() = albedoLevels.size

    /**
     * 按方向与足迹取一个皮肤样本。
     *
     * @param direction 天体固定系的**单位**方向（本类内部会容忍未归一化输入）
     * @param footprintRad 采样足迹（弧度）；`≤ 0` 视为最细一级
     * @return 线性反照率 + 高程 + 是否海洋
     */
    fun sample(direction: DoubleVec3, footprintRad: Double): EarthSkinSample {
        val length = direction.length()
        val unit = if (length > 1e-9) direction * (1.0 / length) else DoubleVec3.NORTH_POLE
        val level = levelForFootprintRad(footprintRad)
        val color = albedoSrgbAt(unit, level)
        val height = elevationMetersAt(unit)
        return EarthSkinSample(
            redLinear = srgbByteToLinear((color shr 16) and 0xFF),
            greenLinear = srgbByteToLinear((color shr 8) and 0xFF),
            blueLinear = srgbByteToLinear(color and 0xFF),
            heightMeters = height,
            isOcean = height < 0.0,
            level = level,
        )
    }

    /**
     * 按足迹选 mip 级：取**满足"一个纹素不大于足迹"的最粗一级**。
     *
     * 为什么不是"越细越好"：T1 的顶点间距是 4.3°，如果直接采 2048 宽的图
     * （0.18°/纹素），一个顶点值就代表不了它覆盖的 24 个纹素 ——
     * 采到的是其中随机一个，相邻顶点之间因此毫无相关性，画面上就是**花斑**
     * （`landing-and-terrain.md` §5.2 记过同一个坑）。
     *
     * 反过来，太粗也不行：4.3° 的顶点至少该看到大洲轮廓。
     * 当前的 4 级 mip（2048 / 1024 / 512 / 256）在 4.3° 处落到最粗一级（256 px ≈ 1.4°/纹素）。
     *
     * @param footprintRad 采样足迹（弧度）；`≤ 0` 视为最细一级
     */
    fun levelForFootprintRad(footprintRad: Double): Int {
        if (footprintRad <= 0.0) return 0
        var level = 0
        for (candidate in 1 until albedoLevels.size) {
            val texelAngle = TWO_PI / albedoWidths[candidate].toDouble()
            if (texelAngle > footprintRad) break
            level = candidate
        }
        return level
    }

    /** 反照率的 sRGB 字节（`0xRRGGBB`），双线性。 */
    fun albedoSrgbAt(direction: DoubleVec3, level: Int = 0): Int {
        val clampedLevel = level.coerceIn(0, albedoLevels.size - 1)
        val width = albedoWidths[clampedLevel]
        val height = width / 2
        val texels = albedoLevels[clampedLevel]
        val (u, v) = uvOf(direction)
        return bilinearColor(texels, width, height, u, v)
    }

    /**
     * 高程（米），双线性。
     *
     * 用途只有一个：判断海面与陆地、给海岸带一点过渡。**不做地形起伏** ——
     * 10 km/纹素的 DEM 采不到米级起伏，米级细节由 `TerrainHeightField` 的程序化频带负责。
     *
     * 2026-11-20 起它多了一个用途：`ElevationDemTerrainRelief` 拿它当**地形基座**
     * （`docs/architecture/ADR-0023-planet-skin-single-source.md` E4 之后的新增途径）。
     * 那一层只取"大洲 / 海盆 / 山脉走向"，米级细节仍由程序化补，
     * 所以这里"不做起伏"的结论没有变。
     */
    fun elevationMetersAt(direction: DoubleVec3): Float =
        elevationMetersAt(direction.x, direction.y, direction.z)

    /**
     * [elevationMetersAt] 的**零分配标量重载**（热循环用）。
     *
     * 为什么必须零分配：`TerrainHeightField.heightM(x, y, z)` 在 T2 曲壳带每帧被调用数千次，
     * 每次建一个 `DoubleVec3` 会把这条路径变成分配热点（`TerrainScalarOverloadTest` 锁的就是
     * "标量与向量逐位相同"，也就意味着两条路径必须能共用同一段数学）。
     *
     * @param x 天体固定系的方向 X 分量（不要求单位长度）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     */
    fun elevationMetersAt(x: Double, y: Double, z: Double): Float =
        withUv(x, y, z) { u, v -> bilinearFloat(elevationMeters, heightWidth, heightHeight, u, v) }

    /**
     * **反照率（线性 RGB）的零分配采样**：按足迹自动选 mip 级，结果写进 [out]。
     *
     * 与 [albedoSrgbAt] 是同一个双线性实现，差别只有三处：
     *
     * 1. 从标量方向进入（不建 `DoubleVec3`，供逐顶点 / 逐纹素热循环调用）；
     * 2. **按足迹选级**（[levelForFootprintRad]）—— 直接采第 0 级会在远处产生花斑，
     *    这正是 T1 顶点色当初踩过的坑（`landing-and-terrain.md` §5.2）；
     * 3. sRGB → 线性走 256 项查表（[LINEAR_FROM_SRGB]），不是每次三次 `pow`。
     *
     * 双线性混合仍发生在 **sRGB 字节空间**，与 [albedoSrgbAt] / [sample] 完全一致 ——
     * 否则 CPU 顶点色会与 GPU 的 `sRGB` 采样器差一档亮度，跨带时肉眼可见。
     *
     * @param x 天体固定系的方向 X 分量（不要求单位长度）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintRad 采样足迹（弧度）；`≤ 0` 视为最细一级
     * @param out 写入线性反照率（复用容器，调用方自备）
     */
    fun albedoLinearInto(
        x: Double,
        y: Double,
        z: Double,
        footprintRad: Double,
        out: MutableLinearRgb,
    ) {
        val level = levelForFootprintRad(footprintRad).coerceIn(0, albedoLevels.size - 1)
        val width = albedoWidths[level]
        val texels = albedoLevels[level]
        withUv(x, y, z) { u, v ->
            val packed = bilinearColor(texels, width, width / 2, u, v)
            out.set(
                LINEAR_FROM_SRGB[(packed shr 16) and 0xFF],
                LINEAR_FROM_SRGB[(packed shr 8) and 0xFF],
                LINEAR_FROM_SRGB[packed and 0xFF],
            )
        }
    }

    /**
     * 方向 → 贴图 uv（`u` 向西经 180° 为 0，`v` 向北极为 0），都夹在 `[0, 1)`。
     */
    fun uvOf(direction: DoubleVec3): Pair<Double, Double> =
        withUv(direction.x, direction.y, direction.z) { u, v -> Pair(u, v) }

    /**
     * 方向 → uv 的**零分配版本**：把 `(u, v)` 交给 [block]，全程不建中间对象。
     *
     * [uvOf] 与 [elevationMetersAt] 的标量重载都走这里，所以"u 怎么环绕、v 怎么夹边"
     * 只有一份实现 —— 两处各写一遍必然漂移，而漂移的表现是"同一方向取到两个高程"。
     *
     * @param x 方向 X 分量（不要求单位长度；长度过小时按北极处理，与 `DoubleVec3.NORTH_POLE` 一致）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param block 接收 `(u, v)`，返回值原样传出
     */
    private inline fun <R> withUv(x: Double, y: Double, z: Double, block: (Double, Double) -> R): R {
        val length = Math.sqrt(x * x + y * y + z * z)
        // 退化为零向量时用北极：与旧 `uvOf` 里 `DoubleVec3.NORTH_POLE` 的分支一致
        val unitX = if (length > NORMALIZE_EPSILON) x / length else 0.0
        val unitY = if (length > NORMALIZE_EPSILON) y / length else 1.0
        val unitZ = if (length > NORMALIZE_EPSILON) z / length else 0.0
        val latitude = asin(unitY.coerceIn(-1.0, 1.0))
        val longitude = atan2(unitX, unitZ)
        val u = (longitude + Math.PI) / TWO_PI
        val v = (Math.PI / 2.0 - latitude) / Math.PI
        return block(u - floor(u), v.coerceIn(0.0, 1.0 - UV_EPSILON))
    }

    companion object {
        /** 2π，避免逐次调用 `Math.PI * 2`。 */
        private const val TWO_PI: Double = Math.PI * 2.0

        /** v 轴上限留一点余量，保证 `v * height` 不会等于 `height`。 */
        private const val UV_EPSILON: Double = 1e-9

        /**
         * 方向长度小于它就当作退化输入、按北极处理。
         *
         * 与 `DoubleVec3` 的归一化阈值（1e-12）**不是**同一个数：这里还承担"方向乘了 1e-10
         * 的缩放"这种数值噪声，取 1e-9 只是沿用抽取前 `uvOf` 里那个字面量，不改行为。
         */
        private const val NORMALIZE_EPSILON: Double = 1e-9

        /**
         * 纬度 / 经度（**度**）→ 天体固定系单位方向 —— [uvOf] 的严格逆运算。
         *
         * ## 为什么要一个正向函数
         *
         * 调试贴地（`land` 指令）原来把落点写死成局部 `−Z`（= 0°N 180°E，太平洋深海盆地）。
         * 盆地验完了，但"外太空看到的撒哈拉落地还是撒哈拉"这类验收必须能落到**陆地**上，
         * 于是需要一个能按经纬度取方向的入口。
         *
         * ## 约定（与 [uvOf] 同一个）
         *
         * - `+Z` 是本初子午线（经度 0），经度向东增大：`x = sin(lon)cos(lat)`；
         * - 纬度向北为正：`y = sin(lat)`；`z = cos(lon)cos(lat)`。
         *
         * 所以 `uvOf(directionOfLatitudeLongitudeDeg(lat, lon))` 必须回到 `(lat, lon)` 的 uv
         * （`EarthSkinTest` 的往返锁守着这条）。
         *
         * @param latitudeDeg 纬度（度，−90 = 南极、+90 = 北极）
         * @param longitudeDeg 经度（度，−180..+180；超出按环绕处理）
         * @return 天体固定系单位方向
         */
        fun directionOfLatitudeLongitudeDeg(latitudeDeg: Double, longitudeDeg: Double): DoubleVec3 {
            val latitude = Math.toRadians(latitudeDeg)
            val longitude = Math.toRadians(longitudeDeg)
            val cosLat = Math.cos(latitude)
            return DoubleVec3(
                Math.sin(longitude) * cosLat,
                Math.sin(latitude),
                Math.cos(longitude) * cosLat,
            )
        }

        /**
         * 由已解码的位图数据构造皮肤（最高一级 mip 由此生成，共 [MIP_LEVEL_COUNT] 级）。
         *
         * @param albedoArgb 反照率（`0xRRGGBB` 或带 alpha 的 ARGB，alpha 被忽略），行优先
         * @param albedoWidth 反照率宽（像素，必须偶数且 ≥ 8）
         * @param albedoHeight 反照率的高（像素；应当 = 宽 / 2）
         * @param heightGray 高程图（8 位灰度，见 [decodeElevation]）
         * @param heightWidth 高程图宽（像素）
         * @param heightHeight 高程图高（像素）
         */
        fun decode(
            albedoArgb: IntArray,
            albedoWidth: Int,
            albedoHeight: Int,
            heightGray: ByteArray,
            heightWidth: Int,
            heightHeight: Int,
        ): EarthSkin {
            require(albedoWidth >= 8 && albedoHeight >= 4) {
                "反照率尺寸过小：${albedoWidth}×$albedoHeight"
            }
            require(albedoArgb.size >= albedoWidth * albedoHeight) {
                "反照率像素数不足：${albedoArgb.size} < ${albedoWidth * albedoHeight}"
            }
            require(heightGray.size >= heightWidth * heightHeight) {
                "高程像素数不足：${heightGray.size} < ${heightWidth * heightHeight}"
            }
            val levels = ArrayList<IntArray>(MIP_LEVEL_COUNT)
            val widths = ArrayList<Int>(MIP_LEVEL_COUNT)
            var currentWidth = albedoWidth
            var current = IntArray(albedoWidth * albedoHeight)
            System.arraycopy(albedoArgb, 0, current, 0, current.size)
            levels.add(current)
            widths.add(currentWidth)
            while (
                levels.size < MIP_LEVEL_COUNT &&
                currentWidth / 2 >= MIN_MIP_WIDTH
            ) {
                currentWidth /= 2
                current = downsampleHalf(current, currentWidth, currentWidth * 2)
                levels.add(current)
                widths.add(currentWidth)
            }
            return EarthSkin(
                albedoWidths = widths.toIntArray(),
                albedoLevels = levels.toTypedArray(),
                heightWidth = heightWidth,
                heightHeight = heightHeight,
                elevationMeters = decodeElevation(heightGray, heightWidth * heightHeight),
            )
        }

        /**
         * 把 8 位灰度高程按 `bake_earth.py` 的量程还原成米。
         *
         * **两侧常量必须一致**：脚本里的 `HEIGHT_MIN_M` / `HEIGHT_MAX_M` 改了，这里就错。
         * 判据是 `EarthSkinTest` 里"珠峰 > 4 000 m、马里亚纳 < −5 000 m"两条定点断言。
         *
         * @param gray 灰度字节（0..255，按无符号解释）
         * @param count 需要解码的像素数
         */
        fun decodeElevation(gray: ByteArray, count: Int): FloatArray {
            val meters = FloatArray(count)
            val span = (ELEVATION_MAX_M - ELEVATION_MIN_M).toFloat()
            val minimum = ELEVATION_MIN_M.toFloat()
            for (index in 0 until count) {
                val value = gray[index].toInt() and 0xFF
                meters[index] = minimum + span * (value / 255.0f)
            }
            return meters
        }

        /** `bake_earth.py` 的低端（米）：地球最低点 −10 935 m 之下留 565 m 余量。 */
        const val ELEVATION_MIN_M: Double = -11_500.0

        /** `bake_earth.py` 的高端（米）：珠峰 8 849 m 之上留 651 m 余量。 */
        const val ELEVATION_MAX_M: Double = 9_500.0

        /** mip 级数：2048 → 1024 → 512 → 256，足够覆盖 4.3° 的代理顶点到逐像素。 */
        const val MIP_LEVEL_COUNT: Int = 4

        /** 再往下采样已经没有意义（256 px 已经比任何采样的足迹都粗）。 */
        private const val MIN_MIP_WIDTH: Int = 256

        /**
         * sRGB 字节 → 线性（IEC 61966-2-1 逆变换）。
         *
         * 必须走这条曲线而不是 `v²`：直接用平方会让中间调暗 6–8%，
         * 与 GPU 侧 `samplerParameters.colorSpace = sRGB` 的自动转换对不上，
         * 表现为"CPU 顶点色比 GPU 片元色暗一档"，跨带时肉眼可见。
         *
         * @param byteValue `0..255`
         */
        fun srgbByteToLinear(byteValue: Int): Float {
            val v = (byteValue and 0xFF) / 255.0
            return if (v <= 0.04045) (v / 12.92).toFloat()
            else ((v + 0.055) / 1.055).pow(2.4).toFloat()
        }

        /**
         * 256 项 sRGB → 线性查表（[albedoLinearInto] 用）。
         *
         * 为什么值得一张表：双线性已经把结果量化成整数字节，所以逐通道只需查表一次；
         * 换成 `pow` 就是每纹素 3 次超越函数 —— T2 曲壳带一帧数千纹素时那是可测的开销。
         * 表的值全部来自 [srgbByteToLinear]，两条路径因此不可能漂移。
         */
        private val LINEAR_FROM_SRGB: FloatArray = FloatArray(256) { srgbByteToLinear(it) }

        /** 2×2 盒式降采样（宽高各减半）。 */
        private fun downsampleHalf(source: IntArray, targetWidth: Int, sourceWidth: Int): IntArray {
            val targetHeight = targetWidth / 2
            val target = IntArray(targetWidth * targetHeight)
            for (y in 0 until targetHeight) {
                val row0 = (y * 2) * sourceWidth
                val row1 = row0 + sourceWidth
                for (x in 0 until targetWidth) {
                    val x0 = x * 2
                    target[y * targetWidth + x] =
                        averageFour(source[row0 + x0], source[row0 + x0 + 1], source[row1 + x0], source[row1 + x0 + 1])
                }
            }
            return target
        }

        /** 四个 ARGB 的逐通道平均（不做 gamma 校正：只用于 mip，误差远小于 1 个字节）。 */
        private fun averageFour(a: Int, b: Int, c: Int, d: Int): Int {
            val r = (((a shr 16) and 0xFF) + ((b shr 16) and 0xFF) + ((c shr 16) and 0xFF) + ((d shr 16) and 0xFF)) / 4
            val g = (((a shr 8) and 0xFF) + ((b shr 8) and 0xFF) + ((c shr 8) and 0xFF) + ((d shr 8) and 0xFF)) / 4
            val bl = ((a and 0xFF) + (b and 0xFF) + (c and 0xFF) + (d and 0xFF)) / 4
            return (r shl 16) or (g shl 8) or bl
        }

        /** 双线性取色（`u` 环绕、`v` 夹边）。 */
        private fun bilinearColor(texels: IntArray, width: Int, height: Int, u: Double, v: Double): Int {
            val fx = u * width - 0.5
            val fy = v * height - 0.5
            val x0 = floor(fx).toInt()
            val y0 = floor(fy).toInt()
            val tx = fx - x0
            val ty = fy - y0
            val x1 = x0 + 1
            val y1 = (y0 + 1).coerceIn(0, height - 1)
            val cx0 = wrap(x0, width)
            val cx1 = wrap(x1, width)
            val cy0 = y0.coerceIn(0, height - 1)
            val c00 = texels[cy0 * width + cx0]
            val c10 = texels[cy0 * width + cx1]
            val c01 = texels[y1 * width + cx0]
            val c11 = texels[y1 * width + cx1]
            return blend(c00, c10, c01, c11, tx, ty)
        }

        /** 双线性取值（`u` 环绕、`v` 夹边）。 */
        private fun bilinearFloat(
            values: FloatArray,
            width: Int,
            height: Int,
            u: Double,
            v: Double,
        ): Float {
            val fx = u * width - 0.5
            val fy = v * height - 0.5
            val x0 = floor(fx).toInt()
            val y0 = floor(fy).toInt()
            val tx = (fx - x0).toFloat()
            val ty = (fy - y0).toFloat()
            val cx0 = wrap(x0, width)
            val cx1 = wrap(x0 + 1, width)
            val cy0 = y0.coerceIn(0, height - 1)
            val cy1 = (y0 + 1).coerceIn(0, height - 1)
            val v00 = values[cy0 * width + cx0]
            val v10 = values[cy0 * width + cx1]
            val v01 = values[cy1 * width + cx0]
            val v11 = values[cy1 * width + cx1]
            val top = v00 + (v10 - v00) * tx
            val bottom = v01 + (v11 - v01) * tx
            return top + (bottom - top) * ty
        }

        /** 经度方向环绕（`x` 可以越界一个像素）。 */
        private fun wrap(x: Int, width: Int): Int {
            val wrapped = x % width
            return if (wrapped < 0) wrapped + width else wrapped
        }

        /** 四色双线性混合（结果 `0xRRGGBB`）。 */
        private fun blend(c00: Int, c10: Int, c01: Int, c11: Int, tx: Double, ty: Double): Int {
            var result = 0
            for (shift in intArrayOf(16, 8, 0)) {
                val a = (c00 shr shift) and 0xFF
                val b = (c10 shr shift) and 0xFF
                val c = (c01 shr shift) and 0xFF
                val d = (c11 shr shift) and 0xFF
                val top = a + (b - a) * tx
                val bottom = c + (d - c) * tx
                val value = (top + (bottom - top) * ty).toInt().coerceIn(0, 255)
                result = result or (value shl shift)
            }
            return result
        }
    }
}

/**
 * 一次皮肤采样的结果。
 *
 * @param redLinear 线性红（`[0, 1]`，已从 sRGB 解出）
 * @param greenLinear 线性绿
 * @param blueLinear 线性蓝
 * @param heightMeters 高程（米，负 = 海面以下）
 * @param isOcean 是否在海面以下（`heightMeters < 0`）
 * @param level 实际取用的 mip 级（调试用；同一方向换级只应带来很小色差）
 */
data class EarthSkinSample(
    val redLinear: Float,
    val greenLinear: Float,
    val blueLinear: Float,
    val heightMeters: Float,
    val isOcean: Boolean,
    val level: Int,
)

/**
 * 地表**海水高光**：太阳在波浪上的镜面斑。
 *
 * ## 为什么单独提出来
 *
 * 从太空看地球，"这是一颗海洋行星"的主要线索不是蓝色（火星也能调成蓝），
 * 而是**太阳在洋面上的那一道亮斑**。它必须在 CPU 顶点色与 GPU 片元色两条路径上用同一个公式，
 * 否则 12° 换到 60° 时亮斑会跳位置。
 *
 * 用的是 Blinn-Phong（半程向量），指数故意取小：代理顶点间距 2.2°，
 * 真正的海浪高光（粗糙度 0.02）在这么稀的采样上会闪成噪点。
 */
object OceanGlint {

    /**
     * 高光强度（`[0, 1]` 未截断，调用方按反照率叠加）。
     *
     * @param normal 表面法线（单位，天体坐标系）
     * @param sunDirection 指向太阳的方向（单位）
     * @param viewDirection 指向观察者的方向（单位）
     * @param exponent 高光指数：越小越"一整片"，越大越"一个点"
     * @param strength 峰值强度（增益）
     * @return 高斯化的镜面项；背光面恒为 0
     */
    fun intensity(
        normal: DoubleVec3,
        sunDirection: DoubleVec3,
        viewDirection: DoubleVec3,
        exponent: Double = DEFAULT_EXPONENT,
        strength: Double = DEFAULT_STRENGTH,
    ): Double {
        val halfX = sunDirection.x + viewDirection.x
        val halfY = sunDirection.y + viewDirection.y
        val halfZ = sunDirection.z + viewDirection.z
        val halfLength = Math.sqrt(halfX * halfX + halfY * halfY + halfZ * halfZ)
        if (halfLength < 1e-9) return 0.0
        val cosTheta = (normal.x * halfX + normal.y * halfY + normal.z * halfZ) / halfLength
        if (cosTheta <= 0.0) return 0.0
        // 只有被太阳照到的半球才有斑：`n·l ≤ 0` 时直接 0，避免背光面出现"自发光鳞片"
        val sunFacing = normal.x * sunDirection.x + normal.y * sunDirection.y + normal.z * sunDirection.z
        if (sunFacing <= 0.0) return 0.0
        return strength * cosTheta.pow(exponent) * min(1.0, sunFacing * 1.5)
    }

    /** 高光指数：24 在 2.2° 顶点间距上仍是连续的一片（见类注释）。 */
    const val DEFAULT_EXPONENT: Double = 24.0

    /** 峰值增益：0.55 ⇒ 满反照率的洋面上最多叠加到 1.55 倍，停在不溢出的边缘。 */
    const val DEFAULT_STRENGTH: Double = 0.55
}
