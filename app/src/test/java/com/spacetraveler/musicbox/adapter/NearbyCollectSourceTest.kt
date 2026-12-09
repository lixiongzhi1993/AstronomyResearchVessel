package com.spacetraveler.musicbox.adapter

import com.spacetraveler.musicbox.body.BodyIdentityCodec
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SolarSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 「附近天体 → 自包含档案」的 JVM 用例（设计 §3.2 / §4，任务 O1）。
 *
 * 锁三件事：
 * 1. 档案里的半径 / 种子 / 外观与**窗外那颗**同源（否则收藏前后不是同一张脸）；
 * 2. 指纹的四个输入没有错位（系统 id / 天体名 / 半径 / 种子）—— 收藏库去重靠它；
 * 3. 中心天体（恒星 / 黑洞）明确不可收藏。
 */
class NearbyCollectSourceTest {

    private val system = SolarSystem.SYSTEM

    @Test
    fun `行星档案的半径与种子取窗外那颗的口径`() {
        val earth = system.planets[SolarSystem.EARTH_INDEX]
        val scale = PlanetLanding.bodyScaleOf(earth)
        val target =
            NearbyCollectTarget(
                system = system,
                ref = NearbyBodyRef.Planet(SolarSystem.EARTH_INDEX),
                label = "地球",
            )

        val descriptor = NearbyCollectSource.descriptorOf(target)
        assertNotNull("地球有反照率地表，必须能收藏", descriptor)
        requireNotNull(descriptor)

        // 半径：米 → 千米，误差只允许浮点尾数（6371 km 量级）
        assertTrue(
            "半径必须等于 bodyScaleOf 的那一份（实测 ${descriptor.identity.radiusKm} km）",
            abs(descriptor.identity.radiusKm - scale.radiusM / 1000.0) < 1e-9,
        )
        // 种子：地形 / 色板 / 云量的唯一输入，必须逐位相同
        assertEquals("外观种子必须与窗外那颗同一个", scale.seed, descriptor.appearance.seed)
        // 外观配方：同一颗 `BodyScale` + 同一类别 ⇒ 逐字段相同
        assertEquals(
            "外观配方必须与近域渲染同源",
            PlanetAppearanceSource.appearanceOf(PlanetLanding.surfaceKindOf(earth), scale),
            descriptor.appearance,
        )
    }

    @Test
    fun `指纹的四个输入没有错位`() {
        val earth = system.planets[SolarSystem.EARTH_INDEX]
        val scale = PlanetLanding.bodyScaleOf(earth)
        val target =
            NearbyCollectTarget(
                system = system,
                ref = NearbyBodyRef.Planet(SolarSystem.EARTH_INDEX),
                label = "地球",
            )
        val descriptor = requireNotNull(NearbyCollectSource.descriptorOf(target))

        assertEquals(
            "指纹必须由 系统 id | 天体名 | 半径 | 种子 构成",
            BodyIdentityCodec.fingerprintOf(
                systemId = SolarSystem.ID,
                bodyLabel = "地球",
                radiusKm = descriptor.identity.radiusKm,
                seed = scale.seed,
            ),
            descriptor.identity.fingerprint,
        )
        assertEquals("溯源系统 id", SolarSystem.ID, descriptor.identity.originSystemId)
        assertEquals("溯源天体名", "地球", descriptor.identity.originBodyLabel)
        assertEquals("首次收藏的展示名就是天体名", "地球", descriptor.identity.displayName)
        assertEquals("行星类别走 PlanetKind", earth.kind.name, descriptor.identity.bodyClass)
    }

    @Test
    fun `卫星走固体地表与 MOON 类别`() {
        val moon = system.moons.first()
        val scale = PlanetLanding.bodyScaleOf(system.id, moon)
        val target =
            NearbyCollectTarget(
                system = system,
                ref = NearbyBodyRef.Moon(moon.name),
                label = moon.name,
            )

        val descriptor = requireNotNull(NearbyCollectSource.descriptorOf(target))
        assertEquals("卫星档案类别", "MOON", descriptor.identity.bodyClass)
        assertEquals("卫星一律固体", PlanetLanding.landingClassOf(system.id, moon).name, descriptor.identity.landingClass)
        assertEquals("卫星种子与地形同源", scale.seed, descriptor.appearance.seed)
        assertEquals(
            "卫星外观走 ROCKY",
            PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, scale),
            descriptor.appearance,
        )
    }

    @Test
    fun `中心天体不可收藏`() {
        val target =
            NearbyCollectTarget(
                system = system,
                ref = NearbyBodyRef.Center,
                label = SolarSystem.CENTER_NAME,
            )
        assertNull("恒星没有反照率地表", NearbyCollectSource.descriptorOf(target))
    }

    @Test
    fun `引用指向不存在的天体时返回空`() {
        val outOfRange =
            NearbyCollectTarget(
                system = system,
                ref = NearbyBodyRef.Planet(system.planets.size),
                label = "不存在",
            )
        assertNull(NearbyCollectSource.descriptorOf(outOfRange))

        val unknownMoon =
            NearbyCollectTarget(
                system = system,
                ref = NearbyBodyRef.Moon("不存在的卫星"),
                label = "不存在",
            )
        assertNull(NearbyCollectSource.descriptorOf(unknownMoon))
    }
}
