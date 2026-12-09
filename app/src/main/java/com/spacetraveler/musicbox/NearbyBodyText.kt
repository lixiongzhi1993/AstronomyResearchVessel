package com.spacetraveler.musicbox

import java.util.Locale

/**
 * 「附近天体」那一行的**离地高度文本**（单一格式化入口）。
 *
 * ## 为什么必须有这一份（2026-12-09 实测）
 *
 * 平板行、`music nearby` 读数、未来 HUD 都可能显示同一个数。各写一次 `"%.0f km"` 的下场
 * 是同一颗天体在三处显示 `0 km` / `0km` / `-2km`：最后那个来自**球面离地**（相对平均半径），
 * 站在盆地里会是负数 —— 数字本身对，但玩家读起来就是"错了"。
 *
 * 现在两侧都走这里：近处按米、中距保留一位小数、远处取整，避免"100 m 显示成 0 km"。
 *
 * ## 单位为什么不进资源文件
 *
 * `m` / `km` 在中英文里是同一个国际符号（GB 3100 / SI），放资源文件只会多出两份
 * 需要同步的文案；真正随语言变的是前缀（"离地" / "%1$s above surface"）。
 */
object NearbyBodyText {

    /** 1 km = 1000 m（只用于显示分档，不参与任何判据）。 */
    private const val METERS_PER_KILOMETER: Double = 1_000.0

    /** 米档上限（km）：低于它的数字按米报，避免"100 m 显示成 0 km"。 */
    private const val METER_BAND_MAX_KM: Double = 1.0

    /** 一位小数档上限（km）：再往上取整，否则六位数带小数读不出量级。 */
    private const val DECIMAL_BAND_MAX_KM: Double = 1_000.0

    /**
     * 格式化一个离地高度。
     *
     * 分档：
     * - `|h| < 1 km` → `820 m`
     * - `|h| < 1000 km` → `12.3 km`
     * - 其余 → `121,036 km`
     * - 非有限值 → `—`（不假装知道；`NaN` 直接显示出来只会让人以为藏了个缺陷）
     *
     * @param altitudeKm 离地高度（千米；负值 = 在平均面以下，照实显示）
     */
    fun altitude(altitudeKm: Double): String {
        if (!altitudeKm.isFinite()) return "—"
        val absolute = kotlin.math.abs(altitudeKm)
        return when {
            absolute < METER_BAND_MAX_KM ->
                String.format(Locale.US, "%.0f m", altitudeKm * METERS_PER_KILOMETER)
            absolute < DECIMAL_BAND_MAX_KM -> String.format(Locale.US, "%.1f km", altitudeKm)
            else -> String.format(Locale.US, "%,.0f km", altitudeKm)
        }
    }
}
