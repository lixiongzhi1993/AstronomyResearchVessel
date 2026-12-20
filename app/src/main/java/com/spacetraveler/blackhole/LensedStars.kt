package com.spacetraveler.blackhole

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 星核独立于连续天图。每颗星只解算一次星心，角放大率只沿切线起作用。
 * 复用原网格和一个有上限的短弧区。坐标和 RGBA 同槽，移动时仍只提交一次。
 * 四角顺序由 appendStarQuad 定义。带 UV 的晕圈沿相同光路，保留径向衰减纹理。
 */
internal class LensedStars(private val source: FloatArray, colors: ByteArray, val halo: Boolean) {
    private val vertices = source.size / 3
    private val slots = if (halo) 0 else (vertices / 48).coerceIn(1, 1024)
    val vertexCount = vertices + slots * STRIP
    val original = IntArray(vertexCount * 4)
    val warped = IntArray(original.size)
    var arcCount = 0
        private set

    init {
        require(source.size % 12 == 0 && colors.size == vertices * 4)
        val rgba = java.nio.ByteBuffer.wrap(colors).order(java.nio.ByteOrder.nativeOrder())
        for (i in 0 until vertices) {
            for (k in 0..2) original[i * 4 + k] = source[i * 3 + k].toRawBits()
            original[i * 4 + 3] = rgba.int
        }
    }

    fun sweep(view: com.spacetraveler.warp.WarpScenery) {
        arcCount = 0
        view.trails(source, original, warped, halo)
    }

    fun indices(base: IntArray): IntArray {
        require(base.size == vertices / 4 * 6)
        if (slots == 0) return base
        val result = base.copyOf(base.size + slots * SEGMENTS * 6)
        var at = base.size
        repeat(slots) { slot ->
            repeat(SEGMENTS) { segment ->
                val start = vertices + slot * STRIP + segment * 2
                result[at++] = start
                result[at++] = start + 2
                result[at++] = start + 3
                result[at++] = start
                result[at++] = start + 3
                result[at++] = start + 1
            }
        }
        return result
    }

    fun warp(lens: GravitationalLens) {
        original.copyInto(warped)
        arcCount = 0
        val axis = lens.axis
        for (i in 0 until vertices step 4) {
            val p = i * 3
            val x = (source[p] + source[p + 6]) * 0.5
            val y = (source[p + 1] + source[p + 7]) * 0.5
            val z = (source[p + 2] + source[p + 8]) * 0.5
            val r = sqrt(x * x + y * y + z * z)
            if (r < 1e-8) continue
            val dot = ((x * axis.x + y * axis.y + z * axis.z) / r).coerceIn(-1.0, 1.0)
            if (dot <= lens.minDot || dot >= 1.0 - 1e-12) continue
            val beta = acos(dot)
            val theta = beta + lens.deflection(beta)
            val sine = sqrt(1.0 - dot * dot)
            val st = sin(theta)
            val ct = cos(theta)
            val ux = (x / r - dot * axis.x) / sine
            val uy = (y / r - dot * axis.y) / sine
            val uz = (z / r - dot * axis.z) / sine
            // 远离轴的单位向量 u 和方位切向量 t 在同一条经线上不随偏折改变。
            val tx = axis.y * uz - axis.z * uy
            val ty = axis.z * ux - axis.x * uz
            val tz = axis.x * uy - axis.y * ux
            val cx = (axis.x * ct + ux * st) * r
            val cy = (axis.y * ct + uy * st) * r
            val cz = (axis.z * ct + uz * st) * r
            val stretch = (st / sine).coerceIn(1.0, 5.0)
            // 弱场只平移原星核，避免外围弱星随视角不断改变四边形朝向。
            if (stretch < 1.08) {
                for (k in 0..3) {
                    val j = p + k * 3
                    put(i + k, cx + (source[j] - x), cy + (source[j + 1] - y), cz + (source[j + 2] - z))
                }
                continue
            }
            val dx = source[p] - x
            val dy = source[p + 1] - y
            val dz = source[p + 2] - z
            val half = sqrt((dx * dx + dy * dy + dz * dz) * 0.5)
            val excess = stretch - 1.0
            val arc = !halo && stretch > 1.35 && theta > lens.shadowHalfAngleRad
            val length = min(half * (1.0 + excess * if (arc) 1.8 else 0.65), r * st * 0.20)
            val width = half / sqrt(1.0 + excess * 1.6)
            if (!arc) {
                // 只有弱场或自带径向衰减纹理的晕圈保留原来的四角。
                for (k in 0..3) {
                    val a = if (k == 1 || k == 2) length else -length
                    val b = if (k >= 2) width else -width
                    put(i + k, cx + tx*a + (axis.x*st - ux*ct)*b,
                        cy + ty*a + (axis.y*st - uy*ct)*b, cz + tz*a + (axis.z*st - uz*ct)*b)
                }
                continue
            }
            if (stretch < 1.8 || arcCount >= slots) {
                // 中等偏折和超出预算的星复用原来两个三角形。0–2 是亮的公共截面，
                // 1、3 是渐隐的两端，沿等角距小圆向内弯。不会回退到一根等亮的矩形。
                val phi = length / (r * st)
                val along = r * st * sin(phi)
                val inset = r * st * (1.0 - cos(phi))
                for (side in 0..1) {
                    val sign = if (side == 0) -1.0 else 1.0
                    val j = i + side * 2
                    val offset = sign * width
                    put(j, cx + (axis.x * st - ux * ct) * offset,
                        cy + (axis.y * st - uy * ct) * offset, cz + (axis.z * st - uz * ct) * offset)
                    put(j + 1, cx - ux * inset - sign * tx * along,
                        cy - uy * inset - sign * ty * along, cz - uz * inset - sign * tz * along)
                    warped[(j + 1) * 4 + 3] = 0
                }
                continue
            }
            // 原星核收成零面积三角形。短弧各截面沿等角距小圆采样，首尾收尖并衰减到黑。
            repeat(4) { put(i + it, cx, cy, cz) }
            val start = vertices + (arcCount++) * STRIP
            val color = original[i * 4 + 3]
            for (k in 0..SEGMENTS) {
                val u = (2.0 * k / SEGMENTS) - 1.0
                val phi = u * length / (r * st)
                val cp = cos(phi)
                val sp = sin(phi)
                val edge = k == 0 || k == SEGMENTS
                for (side in 0..1) {
                    val offset = if (edge) 0.0 else if (side == 0) -width else width
                    val axial = r * ct + offset * st
                    val radial = r * st - offset * ct
                    val v = start + 2 * k + side
                    put(v, axis.x * axial + radial * (ux * cp + tx * sp),
                        axis.y * axial + radial * (uy * cp + ty * sp),
                        axis.z * axial + radial * (uz * cp + tz * sp))
                    warped[v * 4 + 3] = if (edge) 0 else color
                }
            }
        }
    }

    private fun put(vertex: Int, x: Double, y: Double, z: Double) {
        val i = vertex * 4
        warped[i] = x.toFloat().toRawBits()
        warped[i + 1] = y.toFloat().toRawBits()
        warped[i + 2] = z.toFloat().toRawBits()
    }

    private companion object {
        const val SEGMENTS = 4
        const val STRIP = 2 * (SEGMENTS + 1)
    }
}
