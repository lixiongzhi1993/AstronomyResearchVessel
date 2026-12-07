package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M
import com.spacetraveler.universe.SkyEyeAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天球跟死眼位的数值回归锁（2026-11-03：无 1 cm 网格）。
 */
class SkyEyeAnchorTest {

    private val defaultSkyRadiusM = PORTHOLE_SKY_RADIUS_M
    private val standingEyeM = Vec3(0f, 1.6f, 0f)

    @Test
    fun `非有限值压成零`() {
        val snapped = SkyEyeAnchor.snap(Vec3(Float.NaN, 1.6f, Float.POSITIVE_INFINITY))
        assertEquals(0f, snapped.x, 0f)
        assertEquals(1.6f, snapped.y, 1e-4f)
        assertEquals(0f, snapped.z, 0f)
    }

    @Test
    fun `snap不再做厘米网格`() {
        val eye = Vec3(0.004f, 1.604f, -0.006f)
        val snapped = SkyEyeAnchor.snap(eye)
        assertEquals(0.004f, snapped.x, 1e-6f)
        assertEquals(1.604f, snapped.y, 1e-6f)
        assertEquals(-0.006f, snapped.z, 1e-6f)
    }

    @Test
    fun `首次跟眼一定写`() {
        assertTrue(SkyEyeAnchor.needsMove(null, SkyEyeAnchor.snap(standingEyeM)))
    }

    @Test
    fun `亚毫米抖动不写`() {
        val anchor = SkyEyeAnchor.snap(standingEyeM)
        val jittered = Vec3(standingEyeM.x + 0.0002f, standingEyeM.y, standingEyeM.z)
        assertFalse(SkyEyeAnchor.needsMove(anchor, SkyEyeAnchor.snap(jittered)))
    }

    @Test
    fun `超过epsilon必须写`() {
        val anchor = SkyEyeAnchor.snap(standingEyeM)
        val walked = Vec3(standingEyeM.x + 0.002f, standingEyeM.y, standingEyeM.z)
        assertTrue(SkyEyeAnchor.needsMove(anchor, SkyEyeAnchor.snap(walked)))
    }

    @Test
    fun `跟眼后眼睛被球包住`() {
        val eye = standingEyeM
        val center = SkyEyeAnchor.snap(eye)
        assertTrue(SkyEyeAnchor.encloses(eye, center, defaultSkyRadiusM))
    }

    @Test
    fun `球心偏离过远则不包住`() {
        val eye = standingEyeM
        val far = Vec3(0f, 1.6f, defaultSkyRadiusM)
        assertFalse(SkyEyeAnchor.encloses(eye, far, defaultSkyRadiusM))
    }
}
