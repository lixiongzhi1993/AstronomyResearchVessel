package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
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
        // 物理 atan(R/d) 与 sin 反算的 14° 差在 1° 内；必须远大于真球门槛 2°
        assertTrue("到站半角应接近 14°，实际 $half", half in 10f..16f)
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
