package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.PlanetPhase
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 系内船位 → 窗外半角：朝向主星飞时半角应增大。 */
class SystemSkyFromCruiseTest {

    @Test
    fun `朝主星飞半角单调增大`() {
        val target =
            WarpTarget(
                id = "cruise-test-sys",
                name = "Cruise",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = Vec3.FORWARD,
                distanceLightYears = 10.0,
            )
        val system = ProceduralUniverse.planetarySystemOf(target) ?: return
        val arrival = SystemSkyLayout.arrivalDistanceAu(system)
        var cruise = SystemCruiseState.dockedAt(arrival)
        val farHalf =
            SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD).first().halfAngleDegrees
        cruise = cruise.advance(Vec3(0f, 0f, 1f), arrival * 0.3)
        val nearHalf =
            SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD).first().halfAngleDegrees
        assertTrue("靠近主星半角应更大：$farHalf -> $nearHalf", nearHalf > farHalf)
    }

    @Test
    fun `到站停靠半角接近抵达目标角径`() {
        val target =
            WarpTarget(
                id = "cruise-dock-half",
                name = "DockHalf",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = Vec3.FORWARD,
                distanceLightYears = 12.0,
            )
        val system = ProceduralUniverse.planetarySystemOf(target) ?: return
        val arrival = SystemSkyLayout.arrivalDistanceAu(system)
        val cruise = SystemCruiseState.dockedAt(arrival)
        val half =
            SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD).first().halfAngleDegrees
        // 物理 atan(R/d) 与 sin 反算的 30° 差在 1° 内；必须远大于真球门槛 2°
        assertTrue("到站半角应接近 30°（60° 全角），实际 $half", half in 28f..32f)
    }

    @Test
    fun `局部方向与天球方向互为逆`() {
        // 两条公式必须共用同一个基：画圈用 stageDirectionOf、判锥用 localDirectionOf，
        // 一旦各自算一份就会"圈在这边、判据在那边"（BUG-0018 的成因）
        val locals =
            listOf(
                Vec3(0f, 0f, 1f),
                Vec3(1f, 0f, 0f),
                Vec3(0f, 1f, 0f),
                Vec3(0.3f, -0.4f, 0.5f),
                Vec3(-0.7f, 0.2f, -0.6f),
            )
        val stars = listOf(Vec3.FORWARD, Vec3.UP, Vec3(1f, 0f, 0f), Vec3(0.4f, 0.6f, 0.7f))
        stars.forEach { star ->
            locals.forEach { local ->
                val sky = SystemSkyFromCruise.stageDirectionOf(local, star)
                val back = SystemSkyFromCruise.localDirectionOf(sky, star)
                val expected = local.normalized()
                assertEquals("star=$star local=$local", expected.x, back.x, 1e-4f)
                assertEquals("star=$star local=$local", expected.y, back.y, 1e-4f)
                assertEquals("star=$star local=$local", expected.z, back.z, 1e-4f)
            }
        }
    }

    @Test
    fun `任意轨道半径的太阳方向都是单位向量`() {
        // BUG-0066：`sunDirectionStage` 的模长曾经等于**轨道半径 AU**（0.39 的水星到 30 的海王星），
        // 而 `BodyImpostorMesh` 直接拿它做三个点积 ⇒ 远日行星全亮、近日行星全黑。
        // 这条锁只断言"方向是单位向量"：一旦有人再把它当位置量用，任何半径都会失败。
        val system = SolarSystem.SYSTEM
        val arrival = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyFromCruise.bodiesOf(system, SystemCruiseState.dockedAt(arrival), Vec3.FORWARD)
        val lit = bodies.filter { it.sunDirectionStage != null }
        assertTrue("至少应有一颗带相位的行星", lit.isNotEmpty())
        lit.forEach { body ->
            val direction = body.sunDirectionStage!!
            val length = sqrt(
                (direction.x * direction.x + direction.y * direction.y + direction.z * direction.z).toDouble(),
            )
            assertEquals("${body.label} 的太阳方向必须归一化（模长随 AU 变会压平昼夜相位）", 1.0, length, 1e-3)
        }
    }

    @Test
    fun `船在主星与行星或卫星之间时看到日面 绕到远侧看到夜面`() {
        val system = SolarSystem.SYSTEM
        val centers = SystemSkyFromCruise.planetCentersLocalAuDouble(system) +
            SystemSkyFromCruise.moonsWithCentersLocalAu(system).map { it.second }
        for (axis in listOf(Vec3.FORWARD, Vec3.UP, Vec3(0.4f, -0.3f, 0.7f))) {
            centers.forEachIndexed { i, center ->
                // 用同一距离从两侧看球心，天球系的朝向不应影响相位。
                for (side in listOf(-1.0, 1.0)) {
                    val ship = center + center.normalized() * (side * 0.001)
                    val cruise = SystemCruiseState(ship.x, ship.y, ship.z)
                    val bodies = SystemSkyFromCruise.bodiesOf(system, cruise, axis)
                    val body = bodies[i + 1]
                    val viewDotSun = Vec3.dot(body.direction, requireNotNull(body.sunDirectionStage))
                    assertEquals(body.label, side.toFloat(), Vec3.dot(body.direction, bodies.first().direction), 1e-5f)
                    val expected = if (side < 0) 1f else 0f
                    assertEquals(body.label, expected, PlanetPhase.illuminatedFraction(viewDotSun), 1e-5f)
                }
            }
        }
    }

    @Test
    fun `太阳方向的三个点积不得超出单位范围`() {
        // 用真实的渲染入口复算：`PlanetPhase` 的输入是 (T·L, B·L, V·L)，
        // 三者都是单位向量的点积，物理上不可能超过 1。模长不归一化时会到 30（海王星）。
        val system = SolarSystem.SYSTEM
        val arrival = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyFromCruise.bodiesOf(system, SystemCruiseState.dockedAt(arrival), Vec3.FORWARD)
        bodies.mapNotNull { body -> body.sunDirectionStage }.forEach { sun ->
            val view = Vec3.FORWARD
            val starDotView = Vec3.dot(view, sun)
            assertTrue("V·L 必须落在 [-1, 1]，实际 $starDotView", starDotView in -1.001f..1.001f)
            val brightness = PlanetPhase.brightnessAt(0f, 0f, 0f, 0f, starDotView)
            assertTrue("圆心亮度必须落在 [0, 1]，实际 $brightness", brightness in 0f..1.0001f)
        }
    }

    @Test
    fun `同一系统同一船位两次生成的窗外天体逐位一致（相位恒定）`() {
        // A8-② 口径（2026-11-22 拍板）：公转相位是布局常量，不是时间函数。
        // 若有人偷偷引入时间项、随机数或"按帧推进的相位"，这条会在同一进程内立刻红：
        // 两次调用必须逐位相同（Random 无种子 / nanoTime / 帧计数都会让它们不同）。
        val system = SolarSystem.SYSTEM
        val cruise = SystemCruiseState.dockedAt(SystemSkyLayout.arrivalDistanceAu(system))
        val first = SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD)
        val second = SystemSkyFromCruise.bodiesOf(system, cruise, Vec3.FORWARD)
        assertEquals("天体数必须一致", first.size, second.size)
        first.zip(second).forEach { (a, b) ->
            assertEquals("${a.label} 的标签", a.label, b.label)
            assertEquals("${a.label} 的方位", a.direction.x, b.direction.x, 0f)
            assertEquals("${a.label} 的方位", a.direction.y, b.direction.y, 0f)
            assertEquals("${a.label} 的方位", a.direction.z, b.direction.z, 0f)
            assertEquals("${a.label} 的半角", a.halfAngleDegrees, b.halfAngleDegrees, 0f)
        }
    }

    @Test
    fun `面向天体不算背对 只有转身180度才进逃逸锥`() {
        // 摆位约定：行星在系内原点，船在其 −Z 侧（`installDebugPlanetAhead`），
        // 到站船头 = 天球 −Z（`Vec3.FORWARD`）。此时窗外正中就是那颗行星。
        val star = Vec3.FORWARD
        val planetCenter = DoubleVec3.ZERO
        val ship = DoubleVec3(0.0, 0.0, -0.001)
        // 面向行星：姿态 = 单位四元数 → 船头 = 天球 −Z
        val facingDot =
            SurfaceProximity.escapeConeDotFromSkyHeading(
                skyHeading = Vec3.FORWARD,
                starStageDirection = star,
                shipAu = ship,
                bodyCenterAu = planetCenter,
            )
        assertTrue("面向行星时不该判为背对（dot=$facingDot）", facingDot < 0.0)
        assertFalse(
            "面向行星时不该在逃逸锥内",
            SurfaceProximity.isInEscapeCone(facingDot),
        )
        // 转身 180°：船头 = 天球 +Z（背离行星）
        val awayDot =
            SurfaceProximity.escapeConeDotFromSkyHeading(
                skyHeading = Vec3(0f, 0f, 1f),
                starStageDirection = star,
                shipAu = ship,
                bodyCenterAu = planetCenter,
            )
        assertTrue("背离行星时才该进锥（dot=$awayDot）", SurfaceProximity.isInEscapeCone(awayDot))
    }
}
