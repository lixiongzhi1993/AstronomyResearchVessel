package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/** 在批次本地坐标里从面片减去一个格子。只为包围盒相交的少数面片分配裁剪顶点。 */
internal object ImmersiveCellCut {
    data class Vertex(val p: Vec3, val u: Float, val v: Float) {
        fun toward(other: Vertex, t: Float) = Vertex(
            p + (other.p - p) * t,
            u + (other.u - u) * t,
            v + (other.v - v) * t,
        )
    }

    /** 偏轴四边形相对中心的任一轴投影不会超过半对角线。 */
    fun nearby(box: ImmersiveCell, point: Vec3, radius: Float): Boolean {
        val reach = radius * 1.415f
        return abs(point.x - box.center.x) <= box.half.x + reach &&
            abs(point.y - box.center.y) <= box.half.y + reach &&
            abs(point.z - box.center.z) <= box.half.z + reach
    }

    /** 按六个平面依次剥离并保留外侧凸多边形，最后丢弃六面以内的部分。 */
    fun outside(box: ImmersiveCell, center: Vec3, right: Vec3, up: Vec3): List<List<Vertex>> {
        var polygon = listOf(
            Vertex(center - right + up, 0f, 1f),
            Vertex(center + right + up, 1f, 1f),
            Vertex(center + right - up, 1f, 0f),
            Vertex(center - right - up, 0f, 0f),
        )
        val lo = box.center - box.half
        val hi = box.center + box.half
        val result = ArrayList<List<Vertex>>(6)
        for (plane in 0 until 6) {
            if (polygon.size < 3) break
            fun distance(p: Vec3) = when (plane) {
                0 -> p.x - lo.x
                1 -> hi.x - p.x
                2 -> p.y - lo.y
                3 -> hi.y - p.y
                4 -> p.z - lo.z
                else -> hi.z - p.z
            }
            val outside = ArrayList<Vertex>(6)
            val inside = ArrayList<Vertex>(6)
            var a = polygon.last()
            var da = distance(a.p)
            for (b in polygon) {
                val db = distance(b.p)
                if ((da < 0f) != (db < 0f)) {
                    val split = a.toward(b, da / (da - db))
                    inside += split
                    outside += split
                }
                if (db < 0f) outside += b else inside += b
                a = b
                da = db
            }
            if (outside.size >= 3) result.add(outside)
            polygon = inside
        }
        return result
    }
}
