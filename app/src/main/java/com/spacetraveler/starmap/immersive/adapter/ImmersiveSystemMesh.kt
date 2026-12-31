package com.spacetraveler.starmap.immersive.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ImmersiveFieldView
import com.spacetraveler.starmap.immersive.ImmersivePreviewOrbit
import com.spacetraveler.starmap.immersive.ImmersivePreviewPoint
import com.spacetraveler.starmap.immersive.ImmersiveSystem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 所有小球与轨道共用一个写深度的网格。三棱管从轨道面侧面看仍有线宽。 */
internal class ImmersiveSystemMesh(private val view: ImmersiveFieldView) {
    private val positions = ArrayList<Vector3>()
    private val colors = ArrayList<Color4>()
    private val indices = ArrayList<Int>()
    private val origin = -view.offset / view.scale

    fun build(system: ImmersiveSystem): MeshModel? {
        for (orbit in system.orbits) tube(orbit)
        for (ball in system.balls) sphere(ball)
        if (indices.isEmpty()) return null
        return MeshModel(positions = positions, triangleIndices = indices, colors = colors)
    }

    private fun triangle(a: Int, b: Int, c: Int) {
        indices += a
        indices += b
        indices += c
    }

    private fun join(a: Int, b: Int, sides: Int) {
        for (k in 0 until sides) {
            val next = (k + 1) % sides
            triangle(a + k, b + k, a + next)
            triangle(a + next, b + k, b + next)
        }
    }

    private fun sphere(ball: ImmersivePreviewPoint) {
        val center = Vec3(ball.x, ball.y, ball.z)
        if (!ImmersiveSystem.visible(center * view.scale + view.offset, ball.radius * view.scale, view.half, view.focus)) return
        val light = if (center.lengthSquared() > 0f) -center.normalized() else Vec3.UP
        for (ring in 0..6) {
            val angle = PI * (ring / 6.0 - 0.5)
            val row = positions.size
            for (k in 0 until 12) {
                val a = PI * k / 6
                val n = Vec3((cos(angle) * cos(a)).toFloat(), sin(angle).toFloat(), (cos(angle) * sin(a)).toFloat())
                positions += (center + n * ball.radius).toVector3()
                val f = if (ball.star) 1f else 0.42f + 0.58f * Vec3.dot(n, light).coerceAtLeast(0f)
                colors += with(ball.color) { Color4(red * f, green * f, blue * f, 1f) }
            }
            if (ring > 0) join(row - 12, row, 12)
        }
    }

    private fun tube(orbit: ImmersivePreviewOrbit) {
        val w = orbit.thickness
        val normal = Vec3.cross(orbit.u, orbit.v)
        val limit = view.half / view.scale - w
        val steps = (orbit.radius * 125).toInt().coerceIn(40, 128)
        val color = orbit.color.toColor4()
        fun section(p: Vec3, radial: Vec3): Int {
            val base = positions.size
            positions += (p + radial * w).toVector3()
            positions += (p - radial * (0.5f * w) + normal * (0.866f * w)).toVector3()
            positions += (p - radial * (0.5f * w) - normal * (0.866f * w)).toVector3()
            repeat(3) { colors += color }
            return base
        }
        var previous = -1
        var u = orbit.u
        for (i in 1..steps) {
            val a = 2.0 * PI * i / steps
            val v = orbit.u * cos(a).toFloat() + orbit.v * sin(a).toFloat()
            val p = orbit.center + u * orbit.radius
            val q = orbit.center + v * orbit.radius
            val from = p - origin
            val to = q - origin
            // 只对跨界段求六面交点。相邻可见段共用截面，避免重复顶点。
            var lo = 0f
            var hi = 1f
            fun clip(x: Float, y: Float): Boolean {
                if (x in -limit..limit && y in -limit..limit) return true
                if (x == y) return false
                val t0 = (-limit - x) / (y - x)
                val t1 = (limit - x) / (y - x)
                lo = maxOf(lo, minOf(t0, t1))
                hi = minOf(hi, maxOf(t0, t1))
                return hi > lo
            }
            val focus = view.focus
            if (focus != null) {
                val a0 = focus.clearance(p * view.scale + view.offset) - w * view.scale
                val a1 = focus.clearance(q * view.scale + view.offset) - w * view.scale
                if (a0 <= 0f && a1 <= 0f) {
                    previous = -1
                    u = v
                    continue
                }
                if (a0 <= 0f) lo = a0 / (a0 - a1)
                if (a1 <= 0f) hi = a0 / (a0 - a1)
            }
            if (clip(from.x, to.x) && clip(from.y, to.y) && clip(from.z, to.z)) {
                val start = if (previous >= 0 && lo == 0f) previous else section(p + (q - p) * lo, u)
                val end = section(if (hi == 1f) q else p + (q - p) * hi, v)
                join(start, end, 3)
                previous = if (hi == 1f) end else -1
            } else previous = -1
            u = v
        }
    }
}
