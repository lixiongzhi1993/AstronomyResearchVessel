package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind

/**
 * 一块地形的**渲染网格数据**（单精度、块内相对坐标）。
 *
 * ## 为什么位置是"相对块中心"而不是天体坐标
 *
 * `design/landing-and-terrain.md` §4.1：体固定坐标是双精度，但**交给渲染的必须是块内相对坐标**
 * ——地球尺度上单精度的最小可分辨位移约 0.76 m，直接传天体坐标会让顶点抖动成"沙砾"。
 * 块内相对坐标的量级是"块对角线"（4.8 m – 39 km），单精度足够。
 * 换算成世界位置由适配层用"锚点 + 块内坐标"完成（锚点重定，§4.2）。
 *
 * ## 三个数组为什么平铺成 FloatArray
 *
 * 它们最终要直接喂给 `MeshModel`（每顶点 3 个分量），平铺省掉一次装箱转换；
 * 而 `List<Vec3>` 在 625 顶点 × 3 数组上会产生上万个小对象，是 GC 抖动的来源。
 *
 * @param positionsM 顶点位置，块内相对坐标（米），每顶点 3 个分量
 * @param normals 顶点法线（单位向量，天体坐标系），每顶点 3 个分量
 * @param colors 顶点色（线性 RGB），每顶点 3 个分量
 * @param indices 三角形索引（逆时针为正面，已按该块的朝向校正过）
 * @param skirtVertexCount 裙边额外顶点数（0 = 没有裙边）。用于日志与顶点预算核对
 * @param isSeaSurfaceBlock 这块几何是否被压成了**海面**（球面 r = 平均半径），而不是真实海床。
 *   见 [TerrainChunkMeshBuilder.build] 的 `flattenSubmergedToSeaLevel`（BUG-0153）
 * @param seabedHeightAtCenterM 块中心的**真实**地势高度（米，相对海平面，可负）。
 *   海面块的着色器要用它当水深基线：几何在海面，但水有多深只能由这个数给
 * @param anchorPositionM 这块网格实际使用的**块锚点**（天体坐标，米）：海面块是 `方向 × 半径`，
 *   其余是 `方向 × (半径 + 块中心地势高)`。摆位与片元参数都必须用它，不能各自按高度场重算
 */
class ChunkMesh(
    val positionsM: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val indices: IntArray,
    val skirtVertexCount: Int,
    val isSeaSurfaceBlock: Boolean = false,
    val seabedHeightAtCenterM: Double = 0.0,
    val anchorPositionM: DoubleVec3 = DoubleVec3.ZERO,
) {
    init {
        require(positionsM.size % VERTEX_COMPONENTS == 0) {
            "位置数组长度必须是 $VERTEX_COMPONENTS 的倍数，收到 ${positionsM.size}"
        }
        require(normals.size == positionsM.size) { "法线数组必须与位置等长" }
        require(colors.size == positionsM.size) { "颜色数组必须与位置等长" }
        require(indices.size % 3 == 0) { "索引数必须是 3 的倍数，收到 ${indices.size}" }
        require(skirtVertexCount in 0..vertexCount) { "裙边顶点数越界：$skirtVertexCount" }
    }

    /** 顶点数（含裙边）。 */
    val vertexCount: Int get() = positionsM.size / VERTEX_COMPONENTS

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 顶点的位置（米，块内相对坐标）；[vertexIndex] 越界会抛 [IndexOutOfBoundsException]。 */
    fun positionAt(vertexIndex: Int): DoubleVec3 {
        val base = vertexIndex * VERTEX_COMPONENTS
        return DoubleVec3(
            positionsM[base].toDouble(),
            positionsM[base + 1].toDouble(),
            positionsM[base + 2].toDouble(),
        )
    }

    /** 一行说明，用于 `S3` 日志与预算核对。 */
    fun describe(): String =
        "顶点 $vertexCount（裙边 $skirtVertexCount）· 三角形 $triangleCount" +
            if (isSeaSurfaceBlock) " · 海面块（水深基线 ${"%.1f".format(seabedHeightAtCenterM)}m）" else ""

    companion object {
        /** 每个顶点的分量数（位置 / 法线 / 颜色都是 x,y,z）。 */
        const val VERTEX_COMPONENTS = 3
    }
}

/**
 * 把 [TerrainChunkKey] 变成 [ChunkMesh]（`landing-and-terrain.md` §5.3 / §5.4 / §5.5）。
 *
 * ## 一块网格长什么样
 *
 * 每块一个**规则网格**：`quads × quads` 个格子、`(quads+1)²` 个顶点。默认 `quads = 24`
 * ⇒ 625 顶点 / 1,152 三角形 —— 这个数不是凑的：S0 实测 `replaceWithMeshModel` 在 625 顶点上
 * 约 **9.29 ms**，正好落在"一帧留一半给上传（≤ 700 顶点）"以内（§6.1）。
 *
 * ## 接缝怎么处理
 *
 * | 缝 | 做法 |
 * | --- | --- |
 * | 同级相邻块 | 边界顶点采样同一 [TerrainHeightField] ⇒ 位置天然重合，**不需要对齐逻辑** |
 * | 不同级 / 跨面 | 裙边：边界向下拉 `0.05 × 块边长`，把裂缝盖住（§5.4） |
 *
 * 裙边默认**关**：同级拼接不需要它，开着等于白花 4×quads 个顶点。流式调度（S5）在
 * 不同级相邻时才打开。
 */
object TerrainChunkMeshBuilder {

    /**
     * 顶点色里该装什么（两条渲染路径的**分工**，不是风格选项）。
     *
     * | 值 | 谁用 | 装什么 |
     * | --- | --- | --- |
     * | [LIT_SURFACE] | 顶点色路径（`UnlitMaterial`，`shaderMaterialPath == null`） | 反照率 × 光照 × 距离雾 —— 这个材质不做光照，颜色就是最终像素 |
     * | [PURE_ALBEDO] | 片元路径（`ShaderGraphMaterial`，`terrainChunk.glsl`） | **未受光的线性反照率** —— 光照 / 雾 / 细节全由片元现算 |
     *
     * 为什么必须分两种：片元路径下顶点色只当"真实反照率"的来源（`ND_geomcolor_color3`）。
     * 若沿用烘好的最终色，片元会再乘一次光照、再叠一层雾 ⇒ 地面明显发暗、雾成两层。
     * 反过来，顶点色路径拿纯原色就是一片没有明暗的平色。两条路径互斥，所以每块只装一种。
     */
    enum class VertexColorRole {
        /** 反照率 × 光照 × 雾：给不做光照的 `UnlitMaterial` 直接显示。 */
        LIT_SURFACE,

        /** 未受光的线性反照率：给 `terrainChunk.glsl` 当底色端口（`usesVertexAlbedo = 1`）。 */
        PURE_ALBEDO,
    }

    /**
     * 每边的格子数（§5.3 的 `TERRAIN_GRID_QUADS = 24`）。
     *
     * 为什么是 24 而不是 16/32：16 → 289 顶点，一块 19 m 的块每 1.2 m 一个顶点，
     * 近处色带明显；32 → 1,089 顶点，`replace` 约 12.5 ms，超过半帧预算（§6.1）。
     */
    const val GRID_QUADS = 24

    /**
     * 裙边深度相对块边长的比例（§5.4 的 `0.05 × 块边长`）。
     *
     * 取 4 × 块边长 × 最大坡度（≈0.0125 的坡度）—— 我们的高度场坡度很少超过这个值；
     * 更深只会让裙边在侧视时露出来。
     */
    const val SKIRT_DEPTH_FRACTION = 0.05

    /**
     * 构建一块地形网格。
     *
     * @param key 块地址（决定方向与块内坐标系）
     * @param field 高度场（高度与法线的唯一来源）
     * @param body 天体尺度（半径 + 是否有大气 + 种子）
     * @param sunDirection 指向主星的方向（单位向量）；传 [DoubleVec3.ZERO] 表示只剩环境光
     * @param quads 每边格子数，默认 [GRID_QUADS]
     * @param skirt 是否加裙边（不同级相邻时需要）
     * @param observerPositionM 观察者位置（天体坐标系，米）。为 `null` 或 [viewDistanceM] ≤ 0
     *   时**不烘距离雾** —— 雾依赖观察者，静态块算不出来
     * @param viewDistanceM 本带视距（米），只在 [observerPositionM] 非空时有意义
     * @param vertexColorRole 顶点色里装什么（见 [VertexColorRole]）。片元路径传
     *   [VertexColorRole.PURE_ALBEDO]，顶点色路径用默认值
     * @param flattenSubmergedToSeaLevel 整块都在海面以下时，把顶点压到**海面球面**（r = 半径）
     *   而不是画 4.5 km 下的海床（BUG-0153）。只在片元路径上开：顶点色路径的距离雾是
     *   烘进顶点色的，几何挪了位置而颜色没挪，会变成"压平后仍然一片天空色"。
     *   干天体（[BodyScale.climate] 没有液态水）天然不满足下面那个与条件，不受影响
     */
    fun build(
        key: TerrainChunkKey,
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        quads: Int = GRID_QUADS,
        skirt: Boolean = false,
        observerPositionM: DoubleVec3? = null,
        viewDistanceM: Double = 0.0,
        vertexColorRole: VertexColorRole = VertexColorRole.LIT_SURFACE,
        flattenSubmergedToSeaLevel: Boolean = false,
    ): ChunkMesh {
        require(quads >= 1) { "每边格子数必须 ≥ 1，收到 $quads" }
        val radiusM = body.radiusM
        val amplitudeM = field.amplitudeM
        val anchorDirection = key.centerDirection()
        // 块中心**真实**地势高：既是普通块的锚点高度，也是海面块的水深基线
        val seabedHeightM = field.heightM(anchorDirection)
        val anchorPosition = anchorDirection * (radiusM + seabedHeightM)
        // 只有"有液态水 + 调用方允许压平"才需要先记下每个顶点的高度（判整块是否全在水下）
        val mayFlatten = flattenSubmergedToSeaLevel && field.hasLiquidWater

        val gridVertexCount = (quads + 1) * (quads + 1)
        val ringVertexCount = if (skirt) 4 * quads else 0
        val totalVertexCount = gridVertexCount + ringVertexCount
        // 顶点间距 = 一次顶点色采样覆盖的地表米数：真实反照率按它选 mip，
        // 否则 4.8 m 的块会在远处取到 0.18° 的细节（花斑）或反过来糊成一片。
        val vertexFootprintM = key.chunkEdgeM(radiusM) / quads.toDouble()
        // 逐顶点复用的底色容器（热循环零分配；625 个顶点共用一份）
        val biomeScratch = MutableLinearRgb()
        // 判"整块是否都在海面以下"用的高度缓存（只有海面压平才分配，一次建块一份）
        val gridHeights = if (mayFlatten) DoubleArray(gridVertexCount) else null

        val positions = FloatArray(totalVertexCount * ChunkMesh.VERTEX_COMPONENTS)
        val normals = FloatArray(totalVertexCount * ChunkMesh.VERTEX_COMPONENTS)
        val colors = FloatArray(totalVertexCount * ChunkMesh.VERTEX_COMPONENTS)

        // 先建主网格，同时记下四个边界上的顶点索引与方向（裙边要用）
        val ringIndices = IntArray(ringVertexCount)
        val ringDirections = arrayOfNulls<DoubleVec3>(ringVertexCount)

        for (row in 0..quads) {
            val vFraction = row.toDouble() / quads
            for (column in 0..quads) {
                val uFraction = column.toDouble() / quads
                val direction = key.directionAt(uFraction, vFraction)
                val height = field.heightM(direction)
                val position = direction * (radiusM + height) - anchorPosition
                val normal = field.normalAt(direction, radiusM)
                val vertexIndex = row * (quads + 1) + column
                gridHeights?.set(vertexIndex, height)
                writeVertex(
                    positions = positions,
                    normals = normals,
                    colors = colors,
                    vertexIndex = vertexIndex,
                    position = position,
                    normal = normal,
                    color = colorOf(
                        field = field,
                        amplitudeM = amplitudeM,
                        height = height,
                        direction = direction,
                        normal = normal,
                        sunDirection = sunDirection,
                        body = body,
                        observerPositionM = observerPositionM,
                        viewDistanceM = viewDistanceM,
                        vertexFootprintM = vertexFootprintM,
                        biomeScratch = biomeScratch,
                        vertexColorRole = vertexColorRole,
                    ),
                )
            }
        }

        // ── 水下块压成海面（BUG-0153）───────────────────────────────────────
        // 整块都在海面以下 ⇒ 这块没有陆地，可见表面只能是**水面**（球面 r = 半径），
        // 不可能是 4.5 km 以下的海床。压平之后：
        //  - 观察者离水面只有几米 ⇒ 距离雾按真实距离算（原来按 4.5 km 算，整窗天空色）；
        //  - 片元着色器仍走水面分支：水深由 `seabedHeightAtCenterM`（块中心真实地势）给出，
        //    所以水色 / 近岸泡沫照旧，只是深度按块量化（近环块 19 m 一档）。
        // 只压"整块都在水下"的块：跨海岸线的块保留真实海床，浅水仍能看见水底，
        // 且块边界处的水深是连续的，不会出现"海面忽然掉下去一截"的台阶。
        var seaSurface = false
        var renderAnchorPosition = anchorPosition
        if (gridHeights != null) {
            var highestM = Double.NEGATIVE_INFINITY
            for (height in gridHeights) if (height > highestM) highestM = height
            if (highestM < 0.0) {
                seaSurface = true
                renderAnchorPosition = anchorDirection * radiusM
                for (row in 0..quads) {
                    val vFraction = row.toDouble() / quads
                    for (column in 0..quads) {
                        val direction = key.directionAt(column.toDouble() / quads, vFraction)
                        writePositionAndNormal(
                            positions = positions,
                            normals = normals,
                            vertexIndex = row * (quads + 1) + column,
                            position = direction * radiusM - renderAnchorPosition,
                            // 水面是球面：法线就是径向（陆地的法线取高度场差分，这里不适用）
                            normal = direction,
                        )
                    }
                }
            }
        }

        val indices = ArrayList<Int>(quads * quads * 6 + ringVertexCount * 6)
        val flipSurface = shouldFlipWinding(
            first = gridPosition(positions, 0, 0, quads),
            second = gridPosition(positions, 1, 0, quads),
            third = gridPosition(positions, 1, 1, quads),
            probe = anchorDirection,
        )
        for (row in 0 until quads) {
            for (column in 0 until quads) {
                val topLeft = row * (quads + 1) + column
                val topRight = topLeft + 1
                val bottomLeft = topLeft + (quads + 1)
                val bottomRight = bottomLeft + 1
                emitQuad(
                    indices = indices,
                    first = topLeft,
                    second = topRight,
                    third = bottomRight,
                    fourth = bottomLeft,
                    reversed = flipSurface,
                )
            }
        }

        if (skirt) {
            collectRing(
                quads = quads,
                ringIndices = ringIndices,
                ringDirections = ringDirections,
                key = key,
            )
            appendSkirt(
                key = key,
                quads = quads,
                field = field,
                body = body,
                sunDirection = sunDirection,
                anchorPosition = renderAnchorPosition,
                anchorDirection = anchorDirection,
                gridVertexCount = gridVertexCount,
                ringIndices = ringIndices,
                ringDirections = ringDirections,
                positions = positions,
                normals = normals,
                colors = colors,
                indices = indices,
                observerPositionM = observerPositionM,
                viewDistanceM = viewDistanceM,
                vertexFootprintM = vertexFootprintM,
                biomeScratch = biomeScratch,
                vertexColorRole = vertexColorRole,
                // 海面块的裙边从水面往下拉：墙根就是水面，不是海床
                constantSurfaceHeightM = if (seaSurface) 0.0 else null,
            )
        }

        return ChunkMesh(
            positionsM = positions,
            normals = normals,
            colors = colors,
            indices = indices.toIntArray(),
            skirtVertexCount = ringVertexCount,
            isSeaSurfaceBlock = seaSurface,
            seabedHeightAtCenterM = seabedHeightM,
            anchorPositionM = renderAnchorPosition,
        )
    }

    /**
     * 计算单个顶点的颜色（含光照与可选的距离雾）。
     *
     * 距离必须由**天体坐标下的真实位置**算（`direction × (R + h)` 减去观察者位置），
     * 不能用块内局部坐标的模长代替 —— 局部坐标以块中心为原点，量级只有几百米，
     * 用它算出来的雾会把整块染成天空色。
     *
     * @param direction 该顶点的天体方向（单位向量），用于还原真实位置
     * @param height 该顶点的高度（米）
     * @param normal 该顶点的法线（单位向量）
     */
    private fun colorOf(
        field: TerrainHeightField,
        amplitudeM: Double,
        height: Double,
        direction: DoubleVec3,
        normal: DoubleVec3,
        sunDirection: DoubleVec3,
        body: BodyScale,
        observerPositionM: DoubleVec3?,
        viewDistanceM: Double,
        vertexFootprintM: Double,
        biomeScratch: MutableLinearRgb,
        vertexColorRole: VertexColorRole,
    ): LinearRgb {
        // 底色：途径有真实反照率就用它（地球 DEM 途径），否则按高度查程序化色板。
        // 逐顶点、每块 625 次，所以走的是零分配版本并把结果写进复用的 scratch。
        val usesRealAlbedo =
            field.albedoInto(direction.x, direction.y, direction.z, vertexFootprintM, biomeScratch)
        val biome =
            if (usesRealAlbedo) {
                biomeScratch.toLinearRgb()
            } else {
                SurfaceColorizer.biomeColor(
                    heightRatio = height / amplitudeM,
                    appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body),
                )
            }
        // 片元路径：底色就是全部（光照 / 雾 / 细节由 `terrainChunk.glsl` 现算）。
        // 不能再叠 `shade` —— 那会变成双重光照，而且雾在片元里还会再叠一层。
        if (vertexColorRole == VertexColorRole.PURE_ALBEDO) return biome
        val distanceM =
            if (observerPositionM != null && viewDistanceM > 0.0) {
                (direction * (body.radiusM + height) - observerPositionM).length()
            } else {
                // 没有观察者就没有雾：静态块的顶点色此时只烘光照
                0.0
            }
        return SurfaceColorizer.shade(
            biome = biome,
            normal = normal,
            sunDirection = sunDirection,
            distanceM = distanceM,
            viewDistanceM = viewDistanceM,
            hasAtmosphere = body.hasAtmosphere,
            // 顶点色烘进的就是"这块地形在雾里收敛到的颜色"，必须与穹顶、GPU 片元路径同源
            daySky = GroundSkyPalette.daySkyOf(body.climate),
            // 天顶 = 该顶点的径向方向；`normal` 是坡面法线，不能拿它判昼夜（同 T2）
            upDirection = direction,
        )
    }

    /** 把顶点写进三个平铺数组。 */
    private fun writeVertex(
        positions: FloatArray,
        normals: FloatArray,
        colors: FloatArray,
        vertexIndex: Int,
        position: DoubleVec3,
        normal: DoubleVec3,
        color: LinearRgb,
    ) {
        writePositionAndNormal(positions, normals, vertexIndex, position, normal)
        val base = vertexIndex * ChunkMesh.VERTEX_COMPONENTS
        colors[base] = color.red
        colors[base + 1] = color.green
        colors[base + 2] = color.blue
    }

    /**
     * 只改位置与法线（颜色保持原样）。
     *
     * 用途：水下块压成海面时，顶点色已经按真实反照率算好（片元路径下水面分支不用它），
     * 只需要把几何挪到海面球面上。
     */
    private fun writePositionAndNormal(
        positions: FloatArray,
        normals: FloatArray,
        vertexIndex: Int,
        position: DoubleVec3,
        normal: DoubleVec3,
    ) {
        val base = vertexIndex * ChunkMesh.VERTEX_COMPONENTS
        positions[base] = position.x.toFloat()
        positions[base + 1] = position.y.toFloat()
        positions[base + 2] = position.z.toFloat()
        normals[base] = normal.x.toFloat()
        normals[base + 1] = normal.y.toFloat()
        normals[base + 2] = normal.z.toFloat()
    }

    /** 主网格第 ([column], [row]) 个顶点的位置。 */
    private fun gridPosition(
        positions: FloatArray,
        column: Int,
        row: Int,
        quads: Int,
    ): DoubleVec3 {
        val index = (row * (quads + 1) + column) * ChunkMesh.VERTEX_COMPONENTS
        return DoubleVec3(
            positions[index].toDouble(),
            positions[index + 1].toDouble(),
            positions[index + 2].toDouble(),
        )
    }

    /**
     * 绕向是否需要反转。
     *
     * 立方球六个面的 `(u, v)` 映射方向不同，**同一个索引顺序在不同面上正面朝向相反**；
     * 不想为六个面各写一套索引（那样加一条边就得改六处），所以在块中心做一次叉积判定。
     */
    private fun shouldFlipWinding(
        first: DoubleVec3,
        second: DoubleVec3,
        third: DoubleVec3,
        probe: DoubleVec3,
    ): Boolean {
        val normal = DoubleVec3.cross(second - first, third - first)
        return DoubleVec3.dot(normal, probe) < 0.0
    }

    /** 按 `(first → second → third → fourth)` 的顺序追加两个三角形。 */
    private fun emitQuad(
        indices: MutableList<Int>,
        first: Int,
        second: Int,
        third: Int,
        fourth: Int,
        reversed: Boolean,
    ) {
        if (reversed) {
            indices += first
            indices += third
            indices += second
            indices += first
            indices += fourth
            indices += third
        } else {
            indices += first
            indices += second
            indices += third
            indices += first
            indices += third
            indices += fourth
        }
    }

    /**
     * 收集四个边界上的顶点索引与方向，顺序为**沿周长一圈**（不重复角点）。
     *
     * 顺序必须是闭合环：裙边按相邻两点连墙，环断了会在角上留一个洞。
     */
    private fun collectRing(
        quads: Int,
        ringIndices: IntArray,
        ringDirections: Array<DoubleVec3?>,
        key: TerrainChunkKey,
    ) {
        var cursor = 0
        fun add(column: Int, row: Int) {
            ringIndices[cursor] = row * (quads + 1) + column
            ringDirections[cursor] = key.directionAt(
                column.toDouble() / quads,
                row.toDouble() / quads,
            )
            cursor++
        }
        // 下边 j=0：i 从 0 到 quads-1（不含右下角）
        for (column in 0 until quads) add(column, 0)
        // 右边 i=quads：j 从 0 到 quads-1（不含右上角）
        for (row in 0 until quads) add(quads, row)
        // 上边 j=quads：i 从 quads 递减到 1（含右上角、不含左上角）
        for (column in quads downTo 1) add(column, quads)
        // 左边 i=0：j 从 quads 递减到 1（含左上角、不含左下角）
        for (row in quads downTo 1) add(0, row)
        check(cursor == ringIndices.size) { "周长顶点数应为 ${ringIndices.size}，实际 $cursor" }
    }

    /**
     * 生成裙边：把边界顶点沿径向下拉一段，再与原来的边界连成一圈墙。
     *
     * 顶点色的装法跟主网格一致（[vertexColorRole]）：裙边是一面墙，片元路径下它也只该带原色。
     *
     * @param constantSurfaceHeightM 非 `null` 时，墙根高度一律用它（米，相对海平面），
     *   不再采样高度场 —— 海面块的墙根是水面 0 m，而高度场在那个方向上是 4.5 km 下的海床
     */
    private fun appendSkirt(
        key: TerrainChunkKey,
        quads: Int,
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        anchorPosition: DoubleVec3,
        anchorDirection: DoubleVec3,
        gridVertexCount: Int,
        ringIndices: IntArray,
        ringDirections: Array<DoubleVec3?>,
        positions: FloatArray,
        normals: FloatArray,
        colors: FloatArray,
        indices: MutableList<Int>,
        observerPositionM: DoubleVec3?,
        viewDistanceM: Double,
        vertexFootprintM: Double,
        biomeScratch: MutableLinearRgb,
        vertexColorRole: VertexColorRole,
        constantSurfaceHeightM: Double? = null,
    ) {
        val radiusM = body.radiusM
        val skirtDepthM = key.chunkEdgeM(radiusM) * SKIRT_DEPTH_FRACTION
        val ringVertexCount = ringIndices.size

        for (ringIndex in 0 until ringVertexCount) {
            val direction = ringDirections[ringIndex] ?: continue
            // 沿径向向内拉：径向向外的方向是 direction 本身
            val height = constantSurfaceHeightM ?: field.heightM(direction)
            val lowered = direction * (radiusM + height - skirtDepthM) - anchorPosition
            val vertexIndex = gridVertexCount + ringIndex
            writeVertex(
                positions = positions,
                normals = normals,
                colors = colors,
                vertexIndex = vertexIndex,
                position = lowered,
                // 裙边是一面竖直的墙，法线取径向：它挡的是"从侧面看过去的裂缝"，不是受光面
                normal = direction,
                // 颜色沿用墙根那一点：裙边只要和被盖住的那一层同色就不会被看出来
                color = colorOf(
                    field = field,
                    amplitudeM = field.amplitudeM,
                    height = height,
                    direction = direction,
                    normal = direction,
                    sunDirection = sunDirection,
                    body = body,
                    observerPositionM = observerPositionM,
                    viewDistanceM = viewDistanceM,
                    vertexFootprintM = vertexFootprintM,
                    biomeScratch = biomeScratch,
                    vertexColorRole = vertexColorRole,
                ),
            )
        }

        // 墙面朝外：探针取"从块中心指向边"的切向方向
        val firstDirection = ringDirections[0] ?: return
        val secondDirection = ringDirections[1 % ringVertexCount] ?: return
        val probe = ((firstDirection + secondDirection) * 0.5 - anchorDirection).normalized()
        val reversed =
            shouldFlipWinding(
                first = positionAt(positions, ringIndices[0]),
                second = positionAt(positions, ringIndices[1 % ringVertexCount]),
                third = positionAt(positions, gridVertexCount + (1 % ringVertexCount)),
                probe = probe,
            )

        for (ringIndex in 0 until ringVertexCount) {
            val next = (ringIndex + 1) % ringVertexCount
            emitQuad(
                indices = indices,
                first = ringIndices[ringIndex],
                second = ringIndices[next],
                third = gridVertexCount + next,
                fourth = gridVertexCount + ringIndex,
                reversed = reversed,
            )
        }
    }

    /** 从平铺数组取一个顶点位置。 */
    private fun positionAt(positions: FloatArray, vertexIndex: Int): DoubleVec3 {
        val base = vertexIndex * ChunkMesh.VERTEX_COMPONENTS
        return DoubleVec3(
            positions[base].toDouble(),
            positions[base + 1].toDouble(),
            positions[base + 2].toDouble(),
        )
    }

    /** 便于日志：块的边长（米）。 */
    fun edgeM(key: TerrainChunkKey, body: BodyScale): Double = key.chunkEdgeM(body.radiusM)
    /**
     * 便于日志：块的顶点间距（米 / 顶点）。
     *
     * 用来对照 §5.3 的级别表判断"近处够不够密"，以及解释顶点色色带的可见程度（V5）。
     */
    fun vertexSpacingM(key: TerrainChunkKey, body: BodyScale, quads: Int = GRID_QUADS): Double =
        edgeM(key, body) / quads.toDouble()
}
