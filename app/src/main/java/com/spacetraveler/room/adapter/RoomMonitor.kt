package com.spacetraveler.room.adapter

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.room.CHANGE_MS
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.RoomScanOutcome
import com.spacetraveler.room.StableObservations
import com.spacetraveler.room.StableRoom
import com.spacetraveler.room.WALL_REMOVAL_MS
import com.spacetraveler.room.hasHostableWall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One serial poller per Stage. Neither a failed read nor time spent suspended
 * constitutes evidence that something disappeared. */
internal class RoomMonitor {
    private var permissionAttempt: Int? = null
    private var stable: StableRoom? = null
    private var published: RoomScan? = null
    private var tracked: StableObservations<MeshSample>? = null
    var anchors: List<MeshAnchor> = emptyList()
        private set
    val running get() = stable != null
    private var applied: List<MeshAnchor> = emptyList()
    private var retryMs = 0L
    val needsRefresh get() = applied !== anchors && SystemClock.elapsedRealtime() >= retryMs
    fun applied(snapshot: List<MeshAnchor>, success: Boolean) {
        if (success) applied = snapshot else retryMs = SystemClock.elapsedRealtime() + 5000L
    }

    private var lastPosition: Vec3? = null
    private var lastForward: Vec3? = null
    private var lastFrame = 0L

    // The bundled tracking provider exposes poses, without a recenter callback.
    // A jump only requests another observation. It never bypasses confirmation.
    fun referenceJump(position: Vec3, forward: Vec3, now: Long): Boolean {
        val p = lastPosition
        val f = lastForward
        val elapsed = now - lastFrame
        lastPosition = position
        lastForward = forward
        lastFrame = now
        return p != null && f != null && elapsed in 1L..150_000_000L &&
            ((p - position).lengthSquared() > .20f * .20f || Vec3.dot(f, forward) < .94f)
    }

    /**
     * 丢弃已确认的稳定房间缓存，迫使下一次 [watch] 走完整首次扫描。
     *
     * 系统回正（长按 Home）后 Stage 坐标系原点会变，旧网格原本的坐标已失效；
     * 只靠轮询增量更新会把旧墙留在原地，所以必须清空 stable / published / tracked
     * 并重新从空间数据读取完整 mesh 与平面（包括墙壁）。
     */
    fun invalidateStable() {
        stable = null
        published = null
        tracked = null
        anchors = emptyList()
        applied = emptyList()
    }

    suspend fun watch(context: Context, request: Int, viewer: () -> Vec3, publish: (RoomScanOutcome) -> Unit) {
        var requested = true
        var lastSample = 0L
        while (true) {
            try {
                val granted = spatialDataGranted(context)
                if (!granted) {
                    interrupt()
                    // 系统权限框会暂停 Activity。恢复轮询时仅显式重试才再次弹窗。
                    if (!requested || permissionAttempt == request) {
                        if (requested) publish(RoomScanOutcome.denied("空间数据权限未授予"))
                        requested = false
                        delay(2000)
                        continue
                    }
                    permissionAttempt = request
                }
                if (stable == null || !granted) {
                    var first = emptyList<MeshAnchor>()
                    val outcome = loadRoomScan(context, viewer = viewer) { first = it }
                    if (outcome.scan != null && stable == null) {
                        val samples = withContext(Dispatchers.Default) { first.mapNotNull(::meshSample) }
                        tracked = StableObservations(samples,
                            { a, b -> if (a.id == b.id) 0f else null },
                            { a, b -> a.similar(b) },
                            { if (it.semantic == "WALL") WALL_REMOVAL_MS else CHANGE_MS })
                        anchors = samples.map { it.anchor }
                        stable = StableRoom(outcome.scan)
                        published = outcome.scan
                    }
                    publish(outcome)
                } else {
                    val eye = viewer()
                    val meshes = MeshTrackingManager.loadAllAnchors().toList()
                    val planes = try {
                        PlaneTrackingManager.loadAllAnchors().toList()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        if (meshes.isEmpty()) throw failure
                        emptyList()
                    }
                    val (scan, samples) = withContext(Dispatchers.Default) {
                        val mesh = RoomScan.fromMesh(meshes, eye, verbose = false)
                        val walls = if (mesh.hasHostableWall()) mesh else RoomScan.fromSense(planes, eye)
                        val horizontal = (mesh.horizontalSurfaces + RoomScan.horizontalSurfacesFromPlanes(planes))
                            .distinctBy { it.kind }
                        walls.copy(horizontalSurfaces = horizontal) to meshes.mapNotNull(::meshSample)
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (lastSample == 0L || now - lastSample > 4000L) interrupt()
                    val changed = stable?.update(scan, now)
                    if (tracked?.update(samples, now) == true) anchors = tracked!!.current.map { it.anchor }
                    if (changed != null) published = changed
                    if (requested || changed != null) published?.let { publish(RoomScanOutcome.ready(it)) }
                }
                requested = false
                lastSample = SystemClock.elapsedRealtime()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                interrupt()
                Log.w("SpaceTraveler", "ROOM-SCAN: 扫描失败，保留已确认的环境并重试", failure)
            }
            delay(1000)
        }
    }

    private fun interrupt() {
        stable?.interrupt()
        tracked?.interrupt()
    }
}

// Position alone misses meshes reconstructed directly in world coordinates. Track
// local bounds too, and transformed basis vectors for rotations about the centroid.
private data class MeshSample(
    val anchor: MeshAnchor, val semantic: String, val position: Vec3,
    val right: Vec3, val up: Vec3, val min: Vec3, val max: Vec3,
) {
    val id = anchor.anchorUUID
    fun similar(other: MeshSample): Boolean = semantic == other.semantic &&
        near(position, other.position) && near(right, other.right) && near(up, other.up) &&
        near(min, other.min) && near(max, other.max)
    private fun near(a: Vec3, b: Vec3) = (a - b).lengthSquared() <= .025f * .025f
}

private fun meshSample(anchor: MeshAnchor): MeshSample? {
    val transform = anchor.transform ?: return null
    val position = transform.position ?: return null
    val q = transform.quaternion ?: return null
    val scale = transform.scale ?: Vector3.ONE
    val vertices = anchor.vertices ?: return null
    if (vertices.isEmpty()) return null
    var x0 = Float.POSITIVE_INFINITY
    var y0 = Float.POSITIVE_INFINITY
    var z0 = Float.POSITIVE_INFINITY
    var x1 = Float.NEGATIVE_INFINITY
    var y1 = Float.NEGATIVE_INFINITY
    var z1 = Float.NEGATIVE_INFINITY
    for (p in vertices) {
        x0 = minOf(p.x, x0)
        y0 = minOf(p.y, y0)
        z0 = minOf(p.z, z0)
        x1 = maxOf(p.x, x1)
        y1 = maxOf(p.y, y1)
        z1 = maxOf(p.z, z1)
    }
    return MeshSample(anchor, anchor.dominantSemantic(), position.toVec3(),
        q.rotateVector(Vector3(1f, 0f, 0f)).toVec3(), q.rotateVector(Vector3.UP).toVec3(),
        Vec3(x0 * scale.x, y0 * scale.y, z0 * scale.z), Vec3(x1 * scale.x, y1 * scale.y, z1 * scale.z))
}
