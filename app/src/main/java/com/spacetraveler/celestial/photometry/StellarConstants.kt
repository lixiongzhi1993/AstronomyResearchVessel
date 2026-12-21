package com.spacetraveler.celestial.photometry

/**
 * 恒星物理量的**唯一定标常数**（太阳基准）。
 *
 * ## 为什么单独一个文件
 *
 * 这些常数既是生成侧（`universe.StellarModel`）的输入，也是观测侧
 * （[SunAngularSize]、`surface` 的日盘与光照）的输入。此前它们分别住在
 * `universe.StellarModel` 与 `universe.PlanetModel` 里，`surface` 想用一次就得反向
 * import `universe`（ADR-0025 记录的环回潮）。
 *
 * 现在的关系是：`celestial.photometry` 只依赖 `math`，`universe` / `surface` / `lighting`
 * 都向下依赖它；`StellarModel` / `PlanetModel` 保留同名的 `const val` 别名，
 * 只是为了不让几十个既有调用点同时改动 —— **数值只有这一份**。
 */
object StellarConstants {

    /**
     * 太阳有效温度（K）：Stefan–Boltzmann 反解的定标点。
     *
     * 5772 K 是 IAU 2015 决议的标称值；生成侧 `Teff = 5772 · (L/L☉)^0.25 · (R/R☉)^−0.5`，
     * 观测侧反解 `R/R☉ = √(L/L☉) / (T/T☉)²` 用的是同一个数 —— 两边必须是同一个常量，
     * 否则 T3 反解出的半径与星体层差 0.2%（太阳就够差出半个像素）。
     */
    const val SUN_TEMPERATURE_K = 5772.0

    /**
     * 太阳半径折合天文单位：`1 R☉ = 0.00465047 AU`（= 695 631 km）。
     *
     * 教科书常写 696 000 km（0.00465047 与 0.00465247 差 0.05%）；本项目一律以本值为准，
     * 于是 1 AU 处的太阳半角是 `asin(0.00465047) = 0.26644°`（不是 0.2666°）。
     */
    const val SUN_RADIUS_IN_AU = 0.00465047
}
