package com.spacetraveler.landing

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainHeightField
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * **能不能在这里降落**：对船正下方一块 [footprintRadiusM] 的圆做地形评估。
 *
 * ## 判什么（负责人 2026-11-19 第 3 条）
 *
 * | 判据 | 门槛 | 为什么是这个数 |
 * | --- | --- | --- |
 * | 离地高度 | ≤ [MAX_ALTITUDE_M] = 200 m | 需求原文；也是"盘子在舱内还读得清"的距离 |
 * | 整体倾角 | ≤ [MAX_SLOPE_DEGREES] = 30° | 需求原文（"地形网格整体与星球水平面夹角大于 30° 显示红色"）|
 * | 平整度 | 拟合平面残差 ≤ [MAX_ROUGHNESS_M] = 3.0 m | 足迹直径 6.7 m 上的坑包；见下方推导 |
 *
 * ## "整体倾角"就是拟合平面的倾角
 *
 * 需求说的是"地形网格**整体**与星球水平面夹角"。逐点法线各不相同，整体倾角只能是
 * 一块面的倾角 —— 所以对足迹内 N 个采样点做最小二乘平面拟合 `z = a·x + b·y + c`，
 * 平面与当地水平面的夹角 `atan(√(a²+b²))` 就是这个"整体夹角"。
 * 残差（采样点到拟合平面的距离）同时给出**平整度**：一块整体倾 10° 但布满碎石的坡
 * 与一块整体倾 10° 的平滑坡，倾角一样、残差差很多。
 *
 * ## 门槛为什么定得宽（"几乎所有星球上都能容易找到降落点"）
 *
 * 地形高度场的最细**几何**波长是 1.8 m（`TerrainHeightField.FINEST_GEOMETRY_WAVELENGTH_M`，
 * 采样足迹 1.0 m），所以 6.7 m 的足迹天然只会采到"大尺度的坡"，细节抖动很小。
 * 3.0 m 残差 ≈ 足迹半径的 90%：这个量级说明"脚下有巨石 / 断崖"，
 * 而普通坡地、沙丘、丘陵都会通过。真正的难点是**陡坡**（> 30°），由倾角判据拦住。
 *
 * ## 纯函数
 *
 * 只依赖高度场与一个单位方向，不碰 SDK、不读全局状态 —— JVM 单测可以直接喂
 * 一座人为的山坡验证判据（见 `LandingSiteTest`）。
 */
object LandingSite {

    /** 允许请求降落的最大离地高度（米）。 */
    const val MAX_ALTITUDE_M: Double = 200.0

    /** 允许降落的最大整体倾角（度）。 */
    const val MAX_SLOPE_DEGREES: Double = 30.0

    /** 允许降落的最大平整度残差（米，采样点到拟合平面的距离）。 */
    const val MAX_ROUGHNESS_M: Double = 3.0

    /**
     * 参与拟合的环数与每环方位数。
     *
     * 圆盘中心 1 点 + 3 环 × 12 方位 = 37 个采样点：足迹半径 3.33 m 时环间距约 1.1 m、
     * 周向间距在 1.7–1.7 m，已经比最细几何波长（1.8 m）细；再多只会线性增加采样成本
     * （每点一次 15 频带 fBm），拟合结果不会变。
     */
    const val RING_COUNT = 3

    /** 每环方位采样数（见 [RING_COUNT] 的理由）。 */
    const val SECTORS_PER_RING = 12

    /**
     * 着陆条件判定（三态之外还区分"为什么不行"，界面要能说清）。
     */
    enum class Verdict {
        /** 没有解析高度场（气巨 / 冰巨 / 恒星 / 黑洞）：不给降落按钮。 */
        NO_TERRAIN,

        /** 太高：还没进入降落评估范围（> [MAX_ALTITUDE_M]）。 */
        TOO_HIGH,

        /** 太陡：整体倾角超过 [MAX_SLOPE_DEGREES]。 */
        TOO_STEEP,

        /** 太崎岖：平整度残差超过 [MAX_ROUGHNESS_M]。 */
        TOO_ROUGH,

        /** 可以降落。 */
        READY,
    }

    /**
     * 一次评估的读数。
     *
     * @param altitudeM 船正下方离地高度（米，可为负 = 已在地形内部）
     * @param slopeDegrees 足迹整体倾角（度，0 = 完全水平）
     * @param roughnessM 平整度残差（米，采样点到拟合平面的最大距离）
     * @param verdict 判定结果
     */
    data class Reading(
        val altitudeM: Double,
        val slopeDegrees: Double,
        val roughnessM: Double,
        val verdict: Verdict,
    ) {
        /** 降落按钮是否可用。 */
        val canLand: Boolean
            get() = verdict == Verdict.READY
    }

    /**
     * 评估船正下方能否降落。
     *
     * @param field 解析高度场（岩质天体 / 卫星）
     * @param surfaceRadiusM 天体平均球面半径（米，不含起伏）
     * @param shipUpUnit 船所在位置的**单位**方向（天体坐标系，天心为原点）
     * @param altitudeM 船正下方离地高度（米）；超过 [MAX_ALTITUDE_M] 时不再采样
     * @param footprintRadiusM 降落足迹半径（米），见 [LandingFootprint.radiusM]
     * @return 读数；`shipUpUnit` 退化（零向量）时返回 [Verdict.NO_TERRAIN]
     */
    fun assess(
        field: TerrainHeightField,
        surfaceRadiusM: Double,
        shipUpUnit: DoubleVec3,
        altitudeM: Double,
        footprintRadiusM: Double = LandingFootprint.radiusM,
    ): Reading {
        if (shipUpUnit.lengthSquared() < DEGENERATE_EPSILON) {
            return Reading(altitudeM, Double.NaN, Double.NaN, Verdict.NO_TERRAIN)
        }
        if (!altitudeM.isFinite() || altitudeM > MAX_ALTITUDE_M) {
            return Reading(altitudeM, Double.NaN, Double.NaN, Verdict.TOO_HIGH)
        }
        val patch = samplesOf(field, surfaceRadiusM, shipUpUnit, footprintRadiusM)
        return assessPatch(patch, altitudeM)
    }

    /**
     * 对**已经采好**的一块足迹做判定（倾角 + 平整度）。
     *
     * 单独抽出来的理由有两个：
     *
     * - 组合根要把同一份采样同时喂给判定与全息盘（见 `LandingDiskGeometry.build`）。
     *   两处各采一次时，"盘上看着是绿坡"与"判定说太陡"最坏会在 200 ms 后互相矛盾；
     * - 判定可以脱开高度场单测：喂一块人造的倾斜 / 起伏足迹，就能断言门槛本身。
     *
     * @param patch [samplesOf] 的结果（中心点在第 0 个）
     * @param altitudeM 船正下方离地高度（米，只做范围判定）
     * @return 读数；点太少或拟合退化时为 [Verdict.NO_TERRAIN]
     */
    fun assessPatch(patch: Patch, altitudeM: Double): Reading {
        if (!altitudeM.isFinite() || altitudeM > MAX_ALTITUDE_M) {
            return Reading(altitudeM, Double.NaN, Double.NaN, Verdict.TOO_HIGH)
        }
        val fit = fitPlane(patch) ?: return Reading(altitudeM, Double.NaN, Double.NaN, Verdict.NO_TERRAIN)
        val slopeDegrees = Math.toDegrees(atan(sqrt(fit.slopeEast * fit.slopeEast + fit.slopeNorth * fit.slopeNorth)))
        val verdict =
            when {
                slopeDegrees > MAX_SLOPE_DEGREES -> Verdict.TOO_STEEP
                fit.maxResidualM > MAX_ROUGHNESS_M -> Verdict.TOO_ROUGH
                else -> Verdict.READY
            }
        return Reading(altitudeM, slopeDegrees, fit.maxResidualM, verdict)
    }

    /**
     * 足迹内的**采样点**（局部切平面米坐标 + 高度）。
     *
     * 全息盘的地形网格与倾角判定共用这一份采样：两处各采一次的话，
     * "盘子上看着是绿坡"与"判定说太陡"会在同一帧互相矛盾。
     *
     * @param field 高度场
     * @param surfaceRadiusM 天体半径（米）
     * @param upUnit 单位方向（天体坐标系）
     * @param footprintRadiusM 足迹半径（米）
     * @param rings 环数（至少 1）
     * @param sectors 每环方位数（至少 3）
     * @return 采样结果；中心点排在第 0 个
     */
    @Suppress("LongParameterList")
    fun samplesOf(
        field: TerrainHeightField,
        surfaceRadiusM: Double,
        upUnit: DoubleVec3,
        footprintRadiusM: Double,
        rings: Int = RING_COUNT,
        sectors: Int = SECTORS_PER_RING,
    ): Patch {
        val up = upUnit.normalized()
        val frame = TangentFrame.of(up)
        val ringCount = rings.coerceAtLeast(1)
        val sectorCount = sectors.coerceAtLeast(3)
        val points = ArrayList<PatchPoint>(1 + ringCount * sectorCount)
        points.add(PatchPoint(0.0, 0.0, heightAlong(field, surfaceRadiusM, up)))
        for (ring in 1..ringCount) {
            val radius = footprintRadiusM * ring.toDouble() / ringCount.toDouble()
            for (sector in 0 until sectorCount) {
                val azimuth = TWO_PI * sector.toDouble() / sectorCount.toDouble()
                val eastM = cos(azimuth) * radius
                val northM = sin(azimuth) * radius
                points.add(
                    PatchPoint(
                        eastM = eastM,
                        northM = northM,
                        heightM = heightAlong(field, surfaceRadiusM, frame.directionAt(up, eastM, northM, surfaceRadiusM)),
                    ),
                )
            }
        }
        return Patch(
            points = points,
            rings = ringCount,
            sectors = sectorCount,
            footprintRadiusM = footprintRadiusM,
        )
    }

    /**
     * 最小二乘平面拟合的结果。
     *
     * @param slopeEast 平面沿东向的坡度（`∂z/∂x`，无量纲）
     * @param slopeNorth 平面沿北向的坡度（`∂z/∂y`）
     * @param maxResidualM 采样点到拟合平面的最大垂直距离（米）
     */
    data class PlaneFit(
        val slopeEast: Double,
        val slopeNorth: Double,
        val maxResidualM: Double,
    )

    /**
     * 对一块足迹采样做最小二乘平面拟合。
     *
     * 平面 `z = a·x + b·y + c`。采样点按环布置，"环上点"在最小二乘里会有重复权重 ——
     * 这里不按面积加权，因为判据是"整体倾角 + 最大残差"，不是"平均高度"，
     * 环上的点才是玩家真正会踩到的位置。
     *
     * @return 拟合结果；采样点少于 3 个（或三点共线导致正规方程退化）时返回 `null`
     */
    private fun fitPlane(patch: Patch): PlaneFit? {
        val points = patch.points
        if (points.size < 3) return null
        // 正规方程：3×3 对称矩阵 + 右端向量
        var sx = 0.0
        var sy = 0.0
        var sz = 0.0
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        var sxz = 0.0
        var syz = 0.0
        val count = points.size.toDouble()
        for (point in points) {
            sx += point.eastM
            sy += point.northM
            sz += point.heightM
            sxx += point.eastM * point.eastM
            syy += point.northM * point.northM
            sxy += point.eastM * point.northM
            sxz += point.eastM * point.heightM
            syz += point.northM * point.heightM
        }
        val solution = solve3(
            m00 = sxx, m01 = sxy, m02 = sx,
            m10 = sxy, m11 = syy, m12 = sy,
            m20 = sx, m21 = sy, m22 = count,
            r0 = sxz, r1 = syz, r2 = sz,
        ) ?: return null
        val slopeEast = solution[0]
        val slopeNorth = solution[1]
        val intercept = solution[2]
        var maxResidual = 0.0
        for (point in points) {
            val predicted = slopeEast * point.eastM + slopeNorth * point.northM + intercept
            val residual = abs(point.heightM - predicted)
            if (residual > maxResidual) maxResidual = residual
        }
        return PlaneFit(slopeEast = slopeEast, slopeNorth = slopeNorth, maxResidualM = maxResidual)
    }

    /**
     * 3×3 线性方程组（克莱姆法则）。
     *
     * @param m00..m22 系数矩阵（行优先）
     * @param r0..r2 右端向量
     * @return 解 `[x, y, z]`；行列式接近 0（退化）时返回 `null`
     */
    @Suppress("LongParameterList")
    private fun solve3(
        m00: Double, m01: Double, m02: Double,
        m10: Double, m11: Double, m12: Double,
        m20: Double, m21: Double, m22: Double,
        r0: Double, r1: Double, r2: Double,
    ): DoubleArray? {
        val det =
            m00 * (m11 * m22 - m12 * m21) -
                m01 * (m10 * m22 - m12 * m20) +
                m02 * (m10 * m21 - m11 * m20)
        if (abs(det) < DEGENERATE_EPSILON) return null
        val x =
            r0 * (m11 * m22 - m12 * m21) -
                m01 * (r1 * m22 - m12 * r2) +
                m02 * (r1 * m21 - m11 * r2)
        val y =
            m00 * (r1 * m22 - m12 * r2) -
                r0 * (m10 * m22 - m12 * m20) +
                m02 * (m10 * r2 - r1 * m20)
        val z =
            m00 * (m11 * r2 - r1 * m21) -
                m01 * (m10 * r2 - r1 * m20) +
                r0 * (m10 * m21 - m11 * m20)
        return doubleArrayOf(x / det, y / det, z / det)
    }

    /**
     * 沿切平面偏移 `eastM` / `northM` 米后的方向上的**接触面**高度（米）。
     *
     * 走 [TerrainHeightField.contactHeightM] 而不是 `heightM`：有液态水海洋的天体上
     * 水下的海床不是可停的面。不这样的话，深海盆地的海底坡度会把"落点"判成
     * `TOO_STEEP` / `TOO_ROUGH`，而玩家看到的是**平的**洋面（负责人 2026-11-20 口径：
     * 停在海面）。判定与盘面共用一个面，盘上画出的也才是玩家真正会停的那一层。
     *
     * 角偏移取 `米 ÷ 天体半径`（小角度下与 `atan` 的差 < 1e-9 相对量，
     * 3.3 m 的足迹在地球上是 5e-7 弧度）。
     */
    private fun heightAlong(
        field: TerrainHeightField,
        surfaceRadiusM: Double,
        direction: DoubleVec3,
    ): Double = field.contactHeightM(direction.x, direction.y, direction.z)

    /**
     * 足迹内的采样点（局部切平面坐标，米）。
     *
     * @param eastM 向东偏移（米，+ = 天球东）
     * @param northM 向北偏移（米）
     * @param heightM 该点**接触面**高度（米，相对平均球面；有海的天体水下按海面 0 m）
     */
    data class PatchPoint(
        val eastM: Double,
        val northM: Double,
        val heightM: Double,
    )

    /**
     * 一块足迹采样（供倾角判定与全息盘共用）。
     *
     * @param points 采样点，第 0 个是中心
     * @param rings 环数
     * @param sectors 每环方位数
     * @param footprintRadiusM 足迹半径（米）
     */
    data class Patch(
        val points: List<PatchPoint>,
        val rings: Int,
        val sectors: Int,
        val footprintRadiusM: Double,
    )

    /**
     * 当地切平面基（东 / 北 / 上），用来把"米"的偏移换成方向。
     *
     * 与 `TerrainHeightField.normalAtInto` 用同一套约定（`east = normalize(北极 × 径向)`，
     * 极点附近换 +X 作参考轴）—— 两处若取不同的东向，倾角符号会整体翻转。
     */
    private class TangentFrame(
        val east: DoubleVec3,
        val north: DoubleVec3,
    ) {
        /**
         * 从 [up] 出发，沿切平面走 `eastM` / `northM` 米后的**单位**方向。
         *
         * @param up 单位径向
         * @param eastM 东向偏移（米）
         * @param northM 北向偏移（米）
         * @param surfaceRadiusM 天体半径（米）
         */
        fun directionAt(up: DoubleVec3, eastM: Double, northM: Double, surfaceRadiusM: Double): DoubleVec3 {
            val eastRad = eastM / surfaceRadiusM
            val northRad = northM / surfaceRadiusM
            return DoubleVec3(
                up.x + east.x * eastRad + north.x * northRad,
                up.y + east.y * eastRad + north.y * northRad,
                up.z + east.z * eastRad + north.z * northRad,
            ).normalized()
        }

        companion object {
            /** 由径向构造切平面基。 */
            fun of(up: DoubleVec3): TangentFrame {
                var eastX = up.z
                var eastY = 0.0
                var eastZ = -up.x
                var lengthSquared = eastX * eastX + eastZ * eastZ
                if (lengthSquared < POLE_EPSILON) {
                    eastX = 0.0
                    eastY = -up.z
                    eastZ = up.y
                    lengthSquared = eastY * eastY + eastZ * eastZ
                }
                val length = max(sqrt(lengthSquared), DEGENERATE_EPSILON)
                val east = DoubleVec3(eastX / length, eastY / length, eastZ / length)
                val north =
                    DoubleVec3(
                        up.y * east.z - up.z * east.y,
                        up.z * east.x - up.x * east.z,
                        up.x * east.y - up.y * east.x,
                    ).normalized()
                return TangentFrame(east = east, north = north)
            }
        }
    }

    /** 判零阈值（方向向量长度平方 / 行列式）。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /** 极点判据：`|北极 × 径向|²` 小于它时换 +X 作参考轴（与高度场同一条经验值）。 */
    private const val POLE_EPSILON = 1e-12

    private const val TWO_PI = Math.PI * 2.0
}
