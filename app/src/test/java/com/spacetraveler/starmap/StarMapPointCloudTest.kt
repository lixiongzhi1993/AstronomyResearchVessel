package com.spacetraveler.starmap

import com.spacetraveler.universe.fnv1a64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 光点送进透明材质之前的色相与覆盖度。
 *
 * 锁的是 BUG-0078 第二次以后的不变式：rgb 最高通道为 1（色相），
 * 色度比 `min/max` 不能高到看不出颜色，覆盖度走 alpha。
 * 另锁 BUG-0079：壳尺度下类星体和统计延续必须画出模型球的外圈，
 * 不能只剩最远约 773 Mpc 的星系群。
 */
class StarMapPointCloudTest {

    @Test
    fun `星系层顶点色保留色相且覆盖度在alpha`() {
        val view = StarMapView.HOME.copy(viewRadiusMpc = 0.2)
        val cloud = StarMapPointCloud.galaxyCloud(
            pgc = 7,
            groupPositionMpc = ChartVector.ZERO,
            view = view,
            buildFocusMpc = ChartVector.ZERO,
        )
        assertTrue(cloud.count > 100)
        assertChroma(cloud)
        var blueArms = 0
        var warmCore = 0
        for (index in 0 until cloud.count) {
            val red = cloud.colorsM[index * 3]
            val blue = cloud.colorsM[index * 3 + 2]
            if (blue > red * 1.15f) blueArms++
            if (red > blue * 1.3f) warmCore++
            assertTrue(cloud.radiiM[index] >= StarMapPointCloud.MIN_DOT_RADIUS_M)
        }
        assertTrue("旋臂应有偏蓝的光点", blueArms > cloud.count / 20)
        assertTrue("核球或年老盘应有偏暖的光点", warmCore > cloud.count / 20)
    }

    @Test
    fun `宇宙层光点按星族着色且质量越大越亮`() {
        val catalog = ChartCatalog(
            groups = listOf(
                GalaxyGroupRecord(1, 400, ChartVector(80.0, 0.0, 0.0)),
                GalaxyGroupRecord(2, 1, ChartVector(0.0, 40.0, 0.0)),
            ),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )
        val zoomed = StarMapView.HOME.copy(viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / 4.0)
        val cloud = StarMapPointCloud.universeCloud(
            catalog = catalog,
            view = zoomed,
            buildFocusMpc = ChartVector.ZERO,
            budget = 8,
        )
        assertEquals(2, cloud.count)
        assertTrue(cloud.radiiM[0] > cloud.radiiM[1])
        assertTrue(cloud.alphas[0] > cloud.alphas[1])
        assertTrue(cloud.alphas[1] >= 0.92f)
        assertEquals(0f, cloud.positionsM[1], 1e-5f)
        assertEquals(0f, cloud.positionsM[2], 1e-5f)
        assertTrue(cloud.positionsM[3] == 0f && cloud.positionsM[5] == 0f)
        var warm = 0
        var cool = 0
        for (pgc in 1..300) {
            val color = GalaxyIntegratedLight.srgb(pgc)
            if (color[0] > color[2]) warm++ else cool++
        }
        assertTrue(warm > 20)
        assertTrue(cool > 20)
    }

    /** 放大四倍之后间距约四倍。大质量群的半径涨到上限后停住，不再跟着放大。 */
    @Test
    fun `放大拉开间距且光点涨到上限后停止`() {
        val catalog = ChartCatalog(
            groups = listOf(
                GalaxyGroupRecord(1, 500, ChartVector.ZERO),
                GalaxyGroupRecord(2, 500, ChartVector(80.0, 0.0, 0.0)),
            ),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )
        val home = StarMapPointCloud.universeCloud(catalog, StarMapView.HOME, ChartVector.ZERO, budget = 8)
        val zoomedView = StarMapView.HOME.copy(
            viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / 4.0,
        )
        val zoomed = StarMapPointCloud.universeCloud(catalog, zoomedView, ChartVector.ZERO, budget = 8)
        assertEquals(2, home.count)
        assertEquals(2, zoomed.count)
        val homeGap = gap(home)
        val zoomedGap = gap(zoomed)
        assertTrue("间距应拉开，实际 $homeGap → $zoomedGap", zoomedGap > homeGap * 3.5f)
        val capM = (StarMapDotSize.CAP_PIXELS * StarMapPointCloud.SANDBOX_METERS_PER_PIXEL).toFloat()
        for (index in 0 until zoomed.count) {
            assertEquals(capM, zoomed.radiiM[index], 1e-6f)
            assertTrue(zoomed.radiiM[index] > home.radiiM[index])
        }
        assertEquals(1f, StarMapScenePose.dotEntityScale(), 0f)
    }

    @Test
    fun `小星系开局小于1像素不画放大后出现且不再超过自己的上限`() {
        assertEquals(0.0, StarMapDotSize.pixels(zoom = 1.0, grade = 0.0), 0.0)
        val appeared = StarMapDotSize.pixels(zoom = StarMapDotSize.CAP_PIXELS, grade = 0.0)
        assertEquals(StarMapDotSize.FLOOR_PIXELS, appeared, 1e-6)
        val past = StarMapDotSize.pixels(zoom = StarMapDotSize.CAP_PIXELS * 4.0, grade = 0.0)
        assertEquals(StarMapDotSize.FLOOR_PIXELS, past, 1e-6)
        val rich = StarMapDotSize.pixels(zoom = 1.0, grade = 1.0)
        assertEquals(StarMapDotSize.FLOOR_PIXELS, rich, 1e-6)
        assertEquals(
            StarMapDotSize.CAP_PIXELS,
            StarMapDotSize.pixels(zoom = 20.0, grade = 1.0),
            1e-6,
        )
        assertEquals(0.5f, StarMapDotSize.distanceScale(0.6f), 1e-4f)
        assertEquals(2f, StarMapDotSize.distanceScale(2.4f), 1e-4f)
    }

    /**
     * BUG-0210 的可复现前提：**开局视半径下一次都可以是空云**。
     *
     * 只带一个低质量群时，`StarMapDotSize.pixels(zoom = 1, grade = 0)` = 0 ⇒ 一个点都不过；
     * 放大 4 倍后同一个群画得出来。旧实现把"开局空云"当成终态（不建实体、之后也不补建），
     * 所以这条测试锁住"空是允许的，但换取景必须能画出来"。
     */
    @Test
    fun `低质量群开局一个点都画不出放大后必须画出`() {
        val catalog =
            ChartCatalog(
                groups = listOf(GalaxyGroupRecord(1, 1, ChartVector(10.0, 0.0, 0.0))),
                linkFrom = IntArray(0),
                linkTo = IntArray(0),
            )
        val home = StarMapPointCloud.universeCloud(catalog, StarMapView.HOME, ChartVector.ZERO, budget = 8)
        assertEquals("开局视半径下光点全被像素下限筛掉（允许，但必须能补建）", 0, home.count)
        val zoomedView =
            StarMapView.HOME.copy(viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / 4.0)
        val zoomed = StarMapPointCloud.universeCloud(catalog, zoomedView, ChartVector.ZERO, budget = 8)
        assertEquals(1, zoomed.count)
    }

    @Test
    fun `外盘在盘半径九分之一处让位给盘心`() {
        val disk = 0.030
        val inner = StarMapPointCloud.galaxyStarCover(0.005, disk, 0.001)
        val outerFar = StarMapPointCloud.galaxyStarCover(0.020, disk, disk)
        val outerClose = StarMapPointCloud.galaxyStarCover(0.020, disk, disk / 9.0)
        assertEquals(1.0, inner, 1e-6)
        assertEquals(1.0, outerFar, 1e-6)
        assertEquals(0.0, outerClose, 1e-6)
    }

    @Test
    fun `壳尺度下类星体和统计延续画出球的外圈`() {
        val volume = ChartTracerVolume.parse(outerSample(), includeFog = true)
        val fill = StarMapObservableFill.prepare(volume)
        assertEquals(1, fill.quasarCount)
        assertEquals(1, fill.continuationCount)
        val catalog = ChartCatalog(
            groups = listOf(GalaxyGroupRecord(1, 500, ChartVector.ZERO)),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )
        val cloud = StarMapPointCloud.universeCloud(
            catalog = catalog,
            view = StarMapView.HOME,
            buildFocusMpc = ChartVector.ZERO,
            fill = fill,
        )
        assertEquals(2, cloud.count)
        val farthest = (0 until cloud.count).maxOf { pointLength(cloud, it) }
        val quasarLength = pointLengthMpc(fill.quasarMpc)
        val continuationLength = pointLengthMpc(fill.continuationMpc)
        assertTrue("统计延续应比类星体更远", continuationLength > quasarLength)
        assertTrue(
            "类星体 $farthest m 仍停在球心那一团里",
            farthest > StarMapSandbox.MODEL_RADIUS_M * 0.5f,
        )
        val field = StarMapDensityField.build(catalog, StarMapView.HOME, volume)
        assertTrue(field.sample(7_300.0, 7_300.0, 7_300.0) > 0f)
    }

    @Test
    fun `放大后内段絮状结构仍留在模型球里`() {
        val volume = ChartTracerVolume.parse(innerAndOuterFog(), includeFog = true)
        val fill = StarMapObservableFill.prepare(volume)
        val distances = (0 until fill.continuationCount).map { pointLengthMpc(fill.continuationMpc, it) }
        assertTrue(distances.any { it < 1_200.0 })
        assertTrue(distances.any { it > 2_000.0 })
        val catalog = ChartCatalog(
            groups = listOf(GalaxyGroupRecord(1, 1, ChartVector.ZERO)),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )
        val view = StarMapView.HOME.copy(viewRadiusMpc = 2_000.0)
        val cloud = StarMapPointCloud.universeCloud(catalog, view, ChartVector.ZERO, fill = fill)
        assertEquals(2, cloud.count)
        for (index in 0 until cloud.count) {
            assertTrue(pointLength(cloud, index) < 0.02f)
        }
        val field = StarMapDensityField.build(catalog, view, volume)
        assertTrue(field.sample(-500.0, -500.0, -500.0) > 0f)
        assertTrue(StarMapDensityField.build(catalog, view.copy(viewRadiusMpc = 0.2), volume).isClear)
    }

    /** 文件是 x 最快。写成 x 最慢时，这一格会落到 Z 轴上，画面就像绕原点的壳。 */
    @Test
    fun `延续格子按直角坐标的x轴还原`() {
        val resolution = 4
        val fog = FloatArray(resolution * resolution * resolution)
        val gridX = 3
        val gridY = 0
        val gridZ = 0
        fog[(gridZ * resolution + gridY) * resolution + gridX] = 5f
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.write("UW3D".toByteArray(Charsets.US_ASCII))
            out.writeInt(1)
            out.writeInt(1)
            out.writeInt(resolution)
            out.writeFloat(2_000f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            fog.forEach { out.writeFloat(it) }
        }
        val fill = StarMapObservableFill.prepare(
            ChartTracerVolume.parse(bytes.toByteArray(), includeFog = true),
        )
        assertEquals(1, fill.continuationCount)
        assertTrue(fill.continuationMpc[0] > 1_000f)
        assertTrue(fill.continuationMpc[2] < -1_000f)
    }

    @Test
    fun `密度低于门槛的格子不算统计延续`() {
        val fog = FloatArray(8) { 0.4f }
        val volume = ChartTracerVolume.parse(outerSample(fog), includeFog = true)
        val fill = StarMapObservableFill.prepare(volume)
        assertEquals(1, fill.quasarCount)
        assertEquals(0, fill.continuationCount)
    }

    @Test
    fun `光点贴图中心实边缘透明`() {
        val side = StarMapDotSprite.SIDE_PX
        val pixels = StarMapDotSprite.argb(side)
        val center = pixels[(side / 2) * side + side / 2]
        val corner = pixels[0]
        assertEquals(255, center ushr 24)
        assertEquals(0, corner ushr 24)
        // 核大约只占半径 0.28。离中心 3 px（半径约 0.19）仍是实心，10 px（约 0.65）是光晕。
        val core = pixels[(side / 2) * side + side / 2 + 3]
        val halo = pixels[(side / 2) * side + side / 2 + 10]
        assertEquals(255, core ushr 24)
        val haloAlpha = halo ushr 24
        assertTrue(haloAlpha in 20..200)
    }

    /** BUG-0078：最高通道为 1，色度比 ≤ 0.75，三个通道不能同时 ≥ 0.9，alpha 在 (0, 1]。 */
    /** 两颗光点在沙盘上的距离（米）。 */
    private fun gap(cloud: StarMapCloud): Float {
        val dx = cloud.positionsM[3] - cloud.positionsM[0]
        val dy = cloud.positionsM[4] - cloud.positionsM[1]
        val dz = cloud.positionsM[5] - cloud.positionsM[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun assertChroma(cloud: StarMapCloud) {
        assertEquals(cloud.count, cloud.alphas.size)
        for (index in 0 until cloud.count) {
            val red = cloud.colorsM[index * 3]
            val green = cloud.colorsM[index * 3 + 1]
            val blue = cloud.colorsM[index * 3 + 2]
            val peak = max(red, max(green, blue))
            val floor = min(red, min(green, blue))
            assertEquals(1f, peak, 0.02f)
            assertTrue("色度比过高：rgb=($red,$green,$blue)", floor / peak <= 0.75f)
            assertTrue(red < 0.9f || green < 0.9f || blue < 0.9f)
            assertTrue(cloud.alphas[index] >= 0.75f && cloud.alphas[index] <= 1f)
        }
    }

    @Test
    fun `取景半径上单星画轨道_三星只画站得住的那部分`() {
        val singlePgc = (1..4000).first { ChartPlanetarySystem.multiplicity(it, 0) == 1 }
        val triplePgc = (1..4000).first { ChartPlanetarySystem.multiplicity(it, 0) == 3 }
        val single = ChartPlanetarySystem.of(singlePgc, 0)
        val framing = StarMapScale.systemFramingRadiusMpc(single)
        val view = StarMapView.HOME.copy(viewRadiusMpc = framing)
        val cloud = StarMapPointCloud.systemCloud(single, ChartVector.ZERO, view, ChartVector.ZERO)
        assertEquals(single.bodies.size, cloud.count)
        val rings = single.bodies.map { (it.orbitRadiusAu * 1000.0).toLong() }.filter { it > 0 }.distinct().size
        assertTrue(cloud.linkCount >= rings * 60)

        // 三星系统**不再**一刀切不画（负责人 2026-11-16）：只看得出轨道的那几条
        // 才会出现在 linkCount 里，恒星的互绕轨道一条都没有。
        val triple = ChartPlanetarySystem.of(triplePgc, 0)
        val tripleView = view.copy(viewRadiusMpc = StarMapScale.systemFramingRadiusMpc(triple))
        val tripleCloud = StarMapPointCloud.systemCloud(triple, ChartVector.ZERO, tripleView, ChartVector.ZERO)
        assertEquals(triple.bodies.size, tripleCloud.count)
        val stars = triple.bodies.take(3)
        val planets = triple.bodies.drop(3)
        val separation = OrbitStability.separationAu(stars.map { it.positionAu })
        assertTrue("三星的恒星互绕轨道不可判定，不能画", stars.all { it.orbitRadiusAu == 0.0 })
        assertTrue(
            "至少有一条行星轨道站得住（否则这条用例退化成旧行为）",
            planets.any { it.orbitRadiusAu > 0.0 },
        )
        planets.forEach { planet ->
            val radius = sqrt(
                planet.positionAu.x * planet.positionAu.x +
                    planet.positionAu.z * planet.positionAu.z,
            )
            assertEquals(
                "轨道线的有无必须与可绘制性判据一致",
                OrbitStability.planetOrbitDrawable(radius, separation),
                planet.orbitRadiusAu > 0.0,
            )
        }
        val tripleRings =
            planets.map { (it.orbitRadiusAu * 1000.0).toLong() }.filter { it > 0 }.distinct().size
        assertTrue("画出来的环数要对得上 linkCount", tripleCloud.linkCount >= tripleRings * 60)
    }

    @Test
    fun `瞄准圈离开恒星时行星系仍留在恒星上`() {
        val pgc = (1..4000).first { ChartPlanetarySystem.multiplicity(it, 0) == 1 }
        val system = ChartPlanetarySystem.of(pgc, 0)
        val origin = ChartVector(1.0, 2.0, 3.0)
        val framing = StarMapScale.systemFramingRadiusMpc(system)
        val focus = origin + ChartVector(framing * 0.3, 0.0, 0.0)
        val view = StarMapView.HOME.copy(focusMpc = focus, viewRadiusMpc = framing)
        val cloud = StarMapPointCloud.systemCloud(system, origin, view, focus)
        val star = StarMapSandbox.localPointM(origin, focus, view)
        var nearest = Double.MAX_VALUE
        for (index in 0 until cloud.count) {
            val dx = cloud.positionsM[index * 3] - star.x
            val dy = cloud.positionsM[index * 3 + 1] - star.y
            val dz = cloud.positionsM[index * 3 + 2] - star.z
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            if (distance < nearest) nearest = distance
        }
        assertTrue(nearest < 1e-4)
        assertTrue(star.length() > 0.01)
    }

    @Test
    fun `还没收到取景半径时不画行星系`() {
        val catalog = ChartCatalog(
            groups = listOf(GalaxyGroupRecord(7, 1, ChartVector.ZERO)),
            linkFrom = intArrayOf(),
            linkTo = intArrayOf(),
        )
        val view = StarMapView.HOME.copy(viewRadiusMpc = 0.2)
        val cloud = StarMapPointCloud.systemCloud(catalog, view, view.focusMpc)
        assertEquals(0, cloud.count)
        assertEquals(0, cloud.linkCount)
    }

    /** 一个类星体在 10000 Mpc，唯一够亮的延续格在立方体远角。 */
    private fun outerSample(fogValues: FloatArray = FloatArray(8) { if (it == 7) 5f else 0f }): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.write("UW3D".toByteArray(Charsets.US_ASCII))
            out.writeInt(1)
            out.writeInt(1)
            out.writeInt(2)
            out.writeFloat(14_600f)
            out.writeFloat(10_000f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            fogValues.forEach { out.writeFloat(it) }
        }
        return bytes.toByteArray()
    }

    /** 点云里第 [index] 个点到沙盘原点的距离（米）。 */
    private fun pointLength(cloud: StarMapCloud, index: Int): Float {
        val x = cloud.positionsM[index * 3]
        val y = cloud.positionsM[index * 3 + 1]
        val z = cloud.positionsM[index * 3 + 2]
        return sqrt(x * x + y * y + z * z)
    }

    /** 抽样数组第一点到原点的距离（Mpc）。 */
    private fun pointLengthMpc(packed: FloatArray, index: Int = 0): Double {
        val x = packed[index * 3].toDouble()
        val y = packed[index * 3 + 1].toDouble()
        val z = packed[index * 3 + 2].toDouble()
        return sqrt(x * x + y * y + z * z)
    }

    /**
     * 抽稀的**结果**与逐次重算哈希的旧写法逐项相同。
     *
     * 锁的是 BUG-0049 第 20 次的优化：`sortedBy` 的比较器每次比较都重算选择器，
     * 38 053 个候选要算约 120 万次字符串拼接（1.3–2.6 s）。改成先算键数组之后
     * 不能再改动"抽到哪一批点"，否则每次重建都会换一批星星。
     */
    @Test
    fun `抽稀结果与逐次重算哈希一致`() {
        val candidates = (0 until 500).toList()
        val budget = 64

        val expected = candidates.sortedBy { fnv1a64("dot/$it") }.take(budget)
        val actual = StarMapPointCloud.thin(candidates, budget) { it }

        assertEquals(expected, actual)
    }

    /**
     * 4³ 格子、半宽 2000 Mpc。一格在约 866 Mpc，一格在约 2600 Mpc，密度都是 5。
     * 用来锁住「放大后不能只剩外壳那一段」。
     */
    private fun innerAndOuterFog(): ByteArray {
        val resolution = 4
        val fog = FloatArray(resolution * resolution * resolution)
        fog[(1 * resolution + 1) * resolution + 1] = 5f
        fog[(3 * resolution + 3) * resolution + 3] = 5f
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.write("UW3D".toByteArray(Charsets.US_ASCII))
            out.writeInt(1)
            out.writeInt(1)
            out.writeInt(resolution)
            out.writeFloat(2_000f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            fog.forEach { out.writeFloat(it) }
        }
        return bytes.toByteArray()
    }
}
