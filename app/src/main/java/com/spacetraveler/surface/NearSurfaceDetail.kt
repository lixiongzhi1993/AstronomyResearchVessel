package com.spacetraveler.surface

import com.spacetraveler.math.vendor.FastNoiseLite
import com.spacetraveler.planet.BodyScale
import kotlin.math.ln

/**
 * 近景地表细节（**颜色调制**，不动高度场）。
 *
 * ## 算法来源（不可改成自研替代品）
 *
 * - 噪声核：[Auburn/FastNoiseLite](https://github.com/Auburn/FastNoiseLite) **MIT**
 *   （`math/vendor/FastNoiseLite.java`，保留原版权声明）
 * - 组合方式：OpenSimplex2 + **DomainWarp** + **Ridged** 分形 —— ADR-0002 §4
 *   「地表噪声底」指定的同一条开源路径；Musgrave ridged multifractal 的公开方法描述
 *   （*Texturing & Modeling*）只决定"用 ridged"，实现必须走 FastNoiseLite。
 *
 * ## 为什么只改颜色
 *
 * 高度参与碰撞与地平线。把高频细节写进 `heightM` 会破坏 `|h| ≤ amp` 上界。
 * 这里输出的是 albedo 乘数 ∈ [[ALBEDO_MIN], [ALBEDO_MAX]]。
 *
 * ## 带限
 *
 * 纹素地距大于 [FULL_DETAIL_TEXEL_M] 时按对数淡出到 1.0，避免远距离闪斑
 * （Nyquist；与噪声来源无关）。
 *
 * @param seed 天体种子（与 `BodyScale.seed` 同源）
 */
class NearSurfaceDetail(seed: Long) {

    /** FastNoiseLite 实例：域扭曲用（OpenSimplex2 DomainWarp）。 */
    private val warpNoise =
        FastNoiseLite(seed.toInt()).apply {
            SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2)
            SetDomainWarpType(FastNoiseLite.DomainWarpType.OpenSimplex2)
            SetDomainWarpAmp(DOMAIN_WARP_AMP)
            SetFrequency(1.0f)
            SetFractalType(FastNoiseLite.FractalType.DomainWarpIndependent)
            SetFractalOctaves(DOMAIN_WARP_OCTAVES)
            SetFractalLacunarity(2.0f)
            SetFractalGain(0.5f)
        }

    /** FastNoiseLite 实例：ridged 分形（采样扭曲后的坐标）。 */
    private val ridgedNoise =
        FastNoiseLite((seed xor RIDGED_SEED_XOR).toInt()).apply {
            SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2)
            SetFractalType(FastNoiseLite.FractalType.Ridged)
            SetFractalOctaves(RIDGED_OCTAVES)
            SetFractalLacunarity(2.0f)
            SetFractalGain(0.5f)
            SetFrequency(1.0f)
        }

    /** 域扭曲复用的坐标容器（避免每纹素分配）。 */
    private val warpCoord = FastNoiseLite.Vector3(0f, 0f, 0f)

    /**
     * 近景 albedo 乘数。
     *
     * @param directionX 天体坐标单位方向 X
     * @param directionY 同上 Y
     * @param directionZ 同上 Z
     * @param radiusM 天体半径（米）；用来把"米级特征"换成球面上的频率
     * @param texelGroundM 该纹素覆盖的地表米数；越大细节越淡
     * @return 乘数，远距离趋近 1
     */
    fun albedoMultiplier(
        directionX: Double,
        directionY: Double,
        directionZ: Double,
        radiusM: Double,
        texelGroundM: Double,
    ): Float {
        if (!(radiusM > 0.0) || !texelGroundM.isFinite() || texelGroundM <= 0.0) return 1f
        val fade = detailFade(texelGroundM)
        if (fade <= 0f) return 1f
        // 球面方向 × (R / 特征米) → 噪声空间坐标；特征宽度见 BASE_FEATURE_M
        val scale = (radiusM / BASE_FEATURE_M).coerceIn(MIN_SCALE, MAX_SCALE).toFloat()
        warpCoord.x = (directionX * scale).toFloat()
        warpCoord.y = (directionY * scale).toFloat()
        warpCoord.z = (directionZ * scale).toFloat()
        warpNoise.DomainWarp(warpCoord)
        // Ridged ∈ [-1,1]（库约定）；映射到 albedo 乘数
        val ridged = ridgedNoise.GetNoise(warpCoord.x, warpCoord.y, warpCoord.z)
        val shaped = 0.5f + 0.5f * ridged
        val multiplier = ALBEDO_MIN + (ALBEDO_MAX - ALBEDO_MIN) * shaped
        return 1f + (multiplier - 1f) * fade
    }

    /**
     * 细节可见权重：纹素地距 ≤ [FULL_DETAIL_TEXEL_M] 时为 1；
     * ≥ [FADE_OUT_TEXEL_M] 时为 0；中间对数插值。
     */
    private fun detailFade(texelGroundM: Double): Float {
        if (texelGroundM <= FULL_DETAIL_TEXEL_M) return 1f
        if (texelGroundM >= FADE_OUT_TEXEL_M) return 0f
        val t =
            (ln(texelGroundM / FULL_DETAIL_TEXEL_M) /
                ln(FADE_OUT_TEXEL_M / FULL_DETAIL_TEXEL_M))
                .coerceIn(0.0, 1.0)
        return (1.0 - t).toFloat()
    }

    private companion object {
        /**
         * 与高度场种子错开，避免同相位重影。
         * 取黄金比例常数的有符号形式（Kotlin 字面量不能写超过 Long.MAX 的无符号 hex）。
         */
        const val RIDGED_SEED_XOR = -0x61C8864680B583EBL

        /**
         * 基础特征宽度（米）。
         *
         * 取 80 m：贴地 5 m、窗跨约 1–2 km 时，一扇窗能放下十几条脊线；
         * FastNoiseLite 示例地形常用"世界单位"级特征，换到行星表面就是这个量级。
         */
        const val BASE_FEATURE_M = 80.0

        /** 域扭曲幅度（FastNoiseLite 的 DomainWarpAmp，噪声空间单位）。 */
        const val DOMAIN_WARP_AMP = 40f

        /** 域扭曲分形层数。 */
        const val DOMAIN_WARP_OCTAVES = 3

        /** Ridged 分形层数：5 层在 80 m 基频下最细约 2.5 m。 */
        const val RIDGED_OCTAVES = 5

        /** 全细节：纹素地距不超过这个值时不淡出。 */
        const val FULL_DETAIL_TEXEL_M = 8.0

        /** 完全淡出：超过它只看生物群系色（约等于旧高度场最细特征的量级）。 */
        const val FADE_OUT_TEXEL_M = 400.0

        /** albedo 乘数下限：深色岩缝。 */
        const val ALBEDO_MIN = 0.45f

        /** albedo 乘数上限：高光脊线。 */
        const val ALBEDO_MAX = 1.25f

        const val MIN_SCALE = 1.0
        const val MAX_SCALE = 1e5
    }
}
