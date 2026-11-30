package com.spacetraveler.surface

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GroundShadow] 的纯函数锁（骨架投影版）。
 *
 * 锁的是四件事：**投影方向**、**按高度拉长**、**轮廓并集的覆盖度**、**退化保护**。
 * 这四件是"影子随太阳动、且看得出是谁的影子"的唯一可断言形式；
 * 改 [GroundShadow] 的任何常量都必须同时改这里，否则单测与设计文档会各说各话。
 */
class GroundShadowTest {

    private val origin = HorizontalPoint(0.0, 0.0)

    /** 一根从 y = 1 m 到 y = 3 m 的竖杆，半径 0.2 m：专测"高度 → 偏移"。 */
    private val verticalPole =
        GroundShadow.Bone(
            axM = 0.0, ayM = 1.0, azM = 0.0,
            bxM = 0.0, byM = 3.0, bzM = 0.0,
            radiusM = 0.2,
        )

    @Test
    fun `太阳在天顶时影子落在脚下`() {
        val shape =
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = listOf(verticalPole),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 0.0,
                sunStageZ = 0.0,
                sunUp = 1.0,
                penumbraM = 0.1,
            )
        assertNotNull("天顶太阳必须画影子（偏移只是趋近 0）", shape)
        val capsule = shape!!.capsules.single()
        assertEquals("天顶时水平偏移应趋近 0", 0.0, capsule.axM, 1e-2)
        assertEquals(0.0, capsule.azM, 1e-2)
        assertEquals("骨架两端的偏移也应趋近 0", 0.0, capsule.bxM, 1e-2)
    }

    @Test
    fun `四十五度太阳下偏移等于高度且背太阳`() {
        // 太阳在 +X 方向、仰角 45° ⇒ tan = 1 ⇒ 1 m 高偏移 1 m，方向为 −X
        val shape =
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = listOf(verticalPole),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 1.0,
                sunStageZ = 0.0,
                sunUp = sqrt(0.5),
                penumbraM = 0.1,
            )
        assertNotNull(shape)
        val capsule = shape!!.capsules.single()
        assertEquals("1 m 高的端点应偏移 1 m", -1.0, capsule.axM, 1e-3)
        assertEquals("3 m 高的端点应偏移 3 m", -3.0, capsule.bxM, 1e-3)
        assertTrue("影子必须落在背太阳一侧（X 为负）", capsule.axM < 0.0 && capsule.bxM < 0.0)
    }

    @Test
    fun `低太阳把影子沿背太阳方向拉长`() {
        fun spanAt(sunUp: Double): Double {
            val shape =
                GroundShadow.shapeOf(
                    anchor = origin,
                    heightM = 0.0,
                    bones = listOf(verticalPole),
                    axisX = 1.0,
                    axisZ = 0.0,
                    sunStageX = 1.0,
                    sunStageZ = 0.0,
                    sunUp = sunUp,
                    penumbraM = 0.05,
                )
            val capsule = shape!!.capsules.single()
            return kotlin.math.abs(capsule.bxM - capsule.axM)
        }
        val high = spanAt(0.9)
        val low = spanAt(0.10)
        assertTrue("低太阳（仰角 6°）的投影长度必须显著大于高太阳：$low vs $high", low > high * 3.0)
    }

    @Test
    fun `太阳低于阈值时不画`() {
        val shape =
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = listOf(verticalPole),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 1.0,
                sunStageZ = 0.0,
                sunUp = GroundShadow.MIN_SUN_UP * 0.5,
                penumbraM = 0.1,
            )
        assertNull("太阳在地平线下 / 暮光里不该画影子", shape)
    }

    @Test
    fun `退化输入返回 null`() {
        assertNull(
            "空骨架没有可画的东西",
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = emptyList(),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 1.0,
                sunStageZ = 0.0,
                sunUp = 0.8,
                penumbraM = 0.1,
            ),
        )
        assertNull(
            "半径为 0 的骨架退化",
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = listOf(verticalPole.copy(radiusM = 0.0)),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 1.0,
                sunStageZ = 0.0,
                sunUp = 0.8,
                penumbraM = 0.1,
            ),
        )
        assertNull(
            "太阳上分量为 NaN",
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = listOf(verticalPole),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 1.0,
                sunStageZ = 0.0,
                sunUp = Double.NaN,
                penumbraM = 0.1,
            ),
        )
        assertNull(
            "接地点非有限",
            GroundShadow.shapeOf(
                anchor = HorizontalPoint(Double.NaN, 0.0),
                heightM = 0.0,
                bones = listOf(verticalPole),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 1.0,
                sunStageZ = 0.0,
                sunUp = 0.8,
                penumbraM = 0.1,
            ),
        )
    }

    @Test
    fun `覆盖度在伞影内为一、半影内过渡、外侧为零`() {
        val shape =
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = listOf(verticalPole),
                axisX = 1.0,
                axisZ = 0.0,
                sunStageX = 0.0,
                sunStageZ = 0.0,
                sunUp = 1.0,
                penumbraM = 0.2,
            )!!
        val capsule = shape.capsules.single()
        val midX = (capsule.axM + capsule.bxM) * 0.5
        val midZ = (capsule.azM + capsule.bzM) * 0.5
        assertEquals("胶囊中心必须是全浓", 1.0, GroundShadow.coverageAt(shape, midX, midZ).toDouble(), 0.02)
        val penumbraPoint = GroundShadow.coverageAt(shape, midX, midZ + capsule.radiusM + 0.1)
        assertTrue("半影里应是 0–1 的过渡，实际 $penumbraPoint", penumbraPoint in 0.05f..0.95f)
        assertEquals(
            "半影之外必须是 0",
            0.0,
            GroundShadow.coverageAt(shape, midX, midZ + capsule.radiusM + 0.5).toDouble(),
            1e-6,
        )
    }

    @Test
    fun `翼展让轮廓横向铺开而机身模型没有`() {
        // 机头朝 −Z（船体口径）：长轴方向 (axisX, axisZ) = (0, −1)
        val shape =
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = GroundShadow.shipBones(halfLengthM = 8.72, halfWidthM = 7.09, halfHeightM = 3.03),
                axisX = 0.0,
                axisZ = -1.0,
                sunStageX = 0.0,
                sunStageZ = 0.0,
                sunUp = 1.0,
                penumbraM = 0.2,
            )!!
        // 翼尖附近：局部 +Z（右翼）= Stage +X（长轴朝 −Z 时右方是 +X）
        val wingX = 7.09 * 0.85
        assertTrue(
            "翼尖应在影子里（覆盖度 > 0.5），实际 ${GroundShadow.coverageAt(shape, wingX, 0.0)}",
            GroundShadow.coverageAt(shape, wingX, 0.0) > 0.5f,
        )
        // 机身腹部靠后：局部 X = −0.92 × 8.72 ⇒ Stage Z 为正
        assertTrue(
            "机尾也应在影子里",
            GroundShadow.coverageAt(shape, 0.0, 8.72 * 0.7) > 0.5f,
        )
        // 翼外侧之外必须干净
        assertEquals(
            "翼外 2 m 处必须没有影子",
            0.0,
            GroundShadow.coverageAt(shape, 7.09 + 2.6, 0.0).toDouble(),
            1e-6,
        )
    }

    @Test
    fun `人偶骨架投影出四条胶囊且两腿分列两侧`() {
        val shape =
            GroundShadow.shapeOf(
                anchor = origin,
                heightM = 0.0,
                bones = GroundShadow.avatarBones(),
                axisX = 0.0,
                axisZ = -1.0,
                sunStageX = 0.0,
                sunStageZ = 0.0,
                sunUp = 1.0,
                penumbraM = 0.02,
            )!!
        assertEquals("躯干 + 头 + 两条腿", 4, shape.capsules.size)
        // 腿比躯干细：半径 0.10 对 0.20 / 0.12
        val legs = shape.capsules.filter { it.radiusM < 0.11 }
        assertEquals("两条腿必须是两条独立胶囊（塌成一条就分不出腿）", 2, legs.size)
        // 长轴朝 −Z 时右方 = Stage +X；腿在局部 ±Z 两侧
        val legCenters = legs.map { (it.axM + it.bxM) * 0.5 }.sorted()
        assertTrue(
            "两腿中心应分列原点左右，实际 $legCenters",
            legCenters[0] < -0.05 && legCenters[1] > 0.05,
        )
    }

    @Test
    fun `浓度斜坡单调且端点为预期值`() {
        assertEquals(
            "阈值以下为 0",
            0.0,
            GroundShadow.opacityRamp(GroundShadow.MIN_SUN_UP).toDouble(),
            1e-6,
        )
        assertEquals("满浓度阈值为 1", 1.0, GroundShadow.opacityRamp(GroundShadow.FULL_OPACITY_SUN_UP).toDouble(), 1e-6)
        var previous = 0.0
        var sunUp = GroundShadow.MIN_SUN_UP
        while (sunUp <= GroundShadow.FULL_OPACITY_SUN_UP) {
            val value = GroundShadow.opacityRamp(sunUp).toDouble()
            assertTrue("斜坡必须单调不减（$sunUp ⇒ $value）", value >= previous - 1e-6)
            previous = value
            sunUp += 0.02
        }
    }

    @Test
    fun `形状比较能识别看不出来的小变化`() {
        fun shapeWith(offsetX: Double, opacity: Float = 0.5f) =
            GroundShadow.Shape(
                capsules = listOf(GroundShadow.Capsule(offsetX, 0.0, offsetX + 1.0, 0.0, 0.5)),
                opacity = opacity,
                penumbraM = 0.1,
                minXM = offsetX - 1.0,
                maxXM = offsetX + 2.0,
                minZM = -1.0,
                maxZM = 1.0,
            )
        val base = shapeWith(0.0)
        assertTrue(
            "0.1 m 位移看不出来，不该重建",
            GroundShadow.shapeAlmostEquals(base, shapeWith(0.1), 0.25, 0.02f),
        )
        assertFalse(
            "0.4 m 位移必须重建",
            GroundShadow.shapeAlmostEquals(base, shapeWith(0.4), 0.25, 0.02f),
        )
        assertFalse(
            "浓度变化 0.05 必须重建",
            GroundShadow.shapeAlmostEquals(base, shapeWith(0.0, opacity = 0.55f), 0.25, 0.02f),
        )
    }
}
