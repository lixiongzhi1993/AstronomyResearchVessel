package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SurfaceQuadCoverage] 的几何判据（ADR-0026）。
 *
 * 锁的是"什么时候允许不透明的逐像素四边形接管"这条判断 —— 它错了会有两种可见后果：
 * 判早了窗外星空被画成一片假大气，判晚了球面代理的顶点色斑块留在大角径段。
 */
class SurfaceQuadCoverageTest {

    /** 产品舷窗：1.2 × 0.8 m（半尺寸 0.6 / 0.4），窗心在 −Z 方向 4.2 m，眼睛在原点。 */
    private fun productWindow(): WindowViewport = WindowViewport(
        centerM = DoubleVec3(0.0, 0.0, -4.2),
        rightAxis = DoubleVec3(1.0, 0.0, 0.0),
        upAxis = DoubleVec3(0.0, 1.0, 0.0),
        // `normalAxis` 指向房间内侧：窗外 = −Z
        normalAxis = DoubleVec3(0.0, 0.0, 1.0),
        halfWidthM = 0.6,
        halfHeightM = 0.4,
    )

    private val eye = DoubleVec3.ZERO

    @Test
    fun 正对窗心的窗角等于对角半尺寸的反正切() {
        // atan(hypot(0.6, 0.4) / 4.2) = 9.7448°
        val degrees = SurfaceQuadCoverage.maxWindowAngleDeg(productWindow(), eye)
        assertEquals(9.7448, degrees, 0.01)
    }

    @Test
    fun 正对的天体所需半角是窗角加余量() {
        val window = productWindow()
        val offAxis = SurfaceQuadCoverage.offAxisDeg(window, DoubleVec3(0.0, 0.0, -1.0))
        assertEquals(0.0, offAxis, 1e-6)
        val required = SurfaceQuadCoverage.requiredHalfAngleDeg(offAxis, SurfaceQuadCoverage.maxWindowAngleDeg(window, eye))
        assertEquals(10.2448, required, 0.01)
    }

    @Test
    fun 圆面没铺满窗就不许接管_否则窗角会露出假大气() {
        val window = productWindow()
        val corner = SurfaceQuadCoverage.maxWindowAngleDeg(window, eye)
        // 12° 的天体居中时刚好盖住（产品窗），偏出 6° 就盖不住 —— 窗角会露出背景
        assertTrue(SurfaceQuadCoverage.covers(offAxisDeg = 0.0, windowAngleDeg = corner, halfAngleDegrees = 12.0))
        assertFalse(SurfaceQuadCoverage.covers(offAxisDeg = 6.0, windowAngleDeg = corner, halfAngleDegrees = 12.0))
        assertTrue(SurfaceQuadCoverage.covers(offAxisDeg = 6.0, windowAngleDeg = corner, halfAngleDegrees = 17.0))
    }

    @Test
    fun 偏心角由窗法线与天体方向决定() {
        val window = productWindow()
        // 天体方向偏出窗外法线 90°（贴着窗面方向）：任何有限圆面都盖不满
        val sideways = SurfaceQuadCoverage.offAxisDeg(window, DoubleVec3(1.0, 0.0, 0.0))
        assertEquals(90.0, sideways, 1e-6)
        assertFalse(
            SurfaceQuadCoverage.covers(
                offAxisDeg = sideways,
                windowAngleDeg = SurfaceQuadCoverage.maxWindowAngleDeg(window, eye),
                halfAngleDegrees = 60.0,
            ),
        )
    }

    @Test
    fun 眼睛落在窗面上时节角退化到_90_度_永不接管() {
        // 眼与窗心重合 ⇒ 窗角与法线成 90°，所需半角 ≈ 90.5° ⇒ 任何真实天体都盖不满
        val window = productWindow()
        val atWindow = SurfaceQuadCoverage.maxWindowAngleDeg(window, DoubleVec3(0.0, 0.0, -4.2))
        assertEquals(90.0, atWindow, 1e-6)
        assertFalse(
            SurfaceQuadCoverage.covers(
                offAxisDeg = 0.0,
                windowAngleDeg = atWindow,
                halfAngleDegrees = 85.0,
            ),
        )
    }
}
