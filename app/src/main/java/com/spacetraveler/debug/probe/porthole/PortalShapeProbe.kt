package com.spacetraveler.debug.probe.porthole

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.portal.PortalBackgroundMode
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color3
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.debug.DEBUG_PORTAL_SHAPE_PROBE
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.polygonCentroid
import com.spacetraveler.window.shape.triangulateSimplePolygon
import com.spacetraveler.universe.adapter.probePortalMaterial

/**
 * R1 探针：**`PortalComponent` 能不能挂在非凸（凹）的自定义 mesh 上**。
 *
 * ## 为什么这是硬门槛
 *
 * 一个真实舷窗 = 一个 Portal = 一次宇宙场景渲染。自定义形状的并集轮廓可能是凹的
 * （两个圆拼成的"花生形"、L 形、C 形）。如果 Portal 只支持矩形/凸网格，
 * 就只能拆成多个凸块各挂一个 Portal —— 渲染开销成倍，方案不可接受。
 * 见 [ADR-0006](../../../../../../docs/architecture/ADR-0006-porthole-custom-shape.md) §5 R1。
 *
 * ## 四块面板：两组对照
 *
 * ```
 *        左列 x=-0.34                右列 x=+0.34
 *  y=1.55  白六边形（mesh 对照）      白 L 形（mesh 对照）
 *  y=1.15  洋红六边形（Portal 对照）  洋红 L 形（待验）
 * ```
 *
 * 分两组是为了**把"mesh 建错了"和"Portal 不支持凹网格"分开**：
 *
 * - 白块形状正确、洋红块形状被铺成外接矩形 → Portal 不支持非凸网格（R1 失败）；
 * - 白块也不对 → 先修 mesh 生成，别急着下 Portal 的结论；
 * - 洋红块形状正确（L 形有缺口）→ R1 通过，渲染层可以按"一扇窗一个 Portal"设计。
 *
 * 洋红用 `SOLID_COLOR` 背景色而不是星空：星空是稀疏白点，掩膜不好判定；
 * 纯色把"形状是否由 mesh 决定"变成二值掩膜问题，脚本可以直接算凸包占比。
 *
 * 只为验证存在，**不进正式流程**：入口是 [DEBUG_PORTAL_SHAPE_PROBE]。
 */
@OptIn(ExperimentalSpatialApi::class)
fun SpatialViewContent.addPortalShapeProbes(): List<ModelEntity> {
    // Portal 世界：不放任何实体，只靠 SOLID_COLOR 背景色填满窗面
    val portalWorld =
        Entity().apply {
            setName("PortalShapeProbeWorld")
            components.set(PortalWorldComponent())
        }
    addEntity(portalWorld)

    val portalMaterial = probePortalMaterial()
    val opaqueWhite =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4.WHITE)
            setApplyToneMapping(false)
            // 双面：mesh 朝向一旦搞错，也能看见形状，不至于误判成"没建出来"
            setCullingMode(MaterialCullingMode.NONE)
        }
    if (portalMaterial == null) {
        Log.w(TAG_PORTAL_SHAPE_PROBE, "PORTAL-SHAPE-PROBE: PortalMaterial 不可用，Portal 组退化为洋红占位")
    }

    val hexagonOutline =
        RegularPolygonShape(
            sideCount = 6,
            center = Point2(0f, 0f),
            circumradiusM = PROBE_PANEL_RADIUS_M,
        ).outlinePolygon()
    val lShapeOutline = scaledLShape(PROBE_PANEL_SIDE_M)

    data class ProbePanelSpec(
        val name: String,
        val outline: List<Point2>,
        val position: Vector3,
        val usePortal: Boolean,
    )

    val specs =
        listOf(
            ProbePanelSpec(
                "PortalHexagon",
                hexagonOutline,
                Vector3(-PROBE_PANEL_GAP_M, PROBE_PORTAL_ROW_HEIGHT_M + PROBE_ROW_SPACING_M, -PROBE_DISTANCE_M),
                usePortal = true,
            ),
            ProbePanelSpec(
                "PortalLShape",
                lShapeOutline,
                Vector3(-PROBE_PANEL_GAP_M, PROBE_PORTAL_ROW_HEIGHT_M - PROBE_ROW_SPACING_M, -PROBE_DISTANCE_M),
                usePortal = true,
            ),
        )

    val panels =
        specs.mapNotNull { spec ->
            runCatching {
                val mesh = buildPanelMesh(spec.outline, "Probe_${spec.name}")
                val material: Material =
                    if (spec.usePortal) {
                        portalMaterial ?: opaqueWhite
                    } else {
                        opaqueWhite
                    }
                val panel =
                    ModelEntity(mesh = mesh, material = material).apply { setName("Probe_${spec.name}") }
                panel.components[TransformComponent::class.java]?.setPosition(spec.position)
                if (spec.usePortal) {
                    panel.components.set(createProbePortalComponent(portalWorld))
                }
                addEntity(panel)
                // 挂上之后再读一次：位置若没生效（TransformComponent 缺失时 setPosition 是空操作），
                // 这里能立刻看出来，不用靠截图猜
                val actual = panel.components[TransformComponent::class.java]?.position
                Log.i(
                    TAG_PORTAL_SHAPE_PROBE,
                    "PORTAL-SHAPE-PROBE: ${spec.name} vertices=${spec.outline.size} " +
                        "triangles=${triangulateSimplePolygon(spec.outline).size} " +
                        "want=${spec.position} actual=$actual portal=${spec.usePortal}",
                )
                panel
            }
                .onFailure { failure ->
                    Log.w(
                        TAG_PORTAL_SHAPE_PROBE,
                        "PORTAL-SHAPE-PROBE: ${spec.name} 创建失败 -> " +
                            "${failure.javaClass.simpleName}: ${failure.message}",
                    )
                }
                .getOrNull()
        }

    Log.i(
        TAG_PORTAL_SHAPE_PROBE,
        "PORTAL-SHAPE-PROBE: done panels=${panels.size} portalMaterial=${portalMaterial != null}",
    )
    return panels
}

/**
 * 建一个探针窗面组件。
 *
 * 必须是**独立实例**：同一个 `PortalComponent` 只能挂一个实体
 * （实测第二次 `components.set` 抛 "has already been attached to Entity"）。
 *
 * @param portalWorld 窗内渲染的世界
 */
@OptIn(ExperimentalSpatialApi::class)
private fun createProbePortalComponent(portalWorld: Entity): PortalComponent =
    PortalComponent(portalWorld).also { component ->
        runCatching {
            component.panelColor = Color3(PROBE_PORTAL_RED, PROBE_PORTAL_GREEN, PROBE_PORTAL_BLUE)
            component.backgroundMode = PortalBackgroundMode.SOLID_COLOR
        }.onFailure {
            Log.w(TAG_PORTAL_SHAPE_PROBE, "PORTAL-SHAPE-PROBE: 背景色设置失败 -> ${it.message}")
        }
        Log.i(
            TAG_PORTAL_SHAPE_PROBE,
            "PORTAL-SHAPE-PROBE: 窗面背景 color=${component.panelColor} mode=${component.backgroundMode}",
        )
    }

/**
 * 把单位 L 形放大到边长 [sideM]（米）并居中。
 *
 * 单位形状取 (0,0)-(1,1) 里挖掉右上角 0.4×0.4 的方块，凹口保证轮廓非凸。
 */
private fun scaledLShape(sideM: Float): List<Point2> {
    val unit = listOf(
        Point2(0f, 0f),
        Point2(1f, 0f),
        Point2(1f, 0.6f),
        Point2(0.6f, 0.6f),
        Point2(0.6f, 1f),
        Point2(0f, 1f),
    )
    val center = polygonCentroid(unit)
    return unit.map { point ->
        Point2((point.x - center.x) * sideM, (point.y - center.y) * sideM)
    }
}

/**
 * 把二维轮廓三角化成 `MeshResource`（平面朝 +Z，单位米）。
 *
 * 顶点按三角形逐个展开（不合并索引）：面板只有几十个三角形，重复顶点带来的显存
 * 可以忽略，换来不必写索引映射。法线统一 +Z —— 面板是平的，不需要逐顶点法线。
 *
 * `internal` 而非 `private`：ADR-0017 的世界共享 / 多岛窗面探针在同一包里复用它，
 * 复制一份会立刻漂移（包围盒 1 mm 厚度的约定就写在这里）。
 *
 * @param outline 平面轮廓（米；顺逆时针都可以，内部会统一）
 * @param name 资源名（出现在渲染调试信息里）
 */
internal fun buildPanelMesh(outline: List<Point2>, name: String): MeshResource {
    val center = polygonCentroid(outline)
    val triangles = triangulateSimplePolygon(outline)
    require(triangles.isNotEmpty()) { "轮廓三角化结果为空，无法建面板 mesh" }

    val positions = ArrayList<Vector3>(triangles.size * 3)
    val normals = ArrayList<Vector3>(triangles.size * 3)
    val indices = ArrayList<Int>(triangles.size * 3)
    for (triangle in triangles) {
        for (point in listOf(triangle.first, triangle.second, triangle.third)) {
            indices += positions.size
            positions += Vector3(point.x - center.x, point.y - center.y, 0f)
            normals += Vector3(0f, 0f, 1f)
        }
    }

    val minX = positions.minOf { it.x }
    val maxX = positions.maxOf { it.x }
    val minY = positions.minOf { it.y }
    val maxY = positions.maxOf { it.y }
    val halfExtent =
        Vector3(
            (maxX - minX) / 2f,
            (maxY - minY) / 2f,
            // 平面厚度给 1 mm：包围盒不能是零厚度，否则射线/剔除可能算不出交点
            0.001f,
        )
    val boundingBoxCenter = Vector3((minX + maxX) / 2f, (minY + maxY) / 2f, 0f)
    return MeshResource.createWithMeshModel(
        MeshModel(positions, indices, normals),
        BoundingBox(boundingBoxCenter, halfExtent),
        name,
    )
}

/** 探针窗面背景色（线性 RGB，0..1）：洋红，房间里不会有这个颜色，便于像素判定。 */
private const val PROBE_PORTAL_RED = 1.0f
private const val PROBE_PORTAL_GREEN = 0.05f
private const val PROBE_PORTAL_BLUE = 0.9f

/** 六边形对照组的外接圆半径（米）。 */
private const val PROBE_PANEL_RADIUS_M = 0.18f

/** L 形待测组的边长（米）。 */
private const val PROBE_PANEL_SIDE_M = 0.30f

/**
 * 两块面板中心到玩家正前方的横向偏移（米）。
 *
 * **不能放在正前方**：默认窗口容器（HomePage 那张白色 2D 面板）就悬在正前方约 1.5 m，
 * 会把正前方的探针整块挡住（实测：面板在 z=-1.5、x=±0.16 时洋红像素为 0）。
 * 挪到 ±0.75 m ≈ ±32°，绕开它。
 */
private const val PROBE_PANEL_GAP_M = 0.75f

/** 面板中心高度（米）：站立视线高度。 */
private const val PROBE_PORTAL_ROW_HEIGHT_M = 1.45f

/** 上下两块面板的高度偏移（米）：两块都放在**已知可见**的左侧，只靠高度区分。 */
private const val PROBE_ROW_SPACING_M = 0.28f

/** 面板到玩家初始位置的距离（米）。 */
private const val PROBE_DISTANCE_M = 1.2f

private const val TAG_PORTAL_SHAPE_PROBE = "SpaceTraveler"
