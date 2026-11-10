package com.spacetraveler.navsphere

import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.EscapeConeGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.tan

/**
 * 导航球面几何的锁：准星形状、角宽守恒、逃逸圈落点、姿态与三轴角度互逆。
 *
 * 这些量一旦算错，表现是"线看起来随半径变粗"或"准星不在船头"，
 * 在模拟器截图里都能看到但很难反推是哪一步错了，所以用纯函数钉住。
 */
class NavSphereGeometryTest {

    @Test
    fun `准星是四根中空短线`() {
        val ribbons = NavSphereGeometry.reticleRibbons()
        assertEquals("上下左右各一根", 4, ribbons.size)
        ribbons.forEach { ribbon ->
            assertEquals("每根都是四边形条带", 4, ribbon.corners.size)
            ribbon.corners.forEach { corner ->
                // 单位球：所有顶点到球心都是 1 附近（宽度只有 0.3°，偏离不超过 1%）
                assertEquals("顶点必须落在单位球上", 1f, corner.length(), 0.01f)
            }
        }
    }

    @Test
    fun `准星中心是空的`() {
        // 中空半径 1.2°：四根臂的**近端**必须正好在 1.2° 处，
        // 于是中心留下一个直径 2.4° 的洞（用来套住前方光点）
        val gapCos = cos(Math.toRadians(NavSphereSpec.RETICLE_GAP_DEGREES.toDouble())).toFloat()
        NavSphereGeometry.reticleRibbons().forEach { ribbon ->
            val first = ribbon.corners[0]
            val second = ribbon.corners[1]
            val nearestOfFirst = Vec3.dot(first.normalized(), Vec3.FORWARD)
            val nearestOfSecond = Vec3.dot(second.normalized(), Vec3.FORWARD)
            val nearest = maxOf(nearestOfFirst, nearestOfSecond)
            assertEquals(
                "臂的近端必须停在 1.2° 处（实际夹角 ${Math.toDegrees(kotlin.math.acos(nearest.toDouble()))}°）",
                gapCos,
                nearest,
                2e-3f,
            )
        }
    }

    @Test
    fun `每根准星臂都指向一条正交轴`() {
        // 四条臂分别沿 ±X / ±Y（船体局部），且不许出现斜向的臂
        val axes =
            NavSphereGeometry.reticleRibbons().map { ribbon ->
                val mid = ((ribbon.corners[0] + ribbon.corners[1] + ribbon.corners[2] + ribbon.corners[3]) / 4f)
                    .normalized()
                // 去掉"正前"分量后剩下的就是臂的方向
                (mid - Vec3.FORWARD * Vec3.dot(mid, Vec3.FORWARD)).normalized()
            }
        val distinct =
            axes.map { axis ->
                listOf(Vec3(1f, 0f, 0f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, -1f, 0f))
                    .maxOf { candidate -> Vec3.dot(axis, candidate) }
            }
        distinct.forEach { best ->
            assertTrue("臂必须与某条轴对齐（最佳点积 $best）", best > 0.999f)
        }
    }

    @Test
    fun `角宽与球半径无关`() {
        // 视觉角宽 = 2·atan(w / 2R)。网格建在单位球、实体缩放 R ⇒ w = R·w₁，
        // 于是 w/(2R) 恒定，角宽不变。这里用三个半径验证这条不变量。
        val expectedHalfTangent = tan(Math.toRadians(NavSphereSpec.RETICLE_LINE_DEGREES.toDouble() / 2.0))
        listOf(NavSphereSpec.MIN_RADIUS_M, NavSphereSpec.DEFAULT_RADIUS_M, NavSphereSpec.MAX_RADIUS_M)
            .forEach { radius ->
                val width = NavSphereSpec.metersAt(radius, NavSphereSpec.RETICLE_LINE_DEGREES)
                val halfTangent = width.toDouble() / (2.0 * radius)
                assertEquals("半径 ${radius}m 时视觉角宽必须不变", expectedHalfTangent, halfTangent, 1e-6)
            }
    }

    @Test
    fun `逃逸圈的每个顶点都在给定半角上`() {
        val axis = Vec3(0f, 1f, 0f)
        val halfAngle = 30f
        val ribbons = NavSphereGeometry.ringRibbons(axis, halfAngle)
        assertEquals("段数必须与统计函数一致", NavSphereGeometry.ringRibbonCount(), ribbons.size)
        val expected = cos(Math.toRadians(halfAngle.toDouble()))
        ribbons.forEach { ribbon ->
            ribbon.corners.forEach { corner ->
                assertEquals("顶点必须落在单位球上", 1f, corner.length(), 0.02f)
                assertEquals(
                    "顶点必须落在 ${halfAngle}° 圈上",
                    expected,
                    Vec3.dot(axis, corner.normalized()).toDouble(),
                    2e-3,
                )
            }
        }
    }

    @Test
    fun `逃逸圈段数按虚实周期取整`() {
        // 传一个不是周期整数倍的段数，必须向下取整，不能出现"最后一段被截短"
        val ribbons = NavSphereGeometry.ringRibbons(Vec3.FORWARD, 30f, segments = 130)
        assertEquals(NavSphereGeometry.ringRibbonCount(segments = 130), ribbons.size)
        assertTrue("必须真的产生了虚线段", ribbons.isNotEmpty())
    }

    @Test
    fun `逃逸圈每个虚实周期画满开段数`() {
        // BUG-0029：这里原来只画 `DASH_SEGMENTS - 1` 条，实:空 变成 1:3，
        // 与天球上那条 2:2 的虚线节奏不一致；而 `ringRibbonCount` 用同一个 `- 1`，
        // 于是"数量等于期望"的断言永远为真 —— 锁不住。
        val period = EscapeConeGuide.DASH_SEGMENTS + EscapeConeGuide.GAP_SEGMENTS
        // 用 4 个周期（远大于"至少 8 段"的地板值），避免取整把期望值带偏
        val segments = period * 4
        val ribbons = NavSphereGeometry.ringRibbons(Vec3.FORWARD, 30f, segments = segments)
        assertEquals(
            "4 个周期必须画出 4 × ${EscapeConeGuide.DASH_SEGMENTS} 条细带",
            4 * EscapeConeGuide.DASH_SEGMENTS,
            ribbons.size,
        )
        assertEquals("统计函数必须与之一致", ribbons.size, NavSphereGeometry.ringRibbonCount(segments))
    }

    @Test
    fun `轴退化时不产生 NaN 顶点`() {
        val ribbons = NavSphereGeometry.ringRibbons(Vec3.ZERO, 30f)
        assertTrue("退化轴应退回正前方而不是画空", ribbons.isNotEmpty())
        ribbons.forEach { ribbon ->
            ribbon.corners.forEach { corner ->
                assertFalse("不能出现 NaN", corner.x.isNaN() || corner.y.isNaN() || corner.z.isNaN())
            }
        }
    }

    @Test
    fun `船头指向轴心时判定在圈内`() {
        val axis = Vec3.FORWARD
        assertTrue(NavSphereGeometry.isAimedAtRing(axis, axis, 30f))
        // 偏 29° 仍在圈内、31° 就在圈外（符号不能反）
        assertTrue(NavSphereGeometry.isAimedAtRing(rotateYaw(Vec3.FORWARD, 29f), axis, 30f))
        assertFalse(NavSphereGeometry.isAimedAtRing(rotateYaw(Vec3.FORWARD, 31f), axis, 30f))
    }

    @Test
    fun `三轴角度与姿态互逆`() {
        listOf(
            Triple(0f, 0f, 0f),
            Triple(30f, 0f, 0f),
            Triple(-120f, 0f, 0f),
            Triple(0f, 45f, 0f),
            Triple(0f, -60f, 0f),
            Triple(0f, 0f, 25f),
            Triple(75f, -20f, -15f),
        ).forEach { (azimuth, pitch, roll) ->
            val euler =
                NavSphereGeometry.shipEulerDegrees(
                    NavSphereGeometry.attitudeFromEulerDegrees(azimuth, pitch, roll),
                )
            assertEquals("方位 $azimuth 必须读回同一个值", azimuth, euler.azimuthDegrees, 0.05f)
            assertEquals("俯仰 $pitch 必须读回同一个值", pitch, euler.pitchDegrees, 0.05f)
            assertEquals("滚转 $roll 必须读回同一个值", roll, euler.rollDegrees, 0.05f)
        }
    }

    @Test
    fun `方位角正方向是右手边`() {
        // 负责人语义：0 = 正前方（−Z），+90 = 右手边（+X）
        val heading = NavSphereGeometry.attitudeFromEulerDegrees(90f, 0f, 0f).rotate(Vec3.FORWARD)
        assertEquals("方位 +90° 的船头必须朝 +X", 1f, heading.x, 1e-3f)
    }

    @Test
    fun `半径钳制在允许区间内`() {
        assertEquals(NavSphereSpec.MIN_RADIUS_M, NavSphereSpec.clampRadius(0.01f), 0f)
        assertEquals(NavSphereSpec.MAX_RADIUS_M, NavSphereSpec.clampRadius(99f), 0f)
        assertEquals(NavSphereSpec.DEFAULT_RADIUS_M, NavSphereSpec.clampRadius(Float.NaN), 0f)
        assertEquals(3.4f, NavSphereSpec.clampRadius(3.4f), 0f)
    }

    @Test
    fun `两轴几乎相同时不触发重建`() {
        assertTrue(NavSphereGeometry.axisUnchanged(Vec3.FORWARD, Vec3.FORWARD))
        // 1° 以内视为不变（避免浮点抖动每帧重建网格）
        assertTrue(NavSphereGeometry.axisUnchanged(Vec3.FORWARD, rotateYaw(Vec3.FORWARD, 1f)))
        assertFalse(NavSphereGeometry.axisUnchanged(Vec3.FORWARD, rotateYaw(Vec3.FORWARD, 5f)))
    }

    @Test
    fun `默认半径与准星尺寸符合 2026-11-04 的要求`() {
        // 负责人 2026-11-04：
        // ① 默认半径 5 m（球面大部分落在普通房间之外，只能透过舷窗看见）；
        // ② 准星线宽收到原来的 1/2、臂长收到 2/3 —— 半径同时变大，不收细会变成一条色带。
        assertEquals("默认半径必须 5 m", 5.0f, NavSphereSpec.DEFAULT_RADIUS_M, 0f)
        assertEquals("准星线宽必须 0.15°", 0.15f, NavSphereSpec.RETICLE_LINE_DEGREES, 1e-6f)
        assertEquals("准星臂长必须 2.0°", 2.0f, NavSphereSpec.RETICLE_ARM_DEGREES, 1e-6f)
        // 5 m 球上的物理尺寸：线宽 1.3 cm、单臂 17.5 cm —— 一头是"能看见"，一头是"不糊住中空洞"
        assertEquals(0.013f, NavSphereSpec.metersAt(5f, 0.15f), 2e-3f)
        assertEquals(0.1746f, NavSphereSpec.metersAt(5f, 2.0f), 5e-3f)
    }

    /** 把一个方向绕世界 +Y 转 [degrees]（正 = 转向左手边，与方位角相反，够用即可）。 */
    private fun rotateYaw(direction: Vec3, degrees: Float): Vec3 {
        val radians = Math.toRadians(degrees.toDouble())
        val cosValue = cos(radians).toFloat()
        val sinValue = kotlin.math.sin(radians).toFloat()
        return Vec3(
            direction.x * cosValue + direction.z * sinValue,
            direction.y,
            -direction.x * sinValue + direction.z * cosValue,
        )
    }
}
