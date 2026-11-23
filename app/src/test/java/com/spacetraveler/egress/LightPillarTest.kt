package com.spacetraveler.egress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LightPillar] 的几何口径。
 *
 * 这一组用例锁的是"光柱到底从哪打到哪"，不是渲染：
 * 长度算错时模拟器上表现为光柱插进地面 / 悬在半空，肉眼可见但很难追到是哪一步算的。
 */
class LightPillarTest {

    @Test
    fun `平整地表时长度等于出舱口世界高度减去地形接触面`() {
        val contactY = 100.0
        val originY = contactY + 0.222845 // 与 ShipLandingGear 的最低接地点一致
        val span = spanOrFail(hatchLocalYM = 4.4634, shipOriginWorldYM = originY, bottomWorldYM = contactY)
        assertEquals(4.686245, span.lengthM, 1e-6)
        assertEquals(104.686245, span.topWorldYM, 1e-6)
        assertEquals(100.0, span.bottomWorldYM, 1e-6)
    }

    @Test
    fun `圆柱中心在出舱口与地面之间`() {
        val span = spanOrFail(hatchLocalYM = 4.4634, shipOriginWorldYM = 10.222845, bottomWorldYM = 10.0)
        // 中心 = 出舱口局部 Y − 长度 / 2
        assertEquals(4.4634 - span.lengthM / 2.0, span.centerLocalYM, 1e-9)
        assertTrue(span.centerLocalYM < 4.4634)
        assertTrue(span.centerLocalYM > 0.0)
    }

    @Test
    fun `落点地形抬高时光柱变短`() {
        val flat = spanOrFail(hatchLocalYM = 4.4634, shipOriginWorldYM = 10.222845, bottomWorldYM = 10.0)
        val slope = spanOrFail(hatchLocalYM = 4.4634, shipOriginWorldYM = 10.222845, bottomWorldYM = 10.5)
        assertEquals(0.5, flat.lengthM - slope.lengthM, 1e-9)
    }

    @Test
    fun `地形高于出舱口时不出光柱`() {
        assertNull(LightPillar.span(hatchLocalYM = 4.4634, shipOriginWorldYM = 10.222845, bottomWorldYM = 15.0))
    }

    @Test
    fun `长度低于最小可见值时不出光柱`() {
        val originY = 10.222845
        val hatchY = 4.4634
        val top = originY + hatchY
        assertNull(LightPillar.span(hatchY, originY, top - LightPillar.MIN_VISIBLE_LENGTH_M * 0.5))
        val exactlyMin = spanOrFail(hatchY, originY, top - LightPillar.MIN_VISIBLE_LENGTH_M)
        assertEquals(LightPillar.MIN_VISIBLE_LENGTH_M, exactlyMin.lengthM, 1e-9)
    }

    @Test
    fun `非有限输入不产生跨度`() {
        assertNull(LightPillar.span(Double.NaN, 0.0, 0.0))
        assertNull(LightPillar.span(1.0, Double.POSITIVE_INFINITY, 0.0))
        assertNull(LightPillar.span(1.0, 0.0, Double.NaN))
    }

    @Test
    fun `日志行包含槽位与两端世界高度`() {
        val span = spanOrFail(hatchLocalYM = 4.4634, shipOriginWorldYM = 10.222845, bottomWorldYM = 10.0)
        val line = LightPillar.spanLogLine(slot = 1, span = span)
        assertTrue(line.contains("槽位=1"))
        assertTrue(line.contains("长度=4.69m"))
        assertTrue(line.contains("顶=+14.686"))
        assertTrue(line.contains("底=+10.000"))
    }

    /** `requireNotNull` 而不是 JUnit 的 `assertNotNull`：后者不返回非空值，拿不到后续断言的对象。 */
    private fun spanOrFail(
        hatchLocalYM: Double,
        shipOriginWorldYM: Double,
        bottomWorldYM: Double,
    ): LightPillarSpan =
        requireNotNull(
            LightPillar.span(hatchLocalYM, shipOriginWorldYM, bottomWorldYM),
        ) { "期望有光柱跨度，实际为 null（hatch=$hatchLocalYM origin=$shipOriginWorldYM bottom=$bottomWorldYM）" }
}
