package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.testing.channelStatsOf
import com.spacetraveler.testing.pixelDiffStat
import com.spacetraveler.testing.writeSurfaceImagePng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **地貌的离线出图**（缺口 #19 / `P2-B5` 的"出图"判据）。
 *
 * ## 为什么用离线管线而不是模拟器截图
 *
 * 运行时舷窗里画的 T2 地表走的就是 [SurfaceViewRasterizer] + [TerrainSurfacePainter]
 * 这条管线（同一个光栅器、同一个 `TerrainHeightField`、同一套色板），
 * 平台只多做一步"把图像上传成贴图"。所以这里烘出来的图与窗内看到的**同源**，
 * 而它可以直接落成 `artifacts/t2/landform-*.png` 给开发人员看 —— 不必去和
 * 模拟器的舱室 / 取景搏斗（`emulator-screenshot` 技能里那条"模拟器相机没有设置 API"）。
 *
 * ## 这条测试同时是 A/B
 *
 * 同一颗火星、同一机位、同一太阳方向，只有"叠不叠地貌"不同：
 * [landformReliefOf] 装饰前后的两张图必须**明显不同**，而装饰前后必须是
 * **同一份基础途径**（否则差出来的那部分不能算给地貌）。
 *
 * 它**不**验证：贴图上传、实体摆位、Portal 裁剪、GPU 着色器（那条路没有地貌公式，
 * 由 `PlanetSurfaceRecipe.supportsGpuPath` 的地貌闸门挡住）。
 */
class LandformPreviewTest {

    /** 火星级天体：半径 3389.5 km、重力 0.379 g、干旱气候（有大气、无液态水）。 */
    private val mars: BodyScale =
        BodyScale.fromRadiusEarth(
            radiusEarth = MARS_RADIUS_M / EARTH_RADIUS_M,
            gravityG = 0.379,
            hasAtmosphere = true,
            seed = 20_261_123L,
            climate = SurfaceClimate.ARID,
        )

    /** 对照用的火星（同一颗天体，只是不叠地貌）。 */
    private val marsPlain: TerrainHeightField = TerrainHeightField.forBody(mars)

    /** 叠了地貌的火星。 */
    private val marsDecorated: TerrainHeightField = TerrainHeightField.forBody(
        mars,
        relief = landformReliefOf(
            base = ProceduralTerrainRelief(mars.seed),
            climate = mars.climate,
            hasAtmosphere = true,
            seed = mars.seed,
            bodyRadiusM = mars.radiusM,
        ),
    )

    /** 视口：1.2 m × 0.8 m 的舷窗，眼到窗 0.5 m（与运行时同一个量级）。 */
    private val viewport: WindowViewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -0.5),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = 0.15,
            halfHeightM = 0.1139,
        )

    /**
     * 太阳方向：把机位天顶朝"东"倾斜 35°（即仰角 55°、斜射）。
     *
     * ## 为什么不是写死的固定方向
     *
     * 原来写死 `(0.45, 0.35, 0.82)`。但机位是**按地形起伏**挑出来的（[strongestReliefSite]），
     * 与那个方向无关：当时实测挑出的机位 `(-0.0699, 0.7431, -0.6655)` 与它的点积是 **−0.32**
     * —— 地平线下 18.5° 的**夜面**。旧实现照样出图，只因为环境光是常量 `0.30`
     * （`lambert = 0` 时 `lightFactor` 恒 0.30）；那条常量正是"夜面地面和正午一样亮"的成因，
     * 2026-11-24 已随 [SurfaceColorizer.ambientOf] 改成随太阳仰角衰减，同一机位会正确变黑。
     *
     * 于是改成由机位反推太阳：`dot(太阳, 天顶) = cos 35°` 恒成立。机位只决定地形、
     * 太阳只决定光照，两个用例（2500 m / 300 km）仍是同一机位 + 同一太阳，可以逐像素比。
     *
     * @param site 机位正下方的单位方向（天体坐标系）
     * @return 指向主星的方向（单位，天体坐标系）
     */
    private fun sunFor(site: DoubleVec3): DoubleVec3 {
        val eastCandidate = DoubleVec3(0.0, 1.0, 0.0).cross(site)
        // 机位在极点附近时"东"退化：换一条固定切线，避免归一化零向量得到 NaN
        val east =
            if (eastCandidate.lengthSquared() < 1e-12) DoubleVec3(1.0, 0.0, 0.0)
            else eastCandidate.normalized()
        val tilt = Math.toRadians(35.0)
        return (site * kotlin.math.cos(tilt) + east * kotlin.math.sin(tilt)).normalized()
    }

    private val bodyX = DoubleVec3(1.0, 0.0, 0.0)
    private val bodyY = DoubleVec3(0.0, 1.0, 0.0)
    private val bodyZ = DoubleVec3(0.0, 0.0, 1.0)

    /**
     * 装饰前后的高度必须真的不同：在球面取一圈方向，找最大高差。
     *
     * 判据取 100 m：火星干旱档的大坑强度 0.10 × 振幅 6 km ≈ 600 m 峰谷，
     * 落到具体方向上必然有几十米以上的差；取 100 m 是为了"确实叠上了"而不是"噪声级的差"。
     */
    @Test
    fun `地貌让同一颗火星的高度场真的变了`() {
        var maxDelta = 0.0
        for ((x, y, z) in MARS_CRATER_PROBE_DIRECTIONS) {
            val plain = marsPlain.heightM(x, y, z)
            val decorated = marsDecorated.heightM(x, y, z)
            maxDelta = maxOf(maxDelta, kotlin.math.abs(decorated - plain))
        }
        assertTrue(
            "叠加地貌后最大高差只有 ${"%.1f".format(maxDelta)} m，说明地貌没有接进高度场",
            maxDelta > 100.0,
        )
    }

    /**
     * 2 500 m 高度：地貌在画面上必须**看得出来**（同机位 A/B 的变化像素占比）。
     *
     * ## 判据为什么是"≥2 级、≥20% 像素"而不是"≥8 级"
     *
     * T2 这条管线**不位移几何**（窗面是一颗球，逐纹素取色），地貌只通过两条路进来：
     * 1. 高度 → 色带：`baseColorInto` 按 `heightM / amplitudeM` 取色；
     * 2. 高度 → 法线：`normalAtInto` 随纹素地距带限，而 `detailWeightForTexel`
     *    在纹素 > 2.16 m（= 最细几何波长 1.8 m × 1.2）时**归零**，2500 m 处纹素 10.4 m
     *    ⇒ 只剩径向法线，光照不随地貌变。
     *
     * 所以这个高度上"看得出来"只能靠色带：实测 91% 像素差 ≥1 级、48% 差 ≥2 级、
     * 10% 差 ≥3 级、**0 像素差 ≥4 级**。判据取 2 级 / 20% 是对这条管线的如实陈述，
     * 不是把阈值调到"刚好通过"：真正的地貌起伏（阴影、坡向）要到 T3 逐顶点几何才出现，
     * 而 T3 的验证在 `TerrainLandformTest` 的数值判据里，不在出图里。
     *
     * 机位不是随便取的：2500 m 时窗只跨 1.5 km，落在地貌之间的空地上（坑密度只有个位数百分比）
     * 会得到 0 像素差 —— 那测的是"机位没压到地貌"，不是"地貌没画出来"。
     * 所以先按窗内起伏挑一个机位（[strongestReliefSite]），再在这个机位上做 A/B。
     */
    @Test
    fun `火星 2500 m 的地貌在窗内可见`() {
        val altitudeM = 2_500.0
        val site = strongestReliefSite(altitudeM)
        val plain = render(marsPlain, altitudeM, site)
        val decorated = render(marsDecorated, altitudeM, site)
        writeSurfaceImagePng(plain, "landform-mars-2500m-plain.png")
        writeSurfaceImagePng(decorated, "landform-mars-2500m-decorated.png")
        assertTrue("两张图必须有地表命中（否则比的是天空）", plain.hitPixelCount > 0 && decorated.hitPixelCount > 0)
        for (threshold in DISPLAY_DIFF_THRESHOLDS) {
            val (count, ratio) = pixelDiffStat(plain, decorated, threshold)
            println("[LANDFORM-AB] 2500 m 阈值 $threshold → $count 像素（${"%.1f".format(ratio * 100.0)}%）")
        }
        val (visibleCount, visibleShare) = pixelDiffStat(plain, decorated, VISIBLE_DIFF_THRESHOLD)
        assertTrue(
            "2500 m 处地貌只改了 ${"%.1f".format(visibleShare * 100.0)}% 像素（≥$VISIBLE_DIFF_THRESHOLD 级，$visibleCount 像素），判据是 ≥20%",
            visibleShare >= 0.20,
        )
    }

    /**
     * 300 km 高度：地貌仍然画（闸门把 GPU 挡在门外的理由），但**变化量必须小**。
     *
     * 这条用来钉住"闸门是不是过度保守"的事实基础：纹素地距 1.25 km 时，
     * 420 km 的峡谷 / 45 km 的坑在窗内只是低频起伏 ⇒ 明显变化（≥8 级）的像素应少于 5%，
     * 且必须明显少于 2500 m 处的同口径读数。这里用与 2500 m 同一个机位（同一片地表），
     * 只是拉高，所以两者可以直接比。
     */
    @Test
    fun `火星 300 km 处地貌只带来低频差异`() {
        val lowAltitudeSite = strongestReliefSite(2_500.0)
        val plain = render(marsPlain, 300_000.0, lowAltitudeSite)
        val decorated = render(marsDecorated, 300_000.0, lowAltitudeSite)
        writeSurfaceImagePng(plain, "landform-mars-300km-plain.png")
        writeSurfaceImagePng(decorated, "landform-mars-300km-decorated.png")
        for (threshold in DISPLAY_DIFF_THRESHOLDS) {
            val (count, ratio) = pixelDiffStat(plain, decorated, threshold)
            println("[LANDFORM-AB] 300 km 阈值 $threshold → $count 像素（${"%.1f".format(ratio * 100.0)}%）")
        }
        val (_, share) = pixelDiffStat(plain, decorated, STRONG_DIFF_THRESHOLD)
        assertTrue(
            "300 km 处明显变化像素占 ${"%.1f".format(share * 100.0)}%（≥$STRONG_DIFF_THRESHOLD 级），判据是 <5%",
            share < 0.05,
        )
        // 读数要能复现：同一输入两次渲染逐像素相同
        val again = render(marsDecorated, 300_000.0, lowAltitudeSite)
        assertTrue("同机位重复渲染必须逐像素相同", decorated.argb.contentEquals(again.argb))
        assertEquals(decorated.texelGroundSizeM, again.texelGroundSizeM, 0.0)
    }

    /**
     * 在球面上挑一个「窗内起伏最大」的机位方向（单位方向，天体坐标系）。
     *
     * 做法：按经纬网格遍历固定候选方向，在每个方向上按窗跨铺 5×5 个采样点，
     * 取 **装饰后高度减未装饰高度** 的极差；极差最大的方向就是机位。
     * 只比地貌那一层（差值），所以选出来的机位对"叠不叠地貌"这一变量是无偏的。
     *
     * **必须落在日面**（[sunFor]）：否则测的是"夜面能看见多少"，而旧实现会因为
     * "环境光是常量"而照样出图 —— 见 [sunFor] 的说明。
     *
     * @param altitudeM 机位高度（米，相对海平面），决定窗内跨距：窗跨 ≈ 2·h·tan(半张角)
     */
    private fun strongestReliefSite(altitudeM: Double): DoubleVec3 {
        // 窗面半张角的正切：窗半宽 / 眼到窗距离（与 [viewport] 同值）
        val halfAngleTan = viewport.halfWidthM / -viewport.centerM.z
        val windowSpanM = 2.0 * altitudeM * halfAngleTan
        val stepM = windowSpanM / 4.0
        var best = DoubleVec3(0.0, 0.0, -1.0)
        var bestRange = -1.0
        for (latitudeDeg in -60..60 step 6) {
            for (longitudeDeg in 0 until 360 step 6) {
                val north = directionOf(latitudeDeg.toDouble(), longitudeDeg.toDouble())
                val east = DoubleVec3(0.0, 1.0, 0.0).cross(north).normalized()
                val up = north
                var localMin = Double.POSITIVE_INFINITY
                var localMax = Double.NEGATIVE_INFINITY
                for (row in -2..2) {
                    for (column in -2..2) {
                        val offsetM = row * stepM
                        val offsetE = column * stepM
                        // 小角近似：地表米数换算成角度（窗跨 ≤ 数 km，远小于半径）
                        val direction =
                            DoubleVec3(
                                north.x + (up.x * offsetM + east.x * offsetE) / mars.radiusM,
                                north.y + (up.y * offsetM + east.y * offsetE) / mars.radiusM,
                                north.z + (up.z * offsetM + east.z * offsetE) / mars.radiusM,
                            ).normalized()
                        val reliefM =
                            marsDecorated.heightM(direction) - marsPlain.heightM(direction)
                        localMin = minOf(localMin, reliefM)
                        localMax = maxOf(localMax, reliefM)
                    }
                }
                val range = localMax - localMin
                if (range > bestRange) {
                    bestRange = range
                    best = north
                }
            }
        }
        println("[LANDFORM-SITE] 窗跨 ${"%.0f".format(windowSpanM)} m 内最大地貌起伏 ${"%.1f".format(bestRange)} m，" +
            "机位方向 (${"%.4f".format(best.x)}, ${"%.4f".format(best.y)}, ${"%.4f".format(best.z)})")
        return best
    }

    /** 经纬度（度）→ 天体坐标系单位方向（+Y 为北极，0° 经线在 +X）。 */
    private fun directionOf(latitudeDeg: Double, longitudeDeg: Double): DoubleVec3 {
        val latitude = Math.toRadians(latitudeDeg)
        val longitude = Math.toRadians(longitudeDeg)
        return DoubleVec3(
            kotlin.math.cos(latitude) * kotlin.math.cos(longitude),
            kotlin.math.sin(latitude),
            kotlin.math.cos(latitude) * kotlin.math.sin(longitude),
        ).normalized()
    }

    /** 用同一套运行时管线渲染一张窗面图（**正对地面**：整窗都是地表，不掺天空与远雾）。 */
    private fun render(field: TerrainHeightField, altitudeM: Double, site: DoubleVec3): SurfaceViewImage {
        val painter =
            TerrainSurfacePainter(
                body = mars,
                field = field,
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunFor(site),
                centerDirectionUnit = -site,
                eyeDistanceM = mars.radiusM + altitudeM,
            )
        return SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewportFacing(site), painter, WIDTH_PX, HEIGHT_PX)
    }

    /**
     * 朝 [site] 正下方的窗面视口（窗面法线朝上，眼在球心反方向）。
     *
     * 光栅器的射线由**窗面朝向**决定，[TerrainSurfacePainter.centerDirectionUnit] 只告诉
     * 它球心在哪：两者必须一致，否则射线会从球边擦过去（实测：球心偏 48° 时窗内 0 像素命中，
     * 且"纹素地距"读数变成 14 km 的掠射值）。
     *
     * @param site 机位正下方的单位方向（天体坐标系；与 `centerDirectionUnit = -site` 成对使用）
     */
    private fun viewportFacing(site: DoubleVec3): WindowViewport {
        val forward = -site
        val worldUp = DoubleVec3(0.0, 1.0, 0.0)
        val right = forward.cross(worldUp).normalized()
        val up = right.cross(forward).normalized()
        return WindowViewport(
            centerM = forward * (-viewport.centerM.z),
            rightAxis = right,
            upAxis = up,
            normalAxis = site,
            halfWidthM = viewport.halfWidthM,
            halfHeightM = viewport.halfHeightM,
        )
    }

    private companion object {
        /** 火星半径（米）：3389.5 km。 */
        const val MARS_RADIUS_M = 3_389_500.0

        /**
         * 出图 A/B 的"可见"阈值（单通道差，0..255）。
         *
         * 取 2 而不是常用的 8：T2 管线不位移几何，2500 m 处地貌只剩"高度→色带"一条通路
         * （法线被 2.16 m 的细节权重压平），实测最大差 3 级。2 级是"人眼看着是同一片颜色里
         * 有明暗起伏"的下界，8 级在这条管线上永远达不到。
         */
        const val VISIBLE_DIFF_THRESHOLD = 2

        /** 明显变化阈值：8 级（3% 亮度），用来判定"300 km 处基本看不出来"。 */
        const val STRONG_DIFF_THRESHOLD = 8

        /** 诊断用阈值梯度：打印 1/2/3/4/8 级各有多少像素，便于判断读数是否漂移。 */
        val DISPLAY_DIFF_THRESHOLDS: List<Int> = listOf(1, 2, 3, 4, 8)
        /** 地球半径（米）：与 `BodyScale.EARTH_RADIUS_M` 同值，用来把火星换算成"地球半径倍数"。 */
        const val EARTH_RADIUS_M = 6_371_000.0

        /** 图像分辨率：144×108 与运行时窗面同一数量级（进帧预算的那个量级）。 */
        const val WIDTH_PX = 144
        const val HEIGHT_PX = 108

        /**
         * 高度场探针方向（节气点 / 中纬度 / 极区各几个）。
         *
         * 只求"覆盖足够多的晶格与噪声相位"，不是均匀采样：`survey()` 已经做过均匀统计，
         * 这里要的是"随便找几个方向都能看出差异"。
         */
        val MARS_CRATER_PROBE_DIRECTIONS: List<Triple<Double, Double, Double>> = buildList {
            for (latitudeDeg in listOf(-70.0, -35.0, 0.0, 23.0, 48.0, 75.0)) {
                for (longitudeDeg in listOf(0.0, 37.0, 95.0, 143.0, 210.0, 287.0)) {
                    val lat = Math.toRadians(latitudeDeg)
                    val lon = Math.toRadians(longitudeDeg)
                    add(
                        Triple(
                            kotlin.math.cos(lat) * kotlin.math.cos(lon),
                            kotlin.math.sin(lat),
                            kotlin.math.cos(lat) * kotlin.math.sin(lon),
                        ),
                    )
                }
            }
        }
    }
}
