package com.spacetraveler.surface

import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住"真实地球皮肤只给地球"这条闸门。
 *
 * ## 为什么值得一个专门的测试文件
 *
 * 闸门的两半各自会独立漂移：
 * * **数据侧**只有一份真实地图，`assets/earth/` 是地球的反照率；
 * * **判据侧**是"类地"，而类地判据在生成宇宙里会命中大量行星。
 *
 * 一旦有人把判据改回"只看类地"，画面上的症状是"十颗行星都是同一片非洲" ——
 * 它不会报错、不会崩、单测也不会变红，只有玩家看出来。所以这里把
 * "名字不是地球就必须为 false"写死成断言。
 */
class EarthSkinSuitabilityTest {

    /** 地球：岩质 + 有大气 + 温带 ⇒ 应该用真实皮肤。 */
    @Test
    fun earthUsesRealSkin() {
        assertTrue(
            EarthSkinSuitability.appliesTo(
                kind = PlanetSurfaceKind.ROCKY,
                body = body(climate = SurfaceClimate.TEMPERATE, hasAtmosphere = true),
                label = "地球",
            ),
        )
    }

    /**
     * **另一颗同样"类地"的行星不得套上地球的反照率**。
     *
     * 这是本闸门存在的唯一理由：生成宇宙里温带岩质行星很多，真实数据只有一份。
     */
    @Test
    fun anotherTemperateRockyPlanetDoesNotUseEarthSkin() {
        assertFalse(
            EarthSkinSuitability.appliesTo(
                kind = PlanetSurfaceKind.ROCKY,
                body = body(climate = SurfaceClimate.TEMPERATE, hasAtmosphere = true),
                label = "开普勒-22b",
            ),
        )
    }

    /** 地球但气候不是温带（无液态水）⇒ 不用真实皮肤：那张图上是海洋，与地表不符。 */
    @Test
    fun earthWithAridClimateDoesNotUseRealSkin() {
        assertFalse(
            EarthSkinSuitability.appliesTo(
                kind = PlanetSurfaceKind.ROCKY,
                body = body(climate = SurfaceClimate.ARID, hasAtmosphere = true),
                label = "地球",
            ),
        )
    }

    /** 地球但无大气 ⇒ 不用：真实皮肤带云与大气散射色，无大气天体反照率不该这么亮。 */
    @Test
    fun earthWithoutAtmosphereDoesNotUseRealSkin() {
        assertFalse(
            EarthSkinSuitability.appliesTo(
                kind = PlanetSurfaceKind.ROCKY,
                body = body(climate = SurfaceClimate.TEMPERATE, hasAtmosphere = false),
                label = "地球",
            ),
        )
    }

    /** 气巨 / 冰巨即使叫"地球"也不用：真实皮肤是岩质地表数据，套在条带壳上没有意义。 */
    @Test
    fun gasGiantDoesNotUseEarthSkin() {
        assertFalse(
            EarthSkinSuitability.appliesTo(
                kind = PlanetSurfaceKind.GAS_GIANT,
                body = body(climate = SurfaceClimate.TEMPERATE, hasAtmosphere = true),
                label = "地球",
            ),
        )
    }

    /** 造一颗地球尺度的天体（半径 / 重力取 1，种子固定）。 */
    private fun body(climate: SurfaceClimate, hasAtmosphere: Boolean): BodyScale =
        BodyScale.fromRadiusEarth(
            radiusEarth = 1.0,
            gravityG = 1.0,
            hasAtmosphere = hasAtmosphere,
            seed = 7L,
            climate = climate,
        )
}
