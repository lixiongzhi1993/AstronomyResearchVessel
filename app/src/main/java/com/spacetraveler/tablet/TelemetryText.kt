package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import java.util.Locale

/**
 * 驾驶台 / 调试日志用的**纯文本格式化**：不读任何状态，输入输出都是标量。
 *
 * ## 为什么单独成文件
 *
 * 这些函数原先散在 15 k 行的组合根里，与"谁在读它"混在一起；它们其实是最容易被单测
 * 钉住的部分（单位和精度都是产品口径）。搬出来之后，组合根只负责把状态喂进来。
 *
 * ## 精度口径（不要随手改）
 *
 * - 长度一律**米**，日志三位小数；毫米级读数（薄壳 / 停靠间隙）用 [formatMillimeters]；
 * - 速度单位是 **km/s**，跨 25 个数量级，过 10⁴ 切科学计数法（与显示屏同阈值）；
 * - 余弦只保留两位：让位按 `1/cos` 放大，第三位之后不影响判据。
 */

/** 日志保留一位小数（秒）。 */
internal fun Float.round1(): String = String.format(Locale.US, "%.1f", this)

/** 日志保留两位小数（活动度 / 亮度）。 */
internal fun Float.round2(): String = String.format(Locale.US, "%.2f", this)

/** 日志保留三位小数（米，拖尾长度常常只有几厘米）。 */
internal fun Float.round3(): String = String.format(Locale.US, "%.3f", this)

/** 三位小数（日志里对齐用）。 */
internal fun formatFixed(value: Float): String = "%.3f".format(Locale.US, value)

/**
 * 速度格式化（**日志**用，一位小数）。
 *
 * 跨 25 个数量级，所以不超过 10⁴ 用定点、之上用科学计数法：
 * 统一用 `%f` 会在跃迁档打出一长串没有意义的尾数，统一用 `%e` 又让 km/s 的小数字读不出量级。
 *
 * 阈值 10⁴ 与显示屏的口径一致（[com.spacetraveler.flight.formatSpeedKmPerSecondReadout]，
 * 负责人 2026-12-14 需求 3）—— 只改显示屏不改日志，会让"同一帧的屏幕与日志"读起来是两个量级。
 *
 * @param value 速度（km/s）
 */
internal fun formatSpeedKmPerSecond(value: Double): String =
    if (kotlin.math.abs(value) <= 10_000.0) {
        "%.1f".format(Locale.US, value)
    } else {
        "%.3e".format(Locale.US, value)
    }

/**
 * 米 → 毫米级文案。
 *
 * 小于 10 mm 给两位（0.50 mm 这种差别是判据本身）、否则一位；
 * 大于 1 m 的数字（非薄壳场景）在毫米下会很长，此时退回米更可读。
 */
internal fun formatMillimeters(metersM: Double): String {
    val millimeters = metersM * 1_000.0
    return when {
        millimeters >= 1_000.0 -> "%.2f m".format(Locale.US, metersM)
        millimeters < 10.0 -> "%.2f mm".format(Locale.US, millimeters)
        else -> "%.1f mm".format(Locale.US, millimeters)
    }
}

/** 距离文案：小于 1 km 用米（保留一位），否则用公里 —— 与 `surface depth` 的口径一致。 */
internal fun formatTierDistance(distanceM: Double): String =
    if (distanceM < 1_000.0) {
        "%.1fm".format(Locale.US, distanceM)
    } else {
        "%.2fkm".format(Locale.US, distanceM / 1_000.0)
    }

/** 入射余弦文案：只有两位有意义（让位按 1/cos 放大，第二位之后不影响判据）。 */
internal fun formatTierCosine(cosine: Double): String = "%.2f".format(Locale.US, cosine)

/**
 * 秒数 → 可读时长。
 *
 * 分段刻意不等距：秒级给两位（充能 0.35 s 这种差别是判据），分钟级一位，
 * 年级用 365.25 天并把「超过 10 年」切到科学计数法（星系际尺度下 1.2e4 年比一串数字好读）。
 *
 * @param seconds 时长（秒）；非有限 / 负数返回 `—`
 */
internal fun formatSecondsDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0.0) return "—"
    val yearSeconds = 365.25 * 24.0 * 3600.0
    return when {
        seconds < 1.0 -> "${"%.2f".format(seconds)} s"
        seconds < 120.0 -> "${"%.1f".format(seconds)} s"
        seconds < 7200.0 -> "${"%.1f".format(seconds / 60.0)} min"
        seconds < 10.0 * yearSeconds -> "${"%.1f".format(seconds / yearSeconds)} 年"
        else -> "${"%.1e".format(seconds / yearSeconds)} 年"
    }
}

/** 单位向量按三位小数打印（[Vec3.describe] 只到两位，判方向够但读不出"差了几度"）。 */
internal fun formatUnitVector(vector: Vec3?): String {
    if (vector == null) return "无"
    return String.format(
        Locale.US,
        "(%.3f, %.3f, %.3f)",
        vector.x,
        vector.y,
        vector.z,
    )
}

/** 两个单位向量的点积，带符号三位小数；缺任一侧时返回 `n/a`。 */
internal fun formatUnitDot(a: Vec3?, b: Vec3?): String {
    if (a == null || b == null) return "n/a"
    return String.format(Locale.US, "%+.3f", Vec3.dot(a, b))
}
