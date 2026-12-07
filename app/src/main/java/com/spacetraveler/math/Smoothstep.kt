package com.spacetraveler.math

/**
 * 平滑阶跃（两端斜率 0），与 GLSL `smoothstep` 同一语义。
 *
 * 为什么在 `math`：它被 `surface` / `universe` / `celestial` / `galaxy` / `compact` /
 * `flight` / `portal` 共同使用。此前它作为 `surface` 包内的 `internal` 顶层函数存在，
 * `universe` 用一次就得反向 import `surface`（ADR-0025 环回潮的另一半）。
 *
 * ## 边界
 *
 * - `edge1 <= edge0`（退化或区间反向）：退化成硬阶跃（`x < edge0` 为 0，否则 1），**不**返回 NaN；
 * - `x` 在区间外：钳到 0 / 1；
 * - 入参 NaN：`coerceIn` 不处理 NaN，会一路传播 —— 调用方必须保证输入有限（这是刻意行为：
 *   静默把 NaN 变成 0 会掩盖上游的几何错误）。
 *
 * @param edge0 下边界（含）
 * @param edge1 上边界（含）
 * @param x 输入
 * @return `0..1` 的平滑权重
 */
fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
    if (!(edge1 > edge0)) return if (x < edge0) 0.0 else 1.0
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

/**
 * [smoothstep] 的单精度版本。
 *
 * 单精度调用点（大气散射、地面配色）原来各有一份私有实现，公式相同、只是精度不同；
 * 这里保留 Float 重载是为了**不改动它们的数值路径**（Double 往返会引入 1 ulp 差异，
 * 在逐像素着色里会被放大成条带）。
 */
fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (!(edge1 > edge0)) return if (x < edge0) 0f else 1f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
