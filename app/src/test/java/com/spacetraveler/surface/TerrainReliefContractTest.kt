package com.spacetraveler.surface

import com.spacetraveler.celestial.noise.TcHashU32
import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.skin.EarthIdentity
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.surface.cdlod.CdlodBandBudget
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TerrainRelief`（地形生成途径）的**契约锁**。
 *
 * ## 为什么这组测试必须先写
 *
 * "多加一条途径"听起来无害，但它同时是四件事的共同前提：LOD 拼接、碰撞一致性、
 * 混合权重、以及 `TerrainHeightField` 那条"高度是位置的纯函数"。任何一条被破坏，
 * 表现都是**远距离偶发**（换个 LOD 才抖、绕一圈回来变样、混合比例一改地形跳一下），
 * 肉眼几乎抓不到。所以这里把三条契约直接写成断言：
 *
 * 1. 单位：`[-1, 1]`（乘 `amplitudeM` 之后必须能被夹紧、不产生负半径）；
 * 2. 纯函数：同输入同输出；
 * 3. 零值 = 该途径的海平面（真实高程的 0 m 必须落在 `seaLevel01Override`）。
 */
class TerrainReliefContractTest {

    /** 参照地球（真实半径、真实种子）。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 20_261_120L)

    /** 覆盖面较广的方向（含极点与零向量，退化分支必须走到）。 */
    private val directions =
        listOf(
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.0, -1.0, 0.0),
            DoubleVec3(1.0, 0.0, 0.0),
            DoubleVec3(0.31, -0.72, 0.62).normalized(),
            DoubleVec3(-0.45, 0.88, -0.15).normalized(),
            DoubleVec3(0.0, 0.0, 0.0),
        )

    /** 采样足迹：从几何足迹到大陆尺度（两条途径的淡出分支都要走到）。 */
    private val footprints = listOf(1.0, 250.0, 12_500.0, 120_000.0)

    /** 程序化途径：`[-1, 1]` 与"同输入同输出"。 */
    @Test
    fun `程序化途径输出有界且可复现`() {
        val relief = ProceduralTerrainRelief(earth.seed)
        for (direction in directions) {
            for (footprint in footprints) {
                val first = relief.heightPerAmplitude(direction.x, direction.y, direction.z, footprint)
                val second = relief.heightPerAmplitude(direction.x, direction.y, direction.z, footprint)
                assertEquals("程序化途径不稳定（$direction, 足迹 $footprint）", first, second, 0.0)
                assertTrue("程序化途径越界 $first（$direction, 足迹 $footprint）", abs(first) <= 1.0 + 1e-9)
            }
        }
    }

    /** 程序化途径必须与 `SurfaceTerrain` 逐点一致（抽取接口不能改数值）。 */
    @Test
    fun `程序化途径等于SurfaceTerrain的归一化高程`() {
        val relief = ProceduralTerrainRelief(earth.seed)
        val terrain = com.spacetraveler.celestial.terrain.SurfaceTerrain(seed = earth.seed)
        for (direction in directions) {
            for (footprint in footprints) {
                val expected =
                    (terrain.heightMeters(direction.x, direction.y, direction.z, footprint) *
                        (1.0 / ProceduralTerrainRelief.RELIEF_PEAK_SIGMAS_M))
                        .coerceIn(-1.0, 1.0)
                assertEquals(
                    "程序化途径与 SurfaceTerrain 不一致（$direction, 足迹 $footprint）",
                    expected,
                    relief.heightPerAmplitude(direction.x, direction.y, direction.z, footprint),
                    1e-12,
                )
            }
        }
    }

    /** 真实高程途径：振幅声明必须是"编码量程的低端"，否则珠峰与马里亚纳不在正确高度上。 */
    @Test
    fun `真实高程途径声明的振幅等于编码量程低端`() {
        val relief = ElevationDemTerrainRelief(syntheticSkin(), ProceduralTerrainRelief(earth.seed))
        assertEquals(-EarthSkin.ELEVATION_MIN_M, relief.preferredAmplitudeM!!, 0.0)
        assertTrue("真实高程途径必须声明读真实数据", relief.usesRealElevation)
        assertEquals("海平面必须落在归一化零点", 0.5, relief.seaLevel01Override!!, 0.0)
    }

    /**
     * 真实高程途径：**细节项**只在小于截止尺度时存在，且量级远小于 DEM 项。
     *
     * 判据用"同一条途径在两个足迹上的差"，这样 DEM 项自动抵消 —— 不需要另写一份
     * 完整的 DEM 采样（写了就是第二份实现，两份必然漂移）。
     * 上界 0.25 的含义：细节项最多贡献振幅的四分之一；超过它说明单位换算错了
     * （漏 `/11 500` 会把细节放大到与 DEM 同量级，山脊会重新"长出第二片大陆"）。
     */
    @Test
    fun `真实高程的细节项有界且在大足迹下归零`() {
        val relief = ElevationDemTerrainRelief(flatSkin(), ProceduralTerrainRelief(earth.seed))
        for (direction in directions) {
            val base = relief.heightPerAmplitude(direction.x, direction.y, direction.z, ElevationDemTerrainRelief.DETAIL_CUTOFF_FOOTPRINT_M)
            val fine = relief.heightPerAmplitude(direction.x, direction.y, direction.z, 1.0)
            val detail = fine - base
            assertTrue(
                "细节项超出振幅的 25%：$detail（$direction）",
                abs(detail) < 0.25,
            )
            assertTrue("真实高程途径越界：$fine（$direction）", abs(fine) <= 1.0 + 1e-9)
        }
    }

    /** 真实高程途径：巨大足迹下**只剩 DEM**（细节项必须归零，否则远处出现噪声墙）。 */
    @Test
    fun `巨大足迹下真实高程只剩DEM`() {
        val skin = syntheticSkin()
        val relief = ElevationDemTerrainRelief(skin, ProceduralTerrainRelief(earth.seed))
        val direction = DoubleVec3(0.31, -0.72, 0.62).normalized()
        val expected = skin.elevationMetersAt(direction.x, direction.y, direction.z) / -EarthSkin.ELEVATION_MIN_M
        val actual =
            relief.heightPerAmplitude(direction.x, direction.y, direction.z, ElevationDemTerrainRelief.DETAIL_CUTOFF_FOOTPRINT_M)
        assertEquals("巨大足迹下细节项没有归零", expected, actual, 1e-9)
    }

    /** 混合途径：权重和最简归一化（`6:4` 与 `60:40` 等价）。 */
    @Test
    fun `混合途径按权重和归一化`() {
        val first = ConstantRelief("a", 0.2)
        val second = ConstantRelief("b", 0.6)
        val blended =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(first, 60.0),
                    BlendedTerrainRelief.WeightedRelief(second, 40.0),
                ),
            )
        val direction = DoubleVec3(0.1, 0.2, 0.3)
        assertEquals(0.2 * 0.6 + 0.6 * 0.4, blended.heightPerAmplitude(direction.x, direction.y, direction.z, 1.0), 1e-12)
    }

    /**
     * 混合途径必须在**米**里相加，而不是把比例相加再乘一个统一振幅。
     *
     * 反例（修复前的实际行为，2026-11-20 撒哈拉实测）：程序化 6 km 基准的比例
     * 被乘上 11.5 km 的 DEM 振幅 ⇒ 那一条途径的起伏整体放大 1.9 倍，
     * `blend:60:40` 给出 −2 748.8 m，而按米线性叠加应是 −1 169 m。
     *
     * 这里用两条基准不同的常量途径：`a` 比例 0.2 / 基准 6 000 m ⇒ 1 200 m；
     * `b` 比例 0.6 / 基准 11 500 m ⇒ 6 900 m。60:40 ⇒ 3 480 m。
     * 比例口径则应是 `(0.2×60 + 0.6×40)/100 = 0.36`，折回 11.5 km 得 4 140 m ——
     * 两者差 660 m，正是"同一条途径被换了量程"的量。
     */
    @Test
    fun `混合途径在米里相加`() {
        val proceduralLike = ConstantRelief("proc", 0.2, preferredAmplitudeM = 6_000.0)
        val demLike = ConstantRelief("dem", 0.6, preferredAmplitudeM = 11_500.0)
        val blended =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(proceduralLike, 60.0),
                    BlendedTerrainRelief.WeightedRelief(demLike, 40.0),
                ),
            )
        assertEquals("混合基准取最大成员振幅", 11_500.0, blended.preferredAmplitudeM!!, 0.0)

        val meters = blended.heightMetersAt(0.1, 0.2, 0.3, 1.0, baseAmplitudeM = 6_000.0)
        assertEquals("米口径线性叠加：0.6×1200 + 0.4×6900", 3_480.0, meters, 1e-9)

        val ratio = blended.heightPerAmplitude(0.1, 0.2, 0.3, 1.0)
        assertEquals("比例口径 = 米 / 基准振幅", 3_480.0 / 11_500.0, ratio, 1e-12)

        // 接上高度场：上限 11.5 km、基准 6 km 时，几何拿到的就是米口径的 3 480 m。
        // 这条锁住"组合根把 baseAmplitudeM 传对了"—— 只传 amplitudeM 时这里会得到 4 140 m。
        val field =
            TerrainHeightField(
                bodySeed = earth.seed,
                amplitudeM = 11_500.0,
                baseAmplitudeM = 6_000.0,
                relief = blended,
            )
        assertEquals("高度场必须按基准换算米，而不是按上限", 3_480.0, field.heightM(0.1, 0.2, 0.3), 1e-9)
    }

    /**
     * 混合途径：海平面取**声明了覆盖值**的成员的加权平均。
     *
     * 成员 `a` 不声明（程序化途径就是这样，它依赖外观配方），所以只算 `b`：
     * 权重 3.0 的 0.5 —— 不是 `(0.5 × 3) / 4`，未声明的成员不参与（见类注释）。
     */
    @Test
    fun `混合途径海平面取声明值成员的加权平均`() {
        val blended =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(ConstantRelief("a", 0.0), 1.0),
                    BlendedTerrainRelief.WeightedRelief(ConstantRelief("b", 0.0, seaLevel01Override = 0.5), 3.0),
                ),
            )
        assertEquals(0.5, blended.seaLevel01Override!!, 1e-12)

        val plain =
            BlendedTerrainRelief(
                listOf(BlendedTerrainRelief.WeightedRelief(ConstantRelief("a", 0.0), 1.0)),
            )
        assertNull("成员都没有覆盖值时不该凭空造一个海平面", plain.seaLevel01Override)
    }

    /** 混合途径：空成员 / 全零权重必须在构造时就失败（否则会静默画成平面）。 */
    @Test(expected = IllegalArgumentException::class)
    fun `混合途径拒绝零权重和`() {
        BlendedTerrainRelief(
            listOf(BlendedTerrainRelief.WeightedRelief(ConstantRelief("a", 0.0), 0.0)),
        )
    }

    /** 工厂：未知标识退回程序化，且不需要真实数据时会去读它（分支要能走通）。 */
    @Test
    fun `工厂按标识选途径并在缺数据时降级`() {
        assertEquals(ProceduralTerrainRelief.ID, terrainReliefOf("procedural", earth.seed, null).id)
        assertEquals(
            "没有皮肤时必须降级而不是崩",
            ProceduralTerrainRelief.ID,
            terrainReliefOf(ElevationDemTerrainRelief.ID, earth.seed, null).id,
        )
        assertEquals(
            "未知标识必须降级",
            ProceduralTerrainRelief.ID,
            terrainReliefOf("does-not-exist", earth.seed, flatSkin()).id,
        )
        val dem = terrainReliefOf(ElevationDemTerrainRelief.ID, earth.seed, flatSkin())
        assertEquals(ElevationDemTerrainRelief.ID, dem.id)
        assertNotNull(dem.preferredAmplitudeM)
        assertEquals(1.0, dem.realElevationShare, 0.0)
        assertEquals(0.0, terrainReliefOf(dem.id, earth.seed, null).realElevationShare, 0.0)
    }

    /** 工厂：`blend:` 格式解析（含非法输入必须降级而不是抛异常）。 */
    @Test
    fun `混合标识解析与非法输入降级`() {
        assertEquals(Pair(60.0, 40.0), blendWeightsOf("blend:60:40"))
        assertNull("格式错必须是 null 而不是异常", blendWeightsOf("blend:60"))
        assertNull(blendWeightsOf("blend:a:b"))
        assertNull("负权重没有物理意义", blendWeightsOf("blend:-1:2"))
        assertNull("零和会让归一化除零", blendWeightsOf("blend:0:0"))
        assertNull(blendWeightsOf("procedural"))

        val blended = terrainReliefOf("blend:60:40", earth.seed, flatSkin())
        assertTrue("混合标识必须造出混合途径：${blended.id}", blended.id.startsWith("blend"))
        assertEquals("CDLOD 绑定的是归一化后的 DEM 权重，不是是否含真实数据", 0.4, blended.realElevationShare, 1e-12)
        assertEquals(
            "混合途径含真实高程，必须声明读真实数据",
            true,
            blended.usesRealElevation,
        )
    }

    /** BUG-0154/0153：模拟顶点高度链，比较飞控实际使用的接触面，而非只比较噪声表。 */
    @Test
    fun `南北纬镜像落点停靠时渲染高度与飞控同源且换带连续`() {
        val skin = syntheticSkin()
        for (latitude in listOf(42.0, -42.0)) {
            val up = EarthSkin.directionOfLatitudeLongitudeDeg(latitude, 90.0)
            val demM = skin.elevationMetersAt(up).toDouble()
            assertTrue("北陆南海不能对调", demM * latitude > 0)
            for (id in listOf("procedural", "earth-dem", "blend:60:40")) {
                val relief = terrainReliefOf(id, earth.seed, skin)
                for (water in listOf(true, false)) {
                    val field = TerrainHeightField(earth.seed, relief.preferredAmplitudeM ?: 6000.0,
                        relief = relief, baseAmplitudeM = 6000.0, hasLiquidWater = water)
                    // 顶点频带只到 1.8 m；几何足迹滤掉更短频带，允许 Float32 舍入。
                    val h = vertexElevationM(field, up, demM, 5.0)
                    assertEquals("$id $latitude", field.heightM(up), h, 0.02)
                    assertEquals(field.contactHeightM(up), if (water) maxOf(0.0, h) else h, 0.02)
                    for (band in TcHashU32.VERTEX_BANDS.drop(1)) {
                        val thresholdM = band.wavelengthM / CdlodBandBudget.NYQUIST_DIST_RATIO
                        val before = vertexElevationM(field, up, demM, thresholdM * (1 - 1e-8))
                        val after = vertexElevationM(field, up, demM, thresholdM * (1 + 1e-8))
                        assertEquals("整档跳变：$id ${band.wavelengthM} m", before, after, 0.001)
                    }
                }
            }
        }
    }

    /** 着色器 cdHeight 的独立参考：方向在天体固定系，高程与选级距离均为物理米。 */
    private fun vertexElevationM(field: TerrainHeightField, up: DoubleVec3, demM: Double, distanceM: Double): Double {
        val peakM = ProceduralTerrainRelief.RELIEF_PEAK_SIGMAS_M
        val seed = TcHashU32.foldBodySeed24(field.bodySeed)
        var fine = -SurfaceTerrain.seaLevelMeters
        var coarse = fine
        for (index in 0..CdlodBandBudget.maxBandForDistance(distanceM)) {
            val band = TcHashU32.VERTEX_BANDS[index]
            val wavelengthM = band.wavelengthM.toDouble()
            val fraction = (distanceM * 0.2 / wavelengthM - 1.0).coerceIn(0.0, 1.0)
            val fade = if (index == 0) 1.0 else 1.0 - fraction * fraction * (3.0 - 2.0 * fraction)
            val noise = TcHashU32.signedVertexNoise(band, TcHashU32.bandSeed32(seed, index),
                up.x.toFloat(), up.y.toFloat(), up.z.toFloat())
            val meters = noise * band.amplitudeM * fade
            fine += meters * SurfaceTerrain.bandWeightFor(wavelengthM, 1.0)
            coarse += meters * SurfaceTerrain.bandWeightFor(wavelengthM, 30000.0)
        }
        fine = fine.coerceIn(-peakM, peakM)
        val detail = fine - coarse.coerceIn(-peakM, peakM)
        val dem = demM + detail * abs(demM) / maxOf(1e-6, abs(demM) + abs(detail))
        val share = field.relief.realElevationShare
        return (fine * field.baseAmplitudeM / peakM * (1 - share) + dem.coerceIn(-11500.0, 11500.0) * share)
            .coerceIn(-field.amplitudeM, field.amplitudeM)
    }

    /** 需要真实数据的判定：程序化不需要，DEM 与混合都需要。 */
    @Test
    fun `需要真实数据的途径判定`() {
        assertTrue(!terrainReliefNeedsRealData(ProceduralTerrainRelief.ID))
        assertTrue(terrainReliefNeedsRealData(ElevationDemTerrainRelief.ID))
        assertTrue(terrainReliefNeedsRealData("blend:1:1"))
        assertTrue(!terrainReliefNeedsRealData("whatever"))
    }

    /** `TerrainHeightField` 必须把途径的海平面覆盖值透出来（画色方靠它判海陆）。 */
    @Test
    fun `高度场透出途径的海平面覆盖值`() {
        val procedural = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 6_000.0)
        assertNull("程序化途径不该覆盖色板海平面", procedural.seaLevel01Override)
        assertTrue(!procedural.usesRealElevation)

        val demField =
            TerrainHeightField(
                bodySeed = earth.seed,
                amplitudeM = 11_500.0,
                relief = ElevationDemTerrainRelief(flatSkin(), ProceduralTerrainRelief(earth.seed)),
            )
        assertEquals(0.5, demField.seaLevel01Override!!, 0.0)
        assertTrue(demField.usesRealElevation)
    }

    /** `forBody` 必须让途径自己声明振幅，同时仍受 `0.004 R` 上界约束。 */
    @Test
    fun `途径声明的振幅仍受半径上界约束`() {
        val dem = ElevationDemTerrainRelief(flatSkin(), ProceduralTerrainRelief(earth.seed))
        val earthField = TerrainHeightField.forBody(earth, relief = dem)
        assertEquals(-EarthSkin.ELEVATION_MIN_M, earthField.amplitudeM, 0.0)

        // 0.01 R⊕（约 64 km）的小天体：11.5 km 会超过 0.004R ≈ 254 m，必须被压下来
        val tiny = BodyScale.fromRadiusEarth(0.01, 0.3, hasAtmosphere = false, seed = 11L)
        val tinyField = TerrainHeightField.forBody(tiny, relief = dem)
        assertEquals(tiny.radiusM * TerrainHeightField.AMPLITUDE_RADIUS_LIMIT, tinyField.amplitudeM, 1e-9)
    }

    /** 只有真实地球这个名字才算地球（真实数据只有一份）。 */
    @Test
    fun `地球身份判据集中在一处`() {
        assertTrue(EarthIdentity.isEarth("地球"))
        assertTrue(!EarthIdentity.isEarth("火星"))
        assertTrue(!EarthIdentity.isEarth(null))
    }

    /**
     * **程序化途径没有真实反照率**：必须返回 `false`、且不改动传入的容器。
     *
     * 第二条同样重要：画色方会复用同一个 `biomeScratch`（先按真实反照率试、失败再查色板），
     * 若这里"失败却写了个黑"就会把底色整体抹掉 —— 表现为地面全黑，看起来像光照坏了。
     */
    @Test
    fun `程序化途径声称没有真实反照率且不写容器`() {
        val relief = ProceduralTerrainRelief(earth.seed)
        val out = MutableLinearRgb(0.25f, 0.5f, 0.75f)
        val written =
            relief.albedoInto(EARTH_DIRECTION.x, EARTH_DIRECTION.y, EARTH_DIRECTION.z, 500.0, out)
        assertTrue("程序化途径不该有真实反照率", !written)
        assertEquals("失败时不许写容器", 0.25f, out.red, 0.0f)
        assertEquals("失败时不许写容器", 0.5f, out.green, 0.0f)
        assertEquals("失败时不许写容器", 0.75f, out.blue, 0.0f)
    }

    /**
     * **真实高程途径的反照率来自同一张皮肤**：颜色必须等于 `EarthSkin` 对该方向、该足迹的采样。
     *
     * 这是「几何与颜色同源」的最小锁：两者分别指向同一份 `albedo_4096.png` 的不同用途，
     * 谁被换掉（例如误用程序化色板、或把足迹当成像素）都会在这里失败。
     */
    @Test
    fun `真实高程途径的反照率等于皮肤采样`() {
        val skin = syntheticSkin()
        val relief = ElevationDemTerrainRelief(skin, ProceduralTerrainRelief(earth.seed))
        val out = MutableLinearRgb()
        // 1 km 足迹 → 弧度约 1.57e-4（合成皮肤只有一级 mip，所以级数不影响这条断言）
        val footprintM = 1_000.0
        val written =
            relief.albedoInto(EARTH_DIRECTION.x, EARTH_DIRECTION.y, EARTH_DIRECTION.z, footprintM, out)
        assertTrue("真实高程途径必须给反照率", written)
        val footprintRad = footprintM / ElevationDemTerrainRelief.EARTH_MEAN_RADIUS_M
        val packed = skin.albedoSrgbAt(EARTH_DIRECTION, skin.levelForFootprintRad(footprintRad))
        assertEquals(EarthSkin.srgbByteToLinear((packed shr 16) and 0xFF), out.red, 1e-6f)
        assertEquals(EarthSkin.srgbByteToLinear((packed shr 8) and 0xFF), out.green, 1e-6f)
        assertEquals(EarthSkin.srgbByteToLinear(packed and 0xFF), out.blue, 1e-6f)
    }

    /**
     * `usesRealAlbedo` 必须与 `albedoInto` 的实际行为一致：它决定 T3 片元要不要用顶点色当底色。
     *
     * 为什么值得单独锁：这个布尔写反（程序化途径写 1）的后果是"地面颜色来自程序化色板、
     * 却被当成真实贴图"—— 画面依然正常，只是 87 m 带边界上会跳色，而且日志里看不出异常。
     */
    @Test
    fun `usesRealAlbedo 与 albedoInto 一致`() {
        val skin = syntheticSkin()
        val dem = ElevationDemTerrainRelief(skin, ProceduralTerrainRelief(earth.seed))
        val procedural = ProceduralTerrainRelief(earth.seed)
        assertTrue("真实高程途径必须声明有真实反照率", dem.usesRealAlbedo)
        assertTrue("程序化途径不该声明有真实反照率", !procedural.usesRealAlbedo)
        assertTrue("混入真实高程的混合途径也必须声明", BlendedTerrainRelief(
            listOf(
                BlendedTerrainRelief.WeightedRelief(procedural, 0.6),
                BlendedTerrainRelief.WeightedRelief(dem, 0.4),
            ),
        ).usesRealAlbedo)
    }

    /**
     * **混合途径的反照率必须按"有颜色的成员"重新归一**，不能被程序化成员的权重压暗。
     *
     * `blend:60:40` 里程序化只有高度、没有反照率；若把 0.6 留在分母里，
     * 剩下的真实颜色只剩 40% 亮度（实测观感：地面整体灰掉一档，像雾没散）。
     */
    @Test
    fun `混合途径的反照率不被无颜色成员压暗`() {
        val skin = syntheticSkin()
        val dem = ElevationDemTerrainRelief(skin, ProceduralTerrainRelief(earth.seed))
        val blended =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(ProceduralTerrainRelief(earth.seed), 0.6),
                    BlendedTerrainRelief.WeightedRelief(dem, 0.4),
                ),
            )
        val blendedOut = MutableLinearRgb()
        val aloneOut = MutableLinearRgb()
        assertTrue(
            "混合途径应继承真实反照率",
            blended.albedoInto(EARTH_DIRECTION.x, EARTH_DIRECTION.y, EARTH_DIRECTION.z, 1_000.0, blendedOut),
        )
        assertTrue(
            "单独取真实高程途径",
            dem.albedoInto(EARTH_DIRECTION.x, EARTH_DIRECTION.y, EARTH_DIRECTION.z, 1_000.0, aloneOut),
        )
        assertEquals("颜色不该被 0.6 的程序化权重稀释", aloneOut.red, blendedOut.red, 1e-6f)
        assertEquals(aloneOut.green, blendedOut.green, 1e-6f)
        assertEquals(aloneOut.blue, blendedOut.blue, 1e-6f)
    }

    /** 两条成员都没有反照率时，混合途径也必须诚实地说"没有"（否则画色方不会再查色板）。 */
    @Test
    fun `混合途径在全员无颜色时返回否`() {
        val blended =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(ProceduralTerrainRelief(earth.seed), 0.7),
                    BlendedTerrainRelief.WeightedRelief(
                        ConstantRelief(ElevationDemTerrainRelief.ID, 0.0),
                        0.3,
                    ),
                ),
            )
        val out = MutableLinearRgb(0.1f, 0.2f, 0.3f)
        val written =
            blended.albedoInto(EARTH_DIRECTION.x, EARTH_DIRECTION.y, EARTH_DIRECTION.z, 1_000.0, out)
        assertTrue("全员无颜色时必须返回 false", !written)
        assertEquals("失败时不许写容器", 0.1f, out.red, 0.0f)
    }

    /**
     * 海岸线护栏（纯函数部分）：**细节项永远不许把 DEM 的海陆符号翻过来**。
     *
     * 为什么这是硬不变量而不是"看起来合理"：画色方（T2 / T3 水面分支）只认
     * `heightM < 0` 判海，而反照率贴图的海岸线来自同一次烘焙。细节一越界，
     * 就会出现"贴图上是海、几何上是陆"（或反过来）—— 两块本应对齐的数据分家。
     */
    @Test
    fun `海岸线护栏不翻转海陆符号`() {
        val demValues = listOf(-12_000.0, -4_000.0, -620.0, -51.0, -0.5, 0.5, 51.0, 620.0, 4_000.0, 8_800.0)
        val detailValues = listOf(-3_000.0, -620.0, -51.0, -1.0, 0.0, 1.0, 51.0, 620.0, 3_000.0)
        for (dem in demValues) {
            for (detail in detailValues) {
                val tapered = ElevationDemTerrainRelief.taperDetailToDemSide(dem, detail)
                assertTrue(
                    "护栏后的细节必须小于 DEM 高差：dem=$dem detail=$detail tapered=$tapered",
                    abs(tapered) < abs(dem) + 1e-12,
                )
                assertTrue(
                    "海陆符号被翻转：dem=$dem detail=$detail 合成=${dem + tapered}",
                    Math.signum(dem) == Math.signum(dem + tapered),
                )
            }
        }
        assertEquals("海平面本身不造岛：0 m 处细节必须归零", 0.0, ElevationDemTerrainRelief.taperDetailToDemSide(0.0, 800.0), 0.0)
        assertEquals("0 m 处必须归零（负侧同理）", 0.0, ElevationDemTerrainRelief.taperDetailToDemSide(-0.0, -800.0), 0.0)
    }

    /** 海岸线护栏：远离海岸时几乎不衰减（否则"细节只在深海与山顶存在"）。 */
    @Test
    fun `海岸线护栏在远离海岸处几乎不衰减`() {
        val deepOcean = ElevationDemTerrainRelief.taperDetailToDemSide(-4_000.0, 620.0)
        assertTrue("深海 −4 000 m 处细节衰减过多：$deepOcean", deepOcean > 620.0 * 0.85)
        val inland = ElevationDemTerrainRelief.taperDetailToDemSide(5_000.0, -400.0)
        assertTrue("内陆 5 000 m 处细节衰减过多：$inland", inland < -400.0 * 0.9)
        assertEquals("大高差应几乎等于原细节", 620.0, ElevationDemTerrainRelief.taperDetailToDemSide(1e9, 620.0), 0.01)
    }

    /**
     * 海岸线护栏（真实资产部分）：**在 2048×1024 的真实高程上扫一遍，海陆零翻转**。
     *
     * 同时把"未加护栏时的翻转数"一并测出来 —— 这是这条护栏存在的依据：
     * 若那个数某天变成 0，说明数据或网格换了，护栏的收益需要重新评估，而不是"测试多余"。
     * 只解高程图（0.7 MB）：反照率用 8×4 占位，避免为一条符号断言解 4.8 MB 的 PNG。
     */
    @Test
    fun `真实资产上细节项不翻转海陆符号`() {
        val heightFile = java.io.File("src/main/assets/earth/height_2048.png")
        assertTrue("高程资产必须存在：${heightFile.absolutePath}", heightFile.isFile)
        val height = com.spacetraveler.skin.TestPngDecoder.decode(heightFile, stride = 2)
        val gray = ByteArray(height.argb.size) { (height.argb[it] and 0xFF).toByte() }
        val skin =
            EarthSkin.decode(
                albedoArgb = IntArray(8 * 4) { 0xff336699.toInt() },
                albedoWidth = 8,
                albedoHeight = 4,
                heightGray = gray,
                heightWidth = height.width,
                heightHeight = height.height,
            )
        val detail = ProceduralTerrainRelief(earth.seed)
        val guardedCrossings = ArrayList<String>()
        var rawCrossings = 0
        var samples = 0
        // 3° 网格（60 × 120 ≈ 7 200 点）：够密到覆盖海岸平原，又不至于让单测跑几十秒。
        var latitudeDeg = -87
        while (latitudeDeg <= 87) {
            var longitudeDeg = -180
            while (longitudeDeg < 180) {
                val direction =
                    EarthSkin.directionOfLatitudeLongitudeDeg(latitudeDeg.toDouble(), longitudeDeg.toDouble())
                val demMeters = skin.elevationMetersAt(direction.x, direction.y, direction.z).toDouble()
                val rawDetail =
                    (detail.heightPerAmplitude(direction.x, direction.y, direction.z, 1.0) -
                        detail.heightPerAmplitude(
                            direction.x,
                            direction.y,
                            direction.z,
                            ElevationDemTerrainRelief.DETAIL_CUTOFF_FOOTPRINT_M,
                        )) * ProceduralTerrainRelief.RELIEF_PEAK_SIGMAS_M
                if (Math.signum(demMeters) != Math.signum(demMeters + rawDetail)) rawCrossings++
                val guarded =
                    ElevationDemTerrainRelief.taperDetailToDemSide(demMeters, rawDetail)
                if (Math.signum(demMeters) != Math.signum(demMeters + guarded)) {
                    guardedCrossings += "%d,%d".format(latitudeDeg, longitudeDeg)
                }
                samples++
                longitudeDeg += 3
            }
            latitudeDeg += 3
        }
        assertEquals("护栏后仍有海陆翻转：$guardedCrossings", 0, guardedCrossings.size)
        println("海岸线护栏：未加护栏翻转 $rawCrossings / 样本 $samples（共 3° 网格）")
        assertTrue(
            "这条断言要能失败：未加护栏时应当存在翻转（实测 $rawCrossings/$samples），" +
                "为 0 说明高程数据或采样网格换了，需要重新评估护栏是否还有意义",
            rawCrossings > 0,
        )
    }

    /**
     * 混合途径的标识必须带上权重：缓存键靠它区分 `blend:60:40` 与 `blend:40:60`。
     *
     * 只拼成员 id 时两者同键，切权重后仍拿到旧地形（"改了没效果"）。
     */
    @Test
    fun `混合途径的标识带权重`() {
        val procedural = ProceduralTerrainRelief(earth.seed)
        val dem = ElevationDemTerrainRelief(flatSkin(), procedural)
        val leftFirst =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(procedural, 60.0),
                    BlendedTerrainRelief.WeightedRelief(dem, 40.0),
                ),
            )
        val rightFirst =
            BlendedTerrainRelief(
                listOf(
                    BlendedTerrainRelief.WeightedRelief(procedural, 40.0),
                    BlendedTerrainRelief.WeightedRelief(dem, 60.0),
                ),
            )
        assertTrue("标识必须仍是 blend 前缀（日志与指令都按它筛）：${leftFirst.id}", leftFirst.id.startsWith("blend"))
        assertTrue("标识必须含权重：${leftFirst.id}", leftFirst.id.contains("60.0") && leftFirst.id.contains("40.0"))
        assertTrue(
            "两种权重不能共用缓存键：${leftFirst.id} vs ${rightFirst.id}",
            leftFirst.id != rightFirst.id,
        )
    }

    // ────────────────────────── 测试替身与合成皮肤 ──────────────────────────

    /** 常量途径：混合公式的验证只需要一个可预测的数。 */
    private class ConstantRelief(
        override val id: String,
        private val value: Double,
        override val seaLevel01Override: Double? = null,
        override val preferredAmplitudeM: Double? = null,
    ) : TerrainRelief {
        override val label: String get() = id

        override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double = value
    }

    /**
     * 合成皮肤：**处处 0 m**，只用来把"细节项"从 DEM 项里分离出来。
     *
     * 用真实的 2048×1024 资产会让单测依赖 `assets/`（JVM 单测读不到），
     * 所以这里用 8×4 的最小合法尺寸，全部填成编码 0 m 的那个灰度值。
     */
    private fun flatSkin(): EarthSkin = skinOfElevation(0.0)

    /** 合成皮肤：高程随纬度变化，用来验证"巨大足迹下只剩 DEM"。 */
    private fun syntheticSkin(): EarthSkin = skinOfElevation(null)

    /**
     * 造一份 8×4 的皮肤。
     *
     * @param constantMeters 非 `null` 时全图都是这个高程（米）；`null` 时按纬度变化
     */
    private fun skinOfElevation(constantMeters: Double?): EarthSkin {
        val width = 8
        val height = 4
        val pixels = IntArray(width * height) { 0xff0066aa.toInt() }
        val gray = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val meters =
                    constantMeters
                        ?: (SYNTHETIC_SPAN_M * Math.sin(latitudeOfRow(y, height)))
                // 与 EarthSkin.decodeElevation 同一套量程：灰度 0..255 线性映射到 [MIN, MAX]
                val normalized =
                    ((meters - EarthSkin.ELEVATION_MIN_M) /
                        (EarthSkin.ELEVATION_MAX_M - EarthSkin.ELEVATION_MIN_M))
                        .coerceIn(0.0, 1.0)
                gray[y * width + x] = (normalized * 255.0).toInt().toByte()
            }
        }
        return EarthSkin.decode(
            albedoArgb = pixels,
            albedoWidth = width,
            albedoHeight = height,
            heightGray = gray,
            heightWidth = width,
            heightHeight = height,
        )
    }

    /** 第 [row] 行（0 = 北极）的中心纬度（弧度）。 */
    private fun latitudeOfRow(row: Int, height: Int): Double =
        Math.PI / 2.0 - Math.PI * (row + 0.5) / height

    private companion object {
        /** 合成高程的量程（米）：足够大，缩到灰度 8 位后仍能分辨。 */
        const val SYNTHETIC_SPAN_M = 8_000.0

        /**
         * 反照率采样的探针方向（撒哈拉附近，单位化）。
         *
         * 只要求"一个固定方向"：合成皮肤的底色处处相同，探针取哪一点都等价，
         * 但断言要与 `EarthSkin` 对**同一个方向**的采样相比，所以必须是常量而不是随机。
         */
        val EARTH_DIRECTION: DoubleVec3 = DoubleVec3(0.36, 0.39, 0.17).normalized()
    }
}
