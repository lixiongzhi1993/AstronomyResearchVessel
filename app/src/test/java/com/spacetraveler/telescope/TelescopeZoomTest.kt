package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeZoom]：连续对数倍率的纯函数锁。
 *
 * 钉住四条用户口径（2026-12-02）：
 * 1. 最小倍率 1× = 虚拟相机站在目镜处，视场 30°；
 * 2. 最大 3000×，视场 0.01°；
 * 3. 中间按**对数**映射（右侧刻度是等分的，所以每格的倍率比相同）；
 * 4. 越界与非有限输入一律夹住，不产生 NaN。
 */
class TelescopeZoomTest {

    @Test
    fun `零刻度是最小倍率与最大视场`() {
        assertEquals(1.0, TelescopeZoom.magnificationOf(0.0), 1e-12)
        assertEquals(30.0, TelescopeZoom.fieldDegreesOf(0.0), 1e-12)
    }

    @Test
    fun `满刻度是三千倍与最小视场`() {
        assertEquals(3000.0, TelescopeZoom.magnificationOf(1.0), 1e-9)
        assertEquals(0.01, TelescopeZoom.fieldDegreesOf(1.0), 1e-12)
    }

    @Test
    fun `中点是几何平均倍率`() {
        // 对数刻度的中点：M = sqrt(1 × 3000) ≈ 54.77，视场 ≈ 0.5477°
        val expected = kotlin.math.sqrt(3000.0)
        assertEquals(expected, TelescopeZoom.magnificationOf(0.5), 1e-9)
        assertEquals(30.0 / expected, TelescopeZoom.fieldDegreesOf(0.5), 1e-9)
    }

    @Test
    fun `倍率与刻度可往返`() {
        listOf(0.0, 0.1, 0.33, 0.5, 0.77, 1.0).forEach { fraction ->
            val magnification = TelescopeZoom.magnificationOf(fraction)
            assertEquals(fraction, TelescopeZoom.fractionOfMagnification(magnification), 1e-12)
        }
    }

    @Test
    fun `视场与刻度可往返`() {
        listOf(30.0, 10.0, 3.0, 1.0, 0.3, 0.1, 0.01).forEach { field ->
            val fraction = TelescopeZoom.fractionOfFieldDegrees(field)
            assertEquals(field, TelescopeZoom.fieldDegreesOf(fraction), 1e-9)
        }
    }

    @Test
    fun `每格倍率比相同`() {
        // 对数刻度的核心性质：相邻 0.1 刻度的倍率比是常数（≈ 2.24×）
        val ratio = TelescopeZoom.magnificationOf(0.2) / TelescopeZoom.magnificationOf(0.1)
        listOf(0.3, 0.5, 0.8).forEach { fraction ->
            val next = TelescopeZoom.magnificationOf(fraction + 0.1) / TelescopeZoom.magnificationOf(fraction)
            assertEquals(ratio, next, 1e-9)
        }
    }

    @Test
    fun `越界与非有限输入被夹住`() {
        assertEquals(1.0, TelescopeZoom.magnificationOf(-3.0), 1e-12)
        assertEquals(3000.0, TelescopeZoom.magnificationOf(9.0), 1e-9)
        assertEquals(0.0, TelescopeZoom.clampFraction(Double.NaN), 1e-12)
        assertEquals(0.0, TelescopeZoom.fractionOfMagnification(Double.NaN), 1e-12)
        assertEquals(0.0, TelescopeZoom.fractionOfMagnification(-5.0), 1e-12)
        assertTrue(TelescopeZoom.fieldDegreesOf(Double.NaN).isFinite())
    }

    @Test
    fun `倍率公式是三千的分数次幂`() {
        // 刻度 f 处的倍率 = 3000^f：把 f=0.25 手算成 3000^0.25
        assertEquals(Math.pow(3000.0, 0.25), TelescopeZoom.magnificationOf(0.25), 1e-9)
    }
}
