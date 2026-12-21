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
    fun `准星是 3 4 圆弧加四根内指刻度`() {
        val ribbons = NavSphereGeometry.reticleRibbons()
        assertEquals(
            "弧上每段一条 + 四个方位各一条刻度",
            NavSphereSpec.RETICLE_ARC_SEGMENTS + NavSphereSpec.RETICLE_TICK_COUNT,
            ribbons.size,
        )
        ribbons.forEach { ribbon ->
            assertEquals("每段都是四边形条带", 4, ribbon.corners.size)
            ribbon.corners.forEach { corner ->
                // 单位球：所有顶点到球心都是 1 附近（宽度只有 0.3°，偏离不超过 1%）
                assertEquals("顶点必须落在单位球上", 1f, corner.length(), 0.05f)
            }
        }
    }

    @Test
    fun `圆弧半径是旧十字准星半径的一半`() {
        // 负责人 2026-11-19：圆弧直径 = 旧十字直径的 1/2 ⇒ 半径 = 3.2° / 2 = 1.6°
        val expectedPolar = NavSphereSpec.LEGACY_CROSSHAIR_OUTER_DEGREES / 2f
        val polars =
            NavSphereGeometry.reticleArcRibbons().flatMap { ribbon ->
                ribbon.corners.map { corner ->
                    polarDegreesOf(corner)
                }
            }
        // 线宽 0.15° ⇒ 顶点比中心线最多偏 0.075°
        assertEquals("圆心线极角必须是 1.6°", expectedPolar, polars.average().toFloat(), 0.01f)
        assertEquals("半个线宽", 0.075f, (polars.max() - polars.min()) / 2f, 0.01f)
    }

    @Test
    fun `圆弧在右上角留 90 度缺口`() {
        // 负责人 2026-11-19（参考图）：1/4 圆弧缺口在**右上角**，缺口中心 = 45°
        val azimuths =
            NavSphereGeometry.reticleArcRibbons().flatMap { ribbon ->
                ribbon.corners.map { corner -> azimuthDegreesOf(corner) }
            }
        // 细带顶点比中心线在方位上最多偏 atan(半宽 / sin(极角)) ≈ 2.7°，
        // 所以缺口内部留 10° 余量再判"有没有点"
        assertTrue(
            "缺口内部（10°..80°）不许有圆弧顶点",
            azimuths.none { it > 10f && it < 80f },
        )
        assertTrue("必须有点落在正上方（0° 附近）", azimuths.any { it in -10f..10f })
        assertTrue("必须有点落在正下方（180° 附近）", azimuths.any { kotlin.math.abs(kotlin.math.abs(it) - 180f) < 10f })
        assertTrue("必须有点落在左手边（−90° 附近）", azimuths.any { it in -100f..-80f })
    }

    @Test
    fun `四根内指刻度都从外缘指向圆心`() {
        // 需求：4 个短小直线沿十字方向向内指向圆心，且颜色 / 粗细与圆弧相同
        val ticks = NavSphereGeometry.reticleTickRibbons()
        assertEquals("四个方位", NavSphereSpec.RETICLE_TICK_COUNT, ticks.size)
        val arcHalfWidth = NavSphereSpec.RETICLE_LINE_DEGREES / 2f
        ticks.forEachIndexed { index, ribbon ->
            val azimuth = NavSphereSpec.RETICLE_TICK_AZIMUTHS_DEGREES[index]
            // 刻度四个角是 ±半宽成对的：角 0/1 的中点是外缘中心线
            val measured = centerlineAzimuthDegreesOf(ribbon.corners[0], ribbon.corners[1])
            assertTrue(
                "第 $index 根刻度必须落在方位 ${azimuth}° 上，实测 $measured°",
                circularDistanceDegrees(azimuth, measured) < 0.05f,
            )
            val polars = ribbon.corners.map { polarDegreesOf(it) }
            val outer = polars.max()
            val inner = polars.min()
            assertEquals(
                "外缘必须贴住圆弧内侧留一点缝",
                NavSphereSpec.RETICLE_ARC_RADIUS_DEGREES - NavSphereSpec.RETICLE_TICK_GAP_DEGREES,
                outer,
                0.05f,
            )
            assertEquals(
                "长度必须等于刻度长度",
                NavSphereSpec.RETICLE_TICK_LENGTH_DEGREES,
                outer - inner,
                0.05f,
            )
            // 粗细：垂直于径向的那一半宽度 = 圆弧的半宽（弧上顶点也是 ±半宽）
            val halfWidth = widthDegreesOf(ribbon)
            assertEquals("刻度粗细必须与圆弧相同", arcHalfWidth, halfWidth, 0.02f)
        }
    }

    @Test
    fun `圆弧跨度正好是 270 度`() {
        // 用圆弧**中心线**起点（角 0/1 的中点，去掉 ±半宽的方位偏移）量缺口：
        // 缺口在右上角，方位角跨 ±180° 边界，直接取 max − min 会把整圈算成 360°
        val azimuths =
            NavSphereGeometry.reticleArcRibbons().flatMap { ribbon ->
                // 每段两端都要算：只取起点会漏掉缺口另一侧那个端点（少 5.625°，缺口被量成 95.6°）
                listOf(
                    centerlineAzimuthDegreesOf(ribbon.corners[0], ribbon.corners[1]),
                    centerlineAzimuthDegreesOf(ribbon.corners[2], ribbon.corners[3]),
                )
            }.sorted()
        val largestGap =
            azimuths.indices.maxOf { index ->
                val current = azimuths[index]
                val next = if (index == azimuths.lastIndex) azimuths.first() + 360f else azimuths[index + 1]
                next - current
            }
        assertEquals(
            "缺口必须正好是 360° − 270°（每段 2° 采样，容差两段）",
            90f,
            largestGap,
            2f * 360f / NavSphereSpec.RETICLE_ARC_SEGMENTS + 0.1f,
        )
        assertEquals(
            "缺口的中心必须在右上角 45°；实测中心线方位=$azimuths",
            NavSphereSpec.RETICLE_ARC_GAP_CENTER_DEGREES,
            gapCenterDegreesOf(azimuths),
            0.1f,
        )
    }

    /** 环形方位角表里"最大空隙"的中心（度，归一到 0..360）。 */
    private fun gapCenterDegreesOf(sortedAzimuths: List<Float>): Float {
        var bestStart = 0f
        var bestGap = -1f
        sortedAzimuths.indices.forEach { index ->
            val current = sortedAzimuths[index]
            val next = if (index == sortedAzimuths.lastIndex) sortedAzimuths.first() + 360f else sortedAzimuths[index + 1]
            if (next - current > bestGap) {
                bestGap = next - current
                bestStart = current
            }
        }
        val center = bestStart + bestGap / 2f
        return ((center % 360f) + 360f) % 360f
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

    /** 顶点相对船头的极角（度）：0 = 正前方。 */
    private fun polarDegreesOf(corner: Vec3): Float =
        Math.toDegrees(
            kotlin.math.acos(Vec3.dot(corner.normalized(), Vec3.FORWARD).coerceIn(-1f, 1f).toDouble()),
        ).toFloat()

    /** 顶点方位角（度）：0 = 上、+90 = 右、180 = 下、−90 = 左。 */
    private fun azimuthDegreesOf(corner: Vec3): Float =
        Math.toDegrees(
            kotlin.math.atan2(
                Vec3.dot(corner, Vec3.RIGHT).toDouble(),
                Vec3.dot(corner, Vec3.UP).toDouble(),
            ),
        ).toFloat()

    /**
     * 细带**中心线**某一端的方位角。
     *
     * `ribbonBetween` 与 `reticleTickRibbons` 的四个角都是"±半宽成对"的
     * （角 0/1 是同一端的两个侧边），所以两点相加归一化就回到中心线，
     * 不会像单取一个角那样带上 `atan(半宽 / sin(极角)) ≈ 2.9°` 的方位偏移。
     */
    private fun centerlineAzimuthDegreesOf(first: Vec3, second: Vec3): Float =
        azimuthDegreesOf((first + second).normalized())

    /**
     * 两个方位角之间的最小夹角（度，0..180）。
     *
     * `atan2` 的返回值在 ±180° 处跳变（正下方可能是 +180 也可能是 −180），
     * 直接比数值会把"同一个方位"判成 360° 之差。
     */
    private fun circularDistanceDegrees(first: Float, second: Float): Float {
        val difference = ((first - second) % 360f + 360f) % 360f
        return minOf(difference, 360f - difference)
    }

    /**
     * 细带"垂直于径向"的那一半角宽（度）。
     *
     * 刻度细带的四个角按 `[外+侧, 外−侧, 内−侧, 内+侧]` 排，所以角 0 与角 1
     * 之间就是整条宽度；用两向量夹角直接量，不需要知道构造方式。
     */
    private fun widthDegreesOf(ribbon: SphereRibbon): Float {
        val first = ribbon.corners[0].normalized()
        val second = ribbon.corners[1].normalized()
        val cosine = Vec3.dot(first, second).coerceIn(-1f, 1f).toDouble()
        return (Math.toDegrees(kotlin.math.acos(cosine)) / 2.0).toFloat()
    }

    /** 把一个方向绕世界 +Y 转 [degrees]（正 = 转向左手边，与方位角相反，够用即可）。 */
    private fun rotateYaw(direction: Vec3, degrees: Float): Vec3 {        val radians = Math.toRadians(degrees.toDouble())
        val cosValue = cos(radians).toFloat()
        val sinValue = kotlin.math.sin(radians).toFloat()
        return Vec3(
            direction.x * cosValue + direction.z * sinValue,
            direction.y,
            -direction.x * sinValue + direction.z * cosValue,
        )
    }
}
