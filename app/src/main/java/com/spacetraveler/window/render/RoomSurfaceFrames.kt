package com.spacetraveler.window.render

import android.util.Log
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.WallFacing
import com.spacetraveler.room.WallPatch
import com.spacetraveler.room.WallPlane
import com.spacetraveler.room.describe
import com.spacetraveler.room.floorReferenceYOf
import com.spacetraveler.room.hostWalls
import com.spacetraveler.room.rejection
import com.spacetraveler.room.wallFacingAlignment
import com.spacetraveler.room.wallFacingOf
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId

/**
 * 一个**能承载舷窗的面**在房间里的方位。
 *
 * 方位只用于"把不同舷窗摆到不同面上"的编排（测试布置、平板选面），
 * 不参与任何几何计算 —— 几何一律看 [PlaneFrame]。
 */
enum class SurfaceKind {
    /** 玩家正前方的墙（法线大致 `+Z`）。 */
    FRONT,

    /** 玩家背后的墙（法线大致 `−Z`）。 */
    BACK,

    /** 玩家左侧的墙（法线大致 `+X`）。 */
    LEFT,

    /** 玩家右侧的墙（法线大致 `−X`）。 */
    RIGHT,

    /** 地板（法线 `+Y`）。 */
    FLOOR,

    /** 天花板（法线 `−Y`）。 */
    CEILING,
    ;

    /**
     * 这一面是不是**墙**（前 / 后 / 左 / 右）。
     *
     * 为什么单独立一个判据：舷窗只能开在墙上 —— 地板与天花板的平面坐标里放得下轮廓，
     * 但"窗外"没有意义。恢复阶段若把地板 / 天花板也算作"放得下"，
     * 自动窗就永远不会被判定重铺（2026-12-10 真机实锤，见 `staleAutoWindows`）。
     */
    val isWall: Boolean
        get() = this == FRONT || this == BACK || this == LEFT || this == RIGHT
}

/**
 * 一面可承载舷窗的承载面：方位标签 + 平面坐标系 + 领域层的墙面描述。
 *
 * @param kind 方位（前 / 后 / 左 / 右 / 地板 / 天花板）
 * @param frame 平面坐标 ↔ 世界坐标换算器（窗就摆在这个面的平面坐标里）
 * @param hostPlane 交给 `PortholeRecord.host` 的纯数据描述（融合、吸附判据都用它）
 * @param patches 这面墙真实网格覆盖的补丁（坐标相对墙面中心）；空 = 整面都算有墙皮。
 *   只有墙有；地板 / 天花板恒为空。默认整墙窗按它撒点（`installMarkedWallViewport`）。
 */
data class HostSurface(
    val kind: SurfaceKind,
    val frame: PlaneFrame,
    val hostPlane: HostPlane,
    val patches: List<WallPatch> = emptyList(),
    val supportPoints: List<Vec3> = emptyList(),
) {
    /** 平面标识；与 [hostPlane] 里的 `planeId` 同一个值。 */
    val planeId: PlaneId
        get() = hostPlane.planeId

    /** 这一面能不能挂舷窗：只有四面墙可以，地板 / 天花板不是"窗外"。 */
    val isWall: Boolean
        get() = kind.isWall

    /** 日志用的一行摘要（方位 + 面心 + 尺寸）。 */
    fun describe(): String =
        "${kind.name}#${planeId.value} origin=${frame.originM.x.round2()}," +
            "${frame.originM.y.round2()},${frame.originM.z.round2()} " +
            "n=${frame.normalAxis.x.round2()},${frame.normalAxis.y.round2()}," +
            "${frame.normalAxis.z.round2()} " +
            "${(frame.halfWidthM * 2f).round2()}x${(frame.halfHeightM * 2f).round2()} m"
}

/**
 * 一次房间扫描里**全部**可承载舷窗的面（各面一套坐标系）。
 *
 * ## 为什么要有这一层
 *
 * `RoomScan` 只有墙（`WallPlane`）与水平面（`HorizontalSurface`）两种**数据**描述；
 * 而渲染层要的是 `PlaneFrame`（坐标换算）与 `HostPlane`（记录里的归属）。
 * 把"数据描述 → 渲染/领域描述"的翻译集中在这里，组合根只调一个函数，
 * 以后加新的承载面（斜顶、弧形舱壁）也只改这一个文件。
 *
 * @param surfaces 全部分类后的承载面（按"前 → 左右 → 地板 → 天花板"的顺序）
 */
class RoomSurfaceSet(val surfaces: List<HostSurface>) {

    /** 平面 id → 坐标系。`PortholeScene` 用它把记录的 `host` 还原成摆放位置。 */
    val framesByPlane: Map<PlaneId, PlaneFrame> =
        surfaces.associate { surface -> surface.planeId to surface.frame }

    /** 同一种方位的第一块面（同一方位有多块时取 [buildRoomSurfaces] 排在前面的那块）。 */
    fun first(kind: SurfaceKind): HostSurface? = surfaces.firstOrNull { it.kind == kind }

    /** 除 [excluded] 这些面之外，指定方位的所有面（按评分从高到低）。 */
    fun allOf(kind: SurfaceKind, excluded: Set<PlaneId> = emptySet()): List<HostSurface> =
        surfaces.filter { it.kind == kind && it.planeId !in excluded }
}

/**
 * 把一次房间扫描翻译成"各方位承载面"。
 *
 * ## 方位判据（不看语义标签，只看法线方向）
 *
 * 网格扫描出的墙面语义标签很不可靠（实测整套房只有 1 个锚点标 `WALL`，
 * 一半以上是 `UNKNOWN`），但**法线朝哪边是几何事实**：
 *
 * | 方位 | 法线（指向房间内侧） |
 * | --- | --- |
 * | 前 | `+Z`（玩家面朝 `−Z`，前方那面墙正向玩家） |
 * | 后 | `−Z` |
 * | 左 | `+X`（墙在玩家左边，法线朝右指向玩家） |
 * | 右 | `−X` |
 * | 地板 | `+Y` |
 * | 天花板 | `−Y` |
 *
 * 用 `|x|` 与 `|z|` 谁大来分"正前后"和"左右"，**45° 就是分界线**：
 * 正好 45° 时按主轴分量大的那个，分量相等归前 / 后（稳定、可复现）。
 * 这条规则已下沉到领域层 `room/HostSurfaceRules.kt` 的 `wallFacingOf`（有 JVM 单测），
 * 这里只做 `WallFacing → SurfaceKind` 的映射。
 *
 * ## 准入
 *
 * 只编**准入通过**的墙（`scan.hostWalls()`）与水平面：门 / 窗语义、超过 45° 的坡面、
 * 高于最低地板 0.20 m 的"地板"、离地板不足 1.80 m 的"天花板"都不进这张表。
 * 被拒的每一块都会打一行 `ROOM-SURFACE: 不承载 … 原因=…`，方便在模拟器上取证。
 *
 * ## 同一方位有多块面时
 *
 * 取"法线最正 + 离玩家最近"的那块：法线最正说明它最像那个方位的正墙，
 * 距离次之是为了让窗落在玩家看得到的地方（而不是 8 m 外的另一段墙）。
 *
 * @param scan 房间扫描数据
 * @param frontWall 玩家正前方那面墙（调用方用 `RoomScan.bestWall` 选出）；为 null 时按法线分类
 * @param viewerEyeM 玩家眼睛位置（米，Stage 坐标）。只用于"距离次判据"与落点计算
 */
fun buildRoomSurfaces(
    scan: RoomScan,
    frontWall: WallPlane?,
    viewerEyeM: Vec3,
): RoomSurfaceSet {
    val frontPlaneId = frontWall?.let { wall -> PlaneFrame.planeIdOf(wall.normal, wall.center) }
    val candidates = mutableListOf<ScoredSurface>()

    // 前墙的坐标系自带同一个 planeId 算法，这里再算一次而不是用 `!!` 断言：
    // 为 null 的可能只在"没有前墙"这一支，而这一支本来就不会进这个 if。
    if (frontWall != null && frontPlaneId != null) {
        val frame = PlaneFrame.fromWall(frontWall, frontPlaneId)
        candidates += ScoredSurface(SurfaceKind.FRONT, frame, frontPlaneId, Float.MAX_VALUE, 0f,
            frontWall.patches, frontWall.supportPoints)
    }

    scan.walls.forEach { wall ->
        wall.rejection()?.let { rejection ->
            Log.i(TAG_ROOM_SURFACES, "ROOM-SURFACE: 不承载 ${wall.describe()} 原因=${rejection.describe()}")
        }
    }

    // 缺口 #32：只把**准入通过**的墙编进各方位承载面。门 / 窗语义与超过 45° 的坡面
    // 不参与 —— 判据在 `room/HostSurfaceRules.kt`，这里不再写第二份。
    scan.hostWalls().forEach { wall ->
        val frame = PlaneFrame.fromWall(wall)
        if (frame.planeIdOfThis() == frontPlaneId) return@forEach
        val facing = wallFacingOf(frame.normalAxis)
        candidates +=
            ScoredSurface(
                kind = facing.toSurfaceKind(),
                frame = frame,
                planeId = frame.planeIdOfThis(),
                alignment = wallFacingAlignment(frame.normalAxis),
                distanceM = distanceToViewer(frame, viewerEyeM),
                patches = wall.patches,
                supportPoints = wall.supportPoints,
            )
    }

    scan.horizontalSurfaces.forEach { surface ->
        // 水平面同样过准入：桌面 / 床面被误标成 FLOOR / CEILING 时不许承载舷窗。
        val rejection = surface.rejection(floorReferenceYOf(scan.horizontalSurfaces))
        if (rejection != null) {
            Log.i(
                TAG_ROOM_SURFACES,
                "ROOM-SURFACE: 不承载 ${surface.describe()} 原因=${rejection.describe()}",
            )
            return@forEach
        }
        val frame = PlaneFrame.fromHorizontalSurface(surface)
        val kind = if (surface.kind == HorizontalKind.FLOOR) SurfaceKind.FLOOR else SurfaceKind.CEILING
        candidates +=
            ScoredSurface(
                kind = kind,
                frame = frame,
                planeId = frame.planeIdOfThis(),
                // 水平面只有一块，不存在"哪块更正"的问题，统一给满分会与墙面的分数混用，
                // 所以这里给 -1：同类之间排序仍然稳定（距离次判据依旧生效）
                alignment = -1f,
                distanceM = distanceToViewer(frame, viewerEyeM),
            )
    }

    val ordered =
        candidates
            .groupBy { it.kind }
            .toList()
            .sortedBy { (kind, _) -> kind.ordinal }
            .flatMap { (_, group) ->
                group.sortedWith(
                    compareByDescending<ScoredSurface> { it.alignment }
                        .thenBy { it.distanceM }
                )
            }

    val surfaces =
        ordered.map { scored ->
            HostSurface(
                kind = scored.kind,
                frame = scored.frame,
                hostPlane = scored.frame.toHostPlane(scored.planeId),
                patches = scored.patches,
                supportPoints = scored.supportPoints,
            )
        }
    surfaces.forEach { Log.i(TAG_ROOM_SURFACES, "ROOM-SURFACE: ${it.describe()}") }
    return RoomSurfaceSet(surfaces)
}

/**
 * 领域层的方位 → 渲染层方位。
 *
 * 两者一一对应，映射只在这里写一次：`wallFacingOf` 是**领域**的 45° 分界规则
 * （可 JVM 单测），`SurfaceKind` 是渲染层给"第几面承载面"编排用的标签。
 */
private fun WallFacing.toSurfaceKind(): SurfaceKind =
    when (this) {
        WallFacing.FRONT -> SurfaceKind.FRONT
        WallFacing.BACK -> SurfaceKind.BACK
        WallFacing.LEFT -> SurfaceKind.LEFT
        WallFacing.RIGHT -> SurfaceKind.RIGHT
    }

/** 面心到玩家眼睛的水平距离（米）。竖直方向不计：天花板/地板离玩家多少米不重要。 */
private fun distanceToViewer(frame: PlaneFrame, viewerEyeM: Vec3): Float {
    val dx = frame.originM.x - viewerEyeM.x
    val dz = frame.originM.z - viewerEyeM.z
    return kotlin.math.sqrt(dx * dx + dz * dz)
}

/** 用坐标系自己的法线与中心算出它稳定的平面 id（与 `PlaneFrame.planeIdOf` 同一算法）。 */
private fun PlaneFrame.planeIdOfThis(): PlaneId = PlaneFrame.planeIdOf(normalAxis, originM)

/** 带"方位吻合度 + 距离"的候选面，只在本文件内部用于排序。 */
private class ScoredSurface(
    val kind: SurfaceKind,
    val frame: PlaneFrame,
    val planeId: PlaneId,
    /** 法线对该方位的主轴分量（0..1）；水平面固定 -1（见调用处注释）。 */
    val alignment: Float,
    /** 面心到玩家的水平距离（米）。 */
    val distanceM: Float,
    /** 这面墙的真实网格补丁；水平面恒为空（见 [HostSurface.patches]）。 */
    val patches: List<WallPatch> = emptyList(),
    val supportPoints: List<Vec3> = emptyList(),
)

/** 日志里保留两位小数（米）。 */
private fun Float.round2(): String = String.format("%.2f", this)

/** 与 `Porthole` 各模块用同一个标签，方便一次筛出整条链路。 */
private const val TAG_ROOM_SURFACES = "SpaceTraveler"
