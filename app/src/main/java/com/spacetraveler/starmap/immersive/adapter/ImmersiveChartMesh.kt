package com.spacetraveler.starmap.immersive.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ImmersiveBillboardFrame
import com.spacetraveler.starmap.immersive.ImmersiveChartScene
import com.spacetraveler.starmap.immersive.ImmersiveCellCut
import com.spacetraveler.starmap.immersive.ImmersiveDisk
import com.spacetraveler.starmap.immersive.ImmersiveTier
import com.spacetraveler.starmap.immersive.ImmersiveGlow
import com.spacetraveler.starmap.immersive.ImmersiveFogColor
import com.spacetraveler.starmap.immersive.ImmersiveFieldView
import com.spacetraveler.starmap.immersive.ImmersiveParticle
import com.spacetraveler.starmap.immersive.ImmersiveGeometry
import com.spacetraveler.starmap.immersive.ImmersiveMeshGeometry
import com.spacetraveler.starmap.immersive.ImmersivePreview
import com.spacetraveler.starmap.immersive.ImmersiveRouteStopState
import com.spacetraveler.starmap.immersive.ImmersiveSceneDot
import com.spacetraveler.starmap.immersive.ImmersiveSceneSprite
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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
 * | 光点云（≤ 160 个目标 + 384 颗微光） | 2176 | 换层、锁定格变化或视差达到阈值时 |
 * | 雾团（≤ 56 × 4） | 224 | 同上 |
 * | 公告板片（菜单 / HUD） | 12 | 建成**单位片**，之后只改变换 |
 *
 * 只有光点云与雾团会随层变化重建；环与片都是单位图元 + 每帧变换。
 */
object ImmersiveChartMesh {

    /** 选中结构预览的光晕尺度，主星场使用独立的亮度分布。 */
    private const val DOT_GLOW_SCALE: Float = 1.75f

    /** 边界圈段数：21 cm 半径上每段弧长 ≈ 1.8 cm，近看仍是圆的。 */
    const val RING_SEGMENTS: Int = 72

    /** 球体经线段数（壳与天体球共用）。 */
    private const val SPHERE_SEGMENTS: Int = 48

    /** 球体纬圈数。 */
    private const val SPHERE_RINGS: Int = 24

    /** 单位环的内外半径比：0.988 对应 21 cm 边界上约 2.5 mm 的圈线宽度。 */
    const val RING_INNER_RATIO: Float = 0.988f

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
    fun unitQuad(color: Color4 = Color4.WHITE): MeshModel = MeshModel(
        positions = listOf(
            Vector3(-0.5f, 0.5f, 0f),
            Vector3(0.5f, 0.5f, 0f),
            Vector3(0.5f, -0.5f, 0f),
            Vector3(-0.5f, -0.5f, 0f),
        ),
        triangleIndices = listOf(0, 1, 2, 0, 2, 3, 0, 2, 1, 0, 3, 2),
        normals = List(4) { Vector3.FORWARD },
        colors = List(4) { color },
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
    fun unitSphere(color: Color4 = Color4.WHITE, interior: Boolean = false, body: Boolean = false): MeshModel {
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
                colors += if (interior) {
                    val t = ((normal.y + 1f) * 0.5f)
                    Color4(0.002f + t * 0.005f, 0.003f + t * 0.008f, 0.012f + t * 0.024f, 1f)
                } else color
                uvs += Vector2(u, if (body) v else 1f - v)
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

    /** 星系本体按真实倾角摆放，旋臂跨过立方体边缘时只裁盘面，不缩短整条臂。 */
    internal fun disk(disk: ImmersiveDisk, view: ImmersiveFieldView): MeshModel? {
        val polygon = disk.polygon(view)
        if (polygon.size < 3) return null
        return MeshModel(
            positions = polygon.map { it.toVector3() },
            triangleIndices = (1 until polygon.lastIndex).flatMap { listOf(0, it, it + 1) },
            normals = List(polygon.size) { disk.axis.toVector3() },
            colors = List(polygon.size) { Color4.WHITE },
            uv0 = polygon.map { Vector2(0.5f + 0.5f * Vec3.dot(it, disk.u), 0.5f - 0.5f * Vec3.dot(it, disk.v)) },
        )
    }

    /** 一个批次同时容纳可拾取目标与低亮度微光，星等变化只影响显示。 */
    internal fun dotCloud(
        dots: List<ImmersiveSceneDot>,
        stars: List<ImmersiveParticle>,
        view: ImmersiveFieldView,
    ): MeshModel? {
        val batch = QuadBatch(dots.size + stars.size, view)
        for (star in stars) {
            val size = star.radius * view.half.coerceIn(0.60f, 1.20f) / view.scale
            batch.add(star.center * view.half, size, star.color, star.opacity)
        }
        for (dot in dots) {
            if (dot.structure.tier == ImmersiveTier.CELESTIAL_BODY) {
                // 轨道球由不透明网格负责。仅在恒星球外添加日冕。
                if (dot.structure.body?.star == true) {
                    batch.add(dot.positionM, dot.radiusM.toFloat() * 7f, dot.structure.body.color, 1f)
                }
                continue
            }
            // 远处维持最小视角，避免亮核小于一次纹理采样。靠近时仍保持细小。
            val distance = (dot.positionM - view.localEye).length() * view.scale
            val size = maxOf(ImmersiveGlow.halfWidthM(dot.structure.id), minOf(0.035f, distance * 0.017f))
            batch.add(dot.positionM, size / view.scale, dot.color.lerp(WHITE_CORE, 0.48f), 1f)
        }
        return batch.model()
    }

    /** 淡入淡出由材质统一处理，顶点只烘局部光密度。 */
    internal fun fogVolume(clouds: List<ImmersiveParticle>, view: ImmersiveFieldView): MeshModel? {
        val batch = QuadBatch(clouds.size, view)
        for (p in clouds) batch.add(p.center, p.radius, p.color, p.opacity, p.spin)
        return batch.model()
    }

    internal fun sceneSprites(sprites: List<ImmersiveSceneSprite>, view: ImmersiveFieldView): MeshModel? {
        val batch = QuadBatch(sprites.size, view)
        for (p in sprites) batch.add(p.positionM, p.sizeM / view.scale, p.color, 0.86f, p.spinRad)
        return batch.model()
    }

    /** 按每片自己的中心朝眼睛，面内转动只改变纹理方向。先裁掉不可见片再分配顶点。 */
    private class QuadBatch(count: Int, private val view: ImmersiveFieldView) {
        private val positions = ArrayList<Vector3>(count * 4)
        private val normals = ArrayList<Vector3>(count * 4)
        private val colors = ArrayList<Color4>(count * 4)
        private val uvs = ArrayList<Vector2>(count * 4)
        private val indices = ArrayList<Int>(count * 6)

        fun add(center: Vec3, size: Float, tint: ImmersiveFogColor, opacity: Float, spin: Float = 0f) {
            val radius = view.radius(center, size)
            if (radius * view.scale < 0.0008f) return
            val frame = ImmersiveGeometry.billboardFacing(center, view.localEye)
            val right = if (spin == 0f) frame.right else frame.right * cos(spin) + frame.up * sin(spin)
            val up = if (spin == 0f) frame.up else frame.up * cos(spin) - frame.right * sin(spin)
            val gain = (opacity * radius / size).coerceIn(0f, 1f)
            val color = Color4(tint.red * gain, tint.green * gain, tint.blue * gain, 1f)
            val cut = view.cut
            if (cut == null || !ImmersiveCellCut.nearby(cut, center, radius)) {
                appendBillboardQuad(
                    positions, normals, colors, uvs, indices, center, right, up, radius, frame.normal, color,
                )
                return
            }
            val normal = frame.normal.toVector3()
            for (polygon in ImmersiveCellCut.outside(cut, center, right * radius, up * radius)) {
                val base = positions.size
                for (vertex in polygon) {
                    positions += vertex.p.toVector3()
                    normals += normal
                    colors += color
                    uvs += Vector2(vertex.u, vertex.v)
                }
                for (index in 1 until polygon.lastIndex) {
                    indices += base
                    indices += base + index
                    indices += base + index + 1
                }
            }
        }

        fun model(): MeshModel? = if (positions.isEmpty()) null else MeshModel(
            positions = positions, triangleIndices = indices, normals = normals, colors = colors, uv0 = uvs,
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
        val positions = ArrayList<Vector3>()
        val normals = ArrayList<Vector3>()
        val colors = ArrayList<Color4>()
        val indices = ArrayList<Int>()
        fun tri(a: Vec3, b: Vec3, c: Vec3, color: Color4) {
            for (v in listOf(a, b, c)) {
                indices += positions.size
                positions += v.toVector3()
                colors += color
                normals += Vector3.FORWARD
            }
        }
        fun mark(p: Vec3, radius: Float, color: Color4, ring: Boolean = false) {
            if (!ImmersiveGeometry.isInsideCube(p + scene.panM, scene.clipCubeEdgeM)) return
            val frame = ImmersiveGeometry.billboardFacing(p, viewerM)
            fun unit(i: Int): Vec3 {
                val a = i * Math.PI / 12
                return frame.right * cos(a).toFloat() + frame.up * sin(a).toFloat()
            }
            for (i in 0 until 24) {
                val a = unit(i) * radius
                val b = unit(i + 1) * radius
                if (ring) {
                    tri(p + a, p + b, p + a * 0.72f, color)
                    tri(p + a * 0.72f, p + b, p + b * 0.72f, color)
                } else tri(p, p + a, p + b, color)
            }
        }
        fun link(from: Vec3, to: Vec3, color: Color4) {
            val (a, b) = ImmersiveGeometry.clipSegment(from + scene.panM, to + scene.panM, scene.clipCubeEdgeM) ?: return
            val delta = b - a
            if (delta.length() < 0.01f) return
            val count = (delta.length() / 0.024f).toInt().coerceIn(1, 120)
            val side = Vec3.cross(delta, viewerM - from).normalized() * 0.0012f
            for (i in 0 until count) {
                val p = a - scene.panM + delta * (i.toFloat() / count)
                val q = p + delta * (0.56f / count)
                tri(p - side, p + side, q - side, color)
                tri(q - side, p + side, q + side, color)
            }
        }
        val ship = scene.ship?.positionM
        val moving = scene.route.nodes.any { it.transitTarget }
        if (ship != null && ImmersiveGeometry.isInsideCube(ship + scene.panM, scene.clipCubeEdgeM)) {
            val frame = ImmersiveGeometry.billboardFacing(ship, viewerM)
            val back = ship - frame.up * 0.009f
            tri(ship + frame.up * 0.017f, back - frame.right * 0.011f, back + frame.right * 0.011f,
                if (moving) TRANSIT_RED else SHIP_GREEN)
        }
        var previous = ship
        for (node in nodes) {
            val p = node.positionM
            if (node.state == ImmersiveRouteStopState.CURRENT || node.state == ImmersiveRouteStopState.VISITED) {
                mark(p, ROUTE_DOT_RADIUS_M, Color4(0.55f, 0.58f, 0.62f, 0.85f))
                continue
            }
            val color = if (node.transitTarget) TRANSIT_RED else NEXT_GREEN
            previous?.let { link(it, p, color) }
            val next = node.state == ImmersiveRouteStopState.NEXT
            mark(p, if (next) ROUTE_NEXT_RADIUS_M else ROUTE_DOT_RADIUS_M, color, next)
            previous = p
        }
        scene.waypointDraft?.let { mark(it.positionM, 0.014f, Color4(1f, 0.78f, 0.05f, 1f)) }
        if (indices.isEmpty()) return null
        return MeshModel(positions = positions, triangleIndices = indices, normals = normals, colors = colors)
    }

    /**
     * 选中光圈内的预览星芒。小球和轨道单独使用写深度的网格。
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
        if (preview.points.isEmpty() || preview.system != null) return null
        val alpha = opacity.coerceIn(0f, 1f)
        val positions = ArrayList<Vector3>(preview.points.size * 4)
        val normals = ArrayList<Vector3>(preview.points.size * 4)
        val colors = ArrayList<Color4>(preview.points.size * 4)
        val uvs = ArrayList<Vector2>(preview.points.size * 4)
        val indices = ArrayList<Int>(preview.points.size * 6)
        for (point in preview.points) {
            val world = centerM + Vec3(point.x, point.y, point.z) * radiusM.toFloat()
            val frame = ImmersiveGeometry.billboardFacing(world, viewerM)
            val dotRadius = (point.radius * radiusM).toFloat().coerceAtLeast(0.0016f) * DOT_GLOW_SCALE
            appendBillboardQuad(
                positions, normals, colors, uvs, indices,
                center = world,
                right = frame.right,
                up = frame.up,
                radius = dotRadius,
                normal = frame.normal,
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
        for (sprite in preview.sprites) {
            val world = centerM + Vec3(sprite.x, sprite.y, sprite.z) * radiusM.toFloat()
            val frame = ImmersiveGeometry.billboardFacing(world, viewerM)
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
        val n = normal.toVector3()
        repeat(4) { normals += n; colors += color }
        uvs += UV_TL
        uvs += UV_TR
        uvs += UV_BR
        uvs += UV_BL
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
    private val WHITE_CORE = ImmersiveFogColor(1f, 1f, 1f)
    private val UV_TL = Vector2(0f, 1f)
    private val UV_TR = Vector2(1f, 1f)
    private val UV_BR = Vector2(1f, 0f)
    private val UV_BL = Vector2(0f, 0f)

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
