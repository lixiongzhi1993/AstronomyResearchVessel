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

    suspend fun watch(
        context: Context, request: Int, viewer: () -> Vec3,
        holdingWindow: () -> Boolean, mountedWindows: () -> List<MountedWindow>,
        publish: (RoomScanOutcome) -> Unit,
    ) {
        var requested = true
        var lastSample = 0L
        var previous: MeshRead? = null
        while (true) {
            val started = SystemClock.elapsedRealtime()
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
                    previous = null
                    var first = emptyList<MeshAnchor>()
                    val outcome = loadRoomScan(context, viewer = viewer) { first = it }
                    if (outcome.scan != null && stable == null) {
                        val samples = withContext(Dispatchers.Default) { first.mapNotNull(::meshSample) }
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
                        // 每轮都读全部锚点。只有观察位置与网格内容均未改变时才复用上次的三角形采样。
                        val raw = meshes.mapNotNull(::meshSample)
                        val mesh = previous?.takeIf { it.matches(raw, eye) }?.scan
                            ?: RoomScan.fromMesh(meshes, eye, verbose = false).also {
                                previous = MeshRead(raw, eye, it)
                            }
                        val walls = if (mesh.hasHostableWall()) mesh else RoomScan.fromSense(planes, eye)
                        val horizontal = (mesh.horizontalSurfaces + RoomScan.horizontalSurfacesFromPlanes(planes))
                            .distinctBy { it.kind }
                        walls.copy(horizontalSurfaces = horizontal) to raw
                    }
                    if (stable !== currentRoom) continue
                    val now = SystemClock.elapsedRealtime()
                    if (lastSample == 0L || now - lastSample > 4000L) interrupt()
                    val holding = holdingWindow()
                    val mounted = mountedWindows()
                    val changed = withContext(Dispatchers.Default) { currentRoom.update(scan, now, holding, mounted) }
                    // Home 回正期间旧坐标系的扫描绝不能覆盖新房间。
                    if (stable !== currentRoom) continue
                    if (tracked?.update(samples, now) { holding && it.isWall } == true) {
                        anchors = tracked!!.current.map { it.anchor }
                    }
                    if (changed != null) published = changed
                    if (holding) Log.i("SpaceTraveler", "ROOM-SCAN: 持窗 采样起点=$started " +
                        "墙片=${scan.walls.size} 支撑点=${scan.walls.sumOf { it.supportPoints.size }} " +
                        "更新=${changed != null} 耗时=${SystemClock.elapsedRealtime() - started}ms")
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

private class MeshRead(val samples: List<MeshSample>, val viewer: Vec3, val scan: RoomScan) {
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
    val anchor: MeshAnchor, val semantic: String, val position: Vec3,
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
    val semantic = anchor.dominantSemantic()
    var geometry = vertices.size.toLong()
    geometry = geometry * 31 + scale.x.toBits()
    geometry = geometry * 31 + scale.y.toBits()
    geometry = geometry * 31 + scale.z.toBits()
    anchor.indices?.forEach { geometry = geometry * 31 + it }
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
