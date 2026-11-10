package com.spacetraveler.math

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 标量重载与向量重载**必须逐位相同**的事实锁。
 *
 * ## 为什么需要它
 *
 * T2 光栅化的热循环为了不建临时对象，走的是 `SeededNoise` 与 `TerrainHeightField` 的
 * 标量重载（`x, y, z` 三个 `Double`）。向量重载留给 T1 / 网格 / 单测。
 * 两条路径一旦出现一点点差异，换带的那一帧整片地表就会跳色 —— 而这种差异
 * **不会抛异常**，只会被看成"贴图质量下降"。
 *
 * 判据用 `assertEquals(..., 0.0)`：要求**完全相等**，不是近似。
 * 数学上两者算的是同一个表达式，没有理由容许误差。
 */
class SeededNoiseScalarTest {

    /** 采样点：避开整格点（那里插值权重为 0，差异会被掩盖），覆盖正负与三个数量级。 */
    private val samples =
        listOf(
            DoubleVec3(0.31, -0.72, 0.62).normalized(),
            DoubleVec3(-0.11, 0.05, 0.99).normalized(),
            DoubleVec3(0.577, 0.577, 0.577),
            DoubleVec3(-0.9, 0.1, -0.42).normalized(),
            DoubleVec3(0.0, 1.0, 0.0),
        )

    /** 普通 fBm：标量与向量逐位相同。 */
    @Test
    fun `fbm 标量与向量逐位相同`() {
        for (direction in samples) {
            for (octaves in 1..5) {
                assertEquals(
                    "fbm($direction, octaves=$octaves)",
                    SeededNoise.fbm(7_301L, direction, 318.0, octaves),
                    SeededNoise.fbm(7_301L, direction.x, direction.y, direction.z, 318.0, octaves),
                    0.0,
                )
            }
        }
    }

    /** 脊状噪声：同上。 */
    @Test
    fun `ridged 标量与向量逐位相同`() {
        for (direction in samples) {
            for (octaves in 1..4) {
                assertEquals(
                    "ridged($direction, octaves=$octaves)",
                    SeededNoise.ridged(991L, direction, 636.0, octaves),
                    SeededNoise.ridged(991L, direction.x, direction.y, direction.z, 636.0, octaves),
                    0.0,
                )
            }
        }
    }

    /**
     * 带限 fBm：**闭式权重版**（热循环）与**lambda 权重版**（文档 / 单测）逐位相同。
     *
     * lambda 版是原实现，闭式版是它的特化（`特征宽度 / 2^k / 纹素地距`）。
     * 两个调用点（地表微观纹理 2 km、气巨云层 3,000 km）都用这条闭式。
     */
    @Test
    fun `带限 fbm 闭式权重与 lambda 权重逐位相同`() {
        val featureWidths = listOf(2_000.0, 3_000_000.0)
        val texels = listOf(0.5, 1.7, 12.5, 125.0, 1_940.3, 833_344.1)
        for (direction in samples) {
            for (featureWidth in featureWidths) {
                for (texelGroundM in texels) {
                    val lambdaVersion =
                        SeededNoise.bandLimitedFbm(
                            seed = 4_242L,
                            direction = direction,
                            frequency = 3.0,
                            octaves = 12,
                        ) { octave -> featureWidth / (1 shl octave) / texelGroundM }
                    val closedForm =
                        SeededNoise.bandLimitedFbm(
                            seed = 4_242L,
                            x = direction.x,
                            y = direction.y,
                            z = direction.z,
                            frequency = 3.0,
                            octaves = 12,
                            baseFeatureMeters = featureWidth,
                            texelGroundM = texelGroundM,
                        )
                    assertEquals(
                        "feature=${featureWidth}m texel=${texelGroundM}m $direction",
                        lambdaVersion,
                        closedForm,
                        0.0,
                    )
                }
            }
        }
    }

    /** 没有任何层可分辨时必须返回 0（不是 NaN、不是常数偏移）。 */
    @Test
    fun `所有层都不可分辨时返回零`() {
        val tinyTexels = SeededNoise.bandLimitedFbm(
            seed = 1L,
            x = 0.3,
            y = 0.5,
            z = 0.8,
            frequency = 1.0,
            octaves = 12,
            baseFeatureMeters = 1_000.0,
            // 特征 1,000 m、纹素 2,000 m ⇒ 每一层都低于 Nyquist
            texelGroundM = 2_000.0,
        )
        assertEquals("全部不可分辨时应为 0", 0.0, tinyTexels, 0.0)
    }
}
