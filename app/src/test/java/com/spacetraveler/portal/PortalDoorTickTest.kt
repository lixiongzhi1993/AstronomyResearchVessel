package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PortalDoorTick]：两扇门共用的"每帧判定"（采样 + 穿行 + 观察侧）。
 *
 * 这层存在的唯一理由是**舱内门与舱外门不许各判一套**，所以用例按"两扇门的公共契约"写：
 * 跨平面的方向、消抖、观察侧三者必须来自同一次采样。
 */
class PortalDoorTickTest {

    /** 门朝 Stage `−Z`（正前方），底面在 Y = 0，中心在原点。 */
    private val door =
        DoorPose(
            centerM = HorizontalPoint(0.0, 0.0),
            floorYM = 0.0,
            yawRadians = 0f,
        )

    /** 站在门前 `frontM` 米（正 = 正面侧）、横向 `lateralM`、眼高 `heightM` 的采样。 */
    private fun sample(frontM: Double, lateralM: Double = 0.0, heightM: Double = 1.602): DoorFrameSample =
        DoorFrameSample(frontOffsetM = frontM, lateralM = lateralM, heightAboveFloorM = heightM)

    @Test
    fun `首帧没有上一帧时不判跨越`() {
        val step =
            PortalDoorTick.step(
                previous = null,
                eyeXZ = HorizontalPoint(0.0, -1.0),
                eyeYM = 1.602,
                pose = door,
                previousSide = null,
            )
        assertEquals(DoorTraversal.NONE, step.traversal)
        assertFalse(step.towardBack)
    }

    @Test
    fun `正面走到背面且落在净开口内判为穿过并朝背面`() {
        val step =
            PortalDoorTick.step(
                previous = sample(frontM = 0.40),
                eyeXZ = HorizontalPoint(0.0, 0.40),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.FRONT,
            )
        assertEquals(DoorTraversal.THROUGH, step.traversal)
        assertTrue(step.towardBack)
        assertEquals(DoorFaceSide.BACK, step.side)
    }

    @Test
    fun `背面走回正面同样是穿过但不朝背面`() {
        val step =
            PortalDoorTick.step(
                previous = sample(frontM = -0.40),
                eyeXZ = HorizontalPoint(0.0, -0.40),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.BACK,
            )
        assertEquals(DoorTraversal.THROUGH, step.traversal)
        // 反向不传送：人本来就在门外，送他回去是错的（方案 §4.1 的 R5）
        assertFalse(step.towardBack)
        assertEquals(DoorFaceSide.FRONT, step.side)
    }

    @Test
    fun `从门框旁边跨平面判为绕过`() {
        val step =
            PortalDoorTick.step(
                previous = sample(frontM = 0.40, lateralM = 1.20),
                eyeXZ = HorizontalPoint(1.20, 0.40),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.FRONT,
            )
        assertEquals(DoorTraversal.AROUND, step.traversal)
        assertTrue(step.towardBack)
    }

    @Test
    fun `上一帧停在消抖带内不算跨越`() {
        val step =
            PortalDoorTick.step(
                previous = sample(frontM = 0.016),
                eyeXZ = HorizontalPoint(0.0, 0.016),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.FRONT,
            )
        assertEquals(DoorTraversal.NONE, step.traversal)
    }

    @Test
    fun `眼停在消抖带内时观察侧沿用上一次`() {
        val step =
            PortalDoorTick.step(
                previous = sample(frontM = 0.01),
                eyeXZ = HorizontalPoint(0.0, 0.01),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.BACK,
            )
        assertEquals(DoorFaceSide.BACK, step.side)
    }

    @Test
    fun `非有限的头姿不判跨越`() {
        val step =
            PortalDoorTick.step(
                previous = sample(frontM = Double.NaN),
                eyeXZ = HorizontalPoint(0.0, 1.0),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.FRONT,
            )
        assertEquals(DoorTraversal.NONE, step.traversal)
    }

    /**
     * BUG-0240：正常走路（每帧 2 cm）必然有一帧落在 `±2 cm` 消抖带里，
     * 只要那一帧被当成"上一帧"，后面的跨越就再也判不出来（走出去不传送）。
     * 锚点语义要求带内采样**不推进**锚点。
     */
    @Test
    fun `带内采样不推进锚点_跨越仍判得出_BUG-0240`() {
        // 门偏航 0 ⇒ 正面法线 (0, −1)，所以"正面 +x 米"对应 eyeZ = −x
        val start =
            PortalDoorTick.step(
                previous = null,
                eyeXZ = HorizontalPoint(0.0, -0.30),
                eyeYM = 1.602,
                pose = door,
                previousSide = null,
            )
        assertEquals(0.30, start.anchor?.frontOffsetM ?: 0.0, 1e-9)

        // 下一帧正好落在带内（走路 2 cm / 帧的常见情形）
        val inBand =
            PortalDoorTick.step(
                previous = start.anchor,
                eyeXZ = HorizontalPoint(0.0, -0.01),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.FRONT,
            )
        assertEquals(DoorTraversal.NONE, inBand.traversal)
        // 锚点没被带内采样顶掉，仍是 +0.30
        assertEquals(0.30, inBand.anchor?.frontOffsetM ?: 0.0, 1e-9)

        // 再走一步到背面：从 +0.30 的锚点到 -0.031，跨越必须判出来
        val crossed =
            PortalDoorTick.step(
                previous = inBand.anchor,
                eyeXZ = HorizontalPoint(0.0, 0.031),
                eyeYM = 1.602,
                pose = door,
                previousSide = DoorFaceSide.FRONT,
            )
        assertEquals(DoorTraversal.THROUGH, crossed.traversal)
        assertTrue(crossed.towardBack)
    }

    /** 站在门平面上左右晃（始终 ±2 cm 内）：没有锚点可跨，永远不传送。 */
    @Test
    fun `停在消抖带里抖动永不传送_BUG-0240`() {
        var anchor: DoorFrameSample? = null
        var off = 0.012
        repeat(20) {
            val step =
                PortalDoorTick.step(
                    previous = anchor,
                    eyeXZ = HorizontalPoint(0.0, -off),
                    eyeYM = 1.602,
                    pose = door,
                    previousSide = DoorFaceSide.FRONT,
                )
            assertEquals(DoorTraversal.NONE, step.traversal)
            anchor = step.anchor
            off = -off * 0.9
        }
        assertEquals(null, anchor)
    }
}
