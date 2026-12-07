package com.spacetraveler.celestial.color

/**
 * [LinearColor] 的**可变版本**：光栅热循环里逐纹素复用同一个容器，避免每纹素新建一个颜色对象。
 *
 * ## 为什么需要它（父项目实测）
 *
 * `SurfaceViewAllocationTest` 用 `ThreadMXBean` 量过：T2 曲壳带一帧 7,552 个纹素，
 * 每纹素多分配一个 `LinearColor` 就是约 1 MB/帧 —— 真机上会变成每 200 ms 一次的 GC
 * （2026-11-03 实测过同类现象）。所以着色公式改走 [PlanetSurfaceShader.sampleInto]，
 * 由调用方自备容器。
 *
 * 与 `com.spacetraveler.math.MutableLinearRgb` 的分工：那个是**渲染侧**的单精度顶点色，
 * 这个留在公式侧的**双精度**，转换只在调用方做一次（`PlanetAppearanceSource`）。
 */
class MutableLinearColor(
    /** 线性红，`[0, ∞)`。 */
    var r: Double = 0.0,
    /** 线性绿，`[0, ∞)`。 */
    var g: Double = 0.0,
    /** 线性蓝，`[0, ∞)`。 */
    var b: Double = 0.0,
) {

    /** 整体拷贝一个不可变颜色。 */
    fun set(color: LinearColor) {
        r = color.r
        g = color.g
        b = color.b
    }

    /** 逐通道写值。 */
    fun set(red: Double, green: Double, blue: Double) {
        r = red
        g = green
        b = blue
    }

    /** 朝 [target] 按 `t ∈ [0,1]` 插值（与 [LinearColor.mix] 同定义、同钳位）。 */
    fun mixToward(target: LinearColor, t: Double) {
        val clamped = t.coerceIn(0.0, 1.0)
        r += (target.r - r) * clamped
        g += (target.g - g) * clamped
        b += (target.b - b) * clamped
    }

    /** 装回不可变颜色（分配一次，只用于冷路径 / 测试）。 */
    fun toLinearColor(): LinearColor = LinearColor(r, g, b)
}
