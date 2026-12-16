package com.spacetraveler.star

import com.spacetraveler.math.SeededNoise
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 恒星**圆面之外的立体结构**：日珥（limb prominence）、喷射（surge）、针状体（spicule）。
 *
 * ## 为什么单独一层，而不烘进日冕贴图
 *
 * 2026-11-26 前面那一轮把日珥做成"3 块抛物线弧板"，负责人判定为三条白钩子并整层删除
 * （[com.spacetraveler.star.StarCorona] 文件头、`docs/bugs/BUG-0202`）。这一轮负责人贴出
 * 太阳参考图，要求把圆面外的**立体结构**做回来。与上一版的三点差别：
 *
 * | 上一版（被删） | 这一版 |
 * | --- | --- |
 * | 3 块**独立平面板**，每块一条硬边抛物线 | 一张**带柔边**的加法贴图，弧由多股细丝组成 |
 * | 弧顶是一个点、两端直接落在圆周上 | 每一股按 `sin(πt)` 起落，脚部细、顶部有结（knot） |
 * | 与光球各自自转（日冕反向慢转） | 与**光球同速同向**自转（结构属于恒星表面） |
 *
 * 之所以仍然用贴图而不是三维管网格：本项目的恒星本体就是**正对眼睛的圆盘**
 * （[StarDisc]），圆面上的细节全部烘在贴图里；日珥在视线里是"投影在圆面外的一圈结构"，
 * 投影面与圆盘同面即可，不需要另一个 `MeshResource`（建一次 0.5–1.0 s，换星要重付）。
 * 立体感来自**多股细丝 + 沿弧亮度起伏 + 柔边**，而不是来自几何厚度 —— 这是参考图上
 * 那些结构真正被看到的样子。
 *
 * ## 坐标与单位
 *
 * 贴图是正方形、归一化坐标 `dx/dy ∈ [−1, 1]`；圆面半径占板半边的 [discEdgeRatio]
 * （与日冕贴图共用 [StarCorona.DISC_EDGE_RATIO]）。**物理半径以光球半径为单位**：
 * `1.0` = 圆面轮廓，日珥弧顶在 `1.0 + height`。
 *
 * ## 只在活跃恒星上出现
 *
 * 日珥是磁活动与对流的产物。米粒幅度与黑子覆盖率都为 0 的天体（中子星 / 白矮星 /
 * 黑洞）没有这一层：既没有对流，也不该在"平滑高温面"上浮出一圈发光的钩子。
 */
object StarLimbStructures {

    /**
     * 贴图边长（纹素）。
     *
     * 1024 而不是日冕的 512：日冕是横向缓变的渐变色块，日珥是**一两像素宽的细丝**。
     * 板半边 = 1.72 R，1024 纹素 ⇒ 每光球半径约 297 纹素，0.004 R 的丝宽约 1.2 纹素；
     * 512 会把细丝糊掉一半。烘焙在后台线程（`StarSurfaceBakeJob`），不占主线程。
     */
    const val TEXTURE_SIZE_PX = 1024

    /** 弧线采样步长的上限（以丝宽为单位）：0.55 ⇒ 相邻采样点重叠，不会出现断续。 */
    private const val SPLAT_STEP_IN_WEIGHT = 0.55f

    /** 每一股细丝最少采样点数（太短的弧也要有连续的光）。 */
    private const val MIN_SAMPLES_PER_STRAND = 24

    /** 每一股细丝最多采样点数（防止极端角跨度把烘焙时间拉爆）。 */
    private const val MAX_SAMPLES_PER_STRAND = 320

    /** 半球上的针状体数量：参考图里日面边缘是一圈细密的"毛"。 */
    private const val SPICULE_COUNT = 96

    /** 针状体高度范围（光球半径）：0.004–0.018。 */
    private const val SPICULE_MIN_HEIGHT = 0.004
    private const val SPICULE_MAX_HEIGHT = 0.018

    /** 针状体的丝宽（光球半径）。 */
    private const val SPICULE_THICKNESS = 0.0018

    /** 圆面内部（物理半径小于它）一律清零：日珥不能压在光球上。 */
    private const val DISC_CLEAR_RADIUS = 0.995

    /** 随机通道号：与日冕 / 米粒的相位通道错开，避免同一套随机数被复用。 */
    private const val CHANNEL_ARC_ROOT = 11
    private const val CHANNEL_ARC_SPAN = 12
    private const val CHANNEL_ARC_HEIGHT = 13
    private const val CHANNEL_ARC_THICKNESS = 14
    private const val CHANNEL_ARC_BRIGHTNESS = 15
    private const val CHANNEL_ARC_STRANDS = 16
    private const val CHANNEL_ARC_TWIST = 17
    private const val CHANNEL_SPICULE_HEIGHT = 18
    private const val CHANNEL_SPICULE_BRIGHTNESS = 19
    private const val CHANNEL_STRAND_SHIFT = 20
    private const val CHANNEL_KNOT = 21

    /**
     * 这一颗星有没有圆面外结构。
     *
     * @param appearance 外观参数
     * @return `true` = 需要烘一张日珥贴图并挂这一层
     */
    fun hasStructures(appearance: StarAppearance): Boolean = activityLevel(appearance) > 0f

    /**
     * 磁 / 对流活跃度（0–1）：米粒与黑子覆盖率的加权，按太阳档归一。
     *
     * 0.65 / 0.35 的权重：米粒代表对流（结构数量），黑子代表磁活动（结构亮度），
     * 两者在太阳档都恰好为 1。O/B 型两者都是 0 ⇒ 没有日珥，与"辐射为主、无对流区"一致。
     *
     * @param appearance 外观参数
     * @return 0（完全平静）– 1（太阳档或更强）
     */
    fun activityLevel(appearance: StarAppearance): Float {
        val granulation = appearance.granulationAmplitude / StarAppearance.DEFAULT_GRANULATION_AMPLITUDE
        val spots =
            if (StarAppearance.DEFAULT_SPOT_COVERAGE > 0f) {
                appearance.spotCoverage / StarAppearance.DEFAULT_SPOT_COVERAGE
            } else {
                0f
            }
        return (0.65f * granulation + 0.35f * spots).coerceIn(0f, 1f)
    }

    /**
     * 这一颗星该有几条日珥。
     *
     * 2 条起步、最多 6 条：参考图上同时看得见的弧形结构大约 3–5 条。
     * 完全平静（活动度 0）返回 0。
     *
     * @param appearance 外观参数
     */
    fun arcCount(appearance: StarAppearance): Int {
        val level = activityLevel(appearance)
        if (level <= 0f) return 0
        return 2 + (level * 4f).roundToInt().coerceIn(0, 4)
    }

    /**
     * 烘一张**日珥层**贴图（灰度强度写在 RGB、alpha 恒为 255）。
     *
     * @param sizePx 边长（纹素，≥ 1）
     * @param appearance 外观参数（种子 / 活动度）
     * @param discEdgeRatio 圆面半径占板半边的比例，必须与所用的光晕板一致
     * @return 长度 `sizePx²` 的 ARGB（灰度）
     */
    fun renderArgb(
        sizePx: Int,
        appearance: StarAppearance,
        discEdgeRatio: Float = StarCorona.DISC_EDGE_RATIO,
        includeActiveGlow: Boolean = false,
    ): IntArray {
        require(sizePx > 0) { "贴图边长必须为正：$sizePx" }
        val pixels = IntArray(sizePx * sizePx) { OPAQUE_BLACK }
        if (!(discEdgeRatio > 0f) || discEdgeRatio >= 1f) return pixels
        val level = activityLevel(appearance)
        if (level <= 0f) return pixels

        val accumulate = FloatArray(sizePx * sizePx)
        val halfSize = (sizePx - 1) * 0.5f
        val pxPerRadius = discEdgeRatio * halfSize
        for (arcIndex in 0 until arcCount(appearance)) {
            rasterizeArc(accumulate, sizePx, halfSize, pxPerRadius, appearance, arcIndex, level)
        }
        rasterizeSpicules(accumulate, sizePx, halfSize, pxPerRadius, appearance, level)

        // 日珥板和光球同速自转，亮斑不会在表面上漂移。半径补回日冕板为遮缝预留的 2%。
        if (includeActiveGlow) {
            val discPx = pxPerRadius / (1f - StarLayerLayout.CORONA_SEAM_OVERLAP.toFloat())
            scatterActiveRegions(accumulate, sizePx, halfSize, discPx, appearance)
        }
        val clearRadiusPx = DISC_CLEAR_RADIUS * pxPerRadius
        val clearRadiusSquared = clearRadiusPx * clearRadiusPx
        for (y in 0 until sizePx) {
            val dy = y - halfSize
            for (x in 0 until sizePx) {
                val dx = x - halfSize
                val r2 = dx * dx + dy * dy
                val inside = r2 < clearRadiusSquared
                if (inside && !includeActiveGlow) continue
                val index = y * sizePx + x
                val light = accumulate[index]
                if (light <= 0f) continue
                val value = if (inside) {
                    val mix = ((1.0 - r2 / clearRadiusSquared) * 5.0).toFloat().coerceIn(0f, 1f)
                    light + mix * (StarSurfaceDisc.encode(light, srgbEncoded = true) - light)
                } else light
                val intensity = (value * 255f).toInt().coerceIn(0, 255)
                pixels[index] = (0xFF shl 24) or (intensity shl 16) or (intensity shl 8) or intensity
            }
        }
        return pixels
    }

    /** 在约 48×48 个点上取光，按每格一个标准差扩散，权重按二维高斯积分归一。 */
    private fun scatterActiveRegions(
        accumulate: FloatArray,
        sizePx: Int,
        center: Float,
        radiusPx: Float,
        appearance: StarAppearance,
    ) {
        val strength = (appearance.spotCoverage / StarAppearance.DEFAULT_SPOT_COVERAGE).coerceIn(0f, 1f)
        if (strength == 0f || radiusPx <= 0f) return
        val steps = 24
        val sigma = radiusPx / steps
        val direction = DoubleArray(3)
        for (j in -steps..steps) {
            val y = j.toDouble() / steps
            for (i in -steps..steps) {
                val x = i.toDouble() / steps
                if (!StarSurfaceDisc.directionAt(x, y, direction)) continue
                val light = StarSurfaceDisc.activeLightAt(x, y, direction[2], appearance)
                if (light <= 0.002f) continue
                splat(accumulate, sizePx, center + i * sigma, center - j * sigma, sigma,
                    strength * light / (2f * Math.PI.toFloat()))
            }
        }
    }

    /**
     * 一条日珥（多股）。每一股是一条沿弧线的发光细丝。
     *
     * @param accumulate 灰度累加缓冲（长度 `sizePx²`）
     * @param sizePx 贴图边长
     * @param halfSize 贴图中心（纹素）
     * @param pxPerRadius 一个光球半径对应多少纹素
     * @param appearance 外观参数
     * @param arcIndex 第几条（决定随机相位）
     * @param level 活动度（0–1）
     */
    private fun rasterizeArc(
        accumulate: FloatArray,
        sizePx: Int,
        halfSize: Float,
        pxPerRadius: Float,
        appearance: StarAppearance,
        arcIndex: Int,
        level: Float,
    ) {
        val seed = appearance.seed
        val rootAngle =
            SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_ROOT, 0) * 2f * PI.toFloat()
        // 角跨度 0.14–0.40 rad（8°–23°）：再宽就读成"一圈环"，而不是一条弧
        val span =
            0.14f + 0.26f * SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_SPAN, 0)
        // 弧顶高度 0.03–0.13 R，按活动度缩放（强活动星的日珥更高）
        val height =
            (0.03f + 0.10f * SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_HEIGHT, 0)) *
                (0.75f + 0.5f * level)
        val thickness =
            0.0035f + 0.0065f * SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_THICKNESS, 0)
        val brightness =
            (0.45f + 0.55f * SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_BRIGHTNESS, 0)) * level
        val strands = 2 + (SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_STRANDS, 0) * 3f).toInt()
        // 弧的"侧倾"：0 = 正对视线；±0.55 让弧的脚部一高一低，读起来有立体感
        val twist =
            (SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_ARC_TWIST, 0) - 0.5f) * 1.1f

        for (strand in 0 until strands.coerceIn(1, 4)) {
            val strandPhase =
                SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_STRAND_SHIFT, strand)
            val centered = strand - (strands - 1) * 0.5f
            // 外层股更矮更暗：形成"一束嵌套的拱"，而不是几根一样长的毛
            val heightScale = 1f - 0.16f * kotlin.math.abs(centered)
            val strandHeight = height * heightScale
            val radialOffset = centered * thickness * 1.7f
            val strandBrightness = brightness * (0.75f - 0.12f * kotlin.math.abs(centered))
            val knotPhase = SeededNoise.hashToUnit(seed, arcIndex, CHANNEL_KNOT, strand) * 6.2831855f

            val arcLengthRadii = span * (1f + strandHeight) + 2f * strandHeight
            val sigmaPx = (thickness * pxPerRadius).toFloat().coerceAtLeast(MIN_SIGMA_PX)
            val stepRadii = SPLAT_STEP_IN_WEIGHT * sigmaPx / pxPerRadius
            val samples =
                (arcLengthRadii / stepRadii).toInt().coerceIn(MIN_SAMPLES_PER_STRAND, MAX_SAMPLES_PER_STRAND)

            for (sample in 0..samples) {
                val t = sample.toDouble() / samples
                val arch = sin(PI * t).pow(0.75)
                val angle = rootAngle + (t - 0.5) * span + twist * arch * 0.35 * strandPhase
                val radius = 1.0 + radialOffset + strandHeight * arch
                val xPx = (cos(angle) * radius * pxPerRadius + halfSize).toFloat()
                val yPx = (sin(angle) * radius * pxPerRadius + halfSize).toFloat()
                // 沿弧亮度：两端渐隐、顶部有 1–2 个亮结（日珥的等离子体结）
                val ends = sin(PI * t).pow(0.45)
                val knot = 0.78 + 0.22 * cos(2.0 * PI * t * 2.0 + knotPhase)
                splat(
                    accumulate = accumulate,
                    sizePx = sizePx,
                    centerX = xPx,
                    centerY = yPx,
                    sigmaPx = sigmaPx,
                    amount = (strandBrightness * ends * knot * 0.55).toFloat(),
                )
            }
        }
    }

    /**
     * 圆面边缘的一圈**针状体**（spicule）：短、细、暗的径向毛刺。
     *
     * 参考图上日面轮廓不是一条干净的正圆，而是一圈"毛边"；这一层只负责那圈毛。
     *
     * @param accumulate 灰度累加缓冲
     * @param sizePx 贴图边长
     * @param halfSize 贴图中心（纹素）
     * @param pxPerRadius 一个光球半径对应多少纹素
     * @param appearance 外观参数
     * @param level 活动度（0–1）
     */
    private fun rasterizeSpicules(
        accumulate: FloatArray,
        sizePx: Int,
        halfSize: Float,
        pxPerRadius: Float,
        appearance: StarAppearance,
        level: Float,
    ) {
        val seed = appearance.seed
        for (index in 0 until SPICULE_COUNT) {
            val angle =
                2.0 * PI * index / SPICULE_COUNT +
                    0.12 * (SeededNoise.hashToUnit(seed, index, CHANNEL_SPICULE_HEIGHT, 0) - 0.5)
            val height =
                SPICULE_MIN_HEIGHT +
                    (SPICULE_MAX_HEIGHT - SPICULE_MIN_HEIGHT) *
                    SeededNoise.hashToUnit(seed, index, CHANNEL_SPICULE_HEIGHT, 1)
            val brightness =
                (0.10 + 0.22 * SeededNoise.hashToUnit(seed, index, CHANNEL_SPICULE_BRIGHTNESS, 0)) * level
            val sigmaPx = (SPICULE_THICKNESS * pxPerRadius).toFloat().coerceAtLeast(MIN_SIGMA_PX)
            val samples = 5
            for (sample in 0..samples) {
                val t = sample.toDouble() / samples
                val radius = 1.0 + height * t
                val xPx = (cos(angle) * radius * pxPerRadius + halfSize).toFloat()
                val yPx = (sin(angle) * radius * pxPerRadius + halfSize).toFloat()
                splat(
                    accumulate = accumulate,
                    sizePx = sizePx,
                    centerX = xPx,
                    centerY = yPx,
                    sigmaPx = sigmaPx,
                    amount = (brightness * (1.0 - 0.55 * t) * 0.5).toFloat(),
                )
            }
        }
    }

    /**
     * 把一个高斯光斑加到累加缓冲上（双线性式的行写，不做抗锯齿以外的事）。
     *
     * @param accumulate 灰度累加缓冲
     * @param sizePx 贴图边长
     * @param centerX 光斑中心 X（纹素，可为小数）
     * @param centerY 光斑中心 Y（纹素）
     * @param sigmaPx 高斯标准差（纹素，> 0）
     * @param amount 峰值增量（0–1）
     */
    private fun splat(
        accumulate: FloatArray,
        sizePx: Int,
        centerX: Float,
        centerY: Float,
        sigmaPx: Float,
        amount: Float,
    ) {
        if (!(sigmaPx > 0f) || !(amount > 0f)) return
        val radiusPx = ceil(2.5f * sigmaPx).toInt().coerceAtLeast(1)
        val minX = (centerX - radiusPx).toInt().coerceAtLeast(0)
        val maxX = (centerX + radiusPx).toInt().coerceAtMost(sizePx - 1)
        val minY = (centerY - radiusPx).toInt().coerceAtLeast(0)
        val maxY = (centerY + radiusPx).toInt().coerceAtMost(sizePx - 1)
        val inverseTwoSigmaSquared = 1f / (2f * sigmaPx * sigmaPx)
        for (y in minY..maxY) {
            val dy = y - centerY
            val rowOffset = y * sizePx
            for (x in minX..maxX) {
                val dx = x - centerX
                val distanceSquared = dx * dx + dy * dy
                accumulate[rowOffset + x] += amount * exp(-distanceSquared * inverseTwoSigmaSquared)
            }
        }
    }

    /** 透明黑（alpha 255 + RGB 0）：加法层里等价于"不发光"，且不会触发 INVALID_CONTENT。 */
    private const val OPAQUE_BLACK = 0xFF000000.toInt()

    /**
     * 高斯标准差的下限（纹素）。
     *
     * 0.9：比它更细的采样点会在双线性放大后闪烁（贴图是静态的，但屏幕上板子尺寸会变）。
     * 0.9 纹素在 1024² 上是约 0.003 R，恰好是参考图里最细的丝。
     */
    private const val MIN_SIGMA_PX = 0.9f
}
