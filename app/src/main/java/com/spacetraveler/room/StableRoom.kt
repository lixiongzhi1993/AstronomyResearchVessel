package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import kotlin.math.abs

internal const val CHANGE_MS = 10_000L
internal const val WALL_REMOVAL_MS = 20_000L

/** Track each object independently. Retain the original candidate as the stability
 * reference so a slow drift cannot be mistaken for ten seconds of rest. */
internal class StableObservations<T : Any>(
    initial: List<T>,
    private val matchCost: (T, T) -> Float?,
    private val similar: (T, T) -> Boolean,
    private val removalMs: (T) -> Long = { CHANGE_MS },
    private val onReplace: (T, T?, Long) -> Unit = { _, _, _ -> },
) {
    private class Track<T>(var visible: T?, var candidate: T?, var since: Long)
    private val tracks = initial.map { Track(it, null, 0L) }.toMutableList()
    var current = initial
        private set

    /** 候选和已发布对象在稳定后指向同一实例。等待确认的增、删、改必须继续读现场。 */
    val hasPendingChanges get() = tracks.any { it.candidate !== it.visible }

    fun interrupt() {
        tracks.removeAll { it.visible == null }
        tracks.forEach { it.candidate = it.visible }
    }

    init { interrupt() }

    fun update(observed: List<T>, nowMs: Long, immediate: (T) -> Boolean = { false }): Boolean {
        val remaining = observed.toMutableList()
        var changed = false
        // Give confirmed entries priority over candidates when observations flicker.
        for (track in tracks.sortedBy { it.visible == null }) {
            val visible = track.visible
            val reference = visible ?: track.candidate ?: continue
            val index = remaining.indices.minByOrNull { matchCost(reference, remaining[it]) ?: Float.MAX_VALUE }
            val sample = if (index != null && matchCost(reference, remaining[index]) != null)
                remaining.removeAt(index) else null
            val candidate = track.candidate
            when {
                sample == null && visible == null -> track.candidate = null
                sample == null && visible != null && removalMs(visible) == 0L -> {
                    onReplace(visible, null, nowMs)
                    track.visible = null
                    track.candidate = null
                    changed = true
                }
                sample != null && immediate(sample) -> {
                    if (visible == null || !similar(visible, sample)) {
                        if (visible != null) onReplace(visible, sample, nowMs)
                        track.visible = sample
                        changed = true
                    }
                    track.candidate = track.visible
                }
                sample != null && visible != null && similar(visible, sample) -> track.candidate = visible
                sample == null && candidate != null ||
                    sample != null && (candidate == null || !similar(candidate, sample)) -> {
                    track.candidate = sample
                    track.since = nowMs
                }
                nowMs - track.since >= (if (sample == null) removalMs(requireNotNull(visible)) else CHANGE_MS) -> {
                    if (visible != null) onReplace(visible, sample, track.since)
                    track.visible = sample
                    track.candidate = sample
                    changed = true
                }
            }
        }
        tracks.removeAll { it.visible == null && it.candidate == null }
        for (sample in remaining) {
            val publish = immediate(sample)
            tracks += Track(if (publish) sample else null, sample, nowMs)
            if (publish) changed = true
        }
        if (changed) current = tracks.mapNotNull { it.visible }
        return changed
    }
}

internal class StableRoom(initial: RoomScan) {
    private val retention = WallMeshRetention()
    private var holding = false
    private val walls = StableObservations(initial.walls, { a, b ->
        val delta = a.center - b.center
        val depth = abs(Vec3.dot(delta, a.normal))
        if ((a.rejection() == null) == (b.rejection() == null) &&
            Vec3.dot(a.normal, b.normal) > .98f && depth <= .25f &&
            abs(Vec3.dot(delta, a.right)) < a.halfWidth + b.halfWidth)
            depth * 10f + delta.length() else null
    }, { a, b ->
        a.semantics == b.semantics && Vec3.dot(a.normal, b.normal) > .999f &&
            closeBounds(a.center, b.center, a.halfWidth, b.halfWidth, a.halfHeight, b.halfHeight) &&
            (if ((holding || retention.windows.any { it.on(a) }) && b.rejection() == null)
                a.patches == b.patches && a.supportPoints == b.supportPoints else sameCoverage(a, b))
    }, { 0L }, retention::replaced)

    private val horizontals = StableObservations(initial.horizontalSurfaces,
        { a, b -> if (a.kind == b.kind) (a.center - b.center).length() else null },
        { a, b -> closeBounds(a.center, b.center, a.halfWidth, b.halfWidth, a.halfHeight, b.halfHeight) })

    /** 包括已贴窗下面暂时保留的缺口，不能用旧快照走完确认计时。 */
    val hasPendingChanges get() = walls.hasPendingChanges || horizontals.hasPendingChanges || retention.hasMissing

    fun interrupt() {
        walls.interrupt()
        retention.interrupt()
        horizontals.interrupt()
    }

    fun update(
        observed: RoomScan, nowMs: Long, holdingWindow: Boolean = false,
        mounted: List<MountedWindow> = emptyList(),
    ): RoomScan? {
        holding = holdingWindow
        retention.windows = mounted
        val wallChanged = walls.update(observed.walls, nowMs) {
            (holdingWindow && it.rejection() == null) || retention.returning(it)
        }
        val horizontalChanged = horizontals.update(observed.horizontalSurfaces, nowMs)
        val expired = retention.expire(walls.current, nowMs)
        if (!wallChanged && !horizontalChanged && !expired) return null
        return observed.copy(walls = retention.visible(walls.current), horizontalSurfaces = horizontals.current)
    }

    private fun closeBounds(a: Vec3, b: Vec3, w: Float, w2: Float, h: Float, h2: Float) =
        (a - b).lengthSquared() <= .03f * .03f && abs(w - w2) <= .03f && abs(h - h2) <= .03f

    // 同一堵墙的网格可任意重排或重新三角化。按同一组采样点比较覆盖区，
    // 忽略少量边缘噪声，避免每次重新剖分都把确认计时清零。
    private fun sameCoverage(a: WallPlane, b: WallPlane): Boolean {
        if (a.patches == b.patches) return true
        val cols = (a.halfWidth * 20).toInt().coerceIn(1, 64)
        val rows = (a.halfHeight * 20).toInt().coerceIn(1, 48)
        val dx = cols / (2 * a.halfWidth)
        val dy = rows / (2 * a.halfHeight)
        fun coverage(wall: WallPlane): LongArray {
            val grid = LongArray(rows)
            if (wall.patches.isEmpty()) return grid.apply { fill(-1L ushr (64 - cols)) }
            fun start(value: Float, half: Float, scale: Float, limit: Int) =
                ((value + half) * scale + .5f).toInt().coerceIn(0, limit)
            for (patch in wall.patches) {
                val x0 = start(patch.minU, a.halfWidth, dx, cols)
                val x1 = start(patch.maxU, a.halfWidth, dx, cols)
                if (x0 >= x1) continue
                val mask = (-1L shl x0) and (-1L ushr (64 - x1))
                val y0 = start(patch.minV, a.halfHeight, dy, rows)
                val y1 = start(patch.maxV, a.halfHeight, dy, rows)
                for (y in y0 until y1) grid[y] = grid[y] or mask
            }
            return grid
        }
        val before = coverage(a)
        val after = coverage(b)
        return before.indices.sumOf { (before[it] xor after[it]).countOneBits() } <= 2
    }
}
