package com.spacetraveler.musicbox.adapter

import com.spacetraveler.musicbox.CelestialLibrary
import com.spacetraveler.musicbox.CelestialLibraryCodec
import com.spacetraveler.musicbox.CollectedBody
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.body.BodyIdentityCodec
import com.spacetraveler.musicbox.body.StellarBake
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.universe.BlackHoleTestSystem
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemCenterKind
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
 * 3. 中心天体都可收藏，仅中子星、黑洞直接以缩略模型上轨。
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
        // 旧高清资产与 v2 程序纹理分别寻址，归档再取出时两条路径均须保留。
        assertEquals("外观种子必须与窗外那颗同一个", scale.appearanceSeed, descriptor.appearance.seed)
        assertEquals(scale.seed, descriptor.assetSeed)
        assertEquals(descriptor, BodyDescriptorCodec.decode(BodyDescriptorCodec.encode(descriptor)))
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
        assertEquals("卫星种子与飞行外观同源", scale.appearanceSeed, descriptor.appearance.seed)
        assertEquals(scale.seed, descriptor.assetSeed)
        assertEquals(
            "卫星外观走 ROCKY",
            PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, scale),
            descriptor.appearance,
        )
    }

    @Test
    fun `中心天体都可收藏但只有恒星和白矮星能制片`() {
        for (kind in SystemCenterKind.entries) {
            val source = system.copy(id = kind.name, centerKind = kind, planets = emptyList())
            fun descriptor(label: String) = requireNotNull(
                NearbyCollectSource.descriptorOf(NearbyCollectTarget(source, NearbyBodyRef.Center, label)),
            )
            val original = descriptor("中心")
            val restored = requireNotNull(BodyDescriptorCodec.decode(BodyDescriptorCodec.encode(original)))
            val identity = restored.identity
            val canMakeRecord = kind == SystemCenterKind.STAR || kind == SystemCenterKind.WHITE_DWARF
            assertEquals(kind.name, identity.bodyClass)
            assertEquals(canMakeRecord, restored.canMakeRecord)
            assertEquals(source.centerTemperatureK, restored.stellarTemperatureK!!, 1e-8)
            assertEquals(original.appearance.seed, restored.appearance.seed)
            assertEquals(identity.fingerprint, descriptor("另一个显示名").identity.fingerprint)
            val pixels = StellarBake.pixels(restored, 64)
            assertEquals(64 * 32, pixels.size)
            assertEquals(kind == SystemCenterKind.STAR, pixels.distinct().size > 1)
            assertEquals(kind == SystemCenterKind.BLACK_HOLE, (pixels.first() and 255) < 80)

            val body = CollectedBody(
                identity.fingerprint, "中心", "中心", source.id, "中心", kind.name,
                identity.radiusKm, restored.appearance.seed, 42L, size = restored.size,
            )
            val library = CelestialLibrary()
            assertEquals(CelestialLibrary.CollectOutcome.ADDED, library.collect(body))
            assertEquals(!canMakeRecord, body.orbitId != null)
            assertEquals(canMakeRecord, library.attachRecord(body.fingerprint, "song"))
            library.rename(body.fingerprint, "行星")
            val saved = CelestialLibraryCodec.decode(CelestialLibraryCodec.encode(library.bodies())).single()
            assertEquals(canMakeRecord, saved.hasRecord)
            assertEquals(if (canMakeRecord) "song" else body.orbitId, saved.orbitId)
            assertEquals(body.seed, saved.seed)
            assertTrue(saved.size.diameterM <= 0.06f)
        }
    }

    @Test
    fun `黑洞系中心和两颗伴星分别收藏且白矮星可制片`() {
        val source = BlackHoleTestSystem.SYSTEM
        val refs = listOf(NearbyBodyRef.Center, NearbyBodyRef.CompanionStar(0), NearbyBodyRef.CompanionStar(1))
        val entries = refs.map {
            requireNotNull(NearbyCollectSource.descriptorOf(NearbyCollectTarget(source, it, "同名")))
        }
        assertEquals(3, entries.map { it.identity.fingerprint }.distinct().size)
        assertEquals(listOf(false, false, true), entries.map { it.canMakeRecord })
        assertEquals(listOf("BLACK_HOLE", "NEUTRON_STAR", "WHITE_DWARF"), entries.map { it.identity.bodyClass })
        assertNull(NearbyCollectSource.descriptorOf(NearbyCollectTarget(source, NearbyBodyRef.CompanionStar(2), "无")))
    }

    @Test
    fun `土星和天王星在无外观包时也保留环带`() {
        for (name in listOf("土星", "天王星", "地球")) {
            val index = system.planets.indexOfFirst { it.name == name }
            val target = NearbyCollectTarget(system, NearbyBodyRef.Planet(index), name)
            val descriptor = requireNotNull(NearbyCollectSource.descriptorOf(target))
            val restored = requireNotNull(BodyDescriptorCodec.decode(BodyDescriptorCodec.encode(descriptor)))
            assertTrue(restored.canMakeRecord)
            assertEquals(name != "地球", restored.model.hasRingMesh)
            assertEquals(name != "地球", restored.rings != null)
            assertEquals(descriptor.rings, restored.rings)
        }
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
