package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.autoSnapTarget
import com.spacetraveler.window.shape.Point2
import kotlin.math.abs

/** A temporary placement plane is never a wall or an automatic snap target. */
internal fun inFrontOfViewer(eye: Vec3, direction: Vec3, distance: Float): PlaneFrame {
    val flat = Vec3(direction.x, 0f, direction.z)
    val forward = if (flat.lengthSquared() < .001f) Vec3.FORWARD else flat.normalized()
    return PlaneFrame(eye + forward * distance - Vec3.UP * .14f, Vec3.cross(forward, Vec3.UP),
        Vec3.UP, -forward, 1.8f, 1.2f)
}

internal fun PortholeRecord.floating(frame: PlaneFrame): PortholeRecord {
    val host = frame.toHostPlane(PlaneId(Long.MIN_VALUE + id)).copy(spatialFrame = frame)
    return copy(host = host)
}

internal fun restoreWindows(
    saved: List<PortholeRecord>, surfaces: List<HostSurface>, eye: Vec3, direction: Vec3,
    onMissing: (PortholeRecord, PortholeRecord) -> Unit = { _, _ -> },
): List<PortholeRecord> {
    val reconciled = PortholeRegistryCodec.reconcileHosts(saved, surfaces.map { it.hostPlane })
    val missing = reconciled.count { it.host == null && !it.isVirtual }
    // Leave room for successive 10 cm steps even if several walls are missing.
    val front = inFrontOfViewer(eye, direction, .85f + (missing - 1).coerceAtLeast(0) * STACK_STEP_M)
    val placed = reconciled.map { record ->
        if (record.host != null || record.isVirtual) record
        else record.copy(outline = record.outline.map { it - record.anchor }, anchor = Point2(0f, 0f)).floating(front)
    }
    val displayed = separateRealWindows(placed, surfaces, eye)
    reconciled.forEachIndexed { index, record ->
        if (!record.isVirtual && record.host == null) onMissing(displayed[index], saved[index])
    }
    return displayed
}

private const val STACK_STEP_M = .10f

internal fun HostPlane.frameOn(surfaces: List<HostSurface>) =
    spatialFrame ?: surfaces.firstOrNull { it.planeId == planeId }?.frame

/** Project only near-coplanar geometry. A change of plane id alone says nothing about overlap. */
internal fun PortholeRecord.projectTo(target: HostPlane, surfaces: List<HostSurface>): PortholeRecord? {
    val source = host ?: return null
    if (source == target) return this
    val from = source.frameOn(surfaces) ?: return null
    val to = target.frameOn(surfaces) ?: return null
    if (abs(Vec3.dot(from.normalAxis, to.normalAxis)) < .999f ||
        abs(Vec3.dot(to.normalAxis, from.toWorld(anchor) - to.originM)) > .04f) return null
    return copy(host = target, anchor = to.toPlane(from.toWorld(anchor)),
        outline = outline.map { to.toPlane(from.toWorld(it)) })
}

/** Resolve a whole transaction in id order, including the case where the older window moved. */
internal fun separateRealWindows(
    records: List<PortholeRecord>, surfaces: List<HostSurface>, eye: Vec3,
): List<PortholeRecord> {
    val placed = mutableListOf<PortholeRecord>()
    val changed = mutableMapOf<Long, PortholeRecord>()
    for (original in records.sortedBy { it.id }) {
        if (original.isVirtual || original.host == null) continue
        var record = original
        val frame = record.host?.frameOn(surfaces)
        if (frame != null) {
            val sign = if (Vec3.dot(eye - frame.originM, frame.normalAxis) < 0f) -1f else 1f
            var steps = 0
            while (steps < placed.size &&
                PortholeCollision.overlapsAnotherRealWindow(record, record.outline, placed, surfaces)) {
                steps++
                record = original.floating(frame.copy(
                    originM = frame.originM + frame.normalAxis * (steps * sign * STACK_STEP_M)))
            }
            if (steps > 0) changed[original.id] = record
        }
        placed += record
    }
    return if (changed.isEmpty()) records else records.map { changed[it.id] ?: it }
}

/** Run after union, since the new centroid may be off the wall or inside a different patch. */
internal fun PortholeRecord.snapAfterUnion(walls: List<HostSurface>): PortholeRecord {
    val frame = host?.spatialFrame ?: return this
    val snap = autoSnapTarget(frame.toWorld(anchor), frame.normalAxis, walls.filter { it.isWall }) ?: return this
    val target = snap.surface
    // 保持编辑平面内的旋转与原轮廓尺寸，避免倾斜吸附时的正投影压扁图形。
    val right = frame.rightAxis
    val x = Vec3.dot(right, target.frame.rightAxis)
    val y = Vec3.dot(right, target.frame.upAxis)
    val length = kotlin.math.sqrt(x * x + y * y)
    if (length < .001f) return this
    val rotated = outline.map { point ->
        val d = point - anchor
        snap.planeAnchor + Point2((x * d.x - y * d.y) / length, (y * d.x + x * d.y) / length)
    }
    return copy(host = target.hostPlane, anchor = snap.planeAnchor, outline = rotated)
}
