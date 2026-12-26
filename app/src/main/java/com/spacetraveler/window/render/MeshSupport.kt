package com.spacetraveler.window.render

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.pointInPolygonOrOnBoundary
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/** 窗的实际轮廓在窗自己的坐标系里，原点不一定在窗心。 */
class SnapFootprint(val frame: PlaneFrame, polygons: List<List<Point2>>) {
    private val regions = polygons.filter { it.size >= 3 }
    private val left = regions.minOfOrNull { it.minOf(Point2::x) } ?: Float.POSITIVE_INFINITY
    private val right = regions.maxOfOrNull { it.maxOf(Point2::x) } ?: Float.NEGATIVE_INFINITY
    private val bottom = regions.minOfOrNull { it.minOf(Point2::y) } ?: Float.POSITIVE_INFINITY
    private val top = regions.maxOfOrNull { it.maxOf(Point2::y) } ?: Float.NEGATIVE_INFINITY

    // 每帧可能检查数千个点，在进入轮廓包围盒之前避免创建临时对象。
    fun project(p: Vec3, depth: Float): Point2? {
        val x = p.x - frame.originM.x
        val y = p.y - frame.originM.y
        val z = p.z - frame.originM.z
        fun dot(axis: Vec3) = axis.x * x + axis.y * y + axis.z * z
        if (abs(dot(frame.normalAxis)) > depth) return null
        val u = dot(frame.rightAxis)
        if (u < left - EPS || u > right + EPS) return null
        val v = dot(frame.upAxis)
        if (v < bottom - EPS || v > top + EPS) return null
        val point = Point2(u, v)
        return point.takeIf { regions.any { pointInPolygonOrOnBoundary(point, it) } }
    }
}

internal val HostSurface.hasMeshSupport: Boolean
    get() = isWall && (supportPoints.isNotEmpty() || patches.isNotEmpty())

private const val EPS = .001f

/** 投影相隔不足 1 mm 视作同一点。找到一个底边和一个离开该线的点即可结束。 */
private open class SupportTriangle {
    val points = ArrayList<Point2>(3)
    fun add(p: Point2): Boolean {
        val a = points.firstOrNull()
        if (a != null) {
            val dx = p.x - a.x
            val dy = p.y - a.y
            if (dx * dx + dy * dy <= EPS * EPS) return false
            if (points.size == 2) {
                val u = points[1].x - a.x
                val v = points[1].y - a.y
                if (abs(u * dy - v * dx) <= EPS * sqrt(u * u + v * v)) return false
            }
        }
        points.add(p)
        return points.size == 3
    }
}

private class Support(val snap: WallSnap, val offset: Float) : SupportTriangle()

/** 复核原墙时只接受本面的实测点，不用补丁矩形推断缺失的墙皮。 */
internal fun HostSurface.supportsSavedFootprint(footprint: SnapFootprint): Boolean {
    if (!isWall || supportPoints.size < 3) return false
    val triangle = SupportTriangle()
    for (sample in supportPoints) {
        val point = footprint.project(sample, WALL_SNAP_MAX_DISTANCE_M) ?: continue
        if (triangle.add(point)) return true
    }
    return false
}

private fun HostSurface.collectSupport(footprint: SnapFootprint, depth: Float, hits: Support) {
    fun accept(p: Vec3) = footprint.project(p, depth)?.let(hits::add) == true
    if (supportPoints.isNotEmpty()) {
        for (p in supportPoints) if (accept(p)) return
        return // 有实测点时绝不用三角形外接矩形补洞。
    }
    // 旧数据只有矩形补丁。以最近点为中心在补丁内取样，兼容整块大于窗的面。
    val center = hits.snap.planeAnchor
    for (patch in patches) {
        val u = center.x.coerceIn(patch.minU, patch.maxU)
        val v = center.y.coerceIn(patch.minV, patch.maxV)
        for (i in -1..1) for (j in -1..1) {
            val p = Point2((u + i * .03f).coerceIn(patch.minU, patch.maxU),
                (v + j * .03f).coerceIn(patch.minV, patch.maxV))
            if (accept(frame.toWorld(p))) return
        }
    }
}

/**
 * 不要求窗心有墙皮。相邻且方向一致的网格碎片可以共同支撑舷窗。
 * 取参与支撑的实际墙面作为近似面，沿用其稳定的平面标识和坐标系。
 */
internal fun meshSnapTarget(
    center: Vec3, normal: Vec3, surfaces: List<HostSurface>, footprint: SnapFootprint, depth: Float,
): WallSnap? {
    var best: WallSnap? = null
    val partial = mutableListOf<Support>()
    for (surface in surfaces) {
        if (!surface.hasMeshSupport) continue
        val frame = surface.frame
        val alignment = Vec3.dot(normal, frame.normalAxis).coerceIn(-1f, 1f)
        if (alignment < .7071f) continue // 排除背面与横穿窗面的墙角
        val offset = Vec3.dot(center - frame.originM, frame.normalAxis)
        if (abs(offset) > depth) continue
        val snap = WallSnap(surface, frame.toPlane(center), abs(offset),
            Math.toDegrees(acos(alignment).toDouble()).toFloat(), meshSupported = true)
        val hits = Support(snap, offset)
        surface.collectSupport(footprint, depth, hits)
        if (hits.points.size == 3) best = betterSnap(best, snap)
        else if (hits.points.isNotEmpty()) partial.add(hits)
    }
    for (base in partial) {
        val combined = Support(base.snap, base.offset)
        base.points.forEach { combined.add(it) }
        val axis = base.snap.surface.frame.normalAxis
        for (other in partial) {
            if (base === other || abs(base.offset - other.offset) > depth ||
                Vec3.dot(axis, other.snap.surface.frame.normalAxis) < .85f) continue
            if (other.points.any(combined::add)) {
                best = betterSnap(best, base.snap)
                break
            }
        }
    }
    return best
}
