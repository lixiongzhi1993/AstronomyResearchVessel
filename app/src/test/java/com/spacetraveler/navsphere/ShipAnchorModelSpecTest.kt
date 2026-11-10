package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 锚点模型（GLB）朝向与尺度的锁。
 *
 * 这两条换算一旦写反，表现是"模型倒着飞 / 侧躺着 / 大得像真船"，
 * 而模拟器上只看得出"怪"、看不出是哪一步错的。所以：
 *
 * 1. 机头 `+X` 必须落到船体 `−Z`（不是 `+Z`，那是最常见的符号错）；
 * 2. 在任意船体姿态下，机头方向都必须等于 `Δ·(−Z)`（修正必须是**右乘**）；
 * 3. 上方向不能被修正带歪（模型不能侧躺）；
 * 4. 缩放后全长必须等于目标尺寸。
 */
class ShipAnchorModelSpecTest {

    /** 逐分量比较方向向量，容差 1e-4（覆盖归一化带来的浮点误差）。 */
    private fun assertDirection(expected: Vec3, actual: Vec3, message: String) {
        assertEquals(message, expected.x, actual.x, 1e-4f)
        assertEquals(message, expected.y, actual.y, 1e-4f)
        assertEquals(message, expected.z, actual.z, 1e-4f)
    }

    @Test
    fun `修正把模型机头 +X 转到船体正前 -Z`() {
        val attitude = ShipAnchorModelSpec.attitudeFor(FlightQuat.IDENTITY)
        val nose = attitude.rotate(ShipAnchorModelSpec.MODEL_NOSE_LOCAL)
        assertDirection(Vec3(0f, 0f, -1f), nose, "机头必须朝 −Z（朝 +Z 就是倒着飞）")
    }

    @Test
    fun `修正不会把模型上方向带歪`() {
        val attitude = ShipAnchorModelSpec.attitudeFor(FlightQuat.IDENTITY)
        val up = attitude.rotate(Vec3.UP)
        assertDirection(Vec3.UP, up, "只绕 Y 转，上方向应保持 +Y")
    }

    @Test
    fun `任意船体姿态下机头都等于姿态乘正前`() {
        val attitudes =
            listOf(
                FlightQuat.IDENTITY,
                // 绕 Y 右转 30°
                FlightQuat.fromAxisAngle(Vec3.UP, (30.0 * PI / 180.0).toFloat()),
                // 抬头 20° + 右转 45°
                FlightQuat.fromLocalEuler(
                    yawRadians = (45.0 * PI / 180.0).toFloat(),
                    pitchRadians = (20.0 * PI / 180.0).toFloat(),
                    rollRadians = 0f,
                ),
                // 带滚转的复合姿态
                FlightQuat.fromLocalEuler(
                    yawRadians = (-70.0 * PI / 180.0).toFloat(),
                    pitchRadians = (-15.0 * PI / 180.0).toFloat(),
                    rollRadians = (40.0 * PI / 180.0).toFloat(),
                ),
            )
        attitudes.forEach { attitude ->
            val composed = ShipAnchorModelSpec.attitudeFor(attitude)
            val nose = composed.rotate(ShipAnchorModelSpec.MODEL_NOSE_LOCAL)
            val expected = attitude.rotate(ShipAnchorModelSpec.SHIP_FORWARD_LOCAL)
            assertDirection(expected, nose, "姿态 $attitude 下机头应等于 Δ·(−Z)")
        }
    }

    @Test
    fun `缩放后全长等于设计尺寸`() {
        val length = ShipAnchorModelSpec.MODEL_LENGTH_M * ShipAnchorModelSpec.uniformScale()
        assertEquals(ShipAnchorModelSpec.TARGET_LENGTH_M, length, 1e-5f)
    }

    @Test
    fun `目标尺寸仍在设计口径的十厘米量级`() {
        // 防止有人顺手把它改成 1 m（模型原始尺寸）或 1 m 级整机：
        // 5 cm 以下读不出朝向，50 cm 以上会挡住球面标注。
        // 2026-11-06 起是 9.5 cm（19 cm 的一半；包围盒体积 1/8）。
        assertTrue(ShipAnchorModelSpec.TARGET_LENGTH_M in 0.05f..0.5f)
        assertEquals(0.095f, ShipAnchorModelSpec.TARGET_LENGTH_M, 1e-6f)
    }

    @Test
    fun `三维长度减半后包围盒体积是原来的八分之一`() {
        // 边界条件：等比缩放 ⇒ 体积按 scale³ 走。19 cm → 9.5 cm 恰好 1/8。
        val ratio = ShipAnchorModelSpec.TARGET_LENGTH_M / 0.19f
        assertEquals(0.5f, ratio, 1e-6f)
        assertEquals(0.125f, ratio * ratio * ratio, 1e-6f)
    }
}
