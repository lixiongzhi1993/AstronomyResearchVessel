package com.spacetraveler.room.adapter

import com.spacetraveler.room.RoomPose
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.plane.PlaneAnchor
import com.spacetraveler.platform.toVec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.admittedHorizontals
import kotlin.math.abs

/**
 * 从 `sense` 的**平面锚点**里取水平承载面（地板 / 天花板）。
 *
 * ## 为什么需要这条路径
 *
 * 网格扫描（[RoomScan.fromMesh]）是墙面与地板的主来源，但它**扫不到天花板**：
 * 模拟器那套网格把客厅的墙、地板、家具都导出了，天花板没有几何（实测
 * `MESH-SCAN: anchors=48 ... horizontal=1`，只有一块地板）。没有天花板，
 * 「把舷窗装到头顶」这件事就无从验证。
 *
 * 平面检测这边有对应的一块（实测 `HORIZONTAL_UPWARD/CEILING size=4.80x2.91`，
 * 尺寸正好是这间屋的天花板，同房间地板是 `4.92x2.91`），带真实位姿。
 *
 * 所以规则是：**网格给不了的水平面，用平面检测补**。两者都是 `sense` 的实测数据，
 * 不是编出来的面 —— 编造房间会让"窗贴到墙上"的验收失去意义。
 *
 * ## 实测的锚点朝向约定（2026-10-31，SDK 6.1.9，模拟器）
 *
 * `PlaneAnchor.transform.quaternion` **不是这个平面自己的朝向**，而是整栋房子的朝向：
 * 57 个平面（墙、床、桌、天花板）的 `quaternion` 完全相同，
 * 局部基恒为 `X≈(0.49,0,0.87)`、`Y=(0,1,0)`、`Z≈(-0.87,0,0.49)`。
 *
 * 由此推出：
 *
 * - **水平面在平面内的两条轴是局部 X 与局部 Z**（局部 Y 恒为世界竖直），
 *   所以判"是不是横着的"要看 X / Z 两轴的 `|y|`，不能看 Y；
 * - `boundingBoxSize.x` 沿局部 X，`.y` 沿局部 Z（水平面的"高"也在水平面内）。
 *
 * 这条约定是实测出来的：按"局部 X/Y 是面内轴"写过一版，结果所有天花板、
 * 地板都被判成非水平，补齐逻辑一块都没挑到（`水平面=0`）。
 *
 * ## 为什么用包围盒的四个角而不是 `boundingBoxSize` 直接算
 *
 * [HorizontalSurface] 规定面内轴恒为世界 `+X` / `±Z`，而房间的朝向（局部 X/Z）
 * 和世界轴差着几十度。把四个角转到世界坐标再取轴对齐包围盒，尺寸与朝向都落在世界轴上。
 * 包围盒会比真实矩形大一点（旋转矩形套轴对齐框），只影响"落点夹取"的严格程度，
 * 窗心仍然由玩家位置投影决定。
 *
 * @param anchors 平面锚点（`PlaneTrackingManager.loadAllAnchors()` 的原始结果）
 * @return 最多两块：一块地板 + 一块天花板；没有对应语义或形状退化时为空
 */
internal fun RoomScan.Companion.horizontalSurfacesFromPlanes(
    anchors: List<PlaneAnchor>, mapping: RoomPose,
): List<HorizontalSurface> {
    val candidates =
        anchors.mapNotNull { anchor ->
            val kind = anchor.horizontalKind(mapping) ?: return@mapNotNull null
            anchor.toHorizontalSurface(kind, mapping)
        }
    // 准入（缺口 #32）：桌面 / 床面 / 柜顶被误标成 FLOOR / CEILING 时按高度带筛掉。
    // 地板基准必须一次性算完再判，所以放在这里而不是边收边判。
    val admitted = admittedHorizontals(candidates)
    return listOfNotNull(
        pickPlaneHorizontal(admitted, HorizontalKind.FLOOR),
        pickPlaneHorizontal(admitted, HorizontalKind.CEILING),
    )
}

/**
 * 这个平面锚点是不是水平承载面，是的话属于哪一种。
 *
 * 判定分两层：语义先筛（只要 `FLOOR` / `CEILING`），再用几何确认它真的是横着的。
 * 只信语义不够 —— 实测模拟器会把竖直的面标成 `CEILING`（`VERTICAL/CEILING size=0.09x2.18`），
 * 那是墙，不是天花板。
 */
private fun PlaneAnchor.horizontalKind(mapping: RoomPose): HorizontalKind? {
    val kind =
        when (semantics) {
            SemanticLabelType.FLOOR -> HorizontalKind.FLOOR
            SemanticLabelType.CEILING -> HorizontalKind.CEILING
            else -> return null
        }
    val quaternion = transform?.quaternion ?: return null
    // 面内两轴是局部 X / Z（见文件头：局部 Y 恒为世界竖直，不能用来判水平）
    val rightAxis = quaternion.rotateVector(Vector3(1f, 0f, 0f))
    val depthAxis = quaternion.rotateVector(Vector3(0f, 0f, 1f))
    val isHorizontal =
        abs(mapping.q.rotate(rightAxis.toVec3()).y) < HORIZONTAL_AXIS_MAX_Y && abs(mapping.q.rotate(depthAxis.toVec3()).y) < HORIZONTAL_AXIS_MAX_Y
    return if (isHorizontal) kind else null
}

/**
 * 把平面锚点转成 [HorizontalSurface]：四个角转到 Stage 坐标后取轴对齐包围盒。
 *
 * 顶点坐标约定与网格锚点一致：`世界 = position + q.rotate(局部 × scale)`。
 * 局部 `y = 0` 是因为四个角都在平面自身内（局部 X / Z 才是面内轴）。
 */
private fun PlaneAnchor.toHorizontalSurface(kind: HorizontalKind, mapping: RoomPose): HorizontalSurface? {
    val transform = transform ?: return null
    val position = transform.position ?: return null
    val quaternion = transform.quaternion ?: return null
    val scale = transform.scale ?: Vector3.ONE
    val halfAlongX = boundingBoxSize.x * scale.x / 2f
    val halfAlongZ = boundingBoxSize.y * scale.z / 2f
    if (halfAlongX <= 0f || halfAlongZ <= 0f) return null

    val rightAxis = quaternion.rotateVector(Vector3(1f, 0f, 0f))
    val depthAxis = quaternion.rotateVector(Vector3(0f, 0f, 1f))
    val corners =
        Array(4) { index ->
            val signRight = if (index % 2 == 0) 1f else -1f
            val signDepth = if (index < 2) 1f else -1f
            // SDK → 本项目类型的转换点：角点算完立刻转成 Vec3，
            // 之后 `HorizontalSurface` 全程只用 Vec3（见 `platform/VectorBridge.kt`）
            position
                .plus(rightAxis.times(halfAlongX * signRight))
                .plus(depthAxis.times(halfAlongZ * signDepth))
                .toVec3().let(mapping::point)
        }
    if (corners.any { !it.lengthSquared().isFinite() }) return null
    return HorizontalSurface.of(kind, corners, "$kind(plane)")
}

/**
 * 每个种类挑一块：优先包住玩家脚下原点的那块（本房间），否则取面积最大的一块。
 *
 * 与 `MeshRoomScan` 的 `pickHorizontal` 同一判据 —— 整套房可能有多个房间的地板 /
 * 天花板，只有玩家站着的这间才是要装舷窗的那间。
 */
private fun pickPlaneHorizontal(
    candidates: List<HorizontalSurface>,
    kind: HorizontalKind,
): HorizontalSurface? {
    val ofKind = candidates.filter { it.kind == kind }
    if (ofKind.isEmpty()) return null
    return ofKind.firstOrNull { it.containsWorldXZ(0f, 0f) }
        ?: ofKind.maxByOrNull { it.halfWidth * it.halfHeight }
}

/**
 * 面内轴水平判据：`|axis.y|` 上限。0.30 与墙面判据同一量级
 * （`MeshRoomScan` 的 `VERTICAL_NORMAL_MAX_Y`），网格/平面噪声都能过，
 * 斜屋顶、台阶侧面会被排除。
 */
private const val HORIZONTAL_AXIS_MAX_Y = 0.30f
