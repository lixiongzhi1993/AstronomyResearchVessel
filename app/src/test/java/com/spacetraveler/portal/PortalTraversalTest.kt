package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [PortalTraversal]：跨门平面的判定（纯函数，JVM 直接钉住）。
 *
 * 判据只有两类错误最贵，所以用例按这两类组织：
 * 1. 该传的不传（从门洞里走过去没反应）；
 * 2. 不该传的传了（从门框旁边绕过去被传送走）。
 */
class PortalTraversalTest {

    /** 门朝 Stage `−Z`（正前方），底面在 Y = 0，中心在原点。 */
    private val door =
        DoorPose(
            centerM = HorizontalPoint(0.0, 0.0),
            floorYM = 0.0,
            yawRadians = 0f,
        )

    /** 站在门前 `frontM` 米（正面侧）、横向 `lateralM`、眼高 `heightM` 的采样。 */
    private fun sample(frontM: Double, lateralM: Double = 0.0, heightM: Double = 1.602): DoorFrameSample =
        DoorFrameSample(
            frontOffsetM = frontM,
            lateralM = lateralM,
            heightAboveFloorM = heightM,
        )

    @Test
    fun `从门洞中心由正面走到背面判为穿过`() {
        assertEquals(
            DoorTraversal.THROUGH,
            PortalTraversal.between(sample(frontM = 0.4), sample(frontM = -0.4)),
        )
    }

    @Test
    fun `从背面走回正面同样判为穿过`() {
        assertEquals(
            DoorTraversal.THROUGH,
            PortalTraversal.between(sample(frontM = -0.4), sample(frontM = 0.4)),
        )
    }

    @Test
    fun `横向偏出净开口时判为绕过而不是穿过`() {
        // 净开口半宽 0.595 m；1.000 m 已经在侧梁外面
        assertEquals(
            DoorTraversal.AROUND,
            PortalTraversal.between(
                sample(frontM = 0.4, lateralM = 1.0),
                sample(frontM = -0.4, lateralM = 1.0),
            ),
        )
    }

    @Test
    fun `紧贴净开口边缘内侧仍算穿过`() {
        assertEquals(
            DoorTraversal.THROUGH,
            PortalTraversal.between(
                sample(frontM = 0.4, lateralM = 0.59),
                sample(frontM = -0.4, lateralM = 0.59),
            ),
        )
    }

    @Test
    fun `眼高越过门框上梁时判为绕过`() {
        // 门槛 0.124 + 净开口 1.911 = 2.035 m；2.500 m 已经从门上飞过去
        assertEquals(
            DoorTraversal.AROUND,
            PortalTraversal.between(
                sample(frontM = 0.4, heightM = 2.5),
                sample(frontM = -0.4, heightM = 2.5),
            ),
        )
    }

    @Test
    fun `弯腰从门洞里钻过去仍算穿过`() {
        assertEquals(
            DoorTraversal.THROUGH,
            PortalTraversal.between(
                sample(frontM = 0.4, heightM = 1.0),
                sample(frontM = -0.4, heightM = 1.0),
            ),
        )
    }

    @Test
    fun `一帧跨很大距离时按跨越那一刻的位置判断`() {
        // 起点在门洞内（横向 0.1），终点横向 1.9 m。跨越发生在 t = 0.9 处，
        // 那一刻横向 = 0.1 + 0.9 × 1.8 = 1.72 m ⇒ 绕过。
        assertEquals(
            DoorTraversal.AROUND,
            PortalTraversal.between(
                sample(frontM = 9.0, lateralM = 0.1),
                sample(frontM = -1.0, lateralM = 1.9),
            ),
        )
        // 反例：同样的终点，但跨越发生在 t = 0.1 处（起点 1.0 → 终点 −9.0），
        // 那一刻横向 = 0.1 + 0.1 × 1.8 = 0.28 m ⇒ 穿过。
        assertEquals(
            DoorTraversal.THROUGH,
            PortalTraversal.between(
                sample(frontM = 1.0, lateralM = 0.1),
                sample(frontM = -9.0, lateralM = 1.9),
            ),
        )
    }

    @Test
    fun `同侧移动不算跨越`() {
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = 2.0), sample(frontM = 0.5)),
        )
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = -0.5), sample(frontM = -2.0)),
        )
    }

    @Test
    fun `恰好压在平面上不算跨越`() {
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = 0.4), sample(frontM = 0.0)),
        )
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = 0.0), sample(frontM = -0.4)),
        )
    }

    @Test
    fun `眼位贴着门平面时头部抖动不算跨越`() {
        // 2026-12-01 模拟器实测的两次假穿越：偏移 −0.016→+0.000、+0.067→−0.000
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = -0.016), sample(frontM = 0.004)),
        )
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = -0.02), sample(frontM = -0.000)),
        )
    }

    @Test
    fun `慢速走过门时跨越那一帧仍能判出穿过`() {
        // 每帧 3.5 cm：上一帧 +0.03 已出消抖带（0.02），本帧落到 −0.005
        assertEquals(
            DoorTraversal.THROUGH,
            PortalTraversal.between(sample(frontM = 0.03), sample(frontM = -0.005)),
        )
    }

    @Test
    fun `上一帧还在消抖带里时不判跨越`() {
        // 停在门框正中那 4 cm 里再迈出去：这是已知的漏判取舍（见 between 的注释）
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = 0.01), sample(frontM = -1.0)),
        )
    }

    @Test
    fun `非有限的头姿不判跨越`() {
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = Double.NaN), sample(frontM = -0.4)),
        )
        assertEquals(
            DoorTraversal.NONE,
            PortalTraversal.between(sample(frontM = 0.4), sample(frontM = -0.4, heightM = Double.NaN)),
        )
    }

    @Test
    fun `采样把眼位换算成相对门的三个标量`() {
        // 门在原点、正面朝 −Z：正面侧是 z < 0（门朝向的那一边）
        val front = PortalTraversal.sampleOf(
            door = door,
            eyeXZ = HorizontalPoint(0.25, -3.0),
            eyeYM = 1.6,
        )
        assertEquals(3.0, front.frontOffsetM, 1e-9)
        // 横向轴 = front 逆时针 90°（−f.z, f.x）= (+1, 0) ⇒ 眼在 +X 侧时横向为正
        assertEquals(0.25, front.lateralM, 1e-9)
        assertEquals(1.6, front.heightAboveFloorM, 1e-9)

        val back = PortalTraversal.sampleOf(
            door = door,
            eyeXZ = HorizontalPoint(0.0, 3.0),
            eyeYM = 1.6,
        )
        assertEquals(-3.0, back.frontOffsetM, 1e-9)
    }

    @Test
    fun `采样考虑门的偏航`() {
        // 偏航 −90°：正面 = (−sin(−90°), −cos(−90°)) = (+1, 0) ⇒ 站在 x = +2 是正面侧
        val rotated = door.copy(yawRadians = (-Math.PI / 2).toFloat())
        val sample = PortalTraversal.sampleOf(
            door = rotated,
            eyeXZ = HorizontalPoint(2.0, 0.0),
            eyeYM = 1.0,
        )
        assertEquals(2.0, sample.frontOffsetM, 1e-6)
        assertEquals(0.0, sample.lateralM, 1e-6)
    }

    @Test
    fun `日志行带判定与两个限值`() {
        val line = PortalTraversal.describe(
            result = DoorTraversal.THROUGH,
            previous = sample(frontM = 0.842, lateralM = 0.031),
            current = sample(frontM = -0.158, lateralM = 0.031),
        )
        assert(line.contains("穿门 THROUGH")) { "缺判定：$line" }
        assert(line.contains("横向=0.031m/限0.595m")) { "缺横向：$line" }
        assert(line.contains("高度=1.602m/限0.124..2.035m")) { "缺高度：$line" }
    }
}
