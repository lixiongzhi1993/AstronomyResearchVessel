package com.spacetraveler.musicbox

import com.spacetraveler.math.AstronomicalUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「可收藏」判据（设计 §3.1）的 JVM 用例。
 *
 * 锁的是**边界的哪一侧算可收藏**：这条判据同时决定平板那一行出不出现、点「收藏」会不会被拒，
 * 差一个 `<=` / `<` 就会出现"横幅说能收、点下去说太远"。
 */
class CollectRulesTest {

    /** 地球最低带半径（AU）：6371 km，与 `PlanetLanding.surfaceRadiusAuOf(地球)` 同量级。 */
    private val earthRadiusAu: Double = 6_371.0 / AstronomicalUnit.KM_PER_AU

    /** 小行星级半径（AU）：1 km。 */
    private val asteroidRadiusAu: Double = 1.0 / AstronomicalUnit.KM_PER_AU

    @Test
    fun `大天体按 20 倍半径算上限`() {
        assertEquals(20.0 * earthRadiusAu, CollectRules.maxAltitudeAu(earthRadiusAu), 1e-12)
        assertTrue("19 倍半径处可收藏", CollectRules.isCollectable(19.0 * earthRadiusAu, earthRadiusAu))
        assertFalse("21 倍半径处不可收藏", CollectRules.isCollectable(21.0 * earthRadiusAu, earthRadiusAu))
    }

    @Test
    fun `小天体按 0 点 0005 AU 兜底`() {
        assertEquals(CollectRules.MIN_ALTITUDE_AU, CollectRules.maxAltitudeAu(asteroidRadiusAu), 0.0)
        assertTrue("兜底以内可收藏", CollectRules.isCollectable(0.0004, asteroidRadiusAu))
        assertFalse("兜底以外不可收藏", CollectRules.isCollectable(0.0006, asteroidRadiusAu))
    }

    @Test
    fun `恰好等于上限算可收藏`() {
        val limit = CollectRules.maxAltitudeAu(earthRadiusAu)
        assertTrue("闭区间：等于上限仍可收藏", CollectRules.isCollectable(limit, earthRadiusAu))
        assertFalse(
            "超出一点就不可收藏（界面据此收起那一行）",
            CollectRules.isCollectable(limit * 1.000001, earthRadiusAu),
        )
    }

    @Test
    fun `穿进地形时仍算在附近`() {
        // 负高度只会在调试摆位 / 穿模时出现：这时玩家显然"在附近"，判成太远是假结论
        assertTrue(CollectRules.isCollectable(-1e-9, earthRadiusAu))
    }

    @Test
    fun `读数无效一律判不可收藏`() {
        assertFalse("高度 NaN", CollectRules.isCollectable(Double.NaN, earthRadiusAu))
        assertFalse("高度无穷", CollectRules.isCollectable(Double.POSITIVE_INFINITY, earthRadiusAu))
        assertFalse("半径未算出", CollectRules.isCollectable(0.0, 0.0))
        assertFalse("半径 NaN", CollectRules.isCollectable(0.0, Double.NaN))
        assertFalse("半径负值", CollectRules.isCollectable(0.0, -earthRadiusAu))
    }
}
