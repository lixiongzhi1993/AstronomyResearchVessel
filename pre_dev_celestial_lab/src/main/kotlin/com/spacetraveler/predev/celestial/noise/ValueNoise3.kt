package com.spacetraveler.predev.celestial.noise

import com.spacetraveler.predev.celestial.math.Vec3
import kotlin.math.abs
import kotlin.math.floor

/**
 * 确定性三维值噪声 + fBm / 脊状噪声 / 域扭曲。
 *
 * ## 为什么是"值噪声"而不是 Perlin
 *
 * 值噪声实现短、可读、无梯度表，配合**域扭曲 + 脊状叠加**已经足够做行星地貌；
 * 预研阶段的可读性和可复现性比"梯度更平滑"更重要。要换成 Perlin / Simplex 时，
 * 只需要替换 [value] 一个函数，其它调用方不动。
 *
 * ## 确定性
 *
 * 同一 `seed` + 同一坐标 → 同一结果，与 JVM 版本、CPU、并发无关：
 * 全部基于整数哈希 + 双精度算术，不用 `Random`、不用 `hashCode()`。
 */
class ValueNoise3(private val seed: Long) {

    /**
     * 三维值噪声。
     *
     * @return `[0, 1]`，在晶格点之间用 smootherstep 插值。
     */
    fun value(x: Double, y: Double, z: Double): Double {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val z0 = floor(z).toInt()
        val fx = smooth(x - x0)
        val fy = smooth(y - y0)
        val fz = smooth(z - z0)

        val c000 = hash(x0, y0, z0)
        val c100 = hash(x0 + 1, y0, z0)
        val c010 = hash(x0, y0 + 1, z0)
        val c110 = hash(x0 + 1, y0 + 1, z0)
        val c001 = hash(x0, y0, z0 + 1)
        val c101 = hash(x0 + 1, y0, z0 + 1)
        val c011 = hash(x0, y0 + 1, z0 + 1)
        val c111 = hash(x0 + 1, y0 + 1, z0 + 1)

        val x00 = lerp(c000, c100, fx)
        val x10 = lerp(c010, c110, fx)
        val x01 = lerp(c001, c101, fx)
        val x11 = lerp(c011, c111, fx)
        val y0Interpolated = lerp(x00, x10, fy)
        val y1Interpolated = lerp(x01, x11, fy)
        return lerp(y0Interpolated, y1Interpolated, fz)
    }

    /**
     * 分形叠加（fBm）。
     *
     * @param octaves 叠加层数；**预研不设上限**（美术优先），但每层多一次噪声采样。
     * @param lacunarity 每层频率倍数（常用 2.0）。
     * @param gain 每层振幅衰减（常用 0.5）。
     * @return 归一化后的 `[0, 1]`。
     */
    fun fbm(
        x: Double,
        y: Double,
        z: Double,
        octaves: Int = 5,
        lacunarity: Double = 2.0,
        gain: Double = 0.5,
    ): Double {
        var amplitude = 1.0
        var frequency = 1.0
        var sum = 0.0
        var normalization = 0.0
        repeat(octaves) { octave ->
            // 每层偏移一点，避免所有八度在原点附近出现同一结构。
            val offset = octave * 17.13
            sum += amplitude * value(
                x * frequency + offset,
                y * frequency + offset,
                z * frequency + offset,
            )
            normalization += amplitude
            amplitude *= gain
            frequency *= lacunarity
        }
        return if (normalization <= 0.0) 0.0 else sum / normalization
    }

    /**
     * 脊状噪声：把值噪声折成"山脊"，用于山脉。
     *
     * @return `[0, 1]`，峰值出现在噪声的 0.5 等值面附近。
     */
    fun ridged(
        x: Double,
        y: Double,
        z: Double,
        octaves: Int = 5,
        lacunarity: Double = 2.0,
        gain: Double = 0.5,
    ): Double {
        var amplitude = 1.0
        var frequency = 1.0
        var sum = 0.0
        var normalization = 0.0
        repeat(octaves) { octave ->
            val offset = octave * 31.7
            val raw = value(x * frequency + offset, y * frequency + offset, z * frequency + offset)
            val ridge = 1.0 - abs(2.0 * raw - 1.0)
            sum += amplitude * ridge * ridge
            normalization += amplitude
            amplitude *= gain
            frequency *= lacunarity
        }
        return if (normalization <= 0.0) 0.0 else sum / normalization
    }

    /**
     * 域扭曲：用另一层噪声推动采样坐标，得到"被揉过"的形态（大陆、云带都需要）。
     *
     * @param point 原始采样点。
     * @param strength 位移强度（以噪声坐标为单位，常用 0.5–2.0）。
     * @param scale 位移噪声的频率（越小越"大团"）。
     */
    fun warp(point: Vec3, strength: Double, scale: Double = 1.0): Vec3 {
        val dx = fbm(point.x * scale + 11.3, point.y * scale, point.z * scale, octaves = 3) - 0.5
        val dy = fbm(point.x * scale, point.y * scale + 27.1, point.z * scale, octaves = 3) - 0.5
        val dz = fbm(point.x * scale, point.y * scale, point.z * scale + 41.9, octaves = 3) - 0.5
        return point + Vec3(dx, dy, dz) * (strength * 2.0)
    }

    /** smootherstep：比 smoothstep 的一阶导更平，减少网格感。 */
    private fun smooth(t: Double): Double = t * t * t * (t * (t * 6.0 - 15.0) + 10.0)

    private fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    /**
     * 整数哈希 → `[0, 1)`。
     *
     * 全部用 64 位乘法溢出混洗（乘法在 Kotlin 里自然是 2^64 环绕），不依赖平台随机源。
     */
    private fun hash(ix: Int, iy: Int, iz: Int): Double {
        var h = seed * 0x27D4EB2FL
        h = h xor (ix * 0x9E3779B1L)
        h = h xor (iy * 0x85EBCA77L)
        h = h xor (iz * 0xC2B2AE3DL)
        h = (h xor (h ushr 33)) * 0x7FEB352DL
        h = (h xor (h ushr 29)) * 0x846CA68BL
        h = h xor (h ushr 32)
        // 取高 53 位再归一化：Double 的有效尾数就只有 53 位。
        return (h ushr 11).toDouble() / 9007199254740992.0
    }
}
