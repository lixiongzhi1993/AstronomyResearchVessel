package com.spacetraveler.room.adapter

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.SemanticLabelType
import com.spacetraveler.room.RoomPose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.queuePermission
import com.spacetraveler.platform.toVec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.RoomScanOutcome
import com.spacetraveler.room.RoomScanStatus
import com.spacetraveler.room.WallPlane
import com.spacetraveler.room.admittedHorizontal
import com.spacetraveler.room.describe
import com.spacetraveler.room.hasHostableWall
import com.spacetraveler.room.merged
import kotlinx.coroutines.delay

/**
 * 房间扫描的**数据来源**：把 `sense` 的平面锚点 / 空间网格翻成 [`RoomScan`]。
 *
 * ## 为什么和模型分开
 *
 * `RoomScan.kt` 是纯几何模型（只用 [Vec3]，可用 JVM 单测钉住）；本文件是它唯一的
 * **SDK 适配层**。`modular-decoupling.mdc` 要求「SDK 类型必须在适配层转成本项目自己的
 * 数据类型再往外传」—— 这里就是那道转换边界：对外的产出永远是 [`RoomScan`] / [WallPlane]，
 * 本文件以外看不到 `PlaneAnchor` / `MeshAnchor`。
 *
 * ## 两个来源的取舍
 *
 * - [RoomSource.MESH]（默认）：`MeshTrackingManager` 的空间网格，环境本身自带的三角面
 * - [RoomSource.SENSE]（兜底）：`PlaneTrackingManager` 的平面锚点，网格不可用时用
 *
 * 网格是主来源，因为它的几何是**环境本身的**：平面检测会把同一间屋切成 57 块碎片、
 * 混着家具语义，窗位取决于模拟器的家具摆法，不可复现（见 `docs/architecture/ADR-0005`）。
 */

/**
 * 取一份房间扫描数据，默认来自 [RoomSource.MESH]（环境空间网格）。
 *
 * ## 为什么默认是网格
 *
 * 模拟器的环境系统**自己就带几何**：`com.pxr.scenarioprovider` 在加载场景时导出的 mesh，
 * 通过 `MeshTrackingManager` 就能拿到（`MeshAnchor.vertices` + `indices`）。
 * 所以不需要另造一个"规则房间"，也不需要应用自己画墙 —— 直接扫描环境本身，
 * 墙就是那间屋子真实的墙（见 `docs/architecture/ADR-0005`）。
 *
 * 平面检测（[RoomSource.SENSE]）保留为兜底：真机上如果网格不可用，
 * 平面锚点也能给出墙，上层（`bestWall` → 装窗）一行都不用改。
 *
 * ## 返回四态而不是只返回几何（缺口 #3）
 *
 * 旧实现把"没有墙"和"没有权限"都压成一份空 `RoomScan`，上层只能看到 `walls.isEmpty()`，
 * 于是平板永远停在「正在扫描房间…」。「为什么没扫到」是玩家要据此决定
 * "重新扫描还是先给权限"的信息，所以这里把它翻成 [RoomScanStatus] 一起交上去。
 *
 * @param context 用来检查并请求 [SPATIAL_DATA_PERMISSION]。SDK 6.2 起没授权时网格和平面都停在 PAUSED
 * @param source 数据来源，默认空间网格
 * @return 扫描产出（四态 + 成功时的几何）。**不会编造房间**：没有墙就是
 *   [RoomScanOutcome.noWall]，权限被拒就是 [RoomScanOutcome.denied]
 */
internal suspend fun loadRoomScan(
    context: Context, source: RoomSource = RoomSource.MESH,
    viewer: () -> Vec3 = { Vec3.ZERO },
    mapping: RoomPose,
    meshAlreadyTracked: Boolean = false,
    onMesh: (List<RoomMesh>) -> Unit = {},
): RoomScanOutcome {
    if (!awaitSpatialDataPermission(context)) {
        return RoomScanOutcome.denied(
            "空间数据权限未授予，网格与平面检测都停在暂停状态",
        )
    }
    val scan =
        supplementHorizontals(
            when (source) {
                RoomSource.MESH -> meshRoomScan(viewer, mapping, meshAlreadyTracked, onMesh)
                RoomSource.SENSE -> senseRoomScan(viewer, mapping)
            }, mapping,
        )

    Log.i(
        TAG_ROOM,
        "ROOM-SCAN: loaded ${scan.source}, walls=${scan.walls.size}, " +
            "horizontal=${scan.horizontalSurfaces.size}",
    )
    scan.horizontalSurfaces.forEach { Log.i(TAG_ROOM, "ROOM-SCAN: ${it.describe()}") }
    return if (scan.walls.isEmpty()) RoomScanOutcome.noWall(scan) else RoomScanOutcome.ready(scan)
}

/**
 * 等 `com.picovr.permission.SPATIAL_DATA` 授权。
 *
 * SDK 6.2 的官方升级说明写明：空间网格和平面检测只在清单里声明权限不够，
 * 必须运行时拿到用户授权，否则管理器停在 PAUSED、`loadAllAnchors` 返回空。
 * 6.1 没有这条权限，旧模拟器因此不授权也能读到网格。
 *
 * 已经授权时立刻返回。没授权就向系统要一次，然后在 [SENSE_TIMEOUT_MS] 内轮询，
 * 方便模拟器上用 `pm grant` 补授权，也给真机弹窗留出点选时间。
 *
 * @param context 舞台组合的上下文；会向外层解开，直到找到 [Activity]
 * @return 已授权为 true；超时仍未授权为 false
 */
internal suspend fun awaitSpatialDataPermission(context: Context): Boolean {
    if (spatialDataGranted(context)) {
        Log.i(TAG_ROOM, "ROOM-SCAN: SPATIAL_DATA 已授权")
        return true
    }
    val activity = context.findActivity()
    if (activity == null) {
        Log.w(TAG_ROOM, "ROOM-SCAN: 没有 Activity，无法请求 SPATIAL_DATA")
        return false
    }
    if (!activity.queuePermission(SPATIAL_DATA_PERMISSION, SPATIAL_DATA_REQUEST_CODE)) return false
    Log.i(TAG_ROOM, "ROOM-SCAN: 已排队 SPATIAL_DATA，等待授权")
    var waitedMs = 0L
    while (waitedMs < SENSE_TIMEOUT_MS) {
        delay(SPATIAL_DATA_POLL_MS)
        waitedMs += SPATIAL_DATA_POLL_MS
        if (spatialDataGranted(context)) {
            Log.i(TAG_ROOM, "ROOM-SCAN: SPATIAL_DATA 已授权（等了 ${waitedMs}ms）")
            return true
        }
    }
    Log.w(TAG_ROOM, "ROOM-SCAN: SPATIAL_DATA 在 ${SENSE_TIMEOUT_MS}ms 内未授权，跳过网格与平面检测")
    return false
}

/** 当前进程是否已经拿到空间数据权限。 */
internal fun spatialDataGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, SPATIAL_DATA_PERMISSION) ==
        PackageManager.PERMISSION_GRANTED

/**
 * 从 Compose 的 [ContextThemeWrapper] 向外找到真正的 [Activity]。
 *
 * @return 找到的 Activity；整条包装链上都没有时返回 null
 */
private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * 用平面检测补齐**网格扫描缺的水平承载面**（实测缺的是天花板）。
 *
 * 为什么不把两种来源都合起来算：网格是房间几何的主来源，它的地板和墙都更准
 * （平面检测会把同一间屋切成 57 块碎片）。只在网格给不出某一类时才去问平面检测，
 * 缺什么补什么，不覆盖已有的面。
 *
 * 只有一侧给出天花板时，`MULTI-PORTHOLE` 那套布置就装不上"头顶"的舷窗 ——
 * 这是"上下左右"这个需求成立的前提，不是优化。
 */
private suspend fun supplementHorizontals(scan: RoomScan, mapping: RoomPose): RoomScan {
    // 缺口 #32：用**准入后**的种类判断"缺什么" —— 一块被筛掉的"天花板"（其实是柜顶）
    // 不算已经有天花板，还得继续问平面检测。
    val missingKinds = HorizontalKind.entries.filter { scan.admittedHorizontal(it) == null }
    if (missingKinds.isEmpty()) return scan

    // 必须轮询：网格扫描刚结束时平面**还没生成**（实测网格 ~2 s 到、平面 ~5 s 到，
    // 同一时刻只取一次拿到的是空列表）。超时给 3 s —— 网格已经把场景拉起来了，
    // 平面只需再等一小会；真机上如果这间屋根本没有天花板，最多也就多等 3 s。
    PlaneTrackingManager.start()
    var supplement: List<HorizontalSurface> = emptyList()
    var waitedMs = 0L
    while (waitedMs <= HORIZONTAL_PLANE_TIMEOUT_MS) {
        supplement =
            runCatching {
                    RoomScan.horizontalSurfacesFromPlanes(PlaneTrackingManager.loadAllAnchors().toList(), mapping)
                }
                .onFailure { Log.w(TAG_ROOM, "ROOM-SCAN: 平面补水平面失败 -> ${it.message}") }
                .getOrDefault(emptyList())
                .filter { it.kind in missingKinds }
        if (supplement.size == missingKinds.size) break
        if (waitedMs == HORIZONTAL_PLANE_TIMEOUT_MS) break
        delay(HORIZONTAL_PLANE_POLL_INTERVAL_MS)
        waitedMs += HORIZONTAL_PLANE_POLL_INTERVAL_MS
    }

    if (supplement.isEmpty()) {
        Log.w(
            TAG_ROOM,
            "ROOM-SCAN: 网格缺 ${missingKinds.map { it.name }}，平面检测等了 ${waitedMs}ms 也没有可用水平面",
        )
        return scan
    }
    Log.i(
        TAG_ROOM,
        "ROOM-SCAN: 网格缺 ${missingKinds.map { it.name }}，平面检测补 ${supplement.size} 块" +
            "（等了 ${waitedMs}ms）",
    )
    return scan.copy(
        horizontalSurfaces = (scan.horizontalSurfaces + supplement).sortedBy { it.kind.ordinal },
    )
}

/**
 * 取空间网格的房间数据；网格拿不到或算不出墙时**降级到平面检测**。
 *
 * 轮询逻辑与 [senseRoomScan] 同因：模拟器的环境系统**按需加载场景**，
 * `start()` 后立刻取必然是 0 个网格。
 */
private suspend fun meshRoomScan(viewer: () -> Vec3, mapping: RoomPose, meshAlreadyTracked: Boolean, onMesh: (List<RoomMesh>) -> Unit): RoomScan {
    MeshTrackingManager.start()
    // 平面检测同时开：它比网格晚出好几秒（实测网格 ~2 s、平面 ~7 s），
    // 串行等会白白多花一段时间。这里只是 start()，真正的读取在补齐天花板时才做。
    PlaneTrackingManager.start()
    var waitedMs = 0L
    var anchors: List<RoomMesh> = emptyList()
    // 校准已经从当前 Stage 读到了匹配的网格，再按确认后的变换取一次最新数据。
    // 未就绪时仍按原间隔轮询，禁止拿上一个 Stage 的顶点或坐标代替现场扫描。
    var immediate = meshAlreadyTracked
    while (waitedMs < SENSE_TIMEOUT_MS) {
        if (!immediate) {
            delay(SENSE_POLL_INTERVAL_MS)
            waitedMs += SENSE_POLL_INTERVAL_MS
        }
        immediate = false
        val raw = MeshTrackingManager.loadAllAnchors()
        anchors = withContext(Dispatchers.Default) { raw.mapNotNull { it.snapshot(mapping) } }
        if (anchors.isNotEmpty()) break
    }

    onMesh(anchors)
    if (anchors.isEmpty()) {
        Log.w(
            TAG_ROOM,
            "MESH-SCAN: no mesh anchor within ${SENSE_TIMEOUT_MS}ms " +
                "(state=${MeshTrackingManager.state}), falling back to SENSE planes",
        )
        return senseRoomScan(viewer, mapping)
    }

    Log.i(TAG_ROOM, "MESH-SCAN: got ${anchors.size} mesh anchors after ${waitedMs}ms")
    val eye = viewer()
    val scan = withContext(Dispatchers.Default) { RoomScan.fromMesh(anchors, eye) }
    // 判据是「有没有**能承载**的墙」，不是「walls 非不非空」：
    // 2026-12-08 真机 05:04 实测，网格只扫到一面 1.53×2.50 m 的 DOOR（walls=1、hostWalls=0），
    // 旧条件 `walls.isNotEmpty()` 直接返回 ⇒ 不降级 ⇒ 相位定死 NO_WALL ⇒
    // 飞行会话 / HUD / 手部采样全部不建（玩家看到「平板抓不动 + HUD 唤不出」）。
    // 同一间屋同一时刻平面检测给了 5 面 WALL（`sense://plane-tracking`），所以这里必须换来源。
    // fromMesh 已完成分组，必须和后续逐秒扫描使用相同的墙心和 ID。
    if (scan.hasHostableWall()) return scan

    Log.w(
        TAG_ROOM,
        if (scan.walls.isEmpty()) {
            "MESH-SCAN: mesh gave no usable wall, falling back to SENSE planes"
        } else {
            "MESH-SCAN: mesh walls=${scan.walls.size} 但没有一面能承载" +
                "（门 / 窗 / 坡面语义），falling back to SENSE planes"
        },
    )
    return senseRoomScan(viewer, mapping)
}

/**
 * 取 `sense` 的平面房间数据；没有可用墙时返回空扫描（不是假房间）。
 *
 * 轮询逻辑与 `universe/PlaneProbe.kt` 同因：模拟器的环境系统**按需加载场景**，
 * `start()` 后立刻取必然是 0 个平面。
 */
private suspend fun senseRoomScan(viewer: () -> Vec3, mapping: RoomPose): RoomScan {
    PlaneTrackingManager.start()
    var waitedMs = 0L
    while (waitedMs < SENSE_TIMEOUT_MS) {
        delay(SENSE_POLL_INTERVAL_MS)
        waitedMs += SENSE_POLL_INTERVAL_MS

        val scan = RoomScan.fromSense(PlaneTrackingManager.loadAllAnchors().toList(), viewer(), mapping)
        if (scan.walls.isNotEmpty()) {
            Log.i(TAG_ROOM, "ROOM-SCAN: sense gave ${scan.walls.size} WALL planes after ${waitedMs}ms")
            return scan
        }
    }

    // 拿不到墙：说明当前环境的平面还没出来，或者这间屋子没有满足 1.2×0.8 m 的整面墙。
    // 返回**空扫描**而不是编造一个房间：上层会退回"悬浮舷窗"并打日志，
    // 不会因为假墙的存在让人误判吸附逻辑已经对了。
    Log.w(
        TAG_ROOM,
        "ROOM-SCAN: sense gave no WALL plane within ${SENSE_TIMEOUT_MS}ms " +
            "(state=${PlaneTrackingManager.state}), returning empty scan",
    )
    return RoomScan(source = "none://no-wall", walls = emptyList())
}

/**
 * 从 `sense` 的平面锚点构造房间扫描数据。
 *
 * ## 只取 VERITCAL + WALL
 *
 * 模拟器的内置场景一次给 57 个平面，混着 `BED` / `CHAIR` / `TABLE` / `CURTAIN`。
 * 舷窗是「装在墙上的装置」，吸到柜子侧面或窗帘上就是 bug，所以**只认
 * `VERTICAL` + `SemanticLabelType.WALL`**。宁可少几面墙，也不要装错面。
 *
 * ## 法线要翻向房间内侧
 *
 * `sense` 给的平面法线朝向是**任意的**（同一个房间的两面墙可能一正一反）。
 * 而 [WallPlane.normal] 约定必须朝房间内侧，否则窗会贴在墙的背面、从房间里看不见。
 * 这里用「墙心 → 坐标原点」判断：原点在玩家脚下，玩家一定在房间内侧。
 *
 * ## 为什么用 `boundingBoxSize` 而不是 `vertices`
 *
 * `vertices` 是任意多边形，能算出更精确的可用矩形；但舷窗只需要判断
 * 「1.2 × 0.8 m 放不放得下」，轴对齐包围盒已经够用，且不会因为多边形凹陷算出奇怪的窗位。
 * 真机上如果发现墙被窗框切到，再换成多边形内最大内接矩形。
 *
 * @param anchors 平面锚点（`PlaneTrackingManager.loadAllAnchors()` 的原始结果）
 */
internal fun RoomScan.Companion.fromSense(anchors: List<PlaneAnchor>, viewer: Vec3, mapping: RoomPose): RoomScan {
    val walls =
        anchors.asSequence()
            .filter { it.planeOrientation == PlaneOrientation.VERTICAL }
            .filter { it.semantics == SemanticLabelType.WALL }
            .mapNotNull { anchor ->
                val transform = anchor.transform ?: return@mapNotNull null
                val centerSdk = transform.position ?: return@mapNotNull null
                val quaternion = transform.quaternion ?: return@mapNotNull null

                // SDK → 本项目类型的唯一转换点：之后全部用 Vec3 算
                val center = mapping.point(centerSdk.toVec3())
                val rawNormal = mapping.q.rotate(quaternion.rotateVector(Vector3.FORWARD).toVec3())
                if (!center.lengthSquared().isFinite() || rawNormal.lengthSquared() !in .98f..1.02f) return@mapNotNull null
                // 墙心指向原点（玩家脚下）的水平向量；点积为负说明法线背着房间，需要翻
                val toPlayer = viewer - center
                val normal =
                    if (Vec3.dot(rawNormal, toPlayer) >= 0f) rawNormal else rawNormal.times(-1f)

                WallPlane(
                    center = center,
                    normal = normal,
                    halfWidth = anchor.boundingBoxSize.x / 2f,
                    halfHeight = anchor.boundingBoxSize.y / 2f,
                    semantics = anchor.semantics.name,
                )
            }
            .toList()

    return RoomScan(source = "sense://plane-tracking", walls = walls).merged()
}

/**
 * 取一份房间扫描数据。
 *
 * 两个来源的**数据结构相同**（[RoomScan]），上层选墙 / 装窗逻辑完全不感知来源差异：
 *
 * - [MESH]：`MeshTrackingManager` 的空间网格，环境本身自带的三角面 —— **默认**
 * - [SENSE]：`PlaneTrackingManager` 的平面锚点，网格不可用时的兜底
 */
enum class RoomSource {
    /** 空间网格（[RoomScan.fromMesh]）。**默认**：直接扫环境自身的几何。 */
    MESH,

    /** 平面检测（[RoomScan.fromSense]）。模拟器上会被家具打断，作为兜底。 */
    SENSE,
}

private const val TAG_ROOM = "SpaceTraveler"

/** `sense` 拿墙的轮询间隔与总超时（与 PlaneProbe 一致）。 */
private const val SENSE_POLL_INTERVAL_MS = 1000L
private const val SENSE_TIMEOUT_MS = 10_000L

/**
 * SDK 6.2 空间网格 / 平面检测的运行时权限名。
 * 官方升级文档（6.1.9 → 6.2.8）写的就是这个字符串，不是 Android 标准权限。
 */
private const val SPATIAL_DATA_PERMISSION = "com.picovr.permission.SPATIAL_DATA"

/**
 * 权限请求码。结果不走 `onRequestPermissionsResult`，只轮询 [spatialDataGranted]，
 * 所以码本身没有业务含义，取一个不与其它请求相撞的值即可。
 */
private const val SPATIAL_DATA_REQUEST_CODE = 0x5DA7

/** 等授权弹窗或 `pm grant` 的轮询间隔。比网格轮询密，授权一到就开扫。 */
private const val SPATIAL_DATA_POLL_MS = 250L

/**
 * 补齐水平承载面的等待上限（毫秒）。
 *
 * 实测模拟器：网格锚点 ~2 s 出现，平面锚点 ~7 s 出现（同一个场景加载器分两批导出）。
 * 取 6 s 覆盖这段差距；真机上确实没有天花板时最多多等这么久，
 * 换来的是"上下"两个方向的舷窗都能装上。超时就不补 —— 宁可少一扇窗，
 * 也不编一块不存在的地板/天花板。
 */
private const val HORIZONTAL_PLANE_TIMEOUT_MS = 6_000L

/** 补齐水平承载面的轮询间隔（毫秒）：平面是整批出现的，0.5 s 足够跟上。 */
private const val HORIZONTAL_PLANE_POLL_INTERVAL_MS = 500L
