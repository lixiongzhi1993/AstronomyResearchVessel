package com.spacetraveler.surface.adapter

import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.surface.AerialPerspective
import com.spacetraveler.surface.AtmosphereSky
import com.spacetraveler.celestial.appearance.CloudDeck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 空气透视层网格的纯函数契约：**顶点色必须就是"天空份额 + 消光 alpha"**。
 *
 * 这一层不参与云的烘焙，所以它的正确性完全落在"顶点色对不对"上：
 * RGB 偏一点，整片天空被二次叠加；alpha 不单调，地平线会出现一条反物理的亮带。
 * 恒等性质的代数证明见 [AerialPerspective] 文件头，这里锁的是**烘出来的数据**。
 */
class AirDomeMeshTest {

    private val profile: AtmosphereProfile = AtmosphereProfile.EARTH
    private val deck: CloudDeck = CloudDeck.EARTH
    private val zenithShares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = profile)

    private fun model() =
        airDomeMeshModel(
            radiusM = RADIUS_M,
            eyeAltitudeM = 0.0,
            zenithShares = zenithShares,
            profile = profile,
            deck = deck,
        )

    @Test
    fun `剖分与天穹逐段相同`() {
        val mesh = model()
        // 48 个纬线段 ⇒ 49 行；64 个经线段 ⇒ 65 列（与 `atmosphereDomeMeshModel` 同一组）
        assertEquals(SKY_DOME_MERIDIAN_SEGMENTS + 1, 49)
        assertEquals(SKY_DOME_PARALLEL_SEGMENTS + 1, 65)
        assertEquals(49 * 65, mesh.positions.size)
        assertEquals(mesh.positions.size, mesh.colors?.size)
        assertEquals(48 * 64 * 6, mesh.triangleIndices.size)
    }

    @Test
    fun `所有顶点都落在球面上`() {
        val mesh = model()
        for (position in mesh.positions) {
            val length = sqrt(
                position.x * position.x + position.y * position.y + position.z * position.z,
            )
            assertTrue("顶点半径 $length 偏离 $RADIUS_M", abs(length - RADIUS_M) < 1e-2f)
        }
    }

    /**
     * 恒等性质的**几何前提**：同一行、同一列的顶点，空气层与天穹的 RGB 必须逐位相同。
     *
     * 这个断言比"RGB 等于 `shareAt`"更强：它同时钉住了剖分与采样点 ——
     * 哪天有人给天穹加了地平线加密，这里会立刻失败，而不是等地平线出现一条洗不掉的带子。
     */
    @Test
    fun `逐顶点 RGB 与天穹完全一致`() {
        val air = model()
        val sky =
            atmosphereDomeMeshModel(
                radiusM = RADIUS_M,
                zenithShares = zenithShares,
            )
        assertEquals(sky.positions.size, air.positions.size)
        val airColors = air.colors!!
        val skyColors = sky.colors!!
        for (index in airColors.indices) {
            assertEquals("第 $index 个顶点红通道", skyColors[index].red, airColors[index].red, 1e-6f)
            assertEquals("第 $index 个顶点绿通道", skyColors[index].green, airColors[index].green, 1e-6f)
            assertEquals("第 $index 个顶点蓝通道", skyColors[index].blue, airColors[index].blue, 1e-6f)
        }
        // 顶点位置也必须一一对应（只差半径比例）
        for (index in air.positions.indices) {
            val airPosition = air.positions[index]
            val skyPosition = sky.positions[index]
            assertEquals(airPosition.x / RADIUS_M, skyPosition.x / RADIUS_M, 1e-5f)
            assertEquals(airPosition.y / RADIUS_M, skyPosition.y / RADIUS_M, 1e-5f)
            assertEquals(airPosition.z / RADIUS_M, skyPosition.z / RADIUS_M, 1e-5f)
        }
    }

    @Test
    fun `地平线那一圈不透明度最大且等于封顶值`() {
        val colors = model().colors!!
        val rowStride = 65
        // 48 行均匀铺 −90°…+90° ⇒ 第 24 行恰好是 0°
        assertEquals(0.0, skyDomeVertexElevationRad(24, 48), 1e-12)
        val horizonAlpha = colors[24 * rowStride].alpha
        assertEquals(AerialPerspective.MAX_ALPHA.toFloat(), horizonAlpha, 1e-6f)
        for (index in colors.indices) {
            assertTrue(
                "第 $index 个顶点的 α=${colors[index].alpha} 大于地平线的 $horizonAlpha",
                colors[index].alpha <= horizonAlpha + 1e-6f,
            )
        }
    }

    @Test
    fun `越靠近天顶不透明度越低`() {
        val colors = model().colors!!
        val rowStride = 65
        // 从地平线（24 行）往天顶（48 行）走，α 必须单调不增
        var previous = colors[24 * rowStride].alpha
        for (meridian in 25..48) {
            val alpha = colors[meridian * rowStride].alpha
            assertTrue("第 $meridian 行 α=$alpha 大于前一行 $previous", alpha <= previous + 1e-6f)
            previous = alpha
        }
        val zenithAlpha = colors[48 * rowStride].alpha
        assertTrue("天顶 α 应 < 0.15，收到 $zenithAlpha", zenithAlpha < 0.15f)
    }

    @Test
    fun `地平线以下与地平线同一份 alpha`() {
        // 天穹在 ≤ 0 时份额恒为 1（"地平线以下也是雾"）；空气层必须同样处理，
        // 否则地形有洞时会在地平线下露出一圈颜色不同的边。
        val colors = model().colors!!
        val rowStride = 65
        val horizonAlpha = colors[24 * rowStride].alpha
        for (meridian in 0 until 24) {
            assertEquals(
                "第 $meridian 行（地平线以下）的 α",
                horizonAlpha,
                colors[meridian * rowStride].alpha,
                1e-6f,
            )
        }
    }

    @Test
    fun `每一行的 alpha 都在合法区间`() {
        for (color in model().colors!!) {
            assertTrue("α=${color.alpha} 越界", color.alpha >= 0f && color.alpha <= 1f)
        }
    }

    @Test
    fun `真空剖面烘出全零 alpha`() {
        val airless =
            airDomeMeshModel(
                radiusM = RADIUS_M,
                eyeAltitudeM = 0.0,
                zenithShares = zenithShares,
                profile = null,
                deck = deck,
            )
        assertTrue("没有剖面时不该有任何空气透视", airless.colors!!.all { it.alpha == 0f })
    }

    @Test
    fun `眼高越低空气越厚`() {
        val rowStride = 65
        val seaLevel = model().colors!![24 * rowStride].alpha
        val high =
            airDomeMeshModel(
                radiusM = RADIUS_M,
                eyeAltitudeM = 60_000.0,
                zenithShares = zenithShares,
                profile = profile,
                deck = deck,
            ).colors!![24 * rowStride].alpha
        assertTrue("60 km 处的地平线 α 应远小于海平面：$high vs $seaLevel", high < seaLevel * 0.05f)
    }

    private companion object {
        /** 测试半径（米）：取天球 40 km 档 × 0.25 = 10 km。 */
        const val RADIUS_M = 10_000f
    }
}
