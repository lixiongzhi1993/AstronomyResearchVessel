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

    @Test
    fun `站在光柱轴上时强度为零`() {
        // 出舱瞬间：锚点就钉在脚下，光柱落点与相机轴心重合 ⇒ 整屏会被加法圆柱顶亮
        assertEquals(0f, LightPillar.beaconIntensity(0.0), 0f)
        assertEquals(0f, LightPillar.beaconIntensity(LightPillar.BEACON_INSIDE_RADIUS_M), 0f)
    }

    @Test
    fun `走到内圈外一点时强度仍是零`() {
        // 内圈含 0.10 m 余量：眼位在圆柱内壁附近时依然不该画
        assertTrue(LightPillar.beaconIntensity(LightPillar.RADIUS_M + 0.05) < 0.001f)
    }

    @Test
    fun `过渡段单调递增`() {
        var previous = 0f
        var distance = LightPillar.BEACON_INSIDE_RADIUS_M
        while (distance < LightPillar.BEACON_FULL_RADIUS_M) {
            val intensity = LightPillar.beaconIntensity(distance)
            assertTrue("距离 ${distance}m 处强度回退了：$intensity < $previous", intensity >= previous)
            previous = intensity
            distance += 0.01
        }
    }

    @Test
    fun `超过全强度距离后按原色画`() {
        assertEquals(1f, LightPillar.beaconIntensity(LightPillar.BEACON_FULL_RADIUS_M), 0f)
        assertEquals(1f, LightPillar.beaconIntensity(5.0), 0f)
        assertEquals(1f, LightPillar.beaconIntensity(Double.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun `非有限距离按原色处理`() {
        // 坏数据（NaN）不应该把光柱整根吞掉：宁可亮一点，也要能看见"可以从这里回去"
        assertEquals(1f, LightPillar.beaconIntensity(Double.NaN), 0f)
    }

    @Test
    fun `过渡段中点约等于半强度`() {
        val mid = (LightPillar.BEACON_INSIDE_RADIUS_M + LightPillar.BEACON_FULL_RADIUS_M) / 2.0
        // smoothstep 在 t = 0.5 处正好 0.5
        assertEquals(0.5f, LightPillar.beaconIntensity(mid), 1e-6f)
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
