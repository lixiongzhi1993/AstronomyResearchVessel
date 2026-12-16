package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.SeededNoise
import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** 倾斜盘的基向量由星系决定。盘内旋臂、星云结和可选行星系使用同一相位。 */
internal class ImmersiveDisk(val seed: Long) {
    val axis = galaxyDiskAxis(seed)
    val u = Vec3.cross(if (abs(axis.y) > 0.9f) Vec3.RIGHT else Vec3.UP, axis).normalized()
    val v = Vec3.cross(axis, u)
    private val twist = 4.4 + 1.6 * SeededNoise.hashToUnit(seed, 0, 1, 2)
    private val phase = PI * SeededNoise.hashToUnit(seed, 1, 0, 2)

    fun point(arm: Int, r: Double, offset: Double, height: Double): Vec3 {
        val a = phase + twist * r + arm * PI + offset
        return u * (r * cos(a)).toFloat() + v * (r * sin(a)).toFloat() + axis * height.toFloat()
    }

    /** 加法混合的连续星光，黑色透底。暖核、旋臂两侧的尘带和电离氢结由噪声调制。 */
    fun pixels(): IntArray {
        val mid = (SIDE - 1) * 0.5
        return IntArray(SIDE * SIDE) { i ->
            val x = (i % SIDE - mid) / mid
            val y = (i / SIDE - mid) / mid
            val r = sqrt(x * x + y * y)
            if (r >= 1.0) return@IntArray 0xff000000.toInt()
            val cloud = SeededNoise.fbm(seed, x, y, 0.0, 8.0, 5)
            val dust = SeededNoise.fbm(seed + 1, x, y, 0.0, 32.0, 3)
            val angle = 2.0 * (atan2(y, x) - phase - twist * r) + cloud * 1.15
            val ridge = exp((cos(angle) - 1.0) * 3.6)
            val lane = exp((cos(angle + 0.65) - 1.0) * 9.0)
            val fade = (1.0 - r * r).coerceAtLeast(0.0)
            // 稀疏星团只增加盘内高频细节，不增加近场几何。薄尘带留出旋臂间的暗隙。
            val grain = SeededNoise.hashToUnit(seed, i % SIDE, i / SIDE, 7)
            val knots = ((grain - 0.965) / 0.035).coerceAtLeast(0.0)
            val fleck = knots * knots * (0.18 + ridge) * fade
            val light = (0.14 + 0.68 * ridge) * (0.77 + cloud * 0.87 + dust * 0.61).coerceAtLeast(0.0) *
                (1.0 - 0.86 * lane) * fade * (0.78 + grain * 0.44)
            val pink = ridge * (cloud + dust - 0.3).coerceAtLeast(0.0) * fade
            val core = 1.1 * exp(-260 * r * r) + 0.54 * exp(-29 * r * r)
            ImmersiveSurface.rgb(
                core + light * 0.45 + pink + fleck,
                core * 0.82 + light * 0.71 + fleck,
                core * 0.55 + light * 1.15 + pink * 0.42 + fleck,
            )
        }
    }

    /** 半径为 1 的盘面按立方体六个半空间裁剪，返回盘面坐标以保留连续 UV。 */
    fun polygon(view: ImmersiveFieldView): List<Vec3> {
        var points = listOf(-u - v, u - v, u + v, v - u)
        for (n in NORMALS) {
            val limit = (view.half - Vec3.dot(n, view.offset)) / view.scale
            if (points.isEmpty()) break
            val out = ArrayList<Vec3>()
            var a = points.last()
            var da = Vec3.dot(n, a) - limit
            for (b in points) {
                val db = Vec3.dot(n, b) - limit
                if ((da > 0) != (db > 0)) out += a + (b - a) * (da / (da - db))
                if (db <= 0) out += b
                a = b
                da = db
            }
            points = out
        }
        return points
    }

    companion object {
        const val SIDE = 512
        private val NORMALS = listOf(Vec3.RIGHT, -Vec3.RIGHT, Vec3.UP, -Vec3.UP, Vec3(0f, 0f, 1f), Vec3(0f, 0f, -1f))
    }
}
