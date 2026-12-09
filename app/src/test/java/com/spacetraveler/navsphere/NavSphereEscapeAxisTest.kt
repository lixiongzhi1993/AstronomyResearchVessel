package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.porthole.SkyRingAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos

/**
 * 导航球逃逸圈的**顶点轴锁**：BUG-0145 第 3 次复现的结构性修法（2026-12-09）。
 *
 * ## 被锁住的现象
 *
 * 用户原话：「天体跃迁逃逸圈似乎画反了（当前朝向地面）」。
 * 实测（模拟器，金星上方 100 m）：窗外那条圈 `轴·地法线 = +1.000`（正常），
 * 导航球那条 `轴·地法线 = −0.527`（翻到脚下）。两条圈读的是两套基。
 *
 * ## 锁的是"两个消费端算出同一个量"
 *
 * BUG-0145 §7 第 5 条的教训：只锁"每个端自己前后一致"是测不出调用方传错的。
 * 所以这里的判据是**跨端**的：
 *
 * 1. 导航球圈画出来的世界方向 = 窗外圈的 Stage 轴（同一条轴的两个消费者）；
 * 2. 贴地带（`skyRotation = R_ground`）里两者都落在当地天顶（`·地法线 = +1`）；
 * 3. 换姿态时结论不变（贴地带圈不吃飞行姿态）；
 * 4. 退化输入不产生 NaN / 零向量。
 *
 * 采用**远离对称点**的方向（`(0.31, 0.62, −0.72)` 一类），避免像 BUG-0145 §3.4 那样
 * 因为锚在极点上把符号差抵消掉。
 */
class NavSphereEscapeAxisTest {

    /** 船体抬头 65°（用户报告那一帧的俯仰角）。 */
    private val flightLookingUp =
        FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (65.0 * PI / 180.0).toFloat())

    /** 贴地覆盖：天球 → Stage 的当地地平线基（与飞行姿态差异明显的偏航 + 俯仰）。 */
    private val groundHorizon =
        (
            FlightQuat.fromAxisAngle(Vec3.UP, (120.0 * PI / 180.0).toFloat()) *
                FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (25.0 * PI / 180.0).toFloat())
            ).normalized()

    /** 当地天顶（Stage）：判据的独立来源（地形那条链给的方向）。 */
    private val groundNormal = Vec3(0f, 1f, 0f)

    /** 背离天体的 Stage 轴（非对称，避免极点抵消）。 */
    private val escapeStageAxis = Vec3(0.31f, 0.62f, -0.72f).normalized()

    /** 两个方向之间的夹角（度）。 */
    private fun angleDegrees(a: Vec3, b: Vec3): Double =
        Math.toDegrees(acos(Vec3.dot(a.normalized(), b.normalized()).coerceIn(-1f, 1f).toDouble()))

    /** 把导航球这一帧"实际画出去的方向"算出来：顶点轴再乘实体自己的旋转。 */
    private fun drawnStageDirection(stageAxis: Vec3, rotation: FlightQuat): Vec3 =
        rotation.rotate(NavSphereRenderState.escapeAxisInSky(stageAxis = stageAxis, skyRotation = rotation)).normalized()

    @Test
    fun `导航球圈与窗外圈必须落在同一个世界方向`() {
        val rotations =
            listOf(
                FlightQuat.IDENTITY,
                flightLookingUp,
                groundHorizon,
                FlightQuat.fromAxisAngle(Vec3(0.2f, -0.9f, 0.3f), 2.3f),
            )
        for (rotation in rotations) {
            val drawn = drawnStageDirection(escapeStageAxis, rotation)
            assertTrue(
                "rotation=$rotation 时两端的轴差 ${angleDegrees(drawn, escapeStageAxis)}°（应为 0°）",
                angleDegrees(drawn, escapeStageAxis) < 0.05,
            )
        }
    }

    @Test
    fun `贴地带两条圈都落在当地天顶`() {
        // 窗外圈的 Stage 轴：贴地带由 `SkyRingAxis` 直接给当地天顶（与飞行姿态无关）
        val portholeAxis =
            SkyRingAxis.worldAxis(
                skyAxis = Vec3(0f, 0f, 1f),
                skyRotation = flightLookingUp,
                groundUpStage = groundNormal,
                groundSkyActive = true,
                awayFromBody = true,
            )
        val navDrawn = drawnStageDirection(portholeAxis, groundHorizon)
        assertEquals("窗外圈必须朝天顶", 1f, Vec3.dot(portholeAxis, groundNormal), 1e-5f)
        assertEquals("导航球圈也必须朝天顶", 1f, Vec3.dot(navDrawn, groundNormal), 1e-5f)
    }

    @Test
    fun `贴地带换飞行姿态结论不变`() {
        val distractions =
            listOf(
                FlightQuat.IDENTITY,
                FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), 1.1f),
                FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), -2.6f),
                FlightQuat.fromAxisAngle(Vec3(0f, 0f, 1f), (175.0 * PI / 180.0).toFloat()),
            )
        for (flight in distractions) {
            // 贴地带：窗外圈由 SkyRingAxis 归到天顶；导航球圈用的是 R_ground（不吃 flight）
            val portholeAxis =
                SkyRingAxis.worldAxis(
                    skyAxis = flight.rotate(Vec3(0f, 0f, 1f)),
                    skyRotation = flight,
                    groundUpStage = groundNormal,
                    groundSkyActive = true,
                    awayFromBody = true,
                )
            val navDrawn = drawnStageDirection(portholeAxis, groundHorizon)
            assertTrue(
                "flight=$flight 时导航球圈偏了 ${angleDegrees(navDrawn, groundNormal)}°",
                angleDegrees(navDrawn, groundNormal) < 0.05,
            )
        }
    }

    @Test
    fun `少转一次会把圈甩离天顶几十度`() {
        // 缺陷形态 ①：把 Stage 轴直接当顶点（少转 `skyRotation⁻¹`）—— 圈被多转一次。
        // 取抬头 65° 那一帧：偏差就等于俯仰角（实测 65°）。
        val missing = flightLookingUp.rotate(groundNormal).normalized()
        val deviation = angleDegrees(missing, groundNormal)
        assertTrue("少转一次的偏差应看得见（实测 $deviation°，要求 > 30°）", deviation > 30.0)
    }

    @Test
    fun `退化输入不产生 NaN 也不返回零向量`() {
        val cases =
            listOf(
                Vec3.ZERO to FlightQuat.IDENTITY,
                Vec3(Float.NaN, 0f, 0f) to FlightQuat.IDENTITY,
                escapeStageAxis to FlightQuat(0f, 0f, 0f, 0f),
            )
        for ((axis, rotation) in cases) {
            val result = NavSphereRenderState.escapeAxisInSky(stageAxis = axis, skyRotation = rotation)
            assertTrue(
                "(${axis.x},${axis.y},${axis.z}) + w=${rotation.w} 不能出 NaN",
                result.x.isFinite() && result.y.isFinite() && result.z.isFinite(),
            )
            assertTrue("不能是零向量", result.lengthSquared() > 0.5f)
            assertEquals("必须是单位向量", 1f, result.length(), 1e-4f)
        }
    }

    @Test
    fun `退化轴不把圈画到零向量上`() {
        // 零轴 + 任意旋转：结果必须是确定方向（FORWARD），而不是 NaN 或被归一化成零
        val result = NavSphereRenderState.escapeAxisInSky(stageAxis = Vec3.ZERO, skyRotation = groundHorizon)
        assertTrue(abs(result.length() - 1f) < 1e-4f)
    }
}
