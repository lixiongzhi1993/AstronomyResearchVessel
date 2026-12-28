package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.warp.LandingSite
import kotlin.math.pow

/**
 * 抵达扑面：**整个行星系**从远处收到到站落点距的观测距时间线（纯函数）。
 *
 * ## 它解决的问题
 *
 * 旧实现把"扑面"只做在中心天体那一颗真球上（`PortholeSpace.startStarArrivalApproach`
 * 动的是光球距离），而行星与轨道线在抵达当帧就已经摆在**最终**位置。
 * 同时行星走的是 `SystemSkyLayout` 的显示约定（1.6°–34° 等分），轨道线走的是
 * `SystemOrbitRings` 的物理投影（半长轴 AU）—— 两套排布连方位函数都不同源，
 * 所以抵达第一眼必然是"恒星浮在环外、环线绕着别的中心"（负责人 2026-11-15 报告）。
 *
 * 现在的口径（负责人原话）：**整个行星系都画好，然后行星系铺面而来**。
 * 于是三样东西共用同一个观测距：
 *
 * | 内容 | 由谁画 |
 * | --- | --- |
 * | 中心天体 + 行星 | `SystemSkyFromCruise.bodiesOf(system, cruise, dir)` |
 * | 轨道线 | `SystemOrbitRings.pathsOf(system, cruise, dir, …)` |
 * | 观测距 | 本对象的 [observerDistanceAu] |
 *
 * 三者同源 ⇒ 恒星永远在环心，行星永远连在自己的轨道线上，扑面 = 观测距收缩。
 *
 * ## 为什么在对数空间插值
 *
 * 起点是"看得见整个系"（`1.4 × 最外半长轴`，几十 AU），终点是"贴在恒星旁"
 * （0.01–0.03 AU），跨 3 个数量级。线性插值会让前 90% 的时间几乎不动、
 * 最后两帧突然砸到脸上 —— 观感是"跳一下"，不是"扑面"。
 *
 * ## 纯函数
 *
 * 不碰 SDK、不读时钟、不抽随机数：同一个 `(far, near, progress)` 永远给同一个距离。
 */
object ArrivalApproach {

    /**
     * 扑面起点观测距相对**最外侧半长轴**的倍数。
     *
     * 1.4 与 `SystemSkyLayout.OBSERVER_DISTANCE_OVER_OUTERMOST_AU` 同一个口径，
     * 含义是"飞船停在系统外缘稍外处"—— 这个距离下最外侧行星的角距约 35°，
     * 整片轨道线正好落在舷窗视场（半视场 45°）内。
     */
    const val FAR_OUTERMOST_MULTIPLIER = 1.4

    /**
     * 扑面起点观测距的下限（AU）。
     *
     * 0.02 AU ≈ 300 万 km：紧凑系统（全部行星 < 0.01 AU）时也算一个合法的起点，
     * 同时避开 `SystemSkyLayout.MIN_OBSERVER_DISTANCE_AU` 之外的除零风险。
     */
    const val MIN_FAR_DISTANCE_AU = 0.02

    /**
     * 起点至少要是终点的多少倍。
     *
     * 2.0 的理由：落点距按恒星 14° 半角反推（0.01–0.03 AU 量级），而紧凑系统的
     * `1.4 × 最外半长轴` 可能比它还小。没有这条兜底，"扑面"会变成"瞬间到位"，
     * 三样东西在抵达当帧就已经是终态（等于没有表演）。
     */
    const val MIN_FAR_TO_NEAR_RATIO = 2.0

    /** 扑面时长（秒）。与 `PortholeSpace.STAR_ARRIVAL_APPROACH_SECONDS` 同一个观感窗口。 */
    const val APPROACH_SECONDS = 5.0

    /**
     * 扑面期间轨道线重建的格数。
     *
     * 12 格 ⇒ 约每 0.42 s 重建一次。一条线重建 79–95 ms（BUG-0065），
     * 每帧重建会把帧时间打穿；12 格的总开销约 1 s，而 5 s 里"线跟着行星缩"的
     * 观感差别看不出来。
     */
    const val RING_STEPS = 12

    /**
     * 扑面起点的观测距（AU）。
     *
     * @param system 行星系（取最外侧半长轴）
     * @param nearDistanceAu 到站落点距（AU，> 0）
     * @return 起点距离（AU）；永远 ≥ [MIN_FAR_DISTANCE_AU] 且 ≥ `nearDistanceAu × MIN_FAR_TO_NEAR_RATIO`
     */
    fun farDistanceAu(system: PlanetarySystem, nearDistanceAu: Double): Double {
        val outermost = system.planets.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0
        return farDistanceAuForOutermost(outermost, nearDistanceAu)
    }

    /**
     * 扑面起点的观测距（AU），**只吃最外侧半长轴**。
     *
     * 拆出参数版本是为了让这条判据能在 JVM 上单测：`PlanetarySystem` 的构造需要
     * 十几项生成结果，而这里真正用到的只有一个数。
     *
     * @param outermostSemiMajorAxisAu 最外侧行星半长轴（AU）；`<= 0` / 非有限值按"无行星"处理
     * @param nearDistanceAu 到站落点距（AU，> 0）
     * @return 起点距离（AU）；永远 ≥ [MIN_FAR_DISTANCE_AU] 且 ≥ `nearDistanceAu × MIN_FAR_TO_NEAR_RATIO`
     */
    fun farDistanceAuForOutermost(outermostSemiMajorAxisAu: Double, nearDistanceAu: Double): Double {
        val near = if (nearDistanceAu.isFinite() && nearDistanceAu > 0.0) {
            nearDistanceAu
        } else {
            MIN_FAR_DISTANCE_AU
        }
        val coverageAu =
            if (outermostSemiMajorAxisAu.isFinite() && outermostSemiMajorAxisAu > 0.0) {
                outermostSemiMajorAxisAu * FAR_OUTERMOST_MULTIPLIER
            } else {
                MIN_FAR_DISTANCE_AU
            }
        return coverageAu
            .coerceAtLeast(MIN_FAR_DISTANCE_AU)
            .coerceAtLeast(near * MIN_FAR_TO_NEAR_RATIO)
    }

    /**
     * 某进度下的观测距（AU）。
     *
     * 对数插值 + 缓出：开头快（远景迅速变得可读）、结尾慢（最后一段贴近恒星时观感减速）。
     *
     * @param farDistanceAu 起点距离（AU，> 0）
     * @param nearDistanceAu 终点距离（AU，> 0）
     * @param progress 进度 `0..1`（0 = 起点，1 = 到站）
     * @return 观测距（AU）；入参非法时退回起点
     */
    fun observerDistanceAu(farDistanceAu: Double, nearDistanceAu: Double, progress: Float): Double {
        if (!(farDistanceAu > 0.0) || !farDistanceAu.isFinite()) return MIN_FAR_DISTANCE_AU
        if (!(nearDistanceAu > 0.0) || !nearDistanceAu.isFinite()) return farDistanceAu
        val eased = easeOut(progress)
        // 对数插值：far × (near / far)^p，p=0 ⇒ far，p=1 ⇒ near
        return farDistanceAu * (nearDistanceAu / farDistanceAu).pow(eased.toDouble())
    }

    /**
     * 观测距对应的语义船位：船在主星正前方（系内局部 −Z）该距离处。
     *
     * 与 `SystemCruiseState.dockedAt` 同一条约定（+Z 指向主星），所以扑面结束时
     * 这份船位与 `dockedAt(落点距)` 逐位相等，不会在最后一帧跳一下。
     *
     * @param distanceAu 观测距（AU）
     */
    fun cruiseAt(distanceAu: Double): SystemCruiseState =
        SystemCruiseState.dockedAt(distanceAu)

    /** 固定星表基。太阳在星图原点，沿用太阳系开局基。 */
    fun frameOf(systemId: String, catalogDirection: Vec3): Vec3 =
        if (systemId == SolarSystem.ID) SolarSystemOpening.STAR_STAGE_DIRECTION else catalogDirection.normalized()

    /** 船位在进场方向的反向，保留原有行星轨道和星表代号。 */
    fun approachFrom(frame: Vec3, toCenterSky: Vec3, distanceAu: Double): SystemCruiseState {
        if (frame == toCenterSky) return cruiseAt(distanceAu)
        val basis = SkyToBodyFrame(DoubleVec3(frame.x.toDouble(), frame.y.toDouble(), frame.z.toDouble()))
        val bearing = DoubleVec3(toCenterSky.x.toDouble(), toCenterSky.y.toDouble(), toCenterSky.z.toDouble())
        val local = basis.toBody(bearing).normalized()
        if (local.lengthSquared() < 0.5) return cruiseAt(distanceAu)
        val position = local * -cruiseAt(distanceAu).distanceToStarAu()
        return SystemCruiseState(position.x, position.y, position.z)
    }

    /** 只改变距离，整段扑面和停靠共用同一条进场半径。 */
    fun alongArrival(ship: SystemCruiseState, distanceAu: Double): SystemCruiseState {
        val length = ship.distanceToStarAu()
        if (!length.isFinite() || length < 1e-15) return cruiseAt(distanceAu)
        val ratio = distanceAu / length
        return SystemCruiseState(ship.xAu * ratio, ship.yAu * ratio, ship.zAu * ratio)
    }

    fun preload(system: PlanetarySystem, landing: LandingSite, distanceAu: Double): List<SkyBody> {
        val frame = frameOf(system.id, landing.system.direction)
        return SystemSkyFromCruise.bodiesOf(system, approachFrom(frame, landing.centerDirection, distanceAu), frame)
    }

    /**
     * 进度 `0..1` 的缓出：`1 − (1 − p)²`。
     *
     * 起点斜率 2、终点斜率 0 —— 扑面一开始就动起来，贴脸时速度归零。
     *
     * @param progress 线性进度（会被夹到 `0..1`）
     */
    fun easeOut(progress: Float): Float {
        val p = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        return 1f - (1f - p) * (1f - p)
    }
}
