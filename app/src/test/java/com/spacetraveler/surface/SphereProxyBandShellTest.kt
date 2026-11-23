package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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

    /**
     * 任意方向都不出现**岩质大陆色**：气巨色板是"暗带 / 中间调 / 亮带 / 涡旋"四段暖色，
     * 全部满足 `红 ≥ 绿 ≥ 蓝`；岩质色板（低地绿、深海蓝）一旦混进来，这条立刻失败。
     *
     * 这条是旧测试「左右镜像颜色相同」的替代：2026-11-16 起顶点色来自
     * `PlanetSurfaceShader` 的 `GAS` 分支，湍流层让颜色对经度也有小幅依赖
     * （子项目参考图本来就是这样），逐位镜像相等属于"自研第二套公式"。
     */
    @Test
    fun `任意方向都不出现岩质大陆色`() {
        for (latitudeStep in -8..8) {
            val latitude = latitudeStep / 8.0 * (Math.PI / 2) * 0.98
            for (longitudeStep in 0..11) {
                val longitude = longitudeStep / 12.0 * 2.0 * Math.PI
                val direction =
                    DoubleVec3(
                        kotlin.math.cos(latitude) * kotlin.math.cos(longitude),
                        kotlin.math.sin(latitude),
                        kotlin.math.cos(latitude) * kotlin.math.sin(longitude),
                    )
                val color = SphereProxy.bandedShellColorAt(body, sun, direction)
                assertTrue(
                    "纬度 $latitude 经度 $longitude 处出现非气巨色序 " +
                        "(${color.red}, ${color.green}, ${color.blue})",
                    color.red >= color.green - 1e-4f && color.green >= color.blue - 1e-4f,
                )
            }
        }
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
