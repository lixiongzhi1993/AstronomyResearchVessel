package com.spacetraveler.window.render

import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.session.regionPolygons
import com.spacetraveler.window.shape.distancePointToSegment
import com.spacetraveler.window.shape.pointInPolygonOrOnBoundary
import com.spacetraveler.window.shape.Point2
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

/** 仅在掐捏按下沿查询，按实际轮廓挑最近的贴墙窗或悬空真窗。悬空窗整面都能抓起。 */
data class WallPortholeHit(val id: Long, val glass: Boolean, val distanceM: Float)

fun wallPortholeAtGaze(
    records: List<PortholeRecord>,
    surfaces: List<HostSurface>,
    originM: Vec3,
    direction: Vec3,
): WallPortholeHit? {
    var best: WallPortholeHit? = null
    for (record in records) {
        val host = record.host ?: continue
        if (record.isVirtual && host.spatialFrame != null) continue
        val frame = host.spatialFrame
            ?: surfaces.firstOrNull { it.isWall && it.planeId == host.planeId }?.frame ?: continue
        val denominator = Vec3.dot(direction, frame.normalAxis)
        if (abs(denominator) < 1e-5f) continue
        val distance = Vec3.dot(frame.originM - originM, frame.normalAxis) / denominator
        if (!distance.isFinite() || distance <= 0f || (best != null && distance >= best.distanceM)) continue
        val point = frame.toPlane(originM + direction * distance)
        val outline = if (record.isVirtual) regionOutline(record) else record.outline
        if (outline.size < 3) continue
        val glass = pointInPolygonOrOnBoundary(point, outline)
        val band = record.style.thickness.bandWidthM
        if (glass || outline.indices.any { i ->
                distancePointToSegment(point, outline[i], outline[(i + 1) % outline.size]) <= band
            }
        ) {
            best = WallPortholeHit(record.id, glass && record.isAttachedToWall, distance)
        }
    }
    return best
}

/**
 * 一扇舷窗**在抓握判定里要用到的几何**（世界坐标，米）。
 *
 * ## 为什么单独算而不复用轮廓并集
 *
 * 抓握判定每帧都要跑（手在动），而 `regionOutline` 会做一次多边形并集（几十微秒到毫秒级）。
 * 判定只需要"区域有多大"，不需要精确并集：把每个图元的轮廓按 `anchor` 的相对坐标取极值就够了 ——
 * 极值取大了只会让抓握宽容几毫米，取小了才会抓不到。所以这里用 [regionPolygons] 的廉价路径。
 *
 * @param centerM 窗面几何中心（Stage 米）：`frame.toWorld(anchor)`
 * @param halfWidthM 平面内沿 `right` 的半宽（米，不含边框）
 * @param halfHeightM 平面内沿 `up` 的半高（米，不含边框）
 * @param bandWidthM 边框带宽度（米）：外边框比玻璃大这一圈
 */
data class WindowGrabShape(
    val centerM: Vec3,
    val halfWidthM: Float,
    val halfHeightM: Float,
    val bandWidthM: Float,
)

/**
 * 抓握判定用的窗面几何。区域退化（轮廓 < 3 点）时返回 `null`（这扇窗画不出来，也就抓不到）。
 *
 * @param record 舷窗记录（图元 / 轮廓都在平面坐标里）
 * @param frame 这扇窗当前用的坐标系（贴墙时是墙面的，悬浮时是空中坐标系）
 */
fun windowGrabShapeOf(record: PortholeRecord, frame: PlaneFrame): WindowGrabShape? {
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var points = 0
    for (polygon in regionPolygons(record)) {
        for (point in polygon) {
            val dx = point.x - record.anchor.x
            val dy = point.y - record.anchor.y
            if (dx < minX) minX = dx
            if (dx > maxX) maxX = dx
            if (dy < minY) minY = dy
            if (dy > maxY) maxY = dy
            points++
        }
    }
    if (points < 3) return null
    return WindowGrabShape(
        centerM = frame.toWorld(record.anchor),
        halfWidthM = max(abs(minX), abs(maxX)),
        halfHeightM = max(abs(minY), abs(maxY)),
        bandWidthM = record.style.thickness.bandWidthM,
    )
}

/**
 * 手到窗面**矩形**的距离（米，不含边框宽度）。
 *
 * 三个分量各算各的：平面内超出矩形的部分按欧氏距离，离面距离直接取法向分量 ——
 * 这样"手在窗心正前方 5 cm"与"手在窗外侧边 5 cm"得到的数一样，符合玩家对"摸到边缘"的直觉。
 *
 * @param shape 窗面几何
 * @param frame 这扇窗的坐标系（法线 / 两轴）
 * @param handM 手的位置（Stage 米）
 */
fun handGapToWindowM(shape: WindowGrabShape, frame: PlaneFrame, handM: Vec3): Float {
    val delta = handM.minus(shape.centerM)
    val alongRight = Vec3.dot(delta, frame.rightAxis)
    val alongUp = Vec3.dot(delta, frame.upAxis)
    val alongNormal = Vec3.dot(delta, frame.normalAxis)
    val outX = max(0f, abs(alongRight) - shape.halfWidthM)
    val outY = max(0f, abs(alongUp) - shape.halfHeightM)
    return sqrt(outX * outX + outY * outY + alongNormal * alongNormal)
}

/**
 * 舷窗**玻璃**的薄盒壳（世界坐标，米）。
 *
 * 玻璃是 Portal 窗面，实物**没有厚度**：用 `2 × [PORTHOLE_GLASS_HALF_THICKNESS_M]`
 * 的薄盒把"窗面"变成一个可判定的体，正反两面都能摸到（侧面蹭过去也一样）。
 *
 * @param shape 窗面几何（[windowGrabShapeOf]）
 * @param frame 这扇窗当前用的坐标系（贴墙时是墙面的）
 */
fun portholeGlassShellOf(shape: WindowGrabShape, frame: PlaneFrame): GrabShell =
    GrabShell.Box(
        centerM = shape.centerM,
        rightAxis = frame.rightAxis,
        upAxis = frame.upAxis,
        forwardAxis = frame.normalAxis,
        halfExtentsM =
            Vec3(
                shape.halfWidthM,
                shape.halfHeightM,
                PORTHOLE_GLASS_HALF_THICKNESS_M,
            ),
    )

/**
 * 舷窗**外边框**的 4 段框条（世界坐标，米）：上 / 下 / 左 / 右各一段长方体，中间是空的。
 *
 * ## 为什么必须拆 4 段
 *
 * 旧判据是"窗面矩形 + 边框带宽"的一个整体：它把**窗心那块空气**也算成边框。
 * 后果是手隔着窗心 10 cm 伸手，就能开始攒 3 s 自锁定 —— 攒满把整扇窗从墙上取下来，
 * 而玩家以为自己在摸玻璃。拆成 4 段之后，窗心没有任何框条，同样的手势只会命中玻璃。
 *
 * 左右两段的高度取 `半高 + 带宽`（把四个角包进去），上下两段只取 `半宽`，
 * 所以四段拼起来正好是一圈闭合的框，不会在角上留缝。
 *
 * 框条厚度取窗框实物的 4 cm（`PortholeVisual.FRAME_DEPTH_M`）：框从墙面往房间里鼓出来，
 * 壳沿法线偏移半个厚度，这样"手贴在框的正面"与"手从侧面捏住框"都判得进去。
 *
 * @param shape 窗面几何（[windowGrabShapeOf]）
 * @param frame 这扇窗当前用的坐标系（贴墙时是墙面的）
 */
fun portholeFrameShellsOf(shape: WindowGrabShape, frame: PlaneFrame): GrabShell {
    val band = shape.bandWidthM
    if (!band.isFinite() || band <= 0f) return GrabShell.Compound(emptyList())
    val right = frame.rightAxis
    val up = frame.upAxis
    // 框从墙面往房间内侧鼓出：[0, FRAME_DEPTH]，中心抬半个厚度
    val center = shape.centerM + frame.normalAxis * PORTHOLE_FRAME_HALF_DEPTH_M
    val halfDepth = PORTHOLE_FRAME_HALF_DEPTH_M
    fun strip(rightOffsetM: Float, upOffsetM: Float, halfRightM: Float, halfUpM: Float): GrabShell.Box =
        GrabShell.Box(
            centerM = center + right * rightOffsetM + up * upOffsetM,
            rightAxis = right,
            upAxis = up,
            forwardAxis = frame.normalAxis,
            halfExtentsM = Vec3(halfRightM, halfUpM, halfDepth),
        )
    return GrabShell.Compound(
        listOf(
            // 左 / 右竖条：高度包到外沿（含上下两段的角）
            strip(
                rightOffsetM = -(shape.halfWidthM + band * 0.5f),
                upOffsetM = 0f,
                halfRightM = band * 0.5f,
                halfUpM = shape.halfHeightM + band,
            ),
            strip(
                rightOffsetM = shape.halfWidthM + band * 0.5f,
                upOffsetM = 0f,
                halfRightM = band * 0.5f,
                halfUpM = shape.halfHeightM + band,
            ),
            // 上 / 下横条：宽度只取窗面半宽，避免与竖条在角上重复计数（重复只是多算一次最小距离）
            strip(
                rightOffsetM = 0f,
                upOffsetM = shape.halfHeightM + band * 0.5f,
                halfRightM = shape.halfWidthM,
                halfUpM = band * 0.5f,
            ),
            strip(
                rightOffsetM = 0f,
                upOffsetM = -(shape.halfHeightM + band * 0.5f),
                halfRightM = shape.halfWidthM,
                halfUpM = band * 0.5f,
            ),
        ),
    )
}

/**
 * 手从 [fromHandM] 移到 [toHandM] 时，窗应沿墙面平移的平面位移（米）。
 *
 * 只取墙面内两个分量：玻璃是即时抓握且"只能沿当前这面墙滑"（用户 2026-12-07），
 * 把法向分量也算进去会让手往前一推就判成重心出墙、窗变成悬浮。
 *
 * @param fromHandM 上一帧手位置（Stage 米）
 * @param toHandM 本帧手位置（Stage 米）
 * @param frame 当前墙面坐标系
 */
fun slideDeltaOnPlane(fromHandM: Vec3, toHandM: Vec3, frame: PlaneFrame): Point2 {
    val delta = toHandM.minus(fromHandM)
    return Point2(Vec3.dot(delta, frame.rightAxis), Vec3.dot(delta, frame.upAxis))
}

private const val GUIDE_RADIUS_M = 1f

/** Squared distance from the held centroid to the nearest supported wall point. */
internal fun HostSurface.nearGrip(center: Vec3): Boolean {
    if (!isWall) return false
    val d = center - frame.originM
    val depth = Vec3.dot(d, frame.normalAxis)
    val budget = GUIDE_RADIUS_M * GUIDE_RADIUS_M - depth * depth
    if (budget < 0f) return false
    val u = Vec3.dot(d, frame.rightAxis)
    val v = Vec3.dot(d, frame.upAxis)
    fun within(left: Float, right: Float, bottom: Float, top: Float): Boolean {
        if (left > right || bottom > top) return false
        val dx = u - u.coerceIn(left, right)
        val dy = v - v.coerceIn(bottom, top)
        return dx * dx + dy * dy <= budget
    }
    val w = hostPlane.halfWidthM
    val h = hostPlane.halfHeightM
    if (supportPoints.isNotEmpty() && patches.isNotEmpty()) {
        return patches.any { within(it.minU, it.maxU, it.minV, it.maxV) }
    }
    if (!within(-w, w, -h, h)) return false
    return patches.isEmpty() || patches.any {
        within(maxOf(-w,it.minU), minOf(w,it.maxU), maxOf(-h,it.minV), minOf(h,it.maxV))
    }
}

/**
 * 一面墙的自动吸附结果。
 *
 * @param surface 命中的承载面
 * @param planeAnchor 落点（目标墙的平面坐标，米）
 * @param distanceM 窗心到墙面平面的垂直距离（米）
 * @param angleDeg 窗面法线与墙面法线的夹角（度）
 */
data class WallSnap(
    val surface: HostSurface,
    val planeAnchor: Point2,
    val distanceM: Float,
    val angleDeg: Float,
    val meshSupported: Boolean = false,
)

/**
 * 松手时的**自动吸附**判据（用户 2026-12-07 原话：窗心离墙面 20 cm 内、窗面与墙面夹角小于 20°）。
 *
 * 带窗形的实测网格使用 [meshSnapTarget]。以下三条仅用于无网格的平面和点查询。
 *
 * 1. 窗心到墙面**平面**的垂直距离 ≤ [maxDistanceM]；
 * 2. 窗面法线与墙面法线夹角 < [maxAngleDeg]（贴反了不算：法线朝里朝外差 180°）；
 * 3. 落点投影在墙面矩形内 —— 否则 `attachWindowTo` 会把窗推到墙外，等于吸附失败。
 *
 * 多条候选按"角度更小 → 距离更近"取第一条：角度更小意味着窗更"正对着"这面墙，
 * 玩家把它按上去的意图更明确。
 *
 * @param centerM 窗心（Stage 米）
 * @param normal 窗面法线（单位向量，指向房间内侧那一侧不强求 —— 判据用点积取绝对值前先比方向）
 * @param surfaces 本次房间扫描得到的全部承载面
 * @param maxDistanceM 允许的离墙距离（米）
 * @param maxAngleDeg 允许的夹角（度）
 */
fun autoSnapTarget(
    centerM: Vec3,
    normal: Vec3,
    surfaces: List<HostSurface>,
    maxDistanceM: Float = WALL_SNAP_MAX_DISTANCE_M,
    maxAngleDeg: Float = WALL_SNAP_MAX_ANGLE_DEG,
    footprint: SnapFootprint? = null,
): WallSnap? {
    if (normal.length() < MIN_NORMAL_LENGTH) return null
    val unitNormal = normal.normalized()
    var best = footprint?.let { meshSnapTarget(centerM, unitNormal, surfaces, it, maxDistanceM) }
    for (surface in surfaces) {
        if (footprint != null && (!surface.isWall || surface.hasMeshSupport)) continue
        val frame = surface.frame
        val distance = abs(Vec3.dot(centerM.minus(frame.originM), frame.normalAxis))
        if (distance > maxDistanceM) continue
        // 窗可能被贴反（法线朝墙里）：这样的夹角会算成 >90°，自然被拒
        val dot = Vec3.dot(unitNormal, frame.normalAxis).coerceIn(-1f, 1f)
        val angle = Math.toDegrees(acos(dot).toDouble()).toFloat()
        if (angle >= maxAngleDeg) continue
        val anchor = frame.toPlane(centerM)
        if (!surface.hostPlane.contains(anchor)) continue
        if (surface.patches.isNotEmpty() && surface.patches.none { it.contains(anchor.x, anchor.y) }) continue
        val candidate = WallSnap(surface = surface, planeAnchor = anchor, distanceM = distance, angleDeg = angle)
        best = betterSnap(best, candidate) ?: continue
    }
    return best
}

/** 两个候选里更好的那个：角度优先、距离次之（见 [autoSnapTarget] 的说明）。 */
internal fun betterSnap(current: WallSnap?, candidate: WallSnap): WallSnap? {
    if (current == null) return candidate
    if (candidate.angleDeg < current.angleDeg - SNAP_COMPARE_EPSILON_DEG) return candidate
    if (abs(candidate.angleDeg - current.angleDeg) <= SNAP_COMPARE_EPSILON_DEG &&
        candidate.distanceM < current.distanceM
    ) {
        return candidate
    }
    return current
}

/**
 * 松手自动吸附允许的最大离墙距离（米）。
 *
 * 0.20 m 来自用户 2026-12-07 原话"20 cm 范围内"。它比窗框厚度（0.11 m 档）大一倍多：
 * 玩家把窗往墙上一推、手停在前臂长度内，就落在吸附带里。
 */
const val WALL_SNAP_MAX_DISTANCE_M: Float = 0.20f

/**
 * 松手自动吸附允许的最大夹角（度）。
 *
 * 20° 来自用户原话"夹角小于 20 度"。这个量级等价于"大致正对墙面"：
 * 侧着按上去（比如 45°）说明玩家还在调方向，不该抢着吸上。
 */
const val WALL_SNAP_MAX_ANGLE_DEG: Float = 20f

/**
 * 玻璃即时抓握 / 外边框自锁定抓握的接触口径。
 *
 * ## 2026-12-08 起：统一走「手球 ∩ 物体外扩壳」
 *
 * 旧实现是两条手调余量：玻璃"掌心到窗面 ≤ 3 cm"、边框"掌心到矩形 ≤ 带宽 + 5 cm"。
 * 两者都不含手半径，与舱内其它抓握（手球 5.5 cm + 物体侧 1 cm）不同口径 ——
 * 同一只手在舷窗前 4 cm 抓不到玻璃、在摇杆边 4 cm 却抓得到。
 *
 * 现在两个部位各自是一个 [GrabShell]（玻璃 = 薄盒、边框 = 4 段框条），
 * 判定统一用 `touches()`：**掌心到物体表面 ≤ 5.5 cm + 1 cm**。
 * 部位选择改为"**取更近的那个**"（相等时玻璃优先）：这样手压在窗面就是玻璃、
 * 搭在框条上就是边框，不会因为玻璃的判定范围变大而把整个边框都吃掉。
 */
const val PORTHOLE_GRAB_SLACK_M: Float = GRAB_SHELL_SLACK_M

/**
 * 玻璃薄盒的半厚（米）：玻璃是 Portal 窗面，实物零厚度。
 *
 * 2 mm 只是给"点在窗面上"一点数值余量，让法向距离不会因为浮点误差在 0 附近抖动。
 */
const val PORTHOLE_GLASS_HALF_THICKNESS_M: Float = 0.002f

/**
 * 窗框壳的半厚（米）：`PortholeVisual.FRAME_DEPTH_M = 0.04` 的一半。
 *
 * 与渲染层的框厚必须一致：框真正鼓出墙面 4 cm，壳薄了会"看着贴在框上却判不到"。
 */
const val PORTHOLE_FRAME_HALF_DEPTH_M: Float = 0.02f

/** 判"法线有效"的最小长度平方：没有手部姿态时法线可能是零向量。 */
private const val MIN_NORMAL_LENGTH: Float = 1e-4f

/** 两个候选夹角差在这个范围内视为相同（度）：让"距离"能作为次判据生效。 */
private const val SNAP_COMPARE_EPSILON_DEG: Float = 0.5f
