package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * BUG-0039 复现 #3 强制方向感锁（D1–D3，见 `docs/glossary.md` §16.3），已按 P1（Stage 场）改写。
 *
 * P1 下残转轴在 Stage，期望 = `normalize(−Δ·ω̂)`，与窗旋无关。
 */
class StarDustDirectionSenseTest {

    private val frameSeconds = 1f / 60f
    private val yawLeft = Vec3(0f, FlightDynamics.YAW_RATE_RAD_PER_SECOND, 0f)
    private val rollRight = Vec3(0f, 0f, FlightDynamics.ROLL_RATE_RAD_PER_SECOND)

    /** 下一扇造的墙窗的 id（`StarDustWindowFrame.windowId` 是逐窗状态的键）。 */
    private var nextWindowId = 1L

    private val samplePositions =
        listOf(
            Vec3(0.5f, 0.2f, -1.0f),
            Vec3(-0.4f, -0.3f, -0.8f),
            Vec3(0.1f, 0.5f, -1.5f),
            Vec3(-0.7f, 0.1f, -0.6f),
        )

    private fun wallWindow(center: Vec3, rightAxis: Vec3, upAxis: Vec3, normalAxis: Vec3) =
        StarDustWindowFrame(
            windowId = nextWindowId++,
            centerStageM = center,
            rightAxis = rightAxis,
            upAxis = upAxis,
            outwardAxis = normalAxis * -1f,
            rotation = FlightQuat.quatFromBasis(rightAxis, upAxis, normalAxis),
            apertureHalfWidthM = 0.3f,
            apertureHalfHeightM = 0.3f,
        )

    private fun sixWindows(): List<StarDustWindowFrame> =
        listOf(
            wallWindow(Vec3(0f, 1.4f, -2.4f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, 1f)),
            wallWindow(Vec3(0f, 1.4f, 2.4f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, -1f)),
            wallWindow(Vec3(-2.4f, 1.4f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f)),
            wallWindow(Vec3(2.4f, 1.4f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f), Vec3(-1f, 0f, 0f)),
            wallWindow(Vec3(0f, 2.4f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, -1f, 0f)),
            wallWindow(Vec3(0f, 0.2f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f)),
        )

    @Test
    fun `D1 逐粒子位移与叉积同号且角速度取反位移精确取反`() {
        samplePositions.forEach { position ->
            val motion =
                starDustRelativeVelocity(
                    shipVelocity = Vec3.ZERO,
                    shipAngular = yawLeft,
                    positionFromAnchor = position,
                )
            val expected = Vec3.cross(yawLeft, position) * -1f
            assertVecClose("位移场必须 = −(ω × p)", expected, motion)
            val flipped =
                starDustRelativeVelocity(
                    shipVelocity = Vec3.ZERO,
                    shipAngular = yawLeft * -1f,
                    positionFromAnchor = position,
                )
            assertVecClose("ω 取反后速度必须精确取反", motion * -1f, flipped)
        }
        // 六扇窗：Stage ω 相同，与窗无关；再确认投影到各窗局部后取反仍成立
        sixWindows().forEachIndexed { windowIndex, window ->
            val omegaLocal = window.rotation.conjugate().rotate(yawLeft)
            samplePositions.forEach { position ->
                val motion =
                    starDustRelativeVelocity(Vec3.ZERO, omegaLocal, position)
                val flipped =
                    starDustRelativeVelocity(Vec3.ZERO, omegaLocal * -1f, position)
                assertVecClose("窗#$windowIndex：局部投影后 ω 取反", motion * -1f, flipped)
            }
        }
    }

    @Test
    fun `D2 六窗残余转动轴等于负 Delta omega 且点积为正一`() {
        val windows = sixWindows()
        val tiltedShip =
            (FlightQuat.fromAxisAngle(Vec3.UP, 0.7f) *
                FlightQuat.fromAxisAngle(Vec3.RIGHT, 0.35f))
                .normalized()
        listOf(FlightQuat.IDENTITY, tiltedShip).forEach { shipFrame ->
            assertResidualAxesMatch(windows, shipFrame, yawLeft, "偏航")
            assertResidualAxesMatch(windows, shipFrame, rollRight, "翻滚")
        }
    }

    @Test
    fun `D3 星尘残余转动与星空角速度同轴同号`() {
        val windows = sixWindows()
        val shipFrame =
            (FlightQuat.fromAxisAngle(Vec3.UP, 0.55f) *
                FlightQuat.fromAxisAngle(Vec3(0f, 0f, 1f), -0.25f))
                .normalized()
        val omegaBody = yawLeft
        val omegaHat = omegaBody.normalized()
        val skyAngularStage = (shipFrame.rotate(omegaHat) * -1f).normalized()

        val rig = StarDustRig()
        repeat(5) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                omegaBody,
                shipFrame,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        windows.indices.forEach { index ->
            val residualAxis = rig.residualRotationOf(index).rotationAxis()
            assertTrue(
                "窗#$index 残余转动不应是单位阵",
                residualAxis.lengthSquared() > 1e-6f,
            )
            val dot = Vec3.dot(residualAxis.normalized(), skyAngularStage)
            assertEquals(
                "窗#$index 残转轴(Stage) 与 −Δ·ω̂ 点积必须 +1（实际 $dot）",
                1f,
                dot,
                1e-3f,
            )
        }
    }

    private fun assertResidualAxesMatch(
        windows: List<StarDustWindowFrame>,
        shipFrame: FlightQuat,
        omegaBody: Vec3,
        label: String,
    ) {
        val omegaHat = omegaBody.normalized()
        val expected = (shipFrame.rotate(omegaHat) * -1f).normalized()
        val rig = StarDustRig()
        repeat(5) {
            rig.advance(
                frameSeconds,
                Vec3.ZERO,
                omegaBody,
                shipFrame,
                Vec3.ZERO,
                Vec3.ZERO,
                windows,
            )
        }
        windows.indices.forEach { index ->
            val residualAxis = rig.residualRotationOf(index).rotationAxis()
            val dot = Vec3.dot(residualAxis, expected)
            assertEquals(
                "D2 $label Δ.w=${shipFrame.w} 窗#$index 点积必须 +1（实际 $dot）",
                1f,
                dot,
                1e-3f,
            )
        }
    }

    private fun assertVecClose(message: String, expected: Vec3, actual: Vec3, tolerance: Float = 1e-5f) {
        assertTrue(
            "$message\n期望=${expected.describe()} 实际=${actual.describe()}",
            abs(expected.x - actual.x) <= tolerance &&
                abs(expected.y - actual.y) <= tolerance &&
                abs(expected.z - actual.z) <= tolerance,
        )
    }
}
