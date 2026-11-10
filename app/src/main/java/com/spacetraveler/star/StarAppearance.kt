package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb

/**
 * 一颗恒星"长什么样"的全部输入。
 *
 * ## 为什么只有四项
 *
 * 星体的观感由**有效温度**（决定色调）与**表面扰动**（米粒组织 / 黑子）决定，
 * 前者由 `universe` 层从黑体拟合算出来再传进来，本模块不重算温度——
 * 否则"同温度两颗星颜色不一样"这类问题会在两个地方各有一个成因。
 *
 * @param baseColor 光球基色（线性 RGB，已含温度决定的色调）。来自 `SkyBody` 的顶点色
 * @param seed 表面扰动的种子。**同一种子必须给出同一个表面**，否则每次抵达看到的
 *   米粒组织都不一样，无法做 A/B 对比
 * @param granulationAmplitude 米粒组织相对基色的亮度起伏幅度（0–1）。
 *   0.10 表示"最亮处比平均亮 10%"。真实太阳的粒间暗纹约 15–20%，但它是
 *   角秒级结构，这里画的是"带限后的大尺度起伏"，压到 0.10 才不会看起来像花斑
 * @param spotCoverage 黑子覆盖率（0–1）。0.06 表示约 6% 的表面被压暗
 */
data class StarAppearance(
    val baseColor: LinearRgb,
    val seed: Long,
    val granulationAmplitude: Float = DEFAULT_GRANULATION_AMPLITUDE,
    val spotCoverage: Float = DEFAULT_SPOT_COVERAGE,
) {

    /** 表面扰动的种子是否一致（用于日志与单测，不参与渲染）。 */
    fun describe(): String =
        "星体外观 基色=${"%.2f/%.2f/%.2f".format(baseColor.red, baseColor.green, baseColor.blue)} " +
            "米粒=${"%.2f".format(granulationAmplitude)} 黑子=${"%.2f".format(spotCoverage)}"

    companion object {

        /**
         * 默认米粒组织幅度。
         *
         * 依据：太阳光球的米粒（granule）对比度实测约 10–20%，但那是**角秒级**结构，
         * 在 25° 的圆面上会细到看不见；能画出来的只有"超米粒"尺度（约 30,000 km），
         * 视觉上就是缓慢的亮暗斑。
         *
         * **0.35（2026-11-02 起）**：用 CPU 预览量过同等条件（L5 球、频率 4.0、
         * 25° 圆面）的角向亮度起伏——
         * 0.10 → 0.9 灰阶（看不见）、0.16 → 2.5、**0.35 → 5.5（约 2.5%，能看出斑驳）**、
         * 0.50 → 8（接近"花斑"，太抢戏）。所以取 0.35。
         * 这是观感参数，不是物理常量，允许按真机观感调。
         */
        const val DEFAULT_GRANULATION_AMPLITUDE = 0.35f

        /** 默认黑子覆盖率：约 6%。太阳活动峰年黑子面积也就千分之几，这里放大到"看得出来"。 */
        const val DEFAULT_SPOT_COVERAGE = 0.06f
    }
}
