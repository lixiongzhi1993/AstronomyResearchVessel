package com.spacetraveler.placement

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs

/** All live positions must be expressed in the same SpatialView content frame. */
internal data class CabinPose(val point: Vec3, val rotation: FlightQuat) {
    fun relativeTo(head: CabinPose): CabinPose {
        val inverse = head.rotation.conjugate()
        return CabinPose(inverse.rotate(point - head.point), (inverse * rotation).normalized())
    }

    fun restoredAt(head: CabinPose) =
        CabinPose(head.point + head.rotation.rotate(point), (head.rotation * rotation).normalized())

    fun unchanged(other: CabinPose): Boolean {
        if ((point - other.point).lengthSquared() > 0.001f * 0.001f) return false
        val q = other.rotation
        // q and -q describe the same orientation. Ignore sub-degree tracking noise.
        return abs(rotation.x*q.x + rotation.y*q.y + rotation.z*q.z + rotation.w*q.w) >= 0.9999976f
    }
}

internal enum class CabinItem(val parts: Int = 1) { GEAR(3), CHART, PLAYER, PERCH }

/** Empty = explicitly stowed. Missing = no reliable save yet. */
internal object CabinPoseCodec {
    fun encode(poses: List<CabinPose>): String = if (poses.isEmpty()) "off" else
        poses.joinToString(";") { (p, q) -> "${p.x},${p.y},${p.z},${q.x},${q.y},${q.z},${q.w}" }

    fun decode(item: CabinItem, value: String?): List<CabinPose>? {
        if (value == null || value.length > 512) return null
        if (value == "off") return emptyList()
        val parts = value.split(';')
        if (parts.size != item.parts) return null
        return parts.map { part ->
            val v = part.split(',').map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: return null }
            if (v.size != 7) return null
            val p = Vec3(v[0], v[1], v[2])
            val q = FlightQuat(v[3], v[4], v[5], v[6])
            if (p.lengthSquared() > 50f * 50f || q.length() !in .99f..1.01f) return null
            CabinPose(p, q.normalized())
        }
    }
}

/** One clock per item. Compare in content space so looking around never restarts the clock.
 * Freeze the headset reference at the last adjustment, even if the player walks away. */
internal class CabinPoseArchive(
    private val initial: Map<CabinItem, List<CabinPose>>,
    private val write: (CabinItem, List<CabinPose>) -> Unit,
) {
    private data class Adjustment(val lastMoveMs: Long, val relative: List<CabinPose>)
    private val last = mutableMapOf<CabinItem, List<CabinPose>>()
    private val dirty = mutableMapOf<CabinItem, Adjustment>()
    private val pending = initial.filterValues { it.isNotEmpty() }.toMutableMap()

    private var gearOffsets = initial[CabinItem.GEAR]?.takeIf { it.isNotEmpty() }

    /** A recall is not an edit. Keep the previous headset reference even across repeated resets. */
    fun recalledGear(head: CabinPose, fallback: List<CabinPose>?): List<CabinPose>? {
        val offsets = dirty[CabinItem.GEAR]?.relative ?: gearOffsets ?: fallback ?: return null
        val poses = offsets.map { it.restoredAt(head) }
        pending.remove(CabinItem.GEAR)
        last[CabinItem.GEAR] = poses
        gearOffsets = offsets
        return poses
    }

    fun current(item: CabinItem) = last[item]

    /** Persist even an old-format or just-adjusted layout when the gear is put away. */
    fun gearReference() = gearOffsets

    private fun save(item: CabinItem, poses: List<CabinPose>) {
        if (item == CabinItem.GEAR && poses.isNotEmpty()) gearOffsets = poses
        write(item, poses)
    }

    val restored get() = pending.isEmpty()
    fun deployed(item: CabinItem, fallback: Boolean = false) = initial[item]?.isNotEmpty() ?: fallback

    fun restore(item: CabinItem, head: CabinPose): List<CabinPose>? =
        pending.remove(item)?.map { it.restoredAt(head) }

    fun observe(item: CabinItem, poses: List<CabinPose>, head: CabinPose, nowMs: Long, flush: Boolean = false) {
        if (poses.isNotEmpty() && poses.size != item.parts) return
        val before = last[item]
        if (before == null || before.size != poses.size) {
            if (item == CabinItem.GEAR && poses.isEmpty()) {
                gearOffsets = dirty[item]?.relative ?: gearOffsets
            }
            last[item] = poses
            dirty.remove(item)
            pending.remove(item)
            if (before != null || item !in initial || deployed(item) != poses.isNotEmpty()) {
                save(item, poses.map { it.relativeTo(head) })
            }
            return
        }
        if (poses.indices.any { !poses[it].unchanged(before[it]) }) {
            last[item] = poses
            dirty[item] = Adjustment(nowMs, poses.map { it.relativeTo(head) })
        }
        val changed = dirty[item] ?: return
        if (flush || nowMs - changed.lastMoveMs >= 10_000L) {
            save(item, changed.relative)
            dirty.remove(item)
        }
    }
}
