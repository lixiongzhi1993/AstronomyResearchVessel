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
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color3
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.universe.adapter.probePortalMaterial

/**
 * ADR-0017 的两个硬门槛探针：**一个世界能否被多个 Portal 引用**、**多岛窗面能否被正确遮罩**。
 *
 * ## 为什么要先探，而不是直接重构
 *
 * 负责人的设想是「渲染单位从舷窗改为墙面」。真正要走的路径（ADR-0017 §2.2 的 P2）比这更省：
 * 所有舷窗共用一个宇宙世界。它成立的前提是**平台允许多个 `PortalComponent` 引用同一个
 * `PortalWorldComponent`** —— 这条在 KB 里没有记录，只能实测。
 * 若不成立，退路是 P1（每面墙一个 Portal + 该墙所有舷窗并集轮廓），
 * 而 P1 又多依赖一条未验证事实：**窗面网格允许「互不相连的多块」**（KB §7.2 只验过一张 L 形连通图）。
 *
 * ## 探针 A：共用世界（[DEBUG_PORTAL_SHARE_WORLD_PROBE]）
 *
 * ```
 *              x=-0.75                     x=+0.75
 *   y=1.45     洋红窗面（Portal→共享世界）    青绿窗面（Portal→共享世界）
 * ```
 *
 * 判读（三条同时成立才算通过）：
 *
 * 1. `共用一个世界` 日志里两个 Portal 都建成功（第二块**没有**抛
 *    `already been attached to Entity` —— 那是 `PortalComponent` 实例的限制，不是世界的）；
 * 2. 截图里**两个窗面各自出图**（本探针让两块尺寸/高度不同：0.26 m @1.55 m 与 0.16 m @1.28 m，
 *    出现两个大小不同的方块即通过）；
 * 3. **两块窗面同色** —— `panelColor` 是**世界级**状态，后设的会盖掉先设的。
 *    这条同时是"两块确实指向同一个世界"的证据（两个独立世界会各留各的颜色）。
 *
 * 2026-11-06 实测结论（模拟器）：三条全部成立。`SOLID_COLOR` 背景会**盖住世界里的实体**，
 * 所以"世界里放一个白标记"那条路走不通，判据改成上面第 3 条。
 *
 * ## 探针 B：多岛窗面（[DEBUG_PORTAL_DISJOINT_MASK_PROBE]）
 *
 * 一块窗面网格由**两个互不相连的方块**组成，挂在同一个 Portal 上。
 * 判读：两块都出图、中间缝隙不出图 ⇒ P1 可行；只有一块 / 整块外接矩形 ⇒ P1 需要拆成多个 Portal。
 *
 * ## 位置约定
 *
 * 探针不放正前方：默认窗口容器那张 2D 面板悬在 z≈−1.5 m，会整块挡住探针（KB §7.2 的坑 1）。
 * 探针 B 放在 z=−1.05 m（比 2D 面板更近），探针 A 放左右 ±0.75 m。
 */

// ---- 探针 A：共用世界 ----

/** 左窗面颜色（线性 RGB）：洋红。 */
private const val SHARE_LEFT_RED = 1.0f
private const val SHARE_LEFT_GREEN = 0.05f
private const val SHARE_LEFT_BLUE = 0.90f

/** 右窗面颜色（线性 RGB）：青绿。与左窗面**明显不同**，用来证明两块 Portal 各出各的图。 */
private const val SHARE_RIGHT_RED = 0.05f
private const val SHARE_RIGHT_GREEN = 0.95f
private const val SHARE_RIGHT_BLUE = 0.60f

/** 左窗面边长（米）：与右窗面**故意不同**，用来在截图里区分"两块 Portal 各画各的"。 */
private const val SHARE_LEFT_SIDE_M = 0.26f

/** 右窗面边长（米）：明显更小。若两块尺寸相同，就无法排除"同一块被画了两次"。 */
private const val SHARE_RIGHT_SIDE_M = 0.16f

/** 两块窗面的横向位置（米）：±0.30 ≈ ±14°，确保落在模拟器较小的 FOV 内。 */
private const val SHARE_PANEL_X_M = 0.30f

/** 左窗面中心高度（米）：站立视线略上方。 */
private const val SHARE_LEFT_Y_M = 1.55f

/** 右窗面中心高度（米）：略下方，与左窗面错开，避免两块在投影上粘连。 */
private const val SHARE_RIGHT_Y_M = 1.28f

/** 窗面到玩家初始位置的距离（米）。 */
private const val SHARE_PANEL_Z_M = 1.20f

/** 共享世界内白色标记方块距世界原点的深度（米）：要落在窗面轴线后方才会进窗。 */
private const val SHARE_MARKER_DEPTH_M = 1.80f

/** 共享世界内白色标记边长（米）：小到不会盖满窗面，又能被像素判定到。 */
private const val SHARE_MARKER_SIDE_M = 0.12f

private const val TAG_PORTAL_SHARE_PROBE = "SpaceTraveler"

/**
 * 建探针 A 的两块窗面，让它们**引用同一个世界实体**。
 *
 * @return 建成功的窗面实体（给调用方留引用，便于截断 / 清理）
 */
@OptIn(ExperimentalSpatialApi::class)
fun SpatialViewContent.addPortalShareWorldProbe(): List<ModelEntity> {
    val portalMaterial = probePortalMaterial()
    if (portalMaterial == null) {
        Log.w(TAG_PORTAL_SHARE_PROBE, "PORTAL-SHARE-PROBE: PortalMaterial 不可用，探针跳过")
        return emptyList()
    }

    // 一个世界，两个 Portal 都要指向它 —— 这就是 A 组唯一的自变量
    val sharedWorld =
        Entity().apply {
            setName("ShareWorldProbe")
            components.set(PortalWorldComponent())
        }
    addEntity(sharedWorld)
    val worldPosition = sharedWorld.components[TransformComponent::class.java]?.position
    Log.i(TAG_PORTAL_SHARE_PROBE, "PORTAL-SHARE-PROBE: 共享世界已建 position=$worldPosition")

    // 世界里的标记：每扇窗的轴线后方各放一块（世界坐标与 Stage 同轴向）
    val markerMesh = buildPanelMesh(squareOutline(SHARE_MARKER_SIDE_M), "ShareWorldMarker")
    val markerMaterial =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4.WHITE)
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
    val specs =
        listOf(
            ShareWorldPanelSpec(
                name = "ShareWorldLeft",
                xM = -SHARE_PANEL_X_M,
                yM = SHARE_LEFT_Y_M,
                sideM = SHARE_LEFT_SIDE_M,
                // 注意（实测 2026-11-06）：`panelColor` 是**世界级**状态，后设的会盖掉先设的 ——
                // 两块窗面最终同色，本身就是"两个 Portal 指向同一个世界"的证据。
                panelColor = Color3(SHARE_LEFT_RED, SHARE_LEFT_GREEN, SHARE_LEFT_BLUE),
            ),
            ShareWorldPanelSpec(
                name = "ShareWorldRight",
                xM = SHARE_PANEL_X_M,
                yM = SHARE_RIGHT_Y_M,
                sideM = SHARE_RIGHT_SIDE_M,
                panelColor = Color3(SHARE_RIGHT_RED, SHARE_RIGHT_GREEN, SHARE_RIGHT_BLUE),
            ),
        )
    specs.forEachIndexed { index, spec ->
        val marker =
            ModelEntity(mesh = markerMesh, material = markerMaterial).apply {
                setName("ShareWorldMarker$index")
            }
        marker.components[TransformComponent::class.java]
            ?.setPosition(Vector3(spec.xM, spec.yM, -SHARE_MARKER_DEPTH_M))
        sharedWorld.addChild(marker)
    }

    return specs.mapNotNull { spec ->
        runCatching {
            val panelMesh = buildPanelMesh(squareOutline(spec.sideM), "ShareWorldPanel_${spec.name}")
            val panel =
                ModelEntity(mesh = panelMesh, material = portalMaterial).apply { setName(spec.name) }
            panel.components[TransformComponent::class.java]
                ?.setPosition(Vector3(spec.xM, spec.yM, -SHARE_PANEL_Z_M))
            // 关键一步：第二个 PortalComponent 用**同一个** world 实体构造
            val component =
                PortalComponent(sharedWorld).also { created ->
                    val color = spec.panelColor ?: return@also
                    runCatching {
                        created.panelColor = color
                        created.backgroundMode = PortalBackgroundMode.SOLID_COLOR
                    }.onFailure {
                        Log.w(
                            TAG_PORTAL_SHARE_PROBE,
                            "PORTAL-SHARE-PROBE: ${spec.name} 背景色设置失败 -> ${it.message}",
                        )
                    }
                }
            panel.components.set(component)
            addEntity(panel)
            Log.i(
                TAG_PORTAL_SHARE_PROBE,
                "PORTAL-SHARE-PROBE: ${spec.name} 挂载成功 world=ShareWorldProbe " +
                    "color=${component.panelColor} mode=${component.backgroundMode}",
            )
            panel
        }
            .onFailure { failure ->
                // 这条是 A 组的**否定结论**：平台不允许一个世界挂两扇 Portal
                Log.w(
                    TAG_PORTAL_SHARE_PROBE,
                    "PORTAL-SHARE-PROBE: ${spec.name} 挂载失败 -> " +
                        "${failure.javaClass.simpleName}: ${failure.message}",
                )
            }
            .getOrNull()
    }.also { panels ->
        Log.i(TAG_PORTAL_SHARE_PROBE, "PORTAL-SHARE-PROBE: done panels=${panels.size}/2")
    }
}

/**
 * 探针 A 的一块窗面规格。
 *
 * @property name 实体名（日志与 `content` 里能对上）
 * @property xM 窗面中心的横向位置（米，Stage 坐标）
 * @property yM 窗面中心高度（米，Stage 坐标）
 * @property sideM 窗面边长（米）：两块**必须不同**，否则无法排除"同一块被画了两次"
 * @property panelColor 该窗面的清屏色（线性 RGB）；`null` = 不设背景模式，让世界实体直接可见
 */
private data class ShareWorldPanelSpec(
    val name: String,
    val xM: Float,
    val yM: Float,
    val sideM: Float,
    val panelColor: Color3?,
)

// ---- 探针 B：多岛窗面 ----

/** 多岛方块边长（米）。 */
private const val DISJOINT_SIDE_M = 0.16f

/** 两块方块之间的**空隙**（米）：这段在截图里必须是背景色（证明不是按外接矩形铺满）。 */
private const val DISJOINT_GAP_M = 0.14f

/** 多岛窗面中心高度（米）：略低于视线，避开探针 A 与 2D 面板。 */
private const val DISJOINT_CENTER_Y_M = 1.30f

/** 多岛窗面到玩家距离（米）：比 2D 面板（≈1.5 m）更近，避免被它挡住。 */
private const val DISJOINT_Z_M = 1.05f

/** 多岛窗面颜色（线性 RGB）：橙色，与 A 组两种颜色都不撞。 */
private const val DISJOINT_RED = 1.0f
private const val DISJOINT_GREEN = 0.55f
private const val DISJOINT_BLUE = 0.05f

/**
 * 建探针 B：**一块**窗面网格里放两个互不相连的方块。
 *
 * 判读见文件头。空隙之所以要留在画面里，是因为"按外接矩形铺满"是最典型的失败形态：
 * 若中间也有颜色，说明 Portal 忽略 mesh 的拓扑、按包围盒出图，P1 的并集轮廓思路作废。
 */
@OptIn(ExperimentalSpatialApi::class)
fun SpatialViewContent.addPortalDisjointMaskProbe(): ModelEntity? {
    val portalMaterial = probePortalMaterial()
    if (portalMaterial == null) {
        Log.w(TAG_PORTAL_SHARE_PROBE, "PORTAL-DISJOINT-PROBE: PortalMaterial 不可用，探针跳过")
        return null
    }
    val world =
        Entity().apply {
            setName("DisjointMaskProbeWorld")
            components.set(PortalWorldComponent())
        }
    addEntity(world)
    return runCatching {
        val mesh = buildTwoIslandMesh(DISJOINT_SIDE_M, DISJOINT_GAP_M, "DisjointMaskPanel")
        val panel = ModelEntity(mesh = mesh, material = portalMaterial).apply { setName("DisjointMaskPanel") }
        panel.components[TransformComponent::class.java]
            ?.setPosition(Vector3(0f, DISJOINT_CENTER_Y_M, -DISJOINT_Z_M))
        val component =
            PortalComponent(world).also { created ->
                runCatching {
                    created.panelColor = Color3(DISJOINT_RED, DISJOINT_GREEN, DISJOINT_BLUE)
                    created.backgroundMode = PortalBackgroundMode.SOLID_COLOR
                }.onFailure {
                    Log.w(TAG_PORTAL_SHARE_PROBE, "PORTAL-DISJOINT-PROBE: 背景色设置失败 -> ${it.message}")
                }
            }
        panel.components.set(component)
        addEntity(panel)
        Log.i(
            TAG_PORTAL_SHARE_PROBE,
            "PORTAL-DISJOINT-PROBE: 挂载成功 side=${DISJOINT_SIDE_M}m gap=${DISJOINT_GAP_M}m " +
                "color=${component.panelColor}",
        )
        panel
    }
        .onFailure { failure ->
            Log.w(
                TAG_PORTAL_SHARE_PROBE,
                "PORTAL-DISJOINT-PROBE: 挂载失败 -> ${failure.javaClass.simpleName}: ${failure.message}",
            )
        }
        .getOrNull()
}

/**
 * 以原点为中心的方形轮廓。
 *
 * @param sideM 边长（米）
 */
private fun squareOutline(sideM: Float): List<Point2> {
    val half = sideM / 2f
    return listOf(
        Point2(-half, -half),
        Point2(half, -half),
        Point2(half, half),
        Point2(-half, half),
    )
}

/**
 * 建一个**两个互不相连方块**的平面网格（法线 +Z，单位米）。
 *
 * 不能复用 `buildPanelMesh`：它按「单个简单多边形」三角化，多岛轮廓不满足该前提。
 * 这里直接按两块方形的三角形展开顶点，包围盒取两块的并集。
 *
 * @param sideM 每个方块的边长（米）
 * @param gapM 两个方块之间的净空隙（米）
 */
private fun buildTwoIslandMesh(sideM: Float, gapM: Float, name: String): MeshResource {
    val half = sideM / 2f
    val centerOffset = half + gapM / 2f
    val centers = listOf(-centerOffset, centerOffset)
    val positions = ArrayList<Vector3>(12)
    val normals = ArrayList<Vector3>(12)
    val indices = ArrayList<Int>(12)
    for (centerX in centers) {
        val corners =
            listOf(
                Point2(centerX - half, -half),
                Point2(centerX + half, -half),
                Point2(centerX + half, half),
                Point2(centerX - half, half),
            )
        // 逆时针两个三角形：(-half,-half) → (+half,-half) → (+half,+half)，再补一个左下角
        val order = listOf(0, 1, 2, 0, 2, 3)
        for (index in order) {
            val point = corners[index]
            indices += positions.size
            positions += Vector3(point.x, point.y, 0f)
            normals += Vector3(0f, 0f, 1f)
        }
    }
    val halfExtent = Vector3(centerOffset + half, half, 0.001f)
    return MeshResource.createWithMeshModel(
        MeshModel(positions, indices, normals),
        BoundingBox(Vector3.ZERO, halfExtent),
        name,
    )
}
