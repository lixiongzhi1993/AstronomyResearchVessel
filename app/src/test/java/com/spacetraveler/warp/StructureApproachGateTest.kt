package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 停靠结构挡路闸门（[StructureApproachGate]）的行为锁。
 *
 * 三条要守的东西：
 * 1. **锥内挡住**（60° 全角 / 30° 半角），锥外放行；
 * 2. **回滞**：锁住之后要转到 33° 才放行，不能在 30° 边界上抖；
 * 3. **锁了目标就放行** —— 结构是终点，任何可锁目标都在它之外 / 背后。
 */
class StructureApproachGateTest {

    /** 船头方向（Stage −Z）与"结构正前方"共用同一个向量。 */
    private val forward = Vec3(0f, 0f, -1f)

    /**
     * 造一个与船头成 [angleDeg] 夹角的单位方向（绕 Y 轴偏航）。
     *
     * 用偏航是因为舱内视角最常做的就是这个动作；几何上等价于任意平面内的旋转。
     */
    private fun directionAt(angleDeg: Float): Vec3 {
        val radians = Math.toRadians(angleDeg.toDouble())
        return Vec3(
            x = -kotlin.math.sin(radians).toFloat(),
            y = 0f,
            z = -kotlin.math.cos(radians).toFloat(),
        )
    }

    @Test
    fun `正对结构时挡住`() {
        assertTrue(
            StructureApproachGate.blocks(forward, forward, latched = false, hasLockedTarget = false),
        )
    }

    @Test
    fun `锥内 29 度挡住 锥外 31 度放行`() {
        assertTrue(
            "29° 仍在 30° 半角内",
            StructureApproachGate.blocks(directionAt(29f), forward, latched = false, hasLockedTarget = false),
        )
        assertFalse(
            "31° 已经在 30° 半角外",
            StructureApproachGate.blocks(directionAt(31f), forward, latched = false, hasLockedTarget = false),
        )
    }

    @Test
    fun `锥角就是停靠构图的半角`() {
        assertEquals("半角必须是 60° 全角的一半", 30f, StructureApproachGate.CONE_HALF_ANGLE_DEG, 1e-6f)
    }

    @Test
    fun `锁存后要转到放行角才解除`() {
        // 已经挡住（锁存）时，31° 仍在 33° 放行角内 ⇒ 继续挡住
        assertTrue(
            "锁存期间 31° 不该放行（否则边界会抖）",
            StructureApproachGate.blocks(directionAt(31f), forward, latched = true, hasLockedTarget = false),
        )
        assertFalse(
            "34° 已越过放行角",
            StructureApproachGate.blocks(directionAt(34f), forward, latched = true, hasLockedTarget = false),
        )
    }

    @Test
    fun `锁了目标就放行`() {
        // 目标在结构背后：玩家已经明确说"我要去那儿"，挡路闸门必须让路
        assertFalse(
            StructureApproachGate.blocks(forward, forward, latched = true, hasLockedTarget = true),
        )
    }

    @Test
    fun `背对结构放行`() {
        assertFalse(
            StructureApproachGate.blocks(directionAt(180f), forward, latched = false, hasLockedTarget = false),
        )
    }

    @Test
    fun `方向退化时按没对准处理`() {
        // 零向量 / 非有限值都拿不到可信夹角：判成"没对准"是最保守的一侧
        assertFalse(
            StructureApproachGate.blocks(Vec3.ZERO, forward, latched = false, hasLockedTarget = false),
        )
        assertFalse(
            StructureApproachGate.blocks(
                Vec3(Float.NaN, 0f, 0f),
                forward,
                latched = false,
                hasLockedTarget = false,
            ),
        )
        assertEquals(
            "退化方向返回 180°",
            180f,
            StructureApproachGate.angleDegrees(Vec3.ZERO, forward),
            1e-6f,
        )
    }

    @Test
    fun `夹角按方向而不是长度算`() {
        // 同一方向但长度不同，夹角必须一样（跃迁时位移量级到 1e23 米，不能受长度影响）
        assertEquals(
            0f,
            StructureApproachGate.angleDegrees(forward, forward * 1.0e20f),
            1e-3f,
        )
        assertEquals(
            90f,
            StructureApproachGate.angleDegrees(Vec3.RIGHT, forward),
            1e-3f,
        )
    }
}
