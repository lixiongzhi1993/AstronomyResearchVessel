package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 气巨 / 冰巨的 **T1 球面代理顶点色**（阶段 L0）：纬向条带，不能长大陆。
 *
 * 背景：`SphereProxy.build` 的顶点色来自 `TerrainHeightField.continentHeightM`（海陆 + 高地），
 * 那是岩质行星的形态。气巨在 12°–26° 是"一颗球"，用岩质顶点色就会长出大陆斑
 * （`landing-next-implementation-plan.md` §8 风险表「气巨被岩质色板画成石头」）。
 */
class SphereProxyBandShellTest {

    private val body = BodyScale.fromRadiusEarth(
        radiusEarth = 11.2,
        gravityG = 2.5,
        hasAtmosphere = true,
        seed = 42L,
    )
    private val sun = DoubleVec3(0.0, 0.0, 1.0)

    @Test
    fun `同一纬度左右镜像的顶点颜色相同`() {
        // 条带只依赖纬度：取左右镜像（y 与 z 相同 ⇒ 纬度与受光量都相同）
        val dir = DoubleVec3(0.6, 0.3, 0.7416).normalized()
        val mirror = DoubleVec3(-dir.x, dir.y, dir.z).normalized()
        val first = SphereProxy.bandedShellColorAt(body, sun, dir)
        val second = SphereProxy.bandedShellColorAt(body, sun, mirror)
        assertTrue("条带色应与经度无关", abs(first.green - second.green) < 0.02f)
    }

    @Test
    fun `北极与赤道的条带亮度不同`() {
        val pole = SphereProxy.bandedShellColorAt(body, sun, DoubleVec3(0.0, 1.0, 0.0))
        val equator = SphereProxy.bandedShellColorAt(body, sun, DoubleVec3(1.0, 0.0, 0.0))
        assertNotEquals("条带必须在纬度方向上有明暗差", pole.red, equator.red, 1e-4f)
    }

    @Test
    fun `网格顶点数与细分一致且位置是单位球`() {
        val mesh = SphereProxy.buildBandedShell(subdivision = 3, body = body, sunDirection = sun)
        assertEquals(mesh.positions.size, mesh.colors.size)
        assertEquals(mesh.positions.size, mesh.normals.size)
        // 抽查前若干个顶点：位置即法线，长度必须为 1（单位球 + 缩放）
        for (index in 0 until minOf(60, mesh.positions.size / 3)) {
            val x = mesh.positions[index * 3]
            val y = mesh.positions[index * 3 + 1]
            val z = mesh.positions[index * 3 + 2]
            val length = kotlin.math.sqrt((x * x + y * y + z * z).toDouble())
            assertEquals("顶点必须在单位球上", 1.0, length, 1e-5)
        }
    }

    @Test
    fun `背光面比受光面暗`() {
        val lit = SphereProxy.bandedShellColorAt(body, sun, DoubleVec3(0.0, 0.0, 1.0))
        val dark = SphereProxy.bandedShellColorAt(body, sun, DoubleVec3(0.0, 0.0, -1.0))
        assertTrue("背光面必须更暗", dark.green < lit.green)
    }
}
