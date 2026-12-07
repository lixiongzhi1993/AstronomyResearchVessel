// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/system/RingSystem.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.orbit

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.noise.ValueNoise3
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * 一条环带：内外半径、法向光学厚度、反照率。
 *
 * 数据来源：NASA NSSDCA, *Saturnian Rings Fact Sheet*（D/C/B/Cassini/A/F 的内外边缘、
 * 光学厚度区间与反照率区间）：
 * https://nssdc.gsfc.nasa.gov/planetary/factsheet/satringfact.html
 *
 * 区间值取中值；本预研只需要"看起来像土星环"，不做辐射传输反演。
 *
 * @property innerRadiusKm 内缘半径（km）
 * @property outerRadiusKm 外缘半径（km）
 * @property normalOpticalDepth 法向光学厚度 τ（0 = 透明）
 * @property albedo 环粒子的反照率（0–1）
 * @property label 中文名（只用于调试输出）
 */
data class SolarRingBand(
    val innerRadiusKm: Double,
    val outerRadiusKm: Double,
    val normalOpticalDepth: Double,
    val albedo: Double,
    val label: String,
) {
    init {
        require(innerRadiusKm >= 0.0) { "环带内缘不能为负：$innerRadiusKm" }
        require(outerRadiusKm > innerRadiusKm) { "环带外缘必须大于内缘：$outerRadiusKm ≤ $innerRadiusKm" }
        require(normalOpticalDepth >= 0.0) { "光学厚度不能为负：$normalOpticalDepth" }
    }
}

/**
 * 一个环系：若干环带 + 基色 + 径向噪声种子。
 *
 * ## 渲染约定
 *
 * - 环是**极薄**的圆盘（厚度可忽略），只在行星赤道面内求交。
 * - 不透明度用 `α = 1 - exp(-τ / max(0.15, |cosθ|))`：θ 是视线与环面法线的夹角，
 *   掠射时路径更长、更不透明（简化的一层薄盘模型）。
 * - 径向纹理是确定性噪声；同 seed 同像素。
 *
 * @property baseColor 环的基色（线性）；实际颜色再乘反照率与径向噪声
 * @property seed 径向噪声种子（显式）
 */
data class SolarRingSpec(
    val bands: List<SolarRingBand>,
    val baseColor: LinearColor,
    val seed: Long,
) {
    init {
        require(bands.isNotEmpty()) { "环系至少需要一条环带" }
    }

    /** 整条环系的内缘（km）。 */
    val innerRadiusKm: Double get() = bands.minOf { it.innerRadiusKm }

    /** 整条环系的外缘（km）。 */
    val outerRadiusKm: Double get() = bands.maxOf { it.outerRadiusKm }

    /**
     * 某个半径处的法向光学厚度（含径向噪声）。
     *
     * @param radiusKm 距行星中心的半径（km）
     * @param noise 与 [seed] 绑定的确定性噪声
     * @return τ ≥ 0；落在环带外返回 0
     */
    fun opticalDepthAt(radiusKm: Double, noise: ValueNoise3): Double {
        val band = bands.firstOrNull { radiusKm >= it.innerRadiusKm && radiusKm <= it.outerRadiusKm } ?: return 0.0
        if (band.normalOpticalDepth <= 0.0) return 0.0
        // 径向细纹：0.55–1.45 的乘性扰动，避免环看起来像纯色圆环。
        val ripple = 0.55 + 0.90 * noise.fbm(radiusKm * 0.0016, 0.5, 0.5, octaves = 3)
        // 环缝边缘柔化：距离两端 1.5% 宽度内淡出，防止硬边。
        val width = band.outerRadiusKm - band.innerRadiusKm
        val edgeFade = min(
            (radiusKm - band.innerRadiusKm) / max(1e-9, width * 0.015),
            (band.outerRadiusKm - radiusKm) / max(1e-9, width * 0.015),
        ).coerceIn(0.0, 1.0)
        return band.normalOpticalDepth * ripple * edgeFade
    }

    /**
     * 视线穿过时的不透明度。
     *
     * @param radiusKm 交点距行星中心的半径（km）
     * @param cosineView 视线方向与环面法线夹角的余弦绝对值（0 = 完全掠射）
     * @param noise 确定性噪声
     * @return 不透明度 α（0–1）
     */
    fun opacityAt(radiusKm: Double, cosineView: Double, noise: ValueNoise3): Double {
        val opticalDepth = opticalDepthAt(radiusKm, noise)
        if (opticalDepth <= 0.0) return 0.0
        // 掠射时避免除以 0；0.12 对应约 83° 的入射角。
        val slant = opticalDepth / max(0.12, cosineView)
        return (1.0 - exp(-slant)).coerceIn(0.0, 0.995)
    }

    /**
     * 某个半径处的粒子反照率（未乘基色）。
     *
     * @param radiusKm 距行星中心的半径（km）
     * @return 0–1；环带外返回 0
     */
    fun albedoAt(radiusKm: Double): Double =
        bands.firstOrNull { radiusKm >= it.innerRadiusKm && radiusKm <= it.outerRadiusKm }?.albedo ?: 0.0
}
