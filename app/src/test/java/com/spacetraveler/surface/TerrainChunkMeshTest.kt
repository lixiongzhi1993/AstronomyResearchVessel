package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TerrainChunkMeshBuilder` 的**几何事实锁**（`design/landing-and-terrain.md` §5.3 / §5.4 / §10 S3）。
 *
 * ## 锁的四件事
 *
 * 1. **顶点数 = 625 / 三角形数 = 1,152**：这不是装饰数字，它是 S0 实测的
 *    `replaceWithMeshModel ≈ 9.29 ms` 对应的那个规模；改了就要重测帧预算（§6.1）。
 * 2. **同级相邻块共享边完全重合**：接缝不需要任何对齐逻辑，前提是"同方向同高度"。
 * 3. **曲率 sag 误差 ≤ 1%**：地形必须按真球面垂下去，否则远处地面像一块悬空的平板。
 * 4. **绕向**：立方球六个面的 `(u,v)` 朝向不同，绕向反了整块会消失（背面剔除）。
 */
class TerrainChunkMeshTest {

    /** 参照地球：级别表与 sag 数值都按它算。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 71L)

    /** 太阳方向：斜上方，保证明暗面都出现（避免"全黑所以看不出来"的假通过）。 */
    private val sunDirection = DoubleVec3(0.6, 0.5, -0.62).normalized()

    /** 相对误差判据。 */
    private fun assertRelative(expected: Double, actual: Double, tolerance: Double, what: String) {
        val allowed = abs(expected) * tolerance
        assertTrue("$what：期望 $expected ±$allowed，实际 $actual", abs(actual - expected) <= allowed)
    }

    /** L15 的块（305 m）：S3 里用来做"静态一块"的观察对象。 */
    private fun chunk(level: Int, x: Int, y: Int): TerrainChunkKey =
        TerrainChunkKey(bodySeed = earth.seed, face = 0, level = level, x = x, y = y)

    /** 625 顶点 / 1,152 三角形，与 §5.3 的默认网格一致。 */
    @Test
    fun `默认网格顶点与三角形数正确`() {
        val mesh =
            TerrainChunkMeshBuilder.build(
                key = chunk(15, 100, 100),
                field = TerrainHeightField.forBody(earth),
                body = earth,
                sunDirection = sunDirection,
            )
        assertEquals(625, mesh.vertexCount)
        assertEquals(1_152, mesh.triangleCount)
        assertEquals(0, mesh.skirtVertexCount)
    }

    /** 裙边必须额外增加 `4 × quads` 个顶点与 `4 × quads × 2` 个三角形。 */
    @Test
    fun `裙边增加顶点与三角形`() {
        val field = TerrainHeightField.forBody(earth)
        val plain =
            TerrainChunkMeshBuilder.build(
                key = chunk(15, 100, 100),
                field = field,
                body = earth,
                sunDirection = sunDirection,
            )
        val withSkirt =
            TerrainChunkMeshBuilder.build(
                key = chunk(15, 100, 100),
                field = field,
                body = earth,
                sunDirection = sunDirection,
                skirt = true,
            )
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        assertEquals(4 * quads, withSkirt.skirtVertexCount)
        assertEquals(625 + 4 * quads, withSkirt.vertexCount)
        assertEquals(1_152 + 4 * quads * 2, withSkirt.triangleCount)
        assertEquals(plain.vertexCount, 625)
    }

    /**
     * 同级相邻块的共享边**逐位重合**。
     *
     * 做法：同一物理方向从"左块右边"与"右块左边"两条路径取，位置差应恰好等于两个锚点之差。
     * 若这里出现误差，接缝处会看到一条发亮的裂缝。
     */
    @Test
    fun `同级相邻块共享边位置一致`() {
        val field = TerrainHeightField.forBody(earth)
        val leftKey = chunk(15, 100, 100)
        val rightKey = chunk(15, 101, 100)

        // 共享边上的同一个物理方向
        val fromLeft = leftKey.directionAt(1.0, 0.5)
        val fromRight = rightKey.directionAt(0.0, 0.5)
        assertEquals("共享边方向不一致", 0.0, fromLeft.distanceTo(fromRight), 1e-12)

        // 高度必须一致（同方向同函数）
        assertEquals(field.heightM(fromLeft), field.heightM(fromRight), 0.0)

        // 块内相对坐标的差必须恰好是两个锚点之差
        val height = field.heightM(fromLeft)
        val leftAnchor = leftKey.centerDirection() * (earth.radiusM + field.heightM(leftKey.centerDirection()))
        val rightAnchor = rightKey.centerDirection() * (earth.radiusM + field.heightM(rightKey.centerDirection()))
        val leftRelative = fromLeft * (earth.radiusM + height) - leftAnchor
        val rightRelative = fromRight * (earth.radiusM + height) - rightAnchor
        val anchorDelta = rightAnchor - leftAnchor
        // (P − leftAnchor) − (P − rightAnchor) 必须恰好等于 rightAnchor − leftAnchor
        assertEquals(
            "两条路径还原出的世界位置不一致",
            0.0,
            (leftRelative - rightRelative).distanceTo(anchorDelta),
            1e-6,
        )
    }

    /**
     * 曲率 sag：块角点相对中心切平面的下垂量必须等于 `chordSagM`（误差 ≤ 1%）。
     *
     * 用一个**大块**（L5，边长约 313 km）来验：小块（19 m）的 sag 只有 7 µm，
     * 落在单精度末位噪声里，测不出真实错误。同时把振幅压到 1 m，
     * 让"高度起伏"不污染"纯曲率"的判据。
     */
    @Test
    fun `曲率 sag 误差不超过百分之一`() {
        val flatField = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 1.0)
        val key = chunk(5, 10, 10)
        val mesh =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = flatField,
                body = earth,
                sunDirection = sunDirection,
            )

        val anchorDirection = key.centerDirection()
        // 角点（0,0）与中心（12,12）都在网格上
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        val centerVertex = 12 * (quads + 1) + 12
        val cornerVertex = 0
        val centerPosition = mesh.positionAt(centerVertex)
        val cornerPosition = mesh.positionAt(cornerVertex)
        // 块内坐标以中心为原点：中心的径向分量为 0，角点的径向分量就是负的 sag
        val measuredSag = -DoubleVec3.dot(cornerPosition, anchorDirection)

        // 弦长 = 角点在切平面上的投影长度
        val radialComponent = DoubleVec3.dot(cornerPosition, anchorDirection)
        val tangent = cornerPosition - anchorDirection * radialComponent
        val chordDistanceM = tangent.length()
        val expectedSag = earth.chordSagM(chordDistanceM)

        assertTrue("弦长应当为正（角点与中心不重合）：$chordDistanceM", chordDistanceM > 1_000.0)
        assertRelative(expectedSag, measuredSag, 0.01, "曲率 sag")
        // 中心顶点必须落在切平面上（它的 sag 是 0）
        assertTrue("中心顶点的径向分量应接近 0，实际 ${-DoubleVec3.dot(centerPosition, anchorDirection)}", abs(DoubleVec3.dot(centerPosition, anchorDirection)) < 1.0)
    }

    /** 所有法线必须是单位向量。 */
    @Test
    fun `网格法线都是单位向量`() {
        val mesh =
            TerrainChunkMeshBuilder.build(
                key = chunk(15, 100, 100),
                field = TerrainHeightField.forBody(earth),
                body = earth,
                sunDirection = sunDirection,
            )
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * ChunkMesh.VERTEX_COMPONENTS
            val normal =
                DoubleVec3(
                    mesh.normals[base].toDouble(),
                    mesh.normals[base + 1].toDouble(),
                    mesh.normals[base + 2].toDouble(),
                )
            assertEquals("顶点 $vertex 的法线不是单位向量", 1.0, normal.length(), 1e-5)
        }
    }

    /**
     * 绕向：每个三角形必须**逆时针朝外**（从球外看）。
     *
     * 判据：`(b−a) × (c−a)` 与块的外法向（锚点方向）同侧。
     * 这一条在六个面上都要成立 —— 立方球各面的 `(u,v)` 朝向不同，绕向反了整块被剔除。
     */
    @Test
    fun `所有三角形绕向朝外`() {
        val field = TerrainHeightField.forBody(earth)
        for (face in 0 until TerrainChunkKey.FACE_COUNT) {
            val key = TerrainChunkKey(bodySeed = earth.seed, face = face, level = 12, x = 3, y = 2)
            val mesh =
                TerrainChunkMeshBuilder.build(
                    key = key,
                    field = field,
                    body = earth,
                    sunDirection = sunDirection,
                )
            val outward = key.centerDirection()
            var checked = 0
            var triangle = 0
            while (triangle < mesh.triangleCount) {
                val a = mesh.positionAt(mesh.indices[triangle * 3])
                val b = mesh.positionAt(mesh.indices[triangle * 3 + 1])
                val c = mesh.positionAt(mesh.indices[triangle * 3 + 2])
                val normal = DoubleVec3.cross(b - a, c - a)
                assertTrue(
                    "面 $face 的第 $triangle 个三角形绕向朝内",
                    DoubleVec3.dot(normal, outward) > 0.0,
                )
                checked++
                triangle++
            }
            assertTrue("面 $face 没有可检查的三角形", checked > 0)
        }
    }

    /** 顶点色必须在 [0,1] 内且不含 NaN。 */
    @Test
    fun `顶点色在可显示范围内`() {
        val mesh =
            TerrainChunkMeshBuilder.build(
                key = chunk(15, 100, 100),
                field = TerrainHeightField.forBody(earth),
                body = earth,
                sunDirection = sunDirection,
            )
        for (index in 0 until mesh.colors.size) {
            val channel = mesh.colors[index]
            assertTrue("颜色分量 $channel 越界", channel in 0f..1f)
        }
    }

    /**
     * 距离雾：给了观察者以后，同一块的整体颜色必须**明显更接近天空色**。
     *
     * 这条防的是"雾参数写了但距离恒为 0"这类沉默失效 —— 那时画面完全正常，只是没有空气感。
     */
    @Test
    fun `有观察者时远处顶点被雾化`() {
        val field = TerrainHeightField.forBody(earth)
        val key = chunk(11, 300, 300)
        // 观察者放在块正上方 12 km：块内各点到它的距离差足以产生不同的雾
        val observer = key.centerDirection() * (earth.radiusM + 12_000.0)
        val plain =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                sunDirection = sunDirection,
            )
        val fogged =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                sunDirection = sunDirection,
                observerPositionM = observer,
                viewDistanceM = 20_000.0,
            )

        val sky = SurfaceColorizer.horizonColor(earth.hasAtmosphere)
        fun averageDistanceToSky(mesh: ChunkMesh): Double {
            var sum = 0.0
            for (vertex in 0 until mesh.vertexCount) {
                val base = vertex * ChunkMesh.VERTEX_COMPONENTS
                val dr = mesh.colors[base] - sky.red
                val dg = mesh.colors[base + 1] - sky.green
                val db = mesh.colors[base + 2] - sky.blue
                sum += sqrt((dr * dr + dg * dg + db * db).toDouble())
            }
            return sum / mesh.vertexCount
        }

        val plainDistance = averageDistanceToSky(plain)
        val foggedDistance = averageDistanceToSky(fogged)
        assertTrue(
            "雾化后应更接近天空色：无雾平均距离 $plainDistance，有雾 $foggedDistance",
            foggedDistance < plainDistance,
        )
    }

    /** 非法格子数必须在建网格前失败。 */
    @Test(expected = IllegalArgumentException::class)
    fun `非法的格子数被拒绝`() {
        TerrainChunkMeshBuilder.build(
            key = chunk(15, 1, 1),
            field = TerrainHeightField.forBody(earth),
            body = earth,
            sunDirection = sunDirection,
            quads = 0,
        )
    }

    /** 顶点间距必须等于块边长 / 格子数（用于对照 §5.3 的密度）。 */
    @Test
    fun `顶点间距与块边长一致`() {
        val key = chunk(19, 1_000, 1_000)
        val edge = key.chunkEdgeM(earth.radiusM)
        assertEquals(edge / TerrainChunkMeshBuilder.GRID_QUADS, TerrainChunkMeshBuilder.vertexSpacingM(key, earth), 1e-9)
        // L19 的块边长应约 19 m，顶点间距约 0.8 m
        assertRelative(19.0, edge, 0.02, "L19 块边长")
        assertRelative(19.0 / 24.0, TerrainChunkMeshBuilder.vertexSpacingM(key, earth), 0.02, "L19 顶点间距")
    }

    /**
     * 片元路径（`PURE_ALBEDO`）的顶点色**不许含光照**。
     *
     * 为什么这条必须锁：`terrainChunk.glsl` 自己算 Lambert，若顶点色里还烘着光照，
     * 地面会被乘两次 —— 画面上只是"偏暗"，很容易被当成雾或色板调错，查起来极慢。
     * 判据用两个完全相反的太阳方向：只要颜色有任何变化，就说明光照还留在顶点色里。
     */
    @Test
    fun `纯反照率顶点色不随太阳方向变化`() {
        val field = TerrainHeightField.forBody(earth)
        val key = chunk(15, 400, 400)
        val lit =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                sunDirection = sunDirection,
                vertexColorRole = TerrainChunkMeshBuilder.VertexColorRole.PURE_ALBEDO,
            )
        val dark =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                // 与 [sunDirection] 反向：若顶点色还烘光照，这一份必然整体变暗
                sunDirection = -sunDirection,
                vertexColorRole = TerrainChunkMeshBuilder.VertexColorRole.PURE_ALBEDO,
            )
        for (index in lit.colors.indices) {
            assertEquals("顶点 $index 的颜色随太阳方向变了（双重光照）", lit.colors[index], dark.colors[index], 1e-6f)
        }
    }

    /**
     * 片元路径的顶点色**也不许含距离雾**（雾由片元按 `viewDistanceM` 现算，
     * 顶点色再叠一层就是两层雾：贴地时中景会被糊掉一档）。
     *
     * 判据：给不给观察者，颜色必须逐顶点相同。
     */
    @Test
    fun `纯反照率顶点色不随观察者距离变化`() {
        val field = TerrainHeightField.forBody(earth)
        val key = chunk(11, 320, 320)
        val observer = key.centerDirection() * (earth.radiusM + 12_000.0)
        val withoutObserver =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                sunDirection = sunDirection,
                vertexColorRole = TerrainChunkMeshBuilder.VertexColorRole.PURE_ALBEDO,
            )
        val withObserver =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                sunDirection = sunDirection,
                observerPositionM = observer,
                viewDistanceM = 20_000.0,
                vertexColorRole = TerrainChunkMeshBuilder.VertexColorRole.PURE_ALBEDO,
            )
        for (index in withoutObserver.colors.indices) {
            assertEquals(
                "顶点 $index 的颜色被顶点雾改过（片元里会叠两层雾）",
                withoutObserver.colors[index],
                withObserver.colors[index],
                1e-6f,
            )
        }
    }

    /**
     * 裙边**墙根的位置必须由原边界顶点精确推出**，深度等于块边长的 5%。
     *
     * 判据不是"顶点数变多了"，而是"每一条墙根都能在原来的网格边界上找到同一方向的顶点，
     * 且径向只下沉了 `SKIRT_DEPTH_FRACTION × 块边长`"。
     * 若有人把裙边写成"沿块法线下沉"或"沿锚点方向下沉"，墙角会与地面错开，
     * 缝隙换到裙边与地面之间 —— 从画面看同样是天光细线，但更难定位。
     */
    @Test
    fun `裙边墙根落在原边界顶点下方且深度等于块边长的百分之五`() {
        val field = TerrainHeightField.forBody(earth)
        val key = chunk(15, 100, 100)
        val mesh =
            TerrainChunkMeshBuilder.build(
                key = key,
                field = field,
                body = earth,
                sunDirection = sunDirection,
                skirt = true,
            )
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        val gridVertexCount = (quads + 1) * (quads + 1)
        assertEquals(4 * quads, mesh.skirtVertexCount)
        assertEquals(gridVertexCount + 4 * quads, mesh.vertexCount)

        val anchorDirection = key.centerDirection()
        val anchor = anchorDirection * (earth.radiusM + field.heightM(anchorDirection))
        val skirtDepthM = key.chunkEdgeM(earth.radiusM) * TerrainChunkMeshBuilder.SKIRT_DEPTH_FRACTION

        for (skirtVertex in gridVertexCount until mesh.vertexCount) {
            val position = mesh.positionAt(skirtVertex)
            // 墙根 = 方向 × (R + h − 深度) − 锚点 ⇒ 加回锚点就是"径向长度少了一个深度"
            val radial = position + anchor
            val radialLength = radial.length()
            assertTrue("裙边顶点 $skirtVertex 的径向长度非正：$radialLength", radialLength > 0.0)
            val direction = radial * (1.0 / radialLength)
            // 同一方向上抬一个深度就是原边界顶点
            val topOfWall = direction * (radialLength + skirtDepthM) - anchor
            var nearest = Double.MAX_VALUE
            var nearestVertex = -1
            for (gridVertex in 0 until gridVertexCount) {
                val gap = (mesh.positionAt(gridVertex) - topOfWall).length()
                if (gap < nearest) {
                    nearest = gap
                    nearestVertex = gridVertex
                }
            }
            assertTrue(
                "裙边顶点 $skirtVertex 的墙顶在网格边界上找不到对应顶点（最近 $nearestVertex 差 ${nearest} m）",
                nearest <= 1e-3,
            )
        }
    }

    /**
     * 裙边深度必须**盖得住不同级相邻块的几何缝**。
     *
     * 缝从哪来：两级相邻时，粗块的边是一条 25 点的折线，细块在同一段上采样 25 点（段长只有一半），
     * 于是两条折线在中间处不重合 —— 高度差越大、块越大，缝越宽。
     *
     * 判据：把细块边界上每个点到粗块边界折线的最近距离取最大值，
     * 必须小于粗块的裙边深度（`5% × 粗块边长`）。否则关不掉的细缝会露成天光。
     */
    @Test
    fun `裙边深度足以盖住不同级相邻块的接缝`() {
        val field = TerrainHeightField.forBody(earth)
        // 覆盖"近处 19 m"到"远处 4.9 km"的整段量程：粗块边长越大，几何缝越难盖
        for (level in intArrayOf(11, 13, 15, 17, 19)) {
            val coarse = chunk(level, 40, 40)
            val fine = coarse.children()[0]
            val quads = TerrainChunkMeshBuilder.GRID_QUADS

            // 粗块下边（v = 0）：u 从 0 到 1
            val coarseEdge = (0..quads).map { column -> coarse.directionAt(column.toDouble() / quads, 0.0) }
            // 细块下边（v = 0）：只覆盖粗块左半段
            val fineEdge = (0..quads).map { column -> fine.directionAt(column.toDouble() / quads, 0.0) }

            fun worldPosition(direction: DoubleVec3): DoubleVec3 =
                direction * (earth.radiusM + field.heightM(direction))

            val coarseWorld = coarseEdge.map(::worldPosition)
            var worstGapM = 0.0
            for (fineDirection in fineEdge) {
                val point = worldPosition(fineDirection)
                var nearestSegmentGap = Double.MAX_VALUE
                for (segment in 0 until coarseWorld.size - 1) {
                    val a = coarseWorld[segment]
                    val b = coarseWorld[segment + 1]
                    val ab = b - a
                    val t = DoubleVec3.dot(point - a, ab) / DoubleVec3.dot(ab, ab).coerceAtLeast(1e-12)
                    val clamped = t.coerceIn(0.0, 1.0)
                    val onSegment = a + ab * clamped
                    val gap = (point - onSegment).length()
                    if (gap < nearestSegmentGap) nearestSegmentGap = gap
                }
                if (nearestSegmentGap > worstGapM) worstGapM = nearestSegmentGap
            }

            val skirtDepthM = coarse.chunkEdgeM(earth.radiusM) * TerrainChunkMeshBuilder.SKIRT_DEPTH_FRACTION
            assertTrue(
                "L$level 的接缝 $worstGapM m 超过裙边深度 $skirtDepthM m（墙面盖不住，会露细缝）",
                worstGapM < skirtDepthM,
            )
        }
    }
}
