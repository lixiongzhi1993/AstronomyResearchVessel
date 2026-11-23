package com.spacetraveler.surface

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LandingHold] 的锁：**落了地就停得住，背对天体推油门才起飞**。
 *
 * 依据是 2026-11-18 模拟器实测：修好穿透刷回之后，触地 0.2 s 就"恢复推进"飞走了
 * （刷回是径向的、前进是切向的，下一帧就不算接触）。
 */
class LandingHoldTest {

    @Test
    fun `刚接触地表就锁存`() {
        assertTrue(
            LandingHold.nextLatched(
                latched = false,
                touchedDown = true,
                escapeConeAligned = false,
                leverPosition = 1f,
            ),
        )
    }

    @Test
    fun `满杆面对天时不会自己飞走`() {
        // 这是"停得住"的核心判据：杆推到底也不算起飞，因为船头还朝着天体
        assertTrue(
            LandingHold.nextLatched(
                latched = true,
                touchedDown = true,
                escapeConeAligned = false,
                leverPosition = 1f,
            ),
        )
    }

    @Test
    fun `接触一断就解锁`() {
        assertFalse(
            LandingHold.nextLatched(
                latched = true,
                touchedDown = false,
                escapeConeAligned = false,
                leverPosition = 1f,
            ),
        )
    }

    @Test
    fun `背对天体但杆位不够时仍然锁住`() {
        assertTrue(
            LandingHold.nextLatched(
                latched = true,
                touchedDown = true,
                escapeConeAligned = true,
                leverPosition = 0.5f,
            ),
        )
    }

    @Test
    fun `背对天体并推过起飞杆位就是起飞`() {
        assertFalse(
            LandingHold.nextLatched(
                latched = true,
                touchedDown = true,
                escapeConeAligned = true,
                leverPosition = LandingHold.TAKEOFF_LEVER,
            ),
        )
    }

    @Test
    fun `起飞杆位必须高于零速点`() {
        // 杆停在零速点附近不该被读成"要起飞"，否则落地后手一抖就滑走
        assertTrue("起飞杆位必须 > 零速点 0.50", LandingHold.TAKEOFF_LEVER > 0.5f)
        assertTrue(
            "杆停在零速点附近（0.52）不该被读成要起飞",
            LandingHold.nextLatched(
                latched = true,
                touchedDown = true,
                escapeConeAligned = true,
                leverPosition = 0.52f,
            ),
        )
    }
}
