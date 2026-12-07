package com.spacetraveler.starmap

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * **星光贴图**：亮星的十字星芒 + 光晕（白色，色相由顶点色给）。
 *
 * ## 需求（2026-12-06 负责人需求 3b）
 *
 * "星光贴图用在立体空间，组合起来更新沉浸式星图的立体展示效果"。
 * 星图里已有的 [StarMapDotSprite] 是"实心核 + 软边"的光点，适合**大量暗星**；
 * 而"一颗亮星"在真实观感里有一圈光晕与四道衍射芒 ——
 * 那是望远镜/眼睛的成像特征，不是随便加的装饰（衍射芒来自光圈边缘，角度与波长相关）。
 *
 * ## 为什么是四道芒，而不是八道或随机
 *
 * 圆形光圈的夫琅禾费衍射是**艾里斑**：第一环外侧的芒沿**两对正交方向**展开，
 * 也就是四道，方向由光圈支撑结构决定。八道芒要么来自两台交叉的支撑，
 * 要么是摄影滤镜（星芒镜）的产物 —— 本项目没有那个物理来源，所以只画四道。
 *
 * ## 尺寸
 *
 * [SIDE_PX] = 64：芒要跨 40 像素以上才看得出"是芒不是脏点"，
 * 而 64² 的一张 8 位 ARGB 只有 16 KB，纹理池里可以忽略（KB C30 的单位是 MB）。
 */
object StarMapStarGlareSprite {

    /** 边长（像素）。 */
    const val SIDE_PX: Int = 64

    /** 核心的高斯半径（占半边长比例）：0.055 → 直径约 3.5 像素。 */
    const val CORE_SIGMA: Float = 0.055f

    /** 光晕的高斯半径：0.20 → 直径约 13 像素，肉眼是"这颗星更亮"而不是"这颗星更大"。 */
    const val HALO_SIGMA: Float = 0.20f

    /** 光晕相对核心的峰值强度。 */
    const val HALO_STRENGTH: Float = 0.28f

    /** 芒的长度（占半边长比例）：0.85 → 几乎横贯整张贴图。 */
    const val SPIKE_LENGTH: Float = 0.85f

    /** 芒的横向宽度（占半边长比例）：0.028 → 约 1.8 像素。 */
    const val SPIKE_WIDTH: Float = 0.028f

    /** 芒相对核心的峰值强度。 */
    const val SPIKE_STRENGTH: Float = 0.42f

    /**
     * 生成星光贴图（白色 RGB，覆盖度写进 alpha）。ARGB，行优先。
     *
     * 三层叠加、各自独立可调：核心高斯 + 光晕高斯 + 两道正交的芒。
     * 芒只在**主轴附近**有值，用"沿轴的指数衰减 × 横向窄高斯"实现，
     * 所以芒的根部最亮、向外迅速变淡，不会出现一根等宽的亮线。
     *
     * @param sidePx 边长，至少 4
     */
    fun argb(sidePx: Int = SIDE_PX): IntArray {
        val side = sidePx.coerceAtLeast(4)
        val pixels = IntArray(side * side)
        val center = (side - 1) * 0.5
        val radius = center.coerceAtLeast(1.0)
        val coreDenominator = 2f * CORE_SIGMA * CORE_SIGMA
        val haloDenominator = 2f * HALO_SIGMA * HALO_SIGMA
        val spikeWidthDenominator = 2f * SPIKE_WIDTH * SPIKE_WIDTH
        for (y in 0 until side) {
            for (x in 0 until side) {
                // 用**像素中心**（x + 0.5）：side 为偶数时几何中心落在两个像素之间，
                // 直接用整数 x 会让上下 / 左右各自偏 0.5 像素，四向对称就破了。
                val dx = (((x + 0.5) - center) / radius).toFloat()
                val dy = (((y + 0.5) - center) / radius).toFloat()
                val distanceSquared = dx * dx + dy * dy
                val core = exp(-distanceSquared / coreDenominator)
                val halo = HALO_STRENGTH * exp(-distanceSquared / haloDenominator)
                // 两道芒：水平（|dy| 小）与竖直（|dx| 小）
                val horizontal = spikeAlong(dx, dy, spikeWidthDenominator)
                val vertical = spikeAlong(dy, dx, spikeWidthDenominator)
                val spike = SPIKE_STRENGTH * kotlin.math.max(horizontal, vertical)
                val coverage = (core + halo + spike).coerceIn(0f, 1f)
                val alpha = (coverage * 255f + 0.5f).toInt().coerceIn(0, 255)
                pixels[y * side + x] = (alpha shl 24) or 0x00FF_FFFF
            }
        }
        return pixels
    }

    /**
     * 一道芒在 `(沿轴坐标, 横向坐标)` 处的强度。
     *
     * @param along 沿芒方向的坐标（-1..1）
     * @param across 垂直芒方向的坐标（-1..1）
     * @param widthDenominator `2σ²`（横向宽度）
     */
    private fun spikeAlong(along: Float, across: Float, widthDenominator: Float): Float {
        val length = abs(along)
        if (length > SPIKE_LENGTH) return 0f
        // 沿轴：从中心到末端线性衰减后再平方，根部亮、末端几乎无
        val alongFalloff = 1f - length / SPIKE_LENGTH
        val alongWeight = alongFalloff * alongFalloff
        val acrossWeight = exp(-(across * across) / widthDenominator)
        return alongWeight * acrossWeight
    }

    /**
     * 一个光斑的**半径判定**（调试与单测用）：覆盖度高于门限的最远像素比例。
     *
     * @param pixels [argb] 的输出
     * @param sidePx 边长
     * @param threshold alpha 门限（0–1）
     */
    fun coverageRadiusFraction(pixels: IntArray, sidePx: Int, threshold: Float = 0.05f): Float {
        if (sidePx < 4 || pixels.size < sidePx * sidePx) return 0f
        val center = (sidePx - 1) * 0.5
        val radius = center.coerceAtLeast(1.0)
        val limit = (threshold.coerceIn(0f, 1f) * 255f).toInt()
        var farthest = 0.0
        for (y in 0 until sidePx) {
            for (x in 0 until sidePx) {
                if ((pixels[y * sidePx + x] ushr 24) < limit) continue
                val dx = (((x + 0.5) - center) / radius).toFloat()
                val dy = (((y + 0.5) - center) / radius).toFloat()
                val distance = sqrt((dx * dx + dy * dy).toDouble())
                if (distance > farthest) farthest = distance
            }
        }
        return farthest.toFloat()
    }
}
