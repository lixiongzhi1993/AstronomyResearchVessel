package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ---------------------------------------------------------------------
    // 需求 1（2026-12-14）：贴地带"船头对准目标、光点却偏出准星"的 JVM 锁
    // ---------------------------------------------------------------------

    /** 目标在**物理天球基**里的方向：非对称，避免极轴把符号抵消掉。 */
    private val targetSky = Vec3(0.62f, -0.24f, 0.75f).normalized()

    /** 船体姿态 `A`：船头 `−Z` 正对目标 —— 等价 `target angle` 读 夹角=0.00° 的那一帧。 */
    private val aimedAttitude = FlightQuat.aligning(Vec3.FORWARD, targetSky)

    /** 飞行基 `R`：随便取一个与贴地覆盖明显不同的旋转（真实值是窗外星空层的姿态）。 */
    private val flightRotation = FlightQuat.fromAxisAngle(Vec3(0.3f, 1f, 0.2f), 1.1f)

    /** 不变式 `Δ = R_flight·A`（ADR-0015 §2.5）：准星与飞行基由这一个等式绑在一起。 */
    private val modelAttitude = (flightRotation * aimedAttitude).normalized()

    /**
     * 造一份贴地带的渲染态。
     *
     * @param dotRotation 目标光点层的旋转；`null` = 回退到缺陷口径（跟随 `R_ground`）
     */
    private fun groundState(dotRotation: FlightQuat?): NavSphereRenderState =
        NavSphereRenderState(
            centerM = Vec3.ZERO,
            modelAttitude = modelAttitude,
            // 贴地带：窗外星空层换成当地地平线基
            skyRotation = groundHorizon,
            targetSkyRotation = dotRotation ?: groundHorizon,
            radiusM = 5f,
            anchorVisible = true,
            linesVisible = true,
            escapeAxisUniverseDirection = null,
            escapeHalfAngleDegrees = 0f,
            escapeAligned = false,
            targetMarkers =
                listOf(
                    NavTargetMarker(
                        id = "mars",
                        name = "火星",
                        directionSky = targetSky,
                        distanceLightYears = 0.78,
                        stronglyLocked = true,
                    ),
                ),
        )

    @Test
    fun `贴地带船头对准目标时光点必须落在准星洞里`() {
        // 眼放在球心：排除视差，只量"光点 vs 准星"的几何。
        val fixed =
            navSphereProbeSamples(
                state = groundState(dotRotation = flightRotation),
                shipAttitude = aimedAttitude,
                eyeM = Vec3.ZERO,
            ).single()
        assertEquals("船头对准目标时球心夹角必须为 0", 0f, fixed.centerSeparationDegrees, 0.05f)
        assertEquals("光点极角 = 目标离船头多少度 = 0", 0f, fixed.targetPolarDegrees, 0.05f)
        assertFalse("不该判成偏离准心", fixed.drifted)
    }

    @Test
    fun `贴地带若让光点跟随贴地覆盖就偏得看得见`() {
        // 缺陷口径：`targetSkyRotation` 跟着 `R_ground` 走（= 本轮修复前的行为）。
        val legacy =
            navSphereProbeSamples(
                state = groundState(dotRotation = null),
                shipAttitude = aimedAttitude,
                eyeM = Vec3.ZERO,
            ).single()
        assertTrue(
            "回归必须能被测出来（实测 ${legacy.centerSeparationDegrees}°，要求 > 10°）",
            legacy.centerSeparationDegrees > 10f,
        )
        assertTrue("缺陷口径下会被判成偏离准心", legacy.drifted)
    }

    @Test
    fun `没有贴地覆盖时光点层旋转默认跟随天球旋转`() {
        val plain =
            NavSphereRenderState(
                centerM = Vec3.ZERO,
                modelAttitude = modelAttitude,
                skyRotation = flightRotation,
                radiusM = 5f,
                anchorVisible = true,
                linesVisible = true,
                escapeAxisUniverseDirection = null,
                escapeHalfAngleDegrees = 0f,
                escapeAligned = false,
            )
        assertEquals(
            "默认值必须是同一份旋转（缺省不能把两层拆开）",
            plain.skyRotation,
            plain.targetSkyRotation,
        )
    }
}
