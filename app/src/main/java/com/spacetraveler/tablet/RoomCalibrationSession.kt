package com.spacetraveler.tablet

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.world.WorldAnchor
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.CabinItem
import com.spacetraveler.placement.CabinPose
import com.spacetraveler.placement.CabinPoseCodec
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.room.RoomCalibration
import com.spacetraveler.room.RoomReferenceSet
import com.spacetraveler.room.adapter.spatialDataGranted
import com.spacetraveler.room.RoomPose
import com.spacetraveler.room.roomRootPose
import com.spacetraveler.room.adapter.RoomMonitor
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class CalibrationStatus { IDLE, TRACKING, CHECKING, APPLIED, UNCHANGED, UNAVAILABLE }

/** One owner for the cabin Stage. The SDK camera and the player's physical movement are untouched. */
internal class RoomCalibrationSession(
    context: Context,
    private val monitor: RoomMonitor,
    private val frame: () -> StageToContentFrame?,
    private val cancelInput: () -> Unit,
    private val unavailable: () -> Unit,
    private val recallControls: (CabinPose) -> Unit,
) {
    private val prefs = context.getSharedPreferences("cabin_room_reference_v1", Context.MODE_PRIVATE)
    private var id = runCatching { UUID.fromString(prefs.getString("uuid", null)) }.getOrNull()
    private var reference = CabinPoseCodec.decode(CabinItem.CHART, prefs.getString("pose", null))
        ?.singleOrNull()?.let { RoomPose(it.point, it.rotation) }
    private val app = context.applicationContext
    private val state = RoomCalibration()
    private val savedRoomId = id

    init {
        val saved = id?.let { RoomReferenceSet.decode(it, prefs.getString("structure", null)) }.orEmpty()
        monitor.bindReferences(saved) { refs ->
            id?.let { prefs.edit().putString("structure", RoomReferenceSet.encode(it, refs)).apply() }
        }
    }
    private var tracking = false
    private var everTracked = false
    private var started = false
    private var foreground = false
    private var nextCheck = 0L
    private var createAfter = if (prefs.contains("uuid")) Long.MAX_VALUE else 0L
    private var initialWindow = true
    private var established = false
    private var lastStageAnchor: RoomPose? = null
    private var lastFrame: StageToContentFrame? = null
    private var head: HeadPose? = null
    private var lostAt = 0L
    private var deferredRecall = false
    private var nextFailureLog = 0L
    private var recallOnRecovery = false
    private var missed = 0
    private var meshOnly = false
    private var failedRecovery = false
    var status by mutableStateOf(CalibrationStatus.IDLE)
        private set
    val epoch get() = state.epoch
    val busy get() = state.pending
    val protected get() = busy || !tracking || !foreground || failedRecovery ||
        (prefs.contains("uuid") && !established)
    val anchored get() = established && id != null
    val recoveredSavedRoom get() = anchored && id == savedRoomId && !protected

    private fun log(line: String) = Log.i("SpaceTraveler", "[ROOM-CAL] epoch=$epoch $line")
    private fun now() = SystemClock.elapsedRealtime()

    fun request(reason: String, recall: Boolean = false) {
        if (reason == "manual" && busy) return
        if (!busy) cancelInput()
        state.request(now(), recall)
        status = if (tracking) CalibrationStatus.CHECKING else CalibrationStatus.TRACKING
        log("request=$reason tracking=$tracking recall=$recall")
    }

    fun meshResidual() {
        if (meshOnly && !busy) request("mesh-residual")
        else nextCheck = 0
    }

    fun observe(value: HeadPose?, nanos: Long) {
        head = value
        val valid = value != null
        if (tracking != valid) {
            tracking = valid
            log("hmdPoseValid=$valid")
            if (!valid) {
                lostAt = now()
                request("tracking-lost")
            } else if (everTracked) {
                request("tracking-restored", now() - lostAt > 400)
            }
            everTracked = everTracked || valid
        }
        if (value != null && monitor.referenceJump(value.positionM, value.forward, nanos)) {
            request("pose-jump", true)
        }
        if (lastFrame !== frame()) {
            lastFrame = frame()
            request("view-changed")
        }
        if (state.expired(now())) fail()
        if (deferredRecall && !busy && valid && foreground) recall()
    }

    /** Lifecycle cancellation closes the event listener. Neither pause nor Home destroys the disk anchor. */
    suspend fun run() = coroutineScope {
        foreground = true
        request(if (started) "resume" else "start", started)
        started = true
        val subscription = runCatching {
            WorldTrackingManager.subscribeAnchorUpdate { event ->
                val kind = event.event
                val uuid = event.anchor.anchorUUID
                if (kind == AnchorUpdate.Event.UPDATED || kind == AnchorUpdate.Event.REMOVED) {
                    launch {
                        if (uuid == id) {
                            // LOADED is generated by our own polls. UPDATED only advances the next check.
                            nextCheck = 0
                            if (kind == AnchorUpdate.Event.REMOVED) request("anchor-removed")
                        }
                    }
                }
            }
        }.onFailure { log("subscription unavailable=${it.message}") }.getOrNull()
        try {
            while (isActive) {
                val time = now()
                if (state.expired(time)) fail()
                val view = frame()
                if (view != null && tracking && (if (busy) state.due(time) else time >= nextCheck)) {
                    nextCheck = time + 800
                    check(view)
                }
                delay(if (busy) 50L else 100L)
            }
        } finally {
            foreground = false
            runCatching { subscription?.cancel() }
            state.finish()
            log("paused")
        }
    }

    private suspend fun check(view: StageToContentFrame) {
        val ticket = epoch
        val raw = view.contentFromStage() ?: return
        val stageAnchor = safeRead { loadOrCreate(raw, view) }
        if (epoch != ticket || !foreground || view !== frame() || !tracking) {
            log("discard anchor read epoch=$ticket")
            return
        }
        if (stageAnchor == null && id != null) {
            missed++
            if (missed == 3 && !busy && established && !meshOnly) request("anchor-lost")
            if (ticket != epoch) return
        } else missed = 0
        var source = "WorldAnchor"
        var candidate = reference?.let { ref -> stageAnchor?.let { roomRootPose(raw, it, ref) } }
        if (candidate == null && monitor.hasReferences && (busy || !established) && spatialDataGranted(app)) {
            val consensus = safeRead { monitor.recover() }
            if (ticket != epoch || view !== frame() || !tracking) {
                log("discard mesh read epoch=$ticket")
                return
            }
            if (consensus != null) {
                candidate = raw * consensus.pose
                source = "Mesh"
                if (busy) log("matched=${consensus.matched} accepted=${consensus.accepted}")
            }
        }
        if (state.expired(now())) return fail()
        if (candidate == null) {
            if (busy) state.confirm(ticket, now(), null, source)
            logFailure("reference unavailable")
            return
        }
        if (view.contentFromStage()?.near(raw, .003f, .15f) != true) {
            state.resetSamples()
            return
        }
        val stageChanged = stageAnchor != null && lastStageAnchor?.near(stageAnchor, .025f, 1f) == false
        if (!busy) {
            if (!established || state.drift(candidate) || stageChanged) {
                request("reference-change", state.drift(candidate) || stageChanged)
            }
            return
        }
        status = CalibrationStatus.CHECKING
        if (!state.confirm(ticket, now(), candidate, source)) return
        val apply = state.meaningful(candidate)
        val recall = state.recall || recallOnRecovery || stageChanged || (established && state.drift(candidate))
        val before = state.applied
        if (apply || view !== appliedView) {
            try {
                view.placeRoom(if (apply) candidate else before)
            } catch (failure: Exception) {
                log("placement rejected=${failure.message}")
                return fail()
            }
            appliedView = view
        }
        if (stageAnchor != null) lastStageAnchor = stageAnchor
        initialWindow = false
        established = true
        meshOnly = source == "Mesh"
        failedRecovery = false
        recallOnRecovery = false
        log("source=$source stable=3 ref=$reference stage=$stageAnchor deltaM=${before.p.distanceTo(candidate.p)} " +
            "degrees=${before.degreesTo(candidate)} root=$candidate applied=$apply elapsedMs=${now()-state.since}")
        state.finish(candidate)
        status = if (apply) CalibrationStatus.APPLIED else CalibrationStatus.UNCHANGED
        if (recall) recall()
    }

    private var appliedView: StageToContentFrame? = null

    private suspend fun <T> safeRead(block: suspend () -> T?): T? = try {
        withTimeoutOrNull(900) { block() }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        logFailure("provider=${error.message}")
        null
    }

    private fun logFailure(message: String) {
        if (now() < nextFailureLog) return
        nextFailureLog = now() + 15000
        log(message)
    }

    private suspend fun loadOrCreate(raw: RoomPose, view: StageToContentFrame): RoomPose? {
        if (id == null && initialWindow && now() >= createAfter && !monitor.running) {
            val eye = head ?: return null
            // An ambiguous timeout may leave an SDK anchor. Retry only an explicit failure
            // or a discarded anchor whose removal the SDK has confirmed.
            createAfter = Long.MAX_VALUE
            // Fixed point near the interaction area. Never create a substitute during recovery.
            val p = eye.positionM + eye.forward * .75f
            val expected = raw * RoomPose(p, FlightQuat.IDENTITY)
            val ticket = epoch
            val result = WorldTrackingManager.createAnchor(p.toVector3(), EulerAngles(0f, 0f, 0f), "CabinRoom")
            val anchor = (result as? WorldTrackingResult.Success)?.data
            if (anchor == null) {
                createAfter = now() + 1000L
                log("create failed $result")
                return null
            }
            if (ticket != epoch || !foreground || view !== frame() ||
                view.contentFromStage()?.near(raw, .003f, .15f) != true) {
                log("discard late creation epoch=$ticket")
                if (WorldTrackingManager.removeAnchor(anchor.anchorUUID) is WorldTrackingResult.Success) {
                    createAfter = now() + 1000L
                }
                return null
            }
            id = anchor.anchorUUID
            reference = expected
            prefs.edit().putString("uuid", id.toString()).putString("pose",
                CabinPoseCodec.encode(listOf(CabinPose(expected.p, expected.q)))).apply()
            log("created reference=$expected")
        }
        val original = id ?: return null
        val loaded = WorldTrackingManager.loadAnchor(arrayOf(original))
        val anchor = (loaded as? WorldTrackingResult.Success)?.data?.singleOrNull {
            it.anchorUUID == original
        } ?: return null
        return anchor.validPose()
    }

    private fun WorldAnchor.validPose(): RoomPose? {
        val t = transform ?: return null
        val q = t.quaternion ?: return null
        val p = t.position?.toVec3() ?: return null
        val result = RoomPose.checked(p, FlightQuat(q.x, q.y, q.z, q.w)) ?: return null
        // No per-axis validity bits in 6.2.8. A sudden exact SDK default needs corroboration.
        return result.takeUnless { it.near(RoomPose.Identity, 0f, 0f) &&
            (lastStageAnchor ?: reference)?.near(RoomPose.Identity, .025f, 1f) == false }
    }

    private fun fail() {
        val recall = state.recall
        recallOnRecovery = recallOnRecovery || recall
        if (tracking && frame() != null) initialWindow = false
        failedRecovery = established || failedRecovery || prefs.contains("uuid")
        log("timeout tracking=$tracking keepLast=true elapsedMs=${now() - state.since}")
        state.finish()
        established = false
        status = CalibrationStatus.UNAVAILABLE
        if (failedRecovery || !tracking) unavailable()
        nextCheck = now() + 800
        if (recall) recall()
    }

    private fun recall() {
        val pose = head
        val mapping = frame()?.roomFromStage()
        deferredRecall = pose == null || mapping == null
        if (pose == null || mapping == null) return
        val player = mapping * RoomPose(pose.positionM, pose.rotation)
        recallControls(CabinPose(player.p, player.q))
    }
}
