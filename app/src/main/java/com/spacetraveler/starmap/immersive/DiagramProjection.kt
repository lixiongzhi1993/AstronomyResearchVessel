package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.OrbitDiagram
import kotlin.math.ln1p

/** 行星系示意图的空间变换。所有轨道共面，向玩家倾斜 22.5° 以免默认视点近乎侧视。 */
internal class DiagramProjection(layout: OrbitDiagram, halfEdge: Double) {
    private val start = (halfEdge * 0.07).toFloat()
    private val span = (halfEdge * 0.83).toFloat()
    private val lanes = layout
    val planetRadius = minOf(0.012f, span * layout.bodyFraction)

    fun primary(id: String, local: Vec3): Vec3 {
        val fraction = lanes.fraction(id) ?: return Vec3.ZERO
        return tilt(local.normalized() * (start + span * fraction))
    }

    companion object {
        private const val COS = 0.9238795f
        private const val SIN = 0.38268343f
        val NORMAL = Vec3(0f, COS, SIN)
        fun tilt(a: Vec3) = Vec3(a.x, COS * a.y - SIN * a.z, SIN * a.y + COS * a.z)

        /**
         * 飞船沿行星的同一组真实半径和显示半径插值。近卫星处平滑贴合局部放大图。
         * 命中、航线和着陆仍按原天体 ID 操作，绝不把示意图位置写回物理坐标。
         */
        fun ship(local: Vec3, items: List<ImmersiveStructure>): Vec3? {
            val r = local.length()
            var lo = 0f
            var hi = Float.POSITIVE_INFINITY
            var left = 0f
            var right = 0f
            var weight = 0f
            var moons = Vec3.ZERO
            for (body in items) {
                val source = body.orbitSourceAu ?: continue
                if (body.moonOrbitCenterM != null) {
                    val reach = body.flightTarget?.orbitalRadiusAu?.toFloat() ?: continue
                    if (reach <= 0f) continue
                    val d = (local - source).length() / reach
                    if (d < 0.0001f) return body.centerM
                    if (d < 1f) {
                        val w = (1f - d) / d
                        weight += w * w
                        moons += body.centerM * (w * w)
                    }
                } else {
                    val a = source.length()
                    if (a <= 0f) continue
                    if (a <= r && a > lo) { lo = a; left = body.centerM.length() }
                    if (a > r && a < hi) { hi = a; right = body.centerM.length() }
                }
            }
            if (lo == 0f && !hi.isFinite()) return null
            if (r <= 1e-9f) return Vec3.ZERO
            val radius = if (hi.isFinite()) {
                val t = (log(r) - log(lo)) / (log(hi) - log(lo))
                left + (right - left) * t.toFloat()
            } else left * (log(r) / log(lo)).toFloat()
            return (tilt(local * (radius / r)) + moons) / (1f + weight)
        }
        private fun log(au: Float) = ln1p(au * 10.0)
    }
}
