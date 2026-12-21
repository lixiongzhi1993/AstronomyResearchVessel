package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体遮挡规避（BUG-0192）的纯几何锁。
 *
 * 现场（2026-11-25 第三次复现）：多级跃迁抵达太阳系后，船停在主星干扰带内
 * （半角 75.8°），下一航点是地球，直线方向穿过日面。旧导航只做直线指向 ⇒
 * 船头·背离 = −0.81 ⇒ 升档锁死 ⇒ 亚光速 190 km/s 追 74 000 km ⇒ 180 s 超时判"不可达"。
 *
 * 这里锁两件事：**什么时候要径向离场**、**离场之后瞄哪儿才不穿盘面**。
 */
class WaypointClearanceTest {

    /** 太阳半径（AU），与项目里用的同一个数。 */
    private val sunRadiusAu = 0.004650467

    /** 地球轨道半径（AU）。 */
    private val earthOrbitAu = 1.0

    /**
     * 造一颗"正前方"的天体：中心在 `x` 轴上距离 `distanceAu` 处。
     */
    private fun body(label: String, distanceAu: Double, radiusAu: Double): SkyBodyDatum =
        SkyBodyDatum(label = label, centerAu = DoubleVec3(distanceAu, 0.0, 0.0), radiusAu = radiusAu)

    // ---- 挑遮挡天体 ----

    @Test
    fun `遮挡天体取视野最大者_近太阳时是太阳`() {
        // 船离太阳中心 0.00479 AU（表面外约 2.1 万 km），地球在 1 AU 外。
        val ship = DoubleVec3(0.00479, 0.0, 0.0)
        val sun = SkyBodyDatum("太阳", DoubleVec3(0.0, 0.0, 0.0), sunRadiusAu)
        val earth = body("地球", earthOrbitAu, 4.26e-5)
        val obstruction = WaypointClearance.obstructerOf(ship, listOf(sun, earth))
        assertNotNull("必须挑出遮挡天体", obstruction)
        assertEquals("太阳", obstruction!!.label)
        // asin(0.004650467 / 0.00479) ≈ 76.1°，实测日志给的是 75.8°（同一量级）
        assertTrue(
            "半角必须落在干扰带内（> 60°），实测 ${Math.toDegrees(obstruction.halfAngleRad)}°",
            obstruction.halfAngleRad > SurfaceProximityAngles.rearmRad,
        )
    }

    @Test
    fun `船在天体内部时半角按铺满视野处理`() {
        val ship = DoubleVec3(0.0, 0.0, 0.0)
        val obstruction = WaypointClearance.obstructerOf(ship, listOf(body("太阳", 0.0, sunRadiusAu)))
        assertNotNull(obstruction)
        assertEquals(Math.PI / 2.0, obstruction!!.halfAngleRad, 1e-12)
    }

    @Test
    fun `没有天体或半径非法时返回空`() {
        assertNull(WaypointClearance.obstructerOf(DoubleVec3.ZERO, emptyList()))
        assertNull(WaypointClearance.obstructerOf(DoubleVec3.ZERO, listOf(body("坏", 1.0, 0.0))))
        assertNull(
            "半径 NaN 也要跳过，不能 NaN 传染成'最大半角'",
            WaypointClearance.obstructerOf(DoubleVec3.ZERO, listOf(body("坏", 1.0, Double.NaN))),
        )
    }

    // ---- 什么时候径向离场 ----

    @Test
    fun `在干扰带内且航点不是遮挡天体时_径向背离太阳`() {
        // BUG-0192 的现场：太阳半角 76°，航点是地球（不在太阳中心），必须离场。
        val ship = DoubleVec3(0.00479, 0.0, 0.0)
        val sun = SkyBodyDatum("太阳", DoubleVec3.ZERO, sunRadiusAu)
        val obstruction = WaypointClearance.obstructerOf(ship, listOf(sun))!!
        val direction =
            WaypointClearance.escapeDirectionOf(
                shipAu = ship,
                obstruction = obstruction,
                targetCenterAu = DoubleVec3(earthOrbitAu, 0.0, 0.0),
                rearmHalfAngleRad = SurfaceProximityAngles.rearmRad,
            )
        assertNotNull("干扰带内 + 航点不是太阳 ⇒ 必须离场", direction)
        assertEquals("沿 +x 背离太阳", 1.0, direction!!.x, 1e-9)
        assertEquals(0.0, direction.y, 1e-9)
        assertEquals("必须是单位向量", 1.0, WaypointClearance.lengthOf(direction), 1e-9)
    }

    @Test
    fun `遮挡天体就是航点时不离场_否则永远到不了`() {
        // 降落地球时的形态：地球占的视野最大，此时"径向背离地球"正好反方向。
        val ship = DoubleVec3(earthOrbitAu + 5.0e-5, 0.0, 0.0)
        val earth = body("地球", earthOrbitAu, 4.26e-5)
        // 半角只有 58°：为了验证"是航点"这一条单独就能否决，手动造一个大半角
        val obstruction = obstructionWithHalfAngle(earth, Math.toRadians(75.0))
        assertNull(
            "遮挡天体与航点同体 ⇒ 不接管（交给 WaypointAim 的 80° 锥）",
            WaypointClearance.escapeDirectionOf(
                shipAu = ship,
                obstruction = obstruction,
                targetCenterAu = earth.centerAu,
                rearmHalfAngleRad = SurfaceProximityAngles.rearmRad,
            ),
        )
    }

    @Test
    fun `已出干扰带就不离场`() {
        val ship = DoubleVec3(0.05, 0.0, 0.0)
        // asin(0.004650467 / 0.05) ≈ 5.3°，远在 60° 解锁角以内
        val obstruction = WaypointClearance.obstructerOf(ship, listOf(SkyBodyDatum("太阳", DoubleVec3.ZERO, sunRadiusAu)))!!
        assertNull(
            WaypointClearance.escapeDirectionOf(
                shipAu = ship,
                obstruction = obstruction,
                targetCenterAu = DoubleVec3(earthOrbitAu, 0.0, 0.0),
                rearmHalfAngleRad = SurfaceProximityAngles.rearmRad,
            ),
        )
    }

    @Test
    fun `没有遮挡天体时不接管`() {
        assertNull(
            WaypointClearance.escapeDirectionOf(
                shipAu = DoubleVec3(1.0, 0.0, 0.0),
                obstruction = null,
                targetCenterAu = DoubleVec3(2.0, 0.0, 0.0),
                rearmHalfAngleRad = SurfaceProximityAngles.rearmRad,
            ),
        )
    }

    // ---- 离场之后瞄哪儿 ----

    @Test
    fun `目标方向不在盘面里时原样返回_保证无障碍路径逐位不变`() {
        val towardTarget = DoubleVec3(0.0, 1.0, 0.0)
        val away = DoubleVec3(1.0, 0.0, 0.0)
        val direction =
            WaypointClearance.clearingDirectionUnit(
                towardTargetUnit = towardTarget,
                awayFromBodyUnit = away,
                halfAngleRad = Math.toRadians(20.0),
                marginDegrees = 3.0,
            )
        assertNotNull(direction)
        assertEquals("方向必须原样", 0.0, direction!!.x, 1e-12)
        assertEquals(1.0, direction.y, 1e-12)
        assertEquals(0.0, direction.z, 1e-12)
    }

    @Test
    fun `目标方向穿盘面时_落在盘面外余量的球冠边界上`() {
        // a = +x（背离天体），u 几乎正对天体（−x 方向偏一点点）
        val away = DoubleVec3(1.0, 0.0, 0.0)
        val towardTarget = DoubleVec3(-0.97, 0.24, 0.0)
        val halfAngle = Math.toRadians(75.8)
        val margin = 3.0
        val direction =
            WaypointClearance.clearingDirectionUnit(
                towardTargetUnit = towardTarget,
                awayFromBodyUnit = away,
                halfAngleRad = halfAngle,
                marginDegrees = margin,
            )
        assertNotNull("不能返回空（会退化成直线指向）", direction)
        assertEquals("必须是单位向量", 1.0, WaypointClearance.lengthOf(direction!!), 1e-9)
        val limit = Math.toRadians(75.8 + margin)
        val dotAway = direction.x
        assertEquals(
            "必须正好落在边界上（d·a = −cos(θ+余量)）",
            -cos(limit),
            dotAway,
            1e-9,
        )
        // 边界在离背离方向 (180° − limit) 处；从目标方向转过去就是最小转角
        val boundaryFromAway = 180.0 - Math.toDegrees(limit)
        val alpha = WaypointClearance.angleDegreesBetween(towardTarget, away)
        val actual = WaypointClearance.angleDegreesBetween(direction, towardTarget)
        assertEquals("转的是最小角度", alpha - boundaryFromAway, actual, 1e-6)
        assertTrue("必须离开盘面边缘有余量", actual > 0.0)
    }

    @Test
    fun `盘面边缘上的目标方向也按穿盘面处理`() {
        val away = DoubleVec3(1.0, 0.0, 0.0)
        // 与背离方向夹角 = 180° − 75.8°：正好卡在物理盘面边缘（还没算余量）
        val physical = Math.toRadians(75.8)
        val towardTarget = DoubleVec3(-cos(physical), sin(physical), 0.0)
        val direction =
            WaypointClearance.clearingDirectionUnit(
                towardTargetUnit = towardTarget,
                awayFromBodyUnit = away,
                halfAngleRad = physical,
                marginDegrees = 3.0,
            )
        assertNotNull(direction)
        val actual = WaypointClearance.angleDegreesBetween(direction!!, towardTarget)
        assertEquals("必须再让开 3° 余量", 3.0, actual, 1e-6)
    }

    @Test
    fun `方向退化时返回空_调用方保持原方向`() {
        val away = DoubleVec3(1.0, 0.0, 0.0)
        assertNull(
            "目标方向为零向量",
            WaypointClearance.clearingDirectionUnit(DoubleVec3.ZERO, away, Math.toRadians(60.0)),
        )
        assertNull(
            "背离方向为零向量",
            WaypointClearance.clearingDirectionUnit(DoubleVec3(-1.0, 0.0, 0.0), DoubleVec3.ZERO, Math.toRadians(60.0)),
        )
    }

    @Test
    fun `目标方向与背离方向完全共线时也能切出边界`() {
        // 正对天体中心：垂面分量退化，必须靠 anyPerpendicularUnit 兜住，不能返回空
        val direction =
            WaypointClearance.clearingDirectionUnit(
                towardTargetUnit = DoubleVec3(-1.0, 0.0, 0.0),
                awayFromBodyUnit = DoubleVec3(1.0, 0.0, 0.0),
                halfAngleRad = Math.toRadians(70.0),
                marginDegrees = 3.0,
            )
        assertNotNull(direction)
        assertEquals(1.0, WaypointClearance.lengthOf(direction!!), 1e-9)
        assertEquals(-cos(Math.toRadians(73.0)), direction.x, 1e-9)
    }

    @Test
    fun `同体判定容差是150km量级`() {
        assertTrue(WaypointClearance.isSameBody(DoubleVec3.ZERO, DoubleVec3(1e-7, 0.0, 0.0)))
        assertFalse(WaypointClearance.isSameBody(DoubleVec3.ZERO, DoubleVec3(0.001, 0.0, 0.0)))
    }

    // ---- 辅助 ----

    /** 解锁角（弧度）——直接引用领域常量，避免测试里再抄一个数。 */
    private object SurfaceProximityAngles {
        val rearmRad: Double = com.spacetraveler.surface.SurfaceProximity.CRUISE_REARM_HALF_ANGLE_RAD
    }

    /** 把一颗天体的半角改成指定值（只用于"航点同体"的定向验证）。 */
    private fun obstructionWithHalfAngle(body: SkyBodyDatum, halfAngleRad: Double): SkyObstruction =
        SkyObstruction(
            label = body.label,
            centerAu = body.centerAu,
            radiusAu = body.radiusAu,
            halfAngleRad = halfAngleRad,
        )
}
