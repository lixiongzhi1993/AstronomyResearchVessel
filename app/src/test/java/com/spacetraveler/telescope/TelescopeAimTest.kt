package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * [TelescopeAim] 的 JVM 判据：θ 必须**永远落在指向锥内**，档位阶梯不许越界。
 *
 * 这些判据不依赖模拟器：方位 / 俯仰都是纯数学，错了就是"镜筒指着墙、画面还是星空"
 * 或"换档跳档"这类现场缺陷。
 */
class TelescopeAimTest {

    /** 判据：`x` 与 `y` 的夹角（弧度）。 */
    private fun angleRadians(first: DoubleVec3, second: DoubleVec3): Double {
        val dot = DoubleVec3.dot(first.normalized(), second.normalized()).coerceIn(-1.0, 1.0)
        return Math.acos(dot)
    }

    @Test
    fun `正前方瞄准得到零角度`() {
        val angles = TelescopeAim.anglesFromAim(DoubleVec3(0.0, 0.0, -1.0), 20.0)
        assertEquals(0.0, angles.yawRadians, 1e-12)
        assertEquals(0.0, angles.pitchRadians, 1e-12)
    }

    @Test
    fun `锥内的方向原样保留`() {
        val wanted = DoubleVec3(10.0, 5.0, -100.0).normalized()
        val angles = TelescopeAim.anglesFromAim(wanted, 20.0)
        // 10°/5° 的合成角约 8.4°，在 20° 锥内 ⇒ 方向不被改
        assertEquals(0.0, Math.toDegrees(angleRadians(angles.direction(), wanted)), 1e-9)
    }

    @Test
    fun `超出指向锥的方向被夹到锥面上`() {
        // 90° 偏右：远超 20° 锥 ⇒ 结果必须恰好落在 20°
        val wanted = DoubleVec3(1.0, 0.0, 0.0)
        val angles = TelescopeAim.anglesFromAim(wanted, 20.0)
        val actual = Math.toDegrees(angleRadians(angles.direction(), TelescopeAim.REST_DIRECTION))
        assertEquals("超限必须停在锥面上（不是按比例缩小）", 20.0, actual, 1e-6)
    }

    @Test
    fun `锥外的俯仰同时被机械区间夹住`() {
        // 60° 抬头、锥角 20° ⇒ 先夹锥（20°），俯仰自然落在上限内
        val angles = TelescopeAim.anglesFromAim(DoubleVec3(0.0, 1.0, 0.0), 20.0)
        assertTrue("俯仰必须在机械区间内", angles.pitchRadians <= Math.toRadians(70.0) + 1e-9)
        assertTrue("必须仍落在锥面上", Math.toRadians(19.999) <= angleRadians(angles.direction(), TelescopeAim.REST_DIRECTION))
    }

    @Test
    fun `零锥角只允许正前方`() {
        val angles = TelescopeAim.anglesFromAim(DoubleVec3(30.0, 40.0, -1.0), 0.0)
        assertEquals(0.0, Math.toDegrees(angleRadians(angles.direction(), TelescopeAim.REST_DIRECTION)), 1e-6)
    }

    @Test
    fun `零向量退回正前方`() {
        val angles = TelescopeAim.anglesFromAim(DoubleVec3.ZERO, 20.0)
        assertEquals(0.0, angles.yawRadians, 1e-12)
        assertEquals(0.0, angles.pitchRadians, 1e-12)
    }

    @Test
    fun `换档阶梯两端不越界`() {
        assertEquals(0, TelescopeAim.stepIndexAfter(0, -1))
        assertEquals(1, TelescopeAim.stepIndexAfter(0, +1))
        val last = TelescopeObservation.FIELD_STEPS_DEGREES.lastIndex
        assertEquals(last, TelescopeAim.stepIndexAfter(last, +1))
        assertEquals(last - 1, TelescopeAim.stepIndexAfter(last, -1))
        // 一次只走一档：+5 也只是一档
        assertEquals(1, TelescopeAim.stepIndexAfter(0, +5))
    }

    @Test
    fun `档位与视场倍率的对应关系`() {
        assertEquals(30.0, TelescopeAim.fieldDegreesOf(0), 1e-12)
        assertEquals(1.0, TelescopeAim.magnificationOf(0), 1e-12)
        assertEquals(0.1, TelescopeAim.fieldDegreesOf(5), 1e-12)
        assertEquals(300.0, TelescopeAim.magnificationOf(5), 1e-9)
        // 越界夹到两端
        assertEquals(30.0, TelescopeAim.fieldDegreesOf(-3), 1e-12)
        assertEquals(0.01, TelescopeAim.fieldDegreesOf(99), 1e-12)
    }

    @Test
    fun `读数里带档位与倍率`() {
        val text = TelescopeAim.describeField(4)
        assertTrue(text, text.contains("档位=4/6"))
        assertTrue(text, text.contains("视场=0.300"))
        assertTrue(text, text.contains("倍率=100.0×"))
    }

    @Test
    fun `激活半径是眼到眼杯的三分之一米`() {
        // 0.35 m 是"臂展的一半"；改它会让房间里随便一指就转望远镜
        assertEquals(0.35, TelescopeAim.ENGAGE_RADIUS_M, 1e-12)
        assertTrue("求值节流必须有界", TelescopeAim.SAMPLE_INTERVAL_SECONDS in 0.02..0.2)
        // 静止方向必须是单位向量
        assertEquals(1.0, sqrt(TelescopeAim.REST_DIRECTION.lengthSquared()), 1e-12)
        assertTrue(abs(TelescopeAim.REST_DIRECTION.z + 1.0) < 1e-12)
    }
}
