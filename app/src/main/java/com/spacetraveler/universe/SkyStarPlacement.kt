package com.spacetraveler.universe

import com.spacetraveler.galaxy.InteriorSkyParameters
import kotlin.math.floor
import kotlin.math.sin

/**
 * 程序化天图里**星点该落在哪片天**的权重表：星点跟着银河带聚，而不是球面均匀撒。
 *
 * ## 为什么需要它（2026-12-06 负责人反馈）
 *
 * "星光过于分散，按照常规，在星系内，星星往往会聚集在一条狭长光带上，
 * 这与星系建模的几何结构有关"。
 *
 * 星系模型本身**不是**均匀球：`GalaxyModel` 是盘 + 核球 + 旋臂 + 尘埃的三维密度场，
 * 天图靠 `InteriorGalaxySky` 沿视线积分出那条带（见 [GalaxySkyTexture]）。
 * 问题出在星点那一层：[SkyStarSpeckle] 原来按 `v = acos(1−2ξ)/π` 做**球面均匀**撒点，
 * 根本没有读星系模型 —— 于是"带上全是星、带外也是星"，窗外像一团均匀的星雾。
 *
 * ## 权重怎么来（照抄模型，不手摆）
 *
 * 取**该星系自己的**天图亮度网格（[InteriorSkyRadianceSource]，即积分器 + 底光的
 * 显示亮度），先把各向同性的底光扣掉、再反解开方曲线，得到"星系自己那部分光"的
 * **线性光比** `L`（带脊 = 1、极区 ≈ 0.001），然后拆成两层再乘起来：
 *
 * ```
 * 带形 shape(l, b) = L(l, b) / 脊(l)           // 同一经度上"离银道面多远"的剖面，0–1
 * 经度 lon(l)      = 脊(l) / 脊最大            // 银心一侧亮、反银心一侧暗
 * w = 格面积 × ( 均匀份额 + (1 − 均匀份额) · shape^γ · (纬度底 + (1 − 纬度底) · lon^κ) )
 * ```
 *
 * 为什么**必须**拆成两层（2026-12-06 实测）：本模型里核球比太阳圈外盘亮约 500 倍，
 * 若直接 `w ∝ L^γ`，反银心方向的带（`L ≈ 0.002`）在任何均匀份额下都会被压没，
 * 星点只剩银心一团 —— 这正是"星光过于分散 / 带不成形"的量化原因。真实天图与
 * 全景照片同样是**压缩**过的（相机与眼睛都做色调压缩），所以按"带形"与"经度强弱"
 * 分开再压缩，等价于同一份模型数据换一条色调曲线，不是手摆第二套方向。
 *
 * @see SkyStarSpeckle
 * | 项 | 含义 | 取值依据 |
 * | --- | --- | --- |
 * | `shape` | 同一经度上离银道面的剖面（0–1） | 直接来自模型积分；星点面密度 ∝ 柱密度 ∝ 未分辨星光 |
 * | `lon` | 带脊本身的经度强弱（银心亮、反银心暗） | 同上；指数 κ 做色调压缩，见 [LONGITUDE_EXPONENT] |
 * | [UNIFORM_SHARE] | 不跟随带的那一份（晕族 / 厚盘 / 前景星） | 母星系全景实测：带 1.72 颗/平方度、高纬 0.23–0.40 颗/平方度 ⇒ 约 5–8 倍 |
 * | [BAND_EXPONENT] | 带形 → 密度的曲线 | 1.5：10° 处约 0.6、20° 处约 0.2（`l = 0` 的实测剖面） |
 * | 格面积 | `sin(π·(row+0.5)/h)` | 等距柱面的格子面积 ∝ cos(纬度)，漏掉这一项就会在两极堆积 |
 *
 * ## 为什么按**星系 id** 烘，而不是用当次烘焙的网格
 *
 * 天图会随观察者在盘内的位置重烘（`GalaxySkyTextureCache` 的 0.30 kpc 阈值）。
 * 如果星点权重跟着当次网格走，每跨过一个桶，逆 CDF 的映射就整体错位 ——
 * 玩家会看到**整片星野重排**。所以权重表只用星系 id（观察点固定取配方默认位置，
 * 即抵达时那一份），与 [SkyNebula] 的种子、[SkyStarSpeckle] 的随机序列保持同一条不变量：
 * 同一颗星系，无论从里面哪个位置看，星星都在同一批方向。
 *
 * ## 成本
 *
 * 一张 [SOURCE_GRID_WIDTH_PX]×[SOURCE_GRID_HEIGHT_PX] 的粗网格，[SOURCE_MARCH_STEPS]
 * 步积分，约是整张天图包络成本的 1/10（2026-12-06 模拟器实测见 `GALAXY-SKY` 日志里的
 * `星点权重=` 一项）。按星系 id 缓存，重烘不会重算。
 */
object SkyStarPlacement {

    /**
     * 采样权重表的宽（等距柱面，像素）。
     *
     * 256 ⇒ 每格 1.4°。带在天空里宽十几度，网格比带细一个量级，
     * 铺到 2048 宽贴图上只是平滑过渡；权重表本身不参与出图像素。
     */
    const val FIELD_WIDTH_PX: Int = 256

    /** 采样权重表的高（与宽成 2:1）。 */
    const val FIELD_HEIGHT_PX: Int = 128

    /**
     * 烘权重时用的**积分网格**宽（像素）。
     *
     * 128 ⇒ 每格 2.8°。星点只需要"带在哪、多亮"的低频形状，但带本身只有 ±10–15°，
     * 64 宽（5.6°）会把带压成两三行、密度出现台阶；128 宽刚好铺住带缘。
     */
    const val SOURCE_GRID_WIDTH_PX: Int = 128

    /** 烘权重时用的积分网格高。 */
    const val SOURCE_GRID_HEIGHT_PX: Int = 64

    /**
     * 烘权重时的积分步数。
     *
     * 24：带的位置由"视线是否穿过薄盘"决定，2.8° 的格子里 24 步足够；
     * 2026-12-06 在模拟器上对比过 64 步 —— 权重剖面几乎逐格相同（差异 < 0.01），
     * 耗时却从 3.1 s 涨到 20 s，所以不为"更精细"付这个代价。
     * 个别经度整列只有 [UNIFORM_SHARE]（例如观察者已在盘外、那个方向确实没有星光），
     * 那是模型事实，不要靠加步数把它"补"出来。
     */
    const val SOURCE_MARCH_STEPS: Int = 24

    /**
     * 不跟随银河带的那一份星点（晕族 / 厚盘 / 前景星）。
     *
     * 0.06 ⇒ 带脊 : 高纬 ≈ 16 : 1、反银心带 : 高纬 ≈ 6–7 : 1
     * （反银心方向还要再乘 [LONGITUDE_FLOOR]，见 [LONGITUDE_EXPONENT]）。
     * 母星系全景贴图实测（2026-12-06）：带内 1.72 颗/平方度、高纬 0.23–0.40 颗/平方度，
     * 比值 4–7；取 0.06 让带明确成形，同时保留"带外仍有零散星"的观感。
     */
    const val UNIFORM_SHARE: Float = 0.06f

    /**
     * 反银心方向的带脊至少要保留的份额（相对银心方向的带脊）。
     *
     * 模型里核球比太阳圈外盘亮约 500 倍，若照抄这个比值，整条带只在银心 ±40° 内有星。
     * 0.30 是"色调压缩"的下限：反银心带上仍有星，但明显比银心一侧稀。
     * 与全景照片对照（同图带内 1.72 颗/平方度，银心与反银心约 2:1）取 0.30 略偏保守。
     */
    const val LONGITUDE_FLOOR: Float = 0.40f

    /**
     * 带脊经度强弱 → 采样密度的指数（色调压缩）。
     *
     * 0.30：`(脊/脊最大)^0.3` 把 500 : 1 的原始比压到约 6.5 : 1，
     * 然后再由 [LONGITUDE_FLOOR] 兜底。取 0.5 时反银心仍只有 0.05、星星会断在 l ≈ ±100°。
     */
    const val LONGITUDE_EXPONENT: Float = 0.20f

    /**
     * 线性光比 → 采样密度的指数。
     *
     * 1.5 的标定依据（2026-12-06，`galaxy:preview` 的实测剖面，`l = 0` 方向）：
     *
     * | 银纬 | 线性光比 `L` | `L^1.5` | 加上 [UNIFORM_SHARE] 后的密度 |
     * | --- | --- | --- | --- |
     * | 0° | 1.000 | 1.000 | 1.00（带脊） |
     * | 10° | 0.697 | 0.582 | 0.63 |
     * | 20° | 0.316 | 0.178 | 0.26 |
     * | 30° | 0.101 | 0.032 | 0.13 |
     * | 90° | 0.001 | 0.000 | 0.10（极区） |
     *
     * 取 1.0（直接按光比）时 20° 处还有 0.39，带会摊到 ±30°、看起来仍偏均匀；
     * 取 2.5 以上带缘变成硬边、受粗网格量化影响出现台阶。1.5 是"带明确、边缘不发硬"的一档。
     */
    const val BAND_EXPONENT: Float = 1.5f

    /** 权重表缓存条数（母星系 + 当前星系 + 来回切的一个）。 */
    private const val MAX_CACHED_FIELDS = 3

    /** `星系 id → 权重表`（访问序 LRU）。烘焙线程与调试导出会并发取。 */
    private val fieldCache = object : LinkedHashMap<String, Field>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Field>?): Boolean =
            size > MAX_CACHED_FIELDS
    }

    /** 保护 [fieldCache]。 */
    private val fieldLock = Any()

    /** 慢积分只串行化生产者。空间线程读缓存不等待正在烘焙的其它星系。 */
    private val bakeLock = Any()

    /**
     * 一张星点采样权重表：等距柱面的累积分布（行优先）。
     *
     * 内部只存前缀和，[totalWeight] 是各项权重之和；采样是"抽一个 `[0, total)` 的
     * 均匀数，二分找到落在哪一格"，再在格子内抖一下 —— 精确逆 CDF，不带偏差。
     *
     * @param galaxyId 生成它的星系 id（调试读数用）
     * @param widthPx 表宽（[FIELD_WIDTH_PX]）
     * @param heightPx 表高（[FIELD_HEIGHT_PX]）
     * @param cumulative 前缀和（长度 = 宽 × 高，严格递增，因为 [UNIFORM_SHARE] > 0）
     */
    class Field internal constructor(
        val galaxyId: String,
        val widthPx: Int,
        val heightPx: Int,
        private val cumulative: FloatArray,
    ) {
        /** 全部权重之和（`[0, totalWeight)` 内的均匀数就是一次采样的目标）。 */
        val totalWeight: Float = cumulative[cumulative.lastIndex]

        /** 只搬运 IEEE 754 原始位，重访时不重算累加顺序。 */
        internal fun snapshot(): IntArray = IntArray(cumulative.size) { cumulative[it].toRawBits() }

        /**
         * 某个均匀数落在哪一格（线性下标 = `row * widthPx + column`）。
         *
         * @param unitRandom `[0, 1)` 的均匀数
         * @return 格子下标；越界输入被夹到合法范围
         */
        fun cellIndexOf(unitRandom: Float): Int {
            if (cumulative.isEmpty()) return 0
            val target = unitRandom.coerceIn(0f, 1f) * totalWeight
            var low = 0
            var high = cumulative.lastIndex
            while (low < high) {
                val mid = (low + high) ushr 1
                if (cumulative[mid] < target) low = mid + 1 else high = mid
            }
            return low
        }

        /** 某一格的权重（测试用：核对面积加权与带内外的比值）。 */
        fun weightAt(column: Int, row: Int): Float {
            if (column !in 0 until widthPx || row !in 0 until heightPx) return 0f
            val index = row * widthPx + column
            val previous = if (index == 0) 0f else cumulative[index - 1]
            return cumulative[index] - previous
        }
    }

    /**
     * 取（或烘出）某颗星系的星点权重表。
     *
     * 观察点固定取 [InteriorSkyParameters] 的默认值（= 配方给观察者的位置），
     * 与当次烘焙的桶无关 —— 这是"同一颗星系、同一片星野"的前提。
     *
     * @param galaxyId 星系稳定 id
     * @return 权重表；缓存里的实例可被多个调用方共享，**只读**
     */
    fun fieldOf(galaxyId: String): Field =
        cachedFieldOf(galaxyId) ?: synchronized(bakeLock) {
            cachedFieldOf(galaxyId) ?: loadField(galaxyId).also { field ->
                synchronized(fieldLock) { fieldCache[galaxyId] = field }
            }
        }

    /**
     * 取**已经烘好**的权重表；缓存里没有时返回 `null`，**绝不在这里开烘**。
     *
     * ## 为什么需要它（2026-12-06）
     *
     * 程序化星点层要按同一张权重表撒点（[SkyStarSpeckle.specks] 的 `field` 参数）。
     * 但 [fieldOf] 在缓存未命中时会**当场积分** —— 模拟器实测 3.1 s。
     * 组合根在**主线程**决定"这一帧窗外该有哪一层"，在那里调 [fieldOf] 会直接把
     * 帧率打穿（首帧 3 s 卡死）。所以主线程这一侧只允许"问有没有"，烘由
     * 天图烘焙线程（`GalaxySkyTextureCache` 内部就是 [fieldOf]）先做完。
     *
     * @param galaxyId 星系稳定 id
     * @return 已烘好的权重表；未命中时为 `null`
     */
    fun cachedFieldOf(galaxyId: String): Field? =
        synchronized(fieldLock) { fieldCache[galaxyId] }

    /** 清空缓存（拆舞台 / 测试用）。 */
    fun clear() {
        synchronized(bakeLock) { synchronized(fieldLock) { fieldCache.clear() } }
    }

    /**
     * 从一张**显示亮度**网格构造权重表（纯函数，单测用它喂任意形状）。
     *
     * 显示亮度 → 线性光比要**平方**一次：`GalaxySkyRadianceSource.displayBrightness`
     * 的曲线是 `底光 + (1−底光)·√(辐射比)`（替眼睛做暗适应，见
     * `InteriorSkyRadiance.displayBrightness`）。星点面密度跟着**线性光**走
     * （密度 ∝ 视线上的柱密度 ∝ 未分辨星光），所以先把曲线反解回来，再乘 [BAND_EXPONENT]。
     *
     * @param brightness 显示亮度网格（行优先；`v = 0` 是北极，与天图同口径）
     * @param widthPx 网格宽
     * @param heightPx 网格高
     * @param peak 显示亮度的上限（`GalaxySkyRadianceSource.displayPeak`，通常 1）
     * @param galaxyId 进 [Field] 的读数标签
     * @return 权重表（[FIELD_WIDTH_PX]×[FIELD_HEIGHT_PX]）
     */
    fun buildField(
        brightness: FloatArray,
        widthPx: Int,
        heightPx: Int,
        peak: Float = 1f,
        galaxyId: String = "",
    ): Field {
        require(widthPx >= 2 && heightPx >= 2) { "亮度网格至少 2×2（现在是 ${widthPx}x${heightPx}）" }
        require(brightness.size >= widthPx * heightPx) {
            "亮度网格像素不足：${brightness.size} < ${widthPx * heightPx}"
        }
        // 底光 = 网格最暗处：显示曲线把各向同性底光映射成常数，暗尘方向就落在它上面。
        // 用网格自己的最小值而不是某条写死的常数，换来源 / 换标定都不会把曲线拉歪。
        var floor = Float.MAX_VALUE
        for (index in 0 until widthPx * heightPx) {
            val value = brightness[index]
            if (value.isFinite() && value < floor) floor = value
        }
        if (!floor.isFinite() || floor >= peak) floor = 0f
        val displaySpan = (peak - floor).coerceAtLeast(1e-6f)

        // 第一遍：把显示亮度反解成"星系自己那部分光"的线性比，并记下每条经度的带脊。
        val cellCount = FIELD_WIDTH_PX * FIELD_HEIGHT_PX
        val linearShares = FloatArray(cellCount)
        val ridgePerColumn = FloatArray(FIELD_WIDTH_PX)
        for (row in 0 until FIELD_HEIGHT_PX) {
            val v = (row + 0.5f) / FIELD_HEIGHT_PX
            val rowOffset = row * FIELD_WIDTH_PX
            for (column in 0 until FIELD_WIDTH_PX) {
                val u = (column + 0.5f) / FIELD_WIDTH_PX
                val sampled = sampleBilinear(brightness, widthPx, heightPx, u, v)
                val displayShare = ((sampled - floor) / displaySpan).coerceIn(0f, 1f)
                // 显示曲线是 √(线性比)：平方还原成线性光比
                val linearShare = displayShare * displayShare
                linearShares[rowOffset + column] = linearShare
                if (linearShare > ridgePerColumn[column]) ridgePerColumn[column] = linearShare
            }
        }
        var ridgeMax = 0f
        for (ridge in ridgePerColumn) if (ridge > ridgeMax) ridgeMax = ridge
        if (ridgeMax <= 1e-9f) ridgeMax = 1f

        // 第二遍：带形（同经度的纬度剖面）× 经度强弱（做色调压缩）× 格子面积。
        val cumulative = FloatArray(cellCount)
        var running = 0f
        for (row in 0 until FIELD_HEIGHT_PX) {
            val v = (row + 0.5f) / FIELD_HEIGHT_PX
            // 格子面积 ∝ cos(纬度) = sin(π·v)：等距柱面越靠两极格子越小
            val areaWeight = sin(Math.PI.toFloat() * v)
            val rowOffset = row * FIELD_WIDTH_PX
            for (column in 0 until FIELD_WIDTH_PX) {
                val ridge = ridgePerColumn[column]
                val longitudeShare =
                    if (ridge <= 1e-9f) {
                        0f
                    } else {
                        Math.pow((ridge / ridgeMax).toDouble(), LONGITUDE_EXPONENT.toDouble()).toFloat()
                    }
                val longitudeFactor = LONGITUDE_FLOOR + (1f - LONGITUDE_FLOOR) * longitudeShare
                // shape ∈ [0, 1]：带脊那一行是 1、极区是 0
                val shape =
                    if (ridge <= 1e-9f) 0f else (linearShares[rowOffset + column] / ridge).coerceIn(0f, 1f)
                val bandWeight = Math.pow(shape.toDouble(), BAND_EXPONENT.toDouble()).toFloat()
                val bandShare = (1f - UNIFORM_SHARE) * bandWeight * longitudeFactor
                val weight = areaWeight * (UNIFORM_SHARE + bandShare)
                running += weight
                cumulative[rowOffset + column] = running
            }
        }
        return Field(
            galaxyId = galaxyId,
            widthPx = FIELD_WIDTH_PX,
            heightPx = FIELD_HEIGHT_PX,
            cumulative = cumulative,
        )
    }

    /** 按星系 id 烘一张权重表（粗网格 + 少步数积分，见类注释"成本"）。 */
    private fun loadField(galaxyId: String): Field {
        // 星点使用固定基准观察者，键与沿途移动的背景分开。配方/采样/权重变化须提升版本。
        val key = "sky:stars-v1|$galaxyId|${SOURCE_GRID_WIDTH_PX}x$SOURCE_GRID_HEIGHT_PX|" +
            "$SOURCE_MARCH_STEPS|${FIELD_WIDTH_PX}x$FIELD_HEIGHT_PX|$UNIFORM_SHARE|" +
            "$LONGITUDE_FLOOR|$LONGITUDE_EXPONENT|$BAND_EXPONENT"
        val bits = com.spacetraveler.surface.adapter.SkinLibrary.pixels(
            key, galaxyId, FIELD_WIDTH_PX * FIELD_HEIGHT_PX, { true },
        ) { bakeField(galaxyId).snapshot() }
        return restoreField(galaxyId, bits)
    }

    internal fun restoreField(galaxyId: String, bits: IntArray): Field {
        require(bits.size == FIELD_WIDTH_PX * FIELD_HEIGHT_PX)
        return Field(galaxyId, FIELD_WIDTH_PX, FIELD_HEIGHT_PX, FloatArray(bits.size) { Float.fromBits(bits[it]) })
    }

    private fun bakeField(galaxyId: String): Field {
        val startedAt = System.nanoTime()
        val source =
            InteriorSkyRadianceSource.of(
                galaxyId = galaxyId,
                parameters = InteriorSkyParameters(marchSteps = SOURCE_MARCH_STEPS),
            )
        val brightness = FloatArray(SOURCE_GRID_WIDTH_PX * SOURCE_GRID_HEIGHT_PX)
        for (row in 0 until SOURCE_GRID_HEIGHT_PX) {
            val latitudeDegrees = 90f - (row + 0.5f) * (180f / SOURCE_GRID_HEIGHT_PX)
            for (column in 0 until SOURCE_GRID_WIDTH_PX) {
                val longitudeDegrees = (column + 0.5f) * (360f / SOURCE_GRID_WIDTH_PX) - 180f
                val sample = source.sample(longitudeDegrees, latitudeDegrees)
                brightness[row * SOURCE_GRID_WIDTH_PX + column] = source.displayBrightness(sample.radiance)
            }
        }
        val field =
            buildField(
                brightness = brightness,
                widthPx = SOURCE_GRID_WIDTH_PX,
                heightPx = SOURCE_GRID_HEIGHT_PX,
                peak = source.displayPeak,
                galaxyId = galaxyId,
            )
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        android.util.Log.i(
            TAG_STAR_PLACEMENT,
            "STAR-PLACEMENT: 星点权重已烘好 星系=$galaxyId" +
                " 网格=${SOURCE_GRID_WIDTH_PX}x${SOURCE_GRID_HEIGHT_PX}" +
                " 步数=$SOURCE_MARCH_STEPS" +
                " 带脊:高纬≈${"%.1f".format(1f / UNIFORM_SHARE)}:1" +
                " 耗时=${elapsedMs}ms",
        )
        return field
    }

    /**
     * 双线性采样亮度网格（`u` 环绕、`v` 夹紧，与等距柱面同口径）。
     *
     * @param grid 亮度网格（行优先）
     * @param width 网格宽
     * @param height 网格高
     * @param u 横向归一化坐标（0–1）
     * @param v 纵向归一化坐标（0–1，0 = 北极）
     */
    private fun sampleBilinear(
        grid: FloatArray,
        width: Int,
        height: Int,
        u: Float,
        v: Float,
    ): Float {
        val x = u * width - 0.5f
        val y = v * height - 0.5f
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val x1 = (x0 + 1).mod(width)
        val xa = x0.mod(width)
        val y1 = (y0 + 1).coerceIn(0, height - 1)
        val ya = y0.coerceIn(0, height - 1)
        val top = grid[ya * width + xa] * (1f - fx) + grid[ya * width + x1] * fx
        val bottom = grid[y1 * width + xa] * (1f - fx) + grid[y1 * width + x1] * fx
        return top * (1f - fy) + bottom * fy
    }

    /** 日志标签（与全局 TAG 一致）。 */
    private const val TAG_STAR_PLACEMENT = "SpaceTraveler"
}
