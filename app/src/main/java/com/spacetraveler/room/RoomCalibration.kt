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
    private var firstStage: RoomPose? = null
    private var committedStage: RoomPose? = null
    private var sampledStage: RoomPose? = null
    private var resetAcrossSamples = false
    private var firstAt = 0L
    private var lastAt = 0L
    private var samples = 0
    private var source = ""

    var nextCheck = 0L
    private var lastPosition: Vec3? = null
    private var lastForward: Vec3? = null
    private var lastFrameNanos = 0L

    /** Motion can advance an idle poll. It never starts a calibration or arms a controls recall. */
    fun observeHead(position: Vec3, forward: Vec3, nanos: Long) {
        val p = lastPosition
        val f = lastForward
        val dt = nanos - lastFrameNanos
        lastPosition = position
        lastForward = forward
        lastFrameNanos = nanos
        if (!pending && p != null && f != null && dt in 1L..150_000_000L &&
            ((p - position).lengthSquared() > .20f * .20f || Vec3.dot(f, forward) < .94f)
        ) nextCheck = 0L
    }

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
        firstStage = null
        sampledStage = null
        resetAcrossSamples = false
        samples = 0
    }

    fun expired(now: Long) = pending && now - since >= 5000
    fun due(now: Long) = pending && !expired(now) && now - lastAt >= 100L
    fun drift(pose: RoomPose) = !applied.near(pose, .025f, 1f)
    fun meaningful(pose: RoomPose) = !applied.near(pose, .003f, .15f)

    // T_from_R is measured from the physical reference, independently of the player's head
    // and of any compensating offset the SDK already applied to content.
    fun stageChanged(stageFromRoom: RoomPose) = committedStage?.near(stageFromRoom, .025f, 1f) == false

    fun confirm(
        ticket: Long, now: Long, value: RoomPose?, from: String,
        stageFromRoom: RoomPose? = value,
    ): Boolean {
        if (ticket != epoch || !due(now)) return false
        lastAt = now
        if (value == null || RoomPose.checked(value.p, value.q) == null ||
            stageFromRoom == null || RoomPose.checked(stageFromRoom.p, stageFromRoom.q) == null
        ) {
            resetSamples()
            return false
        }
        // Centimetre-scale localization corrections should move the room root alone.
        // Require the discontinuity on every sample, compared with the last committed frame.
        val reset = committedStage?.near(stageFromRoom, .20f, 20f) == false
        sampledStage = stageFromRoom
        if (source != from || first?.near(value, .012f, .6f) != true ||
            firstStage?.near(stageFromRoom, .012f, .6f) != true
        ) {
            source = from
            first = value
            firstStage = stageFromRoom
            resetAcrossSamples = reset
            firstAt = now
            samples = 1
            return false
        }
        resetAcrossSamples = resetAcrossSamples && reset
        samples++
        return samples >= 3 && now - firstAt >= 180L
    }

    /** Return a one-shot controls recall only after the scene accepted a stable calibration. */
    fun finish(pose: RoomPose? = null): Boolean {
        val accepted = pose != null && pending && samples >= 3
        val recallNow = accepted && (recall || resetAcrossSamples)
        if (accepted) committedStage = sampledStage
        if (pose != null && meaningful(pose)) applied = pose
        epoch++
        pending = false
        recall = false
        resetSamples()
        return recallNow
    }
}
