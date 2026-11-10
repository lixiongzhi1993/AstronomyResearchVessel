package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TerrainHeightField` 的**纯函数性质锁**（`design/landing-and-terrain.md` §5.1 / §5.2）。
 *
 * ## 锁的是什么
 *
 * 高度必须是"方向的纯函数"：同方向 → 同高度，与块地址、级别、调用顺序无关。
 * 这一条倒了，会同时坏三处 —— 不同 LOD 相邻块对不上、碰撞与渲染不一致、
 * 卸载重生成地形变样。三者都是"跑起来才偶发"的缺陷，所以必须在 JVM 单测里钉住。
 *
 * 另外锁两条物理上界：`|h| ≤ amp`（否则会算出负半径）与 `amp < 0.004R`（§5.2）。
 */
class TerrainHeightFieldTest {

    /** 参照地球；种子固定，保证断言可复现。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 20_261_102L)

    /** 地球上的地形场（振幅 6 km）。 */
    private val field = TerrainHeightField.forBody(earth)

    /** 一组覆盖面较广的方向（含极点附近），避免"只在赤道附近成立"。 */
    private val sampleDirections: List<DoubleVec3> =
        buildList {
            add(DoubleVec3(0.0, 1.0, 0.0))
            add(DoubleVec3(0.0, -1.0, 0.0))
            add(DoubleVec3(1.0, 0.0, 0.0))
            for (latitudeDeg in -85..85 step 17) {
                for (longitudeDeg in 0 until 360 step 23) {
                    val lat = Math.toRadians(latitudeDeg.toDouble())
                    val lon = Math.toRadians(longitudeDeg.toDouble())
                    add(
                        DoubleVec3(
                            kotlin.math.cos(lat) * kotlin.math.cos(lon),
                            kotlin.math.sin(lat),
                            kotlin.math.cos(lat) * kotlin.math.sin(lon),
                        ).normalized(),
                    )
                }
            }
        }

    /** 同方向必须给同一高度（三次调用完全一致）。 */
    @Test
    fun `同方向高度可复现`() {
        for (direction in sampleDirections) {
            val first = field.heightM(direction)
            val second = field.heightM(direction)
            assertEquals("方向 ${direction.describe()} 的高度不稳定", first, second, 0.0)
        }
    }

    /** 不同种子必须给出不同地形（否则种子没进哈希）。 */
    @Test
    fun `不同种子给出不同地形`() {
        val other = TerrainHeightField.forBody(earth.copy(seed = earth.seed + 1))
        val direction = DoubleVec3(0.3, 0.6, -0.74).normalized()
        assertNotEquals(field.heightM(direction), other.heightM(direction), 1e-6)
    }

    /** `|h| ≤ amp`：高度不能超过振幅，否则"半径 + 高度"可能变负。 */
    @Test
    fun `高度不超过振幅`() {
        val amplitude = field.amplitudeM
        for (direction in sampleDirections) {
            val height = field.heightM(direction)
            assertTrue(
                "方向 ${direction.describe()} 的高度 $height 超出 ±$amplitude",
                abs(height) <= amplitude + 1e-9,
            )
        }
    }

    /**
     * 振幅上界：`amp < 0.004 × 半径`（§5.2）。
     *
     * 小天体（0.01 R⊕ ≈ 64 km）上 6 km 的振幅会超过上界，必须被压下来。
     */
    @Test
    fun `小天体振幅被压到半径上限以内`() {
        val tiny = BodyScale.fromRadiusEarth(0.01, 0.3, hasAtmosphere = false, seed = 11L)
        val tinyField = TerrainHeightField.forBody(tiny)
        val limit = tiny.radiusM * TerrainHeightField.AMPLITUDE_RADIUS_LIMIT
        assertTrue("振幅 ${tinyField.amplitudeM} 应 ≤ 上限 $limit", tinyField.amplitudeM <= limit)
        // 上限本身也必须被用到（不能因为压过头而完全没有地形）
        assertEquals(limit, tinyField.amplitudeM, 1e-9)
    }

    /**
     * 同方向不同 LOD 一致：块地址变化不影响高度。
     *
     * 用同一物理位置从"父块角点"和"子块角点"两条路径取方向，高度必须逐位相同。
     */
    @Test
    fun `不同块地址在同一方向给出同一高度`() {
        val parent = TerrainChunkKey(bodySeed = earth.seed, face = 0, level = 5, x = 3, y = 4)
        val child = parent.children()[3]
        val fromParent = parent.directionAt(1.0, 1.0)
        val fromChild = child.directionAt(1.0, 1.0)
        assertEquals(0.0, fromParent.distanceTo(fromChild), 1e-12)
        assertEquals(field.heightM(fromParent), field.heightM(fromChild), 0.0)
    }

    /** 法线必须是单位向量，且处处有限（极点也不能出 NaN）。 */
    @Test
    fun `法线处处是单位向量`() {
        for (direction in sampleDirections) {
            val normal = field.normalAt(direction, earth.radiusM)
            assertEquals("方向 ${direction.describe()} 的法线不是单位向量", 1.0, normal.length(), 1e-9)
            assertTrue("方向 ${direction.describe()} 的法线含 NaN", normal.x.isFinite() && normal.y.isFinite() && normal.z.isFinite())
        }
    }

    /**
     * 平坦时法线必须几乎等于径向；有起伏时必须明显偏离径向。
     *
     * 这条同时验证两件事：差分尺度的量纲是对的（不是差了一个半径因子），
     * 以及"光照不依赖网格"这件事真的成立。
     */
    @Test
    fun `平坦地形法线贴径向 起伏地形法线偏离`() {
        val flat = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 1e-6)
        val bumpy = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 6_000.0)
        val direction = DoubleVec3(0.42, 0.55, -0.72).normalized()

        val flatNormal = flat.normalAt(direction, earth.radiusM)
        assertEquals("平坦地形的法线应等于径向", 1.0, DoubleVec3.dot(flatNormal, direction), 1e-6)

        val bumpyNormal = bumpy.normalAt(direction, earth.radiusM)
        assertTrue(
            "起伏地形的法线偏离径向太少：dot=${DoubleVec3.dot(bumpyNormal, direction)}",
            DoubleVec3.dot(bumpyNormal, direction) < 0.9999,
        )
    }

    /** 频率是常量：小天体与地球的山形尺度按"角度"相同（§5.3 的"同一张级别表"）。 */
    @Test
    fun `基础频率与半径无关`() {
        val small = TerrainHeightField.forBody(
            BodyScale.fromRadiusEarth(0.1, 0.5, hasAtmosphere = false, seed = 3L),
        )
        assertEquals(TerrainHeightField.BASE_FREQUENCY, field.baseFrequency, 0.0)
        assertEquals(TerrainHeightField.BASE_FREQUENCY, small.baseFrequency, 0.0)
    }

    /** 非法的振幅 / 频率必须在构造时就失败。 */
    @Test(expected = IllegalArgumentException::class)
    fun `零振幅被拒绝`() {
        TerrainHeightField(bodySeed = 1L, amplitudeM = 0.0)
    }

    /** 非法的频率必须在构造时就失败。 */
    @Test(expected = IllegalArgumentException::class)
    fun `非正频率被拒绝`() {
        TerrainHeightField(bodySeed = 1L, amplitudeM = 100.0, baseFrequency = 0.0)
    }
}
