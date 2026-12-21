package com.spacetraveler.starmap

import kotlin.math.ln

/**
 * 可观测宇宙的密度场，画成一整片淡紫体积雾，不画成一颗颗圆斑。
 *
 * 格子是直角坐标（x 最快），半边长与示踪样本相同。质量从两处来：
 * 星系群按 `0.35 + 0.12·ln(1+成员数)` 沉积，统计延续用样本里的密度。
 * 颜色固定为子项目视线步进的淡紫，和星系光点的星族色无关。
 *
 * 只在星系级以上有内容。星系层和行星系的不透明度是 0。
 *
 * @param resolution 每边格数
 * @param samples 0–1，下标 `(z * resolution + y) * resolution + x`
 * @param halfExtentMpc 立方体半边长（Mpc），中心在超星系原点
 * @param opacity 整片雾的覆盖度上限。0 表示这一档不画
 * @param peak 归一化前的最大沉积。0 表示场是空的
 */
class DensityVolume(
    val resolution: Int,
    val samples: FloatArray,
    val halfExtentMpc: Double,
    val opacity: Float,
    val peak: Float,
) {
    /** 没有可画的雾：星系级及更近，或整张格子都是 0。 */
    val isClear: Boolean get() = opacity <= 0f || peak <= 0f

    /**
     * 三线性取样。坐标在立方体外返回 0。
     *
     * @param xMpc 超星系直角坐标 X（Mpc）
     * @param yMpc 超星系直角坐标 Y（Mpc）
     * @param zMpc 超星系直角坐标 Z（Mpc）
     */
    fun sample(xMpc: Double, yMpc: Double, zMpc: Double): Float {
        if (samples.isEmpty() || halfExtentMpc <= 0.0) return 0f
        val res = resolution
        val edge = (res - 1).toDouble().coerceAtLeast(1.0)
        val fx = ((xMpc + halfExtentMpc) / (2.0 * halfExtentMpc) * edge).toFloat()
        val fy = ((yMpc + halfExtentMpc) / (2.0 * halfExtentMpc) * edge).toFloat()
        val fz = ((zMpc + halfExtentMpc) / (2.0 * halfExtentMpc) * edge).toFloat()
        if (fx < 0f || fy < 0f || fz < 0f || fx > edge || fy > edge || fz > edge) return 0f
        val x0 = fx.toInt().coerceIn(0, res - 1)
        val y0 = fy.toInt().coerceIn(0, res - 1)
        val z0 = fz.toInt().coerceIn(0, res - 1)
        val x1 = (x0 + 1).coerceAtMost(res - 1)
        val y1 = (y0 + 1).coerceAtMost(res - 1)
        val z1 = (z0 + 1).coerceAtMost(res - 1)
        val tx = fx - x0
        val ty = fy - y0
        val tz = fz - z0
        fun at(ix: Int, iy: Int, iz: Int): Float = samples[(iz * res + iy) * res + ix]
        val c00 = at(x0, y0, z0) * (1f - tx) + at(x1, y0, z0) * tx
        val c10 = at(x0, y1, z0) * (1f - tx) + at(x1, y1, z0) * tx
        val c01 = at(x0, y0, z1) * (1f - tx) + at(x1, y0, z1) * tx
        val c11 = at(x0, y1, z1) * (1f - tx) + at(x1, y1, z1) * tx
        val c0 = c00 * (1f - ty) + c10 * ty
        val c1 = c01 * (1f - ty) + c11 * ty
        return c0 * (1f - tz) + c1 * tz
    }

    companion object {
        /** 星系级及更近，或还没有质量时用这一份。 */
        val EMPTY = DensityVolume(1, FloatArray(0), 1.0, 0f, 0f)
    }
}

/**
 * 把星系群质量和统计延续沉积成 [DensityVolume]。
 *
 * 模拟器把这份格子切成半透明薄片；真机视线步进以后读同一份取样。
 */
object StarMapDensityField {

    /** 每边格数。20³ 约 8000 格，沉积 3.8 万个群仍是一次性的。 */
    const val RESOLUTION: Int = 20

    /** 真机步进的覆盖度上限。0.40 = 还剩六成能看穿。 */
    const val MAX_ALPHA: Float = 0.40f

    /**
     * 模拟器每一片雾的覆盖度上限。
     *
     * 比 [MAX_ALPHA] 低：三轴薄片会在同一条视线上叠好几层，
     * 0.40 叠起来就是一颗实心紫球。0.12 叠几层仍能看穿，结构才露得出来。
     */
    const val SHEET_ALPHA: Float = 0.12f

    /**
     * 有密度的格子至少留多少（相对峰值归一之后）。
     *
     * 0.22：缩小到能看见全部光点时，淡雾仍然铺在这些点上，不会只剩中心一小块。
     * 再高就会回到实心紫球；密处在这之上用平方抬亮。
     */
    private const val ENVELOPE: Float = 0.22f

    /** 雾的红。淡紫色：亮度高、饱和度低，叠几层仍能看穿。不是星系光点的颜色。 */
    const val RED: Float = 0.78f

    /** 雾的绿。低于红和蓝，色相留在紫，不会变成白或蓝。 */
    const val GREEN: Float = 0.64f

    /** 雾的蓝。三个通道里最高，所以读成淡紫而不是品红块。 */
    const val BLUE: Float = 0.96f

    /**
     * 造出当前视角该画的密度场。
     *
     * 星系级和行星系返回 [DensityVolume.EMPTY]。放大不改变格子里的密度，
     * 只在画片时把同一块空间拉开。
     *
     * @param catalog 星系群表
     * @param view 当前视角。只用它判断是不是还在星系级以上
     * @param volume 示踪样本。还没读完时只沉积星系群
     */
    fun build(
        catalog: ChartCatalog,
        view: StarMapView,
        volume: ChartTracerVolume? = null,
    ): DensityVolume {
        if (view.level != StarMapLevel.CLUSTER_REGION || StarMapScale.fogStrength(view.viewRadiusMpc) <= 0.0) {
            return DensityVolume.EMPTY
        }
        val half = volume?.halfExtentMpc?.takeIf { it > 0.0 }
            ?: StarMapScale.modelBoundaryRadiusMpc()
        val res = RESOLUTION
        val cells = FloatArray(res * res * res)
        depositGroups(catalog, cells, res, half)
        if (volume != null && volume.hasFog) depositContinuation(volume, cells, res, half)
        val peak = softenToEnvelope(cells)
        if (peak <= 0f) return DensityVolume.EMPTY
        return DensityVolume(res, cells, half, SHEET_ALPHA, peak)
    }

    /**
     * 星系群按成员数沉积到所在格子。不往邻居摊，摊开会把细结构涂胖。
     */
    private fun depositGroups(catalog: ChartCatalog, cells: FloatArray, res: Int, half: Double) {
        val edge = (res - 1).toDouble().coerceAtLeast(1.0)
        for (group in catalog.groups) {
            val position = group.positionMpc
            val ix = (((position.x + half) / (2.0 * half)) * edge).toInt()
            val iy = (((position.y + half) / (2.0 * half)) * edge).toInt()
            val iz = (((position.z + half) / (2.0 * half)) * edge).toInt()
            if (ix !in 0 until res || iy !in 0 until res || iz !in 0 until res) continue
            val weight = (0.35 + 0.12 * ln(1.0 + group.memberCount.coerceAtLeast(0))).toFloat()
            cells[(iz * res + iy) * res + ix] += weight
        }
    }

    /** 把 160³ 的统计延续收进粗格子：每个粗格读它中心对应的那一格。 */
    private fun depositContinuation(
        volume: ChartTracerVolume,
        cells: FloatArray,
        res: Int,
        half: Double,
    ) {
        val source = volume.resolution
        if (source <= 0 || volume.fog.isEmpty()) return
        val sourceHalf = volume.halfExtentMpc
        for (iz in 0 until res) {
            for (iy in 0 until res) {
                for (ix in 0 until res) {
                    val x = (ix + 0.5) / res * 2.0 * half - half
                    val y = (iy + 0.5) / res * 2.0 * half - half
                    val z = (iz + 0.5) / res * 2.0 * half - half
                    val sx = (((x + sourceHalf) / (2.0 * sourceHalf)) * source).toInt()
                    val sy = (((y + sourceHalf) / (2.0 * sourceHalf)) * source).toInt()
                    val sz = (((z + sourceHalf) / (2.0 * sourceHalf)) * source).toInt()
                    if (sx !in 0 until source || sy !in 0 until source || sz !in 0 until source) continue
                    val density = volume.fog[(sz * source + sy) * source + sx]
                    if (density > 0f) cells[(iz * res + iy) * res + ix] += density
                }
            }
        }
    }

    /**
     * 有密度的格子都留下，密处更亮；一整片同样密时压成淡底。
     *
     * 先按峰值归一，再写成 `ENVELOPE + (1−ENVELOPE)·t²`，最后乘上对比度。
     * 对比度是 `1 − 平均/峰值`：只有尖峰时接近 1，尖峰留亮、淡处留在 [ENVELOPE]；
     * 整片一样密时是 0，全部落到 [ENVELOPE]，避免又叠成实心雾球。
     * 只留最密一截时，缩小后雾会缩成中心一小块，盖不住外面的光点。
     *
     * @return 归一前的峰值。0 表示整张格子是空的
     */
    private fun softenToEnvelope(cells: FloatArray): Float {
        var peak = 0f
        var occupied = 0
        var sum = 0.0
        for (value in cells) {
            if (value > peak) peak = value
            if (value > 0f) {
                occupied++
                sum += value.toDouble()
            }
        }
        if (peak <= 0f || occupied == 0) return 0f
        val mean = (sum / occupied).toFloat()
        val contrast = (1f - mean / peak).coerceIn(0f, 1f)
        for (index in cells.indices) {
            if (cells[index] <= 0f) continue
            val grade = cells[index] / peak
            val shaped = ENVELOPE + (1f - ENVELOPE) * grade * grade
            cells[index] = ENVELOPE + (shaped - ENVELOPE) * contrast
        }
        return peak
    }
}
