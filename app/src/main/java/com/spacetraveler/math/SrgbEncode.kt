package com.spacetraveler.math

/**
 * 线性光分量 → 8 位 sRGB 字节（IEC 61966-2-1 传输函数）。
 *
 * ## 为什么需要它
 *
 * 项目里所有光照计算都在**线性空间**（`LinearRgb` / `LinearColor`），而写进
 * `Bitmap` 的字节会被硬件按 **sRGB** 解码回线性。直接把 `linear × 255` 写进去，
 * 读回来只有 `linear^2.2` 那么亮（线性 0.25 → 0.05，暗 5 倍）——
 * 这是"真实数据接上了但颜色明显不对"时最先要排除的一条（KB `06-api-surface.md` §4.0.16）。
 *
 * ## 为什么放在 `math`
 *
 * 贴图烘焙（`skin`）、环境光（`surface`）、星体着色（`star`）都要用它；
 * 放在任一能力模块里都会让另一个反向依赖它。`math` 是唯一没有下游依赖的一层。
 *
 * @param linear 线性分量（可以超出 `[0, 1]`，超出部分按端点夹住）
 * @return `0..255` 的 sRGB 字节
 */
fun sRgbByteOfLinear(linear: Float): Int {
    val clamped = linear.coerceIn(0f, 1f).toDouble()
    val encoded = if (clamped <= 0.0031308) clamped * 12.92 else 1.055 * Math.pow(clamped, 1.0 / 2.4) - 0.055
    return (encoded * 255.0 + 0.5).toInt().coerceIn(0, 255)
}
