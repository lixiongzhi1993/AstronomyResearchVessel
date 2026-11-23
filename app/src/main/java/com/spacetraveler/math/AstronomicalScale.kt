package com.spacetraveler.math

/**
 * 光年 / 秒差距 / 天文单位之间的换算常数（**全项目唯一一份**）。
 *
 * ## 为什么必须集中
 *
 * 同一组换算在 `starmap`（沙盘尺度）、`galaxy`（盘内里程）、`navigation`（HUD 读数）
 * 与 `universe`（恒星间距）里各用一次。以前 `AU_PER_LY` 写成 `63241.0`
 * （5 位有效数字，相对误差 1.2×10⁻⁶），而 1 ly ≈ 6.3×10⁴ AU：
 * 拿它把一个跨星系位置存成 AU 再换回来，误差就到 **几十亿米**量级。
 * 这类误差不会立刻表现为"画面错"，而是"存档读回来位置偏了一点"，
 * 事后极难归因 —— 所以只允许在这里定义（ADR-0003、缺口 #33）。
 *
 * ## 推导（都可复算）
 *
 * | 量 | 值 | 来源 |
 * | --- | --- | --- |
 * | [METERS_PER_LY] | 9 460 730 472 580 800 m | c = 299 792 458 m/s × 儒略年 31 557 600 s |
 * | [AU_PER_LY] | 63 241.077 084 266 28 | [METERS_PER_LY] / [AstronomicalUnit.METERS_PER_AU] |
 * | [LY_PER_PC] | 3.261 563 776 944 | 1 pc = 648 000/π AU |
 * | [LY_PER_MPC] | 3 261 563.776 944 | [LY_PER_PC] × 10⁶ |
 *
 * ## 单位约定
 *
 * - `AU_PER_*` 给"以天文单位为单位"的位置换算（系内 / 邻星）；
 * - `LY_PER_MPC` 与 `MPC_PER_LY` 给沙盘与星图（Mpc 级）；
 * - **不要把 m 与 Mpc 混在一个表达式里**：中间量会掉到 1e-22，Float 直接归零。
 */
object AstronomicalScale {

    /**
     * 1 光年的米数（光速 × 儒略年，整数米，无测量误差）。
     *
     * 用儒略年（365.25 d）而不是恒星年：IAU 定义光年即此值。
     */
    const val METERS_PER_LY: Double = 299_792_458.0 * 31_557_600.0

    /**
     * 1 光年含多少天文单位。
     *
     * 精确值 63 241.077 084 266 28；**不要**再写 `63241.0`（旧值相对误差 1.2×10⁻⁶，
     * 在 1 ly 处等于 1.1×10⁵ km 的位置误差）。
     */
    const val AU_PER_LY: Double = 63_241.077_084_266_28

    /** 1 秒差距含多少光年（1 pc = 648 000/π AU，再除以上一条）。 */
    const val LY_PER_PC: Double = 3.261_563_776_944

    /** 1 百万秒差距含多少光年（星图与沙盘用）。 */
    const val LY_PER_MPC: Double = 3_261_563.776_944

    /** 1 光年含多少百万秒差距。 */
    const val MPC_PER_LY: Double = 1.0 / LY_PER_MPC

    /**
     * 1 百万秒差距含多少天文单位（≈ 2.06×10¹¹）。
     *
     * 只给"把 AU 级长度画到 Mpc 级沙盘"的换算用；参与运算前先确认量级不会溢出 Float。
     */
    const val AU_PER_MPC: Double = AU_PER_LY * LY_PER_MPC

    /** 1 天文单位含多少百万秒差距（≈ 4.848×10⁻¹²）。 */
    const val MPC_PER_AU: Double = 1.0 / AU_PER_MPC
}
