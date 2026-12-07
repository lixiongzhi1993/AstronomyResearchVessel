package com.spacetraveler.telescope

import java.util.Locale
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 一个光点要画的**一层**（同心圆盘）。
 *
 * 为什么分层：像面是"一块会发光的圆盘"，真实望远镜里每一颗星都是
 * 「明亮的核心 + 一圈衰减的光晕 + 最亮那几颗的十字星芒」。
 * 一整块同色的方片在近处读得出是星空，在支架屏那种 0.2–0.5 m 的观看距离下
 * 就是一格一格的方块（用户反馈"简略星图"）。
 *
 * @param radiusScale 半径相对"核心半径"的倍数（`1.0` = 核心本身）
 * @param centerAlpha 中心的亮度系数（`1.0` = 顶点原色）
 * @param edgeAlpha 边缘的亮度系数（中心 → 边缘线性插值，所以圆盘是软的）
 */
data class TelescopeSpotLayer(
    val radiusScale: Double,
    val centerAlpha: Double,
    val edgeAlpha: Double,
)

/**
 * 观测画面的**显示风格**：把 `TelescopeSkySpot` 翻译成几层可见的几何。
 *
 * 这里是纯函数（不 import SDK），目镜像面 `TelescopeImageRig` 与支架屏
 * `TelescopePanelRig` 共用同一份口径 —— 两块屏必须画成同一张画，
 * 否则"目镜里看到的"与"屏上显示的"会不一致。
 *
 * ## 参数的来处（都不是随手取的）
 *
 * | 量 | 值 | 依据 |
 * | --- | --- | --- |
 * | 核心边缘亮度 | `0.14` | 2026-12-03 由 `0.42 → 0.30 → 0.14` 两次收紧：核心半径只有 2–5 px，边缘留 0.30 时整颗星是一团软雾（用户「很模糊不真实」） |
 * | 热核半径 | `0.55×` | 内圈整块满亮（`edgeAlpha = 1.0`），星点才有"过曝的白芯"，而不是一圈灰盘 |
 * | 光晕半径 | `1.45×` | 2026-12-03 由 `2.8× → 1.9× → 1.45×`：光晕每扩大一倍，亮星就从"点"退化成一个灰球 |
 * | 光晕亮度 | `0.10` | 只给亮星加一层极淡的散射，过亮会把邻近暗星糊成一片 |
 * | 光晕门槛 | `0.55` | 只有明显亮的星才画；暗星只留一个点，画光晕只会互相污染 |
 * | 星芒数量 | 4 颗 | 只有最亮的几颗有明显十字；6 颗时画面像装饰 |
 * | 星芒半宽 | `0.12×` 核心 | 2026-12-03 由 `1.2× → 0.22× → 0.12×` 改到针尖：旧值是"粗十字板块"（用户截图里的白十字） |
 * | 星芒长度 | `2.6×` 核心 | **旧值 6× 占视场半径的 27%**（一颗星长出四分之一屏的臂）—— 这正是用户截图里的大十字。真实星芒相对视场很短 |
 * | 星点尺寸谱 | `0.85–1.95×` | **亮星必须比暗星大**：同尺寸的星点是一张星图，不是一片星空（用户「不真实」的主因） |
 * | 视场光阑 | 边缘 `0.30` | 目镜的视场光阑把边缘压暗；没有它，圆盘边缘会像一张贴纸 |
 */
object TelescopeImageStyle {

    /** 核心扇边缘的亮度系数（中心恒 1.0）。 */
    const val CORE_RIM_ALPHA: Double = 0.14

    /** 热核半径相对核心半径的倍数。 */
    const val HOT_CORE_RADIUS_SCALE: Double = 0.55

    /** 热核边缘的亮度系数（中心恒 1.0）：`1.0` ⇒ 内圈整块满亮，星点有过曝白芯。 */
    const val HOT_CORE_RIM_ALPHA: Double = 1.0

    /** 光晕半径相对核心半径的倍数。 */
    const val HALO_RADIUS_SCALE: Double = 1.45

    /** 光晕边缘的亮度系数。 */
    const val HALO_ALPHA: Double = 0.10

    /** 画光晕的亮度门槛（低于它的星只画核心）。 */
    const val HALO_MIN_INTENSITY: Double = 0.55

    /** 最多给几颗最亮的星画十字星芒。 */
    const val MAX_SPIKE_SPOTS: Int = 4

    /** 星芒的亮度门槛。 */
    const val SPIKE_MIN_INTENSITY: Double = 0.60

    /** 星芒长度相对核心半径的倍数。 */
    const val SPIKE_LENGTH_SCALE: Double = 2.6

    /** 星芒半宽相对核心半径的倍数。 */
    const val SPIKE_HALF_WIDTH_SCALE: Double = 0.12

    /** 星芒的亮度系数。 */
    const val SPIKE_ALPHA: Double = 0.20

    /** 像面 / 显示区边缘的亮度（视场光阑，`r = 1` 处）。 */
    const val FIELD_STOP_ALPHA: Double = 0.30

    /** 铺满视场时，画面四角的亮度（相对中心）：轻微暗角 + 视场光阑，不做重晕影。 */
    const val FULL_FRAME_CORNER_ALPHA: Double = 0.45

    /**
     * **点源星点**的显示增益（无量纲）：`1.8×`。
     *
     * 采样器按 512² 像面给出归一化半径（`MIN_SPOT_RADIUS_PX = 1.6` ⇒ 0.6% 视场半径），
     * 换到实际屏上是一颗亚像素点。这块增益把它放大到"看得见但仍是一颗星"。
     *
     * **只作用于点源，不作用于天体**：天体的半径是真实角径乘倍率，放大它就是伪造角径
     * （违反"模拟效果最佳"）。2026-12-03 之前支架屏这里对天体也乘了 1.8，
     * 导致同一颗行星在目镜与支架屏上大小差 80%。
     */
    const val POINT_SOURCE_DISPLAY_GAIN: Double = 1.8

    /**
     * 光点在屏上的**基准最小可见半径**（占视场半径的比例）：**1.94%**。
     *
     * 口径来自目镜像面实测（`0.35 mm / 18 mm`）：目镜是最小的显示介质，
     * 它的可读下限就是整个产品的下限。支架屏必须用同一个比例，
     * 否则"同一颗暗星"在目镜里是 0.35 mm、在支架屏上是 1.2 mm（相对小 40%），
     * 两块屏读起来就是两张不同的画（用户 2026-12-03：「内容统一」）。
     *
     * **这只是最暗星的尺寸**：真实星场里亮星明显更大，尺寸谱见 [MIN_STAR_SIZE_FACTOR]。
     */
    const val MIN_VISIBLE_RADIUS_RATIO: Double = 0.0194

    /**
     * 最暗星的尺寸系数（相对 [MIN_VISIBLE_RADIUS_RATIO]）。
     *
     * 0.80 ⇒ 暗星比基准再小 20%：旧版所有星点都是同一个半径，画面像"星图"而不是"星空"。
     */
    const val MIN_STAR_SIZE_FACTOR: Double = 0.80

    /**
     * 最亮星的尺寸系数（相对 [MIN_VISIBLE_RADIUS_RATIO]）。
     *
     * 1.95 ⇒ 0 等星半径约是 6.5 等星的 2.3 倍。**上限不能再抬**：
     * 2.30 时最亮星的核心占视场半径 4.5%、光晕 8.5%，近看是一颗小球，
     * 真实照片里最亮的恒星也只靠星芒与光晕区分大小（用户 2026-12-03「不真实」）。
     */
    const val MAX_STAR_SIZE_FACTOR: Double = 1.95

    /**
     * 亮度 → 尺寸的曲线指数：`1.15`。
     *
     * 略大于 1 ⇒ 中间亮度段（3–4 等）不被过快放大；用 1.0 会让 3 等星与 0 等星尺寸差太小，
     * 用 2.0 又会让 5–6 等星缩到看不见。
     */
    const val STAR_SIZE_CURVE: Double = 1.15

    /**
     * 一颗光点在**这块屏**上的显示半径（米）。
     *
     * 目镜与支架屏的唯一差别是 [fieldRadiusM]（目镜 = 圆盘半径，支架屏 = 面板半对角线），
     * 公式本身共用 ⇒ 同一个光点在两块屏上的**相对大小**一致。
     *
     * @param spotRadiusNormalized 采样器给出的归一化半径（视场半径 = 1）
     * @param fieldRadiusM 这块屏的视场半径（米）；非有限或 ≤ 0 时返回 0
     * @param isBody `true` = 天体（不乘显示增益、不参与尺寸谱，保留真实角径）
     * @param intensity 这个光点的显示亮度（0–1）。**星点**按它放大 / 缩小尺寸；
     *   天体忽略它（天体的尺寸只能是真实角径 × 倍率）
     */
    fun displayRadiusM(
        spotRadiusNormalized: Double,
        fieldRadiusM: Double,
        isBody: Boolean,
        intensity: Double,
    ): Double {
        if (!fieldRadiusM.isFinite() || fieldRadiusM <= 0.0) return 0.0
        val normalized = if (spotRadiusNormalized.isFinite()) spotRadiusNormalized else 0.0
        if (isBody) {
            return normalized.coerceAtLeast(MIN_VISIBLE_RADIUS_RATIO) * fieldRadiusM
        }
        val ratio = normalized * POINT_SOURCE_DISPLAY_GAIN
        val minRatio = MIN_VISIBLE_RADIUS_RATIO * starSizeFactor(intensity)
        return ratio.coerceAtLeast(minRatio) * fieldRadiusM
    }

    /**
     * 亮度 → **尺寸系数**（乘在 [MIN_VISIBLE_RADIUS_RATIO] 上）。
     *
     * 单调增：同亮度得到同一尺寸，两块屏与全部帧口径一致。
     *
     * @param intensity 显示亮度（0–1；非有限按 0 处理，超界夹住）
     */
    fun starSizeFactor(intensity: Double): Double {
        val value = if (intensity.isFinite()) intensity.coerceIn(0.0, 1.0) else 0.0
        val ramp = value.pow(STAR_SIZE_CURVE)
        return MIN_STAR_SIZE_FACTOR + (MAX_STAR_SIZE_FACTOR - MIN_STAR_SIZE_FACTOR) * ramp
    }

    /** 光点至少要有一个核心层；`radiusScale` 全为 1 时退化成"一个方块"。 */
    const val CORE_RADIUS_SCALE: Double = 1.0

    /**
     * 这一颗光点要画哪几层（由内到外）。
     *
     * - 星点：热核（`0.55×`，整块满亮的白芯）→ 核心（`1.0×`，中心满亮、边缘 [CORE_RIM_ALPHA] 急落）
     *   → 亮星再加一层光晕（`1.45×`，中心 [HALO_ALPHA] 一路衰减到 0）；
     * - 天体：核心 + 光晕（天体在画面里本来就有可见的视面与散射，不需要热核）。
     *
     * @param spot 采样器给出的光点
     * @return 由内到外的层表（非空）
     */
    fun layersOf(spot: TelescopeSkySpot): List<TelescopeSpotLayer> {
        val core = TelescopeSpotLayer(CORE_RADIUS_SCALE, 1.0, CORE_RIM_ALPHA)
        val halo = TelescopeSpotLayer(HALO_RADIUS_SCALE, HALO_ALPHA, 0.0)
        if (spot.isBody) return listOf(core, halo)
        val hot = TelescopeSpotLayer(HOT_CORE_RADIUS_SCALE, 1.0, HOT_CORE_RIM_ALPHA)
        if (spot.intensity < HALO_MIN_INTENSITY) return listOf(hot, core)
        return listOf(hot, core, halo)
    }

    /**
     * 这一颗光点要不要画十字星芒。
     *
     * @param spot 采样器给出的光点
     * @param brightnessRank 在**本帧所有光点里按亮度从亮到暗的排名**（0 = 最亮）；
     *   `-1` = 不参与排名（调用方没算），按"不画"处理
     */
    fun hasSpikes(spot: TelescopeSkySpot, brightnessRank: Int): Boolean =
        brightnessRank in 0 until MAX_SPIKE_SPOTS &&
            !spot.isBody &&
            spot.intensity >= SPIKE_MIN_INTENSITY

    /**
     * 每颗光点的**亮度排名**（`0` = 最亮）。
     *
     * 只给前 [MAX_SPIKE_SPOTS] 名（其余 `-1`）：画星芒要按"本帧最亮的几颗"挑，
     * 不能按强度阈值硬切 —— 放大挡位一变整体亮度就变，阈值切法会让星芒忽有忽无。
     *
     * @param intensities 本帧所有光点的显示亮度（顺序与采样结果一致，可为任意实数）
     * @return 与输入等长的排名表；`-1` = 不画星芒
     */
    fun spikeRanks(intensities: List<Double>): IntArray {
        val ranks = IntArray(intensities.size) { -1 }
        val chosen = ArrayList<Int>(MAX_SPIKE_SPOTS)
        for (index in intensities.indices) {
            val value = intensities[index]
            if (!value.isFinite()) continue
            var position = chosen.size
            while (position > 0 && intensities[chosen[position - 1]] < value) position--
            if (position >= MAX_SPIKE_SPOTS) continue
            chosen.add(position, index)
            if (chosen.size > MAX_SPIKE_SPOTS) chosen.removeAt(chosen.size - 1)
        }
        chosen.forEachIndexed { rank, index -> ranks[index] = rank }
        return ranks
    }

    /**
     * 径向亮度衰减：中心 `1.0` → 边缘 `edgeAlpha`。
     *
     * 用 `1 − (1 − edge)·r²`：二次曲线在中心附近几乎是平的，所以小半径的点不会被压暗，
     * 只有接近边缘的才明显落下 —— 与真实光学视场光阑的观感一致。
     *
     * @param normalizedRadius 归一化半径（`0` = 中心，`1` = 边缘；超界夹住）
     * @param edgeAlpha 边缘亮度系数
     */
    fun radialFalloff(normalizedRadius: Double, edgeAlpha: Double): Double {
        val r = when {
            !normalizedRadius.isFinite() -> 1.0
            normalizedRadius < 0.0 -> 0.0
            normalizedRadius > 1.0 -> 1.0
            else -> normalizedRadius
        }
        val edge = edgeAlpha.coerceIn(0.0, 1.0)
        return 1.0 - (1.0 - edge) * r * r
    }

    /**
     * 矩形显示区（支架屏）四角的亮度：按**到中心的归一化距离**算。
     *
     * 面板是 `0.186 × 0.112 m`，四角到中心的距离是半对角线的 `1.0` 倍，
     * 所以角上是 `radialFalloff(1.0, FULL_FRAME_CORNER_ALPHA)`，边中点更亮。
     *
     * @param x 面板局部坐标（米，中心为 0）
     * @param y 面板局部坐标（米，中心为 0）
     * @param halfWidthM 半宽（米，`> 0`）
     * @param halfHeightM 半高（米，`> 0`）
     */
    fun rectFalloff(x: Double, y: Double, halfWidthM: Double, halfHeightM: Double): Double {
        val radius = sqrt(halfWidthM * halfWidthM + halfHeightM * halfHeightM)
        if (!radius.isFinite() || radius <= 0.0) return 1.0
        val dx = if (x.isFinite()) x / radius else 0.0
        val dy = if (y.isFinite()) y / radius else 0.0
        return radialFalloff(sqrt(dx * dx + dy * dy), FULL_FRAME_CORNER_ALPHA)
    }

    /** 一行读数（调试指令 `telescope image` 用）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "画法 热核=%.2f×@%.2f 核心边=%.2f 光晕=%.1f×@%.2f(门槛 %.2f) 星芒≤%d 颗@%.2f 半宽=%.2f× 视场光阑=%.2f 铺满角=%.2f 光点=%.1f×@下限 %.2f%% 尺寸谱=%.2f–%.2f×@^%.2f",
            HOT_CORE_RADIUS_SCALE,
            HOT_CORE_RIM_ALPHA,
            CORE_RIM_ALPHA,
            HALO_RADIUS_SCALE,
            HALO_ALPHA,
            HALO_MIN_INTENSITY,
            MAX_SPIKE_SPOTS,
            SPIKE_MIN_INTENSITY,
            SPIKE_HALF_WIDTH_SCALE,
            FIELD_STOP_ALPHA,
            FULL_FRAME_CORNER_ALPHA,
            POINT_SOURCE_DISPLAY_GAIN,
            MIN_VISIBLE_RADIUS_RATIO * 100.0,
            MIN_STAR_SIZE_FACTOR,
            MAX_STAR_SIZE_FACTOR,
            STAR_SIZE_CURVE,
        )
}
