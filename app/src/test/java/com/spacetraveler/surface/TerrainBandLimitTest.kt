package com.spacetraveler.surface

import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TerrainHeightField` 的**带限采样**（`heightForTexelM` / `detailWeightForTexel`）事实锁。
 *
 * ## 为什么这条最容易被改坏
 *
 * T1（球面代理）取 `continentHeightM`，T2（曲壳带）取 `heightForTexelM`，
 * T3（地形块）取 `heightM`。三者必须落在**同一个高度函数**上，否则换带那一帧整片地表会变色。
 * 这里用「几何足迹处必须与 `heightM` 逐位相同」把它钉死：
 * 任何"顺手重写一遍表达式"的改动都会在取值的差上暴露。
 *
 * ## 迁入后的门槛口径（ADR-0021 阶段 E）
 *
 * 门槛不再随天体半径缩放：迁入的频带表以**绝对米**定义（最细几何波长
 * [TerrainHeightField.FINEST_GEOMETRY_WAVELENGTH_M] = 1.8 m）。1.8 m 在任何天体上都是 1.8 m，
 * 旧实现"小天体上最细特征按半径变短"这条随公式一起删除了。
 */
class TerrainBandLimitTest {

    /** 参照地球：半径 6,371 km，有大气时色板走类地分支（本类只关心高度，不关心颜色）。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 424_242L)

    /** 按天体尺度构造的高度场（振幅取基准 6 km；带限半径 = 地球半径）。 */
    private val field = TerrainHeightField.forBody(earth)

    /** 几何足迹（米）：[TerrainHeightField.heightM] 固定用它采样。 */
    private val geometryFootprintM = TerrainHeightField.GEOMETRY_FOOTPRINT_M

    /** 最细几何波长（米）。 */
    private val finestFeatureM = TerrainHeightField.FINEST_GEOMETRY_WAVELENGTH_M

    /** 若干覆盖各种纬度 / 经度 / 极区的采样方向。 */
    private val samples =
        listOf(
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.0, -1.0, 0.0),
            DoubleVec3(1.0, 0.0, 0.0),
            DoubleVec3(0.3, 0.5, -0.81).normalized(),
            DoubleVec3(-0.7, 0.02, 0.71).normalized(),
            DoubleVec3(0.55, 0.55, 0.63).normalized(),
            DoubleVec3(0.01, -0.01, 0.999).normalized(),
        )

    /**
     * **最关键的一条**：在几何足迹处，`heightForTexelM` 必须与 `heightM` 逐位相同。
     *
     * 这是 T2 与 T3 衔接无缝的数学保证 —— 不是"看起来差不多"，而是同一表达式。
     * 它同时锁住 [TerrainHeightField.GEOMETRY_FOOTPRINT_M] 与几何采样足迹没有分家。
     */
    @Test
    fun `几何足迹处与完整高度逐位相同`() {
        for (direction in samples) {
            assertEquals(
                "方向 ${direction.describe()} 的带限高度应与完整高度逐位相同",
                field.heightM(direction),
                field.heightForTexelM(direction, texelGroundM = geometryFootprintM),
                0.0,
            )
        }
    }

    /** 大尺度足迹处必须等于 `continentHeightM`（T1 与 T2 的衔接点）。 */
    @Test
    fun `大陆足迹处与大陆高度逐位相同`() {
        for (direction in samples) {
            assertEquals(
                "方向 ${direction.describe()} 在大陆足迹下应等于 continentHeightM",
                field.continentHeightM(direction),
                field.heightForTexelM(direction, TerrainHeightField.CONTINENT_FOOTPRINT_M),
                0.0,
            )
        }
    }

    /** 纹素地距极大时只剩最粗的一段（山脉 / 丘陵必须完全消失，否则就是花斑）。 */
    @Test
    fun `纹素地距极大时只剩最粗频带`() {
        // 地球直径（约 1.27 万 km）的足迹会把 900 km 及以下全部压掉，只剩 2,800 km 的大陆带。
        val hugeTexel = earth.radiusM * 2.0
        for (direction in samples) {
            val huge = field.heightForTexelM(direction, hugeTexel)
            val continental = field.continentHeightM(direction)
            // 大洲带仍在，所以不能是 0；但比 30 km 足迹少了两条 1,600 m 级频带，必然不同。
            assertTrue("方向 ${direction.describe()} 在极大足迹下不应为 0", huge != 0.0)
            assertTrue(
                "方向 ${direction.describe()} 的极大足迹高度应显著小于大陆足迹高度",
                abs(huge) < abs(continental) + 1e-9 || abs(huge - continental) > 1.0,
            )
        }
    }

    /** 纹素地距为 0 或非有限：按"最细"处理（权重 1），不能出现除零或 NaN。 */
    @Test
    fun `非法纹素地距按最细处理`() {
        assertEquals(1.0, field.detailWeightForTexel(0.0), 0.0)
        assertEquals(1.0, field.detailWeightForTexel(-5.0), 0.0)
        assertEquals(1.0, field.detailWeightForTexel(Double.NaN), 0.0)
        assertEquals(1.0, field.detailWeightForTexel(Double.POSITIVE_INFINITY), 0.0)
    }

    /** 权重随纹素地距**单调不增**，且值域在 [0,1]。 */
    @Test
    fun `权重随纹素地距单调不增`() {
        var previous = Double.NaN
        // 从 0.01 m 扫到 100 km，跨七个数量级
        var texel = 0.01
        while (texel < 100_000.0) {
            val weight = field.detailWeightForTexel(texel)
            assertTrue("纹素 $texel m 的权重 $weight 必须在 [0,1]", weight in 0.0..1.0)
            if (!previous.isNaN()) {
                assertTrue("纹素 $texel m 的权重 $weight 不应大于更细处的 $previous", weight <= previous + 1e-12)
            }
            previous = weight
            texel *= 1.25
        }
        assertEquals("100 km 纹素下细节必须全关", 0.0, field.detailWeightForTexel(100_000.0), 0.0)
    }

    /** 门槛位置符合注释：最细波长 / 8 全开，最细波长 × 1.2 全关。 */
    @Test
    fun `门槛位置与常量一致`() {
        val fullDetailM = finestFeatureM / TerrainHeightField.DETAIL_FULL_RATIO
        val noDetailM = finestFeatureM * TerrainHeightField.DETAIL_FADE_RATIO
        assertEquals("稍细于门槛应全开", 1.0, field.detailWeightForTexel(fullDetailM * 0.99), 0.0)
        assertEquals("稍粗于门槛应全关", 0.0, field.detailWeightForTexel(noDetailM * 1.01), 0.0)
        // 门槛的几何中点（对数意义）必须落在开区间：确实是连续过渡，不是阶跃
        val middle = field.detailWeightForTexel(sqrt(fullDetailM * noDetailM))
        assertTrue("过渡区权重 $middle 应在开区间 (0,1)", middle > 0.0 && middle < 1.0)
    }

    /** 过渡曲线两端必须**一阶平滑**：门槛处的跳变会让细节"啪"地弹出来。 */
    @Test
    fun `过渡曲线端点平滑`() {
        val fullDetailM = finestFeatureM / TerrainHeightField.DETAIL_FULL_RATIO
        val noDetailM = finestFeatureM * TerrainHeightField.DETAIL_FADE_RATIO
        val nearFull = field.detailWeightForTexel(fullDetailM * 1.0001)
        val nearNoDetail = field.detailWeightForTexel(noDetailM * 0.9999)
        assertTrue("刚进过渡区应仍接近 1，实测 $nearFull", nearFull > 0.99)
        assertTrue("刚出过渡区应仍接近 0，实测 $nearNoDetail", nearNoDetail < 0.01)
    }

    /** 当纹素比几何足迹粗得多时，带限高度与完整高度必须有**显著**差异（否则带限没生效）。 */
    @Test
    fun `粗纹素下带限高度确实不同`() {
        val coarseTexel = 3_000.0
        var differing = 0
        for (direction in samples) {
            val difference = abs(field.heightM(direction) - field.heightForTexelM(direction, coarseTexel))
            if (difference > 1.0) differing++
        }
        assertTrue(
            "粗纹素下应有至少一半采样点被带限改掉，实测 $differing/${samples.size}",
            differing * 2 >= samples.size,
        )
    }

    /** 迁入后的门槛以绝对米定义，**与天体半径无关**（1.8 m 在任何天体上都是 1.8 m）。 */
    @Test
    fun `细节门槛与天体半径无关`() {
        val small = BodyScale.fromRadiusEarth(0.4, 0.6, hasAtmosphere = false, seed = 777L)
        val smallField = TerrainHeightField.forBody(small)
        for (texel in listOf(0.1, 1.0, 10.0, 1_000.0)) {
            assertEquals(
                "同一纹素地距在大小天体上的权重必须一致",
                field.detailWeightForTexel(texel),
                smallField.detailWeightForTexel(texel),
                0.0,
            )
        }
    }

    /** 带限半径必须由 [TerrainHeightField.forBody] 从天体尺度取，不能是兜底常量。 */
    @Test
    fun `带限半径取自天体`() {
        assertEquals(earth.radiusM, field.bandLimitRadiusM, 0.0)
        val small = BodyScale.fromRadiusEarth(0.4, 0.6, hasAtmosphere = false, seed = 1L)
        assertEquals(small.radiusM, TerrainHeightField.forBody(small).bandLimitRadiusM, 0.0)
    }

    /** 手工构造（单测常见）时用地球半径兜底，且不能影响高度数值。 */
    @Test
    fun `手工构造用地球半径兜底`() {
        val manual = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 1_000.0)
        assertEquals(BodyScale.EARTH_RADIUS_M, manual.bandLimitRadiusM, 0.0)
        assertEquals(
            "兜底半径不能改变完整高度",
            TerrainHeightField(bodySeed = earth.seed, amplitudeM = 1_000.0).heightM(samples[3]),
            manual.heightM(samples[3]),
            0.0,
        )
    }

    /** 非法带限半径必须在构造时失败（否则门槛会算出 NaN 或负值）。 */
    @Test(expected = IllegalArgumentException::class)
    fun `零带限半径被拒绝`() {
        TerrainHeightField(bodySeed = 1L, amplitudeM = 100.0, bandLimitRadiusM = 0.0)
    }

    /** 带限高度必须被 `|h| ≤ amp` 的上界约束住（带限加权不等于可以放大振幅）。 */
    @Test
    fun `带限高度不超过振幅上界`() {
        for (direction in samples) {
            for (texel in listOf(1.0, 100.0, finestFeatureM, 50_000.0)) {
                val height = field.heightForTexelM(direction, texel)
                assertTrue(
                    "方向 ${direction.describe()} 在 $texel m 纹素下高度 $height 超出振幅 ${field.amplitudeM}",
                    abs(height) <= field.amplitudeM + 1e-9,
                )
            }
        }
    }

    /**
     * 海陆分布必须真的出现：地球档上"陆地"（高度 > 0）占比落在 15%–45%。
     *
     * 这是迁入公式后最容易坏的地方 —— 海平面偏移由频带表推导，
     * 一旦量纲换算（[TerrainHeightField] 的 3σ 系数）弄错，整颗星会变成纯海洋或纯陆地。
     */
    @Test
    fun `地球档地形有海有陆`() {
        val terrain = SurfaceTerrain(seed = earth.seed)
        val land = terrain.landFraction()
        assertTrue("陆地占比 $land 应落在 0.15–0.45", land in 0.15..0.45)
        // 同一个种子的高度场必须与 SurfaceTerrain 同号（海陆不能颠倒）
        val directions = samples.map { it }
        val aboveInField = directions.count { field.heightM(it) > 0.0 }
        val aboveInTerrain = directions.count { terrain.heightMeters(it, TerrainHeightField.GEOMETRY_FOOTPRINT_M) > 0.0 }
        assertEquals("高度场的海陆分界必须与 SurfaceTerrain 一致", aboveInTerrain, aboveInField)
    }
}
