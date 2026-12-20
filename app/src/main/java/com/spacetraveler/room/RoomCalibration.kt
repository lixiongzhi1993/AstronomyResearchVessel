package com.spacetraveler.room

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** A_from_B maps B-local metres into A. Composition uses column vectors, rightmost first. */
internal data class RoomPose(val p: Vec3, val q: FlightQuat) {
    fun point(v: Vec3) = p + q.rotate(v)
    operator fun times(b: RoomPose) = RoomPose(point(b.p), (q * b.q).normalized())
    fun inverse() = q.conjugate().let { RoomPose(it.rotate(-p), it) }

    fun degreesTo(b: RoomPose): Float {
        val r = q.conjugate() * b.q
        return 114.59156f * atan2(sqrt(r.x*r.x + r.y*r.y + r.z*r.z), abs(r.w))
    }

    fun near(b: RoomPose, metres: Float, degrees: Float) =
        p.distanceTo(b.p) <= metres && degreesTo(b) <= degrees

    companion object {
        val Identity = RoomPose(Vec3.ZERO, FlightQuat.IDENTITY)

        fun checked(p: Vec3, q: FlightQuat, valid: Boolean = true): RoomPose? {
            if (!valid || !p.lengthSquared().isFinite() || q.length() !in .99f..1.01f) return null
            return RoomPose(p, q.normalized())
        }
    }
}

/** Absolute C_from_R. The neutral SDK probe must not include the previous correction. */
internal fun roomRootPose(contentFromStage: RoomPose, stageFromAnchor: RoomPose, roomFromAnchor: RoomPose) =
    contentFromStage * stageFromAnchor * roomFromAnchor.inverse()

/** Only compare matching, unchanged structural blocks. Reject ambiguous clusters. */
internal data class RoomConsensus(val pose: RoomPose, val matched: Int, val accepted: Int)

internal fun meshConsensus(candidates: List<RoomPose>): RoomConsensus? {
    if (candidates.size < 3) return null
    val counts = candidates.map { a -> candidates.count { b -> a.near(b, .025f, 1f) } }
    val max = counts.max()
    if (max < 3 || max * 3 < candidates.size * 2) return null
    val best = candidates[counts.indexOf(max)]
    return RoomConsensus(best, candidates.size, max)
}

/** One serial calibration at a time. A ticket is invalidated even by an overlapping request. */
internal class RoomCalibration {
    var epoch = 0L
        private set
    var since = 0L
        private set
    var pending = false
        private set
    var recall = false
        private set
    var applied = RoomPose.Identity
        private set
    private var first: RoomPose? = null
    private var firstAt = 0L
    private var lastAt = 0L
    private var samples = 0
    private var source = ""

    fun request(now: Long, recallControls: Boolean = false) {
        epoch++
        if (!pending) since = now
        pending = true
        recall = recall || recallControls
        resetSamples()
        lastAt = now + 150L
    }

    fun resetSamples() {
        first = null
        samples = 0
    }

    fun expired(now: Long) = pending && now - since >= 5000
    fun due(now: Long) = pending && !expired(now) && now - lastAt >= 100L
    fun drift(pose: RoomPose) = !applied.near(pose, .025f, 1f)
    fun meaningful(pose: RoomPose) = !applied.near(pose, .003f, .15f)

    fun confirm(ticket: Long, now: Long, value: RoomPose?, from: String): Boolean {
        if (ticket != epoch || !due(now)) return false
        lastAt = now
        if (value == null || RoomPose.checked(value.p, value.q) == null) {
            resetSamples()
            return false
        }
        if (source != from || first?.near(value, .012f, .6f) != true) {
            source = from
            first = value
            firstAt = now
            samples = 1
            return false
        }
        samples++
        return samples >= 3 && now - firstAt >= 180L
    }

    fun finish(pose: RoomPose? = null) {
        if (pose != null && meaningful(pose)) applied = pose
        epoch++
        pending = false
        recall = false
        resetSamples()
    }
}
