package com.spacetraveler.predev.navigator.reply

import java.util.Locale

/**
 * 把快照里的数值转成"能被念出来"的中文片段。
 *
 * 这里**只做单位换算与取整**，不做任何推算（例如不用距离 ÷ 速度算 ETA）。
 * 换算是必要的：父项目用米，玩家期待"公里"；但换算不引入新事实。
 */
class FactFormatter {

    /**
     * 距离：按玩家习惯分档。
     *
     * 1 km 以下按米；1000 km 以下按公里；再远用"万公里"；1 亿公里以上用"亿公里"。
     * 阈值都取整（10^3 / 10^6 / 10^11 米），避免 12,400,000 米被念成 "12400.0 公里"。
     */
    fun distance(meters: Double): String {
        val safe = meters.coerceAtLeast(0.0)
        return when {
            safe < 1_000.0 -> "${safe.toInt()} 米"
            safe < 1_000_000.0 -> withOneDecimal(safe / 1_000.0) + " 公里"
            safe < 100_000_000_000.0 -> withOneDecimal(safe / 10_000_000.0) + " 万公里"
            else -> withOneDecimal(safe / 100_000_000_000.0) + " 亿公里"
        }
    }

    /** 时长：60 秒以下按秒，1 小时以下按"分 秒"，更久按"小时 分"。 */
    fun duration(seconds: Double): String {
        val total = seconds.coerceAtLeast(0.0).toLong()
        return when {
            total < 60 -> "$total 秒"
            total < 3_600 -> "${total / 60} 分 ${total % 60} 秒"
            else -> "${total / 3_600} 小时 ${(total % 3_600) / 60} 分"
        }
    }

    /** 速度：统一按"公里每秒"，一位小数。 */
    fun speed(metersPerSecond: Double): String =
        withOneDecimal(metersPerSecond.coerceAtLeast(0.0) / 1_000.0) + " 公里每秒"

    /** 百分比：整数。 */
    fun percent(value: Double): String = "${value.coerceIn(0.0, 100.0).toInt()}%"

    /** 保留一位小数；用 ROOT locale 避免某些系统把小数点写成逗号。 */
    private fun withOneDecimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
}
