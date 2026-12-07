package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.asin

/**
 * [TelescopeObservation]：放大语义与像面尺度的纯函数锁（方案 §5.3 / §5.4 表 D）。
 *
 * 0.1° 档的 `0.703″/px`、`Airy ≈ 1.03 px`、`M = 300` 是三条互相独立的锚点：
 * 任何一条被改都会立刻暴露"口径 / 像面尺寸 / 前移公式"之一被动了。
 */
class TelescopeObservationTest {

    private val forward = DoubleVec3(0.0, 0.0, -1.0)

    @Test
    fun `基准档是三十度一倍且相机在目镜处`() {
        val observation = TelescopeObservation(forward, 30.0, 0.730)
        assertEquals(1.0, observation.magnification, 1e-12)
        // 1× = 虚拟相机在目镜处：目镜在俯仰轴后方 0.147 m，所以到窗面是 d + 0.147
        assertEquals(0.730 + TelescopeObservation.EYEPIECE_SETBACK_M, observation.virtualDistanceM, 1e-12)
        assertEquals(6.5, observation.limitingMagnitude, 1e-12)
        assertFalse(observation.isSaturated)
    }

    @Test
    fun `零点一度档是三百倍且贴住衍射极限`() {
        val observation = TelescopeObservation(forward, 0.1, 0.730)
        assertEquals(300.0, observation.magnification, 1e-12)
        assertEquals((0.730 + TelescopeObservation.EYEPIECE_SETBACK_M) / 300.0, observation.virtualDistanceM, 1e-15)
        // 512 px / 0.1° = 0.703125″/px
        assertEquals(0.703125, observation.arcSecondsPerPixel, 1e-12)
        assertEquals(1.0353, observation.airyRadiusPx, 1e-3)
        assertEquals(1.0, observation.airyDiameterPx / 2.0 / observation.airyRadiusPx, 1e-12)
        assertFalse("0.1° 是极限档，不属于空放大", observation.isSaturated)
    }

    @Test
    fun `零点零一度档进入空放大且 Airy 半径约十点四像素`() {
        val observation = TelescopeObservation(forward, 0.01, 0.730)
        assertEquals(3000.0, observation.magnification, 1e-12)
        assertEquals(10.353, observation.airyRadiusPx, 1e-2)
        assertTrue(observation.isSaturated)
    }

    @Test
    fun `视半角等于物理半角乘倍率`() {
        val observation = TelescopeObservation(forward, 1.0, 0.730)
        val bodyRadius = 0.0005 // 0.5 mm
        val expected = Math.toDegrees(asin(bodyRadius / observation.virtualDistanceM))
        assertEquals(expected, observation.imageHalfAngleDegrees(bodyRadius), 1e-9)
    }

    @Test
    fun `相机穿进天体时视半角铺满画面`() {
        // F = 0.01° ⇒ d_v = 0.002433 m；0.03 m 半径的天体已经把相机包在里面
        val observation = TelescopeObservation(forward, 0.01, 0.730)
        assertTrue(observation.isInsideBody(0.03))
        assertEquals(90.0, observation.imageHalfAngleDegrees(0.03), 0.0)
    }

    @Test
    fun `轴零向量退回正前方`() {
        val observation = TelescopeObservation(DoubleVec3.ZERO, 1.0, 0.730)
        assertEquals(-1.0, observation.unitAxis.z, 1e-12)
    }

    @Test
    fun `视场超出档位区间直接拒绝`() {
        assertThrows(IllegalArgumentException::class.java) {
            TelescopeObservation(forward, 0.001, 0.730)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TelescopeObservation(forward, 31.0, 0.730)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TelescopeObservation(forward, 1.0, 0.0)
        }
    }
}
