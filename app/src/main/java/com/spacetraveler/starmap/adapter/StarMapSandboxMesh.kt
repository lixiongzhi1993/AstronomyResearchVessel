package com.spacetraveler.starmap.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.DensityVolume
import com.spacetraveler.starmap.StarMapCloud
import com.spacetraveler.starmap.StarMapDotSize
import com.spacetraveler.starmap.StarMapDensityField
import com.spacetraveler.starmap.StarMapSandbox
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.starmap.StarMapTierMarks
import com.spacetraveler.starmap.StarMapTierShape
import com.spacetraveler.starmap.StarMapView
import com.spacetraveler.starmap.StarMapWaypointLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 沙盘用到的**全部程序化网格**（纯几何，不建资源）。
 *
 * 拆出来的理由与 `StarDustMesh` 一样：几何构建是纯 Kotlin，平台上传才是瓶颈，
 * 两者之间的耗时归属必须能分开（KB 06 §7.4.1 的教训）。
 *
 * ## 顶点预算（每一个都写在调用处）
 *
 * | 网格 | 顶点 | 一次上传 ≈ |
 * | --- | --- | --- |
 * | 光点云（约 5000 点 × 4） | 20k | 230 ms |
 * | 瞄准圈（64 段 × 4） | 256 | < 5 ms |
 * | 层级标记（3–8 段 × 4） | 12–32 | < 5 ms |
 * | 飞船轮廓（11 段 × 4） | 44 | < 5 ms |
 * | 雷达屏圆盘（48 段 + 圆心） | 49 | < 5 ms |
 *
 * 只有光点云会随缩放重建；其余都在装配时建一次。
 */

/**
 * 光晕四边形相对亮核半径的倍数。
 *
 * 亮核大约占四边形半径的 0.28，所以 2.6 倍之后亮核仍接近原来的 1.5 px，
 * 多出来的一圈是淡光晕。不能再放大：18 px 的雾团曾经铺成厘米级圆斑。
 */
private const val GLOW_QUAD_SCALE: Float = 2.6f

/**
 * 光点云：每个光点 1 个**朝向眼睛**的四边形（见 [StarMapCloud.VERTICES_PER_DOT]）。
 *
 * 法线是「眼睛 − 光点」，不是从沙盘球心向外的径向。径向法线会把圆面贴在同心球壳上，
 * 靠近时就看成被压扁的圆点。朝向眼睛之后，正看是一枚发光圆，顶点仍是 4 个，不必为每个点建球。
 *
 * 顶点色是饱和色相，alpha 是覆盖度。四角的 UV 铺满发光贴图（亮核 + 软光晕）。
 *
 * @param eyeLocalM 眼睛在光点网格局部坐标里的位置（米）。和 [center] 同一套坐标
 * @param constantScreenSize 为真时按眼距放大世界半径，屏幕像素数不随靠近变化。行星系天体传 false
 */
fun buildDotMeshModel(
    cloud: StarMapCloud,
    offsetM: ChartVector,
    eyeLocalM: Vector3,
    constantScreenSize: Boolean = true,
): MeshModel? {
    if (cloud.count == 0 && cloud.linkCount == 0) return null
    val vertices = cloud.count * StarMapCloud.VERTICES_PER_DOT + cloud.linkVertexCount
    val positions = ArrayList<Vector3>(vertices)
    val normals = ArrayList<Vector3>(vertices)
    val colors = ArrayList<Color4>(vertices)
    val uvs = ArrayList<Vector2>(vertices)
    for (index in 0 until cloud.count) {
        val center = Vector3(
            cloud.positionsM[index * 3],
            cloud.positionsM[index * 3 + 1],
            cloud.positionsM[index * 3 + 2],
        )
        val towardEye = Vector3(
            eyeLocalM.x - center.x,
            eyeLocalM.y - center.y,
            eyeLocalM.z - center.z,
        )
        val facing = if (towardEye.length() < 1e-4f) Vector3.FORWARD else towardEye.normalize()
        val distanceScale = if (constantScreenSize) {
            StarMapDotSize.distanceScale(towardEye.length())
        } else {
            1f
        }
        val radius = cloud.radiiM[index] * GLOW_QUAD_SCALE * distanceScale
        val alpha = if (index < cloud.alphas.size) cloud.alphas[index] else 1f
        val color = Color4(
            cloud.colorsM[index * 3],
            cloud.colorsM[index * 3 + 1],
            cloud.colorsM[index * 3 + 2],
            alpha,
        )
        val axisA = tangentOf(facing, Vector3(0f, 1f, 0f))
        val axisB = crossProduct(facing, axisA).normalize()
        appendQuad(positions, normals, colors, center, facing, axisA, axisB, radius, color)
        uvs += Vector2(0f, 0f)
        uvs += Vector2(1f, 0f)
        uvs += Vector2(1f, 1f)
        uvs += Vector2(0f, 1f)
    }
    val orbit = orbitRibbonColor()
    for (index in 0 until cloud.linkCount) {
        val from = Vector3(
            cloud.linkPointsM[index * 6],
            cloud.linkPointsM[index * 6 + 1],
            cloud.linkPointsM[index * 6 + 2],
        )
        val to = Vector3(
            cloud.linkPointsM[index * 6 + 3],
            cloud.linkPointsM[index * 6 + 4],
            cloud.linkPointsM[index * 6 + 5],
        )
        val mid = Vector3(
            (from.x + to.x) * 0.5f,
            (from.y + to.y) * 0.5f,
            (from.z + to.z) * 0.5f,
        )
        val radial = Vector3(
            (mid.x + offsetM.x).toFloat(),
            (mid.y + offsetM.y).toFloat(),
            (mid.z + offsetM.z).toFloat(),
        ).normalize()
        val safeRadial = if (radial.length() < 0.5f) Vector3.FORWARD else radial
        val direction = Vector3(to.x - from.x, to.y - from.y, to.z - from.z)
        var width = crossProduct(direction, safeRadial)
        if (width.length() < 1e-6f) width = crossProduct(direction, Vector3(0f, 1f, 0f))
        width = width.normalize()
        val half = ORBIT_RIBBON_HALF_WIDTH_M
        val offset = width.times(half)
        positions += from.plus(offset)
        positions += to.plus(offset)
        positions += to.minus(offset)
        positions += from.minus(offset)
        repeat(4) {
            normals += safeRadial
            colors += orbit
        }
        // 四角都采样贴图中心：中心不透明，色带才是一条实线，而不是一串光点。
        repeat(4) { uvs += Vector2(0.5f, 0.5f) }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = quadIndices(cloud.count + cloud.linkCount),
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 光点云的固定包围盒（半径 × 1.05，只影响视锥剔除）。
 *
 * **必须稳定**：实测包围盒逐帧微动会让 `replaceWithMeshModel` 慢 4–7 倍
 * （KB 06 §7.4.1 / BUG-0065 §16）。光点云的盒子由固定的模型半径算出，从不变。
 */
fun dotCloudBoundingBox(): BoundingBox {
    val half = StarMapSandbox.MODEL_RADIUS_M * 1.05f
    return BoundingBox(Vector3.ZERO, Vector3(half, half, half))
}

/**
 * 密度场切成三组轴向薄片，铺满模型球。
 *
 * 薄片是实心四边形（UV 固定在贴图中心），不是朝向球心的软边圆斑。
 * 顶点在重建焦点的局部米坐标里，和光点云同一套平移。
 * 落在模型球外的角不画，所以放大之后雾跟着被看的那一块空间走，不会铺出桌子。
 *
 * @param volume 直角密度格。空场返回 null
 * @param view 当前视角（只用放大倍数）
 * @param buildFocusMpc 重建焦点（Mpc）
 */
fun buildDensitySliceMesh(
    volume: DensityVolume,
    view: StarMapView,
    buildFocusMpc: ChartVector,
): MeshModel? {
    if (volume.isClear) return null
    val half = StarMapSandbox.MODEL_RADIUS_M
    val metersPerMpc = (StarMapScale.mapZoom(view) * StarMapSandbox.sandboxMetersPerMpc()).toFloat()
    if (metersPerMpc <= 0f) return null
    val positions = ArrayList<Vector3>()
    val normals = ArrayList<Vector3>()
    val colors = ArrayList<Color4>()
    val uvs = ArrayList<Vector2>()
    val sliceCount = 6
    val cellCount = 14
    val step = (half * 2f) / cellCount
    val limit2 = half * half
    fun cornerAlpha(x: Float, y: Float, z: Float): Float {
        if (x * x + y * y + z * z > limit2) return 0f
        val worldX = buildFocusMpc.x + x / metersPerMpc
        val worldY = buildFocusMpc.y + y / metersPerMpc
        val worldZ = buildFocusMpc.z + z / metersPerMpc
        // opacity 已经是单片上限。再除以切片数会把脊削到看不见；重叠靠密度脊本身变少。
        return volume.sample(worldX, worldY, worldZ) * volume.opacity
    }
    fun emit(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, x3: Float, y3: Float, z3: Float, normal: Vector3) {
        val a0 = cornerAlpha(x0, y0, z0)
        val a1 = cornerAlpha(x1, y1, z1)
        val a2 = cornerAlpha(x2, y2, z2)
        val a3 = cornerAlpha(x3, y3, z3)
        if (a0 < 0.004f && a1 < 0.004f && a2 < 0.004f && a3 < 0.004f) return
        positions += Vector3(x0, y0, z0)
        positions += Vector3(x1, y1, z1)
        positions += Vector3(x2, y2, z2)
        positions += Vector3(x3, y3, z3)
        repeat(4) { normals += normal }
        colors += Color4(StarMapDensityField.RED, StarMapDensityField.GREEN, StarMapDensityField.BLUE, a0)
        colors += Color4(StarMapDensityField.RED, StarMapDensityField.GREEN, StarMapDensityField.BLUE, a1)
        colors += Color4(StarMapDensityField.RED, StarMapDensityField.GREEN, StarMapDensityField.BLUE, a2)
        colors += Color4(StarMapDensityField.RED, StarMapDensityField.GREEN, StarMapDensityField.BLUE, a3)
        repeat(4) { uvs += Vector2(0.5f, 0.5f) }
    }
    for (slice in 0 until sliceCount) {
        val along = -half + (slice + 0.5f) / sliceCount * (half * 2f)
        for (row in 0 until cellCount) {
            val a = -half + row * step
            val b = a + step
            for (column in 0 until cellCount) {
                val c = -half + column * step
                val d = c + step
                emit(c, a, along, d, a, along, d, b, along, c, b, along, Vector3.FORWARD)
                emit(along, c, a, along, d, a, along, d, b, along, c, b, Vector3(1f, 0f, 0f))
                emit(c, along, a, d, along, a, d, along, b, c, along, b, Vector3(0f, 1f, 0f))
            }
        }
    }
    val quadCount = positions.size / 4
    if (quadCount == 0) return null
    return densityMesh(positions, normals, colors, uvs, quadCount)
}

/** 还没有密度时占住网格资源，后面的替换才有对象可换。四个顶点覆盖度都是 0。 */
fun emptyFogSliceMesh(): MeshModel {
    val positions = arrayListOf(
        Vector3(0f, 0f, 0f),
        Vector3(0.001f, 0f, 0f),
        Vector3(0.001f, 0.001f, 0f),
        Vector3(0f, 0.001f, 0f),
    )
    val normals = ArrayList<Vector3>(4)
    val colors = ArrayList<Color4>(4)
    val uvs = ArrayList<Vector2>(4)
    repeat(4) {
        normals += Vector3.FORWARD
        colors += Color4(StarMapDensityField.RED, StarMapDensityField.GREEN, StarMapDensityField.BLUE, 0f)
        uvs += Vector2(0.5f, 0.5f)
    }
    return densityMesh(positions, normals, colors, uvs, 1)
}

/**
 * 航点层还没有布局时占住网格资源。
 *
 * 与 [emptyFogSliceMesh] 同一条理由：`MeshResource` 必须先建出来才有对象可以
 * `replaceWithMeshModel`。这里给一个 alpha = 0 的极小四边形 —— 画出来完全透明，
 * 不会在沙盘中心留下一个绿点。
 */
fun emptyWaypointMesh(): MeshModel {
    val positions = arrayListOf(
        Vector3(0f, 0f, 0f),
        Vector3(0.001f, 0f, 0f),
        Vector3(0.001f, 0.001f, 0f),
        Vector3(0f, 0.001f, 0f),
    )
    val normals = ArrayList<Vector3>(4)
    val colors = ArrayList<Color4>(4)
    repeat(4) {
        normals += Vector3.FORWARD
        colors += Color4(0f, 0f, 0f, 0f)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = quadIndices(1),
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/** 薄片网格的共同收口。 */
private fun densityMesh(
    positions: List<Vector3>,
    normals: List<Vector3>,
    colors: List<Color4>,
    uvs: List<Vector2>,
    quadCount: Int,
): MeshModel {
    return MeshModel(
        positions = positions,
        triangleIndices = quadIndices(quadCount),
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 瞄准圈：单位半径的圆环（内径 [innerRatio]），法线朝局部 +Z。
 *
 * 段数 64：0.032 m 的圈在 0.5 m 处看，64 段的多边形边与弧差 < 0.05 mm，
 * 再高就是白花顶点。
 *
 * @param innerRatio 内径 / 外径。沙盘瞄准圈用 [StarMapSandbox.RETICLE_INNER_RATIO]（0.80 = 1.6 mm 线宽）
 * @param color 环的颜色（黄 / 绿由材质切换，这里只给一个中性值）
 */
fun buildRingMeshModel(innerRatio: Float = 0.90f, color: Color4 = Color4.WHITE): MeshModel {
    val segments = 64
    val positions = ArrayList<Vector3>(segments * 4)
    val normals = ArrayList<Vector3>(segments * 4)
    val colors = ArrayList<Color4>(segments * 4)
    for (index in 0 until segments) {
        val a0 = 2.0 * PI * index / segments
        val a1 = 2.0 * PI * (index + 1) / segments
        val c0 = cos(a0).toFloat()
        val s0 = sin(a0).toFloat()
        val c1 = cos(a1).toFloat()
        val s1 = sin(a1).toFloat()
        positions += Vector3(c0 * innerRatio, s0 * innerRatio, 0f)
        positions += Vector3(c0, s0, 0f)
        positions += Vector3(c1, s1, 0f)
        positions += Vector3(c1 * innerRatio, s1 * innerRatio, 0f)
        repeat(4) {
            normals += Vector3.FORWARD
            colors += color
        }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = quadIndices(segments),
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 飞船标记的**轮廓线**（单位半径，局部 +X 是机头，画面朝 +Z）。
 *
 * 形状来自 `ShipAnchorModelSpec` 量到的包围盒比例：全长 1.0、翼展 0.816、高 0.31。
 * 这里画的是**俯视轮廓**（三角翼 + 尾喷口缺口），因为标记只有 5 cm 大，
 * 侧视厚度在这个尺寸上读不出来，多画一圈立体结构只会让线糊成一团。
 *
 * @param lineRatio 线宽 / 半径
 * @param color 线色（常规为绿色）
 */
fun buildShipOutlineMeshModel(lineRatio: Float = 0.055f, color: Color4 = Color4.WHITE): MeshModel {
    val outline = SHIP_OUTLINE
    val positions = ArrayList<Vector3>(outline.size * 4)
    val normals = ArrayList<Vector3>(outline.size * 4)
    val colors = ArrayList<Color4>(outline.size * 4)
    for (index in outline.indices) {
        val from = outline[index]
        val to = outline[(index + 1) % outline.size]
        val dx = to.x - from.x
        val dy = to.y - from.y
        val length = sqrt(dx * dx + dy * dy)
        if (length < 1e-6f) continue
        // 线段的法向（每段一个四边形，不做斜接：5 cm 的标记上看不出接缝）
        val normal = Vector3(-dy / length, dx / length, 0f)
        val offset = normal.times(lineRatio * 0.5f)
        val base = positions.size
        positions += Vector3(from.x, from.y, 0f).plus(offset)
        positions += Vector3(to.x, to.y, 0f).plus(offset)
        positions += Vector3(to.x, to.y, 0f) - offset
        positions += Vector3(from.x, from.y, 0f) - offset
        repeat(4) {
            normals += Vector3.FORWARD
            colors += color
        }
        // 手写索引：四边形的两个三角形
        triangleScratch.add(base)
        triangleScratch.add(base + 1)
        triangleScratch.add(base + 2)
        triangleScratch.add(base)
        triangleScratch.add(base + 2)
        triangleScratch.add(base + 3)
    }
    val indices = ArrayList<Int>(triangleScratch)
    triangleScratch.clear()
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 星图层级标记：把 [StarMapTierShape] 的线段表展开成细四边形（单位半径，法线朝局部 +Z）。
 *
 * ## 为什么与飞船轮廓不共用一段代码
 *
 * 飞船轮廓是**闭合多边形**（每段首尾相接，可以共享顶点）；层级标记的括号是**离散折角**，
 * 段与段之间故意断开。共用一段"按多边形描边"的实现会让括号自动连成一圈，
 * 三种形状的差别就消失了。这里逐段独立建四边形，段数直接来自
 * [StarMapTierMarks.strokesOf]，所以"形状不同"在顶点数上也是可断言的。
 *
 * @param shape 形态（星系团 / 星系 / 行星系）
 * @param color 线色（加法材质的基色保持白色，颜色在顶点色里）
 */
fun buildTierMarkerMeshModel(
    shape: StarMapTierShape,
    color: Color4 = Color4.WHITE,
): MeshModel {
    val strokes = StarMapTierMarks.strokesOf(shape)
    val halfWidth = StarMapTierMarks.LINE_HALF_WIDTH_RATIO
    val positions = ArrayList<Vector3>(strokes.size * 4)
    val normals = ArrayList<Vector3>(strokes.size * 4)
    val colors = ArrayList<Color4>(strokes.size * 4)
    for (stroke in strokes) {
        val fromX = stroke[0]
        val fromY = stroke[1]
        val toX = stroke[2]
        val toY = stroke[3]
        val dx = toX - fromX
        val dy = toY - fromY
        val length = sqrt(dx * dx + dy * dy)
        if (length < 1e-6f) continue
        // 线段法向；不做斜接（10 mm 的标记上看不出接缝，与飞船轮廓同一条取舍）
        val normalX = -dy / length * halfWidth
        val normalY = dx / length * halfWidth
        positions += Vector3(fromX + normalX, fromY + normalY, 0f)
        positions += Vector3(toX + normalX, toY + normalY, 0f)
        positions += Vector3(toX - normalX, toY - normalY, 0f)
        positions += Vector3(fromX - normalX, fromY - normalY, 0f)
        repeat(4) {
            normals += Vector3.FORWARD
            colors += color
        }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = quadIndices(positions.size / 4),
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 航点层的**一整张网格**：实心光点 + 绿色细虚线。
 *
 * ## 为什么点与线共用一张网格
 *
 * 两者材质相同（白色加法 + 顶点色）、显隐规则相同（只在有锁定目标时画）。
 * 分成两个实体就要两套资源、两次 `replaceWithMeshModel`；合成一张之后
 * 联动期间每帧只需要重建一次（≤ 200 顶点，实测 3 ms 级）。
 *
 * ## 朝向
 *
 * 光点是"朝向眼睛"的四边形，虚线段是"朝向眼睛"的带子（宽度方向 = `跨段方向 × 指向眼睛`）。
 * 眼睛必须**与顶点同一套坐标**（内容空间，相对沙盘中心、未旋转）——
 * 传 Stage 坐标会让光点在星图转到侧面时变成扁片。
 *
 * @param layout 本帧的航点布局（点已在沙盘米、连线已按模型边界裁剪）
 * @param eyeLocalM 眼睛在内容空间里的位置（米）
 * @param dotRadiusM 光点半径（米）
 * @param lineWidthM 虚线线宽（米）
 * @param dotColor 光点颜色
 * @param lineColor 虚线颜色
 * @param dashCount 每条连线的虚线段数（长度变化时靠段距拉伸，不重建结构）
 * @param hideAimedDot 是否跳过"已被锁定圈取代"的航点光点。
 *   **只在它正好落在瞄准圈里时才为 true**（见 `StarMapRig.applyWaypointLayer`）：
 *   平移途中圈还没追上它，这时把点藏掉会让人以为目标消失了
 * @param shipLinkColor 起点段（`[飞船标志] → 下一航点`）的颜色；`null` = 不画起点段。
 *   由宿主按 [com.spacetraveler.starmap.StarMapShipLinkTone] 映射，**alpha 必须是 1**
 *   （加法混合下半透明等于看不见）
 * @return 网格；没有可画的点与线时 `null`
 */
fun buildWaypointLayerMeshModel(
    layout: StarMapWaypointLayout,
    eyeLocalM: Vector3,
    dotRadiusM: Float,
    lineWidthM: Float,
    dotColor: Color4,
    lineColor: Color4,
    dashCount: Int = 20,
    hideAimedDot: Boolean = false,
    shipLinkColor: Color4? = null,
): MeshModel? {
    val drawShipLink = layout.shipLink != null && shipLinkColor != null
    val quadBudget =
        layout.dots.size * 4 +
            layout.segments.size * dashCount * 4 +
            (if (drawShipLink) dashCount * 4 else 0)
    val positions = ArrayList<Vector3>(quadBudget)
    val normals = ArrayList<Vector3>(quadBudget)
    val colors = ArrayList<Color4>(quadBudget)
    val indices = ArrayList<Int>(quadBudget / 2)
    for (dot in layout.dots) {
        if (!dot.insideModel) continue
        // 折叠时只画一个点：被折进来的航点不再单独画（见 StarMapWaypoints）
        // 已被锁定绿圈取代的那一站也不画点（需求：绿点"替换为"锁定小圆圈）
        if (hideAimedDot && dot.aimed) continue
        val center = Vector3(
            dot.positionM.x.toFloat(),
            dot.positionM.y.toFloat(),
            dot.positionM.z.toFloat(),
        )
        val face = eyeLocalM.minus(center).normalize()
        val normal = if (face.length() < 0.5f) Vector3.FORWARD else face
        val reference = if (kotlin.math.abs(normal.y) > 0.95f) Vector3(1f, 0f, 0f) else Vector3.UP
        val right = crossProduct(normal, reference).normalize()
        val up = crossProduct(right, normal).normalize()
        val base = positions.size
        positions += center.minus(right.times(dotRadiusM)).minus(up.times(dotRadiusM))
        positions += center.plus(right.times(dotRadiusM)).minus(up.times(dotRadiusM))
        positions += center.plus(right.times(dotRadiusM)).plus(up.times(dotRadiusM))
        positions += center.minus(right.times(dotRadiusM)).plus(up.times(dotRadiusM))
        repeat(4) {
            normals += normal
            colors += dotColor
        }
        appendQuadIndices(indices, base)
    }
    for (segment in layout.segments) {
        appendDashedLine(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            fromM = segment.fromM,
            toM = segment.toM,
            eyeLocalM = eyeLocalM,
            lineWidthM = lineWidthM,
            color = lineColor,
            dashCount = dashCount,
        )
    }
    // 起点段：单独一支颜色（跟随飞船标志）。画在航点段之后，重叠时它在上。
    val shipLink = layout.shipLink
    if (shipLink != null && shipLinkColor != null) {
        appendDashedLine(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            fromM = shipLink.fromM,
            toM = shipLink.toM,
            eyeLocalM = eyeLocalM,
            lineWidthM = lineWidthM,
            color = shipLinkColor,
            dashCount = dashCount,
        )
    }
    if (positions.isEmpty()) return null
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 往缓冲里追加一段"朝向眼睛"的虚线。
 *
 * 航点之间的段与起点段共用这一个函数：线宽、段距、朝向算法必须**完全一致**，
 * 否则同一张图里会出现两种粗细的虚线（起点段看起来像另一种东西）。
 *
 * @param positions 顶点（局部坐标，米，相对沙盘中心、未旋转）
 * @param normals 法线（每个顶点一份）
 * @param colors 顶点色（每个顶点一份）
 * @param indices 三角形下标
 * @param fromM 起点（沙盘米）
 * @param toM 终点（沙盘米）
 * @param eyeLocalM 眼睛位置（与顶点同一套坐标）
 * @param lineWidthM 线宽（米）
 * @param color 这一段虚线的顶点色
 * @param dashCount 段数
 */
private fun appendDashedLine(
    positions: MutableList<Vector3>,
    normals: MutableList<Vector3>,
    colors: MutableList<Color4>,
    indices: MutableList<Int>,
    fromM: ChartVector,
    toM: ChartVector,
    eyeLocalM: Vector3,
    lineWidthM: Float,
    color: Color4,
    dashCount: Int,
) {
    if (dashCount <= 0) return
    val from = Vector3(fromM.x.toFloat(), fromM.y.toFloat(), fromM.z.toFloat())
    val to = Vector3(toM.x.toFloat(), toM.y.toFloat(), toM.z.toFloat())
    val along = to.minus(from)
    val length = along.length()
    if (length < 1e-6f) return
    val direction = along.times(1f / length)
    val mid = from.plus(along.times(0.5f))
    val toEye = eyeLocalM.minus(mid).normalize()
    var side = crossProduct(direction, toEye)
    if (side.length() < 1e-4f) {
        // 连线正对着眼睛：任取一个垂直方向，画出来是一条短横线而不是消失
        val reference = if (kotlin.math.abs(direction.y) > 0.95f) Vector3(1f, 0f, 0f) else Vector3.UP
        side = crossProduct(direction, reference)
    }
    side = side.normalize().times(lineWidthM * 0.5f)
    val faceNormal = crossProduct(direction, side).normalize()
    val step = 1.0f / dashCount
    val fill = 0.55f
    for (index in 0 until dashCount) {
        val x0 = index * step
        val x1 = x0 + step * fill
        val start = from.plus(direction.times(length * x0))
        val end = from.plus(direction.times(length * x1))
        val base = positions.size
        positions += start.minus(side)
        positions += end.minus(side)
        positions += end.plus(side)
        positions += start.plus(side)
        repeat(4) {
            normals += faceNormal
            colors += color
        }
        appendQuadIndices(indices, base)
    }
}

/**
 * 层级标记的固定包围盒（单位半径 1.05）。
 *
 * **必须稳定**：与瞄准圈、飞船标记同一条教训 —— 逐帧微动的包围盒会让
 * `replaceWithMeshModel` 慢 4–7 倍（KB 06 §7.4.1 / BUG-0065 §16）。
 */
fun tierMarkerBoundingBox(): BoundingBox = BoundingBox(Vector3.ZERO, Vector3(1.05f, 1.05f, 0.05f))

/**
 * 航点**实心光点**：一个单位半径的实心圆面（法线朝局部 +Z）。
 *
 * 为什么是实心圆而不是环：需求原文要求"实心绿色亮点"，而瞄准 / 锁定圈本身就是环
 * （[buildRingMeshModel]）—— 两者在形状上就分得开，不必靠颜色硬区分。
 *
 * @param segments 圆周分段。16 段在 3.5 mm 半径上每段 1.4 mm，肉眼已看不出多边形
 * @param color 填充色（顶点色；材质保持白色加法）
 */
fun buildWaypointDotMeshModel(
    segments: Int = 16,
    color: Color4 = Color4.WHITE,
): MeshModel {
    val positions = ArrayList<Vector3>(segments + 1)
    val normals = ArrayList<Vector3>(segments + 1)
    val colors = ArrayList<Color4>(segments + 1)
    positions += Vector3.ZERO
    for (index in 0 until segments) {
        val angle = 2.0 * PI * index / segments
        positions += Vector3(cos(angle).toFloat(), sin(angle).toFloat(), 0f)
    }
    repeat(positions.size) {
        normals += Vector3.FORWARD
        colors += color
    }
    val indices = ArrayList<Int>(segments * 3)
    for (index in 0 until segments) {
        indices.add(0)
        indices.add(index + 1)
        indices.add((index + 1) % segments + 1)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 航点之间的**绿色细虚线**：单位长度的一段虚线，沿局部 +X 从 0 铺到 1。
 *
 * ## 为什么做成"单位长度 + 实体缩放"而不按真实长度重建
 *
 * 联动时航点每帧都在动（平移 + 放大，持续几秒）。若每帧重建网格，7 段 × N 个点
 * 会让主线程每秒付十几次 `replaceWithMeshModel`。做成单位长度后，每帧只写
 * **位置 / 旋转 / 缩放**三个变换：虚线长度随缩放同步拉伸，正好就是需求里
 * "距离尺度足够的航点之间需要随着星图放大而同步拉伸距离"。
 *
 * 缩放只作用在 X（长度）上，Y 上的线宽由调用方按米给，所以虚线不会随距离变粗。
 *
 * @param dashCount 虚线段数。20 段在 0.6 m 长的连线上每段 3 cm，看得出是虚线又不是斑点
 * @param duty 每段里"实线"占的比例（0–1）
 * @param color 线色（顶点色）
 */
fun buildDashedSegmentMeshModel(
    dashCount: Int = 20,
    duty: Float = 0.55f,
    color: Color4 = Color4.WHITE,
): MeshModel {
    val count = dashCount.coerceAtLeast(1)
    val fill = duty.coerceIn(0.05f, 0.95f)
    val step = 1.0f / count
    val positions = ArrayList<Vector3>(count * 4)
    val normals = ArrayList<Vector3>(count * 4)
    val colors = ArrayList<Color4>(count * 4)
    for (index in 0 until count) {
        val x0 = index * step
        val x1 = x0 + step * fill
        positions += Vector3(x0, -0.5f, 0f)
        positions += Vector3(x1, -0.5f, 0f)
        positions += Vector3(x1, 0.5f, 0f)
        positions += Vector3(x0, 0.5f, 0f)
        repeat(4) {
            normals += Vector3.FORWARD
            colors += color
        }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = quadIndices(count),
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 飞船标记的**实心**图标（途中用）：同一个轮廓三角化成扇形。
 *
 * @param color 填充色（途中为红色半透明，透明度在材质上）
 */
fun buildShipSilhouetteMeshModel(color: Color4 = Color4.WHITE): MeshModel {
    val outline = SHIP_OUTLINE
    val positions = ArrayList<Vector3>(outline.size + 1)
    val normals = ArrayList<Vector3>(outline.size + 1)
    val colors = ArrayList<Color4>(outline.size + 1)
    // 重心当扇心：轮廓是星形多边形（三角翼），重心落在内部
    var cx = 0f
    var cy = 0f
    outline.forEach {
        cx += it.x
        cy += it.y
    }
    cx /= outline.size
    cy /= outline.size
    positions += Vector3(cx, cy, 0f)
    outline.forEach { positions += Vector3(it.x, it.y, 0f) }
    repeat(positions.size) {
        normals += Vector3.FORWARD
        colors += color
    }
    val indices = ArrayList<Int>(outline.size * 3)
    for (index in outline.indices) {
        indices.add(0)
        indices.add(index + 1)
        indices.add((index + 1) % outline.size + 1)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 雷达屏圆盘（法线朝 +Y，带 UV）。
 *
 * ## 为什么要带 UV
 *
 * 雷达屏是**贴图圆盘**，必须给出 `uv0`：圆心 = `(0.5, 0.5)`，圆周 = 单位圆。
 * 星图里其它网格全是纯色（`uv0 = emptyList()`），复用它们会得到"整张图缩成一个点"的
 * 效果 —— 同心圆会变成一圈环状色带。UV 的 v 轴按"屏幕坐标"向下，所以 z 取负。
 *
 * @param radiusM 半径（米）
 * @param segments 圆周分段（48 段在 0.32 m 半径上每段 4.2 cm，圆环边缘看不出来）
 */
fun buildRadarDiscMeshModel(radiusM: Float, segments: Int = 48): MeshModel {
    val positions = ArrayList<Vector3>(segments + 1)
    val normals = ArrayList<Vector3>(segments + 1)
    val colors = ArrayList<Color4>(segments + 1)
    val uvs = ArrayList<Vector2>(segments + 1)
    positions += Vector3(0f, 0f, 0f)
    uvs += Vector2(0.5f, 0.5f)
    normals += Vector3(0f, 1f, 0f)
    colors += Color4.WHITE
    for (index in 0 until segments) {
        val angle = 2.0 * PI * index / segments
        val cos = cos(angle).toFloat()
        val sin = sin(angle).toFloat()
        positions += Vector3(radiusM * cos, 0f, radiusM * sin)
        uvs += Vector2(0.5f + cos * 0.5f, 0.5f - sin * 0.5f)
        normals += Vector3(0f, 1f, 0f)
        colors += Color4.WHITE
    }
    val indices = ArrayList<Int>(segments * 3)
    for (index in 0 until segments) {
        indices.add(0)
        indices.add(1 + index)
        indices.add(1 + (index + 1) % segments)
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 行星轨道色带的半宽（米）。全宽 2.2 px，与子项目笔画粗细一致。
 * 再细，80 AU 的取景里轨道会收成亚像素。
 */
private const val ORBIT_RIBBON_HALF_WIDTH_M: Float = 1.1f * 0.001f

/** 轨道色带的顶点色。最高通道为 1，和光点同一套「色相不洗白」。 */
private fun orbitRibbonColor(): Color4 = Color4(186f / 255f, 214f / 255f, 1f, 0.95f)

/** 每 4 个顶点一个四边形的索引（0,1,2 / 0,2,3 偏移）。 */
private fun quadIndices(quadCount: Int): List<Int> {
    val indices = ArrayList<Int>(quadCount * 6)
    for (quad in 0 until quadCount) {
        val base = quad * 4
        indices.add(base)
        indices.add(base + 1)
        indices.add(base + 2)
        indices.add(base)
        indices.add(base + 2)
        indices.add(base + 3)
    }
    return indices
}

/** 追加一个四边形的两个三角形索引（顶点从 [base] 开始，顺序 0-1-2 / 0-2-3）。 */
private fun appendQuadIndices(indices: MutableList<Int>, base: Int) {
    indices.add(base)
    indices.add(base + 1)
    indices.add(base + 2)
    indices.add(base)
    indices.add(base + 2)
    indices.add(base + 3)
}

/** 追加一个以 [normal] 为法线、边长 2×[halfSize] 的四边形。 */
private fun appendQuad(
    positions: MutableList<Vector3>,
    normals: MutableList<Vector3>,
    colors: MutableList<Color4>,
    center: Vector3,
    normal: Vector3,
    axisA: Vector3,
    axisB: Vector3,
    halfSize: Float,
    color: Color4,
) {
    positions += center.plus(axisA.times(-halfSize)).plus(axisB.times(-halfSize))
    positions += center.plus(axisA.times(halfSize)).plus(axisB.times(-halfSize))
    positions += center.plus(axisA.times(halfSize)).plus(axisB.times(halfSize))
    positions += center.plus(axisA.times(-halfSize)).plus(axisB.times(halfSize))
    repeat(4) {
        normals += normal
        colors += color
    }
}

/** 与 [normal] 正交的一个切向；法线接近 ±Y 时改用 +X 当参考轴（避免叉积退化）。 */
private fun tangentOf(normal: Vector3, up: Vector3): Vector3 {
    val reference = if (kotlin.math.abs(normal.y) > 0.99f) Vector3(1f, 0f, 0f) else up
    val tangent = crossProduct(reference, normal).normalize()
    return if (tangent.length() < 0.5f) Vector3(1f, 0f, 0f) else tangent
}

/** 叉积（SDK 静态方法的签名在不同版本里不一致，这里自己写）。 */
private fun crossProduct(a: Vector3, b: Vector3): Vector3 = Vector3(
    a.y * b.z - a.z * b.y,
    a.z * b.x - a.x * b.z,
    a.x * b.y - a.y * b.x,
)

/** 手写索引时的临时缓冲（避免每段都新建一个 ArrayList）。 */
private val triangleScratch = ArrayList<Int>(64)

/**
 * 飞船俯视轮廓（单位半径，+X 机头）。
 *
 * 比例来自 `ShipAnchorModelSpec`：全长 1.0、翼展 0.816、高 0.31。
 * 归一化到"外接圆半径 = 0.5"（机头在 +0.5），再由实体缩放到
 * [StarMapSandbox.SHIP_MARKER_RADIUS_M]，所以这里不需要再乘任何尺度。
 * ⚠️ 因为归一化半径是 0.5，实际画出来的轮廓外接圆 = 0.5 × 那个常量。
 */
private val SHIP_OUTLINE: List<Vector3> = run {
    // 原始坐标：机头 +0.50，尾 −0.42，翼展半宽 0.408（= 0.816 / 2）
    val raw = listOf(
        Vector2(0.50f, 0.00f),   // 机头
        Vector2(0.16f, 0.09f),   // 前缘根部
        Vector2(-0.06f, 0.36f),  // 翼尖前
        Vector2(-0.30f, 0.40f),  // 翼尖后
        Vector2(-0.20f, 0.13f),  // 翼根后缘
        Vector2(-0.38f, 0.11f),  // 尾喷口外
        Vector2(-0.38f, -0.11f), // 尾喷口外（下）
        Vector2(-0.20f, -0.13f), // 翼根后缘（下）
        Vector2(-0.30f, -0.40f), // 翼尖后（下）
        Vector2(-0.06f, -0.36f), // 翼尖前（下）
        Vector2(0.16f, -0.09f),  // 前缘根部（下）
    )
    raw.map { Vector3(it.x, it.y, 0f) }
}
