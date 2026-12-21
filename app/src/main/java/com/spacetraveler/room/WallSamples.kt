package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.ceil

/** 大三角形可完全盖住一扇小窗，三个原始顶点却都在窗外。只在三角形内插值，绝不填补洞口。 */
internal fun MutableSet<Vec3>.sampleTriangle(a: Vec3, b: Vec3, c: Vec3) {
    add(a)
    add(b)
    add(c)
    val ab = a.distanceTo(b)
    val bc = b.distanceTo(c)
    val ca = c.distanceTo(a)
    val longest = maxOf(ab, bc, ca)
    if (longest <= .10f) return
    // 以最长边为底，行数按实际高度定。细长的墙缝不需要和整面墙一样密的剖分。
    val start = when (longest) { ab -> a; bc -> b; else -> c }
    val end = when (longest) { ab -> b; bc -> c; else -> a }
    val tip = when (longest) { ab -> c; bc -> a; else -> b }
    val base = end - start
    val height = Vec3.cross(base, tip - start).length() / longest
    val rows = ceil(height / .10f).toInt().coerceIn(2, 64)
    for (i in 0 until rows) {
        val t = i.toFloat() / rows
        val left = start + (tip - start) * t
        val columns = ceil(longest * (1f - t) / .10f).toInt().coerceIn(1, 64)
        val step = base * ((1f - t) / columns)
        for (j in 0..columns) add(left + step * j.toFloat())
    }
}

/** 碎片只贡献支撑点和网格，不拉动附近原墙的中心、法向和存档平面 ID。 */
internal fun RoomScan.withWallFragments(fragments: List<WallPlane>): RoomScan {
    if (fragments.isEmpty()) return this
    val result = walls.toMutableList()
    val attachments = mutableMapOf<Int, MutableList<WallPlane>>()
    for (piece in fragments.sortedByDescending { it.halfWidth * it.halfHeight }) {
        if (piece.rejection() != null) continue
        var best = -1
        var bestDistance = Float.MAX_VALUE
        for ((i, wall) in result.withIndex()) {
            if (wall.rejection() != null || Vec3.dot(wall.normal, piece.normal) < .85f) continue
            val depth = abs(Vec3.dot(wall.normal, piece.center - wall.center))
            if (depth > .20f || depth >= bestDistance) continue
            if (abs(wall.surfaceU(piece.center)) > wall.halfWidth + piece.halfWidth + .5f ||
                abs(wall.surfaceV(piece.center)) > wall.halfHeight + piece.halfHeight + .5f) continue
            best = i
            bestDistance = depth
        }
        if (best >= 0) attachments.getOrPut(best) { mutableListOf() }.add(piece)
        // 单独的毫米级边条通常是踢脚线或门缝，保留有实际宽高的小墙块。
        else if (piece.halfWidth >= .03f && piece.halfHeight >= .03f) result.add(piece)
    }
    for ((index, pieces) in attachments) {
        val wall = result[index]
        result[index] = wall.copy(
            supportPoints = wall.supportPoints + pieces.flatMap { it.supportPoints },
            patches = wall.patches + pieces.flatMap { piece -> piece.patches.map { it.onWall(piece, wall) } },
        )
    }
    return copy(walls = result)
}

/** 把提示补丁投影到承载面。三维支撑点始终保留实际深度。 */
internal fun WallPatch.onWall(from: WallPlane, to: WallPlane): WallPatch {
    if (from.center == to.center && from.normal == to.normal) return this
    val right = from.right
    val up = from.surfaceUp
    fun point(u: Float, v: Float) = from.center + right * u + up * v
    val corners = arrayOf(point(minU,minV), point(minU,maxV), point(maxU,minV), point(maxU,maxV))
    return WallPatch(corners.minOf(to::surfaceU), corners.maxOf(to::surfaceU),
        corners.minOf(to::surfaceV), corners.maxOf(to::surfaceV))
}
