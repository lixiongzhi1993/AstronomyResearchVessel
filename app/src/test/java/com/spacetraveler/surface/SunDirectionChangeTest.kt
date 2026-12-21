package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住 BUG-0169 的判据：**同一个太阳方向必须判成没变**（否则每帧重写 36 个 uniform），
 * **改过相位必须判成变了**（否则画面按旧太阳着色且没有任何提示）。
 */
class SunDirectionChangeTest {

    @Test
    fun `完全相同的方向必须判成没变`() {
        val sun = DoubleVec3(0.3, 0.5, -0.8).normalized()
        assertTrue(SunDirectionChange.isSame(sun, sun))
    }

    @Test
    fun `末位浮点抖动必须判成没变`() {
        // 模拟 `sunDirectionOf` 每帧重算：同一方向的相邻两次结果只差 1 ulp 级。
        val base = DoubleVec3(0.3, 0.5, -0.8).normalized()
        val jittered = DoubleVec3(base.x * (1.0 + 1e-15), base.y * (1.0 - 1e-15), base.z).normalized()
        assertTrue(SunDirectionChange.isSame(base, jittered))
    }

    @Test
    fun `长度不为 1 的同一方向也必须判成没变`() {
        val unit = DoubleVec3(0.0, 1.0, 0.0)
        assertTrue(SunDirectionChange.isSame(unit * 7.5, unit * 0.25))
    }

    @Test
    fun `sun phase 改 1 度必须判成变了`() {
        val before = DoubleVec3(0.0, 0.0, 1.0)
        val after = DoubleVec3(sin(Math.toRadians(1.0)), 0.0, cos(Math.toRadians(1.0)))
        assertFalse(SunDirectionChange.isSame(before, after))
    }

    @Test
    fun `反向太阳必须判成变了`() {
        val day = DoubleVec3(0.0, 1.0, 0.0)
        assertFalse(SunDirectionChange.isSame(day, -day))
    }

    @Test
    fun `退化输入必须判成变了`() {
        val sun = DoubleVec3(0.0, 1.0, 0.0)
        assertFalse(SunDirectionChange.isSame(DoubleVec3.ZERO, sun))
        assertFalse(SunDirectionChange.isSame(sun, DoubleVec3.ZERO))
    }
}
