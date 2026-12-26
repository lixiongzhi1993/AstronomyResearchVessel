package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/** 采样时已贴墙的真窗。窗形与原始网格均在 Stage 空间，闭包只做纯几何计算。 */
internal class MountedWindow(
    val id: Long, val center: Vec3, val normal: Vec3, val radius: Float,
    val contains: (Vec3) -> Boolean,
) {
    fun on(wall: WallPlane): Boolean = wall.rejection() == null &&
        Vec3.dot(normal, wall.normal) > .999f && abs(Vec3.dot(center - wall.center, wall.normal)) <= .025f

    fun unchanged(other: MountedWindow): Boolean = id == other.id &&
        center.distanceTo(other.center) < .001f && Vec3.dot(normal, other.normal) > .9999f
}

/** 只保留已贴窗下丢失的网格。已保留的点从不回灌到原始观测，计时不会自行续期。 */
internal class WallMeshRetention {
    private class Missing(val window: MountedWindow, val source: WallPlane, val planeOnly: Boolean, var since: Long?)
    private val missing = mutableListOf<Missing>()
    /** 缺失保护期间每轮都要确认实际支撑是否回来。 */
    val hasMissing get() = missing.isNotEmpty()
    var windows = emptyList<MountedWindow>()

    fun interrupt() {
        missing.forEach { it.since = null }
    }

    fun returning(wall: WallPlane) = missing.any { it.window.on(wall) }

    fun replaced(old: WallPlane, next: WallPlane?, since: Long) {
        if (windows.isEmpty() || old.rejection() != null) return
        for (window in windows) {
            if (!window.on(old)) continue
            val same = next?.takeIf(window::on)
            if (same != null && old.supportPoints == same.supportPoints && old.patches == same.patches) continue
            val observed = same?.supportPoints?.mapTo(HashSet(), ::cell).orEmpty()
            val lost = if (old.supportPoints.isEmpty()) {
                if (same != null || missing.any { it.window.unchanged(window) }) continue
                old.planeSamples(window)
            } else old.supportPoints.filter { window.contains(it) && cell(it) !in observed }
            if (lost.isEmpty()) continue
            // 大三角形可能横跨整面墙。提示网格只保留窗内失去支撑的采样单元。
            val right = old.right
            val up = old.surfaceUp
            val patches = lost.map { p ->
                val u = Vec3.dot(p - old.center, right)
                val v = Vec3.dot(p - old.center, up)
                WallPatch(u - .025f, u + .025f, v - .025f, v + .025f)
            }
            missing += Missing(window, old.copy(supportPoints = lost, patches = patches),
                old.supportPoints.isEmpty(), since)
        }
    }

    fun expire(walls: List<WallPlane>, now: Long): Boolean = missing.removeAll { entry ->
        val since = entry.since ?: now.also { entry.since = it }
        now - since >= WALL_REMOVAL_MS || windows.none { entry.window.unchanged(it) } ||
            walls.any { wall -> entry.window.on(wall) && (entry.planeOnly ||
                (wall.supportPoints.isNotEmpty() && wall.supportPoints.toHashSet().containsAll(entry.source.supportPoints))) }
    }

    fun visible(walls: List<WallPlane>): List<WallPlane> {
        if (missing.isEmpty()) return walls
        val result = walls.toMutableList()
        for (entry in missing) {
            val old = entry.source
            val i = result.indexOfFirst { entry.window.on(it) }
            if (i < 0) result.add(old)
            else {
                val wall = result[i]
                // 平面兜底不能在 20 秒内抢走丢失的网格。
                result[i] = if (wall.supportPoints.isEmpty()) old else wall.copy(
                    supportPoints = (wall.supportPoints + old.supportPoints).distinct(),
                    patches = (wall.patches + old.patches.map { it.onWall(old, wall) }).distinct(),
                )
            }
        }
        return result
    }

    // 只有平面识别数据的墙没有顶点。采样范围同时受旧平面边界、补丁和窗形限制。
    private fun WallPlane.planeSamples(window: MountedWindow): List<Vec3> = buildList {
        val axisX = right
        val axisY = surfaceUp
        val x = surfaceU(window.center)
        val y = surfaceV(window.center)
        val steps = kotlin.math.ceil(window.radius / .08f).toInt().coerceAtMost(128)
        for (i in -steps..steps) for (j in -steps..steps) {
            val u = x + i * .08f
            val v = y + j * .08f
            if (abs(u) > halfWidth || abs(v) > halfHeight) continue
            if (patches.isNotEmpty() && patches.none { it.contains(u,v) }) continue
            val point = center + axisX * u + axisY * v
            if (window.contains(point)) add(point)
        }
    }

    // 只用于去除历史重复观测，新扫描中的所有实测点都原样参与判定。
    private fun cell(p: Vec3): Long {
        fun axis(value: Float) = kotlin.math.floor(value * 25f).toLong() and 0x1fffffL
        return (axis(p.x) shl 42) or (axis(p.y) shl 21) or axis(p.z)
    }
}
