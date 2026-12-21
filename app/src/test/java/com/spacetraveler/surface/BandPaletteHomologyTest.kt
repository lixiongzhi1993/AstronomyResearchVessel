package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1 / T2 **底色同源**的事实锁（缺口 #10 屏幕侧、#18 延伸）。
 *
 * ## 这条性质为什么必须锁
 *
 * 同一颗岩质行星在 T1（12°–60° 的低模球）与 T2（贴近后的曲壳带）上，玩家看到的
 * 是"同一片地表"。如果两带的色板分段、海平面、高度归一化有任何一处不同，跨带时
 * 大陆会**换一张脸** —— 这正是原则 2 判据里"同一 `(天体, 纬度, 经度)` 必须落在
 * 同一方向、同一底色族"的要求。
 *
 * 本测试把两带都跑到**同一个生产函数**上：
 *
 * | 带 | 入口 | 高度采样 |
 * | --- | --- | --- |
 * | T1 | [SphereProxy.baseColorAt] | 大陆层带限（30 km 足迹） |
 * | T2 | [TerrainSurfacePainter.baseColorInto] | 纹素地距 = 30 km 时同一条路径 |
 *
 * 判据：同一方向上的通道差 < [PALETTE_MATCH_EPSILON]（远严于设计阈值 0.02，
 * 因为两带此时走的是**同一个** `SurfaceColorizer.biomeColorInto`）。
 *
 * ## 刻意不锁的部分
 *
 * T2 在纹素地距远小于 30 km 时会加上山脉层（`heightForTexelM` 的带限足迹变小），
 * 颜色会**合理地**比 T1 更细。那不是底色漂移，是有意的 LOD 细节；锁住反而会
 * 禁止 T2 画山。所以本测试只对"同一采样尺度"比较。
 */
class BandPaletteHomologyTest {

    /** 参照地球：有大气、温带，色板走 EARTHLIKE（海洋 + 低地 + 高地 + 峰顶）。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 无大气荒漠天体：色板走 DESERT（无水，海平面以下也算干燥盆地）。 */
    private val arid = BodyScale.fromRadiusEarth(0.53, 0.38, hasAtmosphere = false, seed = 2_024L)

    /** 斜射主星方向（天体固定系）：保证明暗分界落在可见半球。 */
    private val sunDirectionBody = DoubleVec3(0.5, 0.4, -0.76).normalized()

    /**
     * 允许的通道差。
     *
     * 两带在同一采样尺度下走的是同一个 `biomeColorInto`，实测差应为 0；
     * 留 1e-4 只是吸收 `Float` 与 `Double` 的往返误差。设计阈值是 0.02，
     * 这里严 200 倍 —— 一旦有人把任一侧的色板 / 归一化 / 海平面改掉，立刻失败。
     */
    private val paletteMatchEpsilon = 1e-4f

    /** 采样方向：经纬网格 12 × 24，避开极点奇异。 */
    private fun sampleDirections(): List<DoubleVec3> {
        val directions = ArrayList<DoubleVec3>(12 * 24)
        for (latIndex in 0 until 12) {
            val latitude = (-75.0 + 150.0 * latIndex / 11.0) * PI / 180.0
            for (lonIndex in 0 until 24) {
                val longitude = (360.0 * lonIndex / 24.0) * PI / 180.0
                directions +=
                    DoubleVec3(
                        cos(latitude) * cos(longitude),
                        sin(latitude),
                        cos(latitude) * sin(longitude),
                    )
            }
        }
        return directions
    }

    /**
     * 构造一个"只在测试里用"的 T2 画师：帧与眼位都是恒等 / 远距。
     *
     * 底色路径只读 [field] 与 [body]，帧与眼位只影响法线细节与云 —— 本测试不碰那两层。
     */
    private fun painterOf(body: BodyScale, field: TerrainHeightField): TerrainSurfacePainter =
        TerrainSurfacePainter(
            body = body,
            field = field,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = sunDirectionBody,
            centerDirectionUnit = DoubleVec3(0.0, 0.0, -1.0),
            eyeDistanceM = 10.0 * body.radiusM,
            useVolumeMarch = false,
        )

    /** 在同一个纹素尺度上比较两带底色：通道差全部落在 [paletteMatchEpsilon] 内。 */
    private fun assertHomologous(body: BodyScale) {
        val field = TerrainHeightField.forBody(body)
        val painter = painterOf(body, field)
        val t2 = MutableLinearRgb()
        var worst = 0f
        var checkedLand = 0
        var checkedSea = 0
        val seaLevel = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body).seaLevel
        sampleDirections().forEachIndexed { index, direction ->
            val t1 = SphereProxy.baseColorAt(field, body, direction)
            val texelM = TerrainHeightField.CONTINENT_FOOTPRINT_M
            val heightM = field.heightForTexelM(direction, texelM)
            val usesRealAlbedo = painter.baseColorInto(direction.x, direction.y, direction.z, heightM, texelM, t2)
            assertFalse("程序化高度场不应有真实反照率（第 $index 个采样）", usesRealAlbedo)
            worst = maxOf(worst, channelDiff(t1, t2))
            val height01 = ((heightM / field.amplitudeM).coerceIn(-1.0, 1.0) + 1.0) * 0.5
            if (height01 < seaLevel) checkedSea += 1 else checkedLand += 1
        }
        assertTrue(
            "${body.seed}：两带底色最大通道差 $worst 应 ≤ $paletteMatchEpsilon",
            worst <= paletteMatchEpsilon,
        )
        assertTrue("样本里应同时有水域与陆地（否则比较没有意义）", checkedSea > 0 && checkedLand > 0)
    }

    /** 岩质有大气天体（类地色板）：两带底色同源。 */
    @Test
    fun `rocky earthlike body shares one base palette across bands`() {
        assertHomologous(earth)
    }

    /** 无大气荒漠天体（荒漠色板）：同样同源 —— 换色板不能只改一侧。 */
    @Test
    fun `airless desert body shares one base palette across bands`() {
        assertHomologous(arid)
    }

    /**
     * 两个不同种子都必须成立：同源是**结构**性质，不能靠某个种子恰好落在同一色带。
     */
    @Test
    fun `palette homology holds across seeds`() {
        (1..3).forEach { offset ->
            assertHomologous(earth.copy(seed = earth.seed + offset))
        }
    }

    /**
     * 光照层也是同一份实现：`shade` 与 `shadeInto` 在相同输入下逐通道相等。
     *
     * 这条把"底色差"与"明暗差"分开：如果将来有人在 T1 单独写一套 Lambert，
     * 跨带时大陆会变明暗，而底色测试仍然通过。
     */
    @Test
    fun `shading is the same implementation on both bands`() {
        val biome = MutableLinearRgb(0.32f, 0.41f, 0.18f)
        val normal = DoubleVec3(0.3, 0.5, -0.81).normalized()
        val immutable =
            SurfaceColorizer.shade(
                biome = LinearRgb(biome.red, biome.green, biome.blue),
                normal = normal,
                sunDirection = sunDirectionBody,
                distanceM = 0.0,
                viewDistanceM = 0.0,
                hasAtmosphere = earth.hasAtmosphere,
            )
        val mutable = MutableLinearRgb()
        SurfaceColorizer.shadeInto(
            biome = biome,
            normalX = normal.x,
            normalY = normal.y,
            normalZ = normal.z,
            sunX = sunDirectionBody.x,
            sunY = sunDirectionBody.y,
            sunZ = sunDirectionBody.z,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = earth.hasAtmosphere,
            out = mutable,
        )
        assertEquals(immutable.red, mutable.red, 1e-6f)
        assertEquals(immutable.green, mutable.green, 1e-6f)
        assertEquals(immutable.blue, mutable.blue, 1e-6f)
    }

    /**
     * T1 与 T2 使用同一份外观配方（色板 / 海平面唯一来源）。
     *
     * 这是上一条同源性的**前提**：配方若按带各生成一次，即使函数相同也会漂移。
     */
    @Test
    fun `both bands read one appearance source`() {
        val field = TerrainHeightField.forBody(earth)
        val painter = painterOf(earth, field)
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, earth)
        val t2 = MutableLinearRgb()
        val direction = DoubleVec3(0.0, 0.0, 1.0)
        painter.baseColorInto(
            x = direction.x,
            y = direction.y,
            z = direction.z,
            heightM = field.heightForTexelM(direction, TerrainHeightField.CONTINENT_FOOTPRINT_M),
            texelGroundM = TerrainHeightField.CONTINENT_FOOTPRINT_M,
            out = t2,
        )
        // 直接按配方的两段色板算一次：T2 的结果必须落在同一色带上（同一个 seaLevel 口径）
        val direct =
            SurfaceColorizer.biomeColor(
                heightRatio = field.heightForTexelM(direction, TerrainHeightField.CONTINENT_FOOTPRINT_M) /
                    field.amplitudeM,
                appearance = appearance,
            )
        assertEquals(direct.red, t2.red, paletteMatchEpsilon)
        assertEquals(direct.green, t2.green, paletteMatchEpsilon)
        assertEquals(direct.blue, t2.blue, paletteMatchEpsilon)
    }

    /** 两个颜色的最大单通道差。 */
    private fun channelDiff(a: LinearRgb, b: MutableLinearRgb): Float =
        maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))
}
