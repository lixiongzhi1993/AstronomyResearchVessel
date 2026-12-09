package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 导航球「宇宙方位」层用哪个旋转的 JVM 锁（2026-12-09，用户报"逃逸圈画反了、朝向地面"）。
 *
 * ## 锁的是什么
 *
 * 导航球上的逃逸圈 / 目标光点顶点都是**天球坐标**，画进房间要乘"窗外星空层这一帧用的
 * 那个旋转"。贴地带（T2 曲壳带 / T3）窗外已被 `GroundSkyOrientation` 换成 `R_ground`，
 * 导航球若还乘飞行姿态 `R`，圈心会被船体俯仰甩到地平线以下 —— 现象就是"反了"。
 *
 * 不变式（可断言的三句）：
 *
 * 1. 有贴地覆盖时，结果**就是**覆盖值（与飞行姿态无关，逐分量相同）；
 * 2. 没有覆盖时，结果**就是**飞行姿态；
 * 3. 贴地带把同一个天球方向画到 Stage，必须与窗外那条圈落到同一个方向
 *    （这里用"同一个轴 + 只差一个俯仰角"的两个旋转做对照，而不是拿结果自证）。
 */
class NavSphereSkyRotationTest {

    /** 一个"船体抬头 65°"的飞行姿态（用户报告那一帧量到的俯仰角）。 */
    private val flightLookingUp =
        FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (65.0 * PI / 180.0).toFloat())

    /** 贴地覆盖：天球 → Stage 的当地地平线基。这里取一个与飞行姿态差异明显的旋转。 */
    private val groundHorizon = FlightQuat.fromAxisAngle(Vec3.UP, (120.0 * PI / 180.0).toFloat())

    /** 某个天球方向（背离天体那一类，非对称方向，避免用极点把符号抵消掉）。 */
    private val skyAxis = Vec3(0.31f, 0.62f, -0.72f).normalized()

    @Test
    fun `有贴地覆盖时用覆盖值`() {
        val resolved = navSphereSkyRotation(flightRotation = flightLookingUp, groundOverride = groundHorizon)
        assertEquals(groundHorizon, resolved)
    }

    @Test
    fun `没有覆盖时用飞行姿态`() {
        val resolved = navSphereSkyRotation(flightRotation = flightLookingUp, groundOverride = null)
        assertEquals(flightLookingUp, resolved)
    }

    @Test
    fun `贴地带结果与飞行姿态无关`() {
        // 换几个差异极大的飞行姿态（俯仰 / 偏航 / 反向），结果必须逐分量相同。
        val distractions =
            listOf(
                FlightQuat.IDENTITY,
                FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), 1.9f),
                FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), -2.4f),
                FlightQuat.fromAxisAngle(Vec3(0f, 0f, 1f), (170.0 * PI / 180.0).toFloat()),
            )
        val reference =
            navSphereSkyRotation(flightRotation = distractions.first(), groundOverride = groundHorizon)
                .rotate(skyAxis)
        for (flight in distractions) {
            val drawn = navSphereSkyRotation(flightRotation = flight, groundOverride = groundHorizon).rotate(skyAxis)
            assertEquals("飞行姿态 $flight 不该影响贴地带的圈", reference, drawn)
        }
    }

    @Test
    fun `贴地带与旧口径画出的是两个不同方向`() {
        // 缺陷形态：贴地带若按飞行姿态画，圈心会偏出整个俯仰角（这里必须偏得看得见）。
        val correct = navSphereSkyRotation(flightLookingUp, groundHorizon).rotate(skyAxis)
        val legacy = navSphereSkyRotation(flightLookingUp, groundOverride = null).rotate(skyAxis)
        assertNotEquals("滑回旧口径必须能被测出来", correct, legacy)
        val deviationDegrees =
            Math.toDegrees(kotlin.math.acos(Vec3.dot(correct, legacy).coerceIn(-1f, 1f).toDouble()))
        assertTrue(
            "两个口径的偏差应看得见（实测 $deviationDegrees°，要求 > 30°）",
            deviationDegrees > 30.0,
        )
    }
}
