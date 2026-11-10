package com.spacetraveler.math

/**
 * **可变**的线性 RGB 容器：逐纹素热循环的输出载体。
 *
 * ## 为什么要有它
 *
 * [LinearRgb] 是不可变值类，每次运算都新建对象。T2 曲壳带的光栅器每个纹素要算
 * 底色 → 乘微观纹理 → 上光照 → 钳位，一帧 7,552 个纹素就是几万个临时对象。
 * 模拟器实测：进带之后 `GC freed 12 MB` 每 ~200 ms 一次（进带之前 1.8 s 一次）。
 *
 * 所以热循环里改成"调用方复用一个实例、被调方往里写"。语义与 [LinearRgb] 相同
 * （0–1，**线性**空间，不做 gamma 编码），只是多了可写字段。
 *
 * ## 使用约束
 *
 * - 只在**单线程**的热循环里复用（T2 光栅化在主线程上逐纹素跑）。
 * - **不要**把它存进任何长生命周期的容器：下一个纹素就会覆盖它。
 * - 需要不可变结果时用 [toLinearRgb] 拷一份。
 */
class MutableLinearRgb(
    /** 红分量（线性空间，0–1） */
    var red: Float = 0f,
    /** 绿分量（线性空间，0–1） */
    var green: Float = 0f,
    /** 蓝分量（线性空间，0–1） */
    var blue: Float = 0f,
) {

    /** 逐分量赋值。 */
    fun set(red: Float, green: Float, blue: Float) {
        this.red = red
        this.green = green
        this.blue = blue
    }

    /** 从不可变颜色拷入（用于把常量色板写进复用实例）。 */
    fun set(from: LinearRgb) {
        red = from.red
        green = from.green
        blue = from.blue
    }

    /** 数乘（用于光照 / 纹理调制）。 */
    fun scale(factor: Float) {
        red *= factor
        green *= factor
        blue *= factor
    }

    /** 钳到可显示范围（与 [LinearRgb.clamped] 同一语义）。 */
    fun clamp() {
        red = red.coerceIn(0f, 1f)
        green = green.coerceIn(0f, 1f)
        blue = blue.coerceIn(0f, 1f)
    }

    /** 拷成不可变值（离开热循环后才可用）。 */
    fun toLinearRgb(): LinearRgb = LinearRgb(red, green, blue)
}
