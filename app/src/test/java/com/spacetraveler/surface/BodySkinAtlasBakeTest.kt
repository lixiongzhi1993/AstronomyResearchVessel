package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.skin.EarthDiscBake
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体远景图集的烘焙（P1 原型，2026-12-11）。
 *
 * 锁四件事：
 *
 * 1. **可复现**：同一 `(种子, 天体, 高度场)` 两次烘焙逐像素相同（否则 A/B 不可比）；
 * 2. **不透明**：alpha 全 255（半透明图集会让 S 壳的 OPAQUE 材质透出背面）；
 * 3. **与 UV 同源**：纹素中心方向的颜色 = 该方向 `baseColorAt` 的 sRGB —— 这条
 *    同时锁住"图集内容"与"UV 朝向"（`v` 反了会在这里失败）；
 * 4. **先混云再受光 = 先受光再混云**：旧顶点色口径与新图集口径逐值等价，
 *    允许的差只来自浮点顺序（阈值 1e-4）。
 */
class BodySkinAtlasBakeTest {

    /** 小图集：测试只判公式，不判纹素密度（16² 足够避免 65 536 次噪声求和）。 */
    private val faceSize = 16

    private val airless =
        BodyScale(radiusM = 3_389_500.0, gravityG = 0.38, hasAtmosphere = false, seed = 0x4A2031L)

    private val cloudy =
        BodyScale(radiusM = 6_371_000.0, gravityG = 1.0, hasAtmosphere = true, seed = 0x1EAF_2026L)

    private fun field(body: BodyScale) = TerrainHeightField.forBody(body)

    @Test
    fun `同一输入两次烘焙逐像素相同`() {
        val first = BodySkinAtlasBake.bake(field(cloudy), cloudy, faceSize)
        val second = BodySkinAtlasBake.bake(field(cloudy), cloudy, faceSize)
        var differing = 0
        for (index in first.pixels.indices) {
            if (first.pixels[index] != second.pixels[index]) differing++
        }
        assertEquals("同种子两次烘焙必须有逐像素相同的图集（不同 $differing 个）", 0, differing)
    }

    @Test
    fun `图集 alpha 全不透明`() {
        val atlas = BodySkinAtlasBake.bake(field(cloudy), cloudy, faceSize)
        var transparent = 0
        for (pixel in atlas.pixels) {
            if ((pixel ushr 24) and 0xFF != 255) transparent++
        }
        assertEquals("图集必须整张不透明（否则壳的 OPAQUE 材质会透出背面）", 0, transparent)
    }

    @Test
    fun `纹素颜色等于该方向色带的 sRGB`() {
        val body = airless
        val heightField = field(body)
        val atlas = BodySkinAtlasBake.bake(heightField, body, faceSize)
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            for (column in 0 until faceSize step 3) {
                for (row in 0 until faceSize step 3) {
                    val direction = CubeSphereAtlas.directionOfTexel(face, column, row, faceSize)
                    val expected = SphereProxy.baseColorAt(heightField, body, direction)
                    val argb = atlas.argbAt(face, column, row)
                    val actualRed = (argb shr 16) and 0xFF
                    val actualGreen = (argb shr 8) and 0xFF
                    val actualBlue = argb and 0xFF
                    assertByteNear("面 $face 纹素 ($column,$row) 红", EarthDiscBake.srgbByteOf(expected.red), actualRed)
                    assertByteNear("面 $face 纹素 ($column,$row) 绿", EarthDiscBake.srgbByteOf(expected.green), actualGreen)
                    assertByteNear("面 $face 纹素 ($column,$row) 蓝", EarthDiscBake.srgbByteOf(expected.blue), actualBlue)
                }
            }
        }
    }

    @Test
    fun `等距圆柱皮肤与色带同源且行 0 在北半球`() {
        val body = airless
        val heightField = field(body)
        val width = 64
        val height = 32
        val skin = BodySkinAtlasBake.bakeEquirect(heightField, body, width, height)
        assertEquals("等距圆柱宽高必须与请求一致", width * height, skin.pixels.size)
        // 行 0 的纹素中心必须落在北半球（v 反了会把南北半球镜像）
        assertTrue(
            "行 0 必须对应北纬（y > 0.9），实际 y=${BodySkinAtlasBake.directionOfEquirectTexel(0, 0, width, height).y}",
            BodySkinAtlasBake.directionOfEquirectTexel(0, 0, width, height).y > 0.9,
        )
        assertTrue(
            "最后一行必须对应南纬（y < −0.9）",
            BodySkinAtlasBake.directionOfEquirectTexel(0, height - 1, width, height).y < -0.9,
        )
        // 纹素颜色 = 该方向色带的 sRGB（与立方球图集同一条取色函数）
        for (row in 0 until height step 5) {
            for (column in 0 until width step 5) {
                val direction = BodySkinAtlasBake.directionOfEquirectTexel(column, row, width, height)
                val expected = SphereProxy.baseColorAt(heightField, body, direction)
                val argb = skin.pixels[row * width + column]
                assertByteNear("等距圆柱 ($column,$row) 红", EarthDiscBake.srgbByteOf(expected.red), (argb shr 16) and 0xFF)
                assertByteNear("等距圆柱 ($column,$row) 绿", EarthDiscBake.srgbByteOf(expected.green), (argb shr 8) and 0xFF)
                assertByteNear("等距圆柱 ($column,$row) 蓝", EarthDiscBake.srgbByteOf(expected.blue), argb and 0xFF)
                assertEquals("等距圆柱皮肤必须整张不透明", 255, (argb ushr 24) and 0xFF)
            }
        }
    }

    @Test
    fun `光照不过曝时两种合成顺序逐值等价`() {
        val body = cloudy
        val heightField = field(body)
        // 无主星 ⇒ 只剩环境光（L < 1）：两条路径都不触发钳位，必须逐值相等
        var worst = 0f
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            for (column in 0 until faceSize step 5) {
                for (row in 0 until faceSize step 5) {
                    val direction = CubeSphereAtlas.directionOfTexel(face, column, row, faceSize)
                    val difference =
                        BodySkinAtlasBake.verifyShadeCommutation(
                            field = heightField,
                            body = body,
                            direction = direction,
                            sunDirection = DoubleVec3.ZERO,
                        )
                    if (difference > worst) worst = difference
                }
            }
        }
        assertTrue("环境光下两种合成顺序的最大差应 < 1e-5，实际 $worst", worst < 1e-5f)
    }

    @Test
    fun `有主星时两条路径的差只来自过曝钳位且不超过零点一二`() {
        val body = cloudy
        val heightField = field(body)
        val sun = DoubleVec3(0.8, 0.2, -0.56).normalized()
        var worst = 0f
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            for (column in 0 until faceSize step 5) {
                for (row in 0 until faceSize step 5) {
                    val direction = CubeSphereAtlas.directionOfTexel(face, column, row, faceSize)
                    val difference =
                        BodySkinAtlasBake.verifyShadeCommutation(
                            field = heightField,
                            body = body,
                            direction = direction,
                            sunDirection = sun,
                        )
                    if (difference > worst) worst = difference
                }
            }
        }
        // 上界 ≈ 1 − 最暗底色。0.12 是"只有过曝区"的实测上界；超过说明还有别的非线性项
        assertTrue("两条合成顺序的最大差应 < 0.12（只来自钳位顺序），实际 $worst", worst < 0.12f)
    }

    @Test
    fun `有大气的天体图集里能找到被云提亮的纹素`() {
        val body = cloudy
        val heightField = field(body)
        val atlas = BodySkinAtlasBake.bake(heightField, body, faceSize)
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        val sampler = CloudField.Sampler(body.seed, CloudDeck.of(AtmosphereProfile.of(body)))
        var cloudTexels = 0
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            for (column in 0 until faceSize step 2) {
                for (row in 0 until faceSize step 2) {
                    val direction = CubeSphereAtlas.directionOfTexel(face, column, row, faceSize)
                    val density =
                        sampler.proxyDensity(
                            direction.x,
                            direction.y,
                            direction.z,
                            CubeSphereAtlas.texelAngleRad(faceSize),
                            appearance.cloudCoverage,
                        )
                    if (density <= 0.5) continue
                    val biome = SphereProxy.baseColorAt(heightField, body, direction)
                    val argb = atlas.argbAt(face, column, row)
                    val atlasBlue = argb and 0xFF
                    // 云是白（线性 ≈ 0.95），一定比该方向的底色亮：
                    // 只要有一部分纹素满足，就说明云真的进了图集而不是只进了顶点色
                    if (abs(atlasBlue - EarthDiscBake.srgbByteOf(biome.blue)) > 2) cloudTexels++
                }
            }
        }
        assertTrue("有大气天体的图集里应出现被云改写的纹素，实际 $cloudTexels 个", cloudTexels > 0)
    }

    private fun assertByteNear(what: String, expected: Int, actual: Int) {
        assertTrue("$what 应接近 $expected，实际 $actual", abs(expected - actual) <= 2)
    }
}
