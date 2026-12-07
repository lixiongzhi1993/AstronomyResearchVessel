// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/ring/RingParticles.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.ring

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.smoothstep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 一颗颗粒在屏幕上有几种画法。
 *
 * 这是本功能"远处忽略细节"的唯一判据：**按它在当前像素上的投影半径**分档，
 * 而不是按"相机离行星多远"分档。所以同一帧里近处的能是陨石模型、稍远的是一粒光点、
 * 更远的已经并进雾里 —— 正好是用户要的三层。
 */
enum class ParticleLod {
    /** 投影半径 < [GLINT_MIN_PIXELS]：看不见独立个体，只贡献雾的亮度。 */
    HAZE,

    /** 亚像素到几个像素：一个亮点（覆盖率按面积算）。 */
    GLINT,

    /** 投影半径 ≥ [ROCK_MIN_PIXELS]：画成有轮廓、有明暗的陨石。 */
    ROCK,
    ;

    companion object {
        /** 低于这个投影半径（像素）就并入雾。 */
        const val GLINT_MIN_PIXELS = 0.10

        /** 高于这个投影半径（像素）才值得做陨石模型。 */
        const val ROCK_MIN_PIXELS = 1.20

        /**
         * 按投影半径分档。
         *
         * @param screenRadiusPixels 颗粒半径在该像素上张开多少像素
         */
        fun of(screenRadiusPixels: Double): ParticleLod = when {
            screenRadiusPixels >= ROCK_MIN_PIXELS -> ROCK
            screenRadiusPixels >= GLINT_MIN_PIXELS -> GLINT
            else -> HAZE
        }
    }
}

/**
 * 沿一条光线命中一颗颗粒。
 *
 * @property distance 沿光线的距离（行星半径倍数）
 * @property color 已经着色的颜色（线性光）
 * @property coverage 这一颗在像素上的覆盖率（0–1）
 */
internal data class ParticleHit(val distance: Double, val color: LinearColor, val coverage: Double)

/**
 * 陨石场：把环带里的石头放在**确定性哈希格**里，光线沿 DDA 走过这些格子。
 *
 * ## 为什么用格子而不是预生成列表
 *
 * - 环的体积太大（外缘 2.4 倍半径、厚度 0.01），按密度撒点会需要几十万到几百万个对象；
 * - 格子可以**按需生成**：光线走到哪一格，就用 `(格子下标, 环带 seed)` 哈希出那一格的石头，
 *   不占内存，也不需要按视距重新加载；
 * - 同一颗石头在不同像素、不同帧、不同相机下都落在同一个世界位置，所以它不会"跳"。
 *
 * ## 确定性
 *
 * 全部数值来自整数哈希（SplitMix64 的终混函数），不用 `Random`、不用 `hashCode()`。
 * 光线按行并行，每个像素只写自己，结果与线程数无关。
 */
internal class RingParticleField(private val sampler: RingSampler) {

    /** 一条光线最多走多少个格子。用完就停在远处——反正那里的颗粒也已经缩到亚像素。 */
    private val maxCells = 640

    /** 一条光线最多收集多少个可分辨命中（防止掠射时列表过长）。 */
    private val maxHits = 96

    /** 一条光线里"并进雾"的颗粒总量（加性亮度 + 额外消光）。 */
    internal class HazeContribution {
        var color: LinearColor = LinearColor.BLACK
        var opticalDepth: Double = 0.0

        /** 其中有多少颗是亚像素亮点（只用于指标）。 */
        var glints: Long = 0L
    }

    /**
     * 收集这条光线上的颗粒。
     *
     * @param bandIndex 环带下标
     * @param origin 相机位置（行星半径倍数）
     * @param direction 光线方向（单位向量）
     * @param tStart 进入环带的距离
     * @param tEnd 离开环带的距离
     * @param pixelAngle 一个像素的张角（弧度）；用来把物理半径换成投影半径
     * @param sunDirection 指向太阳的单位向量
     * @param hits 输出：可分辨的命中（按距离升序）
     * @param haze 输出：并进雾的亚像素颗粒
     */
    fun collect(
        bandIndex: Int,
        origin: DoubleVec3,
        direction: DoubleVec3,
        tStart: Double,
        tEnd: Double,
        pixelAngle: Double,
        sunDirection: DoubleVec3,
        hits: MutableList<ParticleHit>,
        haze: HazeContribution,
    ) {
        val band = sampler.system.bands[bandIndex]
        if (band.asteroidDensity <= 0.0 || tEnd <= tStart) return
        val cell = band.asteroidCell
        val baseCount = floor(band.asteroidDensity).toInt()
        val fractional = band.asteroidDensity - baseCount

        val cellX = floor((origin.x + direction.x * tStart) / cell).toInt()
        val cellY = floor((origin.y + direction.y * tStart) / cell).toInt()
        val cellZ = floor((origin.z + direction.z * tStart) / cell).toInt()

        val stepX = if (direction.x > 0.0) 1 else -1
        val stepY = if (direction.y > 0.0) 1 else -1
        val stepZ = if (direction.z > 0.0) 1 else -1

        val deltaX = if (abs(direction.x) > 1e-12) cell / abs(direction.x) else Double.POSITIVE_INFINITY
        val deltaY = if (abs(direction.y) > 1e-12) cell / abs(direction.y) else Double.POSITIVE_INFINITY
        val deltaZ = if (abs(direction.z) > 1e-12) cell / abs(direction.z) else Double.POSITIVE_INFINITY

        var maxX = boundaryDistance(origin.x, direction.x, cellX, cell, stepX)
        var maxY = boundaryDistance(origin.y, direction.y, cellY, cell, stepY)
        var maxZ = boundaryDistance(origin.z, direction.z, cellZ, cell, stepZ)

        var ix = cellX
        var iy = cellY
        var iz = cellZ
        var steps = 0
        while (steps < maxCells) {
            steps++
            collectCell(
                band = band,
                seed = band.seed,
                ix = ix,
                iy = iy,
                iz = iz,
                cell = cell,
                baseCount = baseCount,
                fractional = fractional,
                origin = origin,
                direction = direction,
                tStart = tStart,
                tEnd = tEnd,
                pixelAngle = pixelAngle,
                sunDirection = sunDirection,
                hits = hits,
                haze = haze,
            )
            val next = min(maxX, min(maxY, maxZ))
            if (next > tEnd) break
            if (maxX <= maxY && maxX <= maxZ) {
                ix += stepX
                maxX += deltaX
            } else if (maxY <= maxZ) {
                iy += stepY
                maxY += deltaY
            } else {
                iz += stepZ
                maxZ += deltaZ
            }
        }
        hits.sortBy { it.distance }
    }

    /**
     * 光线沿某个轴到下一格边界的距离。
     *
     * `direction` 为 0 时返回正无穷：这一轴永远不换格。
     */
    private fun boundaryDistance(origin: Double, direction: Double, cellIndex: Int, cell: Double, step: Int): Double {
        if (direction > 1e-12) return ((cellIndex + 1) * cell - origin) / direction
        if (direction < -1e-12) return (cellIndex * cell - origin) / direction
        return Double.POSITIVE_INFINITY
    }

    /** 处理一格：把这一格里的候选石头逐颗与光线求交。 */
    private fun collectCell(
        band: RingBand,
        seed: Long,
        ix: Int,
        iy: Int,
        iz: Int,
        cell: Double,
        baseCount: Int,
        fractional: Double,
        origin: DoubleVec3,
        direction: DoubleVec3,
        tStart: Double,
        tEnd: Double,
        pixelAngle: Double,
        sunDirection: DoubleVec3,
        hits: MutableList<ParticleHit>,
        haze: HazeContribution,
    ) {
        val center = DoubleVec3((ix + 0.5) * cell, (iy + 0.5) * cell, (iz + 0.5) * cell)
        // 每格最多 4 颗，额外密度只在预置里用到很小的值。
        var count = baseCount
        if (hashUnit(seed, ix, iy, iz, 0L) < fractional) count++
        if (count <= 0) return
        for (candidate in 0 until min(count, 4)) {
            val salt = 1L + candidate * 7L
            val u1 = hashUnit(seed, ix, iy, iz, salt)
            val u2 = hashUnit(seed, ix, iy, iz, salt + 1L)
            val u3 = hashUnit(seed, ix, iy, iz, salt + 2L)
            val u4 = hashUnit(seed, ix, iy, iz, salt + 3L)
            val u5 = hashUnit(seed, ix, iy, iz, salt + 4L)
            val u6 = hashUnit(seed, ix, iy, iz, salt + 5L)
            val position = DoubleVec3(
                center.x + (u1 - 0.5) * cell * 0.86,
                center.y + (u2 - 0.5) * cell * 0.86,
                center.z + (u3 - 0.5) * cell * 0.86,
            )
            if (!sampler.containsHard(band, position)) continue
            // 半径分布：多数偏小，少数是大块（看起来才不像一堆一样大的豆子）。
            val radius = band.asteroidRadius * (0.45 + 1.85 * u4 * u4)
            val toCenter = position - origin
            val along = toCenter.dot(direction)
            if (along < tStart - radius || along > tEnd + radius) continue
            val perpendicular = toCenter - direction * along
            val impact = perpendicular.length()
            val screenRadius = radius / max(along, 1e-6) / pixelAngle
            val lod = ParticleLod.of(screenRadius)
            if (lod == ParticleLod.HAZE) {
                // 亚像素：并进雾。面积占比 = πr² / 像素面积；像素面积按距离折算成半径²。
                val coverage = min(1.0, PI * screenRadius * screenRadius)
                val light = sampler.sunLight(position, sunDirection)
                val tone = rockTone(band, u5) * (0.16 + 0.95 * light)
                haze.color += tone * coverage
                haze.opticalDepth += coverage * 0.35
                continue
            }
            if (impact > radius * 1.35) continue
            if (lod == ParticleLod.GLINT) {
                val coverage = min(1.0, PI * screenRadius * screenRadius)
                val light = sampler.sunLight(position, sunDirection)
                val tone = rockTone(band, u5) * (0.10 + 1.05 * light)
                haze.color += tone * coverage
                haze.glints++
                continue
            }
            if (hits.size >= maxHits) continue
            val hit = shadeRock(band, position, radius, perpendicular, impact, along, pixelAngle, sunDirection, u5, u6)
            if (hit != null) hits.add(hit)
        }
    }

    /** 石头的基色：以环带颜色为底，往灰里压一点，再按颗粒随机明暗。 */
    private fun rockTone(band: RingBand, random: Double): LinearColor {
        val grey = LinearColor.fromSrgb255(150, 144, 136)
        val base = band.color.mix(grey, 0.55)
        return base * (0.55 + 0.70 * random)
    }

    /**
     * 给一颗可分辨的陨石着色。
     *
     * 轮廓用噪声在球面上扰一圈（不规则的石头），法线由撞击点方向给出，
     * 明暗是标准 Lambert + 一点环境光。像素级的覆盖率用撞击距离做软边，
     * 避免边缘像剪贴画。
     *
     * @param perpendicular 从石头中心指向光线上最近点的向量
     * @param impact 最近距离（`perpendicular.length()`）
     * @param distance 沿光线的距离
     */
    private fun shadeRock(
        band: RingBand,
        center: DoubleVec3,
        radius: Double,
        perpendicular: DoubleVec3,
        impact: Double,
        distance: Double,
        pixelAngle: Double,
        sunDirection: DoubleVec3,
        toneRandom: Double,
        shapeRandom: Double,
    ): ParticleHit? {
        val normal = if (impact > 1e-8) perpendicular * (-1.0 / impact) else sunDirection * -1.0
        // 轮廓扰动：同一颗石头在不同视线下轮廓稳定（噪声按世界法线取），不会随像素抖。
        val bump = sampler.shapeNoise.value(normal.x * 3.3 + 5.1, normal.y * 3.3, normal.z * 3.3)
        val silhouette = radius * (0.80 + 0.36 * bump + 0.12 * (shapeRandom - 0.5))
        // 像素覆盖：软边宽度约等于一个像素在该距离上的尺度。
        val pixelSize = max(distance, 1e-4) * pixelAngle
        val edge = max(pixelSize * 0.55, radius * 0.08)
        val coverage = 1.0 - smoothstep(silhouette - edge, silhouette + edge, impact)
        if (coverage <= 0.01) return null
        // 微起伏法线：一点点噪声梯度，让石头表面不是完美球面。
        val tangentA = if (abs(normal.y) < 0.85) normal.cross(DoubleVec3(0.0, 1.0, 0.0)).normalized() else normal.cross(DoubleVec3(1.0, 0.0, 0.0)).normalized()
        val tangentB = normal.cross(tangentA).normalized()
        val slopeA = sampler.shapeNoise.value(normal.x * 7.0 + 19.0, normal.y * 7.0, normal.z * 7.0) - 0.5
        val slopeB = sampler.shapeNoise.value(normal.x * 7.0, normal.y * 7.0 + 31.0, normal.z * 7.0) - 0.5
        val shadedNormal = (normal + tangentA * (slopeA * 0.7) + tangentB * (slopeB * 0.7)).normalized()
        val ndl = max(0.0, shadedNormal.dot(sunDirection))
        val light = sampler.sunLight(center, sunDirection)
        val terminator = smoothstep(-0.05, 0.25, shadedNormal.dot(sunDirection))
        val tone = rockTone(band, toneRandom)
        val ambient = LinearColor(0.030, 0.034, 0.042)
        // 边缘高光：撞击点越贴近轮廓，视线越"擦过"这颗石头的边。
        // 用一个幂次把边缘收窄成一条亮边 —— 一像素大小的颗粒全靠它才不至于糊成圆点。
        val mu = (impact / max(silhouette, 1e-9)).coerceIn(0.0, 1.0)
        val rim = (1.0 - mu).pow(3.0) * (0.25 + 0.75 * max(0.0, shadedNormal.dot(sunDirection)))
        val color = tone * (0.10 + 1.25 * ndl * light) + ambient + tone * (rim * 0.85 * light)
        return ParticleHit(distance = distance, color = color * (0.55 + 0.45 * terminator), coverage = coverage)
    }
}

/**
 * 格子哈希 → `[0, 1)`。
 *
 * 用 SplitMix64 的终混函数（比线性同余分布好，且跨平台稳定）。坐标乘上互不相关的
 * 奇常数，避免整数格点落在同一超平面上。
 */
internal fun hashUnit(seed: Long, ix: Int, iy: Int, iz: Int, salt: Long): Double {
    var z = seed
    z = z xor (ix.toLong() * -0x61c8864680b583ebL)
    z = z xor (iy.toLong() * 0x9E3779B97F4A7C15uL.toLong())
    z = z xor (iz.toLong() * 0xC2B2AE3D27D4EB4FuL.toLong())
    z = z xor (salt * -0x40a7b892e31b1a47L)
    z += -0x61c8864680b583ebL
    z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
    z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
    z = z xor (z ushr 31)
    return (z ushr 11) * (1.0 / 9007199254740992.0)
}
