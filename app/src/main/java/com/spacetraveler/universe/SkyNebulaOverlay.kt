package com.spacetraveler.universe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * 两条路径共用 [SkyNebula] 的三维密度场与谱色。
 * 母星系按参考天区离线烘出 1024×512 叠加图。异星系另用 [NebulaVolume]
 * 沿视线预积分，在原有后台网格中保存发光量和透射率，不新增逐帧绘制。
 *
 * ## 同步口径（需求 3b："随高速飞行时星云应该如何同步渐变"）
 *
 * 结论：**星云不随飞行渐变，只随「在哪颗星系」换一次，而且换的那一帧被白闪盖住。**
 * 三条依据：
 *
 * 1. **星云是天球上的远景**（银盘内的 HII 区 / 行星状星云，几十到几千光年）。
 *    玩家的位移相对它几乎为零，所以**平移不改变它的角位置** ——
 *    本层的输入只有「星系稳定 id」，根本没有观察点参数，这不是约定而是签名本身。
 *    天图会随观察点在盘内的位置重烘（[GalaxySkyTextureCache] 的 0.30 kpc 阈值），
 *    重烘变的是银河带（视线穿过盘面的角度变了），星云因为同种子而**逐像素不变**。
 * 2. **换星系时整张天图一起换**：母星系贴图 / 程序化天图 / 虚空黑底三者互斥，
 *    切换走 [SkyBackdropTransition] 的「抬盖 → 换 → 揭盖」闪光，星云跟着同一帧进出，
 *    **不允许**再给星云单独做一套淡入淡出（两套时长不一致时，云会先消失、带子后消失）。
 * 3. **速度本身不改星云**：跃迁时窗外那层色是 `RelativisticDoppler` 驱动的**加法色幕**
 *    （[com.spacetraveler.warp.WarpRedshiftCurtain]），它叠在天图之上、按方向取色；
 *    疾驰档（`SkyProfile.WARP_SHEAR`）直接撤掉天图，星云随之离场，不留单独一层。
 *
 * ## 每档画不画
 *
 * | 剖面 | 星云 | 为什么 |
 * | --- | --- | --- |
 * | [com.spacetraveler.navigation.SkyProfile.HOME] | 画（[HOME_GAIN]） | 离线烘的母星系图**实测几乎没有彩色星云**（2048×1024 上饱和度 > 0.35 的像素只占 0.03%），不补就是一片灰带 |
 * | `PROCEDURAL` | 画（1.0） | 和其他星系的天图同一次烘焙 |
 * | `VOID` | 不画 | 星系际空间没有银盘内的 HII 区；那一片的内容是团成员星系 + 深空层 |
 * | `WARP_SHEAR` | 不画 | 天图整体撤离 |
 *
 * ## 星云长在哪（[SkyNebulaBand]）
 *
 * 星云不是整张天图均匀铺的：HII 区与尘埃云是**薄盘**天体（|b| 多在 10° 以内），
 * 而且面密度向银心一侧集中。这条权重**烘进颜色网格**，而不是逐像素现算：
 * 网格是每张天图约十三万次采样，而天图是 1024×512 个像素 —— 权重烘进去之后
 * 逐像素只需双线性取色和合成。权重由 [SkyNebulaBand] 给：
 *
 * | 入口 | 用哪个坐标系 | 为什么 |
 * | --- | --- | --- |
 * | 程序化天图 | [SkyNebulaBand.GALACTIC]（`v = 0.5` 是银道面） | 这张图本来就是按银经银纬积分的 |
 * | 母星系天图 | [SkyNebulaBand.HOME_PANORAMA]（量出来的银极 / 核球方向） | 那张贴图是**赤道系**，银河带斜穿整张图，按 `v` 撒会撒在没有带的地方 |
 *
 * ## 为什么自带网格缓存
 *
 * [SkyNebula.linearColorAtUv] 一次调用要跑两层域扭曲 + 两个分形（约 30 次噪声求值）。
 * 天图跟随重烘（[GalaxySkyTextureCache]）会用**同一个种子**反复烘，所以再缓存一份网格。
 */
object SkyNebulaOverlay {

    /**
     * 星云网格宽（像素）。512 ⇒ 每格 0.70°，才够表达 2–3° 的絮状细丝。
     *
     * 旧值 192（每格 1.9°）会把细丝全部插值掉 —— 2026-12-06 负责人反馈
     * "星云缺失絮状感"的直接原因。网格仍是低频缓存（每张天图约十三万次采样），
     * 不是逐像素噪声。
     */
    const val GRID_WIDTH_PX: Int = 512

    /** 星云网格高（像素，与宽成 2:1）。 */
    const val GRID_HEIGHT_PX: Int = 256

    /**
     * 母星系档的星云增益。
     *
     * 0.65 而不是 1.0：母星系那张底图整体很暗（亮度中位数接近 0），按 1.0 叠上去
     * 星云核心会亮过银河带本身，"窗外有一片云"就变成了"窗外只剩一片云"。
     * 0.65 让核心仍然明显（叠在 0 上约 0.27 线性亮度），但压得住带子的层次。
     */
    const val HOME_GAIN: Float = 0.65f

    /** 网格缓存上限（条目很少：母星系一个 + 当前所在的一个，留 3 给来回切）。 */
    private const val MAX_CACHED_GRIDS = 3

    /** 网格缓存的键：同一张图必须用同一个坐标系，换坐标系要重烘（否则云会整体偏出银河带）。 */
    private data class GridKey(val seed: Long, val band: SkyNebulaBand)

    /** 网格缓存：`(种子, 坐标系) → 三分量颜色网格`。烘焙线程与调试导出可能并发调用。 */
    private val gridCache = object : LinkedHashMap<GridKey, NebulaColorGrid>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GridKey, NebulaColorGrid>?): Boolean =
            size > MAX_CACHED_GRIDS
    }

    /** 保护 [gridCache]（烘焙在后台线程，母星系解码在主线程）。 */
    private val gridLock = Any()

    /**
     * 一张星云颜色网格（三分量，行优先，线性 0–1）。
     *
     * @param seed 生成它的种子（[SkyNebula.seedOf] 的返回值），调试读数用
     * @param red 红分量
     * @param green 绿分量
     * @param blue 蓝分量
     * @param transmission 近处气体对远处盘面的透射率。母星系留空。
     */
    class NebulaColorGrid(
        val seed: Long,
        val red: FloatArray,
        val green: FloatArray,
        val blue: FloatArray,
        val transmission: FloatArray? = null,
    ) {
        /** 各通道共用的网格像素数。 */
        val size: Int get() = red.size
    }

    /**
     * 取（或烘出）某个种子 + 坐标系的颜色网格。
     *
     * @param seed 星系种子；**同一个种子 + 同一个坐标系永远给同一张网格**
     * @param band 星云允许出现的权重（[SkyNebulaBand]；默认程序化天图的银道系）
     * @return 缓存里的网格；调用方只读，不得改数组内容
     */
    fun gridOf(seed: Long, band: SkyNebulaBand = SkyNebulaBand.GALACTIC): NebulaColorGrid =
        synchronized(gridLock) {
            val key = GridKey(seed, band)
            gridCache[key] ?: run {
                val steps = if (NebulaVolume.enabled(seed, band)) NebulaVolume.STEPS else 0
                bakeGrid(seed, band, steps).also { gridCache[key] = it }
            }
        }

    /** 仅对程序化盘面施加前景消光，云层的自遮蔽已在积分中计算。 */
    internal fun compositeArgb(base: Int, u: Float, v: Float, grid: NebulaColorGrid): Int {
        val transmission = grid.transmission ?: return additiveArgb(base, u, v, grid, 1f)
        val t = sample(transmission, u, v)
        val r = (((base ushr 16) and 255) * t + sample(grid.red, u, v) * 255f).toInt().coerceAtMost(255)
        val g = (((base ushr 8) and 255) * t + sample(grid.green, u, v) * 255f).toInt().coerceAtMost(255)
        val b = ((base and 255) * t + sample(grid.blue, u, v) * 255f).toInt().coerceAtMost(255)
        return (255 shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 一个像素的加法叠加：把星云颜色加到 `baseArgb` 上。
     *
     * 加法而不是混合：星云是**发光体**，它不该擦掉背后的银河带 / 尘埃。
     * 三个通道各自夹到 255，alpha 恒为 255（天图必须不透明，见 `createGalaxySkyBitmap`）。
     *
     * @param baseArgb 底图像素（ARGB，alpha 被忽略）
     * @param u 横向归一化坐标（0–1，0.5 = 银心）
     * @param v 纵向归一化坐标（0–1，0 = 北极）
     * @param grid [gridOf] 的返回值
     * @param gain 整体增益（0 = 不画；母星系档用 [HOME_GAIN]）
     * @return 叠加后的 ARGB
     */
    fun additiveArgb(baseArgb: Int, u: Float, v: Float, grid: NebulaColorGrid, gain: Float): Int {
        if (!(gain > 0f) || !gain.isFinite()) return baseArgb
        val red = sample(grid.red, u, v) * gain
        val green = sample(grid.green, u, v) * gain
        val blue = sample(grid.blue, u, v) * gain
        if (!(red > 0f) && !(green > 0f) && !(blue > 0f)) return baseArgb
        // 夹取在整数域做：加法只增不减，所以不可能低于原值
        val r = (((baseArgb shr 16) and 0xFF) + (red * 255f).toInt()).coerceAtMost(255)
        val g = (((baseArgb shr 8) and 0xFF) + (green * 255f).toInt()).coerceAtMost(255)
        val b = ((baseArgb and 0xFF) + (blue * 255f).toInt()).coerceAtMost(255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 整张图就地叠加星云。
     *
     * 列 `u` 在循环外预热：2048 宽的图上逐像素算 `u` 是白白多一次除法。
     * 盘面权重已经烘进 [grid]（见 [gridOf]），所以这里只剩"取色 + 加法"。
     *
     * @param pixels 行优先 ARGB 像素（就地改写）
     * @param widthPx 图宽
     * @param heightPx 图高
     * @param grid [gridOf] 的返回值
     * @param gain 整体增益
     */
    fun applyAdditive(
        pixels: IntArray,
        widthPx: Int,
        heightPx: Int,
        grid: NebulaColorGrid,
        gain: Float,
    ) {
        if (!(gain > 0f) || !gain.isFinite()) return
        require(pixels.size >= widthPx * heightPx) {
            "像素数不足：${pixels.size} < ${widthPx * heightPx}"
        }
        val columnU = FloatArray(widthPx) { (it + 0.5f) / widthPx }
        for (row in 0 until heightPx) {
            val v = (row + 0.5f) / heightPx
            val rowOffset = row * widthPx
            for (column in 0 until widthPx) {
                val u = columnU[column]
                val index = rowOffset + column
                val base = pixels[index]
                val red = sample(grid.red, u, v) * gain
                val green = sample(grid.green, u, v) * gain
                val blue = sample(grid.blue, u, v) * gain
                val r = (((base shr 16) and 0xFF) + (red * 255f).toInt()).coerceAtMost(255)
                val g = (((base shr 8) and 0xFF) + (green * 255f).toInt()).coerceAtMost(255)
                val b = ((base and 0xFF) + (blue * 255f).toInt()).coerceAtMost(255)
                pixels[index] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /** 按种子 + 坐标系烘一张网格（512×256 个方向，三维方向采样，避开等距柱面接缝）。 */
    internal fun bakeGrid(seed: Long, band: SkyNebulaBand, steps: Int): NebulaColorGrid {
        val red = FloatArray(GRID_WIDTH_PX * GRID_HEIGHT_PX)
        val green = FloatArray(red.size)
        val blue = FloatArray(red.size)
        val transmission = if (steps > 0) FloatArray(red.size) { 1f } else null
        val grid = NebulaColorGrid(seed, red, green, blue, transmission)
        for (row in 0 until GRID_HEIGHT_PX) {
            val v = (row + 0.5f) / GRID_HEIGHT_PX
            val latitude = (0.5f - v) * PI_F
            val cosLatitude = cos(latitude)
            val z = sin(latitude)
            for (column in 0 until GRID_WIDTH_PX) {
                val u = (column + 0.5f) / GRID_WIDTH_PX
                val longitude = (u - 0.5f) * TWO_PI_F
                val x = cosLatitude * cos(longitude)
                val y = cosLatitude * sin(longitude)
                val color = SkyNebula.linearColorAt(SkyNebula.densityAt(x, y, z, seed), x, y, z, seed)
                // 盘面权重在这里乘进去：网格以外的逐像素路径只剩加法
                val weight = band.weightAt(x, y, z)
                val index = row * GRID_WIDTH_PX + column
                red[index] = color[0] * weight
                green[index] = color[1] * weight
                blue[index] = color[2] * weight
                if (transmission != null) {
                    transmission[index] = NebulaVolume.integrate(grid, index, x, y, z, weight, steps)
                }
            }
        }
        return grid
    }

    /** 双线性采样网格（`u` 环绕、`v` 夹紧）。 */
    private fun sample(grid: FloatArray, u: Float, v: Float): Float {
        val x = u * GRID_WIDTH_PX - 0.5f
        val y = v * GRID_HEIGHT_PX - 0.5f
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val x1 = (x0 + 1).mod(GRID_WIDTH_PX)
        val y1 = (y0 + 1).coerceIn(0, GRID_HEIGHT_PX - 1)
        val xa = x0.mod(GRID_WIDTH_PX)
        val ya = y0.coerceIn(0, GRID_HEIGHT_PX - 1)
        val top = grid[ya * GRID_WIDTH_PX + xa] * (1f - fx) + grid[ya * GRID_WIDTH_PX + x1] * fx
        val bottom = grid[y1 * GRID_WIDTH_PX + xa] * (1f - fx) + grid[y1 * GRID_WIDTH_PX + x1] * fx
        return top * (1f - fy) + bottom * fy
    }

    /** 等距柱面 `(u, v) → 单位方向` 的经度换算用（与 `SkyNebula.linearColorAtUv` 同口径）。 */
    internal const val TWO_PI_F: Float = 2f * PI.toFloat()

    /** 等距柱面 `(u, v) → 单位方向` 的纬度换算用。 */
    internal const val PI_F: Float = PI.toFloat()

    /** 方向换算（调试 / 单测用：给出某个 `(u, v)` 在球面上的方向向量）。 */
    fun directionAt(u: Float, v: Float): FloatArray {
        val longitude = (u - 0.5f) * TWO_PI_F
        val latitude = (0.5f - v) * PI_F
        val cosLatitude = cos(latitude)
        return floatArrayOf(cosLatitude * cos(longitude), cosLatitude * sin(longitude), sin(latitude))
    }
}
