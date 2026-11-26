package com.spacetraveler.compact

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 致密天体**结构尺度**与射流形状的回归锁。
 *
 * 这些数直接决定"跃迁到中子星时窗外是什么构图"：包络多大、射流多长、
 * 什么时候淡出。数值错了画面会变成"蓝球糊满窗口"（2026-11-26 用户报的现象），
 * 而这类错误在空间层截图里很难判读（KB C20），所以全部在 JVM 里钉住。
 */
class CompactStructureTest {

    @Test
    fun `只有中子星画射流`() {
        assertTrue(CompactStructure.hasJets(CompactStructureKind.NEUTRON_STAR))
        assertFalse(CompactStructure.hasJets(CompactStructureKind.WHITE_DWARF))
        assertFalse(CompactStructure.hasJets(CompactStructureKind.MAIN_SEQUENCE))
        assertFalse(CompactStructure.hasJets(CompactStructureKind.BLACK_HOLE))
    }

    @Test
    fun `射流包络覆盖整个锥面且不虚胖`() {
        // 包络 = 网格顶点的最大原点距（连续圆环的解析最远点，见 maxConeRadii）。
        // ① 必须大于"半径落在过原点垂面上"的 hypot：远端圆环垂直于弯曲切线，最远点更远；
        // ② 不能虚胖：三角不等式上界 |c|+r 比真实值大约 20%，那会把结构整体推得太近眼睛。
        val tipRadius = CompactStructure.JET_SHEATH_TAN * CompactStructure.JET_OUTER_RADII
        val planar = sqrt(
            CompactStructure.JET_OUTER_RADII * CompactStructure.JET_OUTER_RADII +
                tipRadius * tipRadius,
        )
        assertTrue(
            "包络 ${CompactStructure.structureRadii} 必须大于 hypot=$planar",
            CompactStructure.structureRadii > planar,
        )
        assertTrue(
            "包络 ${CompactStructure.structureRadii} 不能超过三角不等式上界 ${planar + tipRadius}",
            CompactStructure.structureRadii < planar + tipRadius,
        )
        // 抽样：任何相位 / 站位 / 环向段的顶点都必须落在包络内
        for (phase in listOf(0.0, 1.1, 2.2, 4.4)) {
            for (station in 0 until CompactStructure.JET_SPINE_STATIONS) {
                val axial = CompactStructure.stationAxialRadii(station)
                for (segment in 0 until CompactStructure.JET_RING_SEGMENTS) {
                    val point =
                        CompactStructure.conePoint(
                            phase,
                            axial,
                            CompactStructure.JET_SHEATH_TAN,
                            segment,
                        )
                    assertTrue(
                        "相位 $phase 站位 $station 段 $segment 的顶点 ${point.length()} 超出包络",
                        point.length() <= CompactStructure.structureRadii + 1e-9,
                    )
                }
            }
        }
        assertEquals(
            CompactStructure.structureRadii,
            CompactStructure.envelopeRadii(CompactStructureKind.NEUTRON_STAR),
            1e-9,
        )
        assertEquals("无射流天体的包络就是本体", 1.0, CompactStructure.envelopeRadii(CompactStructureKind.MAIN_SEQUENCE), 1e-12)
        assertEquals("无射流天体的包络就是本体", 1.0, CompactStructure.envelopeRadii(CompactStructureKind.BLACK_HOLE), 1e-12)
    }

    @Test
    fun `构图用横向半尺寸而不是包络球`() {
        // 构图要让射流**尖端**落在目标半角上（30° 时射流铺满 60°），
        // 所以用 48（轴向）；用 55.5 会把射流压到 25° 左右。
        assertEquals(48.0, CompactStructure.framingRadii(CompactStructureKind.NEUTRON_STAR), 1e-12)
        assertEquals(1.0, CompactStructure.framingRadii(CompactStructureKind.MAIN_SEQUENCE), 1e-12)
    }

    @Test
    fun `结构半角由本体角按射流长度反算`() {
        // 抵达时本体 = asin(1/83.1) ≈ 0.689°，结构必须回到 30°（射流铺满 60° 全角）。
        val bodyHalfAngle = Math.toDegrees(asin(1.0 / (CompactStructure.JET_OUTER_RADII / tan(Math.toRadians(30.0)))))
        // 容差 0.01°：到达距离是按 `tan(结构角)` 反算的（`arrivalDistanceAu`），
        // 而这里由 `sin(本体角)` 出发，两者差一个 `1/√(1−sin²)` 的量级（0.002°）。
        assertEquals("建构图半角必须回到 30°", 30.0, CompactStructure.structureHalfAngleDegrees(CompactStructureKind.NEUTRON_STAR, bodyHalfAngle), 1e-2)
        // 无射流的天体：结构 = 本体
        assertEquals(
            12.0,
            CompactStructure.structureHalfAngleDegrees(CompactStructureKind.MAIN_SEQUENCE, 12.0),
            1e-9,
        )
        assertEquals(
            "非法本体角按 0 处理（全亮）",
            0.0,
            CompactStructure.structureHalfAngleDegrees(CompactStructureKind.NEUTRON_STAR, Double.NaN),
            1e-12,
        )
    }

    @Test
    fun `射流亮度按结构半角淡出`() {
        assertEquals("远景 / 抵达：全亮", 1f, CompactStructure.jetLevel(0.0), 1e-6f)
        assertEquals("30° 仍全亮", 1f, CompactStructure.jetLevel(30.0), 1e-6f)
        assertEquals("40° 淡到一半", 0.5f, CompactStructure.jetLevel(40.0), 1e-3f)
        assertEquals("50° 熄灭", 0f, CompactStructure.jetLevel(50.0), 1e-6f)
        assertEquals("更近仍为 0", 0f, CompactStructure.jetLevel(80.0), 1e-6f)
        assertEquals("非法值按全亮兜底", 1f, CompactStructure.jetLevel(Double.NaN), 1e-6f)
    }

    @Test
    fun `中心线从极点出发并随轴向单调外扩`() {
        val inner = CompactStructure.centerline(0.0, CompactStructure.JET_INNER_RADII)
        assertEquals("内端必须在磁轴上", 0.0, inner.x, 1e-9)
        assertEquals(CompactStructure.JET_INNER_RADII, inner.y, 1e-9)
        assertEquals(0.0, inner.z, 1e-9)

        var previous = CompactStructure.centerline(0.7, CompactStructure.JET_INNER_RADII)
        for (step in 1..20) {
            val u = CompactStructure.JET_INNER_RADII +
                (CompactStructure.JET_OUTER_RADII - CompactStructure.JET_INNER_RADII) * step / 20.0
            val point = CompactStructure.centerline(0.7, u)
            val axial = point.y
            assertTrue("轴向必须随 u 增大（u=$u）", axial > previous.y - 1e-9)
            val radius = sqrt(point.x * point.x + point.z * point.z)
            assertTrue("半径不能超过 u（偏角 ≤ 弧长）", radius <= u + 1e-9)
            previous = point
        }
        assertEquals(
            "外端轴向 = 48·cos(16°)",
            CompactStructure.JET_OUTER_RADII * kotlin.math.cos(CompactStructure.JET_KINK_RADIANS),
            CompactStructure.centerline(0.7, CompactStructure.JET_OUTER_RADII).y,
            1e-9,
        )
    }

    @Test
    fun `同相位同一条射流且远端确实弯折`() {
        val a = CompactStructure.centerline(1.2, 40.0)
        val b = CompactStructure.centerline(1.2, 40.0)
        assertEquals(a, b)
        val straight = DoubleVec3(0.0, 40.0, 0.0)
        val radial = sqrt(a.x * a.x + a.z * a.z)
        assertTrue("远端必须离开磁轴（否则读作一根直管子）", radial > 1.0)
        assertTrue("但弯折不能超过 16° 太多", radial < straight.y)
    }

    @Test
    fun `沿长度衰减到外端归零`() {
        var previous = CompactStructure.falloff(CompactStructure.JET_INNER_RADII)
        assertTrue("内端最亮", previous > 0.5)
        for (step in 1..10) {
            val u = CompactStructure.JET_INNER_RADII +
                (CompactStructure.JET_OUTER_RADII - CompactStructure.JET_INNER_RADII) * step / 10.0
            val level = CompactStructure.falloff(u)
            assertTrue("衰减必须单调不增（u=$u）", level <= previous + 1e-9)
            previous = level
        }
        assertEquals("外端必须收到 0（否则网格端面是一条硬边）", 0.0, CompactStructure.falloff(CompactStructure.JET_OUTER_RADII), 1e-12)
    }

    @Test
    fun `磁轴与来船方向垂直`() {
        val view = DoubleVec3(0.3, 0.5, -0.8)
        val axis = CompactStructure.equatorViewAxis(view, 1.0)
        val length = sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z)
        assertEquals("必须是单位向量", 1.0, length, 1e-9)
        val viewLength = sqrt(view.x * view.x + view.y * view.y + view.z * view.z)
        val dot = (axis.x * view.x + axis.y * view.y + axis.z * view.z) / viewLength
        assertEquals("方位必须垂直于视线（射流分列两侧）", 0.0, dot, 1e-9)
    }

    @Test
    fun `视线沿 Y 时磁轴仍可定义`() {
        // 参考轴与视线平行是叉积退化的经典入口；这里必须换轴而不是返回零向量
        val axis = CompactStructure.equatorViewAxis(DoubleVec3(0.0, 1.0, 0.0), 0.0)
        val length = sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z)
        assertEquals(1.0, length, 1e-9)
        assertTrue("退化输入不能返回零向量", abs(axis.y) < 1e-6)
    }

    @Test
    fun `退化输入有兜底`() {
        assertEquals(
            doubleArrayOf(0.0, CompactStructure.JET_INNER_RADII, 0.0).toList(),
            doubleArrayOf(
                CompactStructure.centerline(0.0, Double.NaN).x,
                CompactStructure.centerline(0.0, Double.NaN).y,
                CompactStructure.centerline(0.0, Double.NaN).z,
            ).toList(),
        )
        assertEquals(0.0, CompactStructure.falloff(Double.NaN), 1e-12)
    }
}
