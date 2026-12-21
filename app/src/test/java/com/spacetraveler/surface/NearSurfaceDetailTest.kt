package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FastNoiseLite 近景 albedo 的事实锁：同种子可复现、远距淡出、近距有对比。
 */
class NearSurfaceDetailTest {

    @Test
    fun `同种子同方向同纹素地距给出同一乘数`() {
        val a = NearSurfaceDetail(991L)
        val b = NearSurfaceDetail(991L)
        val first =
            a.albedoMultiplier(
                directionX = 0.2,
                directionY = 0.8,
                directionZ = 0.4,
                radiusM = 6_371_000.0,
                texelGroundM = 5.0,
            )
        val second =
            b.albedoMultiplier(
                directionX = 0.2,
                directionY = 0.8,
                directionZ = 0.4,
                radiusM = 6_371_000.0,
                texelGroundM = 5.0,
            )
        assertEquals(first, second, 0f)
    }

    @Test
    fun `远距纹素淡出到一`() {
        val detail = NearSurfaceDetail(7_301L)
        val far =
            detail.albedoMultiplier(
                directionX = 0.0,
                directionY = 1.0,
                directionZ = 0.0,
                radiusM = 6_371_000.0,
                texelGroundM = 2_000.0,
            )
        assertEquals(1f, far, 1e-5f)
    }

    @Test
    fun `近距同球面上不同方向有对比`() {
        val detail = NearSurfaceDetail(42L)
        val a =
            detail.albedoMultiplier(0.1, 0.9, 0.1, radiusM = 6_371_000.0, texelGroundM = 4.0)
        val b =
            detail.albedoMultiplier(-0.3, 0.7, 0.5, radiusM = 6_371_000.0, texelGroundM = 4.0)
        assertNotEquals(a, b)
        assertTrue("乘数应落在合理 albedo 带：$a", a in 0.4f..1.3f)
        assertTrue("乘数应落在合理 albedo 带：$b", b in 0.4f..1.3f)
    }
}
