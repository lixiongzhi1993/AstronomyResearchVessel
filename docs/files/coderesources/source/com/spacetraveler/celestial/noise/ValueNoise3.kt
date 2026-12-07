// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/noise/ValueNoise3.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.noise

import com.spacetraveler.math.DoubleVec3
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
 *
 * @param seed 噪声种子。日珥按这个种子缓存环的位置，同一种子不必每个像素重算
 */
class ValueNoise3(internal val seed: Long) {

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
     * 单个整数格的哈希值（`[0, 1)`）。
     *
     * 与 [value] 用的是同一支哈希，所以同一 `seed` 下与 GLSL 的 `psHash3` **逐位一致**。
     * 给"不需要插值"的用途使用（例：气巨贴身云团的逐格抖动 —— 云心位置要一格一个值，
     * 用 [value] 会把相邻格插成一片，云团就全糊在一起）。
     *
     * @param ix 格坐标 X（Int 环绕，与 GLSL `ivec3` 同语义）
     * @param iy 格坐标 Y
     * @param iz 格坐标 Z
     * @return `[0, 1)` 的确定性随机值
     */
    fun cellUnitHash(ix: Int, iy: Int, iz: Int): Double = hash(ix, iy, iz)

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
     * @param octaves 位移场自身的层数。默认 3（子项目里地形用的值）；
     *   云域必须传 2 才能与 `planetSurface*.glsl` 的 `PS_CLOUD_WARP_OCTAVES` 同层数，
     *   否则 CPU 与 GPU 的云旋涡细一档对不上（见 `CloudField`）。
     */
    fun warp(point: DoubleVec3, strength: Double, scale: Double = 1.0, octaves: Int = 3): DoubleVec3 {
        val warped = DoubleArray(3)
        warpInto(point.x, point.y, point.z, strength, scale, warped, octaves)
        return DoubleVec3(warped[0], warped[1], warped[2])
    }

    /**
     * [warp] 的**零分配版本**：结果写进调用方提供的三元素数组。
     *
     * 数学与 [warp] 逐字一致（同一个顺序、同一组偏移常量），只是不新建向量 ——
     * 光栅热循环每纹素调用一次，见 `MutableLinearColor` 的分配实测。
     *
     * @param x 原始采样点 X（噪声坐标）
     * @param y 原始采样点 Y
     * @param z 原始采样点 Z
     * @param strength 位移强度（以噪声坐标为单位，常用 0.5–2.0）
     * @param scale 位移噪声的频率（越小越"大团"）
     * @param out 写入目标，长度至少 3；`[0]` X、`[1]` Y、`[2]` Z
     * @param octaves 位移场自身的层数（默认 3；云域传 2，含义见 [warp]）
     */
    fun warpInto(
        x: Double,
        y: Double,
        z: Double,
        strength: Double,
        scale: Double,
        out: DoubleArray,
        octaves: Int = 3,
    ) {
        require(out.size >= 3) { "warpInto 的输出数组至少 3 个元素，收到 ${out.size}" }
        val dx = fbm(x * scale + 11.3, y * scale, z * scale, octaves = octaves) - 0.5
        val dy = fbm(x * scale, y * scale + 27.1, z * scale, octaves = octaves) - 0.5
        val dz = fbm(x * scale, y * scale, z * scale + 41.9, octaves = octaves) - 0.5
        val displacement = strength * 2.0
        out[0] = x + dx * displacement
        out[1] = y + dy * displacement
        out[2] = z + dz * displacement
    }

    /**
     * 单格哈希 `[0, 1)` —— 与 [value] 用的是同一条混洗链，但**不做插值**。
     *
     * 用途：需要"每格一份独立伪随机量"的地方（云团点云给每格取中心偏移与半径）。
     * 走 [value] 会把 8 个相邻格插值成一片平滑值，云团就没有边界，点云会糊成一团。
     *
     * 与 GLSL `psHash3`（`planetSurface.glsl`）逐位一致：那个函数是按本文件的 [hash]
     * 逐行移植的，所以两边取同一格号得到同一个数。
     */
    fun cellHash(ix: Int, iy: Int, iz: Int): Double = hash(ix, iy, iz)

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
