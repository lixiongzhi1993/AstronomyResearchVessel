package com.spacetraveler.universe

import com.spacetraveler.math.StructureApproachGeometry
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyCloud
import com.spacetraveler.galaxy.GalaxyCloudBuilder
import com.spacetraveler.galaxy.GalaxyCloudStar
import com.spacetraveler.galaxy.GalaxyModelAtlas
import com.spacetraveler.galaxy.GalaxyParameters
import com.spacetraveler.galaxy.GalaxyPlate
import com.spacetraveler.universe.adapter.GalaxyModelBake
import com.spacetraveler.universe.adapter.clusterDetailLayers
import com.spacetraveler.universe.adapter.createClusterApproachMeshModel
import com.spacetraveler.warp.WarpApproachTimeline
import com.spacetraveler.universe.adapter.DEFAULT_PLATE_MARGIN_RATIO
import com.spacetraveler.universe.adapter.createGalaxyModelMeshModel
import com.spacetraveler.universe.adapter.galaxyModelBoundingBox
import com.spacetraveler.universe.adapter.metersPerKpcOf
import com.spacetraveler.universe.adapter.starBrightness
import com.spacetraveler.universe.adapter.starColorOf
import com.spacetraveler.universe.adapter.starIntensity
import com.spacetraveler.universe.adapter.starSpriteHalfSizeM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 「星系模型网格（底盘面 + 6 k 星点）」的回归锁。
 *
 * ## 为什么这条必须单测
 *
 * 这一层的错误在设备上只能看到"模型好像不太对"：
 * 顶点数对、网格建成功、实体也在场景里，只是星云点云与底盘像素**错开一个倾角**，
 * 或者颜色被截成了纯白。模拟器截图里还未必抓得到空间层（KB C20），
 * 真机上盯一眼也很难分辨"是数据错了还是就这样"。
 *
 * 能在 JVM 里钉住的是几何与颜色的**数值事实**：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 顶点 = 4 + 4·星数 / 索引 = 6 + 6·星数 | 少写一颗星的一段索引 → 网格破洞 |
 * | 盘坐标 → 模型空间的映射（正对 / 侧向两种） | 点云与底盘错开一个倾角（同 id 不同星系） |
 * | 底盘四边形边长 = 2·盘半径·marginRatio | 星系比贴片小一圈 / 大一圈（贴脸时露边） |
 * | 星点 UV 全落在 PSF 方块内 | 星点采到底盘像素 → 盘面上一片亮点 |
 * | 顶点色各通道 ≤ 1 且 alpha = 1 | HDR 颜色被截断成白点 / 加法混合把 alpha 乘两遍 |
 * | 同输入逐位相同 | 逼近过程中重烘一次就换了个星系 |
 * | 坏数据（NaN 坐标 / 零色）被跳过 | 整块 mesh 花屏或全黑 |
 * | 包围盒大于盘半径 | 视锥整体剔除（模型建好了、画面里什么都没有） |
 */
class GalaxyModelMeshTest {
    @Test
    fun clusterPassSeparatesTinyGalaxiesFromPeripheralPoints() {
        val id = "chart:group/1014"
        val field = com.spacetraveler.universe.adapter.clusterPassField(id, 1)
        val members = field.sprites.filterNot { it.isPoint }
        assertTrue(members.size >= 20 && field.pointCount > 300)
        assertTrue(members.all { GalaxyClusterApproachLayout.isInsideGalaxyCone(it.x, it.y, it.z) })
        assertTrue(members.map { it.tileIndex }.distinct().size >= 4)
        val geometry = createClusterApproachMeshModel(field, 3f, 0.81f, WarpApproachTimeline.clusterMemberScale)
        val end = WarpApproachTimeline.scaleForHalfAngle(WarpApproachTimeline.CLUSTER_HALF_ANGLE_DEG)
        val angles = geometry.positions.chunked(4).map { quad ->
            val centerX = quad.sumOf { it.x.toDouble() } / 4
            val centerY = quad.sumOf { it.y.toDouble() } / 4
            val depth = WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M - quad[0].z
            Math.toDegrees(kotlin.math.atan(kotlin.math.hypot(centerX, centerY) * end / depth))
        }
        assertTrue(angles.take(members.size).all { it <= 2.5 })
        assertTrue(angles.drop(members.size).all { it >= 2.5 })
        val gas = com.spacetraveler.galaxy.ClusterEmission
        val pixels = gas.bake(id, 64).argb
        assertTrue(pixels.contentEquals(gas.bake(id, 64).argb))
        assertFalse(pixels.contentEquals(gas.bake("chart:group/300", 64).argb))
        assertTrue(pixels.distinct().size > 250)
    }

    @Test
    fun approachUsesTwoSeededCloudScalesAndFadesTheOuterStars() {
        val light = com.spacetraveler.galaxy.GalaxyPointLod
        val clouds = com.spacetraveler.galaxy.GalaxyApproachCloud
        val a = clouds.bake(parameters(), 0.55, 80)
        val b = clouds.bake(parameters(), 0.55, 80)
        assertTrue(a.argb.contentEquals(b.argb))
        assertFalse(a.argb.contentEquals(clouds.bake(parameters(43L), 0.55, 80).argb))
        assertTrue(a.diskUv.u1 < a.starUv.u0 && a.starUv.u1 < requireNotNull(a.detailUv).u0)
        for (left in listOf(0, a.widthPx - 80)) {
            val colors = (0 until 80).flatMap { y ->
                (0 until 80).map { x -> a.argb[y * a.widthPx + left + x] and 0xffffff }
            }
            assertTrue(colors.indices.all { i ->
                (i / 80 in 1..78 && i % 80 in 1..78) || colors[i] == 0
            })
            assertTrue(colors.count { it != 0 } > 3000)
            assertTrue(colors.distinct().size > 250)
            assertTrue(colors.any { (it and 255) > (it shr 16) + 10 })
        }
        val scale = WarpApproachTimeline.IN_FACE_SCALE
        assertEquals(0f, light.approachLight(scale, 0, 1f), 1e-6f)
        assertTrue(light.approachLight(scale, 3, 1f) > 1f)
        val travel = (0..100).map { 1f + it * (scale - 1f) / 100f }
        for (index in 0..5) {
            val radii = travel.map { it * light.expansion(it, index, 5) }
            assertTrue(radii.zipWithNext().all { (start, end) -> end > start })
        }
    }

    @Test
    fun farPlateStaysInsideTheSkyAndKeepsTheSameApparentAngle() {
        val geometry = StructureApproachGeometry
        for (sky in listOf(1000f, 40000f)) {
            val plane = geometry.approachPlaneM(sky)
            val half = geometry.terminalRadiusM * plane / geometry.REFERENCE_DISTANCE_M
            assertTrue(kotlin.math.hypot(plane, half * 1.02f * kotlin.math.sqrt(2f)) < sky)
            assertEquals(75.0, Math.toDegrees(kotlin.math.atan((half / plane).toDouble())), 1e-4)
            val layers = (0 until geometry.LAYER_COUNT).map { geometry.layerDistanceM(plane, it) }
            assertTrue(layers.zipWithNext().all { (a, b) -> a > b })
            assertEquals(32f, layers.last(), 0.001f)
        }
        assertEquals(geometry.REFERENCE_DISTANCE_M, geometry.approachPlaneM(10f), 0.0001f)
    }

    @Test
    fun clusterKeepsMemberSizeAndNearCloudKeepsMoreTexelsOnAxis() {
        val timeline = WarpApproachTimeline
        val member = ClusterApproachSprite(0.004f, 0.003f, 0f, 0.001f, TILE_STAR_GRAINS, 1f, 1f, 1f, 0f, false)
        val field = ClusterApproachShell(listOf(member), false)
        val base = createClusterApproachMeshModel(field, 3f)
        val compact = createClusterApproachMeshModel(field, 3f, memberScale = timeline.clusterMemberScale)
        val finalScale = timeline.scaleForHalfAngle(timeline.CLUSTER_HALF_ANGLE_DEG)
        for (i in base.positions.indices) {
            assertEquals(base.positions[i].x * timeline.IN_FACE_SCALE, compact.positions[i].x * finalScale, 1e-6f)
            assertEquals(base.positions[i].y * timeline.IN_FACE_SCALE, compact.positions[i].y * finalScale, 1e-6f)
        }
        val cloud = com.spacetraveler.galaxy.GalaxyApproachCloud
        // 同样大小的纹理，中心区域线性分辨率提升四倍以上，角落也保持等比例。
        assertTrue(1.02 / cloud.DETAIL_RADIUS > 4)
    }

    @Test
    fun approachMeshesStayWithinTheUploadBudgetAndKeepTheForwardCone() {
        val prep = GalaxyModelBake.approach("chart:group/5064336/g0", 3f, 0.81818f)
        assertEquals(StructureApproachGeometry.LAYER_COUNT + 4, prep.models.size)
        assertTrue(prep.starCount in 1000..2304)
        val layers = prep.models.take(StructureApproachGeometry.LAYER_COUNT)
        assertTrue(layers.all { it.positions.size in 4..(672 * 4) })
        assertTrue(layers.last().positions.all { kotlin.math.hypot(it.x, it.y) < 0.37f })
        for (quad in layers.last().positions.chunked(4)) {
            assertTrue(quad[1].x - quad[0].x <= 0.0071f)
        }
    }


    @Test
    fun nearCloudEntersContinuouslyBeforeTheOuterStarsDisappear() {
        val curve = (0..100).map { com.spacetraveler.galaxy.GalaxyPointLod.nearWeight(1f + it * 0.1f) }
        assertEquals(0f, curve.first(), 0f)
        assertEquals(1f, curve.last(), 0f)
        assertEquals(0.5f, curve[20], 0.0001f)
        assertTrue(curve.zipWithNext().all { (a, b) -> b - a in 0f..0.033f })
    }

    /** 测试用配方：银河系形态，固定种子（与 `GalaxyCloudTest` 同一个入口）。 */
    private fun parameters(seed: Long = 42L) = GalaxyParameters.milkyWay(seed)

    /** 一张可用的模型图集：16² 底盘 + 8² PSF 就够验证 UV。 */
    private fun atlas(): GalaxyModelAtlas.AtlasPixels =
        GalaxyModelAtlas.compose(
            GalaxyPlate(widthPx = 16, heightPx = 16, argb = IntArray(16 * 16)),
            psfSizePixels = 8,
        )

    /** 只有指定星点、没有尘埃的云。 */
    private fun cloudOf(vararg stars: GalaxyCloudStar): GalaxyCloud =
        GalaxyCloud(parameters = parameters(), stars = stars.toList(), dust = emptyList())

    /** 盘半径 3 m：与 `galaxy-model-and-approach.md` §2.1 的渲染半径一致。 */
    private val renderRadiusM = 3f

    private fun scaleOf(cloud: GalaxyCloud): Double = metersPerKpcOf(cloud, renderRadiusM)

    private fun build(
        cloud: GalaxyCloud,
        axisRatio: Double = 1.0,
    ): MeshModel =
        createGalaxyModelMeshModel(
            cloud = cloud,
            atlas = atlas(),
            diskRadiusM = renderRadiusM,
            axisRatio = axisRatio,
        )

    @Test
    fun `跃迁星系与星系团的点只在远景展开且拖迹沿投影半径`() {
        val id = "chart:group/166084"
        val timeline = WarpApproachTimeline
        val cloud = com.spacetraveler.galaxy.GalaxyPointLod.mergeRim(
            com.spacetraveler.galaxy.GalaxyPointLod.approachCloud(GalaxyModelRecipe.of("$id/g0")),
        )
        fun mesh(trails: Boolean) = createGalaxyModelMeshModel(
            cloud, atlas(), renderRadiusM, 0.55, includeDiskPlate = false, approach = true, trails = trails,
        )
        val core = mesh(false).positions
        val trail = mesh(true).positions
        assertEquals(core.size, trail.size)
        for (i in core.indices step 4) {
            val dx = trail[i + 1].x - trail[i].x
            val dy = trail[i + 1].y - trail[i].y
            val x = (core[i].x + core[i + 2].x) * 0.5f
            val y = (core[i].y + core[i + 2].y) * 0.5f
            assertEquals(0f, x * dy - y * dx, 1e-5f)
            assertTrue(dx * x + dy * y >= 0f)
            assertEquals(core[i].z, trail[i].z, 1e-6f)
        }
        val cluster = GalaxyClusterApproachLayout.shellsOf(id, 220).flatMap { shell ->
            val model = com.spacetraveler.universe.adapter.createClusterApproachMeshModel(shell, renderRadiusM)
            model.positions.chunked(4).filterIndexed { index, _ -> shell.sprites[index].isPoint }.flatten()
        }
        for ((label, points) in listOf("galaxy" to core, "cluster" to cluster)) {
            val depths = points.map { timeline.MODEL_REVEAL_DISTANCE_M - it.z }
            assertTrue(depths.min() >= 8.59f && depths.max() <= 9.81f)
            val count = points.chunked(4).count { quad ->
                val depth = timeline.MODEL_REVEAL_DISTANCE_M - quad[0].z
                val x = (quad[0].x + quad[2].x) * 0.5f * timeline.IN_FACE_SCALE
                val y = (quad[0].y + quad[2].y) * 0.5f * timeline.IN_FACE_SCALE
                kotlin.math.abs(x) < depth * 0.6f / 0.9f && kotlin.math.abs(y) < depth * 0.4f / 0.9f
            }
            println("APPROACH-PROJECTION $label minDepth=${depths.min()} maxDepth=${depths.max()} inWindow=$count")
            assertTrue("末段窗内点数不足 $label $count", count >= if (label == "galaxy") 2200 else 950)
        }
    }

    @Test
    fun `球面轮廓始终在远处而新星点逐层向中心和飞船集中`() {
        val geometry = StructureApproachGeometry
        val id = "chart:group/166084"
        val cloud = com.spacetraveler.galaxy.GalaxyPointLod.approachCloud(GalaxyModelRecipe.of("$id/g0"))
        val shells = GalaxyClusterApproachLayout.shellsOf(id, 220)
        for (lens in listOf(0f, 1.94f, 7.33f)) {
            val disks = GalaxyModelBake.approachLayers(cloud, lens)
            val groups = clusterDetailLayers(shells, renderRadiusM, lens)
            assertEquals(cloud.stars.size, disks.sumOf { it.stars.size })
            assertEquals(shells.sumOf { it.spriteCount }, groups.sumOf { it.spriteCount })
            for (index in 0 until geometry.LAYER_COUNT) {
                val depth = geometry.layerDistanceM(1000f, index)
                if (index == 0) assertEquals(1000f, depth, 1e-4f)
                else assertTrue(depth < geometry.layerDistanceM(1000f, index - 1))
                val stars = createGalaxyModelMeshModel(
                    disks[index], atlas(), renderRadiusM, 0.55, includeDiskPlate = false,
                    approach = true, lensStrength = lens,
                )
                val group = createClusterApproachMeshModel(groups[index], renderRadiusM, lens)
                for (mesh in listOf(stars, group)) {
                    val centers = mesh.positions.chunked(4).map { quad ->
                        val x = (quad[0].x + quad[2].x) * 0.5f
                        val y = (quad[0].y + quad[2].y) * 0.5f
                        val eyeDepth = depth * (1f - quad[0].z / geometry.REFERENCE_DISTANCE_M)
                        assertTrue("中心层穿到船前 $eyeDepth", eyeDepth > 29f)
                        kotlin.math.hypot(x, y) / renderRadiusM
                    }
                    assertTrue("空层 $index", centers.isNotEmpty())
                    if (index == 0) assertTrue(centers.max() > 0.8f)
                    else assertTrue(centers.max() <= listOf(1f, 0.42f, 0.24f, 0.12f)[index] + 1e-5f)
                }
            }
        }
    }

    @Test
    fun `星系和团在外圈改用宽而暗的光晕`() {
        val params = parameters()
        val star = GalaxyCloudStar(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 1.0, 0.0)
        val cloud = cloudOf(star, star.copy(zKpc = -params.diskRadiusKpc * 0.9))
        val galaxy = createGalaxyModelMeshModel(cloud, atlas(), renderRadiusM, includeDiskPlate = false, approach = true)
        val point = ClusterApproachSprite(0f, 0f, 0f, 0.001f, TILE_STAR_GRAINS, 1f, 1f, 1f, 0f, true)
        val cluster = createClusterApproachMeshModel(
            ClusterApproachShell(listOf(point, point.copy(x = 0.95f)), false), renderRadiusM,
        )
        for (mesh in listOf(galaxy, cluster)) {
            val vertices = mesh.positions
            assertTrue(vertices[5].x - vertices[4].x > 5f * (vertices[1].x - vertices[0].x))
            val colors = requireNotNull(mesh.colors)
            assertTrue(colors[4].red in 0.001f..(colors[0].red * 0.2f))
        }
    }

    @Test
    fun `顶点与索引数量等于底盘加每颗星`() {
        val cloud = GalaxyCloudBuilder.build(parameters(), starCount = 50)
        val model = build(cloud)
        assertEquals(cloud.stars.size, 50)
        assertEquals(4 + cloud.stars.size * 4, model.positions.size)
        assertEquals(4 + cloud.stars.size * 4, model.colors?.size ?: -1)
        assertEquals(4 + cloud.stars.size * 4, model.normals?.size ?: -1)
        assertEquals(4 + cloud.stars.size * 4, model.uv0?.size ?: -1)
        assertEquals(6 + cloud.stars.size * 6, model.triangleIndices.size)
    }

    @Test
    fun `底盘四边形边长等于两倍盘半径乘余量`() {
        val cloud = GalaxyCloudBuilder.build(parameters(), starCount = 8)
        val model = build(cloud)
        val expectedHalf = (renderRadiusM * DEFAULT_PLATE_MARGIN_RATIO).toFloat()
        val corners = (0 until 4).map { model.positions[it] }
        corners.forEach { corner ->
            assertEquals("底盘的 X 半边长错了", expectedHalf, abs(corner.x), 1e-4f)
            assertEquals("底盘的 Y 半边长错了", expectedHalf, abs(corner.y), 1e-4f)
            assertEquals("底盘必须在盘面上（模型 Z = 0）", 0f, corner.z, 1e-4f)
        }
    }

    @Test
    fun `正对视角下盘坐标映射到屏幕轴`() {
        // 轴比 1 = 正对盘面：屏幕 x 来自 −z、屏幕 y 来自 −x（见 `GalaxyCamera` 的方位角 0 推导）
        val cloud = cloudOf(
            GalaxyCloudStar(xKpc = 1.0, yKpc = 0.0, zKpc = 0.0, flux = 1.0, red = 1.0, green = 1.0, blue = 1.0, radiusKpc = 0.0),
            GalaxyCloudStar(xKpc = 0.0, yKpc = 0.0, zKpc = 1.0, flux = 1.0, red = 1.0, green = 1.0, blue = 1.0, radiusKpc = 0.0),
        )
        val scale = scaleOf(cloud)
        val model = build(cloud, axisRatio = 1.0)
        // 第一颗星在 +X（盘面内）：正对时它落在屏幕的下方（模型 Y 为负），X 为 0
        val first = quadCenter(model, starIndex = 0)
        assertEquals("+X 的星在屏幕上 X 必须为 0", 0.0, first.x.toDouble(), scale * 0.001)
        assertTrue("+X 的星在屏幕上必须偏下（实际 y=${first.y}，scale=$scale）", first.y < 0f)
        // 第二颗星在 +Z：正对时它落在屏幕的左侧（模型 X 为负）
        val second = quadCenter(model, starIndex = 1)
        assertTrue("+Z 的星在屏幕上必须偏左（实际 x=${second.x}，scale=$scale）", second.x < 0f)
        assertEquals("+Z 的星在屏幕上 Y 必须为 0", 0.0, second.y.toDouble(), scale * 0.001)
    }

    @Test
    fun `侧向视角把盘面压成一条线`() {
        // 轴比 0.02 ≈ 贴盘面看：盘内 x 变成视线深度，屏幕只剩 −z 一个方向
        val cloud = cloudOf(
            GalaxyCloudStar(xKpc = 1.0, yKpc = 0.0, zKpc = 0.0, flux = 1.0, red = 1.0, green = 1.0, blue = 1.0, radiusKpc = 0.0),
        )
        val scale = scaleOf(cloud)
        val model = build(cloud, axisRatio = 0.02)
        val star = quadCenter(model, starIndex = 0)
        assertEquals("侧向时 +X 不该出现在屏幕 X 上", 0.0, star.x.toDouble(), scale * 0.001)
        assertEquals("侧向时 +X 不该撑开屏幕 Y", 0.0, star.y.toDouble(), scale * 0.03)
        // 相机在 +X 一侧（方位角 0），所以 +X 朝向观察者 ⇒ 模型 Z 为正
        assertEquals("侧向时 +X 必须变成视线深度（朝向观察者）", scale, star.z.toDouble(), scale * 0.03)
    }

    /**
     * 取第 [starIndex] 颗星**四边形的中心**（4 个顶点的平均）。
     *
     * 顶点本身是角落、不是中心——直接读 `positions[4]` 会把"半边长的偏移"
     * 当成坐标误差（第一次写这条测试时就是这么错的）。
     *
     * @param model 被检查的模型（前 4 个顶点是底盘）
     * @param starIndex 星点序号（0 起）
     */
    private fun quadCenter(model: MeshModel, starIndex: Int): Vector3 {
        val base = 4 + starIndex * 4
        var x = 0f
        var y = 0f
        var z = 0f
        for (offset in 0 until 4) {
            val position = model.positions[base + offset]
            x += position.x
            y += position.y
            z += position.z
        }
        return Vector3(x / 4f, y / 4f, z / 4f)
    }

    @Test
    fun `星点 UV 全落在 PSF 方块内、底盘 UV 全落在底盘方块内`() {
        val cloud = GalaxyCloudBuilder.build(parameters(), starCount = 20)
        val model = build(cloud)
        val starRect = atlas().starUv
        val diskRect = atlas().diskUv

        (0 until 4).forEach { index ->
            val uv = model.uv0!![index]
            assertInRect(uv, diskRect.u0, diskRect.u1, diskRect.v0, diskRect.v1, "底盘第 $index 个顶点")
        }
        (4 until model.uv0!!.size).forEach { index ->
            val uv = model.uv0!![index]
            assertInRect(uv, starRect.u0, starRect.u1, starRect.v0, starRect.v1, "星点第 $index 个顶点")
        }
    }

    @Test
    fun `顶点色各通道不超过一且 alpha 恒为一`() {
        val cloud = GalaxyCloudBuilder.build(parameters(), starCount = 200)
        val model = build(cloud)
        model.colors!!.forEachIndexed { index, color ->
            assertTrue("第 $index 个顶点红通道越界：${color.red}", color.red in 0f..1f)
            assertTrue("第 $index 个顶点绿通道越界：${color.green}", color.green in 0f..1f)
            assertTrue("第 $index 个顶点蓝通道越界：${color.blue}", color.blue in 0f..1f)
            assertEquals("第 $index 个顶点 alpha 必须恒为 1（加法混合下不参与）", 1f, color.alpha, 1e-6f)
        }
    }

    @Test
    fun `法线全部朝观察者`() {
        val cloud = GalaxyCloudBuilder.build(parameters(), starCount = 10)
        val model = build(cloud)
        model.normals!!.forEachIndexed { index, normal ->
            assertEquals("第 $index 个顶点的法线必须朝 +Z", 1f, normal.z, 1e-6f)
            assertEquals("第 $index 个顶点法线不该有 x 分量", 0f, normal.x, 1e-6f)
        }
    }

    @Test
    fun `同输入逐位相同`() {
        val cloud = GalaxyCloudBuilder.build(parameters(), starCount = 30)
        val first = build(cloud)
        val second = build(cloud)
        assertEquals("同点云必须给出同一个模型（逼近中重烘不能换星系）", first.positions, second.positions)
        assertEquals("同点云必须给出同一套颜色", first.colors, second.colors)
    }

    @Test
    fun `坏数据被跳过而不是写进网格`() {
        val cloud = cloudOf(
            GalaxyCloudStar(xKpc = Double.NaN, yKpc = 0.0, zKpc = 0.0, flux = 1.0, red = 1.0, green = 1.0, blue = 1.0, radiusKpc = 0.0),
            GalaxyCloudStar(xKpc = 0.0, yKpc = 0.0, zKpc = 0.0, flux = 1.0, red = 0.0, green = 0.0, blue = 0.0, radiusKpc = 0.0),
            GalaxyCloudStar(xKpc = 0.1, yKpc = 0.0, zKpc = 0.0, flux = 1.0, red = 1.0, green = 1.0, blue = 1.0, radiusKpc = 0.0),
        )
        val model = build(cloud)
        assertEquals("NaN 坐标与零色的星必须被跳过，只留底盘 + 1 颗", 4 + 4, model.positions.size)
    }

    @Test
    fun `包围盒比盘半径大且以原点为中心`() {
        val box = galaxyModelBoundingBox(renderRadiusM)
        assertTrue("包围盒偏小会被视锥整体剔除", box.max.x > renderRadiusM && box.max.y > renderRadiusM)
        assertTrue("包围盒必须关于原点对称", box.min.x < -renderRadiusM && box.min.y < -renderRadiusM)
    }

    @Test
    fun `光度压缩单调且在区间内`() {
        val reference = 100.0
        var previous = -1.0
        listOf(0.0, 0.01, 1.0, 10.0, 50.0, 100.0).forEach { flux ->
            val brightness = starBrightness(flux, reference)
            assertTrue("亮度必须在 0–1：$flux -> $brightness", brightness in 0.0..1.0)
            assertTrue("亮度必须随光度单调不减：$flux -> $brightness", brightness >= previous)
            previous = brightness
        }
        assertEquals("最亮那颗的归一化亮度必须是 1", 1.0, starBrightness(reference, reference), 1e-9)
    }

    @Test
    fun `最暗的星也看得见`() {
        // 1/1000 光度是盘星与核球星之间的典型差；线性映射会把它压成 0
        val brightness = starBrightness(0.001, 1.0)
        assertTrue("暗星亮度不能是 0（否则盘面只剩十几颗亮点）：$brightness", brightness > 0.15)
        assertTrue("暗星强度必须有下限", starIntensity(brightness) >= 0.12f)
    }

    @Test
    fun `星点尺寸随亮度增大但有上限`() {
        val base = starSpriteHalfSizeM(0.0, renderRadiusM)
        val bright = starSpriteHalfSizeM(1.0, renderRadiusM)
        assertTrue("亮星必须更大", bright > base)
        assertTrue("再亮也不能超过基准的 2 倍：$bright vs $base", bright < base * 2f)
        assertTrue("星点在 3 m 盘半径下必须是毫米级：$base", base in 0.001f..0.02f)
    }

    @Test
    fun `HDR 颜色按峰值归一保住色相`() {
        val color = starColorOf(red = 4.0, green = 2.0, blue = 1.0, intensity = 0.5f)
        assertNotNull("合法颜色不该被丢掉", color)
        assertEquals("峰值通道必须等于强度", 0.5f, color!!.red, 1e-6f)
        assertEquals("色相必须保持（绿是红的一半）", 0.25f, color.green, 1e-6f)
        assertEquals("色相必须保持（蓝是红的四分之一）", 0.125f, color.blue, 1e-6f)
        assertNull("全零颜色必须被丢掉（否则是一颗不可见的星）", starColorOf(0.0, 0.0, 0.0, 0.5f))
    }

    /** 断言一个 UV 落在给定矩形内（带一点浮点余量）。 */
    private fun assertInRect(
        uv: Vector2,
        u0: Float,
        u1: Float,
        v0: Float,
        v1: Float,
        label: String,
    ) {
        assertTrue("$label 的 u=${uv.x} 跑出 [$u0, $u1]", uv.x >= u0 - 1e-6f && uv.x <= u1 + 1e-6f)
        assertTrue("$label 的 v=${uv.y} 跑出 [$v0, $v1]", uv.y >= v0 - 1e-6f && uv.y <= v1 + 1e-6f)
    }
}
