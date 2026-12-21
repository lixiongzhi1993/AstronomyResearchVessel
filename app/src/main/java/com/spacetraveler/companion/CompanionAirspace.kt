package com.spacetraveler.companion

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.RoomScan
import java.util.BitSet
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** 房间坐标下的表面占用。每格 6.25 cm，眼位附近 16 × 8 × 16 m 共 1 MiB。 */
internal class CompanionMesh(private val origin: Vec3) {
    private val cells = BitSet(256 * 128 * 256)

    fun triangle(a: Vec3, b: Vec3, c: Vec3) {
        val ab = b - a
        val ac = c - a
        // 每行从 AB 插到 AC，覆盖大三角形内部，不能只标记网格顶点。
        val rows = steps(maxOf(ab.length(), ac.length()))
        for (i in 0..rows) {
            val t = i.toFloat() / rows
            val left = a + ab * t
            val across = (ac - ab) * t
            val count = steps(across.length())
            for (j in 0..count) {
                val p = left + across * (j.toFloat() / count)
                val x = cell(p.x - origin.x) + 128
                val y = cell(p.y - origin.y) + 64
                val z = cell(p.z - origin.z) + 128
                if (x !in 1..254 || z !in 1..254 || y !in 1..126) continue
                // 预留相邻一格，飞行时只查一次位图。
                for (dy in -1..1) for (dz in -1..1) {
                    val k = index(x, y + dy, z + dz)
                    cells.set(k - 1, k + 2)
                }
            }
        }
    }

    fun occupied(p: Vec3): Boolean {
        val x = cell(p.x - origin.x) + 128
        val y = cell(p.y - origin.y) + 64
        val z = cell(p.z - origin.z) + 128
        return x in 0..255 && y in 0..127 && z in 0..255 && cells[index(x, y, z)]
    }

    private fun cell(m: Float) = floor(m * 16f).toInt()
    private fun steps(m: Float) = ceil(m * 24f).toInt().coerceIn(1, 512)
    private fun index(x: Int, y: Int, z: Int) = (y * 256 + z) * 256 + x
}

/** 只使用已经标定到房间坐标系的扫描和可见的船内物体。坐标为鸟脚位置。 */
internal class CompanionAirspace {
    var mesh: CompanionMesh? = null
    var room: RoomScan? = null
    var fixtures: List<GrabShell> = emptyList()
    var eye = Vec3.ZERO

    fun landingSites(approach: Vec3 = eye): List<Vec3> = fixtures.mapNotNull { fixture ->
        val parts = (fixture as? GrabShell.Compound)?.shells ?: listOf(fixture)
        // 星图桌的全息球占用中心，停在桌沿以内。门框只取最宽的横梁。
        val disk = parts.filterIsInstance<GrabShell.Cylinder>().maxByOrNull { it.radiusM }
        val beam = parts.filterIsInstance<GrabShell.Box>().maxByOrNull { it.halfExtentsM.x }
        when {
            disk != null && disk.axisM.y > .98f && disk.radiusM > .12f -> {
                val toward = approach - disk.centerM
                val radial = toward - disk.axisM * Vec3.dot(toward, disk.axisM)
                val axis = if (radial.lengthSquared() < 1e-5f) Vec3.RIGHT else radial.normalized()
                disk.centerM + disk.axisM * disk.halfHeightM + axis * (disk.radiusM - .07f)
            }
            beam != null && beam.upAxis.y > .85f && beam.halfExtentsM.x > .12f -> {
                // 平板靠边歇脚，避开玩家视线。舱门停在横梁中央。
                val along = if (fixture is GrabShell.Box) beam.halfExtentsM.x * .7f else 0f
                beam.centerM + beam.upAxis * beam.halfExtentsM.y + beam.rightAxis * along
            }
            else -> null
        }
    }

    fun blocked(foot: Vec3): Boolean {
        val body = foot + Vec3.UP * .08f
        if (body.distanceTo(eye) < .27f || mesh?.occupied(body) == true) return true
        if (fixtures.any { it.gapM(body) < .055f }) return true
        val scan = room ?: return false
        for (wall in scan.walls) {
            if (abs(Vec3.dot(body - wall.center, wall.normal)) < .09f &&
                abs(wall.surfaceU(body)) < wall.halfWidth + .06f &&
                abs(wall.surfaceV(body)) < wall.halfHeight + .06f) return true
        }
        return scan.horizontalSurfaces.any {
            it.containsWorldXZ(body.x, body.z) &&
                if (it.kind == HorizontalKind.FLOOR) body.y < it.center.y + .05f else body.y > it.center.y - .10f
        }
    }

    fun clear(from: Vec3, to: Vec3): Boolean {
        val count = ceil(from.distanceTo(to) / .045f).toInt().coerceIn(1, 512)
        val step = (to - from) / count.toFloat()
        var escaping = blocked(from)
        for (i in 1..count) {
            if (!blocked(from + step * i.toFloat())) escaping = false
            else if (!escaping || i > 4) return false
        }
        if (escaping) return false
        return true
    }

    /** 直达、抬高或侧绕。没有通路时不把障碍物当作已到达的目的地。 */
    fun via(from: Vec3, to: Vec3): Vec3? {
        if (blocked(to)) return null
        if (clear(from, to)) return to
        val delta = to - from
        val side = Vec3.cross(delta, Vec3.UP).normalized()
        val middle = (to + from) * .5f
        for (distance in listOf(.38f, .78f, 1.25f)) {
            val high = maxOf(from.y, to.y) + distance
            for (bend in listOf(middle.copy(y = high), middle + side * distance, middle - side * distance,
                from.copy(y = high), to.copy(y = high))) {
                if (clear(from, bend) && clear(bend, to)) return bend
            }
        }
        return null
    }
}
