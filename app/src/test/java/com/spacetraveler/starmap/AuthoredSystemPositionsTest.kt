package com.spacetraveler.starmap

import com.spacetraveler.math.AstronomicalScale
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.SolarSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手写行星系的全局位置（2026-11-30）。
 *
 * 这里锁两件事，它们合起来才是"从具名致密天体回得了家"：
 *
 * 1. [ChartDirection.worldFromStageDirection] 是 [ChartDirection.stageDirection] 的逆
 *    —— 否则返航方向会偏一个银道旋转，船会朝错的方向跃迁；
 * 2. [AuthoredSystemPositions.of] 对 `remnant:*` 给出**等于观测距离**的长度
 *    —— 否则飞船的位置会被当成原点，返航目标永远不登记。
 */
class AuthoredSystemPositionsTest {

    /** 往返精度：Stage 方向是 Float，1e-4 ≈ 0.006°，远小于任何一次转向。 */
    private val directionTolerance = 1e-4f

    @Test
    fun `星图方向与Stage方向互为逆变换`() {
        val samples = listOf(
            Vec3(1f, 0f, 0f),
            Vec3(0f, 0f, -1f),
            Vec3(0.3f, 0.5f, -0.81f),
            Vec3(-0.66f, -0.12f, 0.74f),
        )
        for (direction in samples) {
            val unit = direction.normalized()
            val world = ChartDirection.worldFromStageDirection(unit, 1.0)
            val back = ChartDirection.stageDirection(world)
            assertEquals(unit.x, back.x, directionTolerance)
            assertEquals(unit.y, back.y, directionTolerance)
            assertEquals(unit.z, back.z, directionTolerance)
            assertEquals("距离必须原样保留", 1.0, world.lengthSquared().let { kotlin.math.sqrt(it) }, 1e-6)
        }
    }

    @Test
    fun `太阳系的位置是原点`() {
        val position = AuthoredSystemPositions.of(SolarSystem.ID)
        assertTrue("太阳系必须解析出位置", position != null)
        assertEquals(0.0, position!!.lengthLy, 1e-9)
    }

    @Test
    fun `具名致密天体的位置长度等于观测距离`() {
        val vela = CompactRemnantCatalog.remnantOf("remnant:vela-pulsar")
        assertTrue("目录里必须有船帆座脉冲星", vela != null)
        val position = AuthoredSystemPositions.of("remnant:vela-pulsar")
        assertTrue("必须解析出位置", position != null)
        // 936 ly 的观测距离要原样变成全局位置长度（容差 0.1%）
        assertEquals(vela!!.distanceLightYears, position!!.lengthLy, vela.distanceLightYears * 0.001)
        // 位置方向必须与天体自己的天球方向一致（不是它的反向）
        val expected = ChartDirection.stageDirection(
            ChartDirection.worldFromStageDirection(
                vela.direction,
                vela.distanceLightYears / AstronomicalScale.LY_PER_MPC,
            ),
        )
        assertEquals(vela.direction.x, expected.x, directionTolerance)
        assertEquals(vela.direction.y, expected.y, directionTolerance)
        assertEquals(vela.direction.z, expected.z, directionTolerance)
    }

    @Test
    fun `从脉冲星位置算出的返航方向指向太阳`() {
        val position = AuthoredSystemPositions.of("remnant:vela-pulsar")!!
        // HomeReturnTargets 用"指向原点"的方向做返航；它与天体本身的来向必须相反
        val vela = CompactRemnantCatalog.remnantOf("remnant:vela-pulsar")!!
        val home = HomeReturnTargets.of(position)
        assertTrue("离开 936 ly 必须给出返航目标", home.isNotEmpty())
        val toHome = home.first().direction
        val dot = toHome.x * vela.direction.x + toHome.y * vela.direction.y + toHome.z * vela.direction.z
        assertTrue("返航方向与天体方向必须接近反向（点积=$dot）", dot < -0.99f)
    }

    @Test
    fun `星表id与未知id不返回位置`() {
        assertNull(AuthoredSystemPositions.of(null))
        assertNull(AuthoredSystemPositions.of("chart:group/1234/g0/s0"))
        assertNull(AuthoredSystemPositions.of("remnant:not-a-real-key"))
    }

    @Test
    fun `原点容差内的位置视为在母星系里`() {
        val tiny = UniversalPosition(0.2, -0.1, 0.05)
        assertTrue(tiny.isAtOrigin())
    }
}
