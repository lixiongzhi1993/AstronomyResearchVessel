package com.spacetraveler.design

/**
 * WCAG 2.1 的**相对亮度 / 对比度**计算（纯数学，无 Android / Compose 依赖）。
 *
 * ## 为什么单独一个文件
 *
 * 至少有三处需要"这个灰放在那个底上够不够读"：平板界面、浏览器（纸感主题）、
 * 播放器（暗舞台）。各自的调色板互不相干，但**算法只有一套** ——
 * 抄三份必然出现某一份把 gamma 反变换漏掉，得出"很够读"的假结论
 * （线性亮度算出来的比值会偏高，正是最容易被误用的那个版本）。
 *
 * 公式出处：WCAG 2.1 §relative luminance / §contrast ratio
 * （https://www.w3.org/TR/WCAG21/#dfn-relative-luminance）。
 *
 * 单位与坐标系不涉及：输入是 8 位 sRGB 通道，输出是无量纲比值。
 */
object ContrastMath {

    /**
     * 单个 8 位 sRGB 通道的线性化值。
     *
     * @param channel 0..255（越界会夹取）
     * @return 0..1 的线性分量
     */
    fun linearChannel(channel: Int): Double {
        val c = channel.coerceIn(0, 255) / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    /**
     * 一个 24 位 RGB（0xRRGGBB）的相对亮度。
     *
     * @param rgb 24 位 RGB；高位字节不参与计算
     */
    fun relativeLuminance(rgb: Int): Double =
        0.2126 * linearChannel((rgb shr 16) and 0xFF) +
            0.7152 * linearChannel((rgb shr 8) and 0xFF) +
            0.0722 * linearChannel(rgb and 0xFF)

    /**
     * 两色的对比度（1:1 – 21:1，与顺序无关）。
     *
     * @param first 24 位 RGB
     * @param second 24 位 RGB
     */
    fun contrastRatio(first: Int, second: Int): Double {
        val a = relativeLuminance(first)
        val b = relativeLuminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    /** 红色通道（0..255）。 */
    fun red(rgb: Int): Int = (rgb shr 16) and 0xFF

    /** 绿色通道（0..255）。 */
    fun green(rgb: Int): Int = (rgb shr 8) and 0xFF

    /** 蓝色通道（0..255）。 */
    fun blue(rgb: Int): Int = rgb and 0xFF
}
