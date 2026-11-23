package com.spacetraveler.flight

import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.universe.BlackHoleTestSystem
import com.spacetraveler.universe.SolarSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierTransition
import com.spacetraveler.drive.TierController

/**
 * 行星系超巡区间按系尺度定标的回归锁（2026-11-18 负责人需求）。
 *
 * 锁三件事：
 *
 * 1. **10 分钟规则**：`直径 ÷ 本系上限 = 600 s`（未被上下限夹住时）；
 * 2. **小系必须慢下来**：黑洞测试系（4 AU 直径）的上限远低于默认 200c；
 * 3. **虚空不变**：不在任何行星系里时区间与写死时代逐位相同。
 *
 * 数值依据见 `SystemCruiseBand` 的类注释；这里的期望值都是**独立算出来**的
 * （`直径 ÷ 600 s`），不是把实现里的常量抄一遍。
 */
class SystemCruiseBandTest {

    /** 1 AU 的公里数（IAU 2012 定义值）；与实现各写一份，靠 [口径一致] 那条锁住。 */
    private val kilometersPerAu = 149_597_870.7

    @Test
    fun `虚空区间就是写死时代的区间`() {
        assertEquals(
            ThrottleTier.SUPERCRUISE.speedBandKmPerSecond(),
            SystemCruiseBand.DEFAULT,
        )
        assertEquals(
            ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND,
            SystemCruiseBand.DEFAULT.max,
            0.0,
        )
    }

    @Test
    fun `直径飞行十分钟`() {
        // 三个尺度都落在"未被夹住"的区间里：4 AU / 20 AU / 135.56 AU
        listOf(4.0, 20.0, 135.56).forEach { spanAu ->
            val band = SystemCruiseBand.forSpanAu(spanAu)
            val seconds = SystemCruiseBand.transitSeconds(spanAu, band)
            assertEquals("直径 ${spanAu}AU 的横穿用时应为 600 s", 600.0, seconds, 1e-6)
        }
    }

    @Test
    fun `太阳系上限约一百一十三倍光速`() {
        val spanAu = SystemCruiseBand.spanAuOf(SolarSystem.SYSTEM)
        // 太阳系最外侧是阋神星 67.78 AU ⇒ 直径 135.56 AU
        assertEquals(135.56, spanAu, 0.01)
        val band = SystemCruiseBand.forSystem(SolarSystem.SYSTEM)
        val c = band.max / ThrottleTier.LIGHT_SPEED_KM_PER_SECOND
        assertEquals("135.56 AU ÷ 600 s 应约 112.7c", 112.7, c, 0.5)
        assertTrue("必须低于默认 200.1c（否则定标没生效）", band.max < SystemCruiseBand.DEFAULT.max)
    }

    @Test
    fun `黑洞测试系用伴生天体算直径`() {
        val system = BlackHoleTestSystem.SYSTEM
        assertEquals("没有行星，必须靠伴生天体的 2.0 AU", 2.0, system.outermostSemiMajorAxisAu, 1e-12)
        assertEquals(4.0, SystemCruiseBand.spanAuOf(system), 1e-12)
        val band = SystemCruiseBand.forSystem(system)
        assertEquals(600.0, SystemCruiseBand.transitSeconds(4.0, band), 1e-6)
        val c = band.max / ThrottleTier.LIGHT_SPEED_KM_PER_SECOND
        // 4 AU ÷ 600 s = 9.966×10^5 km/s ≈ 3.32c
        assertEquals(3.32, c, 0.02)
        assertTrue("比默认上限小两个数量级", band.max < SystemCruiseBand.DEFAULT.max / 50.0)
    }

    @Test
    fun `超大系顶到默认上限`() {
        // 临界直径 = 200.1c × 600 s ÷ 1 AU ≈ 240.6 AU；比它更大时一律停在产品红线
        assertEquals(
            ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND,
            SystemCruiseBand.forSpanAu(250.0).max,
            1e-9,
        )
        assertEquals(SystemCruiseBand.DEFAULT, SystemCruiseBand.forSpanAu(10_000.0))
    }

    @Test
    fun `极小系有十倍的兜底`() {
        val band = SystemCruiseBand.forSpanAu(0.001)
        assertEquals(
            ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND * 10.0,
            band.max,
            1e-9,
        )
        assertEquals(10.0, band.ratio, 1e-9)
    }

    @Test
    fun `下限不随系大小变化`() {
        listOf(0.02, 1.0, 4.0, 135.56, 240.0, 10_000.0).forEach { spanAu ->
            assertEquals(
                "下限是产品值 0.001c，不参与定标",
                ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND,
                SystemCruiseBand.forSpanAu(spanAu).min,
                0.0,
            )
        }
    }

    @Test
    fun `上限随直径单调不减`() {
        var previous = 0.0
        listOf(0.05, 0.5, 2.0, 4.0, 20.0, 100.0, 135.56, 240.0, 1_000.0).forEach { spanAu ->
            val max = SystemCruiseBand.forSpanAu(spanAu).max
            assertTrue("直径 $spanAu 的上限($max)不得低于前一个($previous)", max >= previous - 1e-9)
            previous = max
        }
    }

    @Test
    fun `非法尺度退回默认`() {
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach {
            assertEquals("scale=$it 时必须退回虚空区间", SystemCruiseBand.DEFAULT, SystemCruiseBand.forSpanAu(it))
        }
        assertTrue("非法尺度算不出用时", SystemCruiseBand.transitSeconds(0.0, SystemCruiseBand.DEFAULT).isNaN())
    }

    @Test
    fun `口径一致`() {
        // 实现里那份 KILOMETERS_PER_AU 必须与"超巡积分用的 AU/s"是同一个换算：
        // 1 AU = c ÷ AU_PER_SECOND_AT_C
        val derived = ThrottleTier.LIGHT_SPEED_KM_PER_SECOND / SystemCruiseState.AU_PER_SECOND_AT_C
        assertEquals(kilometersPerAu, derived, 1.0)
    }

    // ---- 接线：杆位解释 / 升档门槛都必须跟着定标区间走 ----

    @Test
    fun `杆推到顶给出本系上限而不是两百倍光速`() {
        val band = SystemCruiseBand.forSpanAu(4.0)
        val state = FlightInputState()
        state.setTier(ThrottleTier.SUPERCRUISE)
        state.setSupercruiseBand(band)
        state.setThrottleLever(1f)
        assertEquals(band.max, state.snapshot().targetForwardSpeedKmPerSecond!!.toDouble(), band.max * 1e-6)
        // 同一根杆位在虚空区间里仍是 200.1c —— 说明换的是区间，不是杆的定义
        val void = FlightInputState()
        void.setTier(ThrottleTier.SUPERCRUISE)
        void.setThrottleLever(1f)
        assertEquals(
            ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND,
            void.snapshot().targetForwardSpeedKmPerSecond!!.toDouble(),
            ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND * 1e-6,
        )
    }

    @Test
    fun `升档门槛跟着定标区间`() {
        val band = SystemCruiseBand.forSpanAu(4.0)
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        var transition = TierTransition.NONE
        var elapsed = 0f
        while (elapsed < 10f) {
            transition =
                controller.advance(
                    leverPosition = 1f,
                    forwardSpeedKmPerSecond = band.max,
                    deltaSeconds = 1f / 60f,
                    bandOf = { if (it == ThrottleTier.SUPERCRUISE) band else it.speedBandKmPerSecond() },
                )
            if (transition.changed) break
            elapsed += 1f / 60f
        }
        assertEquals("定标后仍然必须能升出跃迁档", ThrottleTier.JUMP_STELLAR, transition.to)
    }

    @Test
    fun `不传定标区间就升不出跃迁档`() {
        // 反向锁：这正是"必须在会话里接线"的原因。速度被压到 3.32c 时，
        // 静态 200.1c 的 97% 门槛永远达不到 —— 玩家推到杆顶也升不上去。
        val band = SystemCruiseBand.forSpanAu(4.0)
        val controller = TierController(ThrottleTier.SUPERCRUISE)
        var transition = TierTransition.NONE
        var elapsed = 0f
        while (elapsed < 10f) {
            transition =
                controller.advance(
                    leverPosition = 1f,
                    forwardSpeedKmPerSecond = band.max,
                    deltaSeconds = 1f / 60f,
                )
            if (transition.changed) break
            elapsed += 1f / 60f
        }
        assertFalse("默认静态区间下不该升档（说明接线是必需的，不是可选的）", transition.changed)
        assertEquals(ThrottleTier.SUPERCRUISE, controller.tier)
    }

    @Test
    fun `只有超巡被替换`() {
        val state = FlightInputState()
        state.setSupercruiseBand(SystemCruiseBand.forSpanAu(4.0))
        assertEquals(SystemCruiseBand.forSpanAu(4.0), state.bandOf(ThrottleTier.SUPERCRUISE))
        ThrottleTier.entries.filter { it != ThrottleTier.SUPERCRUISE }.forEach { tier ->
            assertEquals("$tier 必须还是常量表", tier.speedBandKmPerSecond(), state.bandOf(tier))
        }
    }
}
