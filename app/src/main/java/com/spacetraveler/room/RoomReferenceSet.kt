package com.spacetraveler.room

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.util.UUID

/** Only structural signatures and R_from_mesh, tied to the original WorldAnchor. */
internal data class RoomReference(val id: UUID, val label: String, val geometry: Long, val pose: RoomPose)

internal object RoomReferenceSet {
    private val structural = setOf("WALL", "FLOOR", "CEILING")
    /** 只有结构标签才可能成为定位参考。混合标签交给原流程判定主语义。 */
    fun <T> couldBeStructural(labels: List<T>, name: (T) -> String): Boolean =
        labels.any { name(it) in structural }

    fun select(samples: List<RoomReference>) =
        samples.filter { it.label in structural }.distinctBy { it.id }.take(96)

    fun encode(owner: UUID, refs: List<RoomReference>) = buildString {
        append(owner)
        for (r in select(refs)) {
            val (p, q) = r.pose
            append('\n')
            append(listOf(r.id, r.label, r.geometry, p.x, p.y, p.z, q.x, q.y, q.z, q.w).joinToString(","))
        }
    }

    fun decode(owner: UUID, text: String?): List<RoomReference> {
        if (text == null || text.length > 32768) return emptyList()
        val lines = text.lines()
        if (lines.first() != owner.toString() || lines.size !in 4..97) return emptyList()
        return runCatching {
            val rows = lines.drop(1).map { row ->
                val f = row.split(',')
                require(f.size == 10)
                val p = Vec3(f[3].toFloat(), f[4].toFloat(), f[5].toFloat())
                val q = FlightQuat(f[6].toFloat(), f[7].toFloat(), f[8].toFloat(), f[9].toFloat())
                RoomReference(UUID.fromString(f[0]), f[1], f[2].toLong(), requireNotNull(RoomPose.checked(p, q)))
            }
            select(rows).also { require(it.size == rows.size) }
        }.getOrDefault(emptyList())
    }

    fun locate(refs: List<RoomReference>, observations: List<RoomReference>, allowRekey: Boolean): RoomConsensus? {
        if (refs.size < 3) return null
        val byId = refs.associateBy { it.id }
        val live = observations.distinctBy { it.id }
        val matches = live.mapNotNull { current ->
            val ref = byId[current.id] ?: return@mapNotNull null
            if (ref.geometry != current.geometry || ref.label != current.label) return@mapNotNull null
            current.pose * ref.pose.inverse()
        }
        if (matches.size >= 3 || !allowRekey) return meshConsensus(matches)
        // A simulated room may regenerate entity IDs on reboot. Require unique, identical
        // local geometry across most of the saved structure. Never use this shortcut on hardware.
        val fixed = refs.groupBy { it.label to it.geometry }
        val pairs = live.groupBy { it.label to it.geometry }.mapNotNull { (key, list) ->
            val ref = fixed[key]?.singleOrNull() ?: return@mapNotNull null
            val sample = list.singleOrNull() ?: return@mapNotNull null
            sample.pose * ref.pose.inverse()
        }
        // PICO's simulated flat can expose exactly one mesh per structural label.
        // For a three-piece map require all three, including a wall and a horizontal
        // surface, with no extra structural geometry in the current room.
        if (refs.size == 3) {
            if (select(live).size != 3 || refs.none { it.label == "WALL" } ||
                refs.none { it.label == "FLOOR" || it.label == "CEILING" }) return null
            return meshConsensus(pairs)
        }
        return meshConsensus(pairs)?.takeIf { it.accepted >= 4 && it.accepted * 3 >= refs.size * 2 }
    }
}
