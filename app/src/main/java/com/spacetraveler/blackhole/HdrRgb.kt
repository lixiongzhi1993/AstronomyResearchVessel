package com.spacetraveler.blackhole

/**
 * **HDR 线性颜色**（可复用的可变实例）：三个分量允许大于 1。
 *
 * 为什么不用 `LinearColor` / `MutableLinearRgb`：前者是 data class（逐像素烘焙要建
 * 几十万个短命对象），后者把分量钳在 0–1（吸积盘的多普勒增亮 `g⁴` 能到 5 以上，
 * 钳掉之后"一侧明显更亮"就没了）。黑洞烘焙是**先算 HDR、最后一次性色调映射**，
 * 所以这里单独要一个不钳位、可复用的三通道容器。
 *
 * 单位：线性光（不是 sRGB 编码值），无上限；负值不合法，写入方负责钳到 ≥ 0。
 */
class HdrRgb(
    /** 红分量（线性光，≥ 0） */
    var red: Double = 0.0,
    /** 绿分量（线性光，≥ 0） */
    var green: Double = 0.0,
    /** 蓝分量（线性光，≥ 0） */
    var blue: Double = 0.0,
) {

    /** 整组赋值。 */
    fun set(red: Double, green: Double, blue: Double) {
        this.red = red
        this.green = green
        this.blue = blue
    }

    /** 清空为黑（"这条光线没有发出任何可见光"）。 */
    fun clear() {
        red = 0.0
        green = 0.0
        blue = 0.0
    }
}
