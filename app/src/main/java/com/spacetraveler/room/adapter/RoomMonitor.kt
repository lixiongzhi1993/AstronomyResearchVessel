package com.spacetraveler.room.adapter

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.room.RoomPose
import com.spacetraveler.room.RoomConsensus
import com.spacetraveler.room.RoomReference
import com.spacetraveler.room.RoomReferenceSet
import com.spacetraveler.room.RoomMeshRefresh
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.spacetraveler.platform.EmulatorRuntime
import com.spacetraveler.platform.DiagnosticsGate
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.room.CHANGE_MS
import com.spacetraveler.room.MountedWindow
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.RoomScanOutcome
import com.spacetraveler.room.StableObservations
import com.spacetraveler.room.StableRoom
import com.spacetraveler.room.hasHostableWall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One serial poller per Stage. Neither a failed read nor time spent suspended
 * constitutes evidence that something disappeared. */
internal class RoomMonitor {
    private var permissionAttempt: Int? = null
    private var matchedMesh = false
    private var stable: StableRoom? = null
    private var published: RoomScan? = null
    private var tracked: StableObservations<MeshSample>? = null
    var anchors: List<RoomMesh> = emptyList()
        private set
    val running get() = stable != null
    private var applied: List<RoomMesh> = emptyList()
    private var retryMs = 0L
    val needsRefresh get() = applied !== anchors && SystemClock.elapsedRealtime() >= retryMs
    fun applied(snapshot: List<RoomMesh>, success: Boolean) {
        if (success) applied = snapshot else retryMs = SystemClock.elapsedRealtime() + 5000L
    }

    // Fixed references only from a published snapshot, never from the current candidate scan.
    private var references = emptyList<RoomReference>()
    private var saveReferences: ((List<RoomReference>) -> Unit)? = null
    private var recoveryStarted = false
    private var nextRecoveryLog = 0L

    fun bindReferences(saved: List<RoomReference>, save: (List<RoomReference>) -> Unit) {
        references = saved
        saveReferences = save
    }

    private fun MeshSample.reference() = RoomReference(id, semantic, geometry, anchor.pose)

    private fun remember(samples: List<MeshSample>) {
        if (hasReferences) return
        references = RoomReferenceSet.select(samples.map { it.reference() })
        if (hasReferences) {
            saveReferences?.invoke(references)
            Log.i("SpaceTraveler", "[ROOM-CAL] saved structure count=${references.size}")
        }
    }

    private fun consensus(samples: List<MeshSample>, baseline: List<RoomReference>): RoomConsensus? =
        RoomReferenceSet.locate(baseline, samples.map { it.reference() }, EmulatorRuntime.isEmulator())

    /** Recovery only. Do not run a second continuous geometry poller. */
    val hasReferences get() = references.size >= 3

    suspend fun recover(): RoomConsensus? {
        if (references.size < 3) return null
        val baseline = references
        // At cold start watch() waits for a trustworthy mapping before starting a scan.
        if (!recoveryStarted && !running) {
            MeshTrackingManager.start()
            recoveryStarted = true
        }
        val raw = MeshTrackingManager.loadAllAnchors()
        val recovered = withContext(Dispatchers.Default) {
            // 这里只做定位。重复 ID 需要保留原来的顺序与去重规则，完整房间扫描始终读全部网格。
            val unique = raw.distinctBy { it.anchorUUID }.size == raw.size
            val live = raw.mapNotNull { it.snapshot(RoomPose.Identity, structuralOnly = unique)?.let(::meshSample) }
            val result = consensus(live, baseline)
            val now = SystemClock.elapsedRealtime()
            if (now >= nextRecoveryLog) {
                nextRecoveryLog = now + 15000L
                val refs = RoomReferenceSet.select(live.map { it.reference() })
                val ids = refs.count { r -> baseline.any { it.id == r.id } }
                val same = refs.count { r -> baseline.any { it.geometry == r.geometry && it.label == r.label } }
                Log.i("SpaceTraveler", "[ROOM-CAL] structural saved=${baseline.map { it.label }} " +
                    "live=${refs.map { it.label }} ids=$ids equal=$same accepted=${result?.accepted ?: 0}")
            }
            result
        }
        matchedMesh = recovered != null
        return recovered
    }

    /** Explicit rescan only. A recenter keeps all stable room-local observations. */
    fun invalidateStable() {
        recoveryStarted = false
        matchedMesh = false
        stable = null
        published = null
        tracked = null
        anchors = emptyList()
        applied = emptyList()
    }

    suspend fun watch(
        context: Context, request: Int, viewer: () -> Vec3,
        holdingWindow: () -> Boolean, mountedWindows: () -> List<MountedWindow>,
        mapping: () -> RoomPose?, epoch: () -> Long, onResidual: () -> Unit,
        publish: (RoomScanOutcome) -> Unit,
    ) = MeshUpdates().use { updates ->
        val diagnostics = DiagnosticsGate.isEnabled(context)
        var requested = true
        var lastSample = 0L
        var previous: MeshRead? = null
        var previousEpoch = -1L
        while (true) {
            val started = SystemClock.elapsedRealtime()
            try {
                val ticket = epoch()
                if (previousEpoch != ticket) {
                    previous = null
                    previousEpoch = ticket
                    interrupt()
                }
                // A missing permission may itself prevent localization. Never wait for a
                // mapping before offering the existing permission dialog / explicit retry.
                if (!spatialDataGranted(context)) {
                    updates.close()
                    previous = null
                    interrupt()
                    if (requested && permissionAttempt != request) {
                        permissionAttempt = request
                        if (awaitSpatialDataPermission(context)) continue
                    }
                    if (requested) publish(RoomScanOutcome.denied("空间数据权限未授予"))
                    requested = false
                    delay(2000)
                    continue
                }
                // 先订阅再开网格跟踪。订阅不可用时仍按原频率全量读取。
                updates.subscribe()
                val frame = mapping()
                if (frame == null) {
                    previous = null
                    interrupt()
                    delay(150)
                    continue
                }
                fun stale(): Boolean {
                    val invalid = epoch() != ticket || mapping()?.near(frame, .003f, .15f) != true
                    if (invalid) {
                        previous = null
                        Log.i("SpaceTraveler", "[ROOM-CAL] discard scan epoch=$ticket")
                    }
                    return invalid
                }
                if (stable == null) {
                    previous = null
                    var first = emptyList<RoomMesh>()
                    val outcome = loadRoomScan(context, viewer = viewer, mapping = frame,
                        meshAlreadyTracked = matchedMesh) { first = it }
                    if (stale()) continue
                    if (outcome.scan != null && stable == null) {
                        val baseline = references
                        val (samples, residual) = withContext(Dispatchers.Default) {
                            val raw = first.mapNotNull(::meshSample)
                            raw to consensus(raw, baseline)
                        }
                        if (stale()) continue
                        if (residual != null && !residual.pose.near(RoomPose.Identity, .04f, 2f)) {
                            onResidual()
                            delay(1000)
                            continue
                        }
                        remember(samples)
                        tracked = StableObservations(samples,
                            { a, b -> if (a.id == b.id) 0f else null },
                            { a, b -> a.similar(b) },
                            // SDK 锚点可能覆盖整屋。局部保护由 StableRoom 按真窗轮廓维护。
                            { if (it.isWall) 0L else CHANGE_MS })
                        anchors = samples.map { it.anchor }
                        stable = StableRoom(outcome.scan)
                        published = outcome.scan
                    }
                    publish(outcome)
                } else {
                    val currentRoom = stable ?: continue
                    val eye = viewer()
                    val readTicket = updates.refresh.ticket
                    val watching = updates.tracking
                    val pending = currentRoom.hasPendingChanges || tracked?.hasPendingChanges == true
                    val heldAtStart = holdingWindow()
                    val reused = previous?.takeIf { prior ->
                        prior.samples.isNotEmpty() && prior.frame.near(frame, .003f, .15f) &&
                            prior.viewer.distanceTo(eye) < .01f &&
                            updates.refresh.canReuse(
                                prior.ticket, started - prior.started, watching, heldAtStart, pending,
                            )
                    }
                    // SDK 完成回调仍可能占用主线程。保留原先的请求线程，只把自有几何转换交给后台。
                    val meshes = if (reused != null) null else {
                        val loaded = MeshTrackingManager.loadAllAnchors()
                        withContext(Dispatchers.Default) { loaded.mapNotNull { it.snapshot(frame) } }
                    }
                    if (diagnostics) {
                        Log.i("SpaceTraveler", "ROOM-READ: start=$started full=${meshes != null} " +
                            "ms=${SystemClock.elapsedRealtime() - started} revision=$readTicket " +
                            "watching=$watching pending=$pending held=$heldAtStart")
                    }
                    if (stale()) continue
                    // 平面和网格是两个来源。天花板、水平面及平面退路仍逐秒读取。
                    val planes = try {
                        PlaneTrackingManager.loadAllAnchors().toList()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        if (meshes != null && meshes.isEmpty()) throw failure
                        emptyList()
                    }
                    val baseline = references
                    val (scan, read, residual) = withContext(Dispatchers.Default) {
                        val snapshot = reused ?: run {
                            val fresh = checkNotNull(meshes)
                            val samples = fresh.mapNotNull(::meshSample)
                            val matching = previous?.takeIf { it.matches(samples, eye) }
                            val scan = matching?.scan ?: RoomScan.fromMesh(fresh, eye, verbose = false)
                            // 保留首次三角形采样的眼位，避免小位移累积后仍误判为静止。
                            MeshRead(samples, matching?.viewer ?: eye, scan, frame, readTicket, started)
                        }
                        val mesh = snapshot.scan
                        val walls = if (mesh.hasHostableWall()) mesh else RoomScan.fromSense(planes, eye, frame)
                        val horizontal = (mesh.horizontalSurfaces + RoomScan.horizontalSurfacesFromPlanes(planes, frame))
                            .distinctBy { it.kind }
                        Triple(walls.copy(horizontalSurfaces = horizontal), snapshot, consensus(snapshot.samples, baseline))
                    }
                    if (stable !== currentRoom || stale()) {
                        previous = null
                        continue
                    }
                    // 后台分析时若开始持窗或收到更新，丢弃复用结果，立即重新采样。
                    if (reused != null && (read.ticket != updates.refresh.ticket || holdingWindow() || !updates.tracking)) {
                        previous = null
                        continue
                    }
                    // A rigid residual across unchanged walls is evidence of a stale SDK mesh frame.
                    if (residual != null && !residual.pose.near(RoomPose.Identity, .04f, 2f)) {
                        previous = null
                        interrupt()
                        onResidual()
                        delay(1000)
                        continue
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (lastSample == 0L || now - lastSample > 4000L) interrupt()
                    val holding = holdingWindow()
                    val mounted = mountedWindows()
                    // Commit stable observations atomically after the final epoch check.
                    val changed = currentRoom.update(scan, now, holding, mounted)
                    if (tracked?.update(read.samples, now) { holding && it.isWall } == true) {
                        anchors = tracked!!.current.map { it.anchor }
                        remember(tracked!!.current)
                    }
                    if (changed != null) published = changed
                    if (holding) Log.i("SpaceTraveler", "ROOM-SCAN: 持窗 采样起点=$started " +
                        "墙片=${scan.walls.size} 支撑点=${scan.walls.sumOf { it.supportPoints.size }} " +
                        "更新=${changed != null} 耗时=${SystemClock.elapsedRealtime() - started}ms")
                    if (requested || changed != null) published?.let { publish(RoomScanOutcome.ready(it)) }
                    // 版本若已变化，下一轮会重新读取，只能在比对完整几何后复用三角形采样。
                    previous = read.takeIf { watching && updates.tracking }
                }
                requested = false
                lastSample = SystemClock.elapsedRealtime()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                previous = null
                interrupt()
                Log.w("SpaceTraveler", "ROOM-SCAN: 扫描失败，保留已确认的环境并重试", failure)
            }
            // 抓握时按采样起点计时，避免扫描耗时叠加到每秒刷新间隔。始终串行读取。
            val elapsed = SystemClock.elapsedRealtime() - started
            delay(if (holdingWindow()) (1000L - elapsed).coerceAtLeast(1L) else 1000L)
        }
    }

    private fun interrupt() {
        stable?.interrupt()
        tracked?.interrupt()
    }
}

/** 每个 RESUMED 周期单独订阅。不保留 SDK 对象，不在事件回调中读取或修改场景。 */
private class MeshUpdates : AutoCloseable {
    val refresh = RoomMeshRefresh()
    private var unsubscribe: (() -> Unit)? = null
    private var attempted = false
    /** 状态查询异常也退回全量路径，不能让优化阻塞原有平面退路。 */
    val tracking get() = unsubscribe != null && runCatching {
        MeshTrackingManager.state == TrackingState.RUNNING
    }.getOrDefault(false)

    /** LOADED 是全量读取自身的回执，不能因此触发下一轮读取。 */
    fun subscribe() {
        if (attempted) return
        attempted = true
        try {
            val subscription = MeshTrackingManager.subscribeAnchorUpdate { update ->
                if (update.event != AnchorUpdate.Event.LOADED) refresh.invalidate()
            }
            unsubscribe = { subscription.cancel() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("SpaceTraveler", "ROOM-SCAN: 网格通知不可用，保持逐秒全量扫描", failure)
        }
    }

    override fun close() {
        attempted = false
        val cancel = unsubscribe ?: return
        unsubscribe = null
        runCatching { cancel() }.onFailure { Log.w("SpaceTraveler", "ROOM-SCAN: 取消网格订阅失败", it) }
    }
}

/** 仅保存自有网格和该次真实读取的版本、时刻与坐标变换。 */
private class MeshRead(
    val samples: List<MeshSample>, val viewer: Vec3, val scan: RoomScan,
    val frame: RoomPose, val ticket: Long, val started: Long,
) {
    fun matches(current: List<MeshSample>, eye: Vec3): Boolean =
        viewer.distanceTo(eye) < .01f && samples.size == current.size && samples.indices.all {
            val old = samples[it]
            val new = current[it]
            old.id == new.id && old.semantic == new.semantic && old.geometry == new.geometry &&
                old.position == new.position && old.right == new.right && old.up == new.up &&
                old.min == new.min && old.max == new.max
        }
}

// Position alone misses meshes reconstructed directly in world coordinates. Track
// local bounds too, and transformed basis vectors for rotations about the centroid.
private data class MeshSample(
    val anchor: RoomMesh, val semantic: String, val position: Vec3,
    val right: Vec3, val up: Vec3, val min: Vec3, val max: Vec3, val geometry: Long,
) {
    val id = anchor.anchorUUID
    val isWall = semantic == "WALL"
    fun similar(other: MeshSample): Boolean = semantic == other.semantic &&
        (!isWall || geometry == other.geometry) &&
        near(position, other.position) && near(right, other.right) && near(up, other.up) &&
        near(min, other.min) && near(max, other.max)
    private fun near(a: Vec3, b: Vec3) = (a - b).lengthSquared() <= .025f * .025f
}

private fun meshSample(anchor: RoomMesh): MeshSample? {
    val position = anchor.position
    val q = anchor.quaternion
    val scale = anchor.scale
    val vertices = anchor.vertices
    var x0 = Float.POSITIVE_INFINITY
    var y0 = Float.POSITIVE_INFINITY
    var z0 = Float.POSITIVE_INFINITY
    var x1 = Float.NEGATIVE_INFINITY
    var y1 = Float.NEGATIVE_INFINITY
    var z1 = Float.NEGATIVE_INFINITY
    val semantic = anchor.dominantSemantic()
    var geometry = vertices.size.toLong()
    geometry = geometry * 31 + scale.x.toBits()
    geometry = geometry * 31 + scale.y.toBits()
    geometry = geometry * 31 + scale.z.toBits()
    anchor.indices.forEach { geometry = geometry * 31 + it }
    for (p in vertices) {
        geometry = geometry * 31 + p.x.toBits()
        geometry = geometry * 31 + p.y.toBits()
        geometry = geometry * 31 + p.z.toBits()
        x0 = minOf(p.x, x0)
        y0 = minOf(p.y, y0)
        z0 = minOf(p.z, z0)
        x1 = maxOf(p.x, x1)
        y1 = maxOf(p.y, y1)
        z1 = maxOf(p.z, z1)
    }
    return MeshSample(anchor, semantic, position.toVec3(),
        q.rotateVector(Vector3(1f, 0f, 0f)).toVec3(), q.rotateVector(Vector3.UP).toVec3(),
        Vec3(x0 * scale.x, y0 * scale.y, z0 * scale.z), Vec3(x1 * scale.x, y1 * scale.y, z1 * scale.z),
        geometry)
}
