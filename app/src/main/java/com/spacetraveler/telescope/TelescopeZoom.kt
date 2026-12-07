package com.spacetraveler.telescope

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

/**
 * 望远镜的**连续倍率**：`1× … 3000×`，视场 `30° … 0.01°`。
 *
 * ## 为什么是"对数刻度"而不是七个档
 *
 * 用户 2026-12-02 定的口径是「右侧刻度向上滑动放大、向下缩小，缩小有最小值
 * （虚拟相机位于目镜处）」——这一条要求倍率连续可变。线性映射会把 1×…10× 压成
 * 一小段（占 0.3% 的行程），而 1000×…3000× 占掉大半段；对数映射让每一段
 * **相对倍率**的行程相同，手感才均匀。
 *
 * ## 数值定义
 *
 * ```
 * f = log10(M) / log10(3000)        // f ∈ [0, 1]，右侧刻度归一化位置
 * M = 10^(f · log10(3000))
 * F = 30° / M
 * ```
 *
 * `f = 0` ⇒ `M = 1`、`F = 30°`（虚拟相机在目镜处）；`f = 1` ⇒ `M = 3000`、`F = 0.01°`。
 *
 * 本类不碰 SDK、不持有状态：右侧滑动条算出的 `f` 由调用方保存，读数与观测都用这里的纯函数。
 */
object TelescopeZoom {

    /** 最小倍率（无量纲）：1× = 不放大，虚拟相机在目镜处。 */
    const val MIN_MAGNIFICATION: Double = 1.0

    /** 最大倍率（无量纲）：3000× = 0.01° 视场，衍射极限之后的空放大段。 */
    const val MAX_MAGNIFICATION: Double = 3000.0

    /** 基准视场全角（度）：1× 时的视场，也是 `M = 30 / F` 的分子。 */
    const val BASE_FIELD_DEGREES: Double = 30.0

    /** 最大倍率对应的最小视场（度）：`30 / 3000`。 */
    const val MIN_FIELD_DEGREES: Double = BASE_FIELD_DEGREES / MAX_MAGNIFICATION

    /** 对数刻度的总跨度：`log10(3000) ≈ 3.4771`。 */
    val LOG_SPAN: Double = log10(MAX_MAGNIFICATION / MIN_MAGNIFICATION)

    /**
     * 把归一化位置夹到 `[0, 1]`。
     *
     * @param fraction 右侧刻度的归一化位置（0 = 最下 = 1×，1 = 最上 = 3000×）
     */
    fun clampFraction(fraction: Double): Double =
        if (!fraction.isFinite()) 0.0 else fraction.coerceIn(0.0, 1.0)

    /**
     * 归一化位置 → 倍率。
     *
     * @param fraction 右侧刻度归一化位置（越界会被夹住）
     */
    fun magnificationOf(fraction: Double): Double =
        MIN_MAGNIFICATION * (MAX_MAGNIFICATION / MIN_MAGNIFICATION).pow(clampFraction(fraction))

    /**
     * 倍率 → 归一化位置。
     *
     * @param magnification 倍率（非有限 / `<= 0` 时返回 0）
     */
    fun fractionOfMagnification(magnification: Double): Double {
        if (!magnification.isFinite() || magnification <= 0.0) return 0.0
        val clamped = magnification.coerceIn(MIN_MAGNIFICATION, MAX_MAGNIFICATION)
        return clampFraction(log10(clamped / MIN_MAGNIFICATION) / LOG_SPAN)
    }

    /**
     * 归一化位置 → 视场全角（度），已夹在 `[0.01, 30]`。
     *
     * @param fraction 右侧刻度归一化位置
     */
    fun fieldDegreesOf(fraction: Double): Double =
        (BASE_FIELD_DEGREES / magnificationOf(fraction)).coerceIn(MIN_FIELD_DEGREES, BASE_FIELD_DEGREES)

    /**
     * 视场全角（度）→ 归一化位置。
     *
     * @param fieldDegrees 视场（非有限 / `<= 0` 时返回 0）
     */
    fun fractionOfFieldDegrees(fieldDegrees: Double): Double {
        if (!fieldDegrees.isFinite() || fieldDegrees <= 0.0) return 0.0
        val magnification = (BASE_FIELD_DEGREES / fieldDegrees).coerceIn(MIN_MAGNIFICATION, MAX_MAGNIFICATION)
        return fractionOfMagnification(magnification)
    }

    /** 一行读数：倍率 + 视场 + 右侧刻度位置。 */
    fun describe(fraction: Double): String {
        val clamped = clampFraction(fraction)
        return String.format(
            Locale.US,
            "倍率=%.1f× 视场=%.4f° 刻度=%.3f",
            magnificationOf(clamped),
            fieldDegreesOf(clamped),
            clamped,
        )
    }
}
