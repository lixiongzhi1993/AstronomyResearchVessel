package com.spacetraveler.compact

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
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
 *
 * 2026-12-06 第七轮把射流从「两层锥面」改成「细脊柱 + 六条羽丝」，
 * 本文件的断言随之换成新形态的不变式（不再有 `JET_SHEATH_TAN` / `falloff`）。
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
    fun `包络覆盖全部顶点且不虚胖`() {
        // 包络 = 解析最远点（`maxJetRadii`），同时用于摆位与近域安全。
        // ① 必须真的把所有顶点包住（漏掉羽的最外圈会让射流插进房间）；
        // ② 又不能虚胖：解析最大值与实测最大顶点必须几乎相等（差 1% 以内），
        //    否则摆位会把整条射流推远，抵达时射流比设计短一截。
        val envelope = CompactStructure.structureRadii
        assertTrue("包络必须超过轴向长度 144", envelope > CompactStructure.JET_OUTER_RADII)

        var farthestVertex = 0.0
        for (phase in listOf(0.0, 1.1, 2.2, 4.4)) {
            for (station in 0 until CompactStructure.JET_SPINE_STATIONS) {
                val axial = CompactStructure.stationAxialRadii(station)
                for (segment in 0 until CompactStructure.JET_RING_SEGMENTS) {
                    val point =
                        CompactStructure.conePoint(
                            phase,
                            axial,
                            CompactStructure.JET_SPINE_RADII,
                            segment,
                        )
                    val reach = point.length()
                    assertTrue("脊柱顶点 $reach 超出包络 $envelope", reach <= envelope + 1e-6)
                    if (reach > farthestVertex) farthestVertex = reach
                }
            }
        }
        for (phase in listOf(0.0, 1.1, 2.2, 4.4)) {
            for (station in 0 until CompactStructure.JET_PLUME_STATIONS) {
                val span = CompactStructure.plumeStationSpan(station)
                for (strand in 0 until CompactStructure.JET_PLUME_STRAND_COUNT) {
                    val center = CompactStructure.plumeStrandCenter(phase, span, strand)
                    val tangent = CompactStructure.plumeStrandTangent(phase, span, strand)
                    val radius = CompactStructure.plumeStrandRadiusRadii(span, strand)
                    // 与 `maxJetRadii` 同一条公式：管壁最远点 = |c| 与半径在
                    // **垂直于切线**方向上的叠加（不是简单的 |c| + r）。
                    val perpendicular = (center - tangent * center.dot(tangent)).length()
                    val reach = sqrt(center.lengthSquared() + radius * radius + 2.0 * radius * perpendicular)
                    assertTrue("羽丝顶点 $reach 超出包络 $envelope", reach <= envelope + 1e-6)
                    if (reach > farthestVertex) farthestVertex = reach
                }
            }
        }
        assertTrue(
            "包络 $envelope 与实测最远顶点 $farthestVertex 差了 1% 以上（虚胖或漏包）",
            envelope - farthestVertex <= envelope * 0.01,
        )

        assertEquals(
            CompactStructure.structureRadii,
            CompactStructure.envelopeRadii(CompactStructureKind.NEUTRON_STAR),
            1e-9,
        )
        assertEquals("无射流天体的包络就是本体", 1.0, CompactStructure.envelopeRadii(CompactStructureKind.MAIN_SEQUENCE), 1e-12)
        assertEquals("无射流天体的包络就是本体", 1.0, CompactStructure.envelopeRadii(CompactStructureKind.BLACK_HOLE), 1e-12)
    }

    @Test
    fun `构图半径与包络同源`() {
        // 2026-12-06 起不再区分"轴向 48 / 包络 55.5"：两者必须相等，
        // 否则抵达时算出的结构半角与构图用的不是同一个数（射流会先暗 30%）。
        assertEquals(
            CompactStructure.structureRadii,
            CompactStructure.framingRadii(CompactStructureKind.NEUTRON_STAR),
            1e-12,
        )
        assertEquals(1.0, CompactStructure.framingRadii(CompactStructureKind.MAIN_SEQUENCE), 1e-12)
    }

    @Test
    fun `结构半角由本体角反算回构图半角`() {
        // 抵达距离按 `tan(结构角)` 反算，所以让本体角 = atan(tan(30°) / 构图半径)
        // 时，结构半角必须正好回到 30°（射流铺满 60° 全角）。
        val framing = CompactStructure.framingRadii(CompactStructureKind.NEUTRON_STAR)
        val bodyHalfAngle = Math.toDegrees(atan(tan(Math.toRadians(30.0)) / framing))
        assertEquals(
            "本体角反算必须回到 30°",
            30.0,
            CompactStructure.structureHalfAngleDegrees(CompactStructureKind.NEUTRON_STAR, bodyHalfAngle),
            1e-6,
        )
        assertEquals(
            "无射流的天体：结构 = 本体",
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
        assertEquals(
            "非正本体角按 0 处理",
            0.0,
            CompactStructure.structureHalfAngleDegrees(CompactStructureKind.NEUTRON_STAR, 0.0),
            1e-12,
        )
    }

    @Test
    fun `射流亮度按本体半角淡到近域档而不是归零`() {
        assertEquals("远景 / 抵达：全亮", 1f, CompactStructure.jetLevel(0.0), 1e-6f)
        assertEquals("25° 仍全亮", 1f, CompactStructure.jetLevel(25.0), 1e-6f)
        assertEquals(
            "35° 落在 1 与近域档中间",
            (1f + CompactStructure.JET_NEAR_LEVEL) / 2f,
            CompactStructure.jetLevel(35.0),
            1e-6f,
        )
        assertEquals("45° 到近域档", CompactStructure.JET_NEAR_LEVEL, CompactStructure.jetLevel(45.0), 1e-6f)
        assertEquals("更近仍是近域档（贴脸看得见根部）", CompactStructure.JET_NEAR_LEVEL, CompactStructure.jetLevel(80.0), 1e-6f)
        assertEquals("非法值按全亮兜底", 1f, CompactStructure.jetLevel(Double.NaN), 1e-6f)
    }

    @Test
    fun `中心线根部贴轴且随轴向单调外扩`() {
        val inner = CompactStructure.centerline(0.0, CompactStructure.JET_INNER_RADII)
        assertEquals("内端必须在磁轴上", 0.0, inner.x, 1e-12)
        assertEquals(CompactStructure.JET_INNER_RADII, inner.y, 1e-12)
        assertEquals(0.0, inner.z, 1e-12)
        assertEquals("根端蛇形倾角必须为 0（否则射流从星体里斜着长出来）", 0.0, CompactStructure.kinkRadians(0.0), 1e-12)

        var previous = CompactStructure.centerline(0.7, CompactStructure.JET_INNER_RADII)
        for (step in 1..40) {
            val u = CompactStructure.JET_INNER_RADII +
                (CompactStructure.JET_OUTER_RADII - CompactStructure.JET_INNER_RADII) * step / 40.0
            val point = CompactStructure.centerline(0.7, u)
            assertTrue("轴向必须随 u 增大（u=$u）", point.y > previous.y - 1e-9)
            val radius = sqrt(point.x * point.x + point.z * point.z)
            assertTrue("半径不能超过 u（偏角 ≤ 弧长）", radius <= u + 1e-9)
            previous = point
        }
        assertEquals(
            "外端轴向 = 144·cos(kink(1))",
            CompactStructure.JET_OUTER_RADII * cos(CompactStructure.kinkRadians(1.0)),
            CompactStructure.centerline(0.7, CompactStructure.JET_OUTER_RADII).y,
            1e-9,
        )
    }

    @Test
    fun `同相位同一条射流且远端确实离轴`() {
        val a = CompactStructure.centerline(1.2, 40.0)
        val b = CompactStructure.centerline(1.2, 40.0)
        assertEquals(a, b)

        // 蛇形是"有反向的起伏"，所以不能要求某个固定相位一定离轴；
        // 但整条中心线在外端必须真的弯曲（否则读作一根直管子）。
        var farthest = 0.0
        for (step in 0..64) {
            val phase = 2.0 * Math.PI * step / 64.0
            val point = CompactStructure.centerline(phase, CompactStructure.JET_OUTER_RADII)
            val radial = sqrt(point.x * point.x + point.z * point.z)
            if (radial > farthest) farthest = radial
        }
        assertTrue("外端最大离轴距离 $farthest 太小（读作直管）", farthest > 3.0)
        assertTrue("蛇形不能把中心线拉出磁轴太多", farthest < CompactStructure.JET_OUTER_RADII * sin(CompactStructure.JET_SNAKE_AMPLITUDE_RADIANS) + 1e-6)
    }

    @Test
    fun `沿长度有亮结且外端收到零`() {
        val inner = CompactStructure.emissionLevel(CompactStructure.JET_INNER_RADII)
        assertTrue("内端必须亮（>0.5）", inner > 0.5)
        val knotSpan = CompactStructure.JET_KNOT_SPAN
        val knotAxial =
            CompactStructure.JET_INNER_RADII +
                (CompactStructure.JET_OUTER_RADII - CompactStructure.JET_INNER_RADII) * knotSpan
        assertTrue(
            "亮结处必须比内端更亮（knot=${CompactStructure.emissionLevel(knotAxial)}）",
            CompactStructure.emissionLevel(knotAxial) > inner,
        )
        assertEquals(
            "外端必须收到 0（否则网格端面是一条硬边）",
            0.0,
            CompactStructure.emissionLevel(CompactStructure.JET_OUTER_RADII),
            1e-12,
        )
        assertEquals("非法值 = 不画", 0.0, CompactStructure.emissionLevel(Double.NaN), 1e-12)
        // 末端收暗与半径收口必须是同一个数（不然会留下"针尖"或"亮管口"）。
        assertEquals(
            CompactStructure.endFade(CompactStructure.JET_OUTER_RADII),
            CompactStructure.emissionLevel(CompactStructure.JET_OUTER_RADII),
            1e-12,
        )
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
        assertEquals(0.0, CompactStructure.endFade(Double.NaN), 1e-12)
        assertEquals(0.0, CompactStructure.spineRadiusRadii(Double.NaN, 1.0), 1e-12)
    }
}
