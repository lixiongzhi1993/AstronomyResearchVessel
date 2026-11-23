package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SolarSystem
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import com.spacetraveler.math.FlightQuat

/**
 * **开局位置**：太阳系里、所有行星轨道圆的外侧，并且离开黄道面。
 *
 * ## 为什么不停在地球旁边
 *
 * 轨道在三维里是以太阳为圆心、半径 = 半长轴的圆。把这个圆从船上投到天球，
 * 形状取决于船在哪：
 *
 * - 船在某条圆**里面**（水平半径 < `a`）时，那条圆包围观测者，投出来是绕船一周的大圆，
 *   不是绕太阳的一圈。
 * - 船**压在**自己那条圆上（旧开局：半径 = 地球半长轴 1 AU、黄道面上方仅 0.0002 AU）时，
 *   最近点在脚下约 3 万 km，对着地球看就是一条垂直于黄道、穿过地球圆面的竖线。
 *   三维圆心仍然是太阳，但画面上读不出「这是以太阳为圆心的圆」。
 *
 * 开局改到外侧、并抬离黄道面之后，每条轨道的视线都落在太阳方向附近的一条闭合曲线上，
 * 曲线穿过对应的行星，太阳在曲线中心附近。地球不再是一颗 5.9° 的球，这是有意放弃的。
 *
 * ## 几何（全部可复算）
 *
 * ```
 *   船   (0, 70, −70) AU
 *        水平半径 70 AU > 海王星 30.07 AU ⇒ 八条轨道圆都在船的内侧
 *        高度 70 AU ⇒ 看向太阳的视线与黄道面成 45°
 *        日距 √(70²+70²) = 99.0 AU
 *   船头 朝太阳（[viewDirectionToStar]），椭圆组落在窗外正中
 * ```
 *
 * 45° 时地球轨道的视线角距约 0.41°–0.58°，海王星约 10°–18°（主窗竖向约 36°，装得下）。
 * 方位角仍是 `planetAzimuthRadians` 的哈希，不是真实历元。
 */
object SolarSystemOpening {

    /**
     * 船在黄道面上的投影半径（AU），沿局部 −Z。
     *
     * 必须大于海王星半长轴（30.07 AU）。取 70：八条轨道都落在船内侧，
     * 海王星那条椭圆的视线角距最大约 18°，主窗还装得下。
     */
    const val OUTSIDE_RADIUS_AU = 70.0

    /**
     * 离开黄道面的高度（AU）。
     *
     * 与 [OUTSIDE_RADIUS_AU] 相同 ⇒ 视线与黄道面成 45°。
     * 再贴着平面，椭圆会被压成一条线；再抬高，外层轨道会撑出主窗。
     */
    const val ECLIPTIC_HEIGHT_AU = 70.0

    /**
     * 系内局部 +Z 在开局时对应的**天球**方向。
     *
     * 取 `Vec3.FORWARD`（Stage −Z）。这是坐标系的基，不是「太阳在窗外的方向」：
     * 太阳的窗外方向是 [viewDirectionToStar]（船不在 −Z 轴上时两者不同）。
     * `SystemSkyFromCruise` 的基、`SystemOrbitRings` 的投影、逃逸锥的换向都用它。
     */
    val STAR_STAGE_DIRECTION: Vec3 get() = Vec3.FORWARD

    /** 开局船位（相对太阳，AU）。 */
    val cruise: SystemCruiseState by lazy { computeCruise() }

    /**
     * 从开局船位看向太阳的天球方向（单位向量）。
     *
     * 开局姿态 `A₀ = FlightQuat.facing(viewDirectionToStar)` ⇒ 太阳落在窗外正中，
     * 八条轨道椭圆围着它。
     */
    val viewDirectionToStar: Vec3 by lazy { computeViewDirectionToStar() }

    /**
     * 地球在开局时相对船的天球方向（单位向量）。
     *
     * 开局船头朝的是太阳，不是地球。这个方向留给「把船头摆过去就能锁到地球」的回归锁。
     */
    val earthStageDirection: Vec3 by lazy { computeEarthDirection() }

    /** 开局落点行：给「已抵达」面板与日志用的一行摘要。 */
    fun headline(): String =
        "太阳系 · 海王星轨道外侧（黄道面上方 %.0f AU，日距 %.1f AU）"
            .format(ECLIPTIC_HEIGHT_AU, distanceToStarAu())

    /** 船到地球的距离（AU）。 */
    fun distanceToEarthAu(): Double = distanceBetween(cruise, earthLocalAu())

    /** 船到太阳的距离（AU）。 */
    fun distanceToStarAu(): Double = cruise.distanceToStarAu()

    /** 地球在系内局部坐标里的中心（AU，黄道面 y = 0）。 */
    fun earthLocalAu(): Vec3 {
        val azimuth = earthAzimuthRadians()
        val a = SolarSystem.EARTH_SEMI_MAJOR_AXIS_AU
        return Vec3((a * cos(azimuth)).toFloat(), 0f, (a * sin(azimuth)).toFloat())
    }

    /** 地球的方位角（弧度）：与 `SystemSkyFromCruise` 同一套哈希。 */
    fun earthAzimuthRadians(): Double =
        SystemSkyFromCruise.planetAzimuthRadians(
            systemId = SolarSystem.ID,
            index = SolarSystem.EARTH_INDEX,
            count = SolarSystem.SYSTEM.planets.size,
        )

    private fun computeCruise(): SystemCruiseState =
        SystemCruiseState(
            xAu = 0.0,
            yAu = ECLIPTIC_HEIGHT_AU,
            zAu = -OUTSIDE_RADIUS_AU,
        )

    private fun computeViewDirectionToStar(): Vec3 {
        val ship = cruise
        val towardStar =
            Vec3(
                (-ship.xAu).toFloat(),
                (-ship.yAu).toFloat(),
                (-ship.zAu).toFloat(),
            )
        return SystemSkyFromCruise.stageDirectionOf(towardStar, STAR_STAGE_DIRECTION)
    }

    private fun computeEarthDirection(): Vec3 {
        val earth = earthLocalAu()
        val ship = cruise
        val dx = earth.x - ship.xAu.toFloat()
        val dy = earth.y - ship.yAu.toFloat()
        val dz = earth.z - ship.zAu.toFloat()
        val local = Vec3(dx, dy, dz).normalized().let {
            if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
        }
        return SystemSkyFromCruise.stageDirectionOf(local, STAR_STAGE_DIRECTION)
    }

    /** 两点直线距离（AU）；非有限输入返回 0（开局摆位的退化保护）。 */
    private fun distanceBetween(cruise: SystemCruiseState, target: Vec3): Double {
        val dx = target.x - cruise.xAu.toFloat()
        val dy = target.y - cruise.yAu.toFloat()
        val dz = target.z - cruise.zAu.toFloat()
        val squared = (dx * dx + dy * dy + dz * dz).toDouble()
        return if (squared.isFinite() && squared > 0.0) sqrt(squared) else 0.0
    }
}
