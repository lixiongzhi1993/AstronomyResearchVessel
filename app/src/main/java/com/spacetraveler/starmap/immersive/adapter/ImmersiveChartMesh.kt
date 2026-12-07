package com.spacetraveler.starmap.immersive.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ImmersiveBillboardFrame
import com.spacetraveler.starmap.immersive.ImmersiveChartScene
import com.spacetraveler.starmap.immersive.ImmersiveFogColor
import com.spacetraveler.starmap.immersive.ImmersiveFogPalette
import com.spacetraveler.starmap.immersive.ImmersiveFogShape
import com.spacetraveler.starmap.immersive.ImmersiveGeometry
import com.spacetraveler.starmap.immersive.ImmersiveMeshGeometry
import com.spacetraveler.starmap.immersive.ImmersivePreview
import com.spacetraveler.starmap.immersive.ImmersiveRouteStopState
import com.spacetraveler.starmap.immersive.ImmersiveSceneDot
import com.spacetraveler.starmap.immersive.ImmersiveSceneFog
import com.spacetraveler.starmap.immersive.ImmersiveSceneSprite
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 沉浸星图的**网格装配**：把纯几何（[ImmersiveMeshGeometry]）与场景数据变成平台 `MeshModel`。
 *
 * 这一层只做"顶点 + 索引 + 顶点色 + UV"的搬运，不做判据：
 * 圈该不该画、光点多大、雾什么色，全部在领域层算完（见 `ImmersiveChartScene`）。
 *
 * ## 顶点预算（`replaceWithMeshModel` 实测 ≈ 11.5 ms / 1000 顶点，KB 06 §7.4.1）
 *
 * | 网格 | 顶点 | 什么时候重建 |
 * | --- | --- | --- |
 * | 立方体棱（12 棱 × 4 面 × 2 绕序） | 576 | 换参数时一次 |
 * | 边界圈（72 段 × 4 角 × 2 绕序） | 864 | 建成**单位环**，之后只改变换 |
 * | 光点云（≤ 160 点 × 4） | 640 | 换层时 |
 * | 雾团（24 × 4） | 96 | 换层时 |
 * | 公告板片（菜单 / HUD） | 12 | 建成**单位片**，之后只改变换 |
 *
 * 只有光点云与雾团会随层变化重建；环与片都是单位图元 + 每帧变换。
 */
object ImmersiveChartMesh {

    /** 光晕四边形相对光点半径的倍数（与旧沙盘同口径：亮核约 0.28，外圈是淡光晕）。 */
    private const val DOT_GLOW_SCALE: Float = 2.6f

    /** 光点最小世界半径（米）：再小就不到一像素，画了也看不见。 */
    private const val DOT_MIN_RADIUS_M: Float = 0.0025f

    /** 雾团个数：24 个大四边形，96 个顶点，重建成本几乎为零。 */
    const val FOG_QUAD_COUNT: Int = 24

    /** 雾团四边形相对立方体边长的尺寸：0.85 让相邻团互相重叠，读起来是"连续的雾"。 */
    private const val FOG_QUAD_SCALE: Float = 0.85f

    /**
     * `fitInside` 雾的收缩比例：0.72 让最外一片雾的"中心 + 半宽"仍小于单位半径。
     *
     * 最远样本中心 0.93、半宽 0.40 ⇒ (0.93 + 0.40) × 0.72 = 0.958 < 1，
     * 所以选中光圈里的雾不会穿出光圈（需求第 2 条"刚好被圈在光圈内"）。
     */
    private const val FOG_FIT_INSIDE_SCALE: Float = 0.72f

    /** 边界圈段数：21 cm 半径上每段弧长 ≈ 1.8 cm，近看仍是圆的。 */
    const val RING_SEGMENTS: Int = 72

    /** 球体经线段数（壳与天体球共用）。 */
    private const val SPHERE_SEGMENTS: Int = 48

    /** 球体纬圈数。 */
    private const val SPHERE_RINGS: Int = 24

    /** 单位环的内外半径比：0.955 对应 21 cm 边界上约 1 cm 的圈线宽度。 */
    const val RING_INNER_RATIO: Float = 0.955f

    // ---------------------------------------------------------------- 单位图元

    /**
     * 立方体 12 条棱（细杆）。
     *
     * @param edgeM 边长（米）
     * @param color 顶点色（含 alpha）
     * @param halfWidthM 细杆半宽（米）
     */
    fun cubeBars(edgeM: Double, color: Color4, halfWidthM: Float = 0.0035f): MeshModel? =
        upload(ImmersiveMeshGeometry.cubeEdgeBars(edgeM, halfWidthM), color, uvSphere = false)

    /**
     * 立方体 8 个顶点的**直角线段**（需求星图第 12 条）。
     *
     * @param edgeM 边长（米）
     * @param color 顶点色（含 alpha）
     * @param segmentLengthM 每根线段长度（米），默认 5 cm
     */
    fun cornerBrackets(
        edgeM: Double,
        color: Color4,
        segmentLengthM: Double = ImmersiveMeshGeometry.CORNER_SEGMENT_LENGTH_M,
    ): MeshModel? = upload(
        ImmersiveMeshGeometry.cubeCornerBrackets(edgeM, segmentLengthM),
        color,
        uvSphere = false,
    )

    /**
     * **单位**边界圈：外半径 1、内半径 [RING_INNER_RATIO]，躺在局部 XY 平面、法线 +Z。
     *
     * 建成单位尺寸之后，每帧只需要写实体的"位置 + 朝向 + 缩放"，不必重建网格
     * （重建一次约 0.5 s，逐帧重建会直接把帧率打到个位数）。
     */
    fun unitRing(color: Color4): MeshModel? =
        upload(
            ImmersiveMeshGeometry.billboardRing(
                centerM = Vec3.ZERO,
                frame = UNIT_FRAME,
                innerRadiusM = RING_INNER_RATIO,
                outerRadiusM = 1f,
                segments = RING_SEGMENTS,
            ),
            color,
            uvSphere = false,
        )

    /**
     * 沉浸星图 HUD 的**背板**：半透明黑灰圆角矩形（米，法线 +Z）。
     *
     * 为什么是"实体背板"而不是画进 HUD 贴图：HUD 贴图走加法混合，像素 RGB 直接被加到
     * 背景上，深色只会"提亮"而不会"压暗"（BUG-0262 §5.2）；半透明覆盖度虽然贴图 alpha
     * 拿不到（KB C94），但**材质级 `setOpacity` 是生效的**（同文件 `fillMaterial` 的舷窗
     * 窗面填充用法）。所以"半透明黑灰"只能靠一块独立的、颜色写死在材质上的几何片。
     *
     * 尺寸直接给米（不是单位片）：背板不参与缩放，实体只需写位姿。
     *
     * @param widthM 宽（米）
     * @param heightM 高（米）
     * @param cornerRadiusM 圆角半径（米）
     * @param color 顶点色（**颜色走顶点色**，不走材质基色：实测材质基色在无贴图的
     *   `UnlitMaterial` 上不生效，整片会按白 + 材质透明度画成一块灰白玻璃，见 BUG-0263）
     * @return 网格；参数非法返回 `null`
     */
    fun hudBackdrop(
        widthM: Double,
        heightM: Double,
        cornerRadiusM: Double,
        color: Color4,
    ): MeshModel? =
        upload(
            ImmersiveMeshGeometry.roundedRect(widthM, heightM, cornerRadiusM),
            color,
            uvSphere = false,
        )

    /**
     * **单位**四边形：局部 XY 平面上 [-0.5, 0.5]²，法线 +Z，UV 铺满 0..1。
     *
     * 菜单 / HUD 的内容画进贴图，实体只按位姿缩放。`doubleSided` 由几何层保证
     * （正反绕序各一份），所以背面看也是实体。
     */
    fun unitQuad(): MeshModel = MeshModel(
        positions = listOf(
            Vector3(-0.5f, 0.5f, 0f),
            Vector3(0.5f, 0.5f, 0f),
            Vector3(0.5f, -0.5f, 0f),
            Vector3(-0.5f, -0.5f, 0f),
        ),
        triangleIndices = listOf(0, 1, 2, 0, 2, 3, 0, 2, 1, 0, 3, 2),
        normals = List(4) { Vector3.FORWARD },
        colors = List(4) { Color4.WHITE },
        uv0 = listOf(
            Vector2(0f, 1f),
            Vector2(1f, 1f),
            Vector2(1f, 0f),
            Vector2(0f, 0f),
        ),
    )

    /**
     * UV 球（微波背景壳 / 天体球）。半径 1，之后用实体缩放决定实际半径。
     *
     * 为什么不做成"半径写进顶点"：壳在展开动画里半径是连续变化的，
     * 每帧重建网格会卡死；单位球 + 缩放是唯一能逐帧变化的做法。
     *
     * @param color 顶点色（贴图模式下通常留白，色相由贴图给）
     */
    fun unitSphere(color: Color4 = Color4.WHITE): MeshModel {
        val positions = ArrayList<Vector3>((SPHERE_RINGS + 1) * (SPHERE_SEGMENTS + 1))
        val normals = ArrayList<Vector3>(SPHERE_SEGMENTS + 1)
        val colors = ArrayList<Color4>(SPHERE_SEGMENTS + 1)
        val uvs = ArrayList<Vector2>(SPHERE_SEGMENTS + 1)
        for (ring in 0..SPHERE_RINGS) {
            val v = ring.toFloat() / SPHERE_RINGS
            val latitude = Math.PI * v - Math.PI / 2.0
            val cosLatitude = cos(latitude)
            for (segment in 0..SPHERE_SEGMENTS) {
                val u = segment.toFloat() / SPHERE_SEGMENTS
                val longitude = 2.0 * Math.PI * u
                val normal = Vector3(
                    (cosLatitude * cos(longitude)).toFloat(),
                    sin(latitude).toFloat(),
                    (cosLatitude * sin(longitude)).toFloat(),
                )
                positions += normal
                normals += normal
                colors += color
                uvs += Vector2(u, 1f - v)
            }
        }
        val indices = ArrayList<Int>(SPHERE_RINGS * SPHERE_SEGMENTS * 6)
        val stride = SPHERE_SEGMENTS + 1
        for (ring in 0 until SPHERE_RINGS) {
            for (segment in 0 until SPHERE_SEGMENTS) {
                val a = ring * stride + segment
                val b = a + 1
                val c = a + stride
                val d = c + 1
                indices += a
                indices += c
                indices += b
                indices += b
                indices += c
                indices += d
            }
        }
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
            uv0 = uvs,
        )
    }

    // ---------------------------------------------------------------- 内容层

    /**
     * 光点云：每个光点一个正对玩家的四边形。
     *
     * @param dots 场景里的光点（立方体本地坐标）
     * @param viewerM 玩家眼睛位置（立方体本地坐标）
     * @param brightness 额外亮度系数（展开过渡里可以整体提亮）
     */
    fun dotCloud(dots: List<ImmersiveSceneDot>, viewerM: Vec3, brightness: Float = 1f): MeshModel? {
        if (dots.isEmpty()) return null
        val positions = ArrayList<Vector3>(dots.size * 4)
        val normals = ArrayList<Vector3>(dots.size * 4)
        val colors = ArrayList<Color4>(dots.size * 4)
        val uvs = ArrayList<Vector2>(dots.size * 4)
        val indices = ArrayList<Int>(dots.size * 6)
        for (dot in dots) {
            val center = dot.positionM
            val towardEye = (viewerM - center)
            val normal = if (towardEye.length() < 1e-5f) Vec3(0f, 0f, 1f) else towardEye.normalized()
            val right = flatRight(normal)
            val up = Vec3.cross(normal, right).let { if (it.length() < 1e-5f) Vec3.UP else it.normalized() }
            val radius = (dot.radiusM.toFloat() * DOT_GLOW_SCALE).coerceAtLeast(DOT_MIN_RADIUS_M)
            val rightOffset = right * radius
            val upOffset = up * radius
            val base = positions.size
            positions += (center - rightOffset + upOffset).toVector3()
            positions += (center + rightOffset + upOffset).toVector3()
            positions += (center + rightOffset - upOffset).toVector3()
            positions += (center - rightOffset - upOffset).toVector3()
            repeat(4) { normals += normal.toVector3() }
            val color = dot.color.toColor4(alpha = 0.95f * brightness)
            repeat(4) { colors += color }
            uvs += Vector2(0f, 1f)
            uvs += Vector2(1f, 1f)
            uvs += Vector2(1f, 0f)
            uvs += Vector2(0f, 0f)
            indices += base
            indices += base + 1
            indices += base + 2
            indices += base
            indices += base + 2
            indices += base + 3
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
     * 体积雾：一圈大的软边四边形，按到中心的距离从内色渐变到外色。
     *
     * @param palette 当前层雾配色
     * @param cubeEdgeM 立方体边长（米）
     * @param viewerM 玩家眼睛位置（立方体本地坐标）：每个雾团正对玩家
     * @param centerM 雾的几何中心（通常是星图容器中心）
     */
    fun fogCloud(
        palette: ImmersiveFogPalette,
        cubeEdgeM: Double,
        viewerM: Vec3,
        centerM: Vec3 = Vec3.ZERO,
    ): MeshModel? {
        if (palette.density <= 0f) return null
        val half = (cubeEdgeM * 0.5).toFloat()
        val quadHalf = half * FOG_QUAD_SCALE
        val positions = ArrayList<Vector3>(FOG_QUAD_COUNT * 4)
        val normals = ArrayList<Vector3>(FOG_QUAD_COUNT * 4)
        val colors = ArrayList<Color4>(FOG_QUAD_COUNT * 4)
        val uvs = ArrayList<Vector2>(FOG_QUAD_COUNT * 4)
        val indices = ArrayList<Int>(FOG_QUAD_COUNT * 6)
        for (index in 0 until FOG_QUAD_COUNT) {
            // 球面斐波那契分布：不用随机数，同一层每次重建位置一致（不会"雾在跳"）
            val fraction = (index + 0.5f) / FOG_QUAD_COUNT
            val y = 1f - 2f * fraction
            val ringRadius = sqrt((1f - y * y).coerceAtLeast(0f))
            val angle = index * GOLDEN_ANGLE_RAD
            val offset = Vec3(
                (ringRadius * cos(angle) * half * 0.42f).toFloat(),
                (y * half * 0.42f),
                (ringRadius * sin(angle) * half * 0.42f).toFloat(),
            )
            val center = centerM + offset
            val towardEye = viewerM - center
            val normal = if (towardEye.length() < 1e-5f) Vec3(0f, 0f, 1f) else towardEye.normalized()
            val right = flatRight(normal)
            val up = Vec3.cross(normal, right).let { if (it.length() < 1e-5f) Vec3.UP else it.normalized() }
            val rightOffset = right * quadHalf
            val upOffset = up * quadHalf
            val base = positions.size
            positions += (center - rightOffset + upOffset).toVector3()
            positions += (center + rightOffset + upOffset).toVector3()
            positions += (center + rightOffset - upOffset).toVector3()
            positions += (center - rightOffset - upOffset).toVector3()
            repeat(4) { normals += normal.toVector3() }
            // 离中心越远越淡：靠外的那圈雾团用 outer 色，且更透明
            val radial = (offset.length() / (half * 0.42f)).coerceIn(0f, 1f)
            val tint = palette.inner.lerp(palette.outer, radial)
            val alpha = (palette.density * (1f - 0.55f * radial)).coerceIn(0f, 1f)
            val color = tint.toColor4(alpha)
            repeat(4) { colors += color }
            uvs += Vector2(0f, 1f)
            uvs += Vector2(1f, 1f)
            uvs += Vector2(1f, 0f)
            uvs += Vector2(0f, 0f)
            indices += base
            indices += base + 1
            indices += base + 2
            indices += base
            indices += base + 2
            indices += base + 3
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
     * 航线三维站点与虚线（立方体里的导航表示，需求第 7 条）。
     *
     * @param scene 当前场景（读 `routeNodes3D` 与飞船标志）
     * @param viewerM 玩家眼睛位置
     */
    fun routeCloud(scene: ImmersiveChartScene, viewerM: Vec3): MeshModel? {
        val nodes = scene.routeNodes3D
        if (nodes.isEmpty()) return null
        val positions = ArrayList<Vector3>(nodes.size * 32)
        val normals = ArrayList<Vector3>(nodes.size * 32)
        val colors = ArrayList<Color4>(nodes.size * 32)
        val uvs = ArrayList<Vector2>(nodes.size * 32)
        val indices = ArrayList<Int>(nodes.size * 48)
        for (node in nodes) {
            val color = when (node.state) {
                ImmersiveRouteStopState.VISITED -> Color4(0.55f, 0.58f, 0.62f, 0.85f)
                ImmersiveRouteStopState.CURRENT -> if (node.transitTarget) TRANSIT_RED else SHIP_GREEN
                ImmersiveRouteStopState.NEXT -> if (node.transitTarget) TRANSIT_RED else NEXT_GREEN
                ImmersiveRouteStopState.PENDING -> NEXT_GREEN
            }
            val center = node.positionM
            val towardEye = viewerM - center
            val normal = if (towardEye.length() < 1e-5f) Vec3(0f, 0f, 1f) else towardEye.normalized()
            val right = flatRight(normal)
            val up = Vec3.cross(normal, right).let { if (it.length() < 1e-5f) Vec3.UP else it.normalized() }
            val radius = if (node.state == ImmersiveRouteStopState.NEXT) {
                ROUTE_NEXT_RADIUS_M
            } else {
                ROUTE_DOT_RADIUS_M
            }
            appendBillboardQuad(
                positions, normals, colors, uvs, indices,
                center, right, up, radius, normal, color,
            )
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
     * 体积雾：**单位**雾团（半径 1、中心原点），实体层用缩放 / 平移决定实际大小与位置。
     *
     * 形态来自 [ImmersiveSceneFog.shape]（需求星图第 1–6 条）：
     * 球壳内部的球状雾、铺满空间的立方雾、星系 / 黄道面的扁盘雾、宇宙网的纤维雾。
     *
     * @param fog 场景里的雾（中心 / 半径只用于算"玩家在哪个方向"）
     * @param viewerM 玩家眼睛位置（立方体本地坐标）
     */
    fun fogVolume(fog: ImmersiveSceneFog, viewerM: Vec3): MeshModel? {
        if (fog.palette.density <= 0f || fog.opacity <= 0.001f) return null
        val toViewer = viewerM - fog.centerM
        val viewerDirection =
            if (toViewer.length() < 1e-5f) Vec3(0f, 0f, 1f) else toViewer.normalized()
        val random = CloudRandom(fog.seed)
        val fitInsideScale = if (fog.fitInside) FOG_FIT_INSIDE_SCALE else 1f
        val count = when (fog.shape) {
            ImmersiveFogShape.SPHERE -> 32
            ImmersiveFogShape.DISK -> 44
            ImmersiveFogShape.FILAMENT -> 56
            ImmersiveFogShape.CUBE -> 56
        }
        val positions = ArrayList<Vector3>(count * 4)
        val normals = ArrayList<Vector3>(count * 4)
        val colors = ArrayList<Color4>(count * 4)
        val uvs = ArrayList<Vector2>(count * 4)
        val indices = ArrayList<Int>(count * 6)
        for (index in 0 until count) {
            val sample = when (fog.shape) {
                ImmersiveFogShape.SPHERE -> {
                    val direction = fibonacciDirection(index, count)
                    val radial = (0.12f + 0.33f * random.nextFloat())
                    FogSample(direction * radial, 0.34f, radial / 0.45f)
                }
                ImmersiveFogShape.CUBE -> {
                    val direction = fibonacciDirection(index, count)
                    val radial = 0.45f + 0.48f * random.nextFloat()
                    val point = Vec3(direction.x * radial, direction.y * radial * 0.88f, direction.z * radial)
                    FogSample(point, 0.40f, radial)
                }
                ImmersiveFogShape.DISK -> {
                    val radial = sqrt(random.nextFloat()) * 0.92f
                    val angle = random.nextFloat() * TWO_PI
                    val thickness = (random.nextFloat() - 0.5f) * fog.flatten * 0.9f
                    val basis = diskBasis(fog.axis)
                    val point = basis.right * (radial * cos(angle).toFloat()) +
                        basis.up * (radial * sin(angle).toFloat()) +
                        fog.axis * thickness
                    FogSample(point, 0.27f, radial)
                }
                ImmersiveFogShape.FILAMENT -> {
                    // 6 条纤维：每条 1 个采样点，沿"随机游走"方向从中心往外摆
                    val thread = index % FILAMENT_COUNT
                    val step = index / FILAMENT_COUNT
                    val threadSeed = CloudRandom(fog.seed + thread * 104729L)
                    val direction = threadSeed.onSphere()
                    val radial = 0.10f + 0.12f * step.coerceAtMost(7)
                    val drift = Vec3(
                        (threadSeed.nextFloat() - 0.5f) * 0.18f,
                        (threadSeed.nextFloat() - 0.5f) * 0.18f,
                        (threadSeed.nextFloat() - 0.5f) * 0.18f,
                    )
                    FogSample(direction * radial + drift, 0.30f, radial)
                }
            }
            val normal = sampleNormal(sample.center, viewerDirection)
            appendBillboardQuad(
                positions, normals, colors, uvs, indices,
                center = sample.center * fitInsideScale,
                right = flatRight(normal),
                up = Vec3.cross(normal, flatRight(normal)).let {
                    if (it.length() < 1e-5f) Vec3.UP else it.normalized()
                },
                radius = sample.halfSize * fitInsideScale,
                normal = normal,
                color = fogColorAt(fog, sample.radial),
            )
        }
        if (indices.isEmpty()) return null
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
            uv0 = uvs,
        )
    }

    /**
     * 选中光圈里的**预览光点 + 轨道环**（需求星图第 3–6 条）。
     *
     * @param preview 预览模型（归一化坐标）
     * @param centerM 光圈中心（米）
     * @param radiusM 光圈半径（米）
     * @param viewerM 玩家眼睛位置
     * @param opacity 整体透明度
     */
    fun previewCloud(
        preview: ImmersivePreview,
        centerM: Vec3,
        radiusM: Double,
        viewerM: Vec3,
        opacity: Float,
    ): MeshModel? {
        if (preview.points.isEmpty() && preview.orbits.isEmpty()) return null
        val alpha = opacity.coerceIn(0f, 1f)
        val positions = ArrayList<Vector3>(preview.points.size * 4 + preview.orbits.size * 256)
        val normals = ArrayList<Vector3>(preview.points.size * 4 + preview.orbits.size * 256)
        val colors = ArrayList<Color4>(preview.points.size * 4 + preview.orbits.size * 256)
        val uvs = ArrayList<Vector2>(preview.points.size * 4 + preview.orbits.size * 256)
        val indices = ArrayList<Int>(preview.points.size * 6 + preview.orbits.size * 384)
        val frame = ImmersiveGeometry.billboardFacing(centerM, viewerM)
        // 轨道环先画（在点下面，读起来是"轨道托着天体"）
        for (orbit in preview.orbits) {
            val ringRadius = (orbit.radius * radiusM).toFloat()
            if (ringRadius <= 1e-4f) continue
            val halfWidth = (orbit.thickness * radiusM).toFloat().coerceAtLeast(0.0008f)
            appendRing(
                positions, normals, colors, uvs, indices,
                centerM, frame, (ringRadius - halfWidth).coerceAtLeast(0.0002f), ringRadius,
                orbit.color.toColor4(alpha = 0.85f * alpha),
            )
        }
        for (point in preview.points) {
            val world = centerM + Vec3(point.x, point.y, point.z) * radiusM.toFloat()
            val normal = sampleNormal(world - centerM, (viewerM - centerM).normalized())
            val dotRadius = (point.radius * radiusM).toFloat().coerceAtLeast(0.0016f) * DOT_GLOW_SCALE
            appendBillboardQuad(
                positions, normals, colors, uvs, indices,
                center = world,
                right = flatRight(normal),
                up = Vec3.cross(normal, flatRight(normal)).let {
                    if (it.length() < 1e-5f) Vec3.UP else it.normalized()
                },
                radius = dotRadius,
                normal = normal,
                color = point.color.toColor4(alpha = 0.95f * alpha),
            )
        }
        if (indices.isEmpty()) return null
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
            uv0 = uvs,
        )
    }

    /**
     * 选中光圈里的**星系贴片**（星系团内部用）。
     *
     * @param preview 预览模型
     * @param centerM 光圈中心（米）
     * @param radiusM 光圈半径（米）
     * @param viewerM 玩家眼睛位置
     * @param opacity 整体透明度
     */
    fun previewSprites(
        preview: ImmersivePreview,
        centerM: Vec3,
        radiusM: Double,
        viewerM: Vec3,
        opacity: Float,
    ): MeshModel? {
        if (preview.sprites.isEmpty()) return null
        val alpha = opacity.coerceIn(0f, 1f)
        val positions = ArrayList<Vector3>(preview.sprites.size * 4)
        val normals = ArrayList<Vector3>(preview.sprites.size * 4)
        val colors = ArrayList<Color4>(preview.sprites.size * 4)
        val uvs = ArrayList<Vector2>(preview.sprites.size * 4)
        val indices = ArrayList<Int>(preview.sprites.size * 6)
        val frame = ImmersiveGeometry.billboardFacing(centerM, viewerM)
        for (sprite in preview.sprites) {
            val world = centerM + Vec3(sprite.x, sprite.y, sprite.z) * radiusM.toFloat()
            val half = (sprite.size * radiusM).toFloat().coerceAtLeast(0.0015f)
            val cosSpin = cos(sprite.spinRad)
            val sinSpin = sin(sprite.spinRad)
            val right = frame.right * cosSpin + frame.up * sinSpin
            val up = frame.up * cosSpin - frame.right * sinSpin
            appendBillboardQuad(
                positions, normals, colors, uvs, indices,
                center = world,
                right = right,
                up = up,
                radius = half,
                normal = frame.normal,
                color = sprite.color.toColor4(alpha = 0.90f * alpha),
            )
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
     * 星系团层直接铺在内容里的**星系二维贴片**（需求星图第 4 条）。
     *
     * 与 [previewSprites] 的区别：那个在选中光圈里、坐标是归一化的；这个直接给
     * 内容坐标（× 米），渲染层把它挂在内容根下，随星图一起平移。
     *
     * @param sprites 场景贴片（内容坐标）
     * @param viewerM 玩家眼睛位置（**内容坐标**，已减去平移）
     */
    fun sceneSprites(sprites: List<ImmersiveSceneSprite>, viewerM: Vec3): MeshModel? {
        if (sprites.isEmpty()) return null
        val positions = ArrayList<Vector3>(sprites.size * 4)
        val normals = ArrayList<Vector3>(sprites.size * 4)
        val colors = ArrayList<Color4>(sprites.size * 4)
        val uvs = ArrayList<Vector2>(sprites.size * 4)
        val indices = ArrayList<Int>(sprites.size * 6)
        for (sprite in sprites) {
            val towardEye = viewerM - sprite.positionM
            val normal = if (towardEye.length() < 1e-5f) Vec3(0f, 0f, 1f) else towardEye.normalized()
            val cosSpin = cos(sprite.spinRad)
            val sinSpin = sin(sprite.spinRad)
            val baseRight = flatRight(normal)
            val baseUp = Vec3.cross(normal, baseRight).let {
                if (it.length() < 1e-5f) Vec3.UP else it.normalized()
            }
            val right = baseRight * cosSpin + baseUp * sinSpin
            val up = baseUp * cosSpin - baseRight * sinSpin
            appendBillboardQuad(
                positions, normals, colors, uvs, indices,
                center = sprite.positionM,
                right = right,
                up = up,
                radius = sprite.sizeM,
                normal = normal,
                color = sprite.color.toColor4(alpha = 0.92f),
            )
        }
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
            uv0 = uvs,
        )
    }

    /** 追加一圈圆环（两层三角形，正反绕序由 [appendBillboardQuad] 的四边形拼出来）。 */
    private fun appendRing(
        positions: MutableList<Vector3>,
        normals: MutableList<Vector3>,
        colors: MutableList<Color4>,
        uvs: MutableList<Vector2>,
        indices: MutableList<Int>,
        centerM: Vec3,
        frame: ImmersiveBillboardFrame,
        innerRadiusM: Float,
        outerRadiusM: Float,
        color: Color4,
    ) {
        val segments = RING_SEGMENTS
        for (index in 0 until segments) {
            val angle0 = 2.0 * Math.PI * index / segments
            val angle1 = 2.0 * Math.PI * (index + 1) / segments
            val inner0 = ringPoint(centerM, frame, innerRadiusM, angle0)
            val inner1 = ringPoint(centerM, frame, innerRadiusM, angle1)
            val outer0 = ringPoint(centerM, frame, outerRadiusM, angle0)
            val outer1 = ringPoint(centerM, frame, outerRadiusM, angle1)
            val base = positions.size
            positions += outer0.toVector3()
            positions += outer1.toVector3()
            positions += inner1.toVector3()
            positions += inner0.toVector3()
            repeat(4) { normals += frame.normal.toVector3() }
            repeat(4) { colors += color }
            uvs += Vector2(0f, 1f)
            uvs += Vector2(1f, 1f)
            uvs += Vector2(1f, 0f)
            uvs += Vector2(0f, 0f)
            indices += base
            indices += base + 1
            indices += base + 2
            indices += base
            indices += base + 2
            indices += base + 3
        }
    }

    /** 环上一点（环平面内）。 */
    private fun ringPoint(
        centerM: Vec3,
        frame: ImmersiveBillboardFrame,
        radiusM: Float,
        angleRad: Double,
    ): Vec3 = centerM +
        frame.right * (radiusM * cos(angleRad).toFloat()) +
        frame.up * (radiusM * sin(angleRad).toFloat())

    /** 雾团的采样点（单位坐标）。 */
    private data class FogSample(val center: Vec3, val halfSize: Float, val radial: Float)

    /** 雾色：内色 → 外色，alpha 随径向衰减。 */
    private fun fogColorAt(fog: ImmersiveSceneFog, radial: Float): Color4 {
        val clamped = radial.coerceIn(0f, 1f)
        val tint = fog.palette.inner.lerp(fog.palette.outer, clamped)
        val alpha = (fog.palette.density * (1f - 0.5f * clamped) * fog.opacity)
            .coerceIn(0f, 0.82f)
        return tint.toColor4(alpha)
    }

    /** 斐波那契球面方向（第 index / count 个）。 */
    private fun fibonacciDirection(index: Int, count: Int): Vec3 {
        val fraction = (index + 0.5f) / count
        val y = 1f - 2f * fraction
        val ringRadius = sqrt((1f - y * y).coerceAtLeast(0f))
        val angle = index * GOLDEN_ANGLE_RAD
        return Vec3(ringRadius * cos(angle).toFloat(), y, ringRadius * sin(angle).toFloat())
    }

    /** 圆盘的两个面内基向量（与盘法线正交）。 */
    private data class DiskBasis(val right: Vec3, val up: Vec3)

    private fun diskBasis(axis: Vec3): DiskBasis {
        val safeAxis = if (axis.length() < 1e-5f) Vec3.UP else axis.normalized()
        val reference = if (abs(safeAxis.y) < 0.9f) Vec3.UP else Vec3(1f, 0f, 0f)
        val right = Vec3.cross(reference, safeAxis).normalized()
        val up = Vec3.cross(safeAxis, right).normalized()
        return DiskBasis(right, up)
    }

    /** 雾片的朝向：尽量正对玩家；与视线方向退化时退回 +Z。 */
    private fun sampleNormal(_center: Vec3, viewerDirection: Vec3): Vec3 =
        if (viewerDirection.length() < 1e-5f) Vec3(0f, 0f, 1f) else viewerDirection.normalized()

    /** 纤维数量（宇宙网）。 */
    private const val FILAMENT_COUNT: Int = 7

    /** 2π。 */
    private const val TWO_PI: Float = 6.2831855f

    /** 确定性随机（雾的摆位）：同一层每次重建位置一致。 */
    private class CloudRandom(seed: Long) {

        private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

        private fun next(): Long {
            var x = state
            x = x xor (x ushr 12)
            x = x xor (x shl 25)
            x = x xor (x ushr 27)
            state = x
            return x * 2685821657736338717L
        }

        fun nextFloat(): Float = ((next() ushr 40).toInt() and 0xFFFFFF) / 16777216f

        fun onSphere(): Vec3 {
            val z = nextFloat() * 2f - 1f
            val angle = nextFloat() * TWO_PI
            val radial = sqrt((1f - z * z).coerceAtLeast(0f))
            return Vec3(radial * cos(angle).toFloat(), z, radial * sin(angle).toFloat())
        }
    }

    // ---------------------------------------------------------------- 工具

    /** 纯几何 → `MeshModel`（无 UV、顶点色统一）。空几何返回 `null`。 */
    private fun upload(
        data: ImmersiveMeshGeometry.ImmersiveMeshData,
        color: Color4,
        uvSphere: Boolean,
    ): MeshModel? {
        if (data.isEmpty()) return null
        val vertexCount = data.vertexCount
        val positions = ArrayList<Vector3>(vertexCount)
        for (index in 0 until vertexCount) {
            val base = index * 3
            positions += Vector3(
                data.positionsM[base],
                data.positionsM[base + 1],
                data.positionsM[base + 2],
            )
        }
        val indices = ArrayList<Int>(data.indices.size)
        for (index in data.indices) indices += index
        val normals = if (uvSphere) {
            positions.map { it.normalize() }
        } else {
            List(vertexCount) { Vector3.FORWARD }
        }
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = List(vertexCount) { color },
            uv0 = List(vertexCount) { Vector2(0.5f, 0.5f) },
        )
    }

    /** 追加一个正对玩家的四边形（航线站点用）。 */
    private fun appendBillboardQuad(
        positions: MutableList<Vector3>,
        normals: MutableList<Vector3>,
        colors: MutableList<Color4>,
        uvs: MutableList<Vector2>,
        indices: MutableList<Int>,
        center: Vec3,
        right: Vec3,
        up: Vec3,
        radius: Float,
        normal: Vec3,
        color: Color4,
    ) {
        val rightOffset = right * radius
        val upOffset = up * radius
        val base = positions.size
        positions += (center - rightOffset + upOffset).toVector3()
        positions += (center + rightOffset + upOffset).toVector3()
        positions += (center + rightOffset - upOffset).toVector3()
        positions += (center - rightOffset - upOffset).toVector3()
        repeat(4) { normals += normal.toVector3() }
        repeat(4) { colors += color }
        uvs += Vector2(0f, 1f)
        uvs += Vector2(1f, 1f)
        uvs += Vector2(1f, 0f)
        uvs += Vector2(0f, 0f)
        indices += base
        indices += base + 1
        indices += base + 2
        indices += base
        indices += base + 2
        indices += base + 3
    }

    /** 与法线垂直的"右"方向：法线接近竖直时退回 +X，避免叉积退化。 */
    private fun flatRight(normal: Vec3): Vec3 {
        val right = Vec3.cross(Vec3.UP, normal)
        return if (right.length() < 1e-5f || abs(normal.y) > 0.999f) Vec3(1f, 0f, 0f) else right.normalized()
    }

    /** 边界圈与菜单共用的"单位朝向"：法线 +Z、右 +X、上 +Y。 */
    private val UNIT_FRAME = ImmersiveBillboardFrame(
        normal = Vec3(0f, 0f, 1f),
        right = Vec3(1f, 0f, 0f),
        up = Vec3(0f, 1f, 0f),
    )

    /** 黄金角（弧度）：斐波那契球面分布用。 */
    private const val GOLDEN_ANGLE_RAD: Float = 2.3999632f

    /** 航点 / 已飞站点的光点半径（米）。 */
    private const val ROUTE_DOT_RADIUS_M: Float = 0.008f

    /** 下一站圆圈半径（米）。 */
    private const val ROUTE_NEXT_RADIUS_M: Float = 0.014f

    /** 跃迁段红色。 */
    private val TRANSIT_RED = Color4(1f, 0.24f, 0.22f, 1f)

    /** 下一站绿色。 */
    private val NEXT_GREEN = Color4(0.22f, 1f, 0.48f, 1f)

    /** 飞船标志 / 当前站绿色。 */
    private val SHIP_GREEN = Color4(0.30f, 1f, 0.62f, 1f)

    /**
     * 光点云的稳定包围盒（只影响视锥剔除）。
     *
     * 盒子必须**不随帧变化**：实测包围盒逐帧微动会让 `replaceWithMeshModel` 慢 4–7 倍
     * （BUG-0065 §16）。这里按立方体对角线给一个固定盒子。
     */
    fun sceneBoundingBox(cubeEdgeM: Double): BoundingBox {
        val half = (cubeEdgeM * 0.5).toFloat() * 1.1f
        return BoundingBox(Vector3.ZERO, Vector3(half, half, half))
    }
}

/** 顶点色 ↔ 平台 Color4（顶点色 / 材质底色共用一套量纲）。 */
internal fun ImmersiveFogColor.toColor4(alpha: Float = 1f): Color4 =
    Color4(red.coerceIn(0f, 1f), green.coerceIn(0f, 1f), blue.coerceIn(0f, 1f), alpha.coerceIn(0f, 1f))

/** 本项目向量 → 平台向量（适配层唯一该做坐标搬运的地方）。 */
internal fun Vec3.toVector3(): Vector3 = Vector3(x, y, z)
