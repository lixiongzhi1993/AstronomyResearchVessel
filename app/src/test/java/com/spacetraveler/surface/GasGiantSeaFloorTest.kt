package com.spacetraveler.surface

import com.spacetraveler.atmosphere.GasGiantDescent
import com.spacetraveler.atmosphere.GasGiantSeaSkin
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 气巨光谱海地表外观的口径锁（P2-B10 第二阶段）。
 *
 * 锁三件事：
 * 1. 脚下这片海用的色板**就是** T2 窗面那份（`GasGiantSeaSkin.palette`），不是另起一套；
 * 2. 天空白昼色 = 云墙色（p4），不是地球蓝；
 * 3. 判据只有 `GAS_GIANT` / `ICE_GIANT` 两个类别，岩质不会被误判成海面。
 */
class GasGiantSeaFloorTest {

    private fun bodyOf(seed: Long) =
        BodyScale(radiusM = 71_492_000.0, gravityG = 2.53, hasAtmosphere = true, seed = seed)

    @Test
    fun `海面色板与T2窗面同一份`() {
        val body = bodyOf(seed = 424242L)
        val appearance = GasGiantSeaFloor.appearanceOf(PlanetSurfaceKind.GAS_GIANT, body)
        val skin = GasGiantSeaSkin.of(body.seed, GasGiantDescent.forPlanet(PlanetSurfaceKind.GAS_GIANT))
        assertEquals("色板项数（p0..p4）", 5, appearance.palette.size)
        skin.palette.forEachIndexed { index, expected ->
            val actual = appearance.palette[index]
            assertEquals("p$index 红", expected.r, actual.r, 0.0)
            assertEquals("p$index 绿", expected.g, actual.g, 0.0)
            assertEquals("p$index 蓝", expected.b, actual.b, 0.0)
        }
    }

    @Test
    fun `白昼天空色取云墙色`() {
        val body = bodyOf(seed = 9_001L)
        val skin = GasGiantSeaSkin.of(body.seed, GasGiantDescent.forPlanet(PlanetSurfaceKind.ICE_GIANT))
        val daySky = GasGiantSeaFloor.daySkyColorOf(PlanetSurfaceKind.ICE_GIANT, body)
        assertEquals("云墙红", skin.cloudWall.r.toFloat(), daySky.red, 1e-6f)
        assertEquals("云墙绿", skin.cloudWall.g.toFloat(), daySky.green, 1e-6f)
        assertEquals("云墙蓝", skin.cloudWall.b.toFloat(), daySky.blue, 1e-6f)
    }

    @Test
    fun `只有气巨与冰巨算海面`() {
        assertTrue(GasGiantSeaFloor.isSeaFloor(PlanetSurfaceKind.GAS_GIANT))
        assertTrue(GasGiantSeaFloor.isSeaFloor(PlanetSurfaceKind.ICE_GIANT))
        assertFalse(GasGiantSeaFloor.isSeaFloor(PlanetSurfaceKind.ROCKY))
    }
}
