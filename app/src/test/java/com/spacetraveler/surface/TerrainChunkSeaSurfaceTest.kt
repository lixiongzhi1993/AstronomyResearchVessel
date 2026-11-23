package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.skin.EarthSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 水下块压成海面的回归锁（BUG-0153 第 1 次）。
 *
 * ## 锁的是什么
 *
 * 有液态水的天体上，**整块都在海面以下**的地形块必须把顶点压到海面球面（r = 半径），
 * 而不是画 4.5 km 以下的海床 —— 否则观察者离网格 4.5 km，距离雾按 4.5 km 算，
 * 整窗被涂成天空色（用户口径："看起来是天空云层，而不是太平洋"）。
 *
 * 同时锁住压平必须带上的两样东西：
 * - `anchorPositionM` 搬到水面（摆位与雾都按它算）；
 * - `seabedHeightAtCenterM` 保留**真实**海床高（片元用它算水深，丢了水面分支就不执行）。
 *
 * ## 为什么用常数高度场而不是程序化途径
 *
 * 判据是"整块是否都在海面以下"，而程序化噪声在某个经纬度上是正是负**与真实地理无关**
 * （2026-11-20 实测：程序化途径下 0°N/180°E 并不深，23°N/10°E 反而是负高度）。
 * 拿它当用例前提，要么随种子漂、要么把两种错误混在一起。这里用常数途径把"深海 / 陆地 /
 * 干天体"三种前提写死，判据就只测本条的几何规则。
 */
class TerrainChunkSeaSurfaceTest {

    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 71L)

    /** 干天体：同一颗球、同一个种子，但没有液态水（火星那一类）。 */
    private val dryWorld = earth.copy(climate = SurfaceClimate.AIRLESS)

    /** 太平洋深海盆地（0°N / 180°E）：本条 bug 的原始现场，这里用常数 −3 000 m 复现"整块在海底"。 */
    private val pacificDirection = EarthSkin.directionOfLatitudeLongitudeDeg(0.0, 180.0)

    /** 撒哈拉（23°N / 10°E）：陆地对照点，压平必须对它零影响。 */
    private val saharaDirection = EarthSkin.directionOfLatitudeLongitudeDeg(23.0, 10.0)

    /** 深海高度场：整块 −3 000 m（远深于距离雾饱和，原来的观感就是"整窗天空色"）。 */
    private val deepSeaField = fieldOf(ConstantRelief(SEABED_HEIGHT_M), hasLiquidWater = true)

    /** 陆地高度场：整块 +300 m。 */
    private val landField = fieldOf(ConstantRelief(LAND_HEIGHT_M), hasLiquidWater = true)

    /** 干天体的"盆地"：同样的负高度，但没有液态水。 */
    private val dryBasinField = fieldOf(ConstantRelief(SEABED_HEIGHT_M), hasLiquidWater = false)

    @Test
    fun `深海块压平后所有顶点都在海面球面上`() {
        val key = oceanKey()
        val chunk = build(key, deepSeaField, body = earth, flatten = true)
        assertTrue("整块都在海底的块必须被判成海面块", chunk.isSeaSurfaceBlock)
        // 主网格顶点离天体中心的距离必须都是半径（差 = 该点的地形高度）
        val gridVertexCount = chunk.vertexCount - chunk.skirtVertexCount
        for (index in 0 until gridVertexCount) {
            val radiusM = (chunk.positionAt(index) + chunk.anchorPositionM).length()
            assertEquals("顶点 $index 没有压在海面上", earth.radiusM, radiusM, 0.05)
        }
        // 裙边是"从水面往下拉的墙"：必须低于水面一个裙边深度（19 m 块的 0.05 = 0.95 m），
        // 而不是从 4.5 km 下的海床往下拉
        for (index in gridVertexCount until chunk.vertexCount) {
            val radiusM = (chunk.positionAt(index) + chunk.anchorPositionM).length()
            assertEquals(
                "裙边顶点 $index 的墙根不在水面下",
                earth.radiusM - expectedSkirtDepthM(key),
                radiusM,
                0.05,
            )
        }
        // 法线必须沿径向（水面是球面，不能沿用海床的坡度法线）
        for (index in 0 until chunk.vertexCount) {
            val base = index * ChunkMesh.VERTEX_COMPONENTS
            val normal =
                DoubleVec3(
                    chunk.normals[base].toDouble(),
                    chunk.normals[base + 1].toDouble(),
                    chunk.normals[base + 2].toDouble(),
                )
            val radial = (chunk.positionAt(index) + chunk.anchorPositionM).normalized()
            assertEquals("顶点 $index 的法线不是径向", 1.0, DoubleVec3.dot(normal, radial), 1e-3)
        }
    }

    @Test
    fun `压平块必须保留真实海床高当水深基线`() {
        val key = oceanKey()
        val chunk = build(key, deepSeaField, body = earth, flatten = true)
        assertEquals(
            "水深基线必须是块中心的真实地势高",
            SEABED_HEIGHT_M,
            chunk.seabedHeightAtCenterM,
            1e-9,
        )
        // 锚点在水面：方向 × 半径（不是方向 × (半径 + 海床高)）
        val expectedAnchor = key.centerDirection() * earth.radiusM
        assertEquals(expectedAnchor.x, chunk.anchorPositionM.x, 1e-6)
        assertEquals(expectedAnchor.y, chunk.anchorPositionM.y, 1e-6)
        assertEquals(expectedAnchor.z, chunk.anchorPositionM.z, 1e-6)
    }

    @Test
    fun `不压平时深海块仍然画海床`() {
        val key = oceanKey()
        val chunk = build(key, deepSeaField, body = earth, flatten = false)
        assertFalse(chunk.isSeaSurfaceBlock)
        val gridVertexCount = chunk.vertexCount - chunk.skirtVertexCount
        val deepest = (0 until gridVertexCount).minOf { index ->
            (chunk.positionAt(index) + chunk.anchorPositionM).length()
        }
        assertEquals("海床必须沉在海面以下", SEABED_HEIGHT_M, deepest - earth.radiusM, 0.05)
    }

    @Test
    fun `陆地块开压平也逐位不变`() {
        val key = TerrainChunkKey.containing(earth.seed, saharaDirection, CHUNK_LEVEL)
        val plain = build(key, landField, body = earth, flatten = false)
        val flatten = build(key, landField, body = earth, flatten = true)
        assertFalse("陆地块不该被判成海面块", flatten.isSeaSurfaceBlock)
        assertEquals(plain.positionsM.size, flatten.positionsM.size)
        for (index in plain.positionsM.indices) {
            assertEquals("陆地顶点 $index 被压平改动了", plain.positionsM[index], flatten.positionsM[index], 0f)
        }
    }

    @Test
    fun `干天体上负高度是盆地_不许压成海面`() {
        val key = oceanKey()
        val chunk = build(key, dryBasinField, body = dryWorld, flatten = true)
        assertFalse("没有液态水的天体不许出现海面块", chunk.isSeaSurfaceBlock)
        // 而且必须仍然画在盆地底部（压平被禁掉，几何还在 −3 000 m）
        val gridVertexCount = chunk.vertexCount - chunk.skirtVertexCount
        val deepest = (0 until gridVertexCount).minOf { index ->
            (chunk.positionAt(index) + chunk.anchorPositionM).length()
        }
        assertEquals(SEABED_HEIGHT_M, deepest - earth.radiusM, 0.05)
    }

    /** 裙边深度（米）：与 [TerrainChunkMeshBuilder.SKIRT_DEPTH_FRACTION] 同源。 */
    private fun expectedSkirtDepthM(key: TerrainChunkKey): Double =
        key.chunkEdgeM(earth.radiusM) * TerrainChunkMeshBuilder.SKIRT_DEPTH_FRACTION

    /** 太平洋落点上的一个近环块（级别 19：块边长约 19 m）。 */
    private fun oceanKey(): TerrainChunkKey =
        TerrainChunkKey.containing(earth.seed, pacificDirection, CHUNK_LEVEL)

    private fun fieldOf(relief: TerrainRelief, hasLiquidWater: Boolean): TerrainHeightField =
        TerrainHeightField(
            bodySeed = earth.seed,
            amplitudeM = 6_000.0,
            bandLimitRadiusM = earth.radiusM,
            relief = relief,
            hasLiquidWater = hasLiquidWater,
        )

    private fun build(
        key: TerrainChunkKey,
        field: TerrainHeightField,
        body: BodyScale,
        flatten: Boolean,
    ): ChunkMesh =
        TerrainChunkMeshBuilder.build(
            key = key,
            field = field,
            body = body,
            sunDirection = DoubleVec3(0.0, 0.0, 1.0),
            // 裙边一起开：裙边也必须在海面，否则块边界会露出一圈"从水面垂到海床"的墙
            skirt = true,
            flattenSubmergedToSeaLevel = flatten,
        )

    /**
     * 常数高度场：整个天体一个高度，用来把"深海 / 陆地 / 干天体盆地"三种前提写死。
     *
     * `heightMetersAt` 直接返回米，绕过振幅换算（`heightPerAmplitude` 只是把同一件事
     * 用比例表达一遍，供契约测试用）。
     */
    private class ConstantRelief(private val heightM: Double) : TerrainRelief {
        override val id: String get() = "test-constant"
        override val label: String get() = "用例常数高度"

        override fun heightPerAmplitude(
            x: Double,
            y: Double,
            z: Double,
            footprintM: Double,
        ): Double = heightM / 6_000.0

        override fun heightMetersAt(
            x: Double,
            y: Double,
            z: Double,
            footprintM: Double,
            baseAmplitudeM: Double,
        ): Double = heightM

        override fun albedoInto(
            x: Double,
            y: Double,
            z: Double,
            footprintM: Double,
            out: MutableLinearRgb,
        ): Boolean = false
    }

    private companion object {
        /**
         * 用例用的块级别：19 是毫米档最近的一环（块边长约 19 m，格子 0.8 m）。
         *
         * 取近环是因为远环（4.9 km）一块能跨过整条海岸线，"整块都在水下"就不再成立。
         */
        const val CHUNK_LEVEL = 19

        /** 海床高（米）：−3 000 远深于地球的雾饱和距离（1.8 km），是原来的错误现场。 */
        const val SEABED_HEIGHT_M = -3_000.0

        /** 陆地高（米）。 */
        const val LAND_HEIGHT_M = 300.0
    }
}
