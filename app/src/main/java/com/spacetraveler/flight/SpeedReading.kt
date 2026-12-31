package com.spacetraveler.flight

import com.spacetraveler.math.AstronomicalScale
import com.spacetraveler.drive.SpeedUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.roundToLong
import com.spacetraveler.drive.ThrottleTier

/**
 * 速度读数：把**语义速度**（内部唯一单位 km/s）换成玩家能读的形式。
 *
 * ## 为什么显示层要单独一个类型
 *
 * 内部一律用 km/s（[ThrottleTier.speedBandKmPerSecond]），因为混用单位是这类代码
 * 最经典的 bug：把 ly/s 当 km/s 用，差 9.46×10¹² 倍，而且数字看起来"没毛病"。
 * 但玩家不可能读 `4.73e18 km/s`，所以**只在这一层做单位换算与截断**，
 * 别处不允许再写单位逻辑（否则 HUD 与日志会显示不同的数）。
 *
 * ## 单位怎么选
 *
 * 按**档位**决定单位族，不按数值大小猜：
 *
 * | 档位 | 单位 |
 * | --- | --- |
 * | 亚光速 | `km/s` |
 * | 行星系超巡 | `c`（光速倍数） |
 * | 恒星际 / 星区 / 星系内跃迁 | `ly/s` |
 * | 星系际 / 星系群 / 星系团跃迁 | `kly/s` |
 * | 超星系团 / 可观测宇宙跃迁 | `Mly/s` |
 *
 * 按档位选而不是按大小选，是因为同一档内玩家需要**同一个刻度感**
 * （超巡读数从 0.001c 一路涨到 2001c，中途换成 km/s 会让人瞬间失去比较基准）。
 * 单位由档位自己声明（[ThrottleTier.speedUnit]）：2026-11-15 档位数从 4 个跃迁档
 * 扩到 8 个之后，"每个档配哪个单位"是一张表，不该再散落在一个 `when` 里。
 *
 * @param value 换算到 [unit] 之后的数值
 * @param unit 显示单位
 * @param tier 产生这个读数的档位（HUD 用来上色 / 前缀）
 */
data class SpeedReading(
    val value: Double,
    val unit: SpeedUnit,
    val tier: ThrottleTier,
) {

    /** `"12 ly/s"` 这样的完整文本（两位有效数字）。 */
    fun text(): String = "${formatTwoSignificantDigits(value)} ${unit.label}"

    /**
     * HUD 主行：`"JUMP_SYSTEM · 12 ly/s"`。
     *
     * 档位前缀必须一直在：玩家要能一眼看出"我现在是不是在跃迁里"，
     * 因为跃迁档不能转向、也没有后退，这个认知差异比速度数字更重要。
     */
    fun hudLine(): String = "${tier.titleZh} · ${text()}"

    companion object {

        /**
         * 按档位换算。
         *
         * @param tier 当前档位
         * @param kmPerSecond 语义速度（km/s），可以是负值（后退）
         */
        fun of(tier: ThrottleTier, kmPerSecond: Double): SpeedReading =
            SpeedReading(kmPerSecond / tier.speedUnit.kilometersPerUnit, tier.speedUnit, tier)
    }
}

/**
 * 两位有效数字，**小数点后最多四位**。
 *
 * 为什么不做"两位小数"：这个项目里读数跨 25 个数量级，
 * 固定小数位在 `0.001c` 与 `2001c` 上会分别丢光信息与刷一堆垃圾位。
 * 两位有效数字在两端都恰好可读（`0.0010` / `3000`）。
 *
 * 为什么还要再加一道"最多四位小数"：两位有效数字对**极小值**会失控 ——
 * 亚光速的平方曲线在行程刚离开零点时给出 `3.2e-6 km/s` 这种数，
 * 两位有效数字会照原样印成 `0.0000032`，HUD 上就是"小数点后一长串"。
 * 这种量级在飞船观感上就是静止，印出更多位只是噪声。所以超过四位直接四舍五入到
 * 四位，舍完等于 0 就写 `0`。
 *
 * 故意**不用科学计数法**：`2.0e3 c` 在 VR 里比 `2000 c` 难读，
 * 而且玩家对"多少倍光速"有直觉。超大数（跃迁档）由单位前缀吸收，不需要指数。
 * **唯一的例外**是显示屏上的 km/s 读数（数值不带单位前缀，纯 km/s 会到 1e8 量级）：
 * 那里走 [formatSpeedKmPerSecondReadout]，超过 10000 切指数记法。
 *
 * @param value 原始数值；负值保留符号
 * @param maxDecimals 小数点后最多几位（默认 4，见上）
 */
fun formatTwoSignificantDigits(value: Double, maxDecimals: Int = MAX_SIGNIFICANT_DECIMALS): String {
    if (!value.isFinite()) return "—"
    if (value == 0.0) return "0"
    val magnitude = abs(value)

    // 第一位有效数字的十进制位：2997.9 → 3；0.001 → -3。
    // 用"缩放回去再修正"而不是直接 floor(log10)：log10(0.001) 在浮点里可能是
    // -2.9999999999999996，floor 之后会掉成 -4，读数就多出一位垃圾。
    var exponent = floor(log10(magnitude)).toInt()
    var scaled = magnitude / 10.0.pow(exponent)
    if (scaled >= 10.0) {
        exponent += 1
        scaled /= 10.0
    } else if (scaled < 1.0) {
        exponent -= 1
        scaled *= 10.0
    }

    // 两位有效数字 ⇒ 小数点后保留 (1 − exponent) 位，但不允许超过 maxDecimals；
    // 结果是负数时表示"取整到十/百/千…"
    val decimals = (1 - exponent).coerceAtMost(maxDecimals)
    val rounded: Double =
        if (decimals >= 0) {
            val step = 10.0.pow(decimals)
            (value * step).roundToLong() / step
        } else {
            val step = 10.0.pow(-decimals)
            kotlin.math.round(value / step) * step
        }
    if (rounded == 0.0) return "0"

    return if (decimals >= 1) {
        // 补足尾部 0，保证"1.0"而不是"1"
        String.format(java.util.Locale.US, "%.${decimals}f", rounded)
    } else {
        // 用 %.0f 而不是 Long.toString：跃迁档的原始数值可能超过 Long 的量程
        String.format(java.util.Locale.US, "%.0f", rounded)
    }
}

/**
 * **显示屏上的 km/s 速度读数**：超过 [SPEED_EXPONENTIAL_THRESHOLD] 时改用指数记法。
 *
 * ## 为什么需要单独一条（负责人 2026-12-14 需求 3）
 *
 * 原话：「各个显示屏上的速度显示以 km/s 为单位会导致很多位 0 显示，建议数值显示在
 * 大于 10000 时使用指数显示方式」。超巡 / 跃迁档的 km/s 数值是
 * `33 800 000` / `120 000 000 000` 这种 8–12 位裸数字，两位有效数字**只截尾不截头**，
 * 于是整块读数被一堆零撑满，玩家读不出量级。
 *
 * ## 口径
 *
 * | 量级 | 形式 | 例子 |
 * | --- | --- | --- |
 * | `|v| ≤ 10000` | 两位有效数字（与 [formatTwoSignificantDigits] 完全一致） | `200` / `1234` / `0.0012` |
 * | `|v| > 10000` | 两位有效数字的指数记法，底数 ∈ [1, 10) | `1.2e4` / `3.4e7` / `2.8e19` |
 *
 * 指数不写 `+`、不补零（`1.2e4` 而不是 `1.2e+04`）：VR 里字宽固定，多两个字符就会
 * 把相邻元素挤走（与 [formatLightYearDistance] 用中文量级词同一个理由）。
 *
 * 阈值是**严格大于** 10000：`10000` 本身仍写 `10000`（4 位数字，没有"很多位 0"的问题），
 * `10001` 起才切。负值保留符号（后退速度必须读得出是倒车）。
 *
 * @param value 速度（km/s）；非有限值返回 `—`
 */
fun formatSpeedKmPerSecondReadout(value: Double): String {
    if (!value.isFinite()) return "—"
    val magnitude = abs(value)
    if (magnitude <= SPEED_EXPONENTIAL_THRESHOLD) return formatTwoSignificantDigits(value)
    val sign = if (value < 0.0) "-" else ""
    val (mantissa, exponent) = twoSignificantDigitsExponential(magnitude)
    return "$sign$mantissa" + "e" + exponent.toString()
}

/**
 * 把正数写成"两位有效数字 × 10ᵉ"，返回 `(尾数文本, 指数)`。
 *
 * 尾数保留一位小数（两位有效数字），`rounded == 10.0` 时进位到 `1.0` 并把指数 +1 ——
 * 少这一步，`9.99e4` 会印成 `10.0e4`（三位有效数字、且底数越界）。
 *
 * @param magnitude 正数（调用方保证 `> 0` 且有限）
 */
private fun twoSignificantDigitsExponential(magnitude: Double): Pair<String, Int> {
    var exponent = floor(log10(magnitude)).toInt()
    var mantissa = magnitude / 10.0.pow(exponent)
    // log10 在 10 的整数幂上可能差一个 ulp（1e6 → 5.999999），这里先扶正
    if (mantissa >= 10.0) {
        exponent += 1
        mantissa /= 10.0
    } else if (mantissa < 1.0) {
        exponent -= 1
        mantissa *= 10.0
    }
    var rounded = Math.round(mantissa * 10.0) / 10.0
    if (rounded >= 10.0) {
        rounded = 1.0
        exponent += 1
    }
    return String.format(java.util.Locale.US, "%.1f", rounded) to exponent
}

/** `pow(Int)` 的本地包装：只为让上面的公式读起来像公式。 */
private fun Double.pow(exponent: Int): Double = Math.pow(this, exponent.toDouble())

/**
 * km/s 读数切指数记法的阈值：10000。
 *
 * 需求原文「数值显示在大于 10000 时使用指数显示方式」—— 是"大于"不是"大于等于"，
 * 所以 10000 本身仍是四位定点（见 [formatSpeedKmPerSecondReadout]）。
 */
private const val SPEED_EXPONENTIAL_THRESHOLD = 10_000.0

/**
 * 读数允许的最多小数位数。
 *
 * 四位是"人眼在 1.1 m 外能分辨的最后一位"与"不要印噪声"之间的折中：
 * `0.0012`（1.2 m/s，肉眼就是静止）已经足够，第五位开始玩家读不出、也无意义。
 */
private const val MAX_SIGNIFICANT_DECIMALS = 4

/**
 * 距离的两位有效数字文本（`12 m` / `1.2 km` / `3.4 千 km` / `5.6 万 km` / `1.0 ly`）。
 *
 * 为什么固定两位有效数字：HUD 里这个位置上，**字宽必须可预测**，
 * 否则数字一变长就把相邻元素挤走。两位有效数字 + 量级词在 15 个数量级上
 * 都保持最多 4 个字符的数字部分。
 *
 * 与 [SpeedReading] 放在同一文件，是因为两者都是"物理量 → 玩家可读文本"，
 * 分开会让"两位有效数字"这条约定漂移（一处改了另一处没改，HUD 里两种风格并存）。
 *
 * @param meters 距离（米），负值按 0 处理
 */
fun formatOdometerDistance(meters: Double): String {
    if (!meters.isFinite()) return "—"
    val value = meters.coerceAtLeast(0.0)
    val tenThousandKm = 10_000.0 * 1_000.0
    val hundredMillionKm = 100_000_000.0 * 1_000.0
    return when {
        value < 1_000.0 -> "${formatTwoSignificantDigits(value)} m"
        value < 1_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000.0)} km"
        value < tenThousandKm -> "${formatTwoSignificantDigits(value / 1_000_000.0)} 千 km"
        value < hundredMillionKm -> "${formatTwoSignificantDigits(value / tenThousandKm)} 万 km"
        value < AstronomicalScale.METERS_PER_LY * 0.1 -> "${formatTwoSignificantDigits(value / hundredMillionKm)} 亿 km"
        // 光年量级也要带量级词：跃迁里程可以到 10⁹ ly，写成 `3600000000 ly`
        // 是 10 个字符的裸数字，直接把 HUD 撑开（2026-11-01 模拟器实测）。
        else -> formatLightYearDistance(value / AstronomicalScale.METERS_PER_LY)
    }
}

/**
 * 光年距离文本：`12 ly` / `1.2 千 ly` / `3.4 百万 ly` / `1.1 亿 ly`。
 *
 * 为什么固定用中文量级词而不是科学计数法：HUD 里字宽必须可预测，
 * 量级词每个只占两个汉字宽，而 `3.6e9` 与 `3.6e-3` 混排会让数字列跳动。
 *
 * 为什么放在这一层（而不是 `navigation` 的 HUD 组装里）：里程表（米）与
 * 跃迁距离（光年）都要用同一套量级词，两处各写一份必然漂移。
 *
 * @param lightYears 距离（光年），负值按 0 处理
 */
fun formatLightYearDistance(lightYears: Double): String {
    if (!lightYears.isFinite()) return "—"
    val value = lightYears.coerceAtLeast(0.0)
    return when {
        value < 1_000.0 -> "${formatTwoSignificantDigits(value)} ly"
        value < 1_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000.0)} 千 ly"
        value < 100_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000_000.0)} 百万 ly"
        else -> "${formatTwoSignificantDigits(value / 100_000_000.0)} 亿 ly"
    }
}

/**
 * 时长文本（秒 → `"8.4 s"` / `"2 min 10 s"` / `"1 h 20 min"`）。
 *
 * 跃迁倒计时最长可能到 1 小时（最低速跑完最远距离），所以不能只写秒。
 *
 * @param seconds 剩余秒数；负值按 0 处理
 */
fun formatDuration(seconds: Double): String {
    if (!seconds.isFinite()) return "—"
    val total = seconds.coerceAtLeast(0.0)
    return when {
        total < 60.0 -> "${formatTwoSignificantDigits(total)} s"
        total < 3600.0 -> {
            val minutes = (total / 60.0).toInt()
            val rest = total - minutes * 60.0
            "${minutes} min ${formatTwoSignificantDigits(rest)} s"
        }
        else -> {
            val hours = (total / 3600.0).toInt()
            val minutes = ((total - hours * 3600.0) / 60.0).toInt()
            "$hours h $minutes min"
        }
    }
}