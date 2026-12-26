package com.spacetraveler.window.session

import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SnapFootprint
import com.spacetraveler.window.render.WALL_SNAP_MAX_DISTANCE_M
import com.spacetraveler.window.render.attachFloatingToStoredWall
import com.spacetraveler.window.render.supportsSavedFootprint
import kotlin.math.abs

internal data class RecoveredWalls(val records: List<PortholeRecord>, val surfaces: List<HostSurface>)

/**
 * Only after recovery of the saved room. AVD cold boots can change the plane fit
 * despite stable room references. Keep the original wall axes for the outline,
 * rendering, editing, and mesh cutout. Never reinterpret detached glass.
 */
internal fun recoverMountedWalls(saved: List<PortholeRecord>, surfaces: List<HostSurface>): RecoveredWalls {
    val candidates = surfaces.filter { it.isWall }
    val mounted = mutableMapOf<PlaneId, PlaneFrame>()
    val records = saved.map { record ->
        val stored = record.host ?: return@map record
        if (!record.isAttachedToWall || record.isVirtual) return@map record
        val frame = stored.mountedFrame
        if (frame == null) {
            // Old layout: only the plane ID, half-extents and local outline exist.
            // AVD refits changed the measured full wall height by 19 cm.
            if (surfaces.any { it.planeId == stored.planeId }) return@map record
            return@map attachFloatingToStoredWall(
                listOf(record), listOf(record.copy(host = null)),
                candidates.filter { abs(it.frame.halfWidthM - stored.halfWidthM) <= .05f },
                sizeSlackM = .11f,
            ).records.single().takeIf { it.host != null } ?: record
        }
        val center = frame.toWorld(record.anchor)
        val compatible = candidates.filter { surface ->
            val current = surface.frame
            Vec3.dot(frame.normalAxis, current.normalAxis) >= .985f &&
                (current.originM - frame.originM).length() <= .40f &&
                abs(frame.halfWidthM - current.halfWidthM) <= .20f &&
                abs(frame.halfHeightM - current.halfHeightM) <= .20f &&
                surface.hostPlane.contains(current.toPlane(center))
        }
        val matching = compatible.filter { surface ->
            abs(Vec3.dot(surface.frame.normalAxis, center - surface.frame.originM)) <= WALL_SNAP_MAX_DISTANCE_M
        }
        val exact = matching.firstOrNull { it.planeId == stored.planeId }
        val target = when {
            exact != null -> exact
            matching.isNotEmpty() -> matching.singleOrNull()
            // 同一个模拟房间重启后整面拟合会倾斜。仅在普通复核无结果时检查原窗范围，
            // 要求唯一一面墙在原吸附深度内提供三个不共线的实测点。保留玩家的原坐标系。
            else -> {
                val footprint = SnapFootprint(frame, regionPolygons(record))
                compatible.singleOrNull { it.supportsSavedFootprint(footprint) }
            }
        } ?: return@map record
        mounted[target.planeId] = frame
        record.copy(host = frame.toHostPlane(target.planeId))
    }
    return RecoveredWalls(records, surfaces.map { it.inMountedFrame(mounted[it.planeId]) })
}
