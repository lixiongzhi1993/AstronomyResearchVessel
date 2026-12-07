package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `WarpExteriorLight`：窗外光线补偿的**接入口径**（纯函数）。
 *
 * 锁三件事：
 * 1. 巡航档必须**恒等**（改造前后窗外亮度一模一样）；
 * 2. 档越高补得越多，且不超过遮罩能承受的上限；
 * 3. 剖面的自带宽倍数（虚空档 1.6）是**乘上去**的，不是被覆盖。
 */
class WarpExteriorLightTest {

    @Test
    fun `巡航档不补偿`() {
        assertEquals("亚光速恒等", 1f, WarpExteriorLight.deepSkyScale(ThrottleTier.SUBLIGHT, 1f), 1e-6f)
        assertEquals("超巡恒等", 1f, WarpExteriorLight.deepSkyScale(ThrottleTier.SUPERCRUISE, 1f), 1e-6f)
        assertFalse(WarpExteriorLight.isCompensating(ThrottleTier.SUPERCRUISE))
    }

    @Test
    fun `剖面倍数原样乘上补偿`() {
        assertEquals(
            "巡航时剖面 1.6 原样透传",
            VOID_SCALE,
            WarpExteriorLight.deepSkyScale(ThrottleTier.SUBLIGHT, VOID_SCALE),
            1e-6f,
        )
        val expected = VOID_SCALE * RelativisticDoppler.exteriorLightGain(RelativisticDoppler.betaOf(ThrottleTier.JUMP_OBSERVABLE))
        assertEquals(
            "虚空档 × 顶档补偿",
            expected,
            WarpExteriorLight.deepSkyScale(ThrottleTier.JUMP_OBSERVABLE, VOID_SCALE),
            1e-5f,
        )
    }

    @Test
    fun `档越高补得越多且封顶在 1_5 倍`() {
        var previous = 1f
        for (tier in ThrottleTier.entries.filter { it.isJump }) {
            val gain = RelativisticDoppler.exteriorLightGain(RelativisticDoppler.betaOf(tier))
            assertTrue("${tier.titleZh} 的补偿不能倒退（$previous → $gain）", gain >= previous - 1e-6f)
            assertTrue("${tier.titleZh} 的补偿不能超过上限（$gain）", gain <= 1.5f + 1e-6f)
            previous = gain
        }
        assertEquals(
            "顶档必须正好贴到上限",
            1.5f,
            RelativisticDoppler.exteriorLightGain(RelativisticDoppler.betaOf(ThrottleTier.JUMP_OBSERVABLE)),
            2e-3f,
        )
    }

    @Test
    fun `最低跃迁档几乎不补`() {
        val gain = RelativisticDoppler.exteriorLightGain(RelativisticDoppler.betaOf(ThrottleTier.JUMP_STELLAR))
        assertTrue("12% 只该补一点点（实际=$gain）", gain > 1f && gain < 1.03f)
        assertTrue("但仍算在补偿", WarpExteriorLight.isCompensating(ThrottleTier.JUMP_STELLAR))
    }

    @Test
    fun `非法剖面倍数退回 1`() {
        assertEquals("0 退回 1", 1f, WarpExteriorLight.deepSkyScale(ThrottleTier.SUBLIGHT, 0f), 1e-6f)
        assertEquals("NaN 退回 1", 1f, WarpExteriorLight.deepSkyScale(ThrottleTier.SUBLIGHT, Float.NaN), 1e-6f)
        assertEquals("负数退回 1", 1f, WarpExteriorLight.deepSkyScale(ThrottleTier.SUBLIGHT, -2f), 1e-6f)
    }

    private companion object {
        /** 虚空档的剖面倍数（与 `SkyProfile.VOID_DEEP_SKY_BRIGHTNESS_SCALE` 同值）。 */
        const val VOID_SCALE = 1.6f
    }
}
