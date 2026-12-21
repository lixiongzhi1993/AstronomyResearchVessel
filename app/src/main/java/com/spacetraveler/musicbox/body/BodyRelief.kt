package com.spacetraveler.musicbox.body

import com.spacetraveler.musicbox.geometry.UnitSphereGeometry
import com.spacetraveler.musicbox.geometry.UnitSphereGeometryFactory
import com.spacetraveler.surface.AppearanceCap
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 20 cm 球在 65 cm 处，取项目 1776 px / 90° 视窗，盘心 1:1 约需
 * 2π × 888 × 0.10 / (0.65 - 0.10) ≈ 1014 列。1–6 cm 按同一距离分档。
 * 高度以北朝上、向东递增的 R8 保存。用它位移网格，两眼各自投影，无逐帧贴图更新。
 */
object BodyRelief {
    const val WIDTH = 128
    const val HEIGHT = WIDTH / 2
    const val SIZE = WIDTH * HEIGHT
    const val FULL_WIDTH = BodyBake.DEFAULT_ALBEDO_WIDTH
    const val PROCEDURAL_WIDTH = 512

    // 向内收最多 2 mm，外包球保持原半径，避免穿过播放带和铃铛。
    const val DEPTH_RATIO = 0.02f

    fun widthFor(diameterM: Float): Int = when {
        diameterM <= 0.025f -> 128
        diameterM <= 0.055f -> 256
        diameterM <= BodySizeTier.MAX_DIAMETER_M -> 512
        else -> FULL_WIDTH
    }

    /** 整块平均后再归一化，避免极端单像素噪点变成尖峰。 */
    fun reduce(width: Int, value: (Int) -> Int): ByteArray {
        require(width >= WIDTH && width % WIDTH == 0)
        val step = width / WIDTH
        val samples = IntArray(SIZE) { i ->
            val start = i / WIDTH * step * width + i % WIDTH * step
            var sum = 0
            for (dy in 0 until step) for (dx in 0 until step) sum += value(start + dy * width + dx)
            sum / (step * step)
        }
        val low = samples.min()
        val span = (samples.max() - low).coerceAtLeast(1)
        return ByteArray(SIZE) { ((samples[it] - low) * 255 / span).toByte() }
    }

    /** 只有彩色影像的天体以明度估计相对起伏，无地理高程含义。 */
    fun fromColor(pixels: IntArray, width: Int): ByteArray = reduce(width) { i ->
        val color = pixels[i]
        (color ushr 16 and 255) * 54 + (color ushr 8 and 255) * 183 + (color and 255) * 19
    }

    /** 只有局部球冠时，按 tools/planet-textures/bake.py 的方位等距投影反查，边缘 4° 淡出。 */
    fun overlayCap(colors: IntArray, width: Int, cap: AppearanceCap, patch: IntArray) {
        val size = sqrt(patch.size.toDouble()).toInt()
        require(size * size == patch.size)
        val radius = Math.toRadians(52.0)
        for (y in 0 until width / 2) {
            val latitude = PI * (0.5 - (y + 0.5) / (width / 2))
            val ny = sin(latitude)
            val r = cos(latitude)
            for (x in 0 until width) {
                val lon = 2.0 * PI * ((x + 0.5) / width - 0.5)
                val nx = r * sin(lon)
                val nz = r * cos(lon)
                val dot = nx * cap.center.x + ny * cap.center.y + nz * cap.center.z
                if (dot < cos(radius)) continue
                val angle = acos(dot.coerceAtMost(1.0))
                val scale = (if (angle < 1e-8) 1.0 else angle / sin(angle)) / (2 * radius)
                val u = 0.5 + scale * (nx * cap.east.x + nz * cap.east.z)
                val v = 0.5 - scale * (nx * cap.north.x + ny * cap.north.y + nz * cap.north.z)
                val pixel = patch[(v * size).toInt().coerceIn(0, size - 1) * size +
                    (u * size).toInt().coerceIn(0, size - 1)]
                val i = y * width + x
                val mix = ((radius - angle) / Math.toRadians(4.0)).coerceIn(0.0, 1.0)
                fun channel(shift: Int) = (((colors[i] ushr shift and 255) * (1 - mix) +
                    (pixel ushr shift and 255) * mix).toInt() shl shift)
                colors[i] = (255 shl 24) or channel(16) or channel(8) or channel(0)
            }
        }
    }

    /** 网格按显示档位降采样，接缝两侧取同一邻域，两极各自共用一个半径。 */
    fun sphere(height: ByteArray, displayWidth: Int): UnitSphereGeometry {
        require(height.size == SIZE)
        val segments = when (displayWidth) {
            128 -> 32
            256, 512 -> 64
            else -> WIDTH
        }
        val rings = segments / 2
        val mesh = UnitSphereGeometryFactory.create(segments, rings)
        val step = WIDTH / segments
        val half = maxOf(1, step / 2)
        for (y in 0..rings) {
            val pole = y == 0 || y == rings
            val top = maxOf(0, y * step - half)
            val bottom = minOf(HEIGHT, y * step + half)
            for (x in 0..segments) {
                val left = if (pole) 0 else (segments - x) * step - half
                val right = if (pole) WIDTH else (segments - x) * step + half
                var sum = 0
                for (row in top until bottom) for (col in left until right) {
                    sum += height[row * WIDTH + (col + WIDTH) % WIDTH].toInt() and 255
                }
                val level = sum / (255f * (bottom - top) * (right - left))
                val radius = 1f - DEPTH_RATIO * (1f - level)
                val vertex = y * (segments + 1) + x
                val base = vertex * 3
                // 球面原点转到正面 +Z，东向 +X。反转 U 保持三角形朝外。
                val nx = if (pole || x == segments) 0f else mesh.normals[base + 2]
                val nz = if (pole) 0f else -mesh.normals[base]
                mesh.normals[base] = nx
                mesh.normals[base + 2] = nz
                mesh.positions[base] = nx * radius
                mesh.positions[base + 1] *= radius
                mesh.positions[base + 2] = nz * radius
                mesh.uvs[vertex * 2] = 1f - mesh.uvs[vertex * 2]
            }
        }
        return mesh
    }
}
