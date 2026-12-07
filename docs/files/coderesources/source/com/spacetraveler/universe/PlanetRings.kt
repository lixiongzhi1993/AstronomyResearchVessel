package com.spacetraveler.universe

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.ring.RingBand
import com.spacetraveler.celestial.ring.RingPresets
import com.spacetraveler.celestial.ring.RingSystemSpec
import com.spacetraveler.math.DoubleVec3

/**
 * 太阳系**有环行星**的星环来源（阶段 2.4）。
 *
 * 只覆盖太阳系里真实有环的两颗：土星（主环系）与天王星（窄暗环）。
 * 程序化生成系统**不抽环**（`celestial-generation-params.md` §「卫星与行星环（数据类留空位，不抽）」），
 * 所以环与 [SolarSystem] 一样是 **authored**：按行星名查，查不到就是无环。
 *
 * ## 半径单位
 *
 * 返回的 [RingSystemSpec] 半径是**行星半径倍数**（与 `celestial/ring/RingPresets` 同一约定），
 * 和 [com.spacetraveler.surface.SphereProxy] 的单位球同源：集成时环面与球面代理放在同一位置、
 * 乘同一个 `radiusM` 缩放，环就正好套在行星赤道面。
 *
 * @param planetName 行星中文名（与 [SolarSystem.PLANET_SEEDS] 一致）
 * @param seed 该行星的种子（与球面代理同一份，保证环纹与地表同 seed 可复现）
 * @return 星环系统；该行星无环时 `null`
 */
object PlanetRings {

    /** 有环行星名（用于日志 / 单测断言）。 */
    val ringPlanetNames: Set<String> = setOf("土星", "天王星")

    /**
     * 按行星名取星环系统。
     *
     * 土星用 `RingPresets.create("saturn", …)`（迁移自子项目的 C/B/A/F 环 + 卡西尼缝预设）；
     * 天王星用本文件内联的窄暗环（NASA Uranus Fact Sheet 量级，见 [uranusRings]）。
     */
    fun ringSystemOf(planetName: String, seed: Long): RingSystemSpec? {
        val system =
            when (planetName) {
                "土星" -> RingPresets.create("saturn", seed)
                "天王星" -> uranusRings(seed)
                else -> return null
            }
        // 环面法线 = **行星自转轴**（不是参考面 +Y）。
        //
        // 不倾斜的后果是物理错误而不是风格差异：飞船摆位落在参考面内，与 +Y 夹角 90°，
        // 零厚度环面与视线共面 ⇒ 投影面积 ≈ 0（2026-12-06 实测：实体在、像素为 0）。
        // 倾斜量见 [PlanetObliquity]；没有倾角数据时保留预置的法线，不做二次兜底猜测。
        val pole = PlanetObliquity.poleOf(planetName) ?: return system
        return system.copy(pole = pole)
    }

    /**
     * 天王星窄环：半径 1.65–2.03 R（ε/δ/γ/η/β/α 等窄环的真实量级），
     * 反照率 0.15–0.22、光学厚度 0.3–0.6，全是**暗窄环**——远处只是一条暗线。
     * 只保留三组代表性环（α/β、γ/δ、ε），不逐环建模。
     *
     * 纯尘埃（`asteroidDensity = 0`）：天王星环没有可分辨的大块，只有尘。
     */
    private fun uranusRings(seed: Long): RingSystemSpec =
        RingSystemSpec(
            bands =
                listOf(
                    RingBand(
                        innerRadius = 1.72,
                        outerRadius = 1.76,
                        thickness = 0.004,
                        color = uranusTone(),
                        opacity = 0.35,
                        dustDensity = 0.3,
                        particleDensity = 0.3,
                        asteroidDensity = 0.0,
                        albedo = 0.18,
                        label = "α/β 环",
                    ),
                    RingBand(
                        innerRadius = 1.88,
                        outerRadius = 1.91,
                        thickness = 0.004,
                        color = uranusTone(),
                        opacity = 0.45,
                        dustDensity = 0.35,
                        particleDensity = 0.35,
                        asteroidDensity = 0.0,
                        albedo = 0.20,
                        label = "γ/δ 环",
                    ),
                    RingBand(
                        innerRadius = 2.01,
                        outerRadius = 2.03,
                        thickness = 0.004,
                        color = uranusTone(),
                        opacity = 0.55,
                        dustDensity = 0.4,
                        particleDensity = 0.4,
                        asteroidDensity = 0.0,
                        albedo = 0.22,
                        label = "ε 环",
                    ),
                ),
            pole = DoubleVec3(0.0, 1.0, 0.0),
            seed = seed,
        )

    /** 天王星环的暗灰蓝色调。 */
    private fun uranusTone(): LinearColor = LinearColor.fromSrgb255(120, 135, 150)
}
