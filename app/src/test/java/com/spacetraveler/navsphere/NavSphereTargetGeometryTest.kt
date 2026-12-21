package com.spacetraveler.navsphere

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.atan2

/**
 * 导航球上**目标标记几何**的锁：箭头落在环带里、尺寸档位、光点外径贴合准星中空、
 * 预览圆的极角等于可见半角。
 *
 * ## 为什么这些角度必须逐项断言
 *
 * 这三份几何都是"顶点在单位球上的细带"，参数算错一个不会报错，只会表现为：
 * 箭头压到准星上、第 6 档箭头和别的箭头一样大、光点套不进准星洞口、预览圆圈的
 * 角度与读数不一致。截图拿不到空间层（KB C20），所以只能在 JVM 上量角。
 *
 * 断言全部用**独立的极角 / 方位公式**（见 [polarOf] / [azimuthOf]），
 * 不调用被测文件里的私有辅助函数 —— 否则实现算错，测试也跟着错。
 */
class NavSphereTargetGeometryTest {

    /** 顶点在**船体坐标**里的极角（度，0 = 正前方）。 */
    private fun polarOf(direction: Vec3): Float =
        Math.toDegrees(
            acos(Vec3.dot(direction.normalized(), Vec3.FORWARD).coerceIn(-1f, 1f).toDouble()),
        ).toFloat()

    /** 顶点在**船体坐标**里的方位角（度，0 = 正上方、+90 = 右手边）。 */
    private fun azimuthOf(direction: Vec3): Float =
        Math.toDegrees(
            atan2(
                Vec3.dot(direction, Vec3.RIGHT).toDouble(),
                Vec3.dot(direction, Vec3.UP).toDouble(),
            ),
        ).toFloat()

    /** 两个方向之间的夹角（度）。 */
    private fun angleBetween(a: Vec3, b: Vec3): Float =
        Math.toDegrees(acos(Vec3.dot(a.normalized(), b.normalized()).coerceIn(-1f, 1f).toDouble())).toFloat()

    /** 一支箭头的档位构造器（默认第 1 档、方位 45°）。 */
    private fun badge(level: Int = 1, azimuthDegrees: Float = 45f, sizeScale: Float = 1f) =
        NavTargetBadge(
            id = "t",
            name = "t",
            offAngleDegrees = 90f,
            azimuthDegrees = azimuthDegrees,
            totalWeight = 41f,
            level = level,
            brightness = NAV_TARGET_ARROW_BRIGHTNESS[level - 1],
            sizeScale = sizeScale,
        )

    // ---- 指向箭头 ----

    @Test
    fun `箭头从环带内沿指向外圈`() {
        val corners = navTargetArrowRibbons(listOf(badge())).single().corners
        assertEquals("三个顶点 = 一个三角形", 3, corners.size)
        assertEquals(
            3.4f,
            polarOf(corners[1]),
            1e-2f,
        )
        assertEquals(3.4f, polarOf(corners[2]), 1e-2f)
        assertEquals("尖端朝外圈", 4.4f, polarOf(corners[0]), 1e-2f)
        assertTrue(
            "箭头必须整支落在 (A, A+C) 环带里",
            corners.all { polarOf(it) >= NavSphereSpec.TARGET_ARROW_BAND_INNER_DEGREES - 1e-3f },
        )
        assertTrue(
            "箭头不能越过环带外沿",
            corners.all { polarOf(it) <= NavSphereSpec.TARGET_ARROW_BAND_OUTER_DEGREES + 1e-3f },
        )
    }

    @Test
    fun `箭头方位对称于目标方位`() {
        val corners = navTargetArrowRibbons(listOf(badge(azimuthDegrees = 45f))).single().corners
        assertEquals("尖端就在目标方位上", 45f, azimuthOf(corners[0]), 1e-1f)
        val mid = (azimuthOf(corners[1]) + azimuthOf(corners[2])) / 2f
        assertEquals("两个尾角必须关于目标方位对称", 45f, mid, 1e-1f)
    }

    @Test
    fun `箭头宽度按球面弧长而不是方位角度量`() {
        // 半宽 0.28° ⇒ 两个尾角的球面夹角 ≈ 0.56°，与极角无关（这就是"窄"的量化口径）
        val corners = navTargetArrowRibbons(listOf(badge())).single().corners
        assertEquals(2f * NavSphereSpec.TARGET_ARROW_HALF_WIDTH_DEGREES, angleBetween(corners[1], corners[2]), 1e-2f)
        // 极角只有 3.4°：绕一圈很短，所以方位角跨度必然远大于 0.56°（这正是不能用方位角度量的原因）
        val azimuthSpan = azimuthOf(corners[2]) - azimuthOf(corners[1])
        assertTrue("极角这么小，方位角跨度一定会被放大", azimuthSpan > 5f)
    }

    @Test
    fun `第六档箭头长度与宽度都是前五档的五分之三`() {
        val full = navTargetArrowRibbons(listOf(badge(level = 1))).single().corners
        val minor =
            navTargetArrowRibbons(
                listOf(badge(level = 6, sizeScale = NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE)),
            ).single().corners
        assertEquals(1.0f, polarOf(full[0]) - polarOf(full[1]), 1e-2f)
        assertEquals(0.6f, polarOf(minor[0]) - polarOf(minor[1]), 1e-2f)
        assertEquals(
            "宽度同样缩到 3/5",
            0.6f,
            angleBetween(minor[1], minor[2]) / angleBetween(full[1], full[2]),
            1e-2f,
        )
    }

    @Test
    fun `箭头亮度写进顶点色`() {
        val first = navTargetArrowRibbons(listOf(badge(level = 1))).single().color
        val last = navTargetArrowRibbons(listOf(badge(level = 6))).single().color
        assertEquals(NAV_TARGET_LOCK_COLOR.red, first.red, 1e-6f)
        assertTrue("第 6 档必须比第 1 档暗", last.red < first.red)
        assertEquals(NAV_TARGET_LOCK_COLOR.red * NAV_TARGET_ARROW_BRIGHTNESS[5], last.red, 1e-6f)
    }

    @Test
    fun `常驻锁定的箭头是绿色_临时目标是黄色`() {
        val permanent = navTargetArrowRibbons(listOf(badge(level = 1))).single().color
        val temporary =
            navTargetArrowRibbons(
                listOf(badge(level = 1).copy(role = NavTargetRole.TEMPORARY)),
            ).single().color
        assertEquals(NAV_TARGET_LOCK_COLOR.green, permanent.green, 1e-6f)
        assertTrue("常驻箭头绿分量必须最高", permanent.green > permanent.red && permanent.green > permanent.blue)
        assertEquals(NAV_TARGET_TEMP_ARROW_COLOR.red, temporary.red, 1e-6f)
        assertEquals(NAV_TARGET_TEMP_ARROW_COLOR.green, temporary.green, 1e-6f)
    }

    @Test
    fun `常驻光点是绿色_临时光点是黄圈橙红盘`() {
        val permanent = NavTargetMarker("p", "p", Vec3.RIGHT, 1.0)
        val temporary = permanent.copy(id = "t", role = NavTargetRole.TEMPORARY)
        val permanentRing = navTargetDotRibbons(listOf(permanent)).first { it.corners.size == 4 }.color
        val permanentDisc = navTargetDotRibbons(listOf(permanent)).first { it.corners.size == 3 }.color
        val temporaryRing = navTargetDotRibbons(listOf(temporary)).first { it.corners.size == 4 }.color
        val temporaryDisc = navTargetDotRibbons(listOf(temporary)).first { it.corners.size == 3 }.color
        assertEquals(NAV_TARGET_LOCK_COLOR.green, permanentRing.green, 1e-6f)
        // 内盘乘了距离亮度 × 0.55，只比色相配比（绿分量仍显著高于红 / 蓝）
        assertTrue("常驻内盘仍是绿色系", permanentDisc.green > permanentDisc.red && permanentDisc.green > permanentDisc.blue)
        assertEquals(NAV_TARGET_TEMP_RING_COLOR.red, temporaryRing.red, 1e-6f)
        // 内盘色 = 角色填充色 × 距离亮度 × 0.55；用红分量反解系数，验证绿蓝同比例缩放
        val discScale = temporaryDisc.red / NAV_TARGET_TEMP_FILL_COLOR.red
        assertEquals(NAV_TARGET_TEMP_FILL_COLOR.green * discScale, temporaryDisc.green, 1e-5f)
        assertTrue("临时目标的盘要比圈更红", temporaryDisc.red / (temporaryDisc.red + temporaryDisc.green) > temporaryRing.red / (temporaryRing.red + temporaryRing.green))
    }

    @Test
    fun `没有箭头时生成空表`() {
        assertTrue(navTargetArrowRibbons(emptyList()).isEmpty())
    }

    // ---- 目标光点 ----

    @Test
    fun `光点半径缩到原来的四分之一`() {
        val marker = NavTargetMarker("t", "t", Vec3.RIGHT, 1.0)
        val rings = navTargetDotRibbons(listOf(marker)).filter { it.corners.size == 4 }
        val polars = rings.flatMap { ribbon -> ribbon.corners.map { angleBetween(it, Vec3.RIGHT) } }
        // 负责人 2026-11-19：外半径 1.2° → 0.3°（直径 0.6°）
        assertEquals(0.6f, polars.max() * 2f, 1e-2f)
        assertEquals(
            "外沿 = 新外半径 0.3°",
            NavSphereSpec.TARGET_DOT_OUTER_RADIUS_DEGREES,
            polars.max(),
            1e-2f,
        )
        assertEquals(
            "光圈内沿要留出线宽",
            NavSphereSpec.TARGET_DOT_OUTER_RADIUS_DEGREES - NavSphereSpec.TARGET_DOT_RING_WIDTH_DEGREES,
            polars.min(),
            1e-2f,
        )
    }

    @Test
    fun `光点边线与半径同时缩小`() {
        // 半径 1/4、线宽 1/2：这两个数是需求里唯一给死的两处，必须逐项钉住
        assertEquals(0.3f, NavSphereSpec.TARGET_DOT_OUTER_RADIUS_DEGREES, 1e-6f)
        assertEquals(0.06f, NavSphereSpec.TARGET_DOT_RING_WIDTH_DEGREES, 1e-6f)
        assertTrue(
            "线宽必须小于半径，否则光点变成实心饼",
            NavSphereSpec.TARGET_DOT_RING_WIDTH_DEGREES < NavSphereSpec.TARGET_DOT_OUTER_RADIUS_DEGREES,
        )
    }

    @Test
    fun `光点内盘按距离档决定画不画`() {
        val bright = NavTargetMarker("near", "near", Vec3.RIGHT, distanceLightYears = 1e-5)
        val cluster = NavTargetMarker("far", "far", Vec3.RIGHT, distanceLightYears = 1e7)
        val brightRibbons = navTargetDotRibbons(listOf(bright))
        val farRibbons = navTargetDotRibbons(listOf(cluster))
        assertEquals(
            "亮目标 = 光圈 + 内盘",
            NavSphereSpec.TARGET_DOT_SEGMENTS * 2,
            brightRibbons.size,
        )
        assertEquals(
            "星系团级只剩光圈（内盘亮度 0 ⇒ 整块不生成）",
            NavSphereSpec.TARGET_DOT_SEGMENTS,
            farRibbons.size,
        )
        assertTrue("只剩光圈时每条都必须是四边形", farRibbons.all { it.corners.size == 4 })
        val discColor = brightRibbons.first { it.corners.size == 3 }.color
        assertTrue("内盘必须比光圈暗（否则读成一个实心饼）", discColor.red < brightRibbons.first().color.red)
    }

    @Test
    fun `光点内盘半径小于光圈内沿`() {
        val marker = NavTargetMarker("t", "t", Vec3.RIGHT, 1.0)
        val discs = navTargetDotRibbons(listOf(marker)).filter { it.corners.size == 3 }
        val rim = discs.flatMap { ribbon -> ribbon.corners.drop(1).map { angleBetween(it, Vec3.RIGHT) } }
        assertEquals(NavSphereSpec.TARGET_DOT_INNER_RADIUS_DEGREES, rim.max(), 1e-2f)
        assertTrue(
            "内盘不能伸进光圈（要留出那圈缝隙）",
            rim.max() < NavSphereSpec.TARGET_DOT_OUTER_RADIUS_DEGREES - NavSphereSpec.TARGET_DOT_RING_WIDTH_DEGREES,
        )
    }

    // ---- 可见范围预览圆 ----

    @Test
    fun `预览圆的极角等于可见半角`() {
        val half = 15f
        val ribbons = navTargetVisibleRingRibbons(half)
        assertEquals(NavSphereSpec.TARGET_PREVIEW_SEGMENTS, ribbons.size)
        val polars = ribbons.flatMap { ribbon -> ribbon.corners.map { polarOf(it) } }
        val halfWidth = NavSphereSpec.TARGET_PREVIEW_LINE_DEGREES * 0.5f
        assertEquals(half + halfWidth, polars.max(), 1e-2f)
        assertEquals(half - halfWidth, polars.min(), 1e-2f)
    }

    @Test
    fun `预览圆是绕船头的整圈`() {
        val azimuths = navTargetVisibleRingRibbons(30f).flatMap { ribbon -> ribbon.corners.map { azimuthOf(it) } }
        // 32 段覆盖整圈：方位角必须铺满正负两侧（各象限都有顶点）
        assertTrue(azimuths.any { it > 80f })
        assertTrue(azimuths.any { it < -80f })
        assertTrue(azimuths.any { it in -10f..10f })
    }

    @Test
    fun `预览圆被钳制到允许区间`() {
        val tooSmall = navTargetVisibleRingRibbons(0f).flatMap { ribbon -> ribbon.corners.map { polarOf(it) } }
        assertEquals(
            NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES,
            tooSmall.average().toFloat(),
            0.2f,
        )
        val tooBig = navTargetVisibleRingRibbons(999f).flatMap { ribbon -> ribbon.corners.map { polarOf(it) } }
        assertEquals(NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES, tooBig.average().toFloat(), 0.2f)
    }

    // ---- 通用不变量 ----

    @Test
    fun `全部顶点都在单位球上`() {
        val badgeRibbons = navTargetArrowRibbons(listOf(badge(), badge(level = 6, sizeScale = 0.6f)))
        val dotRibbons =
            navTargetDotRibbons(
                listOf(
                    NavTargetMarker("near", "near", Vec3.RIGHT, 1e-5),
                    NavTargetMarker("far", "far", Vec3.UP, 1e7),
                ),
            )
        val previewRibbons = navTargetVisibleRingRibbons(15f)
        val placeholder = navTargetPlaceholderRibbons()
        (badgeRibbons + dotRibbons + previewRibbons + placeholder).forEach { ribbon ->
            ribbon.corners.forEach { corner ->
                assertEquals("顶点必须在单位球上（实体只做等比缩放）", 1f, corner.length(), 1e-4f)
                assertTrue("不能出现 NaN", corner.x.isFinite() && corner.y.isFinite() && corner.z.isFinite())
            }
        }
    }

    @Test
    fun `占位细带不可见`() {
        val placeholder = navTargetPlaceholderRibbons()
        assertEquals(1, placeholder.size)
        assertEquals(0f, placeholder.single().color.red, 1e-6f)
        assertEquals(0f, placeholder.single().color.green, 1e-6f)
        assertEquals(0f, placeholder.single().color.blue, 1e-6f)
    }

    // ---- 虚拟目标（绕行"先飞这里"，需求 2，2026-12-14）----

    /** 虚拟目标构造器。 */
    private fun detour(direction: Vec3, label: String = "出航绕行") = NavDetourWaypoint(direction, label)

    @Test
    fun `虚拟目标是虚线圆环_不填内盘`() {
        val axis = Vec3(0.2f, 0.5f, -0.84f).normalized()
        val ribbons = navDetourRibbons(detour(axis), target = null)
        // 没有真目标时只有圆环，且是"开 2 空 2"：段数 = 总段数 / 4 × 2
        val expected = NavSphereSpec.DETOUR_RING_SEGMENTS / NavSphereSpec.DETOUR_RING_PERIOD * NavSphereSpec.DETOUR_RING_ON
        assertEquals("虚线圆环的段数必须正好是一半（开 2 空 2）", expected, ribbons.size)
        ribbons.forEach { ribbon ->
            assertEquals("每一段都是四边形细带（没有三角扇内盘）", 4, ribbon.corners.size)
            assertEquals(NAV_DETOUR_COLOR.red, ribbon.color.red, 1e-6f)
            assertEquals(NAV_DETOUR_COLOR.green, ribbon.color.green, 1e-6f)
            assertEquals(NAV_DETOUR_COLOR.blue, ribbon.color.blue, 1e-6f)
            ribbon.corners.forEach { corner ->
                // 每个顶点都在环半径 ± 半线宽以内（相对环心）
                val radius = angleBetween(corner, axis)
                val tolerance = NavSphereSpec.DETOUR_RING_RADIUS_DEGREES + NavSphereSpec.DETOUR_RING_WIDTH_DEGREES
                assertTrue("圆环顶点离环心 $radius° 超出 $tolerance°", radius <= tolerance)
                assertEquals("顶点必须在单位球上", 1f, corner.length(), 1e-4f)
            }
        }
    }

    @Test
    fun `虚拟目标与真目标之间画虚线_夹角太小不画`() {
        val from = Vec3(0.3f, 0.4f, -0.87f).normalized()
        val far = Vec3(-0.6f, 0.2f, -0.78f).normalized()
        val withLink =
            navDetourRibbons(detour(from), NavTargetMarker("t", "t", far, distanceLightYears = 1.0))
        val ringOnly = navDetourRibbons(detour(from), target = null)
        assertTrue("夹角够大时必须多出连线", withLink.size > ringOnly.size)
        // 连线顶点必须落在两个端点之间的大圆附近：到起点的角距 ≤ 两点夹角 + 线宽
        val total = angleBetween(from, far)
        val linkRibbons = withLink.drop(ringOnly.size)
        linkRibbons.forEach { ribbon ->
            ribbon.corners.forEach { corner ->
                val toFrom = angleBetween(corner, from)
                assertTrue("连线顶点越出了大圆（到起点 $toFrom°，总长 $total°）", toFrom <= total + 1f)
            }
        }
        // 几乎重合：只有圆环，没有连线
        val nearlySame = (from + Vec3(0.01f, 0f, 0f)).normalized()
        val coincident = navDetourRibbons(detour(from), NavTargetMarker("t", "t", nearlySame, 1.0))
        assertEquals("夹角小于 2° 时不画连线", ringOnly.size, coincident.size)
    }

    @Test
    fun `没有虚拟目标时不生成任何东西`() {
        assertTrue(navDetourRibbons(null, NavTargetMarker("t", "t", Vec3.RIGHT, 1.0)).isEmpty())
        // 退化方向也不能抛 / 也不能画到 NaN 上
        assertTrue(navDetourRibbons(detour(Vec3.ZERO), null).isEmpty())
    }

    @Test
    fun `连线终点挑的是强锁定目标`() {
        val permanent = NavTargetMarker("p", "p", Vec3.FORWARD, 1.0, stronglyLocked = false)
        val temporary =
            NavTargetMarker("t", "t", Vec3.RIGHT, 1.0, stronglyLocked = false, role = NavTargetRole.TEMPORARY)
        val locked = NavTargetMarker("l", "l", Vec3.UP, 1.0, stronglyLocked = true)
        assertEquals("强锁定优先", "l", navLinkTargetOf(listOf(permanent, temporary, locked))?.id)
        assertEquals("没有强锁时取常驻目标", "p", navLinkTargetOf(listOf(temporary, permanent))?.id)
        assertEquals("只剩临时目标也要连", "t", navLinkTargetOf(listOf(temporary))?.id)
        assertEquals(null, navLinkTargetOf(emptyList()))
    }
}
