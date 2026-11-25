package com.spacetraveler.egress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * [PortalLooks]：可用性 → 外观（`design/egress.md` §3.4 的表）。
 *
 * 断言的是**相对关系**而不是具体颜色：灰环必须比可出舱暗、命中门里必须更亮、
 * 站不住必须是琥珀、过渡期必须不画。具体 RGB 由适配层换，换了渲染路径这些断言仍然成立。
 */
class PortalLooksTest {

    @Test
    fun `未降落是灰环 内盘几乎不发光 也不脉动`() {
        val look = PortalLooks.of(EgressAvailability.NOT_DOCKED)
        assertTrue("灰环必须画出来（设计 §3.4 要求的是灰环，不是消失）", look.visible)
        assertTrue("灰环边框仍要看得见", look.borderStrength > 0f)
        assertTrue("内盘不发光：强度必须接近 0", look.discStrength < 0.05f)
        assertEquals("未降落不脉动", 0f, look.pulseAmplitude, 1e-6f)
    }

    @Test
    fun `可出舱时内盘发光且缓慢脉动`() {
        val look = PortalLooks.of(EgressAvailability.READY_TO_EGRESS)
        assertTrue(look.visible)
        assertTrue("内盘必须发光", look.discStrength > 0.2f)
        assertTrue("必须脉动", look.pulseAmplitude > 0f)
        assertEquals(
            "脉动周期取 4 s（见 PortalLooks 的常量注释）",
            4f,
            look.pulsePeriodSeconds,
            1e-6f,
        )
        assertEquals("可出舱但不挡路：白瓷纹路", PortalAccent.WHITE, look.accent)
    }

    @Test
    fun `站进门里比还没进去更亮 且纹路转金`() {
        val ready = PortalLooks.of(EgressAvailability.READY_TO_EGRESS)
        val armed = PortalLooks.of(EgressAvailability.ARMED)
        assertTrue("ARMED 必须更亮", armed.discStrength > ready.discStrength)
        assertTrue("ARMED 纹路更亮", armed.accentStrength > ready.accentStrength)
        assertEquals(PortalAccent.GOLD, armed.accent)
        assertTrue("ARMED 脉动幅度更大", armed.pulseAmplitude > ready.pulseAmplitude)
    }

    @Test
    fun `落点站不住时用琥珀提示 但仍然发光`() {
        val blocked = PortalLooks.of(EgressAvailability.BLOCKED_TERRAIN)
        assertEquals(PortalAccent.AMBER, blocked.accent)
        assertTrue("仍然发光（拒绝发生在按下时，不是看不见）", blocked.discStrength > 0.2f)
    }

    @Test
    fun `过渡期与地表不画`() {
        val unavailable = PortalLooks.of(EgressAvailability.UNAVAILABLE)
        assertFalse(unavailable.visible)
        assertEquals(0f, unavailable.discStrength, 1e-6f)
    }

    @Test
    fun `脉动在零相位是一倍 幅度由外观给`() {
        val look = PortalLooks.of(EgressAvailability.READY_TO_EGRESS)
        assertEquals("t=0 时正好是基准强度", 1f, PortalLooks.pulseFactor(look, 0.0), 1e-5f)
        val quarter = look.pulsePeriodSeconds / 4.0
        assertEquals(
            "四分之一周期是波峰",
            1f + look.pulseAmplitude,
            PortalLooks.pulseFactor(look, quarter),
            1e-5f,
        )
        assertEquals(
            "四分之三周期是波谷",
            1f - look.pulseAmplitude,
            PortalLooks.pulseFactor(look, quarter * 3.0),
            1e-5f,
        )
    }

    @Test
    fun `不脉动的外观每一刻都是一倍`() {
        val look = PortalLooks.of(EgressAvailability.NOT_DOCKED)
        for (seconds in doubleArrayOf(0.0, 0.7, 3.3, 100.0)) {
            assertEquals(1f, PortalLooks.pulseFactor(look, seconds), 1e-6f)
        }
    }

    @Test
    fun `非有限时间不产生 NaN`() {
        val look = PortalLooks.of(EgressAvailability.ARMED)
        assertEquals(1f, PortalLooks.pulseFactor(look, Double.NaN), 1e-6f)
        assertTrue(abs(PortalLooks.pulseFactor(look, Double.POSITIVE_INFINITY) - 1f) < 1e-6f)
    }
}
