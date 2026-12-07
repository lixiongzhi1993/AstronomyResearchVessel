package com.spacetraveler.universe

/**
 * 程序化天图的**一条视线采样结果**（[GalaxySkyRadianceSource.sample] 的返回值）。
 *
 * 单位说明：`radiance` 是任意单位的面亮度（沿视线积出的发射率 × 透过率，
 * 只用于相对比较与标定，不是物理的 `erg/s/cm²/arcsec²`）；颜色分量已含消光红化，0–1。
 *
 * 2026-11-15（P4b）：随旧模型 `GalaxySkyModel` 退役，从它内部搬到契约旁边 ——
 * 它描述的是**契约**的返回值形状，不是某一套积分器的私有类型。
 *
 * @param radiance 沿视线的积分面亮度（任意单位）
 * @param red 红化后的红分量（0–1）
 * @param green 红化后的绿分量（0–1）
 * @param blue 红化后的蓝分量（0–1）
 * @param extinctionAv 该视线的总消光 `A_V`（星等），用于日志与判据
 */
data class GalaxySkySample(
    val radiance: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
    val extinctionAv: Float,
)
