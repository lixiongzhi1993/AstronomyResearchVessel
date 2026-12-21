package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.universe.adapter.celestialDirection
import com.spacetraveler.universe.galacticToEquatorialDirection
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [galacticToEquatorialDirection] 的自检。
 *
 * 校验办法不是"再抄一遍公式"，而是拿**已知的天体位置**当标尺：
 *
 * - 银心（l=0°, b=0°）：人马 A*，RA ≈ 17h45m40s、Dec ≈ −28°56′（ICRS）
 * - 北银极（b=+90°）：RA ≈ 12h51m26s、Dec ≈ +27°07′
 * - 反银心（l=180°, b=0°）：RA ≈ 5h46m、Dec ≈ +28°56′
 *
 * 这三个点把公式的三个常数（北银极赤经/赤纬、北天极银经）全约束住了：
 * 任何一个常数写错，至少有一个点会偏出去。
 */
class GalacticAimTest {

    /** 容忍 0.02 rad ≈ 1.1°：常数取的是 J2000 值，银心用 ICRS 近似，本来就差几十角分。 */
    private val tolerance = 0.02f

    @Test
    fun `银心方向与已知赤经赤纬一致`() {
        assertDirectionClose(
            actual = galacticToEquatorialDirection(galacticLongitudeDeg = 0f, galacticLatitudeDeg = 0f),
            expectedRightAscensionHours = 17.7611f,
            expectedDeclinationDegrees = -28.9362f,
            label = "银心",
        )
    }

    @Test
    fun `北银极方向与已知赤经赤纬一致`() {
        assertDirectionClose(
            actual = galacticToEquatorialDirection(galacticLongitudeDeg = 0f, galacticLatitudeDeg = 90f),
            expectedRightAscensionHours = 12.8570f,
            expectedDeclinationDegrees = 27.1283f,
            label = "北银极",
        )
    }

    @Test
    fun `反银心方向与已知赤经赤纬一致`() {
        assertDirectionClose(
            actual = galacticToEquatorialDirection(galacticLongitudeDeg = 180f, galacticLatitudeDeg = 0f),
            expectedRightAscensionHours = 5.7627f,
            expectedDeclinationDegrees = 28.9362f,
            label = "反银心",
        )
    }

    @Test
    fun `银纬偏移只改变赤纬方向的分量`() {
        val onPlane = galacticToEquatorialDirection(galacticLongitudeDeg = 0f, galacticLatitudeDeg = 0f)
        val south = galacticToEquatorialDirection(galacticLongitudeDeg = 0f, galacticLatitudeDeg = -3f)
        // 两者夹角应约等于 3° = 0.0524 rad
        val angle = kotlin.math.acos(
            (Vec3.dot(onPlane.normalized(), south.normalized())).coerceIn(-1f, 1f),
        )
        assertEquals("偏 -3° 后的角距", 0.0524f, angle, 0.002f)
    }

    private fun assertDirectionClose(
        actual: Vec3,
        expectedRightAscensionHours: Float,
        expectedDeclinationDegrees: Float,
        label: String,
    ) {
        // `celestialDirection` 在星点 mesh 的适配层里返回 SDK 类型，这里转成 Vec3 再比 ——
        // 领域单测不直接依赖 SDK 的向量类，换 SDK 版本不会把这条测试带坏。
        val expected = celestialDirection(expectedRightAscensionHours, expectedDeclinationDegrees).toVec3()
        val angle = kotlin.math.acos(
            (Vec3.dot(actual.normalized(), expected.normalized())).coerceIn(-1f, 1f),
        )
        assertEquals("$label 的方向角偏差（弧度）", 0f, angle, tolerance)
        // 单位向量：长度偏差大于 1e-3 说明 normalize 走了退化分支
        assertEquals("$label 单位向量长度", 1f, actual.length(), 1e-3f)
        assert(abs(angle) <= tolerance)
    }
}
